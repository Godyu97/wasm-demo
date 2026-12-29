package dev.wasmdemo.lab

import androidx.lifecycle.ViewModel
import dev.wasmdemo.nativecore.Circuit
import kotlin.math.*

/** Scoped to the Moto navigation entry. A surface can leave without ending a race. */
internal class RaceSession : ViewModel() {
    var round: MotoRound? = null
        private set
    var onlineRound: OnlineRaceRound? = null
        private set
    val online = OnlineRoomController()
    var generation = 0
        private set
    private var owner: Any? = null

    // Only keep an opaque token, never an Activity, renderer or EGL object.
    // A handoff waits for the old GL frame before allowing a second thread in.
    @Synchronized fun attach(): Any = Any().also { owner = it }

    @Synchronized fun detach(token: Any) {
        if (owner === token) owner = null
    }

    inline fun frame(token: Any, draw: (MotoRound?, Int) -> Unit) = synchronized(this) {
        if (owner === token) draw(round, generation)
    }

    inline fun frameAll(token: Any, draw: (MotoRound?, OnlineRaceRound?, Int) -> Unit) = synchronized(this) {
        if (owner === token) draw(round, onlineRound, generation)
    }

    @Synchronized fun reset(token: Any, plan: RacePlan?): Int {
        if (owner !== token) return generation
        round?.close()
        round = plan?.let(::MotoRound)
        onlineRound?.close()
        onlineRound = null
        return ++generation
    }

    @Synchronized fun startOnline(token: Any, loading: ServerMsg.RaceLoading, setup: Setup): Int {
        if (owner !== token) return generation
        round?.close()
        round = null
        onlineRound?.close()
        onlineRound = OnlineRaceRound(loading, setup, online)
        return ++generation
    }

    @Synchronized fun clearOnline(token: Any): Int {
        if (owner !== token) return generation
        if (onlineRound == null) return generation
        onlineRound?.close()
        onlineRound = null
        return ++generation
    }

    @Synchronized override fun onCleared() {
        owner = null
        round?.close()
        round = null
        onlineRound?.close()
        onlineRound = null
        online.close()
    }
}

/** CPU-only state for an online multiplayer race backed by authoritative server snapshots. */
internal class OnlineRaceRound(
    val loading: ServerMsg.RaceLoading,
    val baseSetup: Setup,
    private val controller: OnlineRoomController,
) : AutoCloseable {
    val plan = RacePlan(
        Event.QUICK,
        baseSetup.copy(
            track = loading.track.coerceIn(0, circuits.lastIndex),
            laps = loading.laps.coerceIn(1, 3),
            level = loading.aiLevel.coerceIn(0, 2),
        ),
    )

    private var circuit: Circuit? = null
    lateinit var road: Road
        private set
    lateinit var gates: FloatArray
        private set
    lateinit var data: FloatArray
        private set
    var elapsed = 0f
        private set
    var damage = 0f
        private set
    var tone = 0
        private set
    var ended = false
        private set
    var countdown = 3f
        private set
    @Volatile var spectateSlot = -1
    private var loadedSent = false
    private var inputSeq = 0
    private var clientTick = 0
    private var lastInputSendSec = -1f
    private var lastSentHeld = -1
    private var launchArmed = false
    private var launchSent = false
    private var lastCountdownCount = 0
    private var notice = ""
    private var noticeUntil = 0f
    private var lastLapSeen = 1
    private var lastSample: OnlineFrameSample? = null
    private var activeMask = 0xFF
    private var lastLocalEvents = 0

    fun prepare() {
        if (::data.isInitialized) return
        val s = plan.setup
        val c = Circuit(s.track.toUByte())
        c.configure(s.track.toUByte(), s.weapon.toUByte(), s.level.toUByte(), s.laps.toUByte(), false, s.tune.toUByte())
        data = c.frame(0.0, 0u, 0u, 0f).floats()
        road = Road(c.road().floats(), data[2], data[7])
        gates = c.gates().floats()
        circuit = c
        // Initialize activeMask and fair 2x4 staggered grid pose during countdown so there is no pop at GO!
        val slots = loading.slots
        if (slots.size == 8) {
            var mask = 0
            for (info in slots) {
                if (info.kind != SlotKind.EMPTY) mask = mask or (1 shl info.slot)
            }
            activeMask = mask
        }
        val order = if (loading.gridOrder.size == 8) loading.gridOrder else (0..7).toList()
        var gridPos = 0
        for (slot in order) {
            if (slot !in 0..7 || ((activeMask ushr slot) and 1) == 0) continue
            val row = gridPos / 2
            val col = gridPos % 2
            val xPos = if (col == 0) -1.6f else 1.6f
            val sPos = (10.5f - row * 3.0f - col * 1.5f).coerceAtLeast(0f)
            val cx = road.sample(sPos, 0)
            val cy = road.sample(sPos, 1)
            val cz = road.sample(sPos, 2)
            val tx = road.sample(sPos, 3)
            val tz = road.sample(sPos, 4)
            val roadPitch = road.sample(sPos, 5)
            val hy = atan2(-tx, -tz) * 0.5f
            val hp = roadPitch * 0.5f
            val sy = sin(hy); val cyQ = cos(hy)
            val sx = sin(hp); val cxQ = cos(hp)
            val base = 8 + slot * 32
            data[base + 0] = cx - tz * xPos
            data[base + 1] = cy
            data[base + 2] = cz + tx * xPos
            data[base + 3] = cyQ * sx
            data[base + 4] = sy * cxQ
            data[base + 5] = -sy * sx
            data[base + 6] = cyQ * cxQ
            data[base + 8] = 0f
            data[base + 9] = sPos
            data[base + 10] = xPos
            data[base + 29] = 1f
            data[base + 30] = 0f
            gridPos++
        }
        if (!loading.combatEnabled) {
            val boxBase = 8 + 8 * 32
            for (b in 0 until 36) data[boxBase + b * 4 + 3] = 99f
        }
        if (!loadedSent) {
            loadedSent = true
            controller.sendClientLoaded(loading.raceId)
        }
    }

    override fun close() {
        circuit?.close()
        circuit = null
    }

    fun cycleSpectate(dir: Int) {
        val ui = controller.state.value
        val activeSlots = (0 until 8).filter { ((activeMask ushr it) and 1) != 0 && it != ui.localSlot }
        if (activeSlots.isEmpty()) {
            spectateSlot = ui.localSlot
            return
        }
        val unfinished = activeSlots.filter { data[8 + 32 * it + 30] <= 0f }
        val pool = if (unfinished.isNotEmpty()) unfinished else activeSlots
        val curIdx = pool.indexOf(spectateSlot)
        val nextIdx = if (curIdx < 0) 0 else Math.floorMod(curIdx + dir, pool.size)
        spectateSlot = pool[nextIdx]
    }

    fun currentViewSlot(): Int {
        val ui = controller.state.value
        val local = ui.localSlot.coerceIn(0, 7)
        if (!::data.isInitialized) return local
        val localFinished = data[8 + 32 * local + 30] > 0f
        if (!localFinished) return local
        if (spectateSlot in 0..7 && ((activeMask ushr spectateSlot) and 1) != 0) {
            return spectateSlot
        }
        val autoTarget = (0 until 8).firstOrNull {
            it != local && ((activeMask ushr it) and 1) != 0 && data[8 + 32 * it + 30] <= 0f
        }
        return autoTarget ?: local
    }

    fun buildRoster(): MotoRenderRoster {
        val ui = controller.state.value
        val slots = if (ui.slots.size == 8) ui.slots else loading.slots
        val paintsArr = IntArray(8) { i ->
            val slotInfo = slots.getOrNull(i)
            if (slotInfo != null) paint[slotInfo.paint.coerceIn(0, paint.lastIndex)] else riders[i]
        }
        val neonsArr = IntArray(8) { i ->
            val slotInfo = slots.getOrNull(i)
            if (slotInfo != null) neon[slotInfo.neon.coerceIn(0, neon.lastIndex)] else riders[i]
        }
        val labelsArr = Array(8) { i ->
            val slotInfo = slots.getOrNull(i)
            when {
                slotInfo == null -> names[i]
                slotInfo.kind == SlotKind.AI -> "${slotInfo.nickname.ifEmpty { names[i] }} [BOT]"
                slotInfo.offline -> "${slotInfo.nickname} [OFF]"
                slotInfo.aiControlled && slotInfo.kind == SlotKind.HUMAN -> "${slotInfo.nickname} [AI]"
                else -> slotInfo.nickname.ifEmpty { names[i] }
            }
        }
        var bots = 0
        for (i in 0 until 8) {
            val slotInfo = slots.getOrNull(i)
            if (slotInfo == null || slotInfo.kind == SlotKind.AI) bots = bots or (1 shl i)
        }
        val nemesis = lastSample?.challenge?.nemesis ?: -1
        return MotoRenderRoster(
            viewSlot = currentViewSlot(),
            localSlot = ui.localSlot.coerceIn(0, 7),
            activeMask = activeMask,
            botMask = bots,
            paints = paintsArr,
            neons = neonsArr,
            labels = labelsArr,
            nemesisSlot = nemesis,
            online = true,
        )
    }

    fun advance(
        dt: Float,
        nowSec: Float,
        keys: Int,
        edge: Int,
        axis: Float,
        cfg: Setup,
        menuOpen: Boolean,
    ): Boolean {
        val ui = controller.state.value
        val zh = ui.zh
        tone = 0
        elapsed += dt
        damage = max(0f, damage - dt)
        var feedback = false

        when (ui.phase) {
            RoomPhase.LOADING -> {
                countdown = 3f
                ended = false
            }
            RoomPhase.COUNTDOWN -> {
                val nowMs = System.currentTimeMillis() + ui.serverTimeOffsetMs
                countdown = ((ui.countdownGoAtMs - nowMs) / 1000f).coerceIn(0.05f, 3f)
                if (ui.countdownCount != lastCountdownCount && ui.countdownCount in 1..3) {
                    lastCountdownCount = ui.countdownCount
                    tone = 440
                    feedback = true
                }
                if (ui.countdownCount == 1 && !menuOpen && ((edge and 16) != 0 || (keys and 16) != 0)) {
                    launchArmed = true
                }
                if (launchArmed && !launchSent && ui.countdownCount == 1) {
                    launchSent = true
                    sendInput(nowSec, held = 16, pressed = 512, steer = 0f, gas = 1f, brake = 0f)
                }
            }
            RoomPhase.RACING, RoomPhase.FINISH_GRACE -> {
                if (lastCountdownCount > 0) {
                    lastCountdownCount = 0
                    tone = 880
                    notice = "GO!"
                    noticeUntil = elapsed + 0.9f
                    feedback = true
                }
                countdown = 0f
                // Send player input at <=60Hz or immediately on bitmask edge changes
                val rawSteer = if (menuOpen) 0f else axis * (1f + (cfg.sensitivity - 1) * .42f * (1f - abs(axis)))
                val heldEffective = if (menuOpen) {
                    if (cfg.auto) 4 else 0
                } else {
                    val autoGas = if (cfg.auto && (keys and 8) == 0) 4 else 0
                    (keys and 127) or autoGas
                }
                val edgeEffective = if (menuOpen) 0 else {
                    val launchBit = if (launchArmed && !launchSent) { launchSent = true; 512 } else 0
                    (edge and 511) or launchBit
                }
                val gasVal = if ((heldEffective and 8) != 0) 0f else if ((heldEffective and 4) != 0) 1f else 0f
                val brakeVal = if ((heldEffective and 8) != 0) 1f else 0f
                val shouldSend = edgeEffective != 0 || heldEffective != lastSentHeld ||
                    lastInputSendSec < 0f || (nowSec - lastInputSendSec) >= (1f / 60f)
                if (shouldSend) {
                    sendInput(nowSec, heldEffective, edgeEffective, rawSteer, gasVal, brakeVal)
                }
            }
            RoomPhase.RESULTS -> {
                countdown = 0f
                ended = true
            }
            else -> Unit
        }

        // Sample latest authoritative snapshots into `data` (even during countdown/results)
        val sample = controller.syncBuffer.sampleInto(data, road, nowSec, plan.setup.laps, ui.pingMs)
        if (sample != null) {
            lastSample = sample
            activeMask = sample.activeMask
            val ev = sample.localEvents
            lastLocalEvents = ev
            val localBase = 8 + 32 * sample.localSlot
            val curLap = data[localBase + 29].toInt().coerceAtLeast(1)
            val lapCue = if (curLap > lastLapSeen) {
                lastLapSeen = curLap
                if (zh) "第 $curLap 圈" else "LAP $curLap"
            } else null

            tone = when {
                ev and 2 != 0 -> 145
                ev and (4 or 1) != 0 -> 165
                ev and 131072 != 0 -> 920
                ev and 65536 != 0 -> 880
                ev and 4096 != 0 -> 820
                ev and 16 != 0 -> 680
                ev and 8 != 0 -> 266
                ev and 512 != 0 -> 540
                ev and 16384 != 0 -> 960
                else -> tone
            }
            val msg = when {
                ev and 32768 != 0 -> if (zh) "完美起步" else "LAUNCH BOOST"
                ev and 131072 != 0 -> if (zh) "漂移涡轮！" else "DRIFT TURBO!"
                ev and 65536 != 0 -> if (zh) "精准压弯 +12 氮气" else "CLEAN APEX +12"
                ev and 4096 != 0 -> if (zh) "加速门 +14" else "GATE +14"
                ev and 16384 != 0 -> if (zh) "尾流超车" else "DRAFT PASS"
                ev and 8192 != 0 -> if (zh) "尾流加速" else "SLIPSTREAM"
                ev and 2 != 0 -> if (zh) "摔车" else "WRECKED"
                ev and 8 != 0 -> if (zh) "命中" else "HIT!"
                ev and 16 != 0 -> if (zh) "获得补给" else "PICKUP"
                ev and 32 != 0 -> if (zh) "电磁脉冲" else "EMP SHOCK"
                ev and 64 != 0 -> if (zh) "车身修复" else "REPAIR"
                lapCue != null -> lapCue
                else -> null
            }
            if (msg != null) {
                notice = msg
                noticeUntil = elapsed + 0.95f
            }
            if (ev and 7 != 0) damage = 0.21f
            feedback = feedback || ev and (31 or 4096 or 32 or 131072) != 0
            if (sample.raceFinished) ended = true
        }
        return feedback
    }

    private fun sendInput(nowSec: Float, held: Int, pressed: Int, steer: Float, gas: Float, brake: Float) {
        inputSeq++
        clientTick++
        lastInputSendSec = nowSec
        lastSentHeld = held
        controller.sendInputFrame(inputSeq, clientTick, held, pressed, steer, gas, brake)
    }

    fun status(riderTags: List<RiderTag>): Hud {
        val ui = controller.state.value
        val zh = ui.zh
        val s = data
        val localSlot = ui.localSlot.coerceIn(0, 7)
        val viewSlot = currentViewSlot()
        val viewBase = 8 + 32 * viewSlot
        val localBase = 8 + 32 * localSlot
        val localFinished = s[localBase + 30] > 0f
        val activeSlots = (0 until 8).filter { ((activeMask ushr it) and 1) != 0 }
        val activeCount = activeSlots.size.coerceAtLeast(1)

        // Compute distance gap ahead & behind relative to localSlot
        val localS = s[localBase + 9]
        var gapAheadM = -1
        var gapBehindM = -1
        for (i in activeSlots) {
            if (i == localSlot) continue
            val ds = s[8 + 32 * i + 9] - localS
            if (ds > 0.5f) {
                val m = ds.roundToInt()
                if (gapAheadM < 0 || m < gapAheadM) gapAheadM = m
            } else if (ds < -0.5f) {
                val m = (-ds).roundToInt()
                if (gapBehindM < 0 || m < gapBehindM) gapBehindM = m
            }
        }

        val sample = lastSample
        val ch = sample?.challenge
        val braking = ch?.brakeNow == true
        val driftCharge = (ch?.driftCharge ?: 0f).coerceIn(0f, 1f)
        val corner = if (ch != null && plan.setup.guide && s[0] > 0.8f && s[viewBase + 22] == 0f &&
            ch.turnSpeed != 0f && ch.turnDistance <= max(75f, s[viewBase + 8] * 2.15f)) {
            val dir = if (ch.turnSpeed < 0f) "↰" else "↱"
            val dist = if (braking) (if (zh) "刹车" else "BRAKE") else "${ceil(ch.turnDistance / 5f).toInt() * 5} m"
            "$dir  ${(abs(ch.turnSpeed) / 5f).roundToInt() * 5} km/h   $dist"
        } else ""

        val cue = when {
            ui.phase == RoomPhase.LOADING -> if (zh) "等待全员加载…" else "WAITING FOR PLAYERS…"
            ui.phase == RoomPhase.COUNTDOWN -> if (launchArmed) (if (zh) "已蓄力" else "LAUNCH ARMED") else ui.countdownCount.coerceIn(1, 3).toString()
            elapsed < noticeUntil -> notice
            else -> ""
        }
        val lamp = when {
            ui.phase == RoomPhase.COUNTDOWN -> ui.countdownCount.coerceIn(1, 3)
            ui.phase == RoomPhase.RACING && s[0] < 0.72f -> -1
            else -> 0
        }

        val dots = FloatArray(8) { s[17 + 32 * it] }
        val slots = if (ui.slots.size == 8) ui.slots else loading.slots
        val dotColors = IntArray(8) { i ->
            val info = slots.getOrNull(i)
            if (info != null) paint[info.paint.coerceIn(0, paint.lastIndex)] else riders[i]
        }
        val spectatingName = if (localFinished && viewSlot != localSlot) {
            slots.getOrNull(viewSlot)?.nickname?.ifEmpty { names[viewSlot] } ?: names[viewSlot]
        } else ""

        val graceLeft = if (sample != null && sample.graceLeft > 0f) {
            sample.graceLeft
        } else if (ui.phase == RoomPhase.FINISH_GRACE && ui.graceEndsAtMs > 0L) {
            val nowServerMs = System.currentTimeMillis() + ui.serverTimeOffsetMs
            ((ui.graceEndsAtMs - nowServerMs) / 1000f).coerceAtLeast(0f)
        } else 0f

        val pos = sample?.position ?: s[1].toInt().coerceIn(1, activeCount)
        val lap = s[viewBase + 29].toInt().coerceIn(1, plan.setup.laps)

        return Hud(
            text = if (zh) "P$pos / $activeCount  ·  第 $lap / ${plan.setup.laps} 圈" else "P$pos / $activeCount  ·  LAP $lap/${plan.setup.laps}",
            boost = s[viewBase + 16] > 0f,
            cue = cue,
            corner = corner,
            brake = braking,
            countdownLamp = lamp,
            hp = s[viewBase + 13],
            nitro = s[viewBase + 15],
            driftCharge = driftCharge,
            progress = (s[viewBase + 9] / (road.length * plan.setup.laps)).coerceIn(0f, 1f),
            speed = (s[viewBase + 8] * 3.6f).toInt(),
            slip = s[viewBase + 12],
            timer = s[0],
            position = pos,
            lap = lap,
            laps = plan.setup.laps,
            weapon = s[viewBase + 17].toInt().coerceIn(0, 3),
            item = s[viewBase + 20].toInt().coerceIn(0, 4),
            events = lastLocalEvents,
            road = road,
            dots = dots,
            tags = if (riderTags.isEmpty()) emptyList() else riderTags.toList(),
            endedWon = ended && pos == 1,
            online = true,
            pingMs = ui.pingMs,
            graceLeft = graceLeft,
            localFinished = localFinished,
            spectatingName = spectatingName,
            gapAheadM = gapAheadM,
            gapBehindM = gapBehindM,
            activeMask = activeMask,
            activeCount = activeCount,
            dotColors = dotColors,
            localSlot = localSlot,
            viewSlot = viewSlot,
            combatEnabled = loading.combatEnabled,
        )
    }
}

/** CPU-only state. Created for a new race, initialized on its first GL frame. */
internal class MotoRound(val plan: RacePlan) : AutoCloseable {
    private lateinit var circuit: Circuit
    lateinit var road: Road
        private set
    lateinit var gates: FloatArray
        private set
    lateinit var data: FloatArray
        private set
    var countdown = if (plan.replay) 0f else 3f
        private set
    var elapsed = 0f
        private set
    var podiumTime = 0f
        private set
    var damage = 0f
        private set
    var tone = 0
        private set
    var ended = false
        private set
    var pace: FloatArray? = null
        private set
    private var armed = false
    private var result: RaceResult? = null
    private var recording: Trace? = null
    private var reference: Trace? = null
    private val ghost = FloatArray(6)
    private var guidanceBuf = floatArrayOf()
    private var lastEvents = 0
    private var notice = ""
    private var noticeUntil = 0f
    private val speedHistory = ArrayList<Float>(512)
    private var ghostDist = -1f
    private var lastLapSeen = 1
    @Volatile var playback = 1f
    @Volatile var replayOrbit = false

    fun prepare(store: MotoStore) {
        if (::data.isInitialized) return
        val s = plan.setup
        circuit = Circuit(s.track.toUByte())
        circuit.configure(s.track.toUByte(), s.weapon.toUByte(), s.level.toUByte(), s.laps.toUByte(), plan.solo, s.tune.toUByte())
        data = circuit.frame(0.0, 0u, 0u, 0f).floats()
        road = Road(circuit.road().floats(), data[2], data[7])
        gates = circuit.gates().floats()
        if (plan.solo) {
            reference = store.ghost(plan, data[2])
            if (!plan.replay) recording = Trace().apply { record(data, data[9]) }
        }
    }

    override fun close() {
        if (::circuit.isInitialized) circuit.close()
    }

    fun advance(
        store: MotoStore, dt: Float, paused: Boolean, firstFrame: Boolean,
        keys: Int, edge: Int, axis: Float, seek: Float?,
    ): Boolean {
        val track = road
        tone = 0
        if (!paused) elapsed += dt
        if (!paused && !ended) damage = max(0f, damage - dt)
        var feedback = false
        var frameEvents = 0
        val trace = reference
        if (plan.replay) {
            if (trace == null) ended = true
            else {
                val targetSeek = seek
                val time = targetSeek?.let { it * trace.duration } ?: if (paused) data[0] else min(trace.duration, data[0] + dt * playback)
                trace.pose(time, ghost)
                data[0] = time
                data[9] = track.sample(ghost[1], 1) + ghost[4]
                data[15] = ghost[3]
                data[16] = ghost[5]
                data[17] = ghost[1]
                data[18] = ghost[2]
                ended = time >= trace.duration
            }
        } else if (!ended && !paused) {
            val before = countdown
            if (before > 0 && before <= 1 && edge and 16 != 0) armed = true
            countdown = max(0f, before - dt)
            val cueChanged = ceil(countdown) != ceil(before)
            feedback = cueChanged
            if (cueChanged || (countdown == 3f && firstFrame)) tone = if (countdown > 0) 440 else 880
            if (countdown == 0f) {
                val gas = if (plan.setup.auto) 4 else 0
                val launch = if (before > 0 && armed) 512 else 0
                val turn = axis * (1f + (plan.setup.sensitivity - 1) * .42f * (1f - abs(axis)))
                data = circuit.frame((dt - before).toDouble(), ((keys and 127) or gas).toUInt(), (edge or launch).toUInt(), turn).floats(data)
                if (plan.solo) recording?.record(data, track.sample(data[17], 1))
                if (data[0] >= speedHistory.size * 0.2f) speedHistory.add(data[16] * 3.6f)
                val events = data[32].toInt()
                frameEvents = events
                val curLap = data[37].toInt()
                val lapCue = if (curLap > lastLapSeen) { lastLapSeen = curLap; "第 $curLap 圈" } else null
                tone = when {
                    events and 2 != 0 -> 145
                    events and (4 or 1) != 0 -> 165
                    events and 131072 != 0 -> 920
                    events and 65536 != 0 -> 880
                    events and 4096 != 0 -> 820
                    events and 16 != 0 -> 680
                    events and 8 != 0 -> 266
                    events and 512 != 0 -> 540
                    events and 16384 != 0 -> 960
                    else -> tone
                }
                val message = when {
                    events and 32768 != 0 -> "完美起步"
                    events and 131072 != 0 -> "漂移涡轮！"
                    events and 65536 != 0 -> "精准压弯  +12 氮气"
                    events and 4096 != 0 -> "加速门  +14"
                    events and 16384 != 0 -> "尾流超车"
                    events and 8192 != 0 -> "尾流加速"
                    events and 2 != 0 -> "摔车"
                    events and 8 != 0 -> "命中"
                    events and 16 != 0 -> "获得补给"
                    events and 32 != 0 -> "电磁脉冲"
                    events and 64 != 0 -> "车身修复"
                    before > 0 -> "GO!"
                    lapCue != null -> lapCue
                    else -> null
                }
                if (message != null) {
                    notice = message
                    noticeUntil = elapsed + 0.95f
                }
                if (events and 7 != 0) damage = 0.21f
                feedback = feedback || events and (31 or 4096 or 32 or 131072) != 0
                ended = data[4] > 0
                if (ended) result = store.finish(plan, data, circuit.results().floats(), recording)
            }
        }
        lastEvents = frameEvents
        pace = if (!plan.replay && trace != null && data[0] <= trace.duration) {
            trace.pose(data[0], ghost)
            ghostDist = ghost[1]
            ghost
        } else {
            ghostDist = -1f
            null
        }
        if (ended && !plan.replay) podiumTime += dt
        return feedback
    }

    fun status(riderTags: List<RiderTag>, includeHistory: Boolean): Hud {
        val s = data
        val item = s[28].toInt()
        val delta = if (plan.solo && !plan.replay) reference?.let {
            ((s[0] - it.atDistance(s[17])) * 1000f).roundToInt()
        } else null
        val summary = when {
            plan.replay -> if (reference == null) "回放无效，请重新挑战" else "幽灵回放  ${raceTime(reference!!.duration)}"
            plan.solo -> delta?.let { "幽灵  ${if (it > 0) "+" else "−"}${abs(it)} ms" } ?: "计时挑战  首次挑战"
            else -> "第 ${s[1].toInt()} / 8  ·  ${s[37].toInt()} / ${s[3].toInt()} 圈"
        }
        val cue = when {
            countdown > 0f -> if (armed) "已蓄力" else ceil(countdown).toInt().toString()
            elapsed < noticeUntil -> notice
            else -> ""
        }
        val lamp = when {
            countdown > 0f -> ceil(countdown).toInt().coerceIn(1, 3)
            !plan.replay && s[0] < 0.72f -> -1
            else -> 0
        }
        val dots = FloatArray(if (plan.solo) 1 else 8) { s[17 + 32 * it] }
        val note = if (plan.replay) null else circuit.guidance().let { raw ->
            guidanceBuf = raw.floats(guidanceBuf)
            guidanceBuf
        }
        val braking = note != null && note[2] > 0f
        val driftCharge = (note?.getOrNull(5) ?: 0f).coerceIn(0f, 1f)
        val corner = if (note != null && plan.setup.guide && s[0] > .8f && s[30] == 0f &&
            note[1] != 0f && note[0] <= max(75f, s[16] * 2.15f)) {
            val direction = if (note[1] < 0f) "↰" else "↱"
            val distance = if (braking) "刹车" else "${ceil(note[0] / 5f).toInt() * 5} m"
            "$direction  ${(abs(note[1]) / 5f).roundToInt() * 5} km/h   $distance"
        } else ""
        val won = ended && !plan.solo && result?.order?.firstOrNull() == 0
        val history = if (ended && includeHistory) {
            speedHistory.toFloatArray()
        } else floatArrayOf()
        return Hud(
            text = summary,
            boost = s[24] > 0f,
            result = result,
            cue = cue,
            corner = corner,
            brake = braking,
            apexes = if (note != null) "精准压弯  ${note[3].toInt()} / ${(note[4] * s[3]).toInt()}" else "",
            countdownLamp = lamp,
            hp = s[21],
            nitro = s[23],
            driftCharge = driftCharge,
            progress = if (plan.replay && reference != null) (s[0] / reference!!.duration).coerceIn(0f, 1f) else (s[17] / (s[2] * s[3])).coerceIn(0f, 1f),
            speed = (s[16] * 3.6f).toInt(),
            slip = s[20],
            timer = s[0],
            position = s[1].toInt(),
            lap = s[37].toInt(),
            laps = s[3].toInt(),
            weapon = s[25].toInt(),
            item = item,
            events = lastEvents,
            road = road,
            dots = dots,
            ghostDist = ghostDist,
            tags = if (riderTags.isEmpty()) emptyList() else riderTags.toList(),
            history = history,
            deltaMs = delta,
            endedWon = won,
        )
    }
}

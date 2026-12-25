package dev.wasmdemo.lab

import androidx.lifecycle.ViewModel
import dev.wasmdemo.nativecore.Circuit
import kotlin.math.*

/** Scoped to the Moto navigation entry. A surface can leave without ending a race. */
internal class RaceSession : ViewModel() {
    var round: MotoRound? = null
        private set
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

    @Synchronized fun reset(token: Any, plan: RacePlan?): Int {
        if (owner !== token) return generation
        round?.close()
        round = plan?.let(::MotoRound)
        return ++generation
    }

    @Synchronized override fun onCleared() {
        owner = null
        round?.close()
        round = null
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

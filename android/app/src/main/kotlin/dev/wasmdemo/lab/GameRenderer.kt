package dev.wasmdemo.lab

import android.content.res.AssetManager
import android.opengl.EGL14
import android.opengl.GLSurfaceView
import android.util.Log
import dev.wasmdemo.nativecore.Battle
import dev.wasmdemo.nativecore.Circuit
import dev.wasmdemo.nativecore.Sandbox
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

internal fun ByteArray.floats(reuse: FloatArray = floatArrayOf()): FloatArray {
    val out = if (reuse.size == size / 4) reuse else FloatArray(size / 4)
    ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
    return out
}

internal data class Hud(
    val text: String = "",
    val fps: Int = 0,
    val ended: Boolean = false,
    val cooldowns: List<Float> = emptyList(),
    val failed: Boolean = false,
    val result: RaceResult? = null,
    val cue: String = "",
    val corner: String = "",
    val brake: Boolean = false,
    val apexes: String = "",
    val countdownLamp: Int = 0, // 3,2,1 = red lights, -1 = GO green, 0 = hidden
    val hp: Float = 100f,
    val nitro: Float = 0f,
    val driftCharge: Float = 0f,
    val hurt: Boolean = false,
    val progress: Float = 0f,
    val speed: Int = 0,
    val slip: Float = 0f,
    val timer: Float = 0f,
    val ready: Boolean = false,
    val district: String = "",
    val kills: Int = 0,
    val combo: Int = 0,
    val live: Int = 0,
    val position: Int = 1,
    val lap: Int = 1,
    val laps: Int = 1,
    val weapon: Int = 0,
    val item: Int = 0,
    val events: Int = 0,
    val tone: Int = 0,
    val boost: Boolean = false,
    val ms: Float = 0f,
    val generation: Int = 0,
    val road: Road? = null,
    val dots: FloatArray? = null,
    val ghostDist: Float = -1f,
    val tags: List<RiderTag> = emptyList(),
    val history: FloatArray = floatArrayOf(),
    val deltaMs: Int? = null,
    val endedWon: Boolean = false,
)

private data class Restart(val plan: RacePlan?, val generation: Int)

internal class GameRenderer(
    private val mode: Experiment,
    assets: AssetManager,
    instanced: Boolean,
    private val store: MotoStore,
    private val onFirstFrame: () -> Unit = {},
    private val onFpsSample: (Int) -> Unit = {},
    private val report: (Hud, Boolean) -> Unit,
) : GLSurfaceView.Renderer, AutoCloseable {
    private val graphics = Graphics(assets, instanced)
    @Volatile private var glReady = false
    @Volatile private var firstFrameSent = false
    private var sandbox: Sandbox? = null
    private var arena: Battle? = null
    private var race: Circuit? = null
    private var road: Road? = null
    private var previewRoadId = -1
    private var gates = floatArrayOf()
    private var data = floatArrayOf()
    private var guidanceBuf = floatArrayOf()
    private var last = 0L
    private var notified = 0L
    private var frames = 0
    private var sampleStart = 0L
    private var fps = 0
    private var simTime = 0L
    private var simMs = 0f
    private var ended = false
    private var failed = false
    private var historySent = false
    private val held = AtomicInteger()
    private val pressed = AtomicInteger()
    private val restart = AtomicReference<Restart?>(Restart(null, 0))
    private var active = Restart(null, 0)
    private var population = 50
    private var wave = 0f
    private var radius = 0f
    private var face = 0f
    private var ready = true
    private val seek = AtomicReference<Float?>(null)
    fun seek(fraction: Float) = seek.set(fraction.coerceIn(0f, 1f))
    private var elapsed = 0f
    private var podiumTime = 0f
    private var damage = 0f
    private var countdown = 0f
    private var armed = false
    private var result: RaceResult? = null
    private var recording: Trace? = null
    private var reference: Trace? = null
    private val ghost = FloatArray(6)
    private var tone = 0
    private var lastEvents = 0
    private var notice = ""
    private var noticeUntil = 0f
    private val speedHistory = ArrayList<Float>(512)
    private val riderTags = ArrayList<RiderTag>(8)
    private var ghostDist = -1f
    private var lastLapSeen = 1

    @Volatile var density = 50
    @Volatile var yaw = 0f
    @Volatile var pitch = 0.24f
    @Volatile var angle = 0f
    @Volatile var preview = store.setup()
    @Volatile var garageDetail = false
    @Volatile var showTracks = false
    @Volatile var playback = 1f
    @Volatile var replayOrbit = false
    @Volatile var qualityTier = 2
    @Volatile var steer = 0f
    @Volatile var touchAxis: Float? = null
    @Volatile var forward = 0f
    @Volatile var gravity = -9.81f
    @Volatile var paused = true
        @Synchronized set(value) {
            field = value
            last = 0L
            frames = 0
            simTime = 0L
            sampleStart = System.nanoTime()
        }

    fun input(bit: Int, down: Boolean) {
        held.getAndUpdate { if (down) it or bit else it and bit.inv() }
        if (down) pressed.getAndUpdate { it or bit }
    }

    fun clearInput() {
        held.set(0)
        pressed.set(0)
        steer = 0f
        touchAxis = null
        forward = 0f
    }

    fun reset(plan: RacePlan?, generation: Int) {
        clearInput()
        restart.set(Restart(plan, generation))
    }

    @Synchronized override fun close() {
        sandbox?.close(); sandbox = null
        arena?.close(); arena = null
        race?.close(); race = null
    }

    fun releaseGl() {
        // Only issue GL delete calls when an EGL context is actually current on this thread.
        if (!glReady) return
        if (EGL14.eglGetCurrentContext() == EGL14.EGL_NO_CONTEXT) {
            glReady = false
            return
        }
        glReady = false
        try {
            graphics.dispose()
        } catch (e: RuntimeException) {
            Log.w("RustArcade", "GL release skipped", e)
        }
    }

    private fun start(request: Restart) {
        close()
        active = request
        ready = true
        seek.set(null)
        ended = false
        historySent = false
        elapsed = 0f
        podiumTime = 0f
        last = 0L
        notified = 0L
        data = floatArrayOf()
        result = null
        damage = 0f
        noticeUntil = 0f
        lastEvents = 0
        speedHistory.clear()
        riderTags.clear()
        ghostDist = -1f
        lastLapSeen = 1
        when (mode) {
            Experiment.PHYSICS -> sandbox = Sandbox()
            Experiment.ARENA -> {
                wave = 0f
                yaw = 0f
                pitch = 0.24f
                face = 0f
                population = density
                arena = Battle(population.toUInt())
            }
            Experiment.MOTO -> {
                recording = null
                reference = null
                road = null
                graphics.resetMotoFx()
                val plan = request.plan ?: return
                val s = plan.setup
                countdown = if (plan.replay) 0f else 3f
                armed = false
                val r = Circuit(s.track.toUByte())
                race = r
                r.configure(s.track.toUByte(), s.weapon.toUByte(), s.level.toUByte(), s.laps.toUByte(), plan.solo, s.tune.toUByte())
                data = r.frame(0.0, 0u, 0u, 0f).floats()
                road = Road(r.road().floats(), data[2], data[7])
                gates = r.gates().floats()
                if (plan.solo) {
                    reference = store.ghost(plan, data[2])
                    if (!plan.replay) recording = Trace().apply { record(data, data[9]) }
                }
            }
            else -> error("Unsupported scene")
        }
    }

    private fun fail(error: Throwable) {
        failed = true
        Log.e("RustArcade", "Scene failed", error)
        report(Hud("本机无法启动该实验", failed = true, ended = true, generation = active.generation), false)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            graphics.init()
            glReady = true
            previewRoadId = -1
        } catch (e: Exception) {
            glReady = false
            fail(e)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = graphics.resize(width, height)

    private fun battle(a: Battle, dt: Float, actions: Int): Boolean {
        val n = density
        if (population != n) {
            population = n
            a.population(n.toUInt())
        }
        val hp = data.getOrNull(2) ?: 100f
        val heading = yaw
        val x = if (actions and 48 == 0) steer else ((actions shr 5 and 1) - (actions shr 4 and 1)).toFloat()
        val z = if (actions and 192 == 0) forward else ((actions shr 7 and 1) - (actions shr 6 and 1)).toFloat()
        if (actions != 0 || x != 0f || z != 0f) ready = false
        if (ready) face = heading
        val start = System.nanoTime()
        data = a.frame(if (ready) 0f else dt, x, z, (actions and 15).toUInt(), heading).floats(data)
        simTime += System.nanoTime() - start
        val moving = x != 0f || z != 0f
        if (moving) face = heading + atan2(-x, -z)
        val fired = data[5].toInt()
        tone = when {
            fired and 8 != 0 -> 125
            fired and 4 != 0 -> 205
            fired and 2 != 0 -> 740
            fired and 1 != 0 -> 560
            data[2] < hp -> 165
            else -> 0
        }
        if (!moving && fired and 1 != 0) {
            var near = Float.MAX_VALUE
            for (i in 12 until data.size step 4) {
                val d = data[i] * data[i] + data[i + 1] * data[i + 1]
                if (data[i + 2] > 0 && d < near) {
                    near = d
                    face = atan2(-data[i], -data[i + 1])
                }
            }
        }
        wave = max(0f, wave - dt * 1.8f)
        if (fired and 14 != 0) {
            wave = 1f
            radius = if (fired and 8 != 0) 34f else if (fired and 4 != 0) 15f else 5f
            graphics.arenaShake(if (radius > 10f) 0.28f else 0.12f)
        }
        if (data[2] < hp) {
            damage = 0.26f
            graphics.arenaShake(0.18f)
        }
        ended = data[2] <= 0
        graphics.arena(data, elapsed, dt, heading, pitch, face, moving, wave, radius)
        return fired and 14 != 0 || data[2] < hp
    }

    private fun drive(r: Circuit, plan: RacePlan, dt: Float, keys: Int, edge: Int): Boolean {
        val track = road!!
        val start = System.nanoTime()
        var feedback = false
        var frameEvents = 0
        val trace = reference
        if (plan.replay) {
            if (trace == null) ended = true
            else {
                val targetSeek = seek.getAndSet(null)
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
            if (cueChanged || (countdown == 3f && frames == 0)) tone = if (countdown > 0) 440 else 880
            if (countdown == 0f) {
                val gas = if (plan.setup.auto) 4 else 0
                val launch = if (before > 0 && armed) 512 else 0
                val axis = touchAxis ?: steer
                val turn = axis * (1f + (plan.setup.sensitivity - 1) * .42f * (1f - abs(axis)))
                data = r.frame((dt - before).toDouble(), ((keys and 127) or gas).toUInt(), (edge or launch).toUInt(), turn).floats(data)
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
                if (ended) result = store.finish(plan, data, r.results().floats(), recording)
            }
        }
        lastEvents = frameEvents
        val pace = if (!plan.replay && trace != null && data[0] <= trace.duration) {
            trace.pose(data[0], ghost)
            ghostDist = ghost[1]
            ghost
        } else {
            ghostDist = -1f
            null
        }
        simTime += System.nanoTime() - start
        if (ended && !plan.replay) podiumTime += dt
        val stepDt = if (paused || (ended && !plan.replay)) 0f else dt
        graphics.moto(
            data, track, gates, plan, pace, countdown, stepDt, elapsed,
            podium = ended && !plan.replay, podiumTime = podiumTime,
            replayOrbit = replayOrbit, tier = qualityTier, outTags = riderTags,
        )
        return feedback
    }

    @Synchronized override fun onDrawFrame(gl: GL10?) {
        if (failed) return
        try {
            restart.getAndSet(null)?.let { start(it) }
            val now = System.nanoTime()
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
            val simDt = if (paused || ended) 0f else dt
            if (last == 0L) {
                sampleStart = now; frames = 0; simTime = 0L; fps = 0; simMs = 0f
            }
            last = now
            elapsed += if (mode == Experiment.MOTO && active.plan == null) dt else if (paused) 0f else dt
            damage = max(0f, damage - simDt)
            tone = 0
            val keys = held.get()
            val edge = if (simDt == 0f && !paused && !ended) 0 else pressed.getAndSet(0)
            val feedback = when (mode) {
                Experiment.PHYSICS -> {
                    data = sandbox!!.frame(simDt, edge and 1 != 0, gravity).floats(data)
                    graphics.physics(data)
                    if (edge != 0) tone = 180
                    edge != 0
                }
                Experiment.ARENA -> battle(arena!!, simDt, keys or edge)
                else -> {
                    val plan = active.plan
                    if (plan == null) {
                        val cfg = preview
                        if (showTracks && previewRoadId != cfg.track) {
                            Circuit(cfg.track.toUByte()).use { c ->
                                val raw = c.road().floats()
                                val sample = c.frame(0.0, 0u, 0u, 0f).floats()
                                graphics.setPreviewRoad(cfg.track, Road(raw, sample[2], sample[7]))
                                previewRoadId = cfg.track
                            }
                        }
                        graphics.garage(cfg, angle, showTracks, garageDetail, dt.coerceAtMost(0.05f), elapsed)
                        if (!firstFrameSent) {
                            firstFrameSent = true
                            onFirstFrame()
                        }
                        return
                    }
                    drive(race!!, plan, if (plan.replay) dt else simDt, keys, edge)
                }
            }
            if (!firstFrameSent) {
                firstFrameSent = true
                onFirstFrame()
            }
            frames++
            if (now - sampleStart >= 1_000_000_000L) {
                fps = (frames * 1e9 / (now - sampleStart)).roundToInt()
                simMs = simTime / 1e6f / frames
                frames = 0
                simTime = 0L
                sampleStart = now
                if (!paused && !ended) onFpsSample(fps)
            }
            val replayTick = active.plan?.replay == true && now - notified > 60_000_000L
            if (feedback || ended || tone != 0 || now - notified > 85_000_000L || replayTick) {
                report(status().copy(fps = fps, ended = ended, tone = tone, ms = simMs, hurt = damage > 0f, generation = active.generation), feedback)
                notified = now
            }
        } catch (e: Exception) {
            fail(e)
        } catch (e: LinkageError) {
            fail(e)
        }
    }

    private fun status(): Hud {
        val s = data
        if (mode == Experiment.PHYSICS) {
            return Hud("36 个刚体  ·  重力 ${if (gravity == 0f) "0" else "9.81"} m/s²")
        }
        if (mode == Experiment.ARENA) {
            val live = (12 until s.size step 4).count { s[it + 3] == 0f }
            val distName = district(s[0], s[1])
            return Hud(
                "$distName  击败 ${s[3].toInt()}  ×${s[4].toInt()}",
                ready = ready,
                district = distName,
                kills = s[3].toInt(),
                combo = s[4].toInt(),
                live = live,
                cooldowns = (8..11).map { s[it] },
                hp = s[2],
            )
        }
        val plan = active.plan!!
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
        val note = if (plan.replay) null else race?.guidance()?.let { raw ->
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
        val history = if (ended && !historySent) {
            historySent = true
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

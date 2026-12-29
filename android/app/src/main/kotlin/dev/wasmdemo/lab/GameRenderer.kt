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
    // Online multiplayer fields
    val online: Boolean = false,
    val pingMs: Int = 0,
    val graceLeft: Float = 0f,
    val localFinished: Boolean = false,
    val spectatingName: String = "",
    val gapAheadM: Int = -1,
    val gapBehindM: Int = -1,
    val activeMask: Int = 0xFF,
    val activeCount: Int = 8,
    val dotColors: IntArray? = null,
    val localSlot: Int = 0,
    val viewSlot: Int = 0,
    val combatEnabled: Boolean = true,
)

internal class GameRenderer(
    private val mode: Experiment,
    private val assets: AssetManager,
    private val instanced: Boolean,
    private val store: MotoStore,
    private val session: RaceSession?,
    private val onFirstFrame: () -> Unit = {},
    private val onFpsSample: (Int) -> Unit = {},
    private val report: (Hud, Boolean) -> Unit,
) : GLSurfaceView.Renderer, AutoCloseable {
    private lateinit var graphics: Graphics
    @Volatile private var glReady = false
    @Volatile private var firstFrameSent = false
    private var sandbox: Sandbox? = null
    private var arena: Battle? = null
    private val owner = session?.attach()
    private var previewRoadId = -1
    private var data = floatArrayOf()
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
    private val restart = AtomicInteger(0)
    private var activeGeneration = -1
    private var closed = false
    private var population = 50
    private var wave = 0f
    private var radius = 0f
    private var face = 0f
    private var ready = true
    private val seek = AtomicReference<Float?>(null)
    fun seek(fraction: Float) = seek.set(fraction.coerceIn(0f, 1f))
    private var elapsed = 0f
    private var damage = 0f
    private var tone = 0
    private val riderTags = ArrayList<RiderTag>(8)

    @Volatile var density = 50
    @Volatile var yaw = 0f
    @Volatile var pitch = 0.24f
    @Volatile var angle = 0f
    @Volatile var preview = store.setup()
    @Volatile var garageDetail = false
    @Volatile var showTracks = false
    @Volatile var qualityTier = 2
    @Volatile var steer = 0f
    @Volatile var touchAxis: Float? = null
    @Volatile var forward = 0f
    @Volatile var gravity = -9.81f
    @Volatile var onlineMenuOpen = false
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

    fun reset(plan: RacePlan?): Int {
        clearInput()
        return session?.reset(owner!!, plan) ?: restart.incrementAndGet()
    }

    fun startOnline(loading: ServerMsg.RaceLoading, setup: Setup): Int {
        clearInput()
        return session?.startOnline(owner!!, loading, setup) ?: restart.incrementAndGet()
    }

    fun clearOnline(): Int {
        clearInput()
        return session?.clearOnline(owner!!) ?: restart.incrementAndGet()
    }

    @Synchronized override fun close() {
        closed = true
        session?.detach(owner!!)
        closeExperiments()
    }

    private fun closeExperiments() {
        sandbox?.close(); sandbox = null
        arena?.close(); arena = null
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

    private fun start(generation: Int) {
        closeExperiments()
        activeGeneration = generation
        ready = true
        seek.set(null)
        ended = false
        historySent = false
        elapsed = 0f
        last = 0L
        notified = 0L
        data = floatArrayOf()
        damage = 0f
        riderTags.clear()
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
            Experiment.MOTO -> graphics.resetMotoFx()
            else -> error("Unsupported scene")
        }
    }

    private fun fail(error: Throwable) {
        failed = true
        Log.e("RustArcade", "Scene failed", error)
        report(Hud("本机无法启动该实验", failed = true, ended = true, generation = activeGeneration), false)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            // A new EGL context owns a new set of names. Never delete stale
            // names in the new context, even when the renderer was preserved.
            graphics = Graphics(assets, instanced)
            graphics.init()
            last = 0L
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

    private fun drive(round: MotoRound, dt: Float, keys: Int, edge: Int): Boolean {
        round.prepare(store)
        val start = System.nanoTime()
        val feedback = round.advance(store, dt, paused, frames == 0, keys, edge, touchAxis ?: steer, seek.getAndSet(null))
        simTime += System.nanoTime() - start
        ended = round.ended
        damage = round.damage
        tone = round.tone
        val podium = ended && !round.plan.replay
        graphics.moto(
            round.data, round.road, round.gates, round.plan, round.pace, round.countdown,
            if (paused || podium) 0f else dt, round.elapsed,
            podium = podium, podiumTime = round.podiumTime,
            replayOrbit = round.replayOrbit, tier = qualityTier, outTags = riderTags,
        )
        return feedback
    }

    private fun driveOnline(onlineRound: OnlineRaceRound, dt: Float, nowSec: Float, keys: Int, edge: Int): Boolean {
        onlineRound.prepare()
        val start = System.nanoTime()
        val feedback = onlineRound.advance(dt, nowSec, keys, edge, touchAxis ?: steer, preview, onlineMenuOpen)
        simTime += System.nanoTime() - start
        ended = onlineRound.ended
        damage = onlineRound.damage
        tone = onlineRound.tone
        val roster = onlineRound.buildRoster()
        graphics.moto(
            onlineRound.data, onlineRound.road, onlineRound.gates, onlineRound.plan, null, onlineRound.countdown,
            dt, onlineRound.elapsed,
            podium = false, podiumTime = 0f,
            replayOrbit = false, tier = qualityTier, outTags = riderTags, roster = roster,
        )
        return feedback
    }

    @Synchronized override fun onDrawFrame(gl: GL10?) {
        if (failed || closed || !glReady) return
        if (session != null) session.frameAll(owner!!) { round, onlineRound, generation -> drawFrame(round, onlineRound, generation) }
        else drawFrame(null, null, restart.get())
    }

    private fun drawFrame(round: MotoRound?, onlineRound: OnlineRaceRound?, generation: Int) {
        try {
            if (activeGeneration != generation) start(generation)
            val now = System.nanoTime()
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
            val isOnline = onlineRound != null
            val simDt = if (!isOnline && (paused || ended)) 0f else dt
            if (last == 0L) {
                sampleStart = now; frames = 0; simTime = 0L; fps = 0; simMs = 0f
            }
            last = now
            if (round == null && onlineRound == null) {
                if (mode == Experiment.MOTO || !paused) elapsed += dt
                damage = max(0f, damage - simDt)
            }
            tone = 0
            val keys = held.get()
            val edge = if (!isOnline && simDt == 0f && !paused && !ended) 0 else pressed.getAndSet(0)
            val feedback = when (mode) {
                Experiment.PHYSICS -> {
                    data = sandbox!!.frame(simDt, edge and 1 != 0, gravity).floats(data)
                    graphics.physics(data)
                    if (edge != 0) tone = 180
                    edge != 0
                }
                Experiment.ARENA -> battle(arena!!, simDt, keys or edge)
                else -> {
                    if (onlineRound != null) {
                        driveOnline(onlineRound, dt, now / 1_000_000_000f, keys, edge)
                    } else if (round == null) {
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
                    } else {
                        drive(round, dt, keys, edge)
                    }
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
                if ((!paused || isOnline) && !ended) onFpsSample(fps)
            }
            val replayTick = round?.plan?.replay == true && now - notified > 60_000_000L
            if (notified == 0L || feedback || (ended && !historySent) || tone != 0 || (!ended && now - notified > 85_000_000L) || replayTick) {
                val hud = when {
                    onlineRound != null -> onlineRound.status(riderTags)
                    round != null -> round.status(riderTags, ended && !historySent)
                    else -> status()
                }
                historySent = ended
                report(hud.copy(fps = fps, ended = ended, tone = tone, ms = simMs, hurt = damage > 0f, generation = activeGeneration), feedback)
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
        error("Missing simulation")
    }
}

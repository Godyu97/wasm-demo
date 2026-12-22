package dev.wasmdemo.lab

import android.opengl.GLSurfaceView
import android.util.Log
import dev.wasmdemo.nativecore.Battle
import dev.wasmdemo.nativecore.Circuit
import dev.wasmdemo.nativecore.Sandbox
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

internal fun ByteArray.floats(reuse: FloatArray = floatArrayOf()): FloatArray {
    val out = if (reuse.size == size / 4) reuse else FloatArray(size / 4)
    ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
    return out
}

internal data class Hud(
    val text: String = "",
    val fps: Int = 0,
    val ended: Boolean = false,
    val cooldowns: List<Int> = emptyList(),
    val failed: Boolean = false,
)

internal class GameRenderer(
    private val mode: Experiment,
    private val report: (Hud, Boolean) -> Unit,
) : GLSurfaceView.Renderer, AutoCloseable {
    private val graphics = Graphics()
    private var sandbox: Sandbox? = null
    private var arena: Battle? = null
    private var race: Circuit? = null
    private var road = floatArrayOf()
    private var gates = floatArrayOf()
    private var data = floatArrayOf()
    private var last = 0L
    private var notified = 0L
    private var frames = 0
    private var sampleStart = 0L
    private var fps = 0
    private var flash = 0f
    private var ended = false
    private var failed = false
    private val held = AtomicInteger()
    private val pressed = AtomicInteger()
    private val restart = AtomicInteger(0)
    private val population = 80
    @Volatile
    var paused = true
        @Synchronized
        set(value) {
            field = value
            last = 0L
            frames = 0
            sampleStart = System.nanoTime()
        }

    @Volatile var steer = 0f
    @Volatile var forward = 0f
    @Volatile var gravity = -9.81f

    fun input(bit: Int, down: Boolean) {
        held.getAndUpdate { if (down) it or bit else it and bit.inv() }
        if (down) pressed.getAndUpdate { it or bit }
    }

    fun clearInput() {
        held.set(0)
        pressed.set(0)
        steer = 0f
        forward = 0f
    }

    fun reset(track: Int) {
        clearInput()
        restart.set(track)
    }

    @Synchronized
    override fun close() {
        sandbox?.close()
        arena?.close()
        race?.close()
        sandbox = null
        arena = null
        race = null
    }

    private fun start(track: Int) {
        close()
        ended = false
        flash = 0f
        last = 0L
        notified = 0L
        when (mode) {
            Experiment.PHYSICS -> sandbox = Sandbox()
            Experiment.ARENA -> arena = Battle(population.toUInt())
            Experiment.MOTO -> {
                race = Circuit(track.toUByte())
                road = race!!.road().floats()
                gates = race!!.gates().floats()
            }
            else -> error("Unsupported scene")
        }
    }

    private fun fail(error: Throwable) {
        failed = true
        Log.e("RustArcade", "Scene failed", error)
        report(Hud("本机无法启动该实验", failed = true, ended = true), false)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            graphics.init()
        } catch (e: Exception) {
            fail(e)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) =
        graphics.resize(width, height)

    @Synchronized
    override fun onDrawFrame(gl: GL10?) {
        if (failed) return
        try {
            val track = restart.getAndSet(-1)
            if (track >= 0) start(track)
            val now = System.nanoTime()
            val dt =
                if (paused || ended || last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(.1f)
            last = now
            val keys = held.get()
            val edge = pressed.getAndSet(0)
            var feedback = false
            sandbox?.let {
                data = it.frame(dt, edge and 1 != 0, gravity).floats(data)
                feedback = edge != 0
                graphics.physics(data)
            }
            arena?.let {
                data = it.frame(dt, steer, forward, (keys or edge).toUInt()).floats(data)
                if (data[5] != 0f) {
                    flash = .36f
                    feedback = data[5].toInt() and 14 != 0
                }
                flash -= dt
                ended = data[2] <= 0
                graphics.arena(data, population, flash)
            }
            race?.let {
                data =
                    it.frame(dt.toDouble(), (keys and 31).toUInt(), edge.toUInt(), steer)
                        .floats(data)
                feedback = data[32].toInt() and (31 or 4096) != 0
                ended = data[4] > 0
                graphics.moto(data, road, gates)
            }
            frames++
            if (now - sampleStart >= 1_000_000_000) {
                fps = (frames * 1e9 / (now - sampleStart)).toInt()
                frames = 0
                sampleStart = now
            }
            if (data.isNotEmpty() && (feedback || ended || now - notified > 150_000_000)) {
                val cooldowns =
                    if (arena == null) emptyList()
                    else
                        (8..11).map {
                            kotlin.math.ceil(data[it]).toInt()
                        }
                report(Hud(status(), fps, ended, cooldowns), feedback)
                notified = now
            }
        } catch (e: Exception) {
            fail(e)
        } catch (e: LinkageError) {
            fail(e)
        }
    }

    private fun status() =
        when (mode) {
            Experiment.PHYSICS -> "36 个刚体    ·    重力 ${if (gravity == 0f) "0" else "9.81"} m/s²"
            Experiment.ARENA ->
                "生命 ${data[2].toInt()}    击败 ${data[3].toInt()}    连击 ×${data[4].toInt()}"
            else -> {
                val item = listOf("无", "氮气", "油污", "电磁脉冲", "修复")[data[28].toInt()]
                val weapon = listOf("拳", "踢", "链", "棒")[data[25].toInt()]
                "${(data[16]*3.6).toInt()} km/h   第 ${data[1].toInt()} / 8   ${(data[17]*100/data[2]).toInt()}%\n" +
                    "耐久 ${data[21].toInt()}   氮气 ${data[23].toInt()}   $weapon · $item"
            }
        }
}

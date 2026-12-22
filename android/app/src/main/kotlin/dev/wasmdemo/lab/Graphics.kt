package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

// Unit meshes are shared by all three scenes. Keep geometry and matrix scratch
// space on the GL thread and reuse them across frames.
private class Mesh(private val vertices: FloatBuffer) {
    fun draw() {
        vertices.position(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 16, vertices)
        vertices.position(3)
        glVertexAttribPointer(1, 1, GL_FLOAT, false, 16, vertices)
        glDrawArrays(GL_TRIANGLES, 0, vertices.capacity() / 4)
    }
}

private fun mesh(count: Int, fill: FloatBuffer.() -> Unit): Mesh {
    val data = ByteBuffer.allocateDirect(count * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
    data.fill()
    check(data.position() == data.capacity())
    return Mesh(data)
}

private fun cube() =
    mesh(36) {
        for (axis in 0..2) for (side in listOf(-1, 1)) {
            for (corner in intArrayOf(0, 1, 3, 0, 3, 2)) {
                val v = FloatArray(3)
                v[axis] = side * .5f
                v[(axis + 1) % 3] = if (corner and 1 == 0) -.5f else .5f
                v[(axis + 2) % 3] = if (corner and 2 == 0) -.5f else .5f
                put(v)
                    .put(
                        when (axis) {
                            1 -> if (side == 1) 1f else .38f
                            2 -> .78f
                            else -> .57f
                        }
                    )
            }
        }
    }

private fun sphere() =
    mesh(16 * 10 * 6) {
        for (a in 0 until 16) for (b in 0 until 10) {
            for (corner in intArrayOf(0, 1, 3, 0, 3, 2)) {
                val u = (a + corner % 2) * PI / 8
                val v = (b + corner / 2 - 5) * PI / 10
                val x = (cos(u) * cos(v)).toFloat()
                val y = sin(v).toFloat()
                val z = (sin(u) * cos(v)).toFloat()
                put(x / 2).put(y / 2).put(z / 2).put(.64f + .36f * (y * .8f + z * .48f - x * .35f))
            }
        }
    }

internal class Graphics {
    private val cube = cube()
    private val ball = sphere()
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val camera = FloatArray(16)
    private val local = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var transform = 0
    private var tint = 0
    private var aspect = 1f

    private fun shader(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        val status = IntArray(1)
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { glGetShaderInfoLog(shader) }
        return shader
    }

    fun init() {
        val vertex =
            shader(
                GL_VERTEX_SHADER,
                """
            attribute vec3 position;
            attribute float light;
            uniform mat4 mvp;
            uniform vec3 tint;
            varying vec3 color;
            void main() {
                gl_Position = mvp * vec4(position, 1.);
                float fog = smoothstep(28., 142., gl_Position.w);
                color = mix(light * tint, vec3(.13,.10,.26), fog);
            }
        """,
            )
        val fragment =
            shader(
                GL_FRAGMENT_SHADER,
                """
            precision mediump float;
            varying vec3 color;
            void main() { gl_FragColor = vec4(color, 1.); }
        """,
            )
        val program = glCreateProgram()
        glAttachShader(program, vertex)
        glAttachShader(program, fragment)
        glBindAttribLocation(program, 0, "position")
        glBindAttribLocation(program, 1, "light")
        glLinkProgram(program)
        glDeleteShader(vertex)
        glDeleteShader(fragment)
        val status = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { glGetProgramInfoLog(program) }
        glUseProgram(program)
        transform = glGetUniformLocation(program, "mvp")
        tint = glGetUniformLocation(program, "tint")
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        glEnable(GL_DEPTH_TEST)
        glClearColor(.13f, .10f, .26f, 1f)
    }

    fun resize(w: Int, h: Int) {
        glViewport(0, 0, w, h)
        aspect = w.toFloat() / h.coerceAtLeast(1)
    }

    fun camera(x: Float, y: Float, z: Float, tx: Float, ty: Float, tz: Float) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(projection, 0, if (aspect < 1) 68f else 51f, aspect, .15f, 180f)
        Matrix.setLookAtM(view, 0, x, y, z, tx, ty, tz, 0f, 1f, 0f)
        Matrix.multiplyMM(camera, 0, projection, 0, view, 0)
        origin(0f, 0f, 0f)
    }

    fun origin(x: Float, y: Float, z: Float, yaw: Float = 0f, pitch: Float = 0f) {
        Matrix.setIdentityM(local, 0)
        Matrix.translateM(local, 0, x, y, z)
        if (yaw != 0f) Matrix.rotateM(local, 0, yaw * 57.29578f, 0f, 1f, 0f)
        if (pitch != 0f) Matrix.rotateM(local, 0, pitch * 57.29578f, 1f, 0f, 0f)
    }

    fun pose(data: FloatArray, i: Int) {
        val x = data[i + 3]
        val y = data[i + 4]
        val z = data[i + 5]
        val w = data[i + 6]
        origin(data[i], data[i + 1], data[i + 2])
        local[0] = 1 - 2 * (y * y + z * z)
        local[1] = 2 * (x * y + z * w)
        local[2] = 2 * (x * z - y * w)
        local[4] = 2 * (x * y - z * w)
        local[5] = 1 - 2 * (x * x + z * z)
        local[6] = 2 * (y * z + x * w)
        local[8] = 2 * (x * z + y * w)
        local[9] = 2 * (y * z - x * w)
        local[10] = 1 - 2 * (x * x + y * y)
    }

    fun shape(
        x: Float,
        y: Float,
        z: Float,
        w: Float,
        h: Float,
        d: Float,
        color: Int,
        round: Boolean = false,
    ) {
        Matrix.translateM(model, 0, local, 0, x, y, z)
        Matrix.scaleM(model, 0, w, h, d)
        Matrix.multiplyMM(mvp, 0, camera, 0, model, 0)
        glUniformMatrix4fv(transform, 1, false, mvp, 0)
        glUniform3f(
            tint,
            (color shr 16) / 255f,
            (color shr 8 and 255) / 255f,
            (color and 255) / 255f,
        )
        (if (round) ball else cube).draw()
    }
}

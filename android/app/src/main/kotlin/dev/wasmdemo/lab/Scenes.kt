package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.Matrix

internal const val WHITE = 0xFFF7DA
internal const val AQUA = 0x52FFEB
internal const val PINK = 0xFF478D
internal const val DARK = 0x171632
internal const val GOLD = 0xFFD33E
internal val riders = intArrayOf(0xFF4427, 0x56CFFF, GOLD, 0xC856FF, WHITE, 0x77FF66, PINK, AQUA)

// Upgraded lit Rapier physics demo scene sharing the new ShaderLib pipeline.
internal class PhysicsScene(private val whiteTex: Int) {
    private val boxMesh = StaticMesh(UNIT_BOX.toBuffer(), UNIT_BOX.vertexCount)
    private val ballMesh = StaticMesh(UNIT_SPHERE_HI.toBuffer(), UNIT_SPHERE_HI.vertexCount)
    private val floorMesh: StaticMesh
    private val gridMesh: StaticMesh
    private val boxList = InstanceList(40)
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val idMat = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val m = FloatArray(16)

    init {
        val f = PartsBuilder(36).box(0f, -0.1f, 0f, 100f, 0.2f, 100f, 0x35305A)
        floorMesh = f.build()
        val g = PartsBuilder(2000)
        for (i in -10..10) {
            g.box(3f * i, 0.005f, 0f, 0.04f, 0.01f, 66f, 0x7C6BA8)
            g.box(0f, 0.005f, 3f * i, 66f, 0.01f, 0.04f, 0x7C6BA8)
        }
        gridMesh = g.build()
    }

    fun render(shaders: ShaderLib, data: FloatArray, aspect: Float, instanced: Boolean) {
        glClearColor(0.11f, 0.09f, 0.23f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(proj, 0, if (aspect < 1f) 64f else 48f, aspect, 0.2f, 180f)
        Matrix.setLookAtM(view, 0, 7f, 9f, 15f, 0f, 4.5f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        val lit = shaders.lit
        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, vp, 0)
        glUniform3f(lit.u("uEye"), 7f, 9f, 15f)
        glUniform3f(lit.u("uKeyDir"), 0.45f, 0.8f, 0.55f)
        glUniform3f(lit.u("uKeyCol"), 1.5f, 1.38f, 1.25f)
        glUniform3f(lit.u("uRimDir"), -0.6f, 0.5f, -0.5f)
        glUniform3f(lit.u("uRimCol"), 0.5f, 0.85f, 1.4f)
        glUniform3f(lit.u("uHemiSky"), 0.72f, 0.7f, 1.0f)
        glUniform3f(lit.u("uHemiGround"), 0.22f, 0.18f, 0.35f)
        glUniform4f(lit.u("uFog"), 0.11f, 0.09f, 0.23f, 0.008f)
        glUniform1f(lit.u("uHasNormal"), 0f)
        glUniform1f(lit.u("uUvScale"), 1f)
        glUniform1f(lit.u("uAlphaTest"), 0f)
        glUniform1f(lit.u("uTone"), 1f)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, whiteTex)

        glUniform4f(lit.u("uMat"), 0.82f, 0.05f, 0f, 0f)
        floorMesh.drawSingle(idMat)
        gridMesh.drawSingle(idMat)

        boxList.clear()
        for (i in data.indices step 7) {
            val x = data[i + 3]; val y = data[i + 4]; val z = data[i + 5]; val w = data[i + 6]
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, data[i], data[i + 1], data[i + 2])
            m[0] = 1f - 2f * (y * y + z * z); m[1] = 2f * (x * y + z * w); m[2] = 2f * (x * z - y * w)
            m[4] = 2f * (x * y - z * w); m[5] = 1f - 2f * (x * x + z * z); m[6] = 2f * (y * z + x * w)
            m[8] = 2f * (x * z + y * w); m[9] = 2f * (y * z - x * w); m[10] = 1f - 2f * (x * x + y * y)
            if (i + 7 == data.size) {
                glUniform4f(lit.u("uMat"), 0.22f, 0.35f, 0.9f, 0f)
                ballMesh.drawSingle(m, 1f, 0.28f, 0.55f)
            } else {
                Matrix.scaleM(m, 0, 0.97f, 0.97f, 0.97f)
                boxList.addHex(m, if (i / 35 % 2 == 0) GOLD else AQUA)
            }
        }
        glUniform4f(lit.u("uMat"), 0.44f, 0.14f, 0.3f, 0f)
        boxList.draw(boxMesh.vbo, boxMesh.vertexCount, instanced)
    }

    fun dispose() {
        boxMesh.dispose(); ballMesh.dispose(); floorMesh.dispose(); gridMesh.dispose(); boxList.dispose()
    }
}

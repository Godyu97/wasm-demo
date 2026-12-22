package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.Matrix
import java.nio.FloatBuffer
import kotlin.math.*

private val arenaDistricts = listOf("暮光之城", "绯樱庭院", "星晶高塔")
private fun arenaZone(x: Int, z: Int) = Math.floorMod(x - z, 3)
internal fun district(x: Float, z: Float) = arenaDistricts[arenaZone((x / 32f).roundToInt(), (z / 32f).roundToInt())]

// Full Web-parity Arena 3D scene (world.ts + actors.ts + game.ts VFX).
internal class ArenaScene(private val whiteTex: Int, private val skyDome: StaticMesh) {
    private val pavingTex = uploadTexture(arenaPavingBitmap(), repeatX = true, repeatY = true)
    private val skyTex = uploadTexture(arenaPanoramaBitmap(), repeatX = true, repeatY = false, mipmap = false)
    private val haloTex = uploadTexture(radialGlowBitmap(0xFFA83C, 128, 1f, 0.24f), mipmap = false)
    private val shadowTex = uploadTexture(radialGlowBitmap(0x0A0820, 128, 0.65f, 0.35f), mipmap = false)

    // Paving 192x192 repeated 12x12
    private val floorMesh: StaticMesh
    private val quadMesh = StaticMesh(buildPlaneQuad(1f, 1f).toBuffer(), 6)
    private val shadowDisc = StaticMesh(buildDisc(16, yPlane = true).toBuffer(), 16 * 3)
    private val ringMesh = StaticMesh(buildRingXZ(0.95f, 1f, 96).toBuffer(), 96 * 6)
    private val glyphVbo: Int
    private val glyphVertCount: Int
    private val rayVbo: Int
    private val rayCapacity = 600 * 6 // up to 600 lines (chain beams + burst sparks)
    private val rayData = FloatArray(rayCapacity * 2 * VERTS_STRIDE_FLOATS)
    private val rayBuf: FloatBuffer = floatBuf(rayData.size)

    // District instanced geometry (rebuilt only when crossing a 32m tile boundary!)
    private var tileX = Int.MIN_VALUE
    private var tileZ = Int.MIN_VALUE
    private val boxMesh = StaticMesh(UNIT_BOX.toBuffer(), UNIT_BOX.vertexCount)
    private val octaMesh = StaticMesh(UNIT_OCTA.toBuffer(), UNIT_OCTA.vertexCount)
    private val dodecaMesh = StaticMesh(UNIT_DODECA.toBuffer(), UNIT_DODECA.vertexCount)
    private val stoneList = InstanceList(512)
    private val brassList = InstanceList(512)
    private val flameList = InstanceList(256)
    private val gemList = InstanceList(256)
    private val blossomList = InstanceList(512)
    private val haloList = InstanceList(128)
    private val lampAnchors = ArrayList<FloatArray>()

    // Floating golden fireflies
    private val fireflyList = InstanceList(420)
    private val fireflyPos: FloatArray

    // Heroine (绯晶术士) articulated parts
    private val torsoMesh: StaticMesh
    private val legMesh: StaticMesh
    private val armMesh: StaticMesh
    private val scarfMesh: StaticMesh
    private val shardMesh: StaticMesh

    // Swarm instanced meshes (1 draw call each for up to 1200 enemies!)
    private val monsterBodyMesh: StaticMesh
    private val monsterEyesMesh: StaticMesh
    private val monsterBodyList = InstanceList(1200)
    private val monsterEyeList = InstanceList(1200)
    private val monsterShadowList = InstanceList(1200)

    private var shake = 0f
    private var rayLineCount = 0

    init {
        val fvd = VertexData(6)
        fvd.vertex(-96f, 0f, -96f, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        fvd.vertex(-96f, 0f, 96f, 0f, 1f, 0f, 0f, 12f, 0xFFFFFF)
        fvd.vertex(96f, 0f, 96f, 0f, 1f, 0f, 12f, 12f, 0xFFFFFF)
        fvd.vertex(-96f, 0f, -96f, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        fvd.vertex(96f, 0f, 96f, 0f, 1f, 0f, 12f, 12f, 0xFFFFFF)
        fvd.vertex(96f, 0f, -96f, 0f, 1f, 0f, 12f, 0f, 0xFFFFFF)
        floorMesh = StaticMesh(fvd.toBuffer(), 6)

        // Rotating magic glyph circle (Web game.ts glyphPoints)
        val gp = ArrayList<FloatArray>()
        for (i in 0 until 48) {
            val a = i * PI.toFloat() / 24f
            fun pt(r: Float, off: Float = 0f) = floatArrayOf(cos(a + off) * r, 0f, sin(a + off) * r)
            gp.add(pt(1f)); gp.add(pt(0.98f, if (i % 4 == 0) 0.38f else 0.07f))
            gp.add(pt(0.94f)); gp.add(pt(if (i % 4 == 0) 0.76f else 0.88f))
            if (i % 8 == 0) { gp.add(pt(0.83f)); gp.add(pt(0.83f, TAU / 3f)) }
        }
        glyphVertCount = gp.size
        val gb = floatBuf(gp.size * VERTS_STRIDE_FLOATS)
        for (p in gp) {
            gb.put(p[0]).put(p[1]).put(p[2]).put(0f).put(1f).put(0f).put(0.5f).put(0.5f).put(1f).put(1f).put(1f)
        }
        gb.flip()
        glyphVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, gb.capacity() * 4, gb, GL_STATIC_DRAW)
        }[0]
        rayVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, rayData.size * 4, null, GL_STREAM_DRAW)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }[0]

        // Floating golden fireflies
        val rng = SeededRng(617)
        fireflyPos = FloatArray(360 * 3) { i ->
            if (i % 3 == 1) rng.range(0.4f, 8.5f) else rng.range(-28f, 28f)
        }

        // Build Scarlet Caster (绯晶术士) faithfully matching Web actors.ts heroine()
        val scarlet = 0xCA163C
        val dark = 0x211831
        val gold = 0xFFC366
        val silver = 0xC8C7F4
        val skin = 0xFFCFB3
        val crystal = 0x72FFF7

        val torso = PartsBuilder(2048)
        torso.oval(0f, 1.24f, 0f, 0.244f, 0.346f, 0.16f, scarlet)
        // Tapered flared skirt & brass hem
        torso.rod(0f, 0.77f, 0f, 0f, 1.09f, 0f, 0.36f, dark, 0.225f, 14)
        torso.rod(0f, 0.764f, 0f, 0f, 0.796f, 0f, 0.37f, gold, 0.355f, 14)
        torso.rod(0f, 1.075f, 0f, 0f, 1.185f, 0f, 0.236f, dark, 0.15f, 12)
        // Head, hair crown & scarlet collar
        torso.oval(0f, 1.73f, 0f, 0.225f, 0.26f, 0.227f, skin, hi = true)
        torso.oval(0f, 1.825f, 0.05f, 0.267f, 0.256f, 0.249f, silver, hi = true)
        torso.oval(0f, 1.515f, 0f, 0.31f, 0.105f, 0.25f, scarlet)
        // Chest crystal brooch
        torso.octa(0f, 1.35f, 0.245f, 0.107f, 0.145f, 0.048f, gold)
        torso.octa(0f, 1.35f, 0.272f, 0.06f, 0.096f, 0.049f, crystal)
        for (side in intArrayOf(-1, 1)) {
            val s = side.toFloat()
            // Eyes
            torso.oval(s * 0.092f, 1.725f, -0.213f, 0.022f, 0.043f, 0.012f, dark)
            // Side hair locks
            torso.oval(s * 0.215f, 1.71f, -0.045f, 0.072f, 0.24f, 0.124f, silver, rz = s * 0.15f)
            // Gold hairpins
            torso.octa(s * 0.239f, 1.9f, 0.09f, 0.05f, 0.15f, 0.06f, gold, rz = -s * 0.6f)
            // Back hair strands
            for (i in 0..3) {
                torso.octa(s * (0.035f + i * 0.058f), 1.695f, 0.232f - i * 0.028f, 0.089f, 0.22f - i * 0.012f, 0.076f, silver, rz = s * 0.23f)
            }
            // Flared tapered coattails (with brass hem!) instead of boxy ovals
            val coatMat = FloatArray(16)
            Matrix.setIdentityM(coatMat, 0)
            Matrix.translateM(coatMat, 0, s * 0.156f, 0.91f, 0.238f)
            Matrix.rotateM(coatMat, 0, -16.6f, 1f, 0f, 0f)
            Matrix.rotateM(coatMat, 0, s * 10.3f, 0f, 0f, 1f)
            val tail = PartsBuilder(128)
                .rod(0f, -0.48f, 0f, 0f, 0.48f, 0f, 0.205f, scarlet, 0.128f, 10)
                .rod(0f, -0.49f, 0f, 0f, -0.45f, 0f, 0.21f, gold, 0.202f, 10)
            torso.add(tail.v, coatMat)
        }
        torsoMesh = torso.build()

        val leg = PartsBuilder(256)
            .oval(0f, -0.23f, 0f, 0.1f, 0.306f, 0.1f, dark)
            .rod(0f, -0.89f, 0f, 0f, -0.43f, 0f, 0.092f, dark, 0.06f, 10)
            .rod(0f, -0.488f, 0f, 0f, -0.452f, 0f, 0.118f, gold, 0.115f, 10)
            .oval(0f, -0.855f, -0.065f, 0.102f, 0.085f, 0.18f, dark)
        legMesh = leg.build()

        val arm = PartsBuilder(256)
            .oval(0f, -0.145f, 0f, 0.101f, 0.229f, 0.105f, scarlet)
            .rod(0f, -0.56f, 0f, 0f, -0.27f, 0f, 0.094f, dark, 0.062f, 10)
            .rod(0f, -0.555f, 0f, 0f, -0.505f, 0f, 0.1f, gold, 0.095f, 10)
            .oval(0f, -0.616f, -0.03f, 0.074f, 0.1f, 0.074f, dark)
        armMesh = arm.build()

        scarfMesh = PartsBuilder(64).octa(0f, 0f, 0f, 0.58f, 0.092f, 0.086f, scarlet, ry = -0.48f).build()
        shardMesh = PartsBuilder(64).octa(0f, 0f, 0f, 0.052f, 0.148f, 0.052f, crystal).build()

        // Baked faceted swarm enemy mesh (Web actors.ts swarm())
        val mBody = PartsBuilder(256)
        mBody.dodeca(0f, 0f, 0f, 0.5f, 0.51f, 0.42f, 0xFFFFFF)
        mBody.octa(0f, -0.42f, 0f, 0.36f, 0.5f, 0.3f, 0xFFFFFF)
        val mEyes = PartsBuilder(64)
        for (s in intArrayOf(-1, 1)) {
            val sf = s.toFloat()
            val hMat = FloatArray(16)
            Matrix.setIdentityM(hMat, 0)
            Matrix.translateM(hMat, 0, sf * 0.41f, 0.48f, 0f)
            Matrix.rotateM(hMat, 0, -sf * 27.5f, 0f, 0f, 1f)
            val horn = PartsBuilder(64).rod(0f, -0.36f, 0f, 0f, 0.36f, 0f, 0.156f, 0xFFFFFF, 0.004f, 5)
            mBody.add(horn.v, hMat)
            mBody.octa(sf * 0.54f, -0.075f, 0f, 0.15f, 0.48f, 0.16f, 0xFFFFFF, rz = -sf * 0.68f)
            mEyes.octa(sf * 0.165f, 0.02f, 0.39f, 0.16f, 0.069f, 0.056f, 0xFF3979, rz = sf * 0.34f)
        }
        monsterBodyMesh = mBody.build()
        monsterEyesMesh = mEyes.build()
    }

    private val tmpMat = FloatArray(16)
    private fun putTRS(list: InstanceList, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, hex: Int, ry: Float = 0f, alpha: Float = 1f) {
        Matrix.setIdentityM(tmpMat, 0)
        Matrix.translateM(tmpMat, 0, x, y, z)
        if (ry != 0f) Matrix.rotateM(tmpMat, 0, ry * 57.29578f, 0f, 1f, 0f)
        Matrix.scaleM(tmpMat, 0, sx, sy, sz)
        list.addHex(tmpMat, hex, alpha)
    }

    private fun populateDistricts(cx: Int, cz: Int) {
        tileX = cx; tileZ = cz
        stoneList.clear(); brassList.clear(); flameList.clear()
        gemList.clear(); blossomList.clear(); lampAnchors.clear()
        val stone = 0x3D3A61
        val brass = 0xE6B066
        val flame = 0xFFDA88
        val gem = 0x86FFFF
        val trimY = floatArrayOf(0.4f, 1.2f, 7.6f, 9f, 11.6f)
        for (i in -2..2) for (j in -2..2) {
            val x = 32f * i
            val z = 32f * j - 16f
            val kind = arenaZone(i + cx, j + cz)
            for (sign in intArrayOf(-1, 1)) {
                val sf = sign.toFloat()
                val a = x + sf * 8f
                when (kind) {
                    1 -> for (n in 0..2) {
                        val tx = a + sf * n * 2.4f
                        val tz = z + n * 4f
                        putTRS(stoneList, tx, 2.5f, tz, 0.58f, 5f, 0.58f, stone)
                        for (k in 0..6) {
                            val p = k * 2.4f
                            putTRS(
                                blossomList,
                                tx + cos(p) * 2f, 4.3f + k * 0.31f, tz + sin(p) * 2f,
                                2.45f, 1.48f, 2.15f,
                                if (k % 2 == 0) 0xB94795 else 0xED79AC,
                            )
                        }
                    }
                    2 -> for (k in 0..3) {
                        val top = 5f + k * 3f
                        val tx = a + sf * k * 1.9f
                        val tz = z + k * 1.7f
                        putTRS(stoneList, tx, top * 0.5f, tz, 1.65f, top, 1.65f, stone)
                        putTRS(gemList, tx, top + 2.6f, tz, 0.85f, 2.35f, 0.85f, gem)
                        putTRS(brassList, tx, top, tz, 2f, 0.28f, 2f, brass)
                    }
                    else -> {
                        putTRS(stoneList, a, 6f, z, 1.5f, 12f, 1.6f, stone)
                        for (h in trimY) {
                            putTRS(brassList, a, h, z, 2f, 0.18f, 2f, brass)
                            putTRS(stoneList, a, h + 0.28f, z, 1.9f, 0.4f, 1.9f, stone)
                        }
                        putTRS(flameList, a, 4.4f, z + 0.82f, 0.26f, 5.2f, 0.06f, flame)
                        putTRS(flameList, a, 4.4f, z - 0.82f, 0.26f, 5.2f, 0.06f, flame)
                        putTRS(gemList, a, 13.8f, z, 0.55f, 1.4f, 0.55f, gem)
                    }
                }
                for (k in intArrayOf(-1, 1)) {
                    val lx = a + sf * 1.9f
                    val lz = z + 6f * k
                    putTRS(stoneList, lx, 1.15f, lz, 0.28f, 2.3f, 0.28f, stone)
                    putTRS(brassList, lx, 2.35f, lz, 0.8f, 0.14f, 0.8f, brass)
                    putTRS(flameList, lx, 2.9f, lz, 0.48f, 1f, 0.48f, flame)
                    putTRS(brassList, lx, 3.45f, lz, 0.78f, 0.15f, 0.78f, brass)
                    lampAnchors.add(floatArrayOf(lx, 2.9f, lz))
                }
            }
            if (kind == 0) {
                putTRS(stoneList, x, 8.55f, z, 16f, 1f, 1.4f, stone)
                putTRS(brassList, x, 8f, z, 16f, 0.14f, 1.55f, brass)
                putTRS(brassList, x, 9.12f, z, 16f, 0.17f, 1.55f, brass)
                putTRS(gemList, x, 7.9f, z + 0.9f, 0.65f, 1.35f, 0.65f, gem)
                putTRS(gemList, x, 7.9f, z - 0.9f, 0.65f, 1.35f, 0.65f, gem)
            }
        }
    }

    private fun pushRay(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, r: Float, g: Float, b: Float) {
        if (rayLineCount >= rayCapacity) return
        // Ribbon-thin 3D line quad fallback? Even simpler: GL_LINES with width 3
        var o = rayLineCount * 2 * VERTS_STRIDE_FLOATS
        rayData[o++] = ax; rayData[o++] = ay; rayData[o++] = az
        rayData[o++] = 0f; rayData[o++] = 1f; rayData[o++] = 0f; rayData[o++] = 0f; rayData[o++] = 0f
        rayData[o++] = r; rayData[o++] = g; rayData[o++] = b
        rayData[o++] = bx; rayData[o++] = by; rayData[o++] = bz
        rayData[o++] = 0f; rayData[o++] = 1f; rayData[o++] = 0f; rayData[o++] = 1f; rayData[o++] = 1f
        rayData[o++] = r; rayData[o++] = g; rayData[o] = b
        rayLineCount++
    }

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val idMat = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val heroMat = FloatArray(16)
    private val partMat = FloatArray(16)

    fun triggerShake(amount: Float) {
        shake = max(shake, amount)
    }

    fun render(
        shaders: ShaderLib,
        data: FloatArray,
        t: Float,
        dt: Float,
        yaw: Float,
        pitch: Float,
        face: Float,
        moving: Boolean,
        wave: Float,
        radius: Float,
        aspect: Float,
        instanced: Boolean,
    ) {
        val px = data[0]; val pz = data[1]
        val cx = (px / 32f).roundToInt(); val cz = (pz / 32f).roundToInt()
        if (cx != tileX || cz != tileZ) populateDistricts(cx, cz)

        shake = max(0f, shake - dt)
        val dist = if (aspect < 1f) 7.9f else 5.8f
        val sinY = sin(yaw); val cosY = cos(yaw)
        val horiz = dist * cos(pitch)
        val eyeX = sinY * horiz + if (shake > 0f) (sin(t * 97f) * shake * 0.6f) else 0f
        val eyeY = 1.73f + dist * sin(pitch)
        val eyeZ = cosY * horiz + if (shake > 0f) (cos(t * 83f) * shake * 0.4f) else 0f
        val near = min(dist - 1.95f, eyeY * 1.08f).coerceAtLeast(0.4f)

        Matrix.perspectiveM(proj, 0, if (aspect < 1f) 60f else 54f, aspect, near, 260f)
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, 0f, 1.3f + dist * 0.08f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        glClearColor(0.55f, 0.42f, 0.62f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_CULL_FACE)

        // 1. Twilight panorama sky dome
        glDepthMask(false)
        val sk = shaders.sky
        sk.use()
        glUniformMatrix4fv(sk.u("uVP"), 1, false, vp, 0)
        glUniform3f(sk.u("uCenter"), eyeX, eyeY, eyeZ)
        glUniform1f(sk.u("uScale"), 180f)
        glUniform1f(sk.u("uMode"), 4f)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, skyTex); glUniform1i(sk.u("uTex"), 0)
        skyDome.drawSingle(idMat)
        glDepthMask(true)

        val fogR = 0.62f; val fogG = 0.47f; val fogB = 0.69f; val fogD = 0.025f

        // 2. Paving floor with magic circle tiles
        val unlit = shaders.unlit
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
        glUniform3f(unlit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform3f(unlit.u("uGain"), 1.0f, 1.0f, 1.0f)
        glUniform4f(unlit.u("uFog"), fogR, fogG, fogB, fogD)
        glUniform1f(unlit.u("uTone"), 0f)
        glBindTexture(GL_TEXTURE_2D, pavingTex)
        Matrix.setIdentityM(tmpMat, 0)
        Matrix.translateM(tmpMat, 0, (px / 16f).roundToInt() * 16f - px, 0f, (pz / 16f).roundToInt() * 16f - pz)
        floorMesh.drawSingle(tmpMat)

        // 3. District geometry (offset smoothly relative to player tile!)
        val distOffX = cx * 32f - px
        val distOffZ = cz * 32f - pz
        val dVp = FloatArray(16)
        val shiftMat = FloatArray(16)
        Matrix.setIdentityM(shiftMat, 0)
        Matrix.translateM(shiftMat, 0, distOffX, 0f, distOffZ)
        Matrix.multiplyMM(dVp, 0, vp, 0, shiftMat, 0)

        val lit = shaders.lit
        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, dVp, 0)
        glUniform3f(lit.u("uEye"), eyeX - distOffX, eyeY, eyeZ - distOffZ)
        glUniform3f(lit.u("uKeyDir"), -0.45f, 0.72f, -0.48f)
        glUniform3f(lit.u("uKeyCol"), 1.32f, 0.98f, 0.76f)
        glUniform3f(lit.u("uRimDir"), 0.55f, 0.45f, 0.6f)
        glUniform3f(lit.u("uRimCol"), 0.62f, 0.52f, 0.92f)
        glUniform3f(lit.u("uHemiSky"), 0.62f, 0.54f, 0.72f)
        glUniform3f(lit.u("uHemiGround"), 0.24f, 0.19f, 0.34f)
        glUniform4f(lit.u("uFog"), fogR, fogG, fogB, fogD)
        glUniform1f(lit.u("uUvScale"), 1f)
        glUniform1f(lit.u("uHasNormal"), 0f)
        glUniform1f(lit.u("uAlphaTest"), 0f)
        glUniform1f(lit.u("uTone"), 1f)
        glBindTexture(GL_TEXTURE_2D, whiteTex)

        glUniform4f(lit.u("uMat"), 0.78f, 0.08f, 0f, 0f)
        stoneList.draw(boxMesh.vbo, boxMesh.vertexCount, instanced)
        glUniform4f(lit.u("uMat"), 0.35f, 0.65f, 0f, 0f)
        brassList.draw(boxMesh.vbo, boxMesh.vertexCount, instanced)
        glUniform4f(lit.u("uMat"), 0.88f, 0f, 0f, 0f)
        blossomList.draw(dodecaMesh.vbo, dodecaMesh.vertexCount, instanced)

        // Glowing flames & crystal spires
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, dVp, 0)
        glUniform3f(unlit.u("uEye"), eyeX - distOffX, eyeY, eyeZ - distOffZ)
        glUniform3f(unlit.u("uGain"), 1.35f, 1.35f, 1.35f)
        glUniform4f(unlit.u("uFog"), fogR, fogG, fogB, fogD)
        glUniform1f(unlit.u("uTone"), 0f)
        flameList.draw(boxMesh.vbo, boxMesh.vertexCount, instanced)
        gemList.draw(octaMesh.vbo, octaMesh.vertexCount, instanced)

        // 4. Swarm monsters (single instanced pass for body, eyes & contact shadows!)
        monsterBodyList.clear(); monsterEyeList.clear(); monsterShadowList.clear()
        rayLineCount = 0
        val attackActive = data[8] > 0.015f
        val maxRays = 90
        var beamCount = 0
        val fovTan = tan(0.55f)
        for (i in 12 until data.size step 4) {
            val x = data[i]; val z = data[i + 1]
            val hit = data[i + 2]; val wait = data[i + 3]
            if (wait > 0f && hit == 0f) continue
            // Keep camera corridor clean + basic frustum culling
            val relX = x - eyeX; val relZ = z - eyeZ
            val forwardDot = -(relX * sinY * cos(pitch) + relZ * cosY * cos(pitch))
            if (forwardDot < 0.8f || forwardDot > 60f) continue
            val rightDot = abs(x * cosY - z * sinY)
            if (rightDot > forwardDot * aspect * fovTan + 2.5f) continue

            val scale = if (wait > 0f) (hit * 8f).coerceIn(0.05f, 1f) else 1f
            Matrix.setIdentityM(tmpMat, 0)
            Matrix.translateM(tmpMat, 0, x, 0.018f, z)
            Matrix.scaleM(tmpMat, 0, 0.58f * scale, 1f, 0.58f * scale)
            monsterShadowList.add(tmpMat, 1f, 1f, 1f, 0.45f)

            val bob = 1.09f + 0.14f * sin(t * 3f + i)
            Matrix.setIdentityM(tmpMat, 0)
            Matrix.translateM(tmpMat, 0, x, bob, z)
            Matrix.rotateM(tmpMat, 0, atan2(-x, -z) * 57.29578f, 0f, 1f, 0f)
            if (scale != 1f) Matrix.scaleM(tmpMat, 0, scale, scale, scale)
            val bodyCol = if (hit > 0f) 0xFFD7BC else if (i % 12 != 0) 0x352052 else 0x5E286B
            monsterBodyList.addHex(tmpMat, bodyCol)
            monsterEyeList.add(tmpMat, 1f, 0.25f, 0.5f)

            if (hit > 0f && beamCount < maxRays) {
                beamCount++
                if (attackActive) {
                    for (j in 0..2) {
                        val jy = 1.32f + j * 0.04f
                        val jx = (sin(t * 40f + i + j * 2f)) * 0.12f
                        pushRay(0f, jy, 0f, x * 0.5f + jx, (jy + 1.1f) * 0.5f + sin(t * 53f + j) * 0.18f, z * 0.5f, 0.45f, 1.0f, 1.0f)
                        pushRay(x * 0.5f + jx, (jy + 1.1f) * 0.5f + sin(t * 53f + j) * 0.18f, z * 0.5f, x, 1.1f, z, 0.8f, 1.0f, 1.0f)
                    }
                }
                for (j in 0 until 5) {
                    val ang = i + j * 1.257f
                    val r0 = max(0f, 1.2f - hit * 9f)
                    val r1 = r0 + 0.45f
                    pushRay(
                        x + sin(ang) * r0, 1f + r0 * (j % 3) * 0.5f, z + cos(ang) * r0,
                        x + sin(ang) * r1, 1f + r1 * (j % 3) * 0.5f, z + cos(ang) * r1,
                        1f, 0.82f, 0.45f,
                    )
                }
            }
        }

        // Monster soft shadow discs
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
        glUniform3f(unlit.u("uGain"), 1f, 1f, 1f)
        glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
        glBindTexture(GL_TEXTURE_2D, shadowTex)
        monsterShadowList.draw(shadowDisc.vbo, shadowDisc.vertexCount, instanced)
        glDepthMask(true)
        glDisable(GL_BLEND)

        // Monster faceted bodies (lit) & hot pink glowing eyes (unlit)
        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, vp, 0)
        glUniform3f(lit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform4f(lit.u("uMat"), 0.65f, 0.12f, 0f, 0f)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        monsterBodyList.draw(monsterBodyMesh.vbo, monsterBodyMesh.vertexCount, instanced)

        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
        glUniform3f(unlit.u("uGain"), 1.6f, 1.3f, 1.4f)
        glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
        monsterEyeList.draw(monsterEyesMesh.vbo, monsterEyesMesh.vertexCount, instanced)

        // 5. Scarlet Caster (绯晶术士)
        val stride = if (moving) sin(t * 14f) else 0f
        val bob = 0.024f * sin(t * 3f) + abs(stride) * 0.052f
        Matrix.setIdentityM(heroMat, 0)
        Matrix.rotateM(heroMat, 0, face * 57.29578f, 0f, 1f, 0f)
        // Shadow disc
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDepthMask(false)
        glBindTexture(GL_TEXTURE_2D, shadowTex)
        Matrix.translateM(partMat, 0, heroMat, 0, 0f, 0.015f, 0f)
        Matrix.scaleM(partMat, 0, 0.5f, 1f, 0.34f)
        shadowDisc.drawSingle(partMat, 1f, 1f, 1f, 0.62f)
        glDepthMask(true)
        glDisable(GL_BLEND)

        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, vp, 0)
        glUniform4f(lit.u("uMat"), 0.62f, 0.06f, 0f, 0f)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        // Legs
        for (i in 0..1) {
            val s = if (i == 0) -1f else 1f
            Matrix.translateM(partMat, 0, heroMat, 0, s * 0.129f, 0.94f, 0f)
            Matrix.rotateM(partMat, 0, stride * (if (i == 1) 1f else -1f) * 40f, 1f, 0f, 0f)
            legMesh.drawSingle(partMat)
        }
        // Torso + skirt + coattails + hair + head
        Matrix.translateM(partMat, 0, heroMat, 0, 0f, bob, 0f)
        torsoMesh.drawSingle(partMat)
        // Arms
        for (i in 0..1) {
            val s = if (i == 0) -1f else 1f
            val armMat = FloatArray(16)
            Matrix.translateM(armMat, 0, partMat, 0, s * 0.255f, 1.425f, 0f)
            Matrix.rotateM(armMat, 0, s * 12.6f, 0f, 0f, 1f)
            Matrix.rotateM(armMat, 0, (if (attackActive) 82f else -stride * (if (i == 1) 1f else -1f) * 30f), 1f, 0f, 0f)
            armMesh.drawSingle(armMat)
        }
        // Flowing scarf
        val scarfMat = FloatArray(16)
        Matrix.translateM(scarfMat, 0, partMat, 0, 0.34f, 1.44f, 0.355f)
        Matrix.rotateM(scarfMat, 0, sin(t * 6f) * 9.5f, 0f, 0f, 1f)
        scarfMesh.drawSingle(scarfMat)
        // 3 orbiting cyan crystal shards
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
        glUniform3f(unlit.u("uGain"), 1.35f, 1.45f, 1.45f)
        val guard = data[6] > 0f
        for (i in 0..2) {
            val a = t * 2f + i * 2.094f
            Matrix.translateM(partMat, 0, heroMat, 0, 0.76f * cos(a), 1.28f + 0.22f * sin(2f * a), 0.76f * sin(a))
            Matrix.rotateM(partMat, 0, 16f * sin(a), 0f, 0f, 1f)
            if (guard) shardMesh.drawSingle(partMat, 1f, 0.85f, 0.35f)
            else shardMesh.drawSingle(partMat)
        }

        // 6. Additive VFX pass: lamp halos, fireflies, magic glyph ring, shockwave ring, lightning chain beams!
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        glDepthMask(false)

        val rx = view[0]; val ry = view[4]; val rz = view[8]
        val ux = view[1]; val uy = view[5]; val uz = view[9]
        val fx = view[2]; val fy = view[6]; val fz = view[10]

        // Streetlamp amber glow halos
        haloList.clear()
        for (l in lampAnchors) {
            val wx = l[0] + distOffX; val wz = l[2] + distOffZ
            if (wx * wx + wz * wz > 1200f) continue
            tmpMat[0] = rx * 3.8f; tmpMat[1] = ry * 3.8f; tmpMat[2] = rz * 3.8f; tmpMat[3] = 0f
            tmpMat[4] = ux * 3.8f; tmpMat[5] = uy * 3.8f; tmpMat[6] = uz * 3.8f; tmpMat[7] = 0f
            tmpMat[8] = fx; tmpMat[9] = fy; tmpMat[10] = fz; tmpMat[11] = 0f
            tmpMat[12] = wx; tmpMat[13] = l[1]; tmpMat[14] = wz; tmpMat[15] = 1f
            haloList.add(tmpMat, 0.52f, 0.38f, 0.16f, 1f)
        }
        if (haloList.count > 0) {
            glBindTexture(GL_TEXTURE_2D, haloTex)
            glUniform3f(unlit.u("uGain"), 1f, 1f, 1f)
            haloList.draw(quadMesh.vbo, quadMesh.vertexCount, instanced)
        }

        // Floating golden fireflies (soft radial ember dots)
        fireflyList.clear()
        val fOffY = sin(t * 0.9f) * 0.65f
        for (i in fireflyPos.indices step 3) {
            tmpMat[0] = rx * 0.22f; tmpMat[1] = ry * 0.22f; tmpMat[2] = rz * 0.22f; tmpMat[3] = 0f
            tmpMat[4] = ux * 0.22f; tmpMat[5] = uy * 0.22f; tmpMat[6] = uz * 0.22f; tmpMat[7] = 0f
            tmpMat[8] = fx; tmpMat[9] = fy; tmpMat[10] = fz; tmpMat[11] = 0f
            tmpMat[12] = fireflyPos[i] - px % 14f
            tmpMat[13] = fireflyPos[i + 1] + fOffY
            tmpMat[14] = fireflyPos[i + 2] - pz % 14f
            tmpMat[15] = 1f
            fireflyList.add(tmpMat, 0.95f, 0.76f, 0.40f, 0.85f)
        }
        glBindTexture(GL_TEXTURE_2D, haloTex)
        fireflyList.draw(quadMesh.vbo, quadMesh.vertexCount, instanced)
        glBindTexture(GL_TEXTURE_2D, whiteTex)

        // Shockwave ring + rotating magic glyph
        if (wave > 0f) {
            val isEclipse = radius > 20f
            val rr = if (isEclipse) 1f else 1f
            val rg = if (isEclipse) 0.16f else 0.72f
            val rb = if (isEclipse) 0.42f else 0.32f
            val ringScale = radius * (1f - wave * wave)
            Matrix.setIdentityM(tmpMat, 0)
            Matrix.translateM(tmpMat, 0, 0f, 0.16f, 0f)
            Matrix.scaleM(tmpMat, 0, ringScale, 1f, ringScale)
            ringMesh.drawSingle(tmpMat, rr * wave, rg * wave, rb * wave, wave)

            val gScale = (if (isEclipse) 5f else 3f) * (1.2f - wave * 0.5f)
            Matrix.setIdentityM(tmpMat, 0)
            Matrix.translateM(tmpMat, 0, 0f, 0.08f, 0f)
            Matrix.rotateM(tmpMat, 0, t * 115f, 0f, 1f, 0f)
            Matrix.scaleM(tmpMat, 0, gScale, 1f, gScale)
            glLineWidth(3f)
            glBindBuffer(GL_ARRAY_BUFFER, glyphVbo)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
            glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
            glEnableVertexAttribArray(3); glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
            for (k in 4..7) glDisableVertexAttribArray(k)
            glVertexAttrib4f(4, tmpMat[0], tmpMat[1], tmpMat[2], rr * wave)
            glVertexAttrib4f(5, tmpMat[4], tmpMat[5], tmpMat[6], rg * wave)
            glVertexAttrib4f(6, tmpMat[8], tmpMat[9], tmpMat[10], rb * wave)
            glVertexAttrib4f(7, tmpMat[12], tmpMat[13], tmpMat[14], wave)
            glDrawArrays(GL_LINES, 0, glyphVertCount)
        }

        // Lightning chain beams & hit burst rays
        if (rayLineCount > 0) {
            val floats = rayLineCount * 2 * VERTS_STRIDE_FLOATS
            rayBuf.clear(); rayBuf.put(rayData, 0, floats); rayBuf.flip()
            glBindBuffer(GL_ARRAY_BUFFER, rayVbo)
            glBufferSubData(GL_ARRAY_BUFFER, 0, floats * 4, rayBuf)
            glLineWidth(4f)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
            glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
            glEnableVertexAttribArray(3); glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
            for (k in 4..7) glDisableVertexAttribArray(k)
            glVertexAttrib4f(4, 1f, 0f, 0f, 1f)
            glVertexAttrib4f(5, 0f, 1f, 0f, 1f)
            glVertexAttrib4f(6, 0f, 0f, 1f, 1f)
            glVertexAttrib4f(7, 0f, 0f, 0f, 1f)
            glDrawArrays(GL_LINES, 0, rayLineCount * 2)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun dispose() {
        floorMesh.dispose(); quadMesh.dispose(); shadowDisc.dispose(); ringMesh.dispose()
        boxMesh.dispose(); octaMesh.dispose(); dodecaMesh.dispose()
        stoneList.dispose(); brassList.dispose(); flameList.dispose()
        gemList.dispose(); blossomList.dispose(); haloList.dispose(); fireflyList.dispose()
        torsoMesh.dispose(); legMesh.dispose(); armMesh.dispose(); scarfMesh.dispose(); shardMesh.dispose()
        monsterBodyMesh.dispose(); monsterEyesMesh.dispose()
        monsterBodyList.dispose(); monsterEyeList.dispose(); monsterShadowList.dispose()
        glDeleteBuffers(2, intArrayOf(glyphVbo, rayVbo), 0)
        glDeleteTextures(4, intArrayOf(pavingTex, skyTex, haloTex, shadowTex), 0)
    }
}

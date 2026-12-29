package dev.wasmdemo.lab

import android.content.res.AssetManager
import android.opengl.GLES20.*
import android.opengl.Matrix
import java.nio.ByteBuffer
import kotlin.math.*

internal class Road(val table: FloatArray, val length: Float, val width: Float) {
    val count = table.size / 7
    val step = length / count
    fun wrap(d: Float) = (d % length + length) % length
    // The racing-line shader fades to zero outside [2, 118] metres.
    // Include a segment on either side and split at the start/finish seam.
    inline fun visibleLine(player: Float, draw: (first: Int, vertices: Int) -> Unit) {
        val first = (floor(wrap(player + 2f) / step).toInt() + count - 1) % count
        val span = min(count, ceil(116f / step).toInt() + 3)
        val head = min(count - first, span)
        draw(first * 6, head * 6)
        if (head < span) draw(0, (span - head) * 6)
    }

    fun delta(from: Float, to: Float) = wrap(to - from + length / 2f) - length / 2f
    fun sample(d: Float, k: Int): Float {
        val pos = wrap(d) / step
        val i = pos.toInt()
        val a = table[(i % count) * 7 + k]
        return a + (table[((i + 1) % count) * 7 + k] - a) * (pos - i)
    }
    fun x(d: Float, offset: Float) = sample(d, 0) - offset * sample(d, 4)
    fun z(d: Float, offset: Float) = sample(d, 2) + offset * sample(d, 3)
    fun yaw(d: Float) = atan2(-sample(d, 3), -sample(d, 4))
    fun point(d: Float, offset: Float, yOff: Float = 0f): FloatArray =
        floatArrayOf(x(d, offset), sample(d, 1) + yOff, z(d, offset))
    fun fillMatrix(out: FloatArray, d: Float, offset: Float = 0f, yOff: Float = 0f, pitchScale: Float = 1f) {
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, x(d, offset), sample(d, 1) + yOff, z(d, offset))
        Matrix.rotateM(out, 0, yaw(d) * 57.29578f, 0f, 1f, 0f)
        val pitch = sample(d, 5) * pitchScale
        if (pitch != 0f) Matrix.rotateM(out, 0, pitch * 57.29578f, 1f, 0f, 0f)
    }
}

// 07 号车库 (Web garage.ts): reflective wet concrete FBO, harbour window, rain,
// steel trusses, neon cross-braces, 07 sign, tool rack, turntable ticks, and 3D holo track map!
internal class GarageScene(assets: AssetManager, private val whiteTex: Int, private val skyDome: StaticMesh) {
    private val beamsMesh: StaticMesh
    private val upperBeamsMesh: StaticMesh
    private val cyanMesh: StaticMesh
    private val upperCyanMesh: StaticMesh
    private val redMesh: StaticMesh
    private val upperRedMesh: StaticMesh
    private val rackMesh: StaticMesh
    private val rackWeapons: Array<StaticMesh>
    private val floorQuad: StaticMesh
    private val unitQuad: StaticMesh
    private val signTex: Int
    private val harbourTex: Int
    private val concreteTex: Int
    private val concreteNormTex: Int
    private val washTex: Int
    private val shadowTex: Int
    private val rainVbo: Int
    private val rainCount = 800

    // Offscreen mirror FBO (384x256) for real-time wet concrete floor reflection
    private var fbo = 0
    private var fboTex = 0
    private var fboRbo = 0
    private val fboW = 384
    private val fboH = 256

    // Cached 3D holographic track map for Track Select mode
    private var mapTrack = -1
    private var mapTube: StaticMesh? = null
    private var mapCityVbo = 0
    private var mapCityVerts = 0
    private var mapAccentR = 0.22f
    private var mapAccentG = 0.30f
    private var mapAccentB = 0.36f

    init {
        val beams = PartsBuilder(4096)
        val upperBeams = PartsBuilder(1024)
        val cyan = PartsBuilder(1024)
        val upperCyan = PartsBuilder(512)
        val red = PartsBuilder(1024)
        val upperRed = PartsBuilder(512)
        val ice = 0x23EEFF
        val pink = 0xFF175C

        for (i in -4..4) {
            val x = i * 3.6f - 0.56f
            beams.box(x, 3f, -6f, 0.22f, 7f, 0.62f, 0x19202A)
            upperBeams.box(x, 4f, 0f, 0.32f, 0.45f, 13f, 0x343B56)
            cyan.box(x + 0.15f, 2f, -5.67f, 0.02f, 4f, 0.045f, ice)
            for (j in 0 until 5) beams.box(x, 0.35f + j * 0.76f, -5.7f, 0.29f, 0.04f, 0.25f, 0x424355)
            for (j in 0 until 4) upperRed.box(x + 0.45f + j * 0.13f, 0.42f, -5f, 0.055f, 0.3f, 0.05f, pink, rz = -0.38f)
        }
        // Diagonal wall trusses + cyan/pink neon bars moved to upper* so they hide cleanly in Track Select view
        for ((x, d) in listOf(-3.42f to 1f, 2.31f to -1f)) {
            for (i in 0..1) {
                val foot = x + d * (0.4f + 0.18f * i)
                val top = foot + d * 1.24f
                upperBeams.rod(foot, 0.2f, -4.29f, top, 4f, -4.29f, 0.075f, 0x12172A, 0.075f, 6)
                (if (d > 0f) upperCyan else upperRed).rod(foot, 0.2f, -4.2f, top, 4f, -4.2f, 0.02f, if (d > 0f) ice else pink, 0.02f, 6)
            }
        }
        for (y in floatArrayOf(0.21f, 0.32f, 3.48f, 3.66f, 3.9f)) {
            (if (y > 2f) upperBeams else beams).rod(-13f, y, -5.42f, 13f, y, -5.42f, 0.054f, 0x374556, 0.054f, 8)
        }
        for (i in 0 until 13) {
            val z = -5f + i * 0.8f
            upperBeams.box(0f, 4.2f, z, 24f, 0.17f, 0.29f, 0x252E40)
            if (i % 3 == 0) upperCyan.box(0f, 4.09f, z, 10f, 0.05f, 0.12f, 0xBBFAFF)
        }
        for (x in floatArrayOf(-7f, -4f, 4f, 7f)) {
            beams.box(x, 1.7f, -3f, 0.95f, 5f, 0.9f, 0x202332)
            red.box(x, 1.74f, -2.54f, 0.07f, 3.1f, 0.025f, pink)
            for (j in 0 until 9) beams.box(x, 0.25f + j * 0.32f, -2.52f, 1f, 0.038f, 0.16f, 0x454860)
        }
        // Louvered back panel for 07 bay sign
        beams.box(3.08f, 1.9f, -4.92f, 3.7f, 4.2f, 0.18f, 0x171C29)
        for (i in 0 until 13) beams.box(3.08f, 0.32f + i * 0.29f, -4.79f, 3.7f, 0.02f, 0.08f, 0x131626)
        red.box(3.08f, 0.22f, -4.65f, 3.6f, 0.025f, 0.04f, pink)
        upperCyan.box(-0.55f, 0.5f, -4.9f, 2f, 0.04f, 0.04f, ice)
        // Turntable LED compass ring + subtle floor seams
        for (i in 0 until 60) {
            val a = i * TAU / 60f
            val hot = i % 15 < 3
            val target = if (hot) red else cyan
            val tint = if (hot) pink else ice
            for (r in floatArrayOf(1.54f, 1.63f)) {
                target.box(r * sin(a), 0.004f, r * cos(a), if (hot) 0.1f else 0.15f, 0.006f, if (r == 1.54f) 0.012f else 0.024f, tint, ry = a)
            }
        }
        for (i in -6..6) {
            beams.box(i * 1.8f, -0.004f, 0f, 0.012f, 0.004f, 18f, 0x1A202D)
            beams.box(0f, -0.004f, i * 1.8f, 22f, 0.004f, 0.012f, 0x1A202D)
        }

        // Floor-anchored side tool rack (center sits at y=1.15f; legs extend down to y=-1.15f -> floor y=0)
        val rack = PartsBuilder(768)
        rack.box(0f, 0f, 0f, 1.32f, 1.66f, 0.13f, 0x131E34)
        for (side in floatArrayOf(-0.56f, 0.56f)) {
            rack.box(side, -0.99f, 0f, 0.09f, 0.34f, 0.11f, 0x1E273A)
            rack.box(side, -1.135f, 0.04f, 0.24f, 0.04f, 0.36f, 0x2A354C)
        }
        // Bottom shelf & frame rail
        rack.box(0f, -0.84f, 0.11f, 1.34f, 0.05f, 0.22f, 0x25324A)
        rack.box(0f, 0.85f, 0.02f, 1.36f, 0.06f, 0.17f, 0x25324A)
        for (i in 0 until 9) rack.box(0f, i * 0.17f - 0.69f, 0.075f, 1.19f, 0.023f, 0.04f, 0x356182)
        // Small side wrench & hex hardware anchored tightly to left rack slats
        for (i in 0 until 5) {
            rack.box(-0.42f + i * 0.07f, 0.42f - i * 0.04f, 0.10f, 0.024f, 0.22f + (i % 2) * 0.06f, 0.022f, 0x8BA4BE)
        }

        // Weapon display meshes anchored directly against the rack panel via steel mounting cradles (zero floating!)
        // 0: Armored gauntlets (拳套)
        val fistRack = PartsBuilder(384)
        for (dx in floatArrayOf(-0.18f, 0.18f)) {
            fistRack.box(dx, 0.12f, 0.095f, 0.16f, 0.05f, 0.09f, 0x3E526A) // wall bracket
            fistRack.box(dx, 0.04f, 0.135f, 0.19f, 0.22f, 0.10f, 0x2C3448) // cuff
            fistRack.box(dx, 0.16f, 0.155f, 0.22f, 0.14f, 0.11f, 0xF39F28) // armored knuckle plate
            for (k in -1..1) fistRack.box(dx + k * 0.055f, 0.21f, 0.185f, 0.04f, 0.06f, 0.05f, 0xCFDCEB)
        }
        // 1: Reinforced racing kick boots (重脚)
        val bootRack = PartsBuilder(384)
        for (dx in floatArrayOf(-0.21f, 0.21f)) {
            bootRack.box(dx, -0.52f, 0.11f, 0.18f, 0.04f, 0.14f, 0x3E526A) // shelf cradle
            bootRack.box(dx, -0.26f, 0.13f, 0.16f, 0.44f, 0.11f, 0x23293A) // shin guard body
            bootRack.box(dx, -0.44f, 0.19f, 0.17f, 0.12f, 0.22f, 0x1A1E2B) // boot toe
            bootRack.box(dx, -0.24f, 0.19f, 0.14f, 0.18f, 0.03f, 0xF39F28) // titanium shin slider
        }
        // 2: Coiled whip chain hung on twin steel pegs (铁链)
        val chainRack = PartsBuilder(512)
        for (px in floatArrayOf(-0.24f, 0.24f)) {
            chainRack.rod(px, 0.36f, 0.065f, px, 0.36f, 0.19f, 0.025f, 0x567391, 0.025f, 6)
        }
        for (i in 0 until 13) {
            val t = i / 12f
            val cx = -0.24f + t * 0.48f
            val cy = 0.34f - sin(t * PI.toFloat()) * 0.56f
            chainRack.torus(0.052f, 0.014f, 5, 10, 0xC8E1FA, cx, cy, 0.13f, ry = if (i % 2 == 0) 0f else 1.2f)
        }
        for (i in 0 until 7) {
            chainRack.torus(0.050f, 0.014f, 5, 10, 0x9BB8D6, 0.24f, 0.28f - i * 0.088f, 0.125f, ry = if (i % 2 == 0) 0.3f else 1.4f)
        }
        // 3: Racing bat seated firmly in upper & lower steel wall cradles (球棒)
        val batRack = PartsBuilder(384)
        // Upper and lower steel mounting brackets connecting rack face (z=0.065) to bat (z=0.125)
        batRack.box(0.14f, -0.34f, 0.105f, 0.14f, 0.05f, 0.095f, 0x587796)
        batRack.box(0.29f, 0.34f, 0.105f, 0.18f, 0.05f, 0.095f, 0x587796)
        batRack.rod(0.09f, -0.52f, 0.125f, 0.33f, 0.52f, 0.125f, 0.028f, 0xF39F28, 0.072f, 10)
        batRack.rod(0.09f, -0.52f, 0.125f, 0.15f, -0.26f, 0.125f, 0.032f, 0x202636, 0.030f, 8) // grip tape
        batRack.oval(0.085f, -0.54f, 0.125f, 0.045f, 0.03f, 0.045f, 0xD2DDE8) // pommel cap

        beamsMesh = beams.build()
        upperBeamsMesh = upperBeams.build()
        cyanMesh = cyan.build()
        upperCyanMesh = upperCyan.build()
        redMesh = red.build()
        upperRedMesh = upperRed.build()
        rackMesh = rack.build()
        rackWeapons = arrayOf(fistRack.build(), bootRack.build(), chainRack.build(), batRack.build())

        val fvd = VertexData(6)
        fvd.vertex(-20f, -0.007f, -20f, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        fvd.vertex(-20f, -0.007f, 20f, 0f, 1f, 0f, 0f, 1f, 0xFFFFFF)
        fvd.vertex(20f, -0.007f, 20f, 0f, 1f, 0f, 1f, 1f, 0xFFFFFF)
        fvd.vertex(-20f, -0.007f, -20f, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        fvd.vertex(20f, -0.007f, 20f, 0f, 1f, 0f, 1f, 1f, 0xFFFFFF)
        fvd.vertex(20f, -0.007f, -20f, 0f, 1f, 0f, 1f, 0f, 0xFFFFFF)
        floorQuad = StaticMesh(fvd.toBuffer(), 6)
        unitQuad = StaticMesh(buildPlaneQuad(1f, 1f).toBuffer(), 6)

        signTex = uploadTexture(garageSignBitmap(), mipmap = true)
        harbourTex = uploadTexture(loadAssetBitmap(assets, "harbour", maxDim = 1024, rgb565 = true) ?: createSolidBitmap(0xFF0E1B3A.toInt()), mipmap = true, rgb565 = true)
        concreteTex = uploadTexture(loadAssetBitmap(assets, "concrete", maxDim = 512, rgb565 = true) ?: createSolidBitmap(0xFF555566.toInt()), repeatX = true, repeatY = true, rgb565 = true)
        concreteNormTex = uploadTexture(loadAssetBitmap(assets, "concrete-normal", maxDim = 512) ?: createSolidBitmap(0xFF8080FF.toInt()), repeatX = true, repeatY = true)
        washTex = uploadTexture(radialGlowBitmap(0xFFFFFF, 64, 0.9f, 0.25f), mipmap = false)
        shadowTex = uploadTexture(radialGlowBitmap(0x000000, 64, 0.96f, 0.35f), mipmap = false)

        // Window rain streaks behind glass
        val rng = SeededRng(331)
        val rBuf = floatBuf(rainCount * 6 * 5)
        for (i in 0 until rainCount) {
            val x = rng.range(-11f, 11f)
            val y = rng.range(0f, 9f)
            val z = rng.range(-9f, -6f)
            val w = 0.015f
            val h = 0.22f
            rBuf.put(x - w).put(y).put(z).put(0f).put(0f)
            rBuf.put(x + w).put(y).put(z).put(1f).put(0f)
            rBuf.put(x + w + 0.02f).put(y + h).put(z).put(1f).put(1f)
            rBuf.put(x - w).put(y).put(z).put(0f).put(0f)
            rBuf.put(x + w + 0.02f).put(y + h).put(z).put(1f).put(1f)
            rBuf.put(x - w + 0.02f).put(y + h).put(z).put(0f).put(1f)
        }
        rBuf.flip()
        rainVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, rBuf.capacity() * 4, rBuf, GL_STATIC_DRAW)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }[0]

        // Create mirror reflection FBO
        val fbos = IntArray(1); glGenFramebuffers(1, fbos, 0); fbo = fbos[0]
        val texs = IntArray(1); glGenTextures(1, texs, 0); fboTex = texs[0]
        glBindTexture(GL_TEXTURE_2D, fboTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, fboW, fboH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        val rbos = IntArray(1); glGenRenderbuffers(1, rbos, 0); fboRbo = rbos[0]
        glBindRenderbuffer(GL_RENDERBUFFER, fboRbo)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, fboW, fboH)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, fboTex, 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, fboRbo)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            glDeleteFramebuffers(1, fbos, 0); fbo = 0
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    private fun ensureHoloMap(trackId: Int, road: Road) {
        if (mapTrack == trackId && mapTube != null) return
        mapTube?.dispose()
        if (mapCityVbo != 0) { glDeleteBuffers(1, intArrayOf(mapCityVbo), 0); mapCityVbo = 0 }
        mapTrack = trackId
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        val pts = Array(144) { i -> road.point(i * road.length / 144f, 0f) }
        for (p in pts) {
            minX = min(minX, p[0]); maxX = max(maxX, p[0])
            minY = min(minY, p[1]); maxY = max(maxY, p[1])
            minZ = min(minZ, p[2]); maxZ = max(maxZ, p[2])
        }
        val cx = (minX + maxX) * 0.5f; val cy = (minY + maxY) * 0.5f; val cz = (minZ + maxZ) * 0.5f
        val diag = sqrt((maxX - minX) * (maxX - minX) + (maxY - minY) * (maxY - minY) + (maxZ - minZ) * (maxZ - minZ)).coerceAtLeast(1f)
        val sc = 2.5f / diag
        val tube = PartsBuilder(2048)
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            tube.rod((a[0] - cx) * sc, (a[1] - cy) * sc, (a[2] - cz) * sc,
                (b[0] - cx) * sc, (b[1] - cy) * sc, (b[2] - cz) * sc, 0.018f, 0x35F4FF, 0.018f, 5)
        }
        mapTube = tube.build()
        val lines = ArrayList<FloatArray>(1024)
        fun e(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
            lines.add(floatArrayOf(ax, ay, az)); lines.add(floatArrayOf(bx, by, bz))
        }
        fun wireBox(cx0: Float, y0: Float, cz0: Float, hw: Float, h: Float, hd: Float = hw) {
            val y1 = y0 + h
            e(cx0 - hw, y0, cz0 - hd, cx0 + hw, y0, cz0 - hd)
            e(cx0 + hw, y0, cz0 - hd, cx0 + hw, y0, cz0 + hd)
            e(cx0 + hw, y0, cz0 + hd, cx0 - hw, y0, cz0 + hd)
            e(cx0 - hw, y0, cz0 + hd, cx0 - hw, y0, cz0 - hd)
            e(cx0 - hw, y1, cz0 - hd, cx0 + hw, y1, cz0 - hd)
            e(cx0 + hw, y1, cz0 - hd, cx0 + hw, y1, cz0 + hd)
            e(cx0 + hw, y1, cz0 + hd, cx0 - hw, y1, cz0 + hd)
            e(cx0 - hw, y1, cz0 + hd, cx0 - hw, y1, cz0 - hd)
            e(cx0 - hw, y0, cz0 - hd, cx0 - hw, y1, cz0 - hd)
            e(cx0 + hw, y0, cz0 - hd, cx0 + hw, y1, cz0 - hd)
            e(cx0 + hw, y0, cz0 + hd, cx0 + hw, y1, cz0 + hd)
            e(cx0 - hw, y0, cz0 + hd, cx0 - hw, y1, cz0 + hd)
        }
        fun wireRing(cx0: Float, y0: Float, cz0: Float, r: Float, segs: Int, tiltX: Float = 0f, tiltZ: Float = 0f) {
            val ctX = cos(tiltX); val stX = sin(tiltX)
            val ctZ = cos(tiltZ); val stZ = sin(tiltZ)
            fun pt(a: Float): FloatArray {
                val lx = cos(a) * r; val lz = sin(a) * r
                val y1 = -lz * stX; val z1 = lz * ctX
                val x2 = lx * ctZ - y1 * stZ; val y2 = lx * stZ + y1 * ctZ
                return floatArrayOf(cx0 + x2, y0 + y2, cz0 + z1)
            }
            for (i in 0 until segs) {
                val a = pt(i * TAU / segs); val b = pt((i + 1) * TAU / segs)
                e(a[0], a[1], a[2], b[0], b[1], b[2])
            }
        }
        fun wireCone(cx0: Float, y0: Float, cz0: Float, rBot: Float, rTop: Float, h: Float, segs: Int, rings: Int = 3) {
            for (k in 0..rings) {
                val t = k.toFloat() / rings
                wireRing(cx0, y0 + h * t, cz0, rBot + (rTop - rBot) * t, segs)
            }
            for (i in 0 until segs) {
                val a = i * TAU / segs
                e(cx0 + cos(a) * rBot, y0, cz0 + sin(a) * rBot, cx0 + cos(a) * rTop, y0 + h, cz0 + sin(a) * rTop)
            }
        }

        val yBase = -0.22f
        val rng = SeededRng(211 + trackId * 17)
        when (trackId) {
            0 -> {
                // Pacific Coast: layered coastal cliff terrace ridges + ocean wave contours
                mapAccentR = 0.38f; mapAccentG = 0.24f; mapAccentB = 0.20f
                for (row in 0..3) {
                    val rz = -0.82f + row * 0.24f
                    var prevX = -1.0f; var prevY = yBase
                    for (i in 0..14) {
                        val px = -1.0f + i * 2f / 14f
                        val py = yBase + (0.06f + 0.22f * sin(i * 0.55f + row * 0.9f).pow(2) + row * 0.045f) * (1f - abs(px) * 0.5f)
                        if (i > 0) {
                            e(prevX, prevY, rz, px, py, rz)
                            e(px, yBase, rz, px, py, rz)
                        }
                        prevX = px; prevY = py
                    }
                }
                for (w in 0..4) {
                    val wz = 0.16f + w * 0.18f
                    for (i in 0..11) {
                        val x0 = -0.95f + i * 1.9f / 12f
                        val x1 = -0.95f + (i + 1) * 1.9f / 12f
                        e(x0, yBase + 0.02f * sin(i * 1.1f + w), wz, x1, yBase + 0.02f * sin((i + 1) * 1.1f + w), wz)
                    }
                }
            }
            1 -> {
                // Neo-Kowloon: dense stepped skyline towers + rooftop antennas
                mapAccentR = 0.34f; mapAccentG = 0.16f; mapAccentB = 0.32f
                repeat(46) {
                    val h = 0.08f + rng.next().pow(1.4f) * 0.38f
                    val bx = rng.range(-0.92f, 0.92f); val bz = rng.range(-0.92f, 0.92f)
                    val hw = rng.range(0.03f, 0.065f)
                    wireBox(bx, yBase, bz, hw, h, hw)
                    if (rng.next() > 0.6f) e(bx, yBase + h, bz, bx, yBase + h + 0.09f, bz)
                }
            }
            2 -> {
                // Orbital Spire: concentric orbital station rings + tilted equatorial ring + tapered central spire
                mapAccentR = 0.14f; mapAccentG = 0.34f; mapAccentB = 0.44f
                wireRing(0f, yBase + 0.05f, 0f, 0.88f, 36)
                wireRing(0f, yBase + 0.16f, 0f, 0.56f, 32)
                wireRing(0f, yBase + 0.24f, 0f, 0.72f, 36, tiltX = 0.34f, tiltZ = 0.18f)
                wireRing(0f, yBase + 0.24f, 0f, 0.68f, 32, tiltX = -0.28f, tiltZ = -0.14f)
                wireCone(0f, yBase - 0.08f, 0f, 0.14f, 0.02f, 0.68f, 8, rings = 5)
            }
            3 -> {
                // Mount Fuji: iconic sweeping symmetrical volcanic cone with snow-cap elevation rings + Torii gate
                mapAccentR = 0.40f; mapAccentG = 0.24f; mapAccentB = 0.32f
                val fSteps = 6; val segs = 20
                for (k in 0..fSteps) {
                    val t = k.toFloat() / fSteps
                    val r = 0.86f * (1f - t).pow(1.45f) + 0.12f * t
                    wireRing(0f, yBase + t * 0.56f, -0.05f, r, segs)
                }
                for (i in 0 until segs) {
                    val a = i * TAU / segs
                    var pr = 0.86f; var py = yBase
                    for (k in 1..fSteps) {
                        val t = k.toFloat() / fSteps
                        val nr = 0.86f * (1f - t).pow(1.45f) + 0.12f * t
                        val ny = yBase + t * 0.56f
                        e(cos(a) * pr, py, -0.05f + sin(a) * pr, cos(a) * nr, ny, -0.05f + sin(a) * nr)
                        pr = nr; py = ny
                    }
                }
                // Miniature Torii gate silhouette in foreground
                val tz = 0.78f
                e(-0.18f, yBase, tz, -0.15f, yBase + 0.24f, tz)
                e(0.18f, yBase, tz, 0.15f, yBase + 0.24f, tz)
                e(-0.26f, yBase + 0.24f, tz, 0.26f, yBase + 0.24f, tz)
                e(-0.22f, yBase + 0.18f, tz, 0.22f, yBase + 0.18f, tz)
                e(0f, yBase + 0.18f, tz, 0f, yBase + 0.24f, tz)
            }
            4 -> {
                // Li River: dramatic Guilin karst pinnacle spires + winding river contour
                mapAccentR = 0.16f; mapAccentG = 0.36f; mapAccentB = 0.30f
                val peaks = arrayOf(
                    floatArrayOf(-0.62f, -0.35f, 0.19f, 0.48f),
                    floatArrayOf(-0.28f, -0.52f, 0.22f, 0.56f),
                    floatArrayOf(0.18f, -0.44f, 0.17f, 0.44f),
                    floatArrayOf(0.56f, -0.25f, 0.21f, 0.52f),
                    floatArrayOf(-0.55f, 0.32f, 0.16f, 0.36f),
                    floatArrayOf(0.46f, 0.40f, 0.18f, 0.40f),
                    floatArrayOf(-0.08f, 0.50f, 0.14f, 0.30f),
                )
                for (pk in peaks) {
                    wireCone(pk[0], yBase, pk[1], pk[2], pk[2] * 0.24f, pk[3], 8, rings = 3)
                }
                for (i in 0 until 16) {
                    val x0 = -0.92f + i * 1.84f / 16f
                    val x1 = -0.92f + (i + 1) * 1.84f / 16f
                    val z0 = 0.24f * sin(x0 * 3.1f)
                    val z1 = 0.24f * sin(x1 * 3.1f)
                    e(x0, yBase + 0.01f, z0, x1, yBase + 0.01f, z1)
                    e(x0, yBase + 0.01f, z0 + 0.12f, x1, yBase + 0.01f, z1 + 0.12f)
                }
            }
            5 -> {
                // The Bund: Oriental Pearl TV Tower silhouette + flanking Lujiazui skyline towers
                mapAccentR = 0.36f; mapAccentG = 0.18f; mapAccentB = 0.38f
                val px = 0f; val pz = 0f
                // Tripod base legs
                for (i in 0..2) {
                    val a = i * TAU / 3f
                    e(px + cos(a) * 0.24f, yBase, pz + sin(a) * 0.24f, px + cos(a) * 0.06f, yBase + 0.26f, pz + sin(a) * 0.06f)
                }
                // Central shaft + spire needle
                e(px, yBase, pz, px, yBase + 0.72f, pz)
                // Lower, upper & top pearl spheres (intersecting rings)
                for ((sy, sr) in listOf(0.18f to 0.105f, 0.44f to 0.075f, 0.58f to 0.038f)) {
                    wireRing(px, yBase + sy, pz, sr, 14)
                    wireRing(px, yBase + sy, pz, sr, 12, tiltX = 1.57f)
                    wireRing(px, yBase + sy, pz, sr, 12, tiltZ = 1.57f)
                }
                // Flanking Bund/Lujiazui towers
                wireBox(-0.48f, yBase, -0.22f, 0.08f, 0.42f, 0.08f)
                wireBox(0.50f, yBase, -0.18f, 0.09f, 0.48f, 0.09f)
                wireBox(0.32f, yBase, 0.34f, 0.07f, 0.28f, 0.07f)
                wireBox(-0.40f, yBase, 0.36f, 0.07f, 0.24f, 0.07f)
            }
            else -> {
                // Brooklyn Bridge: twin Gothic arched towers + parabolic suspension cables + vertical suspenders
                mapAccentR = 0.40f; mapAccentG = 0.28f; mapAccentB = 0.16f
                for (tx in floatArrayOf(-0.48f, 0.48f)) {
                    for (side in floatArrayOf(-0.14f, 0.14f)) {
                        wireBox(tx, yBase, side, 0.045f, 0.52f, 0.04f)
                    }
                    // Crossbeams and Gothic arch outline
                    e(tx, yBase + 0.52f, -0.18f, tx, yBase + 0.52f, 0.18f)
                    e(tx, yBase + 0.26f, -0.18f, tx, yBase + 0.26f, 0.18f)
                    e(tx, yBase + 0.44f, -0.10f, tx, yBase + 0.50f, -0.04f)
                    e(tx, yBase + 0.44f, 0.10f, tx, yBase + 0.50f, 0.04f)
                }
                // Parabolic main suspension cables + deck + vertical suspenders
                for (side in floatArrayOf(-0.14f, 0.14f)) {
                    e(-1.02f, yBase + 0.08f, side, 1.02f, yBase + 0.08f, side)
                    for (i in 0 until 24) {
                        val x0 = -1.02f + i * 2.04f / 24f
                        val x1 = -1.02f + (i + 1) * 2.04f / 24f
                        fun cy(x: Float) = when {
                            x < -0.48f -> yBase + 0.08f + ((x + 1.02f) / 0.54f) * 0.44f
                            x > 0.48f -> yBase + 0.08f + ((1.02f - x) / 0.54f) * 0.44f
                            else -> yBase + 0.12f + (x / 0.48f).pow(2) * 0.40f
                        }
                        e(x0, cy(x0), side, x1, cy(x1), side)
                        if (i % 2 == 0) e(x0, yBase + 0.08f, side, x0, cy(x0), side)
                    }
                }
            }
        }
        mapCityVerts = lines.size
        val lb = floatBuf(lines.size * VERTS_STRIDE_FLOATS)
        for (p in lines) {
            lb.put(p[0]).put(p[1]).put(p[2]).put(0f).put(1f).put(0f).put(0.5f).put(0.5f).put(0.90f).put(0.95f).put(1f)
        }
        lb.flip()
        mapCityVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, lb.capacity() * 4, lb, GL_STATIC_DRAW)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }[0]
    }

    private val idMat = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val tmpMat = FloatArray(16)
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val mirrorVp = FloatArray(16)
    private val bikeMat = FloatArray(16)

    private var smoothOffX = 0f
    private var smoothOffY = 0f
    private var smoothCamY = 1.15f
    private var smoothCamZ = 4.6f

    private fun setupGarageLights(shaders: ShaderLib, eyeX: Float, eyeY: Float, eyeZ: Float, curVp: FloatArray, mirror: Boolean) {
        val lit = shaders.lit
        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, curVp, 0)
        glUniform3f(lit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform3f(lit.u("uKeyDir"), -0.52f, if (mirror) -0.78f else 0.78f, 0.45f)
        glUniform3f(lit.u("uKeyCol"), 0.72f, 0.96f, 1.18f)
        glUniform3f(lit.u("uRimDir"), 0.62f, if (mirror) -0.55f else 0.55f, -0.52f)
        glUniform3f(lit.u("uRimCol"), 1.05f, 0.28f, 0.56f)
        glUniform3f(lit.u("uHemiSky"), 0.30f, 0.38f, 0.58f)
        glUniform3f(lit.u("uHemiGround"), 0.07f, 0.08f, 0.15f)
        glUniform4f(lit.u("uFog"), 0.025f, 0.045f, 0.12f, 0.048f)
        glUniform1f(lit.u("uTone"), 1f)
    }

    private fun drawInterior(
        shaders: ShaderLib,
        bike: BikeRig,
        angle: Float,
        time: Float,
        neonHex: Int,
        showTracks: Boolean,
        detail: Boolean,
        mirror: Boolean,
        curVp: FloatArray,
        eyeX: Float, eyeY: Float, eyeZ: Float,
        selectedWeapon: Int = 0,
    ) {
        val unlit = shaders.unlit
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, curVp, 0)
        glUniform3f(unlit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform1f(unlit.u("uTone"), 1f)
        glActiveTexture(GL_TEXTURE0)

        // Harbour window backdrop
        glBindTexture(GL_TEXTURE_2D, harbourTex)
        glUniform3f(unlit.u("uGain"), 0.78f, 0.86f, 1.05f)
        glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
        Matrix.setIdentityM(tmpMat, 0)
        Matrix.translateM(tmpMat, 0, 1.9f, 2.75f, -15f)
        Matrix.scaleM(tmpMat, 0, 26f, 13f, 1f)
        unitQuad.drawSingle(tmpMat)

        // 07 weathered panel sign
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glBindTexture(GL_TEXTURE_2D, signTex)
        glUniform3f(unlit.u("uGain"), 1f, 1f, 1f)
        Matrix.setIdentityM(tmpMat, 0)
        Matrix.translateM(tmpMat, 0, 2.26f, 1.85f, -4.65f)
        Matrix.scaleM(tmpMat, 0, 1.66f, 1.66f, 1f)
        unitQuad.drawSingle(tmpMat, 1f, 1f, 1f, 0.56f)
        glDisable(GL_BLEND)

        // Steel structure & tool rack
        setupGarageLights(shaders, eyeX, eyeY, eyeZ, curVp, mirror)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        glUniform1f(shaders.lit.u("uHasNormal"), 0f)
        glUniform1f(shaders.lit.u("uUvScale"), 1f)
        glUniform1f(shaders.lit.u("uAlphaTest"), 0f)
        glUniform4f(shaders.lit.u("uMat"), 0.4f, 0.55f, 0.1f, 0f)
        beamsMesh.drawSingle(idMat)
        if (!showTracks) {
            upperBeamsMesh.drawSingle(idMat)
        }
        if (detail && !showTracks) {
            Matrix.setIdentityM(tmpMat, 0)
            Matrix.translateM(tmpMat, 0, -2.3f, 1.15f, -2.9f)
            rackMesh.drawSingle(tmpMat)
            val wi = selectedWeapon.coerceIn(0, rackWeapons.lastIndex)
            rackWeapons[wi].drawSingle(tmpMat)
        }

        // Emissive neon strips
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, curVp, 0)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        glUniform3f(unlit.u("uGain"), 1.65f, 1.65f, 1.65f)
        glUniform4f(unlit.u("uFog"), 0.035f, 0.06f, 0.15f, 0.048f)
        cyanMesh.drawSingle(idMat)
        redMesh.drawSingle(idMat)
        if (!showTracks) {
            upperCyanMesh.drawSingle(idMat)
            upperRedMesh.drawSingle(idMat)
        }

        // Animated rain outside window
        if (!mirror) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            val rsh = shaders.rain
            rsh.use()
            glUniformMatrix4fv(rsh.u("uVP"), 1, false, curVp, 0)
            glUniform3f(rsh.u("uOffset"), 0f, -(time * 4f) % 4f, 0f)
            glUniform3f(rsh.u("uEye"), eyeX, eyeY, eyeZ)
            glUniform1f(rsh.u("uHeight"), 9f)
            glUniform4f(rsh.u("uColor"), 0.58f, 0.85f, 1f, 0.18f)
            glBindBuffer(GL_ARRAY_BUFFER, rainVbo)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 20, 0)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 20, 12)
            for (i in listOf(1, 3, 4, 5, 6, 7)) glDisableVertexAttribArray(i)
            glDrawArrays(GL_TRIANGLES, 0, rainCount * 6)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
            glDepthMask(true)
            glDisable(GL_BLEND)
        }

        // Hero motorcycle OR holographic track preview
        if (!showTracks) {
            val yawDeg = (2.22f + angle + if (detail) 0f else 0.14f * sin(time * 0.29f)) * 57.29578f
            Matrix.setIdentityM(bikeMat, 0)
            Matrix.translateM(bikeMat, 0, 0f, 0.002f * sin(38f * time), 0f)
            Matrix.rotateM(bikeMat, 0, yawDeg, 0f, 1f, 0f)
            if (!mirror) {
                // Wheel contact shadows & neon underglow wash
                glEnable(GL_BLEND)
                glDepthMask(false)
                unlit.use()
                glUniformMatrix4fv(unlit.u("uVP"), 1, false, curVp, 0)
                glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
                glUniform1f(unlit.u("uTone"), 0f)
                glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                glBindTexture(GL_TEXTURE_2D, shadowTex)
                for (z in floatArrayOf(-0.79f, 0.79f)) {
                    Matrix.translateM(tmpMat, 0, bikeMat, 0, 0f, 0.01f, z)
                    Matrix.rotateM(tmpMat, 0, -90f, 1f, 0f, 0f)
                    Matrix.scaleM(tmpMat, 0, 0.65f, 0.96f, 1f)
                    unitQuad.drawSingle(tmpMat, 1f, 1f, 1f, 0.92f)
                }
                glBlendFunc(GL_ONE, GL_ONE)
                glBindTexture(GL_TEXTURE_2D, washTex)
                val nr = (neonHex shr 16 and 255) / 255f
                val ng = (neonHex shr 8 and 255) / 255f
                val nb = (neonHex and 255) / 255f
                val pulse = 0.30f + 0.06f * cos(time * 2.45f)
                Matrix.translateM(tmpMat, 0, bikeMat, 0, 0f, 0.015f, 0f)
                Matrix.rotateM(tmpMat, 0, -90f, 1f, 0f, 0f)
                Matrix.scaleM(tmpMat, 0, 1.8f, 2.5f, 1f)
                unitQuad.drawSingle(tmpMat, nr * pulse, ng * pulse, nb * pulse, 1f)
                glDepthMask(true)
                glDisable(GL_BLEND)
            }
            setupGarageLights(shaders, eyeX, eyeY, eyeZ, curVp, mirror)
            bike.draw(shaders, bikeMat, 0f, 0f, 0f, false, 0f, 0f, 0f, 0f, 0f, 0, 0f, time, showroom = true, groundDrop = 0f)
        } else {
            val mt = mapTube
            if (mt != null && mapCityVbo != 0) {
                Matrix.setIdentityM(tmpMat, 0)
                Matrix.translateM(tmpMat, 0, 0f, 0.92f, 0f)
                Matrix.rotateM(tmpMat, 0, time * 12f, 0f, 1f, 0f)
                unlit.use()
                glUniformMatrix4fv(unlit.u("uVP"), 1, false, curVp, 0)
                glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
                glUniform1f(unlit.u("uTone"), 1f)
                glBindTexture(GL_TEXTURE_2D, whiteTex)
                glUniform3f(unlit.u("uGain"), 0.5f, 2.2f, 2.6f)
                mt.drawSingle(tmpMat)
                glEnable(GL_BLEND)
                glBlendFunc(GL_ONE, GL_ONE)
                glDepthMask(false)
                glUniform3f(unlit.u("uGain"), mapAccentR, mapAccentG, mapAccentB)
                glBindBuffer(GL_ARRAY_BUFFER, mapCityVbo)
                glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
                glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
                glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
                glEnableVertexAttribArray(3); glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
                for (k in 4..7) glDisableVertexAttribArray(k)
                glVertexAttrib4f(4, tmpMat[0], tmpMat[1], tmpMat[2], 1f)
                glVertexAttrib4f(5, tmpMat[4], tmpMat[5], tmpMat[6], 1f)
                glVertexAttrib4f(6, tmpMat[8], tmpMat[9], tmpMat[10], 1f)
                glVertexAttrib4f(7, tmpMat[12], tmpMat[13], tmpMat[14], 0.35f)
                glLineWidth(1.5f)
                glDrawArrays(GL_LINES, 0, mapCityVerts)
                glBindBuffer(GL_ARRAY_BUFFER, 0)
                glDepthMask(true)
                glDisable(GL_BLEND)
            }
        }
    }

    fun render(
        shaders: ShaderLib,
        bike: BikeRig,
        angle: Float,
        neonHex: Int,
        showTracks: Boolean,
        detail: Boolean,
        road: Road?,
        trackId: Int,
        aspect: Float,
        vpW: Int,
        vpH: Int,
        dt: Float,
        time: Float,
        selectedWeapon: Int = 0,
    ) {
        if (showTracks && road != null) ensureHoloMap(trackId, road)
        val portrait = aspect <= 1f
        val targetZ = (if (portrait) max(5f, 4.15f / aspect) else max(4.2f, 8.2f / aspect)) * if (detail) 1.12f else 1f
        val targetY = if (showTracks) 3.4f else if (detail) 1.48f else 1.08f
        // The Compose control panel occupies the right 44% in landscape.
        val targetOffX = if (portrait) 0f else -0.44f
        val targetOffY = if (portrait) (if (detail || showTracks) 0.46f else 0.34f) else -0.15f
        val k = if (dt <= 0f) 1f else 1f - exp(-dt * 7f)
        smoothCamY += (targetY - smoothCamY) * k
        smoothCamZ += (targetZ - smoothCamZ) * k
        smoothOffX += (targetOffX - smoothOffX) * k
        smoothOffY += (targetOffY - smoothOffY) * k

        // 1. Mirror reflection FBO pass (flipped camera across y=0)
        if (fbo != 0) {
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
            glViewport(0, 0, fboW, fboH)
            glClearColor(0.05f, 0.08f, 0.19f, 1f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            Matrix.perspectiveM(proj, 0, if (portrait) 42f else 34f, aspect, 0.2f, 60f)
            proj[8] = -smoothOffX
            proj[9] = smoothOffY
            Matrix.setLookAtM(view, 0, 0f, -smoothCamY, smoothCamZ, 0f, -0.69f, 0f, 0f, 1f, 0f)
            Matrix.multiplyMM(mirrorVp, 0, proj, 0, view, 0)
            glDisable(GL_CULL_FACE)
            drawInterior(shaders, bike, angle, time, neonHex, showTracks, detail, true, mirrorVp, 0f, -smoothCamY, smoothCamZ, selectedWeapon)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }

        // 2. Main screen pass
        glViewport(0, 0, vpW, vpH)
        glClearColor(0.06f, 0.085f, 0.2f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(proj, 0, if (portrait) 42f else 34f, aspect, 0.2f, 60f)
        proj[8] = -smoothOffX
        proj[9] = -smoothOffY
        Matrix.setLookAtM(view, 0, 0f, smoothCamY, smoothCamZ, 0f, 0.69f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        // Draw reflective concrete floor first
        val gf = shaders.garageFloor
        gf.use()
        glUniformMatrix4fv(gf.u("uVP"), 1, false, vp, 0)
        glUniform3f(gf.u("uEye"), 0f, smoothCamY, smoothCamZ)
        glUniform1f(gf.u("uHasMirror"), if (fbo != 0) 1f else 0f)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, fboTex); glUniform1i(gf.u("uReflect"), 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, concreteTex); glUniform1i(gf.u("uConcrete"), 1)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, concreteNormTex); glUniform1i(gf.u("uGrain"), 2)
        floorQuad.drawSingle(idMat)
        glActiveTexture(GL_TEXTURE0)

        glDisable(GL_CULL_FACE)
        drawInterior(shaders, bike, angle, time, neonHex, showTracks, detail, false, vp, 0f, smoothCamY, smoothCamZ, selectedWeapon)
    }

    fun dispose() {
        beamsMesh.dispose(); upperBeamsMesh.dispose()
        cyanMesh.dispose(); upperCyanMesh.dispose()
        redMesh.dispose(); upperRedMesh.dispose()
        rackMesh.dispose()
        rackWeapons.forEach { it.dispose() }
        floorQuad.dispose(); unitQuad.dispose()
        mapTube?.dispose()
        if (mapCityVbo != 0) glDeleteBuffers(1, intArrayOf(mapCityVbo), 0)
        glDeleteTextures(6, intArrayOf(signTex, harbourTex, concreteTex, concreteNormTex, washTex, shadowTex), 0)
        glDeleteBuffers(1, intArrayOf(rainVbo), 0)
        if (fbo != 0) {
            glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            glDeleteTextures(1, intArrayOf(fboTex), 0)
            glDeleteRenderbuffers(1, intArrayOf(fboRbo), 0)
        }
    }
}

// Shared road renderer for the original cup and world routes.
internal class TrackScene(
    val trackId: Int,
    val road: Road,
    private val gates: FloatArray,
    assets: AssetManager,
    private val whiteTex: Int,
    private val noiseTex: Int,
    private val skyDome: StaticMesh,
) {
    private val segments = 24
    private val segLen = road.length / segments
    private val roadMesh: StaticMesh
    private val vergeMesh: StaticMesh
    private val railLitMesh: StaticMesh
    private val railGlowMesh: StaticMesh
    private val signMesh: StaticMesh
    private val lineMesh: StaticMesh
    private val gantryFrame: StaticMesh
    private val gantryLit: StaticMesh
    private val gantryBanner: StaticMesh
    private val gantryStripe: StaticMesh
    private val oceanMesh: StaticMesh
    private val portalQuad: StaticMesh
    private val padsMesh: StaticMesh
    private val oilDisc: StaticMesh
    private val cliffMeshes: Array<StaticMesh?> = arrayOfNulls(segments)
    private val sceneryBatches = ArrayList<SceneryBatch>()
    private val pickupSpriteQuad: StaticMesh

    private val roadAlbedoTex: Int
    private val roadNormTex: Int
    private val roadMaskTex: Int
    private val skyTex: Int
    private val cliffTex: Int
    private val blossomTex: Int
    private val cliffNormTex: Int
    private val facadeTex: Int
    private val sponsorTex: Int
    private val finishBannerTex: Int
    private val finishStripeTex: Int
    private val signTex: Int
    private val portalTex: Int
    private val pickupTex = IntArray(4)

    // Real-time vehicle light reflection texture on wet asphalt (32 x 128 RGBA)
    private val lightPixels = ByteArray(32 * 128 * 4)
    private val lightBuf = ByteBuffer.allocateDirect(lightPixels.size)
    private val roadLightsTex: Int

    // Orbital rain streaks
    private val rainVbo: Int
    private val rainCount = 650

    private val roadBoundaries = IntArray(segments + 1)
    private val vergeBoundaries = IntArray(segments + 1)
    private val litBoundaries = IntArray(segments + 1)
    private val railBoundaries = IntArray(segments + 1)
    private val signBoundaries = IntArray(segments + 1)
    private var lastChunkDist = -9999f

    private class SceneryBatch(
        val mesh: StaticMesh,
        val kind: Int, // 0=lit, 1=emissive, 2=facadeTower, 3=facadeSpire, 4=sponsorTex
        val entries: ArrayList<Pair<Float, FloatArray>>,
        val list: InstanceList,
        val rough: Float = 0.72f,
        val metal: Float = 0.1f,
    )

    init {
        val rng = SeededRng(433)
        roadAlbedoTex = uploadTexture(loadAssetBitmap(assets, "asphalt", maxDim = 512, rgb565 = true) ?: createSolidBitmap(0xFF343440.toInt()), repeatX = true, repeatY = true, rgb565 = true)
        roadNormTex = uploadTexture(loadAssetBitmap(assets, "asphalt-normal", maxDim = 512) ?: createSolidBitmap(0xFF8080FF.toInt()), repeatX = true, repeatY = true)
        roadMaskTex = uploadTexture(roadMaskBitmap(), repeatX = false, repeatY = true)
        skyTex = when (trackId) {
            0 -> uploadTexture(loadAssetBitmap(assets, "sunset", maxDim = 1024, rgb565 = true) ?: createSolidBitmap(0xFF662A44.toInt()), repeatX = true, repeatY = false, mipmap = false, rgb565 = true)
            in 3..6 -> uploadTexture(loadAssetBitmap(assets, "worlds", maxDim = 1280, rgb565 = true) ?: createSolidBitmap(0xFF608095.toInt()), mipmap = false, rgb565 = true)
            2 -> uploadTexture(loadAssetBitmap(assets, "moon", maxDim = 512, rgb565 = true) ?: createSolidBitmap(0xFF8899BB.toInt()), repeatX = true, repeatY = false, mipmap = true, rgb565 = true)
            else -> whiteTex
        }
        blossomTex = whiteTex
        cliffTex = if (trackId == 0 || trackId == 4) uploadTexture(loadAssetBitmap(assets, "cliff", maxDim = 512, rgb565 = true) ?: createSolidBitmap(0xFF556088.toInt()), repeatX = true, repeatY = true, rgb565 = true) else whiteTex
        cliffNormTex = if (trackId == 0) uploadTexture(loadAssetBitmap(assets, "cliff-normal", maxDim = 512) ?: createSolidBitmap(0xFF8080FF.toInt()), repeatX = true, repeatY = true) else whiteTex
        facadeTex = if (trackId != 0) uploadTexture(loadAssetBitmap(assets, "facades", maxDim = 512, rgb565 = true) ?: createSolidBitmap(0xFF202A45.toInt()), repeatX = false, repeatY = true, rgb565 = true) else whiteTex
        sponsorTex = uploadTexture(sponsorBitmap(trackId), mipmap = true)
        finishBannerTex = uploadTexture(finishBannerBitmap(), mipmap = true)
        finishStripeTex = uploadTexture(finishStripeBitmap(), mipmap = true)
        signTex = uploadTexture(roadSignBitmap(), mipmap = true)
        portalTex = uploadTexture(boostPortalBitmap(), mipmap = true)
        for (k in 0..3) pickupTex[k] = uploadTexture(pickupInsigniaBitmap(k + 1), mipmap = true)

        roadLightsTex = IntArray(1).also {
            glGenTextures(1, it, 0)
            glBindTexture(GL_TEXTURE_2D, it[0])
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 32, 128, 0, GL_RGBA, GL_UNSIGNED_BYTE, lightBuf)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        }[0]

        // Build continuous road strip + kerbs + barriers + embankments + LED rail strips + turn signs
        val roadVd = VertexData(segments * 40 * 6)
        val vergeVd = VertexData(segments * 40 * 48)
        val litVd = VertexData(segments * 40 * 12)
        val railVd = VertexData(segments * 40 * 12)
        val signVd = VertexData(segments * 6 * 6)

        val edge = road.width + 0.9f
        fun pt(s: Float, x: Float, y: Float = 0f) = road.point(s, x * edge / 8.5f, y)
        val redCol = 0xDB2A16
        val concreteCol = 0xA6A0A0
        val greyCol = 0x686677
        val darkCol = 0x231C2C
        val cyanCol = 0x00F0FF
        val whiteCol = 0xFFFFFF

        for (i in 0 until segments) {
            val start = i * segLen
            val end = start + segLen
            val steps = 32
            for (j in 0 until steps) {
                val a = start + j * segLen / steps
                val b = a + segLen / steps
                val txA = -road.sample(a, 4); val tzA = road.sample(a, 3)
                val txB = -road.sample(b, 4); val tzB = road.sample(b, 3)
                val p0 = pt(a, -8.5f); val p1 = pt(a, 8.5f)
                val p2 = pt(b, 8.5f); val p3 = pt(b, -8.5f)
                val v0 = a / segLen * 5f; val v1 = b / segLen * 5f
                // Store tangent in color slot (aCol) for tangent-space normal mapping!
                roadVd.vertex(p0[0], p0[1], p0[2], 0f, 1f, 0f, 0f, v0, txA, 0f, tzA)
                roadVd.vertex(p1[0], p1[1], p1[2], 0f, 1f, 0f, 1f, v0, txA, 0f, tzA)
                roadVd.vertex(p2[0], p2[1], p2[2], 0f, 1f, 0f, 1f, v1, txB, 0f, tzB)
                roadVd.vertex(p0[0], p0[1], p0[2], 0f, 1f, 0f, 0f, v0, txA, 0f, tzA)
                roadVd.vertex(p2[0], p2[1], p2[2], 0f, 1f, 0f, 1f, v1, txB, 0f, tzB)
                roadVd.vertex(p3[0], p3[1], p3[2], 0f, 1f, 0f, 0f, v1, txB, 0f, tzB)

                for (side in intArrayOf(-1, 1)) {
                    val sf = side.toFloat()
                    fun strip(target: VertexData, x0: Float, y0: Float, x1: Float, y1: Float, hex: Int) {
                        val q0 = pt(a, x0 * sf, y0); val q1 = pt(a, x1 * sf, y1)
                        val q2 = pt(b, x1 * sf, y1); val q3 = pt(b, x0 * sf, y0)
                        target.quadFlat(
                            q0[0], q0[1], q0[2], 0f, 0f, q1[0], q1[1], q1[2], 1f, 0f,
                            q2[0], q2[1], q2[2], 1f, 1f, q3[0], q3[1], q3[2], 0f, 1f, hex,
                        )
                    }
                    // Kerbs, concrete barriers, embankments & neon barrier rail
                    strip(vergeVd, 8.05f, 0.008f, 8.5f, 0.064f, if (j % 2 == 0) redCol else concreteCol)
                    strip(vergeVd, 8.42f, 0f, 8.42f, 0.24f, greyCol)
                    strip(vergeVd, 8.42f, 0.24f, 8.85f, 0.24f, concreteCol)
                    strip(vergeVd, 8.85f, 0.24f, 8.85f, if (trackId >= 3) -1.8f else -42f, darkCol)
                    if (trackId >= 3) {
                        strip(vergeVd, 8.85f, -1.8f, 0f, -1.8f, darkCol)
                    } else if (side < 0) {
                        strip(vergeVd, 8.8f, -0.05f, 12.8f, -0.45f, darkCol)
                        strip(vergeVd, 12.8f, -0.45f, 15.2f, -5.8f, greyCol)
                        strip(vergeVd, 15.2f, -5.8f, 19.2f, -38f, darkCol)
                    }
                    strip(vergeVd, 8.39f, 0.42f, 8.33f, 0.59f, greyCol)
                    strip(vergeVd, 8.33f, 0.59f, 8.43f, 0.71f, concreteCol)
                    strip(vergeVd, 8.43f, 0.71f, 8.33f, 0.83f, greyCol)
                    strip(vergeVd, 8.33f, 0.83f, 8.5f, 0.89f, whiteCol)
                    // Continuous glowing cyan/magenta neon rail line
                    strip(railVd, 8.38f, 0.84f, 8.38f, 0.90f, if (side < 0) cyanCol else (if (trackId == 0) 0xFFB540 else 0xFF2880))
                    if (j % 3 == 0) {
                        val q0 = pt(a, sf * 8.27f, 0.59f); val q1 = pt(a + 0.45f, sf * 8.27f, 0.59f)
                        val q2 = pt(a + 0.45f, sf * 8.27f, 0.77f); val q3 = pt(a, sf * 8.27f, 0.77f)
                        litVd.quadFlat(
                            q0[0], q0[1], q0[2], 0f, 0f, q1[0], q1[1], q1[2], 1f, 0f,
                            q2[0], q2[1], q2[2], 1f, 1f, q3[0], q3[1], q3[2], 0f, 1f,
                            if (side < 0) cyanCol else redCol,
                        )
                    }
                }
            }
            // Turn chevron road signs at sharp bends
            for (j in 0 until 3) {
                val s = start + 16f + j * segLen / 3f
                val turn = road.sample(s + 15f, 6)
                if (abs(turn) > 0.006f || (i == 0 && j == 1)) {
                    val side = if (turn < 0f) 1f else -1f
                    for (k in 0..2) {
                        val d = s + k * 9f
                        val x = side * 8.85f
                        fun at(w: Float, y: Float) = pt(d + w * 0.42f, x + w * side, y)
                        val s0 = at(0.68f, 1.24f); val s1 = at(-0.68f, 1.24f)
                        val s2 = at(-0.68f, 2.87f); val s3 = at(0.68f, 2.87f)
                        signVd.quadFlat(
                            s0[0], s0[1], s0[2], 0f, 1f, s1[0], s1[1], s1[2], 1f, 1f,
                            s2[0], s2[1], s2[2], 1f, 0f, s3[0], s3[1], s3[2], 0f, 0f, whiteCol,
                        )
                        val p0 = at(0.08f, 0.3f); val p1 = at(-0.08f, 0.3f)
                        val p2 = at(-0.08f, 1.7f); val p3 = at(0.08f, 1.7f)
                        vergeVd.quadFlat(
                            p0[0], p0[1], p0[2], 0f, 0f, p1[0], p1[1], p1[2], 1f, 0f,
                            p2[0], p2[1], p2[2], 1f, 1f, p3[0], p3[1], p3[2], 0f, 1f, greyCol,
                        )
                    }
                }
            }
            // Coastal cliff continuous mesh chunks (track 0)
            if (trackId == 0) cliffMeshes[i] = buildCliffChunk(start, end)
            roadBoundaries[i + 1] = roadVd.vertexCount
            vergeBoundaries[i + 1] = vergeVd.vertexCount
            litBoundaries[i + 1] = litVd.vertexCount
            railBoundaries[i + 1] = railVd.vertexCount
            signBoundaries[i + 1] = signVd.vertexCount
        }
        roadMesh = StaticMesh(roadVd.toBuffer(), roadVd.vertexCount)
        vergeMesh = StaticMesh(vergeVd.toBuffer(), vergeVd.vertexCount)
        railLitMesh = StaticMesh(litVd.toBuffer(), litVd.vertexCount)
        railGlowMesh = StaticMesh(railVd.toBuffer(), railVd.vertexCount)
        signMesh = StaticMesh(signVd.toBuffer(), signVd.vertexCount)

        // Build scenery instanced batches (streetlamps, palms, towers, spires, flight rings, tunnels, sponsor boards, bay islands)
        buildSceneryBatches(rng, edge)

        // Racing line ribbon mesh (Web line.ts)
        val lineVd = VertexData(road.count * 6)
        val gateCount = (gates.size - 1) / 2
        val offsets = FloatArray(road.count) { i ->
            val s = i * road.length / road.count
            var x = (road.sample(s + 12f, 6) * 180f).coerceIn(-2.6f, 2.6f)
            for (g in 0 until gateCount) {
                val gs = gates[1 + g * 2]; val gx = gates[2 + g * 2]
                val gap = road.delta(s, gs)
                val limit = if (gap > 0f) 91f else 62f
                val wRaw = ((abs(gap) - 7f) / (limit - 7f)).coerceIn(0f, 1f)
                val weight = 1f - wRaw * wRaw * (3f - 2f * wRaw)
                x += (gx - x) * weight
            }
            x
        }
        fun lineEdge(i: Int, side: Float): FloatArray {
            var x = 0f
            for (k in -9..9) x += offsets[(i + k + road.count) % road.count] / 19f
            return road.point(i * road.length / road.count, x + side * 0.55f, 0.05f)
        }
        for (i in 0 until road.count) {
            val a = i * road.length / road.count
            val b = (i + 1) * road.length / road.count
            val stress = maxOf(
                abs(road.sample(a, 6)), abs(road.sample(a + 10f, 6)),
                abs(road.sample(a + 20f, 6)), abs(road.sample(a + 30f, 6)),
            )
            val l0 = lineEdge(i, -1f); val l1 = lineEdge(i, 1f)
            val l2 = lineEdge((i + 1) % road.count, 1f); val l3 = lineEdge((i + 1) % road.count, -1f)
            lineVd.vertex(l0[0], l0[1], l0[2], 0f, 1f, 0f, 0f, a, stress, 0f, 0f)
            lineVd.vertex(l1[0], l1[1], l1[2], 0f, 1f, 0f, 1f, a, stress, 0f, 0f)
            lineVd.vertex(l2[0], l2[1], l2[2], 0f, 1f, 0f, 1f, b, stress, 0f, 0f)
            lineVd.vertex(l0[0], l0[1], l0[2], 0f, 1f, 0f, 0f, a, stress, 0f, 0f)
            lineVd.vertex(l2[0], l2[1], l2[2], 0f, 1f, 0f, 1f, b, stress, 0f, 0f)
            lineVd.vertex(l3[0], l3[1], l3[2], 0f, 1f, 0f, 0f, b, stress, 0f, 0f)
        }
        lineMesh = StaticMesh(lineVd.toBuffer(), lineVd.vertexCount)

        // Boost gate chevron floor pads + portal quad
        val padVd = VertexData(gateCount * 4 * 2 * 6)
        val radius = gates.getOrElse(0) { 2.5f }
        for (g in 0 until gateCount) {
            val gs = gates[1 + g * 2]; val gx = gates[2 + g * 2]
            for (j in 0 until 4) {
                val a = gs - 0.55f - j * 1.88f
                for (dir in intArrayOf(-1, 1)) {
                    val tip = gx + dir * (radius - 0.2f)
                    val q0 = road.point(a, gx, 0.068f); val q1 = road.point(a - 0.83f, tip, 0.068f)
                    val q2 = road.point(a - 1.26f, tip, 0.068f); val q3 = road.point(a - 0.43f, gx, 0.068f)
                    padVd.quadFlat(q0[0], q0[1], q0[2], 0f, 0f, q1[0], q1[1], q1[2], 1f, 0f, q2[0], q2[1], q2[2], 1f, 1f, q3[0], q3[1], q3[2], 0f, 1f, 0x08FFCC)
                }
            }
        }
        padsMesh = StaticMesh(padVd.toBuffer(), padVd.vertexCount)
        portalQuad = StaticMesh(buildPlaneQuad(radius * 768f / 278f, 3.52f).toBuffer(), 6)

        // Finish line gantry (Web finish.ts)
        val gf = PartsBuilder(512)
        val gl = PartsBuilder(512)
        for (d in intArrayOf(-1, 1)) {
            gf.box(d * 8.9f, 3.6f, 0f, 0.76f, 7.2f, 1.13f, 0x141322)
            for (i in 0 until 5) gl.box(d * 8.9f, 2.6f + i * 0.72f, 0.583f, 0.68f, 0.25f, 0.04f, 0xFF4A08, rz = d * 0.28f)
        }
        gf.box(0f, 7.51f, 0f, 18.5f, 2.4f, 1.14f, 0x151423)
        gl.box(0f, 6.31f, 0f, 18.52f, 0.12f, 1.22f, 0xFF550B)
        gantryFrame = gf.build()
        gantryLit = gl.build()
        gantryBanner = StaticMesh(buildPlaneQuad(17.6f, 2.2f).toBuffer(), 6)
        gantryStripe = StaticMesh(buildPlaneQuad(16.1f, 1.02f).toBuffer(), 6)

        // Ocean disc for Pacific Coast
        oceanMesh = StaticMesh(buildDisc(48, yPlane = true).toBuffer(), 48 * 3)
        oilDisc = StaticMesh(buildDisc(16, yPlane = true).toBuffer(), 16 * 3)
        pickupSpriteQuad = StaticMesh(buildPlaneQuad(1f, 1f).toBuffer(), 6)

        // Orbital Spire falling 3D rain streaks
        val rRng = SeededRng(577)
        val rBuf = floatBuf(rainCount * 6 * 5)
        for (i in 0 until rainCount) {
            val x = rRng.range(-24f, 24f)
            val y = rRng.range(0f, 26f)
            val z = rRng.range(-24f, 24f)
            val w = 0.02f
            val h = 1.05f
            rBuf.put(x - w).put(y).put(z).put(0f).put(0f)
            rBuf.put(x + w).put(y).put(z).put(1f).put(0f)
            rBuf.put(x + w).put(y + h).put(z).put(1f).put(1f)
            rBuf.put(x - w).put(y).put(z).put(0f).put(0f)
            rBuf.put(x + w).put(y + h).put(z).put(1f).put(1f)
            rBuf.put(x - w).put(y + h).put(z).put(0f).put(1f)
        }
        rBuf.flip()
        rainVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, rBuf.capacity() * 4, rBuf, GL_STATIC_DRAW)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
        }[0]
    }

    private fun buildCliffChunk(start: Float, end: Float): StaticMesh {
        val levels = arrayOf(
            floatArrayOf(-1f, 8.6f), floatArrayOf(1f, 10f), floatArrayOf(5f, 13f),
            floatArrayOf(11f, 15f), floatArrayOf(17f, 21f), floatArrayOf(24f, 26f),
            floatArrayOf(39f, 45f), floatArrayOf(0f, 58f),
        )
        val colors = intArrayOf(0x577DCE, 0x7393DE, 0x7598E8, 0x6789E6, 0x5B78DE, 0x5A78D1)
        fun section(s: Float): Array<FloatArray> {
            val r = SeededRng(92 + (road.wrap(s) * 3047f).roundToInt())
            val t = road.wrap(s) * TAU / road.length
            val high = 0.62f + cos(t * 9f + 1.5f) * 0.37f + sin(t * 27f) * 0.18f
            val sc = if (road.sample(s, 6) > 0.011f) 0.72f else 1f
            return Array(levels.size) { i ->
                val y = levels[i][0]; val x = levels[i][1]
                val isEdge = i == 0
                road.point(
                    s + if (isEdge) 0f else (r.next() - 0.5f) * 5f,
                    if (isEdge) x else 9f + (x - 9f + r.next() * 4f) * sc,
                    if (isEdge) -2f else y * high + min(i * 1.7f, 6f) * r.next(),
                )
            }
        }
        val vd = VertexData(((end - start) / 7f + 2).toInt() * 7 * 6)
        val r = SeededRng(433 + start.toInt())
        var a = section(start)
        var s = start
        while (s < end) {
            val next = min(s + 7f, end)
            val b = section(next)
            for (j in 0 until levels.size - 1) {
                val tint = colors[(r.next() * colors.size).toInt().coerceIn(0, colors.lastIndex)]
                val ua = s / 10f; val ub = next / 10f
                val va0 = a[j][1] * 0.061f + levels[j][1] * 0.074f
                val va1 = a[j + 1][1] * 0.061f + levels[j + 1][1] * 0.074f
                val vb0 = b[j][1] * 0.061f + levels[j][1] * 0.074f
                val vb1 = b[j + 1][1] * 0.061f + levels[j + 1][1] * 0.074f
                vd.quadFlat(
                    a[j][0], a[j][1], a[j][2], ua, va0,
                    a[j + 1][0], a[j + 1][1], a[j + 1][2], ua, va1,
                    b[j + 1][0], b[j + 1][1], b[j + 1][2], ub, vb1,
                    b[j][0], b[j][1], b[j][2], ub, vb0, tint,
                )
            }
            a = b
            s = next
        }
        return StaticMesh(vd.toBuffer(), vd.vertexCount)
    }

    private fun buildPalmTree(seed: Int): StaticMesh {
        val r = SeededRng(seed)
        val pb = PartsBuilder(1200)
        val bend = (r.next() - 0.5f) * 3f
        fun spine(t: Float) = floatArrayOf(t * t * bend, 10f * t, t * 0.54f)
        for (j in 0 until 12) {
            val p0 = spine(j / 12f); val p1 = spine((j + 1) / 12f)
            val rad = 0.23f - j * 0.008f
            pb.rod(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], rad, if (j % 2 == 0) 0x311C29 else 0x372134, rad * 0.92f, 6)
        }
        val top = spine(1f)
        for (i in 0 until 13) {
            val a = i * 2.4f
            val width = 0.42f + r.next() * 0.2f
            val length = 2.6f + r.next() * 1.6f
            val rise = 1.2f + (i / 12f) * 3.1f
            val leaf = if (i < 4) 0x251D2B else if (i < 9) 0x182633 else 0x27332F
            fun pt(t: Float, side: Float = 0f): FloatArray {
                val u = length * t
                return floatArrayOf(
                    top[0] + cos(a) * u + side * sin(a),
                    top[1] + rise * t - 3.24f * t * t,
                    top[2] + sin(a) * u - side * cos(a),
                )
            }
            for (j in 0 until 5) {
                val t0 = j / 5f; val t1 = (j + 1) / 5f
                val w0 = width * sin(t0 * PI.toFloat() * 0.92f)
                val w1 = width * sin(t1 * PI.toFloat() * 0.92f)
                val c0 = pt(t0); val c1 = pt(t1)
                for (side in floatArrayOf(-1f, 1f)) {
                    val o0 = pt(t0, side * w0); val o1 = pt(t1, side * w1)
                    pb.v.quadFlat(c0[0], c0[1], c0[2], 0f, 0f, c1[0], c1[1], c1[2], 1f, 0f, o1[0], o1[1], o1[2], 1f, 1f, o0[0], o0[1], o0[2], 0f, 1f, leaf)
                }
            }
        }
        return pb.build()
    }

    private fun worldLandmarks(rng: SeededRng) {
        fun matrix(s: Float, x: Float, y: Float = 0f) = FloatArray(16).also {
            road.fillMatrix(it, s, x, y, pitchScale = 0f)
        }
        fun batch(mesh: PartsBuilder, entries: ArrayList<Pair<Float, FloatArray>>, kind: Int = 0) {
            sceneryBatches.add(SceneryBatch(mesh.build(), kind, entries, InstanceList(entries.size)))
        }
        val sides = floatArrayOf(-1f, 1f)
        val piers = PartsBuilder().box(0f, -75f, 0f, 5f, 148f, 3.6f, 0x534E61)
            .box(0f, -2.3f, 0f, 15f, 2f, 4.5f, 0x373647)
        batch(piers, (22 until road.length.toInt() step 46).mapTo(ArrayList()) { it.toFloat() to matrix(it.toFloat(), 0f) })
        val anchors = ArrayList<Pair<Float, FloatArray>>()
        val scenery = ArrayList<Pair<Float, FloatArray>>()
        when (trackId) {
            3 -> {
                val gate = PartsBuilder().box(0f, 10.6f, 0f, 18f, .8f, 1.5f, 0xEF391A)
                    .box(0f, 11.2f, 0f, 18f, .4f, 1.9f, 0x1F1A25)
                    .box(0f, 8f, 0f, 22f, .6f, .8f, 0xF33819)
                    .box(0f, 9.4f, 0f, 1.5f, 2.2f, .8f, 0xFFAA36)
                for (d in sides) {
                    gate.rod(9.6f*d, -4f, 0f, 9f*d, 11f, 0f, .7f, 0xEF3418, .5f)
                    gate.box(d*11f, 11f, 0f, 5f, .8f, 1.5f, 0xEF391A, rz = d*.15f)
                    gate.box(d*11f, 11.6f, 0f, 5f, .4f, 1.9f, 0x211925, rz = d*.15f)
                }
                for (start in listOf(60, 565, 1020, 2130, 3160)) for (j in 0..2) {
                    val s = start + 23f*j
                    anchors.add(s to matrix(s, 0f))
                }
                batch(gate, anchors)
                // Sculpted volumetric sakura cherry trees: soft multi-lobed blossom domes (zero flat X-cards!)
                val cherry = PartsBuilder(2048)
                    .oval(0f, -9.2f, 0f, 5.5f, 7.6f, 8.2f, 0x433B4B)
                    .rod(0f, -2.2f, 0f, 0.1f, 4.5f, 0f, 0.50f, 0x4A2B38, 0.24f, 6)
                val blossoms = PartsBuilder(3072)
                for (j in 0..6) {
                    val a = j * 2.39996f
                    val dist = 1.85f + (j % 3) * 0.65f
                    val bx = dist * sin(a)
                    val bz = dist * cos(a)
                    val by = 5.4f + (j % 3) * 0.65f
                    cherry.rod(0f, 3.0f, 0f, bx, by, bz, 0.17f, 0x422533, 0.09f, 5)
                    // Soft underside shadow puff + main sakura pink dome + warm blush highlight crown (no pure white!)
                    val rx = 1.65f + (j % 2) * 0.42f
                    val ry = 0.92f + (j % 3) * 0.18f
                    val rz = 1.62f + ((j + 1) % 2) * 0.45f
                    blossoms.dodeca(bx, by - 0.12f, bz, rx * 0.95f, ry * 0.78f, rz * 0.95f, 0xC67B96)
                    blossoms.oval(bx * 0.96f, by + 0.34f, bz * 0.96f, rx * 0.92f, ry * 0.95f, rz * 0.88f, if (j % 2 == 0) 0xE7A1B8 else 0xF0B2C5)
                    blossoms.dodeca(bx * 0.84f + 0.25f, by + 0.74f, bz * 0.84f - 0.2f, rx * 0.56f, ry * 0.62f, rz * 0.56f, 0xF7CDD9)
                }
                // Central crown cap so canopy silhouette reads full and lush above the guardrail
                blossoms.oval(0f, 7.1f, 0f, 2.35f, 1.32f, 2.25f, 0xF3BFD0)
                blossoms.dodeca(0.3f, 7.65f, -0.2f, 1.45f, 0.9f, 1.4f, 0xFAD8E2)
                for (m in 12 until road.length.toInt() step 14) {
                    val side = if (rng.next() > .5f) 1f else -1f
                    if (sin(m*.009f) * side < -.63f) continue
                    val mat = matrix(m.toFloat(), 15.6f * side)
                    val scale = .80f + rng.next() * .48f
                    Matrix.rotateM(mat, 0, rng.next() * 360f, 0f, 1f, 0f)
                    Matrix.scaleM(mat, 0, scale, scale, scale)
                    scenery.add(m.toFloat() to mat)
                }
                batch(cherry, scenery)
                sceneryBatches.add(SceneryBatch(blossoms.build(), 0, scenery, InstanceList(scenery.size), rough = 0.94f, metal = 0.0f))
            }
            4 -> {
                val post = PartsBuilder().rod(0f, -2f, 0f, 0f, 5.6f, 0f, .12f, 0x29192C)
                    .box(0f, 5.3f, 0f, 2f, .15f, .15f, 0x432338)
                for (d in sides) {
                    post.rod(.68f*d, 3.4f, 0f, .68f*d, 5.3f, 0f, .06f, 0xFFAA32)
                    post.oval(.68f*d, 4.5f, 0f, .39f, .54f, .39f, 0xFF3A14)
                }
                for (m in 19 until road.length.toInt() step 29) for (d in sides)
                    anchors.add(m.toFloat() to matrix(m.toFloat(), d*9.5f))
                batch(post, anchors, 1)
                val peak = PartsBuilder().rod(0f, -6f, 0f, 2f, 16f, 0f, 33f, 0x2E6548, 16f)
                    .rod(2f, 16f, 0f, 4f, 52f, 0f, 16f, 0x99AB87, 10.5f)
                    .dodeca(4f, 51f, 0f, 11f, 11f, 11f, 0x367550)
                for (k in 0..10) {
                    val x = 13f * sin(k * 2.4f)
                    val z = 13f * cos(k * 2.4f)
                    peak.rod(x, 5f, z, x*.7f+4f, 36f+rng.next()*18f, z*.7f, 5f, if (k%3 == 0) 0x406F4E else 0x75866E, 1.5f, 6)
                }
                for (m in 158 until road.length.toInt() step 53) {
                    val s = m.toFloat()
                    val x = (70f + rng.next()*48f) * if (rng.next() < .5f) 1f else -1f
                    if (x*road.sample(s, 6) > .33f) continue
                    val mat = matrix(s, x, -road.sample(s, 1))
                    if ((0 until road.count step 6).any { hypot(road.table[it*7]-mat[12], road.table[it*7+2]-mat[14]) < 50f }) continue
                    Matrix.scaleM(mat, 0, 1.12f, .65f+rng.next()*.65f, 1f)
                    scenery.add(s to mat)
                }
                batch(peak, scenery, 6)
            }
            else -> {
                val bund = trackId == 5
                val pylons = PartsBuilder()
                val lights = PartsBuilder()
                if (bund) {
                    val cables = PartsBuilder()
                    for (d in sides) {
                        pylons.rod(d*14f, -34f, 0f, d*6f, 34f, 0f, 1.5f, 0x535573, .92f, 6)
                        lights.rod(d*14f, -34f, 1.5f, d*6f, 34f, 1f, .18f, 0xFF3077)
                    }
                    pylons.box(0f, 33f, 0f, 14f, 2.3f, 2.8f, 0x353755)
                    for (s in listOf(108f, 262f, 3070f, 3240f, 3410f)) {
                        anchors.add(s to matrix(s, 0f))
                        for (d in sides) for (i in 0..7) for (z in sides) {
                            val h = 14f + i*2.6f
                            val a = road.point(s, d*(10f-h*.118f), h)
                            val b = road.point(s + z*(12f+i*7f), d*11f, 1f)
                            cables.rod(a[0], a[1], a[2], b[0], b[1], b[2],
                                .085f, if (i%2 == 0) 0x32C6FF else 0xFF3887, segs = 5)
                        }
                    }
                    batch(cables, arrayListOf(-1f to FloatArray(16).apply { Matrix.setIdentityM(this, 0) }), 1)
                } else {
                    for (d in sides) {
                        pylons.box(d*11f, 0f, 0f, 3.8f, 58f, 6f, 0x987453)
                        lights.box(d*9f, 8f, 2.7f, .16f, 14f, .21f, 0xFFAC32)
                        for (i in 0..9) {
                            val a = (i+.5f)*.104f
                            pylons.box(d*(12f*cos(a)-2f), 13f+12f*sin(a), 0f, 2f, 1.3f, 6.4f, 0xE6A467, rz=d*a)
                        }
                    }
                    pylons.box(0f, 24f, 0f, 25f, 4f, 6f, 0x956948)
                    pylons.box(0f, 26.5f, 0f, 27f, .84f, 6.6f, 0xE4AB72)
                    for (s in listOf(80f,440f)) anchors.add(s to matrix(s, 0f))
                    val cables = PartsBuilder()
                    for (d in sides) for (m in -80 until 600 step 8) {
                        fun joint(s: Int): FloatArray {
                            val h = when {
                                s < 80 -> 27f+(s-80)*.14f
                                s > 440 -> 27f-(s-440)*.14f
                                else -> 4f+23f*((s-260)/180f).pow(2)
                            }
                            return road.point(s.toFloat(), 9.8f*d, h)
                        }
                        val a = joint(m)
                        val b = joint(m + 8)
                        cables.rod(a[0], a[1], a[2], b[0], b[1], b[2], .26f, 0x462B2B, segs=6)
                        cables.rod(a[0], a[1], a[2], a[0], road.sample(m.toFloat(),1), a[2], .08f, 0x382436, segs=5)
                    }
                    batch(cables, arrayListOf(-1f to FloatArray(16).apply { Matrix.setIdentityM(this, 0) }))
                }
                batch(pylons, anchors)
                batch(lights, anchors, 1)
                for (m in 0 until road.length.toInt() step 20) for (d in sides) {
                    if (!bund && (m < 620 || m > road.length - 115f)) continue
                    if (bund && d < 0f && m !in 1100..2900) continue
                    val h = 30f + rng.next().pow(2)*100f
                    val mat = matrix(m.toFloat(), d*(25f+rng.next()*26f), h*.5f-22f)
                    val width = 12f+rng.next()*7f
                    Matrix.scaleM(mat, 0, width, h, width)
                    scenery.add(m.toFloat() to mat)
                }
                sceneryBatches.add(SceneryBatch(StaticMesh(UNIT_BOX.toBuffer(), UNIT_BOX.vertexCount), 2, scenery, InstanceList(100)))
            }
        }
    }

    private fun buildSceneryBatches(rng: SeededRng, edge: Float) {
        val m = FloatArray(16)
        // 1. Curved streetlamps + glowing amber bulbs
        val pole = PartsBuilder(256)
            .rod(0f, 0f, 0f, 0f, 8.3f, 0f, 0.146f, 0x23263C, 0.085f, 6)
            .rod(0f, 0f, 0f, 0f, 0.85f, 0f, 0.25f, 0x343344, 0.19f, 6)
            .rod(0f, 8.27f, 0f, -0.59f, 8.92f, 0f, 0.087f, 0x292A3C, 0.087f, 6)
            .rod(-0.58f, 8.92f, 0f, -2.86f, 9.35f, 0f, 0.091f, 0x25263B, 0.06f, 6)
            .box(-3f, 9.33f, 0f, 1.14f, 0.18f, 0.39f, 0x252134, rz = -0.08f)
            .build()
        val bulb = PartsBuilder(36).box(-3f, 9.22f, 0f, 0.99f, 0.09f, 0.33f, 0xFFAE52, rz = -0.08f).build()
        val lampEntries = ArrayList<Pair<Float, FloatArray>>()
        for (i in 0 until segments) for (j in 0 until 3) {
            val s = i * segLen + 16f + j * segLen / 3f
            val mat = FloatArray(16)
            road.fillMatrix(mat, s, edge * 8.94f / 8.5f, 0f, pitchScale = 0f)
            lampEntries.add(s to mat)
        }
        sceneryBatches.add(SceneryBatch(pole, 0, lampEntries, InstanceList(48), rough = 0.65f, metal = 0.35f))
        sceneryBatches.add(SceneryBatch(bulb, 1, lampEntries, InstanceList(48)))

        // 2. Sponsor boards (VOLT R7 / NOVA / ORBITAL)
        val bFrame = PartsBuilder(72)
            .box(0f, 0f, -0.18f, 12.25f, 4.24f, 0.35f, 0x252639)
            .box(0f, -5.7f, -0.2f, 0.7f, 8f, 0.4f, 0x313349)
            .build()
        val bFace = StaticMesh(buildPlaneQuad(12f, 4f).toBuffer(), 6)
        val boardEntries = ArrayList<Pair<Float, FloatArray>>()
        var s = 138f
        while (s < road.length) {
            val mat = FloatArray(16)
            road.fillMatrix(mat, s, -14.5f, 4.7f, pitchScale = 0f)
            Matrix.rotateM(mat, 0, 40f, 0f, 1f, 0f)
            boardEntries.add(s to mat)
            s += 184f
        }
        sceneryBatches.add(SceneryBatch(bFrame, 0, boardEntries, InstanceList(24)))
        sceneryBatches.add(SceneryBatch(bFace, 4, boardEntries, InstanceList(24)))

        // 3. Track-specific landmark props
        when (trackId) {
            0 -> {
                // Palm trees (3 procedural variants instanced)
                val palmMeshes = Array(3) { buildPalmTree(91 + it * 655) }
                val palmLists = Array(3) { ArrayList<Pair<Float, FloatArray>>() }
                for (i in 0 until segments) {
                    val start = i * segLen
                    for (j in 0 until 8) {
                        val ps = start + segLen * (j + rng.next() * 0.73f) / 8f
                        val side = if (j % 3 == 0) 1f else -1f
                        if (side < 0f && rng.next() < 0.28f && i != 0) continue
                        val mat = FloatArray(16)
                        road.fillMatrix(mat, ps, side * (9.2f + rng.next() * 2.9f) * edge / 8.5f, -0.7f, pitchScale = 0f)
                        Matrix.rotateM(mat, 0, rng.next() * 360f, 0f, 1f, 0f)
                        val sc = 0.62f + rng.next() * 0.78f
                        Matrix.scaleM(mat, 0, sc, sc, sc)
                        palmLists[j % 3].add(ps to mat)
                    }
                }
                for (k in 0..2) sceneryBatches.add(SceneryBatch(palmMeshes[k], 0, palmLists[k], InstanceList(48), rough = 0.85f))

                // Distant coastal bay islands with silhouettes (always visible)
                val islands = arrayOf(-82f to -312f, 320f to -573f, 767f to -203f, 547f to 437f, -182f to 199f)
                val islandEntries = ArrayList<Pair<Float, FloatArray>>()
                val towerEntries = ArrayList<Pair<Float, FloatArray>>()
                for ((ix, iz) in islands) {
                    val lm = FloatArray(16)
                    Matrix.setIdentityM(lm, 0); Matrix.translateM(lm, 0, ix, -2f, iz); Matrix.scaleM(lm, 0, 106f, 6f, 66f)
                    islandEntries.add(-1f to lm)
                    for (b in 0 until 24) {
                        val u = ((b % 8) - 3.5f) * 18f
                        val v = (b / 8 - 1) * 16f
                        val h = 10f + (rng.next().pow(2) * 58f + 10f) * (1f - abs(u) / 88f)
                        val bm = FloatArray(16)
                        Matrix.setIdentityM(bm, 0)
                        Matrix.translateM(bm, 0, ix + u + rng.next() * 2f, h * 0.5f, iz + v + rng.next() * 3f)
                        Matrix.scaleM(bm, 0, 9f + rng.next() * 4f, h, 10f + rng.next() * 3f)
                        towerEntries.add(-1f to bm)
                    }
                }
                sceneryBatches.add(SceneryBatch(StaticMesh(UNIT_SPHERE_LO.toBuffer(), UNIT_SPHERE_LO.vertexCount), 0, islandEntries, InstanceList(8)))
                sceneryBatches.add(SceneryBatch(StaticMesh(UNIT_BOX.toBuffer(), UNIT_BOX.vertexCount), 0, towerEntries, InstanceList(128)))
            }
            1 -> {
                // Neo-Kowloon skyscrapers with position-seeded facade atlas shader + highway tunnels
                val towerEntries = ArrayList<Pair<Float, FloatArray>>()
                val tunnelEntries = ArrayList<Pair<Float, FloatArray>>()
                val barEntries = ArrayList<Pair<Float, FloatArray>>()
                var ts = 10f
                while (ts < road.length) {
                    if (ts % 800f > 565f) {
                        val tm = FloatArray(16); road.fillMatrix(tm, ts, 0f, 0f)
                        tunnelEntries.add(ts to tm)
                        val bm = FloatArray(16); road.fillMatrix(bm, ts, 0f, 7.3f)
                        barEntries.add(ts to bm)
                    }
                    for (d in intArrayOf(-1, 1)) {
                        val h = 34f + rng.next() * 68f
                        val bm = FloatArray(16)
                        road.fillMatrix(bm, ts, d * (23f + rng.next() * 14f), h * 0.25f - 13f, pitchScale = 0f)
                        val w = 11f + rng.next() * 5f
                        Matrix.scaleM(bm, 0, w, h, w)
                        towerEntries.add(ts to bm)
                    }
                    ts += 16f
                }
                val arch = PartsBuilder(108)
                    .box(0f, 8f, 0f, 22f, 1f, 8f, 0x18182B)
                    .box(-10f, 4f, 0f, 1f, 8f, 8f, 0x131827)
                    .box(10f, 4f, 0f, 1f, 8f, 8f, 0x131827)
                    .build()
                val bar = PartsBuilder(36).box(0f, 0f, 0f, 18f, 0.14f, 0.28f, 0x12EEFF).build()
                sceneryBatches.add(SceneryBatch(StaticMesh(UNIT_BOX.toBuffer(), UNIT_BOX.vertexCount), 2, towerEntries, InstanceList(192)))
                sceneryBatches.add(SceneryBatch(arch, 0, tunnelEntries, InstanceList(64)))
                sceneryBatches.add(SceneryBatch(bar, 1, barEntries, InstanceList(64)))
            }
            in 3..6 -> worldLandmarks(rng)
            else -> {
                // Orbital Spire: tapered octagonal spires with LED collars + giant flight rings
                val spireBody = PartsBuilder(256).rod(0f, -0.5f, 0f, 0f, 0.5f, 0f, 0.58f, 0xFFFFFF, 0.3f, 8).build()
                val crown = PartsBuilder(512)
                    .rod(0f, 0.5f, 0f, 0f, 0.548f, 0f, 0.318f, 0x2E385D, 0.119f, 8)
                    .rod(0f, 0.538f, 0f, 0f, 0.67f, 0f, 0.037f, 0x404770, 0.011f, 6)
                    .rod(0f, 0.66f, 0f, 0f, 0.668f, 0f, 0.042f, 0xFF431A, 0.042f, 6)
                for (y in floatArrayOf(0.27f, 0.42f, 0.497f)) {
                    val r = 0.35f + (0.5f - y) * 0.32f
                    crown.rod(0f, y - 0.014f, 0f, 0f, y, 0f, r, 0x272B46, r, 8)
                    crown.rod(0f, y, 0f, 0f, y + 0.004f, 0f, r, 0x35BFFF, r, 8)
                }
                val spireEntries = ArrayList<Pair<Float, FloatArray>>()
                var ss = 10f
                while (ss < road.length) {
                    for (d in intArrayOf(-1, 1)) {
                        if (d < 0 && (ss < 275f || ss > road.length - 135f)) continue
                        val h = 96f + rng.next() * 110f
                        val sm = FloatArray(16)
                        road.fillMatrix(sm, ss, d * (58f + rng.next() * 44f), h * 0.25f - 68f, pitchScale = 0f)
                        val w = 11f + rng.next() * 5f
                        Matrix.scaleM(sm, 0, w, h, w)
                        spireEntries.add(ss to sm)
                    }
                    ss += 48f
                }
                sceneryBatches.add(SceneryBatch(spireBody, 3, spireEntries, InstanceList(96)))
                sceneryBatches.add(SceneryBatch(crown.build(), 1, spireEntries, InstanceList(96)))

                // Giant glowing flight rings spanning the track
                val ringShell = PartsBuilder(1200).torus(13.7f, 0.57f, 7, 48, 0x262D54, 0f, 0f, 0f)
                val ringLeds = PartsBuilder(1200).torus(13f, 0.12f, 5, 48, 0x67EAFF, 0f, 0f, 0f)
                for (j in 0 until 24) {
                    val a = j * TAU / 24f
                    val block = j % 3 == 0
                    val r = if (block) 14.6f else 13.7f
                    if (block) ringShell.box(13.9f * sin(a), 13.9f * cos(a), 0f, 1.24f, 2f, 1.6f, 0x48517A, rz = -a)
                    ringLeds.box(r * sin(a), r * cos(a), 0.82f, if (block) 1f else 1.4f, if (block) 0.3f else 0.1f, 0.06f, if (block) 0xFF5C26 else 0x4CA6FF, rz = -a)
                }
                val ringEntries = ArrayList<Pair<Float, FloatArray>>()
                var rs = 68f
                while (rs < road.length) {
                    val rm = FloatArray(16)
                    road.fillMatrix(rm, rs, 0f, 3f)
                    ringEntries.add(rs to rm)
                    rs += 92f
                }
                sceneryBatches.add(SceneryBatch(ringShell.build(), 0, ringEntries, InstanceList(32), rough = 0.36f, metal = 0.56f))
                sceneryBatches.add(SceneryBatch(ringLeds.build(), 1, ringEntries, InstanceList(32)))
            }
        }
        m.size // keep clean
    }

    private val sunDir = floatArrayOf(-0.48f, 0.126f, -1f).also {
        val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2])
        it[0] /= l; it[1] /= l; it[2] /= l
    }
    private val idMat = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val tmpMat = FloatArray(16)

    private fun updateRoadLights(playerDist: Float, state: FloatArray, solo: Boolean, activeMask: Int, online: Boolean) {
        lightPixels.fill(0)
        val ridersCount = if (solo) 1 else 8
        val edge = road.width + 0.9f
        for (i in 0 until ridersCount) {
            if (!solo && ((activeMask ushr i) and 1) == 0) continue
            val base = 8 + i * 32
            if (!online && state[base + 30] > 0f) continue
            val x = 16f + 16f * state[base + 10] / edge
            val y = (road.delta(playerDist, state[base + 9]) + 9f) * 128f * 5f / (segLen * 3f)
            if (y < 0f || y >= 144f) continue
            val boost = state[base + 16] > 0f
            for (j in 0 until 10) for (k in -3..3) {
                val col = x.toInt() + k
                val row = y.toInt() - j
                if (col !in 0..31 || row !in 0..127) continue
                val idx = 4 * (row * 32 + col)
                val r = (155f * exp(-k * k * 0.42f - j * 0.28f)).toInt().coerceIn(0, 255)
                val prevR = lightPixels[idx].toInt() and 255
                if (r > prevR) lightPixels[idx] = r.toByte()
                if (j < 7) {
                    val g = (165f * exp(-k * k * 0.65f - (j - 1.5f) * (j - 1.5f) * 0.36f)).toInt().coerceIn(0, 255)
                    val prevG = lightPixels[idx + 1].toInt() and 255
                    if (g > prevG) lightPixels[idx + 1] = g.toByte()
                }
                val b = if (boost) r else 10
                val prevB = lightPixels[idx + 2].toInt() and 255
                if (b > prevB) lightPixels[idx + 2] = b.toByte()
                lightPixels[idx + 3] = (-1).toByte()
            }
        }
        lightBuf.clear(); lightBuf.put(lightPixels); lightBuf.flip()
        glBindTexture(GL_TEXTURE_2D, roadLightsTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 32, 128, GL_RGBA, GL_UNSIGNED_BYTE, lightBuf)
    }

    private fun setupTrackLights(shaders: ShaderLib, eyeX: Float, eyeY: Float, eyeZ: Float, vp: FloatArray) {
        val lit = shaders.lit
        lit.use()
        glUniformMatrix4fv(lit.u("uVP"), 1, false, vp, 0)
        glUniform3f(lit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform3f(lit.u("uKeyDir"), sunDir[0], sunDir[1], sunDir[2])
        when (trackId) {
            0, 3, 6 -> {
                glUniform3f(lit.u("uKeyCol"), 1.65f, 1.05f, 0.65f)
                glUniform3f(lit.u("uRimCol"), 0.58f, 0.74f, 1.15f)
                glUniform3f(lit.u("uHemiSky"), 0.68f, 0.48f, 0.58f)
                glUniform3f(lit.u("uHemiGround"), 0.22f, 0.15f, 0.25f)
                glUniform4f(lit.u("uFog"), 0.64f, 0.33f, 0.36f, 0.0046f)
            }
            1, 5 -> {
                glUniform3f(lit.u("uKeyCol"), 1.55f, 0.48f, 0.85f)
                glUniform3f(lit.u("uRimCol"), 0.48f, 1.25f, 1.55f)
                glUniform3f(lit.u("uHemiSky"), 0.65f, 0.72f, 1.0f)
                glUniform3f(lit.u("uHemiGround"), 0.26f, 0.22f, 0.38f)
                glUniform4f(lit.u("uFog"), 0.16f, 0.22f, 0.39f, 0.0068f)
            }
            else -> {
                glUniform3f(lit.u("uKeyCol"), 1.05f, 1.38f, 1.55f)
                glUniform3f(lit.u("uRimCol"), 1.08f, 0.68f, 1.45f)
                glUniform3f(lit.u("uHemiSky"), 0.68f, 0.78f, 1.05f)
                glUniform3f(lit.u("uHemiGround"), 0.25f, 0.22f, 0.42f)
                glUniform4f(lit.u("uFog"), 0.20f, 0.25f, 0.52f, 0.0048f)
            }
        }
        glUniform3f(lit.u("uRimDir"), 0.53f, 0.6f, 0.35f)
        glUniform1f(lit.u("uTone"), 1f)
    }

    fun drawWorld(
        shaders: ShaderLib,
        vp: FloatArray,
        viewMat: FloatArray,
        eyeX: Float, eyeY: Float, eyeZ: Float,
        playerDist: Float,
        state: FloatArray,
        solo: Boolean,
        guideOn: Boolean,
        podium: Boolean,
        tier: Int,
        time: Float,
        instanced: Boolean,
        activeMask: Int = 0xFF,
        viewSpeed: Float = state[16],
        online: Boolean = false,
    ) {
        val fogR = if (trackId == 0) 0.64f else if (trackId == 1) 0.16f else 0.20f
        val fogG = if (trackId == 0) 0.33f else if (trackId == 1) 0.22f else 0.25f
        val fogB = if (trackId == 0) 0.36f else if (trackId == 1) 0.39f else 0.52f
        val fogD = if (trackId == 0) 0.0046f else if (trackId == 1) 0.0068f else 0.0048f

        // 1. Refresh active scenery chunks when moving >12m
        if (abs(playerDist - lastChunkDist) > 12f) {
            lastChunkDist = playerDist
            for (batch in sceneryBatches) {
                batch.list.clear()
                for ((s, mat) in batch.entries) {
                    if (s < 0f) batch.list.add(mat)
                    else {
                        val d = road.delta(playerDist, s)
                        if (d > -65f && d < 520f) batch.list.add(mat)
                    }
                }
            }
        }

        // 3. Asphalt road with normal map, wear/puddle mask, neon rail reflections & vehicle lights
        if (tier >= 2) updateRoadLights(playerDist, state, solo, activeMask, online)
        val firstSeg = Math.floorMod(floor(road.wrap(playerDist - segLen) / segLen).toInt(), segments)
        val ash = shaders.asphalt
        ash.use()
        glUniformMatrix4fv(ash.u("uVP"), 1, false, vp, 0)
        glUniform3f(ash.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform3f(ash.u("uSun"), sunDir[0], sunDir[1], sunDir[2])
        glUniform4f(ash.u("uFog"), fogR, fogG, fogB, fogD)
        glUniform1f(ash.u("uRoute"), when (trackId) { 3, 4, 6 -> 0f; 5 -> 1f; else -> trackId.toFloat() })
        glUniform1f(ash.u("uTier"), tier.toFloat())
        glUniform1f(ash.u("uOrigin"), (playerDist - 10f) * 5f / segLen)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, roadAlbedoTex); glUniform1i(ash.u("uAlbedo"), 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, roadNormTex); glUniform1i(ash.u("uNormal"), 1)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, roadMaskTex); glUniform1i(ash.u("uMask"), 2)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, roadLightsTex); glUniform1i(ash.u("uRoadLights"), 3)
        drawWrap(roadMesh, roadBoundaries, firstSeg, 8)
        glActiveTexture(GL_TEXTURE0)

        // 4. Kerbs, barriers, embankments & Pacific cliffs
        setupTrackLights(shaders, eyeX, eyeY, eyeZ, vp)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        glUniform1f(shaders.lit.u("uHasNormal"), 0f)
        glUniform1f(shaders.lit.u("uUvScale"), 1f)
        glUniform1f(shaders.lit.u("uAlphaTest"), 0f)
        glUniform4f(shaders.lit.u("uMat"), 0.85f, 0.08f, 0f, 0f)
        drawWrap(vergeMesh, vergeBoundaries, firstSeg, 8)

        if (trackId == 0) {
            glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, cliffNormTex)
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, cliffTex)
            glUniform1f(shaders.lit.u("uHasNormal"), 1f)
            glUniform1f(shaders.lit.u("uNormalScale"), 0.84f)
            glUniform4f(shaders.lit.u("uMat"), 0.86f, 0.04f, 0f, 0f)
            for (k in 0 until 8) {
                cliffMeshes[(firstSeg + k) % segments]?.drawSingle(idMat)
            }
            glUniform1f(shaders.lit.u("uHasNormal"), 0f)
        }

        // 5. Scenery batches (lit props, facades, emissive lamps/LEDs, sponsor boards)
        for (batch in sceneryBatches) {
            if (batch.list.count == 0) continue
            when (batch.kind) {
                0, 5, 6 -> {
                    setupTrackLights(shaders, eyeX, eyeY, eyeZ, vp)
                    glBindTexture(GL_TEXTURE_2D, when (batch.kind) { 5 -> blossomTex; 6 -> cliffTex; else -> whiteTex })
                    glUniform1f(shaders.lit.u("uAlphaTest"), if (batch.kind == 5) .38f else 0f)
                    glUniform1f(shaders.lit.u("uUvScale"), if (batch.kind == 6) 3f else 1f)
                    glUniform1f(shaders.lit.u("uHasNormal"), 0f)
                    glUniform4f(shaders.lit.u("uMat"), batch.rough, batch.metal, 0f, 0f)
                    batch.list.draw(batch.mesh.vbo, batch.mesh.vertexCount, instanced)
                }
                1 -> {
                    shaders.unlit.use()
                    glUniformMatrix4fv(shaders.unlit.u("uVP"), 1, false, vp, 0)
                    glUniform3f(shaders.unlit.u("uEye"), eyeX, eyeY, eyeZ)
                    glUniform3f(shaders.unlit.u("uGain"), 1.9f, 1.55f, 1.45f)
                    glUniform4f(shaders.unlit.u("uFog"), fogR, fogG, fogB, fogD)
                    glUniform1f(shaders.unlit.u("uTone"), 1f)
                    glBindTexture(GL_TEXTURE_2D, whiteTex)
                    batch.list.draw(batch.mesh.vbo, batch.mesh.vertexCount, instanced)
                }
                2, 3 -> {
                    val fsh = shaders.facade
                    fsh.use()
                    glUniformMatrix4fv(fsh.u("uVP"), 1, false, vp, 0)
                    glUniform1f(fsh.u("uSpire"), if (batch.kind == 3) 1f else 0f)
                    glUniform3f(fsh.u("uEye"), eyeX, eyeY, eyeZ)
                    glUniform3f(fsh.u("uTint"), if (batch.kind == 3) 0.52f else 1.15f, if (batch.kind == 3) 0.89f else 1.3f, if (batch.kind == 3) 1.2f else 1.7f)
                    glUniform4f(fsh.u("uFog"), fogR, fogG, fogB, fogD)
                    glBindTexture(GL_TEXTURE_2D, facadeTex)
                    batch.list.draw(batch.mesh.vbo, batch.mesh.vertexCount, instanced)
                }
                4 -> {
                    shaders.unlit.use()
                    glUniformMatrix4fv(shaders.unlit.u("uVP"), 1, false, vp, 0)
                    glUniform3f(shaders.unlit.u("uEye"), eyeX, eyeY, eyeZ)
                    glUniform3f(shaders.unlit.u("uGain"), 1.35f, 1.35f, 1.35f)
                    glUniform4f(shaders.unlit.u("uFog"), fogR, fogG, fogB, fogD)
                    glUniform1f(shaders.unlit.u("uTone"), 1f)
                    glBindTexture(GL_TEXTURE_2D, sponsorTex)
                    batch.list.draw(batch.mesh.vbo, batch.mesh.vertexCount, instanced)
                }
            }
        }

        // 6. Emissive barrier rail strips + turn chevron signs
        val unlit = shaders.unlit
        unlit.use()
        glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
        glUniform3f(unlit.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform4f(unlit.u("uFog"), fogR, fogG, fogB, fogD)
        glUniform1f(unlit.u("uTone"), 1f)
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        glUniform3f(unlit.u("uGain"), 2.1f, 1.55f, 1.45f)
        drawWrap(railLitMesh, litBoundaries, firstSeg, 8)
        drawWrap(railGlowMesh, railBoundaries, firstSeg, 8)

        glBindTexture(GL_TEXTURE_2D, signTex)
        glUniform3f(unlit.u("uGain"), 1.55f, 1.45f, 1.35f)
        drawWrap(signMesh, signBoundaries, firstSeg, 8)

        // 7. Finish line gantry + checkered start stripe
        if (!podium) {
            road.fillMatrix(tmpMat, -4.5f, 0f, 0f, pitchScale = 0f)
            Matrix.scaleM(tmpMat, 0, (road.width + 0.9f) / 8.5f, 1f, 1f)
            setupTrackLights(shaders, eyeX, eyeY, eyeZ, vp)
            glBindTexture(GL_TEXTURE_2D, whiteTex)
            glUniform4f(shaders.lit.u("uMat"), 0.72f, 0.2f, 0f, 0f)
            gantryFrame.drawSingle(tmpMat)
            unlit.use()
            glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
            glUniform3f(unlit.u("uGain"), 2.2f, 1.6f, 1.1f)
            gantryLit.drawSingle(tmpMat)
            glUniform3f(unlit.u("uGain"), 1.15f, 1.15f, 1.15f)
            glBindTexture(GL_TEXTURE_2D, finishBannerTex)
            val bm = FloatArray(16); Matrix.translateM(bm, 0, tmpMat, 0, 0f, 7.52f, 0.59f)
            gantryBanner.drawSingle(bm)
            glBindTexture(GL_TEXTURE_2D, finishStripeTex)
            val sm = FloatArray(16); Matrix.translateM(sm, 0, tmpMat, 0, 0f, 0.02f, 0f)
            Matrix.rotateM(sm, 0, -90f, 1f, 0f, 0f)
            gantryStripe.drawSingle(sm)
        }

        // 9. Early-Z Sky dome + Pacific Ocean rendered AFTER opaque world geometry so Mali-G68 skips occluded sky pixels!
        glDepthMask(false)
        val sk = shaders.sky
        sk.use()
        glUniformMatrix4fv(sk.u("uVP"), 1, false, vp, 0)
        glUniform3f(sk.u("uCenter"), eyeX, eyeY, eyeZ)
        glUniform1f(sk.u("uScale"), 1200f)
        glUniform3f(sk.u("uSun"), sunDir[0], sunDir[1], sunDir[2])
        glUniform3f(sk.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform1f(sk.u("uTime"), time)
        glUniform1f(sk.u("uMode"), if (trackId >= 3) trackId + 2f else trackId.toFloat())
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, skyTex); glUniform1i(sk.u("uTex"), 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, noiseTex); glUniform1i(sk.u("uNoise"), 1)
        skyDome.drawSingle(idMat)
        if (trackId == 0 || trackId >= 3) {
            glUniform3f(sk.u("uCenter"), eyeX, 0f, eyeZ)
            glUniform1f(sk.u("uScale"), 1100f)
            glUniform1f(sk.u("uMode"), if (trackId >= 3) trackId + 6f else 3f)
            oceanMesh.drawSingle(idMat)
        }
        glDepthMask(true)
        glActiveTexture(GL_TEXTURE0)

        // 10. Racing line + boost gate chevron pads + translucent energy portals
        if (!podium) {
            glEnable(GL_BLEND)
            glDepthMask(false)
            if (guideOn) {
                val rl = shaders.racingLine
                rl.use()
                glUniformMatrix4fv(rl.u("uVP"), 1, false, vp, 0)
                glUniform1f(rl.u("uOriginM"), playerDist)
                glUniform1f(rl.u("uLengthM"), road.length)
                glUniform1f(rl.u("uVelocity"), viewSpeed)
                glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
                road.visibleLine(playerDist) { first, vertices ->
                    lineMesh.drawSingle(idMat, first = first, count = vertices)
                }
            }
            // Floor chevrons
            unlit.use()
            glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
            glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
            glUniform1f(unlit.u("uTone"), 0f)
            glBindTexture(GL_TEXTURE_2D, whiteTex)
            glUniform3f(unlit.u("uGain"), 0.25f, 1.7f, 1.35f)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            padsMesh.drawSingle(idMat)
            // Energy portals
            glBlendFunc(GL_SRC_ALPHA, GL_ONE)
            glBindTexture(GL_TEXTURE_2D, portalTex)
            glUniform3f(unlit.u("uGain"), 1.0f, 1.45f, 1.35f)
            val gateCount = (gates.size - 1) / 2
            for (g in 0 until gateCount) {
                val gs = gates[1 + g * 2]; val gx = gates[2 + g * 2]
                val d = road.delta(playerDist, gs)
                if (d in -1f..175f) {
                    road.fillMatrix(tmpMat, gs, gx, 1.72f, pitchScale = 0f)
                    portalQuad.drawSingle(tmpMat, 1f, 1f, 1f, 0.92f)
                }
            }
            glDepthMask(true)
            glDisable(GL_BLEND)
        }

        // 9. Diamond pickup insignia sprites & glossy oil slicks
        if (!solo && !podium) {
            val oilStart = 264 + state[5].toInt() * 4
            // Oil slicks
            setupTrackLights(shaders, eyeX, eyeY, eyeZ, vp)
            glBindTexture(GL_TEXTURE_2D, whiteTex)
            glUniform4f(shaders.lit.u("uMat"), 0.08f, 0.65f, 0.85f, 0f)
            for (i in oilStart until state.size step 3) {
                if (state[i + 2] <= 0f || road.delta(playerDist, state[i]) !in -8f..135f) continue
                road.fillMatrix(tmpMat, state[i], state[i + 1], 0.042f)
                Matrix.scaleM(tmpMat, 0, 1.63f, 1f, 2.24f)
                oilDisc.drawSingle(tmpMat, 0.06f, 0.05f, 0.1f, 1f)
            }
            // Billboarded diamond pickups
            val rx = viewMat[0]; val ry = viewMat[4]; val rz = viewMat[8]
            val ux = viewMat[1]; val uy = viewMat[5]; val uz = viewMat[9]
            val fx = viewMat[2]; val fy = viewMat[6]; val fz = viewMat[10]
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            unlit.use()
            glUniformMatrix4fv(unlit.u("uVP"), 1, false, vp, 0)
            glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
            glUniform1f(unlit.u("uTone"), 0f)
            glUniform3f(unlit.u("uGain"), 1.35f, 1.35f, 1.35f)
            for (i in 264 until oilStart step 4) {
                if (state[i + 3] > 0f || road.delta(playerDist, state[i]) !in -2f..170f) continue
                val kind = state[i + 2].toInt().coerceIn(1, 4)
                val p = road.point(state[i], state[i + 1], 1.26f + sin(time * 3f + i) * 0.14f)
                val sc = 1.38f + sin(time * 4f + i) * 0.09f
                tmpMat[0] = rx * sc; tmpMat[1] = ry * sc; tmpMat[2] = rz * sc; tmpMat[3] = 0f
                tmpMat[4] = ux * sc; tmpMat[5] = uy * sc; tmpMat[6] = uz * sc; tmpMat[7] = 0f
                tmpMat[8] = fx; tmpMat[9] = fy; tmpMat[10] = fz; tmpMat[11] = 0f
                tmpMat[12] = p[0]; tmpMat[13] = p[1]; tmpMat[14] = p[2]; tmpMat[15] = 1f
                glBindTexture(GL_TEXTURE_2D, pickupTex[kind - 1])
                pickupSpriteQuad.drawSingle(tmpMat)
            }
            glDepthMask(true)
            glDisable(GL_BLEND)
        }

        // 10. Orbital Spire rain streaks
        if (trackId == 2) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            val rsh = shaders.rain
            rsh.use()
            glUniformMatrix4fv(rsh.u("uVP"), 1, false, vp, 0)
            val ahead = road.point(playerDist + 9f, 0f, 0f)
            glUniform3f(rsh.u("uOffset"), ahead[0], ahead[1] - (time * 22f) % 26f, ahead[2])
            glUniform3f(rsh.u("uEye"), eyeX, eyeY, eyeZ)
            glUniform1f(rsh.u("uHeight"), 26f)
            glUniform4f(rsh.u("uColor"), 0.47f, 0.78f, 1f, 0.42f)
            glBindBuffer(GL_ARRAY_BUFFER, rainVbo)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 20, 0)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 20, 12)
            for (i in listOf(1, 3, 4, 5, 6, 7)) glDisableVertexAttribArray(i)
            glDrawArrays(GL_TRIANGLES, 0, (160 + tier * 160).coerceAtMost(rainCount) * 6)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
            glDepthMask(true)
            glDisable(GL_BLEND)
        }
    }

    fun prepareRiderLights(shaders: ShaderLib, eyeX: Float, eyeY: Float, eyeZ: Float, vp: FloatArray) =
        setupTrackLights(shaders, eyeX, eyeY, eyeZ, vp)

    private fun drawWrap(mesh: StaticMesh, bounds: IntArray, firstSeg: Int, span: Int) {
        val segEnd = firstSeg + span
        if (segEnd <= segments) {
            mesh.drawSingle(idMat, first = bounds[firstSeg], count = bounds[segEnd] - bounds[firstSeg])
        } else {
            mesh.drawSingle(idMat, first = bounds[firstSeg], count = bounds[segments] - bounds[firstSeg])
            mesh.drawSingle(idMat, first = 0, count = bounds[segEnd % segments])
        }
    }

    fun dispose() {
        roadMesh.dispose(); vergeMesh.dispose(); railLitMesh.dispose(); railGlowMesh.dispose()
        signMesh.dispose(); lineMesh.dispose(); gantryFrame.dispose(); gantryLit.dispose()
        gantryBanner.dispose(); gantryStripe.dispose(); oceanMesh.dispose(); portalQuad.dispose()
        padsMesh.dispose(); oilDisc.dispose(); pickupSpriteQuad.dispose()
        cliffMeshes.forEach { it?.dispose() }
        sceneryBatches.forEach { it.mesh.dispose(); it.list.dispose() }
        val texList = mutableListOf(roadAlbedoTex, roadNormTex, roadMaskTex, sponsorTex, finishBannerTex, finishStripeTex, signTex, portalTex, roadLightsTex)
        if (skyTex != whiteTex) texList.add(skyTex)
        if (blossomTex != whiteTex) texList.add(blossomTex)
        if (cliffTex != whiteTex) texList.add(cliffTex)
        if (cliffNormTex != whiteTex) texList.add(cliffNormTex)
        if (facadeTex != whiteTex) texList.add(facadeTex)
        texList.addAll(pickupTex.toList())
        glDeleteTextures(texList.size, texList.toIntArray(), 0)
        glDeleteBuffers(1, intArrayOf(rainVbo), 0)
    }
}

package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.Matrix
import kotlin.math.*

internal const val INK = 0x10121B
private val leftNozzle = floatArrayOf(-0.37f, 0.64f, 1.01f, 1f)
private val rightNozzle = floatArrayOf(0.37f, 0.64f, 1.01f, 1f)
private const val GUNMETAL = 0x393746
private const val ALLOY = 0xB0AABA
private const val STEEL = 0x706D79
private const val GOLD_FORK = 0xE3912F
private const val BLACK_FAIR = 0x151923
private const val GRAPHITE = 0x353945
private const val SUIT_BLACK = 0x12121B
private const val SUIT_GRAY = 0x373741
private const val SUIT_WHITE = 0xECE7DF
private const val SUIT_SILVER = 0xA29CA5

// Lathe profile around X axis (wheel axle) matching Web's motorcycle.ts wheel().
private fun buildTireMesh(rear: Boolean, segs: Int): StaticMesh {
    val w = if (rear) 0.151f else 0.102f
    val path = arrayOf(
        floatArrayOf(-0.87f, 0.221f), floatArrayOf(-1f, 0.28f), floatArrayOf(-0.94f, 0.317f),
        floatArrayOf(-0.68f, 0.348f), floatArrayOf(-0.32f, 0.358f), floatArrayOf(0.32f, 0.358f),
        floatArrayOf(0.68f, 0.348f), floatArrayOf(0.94f, 0.317f), floatArrayOf(1f, 0.28f),
        floatArrayOf(0.87f, 0.221f),
    )
    val n = path.size
    val pos = Array((segs + 1) * n) { FloatArray(3) }
    val nrm = Array((segs + 1) * n) { FloatArray(3) }
    val uvs = Array((segs + 1) * n) { FloatArray(2) }
    for (s in 0..segs) {
        val u = s.toFloat() / segs
        val a = u * TAU
        val ca = cos(a); val sa = sin(a)
        for (i in 0 until n) {
            val x = path[i][0] * w
            val r = path[i][1]
            val idx = s * n + i
            pos[idx][0] = x
            pos[idx][1] = r * ca
            pos[idx][2] = r * sa
            uvs[idx][0] = u
            uvs[idx][1] = i.toFloat() / (n - 1)
        }
    }
    val vd = VertexData(segs * (n - 1) * 6)
    for (s in 0 until segs) for (i in 0 until n - 1) {
        val i00 = s * n + i
        val i10 = (s + 1) * n + i
        val i11 = (s + 1) * n + i + 1
        val i01 = s * n + i + 1
        val tris = arrayOf(intArrayOf(i00, i10, i11), intArrayOf(i00, i11, i01))
        for (t in tris) {
            val a = pos[t[0]]; val b = pos[t[1]]; val c = pos[t[2]]
            val nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
            val ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
            val nz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
            for (k in t) { nrm[k][0] += nx; nrm[k][1] += ny; nrm[k][2] += nz }
        }
    }
    for (k in nrm.indices) {
        val l = sqrt(nrm[k][0] * nrm[k][0] + nrm[k][1] * nrm[k][1] + nrm[k][2] * nrm[k][2])
        if (l > 1e-6f) { nrm[k][0] /= l; nrm[k][1] /= l; nrm[k][2] /= l }
    }
    for (s in 0 until segs) for (i in 0 until n - 1) {
        val i00 = s * n + i
        val i10 = (s + 1) * n + i
        val i11 = (s + 1) * n + i + 1
        val i01 = s * n + i + 1
        for (k in intArrayOf(i00, i10, i11, i00, i11, i01)) {
            vd.vertex(pos[k][0], pos[k][1], pos[k][2], nrm[k][0], nrm[k][1], nrm[k][2], uvs[k][0], uvs[k][1], 0xFFFFFF)
        }
    }
    return StaticMesh(vd.toBuffer(), vd.vertexCount)
}

private fun buildDiscRing(inner: Float, outer: Float, xOffset: Float, segs: Int, out: VertexData) {
    for (i in 0 until segs) {
        val a0 = TAU * i / segs
        val a1 = TAU * (i + 1) / segs
        val c0 = cos(a0); val s0 = sin(a0)
        val c1 = cos(a1); val s1 = sin(a1)
        val rMax = outer
        fun uv(c: Float, s: Float, r: Float) = (0.5f + c * r / (rMax * 2f)) to (0.5f + s * r / (rMax * 2f))
        val u0i = uv(c0, s0, inner); val u0o = uv(c0, s0, outer)
        val u1o = uv(c1, s1, outer); val u1i = uv(c1, s1, inner)
        val nx = if (xOffset >= 0f) 1f else -1f
        out.vertex(xOffset, c0 * inner, s0 * inner, nx, 0f, 0f, u0i.first, u0i.second, ALLOY)
        out.vertex(xOffset, c0 * outer, s0 * outer, nx, 0f, 0f, u0o.first, u0o.second, ALLOY)
        out.vertex(xOffset, c1 * outer, s1 * outer, nx, 0f, 0f, u1o.first, u1o.second, ALLOY)
        out.vertex(xOffset, c0 * inner, s0 * inner, nx, 0f, 0f, u0i.first, u0i.second, ALLOY)
        out.vertex(xOffset, c1 * outer, s1 * outer, nx, 0f, 0f, u1o.first, u1o.second, ALLOY)
        out.vertex(xOffset, c1 * inner, s1 * inner, nx, 0f, 0f, u1i.first, u1i.second, ALLOY)
    }
}

private fun buildWheelParts(rear: Boolean, high: Boolean, paintHex: Int, neonHex: Int): Triple<StaticMesh, StaticMesh?, StaticMesh> {
    val w = if (rear) 0.151f else 0.102f
    val segs = if (high) 48 else 20
    val metal = PartsBuilder(1024)
    val led = PartsBuilder(512)
    val discs = if (high) VertexData(segs * 12) else null
    val halfPi = (PI / 2.0).toFloat()
    for (side in intArrayOf(-1, 1)) {
        val x = side * w * 0.89f
        metal.torus(0.229f, 0.016f, 6, segs, GUNMETAL, x, 0f, 0f, ry = halfPi)
        metal.torus(0.239f, 0.0045f, 5, segs, paintHex, x + side * 0.013f, 0f, 0f, ry = halfPi)
        led.torus(0.225f, 0.004f, 5, if (high) 40 else 20, neonHex, side * (if (rear) 0.151f else 0.107f), 0f, 0f, ry = halfPi)
        val radius = if (rear) 0.137f else 0.187f
        val axle = side * (if (rear) 0.124f else 0.104f)
        if (discs != null) buildDiscRing(radius * 0.68f, radius, axle, segs, discs)
        for (i in 0 until 6) {
            val a = i * TAU / 6f
            fun px(width: Float) = width
            fun py(r: Float, ang: Float = a) = r * sin(ang)
            fun pz(r: Float, ang: Float = a) = r * cos(ang)
            val yk = a + 0.18f
            metal.rod(px(x * 0.35f), py(0.025f), pz(0.025f), px(x * 0.54f), py(0.135f, yk), pz(0.135f, yk), 0.024f, GUNMETAL, 0.015f, 6)
            for (spread in floatArrayOf(-0.15f, 0.15f)) {
                val sa = yk + spread
                metal.rod(px(x * 0.54f), py(0.135f, yk), pz(0.135f, yk), px(x), py(0.23f, sa), pz(0.23f, sa), 0.014f, STEEL, 0.009f, 6)
            }
            if (high) {
                val ba = a + 0.24f
                metal.rod(axle, py(0.032f), pz(0.032f), axle, py(radius * 0.72f, ba), pz(radius * 0.72f, ba), 0.019f, INK, 0.014f, 6)
                metal.rod(axle, py(radius * 0.7f, ba), pz(radius * 0.7f, ba), axle + side * 0.009f, py(radius * 0.7f, ba), pz(radius * 0.7f, ba), 0.01f, GOLD_FORK, 0.01f, 6)
            }
        }
        metal.torus(radius * 0.68f, 0.008f, 5, segs, GUNMETAL, axle, 0f, 0f, ry = halfPi)
    }
    metal.rod(-w - 0.05f, 0f, 0f, w + 0.05f, 0f, 0f, 0.056f, STEEL, 0.056f, 12)
    val rotorMesh = discs?.let { StaticMesh(it.toBuffer(), it.vertexCount) }
    return Triple(metal.build(), rotorMesh, led.build())
}

// Lofted jacket shell mirroring Web's motorcycle.ts jacket().
private fun buildJacketMesh(): StaticMesh {
    val segs = 28
    val rings = arrayOf(
        floatArrayOf(0f, 0.198f, 0.132f),
        floatArrayOf(0.043f, 0.221f, 0.154f),
        floatArrayOf(0.12f, 0.213f, 0.149f),
        floatArrayOf(0.19f, 0.206f, 0.144f),
        floatArrayOf(0.33f, 0.246f, 0.177f),
        floatArrayOf(0.47f, 0.296f, 0.171f),
        floatArrayOf(0.52f, 0.274f, 0.159f),
        floatArrayOf(0.587f, 0.154f, 0.119f),
    )
    val pos = Array(rings.size * (segs + 1)) { FloatArray(3) }
    val nrm = Array(rings.size * (segs + 1)) { FloatArray(3) }
    val uvs = Array(rings.size * (segs + 1)) { FloatArray(2) }
    for (i in rings.indices) for (j in 0..segs) {
        val h = rings[i][0]; val x = rings[i][1]; val z = rings[i][2]
        val a = TAU * (j.toFloat() / segs - 0.5f)
        val idx = i * (segs + 1) + j
        pos[idx][0] = sin(a) * x
        pos[idx][1] = h
        pos[idx][2] = cos(a) * z
        uvs[idx][0] = j.toFloat() / segs
        uvs[idx][1] = 1f - h / 0.587f
    }
    val vd = VertexData((rings.size - 1) * segs * 6)
    for (i in 1 until rings.size) for (j in 1..segs) {
        val b = i * (segs + 1) + j
        val t1 = intArrayOf(b - segs - 2, b - segs - 1, b)
        val t2 = intArrayOf(b, b - 1, b - segs - 2)
        for (t in arrayOf(t1, t2)) {
            val p0 = pos[t[0]]; val p1 = pos[t[1]]; val p2 = pos[t[2]]
            val nx = (p1[1] - p0[1]) * (p2[2] - p0[2]) - (p1[2] - p0[2]) * (p2[1] - p0[1])
            val ny = (p1[2] - p0[2]) * (p2[0] - p0[0]) - (p1[0] - p0[0]) * (p2[2] - p0[2])
            val nz = (p1[0] - p0[0]) * (p2[1] - p0[1]) - (p1[1] - p0[1]) * (p2[0] - p0[0])
            for (k in t) { nrm[k][0] += nx; nrm[k][1] += ny; nrm[k][2] += nz }
        }
    }
    for (k in nrm.indices) {
        val l = sqrt(nrm[k][0] * nrm[k][0] + nrm[k][1] * nrm[k][1] + nrm[k][2] * nrm[k][2])
        if (l > 1e-6f) { nrm[k][0] /= l; nrm[k][1] /= l; nrm[k][2] /= l }
    }
    for (i in 1 until rings.size) for (j in 1..segs) {
        val b = i * (segs + 1) + j
        for (k in intArrayOf(b - segs - 2, b - segs - 1, b, b, b - 1, b - segs - 2)) {
            vd.vertex(pos[k][0], pos[k][1], pos[k][2], nrm[k][0], nrm[k][1], nrm[k][2], uvs[k][0], uvs[k][1], 0xFFFFFF)
        }
    }
    return StaticMesh(vd.toBuffer(), vd.vertexCount)
}

private fun buildHelmetMesh(paintHex: Int, high: Boolean): Pair<StaticMesh, StaticMesh> {
    val shell = PartsBuilder(1024)
    val base = PartsBuilder(512)
    base.rod(0f, -0.21f, 0.032f, 0f, -0.058f, 0f, 0.104f, SUIT_BLACK, 0.118f, 10)
    shell.oval(0f, 0f, 0f, 0.191f, 0.211f, 0.22f, paintHex, rx = 0.08f, hi = high)
    shell.oval(0f, 0.016f, 0.008f, 0.112f, 0.211f, 0.225f, SUIT_BLACK, hi = high)
    base.oval(0f, -0.07f, -0.012f, 0.194f, 0.126f, 0.224f, SUIT_BLACK, hi = high)
    shell.oval(0f, 0.006f, -0.065f, 0.2f, 0.106f, 0.198f, 0x191B31, hi = high)
    shell.box(0f, -0.106f, -0.132f, 0.316f, 0.083f, 0.205f, paintHex, rx = 0.25f)
    for (d in intArrayOf(-1, 1)) {
        shell.oval(d * 0.096f, 0.013f, 0.009f, 0.046f, 0.19f, 0.201f, SUIT_WHITE, ry = d * 0.038f, rz = -d * 0.11f, hi = high)
        base.box(d * 0.09f, 0.038f, 0.166f, 0.158f, 0.032f, 0.067f, SUIT_BLACK, rx = 0.35f, ry = d * 0.38f, rz = d * 0.04f)
        shell.rod(d * 0.198f, -0.013f, -0.019f, d * 0.206f, -0.013f, -0.019f, 0.039f, SUIT_SILVER, 0.039f, 10)
        shell.rod(d * 0.203f, -0.013f, -0.019f, d * 0.21f, -0.013f, -0.019f, 0.029f, SUIT_BLACK, 0.029f, 8)
        base.rod(d * 0.046f, 0.13f, 0.166f, d * 0.112f, 0.159f, 0.084f, 0.012f, SUIT_BLACK, 0.012f, 6)
        base.box(d * 0.081f, -0.054f, 0.196f, 0.107f, 0.028f, 0.037f, paintHex, rx = -0.17f, ry = d * 0.27f, rz = d * 0.18f)
    }
    return base.build() to shell.build()
}

private fun buildLimb(
    bx: Float, by: Float, bz: Float,
    cx: Float, cy: Float, cz: Float,
    d: Float, leg: Boolean, paintHex: Int,
): Pair<StaticMesh, StaticMesh> {
    val upper = PartsBuilder(512)
    val lower = PartsBuilder(512)
    if (leg) {
        upper.rod(0f, 0f, 0f, bx, by, bz, 0.129f, SUIT_BLACK, 0.11f, 10)
        upper.oval(d * 0.048f, -0.064f, -0.16f, 0.104f, 0.118f, 0.216f, SUIT_BLACK, rx = 0.35f)
        upper.rod(d * 0.118f, -0.031f, 0.01f, d * 0.195f, -0.118f, -0.272f, 0.049f, paintHex, 0.032f, 8)
        upper.rod(d * 0.134f, -0.078f, 0.008f, d * 0.201f, -0.15f, -0.274f, 0.024f, SUIT_WHITE, 0.025f, 6)
        upper.oval(bx, by, bz, 0.118f, 0.122f, 0.119f, SUIT_GRAY)
        lower.rod(0f, 0f, 0f, cx, cy, cz, 0.107f, SUIT_BLACK, 0.075f, 10)
        lower.rod(d * 0.05f, -0.041f, 0.034f, d * 0.045f, -0.255f, 0.225f, 0.083f, paintHex, 0.066f, 8)
        lower.oval(cx, cy + 0.084f, cz - 0.05f, 0.1f, 0.132f, 0.096f, SUIT_BLACK, rx = -0.62f)
        lower.box(cx, cy, cz - 0.032f, 0.172f, 0.152f, 0.341f, SUIT_BLACK, rx = 0.22f)
        lower.box(cx, cy - 0.062f, cz - 0.04f, 0.182f, 0.048f, 0.361f, SUIT_GRAY, rx = 0.22f)
        lower.box(cx, cy + 0.021f, cz + 0.122f, 0.139f, 0.046f, 0.025f, SUIT_WHITE, rx = 0.22f)
    } else {
        upper.rod(0f, 0f, 0f, bx, by, bz, 0.113f, paintHex, 0.087f, 10)
        upper.oval(0f, 0f, 0f, 0.137f, 0.118f, 0.147f, paintHex)
        upper.oval(d * 0.031f, 0.052f, 0.004f, 0.121f, 0.075f, 0.13f, SUIT_BLACK)
        upper.rod(d * 0.029f, -0.066f, 0.003f, d * 0.16f, -0.16f, 0.015f, 0.072f, paintHex, 0.074f, 8)
        upper.rod(bx * 0.44f, by * 0.44f, bz * 0.44f, bx * 0.59f, by * 0.59f, bz * 0.59f, 0.111f, SUIT_WHITE, 0.106f, 8)
        upper.rod(bx * 0.63f, by * 0.63f, bz * 0.63f, bx * 0.7f, by * 0.7f, bz * 0.7f, 0.105f, SUIT_BLACK, 0.1f, 8)
        upper.oval(bx, by, bz, 0.099f, 0.1f, 0.104f, SUIT_BLACK)
        lower.rod(0f, 0f, 0f, cx, cy, cz, 0.094f, SUIT_BLACK, 0.064f, 10)
        lower.rod(0f, -0.006f, -0.052f, -d * 0.018f, 0.019f, -0.234f, 0.087f, paintHex, 0.073f, 8)
        lower.rod(0f, 0.034f, -0.26f, cx, cy, cz, 0.084f, SUIT_GRAY, 0.077f, 8)
        lower.oval(cx, cy, cz, 0.091f, 0.078f, 0.108f, SUIT_BLACK)
        lower.box(cx, cy + 0.053f, cz, 0.141f, 0.064f, 0.116f, paintHex)
    }
    return upper.build() to lower.build()
}

private fun buildWeapons(): Pair<StaticMesh, StaticMesh> {
    val bat = PartsBuilder(256)
    bat.rod(0f, 0f, 0f, 0f, 0.42f, 0f, 0.022f, SUIT_BLACK, 0.032f, 8)
    bat.rod(0f, 0.39f, 0f, 0f, 1.05f, 0f, 0.03f, 0xCC9661, 0.067f, 10)
    bat.rod(0f, 1.04f, 0f, 0f, 1.15f, 0f, 0.067f, 0xEAC18E, 0.055f, 10)
    val chain = PartsBuilder(768)
    for (i in 0 until 15) {
        chain.torus(0.041f, 0.012f, 5, 8, SUIT_SILVER, 0f, 0.095f * i, 0f, ry = (i % 2) * 1.39f, sx = 0.7f, sy = 1.42f)
    }
    return chain.build() to bat.build()
}

// Complete VOLT R7 superbike + rider rig with shared textures & optional high-detail livery.
internal class MotoAssets(
    val tireHi: StaticMesh,
    val tireLo: StaticMesh,
    val jacketMesh: StaticMesh,
    val chainMesh: StaticMesh,
    val batMesh: StaticMesh,
    val proxyMesh: StaticMesh,
    val tireTex: Int,
    val rotorTex: Int,
    val carbonTex: Int,
    val leatherNorm: Int,
    val shadowTex: Int,
    val tailFlareTex: Int,
    val quadMesh: StaticMesh,
    val whiteTex: Int,
) {
    val proxyList = InstanceList(7)

    fun dispose() {
        proxyList.dispose()
        tireHi.dispose(); tireLo.dispose(); jacketMesh.dispose()
        chainMesh.dispose(); batMesh.dispose(); proxyMesh.dispose(); quadMesh.dispose()
        glDeleteTextures(5, intArrayOf(tireTex, rotorTex, carbonTex, shadowTex, tailFlareTex), 0)
    }

    companion object {
        fun create(leatherNorm: Int, whiteTex: Int): MotoAssets {
            val proxy = PartsBuilder(256)
                .box(0f, 0.69f, 0f, 0.62f, 0.65f, 1.8f, 0x343343)
                .oval(0f, 1.14f, 0f, 0.33f, 0.48f, 0.5f, 0x6B7285)
                .oval(0f, 1.56f, -0.27f, 0.21f, 0.22f, 0.21f, 0x9CA3AF)
                .rod(-0.11f, 0.36f, -0.74f, 0.11f, 0.36f, -0.74f, 0.35f, 0x191926, 0.35f, 12)
                .rod(-0.11f, 0.36f, 0.74f, 0.11f, 0.36f, 0.74f, 0.35f, 0x191926, 0.35f, 12)
                .build()
            val quad = buildPlaneQuad(1f, 1f)
            val (chain, bat) = buildWeapons()
            return MotoAssets(
                tireHi = buildTireMesh(true, 40),
                tireLo = buildTireMesh(false, 20),
                jacketMesh = buildJacketMesh(),
                chainMesh = chain,
                batMesh = bat,
                proxyMesh = proxy,
                tireTex = uploadTexture(treadBitmap(), repeatX = true, repeatY = false),
                rotorTex = uploadTexture(brakeDiscBitmap(), mipmap = true),
                carbonTex = uploadTexture(twillBitmap(), repeatX = true, repeatY = true),
                leatherNorm = leatherNorm,
                shadowTex = uploadTexture(radialGlowBitmap(0x000000, 128, 0.92f, 0.35f), mipmap = false),
                tailFlareTex = uploadTexture(radialGlowBitmap(0xFF2110, 128, 1f, 0.22f), mipmap = false),
                quadMesh = StaticMesh(quad.toBuffer(), quad.vertexCount),
                whiteTex = whiteTex,
            )
        }
    }
}

internal class BikeRig(
    val index: Int,
    val paintHex: Int,
    val neonHex: Int,
    val high: Boolean,
    private val assets: MotoAssets,
) {
    private val frameMesh: StaticMesh
    private val carbonMesh: StaticMesh
    private val fairingMesh: StaticMesh
    private val ledMesh: StaticMesh
    private val cowlPrintMesh: StaticMesh?
    private val frontWheelParts: Triple<StaticMesh, StaticMesh?, StaticMesh>
    private val rearWheelParts: Triple<StaticMesh, StaticMesh?, StaticMesh>
    private val liveryTex: Int
    private val jerseyTex: Int
    private val helmetBase: StaticMesh
    private val helmetShell: StaticMesh
    private val pelvisMesh: StaticMesh
    private val armUpper: Array<StaticMesh>
    private val armLower: Array<StaticMesh>
    private val legUpper: Array<StaticMesh>
    private val legLower: Array<StaticMesh>
    val ghostMesh: StaticMesh?

    var wheelRot = 0f

    init {
        val frame = PartsBuilder(2048)
        val carbon = PartsBuilder(2048)
        val fairing = PartsBuilder(2048)
        val leds = PartsBuilder(1024)
        val printed = if (high) PartsBuilder(512) else null

        // Engine block, crankcase, radiator fins
        frame.box(0f, 0.46f, -0.09f, 0.49f, 0.49f, 0.63f, GUNMETAL, rx = 0.15f)
        frame.rod(-0.275f, 0.436f, -0.03f, 0.275f, 0.436f, -0.03f, 0.182f, GUNMETAL, 0.182f, 20)
        for (j in 0 until 8) frame.box(0f, 0.49f + j * 0.033f, -0.391f, 0.47f, 0.014f, 0.17f, INK, rx = 0.2f)

        // Lofted bodywork: nose cone, upper fairing, smoked bubble windscreen, fuel tank, seat, tail
        carbon.shell(arrayOf(
            floatArrayOf(-1.164f, 0.922f, 0.951f, 0.103f),
            floatArrayOf(-1.11f, 0.885f, 0.996f, 0.217f),
            floatArrayOf(-0.976f, 0.85f, 1.055f, 0.283f),
            floatArrayOf(-0.79f, 0.83f, 1.09f, 0.324f),
            floatArrayOf(-0.65f, 0.86f, 1.08f, 0.319f),
        ), BLACK_FAIR, 0.68f, if (high) 20 else 14)

        fairing.shell(arrayOf(
            floatArrayOf(-1.177f, 0.958f, 0.975f, 0.089f),
            floatArrayOf(-1.13f, 0.954f, 1.009f, 0.189f),
            floatArrayOf(-1.04f, 0.97f, 1.067f, 0.265f),
            floatArrayOf(-0.915f, 1.012f, 1.129f, 0.313f),
            floatArrayOf(-0.796f, 1.051f, 1.171f, 0.331f),
            floatArrayOf(-0.705f, 1.018f, 1.154f, 0.331f),
            floatArrayOf(-0.563f, 0.999f, 1.12f, 0.29f),
        ), paintHex, 0.68f, if (high) 20 else 14)

        // Smoked windscreen
        fairing.shell(arrayOf(
            floatArrayOf(-1.041f, 1.025f, 1.073f, 0.093f),
            floatArrayOf(-0.94f, 1.073f, 1.126f, 0.171f),
            floatArrayOf(-0.81f, 1.136f, 1.236f, 0.202f),
            floatArrayOf(-0.71f, 1.192f, 1.315f, 0.205f),
            floatArrayOf(-0.595f, 1.256f, 1.37f, 0.18f),
            floatArrayOf(-0.564f, 1.298f, 1.374f, 0.15f),
        ), 0x182338, 1f, if (high) 18 else 12)

        // Fuel tank
        fairing.shell(arrayOf(
            floatArrayOf(-0.619f, 0.845f, 1.055f, 0.17f),
            floatArrayOf(-0.526f, 0.828f, 1.156f, 0.284f),
            floatArrayOf(-0.394f, 0.815f, 1.214f, 0.338f),
            floatArrayOf(-0.227f, 0.809f, 1.2f, 0.345f),
            floatArrayOf(-0.126f, 0.831f, 1.152f, 0.318f),
            floatArrayOf(0.002f, 0.855f, 1.037f, 0.214f),
            floatArrayOf(0.073f, 0.902f, 0.977f, 0.155f),
        ), paintHex, 0.82f, if (high) 20 else 14)

        // Seat pad
        carbon.shell(arrayOf(
            floatArrayOf(-0.03f, 0.854f, 0.992f, 0.214f),
            floatArrayOf(0.105f, 0.84f, 0.957f, 0.219f),
            floatArrayOf(0.29f, 0.836f, 0.97f, 0.24f),
            floatArrayOf(0.468f, 0.894f, 1.044f, 0.234f),
            floatArrayOf(0.648f, 0.948f, 1.086f, 0.179f),
        ), BLACK_FAIR, 0.68f, 14)

        // Raised tail cowl
        fairing.shell(arrayOf(
            floatArrayOf(0.34f, 0.837f, 0.921f, 0.213f),
            floatArrayOf(0.525f, 0.91f, 1.02f, 0.279f),
            floatArrayOf(0.725f, 0.959f, 1.083f, 0.277f),
            floatArrayOf(0.882f, 1.005f, 1.124f, 0.238f),
            floatArrayOf(1.051f, 1.032f, 1.113f, 0.149f),
        ), paintHex, 0.68f, 16)

        // Undertail diffuser
        carbon.shell(arrayOf(
            floatArrayOf(0.43f, 0.78f, 0.889f, 0.17f),
            floatArrayOf(0.68f, 0.81f, 0.976f, 0.237f),
            floatArrayOf(0.922f, 0.91f, 1.038f, 0.26f),
            floatArrayOf(1.021f, 0.945f, 1.064f, 0.22f),
            floatArrayOf(1.036f, 0.954f, 1.057f, 0.164f),
        ), GRAPHITE, 0.68f, 14)

        val sidePath = arrayOf(
            floatArrayOf(-0.846f, 1.028f), floatArrayOf(-0.717f, 1.155f), floatArrayOf(-0.47f, 1.083f),
            floatArrayOf(-0.067f, 0.992f), floatArrayOf(0.095f, 0.915f), floatArrayOf(-0.049f, 0.768f),
            floatArrayOf(-0.237f, 0.67f), floatArrayOf(-0.504f, 0.468f), floatArrayOf(-0.586f, 0.56f),
            floatArrayOf(-0.533f, 0.743f), floatArrayOf(-0.628f, 0.886f), floatArrayOf(-0.791f, 0.937f),
        )
        val innerCowl = arrayOf(
            floatArrayOf(-0.591f, 0.783f), floatArrayOf(-0.04f, 0.795f), floatArrayOf(0.074f, 0.743f),
            floatArrayOf(-0.232f, 0.388f), floatArrayOf(-0.45f, 0.297f), floatArrayOf(-0.546f, 0.412f),
        )
        val bellyPan = arrayOf(
            floatArrayOf(-0.516f, 0.522f), floatArrayOf(-0.447f, 0.362f), floatArrayOf(-0.063f, 0.251f),
            floatArrayOf(0.313f, 0.226f), floatArrayOf(0.206f, 0.175f), floatArrayOf(-0.319f, 0.171f),
            floatArrayOf(-0.508f, 0.266f), floatArrayOf(-0.582f, 0.453f),
        )
        val bellyTrim = arrayOf(
            floatArrayOf(-0.571f, 0.533f), floatArrayOf(-0.467f, 0.432f), floatArrayOf(-0.249f, 0.339f),
            floatArrayOf(0.15f, 0.29f), floatArrayOf(-0.131f, 0.233f), floatArrayOf(-0.496f, 0.314f),
        )
        val browPath = arrayOf(
            floatArrayOf(0.073f, 0.931f, -1.165f), floatArrayOf(0.176f, 0.938f, -1.139f),
            floatArrayOf(0.239f, 0.961f, -1.082f), floatArrayOf(0.286f, 0.996f, -0.99f),
            floatArrayOf(0.314f, 1.025f, -0.897f),
        )
        val halfPi = (PI / 2.0).toFloat()
        // Front carbon hugger
        // PartsBuilder scales before rotation. Widen the tube along the axle.
        carbon.torus(0.375f, 0.027f, 8, 28, GUNMETAL, 0f, 0.36f, -0.79f, ry = halfPi, rz = 0.49f, sz = 4.75f, arc = 1.94f)
        // Handlebar tube
        frame.rod(-0.493f, 1.086f, -0.574f, 0.493f, 1.086f, -0.574f, 0.02f, GUNMETAL, 0.02f, 8)

        for (d in intArrayOf(-1, 1)) {
            val s = d.toFloat()
            if (printed != null) printed.cowl(s, 0.303f, 0.073f, sidePath, 0xFFFFFF, true)
            else fairing.cowl(s, 0.303f, 0.073f, sidePath, paintHex, false)
            carbon.cowl(s, 0.284f, 0.077f, innerCowl, GRAPHITE)
            fairing.cowl(s, 0.273f, 0.062f, bellyPan, paintHex)
            carbon.cowl(s, 0.292f, 0.044f, bellyTrim, BLACK_FAIR)

            // Split eyebrow DRL running lights
            for (i in 1 until browPath.size) {
                val p0 = browPath[i - 1]; val p1 = browPath[i]
                leds.rod(s * p0[0], p0[1], p0[2], s * p1[0], p1[1], p1[2], if (i == 2) 0.016f else 0.012f, 0xC6FAFF, 0.01f, 6)
            }
            // Side neon light strips
            leds.rod(s * 0.251f, 0.86f, -1.057f, s * 0.303f, 0.905f, -0.759f, 0.006f, neonHex, 0.006f, 6)
            leds.rod(s * 0.35f, 0.724f, -0.29f, s * 0.354f, 0.823f, -0.1f, 0.006f, neonHex, 0.006f, 6)
            leds.rod(s * 0.26f, 0.94f, 0.566f, s * 0.249f, 1.017f, 0.876f, 0.008f, neonHex, 0.008f, 6)
            // Twin red tail light bars
            for (k in 0..1) {
                leds.rod(s * 0.015f, 0.959f + k * 0.042f, 1.049f, s * 0.206f, 1.001f + k * 0.042f, 1.034f, 0.013f, 0xFF1710, 0.009f, 6)
            }
            if (high) {
                // Carbon aero winglet
                carbon.cowl(s, 0.312f, 0.115f, arrayOf(
                    floatArrayOf(-1.017f, 0.869f), floatArrayOf(-0.812f, 0.882f),
                    floatArrayOf(-0.686f, 0.922f), floatArrayOf(-0.855f, 0.822f),
                    floatArrayOf(-0.957f, 0.816f),
                ), BLACK_FAIR)
                fairing.rod(s * 0.375f, 0.849f, -1.004f, s * 0.375f, 0.88f, -0.811f, 0.008f, paintHex, 0.008f, 6)
                leds.rod(s * 0.376f, 0.864f, -0.92f, s * 0.376f, 0.88f, -0.811f, 0.005f, neonHex, 0.005f, 6)
                // Headlight projectors
                frame.rod(s * 0.134f, 0.9f, -1.063f, s * 0.134f, 0.9f, -1.141f, 0.04f, GRAPHITE, 0.032f, 10)
                frame.rod(s * 0.134f, 0.9f, -1.142f, s * 0.134f, 0.9f, -1.148f, 0.023f, 0x395473, 0.023f, 8)
                // Reflective tail pinstripe & louvers
                carbon.rod(s * 0.269f, 1.017f, 0.595f, s * 0.243f, 1.077f, 0.871f, 0.014f, BLACK_FAIR, 0.014f, 6)
                fairing.rod(s * 0.273f, 1.038f, 0.595f, s * 0.239f, 1.092f, 0.869f, 0.006f, 0xBFD1F9, 0.006f, 6)
            }
            // Swingarm, trellis frame, gold USD forks, rearshock, footpegs
            frame.rod(s * 0.204f, 0.36f, 0.79f, s * 0.204f, 0.515f, 0.003f, 0.057f, STEEL, 0.085f, 6)
            frame.rod(s * 0.185f, 0.36f, 0.79f, s * 0.193f, 0.69f, 0.12f, 0.031f, GUNMETAL, 0.053f, 6)
            frame.rod(s * 0.15f, 0.352f, -0.79f, s * 0.15f, 1.086f, -0.59f, 0.039f, GOLD_FORK, 0.039f, 10)
            frame.rod(s * 0.145f, 0.352f, -0.79f, s * 0.145f, 0.633f, -0.72f, 0.049f, STEEL, 0.049f, 10)
            frame.rod(s * 0.215f, 0.47f, 0.08f, s * 0.17f, 0.94f, -0.445f, 0.056f, ALLOY, 0.08f, 6)
            frame.rod(s * 0.19f, 0.56f, 0.21f, s * 0.17f, 0.966f, 0.674f, 0.038f, GUNMETAL, 0.038f, 6)
            frame.rod(s * 0.158f, 0.57f, 0.46f, s * 0.158f, 0.916f, 0.316f, 0.047f, STEEL, 0.047f, 8)
            frame.rod(s * 0.215f, 0.317f, 0.244f, s * 0.431f, 0.317f, 0.244f, 0.027f, STEEL, 0.027f, 6)
            if (high) {
                // Orange coil spring & red radial brake caliper & clutch cover
                for (j in 0 until 7) {
                    frame.torus(0.064f, 0.012f, 5, 9, 0xE58525, s * 0.158f, 0.59f + j * 0.038f, 0.45f - j * 0.017f, rx = 1.17f)
                }
                frame.box(s * 0.118f, 0.383f, -0.632f, 0.093f, 0.15f, 0.072f, 0xE33116, rx = -0.26f)
                frame.rod(s * 0.271f, 0.432f, -0.03f, s * 0.29f, 0.432f, -0.03f, 0.128f, INK, 0.114f, 16)
                frame.rod(s * 0.287f, 0.432f, -0.03f, s * 0.301f, 0.432f, -0.03f, 0.091f, 0x715438, 0.078f, 14)
            }
            // Twin upswept exhaust cans with titanium welds & hollow dark baffles
            fun pipe(a: Float, b: Float, r: Float, tint: Int, r2: Float = r, target: PartsBuilder = frame) {
                target.rod(
                    s * (0.277f + a * 0.093f), 0.244f + a * 0.39f, a,
                    s * (0.277f + b * 0.093f), 0.244f + b * 0.39f, b,
                    r, tint, r2, if (high) 18 else 10,
                )
            }
            pipe(0.025f, 0.47f, 0.05f, GUNMETAL, 0.063f)
            pipe(0.46f, 0.54f, 0.066f, STEEL, 0.112f)
            pipe(0.54f, 0.935f, 0.115f, 0x262B36, 0.118f, carbon)
            pipe(0.55f, 0.585f, 0.119f, STEEL)
            pipe(0.856f, 0.883f, 0.122f, STEEL)
            pipe(0.924f, 0.985f, 0.123f, 0x353946, 0.104f)
            pipe(0.983f, 0.996f, 0.094f, 0x161820, 0.094f)
            if (high) {
                pipe(0.406f, 0.432f, 0.064f, 0x9B6B42)
                pipe(0.432f, 0.464f, 0.064f, 0x55527A)
            }
            // Dark hollow exhaust bore drawn unlit so key light never washes it grey
            leds.rod(s * 0.37f, 0.632f, 0.99f, s * 0.37f, 0.639f, 1.002f, 0.084f, 0x050508, 0.084f, 12)
            leds.rod(s * 0.37f, 0.632f, 0.994f, s * 0.37f, 0.639f, 1.005f, 0.036f, 0x2B110A, 0.036f, 8)
            // Grips, brake levers, stalks, sleek mirrors
            frame.rod(s * 0.337f, 1.087f, -0.574f, s * 0.51f, 1.087f, -0.574f, 0.031f, INK, 0.031f, 8)
            frame.rod(s * 0.343f, 1.065f, -0.61f, s * 0.505f, 1.044f, -0.657f, 0.008f, STEEL, 0.008f, 6)
            frame.rod(s * 0.303f, 1.048f, -0.705f, s * 0.394f, 1.175f, -0.71f, 0.024f, GUNMETAL, 0.012f, 6)
            frame.rod(s * 0.388f, 1.172f, -0.71f, s * 0.52f, 1.223f, -0.704f, 0.016f, INK, 0.016f, 6)
            carbon.oval(s * 0.547f, 1.235f, -0.709f, 0.098f, 0.046f, 0.042f, INK, ry = -s * 0.31f, rz = s * 0.19f)
        }

        frameMesh = frame.build()
        carbonMesh = carbon.build()
        fairingMesh = fairing.build()
        ledMesh = leds.build()
        cowlPrintMesh = printed?.build()
        frontWheelParts = buildWheelParts(false, high, paintHex, neonHex)
        rearWheelParts = buildWheelParts(true, high, paintHex, neonHex)
        liveryTex = if (high) uploadTexture(liveryBitmap(paintHex, neonHex), mipmap = true) else 0
        jerseyTex = uploadTexture(jacketBitmap(index, paintHex), mipmap = true)

        val hPair = buildHelmetMesh(paintHex, high)
        helmetBase = hPair.first
        helmetShell = hPair.second
        pelvisMesh = PartsBuilder(128)
            .oval(0f, 0.954f, 0.249f, 0.261f, 0.147f, 0.238f, SUIT_BLACK)
            .rod(0f, 1.006f, 0.224f, 0f, 1.057f, 0.212f, 0.226f, SUIT_GRAY, 0.221f, 10)
            .build()
        val leftArm = buildLimb(-0.186f, -0.265f, 0.018f, 0.045f, -0.063f, -0.437f, -1f, false, paintHex)
        val rightArm = buildLimb(0.186f, -0.265f, 0.018f, -0.045f, -0.063f, -0.437f, 1f, false, paintHex)
        val leftLeg = buildLimb(-0.131f, -0.219f, -0.364f, -0.022f, -0.332f, 0.385f, -1f, true, paintHex)
        val rightLeg = buildLimb(0.131f, -0.219f, -0.364f, 0.022f, -0.332f, 0.385f, 1f, true, paintHex)
        armUpper = arrayOf(leftArm.first, rightArm.first)
        armLower = arrayOf(leftArm.second, rightArm.second)
        legUpper = arrayOf(leftLeg.first, rightLeg.first)
        legLower = arrayOf(leftLeg.second, rightLeg.second)

        // Lightweight combined silhouette mesh for Fresnel scanline ghost rendering in Time Trial
        ghostMesh = if (index == 0) {
            val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
            val g = PartsBuilder(1024)
            g.add(fairing.v, identity, 0xFFFFFF)
            g.add(carbon.v, identity, 0xFFFFFF)
            g.oval(0f, 1.38f, 0.1f, 0.24f, 0.34f, 0.22f, 0xFFFFFF, rx = -0.62f)
            g.oval(0f, 1.65f, -0.18f, 0.19f, 0.21f, 0.22f, 0xFFFFFF)
            g.rod(-0.12f, 0.36f, -0.79f, 0.12f, 0.36f, -0.79f, 0.35f, 0xFFFFFF, 0.35f, 14)
            g.rod(-0.15f, 0.36f, 0.79f, 0.15f, 0.36f, 0.79f, 0.35f, 0xFFFFFF, 0.35f, 14)
            g.build()
        } else null
    }

    fun dispose() {
        frameMesh.dispose(); carbonMesh.dispose(); fairingMesh.dispose(); ledMesh.dispose()
        cowlPrintMesh?.dispose()
        frontWheelParts.first.dispose(); frontWheelParts.second?.dispose(); frontWheelParts.third.dispose()
        rearWheelParts.first.dispose(); rearWheelParts.second?.dispose(); rearWheelParts.third.dispose()
        helmetBase.dispose(); helmetShell.dispose(); pelvisMesh.dispose()
        armUpper.forEach { it.dispose() }; armLower.forEach { it.dispose() }
        legUpper.forEach { it.dispose() }; legLower.forEach { it.dispose() }
        ghostMesh?.dispose()
        if (liveryTex != 0) glDeleteTextures(1, intArrayOf(liveryTex), 0)
        glDeleteTextures(1, intArrayOf(jerseyTex), 0)
    }

    private val chassisMat = FloatArray(16)
    private val wMat = FloatArray(16)
    private val bodyMat = FloatArray(16)
    private val torsoMat = FloatArray(16)
    private val headMat = FloatArray(16)
    private val jMat = FloatArray(16)
    private val eMat = FloatArray(16)
    private val shadowMat = FloatArray(16)

    // Render bike + optional articulated rider, contact shadows, flames, and weapon.
    // Returns exhaust world tips (left/right) and active weapon tip when requested.
    fun draw(
        shaders: ShaderLib,
        rootMat: FloatArray,
        lean: Float,
        steer: Float,
        speed: Float,
        boost: Boolean,
        stun: Float,
        crash: Float,
        hitDir: Float,
        side: Float,
        phase: Float,
        weapon: Int,
        dt: Float,
        time: Float,
        showroom: Boolean,
        groundDrop: Float,
        onFlame: ((FloatArray, Float) -> Unit)? = null,
        onTip: ((FloatArray) -> Unit)? = null,
        onExhaust: ((FloatArray, FloatArray) -> Unit)? = null,
        onTailFlare: ((FloatArray, Float) -> Unit)? = null,
    ) {
        val lit = shaders.lit
        val unlit = shaders.unlit
        val fall = if (crash > 0f) 2.25f - crash else 0f
        val dir = if (hitDir != 0f) hitDir else 1f
        val goldPaint = paintHex == 0xFF9C29

        Matrix.translateM(chassisMat, 0, rootMat, 0, 0f, abs(sin(lean)) * 0.052f + min(0.23f, fall), 0f)
        if (fall != 0f) Matrix.rotateM(chassisMat, 0, fall * 42.4f, 0f, 1f, 0f)
        val rollRad = lean - dir * min(fall * 4f, 1.32f)
        if (rollRad != 0f) Matrix.rotateM(chassisMat, 0, rollRad * 57.29578f, 0f, 0f, 1f)

        wheelRot = if (dt == 0f) wheelRot else (wheelRot - dt * speed / 0.36f) % TAU

        // 1. Frame & metallic parts
        lit.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
        glUniform1f(lit.u("uUvScale"), 1f)
        glUniform1f(lit.u("uHasNormal"), 0f)
        glUniform1f(lit.u("uAlphaTest"), 0f)
        glUniform4f(lit.u("uMat"), 0.29f, 0.78f, 0.2f, 0f)
        frameMesh.drawSingle(chassisMat)

        // Front & rear wheels
        for (wheel in 0..1) {
            val rear = wheel == 1
            Matrix.translateM(wMat, 0, chassisMat, 0, 0f, 0.36f, if (rear) 0.79f else -0.79f)
            if (!rear && steer != 0f) Matrix.rotateM(wMat, 0, -steer * 5.4f, 0f, 1f, 0f)
            Matrix.rotateM(wMat, 0, wheelRot * 57.29578f, 1f, 0f, 0f)
            val parts = if (rear) rearWheelParts else frontWheelParts
            // Rim metal
            glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
            glUniform4f(lit.u("uMat"), 0.29f, 0.78f, 0.1f, 0f)
            parts.first.drawSingle(wMat)
            // Tire rubber with sidewall lettering
            glBindTexture(GL_TEXTURE_2D, assets.tireTex)
            glUniform4f(lit.u("uMat"), 0.66f, 0.04f, 0.0f, 0f)
            (if (high) assets.tireHi else assets.tireLo).drawSingle(wMat)
            // Perforated brake disc (alpha tested)
            val disc = parts.second
            if (disc != null) {
                glBindTexture(GL_TEXTURE_2D, assets.rotorTex)
                glUniform1f(lit.u("uAlphaTest"), 0.45f)
                glUniform4f(lit.u("uMat"), 0.32f, 0.76f, 0.0f, 0f)
                disc.drawSingle(wMat)
                glUniform1f(lit.u("uAlphaTest"), 0f)
            }
        }

        // 2. Carbon fiber trim
        glBindTexture(GL_TEXTURE_2D, assets.carbonTex)
        glUniform1f(lit.u("uUvScale"), 4f)
        glUniform4f(lit.u("uMat"), 0.42f, 0.29f, 0.55f, 0f)
        carbonMesh.drawSingle(chassisMat)

        // 3. Clearcoat painted bodywork
        glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
        glUniform1f(lit.u("uUvScale"), 1f)
        glUniform4f(lit.u("uMat"), if (goldPaint) 0.21f else 0.26f, if (goldPaint) 0.66f else 0.28f, 0.94f, 0f)
        fairingMesh.drawSingle(chassisMat)

        // 4. Printed side livery (VOLT R7 RACING / 07)
        val print = cowlPrintMesh
        if (print != null) {
            glBindTexture(GL_TEXTURE_2D, liveryTex)
            glUniform4f(lit.u("uMat"), if (goldPaint) 0.21f else 0.28f, if (goldPaint) 0.64f else 0.22f, 0.94f, 0f)
            print.drawSingle(chassisMat)
        }

        // 5. Rider (unless in garage showroom mode)
        if (!showroom) {
            Matrix.translateM(bodyMat, 0, chassisMat, 0, 0f, sin(time * 22f) * 0.005f, 0f)
            if (crash > 0f) {
                Matrix.translateM(bodyMat, 0, dir * min(1.35f, fall * 4f), abs(sin(fall * 4.6f)) * max(0f, 1.32f - fall), fall * 3.1f)
                Matrix.rotateM(bodyMat, 0, min(4.4f, fall * 5.8f) * 57.29578f, 1f, 0f, 0f)
                Matrix.rotateM(bodyMat, 0, dir * 34.4f, 0f, 0f, 1f)
            } else {
                Matrix.rotateM(bodyMat, 0, (-lean * 0.085f - dir * stun * 0.59f) * 57.29578f, 0f, 0f, 1f)
            }
            val extend = if (phase < 0f) 0f else min(1f, min(0.46f + phase * 1.7f, 2f - phase))
            val pull = if (phase < 0f) 1f + phase else 0f

            // Leather material with leather normal map
            glActiveTexture(GL_TEXTURE1)
            glBindTexture(GL_TEXTURE_2D, assets.leatherNorm)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
            glUniform1f(lit.u("uHasNormal"), 1f)
            glUniform1f(lit.u("uNormalScale"), 0.42f)
            glUniform1f(lit.u("uUvScale"), 2f)
            glUniform4f(lit.u("uMat"), 0.56f, 0.03f, 0.1f, 0f)
            pelvisMesh.drawSingle(bodyMat)

            Matrix.translateM(torsoMat, 0, bodyMat, 0, 0f, 1.003f, 0.205f)
            Matrix.rotateM(torsoMat, 0, (0.12f * side * (pull - extend)) * 57.29578f, 0f, 1f, 0f)
            Matrix.rotateM(torsoMat, 0, (-0.647f - (if (boost) 0.12f else 0f) + 0.19f * extend) * 57.29578f, 1f, 0f, 0f)
            Matrix.rotateM(torsoMat, 0, (lean * 0.21f - side * extend * 0.26f) * 57.29578f, 0f, 0f, 1f)

            // Printed 07 jacket
            glBindTexture(GL_TEXTURE_2D, jerseyTex)
            glUniform1f(lit.u("uUvScale"), 1f)
            assets.jacketMesh.drawSingle(torsoMat)

            // Helmet base (matte leather neck/chin) + clearcoat shell
            Matrix.translateM(headMat, 0, torsoMat, 0, 0f, 0.73f + sin(time * 7f) * 0.006f, -0.05f)
            Matrix.rotateM(headMat, 0, (-side * extend * 0.83f) * 57.29578f, 0f, 1f, 0f)
            Matrix.rotateM(headMat, 0, (0.47f + if (boost) 0.08f else 0f) * 57.29578f, 1f, 0f, 0f)
            Matrix.rotateM(headMat, 0, (-lean * 0.26f) * 57.29578f, 0f, 0f, 1f)
            glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
            helmetBase.drawSingle(headMat)

            glUniform1f(lit.u("uHasNormal"), 0f)
            glUniform4f(lit.u("uMat"), 0.24f, 0.22f, 0.96f, 0f)
            helmetShell.drawSingle(headMat)

            // Articulated arms & legs
            glUniform1f(lit.u("uHasNormal"), 1f)
            glUniform4f(lit.u("uMat"), 0.56f, 0.03f, 0.1f, 0f)
            var handWorld: FloatArray? = null
            for (j in 0..1) {
                val d = if (j == 0) -1f else 1f
                val attack = if (side == d && weapon != 1) extend else 0f
                Matrix.translateM(jMat, 0, bodyMat, 0, d * 0.265f, 1.394f, -0.088f)
                Matrix.rotateM(jMat, 0, -d * (attack * 0.7f + pull * 0.19f) * 57.29578f, 0f, 1f, 0f)
                Matrix.rotateM(jMat, 0, d * (attack * 1.1f + if (side == d) pull * 0.55f else 0f) * 57.29578f, 0f, 0f, 1f)
                armUpper[j].drawSingle(jMat)
                Matrix.translateM(eMat, 0, jMat, 0, d * 0.186f, -0.265f, 0.018f)
                Matrix.rotateM(eMat, 0, -d * attack * 0.84f * 57.29578f, 0f, 1f, 0f)
                Matrix.rotateM(eMat, 0, 0.48f * attack * 57.29578f, 1f, 0f, 0f)
                Matrix.rotateM(eMat, 0, d * 0.35f * attack * 57.29578f, 0f, 0f, 1f)
                armLower[j].drawSingle(eMat)
                if (attack > 0f && weapon > 1) {
                    val hw = FloatArray(16)
                    Matrix.translateM(hw, 0, eMat, 0, -d * 0.045f, -0.063f, -0.437f)
                    handWorld = hw
                } else if (attack > 0f && weapon == 0 && onTip != null) {
                    val tw = FloatArray(16)
                    Matrix.translateM(tw, 0, eMat, 0, -d * 0.045f, -0.063f, -0.437f)
                    onTip(tw)
                }

                val kick = if (side == d && weapon == 1) extend else 0f
                Matrix.translateM(jMat, 0, bodyMat, 0, d * 0.175f, 0.943f, 0.235f)
                Matrix.rotateM(jMat, 0, -d * kick * 0.91f * 57.29578f, 0f, 1f, 0f)
                Matrix.rotateM(jMat, 0, d * kick * 0.53f * 57.29578f, 0f, 0f, 1f)
                legUpper[j].drawSingle(jMat)
                Matrix.translateM(eMat, 0, jMat, 0, d * 0.131f, -0.219f, -0.364f)
                Matrix.rotateM(eMat, 0, d * kick * 1.74f * 57.29578f, 0f, 1f, 0f)
                Matrix.rotateM(eMat, 0, kick * 0.48f * 57.29578f, 1f, 0f, 0f)
                Matrix.rotateM(eMat, 0, d * kick * 0.75f * 57.29578f, 0f, 0f, 1f)
                legLower[j].drawSingle(eMat)
                if (kick > 0f && onTip != null) {
                    val tw = FloatArray(16)
                    Matrix.translateM(tw, 0, eMat, 0, d * 0.022f, -0.332f, 0.385f)
                    onTip(tw)
                }
            }
            glUniform1f(lit.u("uHasNormal"), 0f)
            // Chain & baseball bat accessories
            if (handWorld != null && side != 0f && weapon >= 2 && phase >= 0f && phase < 1.73f) {
                Matrix.rotateM(handWorld, 0, -side * (phase - 0.47f) * 106f, 0f, 1f, 0f)
                Matrix.rotateM(handWorld, 0, 9.2f, 1f, 0f, 0f)
                Matrix.rotateM(handWorld, 0, -side * extend * 82.5f, 0f, 0f, 1f)
                glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
                glUniform4f(lit.u("uMat"), 0.30f, 0.75f, 0.2f, 0f)
                (if (weapon == 2) assets.chainMesh else assets.batMesh).drawSingle(handWorld)
                if (onTip != null) {
                    val tw = FloatArray(16)
                    Matrix.translateM(tw, 0, handWorld, 0, 0f, 1.05f, 0f)
                    onTip(tw)
                }
            }
        }

        // 6. Emissive LED strips & wheel neon rings (unlit HDR gain)
        unlit.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, assets.whiteTex)
        glUniform3f(unlit.u("uGain"), 1.65f, 1.35f, 1.45f)
        glUniform4f(unlit.u("uFog"), 0f, 0f, 0f, 0f)
        ledMesh.drawSingle(chassisMat)
        for (wheel in 0..1) {
            val rear = wheel == 1
            Matrix.translateM(wMat, 0, chassisMat, 0, 0f, 0.36f, if (rear) 0.79f else -0.79f)
            if (!rear && steer != 0f) Matrix.rotateM(wMat, 0, -steer * 5.4f, 0f, 1f, 0f)
            Matrix.rotateM(wMat, 0, wheelRot * 57.29578f, 1f, 0f, 0f)
            (if (rear) rearWheelParts else frontWheelParts).third.drawSingle(wMat)
        }

        // 7. Report world-space exhaust nozzles & taillight flare
        if (onExhaust != null) {
            // Joint matrices are scratch space after the rider has been drawn.
            Matrix.multiplyMV(jMat, 0, chassisMat, 0, leftNozzle, 0)
            Matrix.multiplyMV(eMat, 0, chassisMat, 0, rightNozzle, 0)
            onExhaust(jMat, eMat)
        }
        if (onTailFlare != null) {
            val tf = FloatArray(4)
            Matrix.multiplyMV(tf, 0, chassisMat, 0, floatArrayOf(0f, 0.976f, 1.065f, 1f), 0)
            onTailFlare(tf, if (boost) 1.15f else 0.85f)
        }
        if (boost && onFlame != null) {
            for (d in -1..1 step 2) {
                val fMat = wMat
                Matrix.translateM(fMat, 0, chassisMat, 0, d * 0.37f, 0.64f, 1.01f)
                Matrix.rotateM(fMat, 0, d * 3.4f, 0f, 1f, 0f)
                Matrix.rotateM(fMat, 0, 3.9f, 1f, 0f, 0f)
                val len = (if (index == 0) 1.72f else 1.24f) + 0.14f * sin(time * 48f + d)
                Matrix.scaleM(fMat, 0, 1f, 1f, len)
                onFlame(fMat, len)
            }
        }

        // 8. Soft wheel contact shadow patch on road
        if (!showroom && groundDrop <= 2f) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glDepthMask(false)
            unlit.use()
            glBindTexture(GL_TEXTURE_2D, assets.shadowTex)
            glUniform3f(unlit.u("uGain"), 1f, 1f, 1f)
            Matrix.translateM(shadowMat, 0, rootMat, 0, 0f, -groundDrop + 0.045f, 0.1f)
            Matrix.rotateM(shadowMat, 0, -90f, 1f, 0f, 0f)
            Matrix.scaleM(shadowMat, 0, 2.0f, 3.7f, 1f)
            assets.quadMesh.drawSingle(shadowMat, 1f, 1f, 1f, (1f - groundDrop * 0.4f).coerceIn(0f, 0.92f))
            glDepthMask(true)
            glDisable(GL_BLEND)
        }
    }
}

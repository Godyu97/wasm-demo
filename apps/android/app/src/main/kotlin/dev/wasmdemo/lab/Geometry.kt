package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.*

internal const val TAU = 6.2831855f

internal fun floatBuf(capacity: Int): FloatBuffer =
    ByteBuffer.allocateDirect(capacity * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

internal fun intBuf(capacity: Int): IntBuffer =
    ByteBuffer.allocateDirect(capacity * 4).order(ByteOrder.nativeOrder()).asIntBuffer()

internal fun compileProgram(vertSrc: String, fragSrc: String, attribs: List<String>): Int {
    fun compile(type: Int, src: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, src)
        glCompileShader(id)
        val ok = IntArray(1)
        glGetShaderiv(id, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "Shader compile failed:\n${glGetShaderInfoLog(id)}\nSource:\n${src.take(400)}" }
        return id
    }
    val vs = compile(GL_VERTEX_SHADER, vertSrc)
    val fs = compile(GL_FRAGMENT_SHADER, fragSrc)
    val prog = glCreateProgram()
    glAttachShader(prog, vs)
    glAttachShader(prog, fs)
    attribs.forEachIndexed { idx, name -> glBindAttribLocation(prog, idx, name) }
    glLinkProgram(prog)
    glDeleteShader(vs)
    glDeleteShader(fs)
    val ok = IntArray(1)
    glGetProgramiv(prog, GL_LINK_STATUS, ok, 0)
    check(ok[0] != 0) { "Program link failed:\n${glGetProgramInfoLog(prog)}" }
    return prog
}

// Deterministic PRNG matching Web's Mulberry32/Park-Miller style for repeatable visuals.
internal class SeededRng(seed: Int) {
    private var s = if (seed == 0) 1 else seed
    fun next(): Float {
        var t = s + 0x6D2B79F5
        s = t
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + ((t xor (t ushr 7)) * (t or 61)))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
    fun range(min: Float, max: Float) = min + (max - min) * next()
}

// Vertex format:
//   3 pos + 3 normal + 2 uv + 3 color = 11 floats (44 bytes)
// Supports both smooth normals (loft/lathe/sphere/rod) and flat normals (box/dodeca/octa/tri).
internal const val VERTS_STRIDE_FLOATS = 11
internal const val VERTS_STRIDE_BYTES = VERTS_STRIDE_FLOATS * 4

internal class VertexData(initialVerts: Int = 512) {
    private var data = FloatArray(initialVerts * VERTS_STRIDE_FLOATS)
    var vertexCount = 0
        private set

    private fun ensure(extra: Int) {
        val needed = (vertexCount + extra) * VERTS_STRIDE_FLOATS
        if (needed > data.size) {
            var cap = data.size.coerceAtLeast(1024)
            while (cap < needed) cap *= 2
            data = data.copyOf(cap)
        }
    }

    fun vertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float,
    ) {
        ensure(1)
        var i = vertexCount * VERTS_STRIDE_FLOATS
        data[i++] = x; data[i++] = y; data[i++] = z
        data[i++] = nx; data[i++] = ny; data[i++] = nz
        data[i++] = u; data[i++] = v
        data[i++] = r; data[i++] = g; data[i] = b
        vertexCount++
    }

    fun vertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        hex: Int,
    ) = vertex(
        x, y, z, nx, ny, nz, u, v,
        (hex shr 16 and 255) / 255f,
        (hex shr 8 and 255) / 255f,
        (hex and 255) / 255f,
    )

    fun triFlat(
        ax: Float, ay: Float, az: Float, au: Float, av: Float,
        bx: Float, by: Float, bz: Float, bu: Float, bv: Float,
        cx: Float, cy: Float, cz: Float, cu: Float, cv: Float,
        hex: Int,
    ) {
        val ux = bx - ax; val uy = by - ay; val uz = bz - az
        val vx = cx - ax; val vy = cy - ay; val vz = cz - az
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-6f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }
        val r = (hex shr 16 and 255) / 255f
        val g = (hex shr 8 and 255) / 255f
        val b = (hex and 255) / 255f
        vertex(ax, ay, az, nx, ny, nz, au, av, r, g, b)
        vertex(bx, by, bz, nx, ny, nz, bu, bv, r, g, b)
        vertex(cx, cy, cz, nx, ny, nz, cu, cv, r, g, b)
    }

    fun quadFlat(
        ax: Float, ay: Float, az: Float, au: Float, av: Float,
        bx: Float, by: Float, bz: Float, bu: Float, bv: Float,
        cx: Float, cy: Float, cz: Float, cu: Float, cv: Float,
        dx: Float, dy: Float, dz: Float, du: Float, dv: Float,
        hex: Int,
    ) {
        triFlat(ax, ay, az, au, av, bx, by, bz, bu, bv, cx, cy, cz, cu, cv, hex)
        triFlat(ax, ay, az, au, av, cx, cy, cz, cu, cv, dx, dy, dz, du, dv, hex)
    }

    fun toBuffer(): FloatBuffer =
        floatBuf(vertexCount * VERTS_STRIDE_FLOATS).apply {
            put(data, 0, vertexCount * VERTS_STRIDE_FLOATS)
            flip()
        }

    fun clear() {
        vertexCount = 0
    }

    fun copyRaw(offsetVerts: Int = 0): FloatArray =
        data.copyOfRange(offsetVerts * VERTS_STRIDE_FLOATS, vertexCount * VERTS_STRIDE_FLOATS)

    fun appendTransformed(other: VertexData, mat: FloatArray, hexOverride: Int = -1) {
        val m = mat
        val count = other.vertexCount
        ensure(count)
        // Normal cofactor matrix (inverse transpose of upper 3x3 scaled by det)
        val c00 = m[5] * m[10] - m[9] * m[6]
        val c01 = m[9] * m[2] - m[1] * m[10]
        val c02 = m[1] * m[6] - m[5] * m[2]
        val c10 = m[8] * m[6] - m[4] * m[10]
        val c11 = m[0] * m[10] - m[8] * m[2]
        val c12 = m[4] * m[2] - m[0] * m[6]
        val c20 = m[4] * m[9] - m[8] * m[5]
        val c21 = m[8] * m[1] - m[0] * m[9]
        val c22 = m[0] * m[5] - m[4] * m[1]
        val or = if (hexOverride >= 0) (hexOverride shr 16 and 255) / 255f else -1f
        val og = if (hexOverride >= 0) (hexOverride shr 8 and 255) / 255f else -1f
        val ob = if (hexOverride >= 0) (hexOverride and 255) / 255f else -1f
        val src = other.data
        var di = vertexCount * VERTS_STRIDE_FLOATS
        var si = 0
        for (v in 0 until count) {
            val px = src[si++]; val py = src[si++]; val pz = src[si++]
            val nx = src[si++]; val ny = src[si++]; val nz = src[si++]
            val u = src[si++]; val vv = src[si++]
            val cr = src[si++]; val cg = src[si++]; val cb = src[si++]
            data[di++] = m[0] * px + m[4] * py + m[8] * pz + m[12]
            data[di++] = m[1] * px + m[5] * py + m[9] * pz + m[13]
            data[di++] = m[2] * px + m[6] * py + m[10] * pz + m[14]
            var tnx = c00 * nx + c10 * ny + c20 * nz
            var tny = c01 * nx + c11 * ny + c21 * nz
            var tnz = c02 * nx + c12 * ny + c22 * nz
            val nlen = sqrt(tnx * tnx + tny * tny + tnz * tnz)
            if (nlen > 1e-6f) { tnx /= nlen; tny /= nlen; tnz /= nlen }
            data[di++] = tnx; data[di++] = tny; data[di++] = tnz
            data[di++] = u; data[di++] = vv
            if (hexOverride >= 0) {
                data[di++] = or; data[di++] = og; data[di++] = ob
            } else {
                data[di++] = cr; data[di++] = cg; data[di++] = cb
            }
        }
        vertexCount += count
    }
}

// High-level geometry builder mirroring apps/web/src/game/render/geometry.ts Parts & Triangles.
internal class PartsBuilder(initialVerts: Int = 512) {
    val v = VertexData(initialVerts)
    private val tmp = FloatArray(16)

    private fun matTRS(
        px: Float, py: Float, pz: Float,
        rx: Float, ry: Float, rz: Float,
        sx: Float, sy: Float, sz: Float,
    ): FloatArray {
        Matrix.setIdentityM(tmp, 0)
        Matrix.translateM(tmp, 0, px, py, pz)
        if (ry != 0f) Matrix.rotateM(tmp, 0, ry * 57.29578f, 0f, 1f, 0f)
        if (rx != 0f) Matrix.rotateM(tmp, 0, rx * 57.29578f, 1f, 0f, 0f)
        if (rz != 0f) Matrix.rotateM(tmp, 0, rz * 57.29578f, 0f, 0f, 1f)
        Matrix.scaleM(tmp, 0, sx, sy, sz)
        return tmp
    }

    fun add(part: VertexData, m: FloatArray, hex: Int = -1): PartsBuilder {
        v.appendTransformed(part, m, hex)
        return this
    }

    fun box(
        px: Float, py: Float, pz: Float,
        sx: Float, sy: Float, sz: Float,
        hex: Int,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
    ): PartsBuilder = add(UNIT_BOX, matTRS(px, py, pz, rx, ry, rz, sx, sy, sz), hex)

    fun oval(
        px: Float, py: Float, pz: Float,
        sx: Float, sy: Float, sz: Float,
        hex: Int,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
        hi: Boolean = false,
    ): PartsBuilder = add(if (hi) UNIT_SPHERE_HI else UNIT_SPHERE_LO, matTRS(px, py, pz, rx, ry, rz, sx, sy, sz), hex)

    fun dodeca(
        px: Float, py: Float, pz: Float,
        sx: Float, sy: Float, sz: Float,
        hex: Int,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
    ): PartsBuilder = add(UNIT_DODECA, matTRS(px, py, pz, rx, ry, rz, sx, sy, sz), hex)

    fun octa(
        px: Float, py: Float, pz: Float,
        sx: Float, sy: Float, sz: Float,
        hex: Int,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
    ): PartsBuilder = add(UNIT_OCTA, matTRS(px, py, pz, rx, ry, rz, sx, sy, sz), hex)

    // Tapered cylinder / rod aligned from point a to point b, matching Web's Parts.rod().
    fun rod(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        r1: Float,
        hex: Int,
        r2: Float = r1,
        segs: Int = 10,
    ): PartsBuilder {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-5f) return this
        val fx = dx / len; val fy = dy / len; val fz = dz / len
        // Build orthonormal basis (right, f, up)
        val refX = if (abs(fy) > 0.95f) 1f else 0f
        val refY = if (abs(fy) > 0.95f) 0f else 1f
        var ux = refY * fz
        var uy = -refX * fz
        var uz = refX * fy - refY * fx
        val ul = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= ul; uy /= ul; uz /= ul
        val wx = fy * uz - fz * uy
        val wy = fz * ux - fx * uz
        val wz = fx * uy - fy * ux
        val slope = (r1 - r2) / len
        val nrmScale = 1f / sqrt(1f + slope * slope)
        val r = (hex shr 16 and 255) / 255f
        val g = (hex shr 8 and 255) / 255f
        val b = (hex and 255) / 255f
        for (i in 0 until segs) {
            val a0 = TAU * i / segs
            val a1 = TAU * (i + 1) / segs
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val d0x = ux * c0 + wx * s0; val d0y = uy * c0 + wy * s0; val d0z = uz * c0 + wz * s0
            val d1x = ux * c1 + wx * s1; val d1y = uy * c1 + wy * s1; val d1z = uz * c1 + wz * s1
            val n0x = (d0x + fx * slope) * nrmScale; val n0y = (d0y + fy * slope) * nrmScale; val n0z = (d0z + fz * slope) * nrmScale
            val n1x = (d1x + fx * slope) * nrmScale; val n1y = (d1y + fy * slope) * nrmScale; val n1z = (d1z + fz * slope) * nrmScale
            val p00x = ax + d0x * r1; val p00y = ay + d0y * r1; val p00z = az + d0z * r1
            val p01x = ax + d1x * r1; val p01y = ay + d1y * r1; val p01z = az + d1z * r1
            val p10x = bx + d0x * r2; val p10y = by + d0y * r2; val p10z = bz + d0z * r2
            val p11x = bx + d1x * r2; val p11y = by + d1y * r2; val p11z = bz + d1z * r2
            val u0 = i.toFloat() / segs; val u1 = (i + 1).toFloat() / segs
            v.vertex(p00x, p00y, p00z, n0x, n0y, n0z, u0, 0f, r, g, b)
            v.vertex(p10x, p10y, p10z, n0x, n0y, n0z, u0, 1f, r, g, b)
            v.vertex(p11x, p11y, p11z, n1x, n1y, n1z, u1, 1f, r, g, b)
            v.vertex(p00x, p00y, p00z, n0x, n0y, n0z, u0, 0f, r, g, b)
            v.vertex(p11x, p11y, p11z, n1x, n1y, n1z, u1, 1f, r, g, b)
            v.vertex(p01x, p01y, p01z, n1x, n1y, n1z, u1, 0f, r, g, b)
            if (r1 > 1e-4f) {
                v.vertex(ax, ay, az, -fx, -fy, -fz, 0.5f, 0.5f, r, g, b)
                v.vertex(p00x, p00y, p00z, -fx, -fy, -fz, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, r, g, b)
                v.vertex(p01x, p01y, p01z, -fx, -fy, -fz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, r, g, b)
            }
            if (r2 > 1e-4f) {
                v.vertex(bx, by, bz, fx, fy, fz, 0.5f, 0.5f, r, g, b)
                v.vertex(p11x, p11y, p11z, fx, fy, fz, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, r, g, b)
                v.vertex(p10x, p10y, p10z, fx, fy, fz, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, r, g, b)
            }
        }
        return this
    }

    // Torus centered at origin in XY plane, then transformed by TRS.
    fun torus(
        major: Float, minor: Float,
        radialSegs: Int, tubularSegs: Int,
        hex: Int,
        px: Float, py: Float, pz: Float,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, sz: Float = 1f,
        arc: Float = TAU,
    ): PartsBuilder {
        val m = matTRS(px, py, pz, rx, ry, rz, sx, sy, sz)
        val tmpV = buildTorus(major, minor, radialSegs, tubularSegs, arc)
        return add(tmpV, m, hex)
    }

    // Loft a smooth shell along Z spine: each section = [z, low, high, halfWidth].
    fun shell(sections: Array<FloatArray>, hex: Int, roundness: Float = 0.68f, ring: Int = 20): PartsBuilder {
        fun curve(t: Float) = sign(t) * abs(t).pow(roundness)
        val pos = Array(sections.size * ring) { FloatArray(3) }
        val uvs = Array(sections.size * ring) { FloatArray(2) }
        val nrms = Array(sections.size * ring) { FloatArray(3) }
        for (j in sections.indices) {
            val sec = sections[j]
            val z = sec[0]; val low = sec[1]; val high = sec[2]; val w = sec[3]
            for (k in 0 until ring) {
                val a = TAU * k / ring
                val idx = j * ring + k
                pos[idx][0] = w * curve(cos(a))
                pos[idx][1] = (low + high + (high - low) * curve(sin(a))) * 0.5f
                pos[idx][2] = z
                uvs[idx][0] = k.toFloat() / ring
                uvs[idx][1] = j.toFloat() / (sections.size - 1)
            }
        }
        val tris = ArrayList<IntArray>()
        for (j in 1 until sections.size) {
            for (k in 0 until ring) {
                val i = j * ring + k
                val next = j * ring + (k + 1) % ring
                tris.add(intArrayOf(i - ring, next - ring, i))
                tris.add(intArrayOf(i, next - ring, next))
            }
        }
        for (t in tris) {
            val a = pos[t[0]]; val b = pos[t[1]]; val c = pos[t[2]]
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            for (idx in t) { nrms[idx][0] += nx; nrms[idx][1] += ny; nrms[idx][2] += nz }
        }
        for (n in nrms) {
            val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
            if (l > 1e-6f) { n[0] /= l; n[1] /= l; n[2] /= l } else { n[1] = 1f }
        }
        for (t in tris) {
            for (idx in t) {
                v.vertex(pos[idx][0], pos[idx][1], pos[idx][2], nrms[idx][0], nrms[idx][1], nrms[idx][2], uvs[idx][0], uvs[idx][1], hex)
            }
        }
        // End caps (flat shaded)
        val back = (sections.size - 1) * ring
        for (k in 2 until ring) {
            val a = pos[0]; val b = pos[k]; val c = pos[k - 1]
            v.triFlat(a[0], a[1], a[2], uvs[0][0], uvs[0][1], b[0], b[1], b[2], uvs[k][0], uvs[k][1], c[0], c[1], c[2], uvs[k - 1][0], uvs[k - 1][1], hex)
            val d = pos[back]; val e = pos[back + k - 1]; val f = pos[back + k]
            v.triFlat(d[0], d[1], d[2], uvs[back][0], uvs[back][1], e[0], e[1], e[2], uvs[back + k - 1][0], uvs[back + k - 1][1], f[0], f[1], f[2], uvs[back + k][0], uvs[back + k][1], hex)
        }
        return this
    }

    // Extrude a 2D fairing polygon in (z, y) along X at `side * distance` with thickness `depth`.
    // Mirrors Web's cowl() in bodywork.ts, including meter-space livery UVs when `printed = true`.
    fun cowl(side: Float, distance: Float, depth: Float, path: Array<FloatArray>, hex: Int, printed: Boolean = false): PartsBuilder {
        val n = path.size
        val cx = path.sumOf { it[0].toDouble() }.toFloat() / n
        val cy = path.sumOf { it[1].toDouble() }.toFloat() / n
        val x0 = side * distance - depth * 0.5f
        val x1 = side * distance + depth * 0.5f
        fun uvFor(z: Float, y: Float): Pair<Float, Float> {
            return if (printed) {
                val u = (z + 0.88f) / 1.024f
                val vv = (1.2f - y) / 1.536f
                // Image v=0 is top in OpenGL bitmap upload; map to match Web's Canvas flipY=true!
                val webV = (if (side < 0f) 1f else 0.5f) - vv
                u to (1f - webV)
            } else z to y
        }
        val fanOk = isConvex(path)
        val tris = if (fanOk) {
            (0 until n).map { intArrayOf(-1, it, (it + 1) % n) }
        } else {
            earClip(path)
        }
        // Determine winding so cap normals point +X / -X properly
        fun pt(idx: Int) = if (idx < 0) floatArrayOf(cx, cy) else path[idx]
        var area = 0f
        for (i in 0 until n) {
            val a = path[i]; val b = path[(i + 1) % n]
            area += a[0] * b[1] - b[0] * a[1]
        }
        val ccw = area > 0f
        for (t in tris) {
            val p0 = pt(t[0]); val p1 = pt(if (ccw) t[2] else t[1]); val p2 = pt(if (ccw) t[1] else t[2])
            val u0 = uvFor(p0[0], p0[1]); val u1 = uvFor(p1[0], p1[1]); val u2 = uvFor(p2[0], p2[1])
            // +X face
            v.vertex(x1, p0[1], p0[0], 1f, 0f, 0f, u0.first, u0.second, hex)
            v.vertex(x1, p1[1], p1[0], 1f, 0f, 0f, u1.first, u1.second, hex)
            v.vertex(x1, p2[1], p2[0], 1f, 0f, 0f, u2.first, u2.second, hex)
            // -X face
            v.vertex(x0, p0[1], p0[0], -1f, 0f, 0f, u0.first, u0.second, hex)
            v.vertex(x0, p2[1], p2[0], -1f, 0f, 0f, u2.first, u2.second, hex)
            v.vertex(x0, p1[1], p1[0], -1f, 0f, 0f, u1.first, u1.second, hex)
        }
        // Rim edges
        for (i in 0 until n) {
            val a = path[if (ccw) i else (i + 1) % n]
            val b = path[if (ccw) (i + 1) % n else i]
            val ua = uvFor(a[0], a[1]); val ub = uvFor(b[0], b[1])
            v.quadFlat(
                x0, a[1], a[0], ua.first, ua.second,
                x1, a[1], a[0], ua.first, ua.second,
                x1, b[1], b[0], ub.first, ub.second,
                x0, b[1], b[0], ub.first, ub.second,
                hex,
            )
        }
        return this
    }

    fun build(): StaticMesh = StaticMesh(v.toBuffer(), v.vertexCount)
}

private fun isConvex(path: Array<FloatArray>): Boolean {
    var sign = 0f
    for (i in path.indices) {
        val a = path[i]; val b = path[(i + 1) % path.size]; val c = path[(i + 2) % path.size]
        val cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
        if (abs(cross) > 1e-5f) {
            if (sign == 0f) sign = cross else if (sign * cross < 0f) return false
        }
    }
    return true
}

private fun earClip(poly: Array<FloatArray>): List<IntArray> {
    val idx = poly.indices.toMutableList()
    var area = 0f
    for (i in poly.indices) {
        val a = poly[i]; val b = poly[(i + 1) % poly.size]
        area += a[0] * b[1] - b[0] * a[1]
    }
    if (area < 0f) idx.reverse()
    val out = ArrayList<IntArray>()
    fun cross(a: FloatArray, b: FloatArray, c: FloatArray) =
        (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    fun inside(p: FloatArray, a: FloatArray, b: FloatArray, c: FloatArray) =
        cross(a, b, p) >= 0f && cross(b, c, p) >= 0f && cross(c, a, p) >= 0f
    var guard = 0
    while (idx.size > 3 && guard++ < 256) {
        var clipped = false
        for (i in idx.indices) {
            val i0 = idx[(i + idx.size - 1) % idx.size]
            val i1 = idx[i]
            val i2 = idx[(i + 1) % idx.size]
            val a = poly[i0]; val b = poly[i1]; val c = poly[i2]
            if (cross(a, b, c) <= 1e-6f) continue
            var anyIn = false
            for (k in idx) {
                if (k == i0 || k == i1 || k == i2) continue
                if (inside(poly[k], a, b, c)) { anyIn = true; break }
            }
            if (!anyIn) {
                out.add(intArrayOf(i0, i1, i2))
                idx.removeAt(i)
                clipped = true
                break
            }
        }
        if (!clipped) break
    }
    if (idx.size == 3) out.add(intArrayOf(idx[0], idx[1], idx[2]))
    return out
}

internal fun buildTorus(major: Float, minor: Float, radialSegs: Int, tubularSegs: Int, arc: Float = TAU): VertexData {
    val v = VertexData(radialSegs * tubularSegs * 6)
    for (j in 0 until tubularSegs) {
        val u0 = arc * j / tubularSegs
        val u1 = arc * (j + 1) / tubularSegs
        val cu0 = cos(u0); val su0 = sin(u0)
        val cu1 = cos(u1); val su1 = sin(u1)
        for (i in 0 until radialSegs) {
            val v0 = TAU * i / radialSegs
            val v1 = TAU * (i + 1) / radialSegs
            fun putPt(cu: Float, su: Float, vv: Float, tu: Float, tv: Float) {
                val cv = cos(vv); val sv = sin(vv)
                val x = (major + minor * cv) * cu
                val y = (major + minor * cv) * su
                val z = minor * sv
                v.vertex(x, y, z, cv * cu, cv * su, sv, tu, tv, 0xFFFFFF)
            }
            val tu0 = j.toFloat() / tubularSegs; val tu1 = (j + 1).toFloat() / tubularSegs
            val tv0 = i.toFloat() / radialSegs; val tv1 = (i + 1).toFloat() / radialSegs
            putPt(cu0, su0, v0, tu0, tv0)
            putPt(cu1, su1, v0, tu1, tv0)
            putPt(cu1, su1, v1, tu1, tv1)
            putPt(cu0, su0, v0, tu0, tv0)
            putPt(cu1, su1, v1, tu1, tv1)
            putPt(cu0, su0, v1, tu0, tv1)
        }
    }
    return v
}

internal fun buildBox(): VertexData {
    val v = VertexData(36)
    val faces = arrayOf(
        // nx, ny, nz, 4 corners CCW when looking from outside
        floatArrayOf(0f, 0f, 1f, -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f),
        floatArrayOf(0f, 0f, -1f, 0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f),
        floatArrayOf(1f, 0f, 0f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, 0.5f, 0.5f),
        floatArrayOf(-1f, 0f, 0f, -0.5f, -0.5f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f, -0.5f),
        floatArrayOf(0f, 1f, 0f, -0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f),
        floatArrayOf(0f, -1f, 0f, -0.5f, -0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f),
    )
    for (f in faces) {
        val nx = f[0]; val ny = f[1]; val nz = f[2]
        val order = intArrayOf(0, 1, 2, 0, 2, 3)
        val us = floatArrayOf(0f, 1f, 1f, 0f)
        val vs = floatArrayOf(1f, 1f, 0f, 0f)
        for (c in order) {
            v.vertex(f[3 + c * 3], f[4 + c * 3], f[5 + c * 3], nx, ny, nz, us[c], vs[c], 0xFFFFFF)
        }
    }
    return v
}

internal fun buildSphere(slices: Int, rings: Int): VertexData {
    val v = VertexData(slices * rings * 6)
    val order = intArrayOf(0, 1, 3, 0, 3, 2)
    for (a in 0 until slices) for (b in 0 until rings) for (c in order) {
        val u = (a + c % 2).toFloat() / slices
        val vv = (b + c / 2).toFloat() / rings
        val phi = (u - 0.5f) * TAU
        val theta = (0.5f - vv) * PI.toFloat()
        val x = sin(phi) * cos(theta)
        val y = sin(theta)
        val z = -cos(phi) * cos(theta)
        v.vertex(x, y, z, x, y, z, u, vv, 0xFFFFFF)
    }
    return v
}

internal fun buildOctahedron(): VertexData {
    val v = VertexData(24)
    val p = arrayOf(
        floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f),
        floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f),
        floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f),
    )
    val idx = arrayOf(
        intArrayOf(0, 4, 2), intArrayOf(0, 2, 5), intArrayOf(0, 5, 3), intArrayOf(0, 3, 4),
        intArrayOf(1, 2, 4), intArrayOf(1, 5, 2), intArrayOf(1, 3, 5), intArrayOf(1, 4, 3),
    )
    for (t in idx) {
        val a = p[t[0]]; val b = p[t[1]]; val c = p[t[2]]
        v.triFlat(a[0], a[1], a[2], 0.5f, 0f, b[0], b[1], b[2], 0f, 1f, c[0], c[1], c[2], 1f, 1f, 0xFFFFFF)
    }
    return v
}

// Regular dodecahedron (radius ~1), flat-shaded — matches Three.js DodecahedronGeometry!
internal fun buildDodecahedron(): VertexData {
    val v = VertexData(108)
    val t = (1f + sqrt(5f)) * 0.5f
    val r = 1f / t
    val raw = arrayOf(
        floatArrayOf(-1f, -1f, -1f), floatArrayOf(-1f, -1f, 1f),
        floatArrayOf(-1f, 1f, -1f), floatArrayOf(-1f, 1f, 1f),
        floatArrayOf(1f, -1f, -1f), floatArrayOf(1f, -1f, 1f),
        floatArrayOf(1f, 1f, -1f), floatArrayOf(1f, 1f, 1f),
        floatArrayOf(0f, -r, -t), floatArrayOf(0f, -r, t),
        floatArrayOf(0f, r, -t), floatArrayOf(0f, r, t),
        floatArrayOf(-r, -t, 0f), floatArrayOf(-r, t, 0f),
        floatArrayOf(r, -t, 0f), floatArrayOf(r, t, 0f),
        floatArrayOf(-t, 0f, -r), floatArrayOf(t, 0f, -r),
        floatArrayOf(-t, 0f, r), floatArrayOf(t, 0f, r),
    ).map {
        val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2])
        floatArrayOf(it[0] / l, it[1] / l, it[2] / l)
    }
    val faces = arrayOf(
        intArrayOf(3, 11, 7, 15, 13), intArrayOf(7, 19, 17, 6, 15),
        intArrayOf(17, 4, 8, 10, 6), intArrayOf(8, 0, 16, 2, 10),
        intArrayOf(0, 12, 1, 18, 16), intArrayOf(6, 10, 2, 13, 15),
        intArrayOf(2, 16, 18, 3, 13), intArrayOf(18, 1, 9, 11, 3),
        intArrayOf(4, 14, 12, 0, 8), intArrayOf(11, 9, 5, 19, 7),
        intArrayOf(19, 5, 14, 4, 17), intArrayOf(1, 12, 14, 5, 9),
    )
    for (f in faces) {
        val c = FloatArray(3)
        for (i in f) { c[0] += raw[i][0]; c[1] += raw[i][1]; c[2] += raw[i][2] }
        val a = raw[f[0]]
        val b = raw[f[1]]
        val d = raw[f[2]]
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = d[0] - a[0]; val vy = d[1] - a[1]; val vz = d[2] - a[2]
        val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
        val flip = nx * c[0] + ny * c[1] + nz * c[2] < 0f
        for (k in 1..3) {
            val i0 = f[0]
            val i1 = f[if (flip) k + 1 else k]
            val i2 = f[if (flip) k else k + 1]
            v.triFlat(
                raw[i0][0], raw[i0][1], raw[i0][2], 0.5f, 0f,
                raw[i1][0], raw[i1][1], raw[i1][2], 0f, 1f,
                raw[i2][0], raw[i2][1], raw[i2][2], 1f, 1f,
                0xFFFFFF,
            )
        }
    }
    return v
}

internal fun buildPlaneQuad(w: Float = 1f, h: Float = 1f): VertexData {
    val v = VertexData(6)
    val hw = w * 0.5f; val hh = h * 0.5f
    v.vertex(-hw, -hh, 0f, 0f, 0f, 1f, 0f, 1f, 0xFFFFFF)
    v.vertex(hw, -hh, 0f, 0f, 0f, 1f, 1f, 1f, 0xFFFFFF)
    v.vertex(hw, hh, 0f, 0f, 0f, 1f, 1f, 0f, 0xFFFFFF)
    v.vertex(-hw, -hh, 0f, 0f, 0f, 1f, 0f, 1f, 0xFFFFFF)
    v.vertex(hw, hh, 0f, 0f, 0f, 1f, 1f, 0f, 0xFFFFFF)
    v.vertex(-hw, hh, 0f, 0f, 0f, 1f, 0f, 0f, 0xFFFFFF)
    return v
}

internal fun buildDisc(segs: Int = 16, yPlane: Boolean = true): VertexData {
    val v = VertexData(segs * 3)
    for (i in 0 until segs) {
        val a0 = TAU * i / segs
        val a1 = TAU * (i + 1) / segs
        if (yPlane) {
            v.vertex(0f, 0f, 0f, 0f, 1f, 0f, 0.5f, 0.5f, 0xFFFFFF)
            v.vertex(cos(a1), 0f, -sin(a1), 0f, 1f, 0f, 0.5f + cos(a1) * 0.5f, 0.5f - sin(a1) * 0.5f, 0xFFFFFF)
            v.vertex(cos(a0), 0f, -sin(a0), 0f, 1f, 0f, 0.5f + cos(a0) * 0.5f, 0.5f - sin(a0) * 0.5f, 0xFFFFFF)
        } else {
            v.vertex(0f, 0f, 0f, 0f, 0f, 1f, 0.5f, 0.5f, 0xFFFFFF)
            v.vertex(cos(a0), sin(a0), 0f, 0f, 0f, 1f, 0.5f + cos(a0) * 0.5f, 0.5f + sin(a0) * 0.5f, 0xFFFFFF)
            v.vertex(cos(a1), sin(a1), 0f, 0f, 0f, 1f, 0.5f + cos(a1) * 0.5f, 0.5f + sin(a1) * 0.5f, 0xFFFFFF)
        }
    }
    return v
}

internal fun buildRingXZ(inner: Float, outer: Float, segs: Int = 64): VertexData {
    val v = VertexData(segs * 6)
    for (i in 0 until segs) {
        val a0 = TAU * i / segs
        val a1 = TAU * (i + 1) / segs
        val c0 = cos(a0); val s0 = sin(a0)
        val c1 = cos(a1); val s1 = sin(a1)
        v.vertex(c0 * inner, 0f, s0 * inner, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        v.vertex(c0 * outer, 0f, s0 * outer, 0f, 1f, 0f, 1f, 0f, 0xFFFFFF)
        v.vertex(c1 * outer, 0f, s1 * outer, 0f, 1f, 0f, 1f, 1f, 0xFFFFFF)
        v.vertex(c0 * inner, 0f, s0 * inner, 0f, 1f, 0f, 0f, 0f, 0xFFFFFF)
        v.vertex(c1 * outer, 0f, s1 * outer, 0f, 1f, 0f, 1f, 1f, 0xFFFFFF)
        v.vertex(c1 * inner, 0f, s1 * inner, 0f, 1f, 0f, 0f, 1f, 0xFFFFFF)
    }
    return v
}

internal val UNIT_BOX by lazy { buildBox() }
internal val UNIT_SPHERE_LO by lazy { buildSphere(12, 8) }
internal val UNIT_SPHERE_HI by lazy { buildSphere(24, 16) }
internal val UNIT_OCTA by lazy { buildOctahedron() }
internal val UNIT_DODECA by lazy { buildDodecahedron() }

// Reusable GPU mesh with dynamic instancing buffer.
// Instance layout: 4 vec4s (64 bytes):
//   col0 = (m00, m01, m02, tintR)
//   col1 = (m10, m11, m12, tintG)
//   col2 = (m20, m21, m22, tintB)
//   col3 = (m30, m31, m32, alpha)
internal class GpuMesh(data: FloatBuffer, val vertexCount: Int, static: Boolean = true) {
    private val ids = IntArray(2)
    private var instBuf = floatBuf(16 * 16)
    var instanceCount = 0
        private set

    init {
        glGenBuffers(2, ids, 0)
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glBufferData(GL_ARRAY_BUFFER, vertexCount * VERTS_STRIDE_BYTES, data, if (static) GL_STATIC_DRAW else GL_DYNAMIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun upload(data: FloatBuffer, newCount: Int) {
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glBufferData(GL_ARRAY_BUFFER, newCount * VERTS_STRIDE_BYTES, data, GL_DYNAMIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun updateSubData(data: FloatBuffer, floatCount: Int) {
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glBufferSubData(GL_ARRAY_BUFFER, 0, floatCount * 4, data)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun queue(model: FloatArray, hex: Int = 0xFFFFFF, alpha: Float = 1f) {
        queueRgb(
            model,
            (hex shr 16 and 255) / 255f,
            (hex shr 8 and 255) / 255f,
            (hex and 255) / 255f,
            alpha,
        )
    }

    fun queueRgb(model: FloatArray, r: Float, g: Float, b: Float, alpha: Float = 1f) {
        if (instBuf.remaining() < 16) {
            instBuf.flip()
            val grown = floatBuf(instBuf.capacity() * 2)
            grown.put(instBuf)
            instBuf = grown
        }
        instBuf.put(model[0]).put(model[1]).put(model[2]).put(r)
        instBuf.put(model[4]).put(model[5]).put(model[6]).put(g)
        instBuf.put(model[8]).put(model[9]).put(model[10]).put(b)
        instBuf.put(model[12]).put(model[13]).put(model[14]).put(alpha)
        instanceCount++
    }

    fun clearQueue() {
        instBuf.clear()
        instanceCount = 0
    }

    fun drawQueued(instanced: Boolean, first: Int = 0, count: Int = vertexCount) {
        val total = instanceCount
        if (total == 0 || count <= 0) {
            clearQueue()
            return
        }
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
        glEnableVertexAttribArray(2)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
        glEnableVertexAttribArray(3)
        glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
        instBuf.flip()
        if (instanced && total > 1) {
            glBindBuffer(GL_ARRAY_BUFFER, ids[1])
            glBufferData(GL_ARRAY_BUFFER, total * 64, instBuf, GL_STREAM_DRAW)
            for (i in 0..3) {
                glEnableVertexAttribArray(4 + i)
                glVertexAttribPointer(4 + i, 4, GL_FLOAT, false, 64, i * 16)
                GLES30.glVertexAttribDivisor(4 + i, 1)
            }
            GLES30.glDrawArraysInstanced(GL_TRIANGLES, first, count, total)
            for (i in 0..3) {
                glDisableVertexAttribArray(4 + i)
                GLES30.glVertexAttribDivisor(4 + i, 0)
            }
        } else {
            for (j in 0 until total) {
                for (i in 0..3) {
                    instBuf.position(j * 16 + i * 4)
                    glVertexAttrib4fv(4 + i, instBuf)
                }
                glDrawArrays(GL_TRIANGLES, first, count)
            }
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        clearQueue()
    }

    // Draw directly with a single model matrix (avoids queue overhead for unique objects like player bike).
    fun drawSingle(model: FloatArray, r: Float = 1f, g: Float = 1f, b: Float = 1f, alpha: Float = 1f, first: Int = 0, count: Int = vertexCount) {
        if (count <= 0) return
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
        glEnableVertexAttribArray(2)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
        glEnableVertexAttribArray(3)
        glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
        glDisableVertexAttribArray(4)
        glDisableVertexAttribArray(5)
        glDisableVertexAttribArray(6)
        glDisableVertexAttribArray(7)
        glVertexAttrib4f(4, model[0], model[1], model[2], r)
        glVertexAttrib4f(5, model[4], model[5], model[6], g)
        glVertexAttrib4f(6, model[8], model[9], model[10], b)
        glVertexAttrib4f(7, model[12], model[13], model[14], alpha)
        glDrawArrays(GL_TRIANGLES, first, count)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun dispose() {
        glDeleteBuffers(2, ids, 0)
    }
}

// A lightweight batch of pre-baked static instance matrices for scenery (palms, towers, lamps, rings, etc.)
internal class StaticBatch(val mesh: GpuMesh, private val maxCount: Int) {
    private val raw = FloatArray(maxCount * 16)
    private var count = 0

    fun add(model: FloatArray, hex: Int = 0xFFFFFF, alpha: Float = 1f) {
        if (count >= maxCount) return
        val o = count * 16
        raw[o] = model[0]; raw[o + 1] = model[1]; raw[o + 2] = model[2]; raw[o + 3] = (hex shr 16 and 255) / 255f
        raw[o + 4] = model[4]; raw[o + 5] = model[5]; raw[o + 6] = model[6]; raw[o + 7] = (hex shr 8 and 255) / 255f
        raw[o + 8] = model[8]; raw[o + 9] = model[9]; raw[o + 10] = model[10]; raw[o + 11] = (hex and 255) / 255f
        raw[o + 12] = model[12]; raw[o + 13] = model[13]; raw[o + 14] = model[14]; raw[o + 15] = alpha
        count++
    }

    fun clear() { count = 0 }

    fun flushToMesh() {
        for (i in 0 until count) {
            val o = i * 16
            var r = raw[o + 3]; var g = raw[o + 7]; var b = raw[o + 11]; val a = raw[o + 15]
            tmpMat[0] = raw[o]; tmpMat[1] = raw[o + 1]; tmpMat[2] = raw[o + 2]
            tmpMat[4] = raw[o + 4]; tmpMat[5] = raw[o + 5]; tmpMat[6] = raw[o + 6]
            tmpMat[8] = raw[o + 8]; tmpMat[9] = raw[o + 9]; tmpMat[10] = raw[o + 10]
            tmpMat[12] = raw[o + 12]; tmpMat[13] = raw[o + 13]; tmpMat[14] = raw[o + 14]
            mesh.queueRgb(tmpMat, r, g, b, a)
        }
    }

    companion object {
        private val tmpMat = FloatArray(16)
    }
}

// Fast instanced batch backed by a single FloatBuffer uploaded once when rebuilt or per frame.
internal class InstanceList(capacity: Int) {
    private var buf = floatBuf(capacity * 16)
    var count = 0
        private set
    private val vbo = IntArray(1)
    private var uploaded = false

    fun clear() {
        buf.clear()
        count = 0
        uploaded = false
    }

    fun add(model: FloatArray, r: Float = 1f, g: Float = 1f, b: Float = 1f, a: Float = 1f) {
        if (buf.remaining() < 16) {
            buf.flip()
            val grown = floatBuf(buf.capacity() * 2)
            grown.put(buf)
            buf = grown
        }
        buf.put(model[0]).put(model[1]).put(model[2]).put(r)
        buf.put(model[4]).put(model[5]).put(model[6]).put(g)
        buf.put(model[8]).put(model[9]).put(model[10]).put(b)
        buf.put(model[12]).put(model[13]).put(model[14]).put(a)
        count++
        uploaded = false
    }

    fun addHex(model: FloatArray, hex: Int, a: Float = 1f) = add(
        model,
        (hex shr 16 and 255) / 255f,
        (hex shr 8 and 255) / 255f,
        (hex and 255) / 255f,
        a,
    )

    fun draw(meshVbo: Int, vertexCount: Int, instanced: Boolean, first: Int = 0, drawCount: Int = vertexCount) {
        if (count == 0 || drawCount <= 0) return
        // Only allocate on the drawing thread. Singletons and ES 2 use constant
        // attributes directly from buf, also safe if buffer creation fails.
        val batch = instanced && count > 1
        if (batch && vbo[0] == 0) glGenBuffers(1, vbo, 0)
        val useVbo = batch && vbo[0] != 0
        if (useVbo && !uploaded) {
            buf.flip()
            glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
            glBufferData(GL_ARRAY_BUFFER, count * 64, buf, GL_DYNAMIC_DRAW)
            buf.position(count * 16)
            buf.limit(buf.capacity())
            uploaded = true
        }
        glBindBuffer(GL_ARRAY_BUFFER, meshVbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
        glEnableVertexAttribArray(2)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
        glEnableVertexAttribArray(3)
        glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
        if (useVbo) {
            glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
            for (i in 0..3) {
                glEnableVertexAttribArray(4 + i)
                glVertexAttribPointer(4 + i, 4, GL_FLOAT, false, 64, i * 16)
                GLES30.glVertexAttribDivisor(4 + i, 1)
            }
            GLES30.glDrawArraysInstanced(GL_TRIANGLES, first, drawCount, count)
            for (i in 0..3) {
                glDisableVertexAttribArray(4 + i)
                GLES30.glVertexAttribDivisor(4 + i, 0)
            }
        } else {
            val savedPos = buf.position()
            for (j in 0 until count) {
                for (i in 0..3) {
                    buf.position(j * 16 + i * 4)
                    glVertexAttrib4fv(4 + i, buf)
                }
                glDrawArrays(GL_TRIANGLES, first, drawCount)
            }
            buf.position(savedPos)
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun dispose() {
        if (vbo[0] != 0) glDeleteBuffers(1, vbo, 0)
        vbo[0] = 0
        uploaded = false
    }
}

internal class StaticMesh(data: FloatBuffer, val vertexCount: Int) {
    val vbo: Int = IntArray(1).also {
        glGenBuffers(1, it, 0)
        glBindBuffer(GL_ARRAY_BUFFER, it[0])
        glBufferData(GL_ARRAY_BUFFER, vertexCount * VERTS_STRIDE_BYTES, data, GL_STATIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }[0]

    fun drawSingle(model: FloatArray, r: Float = 1f, g: Float = 1f, b: Float = 1f, a: Float = 1f, first: Int = 0, count: Int = vertexCount) {
        if (count <= 0) return
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
        glEnableVertexAttribArray(2)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
        glEnableVertexAttribArray(3)
        glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
        glDisableVertexAttribArray(4)
        glDisableVertexAttribArray(5)
        glDisableVertexAttribArray(6)
        glDisableVertexAttribArray(7)
        glVertexAttrib4f(4, model[0], model[1], model[2], r)
        glVertexAttrib4f(5, model[4], model[5], model[6], g)
        glVertexAttrib4f(6, model[8], model[9], model[10], b)
        glVertexAttrib4f(7, model[12], model[13], model[14], a)
        glDrawArrays(GL_TRIANGLES, first, count)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun dispose() = glDeleteBuffers(1, intArrayOf(vbo), 0)
}

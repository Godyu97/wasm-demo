package dev.wasmdemo.lab

import android.opengl.GLES20.*
import android.opengl.Matrix
import java.nio.FloatBuffer
import kotlin.math.*

// Mirrors Web's chase.ts: curvature lookahead pan, lean banking, speed/nitro FOV surge,
// boost burst punch, landing squash, collision recoil shake, countdown 3/4 sweep & podium orbit.
internal class ChaseCamera {
    private var bank = 0f
    private var pan = 0f
    private var lag = 0f
    private var drive = 0f
    private var boost = 0f
    private var launch = 0f
    private var kick = 0f
    private var side = 0f
    private var age = 0f
    private var landing = 0f
    private var flightPeak = 0f
    private var crash = 0f

    var eyeX = 0f; var eyeY = 2f; var eyeZ = -5f
    var tgtX = 0f; var tgtY = 0f; var tgtZ = 10f
    var fov = 64f
    var camBank = 0f
    var lensSpeed = 0f
    var lensNitro = 0f
    var lensBurst = 0f
    var lensImpact = 0f
    var lensImpactSide = 0f
    var lensTravel = 0f
    var focusX = 0.5f; var focusY = 0.56f

    fun reset() {
        bank = 0f; pan = 0f; lag = 0f; drive = 0f; boost = 0f; launch = 0f
        kick = 0f; side = 0f; age = 0f; landing = 0f; flightPeak = 0f; crash = 0f
        lensSpeed = 0f; lensNitro = 0f; lensBurst = 0f; lensImpact = 0f; lensTravel = 0f
    }

    private fun damp(a: Float, b: Float, lambda: Float, dt: Float) =
        a + (b - a) * (1f - exp(-lambda * dt))

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // Returns landing touchdown strength (>0 when touching down from a jump).
    fun update(
        road: Road,
        s: Float,
        v: Float,
        offset: Float,
        lean: Float,
        y: Float,
        wrecked: Boolean,
        throttleBoost: Boolean,
        events: Int,
        hitSide: Float,
        hitPower: Float,
        countdown: Float,
        aspect: Float,
        dt: Float,
        time: Float,
    ): Float {
        val flight = max(0f, y - road.sample(s, 1))
        val portrait = max(0f, 1.3f - aspect)
        val pace = smoothstep(9f, 81f, v)
        val boostTarget = if (throttleBoost && !wrecked) 1f else 0f
        drive = damp(drive, pace, 6f, dt)
        crash = damp(crash, if (wrecked) 1f else 0f, 6f, dt)
        if (events and 512 != 0) launch = 1f - boost
        boost = damp(boost, boostTarget, if (throttleBoost) 14f else 6f, dt)
        launch *= exp(-dt * 5.6f)
        val punch = launch * smoothstep(0f, 0.65f, boost)

        age += dt
        if (hitPower > 0f && hitPower >= kick * exp(-age * 8.8f)) {
            age = 0f; kick = hitPower; side = hitSide
        }
        val shock = kick * exp(-age * 8.8f)
        val jolt = cos(age * 38f)

        landing *= exp(-dt * 10f)
        if (flight > 0.1f) flightPeak = max(flight, flightPeak)
        val touchdown = if (flightPeak > 0f && flight < 0.005f) min(1f, sqrt(flightPeak / 2f)) else 0f
        if (touchdown > 0f) {
            landing = touchdown
            flightPeak = 0f
        }

        val preview = 7f + v * 0.21f
        val curve = 0.6f * road.sample(s + preview, 6) + 0.4f * road.sample(s + preview * 1.8f, 6)
        val turn = (curve * v * v / 44f).coerceIn(-1f, 1f)
        pan = damp(pan, turn, 9f, dt)
        bank = damp(bank, (lean * 0.18f - turn * 0.076f).coerceIn(-0.21f, 0.21f), 5.6f, dt)
        lag = damp(lag, offset, 9f, dt)

        val arc = 1f - crash
        val sway = ((lag - offset) * 0.54f - lean * 0.54f + pan * 0.42f).coerceIn(-0.92f, 0.92f)
        val x = (offset + sway * arc + shock * side * jolt * 0.34f).coerceIn(-road.width, road.width)
        val distance = 4.76f - drive * 0.53f + boost * 0.32f + punch * 0.54f + portrait * 1.36f + crash * 2.3f - shock * 0.26f * jolt
        val bounce = sin(time * 37f) * 0.008f + sin(time * 62f) * 0.005f
        val height = 2.19f - 0.41f * drive - 0.16f * boost + portrait * 0.16f + crash * 0.83f + bounce * (drive + boost) - shock * sin(age * 56f) * 0.17f - landing * 0.28f

        var ex = road.x(s - distance, x)
        var ey = road.sample(s - distance, 1) + height + flight * 0.9f
        var ez = road.z(s - distance, x)
        val aim = offset * 0.89f + arc * (pan * 1.6f - lean * 0.68f)
        var tx = road.x(s + 11f + v * 0.09f, aim)
        var ty = road.sample(s + 11f + v * 0.09f, 1) - 0.23f + flight * 0.68f + crash * 0.5f
        var tz = road.z(s + 11f + v * 0.09f, aim)
        var f = 60f + 5f * drive + 6.5f * boost + 6.5f * punch + portrait * 9f - shock * 5f - crash * 4f

        if (countdown > 0f) {
            val blend = smoothstep(0.45f, 3f, countdown)
            val ang = blend * 1.27f
            val dx = road.x(-3.85f * cos(ang), -3.85f * sin(ang))
            val dy = road.sample(-3.85f * cos(ang), 1) + 1.11f
            val dz = road.z(-3.85f * cos(ang), -3.85f * sin(ang))
            ex += (dx - ex) * blend
            ey += (dy - ey) * blend
            ez += (dz - ez) * blend
            val tBlend = 1f - (1f - blend).pow(4)
            val dtx = road.x(0.3f, 0.07f)
            val dty = road.sample(0.3f, 1) + 0.94f
            val dtz = road.z(0.3f, 0.07f)
            tx += (dtx - tx) * tBlend
            ty += (dty - ty) * tBlend
            tz += (dtz - tz) * tBlend
            f -= 15f * blend
        }
        eyeX = ex; eyeY = ey; eyeZ = ez
        tgtX = tx; tgtY = ty; tgtZ = tz
        fov = f
        camBank = arc * bank + shock * side * 0.062f * jolt
        lensSpeed = (drive + 0.27f * smoothstep(12f, 43f, v)) * (1f - crash)
        lensNitro = boost
        lensBurst = punch
        lensImpact = shock
        lensImpactSide = side
        lensTravel = s
        return touchdown
    }

    fun updateFocus(road: Road, s: Float, offset: Float, flight: Float, vp: FloatArray) {
        val px = road.x(s + 27f, offset * 0.73f)
        val py = road.sample(s + 27f, 1) + flight * 0.55f
        val pz = road.z(s + 27f, offset * 0.73f)
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, vp, 0, floatArrayOf(px, py, pz, 1f), 0)
        if (out[3] > 0.01f) {
            focusX = 0.5f + ((out[0] / out[3]) * 0.45f).coerceIn(-0.16f, 0.16f)
            focusY = 0.5f + ((out[1] / out[3]) * 0.5f).coerceIn(-0.1f, 0.16f)
        }
    }

    fun podium(road: Road, s: Float, x: Float, worldX: Float, worldY: Float, worldZ: Float, elapsed: Float, wide: Boolean, aspect: Float) {
        val sideSign = if (x < 0f) 1f else -1f
        val angle = 0.92f + 0.28f * sin(elapsed * 0.35f)
        val radius = if (wide) max(4.2f, 6.2f / aspect) else max(4.0f, 5.4f / aspect)
        eyeX = road.x(s + radius * cos(angle), x + sideSign * radius * sin(angle))
        eyeY = road.sample(s + radius * cos(angle), 1) + 1.25f
        eyeZ = road.z(s + radius * cos(angle), x + sideSign * radius * sin(angle))
        tgtX = worldX; tgtY = worldY + 0.88f; tgtZ = worldZ
        fov = if (aspect < 1f) 52f else 44f
        camBank = 0f
        lensSpeed = 0f; lensNitro = 0f; lensBurst = 0f; lensImpact = 0f
    }
}

// Dynamic exhaust wake + weapon swing arc ribbons (Web effects.ts ribbons()).
internal class RibbonTrails(private val whiteTex: Int, private val alphaTex: Int) {
    private val count = 24 // 8 riders * (2 exhaust + 1 weapon)
    private val steps = 14
    private val floatsPerRibbon = steps * 2 * VERTS_STRIDE_FLOATS
    private val verts = FloatArray(count * floatsPerRibbon)
    private val ages = FloatArray(count)
    private val anchors = Array(count) { FloatArray(3) }
    private val vbo = IntArray(1).also {
        glGenBuffers(1, it, 0)
        glBindBuffer(GL_ARRAY_BUFFER, it[0])
        glBufferData(GL_ARRAY_BUFFER, verts.size * 4, null, GL_STREAM_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }
    private val ibo: Int
    private val indexCount: Int
    private val buf = floatBuf(verts.size)

    init {
        val idx = IntArray(count * (steps - 1) * 6)
        var k = 0
        for (j in 0 until count) for (i in 1 until steps) {
            val v = (j * steps + i) * 2
            idx[k++] = v - 2; idx[k++] = v - 1; idx[k++] = v
            idx[k++] = v; idx[k++] = v - 1; idx[k++] = v + 1
        }
        indexCount = idx.size
        val sb = java.nio.ByteBuffer.allocateDirect(idx.size * 2).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
        for (v in idx) sb.put(v.toShort())
        sb.flip()
        ibo = IntArray(1).also {
            glGenBuffers(1, it, 0)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, it[0])
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, idx.size * 2, sb, GL_STATIC_DRAW)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        }[0]
    }

    fun reset() {
        ages.fill(0f)
        verts.fill(0f)
    }

    fun feed(
        j: Int,
        ox: Float, oy: Float, oz: Float,
        axX: Float, axY: Float, axZ: Float,
        width: Float,
        r: Float, g: Float, b: Float,
        on: Boolean,
        dt: Float,
        isWeapon: Boolean = false,
        anchorX: Float = 0f, anchorY: Float = 0f, anchorZ: Float = 0f,
    ) {
        if (dt <= 0f || (!on && ages[j] == 0f)) return
        val base = j * floatsPerRibbon
        if (isWeapon) {
            val dx = anchorX - anchors[j][0]; val dy = anchorY - anchors[j][1]; val dz = anchorZ - anchors[j][2]
            anchors[j][0] = anchorX; anchors[j][1] = anchorY; anchors[j][2] = anchorZ
            if (ages[j] > 0f) {
                for (k in 0 until steps * 2) {
                    val o = base + k * VERTS_STRIDE_FLOATS
                    verts[o] += dx; verts[o + 1] += dy; verts[o + 2] += dz
                }
            }
        }
        val fresh = ages[j] == 0f
        ages[j] = if (on) 1f else max(0f, ages[j] - dt * 6f)
        if (ages[j] == 0f) {
            for (k in 0 until steps * 2) {
                val o = base + k * VERTS_STRIDE_FLOATS
                verts[o + 8] = 0f; verts[o + 9] = 0f; verts[o + 10] = 0f
            }
            return
        }
        if (!fresh) {
            val row = 2 * VERTS_STRIDE_FLOATS
            System.arraycopy(verts, base, verts, base + row, row * (steps - 1))
        }
        val hw = width * 0.5f
        val fillSteps = if (fresh) steps else 1
        for (k in 0 until fillSteps) {
            for (i in 0..1) {
                val sign = if (i == 0) -1f else 1f
                val o = base + (k * 2 + i) * VERTS_STRIDE_FLOATS
                verts[o] = ox + axX * hw * sign
                verts[o + 1] = oy + axY * hw * sign
                verts[o + 2] = oz + axZ * hw * sign
                verts[o + 6] = i.toFloat()
                verts[o + 7] = 0.5f
            }
        }
        for (k in 0 until steps) {
            val o0 = base + k * 2 * VERTS_STRIDE_FLOATS
            val d = sqrt(
                (verts[o0] - ox) * (verts[o0] - ox) +
                (verts[o0 + 1] - oy) * (verts[o0 + 1] - oy) +
                (verts[o0 + 2] - oz) * (verts[o0 + 2] - oz),
            )
            val strength = if (isWeapon) 2.2f * (1f - k.toFloat() / steps) else 1.2f * max(0f, 1f - d / 4.6f)
            val a = max(0f, 1f - d / 6f) * strength * ages[j]
            for (i in 0..1) {
                val o = base + (k * 2 + i) * VERTS_STRIDE_FLOATS
                verts[o + 8] = r * a; verts[o + 9] = g * a; verts[o + 10] = b * a
                if (d > 8f) {
                    verts[o] = ox; verts[o + 1] = oy; verts[o + 2] = oz
                }
            }
        }
    }

    fun draw(shaders: ShaderLib, vp: FloatArray) {
        var anyActive = false
        for (a in ages) if (a > 0f) { anyActive = true; break }
        if (!anyActive) return
        buf.clear(); buf.put(verts); buf.flip()
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
        glBufferSubData(GL_ARRAY_BUFFER, 0, verts.size * 4, buf)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        glDepthMask(false)
        glDisable(GL_CULL_FACE)
        val sh = shaders.unlit
        sh.use()
        glUniformMatrix4fv(sh.u("uVP"), 1, false, vp, 0)
        glUniform3f(sh.u("uGain"), 1f, 1f, 1f)
        glUniform4f(sh.u("uFog"), 0f, 0f, 0f, 0f)
        glUniform1f(sh.u("uTone"), 0f)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, alphaTex)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 0)
        glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 12)
        glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTS_STRIDE_BYTES, 24)
        glEnableVertexAttribArray(3); glVertexAttribPointer(3, 3, GL_FLOAT, false, VERTS_STRIDE_BYTES, 32)
        glDisableVertexAttribArray(4); glDisableVertexAttribArray(5)
        glDisableVertexAttribArray(6); glDisableVertexAttribArray(7)
        glVertexAttrib4f(4, 1f, 0f, 0f, 1f)
        glVertexAttrib4f(5, 0f, 1f, 0f, 1f)
        glVertexAttrib4f(6, 0f, 0f, 1f, 1f)
        glVertexAttrib4f(7, 0f, 0f, 0f, 1f)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo)
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_SHORT, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun dispose() {
        glDeleteBuffers(2, intArrayOf(vbo[0], ibo), 0)
    }
}

// Instanced particle system: sparks (gravity bounce), crash chips, smoke puffs, hit flares, gas, EMP ring.
internal class ImpactFx(private val whiteTex: Int, private val smokeTex: Int, private val flareTex: Int) {
    private val capacity = 384
    private val rng = SeededRng(831)
    // Types: 0=spark, 1=chip, 2=gas, 3=smoke, 4=flash
    private val type = IntArray(capacity)
    private val px = FloatArray(capacity); private val py = FloatArray(capacity); private val pz = FloatArray(capacity)
    private val vx = FloatArray(capacity); private val vy = FloatArray(capacity); private val vz = FloatArray(capacity)
    private val cr = FloatArray(capacity); private val cg = FloatArray(capacity); private val cb = FloatArray(capacity)
    private val ttl = FloatArray(capacity); private val life = FloatArray(capacity)
    private val size = FloatArray(capacity); private val ground = FloatArray(capacity)
    private var cursor = 0
    private var wave = 0f
    private var ringX = 0f; private var ringY = 0f; private var ringZ = 0f
    private val scrape = FloatArray(8)
    private val mistRate = FloatArray(8)
    private val trailRate = FloatArray(8)

    private val octaMesh = StaticMesh(UNIT_OCTA.toBuffer(), UNIT_OCTA.vertexCount)
    private val quadMesh = StaticMesh(buildPlaneQuad(1f, 1f).toBuffer(), 6)
    private val ringMesh = StaticMesh(buildRingXZ(0.92f, 1f, 64).toBuffer(), 64 * 6)
    private val metalList = InstanceList(capacity)
    private val mistList = InstanceList(capacity)
    private val flareList = InstanceList(capacity)
    private val mat = FloatArray(16)

    fun reset() {
        ttl.fill(0f); scrape.fill(0f); mistRate.fill(0f); trailRate.fill(0f)
        wave = 0f; cursor = 0
    }

    private fun spawn(k: Int, lifeSec: Float, sz: Float, x: Float, y: Float, z: Float): Int {
        val i = cursor++ % capacity
        type[i] = k; life[i] = lifeSec; ttl[i] = lifeSec; size[i] = sz
        px[i] = x; py[i] = y; pz[i] = z
        vx[i] = 0f; vy[i] = 0f; vz[i] = 0f
        ground[i] = y - 0.5f
        return i
    }

    fun sparkBurst(ox: Float, oy: Float, oz: Float, fwdX: Float, fwdZ: Float, speed: Float, sideSign: Float, power: Float, wall: Boolean, count: Int) {
        val rightX = -fwdZ; val rightZ = fwdX
        val fl = spawn(4, 0.125f, power * 1.85f, ox, oy, oz)
        vx[fl] = fwdX * speed * 0.85f; vz[fl] = fwdZ * speed * 0.85f
        cr[fl] = 1.6f; cg[fl] = 0.65f; cb[fl] = 0.12f
        for (k in 0 until count) {
            val i = spawn(0, 0.13f + rng.next() * 0.25f, (0.018f + rng.next() * 0.025f) * (0.72f + power * 0.36f), ox, oy, oz)
            val across = if (wall) -sideSign * (1.2f + rng.next() * 11f) else (rng.next() - 0.5f) * 18f
            val back = -2f + speed * (0.45f + rng.next() * 0.45f)
            vx[i] = rightX * across + fwdX * back
            vy[i] = rng.next() * 10f - 2.2f
            vz[i] = rightZ * across + fwdZ * back
            ground[i] = oy - 0.9f
            cr[i] = 2.0f + rng.next() * 1.2f; cg[i] = 0.35f + rng.next() * 0.9f; cb[i] = rng.next() * 0.12f
        }
    }

    fun crashChips(ox: Float, oy: Float, oz: Float, fwdX: Float, fwdZ: Float, speed: Float, count: Int) {
        for (k in 0 until count) {
            val sz = 0.055f + rng.next() * 0.075f
            val i = spawn(1, 0.4f + rng.next() * 0.45f, sz, ox, oy, oz)
            val hot = rng.next() > 0.45f
            cr[i] = if (hot) 0.92f else 0.24f
            cg[i] = if (hot) 0.32f else 0.24f
            cb[i] = if (hot) 0.18f else 0.31f
            vx[i] = (rng.next() - 0.5f) * 12f + fwdX * speed * 0.55f
            vy[i] = 1.8f + rng.next() * 6f
            vz[i] = (rng.next() - 0.5f) * 12f + fwdZ * speed * 0.55f
            ground[i] = oy - 0.85f + sz
        }
    }

    fun spray(ox: Float, oy: Float, oz: Float, fwdX: Float, fwdZ: Float, speed: Float, force: Float = 0f) {
        val rightX = -fwdZ; val rightZ = fwdX
        val i = spawn(3, 0.46f, 0.72f + rng.next() * 0.48f, ox, oy, oz)
        val spread = (rng.next() - 0.5f) * (3f + force * 11f)
        val back = speed * (0.22f + force * 0.45f)
        vx[i] = rightX * spread + fwdX * back
        vy[i] = rng.next() * 1.6f
        vz[i] = rightZ * spread + fwdZ * back
        cr[i] = 0.78f; cg[i] = 0.82f; cb[i] = 0.92f
    }

    fun emitGas(ox: Float, oy: Float, oz: Float, fwdX: Float, fwdZ: Float, speed: Float) {
        val i = spawn(2, 0.06f + rng.next() * 0.03f, 0.025f + rng.next() * 0.02f, ox, oy, oz)
        vx[i] = (rng.next() - 0.5f) * 5f + fwdX * speed * 0.35f
        vy[i] = (rng.next() - 0.5f) * 3f
        vz[i] = (rng.next() - 0.5f) * 5f + fwdZ * speed * 0.35f
        cr[i] = 0.19f; cg[i] = 0.9f + rng.next() * 0.6f; cb[i] = 2.0f
    }

    fun triggerShock(x: Float, y: Float, z: Float) {
        ringX = x; ringY = y + 0.6f; ringZ = z
        wave = 0.48f
    }

    fun emitBike(id: Int, events: Int, offset: Float, lean: Float, slip: Float, speed: Float, boost: Boolean, crashed: Boolean, x: Float, y: Float, z: Float, fwdX: Float, fwdZ: Float, dt: Float, tier: Int, touchdown: Float) {
        if (touchdown > 0.3f) {
            repeat(3 + tier * 2) { spray(x, y + 0.14f, z, fwdX, fwdZ, speed, touchdown) }
            sparkBurst(x, y + 0.18f, z, fwdX, fwdZ, speed, 0f, touchdown * 0.4f, false, 6 + tier * 2)
        }
        if (events and 32 != 0) triggerShock(x, y, z)
        if (events and (2 or 4 or 1) != 0) {
            val wall = events and 4 != 0
            val crash = events and 2 != 0
            val sideSign = if (offset >= 0f) 1f else -1f
            val pwr = if (crash) 1.3f else if (wall) 0.58f + min(0.5f, speed / 115f) else 0.85f
            sparkBurst(x + sideSign * if (wall) 0.45f else 0f, y + 0.9f, z, fwdX, fwdZ, speed, sideSign, pwr, wall, (14 + tier * 6))
            if (crash) crashChips(x, y + 0.9f, z, fwdX, fwdZ, speed, 7 * (tier + 1))
            if (wall) scrape[id] = 0.16f
        } else if (events and (1024 or 2048) != 0) {
            val sideSign = if (events and 1024 != 0) -1f else 1f
            sparkBurst(x, y + 0.88f, z, fwdX, fwdZ, speed, sideSign, 0.36f, false, 8)
        }
        trailRate[id] += dt * (22f + tier * 10f)
        val samples = min(3, trailRate[id].toInt())
        trailRate[id] %= 1f
        if (scrape[id] > 0f) {
            scrape[id] -= dt
            repeat(samples * 2) {
                sparkBurst(x, y + 0.72f, z, fwdX, fwdZ, speed, if (offset >= 0f) 1f else -1f, 0.65f, true, 3)
            }
        }
        if (abs(lean) > 0.73f && slip > 0.51f) {
            repeat(samples) {
                val i = spawn(0, 0.14f, 0.022f, x, y + 0.08f, z)
                vx[i] = (rng.next() - 0.5f) * 6f - fwdX * speed * 0.4f
                vy[i] = rng.next() * 3f
                vz[i] = (rng.next() - 0.5f) * 6f - fwdZ * speed * 0.4f
                ground[i] = y + 0.04f
                cr[i] = 2.2f; cg[i] = 0.85f; cb[i] = 0.18f
            }
        }
        if (slip > 0.41f || crashed) {
            mistRate[id] += dt * (18f + tier * 6f)
            while (mistRate[id] >= 1f) {
                mistRate[id] -= 1f
                spray(x - fwdX * 0.8f, y + 0.15f, z - fwdZ * 0.8f, fwdX, fwdZ, speed)
            }
        }
        if (boost && samples > 0 && (id == 0 || tier > 0)) {
            emitGas(x - fwdX * 1.0f, y + 0.64f, z - fwdZ * 1.0f, -fwdX, -fwdZ, speed)
        }
    }

    fun stepAndDraw(shaders: ShaderLib, vp: FloatArray, viewMat: FloatArray, dt: Float, eyeX: Float, eyeY: Float, eyeZ: Float, instanced: Boolean) {
        metalList.clear(); mistList.clear(); flareList.clear()
        // Camera billboard basis from view matrix transpose
        val rx = viewMat[0]; val ry = viewMat[4]; val rz = viewMat[8]
        val ux = viewMat[1]; val uy = viewMat[5]; val uz = viewMat[9]
        val fx = viewMat[2]; val fy = viewMat[6]; val fz = viewMat[10]

        for (i in 0 until capacity) {
            if (ttl[i] <= 0f) continue
            ttl[i] -= dt
            if (ttl[i] <= 0f) continue
            val rem = ttl[i] / life[i]
            px[i] += vx[i] * dt; py[i] += vy[i] * dt; pz[i] += vz[i] * dt
            val k = type[i]
            if (k == 0 || k == 1) {
                vy[i] -= 22f * dt
                if (py[i] < ground[i] && vy[i] < 0f) {
                    py[i] = ground[i]; vy[i] *= -0.39f
                    vx[i] *= 0.84f; vy[i] *= 0.84f; vz[i] *= 0.84f
                }
            }
            val dx = px[i] - eyeX; val dy = py[i] - eyeY; val dz = pz[i] - eyeZ
            if (dx * dx + dy * dy + dz * dz < 1.5f) continue
            when (k) {
                3 -> {
                    val s = size[i] * (0.31f + 1.6f * (1f - rem))
                    mat[0] = rx * s; mat[1] = ry * s; mat[2] = rz * s; mat[3] = 0f
                    mat[4] = ux * s; mat[5] = uy * s; mat[6] = uz * s; mat[7] = 0f
                    mat[8] = fx * s; mat[9] = fy * s; mat[10] = fz * s; mat[11] = 0f
                    mat[12] = px[i]; mat[13] = py[i]; mat[14] = pz[i]; mat[15] = 1f
                    mistList.add(mat, cr[i], cg[i], cb[i], rem * 0.36f)
                }
                4 -> {
                    val sw = size[i] * (1.58f - rem * 0.4f)
                    val sh = size[i] * 0.66f
                    mat[0] = rx * sw; mat[1] = ry * sw; mat[2] = rz * sw; mat[3] = 0f
                    mat[4] = ux * sh; mat[5] = uy * sh; mat[6] = uz * sh; mat[7] = 0f
                    mat[8] = fx; mat[9] = fy; mat[10] = fz; mat[11] = 0f
                    mat[12] = px[i]; mat[13] = py[i]; mat[14] = pz[i]; mat[15] = 1f
                    flareList.add(mat, cr[i] * rem * rem, cg[i] * rem * rem, cb[i] * rem * rem, 1f)
                }
                1 -> {
                    val s = size[i] * min(1f, rem * 4f)
                    Matrix.setIdentityM(mat, 0)
                    Matrix.translateM(mat, 0, px[i], py[i], pz[i])
                    Matrix.rotateM(mat, 0, ttl[i] * 900f, 1f, 0.5f, 0.2f)
                    Matrix.scaleM(mat, 0, s, s * 0.42f, s * 1.43f)
                    metalList.add(mat, cr[i], cg[i], cb[i], 1f)
                }
                else -> {
                    val vl = sqrt(vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i]).coerceAtLeast(0.01f)
                    val stretch = min(0.38f, vl * 0.018f + 0.08f) * min(1f, rem * 2.6f)
                    val s = size[i] * min(1f, rem * 2.6f)
                    val dirX = vx[i] / vl; val dirY = vy[i] / vl; val dirZ = vz[i] / vl
                    val sx = -dirZ; val sz = dirX
                    val sl = sqrt(sx * sx + sz * sz).coerceAtLeast(0.01f)
                    val rnx = sx / sl; val rnz = sz / sl
                    val unx = dirY * rnz; val uny = dirZ * rnx - dirX * rnz; val unz = -dirY * rnx
                    mat[0] = rnx * s; mat[1] = 0f; mat[2] = rnz * s; mat[3] = 0f
                    mat[4] = unx * s; mat[5] = uny * s; mat[6] = unz * s; mat[7] = 0f
                    mat[8] = dirX * stretch; mat[9] = dirY * stretch; mat[10] = dirZ * stretch; mat[11] = 0f
                    mat[12] = px[i]; mat[13] = py[i]; mat[14] = pz[i]; mat[15] = 1f
                    metalList.add(mat, cr[i] * rem, cg[i] * rem, cb[i] * rem, 1f)
                }
            }
        }

        val sh = shaders.unlit
        sh.use()
        glUniformMatrix4fv(sh.u("uVP"), 1, false, vp, 0)
        glUniform3f(sh.u("uEye"), eyeX, eyeY, eyeZ)
        glUniform3f(sh.u("uGain"), 1f, 1f, 1f)
        glUniform4f(sh.u("uFog"), 0f, 0f, 0f, 0f)
        glUniform1f(sh.u("uTone"), 0f)
        glActiveTexture(GL_TEXTURE0)

        glDisable(GL_CULL_FACE)
        // Sparks & chips
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        metalList.draw(octaMesh.vbo, octaMesh.vertexCount, instanced)

        glDepthMask(false)
        // Smoke puffs (alpha)
        if (mistList.count > 0) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            glBindTexture(GL_TEXTURE_2D, smokeTex)
            mistList.draw(quadMesh.vbo, quadMesh.vertexCount, instanced)
        }
        // Hit flares & EMP ring (additive)
        if (flareList.count > 0 || wave > 0f) {
            glEnable(GL_BLEND)
            glBlendFunc(GL_ONE, GL_ONE)
            if (flareList.count > 0) {
                glBindTexture(GL_TEXTURE_2D, flareTex)
                flareList.draw(quadMesh.vbo, quadMesh.vertexCount, instanced)
            }
            if (wave > 0f) {
                wave = max(0f, wave - dt)
                val sc = 17f * (1f - wave / 0.48f)
                Matrix.setIdentityM(mat, 0)
                Matrix.translateM(mat, 0, ringX, ringY, ringZ)
                Matrix.scaleM(mat, 0, sc, 1f, sc)
                glBindTexture(GL_TEXTURE_2D, whiteTex)
                val a = (wave * 2f).coerceIn(0f, 1f)
                ringMesh.drawSingle(mat, 0.55f * a, 0.96f * a, 1f * a, a)
            }
        }
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun dispose() {
        octaMesh.dispose(); quadMesh.dispose(); ringMesh.dispose()
        metalList.dispose(); mistList.dispose(); flareList.dispose()
    }
}

// Exhaust flame batch + slipstream radial streaks + full-screen lens vignette/nitro/impact overlay.
internal class ScreenFx {
    private val fsQuadVbo: Int
    private val streakVbo: Int
    private val streakVertCount = 96 * 6
    private val flameQuadVbo: Int
    private val flameInst = InstanceList(16)

    init {
        val fs = floatBuf(12).apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f))
            flip()
        }
        fsQuadVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, 48, fs, GL_STATIC_DRAW)
        }[0]

        val streaks = floatBuf(streakVertCount * 3)
        val us = floatArrayOf(0f, 1f, 1f, 0f, 1f, 0f)
        val vs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f)
        for (id in 0 until 96) for (k in 0..5) {
            streaks.put(us[k]).put(vs[k]).put(id.toFloat())
        }
        streaks.flip()
        streakVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, streakVertCount * 12, streaks, GL_STATIC_DRAW)
        }[0]

        // Flame plane: width across X in [-0.28, 0.28], UV (0..1, 0..1)
        val vd = VertexData(6)
        vd.vertex(-0.28f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0xFFFFFF)
        vd.vertex(0.28f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0xFFFFFF)
        vd.vertex(0.28f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 0xFFFFFF)
        vd.vertex(-0.28f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0xFFFFFF)
        vd.vertex(0.28f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 0xFFFFFF)
        vd.vertex(-0.28f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 0xFFFFFF)
        flameQuadVbo = IntArray(1).also {
            glGenBuffers(1, it, 0); glBindBuffer(GL_ARRAY_BUFFER, it[0])
            glBufferData(GL_ARRAY_BUFFER, 6 * VERTS_STRIDE_BYTES, vd.toBuffer(), GL_STATIC_DRAW)
        }[0]
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    fun clearFlames() = flameInst.clear()

    fun addFlame(worldMat: FloatArray, length: Float) {
        val m = worldMat.copyOf()
        // Scale local +Z axis by flame length
        m[8] *= length; m[9] *= length; m[10] *= length
        flameInst.add(m, 1f, 1f, 1f, (length * 0.37f) % 1f)
    }

    fun drawFlames(shaders: ShaderLib, viewMat: FloatArray, projMat: FloatArray, instanced: Boolean) {
        if (flameInst.count == 0) return
        val sh = shaders.flame
        sh.use()
        glUniformMatrix4fv(sh.u("uView"), 1, false, viewMat, 0)
        glUniformMatrix4fv(sh.u("uProj"), 1, false, projMat, 0)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        glDepthMask(false)
        glDisable(GL_CULL_FACE)
        flameInst.draw(flameQuadVbo, 6, instanced)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun drawOverlay(shaders: ShaderLib, chase: ChaseCamera, tier: Int) {
        glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)

        // 1. Speed vignette + nitro blue side-edge glow + impact red directional flash (premultiplied)
        val l = shaders.lens
        l.use()
        glUniform1f(l.u("uSpeed"), chase.lensSpeed)
        glUniform1f(l.u("uNitro"), chase.lensNitro)
        glUniform1f(l.u("uBurst"), chase.lensBurst)
        glUniform2f(l.u("uFocus"), chase.focusX, chase.focusY)
        glUniform3f(l.u("uImpact"), chase.lensImpact, chase.lensImpactSide, 1f)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glBindBuffer(GL_ARRAY_BUFFER, fsQuadVbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0)
        for (i in 1..7) glDisableVertexAttribArray(i)
        glDrawArrays(GL_TRIANGLES, 0, 6)

        // 2. Additive radial slipstream speed lines
        if (chase.lensSpeed > 0.25f || chase.lensNitro > 0.01f || chase.lensBurst > 0.01f) {
            val st = shaders.streaks
            st.use()
            glUniform1f(st.u("uTravel"), chase.lensTravel)
            glUniform1f(st.u("uSpeed"), chase.lensSpeed)
            glUniform1f(st.u("uNitro"), chase.lensNitro)
            glUniform1f(st.u("uBurst"), chase.lensBurst)
            glUniform2f(st.u("uFocus"), chase.focusX, chase.focusY)
            glBlendFunc(GL_ONE, GL_ONE)
            glBindBuffer(GL_ARRAY_BUFFER, streakVbo)
            glEnableVertexAttribArray(0)
            glVertexAttribPointer(0, 3, GL_FLOAT, false, 12, 0)
            val lines = 42 + 18 * tier.coerceIn(0, 3)
            glDrawArrays(GL_TRIANGLES, 0, lines * 6)
        }
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glDisable(GL_BLEND)
        glDepthMask(true)
        glEnable(GL_DEPTH_TEST)
    }

    fun dispose() {
        glDeleteBuffers(3, intArrayOf(fsQuadVbo, streakVbo, flameQuadVbo), 0)
        flameInst.dispose()
    }
}

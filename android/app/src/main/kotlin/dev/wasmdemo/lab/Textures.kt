package dev.wasmdemo.lab

import android.content.res.AssetManager
import android.graphics.*
import android.graphics.Shader as GfxShader
import android.opengl.GLES20.*
import android.opengl.GLUtils
import androidx.core.graphics.createBitmap
import kotlin.math.*

internal fun blossomBitmap(): Bitmap {
    val bitmap = createBitmap(128, 128)
    val canvas = Canvas(bitmap)
    canvas.scale(0.5f, 0.5f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val rng = SeededRng(1208)
    repeat(115) {
        val a = rng.next() * 6.283f
        val r = 93f * sqrt(rng.next())
        val x = 128f + cos(a) * r
        val y = 128f + sin(a) * r
        val tint = 64f + y * .36f - rng.next() * 38f
        repeat(45) {
            val radius = rng.next() * 26f
            val angle = rng.next() * 6.283f
            val green = (228f - tint + rng.next() * 68f).toInt().coerceIn(115, 224)
            paint.color = Color.rgb(246, green, min(238, green + 26))
            canvas.drawCircle(x + radius * sin(angle), y + radius * cos(angle), 1.3f + rng.next() * 5f, paint)
        }
    }
    return bitmap
}

internal fun uploadTexture(
    bitmap: Bitmap,
    repeatX: Boolean = false,
    repeatY: Boolean = false,
    mipmap: Boolean = true,
    recycle: Boolean = true,
    maxSize: Int = 0,
    rgb565: Boolean = false,
): Int {
    var src = bitmap
    var ownsSrc = recycle
    if (maxSize > 0 && (src.width > maxSize || src.height > maxSize)) {
        val scale = maxSize.toFloat() / max(src.width, src.height)
        val nw = (src.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (src.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (scaled !== src) {
            if (ownsSrc) src.recycle()
            src = scaled
            ownsSrc = true
        }
    }
    if (rgb565 && src.config != Bitmap.Config.RGB_565) {
        val converted = src.copy(Bitmap.Config.RGB_565, false)
        if (converted != null) {
            if (ownsSrc) src.recycle()
            src = converted
            ownsSrc = true
        }
    }
    val ids = IntArray(1)
    glGenTextures(1, ids, 0)
    glBindTexture(GL_TEXTURE_2D, ids[0])
    GLUtils.texImage2D(GL_TEXTURE_2D, 0, src, 0)
    if (ownsSrc) src.recycle()
    if (mipmap) {
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    } else {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    }
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, if (repeatX) GL_REPEAT else GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, if (repeatY) GL_REPEAT else GL_CLAMP_TO_EDGE)
    return ids[0]
}

internal fun uploadRawRgba(w: Int, h: Int, pixels: ByteArray, repeat: Boolean = true): Int {
    val ids = IntArray(1)
    glGenTextures(1, ids, 0)
    glBindTexture(GL_TEXTURE_2D, ids[0])
    val buf = java.nio.ByteBuffer.allocateDirect(pixels.size).apply { put(pixels); flip() }
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, buf)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, if (repeat) GL_REPEAT else GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, if (repeat) GL_REPEAT else GL_CLAMP_TO_EDGE)
    return ids[0]
}

internal fun loadAssetBitmap(
    assets: AssetManager,
    name: String,
    sampleSize: Int = 1,
    maxDim: Int = 0,
    rgb565: Boolean = false,
): Bitmap? = try {
    var effectiveSample = sampleSize.coerceAtLeast(1)
    if (maxDim > 0) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        assets.open("$name.webp").use { BitmapFactory.decodeStream(it, null, bounds) }
        val largest = max(bounds.outWidth, bounds.outHeight)
        while (largest / (effectiveSample * 2) >= maxDim) {
            effectiveSample *= 2
        }
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = effectiveSample
        if (rgb565) inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = assets.open("$name.webp").use { BitmapFactory.decodeStream(it, null, opts) }
    if (decoded != null && maxDim > 0 && (decoded.width > maxDim || decoded.height > maxDim)) {
        val scale = maxDim.toFloat() / max(decoded.width, decoded.height)
        val nw = (decoded.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (decoded.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, nw, nh, true)
        if (scaled !== decoded) decoded.recycle()
        scaled
    } else {
        decoded
    }
} catch (_: Exception) {
    null
}

internal fun createSolidBitmap(argb: Int): Bitmap = createBitmap(2, 2).apply { eraseColor(argb) }

internal fun noiseTexture256(seed: Int = 951): Int {
    val rng = SeededRng(seed)
    val size = 128
    val pixels = ByteArray(size * size * 4)
    for (i in 0 until size * size) {
        val v = (rng.next() * 255f).toInt().coerceIn(0, 255).toByte()
        pixels[i * 4] = v
        pixels[i * 4 + 1] = v
        pixels[i * 4 + 2] = v
        pixels[i * 4 + 3] = (-1).toByte()
    }
    return uploadRawRgba(size, size, pixels, repeat = true)
}

internal fun radialGlowBitmap(colorHex: Int, size: Int = 128, coreAlpha: Float = 1f, midStop: Float = 0.28f): Bitmap =
    createBitmap(size, size).apply {
        val c = Canvas(this)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = colorHex shr 16 and 255
        val g = colorHex shr 8 and 255
        val b = colorHex and 255
        p.shader = RadialGradient(
            size / 2f, size / 2f, size / 2f,
            intArrayOf(
                Color.argb((255 * coreAlpha).toInt(), r, g, b),
                Color.argb((136 * coreAlpha).toInt(), r, g, b),
                Color.argb(0, r, g, b),
            ),
            floatArrayOf(0f, midStop, 1f),
            GfxShader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
    }

internal fun ribbonAlphaBitmap(): Bitmap = createBitmap(64, 4).apply {
    val c = Canvas(this)
    val p = Paint()
    p.shader = LinearGradient(
        0f, 0f, 64f, 0f,
        intArrayOf(0x00FFFFFF, 0x36FFFFFF, -1, 0x36FFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 0.34f, 0.5f, 0.66f, 1f),
        GfxShader.TileMode.CLAMP,
    )
    c.drawRect(0f, 0f, 64f, 4f, p)
}

// Road mask texture mirroring Web's asphalt.ts: R=wear, G=roughness, B=road paint.
internal fun roadMaskBitmap(): Bitmap {
    val rng = SeededRng(4523)
    val size = 512
    val grid = FloatArray(64 * 64) { rng.next() }
    fun noise(x: Float, y: Float, period: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        fun at(a: Int, b: Int) = grid[(Math.floorMod(b, period)) * 64 + Math.floorMod(a, period)]
        fun smooth(t: Float) = t * t * (3f - 2f * t)
        val u = smooth(x - ix)
        val v = smooth(y - iy)
        val a0 = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * u
        val a1 = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * u
        return a0 + (a1 - a0) * v
    }
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val t = y.toFloat() / size
        val drift = 0.012f * sin(t * TAU)
        for (x in 0 until size) {
            val s = x.toFloat() / size
            val wet = noise(8f * s, 8f * t, 8) * 0.6f + noise(16f * s, 16f * t, 16) * 0.28f + noise(64f * s, 64f * t, 64) * 0.12f
            val tracks = abs(cos((s * 3f + drift) * TAU))
            val rubber = exp(-((tracks - 0.6f) * (tracks - 0.6f)) * 46f)
            val scuff = rng.next() * 0.16f + 0.035f * sin(x * 1.4f) + 0.04f * cos(x * 0.77f)
            val edgeRaw = (min(s, 1f - s) / 0.12f).coerceIn(0f, 1f)
            val edge = edgeRaw * edgeRaw * (3f - 2f * edgeRaw)
            val margin = min(x, size - 1 - x)
            val stripe = abs(margin - 24) <= 2 || (abs(margin - 175) <= 2 && y % 256 < 89)
            val paint = if (stripe) min(1f, 0.76f + rng.next() * 0.35f) else 0f
            val glossRaw = ((wet + scuff * 0.32f + rubber * 0.08f - 0.36f) / 0.38f).coerceIn(0f, 1f)
            val gloss = glossRaw * glossRaw * (3f - 2f * glossRaw)
            val r = ((0.66f - rubber * 0.21f - gloss * 0.14f + scuff) * (0.43f + edge * 0.57f) * 255f).toInt().coerceIn(0, 255)
            val g = (158f - gloss * 116f + scuff * 48f + paint * 24f).toInt().coerceIn(0, 255)
            val b = (paint * 255f).toInt().coerceIn(0, 255)
            pixels[y * size + x] = Color.rgb(r, g, b)
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true).apply {
        val c = Canvas(this)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Three short shoulder distance markers (tinted into blue/green paint channels).
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        p.color = Color.parseColor("#A794ED")
        for (side in intArrayOf(-1, 1)) {
            val edge = if (side == 1) 0f else size.toFloat()
            for (y in intArrayOf(134, 154, 174)) {
                c.drawLine(edge + side * 33f, y.toFloat(), edge + side * 44f, y + 10f, p)
            }
        }
        c.scale(size / 1024f, size / 1024f)
        p.color = 0x66121D00
        repeat(14) {
            var x = rng.next() * 1024f
            var y = rng.next() * 1024f
            p.strokeWidth = 0.6f + rng.next() * 1.9f
            val path = Path().apply { moveTo(x, y) }
            val ang = rng.next() * TAU
            repeat(32) {
                x += cos(ang) * 5f + rng.next() * 12f - 6f
                y += sin(ang) * 5f + rng.next() * 10f - 5f
                path.lineTo(x, y)
            }
            c.drawPath(path, p)
        }
        repeat(7) {
            val x = rng.next() * 880f + 50f
            val y = rng.next() * 600f
            val bend = rng.next() * 90f - 45f
            for (u in floatArrayOf(x, x + 11f)) {
                p.strokeWidth = 4f + rng.next() * 3f
                p.color = 0x42101000
                c.drawPath(Path().apply { moveTo(u, y); quadTo(u, y + 160f, u + bend, y + 310f) }, p)
            }
        }
    }
}

// Carbon fiber twill weave mirroring Web's livery.ts twill().
internal fun twillBitmap(): Bitmap = createBitmap(128, 128, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.drawColor(0xFF616374.toInt())
    val p = Paint()
    for (y in 0 until 128 step 8) for (x in 0 until 128 step 8) {
        val warp = (x + y) % 32 < 16
        p.shader = LinearGradient(
            x.toFloat(), y.toFloat(),
            (x + if (warp) 8 else 0).toFloat(),
            (y + if (warp) 0 else 8).toFloat(),
            intArrayOf(0xFF676978.toInt(), if (warp) 0xFFECEFFC.toInt() else 0xFF9A9DAC.toInt(), 0xFF727482.toInt()),
            floatArrayOf(0f, 0.48f, 1f),
            GfxShader.TileMode.CLAMP,
        )
        c.drawRect(x.toFloat(), y.toFloat(), (x + 8).toFloat(), (y + 8).toFloat(), p)
    }
}

// Side fairing printed graphics mirroring Web's livery.ts graphics().
// Rendered at 512x768 RGB_565 (canvas scaled 0.5x) to cut VRAM 8x vs 1024x1536 ARGB_8888.
internal fun liveryBitmap(colorHex: Int, neonHex: Int): Bitmap = createBitmap(512, 768, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val gold = colorHex == 0xFF9C29
    val base = colorHex or 0xFF000000.toInt()
    val neon = neonHex or 0xFF000000.toInt()
    val black = 0xFF0C1019.toInt()
    val italicBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    for (side in intArrayOf(1, -1)) {
        c.save()
        c.translate(0f, if (side == 1) 0f else 768f)
        if (gold) {
            p.shader = LinearGradient(
                235f, 0f, 720f, 640f,
                intArrayOf(0xFF986526.toInt(), 0xFFFFD075.toInt(), 0xFFFF9C29.toInt(), 0xFFFFC24E.toInt(), 0xFF80522B.toInt()),
                floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f),
                GfxShader.TileMode.CLAMP,
            )
            c.drawRect(0f, 0f, 1024f, 768f, p)
            p.shader = null
            p.color = 0x38201920
            for (y in 0 until 16) for (x in 0 until 22) {
                val px = 55f * x + 27f * (y % 2)
                c.drawRect(px, y * 38f, px + 26f, y * 38f + 37f, p)
            }
        } else {
            p.color = base
            c.drawRect(0f, 0f, 1024f, 768f, p)
        }
        fun stripe(col: Int, w: Float, x0: Float, y0: Float, x1: Float, y1: Float) {
            p.color = col
            p.strokeWidth = w
            p.style = Paint.Style.STROKE
            c.drawLine(x0, y0, x1, y1, p)
        }
        stripe(black, 119f, -30f, 245f, 358f, 32f)
        stripe(0xFFEEF4F8.toInt(), 12f, -30f, 317f, 343f, 112f)
        stripe(black, 35f, 212f, 752f, 377f, 420f)
        stripe(black, 17f, 285f, 732f, 447f, 410f)
        stripe(black, 205f, 273f, 612f, 1048f, 205f)
        stripe(0xFFF6F7FA.toInt(), 23f, 414f, 398f, 1052f, 62f)
        stripe(black, 17f, 646f, 250f, 1012f, 57f)
        stripe(black, 5f, 178f, 108f, 344f, 18f)
        stripe(Color.WHITE, 6f, 392f, 582f, 1024f, 248f)
        for (j in 0 until 8) {
            stripe(black, 6f, 119f + j * 14f, 207f - j * 8f, 130f + j * 14f, 184f - j * 8f)
            stripe(neon, 6f, 852f + j * 12f, 237f - j * 6f, 860f + j * 12f, 213f - j * 6f)
        }
        stripe(neon, 9f, 375f, 472f, 1027f, 130f)
        for (i in 0 until 7) stripe(base, 8f, 445f + i * 17f, 501f - 9f * i, 463f + i * 17f, 466f - 9f * i)

        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        c.save()
        c.translate(348f, 404f)
        c.scale(side.toFloat(), 1f)
        p.color = 0xFFEEF5FF.toInt()
        p.typeface = italicBold
        p.textSize = 20f
        c.drawText(if (gold) "NEON CUP" else "MR SPORT", 0f, 0f, p)
        c.restore()

        c.save()
        c.translate(464f, 279f)
        c.rotate(-10.3f)
        c.scale(side * 0.92f, 1f)
        p.color = black
        p.typeface = italicBold
        p.textSize = 228f
        c.drawText("07", 0f, 79f, p)
        c.restore()

        c.save()
        c.translate(710f, 358f)
        c.rotate(-27.5f)
        c.scale(side.toFloat(), 1f)
        p.color = 0xFFF5FAFF.toInt()
        p.typeface = italicBold
        p.textSize = 62f
        c.drawText("VOLT", 0f, 15f, p)
        p.typeface = monoBold
        p.textSize = 18f
        p.color = neon
        c.drawText("R 7   R A C I N G", 0f, 42f, p)
        c.restore()
        c.restore()
    }
}

// Tire tread + sidewall lettering mirroring Web's livery.ts tread().
internal fun treadBitmap(): Bitmap = createBitmap(512, 128, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val rng = SeededRng(77)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(
        0f, 0f, 0f, 256f,
        intArrayOf(0xFF14151B.toInt(), 0xFF24242A.toInt(), 0xFF303037.toInt(), 0xFF24242A.toInt(), 0xFF14151B.toInt()),
        floatArrayOf(0f, 0.18f, 0.5f, 0.82f, 1f),
        GfxShader.TileMode.CLAMP,
    )
    c.drawRect(0f, 0f, 1024f, 256f, p)
    p.shader = null
    repeat(2400) {
        p.color = if (rng.next() > 0.5f) 0x30000000 else 0x12FFFFFF
        c.drawRect(rng.next() * 1024f, rng.next() * 256f, rng.next() * 1024f + 2f, rng.next() * 256f + 1.2f, p)
    }
    val italic = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    for (side in intArrayOf(-1, 1)) {
        c.save()
        if (side == -1) {
            c.translate(1024f, 256f)
            c.rotate(180f)
        }
        p.color = 0xFF474850.toInt()
        p.style = Paint.Style.FILL
        c.drawRect(0f, 214f, 1024f, 216f, p)
        c.drawRect(0f, 250f, 1024f, 252f, p)
        for (i in 0 until 4) {
            c.save()
            c.translate(128f + i * 256f, 236f)
            c.scale(-1f, 1f)
            p.color = 0xFFD6D5C5.toInt()
            p.typeface = italic
            p.textSize = 21f
            c.drawText("VOLT", -116f, 4f, p)
            p.color = 0xFFF3BF31.toInt()
            c.drawRect(-51f, -5f, -26f, 0f, p)
            p.color = 0xFF929397.toInt()
            p.typeface = mono
            p.textSize = 13f
            c.drawText("MR / RACING", -13f, 3f, p)
            c.restore()
        }
        p.style = Paint.Style.STROKE
        for (j in -1 until 32) {
            val x = j * 32f
            val path = Path().apply {
                moveTo(x, 136f)
                cubicTo(x + 7f, 167f, x + 25f, 157f, x + 34f, 201f)
            }
            p.strokeWidth = 5.5f; p.color = 0xFF494A52.toInt(); c.drawPath(path, p)
            p.strokeWidth = 4f; p.color = 0xFF0C0E13.toInt(); c.drawPath(path, p)
        }
        c.restore()
    }
}

// Perforated brake rotor with alpha holes mirroring Web's livery.ts brakeDisc().
internal fun brakeDiscBitmap(): Bitmap = createBitmap(128, 128).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val rng = SeededRng(71)
    c.translate(128f, 128f)
    c.drawColor(0xFF989BA5.toInt())
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    repeat(100) {
        p.color = if (rng.next() < 0.5f) 0x55FBFFFF else 0x55252733
        c.drawCircle(0f, 0f, 78f + rng.next() * 50f, p)
    }
    p.style = Paint.Style.FILL
    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    for (i in 0 until 36) {
        c.rotate(10f)
        for (j in 0 until 3) c.drawCircle(95.5f + j * 12f, j * 6f, 3.8f, p)
    }
}

// Rider leather jacket texture mirroring Web's motorcycle.ts jacket().
// Rendered at 256x192 RGB_565 (x8 bikes saves ~7 MB vs 512x384 ARGB_8888).
internal fun jacketBitmap(index: Int, colorHex: Int): Bitmap = createBitmap(256, 192, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val rng = SeededRng(index + 3)
    val base = colorHex or 0xFF000000.toInt()
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawColor(0xFF1A1924.toInt())
    p.color = base
    c.drawRect(0f, 0f, 512f, 101f, p)
    for (d in intArrayOf(-1, 1)) {
        c.save()
        c.translate(256f, 0f)
        c.scale(d.toFloat(), 1f)
        fun panel(fill: Int, vararg pts: Float) {
            p.color = fill
            val path = Path().apply {
                moveTo(pts[0], pts[1])
                for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1])
                close()
            }
            c.drawPath(path, p)
        }
        panel(base, 55f, 95f, 125f, 85f, 134f, 355f, 58f, 320f, 92f, 235f)
        panel(0xFFF3EEE3.toInt(), 0f, 116f, 103f, 55f, 116f, 70f, 0f, 138f)
        panel(0xFF100F19.toInt(), 0f, 32f, 43f, 0f, 114f, 53f, 0f, 125f)
        panel(0xFF11121D.toInt(), 97f, 125f, 154f, 100f, 118f, 274f, 77f, 309f)
        panel(0xFFECE2DD.toInt(), 28f, 308f, 79f, 277f, 76f, 297f, 28f, 322f)
        panel(0xFF100F19.toInt(), 0f, 336f, 104f, 308f, 140f, 384f, 0f, 384f)
        c.restore()
    }
    p.textAlign = Paint.Align.CENTER
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    c.save()
    c.translate(254f, 0f)
    c.scale(0.58f, 1f)
    p.color = 0xFFFAFFFF.toInt()
    p.textSize = 146f
    c.drawText(if (index == 0) "07" else (index + 10).toString(), 0f, 261f, p)
    p.color = base
    p.textSize = 38f
    c.drawText("VOLT", 0f, 302f, p)
    c.restore()
    repeat(1000) {
        p.color = if (rng.next() > 0.5f) 0x0DFFFFFF else 0x18000000
        val rx = rng.next() * 512f
        val ry = rng.next() * 384f
        c.drawRect(rx, ry, rx + 1.2f, ry + 2f, p)
    }
}

// Garage 07 weathered wall sign (Web garage.ts).
internal fun garageSignBitmap(): Bitmap = createBitmap(256, 256).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val rng = SeededRng(211)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0xFF758198.toInt()
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
    p.textSize = 340f
    c.drawText("07", 50f, 352f, p)
    p.color = 0xFF65E6FA.toInt()
    p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    p.textSize = 25f
    c.drawText("B A Y  /  M R - 0 7", 80f, 412f, p)
    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    repeat(50) {
        val y = rng.next() * 512f
        c.drawRect(0f, y, 512f, y + 0.8f + rng.next() * 1.5f, p)
    }
}

// Finish banner + checkered strip (Web finish.ts).
private fun drawChequers(c: Canvas, x: Float, y: Float, cols: Int, rows: Int, step: Float) {
    val p = Paint()
    for (i in 0 until cols) for (j in 0 until rows) {
        p.color = if ((i + j) % 2 == 0) 0xFF16121D.toInt() else 0xFFFBF9EF.toInt()
        c.drawRect(x + i * step, y + j * step, x + (i + 1) * step, y + (j + 1) * step, p)
    }
}

internal fun finishBannerBitmap(): Bitmap = createBitmap(512, 64, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    c.drawColor(0xFF14101E.toInt())
    drawChequers(c, 0f, 0f, 7, 4, 32f)
    drawChequers(c, 800f, 0f, 7, 4, 32f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
        textSize = 87f
    }
    p.color = 0xFFFF6923.toInt()
    c.drawText("FINISH", 512f, 96f, p)
    p.color = Color.WHITE
    c.drawText("FINISH", 510f, 91f, p)
}

internal fun finishStripeBitmap(): Bitmap = createBitmap(512, 32, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    drawChequers(c, 0f, 0f, 32, 2, 32f)
}

// Trackside sponsor board (Web architecture.ts).
internal fun sponsorBitmap(id: Int): Bitmap = createBitmap(384, 128, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val color = intArrayOf(0xFFFF5B45.toInt(), 0xFFFF2880.toInt(), 0xFF32E7FF.toInt(),
        0xFFFFA0BB.toInt(), 0xFF73FFCA.toInt(), 0xFFFF6BEC.toInt(), 0xFFFFC257.toInt())[id]
    c.drawColor(0xFF090C19.toInt())
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = color
    c.drawRect(0f, 241f, 768f, 251f, p)
    c.save()
    c.skew(-0.34f, 0f)
    c.translate(64f, 0f)
    for (j in 0 until 3) c.drawRect(30f + j * 53f, 41f, 66f + j * 53f, 201f, p)
    p.color = 0xFFEEF7FF.toInt()
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    p.textSize = 110f
    c.drawText(arrayOf("VOLT R7", "NOVA", "ORBITAL", "FUJI", "LI RIVER", "SHANGHAI", "BROOKLYN")[id], 208f, 146f, p)
    p.color = color
    p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    p.textSize = 29f
    c.drawText(arrayOf("P A C I F I C  /  0 1", "K O W L O O N  /  0 2", "S P I R E  /  0 3",
        "J A P A N  /  0 4", "G U I L I N  /  0 5", "S H A N G H A I  /  0 6", "N E W  Y O R K  /  0 7")[id], 218f, 194f, p)
    c.restore()
    p.color = 0x3B080C14
    for (y in 0 until 256 step 4) c.drawRect(0f, y.toFloat(), 768f, y + 1f, p)
}

// Cyan turn chevron road sign (Web coast.ts).
internal fun roadSignBitmap(): Bitmap = createBitmap(128, 128, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    c.drawColor(0xFF0B0B13.toInt())
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = 0xFF16FBFF.toInt()
    c.drawRect(4f, 4f, 252f, 252f, p)
    p.style = Paint.Style.FILL; p.color = 0xFF00F0FF.toInt()
    c.drawPath(Path().apply {
        moveTo(24f, 16f); lineTo(121f, 16f); lineTo(232f, 128f)
        lineTo(121f, 240f); lineTo(24f, 240f); lineTo(130f, 128f); close()
    }, p)
}

// Boost gate translucent portal arch (Web line.ts).
internal fun boostPortalBitmap(): Bitmap = createBitmap(384, 256).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    for (side in intArrayOf(1, -1)) {
        c.save()
        c.translate(384f, 0f)
        c.scale(side.toFloat(), 1f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 86f, 0f, 512f, 0x0004FEE5, 0x6215FEDF, GfxShader.TileMode.CLAMP)
        c.drawRect(0f, 86f, 279f, 512f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeCap = Paint.Cap.ROUND
        val arch = Path().apply {
            moveTo(278f, 512f); lineTo(278f, 149f); lineTo(218f, 89f); lineTo(82f, 89f)
        }
        p.strokeWidth = 28f; p.color = 0x6600FFD9; c.drawPath(arch, p)
        p.strokeWidth = 14f; p.color = 0xFF00E8C2.toInt(); c.drawPath(arch, p)
        p.strokeWidth = 6f; p.color = 0xFFEDFFFA.toInt(); c.drawPath(arch, p)
        p.style = Paint.Style.FILL; p.color = 0xFF90FFF2.toInt()
        for (j in 0 until 5) c.drawRect(298f, 405f + j * 23f, 311f, 416f + j * 23f, p)
        c.restore()
    }
    p.style = Paint.Style.STROKE; p.strokeWidth = 15f; p.color = Color.WHITE
    for (y in floatArrayOf(63f, 96f)) {
        c.drawPath(Path().apply { moveTo(335f, y + 12f); lineTo(384f, y - 12f); lineTo(433f, y + 12f) }, p)
    }
}

// Diamond pickup insignia sprites (Web effects.ts).
internal fun pickupInsigniaBitmap(kind: Int): Bitmap = createBitmap(96, 96).apply {
    val c = Canvas(this)
    c.scale(96f / 128f, 96f / 128f)
    val col = intArrayOf(0, 0xFF10EAFF.toInt(), 0xFFFFAC2B.toInt(), 0xFFBF71FF.toInt(), 0xFF37FC94.toInt())[kind]
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val diamond = Path().apply {
        moveTo(64f, 6f); lineTo(122f, 64f); lineTo(64f, 122f); lineTo(6f, 64f); close()
    }
    p.style = Paint.Style.FILL; p.color = 0xE6141428.toInt(); c.drawPath(diamond, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = col; c.drawPath(diamond, p)
    p.style = Paint.Style.FILL; p.color = col
    when (kind) {
        1 -> c.drawPath(Path().apply {
            moveTo(72f, 22f); lineTo(40f, 68f); lineTo(60f, 68f); lineTo(53f, 104f); lineTo(87f, 56f); lineTo(66f, 56f); close()
        }, p)
        2 -> c.drawPath(Path().apply {
            moveTo(64f, 26f)
            cubicTo(39f, 61f, 30f, 92f, 64f, 92f)
            cubicTo(98f, 92f, 89f, 61f, 64f, 26f)
            close()
        }, p)
        3 -> {
            p.style = Paint.Style.STROKE; p.strokeWidth = 6f
            c.drawCircle(64f, 64f, 11f, p)
            c.drawCircle(64f, 64f, 25f, p)
        }
        else -> {
            c.drawRect(56f, 35f, 72f, 93f, p)
            c.drawRect(35f, 56f, 93f, 72f, p)
        }
    }
}

// High-craft Arena paving with subtle grain & brass compass magic circle (Web world.ts).
internal fun arenaPavingBitmap(): Bitmap = createBitmap(512, 512, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val rng = SeededRng(32)
    c.drawColor(0xFF23203E.toInt())
    for (i in 0..7) for (j in 0..7) {
        p.style = Paint.Style.FILL
        val l = (rng.next() * 14f).toInt()
        p.color = Color.rgb(58 + l, 55 + l, 94 + l)
        c.drawRect(i * 128f + 1f, j * 128f + 1f, i * 128f + 127f, j * 128f + 127f, p)
        p.style = Paint.Style.STROKE; p.color = 0x559581AD; p.strokeWidth = 1.6f
        c.drawRect(i * 128f + 3f, j * 128f + 3f, i * 128f + 125f, j * 128f + 125f, p)
    }
    p.style = Paint.Style.FILL
    repeat(10000) {
        p.color = if (rng.next() > 0.5f) 0x0CFFFFFF else 0x0C000000
        val x = rng.next() * 1024f
        val y = rng.next() * 1024f
        c.drawRect(x, y, x + 2.8f, y + 2f, p)
    }
    p.style = Paint.Style.STROKE; p.color = 0xFFD09B77.toInt(); p.strokeWidth = 2.2f
    for (d in floatArrayOf(8f, 16f, 23f)) c.drawRect(d, d, 1024f - d, 1024f - d, p)
    c.translate(512f, 512f)
    for (r in floatArrayOf(350f, 360f, 406f, 411f)) c.drawCircle(0f, 0f, r, p)
    repeat(24) {
        c.rotate(15f)
        c.drawPath(Path().apply { moveTo(0f, 405f); lineTo(-10f, 383f); lineTo(0f, 361f); lineTo(10f, 383f); close() }, p)
        if (it % 3 == 0) c.drawPath(Path().apply { moveTo(0f, 350f); lineTo(116f, 0f); lineTo(-116f, 0f); close() }, p)
    }
}

// High-craft Arena twilight panorama with stars, moon, wispy clouds & 3-layer city silhouette (Web world.ts).
internal fun arenaPanoramaBitmap(): Bitmap = createBitmap(1024, 512, Bitmap.Config.RGB_565).apply {
    val c = Canvas(this)
    c.scale(0.5f, 0.5f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val rng = SeededRng(91)
    p.shader = LinearGradient(
        0f, 0f, 0f, 530f,
        intArrayOf(0xFF070B2A.toInt(), 0xFF15215D.toInt(), 0xFF51468E.toInt(), 0xFFD47EA4.toInt(), 0xFFFFAE89.toInt()),
        floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f),
        GfxShader.TileMode.CLAMP,
    )
    c.drawRect(0f, 0f, 2048f, 1024f, p)
    p.shader = null
    repeat(1200) {
        p.color = Color.argb((rng.next() * 235f + 20f).toInt(), 255, 247, 218)
        val x = rng.next() * 2048f
        val y = rng.next() * 420f
        c.drawRect(x, y, x + 0.8f + rng.next() * 1.6f, y + 1.4f, p)
    }
    val mx = 1070f; val my = 360f
    p.shader = RadialGradient(mx, my, 126f, 0xAAFFEBBE.toInt(), 0x00FF9B90, GfxShader.TileMode.CLAMP)
    c.drawCircle(mx, my, 126f, p)
    p.shader = null
    p.color = 0xFFFFF4D9.toInt()
    c.drawOval(mx - 26f, my - 30f, mx + 26f, my + 30f, p)
    repeat(100) {
        val cx = rng.next() * 2048f
        val cy = 280f + rng.next() * 190f
        p.color = if (it % 2 == 0) 0x24F4AABE else 0x2B4F3670
        val rx = 10f + rng.next() * 68f
        val ry = 1f + rng.next() * 4f
        c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, p)
    }
    val layerColors = intArrayOf(0xFF865789.toInt(), 0xFF583F76.toInt(), 0xFF332E5C.toInt())
    for (layer in 0..2) {
        val base = 490f + layer * 36f
        var x = 0f
        while (x < 2048f) {
            val w = 7f + rng.next() * 24f
            val h = 18f + rng.next() * 76f
            val roof = if (rng.next() > 0.72f) w * 1.7f else 5f
            p.color = layerColors[layer]
            c.drawRect(x, base - h, x + w + 1f, 1024f, p)
            c.drawPath(Path().apply {
                moveTo(x, base - h); lineTo(x + w * 0.5f, base - h - roof); lineTo(x + w, base - h); close()
            }, p)
            var a = 3f
            while (a < w - 3f) {
                var b = 6f
                while (b < h) {
                    p.color = if (rng.next() < 0.30f) 0xAAFFCC93.toInt() else 0x55261F4D
                    c.drawRect(x + a, base - h + b, x + a + 2f, base - h + b + 4.5f, p)
                    b += 10f
                }
                a += 6f
            }
            x += w
        }
    }
}

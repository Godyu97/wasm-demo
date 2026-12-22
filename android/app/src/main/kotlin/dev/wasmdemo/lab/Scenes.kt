package dev.wasmdemo.lab

import kotlin.math.*

private const val WHITE = 0xFFF7DA
private const val AQUA = 0x52FFEB
private const val PINK = 0xFF478D
private const val DARK = 0x171632
private const val GOLD = 0xFFD33E
private val riders = intArrayOf(0xFF4427, 0x56CFFF, GOLD, 0xC856FF, WHITE, 0x77FF66, PINK, AQUA)

private fun Graphics.floor(x: Float, z: Float) {
    shape(0f, -.1f, 0f, 100f, .2f, 100f, 0x35305A)
    for (i in -10..10) {
        shape(3f * i - x % 3f, .004f, 0f, .035f, .008f, 66f, 0x706197)
        shape(0f, .004f, 3f * i - z % 3f, 66f, .008f, .035f, 0x706197)
    }
}

internal fun Graphics.physics(data: FloatArray) {
    camera(7f, 9f, 15f, 0f, 4.5f, 0f)
    floor(0f, 0f)
    for (i in data.indices step 7) {
        pose(data, i)
        if (i + 7 == data.size) shape(0f, 0f, 0f, 2f, 2f, 2f, PINK, true)
        else shape(0f, 0f, 0f, .97f, .97f, .97f, if (i / 35 % 2 == 0) GOLD else AQUA)
    }
}

internal fun Graphics.arena(data: FloatArray, population: Int, flash: Float) {
    camera(0f, 16f, 13f, 0f, 0f, -2f)
    floor(data[0], data[1])
    val end = 12 + 4 * population
    for (i in end until data.size step 3) {
        val r = data[i + 2]
        shape(data[i], 2 * r, data[i + 1], r * 1.5f, 4 * r, r * 1.5f, 0x664593)
        shape(data[i], 4 * r, data[i + 1], r * 1.6f, .18f, r * 1.6f, GOLD)
    }
    for (i in 12 until end step 4) {
        val x = data[i]
        val z = data[i + 1]
        if (data[i + 3] > 0 || abs(x) > 19 || abs(z) > 25) continue
        shape(x, .48f, z, .7f, .95f, .7f, if (data[i + 2] > 0) WHITE else 0xA965FF)
        shape(x, .04f, z, 1.1f, .05f, .8f, DARK, true)
        shape(x, 1.05f, z, .86f, .28f, .88f, 0x562DC1)
        shape(x, .72f, z + .36f, .48f, .14f, .07f, PINK)
    }
    shape(0f, .04f, 0f, 1.7f, .05f, 1.2f, DARK, true)
    shape(0f, .78f, 0f, 1f, 1.5f, .8f, if (data[6] > 0) GOLD else AQUA)
    shape(0f, 1.75f, 0f, 1.1f, 1.1f, 1.1f, WHITE, true)
    shape(0f, 2f, 0f, 1.88f, .18f, 1.88f, 0x552CB8, true)
    shape(0f, 2.31f, 0f, 1.04f, .62f, 1.04f, 0x7955E3)
    shape(0f, 2.74f, 0f, .58f, .34f, .58f, GOLD)
    shape(.72f, 1.2f, 0f, .14f, 2.4f, .14f, GOLD)
    shape(.72f, 2.55f, 0f, .6f, .6f, .6f, AQUA, true)
    if (flash > 0f) {
        val r = 1f + (.36f - flash) * 32f
        for (i in 0 until 40) {
            val angle = i * .15708f
            origin(r * sin(angle), .25f, r * cos(angle), angle)
            shape(0f, 0f, 0f, .16f * r, .2f, .12f, AQUA)
        }
    }
}

// Track samples are xyz, unit tangent x/z, pitch and curvature. Only draw the
// road near the player. Distance wraps at the finish line on every circuit.
internal fun Graphics.moto(s: FloatArray, road: FloatArray, gates: FloatArray) {
    val count = road.size / 7
    val step = s[2] / count
    val current = (s[17] / step).toInt()
    val p = current % count * 7
    val tx = road[p + 3]
    val tz = road[p + 4]
    val rise = sin(road[p + 5])
    camera(
        s[8] - tx * 7.8f,
        s[9] + 3.7f - rise * 7,
        s[10] - tz * 7.8f,
        s[8] + tx * 9,
        s[9] + 1f + rise * 9,
        s[10] + tz * 9,
    )
    val width = s[7]
    for (j in -7..78) {
        val index = (current + j + count) % count
        val i = index * 7
        origin(road[i], road[i + 1], road[i + 2], atan2(-road[i + 3], -road[i + 4]), road[i + 5])
        shape(0f, -.18f, 0f, width * 2, .36f, step * 1.12f, if (index == 0) WHITE else 0x373452)
        if (index % 4 < 2) shape(0f, .012f, 0f, .14f, .025f, step, WHITE)
        for (side in -1..1 step 2) {
            val border = if (side < 0) AQUA else PINK
            shape(side * width, .14f, 0f, .28f, .35f, step * 1.16f, border)
            if (index % 6 == 0) {
                val h = 6f + (index * 31 + side) % 24
                shape(side * (width + 8), h / 2 - 8, 0f, 7f, h + 16, 8f, 0x463562)
                shape(side * (width + 4.4f), h - 1, 0f, .16f, .5f, 7f, border)
                shape(side * width, 1.1f, 0f, .16f, 2.2f, .16f, WHITE)
            }
        }
    }
    for (i in 1 until gates.size step 2) {
        if (gates[i] - s[17] !in -10f..125f) continue
        val k = (gates[i] / step).roundToInt() % count * 7
        origin(road[k], road[k + 1], road[k + 2], atan2(-road[k + 3], -road[k + 4]))
        val center = gates[i + 1]
        for (side in -1..1 step 2) {
            shape(center + side * gates[0], 1.65f, 0f, .14f, 3.3f, .14f, GOLD)
        }
        shape(center, 3.3f, 0f, gates[0] * 2, .15f, .15f, GOLD)
        shape(center, .05f, 0f, gates[0] * 2, .08f, .4f, GOLD)
    }
    val oil = 264 + s[5].toInt() * 4
    for (i in 264 until oil step 4) {
        if (s[i + 3] > 0) continue
        val k = (s[i] / step).roundToInt() % count * 7
        origin(road[k], road[k + 1], road[k + 2], atan2(-road[k + 3], -road[k + 4]))
        shape(s[i + 1], .85f, 0f, .85f, .85f, .85f, riders[s[i + 2].toInt()])
        shape(s[i + 1], .85f, .43f, .46f, .14f, .03f, DARK)
        shape(s[i + 1], .85f, .43f, .14f, .46f, .03f, DARK)
    }
    for (i in oil until s.size step 3) {
        if (s[i + 2] <= 0) continue
        val k = ((s[i] / step).roundToInt() + count) % count * 7
        origin(road[k], road[k + 1], road[k + 2], atan2(-road[k + 3], -road[k + 4]))
        shape(s[i + 1], .08f, 0f, 2.5f, .08f, 3f, DARK, true)
    }
    for (id in 7 downTo 0) {
        val i = 8 + id * 32
        pose(s, i)
        val lean = s[i + 7] * .45f
        val color = if (s[i + 22] > 0) DARK else riders[id]
        for (z in -1..1 step 2) {
            shape(0f, .37f, z * .78f, .31f, .73f, .73f, DARK, true)
            shape(0f, .37f, z * .78f, .34f, .38f, .38f, AQUA, true)
        }
        shape(0f, .03f, 0f, .92f, .04f, 2.62f, 0x1A1834, true)
        shape(0f, .68f, 0f, .59f, .54f, 1.74f, color, true)
        shape(0f, .78f, .61f, .66f, .29f, .67f, color)
        for (side in -1..1 step 2) {
            shape(side * .33f, .66f, .57f, .14f, .16f, .85f, 0x9097B8, true)
            shape(side * .36f, .73f, .1f, .2f, .68f, .44f, DARK, true)
            shape(side * .39f, .38f, .19f, .22f, .18f, .41f, 0x67557D)
            shape(lean + side * .37f, 1.22f, -.19f, .22f, .29f, .78f, color, true)
            shape(lean + side * .46f, 1.14f, -.52f, .19f, .16f, .19f, DARK, true)
            if (s[i + 16] > 0) shape(side * .33f, .66f, 1.36f, .13f, .14f, 1f, AQUA, true)
        }
        shape(0f, .82f, .9f, .46f, .17f, .16f, if (s[i + 16] > 0) AQUA else PINK)
        shape(lean, 1.14f, 0f, .68f, .74f, .56f, DARK)
        shape(lean, 1.16f, .3f, .42f, .52f, .05f, color)
        shape(lean * 1.5f, 1.69f, -.23f, .62f, .61f, .68f, color, true)
        shape(lean * 1.5f, 1.7f, -.23f, .65f, .17f, .66f, WHITE, true)
        if (s[i + 18] != 0f) shape(s[i + 18], 1.32f, 0f, 1.65f, .13f, .13f, GOLD)
    }
}

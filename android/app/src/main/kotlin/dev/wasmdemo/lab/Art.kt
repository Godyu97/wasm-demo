package dev.wasmdemo.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform

@Composable
fun Art(item: Experiment, modifier: Modifier) {
    Canvas(modifier.background(item.tint)) {
        val unit = size.width / 100
        val ink = Color(0xFF212136)
        val white = Color(0xFFFFFDF1)
        val purple = Color(0xFF7653DB)
        val orange = Color(0xFFFF6534)
        fun poly(color: Color, vararg points: Int) {
            val path =
                Path().apply {
                    moveTo(points[0].toFloat(), points[1].toFloat())
                    for (i in 2 until points.size step 2) lineTo(
                        points[i].toFloat(),
                        points[i + 1].toFloat(),
                    )
                    close()
                }
            drawPath(path, color)
            drawPath(path, ink, style = Stroke(2.6f, join = StrokeJoin.Round))
        }
        fun circle(x: Int, y: Int, r: Int, color: Color) {
            val p = Offset(x.toFloat(), y.toFloat())
            drawCircle(ink, r + 1.4f, p)
            drawCircle(color, r.toFloat(), p)
        }
        for (i in 0..(size.height / unit / 12).toInt()) {
            val pos = i * unit * 12
            drawLine(ink.copy(.12f), Offset(pos, 0f), Offset(pos, size.height), unit * .65f)
            drawLine(ink.copy(.12f), Offset(0f, pos), Offset(size.width, pos), unit * .65f)
        }
        withTransform({
            translate(0f, (size.height - size.width) / 2)
            scale(unit, unit, Offset.Zero)
        }) {
            when (item) {
                Experiment.PHOTO -> {
                    poly(ink, 20, 35, 73, 21, 85, 69, 33, 82)
                    poly(white, 17, 29, 75, 21, 82, 68, 24, 76)
                    poly(Color(0xFF2DB592), 27, 61, 39, 41, 55, 57, 63, 49, 75, 63, 28, 69)
                    circle(59, 36, 7, Color.Yellow)
                }
                Experiment.VIDEO -> {
                    poly(ink, 20, 38, 79, 38, 79, 74, 20, 74)
                    poly(white, 17, 35, 77, 35, 77, 71, 17, 71)
                    poly(orange, 40, 42, 60, 53, 40, 64)
                    poly(ink, 17, 35, 14, 25, 73, 14, 76, 24)
                    for (x in 20..62 step 14) {
                        val y = 29f - (x - 20) * .185f
                        drawLine(white, Offset(x.toFloat(), y), Offset(x + 6f, y - 9), 5f)
                    }
                }
                Experiment.PHYSICS -> {
                    poly(white, 16, 43, 40, 32, 63, 43, 39, 55)
                    poly(orange, 16, 43, 39, 55, 39, 81, 16, 68)
                    poly(Color(0xFFCD403A), 39, 55, 63, 43, 63, 68, 39, 81)
                    circle(64, 33, 16, purple)
                    drawCircle(white, 4f, Offset(59f, 27f))
                    circle(73, 72, 8, white)
                }
                Experiment.ARENA -> {
                    poly(purple, 19, 79, 32, 60, 40, 61, 62, 26, 80, 20, 74, 38, 40, 66, 38, 74)
                    poly(white, 33, 54, 62, 23, 81, 17, 76, 36, 44, 65)
                    drawLine(purple, Offset(40f, 60f), Offset(73f, 27f), 4f)
                    poly(Color.Yellow, 21, 53, 27, 46, 54, 73, 47, 79)
                    circle(34, 60, 6, orange)
                    poly(white, 20, 22, 23, 30, 30, 33, 23, 35, 20, 44, 17, 35, 10, 33, 17, 30)
                }
                Experiment.MOTO -> {
                    circle(26, 66, 13, ink)
                    circle(74, 66, 13, ink)
                    circle(26, 66, 7, white)
                    circle(74, 66, 7, white)
                    drawLine(ink, Offset(74f, 66f), Offset(57f, 30f), 5f)
                    poly(orange, 13, 42, 39, 45, 50, 37, 66, 41, 52, 65, 32, 65, 38, 55)
                    poly(white, 58, 34, 63, 25, 76, 41, 63, 44)
                    poly(ink, 20, 42, 42, 43, 38, 48, 27, 47)
                    poly(white, 38, 53, 55, 49, 47, 60, 37, 60)
                }
            }
        }
    }
}

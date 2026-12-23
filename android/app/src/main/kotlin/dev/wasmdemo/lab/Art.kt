package dev.wasmdemo.lab

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@DrawableRes
private fun Experiment.artDrawableRes(): Int = when (this) {
    Experiment.PHOTO -> R.drawable.art_photo
    Experiment.VIDEO -> R.drawable.art_video
    Experiment.PHYSICS -> R.drawable.art_physics
    Experiment.ARENA -> R.drawable.art_arena
    Experiment.MOTO -> R.drawable.art_moto
}

@Composable
fun Art(item: Experiment, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(item.tint),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ink = Color(0xFF212136)
            val unit = minOf(size.width, size.height) / 100f
            val step = unit * 12f
            val strokeWidth = unit * 0.65f
            val gridColor = ink.copy(alpha = 0.12f)
            if (step > 0f) {
                for (i in 0..(size.width / step).toInt()) {
                    val x = i * step
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth)
                }
                for (i in 0..(size.height / step).toInt()) {
                    val y = i * step
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth)
                }
            }
        }
        Image(
            painter = painterResource(item.artDrawableRes()),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ArtPreview() {
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Experiment.entries.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Art(item = item, modifier = Modifier.size(100.dp))
                Column {
                    Text(item.title, fontWeight = FontWeight.Bold)
                    Text(item.tag)
                }
            }
        }
    }
}

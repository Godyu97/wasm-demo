package dev.wasmdemo.lab

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

// Each thumb owns its original strip for the whole gesture. A finger can
// cross the centre or slide onto a different pedal without a second down.
private fun Modifier.thumb(track: (Float?) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        try {
            track(down.position.x / size.width)
            down.consume()
            while (true) {
                val p = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!p.pressed) break
                track(p.position.x / size.width)
                p.consume()
            }
        } finally {
            track(null)
        }
    }
}

private fun Modifier.tapKey(code: Int, renderer: GameRenderer) = semantics {
    role = Role.Button
    onClick {
        renderer.input(code, true)
        renderer.input(code, false)
        true
    }
}

@Composable
private fun Steering(renderer: GameRenderer, modifier: Modifier) {
    var axis by remember { mutableFloatStateOf(0f) }
    Box(modifier.background(panel, CircleShape).border(1.dp, cyan.copy(.65f), CircleShape).thumb { x ->
        axis = if (x == null) 0f else {
            val offset = x * 2f - 1f
            sign(offset) * ((abs(offset) - .07f) / .6f).coerceIn(0f, 1f)
        }
        renderer.touchAxis = if (x == null) null else axis
    }) {
        Row(Modifier.fillMaxSize()) {
            listOf("←", "→").forEachIndexed { i, arrow ->
                val on = if (i == 0) axis < 0 else axis > 0
                Box(Modifier.weight(1f).fillMaxHeight().tapKey(i + 1, renderer)
                    .background(if (on) cyan else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(arrow, fontSize = 28.sp, fontWeight = FontWeight.Black, color = if (on) panel else Color.White)
                }
            }
        }
        Box(Modifier.align(androidx.compose.ui.BiasAlignment(axis * .92f, .8f))
            .size(18.dp, 4.dp).background(if (axis == 0f) cyan else panel, CircleShape))
    }
}

@Composable
private fun Pedals(cfg: Setup, renderer: GameRenderer, modifier: Modifier) {
    val controls = if (cfg.auto) listOf(8, 16) else listOf(8, 16, 4)
    val order = if (cfg.mirror) controls.reversed() else controls
    var active by remember { mutableIntStateOf(0) }
    Row(modifier.thumb { x ->
        val next = if (x == null) 0 else order[(x * order.size).toInt().coerceIn(order.indices)]
        if (next != active) {
            if (active != 0) renderer.input(active, false)
            if (next != 0) renderer.input(next, true)
            active = next
        }
    }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (key in order) {
            val tint = when (key) { 8 -> coral; 16 -> cyan; else -> yellow }
            Box(Modifier.weight(1f).fillMaxHeight().tapKey(key, renderer)
                .background(if (active == key) Color.White else if (key == 8) Color(0xEB3B1022) else tint, CircleShape)
                .border(1.5.dp, tint, CircleShape), contentAlignment = Alignment.Center) {
                Text(when (key) { 8 -> "刹车"; 16 -> "氮气"; else -> "油门" },
                    color = if (active != key && key == 8) Color.White else panel,
                    fontWeight = FontWeight.Black, fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun MotoPads(cfg: Setup, solo: Boolean, weapon: Int, item: Int, renderer: GameRenderer, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        val width = if (wide) {
            minOf(256.dp, (maxWidth - 32.dp) * 0.30f)
        } else {
            minOf(194.dp, (maxWidth - 8.dp) / 2)
        }
        val stripHeight = if (wide) 68.dp else 62.dp
        val edgePad = if (wide) 12.dp else 0.dp
        Column(Modifier.padding(horizontal = edgePad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!solo) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row {
                    Pad("左击", 32, renderer)
                    Pad(weapons[weapon.coerceIn(0, 3)], 128, renderer)
                }
                Row {
                    Pad(items[item.coerceIn(0, 4)], 256, renderer, dimmed = item == 0)
                    Pad("右击", 64, renderer)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val strip = Modifier.width(width).height(stripHeight)
                if (cfg.mirror) Pedals(cfg, renderer, strip)
                Steering(renderer, strip)
                if (!cfg.mirror) Pedals(cfg, renderer, strip)
            }
        }
    }
}

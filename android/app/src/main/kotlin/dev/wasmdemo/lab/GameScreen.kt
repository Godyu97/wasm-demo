package dev.wasmdemo.lab

import android.hardware.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.opengl.GLSurfaceView
import android.view.HapticFeedbackConstants
import android.view.Surface as DisplaySurface
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.max

@Composable
fun GameScreen(mode: Experiment, sound: Boolean, tilt: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    var hud by remember { mutableStateOf(Hud()) }
    var paused by remember { mutableStateOf(true) }
    var started by remember { mutableStateOf(false) }
    var track by remember { mutableIntStateOf(0) }
    var zeroG by remember { mutableStateOf(false) }
    val tone = remember {
        if (sound) runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 32) }.getOrNull()
        else null
    }
    val renderer = remember {
        GameRenderer(mode) { status, feedback ->
            view.post {
                if (!view.isAttachedToWindow) return@post
                hud = status
                if (status.ended) paused = true
                if (feedback && !paused) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 65)
                }
            }
        }
    }
    val surface = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }
    DisposableEffect(surface) {
        onDispose {
            surface.onPause()
            renderer.close()
            tone?.release()
        }
    }
    LifecycleResumeEffect(surface) {
        surface.onResume()
        surface.requestRender()
        onPauseOrDispose {
            renderer.paused = true
            paused = true
            renderer.clearInput()
            surface.onPause()
        }
    }
    LaunchedEffect(paused, track) {
        renderer.paused = paused
        if (paused) renderer.clearInput()
        surface.keepScreenOn = !paused
        surface.renderMode =
            if (paused) GLSurfaceView.RENDERMODE_WHEN_DIRTY
            else GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surface.requestRender()
    }
    if (mode == Experiment.MOTO && tilt && !paused) {
        DisposableEffect(context) {
            val sensors = context.getSystemService(SensorManager::class.java)
            val listener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val horizontal =
                            when (view.display?.rotation) {
                                DisplaySurface.ROTATION_90 -> -event.values[1]
                                DisplaySurface.ROTATION_180 -> -event.values[0]
                                DisplaySurface.ROTATION_270 -> event.values[1]
                                else -> event.values[0]
                            }
                        renderer.steer = (-horizontal / 4).coerceIn(-1f, 1f)
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
            sensors.registerListener(
                listener,
                sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
                SensorManager.SENSOR_DELAY_GAME,
            )
            onDispose { sensors.unregisterListener(listener) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF211942))) {
        AndroidView({ surface }, Modifier.fillMaxSize())
        Row(
            Modifier.fillMaxWidth()
                .background(Color.Black.copy(.5f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                hud.text,
                Modifier.weight(1f),
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
            if (!paused) {
                Text("${hud.fps} fps", color = Color.Cyan, fontSize = 12.sp)
                TextButton({ paused = true }) { Text("暂停", color = Color.White) }
            }
        }
        if (paused && !hud.failed) {
            Surface(
                Modifier.align(Alignment.Center).padding(16.dp).widthIn(max = 400.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Text(
                        when {
                            hud.ended ->
                                if (mode == Experiment.MOTO)
                                    "冲线 · ${hud.text.substringBefore('\n')}"
                                else "本局结束"
                            started -> "已暂停"
                            else -> mode.title
                        },
                        fontWeight = FontWeight.Black,
                        fontSize = 21.sp,
                    )
                    Text(
                        when (mode) {
                            Experiment.MOTO -> "按住油门加速，左右转向。靠近对手时出击，穿过金色加速门，拾取彩色补给，抢先跑完一圈。"
                            Experiment.ARENA -> "拖动左侧摇杆移动，按住连击自动瞄准。冲刺躲避，使用新星与日蚀清场。"
                            else -> "观察堆叠的方块与球体碰撞。切换重力或引爆冲击波。"
                        }
                    )
                    if (mode == Experiment.MOTO) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("海港", "都市", "太空").forEachIndexed { i, name ->
                                FilterChip(
                                    track == i,
                                    {
                                        track = i
                                        started = false
                                        renderer.reset(track)
                                        surface.requestRender()
                                    },
                                    { Text(name) },
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (started && !hud.ended) {
                            OutlinedButton({ paused = false }) { Text("继续") }
                        }
                        Button({
                            renderer.reset(track)
                            started = true
                            paused = false
                        }) {
                            Text(if (started) "重新开始" else "开始实验")
                        }
                    }
                }
            }
        } else if (!paused) {
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(.46f))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (mode) {
                    Experiment.PHYSICS -> {
                        Button({
                            zeroG = !zeroG
                            renderer.gravity = if (zeroG) 0f else -9.81f
                        }) {
                            Text(if (zeroG) "恢复重力" else "切换失重")
                        }
                        Pad("引爆", 1, renderer)
                    }
                    Experiment.ARENA -> {
                        Joystick(renderer)
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row {
                                Pad("冲刺", 2, renderer, hud.cooldowns.getOrNull(1) ?: 0)
                                Pad("日蚀", 8, renderer, hud.cooldowns.getOrNull(3) ?: 0)
                            }
                            Row {
                                Pad("连击", 1, renderer)
                                Pad("新星", 4, renderer, hud.cooldowns.getOrNull(2) ?: 0)
                            }
                        }
                    }
                    else ->
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                Pad("左击", 32, renderer)
                                Pad("右击", 64, renderer)
                                Pad("换招", 128, renderer)
                                Pad("道具", 256, renderer)
                                Pad("氮气", 16, renderer)
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                Pad("◀", 1, renderer)
                                Pad("▶", 2, renderer)
                                Spacer(Modifier.width(12.dp))
                                Pad("刹车", 8, renderer)
                                Pad("油门", 4, renderer)
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun Pad(label: String, bit: Int, renderer: GameRenderer, cooldown: Int = 0) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.padding(horizontal = 2.dp)
            .size(54.dp, 48.dp)
            .background(
                if (pressed) Color(0xFFFF9569)
                else if (cooldown > 0) Color(0xFFB3AEC7) else Color(0xFFB0F8E6),
                RoundedCornerShape(15.dp),
            )
            .semantics {
                role = Role.Button
                onClick {
                    renderer.input(bit, true)
                    renderer.input(bit, false)
                    true
                }
            }
            .pointerInput(bit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        renderer.input(bit, true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            renderer.input(bit, false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (cooldown > 0) "${cooldown}s" else label,
            color = Color(0xFF181529),
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
        )
    }
}

@Composable
private fun Joystick(renderer: GameRenderer) {
    var stick by remember { mutableStateOf(Offset.Zero) }
    Canvas(
        Modifier.size(108.dp).background(Color.White.copy(.16f), CircleShape).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                try {
                    do {
                        val point =
                            awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val offset = point.position - Offset(size.width / 2f, size.height / 2f)
                        stick = offset / max(offset.getDistance(), size.width * .34f)
                        renderer.steer = stick.x
                        renderer.forward = stick.y
                        point.consume()
                    } while (point.pressed)
                } finally {
                    stick = Offset.Zero
                    renderer.steer = 0f
                    renderer.forward = 0f
                }
            }
        }
    ) {
        drawCircle(Color(0xFFB0F8E6), size.width * .19f, center + stick * (size.width * .3f))
    }
}

package dev.wasmdemo.lab

import android.app.ActivityManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.Surface as DisplaySurface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.Locale
import kotlin.math.*

private val populations = listOf(50, 200, 600, 1200)

@Composable
fun GameScreen(mode: Experiment, sound: Boolean, tilt: Boolean, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    var hud by remember { mutableStateOf(Hud()) }
    var paused by remember { mutableStateOf(true) }
    var started by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    val store = remember { MotoStore(context.getSharedPreferences("motorush.v1", 0)) }
    var cfg by remember { mutableStateOf(store.setup()) }
    var plan by remember { mutableStateOf<RacePlan?>(null) }
    var density by remember { mutableIntStateOf(50) }
    var playback by remember { mutableFloatStateOf(1f) }
    var replayPaused by remember { mutableStateOf(false) }
    var replayOrbit by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf(sound) }
    val es3 = remember { context.getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion >= 0x30000 }
    val moto = mode == Experiment.MOTO
    val arena = mode == Experiment.ARENA
    var zeroG by remember { mutableStateOf(false) }
    var appResumed by remember { mutableStateOf(true) }
    val renderer = remember {
        GameRenderer(mode, context.assets, es3, store) { status, feedback ->
            view.post {
                if (!view.isAttachedToWindow || (!status.failed && status.generation != generation)) return@post
                hud = status
                if (status.ended && plan?.replay != true) paused = true
                if (feedback && !paused) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
        }
    }
    LaunchedEffect(cfg.quality) { renderer.qualityTier = cfg.quality }
    LaunchedEffect(replayOrbit) { renderer.replayOrbit = replayOrbit }

    val surface = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(if (es3) 3 else 2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }
    DisposableEffect(surface) {
        onDispose {
            surface.queueEvent { renderer.releaseGl() }
            surface.onPause()
            renderer.close()
        }
    }
    LifecycleResumeEffect(surface) {
        appResumed = true
        surface.onResume()
        surface.requestRender()
        onPauseOrDispose {
            appResumed = false
            renderer.paused = true
            paused = true
            renderer.clearInput()
            surface.onPause()
        }
    }
    val preview = moto && plan == null
    val podiumOrbit = moto && plan != null && plan?.replay != true && hud.ended
    val keepAnimating = appResumed && (preview || podiumOrbit || !paused || (plan?.replay == true && !replayPaused))
    LaunchedEffect(paused, replayPaused, generation, preview, podiumOrbit, appResumed) {
        renderer.paused = if (plan?.replay == true) replayPaused else (paused && !preview && !podiumOrbit)
        if (paused && !preview) renderer.clearInput()
        surface.keepScreenOn = keepAnimating && !preview
        surface.renderMode = if (keepAnimating) GLSurfaceView.RENDERMODE_CONTINUOUSLY else GLSurfaceView.RENDERMODE_WHEN_DIRTY
        surface.requestRender()
    }
    if (mode == Experiment.MOTO && tilt && !paused && plan?.replay != true) {
        DisposableEffect(context) {
            val sensors = context.getSystemService(SensorManager::class.java)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val horizontal = when (view.display?.rotation) {
                        DisplaySurface.ROTATION_90 -> -event.values[1]
                        DisplaySurface.ROTATION_180 -> -event.values[0]
                        DisplaySurface.ROTATION_270 -> event.values[1]
                        else -> event.values[0]
                    }
                    renderer.steer = (-horizontal / 4f).coerceIn(-1f, 1f)
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensors.registerListener(listener, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)
            onDispose { sensors.unregisterListener(listener) }
        }
    }

    fun reset(next: RacePlan?) {
        hud = Hud()
        generation++
        plan = next
        replayPaused = false
        replayOrbit = false
        started = !moto || next != null
        paused = !started
        renderer.reset(next, generation)
        surface.requestRender()
    }

    GameAudio(!paused && audio && plan?.replay != true, moto, hud)
    BackHandler(enabled = !paused && !preview) { paused = true }
    val focus = remember { FocusRequester() }
    LaunchedEffect(paused) { if (!paused) focus.requestFocus() }

    Box(
        Modifier.fillMaxSize().background(Color(0xFF0A0D1A)).onPreviewKeyEvent {
            val key = it.nativeKeyEvent
            val down = key.action == KeyEvent.ACTION_DOWN
            if (key.keyCode == KeyEvent.KEYCODE_P || key.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
                if (down && key.repeatCount == 0 && started && !hud.ended) paused = !paused
                return@onPreviewKeyEvent true
            }
            if (paused || plan?.replay == true) return@onPreviewKeyEvent false
            val bit = gameKey(mode, key.keyCode)
            if (bit == 0) return@onPreviewKeyEvent false
            if (!down || key.repeatCount == 0) renderer.input(bit, down)
            true
        }.focusRequester(focus).focusable()
    ) {
        AndroidView({ surface }, Modifier.fillMaxSize())

        if (preview || (arena && !paused)) {
            Box(Modifier.matchParentSize().pointerInput(mode) {
                detectDragGestures { change, delta ->
                    change.consume()
                    if (moto) {
                        renderer.angle += delta.x * 4f / size.width
                        surface.requestRender()
                    } else {
                        renderer.yaw -= delta.x * 4f / size.width
                        renderer.pitch = (renderer.pitch + delta.y * 2f / size.height).coerceIn(0.06f, 0.86f)
                    }
                }
            })
        }

        if (hud.failed) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(hud.text, color = Color.White, fontWeight = FontWeight.Bold)
                Button(onBack) { Text("返回") }
            }
        } else if (paused && moto) {
            MotoMenu(
                store = store, cfg = cfg, plan = plan, hud = hud, onBack = onBack,
                onModeFlags = { showTracks, detail ->
                    renderer.showTracks = showTracks
                    renderer.garageDetail = detail
                },
                update = {
                    cfg = it
                    store.save(it)
                    renderer.preview = it
                    renderer.qualityTier = it.quality
                    surface.requestRender()
                },
                start = { reset(it) },
                resume = { paused = false },
                home = { reset(null) },
            )
        } else if (paused) {
            // Arena / Physics paused overlay
            Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(14.dp)) {
                FloatingPill("‹ 返回", onClick = onBack)
            }
            Surface(
                Modifier.align(Alignment.Center).padding(18.dp).widthIn(max = 390.dp),
                shape = RoundedCornerShape(20.dp),
                color = panel,
                contentColor = Color.White,
                border = BorderStroke(1.dp, cyan.copy(0.32f)),
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        when {
                            hud.ended -> "战斗结束"
                            started -> "已暂停"
                            arena -> "绯晶术士  ·  暮光之城"
                            else -> mode.title
                        },
                        fontSize = 22.sp, fontWeight = FontWeight.Black, color = cyan,
                    )
                    if (arena) {
                        Text(
                            if (started) "击败 ${hud.kills} 只魔物  ·  击杀可恢复生命" else "左摇杆移动，拖动画面转向。按住连锁自动瞄准，闪现避袭，星环与日蚀清场。",
                            color = Color.White.copy(0.9f), fontSize = 13.sp, lineHeight = 19.sp,
                        )
                        Text("魔物上限", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Choices(listOf("50", "200", "600", "1200"), populations.indexOf(density)) {
                            density = populations[it]
                            renderer.density = density
                            surface.requestRender()
                        }
                    } else {
                        Text("观察 36 个堆叠方块与球体的刚体碰撞。支持切换失重与引爆冲击波。", fontSize = 13.sp, color = Color.White.copy(0.9f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (started && !hud.ended) {
                            OutlinedButton({ paused = false }, Modifier.weight(1f)) { Text("继续", color = cyan) }
                        }
                        Button(
                            { reset(null) },
                            Modifier.weight(1.2f),
                            colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = panel),
                        ) {
                            Text(if (started) "重新开始" else if (arena) "开始战斗" else "开始实验", fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        } else {
            // ACTIVE GAMEPLAY HUD
            if (hud.hurt) {
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0x88FF1838), Color.Transparent, Color.Transparent, Color(0x88FF1838)))))
            }

            // Projected floating rival tags in Moto race (compact, de-overlapped, max 4 ahead)
            if (moto && !plan!!.solo && hud.tags.isNotEmpty()) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wPx = constraints.maxWidth.toFloat()
                    val hPx = constraints.maxHeight.toFloat()
                    val placed = ArrayList<Pair<Float, Float>>(4)
                    for (tag in hud.tags.sortedBy { it.gapM }) {
                        if (placed.size >= 4) break
                        val sx = (tag.x * wPx).coerceIn(54f, wPx - 195f)
                        val sy = (tag.y * hPx).coerceIn(180f, hPx - 360f)
                        if (placed.any { (px, py) -> abs(sx - px) < 190f && abs(sy - py) < 58f }) continue
                        placed.add(sx to sy)
                        Box(
                            Modifier.offset { IntOffset((sx - 34f).roundToInt(), (sy - 20f).roundToInt()) }
                                .background(panel.copy(0.62f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(Modifier.size(5.dp).background(Color(tag.color or 0xFF000000.toInt()), CircleShape))
                                Text("${tag.name} ${tag.gapM}m", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Top HUD bar
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC090C19), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                when {
                    arena -> ArenaTopHud(hud, density, audio, onBack = { paused = true }, onAudio = { audio = !audio }, onPause = { paused = true }) {
                        density = populations[(populations.indexOf(density) + 1) % populations.size]
                        renderer.density = density
                    }
                    moto -> MotoTopHud(hud, plan!!, audio, onBack = { paused = true }, onAudio = { audio = !audio }, onPause = { paused = true })
                    else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FloatingPill("‹ 返回", onClick = onBack)
                        Spacer(Modifier.width(10.dp))
                        Text(hud.text, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        FloatingPill("暂停") { paused = true }
                    }
                }
            }

            // Center cues: Arena ready hint OR Moto start lights / reward banner
            if (arena && hud.ready) {
                Text(
                    "移动或施法开始战斗   ·   拖动画面转向",
                    Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.45f))
                        .background(panel.copy(0.76f), CircleShape)
                        .border(1.dp, cyan.copy(0.45f), CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
            }
            if (moto && hud.countdownLamp != 0) {
                StartTrafficLights(hud.countdownLamp, Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.48f)))
            }
            if (moto && hud.cue.isNotEmpty() && (hud.countdownLamp <= 0 || hud.cue == "已蓄力")) {
                Text(
                    hud.cue,
                    Modifier.align(androidx.compose.ui.BiasAlignment(0f, if (hud.countdownLamp != 0) -0.32f else -0.40f))
                        .background(panel.copy(0.78f), RoundedCornerShape(8.dp))
                        .border(1.dp, yellow.copy(0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    fontSize = 20.sp, color = yellow, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                )
            }

            // Bottom controls & Moto tachometer dial
            val touchAlpha = if (moto) cfg.opacity / 100f else 1f
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (mode) {
                    Experiment.PHYSICS -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Button({ zeroG = !zeroG; renderer.gravity = if (zeroG) 0f else -9.81f }) { Text(if (zeroG) "恢复重力" else "切换失重") }
                        Pad("引爆", 1, renderer)
                    }
                    Experiment.ARENA -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        Joystick(renderer)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SkillPad("闪现", 2, renderer, hud.cooldowns.getOrNull(1) ?: 0f, 3.0f, cyan, 1)
                                SkillPad("日蚀", 8, renderer, hud.cooldowns.getOrNull(3) ?: 0f, 8.0f, Color(0xFFFF6E91), 3)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SkillPad("连锁", 1, renderer, 0f, 1f, yellow, 0)
                                SkillPad("星环", 4, renderer, hud.cooldowns.getOrNull(2) ?: 0f, 5.0f, Color(0xFFD2B5FF), 2)
                            }
                        }
                    }
                    else -> if (plan?.replay == true) {
                        ReplayControls(
                            progress = hud.progress,
                            timer = hud.timer,
                            playing = !replayPaused,
                            speed = playback,
                            orbit = replayOrbit,
                            onSeek = { renderer.seek(it); surface.requestRender() },
                            onTogglePlay = { replayPaused = !replayPaused },
                            onSpeed = { playback = it; renderer.playback = it },
                            onOrbit = { replayOrbit = !replayOrbit },
                            onExit = { reset(null) },
                        )
                    } else {
                        Box(Modifier.fillMaxWidth()) {
                            // Centered compact tachometer dial above buttons
                            TachometerDial(hud.speed, hud.boost, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
                            Column(Modifier.fillMaxWidth().alpha(touchAlpha), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (plan?.solo == false) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Row { Pad("左击", 32, renderer); Pad("右击", 64, renderer) }
                                    Row {
                                        Pad(weapons[hud.weapon.coerceIn(0, 3)], 128, renderer)
                                        Pad(items[hud.item.coerceIn(0, 4)], 256, renderer, dimmed = hud.item == 0)
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                                    Row { Pad("◀", 1, renderer, wide = true); Pad("▶", 2, renderer, wide = true) }
                                    Row {
                                        Pad("刹车", 8, renderer)
                                        Pad("氮气", 16, renderer, wide = cfg.auto)
                                        if (!cfg.auto) Pad("油门", 4, renderer)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArenaTopHud(hud: Hud, density: Int, audio: Boolean, onBack: () -> Unit, onAudio: () -> Unit, onPause: () -> Unit, onCycleDensity: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FloatingPill("‹", onClick = onBack)
            // Health badge
            Row(
                Modifier.weight(1f).background(panel.copy(0.76f), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0xFFFF547A).copy(0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Canvas(Modifier.size(16.dp)) {
                    drawPath(Path().apply {
                        moveTo(size.width / 2f, 0f); lineTo(size.width, size.height / 2f)
                        lineTo(size.width / 2f, size.height); lineTo(0f, size.height / 2f); close()
                    }, Color(0xFF72FFF7))
                }
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("绯晶术士", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("${ceil(hud.hp).toInt()} / 100", color = Color(0xFFFF8AA6), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Meter(hud.hp, Color(0xFFFF4B7A), Modifier.fillMaxWidth().padding(top = 2.dp))
                }
            }
            // Kills + combo badge
            Column(horizontalAlignment = Alignment.End) {
                Text("击败 ${hud.kills}", color = yellow, fontSize = 13.sp, fontWeight = FontWeight.Black)
                if (hud.combo > 1) Text("×${hud.combo} 连击", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            FloatingPill(if (audio) "音" else "静", cyan, onAudio)
            FloatingPill("暂停", onClick = onPause)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "✦  ${hud.district}  ✦",
                Modifier.background(panel.copy(0.58f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = Color(0xFFFFD8A8), fontSize = 11.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                "${if (hud.fps > 0) "${hud.fps}" else "—"} FPS · Rust ${String.format(Locale.ROOT, "%.2f", hud.ms)} ms",
                Modifier.background(panel.copy(0.58f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
            )
            Text(
                "魔物 ${hud.live}/$density ▾",
                Modifier.clickable(onClick = onCycleDensity).background(panel.copy(0.68f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun MotoTopHud(hud: Hud, plan: RacePlan, audio: Boolean, onBack: () -> Unit, onAudio: () -> Unit, onPause: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FloatingPill("‹", onClick = onBack)
                if (plan.replay) {
                    Text("幽灵回放", color = cyan, fontWeight = FontWeight.Black, fontSize = 16.sp, fontStyle = FontStyle.Italic)
                } else if (plan.solo) {
                    Text("计时挑战", color = yellow, fontWeight = FontWeight.Black, fontSize = 15.sp, fontStyle = FontStyle.Italic)
                    hud.deltaMs?.let { d ->
                        Text("${if (d > 0) "+" else "−"}${abs(d)}ms", color = if (d > 0) coral else Color(0xFF42FFAA), fontSize = 13.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                    }
                } else {
                    Text("P${hud.position}/8", color = yellow, fontWeight = FontWeight.Black, fontSize = 19.sp, fontStyle = FontStyle.Italic)
                    Text("第 ${hud.lap}/${hud.laps} 圈", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Text(raceTime(hud.timer), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            if (!plan.replay) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Meter(hud.hp, Color(0xFFFF4B7A), Modifier.fillMaxWidth())
                        Text("耐久 ${hud.hp.toInt()}", color = Color.White.copy(0.78f), fontSize = 9.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Meter(hud.nitro, cyan, Modifier.fillMaxWidth())
                        Text("氮气 ${hud.nitro.toInt()}", color = cyan.copy(0.9f), fontSize = 9.sp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${if (hud.fps > 0) "${hud.fps}" else "—"} FPS · Rust ${String.format(Locale.ROOT, "%.2f", hud.ms)} ms", color = cyan.copy(0.9f), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FloatingPill(if (audio) "音" else "静", cyan, onAudio)
                FloatingPill("暂停", onClick = onPause)
            }
            hud.road?.let { TrackMap(it, hud.dots!!, hud.ghostDist) }
        }
    }
}

@Composable
private fun StartTrafficLights(lamp: Int, modifier: Modifier) {
    Row(
        modifier.background(Color(0xD80A0C16), RoundedCornerShape(14.dp))
            .border(1.dp, Color.White.copy(0.25f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val go = lamp < 0
        for (i in 3 downTo 1) {
            val lit = !go && lamp <= i
            val col = if (go) Color(0xFF39FF88) else if (lit) Color(0xFFFF2E4C) else Color(0xFF282032)
            Box(Modifier.size(22.dp).background(col, CircleShape).border(1.5.dp, Color.White.copy(0.35f), CircleShape))
        }
    }
}

@Composable
private fun TachometerDial(speedKmh: Int, boost: Boolean, modifier: Modifier) {
    val v = speedKmh / 3.6f
    val gear = min(6, 1 + (v / 13.7f).toInt())
    val rpm = min(1f, if (gear == 1) 0.105f + v * 0.062f else 0.51f + (v - (gear - 1) * 13.7f) * 0.458f / 13.7f)
    Box(modifier.size(86.dp, 72.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height * 0.62f
            val r = size.width * 0.41f
            drawCircle(Color(0xC2080A14), r * 1.15f, Offset(cx, cy))
            drawArc(Color.White.copy(0.22f), 148f, 244f, false, Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(4.2.dp.toPx(), cap = StrokeCap.Round))
            val segs = 24
            val lit = (segs * rpm).roundToInt()
            for (k in 0 until lit) {
                val frac = k.toFloat() / segs
                val segCol = when {
                    boost -> cyan
                    frac < 0.55f -> Color(0xFF00F0FF)
                    frac < 0.80f -> Color(0xFFFFB539)
                    else -> Color(0xFFFF4518)
                }
                drawArc(segCol, 148f + frac * 244f, 7.2f, false, Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(5.dp.toPx(), cap = StrokeCap.Butt))
            }
            val ang = (148f + 244f * rpm) * PI.toFloat() / 180f
            drawLine(Color(0xFFFF551C), Offset(cx + cos(ang) * r * 0.72f, cy + sin(ang) * r * 0.72f), Offset(cx + cos(ang) * r * 1.02f, cy + sin(ang) * r * 1.02f), 2.2.dp.toPx(), StrokeCap.Round)
        }
        Column(Modifier.padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("G$gear", color = if (boost) cyan else Color(0xFFFFB539), fontSize = 8.sp, fontWeight = FontWeight.Black)
            Text("$speedKmh", color = if (boost) cyan else yellow, fontSize = 18.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Text("KM/H", color = Color.White.copy(0.65f), fontSize = 6.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ReplayControls(
    progress: Float, timer: Float, playing: Boolean, speed: Float, orbit: Boolean,
    onSeek: (Float) -> Unit, onTogglePlay: () -> Unit, onSpeed: (Float) -> Unit, onOrbit: () -> Unit, onExit: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().background(panel.copy(0.86f), RoundedCornerShape(14.dp))
            .border(1.dp, cyan.copy(0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FloatingPill(if (playing) "暂停" else "播放", yellow, onTogglePlay)
            Slider(progress.coerceIn(0f, 1f), onSeek, Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = yellow, activeTrackColor = yellow))
            Text(raceTime(timer), color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val rates = listOf(0.5f, 1f, 2f)
            Box(Modifier.weight(1.3f)) {
                Choices(listOf("0.5×", "1×", "2×"), rates.indexOf(speed).coerceAtLeast(1)) { onSpeed(rates[it]) }
            }
            FloatingPill(if (orbit) "环绕视角" else "追车视角", cyan, onOrbit)
            FloatingPill("退出", onClick = onExit)
        }
    }
}

@Composable
private fun Meter(value: Float, color: Color, modifier: Modifier) {
    Box(modifier.height(5.dp).background(Color.White.copy(0.22f), CircleShape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((value / 100f).coerceIn(0f, 1f)).background(color, CircleShape))
    }
}

@Composable
private fun TrackMap(road: Road, dots: FloatArray, ghostDist: Float) {
    val map = remember(road) {
        val n = road.count
        val xs = FloatArray(n) { road.table[it * 7] }
        val zs = FloatArray(n) { road.table[it * 7 + 2] }
        val xMin = xs.min(); val zMin = zs.min()
        val span = max(xs.max() - xMin, zs.max() - zMin).coerceAtLeast(1f)
        val ox = (span - (xs.max() - xMin)) * 0.5f
        val oz = (span - (zs.max() - zMin)) * 0.5f
        List(n) { Offset((xs[it] - xMin + ox) / span, (zs[it] - zMin + oz) / span) }
    }
    Canvas(Modifier.size(78.dp).background(panel.copy(0.62f), RoundedCornerShape(10.dp)).border(1.dp, cyan.copy(0.25f), RoundedCornerShape(10.dp)).padding(8.dp)) {
        val p = Path()
        for (i in map.indices step 8) {
            val v = map[i] * size.width
            if (i == 0) p.moveTo(v.x, v.y) else p.lineTo(v.x, v.y)
        }
        p.close()
        drawPath(p, Color.White.copy(0.85f), style = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round))
        if (ghostDist >= 0f) {
            val gi = ((road.wrap(ghostDist) / road.step).toInt()) % map.size
            drawCircle(cyan, 4.dp.toPx(), map[gi] * size.width)
        }
        for (i in dots.indices.reversed()) {
            val idx = ((road.wrap(dots[i]) / road.step).toInt()) % map.size
            drawCircle(if (i == 0) yellow else Color(0xFFFF4268), if (i == 0) 4.2.dp.toPx() else 2.2.dp.toPx(), map[idx] * size.width)
        }
    }
}

@Composable
private fun SkillPad(label: String, bit: Int, renderer: GameRenderer, cooldown: Float, maxCd: Float, tint: Color, iconKind: Int) {
    var pressed by remember { mutableStateOf(false) }
    val cooling = cooldown > 0.05f
    Box(
        Modifier.size(62.dp)
            .background(if (pressed) tint.copy(0.88f) else panel.copy(0.82f), CircleShape)
            .border(if (pressed) 2.5.dp else 1.5.dp, tint.copy(if (cooling) 0.35f else 0.92f), CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick { renderer.input(bit, true); renderer.input(bit, false); true }
            }
            .pointerInput(bit) {
                detectTapGestures(onPress = {
                    pressed = true; renderer.input(bit, true)
                    try { tryAwaitRelease() } finally { pressed = false; renderer.input(bit, false) }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        if (cooling) {
            Canvas(Modifier.fillMaxSize().padding(2.dp)) {
                val sweep = (cooldown / maxCd).coerceIn(0f, 1f) * 360f
                drawArc(tint.copy(0.38f), -90f, sweep, true)
            }
            Text(String.format(Locale.ROOT, "%.1f", cooldown), color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(20.dp)) {
                    val col = if (pressed) panel else tint
                    val w = size.width; val h = size.height
                    when (iconKind) {
                        0 -> drawPath(Path().apply {
                            moveTo(w * 0.6f, 0f); lineTo(w * 0.2f, h * 0.55f); lineTo(w * 0.52f, h * 0.55f)
                            lineTo(w * 0.38f, h); lineTo(w * 0.82f, h * 0.42f); lineTo(w * 0.5f, h * 0.42f); close()
                        }, col)
                        1 -> {
                            drawLine(col, Offset(w * 0.1f, h * 0.3f), Offset(w * 0.85f, h * 0.3f), 2.2.dp.toPx(), StrokeCap.Round)
                            drawLine(col, Offset(w * 0.25f, h * 0.58f), Offset(w * 0.95f, h * 0.58f), 2.2.dp.toPx(), StrokeCap.Round)
                            drawLine(col, Offset(w * 0.05f, h * 0.82f), Offset(w * 0.65f, h * 0.82f), 2.2.dp.toPx(), StrokeCap.Round)
                        }
                        2 -> {
                            drawCircle(col, w * 0.42f, style = Stroke(2.dp.toPx()))
                            drawCircle(col, w * 0.18f)
                        }
                        else -> {
                            drawCircle(col, w * 0.24f)
                            for (k in 0 until 8) {
                                val a = k * PI.toFloat() / 4f
                                drawLine(col, Offset(w / 2f + cos(a) * w * 0.34f, h / 2f + sin(a) * h * 0.34f), Offset(w / 2f + cos(a) * w * 0.5f, h / 2f + sin(a) * h * 0.5f), 2.dp.toPx(), StrokeCap.Round)
                            }
                        }
                    }
                }
                Text(label, color = if (pressed) panel else tint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun Pad(label: String, bit: Int, renderer: GameRenderer, wide: Boolean = false, dimmed: Boolean = false) {
    var pressed by remember { mutableStateOf(false) }
    val tint = when (label) {
        "刹车" -> Color(0xFFFF7A98)
        "氮气", "油门" -> yellow
        else -> cyan
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.padding(horizontal = 2.5.dp)
            .size(if (wide) 58.dp else 50.dp, 48.dp)
            .background(if (pressed) tint else panel.copy(if (dimmed) 0.45f else 0.78f), shape)
            .border(if (pressed) 2.dp else 1.2.dp, tint.copy(if (dimmed) 0.3f else 0.88f), shape)
            .semantics {
                role = Role.Button
                onClick { renderer.input(bit, true); renderer.input(bit, false); true }
            }
            .pointerInput(bit) {
                detectTapGestures(onPress = {
                    pressed = true; renderer.input(bit, true)
                    try { tryAwaitRelease() } finally { pressed = false; renderer.input(bit, false) }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (pressed) panel else tint.copy(if (dimmed) 0.45f else 1f), fontWeight = FontWeight.Black, fontSize = 14.sp)
    }
}

@Composable
private fun Joystick(renderer: GameRenderer) {
    var stick by remember { mutableStateOf(Offset.Zero) }
    Canvas(
        Modifier.size(116.dp).background(panel.copy(0.45f), CircleShape)
            .border(1.5.dp, cyan.copy(0.75f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = down.position - Offset(size.width / 2f, size.height / 2f)
                    stick = start / max(start.getDistance(), size.width * 0.34f)
                    renderer.steer = stick.x; renderer.forward = stick.y
                    try {
                        do {
                            val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val offset = point.position - Offset(size.width / 2f, size.height / 2f)
                            stick = offset / max(offset.getDistance(), size.width * 0.34f)
                            renderer.steer = stick.x; renderer.forward = stick.y
                            point.consume()
                        } while (point.pressed)
                    } finally {
                        stick = Offset.Zero; renderer.steer = 0f; renderer.forward = 0f
                    }
                }
            }
    ) {
        drawCircle(cyan.copy(0.18f), size.width * 0.32f, center)
        drawCircle(Color(0xE6B0F8E6), size.width * 0.19f, center + stick * (size.width * 0.3f))
    }
}

internal fun gameKey(mode: Experiment, key: Int): Int {
    val arena = mode == Experiment.ARENA
    if (!arena && mode != Experiment.MOTO) return 0
    return when (key) {
        KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT -> if (arena) 16 else 1
        KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> if (arena) 32 else 2
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_R2 -> if (arena) 64 else 4
        KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_L2 -> if (arena) 128 else 8
        KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_BUTTON_L1 -> if (arena) 1 else 32
        KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_BUTTON_R1 -> if (arena) 8 else 64
        KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_BUTTON_A -> if (arena) 1 else 16
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_BUTTON_B -> if (arena) 2 else 256
        KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_BUTTON_Y -> if (arena) 8 else 128
        KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_BUTTON_X -> if (arena) 4 else 256
        else -> 0
    }
}

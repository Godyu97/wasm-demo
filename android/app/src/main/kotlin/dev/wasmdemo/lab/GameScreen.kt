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
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

private val populations = listOf(50, 200, 600, 1200)

// Fine-grained observable state holder so 85ms telemetry ticks only recompose
// the tiny HUD leaves that read each changed field instead of the whole GameScreen.
@Stable
internal class HudState {
    var text by mutableStateOf("")
    var fps by mutableIntStateOf(0)
    var ms by mutableFloatStateOf(0f)
    var scale by mutableFloatStateOf(1f)
    var ended by mutableStateOf(false)
    var endedWon by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var result by mutableStateOf<RaceResult?>(null)
    var ready by mutableStateOf(false)
    var district by mutableStateOf("")
    var kills by mutableIntStateOf(0)
    var combo by mutableIntStateOf(0)
    var live by mutableIntStateOf(0)
    var cooldowns by mutableStateOf<List<Float>>(emptyList())
    var cue by mutableStateOf("")
    var corner by mutableStateOf("")
    var brake by mutableStateOf(false)
    var apexes by mutableStateOf("")
    var countdownLamp by mutableIntStateOf(0)
    var hp by mutableFloatStateOf(100f)
    var nitro by mutableFloatStateOf(0f)
    var driftCharge by mutableFloatStateOf(0f)
    var hurt by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var speed by mutableIntStateOf(0)
    var boost by mutableStateOf(false)
    var slip by mutableFloatStateOf(0f)
    var timer by mutableFloatStateOf(0f)
    var position by mutableIntStateOf(1)
    var lap by mutableIntStateOf(1)
    var laps by mutableIntStateOf(1)
    var weapon by mutableIntStateOf(0)
    var item by mutableIntStateOf(0)
    var road by mutableStateOf<Road?>(null)
    var dots by mutableStateOf<FloatArray?>(null)
    var ghostDist by mutableFloatStateOf(-1f)
    var tags by mutableStateOf<List<RiderTag>>(emptyList())
    var history by mutableStateOf(floatArrayOf())
    var deltaMs by mutableStateOf<Int?>(null)
    var firstFrame by mutableStateOf(false)
    var online by mutableStateOf(false)
    var pingMs by mutableIntStateOf(0)
    var graceLeft by mutableFloatStateOf(0f)
    var localFinished by mutableStateOf(false)
    var spectatingName by mutableStateOf("")
    var gapAheadM by mutableIntStateOf(-1)
    var gapBehindM by mutableIntStateOf(-1)
    var activeMask by mutableIntStateOf(0xFF)
    var activeCount by mutableIntStateOf(8)
    var dotColors by mutableStateOf<IntArray?>(null)
    var localSlot by mutableIntStateOf(0)
    var viewSlot by mutableIntStateOf(0)
    var combatEnabled by mutableStateOf(true)
    var audioHud by mutableStateOf(Hud())
    private var lastAudioSpeed = -10
    private var lastAudioSlip = -1f
    private var lastAudioBoost = false
    private var lastAudioEnded = false

    fun reset() {
        text = ""
        fps = 0
        ms = 0f
        ended = false
        endedWon = false
        failed = false
        result = null
        ready = false
        district = ""
        kills = 0
        combo = 0
        live = 0
        cooldowns = emptyList()
        cue = ""
        corner = ""
        brake = false
        apexes = ""
        countdownLamp = 0
        hp = 100f
        nitro = 0f
        driftCharge = 0f
        hurt = false
        progress = 0f
        speed = 0
        boost = false
        slip = 0f
        timer = 0f
        position = 1
        lap = 1
        laps = 1
        weapon = 0
        item = 0
        road = null
        dots = null
        ghostDist = -1f
        tags = emptyList()
        history = floatArrayOf()
        deltaMs = null
        online = false
        pingMs = 0
        graceLeft = 0f
        localFinished = false
        spectatingName = ""
        gapAheadM = -1
        gapBehindM = -1
        activeMask = 0xFF
        activeCount = 8
        dotColors = null
        localSlot = 0
        viewSlot = 0
        combatEnabled = true
        audioHud = Hud()
        lastAudioSpeed = -10
        lastAudioSlip = -1f
        lastAudioBoost = false
        lastAudioEnded = false
    }

    fun apply(h: Hud) {
        if (text != h.text) text = h.text
        if (fps != h.fps) fps = h.fps
        if (abs(ms - h.ms) >= 0.01f) ms = h.ms
        if (ended != h.ended) ended = h.ended
        if (endedWon != h.endedWon) endedWon = h.endedWon
        if (failed != h.failed) failed = h.failed
        if (result !== h.result) result = h.result
        if (ready != h.ready) ready = h.ready
        if (district != h.district) district = h.district
        if (kills != h.kills) kills = h.kills
        if (combo != h.combo) combo = h.combo
        if (live != h.live) live = h.live
        if (cooldowns != h.cooldowns) cooldowns = h.cooldowns
        if (cue != h.cue) cue = h.cue
        if (corner != h.corner) corner = h.corner
        if (brake != h.brake) brake = h.brake
        if (apexes != h.apexes) apexes = h.apexes
        if (countdownLamp != h.countdownLamp) countdownLamp = h.countdownLamp
        if (abs(hp - h.hp) >= 0.2f || h.hp <= 0f || h.hp >= 100f) hp = h.hp
        if (abs(nitro - h.nitro) >= 0.2f || h.nitro <= 0f || h.nitro >= 100f) nitro = h.nitro
        if (abs(driftCharge - h.driftCharge) >= 0.01f || h.driftCharge == 0f) driftCharge = h.driftCharge
        if (hurt != h.hurt) hurt = h.hurt
        if (abs(progress - h.progress) >= 0.002f || h.ended) progress = h.progress
        if (speed != h.speed) speed = h.speed
        if (boost != h.boost) boost = h.boost
        if (abs(slip - h.slip) >= 0.02f) slip = h.slip
        if (abs(timer - h.timer) >= 0.01f || h.timer == 0f) timer = h.timer
        if (position != h.position) position = h.position
        if (lap != h.lap) lap = h.lap
        if (laps != h.laps) laps = h.laps
        if (weapon != h.weapon) weapon = h.weapon
        if (item != h.item) item = h.item
        if (road !== h.road) road = h.road
        dots = h.dots
        if (ghostDist != h.ghostDist) ghostDist = h.ghostDist
        if (tags.isNotEmpty() || h.tags.isNotEmpty()) tags = h.tags
        if (h.history.isNotEmpty()) history = h.history
        if (deltaMs != h.deltaMs) deltaMs = h.deltaMs
        if (online != h.online) online = h.online
        if (pingMs != h.pingMs) pingMs = h.pingMs
        if (abs(graceLeft - h.graceLeft) >= 0.05f || h.graceLeft == 0f) graceLeft = h.graceLeft
        if (localFinished != h.localFinished) localFinished = h.localFinished
        if (spectatingName != h.spectatingName) spectatingName = h.spectatingName
        if (gapAheadM != h.gapAheadM) gapAheadM = h.gapAheadM
        if (gapBehindM != h.gapBehindM) gapBehindM = h.gapBehindM
        if (activeMask != h.activeMask) activeMask = h.activeMask
        if (activeCount != h.activeCount) activeCount = h.activeCount
        if (h.dotColors != null) dotColors = h.dotColors
        if (localSlot != h.localSlot) localSlot = h.localSlot
        if (viewSlot != h.viewSlot) viewSlot = h.viewSlot
        if (combatEnabled != h.combatEnabled) combatEnabled = h.combatEnabled

        val audioChanged = h.events != 0 || h.tone != 0 || h.ended != lastAudioEnded ||
            h.boost != lastAudioBoost || abs(h.speed - lastAudioSpeed) >= 2 ||
            abs(h.slip - lastAudioSlip) >= 0.04f
        if (audioChanged) {
            lastAudioSpeed = h.speed
            lastAudioSlip = h.slip
            lastAudioBoost = h.boost
            lastAudioEnded = h.ended
            audioHud = h
        }
    }

    fun toMenuHud(): Hud = Hud(
        text = text,
        fps = fps,
        ended = ended,
        failed = failed,
        result = result,
        apexes = apexes,
        timer = timer,
        history = history,
        endedWon = endedWon,
        driftCharge = driftCharge,
    )
}

// Dynamic internal GL resolution scaler (0.72x..1.0x) via holder.setFixedSize.
// Keeps Compose HUD at full native display resolution while relieving GPU fill-rate on slower devices.
private class DynamicScaler(
    private val surface: GLSurfaceView,
    private val onScaleChanged: (Float) -> Unit,
) {
    private var nativeW = 0
    private var nativeH = 0
    private var appliedW = 0
    private var appliedH = 0
    private var currentScale = 1f
    private var maxScale = 1f
    private var lowStreak = 0
    private var highStreak = 0
    private var lastChangeNs = 0L
    private var qualityTier = 2

    fun onLayout(w: Int, h: Int) {
        if (w < 320 || h < 320) return
        if (w == nativeW && h == nativeH) return
        nativeW = w
        nativeH = h
        configureInitial(qualityTier, force = true)
    }

    fun setQuality(tier: Int) {
        if (qualityTier == tier && appliedW > 0) return
        qualityTier = tier
        if (nativeW > 0 && nativeH > 0) configureInitial(tier, force = true)
    }

    private fun configureInitial(tier: Int, force: Boolean) {
        val pixels = nativeW.toLong() * nativeH.toLong()
        maxScale = when (tier) {
            0 -> 0.82f
            1 -> 0.90f
            else -> 1.0f
        }
        val initial = when (tier) {
            0 -> 0.74f
            1 -> 0.84f
            2 -> if (pixels > 2_200_000L) 0.88f else 1.0f
            else -> 1.0f
        }.coerceIn(MIN_SCALE, maxScale)
        if (force || currentScale > maxScale) {
            lowStreak = 0
            highStreak = 0
            apply(initial)
        }
    }

    fun onFpsSample(fps: Int) {
        if (nativeW == 0 || nativeH == 0 || fps <= 0) return
        val now = System.nanoTime()
        if (now - lastChangeNs < COOLDOWN_NS) return
        when {
            fps < 30 -> {
                lowStreak = 0
                highStreak = 0
                apply((currentScale - 0.08f).coerceAtLeast(MIN_SCALE))
            }
            fps < 42 -> {
                lowStreak++
                highStreak = 0
                if (lowStreak >= 2) {
                    lowStreak = 0
                    apply((currentScale - 0.06f).coerceAtLeast(MIN_SCALE))
                }
            }
            fps >= 54 -> {
                highStreak++
                lowStreak = 0
                if (highStreak >= 4 && currentScale < maxScale - 0.005f) {
                    highStreak = 0
                    apply((currentScale + 0.04f).coerceAtMost(maxScale))
                }
            }
            else -> {
                lowStreak = 0
                highStreak = 0
            }
        }
    }

    private fun apply(scale: Float) {
        val clamped = scale.coerceIn(MIN_SCALE, maxScale)
        val w = ((nativeW * clamped).roundToInt() and 1.inv()).coerceAtLeast(320)
        val h = ((nativeH * clamped).roundToInt() and 1.inv()).coerceAtLeast(320)
        currentScale = clamped
        lastChangeNs = System.nanoTime()
        if (abs(w - appliedW) < 4 && abs(h - appliedH) < 4) return
        appliedW = w
        appliedH = h
        if (surface.isAttachedToWindow) {
            surface.holder.setFixedSize(w, h)
            onScaleChanged(clamped)
        }
    }

    companion object {
        private const val MIN_SCALE = 0.72f
        private const val COOLDOWN_NS = 2_000_000_000L
    }
}

@Composable
fun GameScreen(
    mode: Experiment,
    sound: Boolean,
    tilt: Boolean,
    onBack: () -> Unit = {},
    initialRoomKey: String? = null,
    onConsumeRoomKey: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val view = LocalView.current
    val moto = mode == Experiment.MOTO
    val session = if (moto) viewModel<RaceSession>() else null
    LaunchedEffect(session) { session?.online?.bind(context) }
    val onlineState by (session?.online?.state?.collectAsState() ?: remember { mutableStateOf(OnlineUiState()) })
    val round = session?.round
    val onlineRound = session?.onlineRound
    val plan = round?.plan ?: onlineRound?.plan
    val isOnlineRace = moto && onlineRound != null
    val hudState = remember { HudState() }
    var paused by remember { mutableStateOf(true) }
    var onlineMenuOpen by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(plan != null) }
    var generation by remember { mutableIntStateOf(session?.generation ?: 0) }
    val store = remember { MotoStore(context.getSharedPreferences("motorush.v1", 0)) }
    var cfg by remember { mutableStateOf(store.setup()) }
    var density by remember { mutableIntStateOf(50) }
    var playback by remember(round) { mutableFloatStateOf(round?.playback ?: 1f) }
    var replayPaused by remember { mutableStateOf(false) }
    var replayOrbit by remember(round) { mutableStateOf(round?.replayOrbit ?: false) }
    var audio by remember { mutableStateOf(sound) }
    val es3 = remember { context.getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion >= 0x30000 }
    val arena = mode == Experiment.ARENA
    var zeroG by remember { mutableStateOf(false) }
    var appResumed by remember { mutableStateOf(true) }
    val surfaceResumed = remember { AtomicBoolean(true) }
    val disposed = remember { AtomicBoolean(false) }
    val scalerHolder = remember { arrayOfNulls<DynamicScaler>(1) }
    val renderer = remember {
        GameRenderer(
            mode = mode,
            assets = context.assets,
            instanced = es3,
            store = store,
            session = session,
            onFirstFrame = {
                view.post {
                    if (!disposed.get() && view.isAttachedToWindow) hudState.firstFrame = true
                }
            },
            onFpsSample = { fps ->
                view.post {
                    if (!disposed.get() && view.isAttachedToWindow && !paused) scalerHolder[0]?.onFpsSample(fps)
                }
            },
        ) { status, feedback ->
            view.post {
                if (disposed.get() || !view.isAttachedToWindow || (!status.failed && status.generation != generation)) return@post
                hudState.apply(status)
                if (status.ended && !status.online && session?.round?.plan?.replay != true) paused = true
                if (feedback && (!paused || status.online)) {
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
        }
    }

    val surface = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(if (es3) 3 else 2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            val scaler = DynamicScaler(this) { s -> hudState.scale = s }
            scalerHolder[0] = scaler
            addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                scaler.onLayout(right - left, bottom - top)
            }
        }
    }
    LaunchedEffect(cfg.quality) {
        renderer.qualityTier = cfg.quality
        scalerHolder[0]?.setQuality(cfg.quality)
    }
    LaunchedEffect(onlineMenuOpen) {
        renderer.onlineMenuOpen = onlineMenuOpen
    }
    DisposableEffect(session, surface) {
        session?.online?.setHooks(
            onRaceLoading = { loading ->
                view.post {
                    if (disposed.get() || !view.isAttachedToWindow) return@post
                    hudState.reset()
                    onlineMenuOpen = false
                    generation = renderer.startOnline(loading, cfg)
                    started = true
                    paused = false
                    surface.requestRender()
                }
            },
            onRaceEnded = {
                view.post {
                    if (disposed.get() || !view.isAttachedToWindow) return@post
                    val phase = session.online.state.value.phase
                    if (phase == RoomPhase.LOBBY || phase == RoomPhase.CLOSED) {
                        onlineMenuOpen = false
                        generation = renderer.clearOnline()
                        hudState.reset()
                        started = false
                        paused = true
                        surface.requestRender()
                    }
                }
            },
        )
        onDispose {
            session?.online?.setHooks(null, null)
        }
    }
    LaunchedEffect(onlineState.phase) {
        if (!moto) return@LaunchedEffect
        when (onlineState.phase) {
            RoomPhase.RESULTS -> {
                onlineMenuOpen = false
                renderer.clearInput()
            }
            RoomPhase.LOBBY, RoomPhase.CLOSED -> {
                if (session?.onlineRound != null) {
                    onlineMenuOpen = false
                    generation = renderer.clearOnline()
                    hudState.reset()
                    started = false
                    paused = true
                    surface.requestRender()
                }
            }
            else -> Unit
        }
    }
    DisposableEffect(surface) {
        onDispose {
            disposed.set(true)
            // Only queue GL teardown if the GLThread is active; releaseGl() also checks EGL context.
            if (surfaceResumed.get()) {
                surface.queueEvent { renderer.releaseGl() }
            }
            surface.onPause()
            renderer.close()
        }
    }
    LifecycleResumeEffect(surface) {
        appResumed = true
        surfaceResumed.set(true)
        surface.onResume()
        surface.requestRender()
        onPauseOrDispose {
            appResumed = false
            surfaceResumed.set(false)
            renderer.paused = true
            if (!isOnlineRace) paused = true
            renderer.clearInput()
            // Once onPause returns the GL thread can no longer delete the old
            // scene. Queue deletion before detaching on a configuration change.
            if (activity?.isChangingConfigurations == true || activity?.isFinishing == true) {
                surface.preserveEGLContextOnPause = false
                surface.queueEvent { renderer.releaseGl() }
            }
            surface.onPause()
        }
    }
    val preview = moto && plan == null
    val raceEnded by remember { derivedStateOf { hudState.ended } }
    val podiumOrbit = plan != null && !plan.replay && !isOnlineRace && raceEnded
    val keepAnimating = appResumed && (preview || podiumOrbit || isOnlineRace || (!paused && !replayPaused))
    LaunchedEffect(paused, replayPaused, generation, preview, podiumOrbit, isOnlineRace, appResumed) {
        renderer.paused = !keepAnimating
        if (!keepAnimating) renderer.clearInput()
        surface.keepScreenOn = keepAnimating && !preview
        surface.renderMode = if (keepAnimating) GLSurfaceView.RENDERMODE_CONTINUOUSLY else GLSurfaceView.RENDERMODE_WHEN_DIRTY
        surface.requestRender()
    }
    if (mode == Experiment.MOTO && tilt && (!paused || isOnlineRace) && !onlineMenuOpen && plan?.replay != true) {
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
        hudState.reset()
        generation = renderer.reset(next)
        replayPaused = false
        started = !moto || next != null
        paused = !started
        surface.requestRender()
    }

    GameAudioHost((!paused || isOnlineRace) && audio && plan?.replay != true && onlineState.phase != RoomPhase.RESULTS, moto, hudState, cfg.engineVol, cfg.musicVol, cfg.sfxVol)
    BackHandler(enabled = (!paused || isOnlineRace) && !preview) {
        if (isOnlineRace) {
            if (onlineState.phase != RoomPhase.RESULTS) onlineMenuOpen = !onlineMenuOpen
        } else {
            paused = true
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(paused, isOnlineRace, onlineMenuOpen) { if ((!paused || isOnlineRace) && !onlineMenuOpen) focus.requestFocus() }

    val failed by remember { derivedStateOf { hudState.failed } }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0A0D1A)).onPreviewKeyEvent {
            val key = it.nativeKeyEvent
            val down = key.action == KeyEvent.ACTION_DOWN
            if (key.keyCode == KeyEvent.KEYCODE_P || key.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
                if (down && key.repeatCount == 0 && started && !hudState.ended) {
                    if (isOnlineRace) onlineMenuOpen = !onlineMenuOpen else paused = !paused
                }
                return@onPreviewKeyEvent true
            }
            if ((paused && !isOnlineRace) || onlineMenuOpen || plan?.replay == true) return@onPreviewKeyEvent false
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

        if (failed) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(hudState.text, color = Color.White, fontWeight = FontWeight.Bold)
                Button(onBack) { Text("返回") }
            }
        } else if (paused && moto && !isOnlineRace) {
            MotoMenu(
                store = store, cfg = cfg, plan = plan, hud = hudState.toMenuHud(), onBack = onBack,
                onModeFlags = { showTracks, detail ->
                    renderer.showTracks = showTracks
                    renderer.garageDetail = detail
                },
                update = {
                    cfg = it
                    store.save(it)
                    renderer.preview = it
                    renderer.qualityTier = it.quality
                    scalerHolder[0]?.setQuality(it.quality)
                    surface.requestRender()
                },
                start = { reset(it) },
                resume = { paused = false },
                home = { reset(null) },
                onlineController = session?.online,
                onlineState = onlineState,
                initialRoomKey = initialRoomKey,
                onConsumeRoomKey = onConsumeRoomKey,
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
                            raceEnded -> "战斗结束"
                            started -> "已暂停"
                            arena -> "绯晶术士  ·  暮光之城"
                            else -> mode.title
                        },
                        fontSize = 22.sp, fontWeight = FontWeight.Black, color = cyan,
                    )
                    if (arena) {
                        Text(
                            if (started) "击败 ${hudState.kills} 只魔物  ·  击杀可恢复生命" else "左摇杆移动，拖动画面转向。按住连锁自动瞄准，闪现避袭，星环与日蚀清场。",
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
                        if (started && !raceEnded) {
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
            // ACTIVE GAMEPLAY HUD — every high-frequency field is read inside its own scoped sub-composable.
            HurtAndLowHpOverlay(hudState, warnLowHp = moto && plan?.replay != true, Modifier.matchParentSize())

            if (moto && !plan!!.solo) {
                RivalTagsOverlay(hudState)
            }

            // Top HUD bar
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC090C19), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                when {
                    arena -> ArenaTopHud(hudState, density, audio, onBack = { paused = true }, onAudio = { audio = !audio }, onPause = { paused = true }) {
                        density = populations[(populations.indexOf(density) + 1) % populations.size]
                        renderer.density = density
                    }
                    moto -> MotoTopHud(
                        state = hudState,
                        plan = plan!!,
                        showFps = cfg.showFps,
                        audio = audio,
                        zh = onlineState.zh,
                        onBack = { if (isOnlineRace) onlineMenuOpen = true else paused = true },
                        onAudio = { audio = !audio },
                        onPause = { if (isOnlineRace) onlineMenuOpen = true else paused = true },
                    )
                    else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FloatingPill("‹ 返回", onClick = onBack)
                        Spacer(Modifier.width(10.dp))
                        PhysicsHeaderText(hudState, Modifier.weight(1f))
                        FloatingPill("暂停") { paused = true }
                    }
                }
            }

            // Center cues: Arena ready hint OR Moto start lights / reward banner
            if (arena) {
                ArenaReadyHint(hudState, Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.45f)))
            }
            if (moto) {
                MotoCenterCues(hudState)
                if (isOnlineRace && hudState.graceLeft > 0f && onlineState.phase != RoomPhase.RESULTS) {
                    FinishGraceBanner(
                        graceLeft = hudState.graceLeft,
                        leaderName = onlineState.graceLeaderNickname,
                        zh = onlineState.zh,
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp),
                    )
                }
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
                        ArenaSkillCluster(hudState, renderer)
                    }
                    else -> if (plan?.replay == true) {
                        ReplayControlsHost(
                            state = hudState,
                            playing = !replayPaused,
                            speed = playback,
                            orbit = replayOrbit,
                            onSeek = { renderer.seek(it); surface.requestRender() },
                            onTogglePlay = { replayPaused = !replayPaused },
                            onSpeed = { playback = it; round!!.playback = it },
                            onOrbit = { replayOrbit = !replayOrbit; round!!.replayOrbit = replayOrbit; surface.requestRender() },
                            onExit = { reset(null) },
                        )
                    } else if (isOnlineRace && hudState.localFinished) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            SpectateControlBar(
                                spectatingName = hudState.spectatingName,
                                zh = onlineState.zh,
                                onPrev = { session.onlineRound?.cycleSpectate(-1) },
                                onNext = { session.onlineRound?.cycleSpectate(1) },
                            )
                        }
                    } else {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val hideCombat = plan?.solo == true || (hudState.online && !hudState.combatEnabled)
                            val gauge = when {
                                maxWidth >= 620.dp -> Modifier.align(Alignment.BottomEnd).padding(end = 280.dp, bottom = 6.dp)
                                maxWidth >= 480.dp -> Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                                else -> Modifier.align(Alignment.BottomEnd).padding(bottom = if (hideCombat) 78.dp else 128.dp)
                            }
                            DriftChargeOverlay(
                                state = hudState,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (maxWidth >= 480.dp) 86.dp else 72.dp),
                            )
                            TachometerOverlay(hudState, gauge)
                            MotoPadsHost(cfg, hideCombat, hudState, renderer,
                                Modifier.align(Alignment.BottomCenter).alpha(touchAlpha))
                        }
                    }
                }
            }

            if (isOnlineRace) {
                when {
                    onlineState.phase == RoomPhase.LOADING -> {
                        OnlineLoadingOverlay(onlineState, Modifier.matchParentSize())
                    }
                    onlineState.phase == RoomPhase.RESULTS && onlineState.raceFinished != null -> {
                        OnlineResultsOverlay(
                            ui = onlineState,
                            finished = onlineState.raceFinished!!,
                            onReturnLobby = { session.online.returnLobby() },
                            onLeaveRoom = {
                                session.online.leaveRoom()
                                onlineMenuOpen = false
                                generation = renderer.clearOnline()
                                hudState.reset()
                                started = false
                                paused = true
                                surface.requestRender()
                            },
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                    onlineMenuOpen -> {
                        OnlinePauseOverlay(
                            ui = onlineState,
                            audio = audio,
                            onToggleAudio = { audio = !audio },
                            onResume = { onlineMenuOpen = false },
                            onLeave = {
                                session.online.leaveRoom()
                                onlineMenuOpen = false
                                generation = renderer.clearOnline()
                                hudState.reset()
                                started = false
                                paused = true
                                surface.requestRender()
                            },
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
        }

        // Loading overlay shown until the first GL frame renders cleanly.
        LoadingOverlayHost(mode, hudState, Modifier.matchParentSize())
    }
}

@Composable
private fun GameAudioHost(
    playing: Boolean,
    motor: Boolean,
    state: HudState,
    engineVol: Float,
    musicVol: Float,
    sfxVol: Float,
) {
    GameAudio(playing, motor, state.audioHud, engineVol, musicVol, sfxVol)
}

@Composable
private fun LoadingOverlayHost(mode: Experiment, state: HudState, modifier: Modifier) {
    val visible = !state.firstFrame && !state.failed
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        exit = fadeOut(animationSpec = tween(220)),
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xFF070A16)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (mode == Experiment.MOTO) "MOTO RUSH" else mode.title,
                    color = if (mode == Experiment.MOTO) yellow else cyan,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    fontStyle = if (mode == Experiment.MOTO) FontStyle.Italic else FontStyle.Normal,
                    letterSpacing = 2.sp,
                )
                LinearProgressIndicator(
                    modifier = Modifier.width(160.dp).height(4.dp),
                    color = cyan,
                    trackColor = Color.White.copy(0.16f),
                )
                Text("正在初始化引擎…", color = Color.White.copy(0.72f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HurtAndLowHpOverlay(state: HudState, warnLowHp: Boolean, modifier: Modifier) {
    val hurt = state.hurt
    val lowHp = warnLowHp && state.hp in 0.01f..25f
    if (!hurt && !lowHp) return
    if (hurt) {
        Box(modifier.background(Brush.horizontalGradient(listOf(Color(0x88FF1838), Color.Transparent, Color.Transparent, Color(0x88FF1838)))))
    }
    if (lowHp) {
        val pulse = rememberInfiniteTransition(label = "lowHp")
        val alpha by pulse.animateFloat(
            initialValue = 0.14f,
            targetValue = 0.48f,
            animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "lowHpAlpha",
        )
        Box(
            modifier.background(
                Brush.horizontalGradient(
                    listOf(Color(0xFFFF1A3C).copy(alpha), Color.Transparent, Color.Transparent, Color(0xFFFF1A3C).copy(alpha))
                )
            )
        )
    }
}

// Keep part of the lane available even on short landscape and split-screen windows.
internal fun tagOrigin(fraction: Float, extent: Int, size: Int, before: Int, after: Int): Int {
    val free = (extent - size).coerceAtLeast(0)
    val scale = min(1f, free * 0.7f / (before + after))
    return (fraction * extent - size * 0.5f).roundToInt()
        .coerceIn((before * scale).toInt(), free - (after * scale).toInt())
}

@Composable
private fun RivalTagsOverlay(state: HudState) {
    if (state.tags.isEmpty()) return
    val tags = state.tags.sortedBy { it.gapM }
    val isOnline = state.online
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            for (tag in tags) {
                val borderCol = when {
                    tag.isNemesis -> coral
                    tag.striking -> yellow
                    else -> Color.White.copy(0.22f)
                }
                Column(
                    Modifier.background(panel.copy(0.72f), RoundedCornerShape(5.dp))
                        .then(if (isOnline || tag.isNemesis || tag.striking) Modifier.border(1.dp, borderCol, RoundedCornerShape(5.dp)) else Modifier)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.size(5.dp).background(Color(tag.color or 0xFF000000.toInt()), CircleShape))
                        if (tag.isNemesis) Text("☠", color = coral, fontSize = 9.sp)
                        if (tag.striking) Text("⚡", color = yellow, fontSize = 9.sp)
                        Text(
                            "${tag.name} ${tag.gapM}m",
                            color = if (tag.isNemesis) coral else Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    if (isOnline) {
                        Box(Modifier.width(54.dp).height(2.5.dp).background(Color.White.copy(0.22f), CircleShape)) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth((tag.hp / 100f).coerceIn(0f, 1f))
                                    .background(if (tag.hp < 30f) coral else Color(0xFF42FFAA), CircleShape)
                            )
                        }
                    }
                }
            }
        },
    ) { elements, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val labels = elements.map { it.measure(loose) }
        layout(width, height) {
            val placed = ArrayList<IntRect>(4)
            for ((i, label) in labels.withIndex()) {
                if (placed.size == 4) break
                val tag = tags[i]
                val x = tagOrigin(tag.x, width, label.width, 20, 96)
                val y = tagOrigin(tag.y, height, label.height, 160, 330)
                val rect = IntRect(x, y, x + label.width, y + label.height)
                if (placed.none { it.overlaps(rect) }) {
                    placed.add(rect)
                    label.place(x, y)
                }
            }
        }
    }
}

@Composable
private fun PhysicsHeaderText(state: HudState, modifier: Modifier) {
    Text(state.text, modifier, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}

@Composable
private fun ArenaReadyHint(state: HudState, modifier: Modifier) {
    if (!state.ready) return
    Text(
        "移动或施法开始战斗   ·   拖动画面转向",
        modifier
            .background(panel.copy(0.76f), CircleShape)
            .border(1.dp, cyan.copy(0.45f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun ArenaSkillCluster(state: HudState, renderer: GameRenderer) {
    val cds = state.cooldowns
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkillPad("闪现", 2, renderer, cds.getOrNull(1) ?: 0f, 3.0f, cyan, 1)
            SkillPad("日蚀", 8, renderer, cds.getOrNull(3) ?: 0f, 8.0f, Color(0xFFFF6E91), 3)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkillPad("连锁", 1, renderer, 0f, 1f, yellow, 0)
            SkillPad("星环", 4, renderer, cds.getOrNull(2) ?: 0f, 5.0f, Color(0xFFD2B5FF), 2)
        }
    }
}

@Composable
private fun BoxScope.MotoCenterCues(state: HudState) {
    val lamp = state.countdownLamp
    val cue = state.cue
    if (lamp != 0) {
        StartTrafficLights(lamp, Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.58f)))
    }
    if (cue.isNotEmpty() && (lamp <= 0 || cue == "已蓄力")) {
        val boostToast = cue.contains("漂移涡轮")
        Text(
            cue,
            Modifier.align(androidx.compose.ui.BiasAlignment(0f, if (lamp != 0) -0.42f else -0.46f))
                .background(panel.copy(0.82f), RoundedCornerShape(8.dp))
                .border(1.dp, (if (boostToast) cyan else yellow).copy(0.65f), RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 5.dp),
            fontSize = 20.sp,
            color = if (boostToast) cyan else yellow,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
        )
    }
}

@Composable
private fun DriftChargeOverlay(state: HudState, modifier: Modifier) {
    val charge = state.driftCharge
    if (charge <= 0.02f) return
    val tierLabel = when {
        charge >= 0.92f -> "T3 满蓄力"
        charge >= 0.65f -> "T2 漂移"
        charge >= 0.35f -> "T1 漂移"
        else -> "漂移蓄氮"
    }
    val fillColor = when {
        charge >= 0.92f -> Color(0xFFFF52A8)
        charge >= 0.65f -> yellow
        else -> cyan
    }
    Column(
        modifier
            .background(panel.copy(0.76f), RoundedCornerShape(10.dp))
            .border(1.dp, fillColor.copy(0.58f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(tierLabel, color = fillColor, fontSize = 10.sp, fontWeight = FontWeight.Black)
        Box(Modifier.width(126.dp).height(6.dp).background(Color.White.copy(0.18f), CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(charge.coerceIn(0f, 1f)).background(fillColor, CircleShape))
            // Tier tick marks at 0.35, 0.65, 0.92
            listOf(0.35f, 0.65f, 0.92f).forEach { mark ->
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(mark)
                        .wrapContentWidth(Alignment.End)
                        .width(1.dp)
                        .background(Color.Black.copy(0.55f))
                )
            }
        }
    }
}

@Composable
private fun TachometerOverlay(state: HudState, modifier: Modifier) {
    TachometerDial(state.speed, state.boost, modifier)
}

@Composable
private fun MotoPadsHost(cfg: Setup, solo: Boolean, state: HudState, renderer: GameRenderer, modifier: Modifier) {
    MotoPads(cfg, solo, state.weapon, state.item, renderer, modifier)
}

@Composable
private fun ReplayControlsHost(
    state: HudState,
    playing: Boolean,
    speed: Float,
    orbit: Boolean,
    onSeek: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onSpeed: (Float) -> Unit,
    onOrbit: () -> Unit,
    onExit: () -> Unit,
) {
    ReplayControls(
        progress = state.progress,
        timer = state.timer,
        playing = playing,
        speed = speed,
        orbit = orbit,
        onSeek = onSeek,
        onTogglePlay = onTogglePlay,
        onSpeed = onSpeed,
        onOrbit = onOrbit,
        onExit = onExit,
    )
}

@Composable
private fun ArenaTopHud(state: HudState, density: Int, audio: Boolean, onBack: () -> Unit, onAudio: () -> Unit, onPause: () -> Unit, onCycleDensity: () -> Unit) {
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
                        Text("${ceil(state.hp).toInt()} / 100", color = Color(0xFFFF8AA6), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Meter(state.hp, Color(0xFFFF4B7A), Modifier.fillMaxWidth().padding(top = 2.dp))
                }
            }
            // Kills + combo badge
            Column(horizontalAlignment = Alignment.End) {
                Text("击败 ${state.kills}", color = yellow, fontSize = 13.sp, fontWeight = FontWeight.Black)
                if (state.combo > 1) Text("×${state.combo} 连击", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            FloatingPill(if (audio) "音" else "静", cyan, onAudio)
            FloatingPill("暂停", onClick = onPause)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "✦  ${state.district}  ✦",
                Modifier.background(panel.copy(0.58f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = Color(0xFFFFD8A8), fontSize = 11.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                "${if (state.fps > 0) "${state.fps}" else "—"} FPS · Rust ${String.format(Locale.ROOT, "%.2f", state.ms)} ms",
                Modifier.background(panel.copy(0.58f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
            )
            Text(
                "魔物 ${state.live}/$density ▾",
                Modifier.clickable(onClick = onCycleDensity).background(panel.copy(0.68f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun MotoTopHud(
    state: HudState,
    plan: RacePlan,
    showFps: Boolean,
    audio: Boolean,
    zh: Boolean = true,
    onBack: () -> Unit,
    onAudio: () -> Unit,
    onPause: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            MotoHeaderStats(state, plan, zh, onBack)
            if (!plan.replay) {
                MotoVitalBars(state)
            }
            MotoDeltaPill(state)
            MotoCornerBadge(state)
            if (showFps) MotoPerfBadge(state)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.online) PingBadge(state.pingMs, compact = true)
                FloatingPill(if (audio) "音" else "静", cyan, large = true, onClick = onAudio)
                FloatingPill(
                    if (state.online) (if (zh) "菜单" else "Menu") else "暂停",
                    large = true,
                    onClick = onPause,
                )
            }
            TrackMapOverlay(state)
        }
    }
}

@Composable
private fun MotoHeaderStats(state: HudState, plan: RacePlan, zh: Boolean, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FloatingPill("‹", large = true, onClick = onBack)
        if (plan.replay) {
            Text("幽灵回放", color = cyan, fontWeight = FontWeight.Black, fontSize = 16.sp, fontStyle = FontStyle.Italic)
        } else if (plan.solo) {
            Text("计时挑战", color = yellow, fontWeight = FontWeight.Black, fontSize = 15.sp, fontStyle = FontStyle.Italic)
        } else {
            val total = if (state.online) state.activeCount else 8
            Text("P${state.position}/$total", color = yellow, fontWeight = FontWeight.Black, fontSize = 19.sp, fontStyle = FontStyle.Italic)
            Text(
                if (state.online && !zh) "L${state.lap}/${state.laps}" else "第 ${state.lap}/${state.laps} 圈",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
            if (state.online && (state.gapAheadM >= 0 || state.gapBehindM >= 0)) {
                val gapText = buildString {
                    if (state.gapAheadM >= 0) append("▲${state.gapAheadM}m")
                    if (state.gapAheadM >= 0 && state.gapBehindM >= 0) append(" ")
                    if (state.gapBehindM >= 0) append("▼${state.gapBehindM}m")
                }
                Text(
                    gapText,
                    Modifier.background(panel.copy(0.68f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                    color = cyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        Text(raceTime(state.timer), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun MotoVitalBars(state: HudState) {
    val hp = state.hp
    val nitro = state.nitro
    val lowHp = hp in 0.01f..25f
    val hpColor = if (lowHp) Color(0xFFFF2442) else Color(0xFFFF4B7A)
    Row(Modifier.widthIn(max = 320.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Meter(hp, hpColor, Modifier.fillMaxWidth())
            Text(
                if (lowHp) "耐久 ${hp.toInt()} !" else "耐久 ${hp.toInt()}",
                color = if (lowHp) Color(0xFFFF6E84) else Color.White.copy(0.78f),
                fontSize = 9.sp,
                fontWeight = if (lowHp) FontWeight.Black else FontWeight.Normal,
            )
        }
        Column(Modifier.weight(1f)) {
            Meter(nitro, cyan, Modifier.fillMaxWidth())
            Text("氮气 ${nitro.toInt()}", color = cyan.copy(0.9f), fontSize = 9.sp)
        }
    }
}

@Composable
private fun MotoDeltaPill(state: HudState) {
    val d = state.deltaMs ?: return
    val ahead = d <= 0
    val tint = if (ahead) Color(0xFF42FFAA) else coral
    Box(
        Modifier.background(panel.copy(0.78f), RoundedCornerShape(8.dp))
            .border(1.dp, tint.copy(0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            "${if (d > 0) "+" else "−"}${abs(d)} ms",
            color = tint,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun MotoCornerBadge(state: HudState) {
    if (state.corner.isEmpty()) return
    Text(
        state.corner,
        Modifier.background(if (state.brake) Color(0xF0BC123D) else panel, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        color = if (state.brake) Color.White else cyan, fontSize = 14.sp, fontWeight = FontWeight.Black,
    )
}

@Composable
private fun MotoPerfBadge(state: HudState) {
    val pct = (state.scale * 100f).roundToInt()
    Text(
        "${if (state.fps > 0) "${state.fps}" else "—"} FPS · 模拟 ${String.format(Locale.ROOT, "%.2f", state.ms)} ms · ${pct}%",
        Modifier.background(panel.copy(0.72f), CircleShape)
            .border(1.dp, cyan.copy(0.28f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = cyan,
        fontSize = 10.sp,
        fontFamily = FontFamily.Monospace,
    )
}

@Composable
private fun TrackMapOverlay(state: HudState) {
    val road = state.road ?: return
    val dots = state.dots ?: return
    TrackMap(
        road = road,
        dots = dots,
        ghostDist = state.ghostDist,
        dotColors = if (state.online) state.dotColors else null,
        activeMask = if (state.online) state.activeMask else 0xFF,
        highlightSlot = if (state.online) state.viewSlot else 0,
    )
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
private fun TrackMap(
    road: Road,
    dots: FloatArray,
    ghostDist: Float,
    dotColors: IntArray? = null,
    activeMask: Int = 0xFF,
    highlightSlot: Int = 0,
) {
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
            if (dots.size > 1 && ((activeMask ushr i) and 1) == 0) continue
            if (i == highlightSlot) continue
            val idx = ((road.wrap(dots[i]) / road.step).toInt()) % map.size
            val col = dotColors?.getOrNull(i)?.let { Color(it or 0xFF000000.toInt()) } ?: Color(0xFFFF4268)
            drawCircle(col, 2.6.dp.toPx(), map[idx] * size.width)
        }
        if (highlightSlot in dots.indices && (dots.size == 1 || ((activeMask ushr highlightSlot) and 1) != 0)) {
            val idx = ((road.wrap(dots[highlightSlot]) / road.step).toInt()) % map.size
            val centerPt = map[idx] * size.width
            val col = dotColors?.getOrNull(highlightSlot)?.let { Color(it or 0xFF000000.toInt()) } ?: yellow
            drawCircle(Color.White, 4.8.dp.toPx(), centerPt)
            drawCircle(col, 3.6.dp.toPx(), centerPt)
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
internal fun Pad(label: String, bit: Int, renderer: GameRenderer, wide: Boolean = false, dimmed: Boolean = false) {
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

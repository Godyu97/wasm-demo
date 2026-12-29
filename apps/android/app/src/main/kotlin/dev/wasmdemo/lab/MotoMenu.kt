package dev.wasmdemo.lab

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

internal val yellow = Color(0xFFFCEE0A)
internal val cyan = Color(0xFF70F9F1)
internal val coral = Color(0xFFFF4B72)
internal val panel = Color(0xEA0C1020)
internal val card = Color(0xFF1A2036)
private val muted = Color(0xFFB5BCD6)

private enum class MenuTab { HOME, TRACKS, GARAGE, CUP, ONLINE, SETTINGS, GUIDE }

@Composable
internal fun Choices(items: List<String>, selected: Int, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .background(if (on) cyan else Color(0xFF232942), RoundedCornerShape(7.dp))
                    .border(1.dp, if (on) cyan else Color(0xFF394263), RoundedCornerShape(7.dp))
                    .semantics { this.selected = on }
                    .clickable(role = Role.Button) { change(index) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) panel else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Palette(title: String, colors: List<Int>, selected: Int, isUnlocked: (Int) -> Boolean = { true }, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(34.dp), color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        colors.forEachIndexed { i, color ->
            val locked = !isUnlocked(i)
            Box(
                Modifier.weight(1f).height(34.dp).semantics {
                    contentDescription = "$title ${i + 1}"
                    this.selected = i == selected
                }.clickable(enabled = !locked, role = Role.Button) { change(i) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(26.dp)
                        .border(if (i == selected) 2.dp else 1.dp, if (i == selected) Color.White else Color.White.copy(0.2f), CircleShape)
                        .padding(3.dp)
                        .background(Color(color or 0xFF000000.toInt()).copy(if (locked) 0.28f else 1f), CircleShape)
                )
                if (locked) Text("锁", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun VolumeSlider(label: String, value: Float, tint: Color, change: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("$label ${(value * 100f).roundToInt()}%", color = muted, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = { change(it.coerceIn(0f, 1f)) },
            modifier = Modifier.weight(1f).height(32.dp),
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
        )
    }
}

@Composable
private fun ControlsGuideContent() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GuideRow("转向", "按住左区左右滑动，靠近中点细腻微调；或开启「倾斜转向」使用陀螺仪。")
        GuideRow("油门 / 氮气 / 刹车", "右区按键支持直接滑动无缝切换；默认开启自动油门。")
        GuideRow("弹射起步", "发车红灯倒数到 1 时按住氮气，起步瞬间获得爆发加速。")
        GuideRow("漂移蓄氮", "高速压弯侧滑时自动积攒蓄氮槽，出弯回正触发「漂移涡轮」并补充氮气。")
        GuideRow("战斗与补给", "左击/右击挥击对手，武器按钮释放起始武器；拾取道具包含涡轮、油污、脉冲、修复。")
        GuideRow("键盘 / 手柄", "A/D 转向 · W/S 油门刹车 · K 氮气 · J/L 左右击 · Q 武器 · Space 道具 · P 暂停。")
    }
}

@Composable
private fun GuideRow(title: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().background(card, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = Color.White.copy(0.88f), fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun SettingsBody(cfg: Setup, update: (Setup) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Option("自动油门", cfg.auto, Modifier.weight(1f)) { update(cfg.copy(auto = !cfg.auto)) }
        Option("弯道引导线", cfg.guide, Modifier.weight(1f)) { update(cfg.copy(guide = !cfg.guide)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Option("左手油门 · 右手转向", cfg.mirror, Modifier.weight(1.3f)) { update(cfg.copy(mirror = !cfg.mirror)) }
        Option("FPS / 耗时", cfg.showFps, Modifier.weight(0.9f)) { update(cfg.copy(showFps = !cfg.showFps)) }
    }
    Text("转向灵敏度", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Choices(listOf("细腻", "标准", "灵敏"), cfg.sensitivity) { update(cfg.copy(sensitivity = it)) }
    Text("画质等级（影响粒子、尾迹与动态分辨率上限）", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Choices(listOf("低", "中", "高", "极致"), cfg.quality) { update(cfg.copy(quality = it)) }
    Text("音量", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    VolumeSlider("引擎", cfg.engineVol, yellow) { update(cfg.copy(engineVol = it)) }
    VolumeSlider("音乐", cfg.musicVol, cyan) { update(cfg.copy(musicVol = it)) }
    VolumeSlider("音效", cfg.sfxVol, coral) { update(cfg.copy(sfxVol = it)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("触控透明度 ${cfg.opacity}%", color = muted, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Slider(
            cfg.opacity.toFloat(),
            { update(cfg.copy(opacity = it.roundToInt().coerceIn(30, 100))) },
            modifier = Modifier.weight(1f).height(32.dp),
            valueRange = 30f..100f,
            colors = SliderDefaults.colors(thumbColor = cyan, activeTrackColor = cyan),
        )
    }
}

@Composable
private fun StatBar(label: String, value: Float, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.width(32.dp), color = muted, fontSize = 11.sp)
        Box(Modifier.weight(1f).height(6.dp).background(Color.White.copy(0.14f), CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).background(tint, CircleShape))
        }
    }
}

@Composable
private fun ClassificationTable(order: List<Int>, bodyColor: Int, cup: Cup?, showRoundPoints: Boolean) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF13182B), RoundedCornerShape(8.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (cup != null) "积分榜 · ${cup.rounds.size}/${cup.totalRounds} 站 · ${levels[cup.level]}" else "比赛名次", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(if (showRoundPoints) "本站 / 总分" else "车手", color = muted, fontSize = 10.sp)
        }
        val rows = cup?.table ?: order.mapIndexed { idx, id -> Standing(id, 0, idx) }
        val lastRound = cup?.rounds?.lastOrNull()
        rows.forEachIndexed { idx, r ->
            val bg = if (r.id == 0) yellow.copy(0.14f) else Color.Transparent
            val swatch = if (r.id == 0) bodyColor else riders[r.id]
            Row(
                Modifier.fillMaxWidth().background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${idx + 1}", Modifier.width(18.dp), color = if (r.id == 0) yellow else muted, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Box(Modifier.size(8.dp).background(Color(swatch or 0xFF000000.toInt()), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(names[r.id], Modifier.weight(1f), color = if (r.id == 0) yellow else Color.White, fontSize = 12.sp, fontWeight = if (r.id == 0) FontWeight.Bold else FontWeight.Normal)
                if (cup != null) {
                    val roundPts = if (lastRound != null) "+${cupPoints[lastRound.indexOf(r.id)]}" else ""
                    Text(roundPts, Modifier.width(34.dp), color = cyan, fontSize = 11.sp)
                    Text("${r.total} 分", color = if (r.id == 0) yellow else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun TargetsRow(track: Int, time: Float) {
    val bestIdx = medalIndex(track, time)
    val labels = listOf("金牌", "银牌", "铜牌")
    val tints = listOf(yellow, Color(0xFFD5DCE8), Color(0xFFE8955A))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        targets[track].forEachIndexed { i, limit ->
            val hit = bestIdx in 0..i
            Column(
                Modifier.weight(1f)
                    .background(if (hit) tints[i].copy(0.2f) else Color(0xFF1A2036), RoundedCornerShape(7.dp))
                    .border(1.dp, if (hit) tints[i] else Color.White.copy(0.12f), RoundedCornerShape(7.dp))
                    .padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(labels[i], color = tints[i], fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("${limit}s", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun SpeedSparkline(history: FloatArray) {
    if (history.size < 2) return
    val maxSpd = max(120f, history.maxOrNull() ?: 260f)
    Canvas(Modifier.fillMaxWidth().height(42.dp).background(Color(0xFF101526), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 4.dp)) {
        val path = Path()
        history.forEachIndexed { i, v ->
            val x = i.toFloat() / (history.size - 1) * size.width
            val y = size.height - (v / maxSpd).coerceIn(0f, 1f) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Brush.horizontalGradient(listOf(cyan, yellow)), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun RaceStats(result: RaceResult, store: MotoStore, cfg: Setup) {
    val s = result.stats
    val plan = result.plan
    val cup = store.cupFor(plan.event)
    val position = if (plan.solo) medal(plan.setup.track, result.time) else "第 ${result.order.indexOf(0) + 1} 名"
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(position, color = yellow, fontSize = 24.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
        Text(raceTime(result.time), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (result.record) {
            val diff = if (result.previousBest > 0f) "−${String.format("%.2f", result.previousBest - result.time)}s" else "新纪录"
            Text(diff, Modifier.background(cyan.copy(0.2f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp), color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (result.unlocked) {
        val rewardText = if (plan.event == Event.WORLD_TOUR) "★ 已解锁翡翠极光限定涂装与巡回徽章！" else "★ 已解锁日曜金限定涂装！"
        Text(rewardText, color = yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
    if (plan.isCup && cup.finished) {
        Text("${plan.event.title}总排名 · 第 ${cup.rank} 名", color = cyan, fontWeight = FontWeight.Bold)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("极速 ${s[3].toInt()} km/h", fontSize = 12.sp, color = Color.White)
        Text("加速门 ${s[0].toInt()}", fontSize = 12.sp, color = cyan)
        Text("连击 ×${s[1].toInt()}", fontSize = 12.sp, color = yellow)
        if (!plan.solo) Text("击倒 ${s[4].toInt()} · 超车 ${s[2].toInt()}", fontSize = 12.sp, color = muted)
    }
    val driftBoosts = s.getOrNull(8)?.toInt() ?: 0
    if (driftBoosts > 0) {
        Text("漂移涡轮触发 ×$driftBoosts", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
    if (plan.solo) {
        TargetsRow(plan.setup.track, result.time)
        Text(if (result.record) "已保存本次幽灵轨迹，可回放或继续挑战" else "已保留更快幽灵轨迹（最佳 ${raceTime(store.best(plan))}）", color = cyan, fontSize = 12.sp)
    } else {
        val laps = s.drop(5).take(3).filter { it > 0f }
        if (laps.size > 1) {
            Text("分圈  " + laps.mapIndexed { i, t -> "L${i + 1} ${raceTime(t)}" }.joinToString("   "), color = muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        ClassificationTable(result.order, paint[cfg.body.coerceIn(0, paint.lastIndex)], if (plan.isCup) cup else null, showRoundPoints = plan.isCup)
    }
}

@Composable
internal fun BoxScope.MotoMenu(
    store: MotoStore,
    cfg: Setup,
    plan: RacePlan?,
    hud: Hud,
    onBack: () -> Unit,
    onModeFlags: (showTracks: Boolean, garageDetail: Boolean) -> Unit,
    update: (Setup) -> Unit,
    start: (RacePlan) -> Unit,
    resume: () -> Unit,
    home: () -> Unit,
    onlineController: OnlineRoomController? = null,
    onlineState: OnlineUiState = OnlineUiState(),
    initialRoomKey: String? = null,
    onConsumeRoomKey: () -> Unit = {},
) {
    var tab by remember {
        mutableStateOf(
            if (onlineState.inRoom || !initialRoomKey.isNullOrEmpty()) MenuTab.ONLINE else MenuTab.HOME
        )
    }
    var trackEvent by remember { mutableStateOf(Event.QUICK) }
    var cupEvent by remember { mutableStateOf(Event.CUP) }
    var confirmResetCup by remember { mutableStateOf(false) }
    var pauseSettings by remember { mutableStateOf(false) }
    val neonCup = store.cup
    val worldTour = store.worldTour
    val activeCup = if (plan != null) store.cupFor(plan.event) else if (cupEvent == Event.WORLD_TOUR) worldTour else neonCup
    val effectiveTab = if (plan != null) MenuTab.HOME else tab
    LaunchedEffect(onlineState.inRoom, initialRoomKey) {
        if (plan == null && (onlineState.inRoom || !initialRoomKey.isNullOrEmpty())) {
            tab = MenuTab.ONLINE
        }
    }
    LaunchedEffect(effectiveTab, plan) {
        onModeFlags(plan == null && effectiveTab == MenuTab.TRACKS, plan == null && effectiveTab == MenuTab.GARAGE)
        if (plan == null) pauseSettings = false
    }
    BackHandler(enabled = true) {
        when {
            plan != null && pauseSettings -> pauseSettings = false
            plan != null -> home()
            tab == MenuTab.ONLINE && onlineState.inRoom -> Unit
            tab != MenuTab.HOME -> { tab = MenuTab.HOME; confirmResetCup = false }
            else -> onBack()
        }
    }

    val pictures = if (plan == null) rememberRouteImages() else emptyList()
    // Floating top bar over the live 3D garage
    if (plan == null) {
        val config = LocalConfiguration.current
        val landscape = config.screenWidthDp > config.screenHeightDp
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth(if (landscape) .55f else 1f)
                .background(Brush.verticalGradient(listOf(Color(0xBB070A16), Color.Transparent)))
                .statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FloatingPill("‹ 返回", large = true) {
                when {
                    tab == MenuTab.ONLINE && onlineState.inRoom -> onlineController?.leaveRoom()
                    tab != MenuTab.HOME -> { tab = MenuTab.HOME; confirmResetCup = false }
                    else -> onBack()
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("MOTO RUSH", fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 23.sp, color = yellow, letterSpacing = 1.sp)
                val badge = if (store.worldTourChampion) "  ·  ★ 巡回总冠军" else ""
                Text(
                    when (tab) {
                        MenuTab.GARAGE -> "BAY MR-07  ·  拖动车身旋转"
                        MenuTab.TRACKS -> "3D 全息赛道预览"
                        MenuTab.CUP -> if (cupEvent == Event.WORLD_TOUR) "WORLD TOUR GRAND PRIX" else "NEON CUP GRAND PRIX"
                        MenuTab.ONLINE -> if (onlineState.inRoom) "ONLINE LOBBY  ·  ${onlineState.roomKey}" else "ONLINE ROOM  ·  2–8P LAN"
                        MenuTab.SETTINGS -> "画质、音量与触控设置"
                        MenuTab.GUIDE -> "操作指南与快捷键"
                        MenuTab.HOME -> "NEON OVERDRIVE  /  ${store.wins} 胜$badge"
                    },
                    color = cyan, fontWeight = FontWeight.Bold, fontSize = 11.sp,
                )
            }
            if (tab == MenuTab.HOME) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FloatingPill("指南", large = true) { tab = MenuTab.GUIDE }
                    FloatingPill("设置", large = true) { tab = MenuTab.SETTINGS }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()) {
        val wide = maxWidth > maxHeight
        val maxH = if (wide) {
            maxHeight * 0.90f
        } else {
            maxHeight * when {
                plan != null -> 0.82f
                tab == MenuTab.ONLINE -> 0.78f
                tab == MenuTab.HOME -> 0.54f
                tab == MenuTab.TRACKS -> 0.60f
                else -> 0.68f
            }
        }
        val maxW = if (wide) maxWidth * 0.45f else 500.dp
        val placement = if (wide) Alignment.CenterEnd else Alignment.BottomCenter
        Surface(
            modifier = Modifier.align(placement).padding(horizontal = 12.dp, vertical = 10.dp).widthIn(max = maxW).fillMaxWidth().heightIn(max = maxH),
            color = panel,
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, cyan.copy(0.28f)),
        ) {
            key(tab, trackEvent, cupEvent, plan, hud.ended, activeCup.rounds.size, confirmResetCup, pauseSettings) {
                val pinnedFooter: (@Composable () -> Unit)? = if (plan == null) when (tab) {
                    MenuTab.GARAGE -> ({ Action("完成并出发") { tab = MenuTab.HOME } })
                    MenuTab.SETTINGS, MenuTab.GUIDE -> ({ Action("完成", primary = false) { tab = MenuTab.HOME } })
                    else -> null
                } else if (!hud.ended && pauseSettings) {
                    ({ Action("返回暂停", primary = false) { pauseSettings = false } })
                } else null

                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (plan != null) {
                            if (!hud.ended && pauseSettings) {
                                Text("比赛设置", color = yellow, fontSize = 16.sp, fontWeight = FontWeight.Black)
                                SettingsBody(cfg, update)
                            } else {
                                val headerText = if (plan.isCup && hud.ended && activeCup.finished) {
                                    if (activeCup.rank == 1) "${plan.event.title}总冠军" else "锦标赛总排名"
                                } else if (!hud.ended) "${plan.event.title} · 已暂停"
                                else if (plan.replay) "幽灵回放结束"
                                else if (!plan.solo && hud.endedWon) "本站冠军！"
                                else "完赛"
                                Text("$headerText   /   ${circuits[plan.setup.track]}", color = yellow, fontSize = 16.sp, fontWeight = FontWeight.Black)
                                if (!hud.ended) Action("继续比赛") { resume() }
                                if (hud.history.size > 1) SpeedSparkline(hud.history)
                                if (hud.apexes.isNotEmpty()) Text(hud.apexes, color = cyan, fontSize = 12.sp)
                                hud.result?.let { RaceStats(it, store, cfg) }
                                if (plan.replay && hud.ended) {
                                    Text(if (hud.text.contains("无效")) hud.text else "回放时长 ${raceTime(hud.timer)}", color = cyan, fontSize = 13.sp)
                                }
                                if (hud.ended && plan.isCup && activeCup.active) {
                                    Action("下一站 · ${circuits[activeCup.nextTrack]}") { start(RacePlan(plan.event, activeCup.plan(cfg))) }
                                } else if (!hud.ended) {
                                    Action("重新开始", primary = false) { start(plan) }
                                    Action("设置", primary = false) { pauseSettings = true }
                                } else {
                                    Action(if (plan.replay) "重新播放" else "再来一局") { start(plan) }
                                }
                                if (hud.ended && plan.event == Event.TRIAL && store.best(plan) > 0f) {
                                    Action("回放最佳幽灵", primary = false) { start(plan.copy(event = Event.REPLAY)) }
                                }
                                Action("返回车库与赛事", primary = false, home)
                            }
                        } else when (tab) {
                            MenuTab.HOME -> {
                                val quickPlan = RacePlan(Event.QUICK, cfg)
                                val cupBtnLabel = when {
                                    worldTour.active -> "巡回杯 ${worldTour.rounds.size + 1}/4"
                                    neonCup.active -> "霓虹杯 ${neonCup.rounds.size + 1}/3"
                                    else -> "锦标赛"
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1.3f)) {
                                        Action("快速比赛") { start(quickPlan) }
                                    }
                                    Box(Modifier.weight(1f)) {
                                        Action(cupBtnLabel, primary = false) {
                                            cupEvent = if (worldTour.active) Event.WORLD_TOUR else Event.CUP
                                            tab = MenuTab.CUP
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) {
                                        Action("计时挑战 · 幽灵", primary = false) { trackEvent = Event.TRIAL; tab = MenuTab.TRACKS }
                                    }
                                    Box(Modifier.weight(1f)) {
                                        Action("车库 · ${setups[cfg.tune]}", primary = false) { tab = MenuTab.GARAGE }
                                    }
                                }
                                if (onlineController != null) {
                                    Button(
                                        onClick = { tab = MenuTab.ONLINE },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(13.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = panel),
                                    ) {
                                        Text(
                                            if (onlineState.zh) "在线对战 · Online Room (2–8P)" else "Online Room · 在线对战 (2–8P)",
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                                Box(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(card)
                                        .clickable(role = Role.Button) { trackEvent = Event.QUICK; tab = MenuTab.TRACKS },
                                ) {
                                    RouteImage(pictures, cfg.track, Modifier.matchParentSize())
                                    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(
                                        Color(0xE0081020), Color(0x740A1020), Color(0xB8060913)
                                    ))).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("0${cfg.track + 1}   /   ${circuitTags[cfg.track]}", color = cyan, fontSize = 11.sp, letterSpacing = 1.sp)
                                            Text("${circuits[cfg.track]}   ·   ${cfg.laps} 圈   ·   ${levels[cfg.level]}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp)
                                            Text("最佳 ${raceTime(store.best(quickPlan))}   ·   最快圈 ${raceTime(store.lap(cfg.track))}", color = Color.White, fontSize = 11.sp)
                                        }
                                        Text("选择赛道 ›", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text("倒数到 1 时点氮气弹射起步；高速压弯回正触发漂移涡轮。", color = muted, fontSize = 11.sp)
                            }
                            MenuTab.TRACKS -> {
                                Choices(listOf("快速赛", "计时挑战"), if (trackEvent == Event.TRIAL) 1 else 0) {
                                    trackEvent = if (it == 1) Event.TRIAL else Event.QUICK
                                }
                                RouteRibbon(pictures, cfg.track) { update(cfg.copy(track = it)) }
                                val next = RacePlan(trackEvent, if (trackEvent == Event.TRIAL) cfg.copy(laps = 1) else cfg)
                                val best = store.best(next)
                                if (trackEvent == Event.TRIAL) {
                                    TargetsRow(cfg.track, best)
                                    Text("单人一圈，无对手和道具。你的最佳成绩将保存为全息幽灵影子。", color = muted, fontSize = 11.sp)
                                } else {
                                    Choices(listOf("1 圈", "2 圈", "3 圈"), cfg.laps - 1) { update(cfg.copy(laps = it + 1)) }
                                    Choices(levels, cfg.level) { update(cfg.copy(level = it)) }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (trackEvent == Event.TRIAL && best > 0f) {
                                        Box(Modifier.weight(1f)) {
                                            Action("回放幽灵", primary = false) { start(next.copy(event = Event.REPLAY)) }
                                        }
                                    }
                                    Box(Modifier.weight(1.4f)) {
                                        Action(if (trackEvent == Event.TRIAL) "开始计时挑战" else "出发比赛") { start(next) }
                                    }
                                }
                            }
                            MenuTab.GARAGE -> {
                                Text("车库定制 · VOLT R7", fontWeight = FontWeight.Black, fontSize = 15.sp, color = yellow)
                                Palette("车漆", paint, cfg.body, { store.isPaintUnlocked(it) }) { update(cfg.copy(body = it)) }
                                Palette("灯带", neon, cfg.lights) { update(cfg.copy(lights = it)) }
                                if (!store.unlocked || !store.worldTourUnlocked) {
                                    val lockedHints = buildList {
                                        if (!store.unlocked) add("霓虹杯前三 → 日曜金")
                                        if (!store.worldTourUnlocked) add("世界巡回杯前三 → 翡翠极光")
                                    }
                                    Text(lockedHints.joinToString("  ·  "), fontSize = 10.sp, color = muted)
                                }
                                Text("车辆调校", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = cyan)
                                Choices(setups, cfg.tune) { update(cfg.copy(tune = it)) }
                                val bars = setupBars[cfg.tune]
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    StatBar("极速", bars[0], yellow)
                                    StatBar("抓地", bars[1], cyan)
                                    StatBar("制动", bars[2], coral)
                                }
                                Text(setupTips[cfg.tune], color = muted, fontSize = 11.sp)
                                Text("起始武器", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = cyan)
                                Choices(weapons, cfg.weapon) { update(cfg.copy(weapon = it)) }
                                Text(weaponTips[cfg.weapon], color = muted, fontSize = 11.sp)
                            }
                            MenuTab.CUP -> {
                                Choices(listOf("霓虹杯 (3站)", "世界巡回杯 (4站)"), if (cupEvent == Event.WORLD_TOUR) 1 else 0) {
                                    cupEvent = if (it == 1) Event.WORLD_TOUR else Event.CUP
                                    confirmResetCup = false
                                }
                                val isWorld = cupEvent == Event.WORLD_TOUR
                                val selectedCup = if (isWorld) worldTour else neonCup
                                Text(
                                    if (isWorld) "世界巡回杯 · 四站环球锦标赛" else "霓虹杯 · 三站锦标赛",
                                    fontWeight = FontWeight.Black, fontSize = 15.sp, color = yellow,
                                )
                                Text(
                                    if (isWorld) "富士山 → 桂林漓江 → 上海外滩 → 布鲁克林大桥，每站 2 圈。"
                                    else "三站比赛，每站 2 圈。总积分最高夺冠，平分按最后一站名次决胜。",
                                    color = muted, fontSize = 11.sp,
                                )
                                selectedCup.tracks.forEachIndexed { i, trackId ->
                                    val done = i < selectedCup.rounds.size && selectedCup.active
                                    val current = (selectedCup.rounds.size == i && selectedCup.active) || (!selectedCup.active && i == 0)
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .background(if (current) yellow.copy(0.14f) else card, RoundedCornerShape(7.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(if (done) "✓" else "0${i + 1}", color = if (done) cyan else if (current) yellow else muted, fontWeight = FontWeight.Black, modifier = Modifier.width(26.dp))
                                        Text(circuits[trackId], Modifier.weight(1f), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text(if (done) "P${selectedCup.rounds[i].indexOf(0) + 1}" else if (current) "下一站" else "2 圈", color = if (done) cyan else yellow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (selectedCup.active) {
                                    Text("本届难度锁定 · ${levels[selectedCup.level]}", color = cyan, fontSize = 12.sp)
                                    ClassificationTable(emptyList(), paint[cfg.body.coerceIn(0, paint.lastIndex)], selectedCup, showRoundPoints = true)
                                } else {
                                    Choices(levels, cfg.level) { update(cfg.copy(level = it)) }
                                }
                                val cupRank = if (isWorld) store.worldTourRank else store.rank
                                val trophy = if (isWorld) {
                                    when {
                                        store.worldTourChampion -> "★ 巡回总冠军 · 已解锁翡翠极光"
                                        store.worldTourUnlocked -> "◈ 巡回前三 · 已解锁翡翠极光"
                                        else -> "前三奖励 · 翡翠极光 + 徽章"
                                    }
                                } else {
                                    if (store.unlocked) "★ 已解锁日曜金" else "前三奖励 · 日曜金"
                                }
                                Text("$trophy   ·   最佳总排名 ${if (cupRank > 0) "P$cupRank" else "—"}   ·   ${store.wins} 胜", color = muted, fontSize = 11.sp)
                                Action(
                                    if (selectedCup.active) "继续第 ${selectedCup.rounds.size + 1} 站 · ${circuits[selectedCup.nextTrack]}"
                                    else if (isWorld) "开始世界巡回杯"
                                    else "开始霓虹杯"
                                ) {
                                    start(RacePlan(cupEvent, selectedCup.plan(cfg)))
                                }
                                if (selectedCup.active) {
                                    Action(if (confirmResetCup) "确认清空本届积分" else "放弃并重新开赛", primary = false) {
                                        if (!confirmResetCup) confirmResetCup = true
                                        else {
                                            if (isWorld) store.resetWorldTour() else store.resetCup()
                                            confirmResetCup = false
                                        }
                                    }
                                }
                            }
                            MenuTab.ONLINE -> {
                                if (onlineController != null) {
                                    if (onlineState.inRoom) {
                                        OnlineLobbyContent(
                                            ui = onlineState,
                                            cfg = cfg,
                                            store = store,
                                            controller = onlineController,
                                            updateSetup = update,
                                        )
                                    } else {
                                        OnlineEntryContent(
                                            ui = onlineState,
                                            cfg = cfg,
                                            controller = onlineController,
                                            prefillRoomKey = initialRoomKey,
                                            onPrefillConsumed = onConsumeRoomKey,
                                        )
                                    }
                                }
                            }
                            MenuTab.SETTINGS -> {
                                Choices(listOf("设置", "操作指南"), 0) { if (it == 1) tab = MenuTab.GUIDE }
                                SettingsBody(cfg, update)
                            }
                            MenuTab.GUIDE -> {
                                Choices(listOf("设置", "操作指南"), 1) { if (it == 0) tab = MenuTab.SETTINGS }
                                ControlsGuideContent()
                            }
                        }
                    }
                    if (pinnedFooter != null) {
                        HorizontalDivider(color = Color.White.copy(0.12f))
                        pinnedFooter()
                    }
                }
            }
        }
    }
}

@Composable
internal fun FloatingPill(label: String, tint: Color = Color.White, onClick: () -> Unit) =
    FloatingPill(label, tint, false, onClick)

@Composable
internal fun FloatingPill(label: String, tint: Color = Color.White, large: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.background(panel.copy(0.76f), RoundedCornerShape(9.dp))
            .border(1.dp, Color.White.copy(0.18f), RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .then(if (large) Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp) else Modifier)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Action(label: String, primary: Boolean = true, click: () -> Unit) {
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) yellow else Color(0xFF282F4A),
            contentColor = if (primary) panel else Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    ) { Text(label, fontWeight = FontWeight.Black, fontSize = 14.sp) }
}

@Composable
private fun Option(label: String, on: Boolean, modifier: Modifier, change: () -> Unit) {
    Row(modifier.clickable(onClick = change).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = cyan, checkmarkColor = panel, uncheckedColor = muted))
        Text(label, fontSize = 13.sp, color = Color.White)
    }
}


@Composable
private fun rememberRouteImages(): List<ImageBitmap?> {
    val assets = LocalContext.current.assets
    val images by produceState<List<ImageBitmap?>>(emptyList(), assets) {
        value = withContext(Dispatchers.IO) {
            listOf("classics", "worlds").map { name ->
                loadAssetBitmap(assets, name, sampleSize = 2)?.asImageBitmap()
            }
        }
    }
    return images
}

// Center-crop one atlas cell for both the garage and the track selector.
@Composable
private fun RouteImage(images: List<ImageBitmap?>, index: Int, modifier: Modifier) {
    val classic = index < 3
    val photo = images.getOrNull(if (classic) 0 else 1) ?: return
    Canvas(modifier) {
        val w = photo.width / if (classic) 1 else 2
        val h = photo.height / if (classic) 3 else 2
        val x = if (classic) 0 else w * ((index - 3) % 2)
        val y = if (classic) h * index else h * ((index - 3) / 2)
        val scale = min((w - 4) / size.width, (h - 4) / size.height)
        val crop = IntSize((size.width * scale).toInt(), (size.height * scale).toInt())
        drawImage(photo, srcOffset = IntOffset(x + (w - crop.width) / 2, y + (h - crop.height) / 2),
            srcSize = crop, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        drawRect(Brush.verticalGradient(listOf(Color(0x6A060913), Color.Transparent, Color(0xF0040915))))
    }
}

@Composable
private fun RouteRibbon(images: List<ImageBitmap?>, selected: Int, choose: (Int) -> Unit) {
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(selected) {
        scroll.animateScrollTo(with(density) { (selected * 139 - 60).dp.roundToPx() })
    }
    Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        circuits.forEachIndexed { i, name ->
            val on = selected == i
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.size(132.dp, 90.dp).clip(shape)
                    .background(card).border(if (on) 2.dp else 1.dp, if (on) yellow else Color.White.copy(.28f), shape)
                    .semantics { this.selected = on }
                    .clickable(role = Role.Button) { choose(i) },
            ) {
                RouteImage(images, i, Modifier.fillMaxSize())
                Text("0${i + 1}", Modifier.padding(9.dp), color = if (on) yellow else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text(name, Modifier.align(Alignment.BottomStart).padding(9.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(circuitTraits[selected], color = Color.White, fontSize = 12.sp)
        Text(circuitTags[selected], color = cyan, fontSize = 11.sp, letterSpacing = 1.sp)
    }
}

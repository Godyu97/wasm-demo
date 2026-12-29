package dev.wasmdemo.lab

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private val onlineMuted = Color(0xFFB5BCD6)
private val onlineGreen = Color(0xFF39FF88)
private val onlineAmber = Color(0xFFFFC13B)

internal fun pingColor(pingMs: Int): Color = when {
    pingMs <= 0 -> onlineMuted
    pingMs < 60 -> onlineGreen
    pingMs <= 150 -> onlineAmber
    else -> coral
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareInvite(context: Context, roomKey: String, inviteUrl: String, zh: Boolean) {
    val text = if (zh) {
        "加入我的 MotoRush 在线房间！房间码：$roomKey\n$inviteUrl"
    } else {
        "Join my MotoRush Online Room! Room Key: $roomKey\n$inviteUrl"
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, if (zh) "分享邀请链接" else "Share Invite Link"))
}

@Composable
internal fun PingBadge(pingMs: Int, compact: Boolean = false) {
    val col = pingColor(pingMs)
    val weak = pingMs > 200
    Row(
        Modifier
            .background(panel.copy(0.8f), CircleShape)
            .border(1.dp, col.copy(if (weak) 0.9f else 0.45f), CircleShape)
            .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(7.dp).background(col, CircleShape))
        Text(
            if (pingMs > 0) "${if (weak) "⚠ " else ""}${pingMs} ms" else "— ms",
            color = col,
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
internal fun OnlineEntryContent(
    ui: OnlineUiState,
    cfg: Setup,
    controller: OnlineRoomController,
    prefillRoomKey: String?,
    onPrefillConsumed: () -> Unit,
) {
    val zh = ui.zh
    var nickInput by remember(ui.nickname) { mutableStateOf(ui.nickname) }
    var roomKeyInput by remember { mutableStateOf(prefillRoomKey.orEmpty()) }
    var serverInput by remember(ui.serverUrl) { mutableStateOf(ui.serverUrl) }
    var showServerSettings by remember { mutableStateOf(false) }

    LaunchedEffect(prefillRoomKey) {
        if (!prefillRoomKey.isNullOrEmpty()) {
            roomKeyInput = normalizeRoomKey(prefillRoomKey)
            onPrefillConsumed()
        }
    }

    val busy = ui.connection == ConnectionState.CONNECTING || ui.connection == ConnectionState.RECONNECTING
    val profile = PlayerProfile(
        nickname = sanitizeNickname(nickInput),
        paint = cfg.body.coerceIn(0, 6),
        neon = cfg.lights.coerceIn(0, 5),
        tune = cfg.tune.coerceIn(0, 2),
        weapon = cfg.weapon.coerceIn(0, 3),
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text(
                if (zh) "在线对战 · 临时房间" else "ONLINE ROOM · MULTIPLAYER",
                color = yellow,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                if (zh) "2–8 人实时跨端同场竞速与近战" else "2–8 player cross-play LAN racing & combat",
                color = cyan,
                fontSize = 11.sp,
            )
        }
        FloatingPill(if (zh) "EN" else "中文", cyan) { controller.setLanguage(!zh) }
    }

    // Reconnect saved session banner (within 30s window)
    val saved = ui.savedSession
    if (saved != null && saved.isWithinReconnectWindow(System.currentTimeMillis())) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(cyan.copy(0.14f), RoundedCornerShape(10.dp))
                .border(1.dp, cyan.copy(0.55f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (zh) "检测到可重连房间：${saved.roomKey}" else "Active session found: ${saved.roomKey}",
                    color = yellow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (zh) "30 秒重连窗口内可无缝恢复席位" else "Reclaim your slot within the 30s window",
                    color = onlineMuted,
                    fontSize = 10.sp,
                )
            }
            Button(
                onClick = { controller.reconnectSaved() },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = panel),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(if (zh) "重连" else "Reconnect", fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }
    }

    if (!ui.errorMessage.isNullOrBlank()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(coral.copy(0.18f), RoundedCornerShape(9.dp))
                .border(1.dp, coral.copy(0.75f), RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ui.errorMessage, Modifier.weight(1f), color = Color.White, fontSize = 12.sp)
            Text(
                "✕",
                Modifier.clickable { controller.clearError() }.padding(start = 8.dp),
                color = coral,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    // Nickname input
    Text(if (zh) "车手昵称（1–16 字符）" else "Rider Nickname (1–16 chars)", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(
        value = nickInput,
        onValueChange = { next ->
            val filtered = next.filter { it.code >= 0x20 && it.code !in 0x7F..0x9F }.take(16)
            nickInput = filtered
            val clean = sanitizeNickname(filtered)
            if (clean.isNotEmpty()) controller.setNickname(clean)
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Rider-4821", color = onlineMuted.copy(0.6f)) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = cyan,
            unfocusedBorderColor = Color.White.copy(0.28f),
            cursorColor = yellow,
        ),
    )

    // Create Room primary CTA
    Button(
        onClick = { controller.createRoom(serverInput, profile) },
        enabled = !busy && sanitizeNickname(nickInput).isNotEmpty(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = panel),
    ) {
        Text(
            if (busy) (if (zh) "正在连接服务器…" else "Connecting…")
            else (if (zh) "创建房间 · 获取 6 位房间码" else "Create Room · Generate 6-Char Key"),
            fontWeight = FontWeight.Black,
            fontSize = 14.sp,
        )
    }

    // Join Room by 6-char Key
    Text(if (zh) "输入 6 位房间码加入" else "Join with 6-Character Room Key", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = roomKeyInput,
            onValueChange = { raw ->
                roomKeyInput = normalizeRoomKey(raw).take(6)
            },
            singleLine = true,
            modifier = Modifier.weight(1f),
            placeholder = { Text("K7M2PX", color = onlineMuted.copy(0.55f), fontFamily = FontFamily.Monospace) },
            textStyle = LocalTextStyle.current.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 16.sp,
                letterSpacing = 2.sp,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = yellow,
                unfocusedTextColor = yellow,
                focusedBorderColor = yellow,
                unfocusedBorderColor = Color.White.copy(0.28f),
                cursorColor = yellow,
            ),
        )
        Button(
            onClick = { controller.joinRoom(serverInput, roomKeyInput, profile) },
            enabled = !busy && isValidRoomKey(normalizeRoomKey(roomKeyInput)) && sanitizeNickname(nickInput).isNotEmpty(),
            modifier = Modifier.heightIn(min = 52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = panel),
        ) {
            Text(if (zh) "加入" else "Join", fontWeight = FontWeight.Black, fontSize = 14.sp)
        }
    }

    // Server URL & Health Check (collapsible)
    Row(
        Modifier
            .fillMaxWidth()
            .background(card, RoundedCornerShape(9.dp))
            .clickable { showServerSettings = !showServerSettings }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (zh) "联机服务器地址" else "Server Endpoint", color = onlineMuted, fontSize = 10.sp)
            Text(
                normalizeServerBaseUrl(serverInput),
                color = Color.White,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(if (showServerSettings) "▴" else "▾", color = cyan, fontWeight = FontWeight.Bold)
    }

    if (showServerSettings) {
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF12172A), RoundedCornerShape(10.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            OutlinedTextField(
                value = serverInput,
                onValueChange = { serverInput = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("HTTPS / WSS URL", color = onlineMuted, fontSize = 11.sp) },
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = cyan,
                    unfocusedBorderColor = Color.White.copy(0.25f),
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FloatingPill("fedora.local", cyan) {
                    serverInput = DEFAULT_MOTO_SERVER_URL
                    controller.setServerUrl(DEFAULT_MOTO_SERVER_URL)
                }
                FloatingPill("192.168.100.157", yellow) {
                    serverInput = FALLBACK_LAN_SERVER_URL
                    controller.setServerUrl(FALLBACK_LAN_SERVER_URL)
                }
                Spacer(Modifier.weight(1f))
                FloatingPill(if (ui.healthChecking) "…" else if (zh) "测速" else "Test", onlineGreen) {
                    controller.checkHealth(serverInput)
                }
            }
            ui.health?.let { h ->
                Text(
                    if (zh) "✓ 在线 · 协议 v${h.protocolVersion} · ${h.activeRooms} 房间 / ${h.onlinePlayers} 人 · ${if (h.tls) "TLS" else "明文"}"
                    else "✓ Online · v${h.protocolVersion} · ${h.activeRooms} rooms / ${h.onlinePlayers} players · ${if (h.tls) "TLS" else "HTTP"}",
                    color = onlineGreen,
                    fontSize = 11.sp,
                )
            }
            ui.healthError?.let { err ->
                Text(err, color = coral, fontSize = 11.sp)
            }
            Text(
                if (zh) "提示：若设备无法解析 .local 域名，请点选 192.168.100.157。"
                else "Tip: If mDNS .local fails on your device, tap 192.168.100.157.",
                color = onlineMuted,
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
internal fun OnlineLobbyContent(
    ui: OnlineUiState,
    cfg: Setup,
    store: MotoStore,
    controller: OnlineRoomController,
    updateSetup: (Setup) -> Unit,
) {
    val context = LocalContext.current
    val zh = ui.zh
    var copiedNotice by remember { mutableStateOf("") }
    var showGarage by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice.isNotEmpty()) {
            delay(1800L)
            copiedNotice = ""
        }
    }

    // Top Room Key + Copy / Share + Ping bar
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF13192D), RoundedCornerShape(12.dp))
            .border(1.dp, cyan.copy(0.45f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(if (zh) "房间码  ·  ${ui.humanCount} / 8 人" else "ROOM KEY  ·  ${ui.humanCount} / 8", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    ui.roomKey,
                    color = yellow,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 3.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PingBadge(ui.pingMs)
                FloatingPill(if (zh) "EN" else "中", cyan) { controller.setLanguage(!zh) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FloatingPill(if (zh) "复制码" else "Copy Key", yellow) {
                copyToClipboard(context, "MotoRush Room Key", ui.roomKey)
                copiedNotice = if (zh) "已复制房间码 ${ui.roomKey}" else "Copied key ${ui.roomKey}"
            }
            FloatingPill(if (zh) "复制链接" else "Copy Link", cyan) {
                val url = buildInviteUrl(ui.serverUrl, ui.roomKey)
                copyToClipboard(context, "MotoRush Invite", url)
                copiedNotice = if (zh) "已复制邀请链接" else "Copied invite link"
            }
            FloatingPill(if (zh) "分享" else "Share", Color.White) {
                val url = buildInviteUrl(ui.serverUrl, ui.roomKey)
                shareInvite(context, ui.roomKey, url, zh)
            }
        }
        if (copiedNotice.isNotEmpty()) {
            Text(copiedNotice, color = onlineGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }

    // Status / Error / Settings Change banners
    if (!ui.errorMessage.isNullOrBlank()) {
        Text(
            ui.errorMessage,
            Modifier.fillMaxWidth().background(coral.copy(0.2f), RoundedCornerShape(8.dp)).padding(8.dp),
            color = Color.White,
            fontSize = 11.sp,
        )
    }
    if (!ui.bannerMessage.isNullOrBlank()) {
        Text(
            ui.bannerMessage,
            Modifier.fillMaxWidth().background(cyan.copy(0.16f), RoundedCornerShape(8.dp)).padding(8.dp),
            color = cyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
    if (!ui.changedSettingsHint.isNullOrBlank()) {
        Text(
            (if (zh) "房主已更新：" else "Settings updated: ") + ui.changedSettingsHint,
            Modifier.fillMaxWidth().background(yellow.copy(0.14f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
            color = yellow,
            fontSize = 11.sp,
        )
    }

    // 8-Slot Roster
    Text(if (zh) "8 席位车手列表" else "8-Slot Roster", color = cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF101526), RoundedCornerShape(10.dp)).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val slots = if (ui.slots.size == 8) ui.slots else List(8) { i ->
            SlotInfo(i, SlotKind.EMPTY, null, "", 0, 0, 0, 0, false, false, false, false, null, 0, false)
        }
        slots.forEach { slot ->
            val isSelf = slot.slot == ui.localSlot && slot.kind == SlotKind.HUMAN
            val bg = when {
                isSelf -> yellow.copy(0.14f)
                slot.kind == SlotKind.HUMAN -> card
                slot.kind == SlotKind.AI -> card.copy(0.55f)
                else -> Color.White.copy(0.04f)
            }
            Row(
                Modifier.fillMaxWidth().background(bg, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("${slot.slot + 1}", Modifier.width(14.dp), color = onlineMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (slot.kind == SlotKind.EMPTY) {
                    Box(Modifier.size(10.dp).border(1.dp, onlineMuted.copy(0.4f), CircleShape))
                    Text(if (zh) "等待加入…" else "Waiting…", Modifier.weight(1f), color = onlineMuted.copy(0.55f), fontSize = 12.sp)
                } else {
                    val colHex = paint[slot.paint.coerceIn(0, paint.lastIndex)]
                    val neonHex = neon[slot.neon.coerceIn(0, neon.lastIndex)]
                    Box(
                        Modifier.size(12.dp)
                            .background(Color(colHex or 0xFF000000.toInt()), CircleShape)
                            .border(1.5.dp, Color(neonHex or 0xFF000000.toInt()), CircleShape)
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (slot.isHost) Text("👑", fontSize = 11.sp)
                            Text(
                                slot.nickname.ifEmpty { names[slot.slot] },
                                color = if (isSelf) yellow else if (slot.kind == SlotKind.AI) Color.White.copy(0.7f) else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (isSelf || slot.isHost) FontWeight.Black else FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (slot.kind == SlotKind.AI) {
                                Text(
                                    "BOT",
                                    Modifier.background(cyan.copy(0.2f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                                    color = cyan,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            } else if (!slot.connected) {
                                Text(
                                    if (zh) "重连中" else "DC",
                                    Modifier.background(coral.copy(0.25f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                                    color = coral,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        val tuneStr = if (zh) setups[slot.tune] else setupsEn[slot.tune]
                        val weapStr = if (zh) weapons[slot.weapon] else weaponsEn[slot.weapon]
                        Text("$tuneStr · $weapStr", color = onlineMuted, fontSize = 9.sp)
                    }
                    if (slot.kind == SlotKind.HUMAN) {
                        if (slot.pingMs > 0) {
                            Text("${slot.pingMs}ms", color = pingColor(slot.pingMs), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                        val readyText = when {
                            slot.isHost -> if (zh) "房主" else "HOST"
                            slot.ready -> if (zh) "✓ 已准备" else "✓ READY"
                            else -> if (zh) "未准备" else "WAIT"
                        }
                        val readyCol = when {
                            slot.isHost -> yellow
                            slot.ready -> onlineGreen
                            else -> onlineMuted
                        }
                        Text(
                            readyText,
                            Modifier.background(readyCol.copy(0.16f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                            color = readyCol,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (ui.isHost && !slot.isHost) {
                            Text(
                                if (zh) "移出" else "Kick",
                                Modifier
                                    .clickable { controller.kickPlayer(slot.slot) }
                                    .background(coral.copy(0.2f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                color = coral,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }

    // Room Rules (Host editable, Guest read-only live synced)
    val s = ui.settings
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (ui.isHost) (if (zh) "房间规则（房主可调）" else "Room Settings (Host)")
            else (if (zh) "房间规则（房主同步）" else "Room Settings (Read-only)"),
            color = cyan,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }

    // Track selector: Random (-1) + 7 tracks
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val randomOn = s.track == -1
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (randomOn) yellow else card)
                .border(1.dp, if (randomOn) yellow else Color.White.copy(0.2f), RoundedCornerShape(8.dp))
                .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(track = -1)) }
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                if (zh) "🎲 随机赛道" else "🎲 Random",
                color = if (randomOn) panel else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        circuits.indices.forEach { idx ->
            val on = s.track == idx
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) cyan else card)
                    .border(1.dp, if (on) cyan else Color.White.copy(0.2f), RoundedCornerShape(8.dp))
                    .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(track = idx)) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    "0${idx + 1} ${trackDisplayName(idx, zh)}",
                    color = if (on) panel else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (s.track in circuits.indices) {
        Text("${circuitTraits[s.track]}  ·  ${circuitTags[s.track]}", color = onlineMuted, fontSize = 10.sp)
    }

    // Laps & Combat Mode
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(1, 2, 3).forEach { lapOpt ->
            val on = s.laps == lapOpt
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp)
                    .background(if (on) cyan else Color(0xFF232942), RoundedCornerShape(7.dp))
                    .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(laps = lapOpt)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (zh) "$lapOpt 圈" else "$lapOpt Lap${if (lapOpt > 1) "s" else ""}", color = if (on) panel else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val combatChoices = listOf(
            true to (if (zh) "标准战斗竞速" else "Standard Combat"),
            false to (if (zh) "纯净竞速" else "Pure Racing"),
        )
        combatChoices.forEach { (enabled, label) ->
            val on = s.combatEnabled == enabled
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp)
                    .background(if (on) cyan else Color(0xFF232942), RoundedCornerShape(7.dp))
                    .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(combatEnabled = enabled)) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) panel else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // AI Fill & Difficulty
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).heightIn(min = 38.dp)
                .background(if (s.aiFill) cyan.copy(0.24f) else Color(0xFF232942), RoundedCornerShape(7.dp))
                .border(1.dp, if (s.aiFill) cyan else Color.White.copy(0.2f), RoundedCornerShape(7.dp))
                .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(aiFill = !s.aiFill)) }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (zh) "AI 补位：${if (s.aiFill) "开" else "关"}" else "AI Fill: ${if (s.aiFill) "ON" else "OFF"}",
                color = if (s.aiFill) cyan else onlineMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (s.aiFill) {
            listOf(0, 1, 2).forEach { lvl ->
                val on = s.aiLevel == lvl
                Box(
                    Modifier.weight(0.7f).heightIn(min = 38.dp)
                        .background(if (on) yellow else Color(0xFF232942), RoundedCornerShape(7.dp))
                        .clickable(enabled = ui.isHost) { controller.updateSettings(s.copy(aiLevel = lvl)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (zh) levels[lvl] else levelNameEn(lvl), color = if (on) panel else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // Inline Quick Garage Switcher
    Row(
        Modifier
            .fillMaxWidth()
            .background(card, RoundedCornerShape(9.dp))
            .clickable { showGarage = !showGarage }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (zh) "车库快捷定制 · ${setups[cfg.tune]} · ${weapons[cfg.weapon]}" else "Quick Garage · ${setupsEn[cfg.tune]} · ${weaponsEn[cfg.weapon]}",
            color = yellow,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(if (showGarage) "▴" else "▾", color = cyan, fontWeight = FontWeight.Bold)
    }

    if (showGarage) {
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF12172A), RoundedCornerShape(10.dp)).padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            fun syncProfile(next: Setup) {
                updateSetup(next)
                controller.updateProfile(
                    PlayerProfile(
                        nickname = ui.nickname.ifEmpty { "Rider" },
                        paint = next.body.coerceIn(0, 6),
                        neon = next.lights.coerceIn(0, 5),
                        tune = next.tune.coerceIn(0, 2),
                        weapon = next.weapon.coerceIn(0, 3),
                    )
                )
            }
            OnlinePaletteRow(if (zh) "涂装" else "Paint", paint.take(7), cfg.body.coerceIn(0, 6)) {
                syncProfile(cfg.copy(body = it))
            }
            OnlinePaletteRow(if (zh) "灯带" else "Neon", neon, cfg.lights) {
                syncProfile(cfg.copy(lights = it))
            }
            Choices(if (zh) setups else setupsEn, cfg.tune) { syncProfile(cfg.copy(tune = it)) }
            Choices(if (zh) weapons else weaponsEn, cfg.weapon) { syncProfile(cfg.copy(weapon = it)) }
        }
    }

    // Lobby Primary Actions (Start Race / Ready Toggle + Leave)
    if (ui.isHost) {
        val hint = when {
            ui.humanCount < ui.minHumansToStart -> if (zh) "至少需要 ${ui.minHumansToStart} 名真人玩家" else "Need at least ${ui.minHumansToStart} human players"
            !ui.allNonHostReady -> if (zh) "等待全部成员准备…" else "Waiting for all players to ready…"
            else -> null
        }
        if (hint != null) Text(hint, color = onlineAmber, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { controller.startRace() },
                enabled = ui.canStartRace,
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = panel),
            ) {
                Text(if (zh) "开始比赛" else "Start Race", fontWeight = FontWeight.Black, fontSize = 14.sp)
            }
            Button(
                onClick = { controller.leaveRoom() },
                modifier = Modifier.weight(0.8f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282F4A), contentColor = Color.White),
            ) {
                Text(if (zh) "离开" else "Leave", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { controller.setReady(!ui.isLocalReady) },
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (ui.isLocalReady) Color(0xFF233A34) else onlineGreen,
                    contentColor = if (ui.isLocalReady) onlineGreen else panel,
                ),
            ) {
                Text(
                    if (ui.isLocalReady) (if (zh) "✓ 已准备（点击取消）" else "✓ Ready (Cancel)")
                    else (if (zh) "点击准备" else "Ready Up"),
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp,
                )
            }
            Button(
                onClick = { controller.leaveRoom() },
                modifier = Modifier.weight(0.8f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282F4A), contentColor = Color.White),
            ) {
                Text(if (zh) "离开" else "Leave", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun OnlinePaletteRow(title: String, colors: List<Int>, selected: Int, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(38.dp), color = onlineMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        colors.forEachIndexed { i, color ->
            Box(
                Modifier.weight(1f).height(32.dp).semantics {
                    contentDescription = "$title ${i + 1}"
                    this.selected = i == selected
                }.clickable(role = Role.Button) { change(i) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(24.dp)
                        .border(if (i == selected) 2.dp else 1.dp, if (i == selected) Color.White else Color.White.copy(0.25f), CircleShape)
                        .padding(3.dp)
                        .background(Color(color or 0xFF000000.toInt()), CircleShape)
                )
            }
        }
    }
}

@Composable
internal fun OnlineLoadingOverlay(ui: OnlineUiState, modifier: Modifier = Modifier) {
    val zh = ui.zh
    Box(modifier.fillMaxSize().background(Color(0xD6080B18)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .padding(24.dp)
                .background(panel, RoundedCornerShape(16.dp))
                .border(1.dp, cyan.copy(0.45f), RoundedCornerShape(16.dp))
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                trackDisplayName(ui.raceTrack, zh),
                color = yellow,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
            )
            Text(
                if (zh) "${ui.raceLaps} 圈  ·  ${if (ui.raceCombatEnabled) "标准战斗" else "纯净竞速"}  ·  房间 ${ui.roomKey}"
                else "${ui.raceLaps} Laps  ·  ${if (ui.raceCombatEnabled) "Combat" else "Pure Racing"}  ·  Room ${ui.roomKey}",
                color = cyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            LinearProgressIndicator(
                modifier = Modifier.width(190.dp).height(4.dp),
                color = yellow,
                trackColor = Color.White.copy(0.16f),
            )
            Text(
                if (zh) "正在同步赛道并等待全体车手就绪…" else "Loading track & syncing players…",
                color = Color.White.copy(0.85f),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
internal fun FinishGraceBanner(graceLeft: Float, leaderName: String, zh: Boolean, modifier: Modifier = Modifier) {
    if (graceLeft <= 0.01f) return
    val secs = String.format(Locale.ROOT, "%.1f", graceLeft)
    Column(
        modifier
            .background(Color(0xE8B81038), RoundedCornerShape(12.dp))
            .border(1.5.dp, yellow, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (zh) "冲线倒计时  ${secs}s" else "FINISH GRACE  ${secs}s",
            color = yellow,
            fontSize = 16.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
        )
        if (leaderName.isNotEmpty()) {
            Text(
                if (zh) "$leaderName 已率先冲线！" else "$leaderName has finished!",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun SpectateControlBar(
    spectatingName: String,
    zh: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .background(panel.copy(0.86f), RoundedCornerShape(14.dp))
            .border(1.dp, cyan.copy(0.55f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FloatingPill("‹", cyan, onPrev)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (zh) "已完赛 · 观战中" else "FINISHED · SPECTATING",
                color = yellow,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                spectatingName.ifEmpty { if (zh) "本人视角" else "Own Bike" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        FloatingPill("›", cyan, onNext)
    }
}

@Composable
internal fun OnlinePauseOverlay(
    ui: OnlineUiState,
    audio: Boolean,
    onToggleAudio: () -> Unit,
    onResume: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zh = ui.zh
    var confirmLeave by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize().background(Color(0x66060914)), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.padding(18.dp).widthIn(max = 380.dp).fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = panel,
            contentColor = Color.White,
            border = BorderStroke(1.dp, cyan.copy(0.42f)),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(if (zh) "在线对局菜单" else "Online Race Menu", color = yellow, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text(
                            if (zh) "比赛仍在实时进行 · 房间 ${ui.roomKey}" else "Race continues live · Room ${ui.roomKey}",
                            color = coral,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    PingBadge(ui.pingMs, compact = true)
                }

                Button(
                    onClick = onResume,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = panel),
                ) {
                    Text(if (zh) "继续驾驶" else "Resume Driving", fontWeight = FontWeight.Black, fontSize = 14.sp)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onToggleAudio, modifier = Modifier.weight(1f)) {
                        Text(
                            if (zh) (if (audio) "音效：开" else "音效：关")
                            else (if (audio) "Sound: ON" else "Sound: OFF"),
                            color = cyan,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(onClick = { showGuide = !showGuide }, modifier = Modifier.weight(1f)) {
                        Text(if (zh) "操作说明" else "Controls", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }

                if (showGuide) {
                    Text(
                        if (zh) "左区滑动转向 · 右区刹车/氮气/油门 · 左击/右击挥击 · 武器切换 · 道具释放。倒数到 1 按氮气触发弹射起步。"
                        else "Slide left strip to steer · Right strip brake/nitro/gas · Left/Right strike · Switch weapon · Use item. Hold Nitro on count 1 for launch boost.",
                        color = onlineMuted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                }

                Button(
                    onClick = {
                        if (!confirmLeave) confirmLeave = true else onLeave()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (confirmLeave) coral else Color(0xFF282F4A),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        if (confirmLeave) (if (zh) "确认离开房间？" else "Confirm Leave Room?")
                        else (if (zh) "退出比赛 / 离开房间" else "Leave Room"),
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OnlineResultsOverlay(
    ui: OnlineUiState,
    finished: ServerMsg.RaceFinished,
    onReturnLobby: () -> Unit,
    onLeaveRoom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zh = ui.zh
    var secondsLeft by remember(finished.returnLobbyAtMs) { mutableIntStateOf(20) }
    LaunchedEffect(finished.returnLobbyAtMs, ui.serverTimeOffsetMs) {
        while (true) {
            val nowServerMs = System.currentTimeMillis() + ui.serverTimeOffsetMs
            val rem = ceil(max(0L, finished.returnLobbyAtMs - nowServerMs) / 1000.0).toInt()
            secondsLeft = rem
            if (rem <= 0) break
            delay(250L)
        }
    }

    val mine = finished.standings.firstOrNull { it.slot == ui.localSlot }
    Box(modifier.fillMaxSize().background(Color(0xC8070B18)).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.padding(12.dp).widthIn(max = 540.dp).fillMaxWidth().fillMaxHeight(0.92f),
            shape = RoundedCornerShape(18.dp),
            color = panel,
            contentColor = Color.White,
            border = BorderStroke(1.dp, cyan.copy(0.4f)),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Header
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            val title = when {
                                mine == null -> if (zh) "比赛结算" else "RACE RESULTS"
                                mine.dnf -> if (zh) "未完赛 (DNF)" else "DNF"
                                mine.rank == 1 -> if (zh) "🏆 本局冠军！" else "🏆 1ST PLACE!"
                                else -> if (zh) "第 ${mine.rank} 名" else "FINISHED P${mine.rank}"
                            }
                            Text(title, color = yellow, fontSize = 22.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
                            Text(
                                "${trackDisplayName(finished.track, zh)}  ·  ${finished.laps} ${if (zh) "圈" else "Laps"}  ·  ${ui.roomKey}",
                                color = cyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        PingBadge(ui.pingMs, compact = true)
                    }

                    // Highlights (Fastest Lap & Most KOs)
                    val fl = finished.highlights.fastestLap
                    val mk = finished.highlights.mostKos
                    if (fl != null || mk != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (fl != null) {
                                Column(
                                    Modifier.weight(1f).background(cyan.copy(0.14f), RoundedCornerShape(9.dp))
                                        .border(1.dp, cyan.copy(0.45f), RoundedCornerShape(9.dp)).padding(8.dp)
                                ) {
                                    Text(if (zh) "⚡ 最快单圈" else "⚡ FASTEST LAP", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    Text("${fl.nickname} · ${raceTime(fl.time)}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (mk != null) {
                                Column(
                                    Modifier.weight(1f).background(coral.copy(0.14f), RoundedCornerShape(9.dp))
                                        .border(1.dp, coral.copy(0.45f), RoundedCornerShape(9.dp)).padding(8.dp)
                                ) {
                                    Text(if (zh) "💥 最多击倒" else "💥 MOST KOs", color = coral, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    Text("${mk.nickname} · ${mk.kos} KO", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // Personal stats
                    if (mine != null) {
                        Column(
                            Modifier.fillMaxWidth().background(card, RoundedCornerShape(10.dp)).padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(if (zh) "个人本局统计" else "Your Stats", color = yellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (zh) "极速 ${mine.peakSpeedKmh.toInt()} km/h" else "Top ${mine.peakSpeedKmh.toInt()} km/h", fontSize = 11.sp, color = Color.White)
                                Text(if (zh) "加速门 ${mine.gates} (×${mine.longestChain})" else "Gates ${mine.gates} (×${mine.longestChain})", fontSize = 11.sp, color = cyan)
                                Text(if (zh) "精准压弯 ${mine.cleanTurns}" else "Apexes ${mine.cleanTurns}", fontSize = 11.sp, color = yellow)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (zh) "尾流超车 ${mine.draftPasses}" else "Draft ${mine.draftPasses}", fontSize = 11.sp, color = onlineMuted)
                                Text(if (zh) "漂移涡轮 ${mine.driftBoosts}" else "Drift ${mine.driftBoosts}", fontSize = 11.sp, color = cyan)
                                Text(if (zh) "拼刀 ${mine.clashes} · KO ${mine.kos}" else "Clashes ${mine.clashes} · KO ${mine.kos}", fontSize = 11.sp, color = coral)
                            }
                        }
                    }

                    // Standings Table
                    Column(
                        Modifier.fillMaxWidth().background(Color(0xFF101526), RoundedCornerShape(10.dp)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (zh) "最终排名" else "Standings", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(if (zh) "成绩 / 最快圈 / KO" else "Time / Best Lap / KO", color = onlineMuted, fontSize = 10.sp)
                        }
                        finished.standings.forEach { row ->
                            val isSelf = row.slot == ui.localSlot
                            val colHex = paint[row.paint.coerceIn(0, paint.lastIndex)]
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (isSelf) yellow.copy(0.15f) else Color.Transparent, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("P${row.rank}", Modifier.width(24.dp), color = if (row.rank == 1 || isSelf) yellow else onlineMuted, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                Box(Modifier.width(4.dp).height(18.dp).background(Color(colHex or 0xFF000000.toInt()), RoundedCornerShape(2.dp)))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            row.nickname,
                                            color = if (isSelf) yellow else Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelf) FontWeight.Black else FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (row.kind == SlotKind.AI) {
                                            Text("BOT", color = cyan, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                        }
                                        if (row.offline) {
                                            Text(if (zh) "离线" else "OFF", color = coral, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (row.bestLap != null) {
                                        Text("BL ${raceTime(row.bestLap)}", color = onlineMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                                val timeStr = when {
                                    row.dnf || row.finishTime == null -> "DNF"
                                    row.rank == 1 || row.gapSeconds == null || row.gapSeconds <= 0.001f -> raceTime(row.finishTime)
                                    else -> String.format(Locale.ROOT, "+%.3fs", row.gapSeconds)
                                }
                                Text(
                                    timeStr,
                                    color = if (row.dnf) coral else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    "${row.kos} KO",
                                    Modifier.width(34.dp),
                                    color = if (row.kos > 0) yellow else onlineMuted.copy(0.6f),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(0.12f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onReturnLobby,
                        enabled = ui.isHost || !ui.returnLobbyVoted,
                        modifier = Modifier.weight(1.4f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = panel),
                    ) {
                        val label = when {
                            ui.returnLobbyVoted && !ui.isHost -> if (zh) "等待返回大厅 (${secondsLeft}s)" else "Waiting (${secondsLeft}s)"
                            else -> if (zh) "返回大厅 (${secondsLeft}s)" else "Return to Lobby (${secondsLeft}s)"
                        }
                        Text(label, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    }
                    Button(
                        onClick = onLeaveRoom,
                        modifier = Modifier.weight(0.8f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282F4A), contentColor = Color.White),
                    ) {
                        Text(if (zh) "离开" else "Leave", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

package dev.wasmdemo.lab

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

internal enum class ConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

internal data class SavedOnlineSession(
    val serverUrl: String,
    val roomKey: String,
    val sessionToken: String,
    val savedAtMs: Long,
) {
    fun isWithinReconnectWindow(nowMs: Long): Boolean = nowMs - savedAtMs < 30_000L
}

internal data class OnlineUiState(
    val connection: ConnectionState = ConnectionState.IDLE,
    val serverUrl: String = DEFAULT_MOTO_SERVER_URL,
    val nickname: String = "",
    val zh: Boolean = true,
    val roomKey: String = "",
    val playerId: String = "",
    val sessionToken: String = "",
    val localSlot: Int = 0,
    val hostSlot: Int = 0,
    val phase: RoomPhase = RoomPhase.LOBBY,
    val raceId: Int = 0,
    val allowSoloStart: Boolean = false,
    val settings: RoomSettings = RoomSettings(),
    val slots: List<SlotInfo> = emptyList(),
    val humanCount: Int = 0,
    val pingMs: Int = 0,
    val serverTimeOffsetMs: Long = 0L,
    val raceTrack: Int = 0,
    val raceLaps: Int = 2,
    val raceCombatEnabled: Boolean = true,
    val raceAiLevel: Int = 1,
    val gridOrder: List<Int> = emptyList(),
    val loadDeadlineMs: Long = 0L,
    val countdownCount: Int = 0,
    val countdownGoAtMs: Long = 0L,
    val graceLeaderNickname: String = "",
    val graceEndsAtMs: Long = 0L,
    val raceFinished: ServerMsg.RaceFinished? = null,
    val returnLobbyVoted: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val bannerMessage: String? = null,
    val changedSettingsHint: String? = null,
    val health: HealthInfo? = null,
    val healthChecking: Boolean = false,
    val healthError: String? = null,
    val savedSession: SavedOnlineSession? = null,
) {
    val inRoom: Boolean get() = roomKey.isNotEmpty() && phase != RoomPhase.CLOSED
    val isHost: Boolean get() = inRoom && localSlot == hostSlot
    val localSlotInfo: SlotInfo? get() = slots.firstOrNull { it.slot == localSlot }
    val isLocalReady: Boolean get() = localSlotInfo?.ready == true
    val minHumansToStart: Int get() = if (allowSoloStart) 1 else 2
    val allNonHostReady: Boolean
        get() = slots.filter { it.kind == SlotKind.HUMAN && it.connected && it.slot != hostSlot }.all { it.ready }
    val canStartRace: Boolean
        get() = isHost && phase == RoomPhase.LOBBY && humanCount >= minHumansToStart && allNonHostReady
}

/** Pure state transition function for server messages (fully JVM-unit-testable). */
internal fun reduceOnlineState(state: OnlineUiState, msg: ServerMsg, nowMs: Long): OnlineUiState {
    return when (msg) {
        is ServerMsg.Welcome -> state.copy(
            connection = ConnectionState.CONNECTED,
            roomKey = msg.roomKey,
            playerId = msg.playerId,
            localSlot = msg.slot.coerceIn(0, 7),
            sessionToken = msg.sessionToken,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
            errorCode = null,
            errorMessage = null,
            bannerMessage = if (msg.reconnected) {
                if (state.zh) "已重新连接房间 ${msg.roomKey}" else "Reconnected to room ${msg.roomKey}"
            } else null,
            savedSession = SavedOnlineSession(state.serverUrl, msg.roomKey, msg.sessionToken, nowMs),
        )
        is ServerMsg.RoomState -> {
            val prevSettings = state.settings
            val settingsChanged = state.inRoom && state.phase == RoomPhase.LOBBY && msg.phase == RoomPhase.LOBBY &&
                state.slots.isNotEmpty() && prevSettings != msg.settings
            val hint = if (settingsChanged) {
                buildSettingsChangeHint(prevSettings, msg.settings, state.zh)
            } else if (msg.phase != RoomPhase.LOBBY) {
                null
            } else {
                state.changedSettingsHint
            }
            val returningToLobby = msg.phase == RoomPhase.LOBBY && state.phase != RoomPhase.LOBBY
            state.copy(
                roomKey = msg.roomKey,
                phase = msg.phase,
                hostSlot = msg.hostSlot.coerceIn(0, 7),
                raceId = msg.raceId,
                allowSoloStart = msg.allowSoloStart,
                settings = msg.settings,
                slots = msg.slots,
                humanCount = msg.humanCount,
                serverTimeOffsetMs = msg.serverTimeMs - nowMs,
                changedSettingsHint = hint,
                raceFinished = if (returningToLobby) null else state.raceFinished,
                returnLobbyVoted = if (returningToLobby) false else state.returnLobbyVoted,
                countdownCount = if (returningToLobby) 0 else state.countdownCount,
                graceEndsAtMs = if (returningToLobby) 0L else state.graceEndsAtMs,
            )
        }
        is ServerMsg.HostChanged -> state.copy(
            hostSlot = msg.newHostSlot.coerceIn(0, 7),
            bannerMessage = if (state.zh) {
                "房主已变更为 ${msg.newHostNickname}"
            } else {
                "Host changed to ${msg.newHostNickname}"
            },
        )
        is ServerMsg.RaceLoading -> state.copy(
            phase = RoomPhase.LOADING,
            raceId = msg.raceId,
            raceTrack = msg.track.coerceIn(0, 6),
            raceLaps = msg.laps.coerceIn(1, 3),
            raceCombatEnabled = msg.combatEnabled,
            raceAiLevel = msg.aiLevel.coerceIn(0, 2),
            gridOrder = msg.gridOrder,
            loadDeadlineMs = msg.loadDeadlineMs,
            slots = if (msg.slots.size == 8) msg.slots else state.slots,
            countdownCount = 0,
            graceEndsAtMs = 0L,
            raceFinished = null,
            returnLobbyVoted = false,
            errorCode = null,
            errorMessage = null,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
        )
        is ServerMsg.RaceCountdown -> state.copy(
            phase = RoomPhase.COUNTDOWN,
            raceId = msg.raceId,
            countdownCount = msg.count,
            countdownGoAtMs = msg.goAtMs,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
        )
        is ServerMsg.RaceStarted -> state.copy(
            phase = RoomPhase.RACING,
            raceId = msg.raceId,
            raceTrack = msg.track.coerceIn(0, 6),
            raceLaps = msg.laps.coerceIn(1, 3),
            raceCombatEnabled = msg.combatEnabled,
            raceAiLevel = msg.aiLevel.coerceIn(0, 2),
            countdownCount = 0,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
        )
        is ServerMsg.FinishGrace -> state.copy(
            phase = RoomPhase.FINISH_GRACE,
            raceId = msg.raceId,
            graceLeaderNickname = msg.leaderNickname,
            graceEndsAtMs = msg.endsAtMs,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
        )
        is ServerMsg.RaceFinished -> state.copy(
            phase = RoomPhase.RESULTS,
            raceId = msg.raceId,
            raceFinished = msg,
            graceEndsAtMs = 0L,
            returnLobbyVoted = false,
            serverTimeOffsetMs = msg.serverTimeMs - nowMs,
        )
        is ServerMsg.ServerError -> {
            val detached = msg.code == "KICKED" || msg.code == "ROOM_CLOSED" || msg.code == "SESSION_EXPIRED"
            state.copy(
                roomKey = if (detached) "" else state.roomKey,
                sessionToken = if (detached) "" else state.sessionToken,
                phase = if (detached) RoomPhase.CLOSED else state.phase,
                slots = if (detached) emptyList() else state.slots,
                savedSession = if (detached) null else state.savedSession,
                errorCode = msg.code,
                errorMessage = localizedErrorMessage(msg.code, msg.message, state.zh),
            )
        }
        is ServerMsg.Pong -> {
            val rtt = max(1, (nowMs - msg.clientTimeMs).toInt().coerceAtMost(9999))
            val smoothed = if (state.pingMs <= 0) rtt else (state.pingMs * 0.65f + rtt * 0.35f).roundToInt()
            val offset = msg.serverTimeMs + rtt / 2 - nowMs
            val refreshed = if (state.inRoom && state.sessionToken.isNotEmpty()) {
                SavedOnlineSession(state.serverUrl, state.roomKey, state.sessionToken, nowMs)
            } else state.savedSession
            state.copy(pingMs = smoothed, serverTimeOffsetMs = offset, savedSession = refreshed)
        }
    }
}

private fun buildSettingsChangeHint(prev: RoomSettings, next: RoomSettings, zh: Boolean): String? {
    val parts = ArrayList<String>(3)
    if (prev.track != next.track) {
        val name = if (next.track < 0) {
            if (zh) "随机赛道" else "Random Track"
        } else {
            trackDisplayName(next.track, zh)
        }
        parts.add(if (zh) "赛道 → $name" else "Track → $name")
    }
    if (prev.laps != next.laps) {
        parts.add(if (zh) "圈数 → ${next.laps} 圈" else "Laps → ${next.laps}")
    }
    if (prev.combatEnabled != next.combatEnabled) {
        parts.add(
            if (next.combatEnabled) {
                if (zh) "模式 → 标准战斗" else "Mode → Standard Combat"
            } else {
                if (zh) "模式 → 纯净竞速" else "Mode → Pure Racing"
            }
        )
    }
    if (prev.aiFill != next.aiFill || (next.aiFill && prev.aiLevel != next.aiLevel)) {
        parts.add(
            if (!next.aiFill) {
                if (zh) "AI 补位 → 关" else "AI Fill → Off"
            } else {
                if (zh) "AI → ${levels[next.aiLevel]}" else "AI → ${levelNameEn(next.aiLevel)}"
            }
        )
    }
    return if (parts.isEmpty()) null else parts.joinToString("  ·  ")
}

internal fun trackDisplayName(track: Int, zh: Boolean): String {
    val idx = track.coerceIn(0, circuits.lastIndex)
    return if (zh) circuits[idx] else circuitsEn[idx]
}

internal fun levelNameEn(level: Int): String = when (level.coerceIn(0, 2)) {
    0 -> "Street"
    1 -> "Pro"
    else -> "Extreme"
}

internal val circuitsEn = listOf(
    "Pacific Coast", "Neo Kowloon", "Orbital Spire",
    "Mount Fuji", "Guilin Li River", "Shanghai Bund", "Brooklyn Bridge",
)
internal val setupsEn = listOf("Balanced", "Grip", "Sprint")
internal val weaponsEn = listOf("Fist", "Kick", "Chain", "Bat")

// --- TLS Helper trusting System CAs + User CAs + bundled fedora_dev_ca.crt ---

internal object MotoTls {
    @Volatile private var cachedFactory: SSLSocketFactory? = null

    fun sslSocketFactory(context: Context?): SSLSocketFactory {
        cachedFactory?.let { return it }
        synchronized(this) {
            cachedFactory?.let { return it }
            val factory = buildFactory(context)
            cachedFactory = factory
            return factory
        }
    }

    private fun buildFactory(context: Context?): SSLSocketFactory {
        val defaultTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        val defaultTm = defaultTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        val extraTm = context?.let { loadRawCaTrustManager(it) }
        if (defaultTm == null && extraTm == null) {
            return SSLSocketFactory.getDefault() as SSLSocketFactory
        }
        val composite = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                defaultTm?.checkClientTrusted(chain, authType)
                    ?: extraTm?.checkClientTrusted(chain, authType)
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (defaultTm != null) {
                    try {
                        defaultTm.checkServerTrusted(chain, authType)
                        return
                    } catch (e: CertificateException) {
                        if (extraTm == null) throw e
                    }
                }
                extraTm?.checkServerTrusted(chain, authType)
                    ?: throw CertificateException("No trust manager available")
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> {
                val list = ArrayList<X509Certificate>()
                defaultTm?.acceptedIssuers?.let { list.addAll(it) }
                extraTm?.acceptedIssuers?.let { list.addAll(it) }
                return list.toTypedArray()
            }
        }
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf(composite), SecureRandom())
        return ssl.socketFactory
    }

    private fun loadRawCaTrustManager(context: Context): X509TrustManager? {
        return try {
            val cf = CertificateFactory.getInstance("X.509")
            val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            context.resources.openRawResource(R.raw.fedora_dev_ca).use { stream ->
                val cert = cf.generateCertificate(stream)
                ks.setCertificateEntry("fedora_dev_ca", cert)
            }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
            tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        } catch (e: Exception) {
            Log.w("MotoNet", "Failed to load bundled fedora_dev_ca", e)
            null
        }
    }
}

// --- Zero-Dependency RFC 6455 WebSocket Client (wss:// and ws://) ---

internal class SimpleWebSocket(
    private val url: String,
    private val sslSocketFactory: SSLSocketFactory,
    private val onOpen: () -> Unit,
    private val onText: (String) -> Unit,
    private val onBinary: (ByteArray) -> Unit,
    private val onClosed: (reason: String) -> Unit,
) {
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val rng = SecureRandom()
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null

    fun connectAsync() {
        Thread({
            try {
                runLoop()
            } catch (e: Exception) {
                if (!closed.getAndSet(true)) {
                    onClosed(e.message ?: e.javaClass.simpleName)
                }
            } finally {
                closeSocketQuietly()
            }
        }, "MotoWS").apply {
            isDaemon = true
            start()
        }
    }

    private fun runLoop() {
        val uri = URI(url)
        val secure = uri.scheme.equals("wss", ignoreCase = true)
        val host = uri.host ?: throw IOException("Missing host in $url")
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        val path = buildString {
            append(if (uri.rawPath.isNullOrEmpty()) "/" else uri.rawPath)
            if (!uri.rawQuery.isNullOrEmpty()) {
                append('?').append(uri.rawQuery)
            }
        }

        val raw = Socket()
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress(host, port), 8000)

        val activeSocket: Socket = if (secure) {
            val ssl = sslSocketFactory.createSocket(raw, host, port, true) as SSLSocket
            val params = ssl.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            if (!isIpLiteral(host)) {
                try {
                    params.serverNames = listOf(SNIHostName(host))
                } catch (_: IllegalArgumentException) {
                    // Host not valid SNI DNS name
                }
            }
            ssl.sslParameters = params
            ssl.soTimeout = 10_000
            ssl.startHandshake()
            ssl.soTimeout = 0
            ssl
        } else {
            raw
        }
        socket = activeSocket

        val input = BufferedInputStream(activeSocket.getInputStream(), 16384)
        val output = activeSocket.getOutputStream()
        out = output

        // RFC 6455 HTTP/1.1 Upgrade handshake
        val keyBytes = ByteArray(16).also { rng.nextBytes(it) }
        val wsKey = Base64.getEncoder().encodeToString(keyBytes)
        val hostHeader = if ((secure && port == 443) || (!secure && port == 80)) host else "$host:$port"
        val req = buildString {
            append("GET ").append(path).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("\r\n")
        }
        synchronized(writeLock) {
            output.write(req.toByteArray(Charsets.US_ASCII))
            output.flush()
        }

        val statusLine = readAsciiLine(input) ?: throw EOFException("Closed during WS handshake")
        if (!statusLine.contains(" 101")) {
            throw IOException("WebSocket upgrade failed: $statusLine")
        }
        var acceptHeader: String? = null
        while (true) {
            val line = readAsciiLine(input) ?: throw EOFException("Closed reading WS headers")
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("Sec-WebSocket-Accept", ignoreCase = true)) {
                acceptHeader = line.substring(colon + 1).trim()
            }
        }
        val expectedAccept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1")
                .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
        )
        if (acceptHeader != expectedAccept) {
            throw IOException("Invalid Sec-WebSocket-Accept")
        }

        onOpen()

        // Frame read loop
        var fragOpcode = -1
        val fragBuf = ByteArrayOutputStream()
        while (!closed.get()) {
            val b0 = input.read()
            if (b0 < 0) break
            val b1 = input.read()
            if (b1 < 0) break
            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) {
                val h = readByte(input)
                val l = readByte(input)
                length = ((h shl 8) or l).toLong()
            } else if (length == 127L) {
                var acc = 0L
                for (k in 0 until 8) acc = (acc shl 8) or readByte(input).toLong()
                length = acc
            }
            if (length > 262_144L) throw IOException("WS frame too large: $length")
            val maskKey = if (masked) ByteArray(4).also { readFully(input, it) } else null
            val payload = ByteArray(length.toInt()).also { readFully(input, it) }
            if (maskKey != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
            }

            when (opcode) {
                0x8 -> { // Close
                    if (!closed.getAndSet(true)) onClosed("Server closed connection")
                    return
                }
                0x9 -> sendFrame(0xA, payload) // Ping -> Pong
                0xA -> Unit // Pong
                0x1, 0x2 -> {
                    if (fin) {
                        if (opcode == 0x1) onText(String(payload, Charsets.UTF_8)) else onBinary(payload)
                    } else {
                        fragOpcode = opcode
                        fragBuf.reset()
                        fragBuf.write(payload)
                    }
                }
                0x0 -> { // Continuation
                    if (fragOpcode != -1) {
                        fragBuf.write(payload)
                        if (fin) {
                            val combined = fragBuf.toByteArray()
                            val op = fragOpcode
                            fragOpcode = -1
                            fragBuf.reset()
                            if (op == 0x1) onText(String(combined, Charsets.UTF_8)) else onBinary(combined)
                        }
                    }
                }
            }
        }
        if (!closed.getAndSet(true)) onClosed("Disconnected")
    }

    fun sendText(text: String): Boolean = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))
    fun sendBinary(bytes: ByteArray): Boolean = sendFrame(0x2, bytes)

    private fun sendFrame(opcode: Int, payload: ByteArray): Boolean {
        if (closed.get()) return false
        val stream = out ?: return false
        return try {
            val mask = ByteArray(4).also { rng.nextBytes(it) }
            val header = ByteArrayOutputStream(14)
            header.write(0x80 or (opcode and 0x0F))
            when {
                payload.size < 126 -> header.write(0x80 or payload.size)
                payload.size <= 65535 -> {
                    header.write(0x80 or 126)
                    header.write((payload.size ushr 8) and 0xFF)
                    header.write(payload.size and 0xFF)
                }
                else -> {
                    header.write(0x80 or 127)
                    val len = payload.size.toLong()
                    for (shift in 56 downTo 0 step 8) header.write(((len ushr shift) and 0xFF).toInt())
                }
            }
            header.write(mask)
            val maskedPayload = ByteArray(payload.size)
            for (i in payload.indices) {
                maskedPayload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            synchronized(writeLock) {
                if (closed.get()) return false
                stream.write(header.toByteArray())
                stream.write(maskedPayload)
                stream.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun close() {
        if (!closed.getAndSet(true)) {
            try {
                val stream = out
                if (stream != null) {
                    synchronized(writeLock) {
                        stream.write(byteArrayOf(0x88.toByte(), 0x80.toByte(), 0, 0, 0, 0))
                        stream.flush()
                    }
                }
            } catch (_: Exception) {
            }
            closeSocketQuietly()
        }
    }

    private fun closeSocketQuietly() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        out = null
    }

    private fun readByte(input: InputStream): Int {
        val v = input.read()
        if (v < 0) throw EOFException("Unexpected EOF")
        return v
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) throw EOFException("Unexpected EOF")
            offset += n
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder(64)
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        return host.all { it in '0'..'9' || it == '.' }
    }
}

// --- High-level Online Room Controller (lives in RaceSession ViewModel) ---

internal class OnlineRoomController : AutoCloseable {
    private val _state = MutableStateFlow(OnlineUiState())
    val state: StateFlow<OnlineUiState> = _state.asStateFlow()
    val syncBuffer = OnlineSyncBuffer()

    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "MotoOnlineNet").apply { isDaemon = true }
    }
    private val sendExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MotoOnlineSend").apply { isDaemon = true }
    }
    private var pingFuture: ScheduledFuture<*>? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var ws: SimpleWebSocket? = null
    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null
    private var intentionalClose = false
    private val connSeq = AtomicInteger(0)
    private var reconnectAttempts = 0

    @Volatile private var onRaceLoadingHook: ((ServerMsg.RaceLoading) -> Unit)? = null
    @Volatile private var onRaceEndedHook: (() -> Unit)? = null

    fun bind(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val p = app.getSharedPreferences("motorush.online.v1", Context.MODE_PRIVATE)
        prefs = p
        val savedNick = sanitizeNickname(p.getString("nickname", null).orEmpty()).ifEmpty {
            val generated = "Rider-${Random.nextInt(1000, 9999)}"
            p.edit { putString("nickname", generated) }
            generated
        }
        val savedUrl = normalizeServerBaseUrl(p.getString("serverUrl", DEFAULT_MOTO_SERVER_URL) ?: DEFAULT_MOTO_SERVER_URL)
        val savedZh = p.getBoolean("zh", true)
        val tokKey = p.getString("sessionRoomKey", null).orEmpty()
        val tokVal = p.getString("sessionToken", null).orEmpty()
        val tokUrl = p.getString("sessionUrl", savedUrl) ?: savedUrl
        val tokAt = p.getLong("sessionSavedAt", 0L)
        val saved = if (tokKey.isNotEmpty() && tokVal.isNotEmpty() && (System.currentTimeMillis() - tokAt < 30_000L)) {
            SavedOnlineSession(tokUrl, tokKey, tokVal, tokAt)
        } else null
        _state.value = _state.value.copy(
            nickname = savedNick,
            serverUrl = savedUrl,
            zh = savedZh,
            savedSession = saved,
        )
    }

    fun setHooks(
        onRaceLoading: ((ServerMsg.RaceLoading) -> Unit)?,
        onRaceEnded: (() -> Unit)?,
    ) {
        onRaceLoadingHook = onRaceLoading
        onRaceEndedHook = onRaceEnded
    }

    fun setLanguage(zh: Boolean) {
        prefs?.edit { putBoolean("zh", zh) }
        _state.value = _state.value.copy(zh = zh)
    }

    fun setNickname(raw: String) {
        val clean = sanitizeNickname(raw)
        prefs?.edit { putString("nickname", clean) }
        _state.value = _state.value.copy(nickname = clean)
    }

    fun setServerUrl(raw: String) {
        val normalized = normalizeServerBaseUrl(raw)
        prefs?.edit { putString("serverUrl", normalized) }
        _state.value = _state.value.copy(serverUrl = normalized, health = null, healthError = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(errorCode = null, errorMessage = null, bannerMessage = null)
    }

    fun checkHealth(rawUrl: String = _state.value.serverUrl) {
        val normalized = normalizeServerBaseUrl(rawUrl)
        setServerUrl(normalized)
        _state.value = _state.value.copy(healthChecking = true, healthError = null)
        sendExec.execute {
            try {
                val url = URL(buildHealthUrl(normalized))
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    requestMethod = "GET"
                    if (this is HttpsURLConnection) {
                        sslSocketFactory = MotoTls.sslSocketFactory(appContext)
                    }
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                val parsed = if (code in 200..299) parseHealthJson(body) else null
                if (parsed != null && parsed.ok) {
                    _state.value = _state.value.copy(healthChecking = false, health = parsed, healthError = null)
                } else {
                    _state.value = _state.value.copy(
                        healthChecking = false,
                        health = null,
                        healthError = if (_state.value.zh) "服务异常 (HTTP $code)" else "Server error (HTTP $code)",
                    )
                }
            } catch (e: Exception) {
                val zh = _state.value.zh
                _state.value = _state.value.copy(
                    healthChecking = false,
                    health = null,
                    healthError = if (zh) "连接失败：${e.message ?: e.javaClass.simpleName}" else "Failed: ${e.message ?: e.javaClass.simpleName}",
                )
            }
        }
    }

    fun createRoom(serverUrl: String, profile: PlayerProfile) {
        val cleanNick = sanitizeNickname(profile.nickname)
        if (cleanNick.isEmpty()) {
            _state.value = _state.value.copy(
                errorCode = "INVALID_PROFILE",
                errorMessage = localizedErrorMessage("INVALID_PROFILE", "", _state.value.zh),
            )
            return
        }
        setNickname(cleanNick)
        setServerUrl(serverUrl)
        val p = profile.copy(nickname = cleanNick).clamped()
        connectAndSend(normalizeServerBaseUrl(serverUrl), encodeCreateRoom(p))
    }

    fun joinRoom(serverUrl: String, rawRoomKey: String, profile: PlayerProfile) {
        val key = normalizeRoomKey(rawRoomKey)
        if (!isValidRoomKey(key)) {
            _state.value = _state.value.copy(
                errorCode = "INVALID_ROOM_KEY",
                errorMessage = localizedErrorMessage("INVALID_ROOM_KEY", "", _state.value.zh),
            )
            return
        }
        val cleanNick = sanitizeNickname(profile.nickname)
        if (cleanNick.isEmpty()) {
            _state.value = _state.value.copy(
                errorCode = "INVALID_PROFILE",
                errorMessage = localizedErrorMessage("INVALID_PROFILE", "", _state.value.zh),
            )
            return
        }
        setNickname(cleanNick)
        setServerUrl(serverUrl)
        val p = profile.copy(nickname = cleanNick).clamped()
        connectAndSend(normalizeServerBaseUrl(serverUrl), encodeJoinRoom(key, p))
    }

    fun reconnectSaved() {
        val saved = _state.value.savedSession ?: return
        if (!saved.isWithinReconnectWindow(System.currentTimeMillis())) {
            clearSavedSession()
            _state.value = _state.value.copy(
                errorCode = "SESSION_EXPIRED",
                errorMessage = localizedErrorMessage("SESSION_EXPIRED", "", _state.value.zh),
            )
            return
        }
        setServerUrl(saved.serverUrl)
        connectAndSend(saved.serverUrl, encodeReconnect(saved.roomKey, saved.sessionToken))
    }

    private fun connectAndSend(baseUrl: String, initialJson: String) {
        disconnectInternal(intentional = true, keepRoomState = false)
        intentionalClose = false
        reconnectAttempts = 0
        syncBuffer.reset()
        val id = connSeq.incrementAndGet()
        _state.value = _state.value.copy(
            connection = ConnectionState.CONNECTING,
            errorCode = null,
            errorMessage = null,
            bannerMessage = null,
        )
        openWebSocket(id, baseUrl, initialJson)
    }

    private fun openWebSocket(id: Int, baseUrl: String, initialJson: String) {
        val wsUrl = buildWsUrl(baseUrl)
        val factory = MotoTls.sslSocketFactory(appContext)
        val client = SimpleWebSocket(
            url = wsUrl,
            sslSocketFactory = factory,
            onOpen = {
                if (connSeq.get() != id) return@SimpleWebSocket
                reconnectAttempts = 0
                ws?.sendText(initialJson)
                startPingLoop(id)
            },
            onText = { text ->
                if (connSeq.get() != id) return@SimpleWebSocket
                val msg = parseServerMessage(text) ?: return@SimpleWebSocket
                handleServerMessage(msg)
            },
            onBinary = { bytes ->
                if (connSeq.get() != id) return@SimpleWebSocket
                val snap = decodeSnapshotFrame(bytes) ?: return@SimpleWebSocket
                val curRaceId = _state.value.raceId
                if (curRaceId != 0 && snap.raceId != curRaceId) return@SimpleWebSocket
                syncBuffer.push(snap, System.nanoTime() / 1_000_000_000f)
            },
            onClosed = { reason ->
                if (connSeq.get() != id) return@SimpleWebSocket
                stopPingLoop()
                handleUnexpectedDisconnect(baseUrl, reason)
            },
        )
        ws = client
        client.connectAsync()
    }

    private fun handleServerMessage(msg: ServerMsg) {
        val nowMs = System.currentTimeMillis()
        val next = reduceOnlineState(_state.value, msg, nowMs)
        _state.value = next

        when (msg) {
            is ServerMsg.Welcome -> persistSession(next.serverUrl, msg.roomKey, msg.sessionToken, nowMs)
            is ServerMsg.Pong -> {
                if (next.inRoom && next.sessionToken.isNotEmpty()) {
                    persistSession(next.serverUrl, next.roomKey, next.sessionToken, nowMs)
                }
            }
            is ServerMsg.RaceLoading -> {
                syncBuffer.reset()
                onRaceLoadingHook?.invoke(msg)
            }
            is ServerMsg.RaceFinished -> {
                onRaceEndedHook?.invoke()
            }
            is ServerMsg.ServerError -> {
                if (msg.code == "KICKED" || msg.code == "ROOM_CLOSED" || msg.code == "SESSION_EXPIRED") {
                    clearSavedSession()
                    disconnectInternal(intentional = true, keepRoomState = true)
                    onRaceEndedHook?.invoke()
                }
            }
            is ServerMsg.RoomState -> {
                if (msg.phase == RoomPhase.LOBBY) {
                    onRaceEndedHook?.invoke()
                }
            }
            else -> Unit
        }
    }

    private fun handleUnexpectedDisconnect(baseUrl: String, reason: String) {
        if (intentionalClose) return
        val cur = _state.value
        val nowMs = System.currentTimeMillis()
        val refreshedSaved = if (cur.inRoom && cur.sessionToken.isNotEmpty()) {
            persistSession(cur.serverUrl, cur.roomKey, cur.sessionToken, nowMs)
            SavedOnlineSession(cur.serverUrl, cur.roomKey, cur.sessionToken, nowMs)
        } else cur.savedSession
        val canRetry = cur.inRoom && cur.sessionToken.isNotEmpty() && reconnectAttempts < 6
        if (canRetry) {
            reconnectAttempts++
            val delaySec = minOf(5L, reconnectAttempts.toLong())
            _state.value = cur.copy(
                connection = ConnectionState.RECONNECTING,
                savedSession = refreshedSaved,
                bannerMessage = if (cur.zh) "连接断开，${delaySec}s 后尝试重连…" else "Connection lost. Reconnecting in ${delaySec}s…",
            )
            reconnectFuture?.cancel(false)
            reconnectFuture = scheduler.schedule({
                if (intentionalClose) return@schedule
                val s = _state.value
                if (!s.inRoom || s.sessionToken.isEmpty()) return@schedule
                val id = connSeq.incrementAndGet()
                openWebSocket(id, baseUrl, encodeReconnect(s.roomKey, s.sessionToken))
            }, delaySec, TimeUnit.SECONDS)
        } else {
            _state.value = cur.copy(
                connection = ConnectionState.IDLE,
                savedSession = refreshedSaved,
                errorCode = "CONNECTION_FAILED",
                errorMessage = if (cur.inRoom) {
                    if (cur.zh) "与服务器断开连接（$reason）" else "Disconnected from server ($reason)"
                } else {
                    localizedErrorMessage("CONNECTION_FAILED", reason, cur.zh)
                },
            )
        }
    }

    private fun startPingLoop(id: Int) {
        stopPingLoop()
        pingFuture = scheduler.scheduleWithFixedDelay({
            if (connSeq.get() != id) return@scheduleWithFixedDelay
            val cur = _state.value
            val rtt = cur.pingMs.takeIf { it > 0 }
            ws?.sendText(encodePing(System.currentTimeMillis(), rtt))
        }, 250L, 2000L, TimeUnit.MILLISECONDS)
    }

    private fun stopPingLoop() {
        pingFuture?.cancel(false)
        pingFuture = null
    }

    fun updateProfile(profile: PlayerProfile) {
        val clean = profile.clamped()
        setNickname(clean.nickname)
        sendTextAsync(encodeUpdateProfile(clean))
    }

    fun updateSettings(settings: RoomSettings) {
        sendTextAsync(encodeUpdateSettings(settings))
    }

    fun setReady(ready: Boolean) {
        sendTextAsync(encodeSetReady(ready))
    }

    fun kickPlayer(slot: Int) {
        sendTextAsync(encodeKickPlayer(slot))
    }

    fun startRace() {
        sendTextAsync(encodeStartRace())
    }

    fun sendClientLoaded(raceId: Int) {
        sendTextAsync(encodeClientLoaded(raceId))
    }

    fun returnLobby() {
        _state.value = _state.value.copy(returnLobbyVoted = true)
        sendTextAsync(encodeReturnLobby())
    }

    fun sendInputFrame(
        seq: Int,
        clientTick: Int,
        heldMask: Int,
        pressedMask: Int,
        steer: Float,
        gas: Float,
        brake: Float,
    ) {
        val payload = encodeInputFrame(seq, clientTick, heldMask, pressedMask, steer, gas, brake)
        sendExec.execute {
            ws?.sendBinary(payload)
        }
    }

    fun leaveRoom() {
        val activeWs = ws
        ws = null
        intentionalClose = true
        clearSavedSession()
        syncBuffer.reset()
        onRaceEndedHook?.invoke()
        disconnectInternal(intentional = true, keepRoomState = false, closeWs = false)
        sendExec.execute {
            try { activeWs?.sendText(encodeLeaveRoom()) } catch (_: Exception) {}
            activeWs?.close()
        }
    }

    private fun sendTextAsync(json: String) {
        sendExec.execute {
            ws?.sendText(json)
        }
    }

    private fun disconnectInternal(intentional: Boolean, keepRoomState: Boolean, closeWs: Boolean = true) {
        intentionalClose = intentional
        connSeq.incrementAndGet()
        stopPingLoop()
        reconnectFuture?.cancel(false)
        reconnectFuture = null
        if (closeWs) {
            ws?.close()
        }
        ws = null
        if (!keepRoomState) {
            val cur = _state.value
            _state.value = OnlineUiState(
                connection = ConnectionState.IDLE,
                serverUrl = cur.serverUrl,
                nickname = cur.nickname,
                zh = cur.zh,
                health = cur.health,
                savedSession = cur.savedSession,
            )
        } else {
            _state.value = _state.value.copy(connection = ConnectionState.IDLE)
        }
    }

    private fun persistSession(serverUrl: String, roomKey: String, sessionToken: String, nowMs: Long) {
        prefs?.edit {
            putString("sessionUrl", serverUrl)
            putString("sessionRoomKey", roomKey)
            putString("sessionToken", sessionToken)
            putLong("sessionSavedAt", nowMs)
        }
    }

    private fun clearSavedSession() {
        prefs?.edit {
            remove("sessionRoomKey")
            remove("sessionToken")
            remove("sessionSavedAt")
        }
        _state.value = _state.value.copy(savedSession = null)
    }

    override fun close() {
        disconnectInternal(intentional = true, keepRoomState = false)
        scheduler.shutdownNow()
        sendExec.shutdownNow()
    }
}

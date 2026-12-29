package dev.wasmdemo.lab

import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal const val PROTOCOL_VERSION = 1
internal const val DEFAULT_MOTO_SERVER_URL = "https://fedora.local:3457"
internal const val FALLBACK_LAN_SERVER_URL = "https://192.168.100.157:3457"
internal const val ROOM_KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
internal const val FRAME_INPUT: Int = 0x01
internal const val FRAME_SNAPSHOT: Int = 0x02
internal const val INPUT_FRAME_BYTES = 18
internal const val SNAPSHOT_FRAME_BYTES = 504

internal fun normalizeRoomKey(raw: String): String {
    val sb = StringBuilder(6)
    for (ch in raw.trim()) {
        if (ch == ' ' || ch == '-' || ch == '\t' || ch == '\n' || ch == '\r') continue
        sb.append(ch.uppercaseChar())
    }
    return sb.toString()
}

internal fun isValidRoomKey(key: String): Boolean {
    if (key.length != 6) return false
    for (ch in key) {
        if (ch !in ROOM_KEY_ALPHABET) return false
    }
    return true
}

internal fun extractRoomKeyFromUri(rawUri: String?): String? {
    if (rawUri.isNullOrBlank()) return null
    val parsed = try { URI(rawUri.trim()) } catch (_: Exception) { return null }
    // Support motorush://room/K7M2PX or https://.../moto?room=K7M2PX
    if (parsed.scheme.equals("motorush", ignoreCase = true)) {
        val seg = parsed.path?.trim('/')?.substringAfterLast('/')
        if (!seg.isNullOrEmpty()) {
            val k = normalizeRoomKey(seg)
            if (isValidRoomKey(k)) return k
        }
    }
    val query = parsed.rawQuery ?: return null
    for (pair in query.split('&')) {
        val idx = pair.indexOf('=')
        if (idx <= 0) continue
        val key = pair.substring(0, idx)
        if (key == "room") {
            val value = normalizeRoomKey(pair.substring(idx + 1))
            if (isValidRoomKey(value)) return value
        }
    }
    return null
}

internal fun sanitizeNickname(raw: String): String {
    val sb = StringBuilder(16)
    for (ch in raw) {
        val code = ch.code
        if (code in 0x00..0x1F || code in 0x7F..0x9F) continue
        sb.append(ch)
    }
    val trimmed = sb.toString().trim()
    return if (trimmed.length > 16) trimmed.substring(0, 16).trimEnd() else trimmed
}

internal fun normalizeServerBaseUrl(raw: String): String {
    var url = raw.trim().trimEnd('/')
    if (url.isEmpty()) return DEFAULT_MOTO_SERVER_URL
    if (url.endsWith("/ws")) url = url.removeSuffix("/ws")
    if (url.endsWith("/health")) url = url.removeSuffix("/health")
    if (!url.contains("://")) url = "https://$url"
    return when {
        url.startsWith("wss://", ignoreCase = true) -> "https://" + url.substring(6)
        url.startsWith("ws://", ignoreCase = true) -> "http://" + url.substring(5)
        else -> url
    }
}

internal fun buildWsUrl(serverUrl: String): String {
    val base = normalizeServerBaseUrl(serverUrl)
    return when {
        base.startsWith("https://", ignoreCase = true) -> "wss://" + base.substring(8) + "/ws"
        base.startsWith("http://", ignoreCase = true) -> "ws://" + base.substring(7) + "/ws"
        else -> "wss://$base/ws"
    }
}

internal fun buildHealthUrl(serverUrl: String): String = "${normalizeServerBaseUrl(serverUrl)}/health"

internal fun buildInviteUrl(serverUrl: String, roomKey: String): String {
    val base = normalizeServerBaseUrl(serverUrl)
    val uri = try { URI(base) } catch (_: Exception) { null }
    val host = uri?.host ?: "fedora.local"
    val scheme = if (uri?.scheme.equals("http", ignoreCase = true)) "http" else "https"
    // Web client runs on port 3456 when server is on 3457 on the same LAN host.
    val webPort = when (uri?.port) {
        3457 -> ":3456"
        -1, 80, 443 -> ""
        else -> ":${uri?.port}"
    }
    return "$scheme://$host$webPort/moto?room=${normalizeRoomKey(roomKey)}"
}

internal data class PlayerProfile(
    val nickname: String,
    val paint: Int,   // 0..6 (protocol constraint)
    val neon: Int,    // 0..5
    val tune: Int,    // 0..2
    val weapon: Int,  // 0..3
) {
    fun clamped(): PlayerProfile = copy(
        nickname = sanitizeNickname(nickname).ifEmpty { "Rider" },
        paint = paint.coerceIn(0, 6),
        neon = neon.coerceIn(0, 5),
        tune = tune.coerceIn(0, 2),
        weapon = weapon.coerceIn(0, 3),
    )
}

internal data class RoomSettings(
    val track: Int = -1,
    val laps: Int = 2,
    val combatEnabled: Boolean = true,
    val aiFill: Boolean = true,
    val aiLevel: Int = 1,
)

internal enum class RoomPhase(val wire: String) {
    LOBBY("lobby"),
    LOADING("loading"),
    COUNTDOWN("countdown"),
    RACING("racing"),
    FINISH_GRACE("finish_grace"),
    RESULTS("results"),
    CLOSED("closed");

    companion object {
        fun fromWire(value: String?): RoomPhase =
            entries.firstOrNull { it.wire == value } ?: LOBBY
    }
}

internal enum class SlotKind(val wire: String) {
    HUMAN("human"),
    AI("ai"),
    EMPTY("empty");

    companion object {
        fun fromWire(value: String?): SlotKind =
            entries.firstOrNull { it.wire == value } ?: EMPTY
    }
}

internal data class SlotInfo(
    val slot: Int,
    val kind: SlotKind,
    val playerId: String?,
    val nickname: String,
    val paint: Int,
    val neon: Int,
    val tune: Int,
    val weapon: Int,
    val ready: Boolean,
    val connected: Boolean,
    val aiControlled: Boolean,
    val offline: Boolean,
    val reconnectDeadlineMs: Long?,
    val pingMs: Int,
    val isHost: Boolean,
)

internal data class StandingEntry(
    val rank: Int,
    val slot: Int,
    val kind: SlotKind,
    val nickname: String,
    val paint: Int,
    val neon: Int,
    val offline: Boolean,
    val dnf: Boolean,
    val finishTime: Float?,
    val gapSeconds: Float?,
    val distance: Float,
    val bestLap: Float?,
    val laps: List<Float>,
    val kos: Int,
    val clashes: Int,
    val peakSpeedKmh: Float,
    val gates: Int,
    val longestChain: Int,
    val cleanTurns: Int,
    val draftPasses: Int,
    val driftBoosts: Int,
    val nearMisses: Int,
)

internal data class FastestLapHighlight(val slot: Int, val nickname: String, val time: Float)
internal data class MostKosHighlight(val slot: Int, val nickname: String, val kos: Int)
internal data class RaceHighlights(
    val fastestLap: FastestLapHighlight?,
    val mostKos: MostKosHighlight?,
)

internal data class HealthInfo(
    val ok: Boolean,
    val protocolVersion: Int,
    val serverTimeMs: Long,
    val activeRooms: Int,
    val onlinePlayers: Int,
    val allowSoloStart: Boolean,
    val tls: Boolean,
)

internal sealed interface ServerMsg {
    data class Welcome(
        val protocolVersion: Int,
        val roomKey: String,
        val playerId: String,
        val slot: Int,
        val sessionToken: String,
        val serverTimeMs: Long,
        val reconnected: Boolean,
    ) : ServerMsg

    data class RoomState(
        val roomKey: String,
        val phase: RoomPhase,
        val hostSlot: Int,
        val raceId: Int,
        val allowSoloStart: Boolean,
        val settings: RoomSettings,
        val slots: List<SlotInfo>,
        val humanCount: Int,
        val serverTimeMs: Long,
    ) : ServerMsg

    data class HostChanged(
        val previousHostSlot: Int,
        val newHostSlot: Int,
        val newHostNickname: String,
        val reason: String,
    ) : ServerMsg

    data class RaceLoading(
        val raceId: Int,
        val track: Int,
        val laps: Int,
        val combatEnabled: Boolean,
        val aiFill: Boolean,
        val aiLevel: Int,
        val gridOrder: List<Int>,
        val loadDeadlineMs: Long,
        val slots: List<SlotInfo>,
        val serverTimeMs: Long,
    ) : ServerMsg

    data class RaceCountdown(
        val raceId: Int,
        val count: Int,
        val goAtMs: Long,
        val serverTimeMs: Long,
    ) : ServerMsg

    data class RaceStarted(
        val raceId: Int,
        val track: Int,
        val laps: Int,
        val combatEnabled: Boolean,
        val aiLevel: Int,
        val tickRate: Int,
        val snapshotRate: Int,
        val startedAtMs: Long,
        val serverTimeMs: Long,
    ) : ServerMsg

    data class FinishGrace(
        val raceId: Int,
        val leaderSlot: Int,
        val leaderNickname: String,
        val leaderFinishTime: Float,
        val graceSeconds: Float,
        val endsAtMs: Long,
        val serverTimeMs: Long,
    ) : ServerMsg

    data class RaceFinished(
        val raceId: Int,
        val track: Int,
        val laps: Int,
        val returnLobbyAtMs: Long,
        val serverTimeMs: Long,
        val standings: List<StandingEntry>,
        val highlights: RaceHighlights,
    ) : ServerMsg

    data class ServerError(val code: String, val message: String) : ServerMsg
    data class Pong(val clientTimeMs: Long, val serverTimeMs: Long) : ServerMsg
}

// --- Binary Data Plane (Little-Endian) ---

internal data class InputFrameData(
    val seq: Int,
    val clientTick: Int,
    val heldMask: Int,
    val pressedMask: Int,
    val steerAxis: Short,
    val gasAxis: Int,
    val brakeAxis: Int,
)

internal fun encodeInputFrame(
    seq: Int,
    clientTick: Int,
    heldMask: Int,
    pressedMask: Int,
    steer: Float,
    gas: Float,
    brake: Float,
): ByteArray {
    val buf = ByteBuffer.allocate(INPUT_FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    buf.put(FRAME_INPUT.toByte())
    buf.put(0.toByte())
    buf.putShort((heldMask and 0xFFFF).toShort())
    buf.putInt(seq)
    buf.putInt(clientTick)
    buf.putShort((pressedMask and 0xFFFF).toShort())
    buf.putShort((steer.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767).toShort())
    buf.put((gas.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte())
    buf.put((brake.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte())
    return buf.array()
}

internal fun decodeInputFrame(bytes: ByteArray): InputFrameData? {
    if (bytes.size != INPUT_FRAME_BYTES) return null
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    if ((buf.get().toInt() and 0xFF) != FRAME_INPUT) return null
    buf.get() // flags
    val held = buf.short.toInt() and 0xFFFF
    val seq = buf.int
    val tick = buf.int
    val pressed = buf.short.toInt() and 0xFFFF
    val steer = buf.short
    val gas = buf.get().toInt() and 0xFF
    val brake = buf.get().toInt() and 0xFF
    return InputFrameData(seq, tick, held, pressed, steer, gas, brake)
}

internal data class SnapshotChallenge(
    val draft: Float,
    val driftCharge: Float,
    val flow: Float,
    val flowTier: Int,
    val nemesis: Int,
    val brakeNow: Boolean,
    val chain: Int,
    val gates: Int,
    val driftBoosts: Int,
    val nearMisses: Int,
    val clashes: Int,
    val kos: Int,
    val turnSpeed: Float,
    val turnDistance: Float,
    val draftPasses: Int,
)

internal data class SnapshotRider(
    val s: Float,
    val finish: Float,
    val events: Int,
    val x: Float,
    val height: Float,
    val yaw: Float,
    val pitch: Float,
    val lean: Float,
    val speed: Float,
    val vx: Float,
    val steer: Float,
    val slip: Float,
    val hp: Float,
    val stamina: Float,
    val nitro: Float,
    val weapon: Int,
    val item: Int,
    val boosting: Boolean,
    val active: Boolean,
    val drifting: Boolean,
    val attackSide: Float,
    val hitDir: Float,
    val lap: Int,
    val flowTier: Int,
    val phase: Float,
    val cooldown: Float,
    val crash: Float,
    val stun: Float,
    val shield: Float,
    val slide: Float,
)

internal data class SnapshotBox(val kind: Int, val wait: Float)
internal data class SnapshotOil(val s: Float, val x: Float, val life: Float)

internal data class SnapshotFrame(
    val flags: Int,
    val localSlot: Int,
    val position: Int,
    val serverTick: Int,
    val lastAckSeq: Int,
    val raceTime: Float,
    val graceLeft: Float,
    val raceId: Int,
    val challenge: SnapshotChallenge,
    val riders: Array<SnapshotRider>,
    val boxes: Array<SnapshotBox>,
    val oil: Array<SnapshotOil>,
) {
    val raceFinished: Boolean get() = (flags and 1) != 0
    val finishGraceActive: Boolean get() = (flags and 2) != 0
    val combatEnabled: Boolean get() = (flags and 4) != 0
}

private fun decodeSigned2(code: Int): Float = when (code and 0x03) {
    1 -> 1f
    2 -> -1f
    else -> 0f
}

private fun encodeSigned2(value: Float): Int = when {
    value > 0.5f -> 1
    value < -0.5f -> 2
    else -> 0
}

internal fun decodeSnapshotFrame(bytes: ByteArray): SnapshotFrame? {
    if (bytes.size != SNAPSHOT_FRAME_BYTES) return null
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    if ((buf.get().toInt() and 0xFF) != FRAME_SNAPSHOT) return null
    val flags = buf.get().toInt() and 0xFF
    val localSlot = (buf.get().toInt() and 0xFF).coerceIn(0, 7)
    val position = (buf.get().toInt() and 0xFF).coerceIn(1, 8)
    val serverTick = buf.int
    val lastAckSeq = buf.int
    val raceTime = buf.float
    val graceLeft = buf.float
    val raceId = buf.short.toInt() and 0xFFFF
    buf.short // reserved

    val challenge = SnapshotChallenge(
        draft = (buf.get().toInt() and 0xFF) / 255f,
        driftCharge = (buf.get().toInt() and 0xFF) / 255f,
        flow = (buf.get().toInt() and 0xFF) / 255f,
        flowTier = (buf.get().toInt() and 0xFF).coerceIn(0, 3),
        nemesis = buf.get().toInt(), // signed i8
        brakeNow = (buf.get().toInt() and 0xFF) != 0,
        chain = buf.short.toInt() and 0xFFFF,
        gates = buf.short.toInt() and 0xFFFF,
        driftBoosts = buf.short.toInt() and 0xFFFF,
        nearMisses = buf.short.toInt() and 0xFFFF,
        clashes = buf.short.toInt() and 0xFFFF,
        kos = buf.short.toInt() and 0xFFFF,
        turnSpeed = buf.short.toFloat() * 0.1f,
        turnDistance = (buf.short.toInt() and 0xFFFF).toFloat() * 0.1f,
        draftPasses = buf.short.toInt() and 0xFFFF,
    )

    val riders = Array(8) {
        val s = buf.float
        val finish = buf.float
        val events = buf.int
        val x = buf.short.toFloat() / 256f
        val height = (buf.short.toInt() and 0xFFFF).toFloat() / 256f
        val yaw = buf.short.toFloat() / 4096f
        val pitch = buf.short.toFloat() / 4096f
        val lean = buf.short.toFloat() / 4096f
        val speed = (buf.short.toInt() and 0xFFFF).toFloat() / 256f
        val vx = buf.short.toFloat() / 256f
        val steer = buf.short.toFloat() / 4096f
        val slip = (buf.get().toInt() and 0xFF) / 255f
        val hp = (buf.get().toInt() and 0xFF) * (100f / 255f)
        val stamina = (buf.get().toInt() and 0xFF) * (100f / 255f)
        val nitro = (buf.get().toInt() and 0xFF) * (100f / 255f)
        val packedState = buf.get().toInt() and 0xFF
        val packedSideHit = buf.get().toInt() and 0xFF
        val phase = buf.get().toFloat() / 60f
        val cooldown = (buf.get().toInt() and 0xFF) / 50f
        val crash = (buf.get().toInt() and 0xFF) / 50f
        val stun = (buf.get().toInt() and 0xFF) / 100f
        val shield = (buf.get().toInt() and 0xFF) / 50f
        val slide = (buf.get().toInt() and 0xFF) / 50f
        SnapshotRider(
            s = s,
            finish = finish,
            events = events,
            x = x,
            height = height,
            yaw = yaw,
            pitch = pitch,
            lean = lean,
            speed = speed,
            vx = vx,
            steer = steer,
            slip = slip,
            hp = hp,
            stamina = stamina,
            nitro = nitro,
            weapon = packedState and 0x03,
            item = (packedState ushr 2) and 0x07,
            boosting = ((packedState ushr 5) and 1) != 0,
            active = ((packedState ushr 6) and 1) != 0,
            drifting = ((packedState ushr 7) and 1) != 0,
            attackSide = decodeSigned2(packedSideHit),
            hitDir = decodeSigned2(packedSideHit ushr 2),
            lap = ((packedSideHit ushr 4) and 0x03).coerceIn(1, 3),
            flowTier = (packedSideHit ushr 6) and 0x03,
            phase = phase,
            cooldown = cooldown,
            crash = crash,
            stun = stun,
            shield = shield,
            slide = slide,
        )
    }

    val boxes = Array(36) {
        val kind = buf.get().toInt() and 0xFF
        val wait = (buf.get().toInt() and 0xFF) / 50f
        SnapshotBox(kind, wait)
    }

    val oil = Array(8) {
        val s = buf.float
        val x = buf.short.toFloat() / 256f
        val life = (buf.short.toInt() and 0xFFFF).toFloat() / 256f
        SnapshotOil(s, x, life)
    }

    return SnapshotFrame(
        flags = flags,
        localSlot = localSlot,
        position = position,
        serverTick = serverTick,
        lastAckSeq = lastAckSeq,
        raceTime = raceTime,
        graceLeft = graceLeft,
        raceId = raceId,
        challenge = challenge,
        riders = riders,
        boxes = boxes,
        oil = oil,
    )
}

internal fun encodeSnapshotFrame(frame: SnapshotFrame): ByteArray {
    val buf = ByteBuffer.allocate(SNAPSHOT_FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    buf.put(FRAME_SNAPSHOT.toByte())
    buf.put((frame.flags and 0xFF).toByte())
    buf.put((frame.localSlot and 0xFF).toByte())
    buf.put((frame.position and 0xFF).toByte())
    buf.putInt(frame.serverTick)
    buf.putInt(frame.lastAckSeq)
    buf.putFloat(frame.raceTime)
    buf.putFloat(frame.graceLeft)
    buf.putShort((frame.raceId and 0xFFFF).toShort())
    buf.putShort(0)

    val c = frame.challenge
    buf.put((c.draft.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
    buf.put((c.driftCharge.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
    buf.put((c.flow.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
    buf.put((c.flowTier.coerceIn(0, 3)).toByte())
    buf.put(c.nemesis.coerceIn(-1, 7).toByte())
    buf.put(if (c.brakeNow) 1.toByte() else 0.toByte())
    buf.putShort((c.chain and 0xFFFF).toShort())
    buf.putShort((c.gates and 0xFFFF).toShort())
    buf.putShort((c.driftBoosts and 0xFFFF).toShort())
    buf.putShort((c.nearMisses and 0xFFFF).toShort())
    buf.putShort((c.clashes and 0xFFFF).toShort())
    buf.putShort((c.kos and 0xFFFF).toShort())
    buf.putShort((c.turnSpeed * 10f).roundToInt().coerceIn(-32768, 32767).toShort())
    buf.putShort((c.turnDistance * 10f).roundToInt().coerceIn(0, 65535).toShort())
    buf.putShort((c.draftPasses and 0xFFFF).toShort())

    for (i in 0 until 8) {
        val r = frame.riders[i]
        buf.putFloat(r.s)
        buf.putFloat(r.finish)
        buf.putInt(r.events)
        buf.putShort((r.x * 256f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((r.height * 256f).roundToInt().coerceIn(0, 65535).toShort())
        buf.putShort((r.yaw * 4096f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((r.pitch * 4096f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((r.lean * 4096f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((r.speed * 256f).roundToInt().coerceIn(0, 65535).toShort())
        buf.putShort((r.vx * 256f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((r.steer * 4096f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.put((r.slip.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
        buf.put((r.hp.coerceIn(0f, 100f) * 2.55f).roundToInt().toByte())
        buf.put((r.stamina.coerceIn(0f, 100f) * 2.55f).roundToInt().toByte())
        buf.put((r.nitro.coerceIn(0f, 100f) * 2.55f).roundToInt().toByte())
        val packedState = (r.weapon and 0x03) or
            ((r.item and 0x07) shl 2) or
            (if (r.boosting) 1 shl 5 else 0) or
            (if (r.active) 1 shl 6 else 0) or
            (if (r.drifting) 1 shl 7 else 0)
        val packedSideHit = encodeSigned2(r.attackSide) or
            (encodeSigned2(r.hitDir) shl 2) or
            ((r.lap.coerceIn(0, 3)) shl 4) or
            ((r.flowTier.coerceIn(0, 3)) shl 6)
        buf.put(packedState.toByte())
        buf.put(packedSideHit.toByte())
        buf.put((r.phase * 60f).roundToInt().coerceIn(-128, 127).toByte())
        buf.put((r.cooldown * 50f).roundToInt().coerceIn(0, 255).toByte())
        buf.put((r.crash * 50f).roundToInt().coerceIn(0, 255).toByte())
        buf.put((r.stun * 100f).roundToInt().coerceIn(0, 255).toByte())
        buf.put((r.shield * 50f).roundToInt().coerceIn(0, 255).toByte())
        buf.put((r.slide * 50f).roundToInt().coerceIn(0, 255).toByte())
    }

    for (b in 0 until 36) {
        val box = frame.boxes[b]
        buf.put((box.kind and 0xFF).toByte())
        buf.put((box.wait * 50f).roundToInt().coerceIn(0, 255).toByte())
    }

    for (i in 0 until 8) {
        val o = frame.oil[i]
        buf.putFloat(o.s)
        buf.putShort((o.x * 256f).roundToInt().coerceIn(-32768, 32767).toShort())
        buf.putShort((o.life * 256f).roundToInt().coerceIn(0, 65535).toShort())
    }

    return buf.array()
}

// --- Minimal Pure-Kotlin JSON Codec (Zero External Dependencies, JVM-testable) ---

internal object MiniJson {
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun parse(text: String): Any? = Parser(text).parseRoot()

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseRoot(): Any? {
            skipWs()
            if (pos >= s.length) return null
            val v = parseValue()
            skipWs()
            return v
        }

        private fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\n' || s[pos] == '\r')) pos++
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("Unexpected EOF")
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNumber()
            }
        }

        private fun expect(lit: String) {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Expected $lit at $pos")
            pos += lit.length
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= s.length) throw IllegalArgumentException("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= s.length) throw IllegalArgumentException("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            if (pos >= s.length || s[pos] != '"') throw IllegalArgumentException("Expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Invalid unicode escape")
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
        }
    }
}

// --- JSON Control Plane Encoding (Client -> Server) ---

private fun profileJson(p: PlayerProfile): String {
    val c = p.clamped()
    return """{"nickname":${MiniJson.escape(c.nickname)},"paint":${c.paint},"neon":${c.neon},"tune":${c.tune},"weapon":${c.weapon}}"""
}

internal fun encodeCreateRoom(profile: PlayerProfile): String =
    """{"type":"create_room","protocolVersion":$PROTOCOL_VERSION,"profile":${profileJson(profile)}}"""

internal fun encodeJoinRoom(roomKey: String, profile: PlayerProfile): String =
    """{"type":"join_room","protocolVersion":$PROTOCOL_VERSION,"roomKey":${MiniJson.escape(normalizeRoomKey(roomKey))},"profile":${profileJson(profile)}}"""

internal fun encodeReconnect(roomKey: String, sessionToken: String): String =
    """{"type":"reconnect","protocolVersion":$PROTOCOL_VERSION,"roomKey":${MiniJson.escape(normalizeRoomKey(roomKey))},"sessionToken":${MiniJson.escape(sessionToken)}}"""

internal fun encodeLeaveRoom(): String = """{"type":"leave_room"}"""

internal fun encodeUpdateProfile(profile: PlayerProfile): String =
    """{"type":"update_profile","profile":${profileJson(profile)}}"""

internal fun encodeUpdateSettings(settings: RoomSettings): String =
    """{"type":"update_settings","settings":{"track":${settings.track},"laps":${settings.laps},"combatEnabled":${settings.combatEnabled},"aiFill":${settings.aiFill},"aiLevel":${settings.aiLevel}}}"""

internal fun encodeSetReady(ready: Boolean): String =
    """{"type":"set_ready","ready":$ready}"""

internal fun encodeKickPlayer(slot: Int): String =
    """{"type":"kick_player","slot":$slot}"""

internal fun encodeStartRace(): String = """{"type":"start_race"}"""

internal fun encodeClientLoaded(raceId: Int): String =
    """{"type":"client_loaded","raceId":$raceId}"""

internal fun encodeReturnLobby(): String = """{"type":"return_lobby"}"""

internal fun encodePing(clientTimeMs: Long, rttMs: Int?): String =
    if (rttMs != null) """{"type":"ping","clientTimeMs":$clientTimeMs,"rttMs":${rttMs.coerceIn(0, 9999)}}"""
    else """{"type":"ping","clientTimeMs":$clientTimeMs}"""

// --- JSON Control Plane Decoding (Server -> Client) ---

@Suppress("UNCHECKED_CAST")
private fun Any?.asObj(): Map<String, Any?>? = this as? Map<String, Any?>
@Suppress("UNCHECKED_CAST")
private fun Any?.asList(): List<Any?>? = this as? List<Any?>
private fun Map<String, Any?>.str(k: String, def: String = ""): String = (this[k] as? String) ?: def
private fun Map<String, Any?>.strOrNull(k: String): String? = this[k] as? String
private fun Map<String, Any?>.int(k: String, def: Int = 0): Int = (this[k] as? Number)?.toInt() ?: def
private fun Map<String, Any?>.long(k: String, def: Long = 0L): Long = (this[k] as? Number)?.toLong() ?: def
private fun Map<String, Any?>.longOrNull(k: String): Long? = (this[k] as? Number)?.toLong()
private fun Map<String, Any?>.float(k: String, def: Float = 0f): Float = (this[k] as? Number)?.toFloat() ?: def
private fun Map<String, Any?>.floatOrNull(k: String): Float? = (this[k] as? Number)?.toFloat()
private fun Map<String, Any?>.bool(k: String, def: Boolean = false): Boolean = (this[k] as? Boolean) ?: def

private fun parseSlotInfo(obj: Map<String, Any?>): SlotInfo = SlotInfo(
    slot = obj.int("slot"),
    kind = SlotKind.fromWire(obj.strOrNull("kind")),
    playerId = obj.strOrNull("playerId"),
    nickname = obj.str("nickname"),
    paint = obj.int("paint").coerceIn(0, 6),
    neon = obj.int("neon").coerceIn(0, 5),
    tune = obj.int("tune").coerceIn(0, 2),
    weapon = obj.int("weapon").coerceIn(0, 3),
    ready = obj.bool("ready"),
    connected = obj.bool("connected"),
    aiControlled = obj.bool("aiControlled"),
    offline = obj.bool("offline"),
    reconnectDeadlineMs = obj.longOrNull("reconnectDeadlineMs"),
    pingMs = obj.int("pingMs"),
    isHost = obj.bool("isHost"),
)

private fun parseRoomSettings(obj: Map<String, Any?>?): RoomSettings {
    if (obj == null) return RoomSettings()
    return RoomSettings(
        track = obj.int("track", -1),
        laps = obj.int("laps", 2).coerceIn(1, 3),
        combatEnabled = obj.bool("combatEnabled", true),
        aiFill = obj.bool("aiFill", true),
        aiLevel = obj.int("aiLevel", 1).coerceIn(0, 2),
    )
}

internal fun parseHealthJson(json: String): HealthInfo? {
    val root = try { MiniJson.parse(json).asObj() } catch (_: Exception) { null } ?: return null
    return HealthInfo(
        ok = root.bool("ok"),
        protocolVersion = root.int("protocolVersion"),
        serverTimeMs = root.long("serverTimeMs"),
        activeRooms = root.int("activeRooms"),
        onlinePlayers = root.int("onlinePlayers"),
        allowSoloStart = root.bool("allowSoloStart"),
        tls = root.bool("tls"),
    )
}

internal fun parseServerMessage(json: String): ServerMsg? {
    val root = try { MiniJson.parse(json).asObj() } catch (_: Exception) { null } ?: return null
    return when (root.str("type")) {
        "welcome" -> ServerMsg.Welcome(
            protocolVersion = root.int("protocolVersion", PROTOCOL_VERSION),
            roomKey = root.str("roomKey"),
            playerId = root.str("playerId"),
            slot = root.int("slot"),
            sessionToken = root.str("sessionToken"),
            serverTimeMs = root.long("serverTimeMs"),
            reconnected = root.bool("reconnected"),
        )
        "room_state" -> ServerMsg.RoomState(
            roomKey = root.str("roomKey"),
            phase = RoomPhase.fromWire(root.strOrNull("phase")),
            hostSlot = root.int("hostSlot"),
            raceId = root.int("raceId"),
            allowSoloStart = root.bool("allowSoloStart"),
            settings = parseRoomSettings(root["settings"].asObj()),
            slots = root["slots"].asList()?.mapNotNull { it.asObj()?.let(::parseSlotInfo) } ?: emptyList(),
            humanCount = root.int("humanCount"),
            serverTimeMs = root.long("serverTimeMs"),
        )
        "host_changed" -> ServerMsg.HostChanged(
            previousHostSlot = root.int("previousHostSlot"),
            newHostSlot = root.int("newHostSlot"),
            newHostNickname = root.str("newHostNickname"),
            reason = root.str("reason"),
        )
        "race_loading" -> ServerMsg.RaceLoading(
            raceId = root.int("raceId"),
            track = root.int("track").coerceIn(0, 6),
            laps = root.int("laps", 2).coerceIn(1, 3),
            combatEnabled = root.bool("combatEnabled", true),
            aiFill = root.bool("aiFill", true),
            aiLevel = root.int("aiLevel", 1).coerceIn(0, 2),
            gridOrder = root["gridOrder"].asList()?.mapNotNull { (it as? Number)?.toInt() } ?: (0..7).toList(),
            loadDeadlineMs = root.long("loadDeadlineMs"),
            slots = root["slots"].asList()?.mapNotNull { it.asObj()?.let(::parseSlotInfo) } ?: emptyList(),
            serverTimeMs = root.long("serverTimeMs"),
        )
        "race_countdown" -> ServerMsg.RaceCountdown(
            raceId = root.int("raceId"),
            count = root.int("count"),
            goAtMs = root.long("goAtMs"),
            serverTimeMs = root.long("serverTimeMs"),
        )
        "race_started" -> ServerMsg.RaceStarted(
            raceId = root.int("raceId"),
            track = root.int("track").coerceIn(0, 6),
            laps = root.int("laps", 2).coerceIn(1, 3),
            combatEnabled = root.bool("combatEnabled", true),
            aiLevel = root.int("aiLevel", 1).coerceIn(0, 2),
            tickRate = root.int("tickRate", 120),
            snapshotRate = root.int("snapshotRate", 30),
            startedAtMs = root.long("startedAtMs"),
            serverTimeMs = root.long("serverTimeMs"),
        )
        "finish_grace" -> ServerMsg.FinishGrace(
            raceId = root.int("raceId"),
            leaderSlot = root.int("leaderSlot"),
            leaderNickname = root.str("leaderNickname"),
            leaderFinishTime = root.float("leaderFinishTime"),
            graceSeconds = root.float("graceSeconds", 15f),
            endsAtMs = root.long("endsAtMs"),
            serverTimeMs = root.long("serverTimeMs"),
        )
        "race_finished" -> {
            val standings = root["standings"].asList()?.mapNotNull { item ->
                val o = item.asObj() ?: return@mapNotNull null
                StandingEntry(
                    rank = o.int("rank"),
                    slot = o.int("slot"),
                    kind = SlotKind.fromWire(o.strOrNull("kind")),
                    nickname = o.str("nickname"),
                    paint = o.int("paint").coerceIn(0, 6),
                    neon = o.int("neon").coerceIn(0, 5),
                    offline = o.bool("offline"),
                    dnf = o.bool("dnf"),
                    finishTime = o.floatOrNull("finishTime"),
                    gapSeconds = o.floatOrNull("gapSeconds"),
                    distance = o.float("distance"),
                    bestLap = o.floatOrNull("bestLap"),
                    laps = o["laps"].asList()?.mapNotNull { (it as? Number)?.toFloat() } ?: emptyList(),
                    kos = o.int("kos"),
                    clashes = o.int("clashes"),
                    peakSpeedKmh = o.float("peakSpeedKmh"),
                    gates = o.int("gates"),
                    longestChain = o.int("longestChain"),
                    cleanTurns = o.int("cleanTurns"),
                    draftPasses = o.int("draftPasses"),
                    driftBoosts = o.int("driftBoosts"),
                    nearMisses = o.int("nearMisses"),
                )
            } ?: emptyList()
            val hlObj = root["highlights"].asObj()
            val flObj = hlObj?.get("fastestLap").asObj()
            val mkObj = hlObj?.get("mostKos").asObj()
            val highlights = RaceHighlights(
                fastestLap = flObj?.let { FastestLapHighlight(it.int("slot"), it.str("nickname"), it.float("time")) },
                mostKos = mkObj?.let { MostKosHighlight(it.int("slot"), it.str("nickname"), it.int("kos")) },
            )
            ServerMsg.RaceFinished(
                raceId = root.int("raceId"),
                track = root.int("track").coerceIn(0, 6),
                laps = root.int("laps", 2).coerceIn(1, 3),
                returnLobbyAtMs = root.long("returnLobbyAtMs"),
                serverTimeMs = root.long("serverTimeMs"),
                standings = standings,
                highlights = highlights,
            )
        }
        "error" -> ServerMsg.ServerError(root.str("code"), root.str("message"))
        "pong" -> ServerMsg.Pong(root.long("clientTimeMs"), root.long("serverTimeMs"))
        else -> null
    }
}

internal fun localizedErrorMessage(code: String, fallback: String, zh: Boolean): String = when (code) {
    "PROTOCOL_MISMATCH" -> if (zh) "客户端协议版本已更新，请升级后重试。" else "Client protocol version mismatch. Please update the app."
    "INVALID_MESSAGE" -> if (zh) "请求格式异常，请重试。" else "Invalid request format."
    "INVALID_ROOM_KEY" -> if (zh) "房间码无效，请输入 6 位字母数字。" else "Invalid Room Key. Enter a 6-character code."
    "ROOM_NOT_FOUND" -> if (zh) "房间不存在或已关闭。" else "Room does not exist or has closed."
    "ROOM_FULL" -> if (zh) "房间已满（最多 8 人）。" else "Room is full (max 8 players)."
    "RACE_IN_PROGRESS" -> if (zh) "比赛进行中，请等待本局结束返回大厅后再加入。" else "Race in progress. Wait until the race returns to lobby."
    "NOT_IN_ROOM" -> if (zh) "当前不在房间中。" else "You are not currently in a room."
    "ALREADY_IN_ROOM" -> if (zh) "你已在房间中。" else "Already in a room."
    "NOT_HOST" -> if (zh) "仅房主可执行此操作。" else "Only the host can perform this action."
    "NOT_ENOUGH_PLAYERS" -> if (zh) "至少需要 2 名真人玩家才能开赛。" else "At least 2 human players are required to start."
    "PLAYERS_NOT_READY" -> if (zh) "还有成员尚未准备。" else "All non-host players must be ready."
    "INVALID_STATE" -> if (zh) "当前房间状态不允许该操作。" else "Action is not allowed in the current room state."
    "INVALID_SETTINGS" -> if (zh) "房间配置参数无效。" else "Invalid room settings."
    "INVALID_PROFILE" -> if (zh) "昵称（1–16 字符）或车库配置无效。" else "Invalid nickname (1-16 chars) or profile."
    "INVALID_SLOT" -> if (zh) "目标席位无效。" else "Invalid target slot."
    "SESSION_EXPIRED" -> if (zh) "重连会话已过期，请重新加入房间。" else "Reconnect session expired. Please rejoin the room."
    "KICKED" -> if (zh) "你已被房主移出房间。" else "You were removed from the room by the host."
    "ROOM_CLOSED" -> if (zh) "房间因闲置或服务端关闭而解散。" else "Room closed due to inactivity or server shutdown."
    "RATE_LIMITED" -> if (zh) "操作过于频繁，请稍后再试。" else "Too many requests. Please slow down."
    "CONNECTION_FAILED" -> if (zh) "无法连接服务器，请检查局域网或改用 IP 地址（如 192.168.100.157）。" else "Cannot connect to server. Check LAN or try IP fallback (e.g. 192.168.100.157)."
    else -> fallback.ifBlank { if (zh) "联机发生未知错误（$code）。" else "Online error ($code)." }
}

package dev.wasmdemo.lab

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class MotoMultiplayerTest {

    @Test
    fun inputFrameMatchesExactWireLayout() {
        val bytes = encodeInputFrame(
            seq = 0x01020304,
            clientTick = 0x05060708,
            heldMask = 4 or 16,     // Gas | Nitro = 20
            pressedMask = 32 or 512, // StrikeLeft | Launch = 544
            steer = -0.5f,
            gas = 1.0f,
            brake = 0.25f,
        )
        assertEquals(INPUT_FRAME_BYTES, bytes.size)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x01, buf.get(0).toInt() and 0xFF)
        assertEquals(0x00, buf.get(1).toInt() and 0xFF)
        assertEquals(20, buf.getShort(2).toInt() and 0xFFFF)
        assertEquals(0x01020304, buf.getInt(4))
        assertEquals(0x05060708, buf.getInt(8))
        assertEquals(544, buf.getShort(12).toInt() and 0xFFFF)
        assertEquals(-16383, buf.getShort(14).toInt())
        assertEquals(255, buf.get(16).toInt() and 0xFF)
        assertEquals(64, buf.get(17).toInt() and 0xFF)

        val decoded = decodeInputFrame(bytes)!!
        assertEquals(0x01020304, decoded.seq)
        assertEquals(0x05060708, decoded.clientTick)
        assertEquals(20, decoded.heldMask)
        assertEquals(544, decoded.pressedMask)
        assertEquals((-16383).toShort(), decoded.steerAxis)
        assertEquals(255, decoded.gasAxis)
        assertEquals(64, decoded.brakeAxis)

        // Clamping extreme inputs & rejecting malformed frames
        val clamped = decodeInputFrame(encodeInputFrame(1, 2, 0, 0, -9f, 5f, -3f))!!
        assertEquals((-32767).toShort(), clamped.steerAxis)
        assertEquals(255, clamped.gasAxis)
        assertEquals(0, clamped.brakeAxis)
        assertNull(decodeInputFrame(ByteArray(17)))
        assertNull(decodeInputFrame(ByteArray(18).also { it[0] = 0x02 }))
    }

    @Test
    fun snapshotFrameExact504BytesRoundTripAndWireOffsets() {
        val riders = Array(8) { i ->
            SnapshotRider(
                s = 120.5f + i * 10f,
                finish = if (i == 0) 84.25f else 0f,
                events = if (i == 3) 4096 or 131072 else 0,
                x = -2.5f + i * 0.5f,
                height = if (i == 3) 1.25f else 0f,
                yaw = if (i == 3) -0.25f else 0.125f,
                pitch = 0.0625f,
                lean = -0.375f,
                speed = 62.5f,
                vx = -1.5f,
                steer = 0.5f,
                slip = 0.5f,
                hp = if (i == 3) 60f else 100f,
                stamina = 80f,
                nitro = 40f,
                weapon = i % 4,
                item = (i + 1) % 5,
                boosting = i == 3,
                active = i < 5, // slots 5,6,7 empty!
                drifting = i == 2,
                attackSide = when (i) { 1 -> 1f; 2 -> -1f; else -> 0f },
                hitDir = if (i == 3) -1f else 0f,
                lap = (i % 3) + 1,
                flowTier = i % 4,
                phase = if (i == 1) 0.5f else -0.5f,
                cooldown = 1.2f,
                crash = if (i == 4) 2.0f else 0f,
                stun = if (i == 3) 0.5f else 0f,
                shield = 1.0f,
                slide = 0.8f,
            )
        }
        val boxes = Array(36) { b -> SnapshotBox(kind = if (b == 0) 0 else (b % 4) + 1, wait = if (b == 5) 2.5f else 0f) }
        val oil = Array(8) { i -> SnapshotOil(s = if (i == 2) 340.5f else 0f, x = if (i == 2) -1.25f else 0f, life = if (i == 2) 6.5f else 0f) }
        val frame = SnapshotFrame(
            flags = 1 or 2 or 4,
            localSlot = 3,
            position = 2,
            serverTick = 1440,
            lastAckSeq = 99,
            raceTime = 12.0f,
            graceLeft = 9.5f,
            raceId = 7,
            challenge = SnapshotChallenge(
                draft = 0.6f,
                driftCharge = 0.8f,
                flow = 0.4f,
                flowTier = 2,
                nemesis = -1,
                brakeNow = true,
                chain = 4,
                gates = 11,
                driftBoosts = 3,
                nearMisses = 5,
                clashes = 2,
                kos = 1,
                turnSpeed = -125.5f,
                turnDistance = 42.3f,
                draftPasses = 6,
            ),
            riders = riders,
            boxes = boxes,
            oil = oil,
        )

        val raw = encodeSnapshotFrame(frame)
        assertEquals(SNAPSHOT_FRAME_BYTES, raw.size)

        // Spot-check raw byte offsets directly against docs/moto-multiplayer-protocol.md
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x02, bb.get(0).toInt() and 0xFF)
        assertEquals(7, bb.get(1).toInt() and 0xFF)
        assertEquals(3, bb.get(2).toInt() and 0xFF)
        assertEquals(2, bb.get(3).toInt() and 0xFF)
        assertEquals(1440, bb.getInt(4))
        assertEquals(99, bb.getInt(8))
        assertEquals(12.0f, bb.getFloat(12), 1e-5f)
        assertEquals(9.5f, bb.getFloat(16), 1e-5f)
        assertEquals(7, bb.getShort(20).toInt() and 0xFFFF)
        assertEquals(-1, bb.get(28).toInt()) // signed i8 nemesis
        assertEquals(1, bb.get(29).toInt() and 0xFF) // brakeNow
        assertEquals(-1255, bb.getShort(42).toInt()) // turnSpeed * 10
        assertEquals(423, bb.getShort(44).toInt() and 0xFFFF) // turnDistance * 10
        // Rider 3 base offset = 48 + 3 * 40 = 168
        assertEquals(150.5f, bb.getFloat(168), 1e-4f)
        assertEquals(4096 or 131072, bb.getInt(168 + 8))

        val decoded = decodeSnapshotFrame(raw)!!
        assertTrue(decoded.raceFinished)
        assertTrue(decoded.finishGraceActive)
        assertTrue(decoded.combatEnabled)
        assertEquals(3, decoded.localSlot)
        assertEquals(2, decoded.position)
        assertEquals(1440, decoded.serverTick)
        assertEquals(99, decoded.lastAckSeq)
        assertEquals(7, decoded.raceId)
        assertEquals(-1, decoded.challenge.nemesis)
        assertTrue(decoded.challenge.brakeNow)
        assertEquals(-125.5f, decoded.challenge.turnSpeed, 0.11f)
        assertEquals(42.3f, decoded.challenge.turnDistance, 0.11f)
        assertEquals(6, decoded.challenge.draftPasses)

        assertTrue(decoded.riders[3].active)
        assertTrue(decoded.riders[3].boosting)
        assertFalse(decoded.riders[5].active)
        assertEquals(1f, decoded.riders[1].attackSide, 0f)
        assertEquals(-1f, decoded.riders[2].attackSide, 0f)
        assertEquals(-1f, decoded.riders[3].hitDir, 0f)
        assertEquals(60f, decoded.riders[3].hp, 0.5f)
        assertEquals(0, decoded.boxes[0].kind)
        assertEquals(2.5f, decoded.boxes[5].wait, 0.03f)
        assertEquals(340.5f, decoded.oil[2].s, 1e-3f)
        assertEquals(-1.25f, decoded.oil[2].x, 0.01f)
        assertEquals(6.5f, decoded.oil[2].life, 0.01f)

        assertNull(decodeSnapshotFrame(ByteArray(503)))
        assertNull(decodeSnapshotFrame(ByteArray(504).also { it[0] = 0x01 }))
    }

    @Test
    fun roomKeyNormalizationValidationAndDeepLinkExtraction() {
        assertEquals("K7M2PX", normalizeRoomKey("  k7m-2px \n"))
        assertEquals("ABCDEF", normalizeRoomKey("ab cd-ef"))
        assertTrue(isValidRoomKey("K7M2PX"))
        assertTrue(isValidRoomKey("234567"))
        // Excluded ambiguous chars: 0, O, 1, I (32-char alphabet ABCDEFGHJKLMNPQRSTUVWXYZ23456789)
        assertEquals(32, ROOM_KEY_ALPHABET.length)
        assertFalse(isValidRoomKey("K7M2P0"))
        assertFalse(isValidRoomKey("K7M2PO"))
        assertFalse(isValidRoomKey("K7M2P1"))
        assertFalse(isValidRoomKey("K7M2PI"))
        assertFalse(isValidRoomKey("SHORT"))

        assertEquals("K7M2PX", extractRoomKeyFromUri("https://fedora.local:3456/moto?room=k7m-2px"))
        assertEquals("K7M2PX", extractRoomKeyFromUri("https://fedora.local/moto?foo=1&room=K7M2PX"))
        assertEquals("K7M2PX", extractRoomKeyFromUri("motorush://room/k7m2px"))
        assertNull(extractRoomKeyFromUri("https://fedora.local/moto?room=BAD01L"))
        assertNull(extractRoomKeyFromUri(null))

        assertEquals("NeonAce", sanitizeNickname("  \u0000NeonAce\u0007  "))
        assertEquals(16, sanitizeNickname("12345678901234567890").length)
        assertEquals("wss://fedora.local:3457/ws", buildWsUrl("https://fedora.local:3457/"))
        assertEquals("ws://127.0.0.1:3457/ws", buildWsUrl("http://127.0.0.1:3457"))
        assertEquals("https://fedora.local:3457/health", buildHealthUrl("wss://fedora.local:3457/ws"))
        assertEquals("https://fedora.local:3456/moto?room=K7M2PX", buildInviteUrl("https://fedora.local:3457", "k7m-2px"))
    }

    @Test
    fun jsonControlPlaneAndStateTransitions() {
        val createJson = encodeCreateRoom(PlayerProfile("Alice \"Pro\"", paint = 7, neon = 9, tune = 2, weapon = 3))
        val parsedCreate = MiniJson.parse(createJson) as Map<*, *>
        assertEquals("create_room", parsedCreate["type"])
        assertEquals(1L, parsedCreate["protocolVersion"])
        val prof = parsedCreate["profile"] as Map<*, *>
        assertEquals("Alice \"Pro\"", prof["nickname"])
        assertEquals(6L, prof["paint"]) // protocol clamps paint to 0..6
        assertEquals(5L, prof["neon"])

        val health = parseHealthJson(
            """{"ok":true,"protocolVersion":1,"serverTimeMs":1735465740000,"activeRooms":3,"onlinePlayers":9,"allowSoloStart":true,"tls":true}"""
        )!!
        assertTrue(health.ok)
        assertEquals(3, health.activeRooms)
        assertEquals(9, health.onlinePlayers)
        assertTrue(health.allowSoloStart)
        assertTrue(health.tls)

        var ui = OnlineUiState(serverUrl = DEFAULT_MOTO_SERVER_URL, nickname = "Alice", zh = true)
        val welcome = parseServerMessage(
            """{"type":"welcome","protocolVersion":1,"roomKey":"K7M2PX","playerId":"p_1","slot":2,"sessionToken":"tok_abc","serverTimeMs":10000,"reconnected":false}"""
        )!!
        ui = reduceOnlineState(ui, welcome, nowMs = 9980L)
        assertTrue(ui.inRoom)
        assertEquals("K7M2PX", ui.roomKey)
        assertEquals(2, ui.localSlot)
        assertEquals("tok_abc", ui.sessionToken)

        val lobbyJson = """
            {"type":"room_state","roomKey":"K7M2PX","phase":"lobby","hostSlot":2,"raceId":0,"allowSoloStart":false,
             "settings":{"track":3,"laps":2,"combatEnabled":true,"aiFill":true,"aiLevel":1},
             "slots":[
               {"slot":0,"kind":"human","playerId":"p_0","nickname":"Bob","paint":1,"neon":1,"tune":0,"weapon":0,"ready":true,"connected":true,"aiControlled":false,"offline":false,"reconnectDeadlineMs":null,"pingMs":24,"isHost":false},
               {"slot":1,"kind":"ai","playerId":null,"nickname":"Viper","paint":2,"neon":2,"tune":0,"weapon":0,"ready":true,"connected":false,"aiControlled":true,"offline":false,"reconnectDeadlineMs":null,"pingMs":0,"isHost":false},
               {"slot":2,"kind":"human","playerId":"p_1","nickname":"Alice","paint":0,"neon":0,"tune":1,"weapon":2,"ready":true,"connected":true,"aiControlled":false,"offline":false,"reconnectDeadlineMs":null,"pingMs":18,"isHost":true}
             ],"humanCount":2,"serverTimeMs":10100}
        """.trimIndent()
        ui = reduceOnlineState(ui, parseServerMessage(lobbyJson)!!, nowMs = 10090L)
        assertTrue(ui.isHost)
        assertTrue(ui.canStartRace)
        assertEquals(3, ui.settings.track)

        val loading = parseServerMessage(
            """{"type":"race_loading","raceId":1,"track":3,"laps":2,"combatEnabled":false,"aiFill":false,"aiLevel":1,"gridOrder":[2,0,1,3,4,5,6,7],"loadDeadlineMs":18000,"slots":[],"serverTimeMs":10200}"""
        )!!
        ui = reduceOnlineState(ui, loading, nowMs = 10190L)
        assertEquals(RoomPhase.LOADING, ui.phase)
        assertEquals(1, ui.raceId)
        assertFalse(ui.raceCombatEnabled)

        ui = reduceOnlineState(ui, parseServerMessage("""{"type":"race_countdown","raceId":1,"count":1,"goAtMs":13000,"serverTimeMs":12000}""")!!, 12000L)
        assertEquals(RoomPhase.COUNTDOWN, ui.phase)
        assertEquals(1, ui.countdownCount)

        ui = reduceOnlineState(ui, parseServerMessage("""{"type":"race_started","raceId":1,"track":3,"laps":2,"combatEnabled":false,"aiLevel":1,"tickRate":120,"snapshotRate":30,"startedAtMs":13000,"serverTimeMs":13000}""")!!, 13000L)
        assertEquals(RoomPhase.RACING, ui.phase)

        ui = reduceOnlineState(ui, parseServerMessage("""{"type":"finish_grace","raceId":1,"leaderSlot":2,"leaderNickname":"Alice","leaderFinishTime":82.5,"graceSeconds":15.0,"endsAtMs":28000,"serverTimeMs":13000}""")!!, 13000L)
        assertEquals(RoomPhase.FINISH_GRACE, ui.phase)
        assertEquals("Alice", ui.graceLeaderNickname)

        val finishedJson = """
            {"type":"race_finished","raceId":1,"track":3,"laps":2,"returnLobbyAtMs":48000,"serverTimeMs":28000,
             "standings":[{"rank":1,"slot":2,"kind":"human","nickname":"Alice","paint":0,"neon":0,"offline":false,"dnf":false,"finishTime":82.5,"gapSeconds":0.0,"distance":6900.0,"bestLap":40.9,"laps":[41.6,40.9],"kos":2,"clashes":1,"peakSpeedKmh":295.0,"gates":10,"longestChain":4,"cleanTurns":8,"draftPasses":2,"driftBoosts":3,"nearMisses":1}],
             "highlights":{"fastestLap":{"slot":2,"nickname":"Alice","time":40.9},"mostKos":{"slot":2,"nickname":"Alice","kos":2}}}
        """.trimIndent()
        ui = reduceOnlineState(ui, parseServerMessage(finishedJson)!!, 28000L)
        assertEquals(RoomPhase.RESULTS, ui.phase)
        assertEquals(1, ui.raceFinished?.standings?.size)
        assertEquals("Alice", ui.raceFinished?.highlights?.fastestLap?.nickname)

        // Pong updates smoothed ping
        ui = reduceOnlineState(ui, parseServerMessage("""{"type":"pong","clientTimeMs":28000,"serverTimeMs":28020}""")!!, 28040L)
        assertEquals(40, ui.pingMs)

        // Kicked detaches from room
        ui = reduceOnlineState(ui, parseServerMessage("""{"type":"error","code":"KICKED","message":"Kicked"}""")!!, 29000L)
        assertFalse(ui.inRoom)
        assertEquals(RoomPhase.CLOSED, ui.phase)
        assertEquals("KICKED", ui.errorCode)
    }

    @Test
    fun snapshotInterpolationAndPoseReconstruction() {
        // Straight road along -Z axis: cx=0, cy=0, cz=-s, tx=0, tz=-1, pitch=0, bank=0
        val count = 100
        val length = 1000f
        val table = FloatArray(count * 7)
        for (i in 0 until count) {
            val s = i * (length / count)
            table[i * 7 + 0] = 0f
            table[i * 7 + 1] = 0f
            table[i * 7 + 2] = -s
            table[i * 7 + 3] = 0f
            table[i * 7 + 4] = -1f
            table[i * 7 + 5] = 0f
            table[i * 7 + 6] = 0f
        }
        val road = Road(table, length, 8f)
        val sync = OnlineSyncBuffer(interpDelaySec = 0.080f)
        val state = FloatArray(8 + 8 * 32 + 36 * 4 + 8 * 3)

        fun makeSnap(tick: Int, raceTime: Float, remoteS: Float, remoteX: Float, localS: Float, events: Int, combat: Boolean): SnapshotFrame {
            val riders = Array(8) { i ->
                SnapshotRider(
                    s = if (i == 2) localS else if (i == 5) remoteS else 0f,
                    finish = 0f,
                    events = if (i == 2) events else 0,
                    x = if (i == 5) remoteX else 0f,
                    height = 0f, yaw = 0f, pitch = 0f, lean = 0f,
                    speed = 50f, vx = 0f, steer = 0f, slip = 0f,
                    hp = 100f, stamina = 100f, nitro = 50f,
                    weapon = 0, item = 0, boosting = false,
                    active = i == 2 || i == 5, // only slots 2 and 5 active
                    drifting = false, attackSide = 0f, hitDir = 0f, lap = 1, flowTier = 0,
                    phase = -1f, cooldown = 0f, crash = 0f, stun = 0f, shield = 0f, slide = 0f,
                )
            }
            val boxes = Array(36) { SnapshotBox(kind = if (combat) 1 else 0, wait = 0f) }
            val oil = Array(8) { SnapshotOil(0f, 0f, 0f) }
            return SnapshotFrame(
                flags = if (combat) 4 else 0,
                localSlot = 2,
                position = 1,
                serverTick = tick,
                lastAckSeq = tick,
                raceTime = raceTime,
                graceLeft = 0f,
                raceId = 1,
                challenge = SnapshotChallenge(0f, 0f, 0f, 0, -1, false, 0, 0, 0, 0, 0, 0, 0f, 0f, 0),
                riders = riders,
                boxes = boxes,
                oil = oil,
            )
        }

        // Push two snapshots 100ms apart (t=1.0s and t=1.1s)
        sync.push(makeSnap(120, 1.0f, remoteS = 100f, remoteX = -2f, localS = 120f, events = 4096, combat = false), recvSec = 1.0f)
        sync.push(makeSnap(132, 1.1f, remoteS = 110f, remoteX = 2f, localS = 125f, events = 16, combat = false), recvSec = 1.1f)

        // Sample at nowSec = 1.13f -> targetSec = 1.13 - 0.08 = 1.05f (exact midpoint alpha=0.5!)
        val sample = sync.sampleInto(state, road, nowSec = 1.13f, laps = 2, rttMs = 20)!!
        assertEquals(2, sample.localSlot)
        assertEquals((1 shl 2) or (1 shl 5), sample.activeMask)
        assertEquals(4096 or 16, sample.localEvents) // OR-accumulated across both snapshots

        // Remote slot 5 should be interpolated to s=105m, x=0m -> worldX=0, worldZ=-105
        val r5 = 8 + 5 * 32
        assertEquals(105f, state[r5 + 9], 0.1f)
        assertEquals(0f, state[r5 + 10], 0.05f)
        assertEquals(0f, state[r5 + 0], 0.05f)
        assertEquals(-105f, state[r5 + 2], 0.1f)
        // Identity quaternion when facing -Z (tx=0, tz=-1, yaw=0, pitch=0)
        assertTrue(abs(state[r5 + 6]) > 0.99f)

        // Disabled boxes (kind=0 in Pure Racing) are hidden via wait > 0
        assertTrue(state[8 + 8 * 32 + 3] > 1f)

        // Next sample consumes events (should be 0 now)
        val sample2 = sync.sampleInto(state, road, nowSec = 1.14f, laps = 2, rttMs = 20)!!
        assertEquals(0, sample2.localEvents)
    }

    @Test
    fun pongRefreshesReconnectWindowAndLeaveRoomDeliversFrameBeforeClose() {
        // 1. Verify Pong refreshes savedSession.savedAtMs so >30s stay in a room keeps 30s reconnect window
        var ui = OnlineUiState(serverUrl = DEFAULT_MOTO_SERVER_URL, nickname = "Alice", zh = true)
        ui = reduceOnlineState(
            ui,
            ServerMsg.Welcome(1, "K7M2PX", "p_1", 0, "tok_live", serverTimeMs = 10_000L, reconnected = false),
            nowMs = 10_000L,
        )
        assertEquals(10_000L, ui.savedSession?.savedAtMs)
        // 45 seconds later (beyond original 30s), Pong heartbeat refreshes savedAtMs
        ui = reduceOnlineState(ui, ServerMsg.Pong(clientTimeMs = 54_980L, serverTimeMs = 55_000L), nowMs = 55_000L)
        assertEquals(55_000L, ui.savedSession?.savedAtMs)
        assertTrue(ui.savedSession!!.isWithinReconnectWindow(nowMs = 70_000L))
        assertFalse(ui.savedSession!!.isWithinReconnectWindow(nowMs = 85_000L))

        // 2. Verify OnlineRoomController.leaveRoom() actually delivers {"type":"leave_room"} over WS before close
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val receivedFrames = java.util.concurrent.CopyOnWriteArrayList<String>()
        val gotLeave = java.util.concurrent.CountDownLatch(1)
        val serverThread = Thread {
            server.use { srv ->
                srv.soTimeout = 5000
                srv.accept().use { sock ->
                    sock.soTimeout = 5000
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    val reader = java.io.BufferedReader(java.io.InputStreamReader(inp, Charsets.US_ASCII))
                    var wsKey = ""
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                            wsKey = line.substringAfter(':').trim()
                        }
                    }
                    val accept = java.util.Base64.getEncoder().encodeToString(
                        java.security.MessageDigest.getInstance("SHA-1")
                            .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
                    )
                    out.write(
                        ("HTTP/1.1 101 Switching Protocols\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    )
                    out.flush()

                    // Send welcome frame (unmasked server->client text frame)
                    val welcomePayload = """{"type":"welcome","protocolVersion":1,"roomKey":"K7M2PX","playerId":"p_1","slot":0,"sessionToken":"tok_1","serverTimeMs":1000,"reconnected":false}"""
                        .toByteArray(Charsets.UTF_8)
                    val hdr = java.io.ByteArrayOutputStream()
                    hdr.write(0x81)
                    hdr.write(126)
                    hdr.write((welcomePayload.size ushr 8) and 0xFF)
                    hdr.write(welcomePayload.size and 0xFF)
                    hdr.write(welcomePayload)
                    out.write(hdr.toByteArray())
                    out.flush()

                    // Read masked client frames until leave_room or close
                    while (true) {
                        val b0 = inp.read()
                        if (b0 < 0) break
                        val b1 = inp.read()
                        if (b1 < 0) break
                        val opcode = b0 and 0x0F
                        var len = b1 and 0x7F
                        if (len == 126) len = (inp.read() shl 8) or inp.read()
                        val mask = ByteArray(4)
                        var r = 0
                        while (r < 4) r += inp.read(mask, r, 4 - r)
                        val payload = ByteArray(len)
                        var p = 0
                        while (p < len) p += inp.read(payload, p, len - p)
                        for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                        if (opcode == 0x8) break
                        if (opcode == 0x1) {
                            val text = String(payload, Charsets.UTF_8)
                            receivedFrames.add(text)
                            if (text.contains("\"leave_room\"")) {
                                gotLeave.countDown()
                                break
                            }
                        }
                    }
                }
            }
        }
        serverThread.isDaemon = true
        serverThread.start()

        val controller = OnlineRoomController()
        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            controller.createRoom(baseUrl, PlayerProfile("Alice", 0, 0, 0, 0))
            // Wait until Welcome is processed
            val deadline = System.currentTimeMillis() + 3000L
            while (!controller.state.value.inRoom && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue("Expected controller to join room via local WS", controller.state.value.inRoom)
            controller.leaveRoom()
            assertTrue("Expected server to receive leave_room before socket close; got=$receivedFrames", gotLeave.await(3, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(receivedFrames.any { it.contains("\"type\":\"leave_room\"") })
        } finally {
            controller.close()
        }
    }
}

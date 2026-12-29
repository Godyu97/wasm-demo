# MotoRush Multiplayer Wire Protocol Specification

- **Protocol Version (`PROTOCOL_VERSION`)**: `1`
- **Canonical Server Origin (LAN)**: `https://fedora.local:3457`
- **HTTP Health Endpoint**: `GET https://fedora.local:3457/health`
- **WebSocket Endpoint**: `wss://fedora.local:3457/ws` (or `ws://127.0.0.1:3457/ws` when `TLS_DISABLED=1`)
- **Simulation / Snapshot Rates**: `120 Hz` authoritative physics tick, `30 Hz` binary snapshot broadcast (every 4 ticks), `≤ 60 Hz` recommended client input send rate (`≤ 90 Hz` enforced server limit).
- **Binary Endianness**: **Little-Endian** for all multi-byte integers and IEEE-754 `f32` values.
- **Max Client WS Frame Size**: `1024` bytes (both text and binary). Frames exceeding 1024 bytes are rejected with `RATE_LIMITED` / `INVALID_MESSAGE` or connection close.

---

## 1. HTTP Health & CORS

### `GET /health` (and `OPTIONS /health`)

Response headers:
```http
Content-Type: application/json
Access-Control-Allow-Origin: *
Access-Control-Allow-Methods: GET, OPTIONS
Access-Control-Allow-Headers: Content-Type
Cache-Control: no-store
```

Response body (`200 OK`):
```json
{
  "ok": true,
  "protocolVersion": 1,
  "serverTimeMs": 1735465740000,
  "activeRooms": 0,
  "onlinePlayers": 0,
  "allowSoloStart": false,
  "tls": true
}
```

| Field | Type | Description |
| --- | --- | --- |
| `ok` | `boolean` | Always `true` when healthy |
| `protocolVersion` | `number` | Server `PROTOCOL_VERSION` (`1`) |
| `serverTimeMs` | `number` | Current server Unix epoch timestamp in milliseconds |
| `activeRooms` | `number` | Number of active non-closed rooms in memory |
| `onlinePlayers` | `number` | Number of currently connected human players |
| `allowSoloStart` | `boolean` | Whether `ALLOW_SOLO_START=1` is active (allows starting with 1 human) |
| `tls` | `boolean` | Whether server is serving HTTPS/WSS |

---

## 2. Shared Data Types & Constraints

### Room Key
- Exact length: **6 characters**
- Alphabet (32 unambiguous characters, excludes `0/O/1/I/L`): `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`
- Normalization: Server trims whitespace, strips `-` and spaces, uppercases, then validates length `6` and membership in the alphabet.

### `PlayerProfile`
```ts
export interface PlayerProfile {
  nickname: string; // 1..=16 visible characters (trimmed, control chars stripped)
  paint: number;    // integer 0..=6
  neon: number;     // integer 0..=5
  tune: number;     // integer 0..=2 (0=Balanced, 1=Grip, 2=Sprint)
  weapon: number;   // integer 0..=3 (0=Fist, 1=Kick, 2=Chain, 3=Bat)
}
```
Server clamps/validates:
- `nickname`: strips Unicode control characters (`\u0000-\u001F`, `\u007F-\u009F`), trims whitespace, truncates/validates `1..=16` chars. Empty after sanitization returns `INVALID_PROFILE` (or falls back only if client explicitly supplied invalid? Server rejects empty nickname with `INVALID_PROFILE` on `create_room`/`join_room`/`update_profile`).
- `paint`: clamped/validated to `0..=6` (out-of-range rejected with `INVALID_PROFILE`).
- `neon`: `0..=5`.
- `tune`: `0..=2`.
- `weapon`: `0..=3`.

### `RoomSettings`
```ts
export interface RoomSettings {
  track: number;          // -1 (Random) or 0..=6
  laps: number;           // 1 | 2 | 3 (default 2)
  combatEnabled: boolean; // true = Standard Combat (default), false = Pure Racing
  aiFill: boolean;        // true = fill empty slots with AI up to 8 (default), false = humans only
  aiLevel: number;        // 0=Street, 1=Pro (default), 2=Extreme
}
```

### `RoomPhase`
```ts
export type RoomPhase =
  | "lobby"
  | "loading"
  | "countdown"
  | "racing"
  | "finish_grace"
  | "results"
  | "closed";
```

### `SlotInfo`
`room_state.slots` and `race_loading.slots` always contain **exactly 8 entries** (`slot: 0..=7`).
```ts
export interface SlotInfo {
  slot: number;                   // 0..=7
  kind: "human" | "ai" | "empty"; // slot occupancy type
  playerId: string | null;        // opaque server-assigned id for human slots, else null
  nickname: string;               // player nickname, AI name ("Viper", ...), or ""
  paint: number;                  // 0..=6
  neon: number;                   // 0..=5
  tune: number;                   // 0..=2
  weapon: number;                 // 0..=3
  ready: boolean;                 // host & AI are implicitly true; non-host humans toggle
  connected: boolean;             // true if human currently has an active WS connection
  aiControlled: boolean;          // true if AI slot OR disconnected human under AI autopilot
  offline: boolean;               // true if human exceeded 30s reconnect window mid-race
  reconnectDeadlineMs: number | null; // epoch ms until 30s reconnect expires (if disconnected), else null
  pingMs: number;                 // last measured RTT in ms (0 for AI/empty/unmeasured)
  isHost: boolean;                // true for the current hostSlot
}
```

---

## 3. JSON Control Plane (WebSocket Text Frames)

Every text frame is a JSON object with a string `"type"` discriminator.

### 3.1 Client → Server Messages

#### `create_room`
Creates a new room and joins slot `0` as host.
```json
{
  "type": "create_room",
  "protocolVersion": 1,
  "profile": {
    "nickname": "Rider-4821",
    "paint": 0,
    "neon": 0,
    "tune": 0,
    "weapon": 0
  }
}
```

#### `join_room`
Joins an existing room in `lobby` phase.
```json
{
  "type": "join_room",
  "protocolVersion": 1,
  "roomKey": "K7M2PX",
  "profile": {
    "nickname": "BlazeFan",
    "paint": 1,
    "neon": 2,
    "tune": 1,
    "weapon": 3
  }
}
```

#### `reconnect`
Reclaims an existing human slot within the 30-second disconnect grace window (works in any non-closed phase: `lobby`, `loading`, `countdown`, `racing`, `finish_grace`, `results`).
```json
{
  "type": "reconnect",
  "protocolVersion": 1,
  "roomKey": "K7M2PX",
  "sessionToken": "tok_..."
}
```

#### `leave_room`
Voluntarily leaves the current room immediately (no 30s reconnect window; triggers immediate host migration if sender was host).
```json
{ "type": "leave_room" }
```

#### `update_profile`
Updates the caller's profile in `lobby` (all fields inside `profile` are optional; omitted fields keep current values).
```json
{
  "type": "update_profile",
  "profile": {
    "nickname": "NeonAce",
    "paint": 3,
    "neon": 4,
    "tune": 2,
    "weapon": 1
  }
}
```

#### `update_settings`
Host only, `lobby` phase only. All fields inside `settings` are optional; omitted fields keep current values. Does NOT clear other players' ready states.
```json
{
  "type": "update_settings",
  "settings": {
    "track": 3,
    "laps": 2,
    "combatEnabled": true,
    "aiFill": true,
    "aiLevel": 1
  }
}
```

#### `set_ready`
Non-host humans in `lobby` phase toggle their ready flag.
```json
{ "type": "set_ready", "ready": true }
```

#### `kick_player`
Host only, `lobby` phase only. Removes the human in `slot` (cannot kick self). Server sends `error { code: "KICKED" }` to the kicked client and detaches them from the room.
```json
{ "type": "kick_player", "slot": 2 }
```

#### `start_race`
Host only, `lobby` phase only. Requires `humanCount >= 2` (or `>= 1` if `ALLOW_SOLO_START=1`) and all connected non-host humans `ready === true`.
```json
{ "type": "start_race" }
```

#### `client_loaded`
Sent by each human client after loading the resolved track assets upon receiving `race_loading`. Once all connected humans acknowledge (or 8 seconds elapse), the server starts the 3-2-1 countdown.
```json
{ "type": "client_loaded", "raceId": 1 }
```

#### `return_lobby`
Sent in `results` phase. If sent by the host, transitions the room immediately to `lobby` (clearing offline players and resetting non-host ready flags to `false`). If sent by a non-host, records their return-to-lobby vote; once all connected humans have voted (or the 20-second auto-return timer expires), the room transitions to `lobby`.
```json
{ "type": "return_lobby" }
```

#### `ping`
Sent periodically (recommended every 2s) for RTT measurement and server clock offset estimation. Also reports the client's last measured RTT optionally so the server can display it in `room_state.slots[].pingMs`.
```json
{
  "type": "ping",
  "clientTimeMs": 1735465740123,
  "rttMs": 18
}
```
(`rttMs` is optional `number | undefined`; server clamps to `0..=9999`.)

---

### 3.2 Server → Client Messages

#### `welcome`
Sent directly to the caller on successful `create_room`, `join_room`, or `reconnect`. Immediately followed by `room_state` (and, on mid-race reconnect, the active `race_loading` and `race_started` or `race_countdown` / `finish_grace` / `race_finished` state so the client restores seamlessly).
```json
{
  "type": "welcome",
  "protocolVersion": 1,
  "roomKey": "K7M2PX",
  "playerId": "p_9f8a7b6c",
  "slot": 0,
  "sessionToken": "tok_0123456789abcdef...",
  "serverTimeMs": 1735465740000,
  "reconnected": false
}
```

#### `room_state`
Broadcast to all connected members whenever room membership, ready flags, settings, profiles, host, ping, or phase changes.
```json
{
  "type": "room_state",
  "roomKey": "K7M2PX",
  "phase": "lobby",
  "hostSlot": 0,
  "raceId": 0,
  "allowSoloStart": false,
  "settings": {
    "track": -1,
    "laps": 2,
    "combatEnabled": true,
    "aiFill": true,
    "aiLevel": 1
  },
  "slots": [
    /* 8 SlotInfo objects, slots 0..=7 */
  ],
  "humanCount": 2,
  "serverTimeMs": 1735465740000
}
```

#### `host_changed`
Broadcast whenever host privileges migrate (immediate on voluntary leave, or after 10s disconnect timeout). Always accompanied by an updated `room_state`.
```json
{
  "type": "host_changed",
  "previousHostSlot": 0,
  "newHostSlot": 1,
  "newHostNickname": "BlazeFan",
  "reason": "left"
}
```
`reason`: `"left" | "disconnected"`

#### `race_loading`
Broadcast when host starts a race. Locks the resolved track (`0..=6`), laps, combat flag, AI fill/level, starting grid order, and 8-slot roster.
```json
{
  "type": "race_loading",
  "raceId": 1,
  "track": 3,
  "laps": 2,
  "combatEnabled": true,
  "aiFill": true,
  "aiLevel": 1,
  "gridOrder": [2, 0, 5, 1, 4, 3, 6, 7],
  "loadDeadlineMs": 1735465748000,
  "slots": [
    /* 8 SlotInfo objects with resolved AI bots & loadouts */
  ],
  "serverTimeMs": 1735465740000
}
```
- `gridOrder`: 8-element permutation of `0..=7`, where `gridOrder[gridPos] = slotIndex` (`gridPos = 0` is pole position).
- Clients must load the track geometry and send `client_loaded { raceId }`.

#### `race_countdown`
Broadcast once per second for `count = 3`, `2`, `1`.
```json
{
  "type": "race_countdown",
  "raceId": 1,
  "count": 3,
  "goAtMs": 1735465751000,
  "serverTimeMs": 1735465748000
}
```
During `count === 1` (the final second before `goAtMs`), clients pressing Nitro may set `Control.Launch` (`512`) in `InputFrame` so tick 1 grants the synchronized standing-start launch boost.

#### `race_started`
Broadcast at `goAtMs` when the 120Hz authoritative tick loop begins.
```json
{
  "type": "race_started",
  "raceId": 1,
  "track": 3,
  "laps": 2,
  "combatEnabled": true,
  "aiLevel": 1,
  "tickRate": 120,
  "snapshotRate": 30,
  "startedAtMs": 1735465751000,
  "serverTimeMs": 1735465751000
}
```

#### `finish_grace`
Broadcast once when the first active human crosses the finish line, starting the 15-second DNF countdown.
```json
{
  "type": "finish_grace",
  "raceId": 1,
  "leaderSlot": 0,
  "leaderNickname": "Rider-4821",
  "leaderFinishTime": 84.325,
  "graceSeconds": 15.0,
  "endsAtMs": 1735465850325,
  "serverTimeMs": 1735465835325
}
```

#### `race_finished`
Broadcast when all active humans finish, the 15s grace timer expires, or the 10-minute (600s) hard race cap is reached.
```json
{
  "type": "race_finished",
  "raceId": 1,
  "track": 3,
  "laps": 2,
  "returnLobbyAtMs": 1735465870500,
  "serverTimeMs": 1735465850500,
  "standings": [
    {
      "rank": 1,
      "slot": 0,
      "kind": "human",
      "nickname": "Rider-4821",
      "paint": 0,
      "neon": 0,
      "offline": false,
      "dnf": false,
      "finishTime": 84.325,
      "gapSeconds": 0.0,
      "distance": 5120.4,
      "bestLap": 41.812,
      "laps": [42.513, 41.812],
      "kos": 2,
      "clashes": 1,
      "peakSpeedKmh": 298.4,
      "gates": 14,
      "longestChain": 5,
      "cleanTurns": 9,
      "draftPasses": 3,
      "driftBoosts": 4,
      "nearMisses": 2
    }
  ],
  "highlights": {
    "fastestLap": { "slot": 0, "nickname": "Rider-4821", "time": 41.812 },
    "mostKos": { "slot": 0, "nickname": "Rider-4821", "kos": 2 }
  }
}
```
Notes:
- `standings` includes all non-empty slots (up to 8), sorted by `(dnf ASC, finishTime ASC, distance DESC)`.
- `finishTime`: `number | null` (`null` if `dnf === true`).
- `gapSeconds`: `number | null` (`0.0` for rank 1 finisher, `finishTime - winnerFinishTime` for other finishers, `null` if `dnf === true` or if rank 1 is DNF).
- `bestLap`: `number | null` (`null` if no lap completed).
- `highlights.fastestLap`: `{ slot, nickname, time } | null`.
- `highlights.mostKos`: `{ slot, nickname, kos } | null` (`null` if max KOs is `0`).

#### `error`
Sent directly to the offending/affected client.
```json
{
  "type": "error",
  "code": "ROOM_NOT_FOUND",
  "message": "Room does not exist or has closed."
}
```

| Error Code | Meaning |
| --- | --- |
| `PROTOCOL_MISMATCH` | Client `protocolVersion !== 1` |
| `INVALID_MESSAGE` | Malformed JSON, unknown message type, or frame > 1024 bytes |
| `INVALID_ROOM_KEY` | Room Key not 6 chars from valid alphabet |
| `ROOM_NOT_FOUND` | Room Key does not exist or room already closed |
| `ROOM_FULL` | Room already has 8 human slots |
| `RACE_IN_PROGRESS` | Cannot join a room not in `lobby` phase |
| `NOT_IN_ROOM` | Action requires active room membership |
| `ALREADY_IN_ROOM` | Connection already belongs to a room |
| `NOT_HOST` | Action requires host privileges |
| `NOT_ENOUGH_PLAYERS` | Fewer than 2 humans (when `ALLOW_SOLO_START` is false) |
| `PLAYERS_NOT_READY` | One or more connected non-host humans are not ready |
| `INVALID_STATE` | Action invalid in current `RoomPhase` |
| `INVALID_SETTINGS` | Track/laps/aiLevel out of range |
| `INVALID_PROFILE` | Empty/invalid nickname or out-of-range paint/neon/tune/weapon |
| `INVALID_SLOT` | Invalid kick target slot (empty, AI, out of range, or self) |
| `SESSION_EXPIRED` | Reconnect token invalid or 30s reconnect window expired |
| `KICKED` | Client was kicked by the room host |
| `ROOM_CLOSED` | Room closed due to idle TTL or server shutdown |
| `RATE_LIMITED` | Client exceeded room-creation, connection, or message rate limits |

#### `pong`
Direct reply to `ping`.
```json
{
  "type": "pong",
  "clientTimeMs": 1735465740123,
  "serverTimeMs": 1735465740130
}
```

---

## 4. Binary Data Plane (WebSocket Binary Frames, Little-Endian)

Byte `0` of every binary frame is the `frameType`:
- `0x01`: `InputFrame` (Client → Server, **18 bytes**)
- `0x02`: `SnapshotFrame` (Server → Client, **504 bytes**)

### 4.1 `InputFrame` (Client → Server, 18 bytes)

Sent at up to `60 Hz` (or immediately on input edge change) during `countdown` (for launch boost) and `racing` / `finish_grace`. Server rate-limits to `≤ 90 Hz` per client.

| Offset | Size | Type | Field | Description |
| --- | --- | --- | --- | --- |
| `0` | 1 | `u8` | `frameType` | Constant `0x01` |
| `1` | 1 | `u8` | `flags` | Reserved (`0`) |
| `2` | 2 | `u16` | `heldMask` | Currently held `Control` bitmask |
| `4` | 4 | `u32` | `seq` | Monotonic input sequence number (starts at `1`) |
| `8` | 4 | `u32` | `clientTick` | Client tick/frame counter |
| `12` | 2 | `u16` | `pressedMask` | Rising-edge `Control` bits since last sent frame (server OR-latches until next 120Hz tick consumes them) |
| `14` | 2 | `i16` | `steerAxis` | Analog steer: `round(clamp(steer, -1, 1) * 32767)` (`-32767..=32767`) |
| `16` | 1 | `u8` | `gasAxis` | Analog throttle: `round(clamp(gas, 0, 1) * 255)` (`0..=255`) |
| `17` | 1 | `u8` | `brakeAxis` | Analog brake: `round(clamp(brake, 0, 1) * 255)` (`0..=255`) |

**Total: 18 bytes.**

#### `Control` Bitmask (`heldMask` / `pressedMask`)
Matches `rust-engine` & `apps/web/src/game/simulation.ts`:
- `1 << 0` (`1`): `Left`
- `1 << 1` (`2`): `Right`
- `1 << 2` (`4`): `Gas`
- `1 << 3` (`8`): `Brake`
- `1 << 4` (`16`): `Nitro`
- `1 << 5` (`32`): `StrikeLeft`
- `1 << 6` (`64`): `StrikeRight`
- `1 << 7` (`128`): `Switch` (cycle weapon)
- `1 << 8` (`256`): `Use` (deploy held item)
- `1 << 9` (`512`): `Launch` (standing-start launch boost on tick 1)

**No-input safety**: If a connected human sends no `InputFrame` for `> 1.5s` while in `racing` (e.g., backgrounded tab), the server clears `heldMask` and applies gentle zero-steer coasting (`gas=0.45`, `brake=0`, `steer=0`) until fresh input arrives.

---

### 4.2 `SnapshotFrame` (Server → Client, 504 bytes)

Broadcast at `30 Hz` (every 4 simulation ticks) during `racing` and `finish_grace` (plus one final frame on `race_finished`). Personalized per recipient for `localSlot`, `position`, `lastAckSeq`, and the 24-byte Local Challenge block.

All sections are naturally 4-byte aligned.

#### Section A: Header (24 bytes, offsets `0..24`)

| Offset | Size | Type | Field | Description |
| --- | --- | --- | --- | --- |
| `0` | 1 | `u8` | `frameType` | Constant `0x02` |
| `1` | 1 | `u8` | `flags` | Bit 0 (`1`): `raceFinished`, Bit 1 (`2`): `finishGraceActive`, Bit 2 (`4`): `combatEnabled` |
| `2` | 1 | `u8` | `localSlot` | Receiver's slot index (`0..=7`) |
| `3` | 1 | `u8` | `position` | Receiver's current race rank (`1..=8`) |
| `4` | 4 | `u32` | `serverTick` | Authoritative 120Hz tick counter |
| `8` | 4 | `u32` | `lastAckSeq` | Highest `InputFrame.seq` applied for this receiver |
| `12` | 4 | `f32` | `raceTime` | Authoritative race elapsed seconds (`serverTick / 120.0`) |
| `16` | 4 | `f32` | `graceLeft` | Seconds remaining in 15s finish grace (`0.0` if inactive) |
| `20` | 2 | `u16` | `raceId` | Active race identifier (ignore frames whose `raceId` does not match current race) |
| `22` | 2 | `u16` | `reserved` | `0` |

#### Section B: Local Challenge & Telemetry Block (24 bytes, offsets `24..48`)

Personalized for `localSlot`, matching `Simulation` HUD getters:

| Offset | Size | Type | Field | Scale / Decoding |
| --- | --- | --- | --- | --- |
| `24` | 1 | `u8` | `draft` | `raw / 255.0` (`0.0..=1.0`) |
| `25` | 1 | `u8` | `driftCharge` | `raw / 255.0` (`0.0..=1.0`) |
| `26` | 1 | `u8` | `flow` | `raw / 255.0` (`0.0..=1.0`) |
| `27` | 1 | `u8` | `flowTier` | `0..=3` |
| `28` | 1 | `i8` | `nemesis` | `-1` (none) or `0..=7` (attacker slot who hit local player `>= 2` times) |
| `29` | 1 | `u8` | `brakeNow` | `0` or `1` |
| `30` | 2 | `u16` | `chain` | Current boost gate chain |
| `32` | 2 | `u16` | `gates` | Total boost gates cleared (`score`) |
| `34` | 2 | `u16` | `driftBoosts` | Total drift boosts |
| `36` | 2 | `u16` | `nearMisses` | Total near misses |
| `38` | 2 | `u16` | `clashes` | Total parry clashes |
| `40` | 2 | `u16` | `kos` | Total knockdowns scored |
| `42` | 2 | `i16` | `turnSpeed` | `raw * 0.1` km/h (signed: `+` right, `-` left, `0` none) |
| `44` | 2 | `u16` | `turnDistance` | `raw * 0.1` metres to next bend |
| `46` | 2 | `u16` | `draftPasses` | Total slipstream overtakes |

#### Section C: 8 Rider Records (320 bytes, offsets `48..368`, 40 bytes per slot `i = 0..7`)

Base offset for slot `i`: `base = 48 + i * 40`.

| Rel Offset | Size | Type | Field | Scale / Decoding |
| --- | --- | --- | --- | --- |
| `+0` | 4 | `f32` | `s` | Track longitudinal distance (m) |
| `+4` | 4 | `f32` | `finish` | Finish time in seconds (`0.0` if unfinished) |
| `+8` | 4 | `u32` | `events` | OR-accumulated `Signal` event bitmask since previous snapshot |
| `+12` | 2 | `i16` | `x` | `raw / 256.0` (lateral offset in m, ±127.99m) |
| `+14` | 2 | `u16` | `height` | `raw / 256.0` (vertical height above road in m, 0..255.99m) |
| `+16` | 2 | `i16` | `yaw` | `raw / 4096.0` (local bike yaw offset in rad) |
| `+18` | 2 | `i16` | `pitch` | `raw / 4096.0` (local bike pitch offset in rad) |
| `+20` | 2 | `i16` | `lean` | `raw / 4096.0` (roll/lean angle in rad) |
| `+22` | 2 | `u16` | `speed` | `raw / 256.0` (forward speed in m/s) |
| `+24` | 2 | `i16` | `vx` | `raw / 256.0` (lateral velocity in m/s) |
| `+26` | 2 | `i16` | `steer` | `raw / 4096.0` (steering input `-1.0..=1.0`) |
| `+28` | 1 | `u8` | `slip` | `raw / 255.0` (`0.0..=1.0`) |
| `+29` | 1 | `u8` | `hp` | `raw * (100.0 / 255.0)` (`0.0..=100.0`) |
| `+30` | 1 | `u8` | `stamina` | `raw * (100.0 / 255.0)` (`0.0..=100.0`) |
| `+31` | 1 | `u8` | `nitro` | `raw * (100.0 / 255.0)` (`0.0..=100.0`) |
| `+32` | 1 | `u8` | `packedState` | See bit layout below |
| `+33` | 1 | `u8` | `packedSideHit` | See bit layout below |
| `+34` | 1 | `i8` | `phase` | `raw / 60.0` (attack animation phase `-1.0..=2.0`) |
| `+35` | 1 | `u8` | `cooldown` | `raw / 50.0` (item cooldown seconds, `0..5.1s`) |
| `+36` | 1 | `u8` | `crash` | `raw / 50.0` (crash respawn timer seconds, `0..5.1s`) |
| `+37` | 1 | `u8` | `stun` | `raw / 100.0` (stun timer seconds, `0..2.55s`) |
| `+38` | 1 | `u8` | `shield` | `raw / 50.0` (shield timer seconds, `0..5.1s`) |
| `+39` | 1 | `u8` | `slide` | `raw / 50.0` (oil/chain slide timer seconds, `0..5.1s`) |

**`packedState` (`+32`) bit layout:**
- bits `0..=1` (`& 0x03`): `weapon` (`0..=3`)
- bits `2..=4` (`(v >> 2) & 0x07`): `item` (`0..=4`)
- bit `5` (`(v >> 5) & 1`): `boosting` (`0` or `1`)
- bit `6` (`(v >> 6) & 1`): `active` (`1` = Human or AI, `0` = Empty slot; client hides inactive riders)
- bit `7` (`(v >> 7) & 1`): `drifting` (`0` or `1`)

**`packedSideHit` (`+33`) bit layout:**
- bits `0..=1` (`& 0x03`): `attackSide` (`0` → `0`, `1` → `+1` right, `2` → `-1` left)
- bits `2..=3` (`(v >> 2) & 0x03`): `hitDir` (`0` → `0`, `1` → `+1`, `2` → `-1`)
- bits `4..=5` (`(v >> 4) & 0x03`): `lap` (`1..=3`)
- bits `6..=7` (`(v >> 6) & 0x03`): `flowTier` (`0..=3`)

**World Pose Reconstruction (Client):**
Using the track `Road` table (`sample(s, axis)` where `0..2` = centerline `(cx, cy, cz)`, `3..4` = tangent `(tx, tz)`, `5` = road `pitch`):
```ts
const cx = road.sample(s, 0), cy = road.sample(s, 1), cz = road.sample(s, 2);
const tx = road.sample(s, 3), tz = road.sample(s, 4), roadPitch = road.sample(s, 5);
const worldX = cx - tz * x;
const worldY = cy + height;
const worldZ = cz + tx * x;
const hy = (Math.atan2(-tx, -tz) + yaw) * 0.5;
const hp = (roadPitch + pitch) * 0.5;
const sy = Math.sin(hy), cy_ = Math.cos(hy);
const sx = Math.sin(hp), cx_ = Math.cos(hp);
// Quaternion matching rust-engine write_state:
const qx = cy_ * sx, qy = sy * cx_, qz = -sy * sx, qw = cy_ * cx_;
```
Interpolating `(s, x, height, yaw, pitch)` in track coordinates before reconstructing `(worldX, worldY, worldZ, quat)` keeps riders smoothly glued to curved tracks.

#### Section D: 36 Pickup Boxes (72 bytes, offsets `368..440`, 2 bytes per box `b = 0..35`)

Static `(s, x)` positions match `Race::reset()` for the active `track`. Base offset for box `b`: `368 + b * 2`.

| Rel Offset | Size | Type | Field | Description |
| --- | --- | --- | --- | --- |
| `+0` | 1 | `u8` | `kind` | `0` = disabled/hidden (e.g. Pure Racing), `1`=Turbo, `2`=Oil, `3`=EMP, `4`=Repair |
| `+1` | 1 | `u8` | `wait` | `raw / 50.0` respawn timer seconds (`0.0` = active/collectible, `> 0` = respawning) |

#### Section E: 8 Oil Slicks (64 bytes, offsets `440..504`, 8 bytes per slot `i = 0..7`)

Base offset for slick `i`: `440 + i * 8`.

| Rel Offset | Size | Type | Field | Scale / Decoding |
| --- | --- | --- | --- | --- |
| `+0` | 4 | `f32` | `s` | Track longitudinal distance (m) |
| `+4` | 2 | `i16` | `x` | `raw / 256.0` lateral offset (m) |
| `+6` | 2 | `u16` | `life` | `raw / 256.0` remaining lifetime seconds (`0.0` = inactive) |

**Total `SnapshotFrame` Size**: `24 + 24 + 320 + 72 + 64` = **504 bytes** (`15.12 KB/s` at `30 Hz`).

---

## 5. TypeScript Reference Codec Snippet

```ts
export const PROTOCOL_VERSION = 1;
export const FRAME_INPUT = 0x01;
export const FRAME_SNAPSHOT = 0x02;
export const INPUT_FRAME_BYTES = 18;
export const SNAPSHOT_FRAME_BYTES = 504;

export function encodeInputFrame(
  seq: number,
  clientTick: number,
  heldMask: number,
  pressedMask: number,
  steer: number,
  gas: number,
  brake: number,
): ArrayBuffer {
  const buf = new ArrayBuffer(INPUT_FRAME_BYTES);
  const v = new DataView(buf);
  v.setUint8(0, FRAME_INPUT);
  v.setUint8(1, 0);
  v.setUint16(2, heldMask & 0xffff, true);
  v.setUint32(4, seq >>> 0, true);
  v.setUint32(8, clientTick >>> 0, true);
  v.setUint16(12, pressedMask & 0xffff, true);
  v.setInt16(14, Math.round(Math.max(-1, Math.min(1, steer)) * 32767), true);
  v.setUint8(16, Math.round(Math.max(0, Math.min(1, gas)) * 255));
  v.setUint8(17, Math.round(Math.max(0, Math.min(1, brake)) * 255));
  return buf;
}

const decodeSigned2 = (code: number) => (code === 1 ? 1 : code === 2 ? -1 : 0);
```

---

## 6. TLS & LAN Deployment (`https://fedora.local:3457`)

- **Default Bind Address**: `BIND_ADDR=[::]:3457` (dual-stack IPv6 + IPv4 when `net.ipv6.bindv6only=0`, so `fedora.local` resolves over both IPv4 mDNS and IPv6).
- **TLS Certificate Auto-Detection**:
  1. If `TLS_DISABLED=1`: serves plain HTTP/WS (for automated CI / local unit tests).
  2. Otherwise uses `TLS_CERT_PATH` and `TLS_KEY_PATH` if both are set.
  3. Otherwise auto-detects `/home/lihongyu/certs/fedora/fedora.local.crt` and `/home/lihongyu/certs/fedora/fedora.local.key` if present.
  4. Otherwise checks `crates/server/certs/fedora.local.crt` and `crates/server/certs/fedora.local.key` (generated via `scripts/gen-moto-tls.sh`).
- **Trusting the Certificate on LAN Devices**:
  - Host Chrome already trusts `/home/lihongyu/certs/fedora/ca.crt`.
  - Other LAN devices (phones/tablets/laptops): install the CA cert (`ca.crt`) as a trusted root, OR visit `https://fedora.local:3457/health` once in the browser and accept the certificate prompt before opening `/moto`.

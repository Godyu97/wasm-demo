use rand::Rng;
use serde::{Deserialize, Serialize};
use std::time::{SystemTime, UNIX_EPOCH};

pub const PROTOCOL_VERSION: u32 = 1;
pub const MAX_SLOTS: usize = 8;
pub const PICKUP_COUNT: usize = 36;
pub const ROOM_KEY_LEN: usize = 6;
pub const ROOM_KEY_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

pub const FRAME_INPUT: u8 = 0x01;
pub const FRAME_SNAPSHOT: u8 = 0x02;
pub const INPUT_FRAME_BYTES: usize = 18;
pub const SNAPSHOT_FRAME_BYTES: usize = 504;

pub const AI_NAMES: [&str; MAX_SLOTS] = [
    "Viper", "Blaze", "Nova", "Ghost", "Havoc", "Jinx", "Rook", "Apex",
];

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ErrorCode {
    ProtocolMismatch,
    InvalidMessage,
    InvalidRoomKey,
    RoomNotFound,
    RoomFull,
    RaceInProgress,
    NotInRoom,
    AlreadyInRoom,
    NotHost,
    NotEnoughPlayers,
    PlayersNotReady,
    InvalidState,
    InvalidSettings,
    InvalidProfile,
    InvalidSlot,
    SessionExpired,
    Kicked,
    RoomClosed,
    RateLimited,
}

impl ErrorCode {
    pub fn default_message(self) -> &'static str {
        match self {
            Self::ProtocolMismatch => "Client protocol version does not match server.",
            Self::InvalidMessage => "Malformed or oversized message.",
            Self::InvalidRoomKey => "Room key must be 6 characters from A-Z (no I/L/O) and 2-9.",
            Self::RoomNotFound => "Room does not exist or has closed.",
            Self::RoomFull => "Room is full (maximum 8 players).",
            Self::RaceInProgress => "Race is already in progress. Wait for the room to return to lobby.",
            Self::NotInRoom => "You are not currently in a room.",
            Self::AlreadyInRoom => "Connection is already in a room.",
            Self::NotHost => "Only the room host can perform this action.",
            Self::NotEnoughPlayers => "At least 2 human players are required to start.",
            Self::PlayersNotReady => "All non-host players must be ready before starting.",
            Self::InvalidState => "Action is not allowed in the current room phase.",
            Self::InvalidSettings => "Invalid room settings.",
            Self::InvalidProfile => "Invalid player profile or nickname.",
            Self::InvalidSlot => "Invalid target player slot.",
            Self::SessionExpired => "Reconnect session token is invalid or expired.",
            Self::Kicked => "You were removed from the room by the host.",
            Self::RoomClosed => "Room was closed due to inactivity or server shutdown.",
            Self::RateLimited => "Too many requests. Please slow down.",
        }
    }
}

pub fn normalize_room_key(raw: &str) -> Result<String, ErrorCode> {
    let cleaned: String = raw
        .chars()
        .filter(|c| !c.is_whitespace() && *c != '-')
        .map(|c| c.to_ascii_uppercase())
        .collect();
    if cleaned.len() != ROOM_KEY_LEN {
        return Err(ErrorCode::InvalidRoomKey);
    }
    if !cleaned
        .bytes()
        .all(|b| ROOM_KEY_ALPHABET.contains(&b))
    {
        return Err(ErrorCode::InvalidRoomKey);
    }
    Ok(cleaned)
}

pub fn generate_room_key<F: Fn(&str) -> bool>(exists: F) -> String {
    let mut rng = rand::rng();
    loop {
        let mut buf = [0u8; ROOM_KEY_LEN];
        for b in &mut buf {
            let idx = rng.random_range(0..ROOM_KEY_ALPHABET.len());
            *b = ROOM_KEY_ALPHABET[idx];
        }
        let key = String::from_utf8(buf.to_vec()).expect("ASCII alphabet");
        if !exists(&key) {
            return key;
        }
    }
}

pub fn generate_token(prefix: &str) -> String {
    let mut rng = rand::rng();
    let a: u64 = rng.random();
    let b: u64 = rng.random();
    format!("{prefix}_{a:016x}{b:016x}")
}

pub fn sanitize_nickname(raw: &str) -> Result<String, ErrorCode> {
    let cleaned: String = raw.chars().filter(|c| !c.is_control()).collect();
    let trimmed = cleaned.trim();
    let len = trimmed.chars().count();
    if len == 0 || len > 16 {
        return Err(ErrorCode::InvalidProfile);
    }
    Ok(trimmed.to_string())
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerProfile {
    pub nickname: String,
    pub paint: u8,
    pub neon: u8,
    pub tune: u8,
    pub weapon: u8,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerProfileInput {
    pub nickname: String,
    #[serde(default)]
    pub paint: u8,
    #[serde(default)]
    pub neon: u8,
    #[serde(default)]
    pub tune: u8,
    #[serde(default)]
    pub weapon: u8,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerProfilePatch {
    pub nickname: Option<String>,
    pub paint: Option<u8>,
    pub neon: Option<u8>,
    pub tune: Option<u8>,
    pub weapon: Option<u8>,
}

impl PlayerProfile {
    pub fn validate_new(input: PlayerProfileInput) -> Result<Self, ErrorCode> {
        let nickname = sanitize_nickname(&input.nickname)?;
        if input.paint > 6 || input.neon > 5 || input.tune > 2 || input.weapon > 3 {
            return Err(ErrorCode::InvalidProfile);
        }
        Ok(Self {
            nickname,
            paint: input.paint,
            neon: input.neon,
            tune: input.tune,
            weapon: input.weapon,
        })
    }

    pub fn apply_patch(&mut self, patch: PlayerProfilePatch) -> Result<(), ErrorCode> {
        let next_nick = match patch.nickname {
            Some(n) => sanitize_nickname(&n)?,
            None => self.nickname.clone(),
        };
        let paint = patch.paint.unwrap_or(self.paint);
        let neon = patch.neon.unwrap_or(self.neon);
        let tune = patch.tune.unwrap_or(self.tune);
        let weapon = patch.weapon.unwrap_or(self.weapon);
        if paint > 6 || neon > 5 || tune > 2 || weapon > 3 {
            return Err(ErrorCode::InvalidProfile);
        }
        self.nickname = next_nick;
        self.paint = paint;
        self.neon = neon;
        self.tune = tune;
        self.weapon = weapon;
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RoomSettings {
    pub track: i8,
    pub laps: u8,
    pub combat_enabled: bool,
    pub ai_fill: bool,
    pub ai_level: u8,
}

impl Default for RoomSettings {
    fn default() -> Self {
        Self {
            track: 0,
            laps: 2,
            combat_enabled: true,
            ai_fill: true,
            ai_level: 1,
        }
    }
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RoomSettingsPatch {
    pub track: Option<i8>,
    pub laps: Option<u8>,
    pub combat_enabled: Option<bool>,
    pub ai_fill: Option<bool>,
    pub ai_level: Option<u8>,
}

impl RoomSettings {
    pub fn apply_patch(&mut self, patch: RoomSettingsPatch) -> Result<(), ErrorCode> {
        let track = patch.track.unwrap_or(self.track);
        let laps = patch.laps.unwrap_or(self.laps);
        let combat_enabled = patch.combat_enabled.unwrap_or(self.combat_enabled);
        let ai_fill = patch.ai_fill.unwrap_or(self.ai_fill);
        let ai_level = patch.ai_level.unwrap_or(self.ai_level);
        if !(-1..=6).contains(&track) || !(1..=3).contains(&laps) || ai_level > 2 {
            return Err(ErrorCode::InvalidSettings);
        }
        self.track = track;
        self.laps = laps;
        self.combat_enabled = combat_enabled;
        self.ai_fill = ai_fill;
        self.ai_level = ai_level;
        Ok(())
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RoomPhase {
    Lobby,
    Loading,
    Countdown,
    Racing,
    FinishGrace,
    Results,
    Closed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SlotKind {
    Human,
    Ai,
    Empty,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SlotInfo {
    pub slot: usize,
    pub kind: SlotKind,
    pub player_id: Option<String>,
    pub nickname: String,
    pub paint: u8,
    pub neon: u8,
    pub tune: u8,
    pub weapon: u8,
    pub ready: bool,
    pub connected: bool,
    pub ai_controlled: bool,
    pub offline: bool,
    pub reconnect_deadline_ms: Option<u64>,
    pub ping_ms: u16,
    pub is_host: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum HostChangeReason {
    Left,
    Disconnected,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RiderStanding {
    pub rank: u8,
    pub slot: usize,
    pub kind: SlotKind,
    pub nickname: String,
    pub paint: u8,
    pub neon: u8,
    pub offline: bool,
    pub dnf: bool,
    pub finish_time: Option<f32>,
    pub gap_seconds: Option<f32>,
    pub distance: f32,
    pub best_lap: Option<f32>,
    pub laps: Vec<f32>,
    pub kos: u32,
    pub clashes: u32,
    pub peak_speed_kmh: f32,
    pub gates: u32,
    pub longest_chain: u32,
    pub clean_turns: u32,
    pub draft_passes: u32,
    pub drift_boosts: u32,
    pub near_misses: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FastestLapHighlight {
    pub slot: usize,
    pub nickname: String,
    pub time: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MostKosHighlight {
    pub slot: usize,
    pub nickname: String,
    pub kos: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RaceHighlights {
    pub fastest_lap: Option<FastestLapHighlight>,
    pub most_kos: Option<MostKosHighlight>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HealthResponse {
    pub ok: bool,
    pub protocol_version: u32,
    pub server_time_ms: u64,
    pub active_rooms: usize,
    pub online_players: usize,
    pub allow_solo_start: bool,
    pub tls: bool,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ClientMessage {
    #[serde(rename_all = "camelCase")]
    CreateRoom {
        protocol_version: u32,
        profile: PlayerProfileInput,
    },
    #[serde(rename_all = "camelCase")]
    JoinRoom {
        protocol_version: u32,
        room_key: String,
        profile: PlayerProfileInput,
    },
    #[serde(rename_all = "camelCase")]
    Reconnect {
        protocol_version: u32,
        room_key: String,
        session_token: String,
    },
    LeaveRoom,
    #[serde(rename_all = "camelCase")]
    UpdateProfile { profile: PlayerProfilePatch },
    #[serde(rename_all = "camelCase")]
    UpdateSettings { settings: RoomSettingsPatch },
    #[serde(rename_all = "camelCase")]
    SetReady { ready: bool },
    #[serde(rename_all = "camelCase")]
    KickPlayer { slot: usize },
    StartRace,
    #[serde(rename_all = "camelCase")]
    ClientLoaded { race_id: u32 },
    ReturnLobby,
    #[serde(rename_all = "camelCase")]
    Ping {
        client_time_ms: u64,
        #[serde(default)]
        rtt_ms: Option<u16>,
    },
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ServerMessage {
    #[serde(rename_all = "camelCase")]
    Welcome {
        protocol_version: u32,
        room_key: String,
        player_id: String,
        slot: usize,
        session_token: String,
        server_time_ms: u64,
        reconnected: bool,
    },
    #[serde(rename_all = "camelCase")]
    RoomState {
        room_key: String,
        phase: RoomPhase,
        host_slot: usize,
        race_id: u32,
        allow_solo_start: bool,
        settings: RoomSettings,
        slots: Vec<SlotInfo>,
        human_count: usize,
        server_time_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    HostChanged {
        previous_host_slot: usize,
        new_host_slot: usize,
        new_host_nickname: String,
        reason: HostChangeReason,
    },
    #[serde(rename_all = "camelCase")]
    RaceLoading {
        race_id: u32,
        track: u8,
        laps: u8,
        combat_enabled: bool,
        ai_fill: bool,
        ai_level: u8,
        grid_order: [usize; MAX_SLOTS],
        load_deadline_ms: u64,
        slots: Vec<SlotInfo>,
        server_time_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    RaceCountdown {
        race_id: u32,
        count: u8,
        go_at_ms: u64,
        server_time_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    RaceStarted {
        race_id: u32,
        track: u8,
        laps: u8,
        combat_enabled: bool,
        ai_level: u8,
        tick_rate: u16,
        snapshot_rate: u16,
        started_at_ms: u64,
        server_time_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    FinishGrace {
        race_id: u32,
        leader_slot: usize,
        leader_nickname: String,
        leader_finish_time: f32,
        grace_seconds: f32,
        ends_at_ms: u64,
        server_time_ms: u64,
    },
    #[serde(rename_all = "camelCase")]
    RaceFinished {
        race_id: u32,
        track: u8,
        laps: u8,
        return_lobby_at_ms: u64,
        server_time_ms: u64,
        standings: Vec<RiderStanding>,
        highlights: RaceHighlights,
    },
    #[serde(rename_all = "camelCase")]
    Error { code: ErrorCode, message: String },
    #[serde(rename_all = "camelCase")]
    Pong {
        client_time_ms: u64,
        server_time_ms: u64,
    },
}

impl ServerMessage {
    pub fn error(code: ErrorCode) -> Self {
        Self::Error {
            code,
            message: code.default_message().to_string(),
        }
    }

    pub fn error_with_msg(code: ErrorCode, msg: impl Into<String>) -> Self {
        Self::Error {
            code,
            message: msg.into(),
        }
    }
}

// ---------- Binary Data Plane ----------

#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct InputFrame {
    pub seq: u32,
    pub client_tick: u32,
    pub held_mask: u16,
    pub pressed_mask: u16,
    pub steer: f32,
    pub gas: f32,
    pub brake: f32,
}

impl InputFrame {
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCode> {
        if bytes.len() != INPUT_FRAME_BYTES || bytes[0] != FRAME_INPUT {
            return Err(ErrorCode::InvalidMessage);
        }
        let held_mask = u16::from_le_bytes([bytes[2], bytes[3]]);
        let seq = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        let client_tick = u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]);
        let pressed_mask = u16::from_le_bytes([bytes[12], bytes[13]]);
        let steer_raw = i16::from_le_bytes([bytes[14], bytes[15]]);
        let steer = (steer_raw as f32 / 32767.0).clamp(-1.0, 1.0);
        let gas = (bytes[16] as f32 / 255.0).clamp(0.0, 1.0);
        let brake = (bytes[17] as f32 / 255.0).clamp(0.0, 1.0);
        Ok(Self {
            seq,
            client_tick,
            held_mask,
            pressed_mask,
            steer,
            gas,
            brake,
        })
    }

    pub fn encode(&self) -> [u8; INPUT_FRAME_BYTES] {
        let mut out = [0u8; INPUT_FRAME_BYTES];
        out[0] = FRAME_INPUT;
        out[1] = 0;
        out[2..4].copy_from_slice(&self.held_mask.to_le_bytes());
        out[4..8].copy_from_slice(&self.seq.to_le_bytes());
        out[8..12].copy_from_slice(&self.client_tick.to_le_bytes());
        out[12..14].copy_from_slice(&self.pressed_mask.to_le_bytes());
        let steer_i16 = (self.steer.clamp(-1.0, 1.0) * 32767.0).round() as i16;
        out[14..16].copy_from_slice(&steer_i16.to_le_bytes());
        out[16] = (self.gas.clamp(0.0, 1.0) * 255.0).round() as u8;
        out[17] = (self.brake.clamp(0.0, 1.0) * 255.0).round() as u8;
        out
    }
}

#[derive(Debug, Clone, Copy, Default)]
pub struct LocalChallengeWire {
    pub draft: f32,
    pub drift_charge: f32,
    pub flow: f32,
    pub flow_tier: u8,
    pub nemesis: i8,
    pub brake_now: bool,
    pub chain: u16,
    pub gates: u16,
    pub drift_boosts: u16,
    pub near_misses: u16,
    pub clashes: u16,
    pub kos: u16,
    pub turn_speed_kmh: f32,
    pub turn_distance_m: f32,
    pub draft_passes: u16,
}

#[derive(Debug, Clone, Copy, Default)]
pub struct RiderWire {
    pub s: f32,
    pub finish: f32,
    pub events: u32,
    pub x: f32,
    pub height: f32,
    pub yaw: f32,
    pub pitch: f32,
    pub lean: f32,
    pub speed: f32,
    pub vx: f32,
    pub steer: f32,
    pub slip: f32,
    pub hp: f32,
    pub stamina: f32,
    pub nitro: f32,
    pub weapon: u8,
    pub item: u8,
    pub boosting: bool,
    pub active: bool,
    pub drifting: bool,
    pub attack_side: f32,
    pub hit_dir: f32,
    pub lap: u8,
    pub flow_tier: u8,
    pub phase: f32,
    pub cooldown: f32,
    pub crash: f32,
    pub stun: f32,
    pub shield: f32,
    pub slide: f32,
}

#[derive(Debug, Clone, Copy, Default)]
pub struct PickupWire {
    pub kind: u8,
    pub wait: f32,
}

#[derive(Debug, Clone, Copy, Default)]
pub struct OilSlickWire {
    pub s: f32,
    pub x: f32,
    pub life: f32,
}

#[derive(Debug, Clone)]
pub struct SnapshotFrameWire {
    pub flags: u8,
    pub local_slot: u8,
    pub position: u8,
    pub server_tick: u32,
    pub last_ack_seq: u32,
    pub race_time: f32,
    pub grace_left: f32,
    pub race_id: u16,
    pub local: LocalChallengeWire,
    pub riders: [RiderWire; MAX_SLOTS],
    pub pickups: [PickupWire; PICKUP_COUNT],
    pub oil: [OilSlickWire; MAX_SLOTS],
}

pub const SNAP_FLAG_FINISHED: u8 = 1;
pub const SNAP_FLAG_FINISH_GRACE: u8 = 2;
pub const SNAP_FLAG_COMBAT_ENABLED: u8 = 4;

fn q_i16(v: f32, scale: f32) -> i16 {
    (v * scale).round().clamp(i16::MIN as f32, i16::MAX as f32) as i16
}

fn q_u16(v: f32, scale: f32) -> u16 {
    (v * scale).round().clamp(0.0, u16::MAX as f32) as u16
}

fn q_u8(v: f32, scale: f32) -> u8 {
    (v * scale).round().clamp(0.0, 255.0) as u8
}

fn q_i8(v: f32, scale: f32) -> i8 {
    (v * scale).round().clamp(-128.0, 127.0) as i8
}

fn encode_signed2(v: f32) -> u8 {
    if v > 0.25 {
        1
    } else if v < -0.25 {
        2
    } else {
        0
    }
}

fn decode_signed2(code: u8) -> f32 {
    match code & 0x03 {
        1 => 1.0,
        2 => -1.0,
        _ => 0.0,
    }
}

impl SnapshotFrameWire {
    pub fn encode(&self) -> [u8; SNAPSHOT_FRAME_BYTES] {
        let mut buf = [0u8; SNAPSHOT_FRAME_BYTES];

        // Section A: Header (0..24)
        buf[0] = FRAME_SNAPSHOT;
        buf[1] = self.flags;
        buf[2] = self.local_slot;
        buf[3] = self.position;
        buf[4..8].copy_from_slice(&self.server_tick.to_le_bytes());
        buf[8..12].copy_from_slice(&self.last_ack_seq.to_le_bytes());
        buf[12..16].copy_from_slice(&self.race_time.to_le_bytes());
        buf[16..20].copy_from_slice(&self.grace_left.to_le_bytes());
        buf[20..22].copy_from_slice(&self.race_id.to_le_bytes());
        buf[22..24].copy_from_slice(&0u16.to_le_bytes());

        // Section B: Local Challenge & Telemetry (24..48)
        buf[24] = q_u8(self.local.draft, 255.0);
        buf[25] = q_u8(self.local.drift_charge, 255.0);
        buf[26] = q_u8(self.local.flow, 255.0);
        buf[27] = self.local.flow_tier.min(3);
        buf[28] = self.local.nemesis as u8;
        buf[29] = u8::from(self.local.brake_now);
        buf[30..32].copy_from_slice(&self.local.chain.to_le_bytes());
        buf[32..34].copy_from_slice(&self.local.gates.to_le_bytes());
        buf[34..36].copy_from_slice(&self.local.drift_boosts.to_le_bytes());
        buf[36..38].copy_from_slice(&self.local.near_misses.to_le_bytes());
        buf[38..40].copy_from_slice(&self.local.clashes.to_le_bytes());
        buf[40..42].copy_from_slice(&self.local.kos.to_le_bytes());
        buf[42..44].copy_from_slice(&q_i16(self.local.turn_speed_kmh, 10.0).to_le_bytes());
        buf[44..46].copy_from_slice(&q_u16(self.local.turn_distance_m, 10.0).to_le_bytes());
        buf[46..48].copy_from_slice(&self.local.draft_passes.to_le_bytes());

        // Section C: 8 Rider Records (48..368, 40B each)
        for (i, r) in self.riders.iter().enumerate() {
            let b = 48 + i * 40;
            buf[b..b + 4].copy_from_slice(&r.s.to_le_bytes());
            buf[b + 4..b + 8].copy_from_slice(&r.finish.to_le_bytes());
            buf[b + 8..b + 12].copy_from_slice(&r.events.to_le_bytes());
            buf[b + 12..b + 14].copy_from_slice(&q_i16(r.x, 256.0).to_le_bytes());
            buf[b + 14..b + 16].copy_from_slice(&q_u16(r.height, 256.0).to_le_bytes());
            buf[b + 16..b + 18].copy_from_slice(&q_i16(r.yaw, 4096.0).to_le_bytes());
            buf[b + 18..b + 20].copy_from_slice(&q_i16(r.pitch, 4096.0).to_le_bytes());
            buf[b + 20..b + 22].copy_from_slice(&q_i16(r.lean, 4096.0).to_le_bytes());
            buf[b + 22..b + 24].copy_from_slice(&q_u16(r.speed, 256.0).to_le_bytes());
            buf[b + 24..b + 26].copy_from_slice(&q_i16(r.vx, 256.0).to_le_bytes());
            buf[b + 26..b + 28].copy_from_slice(&q_i16(r.steer, 4096.0).to_le_bytes());
            buf[b + 28] = q_u8(r.slip, 255.0);
            buf[b + 29] = q_u8(r.hp, 2.55);
            buf[b + 30] = q_u8(r.stamina, 2.55);
            buf[b + 31] = q_u8(r.nitro, 2.55);
            let packed_state = (r.weapon & 0x03)
                | ((r.item & 0x07) << 2)
                | (u8::from(r.boosting) << 5)
                | (u8::from(r.active) << 6)
                | (u8::from(r.drifting) << 7);
            buf[b + 32] = packed_state;
            let packed_side = encode_signed2(r.attack_side)
                | (encode_signed2(r.hit_dir) << 2)
                | ((r.lap & 0x03) << 4)
                | ((r.flow_tier & 0x03) << 6);
            buf[b + 33] = packed_side;
            buf[b + 34] = q_i8(r.phase, 60.0) as u8;
            buf[b + 35] = q_u8(r.cooldown, 50.0);
            buf[b + 36] = q_u8(r.crash, 50.0);
            buf[b + 37] = q_u8(r.stun, 100.0);
            buf[b + 38] = q_u8(r.shield, 50.0);
            buf[b + 39] = q_u8(r.slide, 50.0);
        }

        // Section D: 36 Pickup Boxes (368..440, 2B each)
        for (i, p) in self.pickups.iter().enumerate() {
            let b = 368 + i * 2;
            buf[b] = p.kind;
            buf[b + 1] = q_u8(p.wait, 50.0);
        }

        // Section E: 8 Oil Slicks (440..504, 8B each)
        for (i, o) in self.oil.iter().enumerate() {
            let b = 440 + i * 8;
            buf[b..b + 4].copy_from_slice(&o.s.to_le_bytes());
            buf[b + 4..b + 6].copy_from_slice(&q_i16(o.x, 256.0).to_le_bytes());
            buf[b + 6..b + 8].copy_from_slice(&q_u16(o.life, 256.0).to_le_bytes());
        }

        buf
    }

    pub fn decode(buf: &[u8]) -> Result<Self, ErrorCode> {
        if buf.len() != SNAPSHOT_FRAME_BYTES || buf[0] != FRAME_SNAPSHOT {
            return Err(ErrorCode::InvalidMessage);
        }
        let rd_u16 = |o: usize| u16::from_le_bytes([buf[o], buf[o + 1]]);
        let rd_i16 = |o: usize| i16::from_le_bytes([buf[o], buf[o + 1]]);
        let rd_u32 = |o: usize| u32::from_le_bytes([buf[o], buf[o + 1], buf[o + 2], buf[o + 3]]);
        let rd_f32 = |o: usize| f32::from_le_bytes([buf[o], buf[o + 1], buf[o + 2], buf[o + 3]]);

        let local = LocalChallengeWire {
            draft: buf[24] as f32 / 255.0,
            drift_charge: buf[25] as f32 / 255.0,
            flow: buf[26] as f32 / 255.0,
            flow_tier: buf[27],
            nemesis: buf[28] as i8,
            brake_now: buf[29] != 0,
            chain: rd_u16(30),
            gates: rd_u16(32),
            drift_boosts: rd_u16(34),
            near_misses: rd_u16(36),
            clashes: rd_u16(38),
            kos: rd_u16(40),
            turn_speed_kmh: rd_i16(42) as f32 * 0.1,
            turn_distance_m: rd_u16(44) as f32 * 0.1,
            draft_passes: rd_u16(46),
        };

        let mut riders = [RiderWire::default(); MAX_SLOTS];
        for (i, r) in riders.iter_mut().enumerate() {
            let b = 48 + i * 40;
            let ps = buf[b + 32];
            let psh = buf[b + 33];
            *r = RiderWire {
                s: rd_f32(b),
                finish: rd_f32(b + 4),
                events: rd_u32(b + 8),
                x: rd_i16(b + 12) as f32 / 256.0,
                height: rd_u16(b + 14) as f32 / 256.0,
                yaw: rd_i16(b + 16) as f32 / 4096.0,
                pitch: rd_i16(b + 18) as f32 / 4096.0,
                lean: rd_i16(b + 20) as f32 / 4096.0,
                speed: rd_u16(b + 22) as f32 / 256.0,
                vx: rd_i16(b + 24) as f32 / 256.0,
                steer: rd_i16(b + 26) as f32 / 4096.0,
                slip: buf[b + 28] as f32 / 255.0,
                hp: buf[b + 29] as f32 * (100.0 / 255.0),
                stamina: buf[b + 30] as f32 * (100.0 / 255.0),
                nitro: buf[b + 31] as f32 * (100.0 / 255.0),
                weapon: ps & 0x03,
                item: (ps >> 2) & 0x07,
                boosting: (ps >> 5) & 1 != 0,
                active: (ps >> 6) & 1 != 0,
                drifting: (ps >> 7) & 1 != 0,
                attack_side: decode_signed2(psh),
                hit_dir: decode_signed2(psh >> 2),
                lap: (psh >> 4) & 0x03,
                flow_tier: (psh >> 6) & 0x03,
                phase: (buf[b + 34] as i8) as f32 / 60.0,
                cooldown: buf[b + 35] as f32 / 50.0,
                crash: buf[b + 36] as f32 / 50.0,
                stun: buf[b + 37] as f32 / 100.0,
                shield: buf[b + 38] as f32 / 50.0,
                slide: buf[b + 39] as f32 / 50.0,
            };
        }

        let mut pickups = [PickupWire::default(); PICKUP_COUNT];
        for (i, p) in pickups.iter_mut().enumerate() {
            let b = 368 + i * 2;
            p.kind = buf[b];
            p.wait = buf[b + 1] as f32 / 50.0;
        }

        let mut oil = [OilSlickWire::default(); MAX_SLOTS];
        for (i, o) in oil.iter_mut().enumerate() {
            let b = 440 + i * 8;
            o.s = rd_f32(b);
            o.x = rd_i16(b + 4) as f32 / 256.0;
            o.life = rd_u16(b + 6) as f32 / 256.0;
        }

        Ok(Self {
            flags: buf[1],
            local_slot: buf[2],
            position: buf[3],
            server_tick: rd_u32(4),
            last_ack_seq: rd_u32(8),
            race_time: rd_f32(12),
            grace_left: rd_f32(16),
            race_id: rd_u16(20),
            local,
            riders,
            pickups,
            oil,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn room_key_normalization_and_validation() {
        assert_eq!(normalize_room_key("k7m-2px").unwrap(), "K7M2PX");
        assert_eq!(normalize_room_key("  k7m 2px ").unwrap(), "K7M2PX");
        assert_eq!(normalize_room_key("0O1IL2"), Err(ErrorCode::InvalidRoomKey));
        assert_eq!(normalize_room_key("ABCDE"), Err(ErrorCode::InvalidRoomKey));
        assert_eq!(normalize_room_key("ABCDEFG"), Err(ErrorCode::InvalidRoomKey));

        let k = generate_room_key(|_| false);
        assert_eq!(k.len(), 6);
        assert_eq!(normalize_room_key(&k).unwrap(), k);
    }

    #[test]
    fn nickname_sanitization() {
        assert_eq!(sanitize_nickname("  Rider\x00\x07-1  ").unwrap(), "Rider-1");
        assert_eq!(sanitize_nickname("极速车手01").unwrap(), "极速车手01");
        assert_eq!(sanitize_nickname("   \x1b\n  "), Err(ErrorCode::InvalidProfile));
        assert_eq!(
            sanitize_nickname("12345678901234567"),
            Err(ErrorCode::InvalidProfile)
        );
    }

    #[test]
    fn binary_input_frame_roundtrip() {
        let frame = InputFrame {
            seq: 42,
            client_tick: 1200,
            held_mask: 4 | 16,
            pressed_mask: 512,
            steer: -0.75,
            gas: 1.0,
            brake: 0.25,
        };
        let bytes = frame.encode();
        assert_eq!(bytes.len(), INPUT_FRAME_BYTES);
        assert_eq!(bytes[0], FRAME_INPUT);
        let decoded = InputFrame::decode(&bytes).unwrap();
        assert_eq!(decoded.seq, 42);
        assert_eq!(decoded.client_tick, 1200);
        assert_eq!(decoded.held_mask, 20);
        assert_eq!(decoded.pressed_mask, 512);
        assert!((decoded.steer - (-0.75)).abs() < 0.001);
        assert!((decoded.gas - 1.0).abs() < 0.005);
        assert!((decoded.brake - 0.25).abs() < 0.005);
    }

    #[test]
    fn binary_snapshot_frame_roundtrip() {
        let mut riders = [RiderWire::default(); MAX_SLOTS];
        riders[2] = RiderWire {
            s: 1234.5,
            finish: 88.25,
            events: (1 << 22) | 8,
            x: -3.25,
            height: 1.5,
            yaw: 0.125,
            pitch: -0.05,
            lean: -0.62,
            speed: 74.5,
            vx: -4.2,
            steer: 0.8,
            slip: 0.65,
            hp: 82.0,
            stamina: 60.0,
            nitro: 45.0,
            weapon: 3,
            item: 2,
            boosting: true,
            active: true,
            drifting: true,
            attack_side: -1.0,
            hit_dir: 1.0,
            lap: 2,
            flow_tier: 3,
            phase: -0.5,
            cooldown: 1.2,
            crash: 0.0,
            stun: 0.24,
            shield: 1.4,
            slide: 0.9,
        };
        let mut pickups = [PickupWire::default(); PICKUP_COUNT];
        pickups[5] = PickupWire { kind: 3, wait: 2.5 };
        let mut oil = [OilSlickWire::default(); MAX_SLOTS];
        oil[1] = OilSlickWire {
            s: 512.0,
            x: 1.75,
            life: 6.5,
        };
        let snap = SnapshotFrameWire {
            flags: SNAP_FLAG_COMBAT_ENABLED | SNAP_FLAG_FINISH_GRACE,
            local_slot: 2,
            position: 1,
            server_tick: 9876,
            last_ack_seq: 321,
            race_time: 82.3,
            grace_left: 11.4,
            race_id: 7,
            local: LocalChallengeWire {
                draft: 0.5,
                drift_charge: 0.75,
                flow: 0.96,
                flow_tier: 3,
                nemesis: 4,
                brake_now: true,
                chain: 5,
                gates: 12,
                drift_boosts: 3,
                near_misses: 4,
                clashes: 2,
                kos: 1,
                turn_speed_kmh: -145.5,
                turn_distance_m: 82.3,
                draft_passes: 2,
            },
            riders,
            pickups,
            oil,
        };
        let encoded = snap.encode();
        assert_eq!(encoded.len(), SNAPSHOT_FRAME_BYTES);
        let dec = SnapshotFrameWire::decode(&encoded).unwrap();
        assert_eq!(dec.flags, snap.flags);
        assert_eq!(dec.local_slot, 2);
        assert_eq!(dec.position, 1);
        assert_eq!(dec.server_tick, 9876);
        assert_eq!(dec.last_ack_seq, 321);
        assert_eq!(dec.race_id, 7);
        assert_eq!(dec.local.nemesis, 4);
        assert!(dec.local.brake_now);
        assert!((dec.local.turn_speed_kmh - (-145.5)).abs() < 0.2);
        assert!((dec.riders[2].s - 1234.5).abs() < 0.001);
        assert_eq!(dec.riders[2].events, (1 << 22) | 8);
        assert_eq!(dec.riders[2].weapon, 3);
        assert_eq!(dec.riders[2].item, 2);
        assert!(dec.riders[2].boosting && dec.riders[2].active && dec.riders[2].drifting);
        assert_eq!(dec.riders[2].attack_side, -1.0);
        assert_eq!(dec.riders[2].hit_dir, 1.0);
        assert_eq!(dec.riders[2].lap, 2);
        assert_eq!(dec.riders[2].flow_tier, 3);
        assert_eq!(dec.pickups[5].kind, 3);
        assert!((dec.pickups[5].wait - 2.5).abs() < 0.03);
        assert!((dec.oil[1].s - 512.0).abs() < 0.001);
        assert!((dec.oil[1].life - 6.5).abs() < 0.02);
    }
}

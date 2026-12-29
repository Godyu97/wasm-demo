use crate::{
    config::ServerConfig,
    protocol::{
        AI_NAMES, ErrorCode, FastestLapHighlight, HostChangeReason, InputFrame, LocalChallengeWire,
        MAX_SLOTS, MostKosHighlight, OilSlickWire, PICKUP_COUNT, PROTOCOL_VERSION, PickupWire,
        PlayerProfile, PlayerProfilePatch, RaceHighlights, RiderStanding, RiderWire, RoomPhase,
        RoomSettings, RoomSettingsPatch, SNAP_FLAG_COMBAT_ENABLED, SNAP_FLAG_FINISH_GRACE,
        SNAP_FLAG_FINISHED, ServerMessage, SlotInfo, SlotKind, SnapshotFrameWire, generate_token,
        now_ms,
    },
};
use rand::seq::SliceRandom;
use rust_engine::{
    MultiplayerRace, MultiplayerSnapshot, RoomRaceConfig, SlotConfig, SlotInput, SlotMode,
};
use std::{
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    },
    time::{Duration, Instant},
};
use tokio::sync::{mpsc, oneshot};
use tracing::{info, warn};

#[derive(Debug, Clone)]
pub enum Outbound {
    Text(String),
    Binary(Vec<u8>),
    Close,
}

pub type ClientTx = mpsc::Sender<Outbound>;

pub struct JoinedClient {
    pub player_id: String,
    pub slot: usize,
    pub session_token: String,
}

pub enum RoomCmd {
    Join {
        profile: PlayerProfile,
        conn_id: u64,
        tx: ClientTx,
        reply: oneshot::Sender<Result<JoinedClient, ErrorCode>>,
    },
    Reconnect {
        session_token: String,
        conn_id: u64,
        tx: ClientTx,
        reply: oneshot::Sender<Result<JoinedClient, ErrorCode>>,
    },
    Leave {
        player_id: String,
        conn_id: u64,
    },
    Disconnect {
        player_id: String,
        conn_id: u64,
    },
    UpdateProfile {
        player_id: String,
        patch: PlayerProfilePatch,
    },
    UpdateSettings {
        player_id: String,
        patch: RoomSettingsPatch,
    },
    SetReady {
        player_id: String,
        ready: bool,
    },
    KickPlayer {
        player_id: String,
        target_slot: usize,
    },
    StartRace {
        player_id: String,
    },
    ClientLoaded {
        player_id: String,
        race_id: u32,
    },
    ReturnLobby {
        player_id: String,
    },
    UpdatePing {
        player_id: String,
        rtt_ms: u16,
    },
    Input {
        player_id: String,
        frame: InputFrame,
    },
    Shutdown,
}

#[derive(Clone)]
pub struct RoomHandle {
    pub key: String,
    pub tx: mpsc::UnboundedSender<RoomCmd>,
}

struct HumanSlot {
    player_id: String,
    session_token: String,
    conn_id: u64,
    joined_order: u64,
    profile: PlayerProfile,
    ready: bool,
    ping_ms: u16,
    tx: Option<ClientTx>,
    disconnected_at: Option<Instant>,
    offline: bool,
    loaded_race_id: u32,
    return_lobby_voted: bool,
    last_input_at: Option<Instant>,
    last_ack_seq: u32,
}

struct ActiveRace {
    race_id: u32,
    track: u8,
    laps: u8,
    combat_enabled: bool,
    ai_fill: bool,
    ai_level: u8,
    grid_order: [usize; MAX_SLOTS],
    engine: MultiplayerRace,
    grace_announced: bool,
    load_deadline: Option<Instant>,
    load_deadline_ms: u64,
    countdown_left: u8,
    countdown_next_at: Option<Instant>,
    countdown_go_at_ms: u64,
    started_at: Option<Instant>,
    started_at_ms: u64,
    last_results_msg: Option<ServerMessage>,
    return_lobby_at: Option<Instant>,
    return_lobby_at_ms: u64,
    tick_counter: u32,
}

struct RoomCleanupGuard {
    key: String,
    online_counter: Arc<AtomicUsize>,
    connected_local: usize,
    on_close: Option<Box<dyn FnOnce(String) + Send>>,
}

impl Drop for RoomCleanupGuard {
    fn drop(&mut self) {
        if self.connected_local > 0 {
            self.online_counter
                .fetch_sub(self.connected_local, Ordering::Relaxed);
        }
        if let Some(cb) = self.on_close.take() {
            cb(self.key.clone());
        }
    }
}

pub fn spawn_room(
    key: String,
    host_profile: PlayerProfile,
    host_conn_id: u64,
    host_tx: ClientTx,
    config: Arc<ServerConfig>,
    online_counter: Arc<AtomicUsize>,
    on_close: impl FnOnce(String) + Send + 'static,
) -> (RoomHandle, JoinedClient) {
    let (cmd_tx, cmd_rx) = mpsc::unbounded_channel();
    let player_id = generate_token("p");
    let session_token = generate_token("tok");

    let joined = JoinedClient {
        player_id: player_id.clone(),
        slot: 0,
        session_token: session_token.clone(),
    };

    let mut slots: [Option<HumanSlot>; MAX_SLOTS] = std::array::from_fn(|_| None);
    slots[0] = Some(HumanSlot {
        player_id: player_id.clone(),
        session_token: session_token.clone(),
        conn_id: host_conn_id,
        joined_order: 1,
        profile: host_profile,
        ready: true,
        ping_ms: 0,
        tx: Some(host_tx),
        disconnected_at: None,
        offline: false,
        loaded_race_id: 0,
        return_lobby_voted: false,
        last_input_at: None,
        last_ack_seq: 0,
    });
    online_counter.fetch_add(1, Ordering::Relaxed);

    let guard = RoomCleanupGuard {
        key: key.clone(),
        online_counter: Arc::clone(&online_counter),
        connected_local: 1,
        on_close: Some(Box::new(on_close)),
    };

    let actor = RoomActor {
        key: key.clone(),
        config,
        online_counter,
        guard,
        phase: RoomPhase::Lobby,
        settings: RoomSettings::default(),
        race_id: 0,
        host_slot: 0,
        next_join_order: 2,
        slots,
        prev_finish_order: None,
        active_race: None,
        last_activity: Instant::now(),
        empty_since: None,
        closed: false,
    };

    // Send initial Welcome + RoomState to host.
    actor.send_to_slot(
        0,
        &ServerMessage::Welcome {
            protocol_version: PROTOCOL_VERSION,
            room_key: key.clone(),
            player_id,
            slot: 0,
            session_token,
            server_time_ms: now_ms(),
            reconnected: false,
        },
    );
    actor.broadcast_room_state();

    tokio::spawn(async move {
        actor.run(cmd_rx).await;
    });

    (
        RoomHandle {
            key,
            tx: cmd_tx,
        },
        joined,
    )
}

struct RoomActor {
    key: String,
    config: Arc<ServerConfig>,
    online_counter: Arc<AtomicUsize>,
    guard: RoomCleanupGuard,
    phase: RoomPhase,
    settings: RoomSettings,
    race_id: u32,
    host_slot: usize,
    next_join_order: u64,
    slots: [Option<HumanSlot>; MAX_SLOTS],
    prev_finish_order: Option<Vec<usize>>,
    active_race: Option<ActiveRace>,
    last_activity: Instant,
    empty_since: Option<Instant>,
    closed: bool,
}

impl RoomActor {
    async fn run(mut self, mut cmd_rx: mpsc::UnboundedReceiver<RoomCmd>) {
        let mut housekeeping = tokio::time::interval(Duration::from_millis(100));
        housekeeping.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

        let mut physics_tick = tokio::time::interval(self.config.timings.tick_interval);
        physics_tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

        while !self.closed {
            let racing_now = matches!(self.phase, RoomPhase::Racing | RoomPhase::FinishGrace);
            tokio::select! {
                biased;
                maybe_cmd = cmd_rx.recv() => {
                    match maybe_cmd {
                        Some(cmd) => self.handle_cmd(cmd),
                        None => break,
                    }
                }
                _ = physics_tick.tick(), if racing_now => {
                    self.step_race_tick();
                }
                _ = housekeeping.tick() => {
                    self.step_housekeeping();
                }
            }
        }
        info!(room = %self.key, "room closed");
    }

    fn inc_online(&mut self) {
        self.online_counter.fetch_add(1, Ordering::Relaxed);
        self.guard.connected_local += 1;
    }

    fn dec_online(&mut self) {
        if self.guard.connected_local > 0 {
            self.online_counter.fetch_sub(1, Ordering::Relaxed);
            self.guard.connected_local -= 1;
        }
    }

    fn touch_activity(&mut self) {
        self.last_activity = Instant::now();
    }

    fn find_slot_by_player(&self, player_id: &str) -> Option<usize> {
        self.slots
            .iter()
            .position(|s| s.as_ref().is_some_and(|h| h.player_id == player_id))
    }

    fn human_count(&self) -> usize {
        self.slots.iter().filter(|s| s.is_some()).count()
    }

    fn connected_human_count(&self) -> usize {
        self.slots
            .iter()
            .filter(|s| s.as_ref().is_some_and(|h| h.tx.is_some()))
            .count()
    }

    fn send_msg(tx: &ClientTx, msg: &ServerMessage) {
        if let Ok(text) = serde_json::to_string(msg) {
            let _ = tx.try_send(Outbound::Text(text));
        }
    }

    fn send_to_slot(&self, slot: usize, msg: &ServerMessage) {
        if let Some(h) = &self.slots[slot]
            && let Some(tx) = &h.tx {
                Self::send_msg(tx, msg);
            }
    }

    fn broadcast_msg(&self, msg: &ServerMessage) {
        let Ok(text) = serde_json::to_string(msg) else {
            return;
        };
        for h in self.slots.iter().flatten() {
            if let Some(tx) = &h.tx {
                let _ = tx.try_send(Outbound::Text(text.clone()));
            }
        }
    }

    fn build_slot_infos(&self) -> Vec<SlotInfo> {
        let now = Instant::now();
        let now_epoch = now_ms();
        let ai_fill = self
            .active_race
            .as_ref()
            .filter(|_| !matches!(self.phase, RoomPhase::Lobby))
            .map_or(self.settings.ai_fill, |r| r.ai_fill);
        let reconnect_window = self.config.timings.reconnect_window;

        (0..MAX_SLOTS)
            .map(|slot| {
                if let Some(h) = &self.slots[slot] {
                    let connected = h.tx.is_some();
                    let ai_controlled = !connected
                        && matches!(
                            self.phase,
                            RoomPhase::Loading
                                | RoomPhase::Countdown
                                | RoomPhase::Racing
                                | RoomPhase::FinishGrace
                        );
                    let reconnect_deadline_ms = if !connected && !h.offline {
                        h.disconnected_at.map(|d| {
                            let rem = reconnect_window.saturating_sub(now.saturating_duration_since(d));
                            now_epoch + rem.as_millis() as u64
                        })
                    } else {
                        None
                    };
                    SlotInfo {
                        slot,
                        kind: SlotKind::Human,
                        player_id: Some(h.player_id.clone()),
                        nickname: h.profile.nickname.clone(),
                        paint: h.profile.paint,
                        neon: h.profile.neon,
                        tune: h.profile.tune,
                        weapon: h.profile.weapon,
                        ready: slot == self.host_slot || h.ready,
                        connected,
                        ai_controlled,
                        offline: h.offline,
                        reconnect_deadline_ms,
                        ping_ms: h.ping_ms,
                        is_host: slot == self.host_slot,
                    }
                } else if ai_fill {
                    SlotInfo {
                        slot,
                        kind: SlotKind::Ai,
                        player_id: None,
                        nickname: AI_NAMES[slot % AI_NAMES.len()].to_string(),
                        paint: (slot as u8) % 7,
                        neon: (slot as u8) % 6,
                        tune: (slot as u8) % 3,
                        weapon: (slot as u8) % 4,
                        ready: true,
                        connected: false,
                        ai_controlled: true,
                        offline: false,
                        reconnect_deadline_ms: None,
                        ping_ms: 0,
                        is_host: false,
                    }
                } else {
                    SlotInfo {
                        slot,
                        kind: SlotKind::Empty,
                        player_id: None,
                        nickname: String::new(),
                        paint: 0,
                        neon: 0,
                        tune: 0,
                        weapon: 0,
                        ready: false,
                        connected: false,
                        ai_controlled: false,
                        offline: false,
                        reconnect_deadline_ms: None,
                        ping_ms: 0,
                        is_host: false,
                    }
                }
            })
            .collect()
    }

    fn broadcast_room_state(&self) {
        let msg = ServerMessage::RoomState {
            room_key: self.key.clone(),
            phase: self.phase,
            host_slot: self.host_slot,
            race_id: self.race_id,
            allow_solo_start: self.config.allow_solo_start,
            settings: self.settings.clone(),
            slots: self.build_slot_infos(),
            human_count: self.human_count(),
            server_time_ms: now_ms(),
        };
        self.broadcast_msg(&msg);
    }

    fn handle_cmd(&mut self, cmd: RoomCmd) {
        match cmd {
            RoomCmd::Join {
                profile,
                conn_id,
                tx,
                reply,
            } => {
                if self.phase != RoomPhase::Lobby {
                    let _ = reply.send(Err(ErrorCode::RaceInProgress));
                    return;
                }
                let Some(slot) = self.slots.iter().position(|s| s.is_none()) else {
                    let _ = reply.send(Err(ErrorCode::RoomFull));
                    return;
                };
                self.touch_activity();
                self.empty_since = None;

                let player_id = generate_token("p");
                let session_token = generate_token("tok");
                let order = self.next_join_order;
                self.next_join_order += 1;

                // If room was temporarily empty during grace period, new joiner becomes host.
                let was_empty = self.human_count() == 0;
                if was_empty {
                    self.host_slot = slot;
                }

                self.slots[slot] = Some(HumanSlot {
                    player_id: player_id.clone(),
                    session_token: session_token.clone(),
                    conn_id,
                    joined_order: order,
                    profile,
                    ready: slot == self.host_slot,
                    ping_ms: 0,
                    tx: Some(tx),
                    disconnected_at: None,
                    offline: false,
                    loaded_race_id: 0,
                    return_lobby_voted: false,
                    last_input_at: None,
                    last_ack_seq: 0,
                });
                self.inc_online();

                let _ = reply.send(Ok(JoinedClient {
                    player_id: player_id.clone(),
                    slot,
                    session_token: session_token.clone(),
                }));

                self.send_to_slot(
                    slot,
                    &ServerMessage::Welcome {
                        protocol_version: PROTOCOL_VERSION,
                        room_key: self.key.clone(),
                        player_id,
                        slot,
                        session_token,
                        server_time_ms: now_ms(),
                        reconnected: false,
                    },
                );
                self.broadcast_room_state();
            }

            RoomCmd::Reconnect {
                session_token,
                conn_id,
                tx,
                reply,
            } => {
                let Some(slot) = self.slots.iter().position(|s| {
                    s.as_ref()
                        .is_some_and(|h| h.session_token == session_token && !h.offline)
                }) else {
                    let _ = reply.send(Err(ErrorCode::SessionExpired));
                    return;
                };

                // Check reconnect window if currently disconnected.
                let now = Instant::now();
                if let Some(h) = &self.slots[slot]
                    && let Some(disc_at) = h.disconnected_at
                    && now.saturating_duration_since(disc_at) > self.config.timings.reconnect_window
                {
                    let _ = reply.send(Err(ErrorCode::SessionExpired));
                    return;
                }

                self.touch_activity();
                self.empty_since = None;

                let (player_id, token_clone, had_prev_tx) = {
                    let h = self.slots[slot].as_mut().unwrap();
                    let prev_tx = h.tx.replace(tx);
                    h.conn_id = conn_id;
                    let had_prev = prev_tx.is_some();
                    if let Some(old_tx) = prev_tx {
                        let _ = old_tx.try_send(Outbound::Close);
                    }
                    h.disconnected_at = None;
                    h.last_input_at = Some(now);
                    (h.player_id.clone(), h.session_token.clone(), had_prev)
                };
                if !had_prev_tx {
                    self.inc_online();
                }

                // Reclaim Human control in engine if racing/countdown/loading!
                if let Some(race) = &mut self.active_race {
                    race.engine.set_slot_mode(slot, SlotMode::Human);
                    race.engine.clear_input(slot);
                }

                let _ = reply.send(Ok(JoinedClient {
                    player_id: player_id.clone(),
                    slot,
                    session_token: token_clone.clone(),
                }));

                self.send_to_slot(
                    slot,
                    &ServerMessage::Welcome {
                        protocol_version: PROTOCOL_VERSION,
                        room_key: self.key.clone(),
                        player_id,
                        slot,
                        session_token: token_clone,
                        server_time_ms: now_ms(),
                        reconnected: true,
                    },
                );
                self.broadcast_room_state();

                // Restore active race state for the reconnecting client!
                self.send_race_catchup_to_slot(slot);
            }

            RoomCmd::Leave { player_id, conn_id } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.slots[slot]
                    .as_ref()
                    .is_some_and(|h| h.conn_id != conn_id)
                {
                    return;
                }
                self.touch_activity();
                let was_connected = self.slots[slot]
                    .as_ref()
                    .is_some_and(|h| h.tx.is_some());
                if was_connected {
                    self.dec_online();
                }

                if matches!(
                    self.phase,
                    RoomPhase::Loading
                        | RoomPhase::Countdown
                        | RoomPhase::Racing
                        | RoomPhase::FinishGrace
                ) {
                    // During an active race, convert to offline AI autopilot until lobby return.
                    if let Some(h) = &mut self.slots[slot] {
                        h.tx = None;
                        h.disconnected_at = None;
                        h.offline = true;
                    }
                    if let Some(race) = &mut self.active_race {
                        race.engine.set_slot_mode(slot, SlotMode::Ai);
                    }
                } else {
                    self.slots[slot] = None;
                }

                if slot == self.host_slot {
                    self.migrate_host(HostChangeReason::Left);
                }

                self.check_empty_room();
                self.check_loading_barrier();
                self.check_all_humans_offline_in_race();
                self.broadcast_room_state();
            }

            RoomCmd::Disconnect { player_id, conn_id } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.slots[slot]
                    .as_ref()
                    .is_some_and(|h| h.conn_id != conn_id)
                {
                    return;
                }
                let was_connected = {
                    let h = self.slots[slot].as_mut().unwrap();
                    let had = h.tx.take().is_some();
                    if had && !h.offline {
                        h.disconnected_at = Some(Instant::now());
                    }
                    had
                };
                if !was_connected {
                    return;
                }
                self.dec_online();

                // Immediate AI autopilot takeover during active race/countdown/loading!
                if let Some(race) = &mut self.active_race
                    && matches!(
                        self.phase,
                        RoomPhase::Loading
                            | RoomPhase::Countdown
                            | RoomPhase::Racing
                            | RoomPhase::FinishGrace
                    ) {
                        race.engine.set_slot_mode(slot, SlotMode::Ai);
                    }

                self.check_loading_barrier();
                self.broadcast_room_state();
            }

            RoomCmd::UpdateProfile { player_id, patch } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.phase != RoomPhase::Lobby {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                self.touch_activity();
                let res = self.slots[slot].as_mut().unwrap().profile.apply_patch(patch);
                match res {
                    Ok(()) => self.broadcast_room_state(),
                    Err(code) => self.send_to_slot(slot, &ServerMessage::error(code)),
                }
            }

            RoomCmd::UpdateSettings { player_id, patch } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if slot != self.host_slot {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::NotHost));
                    return;
                }
                if self.phase != RoomPhase::Lobby {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                self.touch_activity();
                match self.settings.apply_patch(patch) {
                    Ok(()) => self.broadcast_room_state(),
                    Err(code) => self.send_to_slot(slot, &ServerMessage::error(code)),
                }
            }

            RoomCmd::SetReady { player_id, ready } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.phase != RoomPhase::Lobby {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                self.touch_activity();
                if let Some(h) = &mut self.slots[slot] {
                    h.ready = if slot == self.host_slot { true } else { ready };
                }
                self.broadcast_room_state();
            }

            RoomCmd::KickPlayer {
                player_id,
                target_slot,
            } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if slot != self.host_slot {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::NotHost));
                    return;
                }
                if self.phase != RoomPhase::Lobby {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                if target_slot >= MAX_SLOTS || target_slot == slot || self.slots[target_slot].is_none() {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidSlot));
                    return;
                }
                self.touch_activity();
                if let Some(kicked) = self.slots[target_slot].take()
                    && let Some(tx) = kicked.tx {
                        self.dec_online();
                        Self::send_msg(&tx, &ServerMessage::error(ErrorCode::Kicked));
                        let _ = tx.try_send(Outbound::Close);
                    }
                self.broadcast_room_state();
            }

            RoomCmd::StartRace { player_id } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if slot != self.host_slot {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::NotHost));
                    return;
                }
                if self.phase != RoomPhase::Lobby {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                let min_humans = if self.config.allow_solo_start { 1 } else { 2 };
                if self.connected_human_count() < min_humans {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::NotEnoughPlayers));
                    return;
                }
                let all_ready = self.slots.iter().enumerate().all(|(i, s)| match s {
                    Some(h) if i != self.host_slot && h.tx.is_some() => h.ready,
                    _ => true,
                });
                if !all_ready {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::PlayersNotReady));
                    return;
                }
                self.touch_activity();
                self.begin_race_loading();
            }

            RoomCmd::ClientLoaded { player_id, race_id } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.phase != RoomPhase::Loading || race_id != self.race_id {
                    return;
                }
                if let Some(h) = &mut self.slots[slot] {
                    h.loaded_race_id = race_id;
                }
                self.check_loading_barrier();
            }

            RoomCmd::ReturnLobby { player_id } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                if self.phase != RoomPhase::Results {
                    self.send_to_slot(slot, &ServerMessage::error(ErrorCode::InvalidState));
                    return;
                }
                self.touch_activity();
                if slot == self.host_slot {
                    self.transition_to_lobby();
                    return;
                }
                if let Some(h) = &mut self.slots[slot] {
                    h.return_lobby_voted = true;
                }
                let all_voted = self
                    .slots
                    .iter()
                    .flatten()
                    .filter(|h| h.tx.is_some())
                    .all(|h| h.return_lobby_voted);
                if all_voted {
                    self.transition_to_lobby();
                }
            }

            RoomCmd::UpdatePing { player_id, rtt_ms } => {
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                let clamped = rtt_ms.min(9999);
                if let Some(h) = &mut self.slots[slot]
                    && h.ping_ms != clamped {
                        h.ping_ms = clamped;
                        if self.phase == RoomPhase::Lobby {
                            self.broadcast_room_state();
                        }
                    }
            }

            RoomCmd::Input { player_id, frame } => {
                if !matches!(
                    self.phase,
                    RoomPhase::Countdown | RoomPhase::Racing | RoomPhase::FinishGrace
                ) {
                    return;
                }
                let Some(slot) = self.find_slot_by_player(&player_id) else {
                    return;
                };
                let now = Instant::now();
                if let Some(h) = &mut self.slots[slot] {
                    if frame.seq > h.last_ack_seq {
                        h.last_ack_seq = frame.seq;
                    }
                    h.last_input_at = Some(now);
                }
                if let Some(race) = &mut self.active_race {
                    race.engine.set_input(
                        slot,
                        SlotInput {
                            held: frame.held_mask as u32,
                            pressed: frame.pressed_mask as u32,
                            axes: [frame.steer, frame.gas, frame.brake],
                        },
                    );
                }
            }

            RoomCmd::Shutdown => {
                self.broadcast_msg(&ServerMessage::error(ErrorCode::RoomClosed));
                self.close_all_connections();
                self.phase = RoomPhase::Closed;
                self.closed = true;
            }
        }
    }

    fn send_race_catchup_to_slot(&self, slot: usize) {
        let Some(race) = &self.active_race else {
            return;
        };
        let now_epoch = now_ms();
        match self.phase {
            RoomPhase::Loading => {
                self.send_to_slot(
                    slot,
                    &ServerMessage::RaceLoading {
                        race_id: race.race_id,
                        track: race.track,
                        laps: race.laps,
                        combat_enabled: race.combat_enabled,
                        ai_fill: race.ai_fill,
                        ai_level: race.ai_level,
                        grid_order: race.grid_order,
                        load_deadline_ms: race.load_deadline_ms,
                        slots: self.build_slot_infos(),
                        server_time_ms: now_epoch,
                    },
                );
            }
            RoomPhase::Countdown => {
                self.send_to_slot(
                    slot,
                    &ServerMessage::RaceLoading {
                        race_id: race.race_id,
                        track: race.track,
                        laps: race.laps,
                        combat_enabled: race.combat_enabled,
                        ai_fill: race.ai_fill,
                        ai_level: race.ai_level,
                        grid_order: race.grid_order,
                        load_deadline_ms: race.load_deadline_ms,
                        slots: self.build_slot_infos(),
                        server_time_ms: now_epoch,
                    },
                );
                self.send_to_slot(
                    slot,
                    &ServerMessage::RaceCountdown {
                        race_id: race.race_id,
                        count: race.countdown_left.max(1),
                        go_at_ms: race.countdown_go_at_ms,
                        server_time_ms: now_epoch,
                    },
                );
            }
            RoomPhase::Racing | RoomPhase::FinishGrace => {
                self.send_to_slot(
                    slot,
                    &ServerMessage::RaceLoading {
                        race_id: race.race_id,
                        track: race.track,
                        laps: race.laps,
                        combat_enabled: race.combat_enabled,
                        ai_fill: race.ai_fill,
                        ai_level: race.ai_level,
                        grid_order: race.grid_order,
                        load_deadline_ms: race.load_deadline_ms,
                        slots: self.build_slot_infos(),
                        server_time_ms: now_epoch,
                    },
                );
                self.send_to_slot(
                    slot,
                    &ServerMessage::RaceStarted {
                        race_id: race.race_id,
                        track: race.track,
                        laps: race.laps,
                        combat_enabled: race.combat_enabled,
                        ai_level: race.ai_level,
                        tick_rate: 120,
                        snapshot_rate: 30,
                        started_at_ms: race.started_at_ms,
                        server_time_ms: now_epoch,
                    },
                );
                if self.phase == RoomPhase::FinishGrace
                    && let (Some(rem), Some((leader_slot, leader_finish_time))) =
                        (race.engine.grace_remaining(), race.engine.grace_leader())
                    {
                        let leader_nickname = self.slots[leader_slot].as_ref().map_or_else(
                            || AI_NAMES[leader_slot % AI_NAMES.len()].to_string(),
                            |h| h.profile.nickname.clone(),
                        );
                        self.send_to_slot(
                            slot,
                            &ServerMessage::FinishGrace {
                                race_id: race.race_id,
                                leader_slot,
                                leader_nickname,
                                leader_finish_time,
                                grace_seconds: rem,
                                ends_at_ms: now_epoch + (rem.max(0.0) * 1000.0).round() as u64,
                                server_time_ms: now_epoch,
                            },
                        );
                    }
                let snap = race.engine.snapshot();
                self.send_snapshot_to_slot(slot, race.race_id, &snap);
            }
            RoomPhase::Results => {
                if let Some(msg) = &race.last_results_msg {
                    self.send_to_slot(slot, msg);
                }
            }
            RoomPhase::Lobby | RoomPhase::Closed => {}
        }
    }

    fn begin_race_loading(&mut self) {
        self.race_id = self.race_id.wrapping_add(1).max(1);
        let resolved_track: u8 = if self.settings.track < 0 {
            use rand::Rng;
            rand::rng().random_range(0..7)
        } else {
            (self.settings.track as u8).min(6)
        };

        // Determine fair 2x4 starting grid order:
        // First race: random permutation; subsequent races: reverse order of previous race.
        let mut grid_order: [usize; MAX_SLOTS] = [0, 1, 2, 3, 4, 5, 6, 7];
        if let Some(prev) = &self.prev_finish_order {
            let mut placed = [false; MAX_SLOTS];
            let mut out = Vec::with_capacity(MAX_SLOTS);
            for &slot in prev.iter().rev() {
                if slot < MAX_SLOTS && !placed[slot] {
                    placed[slot] = true;
                    out.push(slot);
                }
            }
            for (slot, &was_placed) in placed.iter().enumerate() {
                if !was_placed {
                    out.push(slot);
                }
            }
            grid_order.copy_from_slice(&out);
        } else {
            grid_order.shuffle(&mut rand::rng());
        }

        let mut engine_slots = [SlotConfig::default(); MAX_SLOTS];
        for (slot, cfg) in engine_slots.iter_mut().enumerate() {
            if let Some(h) = &mut self.slots[slot] {
                h.loaded_race_id = 0;
                h.return_lobby_voted = false;
                h.last_ack_seq = 0;
                h.last_input_at = None;
                *cfg = SlotConfig {
                    mode: if h.tx.is_some() {
                        SlotMode::Human
                    } else {
                        SlotMode::Ai
                    },
                    tune: h.profile.tune,
                    weapon: h.profile.weapon,
                };
            } else if self.settings.ai_fill {
                *cfg = SlotConfig {
                    mode: SlotMode::Ai,
                    tune: (slot as u8) % 3,
                    weapon: (slot as u8) % 4,
                };
            } else {
                *cfg = SlotConfig {
                    mode: SlotMode::Empty,
                    tune: 0,
                    weapon: 0,
                };
            }
        }

        let engine = MultiplayerRace::new(RoomRaceConfig {
            track_id: resolved_track,
            lap_count: self.settings.laps as usize,
            combat_enabled: self.settings.combat_enabled,
            ai_level: self.settings.ai_level,
            slots: engine_slots,
            grid_order,
        });

        let now = Instant::now();
        let now_epoch = now_ms();
        let load_deadline = now + self.config.timings.load_timeout;
        let load_deadline_ms = now_epoch + self.config.timings.load_timeout.as_millis() as u64;

        self.phase = RoomPhase::Loading;
        self.active_race = Some(ActiveRace {
            race_id: self.race_id,
            track: resolved_track,
            laps: self.settings.laps,
            combat_enabled: self.settings.combat_enabled,
            ai_fill: self.settings.ai_fill,
            ai_level: self.settings.ai_level,
            grid_order,
            engine,
            grace_announced: false,
            load_deadline: Some(load_deadline),
            load_deadline_ms,
            countdown_left: 3,
            countdown_next_at: None,
            countdown_go_at_ms: 0,
            started_at: None,
            started_at_ms: 0,
            last_results_msg: None,
            return_lobby_at: None,
            return_lobby_at_ms: 0,
            tick_counter: 0,
        });

        let slot_infos = self.build_slot_infos();
        self.broadcast_msg(&ServerMessage::RaceLoading {
            race_id: self.race_id,
            track: resolved_track,
            laps: self.settings.laps,
            combat_enabled: self.settings.combat_enabled,
            ai_fill: self.settings.ai_fill,
            ai_level: self.settings.ai_level,
            grid_order,
            load_deadline_ms,
            slots: slot_infos,
            server_time_ms: now_epoch,
        });
        self.broadcast_room_state();
    }

    fn check_loading_barrier(&mut self) {
        if self.phase != RoomPhase::Loading {
            return;
        }
        let race_id = self.race_id;
        let all_loaded = self
            .slots
            .iter()
            .flatten()
            .filter(|h| h.tx.is_some())
            .all(|h| h.loaded_race_id == race_id);
        if all_loaded {
            self.begin_countdown();
        }
    }

    fn begin_countdown(&mut self) {
        let Some(race) = &mut self.active_race else {
            return;
        };
        let now = Instant::now();
        let now_epoch = now_ms();
        let step = self.config.timings.countdown_step;
        let go_at_ms = now_epoch + (step.as_millis() as u64) * 3;
        race.load_deadline = None;
        race.countdown_left = 3;
        race.countdown_go_at_ms = go_at_ms;
        race.countdown_next_at = Some(now + step);
        let race_id = race.race_id;

        self.phase = RoomPhase::Countdown;
        self.broadcast_msg(&ServerMessage::RaceCountdown {
            race_id,
            count: 3,
            go_at_ms,
            server_time_ms: now_epoch,
        });
        self.broadcast_room_state();
    }

    fn begin_racing(&mut self) {
        let now = Instant::now();
        let now_epoch = now_ms();
        let (race_id, track, laps, combat_enabled, ai_level) = {
            let Some(race) = &mut self.active_race else {
                return;
            };
            race.countdown_left = 0;
            race.countdown_next_at = None;
            race.started_at = Some(now);
            race.started_at_ms = now_epoch;
            race.tick_counter = 0;
            (
                race.race_id,
                race.track,
                race.laps,
                race.combat_enabled,
                race.ai_level,
            )
        };
        for h in self.slots.iter_mut().flatten() {
            if h.tx.is_some() {
                h.last_input_at = Some(now);
            }
        }
        self.phase = RoomPhase::Racing;
        self.broadcast_msg(&ServerMessage::RaceStarted {
            race_id,
            track,
            laps,
            combat_enabled,
            ai_level,
            tick_rate: 120,
            snapshot_rate: 30,
            started_at_ms: now_epoch,
            server_time_ms: now_epoch,
        });
        self.broadcast_room_state();
    }

    fn step_race_tick(&mut self) {
        let now = Instant::now();
        let coast_timeout = self.config.timings.no_input_coast_timeout;
        let hard_cap = self.config.timings.race_hard_cap;

        let mut emit_grace: Option<(u32, usize, f32, f32)> = None;
        let mut should_broadcast_snap = false;
        let mut should_finish = false;

        if let Some(race) = &mut self.active_race {
            // Apply no-input coast safety for connected humans whose tab is backgrounded.
            for (slot, maybe_h) in self.slots.iter().enumerate() {
                if let Some(h) = maybe_h
                    && h.tx.is_some()
                        && let Some(last_in) = h.last_input_at
                            && now.saturating_duration_since(last_in) > coast_timeout {
                                race.engine.set_input(
                                    slot,
                                    SlotInput {
                                        held: 0,
                                        pressed: 0,
                                        axes: [0.0, 0.45, 0.0],
                                    },
                                );
                            }
            }

            race.engine.step_tick();
            race.tick_counter = race.tick_counter.wrapping_add(1);

            if !race.grace_announced
                && let Some(rem) = race.engine.grace_remaining() {
                    race.grace_announced = true;
                    let (leader_slot, leader_finish) = race
                        .engine
                        .grace_leader()
                        .unwrap_or((0, race.engine.race_time()));
                    emit_grace = Some((race.race_id, leader_slot, leader_finish, rem));
                }

            let cap_exceeded = race
                .started_at
                .is_some_and(|st| now.saturating_duration_since(st) >= hard_cap);
            if cap_exceeded && !race.engine.is_finished() {
                race.engine.force_finish();
            }

            if race.engine.is_finished() {
                should_broadcast_snap = true;
                should_finish = true;
            } else if race.tick_counter % 4 == 0 {
                should_broadcast_snap = true;
            }
        }

        if let Some((race_id, leader_slot, leader_finish_time, grace_seconds)) = emit_grace {
            self.phase = RoomPhase::FinishGrace;
            let leader_nickname = self.slots[leader_slot]
                .as_ref()
                .map_or_else(
                    || AI_NAMES[leader_slot % AI_NAMES.len()].to_string(),
                    |h| h.profile.nickname.clone(),
                );
            let now_epoch = now_ms();
            let ends_at_ms = now_epoch + (grace_seconds.max(0.0) * 1000.0).round() as u64;
            self.broadcast_msg(&ServerMessage::FinishGrace {
                race_id,
                leader_slot,
                leader_nickname,
                leader_finish_time,
                grace_seconds,
                ends_at_ms,
                server_time_ms: now_epoch,
            });
            self.broadcast_room_state();
        }

        if should_broadcast_snap {
            let taken = self
                .active_race
                .as_mut()
                .map(|race| (race.race_id, race.engine.take_snapshot()));
            if let Some((race_id, snap)) = taken {
                for slot in 0..MAX_SLOTS {
                    if self.slots[slot].as_ref().is_some_and(|h| h.tx.is_some()) {
                        self.send_snapshot_to_slot(slot, race_id, &snap);
                    }
                }
            }
        }

        if should_finish {
            self.finalize_race();
        }
    }

    fn send_snapshot_to_slot(&self, slot: usize, race_id: u32, snap: &MultiplayerSnapshot) {
        let Some(h) = &self.slots[slot] else {
            return;
        };
        let Some(tx) = &h.tx else {
            return;
        };

        let mut flags = 0u8;
        if snap.finished {
            flags |= SNAP_FLAG_FINISHED;
        }
        if snap.grace_remaining.is_some() {
            flags |= SNAP_FLAG_FINISH_GRACE;
        }
        if snap.combat_enabled {
            flags |= SNAP_FLAG_COMBAT_ENABLED;
        }

        let lr = &snap.riders[slot];
        let local = LocalChallengeWire {
            draft: lr.draft,
            drift_charge: lr.drift_charge,
            flow: lr.flow,
            flow_tier: lr.flow_tier,
            nemesis: lr.nemesis,
            brake_now: lr.brake_now,
            chain: lr.chain.min(u16::MAX as u32) as u16,
            gates: lr.gates.min(u16::MAX as u32) as u16,
            drift_boosts: lr.drift_boosts.min(u16::MAX as u32) as u16,
            near_misses: lr.near_misses.min(u16::MAX as u32) as u16,
            clashes: lr.clashes.min(u16::MAX as u32) as u16,
            kos: lr.kos.min(u16::MAX as u32) as u16,
            turn_speed_kmh: lr.turn_speed_kmh,
            turn_distance_m: lr.turn_distance,
            draft_passes: lr.draft_passes.min(u16::MAX as u32) as u16,
        };

        let riders: [RiderWire; MAX_SLOTS] = std::array::from_fn(|i| {
            let r = &snap.riders[i];
            RiderWire {
                s: r.s,
                finish: r.finish,
                events: r.events,
                x: r.x,
                height: r.height,
                yaw: r.yaw,
                pitch: r.pitch,
                lean: r.lean,
                speed: r.speed,
                vx: r.vx,
                steer: r.steer,
                slip: r.slip,
                hp: r.hp,
                stamina: r.stamina,
                nitro: r.nitro,
                weapon: r.weapon,
                item: r.item,
                boosting: r.boosting,
                active: r.active,
                drifting: r.drifting,
                attack_side: r.attack_side,
                hit_dir: r.hit,
                lap: r.lap,
                flow_tier: r.flow_tier,
                phase: r.attack_phase,
                cooldown: r.cooldown,
                crash: r.crash,
                stun: r.stun,
                shield: r.shield,
                slide: r.slide,
            }
        });

        let pickups: [PickupWire; PICKUP_COUNT] = std::array::from_fn(|i| PickupWire {
            kind: snap.boxes[i].kind,
            wait: snap.boxes[i].wait,
        });

        let oil: [OilSlickWire; MAX_SLOTS] = std::array::from_fn(|i| OilSlickWire {
            s: snap.oil[i].s,
            x: snap.oil[i].x,
            life: snap.oil[i].life,
        });

        let wire = SnapshotFrameWire {
            flags,
            local_slot: slot as u8,
            position: lr.rank,
            server_tick: snap.tick,
            last_ack_seq: h.last_ack_seq,
            race_time: snap.race_time,
            grace_left: snap.grace_remaining.unwrap_or(0.0),
            race_id: (race_id & 0xffff) as u16,
            local,
            riders,
            pickups,
            oil,
        };

        let _ = tx.try_send(Outbound::Binary(wire.encode().to_vec()));
    }

    fn finalize_race(&mut self) {
        let now = Instant::now();
        let now_epoch = now_ms();
        let return_delay = self.config.timings.results_auto_return;
        let return_lobby_at = now + return_delay;
        let return_lobby_at_ms = now_epoch + return_delay.as_millis() as u64;

        let Some(race) = &mut self.active_race else {
            return;
        };
        if !race.engine.is_finished() {
            race.engine.force_finish();
        }
        let results = race.engine.results();
        let race_id = race.race_id;
        let track = race.track;
        let laps = race.laps;

        let finish_order: Vec<usize> = results.standings.iter().map(|s| s.slot).collect();
        self.prev_finish_order = Some(finish_order);

        let standings: Vec<RiderStanding> = results
            .standings
            .iter()
            .map(|r| {
                let (kind, nickname, paint, neon, offline) = match &self.slots[r.slot] {
                    Some(h) => (
                        SlotKind::Human,
                        h.profile.nickname.clone(),
                        h.profile.paint,
                        h.profile.neon,
                        h.offline || h.tx.is_none(),
                    ),
                    None => (
                        SlotKind::Ai,
                        AI_NAMES[r.slot % AI_NAMES.len()].to_string(),
                        (r.slot as u8) % 7,
                        (r.slot as u8) % 6,
                        false,
                    ),
                };
                let laps_vec: Vec<f32> = r.lap_times[..r.laps_completed as usize].to_vec();
                RiderStanding {
                    rank: r.rank,
                    slot: r.slot,
                    kind,
                    nickname,
                    paint,
                    neon,
                    offline,
                    dnf: !r.finished,
                    finish_time: if r.finished { Some(r.finish_time) } else { None },
                    gap_seconds: if r.finished { Some(r.gap_to_winner) } else { None },
                    distance: r.distance,
                    best_lap: if r.best_lap > 0.0 {
                        Some(r.best_lap)
                    } else {
                        None
                    },
                    laps: laps_vec,
                    kos: r.kos,
                    clashes: r.clashes,
                    peak_speed_kmh: r.top_speed_kmh,
                    gates: r.gates,
                    longest_chain: r.longest_chain,
                    clean_turns: r.clean_turns,
                    draft_passes: r.draft_passes,
                    drift_boosts: r.drift_boosts,
                    near_misses: r.near_misses,
                }
            })
            .collect();

        let slot_nick = |s: usize| -> String {
            self.slots[s]
                .as_ref()
                .map_or_else(|| AI_NAMES[s % AI_NAMES.len()].to_string(), |h| h.profile.nickname.clone())
        };

        let highlights = RaceHighlights {
            fastest_lap: results.fastest_lap.map(|(s, t)| FastestLapHighlight {
                slot: s,
                nickname: slot_nick(s),
                time: t,
            }),
            most_kos: results.most_kos.map(|(s, kos)| MostKosHighlight {
                slot: s,
                nickname: slot_nick(s),
                kos,
            }),
        };

        let msg = ServerMessage::RaceFinished {
            race_id,
            track,
            laps,
            return_lobby_at_ms,
            server_time_ms: now_epoch,
            standings,
            highlights,
        };

        if let Some(race) = &mut self.active_race {
            race.last_results_msg = Some(msg.clone());
            race.return_lobby_at = Some(return_lobby_at);
            race.return_lobby_at_ms = return_lobby_at_ms;
        }
        self.phase = RoomPhase::Results;
        self.touch_activity();
        self.broadcast_msg(&msg);
        self.broadcast_room_state();
    }

    fn transition_to_lobby(&mut self) {
        self.phase = RoomPhase::Lobby;
        self.active_race = None;
        self.touch_activity();

        // Remove permanently offline players, reset non-host ready flags.
        for slot in &mut self.slots {
            if slot.as_ref().is_some_and(|h| h.offline) {
                *slot = None;
            }
        }
        if self.slots[self.host_slot].is_none() {
            self.migrate_host(HostChangeReason::Disconnected);
        }
        for (slot, maybe_h) in self.slots.iter_mut().enumerate() {
            if let Some(h) = maybe_h {
                h.ready = slot == self.host_slot;
                h.return_lobby_voted = false;
                h.loaded_race_id = 0;
            }
        }
        self.check_empty_room();
        self.broadcast_room_state();
    }

    fn migrate_host(&mut self, reason: HostChangeReason) {
        let prev = self.host_slot;
        // Prefer earliest-joined connected human; fallback to earliest-joined non-offline human.
        let next = self
            .slots
            .iter()
            .enumerate()
            .filter_map(|(i, s)| {
                let h = s.as_ref()?;
                if i != prev && h.tx.is_some() && !h.offline {
                    Some((i, h.joined_order, h.profile.nickname.clone()))
                } else {
                    None
                }
            })
            .min_by_key(|&(_, order, _)| order)
            .or_else(|| {
                self.slots
                    .iter()
                    .enumerate()
                    .filter_map(|(i, s)| {
                        let h = s.as_ref()?;
                        if i != prev && !h.offline {
                            Some((i, h.joined_order, h.profile.nickname.clone()))
                        } else {
                            None
                        }
                    })
                    .min_by_key(|&(_, order, _)| order)
            });

        if let Some((new_slot, _, new_nick)) = next {
            self.host_slot = new_slot;
            if let Some(h) = &mut self.slots[new_slot] {
                h.ready = true;
            }
            self.broadcast_msg(&ServerMessage::HostChanged {
                previous_host_slot: prev,
                new_host_slot: new_slot,
                new_host_nickname: new_nick,
                reason,
            });
        }
    }

    fn check_empty_room(&mut self) {
        let has_live_or_reconnecting = self
            .slots
            .iter()
            .flatten()
            .any(|h| h.tx.is_some() || (!h.offline && h.disconnected_at.is_some()));
        if !has_live_or_reconnecting {
            if self.empty_since.is_none() {
                self.empty_since = Some(Instant::now());
            }
        } else {
            self.empty_since = None;
        }
    }

    fn check_all_humans_offline_in_race(&mut self) {
        if !matches!(
            self.phase,
            RoomPhase::Loading | RoomPhase::Countdown | RoomPhase::Racing | RoomPhase::FinishGrace
        ) {
            return;
        }
        let any_active_or_reconnecting = self
            .slots
            .iter()
            .flatten()
            .any(|h| h.tx.is_some() || (!h.offline && h.disconnected_at.is_some()));
        if !any_active_or_reconnecting {
            self.finalize_race();
            self.check_empty_room();
        }
    }

    fn step_housekeeping(&mut self) {
        let now = Instant::now();
        let mut state_changed = false;

        // 1. Check host disconnect timeout (10s).
        if let Some(host) = &self.slots[self.host_slot]
            && host.tx.is_none()
                && let Some(disc_at) = host.disconnected_at
                    && now.saturating_duration_since(disc_at)
                        >= self.config.timings.host_disconnect_timeout
                    {
                        let other_connected = self
                            .slots
                            .iter()
                            .enumerate()
                            .any(|(i, s)| i != self.host_slot && s.as_ref().is_some_and(|h| h.tx.is_some()));
                        if other_connected {
                            self.migrate_host(HostChangeReason::Disconnected);
                            state_changed = true;
                        }
                    }

        // 2. Check 30s reconnect window expiry for disconnected humans.
        for slot in 0..MAX_SLOTS {
            let expired = self.slots[slot].as_ref().is_some_and(|h| {
                h.tx.is_none()
                    && !h.offline
                    && h.disconnected_at.is_some_and(|d| {
                        now.saturating_duration_since(d) >= self.config.timings.reconnect_window
                    })
            });
            if expired {
                if matches!(
                    self.phase,
                    RoomPhase::Loading
                        | RoomPhase::Countdown
                        | RoomPhase::Racing
                        | RoomPhase::FinishGrace
                ) {
                    if let Some(h) = &mut self.slots[slot] {
                        h.offline = true;
                        h.disconnected_at = None;
                    }
                } else {
                    self.slots[slot] = None;
                    if slot == self.host_slot {
                        self.migrate_host(HostChangeReason::Disconnected);
                    }
                }
                state_changed = true;
            }
        }

        if state_changed {
            self.check_empty_room();
            self.check_all_humans_offline_in_race();
            self.broadcast_room_state();
        }

        // 3. Loading deadline (8s).
        if self.phase == RoomPhase::Loading {
            let timed_out = self
                .active_race
                .as_ref()
                .and_then(|r| r.load_deadline)
                .is_some_and(|dl| now >= dl);
            if timed_out {
                self.begin_countdown();
            }
        }

        // 4. Countdown 3 -> 2 -> 1 -> GO.
        if self.phase == RoomPhase::Countdown {
            let step_due = self
                .active_race
                .as_ref()
                .and_then(|r| r.countdown_next_at)
                .is_some_and(|next_at| now >= next_at);
            if step_due {
                let mut start_now = false;
                let mut emit_count: Option<(u32, u8, u64)> = None;
                if let Some(race) = &mut self.active_race {
                    if race.countdown_left > 1 {
                        race.countdown_left -= 1;
                        race.countdown_next_at = Some(now + self.config.timings.countdown_step);
                        emit_count = Some((race.race_id, race.countdown_left, race.countdown_go_at_ms));
                    } else {
                        start_now = true;
                    }
                }
                if let Some((race_id, count, go_at_ms)) = emit_count {
                    self.broadcast_msg(&ServerMessage::RaceCountdown {
                        race_id,
                        count,
                        go_at_ms,
                        server_time_ms: now_ms(),
                    });
                } else if start_now {
                    self.begin_racing();
                }
            }
        }

        // 5. Results auto-return to lobby (20s).
        if self.phase == RoomPhase::Results {
            let auto_return = self
                .active_race
                .as_ref()
                .and_then(|r| r.return_lobby_at)
                .is_some_and(|t| now >= t);
            if auto_return {
                self.transition_to_lobby();
            }
        }

        // 6. Empty room grace (30s).
        if let Some(empty_at) = self.empty_since
            && now.saturating_duration_since(empty_at) >= self.config.timings.empty_room_grace {
                info!(room = %self.key, "closing empty room after grace period");
                self.phase = RoomPhase::Closed;
                self.closed = true;
                return;
            }

        // 7. Idle TTLs (15m lobby, 5m results).
        let idle = now.saturating_duration_since(self.last_activity);
        let ttl_exceeded = match self.phase {
            RoomPhase::Lobby => idle >= self.config.timings.idle_lobby_ttl,
            RoomPhase::Results => idle >= self.config.timings.idle_results_ttl,
            _ => false,
        };
        if ttl_exceeded {
            warn!(room = %self.key, phase = ?self.phase, "closing idle room");
            self.broadcast_msg(&ServerMessage::error(ErrorCode::RoomClosed));
            self.close_all_connections();
            self.phase = RoomPhase::Closed;
            self.closed = true;
        }
    }

    fn close_all_connections(&mut self) {
        let mut closed_count = 0usize;
        for h in self.slots.iter_mut().flatten() {
            if let Some(tx) = h.tx.take() {
                closed_count += 1;
                let _ = tx.try_send(Outbound::Close);
            }
        }
        for _ in 0..closed_count {
            self.dec_online();
        }
    }
}

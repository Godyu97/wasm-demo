use futures_util::{SinkExt, StreamExt};
use rust_server::{
    config::{RateLimits, RoomTimings, ServerConfig, resolve_tls_paths},
    protocol::{
        ErrorCode, HealthResponse, HostChangeReason, InputFrame, PROTOCOL_VERSION, RoomPhase,
        SNAP_FLAG_COMBAT_ENABLED, ServerMessage, SlotKind, SnapshotFrameWire,
    },
    start_background,
};
use serde_json::{Value, json};
use std::{net::SocketAddr, path::PathBuf, sync::Arc, time::Duration};
use tokio::net::TcpStream;
use tokio_tungstenite::{
    Connector, MaybeTlsStream, WebSocketStream, connect_async, connect_async_tls_with_config,
    tungstenite::Message,
};

type WsClient = WebSocketStream<MaybeTlsStream<TcpStream>>;

async fn connect_ws(addr: SocketAddr) -> WsClient {
    let url = format!("ws://{addr}/ws");
    let (ws, _) = connect_async(&url).await.expect("ws connect");
    ws
}

async fn send_json(ws: &mut WsClient, val: Value) {
    ws.send(Message::Text(val.to_string().into()))
        .await
        .expect("send text");
}

async fn recv_msg(ws: &mut WsClient) -> ServerMessage {
    let deadline = Duration::from_secs(5);
    tokio::time::timeout(deadline, async {
        loop {
            match ws.next().await.expect("ws stream open").expect("ws ok") {
                Message::Text(t) => {
                    return serde_json::from_str::<ServerMessage>(&t).expect("valid server json");
                }
                Message::Binary(_) | Message::Ping(_) | Message::Pong(_) => continue,
                other => panic!("unexpected ws message: {other:?}"),
            }
        }
    })
    .await
    .expect("timeout waiting for ServerMessage")
}

async fn recv_matching<F: Fn(&ServerMessage) -> bool>(
    ws: &mut WsClient,
    pred: F,
    timeout: Duration,
) -> ServerMessage {
    tokio::time::timeout(timeout, async {
        loop {
            match ws.next().await.expect("ws stream open").expect("ws ok") {
                Message::Text(t) => {
                    let msg: ServerMessage =
                        serde_json::from_str(&t).expect("valid server json");
                    if pred(&msg) {
                        return msg;
                    }
                }
                Message::Binary(_) | Message::Ping(_) | Message::Pong(_) => continue,
                other => panic!("unexpected ws message while waiting: {other:?}"),
            }
        }
    })
    .await
    .expect("timeout waiting for matching ServerMessage")
}

async fn recv_snapshot(ws: &mut WsClient, timeout: Duration) -> SnapshotFrameWire {
    tokio::time::timeout(timeout, async {
        loop {
            match ws.next().await.expect("ws stream open").expect("ws ok") {
                Message::Binary(b) => {
                    return SnapshotFrameWire::decode(&b).expect("valid binary snapshot");
                }
                Message::Text(_) | Message::Ping(_) | Message::Pong(_) => continue,
                other => panic!("unexpected ws message while waiting for snapshot: {other:?}"),
            }
        }
    })
    .await
    .expect("timeout waiting for SnapshotFrameWire")
}

fn fast_test_config() -> ServerConfig {
    let mut cfg = ServerConfig::for_tests();
    cfg.timings = RoomTimings {
        load_timeout: Duration::from_millis(600),
        countdown_step: Duration::from_millis(120),
        host_disconnect_timeout: Duration::from_millis(300),
        reconnect_window: Duration::from_millis(2000),
        finish_grace: Duration::from_secs(15),
        race_hard_cap: Duration::from_secs(30),
        results_auto_return: Duration::from_millis(1500),
        empty_room_grace: Duration::from_millis(300),
        idle_lobby_ttl: Duration::from_secs(60),
        idle_results_ttl: Duration::from_secs(60),
        no_input_coast_timeout: Duration::from_millis(1500),
        tick_interval: Duration::from_nanos(8_333_333),
    };
    cfg
}

#[tokio::test]
async fn room_lifecycle_validation_kick_and_health() {
    let srv = start_background(fast_test_config()).await.unwrap();
    let addr = srv.local_addr;

    // 1. Check HTTP /health + CORS headers
    let http = reqwest::Client::new();
    let resp = http
        .get(format!("http://{addr}/health"))
        .send()
        .await
        .unwrap();
    assert_eq!(resp.status(), 200);
    assert_eq!(
        resp.headers()
            .get("access-control-allow-origin")
            .and_then(|v| v.to_str().ok()),
        Some("*")
    );
    let health: HealthResponse = resp.json().await.unwrap();
    assert!(health.ok);
    assert_eq!(health.protocol_version, PROTOCOL_VERSION);
    assert_eq!(health.active_rooms, 0);
    assert_eq!(health.online_players, 0);
    assert!(!health.tls);

    // 2. Host connects and tests validation errors
    let mut host = connect_ws(addr).await;

    send_json(
        &mut host,
        json!({
            "type": "create_room",
            "protocolVersion": 99,
            "profile": { "nickname": "Host" }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut host).await,
        ServerMessage::Error {
            code: ErrorCode::ProtocolMismatch,
            ..
        }
    ));

    send_json(
        &mut host,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "  \u{0007}\n  " }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut host).await,
        ServerMessage::Error {
            code: ErrorCode::InvalidProfile,
            ..
        }
    ));

    send_json(
        &mut host,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "  Host\u{0000}One ", "paint": 2, "neon": 1, "tune": 1, "weapon": 3 }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut host).await {
        ServerMessage::Welcome {
            room_key,
            slot,
            reconnected,
            ..
        } => {
            assert_eq!(slot, 0);
            assert!(!reconnected);
            assert_eq!(room_key.len(), 6);
            room_key
        }
        other => panic!("expected Welcome, got {other:?}"),
    };
    let state = recv_msg(&mut host).await;
    match state {
        ServerMessage::RoomState {
            phase,
            host_slot,
            human_count,
            slots,
            ..
        } => {
            assert_eq!(phase, RoomPhase::Lobby);
            assert_eq!(host_slot, 0);
            assert_eq!(human_count, 1);
            assert_eq!(slots.len(), 8);
            assert_eq!(slots[0].nickname, "HostOne");
            assert_eq!(slots[0].paint, 2);
            assert_eq!(slots[1].kind, SlotKind::Ai);
        }
        other => panic!("expected RoomState, got {other:?}"),
    }

    // 3. Guest validates key normalization & errors
    let mut guest = connect_ws(addr).await;
    send_json(
        &mut guest,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": "0O1IL2",
            "profile": { "nickname": "Guest" }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut guest).await,
        ServerMessage::Error {
            code: ErrorCode::InvalidRoomKey,
            ..
        }
    ));

    let messy_key = format!(
        "{}-{}",
        room_key[..3].to_ascii_lowercase(),
        room_key[3..].to_ascii_lowercase()
    );
    send_json(
        &mut guest,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": messy_key,
            "profile": { "nickname": "GuestTwo", "paint": 4, "neon": 2, "tune": 2, "weapon": 1 }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut guest).await,
        ServerMessage::Welcome { slot: 1, .. }
    ));
    let _ = recv_msg(&mut guest).await;
    let _ = recv_msg(&mut host).await;

    // Non-host cannot update settings
    send_json(
        &mut guest,
        json!({ "type": "update_settings", "settings": { "laps": 3 } }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut guest).await,
        ServerMessage::Error {
            code: ErrorCode::NotHost,
            ..
        }
    ));

    // Host updates settings & disables AI fill
    send_json(
        &mut host,
        json!({ "type": "update_settings", "settings": { "track": 3, "laps": 1, "combatEnabled": false, "aiFill": false, "aiLevel": 2 } }),
    )
    .await;
    let updated = recv_msg(&mut host).await;
    match updated {
        ServerMessage::RoomState { settings, slots, .. } => {
            assert_eq!(settings.track, 3);
            assert_eq!(settings.laps, 1);
            assert!(!settings.combat_enabled);
            assert!(!settings.ai_fill);
            assert_eq!(slots[2].kind, SlotKind::Empty);
        }
        other => panic!("expected updated RoomState, got {other:?}"),
    }
    let _ = recv_msg(&mut guest).await;

    let health2: HealthResponse = http
        .get(format!("http://{addr}/health"))
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health2.active_rooms, 1);
    assert_eq!(health2.online_players, 2);

    // Host kicks guest
    send_json(&mut host, json!({ "type": "kick_player", "slot": 1 })).await;
    assert!(matches!(
        recv_msg(&mut guest).await,
        ServerMessage::Error {
            code: ErrorCode::Kicked,
            ..
        }
    ));
    let after_kick = recv_matching(
        &mut host,
        |m| matches!(m, ServerMessage::RoomState { human_count: 1, .. }),
        Duration::from_secs(2),
    )
    .await;
    assert!(matches!(after_kick, ServerMessage::RoomState { human_count: 1, .. }));

    // Host leaves -> empty room closes after grace period
    send_json(&mut host, json!({ "type": "leave_room" })).await;
    tokio::time::sleep(Duration::from_millis(550)).await;
    let health3: HealthResponse = http
        .get(format!("http://{addr}/health"))
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health3.active_rooms, 0);
    assert_eq!(health3.online_players, 0);

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn two_client_racing_binary_inputs_snapshots_and_midrace_reconnect() {
    let srv = start_background(fast_test_config()).await.unwrap();
    let addr = srv.local_addr;

    let mut c1 = connect_ws(addr).await;
    send_json(
        &mut c1,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "Alpha", "paint": 0, "neon": 0, "tune": 0, "weapon": 0 }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut c1).await {
        ServerMessage::Welcome { room_key, .. } => room_key,
        other => panic!("expected Welcome, got {other:?}"),
    };
    let _ = recv_msg(&mut c1).await;

    send_json(&mut c1, json!({ "type": "start_race" })).await;
    assert!(matches!(
        recv_msg(&mut c1).await,
        ServerMessage::Error {
            code: ErrorCode::NotEnoughPlayers,
            ..
        }
    ));

    let mut c2 = connect_ws(addr).await;
    send_json(
        &mut c2,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "Bravo", "paint": 1, "neon": 1, "tune": 1, "weapon": 2 }
        }),
    )
    .await;
    let c2_token = match recv_msg(&mut c2).await {
        ServerMessage::Welcome {
            slot: 1,
            session_token,
            ..
        } => session_token,
        other => panic!("expected Welcome slot 1, got {other:?}"),
    };
    let _ = recv_msg(&mut c2).await;
    let _ = recv_msg(&mut c1).await;

    send_json(&mut c1, json!({ "type": "start_race" })).await;
    assert!(matches!(
        recv_msg(&mut c1).await,
        ServerMessage::Error {
            code: ErrorCode::PlayersNotReady,
            ..
        }
    ));

    send_json(&mut c2, json!({ "type": "set_ready", "ready": true })).await;
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].ready),
        Duration::from_secs(2),
    )
    .await;
    let _ = recv_msg(&mut c2).await;

    send_json(&mut c1, json!({ "type": "start_race" })).await;
    let race_id = match recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await
    {
        ServerMessage::RaceLoading { race_id, track, .. } => {
            assert!(track < 7);
            race_id
        }
        _ => unreachable!(),
    };
    let _ = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await;

    // 3rd client cannot join mid-race
    let mut c3 = connect_ws(addr).await;
    send_json(
        &mut c3,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "Charlie" }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c3).await,
        ServerMessage::Error {
            code: ErrorCode::RaceInProgress,
            ..
        }
    ));

    send_json(&mut c1, json!({ "type": "client_loaded", "raceId": race_id })).await;
    send_json(&mut c2, json!({ "type": "client_loaded", "raceId": race_id })).await;

    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceCountdown { count: 3, .. }),
        Duration::from_secs(2),
    )
    .await;
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceStarted { tick_rate: 120, snapshot_rate: 30, .. }),
        Duration::from_secs(3),
    )
    .await;
    let _ = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;

    let in1 = InputFrame {
        seq: 1,
        client_tick: 1,
        held_mask: 4 | 16,
        pressed_mask: 512,
        steer: 0.0,
        gas: 1.0,
        brake: 0.0,
    };
    let in2 = InputFrame {
        seq: 7,
        client_tick: 7,
        held_mask: 4,
        pressed_mask: 0,
        steer: 0.0,
        gas: 1.0,
        brake: 0.0,
    };
    c1.send(Message::Binary(in1.encode().to_vec().into()))
        .await
        .unwrap();
    c2.send(Message::Binary(in2.encode().to_vec().into()))
        .await
        .unwrap();

    tokio::time::sleep(Duration::from_millis(120)).await;
    let mut s1 = recv_snapshot(&mut c1, Duration::from_secs(2)).await;
    for _ in 0..3 {
        s1 = recv_snapshot(&mut c1, Duration::from_secs(2)).await;
    }
    assert_eq!(s1.local_slot, 0);
    assert_eq!(s1.last_ack_seq, 1);
    assert!(s1.flags & SNAP_FLAG_COMBAT_ENABLED != 0);
    assert!(s1.server_tick > 0);
    assert!(s1.riders[0].speed > 1.0);
    assert!(s1.riders[0].active);

    let mut s2 = recv_snapshot(&mut c2, Duration::from_secs(2)).await;
    for _ in 0..3 {
        s2 = recv_snapshot(&mut c2, Duration::from_secs(2)).await;
    }
    assert_eq!(s2.local_slot, 1);
    assert_eq!(s2.last_ack_seq, 7);

    // Mid-race abrupt disconnect of c2 -> AI autopilot takeover
    drop(c2);
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if !slots[1].connected && slots[1].ai_controlled && !slots[1].offline),
        Duration::from_secs(2),
    )
    .await;

    // c2 reconnects within window using sessionToken
    let mut c2_re = connect_ws(addr).await;
    send_json(
        &mut c2_re,
        json!({
            "type": "reconnect",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "sessionToken": c2_token
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c2_re).await,
        ServerMessage::Welcome {
            slot: 1,
            reconnected: true,
            ..
        }
    ));
    let _ = recv_matching(
        &mut c2_re,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(2),
    )
    .await;
    let snap_re = recv_snapshot(&mut c2_re, Duration::from_secs(2)).await;
    assert_eq!(snap_re.local_slot, 1);

    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].connected && !slots[1].ai_controlled),
        Duration::from_secs(2),
    )
    .await;

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn host_migration_on_leave_and_on_disconnect_timeout() {
    let srv = start_background(fast_test_config()).await.unwrap();
    let addr = srv.local_addr;

    let mut c0 = connect_ws(addr).await;
    send_json(
        &mut c0,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "FirstHost" }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut c0).await {
        ServerMessage::Welcome { room_key, .. } => room_key,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c0).await;

    let mut c1 = connect_ws(addr).await;
    send_json(
        &mut c1,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "SecondHost" }
        }),
    )
    .await;
    let _ = recv_msg(&mut c1).await;
    let _ = recv_msg(&mut c1).await;

    let mut c2 = connect_ws(addr).await;
    send_json(
        &mut c2,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "ThirdHost" }
        }),
    )
    .await;
    let _ = recv_msg(&mut c2).await;
    let _ = recv_msg(&mut c2).await;

    send_json(&mut c0, json!({ "type": "leave_room" })).await;
    let hc1 = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::HostChanged { .. }),
        Duration::from_secs(2),
    )
    .await;
    match hc1 {
        ServerMessage::HostChanged {
            previous_host_slot: 0,
            new_host_slot: 1,
            new_host_nickname,
            reason: HostChangeReason::Left,
        } => assert_eq!(new_host_nickname, "SecondHost"),
        other => panic!("unexpected HostChanged: {other:?}"),
    }

    drop(c1);
    let hc2 = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::HostChanged { new_host_slot: 2, .. }),
        Duration::from_secs(2),
    )
    .await;
    match hc2 {
        ServerMessage::HostChanged {
            previous_host_slot: 1,
            new_host_slot: 2,
            new_host_nickname,
            reason: HostChangeReason::Disconnected,
        } => assert_eq!(new_host_nickname, "ThirdHost"),
        other => panic!("unexpected HostChanged: {other:?}"),
    }

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn finish_grace_dnf_results_and_return_lobby() {
    let mut cfg = fast_test_config();
    cfg.timings.tick_interval = Duration::from_micros(200);
    cfg.timings.no_input_coast_timeout = Duration::from_secs(60);
    cfg.timings.results_auto_return = Duration::from_secs(30);

    let srv = start_background(cfg).await.unwrap();
    let addr = srv.local_addr;

    let mut c1 = connect_ws(addr).await;
    send_json(
        &mut c1,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "FastRider", "tune": 2 }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut c1).await {
        ServerMessage::Welcome { room_key, .. } => room_key,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c1).await;

    send_json(
        &mut c1,
        json!({
            "type": "update_settings",
            "settings": { "track": 0, "laps": 1, "combatEnabled": false, "aiFill": false }
        }),
    )
    .await;
    let _ = recv_msg(&mut c1).await;

    let mut c2 = connect_ws(addr).await;
    send_json(
        &mut c2,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "ParkedRider" }
        }),
    )
    .await;
    let _ = recv_msg(&mut c2).await;
    let _ = recv_msg(&mut c2).await;
    let _ = recv_msg(&mut c1).await;

    send_json(&mut c2, json!({ "type": "set_ready", "ready": true })).await;
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].ready),
        Duration::from_secs(2),
    )
    .await;
    let _ = recv_msg(&mut c2).await;

    send_json(&mut c1, json!({ "type": "start_race" })).await;
    let race_id = match recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await
    {
        ServerMessage::RaceLoading { race_id, .. } => race_id,
        _ => unreachable!(),
    };
    let _ = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await;

    send_json(&mut c1, json!({ "type": "client_loaded", "raceId": race_id })).await;
    send_json(&mut c2, json!({ "type": "client_loaded", "raceId": race_id })).await;

    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;
    let _ = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;

    let gas_input = InputFrame {
        seq: 1,
        client_tick: 1,
        held_mask: 4 | 16,
        pressed_mask: 512,
        steer: 0.0,
        gas: 1.0,
        brake: 0.0,
    };
    c1.send(Message::Binary(gas_input.encode().to_vec().into()))
        .await
        .unwrap();

    let pure_snap = recv_snapshot(&mut c1, Duration::from_secs(2)).await;
    assert_eq!(pure_snap.flags & SNAP_FLAG_COMBAT_ENABLED, 0);
    assert!(pure_snap.pickups.iter().all(|p| p.kind == 0));

    let grace = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::FinishGrace { .. }),
        Duration::from_secs(10),
    )
    .await;
    match grace {
        ServerMessage::FinishGrace {
            leader_slot: 0,
            leader_nickname,
            grace_seconds,
            ..
        } => {
            assert_eq!(leader_nickname, "FastRider");
            assert!(grace_seconds > 10.0);
        }
        other => panic!("expected FinishGrace, got {other:?}"),
    }

    let finished = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceFinished { .. }),
        Duration::from_secs(10),
    )
    .await;
    match finished {
        ServerMessage::RaceFinished {
            standings,
            highlights,
            ..
        } => {
            assert_eq!(standings.len(), 2);
            assert_eq!(standings[0].slot, 0);
            assert!(!standings[0].dnf);
            assert!(standings[0].finish_time.unwrap() > 0.0);
            assert_eq!(standings[1].slot, 1);
            assert!(standings[1].dnf);
            assert!(standings[1].finish_time.is_none());
            assert_eq!(highlights.fastest_lap.as_ref().unwrap().slot, 0);
        }
        other => panic!("expected RaceFinished, got {other:?}"),
    }

    send_json(&mut c1, json!({ "type": "return_lobby" })).await;
    let back = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { phase: RoomPhase::Lobby, .. }),
        Duration::from_secs(2),
    )
    .await;
    match back {
        ServerMessage::RoomState { slots, .. } => {
            assert!(slots[0].ready);
            assert!(!slots[1].ready);
        }
        _ => unreachable!(),
    }

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn rate_limiting_room_creates_frame_size_and_input_flood() {
    let mut cfg = fast_test_config();
    cfg.limits = RateLimits {
        max_conns_per_ip: 10,
        max_room_creates_per_min: 2,
        max_input_hz: 5,
        max_control_msgs_per_sec: 30,
        max_ws_frame_bytes: 1024,
    };
    let srv = start_background(cfg).await.unwrap();
    let addr = srv.local_addr;

    let mut a = connect_ws(addr).await;
    send_json(
        &mut a,
        json!({ "type": "create_room", "protocolVersion": 1, "profile": { "nickname": "A" } }),
    )
    .await;
    assert!(matches!(recv_msg(&mut a).await, ServerMessage::Welcome { .. }));

    let mut b = connect_ws(addr).await;
    send_json(
        &mut b,
        json!({ "type": "create_room", "protocolVersion": 1, "profile": { "nickname": "B" } }),
    )
    .await;
    assert!(matches!(recv_msg(&mut b).await, ServerMessage::Welcome { .. }));

    let mut c = connect_ws(addr).await;
    send_json(
        &mut c,
        json!({ "type": "create_room", "protocolVersion": 1, "profile": { "nickname": "C" } }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c).await,
        ServerMessage::Error {
            code: ErrorCode::RateLimited,
            ..
        }
    ));

    let big = "x".repeat(1200);
    c.send(Message::Text(big.into())).await.unwrap();
    assert!(matches!(
        recv_msg(&mut c).await,
        ServerMessage::Error {
            code: ErrorCode::InvalidMessage,
            ..
        }
    ));

    let frame = InputFrame::default().encode().to_vec();
    for _ in 0..6 {
        c.send(Message::Binary(frame.clone().into())).await.unwrap();
    }
    assert!(matches!(
        recv_msg(&mut c).await,
        ServerMessage::Error {
            code: ErrorCode::RateLimited,
            ..
        }
    ));

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn ip_concurrent_conn_limit_and_allow_solo_start() {
    let mut cfg = fast_test_config();
    cfg.allow_solo_start = true;
    cfg.limits.max_conns_per_ip = 2;

    let srv = start_background(cfg).await.unwrap();
    let addr = srv.local_addr;

    let http = reqwest::Client::new();
    let opt = http
        .request(reqwest::Method::OPTIONS, format!("http://{addr}/health"))
        .send()
        .await
        .unwrap();
    assert_eq!(opt.status(), 204);
    assert_eq!(
        opt.headers()
            .get("access-control-allow-origin")
            .and_then(|v| v.to_str().ok()),
        Some("*")
    );

    let mut ws1 = connect_ws(addr).await;
    let _ws2 = connect_ws(addr).await;
    let err = connect_async(&format!("ws://{addr}/ws")).await.unwrap_err();
    assert!(
        format!("{err}").contains("429"),
        "expected 429 Too Many Requests, got: {err}"
    );

    send_json(
        &mut ws1,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "SoloTester" }
        }),
    )
    .await;
    let _ = recv_msg(&mut ws1).await;
    let _ = recv_msg(&mut ws1).await;
    send_json(&mut ws1, json!({ "type": "start_race" })).await;
    let loading = recv_matching(
        &mut ws1,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await;
    assert!(matches!(loading, ServerMessage::RaceLoading { .. }));

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn midrace_reconnect_expiry_marks_offline_and_prunes_on_lobby_return() {
    let mut cfg = fast_test_config();
    cfg.timings.reconnect_window = Duration::from_millis(350);
    cfg.timings.race_hard_cap = Duration::from_millis(900);

    let srv = start_background(cfg).await.unwrap();
    let addr = srv.local_addr;

    let mut c1 = connect_ws(addr).await;
    send_json(
        &mut c1,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "HostStay" }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut c1).await {
        ServerMessage::Welcome { room_key, .. } => room_key,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c1).await;

    let mut c2 = connect_ws(addr).await;
    send_json(
        &mut c2,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "Dropper" }
        }),
    )
    .await;
    let c2_token = match recv_msg(&mut c2).await {
        ServerMessage::Welcome { session_token, .. } => session_token,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c2).await;
    let _ = recv_msg(&mut c1).await;

    send_json(&mut c2, json!({ "type": "set_ready", "ready": true })).await;
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].ready),
        Duration::from_secs(2),
    )
    .await;
    let _ = recv_msg(&mut c2).await;

    send_json(&mut c1, json!({ "type": "start_race" })).await;
    let race_id = match recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await
    {
        ServerMessage::RaceLoading { race_id, .. } => race_id,
        _ => unreachable!(),
    };
    let _ = recv_matching(
        &mut c2,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await;
    send_json(&mut c1, json!({ "type": "client_loaded", "raceId": race_id })).await;
    send_json(&mut c2, json!({ "type": "client_loaded", "raceId": race_id })).await;

    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;

    drop(c2);
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].offline && slots[1].ai_controlled),
        Duration::from_secs(2),
    )
    .await;

    let mut c2_late = connect_ws(addr).await;
    send_json(
        &mut c2_late,
        json!({
            "type": "reconnect",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "sessionToken": c2_token
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c2_late).await,
        ServerMessage::Error {
            code: ErrorCode::SessionExpired,
            ..
        }
    ));

    let finished = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceFinished { .. }),
        Duration::from_secs(3),
    )
    .await;
    match finished {
        ServerMessage::RaceFinished { standings, .. } => {
            let s1 = standings.iter().find(|s| s.slot == 1).unwrap();
            assert!(s1.offline);
        }
        _ => unreachable!(),
    }

    send_json(&mut c1, json!({ "type": "return_lobby" })).await;
    let back = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { phase: RoomPhase::Lobby, .. }),
        Duration::from_secs(2),
    )
    .await;
    match back {
        ServerMessage::RoomState { human_count, slots, .. } => {
            assert_eq!(human_count, 1);
            assert_ne!(slots[1].kind, SlotKind::Human);
        }
        _ => unreachable!(),
    }

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn tls_https_health_and_wss_handshake() {
    rust_server::install_crypto_provider();
    let (cert_path, key_path) = resolve_tls_paths().expect("local dev TLS cert/key must exist");
    let ca_path: PathBuf = cert_path.parent().unwrap().join("ca.crt");

    let mut cfg = fast_test_config();
    cfg.tls_enabled = true;
    cfg.tls_cert_path = Some(cert_path.clone());
    cfg.tls_key_path = Some(key_path);

    let srv = start_background(cfg).await.unwrap();
    let addr = srv.local_addr;

    let ca_pem = std::fs::read(&ca_path).expect("read ca.crt");
    let reqwest_ca = reqwest::Certificate::from_pem(&ca_pem).expect("parse reqwest ca");
    let http = reqwest::Client::builder()
        .add_root_certificate(reqwest_ca)
        .build()
        .unwrap();

    let resp = http
        .get(format!("https://127.0.0.1:{}/health", addr.port()))
        .send()
        .await
        .expect("https health");
    assert_eq!(resp.status(), 200);
    let health: HealthResponse = resp.json().await.unwrap();
    assert!(health.ok);
    assert!(health.tls);

    use rustls_pki_types::{CertificateDer, pem::PemObject};
    let mut roots = rustls::RootCertStore::empty();
    for cert in CertificateDer::pem_file_iter(&ca_path).expect("iter ca") {
        roots.add(cert.expect("cert")).expect("add root");
    }
    let tls_client_cfg = rustls::ClientConfig::builder_with_provider(Arc::new(
        rustls::crypto::aws_lc_rs::default_provider(),
    ))
    .with_safe_default_protocol_versions()
    .unwrap()
    .with_root_certificates(roots)
    .with_no_client_auth();
    let connector = Connector::Rustls(Arc::new(tls_client_cfg));

    let url = format!("wss://127.0.0.1:{}/ws", addr.port());
    let (mut ws, _) = connect_async_tls_with_config(&url, None, false, Some(connector))
        .await
        .expect("wss connect");

    send_json(&mut ws, json!({ "type": "ping", "clientTimeMs": 12345 })).await;
    assert!(matches!(
        recv_msg(&mut ws).await,
        ServerMessage::Pong {
            client_time_ms: 12345,
            ..
        }
    ));

    send_json(
        &mut ws,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "TlsRider" }
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut ws).await,
        ServerMessage::Welcome { slot: 0, .. }
    ));

    srv.shutdown().await.unwrap();
}

#[tokio::test]
async fn overlapping_socket_reconnect_does_not_clobber_new_connection() {
    let srv = start_background(fast_test_config()).await.unwrap();
    let addr = srv.local_addr;

    let mut c1 = connect_ws(addr).await;
    send_json(
        &mut c1,
        json!({
            "type": "create_room",
            "protocolVersion": PROTOCOL_VERSION,
            "profile": { "nickname": "HostOne" }
        }),
    )
    .await;
    let room_key = match recv_msg(&mut c1).await {
        ServerMessage::Welcome { room_key, .. } => room_key,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c1).await;

    let mut c2_old = connect_ws(addr).await;
    send_json(
        &mut c2_old,
        json!({
            "type": "join_room",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "profile": { "nickname": "Refresher" }
        }),
    )
    .await;
    let c2_token = match recv_msg(&mut c2_old).await {
        ServerMessage::Welcome {
            slot: 1,
            session_token,
            ..
        } => session_token,
        other => panic!("{other:?}"),
    };
    let _ = recv_msg(&mut c2_old).await;
    let _ = recv_msg(&mut c1).await;

    // 1. Overlapping reconnect while c2_old is STILL open in lobby!
    let mut c2_new = connect_ws(addr).await;
    send_json(
        &mut c2_new,
        json!({
            "type": "reconnect",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "sessionToken": c2_token
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c2_new).await,
        ServerMessage::Welcome {
            slot: 1,
            reconnected: true,
            ..
        }
    ));
    let _ = recv_msg(&mut c2_new).await; // room_state
    let _ = recv_msg(&mut c1).await; // room_state

    // Drain/drop old socket so its Disconnect runs on the server
    let _ = tokio::time::timeout(Duration::from_millis(500), c2_old.next()).await;
    drop(c2_old);
    tokio::time::sleep(Duration::from_millis(120)).await;

    // Verify c1 did NOT receive any spurious disconnected state for slot 1, and c2_new can ready + start race!
    send_json(&mut c2_new, json!({ "type": "set_ready", "ready": true })).await;
    let ready_state = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RoomState { slots, .. } if slots[1].ready),
        Duration::from_secs(2),
    )
    .await;
    match ready_state {
        ServerMessage::RoomState { slots, .. } => {
            assert!(slots[1].connected, "slot 1 must remain connected after overlapping reconnect");
            assert!(!slots[1].ai_controlled);
        }
        _ => unreachable!(),
    }
    let _ = recv_msg(&mut c2_new).await;

    // Start race and verify overlapping reconnect MID-RACE also keeps slot 1 Human & receiving snapshots!
    send_json(&mut c1, json!({ "type": "start_race" })).await;
    let race_id = match recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await
    {
        ServerMessage::RaceLoading { race_id, .. } => race_id,
        _ => unreachable!(),
    };
    let _ = recv_matching(
        &mut c2_new,
        |m| matches!(m, ServerMessage::RaceLoading { .. }),
        Duration::from_secs(2),
    )
    .await;
    send_json(&mut c1, json!({ "type": "client_loaded", "raceId": race_id })).await;
    send_json(&mut c2_new, json!({ "type": "client_loaded", "raceId": race_id })).await;
    let _ = recv_matching(
        &mut c1,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;
    let _ = recv_matching(
        &mut c2_new,
        |m| matches!(m, ServerMessage::RaceStarted { .. }),
        Duration::from_secs(3),
    )
    .await;

    // 2. Overlapping reconnect MID-RACE while c2_new is still open
    let mut c2_mid = connect_ws(addr).await;
    send_json(
        &mut c2_mid,
        json!({
            "type": "reconnect",
            "protocolVersion": PROTOCOL_VERSION,
            "roomKey": room_key,
            "sessionToken": c2_token
        }),
    )
    .await;
    assert!(matches!(
        recv_msg(&mut c2_mid).await,
        ServerMessage::Welcome {
            slot: 1,
            reconnected: true,
            ..
        }
    ));
    let _ = tokio::time::timeout(Duration::from_millis(500), c2_new.next()).await;
    drop(c2_new);
    tokio::time::sleep(Duration::from_millis(120)).await;

    // c2_mid must keep receiving binary snapshots with local_slot == 1 and active control!
    let snap = recv_snapshot(&mut c2_mid, Duration::from_secs(2)).await;
    assert_eq!(snap.local_slot, 1);

    // Health check confirms online_players is still accurately 2 (not 1 or 3!)
    let http = reqwest::Client::new();
    let health: HealthResponse = http
        .get(format!("http://{addr}/health"))
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health.online_players, 2);

    srv.shutdown().await.unwrap();
}

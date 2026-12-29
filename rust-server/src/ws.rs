use crate::{
    manager::RoomManager,
    protocol::{
        ClientMessage, ErrorCode, InputFrame, PROTOCOL_VERSION, PlayerProfile, ServerMessage,
        now_ms,
    },
    ratelimit::ConnRateLimiter,
    room::{Outbound, RoomCmd, RoomHandle},
};
use axum::{
    Json, Router,
    extract::{
        ConnectInfo, State,
        ws::{Message, WebSocket, WebSocketUpgrade},
    },
    http::{HeaderValue, StatusCode, header},
    response::{IntoResponse, Response},
    routing::get,
};
use futures_util::{SinkExt, StreamExt};
use std::{
    net::SocketAddr,
    sync::atomic::{AtomicU64, Ordering},
    time::Instant,
};
use tokio::sync::mpsc;
use tracing::{debug, warn};

static NEXT_CONN_ID: AtomicU64 = AtomicU64::new(1);

pub fn build_router(manager: RoomManager) -> Router {
    Router::new()
        .route("/health", get(health_handler).options(health_options))
        .route("/ws", get(ws_handler))
        .with_state(manager)
}

fn with_cors_headers(mut resp: Response) -> Response {
    let h = resp.headers_mut();
    h.insert(header::ACCESS_CONTROL_ALLOW_ORIGIN, HeaderValue::from_static("*"));
    h.insert(
        header::ACCESS_CONTROL_ALLOW_METHODS,
        HeaderValue::from_static("GET, OPTIONS"),
    );
    h.insert(
        header::ACCESS_CONTROL_ALLOW_HEADERS,
        HeaderValue::from_static("Content-Type"),
    );
    h.insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    resp
}

async fn health_options() -> Response {
    with_cors_headers(StatusCode::NO_CONTENT.into_response())
}

async fn health_handler(State(manager): State<RoomManager>) -> Response {
    let body = manager.health();
    with_cors_headers((StatusCode::OK, Json(body)).into_response())
}

async fn ws_handler(
    ws: WebSocketUpgrade,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    State(manager): State<RoomManager>,
) -> Response {
    let ip = addr.ip();
    let Some(conn_guard) = manager.rate_limiter().try_acquire_conn(ip) else {
        warn!(%ip, "rejected WebSocket connection: max concurrent connections per IP");
        return with_cors_headers(
            (StatusCode::TOO_MANY_REQUESTS, "Too many connections from this IP").into_response(),
        );
    };

    let max_frame = manager.config().limits.max_ws_frame_bytes;
    ws.max_message_size(max_frame.saturating_mul(4).max(4096))
        .max_frame_size(max_frame.saturating_mul(4).max(4096))
        .on_upgrade(move |socket| handle_socket(socket, addr, manager, conn_guard))
}

struct ActiveMembership {
    room: RoomHandle,
    player_id: String,
}

async fn handle_socket(
    socket: WebSocket,
    addr: SocketAddr,
    manager: RoomManager,
    _conn_guard: crate::ratelimit::ConnGuard,
) {
    let ip = addr.ip();
    let conn_id = NEXT_CONN_ID.fetch_add(1, Ordering::Relaxed);
    debug!(%addr, conn_id, "ws connected");

    let (mut ws_tx, mut ws_rx) = socket.split();
    let (out_tx, mut out_rx) = mpsc::channel::<Outbound>(128);

    // Writer task forwards outbound messages to the WebSocket sink.
    let writer = tokio::spawn(async move {
        while let Some(item) = out_rx.recv().await {
            let res = match item {
                Outbound::Text(s) => ws_tx.send(Message::Text(s.into())).await,
                Outbound::Binary(b) => ws_tx.send(Message::Binary(b.into())).await,
                Outbound::Close => {
                    let _ = ws_tx.send(Message::Close(None)).await;
                    break;
                }
            };
            if res.is_err() {
                break;
            }
        }
    });

    let limits = manager.config().limits.clone();
    let mut conn_limiter = ConnRateLimiter::new(&limits);
    let mut membership: Option<ActiveMembership> = None;

    let send_err = |tx: &mpsc::Sender<Outbound>, code: ErrorCode| {
        if let Ok(text) = serde_json::to_string(&ServerMessage::error(code)) {
            let _ = tx.try_send(Outbound::Text(text));
        }
    };

    while let Some(frame_res) = ws_rx.next().await {
        let msg = match frame_res {
            Ok(m) => m,
            Err(e) => {
                debug!(%addr, error = %e, "ws read error");
                break;
            }
        };

        let now = Instant::now();
        match msg {
            Message::Text(text) => {
                if text.len() > limits.max_ws_frame_bytes {
                    send_err(&out_tx, ErrorCode::InvalidMessage);
                    continue;
                }
                if !conn_limiter.check_control(now) {
                    send_err(&out_tx, ErrorCode::RateLimited);
                    continue;
                }
                let parsed: ClientMessage = match serde_json::from_str(&text) {
                    Ok(m) => m,
                    Err(_) => {
                        send_err(&out_tx, ErrorCode::InvalidMessage);
                        continue;
                    }
                };

                match parsed {
                    ClientMessage::Ping {
                        client_time_ms,
                        rtt_ms,
                    } => {
                        if let Ok(pong) = serde_json::to_string(&ServerMessage::Pong {
                            client_time_ms,
                            server_time_ms: now_ms(),
                        }) {
                            let _ = out_tx.try_send(Outbound::Text(pong));
                        }
                        if let (Some(m), Some(rtt)) = (&membership, rtt_ms) {
                            let _ = m.room.tx.send(RoomCmd::UpdatePing {
                                player_id: m.player_id.clone(),
                                rtt_ms: rtt,
                            });
                        }
                    }

                    ClientMessage::CreateRoom {
                        protocol_version,
                        profile,
                    } => {
                        if protocol_version != PROTOCOL_VERSION {
                            send_err(&out_tx, ErrorCode::ProtocolMismatch);
                            continue;
                        }
                        if membership.is_some() {
                            send_err(&out_tx, ErrorCode::AlreadyInRoom);
                            continue;
                        }
                        let valid_profile = match PlayerProfile::validate_new(profile) {
                            Ok(p) => p,
                            Err(code) => {
                                send_err(&out_tx, code);
                                continue;
                            }
                        };
                        match manager.create_room(ip, valid_profile, conn_id, out_tx.clone()) {
                            Ok((room, joined)) => {
                                membership = Some(ActiveMembership {
                                    room,
                                    player_id: joined.player_id,
                                });
                            }
                            Err(code) => send_err(&out_tx, code),
                        }
                    }

                    ClientMessage::JoinRoom {
                        protocol_version,
                        room_key,
                        profile,
                    } => {
                        if protocol_version != PROTOCOL_VERSION {
                            send_err(&out_tx, ErrorCode::ProtocolMismatch);
                            continue;
                        }
                        if membership.is_some() {
                            send_err(&out_tx, ErrorCode::AlreadyInRoom);
                            continue;
                        }
                        let valid_profile = match PlayerProfile::validate_new(profile) {
                            Ok(p) => p,
                            Err(code) => {
                                send_err(&out_tx, code);
                                continue;
                            }
                        };
                        match manager
                            .join_room(&room_key, valid_profile, conn_id, out_tx.clone())
                            .await
                        {
                            Ok((room, joined)) => {
                                membership = Some(ActiveMembership {
                                    room,
                                    player_id: joined.player_id,
                                });
                            }
                            Err(code) => send_err(&out_tx, code),
                        }
                    }

                    ClientMessage::Reconnect {
                        protocol_version,
                        room_key,
                        session_token,
                    } => {
                        if protocol_version != PROTOCOL_VERSION {
                            send_err(&out_tx, ErrorCode::ProtocolMismatch);
                            continue;
                        }
                        if membership.is_some() {
                            send_err(&out_tx, ErrorCode::AlreadyInRoom);
                            continue;
                        }
                        match manager
                            .reconnect(&room_key, session_token, conn_id, out_tx.clone())
                            .await
                        {
                            Ok((room, joined)) => {
                                membership = Some(ActiveMembership {
                                    room,
                                    player_id: joined.player_id,
                                });
                            }
                            Err(code) => send_err(&out_tx, code),
                        }
                    }

                    ClientMessage::LeaveRoom => {
                        if let Some(m) = membership.take() {
                            let _ = m.room.tx.send(RoomCmd::Leave {
                                player_id: m.player_id,
                                conn_id,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::UpdateProfile { profile } => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::UpdateProfile {
                                player_id: m.player_id.clone(),
                                patch: profile,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::UpdateSettings { settings } => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::UpdateSettings {
                                player_id: m.player_id.clone(),
                                patch: settings,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::SetReady { ready } => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::SetReady {
                                player_id: m.player_id.clone(),
                                ready,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::KickPlayer { slot } => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::KickPlayer {
                                player_id: m.player_id.clone(),
                                target_slot: slot,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::StartRace => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::StartRace {
                                player_id: m.player_id.clone(),
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::ClientLoaded { race_id } => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::ClientLoaded {
                                player_id: m.player_id.clone(),
                                race_id,
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }

                    ClientMessage::ReturnLobby => {
                        if let Some(m) = &membership {
                            let _ = m.room.tx.send(RoomCmd::ReturnLobby {
                                player_id: m.player_id.clone(),
                            });
                        } else {
                            send_err(&out_tx, ErrorCode::NotInRoom);
                        }
                    }
                }
            }

            Message::Binary(bin) => {
                if bin.len() > limits.max_ws_frame_bytes {
                    send_err(&out_tx, ErrorCode::InvalidMessage);
                    continue;
                }
                if !conn_limiter.check_input(now) {
                    send_err(&out_tx, ErrorCode::RateLimited);
                    continue;
                }
                let frame = match InputFrame::decode(&bin) {
                    Ok(f) => f,
                    Err(code) => {
                        send_err(&out_tx, code);
                        continue;
                    }
                };
                if let Some(m) = &membership {
                    let _ = m.room.tx.send(RoomCmd::Input {
                        player_id: m.player_id.clone(),
                        frame,
                    });
                }
            }

            Message::Close(_) => break,
            Message::Ping(_) | Message::Pong(_) => {}
        }
    }

    // If connection closed without an explicit LeaveRoom, trigger disconnect window + AI takeover.
    if let Some(m) = membership.take() {
        let _ = m.room.tx.send(RoomCmd::Disconnect {
            player_id: m.player_id,
            conn_id,
        });
    }

    drop(out_tx);
    let _ = writer.await;
    debug!(%addr, "ws disconnected");
}

use crate::{
    config::ServerConfig,
    protocol::{
        ErrorCode, HealthResponse, PROTOCOL_VERSION, PlayerProfile, generate_room_key,
        normalize_room_key, now_ms,
    },
    ratelimit::IpRateLimiter,
    room::{ClientTx, JoinedClient, RoomCmd, RoomHandle, spawn_room},
};
use std::{
    collections::HashMap,
    net::IpAddr,
    sync::{
        Arc, RwLock,
        atomic::{AtomicUsize, Ordering},
    },
};
use tokio::sync::oneshot;

#[derive(Clone)]
pub struct RoomManager {
    config: Arc<ServerConfig>,
    rooms: Arc<RwLock<HashMap<String, RoomHandle>>>,
    online_players: Arc<AtomicUsize>,
    rate_limiter: IpRateLimiter,
}

impl RoomManager {
    pub fn new(config: ServerConfig) -> Self {
        let rate_limiter = IpRateLimiter::new(config.limits.clone());
        Self {
            config: Arc::new(config),
            rooms: Arc::new(RwLock::new(HashMap::new())),
            online_players: Arc::new(AtomicUsize::new(0)),
            rate_limiter,
        }
    }

    pub fn config(&self) -> &ServerConfig {
        &self.config
    }

    pub fn rate_limiter(&self) -> &IpRateLimiter {
        &self.rate_limiter
    }

    pub fn health(&self) -> HealthResponse {
        let active_rooms = self.rooms.read().map(|m| m.len()).unwrap_or(0);
        let online_players = self.online_players.load(Ordering::Relaxed);
        HealthResponse {
            ok: true,
            protocol_version: PROTOCOL_VERSION,
            server_time_ms: now_ms(),
            active_rooms,
            online_players,
            allow_solo_start: self.config.allow_solo_start,
            tls: self.config.tls_enabled,
        }
    }

    pub fn create_room(
        &self,
        ip: IpAddr,
        profile: PlayerProfile,
        conn_id: u64,
        tx: ClientTx,
    ) -> Result<(RoomHandle, JoinedClient), ErrorCode> {
        if !self.rate_limiter.check_room_create(ip) {
            return Err(ErrorCode::RateLimited);
        }

        let mut map = self.rooms.write().map_err(|_| ErrorCode::InvalidState)?;
        let key = generate_room_key(|k| map.contains_key(k));

        let rooms_ref = Arc::clone(&self.rooms);
        let (handle, joined) = spawn_room(
            key.clone(),
            profile,
            conn_id,
            tx,
            Arc::clone(&self.config),
            Arc::clone(&self.online_players),
            move |closed_key| {
                if let Ok(mut guard) = rooms_ref.write() {
                    guard.remove(&closed_key);
                }
            },
        );
        map.insert(key, handle.clone());
        Ok((handle, joined))
    }

    pub async fn join_room(
        &self,
        raw_key: &str,
        profile: PlayerProfile,
        conn_id: u64,
        tx: ClientTx,
    ) -> Result<(RoomHandle, JoinedClient), ErrorCode> {
        let key = normalize_room_key(raw_key)?;
        let handle = {
            let map = self.rooms.read().map_err(|_| ErrorCode::RoomNotFound)?;
            map.get(&key).cloned().ok_or(ErrorCode::RoomNotFound)?
        };
        let (reply_tx, reply_rx) = oneshot::channel();
        handle
            .tx
            .send(RoomCmd::Join {
                profile,
                conn_id,
                tx,
                reply: reply_tx,
            })
            .map_err(|_| ErrorCode::RoomNotFound)?;
        let joined = reply_rx.await.map_err(|_| ErrorCode::RoomNotFound)??;
        Ok((handle, joined))
    }

    pub async fn reconnect(
        &self,
        raw_key: &str,
        session_token: String,
        conn_id: u64,
        tx: ClientTx,
    ) -> Result<(RoomHandle, JoinedClient), ErrorCode> {
        let key = normalize_room_key(raw_key)?;
        let handle = {
            let map = self.rooms.read().map_err(|_| ErrorCode::RoomNotFound)?;
            map.get(&key).cloned().ok_or(ErrorCode::RoomNotFound)?
        };
        let (reply_tx, reply_rx) = oneshot::channel();
        handle
            .tx
            .send(RoomCmd::Reconnect {
                session_token,
                conn_id,
                tx,
                reply: reply_tx,
            })
            .map_err(|_| ErrorCode::RoomNotFound)?;
        let joined = reply_rx.await.map_err(|_| ErrorCode::RoomNotFound)??;
        Ok((handle, joined))
    }

    pub fn shutdown_all(&self) {
        if let Ok(map) = self.rooms.read() {
            for handle in map.values() {
                let _ = handle.tx.send(RoomCmd::Shutdown);
            }
        }
    }
}

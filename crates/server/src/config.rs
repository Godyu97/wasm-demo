use std::{
    env,
    net::SocketAddr,
    path::{Path, PathBuf},
    time::Duration,
};

#[derive(Debug, Clone)]
pub struct RoomTimings {
    pub load_timeout: Duration,
    pub countdown_step: Duration,
    pub host_disconnect_timeout: Duration,
    pub reconnect_window: Duration,
    pub finish_grace: Duration,
    pub race_hard_cap: Duration,
    pub results_auto_return: Duration,
    pub empty_room_grace: Duration,
    pub idle_lobby_ttl: Duration,
    pub idle_results_ttl: Duration,
    pub no_input_coast_timeout: Duration,
    pub tick_interval: Duration,
}

impl Default for RoomTimings {
    fn default() -> Self {
        Self {
            load_timeout: Duration::from_secs(8),
            countdown_step: Duration::from_secs(1),
            host_disconnect_timeout: Duration::from_secs(10),
            reconnect_window: Duration::from_secs(30),
            finish_grace: Duration::from_secs(15),
            race_hard_cap: Duration::from_secs(600),
            results_auto_return: Duration::from_secs(20),
            empty_room_grace: Duration::from_secs(30),
            idle_lobby_ttl: Duration::from_secs(15 * 60),
            idle_results_ttl: Duration::from_secs(5 * 60),
            no_input_coast_timeout: Duration::from_millis(1500),
            tick_interval: Duration::from_nanos(8_333_333),
        }
    }
}

#[derive(Debug, Clone)]
pub struct RateLimits {
    pub max_conns_per_ip: usize,
    pub max_room_creates_per_min: usize,
    pub max_input_hz: usize,
    pub max_control_msgs_per_sec: usize,
    pub max_ws_frame_bytes: usize,
}

impl Default for RateLimits {
    fn default() -> Self {
        Self {
            max_conns_per_ip: 16,
            max_room_creates_per_min: 5,
            max_input_hz: 90,
            max_control_msgs_per_sec: 40,
            max_ws_frame_bytes: 1024,
        }
    }
}

#[derive(Debug, Clone)]
pub struct ServerConfig {
    pub bind_addr: SocketAddr,
    pub tls_enabled: bool,
    pub tls_cert_path: Option<PathBuf>,
    pub tls_key_path: Option<PathBuf>,
    pub allow_solo_start: bool,
    pub timings: RoomTimings,
    pub limits: RateLimits,
}

impl ServerConfig {
    pub fn from_env() -> Result<Self, String> {
        let bind_raw = env::var("BIND_ADDR").unwrap_or_else(|_| "[::]:3457".to_string());
        let bind_addr: SocketAddr = bind_raw
            .parse()
            .map_err(|e| format!("Invalid BIND_ADDR '{bind_raw}': {e}"))?;

        let tls_disabled = env_flag("TLS_DISABLED");
        let tls_enabled = !tls_disabled;
        let (tls_cert_path, tls_key_path) = if tls_enabled {
            let (c, k) = resolve_tls_paths()?;
            (Some(c), Some(k))
        } else {
            (None, None)
        };

        let allow_solo_start = env_flag("ALLOW_SOLO_START");

        let mut limits = RateLimits::default();
        if let Some(v) = env_usize("MAX_CONNS_PER_IP") {
            limits.max_conns_per_ip = v.max(1);
        }
        if let Some(v) = env_usize("MAX_ROOM_CREATES_PER_MIN") {
            limits.max_room_creates_per_min = v.max(1);
        }
        if let Some(v) = env_usize("MAX_INPUT_HZ") {
            limits.max_input_hz = v.max(1);
        }

        Ok(Self {
            bind_addr,
            tls_enabled,
            tls_cert_path,
            tls_key_path,
            allow_solo_start,
            timings: RoomTimings::default(),
            limits,
        })
    }

    pub fn for_tests() -> Self {
        Self {
            bind_addr: "127.0.0.1:0".parse().unwrap(),
            tls_enabled: false,
            tls_cert_path: None,
            tls_key_path: None,
            allow_solo_start: false,
            timings: RoomTimings::default(),
            limits: RateLimits::default(),
        }
    }
}

fn env_flag(name: &str) -> bool {
    match env::var(name) {
        Ok(v) => matches!(
            v.trim().to_ascii_lowercase().as_str(),
            "1" | "true" | "yes" | "on"
        ),
        Err(_) => false,
    }
}

fn env_usize(name: &str) -> Option<usize> {
    env::var(name).ok().and_then(|v| v.trim().parse().ok())
}

pub fn resolve_tls_paths() -> Result<(PathBuf, PathBuf), String> {
    if let (Ok(cert), Ok(key)) = (env::var("TLS_CERT_PATH"), env::var("TLS_KEY_PATH")) {
        let cert_p = PathBuf::from(cert);
        let key_p = PathBuf::from(key);
        if cert_p.is_file() && key_p.is_file() {
            return Ok((cert_p, key_p));
        }
        return Err(format!(
            "Configured TLS_CERT_PATH/TLS_KEY_PATH not found: {:?}, {:?}",
            cert_p, key_p
        ));
    }

    let mut candidates: Vec<(PathBuf, PathBuf)> = Vec::new();
    if let Ok(home) = env::var("HOME") {
        let dir = PathBuf::from(home).join("certs/fedora");
        candidates.push((dir.join("fedora.local.crt"), dir.join("fedora.local.key")));
    }
    candidates.push((
        PathBuf::from("/home/lihongyu/certs/fedora/fedora.local.crt"),
        PathBuf::from("/home/lihongyu/certs/fedora/fedora.local.key"),
    ));
    candidates.push((
        PathBuf::from("crates/server/certs/fedora.local.crt"),
        PathBuf::from("crates/server/certs/fedora.local.key"),
    ));
    candidates.push((
        PathBuf::from("certs/fedora.local.crt"),
        PathBuf::from("certs/fedora.local.key"),
    ));
    let manifest_certs = Path::new(env!("CARGO_MANIFEST_DIR")).join("certs");
    candidates.push((
        manifest_certs.join("fedora.local.crt"),
        manifest_certs.join("fedora.local.key"),
    ));

    for (cert, key) in candidates {
        if cert.is_file() && key.is_file() {
            return Ok((cert, key));
        }
    }

    Err(
        "TLS certificate/key not found. Run `pnpm gen:tls:moto` (or `scripts/gen-moto-tls.sh`), \
         or set TLS_CERT_PATH & TLS_KEY_PATH, or set TLS_DISABLED=1 for plain HTTP/WS."
            .to_string(),
    )
}

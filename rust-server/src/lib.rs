pub mod config;
pub mod manager;
pub mod protocol;
pub mod ratelimit;
pub mod room;
pub mod ws;

use axum_server::{Handle, tls_rustls::RustlsConfig};
use config::ServerConfig;
use manager::RoomManager;
use std::{
    future::Future,
    net::SocketAddr,
    path::Path,
    sync::Once,
    time::Duration,
};
use tokio::sync::oneshot;
use tracing::info;

static CRYPTO_INIT: Once = Once::new();

pub fn install_crypto_provider() {
    CRYPTO_INIT.call_once(|| {
        let _ = rustls::crypto::aws_lc_rs::default_provider().install_default();
    });
}

pub async fn load_tls_config(cert_path: &Path, key_path: &Path) -> Result<RustlsConfig, String> {
    install_crypto_provider();
    RustlsConfig::from_pem_file(cert_path, key_path)
        .await
        .map_err(|e| {
            format!(
                "Failed to load TLS cert/key ({:?}, {:?}): {e}",
                cert_path, key_path
            )
        })
}

pub struct RunningServer {
    pub local_addr: SocketAddr,
    pub manager: RoomManager,
    shutdown_tx: Option<oneshot::Sender<()>>,
    join: tokio::task::JoinHandle<Result<(), String>>,
}

impl RunningServer {
    pub async fn shutdown(mut self) -> Result<(), String> {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
        self.join
            .await
            .map_err(|e| format!("server task join error: {e}"))?
    }
}

pub async fn start_background(config: ServerConfig) -> Result<RunningServer, String> {
    install_crypto_provider();
    let manager = RoomManager::new(config.clone());
    let app = ws::build_router(manager.clone());
    let (shutdown_tx, shutdown_rx) = oneshot::channel::<()>();

    let handle = Handle::new();
    let handle_for_shutdown = handle.clone();
    let manager_for_shutdown = manager.clone();

    tokio::spawn(async move {
        let _ = shutdown_rx.await;
        manager_for_shutdown.shutdown_all();
        handle_for_shutdown.graceful_shutdown(Some(Duration::from_secs(3)));
    });

    let handle_for_addr = handle.clone();
    let bind_addr = config.bind_addr;

    let join = if config.tls_enabled {
        let cert = config
            .tls_cert_path
            .clone()
            .ok_or_else(|| "TLS enabled but tls_cert_path missing".to_string())?;
        let key = config
            .tls_key_path
            .clone()
            .ok_or_else(|| "TLS enabled but tls_key_path missing".to_string())?;
        let tls_cfg = load_tls_config(&cert, &key).await?;
        info!(%bind_addr, cert = %cert.display(), key = %key.display(), "starting MotoRush TLS server");
        tokio::spawn(async move {
            axum_server::bind_rustls(bind_addr, tls_cfg)
                .handle(handle)
                .serve(app.into_make_service_with_connect_info::<SocketAddr>())
                .await
                .map_err(|e| format!("TLS server error: {e}"))
        })
    } else {
        info!(%bind_addr, "starting MotoRush plain HTTP/WS server (TLS_DISABLED=1)");
        tokio::spawn(async move {
            axum_server::bind(bind_addr)
                .handle(handle)
                .serve(app.into_make_service_with_connect_info::<SocketAddr>())
                .await
                .map_err(|e| format!("HTTP server error: {e}"))
        })
    };

    let local_addr = handle_for_addr
        .listening()
        .await
        .ok_or_else(|| "Server failed to bind listener".to_string())?;

    Ok(RunningServer {
        local_addr,
        manager,
        shutdown_tx: Some(shutdown_tx),
        join,
    })
}

pub async fn serve_until<F>(config: ServerConfig, shutdown_signal: F) -> Result<(), String>
where
    F: Future<Output = ()> + Send + 'static,
{
    let running = start_background(config.clone()).await?;
    let scheme = if config.tls_enabled { "https" } else { "http" };
    let ws_scheme = if config.tls_enabled { "wss" } else { "ws" };
    info!(
        addr = %running.local_addr,
        health = format!("{scheme}://fedora.local:{}/health", running.local_addr.port()),
        ws = format!("{ws_scheme}://fedora.local:{}/ws", running.local_addr.port()),
        allow_solo_start = config.allow_solo_start,
        "MotoRush multiplayer server listening"
    );

    shutdown_signal.await;
    info!("shutdown signal received, draining rooms...");
    running.shutdown().await
}

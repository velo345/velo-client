//! What this crate needs from the Velo server (`social/StoreApi`, `TesterApi`, `NewsApi`, `LauncherSocial`).
//! The calls block. velo-net's `NetServer` implements [`Server`].

use serde_json::Value;
use std::path::Path;

/// `status` 0: the server wasn't reached.
#[derive(Debug, Clone)]
pub struct ServerError {
    pub status: u16,
    pub message: String,
}

impl ServerError {
    pub fn new(status: u16, message: impl Into<String>) -> Self {
        Self { status, message: message.into() }
    }
}

impl std::fmt::Display for ServerError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for ServerError {}

pub type ServerResult<T> = Result<T, ServerError>;

pub trait Server: Send + Sync {
    /// `LauncherSocial.baseUrl()`; None when the Velo Network is turned off in network.json.
    fn base_url(&self) -> Option<String>;
    /// `StoreApi.plusStatus()` (`GET /v1/plus/status`).
    fn plus_status(&self) -> ServerResult<Value>;
    /// `StoreApi.plusToken()`.
    fn plus_token(&self) -> ServerResult<Value>;
    /// `StoreApi.plusAddons()`.
    fn plus_addons(&self) -> ServerResult<Value>;
    /// `StoreApi.plusAddonJar(mc)`.
    fn plus_addon_jar(&self, mc: &str) -> ServerResult<Vec<u8>>;
    /// `TesterApi.builds()`: the "builds" array.
    fn tester_builds(&self) -> ServerResult<Vec<Value>>;
    /// `TesterApi.download`: through a `.part` file into `target`; `progress` gets 0..1.
    fn tester_download(&self, version: &str, name: &str, size: i64, target: &Path, progress: &dyn Fn(f64)) -> ServerResult<()>;
    /// `NewsApi.sendReport` (`POST /v1/reports`): the report's id.
    fn send_report(&self, report: &Value) -> ServerResult<String>;
    /// `LauncherSocial.gameEnded()`.
    fn game_ended(&self);
}

/// Nobody signed in to the Velo Network.
pub struct Offline;

fn signed_out<T>() -> ServerResult<T> {
    Err(ServerError::new(401, "Sign in to the Velo Network first"))
}

impl Server for Offline {
    fn base_url(&self) -> Option<String> {
        None
    }
    fn plus_status(&self) -> ServerResult<Value> {
        signed_out()
    }
    fn plus_token(&self) -> ServerResult<Value> {
        signed_out()
    }
    fn plus_addons(&self) -> ServerResult<Value> {
        signed_out()
    }
    fn plus_addon_jar(&self, _: &str) -> ServerResult<Vec<u8>> {
        signed_out()
    }
    fn tester_builds(&self) -> ServerResult<Vec<Value>> {
        signed_out()
    }
    fn tester_download(&self, _: &str, _: &str, _: i64, _: &Path, _: &dyn Fn(f64)) -> ServerResult<()> {
        signed_out()
    }
    fn send_report(&self, _: &Value) -> ServerResult<String> {
        signed_out()
    }
    fn game_ended(&self) {}
}

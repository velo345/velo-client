//! What the data layer needs from the parts living in other crates (`social/LauncherSocial`, `social/StoreApi`,
//! `launch/InstantPlay`, `social/SkinHeads`). The app sets one implementation at start-up; until then it behaves
//! like a launcher that isn't connected.

use crate::env::Env;
use crate::gson::Tree;
use serde_json::Value;
use std::sync::{Arc, RwLock};

pub const DEFAULT_SERVER_URL: &str = "https://api.velo-client.com";
/// The official server's old address - a saved `network.json` still naming it follows the move.
const LEGACY_SERVER_URLS: [&str; 2] = ["https://client.asteriasmp.net", "http://client.asteriasmp.net"];

pub trait Services: Send + Sync {
    /// `LauncherSocial.sessionToken()`: None until signed in and verified.
    fn session_token(&self) -> Option<String> {
        None
    }
    /// `StoreApi.owns` / `owned` / `balance` / `walletLoaded` / `isOwner`.
    fn owns(&self, _item_id: &str) -> bool {
        false
    }
    fn owned(&self) -> Vec<String> {
        Vec::new()
    }
    fn balance(&self) -> i32 {
        -1
    }
    fn wallet_loaded(&self) -> bool {
        false
    }
    fn is_owner(&self) -> bool {
        false
    }
    /// `StoreApi.buy`; the error is the message to show.
    fn buy(&self, _item_id: &str) -> Result<(), String> {
        Err("Not connected to the Velo server yet - try again in a moment".into())
    }
    /// `InstantPlay.release`: a hidden waiting game must let go of a profile before it's changed.
    fn release_instant_play(&self, _instance_id: &str) {}
    /// `SkinHeads.update` after a skin was uploaded to Mojang.
    fn skin_uploaded(&self, _uuid: &str, _png: &[u8]) {}
}

struct Offline;
impl Services for Offline {}

static SERVICES: RwLock<Option<Arc<dyn Services>>> = RwLock::new(None);

pub fn set(services: Arc<dyn Services>) {
    *SERVICES.write().unwrap_or_else(|e| e.into_inner()) = Some(services);
}

pub fn get() -> Arc<dyn Services> {
    SERVICES.read().unwrap_or_else(|e| e.into_inner()).clone().unwrap_or_else(|| Arc::new(Offline))
}

/// `LauncherSocial.baseUrl()`: None when the Velo Network is turned off in `network.json`.
/// `VELO_SERVER_URL` is the dev override (Java: `-Dvelo.serverUrl`).
pub fn base_url(env: &Env) -> Option<String> {
    if let Some(url) = std::env::var("VELO_SERVER_URL").ok().filter(|v| !v.trim().is_empty()) {
        return Some(url.trim_end_matches('/').to_string());
    }
    let config: Option<Value> =
        std::fs::read_to_string(env.config().join("network.json")).ok().and_then(|t| serde_json::from_str(&t).ok());
    if let Some(url) = config.as_ref().and_then(|j| j.text("serverUrl")) {
        let url = url.trim_matches(|c: char| c <= ' ');
        if url.is_empty() {
            return None;
        }
        let url = url.strip_suffix('/').unwrap_or(url);
        return Some(if LEGACY_SERVER_URLS.contains(&url) { DEFAULT_SERVER_URL.to_string() } else { url.to_string() });
    }
    Some(DEFAULT_SERVER_URL.to_string())
}

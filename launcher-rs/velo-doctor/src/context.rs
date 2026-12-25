//! What the Java Doctor reaches through static classes: the data folders, this PC, Modrinth, the Velo server, and the
//! two process-wide caches (`ClashResolver.CACHE`, `LearnedRules.rules`).

use crate::diagnosis::Fix;
use crate::learned_rules::RuleCache;
use crate::modrinth_source::{Live, Modrinth};
use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use velo_core::env::{Env, EnvRef};
use velo_core::memory::{self, Machine};

/// `LauncherSocial.baseUrl()` and `sessionToken()`.
#[derive(Clone, Debug, Default)]
pub struct Server {
    pub base_url: Option<String>,
    pub session_token: Option<String>,
}

const DEFAULT_SERVER_URL: &str = "https://api.velo-client.com";

/// `LauncherSocial.baseUrl`: `config/network.json`, else Velo's server; an empty address turns the network off.
pub fn base_url(env: &Env) -> Option<String> {
    let json = std::fs::read_to_string(env.config().join("network.json")).ok().and_then(|t| velo_core::modinfo::lenient_json(&t));
    let Some(url) = json.as_ref().and_then(|j| j.get("serverUrl")).and_then(crate::java::primitive_string) else {
        return Some(DEFAULT_SERVER_URL.into());
    };
    let url = crate::java::trim(&url);
    if url.is_empty() {
        return None;
    }
    let url = url.strip_suffix('/').unwrap_or(url);
    let legacy = ["https://client.asteriasmp.net", "http://client.asteriasmp.net"];
    Some(if legacy.contains(&url) { DEFAULT_SERVER_URL.into() } else { url.into() })
}

#[derive(Clone)]
pub struct Context {
    pub env: EnvRef,
    /// Asked each time: free memory changes.
    pub machine: Arc<dyn Fn() -> Machine + Send + Sync>,
    pub modrinth: Arc<dyn Modrinth>,
    /// The Velo server and the signed-in launcher's session token (from `velo_core::services`); without one nothing
    /// is ever sent.
    pub server: Arc<dyn Fn() -> Server + Send + Sync>,
    pub(crate) clashes: Arc<Mutex<HashMap<String, Vec<Fix>>>>,
    pub(crate) rules: Arc<Mutex<RuleCache>>,
}

impl Context {
    pub fn new(env: EnvRef) -> Context {
        let for_server = env.clone();
        Context {
            env,
            machine: Arc::new(memory::machine),
            modrinth: Arc::new(Live),
            // the token used to be left None here, so no learned fix ever reached the server from the native launcher
            server: Arc::new(move || Server {
                base_url: base_url(&for_server),
                session_token: velo_core::services::get().session_token(),
            }),
            clashes: Default::default(),
            rules: Default::default(),
        }
    }
}

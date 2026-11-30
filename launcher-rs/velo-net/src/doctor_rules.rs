//! The server half of `doctor/LearnedRules`: the approved rules (cached in `cache/doctor-rules.json`) and sending a
//! candidate. Matching the rules against a crash belongs to the doctor.

use crate::core::Core;
use crate::http::{Body, Client, Redirect, Request};
use crate::json::compact;
use serde_json::{json, Value};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use velo_core::log;

const REFRESH_MS: i64 = 6 * 3_600_000;

#[derive(Default)]
struct State {
    rules: Option<Value>,
    fetched_at: i64,
}

pub struct LearnedRules {
    core: Arc<Core>,
    client: Client,
    state: Mutex<State>,
}

impl LearnedRules {
    pub fn new(core: Arc<Core>) -> Arc<LearnedRules> {
        Arc::new(LearnedRules { core, client: Client::secs(8, Redirect::Never), state: Mutex::default() })
    }

    fn cache_file(&self) -> PathBuf {
        self.core.env.root.join("cache").join("doctor-rules.json")
    }

    /// The approved rules (an array): from the cache at once, refreshed in the background.
    pub fn rules(self: &Arc<Self>) -> Value {
        let mut state = self.state.lock().unwrap_or_else(|e| e.into_inner());
        if state.rules.is_none() {
            let file = self.cache_file();
            let cached = std::fs::read_to_string(&file).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(Value::is_array);
            if cached.is_some() {
                state.fetched_at = std::fs::metadata(&file)
                    .and_then(|m| m.modified())
                    .ok()
                    .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
                    .map_or(0, |d| d.as_millis() as i64);
            }
            state.rules = Some(cached.unwrap_or_else(|| json!([])));
        }
        if crate::auth::session::now_millis() - state.fetched_at > REFRESH_MS {
            state.fetched_at = crate::auth::session::now_millis();
            let this = Arc::clone(self);
            std::thread::spawn(move || this.refresh());
        }
        state.rules.clone().unwrap_or_else(|| json!([]))
    }

    pub fn refresh(&self) {
        let Some(base) = self.core.base_url() else { return };
        let result = (|| -> Result<(), String> {
            let request = Request::get(format!("{base}/v1/doctor/rules")).timeout_secs(15);
            let response = self.client.send(request).map_err(|e| e.message)?;
            if response.status != 200 {
                return Ok(());
            }
            let answer: Value = serde_json::from_str(&response.text().map_err(|e| e.message)?).map_err(|e| e.to_string())?;
            let fresh = answer.get("rules").filter(|r| r.is_array()).cloned().ok_or("no rules in the answer")?;
            self.state.lock().unwrap_or_else(|e| e.into_inner()).rules = Some(fresh.clone());
            let file = self.cache_file();
            std::fs::create_dir_all(self.core.env.root.join("cache")).map_err(|e| e.to_string())?;
            std::fs::write(file, compact(&fresh)).map_err(|e| e.to_string())
        })();
        if let Err(e) = result {
            log::info(format!("Doctor rules: {e}"));
        }
    }

    /// Sends what the player changed that made a crash go away (in the background; signed in only).
    pub fn submit(self: &Arc<Self>, candidate: Value) {
        let (Some(base), Some(token)) = (self.core.base_url(), self.core.session_token()) else { return };
        let this = Arc::clone(self);
        std::thread::spawn(move || {
            let request = Request::post(format!("{base}/v1/doctor/learned"), Body::Bytes(compact(&candidate).into_bytes()))
                .timeout_secs(15)
                .header("Authorization", format!("Bearer {token}"))
                .header("Content-Type", "application/json");
            match this.client.send(request) {
                Ok(response) => {
                    let _ = response.bytes();
                }
                Err(e) => log::info(format!("Doctor learned fix not sent: {e}")),
            }
        });
    }
}

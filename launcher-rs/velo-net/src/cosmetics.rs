//! The server calls screen code makes inline in Java: `LauncherApp` / `DiscoverView` (a partner reward's cosmetic
//! and its picture) and `ui/glass/PartyLobby.look`.

use crate::core::Core;
use crate::http::{Client, HttpError, Redirect, Request};
use crate::json::object;
use serde_json::{json, Value};
use std::sync::Arc;

pub struct Cosmetics {
    core: Arc<Core>,
    /// `HttpClient.newHttpClient()`: no timeouts, no redirects.
    plain: Client,
    lobby: Client,
}

impl Cosmetics {
    pub fn new(core: Arc<Core>) -> Cosmetics {
        Cosmetics { core, plain: Client::new(None, Redirect::Never), lobby: Client::secs(6, Redirect::Never) }
    }

    fn body(&self, url: String) -> Result<Vec<u8>, HttpError> {
        self.plain.send(Request::get(url))?.bytes()
    }

    fn json(&self, url: String) -> Result<Value, String> {
        let bytes = self.body(url).map_err(|e| e.message)?;
        serde_json::from_slice::<Value>(&bytes).ok().filter(Value::is_object).ok_or_else(|| "not a JSON object".into())
    }

    /// `GET /v1/cosmetics/item?id=` with the id URL-encoded (`LauncherApp`'s reward preview). Blocking.
    pub fn item(&self, item_id: &str) -> Result<Value, String> {
        let base = self.core.base_url().ok_or("server turned off")?;
        self.json(format!("{base}/v1/cosmetics/item?id={}", velo_core::modrinth::encode(item_id)))
    }

    /// The same with the id as it is (`DiscoverView`'s reward line).
    pub fn item_unencoded(&self, item_id: &str) -> Result<Value, String> {
        let base = self.core.base_url().ok_or("server turned off")?;
        self.json(format!("{base}/v1/cosmetics/item?id={item_id}"))
    }

    /// `GET /v1/cosmetics/file/<sha>`.
    pub fn file(&self, sha: &str) -> Result<Vec<u8>, String> {
        let base = self.core.base_url().ok_or("server turned off")?;
        self.body(format!("{base}/v1/cosmetics/file/{sha}")).map_err(|e| e.message)
    }

    /// What `uuid` wears right now (cloak, wings, aura), or None.
    pub fn of(&self, uuid: &str) -> Option<Value> {
        let base = self.core.base_url()?;
        let body = object([("uuids", json!([uuid])), ("includeOnline", true.into())]);
        let request = Request::get(format!("{base}/v1/cosmetics/of")).timeout_secs(8).json(&body);
        let response = self.lobby.send(request).ok()?;
        if response.status != 200 {
            return None;
        }
        let answer: Value = serde_json::from_str(&response.text().ok()?).ok()?;
        answer.get("users")?.as_array()?.first().filter(|u| u.is_object()).cloned()
    }
}

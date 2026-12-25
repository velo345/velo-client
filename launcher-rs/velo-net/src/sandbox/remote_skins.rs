//! `sandbox/RemoteSkins`: party members' skins for Velo World co-op, once per player.

use crate::http::{Client, Redirect, Request};
use crate::json;
use base64::Engine;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

#[derive(Clone)]
pub struct RemoteSkin {
    pub png: Arc<Vec<u8>>,
    pub slim: bool,
}

pub struct RemoteSkins {
    client: Client,
    cache: Mutex<HashMap<String, RemoteSkin>>,
}

impl Default for RemoteSkins {
    fn default() -> Self {
        Self { client: Client::secs(8, Redirect::Normal), cache: Mutex::default() }
    }
}

impl RemoteSkins {
    /// None: default skin or offline. Blocking.
    pub fn fetch(&self, uuid: &str) -> Option<RemoteSkin> {
        let id = uuid.replace('-', "");
        if let Some(cached) = self.cache.lock().unwrap_or_else(|e| e.into_inner()).get(&id) {
            return Some(cached.clone());
        }
        let url = format!("https://sessionserver.mojang.com/session/minecraft/profile/{id}");
        let response = self.client.send(Request::get(url).timeout_secs(10)).ok()?;
        if response.status != 200 {
            return None;
        }
        let profile: Value = serde_json::from_str(&response.text().ok()?).ok()?;
        for property in profile.get("properties")?.as_array()? {
            if json::str_of(property, "name")? != "textures" {
                continue;
            }
            let decoded = base64::engine::general_purpose::STANDARD.decode(json::str_of(property, "value")?).ok()?;
            let textures: Value = serde_json::from_slice(&decoded).ok()?;
            let skin = textures.get("textures")?.get("SKIN")?.clone();
            let slim = match skin.get("metadata") {
                Some(m) => json::str_of(m, "model")? == "slim",
                None => false,
            };
            let url = json::str_of(&skin, "url")?.replace("http://", "https://");
            let png = self.client.send(Request::get(url).timeout_secs(15)).ok()?.bytes().ok()?;
            let out = RemoteSkin { png: Arc::new(png), slim };
            self.cache.lock().unwrap_or_else(|e| e.into_inner()).insert(id, out.clone());
            return Some(out);
        }
        None
    }
}

//! `social/SkinHeads`: any player's skin PNG from Mojang's session server, cached in `cache/heads/` (shared with the game).

use crate::core::Core;
use crate::http::{Client, Redirect, Request};
use crate::json;
use crate::promise::Promise;
use base64::Engine;
use serde_json::Value;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime};

const TTL: Duration = Duration::from_secs(6 * 60 * 60);
const CACHE_SIZE: usize = 300;

pub type Skin = Option<Arc<Vec<u8>>>;
type Listener = Arc<dyn Fn(&str) + Send + Sync>;

pub struct SkinHeads {
    core: Arc<Core>,
    client: Client,
    /// Least recently used first.
    cache: Mutex<Vec<(String, Promise<Skin>)>>,
    listeners: Mutex<Vec<Listener>>,
}

fn key_of(uuid: &str) -> String {
    uuid.replace('-', "").to_lowercase()
}

impl SkinHeads {
    pub fn new(core: Arc<Core>) -> Arc<SkinHeads> {
        Arc::new(SkinHeads { core, client: Client::secs(8, Redirect::Never), cache: Mutex::default(), listeners: Mutex::default() })
    }

    /// Called on the UI thread with the (dashless) uuid whose skin just changed.
    pub fn on_change(&self, listener: impl Fn(&str) + Send + Sync + 'static) {
        self.listeners.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
    }

    fn file(&self, key: &str) -> PathBuf {
        self.core.env.root.join("cache").join("heads").join(format!("{key}.png"))
    }

    fn put(&self, key: &str, value: Promise<Skin>) {
        let mut cache = self.cache.lock().unwrap_or_else(|e| e.into_inner());
        cache.retain(|(k, _)| k != key);
        cache.push((key.to_string(), value));
        if cache.len() > CACHE_SIZE {
            cache.remove(0);
        }
    }

    /// `LauncherCaches.trimAll` for this cache.
    pub fn trim(&self) {
        self.cache.lock().unwrap_or_else(|e| e.into_inner()).clear();
    }

    fn fire(self: &Arc<Self>, key: String) {
        let this = Arc::clone(self);
        self.core.run_later(move || {
            let listeners: Vec<Listener> = this.listeners.lock().unwrap_or_else(|e| e.into_inner()).clone();
            for listener in listeners {
                listener(&key);
            }
        });
    }

    /// A skin known to be current (your own, fresh from the profile API or just uploaded) replaces the cached one.
    pub fn update(self: &Arc<Self>, uuid: &str, png: &[u8]) {
        let key = key_of(uuid);
        let file = self.file(&key);
        if std::fs::read(&file).is_ok_and(|old| old == png) {
            if let Ok(f) = std::fs::File::options().write(true).open(&file) {
                if f.set_modified(SystemTime::now()).is_ok() {
                    return;
                }
            }
        } else if let Some(parent) = file.parent() {
            let _ = std::fs::create_dir_all(parent).and_then(|_| std::fs::write(&file, png));
        }
        self.put(&key, Promise::completed(Some(Arc::new(png.to_vec()))));
        self.fire(key);
    }

    pub fn skin(self: &Arc<Self>, uuid: &str) -> Promise<Skin> {
        let key = key_of(uuid);
        let promise = {
            let mut cache = self.cache.lock().unwrap_or_else(|e| e.into_inner());
            if let Some(i) = cache.iter().position(|(k, _)| *k == key) {
                let entry = cache.remove(i);
                let found = entry.1.clone();
                cache.push(entry);
                return found;
            }
            let promise = Promise::pending();
            cache.push((key.clone(), promise.clone()));
            if cache.len() > CACHE_SIZE {
                cache.remove(0);
            }
            promise
        };
        let (this, result) = (Arc::clone(self), promise.clone());
        std::thread::spawn(move || result.complete(this.load(&key, false).map(Arc::new)));
        promise
    }

    /// Re-reads a skin from the public session server, skipping the disk cache; fires `on_change` if it differs. Blocking.
    pub fn refresh(self: &Arc<Self>, uuid: &str) {
        let key = key_of(uuid);
        let before = std::fs::read(self.file(&key)).ok();
        let Some(now) = self.load(&key, true) else { return };
        if before.as_deref() != Some(now.as_slice()) {
            self.put(&key, Promise::completed(Some(Arc::new(now))));
            self.fire(key);
        }
    }

    fn load(&self, uuid: &str, fresh: bool) -> Option<Vec<u8>> {
        let file = self.file(uuid);
        let attempt = (|| -> Result<Option<Vec<u8>>, Box<dyn std::error::Error>> {
            if !fresh && file.exists() {
                let age = std::fs::metadata(&file)?.modified()?.elapsed().unwrap_or_default();
                if age < TTL {
                    return Ok(Some(std::fs::read(&file)?));
                }
            }
            let url = format!("https://sessionserver.mojang.com/session/minecraft/profile/{uuid}");
            let profile = self.client.send(Request::get(url).timeout_secs(10))?;
            if profile.status != 200 {
                return Ok(std::fs::read(&file).ok());
            }
            let value: Value = serde_json::from_str(&profile.text()?)?;
            let encoded = value["properties"][0].get("value").and_then(json::as_string).ok_or("no textures property")?;
            let decoded = base64::engine::general_purpose::STANDARD.decode(encoded)?;
            let textures: Value = serde_json::from_slice(&decoded)?;
            let Some(textures) = textures.get("textures") else { return Ok(None) };
            let Some(skin) = textures.get("SKIN") else { return Ok(None) };
            let url = skin.get("url").and_then(json::as_string).ok_or("skin without url")?.replace("http://", "https://");
            let png = self.client.send(Request::get(url).timeout_secs(10))?;
            if png.status != 200 {
                return Ok(None);
            }
            let bytes = png.bytes()?;
            std::fs::create_dir_all(file.parent().ok_or("no folder")?)?;
            std::fs::write(&file, &bytes)?;
            Ok(Some(bytes))
        })();
        match attempt {
            Ok(result) => result,
            Err(_) => std::fs::read(&file).ok(),
        }
    }
}

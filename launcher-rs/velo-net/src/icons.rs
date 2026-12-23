//! The network half of `ui/RemoteIconLoader`: the bytes of a remote project icon (decoding is the screen's job).

use crate::http::{Client, Redirect, Request};

pub struct RemoteIcons {
    client: Client,
    /// `RemoteIconLoader.CACHE`: the last 250 icons shown (least recently used first), so a project's icon is fetched once
    /// however often a list draws it.
    cache: std::sync::Mutex<Vec<(String, Vec<u8>)>>,
}

const CACHE_SIZE: usize = 250;

impl Default for RemoteIcons {
    fn default() -> Self {
        Self { client: Client::secs(10, Redirect::Never), cache: std::sync::Mutex::default() }
    }
}

impl RemoteIcons {
    /// The bytes if this icon was fetched before. Never blocks on the network.
    pub fn cached(&self, url: &str) -> Option<Vec<u8>> {
        let cache = self.cache.lock().unwrap_or_else(|e| e.into_inner());
        cache.iter().find(|(u, _)| u == url).map(|(_, bytes)| bytes.clone())
    }

    /// None for a blank URL or any failure (the caller falls back to its generic logo). Blocking.
    pub fn fetch(&self, url: &str) -> Option<Vec<u8>> {
        if url.trim().is_empty() {
            return None;
        }
        {
            let mut cache = self.cache.lock().unwrap_or_else(|e| e.into_inner());
            if let Some(at) = cache.iter().position(|(u, _)| u == url) {
                let hit = cache.remove(at);
                let bytes = hit.1.clone();
                cache.push(hit);
                return Some(bytes);
            }
        }
        let response = self.client.send(Request::get(url).timeout_secs(15)).ok()?;
        if response.status >= 400 {
            return None;
        }
        let bytes = response.bytes().ok()?;
        let mut cache = self.cache.lock().unwrap_or_else(|e| e.into_inner());
        cache.retain(|(u, _)| u != url);
        cache.push((url.to_string(), bytes.clone()));
        if cache.len() > CACHE_SIZE {
            cache.remove(0);
        }
        Some(bytes)
    }
}

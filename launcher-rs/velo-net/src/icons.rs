//! The network half of `ui/RemoteIconLoader`: the bytes of a remote project icon (decoding is the screen's job).

use crate::http::{Client, Redirect, Request};

pub struct RemoteIcons {
    client: Client,
}

impl Default for RemoteIcons {
    fn default() -> Self {
        Self { client: Client::secs(10, Redirect::Never) }
    }
}

impl RemoteIcons {
    /// None for a blank URL or any failure (the caller falls back to its generic logo). Blocking.
    pub fn fetch(&self, url: &str) -> Option<Vec<u8>> {
        if url.trim().is_empty() {
            return None;
        }
        let response = self.client.send(Request::get(url).timeout_secs(15)).ok()?;
        if response.status >= 400 {
            return None;
        }
        response.bytes().ok()
    }
}

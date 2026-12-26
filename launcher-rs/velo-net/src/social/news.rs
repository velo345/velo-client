//! `social/NewsApi`: news posts, polls, bug reports. Calls block. Feed kept in `cache/news.json`, images by id.

use super::demo;
use crate::core::Core;
use crate::http::{Body, Client, Redirect, Request};
use crate::json::{self, compact, object};
use serde_json::{json, Value};
use std::fmt;
use std::path::PathBuf;
use std::sync::Arc;
use velo_core::modrinth::encode;

#[derive(Clone, Debug)]
pub struct NewsError {
    pub status: i32,
    pub message: String,
}

impl NewsError {
    fn new(status: i32, message: impl Into<String>) -> Self {
        Self { status, message: message.into() }
    }

    fn unreachable() -> Self {
        Self::new(0, "Couldn't reach the Velo server")
    }
}

impl fmt::Display for NewsError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for NewsError {}

pub struct NewsApi {
    core: Arc<Core>,
    client: Client,
}

/// `[0-9a-f]{32}\.(png|jpg)`.
fn is_image_id(id: &str) -> bool {
    let Some((hash, extension)) = id.split_once('.') else { return false };
    hash.len() == 32 && hash.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b)) && matches!(extension, "png" | "jpg")
}

fn array(answer: &Value, key: &str) -> Result<Value, NewsError> {
    answer.get(key).filter(|v| v.is_array()).cloned().ok_or_else(NewsError::unreachable)
}

impl NewsApi {
    pub fn new(core: Arc<Core>) -> NewsApi {
        NewsApi { core, client: Client::secs(10, Redirect::Normal) }
    }

    /// Dev only: the screenshot tour shows sample posts.
    fn demo_mode(&self) -> bool {
        self.core.props.launcher_tour && !self.core.props.tour_real_news
    }

    fn cache_dir(&self) -> PathBuf {
        self.core.env.root.join("cache")
    }

    fn demo_feed() -> Value {
        serde_json::from_str(demo::NEWS_FEED).unwrap_or(Value::Null)
    }

    /// Fresh feed (cached to disk); the cached copy when offline.
    pub fn feed(&self) -> Result<Value, NewsError> {
        if self.demo_mode() {
            return Ok(Self::demo_feed());
        }
        match self.request("/v1/news").and_then(|r| self.send(r)) {
            Ok(feed) => {
                // best effort
                let _ = std::fs::create_dir_all(self.cache_dir())
                    .and_then(|_| std::fs::write(self.cache_dir().join("news.json"), compact(&feed)));
                Ok(feed)
            }
            Err(e) => self.cached_feed().ok_or(e),
        }
    }

    /// The last feed seen, without a network call.
    pub fn cached_feed(&self) -> Option<Value> {
        if self.demo_mode() {
            return Some(Self::demo_feed());
        }
        let text = std::fs::read_to_string(self.cache_dir().join("news.json")).ok()?;
        serde_json::from_str::<Value>(&text).ok().filter(Value::is_object)
    }

    pub fn vote(&self, poll_id: &str, options: &[i32]) -> Result<Value, NewsError> {
        self.post("/v1/news/vote", object([("pollId", poll_id.into()), ("options", json!(options))]))
    }

    /// Image bytes for an id (ids are content hashes, so cached for good).
    pub fn image(&self, id: &str) -> Option<Vec<u8>> {
        if !is_image_id(id) {
            return None;
        }
        let file = self.cache_dir().join("news-images").join(id);
        if file.exists() {
            return std::fs::read(file).ok();
        }
        if self.demo_mode() {
            return None;
        }
        let base = self.core.base_url()?;
        let response = self.client.send(Request::get(format!("{base}/v1/news/image/{id}")).timeout_secs(30)).ok()?;
        if response.status != 200 {
            return None;
        }
        let bytes = response.bytes().ok()?;
        std::fs::create_dir_all(file.parent()?).ok()?;
        std::fs::write(&file, &bytes).ok()?;
        Some(bytes)
    }

    // ---- Owner ----

    pub fn upload_image(&self, bytes: &[u8]) -> Result<String, NewsError> {
        let mut request = self.request("/v1/admin/news/image")?.header("Content-Type", "application/octet-stream").timeout_secs(60);
        request.method = "POST";
        request.body = Body::Bytes(bytes.to_vec());
        let result = self.send(request)?;
        let id = json::str_of(&result, "id").ok_or_else(NewsError::unreachable)?;
        let dir = self.cache_dir().join("news-images");
        let file = dir.join(&id);
        // re-downloaded when needed
        if std::fs::create_dir_all(&dir).is_ok() && !file.exists() {
            let _ = std::fs::write(file, bytes);
        }
        Ok(id)
    }

    pub fn save_post(&self, post: Value) -> Result<Value, NewsError> {
        self.post("/v1/admin/news/post", post)
    }

    pub fn delete_post(&self, id: &str) -> Result<(), NewsError> {
        self.post("/v1/admin/news/post/delete", object([("id", id.into())])).map(|_| ())
    }

    pub fn save_poll(&self, poll: Value) -> Result<Value, NewsError> {
        self.post("/v1/admin/news/poll", poll)
    }

    pub fn delete_poll(&self, id: &str) -> Result<(), NewsError> {
        self.post("/v1/admin/news/poll/delete", object([("id", id.into())])).map(|_| ())
    }

    pub fn reports(&self) -> Result<Value, NewsError> {
        array(&self.send(self.request("/v1/admin/reports")?)?, "reports")
    }

    pub fn report(&self, id: &str) -> Result<Value, NewsError> {
        self.send(self.request(&format!("/v1/admin/reports/get?id={}", encode(id)))?)
    }

    pub fn report_status(&self, id: &str, status: &str) -> Result<(), NewsError> {
        self.post("/v1/admin/reports/status", object([("id", id.into()), ("status", status.into())])).map(|_| ())
    }

    pub fn delete_report(&self, id: &str) -> Result<(), NewsError> {
        self.post("/v1/admin/reports/delete", object([("id", id.into())])).map(|_| ())
    }

    // ---- Bug reports (anyone) ----

    /// Your own reports, newest first.
    pub fn my_reports(&self) -> Result<Value, NewsError> {
        array(&self.send(self.request("/v1/reports/mine")?)?, "reports")
    }

    /// The team's questions about your reports.
    pub fn report_questions(&self) -> Result<Value, NewsError> {
        array(&self.send(self.request("/v1/reports/questions")?)?, "questions")
    }

    /// Answers a question; returns the updated list.
    pub fn reply_to_report(&self, id: &str, text: &str) -> Result<Value, NewsError> {
        array(&self.post("/v1/reports/reply", object([("id", id.into()), ("text", text.into())]))?, "questions")
    }

    pub fn mark_report_read(&self, id: &str) -> Result<(), NewsError> {
        self.post("/v1/reports/read", object([("id", id.into())])).map(|_| ())
    }

    /// Returns the report's id. Every report goes through here, so this is where all of it is scrubbed.
    pub fn send_report(&self, report: &Value) -> Result<String, NewsError> {
        let request = self.request("/v1/reports")?.timeout_secs(60).json(&velo_system::scrub::scrub_json(report));
        json::str_of(&self.send(request)?, "id").ok_or_else(NewsError::unreachable)
    }

    // ---- HTTP ----

    fn post(&self, path: &str, body: Value) -> Result<Value, NewsError> {
        self.send(self.request(path)?.json(&body))
    }

    fn request(&self, path: &str) -> Result<Request, NewsError> {
        let base = self.core.base_url().ok_or_else(|| NewsError::new(0, "The Velo server is turned off in the launcher settings"))?;
        let mut request = Request::get(format!("{base}{path}")).header("Accept", "application/json").timeout_secs(20);
        if let Some(token) = self.core.session_token() {
            request = request.header("Authorization", format!("Bearer {token}"));
        }
        Ok(request)
    }

    fn send(&self, request: Request) -> Result<Value, NewsError> {
        let response = self.client.send(request).map_err(|_| NewsError::unreachable())?;
        let status = response.status;
        let body = response.text().map_err(|_| NewsError::unreachable())?;
        let parsed = serde_json::from_str::<Value>(&body).ok().filter(Value::is_object);
        if status / 100 != 2 {
            let message = parsed.and_then(|p| json::str_of(&p, "error")).unwrap_or_else(|| format!("Request failed (HTTP {status})"));
            return Err(NewsError::new(status.into(), message));
        }
        parsed.ok_or_else(NewsError::unreachable)
    }
}

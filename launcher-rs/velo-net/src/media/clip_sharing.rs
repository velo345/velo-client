//! `media/ClipSharing`: Clips Pro share links from the launcher.

use super::clip_tools::{self, Shared};
use crate::core::Core;
use crate::http::{Client, Redirect};
use crate::json::{self, compact};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::Arc;

pub type Progress = Arc<dyn Fn(String) + Send + Sync>;

pub struct ClipSharing {
    core: Arc<Core>,
    client: Arc<Client>,
}

/// The link of an earlier share that's still online.
pub fn shared_url(meta: Option<&Value>) -> Option<String> {
    let meta = meta?;
    let url = meta.get("shareUrl")?;
    let expires = json::long_of(meta, "shareExpires").unwrap_or(0);
    if expires > 0 && expires < crate::auth::session::now_millis() {
        None
    } else {
        json::as_string(url)
    }
}

impl ClipSharing {
    pub fn new(core: Arc<Core>) -> ClipSharing {
        ClipSharing { core, client: Arc::new(Client::secs(15, Redirect::Never)) }
    }

    /// `ClipPlayerView.ffmpeg`.
    pub fn ffmpeg(&self) -> Option<PathBuf> {
        clip_tools::find_ffmpeg(&self.core.env.root.join("tools").join("ffmpeg"))
    }

    /// Shares `clip`; `from`/`to` in seconds (negative = all of it). `progress` and `done` run on the UI thread; a
    /// failure arrives as a progress message with `done(None)`.
    pub fn share(
        &self,
        clip: PathBuf,
        meta: Option<Value>,
        from: f64,
        to: f64,
        progress: Progress,
        done: impl FnOnce(Option<Shared>) + Send + 'static,
    ) {
        let (core, client, ffmpeg) = (Arc::clone(&self.core), Arc::clone(&self.client), self.core.env.root.join("tools").join("ffmpeg"));
        let _ = std::thread::Builder::new().name("velo-clip-share".into()).spawn(move || {
            let say = |text: String| {
                let progress = Arc::clone(&progress);
                core.run_later(move || progress(text));
            };
            let dir = clip.parent().unwrap_or(Path::new(".")).join(".share");
            let name = clip.file_name().unwrap_or_default().to_string_lossy().into_owned();
            let base = name.strip_suffix(".mp4").unwrap_or(&name).to_string();
            let part = dir.join(format!("{base}.part.mp4"));
            let small = dir.join(format!("{base}.share.mp4"));
            let trimmed = from >= 0.0 && to > from;
            let shared = (|| -> Result<Shared, String> {
                let (Some(token), Some(server)) = (core.session_token(), core.base_url()) else {
                    return Err("Sign in to the Velo Network first (Friends, top right)".into());
                };
                let ffmpeg = clip_tools::find_ffmpeg(&ffmpeg)
                    .ok_or("FFmpeg isn't ready yet - open the clip once so the launcher can get it")?;
                let io = |e: std::io::Error| e.to_string();
                std::fs::create_dir_all(&dir).map_err(io)?;
                let mut source = clip.clone();
                let mut seconds = meta.as_ref().and_then(|m| m.get("seconds")).and_then(json::as_double).unwrap_or(0.0);
                if trimmed {
                    say("Cutting the trimmed part...".into());
                    clip_tools::trim(&ffmpeg, &clip, &part, from, to).map_err(io)?;
                    source = part.clone();
                    seconds = to - from;
                }
                let keep = if seconds > clip_tools::SHARE_MAX_SECONDS { clip_tools::SHARE_MAX_SECONDS } else { 0.0 };
                say(if keep > 0.0 { "Compressing the last 2 minutes..." } else { "Compressing..." }.into());
                let threads = (std::thread::available_parallelism().map_or(2, |n| n.get()) / 2).max(1);
                clip_tools::compress_for_sharing(&ffmpeg, &source, &small, keep, threads).map_err(io)?;
                say(format!("Uploading {:.1} MB...", std::fs::metadata(&small).map_err(io)?.len() as f64 / 1024.0 / 1024.0));
                let query = share_query(meta.as_ref(), if keep > 0.0 { keep } else { seconds });
                let thumbnail = clip.with_file_name(format!("{base}.jpg"));
                let shared = clip_tools::upload(&client, &server, &token, &small, Some(&thumbnail), &query).map_err(io)?;
                if !trimmed {
                    remember(&clip, &base, &shared);
                }
                Ok(shared)
            })();
            let shared = shared.map_err(|e| say(format!("Couldn't share: {e}"))).ok();
            let _ = std::fs::remove_file(&part);
            let _ = std::fs::remove_file(&small);
            core.run_later(move || done(shared));
        });
    }
}

/// The upload's query parameters.
pub fn share_query(meta: Option<&Value>, seconds: f64) -> Vec<(String, String)> {
    let mut query = vec![("seconds".to_string(), json::java_double(seconds))];
    for key in ["width", "height", "fps", "trigger"] {
        if let Some(value) = meta.and_then(|m| m.get(key)).and_then(json::as_string) {
            query.push((key.to_string(), value));
        }
    }
    query
}

/// Keeps the link in the clip's sidecar, so sharing the whole clip again reuses it.
pub fn remember(clip: &Path, base: &str, shared: &Shared) {
    let sidecar = clip.with_file_name(format!("{base}.json"));
    let mut meta = if sidecar.exists() {
        match std::fs::read_to_string(&sidecar).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(Value::is_object) {
            Some(meta) => meta,
            None => return,
        }
    } else {
        json!({})
    };
    meta["shareUrl"] = shared.url.clone().into();
    if shared.expires_at > 0 {
        meta["shareExpires"] = shared.expires_at.into();
    }
    // only means sharing again uploads again
    let _ = std::fs::write(sidecar, compact(&meta));
}

//! `media/ClipSharing`: share links from the launcher - the clip (or its trimmed part) is compressed on this PC,
//! uploaded with your Velo session and the link kept in the clip's sidecar.

use super::clip_tools::{self, Shared};
use crate::env::EnvRef;
use crate::gson::{self, Tree};
use crate::{files, services};
use anyhow::{bail, Result};
use serde_json::Value;
use std::path::{Path, PathBuf};

/// The link of an earlier share that's still online, or None.
pub fn shared_url(meta: Option<&Value>) -> Option<String> {
    let meta = meta?;
    let url = meta.text("shareUrl")?;
    let expires = meta.long("shareExpires").unwrap_or(0);
    (!(expires > 0 && expires < files::now_millis())).then_some(url)
}

/// Shares `clip`; `from` / `to` in seconds (negative = all of it). Runs on its own thread: `progress` and `done`
/// are called from there (the UI hands them to its own thread). `done` gets None on failure, with the reason
/// already sent to `progress`.
pub fn share(
    env: EnvRef,
    clip: PathBuf,
    meta: Option<Value>,
    from: f64,
    to: f64,
    progress: impl Fn(String) + Send + 'static,
    done: impl FnOnce(Option<Shared>) + Send + 'static,
) {
    let _ = std::thread::Builder::new().name("velo-clip-share".into()).spawn(move || {
        let parent = clip.parent().map(Path::to_path_buf).unwrap_or_default();
        let dir = parent.join(".share");
        let name = files::name(&clip);
        let base = name.strip_suffix(".mp4").unwrap_or(&name).to_string();
        let part = dir.join(format!("{base}.part.mp4"));
        let small = dir.join(format!("{base}.share.mp4"));
        let trimmed = from >= 0.0 && to > from;
        let run = || -> Result<Shared> {
            let (Some(token), Some(server)) = (services::get().session_token(), services::base_url(&env)) else {
                bail!("Sign in to the Velo Network first (Friends, top right)");
            };
            let Some(ffmpeg) = clip_tools::find_ffmpeg(&clip_tools::tools_dir(&env)) else {
                bail!("FFmpeg isn't ready yet - open the clip once so the launcher can get it");
            };
            std::fs::create_dir_all(&dir)?;
            let mut source = clip.clone();
            let mut seconds = meta.as_ref().and_then(|m| m.double("seconds")).unwrap_or(0.0);
            if trimmed {
                progress("Cutting the trimmed part...".into());
                clip_tools::trim(&ffmpeg, &clip, &part, from, to)?;
                source = part.clone();
                seconds = to - from;
            }
            let keep = if seconds > clip_tools::SHARE_MAX_SECONDS { clip_tools::SHARE_MAX_SECONDS } else { 0.0 };
            progress(if keep > 0.0 { "Compressing the last 2 minutes..." } else { "Compressing..." }.into());
            let threads = std::thread::available_parallelism().map_or(1, |n| n.get() / 2).max(1);
            clip_tools::compress_for_sharing(&ffmpeg, &source, &small, keep, threads)?;
            let megabytes = std::fs::metadata(&small)?.len() as f64 / 1024.0 / 1024.0;
            progress(format!("Uploading {} MB...", files::java_fixed(megabytes, 1)));
            let mut query = vec![("seconds".to_string(), gson::java_double(if keep > 0.0 { keep } else { seconds }))];
            for key in ["width", "height", "fps", "trigger"] {
                if let Some(value) = meta.as_ref().and_then(|m| m.text(key)) {
                    query.push((key.to_string(), value));
                }
            }
            let shared = clip_tools::upload(&server, &token, &small, &parent.join(format!("{base}.jpg")), &query)?;
            if !trimmed {
                remember(&parent.join(format!("{base}.json")), &shared);
            }
            Ok(shared)
        };
        let result = run();
        if let Err(e) = &result {
            progress(format!("Couldn't share: {e}"));
        }
        // cleared next time if this fails
        let _ = files::delete_if_exists(&part);
        let _ = files::delete_if_exists(&small);
        done(result.ok());
    });
}

fn remember(sidecar: &Path, shared: &Shared) {
    let run = || -> Result<()> {
        let mut meta = if sidecar.exists() {
            serde_json::from_str::<Value>(&std::fs::read_to_string(sidecar)?)?
        } else {
            Value::Object(Default::default())
        };
        anyhow::ensure!(meta.is_object(), "not an object");
        meta["shareUrl"] = shared.url.clone().into();
        if shared.expires_at > 0 {
            meta["shareExpires"] = shared.expires_at.into();
        }
        std::fs::write(sidecar, gson::compact(&meta)?)?;
        Ok(())
    };
    // failing only means sharing again uploads again
    let _ = run();
}

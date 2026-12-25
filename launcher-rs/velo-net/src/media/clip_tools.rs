//! The requests of the mod's `clips/core/ClipTools` (share upload and report), sent as Java sends them. The FFmpeg
//! work itself is `velo_core::media::clip_tools` (re-exported here).

use crate::http::{Body, Client, HttpError, Request};
use crate::json::compact;
use serde_json::Value;
use std::io;
use std::path::Path;

pub use velo_core::media::clip_tools::{
    compress_for_sharing, download_ffmpeg, find_ffmpeg, has_encoder, probe, share_id, thumbnail, tools_dir, trim, Info, Shared,
    DEFAULT_RETENTION_DAYS, SHARE_MAX_SECONDS,
};

/// A string field of a small flat JSON answer.
fn field(body: &str, key: &str) -> Option<String> {
    serde_json::from_str::<Value>(body).ok()?.get(key)?.as_str().map(str::to_string)
}

fn error_of(body: &str, status: u16) -> io::Error {
    io::Error::other(field(body, "error").unwrap_or_else(|| format!("HTTP {status}")))
}

fn net(e: HttpError) -> io::Error {
    io::Error::other(e)
}

/// `POST /v1/clips/upload` (Velo+ only), then the thumbnail. `meta` is the query, in order.
pub fn upload(
    http: &Client,
    base_url: &str,
    token: &str,
    mp4: &Path,
    thumbnail: Option<&Path>,
    meta: &[(String, String)],
) -> io::Result<Shared> {
    let mut query = String::new();
    for (key, value) in meta {
        query.push(if query.is_empty() { '?' } else { '&' });
        query.push_str(key);
        query.push('=');
        query.push_str(&velo_core::modrinth::encode(value));
    }
    let bearer = format!("Bearer {token}");
    let request = Request::post(format!("{base_url}/v1/clips/upload{query}"), Body::File(mp4.to_path_buf()))
        .timeout_secs(15 * 60)
        .header("Authorization", bearer.clone())
        .header("Content-Type", "video/mp4");
    let response = http.send(request).map_err(net)?;
    let status = response.status;
    let body = response.text().map_err(net)?;
    if status / 100 != 2 {
        return Err(error_of(&body, status));
    }
    let id = field(&body, "id").unwrap_or_default();
    let url = field(&body, "url").unwrap_or_default();
    let expires_at = serde_json::from_str::<Value>(&body).ok().and_then(|v| v.get("expiresAt")?.as_i64()).unwrap_or(0);
    if let Some(thumbnail) = thumbnail.filter(|t| std::fs::metadata(t).is_ok_and(|m| m.len() < 1024 * 1024)) {
        let request = Request::post(format!("{base_url}/v1/clips/thumb?id={id}"), Body::File(thumbnail.to_path_buf()))
            .timeout_secs(60)
            .header("Authorization", bearer)
            .header("Content-Type", "image/jpeg");
        // a clip without a thumbnail still plays
        if let Ok(answer) = http.send(request) {
            let _ = answer.bytes();
        }
    }
    Ok(Shared { id, url, expires_at })
}

/// Reports someone else's shared clip.
pub fn report(http: &Client, base_url: &str, token: Option<&str>, clip_id: &str, category: &str, reason: Option<&str>) -> io::Result<()> {
    let body = crate::json::object([("id", clip_id.into()), ("category", category.into()), ("reason", reason.unwrap_or("").into())]);
    let mut request = Request::post(format!("{base_url}/v1/clips/report"), Body::Bytes(compact(&body).into_bytes()))
        .timeout_secs(20)
        .header("Content-Type", "application/json");
    if let Some(token) = token {
        request = request.header("Authorization", format!("Bearer {token}"));
    }
    let response = http.send(request).map_err(net)?;
    let status = response.status;
    let text = response.text().map_err(net)?;
    if status / 100 != 2 {
        return Err(error_of(&text, status));
    }
    Ok(())
}

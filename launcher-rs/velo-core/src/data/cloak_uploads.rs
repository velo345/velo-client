//! The Locker's cloak tabs on the Velo server (`server/CloakRoutes`): your uploads with their review state
//! ("My Uploads") and the Community gallery. Blocking calls - run them off the UI thread.
//!
//! Your own cloaks are matched to their server record by the SHA-256 of the bundle's `texture.png` / `frames.gif`
//! (the server keeps it as `source`; it re-encodes PNGs). A Community cloak you wear is a library bundle whose
//! `sourceItemId` is its `custom:<hash>`: the game publishes that as is, so everyone sees it.

use super::cape_library::{self, CapeEntry};
use crate::env::Env;
use crate::gson::Tree;
use crate::{download, files, modrinth, services};
use anyhow::{anyhow, bail, Result};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

pub const COMMUNITY_PREFIX: &str = "custom:";

#[derive(Clone, Debug, PartialEq)]
pub struct Upload {
    pub hash: String,
    pub source: Option<String>,
    pub name: String,
    pub animated: bool,
    /// "pending" | "approved" | "rejected"
    pub status: String,
    pub reason: Option<String>,
    pub shared: bool,
    pub worn: i64,
}

impl Upload {
    pub fn approved(&self) -> bool {
        self.status == "approved"
    }
    pub fn rejected(&self) -> bool {
        self.status == "rejected"
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Community {
    pub hash: String,
    pub cape_id: String,
    pub name: String,
    pub animated: bool,
    pub uploader: String,
    pub worn: i64,
}

/// A Community cloak in the library.
pub fn is_community(entry: &CapeEntry) -> bool {
    cape_library::source_item_id(entry).is_some_and(|s| s.starts_with(COMMUNITY_PREFIX))
}

/// Your own picture (not bought, not from Community).
pub fn is_own(entry: &CapeEntry) -> bool {
    cape_library::source_item_id(entry).is_none()
}

fn base(env: &Env) -> Result<String> {
    services::base_url(env).ok_or_else(|| anyhow!("Velo Network is turned off in the launcher settings"))
}

fn token() -> Result<String> {
    services::get().session_token().ok_or_else(|| anyhow!("Sign in to Velo Network first"))
}

fn json_answer(mut response: ureq::http::Response<ureq::Body>) -> Result<Value> {
    let status = response.status().as_u16();
    let text = response.body_mut().with_config().limit(4 * 1024 * 1024).read_to_string()?;
    let parsed: Value = if text.trim().is_empty() { json!({}) } else { serde_json::from_str(&text).unwrap_or(json!({})) };
    if status / 100 != 2 {
        bail!(parsed.text("error").unwrap_or_else(|| format!("Request failed (HTTP {status})")));
    }
    Ok(parsed)
}

fn post(env: &Env, path: &str, body: Value) -> Result<Value> {
    let response = download::agent(Duration::from_secs(20))
        .post(&format!("{}{path}", base(env)?))
        .header("Authorization", format!("Bearer {}", token()?))
        .header("Content-Type", "application/json")
        .send(body.to_string().as_str())?;
    json_answer(response)
}

fn upload_of(o: &Value) -> Option<Upload> {
    Some(Upload {
        hash: o.text("hash")?,
        source: o.text("source"),
        name: o.text("name").unwrap_or_default(),
        animated: o.get("animated").and_then(Value::as_bool).unwrap_or(false),
        status: o.text("status").unwrap_or_else(|| "pending".into()),
        reason: o.text("reason"),
        shared: o.get("shared").and_then(Value::as_bool).unwrap_or(false),
        worn: o.get("worn").and_then(Value::as_i64).unwrap_or(0),
    })
}

/// Your uploads, newest first.
pub fn mine(env: &Env) -> Result<Vec<Upload>> {
    let response = download::agent(Duration::from_secs(20))
        .get(&format!("{}/v1/cloaks/mine", base(env)?))
        .header("Authorization", format!("Bearer {}", token()?))
        .call()?;
    let answer = json_answer(response)?;
    Ok(answer.get("uploads").and_then(Value::as_array).map(|a| a.iter().filter_map(upload_of).collect()).unwrap_or_default())
}

/// Sends one of your own cloaks to your uploads (it waits for review before Community can show it).
pub fn upload(env: &Env, entry: &CapeEntry, shared: bool) -> Result<Upload> {
    let bytes = if entry.animated { cape_library::gif_bytes(entry)? } else { cape_library::texture_bytes(entry)? };
    let url = format!(
        "{}/v1/cape/upload?library=1&shared={}&name={}",
        base(env)?,
        if shared { 1 } else { 0 },
        modrinth::encode(&entry.name)
    );
    let response = download::agent(Duration::from_secs(90))
        .post(&url)
        .header("Authorization", format!("Bearer {}", token()?))
        .header("Content-Type", if entry.animated { "image/gif" } else { "image/png" })
        .send(&bytes[..])?;
    upload_of(&json_answer(response)?).ok_or_else(|| anyhow!("The server sent no upload back"))
}

pub fn rename(env: &Env, hash: &str, name: &str) -> Result<()> {
    post(env, "/v1/cloaks/rename", json!({ "hash": hash, "name": name })).map(|_| ())
}

pub fn set_shared(env: &Env, hash: &str, shared: bool) -> Result<()> {
    post(env, "/v1/cloaks/share", json!({ "hash": hash, "shared": shared })).map(|_| ())
}

pub fn delete(env: &Env, hash: &str) -> Result<()> {
    post(env, "/v1/cloaks/delete", json!({ "hash": hash })).map(|_| ())
}

pub fn report(env: &Env, hash: &str, reason: &str) -> Result<()> {
    post(env, "/v1/cloaks/report", json!({ "hash": hash, "reason": reason })).map(|_| ())
}

/// A page of Community: approved + shared uploads, `sort` "new" or "popular", searched by name or uploader.
pub fn community(env: &Env, sort: &str, query: &str) -> Result<Vec<Community>> {
    let mut url = format!("{}/v1/cloaks/community?limit=96&sort={}", base(env)?, modrinth::encode(sort));
    if !query.trim().is_empty() {
        url.push_str(&format!("&q={}", modrinth::encode(query.trim())));
    }
    let answer = json_answer(download::agent(Duration::from_secs(20)).get(&url).call()?)?;
    let list = answer.get("cloaks").and_then(Value::as_array).cloned().unwrap_or_default();
    Ok(list
        .iter()
        .filter_map(|o| {
            Some(Community {
                hash: o.text("hash")?,
                cape_id: o.text("capeId")?,
                name: o.text("name").unwrap_or_default(),
                animated: o.get("animated").and_then(Value::as_bool).unwrap_or(false),
                uploader: o.text("uploader").unwrap_or_default(),
                worn: o.get("worn").and_then(Value::as_i64).unwrap_or(0),
            })
        })
        .collect())
}

fn thumb_dir(env: &Env) -> PathBuf {
    env.root.join("cache").join("cloak-thumbs")
}

/// The server's small front still of a cloak (PNG), cached on disk - content-addressed, it never changes.
pub fn thumbnail(env: &Env, hash: &str) -> Result<Vec<u8>> {
    if hash.len() != 64 || !hash.bytes().all(|b| b.is_ascii_hexdigit()) {
        bail!("bad hash");
    }
    let file = thumb_dir(env).join(format!("{hash}.png"));
    if let Ok(bytes) = std::fs::read(&file) {
        return Ok(bytes);
    }
    let mut response = download::agent(Duration::from_secs(20)).get(&format!("{}/v1/cape/thumb/{hash}", base(env)?)).call()?;
    if response.status().as_u16() / 100 != 2 {
        bail!("No still for that cloak");
    }
    let bytes = response.body_mut().with_config().limit(2 * 1024 * 1024).read_to_vec()?;
    let _ = std::fs::create_dir_all(thumb_dir(env));
    let _ = files::write_in(&file, &bytes);
    Ok(bytes)
}

/// The library bundle of a Community cloak you already have.
pub fn bundle_of(env: &Env, cloak: &Community) -> Option<CapeEntry> {
    cape_library::list_all(env).into_iter().find(|c| cape_library::source_item_id(c).as_deref() == Some(cloak.cape_id.as_str()))
}

/// Downloads a Community cloak into the library once (worn by reference: its bundle's sourceItemId is `custom:<hash>`).
pub fn fetch_community(env: &Env, cloak: &Community) -> Result<CapeEntry> {
    if let Some(have) = bundle_of(env, cloak) {
        return Ok(have);
    }
    let mut response = download::agent(Duration::from_secs(90)).get(&format!("{}/v1/cape/{}", base(env)?, cloak.hash)).call()?;
    match response.status().as_u16() {
        200..=299 => {}
        404 => bail!("That cloak isn't available any more"),
        status => bail!("Download failed (HTTP {status})"),
    }
    let bytes = response.body_mut().with_config().limit(20 * 1024 * 1024).read_to_vec()?;
    cape_library::import_community(env, &cloak.name, &bytes, cloak.animated, &cloak.cape_id)
}

/// SHA-256 of a bundle's art, remembered per bundle file (its art never changes; a rename rewrites only meta).
pub fn local_sha(entry: &CapeEntry) -> Option<String> {
    static CACHE: OnceLock<Mutex<HashMap<PathBuf, String>>> = OnceLock::new();
    let cache = CACHE.get_or_init(Default::default);
    if let Some(known) = cache.lock().unwrap_or_else(|e| e.into_inner()).get(&entry.bundle_file) {
        return Some(known.clone());
    }
    let bytes = if entry.animated { cape_library::gif_bytes(entry).ok()? } else { cape_library::texture_bytes(entry).ok()? };
    let sha: String = Sha256::digest(&bytes).iter().map(|b| format!("{b:02x}")).collect();
    cache.lock().unwrap_or_else(|e| e.into_inner()).insert(entry.bundle_file.clone(), sha.clone());
    Some(sha)
}

/// The server record of one of your own cloaks in `uploads`.
pub fn status_of<'a>(entry: &CapeEntry, uploads: &'a [Upload]) -> Option<&'a Upload> {
    let sha = local_sha(entry)?;
    uploads.iter().find(|u| u.hash == sha || u.source.as_deref() == Some(sha.as_str()))
}

/// Loads your uploads and sends the own cloaks the server doesn't have yet (animated ones only with Velo+); renamed
/// ones get their new name. Returns the fresh list.
pub fn sync(env: &Env, plus: bool, shared: bool) -> Result<Vec<Upload>> {
    static TRIED: OnceLock<Mutex<std::collections::HashSet<String>>> = OnceLock::new();
    // one try per picture (and per new name) a session: a refused upload isn't sent on every Locker refresh
    let first_try = |key: String| TRIED.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner()).insert(key);
    let mut uploads = mine(env)?;
    let mut changed = false;
    for entry in cape_library::list_all(env).iter().filter(|e| is_own(e)) {
        let Some(sha) = local_sha(entry) else { continue };
        match status_of(entry, &uploads).cloned() {
            None if (!entry.animated || plus) && first_try(sha) => {
                if upload(env, entry, shared).is_ok() {
                    changed = true;
                }
            }
            Some(known) if known.name != entry.name && first_try(format!("{}:{}", known.hash, entry.name)) => {
                if rename(env, &known.hash, &entry.name).is_ok() {
                    changed = true;
                }
            }
            _ => {}
        }
    }
    if changed {
        uploads = mine(env)?;
    }
    Ok(uploads)
}

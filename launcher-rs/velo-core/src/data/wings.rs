//! `data/WingsCatalog`: the 3D wings (bundled, updated and extended by the server's cosmetics catalog), the
//! downloaded art in `cache/cosmetics/files/`, and which pair is worn how (`cosmetics-wings.json`).

use crate::data::velo_paths;
use crate::download;
use crate::env::Env;
use crate::files::{self, read_object, Listeners};
use crate::gson::{self, Tree};
use crate::services;
use indexmap::IndexMap;
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;

pub const ITEM_PREFIX: &str = "wings_";

/// 1x1 transparent PNG.
pub const PLACEHOLDER_PNG: [u8; 70] = [
    137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, 196, 137, 0, 0, 0, 13, 73, 68, 65, 84, 120, 156, 99, 96, 96, 96, 96, 0, 0, 0, 5, 0, 1, 165, 246, 69, 64, 0, 0, 0, 0, 73, 69, 78, 68, 174, 66, 96, 130,
];

/// `collection` is a `Collection` id, `accent` the pair's colour ("#rrggbb"). `bundled`: the art ships with the
/// launcher, else `files` (mesh / texture / preview -> sha256) is downloaded.
#[derive(Clone, Debug, PartialEq)]
pub struct WingType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub style: String,
    pub scale: f32,
    pub offset_y: f32,
    pub price: i32,
    pub collection: String,
    pub accent: String,
    pub glow: bool,
    pub bundled: bool,
    pub in_store: bool,
    pub available_until: Option<i64>,
    pub files: IndexMap<String, String>,
}

impl WingType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }
}

/// A themed drop of wings, newest first.
#[derive(Clone, Debug, PartialEq)]
pub struct Collection {
    pub id: String,
    pub name: String,
    pub tag: String,
    pub description: String,
}

/// How a pair is worn: the same fields (and ranges) the game uses.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Settings {
    pub scale: f32,
    pub offset_y: f32,
    pub offset_z: f32,
    pub spread: f32,
    pub flap_speed: f32,
    pub flap_strength: f32,
    /// A colour code for recolourable pairs (0 = its own).
    pub color: i32,
}

impl Default for Settings {
    fn default() -> Self {
        Self { scale: 1.0, offset_y: 0.0, offset_z: 0.0, spread: 6.0, flap_speed: 1.0, flap_strength: 1.0, color: 0 }
    }
}

impl Settings {
    pub fn with_color(self, color: i32) -> Self {
        Self { color, ..self }
    }
}

#[derive(Default)]
struct State {
    /// The data folder this was loaded for.
    root: Option<PathBuf>,
    bundled: Vec<WingType>,
    bundled_collections: Vec<Collection>,
    server: Option<Arc<Value>>,
    built: Option<(Arc<Vec<WingType>>, Arc<Vec<Collection>>)>,
}

static STATE: Mutex<Option<State>> = Mutex::new(None);

/// A path of the Java jar (`/net/veloclient/launcher/...`) in the launcher's resource folder.
pub fn resource(env: &Env, jar_path: &str) -> PathBuf {
    env.resources.join(jar_path.trim_start_matches('/').strip_prefix("net/veloclient/launcher/").unwrap_or(jar_path))
}

fn parse_collection(o: &Value) -> Option<Collection> {
    Some(Collection {
        id: o.text("id")?,
        name: o.text("name")?,
        tag: o.str_or("tag", "COLLECTION"),
        description: o.str_or("description", ""),
    })
}

fn bundled_array(env: &Env, name: &str) -> Vec<Value> {
    std::fs::read_to_string(env.resources.join("wings").join(name))
        .ok()
        .and_then(|t| serde_json::from_str(&t).ok())
        .unwrap_or_default()
}

fn with_state<R>(env: &Env, f: impl FnOnce(&mut State) -> R) -> R {
    let mut guard = STATE.lock().unwrap_or_else(|e| e.into_inner());
    let state = guard.get_or_insert_with(State::default);
    if state.root.as_ref() != Some(&env.root) {
        *state = State { root: Some(env.root.clone()), ..Default::default() };
        // one bad entry means none of that file, as in Java
        state.bundled_collections =
            bundled_array(env, "collections.json").iter().map(parse_collection).collect::<Option<_>>().unwrap_or_default();
        state.bundled = bundled_array(env, "wings.json")
            .iter()
            .map(|o| {
                Some(WingType {
                    id: o.text("id")?,
                    name: o.text("name")?,
                    description: o.str_or("description", ""),
                    style: o.str_or("style", "feathered"),
                    scale: o.double("scale").map_or(0.9, |v| v as f32),
                    offset_y: o.double("offsetY").map_or(0.0, |v| v as f32),
                    price: o.int("price").unwrap_or(2500),
                    collection: o.str_or("collection", ""),
                    accent: o.str_or("accent", "#ff4d4d"),
                    glow: false,
                    bundled: true,
                    in_store: true,
                    available_until: None,
                    files: IndexMap::new(),
                })
            })
            .collect::<Option<_>>()
            .unwrap_or_default();
        // the last catalog the server sent, until a fresh one arrives
        state.server = std::fs::read_to_string(cache_dir(env).join("launcher-catalog.json"))
            .ok()
            .and_then(|t| serde_json::from_str::<Value>(&t).ok())
            .filter(Value::is_object)
            .map(Arc::new);
    }
    f(state)
}

/// Fetches the server's catalog and downloads the art it needs. Blocking. True if anything changed.
pub fn refresh(env: &Env) -> bool {
    with_state(env, |_| ());
    let Some(base) = services::base_url(env) else {
        return false;
    };
    let run = || -> anyhow::Result<bool> {
        let mut request = download::agent(Duration::from_secs(20)).get(format!("{base}/v1/cosmetics/catalog"));
        if let Some(token) = services::get().session_token() {
            request = request.header("Authorization", format!("Bearer {token}"));
        }
        let mut response = request.call()?;
        if response.status().as_u16() != 200 {
            return Ok(false);
        }
        let body = response.body_mut().with_config().limit(64 * 1024 * 1024).read_to_string()?;
        let json: Value = serde_json::from_str(&body)?;
        anyhow::ensure!(json.is_object(), "not an object");
        let changed = with_state(env, |s| s.server.as_deref() != Some(&json));
        std::fs::create_dir_all(cache_dir(env))?;
        std::fs::write(cache_dir(env).join("launcher-catalog.json"), &body)?;
        with_state(env, |s| {
            s.server = Some(Arc::new(json));
            s.built = None;
        });
        for kind in all(env).iter().filter(|t| !t.bundled) {
            for sha in kind.files.values() {
                file(env, Some(sha));
            }
        }
        // server-only capes' art too - the small card when there is one
        for cape in server_items(env, "cape") {
            let files = cape.get("files");
            if let Some(sha) = files.and_then(|f| f.text("card")).or_else(|| files.and_then(|f| f.text("gif"))) {
                file(env, Some(&sha));
            }
        }
        Ok(changed)
    };
    run().unwrap_or(false)
}

fn build(env: &Env) -> (Arc<Vec<WingType>>, Arc<Vec<Collection>>) {
    with_state(env, |state| {
        if let Some(built) = &state.built {
            return built.clone();
        }
        let mut merged: IndexMap<String, WingType> = IndexMap::new();
        let server = state.server.clone();
        for t in &state.bundled {
            let mut t = t.clone();
            if server.is_some() {
                t.in_store = false;
                t.available_until = None;
            }
            merged.insert(t.id.clone(), t);
        }
        let mut cols = state.bundled_collections.clone();
        if let Some(s) = &server {
            for o in s.array("items").into_iter().flatten() {
                let full = o.str_or("id", "");
                let Some(id) = full.strip_prefix(ITEM_PREFIX).filter(|_| o.str_or("type", "") == "wings") else {
                    continue;
                };
                let base = merged.get(id).cloned();
                let base = base.as_ref();
                let files: IndexMap<String, String> = o
                    .object("files")
                    .into_iter()
                    .flatten()
                    .filter_map(|(k, v)| Some((k.clone(), gson::as_text(v)?)))
                    .collect();
                let kind = WingType {
                    id: id.to_string(),
                    name: o.str_or("name", id),
                    description: o.str_or("description", ""),
                    style: o.str_or("style", base.map_or("feathered", |b| &b.style)),
                    scale: o.double("scale").map_or_else(|| base.map_or(0.9, |b| b.scale), |v| v as f32),
                    offset_y: o.double("offsetY").map_or_else(|| base.map_or(0.0, |b| b.offset_y), |v| v as f32),
                    price: o.int("price").filter(|p| *p > 0).unwrap_or_else(|| base.map_or(0, |b| b.price)),
                    collection: o.str_or("collection", ""),
                    accent: o.str_or("accent", base.map_or("#ff4d4d", |b| &b.accent)),
                    glow: o.flag("glow"),
                    bundled: base.is_some_and(|b| b.bundled),
                    in_store: o.flag("inStore"),
                    available_until: o.long("availableUntil"),
                    files,
                };
                merged.insert(id.to_string(), kind);
            }
            if let Some(list) = s.array("collections").filter(|l| !l.is_empty()) {
                cols = list.iter().filter_map(parse_collection).collect();
            }
        }
        let rank = |w: &WingType| cols.iter().position(|c| c.id == w.collection).unwrap_or(cols.len());
        let mut out: Vec<WingType> = merged.into_values().collect();
        out.sort_by(|a, b| rank(a).cmp(&rank(b)).then_with(|| a.name.encode_utf16().cmp(b.name.encode_utf16())));
        let built = (Arc::new(out), Arc::new(cols));
        state.built = Some(built.clone());
        built
    })
}

/// Whether a server catalog (fresh or cached) is known.
pub fn server_loaded(env: &Env) -> bool {
    with_state(env, |s| s.server.is_some())
}

/// The server catalog's raw items of one type ("aura", "cape"...), empty before it loaded.
pub fn server_items(env: &Env, kind: &str) -> Vec<Value> {
    let Some(server) = with_state(env, |s| s.server.clone()) else {
        return Vec::new();
    };
    // hidden items (taken out of the Store by the owner) only show on whoever owns them
    server
        .array("items")
        .into_iter()
        .flatten()
        .filter(|o| o.str_or("type", "") == kind)
        .filter(|o| o.str_or("status", "") != "hidden" || o.text("id").is_some_and(|id| crate::data::store_items::owns(&id)))
        .cloned()
        .collect()
}

/// The `files.<file>` hash of the server item `id` of `kind`, without copying the catalog (a Store grid asks once per card).
pub fn server_item_file(env: &Env, kind: &str, id: &str, file: &str) -> Option<String> {
    with_state(env, |s| {
        s.server.as_ref()?.array("items")?.iter().filter(|o| o.str_or("type", "") == kind && o.text("id").as_deref() == Some(id)).find_map(|o| o.get("files").and_then(|f| f.text(file)))
    })
}

/// Every pair the launcher knows (bundled, for sale, or owned).
pub fn all(env: &Env) -> Arc<Vec<WingType>> {
    build(env).0
}

/// What the Store sells right now.
pub fn for_sale(env: &Env) -> Vec<WingType> {
    all(env).iter().filter(|w| w.in_store).cloned().collect()
}

/// Collections with something for sale, newest first.
pub fn collections(env: &Env) -> Vec<Collection> {
    let sale = for_sale(env);
    build(env).1.iter().filter(|c| sale.iter().any(|w| w.collection == c.id)).cloned().collect()
}

/// The server's featured collection, else the newest one with something for sale.
pub fn featured(env: &Env) -> Option<Collection> {
    let pick = with_state(env, |s| s.server.as_ref().and_then(|s| s.text("featured")));
    let list = collections(env);
    list.iter().find(|c| Some(&c.id) == pick.as_ref()).or_else(|| list.first()).cloned()
}

pub fn collection(env: &Env, id: &str) -> Option<Collection> {
    build(env).1.iter().find(|c| c.id == id).cloned()
}

/// The pairs for sale in one collection.
pub fn in_collection(env: &Env, collection_id: &str) -> Vec<WingType> {
    for_sale(env).into_iter().filter(|w| w.collection == collection_id).collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<WingType> {
    all(env).iter().find(|w| w.id == id).cloned()
}

// ---- Art ----

fn cache_dir(env: &Env) -> PathBuf {
    env.root.join("cache").join("cosmetics")
}

fn is_sha256(sha: &str) -> bool {
    sha.len() == 64 && sha.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

fn sha256_hex(bytes: &[u8]) -> String {
    Sha256::digest(bytes).iter().map(|b| format!("{b:02x}")).collect()
}

/// A watermarked stand-in (`<sha>.preview`) is asked for again after this long (the item may be yours by then).
const PREVIEW_SECS: u64 = 300;

/// The cached file for a hash, downloading it first if needed (blocking); None if that fails. Cosmetic art comes from
/// `/v1/assets/file` with the session: the server sends it whole when you own the item (or someone online wears it),
/// else a small watermarked picture (`X-Velo-Preview`), kept as `<sha>.preview` - the game shares this cache and reads it
/// the same way. Older servers without that route answer 404: then the public `/v1/cosmetics/file`.
pub fn file(env: &Env, sha: Option<&str>) -> Option<PathBuf> {
    fetch(env, sha, false)
}

/// [`file`], but the watermarked stand-in of an item you don't own counts too (pictures only: the Store's art).
pub fn file_or_preview(env: &Env, sha: Option<&str>) -> Option<PathBuf> {
    fetch(env, sha, true)
}

fn fetch(env: &Env, sha: Option<&str>, allow_preview: bool) -> Option<PathBuf> {
    let sha = sha.filter(|s| is_sha256(s))?;
    let path = cache_dir(env).join("files").join(sha);
    if path.exists() {
        return Some(path);
    }
    let preview = cache_dir(env).join("files").join(format!("{sha}.preview"));
    let fresh_preview = std::fs::metadata(&preview)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.elapsed().ok())
        .is_some_and(|age| age.as_secs() < PREVIEW_SECS);
    if fresh_preview {
        return allow_preview.then_some(preview);
    }
    let base = services::base_url(env)?;
    let token = services::get().session_token();
    let fetch = |url: String| -> anyhow::Result<(u16, bool, Vec<u8>)> {
        let mut request = download::agent(Duration::from_secs(60)).get(url);
        if let Some(token) = &token {
            request = request.header("Authorization", format!("Bearer {token}"));
        }
        let mut response = request.call()?;
        let status = response.status().as_u16();
        let low_res = response.headers().contains_key("X-Velo-Preview");
        let bytes = if status == 200 { response.body_mut().with_config().limit(256 * 1024 * 1024).read_to_vec()? } else { Vec::new() };
        Ok((status, low_res, bytes))
    };
    let run = || -> anyhow::Result<PathBuf> {
        let (mut status, mut low_res, mut bytes) = fetch(format!("{base}/v1/assets/file/{sha}"))?;
        if status == 404 {
            (status, _, bytes) = fetch(format!("{base}/v1/cosmetics/file/{sha}"))?;
            low_res = false; // the old route never sends a stand-in
        }
        anyhow::ensure!(status == 200, "not there (HTTP {status})");
        anyhow::ensure!(low_res || sha256_hex(&bytes) == sha, "wrong checksum");
        let target = if low_res { &preview } else { &path };
        let parent = target.parent().unwrap_or(Path::new("."));
        std::fs::create_dir_all(parent)?;
        let temp = parent.join(format!("dl{}.tmp", files::uuid()));
        std::fs::write(&temp, bytes)?;
        std::fs::rename(&temp, target)?;
        if !low_res {
            let _ = std::fs::remove_file(&preview);
        }
        Ok(target.clone())
    };
    let got = run().ok().or_else(|| preview.exists().then(|| preview.clone())); // an old stand-in beats nothing (offline)
    got.filter(|p| allow_preview || *p == path)
}

/// A pair's art by its bundled path - `<id>.vmesh`, `textures/<id>.png` or `textures/<id>_preview.png` - from the
/// launcher's resources, or the downloaded server file. None if it isn't available.
pub fn open(env: &Env, path: &str) -> Option<Vec<u8>> {
    if let Ok(bytes) = std::fs::read(env.resources.join("wings").join(path)) {
        return Some(bytes);
    }
    let name = path.rsplit('/').next().unwrap_or(path);
    let (role, id) = if let Some(id) = name.strip_suffix(".vmesh") {
        ("mesh", id)
    } else if let Some(id) = name.strip_suffix("_preview.png") {
        ("preview", id)
    } else {
        ("texture", name.strip_suffix(".png")?)
    };
    let kind = by_id(env, id)?;
    let sha = kind.files.get(role).map(String::as_str);
    // a pair you don't own shows with the server's small watermarked picture (the model itself comes whole)
    std::fs::read(if role == "mesh" { file(env, sha)? } else { file_or_preview(env, sha)? }).ok()
}

/// A server file by hash (downloaded if needed), or a transparent placeholder.
pub fn open_file(env: &Env, sha: Option<&str>) -> Vec<u8> {
    file_or_preview(env, sha).and_then(|f| std::fs::read(f).ok()).unwrap_or_else(|| PLACEHOLDER_PNG.to_vec())
}

/// A pair's still picture, or a transparent placeholder.
pub fn open_preview(env: &Env, id: &str) -> Vec<u8> {
    open(env, &format!("textures/{id}_preview.png")).unwrap_or_else(|| PLACEHOLDER_PNG.to_vec())
}

// ---- Equipped pair and settings ----

fn config_file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-wings.json")
}

/// Writes a shared cosmetics file as the Java catalogs do (`GSON.toJson(JsonObject)`).
pub(crate) fn write_config(env: &Env, file: &Path, value: &Value) -> anyhow::Result<()> {
    velo_paths::ensure_directories(env)?;
    // in one rename: a running game reads these files (and took a half-written one as "nothing equipped")
    crate::locker_files::write(file, gson::tree_to_string(value)?)?;
    Ok(())
}

fn write(env: &Env, value: &Value) -> anyhow::Result<()> {
    write_config(env, &config_file(env), value).map_err(|e| e.context("Couldn't save the wings settings"))
}

pub fn equipped(env: &Env) -> Option<String> {
    read_object(&config_file(env)).text("wingsId")
}

/// Runs after any per-item settings change (the Locker keeps the worn loadout in step with it).
pub static SETTINGS_LISTENERS: Listeners = Listeners::new();

/// Equips a pair (None takes them off) - the game picks it up the next time it starts.
pub fn equip(env: &Env, id: Option<&str>) -> anyhow::Result<()> {
    crate::locker_files::request_show(env, id.map(|_| "wings"));
    let mut o = read_object(&config_file(env));
    o["wingsId"] = id.into();
    write(env, &o)?;
    SETTINGS_LISTENERS.run();
    Ok(())
}

/// How you wear this pair (as the game saved it).
pub fn settings(env: &Env, id: &str) -> Settings {
    let o = read_object(&config_file(env));
    let Some(s) = o.get("perWing").and_then(|p| p.get(id)).filter(|s| s.is_object()) else {
        return Settings::default();
    };
    let f = |key: &str, fallback: f32| s.double(key).map_or(fallback, |v| v as f32);
    Settings {
        scale: f("scale", 1.0),
        offset_y: f("offsetY", 0.0),
        offset_z: f("offsetZ", 0.0),
        spread: f("spread", 6.0),
        flap_speed: f("flapSpeed", 1.0),
        flap_strength: f("flapStrength", 1.0),
        color: f("color", 0.0) as i32,
    }
}

/// Saves how this pair is worn (None or the default removes it) - the game reads it on its next start.
pub fn set_settings(env: &Env, id: &str, settings: Option<Settings>) -> anyhow::Result<()> {
    let mut o = read_object(&config_file(env));
    let mut per_wing = o.get("perWing").filter(|p| p.is_object()).cloned().unwrap_or_else(|| json!({}));
    match settings.filter(|s| *s != Settings::default()) {
        None => {
            if let Some(map) = per_wing.as_object_mut() {
                map.shift_remove(id);
            }
        }
        Some(s) => {
            per_wing[id] = json!({
                "scale": gson::float(s.scale),
                "offsetY": gson::float(s.offset_y),
                "offsetZ": gson::float(s.offset_z),
                "spread": gson::float(s.spread),
                "flapSpeed": gson::float(s.flap_speed),
                "flapStrength": gson::float(s.flap_strength),
                "color": s.color,
            });
        }
    }
    o["perWing"] = per_wing;
    write(env, &o)?;
    SETTINGS_LISTENERS.run();
    Ok(())
}

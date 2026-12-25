//! `data/NoRiskMods`: NoRisk Client (launcher v3) doesn't keep a profile's mods in its `mods/` folder - they're
//! downloaded once into `meta/mod_cache` and handed to the game at launch. Two lists decide which: the profile's
//! pack (`norisk_modpacks.json`) and the mods the player added (`profile_mods` in `meta/app.db`). Read-only, best
//! effort: anything unreadable gives fewer jars.

use super::sqlite_reader::{SqliteReader, Value as Sql};
use crate::env::Env;
use crate::files;
use crate::{download, log, modrinth};
use serde_json::Value;
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};

const DEFAULT_PACK: &str = "norisk-prod";

/// Marks a per-profile import source: `<game dir>/mods/.velo-norisk-<profile id>` (never a real folder).
pub const MARKER: &str = ".velo-norisk-";

/// A NoRisk profile as its app.db knows it. `dir`: its game folder (several profiles can share one).
#[derive(Clone, Debug, PartialEq)]
pub struct Profile {
    pub id: String,
    pub name: Option<String>,
    pub dir: PathBuf,
    pub mc_version: Option<String>,
    pub loader: Option<String>,
    pub pack: Option<String>,
}

pub fn source_mods_dir(profile: &Profile) -> PathBuf {
    profile.dir.join("mods").join(format!("{MARKER}{}", profile.id))
}

fn str_of(value: Option<&Sql>) -> Option<String> {
    value?.text().filter(|s| !files::strip(s).is_empty()).map(str::to_string)
}

/// Every profile in `root`'s app.db whose folder exists, or empty when the database can't be read.
pub fn profiles(root: &Path) -> Vec<Profile> {
    let run = || -> anyhow::Result<Vec<Profile>> {
        let db = SqliteReader::open(&root.join("meta").join("app.db"))?;
        let mut out = Vec::new();
        for row in db.table("profiles")? {
            let (Some(path), Some(id)) = (str_of(row.get("path")), str_of(row.get("id"))) else {
                continue;
            };
            let dir = normalize(&root.join("profiles").join(path));
            if !dir.starts_with(root) || !dir.is_dir() {
                continue;
            }
            out.push(Profile {
                id,
                name: str_of(row.get("name")),
                dir,
                mc_version: str_of(row.get("game_version")),
                loader: str_of(row.get("loader")),
                pack: str_of(row.get("selected_norisk_pack_id")),
            });
        }
        Ok(out)
    };
    run().unwrap_or_else(|e| {
        // our small SQLite reader on a database it doesn't understand: by folder instead
        log::info(format!("NoRisk app.db unreadable ({e}) - importing by folder"));
        Vec::new()
    })
}

/// `Path.normalize`.
pub fn normalize(path: &Path) -> PathBuf {
    use std::path::Component;
    let mut out = PathBuf::new();
    for part in path.components() {
        match part {
            Component::ParentDir => {
                if !out.pop() {
                    out.push("..");
                }
            }
            Component::CurDir => {}
            other => out.push(other),
        }
    }
    out
}

fn absolute(path: &Path) -> PathBuf {
    normalize(&std::path::absolute(path).unwrap_or_else(|_| path.to_path_buf()))
}

/// The NoRisk v3 data folder above a profile's mods folder, or None when it isn't one.
pub fn root_of(mods_dir: &Path) -> Option<PathBuf> {
    let mut p = Some(absolute(mods_dir));
    for _ in 0..6 {
        let dir = p?;
        if dir.join("meta").join("mod_cache").is_dir() && dir.join("norisk_modpacks.json").is_file() {
            return Some(dir);
        }
        p = dir.parent().map(Path::to_path_buf);
    }
    None
}

fn is_nrc(jar: &Path) -> bool {
    files::name(jar).to_lowercase().starts_with("nrc-")
}

/// The jars a NoRisk profile really plays with, beyond what's in its mods folder. Empty when `mods_dir` isn't
/// NoRisk's.
pub fn jars(env: &Env, mods_dir: &Path) -> Vec<PathBuf> {
    let Some(root) = root_of(mods_dir) else {
        return Vec::new();
    };
    let marker = mods_dir.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    if let Some(id) = marker.strip_prefix(MARKER) {
        return profiles(&root).iter().find(|p| p.id == id).map_or_else(Vec::new, |p| profile_jars(env, &root, p, None));
    }
    let cache = root.join("meta").join("mod_cache");
    let Some(profile) = absolute(mods_dir).parent().map(Path::to_path_buf) else {
        return Vec::new();
    };
    let mut out: Vec<PathBuf> = Vec::new();
    let mut add = |more: Vec<PathBuf>| {
        for jar in more {
            if !out.contains(&jar) {
                out.push(jar);
            }
        }
    };
    // the profile's own extra folders
    add(plain_jars(&profile.join("custom_mods")));
    for d in files::list(mods_dir).into_iter().filter(|p| p.is_dir()) {
        add(plain_jars(&d));
    }
    add(pack_jars(env, &root, &cache, DEFAULT_PACK, last_played_version(&profile).as_deref(), "fabric", &BTreeSet::new(), None));
    add(added_jars(&root, &cache));
    out.into_iter().filter(|j| !is_nrc(j)).collect()
}

/// What NoRisk itself starts this profile with: its pack's mods for its version and loader (minus the ones the
/// player switched off), its own enabled mods (cached by file name), and its custom_mods folder. Never nrc-*.
pub fn profile_jars(env: &Env, root: &Path, profile: &Profile, missing: Option<&mut Vec<String>>) -> Vec<PathBuf> {
    let cache = root.join("meta").join("mod_cache");
    let mut out: Vec<PathBuf> = Vec::new();
    let mut disabled = BTreeSet::new();
    let mut own = Vec::new();
    let mut read = || -> anyhow::Result<()> {
        let db = SqliteReader::open(&root.join("meta").join("app.db"))?;
        for row in db.table("profile_disabled_norisk_mods")? {
            let text = |k: &str| row.get(k).and_then(Sql::text).map(str::to_string);
            if text("profile_id").as_deref() == Some(profile.id.as_str())
                && (profile.pack.is_none() || profile.pack == text("pack_id"))
                && (matches!(row.get("game_version"), None | Some(Sql::Null)) || text("game_version") == profile.mc_version)
            {
                disabled.insert(match row.get("mod_id") {
                    Some(Sql::Text(s)) => s.clone(),
                    Some(Sql::Int(i)) => i.to_string(),
                    Some(Sql::Real(r)) => crate::gson::java_double(*r),
                    _ => "null".into(),
                });
            }
        }
        own = db.table("profile_mods")?;
        Ok(())
    };
    // pack only if it can't be read
    let _ = read();
    if let Some(pack) = &profile.pack {
        let loader = profile.loader.as_deref().unwrap_or("fabric");
        out.extend(pack_jars(env, root, &cache, pack, profile.mc_version.as_deref(), loader, &disabled, missing));
    }
    for row in &own {
        if row.get("profile_id").and_then(Sql::text) != Some(profile.id.as_str()) || row.get("enabled") == Some(&Sql::Int(0)) {
            continue;
        }
        let Some(file) = str_of(row.get("file_name_override")).or_else(|| str_of(row.get("file_name"))) else {
            continue;
        };
        if file.contains('/') || file.contains('\\') {
            continue;
        }
        let found = [cache.join(&file), profile.dir.join("custom_mods").join(&file), profile.dir.join("mods").join(&file)]
            .into_iter()
            .find(|c| c.is_file());
        if let Some(found) = found.filter(|f| !out.contains(f)) {
            out.push(found);
        }
    }
    for jar in plain_jars(&profile.dir.join("custom_mods")).into_iter().chain(plain_jars(&profile.dir.join("mods"))) {
        if !out.contains(&jar) {
            out.push(jar);
        }
    }
    out.into_iter().filter(|j| !is_nrc(j)).collect()
}

/// Velo's own cache for pack mods NoRisk never downloaded (by Modrinth version id).
fn fetched_dir(env: &Env) -> PathBuf {
    env.root.join("cache").join("norisk-import")
}

/// How many mods the profile's NoRisk setup has, counting the ones only Modrinth has yet.
pub fn count(env: &Env, mods_dir: &Path) -> usize {
    let (Some(root), Some(profile)) = (root_of(mods_dir), profile_of(mods_dir)) else {
        return jars(env, mods_dir).len();
    };
    let mut missing = Vec::new();
    profile_jars(env, &root, &profile, Some(&mut missing)).len() + missing.len()
}

/// Downloads the pack mods NoRisk never fetched for this profile (before an import). Best effort.
pub fn fetch_missing(env: &Env, mods_dir: &Path, progress: &dyn Fn(String)) {
    let (Some(root), Some(profile)) = (root_of(mods_dir), profile_of(mods_dir)) else {
        return;
    };
    let mut missing = Vec::new();
    profile_jars(env, &root, &profile, Some(&mut missing));
    for (i, version_id) in missing.iter().enumerate() {
        progress(format!("Fetching NoRisk's mods from Modrinth {} / {}", i + 1, missing.len()));
        let run = || -> anyhow::Result<()> {
            let Some(version) = modrinth::version(version_id) else {
                return Ok(());
            };
            let Some(file) = version.primary_file() else {
                return Ok(());
            };
            let dir = fetched_dir(env).join(version_id);
            std::fs::create_dir_all(&dir)?;
            let name = if file.filename.trim().is_empty() { format!("{version_id}.jar") } else { file.filename.clone() };
            let name = Path::new(&name).file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or(name);
            download::ensure(env, &file.url, &dir.join(name), file.sha1(), file.size, &|_| {})
        };
        if let Err(e) = run() {
            log::info(format!("NoRisk import: couldn't fetch Modrinth version {version_id}: {e}"));
        }
    }
}

fn profile_of(mods_dir: &Path) -> Option<Profile> {
    let root = root_of(mods_dir)?;
    let marker = mods_dir.file_name()?.to_string_lossy().into_owned();
    let id = marker.strip_prefix(MARKER)?;
    profiles(&root).into_iter().find(|p| p.id == id)
}

fn plain_jars(dir: &Path) -> Vec<PathBuf> {
    if !dir.is_dir() {
        return Vec::new();
    }
    let mut out: Vec<PathBuf> = files::list(dir).into_iter().filter(|p| files::name(p).to_lowercase().ends_with(".jar") && p.is_file()).collect();
    files::sort(&mut out);
    out
}

/// `optionsNRC.json` remembers which Minecraft version the profile ran last.
pub fn last_played_version(profile: &Path) -> Option<String> {
    let json: Value = serde_json::from_str(&std::fs::read_to_string(profile.join("optionsNRC.json")).ok()?).ok()?;
    json.get("_meta")?.get("lastLaunchedVersion").and_then(crate::gson::as_text)
}

fn text_of(v: Option<&Value>) -> Option<String> {
    v.filter(|v| v.is_string()).and_then(|v| v.as_str().map(str::to_string))
}

/// The pack's mods that are in the cache - for `mc` when known, else any cached version of each. Modrinth versions
/// that no cache has yet go to `missing`.
#[allow(clippy::too_many_arguments)]
fn pack_jars(
    env: &Env,
    root: &Path,
    cache: &Path,
    pack_id: &str,
    mc: Option<&str>,
    loader: &str,
    disabled: &BTreeSet<String>,
    mut missing: Option<&mut Vec<String>>,
) -> Vec<PathBuf> {
    let Some(packs) = std::fs::read_to_string(root.join("norisk_modpacks.json"))
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|j| j.get("packs").cloned())
        .filter(Value::is_object)
    else {
        return Vec::new();
    };
    if packs.get(pack_id).is_none() {
        return Vec::new();
    }
    // mods of the pack and the ones it inherits from, minus what it excludes
    let mut mods: indexmap::IndexMap<String, Value> = indexmap::IndexMap::new();
    let mut excluded = BTreeSet::new();
    let mut seen = BTreeSet::new();
    let mut id = Some(pack_id.to_string());
    while let Some(current) = id.take() {
        let Some(pack) = packs.get(&current).filter(|_| seen.insert(current.clone())) else {
            break;
        };
        for e in pack.get("excludeMods").and_then(Value::as_array).into_iter().flatten() {
            excluded.extend(crate::gson::as_text(e));
        }
        for m in pack.get("mods").and_then(Value::as_array).into_iter().flatten() {
            if let Some(key) = m.get("id").and_then(crate::gson::as_text) {
                mods.entry(key).or_insert_with(|| m.clone());
            }
        }
        id = text_of(pack.get("inheritsFrom"));
    }
    let mut out = Vec::new();
    for (key, entry) in &mods {
        if excluded.contains(key) || disabled.contains(key) || key.starts_with("nrc-") {
            continue;
        }
        let Some(compat) = entry.get("compatibility").filter(|c| c.is_object()) else {
            continue;
        };
        let mut found = None;
        let mut versions: Vec<String> = Vec::new();
        if let Some(mc) = mc.filter(|mc| compat.get(mc).is_some()) {
            versions.push(mc.to_string());
        } else {
            versions.extend(compat.as_object().into_iter().flat_map(|o| o.keys().cloned()));
        }
        for v in &versions {
            let Some(fabric) = compat.get(v).and_then(|l| l.get(loader)).filter(|f| f.is_object()) else {
                continue;
            };
            let identifier = text_of(fabric.get("identifier"));
            let file = text_of(fabric.get("filename")).or_else(|| identifier.as_ref().map(|i| format!("{key}-{i}.jar")));
            if let Some(file) = file.filter(|f| cache.join(f).is_file()) {
                found = Some(cache.join(file));
                break;
            }
            // cached under the Modrinth slug instead of the pack's id
            if let Some(ident) = identifier.filter(|i| i.encode_utf16().count() >= 6) {
                found = files::list(cache).into_iter().find(|p| files::name(p).ends_with(&format!("-{ident}.jar")));
                if found.is_some() {
                    break;
                }
            }
        }
        match found {
            Some(found) => out.push(found),
            None => {
                // never downloaded by NoRisk: fetched from Modrinth at import, cached by Velo
                let target = mc
                    .and_then(|mc| compat.get(mc))
                    .and_then(|l| l.get(loader))
                    .filter(|t| t.get("identifier").is_some_and(Value::is_string));
                let from_modrinth = entry.get("source").is_some_and(|s| text_of(s.get("type")).as_deref() == Some("modrinth"));
                if let (true, Some(target)) = (from_modrinth, target) {
                    let version_id = text_of(target.get("identifier")).unwrap_or_default();
                    match plain_jars(&fetched_dir(env).join(&version_id)).into_iter().next() {
                        Some(fetched) => out.push(fetched),
                        None => {
                            if let Some(missing) = missing.as_deref_mut() {
                                missing.push(version_id);
                            }
                        }
                    }
                }
            }
        }
    }
    out
}

/// Mods the player added: their file names sit in `profile_mods` of the SQLite app.db (and its WAL). The database
/// is read as text and every cached jar it names counts.
fn added_jars(root: &Path, cache: &Path) -> Vec<PathBuf> {
    let jar_name = regex::bytes::Regex::new(r"(?-u)[A-Za-z0-9_.+\-]{3,200}\.jar").expect("a fixed pattern");
    let mut names: Vec<String> = Vec::new();
    for file in ["app.db", "app.db-wal"] {
        let db = root.join("meta").join(file);
        if std::fs::metadata(&db).is_ok_and(|m| m.is_file() && m.len() < 256 * 1024 * 1024) {
            if let Ok(bytes) = std::fs::read(&db) {
                for m in jar_name.find_iter(&bytes) {
                    let name = String::from_utf8_lossy(m.as_bytes()).into_owned();
                    if !names.contains(&name) {
                        names.push(name);
                    }
                }
            }
        }
    }
    names
        .into_iter()
        .filter(|n| !n.to_lowercase().starts_with("nrc-") && cache.join(n).is_file())
        .map(|n| cache.join(n))
        .collect()
}

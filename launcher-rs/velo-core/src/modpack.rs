//! `modpack/ModpackInstaller` and `MrpackIndex`: applies a Modrinth `.mrpack` into a profile's game directory,
//! over whatever is there (the UI confirms first).

use crate::env::Env;
use crate::{download, gson, instance, modrinth};
use anyhow::{Context, Result};
use indexmap::IndexMap;
use serde::Deserialize;
use std::io::Read;
use std::path::{Path, PathBuf};

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct MrpackFile {
    pub path: String,
    pub hashes: Option<IndexMap<String, String>>,
    pub env: Option<IndexMap<String, String>>,
    pub downloads: Option<Vec<String>>,
    pub file_size: i64,
}

impl MrpackFile {
    /// `env.client` of "unsupported" means server-only.
    pub fn client_supported(&self) -> bool {
        self.env.as_ref().and_then(|e| e.get("client")).map(String::as_str) != Some("unsupported")
    }
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct MrpackIndex {
    pub format_version: serde_json::Value,
    pub game: Option<String>,
    pub version_id: Option<String>,
    pub name: Option<String>,
    pub summary: Option<String>,
    pub files: Vec<MrpackFile>,
    pub dependencies: Option<IndexMap<String, String>>,
}

impl MrpackIndex {
    pub fn minecraft_version(&self) -> Option<&str> {
        self.dependencies.as_ref()?.get("minecraft").map(String::as_str)
    }
}

#[derive(Clone, Debug)]
pub struct Applied {
    pub pack_name: Option<String>,
    pub minecraft_version: Option<String>,
    pub files_installed: usize,
}

/// `game_dir.resolve(path).normalize()` staying inside `game_dir`.
fn inside(game_dir: &Path, relative: &str) -> Option<PathBuf> {
    use std::path::Component;
    let relative = Path::new(relative);
    let joined = game_dir.join(relative);
    let mut out = PathBuf::new();
    for part in joined.components() {
        match part {
            Component::ParentDir => {
                out.pop();
            }
            Component::CurDir => {}
            other => out.push(other),
        }
    }
    out.starts_with(game_dir).then_some(out)
}

/// `on_progress`: fraction 0..1 across the whole apply.
pub fn apply(env: &Env, instance_id: &str, version: &modrinth::ProjectVersion, on_progress: &dyn Fn(f64)) -> Result<Applied> {
    let file = version.primary_file().context("This modpack version has no downloadable file.")?;
    let cache = env.root.join("cache").join("mrpacks");
    std::fs::create_dir_all(&cache)?;
    // the name comes from the network: keep it a plain file name
    let mrpack = cache.join(Path::new(&file.filename).file_name().context("bad file name")?);
    download::ensure(env, &file.url, &mrpack, file.sha1(), file.size, &|_| {})?;
    on_progress(0.05);
    install(env, instance_id, &mrpack, on_progress)
}

/// Everything after the `.mrpack` has been downloaded.
pub fn install(env: &Env, instance_id: &str, mrpack: &Path, on_progress: &dyn Fn(f64)) -> Result<Applied> {
    let index = read_index(mrpack)?;
    let game_dir = instance::paths::game_dir(env, instance_id);
    let client: Vec<&MrpackFile> = index.files.iter().filter(|f| f.client_supported()).collect();
    let total = client.len();
    let mut done = 0;
    for entry in client {
        let Some(url) = entry.downloads.as_ref().and_then(|d| d.first()) else {
            continue;
        };
        // a manifest must not write outside the profile
        let Some(destination) = inside(&game_dir, &entry.path) else {
            continue;
        };
        let sha1 = entry.hashes.as_ref().and_then(|h| h.get("sha1")).map(String::as_str);
        download::ensure(env, url, &destination, sha1, entry.file_size, &|_| {})?;
        done += 1;
        on_progress(0.05 + 0.85 * if total == 0 { 1.0 } else { done as f64 / total as f64 });
    }
    // client-overrides after overrides, so it wins
    extract_prefixed(mrpack, &game_dir, "overrides/")?;
    extract_prefixed(mrpack, &game_dir, "client-overrides/")?;
    download::save_verified_index(env);
    on_progress(1.0);
    Ok(Applied {
        minecraft_version: index.minecraft_version().map(str::to_string),
        pack_name: index.name,
        files_installed: done,
    })
}

fn open(mrpack: &Path) -> Result<zip::ZipArchive<std::io::BufReader<std::fs::File>>> {
    Ok(zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(mrpack)?))?)
}

pub fn read_index(mrpack: &Path) -> Result<MrpackIndex> {
    let mut zip = open(mrpack)?;
    let mut entry = zip.by_name("modrinth.index.json").ok().context("Not a valid .mrpack file - missing modrinth.index.json")?;
    let mut text = String::new();
    entry.read_to_string(&mut text)?;
    Ok(gson::from_str(&text)?)
}

fn extract_prefixed(mrpack: &Path, game_dir: &Path, prefix: &str) -> Result<()> {
    let mut zip = open(mrpack)?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i)?;
        if entry.is_dir() || !entry.name().starts_with(prefix) {
            continue;
        }
        let relative = entry.name()[prefix.len()..].to_string();
        if crate::files::strip(&relative).is_empty() {
            continue;
        }
        let Some(destination) = inside(game_dir, &relative) else {
            continue;
        };
        if let Some(parent) = destination.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::io::copy(&mut entry, &mut std::fs::File::create(destination)?)?;
    }
    Ok(())
}

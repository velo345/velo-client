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

// ---- adding a pack on top of what a profile has ----

#[derive(Clone, Debug, Default)]
pub struct Added {
    pub pack_name: Option<String>,
    pub added: usize,
    /// already there (same file, same project or same mod): left as the player has it
    pub skipped: usize,
}

/// The id a mod jar gives itself; two jars with one id stop the game from starting.
fn mod_id(jar: impl Read + std::io::Seek) -> Option<String> {
    let mut zip = zip::ZipArchive::new(jar).ok()?;
    let mut text = String::new();
    zip.by_name("fabric.mod.json").ok()?.read_to_string(&mut text).ok()?;
    crate::modinfo::lenient_json(&text)?.get("id")?.as_str().map(str::to_string)
}

fn disabled(file: &Path) -> PathBuf {
    let mut name = file.as_os_str().to_os_string();
    name.push(".disabled");
    PathBuf::from(name)
}

/// The Modrinth project of a `cdn.modrinth.com/data/<project>/...` download.
fn project_of(url: &str) -> Option<&str> {
    url.strip_prefix("https://cdn.modrinth.com/data/")?.split('/').next()
}

/// Downloads a pack version and adds it (see [`add`]).
pub fn add_version(env: &Env, instance_id: &str, version: &modrinth::ProjectVersion, on_progress: &dyn Fn(f64)) -> Result<Added> {
    let file = version.primary_file().context("This modpack version has no downloadable file.")?;
    let cache = env.root.join("cache").join("mrpacks");
    std::fs::create_dir_all(&cache)?;
    let mrpack = cache.join(Path::new(&file.filename).file_name().context("bad file name")?);
    download::ensure(env, &file.url, &mrpack, file.sha1(), file.size, &|_| {})?;
    on_progress(0.05);
    add(env, instance_id, &mrpack, on_progress)
}

/// Puts a pack's mods and files into a profile **next to** what is there: nothing the profile already has is replaced
/// (mods are matched by file, Modrinth project and mod id), so several packs can live in one profile and the player's
/// settings stay.
pub fn add(env: &Env, instance_id: &str, mrpack: &Path, on_progress: &dyn Fn(f64)) -> Result<Added> {
    let index = read_index(mrpack)?;
    let game_dir = instance::paths::game_dir(env, instance_id);
    let mods = instance::paths::mods_dir(env, instance_id);
    let mut ids: std::collections::HashSet<String> = std::fs::read_dir(&mods)
        .map(|d| d.flatten().filter_map(|e| mod_id(std::fs::File::open(e.path()).ok()?)).collect())
        .unwrap_or_default();
    let projects: std::collections::HashSet<String> = crate::data::installed_assets::load_all(env, instance_id, crate::data::installed_assets::Kind::Mod)
        .into_iter()
        .filter(|a| a.filename.as_ref().is_some_and(|f| mods.join(f).exists() || disabled(&mods.join(f)).exists()))
        .filter_map(|a| a.project_id)
        .collect();
    let is_mod = |file: &Path| file.parent() == Some(mods.as_path()) && file.extension().is_some_and(|e| e == "jar");
    let mut out = Added { pack_name: index.name.clone(), ..Default::default() };
    let client: Vec<&MrpackFile> = index.files.iter().filter(|f| f.client_supported()).collect();
    for (done, entry) in client.iter().enumerate() {
        on_progress(0.05 + 0.85 * done as f64 / client.len().max(1) as f64);
        let Some(url) = entry.downloads.as_ref().and_then(|d| d.first()) else { continue };
        let Some(destination) = inside(&game_dir, &entry.path) else { continue };
        let jar = is_mod(&destination);
        if destination.exists() || disabled(&destination).exists() || (jar && project_of(url).is_some_and(|p| projects.contains(p))) {
            out.skipped += 1;
            continue;
        }
        let mut part = destination.as_os_str().to_os_string();
        part.push(".velo-part");
        let part = PathBuf::from(part);
        let sha1 = entry.hashes.as_ref().and_then(|h| h.get("sha1")).map(String::as_str);
        download::ensure(env, url, &part, sha1, entry.file_size, &|_| {})?;
        if jar {
            if let Some(id) = std::fs::File::open(&part).ok().and_then(mod_id) {
                if !ids.insert(id) {
                    let _ = std::fs::remove_file(&part);
                    out.skipped += 1;
                    continue;
                }
            }
        }
        std::fs::rename(&part, &destination)?;
        out.added += 1;
    }
    // the files the pack carries itself: only the ones the profile doesn't have yet
    for prefix in ["client-overrides/", "overrides/"] {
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
            let Some(destination) = inside(&game_dir, &relative) else { continue };
            if destination.exists() || disabled(&destination).exists() {
                continue;
            }
            let mut bytes = Vec::new();
            entry.read_to_end(&mut bytes)?;
            let jar = is_mod(&destination);
            if jar && mod_id(std::io::Cursor::new(&bytes)).is_some_and(|id| !ids.insert(id)) {
                out.skipped += 1;
                continue;
            }
            if let Some(parent) = destination.parent() {
                std::fs::create_dir_all(parent)?;
            }
            std::fs::write(destination, bytes)?;
            out.added += usize::from(jar);
        }
    }
    download::save_verified_index(env);
    on_progress(1.0);
    Ok(out)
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

#[cfg(test)]
mod add_tests {
    use super::*;
    use std::io::Write;

    fn zip_of(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut out = std::io::Cursor::new(Vec::new());
        let mut z = zip::ZipWriter::new(&mut out);
        for (name, bytes) in entries {
            z.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
            z.write_all(bytes).unwrap();
        }
        z.finish().unwrap();
        out.into_inner()
    }

    #[test]
    fn mod_ids_are_read() {
        let jar = zip_of(&[("fabric.mod.json", br#"{"id":"sodium"}"#)]);
        assert_eq!(mod_id(std::io::Cursor::new(jar)).as_deref(), Some("sodium"));
    }

    #[test]
    fn projects_of_modrinth_downloads() {
        assert_eq!(project_of("https://cdn.modrinth.com/data/AANobbMI/versions/x/a.jar"), Some("AANobbMI"));
        assert_eq!(project_of("https://example.com/data/AANobbMI/a.jar"), None);
    }
}

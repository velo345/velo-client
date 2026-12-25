//! `instance/ProfileArchive`: a profile as a plain `.zip` of its folders plus `velo-profile.json`.

use super::{builtin_icons, paths, store, Icon, Instance};
use crate::env::Env;
use crate::{files, gson};
use anyhow::Result;
use serde::{Deserialize, Serialize};
use serde_json::Map;
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};
use zip::write::SimpleFileOptions;

const METADATA_ENTRY: &str = "velo-profile.json";

#[derive(Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct ExportedMetadata {
    #[serde(skip_serializing_if = "Option::is_none")]
    mc_version: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    ram_min_mb: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    ram_max_mb: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    extra_jvm_args: Option<String>,
}

pub fn export(env: &Env, instance: &Instance, target_zip: &Path) -> Result<()> {
    let id = instance.id.as_deref().unwrap_or_default();
    let mut zip = zip::ZipWriter::new(std::fs::File::create(target_zip)?);
    let options = SimpleFileOptions::default().large_file(false);
    let metadata = ExportedMetadata {
        mc_version: instance.mc_version.clone(),
        ram_min_mb: instance.ram_min_mb,
        ram_max_mb: instance.ram_max_mb,
        extra_jvm_args: instance.extra_jvm_args.clone(),
    };
    zip.start_file(METADATA_ENTRY, options)?;
    zip.write_all(gson::to_string(&metadata)?.as_bytes())?;
    for (folder, prefix) in [("mods", "mods/"), ("resourcepacks", "resourcepacks/"), ("shaderpacks", "shaderpacks/"), ("config", "config/")] {
        let dir = paths::dir(env, id).join(folder);
        if !dir.is_dir() {
            continue;
        }
        for file in files::walk(&dir, usize::MAX)?.iter().filter(|f| f.is_file()) {
            let relative = file.strip_prefix(&dir)?.to_string_lossy().replace('\\', "/");
            let size = std::fs::metadata(file)?.len();
            zip.start_file(format!("{prefix}{relative}"), options.large_file(size > u32::MAX as u64 / 2))?;
            std::io::copy(&mut std::fs::File::open(file)?, &mut zip)?;
        }
    }
    zip.finish()?;
    Ok(())
}

/// The new profile, on the archive's Minecraft version (or `fallback_version`). A zip without our metadata is read
/// as a plain mods-folder export.
pub fn import_from(env: &Env, zip_file: &Path, name: &str, fallback_version: &str) -> Result<Instance> {
    let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(zip_file)?))?;
    let metadata: Option<ExportedMetadata> = match zip.by_name(METADATA_ENTRY) {
        Ok(mut entry) => {
            let mut text = String::new();
            entry.read_to_string(&mut text)?;
            gson::from_str(&text).ok()
        }
        Err(_) => None,
    };
    let id = files::uuid();
    paths::ensure_directories(env, &id)?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i)?;
        if entry.is_dir() || entry.name() == METADATA_ENTRY {
            continue;
        }
        let name = entry.name().replace('\\', "/");
        let Some(destination) = safe_destination(env, &name, &id) else {
            continue;
        };
        if let Some(parent) = destination.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let mut out = std::fs::File::create(&destination)?;
        std::io::copy(&mut entry, &mut out)?;
    }
    let metadata_or = metadata.as_ref();
    let instance = Instance {
        id: Some(id),
        name: Some(name.to_string()),
        mc_version: metadata_or.and_then(|m| m.mc_version.clone()).or_else(|| Some(fallback_version.to_string())),
        icon: Some(Icon { kind: Some("BUILTIN".into()), value: Some(builtin_icons::DEFAULT.into()), unknown: Map::new() }),
        created_at_epoch_millis: files::now_millis(),
        ram_min_mb: metadata_or.and_then(|m| m.ram_min_mb),
        ram_max_mb: metadata_or.and_then(|m| m.ram_max_mb),
        // Never taken from an imported zip: JVM args can run code (-javaagent).
        extra_jvm_args: None,
        unknown: Map::new(),
    };
    store::save(env, &instance)?;
    Ok(instance)
}

/// The only places an imported archive may write to.
const ALLOWED_FOLDERS: [&str; 4] = ["mods", "resourcepacks", "shaderpacks", "config"];

/// `destination_for`, refusing anything that would leave the profile: `mods/../../x`, an absolute path or a drive. Such
/// an entry is skipped (the rest of the archive still imports). What's left must resolve to a file inside mods,
/// resourcepacks, shaderpacks or config of the new profile.
fn safe_destination(env: &Env, entry: &str, id: &str) -> Option<PathBuf> {
    if entry.is_empty() || entry.starts_with('/') || entry.contains(':') || entry.contains('\0') || entry.split('/').any(|part| part == "..") {
        return None;
    }
    let destination = destination_for(env, entry, id)?;
    let game = paths::game_dir(env, id);
    let normal = |path: &Path| -> Vec<std::ffi::OsString> {
        path.components().filter(|c| !matches!(c, Component::CurDir)).map(|c| c.as_os_str().to_owned()).collect()
    };
    let (game, resolved) = (normal(&game), normal(&destination));
    if !resolved.starts_with(&game) || resolved.len() < game.len() + 2 || !ALLOWED_FOLDERS.iter().any(|f| resolved[game.len()] == *f) {
        return None;
    }
    Some(destination)
}

/// Where a zip entry belongs in the new profile. Unlike the Java code, an entry whose `..` would leave the profile
/// is left out.
fn destination_for(env: &Env, entry: &str, id: &str) -> Option<PathBuf> {
    let game = paths::game_dir(env, id);
    let inside = |relative: &str| {
        let mut depth = 0i32;
        for part in Path::new(relative).components() {
            match part {
                Component::Normal(_) => depth += 1,
                Component::ParentDir => depth -= 1,
                Component::CurDir => {}
                _ => return None,
            }
            if depth < 0 {
                return None;
            }
        }
        Some(game.join(relative))
    };
    if ["mods/", "resourcepacks/", "shaderpacks/", "config/"].iter().any(|p| entry.starts_with(p)) {
        return inside(entry);
    }
    if entry.to_lowercase().ends_with(".jar") {
        return Some(paths::mods_dir(env, id).join(entry.rsplit('/').next().unwrap_or(entry)));
    }
    entry.find("config/").and_then(|i| inside(&entry[i..]))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn safe_destination_stays_in_the_profile() {
        let env = Env {
            app_version: "0".into(),
            dev: false,
            root: PathBuf::from("/tmp/velo-archive-test"),
            shared_root: PathBuf::from("/tmp/velo-archive-test"),
            resources: PathBuf::new(),
            java_home: PathBuf::new(),
            java_feature: 0,
        };
        for bad in ["mods/../../x.jar", "/etc/x", "C:/x.jar", "mods/a\0.jar", "../config/x", "", "x/../y.jar", "mods", "config/../mods/a"] {
            assert!(safe_destination(&env, bad, "p").is_none(), "{bad}");
        }
        let game = paths::game_dir(&env, "p");
        assert_eq!(safe_destination(&env, "mods/a.jar", "p"), Some(game.join("mods/a.jar")));
        assert_eq!(safe_destination(&env, "other/b.jar", "p"), Some(paths::mods_dir(&env, "p").join("b.jar")));
        assert_eq!(safe_destination(&env, "x/config/c.json", "p"), Some(game.join("config/c.json")));
        assert!(safe_destination(&env, "readme.txt", "p").is_none());
    }
}

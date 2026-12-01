//! The parts of `launch/GameJars` velo-core doesn't have: when the bundled jars were built, the Addons sync
//! around an install, and bringing idle profiles up to this launcher's jar.

use crate::server::Server;
use crate::{log, plus_addons, running};
use anyhow::Result;
use std::path::{Path, PathBuf};
use velo_core::env::Env;
use velo_core::version::GameVersion;

/// When the bundled jars were built into this launcher (0 if unknown).
pub fn bundled_at(env: &Env) -> i64 {
    crate::properties::load(&env.resources.join("gamejars").join("build.properties"))
        .ok()
        .and_then(|p| p.get("builtAt").cloned())
        .and_then(|v| v.trim().parse().ok())
        .unwrap_or(0)
}

/// `GameJars.installInto`: velo-core's jar install with the Addons sync Java does inside it.
pub fn install_into(env: &Env, server: &dyn Server, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    std::fs::create_dir_all(mods_dir)?;
    // before the client jar is replaced: a local Addons build is judged against the jar that is there
    if velo_core::mods::current_jar(env, version.id)?.is_some() {
        plus_addons::sync(env, server, mods_dir, version);
    }
    velo_core::mods::install_client_jar(env, mods_dir, version)
}

/// Whether `install_into` would leave this profile's mods folder exactly as it is: the Velo jar there is the one that
/// would be installed, no older Velo jar sits beside it and there are no Addons (those can be switched on, off or
/// replaced). Play asks this before ending an Instant Play game that waits for the profile.
pub fn is_current(env: &Env, mods_dir: &Path, version: &GameVersion) -> bool {
    let jar_name = format!("velo-client-{}.jar", version.id);
    let Ok(files) = std::fs::read_dir(mods_dir) else {
        return false;
    };
    for file in files {
        let Ok(file) = file else {
            return false;
        };
        let name = file.file_name().to_string_lossy().into_owned();
        if crate::plus_addons::is_addons_jar(&name) || name.starts_with("velo-client-") && name.ends_with(".jar") && name != jar_name {
            return false;
        }
    }
    match velo_core::mods::current_jar(env, version.id) {
        Ok(Some(bundled)) => std::fs::read(mods_dir.join(&jar_name)).is_ok_and(|have| have == bundled),
        Ok(None) => true,
        Err(_) => false,
    }
}

fn velo_jars(mods_dir: &Path) -> std::io::Result<Vec<PathBuf>> {
    let mut out = Vec::new();
    for entry in std::fs::read_dir(mods_dir)? {
        let entry = entry?;
        let name = entry.file_name().to_string_lossy().into_owned();
        if name.starts_with("velo-client-") && name.ends_with(".jar") {
            out.push(entry.path());
        }
    }
    out.sort();
    Ok(out)
}

/// Brings every profile that already has a Velo jar up to this launcher's one. Running profiles are left alone.
/// Call on a background thread.
pub fn refresh_profiles(env: &Env) {
    let mut jars: Vec<(&str, Option<Vec<u8>>)> = Vec::new();
    for instance in velo_core::store::load_instances(&velo_core::paths::Layout::new(&env.root)) {
        let name = instance.name.clone().unwrap_or_else(|| "null".into());
        let updated = (|| -> Result<bool> {
            let (Some(id), Some(mc)) = (instance.id.as_deref(), instance.mc_version.as_deref()) else {
                return Ok(false);
            };
            let version = GameVersion::by_id(mc)?;
            let mods_dir = env.mods_dir(id);
            if !mods_dir.is_dir() || running::count_running(id) > 0 {
                return Ok(false);
            }
            let installed = velo_jars(&mods_dir)?;
            if installed.is_empty() {
                return Ok(false); // no Velo in it (yet): Play decides
            }
            let index = match jars.iter().position(|(v, _)| *v == version.id) {
                Some(i) => i,
                None => {
                    jars.push((version.id, velo_core::mods::current_jar(env, version.id)?));
                    jars.len() - 1
                }
            };
            let Some(current) = &jars[index].1 else {
                return Ok(false);
            };
            let dest = mods_dir.join(format!("velo-client-{}.jar", version.id));
            if installed == [dest.clone()] && std::fs::read(&dest)? == *current {
                return Ok(false);
            }
            // the new one first, complete, then the old ones go
            let partial = mods_dir.join(format!("velo-client-{}.jar.part", version.id));
            std::fs::write(&partial, current)?;
            std::fs::rename(&partial, &dest)?;
            for old in installed.iter().filter(|p| **p != dest) {
                match std::fs::remove_file(old) {
                    Err(e) if e.kind() != std::io::ErrorKind::NotFound => return Err(e.into()),
                    _ => {}
                }
            }
            velo_core::mods::disable_mismatched_addons(&mods_dir);
            Ok(true)
        })();
        match updated {
            Ok(true) => log::info(format!("Updated the Velo jar of profile {name}")),
            Ok(false) => {}
            Err(e) => log::warn(format!("Couldn't update the Velo jar of profile {name} - Play will"), Some(&e)),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_changed_jar_is_not_current() {
        let root = std::env::temp_dir().join(format!("velo-jar-test-{}", std::process::id()));
        let (resources, mods) = (root.join("res"), root.join("mods"));
        std::fs::create_dir_all(resources.join("gamejars")).unwrap();
        std::fs::create_dir_all(&mods).unwrap();
        let mut env = Env::new("1.0.0".into(), true, resources.clone(), root.join("no-java"));
        env.root = root.join("data");
        let version = GameVersion::by_id("1.21.11").unwrap();
        assert!(is_current(&env, &mods, &version), "nothing bundled: nothing to replace");
        std::fs::write(resources.join("gamejars/1.21.11.jar"), b"new").unwrap();
        assert!(!is_current(&env, &mods, &version), "missing");
        std::fs::write(mods.join("velo-client-1.21.11.jar"), b"old").unwrap();
        assert!(!is_current(&env, &mods, &version), "other build");
        std::fs::write(mods.join("velo-client-1.21.11.jar"), b"new").unwrap();
        assert!(is_current(&env, &mods, &version), "same build");
        std::fs::write(mods.join("velo-client-1.21.10.jar"), b"new").unwrap();
        assert!(!is_current(&env, &mods, &version), "older Velo jar beside it");
        std::fs::remove_file(mods.join("velo-client-1.21.10.jar")).unwrap();
        std::fs::write(mods.join("velo-addons-1.21.11.jar.disabled"), b"a").unwrap();
        assert!(!is_current(&env, &mods, &version), "Addons present");
        std::fs::remove_dir_all(root).unwrap();
    }
}

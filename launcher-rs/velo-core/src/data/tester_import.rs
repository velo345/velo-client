//! `instance/TesterProfileImport`: the Tester launcher starts with everything the normal launcher has - launcher and
//! client settings, account, cosmetics, saved profiles and every profile (instance with mods, options and worlds). It
//! copies; the normal launcher's files are only read, so both launchers keep working side by side.
//!
//! Settings are taken over once (`config/.imported-from-normal`; the Tester's old config stays in
//! `config-before-import`). Profiles are copied one by one, each only once (`config/imported-profiles.txt`), so a
//! profile deleted in the Tester stays deleted. Worlds and screenshots follow on a background thread.

use crate::env::Env;
use std::collections::HashSet;
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};

const SKIP: &[&str] =
    &["logs", "crash-reports", "natives", ".velo-launch.lock", "session.lock", "launcher.lock", "launcher.port", "backups"];
/// The import never fills the disk: a profile is only copied while this much stays free afterwards.
#[cfg(not(test))]
const MIN_FREE: u64 = 6 << 30;
#[cfg(test)]
const MIN_FREE: u64 = 0;
const LATER: &[&str] = &["saves", "screenshots", "replay_recordings", "world-backups"];
const TOP_DIRS: &[&str] = &[
    "saved-profiles", "profiles", "capes", "skins", "backgrounds", "crosshairs", "hud-images", "icons", "worldmap", "cloud",
    "lyrics-cache",
];
const TOP_FILES: &[&str] = &["arcade.json", "ai-launch.json"];

/// Dev (Tester) builds only; call once at start-up before anything reads a setting. Never fails.
pub fn run(env: &Env) {
    if !env.dev {
        return;
    }
    seed(&crate::paths::root(false), &env.root);
}

pub fn seed(normal: &Path, dev: &Path) {
    if normal == dev || !normal.is_dir() {
        return;
    }
    let _ = fs::create_dir_all(dev.join("config"));
    // small and needed before anything reads a setting: stays on the start path
    settings_once(normal, dev);
    // profiles are big: copied on a background thread, one importer at a time, so the window never waits for them
    let (normal, dev) = (normal.to_path_buf(), dev.to_path_buf());
    let _ = std::thread::Builder::new().name("velo-tester-import".into()).spawn(move || {
        let Some(_lock) = take_lock(&dev) else { return };
        let later = profiles(&normal.join("instances"), &dev.join("instances"), &dev);
        for (from, to) in later {
            if !has_room(&dev, &from, &to) {
                note(&dev, &format!("skipped {} - less than 6 GB would stay free", from.display()));
                continue;
            }
            copy_tree(&from, &to, false, &[]);
        }
    });
}

/// Only one launcher process imports at a time (a second start while the first is still copying just skips).
fn take_lock(dev: &Path) -> Option<fs::File> {
    let file = fs::OpenOptions::new().create(true).write(true).truncate(false).open(dev.join("config").join(".import.lock")).ok()?;
    fs4::fs_std::FileExt::try_lock_exclusive(&file).ok()?.then_some(file)
}

fn free_bytes(dir: &Path) -> Option<u64> {
    dir.ancestors().find(|p| p.exists()).and_then(|p| fs4::available_space(p).ok())
}

/// True when copying `from` (without the folders that are skipped) still leaves MIN_FREE on the disk of `to`.
fn has_room(dev: &Path, from: &Path, to: &Path) -> bool {
    let need = tree_size(from, LATER, 0);
    match free_bytes(to.parent().unwrap_or(dev)) {
        Some(free) => free > need.saturating_add(MIN_FREE),
        None => true,
    }
}

fn tree_size(dir: &Path, skip_dirs: &[&str], depth: usize) -> u64 {
    let Ok(entries) = fs::read_dir(dir) else { return 0 };
    let mut total = 0;
    for e in entries.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if SKIP.contains(&name.as_str()) {
            continue;
        }
        let Ok(kind) = e.file_type() else { continue };
        if kind.is_dir() {
            if depth > 0 || !skip_dirs.contains(&name.as_str()) {
                total += tree_size(&e.path(), skip_dirs, depth + 1);
            }
        } else if kind.is_file() {
            total += e.metadata().map(|m| m.len()).unwrap_or(0);
        }
    }
    total
}

/// What the import did or skipped, for people who wonder why a profile is missing: logs/tester-import.log
fn note(dev: &Path, line: &str) {
    let _ = fs::create_dir_all(dev.join("logs"));
    if let Ok(mut f) = fs::OpenOptions::new().create(true).append(true).open(dev.join("logs").join("tester-import.log")) {
        let _ = writeln!(f, "{line}");
    }
}

fn settings_once(normal: &Path, dev: &Path) {
    let config = dev.join("config");
    let marker = config.join(".imported-from-normal");
    if marker.exists() || !normal.join("config").is_dir() {
        return;
    }
    let backup = dev.join("config-before-import");
    if !backup.exists() {
        copy_tree(&config, &backup, true, &[]);
    }
    // the normal launcher's settings win over the Tester's fresh defaults
    copy_tree(&normal.join("config"), &config, true, &[]);
    for dir in TOP_DIRS {
        copy_tree(&normal.join(dir), &dev.join(dir), false, &[]);
    }
    for file in TOP_FILES {
        let from = normal.join(file);
        if from.is_file() {
            let _ = fs::copy(&from, dev.join(file));
        }
    }
    let _ = fs::write(marker, "imported\n");
}

/// Copies new profiles now (without worlds); returns the heavy folders still to copy.
fn profiles(source: &Path, dest: &Path, dev: &Path) -> Vec<(PathBuf, PathBuf)> {
    let mut later = Vec::new();
    let Ok(entries) = fs::read_dir(source) else {
        return later;
    };
    let marker = dev.join("config").join("imported-profiles.txt");
    let done: HashSet<String> =
        fs::read_to_string(&marker).unwrap_or_default().lines().map(|l| l.trim().to_string()).collect();
    for entry in entries.flatten() {
        let dir = entry.path();
        if !dir.join("instance.json").is_file() {
            continue;
        }
        let id = entry.file_name().to_string_lossy().to_string();
        let target = dest.join(&id);
        if done.contains(&id) || target.exists() {
            continue;
        }
        let temp = dest.join(format!(".{id}.importing"));
        let _ = fs::remove_dir_all(&temp);
        if fs::create_dir_all(dest).is_err() {
            return later;
        }
        if !has_room(dev, &dir, &temp) {
            note(dev, &format!("profile {id} not imported: less than 6 GB would stay free (retried next start)"));
            continue;
        }
        copy_tree(&dir, &temp, false, LATER);
        if fs::rename(&temp, &target).is_err() {
            let _ = fs::remove_dir_all(&temp);
            continue;
        }
        if let Ok(mut f) = fs::OpenOptions::new().create(true).append(true).open(&marker) {
            let _ = writeln!(f, "{id}");
        }
        find_heavy(&dir, &target, 0, &mut later);
    }
    later
}

/// Worlds etc. sit in the instance or its .minecraft folder - queue both places.
fn find_heavy(from: &Path, to: &Path, depth: usize, out: &mut Vec<(PathBuf, PathBuf)>) {
    if depth > 2 {
        return;
    }
    let Ok(entries) = fs::read_dir(from) else { return };
    for e in entries.flatten() {
        let p = e.path();
        if !p.is_dir() {
            continue;
        }
        let name = e.file_name().to_string_lossy().to_string();
        if LATER.contains(&name.as_str()) {
            out.push((p, to.join(&name)));
        } else if !SKIP.contains(&name.as_str()) {
            find_heavy(&p, &to.join(&name), depth + 1, out);
        }
    }
}

/// `overwrite=false` keeps files that already exist in the target. Locked or unreadable files are skipped.
fn copy_tree(from: &Path, to: &Path, overwrite: bool, skip_dirs: &[&str]) {
    let Ok(entries) = fs::read_dir(from) else { return };
    if fs::create_dir_all(to).is_err() {
        return;
    }
    for e in entries.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if SKIP.contains(&name.as_str()) {
            continue;
        }
        let Ok(kind) = e.file_type() else { continue };
        let target = to.join(&name);
        if kind.is_dir() {
            if !skip_dirs.contains(&name.as_str()) {
                copy_tree(&e.path(), &target, overwrite, &[]);
            }
        } else if kind.is_file() && (overwrite || !target.exists()) {
            // held by the running normal launcher/game: skip it, the rest still comes over
            let _ = fs::copy(e.path(), &target);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn takes_over_settings_and_profiles_once() {
        let base = std::env::temp_dir().join(format!("velo-import-{}", crate::files::uuid()));
        let (n, d) = (base.join("n"), base.join("d"));
        fs::create_dir_all(n.join("config")).unwrap();
        fs::create_dir_all(n.join("instances/p1/.minecraft/saves/w")).unwrap();
        fs::create_dir_all(n.join("instances/p1/.minecraft/logs")).unwrap();
        fs::create_dir_all(d.join("config")).unwrap();
        fs::write(n.join("config/launcher-settings.json"), "real").unwrap();
        fs::write(d.join("config/launcher-settings.json"), "default").unwrap();
        fs::write(n.join("instances/p1/instance.json"), "{}").unwrap();
        fs::write(n.join("instances/p1/.minecraft/saves/w/level.dat"), "x").unwrap();
        fs::write(n.join("instances/p1/.minecraft/logs/latest.log"), "x").unwrap();
        seed(&n, &d);
        for _ in 0..50 {
            if d.join("instances/p1/.minecraft/saves/w/level.dat").exists() {
                break;
            }
            std::thread::sleep(std::time::Duration::from_millis(100));
        }
        assert_eq!(fs::read_to_string(d.join("config/launcher-settings.json")).unwrap(), "real");
        assert_eq!(fs::read_to_string(d.join("config-before-import/launcher-settings.json")).unwrap(), "default");
        assert!(d.join("instances/p1/.minecraft/saves/w/level.dat").exists());
        assert!(!d.join("instances/p1/.minecraft/logs").exists());
        // second start: the Tester's own change stays
        fs::write(d.join("config/launcher-settings.json"), "mine").unwrap();
        seed(&n, &d);
        assert_eq!(fs::read_to_string(d.join("config/launcher-settings.json")).unwrap(), "mine");
        fs::remove_dir_all(&base).unwrap();
    }
}

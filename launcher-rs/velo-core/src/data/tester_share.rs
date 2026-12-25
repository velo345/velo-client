//! The Tester launcher uses the normal launcher's data folder: same profiles, settings and account. Testers from before
//! had a data folder of their own; what exists only there moves over once. Nothing in the shared folder is overwritten.
//!
//! Profiles the old Tester had copied from the normal launcher (`config/imported-profiles.txt`) are already in the shared
//! folder (or the player deleted them there). What was made inside such a copy still moves into the original: new
//! screenshots, schematics and replays, and worlds the Tester played (as "<world> (Tester)" next to a world of the same
//! name).

use crate::env::Env;
use std::collections::HashSet;
use std::fs;
use std::io::{Read, Write};
use std::path::Path;
use std::time::UNIX_EPOCH;

/// Folders of a profile whose new entries move from a Tester copy into the original.
const EXTRAS: &[&str] = &["screenshots", "schematics", "replay_recordings"];
const DONE: &str = ".moved-to-shared";
const SKIP: &[&str] = &["imported-profiles.txt", ".imported-from-normal", ".import.lock"];
const TOP_DIRS: &[&str] = &[
    "saved-profiles", "profiles", "capes", "skins", "backgrounds", "crosshairs", "hud-images", "icons", "worldmap", "cloud",
    "lyrics-cache",
];
const TOP_FILES: &[&str] = &["arcade.json", "ai-launch.json", "manifest.json"];

/// Tester builds only; call once at start-up before anything reads a setting. Never fails.
pub fn run(env: &Env) {
    if env.dev {
        adopt(&env.app_dir(), &env.root);
    }
}

pub fn adopt(own: &Path, shared: &Path) {
    if own == shared || !own.is_dir() || own.join(DONE).exists() {
        return;
    }
    let copies: HashSet<String> = fs::read_to_string(own.join("config").join("imported-profiles.txt"))
        .unwrap_or_default()
        .lines()
        .map(|l| l.trim().to_string())
        .collect();
    // when the old Tester took its copy of the normal launcher
    let imported = fs::metadata(own.join("config").join(".imported-from-normal"))
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map_or(0, |d| d.as_millis() as i64);
    let mut complete = true;
    for entry in fs::read_dir(own.join("instances")).into_iter().flatten().flatten() {
        let id = entry.file_name().to_string_lossy().to_string();
        let target = shared.join("instances").join(&id);
        if !entry.path().join("instance.json").is_file() {
            continue;
        }
        let copied = copies.contains(&id);
        if target.is_dir() {
            // the same profile in both (a copy, or a built-in one each launcher made itself): only the Tester's extras
            complete &= merge_copy(own, &entry.path(), &target, if copied { imported } else { 0 });
            continue;
        }
        if copied || target.exists() {
            continue;
        }
        // a rename: instant, worlds included, and never half done
        let moved = fs::create_dir_all(shared.join("instances")).and_then(|_| fs::rename(entry.path(), &target));
        if let Err(e) = moved {
            note(own, &format!("profile {id} not moved (retried next start): {e}"));
            complete = false;
        }
    }
    copy_missing(&own.join("config"), &shared.join("config"));
    for dir in TOP_DIRS {
        copy_missing(&own.join(dir), &shared.join(dir));
    }
    for file in TOP_FILES {
        let (from, to) = (own.join(file), shared.join(file));
        if from.is_file() && !to.exists() {
            let _ = fs::create_dir_all(shared).and_then(|_| fs::copy(from, to));
        }
    }
    if complete {
        let _ = fs::write(own.join(DONE), "moved\n");
    }
}

/// Moves what only the Tester's copy of a profile has into the original. False: something could not be moved.
fn merge_copy(own: &Path, copy: &Path, original: &Path, imported: i64) -> bool {
    let mut complete = true;
    for dir in EXTRAS {
        for e in fs::read_dir(copy.join(dir)).into_iter().flatten().flatten() {
            let to = original.join(dir).join(e.file_name());
            if !to.exists() {
                complete &= move_to(own, &e.path(), &to);
            }
        }
    }
    for world in fs::read_dir(copy.join("saves")).into_iter().flatten().flatten() {
        // an untouched copy stays: it also must not bring back a world deleted in the normal launcher
        let Some(played) = last_played(&world.path()).filter(|p| *p > imported) else { continue };
        let name = world.file_name().to_string_lossy().to_string();
        let mut to = original.join("saves").join(&name);
        if to.exists() {
            if last_played(&to) == Some(played) {
                continue;
            }
            to = original.join("saves").join(format!("{name} (Tester)"));
            if to.exists() {
                continue;
            }
        }
        complete &= move_to(own, &world.path(), &to);
    }
    complete
}

fn move_to(own: &Path, from: &Path, to: &Path) -> bool {
    let moved = to.parent().map_or(Ok(()), fs::create_dir_all).and_then(|_| fs::rename(from, to));
    if let Err(e) = &moved {
        note(own, &format!("{} not moved (retried next start): {e}", from.display()));
    }
    moved.is_ok()
}

/// `LastPlayed` of a world's `level.dat` (milliseconds): gzipped NBT, a long tag found by its name.
fn last_played(world: &Path) -> Option<i64> {
    const TAG: &[u8] = b"\x04\x00\x0aLastPlayed";
    let mut data = Vec::new();
    flate2::read::GzDecoder::new(fs::File::open(world.join("level.dat")).ok()?).read_to_end(&mut data).ok()?;
    let at = data.windows(TAG.len()).position(|w| w == TAG)? + TAG.len();
    Some(i64::from_be_bytes(data.get(at..at + 8)?.try_into().ok()?))
}

/// What went wrong, for people who wonder why a profile is missing: logs/tester-import.log
fn note(own: &Path, line: &str) {
    let _ = fs::create_dir_all(own.join("logs"));
    if let Ok(mut f) = fs::OpenOptions::new().create(true).append(true).open(own.join("logs").join("tester-import.log")) {
        let _ = writeln!(f, "{line}");
    }
}

/// Copies the files that don't exist in the target yet. Unreadable files are skipped.
fn copy_missing(from: &Path, to: &Path) {
    let Ok(entries) = fs::read_dir(from) else { return };
    if fs::create_dir_all(to).is_err() {
        return;
    }
    for e in entries.flatten() {
        let name = e.file_name();
        if SKIP.contains(&name.to_string_lossy().as_ref()) {
            continue;
        }
        let target = to.join(&name);
        let Ok(kind) = e.file_type() else { continue };
        if kind.is_dir() {
            copy_missing(&e.path(), &target);
        } else if kind.is_file() && !target.exists() {
            let _ = fs::copy(e.path(), target);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn put(dir: &Path, file: &str, text: &str) {
        let path = dir.join(file);
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(path, text).unwrap();
    }

    fn world(dir: &Path, name: &str, played: i64) {
        let mut nbt = b"\x0a\x00\x00\x04\x00\x0aLastPlayed".to_vec();
        nbt.extend(played.to_be_bytes());
        let path = dir.join("saves").join(name);
        fs::create_dir_all(&path).unwrap();
        let mut out = flate2::write::GzEncoder::new(fs::File::create(path.join("level.dat")).unwrap(), Default::default());
        out.write_all(&nbt).unwrap();
        out.finish().unwrap();
    }

    #[test]
    fn what_was_made_in_a_copy_moves_into_the_original() {
        let base = std::env::temp_dir().join(format!("velo-merge-{}", crate::files::uuid()));
        let (own, shared) = (base.join("tester"), base.join("normal"));
        put(&own, "config/imported-profiles.txt", "pvp\n");
        put(&own, "config/.imported-from-normal", "imported\n");
        let later = i64::MAX / 2;
        let (copy, original) = (own.join("instances/pvp"), shared.join("instances/pvp"));
        put(&copy, "instance.json", "copy");
        put(&original, "instance.json", "normal");
        put(&copy, "screenshots/new.png", "new");
        put(&copy, "screenshots/same.png", "tester");
        put(&original, "screenshots/same.png", "normal");
        world(&original, "both", 100);
        world(&copy, "both", later);
        world(&copy, "made-in-tester", later);
        world(&original, "untouched", 100);
        world(&copy, "untouched", 100);
        world(&copy, "deleted-in-normal", 100);
        // the same id in both without being a copy: every world the Tester played in it is its own
        put(&own, "instances/built-in/instance.json", "tester");
        put(&shared, "instances/built-in/instance.json", "normal");
        world(&own.join("instances/built-in"), "mine", 100);

        adopt(&own, &shared);

        assert_eq!(fs::read_to_string(original.join("instance.json")).unwrap(), "normal");
        assert_eq!(fs::read_to_string(original.join("screenshots/same.png")).unwrap(), "normal");
        assert!(original.join("screenshots/new.png").is_file());
        assert_eq!(last_played(&original.join("saves/both")), Some(100));
        assert_eq!(last_played(&original.join("saves/both (Tester)")), Some(later));
        assert!(original.join("saves/made-in-tester/level.dat").is_file());
        assert!(!original.join("saves/untouched (Tester)").exists());
        assert!(!original.join("saves/deleted-in-normal").exists());
        assert!(shared.join("instances/built-in/saves/mine/level.dat").is_file());
        assert_eq!(fs::read_to_string(shared.join("instances/built-in/instance.json")).unwrap(), "normal");
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn tester_only_things_move_and_nothing_is_overwritten() {
        let base = std::env::temp_dir().join(format!("velo-share-{}", crate::files::uuid()));
        let (own, shared) = (base.join("tester"), base.join("normal"));
        put(&shared, "config/settings.json", "normal");
        put(&shared, "instances/pvp/instance.json", "normal");
        put(&own, "config/settings.json", "tester");
        put(&own, "config/extra.json", "tester");
        put(&own, "config/imported-profiles.txt", "deleted-in-normal\n");
        put(&own, "instances/pvp/instance.json", "tester");
        put(&own, "instances/mine/instance.json", "tester");
        put(&own, "instances/mine/saves/w/level.dat", "world");
        put(&own, "instances/deleted-in-normal/instance.json", "old copy");

        adopt(&own, &shared);

        assert_eq!(fs::read_to_string(shared.join("config/settings.json")).unwrap(), "normal");
        assert_eq!(fs::read_to_string(shared.join("config/extra.json")).unwrap(), "tester");
        assert_eq!(fs::read_to_string(shared.join("instances/pvp/instance.json")).unwrap(), "normal");
        assert!(shared.join("instances/mine/saves/w/level.dat").is_file());
        assert!(!shared.join("instances/deleted-in-normal").exists());
        assert!(own.join("instances/pvp/instance.json").is_file());
        // once only: a profile deleted afterwards stays deleted
        put(&own, "instances/later/instance.json", "tester");
        adopt(&own, &shared);
        assert!(!shared.join("instances/later").exists());
        fs::remove_dir_all(&base).unwrap();
    }
}

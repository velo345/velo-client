//! LiveSwitch by urivo (turns mods on and off while the game runs), preinstalled with their written permission.
//!
//! The jar is not part of this repository: it comes from the launcher's resources, `liveswitch/<game version>.jar`.
//! A player who disables or deletes it keeps it that way, a crash that points at it switches it off for that profile,
//! and a file `liveswitch/off` in the resources takes it out everywhere.

use crate::env::Env;
use crate::log;
use crate::version::GameVersion;
use anyhow::Result;
use std::path::{Path, PathBuf};

pub const JAR: &str = "liveswitch-velo.jar";

/// Defaults for a profile that has no LiveSwitch settings yet. Velo has its own buttons, and the launcher writes jars into
/// `mods/` itself, which must not get loaded into a running game on their own. `standbyDisabledMods` (0.3.0) loads
/// disabled mods at start so they can be switched on instantly - a disabled Lithium next to C2ME crashed the game that way.
const DEFAULT_CONFIG: &str =
    "{\n  \"menuButton\": false,\n  \"autoLoadNewMods\": false,\n  \"standbyDisabledMods\": false\n}\n";

/// Puts LiveSwitch into the profile, or leaves it out. Never fails a launch.
pub fn install(env: &Env, game_dir: &Path, mods_dir: &Path, version: &GameVersion) {
    if let Err(e) = run(&env.resources.join("liveswitch"), game_dir, mods_dir, version.id) {
        log::warn(format!("Couldn't set up LiveSwitch - starting without changes: {e:#}"));
    }
}

fn run(resources: &Path, game_dir: &Path, mods_dir: &Path, version: &str) -> Result<()> {
    let target = mods_dir.join(JAR);
    let disabled = mods_dir.join(format!("{JAR}.disabled"));
    // written at every start with LiveSwitch: says it was installed once, and when the last game began
    let marker = game_dir.join("config").join("velo-client").join("liveswitch.txt");
    if resources.join("off").exists() {
        if target.is_file() {
            std::fs::remove_file(&target)?;
            let _ = std::fs::remove_file(&marker);
            log::info("LiveSwitch is switched off for now - taken out of this profile");
        }
        return Ok(());
    }
    let source = resources.join(format!("{version}.jar"));
    if !source.is_file() || disabled.exists() || (!target.exists() && marker.exists()) {
        return Ok(());
    }
    if target.exists() && crashed_in_it(game_dir, &marker) {
        std::fs::rename(&target, &disabled)?;
        log::warn("The last crash points at LiveSwitch - it is switched off for this profile");
        return Ok(());
    }
    if let Some(own) = other_copy(mods_dir) {
        if target.is_file() {
            std::fs::remove_file(&target)?;
        }
        log::info(format!("Using the LiveSwitch already in this profile ({})", own.display()));
        return Ok(());
    }
    if std::fs::read(&source)? != std::fs::read(&target).unwrap_or_default() {
        std::fs::create_dir_all(mods_dir)?;
        std::fs::copy(&source, &target)?;
    }
    let config = game_dir.join("config").join("liveswitch.json");
    if !config.exists() {
        std::fs::create_dir_all(game_dir.join("config"))?;
        std::fs::write(config, DEFAULT_CONFIG)?;
    } else {
        keep_disabled_mods_out(&config)?;
    }
    std::fs::create_dir_all(game_dir.join("config").join("velo-client"))?;
    std::fs::write(marker, "installed by Velo\n")?;
    Ok(())
}

/// Settings from before LiveSwitch 0.3.0 get the new switch added; a value that is already there stays.
fn keep_disabled_mods_out(config: &Path) -> Result<()> {
    let Ok(mut json) = serde_json::from_slice::<serde_json::Value>(&std::fs::read(config)?) else { return Ok(()) };
    let Some(settings) = json.as_object_mut() else { return Ok(()) };
    if !settings.contains_key("standbyDisabledMods") {
        settings.insert("standbyDisabledMods".into(), false.into());
        std::fs::write(config, serde_json::to_string_pretty(&json)? + "\n")?;
    }
    Ok(())
}

/// Mods removed in the game's mod screen whose files were still in use then (`config/velo-client/remove-mods.txt`, one
/// file name per line): moved to the profile's `backups/mods` before the game starts.
pub fn remove_marked(game_dir: &Path, mods_dir: &Path) {
    let list = game_dir.join("config").join("velo-client").join("remove-mods.txt");
    let Ok(names) = std::fs::read_to_string(&list) else { return };
    let backups = game_dir.join("backups").join("mods");
    for name in names.lines().map(str::trim) {
        // a bare jar name: nothing that could point outside the mods folder
        if !name.ends_with(".jar") || name.contains(['/', '\\']) {
            continue;
        }
        for file in [mods_dir.join(name), mods_dir.join(format!("{name}.disabled"))] {
            if file.is_file() {
                let moved = std::fs::create_dir_all(&backups).and_then(|_| std::fs::rename(&file, backups.join(name)));
                if let Err(e) = moved {
                    log::warn(format!("Couldn't move {name} out of the profile: {e}"));
                }
            }
        }
    }
    let _ = std::fs::remove_file(list);
}

/// A LiveSwitch jar the player put there themselves.
fn other_copy(mods_dir: &Path) -> Option<PathBuf> {
    std::fs::read_dir(mods_dir).ok()?.flatten().map(|e| e.path()).find(|p| {
        let name = p.file_name().and_then(|n| n.to_str()).unwrap_or_default().to_lowercase();
        name != JAR && name.ends_with(".jar") && name.starts_with("liveswitch")
    })
}

/// A crash report written since the last start whose first frame outside the game and its libraries is LiveSwitch's.
fn crashed_in_it(game_dir: &Path, marker: &Path) -> bool {
    let Ok(since) = std::fs::metadata(marker).and_then(|m| m.modified()) else { return false };
    let Ok(reports) = std::fs::read_dir(game_dir.join("crash-reports")) else { return false };
    reports
        .flatten()
        .filter(|e| e.metadata().and_then(|m| m.modified()).is_ok_and(|t| t > since))
        .filter_map(|e| std::fs::read_to_string(e.path()).ok())
        .any(|report| points_at_it(&report))
}

fn points_at_it(report: &str) -> bool {
    const PLUMBING: [&str; 7] = ["java.", "jdk.", "sun.", "net.minecraft.", "com.mojang.", "net.fabricmc.", "org.spongepowered."];
    report
        .lines()
        .filter_map(|l| l.trim_start().strip_prefix("at "))
        .map(|frame| frame.rsplit('/').next().unwrap_or(frame))
        .find(|frame| !PLUMBING.iter().any(|p| frame.starts_with(p)))
        .is_some_and(|frame| frame.starts_with("dev.liveswitch."))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn scratch() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("velo-liveswitch-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("res")).unwrap();
        std::fs::create_dir_all(dir.join("game/mods")).unwrap();
        std::fs::write(dir.join("res/1.21.11.jar"), b"jar one").unwrap();
        dir
    }

    #[test]
    fn installs_respects_the_player_and_switches_off() {
        let dir = scratch();
        let (res, game, mods) = (dir.join("res"), dir.join("game"), dir.join("game/mods"));
        run(&res, &game, &mods, "26.2").unwrap();
        assert!(!mods.join(JAR).exists(), "no jar for that version");
        run(&res, &game, &mods, "1.21.11").unwrap();
        assert!(mods.join(JAR).exists());
        let config = game.join("config/liveswitch.json");
        assert!(std::fs::read_to_string(&config).unwrap().contains("\"standbyDisabledMods\": false"));
        std::fs::write(&config, "{\"menuButton\": true}").unwrap();
        run(&res, &game, &mods, "1.21.11").unwrap();
        let updated = std::fs::read_to_string(&config).unwrap();
        assert!(updated.contains("\"menuButton\": true") && updated.contains("\"standbyDisabledMods\": false"), "{updated}");
        std::fs::remove_file(mods.join(JAR)).unwrap();
        run(&res, &game, &mods, "1.21.11").unwrap();
        assert!(!mods.join(JAR).exists(), "deleted by the player stays deleted");
        std::fs::remove_file(game.join("config/velo-client/liveswitch.txt")).unwrap();
        run(&res, &game, &mods, "1.21.11").unwrap();
        std::fs::write(res.join("off"), b"").unwrap();
        run(&res, &game, &mods, "1.21.11").unwrap();
        assert!(!mods.join(JAR).exists(), "switched off for everyone");
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn marked_mods_leave_and_only_mods() {
        let dir = std::env::temp_dir().join(format!("velo-remove-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("mods")).unwrap();
        std::fs::create_dir_all(dir.join("config/velo-client")).unwrap();
        std::fs::write(dir.join("mods/a.jar.disabled"), b"a").unwrap();
        std::fs::write(dir.join("mods/b.jar"), b"b").unwrap();
        std::fs::write(dir.join("options.txt"), b"keep").unwrap();
        std::fs::write(dir.join("config/velo-client/remove-mods.txt"), "a.jar\n../options.txt\n").unwrap();
        remove_marked(&dir, &dir.join("mods"));
        assert!(dir.join("backups/mods/a.jar").is_file());
        assert!(dir.join("mods/b.jar").is_file() && dir.join("options.txt").is_file());
        assert!(!dir.join("config/velo-client/remove-mods.txt").exists());
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn only_its_own_crashes_count() {
        let ours = "java.lang.NullPointerException\n\tat java.base/java.util.Objects.requireNonNull(Objects.java:1)\n\tat knot//dev.liveswitch.core.live.LiveSwitcher.turnOff(LiveSwitcher.java:9)\n";
        let theirs = "java.lang.NullPointerException\n\tat knot//com.example.mod.Thing.run(Thing.java:2)\n\tat knot//dev.liveswitch.core.live.LiveSwitcher.turnOff(LiveSwitcher.java:9)\n";
        assert!(points_at_it(ours));
        assert!(!points_at_it(theirs));
    }
}

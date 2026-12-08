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
/// `mods/` itself, which must not get loaded into a running game on their own.
const DEFAULT_CONFIG: &str = "{\n  \"menuButton\": false,\n  \"autoLoadNewMods\": false\n}\n";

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
    }
    std::fs::create_dir_all(game_dir.join("config").join("velo-client"))?;
    std::fs::write(marker, "installed by Velo\n")?;
    Ok(())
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
        assert!(std::fs::read_to_string(game.join("config/liveswitch.json")).unwrap().contains("menuButton"));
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
    fn only_its_own_crashes_count() {
        let ours = "java.lang.NullPointerException\n\tat java.base/java.util.Objects.requireNonNull(Objects.java:1)\n\tat knot//dev.liveswitch.core.live.LiveSwitcher.turnOff(LiveSwitcher.java:9)\n";
        let theirs = "java.lang.NullPointerException\n\tat knot//com.example.mod.Thing.run(Thing.java:2)\n\tat knot//dev.liveswitch.core.live.LiveSwitcher.turnOff(LiveSwitcher.java:9)\n";
        assert!(points_at_it(ours));
        assert!(!points_at_it(theirs));
    }
}

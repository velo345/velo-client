//! `util/ScreenshotFolder` (the game's): where F2 screenshots go - the normal Minecraft folder's `screenshots/` by
//! default, or each Velo instance's own (`config/screenshots.json`, `{"folder": "minecraft" | "instance"}`).

use crate::env::Env;
use crate::files::{self, read_object};
use crate::gson::{self, Tree};
use std::path::PathBuf;

fn file(env: &Env) -> PathBuf {
    env.config().join("screenshots.json")
}

/// True = the Minecraft folder (the default), false = the Velo instance.
pub fn use_minecraft_folder(env: &Env) -> bool {
    read_object(&file(env)).text("folder").as_deref() != Some("instance")
}

pub fn set_use_minecraft_folder(env: &Env, minecraft: bool) {
    let json = serde_json::json!({ "folder": if minecraft { "minecraft" } else { "instance" } });
    if let Ok(text) = gson::compact(&json) {
        // best effort
        let _ = files::write_in(&file(env), text);
    }
}

/// The standard Minecraft folder of this OS (may not exist): `%APPDATA%\.minecraft`,
/// `~/Library/Application Support/minecraft` or `~/.minecraft`.
pub fn minecraft_dir() -> PathBuf {
    let home = PathBuf::from(std::env::var_os(if cfg!(windows) { "USERPROFILE" } else { "HOME" }).unwrap_or_default());
    if cfg!(windows) {
        match std::env::var_os("APPDATA") {
            Some(v) if !v.is_empty() => PathBuf::from(v).join(".minecraft"),
            _ => home.join("AppData").join("Roaming").join(".minecraft"),
        }
    } else if cfg!(target_os = "macos") {
        home.join("Library").join("Application Support").join("minecraft")
    } else {
        home.join(".minecraft")
    }
}

/// The Minecraft folder's `screenshots/` when the game saves there (the setting), else None.
pub fn minecraft_screenshots(env: &Env) -> Option<PathBuf> {
    use_minecraft_folder(env).then(|| minecraft_dir().join("screenshots"))
}

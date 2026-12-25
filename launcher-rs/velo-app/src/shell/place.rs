//! Which place stands behind the launcher: the one the game captured where you left the server Play leads to, else the
//! bundled one (no capture yet, or Play opens the title screen).

use crate::data;
use sha2::{Digest, Sha256};
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;
use velo_core::env::EnvRef;
use velo_ui::place::{assets::Assets, mesh, scene::Scene, PlaceView};
use velo_ui::prelude::*;

/// The grove, which is also the cherry background.
const DEFAULT: &[u8] = include_bytes!("default.scene");

/// The built-in place behind a background other than the grove (`places/make_places.py` writes these).
fn built(id: &str) -> Option<&'static [u8]> {
    Some(match id {
        "nether" => include_bytes!("places/nether.scene"),
        "end" => include_bytes!("places/end.scene"),
        "reef" => include_bytes!("places/reef.scene"),
        "trial" => include_bytes!("places/trial.scene"),
        "snow" => include_bytes!("places/snow.scene"),
        _ => return None,
    })
}

/// What the Home headline says about the place on screen.
#[derive(Clone, Default, PartialEq)]
pub struct About {
    /// The server's name; empty for the title screen.
    pub server: Option<String>,
    /// When you left there (epoch millis), if this is your own capture.
    pub left: Option<i64>,
}

/// The mod's id of a place: the first 10 bytes of SHA-256 of `server:<address>`.
pub fn id_of_server(address: &str) -> String {
    let digest = Sha256::digest(format!("server:{}", address.to_lowercase()).as_bytes());
    digest[..10].iter().map(|b| format!("{b:02x}")).collect()
}

fn capture(env: &EnvRef, address: &str) -> Option<PathBuf> {
    let dir = env.config().join("lobby");
    let address = address.trim();
    // the game names a server as you joined it: with or without the default port
    let bare = address.strip_suffix(":25565").unwrap_or(address);
    [address.to_string(), bare.to_string(), format!("{bare}:25565")]
        .iter()
        .map(|a| dir.join(format!("{}.scene", id_of_server(a))))
        .find(|p| p.is_file())
}

fn stamp(path: &Path) -> u128 {
    std::fs::metadata(path).and_then(|m| m.modified()).ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map_or(0, |d| d.as_millis())
}

/// Names the scene that is on screen. Only the scene counts, not the version whose textures draw it: switching to a
/// profile that leads to the same place must leave it standing instead of swapping it for itself.
fn scene_key(own: Option<&Path>) -> String {
    own.map_or_else(|| "default".to_string(), |p| format!("{}@{}", p.display(), stamp(p)))
}

/// The game jar whose textures draw the place: the profile's version, else the newest one installed.
pub fn jar(env: &EnvRef, wanted: &str) -> Option<PathBuf> {
    let own = env.client_jar(wanted);
    if own.is_file() {
        return Some(own);
    }
    let versions = std::fs::read_dir(env.game_data().join("versions")).ok()?;
    let key = |name: &str| name.split(['.', '-']).map(|p| p.parse::<u32>().unwrap_or(0)).collect::<Vec<_>>();
    let mut found: Vec<(Vec<u32>, PathBuf)> = versions
        .flatten()
        .filter_map(|e| {
            let name = e.file_name().to_string_lossy().into_owned();
            let jar = env.client_jar(&name);
            // releases only: their textures have the names the scenes use
            (name.chars().all(|c| c.is_ascii_digit() || c == '.') && jar.is_file()).then(|| (key(&name), jar))
        })
        .collect();
    found.sort();
    found.pop().map(|f| f.1)
}

/// Leaves the scene on screen for the game, whose title screen shows the same one: `fixed.scene` for a world picked in
/// the settings, else `match.scene` (the game moves on from that one once you have played somewhere).
fn hand_over(env: &EnvRef, own: Option<&Path>, fallback: &[u8], fixed: bool) {
    let read = own.and_then(|p| std::fs::read(p).ok()).filter(|b| Scene::read(b).is_ok());
    let bytes = read.as_deref().unwrap_or(fallback);
    let dir = env.config().join("lobby").join("launch");
    let (name, other) = if fixed { ("fixed.scene", "match.scene") } else { ("match.scene", "fixed.scene") };
    let _ = std::fs::remove_file(dir.join(other));
    let file = dir.join(name);
    if std::fs::read(&file).is_ok_and(|old| old == bytes) {
        return;
    }
    let part = dir.join("scene.part");
    if std::fs::create_dir_all(&dir).and_then(|()| std::fs::write(&part, bytes)).is_ok() {
        let _ = std::fs::rename(&part, &file);
    }
}

/// Puts the place for `address` (empty or None = title screen) into `view`; `version` picks the textures. `world` is the
/// background of the settings: `picked` there, it stands instead of your capture; the profile's own one only where
/// nothing was captured. None when nothing can draw it (no game installed yet).
pub fn show(ui: &mut Ui, env: &EnvRef, view: &PlaceView, address: Option<&str>, version: &str, world: &'static str, picked: bool) -> Option<About> {
    let address = address.map(str::trim).filter(|a| !a.is_empty());
    let own = address.filter(|_| !picked).and_then(|a| capture(env, a));
    let mut about = About { server: address.map(|a| data::server_name_for(env, a)), left: None };
    if let Some(path) = &own {
        about.left = std::fs::metadata(path).and_then(|m| m.modified()).ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map(|d| d.as_millis() as i64);
    }
    // the grove keeps the default key: picking it must not swap it for itself
    let place = built(world).filter(|_| own.is_none());
    hand_over(env, own.as_deref(), place.unwrap_or(DEFAULT), picked);
    let jar = jar(env, version)?;
    let key = if place.is_some() { format!("world:{world}") } else { scene_key(own.as_deref()) };
    view.load(ui, &key, move || {
        let scene = own
            .and_then(|p| std::fs::read(p).ok())
            .and_then(|bytes| Scene::read(&bytes).ok())
            .map_or_else(|| Scene::read(place.unwrap_or(DEFAULT)), Ok)?;
        let mut assets = Assets::open(&jar)?;
        Ok(mesh::build(&scene, &mut assets))
    });
    Some(about)
}

/// "yesterday, 23:14"
pub fn ago(millis: i64) -> String {
    use chrono::{Local, TimeZone};
    let Some(at) = Local.timestamp_millis_opt(millis).single() else { return String::new() };
    let days = (Local::now().date_naive() - at.date_naive()).num_days();
    match days {
        0 => format!("today, {}", at.format("%H:%M")),
        1 => format!("yesterday, {}", at.format("%H:%M")),
        2..=6 => format!("on {}", at.format("%A")),
        _ => format!("on {}", at.format("%-d %b")),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn server_ids_match_the_mod() {
        assert_eq!(id_of_server("Play.Example.net"), id_of_server("play.example.net"));
        assert_eq!(id_of_server("play.example.net").len(), 20);
    }

    #[test]
    fn bundled_place_reads() {
        assert!(Scene::read(DEFAULT).is_ok());
    }

    #[test]
    fn every_background_has_its_place() {
        for world in &velo_ui::world::ALL {
            let scene = Scene::read(built(world.id).unwrap_or(DEFAULT)).unwrap();
            assert!(scene.blocks.iter().all(|&b| (b as usize) < scene.palette.len()), "{}", world.id);
            assert_eq!(built(world.id).is_none(), world.id == "cherry", "{}", world.id);
        }
    }
}

//! `world/WorldScanner`: the singleplayer worlds in a profile's `saves/`, newest-played first.

use super::{nbt, Gamemode, WorldInfo};
use crate::files;
use std::path::{Path, PathBuf};

pub fn list(saves_dir: &Path) -> Vec<WorldInfo> {
    if !saves_dir.is_dir() {
        return Vec::new();
    }
    let mut worlds: Vec<WorldInfo> =
        files::list(saves_dir).iter().filter(|p| p.is_dir()).filter_map(|p| read_world(p)).collect();
    worlds.sort_by(|a, b| b.last_played_epoch_millis.cmp(&a.last_played_epoch_millis));
    worlds
}

fn read_world(dir: &Path) -> Option<WorldInfo> {
    let level_dat = dir.join("level.dat");
    if !level_dat.is_file() {
        return None;
    }
    // a corrupt level.dat only hides this one world
    let root = nbt::read_gzip_compound(std::fs::File::open(level_dat).ok()?).ok()?;
    let empty = nbt::Compound::new();
    let data = nbt::compound(&root, "Data").unwrap_or(&empty);
    let folder_name = files::name(dir);
    let icon = dir.join("icon.png");
    Some(WorldInfo {
        level_name: nbt::string(data, "LevelName", &folder_name),
        gamemode: Gamemode::from_id(nbt::int_value(data, "GameType", 0)),
        hardcore: nbt::byte_as_boolean(data, "hardcore", false),
        icon_file: icon.is_file().then_some(icon),
        last_played_epoch_millis: data.get("LastPlayed").and_then(nbt::Tag::as_long).unwrap_or(0),
        folder_name,
    })
}

pub fn datapacks_dir(world_dir: &Path) -> PathBuf {
    world_dir.join("datapacks")
}

//! The Java package `world`: `NbtReader`, `WorldInfo`, `WorldScanner`, `WorldImporter`.

pub mod importer;
pub mod nbt;
pub mod scanner;

use std::path::PathBuf;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Gamemode {
    Survival,
    Creative,
    Adventure,
    Spectator,
}

impl Gamemode {
    pub fn from_id(id: i32) -> Gamemode {
        match id {
            1 => Gamemode::Creative,
            2 => Gamemode::Adventure,
            3 => Gamemode::Spectator,
            _ => Gamemode::Survival,
        }
    }

    pub fn display_name(self) -> &'static str {
        match self {
            Gamemode::Survival => "Survival",
            Gamemode::Creative => "Creative",
            Gamemode::Adventure => "Adventure",
            Gamemode::Spectator => "Spectator",
        }
    }
}

/// One singleplayer world folder in a profile's `saves/`, as read from its `level.dat`.
#[derive(Clone, Debug, PartialEq)]
pub struct WorldInfo {
    pub folder_name: String,
    pub level_name: String,
    pub gamemode: Gamemode,
    pub hardcore: bool,
    pub icon_file: Option<PathBuf>,
    pub last_played_epoch_millis: i64,
}

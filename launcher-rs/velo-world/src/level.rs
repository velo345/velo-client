//! Mirrors `Level`: a place you can be in Velo World. Rows grow downwards.

use crate::jmap::JMap;

/// Java's level id strings: "world" and "dungeon0".."dungeon2".
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum LevelId {
    World,
    Dungeon(usize),
}

impl LevelId {
    pub fn name(self) -> String {
        match self {
            LevelId::World => "world".into(),
            LevelId::Dungeon(i) => format!("dungeon{i}"),
        }
    }

    /// `WorldGame.levelById`: anything that isn't a dungeon is the overworld. `None` for a broken dungeon id.
    pub fn parse(id: &str) -> Option<LevelId> {
        match id.strip_prefix("dungeon") {
            Some(n) => n.parse::<usize>().ok().filter(|&i| i < 3).map(LevelId::Dungeon),
            None => Some(LevelId::World),
        }
    }
}

pub fn key(x: i32, y: i32) -> i64 {
    ((x as i64) << 32) | (y as u32 as i64)
}

pub fn key_x(key: i64) -> i32 {
    (key >> 32) as i32
}

pub fn key_y(key: i64) -> i32 {
    key as i32
}

pub trait Level {
    fn id(&self) -> LevelId;
    fn get(&self, x: i32, y: i32) -> i32;
    /// Sets a block and remembers it as an edit.
    fn set(&mut self, x: i32, y: i32, id: i32);
    fn height(&self) -> i32;
    /// False for dungeons: no sky light, no daylight.
    fn outdoors(&self) -> bool;
    /// The back wall behind a non-solid tile, or 0 for open sky.
    fn wall_at(&self, x: i32, y: i32) -> i32;
    /// A decoration drawn at an empty tile (see `items::decor`), or -1.
    fn decor_at(&self, x: i32, y: i32) -> i32;
    /// Light that is always there (0..1).
    fn ambient(&self) -> f64 {
        0.07
    }
    /// Every block changed since generation, by `key` (what gets saved and sent to party members).
    fn edits(&self) -> &JMap<i64, i32>;
    fn edits_mut(&mut self) -> &mut JMap<i64, i32>;
}

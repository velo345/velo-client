//! `instance/BuiltinIcons`, the data part: the fixed glyph ids, their pictures and when a tile turns white with a
//! black glyph. (Drawing the tile is the UI's job.)

use crate::env::Env;
use std::path::PathBuf;

pub const DEFAULT: &str = "diamond";

/// (Java's `Set.of` order is random per start; this is the order the source lists them in.)
pub const IDS: [&str; 10] = ["diamond", "sword", "shield", "star", "potion", "compass", "book", "flame", "anvil", "skull"];

pub fn resolve(id: &str) -> &str {
    if IDS.contains(&id) {
        id
    } else {
        DEFAULT
    }
}

pub fn image_file(env: &Env, id: &str) -> PathBuf {
    env.resources.join("images").join("icons").join(format!("{}.png", resolve(id)))
}

/// A (nearly) white accent made the white glyph vanish: such a tile is plain white with a `#111111` glyph.
pub fn is_light(rgb: i32) -> bool {
    crate::theme::luminance(rgb) > 0.65
}

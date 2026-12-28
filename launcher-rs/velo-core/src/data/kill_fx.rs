//! `data/KillFxCatalog`: the Store's kill effects, which one is worn and in which colour (`cosmetics-killfx.json`,
//! shared with the game). Names and descriptions generated from the Java file.

use crate::data::{velo_paths, wings};
use crate::env::Env;
use crate::files::{read_object, Listeners};
use crate::gson::{self, Tree};
use crate::shared::fx_colors::{self, Settings};
use anyhow::Result;
use serde_json::{json, Value};
use std::path::PathBuf;

pub const ITEM_PREFIX: &str = "killfx_";

/// (id, name, description) in Store order.
const FALLBACK: &[(&str, &str, &str)] = &[
    ("shatter", "Shatter", "Your victim bursts into glowing crystal shards that fly out, bounce and fade."),
    ("orbital", "Orbital Strike", "A target ring locks on, then a beam from the sky slams down and scorches the ground."),
    ("blackhole", "Black Hole", "A black hole opens where they fell, swallows everything around it and collapses with a bang."),
    ("phoenix", "Phoenix", "A column of fire roars up and a phoenix bursts out of it, wings beating, soaring away in sparks."),
    ("reaper", "Soul Reaper", "A scythe slashes twice and the soul is torn out of its chains, rising away."),
    ("glitch", "Glitch", "The body breaks up into pixels that glitch and float away, with binary rain and scan lines."),
    ("supernova", "Supernova", "A star collapses, then explodes - rays, shock shells and a glowing nebula."),
    ("frostbite", "Frostbite", "Ice spikes erupt around the body, freeze it in a crystal and shatter."),
    ("meteor", "Meteor", "A burning meteor streaks down and smashes a crater, throwing rocks and smoke."),
    ("tornado", "Tornado", "A whirlwind spins up out of the ground, lifting debris, and blows apart."),
    ("grave", "R.I.P.", "A gravestone rises out of the ground among candles and flowers, and a bell tolls."),
    ("thunder", "Thunder God", "Three forked lightning bolts strike and arcs crawl over the ground."),
    ("shadow", "Shadow", "Shadow tendrils burst out of the ground and drag them down into dark smoke, red eyes watching."),
    ("katana", "Katana", "Three katana slashes cross in a flash and the body bursts into cherry blossoms."),
    ("jackpot", "Jackpot", "7-7-7 pops up and a fountain of coins rains down."),
    ("voxelbreak", "Voxel Break", "Your victim breaks into chunky cubes that burst apart, bounce over the ground and blink out."),
    ("lineclear", "Line Clear", "Three block pieces drop into place where they fell, the rows flash and clear one by one."),
    ("cuberocket", "Block Rocket", "A cube ducks, shoots up on a dotted trail and bursts into a square of cubes."),
    ("gg", "GG", "A blocky GG spins up out of the ground, swings to a stop and comes apart square by square."),
    ("vortex", "Cube Vortex", "Their cubes are pulled in a spiral into one spinning cube, which squeezes tight and pops into eight."),
    ("nuke", "Pixel Nuke", "A bomb whistles down and a pixel mushroom cloud swells up, glows out and breaks into puffs of smoke."),
    ("hellfire", "Hellfire", "Pillars of pixel fire burst out of the ground and a laughing skull rises out of the flames."),
    ("maneater", "Man-Eater", "A giant flytrap shoots out of the ground, snaps shut, chews and spits out the crumbs."),
    ("tsunami", "Tidal Wave", "A pixel wave swells up, curls over and crashes down on your victim in a fountain of foam."),
    ("combo", "Blade Combo", "Three quick slashes, a heartbeat of silence, then one huge cut."),
    ("bonk", "Bonk", "A mallet as tall as a house slams down and stars circle over the spot."),
    ("zapped", "Zapped", "A storm cloud rolls in, strikes again and again and ends in one big blast."),
    ("abducted", "Abducted", "A saucer lowers its beam, drops off a cow and is gone."),
    ("highscore", "High Score", "An arcade ship drops in, opens fire and takes the points."),
    ("ascended", "Ascended", "Light falls from the sky and their soul flies up in it, with wings, a halo and a smile."),
    ("samurai", "Samurai", "Three katana cuts in a blink, the blade gleams and cherry petals burst out."),
    ("sevens", "Lucky Sevens", "A slot machine pops up, stops on 7 7 7 and showers the spot with coins."),
    ("shark", "Shark Bite", "A shark shoots up out of the ground, snaps its jaws shut and dives again."),
    ("swordrain", "Sword Rain", "Swords rain from the sky and stick in the ground, a giant one last."),
    ("volcano", "Volcano", "A volcano pushes up through the ground, erupts and hurls lava all around."),
    ("kraken", "Kraken", "Four tentacles break out of the ground, sway and slam down together."),
    ("fireworks", "Pixel Fireworks", "Rockets whistle up and burst into pixel stars, the biggest one last."),
];

/// The free kill effects, played by the game's Kill Effects module: (id, name). Always yours.
pub const FREE: &[(&str, &str)] = &[
    ("free_lightning", "Lightning Strike"),
    ("free_burst", "Color Burst"),
    ("free_soul", "Soul Implosion"),
    ("free_totem", "Totem Shatter"),
    ("free_firework", "Firework Salute"),
    ("free_void", "Void Pull"),
    ("free_surge", "Electric Surge"),
    ("free_confetti", "Confetti Rain"),
];

pub fn ids() -> impl Iterator<Item = &'static str> {
    FALLBACK.iter().map(|f| f.0)
}

#[derive(Clone, Debug, PartialEq)]
pub struct KillFxType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub price: i32,
    pub in_store: bool,
    pub accent: String,
}

impl KillFxType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }
}

pub fn all(env: &Env) -> Vec<KillFxType> {
    let server = wings::server_items(env, "killfx");
    FALLBACK
        .iter()
        .map(|(id, name, description)| {
            let item = format!("{ITEM_PREFIX}{id}");
            let accent = format!("#{:06x}", fx_colors::kill_fx_accent(id, &Settings::default()).unwrap_or(0));
            match server.iter().find(|o| o.text("id").as_deref() == Some(item.as_str())) {
                None => KillFxType {
                    id: id.to_string(),
                    name: name.to_string(),
                    description: description.to_string(),
                    price: 1800,
                    in_store: false,
                    accent,
                },
                Some(o) => KillFxType {
                    id: id.to_string(),
                    name: o.str_or("name", name),
                    description: o.str_or("description", description),
                    price: o.int("price").unwrap_or(1800),
                    in_store: o.flag("inStore"),
                    accent: o.str_or("accent", &accent),
                },
            }
        })
        .collect()
}

pub fn for_sale(env: &Env) -> Vec<KillFxType> {
    all(env).into_iter().filter(|a| a.in_store).collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<KillFxType> {
    all(env).into_iter().find(|a| a.id == id)
}

fn free_name(id: &str) -> Option<&'static str> {
    FREE.iter().find(|f| f.0 == id).map(|f| f.1)
}

pub fn owns(id: &str) -> bool {
    free_name(id).is_some() || crate::data::store_items::owns(&format!("{ITEM_PREFIX}{id}"))
}

/// A Store or free kill effect's name ("None" for none).
pub fn name(env: &Env, id: Option<&str>) -> String {
    let Some(id) = id else {
        return "None".into();
    };
    match free_name(id) {
        Some(name) => name.into(),
        None => by_id(env, id).map_or_else(|| id.to_string(), |k| k.name),
    }
}

/// How loud kill effects are (0-1.5), in the game and the previews here.
pub fn volume(env: &Env) -> f32 {
    read_object(&file(env)).double("volume").map_or(1.0, |v| (v as f32).clamp(0.0, 1.5))
}

pub fn set_volume(env: &Env, volume: f32) -> Result<()> {
    let mut o = read_object(&file(env));
    o["volume"] = gson::float(volume.clamp(0.0, 1.5));
    write(env, &o)
}

/// The free Color Burst / Confetti Rain colour (ARGB).
pub fn free_color(env: &Env) -> i32 {
    read_object(&file(env)).int("freeColor").unwrap_or(0xFFFF3030u32 as i32)
}

pub fn set_free_color(env: &Env, argb: i32) -> Result<()> {
    let mut o = read_object(&file(env));
    o["freeColor"] = argb.into();
    write(env, &o)
}

// ---- Equipped and colours (cosmetics-killfx.json, shared with the game) ----

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-killfx.json")
}

/// Run after the kill effect settings changed (the Locker keeps the worn loadout in step).
pub static LISTENERS: Listeners = Listeners::new();

fn write(env: &Env, o: &Value) -> Result<()> {
    wings::write_config(env, &file(env), o).map_err(|e| e.context("Couldn't save the kill effect settings"))?;
    LISTENERS.run();
    Ok(())
}

pub fn equipped(env: &Env) -> Option<String> {
    read_object(&file(env)).text("effectId")
}

/// Equips a kill effect - from the Store or a free one; None plays none.
pub fn equip(env: &Env, id: Option<&str>) -> Result<()> {
    crate::locker_files::request_show(env, id.map(|_| "killfx"));
    let mut o = read_object(&file(env));
    o["effectId"] = id.into();
    write(env, &o)
}

pub fn color(env: &Env, id: &str) -> i32 {
    read_object(&file(env)).get("colors").and_then(|c| c.int(id)).unwrap_or(0)
}

pub fn set_color(env: &Env, id: &str, color: i32) -> Result<()> {
    let mut o = read_object(&file(env));
    let mut colors = o.get("colors").filter(|c| c.is_object()).cloned().unwrap_or_else(|| json!({}));
    if color == 0 {
        if let Some(map) = colors.as_object_mut() {
            map.shift_remove(id);
        }
    } else {
        colors[id] = color.into();
    }
    o["colors"] = colors;
    write(env, &o)
}

pub fn settings(env: &Env, id: &str) -> Settings {
    Settings::new(1.0, 1.0, 1.0, color(env, id))
}

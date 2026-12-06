//! `data/PetsSetting`: the pet catalog the Locker shows and which pet you picked (`pets.json`, per account).
//! The list is generated from the Java file.

use crate::data::{store_items, velo_paths, wings};
use crate::env::Env;
use crate::files::{self, Listeners};
use crate::gson::{self, Tree};
use serde_json::json;
use std::path::PathBuf;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Pet {
    pub id: &'static str,
    pub name: &'static str,
    pub accent: &'static str,
}

const EVERY: &[Pet] = &[
    Pet { id: "ember", name: "Ember Drake", accent: "#ff3a2a" },
    Pet { id: "frost", name: "Frost Drake", accent: "#38b6ff" },
    Pet { id: "shadow", name: "Shadow Drake", accent: "#8a3cff" },
    Pet { id: "void", name: "Void Drake", accent: "#c040ff" },
    Pet { id: "bone", name: "Bone Drake", accent: "#6dff4a" },
    Pet { id: "ghost", name: "Boo the Ghost", accent: "#78d8ff" },
    Pet { id: "owl", name: "Aurora Owl", accent: "#3ff0c8" },
    Pet { id: "panda", name: "Momo the Red Panda", accent: "#ff8a3a" },
    Pet { id: "jelly", name: "Nebula Jelly", accent: "#ff5ad8" },
    Pet { id: "moon", name: "Luna the Pyjama Moon", accent: "#7e8cff" },
    Pet { id: "shark", name: "Finn the Sky Shark", accent: "#3aa8ff" },
    Pet { id: "reindeer", name: "Jingle the Reindeer", accent: "#ff3b3b" },
    Pet { id: "kitsune", name: "Yuki the Kitsune", accent: "#5ab4ff" },
    Pet { id: "penguin", name: "Pebble the Penguin", accent: "#ffb028" },
    Pet { id: "hedgehog", name: "Piko the Hedgehog", accent: "#d8a060" },
    Pet { id: "toucan", name: "Toco the Toucan", accent: "#ffb020" },
    Pet { id: "monkey", name: "Kiki the Capuchin", accent: "#e0a060" },
    Pet { id: "tiger", name: "Raja the Tiger Cub", accent: "#ff9a2a" },
    Pet { id: "mini", name: "Mini-Me", accent: "#ffc23a" },
    // the block pets (tools/cosmetics/blockpets)
    Pet { id: "dragon", name: "Sprout the Dragonling", accent: "#4fd6a0" },
    Pet { id: "fox", name: "Rusty the Fox", accent: "#ff8a3a" },
    Pet { id: "cat", name: "Miso the Cat", accent: "#9be05a" },
    Pet { id: "bunny", name: "Clover the Bunny", accent: "#ffb6c8" },
    Pet { id: "frog", name: "Puddle the Frog", accent: "#7ddc4a" },
    Pet { id: "turtle", name: "Moss the Turtle", accent: "#6fcf6a" },
    Pet { id: "bee", name: "Bizzy the Bee", accent: "#ffcc33" },
    Pet { id: "capybara", name: "Yuzu the Capybara", accent: "#f5a03a" },
    Pet { id: "drone", name: "Bolt the Helper Drone", accent: "#4de8ff" },
    Pet { id: "salamander", name: "Nixie the Salamander", accent: "#ff7f92" },
    Pet { id: "dolphin", name: "Echo the Dolphin", accent: "#5aa8e6" },
    Pet { id: "hamster", name: "Peanut the Hamster", accent: "#f2a94e" },
    Pet { id: "chameleon", name: "Kiwi the Chameleon", accent: "#7fdc4e" },
    Pet { id: "seal", name: "Mochi the Seal Pup", accent: "#bfe3ff" },
];

/// The local month, 1-12.
fn month() -> u32 {
    use chrono::Datelike;
    chrono::Local::now().month()
}

/// The pets on offer; seasonal ones only in their month (the reindeer comes for Christmas).
pub fn all() -> Vec<Pet> {
    static ALL: std::sync::OnceLock<Vec<Pet>> = std::sync::OnceLock::new();
    ALL.get_or_init(|| EVERY.iter().filter(|p| p.id != "reindeer" || month() == 12).copied().collect()).clone()
}

/// Run after the pick changes (the worn loadout takes it).
pub static LISTENERS: Listeners = Listeners::new();

/// A pet as a Store item (`pet_<id>` in the server's catalog) with its preview files (sha256).
#[derive(Clone, Debug, PartialEq)]
pub struct StorePet {
    pub pet: Pet,
    pub item_id: String,
    pub price: i32,
    pub in_store: bool,
    pub description: String,
    pub sheet_sha: Option<String>,
    /// The same turntable at 352 px a frame, for the big views; None for items seeded before it existed.
    pub sheet_hd_sha: Option<String>,
    pub preview_sha: Option<String>,
}

/// The pets the server sells, in the usual order; empty until the catalog has loaded.
pub fn store_pets(env: &Env) -> Vec<StorePet> {
    let server = wings::server_items(env, "pet");
    let mut out = Vec::new();
    for pet in all() {
        let item_id = format!("pet_{}", pet.id);
        for o in server.iter().filter(|o| o.text("id").as_deref() == Some(item_id.as_str())) {
            let files = o.get("files").filter(|f| f.is_object());
            out.push(StorePet {
                pet,
                item_id: item_id.clone(),
                price: o.int("price").unwrap_or(2400),
                in_store: o.flag("inStore"),
                description: o.str_or("description", ""),
                sheet_sha: files.and_then(|f| f.text("sheet")),
                sheet_hd_sha: files.and_then(|f| f.text("sheet_hd")),
                preview_sha: files.and_then(|f| f.text("preview")),
            });
        }
    }
    out
}

pub fn store_pet(env: &Env, id: &str) -> Option<StorePet> {
    store_pets(env).into_iter().find(|p| p.pet.id == id)
}

/// Bought in the Store.
pub fn owns(id: &str) -> bool {
    store_items::owns(&format!("pet_{id}"))
}

pub fn by_id(id: &str) -> Option<Pet> {
    all().into_iter().find(|p| p.id == id)
}

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "pets.json")
}

/// The pet you picked, or None.
pub fn equipped(env: &Env) -> Option<String> {
    files::read_object(&file(env)).text("pet")
}

pub fn equip(env: &Env, id: Option<&str>) {
    crate::locker_files::request_show(env, id.map(|_| "pets"));
    // stays as it was if it can't be written
    if let Ok(text) = gson::compact(&json!({"pet": id})) {
        let _ = crate::locker_files::write(&file(env), text);
    }
    LISTENERS.run();
}

pub fn name(id: Option<&str>) -> String {
    id.and_then(by_id).map_or_else(|| "None".into(), |p| p.name.into())
}

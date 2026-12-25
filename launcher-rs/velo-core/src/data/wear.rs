//! `data/WearCatalog`: bodywear - the server's items, what's worn in each slot and every item's colour and placement
//! (`cosmetics-wear.json`, the same file the game reads), and the try-on.

use crate::data::{velo_paths, wings};
use crate::env::Env;
use crate::files::Listeners;
use crate::gson::{self, Tree};
use crate::shared::wear_tint;
use anyhow::{Context, Result};
use indexmap::IndexMap;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Mutex;

pub const ITEM_PREFIX: &str = "wear_";
pub const SLOTS: [&str; 10] = ["head", "ears", "face", "mask", "headband", "neck", "wrist", "feet", "ankle", "back"];
pub const SLOT_NAMES: [&str; 10] = ["Hats", "Ears", "Glasses", "Masks", "Headbands", "Neck", "Hands", "Shoes", "Foot FX", "Back"];
/// Each slot's tab icon (`Icons`).
pub const SLOT_ICONS: [&str; 10] = ["hat", "ears", "glasses", "mask", "headband", "necklace", "watch", "shoe", "sparkles", "backpack"];
/// The Hands slot also holds the hand effects (`fx_<id>`): the Store and the Locker list them as their own "Hand FX".
pub const HAND_FX_NAME: &str = "Hand FX";
pub const MAX_OFFSET: i32 = 8;

/// The slots the Store and the Locker show under Headwear; every other slot is Bodywear. Display only: ids, slots,
/// the saved equips and the catalog stay as they are.
pub const HEAD_SLOTS: [&str; 5] = ["head", "ears", "face", "mask", "headband"];

pub fn headwear(slot: &str) -> bool {
    HEAD_SLOTS.contains(&slot)
}

/// "Headwear" or "Bodywear": the tab a slot's items are listed under.
pub fn group_name(slot: &str) -> &'static str {
    if headwear(slot) { "Headwear" } else { "Bodywear" }
}

/// Slots whose items can be set nearer to or further from the face.
pub fn depth_adjustable(slot: &str) -> bool {
    matches!(slot, "face" | "mask")
}

/// Slots whose items can be set to sit higher or lower.
pub fn adjustable(slot: &str) -> bool {
    matches!(slot, "face" | "mask" | "back")
}

#[derive(Clone, Debug, PartialEq)]
pub struct WearType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub slot: String,
    pub bone: String,
    pub mirror_bone: Option<String>,
    pub price: i32,
    pub in_store: bool,
    pub accent: String,
    pub files: IndexMap<String, String>,
}

impl WearType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }

    /// A hand or foot effect: no model, drawn by the game's code on the arms or legs (`fx_<id>`).
    pub fn is_fx(&self) -> bool {
        self.id.starts_with("fx_")
    }

    /// The category it is listed under: its slot's name, with the hand effects apart from the watches.
    pub fn category(&self) -> &'static str {
        if self.slot == "wrist" && self.is_fx() {
            return HAND_FX_NAME;
        }
        SLOTS.iter().position(|s| *s == self.slot).map_or(SLOT_NAMES[0], |i| SLOT_NAMES[i])
    }

    pub fn tintable(&self) -> bool {
        // hand / foot effects (fx_<id>) are drawn by code and take any colour
        self.files.contains_key("mask") || self.id.starts_with("fx_")
    }
}

/// A worn item, its colour code, how far it sits lower and how far out from the face (quarter pixels).
#[derive(Clone, Debug, PartialEq)]
pub struct Worn {
    pub id: String,
    pub color: i32,
    pub offset: i32,
    pub depth: i32,
}

pub fn all(env: &Env) -> Vec<WearType> {
    wings::server_items(env, "wear")
        .iter()
        .filter_map(|o| {
            let full = o.text("id")?;
            let id = full.strip_prefix(ITEM_PREFIX)?.to_string();
            let slot = o.text("slot")?;
            let files = o
                .object("files")
                .into_iter()
                .flatten()
                .filter_map(|(k, v)| Some((k.clone(), gson::as_text(v)?)))
                .collect();
            let model = o.get("model").filter(|m| m.is_object());
            Some(WearType {
                id,
                name: o.str_or("name", &full),
                description: o.str_or("description", ""),
                slot,
                bone: model.and_then(|m| m.text("bone")).unwrap_or_else(|| "head".into()),
                mirror_bone: model.and_then(|m| m.text("mirror")),
                price: o.int("price").unwrap_or(0),
                in_store: o.flag("inStore"),
                accent: o.str_or("accent", "#ff4d4d"),
                files,
            })
        })
        .collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<WearType> {
    all(env).into_iter().find(|t| t.id == id)
}

pub fn owns(id: &str) -> bool {
    crate::data::store_items::owns(&format!("{ITEM_PREFIX}{id}"))
}

// ---- what's worn ----

/// `slots` keeps its order (a Java LinkedHashMap); the others are Java HashMaps, whose order reaches the file.
#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
struct State {
    slots: IndexMap<String, String>,
    colors: IndexMap<String, i32>,
    offsets: IndexMap<String, i32>,
    depths: IndexMap<String, i32>,
    /// How many entries each HashMap was copied from, which fixes its table size.
    #[serde(skip)]
    copied: [usize; 3],
}

/// The order a Java `HashMap` (copied from `copied` entries, then added to) iterates its keys in.
pub(crate) fn hash_map_order<V: Clone>(map: &IndexMap<String, V>, copied: usize) -> IndexMap<String, V> {
    // HashMap(Map) pre-sizes to tableSizeFor(ceil(s / 0.75))
    let mut size = if copied == 0 { 16 } else { ((copied as f64 / 0.75).ceil() as usize).next_power_of_two() };
    while map.len() * 4 > size * 3 {
        size *= 2;
    }
    let bucket = |key: &str| {
        let hash = key.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32)) as u32;
        (hash ^ (hash >> 16)) as usize & (size - 1)
    };
    let mut entries: Vec<(&String, &V)> = map.iter().collect();
    entries.sort_by_key(|(k, _)| bucket(k));
    entries.into_iter().map(|(k, v)| (k.clone(), v.clone())).collect()
}

fn path(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-wear.json")
}

fn read_typed<T: DeserializeOwned + Default>(env: &Env) -> Option<T> {
    if !path(env).exists() {
        return None;
    }
    // a file the game is writing right now is read again, not taken as empty
    let mut value = crate::locker_files::read_object(&path(env));
    gson::strip_nulls(&mut value);
    serde_json::from_value(value).ok()
}

fn read(env: &Env) -> State {
    let mut state: State = read_typed(env).unwrap_or_default();
    state.copied = [state.colors.len(), state.offsets.len(), state.depths.len()];
    state
}

fn write(env: &Env, mut state: State) -> Result<()> {
    state.colors = hash_map_order(&state.colors, state.copied[0]);
    state.offsets = hash_map_order(&state.offsets, state.copied[1]);
    state.depths = hash_map_order(&state.depths, state.copied[2]);
    let run = || -> Result<()> {
        crate::locker_files::write(&path(env), gson::to_string(&state)?)?;
        Ok(())
    };
    run().context("Couldn't save your bodywear")?;
    LISTENERS.run();
    Ok(())
}

/// Gate use: the file as reading and saving it would leave it.
pub(crate) fn rewrite(text: &str) -> Option<String> {
    let mut s: State = gson::from_str(text).ok()?;
    let copied = [s.colors.len(), s.offsets.len(), s.depths.len()];
    s.colors = hash_map_order(&s.colors, copied[0]);
    s.offsets = hash_map_order(&s.offsets, copied[1]);
    s.depths = hash_map_order(&s.depths, copied[2]);
    gson::to_string(&s).ok()
}

/// Runs after anything worn or a colour changes (3D previews rebuild).
pub static LISTENERS: Listeners = Listeners::new();

pub fn equipped(env: &Env, slot: &str) -> Option<String> {
    read(env).slots.get(slot).cloned()
}

/// Puts an owned item on in its slot, or empties the slot with None.
pub fn equip(env: &Env, slot: &str, id: Option<&str>) -> Result<()> {
    let mut s = read(env);
    match id {
        None => {
            s.slots.shift_remove(slot);
        }
        Some(id) if owns(id) => {
            s.slots.insert(slot.to_string(), id.to_string());
        }
        Some(_) => {}
    }
    write(env, s)
}

pub fn color(env: &Env, id: &str) -> i32 {
    read(env).colors.get(id).copied().unwrap_or(0)
}

fn put_or_remove(map: &mut IndexMap<String, i32>, id: &str, value: i32) {
    if value == 0 {
        map.shift_remove(id);
    } else {
        map.insert(id.to_string(), value);
    }
}

pub fn set_color(env: &Env, id: &str, code: i32) -> Result<()> {
    let mut s = read(env);
    put_or_remove(&mut s.colors, id, if code <= 0 || !wear_tint::valid(code) { 0 } else { code });
    write(env, s)
}

pub fn offset(env: &Env, id: &str) -> i32 {
    read(env).offsets.get(id).copied().unwrap_or(0)
}

pub fn set_offset(env: &Env, id: &str, offset: i32) -> Result<()> {
    let mut s = read(env);
    put_or_remove(&mut s.offsets, id, offset.clamp(-MAX_OFFSET, MAX_OFFSET));
    write(env, s)
}

pub fn depth(env: &Env, id: &str) -> i32 {
    read(env).depths.get(id).copied().unwrap_or(0)
}

/// Saves both placement settings at once (one rebuild of the 3D preview).
pub fn set_placement(env: &Env, id: &str, offset: i32, depth: i32) -> Result<()> {
    let mut s = read(env);
    put_or_remove(&mut s.offsets, id, offset.clamp(-MAX_OFFSET, MAX_OFFSET));
    put_or_remove(&mut s.depths, id, depth.clamp(-MAX_OFFSET, MAX_OFFSET));
    write(env, s)
}

/// Try-on (Store pages, the Locker): shown instead of what's in that slot; a None value empties it.
static PREVIEW: Mutex<Option<HashMap<String, Option<String>>>> = Mutex::new(None);

pub fn set_preview(slot: &str, id: Option<&str>) {
    PREVIEW.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashMap::new).insert(slot.into(), id.map(str::to_string));
    LISTENERS.run();
}

pub fn clear_preview() {
    if PREVIEW.lock().unwrap_or_else(|e| e.into_inner()).take().is_some_and(|p| !p.is_empty()) {
        LISTENERS.run();
    }
}

/// What you show: the worn items with the try-on over them.
pub fn shown(env: &Env) -> Vec<Worn> {
    let s = read(env);
    let preview = PREVIEW.lock().unwrap_or_else(|e| e.into_inner()).clone().unwrap_or_default();
    let mut out = Vec::new();
    for slot in SLOTS {
        let tried = preview.get(slot);
        let id = match tried {
            Some(id) => id.clone(),
            None => s.slots.get(slot).cloned(),
        };
        if let Some(id) = id.filter(|id| tried.is_some() || owns(id)) {
            out.push(Worn {
                color: s.colors.get(&id).copied().unwrap_or(0),
                offset: s.offsets.get(&id).copied().unwrap_or(0),
                depth: s.depths.get(&id).copied().unwrap_or(0),
                id,
            });
        }
    }
    out
}

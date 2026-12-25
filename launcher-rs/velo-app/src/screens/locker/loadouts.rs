//! `CosmeticsView.Loadout` and the loadout half of `CosmeticsView`: whole looks to switch back to, saved in the same
//! file as the game's Loadouts; the one being worn takes every change straight away.

use crate::app::app;
use serde::{Deserialize, Serialize};
use std::cell::RefCell;
use std::collections::BTreeMap;
use velo_core::data::{auras, cape_library, kill_fx, name_style_setting, pets, shields, skin_library, velo_paths, wear, wings};
use velo_core::shared::fx_colors;
use velo_core::shared::name_style::NameStyle;
use velo_ui::prelude::*;

/// `WingsCatalog.Settings` as Gson writes the record.
#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Debug, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct WingLook {
    pub scale: f32,
    pub offset_y: f32,
    pub offset_z: f32,
    pub spread: f32,
    pub flap_speed: f32,
    pub flap_strength: f32,
    pub color: i32,
}

impl From<wings::Settings> for WingLook {
    fn from(s: wings::Settings) -> WingLook {
        WingLook {
            scale: s.scale,
            offset_y: s.offset_y,
            offset_z: s.offset_z,
            spread: s.spread,
            flap_speed: s.flap_speed,
            flap_strength: s.flap_strength,
            color: s.color,
        }
    }
}

impl From<WingLook> for wings::Settings {
    fn from(s: WingLook) -> wings::Settings {
        wings::Settings {
            scale: s.scale,
            offset_y: s.offset_y,
            offset_z: s.offset_z,
            spread: s.spread,
            flap_speed: s.flap_speed,
            flap_strength: s.flap_strength,
            color: s.color,
        }
    }
}

/// `AuraEffects.Settings`.
#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Debug)]
#[serde(default)]
pub struct AuraLook {
    pub size: f32,
    pub speed: f32,
    pub density: f32,
    pub color: i32,
}

impl Default for AuraLook {
    fn default() -> AuraLook {
        AuraLook { size: 1.0, speed: 1.0, density: 1.0, color: 0 }
    }
}

type Map<V> = Option<BTreeMap<String, V>>;

/// A saved look: what's worn in every slot plus how. Older loadouts have no settings or name style: kept as they are.
#[derive(Serialize, Deserialize, Clone, PartialEq, Debug, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct Loadout {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cape: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wings: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub aura: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wings_settings: Option<WingLook>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub aura_settings: Option<AuraLook>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name_style: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name_style_on: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wear: Map<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wear_colors: Map<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wear_offsets: Map<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wear_depths: Map<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub kill_fx: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub skin: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub extras: Map<String>,
}

#[derive(Default)]
struct State {
    /// The skin a loadout asked for while its upload runs (or was refused - it stays the loadout's skin).
    wanted_skin: Option<String>,
    /// The loadout being worn, per account.
    /// (account, the file's modified time + size, name): read again when the game wore a loadout meanwhile
    active: Option<(Option<String>, Option<(std::time::SystemTime, u64)>, String)>,
}

thread_local! {
    static STATE: RefCell<State> = RefCell::default();
}

pub fn aura_look(id: &str) -> AuraLook {
    let s: fx_colors::Settings = auras::settings(&app().env, id);
    AuraLook { size: s.size, speed: s.speed, density: s.density, color: s.color }
}

/// What's in every bodywear slot: slot -> item id.
pub fn equipped_wear() -> BTreeMap<String, String> {
    let env = app().env.clone();
    wear::SLOTS.iter().filter_map(|s| Some((s.to_string(), wear::equipped(&env, s)?))).collect()
}

fn current_skin() -> Option<String> {
    STATE.with(|s| s.borrow().wanted_skin.clone()).or_else(|| skin_library::equipped_id(&app().env))
}

/// The pet picked, "" for none.
fn current_pet() -> String {
    pets::equipped(&app().env).unwrap_or_default()
}

/// The shield skin equipped, "" for none.
fn current_shield() -> String {
    shields::equipped(&app().env).unwrap_or_default()
}

impl Loadout {
    pub fn current(name: &str) -> Loadout {
        let env = app().env.clone();
        let wings_id = wings::equipped(&env);
        let aura_id = auras::equipped(&env);
        let worn = equipped_wear();
        let (mut colors, mut offsets, mut depths) = (BTreeMap::new(), BTreeMap::new(), BTreeMap::new());
        for id in worn.values() {
            for (map, value) in [(&mut colors, wear::color(&env, id)), (&mut offsets, wear::offset(&env, id)), (&mut depths, wear::depth(&env, id))] {
                if value != 0 {
                    map.insert(id.clone(), value);
                }
            }
        }
        Loadout {
            name: Some(name.to_string()),
            cape: cape_library::equipped_cape_id(&env),
            wings_settings: wings_id.as_ref().map(|w| wings::settings(&env, w).into()),
            aura_settings: aura_id.as_ref().map(|a| aura_look(a)),
            wings: wings_id,
            aura: aura_id,
            name_style: Some(name_style_setting::style(&env).encode()),
            name_style_on: Some(name_style_setting::enabled(&env)),
            wear: Some(worn),
            wear_colors: Some(colors),
            wear_offsets: Some(offsets),
            wear_depths: Some(depths),
            kill_fx: Some(kill_fx::equipped(&env).unwrap_or_default()),
            skin: current_skin(),
            extras: Some(BTreeMap::from([("pet".to_string(), current_pet()), ("shield".to_string(), current_shield())])),
        }
    }

    pub fn title(&self) -> &str {
        self.name.as_deref().unwrap_or("")
    }

    pub fn is_worn(&self) -> bool {
        let env = app().env.clone();
        let worn_wings = wings::equipped(&env);
        let worn_aura = auras::equipped(&env);
        self.cape == cape_library::equipped_cape_id(&env)
            && self.wings == worn_wings
            && self.aura == worn_aura
            && match (&self.wings_settings, &self.wings) {
                (Some(look), Some(id)) => *look == WingLook::from(wings::settings(&env, id)),
                _ => true,
            }
            && match (&self.aura_settings, &self.aura) {
                (Some(look), Some(id)) => *look == aura_look(id),
                _ => true,
            }
            && match self.name_style_on {
                None => true,
                Some(on) => {
                    on == name_style_setting::enabled(&env)
                        && (!on || self.name_style.as_deref() == Some(name_style_setting::style(&env).encode().as_str()))
                }
            }
            && self.wear.as_ref().is_none_or(|w| *w == equipped_wear())
            && self.kill_fx.as_ref().is_none_or(|k| *k == kill_fx::equipped(&env).unwrap_or_default())
            && self.skin.as_ref().is_none_or(|s| Some(s) == current_skin().as_ref())
            && self.extras.as_ref().and_then(|e| e.get("pet")).is_none_or(|p| *p == current_pet())
            && self.extras.as_ref().and_then(|e| e.get("shield")).is_none_or(|s| *s == current_shield())
    }

    pub fn wear(&self, ui: &mut Ui) {
        let env = app().env.clone();
        match &self.cape {
            None => {
                let _ = cape_library::unequip(&env);
            }
            Some(id) => {
                let _ = cape_library::equip(&env, id);
            }
        }
        let _ = wings::equip(&env, self.wings.as_deref());
        let _ = auras::equip(&env, self.aura.as_deref());
        if let (Some(id), Some(look)) = (&self.wings, self.wings_settings) {
            let _ = wings::set_settings(&env, id, Some(look.into()));
        }
        if let (Some(id), Some(look)) = (&self.aura, self.aura_settings) {
            let _ = auras::set_settings(&env, id, Some(fx_colors::Settings::new(look.size, look.speed, look.density, look.color)));
        }
        if let Some(on) = self.name_style_on {
            let style = self.name_style.as_deref().and_then(NameStyle::decode).unwrap_or_else(|| name_style_setting::style(&env));
            name_style_setting::save(&env, &style, on && app().net.store.is_plus_cached());
            super::name_style_editor::forget();
        }
        if let Some(worn) = &self.wear {
            wear::clear_preview();
            let value = |map: &Map<i32>, id: &str| map.as_ref().and_then(|m| m.get(id).copied()).unwrap_or(0);
            for slot in wear::SLOTS {
                let id = worn.get(slot);
                if let Some(id) = id {
                    let _ = wear::set_color(&env, id, value(&self.wear_colors, id));
                    let _ = wear::set_placement(&env, id, value(&self.wear_offsets, id), value(&self.wear_depths, id));
                }
                let _ = wear::equip(&env, slot, id.map(String::as_str));
            }
        }
        if let Some(effect) = &self.kill_fx {
            let _ = kill_fx::equip(&env, (!effect.is_empty()).then_some(effect.as_str()));
        }
        if let Some(pet) = self.extras.as_ref().and_then(|e| e.get("pet")) {
            pets::equip(&env, (!pet.is_empty()).then_some(pet.as_str()));
        }
        if let Some(shield) = self.extras.as_ref().and_then(|e| e.get("shield")) {
            let _ = shields::equip(&env, (!shield.is_empty()).then_some(shield.as_str()));
        }
        if let Some(skin) = &self.skin {
            if Some(skin) != skin_library::equipped_id(&env).as_ref() && app().session().is_some() {
                if let Some(chosen) = skin_library::all(&env).into_iter().find(|s| s.id.as_ref() == Some(skin)) {
                    // uploading to Mojang takes a moment (and can be refused for changing too often)
                    STATE.with(|s| s.borrow_mut().wanted_skin = chosen.id.clone());
                    app().require_signed_in(
                        ui,
                        std::rc::Rc::new(move |ui, fresh| {
                            let (env, chosen) = (app().env.clone(), chosen.clone());
                            crate::widgets::background(
                                ui,
                                move || skin_library::equip(&env, &chosen, fresh.access_token(), &fresh.uuid).is_ok(),
                                |_, done| {
                                    if done {
                                        crate::screens::cosmetic_ui::forget_skin();
                                    }
                                },
                            );
                        }),
                    );
                }
            }
        }
    }
}

fn active_file() -> std::path::PathBuf {
    velo_paths::account_config(&app().env, "loadout-active.txt")
}

fn active_stamp() -> Option<(std::time::SystemTime, u64)> {
    std::fs::metadata(active_file()).ok().and_then(|m| Some((m.modified().ok()?, m.len())))
}

fn active() -> String {
    let account = velo_paths::account();
    let stamp = active_stamp();
    if let Some((owner, seen, name)) = STATE.with(|s| s.borrow().active.clone()) {
        // the game writes the same file: a kept copy showed the old loadout after you wore another in game
        if owner == account && seen == stamp {
            return name;
        }
    }
    let name = std::fs::read_to_string(active_file()).map(|t| t.trim().to_string()).unwrap_or_default();
    STATE.with(|s| s.borrow_mut().active = Some((account, stamp, name.clone())));
    name
}

pub fn set_active(name: &str) {
    // only the live sync misses it after a restart
    let _ = velo_core::locker_files::write(&active_file(), name);
    STATE.with(|s| s.borrow_mut().active = Some((velo_paths::account(), active_stamp(), name.to_string())));
}

/// The one saved look to mark as worn: the one last put on while it still matches, else the first that does.
pub fn worn(list: &[Loadout]) -> Option<String> {
    let active = active();
    list.iter().find(|l| l.title() == active && l.is_worn()).or_else(|| list.iter().find(|l| l.is_worn())).map(|l| l.title().to_string())
}

/// Something you wear changed: the loadout you're wearing takes it straight away.
pub fn sync_active() {
    let name = active();
    if name.is_empty() {
        return;
    }
    let mut list = load();
    if let Some(slot) = list.iter_mut().find(|l| l.title() == name) {
        let now = Loadout::current(&name);
        if *slot != now {
            *slot = now;
            save(&list);
        }
    }
}

/// A new skin was equipped by hand: the wanted one no longer applies.
pub fn skin_changed() {
    STATE.with(|s| s.borrow_mut().wanted_skin = None);
    sync_active();
}

fn file() -> std::path::PathBuf {
    app().env.config().join("loadouts.json")
}

pub fn load() -> Vec<Loadout> {
    // unreadable: start over
    std::fs::read_to_string(file()).ok().and_then(|t| velo_core::gson::from_str::<Option<Vec<Loadout>>>(&t).ok()).flatten().unwrap_or_default()
}

pub fn save(list: &[Loadout]) {
    if let Ok(text) = velo_core::gson::to_string(list) {
        let _ = std::fs::write(file(), text);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_an_older_loadout_and_omits_nulls() {
        let old: Vec<Loadout> = velo_core::gson::from_str("[{\"name\":\"A\",\"cape\":\"c1\"}]").unwrap();
        assert_eq!(old[0].title(), "A");
        assert_eq!(old[0].name_style_on, None);
        let text = velo_core::gson::to_string(&old).unwrap();
        assert!(!text.contains("wings"));
        assert!(text.contains("\"cape\": \"c1\""));
    }
}

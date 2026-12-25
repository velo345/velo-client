//! `data/InterfacePrefs`: `config/interface.json`, shared with the game.

use crate::env::Env;
use crate::{files, gson, store};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct InterfacePrefs {
    pub sounds: bool,
    pub title_music: bool,
    /// False: no profile shows the first-start guide.
    pub guides: bool,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

impl Default for InterfacePrefs {
    fn default() -> Self {
        Self { sounds: true, title_music: true, guides: true, unknown: Map::new() }
    }
}

pub fn get(env: &Env) -> InterfacePrefs {
    store::read(&env.config().join("interface.json")).unwrap_or_default()
}

pub fn save(env: &Env, data: &InterfacePrefs) {
    // not saved this time if it fails
    if let Ok(text) = gson::to_string(data) {
        let _ = files::write_in(&env.config().join("interface.json"), text);
    }
}

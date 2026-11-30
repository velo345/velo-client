//! `data/ProfileData` and `ProfileStore`: the mod's server profiles (`profiles/*.json`).

use crate::data::velo_paths;
use crate::env::Env;
use crate::{files, store};
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct ProfileData {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub address_patterns: Option<Vec<String>>,
    pub safe_mode: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub module_states: Option<IndexMap<String, bool>>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

pub fn load_all(env: &Env) -> Vec<ProfileData> {
    let _ = velo_paths::ensure_directories(env);
    // one broken file only hides itself
    files::list(&velo_paths::profiles(env))
        .iter()
        .filter(|p| files::name(p).ends_with(".json"))
        .filter_map(|p| store::read(p))
        .collect()
}

fn file(env: &Env, profile: &ProfileData) -> std::path::PathBuf {
    velo_paths::profiles(env).join(format!("{}.json", files::sanitize(profile.name.as_deref().unwrap_or(""))))
}

pub fn save(env: &Env, profile: &ProfileData) -> io::Result<()> {
    velo_paths::ensure_directories(env)?;
    store::write(&file(env, profile), profile)
}

pub fn delete(env: &Env, profile: &ProfileData) -> io::Result<()> {
    files::delete_if_exists(&file(env, profile))
}

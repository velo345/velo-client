//! `data/ModuleInfo` and `ManifestReader`: the module list the mod exports on every launch (`manifest.json`).

use crate::data::velo_paths;
use crate::env::Env;
use crate::store;
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct ModuleInfo {
    pub id: Option<String>,
    pub display_name: Option<String>,
    pub description: Option<String>,
    pub category: Option<String>,
    pub safety_tag: Option<String>,
    pub default_enabled: bool,
}

#[derive(Default, Deserialize)]
#[serde(default)]
struct Manifest {
    modules: Vec<ModuleInfo>,
}

pub fn read(env: &Env) -> Vec<ModuleInfo> {
    store::read::<Manifest>(&velo_paths::manifest_file(env)).unwrap_or_default().modules
}

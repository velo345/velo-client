//! `data/InstalledAsset` and `InstalledAssetStore` (the mods registry the Doctor reads and updates).

use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use velo_core::env::Env;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct InstalledAsset {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub project_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub version_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub filename: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub version_number: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub project_type: Option<String>,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

fn file(env: &Env, id: &str) -> std::path::PathBuf {
    env.instance_dir(id).join("installed-mods.json")
}

/// Only what's really on disk; a broken registry counts as empty.
pub fn load_mods(env: &Env, id: &str) -> Vec<InstalledAsset> {
    let Ok(text) = std::fs::read_to_string(file(env, id)) else {
        return Vec::new();
    };
    let Ok(all) = serde_json::from_str::<Option<Vec<Option<InstalledAsset>>>>(&text) else {
        return Vec::new();
    };
    let folder = env.mods_dir(id);
    all.unwrap_or_default()
        .into_iter()
        .flatten()
        .filter(|a| {
            a.filename.as_deref().is_some_and(|name| {
                folder.join(name).exists()
                    || folder.join(format!("{name}.disabled")).exists()
                    || name.strip_suffix(".disabled").is_some_and(|n| folder.join(n).exists())
            })
        })
        .collect()
}

fn save_mods(env: &Env, id: &str, assets: &[InstalledAsset]) -> anyhow::Result<()> {
    std::fs::create_dir_all(env.instance_dir(id))?;
    std::fs::write(file(env, id), velo_core::gson::to_string(assets)?)?;
    Ok(())
}

pub fn record_mod(env: &Env, id: &str, asset: InstalledAsset) -> anyhow::Result<()> {
    let mut all = load_mods(env, id);
    all.retain(|a| a.filename != asset.filename);
    all.push(asset);
    save_mods(env, id, &all)
}

pub fn forget_mod(env: &Env, id: &str, filename: &str) -> anyhow::Result<()> {
    let mut all = load_mods(env, id);
    let before = all.len();
    all.retain(|a| a.filename.as_deref() != Some(filename));
    if all.len() != before {
        save_mods(env, id, &all)?;
    }
    Ok(())
}

pub fn as_map(assets: Vec<InstalledAsset>) -> IndexMap<String, InstalledAsset> {
    assets.into_iter().map(|a| (a.filename.clone().unwrap_or_default(), a)).collect()
}

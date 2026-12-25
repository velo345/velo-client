//! `data/InstalledAsset` and `InstalledAssetStore`: what was installed into a profile from Modrinth. The folder
//! listing is the truth; this only enriches it.

use crate::env::Env;
use crate::store;
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io;
use std::path::PathBuf;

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

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    Mod,
    ResourcePack,
    ShaderPack,
}

impl Kind {
    fn file_name(self) -> &'static str {
        match self {
            Kind::Mod => "installed-mods.json",
            Kind::ResourcePack => "installed-resourcepacks.json",
            Kind::ShaderPack => "installed-shaderpacks.json",
        }
    }

    pub fn modrinth_project_type(self) -> &'static str {
        match self {
            Kind::Mod => "mod",
            Kind::ResourcePack => "resourcepack",
            Kind::ShaderPack => "shader",
        }
    }

    pub fn folder(self, env: &Env, instance_id: &str) -> PathBuf {
        env.instance_dir(instance_id).join(match self {
            Kind::Mod => "mods",
            Kind::ResourcePack => "resourcepacks",
            Kind::ShaderPack => "shaderpacks",
        })
    }
}

fn file(env: &Env, instance_id: &str, kind: Kind) -> PathBuf {
    env.instance_dir(instance_id).join(kind.file_name())
}

pub fn load_all(env: &Env, instance_id: &str, kind: Kind) -> Vec<InstalledAsset> {
    // a corrupt registry counts as "no registry yet"
    let assets: Vec<Option<InstalledAsset>> = store::read(&file(env, instance_id, kind)).unwrap_or_default();
    // only what's really on disk
    let folder = kind.folder(env, instance_id);
    assets
        .into_iter()
        .flatten()
        .filter(|a| {
            a.filename.as_deref().is_some_and(|name| {
                folder.join(name).exists()
                    || folder.join(format!("{name}.disabled")).exists()
                    || name.strip_suffix(".disabled").is_some_and(|enabled| folder.join(enabled).exists())
            })
        })
        .collect()
}

pub fn save_all(env: &Env, instance_id: &str, kind: Kind, assets: &[InstalledAsset]) -> io::Result<()> {
    store::write(&file(env, instance_id, kind), assets)
}

/// One read-modify-write at a time. Java's `record` / `forget` have no such guard: an install and its dependencies run on
/// two threads, and the second save then drops the first one's entry (seen in gate/flows `mods`). Not mirrored on purpose.
static WRITE: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// Records/replaces one asset's metadata (matched by filename).
pub fn record(env: &Env, instance_id: &str, kind: Kind, asset: InstalledAsset) -> io::Result<()> {
    let _guard = WRITE.lock().unwrap_or_else(|e| e.into_inner());
    let mut assets = load_all(env, instance_id, kind);
    assets.retain(|a| a.filename != asset.filename);
    assets.push(asset);
    save_all(env, instance_id, kind, &assets)
}

pub fn forget(env: &Env, instance_id: &str, kind: Kind, filename: &str) -> io::Result<()> {
    let _guard = WRITE.lock().unwrap_or_else(|e| e.into_inner());
    let mut assets = load_all(env, instance_id, kind);
    let before = assets.len();
    assets.retain(|a| a.filename.as_deref() != Some(filename));
    if assets.len() != before {
        save_all(env, instance_id, kind, &assets)?;
    }
    Ok(())
}

/// By filename, in list order.
pub fn as_map(assets: Vec<InstalledAsset>) -> IndexMap<String, InstalledAsset> {
    assets.into_iter().filter_map(|a| Some((a.filename.clone()?, a))).collect()
}

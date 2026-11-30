//! `data/DatapackAsset` and `DatapackRegistry`: Modrinth datapacks in one world's `datapacks/` folder.

use crate::store;
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::io;
use std::path::Path;

const FILE_NAME: &str = ".velo-datapacks.json";

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct DatapackAsset {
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
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

pub fn load_all(datapacks_dir: &Path) -> Vec<DatapackAsset> {
    let assets: Vec<Option<DatapackAsset>> = store::read(&datapacks_dir.join(FILE_NAME)).unwrap_or_default();
    assets.into_iter().flatten().collect()
}

pub fn save_all(datapacks_dir: &Path, assets: &[DatapackAsset]) -> io::Result<()> {
    store::write(&datapacks_dir.join(FILE_NAME), assets)
}

pub fn record(datapacks_dir: &Path, asset: DatapackAsset) -> io::Result<()> {
    let mut assets = load_all(datapacks_dir);
    assets.retain(|a| a.filename != asset.filename);
    assets.push(asset);
    save_all(datapacks_dir, &assets)
}

pub fn forget(datapacks_dir: &Path, filename: &str) -> io::Result<()> {
    let mut assets = load_all(datapacks_dir);
    let before = assets.len();
    assets.retain(|a| a.filename.as_deref() != Some(filename));
    if assets.len() != before {
        save_all(datapacks_dir, &assets)?;
    }
    Ok(())
}

pub fn as_map(assets: Vec<DatapackAsset>) -> IndexMap<String, DatapackAsset> {
    assets.into_iter().filter_map(|a| Some((a.filename.clone()?, a))).collect()
}

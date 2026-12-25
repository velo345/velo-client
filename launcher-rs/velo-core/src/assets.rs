//! `launch/AssetInstaller`.

use crate::download;
use crate::env::Env;
use anyhow::{anyhow, Result};
use serde_json::Value;

pub struct Asset {
    pub hash: String,
    pub size: i64,
}

/// Downloads the asset index and returns every object it names.
pub fn load_index(env: &Env, version: &Value) -> Result<Vec<Asset>> {
    let info = &version["assetIndex"];
    let id = info["id"].as_str().ok_or_else(|| anyhow!("no asset index"))?;
    let file = env.assets_root().join("indexes").join(format!("{id}.json"));
    let url = info["url"].as_str().ok_or_else(|| anyhow!("no asset index url"))?;
    download::ensure(env, url, &file, info["sha1"].as_str(), info["size"].as_i64().unwrap_or(-1), &|_| {})?;
    let index: Value = serde_json::from_str(&std::fs::read_to_string(&file)?)?;
    let objects = index["objects"].as_object().ok_or_else(|| anyhow!("empty asset index"))?;
    Ok(objects
        .values()
        .filter_map(|o| Some(Asset { hash: o["hash"].as_str()?.to_string(), size: o["size"].as_i64()? }))
        .collect())
}

/// `go_on` is asked before every file; its error ends the download.
pub fn download_all(env: &Env, assets: &[Asset], on_bytes: &(dyn Fn(u64) + Sync), go_on: &(dyn Fn() -> Result<()> + Sync)) -> Result<()> {
    download::parallel(assets, |asset| {
        go_on()?;
        let prefix = &asset.hash[..2];
        let dest = env.assets_root().join("objects").join(prefix).join(&asset.hash);
        let url = format!("https://resources.download.minecraft.net/{prefix}/{}", asset.hash);
        download::ensure(env, &url, &dest, Some(&asset.hash), asset.size, on_bytes)
    })
}

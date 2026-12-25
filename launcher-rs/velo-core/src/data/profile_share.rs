//! `data/ProfileShare`: profiles as codes - `share` sends a profile's recipe (Minecraft version + the Modrinth
//! versions of its mods, resource packs and shaders, optionally its settings) to the Velo server and gets
//! "VELO-7XK2Q9" back; `fetch` + `install` rebuild it from Modrinth on another PC. Files that aren't on Modrinth
//! can't travel - they're counted so the sharer knows.

use super::installed_assets::{self, InstalledAsset, Kind};
use crate::env::Env;
use crate::gson::Tree;
use crate::instance::{self, Icon, Instance};
use crate::{download, files, gson, log, modrinth, services};
use anyhow::{anyhow, bail, Context, Result};
use serde_json::{json, Value};
use std::time::Duration;

pub struct Shared {
    pub code: String,
    pub skipped: usize,
}

const KINDS: [(&str, Kind); 3] = [("mods", Kind::Mod), ("resourcepacks", Kind::ResourcePack), ("shaders", Kind::ShaderPack)];

pub fn share(env: &Env, instance: &Instance, with_settings: bool) -> Result<Shared> {
    let (Some(base), Some(token)) = (services::base_url(env), services::get().session_token()) else {
        bail!("Not connected to the Velo server yet - try again in a moment");
    };
    let id = instance.id.as_deref().context("profile without id")?;
    let mut body = json!({"name": instance.name, "minecraft": instance.mc_version});
    let mut skipped = 0;
    for (key, kind) in KINDS {
        let known = installed_assets::as_map(installed_assets::load_all(env, id, kind));
        let mut list = Vec::new();
        for file in files::list(&kind.folder(env, id)).into_iter().filter(|f| f.is_file()) {
            let name = files::name(&file);
            let enabled = !name.ends_with(".disabled");
            let enabled_name = if enabled { name.as_str() } else { &name[..name.len() - ".disabled".len()] };
            if enabled_name.starts_with("velo-client-") || enabled_name.starts_with("fabric-api-") || enabled_name.starts_with("velo-addons-") {
                continue; // the launcher puts these in by itself
            }
            let Some(asset) = known.get(enabled_name) else {
                skipped += 1;
                continue;
            };
            list.push(json!({"project": asset.project_id, "version": asset.version_id, "title": asset.title, "enabled": enabled}));
        }
        body[key] = list.into();
    }
    body["skipped"] = skipped.into();
    let options = instance::paths::game_dir(env, id).join("options.txt");
    if with_settings && options.exists() {
        body["options"] = std::fs::read_to_string(&options)?.into();
    }
    let answer = send(&format!("{base}/v1/profiles/share"), Some((&token, gson::compact(&body)?)))?;
    Ok(Shared { code: answer.text("code").context("no code")?, skipped })
}

/// `{name, minecraft, by, mods[], resourcepacks[], shaders[], options?, skipped}`.
pub fn fetch(env: &Env, code: &str) -> Result<Value> {
    let Some(base) = services::base_url(env) else {
        bail!("The Velo server is turned off in the launcher settings");
    };
    let upper = files::strip(code).to_uppercase();
    let rest = upper.strip_prefix("VELO").map(|r| r.strip_prefix('-').unwrap_or(r)).unwrap_or(&upper);
    let clean: String = rest.chars().filter(|c| c.is_ascii_uppercase() || c.is_ascii_digit()).collect();
    if clean.len() != 6 {
        bail!("A profile code looks like VELO-7XK2Q9");
    }
    send(&format!("{base}/v1/profiles/shared/{clean}"), None)
}

/// Builds the shared profile as a new profile on this PC, downloading everything from Modrinth.
pub fn install(env: &Env, shared: &Value, name: &str, progress: &dyn Fn(String, f64)) -> Result<Instance> {
    let minecraft = shared.text("minecraft").context("no minecraft version")?;
    let instance = instance::store::create_new(env, name, &minecraft, Icon::builtin(instance::builtin_icons::DEFAULT))?;
    let id = instance.id.clone().unwrap_or_default();
    instance::store::skip_guide(env, &id);
    let total: usize = KINDS.iter().map(|(k, _)| shared.array(k).map_or(0, Vec::len)).sum();
    let (mut done, mut failed) = (0, 0);
    for (key, kind) in KINDS {
        let Some(list) = shared.array(key) else {
            continue;
        };
        let folder = kind.folder(env, &id);
        std::fs::create_dir_all(&folder)?;
        for o in list {
            let title = o.text("title").or_else(|| o.text("project")).unwrap_or_default();
            progress(format!("Downloading {title}..."), done as f64 / total.max(1) as f64);
            done += 1;
            let run = || -> Result<()> {
                let version = modrinth::version(&o.text("version").context("no version")?).ok_or_else(|| anyhow!("gone from Modrinth"))?;
                let file = version.primary_file().ok_or_else(|| anyhow!("no file"))?;
                let dest = folder.join(&file.filename);
                download::ensure(env, &file.url, &dest, file.sha1(), file.size, &|_| {})?;
                if let Some(p) = modrinth::project(&version.project_id) {
                    installed_assets::record(
                        env,
                        &id,
                        kind,
                        InstalledAsset {
                            project_id: Some(p.id),
                            version_id: Some(version.id.clone()),
                            filename: Some(file.filename.clone()),
                            title: Some(p.title),
                            description: Some(p.description),
                            icon_url: p.icon_url,
                            version_number: version.version_number.clone(),
                            project_type: Some(kind.modrinth_project_type().into()),
                            unknown: Default::default(),
                        },
                    )?;
                }
                if o.get("enabled").is_some_and(|e| !gson::as_bool(e)) {
                    files::copy_replace(&dest, &dest.with_file_name(format!("{}.disabled", file.filename)))?;
                    std::fs::remove_file(&dest)?;
                }
                Ok(())
            };
            if let Err(e) = run() {
                failed += 1;
                log::info(format!("Shared profile: {title} failed: {e}"));
            }
        }
    }
    if let Some(options) = shared.text("options") {
        files::write_in(&instance::paths::game_dir(env, &id).join("options.txt"), options)?;
    }
    progress(if failed == 0 { "Done".into() } else { format!("Done - {failed} couldn't be downloaded") }, 1.0);
    download::save_verified_index(env);
    Ok(instance)
}

/// A JSON answer, or the server's own `error` as the message.
fn send(url: &str, post: Option<(&str, String)>) -> Result<Value> {
    let agent = download::agent(Duration::from_secs(20));
    let mut response = match post {
        Some((token, body)) => agent
            .post(url)
            .header("Authorization", format!("Bearer {token}"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .send(body.as_str())?,
        None => agent.get(url).header("Accept", "application/json").call()?,
    };
    let status = response.status().as_u16();
    let text = response.body_mut().read_to_string()?;
    let json: Value = if text.trim().is_empty() { json!({}) } else { serde_json::from_str(&text)? };
    if status / 100 != 2 {
        return Err(anyhow!(json.text("error").unwrap_or_else(|| format!("HTTP {status}"))));
    }
    Ok(json)
}

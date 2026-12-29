//! `launch/MetaCache`, `MojangVersionService`, `FabricMetaService`, `LoaderVersions`.

use crate::download::get_json;
use crate::env::Env;
use crate::modinfo;
use crate::version::{self, GameVersion};
use anyhow::{anyhow, Result};
use serde_json::Value;

const MANIFEST: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
/// Velo Client's own fabric.mod.json needs at least this.
pub const MINIMUM_LOADER: &str = "0.19.3";

/// Metadata that never changes once published: fetched once, then served from disk (so a profile launches offline).
fn cached(env: &Env, key: &str, fetch: impl FnOnce() -> Result<Value>) -> Result<Value> {
    let safe: String = key.chars().map(|c| if c.is_ascii_alphanumeric() || "._-".contains(c) { c } else { '_' }).collect();
    let file = env.root.join("cache").join("meta").join(format!("{safe}.json"));
    if let Ok(text) = std::fs::read_to_string(&file) {
        match serde_json::from_str::<Value>(&text) {
            Ok(value) if value.is_object() => return Ok(value),
            _ => {
                let _ = std::fs::remove_file(&file);
            }
        }
    }
    let fresh = fetch()?;
    if let Some(parent) = file.parent() {
        let temp = parent.join(format!("{safe}.json.tmp"));
        let _ = std::fs::create_dir_all(parent)
            .and_then(|_| std::fs::write(&temp, fresh.to_string()))
            .and_then(|_| std::fs::rename(&temp, &file));
    }
    Ok(fresh)
}

pub fn version_detail(env: &Env, version: &GameVersion) -> Result<Value> {
    if version.ornithe {
        // Ornithe's copy of the version JSON, with an LWJGL 2 build whose natives load today
        return cached(env, &format!("ornithe-minecraft-{}", version.id), || {
            get_json(&format!("https://ornithemc.net/mc-versions/gen2/version/manifest/{}.json", version.id))
        });
    }
    vanilla_detail(env, version.id)
}

/// Mojang's version JSON by id, also for versions the launcher has no profiles for (Rust mode's 26.4.1).
pub fn vanilla_detail(env: &Env, id: &str) -> Result<Value> {
    cached(env, &format!("minecraft-{id}"), || {
        let manifest = get_json(MANIFEST)?;
        let url = manifest["versions"]
            .as_array()
            .and_then(|all| all.iter().find(|v| v["id"] == id))
            .and_then(|v| v["url"].as_str())
            .ok_or_else(|| anyhow!("Minecraft version \"{id}\" not found in Mojang's version manifest."))?;
        get_json(url)
    })
}

/// Fabric's (or Ornithe's) launcher profile for one loader build.
pub fn loader_profile(env: &Env, version: &GameVersion, loader: &str) -> Result<Value> {
    let prefix = if version.ornithe { "ornithe2-" } else { "fabric-" };
    cached(env, &format!("{prefix}{}-{loader}", version.id), || {
        let mut profile = get_json(&version.loader_profile_url(loader))?;
        if version.ornithe {
            // Ornithe runs old versions with newer libraries than they shipped with
            let extra = get_json(&format!("{}/v3/versions/gen2/libraries/{}", version.meta_base(), version.id))?;
            let object = profile.as_object_mut().ok_or_else(|| anyhow!("bad loader profile"))?;
            let libraries = object.entry("libraries").or_insert_with(|| Value::Array(Vec::new()));
            if let (Some(list), Some(more)) = (libraries.as_array_mut(), extra.as_array()) {
                list.extend(more.iter().cloned());
            }
        }
        Ok(profile)
    })
}

/// Compares dotted versions number by number; anything after + or - is ignored.
pub fn compare_loader(a: &str, b: &str) -> std::cmp::Ordering {
    let numbers = |v: &str| -> Vec<i64> {
        v.split(['+', '-'])
            .next()
            .unwrap_or("")
            .split('.')
            .map(|s| s.chars().take_while(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0))
            .collect()
    };
    let (x, y) = (numbers(a), numbers(b));
    (0..x.len().max(y.len())).map(|i| x.get(i).unwrap_or(&0).cmp(y.get(i).unwrap_or(&0))).find(|o| o.is_ne()).unwrap_or(std::cmp::Ordering::Equal)
}

fn loader_file(env: &Env, id: &str) -> std::path::PathBuf {
    env.instance_dir(id).join("fabric-loader.txt")
}

pub fn loader_for_instance(env: &Env, id: &str, version: &GameVersion) -> String {
    if let Ok(text) = std::fs::read_to_string(loader_file(env, id)) {
        let v = text.trim();
        let valid = v.starts_with(|c: char| c.is_ascii_digit()) && v.chars().all(|c| c.is_ascii_alphanumeric() || ".+-".contains(c));
        if valid && compare_loader(v, MINIMUM_LOADER).is_ge() {
            return v.to_string();
        }
    }
    version.fabric_loader.to_string()
}

pub fn set_loader(env: &Env, id: &str, version: &GameVersion, loader: Option<&str>) -> std::io::Result<()> {
    let file = loader_file(env, id);
    match loader {
        Some(l) if l != version.fabric_loader => {
            std::fs::create_dir_all(env.instance_dir(id))?;
            std::fs::write(file, l)
        }
        _ => match std::fs::remove_file(file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e),
            _ => Ok(()),
        },
    }
}

pub struct Build {
    pub version: String,
    pub stable: bool,
}

/// Every loader offered for the version that Velo runs on, newest first.
pub fn available_loaders(mc: &str) -> Result<Vec<Build>> {
    let url = version::ALL
        .iter()
        .find(|v| v.id == mc)
        .map(|v| v.loader_list_url())
        .unwrap_or_else(|| format!("https://meta.fabricmc.net/v2/versions/loader/{mc}"));
    Ok(get_json(&url)?
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|e| {
            let version = e["loader"]["version"].as_str()?;
            compare_loader(version, MINIMUM_LOADER)
                .is_ge()
                .then(|| Build { version: version.to_string(), stable: e["loader"]["stable"].as_bool().unwrap_or(false) })
        })
        .collect())
}

/// The profile's own pick; else Velo's tested build, unless a mod needs a newer one.
pub fn resolve_loader(env: &Env, id: &str, version: &GameVersion, mods_dir: &std::path::Path) -> String {
    let chosen = loader_for_instance(env, id, version);
    if loader_file(env, id).exists() || modinfo::accepts_loader(mods_dir, &chosen) {
        return chosen;
    }
    match available_loaders(version.id) {
        Ok(builds) => {
            for build in builds {
                if build.stable && compare_loader(&build.version, &chosen).is_gt() && modinfo::accepts_loader(mods_dir, &build.version) {
                    let _ = set_loader(env, id, version, Some(&build.version));
                    crate::log::info(format!("A mod needs a newer Fabric Loader - this profile now uses {}", build.version));
                    return build.version;
                }
            }
        }
        Err(e) => crate::log::warn(format!("Couldn't look up Fabric Loader builds: {e}")),
    }
    chosen
}

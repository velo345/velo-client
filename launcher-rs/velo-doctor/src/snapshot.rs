//! `doctor/Snapshot`: everything about a profile the Doctor looks at, read once. Rules only ever read a snapshot, so
//! the planner can check "what if" states without touching any file.

use crate::assets::{self, InstalledAsset};
use crate::context::Context;
use crate::java::primitive_string;
use anyhow::{anyhow, Result};
use indexmap::IndexMap;
use serde_json::{Map, Value};
use sha1::{Digest, Sha1};
use std::collections::HashMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use velo_core::instance::Instance;
use velo_core::modinfo::{self, ModInfo, Problem};
use velo_core::version::GameVersion;
use velo_core::{graphics, memory, meta};

#[derive(Clone, Debug)]
pub struct Pack {
    pub file: PathBuf,
    pub enabled: bool,
    pub broken: bool,
    pub name: String,
}

#[derive(Clone, Debug)]
pub struct Snapshot {
    pub instance: Instance,
    pub mods: Vec<Arc<ModInfo>>,
    pub packs: Vec<Pack>,
    pub shaders: Vec<PathBuf>,
    pub graphics_api: String,
    pub ram_max_mb: Option<i32>,
    pub java_major: u32,
    pub loader_version: String,
    pub mod_assets: IndexMap<String, InstalledAsset>,
}

pub(crate) fn instance_id(instance: &Instance) -> &str {
    instance.id.as_deref().unwrap_or("null")
}

pub(crate) fn mc(instance: &Instance) -> &str {
    instance.mc_version.as_deref().unwrap_or("null")
}

/// Java's `Path` order: bytes on Unix, case-insensitive on Windows.
fn path_key(path: &Path) -> Vec<u8> {
    let name = path.file_name().map(|f| f.to_string_lossy().into_owned()).unwrap_or_default();
    if cfg!(windows) {
        name.to_uppercase().into_bytes()
    } else {
        path.as_os_str().as_encoded_bytes().to_vec()
    }
}

fn listing(dir: &Path) -> Vec<PathBuf> {
    let mut files: Vec<PathBuf> = std::fs::read_dir(dir).into_iter().flatten().flatten().map(|e| e.path()).collect();
    files.sort_by_key(|p| path_key(p));
    files
}

fn name_of(path: &Path) -> String {
    crate::diagnosis::file_name(path)
}

impl Snapshot {
    pub fn take(ctx: &Context, instance: &Instance) -> Result<Snapshot> {
        let env = &ctx.env;
        let id = instance.id.as_deref().ok_or_else(|| anyhow!("profile without id"))?;
        let dir = env.instance_dir(id);
        let mut mods = modinfo::scan(&env.mods_dir(id));
        mods.sort_by_key(|m| path_key(&m.file));
        let packs = listing(&dir.join("resourcepacks"))
            .into_iter()
            .map(|file| {
                let name = name_of(&file);
                let enabled = !name.ends_with(".disabled");
                Pack { enabled, broken: enabled && broken_pack(&file), name: name.replace(".disabled", ""), file }
            })
            .collect();
        let shaders = listing(&dir.join("shaderpacks"))
            .into_iter()
            .filter(|p| {
                let name = name_of(p);
                !name.ends_with(".disabled") && !name.ends_with(".txt")
            })
            .collect();
        let version = GameVersion::by_id(mc(instance))?;
        let loader_version = meta::loader_for_instance(env, id, &version);
        let mod_assets = assets::as_map(assets::load_mods(env, id));
        let graphics_api = if graphics::supported(mc(instance)) {
            graphics::effective(env, id, mc(instance)).to_string()
        } else {
            graphics::OPENGL.to_string()
        };
        let ram_max_mb = if memory::is_legacy_default(instance) { None } else { instance.ram_max_mb };
        Ok(Snapshot {
            instance: instance.clone(),
            mods,
            packs,
            shaders,
            graphics_api,
            ram_max_mb,
            java_major: java_for(mc(instance)),
            loader_version,
            mod_assets,
        })
    }

    pub fn enabled_mods(&self) -> impl Iterator<Item = &Arc<ModInfo>> {
        self.mods.iter().filter(|m| m.enabled && m.problem == Problem::None)
    }

    /// id -> version of everything that's there when the game starts: enabled mods, what they carry, and the platform.
    pub fn provided(&self, ctx: &Context) -> HashMap<String, String> {
        let mut out = HashMap::new();
        out.insert("minecraft".to_string(), mc(&self.instance).to_string());
        out.insert("java".to_string(), self.java_major.to_string());
        out.insert("fabricloader".to_string(), self.loader_version.clone());
        out.insert("fabric-loader".to_string(), self.loader_version.clone());
        // What the loader itself carries (MixinExtras), read from its jar. Unknown = can't be wrong ("*").
        match self.loader_jar(ctx) {
            Some(loader) if loader.problem == Problem::None => {
                for nested in &loader.nested {
                    add_provided(&mut out, nested, nested.version.as_deref());
                }
            }
            _ => {
                out.insert("mixinextras".to_string(), "*".to_string());
            }
        }
        for m in self.enabled_mods() {
            add_provided(&mut out, m, m.version.as_deref());
        }
        out
    }

    fn loader_jar(&self, ctx: &Context) -> Option<Arc<ModInfo>> {
        let v = &self.loader_version;
        let jar = ctx.env.libraries().join("net/fabricmc/fabric-loader").join(v).join(format!("fabric-loader-{v}.jar"));
        jar.exists().then(|| modinfo::read_jar(&jar))
    }

    /// Disabled jars that would provide `id` if they were on.
    pub fn disabled_providers(&self, id: &str) -> Vec<Arc<ModInfo>> {
        self.mods
            .iter()
            .filter(|m| !m.enabled && m.problem == Problem::None && m.all_ids().iter().any(|i| i == id))
            .cloned()
            .collect()
    }

    /// The enabled jar whose own id (or a provided id) is `id`.
    pub fn enabled_by_id(&self, id: &str) -> Option<&Arc<ModInfo>> {
        self.enabled_mods().find(|m| m.id.as_deref() == Some(id) || m.provides.iter().any(|p| p == id))
    }

    /// The Modrinth record for a jar, if the launcher installed or identified it.
    pub fn asset_of(&self, file: &Path) -> Option<&InstalledAsset> {
        self.mod_assets.get(&name_of(file).replace(".disabled", ""))
    }

    /// Changes when anything the Doctor looks at changes.
    pub fn fingerprint(&self) -> String {
        let ram = self.ram_max_mb.map_or("null".to_string(), |r| r.to_string());
        let mut text = format!("{}|{}|{ram}", mc(&self.instance), self.graphics_api);
        for m in &self.mods {
            text.push_str(&format!("|{}:{}", name_of(&m.file), crate::java::s(&m.version)));
        }
        for path in self.packs.iter().map(|p| &p.file).chain(&self.shaders) {
            text.push('|');
            text.push_str(&name_of(path));
        }
        hash(&text)
    }

    /// What a later "what changed since?" compares against - stored in the Doctor's memory. Absent = null.
    pub fn mod_list(&self) -> Vec<Map<String, Value>> {
        self.mods
            .iter()
            .map(|m| {
                let mut out = Map::new();
                out.insert("file".into(), name_of(&m.file).replace(".disabled", "").into());
                if let Some(id) = &m.id {
                    out.insert("id".into(), id.clone().into());
                }
                out.insert("name".into(), m.display_name().into());
                if let Some(version) = &m.version {
                    out.insert("version".into(), version.clone().into());
                }
                out.insert("enabled".into(), m.enabled.into());
                if let Some(project) = self.asset_of(&m.file).and_then(|a| a.project_id.clone()) {
                    out.insert("project".into(), project.into());
                }
                out
            })
            .collect()
    }
}

/// The Java the launcher runs this version with.
pub fn java_for(mc_version: &str) -> u32 {
    if mc_version.starts_with("1.") {
        21
    } else {
        25
    }
}

fn add_provided(out: &mut HashMap<String, String>, m: &ModInfo, parent_version: Option<&str>) {
    let version = m.version.as_deref().or(parent_version);
    let value = version.unwrap_or("0").to_string();
    if let Some(id) = &m.id {
        match out.get(id) {
            None => {
                out.insert(id.clone(), value.clone());
            }
            Some(old) => {
                let merged = if old == "*" || value == "*" {
                    "*".to_string()
                } else if modinfo::compare(old, &value).is_ge() {
                    old.clone()
                } else {
                    value.clone()
                };
                out.insert(id.clone(), merged);
            }
        }
    }
    for p in &m.provides {
        out.entry(p.clone()).or_insert_with(|| value.clone());
    }
    for n in &m.nested {
        add_provided(out, n, version);
    }
}

/// A pack without a readable pack.mcmeta is skipped by the game at best.
fn broken_pack(file: &Path) -> bool {
    if file.is_dir() {
        return !file.join("pack.mcmeta").exists();
    }
    if !name_of(file).ends_with(".zip") {
        return false;
    }
    let read = || -> Option<bool> {
        let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(file).ok()?)).ok()?;
        let mut bytes = Vec::new();
        zip.by_name("pack.mcmeta").ok()?.read_to_end(&mut bytes).ok()?;
        let json = modinfo::lenient_json(&String::from_utf8_lossy(&bytes))?;
        Some(!json.as_object()?.contains_key("pack"))
    };
    read().unwrap_or(true)
}

/// The first 16 hex digits of the SHA-1.
pub fn hash(text: &str) -> String {
    Sha1::digest(text.as_bytes()).iter().take(8).map(|b| format!("{b:02x}")).collect()
}

/// `VersionPredicate.matches(JsonElement, String)`: a string, a number or an array of alternatives. (Unlike
/// `velo_core::modinfo::matches_requirement`, numbers and booleans are compared as text, as Java does.)
pub fn matches_element(requirement: Option<&Value>, version: Option<&str>) -> bool {
    let (Some(requirement), Some(version)) = (requirement, version) else {
        return true;
    };
    match requirement {
        Value::Array(any) => any.is_empty() || any.iter().filter_map(primitive_string).any(|r| modinfo::matches(&r, version)),
        other => primitive_string(other).is_none_or(|r| modinfo::matches(&r, version)),
    }
}

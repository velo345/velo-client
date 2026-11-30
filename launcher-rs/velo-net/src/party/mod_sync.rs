//! `party/PartyModSync`: "use the leader's mods" - applied temporarily, the player's own kept in `party-backup/`.

use crate::core::Core;
use crate::http::{Client, Redirect, Request};
use crate::json::{self, object};
use serde_json::{json, Value};
use sha1::{Digest, Sha1};
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::Duration;
use velo_core::instance::Instance;
use velo_core::modrinth::{self, ProjectVersion};
use velo_core::paths::Layout;
use velo_core::version::GameVersion;
use velo_core::{gson, log, store};

/// What applying did: which of the leader's mods couldn't be downloaded (not on Modrinth).
#[derive(Clone, Debug)]
pub struct Applied {
    pub installed: usize,
    pub missing: Vec<String>,
}

/// The two Modrinth lookups the party code makes (`ModrinthClient.versionByFileSha1` / `versions`).
pub trait ModLookup: Send + Sync {
    fn version_by_sha1(&self, sha1: &str) -> Option<ProjectVersion> {
        modrinth::version_by_sha1(sha1)
    }

    fn versions(&self, project: &str, mc: &str) -> Result<Vec<ProjectVersion>, String> {
        modrinth::versions(project, Some(mc), "mod", "fabric").map_err(|e| e.to_string())
    }
}

pub struct Modrinth;

impl ModLookup for Modrinth {}

pub struct PartyModSync {
    core: Arc<Core>,
    lookup: Arc<dyn ModLookup>,
    client: Client,
    /// Java's `synchronized` on apply / restore.
    lock: Mutex<()>,
}

pub(crate) fn sha1_hex(bytes: &[u8]) -> String {
    Sha1::digest(bytes).iter().map(|b| format!("{b:02x}")).collect()
}

fn managed_by_launcher(name: &str) -> bool {
    let n = name.to_lowercase();
    n.starts_with("velo-client-") || n.starts_with("velo-addons-") || n.starts_with("fabric-api-")
}

fn file_name(path: &Path) -> String {
    path.file_name().unwrap_or_default().to_string_lossy().into_owned()
}

fn is_mod_file(path: &Path) -> bool {
    let n = file_name(path).to_lowercase();
    n.ends_with(".jar") || n.ends_with(".jar.disabled")
}

fn list(dir: &Path) -> io::Result<Vec<PathBuf>> {
    std::fs::read_dir(dir)?.map(|e| e.map(|e| e.path())).collect()
}

fn own_mods(mods: &Path) -> io::Result<Vec<PathBuf>> {
    Ok(list(mods)?.into_iter().filter(|p| is_mod_file(p) && !managed_by_launcher(&file_name(p))).collect())
}

fn id_of(instance: &Instance) -> &str {
    instance.id.as_deref().unwrap_or_default()
}

impl PartyModSync {
    pub fn new(core: Arc<Core>, lookup: Arc<dyn ModLookup>) -> PartyModSync {
        PartyModSync { core, lookup, client: Client::secs(10, Redirect::Normal), lock: Mutex::new(()) }
    }

    fn guard(&self) -> MutexGuard<'_, ()> {
        self.lock.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub(crate) fn instances(&self) -> Vec<Instance> {
        store::load_instances(&Layout::new(self.core.env.root.clone()))
    }

    /// `InstanceStore.save`.
    pub(crate) fn save_instance(&self, instance: &Instance) -> io::Result<()> {
        self.core.env.ensure_instance_dirs(id_of(instance))?;
        store::save_instance(&Layout::new(self.core.env.root.clone()), instance)
    }

    /// Leader side: the sync payload (blocking - looks every jar up on Modrinth).
    pub fn build_sync(&self, instance: &Instance, mut status: impl FnMut(String)) -> io::Result<Value> {
        let mods = self.core.env.mods_dir(id_of(instance));
        let mut entries = Vec::new();
        if mods.is_dir() {
            let mut jars: Vec<PathBuf> = list(&mods)?
                .into_iter()
                .filter(|p| file_name(p).to_lowercase().ends_with(".jar") && !managed_by_launcher(&file_name(p)))
                .collect();
            jars.sort();
            let total = jars.len();
            for (i, jar) in jars.iter().enumerate() {
                let name = file_name(jar);
                status(format!("Looking up {name} ({}/{total})", i + 1));
                let sha1 = sha1_hex(&std::fs::read(jar)?);
                let mut entry = object([
                    ("name", name.clone().into()),
                    ("file", name.into()),
                    ("sha1", sha1.clone().into()),
                    ("size", std::fs::metadata(jar)?.len().into()),
                ]);
                if let Some(version) = self.lookup.version_by_sha1(&sha1) {
                    entry["projectId"] = json!(version.project_id);
                    entry["versionId"] = json!(version.id);
                    for file in &version.files {
                        if file.sha1().is_some_and(|s| s.eq_ignore_ascii_case(&sha1)) {
                            entry["url"] = file.url.clone().into();
                        }
                    }
                }
                entries.push(entry);
            }
        }
        Ok(object([("profile", json!(instance.name)), ("mcVersion", json!(instance.mc_version)), ("mods", Value::Array(entries))]))
    }

    fn state_file(&self, instance: &Instance) -> PathBuf {
        self.core.env.instance_dir(id_of(instance)).join("party-sync.json")
    }

    fn backup_dir(&self, instance: &Instance) -> PathBuf {
        self.core.env.instance_dir(id_of(instance)).join("party-backup")
    }

    pub fn is_synced(&self, instance: &Instance) -> bool {
        self.state_file(instance).exists()
    }

    /// `setAt` of the sync currently applied, or 0.
    pub fn applied_sync_time(&self, instance: &Instance) -> i64 {
        std::fs::read_to_string(self.state_file(instance))
            .ok()
            .and_then(|t| serde_json::from_str::<Value>(&t).ok())
            .and_then(|v| json::long_of(&v, "setAt"))
            .unwrap_or(0)
    }

    /// Every profile that still has a party sync applied.
    pub fn synced_instances(&self) -> Vec<Instance> {
        self.instances().into_iter().filter(|i| self.is_synced(i)).collect()
    }

    /// Member side: puts the leader's mods on `instance`, keeping the player's own safe. Blocking.
    pub fn apply(&self, instance: &Instance, sync: &Value, leader_name: &str, mut status: impl FnMut(String)) -> io::Result<Applied> {
        let _guard = self.guard();
        let mut instance = instance.clone();
        if self.is_synced(&instance) {
            self.restore_locked(&instance, &mut status)?;
            let id = instance.id.clone();
            if let Some(fresh) = self.instances().into_iter().find(|i| i.id == id) {
                instance = fresh;
            }
        }
        self.core.hooks.release_instant_play(id_of(&instance));
        let mods = self.core.env.mods_dir(id_of(&instance));
        let backup = self.backup_dir(&instance).join("mods");
        std::fs::create_dir_all(&mods)?;
        std::fs::create_dir_all(&backup)?;
        // 1. Download first - if that fails, nothing on the profile has changed yet.
        let cache = self.core.env.root.join("cache").join("party-mods");
        std::fs::create_dir_all(&cache)?;
        let mut missing = Vec::new();
        let mut to_install = Vec::new();
        let list_of_mods = sync.get("mods").and_then(Value::as_array).cloned().unwrap_or_default();
        let mut i = 0;
        for m in &list_of_mods {
            let (file, sha1, url) = (json::str_of(m, "file"), json::str_of(m, "sha1"), json::str_of(m, "url"));
            let (Some(file), Some(sha1)) = (file, sha1) else { continue };
            if file.contains('/') || file.contains('\\') || file.contains("..") {
                continue;
            }
            // the checksum names the cache file: nothing but a plain name may come out of it
            if sha1.contains(['/', '\\']) || sha1.contains("..") {
                missing.push(file);
                continue;
            }
            let cached = cache.join(format!("{}.jar", sha1.to_lowercase()));
            if !cached.exists() {
                let Some(url) = url.filter(|u| u.starts_with("https://cdn.modrinth.com/")) else {
                    missing.push(file);
                    continue;
                };
                i += 1;
                status(format!("Downloading {file} ({i}/{})", list_of_mods.len()));
                if let Err(e) = self.download(&url, &cached, &sha1) {
                    log::warn(format!("Party sync: couldn't download {file}: {e}"));
                    missing.push(file);
                    continue;
                }
            }
            to_install.push((cached, mods.join(file)));
        }

        // 2. Move the player's own mods aside.
        status("Backing up your mods".into());
        for own in own_mods(&mods)? {
            std::fs::rename(&own, backup.join(file_name(&own)))?;
        }
        // 3. Install the leader's.
        for (from, to) in &to_install {
            std::fs::copy(from, to)?;
        }
        // 4. Same Minecraft version as the leader, if it's one this launcher supports.
        let original_version = instance.mc_version.clone();
        if let Some(leader_version) = json::str_of(sync, "mcVersion").filter(|v| Some(v) != original_version.as_ref()) {
            if GameVersion::by_id(&leader_version).is_ok() {
                let mut changed = instance.clone();
                changed.mc_version = Some(leader_version);
                self.save_instance(&changed)?;
            } else {
                status(format!(
                    "The leader plays Minecraft {leader_version}, which this launcher doesn't support - keeping {}",
                    original_version.as_deref().unwrap_or("null")
                ));
            }
        }
        // null members are left out, as Gson's toJson does
        let mut state = serde_json::Map::new();
        if let Some(v) = original_version {
            state.insert("originalMcVersion".into(), v.into());
        }
        state.insert("leader".into(), leader_name.into());
        if let Some(p) = json::str_of(sync, "profile") {
            state.insert("profile".into(), p.into());
        }
        let now = crate::auth::session::now_millis();
        state.insert("setAt".into(), json::long_of(sync, "setAt").unwrap_or(now).into());
        state.insert("appliedAt".into(), crate::auth::session::now_millis().into());
        std::fs::write(self.state_file(&instance), gson::to_string(&state).map_err(io::Error::other)?)?;
        Ok(Applied { installed: to_install.len(), missing })
    }

    /// Puts the player's own mods and Minecraft version back. Blocking; safe to call when not synced.
    pub fn restore(&self, instance: &Instance, mut status: impl FnMut(String)) -> io::Result<()> {
        let _guard = self.guard();
        self.restore_locked(instance, &mut status)
    }

    fn restore_locked(&self, instance: &Instance, status: &mut dyn FnMut(String)) -> io::Result<()> {
        let state_file = self.state_file(instance);
        if !state_file.exists() {
            return Ok(());
        }
        status("Restoring your mods".into());
        self.core.hooks.release_instant_play(id_of(instance));
        let mods = self.core.env.mods_dir(id_of(instance));
        let backup = self.backup_dir(instance).join("mods");
        std::fs::create_dir_all(&mods)?;
        for jar in own_mods(&mods)? {
            let _ = std::fs::remove_file(jar);
        }
        if backup.is_dir() {
            for own in list(&backup)? {
                std::fs::rename(&own, mods.join(file_name(&own)))?;
            }
            std::fs::remove_dir(&backup)?;
            if let Err(e) = std::fs::remove_dir(self.backup_dir(instance)) {
                if e.kind() != io::ErrorKind::NotFound {
                    return Err(e);
                }
            }
        }
        let state: Value = serde_json::from_str(&std::fs::read_to_string(&state_file)?).map_err(io::Error::other)?;
        if let Some(original) = json::str_of(&state, "originalMcVersion").filter(|v| Some(v) != instance.mc_version.as_ref()) {
            let mut changed = instance.clone();
            changed.mc_version = Some(original);
            self.save_instance(&changed)?;
        }
        std::fs::remove_file(state_file)
    }

    fn download(&self, url: &str, target: &Path, sha1: &str) -> io::Result<()> {
        let request = Request::get(url).timeout(Duration::from_secs(180)).header("User-Agent", "VeloClientLauncher");
        let response = self.client.send(request).map_err(io::Error::other)?;
        if response.status != 200 {
            return Err(io::Error::other(format!("HTTP {}", response.status)));
        }
        let part = target.with_file_name(format!("{}.part", file_name(target)));
        std::io::copy(&mut response.reader(), &mut std::fs::File::create(&part)?)?;
        if !sha1.eq_ignore_ascii_case(&sha1_hex(&std::fs::read(&part)?)) {
            let _ = std::fs::remove_file(&part);
            return Err(io::Error::other("Checksum mismatch"));
        }
        std::fs::rename(part, target)
    }
}

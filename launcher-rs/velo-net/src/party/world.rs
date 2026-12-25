//! `party/WorldRelaunch`: after the game leaves `config/pending-world-join.json`, a temporary "World: <host>" profile
//! gets the host's mods and joins; it is deleted once that game has closed.

use super::mod_fix::MessageFn;
use super::mod_sync::PartyModSync;
use super::{pid_alive, ModLookup};
use crate::core::Core;
use crate::json::{self, compact, object};
use serde_json::Value;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::instance::{builtin_icons, store, Icon, Instance};
use velo_core::log;

const MARKER: &str = "velo-world-temporary";

/// Starts an instance (UI thread).
pub type LaunchWorld = Arc<dyn Fn(Instance) + Send + Sync>;

pub struct WorldRelaunch {
    core: Arc<Core>,
    sync: Arc<PartyModSync>,
    lookup: Arc<dyn ModLookup>,
    started: AtomicBool,
    /// Temporary world profiles waiting for their game to be done: instance id -> when it was launched.
    temporary: Mutex<HashMap<String, i64>>,
}

impl WorldRelaunch {
    pub fn new(core: Arc<Core>, sync: Arc<PartyModSync>, lookup: Arc<dyn ModLookup>) -> Arc<WorldRelaunch> {
        Arc::new(WorldRelaunch { core, sync, lookup, started: AtomicBool::new(false), temporary: Mutex::default() })
    }

    pub fn start(self: &Arc<Self>, launch: LaunchWorld, message: MessageFn) {
        if self.started.swap(true, Ordering::SeqCst) {
            return;
        }
        let this = Arc::clone(self);
        let _ = std::thread::Builder::new().name("velo-world-relaunch".into()).spawn(move || loop {
            std::thread::sleep(Duration::from_secs(3));
            this.check(&launch, &message);
        });
    }

    fn note(&self) -> PathBuf {
        self.core.env.config().join("pending-world-join.json")
    }

    /// One look at the note and the temporary profiles (blocking).
    pub fn check(&self, launch: &LaunchWorld, message: &MessageFn) {
        self.clean_up();
        if let Err(e) = self.try_check(launch, message) {
            log::warn(format!("World relaunch failed: {e}"));
            let _ = std::fs::remove_file(self.note());
            let message = Arc::clone(message);
            self.core.run_later(move || message("Couldn't relaunch".into(), e));
        }
    }

    fn try_check(&self, launch: &LaunchWorld, message: &MessageFn) -> Result<(), String> {
        let note = self.note();
        if !note.exists() {
            return Ok(());
        }
        let io = |e: std::io::Error| e.to_string();
        let missing = |key: &str| format!("the note has no \"{key}\"");
        let json: Value = serde_json::from_str(&std::fs::read_to_string(&note).map_err(io)?).map_err(|e| e.to_string())?;
        if !json::bool_of(&json, "relaunch") {
            return Ok(());
        }
        if crate::auth::session::now_millis() - json::long_of(&json, "at").ok_or_else(|| missing("at"))? > 10 * 60_000 {
            let _ = std::fs::remove_file(&note);
            return Ok(());
        }
        if pid_alive(json::long_of(&json, "pid").ok_or_else(|| missing("pid"))?) {
            return Ok(()); // the game is still closing
        }
        let version = json::str_of(&json, "version").ok_or_else(|| missing("version"))?;
        let host = json::str_of(&json, "hostName").ok_or_else(|| missing("hostName"))?;
        let instance = self.profile_for(&host, &version).map_err(io)?;
        let mut mods = Vec::new();
        let mut not_found = Vec::new();
        for m in json.get("mods").and_then(Value::as_array).ok_or_else(|| missing("mods"))? {
            let sha1 = json::str_of(m, "sha1");
            let name = json::str_of(m, "name").or_else(|| json::str_of(m, "id")).ok_or_else(|| missing("id"))?;
            let file = match json::str_of(m, "file") {
                Some(f) => f,
                None => format!("{}.jar", json::str_of(m, "id").ok_or_else(|| missing("id"))?),
            };
            let mut entry = object([("name", name.clone().into()), ("file", file.into())]);
            if let Some(sha1) = sha1 {
                entry["sha1"] = sha1.clone().into();
                if let Some(found) = self.lookup.version_by_sha1(&sha1) {
                    for f in &found.files {
                        if f.sha1().is_some_and(|s| s.eq_ignore_ascii_case(&sha1)) {
                            entry["url"] = f.url.clone().into();
                        }
                    }
                }
            }
            if entry.get("url").is_none() {
                not_found.push(name);
                continue;
            }
            mods.push(entry);
        }
        let sync = object([("profile", format!("{host}'s world").into()), ("mcVersion", version.into()), ("mods", Value::Array(mods))]);
        self.sync
            .apply(&instance, &sync, &host, |status| log::info(format!("World relaunch: {status}")))
            .map_err(io)?;
        // Now a plain join for the game that's about to start.
        let world = json::str_of(&json, "world").ok_or_else(|| missing("world"))?;
        let join = object([("world", world.into()), ("at", crate::auth::session::now_millis().into())]);
        std::fs::write(&note, compact(&join)).map_err(io)?;
        let ready = self.sync.instances().into_iter().find(|i| i.id == instance.id).unwrap_or(instance);
        self.temporary().insert(ready.id.clone().unwrap_or_default(), crate::auth::session::now_millis());
        let (launch, message) = (Arc::clone(launch), Arc::clone(message));
        self.core.run_later(move || {
            if !not_found.is_empty() {
                message("Some mods aren't on Modrinth".into(), format!("{} - ask {host} for them.", not_found.join(", ")));
            }
            launch(ready);
        });
        Ok(())
    }

    fn temporary(&self) -> std::sync::MutexGuard<'_, HashMap<String, i64>> {
        self.temporary.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// Deletes a temporary world profile once no game runs from its folder (from a minute after launch).
    fn clean_up(&self) {
        // also the ones from before a launcher restart (marked by a file in the profile folder)
        for instance in self.sync.instances() {
            if let Some(id) = instance.id {
                if self.core.env.instance_dir(&id).join(MARKER).exists() {
                    self.temporary().entry(id).or_insert(0);
                }
            }
        }
        let entries: Vec<(String, i64)> = self.temporary().iter().map(|(k, v)| (k.clone(), *v)).collect();
        for (id, launched) in entries {
            if crate::auth::session::now_millis() - launched < 60_000 {
                continue;
            }
            let dir = std::path::absolute(self.core.env.instance_dir(&id)).unwrap_or_default().to_string_lossy().into_owned();
            if any_process_mentions(&dir) {
                continue;
            }
            self.temporary().remove(&id);
            if let Some(instance) = self.sync.instances().into_iter().find(|i| i.id.as_deref() == Some(id.as_str())) {
                if let Err(e) = store::delete(&self.core.env, &instance) {
                    log::warn(format!("{e:#}"));
                }
                log::info(format!("Removed the temporary world profile {}", instance.name.as_deref().unwrap_or("")));
            }
        }
    }

    /// The profile for playing in `host`'s world.
    fn profile_for(&self, host: &str, version: &str) -> std::io::Result<Instance> {
        let name = format!("World: {host}");
        if let Some(instance) = self.sync.instances().into_iter().find(|i| i.name.as_deref() == Some(name.as_str())) {
            if instance.mc_version.as_deref() != Some(version) {
                let mut changed = instance;
                changed.mc_version = Some(version.to_string());
                self.sync.save_instance(&changed)?;
                return Ok(changed);
            }
            return Ok(instance);
        }
        let created = store::create_new(&self.core.env, &name, version, Icon::builtin(builtin_icons::DEFAULT))
            .map_err(std::io::Error::other)?;
        let id = created.id.clone().unwrap_or_default();
        store::skip_guide(&self.core.env, &id);
        // if this fails it is only cleaned up this session
        let _ = std::fs::write(self.core.env.instance_dir(&id).join(MARKER), "Temporary profile for a hosted world");
        Ok(created)
    }
}

fn any_process_mentions(dir: &str) -> bool {
    use sysinfo::{ProcessRefreshKind, ProcessesToUpdate, System, UpdateKind};
    let mut system = System::new();
    system.refresh_processes_specifics(ProcessesToUpdate::All, true, ProcessRefreshKind::nothing().with_cmd(UpdateKind::Always));
    system.processes().values().any(|p| p.cmd().iter().map(|a| a.to_string_lossy()).collect::<Vec<_>>().join(" ").contains(dir))
}

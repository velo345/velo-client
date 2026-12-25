//! `party/ModFixRelaunch`: after the game closes with `config/pending-mod-fix.json`, move the forbidden jars away,
//! install the recommended ones and start the profile again on the server.

use super::mod_sync::PartyModSync;
use super::{normalize, pid_alive, ModLookup};
use crate::core::Core;
use crate::http::{Client, Redirect, Request};
use crate::json;
use serde_json::Value;
use sha1::{Digest, Sha1};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::Duration;
use velo_core::instance::Instance;
use velo_core::log;
use velo_core::modrinth::VersionFile;
use velo_system::instant_play;

/// Starts the instance, joining the server (UI thread).
pub type Launch = Arc<dyn Fn(Instance, Option<String>) + Send + Sync>;
/// Shows a short message: title, text (UI thread).
pub type MessageFn = Arc<dyn Fn(String, String) + Send + Sync>;

pub struct ModFixRelaunch {
    core: Arc<Core>,
    sync: Arc<PartyModSync>,
    lookup: Arc<dyn ModLookup>,
    client: Client,
    started: AtomicBool,
}

impl ModFixRelaunch {
    pub fn new(core: Arc<Core>, sync: Arc<PartyModSync>, lookup: Arc<dyn ModLookup>) -> Arc<ModFixRelaunch> {
        Arc::new(ModFixRelaunch { core, sync, lookup, client: Client::secs(15, Redirect::Normal), started: AtomicBool::new(false) })
    }

    pub fn start(self: &Arc<Self>, launch: Launch, message: MessageFn) {
        if self.started.swap(true, Ordering::SeqCst) {
            return;
        }
        let this = Arc::clone(self);
        let _ = std::thread::Builder::new().name("velo-mod-fix".into()).spawn(move || loop {
            std::thread::sleep(Duration::from_secs(3));
            this.check(&launch, &message);
        });
    }

    fn note(&self) -> PathBuf {
        self.core.env.config().join("pending-mod-fix.json")
    }

    /// One look at the note (blocking).
    pub fn check(&self, launch: &Launch, message: &MessageFn) {
        if let Err(e) = self.try_check(launch, message) {
            log::warn(format!("Mod fix relaunch failed: {e}"));
            let _ = std::fs::remove_file(self.note());
            let message = Arc::clone(message);
            self.core.run_later(move || message("Couldn't fix the mods".into(), e));
        }
    }

    fn try_check(&self, launch: &Launch, message: &MessageFn) -> Result<(), String> {
        let note = self.note();
        if !note.exists() {
            return Ok(());
        }
        let io = |e: io::Error| e.to_string();
        let json: Value = serde_json::from_str(&std::fs::read_to_string(&note).map_err(io)?).map_err(|e| e.to_string())?;
        let missing = |key: &str| format!("the note has no \"{key}\"");
        if crate::auth::session::now_millis() - json::long_of(&json, "at").ok_or_else(|| missing("at"))? > 10 * 60_000 {
            let _ = std::fs::remove_file(&note);
            return Ok(());
        }
        if pid_alive(json::long_of(&json, "pid").ok_or_else(|| missing("pid"))?) {
            return Ok(()); // still closing
        }
        let _ = std::fs::remove_file(&note);
        let game_dir = normalize(Path::new(&json::str_of(&json, "gameDir").ok_or_else(|| missing("gameDir"))?));
        let found = self
            .sync
            .instances()
            .into_iter()
            .rfind(|i| i.id.as_deref().is_some_and(|id| normalize(&self.core.env.instance_dir(id)) == game_dir));
        let Some(instance) = found else {
            let message = Arc::clone(message);
            self.core
                .run_later(move || message("Couldn't fix the mods".into(), "That game didn't run from a Velo profile.".into()));
            return Ok(());
        };
        let id = instance.id.clone().unwrap_or_default();
        instant_play::release(&id);
        let mods = normalize(&self.core.env.mods_dir(&id));
        let disabled = mods.with_file_name("velo-disabled-mods");
        let mut moved = Vec::new();
        for entry in json.get("remove").and_then(Value::as_array).ok_or_else(|| missing("remove"))? {
            let jar = normalize(&mods.join(json::as_string(entry).ok_or_else(|| missing("remove"))?));
            if !jar.starts_with(&mods) || !jar.is_file() {
                continue;
            }
            std::fs::create_dir_all(&disabled).map_err(io)?;
            let name = jar.file_name().unwrap_or_default().to_string_lossy().into_owned();
            std::fs::rename(&jar, disabled.join(&name)).map_err(io)?;
            moved.push(name);
        }
        let mc = json::str_of(&json, "mc").or_else(|| instance.mc_version.clone()).unwrap_or_default();
        let mut added = Vec::new();
        let mut failed = Vec::new();
        for entry in json.get("add").and_then(Value::as_array).ok_or_else(|| missing("add"))? {
            let slug = json::str_of(entry, "modrinth").ok_or_else(|| missing("modrinth"))?;
            let label = json::str_of(entry, "label").unwrap_or_else(|| slug.clone());
            let installed = self.lookup.versions(&slug, &mc).and_then(|versions| {
                let version = versions.iter().find(|v| v.version_type.as_deref() == Some("release")).or_else(|| versions.first());
                let Some(file) = version.and_then(|v| v.primary_file()) else { return Ok(false) };
                self.download(file, &mods)?;
                Ok(true)
            });
            match installed {
                Ok(true) => added.push(label),
                Ok(false) => failed.push(label),
                Err(e) => {
                    log::warn(format!("Mod fix: couldn't install {slug}: {e}"));
                    failed.push(label);
                }
            }
        }
        let failures = if failed.is_empty() { String::new() } else { format!(", failed [{}]", failed.join(", ")) };
        log::info(format!(
            "Mod fix for {}: moved [{}], added [{}]{failures}",
            instance.name.as_deref().unwrap_or(""),
            moved.join(", "),
            added.join(", ")
        ));
        let server = json::str_of(&json, "server");
        let (launch, message) = (Arc::clone(launch), Arc::clone(message));
        self.core.run_later(move || {
            if !failed.is_empty() {
                message("Some mods couldn't be added".into(), format!("{} - not on Modrinth for Minecraft {mc}.", failed.join(", ")));
            }
            launch(instance, server);
        });
        Ok(())
    }

    fn download(&self, file: &VersionFile, mods: &Path) -> Result<(), String> {
        let target = normalize(&mods.join(&file.filename));
        if !target.starts_with(mods) {
            return Err("bad file name".into());
        }
        let temp = target.with_file_name(format!("{}.part", file.filename));
        let response = self.client.send(Request::get(&file.url).timeout_secs(120)).map_err(|e| e.message)?;
        if response.status != 200 {
            return Err(format!("HTTP {}", response.status));
        }
        let io = |e: io::Error| e.to_string();
        let mut digest = Sha1::new();
        {
            let mut input = response.reader();
            let mut out = std::fs::File::create(&temp).map_err(io)?;
            let mut buffer = vec![0u8; 64 * 1024];
            loop {
                let n = input.read(&mut buffer).map_err(io)?;
                if n == 0 {
                    break;
                }
                digest.update(&buffer[..n]);
                out.write_all(&buffer[..n]).map_err(io)?;
            }
        }
        let got: String = digest.finalize().iter().map(|b| format!("{b:02x}")).collect();
        if file.sha1().is_some_and(|s| !s.eq_ignore_ascii_case(&got)) {
            let _ = std::fs::remove_file(&temp);
            return Err("download didn't match its SHA-1".into());
        }
        std::fs::rename(temp, target).map_err(io)
    }
}

//! Loading and saving, with the Java stores' behaviour for missing and broken files.

use crate::gson;
use crate::instance::Instance;
use crate::paths::Layout;
use crate::server::{QuickLaunch, SavedServer, DEFAULT_PORT};
use crate::settings::Settings;
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::fs;
use std::io;
use std::path::Path;

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct PlayTime {
    pub millis_by_profile: IndexMap<String, i64>,
    pub sessions_by_profile: IndexMap<String, i32>,
    pub longest_session_millis: i64,
    pub first_recorded_epoch_millis: i64,
    #[serde(flatten)]
    pub unknown: Map<String, Value>,
}

impl PlayTime {
    /// Sessions under 10 seconds (crashes on start) aren't counted.
    pub fn record(&mut self, profile: &str, millis: i64, now_millis: i64) -> bool {
        if millis < 10_000 {
            return false;
        }
        *self.millis_by_profile.entry(profile.to_string()).or_default() += millis;
        *self.sessions_by_profile.entry(profile.to_string()).or_default() += 1;
        self.longest_session_millis = self.longest_session_millis.max(millis);
        if self.first_recorded_epoch_millis == 0 {
            self.first_recorded_epoch_millis = now_millis - millis;
        }
        true
    }
}

pub(crate) fn read<T: serde::de::DeserializeOwned>(path: &Path) -> Option<T> {
    gson::from_str(&fs::read_to_string(path).ok()?).ok()
}

/// Writes next to the file and renames over it, so a crash never leaves half a file.
pub(crate) fn write<T: Serialize + ?Sized>(path: &Path, value: &T) -> io::Result<()> {
    let text = gson::to_string(value).map_err(io::Error::other)?;
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let temp = path.with_extension(format!("tmp{}", std::process::id()));
    fs::write(&temp, text)?;
    fs::rename(&temp, path)
}

/// Every readable profile, oldest first; a broken instance.json hides only itself.
pub fn load_instances(layout: &Layout) -> Vec<Instance> {
    let mut found: Vec<Instance> = fs::read_dir(layout.instances())
        .into_iter()
        .flatten()
        .flatten()
        .filter(|e| e.path().is_dir())
        .filter_map(|e| read(&e.path().join("instance.json")))
        .collect();
    found.sort_by_key(|i| i.created_at_epoch_millis);
    found
}

pub fn save_instance(layout: &Layout, instance: &Instance) -> io::Result<()> {
    let id = instance.id.as_deref().ok_or_else(|| io::Error::other("profile without id"))?;
    write(&layout.instance_metadata(id), instance)
}

pub fn load_settings(layout: &Layout) -> Settings {
    read(&layout.config().join("launcher-settings.json")).unwrap_or_default()
}

pub fn save_settings(layout: &Layout, settings: &Settings) -> io::Result<()> {
    write(&layout.config().join("launcher-settings.json"), settings)
}

pub fn load_quick_launch(layout: &Layout) -> Vec<QuickLaunch> {
    read(&layout.config().join("quick_launch.json")).unwrap_or_default()
}

pub fn save_quick_launch(layout: &Layout, entries: &[QuickLaunch]) -> io::Result<()> {
    write(&layout.config().join("quick_launch.json"), entries)
}

/// A brand-new player starts with the partner server as an example, written once so removing it keeps it gone.
pub fn load_servers(layout: &Layout, new_id: impl FnOnce() -> String) -> Vec<SavedServer> {
    let path = layout.config().join("servers.json");
    if path.exists() {
        let mut servers: Vec<SavedServer> = read(&path).unwrap_or_default();
        servers.iter_mut().for_each(SavedServer::normalize);
        return servers;
    }
    let played = load_quick_launch(layout)
        .iter()
        .any(|e| e.server_address.as_deref().is_some_and(|a| !a.trim().is_empty()));
    let mut servers = Vec::new();
    if !played {
        servers.push(SavedServer {
            id: Some(new_id()),
            name: Some("LuckySMP".into()),
            host: "luckysmp.net".into(),
            port: DEFAULT_PORT,
            ..Default::default()
        });
    }
    // read-only config: show it this time anyway
    let _ = write(&path, &servers);
    servers
}

pub fn save_servers(layout: &Layout, servers: &[SavedServer]) -> io::Result<()> {
    write(&layout.config().join("servers.json"), servers)
}

pub fn load_play_time(layout: &Layout) -> PlayTime {
    read(&layout.config().join("playtime.json")).unwrap_or_default()
}

pub fn save_play_time(layout: &Layout, data: &PlayTime) -> io::Result<()> {
    write(&layout.config().join("playtime.json"), data)
}

/// `SavedServerStore.add`.
pub fn add_server(layout: &Layout, name: &str, host: &str, port: i32, instance_id: Option<&str>) -> io::Result<SavedServer> {
    let mut servers = load_servers(layout, crate::files::uuid);
    let mut entry = SavedServer {
        id: Some(crate::files::uuid()),
        name: Some(name.to_string()),
        host: host.to_string(),
        port,
        instance_id: instance_id.map(str::to_string),
        unknown: Map::new(),
    };
    entry.normalize();
    servers.push(entry.clone());
    save_servers(layout, &servers)?;
    Ok(entry)
}

/// `SavedServerStore.update` (matched by id).
pub fn update_server(layout: &Layout, updated: &SavedServer) -> io::Result<()> {
    let mut servers = load_servers(layout, crate::files::uuid);
    let mut updated = updated.clone();
    updated.normalize();
    servers.iter_mut().filter(|s| s.id == updated.id).for_each(|s| *s = updated.clone());
    save_servers(layout, &servers)
}

/// `SavedServerStore.remove`.
pub fn remove_server(layout: &Layout, id: &str) -> io::Result<()> {
    let mut servers = load_servers(layout, crate::files::uuid);
    servers.retain(|s| s.id.as_deref() != Some(id));
    save_servers(layout, &servers)
}

/// `QuickLaunchStore.recordLaunch`.
pub fn record_quick_launch(layout: &Layout, instance_id: &str, server: Option<&str>) -> io::Result<()> {
    let mut entries = load_quick_launch(layout);
    crate::server::record_launch(&mut entries, instance_id, server, crate::files::now_millis());
    save_quick_launch(layout, &entries)
}

/// `PlayTimeStore.record`: one finished session, saved.
pub fn record_play_time(layout: &Layout, profile_id: &str, millis: i64) {
    let mut data = load_play_time(layout);
    if data.record(profile_id, millis, crate::files::now_millis()) {
        // stats only
        let _ = save_play_time(layout, &data);
    }
}

impl PlayTime {
    pub fn total_millis(&self) -> i64 {
        self.millis_by_profile.values().sum()
    }

    pub fn total_sessions(&self) -> i32 {
        self.sessions_by_profile.values().sum()
    }
}

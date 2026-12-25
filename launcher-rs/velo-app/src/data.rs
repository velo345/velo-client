//! What the screens read from disk: profiles, servers, quick launch, settings (velo-core does the files).

use velo_core::env::Env;
use velo_core::instance::{store, Instance};
use velo_core::paths::Layout;
use velo_core::server::{QuickLaunch, SavedServer};
use velo_core::settings::Settings;

fn layout(env: &Env) -> Layout {
    Layout::new(env.root.clone())
}

pub fn instances(env: &Env) -> Vec<Instance> {
    store::load_all(env)
}

pub fn instance(env: &Env, id: &str) -> Option<Instance> {
    instances(env).into_iter().find(|i| id_of(i) == id)
}

pub fn id_of(i: &Instance) -> &str {
    i.id.as_deref().unwrap_or("")
}

pub fn name_of(i: &Instance) -> &str {
    i.name.as_deref().unwrap_or("")
}

pub fn version_of(i: &Instance) -> &str {
    i.mc_version.as_deref().unwrap_or("")
}

/// `LauncherSettings.get()`.
pub fn settings(env: &Env) -> Settings {
    velo_core::store::load_settings(&layout(env))
}

/// `LauncherSettings.save`: read, change, write.
pub fn update_settings(env: &Env, change: impl FnOnce(&mut Settings)) {
    let mut s = settings(env);
    change(&mut s);
    if let Err(e) = velo_core::store::save_settings(&layout(env), &s) {
        velo_system::log::info(format!("Couldn't save the launcher settings: {e}"));
    }
}

pub fn quick_launch(env: &Env) -> Vec<QuickLaunch> {
    velo_core::store::load_quick_launch(&layout(env))
}

pub fn record_quick_launch(env: &Env, instance_id: &str, server: Option<&str>) {
    if let Err(e) = velo_core::store::record_quick_launch(&layout(env), instance_id, server) {
        velo_system::log::info(format!("Couldn't save quick launch: {e}"));
    }
}

pub fn servers(env: &Env) -> Vec<SavedServer> {
    velo_core::store::load_servers(&layout(env), new_id)
}

fn new_id() -> String {
    // a random id in the shape of Java's UUID.randomUUID()
    use std::hash::{BuildHasher, Hasher};
    let part = || std::collections::hash_map::RandomState::new().build_hasher().finish();
    let (a, b) = (part(), part());
    format!(
        "{:08x}-{:04x}-4{:03x}-{:04x}-{:012x}",
        (a >> 32) as u32,
        (a >> 16) as u16,
        a as u16 & 0x0fff,
        0x8000 | ((b >> 48) as u16 & 0x3fff),
        b & 0xffff_ffff_ffff
    )
}

pub fn play_time(env: &Env) -> velo_core::store::PlayTime {
    velo_core::store::load_play_time(&layout(env))
}

/// `modCount`: the jars in the profile's mods folder, without Velo's own and the Fabric API.
pub fn mod_count(env: &Env, instance_id: &str) -> usize {
    let Ok(dir) = std::fs::read_dir(env.mods_dir(instance_id)) else { return 0 };
    dir.flatten()
        .map(|e| e.file_name().to_string_lossy().into_owned())
        .filter(|n| n.ends_with(".jar") && !n.starts_with("velo-client-") && !n.starts_with("fabric-api-"))
        .count()
}

/// `HomeLaunchTarget`.
#[derive(Clone)]
pub struct Target {
    pub instance: Instance,
    pub server_address: Option<String>,
}

impl Target {
    pub fn is_server(&self) -> bool {
        self.server_address.is_some()
    }
}

/// `orderedLaunchTargetsForHome`: what was played last first, then the never-started profiles, newest first.
pub fn ordered_launch_targets(env: &Env) -> Vec<Target> {
    let all = instances(env);
    let mut targets = Vec::new();
    let mut covered = std::collections::HashSet::new();
    for entry in quick_launch(env) {
        let Some(instance) = all.iter().find(|i| Some(id_of(i)) == entry.instance_id.as_deref()) else { continue };
        if entry.server_address.as_deref().is_none_or(|a| a.trim().is_empty()) {
            covered.insert(id_of(instance).to_string());
        }
        targets.push(Target { instance: instance.clone(), server_address: entry.server_address.clone() });
    }
    let mut never: Vec<&Instance> = all.iter().filter(|i| !covered.contains(id_of(i))).collect();
    never.sort_by_key(|i| std::cmp::Reverse(i.created_at_epoch_millis));
    targets.extend(never.into_iter().map(|i| Target { instance: i.clone(), server_address: None }));
    targets
}

/// The saved server for an address, if any.
pub fn saved_server<'a>(servers: &'a [SavedServer], address: &str) -> Option<&'a SavedServer> {
    servers.iter().find(|s| s.address().eq_ignore_ascii_case(address))
}

/// `homeTargetServerName` / `describeRunningTarget`: the saved name of this exact address (case matters here, unlike
/// [`server_name_for`]), else the address itself.
pub fn saved_name_exact(env: &Env, address: &str) -> String {
    servers(env).iter().find(|s| s.address() == address).and_then(|s| s.name.clone()).unwrap_or_else(|| address.to_string())
}

/// `serverNameFor`.
pub fn server_name_for(env: &Env, address: &str) -> String {
    saved_server(&servers(env), address).and_then(|s| s.name.clone()).unwrap_or_else(|| address.to_string())
}

pub fn parse_host(address: &str) -> String {
    match address.rfind(':') {
        Some(i) if i > 0 => address[..i].to_string(),
        _ => address.to_string(),
    }
}

pub fn parse_port(address: &str) -> i32 {
    match address.rfind(':') {
        Some(i) if i > 0 => address[i + 1..].parse().unwrap_or(25565),
        _ => 25565,
    }
}

pub fn last_launched(entries: &[QuickLaunch], instance_id: &str) -> Option<i64> {
    entries.iter().filter(|e| e.instance_id.as_deref() == Some(instance_id)).map(|e| e.last_launched_epoch_millis).max()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn env_in(root: &std::path::Path) -> Env {
        Env {
            app_version: "0".into(),
            dev: false,
            root: root.to_path_buf(),
            shared_root: root.to_path_buf(),
            resources: root.to_path_buf(),
            java_home: root.to_path_buf(),
            java_feature: 0,
        }
    }

    #[test]
    fn server_names_match_like_java() {
        // inside the build folder (never /tmp), cleared before and after
        let dir = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../target/velo-data-test");
        let _ = std::fs::remove_dir_all(&dir);
        let env = env_in(&dir);
        velo_core::store::add_server(&layout(&env), "Lucky", "Play.Lucky.net", 25565, None).unwrap();
        // `serverNameFor` compares ignoring case, `homeTargetServerName` / `describeRunningTarget` exactly
        assert_eq!(server_name_for(&env, "play.lucky.net"), "Lucky");
        assert_eq!(saved_name_exact(&env, "Play.Lucky.net"), "Lucky");
        assert_eq!(saved_name_exact(&env, "play.lucky.net"), "play.lucky.net");
        assert_eq!(saved_name_exact(&env, "other.net"), "other.net");
        let _ = std::fs::remove_dir_all(&dir);
    }
}

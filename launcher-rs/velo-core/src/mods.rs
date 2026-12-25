//! `launch/GameJars`, `FabricApiInstaller`, `PerformanceModsInstaller` and the version check of `PlusAddons`:
//! what a launch puts into the profile's mods folder.

use crate::download;
use crate::env::Env;
use crate::log;
use crate::modinfo;
use crate::modrinth::{self, ProjectVersion};
use crate::version::{GameVersion, ORDINAL_1_21_11};
use anyhow::{anyhow, Result};
use indexmap::{IndexMap, IndexSet};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::time::Duration;

fn list(dir: &Path) -> Vec<(String, PathBuf)> {
    let mut files: Vec<(String, PathBuf)> = std::fs::read_dir(dir)
        .into_iter()
        .flatten()
        .flatten()
        .map(|e| (e.file_name().to_string_lossy().into_owned(), e.path()))
        .collect();
    files.sort();
    files
}

fn size(file: &Path) -> Option<u64> {
    std::fs::metadata(file).ok().map(|m| m.len())
}

fn remove_with_disabled(mods_dir: &Path, name: &str) {
    let _ = std::fs::remove_file(mods_dir.join(name));
    let _ = std::fs::remove_file(mods_dir.join(format!("{name}.disabled")));
}

fn fabric_json(jar: &Path) -> Option<Value> {
    let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(jar).ok()?)).ok()?;
    let mut text = String::new();
    std::io::Read::read_to_string(&mut zip.by_name("fabric.mod.json").ok()?, &mut text).ok()?;
    modinfo::lenient_json(&text)
}

// ---------------------------------------------------------------- the Velo jar

fn is_velo_jar(name: &str) -> bool {
    name.starts_with("velo-client-") && name.ends_with(".jar")
}

/// `UpdateService.compare`: dotted, dashed or plussed versions number by number.
pub fn compare_versions(a: &str, b: &str) -> std::cmp::Ordering {
    let parts = |v: &str| -> Vec<i64> { v.split(['.', '+', '-']).map(|p| p.parse().unwrap_or(0)).collect() };
    let (x, y) = (parts(a), parts(b));
    (0..x.len().max(y.len())).map(|i| x.get(i).unwrap_or(&0).cmp(y.get(i).unwrap_or(&0))).find(|o| o.is_ne()).unwrap_or(std::cmp::Ordering::Equal)
}

/// The jar this launcher would install: a downloaded update that is at least as new (never in tester builds),
/// else the bundled one.
pub fn current_jar(env: &Env, key: &str) -> Result<Option<Vec<u8>>> {
    let Some(path) = current_jar_path(env, key) else {
        return Ok(None);
    };
    match std::fs::read(path) {
        Ok(bytes) => Ok(Some(bytes)),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(e.into()),
    }
}

/// Where [`current_jar`] reads from (None: no jar for `key`).
pub fn current_jar_path(env: &Env, key: &str) -> Option<std::path::PathBuf> {
    let cached = game_jars_dir(env).join(format!("{key}.jar"));
    if !env.dev && cached.exists() && cached_is_current(env, key) {
        return Some(cached);
    }
    let bundled = env.resources.join("gamejars").join(format!("{key}.jar"));
    bundled.exists().then_some(bundled)
}

/// `updates/gamejars`: mod jars the updater downloaded, and since release zips stopped carrying them, the jars Play
/// fetches for the versions a player really uses.
pub fn game_jars_dir(env: &Env) -> PathBuf {
    env.app_dir().join("updates").join("gamejars")
}

/// The plain `key=value` lines of `updates/gamejars/cache.properties` (the keys written there need no escaping).
fn cache_properties(env: &Env) -> Vec<(String, String)> {
    std::fs::read_to_string(game_jars_dir(env).join("cache.properties"))
        .unwrap_or_default()
        .lines()
        .filter(|l| !l.starts_with('#') && !l.starts_with('!'))
        .filter_map(|l| l.split_once('='))
        .map(|(k, v)| (k.trim().to_string(), v.trim().to_string()))
        .collect()
}

/// Whether the downloaded `<key>.jar` is meant for this launcher. Each jar has its own release version
/// (`jar.<key>`), because Play fetches one version at a time; `jar.<key>.launcher` marks the newest jar there was when
/// this launcher fetched it (a launcher built after its release, a 4-part hotfix version). Files written by older
/// launchers only have the one `version` for every jar.
pub fn cached_is_current(env: &Env, key: &str) -> bool {
    let props = cache_properties(env);
    let get = |name: &str| props.iter().rev().find(|(k, _)| k == name).map(|(_, v)| v.as_str());
    if get(&format!("jar.{key}.launcher")) == Some(env.app_version.as_str()) {
        return true;
    }
    let version = get(&format!("jar.{key}")).or_else(|| get("version")).unwrap_or("0");
    compare_versions(version, &env.app_version).is_ge()
}

/// Play has to download the Velo jar for `key` first: nothing bundled, nothing downloaded for this launcher. Tester
/// builds never download (their jars are dev builds that only come bundled).
pub fn needs_download(env: &Env, key: &str) -> bool {
    !env.dev && current_jar_path(env, key).is_none()
}

/// A downloaded jar for `key` from an older release, the best there is when Play couldn't download the current one.
pub fn stale_jar_path(env: &Env, key: &str) -> Option<PathBuf> {
    let cached = game_jars_dir(env).join(format!("{key}.jar"));
    (!env.dev && cached.exists()).then_some(cached)
}

pub fn install_client_jar(env: &Env, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    let result = client_jar(env, mods_dir, version);
    disable_mismatched_addons(mods_dir);
    result
}

fn client_jar(env: &Env, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    std::fs::create_dir_all(mods_dir)?;
    let Some(bundled) = current_jar(env, version.id)? else {
        if version.ordinal < ORDINAL_1_21_11 {
            log::info(format!("No velo-client jar for Minecraft {} yet - launching without it", version.id));
            return Ok(());
        }
        if needs_download(env, version.id) {
            // release launchers carry no game jars: Play downloads this version's (velo-system game_jars::ensure)
            log::info(format!("No velo-client jar for Minecraft {} here yet - Play downloads it", version.id));
            return Ok(());
        }
        return Err(anyhow!("No bundled velo-client jar for Minecraft {} (was the launcher built with its game jars?)", version.id));
    };
    let dest = mods_dir.join(format!("velo-client-{}.jar", version.id));
    if std::fs::read(&dest).is_ok_and(|have| have == bundled) {
        return Ok(());
    }
    for (name, file) in list(mods_dir) {
        if is_velo_jar(&name) && std::fs::remove_file(&file).is_err() {
            log::warn(format!("Couldn't remove old mod jar {name} (likely still open in another running instance of this profile) - leaving it in place"));
        }
    }
    if let Err(e) = std::fs::write(&dest, bundled) {
        log::warn(format!("Couldn't update {} (likely locked by another running instance of this profile): {e}", dest.display()));
    }
    Ok(())
}

// ---------------------------------------------------------------- add-ons built for another client build

fn is_addons_jar(name: &str) -> bool {
    name.starts_with("velo-addons-") && (name.ends_with(".jar") || name.ends_with(".jar.disabled") || name.ends_with(".jar.mismatch"))
}

fn required_client_version(jar: &Path) -> Option<String> {
    let dep = fabric_json(jar)?.get("depends")?.get("velo-client")?.clone();
    let value = dep.as_array().map_or_else(|| dep.as_str(), |a| a.first().and_then(Value::as_str))?.to_string();
    let value = value.trim_start_matches(|c: char| c == '=' || c.is_whitespace()).trim().to_string();
    let valid = value.starts_with(|c: char| c.is_ascii_digit()) && value.chars().all(|c| c.is_ascii_alphanumeric() || ".+-".contains(c));
    valid.then_some(value)
}

/// An Addons jar for another client build would crash the game: park it until they match again.
pub fn disable_mismatched_addons(mods_dir: &Path) {
    let all = list(mods_dir);
    let client = all
        .iter()
        .rev()
        .find(|(name, _)| is_velo_jar(name))
        .and_then(|(_, p)| fabric_json(p)?.get("version")?.as_str().map(str::to_string));
    let Some(client) = client else {
        return;
    };
    for (name, jar) in all.iter().filter(|(n, _)| is_addons_jar(n) && n.ends_with(".jar")) {
        if let Some(wanted) = required_client_version(jar).filter(|w| *w != client) {
            if std::fs::rename(jar, mods_dir.join(format!("{name}.mismatch"))).is_ok() {
                log::info(format!("Switched off {name}: it needs Velo Client {wanted}, this profile has {client}"));
            }
        }
    }
    for (name, jar) in all.iter().filter(|(n, _)| n.starts_with("velo-addons-") && n.ends_with(".jar.mismatch")) {
        if required_client_version(jar).is_none_or(|w| w == client) {
            let _ = std::fs::rename(jar, mods_dir.join(name.trim_end_matches(".mismatch")));
        }
    }
}

// ---------------------------------------------------------------- Fabric API / Ornithe Standard Libraries

const FABRIC_MAVEN: &str = "https://maven.fabricmc.net/";
const API_GROUP: &str = "net/fabricmc/fabric-api/fabric-api/";

fn is_fabric_api(name: &str) -> bool {
    (name.starts_with("fabric-api-") || name.starts_with("legacy-fabric-api-")) && name.ends_with(".jar")
}

fn api_numbers(version: &str) -> Vec<u64> {
    version
        .split('+')
        .next()
        .unwrap_or("")
        .split('.')
        .map(|p| p.chars().take_while(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0))
        .collect()
}

/// The newer of two Fabric API versions, counting only candidates for this Minecraft version.
fn newer<'a>(current: &'a str, candidate: &'a str, mc: &str) -> &'a str {
    if !candidate.ends_with(&format!("+{mc}")) {
        return current;
    }
    let (a, b) = (api_numbers(current), api_numbers(candidate));
    for i in 0..a.len().max(b.len()) {
        let (x, y) = (a.get(i).copied().unwrap_or(0), b.get(i).copied().unwrap_or(0));
        if x != y {
            return if y > x { candidate } else { current };
        }
    }
    current
}

fn newest_api(env: &Env, version: &GameVersion) -> String {
    static NEWEST: std::sync::Mutex<Vec<(&str, String)>> = std::sync::Mutex::new(Vec::new());
    if let Some((_, v)) = NEWEST.lock().unwrap_or_else(|e| e.into_inner()).iter().find(|(id, _)| *id == version.id) {
        return v.clone();
    }
    let best = look_up_newest_api(env, version);
    NEWEST.lock().unwrap_or_else(|e| e.into_inner()).push((version.id, best.clone()));
    best
}

fn look_up_newest_api(env: &Env, version: &GameVersion) -> String {
    let mc = version.id;
    let mut best = version.fabric_api.to_string();
    if let Ok(xml) = download::get_text(&format!("{FABRIC_MAVEN}{API_GROUP}maven-metadata.xml"), Duration::from_secs(10)) {
        for part in xml.split("<version>").skip(1) {
            if let Some((candidate, _)) = part.split_once("</version>") {
                best = newer(&best, candidate, mc).to_string();
            }
        }
        return best;
    }
    if let Ok(versions) = modrinth::versions("fabric-api", Some(mc), "mod", "fabric") {
        for candidate in versions.iter().filter_map(|v| v.version_number.as_deref()) {
            best = newer(&best, candidate, mc).to_string();
        }
        if best != version.fabric_api {
            return best;
        }
    }
    let dir = env.libraries().join(API_GROUP);
    for (name, path) in list(&dir) {
        if path.join(format!("fabric-api-{name}.jar")).exists() {
            best = newer(&best, &name, mc).to_string();
        }
    }
    best
}

pub fn install_fabric_api(env: &Env, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    if version.ornithe {
        return install_osl(env, mods_dir, version);
    }
    std::fs::create_dir_all(mods_dir)?;
    let api = newest_api(env, version);
    let target_name = format!("fabric-api-{api}.jar");
    let relative = format!("{API_GROUP}{api}/{target_name}");
    let cached = env.libraries().join(&relative);
    if let Err(maven_down) = download::ensure(env, &format!("{FABRIC_MAVEN}{relative}"), &cached, None, -1, &|_| {}) {
        let from_modrinth = modrinth::versions("fabric-api", Some(version.id), "mod", "fabric")
            .ok()
            .and_then(|all| all.into_iter().find(|v| v.version_number.as_deref() == Some(api.as_str())))
            .and_then(|v| v.primary_file().cloned())
            .is_some_and(|f| download::ensure(env, &f.url, &cached, f.sha1(), f.size, &|_| {}).is_ok());
        if !from_modrinth {
            return Err(maven_down);
        }
    }
    let target = mods_dir.join(&target_name);
    for (name, _) in list(mods_dir).iter().filter(|(n, _)| is_fabric_api(n)) {
        let prefix = if name.starts_with("legacy-fabric-api-") { "legacy-fabric-api-" } else { "fabric-api-" };
        let have = &name[prefix.len()..name.len() - 4];
        // the player's own newer build stays
        if newer(&api, have, version.id) == have && have != api {
            return Ok(());
        }
    }
    let up_to_date = target.exists() && size(&target) == size(&cached);
    for (name, file) in list(mods_dir) {
        if is_fabric_api(&name) && name != target_name {
            let _ = std::fs::remove_file(file);
        }
    }
    if !up_to_date {
        std::fs::copy(&cached, target)?;
    }
    Ok(())
}

fn install_osl(env: &Env, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    std::fs::create_dir_all(mods_dir)?;
    for (name, file) in list(mods_dir) {
        if name.starts_with("legacy-fabric-api-") {
            let _ = std::fs::remove_file(file);
        }
    }
    let cache_dir = env.libraries().join("modrinth").join("osl").join(version.id);
    let mut cached = None;
    match modrinth::versions("osl", Some(version.id), "mod", "ornithe") {
        Ok(versions) => {
            if let Some(file) = versions.iter().filter_map(|v| v.primary_file()).find(|f| f.is_plain_jar()) {
                let dest = cache_dir.join(&file.filename);
                download::ensure(env, &file.url, &dest, file.sha1(), file.size, &|_| {})?;
                cached = Some(dest);
            }
        }
        Err(offline) => {
            cached = list(&cache_dir).into_iter().rev().find(|(n, _)| n.ends_with(".jar")).map(|(_, p)| p);
            if cached.is_none() {
                return Err(offline);
            }
        }
    }
    let cached = cached.ok_or_else(|| anyhow!("No Ornithe Standard Libraries build for Minecraft {}", version.id))?;
    let name = cached.file_name().ok_or_else(|| anyhow!("no file name"))?.to_os_string();
    let target = mods_dir.join(&name);
    for (other, file) in list(mods_dir) {
        let osl = other.starts_with("osl-") || other.starts_with("ornithe-standard-libraries-");
        if osl && other.ends_with(".jar") && file != target {
            let _ = std::fs::remove_file(file);
        }
    }
    if !target.exists() || size(&target) != size(&cached) {
        std::fs::copy(&cached, target)?;
    }
    Ok(())
}

// ---------------------------------------------------------------- performance mods

/// `(Modrinth slug, mod id)` in install order.
const MODS: [(&str, &str); 18] = [
    ("sodium", "sodium"),
    ("lithium", "lithium"),
    ("ferrite-core", "ferritecore"),
    ("entityculling", "entityculling"),
    ("immediatelyfast", "immediatelyfast"),
    ("modernfix", "modernfix"),
    ("gnetum", "gnetum"),
    ("ixeris", "ixeris"),
    ("cull-fewer-leaves", "cull-fewer-leaves"),
    ("windows-priority-boost", "windows-priority-boost"),
    ("badoptimizations", "badoptimizations"),
    ("better-block-entities", "betterblockentities"),
    ("fabric-language-kotlin", "fabric-language-kotlin"),
    ("fzzy-config", "fzzy_config"),
    ("particle-core", "particle_core"),
    ("krypton", "krypton"),
    ("fast-ip-ping", "fastipping"),
    ("wavey-capes", "waveycapes"),
];
const LEGACY_MODS: [(&str, &str); 7] = [
    ("pylon", "pylon"),
    ("argentum", "argentum"),
    ("argentum-extras", "argentum-extras"),
    ("cera", "cera"),
    ("sarcio", "sarcio"),
    ("exploint", "exploint"),
    ("windows-priority-boost", "windows-priority-boost"),
];
const ONLY_ON: [(&str, &str); 1] = [("windows-priority-boost", "windows")];
/// Dependencies we install ourselves: Modrinth project id -> mod id.
const OWN_DEPENDENCIES: [(&str, &str); 5] = [
    ("AANobbMI", "sodium"),
    ("EHGtwpJv", "osl"),
    ("QRMV06RW", "argentum"),
    ("Ha28R6CL", "fabric-language-kotlin"),
    ("hYykXjDp", "fzzy_config"),
];
const NEEDS: [(&str, &str); 6] = [
    ("cull-fewer-leaves", "sodium"),
    ("argentum-extras", "argentum"),
    ("cera", "argentum"),
    ("better-block-entities", "sodium"),
    ("fzzy-config", "fabric-language-kotlin"),
    ("particle-core", "fzzy_config"),
];
const CLASHES: [(&str, &str); 3] = [("cull-fewer-leaves", "moreculling"), ("sarcio", "zirconium"), ("gnetum", "vulkanmod")];
const RETIRED: [(&str, &str); 2] = [("modmenu", "modmenu"), ("placeholder-api", "placeholder-api")];
/// `(slug, game version)`: mods of ours that cost more than they save there. Gnetum on 1.21.11 halves the frame rate
/// (measured 2026-12-25: 680 to 1250 FPS without it, the same picture) and keeps Velo's Vulkan renderer off.
const SLOW_ON: [(&str, &str); 1] = [("gnetum", "1.21.11")];
const FABRIC_API_PROJECT: &str = "P7dR8mSH";
const PLACEHOLDER_API_PROJECT: &str = "eXts2L7r";
pub(crate) const STATE_FILE: &str = "velo-performance-mods.json";

fn get<'a>(table: &[(&str, &'a str)], key: &str) -> Option<&'a str> {
    table.iter().find(|(k, _)| *k == key).map(|(_, v)| *v)
}

fn mods_for(version: &GameVersion) -> &'static [(&'static str, &'static str)] {
    if version.ornithe {
        &LEGACY_MODS
    } else {
        &MODS
    }
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct State {
    pub enabled: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub game_version: Option<String>,
    pub installed: IndexMap<String, String>,
    pub seen: IndexSet<String>,
    pub distant_horizons: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distant_horizons_file: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distant_horizons_game_version: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub c2me_file: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub c2me_game_version: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub alternate_current_file: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub alternate_current_game_version: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub vulkan_mod_file: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub vulkan_mod_game_version: Option<String>,
    pub vulkan_parked: Vec<String>,
    /// Iris jars set aside for one start: installed, but with no shader pack on it only kept the game on OpenGL.
    #[serde(default)]
    pub iris_parked: Vec<String>,
    /// The player switched a set-aside Iris back on by hand: it stays, whatever the shader pack.
    #[serde(default)]
    pub iris_kept: bool,
}

impl Default for State {
    fn default() -> Self {
        State {
            enabled: true,
            game_version: None,
            installed: IndexMap::new(),
            seen: IndexSet::new(),
            distant_horizons: false,
            distant_horizons_file: None,
            distant_horizons_game_version: None,
            c2me_file: None,
            c2me_game_version: None,
            alternate_current_file: None,
            alternate_current_game_version: None,
            vulkan_mod_file: None,
            vulkan_mod_game_version: None,
            vulkan_parked: Vec::new(),
            iris_parked: Vec::new(),
            iris_kept: false,
        }
    }
}

pub fn read_state(env: &Env, id: &str) -> State {
    let file = env.instance_dir(id).join(STATE_FILE);
    match std::fs::read_to_string(file) {
        Ok(text) => crate::gson::from_str(&text).unwrap_or_else(|e| {
            log::warn(format!("Couldn't read {STATE_FILE} - starting fresh: {e}"));
            State::default()
        }),
        Err(_) => State::default(),
    }
}

pub fn write_state(env: &Env, id: &str, state: &State) {
    let dir = env.instance_dir(id);
    let result = std::fs::create_dir_all(&dir)
        .and_then(|_| crate::gson::to_string(state).map_err(std::io::Error::other))
        .and_then(|text| std::fs::write(dir.join(STATE_FILE), text));
    if let Err(e) = result {
        log::warn(format!("Couldn't save {STATE_FILE}: {e}"));
    }
}

/// Mod ids (and "provides") of the jars in the folder.
fn mod_ids(mods_dir: &Path, with_disabled: bool) -> HashSet<String> {
    let mut ids = HashSet::new();
    for (name, jar) in list(mods_dir) {
        if !(name.ends_with(".jar") || with_disabled && name.ends_with(".jar.disabled")) {
            continue;
        }
        let Some(json) = fabric_json(&jar) else {
            continue;
        };
        if let Some(id) = json.get("id").and_then(Value::as_str) {
            ids.insert(id.to_string());
        }
        for p in json.get("provides").and_then(Value::as_array).into_iter().flatten() {
            if let Some(p) = p.as_str() {
                ids.insert(p.to_string());
            }
        }
    }
    ids
}

/// Ixeris hangs the start of old versions on Windows.
fn ixeris_safe(version: &GameVersion) -> bool {
    !cfg!(windows) || !version.id.starts_with("1.")
}

pub fn install_performance_mods(env: &Env, id: &str, mods_dir: &Path, version: &GameVersion) {
    if let Err(e) = performance_mods(env, id, mods_dir, version) {
        log::warn(format!("Performance mod install failed - launching without changes: {e:#}"));
    }
}

fn performance_mods(env: &Env, id: &str, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    let mut state = read_state(env, id);
    let result = sync_performance_mods(env, id, &mut state, mods_dir, version);
    // saved even when a step failed half way (a jar Windows keeps locked, say): otherwise the next start forgets what this one did
    write_state(env, id, &state);
    result
}

/// A jar this launcher installed that is gone (not even set aside as `.jar.disabled`) was removed by the player: it is
/// remembered as seen, so no start - on this or another game version - puts it back.
fn note_user_removals(state: &mut State, mods_dir: &Path) {
    if !mods_dir.is_dir() {
        return; // a folder that isn't there (a drive not mounted yet) says nothing about the player's choices
    }
    let gone: Vec<String> = state.installed.iter().filter(|(_, name)| !is_there(mods_dir, name)).map(|(slug, _)| slug.clone()).collect();
    for slug in gone {
        if let Some(name) = state.installed.shift_remove(&slug) {
            log::info(format!("{name} was removed by the player - it stays removed"));
        }
        state.seen.insert(slug);
    }
}

/// The jar, or the copy the Mods page set aside.
fn is_there(mods_dir: &Path, name: &str) -> bool {
    mods_dir.join(name).exists() || mods_dir.join(format!("{name}.disabled")).exists()
}

fn sync_performance_mods(env: &Env, id: &str, state: &mut State, mods_dir: &Path, version: &GameVersion) -> Result<()> {
    note_user_removals(state, mods_dir);
    sync_distant_horizons(env, state, mods_dir, version);
    retire_vulkan_mod(state, mods_dir);
    restore_iris(state, mods_dir);
    let (file, game) = (state.c2me_file.clone(), state.c2me_game_version.clone());
    if let Some(change) = sync_opt_in(env, id, ("c2me", "c2me-fabric", "c2me", "C2ME"), mods_dir, version, file, game) {
        (state.c2me_file, state.c2me_game_version) = change;
    }
    let (file, game) = (state.alternate_current_file.clone(), state.alternate_current_game_version.clone());
    let alternate = ("alternate-current", "alternate-current", "alternate-current", "Alternate Current");
    if let Some(change) = sync_opt_in(env, id, alternate, mods_dir, version, file, game) {
        (state.alternate_current_file, state.alternate_current_game_version) = change;
    }
    if !state.enabled {
        return Ok(());
    }
    park_unused_iris(env, id, state, mods_dir, version.id);
    if state.game_version.as_deref().is_some_and(|v| v != version.id) {
        for name in state.installed.values() {
            remove_with_disabled(mods_dir, name);
        }
        state.installed.clear();
    }
    state.game_version = Some(version.id.to_string());
    std::fs::create_dir_all(mods_dir)?;
    // a mod that now needs another version of one of ours: swap it
    for (slug, mod_id) in mods_for(version) {
        let Some(file) = state.installed.get(*slug).map(|n| mods_dir.join(n)).filter(|f| f.exists()) else {
            continue;
        };
        if let Some(installed) = modinfo::version_of(&file).filter(|v| !modinfo::accepts_mod(mods_dir, mod_id, v)) {
            log::info(format!("Another mod needs a different {slug} than {installed} - picking one that fits"));
            std::fs::remove_file(file)?;
            state.installed.shift_remove(*slug);
        }
    }
    for (slug, mod_id) in RETIRED {
        if let Some(name) = state.installed.get(slug).cloned() {
            if !modinfo::someone_depends(mods_dir, mod_id, &name) {
                remove_with_disabled(mods_dir, &name);
                state.installed.shift_remove(slug);
                log::info(format!("Removed {name} - Velo's Mods page does what it did"));
            }
        }
    }
    for (slug, mc) in SLOW_ON {
        if version.id == mc {
            // only the jar we put there ourselves: one the player added stays
            if let Some(name) = state.installed.shift_remove(slug) {
                remove_with_disabled(mods_dir, &name);
                log::info(format!("Removed {name} - the game runs much faster without it on {mc}"));
            }
        }
    }
    let mut present = mod_ids(mods_dir, true);
    let loading = mod_ids(mods_dir, false);
    for (slug, other) in CLASHES {
        if let Some(name) = state.installed.get(slug).filter(|n| mods_dir.join(n).exists() && loading.contains(other)) {
            std::fs::remove_file(mods_dir.join(name))?;
            log::info(format!("Removed {name} - it can't run next to {other}"));
        }
    }
    if !ixeris_safe(version) {
        if let Some(name) = state.installed.shift_remove("ixeris") {
            let _ = std::fs::remove_file(mods_dir.join(&name));
            log::info(format!("Removed {name} - it can hang the game on start on this version"));
        }
    }
    for (slug, needed) in NEEDS {
        let gone = state.installed.get(slug).is_some_and(|n| mods_dir.join(n).exists()) && !loading.contains(needed);
        if gone {
            if let Some(name) = state.installed.shift_remove(slug) {
                std::fs::remove_file(mods_dir.join(&name))?;
                log::info(format!("Removed {name} - it needs {needed}, which isn't installed any more"));
            }
        }
    }
    for (slug, mod_id) in mods_for(version) {
        if present.contains(*mod_id) {
            state.seen.insert(slug.to_string()); // there already (not by us): a later removal must stick
            continue;
        }
        if state.installed.contains_key(*slug)
            || state.seen.contains(*slug)
            || get(&CLASHES, slug).is_some_and(|c| present.contains(c))
            || *slug == "ixeris" && !ixeris_safe(version)
            || get(&SLOW_ON, slug) == Some(version.id)
            || get(&ONLY_ON, slug).is_some_and(|os| os != crate::rules::os_name())
        {
            continue;
        }
        match install_one(env, slug, mod_id, version, mods_dir, &mut present) {
            Ok(Some(name)) => {
                state.installed.insert(slug.to_string(), name);
                write_default_config(env, slug, mods_dir.parent().unwrap_or(mods_dir));
            }
            Ok(None) => {}
            Err(e) => log::warn(format!("Skipping performance mod {slug} for {}: {e:#}", version.id)),
        }
    }
    Ok(())
}

fn cached_jar(env: &Env, slug: &str, candidate: &ProjectVersion) -> Result<Option<PathBuf>> {
    let Some(file) = candidate.primary_file().filter(|f| f.is_plain_jar()) else {
        return Ok(None);
    };
    let cached = env.libraries().join("modrinth").join(slug).join(&file.filename);
    download::ensure(env, &file.url, &cached, file.sha1(), file.size, &|_| {})?;
    Ok(Some(cached))
}

/// The newest release for this version whose requirements and version fit what's installed.
fn install_one(env: &Env, slug: &str, mod_id: &str, version: &GameVersion, mods_dir: &Path, present: &mut HashSet<String>) -> Result<Option<String>> {
    let candidates = modrinth::versions(slug, Some(version.id), "mod", version.modrinth_loader())?;
    let has = |list: &Option<Vec<String>>, v: &str| list.as_ref().is_some_and(|l| l.iter().any(|x| x == v));
    let mut fitting: Vec<&ProjectVersion> =
        candidates.iter().filter(|v| has(&v.game_versions, version.id) && has(&v.loaders, version.modrinth_loader())).collect();
    let releases: Vec<&ProjectVersion> = fitting.iter().copied().filter(|v| v.version_type.as_deref().is_none_or(|t| t == "release")).collect();
    if !releases.is_empty() {
        fitting = releases;
    }
    let mut chosen = (!fitting.is_empty()).then_some(0usize);
    if chosen.is_some() && modinfo::constrains(mods_dir, mod_id) {
        chosen = None;
        for (i, candidate) in fitting.iter().take(12).enumerate() {
            let Some(cached) = cached_jar(env, slug, candidate)? else {
                continue;
            };
            if modinfo::version_of(&cached).is_some_and(|v| modinfo::accepts_mod(mods_dir, mod_id, &v)) {
                chosen = Some(i);
                break;
            }
        }
    }
    let Some(from) = chosen else {
        return Ok(None);
    };
    // step back to the newest build whose own requirements the installed mods meet
    let mut picked = None;
    for candidate in fitting.iter().skip(from).take(9) {
        let Some(cached) = cached_jar(env, slug, candidate)? else {
            continue;
        };
        let own = modinfo::version_of(&cached).unwrap_or_default();
        if modinfo::requirements_met(&cached, mods_dir) && modinfo::accepts_mod(mods_dir, mod_id, &own) {
            picked = Some(*candidate);
            break;
        }
    }
    let Some(picked) = picked else {
        log::info(format!("Skipping {slug} - no build of it fits the installed mods"));
        return Ok(None);
    };
    let loading = mod_ids(mods_dir, false);
    let unmet = picked.required_dependencies().any(|d| {
        let project = d.project_id.as_deref().unwrap_or("");
        project != FABRIC_API_PROJECT && project != PLACEHOLDER_API_PROJECT && !get(&OWN_DEPENDENCIES, project).is_some_and(|m| loading.contains(m))
    });
    if unmet {
        log::info(format!("Skipping {slug} - it has required dependencies"));
        return Ok(None);
    }
    let Some(file) = picked.primary_file().filter(|f| f.is_plain_jar()) else {
        return Ok(None);
    };
    let Some(cached) = cached_jar(env, slug, picked)? else {
        return Ok(None);
    };
    std::fs::copy(cached, mods_dir.join(&file.filename))?;
    present.insert(mod_id.to_string());
    log::info(format!("Installed performance mod {} for {}", file.filename, version.id));
    Ok(Some(file.filename.clone()))
}

fn sync_distant_horizons(env: &Env, state: &mut State, mods_dir: &Path, version: &GameVersion) {
    let mut run = || -> Result<()> {
        let mut ours = state.distant_horizons_file.clone();
        if state.distant_horizons && ours.as_deref().is_some_and(|n| !is_there(mods_dir, n)) {
            // the player took it out of the folder: the switch follows, so nothing puts it back until it is switched on again
            log::info("Distant Horizons was removed by the player - switched off in the profile");
            state.distant_horizons = false;
            state.distant_horizons_file = None;
            state.distant_horizons_game_version = None;
            return Ok(());
        }
        let stale = ours.is_some() && state.distant_horizons_game_version.as_deref() != Some(version.id);
        if let Some(name) = ours.clone().filter(|_| !state.distant_horizons || stale) {
            remove_with_disabled(mods_dir, &name);
            let why = if stale { " - the profile now runs another version" } else { " - Distant Horizons switched off" };
            log::info(format!("Removed {name}{why}"));
            state.distant_horizons_file = None;
            state.distant_horizons_game_version = None;
            ours = None;
        }
        if !state.distant_horizons || ours.is_some_and(|n| mods_dir.join(n).exists()) {
            return Ok(());
        }
        std::fs::create_dir_all(mods_dir)?;
        let mut present = mod_ids(mods_dir, true);
        if present.contains("distanthorizons") {
            return Ok(()); // the player's own copy
        }
        match install_one(env, "distanthorizons", "distanthorizons", version, mods_dir, &mut present)? {
            Some(name) => {
                state.distant_horizons_file = Some(name);
                state.distant_horizons_game_version = Some(version.id.to_string());
            }
            None => log::info(format!("No Distant Horizons build for {} - launching without it", version.id)),
        }
        Ok(())
    };
    if let Err(e) = run() {
        log::warn(format!("Couldn't set up Distant Horizons - launching without changes: {e:#}"));
    }
}

/// VulkanMod is gone: Vulkan on 1.21.11 is Velo's own renderer (26.2+ the game's). A VulkanMod jar this launcher installed
/// earlier (and only that one) is removed, and the jars it set aside next to it come back.
fn retire_vulkan_mod(state: &mut State, mods_dir: &Path) {
    if let Some(name) = state.vulkan_mod_file.take() {
        remove_with_disabled(mods_dir, &name);
        log::info(format!("Removed {name} - Velo doesn't use VulkanMod any more"));
        state.vulkan_mod_game_version = None;
    }
    // a jar that can't be put back yet stays listed for the next start
    state.vulkan_parked.retain(|parked| {
        let off = mods_dir.join(format!("{parked}.disabled"));
        let back = mods_dir.join(parked);
        if !off.exists() || back.exists() {
            return false;
        }
        match std::fs::rename(&off, &back) {
            Ok(()) => {
                log::info(format!("Put {parked} back - it was set aside for VulkanMod"));
                false
            }
            Err(e) => {
                log::warn(format!("Couldn't put {parked} back: {e}"));
                true
            }
        }
    });
}

/// Iris set aside for the last start comes back first, so every start decides afresh (a shader pack chosen since, OpenGL
/// picked for the profile). One the player switched on again by hand meanwhile is theirs to keep: never set aside again.
fn restore_iris(state: &mut State, mods_dir: &Path) {
    state.iris_parked.retain(|parked| {
        let off = mods_dir.join(format!("{parked}.disabled"));
        let back = mods_dir.join(parked);
        if back.exists() {
            if !off.exists() {
                state.iris_kept = true;
                log::info(format!("{parked} was switched back on by hand - it stays from now on"));
            }
            return false;
        }
        if !off.exists() {
            return false;
        }
        match std::fs::rename(&off, &back) {
            Ok(()) => false,
            Err(e) => {
                log::warn(format!("Couldn't put {parked} back: {e}"));
                true
            }
        }
    });
}

/// Whether Iris has a shader pack switched on in this profile (config/iris.properties).
fn iris_shaders_on(game_dir: &Path) -> bool {
    let Ok(text) = std::fs::read_to_string(game_dir.join("config").join("iris.properties")) else {
        return false;
    };
    let value = |key: &str| {
        text.lines().find_map(|l| l.trim().strip_prefix(key).map(|v| v.trim_start().strip_prefix('=').unwrap_or(v).trim().to_string()))
    };
    let pack = value("shaderPack").unwrap_or_default();
    !pack.is_empty() && !value("enableShaders").is_some_and(|v| v.eq_ignore_ascii_case("false"))
}

/// Iris without a shader pack draws nothing of its own, yet it needs OpenGL - it was what kept most players off Velo's
/// Vulkan renderer on 1.21.11 (1.6.3 perf reports, Dec 2026: 17 of 85 installs, none with a pack on; Vulkan there runs
/// about +50 % FPS on comparable PCs). For one start
/// it is set aside instead, when nothing else needs OpenGL and no other mod needs Iris. Picking OpenGL for the profile
/// (to choose a shader pack) brings it back; once a pack is on it always stays.
fn park_unused_iris(env: &Env, id: &str, state: &mut State, mods_dir: &Path, mc: &str) {
    if state.iris_kept || !crate::graphics::own_vulkan_wanted(env, id, mc) || iris_shaders_on(&env.instance_dir(id)) {
        return;
    }
    let iris: Vec<_> = modinfo::scan(mods_dir).iter().filter(|m| m.enabled && m.id.as_deref() == Some("iris")).cloned().collect();
    if iris.is_empty() {
        return;
    }
    if let Some(other) = crate::graphics::other_opengl_mod(env, id, "iris") {
        log::info(format!("Iris stays: {other} keeps this start on OpenGL anyway"));
        return;
    }
    for m in &iris {
        let Some(name) = m.file.file_name().map(|f| f.to_string_lossy().to_string()) else {
            continue;
        };
        if modinfo::someone_depends(mods_dir, "iris", &name) {
            log::info("Iris stays: another mod needs it".to_string());
            return;
        }
    }
    for m in iris {
        let Some(name) = m.file.file_name().map(|f| f.to_string_lossy().to_string()) else {
            continue;
        };
        let off = mods_dir.join(format!("{name}.disabled"));
        let _ = std::fs::remove_file(&off);
        match std::fs::rename(&m.file, &off) {
            Ok(()) => {
                log::info(format!("Set {name} aside for this start: no shader pack is on, and it would keep the game off Vulkan"));
                state.iris_parked.push(name);
            }
            Err(e) => log::warn(format!("Couldn't set {name} aside: {e}")),
        }
    }
}

/// The VulkanMod jar this launcher installed into the profile (still there until its next start), if any.
pub fn launcher_vulkan_mod(env: &Env, id: &str) -> Option<String> {
    read_state(env, id).vulkan_mod_file
}

type Placed = (Option<String>, Option<String>);

/// A mod switched on in game (experimental-mods.properties). Returns the new (file, version) when it changed.
fn sync_opt_in(
    env: &Env,
    id: &str,
    (key, slug, mod_id, label): (&str, &str, &str, &str),
    mods_dir: &Path,
    version: &GameVersion,
    file: Option<String>,
    game_version: Option<String>,
) -> Option<Placed> {
    let mut changed = None;
    let mut run = || -> Result<()> {
        let flags = env.instance_dir(id).join("config").join("velo-client").join("experimental-mods.properties");
        let wanted = std::fs::read_to_string(&flags).is_ok_and(|text| {
            text.lines()
                .filter_map(|l| l.split_once('='))
                .any(|(k, v)| k.trim() == key && v.trim().eq_ignore_ascii_case("true"))
        });
        let mut ours = file.clone();
        if wanted && ours.as_deref().is_some_and(|n| !is_there(mods_dir, n)) {
            // the player (or the Doctor) took it out of the folder: the in-game switch follows, nothing puts it back until it is on again
            log::info(format!("{label} was removed from the mods folder - switched off"));
            set_flag(&flags, key, false);
            changed = Some((None, None));
            return Ok(());
        }
        let stale = ours.is_some() && game_version.as_deref() != Some(version.id);
        if let Some(name) = ours.clone().filter(|_| !wanted || stale) {
            remove_with_disabled(mods_dir, &name);
            let why = if stale { " - the profile now runs another version".to_string() } else { format!(" - {label} switched off in game") };
            log::info(format!("Removed {name}{why}"));
            changed = Some((None, None));
            ours = None;
        }
        if !wanted || ours.is_some_and(|n| mods_dir.join(n).exists()) {
            return Ok(());
        }
        std::fs::create_dir_all(mods_dir)?;
        let mut present = mod_ids(mods_dir, true);
        if present.contains(mod_id) {
            return Ok(()); // the player's own copy
        }
        match install_one(env, slug, mod_id, version, mods_dir, &mut present)? {
            Some(name) => changed = Some((Some(name), Some(version.id.to_string()))),
            None => log::info(format!("No {label} build for {} - launching without it", version.id)),
        }
        Ok(())
    };
    if let Err(e) = run() {
        log::warn(format!("Couldn't set up {label} - launching without changes: {e:#}"));
    }
    changed
}

/// `key=value` in a properties file, the other lines untouched.
fn set_flag(file: &Path, key: &str, on: bool) {
    let text = std::fs::read_to_string(file).unwrap_or_default();
    let line = format!("{key}={on}");
    let mut found = false;
    let mut lines: Vec<String> = text
        .lines()
        .map(|l| {
            if l.split_once('=').is_some_and(|(k, _)| k.trim() == key) {
                found = true;
                line.clone()
            } else {
                l.to_string()
            }
        })
        .collect();
    if !found {
        lines.push(line);
    }
    if let Err(e) = std::fs::write(file, lines.join("\n") + "\n") {
        log::warn(format!("Couldn't save {}: {e}", file.display()));
    }
}

fn write_default_config(env: &Env, slug: &str, game_dir: &Path) {
    if slug != "gnetum" {
        return;
    }
    let source = env.resources.join("modconfig").join("gnetum.json");
    let target = game_dir.join("config").join("gnetum.json");
    if source.exists() && !target.exists() {
        let result = std::fs::create_dir_all(game_dir.join("config")).and_then(|_| std::fs::copy(&source, &target));
        if let Err(e) = result {
            log::warn(format!("Couldn't write the default config for {slug}: {e}"));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn api_versions() {
        assert_eq!(newer("0.141.6+1.21.11", "0.142.0+1.21.11", "1.21.11"), "0.142.0+1.21.11");
        assert_eq!(newer("0.141.6+1.21.11", "0.150.0+26.1", "1.21.11"), "0.141.6+1.21.11");
        assert!(compare_versions("1.6.1.5", "1.6.1").is_gt());
    }

    fn scratch(name: &str) -> std::path::PathBuf {
        let home = std::env::var_os("HOME").map(std::path::PathBuf::from).unwrap_or_else(std::env::temp_dir);
        let dir = home.join(".cache/velo-rs-gate/vulkan-fix").join(format!("mods-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn iris_counts_as_on_only_with_a_pack() {
        let game = scratch("iris-props");
        assert!(!iris_shaders_on(&game), "no config: no pack");
        std::fs::create_dir_all(game.join("config")).unwrap();
        let props = game.join("config").join("iris.properties");
        std::fs::write(&props, "#Iris\nenableShaders=true\nshaderPack=\n").unwrap();
        assert!(!iris_shaders_on(&game), "enabled but no pack chosen");
        std::fs::write(&props, "enableShaders=true\nshaderPack=ComplementaryReimagined_r5.5.zip\n").unwrap();
        assert!(iris_shaders_on(&game));
        std::fs::write(&props, "shaderPack = BSL.zip\nenableShaders=false\n").unwrap();
        assert!(!iris_shaders_on(&game), "a pack, but shaders switched off");
        let _ = std::fs::remove_dir_all(game);
    }

    #[test]
    fn set_aside_iris_comes_back_and_a_hand_enabled_one_stays() {
        let mods = scratch("iris-park");
        std::fs::write(mods.join("iris-fabric-1.10.4+mc1.21.11.jar.disabled"), b"x").unwrap();
        let mut state = State { iris_parked: vec!["iris-fabric-1.10.4+mc1.21.11.jar".into()], ..State::default() };
        restore_iris(&mut state, &mods);
        assert!(mods.join("iris-fabric-1.10.4+mc1.21.11.jar").exists());
        assert!(state.iris_parked.is_empty() && !state.iris_kept);
        // set aside again, then the player switched it on in the Mods page: the jar is back without us
        state.iris_parked.push("iris-fabric-1.10.4+mc1.21.11.jar".into());
        restore_iris(&mut state, &mods);
        assert!(state.iris_kept, "switched on by hand: never set aside again");
        let _ = std::fs::remove_dir_all(mods);
    }


    /// A 1.21.11 profile the 1.6.2 launcher switched to VulkanMod: only its own jar goes, exactly what it set aside comes back.
    #[test]
    fn retire_vulkan_mod_undoes_only_ours() {
        let mods = scratch("retire");
        for f in ["VulkanMod-0.6.8+1.21.11.jar", "sodium-fabric-0.8.14+mc1.21.11.jar.disabled", "Gnetum-4.6.5+1.21.11-fabric.jar.disabled",
            "MasEffects 1.21.11.jar.disabled", "velo-client-1.21.11.jar", "vulkanmod-mine.jar"]
        {
            std::fs::write(mods.join(f), b"x").unwrap();
        }
        let mut state = State {
            vulkan_mod_file: Some("VulkanMod-0.6.8+1.21.11.jar".into()),
            vulkan_mod_game_version: Some("1.21.11".into()),
            vulkan_parked: vec!["sodium-fabric-0.8.14+mc1.21.11.jar".into(), "Gnetum-4.6.5+1.21.11-fabric.jar".into(), "gone.jar".into()],
            ..State::default()
        };
        retire_vulkan_mod(&mut state, &mods);
        let mut names: Vec<String> = std::fs::read_dir(&mods).unwrap().map(|e| e.unwrap().file_name().to_string_lossy().into_owned()).collect();
        names.sort();
        assert_eq!(
            names,
            ["Gnetum-4.6.5+1.21.11-fabric.jar", "MasEffects 1.21.11.jar.disabled", "sodium-fabric-0.8.14+mc1.21.11.jar", "velo-client-1.21.11.jar", "vulkanmod-mine.jar"]
        );
        assert!(state.vulkan_mod_file.is_none() && state.vulkan_mod_game_version.is_none() && state.vulkan_parked.is_empty());
        // nothing of ours: nothing happens
        retire_vulkan_mod(&mut state, &mods);
        assert_eq!(std::fs::read_dir(&mods).unwrap().count(), 5);
        let _ = std::fs::remove_dir_all(mods);
    }

    fn state_in(env: &Env, id: &str) -> State {
        read_state(env, id)
    }

    #[test]
    fn a_jar_the_player_removed_is_remembered_and_never_comes_back() {
        let mods = scratch("removed");
        std::fs::write(mods.join("sodium.jar"), b"x").unwrap();
        std::fs::write(mods.join("lithium.jar.disabled"), b"x").unwrap();
        let mut state = State::default();
        for (slug, file) in [("sodium", "sodium.jar"), ("lithium", "lithium.jar"), ("krypton", "krypton.jar"), ("ferrite-core", "ferrite.jar")] {
            state.installed.insert(slug.into(), file.into());
        }
        note_user_removals(&mut state, &mods);
        assert!(state.installed.contains_key("sodium"), "still there");
        assert!(state.installed.contains_key("lithium"), "only set aside on the Mods page");
        assert!(!state.installed.contains_key("krypton") && state.seen.contains("krypton"), "removed: remembered");
        assert!(state.seen.contains("ferrite-core"));
        // a version switch clears what is installed, but not what was removed
        state.installed.clear();
        assert!(state.seen.contains("krypton"));
        // a folder that isn't there says nothing
        let mut other = State::default();
        other.installed.insert("sodium".into(), "sodium.jar".into());
        note_user_removals(&mut other, &mods.join("missing"));
        assert!(other.installed.contains_key("sodium") && other.seen.is_empty());
        let _ = std::fs::remove_dir_all(mods);
    }

    #[test]
    fn the_flag_file_keeps_its_other_lines() {
        let dir = scratch("flags");
        let file = dir.join("experimental-mods.properties");
        std::fs::write(&file, "#comment\nc2me=true\nalternate-current=true\n").unwrap();
        set_flag(&file, "c2me", false);
        assert_eq!(std::fs::read_to_string(&file).unwrap(), "#comment\nc2me=false\nalternate-current=true\n");
        set_flag(&file, "other", true);
        assert!(std::fs::read_to_string(&file).unwrap().ends_with("other=true\n"));
        let _ = state_in; // keeps the helper used on platforms without Env tests
        let _ = std::fs::remove_dir_all(dir);
    }
}

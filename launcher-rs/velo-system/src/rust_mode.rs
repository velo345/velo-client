//! Rust mode (experimental, not in the Java launcher): 26.4 profiles in the native client velo-engine (Minecraft 26.4.1)
//! instead of Java.
//!
//! The hand-over (protocol 1): the engine gets `--launcherSession stdin` and one JSON line
//! `{"username","uuid","accessToken"}` on stdin, never a token as an argument or variable. Once its window shows a
//! frame it prints [`READY`]. An engine without the protocol string in its binary is never started, and any start
//! that doesn't reach [`READY`] is ended, so the caller can start Java.

use crate::game::{self, LaunchResult};
use crate::instant_play::Account;
use crate::process::GameProcess;
use crate::update_reports::redact_secrets;
use crate::{flags, log, session};
use anyhow::{bail, Context, Result};
use std::collections::HashSet;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime};
use velo_core::env::Env;
use velo_core::{assets, download, libraries, meta, runtime};
use velo_core::instance::Instance;
use velo_core::launch::Listener;
use velo_core::modinfo::ModInfo;
use velo_core::settings::Settings;
use velo_core::version::GameVersion;

pub const PROTOCOL: &str = "velo-engine-launcher-protocol-1";
/// The engine's line once it is up.
pub const READY: &str = "velo-engine-launcher-protocol-1 ready";
pub const VERSIONS: [&str; 2] = ["26.4", "26.4.1"];
/// The only game the engine plays (network protocol 779; 26.4 itself is 778), whatever the profile says.
const ENGINE_MC: &str = "26.4.1";
/// The first start bakes the game's data before the first frame.
const READY_LIMIT: Duration = Duration::from_secs(90);
/// While it runs Mojang's data generator (the engine logs `[prepare]`; once per client jar) before any window.
const PREPARE_LIMIT: Duration = Duration::from_secs(300);
/// Kept beside the Java-only settings, so the settings file stays the Java launcher's.
const SETTING: &str = "rustMode";

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum GapKind {
    /// Not a version the engine covers: Play starts Java, nothing else applies.
    JavaOnly,
    /// A 26.4 profile plays 26.4.1.
    Newer,
    Mod,
    ShaderPack,
    World,
    Schematic,
}

impl GapKind {
    /// What a row of this kind is flagged with.
    pub fn badge(self) -> &'static str {
        match self {
            GapKind::ShaderPack => "No shaders in Rust mode",
            GapKind::Mod => "Starts in Java",
            _ => "Not loaded in Rust mode",
        }
    }

    pub fn reason(self) -> &'static str {
        match self {
            GapKind::JavaOnly => "Rust mode only runs 26.4 and 26.4.1, so this profile starts in Java.",
            GapKind::Newer => "Rust mode plays 26.4.1, which can't join servers that are still on 26.4.",
            GapKind::Mod => "The Rust engine can't load this mod, so the profile starts in Java with all its mods.",
            GapKind::ShaderPack => "The Rust engine doesn't support shader packs.",
            GapKind::World => "The Rust engine can't open singleplayer worlds.",
            GapKind::Schematic => "The Rust engine can't use schematics.",
        }
    }

    fn noun(self) -> Option<(&'static str, &'static str)> {
        match self {
            GapKind::JavaOnly | GapKind::Newer => None,
            GapKind::Mod => Some(("mod", "mods")),
            GapKind::ShaderPack => Some(("shader pack", "shader packs")),
            GapKind::World => Some(("world", "worlds")),
            GapKind::Schematic => Some(("schematic", "schematics")),
        }
    }
}

/// Something in a profile that doesn't work with the engine.
#[derive(Clone, Debug, PartialEq)]
pub struct Gap {
    pub kind: GapKind,
    /// Empty for the two version notes.
    pub name: String,
}

/// All gaps of one kind, for a list: "12 mods" and their names.
pub struct GapGroup {
    pub kind: GapKind,
    pub title: String,
    pub names: Vec<String>,
}

pub fn grouped(gaps: &[Gap]) -> Vec<GapGroup> {
    let mut out: Vec<GapGroup> = Vec::new();
    for gap in gaps {
        match out.iter_mut().find(|g| g.kind == gap.kind) {
            Some(group) => group.names.push(gap.name.clone()),
            None => out.push(GapGroup { kind: gap.kind, title: String::new(), names: vec![gap.name.clone()] }),
        }
    }
    for group in &mut out {
        group.title = match group.kind.noun() {
            Some((one, many)) => format!("{} {}", group.names.len(), if group.names.len() == 1 { one } else { many }),
            None if group.kind == GapKind::Newer => "Plays as 26.4.1".into(),
            None => "Starts in Java".into(),
        };
    }
    out
}

/// The short line above a profile: a count, then the names.
pub fn headline(gaps: &[Gap]) -> Option<(String, String)> {
    let groups = grouped(gaps);
    let count: usize = groups.iter().filter(|g| g.kind.noun().is_some()).map(|g| g.names.len()).sum();
    if count == 0 {
        let group = groups.first()?;
        let what = if group.kind == GapKind::Newer { "plays as 26.4.1" } else { "starts in Java" };
        return Some((format!("Rust mode: {what}"), group.kind.reason().to_string()));
    }
    let title = match groups.iter().find(|g| g.kind == GapKind::Mod) {
        Some(mods) => format!("Rust mode: starts in Java for {}", mods.title),
        None => format!("Rust mode: {count} {} won't work", if count == 1 { "item" } else { "items" }),
    };
    let list = groups.iter().filter(|g| g.kind.noun().is_some()).map(|g| format!("{}: {}", g.title, g.names.join(", "))).collect::<Vec<_>>();
    Some((title, list.join("  \u{b7}  ")))
}

/// What of this profile won't work, when its next start would be in Rust mode or falls back for its version. Empty
/// with the switch off or without an engine.
pub fn gaps(env: &Env, instance: &Instance) -> Vec<Gap> {
    match instance.id.as_deref() {
        Some(id) if switched_on(env) => detect(&velo_core::instance::paths::game_dir(env, id), instance.mc_version.as_deref()),
        _ => Vec::new(),
    }
}

/// Velo's own jars (the engine has them built in) and the Fabric API it adds for them and for other mods, which are
/// listed themselves: nothing the player would miss.
pub fn is_built_in(file_name: &str) -> bool {
    ["velo-client-", "velo-addons-", "fabric-api-"].iter().any(|p| file_name.starts_with(p))
}

/// Mods that only make the game faster: the engine does their work itself, so they don't keep a profile in Java.
const REPLACED: [&str; 9] = [
    "sodium", "lithium", "ferritecore", "immediatelyfast", "entityculling", "badoptimizations", "cullleaves", "cull-fewer-leaves",
    "betterblockentities",
];

/// Whether this enabled mod keeps its profile in Java: neither Velo's own nor one the engine replaces.
pub fn keeps_java(m: &ModInfo) -> bool {
    let file = m.file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    !is_built_in(&file) && !m.id.as_deref().is_some_and(|id| matches!(id, "velo-client" | "velo-addons" | "fabric-api") || REPLACED.contains(&id))
}

/// A profile with a mod the engine can't stand in for starts in Java, where all of them run.
pub fn needs_java(env: &Env, instance: &Instance) -> bool {
    gaps(env, instance).iter().any(|g| g.kind == GapKind::Mod)
}

fn detect(game_dir: &Path, mc_version: Option<&str>) -> Vec<Gap> {
    let note = |kind| Gap { kind, name: String::new() };
    if !mc_version.is_some_and(|v| VERSIONS.contains(&v)) {
        return vec![note(GapKind::JavaOnly)];
    }
    let file_name = |p: &Path| p.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let entries = |dir: PathBuf| std::fs::read_dir(dir).into_iter().flatten().flatten().map(|e| e.path()).collect::<Vec<_>>();

    let mods = velo_core::modinfo::scan(&game_dir.join("mods"))
        .into_iter()
        .filter(|m| m.enabled && keeps_java(m))
        .map(|m| m.display_name())
        .collect::<Vec<_>>();
    // in Java everything else works too: the mods are all there is to say
    if !mods.is_empty() {
        let mut mods = mods;
        mods.sort_by_key(|n| n.to_lowercase());
        return mods.into_iter().map(|name| Gap { kind: GapKind::Mod, name }).collect();
    }
    let shaders = entries(game_dir.join("shaderpacks"))
        .into_iter()
        .filter(|p| p.is_dir() || file_name(p).ends_with(".zip"))
        .map(|p| file_name(&p).trim_end_matches(".zip").to_string())
        .collect();
    let worlds = entries(game_dir.join("saves")).into_iter().filter(|p| p.join("level.dat").is_file()).map(|p| file_name(&p)).collect();
    let mut schematics = Vec::new();
    let mut folders = vec![game_dir.join("schematics"), game_dir.join("config").join("worldedit").join("schematics")];
    while let Some(folder) = folders.pop() {
        for path in entries(folder) {
            let name = file_name(&path);
            if path.is_dir() {
                folders.push(path);
            } else if [".litematic", ".schem", ".schematic", ".nbt"].iter().any(|e| name.ends_with(e)) {
                schematics.push(name);
            }
        }
    }

    let mut out = Vec::new();
    for (kind, mut names) in [(GapKind::ShaderPack, shaders), (GapKind::World, worlds), (GapKind::Schematic, schematics)] {
        names.sort_by_key(|n: &String| n.to_lowercase());
        out.extend(names.into_iter().map(|name| Gap { kind, name }));
    }
    if mc_version == Some("26.4") {
        out.push(note(GapKind::Newer));
    }
    out
}

/// Profiles whose next start is Java, after the engine failed them.
static SKIP: Mutex<Option<HashSet<String>>> = Mutex::new(None);

/// The engine beside this launcher (`resources/engine/`, or `-Dvelo.engine=<file>`), if there is one.
pub fn binary(env: &Env) -> Option<PathBuf> {
    let name = if cfg!(windows) { "velo-engine.exe" } else { "velo-engine" };
    let path = file_flag(flags::get("velo.engine")).unwrap_or_else(|| env.resources.join("engine").join(name));
    // the start changes the working folder: a relative path has to be resolved before
    path.is_file().then(|| std::path::absolute(&path).unwrap_or(path))
}

/// `velo.engine=java|native` picks the launcher itself (`engine.rs`, and the hand-back sets it): not a file for us.
fn file_flag(flag: Option<String>) -> Option<PathBuf> {
    flag.filter(|v| !v.is_empty() && crate::engine::parse(v).is_none()).map(PathBuf::from)
}

pub fn enabled(settings: &Settings) -> bool {
    settings.unknown.get(SETTING).and_then(|v| v.as_bool()).unwrap_or(false)
}

pub fn set_enabled(settings: &mut Settings, on: bool) {
    if on {
        settings.unknown.insert(SETTING.into(), true.into());
    } else {
        settings.unknown.remove(SETTING);
    }
}

/// The engine to start this profile with: the switch is on, the profile is 26.4 or 26.4.1 and the engine is there.
pub fn wanted(env: &Env, instance: &Instance) -> Option<PathBuf> {
    if !instance.mc_version.as_deref().is_some_and(|v| VERSIONS.contains(&v)) {
        return None;
    }
    switched_on(env).then(|| binary(env)).flatten()
}

/// The switch is on and there is an engine it could start.
pub fn switched_on(env: &Env) -> bool {
    enabled(&velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root))) && binary(env).is_some()
}

/// The next start of this profile is Java.
pub fn skip_once(instance_id: &str) {
    SKIP.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashSet::new).insert(instance_id.into());
}

/// The other signed-in accounts, ready for a game: the engine can switch to them without a restart.
type Others = Box<dyn Fn() -> Vec<velo_core::launch::Session> + Send + Sync>;
static OTHERS: std::sync::OnceLock<Others> = std::sync::OnceLock::new();

pub fn set_other_accounts(others: impl Fn() -> Vec<velo_core::launch::Session> + Send + Sync + 'static) {
    let _ = OTHERS.set(Box::new(others));
}

pub fn take_skip(instance_id: &str) -> bool {
    SKIP.lock().unwrap_or_else(|e| e.into_inner()).as_mut().is_some_and(|s| s.remove(instance_id))
}

fn speaks_protocol(binary: &Path) -> Result<bool> {
    let bytes = std::fs::read(binary).with_context(|| format!("reading {}", binary.display()))?;
    Ok(bytes.windows(PROTOCOL.len()).any(|w| w == PROTOCOL.as_bytes()))
}

/// The engine writes its options back: it gets its own folder with copies, the profile's files stay untouched.
fn engine_dir(game_dir: &Path) -> Result<PathBuf> {
    let dir = game_dir.join("velo-engine");
    std::fs::create_dir_all(&dir)?;
    std::fs::create_dir_all(dir.join("velo"))?;
    let modified = |p: &Path| std::fs::metadata(p).and_then(|m| m.modified()).ok();
    // the Velo profile marker follows a later change in Java; the other two are the engine's own after the first copy
    for (file, follows) in [("options.txt", false), ("servers.dat", false), ("velo/active-profile.json", true)] {
        let (from, to) = (game_dir.join(file), dir.join(file));
        if from.is_file() && (!to.exists() || follows && modified(&from) > modified(&to)) {
            std::fs::copy(from, to)?;
        }
    }
    Ok(dir)
}

/// The 26.4.1 client jar, downloaded the first time (a 26.4 profile only has its own).
fn engine_jar(env: &Env, listener: &dyn Listener) -> Result<PathBuf> {
    let jar = env.client_jar(ENGINE_MC);
    if jar.is_file() {
        return Ok(jar);
    }
    listener.phase("Downloading Minecraft client...");
    let detail = meta::vanilla_detail(env, ENGINE_MC)?;
    let client = &detail["downloads"]["client"];
    let url = client["url"].as_str().context("version without client url")?;
    let size = client["size"].as_i64().context("version without client size")?;
    download::ensure(env, url, &jar, client["sha1"].as_str(), size, &|_| {})?;
    Ok(jar)
}

/// Starts the engine and waits until it is up.
pub fn start(env: &Env, binary: &Path, instance: &Instance, account: &Account, listener: &dyn Listener, quick_play: Option<&str>) -> Result<LaunchResult> {
    // what is there already still starts offline: the engine says itself what it misses
    let java = game_data(env, instance, listener).inspect_err(|e| log::warn("Couldn't complete the game data for Rust mode", Some(e))).ok();
    velo_core::launch::go_on(listener)?;
    start_within(env, binary, instance, account, listener, quick_play, java.as_deref(), READY_LIMIT)
}

/// What the engine reads of a Java install, for a profile that never started in Java: the libraries (the game's and
/// Fabric Loader's, for mods), the assets and Mojang's Java. Returns that Java.
fn game_data(env: &Env, instance: &Instance, listener: &dyn Listener) -> Result<PathBuf> {
    let id = instance.id.as_deref().context("profile without id")?;
    let version = GameVersion::by_id(instance.mc_version.as_deref().context("profile without version")?)?;
    listener.phase("Resolving version info...");
    let vanilla = meta::vanilla_detail(env, ENGINE_MC)?;
    let fabric = meta::loader_profile(env, &version, &meta::resolve_loader(env, id, &version, &env.mods_dir(id)))?;
    let list = |v: &serde_json::Value| v["libraries"].as_array().cloned().unwrap_or_default();
    listener.phase("Downloading libraries...");
    download::parallel(&libraries::resolve(env, &[&list(&fabric), &list(&vanilla)]), |lib| {
        velo_core::launch::go_on(listener)?;
        download::ensure(env, &lib.url, &lib.path, lib.sha1.as_deref(), lib.size, &|_| {})
    })?;
    listener.phase("Downloading assets...");
    let index = assets::load_index(env, &vanilla)?;
    assets::download_all(env, &index, &|_| {}, &|| velo_core::launch::go_on(listener))?;
    // not the launcher's own Java: the engine compiles its data dumps with it
    let none = Env {
        app_version: env.app_version.clone(),
        dev: env.dev,
        root: env.root.clone(),
        shared_root: env.shared_root.clone(),
        resources: env.resources.clone(),
        java_home: PathBuf::new(),
        java_feature: 0,
    };
    let java = runtime::for_version(&none, &vanilla, listener, true)?;
    download::save_verified_index(env);
    Ok(java.binary)
}

/// What to show for an engine that failed while playing: its crash report of this run, else the end of its log.
pub fn failure_details(env: &Env, instance_id: &str, since: SystemTime, log_file: &Path) -> Option<String> {
    let reports = velo_core::instance::paths::game_dir(env, instance_id).join("velo-engine").join("crash-reports");
    let report = std::fs::read_dir(reports)
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|e| Some((e.metadata().ok()?.modified().ok()?, e.path())))
        .filter(|(modified, _)| *modified >= since)
        .max()
        .and_then(|(_, path)| std::fs::read_to_string(path).ok());
    let text = report.or_else(|| Some(session::log_tail(&session::read(log_file).ok()?, 200, 40_000)))?;
    Some(redact_secrets(&text))
}

fn start_within(
    env: &Env,
    binary: &Path,
    instance: &Instance,
    account: &Account,
    listener: &dyn Listener,
    quick_play: Option<&str>,
    java: Option<&Path>,
    limit: Duration,
) -> Result<LaunchResult> {
    let id = instance.id.as_deref().context("profile without id")?;
    if !speaks_protocol(binary)? {
        bail!("this velo-engine build can't take the launcher's sign-in yet");
    }
    let client_jar = engine_jar(env, listener)?;
    listener.phase("Starting Minecraft...");
    env.ensure_instance_dirs(id)?;
    let game_dir = velo_core::instance::paths::game_dir(env, id);
    let run_id = uuid::Uuid::new_v4().to_string();
    let log_file = env.logs_dir(id).join(format!("launcher_{run_id}.log"));
    std::fs::create_dir_all(env.logs_dir(id))?;
    let log_out = std::fs::File::create(&log_file)?;

    let mut command = std::process::Command::new(binary);
    velo_core::console::hide(&mut command);
    command.args(["--launcherSession", "stdin"]);
    let dir = engine_dir(&game_dir)?;
    command.arg("--gameDir").arg(&dir);
    // mods, resource packs and screenshots are the ones of the profile Java plays
    command.arg("--profileDir").arg(&game_dir);
    if let Some(java) = java {
        command.env("VE_JAVA", java);
    }
    // else it makes a results/ folder in the profile (the working folder)
    command.arg("--shots").arg(dir.join("screenshots"));
    command.arg("--clientJar").arg(client_jar);
    command.arg("--assetsDir").arg(env.assets_root());
    // Stop button: the launcher writes this file
    let close_request = env.instance_dir(id).join("velo").join("close-request");
    // one left over from the last Stop must not close this start
    let _ = std::fs::remove_file(&close_request);
    command.arg("--closeRequest").arg(close_request);
    // the data folder Java gets as -Dvelo.home (the tester build has its own): profiles, modules, cosmetics
    command.env("VELO_HOME", &env.root);
    if let Some(address) = quick_play {
        command.args(["--quickPlayMultiplayer", address]);
    }
    command.current_dir(&game_dir).stdin(std::process::Stdio::piped()).stderr(log_out.try_clone()?).stdout(log_out);
    let mut child = command.spawn().context("starting velo-engine")?;

    let line = |s: &velo_core::launch::Session| serde_json::json!({"username": s.username, "uuid": s.uuid, "accessToken": s.access_token});
    let mut session = line(&account.session);
    let others: Vec<_> = OTHERS.get().map_or_else(Vec::new, |others| others().iter().map(line).collect());
    if !others.is_empty() {
        session["accounts"] = others.into();
    }
    // closed right after: the engine reads one line. A failed write shows as a start that never gets ready
    let sent = child.stdin.take().map(|mut pipe| writeln!(pipe, "{session}"));
    let result = LaunchResult { process: GameProcess::adopt(child), log_file, run_id, engine: true, engine_failed: false };
    let up = wait_until_ready(&result, listener, limit);
    if !matches!(sent, Some(Ok(()))) || up.is_err() {
        result.process.destroy_forcibly();
        up?;
        bail!("velo-engine didn't take the sign-in");
    }
    log::info(format!("[launch] velo-engine is up (process {})", result.process.pid()));
    Ok(result)
}

fn wait_until_ready(result: &LaunchResult, listener: &dyn Listener, limit: Duration) -> Result<()> {
    let started = Instant::now();
    let mut deadline = started + limit;
    let (mut read, mut prepare_read) = (0, 0);
    loop {
        velo_core::launch::go_on(listener)?;
        let alive = result.process.is_alive();
        if alive && game::wait_for_line(result, &[READY], &mut read, Duration::from_millis(500)) {
            return Ok(());
        }
        if alive && game::wait_for_line(result, &["[prepare]"], &mut prepare_read, Duration::from_millis(1)) {
            deadline = started + limit.max(PREPARE_LIMIT);
        }
        if !alive {
            bail!("velo-engine ended while starting (exit {})", result.process.wait());
        }
        if Instant::now() >= deadline {
            bail!("velo-engine didn't come up in {} s", (deadline - started).as_secs());
        }
    }
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;
    use std::os::unix::fs::PermissionsExt;
    use velo_core::launch::{Session, Silent};

    const TOKEN: &str = "fake-token-123";

    struct Home(PathBuf);

    impl Drop for Home {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    fn setup(script: &str) -> (Home, Env, PathBuf, Instance, Account) {
        let home = Home(std::env::temp_dir().join(format!("velo-rust-mode-{}", uuid::Uuid::new_v4())));
        let env = Env {
            app_version: "0".into(),
            dev: true,
            root: home.0.clone(),
            shared_root: home.0.clone(),
            resources: home.0.join("resources"),
            java_home: home.0.clone(),
            java_feature: 0,
        };
        let jar = env.client_jar(ENGINE_MC);
        std::fs::create_dir_all(jar.parent().unwrap()).unwrap();
        std::fs::write(jar, "").unwrap();
        let binary = home.0.join("velo-engine");
        std::fs::write(&binary, format!("#!/bin/sh\n{script}\n")).unwrap();
        std::fs::set_permissions(&binary, std::fs::Permissions::from_mode(0o755)).unwrap();
        let instance = Instance { id: Some("p".into()), mc_version: Some(VERSIONS[0].into()), ..Default::default() };
        let account = Account { session: Session { access_token: TOKEN.into(), uuid: "u".into(), username: "n".into() }, too_short_for_game: false };
        (home, env, binary, instance, account)
    }

    fn run(script: &str) -> (Home, Env, Result<LaunchResult>) {
        let (home, env, binary, instance, account) = setup(script);
        let result = start_within(&env, &binary, &instance, &account, &Silent, Some("example.org"), None, Duration::from_secs(3));
        (home, env, result)
    }

    #[test]
    fn session_goes_over_stdin_only() {
        // keeps what it got: the arguments and environment in files, the sign-in line's length in the log
        let (home, _env, result) = run(&format!(
            "read line; printf '%s\\n' \"$@\" > args; env > vars; case \"$line\" in *{TOKEN}*) echo got-session;; esac; echo '{READY}'; sleep 5"
        ));
        let result = result.unwrap();
        let game = result.log_file.parent().unwrap().parent().unwrap();
        let log = std::fs::read_to_string(&result.log_file).unwrap();
        assert!(log.contains("got-session") && !log.contains(TOKEN));
        let dir = velo_core::instance::paths::game_dir(&_env, "p");
        let args = std::fs::read_to_string(dir.join("args")).unwrap_or_else(|_| panic!("no args under {}", game.display()));
        assert!(args.contains("--quickPlayMultiplayer\nexample.org") && !args.contains(TOKEN));
        assert!(!std::fs::read_to_string(dir.join("vars")).unwrap().contains(TOKEN));
        result.process.destroy_forcibly();
        drop(home);
    }

    #[test]
    fn a_failed_start_is_an_error() {
        // an engine without the protocol is never run
        let (_home, env, result) = run("touch ran");
        assert!(result.is_err());
        assert!(!velo_core::instance::paths::game_dir(&env, "p").join("ran").exists());
        // ends before it is up, and never comes up
        assert!(run(&format!("# {PROTOCOL}\nexit 3")).2.err().unwrap().to_string().contains("exit 3"));
        assert!(run(&format!("# {PROTOCOL}\nexec sleep 20")).2.err().unwrap().to_string().contains("didn't come up"));
    }

    #[test]
    fn only_mods_the_engine_cant_replace_need_java() {
        let (home, env, ..) = setup("");
        let mut settings = Settings::default();
        set_enabled(&mut settings, true);
        velo_core::store::save_settings(&velo_core::paths::Layout::new(&env.root), &settings).unwrap();
        std::fs::create_dir_all(env.resources.join("engine")).unwrap();
        std::fs::write(env.resources.join("engine").join("velo-engine"), "").unwrap();
        let instance = Instance { id: Some("p".into()), mc_version: Some("26.4".into()), ..Default::default() };
        let game = velo_core::instance::paths::game_dir(&env, "p");
        let mods = game.join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::create_dir_all(game.join("shaderpacks").join("Pretty")).unwrap();
        let add = |file: &str, id: &str| {
            let mut jar = zip::ZipWriter::new(std::fs::File::create(mods.join(file)).unwrap());
            jar.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
            write!(jar, r#"{{"schemaVersion":1,"id":"{id}","version":"1","name":"{id}"}}"#).unwrap();
            jar.finish().unwrap();
        };
        for (i, id) in REPLACED.iter().chain(&["fabric-api", "velo-client"]).enumerate() {
            add(&format!("{i}.jar"), id);
        }
        add("off.jar.disabled", "iris");
        assert!(!needs_java(&env, &instance));
        assert_eq!(detect(&game, Some("26.4")).iter().map(|g| g.kind).collect::<Vec<_>>(), [GapKind::ShaderPack, GapKind::Newer]);
        add("zoom.jar", "zoom");
        assert!(needs_java(&env, &instance));
        assert_eq!(detect(&game, Some("26.4")), [Gap { kind: GapKind::Mod, name: "zoom".into() }]);
        drop(home);
    }

    #[test]
    fn the_launcher_choice_is_not_an_engine_file() {
        assert_eq!(file_flag(Some("native".into())), None);
        assert_eq!(file_flag(Some("Java".into())), None);
        assert_eq!(file_flag(Some("/opt/velo-engine".into())), Some(PathBuf::from("/opt/velo-engine")));
    }

    #[test]
    fn a_stale_close_request_is_removed() {
        let (_home, env, binary, instance, account) = setup(&format!("echo '{READY}'; sleep 5"));
        let request = env.instance_dir("p").join("velo").join("close-request");
        std::fs::create_dir_all(request.parent().unwrap()).unwrap();
        std::fs::write(&request, "1").unwrap();
        let result = start_within(&env, &binary, &instance, &account, &Silent, None, None, Duration::from_secs(3)).unwrap();
        assert!(!request.exists());
        result.process.destroy_forcibly();
    }

    #[test]
    fn the_engine_gets_its_jar_and_the_data_folder() {
        let (_home, env, binary, instance, account) =
            setup(&format!("printf '%s\\n' \"$@\" > args; printf '%s' \"$VELO_HOME\" > home; echo '{READY}'; sleep 5"));
        let game = velo_core::instance::paths::game_dir(&env, "p");
        let marker = game.join("velo").join("active-profile.json");
        std::fs::create_dir_all(marker.parent().unwrap()).unwrap();
        std::fs::write(&marker, r#"{"name":"PvP"}"#).unwrap();
        // a 26.4 profile: the engine still gets 26.4.1
        assert_eq!(instance.mc_version.as_deref(), Some("26.4"));
        let result = start_within(&env, &binary, &instance, &account, &Silent, None, None, Duration::from_secs(3)).unwrap();
        let args = std::fs::read_to_string(game.join("args")).unwrap();
        assert!(args.contains(&format!("--clientJar\n{}\n", env.client_jar("26.4.1").display())));
        assert!(args.contains(&format!("--profileDir\n{}\n", game.display())));
        assert_eq!(std::fs::read_to_string(game.join("home")).unwrap(), env.root.display().to_string());
        assert!(game.join("velo-engine").join("velo").join("active-profile.json").is_file());
        result.process.destroy_forcibly();
    }

    /// Against a real engine build (opens its window: run inside `kwin_wayland --virtual`). `VELO_REAL_ENGINE` is the
    /// binary, `VELO_REAL_HOME` a throwaway data folder with links to gamedata and runtimes and the 26.4.1 jar.
    #[test]
    #[ignore]
    fn real_engine_starts_and_stops() {
        let (Ok(binary), Ok(root)) = (std::env::var("VELO_REAL_ENGINE"), std::env::var("VELO_REAL_HOME")) else { return };
        let (_home, mut env, _, instance, mut account) = setup("");
        (env.root, env.shared_root) = (PathBuf::from(&root), PathBuf::from(&root));
        account.session = Session { access_token: "0".into(), uuid: String::new(), username: "VeloPlayer".into() };
        let result = start_within(&env, Path::new(&binary), &instance, &account, &Silent, None, None, READY_LIMIT).unwrap();
        std::thread::sleep(Duration::from_secs(5));
        assert!(result.process.is_alive());
        let request = env.instance_dir("p").join("velo");
        std::fs::create_dir_all(&request).unwrap();
        std::fs::write(request.join("close-request"), "1").unwrap();
        assert_eq!(result.process.wait(), 0);
    }

    #[test]
    fn a_failure_shows_the_report_of_this_run() {
        let (_home, env, ..) = setup("");
        let reports = velo_core::instance::paths::game_dir(&env, "p").join("velo-engine").join("crash-reports");
        std::fs::create_dir_all(&reports).unwrap();
        let log = env.root.join("run.log");
        std::fs::write(&log, "last line\n").unwrap();
        std::fs::write(reports.join("crash-1.txt"), "boom").unwrap();
        assert_eq!(failure_details(&env, "p", SystemTime::UNIX_EPOCH, &log).as_deref(), Some("boom"));
        let later = SystemTime::now() + Duration::from_secs(60);
        assert!(failure_details(&env, "p", later, &log).unwrap().contains("last line"));
    }

    #[test]
    fn everything_the_engine_cannot_use_is_named() {
        let (_home, env, ..) = setup("");
        let game = velo_core::instance::paths::game_dir(&env, "p");
        let put = |path: &str, data: &[u8]| {
            let path = game.join(path);
            std::fs::create_dir_all(path.parent().unwrap()).unwrap();
            std::fs::write(path, data).unwrap();
        };
        // not real jars: named by their file
        for file in ["sodium.jar", "Lithium.jar", "off.jar.disabled", "velo-client-1.0.jar", "velo-addons-1.0.jar", "fabric-api-1.0.jar", "notes.txt"] {
            put(&format!("mods/{file}"), b"x");
        }
        put("shaderpacks/BSL.zip", b"x");
        put("shaderpacks/BSL.zip.txt", b"x");
        put("saves/My World/level.dat", b"x");
        put("saves/leftover/readme", b"x");
        put("schematics/farms/iron.litematic", b"x");
        // mods come alone: the profile starts in Java, where the rest works
        let found = detect(&game, Some("26.4.1"));
        let names: Vec<_> = found.iter().map(|g| (g.kind, g.name.as_str())).collect();
        assert_eq!(names, [(GapKind::Mod, "Lithium.jar"), (GapKind::Mod, "sodium.jar")]);
        let (title, list) = headline(&found).unwrap();
        assert_eq!(title, "Rust mode: starts in Java for 2 mods");
        assert!(list.starts_with("2 mods: Lithium.jar, sodium.jar"));
        for file in ["sodium.jar", "Lithium.jar"] {
            std::fs::remove_file(game.join("mods").join(file)).unwrap();
        }
        let found = detect(&game, Some("26.4.1"));
        let names: Vec<_> = found.iter().map(|g| (g.kind, g.name.as_str())).collect();
        assert_eq!(names, [(GapKind::ShaderPack, "BSL"), (GapKind::World, "My World"), (GapKind::Schematic, "iron.litematic")]);
        assert_eq!(headline(&found).unwrap().0, "Rust mode: 3 items won't work");
        // 26.4 plays the newer version; another version is Java and lists nothing else
        assert_eq!(detect(&game, Some("26.4")).last().unwrap().kind, GapKind::Newer);
        assert_eq!(detect(&game, Some("1.21.11")), [Gap { kind: GapKind::JavaOnly, name: String::new() }]);
        assert_eq!(headline(&detect(&game, Some("1.21.11"))).unwrap().0, "Rust mode: starts in Java");
        assert!(headline(&detect(&game.join("empty"), Some("26.4.1"))).is_none());
        // the switch is off
        let instance = Instance { id: Some("p".into()), mc_version: Some("26.4.1".into()), ..Default::default() };
        assert!(gaps(&env, &instance).is_empty());
    }

    #[test]
    fn the_switch_is_kept_in_the_settings() {
        let mut settings = Settings::default();
        assert!(!enabled(&settings));
        set_enabled(&mut settings, true);
        assert!(enabled(&settings));
        set_enabled(&mut settings, false);
        assert_eq!(settings, Settings::default());
    }
}

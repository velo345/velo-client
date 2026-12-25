//! `launch/GameLauncher`: resolve and download everything a profile needs, then start Minecraft.

use crate::env::Env;
use crate::graphics;
use crate::instance::Instance;
use crate::memory;
use crate::runtime::{self, JavaRuntime};
use crate::settings::Settings;
use crate::version::GameVersion;
use crate::{assets, download, libraries, log, meta, mods, modinfo, natives, options, rules};
use anyhow::{anyhow, bail, Context, Result};
use serde_json::Value;
use std::collections::{BTreeMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

const LAUNCHER_NAME: &str = "velo-client-launcher";

/// `launch/LaunchProgressListener`.
pub trait Listener: Sync {
    fn phase(&self, phase: &str);
    fn progress(&self, fraction: f64);
    fn bytes(&self, _done: u64, _total: u64) {}
    /// The player took the start back: `prepare` stops before its next file.
    fn cancelled(&self) -> bool {
        false
    }
}

/// An error once the start was taken back.
pub fn go_on(listener: &dyn Listener) -> Result<()> {
    if listener.cancelled() {
        bail!("The start was cancelled");
    }
    Ok(())
}

pub struct Silent;

impl Listener for Silent {
    fn phase(&self, _: &str) {}
    fn progress(&self, _: f64) {}
}

/// `auth/MinecraftSession`.
#[derive(Clone, Debug)]
pub struct Session {
    pub access_token: String,
    pub uuid: String,
    pub username: String,
}

/// An AI-driven start: open the local API and maybe hide the window.
#[derive(Clone, Copy, Debug)]
pub struct AiLaunch {
    pub hidden: bool,
    pub port: u16,
    pub resolved_port: u16,
}

#[derive(Default)]
pub struct Options<'a> {
    pub quick_play: Option<&'a str>,
    /// Instant Play: build the window hidden and wait for the signal file.
    pub parked: bool,
    pub ai: Option<AiLaunch>,
    pub ai_token: String,
    /// The profile is already running: its mods and natives stay as they are.
    pub already_running: bool,
    /// Games of this launcher running right now (any profile, parked ones too): no raised heap floor next to them.
    pub other_games: usize,
    /// Extra arguments for tests (`velo.gameJvmArgs` / `velo.gameArgs`).
    pub extra_jvm: Vec<String>,
    pub extra_game: Vec<String>,
}

/// Everything needed to start the process.
#[derive(Clone, Debug)]
pub struct Command {
    pub program: PathBuf,
    pub args: Vec<String>,
    pub cwd: PathBuf,
    /// Set only where the user hasn't set the variable already.
    pub env_defaults: BTreeMap<String, String>,
    pub log_file: PathBuf,
    pub run_id: String,
    /// What "Reserve memory up front" decided for this start (Rust only).
    pub heap_floor: memory::Reserve,
    /// Run inside the sandbox (the profile's opt-in switch).
    pub sandbox: bool,
}

fn require_free_space(dir: &Path, needed: u64) -> Result<()> {
    let existing = dir.ancestors().find(|p| p.exists());
    if let Some(free) = existing.and_then(|p| fs4::available_space(p).ok()) {
        if free < needed {
            bail!("Not enough space left on the disk: {} MB free, about {} MB needed", free / (1024 * 1024), needed / (1024 * 1024));
        }
    }
    Ok(())
}

/// Downloads what's missing and returns the game's command line.
pub fn prepare(env: &Env, instance: &Instance, session: &Session, settings: &Settings, opts: &Options, listener: &dyn Listener) -> Result<Command> {
    let id = instance.id.as_deref().ok_or_else(|| anyhow!("profile without id"))?;
    let mc = instance.mc_version.as_deref().ok_or_else(|| anyhow!("profile without version"))?;
    log::info(format!("[launch] {} ({mc}) - preparing", instance.name.as_deref().unwrap_or("?")));
    let run_id = uuid::Uuid::new_v4().to_string();
    let version = GameVersion::by_id(mc)?;
    for dir in [env.game_data().join("versions").join(version.id), env.libraries(), env.assets_root().join("indexes"), env.assets_root().join("objects")] {
        std::fs::create_dir_all(&dir).with_context(|| format!("creating {}", dir.display()))?;
    }
    env.ensure_instance_dirs(id)?;
    // Minecraft, its assets and maybe a Java runtime: ~1.5 GB on a first start
    require_free_space(&env.assets_root(), 1536 * 1024 * 1024)?;

    listener.phase("Resolving version info...");
    let vanilla = meta::version_detail(env, &version)?;
    listener.progress(1.0);

    let mods_dir = env.mods_dir(id);
    if !opts.already_running {
        mods::install_client_jar(env, &mods_dir, &version)?;
        mods::install_fabric_api(env, &mods_dir, &version).with_context(|| format!("Failed to install Fabric API into {}", mods_dir.display()))?;
        go_on(listener)?;
        listener.phase("Checking recommended mods...");
        mods::install_performance_mods(env, id, &mods_dir, &version);
        crate::liveswitch::remove_marked(&env.instance_dir(id), &mods_dir);
        crate::liveswitch::install(env, &env.instance_dir(id), &mods_dir, &version);
        options::disable_foreign_clients(&mods_dir);
        options::fix_immediately_fast(&env.instance_dir(id));
    }
    go_on(listener)?;
    let loader = meta::resolve_loader(env, id, &version, &mods_dir);
    let fabric = meta::loader_profile(env, &version, &loader)?;

    let list = |v: &Value| v.as_array().cloned().unwrap_or_default();
    let vanilla_libraries = list(&vanilla["libraries"]);
    let fabric_libraries = list(&fabric["libraries"]);
    let mut libraries = libraries::resolve(env, &[&fabric_libraries, &vanilla_libraries]);
    libraries::prefer_unsafe_lwjgl(&mut libraries, env);

    listener.phase("Downloading libraries...");
    let total: u64 = libraries.iter().map(|l| l.size.max(0) as u64).sum();
    let done = AtomicU64::new(0);
    download::parallel(&libraries, |lib| {
        go_on(listener)?;
        download::ensure(env, &lib.url, &lib.path, lib.sha1.as_deref(), lib.size, &|n| report(listener, &done, n, total))
    })?;

    go_on(listener)?;
    listener.phase("Downloading Minecraft client...");
    let client = &vanilla["downloads"]["client"];
    let client_jar = env.client_jar(version.id);
    let client_size = client["size"].as_u64().ok_or_else(|| anyhow!("version without client size"))?;
    let done = AtomicU64::new(0);
    download::ensure(
        env,
        client["url"].as_str().ok_or_else(|| anyhow!("version without client url"))?,
        &client_jar,
        client["sha1"].as_str(),
        client_size as i64,
        &|n| report(listener, &done, n, client_size),
    )?;

    go_on(listener)?;
    listener.phase("Downloading assets...");
    let index = assets::load_index(env, &vanilla)?;
    let total: u64 = index.iter().map(|a| a.size.max(0) as u64).sum();
    let done = AtomicU64::new(0);
    assets::download_all(env, &index, &|n| report(listener, &done, n, total), &|| go_on(listener))?;

    listener.phase("Preparing natives...");
    let mut natives_dir = env.instance_dir(id).join("natives");
    if !opts.already_running || !natives_dir.is_dir() {
        natives_dir = natives::prepare(env, &natives_dir, &vanilla_libraries, &fabric_libraries)?;
    }
    listener.progress(1.0);

    // the launcher's own (newer) Java runs every version - unless a mod only accepts the version's own Java
    let exact = !modinfo::accepts_java(&mods_dir, env.java_feature) || runtime::required_feature(&vanilla) < 17 && !version.ornithe;
    let java = runtime::for_version(env, &vanilla, listener, exact)?;

    go_on(listener)?;
    listener.phase("Starting Minecraft...");
    let parts = Parts { version, vanilla, fabric, libraries, client_jar, natives_dir, java, run_id };
    let command = build_command(env, instance, id, session, settings, opts, parts)?;
    download::save_verified_index(env);
    Ok(command)
}

fn report(listener: &dyn Listener, done: &AtomicU64, n: u64, total: u64) {
    let now = done.fetch_add(n, Ordering::Relaxed) + n;
    listener.progress((now as f64 / total.max(1) as f64).min(1.0));
    listener.bytes(now, total);
}

struct Parts {
    version: GameVersion,
    vanilla: Value,
    fabric: Value,
    libraries: Vec<libraries::Library>,
    client_jar: PathBuf,
    natives_dir: PathBuf,
    java: JavaRuntime,
    run_id: String,
}

fn resolve_arguments(args: &Value, values: &[(&str, String)], features: &HashSet<&str>) -> Vec<String> {
    let mut out = Vec::new();
    for element in args.as_array().into_iter().flatten() {
        if let Some(text) = element.as_str() {
            out.push(substitute(text, values));
            continue;
        }
        if element.get("rules").is_some() && !rules::is_allowed(element.get("rules"), features) {
            continue;
        }
        match &element["value"] {
            Value::Array(all) => out.extend(all.iter().filter_map(Value::as_str).map(|v| substitute(v, values))),
            Value::String(v) => out.push(substitute(v, values)),
            _ => {}
        }
    }
    out
}

fn substitute(template: &str, values: &[(&str, String)]) -> String {
    values.iter().fold(template.to_string(), |s, (key, value)| s.replace(&format!("${{{key}}}"), value))
}

/// JVM flags Java 9+ removed: passing one stops the game's JVM before it starts.
fn removed_from_java(arg: &str) -> bool {
    matches!(
        arg,
        "-d64" | "-d32" | "-Xincgc" | "-XX:+AggressiveOpts" | "-XX:+UseConcMarkSweepGC" | "-XX:+CMSIncrementalMode" | "-XX:+UseParNewGC"
            | "-XX:+CMSClassUnloadingEnabled" | "-XX:+UseCMSInitiatingOccupancyOnly"
    ) || ["-XX:PermSize=", "-XX:MaxPermSize=", "-XX:CMSInitiatingOccupancyFraction="].iter().any(|p| arg.starts_with(p))
}

fn on_path(tool: &str) -> bool {
    std::env::var_os("PATH").is_some_and(|path| std::env::split_paths(&path).any(|d| d.join(tool).is_file()))
}

fn build_command(env: &Env, instance: &Instance, id: &str, session: &Session, settings: &Settings, opts: &Options, parts: Parts) -> Result<Command> {
    let Parts { version, vanilla, fabric, libraries, client_jar, natives_dir, java, run_id } = parts;
    let separator = crate::os::Os::current().path_separator();
    let classpath = libraries
        .iter()
        .map(|l| l.path.display().to_string())
        .chain(std::iter::once(client_jar.display().to_string()))
        .collect::<Vec<_>>()
        .join(separator);
    let main_class = fabric["mainClass"].as_str().ok_or_else(|| anyhow!("loader profile without mainClass"))?.to_string();
    let game_dir = env.instance_dir(id);
    let assets_root = env.assets_root().display().to_string();
    let natives = natives_dir.display().to_string();

    let mut values: Vec<(&str, String)> = vec![
        ("auth_player_name", session.username.clone()),
        ("version_name", version.id.into()),
        ("game_directory", game_dir.display().to_string()),
        ("assets_root", assets_root.clone()),
        ("assets_index_name", vanilla["assetIndex"]["id"].as_str().unwrap_or("").into()),
        ("auth_uuid", session.uuid.clone()),
        ("auth_access_token", session.access_token.clone()),
        ("auth_xuid", String::new()),
        ("clientid", String::new()),
        ("user_type", "msa".into()),
        ("version_type", vanilla["type"].as_str().unwrap_or("release").into()),
        ("natives_directory", natives.clone()),
        ("launcher_name", LAUNCHER_NAME.into()),
        ("launcher_version", env.app_version.clone()),
        ("classpath", classpath.clone()),
        // pre-1.13 version JSONs
        ("user_properties", "{}".into()),
        ("auth_session", session.access_token.clone()),
        ("game_assets", assets_root),
    ];
    let mut features = HashSet::new();
    let quick_play = opts.quick_play.filter(|a| !a.trim().is_empty());
    if let Some(server) = quick_play {
        values.push(("quickPlayMultiplayer", server.to_string()));
        features.insert("is_quick_play_multiplayer");
    }

    let pc = memory::machine_for_launch();
    let mut plan = memory::plan(env, Some(instance), settings, pc);
    memory::reserve_up_front(&mut plan, pc, memory::native_overhead_mb(env, Some(instance)), instance, &opts.extra_jvm, opts.other_games);
    memory::remember(env, instance, &plan, pc.total_mb);
    log::info(format!("Heap floor {} MB: {}", plan.min_mb, plan.reserve.describe()));
    log::info(format!(
        "Launching {} with {} ({})",
        instance.name.as_deref().unwrap_or("?"),
        plan.summary(),
        plan.reasons.join("; ")
    ));
    let mut jvm = memory::jvm_args(&plan, java.feature);
    let linux = cfg!(target_os = "linux");
    jvm.push("-XX:+PerfDisableSharedMem".into());
    jvm.push("-XX:-OmitStackTraceInFastThrow".into());
    if java.feature >= 25 {
        jvm.push("-XX:+UseCompactObjectHeaders".into());
    }
    if java.feature >= 17 {
        jvm.push("-XX:ReservedCodeCacheSize=512m".into());
        jvm.push("-XX:+UseNUMA".into());
        if linux && plan.max_mb >= 4096 {
            jvm.push("-XX:+UseTransparentHugePages".into());
        }
    }
    // LiveSwitch loads a Java agent into the running game; say so, or Java warns about it (and may refuse one day)
    if java.feature >= 21 && env.mods_dir(id).join(crate::liveswitch::JAR).is_file() {
        jvm.push("-XX:+EnableDynamicAgentLoading".into());
    }
    jvm.extend(runtime::cds_args(env, &java, id, java.feature >= 25));
    jvm.push("-Djava.net.preferIPv4Addresses=true".into());
    options::first_run(env, id, version.ornithe); // first: the two below can create options.txt
    graphics::prepare(env, id, version.id);
    if graphics::own_renderer(env, version.id) && graphics::effective(env, id, version.id) == graphics::VULKAN {
        jvm.push("-Dvelo.vulkan=true".into());
        jvm.push("-Dorg.lwjgl.system.stackSize=512".into());
    }
    let mut zink_env = BTreeMap::new();
    if version.id == crate::zink::VERSION && graphics::effective(env, id, version.id) == graphics::VULKAN {
        match crate::zink::setup(env) {
            Ok(setup) => {
                jvm.extend(setup.jvm);
                zink_env = setup.env;
            }
            Err(e) => {
                crate::log::warn(format!("Vulkan isn't ready, this start uses OpenGL: {e}"));
                let _ = std::fs::remove_file(env.instance_dir(id).join("velo-renderer-status.txt"));
            }
        }
    }
    options::legacy(env, id, &version, &env.mods_dir(id));
    jvm.push("-Dfabric.noGui=true".into());
    jvm.push(format!("-Dvelo.account={}", session.uuid.replace('-', "")));
    let ai = opts.ai.filter(|_| !opts.parked);
    if let Some(ai) = ai {
        jvm.push(format!("-Dvelo.aiApi={}", ai.resolved_port));
        jvm.push(format!("-Dvelo.aiToken={}", opts.ai_token));
    }
    if env.dev {
        jvm.push(format!("-Dvelo.home={}", env.root.display()));
    }
    for arg in instance.extra_jvm_args.as_deref().unwrap_or("").split_whitespace() {
        if removed_from_java(arg) {
            log::info(format!("Left out JVM argument {arg} - this Java no longer has it"));
            continue;
        }
        jvm.push(arg.into());
    }
    let modern = vanilla.get("arguments").is_some();
    if modern {
        jvm.extend(resolve_arguments(&vanilla["arguments"]["jvm"], &values, &features));
    } else {
        jvm.push(format!("-Djava.library.path={natives}"));
        jvm.push(format!("-Dminecraft.launcher.brand={LAUNCHER_NAME}"));
        jvm.push(format!("-Dminecraft.launcher.version={}", env.app_version));
        jvm.push("-cp".into());
        jvm.push(classpath);
    }
    jvm.extend(resolve_arguments(&fabric["arguments"]["jvm"], &values, &features));
    jvm.extend(opts.extra_jvm.iter().cloned());

    let mut game = Vec::new();
    if modern {
        game.extend(resolve_arguments(&vanilla["arguments"]["game"], &values, &features));
    } else if let Some(old) = vanilla["minecraftArguments"].as_str() {
        game.extend(old.split_whitespace().map(|a| substitute(a, &values)));
    }
    // no Quick Play before 1.20: the old --server / --port arguments do the same
    if version.ornithe || !modern {
        if let Some(address) = quick_play {
            let (host, port) = match address.rfind(':') {
                Some(i) if i > 0 && address.find(':') == Some(i) => (&address[..i], &address[i + 1..]),
                _ => (address, "25565"),
            };
            game.extend(["--server", host, "--port", port].map(String::from));
        }
    }
    game.extend(resolve_arguments(&fabric["arguments"]["game"], &values, &features));
    game.extend(opts.extra_game.iter().cloned());

    // Discord only recognises Minecraft as a game when it runs as javaw.exe
    let mut program = java.binary.clone();
    if program.file_name().is_some_and(|n| n.eq_ignore_ascii_case("java.exe")) {
        let javaw = program.with_file_name("javaw.exe");
        if javaw.is_file() {
            program = javaw;
        }
    }
    if opts.parked {
        let signal = env.logs_dir(id).join(format!("park_{run_id}.signal"));
        jvm.push(format!("-Dvelo.parkSignal={}", signal.display()));
        jvm.push("-Dvelo.parked=true".into());
    }
    let hidden_ai = ai.is_some_and(|a| a.hidden);
    let virtual_display = hidden_ai && linux && (on_path("kwin_wayland") || on_path("xvfb-run"));
    if hidden_ai && !virtual_display {
        jvm.push("-Dvelo.hiddenWindow=true".into());
    }

    let mac_present = crate::mac_present::plan(
        crate::os::Os::current(),
        settings.mac_present_boost,
        settings.mac_present_log,
        !graphics::is_opengl(env, id, version.id),
    );
    jvm.extend(mac_present.jvm);

    let mut args = jvm;
    args.push(main_class);
    args.extend(game);
    if virtual_display {
        (program, args) = hidden_display(&env.logs_dir(id).join("hidden-start.sh"), program, args)?;
    }

    let mut env_defaults = mac_present.env;
    if linux && settings.driver_shader_cache {
        // GPU drivers keep their own compiled-shader caches; bigger ones stop the game's shaders being evicted
        env_defaults.insert("__GL_SHADER_DISK_CACHE".into(), "1".into());
        env_defaults.insert("__GL_SHADER_DISK_CACHE_SKIP_CLEANUP".into(), "1".into());
        env_defaults.insert("MESA_SHADER_CACHE_MAX_SIZE".into(), "2G".into());
    }
    // only OpenGL reads it, and a start predicted as Vulkan can still fall back
    if linux {
        env_defaults.insert("mesa_glthread".into(), "true".into());
    }
    env_defaults.extend(zink_env);
    std::fs::create_dir_all(&game_dir)?;
    let log_file = env.logs_dir(id).join(format!("launcher_{run_id}.log"));
    // the saved switch counts, not the copy of the profile the caller holds: a sandbox asked for is never skipped
    let sandbox = crate::instance::store::load_all(env).into_iter().find(|i| i.id == instance.id).map_or_else(|| instance.sandbox(), |i| i.sandbox());
    Ok(Command { program, args, cwd: game_dir, env_defaults, log_file, run_id, heap_floor: plan.reserve, sandbox })
}

/// The game inside an invisible display: KWin's virtual session or Xvfb.
fn hidden_display(script: &Path, program: PathBuf, args: Vec<String>) -> Result<(PathBuf, Vec<String>)> {
    if on_path("kwin_wayland") {
        let mut text = String::from("#!/bin/sh\nexec");
        for part in std::iter::once(program.display().to_string()).chain(args) {
            text.push_str(&format!(" '{}'", part.replace('\'', "'\\''")));
        }
        text.push('\n');
        if let Some(parent) = script.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::fs::write(script, text)?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(script, std::fs::Permissions::from_mode(0o755))?;
        }
        let mut out: Vec<String> = ["--virtual", "--xwayland", "--no-lockscreen", "--width", "1600", "--height", "900", "--exit-with-session"]
            .map(String::from)
            .to_vec();
        out.push(script.display().to_string());
        return Ok((PathBuf::from("kwin_wayland"), out));
    }
    let mut out: Vec<String> = ["-a", "-s", "-screen 0 1600x900x24"].map(String::from).to_vec();
    out.push(program.display().to_string());
    out.extend(args);
    Ok((PathBuf::from("xvfb-run"), out))
}

/// Starts the process with its output going to the run's own log file.
pub fn start(command: &Command) -> Result<std::process::Child> {
    if let Some(parent) = command.log_file.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let log = std::fs::File::create(&command.log_file)?;
    let (program, args) = if command.sandbox {
        crate::sandbox::runner(command)?
    } else {
        (command.program.clone(), command.args.iter().map(Into::into).collect())
    };
    let mut process = std::process::Command::new(&program);
    crate::console::hide(&mut process);
    process.args(&args).current_dir(&command.cwd).stderr(log.try_clone()?).stdout(log).stdin(std::process::Stdio::piped());
    for (key, value) in &command.env_defaults {
        // PATH only comes from zink.rs, already with the user's own folders after Mesa's
        if key == "PATH" || std::env::var_os(key).is_none() {
            process.env(key, value);
        }
    }
    without_heap_options(&mut process);
    process.spawn().with_context(|| format!("starting {}", command.program.display()))
}

/// Variables every Java reads its own options from. A system-wide `_JAVA_OPTIONS=-Xmx512M` beats our command line and the
/// game then dies before it starts ("Initial heap size set to a larger value than the maximum heap size").
const JAVA_OPTION_VARIABLES: [&str; 3] = ["_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS"];

fn without_heap_options(process: &mut std::process::Command) {
    for key in JAVA_OPTION_VARIABLES {
        let Some(value) = std::env::var_os(key) else { continue };
        let value = value.to_string_lossy();
        let Some(kept) = strip_heap_options(&value) else { continue };
        crate::log::info(&format!("{key} sets the Java memory size; the game starts without that part (the profile's memory counts)"));
        if kept.is_empty() {
            process.env_remove(key);
        } else {
            process.env(key, kept);
        }
    }
}

/// The options without the ones that size the heap, or `None` when there are none to take out. Quoted parts stay whole.
fn strip_heap_options(value: &str) -> Option<String> {
    const HEAP: [&str; 7] =
        ["-Xmx", "-Xms", "-Xmn", "-XX:MaxHeapSize=", "-XX:InitialHeapSize=", "-XX:MinHeapSize=", "-XX:MaxRAM"];
    let mut options = Vec::new();
    let (mut current, mut quote) = (String::new(), None);
    for c in value.chars() {
        match quote {
            Some(q) if c == q => quote = None,
            None if c == '"' || c == '\'' => quote = Some(c),
            None if c.is_whitespace() => {
                if !current.is_empty() {
                    options.push(std::mem::take(&mut current));
                }
                continue;
            }
            _ => {}
        }
        current.push(c);
    }
    if !current.is_empty() {
        options.push(current);
    }
    let all = options.len();
    options.retain(|o| {
        let bare = o.trim_start_matches(['"', '\'']);
        !HEAP.iter().any(|h| bare.starts_with(h))
    });
    (options.len() < all).then(|| options.join(" "))
}

#[cfg(test)]
mod heap_option_tests {
    use super::strip_heap_options;

    #[test]
    fn only_the_memory_sizes_are_taken_out() {
        assert_eq!(strip_heap_options("-Xmx512M").as_deref(), Some(""));
        assert_eq!(
            strip_heap_options("-Xms1g -Djava.net.preferIPv4Stack=true -XX:MaxRAMPercentage=10").as_deref(),
            Some("-Djava.net.preferIPv4Stack=true")
        );
        assert_eq!(
            strip_heap_options("\"-Djavax.net.ssl.trustStore=C:/My Certs/store\" \"-Xmx256m\"").as_deref(),
            Some("\"-Djavax.net.ssl.trustStore=C:/My Certs/store\"")
        );
        assert_eq!(strip_heap_options("-Dfile.encoding=UTF-8"), None);
    }
}

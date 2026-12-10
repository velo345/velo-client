//! The part of `LauncherApp.main` / `finishStartup` that isn't UI: the order of a start, its arguments,
//! `--launch` and the first start.
//!
//! What the app wires, in Java's order:
//! 0. Build `Env`: with [`app_update::detect_install`] and [`app_update::dirs`] for `resources` and `java_home`.
//! 1. [`run`] before any window (`Exit`: quit at once). Draw in software and without 3D if `safe_graphics`.
//! 2. `velo_core::services::set` with velo-net's `NetServices` (it calls [`crate::instant_play::release`]), build
//!    [`game::Games`] with velo-net's `NetServer`,
//!    [`crate::instant_play::install_exit_hook`], [`crate::memory_guard::on_warning`].
//! 3. [`ensure_default_profile`], show the window, then [`app_update::started`] and `instant_play.watch(session)`.
//! 4. [`native_crash::offer`], [`crate::single_instance::on_activate`] / `on_launch`, `cli_launch` through
//!    [`wait_for_launch`], [`refresh_profiles_later`], feed [`crate::idle::IdleMode`].
//! 5. [`crate::update_flow::check_for_updates`] now and every `CHECK_EVERY`; a tester build calls
//!    [`crate::tester_update::check`] once instead.
//! 6. On quit: `instant_play.shutdown()` (and velo-net's `LauncherSocial.shutdown`).

use crate::game::{self, AiLaunch};
use crate::server::Server;
use crate::single_instance::{self, Guard};
use crate::update_service::{Install, Updater};
use crate::{app_update, engine, flags, log, native_crash};
use std::sync::Arc;
use std::time::{Duration, Instant};
use velo_core::env::EnvRef;
use velo_core::instance::Instance;

/// What the command line asks for.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct CliArgs {
    /// `--launch <profile id or name>`, joined with its AI flags by a tab.
    pub launch: Option<String>,
    /// `--after-update <pid>` of the launcher that is closing.
    pub after_update: Option<u32>,
}

pub fn parse_args(args: &[String]) -> CliArgs {
    let mut launch = None;
    let mut flags = String::new();
    // as Java's loop: the value after --launch / --ai-port is looked at again as an argument of its own
    for (i, arg) in args.iter().enumerate() {
        match (arg.as_str(), args.get(i + 1)) {
            ("--launch", Some(value)) => launch = Some(value.clone()),
            ("--ai" | "--hidden" | "--visible", _) => {
                flags.push(' ');
                flags.push_str(arg);
            }
            ("--ai-port", Some(value)) => flags.push_str(&format!(" --ai-port {value}")),
            _ => {}
        }
    }
    let after_update = args
        .windows(2)
        .filter(|w| w[0] == "--after-update")
        .filter_map(|w| w[1].trim().parse::<i64>().ok())
        .next_back()
        .and_then(|pid| u32::try_from(pid).ok())
        .filter(|pid| *pid > 0);
    CliArgs { launch: launch.map(|key| format!("{key}\t{}", flags.trim())), after_update }
}

/// What a second launcher passes on to the first.
pub fn instance_message(args: &CliArgs) -> String {
    args.launch.as_ref().map_or_else(|| "show".into(), |launch| format!("launch {launch}"))
}

pub struct Started {
    pub updater: Arc<Updater>,
    /// Keep this alive: it is the single-instance lock.
    pub instance_lock: Option<Guard>,
    /// Software rendering and no 3D scenes (after a graphics crash, for this version).
    pub safe_graphics: bool,
    /// A `--launch` request to run once the window is up ([`wait_for_launch`]).
    pub cli_launch: Option<String>,
}

pub enum Startup {
    Run(Box<Started>),
    /// Another version or another launcher takes over: exit now.
    Exit,
}

fn alive(pid: u32) -> bool {
    #[cfg(target_os = "linux")]
    {
        // a zombie has ended; only its parent hasn't looked yet
        std::fs::read_to_string(format!("/proc/{pid}/stat"))
            .ok()
            .and_then(|s| s.rsplit_once(')').map(|(_, rest)| !rest.trim_start().starts_with(['Z', 'X'])))
            .unwrap_or(false)
    }
    #[cfg(not(target_os = "linux"))]
    {
        let pid = sysinfo::Pid::from_u32(pid);
        let mut system = sysinfo::System::new();
        system.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[pid]), true);
        system.process(pid).is_some()
    }
}

/// Started by an update: wait until the old launcher has really ended, then take the single-instance lock -
/// retried, so a slow-closing old launcher can't make this one quit.
fn after_update(updater: &Updater, pid: u32, message: &str) -> Option<Guard> {
    let hop = updater.install.as_ref().and_then(|i| i.hop.clone()).unwrap_or_else(|| "null".into());
    updater.log(&format!(
        "[start] {} started after an update (hop {hop}), waiting for the old launcher (pid {pid})",
        updater.env.app_version
    ));
    let start = Instant::now();
    while alive(pid) && start.elapsed() < Duration::from_secs(30) {
        std::thread::sleep(Duration::from_millis(100));
    }
    if alive(pid) {
        updater.log("[start] old launcher still running after 30 s (timeout)");
    }
    updater.log(&format!("[start] old launcher gone after {} ms", start.elapsed().as_millis()));
    let mut got = None;
    for _ in 0..40 {
        got = single_instance::acquire(&updater.env.app_dir(), message);
        if got.is_some() {
            break;
        }
        std::thread::sleep(Duration::from_millis(250));
    }
    updater.log(&format!("[start] single-instance lock {}", if got.is_some() { "taken" } else { "still held - starting anyway" }));
    got
}

/// Call first thing in `main`, before any window. `args` without the program name.
pub fn run(env: EnvRef, server: Arc<dyn Server>, args: &[String], install: Option<Install>) -> Startup {
    flags::read_args(args);
    let updater = Arc::new(Updater::new(env.clone(), install.or_else(|| app_update::detect_install(args)), server));
    // `--engine=java|native|auto`: the player's own choice of launcher engine (docs/rust-launcher-switch.md)
    engine::apply_args(&env.app_dir(), args);
    // started by the Java launcher's hop, but Java is what the player (or the server) wants: go back to it
    if let Some(back) = engine::hand_back(&env.app_dir(), args) {
        if engine::perform(&back) {
            return Startup::Exit;
        }
    }
    // a newer launcher unpacked by the installer-free update: that one runs instead
    if app_update::hop(&updater, args) {
        return Startup::Exit;
    }
    log::install(&env.app_dir().join("logs"), &env.app_version);
    let safe_graphics = native_crash::scan(&env);
    native_crash::install_handler(&env.app_dir().join("logs"), &env.app_version);
    let cli = parse_args(args);
    let message = instance_message(&cli);
    let instance_lock = match cli.after_update {
        Some(pid) => after_update(&updater, pid, &message),
        None if flags::get("velo.launcherTour").is_some() => None,
        None => match single_instance::acquire(&env.app_dir(), &message) {
            Some(lock) => Some(lock),
            None => {
                log::info("Launcher already running - brought it to the front instead of starting a second one");
                app_update::already_running(&updater);
                return Startup::Exit;
            }
        },
    };
    // after the lock: a Tester that still had its own profiles moves them into the shared folder, once
    velo_core::data::tester_share::run(&env);
    Startup::Run(Box::new(Started { updater, instance_lock, safe_graphics, cli_launch: cli.launch }))
}

/// `LauncherApp.ensureDefaultProfile`: the first start gets one profile. True: this is the first start.
/// `fabric_api_failed` is told (profile name, why) from the background download.
pub fn ensure_default_profile(
    env: &EnvRef,
    server: &dyn Server,
    fabric_api_failed: impl FnOnce(String, String) + Send + 'static,
) -> bool {
    if flags::get("velo.launcherTour").is_some() || flags::get("velo.launcherDemo").is_some() {
        return false;
    }
    let marker = env.config().join("default-profile-created");
    if marker.exists() {
        return false;
    }
    let created = (|| -> anyhow::Result<()> {
        if velo_core::instance::store::load_all(env).is_empty() {
            let version = velo_core::version::GameVersion::by_id(DEFAULT_VERSION)?;
            let icon = velo_core::instance::Icon {
                kind: Some("BUILTIN".into()),
                value: Some(velo_core::instance::builtin_icons::DEFAULT.into()),
                ..Default::default()
            };
            let instance = velo_core::instance::store::create_new(env, "Velo Client", version.id, icon)?;
            let id = instance.id.clone().unwrap_or_default();
            let mods = env.mods_dir(&id);
            crate::game_jars::install_into(env, server, &mods, &version)?;
            let (env, name) = (env.clone(), instance.name.clone().unwrap_or_default());
            std::thread::spawn(move || {
                if let Err(e) = velo_core::mods::install_fabric_api(&env, &mods, &version) {
                    fabric_api_failed(name, e.to_string());
                }
            });
            log::info(format!("Created the default profile on {}", version.id));
        }
        std::fs::create_dir_all(env.config())?;
        std::fs::write(&marker, instant_now())?;
        Ok(())
    })();
    match created {
        Ok(()) => true,
        Err(e) => {
            log::warn("Couldn't create the default profile", Some(&e));
            false
        }
    }
}

const DEFAULT_VERSION: &str = "26.2";

/// `Instant.now().toString()`.
fn instant_now() -> String {
    let millis = crate::platform::now_millis();
    let (days, day) = (millis.div_euclid(86_400_000), millis.rem_euclid(86_400_000));
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe + era * 400 + i64::from(m <= 2);
    let seconds = day / 1000;
    format!("{y:04}-{m:02}-{d:02}T{:02}:{:02}:{:02}.{:03}Z", seconds / 3600, seconds / 60 % 60, seconds % 60, day % 1000)
}

/// Eight seconds after the start, in the background: every idle profile gets this launcher's Velo jar. First the last
/// played profile's jar is downloaded when this launcher has none for it (release zips carry no game jars), so Play
/// after an update starts at once. (The Doctor's warm-up that follows in Java belongs to velo-doctor.)
pub fn refresh_profiles_later(env: EnvRef, server: std::sync::Arc<dyn crate::server::Server>) {
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(8));
        if flags::get("velo.launcherTour").is_none() {
            crate::game_jars::prefetch_last_played(&env, server);
            crate::game_jars::refresh_profiles(&env);
        }
    });
}

/// A parsed `--launch` request.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum LaunchRequest {
    /// `key`: profile id or name. `ai`: queue it with [`game::queue_ai_launch`].
    Launch { key: String, ai: Option<AiLaunch> },
    /// An AI asked but AI Access is off; `toast` is shown to the player.
    AiOff { toast: String },
}

pub fn parse_request(request: &str, ai_access: bool, ai_hidden: bool) -> LaunchRequest {
    let (key, rest) = request.split_once('\t').unwrap_or((request, ""));
    let key = key.trim().to_string();
    let flags: Vec<&str> = rest.split_whitespace().collect();
    let mut ai = flags.contains(&"--ai") || flags.contains(&"--hidden");
    let mut port = 0;
    if let Some(i) = flags.iter().position(|f| *f == "--ai-port") {
        // an unreadable port keeps 0 = first free
        if let Some(Ok(p)) = flags.get(i + 1).map(|p| p.parse::<i32>()) {
            port = u16::try_from(p).unwrap_or(0);
            ai = true;
        }
    }
    let hidden = flags.contains(&"--hidden") || (!flags.contains(&"--visible") && ai_hidden);
    if ai && !ai_access {
        log::warn(format!("--launch {key} --ai: AI launches are off (launcher Settings > AI Access)"), None);
        return LaunchRequest::AiOff { toast: format!("An AI tried to start {key} - turn on Settings > AI Access to allow it") };
    }
    LaunchRequest::Launch { key, ai: ai.then_some(AiLaunch { hidden, port }) }
}

/// The profile by id, else by name (case-insensitive).
pub fn find_profile(all: &[Instance], key: &str) -> Option<Instance> {
    let same = |s: &Option<String>| s.as_deref().is_some_and(|s| s.to_lowercase() == key.to_lowercase());
    all.iter().find(|i| same(&i.id)).or_else(|| all.iter().find(|i| same(&i.name))).cloned()
}

/// `launchFromCommandLine`, blocking: waits up to a minute for the sign-in, then returns the profile to launch
/// (its AI launch already queued). Err: the toast to show.
pub fn wait_for_launch(env: &EnvRef, request: &str, signed_in: &dyn Fn() -> bool) -> Result<Option<Instance>, String> {
    let layout = velo_core::paths::Layout::new(&env.root);
    let settings = velo_core::store::load_settings(&layout);
    let (key, ai) = match parse_request(request, settings.ai_access, settings.ai_hidden) {
        LaunchRequest::AiOff { toast } => return Err(toast),
        LaunchRequest::Launch { key, ai } => (key, ai),
    };
    for _ in 0..120 {
        if signed_in() {
            break;
        }
        std::thread::sleep(Duration::from_millis(500));
    }
    let target = find_profile(&velo_core::store::load_instances(&layout), &key);
    let Some(target) = target.clone().filter(|_| signed_in()) else {
        let why = if target.is_none() { "no profile with that id or name" } else { "not signed in" };
        log::warn(format!("--launch {key}: {why}"), None);
        return Ok(None);
    };
    let how = match ai {
        Some(ai) => format!(" for an AI{}", if ai.hidden { " (hidden)" } else { "" }),
        None => String::new(),
    };
    log::info(format!("--launch: starting {}{how}", target.name.as_deref().unwrap_or("null")));
    if let (Some(ai), Some(id)) = (ai, target.id.as_deref()) {
        game::queue_ai_launch(id, ai);
    }
    Ok(Some(target))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn args(list: &[&str]) -> Vec<String> {
        list.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn command_line_like_java() {
        let cli = parse_args(&args(&["--launch", "My Profile", "--ai", "--hidden", "--ai-port", "25630", "--visible"]));
        assert_eq!(cli.launch.as_deref(), Some("My Profile\t--ai --hidden --ai-port 25630 --visible"));
        assert_eq!(instance_message(&cli), "launch My Profile\t--ai --hidden --ai-port 25630 --visible");
        // a trailing --launch has no value; Java ignores it
        assert_eq!(parse_args(&args(&["--launch"])), CliArgs::default());
        assert_eq!(instance_message(&CliArgs::default()), "show");
        assert_eq!(parse_args(&args(&["--after-update", " 4242 "])).after_update, Some(4242));
        assert_eq!(parse_args(&args(&["--after-update", "x"])).after_update, None);
        assert_eq!(parse_args(&args(&["--after-update", "-5"])).after_update, None);
        // the last one wins, as in Java's loop
        assert_eq!(parse_args(&args(&["--after-update", "1", "--after-update", "2"])).after_update, Some(2));
    }

    #[test]
    fn launch_requests() {
        let r = |s: &str, access: bool, hidden: bool| parse_request(s, access, hidden);
        assert_eq!(r("abc\t", false, false), LaunchRequest::Launch { key: "abc".into(), ai: None });
        assert_eq!(r("abc\t--ai", true, false), LaunchRequest::Launch { key: "abc".into(), ai: Some(AiLaunch { hidden: false, port: 0 }) });
        assert_eq!(r("abc\t--ai", true, true), LaunchRequest::Launch { key: "abc".into(), ai: Some(AiLaunch { hidden: true, port: 0 }) });
        assert_eq!(r("abc\t--ai --visible", true, true), LaunchRequest::Launch { key: "abc".into(), ai: Some(AiLaunch { hidden: false, port: 0 }) });
        assert_eq!(r("abc\t--hidden", true, false), LaunchRequest::Launch { key: "abc".into(), ai: Some(AiLaunch { hidden: true, port: 0 }) });
        assert_eq!(r("abc\t--ai-port 25640", true, false), LaunchRequest::Launch { key: "abc".into(), ai: Some(AiLaunch { hidden: false, port: 25640 }) });
        assert_eq!(r("abc\t--ai-port nope", true, false), LaunchRequest::Launch { key: "abc".into(), ai: None });
        assert!(matches!(r("abc\t--ai", false, false), LaunchRequest::AiOff { toast } if toast == "An AI tried to start abc - turn on Settings > AI Access to allow it"));
    }

    #[test]
    fn profile_by_id_then_name() {
        let make = |id: &str, name: &str| Instance { id: Some(id.into()), name: Some(name.into()), ..Default::default() };
        let all = [make("a1", "Alpha"), make("b2", "A1")];
        assert_eq!(find_profile(&all, "A1").unwrap().id.as_deref(), Some("a1")); // the id wins over a name
        assert_eq!(find_profile(&all, "alpha").unwrap().id.as_deref(), Some("a1"));
        assert!(find_profile(&all, "none").is_none());
    }
}

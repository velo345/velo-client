//! Rust mode (experimental, not in the Java launcher): Minecraft 26.4 in the native client velo-engine instead of Java.
//!
//! The hand-over (protocol 1): the engine gets `--launcherSession stdin` and one JSON line
//! `{"username","uuid","accessToken"}` on stdin, never a token as an argument or variable. Once its window shows a
//! frame it prints [`READY`]. An engine without the protocol string in its binary is never started, and any start
//! that doesn't reach [`READY`] is ended, so the caller can start Java.

use crate::game::{self, LaunchResult};
use crate::instant_play::Account;
use crate::process::GameProcess;
use crate::{flags, log};
use anyhow::{bail, Context, Result};
use std::collections::HashSet;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::launch::Listener;
use velo_core::settings::Settings;

pub const PROTOCOL: &str = "velo-engine-launcher-protocol-1";
/// The engine's line once it is up.
pub const READY: &str = "velo-engine-launcher-protocol-1 ready";
pub const VERSIONS: [&str; 2] = ["26.4", "26.4.1"];
/// The first start bakes the game's data before the first frame.
const READY_LIMIT: Duration = Duration::from_secs(90);
/// Kept beside the Java-only settings, so the settings file stays the Java launcher's.
const SETTING: &str = "rustMode";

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
    let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root));
    enabled(&settings).then(|| binary(env)).flatten()
}

/// The next start of this profile is Java.
pub fn skip_once(instance_id: &str) {
    SKIP.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashSet::new).insert(instance_id.into());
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
    for file in ["options.txt", "servers.dat"] {
        let (from, to) = (game_dir.join(file), dir.join(file));
        if from.is_file() && !to.exists() {
            std::fs::copy(from, to)?;
        }
    }
    Ok(dir)
}

/// Starts the engine and waits until it is up.
pub fn start(env: &Env, binary: &Path, instance: &Instance, account: &Account, listener: &dyn Listener, quick_play: Option<&str>) -> Result<LaunchResult> {
    start_within(env, binary, instance, account, listener, quick_play, READY_LIMIT)
}

fn start_within(
    env: &Env,
    binary: &Path,
    instance: &Instance,
    account: &Account,
    listener: &dyn Listener,
    quick_play: Option<&str>,
    limit: Duration,
) -> Result<LaunchResult> {
    let id = instance.id.as_deref().context("profile without id")?;
    if !speaks_protocol(binary)? {
        bail!("this velo-engine build can't take the launcher's sign-in yet");
    }
    let version = instance.mc_version.as_deref().context("profile without version")?;
    let client_jar = env.client_jar(version);
    if !client_jar.is_file() {
        bail!("Minecraft {version} isn't downloaded yet");
    }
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
    command.arg("--gameDir").arg(engine_dir(&game_dir)?);
    command.arg("--clientJar").arg(client_jar);
    command.arg("--assetsDir").arg(env.assets_root());
    // Stop button: the launcher writes this file
    let close_request = env.instance_dir(id).join("velo").join("close-request");
    // one left over from the last Stop must not close this start
    let _ = std::fs::remove_file(&close_request);
    command.arg("--closeRequest").arg(close_request);
    if let Some(address) = quick_play {
        command.args(["--quickPlayMultiplayer", address]);
    }
    command.current_dir(&game_dir).stdin(std::process::Stdio::piped()).stderr(log_out.try_clone()?).stdout(log_out);
    let mut child = command.spawn().context("starting velo-engine")?;

    let session = serde_json::json!({
        "username": account.session.username,
        "uuid": account.session.uuid,
        "accessToken": account.session.access_token,
    });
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
    let deadline = Instant::now() + limit;
    let mut read = 0;
    loop {
        velo_core::launch::go_on(listener)?;
        let alive = result.process.is_alive();
        if alive && game::wait_for_line(result, &[READY], &mut read, Duration::from_millis(500)) {
            return Ok(());
        }
        if !alive {
            bail!("velo-engine ended while starting (exit {})", result.process.wait());
        }
        if Instant::now() >= deadline {
            bail!("velo-engine didn't come up in {} s", limit.as_secs());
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
        let jar = env.client_jar(VERSIONS[0]);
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
        let result = start_within(&env, &binary, &instance, &account, &Silent, Some("example.org"), Duration::from_secs(3));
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
        let result = start_within(&env, &binary, &instance, &account, &Silent, None, Duration::from_secs(3)).unwrap();
        assert!(!request.exists());
        result.process.destroy_forcibly();
    }

    #[test]
    fn the_profiles_own_jar_is_passed() {
        let (_home, env, binary, mut instance, account) = setup(&format!("printf '%s\\n' \"$@\" > args; echo '{READY}'; sleep 5"));
        instance.mc_version = Some("26.4.1".into());
        let jar = env.client_jar("26.4.1");
        std::fs::create_dir_all(jar.parent().unwrap()).unwrap();
        std::fs::write(&jar, "").unwrap();
        let result = start_within(&env, &binary, &instance, &account, &Silent, None, Duration::from_secs(3)).unwrap();
        let args = std::fs::read_to_string(velo_core::instance::paths::game_dir(&env, "p").join("args")).unwrap();
        assert!(args.contains(&format!("--clientJar\n{}\n", jar.display())));
        result.process.destroy_forcibly();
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

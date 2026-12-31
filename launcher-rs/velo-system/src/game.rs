//! The rest of `launch/GameLauncher` around velo-core's prepare/start: Instant Play, the Addons sync, phase
//! timing, AI launches, the Windows GPU preference and process boost. The UI must launch through
//! [`Games::launch`], not velo-core directly.

use crate::instant_play::{Account, InstantPlay};
use crate::process::GameProcess;
use crate::server::Server;
use crate::{flags, log, plus_addons, running, rust_mode, windows};
use anyhow::{Context, Result};
use std::collections::HashMap;
use std::io::{Read, Seek, SeekFrom};
use std::net::TcpListener;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use velo_core::env::EnvRef;
use velo_core::instance::Instance;
use velo_core::launch::{self, Listener, Options};
use velo_core::version::GameVersion;

pub const AI_PORT: u16 = 25620;

#[derive(Clone)]
pub struct LaunchResult {
    pub process: Arc<GameProcess>,
    pub log_file: PathBuf,
    pub run_id: String,
    /// velo-engine instead of Java (`rust_mode`).
    pub engine: bool,
    /// Rust mode was asked for and didn't start: this is Java.
    pub engine_failed: bool,
}

/// An AI start: open the local API (on `port`, 0 = the first free one from 25620) and maybe hide the window.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct AiLaunch {
    pub hidden: bool,
    pub port: u16,
}

static PENDING_AI: Mutex<Option<HashMap<String, AiLaunch>>> = Mutex::new(None);

fn pending() -> std::sync::MutexGuard<'static, Option<HashMap<String, AiLaunch>>> {
    PENDING_AI.lock().unwrap_or_else(|e| e.into_inner())
}

/// The next launch of this profile is an AI launch (used once).
pub fn queue_ai_launch(instance_id: &str, ai: AiLaunch) {
    pending().get_or_insert_with(HashMap::new).insert(instance_id.into(), ai);
}

pub fn ai_pending(instance_id: &str) -> bool {
    pending().as_ref().is_some_and(|m| m.contains_key(instance_id))
}

/// A second AI copy can't share the first one's port.
pub fn free_port(from: u16) -> u16 {
    (from..from.saturating_add(40)).find(|port| TcpListener::bind(("127.0.0.1", *port)).is_ok()).unwrap_or(from)
}

/// The AI API token (made once, kept in the launcher's settings). Never log it.
pub fn ai_token(env: &EnvRef) -> Result<String> {
    static LOCK: Mutex<()> = Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let layout = velo_core::paths::Layout::new(&env.root);
    let mut settings = velo_core::store::load_settings(&layout);
    if settings.ai_token.len() < 32 {
        let mut bytes = [0u8; 24];
        getrandom::fill(&mut bytes).map_err(|e| anyhow::anyhow!("no random numbers: {e}"))?;
        settings.ai_token = bytes.iter().map(|b| format!("{b:02x}")).collect();
        velo_core::store::save_settings(&layout, &settings)?;
    }
    Ok(settings.ai_token)
}

/// `ai-launch.json`: where the AI finds the API of the copy it just started.
pub fn write_ai_launch(env: &EnvRef, instance: &Instance, port: u16, hidden: bool) {
    let written = (|| -> Result<()> {
        let o = serde_json::json!({
            "profile": instance.name,
            "profileId": instance.id,
            "url": format!("http://127.0.0.1:{port}"),
            "port": port,
            "hidden": hidden,
            "startedAt": crate::platform::now_millis(),
        });
        // Gson leaves absent values out
        let mut o = o;
        if let Some(map) = o.as_object_mut() {
            map.retain(|_, v| !v.is_null());
        }
        let file = env.root.join("ai-launch.json");
        let tmp = env.root.join("ai-launch.json.tmp");
        std::fs::write(&tmp, o.to_string())?;
        std::fs::rename(&tmp, file)?;
        Ok(())
    })();
    if let Err(e) = written {
        log::warn("Couldn't write ai-launch.json", Some(&e));
    }
}

/// Every system can start the game hidden.
pub fn hidden_display_available() -> bool {
    true
}

/// Every phase of a launch with its time in launcher.log.
struct Timed<'a> {
    inner: &'a dyn Listener,
    phase: Mutex<(String, Instant)>,
}

impl Listener for Timed<'_> {
    fn phase(&self, phase: &str) {
        let mut current = self.phase.lock().unwrap_or_else(|e| e.into_inner());
        log::info(format!("[launch] {} took {} ms", current.0, current.1.elapsed().as_millis()));
        *current = (phase.to_string(), Instant::now());
        self.inner.phase(phase);
    }

    fn progress(&self, fraction: f64) {
        self.inner.progress(fraction);
    }

    fn bytes(&self, done: u64, total: u64) {
        self.inner.bytes(done, total);
    }

    fn cancelled(&self) -> bool {
        self.inner.cancelled()
    }
}

fn extra(flag: &str) -> Vec<String> {
    flags::get(flag).filter(|v| !v.trim().is_empty()).map(|v| v.split('|').map(str::to_string).collect()).unwrap_or_default()
}

/// Lines a game's log shows around the moment its window appears.
const WINDOW_MARKERS: [&str; 7] =
    [crate::rust_mode::READY, "Backend library:", "LWJGL Version:", "Created: ", "Sound engine started", "OpenAL initialized", "Reloading ResourceManager"];

/// `LauncherApp.minimizeWhenGameWindowOpens` without the window: blocks until the game's window is about to be
/// up (at most 150 s). True: still running - minimize the launcher now.
pub fn wait_for_game_window(result: &LaunchResult) -> bool {
    if !wait_for_line(result, &WINDOW_MARKERS, &mut 0, Duration::from_secs(150)) {
        return false;
    }
    std::thread::sleep(Duration::from_millis(700)); // the window maps a moment after the line
    result.process.is_alive()
}

/// Blocks until the running game logs one of `markers` (at most `limit`; false then, and when the game ended). `read` is
/// how much of the log was looked at already.
pub fn wait_for_line(result: &LaunchResult, markers: &[&str], read: &mut u64, limit: Duration) -> bool {
    let deadline = Instant::now() + limit;
    while Instant::now() < deadline && result.process.is_alive() {
        let size = std::fs::metadata(&result.log_file).map_or(0, |m| m.len());
        if size > *read {
            // a marker may be cut in two by the last look
            let from = read.saturating_sub(64);
            let chunk = (|| -> std::io::Result<Vec<u8>> {
                let mut file = std::fs::File::open(&result.log_file)?;
                file.seek(SeekFrom::Start(from))?;
                let mut chunk = Vec::new();
                file.take((size - from).min(4 * 1024 * 1024)).read_to_end(&mut chunk)?;
                Ok(chunk)
            })();
            // an unreadable log: nothing to wait for
            let Ok(chunk) = chunk else {
                return false;
            };
            *read = from + chunk.len() as u64;
            let text = String::from_utf8_lossy(&chunk);
            if markers.iter().any(|m| text.contains(m)) {
                return true;
            }
        }
        std::thread::sleep(Duration::from_millis(400));
    }
    false
}

pub struct Games {
    pub env: EnvRef,
    pub server: Arc<dyn Server>,
    pub instant_play: Arc<InstantPlay>,
}

impl Games {
    /// Builds the launcher's [`InstantPlay`] too.
    pub fn new(env: EnvRef, server: Arc<dyn Server>) -> Arc<Games> {
        let (park_env, park_server) = (env.clone(), server.clone());
        let instant_play = InstantPlay::new(
            env.clone(),
            Box::new(move |instance, account| start(&park_env, park_server.as_ref(), instance, account, &launch::Silent, None, true)),
        );
        instant_play.make_global();
        Arc::new(Games { env, server, instant_play })
    }

    /// `GameLauncher.launch`: shows the waiting game when it fits, else starts one.
    pub fn launch(&self, instance: &Instance, account: &Account, listener: &dyn Listener, quick_play: Option<&str>) -> Result<LaunchResult> {
        // release launchers carry no game jars: the first Play of a version downloads its Velo jar (with progress)
        if let (Some(id), Some(mc)) = (instance.id.as_deref(), instance.mc_version.as_deref()) {
            let version = GameVersion::by_id(mc)?;
            if velo_core::mods::needs_download(&self.env, version.id) {
                let updater = crate::update_service::Updater::new(self.env.clone(), None, self.server.clone());
                crate::game_jars::fetch_for_play(&updater, self.server.as_ref(), &self.env.mods_dir(id), &version, listener)?;
            }
        }
        launch::go_on(listener)?;
        self.instant_play.play_starting(); // no second, hidden game while this one is on its way
        let id = instance.id.as_deref().unwrap_or("");
        let mut engine_failed = false;
        let skip = rust_mode::take_skip(id);
        if let Some(engine) = rust_mode::wanted(&self.env, instance).filter(|_| !skip && !ai_pending(id) && !rust_mode::needs_java(&self.env, instance)) {
            self.instant_play.release(id);
            match rust_mode::start(&self.env, &engine, instance, account, listener, quick_play) {
                Ok(result) => {
                    self.instant_play.play_started();
                    return Ok(result);
                }
                Err(e) => {
                    if listener.cancelled() {
                        self.instant_play.play_started();
                        return Err(e);
                    }
                    log::warn("Rust mode didn't start - starting Java", Some(&e));
                    engine_failed = true;
                }
            }
        }
        let result = match self.instant_play.adopt(instance, account, quick_play, ai_pending(id)) {
            Some(adopted) => {
                listener.phase("Starting Minecraft...");
                crate::session::shown(&self.env, id, &adopted.run_id);
                Ok(adopted)
            }
            None => start(&self.env, self.server.as_ref(), instance, account, listener, quick_play, false),
        };
        self.instant_play.play_started();
        result.map(|r| LaunchResult { engine_failed, ..r })
    }

    /// What a Play does before the Doctor check: the Velo jars are refreshed. A failure is logged and the launch
    /// goes on. The waiting game is only ended when its jar really gets replaced (Java ends it on every Play, so
    /// Instant Play never showed it from the Play button).
    pub fn prepare_play(&self, instance: &Instance) {
        let (Some(id), Some(mc)) = (instance.id.as_deref(), instance.mc_version.as_deref()) else {
            return;
        };
        let mods_dir = self.env.mods_dir(id);
        let installed = GameVersion::by_id(mc).and_then(|version| {
            // its jar is downloaded by the launch that follows: a waiting game has the old one
            if velo_core::mods::needs_download(&self.env, version.id) || !crate::game_jars::is_current(&self.env, &mods_dir, &version) {
                self.instant_play.release(id);
            }
            crate::game_jars::install_into(&self.env, self.server.as_ref(), &mods_dir, &version)
        });
        if let Err(e) = installed {
            log::warn("Couldn't refresh the Velo jars - launching anyway", Some(&e));
        }
    }

    /// Puts a started game into the running list.
    pub fn register(&self, instance: Instance, result: &LaunchResult, quick_play: Option<&str>) -> Arc<running::RunningInstance> {
        running::register(
            self.env.clone(),
            self.server.clone(),
            instance,
            result.process.clone(),
            result.log_file.clone(),
            quick_play.map(str::to_string),
        )
    }
}

fn start(
    env: &EnvRef,
    server: &dyn Server,
    instance: &Instance,
    account: &Account,
    listener: &dyn Listener,
    quick_play: Option<&str>,
    parked: bool,
) -> Result<LaunchResult> {
    let id = instance.id.clone().context("profile without id")?;
    let version = GameVersion::by_id(instance.mc_version.as_deref().context("profile without version")?)?;
    let timed = Timed { inner: listener, phase: Mutex::new(("start".into(), Instant::now())) };
    // alive only: the Java start after a failed velo-engine comes before the dead run is dropped from the list
    let already_running = running::running().iter().any(|r| r.is_alive() && r.instance.id.as_deref() == Some(id.as_str()));
    if !already_running && velo_core::mods::current_jar(env, version.id)?.is_some() {
        plus_addons::sync(env, server, &env.mods_dir(&id), &version);
    }
    // AI flags only for a launch an AI asked for: a normal Play never gets them
    let queued = if parked { None } else { pending().as_ref().and_then(|m| m.get(&id).copied()) };
    let ai = queued.map(|a| launch::AiLaunch {
        hidden: a.hidden,
        port: a.port,
        resolved_port: free_port(if a.port > 0 { a.port } else { AI_PORT }),
    });
    let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root));
    let options = Options {
        quick_play,
        parked,
        ai,
        ai_token: match ai {
            Some(_) => ai_token(env)?,
            None => String::new(),
        },
        already_running,
        other_games: running::running().iter().filter(|r| r.is_alive()).count(),
        extra_jvm: extra("velo.gameJvmArgs"),
        extra_game: extra("velo.gameArgs"),
    };
    let command = launch::prepare(env, instance, &account.session, &settings, &options, &timed)?;
    windows::prefer_high_performance(&command.program);
    if let Some(ai) = ai {
        if let Some(map) = pending().as_mut() {
            map.remove(&id);
        }
        write_ai_launch(env, instance, ai.resolved_port, ai.hidden);
    }
    launch::go_on(listener)?;
    let process = GameProcess::adopt(launch::start(&command)?);
    crate::session::started(env, &id, &command, instance.extra_jvm_args.as_deref().unwrap_or(""), process.pid(), parked);
    // Windows: the game counts as the foreground job from its first millisecond
    let boosted = if parked {
        windows::apply(process.pid(), windows::Mode::Parked)
    } else {
        windows::for_playing(process.pid(), false, settings.process_boost)
    };
    if !boosted.is_empty() {
        log::info(format!("Game process boosted: {boosted}"));
    }
    Ok(LaunchResult { process, log_file: command.log_file, run_id: command.run_id, engine: false, engine_failed: false })
}

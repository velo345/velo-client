//! `launch/InstantPlay`: the last played profile's game waits hidden at its title screen; Play only shows it.

use crate::game::LaunchResult;
use crate::memory_guard::mem_info_mb;
use crate::process::GameProcess;
use crate::{flags, log, platform, running, windows};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;
use velo_core::env::EnvRef;
use velo_core::instance::Instance;
use velo_core::settings::{GcMode, MemoryMode, Settings};
use velo_core::version::GameVersion;

const VERSIONS: [&str; 6] = ["1.21.1", "1.21.4", "1.21.10", "1.21.11", "26.1", "26.2"];
/// What a parked game holds at its title screen (a little over 1.5 GB).
const PARKED_ESTIMATE_MB: i64 = 1536;
const RETRY_AFTER_DEATH_MS: i64 = 10 * 60_000;
/// After this long a changed options.txt is somebody else's change, not the game settling.
pub const OPTIONS_SETTLE_MS: i64 = 3 * 60_000;

/// The signed-in account (`auth/MinecraftSession`), as far as a launch needs it.
#[derive(Clone, Debug)]
pub struct Account {
    pub session: velo_core::launch::Session,
    /// `MinecraftSession.tooShortForGame()`: under 6 hours left on the token.
    pub too_short_for_game: bool,
}

/// Starts a hidden game (`GameLauncher.launchParked`).
pub type Parker = Box<dyn Fn(&Instance, &Account) -> anyhow::Result<LaunchResult> + Send + Sync>;
/// (total MB, free MB) of this PC, None if it can't be read.
pub type Memory = Box<dyn Fn() -> Option<(i64, i64)> + Send + Sync>;

#[derive(Clone)]
struct Parked {
    instance: Instance,
    account: Account,
    process: Arc<GameProcess>,
    log_file: PathBuf,
    run_id: String,
    signal: PathBuf,
    /// What the game was started with: launcher settings and the mods (see `fingerprint_of`).
    fingerprint: String,
    started_at: i64,
    /// The options.txt it was started with: a game writes it itself while it starts (see `matches`).
    options: Arc<Mutex<String>>,
}

#[derive(Default)]
struct State {
    parked: Option<Parked>,
    parking: bool,
    died_at: i64,
    /// Plays being prepared right now: a second game beside one is never right.
    plays_starting: u32,
    play_quiet_until: i64,
    /// Moves with every Play, so a game that was being prepared meanwhile is thrown away.
    play_count: u64,
    busy_until: i64,
    stale_ticks: u32,
    last_blocker: Option<String>,
}

pub struct InstantPlay {
    env: EnvRef,
    parker: Parker,
    pub memory: Memory,
    state: Mutex<State>,
    watching: AtomicBool,
}

static GLOBAL: OnceLock<Arc<InstantPlay>> = OnceLock::new();

/// Ends the waiting game if it is this profile's: its files are about to change. A new one starts by itself.
pub fn release(instance_id: &str) {
    if let Some(instant) = GLOBAL.get() {
        instant.release(instance_id);
    }
}

/// Ends the waiting game, if any (launcher closing).
pub fn shutdown() {
    if let Some(instant) = GLOBAL.get() {
        instant.shutdown();
    }
}

fn system_memory() -> Option<(i64, i64)> {
    #[cfg(target_os = "linux")]
    {
        // MemAvailable: file cache is not "used"
        let text = std::fs::read_to_string("/proc/meminfo").ok()?;
        Some((mem_info_mb(&text, "MemTotal:")?, mem_info_mb(&text, "MemAvailable:").or_else(|| mem_info_mb(&text, "MemFree:"))?))
    }
    #[cfg(not(target_os = "linux"))]
    {
        let mut system = sysinfo::System::new();
        system.refresh_memory();
        let total = (system.total_memory() >> 20) as i64;
        let _ = mem_info_mb;
        (total > 0).then(|| (total, (system.free_memory() >> 20) as i64))
    }
}

pub fn supported(instance: &Instance) -> bool {
    instance
        .mc_version
        .as_deref()
        .and_then(|mc| GameVersion::by_id(mc).ok())
        .is_some_and(|v| !v.ornithe && VERSIONS.contains(&v.id))
}

impl InstantPlay {
    pub fn new(env: EnvRef, parker: Parker) -> Arc<InstantPlay> {
        Arc::new(InstantPlay {
            env,
            parker,
            memory: Box::new(system_memory),
            state: Mutex::new(State::default()),
            watching: AtomicBool::new(false),
        })
    }

    /// Makes this the launcher's instance (the one [`release`] and [`shutdown`] act on).
    pub fn make_global(self: &Arc<Self>) {
        let _ = GLOBAL.set(self.clone());
    }

    fn state(&self) -> std::sync::MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(|e| e.into_inner())
    }

    fn settings(&self) -> Settings {
        velo_core::store::load_settings(&velo_core::paths::Layout::new(&self.env.root))
    }

    pub fn enabled(&self) -> bool {
        self.settings().instant_play && !flags::is_true("velo.noInstantPlay")
    }

    /// Why this profile can't have a waiting game, or None when it can (`InstantPlay.unsupportedReason`).
    pub fn unsupported_reason(&self, instance: &Instance) -> Option<String> {
        let mc = instance.mc_version.as_deref().unwrap_or("null");
        let Ok(version) = GameVersion::by_id(mc) else {
            return Some("its Minecraft version is unknown".into());
        };
        if version.ornithe || !VERSIONS.contains(&version.id) {
            return Some(format!("Minecraft {} can't run as a waiting game", version.id));
        }
        if crate::rust_mode::wanted(&self.env, instance).is_some() && !crate::rust_mode::needs_java(&self.env, instance) {
            return Some("Rust mode is on for it".into());
        }
        // A VulkanMod jar the player put in replaces the window code the hidden window hooks into: the game would open its
        // window right away. Vulkan itself is fine - Velo's own renderer (1.21.11) and the game's (26.2+) build the window
        // hidden. A VulkanMod jar this launcher installed earlier doesn't count: it goes when the game starts.
        let id = instance.id.as_deref().unwrap_or("");
        self.has_vulkan_mod_jar(id).then(|| "it runs VulkanMod, whose window can't be hidden".to_string())
    }

    fn has_vulkan_mod_jar(&self, id: &str) -> bool {
        let ours = velo_core::mods::launcher_vulkan_mod(&self.env, id);
        std::fs::read_dir(self.env.mods_dir(id)).into_iter().flatten().flatten().any(|e| {
            let file = e.file_name().to_string_lossy().into_owned();
            let name = file.to_lowercase();
            name.starts_with("vulkanmod") && name.ends_with(".jar") && ours.as_deref() != Some(file.as_str())
        })
    }

    /// Gate only (gate/system `ip`): the state right after a successful `park` - a stand-in process as the game, started
    /// `age_ms` ago - without going through a launch.
    #[doc(hidden)]
    pub fn gate_park(&self, instance: &Instance, account: &Account, process: Arc<GameProcess>, run_id: &str, age_ms: i64) {
        let entry = Parked {
            signal: self.park_signal(instance.id.as_deref().unwrap_or(""), run_id),
            instance: instance.clone(),
            account: account.clone(),
            process,
            log_file: PathBuf::new(),
            run_id: run_id.to_string(),
            fingerprint: self.fingerprint_of(instance),
            started_at: platform::now_millis() - age_ms,
            options: Arc::new(Mutex::new(self.options_stamp(instance))),
        };
        self.state().parked = Some(entry);
    }

    pub fn has_waiting_game(&self) -> bool {
        self.state().parked.is_some()
    }

    /// The upkeep, started once: every ten seconds the waiting game is compared with what a Play would start now.
    pub fn watch(self: &Arc<Self>, current: impl Fn() -> Option<Account> + Send + 'static) {
        if self.watching.swap(true, Ordering::SeqCst) {
            return;
        }
        let this = self.clone();
        std::thread::Builder::new()
            .name("instant-play-watch-settings".into())
            .spawn(move || loop {
                std::thread::sleep(Duration::from_secs(10));
                if let Err(e) = this.tick(current(), platform::now_millis()) {
                    log::warn("[instant-play] upkeep failed", Some(&e));
                }
            })
            .ok();
    }

    pub fn tick(self: &Arc<Self>, account: Option<Account>, now: i64) -> anyhow::Result<()> {
        if !self.enabled() {
            self.shutdown();
            return Ok(());
        }
        if self.play_busy() || !running::running().is_empty() {
            self.state().busy_until = now + 20_000;
            return Ok(());
        }
        let Some(account) = account else {
            return Ok(());
        };
        if now < self.state().busy_until {
            return Ok(());
        }
        let current = self.state().parked.clone();
        let Some(current) = current else {
            self.state().stale_ticks = 0;
            return self.park(&account);
        };
        let wanted = self.last_played();
        let stale = match &wanted {
            Some(wanted) => {
                self.unsupported_reason(wanted).is_some()
                    || *wanted != current.instance
                    || current.account.session.uuid != account.session.uuid
                    || current.account.session.access_token != account.session.access_token
                    || !self.matches(&current, wanted)
            }
            None => true,
        };
        let ticks = {
            let mut state = self.state();
            state.stale_ticks = if stale { state.stale_ticks + 1 } else { 0 };
            state.stale_ticks
        };
        // two quiet checks in a row: an installation in progress is not a change yet
        if ticks >= 2 {
            let taken = {
                let mut state = self.state();
                state.stale_ticks = 0;
                if state.parked.as_ref().is_some_and(|p| p.run_id == current.run_id) {
                    state.parked.take()
                } else {
                    None
                }
            };
            let Some(taken) = taken else {
                return Ok(());
            };
            log::info("[instant-play] setup changed - restarting the waiting game");
            discard(&taken);
            self.park(&account)?;
        }
        Ok(())
    }

    /// A Play begins (called before the waiting game is looked at).
    pub fn play_starting(&self) {
        let mut state = self.state();
        state.plays_starting += 1;
        state.play_count += 1;
    }

    /// The Play's launch returned or failed; the running game is registered right after, so hold on a moment.
    pub fn play_started(&self) {
        let mut state = self.state();
        state.plays_starting = state.plays_starting.saturating_sub(1);
        state.play_quiet_until = platform::now_millis() + 20_000;
    }

    fn play_busy(&self) -> bool {
        let state = self.state();
        state.plays_starting > 0 || platform::now_millis() < state.play_quiet_until
    }

    /// Starts a hidden game for the profile played last if all conditions hold; returns at once.
    pub fn park_later(self: &Arc<Self>, account: Option<Account>, delay: Duration) {
        let Some(account) = account.filter(|_| self.enabled()) else {
            return;
        };
        let this = self.clone();
        std::thread::Builder::new()
            .name("instant-play-park".into())
            .spawn(move || {
                std::thread::sleep(delay);
                if let Err(e) = this.park(&account) {
                    log::warn("[instant-play] could not start the waiting game", Some(&e));
                }
            })
            .ok();
    }

    pub fn park(self: &Arc<Self>, account: &Account) -> anyhow::Result<()> {
        let Some(instance) = self.last_played() else {
            return Ok(());
        };
        if let Some(unsupported) = self.unsupported_reason(&instance) {
            let mut state = self.state();
            if state.last_blocker.as_deref() != Some(&unsupported) {   // said once, not every ten seconds
                log::info(format!("[instant-play] not starting a waiting game for {}: {unsupported}", instance.name.as_deref().unwrap_or("null")));
                state.last_blocker = Some(unsupported);
            }
            return Ok(());
        }
        if let Some(blocked) = self.blocker(account) {
            // said once per reason, not every ten seconds
            let mut state = self.state();
            if state.last_blocker.as_deref() != Some(&blocked) {
                log::info(format!("[instant-play] not starting a waiting game: {blocked}"));
                state.last_blocker = Some(blocked);
            }
            return Ok(());
        }
        let plays_before = {
            let mut state = self.state();
            state.last_blocker = None;
            if state.parked.is_some() || state.parking {
                return Ok(());
            }
            state.parking = true;
            state.play_count
        };
        let result = self.start_parked(instance, account, plays_before);
        self.state().parking = false;
        result
    }

    fn start_parked(self: &Arc<Self>, instance: Instance, account: &Account, plays_before: u64) -> anyhow::Result<()> {
        let id = instance.id.clone().unwrap_or_default();
        log::info(format!(
            "[instant-play] starting {} ({}) hidden",
            instance.name.as_deref().unwrap_or("null"),
            instance.mc_version.as_deref().unwrap_or("null")
        ));
        let result = (self.parker)(&instance, account)?;
        let fingerprint = self.fingerprint_of(&instance);
        let options = self.options_stamp(&instance);
        let entry = Parked {
            signal: self.park_signal(&id, &result.run_id),
            instance,
            account: account.clone(),
            process: result.process,
            log_file: result.log_file,
            run_id: result.run_id,
            fingerprint,
            started_at: platform::now_millis(),
            options: Arc::new(Mutex::new(options)),
        };
        let overtaken = {
            let mut state = self.state();
            let overtaken = state.play_count != plays_before;
            if !overtaken {
                state.parked = Some(entry.clone());
            }
            overtaken
        };
        if overtaken {
            log::info("[instant-play] Play was pressed meanwhile - closing the waiting game");
            discard(&entry);
            return Ok(());
        }
        let this = self.clone();
        std::thread::Builder::new()
            .name("instant-play-watch".into())
            .spawn(move || {
                let code = entry.process.wait();
                let mut state = this.state();
                if state.parked.as_ref().is_some_and(|p| p.run_id == entry.run_id) {
                    state.parked = None;
                    state.died_at = platform::now_millis();
                    log::info(format!("[instant-play] the waiting game ended by itself (exit {code}) - not retrying for 10 minutes"));
                }
            })
            .ok();
        Ok(())
    }

    /// The file whose existence tells a parked game to show its window.
    pub fn park_signal(&self, instance_id: &str, run_id: &str) -> PathBuf {
        self.env.logs_dir(instance_id).join(format!("park_{run_id}.signal"))
    }

    /// Why a waiting game is not started now.
    pub fn blocker(&self, account: &Account) -> Option<String> {
        let say = |s: &str| Some(s.to_string());
        if account.too_short_for_game {
            return say("the account's token is about to expire");
        }
        if self.settings().ai_access {
            return say("AI Access is on");
        }
        if self.play_busy() {
            return say("a game is starting");
        }
        if !running::running().is_empty() {
            return say("a game is running");
        }
        let died_at = self.state().died_at;
        if died_at != 0 && platform::now_millis() - died_at < RETRY_AFTER_DEATH_MS {
            return say("the last waiting game ended by itself a moment ago");
        }
        let Some((total, free)) = (self.memory)() else {
            return say("memory could not be read");
        };
        memory_blocker(total, free)
    }

    fn last_played(&self) -> Option<Instance> {
        let layout = velo_core::paths::Layout::new(&self.env.root);
        let all = velo_core::store::load_instances(&layout);
        let latest = velo_core::store::load_quick_launch(&layout);
        // Stream.max keeps the first of equal values
        let latest = latest.iter().rev().max_by_key(|e| e.last_launched_epoch_millis)?;
        all.into_iter().find(|i| i.id == latest.instance_id)
    }

    /// Called on every Play: the waiting game after telling it to show its window, or None when the ordinary
    /// launch has to run (a waiting game is then gone: its files may be about to change).
    pub fn adopt(&self, instance: &Instance, account: &Account, quick_play: Option<&str>, ai_pending: bool) -> Option<LaunchResult> {
        let taken = self.state().parked.take()?;
        let same = quick_play.is_none()
            && taken.process.is_alive()
            && taken.instance == *instance
            && taken.account.session.uuid == account.session.uuid
            && taken.account.session.access_token == account.session.access_token
            && !ai_pending
            && self.matches(&taken, instance);
        if same {
            match std::fs::write(&taken.signal, "show") {
                Ok(()) => {
                    // the priority a hidden game waits at is lifted
                    let boosted = windows::for_playing(taken.process.pid(), true, self.settings().process_boost);
                    let boosted = if boosted.is_empty() { boosted } else { format!(", {boosted}") };
                    log::info(format!("[instant-play] showing the waiting game (pid {}{boosted})", taken.process.pid()));
                    return Some(LaunchResult { process: taken.process, log_file: taken.log_file, run_id: taken.run_id, engine: false, engine_failed: false });
                }
                Err(e) => log::warn("[instant-play] could not signal the waiting game", Some(&e)),
            }
        }
        log::info("[instant-play] the waiting game does not match this Play - launching the ordinary way");
        discard(&taken);
        None
    }

    pub fn release(&self, instance_id: &str) {
        let taken = {
            let mut state = self.state();
            if !state.parked.as_ref().is_some_and(|p| p.instance.id.as_deref() == Some(instance_id)) {
                return;
            }
            state.parked.take()
        };
        if let Some(taken) = taken {
            log::info(format!(
                "[instant-play] releasing the waiting game: {} is about to change",
                taken.instance.name.as_deref().unwrap_or("null")
            ));
            discard(&taken);
        }
    }

    pub fn shutdown(&self) {
        let taken = self.state().parked.take();
        if let Some(taken) = taken {
            discard(&taken);
        }
    }

    /// What the waiting game was started with that the launch command does not show: launcher settings and the mods.
    pub fn fingerprint_of(&self, instance: &Instance) -> String {
        let id = instance.id.as_deref().unwrap_or("");
        let settings = self.settings();
        let memory_mode = if settings.memory_mode == MemoryMode::Fixed { "FIXED" } else { "AUTO" };
        let gc = match settings.gc {
            GcMode::Auto => "AUTO",
            GcMode::G1 => "G1",
            GcMode::Zgc => "ZGC",
        };
        let mut out = format!("{memory_mode}:{}:{gc}:{};", settings.fixed_memory_mb, settings.driver_shader_cache);
        let stamp = |p: &std::path::Path| -> Option<(u64, u128)> {
            let meta = std::fs::metadata(p).ok()?;
            let modified = meta.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_millis();
            Some((meta.len(), modified))
        };
        let mut mods: Vec<PathBuf> = std::fs::read_dir(self.env.mods_dir(id)).into_iter().flatten().flatten().map(|e| e.path()).collect();
        mods.sort();
        for p in mods {
            if let (Some(name), Some((size, modified))) = (p.file_name(), stamp(&p)) {
                out.push_str(&format!("{}:{size}:{modified};", name.to_string_lossy()));
            }
        }
        out
    }

    /// The options file as it is now (size and time), "none" without one.
    fn options_stamp(&self, instance: &Instance) -> String {
        let options = self.env.instance_dir(instance.id.as_deref().unwrap_or("")).join("options.txt");
        let stamp = std::fs::metadata(&options).ok().filter(|m| m.is_file()).and_then(|meta| {
            let modified = meta.modified().ok()?.duration_since(std::time::UNIX_EPOCH).ok()?.as_millis();
            Some(format!("{}:{modified}", meta.len()))
        });
        stamp.unwrap_or_else(|| "none".into())
    }

    /// Whether the waiting game is still what a Play would start now. A game writes its own options.txt a few seconds
    /// after it starts (and once more when it has loaded): within the first minutes a changed options file is taken as
    /// the game's own and becomes the new baseline; later it counts.
    fn matches(&self, parked: &Parked, wanted: &Instance) -> bool {
        if parked.fingerprint != self.fingerprint_of(wanted) {
            return false;
        }
        let now = self.options_stamp(wanted);
        let mut baseline = parked.options.lock().unwrap_or_else(|e| e.into_inner());
        if *baseline == now {
            return true;
        }
        if platform::now_millis() - parked.started_at < OPTIONS_SETTLE_MS {
            *baseline = now;
            return true;
        }
        false
    }
}

/// 8 GB PCs and up; what is left must stay above the larger of 2 GB and 15 % of the PC's memory.
pub fn memory_blocker(total_mb: i64, free_mb: i64) -> Option<String> {
    let floor = 2048.max(total_mb * 15 / 100);
    if total_mb < 7500 {
        return Some("less than 8 GB of memory".into());
    }
    if free_mb - PARKED_ESTIMATE_MB < floor {
        return Some(format!("not enough free memory ({free_mb} MB free, {} MB needed)", PARKED_ESTIMATE_MB + floor));
    }
    None
}

fn discard(entry: &Parked) {
    entry.process.destroy();
    if entry.process.wait_timeout(Duration::from_secs(3)).is_none() {
        entry.process.destroy_forcibly();
    }
    let _ = std::fs::remove_file(&entry.signal); // else a stray empty file in logs/
}

/// Java's shutdown hook: SIGTERM, SIGINT and SIGHUP end the waiting game before the launcher goes. (A hard kill
/// is covered by the game's own watchdog.) Call once at start; a normal quit calls [`shutdown`] itself.
pub fn install_exit_hook() {
    #[cfg(unix)]
    {
        use std::sync::atomic::AtomicI32;
        static SIGNAL: AtomicI32 = AtomicI32::new(0);
        extern "C" fn note(signal: libc::c_int) {
            SIGNAL.store(signal, Ordering::SeqCst);
        }
        let handler: extern "C" fn(libc::c_int) = note;
        for signal in [libc::SIGTERM, libc::SIGINT, libc::SIGHUP] {
            // SAFETY: the handler only stores an integer
            unsafe { libc::signal(signal, handler as libc::sighandler_t) };
        }
        std::thread::Builder::new()
            .name("instant-play-shutdown".into())
            .spawn(|| loop {
                std::thread::sleep(Duration::from_millis(100));
                let signal = SIGNAL.load(Ordering::SeqCst);
                if signal != 0 {
                    shutdown();
                    // SAFETY: back to the default action, then the signal again
                    unsafe {
                        libc::signal(signal, libc::SIG_DFL);
                        libc::raise(signal);
                    }
                }
            })
            .ok();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn memory_rules() {
        assert_eq!(memory_blocker(7000, 6000).as_deref(), Some("less than 8 GB of memory"));
        assert_eq!(memory_blocker(16000, 3000).as_deref(), Some("not enough free memory (3000 MB free, 3936 MB needed)"));
        assert_eq!(memory_blocker(16000, 3936), None);
        assert_eq!(memory_blocker(8000, 3584), None); // the floor is 2 GB under 13.7 GB
        assert_eq!(memory_blocker(8000, 3583).as_deref(), Some("not enough free memory (3583 MB free, 3584 MB needed)"));
    }

    #[test]
    fn only_glfw_versions_park() {
        let on = |mc: &str| supported(&Instance { mc_version: Some(mc.into()), ..Default::default() });
        assert!(on("26.2") && on("1.21.1"));
        assert!(!on("26.3") && !on("1.8.9") && !on("1.9.4") && !on("nope"));
        assert!(!supported(&Instance::default()));
    }
}

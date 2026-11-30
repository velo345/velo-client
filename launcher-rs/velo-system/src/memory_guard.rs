//! `instance/MemoryGuard`: on Linux, stop the newest game before the PC freezes for lack of memory.

use crate::process::GameProcess;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::env::EnvRef;
use velo_core::instance::Instance;
use velo_core::settings::Settings;

const TICK_MS: u64 = 500;
const RECOVERY_MS: u64 = 4000;

#[derive(Clone)]
struct Watched {
    instance_name: String,
    process: Arc<GameProcess>,
    order: u64,
}

struct Guard {
    watched: Vec<Watched>,
    running: bool,
    next: u64,
}

static GUARD: Mutex<Guard> = Mutex::new(Guard { watched: Vec::new(), running: false, next: 0 });

/// The dialog to show after a game was stopped.
#[derive(Clone, Debug)]
pub struct Warning {
    pub title: String,
    pub header: String,
    pub content: String,
}

type Handler = Arc<dyn Fn(Warning) + Send + Sync>;

static HANDLER: Mutex<Option<Handler>> = Mutex::new(None);

pub fn on_warning(handler: impl Fn(Warning) + Send + Sync + 'static) {
    *HANDLER.lock().unwrap_or_else(|e| e.into_inner()) = Some(Arc::new(handler));
}

fn guard() -> std::sync::MutexGuard<'static, Guard> {
    GUARD.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn watch(env: EnvRef, instance: &Instance, process: Arc<GameProcess>) {
    if !cfg!(target_os = "linux") {
        return;
    }
    let mut state = guard();
    state.watched.retain(|w| w.process.is_alive());
    state.next += 1;
    let order = state.next;
    state.watched.push(Watched { instance_name: instance.name.clone().unwrap_or_else(|| "null".into()), process: process.clone(), order });
    // older games get a slightly lower OOM priority than the newest one
    for w in &state.watched {
        set_oom_score(w.process.pid(), if w.process.pid() == process.pid() { 950 } else { 850 });
    }
    if !state.running {
        state.running = std::thread::Builder::new().name("velo-memory-guard".into()).spawn(move || run(env)).is_ok();
    }
}

/// Counts the critical looks in a row.
#[derive(Default)]
pub struct Judge {
    strikes: i64,
}

impl Judge {
    /// `available` / `swap_free` in MB, -1 unknown. True: stop the newest game now.
    pub fn tick(&mut self, settings: &Settings, available: i64, swap_free: i64) -> bool {
        let critical = settings.memory_guard
            && available >= 0
            && available < settings.guard_available_mb as i64
            && (swap_free < 0 || swap_free < settings.guard_swap_mb as i64);
        self.strikes = if critical { self.strikes + 1 } else { 0 };
        let needed = ((settings.guard_seconds * 1000.0 / TICK_MS as f64 + 0.5).floor() as i64).max(1);
        if self.strikes >= needed {
            self.strikes = 0;
            return true;
        }
        false
    }
}

pub fn warning(instance_name: &str, available: i64, still_running: usize) -> Warning {
    let others = if still_running > 0 {
        format!(" Your other running game{} kept open.", if still_running > 1 { "s were" } else { " was" })
    } else {
        String::new()
    };
    Warning {
        title: "Game stopped to protect your PC".into(),
        header: "Your PC ran out of memory".into(),
        content: format!(
            "Only {available} MB of RAM was left, so {instance_name} was stopped before your computer could freeze.{others} Close other programs \
             (browser, Discord...) or give this profile less RAM, then start it again. (Settings > Memory guard)"
        ),
    }
}

fn run(env: EnvRef) {
    let mut judge = Judge::default();
    loop {
        let newest = {
            let mut state = guard();
            state.watched.retain(|w| w.process.is_alive());
            match state.watched.iter().max_by_key(|w| w.order) {
                Some(w) => w.clone(),
                None => {
                    state.running = false;
                    return;
                }
            }
        };
        let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root));
        let (available, swap_free) = read_mem_info();
        if judge.tick(&settings, available, swap_free) {
            newest.process.destroy_forcibly();
            let still_running = guard().watched.iter().filter(|w| w.order != newest.order && w.process.is_alive()).count();
            crate::log::warn(format!("Memory guard: stopped {} ({available} MB of RAM left)", newest.instance_name), None);
            if let Some(handler) = HANDLER.lock().unwrap_or_else(|e| e.into_inner()).clone() {
                handler(warning(&newest.instance_name, available, still_running));
            }
            std::thread::sleep(Duration::from_millis(RECOVERY_MS));
            continue;
        }
        std::thread::sleep(Duration::from_millis(TICK_MS));
    }
}

fn set_oom_score(pid: u32, score: i32) {
    // not fatal - the watchdog still applies
    let _ = std::fs::write(format!("/proc/{pid}/oom_score_adj"), score.to_string());
}

/// (MemAvailable, SwapFree) in MB; -1 when unknown.
pub fn read_mem_info() -> (i64, i64) {
    parse_mem_info(&std::fs::read_to_string("/proc/meminfo").unwrap_or_default())
}

pub(crate) fn mem_info_mb(text: &str, key: &str) -> Option<i64> {
    let line = text.lines().find(|l| l.starts_with(key))?;
    line.chars().filter(char::is_ascii_digit).collect::<String>().parse::<i64>().ok().map(|kb| kb / 1024)
}

fn parse_mem_info(text: &str) -> (i64, i64) {
    (mem_info_mb(text, "MemAvailable:").unwrap_or(-1), mem_info_mb(text, "SwapFree:").unwrap_or(-1))
}

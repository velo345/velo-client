//! `instance/RunningInstanceManager`: every game process started from this launcher.

use crate::process::GameProcess;
use crate::server::Server;
use crate::{memory_guard, platform};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use velo_core::env::EnvRef;
use velo_core::instance::Instance;

const CLOSE_GRACE: Duration = Duration::from_secs(15);

/// One live launch.
pub struct RunningInstance {
    pub run_id: String,
    pub instance: Instance,
    pub process: Arc<GameProcess>,
    pub started_at_epoch_millis: i64,
    pub log_file: PathBuf,
    /// "host:port" if this run was started straight into a server.
    pub server_address: Option<String>,
    game_dir: PathBuf,
    stop_requested: AtomicBool,
}

impl RunningInstance {
    pub fn is_alive(&self) -> bool {
        self.process.is_alive()
    }

    /// A non-zero exit after this is deliberate, not a crash.
    pub fn was_stopped(&self) -> bool {
        self.stop_requested.load(Ordering::SeqCst)
    }

    /// Stop button: ask the game to close like its window's X; end the process only if it still runs after 15 s.
    pub fn stop(&self) {
        self.stop_within(CLOSE_GRACE);
    }

    pub fn stop_within(&self, grace: Duration) {
        if self.stop_requested.compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst).is_err() {
            return;
        }
        if !self.request_close() {
            velo_core::graphics::forget_session(&self.game_dir);
            self.process.destroy();
            return;
        }
        let process = self.process.clone();
        let game_dir = self.game_dir.clone();
        std::thread::spawn(move || {
            if process.wait_timeout(grace).is_none() {
                velo_core::graphics::forget_session(&game_dir);
                process.destroy();
            }
        });
    }

    /// Kill button: right away, no saving, the whole process tree.
    pub fn kill(&self) {
        self.stop_requested.store(true, Ordering::SeqCst);
        velo_core::graphics::forget_session(&self.game_dir);
        self.process.kill_descendants();
        self.process.destroy_forcibly();
    }

    /// The Velo mod checks `velo/close-request` every second and shuts down the normal way.
    pub fn request_close(&self) -> bool {
        self.stop_requested.store(true, Ordering::SeqCst);
        let request = self.game_dir.join("velo").join("close-request");
        std::fs::create_dir_all(self.game_dir.join("velo")).and_then(|_| std::fs::write(request, self.process.pid().to_string())).is_ok()
    }
}

type Listener = Arc<dyn Fn() + Send + Sync>;

static RUNNING: Mutex<Vec<Arc<RunningInstance>>> = Mutex::new(Vec::new());
static LISTENERS: Mutex<Vec<Listener>> = Mutex::new(Vec::new());
static PLAY_TIME: Mutex<()> = Mutex::new(());

/// Called (on any thread) whenever the list changes.
pub fn on_change(listener: impl Fn() + Send + Sync + 'static) {
    LISTENERS.lock().unwrap_or_else(|e| e.into_inner()).push(Arc::new(listener));
}

fn changed() {
    for listener in LISTENERS.lock().unwrap_or_else(|e| e.into_inner()).clone() {
        listener();
    }
}

fn list() -> std::sync::MutexGuard<'static, Vec<Arc<RunningInstance>>> {
    RUNNING.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn running() -> Vec<Arc<RunningInstance>> {
    list().clone()
}

pub fn count_running(instance_id: &str) -> usize {
    list().iter().filter(|r| r.instance.id.as_deref() == Some(instance_id)).count()
}

pub fn stop_all() {
    for instance in running() {
        instance.stop();
    }
}

/// Adds a started game: memory guard, play time when it ends, and removal from the list.
pub fn register(
    env: EnvRef,
    server: Arc<dyn Server>,
    instance: Instance,
    process: Arc<GameProcess>,
    log_file: PathBuf,
    server_address: Option<String>,
) -> Arc<RunningInstance> {
    let id = instance.id.clone().unwrap_or_default();
    let entry = Arc::new(RunningInstance {
        run_id: uuid::Uuid::new_v4().to_string(),
        game_dir: env.instance_dir(&id),
        instance,
        process,
        started_at_epoch_millis: platform::now_millis(),
        log_file,
        server_address,
        stop_requested: AtomicBool::new(false),
    });
    list().push(entry.clone());
    changed();
    memory_guard::watch(env.clone(), &entry.instance, entry.process.clone());
    let watched = entry.clone();
    std::thread::Builder::new()
        .name("velo-running".into())
        .spawn(move || {
            watched.process.wait();
            record_play_time(&env, &id, platform::now_millis() - watched.started_at_epoch_millis);
            server.game_ended();
            list().retain(|r| r.run_id != watched.run_id);
            changed();
        })
        .ok();
    entry
}

/// `PlayTimeStore.record` (synchronized, as in Java).
fn record_play_time(env: &EnvRef, profile: &str, millis: i64) {
    let _guard = PLAY_TIME.lock().unwrap_or_else(|e| e.into_inner());
    velo_core::store::record_play_time(&velo_core::paths::Layout::new(&env.root), profile, millis);
}

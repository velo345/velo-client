//! The Velo Client launcher. `main` mirrors `LauncherApp.main` / `start`: the order of a start is
//! velo-system's (see the top of `velo_system::startup`), the window is `app.rs`.

// Windows: a window-less (GUI subsystem) program, so a start from Explorer or the installer's shortcut does not open a
// console next to the launcher (the Java launcher is started through javaw). Debug builds keep theirs for `cargo run`.
#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

/// Like std's, but a closed stderr is no reason to panic (see velo-system).
macro_rules! eprintln {
    ($($arg:tt)*) => {{
        use std::io::Write as _;
        let _ = writeln!(std::io::stderr(), $($arg)*);
    }};
}

#[cfg(feature = "alloc-prof")]
mod alloc_prof;
mod app;
mod data;
mod easter_eggs;
mod gate;
mod gate_b;
mod gate_c;
mod gate_a;
mod gate_dialogs;
mod gate_flow;
mod launch;
mod perf;
mod profiles;
mod res;
mod search;
mod screens;
mod shell;
mod skeleton;
mod voice;
mod widgets;

use std::path::PathBuf;
use std::sync::Arc;
use velo_core::env::{Env, EnvRef};
use velo_net::{Hooks, Net, Props};
use velo_system::startup::{self, Startup};
use velo_system::{app_update, flags};
use velo_ui::prelude::*;

/// `AppVersion.VERSION`: set by the release build; the default is the Java launcher this one was ported from.
pub const VERSION: &str = match option_env!("VELO_LAUNCHER_VERSION") {
    Some(v) => v,
    None => "1.6.1.5",
};

/// `AppVersion.DEV`: the "Velo Client Tester" build.
pub fn dev() -> bool {
    option_env!("VELO_LAUNCHER_DEV").is_some_and(|v| v == "true") || flags::get("velo.dev").is_some_and(|v| v == "true")
}

/// `Platform.runLater` for the networking crate's listeners.
struct UiHooks(std::sync::Mutex<UiHandle>);

impl Hooks for UiHooks {
    fn run_later(&self, job: Box<dyn FnOnce() + Send>) {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |_| job());
    }
}

fn environment(args: &[String]) -> (EnvRef, Option<velo_system::update_service::Install>) {
    let exe = std::env::current_exe().unwrap_or_default();
    // beside the executable; inside a macOS .app: Contents/Resources (app_update::data_dir)
    let beside = app_update::data_dir(velo_system::platform::Os::current(), &exe).unwrap_or_default();
    let install = app_update::detect_install(args);
    let dirs = install.as_ref().and_then(|i| app_update::dirs(i, &exe));
    let resources = flags::get("velo.resources").map(PathBuf::from).unwrap_or_else(|| {
        dirs.as_ref().map(|d| d.resources.clone()).unwrap_or_else(|| beside.join("resources"))
    });
    let java_home = dirs
        .as_ref()
        .map(|d| d.java_home.clone())
        .or_else(|| std::env::var_os("JAVA_HOME").map(PathBuf::from))
        .unwrap_or_else(|| beside.join("runtime"));
    // gate/app: the box compare runs against the reference jar, whose version text is on the Settings page
    let version = flags::get("velo.gateTour").and_then(|_| flags::get("velo.gateVersion")).unwrap_or_else(|| VERSION.to_string());
    (Arc::new(Env::new(version, dev(), resources, java_home)), install)
}

/// Windows and macOS start the launcher without a console, so a window that cannot open would be a silent exit: say why.
#[allow(unused_variables)]
fn fatal_dialog(text: &str) {
    #[cfg(windows)]
    {
        #[link(name = "user32")]
        extern "system" {
            fn MessageBoxW(window: *mut std::ffi::c_void, text: *const u16, caption: *const u16, kind: u32) -> i32;
        }
        let wide = |s: &str| s.encode_utf16().chain(Some(0)).collect::<Vec<u16>>();
        // MB_OK | MB_ICONERROR
        // SAFETY: both strings are zero terminated and outlive the call
        unsafe { MessageBoxW(std::ptr::null_mut(), wide(text).as_ptr(), wide("Velo Client Launcher").as_ptr(), 0x10) };
    }
    #[cfg(target_os = "macos")]
    {
        let script = format!("display dialog \"{}\" buttons {{\"OK\"}} default button 1 with icon stop with title \"Velo Client Launcher\"", text.replace('\\', "\\\\").replace('"', "\\\"").replace('\n', "\" & return & \""));
        let _ = std::process::Command::new("osascript").args(["-e", &script]).status();
    }
}

#[cfg(feature = "alloc-prof")]
#[global_allocator]
static ALLOC_PROF: alloc_prof::Prof = alloc_prof::Prof;

fn main() {
    // the sandbox runner (and the sandbox library's helper starts) is this same program: handled before anything else
    velo_core::sandbox::run_if_asked();
    velo_system::native_memory::tune();
    #[cfg(feature = "alloc-prof")]
    alloc_prof::start();
    let args: Vec<String> = std::env::args().skip(1).collect();
    flags::read_args(&args);
    velo_ui::perf::mark("main");
    #[cfg(target_os = "linux")]
    velo_ui::perf::profiler::start();
    // dev only: pictures and node boxes of the pages without a window (gate/app)
    let gate_out = flags::get("velo.gateTour").map(PathBuf::from);
    if gate_out.is_some() || flags::get("velo.smoke").is_some() {
        std::env::set_var("VELO_UI_HEADLESS", "1");
    }
    // dev builds only (gate/flows): trust the fake internet's certificate authority
    #[cfg(debug_assertions)]
    if let Some(ca) = std::env::var_os("GATE_CA").and_then(|p| std::fs::read(p).ok()) {
        velo_net::http::gate_trust(ca);
    }
    let (env, install) = environment(&args);
    let mut ui = Ui::new();
    let hooks = Arc::new(UiHooks(std::sync::Mutex::new(ui.handle())));
    let net = Arc::new(Net::new(env.clone(), Props::from_args(args.iter().cloned()), hooks));
    let server: Arc<dyn velo_system::server::Server> = net.server();
    if let Some(out) = gate_out {
        // the Java tour skips the single-instance lock and never updates itself; neither does the gate
        let updater = Arc::new(velo_system::update_service::Updater::new(env.clone(), None, server.clone()));
        // the Java side loads its Friends demo before the social thread starts, so it never goes offline
        if flags::get("velo.gateFriends").is_some() {
            gate_b::load_friends_demo(&net);
        }
        let started = app::Boot { env, net, updater, instance_lock: None, safe_graphics: false, cli_launch: None };
        std::process::exit(gate::run(ui, started, &out));
    }
    let started = match startup::run(env.clone(), server, &args, install) {
        Startup::Run(started) => started,
        Startup::Exit => return,
    };
    velo_ui::perf::mark("startup_done");
    if started.safe_graphics {
        // the last run crashed inside the graphics driver: draw on the CPU until the next launcher version
        velo_ui::present::force();
    }
    let boot = app::Boot {
        env,
        net,
        updater: started.updater,
        instance_lock: started.instance_lock,
        safe_graphics: started.safe_graphics,
        cli_launch: started.cli_launch,
    };
    let config = boot.env.config();
    // `Application.stop`: runs once, after the window loop - or inside it when macOS quits the application (Cmd+Q)
    let placement = config.clone();
    velo_ui::app::on_exit(move || {
        app::stop();
        velo_ui::perf::mark("stopped");
        app::save_window_placement(&placement);
        velo_system::instant_play::shutdown();
        velo_ui::perf::mark("instant_play_down");
        app::stop_social();
        velo_ui::perf::mark("social_down");
    });
    let result = velo_ui::app::run(ui, move |ui| {
        app::start(ui, boot);
        // the window opened on a simpler graphics setup than the first choice (old driver, remote desktop, VM): say so once
        widgets::later(ui, 2500.0, |ui| {
            if let Some(note) = velo_ui::app::graphics_fallback() {
                velo_system::log::info(note);
                shell::toasts::show(ui, app::app().content(), "info", "#ffb454", "Velo Client runs in a compatibility graphics mode. Updating your graphics driver gives the best look and speed.");
            }
        });
        // dev only (gate/flows/panic.sh): a handler that panics on the UI thread, N ms after the start
        #[cfg(debug_assertions)]
        if let Some(ms) = flags::get("velo.forcePanic").and_then(|v| v.parse::<f64>().ok()) {
            widgets::later(ui, ms, |_| panic!("forced panic on the UI thread"));
        }
    });
    velo_ui::perf::mark("loop_ended");
    if let Err(e) = result {
        velo_system::log::info(format!("The window could not open: {e}"));
        fatal_dialog(&format!("Velo Client could not open its window.\n\n{e}\n\nVelo Client tried OpenGL 3.3, the graphics driver\u{27}s default OpenGL and OpenGL ES, with and without software renderers, and then drawing on the CPU. Update the graphics driver, then start the launcher again."));
        std::process::exit(1);
    }
    velo_ui::app::run_exit_hook();
    ui = Ui::bare();
    drop(ui);
    velo_ui::perf::mark("ui_dropped");
}

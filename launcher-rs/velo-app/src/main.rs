//! The Velo Client launcher. `main` mirrors `LauncherApp.main` / `start`: the order of a start is
//! velo-system's (see the top of `velo_system::startup`), the window is `app.rs`.

mod app;
mod data;
mod easter_eggs;
mod gate;
mod gate_b;
mod gate_c;
mod gate_a;
mod gate_flow;
mod launch;
mod perf;
mod profiles;
mod res;
mod search;
mod screens;
mod shell;
mod skeleton;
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
    let beside = exe.parent().map(PathBuf::from).unwrap_or_default();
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
    (Arc::new(Env::new(VERSION.to_string(), dev(), resources, java_home)), install)
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    flags::read_args(&args);
    velo_ui::perf::mark("main");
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
    let boot = app::Boot {
        env,
        net,
        updater: started.updater,
        instance_lock: started.instance_lock,
        safe_graphics: started.safe_graphics,
        cli_launch: started.cli_launch,
    };
    let config = boot.env.config();
    let result = velo_ui::app::run(ui, move |ui| {
        app::start(ui, boot);
        // dev only (gate/flows/panic.sh): a handler that panics on the UI thread, N ms after the start
        #[cfg(debug_assertions)]
        if let Some(ms) = flags::get("velo.forcePanic").and_then(|v| v.parse::<f64>().ok()) {
            widgets::later(ui, ms, |_| panic!("forced panic on the UI thread"));
        }
    });
    velo_ui::perf::mark("loop_ended");
    if let Err(e) = result {
        velo_system::log::info(format!("The window could not open: {e}"));
        std::process::exit(1);
    }
    // `Application.stop`
    app::stop();
    app::save_window_placement(&config);
    velo_system::instant_play::shutdown();
    app::stop_social();
    ui = Ui::bare();
    drop(ui);
}

//! Play: `playCurrent`, `launchWithProgress` / `continueLaunch` and `--launch`. The game itself is started by
//! velo-system's `Games`; the checks, the Doctor, server rules and the crash dialog are the screens' dialogs.

use crate::app::{app, App};
use crate::shell::toasts;
use crate::{data, widgets};
use std::rc::Rc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use velo_core::instance::Instance;
use velo_core::download;
use velo_core::launch::Listener;
use velo_net::auth::session::MinecraftSession;
use velo_system::instant_play::Account;
use velo_system::running::RunningInstance;
use velo_system::{game, log, running, rust_mode, session};
use velo_ui::prelude::*;

pub fn account(session: &MinecraftSession) -> Account {
    Account {
        session: velo_core::launch::Session {
            access_token: session.access_token().to_string(),
            uuid: session.uuid.clone(),
            username: session.username.clone(),
        },
        too_short_for_game: session.too_short_for_game(),
    }
}

/// The widgets a launch reports to.
#[derive(Clone, Copy)]
pub struct Widgets {
    pub trigger: NodeId,
    pub progress: NodeId,
    pub status: NodeId,
}

impl Widgets {
    fn busy(self, ui: &mut Ui, on: bool) {
        if ui.exists(self.trigger) {
            ui.set_disable(self.trigger, on);
        }
    }

    fn show(self, ui: &mut Ui, progress: bool, status: bool) {
        if ui.exists(self.progress) {
            ui.set_shown(self.progress, progress);
        }
        if ui.exists(self.status) {
            ui.set_shown(self.status, status);
        }
    }

    fn say(self, ui: &mut Ui, text: &str) {
        if ui.exists(self.status) {
            ui.set_text(self.status, text);
        }
    }
}

/// One press of Play, from the first check until the game is up: what the Play bar shows and what its cancel button ends.
struct Start {
    id: u64,
    cancelled: AtomicBool,
    /// The game once its process runs, and whether its window is there (it is asked to close then, not ended).
    game: Mutex<Option<Arc<RunningInstance>>>,
    window: AtomicBool,
}

impl Start {
    fn new() -> Arc<Start> {
        static NEXT: AtomicU64 = AtomicU64::new(1);
        Arc::new(Start { id: NEXT.fetch_add(1, Ordering::Relaxed), cancelled: AtomicBool::new(false), game: Mutex::new(None), window: AtomicBool::new(false) })
    }

    fn cancelled(&self) -> bool {
        self.cancelled.load(Ordering::SeqCst)
    }

    /// The Play bar turns into this start's progress.
    fn show(self: &Arc<Self>, ui: &mut Ui, instance: &Instance, server: Option<&str>) {
        let Some(bar) = app().launch_bar().filter(|b| !b.owns(self.id)) else { return };
        let icon = match server {
            Some(address) => {
                let view = ui.image_view(None);
                ui.set_fit_width(view, 32.0);
                ui.set_fit_height(view, 32.0);
                ui.set_smooth(view, false);
                widgets::load_favicon(ui, view, &data::parse_host(address), data::parse_port(address));
                view
            }
            None => widgets::instance_icon(ui, instance, 32.0),
        };
        let start = self.clone();
        bar.begin(ui, self.id, icon, data::name_of(instance), Rc::new(move |ui| start.cancel(ui)));
    }

    fn stage(&self, ui: &mut Ui, stage: &str, detail: &str, fraction: Option<f64>) {
        if self.cancelled() {
            return;
        }
        if let Some(bar) = app().launch_bar() {
            bar.stage(ui, self.id, stage, detail, fraction);
        }
    }

    fn finish(&self, ui: &mut Ui) {
        if let Some(bar) = app().launch_bar() {
            bar.finish(ui, self.id);
        }
    }

    fn cancel(&self, ui: &mut Ui) {
        if let Some(bar) = app().launch_bar() {
            bar.cancelling(ui, self.id);
        }
        if !self.cancelled.swap(true, Ordering::SeqCst) {
            log::info("[play] start cancelled by the player".to_string());
            self.end_game();
        }
    }

    fn started(&self, game: Arc<RunningInstance>) {
        *self.game.lock().unwrap_or_else(|e| e.into_inner()) = Some(game);
        // cancelled while the process was being made
        if self.cancelled() {
            self.end_game();
        }
    }

    fn end_game(&self) {
        let game = self.game.lock().unwrap_or_else(|e| e.into_inner()).clone();
        if let Some(game) = game {
            if self.window.load(Ordering::SeqCst) {
                game.stop();
            } else {
                game.kill();
            }
        }
    }
}

/// `launchWithProgress(instance, server, launchBar.playButton(), launchBar.progress(), launchBar.statusLabel())`.
pub fn with_bar(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>) {
    let Some(bar) = app.launch_bar() else { return };
    let widgets = Widgets { trigger: bar.play_button(), progress: bar.progress(), status: bar.status_label() };
    launch(app, ui, instance, server, widgets);
}

pub fn play_current(app: &Rc<App>, ui: &mut Ui, trigger: NodeId, progress: NodeId, status: NodeId) {
    let Some(target) = app.current_target() else {
        app.navigate(ui, "new-profile");
        return;
    };
    if app.session().is_none() {
        app.ask_sign_in(ui, "Sign in to play.");
        return;
    }
    let server = app.home_server_for(&target);
    launch(app, ui, target.instance, server, Widgets { trigger, progress, status });
}

pub fn launch(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, w: Widgets) {
    let id = data::id_of(&instance).to_string();
    let name = data::name_of(&instance).to_string();
    {
        let mut starting = app.starting.borrow_mut();
        if let Some(since) = starting.get(&id) {
            if since.elapsed().as_secs() > 60 {
                log::info(format!("[play] {name}: an old start never finished ({} s) - starting again", since.elapsed().as_secs()));
                starting.remove(&id);
            }
        }
        if starting.contains_key(&id) {
            drop(starting);
            log::info(format!("[play] {name}: already starting - click ignored"));
            toasts::show(ui, app.content(), "info", "#5aa9ff", &format!("{name} is already starting..."));
            return;
        }
        starting.insert(id.clone(), Instant::now());
    }
    let to = server.as_ref().map(|s| format!(" -> {s}")).unwrap_or_default();
    log::info(format!("[play] {name} ({}){to}, {} game(s) running", data::version_of(&instance), running::running().len()));
    crate::screens::home::arcade::dispose(ui);
    velo_ui::ui_sounds::launch();
    if app.env.dev && velo_system::flags::get("velo.dryLaunch").is_some() {
        return dry_launch(app, ui, instance, server, id);
    }
    if let (Some(policy), Some(release)) = (app.required_update(), app.available_update()) {
        app.starting.borrow_mut().remove(&id);
        crate::screens::update_dialog::show(ui, release, Some(policy.message.unwrap_or_default()));
        return;
    }
    // the party follows the leader's launch
    let social = app.net.social.clone();
    let members = social.party().and_then(|p| p.get("members").and_then(|m| m.as_array()).map(Vec::len)).unwrap_or(0);
    if members > 1 && social.is_party_leader() && data::settings(&app.env).party_launch_together {
        let (server, mc) = (server.clone(), data::version_of(&instance).to_string());
        std::thread::spawn(move || {
            social.party_launch(server.as_deref(), &mc);
        });
    }
    app.last_quick_play.borrow_mut().insert(id, server.clone());
    let start = Start::new();
    start.show(ui, &instance, server.as_deref());
    w.busy(ui, true);
    w.say(ui, "Checking your mods...");
    w.show(ui, false, true);
    // an unattended dev launch (velo.autoLaunch) has nobody to answer a check dialog: it waited on one forever
    let (games, updater, tour) = (app.games.clone(), app.updater.clone(), app.tour || velo_system::flags::get("velo.autoLaunch").is_some());
    let check = instance.clone();
    widgets::background(
        ui,
        move || {
            let warnings = if tour { Vec::new() } else { velo_system::update_flow::prelaunch_warnings(&updater, &check) };
            games.prepare_play(&check); // its jars are about to be replaced
            let diagnosis = if tour {
                None
            } else {
                let ctx = velo_doctor::context::Context::new(games.env.clone());
                velo_doctor::doctor::check(&ctx, &check).map_err(|e| log::info(format!("Doctor check failed - launching anyway: {e}"))).ok()
            };
            (warnings, diagnosis)
        },
        move |ui, (warnings, diagnosis)| {
            w.busy(ui, false);
            w.show(ui, false, false);
            let (instance, server) = (instance.clone(), server.clone());
            let cancelled = start.cancelled();
            let after_check = move |ui: &mut Ui, go: bool| {
                let app = crate::app::app();
                if !go || start.cancelled() {
                    start.finish(ui);
                    log::info(format!("[play] {}: cancelled before the start", data::name_of(&instance)));
                    app.starting.borrow_mut().remove(data::id_of(&instance));
                    return;
                }
                let crashes = diagnosis.as_ref().is_some_and(|d| d.issues.iter().any(|i| i.severity == velo_doctor::diagnosis::Severity::Crash));
                match diagnosis.clone().filter(|_| crashes) {
                    Some(d) => {
                        let (instance2, server, start) = (instance.clone(), server.clone(), start.clone());
                        crate::screens::doctor_panel::confirm_launch(ui, &instance, d, move |ui, go| {
                            let app = crate::app::app();
                            if go {
                                continue_launch(&app, ui, instance2.clone(), server.clone(), w, start.clone());
                            } else {
                                start.finish(ui);
                                log::info(format!("[play] {}: Doctor dialog cancelled", data::name_of(&instance2)));
                                app.starting.borrow_mut().remove(data::id_of(&instance2));
                            }
                        });
                    }
                    None => continue_launch(&app, ui, instance.clone(), server.clone(), w, start.clone()),
                }
            };
            if warnings.is_empty() || cancelled {
                after_check(ui, true);
            } else {
                crate::screens::system_check::confirm_launch(ui, warnings, after_check);
            }
        },
    );
}

fn continue_launch(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, w: Widgets, start: Arc<Start>) {
    // known server with mod rules: a heads-up about mods it doesn't allow - never a block
    if let (Some(address), false) = (server.as_deref(), app.tour || velo_system::flags::get("velo.autoLaunch").is_some()) {
        use velo_core::data::server_profiles;
        if let Some(rules) = server_profiles::for_address(&app.env, Some(address)) {
            if !server_profiles::hidden(&app.env, &rules.id) {
                let check = server_profiles::check(&app.env, data::id_of(&instance), &rules);
                if !check.clean() {
                    crate::screens::crash_report::server_rules(ui, check, move |ui, go| {
                        let app = crate::app::app();
                        if go {
                            checks_done(&app, ui, instance, server, w, start);
                        } else {
                            start.finish(ui);
                            app.starting.borrow_mut().remove(data::id_of(&instance));
                        }
                    });
                    return;
                }
            }
        }
    }
    checks_done(app, ui, instance, server, w, start);
}

fn checks_done(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, w: Widgets, start: Arc<Start>) {
    // waiting for a sign-in isn't "starting": a sign-in window closed without signing in never calls back
    app.starting.borrow_mut().remove(data::id_of(&instance));
    log::info(format!("[play] {}: checks done", data::name_of(&instance)));
    if app.session().is_none_or(|s| s.too_short_for_game()) {
        start.finish(ui);
    }
    app.require_signed_in(ui, Rc::new(move |ui, session| start_game(&crate::app::app(), ui, instance.clone(), server.clone(), session, w, start.clone())));
}

/// `LaunchProgressListener`: phase, fraction and bytes, handed to the UI thread.
struct Progress {
    ui: Mutex<UiHandle>,
    w: Widgets,
    start: Arc<Start>,
    state: Arc<Mutex<ProgressState>>,
}

struct ProgressState {
    phase: String,
    phase_start: Instant,
    /// `download::transferred` when the phase began.
    before: u64,
    last_shown: Option<Instant>,
    fraction: f64,
    queued: bool,
}

impl Progress {
    fn later(&self, job: impl FnOnce(&mut Ui) + Send + 'static) {
        self.ui.lock().unwrap_or_else(|e| e.into_inner()).run_later(job);
    }
}

/// The Play bar's words for a phase of the launch.
fn stage_of(phase: &str, downloading: bool) -> &str {
    match phase {
        "Starting Minecraft..." => "Starting Minecraft",
        // these fetch only what is really missing
        _ if phase.starts_with("Downloading Java") || phase.starts_with("Downloading Velo") || downloading => phase.strip_suffix("...").unwrap_or(phase),
        _ => "Checking files",
    }
}

impl Listener for Progress {
    fn phase(&self, phase: &str) {
        {
            let mut s = self.state.lock().unwrap_or_else(|e| e.into_inner());
            s.phase = phase.to_string();
            s.phase_start = Instant::now();
            s.before = download::transferred();
            s.last_shown = None;
            s.fraction = 0.0;
        }
        let (w, start, phase) = (self.w, self.start.clone(), phase.to_string());
        self.later(move |ui| {
            w.say(ui, &phase);
            start.stage(ui, stage_of(&phase, false), "", None);
            if ui.exists(w.progress) {
                ui.set_progress(w.progress, 0.0);
            }
        });
    }

    fn progress(&self, fraction: f64) {
        {
            let mut s = self.state.lock().unwrap_or_else(|e| e.into_inner());
            s.fraction = fraction;
            if std::mem::replace(&mut s.queued, true) {
                return;
            }
        }
        let (w, state) = (self.w, self.state.clone());
        self.later(move |ui| {
            let fraction = {
                let mut s = state.lock().unwrap_or_else(|e| e.into_inner());
                s.queued = false;
                s.fraction
            };
            if ui.exists(w.progress) {
                ui.set_progress(w.progress, fraction);
            }
        });
    }

    fn bytes(&self, done: u64, total: u64) {
        let (phase, moved, seconds) = {
            let mut s = self.state.lock().unwrap_or_else(|e| e.into_inner());
            if s.last_shown.is_some_and(|t| t.elapsed().as_millis() < 250) && done < total {
                return;
            }
            s.last_shown = Some(Instant::now());
            (s.phase.clone(), download::transferred().saturating_sub(s.before), s.phase_start.elapsed().as_secs_f64().max(0.001))
        };
        let stage = stage_of(&phase, moved > 0).to_string();
        let amounts = amounts(done, total, if moved > 0 { moved } else { done }, seconds);
        let text = format!("{}  ·  {amounts}", phase.strip_suffix("...").unwrap_or(&phase));
        let (w, start) = (self.w, self.start.clone());
        self.later(move |ui| {
            w.say(ui, &text);
            if stage != "Checking files" {
                start.stage(ui, &stage, &amounts, Some(done as f64 / total.max(1) as f64));
            }
        });
    }

    fn cancelled(&self) -> bool {
        self.start.cancelled()
    }
}

fn mb(bytes: u64) -> String {
    if bytes >= 100 * 1024 * 1024 {
        (bytes / (1024 * 1024)).to_string()
    } else {
        format!("{:.1}", bytes as f64 / (1024.0 * 1024.0))
    }
}

/// "12.3 / 98.0 MB  ·  4.2 MB/s  ·  20 s left"; `moved` = the bytes that came over the network in `seconds`.
fn amounts(done: u64, total: u64, moved: u64, seconds: f64) -> String {
    let speed = moved as f64 / seconds;
    let mut text = format!("{} / {} MB", mb(done), mb(total));
    if seconds > 1.5 && speed > 1024.0 {
        text.push_str(&format!("  ·  {:.1} MB/s", speed / (1024.0 * 1024.0)));
        let left = (total.saturating_sub(done) as f64 / speed) as u64;
        if left > 0 && done < total {
            let left = if left >= 60 { format!("{} min {} s", left / 60, left % 60) } else { format!("{left} s") };
            text.push_str(&format!("  ·  {left} left"));
        }
    }
    text
}

fn start_game(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, session: MinecraftSession, w: Widgets, start: Arc<Start>) {
    let id = data::id_of(&instance).to_string();
    let name = data::name_of(&instance).to_string();
    if app.starting.borrow().contains_key(&id) {
        log::info(format!("[play] {name}: another start of this profile is already running"));
        start.finish(ui);
        return;
    }
    app.starting.borrow_mut().insert(id.clone(), Instant::now());
    start.show(ui, &instance, server.as_deref());
    w.busy(ui, true);
    if ui.exists(w.progress) {
        ui.set_progress(w.progress, 0.0);
    }
    w.show(ui, true, true);
    w.say(ui, "Starting...");
    let listener = Progress {
        ui: Mutex::new(ui.handle()),
        w,
        start: start.clone(),
        state: Arc::new(Mutex::new(ProgressState {
            phase: "Starting...".into(),
            phase_start: Instant::now(),
            before: download::transferred(),
            last_shown: None,
            fraction: 0.0,
            queued: false,
        })),
    };
    let games = app.games.clone();
    let env = app.env.clone();
    let handle = ui.handle();
    let tester = app.net.tester.clone();
    std::thread::spawn(move || {
        let handle = handle;
        let started_at = Instant::now();
        let since = std::time::SystemTime::now();
        // Java catches Throwable here ("an OutOfMemoryError / missing class used to leave Play pressed for good"): a panic
        // in the launch is the same kind of thing
        let launched = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| games.launch(&instance, &account(&session), &listener, server.as_deref())))
            .unwrap_or_else(|payload| {
                let text = payload.downcast_ref::<&str>().map(|s| s.to_string()).or_else(|| payload.downcast_ref::<String>().cloned());
                Err(anyhow::anyhow!("{}", text.unwrap_or_else(|| "the launch stopped unexpectedly".into())))
            });
        match launched {
            Ok(result) => {
                let up_at = Instant::now();
                let running = games.register(instance.clone(), &result, server.as_deref());
                start.started(running.clone());
                data::record_quick_launch(&env, &id, server.as_deref());
                let (started, id2, start) = (result.clone(), id.clone(), start.clone());
                let place = server.as_deref().map(|address| data::server_name_for(&env, address));
                handle.run_later(move |ui| {
                    let app = crate::app::app();
                    app.starting.borrow_mut().remove(&id2);
                    w.busy(ui, false);
                    w.show(ui, false, false);
                    app.refresh_launch_bar(ui);
                    if started.engine_failed {
                        toasts::show(ui, app.content(), "info", "#f7c04a", "Rust mode didn't start - playing in Java");
                    }
                    follow(ui, started, start, place);
                });
                if env.dev {
                    // tester build: count the launch for the owner's tester overview
                    let mut event = velo_net::social::TesterApi::event_of("launch", &env.app_version);
                    event["mc"] = data::version_of(&instance).into();
                    tester.event(event);
                }
                log::info(format!("[play] {name}: game process {} started", result.process.pid()));
                let exit = result.process.wait();
                let ran = started_at.elapsed();
                log::info(format!("[play] {name}: game exited with {exit} after {} s", ran.as_secs()));
                if env.dev {
                    // ...and how long they played, with the Velo modules that were on
                    let mut event = velo_net::social::TesterApi::event_of("session", &env.app_version);
                    event["minutes"] = (ran.as_millis() as f64 / 60000.0).into();
                    if let Some(modules) = crate::screens::bug_report::active_modules(&velo_core::instance::paths::game_dir(&env, &id)) {
                        event["modules"] = modules.into();
                    }
                    tester.event(event);
                }
                // the game closed: the launcher comes back at once (it was minimized on launch), the Doctor takes its time
                // (this game itself may still be listed: the watcher drops it only after saving play time and telling
                // the server - checked with is_empty() the launcher stayed minimized)
                let this_run = running.run_id.clone();
                handle.run_later(move |ui| {
                    let app = crate::app::app();
                    app.check_account_skin(ui);
                    velo_ui::place::set_game_running(running::running().iter().any(|r| r.run_id != this_run));
                    if data::settings(&app.env).minimize_on_launch && running::running().iter().all(|r| r.run_id == this_run) {
                        ui.set_iconified(app.shell().win, false);
                    }
                });
                let stopped = running.was_stopped();
                // the Doctor and the crash dialog read Java's reports: a failed engine run just goes on in Java
                if result.engine {
                    if exit != 0 && !stopped {
                        // from "it's up", not from the click: the engine's first start takes long by itself
                        let details = rust_mode::failure_details(&env, &id, since, &result.log_file);
                        engine_ended(handle, instance, up_at.elapsed(), details);
                    }
                    return;
                }
                let ran_millis = ran.as_millis() as i64;
                session::ended(&env, &id, &result.run_id, exit, stopped, ran_millis);
                // a waiting Instant Play game, and its log, began before the click
                let recorded = session::load(&env.instance_dir(&id)).into_iter().find(|r| r.run_id == result.run_id).map(|r| r.started);
                let started_millis = recorded.unwrap_or_else(|| velo_net::auth::session::now_millis() - ran_millis);
                // the Doctor learns from every run: fixes that helped, crashes that came back
                let (mut crash, mut log_text) = crate::screens::crash_report::texts(&env, &instance, started_millis, Some(result.log_file.as_path()));
                // exit 0 with the render thread dead is a crash too (BUG-222: the player only saw "running" end); it
                // counts as exit 1 for the Doctor and the crash dialog
                let silent_crash = exit == 0 && !stopped && log_text.as_deref().is_some_and(crate::screens::crash_report::uncaught_game_crash);
                if silent_crash {
                    log::info(format!("[play] {name}: the game ended with 0 after an uncaught exception - treated as a crash"));
                    session::ended(&env, &id, &result.run_id, 1, stopped, ran_millis);
                }
                let exit = if silent_crash { 1 } else { exit };
                if exit == 0 {
                    (crash, log_text) = (None, None);
                }
                let ctx = velo_doctor::context::Context::new(env.clone());
                if let Err(e) = velo_doctor::doctor::on_game_exit(&ctx, &instance, exit, ran.as_millis() as i64, stopped, crash.as_deref(), log_text.as_deref()) {
                    log::info(format!("Doctor exit check failed: {e}"));
                }
                let log_file = result.log_file.clone();
                handle.run_later(move |ui| {
                    // a non-zero exit after a deliberate Stop is expected - not a crash
                    if exit != 0 && !stopped {
                        crate::screens::crash_report::show(ui, instance.clone(), exit, started_millis, Some(log_file), Rc::new(relaunch_after_fix));
                    }
                });
            }
            Err(error) => {
                log::info(format!("Launch of {name} failed: {error:#}"));
                let why = velo_system::launch_errors::explain(error.as_ref());
                let details = format!("{error:?}");
                handle.run_later(move |ui| {
                    let app = crate::app::app();
                    app.starting.borrow_mut().remove(&id);
                    w.busy(ui, false);
                    w.show(ui, false, false);
                    start.finish(ui);
                    if start.cancelled() {
                        return;
                    }
                    let title = if why.ours { format!("Couldn't launch {name}") } else { why.title.clone() };
                    crate::screens::error_dialog::show(ui, &title, &why.message, Some(details), None);
                });
            }
        }
    });
}

/// velo-engine ended with an error: right after its start the profile starts in Java by itself, later the player
/// sees what it reported and decides.
fn engine_ended(handle: UiHandle, instance: Instance, ran: Duration, details: Option<String>) {
    log::info(format!("[play] {}: velo-engine failed after {} s", data::name_of(&instance), ran.as_secs()));
    handle.run_later(move |ui| {
        let app = crate::app::app();
        let early = ran < Duration::from_secs(60);
        let text = if early { "Rust mode stopped - starting Java instead" } else { "Rust mode stopped unexpectedly" };
        toasts::show(ui, app.content(), "info", "#f7c04a", text);
        if early {
            rust_mode::skip_once(data::id_of(&instance));
            relaunch_after_fix(ui, instance);
        } else if details.is_some() {
            let message = "Play again, or turn Rust mode off in Settings to play in Java.";
            crate::screens::error_dialog::show(ui, "Rust mode stopped", message, details, None);
        }
    });
}

/// After a Doctor fix in the crash dialog, the profile starts again the way it was started (same server).
fn relaunch_after_fix(ui: &mut Ui, instance: Instance) {
    let app = crate::app::app();
    let fresh = data::instance(&app.env, data::id_of(&instance)).unwrap_or(instance);
    crate::screens::home::show(&app, ui);
    let server = app.last_quick_play.borrow().get(data::id_of(&fresh)).cloned().flatten();
    with_bar(&app, ui, fresh, server);
}

/// From the process to the game on screen: the bar says "Starting Minecraft" until the window is there and "Joining ..."
/// while the game connects, both read from the game's own log.
fn follow(ui: &mut Ui, result: game::LaunchResult, start: Arc<Start>, server: Option<String>) {
    let watched = result.clone();
    widgets::background(
        ui,
        move || game::wait_for_game_window(&watched),
        move |ui, open| {
            start.window.store(open, Ordering::SeqCst);
            if open {
                velo_ui::place::set_game_running(true);
            }
            if open && data::settings(&app().env).minimize_on_launch {
                ui.set_iconified(app().shell().win, true);
            }
            let Some(server) = server.filter(|_| open && !start.cancelled()) else { return start.finish(ui) };
            widgets::background(
                ui,
                move || {
                    let mut read = 0;
                    let connecting = game::wait_for_line(&result, &["Connecting to "], &mut read, Duration::from_secs(90));
                    (connecting, read, result)
                },
                move |ui, (connecting, mut read, result)| {
                    if !connecting {
                        return start.finish(ui);
                    }
                    start.stage(ui, &format!("Joining {server}"), "", None);
                    widgets::background(
                        ui,
                        move || game::wait_for_line(&result, &["[CHAT]", " advancements"], &mut read, Duration::from_secs(60)),
                        move |ui, _| start.finish(ui),
                    );
                },
            );
        },
    );
}

/// Dev only (`-Dvelo.dryLaunch=true`): the Play bar goes through a start without any file check, download or process,
/// so the launch animation can be recorded.
fn dry_launch(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, id: String) {
    let start = Start::new();
    start.show(ui, &instance, server.as_deref());
    let steps: [(u64, &'static str, Option<f64>); 6] = [
        (1500, "Downloading assets", Some(0.2)),
        (500, "Downloading assets", Some(0.55)),
        (500, "Downloading assets", Some(0.9)),
        (500, "Starting Minecraft", None),
        (1800, "", None),
        (3500, "closed", None),
    ];
    let handle = ui.handle();
    let _ = app;
    std::thread::spawn(move || {
        for (wait, stage, fraction) in steps {
            std::thread::sleep(Duration::from_millis(wait));
            let (start, id) = (start.clone(), id.clone());
            handle.run_later(move |ui| {
                let app = crate::app::app();
                let Some(bar) = app.launch_bar() else { return };
                match stage {
                    "" => {
                        app.starting.borrow_mut().remove(&id);
                        if !start.cancelled() {
                            bar.set_running(ui, Some(velo_net::auth::session::now_millis()), None, None, false);
                            start.finish(ui);
                        }
                    }
                    "closed" => bar.set_running(ui, None, None, None, false),
                    _ => start.stage(ui, stage, "", fraction),
                }
            });
        }
    });
}

/// `launchFromCommandLine`: "<profile id or name>\t<AI flags>".
pub fn from_command_line(app: &Rc<App>, ui: &mut Ui, request: &str) {
    let (key, flags) = request.split_once('\t').unwrap_or((request, ""));
    let key = key.trim().to_string();
    let flags: Vec<&str> = flags.split_whitespace().collect();
    let mut ai = flags.contains(&"--ai") || flags.contains(&"--hidden");
    let mut port = 0u16;
    if let Some(p) = flags.iter().position(|f| *f == "--ai-port").and_then(|i| flags.get(i + 1)).and_then(|v| v.parse().ok()) {
        port = p;
        ai = true;
    }
    let settings = data::settings(&app.env);
    let hidden = flags.contains(&"--hidden") || (!flags.contains(&"--visible") && settings.ai_hidden);
    if ai && !settings.ai_access {
        log::info(format!("--launch {key} --ai: AI launches are off (launcher Settings > AI Access)"));
        let text = format!("An AI tried to start {key} - turn on Settings > AI Access to allow it");
        toasts::show(ui, app.content(), "info", "#f7c04a", &text);
        return;
    }
    wait_for_session(app, ui, key, ai.then_some(game::AiLaunch { hidden, port }), 0);
}

/// Up to a minute for the sign-in to arrive.
fn wait_for_session(app: &Rc<App>, ui: &mut Ui, key: String, ai: Option<game::AiLaunch>, attempt: u32) {
    if app.session().is_none() && attempt < 120 {
        let a = app.clone();
        widgets::later(ui, 500.0, move |ui| wait_for_session(&a, ui, key.clone(), ai, attempt + 1));
        return;
    }
    let all = data::instances(&app.env);
    let found = all
        .iter()
        .find(|i| data::id_of(i).eq_ignore_ascii_case(&key))
        .or_else(|| all.iter().find(|i| data::name_of(i).eq_ignore_ascii_case(&key)))
        .cloned();
    let (Some(target), true) = (found.clone(), app.session().is_some()) else {
        let why = if found.is_none() { "no profile with that id or name" } else { "not signed in" };
        log::info(format!("--launch {key}: {why}"));
        return;
    };
    log::info(format!("--launch: starting {}", data::name_of(&target)));
    if let Some(ai) = ai {
        game::queue_ai_launch(data::id_of(&target), ai);
    }
    with_bar(app, ui, target, None);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn amounts_show_speed_and_time_left() {
        assert_eq!(amounts(1 << 20, 4 << 20, 1 << 20, 1.0), "1.0 / 4.0 MB");
        assert_eq!(amounts(10 << 20, 200 << 20, 10 << 20, 2.0), "10.0 / 200 MB  ·  5.0 MB/s  ·  38 s left");
    }
}

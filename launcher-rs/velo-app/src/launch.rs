//! Play: `playCurrent`, `launchWithProgress` / `continueLaunch` and `--launch`. The game itself is started by
//! velo-system's `Games`; the checks, the Doctor, server rules and the crash dialog are the screens' dialogs.

use crate::app::{app, App};
use crate::shell::toasts;
use crate::{data, widgets};
use std::rc::Rc;
use std::sync::{Arc, Mutex};
use std::time::Instant;
use velo_core::instance::Instance;
use velo_core::launch::Listener;
use velo_net::auth::session::MinecraftSession;
use velo_system::instant_play::Account;
use velo_system::{game, log, running};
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
    toasts::show(ui, app.content(), "info", "#3ddc97", &format!("Starting {name}..."));
    velo_ui::ui_sounds::launch();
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
            let after_check = move |ui: &mut Ui, go: bool| {
                let app = crate::app::app();
                if !go {
                    log::info(format!("[play] {}: system check dialog cancelled", data::name_of(&instance)));
                    app.starting.borrow_mut().remove(data::id_of(&instance));
                    return;
                }
                let crashes = diagnosis.as_ref().is_some_and(|d| d.issues.iter().any(|i| i.severity == velo_doctor::diagnosis::Severity::Crash));
                match diagnosis.clone().filter(|_| crashes) {
                    Some(d) => {
                        let (instance2, server) = (instance.clone(), server.clone());
                        crate::screens::doctor_panel::confirm_launch(ui, &instance, d, move |ui, go| {
                            let app = crate::app::app();
                            if go {
                                continue_launch(&app, ui, instance2.clone(), server.clone(), w);
                            } else {
                                log::info(format!("[play] {}: Doctor dialog cancelled", data::name_of(&instance2)));
                                app.starting.borrow_mut().remove(data::id_of(&instance2));
                            }
                        });
                    }
                    None => continue_launch(&app, ui, instance.clone(), server.clone(), w),
                }
            };
            if warnings.is_empty() {
                after_check(ui, true);
            } else {
                crate::screens::system_check::confirm_launch(ui, warnings, after_check);
            }
        },
    );
}

fn continue_launch(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, w: Widgets) {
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
                            checks_done(&app, ui, instance, server, w);
                        } else {
                            app.starting.borrow_mut().remove(data::id_of(&instance));
                        }
                    });
                    return;
                }
            }
        }
    }
    checks_done(app, ui, instance, server, w);
}

fn checks_done(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, w: Widgets) {
    // waiting for a sign-in isn't "starting": a sign-in window closed without signing in never calls back
    app.starting.borrow_mut().remove(data::id_of(&instance));
    log::info(format!("[play] {}: checks done", data::name_of(&instance)));
    app.require_signed_in(ui, Rc::new(move |ui, session| start_game(&crate::app::app(), ui, instance.clone(), server.clone(), session, w)));
}

/// `LaunchProgressListener`: phase, fraction and bytes, handed to the UI thread.
struct Progress {
    ui: Mutex<UiHandle>,
    w: Widgets,
    state: Arc<Mutex<ProgressState>>,
}

struct ProgressState {
    phase: String,
    phase_start: Instant,
    last_shown: Option<Instant>,
    fraction: f64,
    queued: bool,
}

impl Progress {
    fn later(&self, job: impl FnOnce(&mut Ui) + Send + 'static) {
        self.ui.lock().unwrap_or_else(|e| e.into_inner()).run_later(job);
    }
}

impl Listener for Progress {
    fn phase(&self, phase: &str) {
        {
            let mut s = self.state.lock().unwrap_or_else(|e| e.into_inner());
            s.phase = phase.to_string();
            s.phase_start = Instant::now();
        }
        let (w, phase) = (self.w, phase.to_string());
        self.later(move |ui| {
            w.say(ui, &phase);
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
        let text = {
            let mut s = self.state.lock().unwrap_or_else(|e| e.into_inner());
            if s.last_shown.is_some_and(|t| t.elapsed().as_millis() < 250) && done < total {
                return;
            }
            s.last_shown = Some(Instant::now());
            bytes_line(&s.phase, done, total, s.phase_start.elapsed().as_secs_f64().max(0.001))
        };
        let w = self.w;
        self.later(move |ui| w.say(ui, &text));
    }
}

fn mb(bytes: u64) -> String {
    if bytes >= 100 * 1024 * 1024 {
        (bytes / (1024 * 1024)).to_string()
    } else {
        format!("{:.1}", bytes as f64 / (1024.0 * 1024.0))
    }
}

/// "Downloading libraries  ·  12.3 / 98.0 MB  ·  4.2 MB/s  ·  20 s left".
fn bytes_line(phase: &str, done: u64, total: u64, seconds: f64) -> String {
    let speed = done as f64 / seconds;
    let mut text = format!("{}  ·  {} / {} MB", phase.strip_suffix("...").unwrap_or(phase), mb(done), mb(total));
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

fn start_game(app: &Rc<App>, ui: &mut Ui, instance: Instance, server: Option<String>, session: MinecraftSession, w: Widgets) {
    let id = data::id_of(&instance).to_string();
    let name = data::name_of(&instance).to_string();
    if app.starting.borrow().contains_key(&id) {
        log::info(format!("[play] {name}: another start of this profile is already running"));
        return;
    }
    app.starting.borrow_mut().insert(id.clone(), Instant::now());
    w.busy(ui, true);
    if ui.exists(w.progress) {
        ui.set_progress(w.progress, 0.0);
    }
    w.show(ui, true, true);
    w.say(ui, "Starting...");
    let listener = Progress {
        ui: Mutex::new(ui.handle()),
        w,
        state: Arc::new(Mutex::new(ProgressState {
            phase: "Starting...".into(),
            phase_start: Instant::now(),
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
        // Java catches Throwable here ("an OutOfMemoryError / missing class used to leave Play pressed for good"): a panic
        // in the launch is the same kind of thing
        let launched = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| games.launch(&instance, &account(&session), &listener, server.as_deref())))
            .unwrap_or_else(|payload| {
                let text = payload.downcast_ref::<&str>().map(|s| s.to_string()).or_else(|| payload.downcast_ref::<String>().cloned());
                Err(anyhow::anyhow!("{}", text.unwrap_or_else(|| "the launch stopped unexpectedly".into())))
            });
        match launched {
            Ok(result) => {
                let running = games.register(instance.clone(), &result, server.as_deref());
                data::record_quick_launch(&env, &id, server.as_deref());
                let (started, id2) = (result.clone(), id.clone());
                handle.run_later(move |ui| {
                    let app = crate::app::app();
                    app.starting.borrow_mut().remove(&id2);
                    w.busy(ui, false);
                    w.show(ui, false, false);
                    app.refresh_launch_bar(ui);
                    if data::settings(&app.env).minimize_on_launch {
                        minimize_when_game_window_opens(ui, started);
                    }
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
                    if data::settings(&app.env).minimize_on_launch && running::running().iter().all(|r| r.run_id == this_run) {
                        ui.set_iconified(app.shell().win, false);
                    }
                });
                let stopped = running.was_stopped();
                let started_millis = velo_net::auth::session::now_millis() - ran.as_millis() as i64;
                // the Doctor learns from every run: fixes that helped, crashes that came back
                let (mut crash, mut log_text) = crate::screens::crash_report::texts(&env, &instance, started_millis, Some(result.log_file.as_path()));
                // exit 0 with the render thread dead is a crash too (BUG-222: the player only saw "running" end); it
                // counts as exit 1 for the Doctor and the crash dialog
                let silent_crash = exit == 0 && !stopped && log_text.as_deref().is_some_and(crate::screens::crash_report::uncaught_game_crash);
                if silent_crash {
                    log::info(format!("[play] {name}: the game ended with 0 after an uncaught exception - treated as a crash"));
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
                    let title = if why.ours { format!("Couldn't launch {name}") } else { why.title.clone() };
                    crate::screens::error_dialog::show(ui, &title, &why.message, Some(details), None);
                });
            }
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

/// `minimizeWhenGameWindowOpens`.
fn minimize_when_game_window_opens(ui: &mut Ui, result: game::LaunchResult) {
    widgets::background(
        ui,
        move || game::wait_for_game_window(&result),
        |ui, open| {
            if open {
                ui.set_iconified(app().shell().win, true);
            }
        },
    );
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
    fn bytes_line_matches_java() {
        assert_eq!(bytes_line("Downloading libraries...", 1 << 20, 4 << 20, 1.0), "Downloading libraries  ·  1.0 / 4.0 MB");
        assert_eq!(bytes_line("Assets", 10 << 20, 200 << 20, 2.0), "Assets  ·  10.0 / 200 MB  ·  5.0 MB/s  ·  38 s left");
    }
}

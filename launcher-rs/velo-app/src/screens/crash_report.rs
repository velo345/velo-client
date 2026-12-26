//! `ui/CrashReportDialog`: what crashed, the Doctor's fixes, and sending the report; `ui/ServerRulesDialog`.

use crate::screens::doctor_panel::{DoctorPanel, Host, Mode};
use crate::{data, widgets};
use serde_json::{json, Map, Value};
use std::cell::{Cell, RefCell};
use std::path::{Path, PathBuf};
use std::rc::Rc;
use std::sync::Arc;
use velo_core::data::server_profiles::{self, Check};
use velo_core::instance::{paths, Instance};
use velo_doctor::context::Context;
use velo_doctor::diagnosis::Diagnosis;
use velo_system::session::{self, Run};
use velo_system::update_reports::redact_secrets;
use velo_ui::prelude::*;

fn modified(p: &Path) -> i64 {
    p.metadata()
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
        .map_or(0, |d| d.as_millis() as i64)
}

fn newest_since(dir: &Path, since: i64, pick: impl Fn(&str) -> bool) -> Option<PathBuf> {
    std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.file_name().is_some_and(|n| pick(&n.to_string_lossy())) && modified(p) >= since - 2000)
        .max_by_key(|p| modified(p))
}

/// A crash report written during this run, or None.
fn crash_file(env: &velo_core::env::Env, instance: &Instance, started_at: i64) -> Option<PathBuf> {
    newest_since(&paths::game_dir(env, data::id_of(instance)).join("crash-reports"), started_at, |n| n.ends_with(".txt"))
}

fn read_head(file: &Path, max: usize) -> Option<String> {
    let bytes = std::fs::read(file).ok()?;
    Some(String::from_utf8_lossy(&bytes).chars().take(max).collect())
}

fn tail(file: &Path) -> Option<String> {
    Some(session::log_tail(&session::read(file).ok()?, 3000, 400_000))
}

/// The record of the run that printed into `launcher_<run id>.log`.
fn run_of(game: &Path, run_log: Option<&Path>) -> Option<Run> {
    let name = run_log?.file_stem()?.to_string_lossy();
    let id = name.strip_prefix("launcher_")?;
    session::load(game).into_iter().find(|r| r.run_id == id)
}

/// A game that exited with 0 can still have crashed: when building vanilla's crash report fails too (a mod frame
/// without a file name made it throw), the render thread dies with "Uncaught exception" and the JVM ends normally.
/// Only the last lines count, so an earlier non-fatal error in a background thread doesn't make a clean quit a crash.
pub fn uncaught_game_crash(log: &str) -> bool {
    let lines: Vec<&str> = log.lines().collect();
    lines[lines.len().saturating_sub(40)..]
        .iter()
        .any(|l| l.contains("Uncaught exception in thread \"Render thread\"") || l.contains("Uncaught exception in thread \"main\""))
}

/// `texts`: {crash report or None, game log tail or None} of the run that started at `started_at`.
pub fn texts(env: &velo_core::env::Env, instance: &Instance, started_at: i64, run_log: Option<&Path>) -> (Option<String>, Option<String>) {
    let mut crash = crash_file(env, instance, started_at).and_then(|f| read_head(&f, 400_000));
    let mut log = run_log.filter(|l| l.exists()).and_then(tail);
    let game = paths::game_dir(env, data::id_of(instance));
    let run = run_of(&game, run_log);
    let ended = run.as_ref().and_then(|r| r.ended);
    // started again since: latest.log is the newer game's by now
    let latest = Some(game.join("logs").join("latest.log")).filter(|l| modified(l) >= started_at);
    if let Some(own) = session::game_log(&game, started_at, ended).or(latest) {
        log = tail(&own);
    }
    if crash.is_none() {
        // the JVM itself died: it leaves hs_err_pid*.log in the game folder instead
        crash = session::hs_err(&game, run.map_or(0, |r| r.pid), started_at, ended).and_then(|f| read_head(&f, 200_000));
    }
    (crash, log)
}

fn mods(env: &velo_core::env::Env, instance: &Instance) -> Vec<String> {
    let Ok(dir) = std::fs::read_dir(env.mods_dir(data::id_of(instance))) else { return Vec::new() };
    let mut names: Vec<String> = dir.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).filter(|n| n.ends_with(".jar") || n.ends_with(".disabled")).collect();
    names.sort();
    names
}

fn system(env: &velo_core::env::EnvRef, instance: &Instance, exit_code: i32, mods: &[String], run: Option<&Run>, texts: [&str; 2]) -> Vec<(String, String)> {
    let mut map = vec![
        ("Velo Launcher".to_string(), env.app_version.clone()),
        ("Minecraft".into(), data::version_of(instance).to_string()),
        ("Profile".into(), data::name_of(instance).to_string()),
        ("Exit code".into(), session::describe_exit(exit_code)),
        ("OS".into(), crate::screens::bug_report::os_line()),
        ("Java (launcher)".into(), "none (Rust launcher)".into()),
        ("CPU cores".into(), std::thread::available_parallelism().map_or(1, |n| n.get()).to_string()),
    ];
    if let Some(ram) = instance.ram_max_mb {
        map.push(("Game RAM".into(), format!("{ram} MB")));
    }
    let pc = velo_core::memory::machine();
    if pc.total_mb > 0 {
        map.push(("System RAM".into(), format!("{} MB ({} MB free)", pc.total_mb, pc.available_mb)));
    }
    for m in mods {
        let lower = m.to_lowercase();
        if lower.starts_with("velo-client-") && lower.ends_with(".jar") {
            let version = m["velo-client-".len()..].trim_end_matches(".jar").to_string();
            map.push(("Velo Client".into(), version));
        }
    }
    map.push(("OS build".into(), session::os_build()));
    if let Some(run) = run {
        map.extend(session::facts(run).into_iter().filter(|(k, _)| k != "Exit code"));
    }
    if let Some(gpu) = session::gpu(texts) {
        map.push(("Graphics card".into(), gpu));
    }
    if let Some(changes) = velo_doctor::doctor::changes_since_good(&Context::new(env.clone()), instance) {
        map.push(("Changed since it last ran well".into(), changes));
    }
    map
}

/// Tells the mod this crash was already dealt with, so it doesn't ask again on the next start.
fn mark_handled(crash: Option<&Path>) {
    let Some(crash) = crash else { return };
    let Some(dir) = crash.parent() else { return };
    let marker = dir.join(".velo-handled");
    let name = crash.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let mut lines: Vec<String> = std::fs::read_to_string(&marker).map(|t| t.lines().map(str::to_string).collect()).unwrap_or_default();
    if !lines.contains(&name) {
        lines.push(name);
        // worst case the game asks once more
        let _ = std::fs::write(marker, lines.join("\n") + "\n");
    }
}

struct Crash {
    instance: Instance,
    exit_code: i32,
    cause: Option<String>,
    crash: Option<String>,
    log: Option<String>,
    system: Vec<(String, String)>,
    mods: Vec<String>,
    file: Option<PathBuf>,
    run: Option<Run>,
    sent_once: Cell<bool>,
    panel: RefCell<Option<DoctorPanel>>,
    message: NodeId,
    include_log: NodeId,
}

impl Crash {
    fn report(&self, ui: &Ui) -> Value {
        let env = &crate::app::app().env;
        let mut report = Map::new();
        report.insert("kind".into(), json!("crash"));
        report.insert("source".into(), json!("launcher"));
        report.insert("title".into(), json!(self.cause.clone().unwrap_or_else(|| format!("Exit code {}", self.exit_code))));
        report.insert("message".into(), json!(ui.get_text(self.message).trim()));
        let mut sys = Map::new();
        for (k, v) in &self.system {
            sys.insert(k.clone(), json!(v));
        }
        report.insert("system".into(), Value::Object(sys));
        report.insert("mods".into(), json!(self.mods));
        if let Some(modules) = crate::screens::bug_report::active_modules(&paths::game_dir(env, data::id_of(&self.instance))) {
            report.insert("modules".into(), json!(modules));
        }
        if ui.is_selected(self.include_log) {
            // no crash report file: the JVM's own crash log is what `crash` holds
            let native = self.crash.is_some() && self.file.is_none();
            let crash = self.crash.as_deref().map(|c| redact_secrets(&if native { session::hs_err_excerpt(c, 100_000) } else { c.to_string() }));
            report.insert("crash".into(), crash.map_or(Value::Null, Value::String));
            let game = paths::game_dir(env, data::id_of(&self.instance));
            let mut extras = self.run.as_ref().map(|run| session::crash_extras(&game, run, native)).unwrap_or_default();
            let panics = velo_system::log::recent_panics(&env.app_dir().join("logs"), "");
            if !panics.is_empty() {
                extras.push_str(&format!("\n\n==== Launcher errors ====\n{panics}"));
            }
            // in front: the server keeps a log's end, and reads the cause from there
            let log = match (&self.log, extras.trim_start()) {
                (log, "") => log.clone(),
                (log, extras) => Some(format!("{extras}\n\n==== Game log ====\n{}", log.as_deref().unwrap_or("(none)"))),
            };
            report.insert("log".into(), log.as_deref().map(redact_secrets).map_or(Value::Null, Value::String));
        }
        if let Some(panel) = self.panel.borrow().as_ref() {
            let ctx = Context::new(env.clone());
            report.insert("doctor".into(), velo_doctor::doctor::report_data(&ctx, &self.instance, panel.diagnosis().as_ref()));
        }
        Value::Object(report)
    }
}

/// `CrashReportDialog.show(stage, instance, exitCode, startedAt, runLog)`; `relaunch` starts the profile again after a fix.
pub fn show(ui: &mut Ui, instance: Instance, exit_code: i32, started_at: i64, run_log: Option<PathBuf>, relaunch: Rc<dyn Fn(&mut Ui, Instance)>) {
    let env = crate::app::app().env.clone();
    let file = crash_file(&env, &instance, started_at);
    let (crash, log) = texts(&env, &instance, started_at, run_log.as_deref());
    let cause = velo_doctor::cause_of(crash.as_deref(), log.as_deref());
    let icon = widgets::label(ui, "!", &["crash-icon"]);
    let headline = widgets::label(ui, &format!("{} crashed", data::name_of(&instance)), &["error-dialog-title"]);
    let sub = widgets::label(ui, &cause.clone().unwrap_or_else(|| format!("Minecraft closed with error code {exit_code}.")), &["crash-cause"]);
    ui.set_wrap_text(sub, true);
    let titles = ui.vbox(4.0, &[headline, sub]);
    ui.set_hgrow(titles, Priority::Always);
    let header = ui.hbox(14.0, &[icon, titles]);
    ui.set_alignment(header, Pos::TopLeft);
    let ask = widgets::label(ui, "Help us fix it - what were you doing when it crashed? (optional)", &["news-field-label"]);
    let message = ui.text_area("");
    ui.set_prompt_text(message, "e.g. \"I joined a server and opened the world map\"");
    ui.set_wrap_text(message, true);
    ui.set_pref_row_count(message, 3);
    let include_log = ui.check_box("Include the crash report and game log (recommended)");
    ui.set_selected(include_log, true);
    let auto_send = ui.check_box("Send crash reports automatically from now on");
    ui.set_selected(auto_send, data::settings(&env).crash_telemetry);
    ui.on_action(auto_send, move |ui, _| {
        let on = ui.is_selected(auto_send);
        data::update_settings(&crate::app::app().env, |s| s.crash_telemetry = on);
    });
    let mods = mods(&env, &instance);
    let run = run_of(&paths::game_dir(&env, data::id_of(&instance)), run_log.as_deref());
    let system = system(&env, &instance, exit_code, &mods, run.as_ref(), [crash.as_deref().unwrap_or(""), log.as_deref().unwrap_or("")]);
    let mut sent = String::new();
    for (k, v) in &system {
        sent.push_str(&format!("{k}: {v}\n"));
    }
    sent.push_str(&format!("Mods: {} files\n", mods.len()));
    sent.push_str(&match (&file, &crash) {
        (Some(f), _) => format!("Crash report: {}\n", f.file_name().unwrap_or_default().to_string_lossy()),
        (None, Some(_)) => "Crash details from the game log\n".into(),
        (None, None) => "No crash report file was written.\n".into(),
    });
    if let Some(log) = &log {
        sent.push_str(&format!("Game log: last {} lines\n", log.lines().count()));
    }
    if let Some(events) = run.as_ref().and_then(|r| session::events(&paths::game_dir(&env, data::id_of(&instance)), r)) {
        sent.push_str(&format!("Session events (screens, worlds, settings changed): {} lines\n", events.lines().count()));
    }
    let sent_area = ui.text_area(&sent);
    ui.set_editable(sent_area, false);
    ui.set_pref_row_count(sent_area, 7);
    ui.add_class(sent_area, "mono-area");
    let what = ui.titled_pane("What gets sent", Some(sent_area));
    ui.set_expanded(what, false);
    let status = widgets::label(ui, "", &["settings-row-hint"]);
    ui.set_wrap_text(status, true);
    let send = widgets::button(ui, "Send report", &["primary-button"]);
    let copy = widgets::button(ui, "Copy details", &["glass-button"]);
    let details = crash.clone().or_else(|| log.clone());
    ui.set_disable(copy, details.is_none());
    ui.on_action(copy, move |ui, _| {
        if let Some(d) = &details {
            ui.set_clipboard_text(d);
            ui.set_text(copy, "Copied");
        }
    });
    let folder = widgets::button(ui, "Open folder", &["glass-button"]);
    let folder_path = file.as_ref().and_then(|f| f.parent().map(Path::to_path_buf)).unwrap_or_else(|| paths::game_dir(&env, data::id_of(&instance)).join("logs"));
    ui.on_action(folder, move |_, _| widgets::open_external(&folder_path.to_string_lossy()));
    // when nothing else helps: put the current Velo mod (and, if wanted, the launcher) back fresh
    let repair = widgets::button(ui, "Repair Velo", &["glass-button"]);
    ui.on_action(repair, |ui, _| crate::screens::update_dialog::repair(ui));
    let spacer = widgets::hspacer(ui);
    let actions = ui.hbox(8.0, &[copy, folder, repair, spacer, send]);
    ui.set_alignment(actions, Pos::CenterLeft);
    // every button keeps its label; the dialog grows to fit them
    for b in [copy, folder, repair, send] {
        ui.set_min_width(b, USE_PREF_SIZE);
    }
    ui.set_min_width(actions, USE_PREF_SIZE);

    let state = Rc::new(Crash {
        instance: instance.clone(),
        exit_code,
        cause,
        crash,
        log,
        system,
        mods,
        file,
        run,
        sent_once: Cell::new(false),
        panel: RefCell::new(None),
        message,
        include_log,
    });
    {
        let state = state.clone();
        ui.on_action(send, move |ui, _| {
            let report = state.report(ui);
            state.sent_once.set(true);
            ui.set_disable(send, true);
            ui.set_text(status, "Sending...");
            let news = crate::app::app().net.news.clone();
            let state = state.clone();
            widgets::background(ui, move || news.send_report(&report).map_err(|e| e.to_string()), move |ui, result| match result {
                Ok(id) => {
                    ui.set_text(status, &format!("Thanks! Your report (#{id}) reached the Velo team."));
                    ui.set_text(send, "Sent");
                    mark_handled(state.file.as_deref());
                }
                Err(e) => {
                    state.sent_once.set(false);
                    ui.set_disable(send, false);
                    ui.set_text(status, &format!("Couldn't send it: {e}"));
                }
            });
        });
    }
    let boxes = ui.vbox(6.0, &[include_log, auto_send]);
    let root = ui.vbox(14.0, &[header, ask, message, boxes, what, actions, status]);
    let handle: Rc<RefCell<Option<DialogHandle>>> = Rc::default();
    // Velo Doctor: what crashed it in plain words, fixes - and after fixing, straight back into the game
    let diagnose: crate::screens::doctor_panel::Diagnose = {
        let (env, instance, crash, log) = (env.clone(), instance.clone(), state.crash.clone(), state.log.clone());
        Arc::new(move || {
            velo_doctor::doctor::after_crash(&Context::new(env.clone()), &instance, crash.as_deref(), log.as_deref(), exit_code).map_err(|e| e.to_string())
        })
    };
    let diagnosis: Result<Diagnosis, String> = diagnose();
    match diagnosis {
        Ok(d) => {
            let host = Host {
                fixed: {
                    let (state, handle, relaunch) = (state.clone(), handle.clone(), relaunch.clone());
                    Rc::new(move |ui, _| {
                        // fixed, not reported: no automatic telemetry for this one
                        state.sent_once.set(true);
                        let h = handle.borrow().clone();
                        if let Some(h) = h {
                            h.close(ui);
                        }
                        relaunch(ui, state.instance.clone());
                    })
                },
                report: Rc::new(move |ui, _| {
                    ui.request_focus(message);
                    ui.fire(send);
                }),
                ..Default::default()
            };
            let panel = DoctorPanel::create(ui, &instance, Mode::Crash, Some(d), diagnose, host);
            let findings = crate::screens::doctor_panel::scrolling(ui, panel.node(), 300.0);
            ui.insert(root, 1, findings);
            ui.set_pref_width(root, 640.0);
            // the fix goes bottom right, before Send report
            let fix_all = panel.take_fix_all_button(ui);
            ui.set_min_width(fix_all, USE_PREF_SIZE);
            let at = ui.index_of(actions, send).unwrap_or(0);
            ui.insert(actions, at, fix_all);
            if ui.is_visible(fix_all) {
                ui.remove_class(send, "primary-button");
                ui.add_class(send, "glass-button");
            }
            *state.panel.borrow_mut() = Some(panel);
        }
        // the crash dialog (and its report) must always appear, whatever the Doctor does
        Err(e) => velo_system::log::info(format!("Doctor failed in the crash dialog: {e}")),
    }
    ui.set_padding(root, 6.0);
    // (Java sets 560 after the Doctor's 640, so 560 wins)
    ui.set_pref_width(root, 560.0);
    ui.add_class(root, "crash-dialog");
    let dialog = Dialog { title: "Minecraft crashed".into(), content: Some(root), buttons: vec![ButtonType::close()], ..Default::default() };
    let h = ui.build_dialog(dialog);
    *handle.borrow_mut() = Some(h.clone());
    h.set_on_result(move |ui, _| {
        mark_handled(state.file.as_deref());
        // opt-in telemetry: closing without pressing Send still reports it, grouped by cause
        if !state.sent_once.get() && data::settings(&crate::app::app().env).crash_telemetry {
            let mut report = state.report(ui);
            if let Some(o) = report.as_object_mut() {
                o.insert("auto".into(), json!(true));
            }
            let news = crate::app::app().net.news.clone();
            std::thread::spawn(move || {
                if let Err(e) = news.send_report(&report) {
                    velo_system::log::info(format!("Automatic crash report not sent: {e}"));
                }
            });
        }
    });
    ui.show_dialog(crate::app::app().shell().win, &h);
}

/// `ServerRulesDialog.confirm`: `done(true)` = start. "Turn them off & play" disables the not-allowed mods first.
pub fn server_rules(ui: &mut Ui, check: Check, done: impl FnOnce(&mut Ui, bool) + 'static) {
    let p = check.profile.clone();
    let turn_off = ButtonType::new("Turn them off & play", 'O');
    let anyway = ButtonType::new("Play anyway", 'U');
    let mut buttons = vec![ButtonType::cancel(), anyway.clone()];
    if !check.forbidden.is_empty() {
        buttons.push(turn_off.clone());
    }
    let title = widgets::label(
        ui,
        &if check.forbidden.is_empty() { format!("{} recommends some mods", p.name) } else { format!("{} doesn't allow some of your mods", p.name) },
        &["error-dialog-title"],
    );
    let body = ui.vbox(8.0, &[title]);
    if !check.forbidden.is_empty() {
        let head = widgets::label(ui, "Not allowed there - you could get banned:", &["rules-head"]);
        ui.add(body, head);
        for hit in &check.forbidden {
            let rule = if hit.rule.eq_ignore_ascii_case(&hit.mod_name) { String::new() } else { format!("  ({})", hit.rule) };
            let l = widgets::label(ui, &format!("\u{2022}  {}{rule}", hit.mod_name), &["rules-bad"]);
            ui.add(body, l);
        }
    }
    if !check.missing.is_empty() {
        let head = widgets::label(ui, "Recommended there:", &["rules-head"]);
        ui.add(body, head);
        for rule in &check.missing {
            let l = widgets::label(ui, &format!("\u{2022}  {}", rule.label), &["rules-good"]);
            ui.add(body, l);
        }
    }
    if let Some(note) = p.note.as_ref().filter(|n| !n.trim().is_empty()) {
        let note = widgets::label(ui, note, &["t-muted"]);
        ui.set_wrap_text(note, true);
        ui.add(body, note);
    }
    let disclaimer = widgets::label(ui, "These rules are collected by Velo and can be wrong - you can always play anyway.", &["t-muted"]);
    ui.set_wrap_text(disclaimer, true);
    let hide = ui.check_box(&format!("Don't warn me for {} again", p.name));
    ui.add_all(body, &[disclaimer, hide]);
    ui.set_padding(body, 6.0);
    ui.set_pref_width(body, 460.0);
    let dialog = Dialog { title: format!("{} - mod rules", p.name), content: Some(body), buttons, ..Default::default() };
    let handle = ui.build_dialog(dialog);
    let done = RefCell::new(Some(done));
    handle.set_on_result(move |ui, answer| {
        if ui.is_selected(hide) {
            server_profiles::hide(&crate::app::app().env, &p.id);
        }
        let go = if answer.as_ref() == Some(&turn_off) {
            for hit in &check.forbidden {
                let name = hit.file.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
                // stays on if it fails; the game starts anyway
                let _ = std::fs::rename(&hit.file, hit.file.with_file_name(format!("{name}.disabled")));
            }
            true
        } else {
            answer.as_ref() == Some(&anyway)
        };
        if let Some(done) = done.borrow_mut().take() {
            done(ui, go);
        }
    });
    ui.show_dialog(crate::app::app().shell().win, &handle);
}

#[cfg(test)]
mod tests {
    #[test]
    fn exit_zero_after_render_thread_death_is_a_crash() {
        let crashed = "[19:19:00] [Render thread/INFO]: Checking mod updates...\n[19:19:00] [Render thread/ERROR]: Uncaught exception in thread \"Render thread\"\njava.lang.NullPointerException: Cannot invoke \"String.equals(Object)\"\n\tat knot//net.minecraft.class_129.method_584(class_129.java:127)\n[19:19:00] [Ixeris Event Polling Thread/INFO]: Exiting event polling thread.";
        assert!(super::uncaught_game_crash(crashed));
        let clean = "[19:19:00] [Render thread/INFO]: Stopping!\n[19:19:01] [Render thread/INFO]: Velo Client: saved";
        assert!(!super::uncaught_game_crash(clean));
        // a background thread's error long before a normal quit doesn't count
        let mut old = String::from("[1] [Thread-5/ERROR]: Uncaught exception in thread \"Render thread\"\n");
        for i in 0..60 {
            old.push_str(&format!("[{i}] [Render thread/INFO]: line\n"));
        }
        assert!(!super::uncaught_game_crash(&old));
    }
}

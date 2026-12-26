//! `ui/LauncherErrors`: when something breaks in the launcher itself, a small card offers a bug report (once per distinct
//! error); the report form is its own window. Here an "error" is a panic.

use crate::widgets;
use serde_json::{json, Value};
use std::collections::HashSet;
use std::sync::Mutex;
use velo_system::update_reports::redact_secrets;
use velo_ui::prelude::*;

/// A caught panic: Java's exception class, message and stack trace.
#[derive(Clone, Debug)]
pub struct Failure {
    pub kind: String,
    pub message: Option<String>,
    pub details: String,
}

static SHOWN: Mutex<Option<HashSet<String>>> = Mutex::new(None);

thread_local! {
    /// Where this thread's last panic happened, with its stack (only filled while a start-up step runs).
    static LAST: std::cell::RefCell<String> = const { std::cell::RefCell::new(String::new()) };
    static STARTING: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
}

/// `startLauncher`'s try / catch: runs a start-up step; a panic in it comes back as a [`Failure`] for the report form.
pub fn guard_startup(step: impl FnOnce()) -> Result<(), Failure> {
    let previous = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        previous(info);
        // the hook stays (`install` wraps it from inside the step): after start-up it only passes panics on
        if !STARTING.with(std::cell::Cell::get) {
            return;
        }
        let place = info.location().map(|l| format!("{}:{}", l.file(), l.line())).unwrap_or_default();
        let stack = format!("panic at {place}\n{}", std::backtrace::Backtrace::force_capture());
        LAST.with(|l| *l.borrow_mut() = stack);
    }));
    // what a half-built start leaves behind is only shown, never worked with further
    STARTING.with(|s| s.set(true));
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(step));
    STARTING.with(|s| s.set(false));
    result.map_err(|payload| {
        let message = payload
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| payload.downcast_ref::<String>().cloned());
        velo_system::log::info(format!("The launcher couldn't finish starting: {}", message.as_deref().unwrap_or("")));
        let details = format!("{}\n{}", message.as_deref().unwrap_or(""), LAST.with(|l| l.borrow().clone()));
        Failure { kind: "Panic".into(), message, details }
    })
}

/// Catches panics on every thread from now on (they are still reported as before). A panic on the UI thread is caught by
/// the window loop like an exception in a JavaFX handler: the launcher stays up and offers the card. A panic on a
/// background thread only ends that job (the launcher keeps working): it is logged with the thread's name, no card.
pub fn install(ui: &mut Ui) {
    static INSTALLED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
    if INSTALLED.swap(true, std::sync::atomic::Ordering::SeqCst) {
        return;
    }
    let handle = Mutex::new(ui.handle());
    let ui_thread = std::thread::current().id();
    let previous = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        previous(info);
        let message = info
            .payload()
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| info.payload().downcast_ref::<String>().cloned());
        let place = info.location().map(|l| format!("{}:{}", l.file(), l.line())).unwrap_or_default();
        let thread = std::thread::current();
        let on_ui = thread.id() == ui_thread;
        let thread_name = if on_ui { "UI".to_string() } else { format!("background '{}'", thread.name().unwrap_or("unnamed")) };
        velo_system::log::info(format!("Launcher panic on the {thread_name} thread at {place}: {}", message.as_deref().unwrap_or("")));
        if !on_ui {
            return;
        }
        // the UI thread's own panics are caught by the window loop (velo-ui `Guarded`), but not while a start-up step runs
        if STARTING.with(std::cell::Cell::get) {
            return;
        }
        let failure = Failure {
            kind: "Panic".into(),
            details: format!("panic at {place}: {}\n{}", message.as_deref().unwrap_or(""), std::backtrace::Backtrace::force_capture()),
            message,
        };
        let key = format!("{}@{place}", failure.kind);
        let fresh = SHOWN.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashSet::new).insert(key);
        if fresh {
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| show_card(ui, failure));
        }
    }));
}

/// "Something went wrong - Send bug report", bottom right.
pub fn show_card(ui: &mut Ui, failure: Failure) {
    let layers = crate::app::app().shell().layers;
    let title = widgets::label(ui, "Something went wrong", &["t-strong"]);
    let text = widgets::label(ui, "The launcher hit an error. Sending a report helps us fix it.", &["t-muted"]);
    ui.set_wrap_text(text, true);
    let send = widgets::button(ui, "Send bug report", &["primary-button", "button-sm"]);
    let dismiss = widgets::button(ui, "Dismiss", &["ghost-button", "button-sm"]);
    let actions = ui.hbox(8.0, &[send, dismiss]);
    let glyph = icons::icon(ui, "bug", 18.0, Rgba::web("#FF7A7E"));
    let badge = ui.stack(&[glyph]);
    ui.set_min_size(badge, 36.0, 36.0);
    ui.set_max_size(badge, 36.0, 36.0);
    ui.set_style(badge, "-fx-background-color: rgba(255,90,95,0.14); -fx-background-radius: 10;");
    let texts = ui.vbox(4.0, &[title, text, actions]);
    ui.set_margin(actions, (6.0, 0.0, 0.0, 0.0));
    let card = ui.hbox(12.0, &[badge, texts]);
    ui.add_class(card, "card");
    ui.set_padding(card, (14.0, 16.0, 14.0, 14.0));
    ui.set_max_size(card, 380.0, USE_PREF_SIZE);
    ui.set_style(card, "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 24, 0.2, 0, 8);");
    ui.set_child_alignment(card, Pos::BottomRight);
    ui.set_margin(card, (0.0, 24.0, 110.0, 0.0));
    ui.add(layers, card);
    ui.on_action(dismiss, move |ui, _| {
        ui.remove(layers, card);
        ui.dispose(card);
    });
    ui.on_action(send, move |ui, _| {
        ui.remove(layers, card);
        ui.dispose(card);
        show_report_dialog(ui, failure.clone(), false);
    });
}

fn log_tail(env: &velo_core::env::Env, count: usize) -> String {
    match std::fs::read(env.app_dir().join("logs").join("launcher.log")) {
        Ok(bytes) => {
            let text = String::from_utf8_lossy(&bytes);
            let all: Vec<&str> = text.lines().collect();
            all[all.len().saturating_sub(count)..].join("\n")
        }
        Err(e) => format!("(log unreadable: {e})"),
    }
}

fn report(env: &velo_core::env::Env, failure: &Failure, message: &str, include_log: bool, startup: bool) -> Value {
    let mut title = format!("{}{}", if startup { "Launcher didn't start: " } else { "Launcher error: " }, failure.kind);
    if let Some(m) = &failure.message {
        title.push_str(&format!(" - {m}"));
    }
    let mut report = json!({
        "kind": "bug",
        "source": "launcher",
        "title": title,
        "message": message,
        "system": {"version": env.app_version, "os": format!("{} {}", velo_system::platform::os_name(), velo_system::platform::os_version()), "java": "none (Rust launcher)"},
        "crash": failure.details,
    });
    if include_log {
        let mut log = log_tail(env, 400);
        let panics = velo_system::log::recent_panics(&env.app_dir().join("logs"), &log);
        if !panics.is_empty() {
            log = format!("==== Earlier launcher errors ====\n{panics}\n\n==== Launcher log ====\n{log}");
        }
        report["log"] = json!(redact_secrets(&log));
    }
    report
}

/// A small report form: what were you doing, include the log, send. In its own window.
pub fn show_report_dialog(ui: &mut Ui, failure: Failure, startup: bool) {
    let app = crate::app::app();
    let heading = widgets::label(ui, if startup { "Velo Launcher couldn't start" } else { "Send a bug report" }, &["t-title-sm"]);
    let sub = widgets::label(
        ui,
        if startup { "Something broke while it was opening. Send us a report and we'll fix it." } else { "Tell us what you were doing - the error details are attached." },
        &["t-muted"],
    );
    ui.set_wrap_text(sub, true);
    let message = ui.text_area("");
    ui.set_prompt_text(message, "What were you doing? (optional)");
    ui.set_pref_row_count(message, 3);
    ui.set_wrap_text(message, true);
    let include_log = ui.check_box("Include the launcher log");
    ui.set_selected(include_log, true);
    let details = ui.text_area(&failure.details);
    ui.set_editable(details, false);
    ui.set_pref_row_count(details, 6);
    ui.set_style(details, "-fx-font-family: 'Geist Mono Medium'; -fx-font-size: 11px;");
    let status = widgets::label(ui, "", &["t-muted"]);
    ui.set_wrap_text(status, true);
    let send = widgets::button(ui, "Send report", &["primary-button"]);
    let logs = widgets::button(ui, "Open logs folder", &["ghost-button"]);
    let dir = app.env.app_dir().join("logs");
    ui.on_action(logs, move |_, _| widgets::open_external(&dir.to_string_lossy()));
    let close = widgets::button(ui, if startup { "Quit" } else { "Close" }, &["ghost-button"]);
    let spacer = widgets::hspacer(ui);
    let actions = ui.hbox(8.0, &[logs, spacer, close, send]);
    let details_label = ui.label("Error details");
    let root = ui.vbox(12.0, &[heading, sub, message, include_log, details_label, details, status, actions]);
    ui.set_padding(root, 22.0);
    ui.add_class(root, "root");
    ui.set_style(root, "-fx-background-color: #121216;");
    let spec = WindowSpec { title: "Send a bug report".into(), width: 560.0, height: if startup { 520.0 } else { 500.0 }, ..Default::default() };
    let win = ui.create_window(spec, root);
    ui.on_action(close, move |ui, _| {
        ui.close_window(win);
        if startup {
            ui.exit();
        }
    });
    ui.on_action(send, move |ui, _| {
        ui.set_disable(send, true);
        ui.set_text(status, "Sending...");
        let app = crate::app::app();
        let text = ui.get_text(message).trim().to_string();
        let report = report(&app.env, &failure, &text, ui.is_selected(include_log), startup);
        let news = app.net.news.clone();
        widgets::background(ui, move || news.send_report(&report).map_err(|e| e.to_string()), move |ui, result| {
            if !ui.exists(send) {
                return;
            }
            match result {
                Ok(id) => {
                    ui.set_text(status, &format!("Thanks! Your report (#{id}) reached the Velo team."));
                    ui.set_text(send, "Sent");
                }
                Err(e) => {
                    ui.set_disable(send, false);
                    ui.set_text(status, &format!("Couldn't send it: {e}"));
                }
            }
        });
    });
}

//! `TestingView.maybeShowWhatsNew` / `showUpdateReady`: the cards over the launcher after a tester update.

use super::{long_of, str_of};
use crate::app::app;
use crate::widgets;
use serde_json::Value;
use std::rc::Rc;
use velo_ui::prelude::*;

fn dim_with(ui: &mut Ui, card: NodeId, max_width: f64) -> NodeId {
    ui.add_class(card, "tester-popup");
    ui.set_max_width(card, max_width);
    ui.set_max_height(card, USE_PREF_SIZE);
    let dim = ui.stack(&[card]);
    ui.add_class(dim, "tester-dim");
    ui.add(app().shell().layers, dim);
    dim
}

fn remove(ui: &mut Ui, dim: NodeId) {
    if ui.exists(dim) {
        ui.dispose(dim);
    }
}

/// After a tester update: what's new in the build you're now on, once per build (a card over the launcher).
pub fn maybe_show_whats_new(ui: &mut Ui) {
    let version = crate::VERSION.to_string();
    let marker = app().env.config().join(format!("tester-seen-{version}"));
    if marker.exists() {
        return;
    }
    let tester = app().net.tester.clone();
    let v = version.clone();
    widgets::background(
        ui,
        move || {
            let builds = tester.builds().ok()?;
            builds.as_array()?.iter().find(|b| str_of(b, "version") == v && b.get("notes").is_some_and(|n| !n.is_null())).map(|b| b["notes"].clone())
        },
        move |ui, notes| {
            let Some(notes) = notes else { return };
            if let Some(dir) = marker.parent() {
                let _ = std::fs::create_dir_all(dir);
            }
            let _ = std::fs::write(&marker, "1");
            show_whats_new(ui, &version, &notes);
        },
    );
}

fn show_whats_new(ui: &mut Ui, version: &str, notes: &Value) {
    let badge = widgets::label(ui, &format!("TESTER BUILD {version}"), &["tester-badge"]);
    let heading = if notes.get("title").is_some() { str_of(notes, "title") } else { "What's new".to_string() };
    let title = widgets::label(ui, &heading, &["tester-popup-title"]);
    ui.set_wrap_text(title, true);
    let body = ui.vbox(6.0, &[]);
    for c in notes.get("changes").and_then(Value::as_array).into_iter().flatten().take(8) {
        let l = widgets::label(ui, &format!("\u{2022}  {}", c.as_str().unwrap_or_default()), &["tester-change"]);
        ui.set_wrap_text(l, true);
        ui.add(body, l);
    }
    let tests = notes.get("test").and_then(Value::as_array).map_or(0, Vec::len);
    let line = if tests == 0 { String::new() } else { format!("{tests} {} to test in this build.", if tests == 1 { "thing" } else { "things" }) };
    let test_line = widgets::label(ui, &line, &["t-strong"]);
    let open = widgets::button(ui, if tests == 0 { "Open Testing" } else { "Start testing" }, &["primary-button"]);
    let later = widgets::button(ui, "Later", &["ghost-button"]);
    let buttons = ui.hbox(10.0, &[later, open]);
    ui.set_alignment(buttons, Pos::CenterRight);
    let card = ui.vbox(14.0, &[badge, title, body, test_line, buttons]);
    let dim = dim_with(ui, card, 520.0);
    ui.on_action(later, move |ui, _| remove(ui, dim));
    ui.on_action(open, move |ui, _| {
        remove(ui, dim);
        super::open(&app(), ui);
        super::to_front(ui);
    });
}

/// Once per start: a newer tester build is downloaded in the background; when it is ready, the restart card shows.
pub fn check_update(app_: &Rc<crate::app::App>, ui: &mut Ui) {
    thread_local! {
        static CHECKED: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
    }
    if CHECKED.with(|c| c.replace(true)) {
        return;
    }
    let updater = app_.updater.clone();
    let handle = std::sync::Mutex::new(ui.handle());
    let _ = std::thread::Builder::new().name("velo-tester-update".into()).spawn(move || {
        let result = velo_system::tester_update::check(&updater, &|_| {}, &|_| {});
        if result.ready {
            let newest = result.newest;
            handle.lock().unwrap_or_else(|e| e.into_inner()).run_later(move |ui| {
                crate::app::app().shell().nav_rail.set_highlight(ui, "testing", true);
                show_update_ready(ui, velo_system::tester_update::ready_version(), newest.as_ref());
            });
        }
    });
}

/// A newer tester build was downloaded in the background: restart now or later.
fn show_update_ready(ui: &mut Ui, version: Option<String>, build: Option<&Value>) {
    let Some(version) = version else { return };
    let notes = build.and_then(|b| b.get("notes")).filter(|n| n.is_object()).cloned().unwrap_or(Value::Null);
    let badge = widgets::label(ui, "NEW TESTER BUILD", &["tester-badge"]);
    let heading = if notes.get("title").is_some() { format!("{version}  \u{b7}  {}", str_of(&notes, "title")) } else { version };
    let title = widgets::label(ui, &heading, &["tester-popup-title"]);
    ui.set_wrap_text(title, true);
    let text = widgets::label(ui, "It's downloaded. Restart to start it - the launcher closes and opens again by itself.", &["settings-row-hint"]);
    ui.set_wrap_text(text, true);
    let restart = widgets::button(ui, "Restart now", &["primary-button"]);
    let later = widgets::button(ui, "Later", &["ghost-button"]);
    let buttons = ui.hbox(10.0, &[later, restart]);
    ui.set_alignment(buttons, Pos::CenterRight);
    let card = ui.vbox(14.0, &[badge, title, text, buttons]);
    let dim = dim_with(ui, card, 480.0);
    ui.on_action(later, move |ui, _| remove(ui, dim));
    ui.on_action(restart, move |_, _| velo_system::tester_update::restart_now(&app().updater));
    let _ = long_of;
}

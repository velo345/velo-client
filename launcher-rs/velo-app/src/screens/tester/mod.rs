//! `ui/TesterWindow` (the Velo Client Tester's own window) and `ui/TestingView`'s start-up cards (what's new, update
//! ready). The in-launcher Testing page of Java is not reached any more: the nav row opens the window.

use serde_json::Value;

pub mod lists;
pub mod popups;
pub mod report;
pub mod window;

pub use window::{open, show, to_front, window};

/// A string field of a JSON object ("" when missing or null).
pub(crate) fn str_of(o: &Value, key: &str) -> String {
    match o.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Null) | None => String::new(),
        Some(other) => other.to_string(),
    }
}

pub(crate) fn long_of(o: &Value, key: &str) -> i64 {
    o.get(key).and_then(Value::as_f64).map_or(0, |v| v as i64)
}

/// `DateTimeFormatter.ofPattern("dd.MM. HH:mm")` in the local zone.
pub(crate) fn time(millis: i64) -> String {
    use chrono::TimeZone;
    chrono::Local.timestamp_millis_opt(millis).single().map_or_else(String::new, |t| t.format("%d.%m. %H:%M").to_string())
}

/// Written once the Tester window was opened on this build; until then the bug in the dock lights up.
fn marker(app: &crate::app::App) -> std::path::PathBuf {
    app.env.config().join(format!("tester-opened-{}", crate::VERSION))
}

/// A tester build whose window was not opened yet.
pub fn unopened(app: &crate::app::App) -> bool {
    app.env.dev && !marker(app).exists()
}

fn mark_opened(app: &crate::app::App, ui: &mut velo_ui::prelude::Ui) {
    let _ = std::fs::create_dir_all(app.env.config());
    let _ = std::fs::write(marker(app), "1");
    app.shell().nav_rail.set_highlight(ui, "testing", false);
}

/// `Runnable` that starts the tester launcher's start-up work once connected (`LauncherApp.testerStartup`).
pub fn startup(app: &std::rc::Rc<crate::app::App>, ui: &mut velo_ui::prelude::Ui) {
    popups::maybe_show_whats_new(ui);
    popups::check_update(app, ui);
}

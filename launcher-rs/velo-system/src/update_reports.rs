//! `launch/UpdateReports`: failed updates report themselves - quietly, once per run and reason.

use crate::platform;
use crate::update_service::{write_update_log, Updater};
use crate::app_update;
use serde_json::{json, Value};
use std::collections::HashSet;
use std::sync::Mutex;

pub use crate::scrub::redact_secrets;

static SENT: Mutex<Option<HashSet<String>>> = Mutex::new(None);

/// The last `lines` lines of update.log.
pub fn tail(updater: &Updater, lines: usize) -> String {
    match std::fs::read_to_string(updater.log_file()) {
        Ok(text) => {
            let all: Vec<&str> = text.lines().collect();
            all[all.len().saturating_sub(lines)..].join("\n")
        }
        Err(e) => format!("(update.log unreadable: {e})"),
    }
}

/// The report as it is sent.
pub fn report(updater: &Updater, what: &str, to_version: &str, error: Option<&anyhow::Error>) -> Value {
    let env = &updater.env;
    let mut message = "Automatic report from the launcher's updater.".to_string();
    if let Some(error) = error {
        message.push_str("\n\n");
        message.push_str(&app_update::describe(error));
    }
    let install = updater.install.as_ref();
    json!({
        "kind": "bug",
        "source": "launcher",
        "area": "updater",
        "title": format!("Updater: {what} ({} -> {to_version})", env.app_version),
        "message": message,
        "system": {
            "Velo Launcher": format!("{}{}", env.app_version, if env.dev { " (dev)" } else { "" }),
            "OS": format!("{} {} ({})", platform::os_name(), platform::os_version(), platform::os_arch()),
            "Java (launcher)": "native",
            "Install": install.map_or_else(|| "null".into(), |i| i.exe.display().to_string()),
            "Hopped from": install.and_then(|i| i.hop.clone()).unwrap_or_else(|| "null".into()),
        },
        "log": redact_secrets(&tail(updater, 400)),
    })
}

/// In the background; never blocks or fails the update itself.
pub fn send(updater: &Updater, what: &str, to_version: &str, error: Option<&anyhow::Error>) {
    if !SENT.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashSet::new).insert(what.to_string()) {
        return;
    }
    let report = report(updater, what, to_version, error);
    let server = updater.server.clone();
    let updates = updater.updates_dir();
    let what = what.to_string();
    std::thread::Builder::new()
        .name("velo-update-report".into())
        .spawn(move || match server.send_report(&report) {
            Ok(id) => write_update_log(&updates, &format!("[report] sent update report {id}: {what}")),
            Err(e) => write_update_log(&updates, &format!("[report] couldn't send the update report ({e})")),
        })
        .ok();
}

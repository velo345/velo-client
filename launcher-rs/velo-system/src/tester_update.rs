//! `launch/TesterUpdate`: the tester launcher updates itself from the Velo server.

use crate::update_service::{compare, Updater};
use crate::{app_update, log};
use serde_json::Value;
use std::sync::Mutex;

/// What a check found: the newest build, and whether it's ready to start.
#[derive(Clone, Debug, Default)]
pub struct Result {
    pub newest: Option<Value>,
    pub newer: bool,
    pub ready: bool,
    pub problem: Option<String>,
}

static INSTALLED: Mutex<Option<String>> = Mutex::new(None);

/// The tester build waiting for a restart (unpacked this session).
pub fn ready_version() -> Option<String> {
    INSTALLED.lock().unwrap_or_else(|e| e.into_inner()).clone()
}

fn found(newest: &Value, newer: bool, ready: bool, problem: Option<String>) -> Result {
    Result { newest: Some(newest.clone()), newer, ready, problem }
}

/// Blocking: lists the builds and, when there's a newer one, downloads and unpacks it.
pub fn check(updater: &Updater, status: &dyn Fn(&str), progress: &dyn Fn(f64)) -> Result {
    let nothing = |problem: Option<String>| Result { problem, ..Default::default() };
    if !updater.env.dev {
        return nothing(Some("Not a tester build".into()));
    }
    // the engine switch: the policy answer (testerEngine) is cached for the next start - a tester build runs no other update check
    updater.policy();
    let builds = match updater.server.tester_builds() {
        Ok(builds) => builds,
        Err(e) => return nothing(Some(if e.status == 404 { "not-tester".into() } else { e.message })),
    };
    let Some(newest) = builds.first() else {
        return nothing(None);
    };
    let Some(version) = newest.get("version").and_then(Value::as_str) else {
        return nothing(None);
    };
    if compare(version, &updater.env.app_version).is_le() {
        return found(newest, false, false, None);
    }
    let unpacked = app_update::plain_name(version).is_ok() && app_update::binary_of(&app_update::root(updater).join(version)).is_some();
    if ready_version().as_deref() == Some(version) || unpacked {
        *INSTALLED.lock().unwrap_or_else(|e| e.into_inner()) = Some(version.into());
        return found(newest, true, true, None);
    }
    let suffix = app_update::zip_suffix(updater.os);
    let zip = newest.get("files").and_then(Value::as_array).into_iter().flatten().rev().find_map(|f| {
        let name = f.get("name")?.as_str()?;
        name.ends_with(&suffix).then(|| (name.to_string(), f.get("size").and_then(Value::as_i64).unwrap_or(0)))
    });
    let Some((name, size)) = zip else {
        return found(newest, true, false, Some(format!("This build isn't out for {} yet", app_update::platform(updater.os))));
    };
    let done = (|| -> anyhow::Result<()> {
        app_update::plain_name(&name)?;
        let zip = updater.updates_dir().join(&name);
        std::fs::create_dir_all(updater.updates_dir())?;
        status(&format!("Downloading tester build {version}..."));
        updater.server.tester_download(version, &name, size, &zip, progress)?;
        app_update::install_zip(updater, &zip, version, status)
    })();
    match done {
        Ok(()) => {
            *INSTALLED.lock().unwrap_or_else(|e| e.into_inner()) = Some(version.into());
            log::info(format!("Tester build {version} unpacked - starts with the next launch"));
            found(newest, true, true, None)
        }
        Err(e) => {
            log::warn("Tester update failed", Some(&e));
            found(newest, true, false, Some(e.to_string()))
        }
    }
}

/// Starts the launcher again (it then runs the unpacked build). The caller quits about 600 ms later.
pub fn restart_now(updater: &Updater) {
    updater.relaunch();
}

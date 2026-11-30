//! What `LauncherApp.checkForUpdates` / `backgroundUpdate`, `ui/UpdateDialog` and `ui/RepairDialog` decide
//! around [`Updater`], without the widgets.

use crate::platform::Os;
use crate::update_service::{Policy, Progress, Release, Status, Transfer, Updater};
use crate::{log, system_health};
use anyhow::Result;
use std::collections::HashSet;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

/// Launchers left open for days still get updates.
pub const CHECK_EVERY: Duration = Duration::from_secs(3 * 3600);

#[derive(Debug, Default)]
pub struct Checked {
    /// An update that was started didn't arrive (once per run): shown as "Update didn't install".
    pub didnt_install: Option<String>,
    /// Something new to offer.
    pub available: Option<Release>,
    /// The owner marked this version as too old: Play asks to update first.
    pub required: Option<Policy>,
    /// Run [`background_update`] with `available`.
    pub background: bool,
    /// For the Settings row (manual checks).
    pub status: String,
}

static RESULT_CHECKED: AtomicBool = AtomicBool::new(false);

/// Blocking. `manual`: from Settings. Tester builds never replace themselves with a release
/// (see [`crate::tester_update`]).
pub fn check_for_updates(updater: &Updater, manual: bool) -> Checked {
    let env = &updater.env;
    if env.dev {
        return Checked { status: format!("Tester build {} - updates come through the Testing page", env.app_version), ..Default::default() };
    }
    let mut out = Checked::default();
    // the first check after a start: did an update started last time arrive?
    if !RESULT_CHECKED.swap(true, Ordering::SeqCst) {
        out.didnt_install = updater.after_restart();
    }
    let release = match updater.check() {
        Ok(release) => release,
        Err(e) => {
            log::info(format!("Update check failed: {e}"));
            out.status = "Couldn't reach GitHub - try again later".into();
            return out;
        }
    };
    let policy = updater.policy();
    let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(&env.root));
    out.background =
        !manual && release.anything() && settings.auto_update && updater.packaged() && !policy.required(&env.app_version);
    out.status = if !release.anything() {
        format!("You're up to date (v{})", env.app_version)
    } else if release.launcher_newer {
        format!("Version {} is available", release.version)
    } else {
        "A newer mod build is available".into()
    };
    out.available = release.anything().then_some(release);
    out.required = (policy.required(&env.app_version) && out.available.is_some()).then_some(policy);
    out
}

#[derive(Debug, PartialEq, Eq)]
pub enum Background {
    /// "Restart to update" can be offered.
    LauncherReady,
    /// New mod jars are installed; the next game start uses them.
    ModsInstalled,
    Nothing,
}

static BACKGROUND: AtomicBool = AtomicBool::new(false);

/// Automatic updates: new mod builds install right away, the new launcher is prepared in the background.
pub fn background_update(updater: &Updater, release: &Release, progress: Progress) -> Background {
    if BACKGROUND.swap(true, Ordering::SeqCst) {
        return Background::Nothing;
    }
    let outcome = (|| -> Result<Background> {
        // only the Minecraft versions this player's profiles use; the rest come when needed
        let used: HashSet<String> = velo_core::store::load_instances(&velo_core::paths::Layout::new(&updater.env.root))
            .into_iter()
            .filter_map(|i| i.mc_version)
            .collect();
        let mut mods = release.clone();
        mods.mod_assets.retain(|(key, _)| used.contains(&key.replace("-addons", "")));
        mods.app_zip = None;
        if !mods.mod_assets.is_empty() {
            updater.install_mod_updates(&mods, &|_| {}, progress)?;
            let keys: Vec<&str> = mods.mod_assets.iter().map(|(k, _)| k.as_str()).collect();
            log::info(format!("Background update: mod build {} for [{}]", release.version, keys.join(", ")));
        }
        Ok(if release.launcher_newer && updater.prepare_launcher(release, progress)? {
            Background::LauncherReady
        } else if !mods.mod_assets.is_empty() {
            Background::ModsInstalled
        } else {
            Background::Nothing
        })
    })();
    BACKGROUND.store(false, Ordering::SeqCst);
    outcome.unwrap_or_else(|e| {
        // the bell still offers the update by hand
        log::info(format!("Background update didn't finish: {e}"));
        updater.log(&format!("[prepare] background update didn't finish: {e}"));
        Background::Nothing
    })
}

/// How the update dialog ends.
#[derive(Debug, PartialEq, Eq)]
pub enum Outcome {
    /// Show `status`, wait about 800 ms, quit the launcher.
    Quit { status: Option<String> },
    /// Stay open and show `status`.
    Done { status: String },
}

/// `UpdateDialog`'s "Update": the mod jars, then the launcher; relaunches where the package manager replaced
/// the files.
pub fn run_update(updater: &Updater, release: &Release, status: Status, progress: Progress) -> Result<Outcome> {
    let launcher = release.launcher_newer && release.installer.is_some();
    if !release.mod_assets.is_empty() {
        updater.install_mod_updates(release, status, progress)?;
    }
    if launcher && updater.run_installer(release, status, progress)? {
        let line = match updater.os {
            Os::Windows => "Installing - Velo Client closes and starts again by itself when it's done.",
            Os::Mac { .. } => "Drag Velo Client Launcher into Applications (replace the old one) - Velo Client closes.",
            Os::Linux { .. } => "Installed - restarting Velo Client...",
        };
        if matches!(updater.os, Os::Linux { .. }) {
            updater.relaunch();
        }
        return Ok(Outcome::Quit { status: Some(line.into()) });
    }
    let done = if launcher && updater.handed_to_package_app.load(Ordering::SeqCst) {
        "Opened the update in your package installer - install it there, then start Velo again.".into()
    } else if launcher {
        format!("Mod updated. This system has no launcher installer - get it from {}", release.page_url)
    } else if !updater.packaged() {
        "Mods updated. This launcher runs from the source folder - update it with git pull.".into()
    } else {
        "Done - your next game launch uses the new build.".into()
    };
    Ok(Outcome::Done { status: done })
}

/// The warnings worth a dialog before a launch (`LauncherApp`'s pre-launch check).
pub fn prelaunch_warnings(updater: &Updater, instance: &velo_core::instance::Instance) -> Vec<system_health::Finding> {
    system_health::warnings(&updater.env, &system_health::check(&updater.env, Some(instance)))
}

/// "12.3 / 98.0 MB  ·  4.2 MB/s  ·  about 20 s left" (+ the attempt when it's a retry).
pub fn describe(t: &Transfer) -> String {
    use velo_core::memory::fixed;
    let mut out = fixed(t.done as f64 / 1_048_576.0, 1);
    if t.total > 0 {
        out.push_str(&format!(" / {}", fixed(t.total as f64 / 1_048_576.0, 1)));
    }
    out.push_str(" MB");
    if t.bytes_per_second > 0.0 {
        out.push_str(&format!("  \u{b7}  {} MB/s", fixed(t.bytes_per_second / 1_048_576.0, 1)));
        if t.total > 0 {
            let left = ((t.total - t.done) as f64 / t.bytes_per_second).ceil() as i64;
            let left = if left >= 90 { format!("{} min", (left + 30) / 60) } else { format!("{left} s") };
            out.push_str(&format!("  \u{b7}  about {left} left"));
        }
    }
    if t.attempt > 1 {
        out.push_str(&format!("  \u{b7}  try {}", t.attempt));
    }
    out
}

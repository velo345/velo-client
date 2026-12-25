//! `LauncherLog`: `logs/launcher.log`, the previous run's kept as `launcher.log.1`. Lines written here carry the
//! `[HH:mm:ss.SSS]` prefix; velo-core's own lines go to the same file.

use crate::platform::{self, LocalTime};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

static FILE: Mutex<Option<PathBuf>> = Mutex::new(None);

/// Idempotent: only the first call rotates the log and writes the header.
pub fn install(logs: &Path, version: &str) {
    {
        let mut file = FILE.lock().unwrap_or_else(|e| e.into_inner());
        if file.is_some() {
            return;
        }
        let log = logs.join("launcher.log");
        let rotated = std::fs::create_dir_all(logs).and_then(|_| {
            if log.exists() {
                std::fs::rename(&log, logs.join("launcher.log.1"))?;
            }
            std::fs::File::create(&log).map(drop)
        });
        if let Err(e) = rotated {
            // a launcher that can't write its own log still runs
            eprintln!("{e}");
            return;
        }
        *file = Some(log.clone());
        velo_core::log::open(log);
    }
    let default = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |panic| {
        let thread = std::thread::current();
        write(&format!("Uncaught exception on thread {}:", thread.name().unwrap_or("?")), true);
        write(&format!("{panic}\n{}", std::backtrace::Backtrace::force_capture()), true);
        default(panic);
    }));
    let t = LocalTime::now();
    write(
        &format!(
            "==== Velo Client Launcher {version} starting - {:04}-{:02}-{:02}T{} - {} {} - native ====",
            t.year,
            t.month,
            t.day,
            t.clock(),
            platform::os_name(),
            platform::os_version()
        ),
        false,
    );
}

/// The file first: whatever is wrong with the terminal, the line is in the log.
fn write(line: &str, error: bool) {
    if let Some(file) = FILE.lock().unwrap_or_else(|e| e.into_inner()).as_ref() {
        if let Ok(mut out) = std::fs::OpenOptions::new().create(true).append(true).open(file) {
            let _ = writeln!(out, "[{}] {line}", LocalTime::now().clock());
        }
    }
    if error {
        eprintln!("{line}");
    } else {
        println!("{line}");
    }
}

pub fn info(message: impl AsRef<str>) {
    write(&format!("[INFO] {}", message.as_ref()), false);
}

/// A recovered, non-fatal problem. `cause` is "null" when there is none, as in Java.
pub fn warn(message: impl AsRef<str>, cause: Option<&dyn std::fmt::Display>) {
    let cause = cause.map_or_else(|| "null".to_string(), |c| format!("{c:#}"));
    write(&format!("[WARN] {}: {cause}", message.as_ref()), true);
}

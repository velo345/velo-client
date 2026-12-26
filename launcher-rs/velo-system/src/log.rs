//! `LauncherLog`: `logs/launcher.log`, the previous run's kept as `launcher.log.1`. Lines written here carry the
//! `[HH:mm:ss.SSS]` prefix; velo-core's own lines go to the same file.

use crate::platform::{self, LocalTime};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

const PANIC: &str = "Uncaught exception on thread";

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
        // one write, so that lines of other threads can't get in between
        write(&format!("{PANIC} {}:\n{panic}\n{}", thread.name().unwrap_or("?"), std::backtrace::Backtrace::force_capture()), true);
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

/// The last panics of this run and the one before, for a report whose log part (`shown`) doesn't reach back to them.
pub fn recent_panics(logs: &Path, shown: &str) -> String {
    let mut found: Vec<String> = Vec::new();
    for name in ["launcher.log.1", "launcher.log"] {
        let bytes = std::fs::read(logs.join(name)).unwrap_or_default();
        let text = String::from_utf8_lossy(&bytes);
        let mut lines = text.lines().peekable();
        while let Some(line) = lines.next() {
            if !line.contains(PANIC) || shown.contains(line) {
                continue;
            }
            let mut block = line.to_string();
            while let Some(more) = lines.next_if(|l| !l.starts_with('[')) {
                block.push('\n');
                block.push_str(more);
            }
            found.push(block.chars().take(6000).collect());
        }
    }
    found[found.len().saturating_sub(3)..].join("\n")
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

#[cfg(test)]
mod tests {
    #[test]
    fn panics_of_both_runs() {
        let dir = std::env::temp_dir().join(format!("velo-panics-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let old = "[1] [INFO] a\n[2] Uncaught exception on thread worker:\npanicked at src/a.rs:1:2:\nboom\n   0: frame\n[3] [INFO] b\n";
        std::fs::write(dir.join("launcher.log.1"), old).unwrap();
        std::fs::write(dir.join("launcher.log"), "[4] Uncaught exception on thread main:\npanicked at src/b.rs:3:4:\nbang\n").unwrap();
        let all = super::recent_panics(&dir, "");
        assert_eq!(all, "[2] Uncaught exception on thread worker:\npanicked at src/a.rs:1:2:\nboom\n   0: frame\n[4] Uncaught exception on thread main:\npanicked at src/b.rs:3:4:\nbang");
        assert!(!super::recent_panics(&dir, old).contains("boom"), "already in the report");
        let _ = std::fs::remove_dir_all(&dir);
    }
}

//! `LauncherLog`: lines appended to `logs/launcher.log` and echoed to stderr.

use std::io::Write;
use std::path::PathBuf;
use std::sync::Mutex;

static FILE: Mutex<Option<PathBuf>> = Mutex::new(None);

pub fn open(file: PathBuf) {
    if let Some(parent) = file.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    *FILE.lock().unwrap_or_else(|e| e.into_inner()) = Some(file);
}

fn write(level: &str, message: &str) {
    eprintln!("[{level}] {message}");
    if let Some(file) = FILE.lock().unwrap_or_else(|e| e.into_inner()).as_ref() {
        if let Ok(mut out) = std::fs::OpenOptions::new().create(true).append(true).open(file) {
            let _ = writeln!(out, "[{level}] {message}");
        }
    }
}

pub fn info(message: impl AsRef<str>) {
    write("INFO", message.as_ref());
}

pub fn warn(message: impl AsRef<str>) {
    write("WARN", message.as_ref());
}

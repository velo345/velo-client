//! `VELO_PERF=<file>`: a timeline for measuring start, page switches and idle (gate/perf). One line per event,
//! `<epoch ms> <what>`; every drawn frame is a `frame` line with the paint and the swap time in microseconds.
//! Without the variable nothing is written and `mark` costs one atomic load. (Java's counterpart: `-Dvelo.startupProbe`
//! and `-Dvelo.launcherFps`.)

use std::io::Write;
use std::sync::{Mutex, OnceLock};

static SINK: OnceLock<Option<Mutex<std::fs::File>>> = OnceLock::new();

fn sink() -> Option<&'static Mutex<std::fs::File>> {
    SINK.get_or_init(|| {
        let path = std::env::var_os("VELO_PERF")?;
        std::fs::OpenOptions::new().create(true).append(true).open(path).ok().map(Mutex::new)
    })
    .as_ref()
}

pub fn enabled() -> bool {
    sink().is_some()
}

/// Appends `<epoch ms> <what>`.
pub fn mark(what: impl AsRef<str>) {
    let Some(file) = sink() else { return };
    let ms = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0.0, |d| d.as_secs_f64() * 1000.0);
    if let Ok(mut f) = file.lock() {
        let _ = writeln!(f, "{ms:.3} {}", what.as_ref());
    }
}

thread_local! {
    static COUNTS: std::cell::RefCell<std::collections::HashMap<String, u32>> = Default::default();
}

/// Counts one more repaint request from `who` (UI thread); `report_counts` prints the top ones and starts over.
pub fn count(who: String) {
    COUNTS.with(|c| *c.borrow_mut().entry(who).or_default() += 1);
}

pub fn report_counts() {
    COUNTS.with(|c| {
        let mut all: Vec<(String, u32)> = c.borrow_mut().drain().collect();
        all.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
        let top: Vec<String> = all.iter().take(6).map(|(k, n)| format!("{n}x {k}")).collect();
        mark(format!("paint_requests {}", top.join(" | ")));
    });
}

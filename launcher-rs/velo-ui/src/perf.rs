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

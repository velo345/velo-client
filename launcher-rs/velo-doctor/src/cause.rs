//! `ui/CrashReportDialog.cause`: the one line that says what broke.

use crate::java::{self, re};

pub fn cause_of(crash: Option<&str>, log: Option<&str>) -> Option<String> {
    if let Some(crash) = crash.filter(|c| c.contains("A fatal error has been detected by the Java Runtime Environment")) {
        // A native crash (hs_err_pid*.log) has no "Description:" - say where it died.
        if let Some(frame) = re!(r"Problematic frame:\s*\R#\s*\S+\s+\[([^+\]]+)").captures(crash) {
            let lib = java::trim(&frame[1]);
            return Some(if is_gpu_library(&lib.to_lowercase()) {
                format!("The game crashed inside the graphics driver ({lib})")
            } else {
                format!("The game crashed inside {lib}")
            });
        }
        return Some(
            if crash.contains("insufficient memory") || crash.contains("malloc) failed") {
                "The game ran out of memory"
            } else {
                "The game process crashed (a native error)"
            }
            .to_string(),
        );
    }
    if let Some(crash) = crash {
        let mut description: Option<&str> = None;
        let mut exception: Option<&str> = None;
        for line in java::lines(crash) {
            if description.is_none() && line.starts_with("Description: ") {
                description = Some(java::trim(&line["Description: ".len()..]));
            } else if description.is_some() && exception.is_none() && !java::is_blank(line) {
                exception = Some(java::trim(line));
                break;
            }
        }
        if let Some(exception) = exception {
            let head = description.map(|d| format!("{d}: ")).unwrap_or_default();
            return Some(head + &shorten(exception));
        }
        if let Some(description) = description {
            return Some(description.to_string());
        }
    }
    let log = log?;
    let last_error = java::lines(log).into_iter().rev().find(|l| re!(r"^(?:[\w.$]+(Exception|Error)(: .*)?)\z").is_match(l));
    if let Some(froze) = freeze(log, last_error) {
        return Some(froze);
    }
    last_error.map(shorten)
}

/// A game that froze and was closed ("Not responding", exit -805306369) leaves no exception behind - the log's last
/// exception is some harmless ERROR from earlier (a pack's metadata, a font file) and became the title and the
/// grouping of the report (VELO-267/273/275 were all the same freeze). Velo's freeze watchdog dumps every thread when
/// nothing was drawn for 10 s, render thread first: when that dump is the log's last word, say where it hung.
fn freeze(log: &str, last_error: Option<&str>) -> Option<String> {
    let dump = log.rfind("Velo freeze watchdog:")?;
    if let Some(error) = last_error {
        if log.rfind(error).is_some_and(|at| at > dump) {
            return None;
        }
    }
    let render = dump + log[dump..].find("\"Render thread\"")?;
    let block = &log[render..];
    let block = &block[..block[1..].find("\n\"").map_or(block.len(), |end| end + 1)];
    let frame = re!(r"(?m)^\s+at (?:[\w.\-]*/+)?([\w.$]+)\.([\w$<>\-]+)\(")
        .captures_iter(block)
        .find(|c| {
            let class = &c[1];
            !["java.", "jdk.", "sun.", "org.lwjgl.system.", "it.unimi."].iter().any(|p| class.starts_with(p)) && !class.contains("$$Lambda")
        })?;
    Some(format!("The game froze (not responding) in {}.{}", &frame[1], &frame[2]))
}

/// `lib.matches(".*(nvoglv|...).*")`, `lib` already lower case.
pub(crate) fn is_gpu_library(lib: &str) -> bool {
    re!(r"^(?:.*(nvoglv|nvwgf|nvd3d|atio6|atig6|amdvlk|amdxx|ig\d+icd|igvk|vulkan-1|libvulkan|libnvidia|radeonsi|iris_dri|opengl32|libgl|mesa).*)\z")
        .is_match(lib)
}

fn shorten(text: &str) -> String {
    if java::len_utf16(text) > 220 {
        java::head_utf16(text, 220) + "..."
    } else {
        text.to_string()
    }
}

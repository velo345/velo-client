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
    java::lines(log?).into_iter().rev().find(|l| re!(r"^(?:[\w.$]+(Exception|Error)(: .*)?)\z").is_match(l)).map(shorten)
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

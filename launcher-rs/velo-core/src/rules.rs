//! `launch/OsRules`: the `rules` arrays of Mojang's version JSON.

use serde_json::Value;
use std::collections::HashSet;

pub fn os_name() -> &'static str {
    if cfg!(windows) {
        "windows"
    } else if cfg!(target_os = "macos") {
        "osx"
    } else {
        "linux"
    }
}

pub fn is_allowed(rules: Option<&Value>, features: &HashSet<&str>) -> bool {
    let Some(rules) = rules.and_then(Value::as_array).filter(|r| !r.is_empty()) else {
        return true;
    };
    let mut allowed = false;
    for rule in rules {
        if applies(rule, features) {
            allowed = rule["action"].as_str() == Some("allow");
        }
    }
    allowed
}

fn applies(rule: &Value, features: &HashSet<&str>) -> bool {
    if let Some(os) = rule.get("os") {
        if os.get("name").and_then(Value::as_str).is_some_and(|n| n != os_name()) {
            return false;
        }
        if os.get("arch").and_then(Value::as_str).is_some_and(|a| !arch_matches(a)) {
            return false;
        }
    }
    if let Some(wanted) = rule.get("features").and_then(Value::as_object) {
        for (key, required) in wanted {
            if required.as_bool() != Some(features.contains(key.as_str())) {
                return false;
            }
        }
    }
    true
}

fn arch_matches(rule: &str) -> bool {
    let arm = cfg!(any(target_arch = "aarch64", target_arch = "arm"));
    let wide = cfg!(target_pointer_width = "64");
    match rule.to_ascii_lowercase().as_str() {
        // an "arm64" rule must not also match Intel/AMD machines, and the other way round
        "arm64" | "aarch64" => arm && wide,
        "x86_64" | "amd64" | "x64" => !arm && wide,
        "x86" | "32" => !wide,
        _ => wide,
    }
}

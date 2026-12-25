//! `launch/OsRules`: the `rules` arrays of Mojang's version JSON.

use crate::os::{self, Os};
use serde_json::Value;
use std::collections::HashSet;

pub fn os_name() -> &'static str {
    Os::current().rules_name()
}

/// The machine a rules array is judged for: Java reads it from the launcher's own `os.name` / `os.arch`.
#[derive(Clone, Copy, Debug)]
pub struct Host {
    pub os: Os,
    pub arm: bool,
    pub wide: bool,
}

impl Host {
    pub fn current() -> Host {
        Host { os: Os::current(), arm: os::cpu_is_arm(), wide: os::cpu_is_64_bit() }
    }
}

pub fn is_allowed(rules: Option<&Value>, features: &HashSet<&str>) -> bool {
    is_allowed_on(Host::current(), rules, features)
}

/// `is_allowed` for another system (the tests ask what Windows or macOS would pick).
pub fn is_allowed_on(host: Host, rules: Option<&Value>, features: &HashSet<&str>) -> bool {
    let Some(rules) = rules.and_then(Value::as_array).filter(|r| !r.is_empty()) else {
        return true;
    };
    let mut allowed = false;
    for rule in rules {
        if applies(host, rule, features) {
            allowed = rule["action"].as_str() == Some("allow");
        }
    }
    allowed
}

fn applies(host: Host, rule: &Value, features: &HashSet<&str>) -> bool {
    if let Some(os) = rule.get("os") {
        if os.get("name").and_then(Value::as_str).is_some_and(|n| n != host.os.rules_name()) {
            return false;
        }
        if os.get("arch").and_then(Value::as_str).is_some_and(|a| !arch_matches(host, a)) {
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

fn arch_matches(host: Host, rule: &str) -> bool {
    let (arm, wide) = (host.arm, host.wide);
    match rule.to_ascii_lowercase().as_str() {
        // an "arm64" rule must not also match Intel/AMD machines, and the other way round
        "arm64" | "aarch64" => arm && wide,
        "x86_64" | "amd64" | "x64" => !arm && wide,
        "x86" | "32" => !wide,
        _ => wide,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn on(os: Os, arm: bool) -> Host {
        Host { os, arm, wide: true }
    }

    /// Mojang's shape: a library for one system, another for one CPU of that system.
    #[test]
    fn libraries_follow_the_system_and_the_cpu() {
        let none = HashSet::new();
        let windows_only = json!([{"action": "allow", "os": {"name": "windows"}}]);
        let mac_arm = json!([{"action": "allow", "os": {"name": "osx", "arch": "arm64"}}]);
        let not_mac_arm = json!([{"action": "allow"}, {"action": "disallow", "os": {"name": "osx", "arch": "arm64"}}]);
        let targets = [(on(Os::Windows, false), "windows"), (on(Os::Mac { arm: true }, true), "mac arm"), (on(Os::Mac { arm: false }, false), "mac intel"), (on(Os::Linux { arm: false }, false), "linux")];
        let seen = |rules: &Value| targets.map(|(host, _)| is_allowed_on(host, Some(rules), &none));
        assert_eq!(seen(&windows_only), [true, false, false, false]);
        assert_eq!(seen(&mac_arm), [false, true, false, false]);
        assert_eq!(seen(&not_mac_arm), [true, false, true, true]);
        assert!(is_allowed_on(on(Os::Windows, false), None, &none));
        // an Intel rule must not match an ARM Mac (both CPUs' natives would land on the command line)
        let intel = json!([{"action": "allow", "os": {"name": "osx", "arch": "x86_64"}}]);
        assert_eq!(seen(&intel), [false, false, true, false]);
    }
}

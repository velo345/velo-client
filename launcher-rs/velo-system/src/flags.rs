//! The Java launcher's `-Dvelo.*` switches: taken from `-Dname=value` arguments, else from the environment
//! (`velo.noAppUpdate` -> `VELO_NO_APP_UPDATE`).

use std::collections::HashMap;
use std::sync::Mutex;

static SET: Mutex<Option<HashMap<String, String>>> = Mutex::new(None);

pub fn set(name: &str, value: &str) {
    SET.lock().unwrap_or_else(|e| e.into_inner()).get_or_insert_with(HashMap::new).insert(name.into(), value.into());
}

/// Takes every `-Dname[=value]` argument.
pub fn read_args(args: &[String]) {
    for arg in args {
        if let Some(rest) = arg.strip_prefix("-D") {
            let (name, value) = rest.split_once('=').unwrap_or((rest, ""));
            set(name, value);
        }
    }
}

pub fn get(name: &str) -> Option<String> {
    if let Some(v) = SET.lock().unwrap_or_else(|e| e.into_inner()).as_ref().and_then(|m| m.get(name).cloned()) {
        return Some(v);
    }
    std::env::var(env_name(name)).ok()
}

/// `Boolean.getBoolean`.
pub fn is_true(name: &str) -> bool {
    get(name).is_some_and(|v| v.eq_ignore_ascii_case("true"))
}

fn env_name(name: &str) -> String {
    let mut out = String::new();
    let mut lower = false;
    for c in name.chars() {
        if c == '.' || c == '-' {
            out.push('_');
            lower = false;
            continue;
        }
        if c.is_ascii_uppercase() && lower {
            out.push('_');
        }
        lower = c.is_ascii_lowercase() || c.is_ascii_digit();
        out.push(c.to_ascii_uppercase());
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn env_names() {
        assert_eq!(super::env_name("velo.noAppUpdate"), "VELO_NO_APP_UPDATE");
        assert_eq!(super::env_name("velo.serverUrl"), "VELO_SERVER_URL");
    }
}

//! `data/OgBadgeSetting` and `PlusBadgeSetting`: files the game reads too.

use crate::env::Env;
use crate::gson::{self, Tree};
use crate::files::{self, read_object};
use std::path::PathBuf;
use std::sync::Mutex;

fn og_file(env: &Env) -> PathBuf {
    env.config().join("og-badge.json")
}

fn og_write(env: &Env, key: &str, value: bool) {
    static LOCK: Mutex<()> = Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut json = read_object(&og_file(env));
    for k in ["use", "eligible", "thanked"] {
        json[k] = json.flag(k).into();
    }
    json[key] = value.into();
    if let Ok(text) = gson::compact(&json) {
        // best effort
        let _ = files::write_in(&og_file(env), text);
    }
}

pub fn og_use(env: &Env) -> bool {
    read_object(&og_file(env)).flag("use")
}

pub fn og_set_use(env: &Env, value: bool) {
    og_write(env, "use", value);
}

pub fn og_eligible(env: &Env) -> bool {
    read_object(&og_file(env)).flag("eligible")
}

pub fn og_set_eligible(env: &Env, eligible: bool) {
    if og_eligible(env) != eligible {
        og_write(env, "eligible", eligible);
    }
}

pub fn og_thanked(env: &Env) -> bool {
    read_object(&og_file(env)).flag("thanked")
}

pub fn og_set_thanked(env: &Env) {
    og_write(env, "thanked", true);
}

/// Whether the + of Velo+ shows on your badge for others (on by default).
pub fn plus_show(env: &Env) -> bool {
    let json = read_object(&env.config().join("plus-badge.json"));
    json.get("show").is_none() || json.flag("show")
}

pub fn plus_set(env: &Env, show: bool) {
    // best effort
    let _ = files::write_in(&env.config().join("plus-badge.json"), format!("{{\n  \"show\": {show}\n}}"));
}

/// Which badge shows for this account right now: "og", "plus" or "velo". Reads the same global files the writers above
/// and the game use (never the per-account copies, which the setters do not touch), so a pick sticks. OG is opt-in.
pub fn current(env: &Env, plus: bool) -> &'static str {
    if og_eligible(env) && og_use(env) {
        "og"
    } else if plus && plus_show(env) {
        "plus"
    } else {
        "velo"
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn env() -> Env {
        let dir = std::env::temp_dir().join(format!("velo-badges-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let mut env = Env::new("1.0.0".into(), true, dir.join("res"), dir.join("nojava"));
        env.root = dir.join("root");
        env
    }

    #[test]
    fn pick_sticks_even_with_stale_account_copy() {
        let env = env();
        let stale = env.config().join("accounts").join("abc");
        std::fs::create_dir_all(&stale).unwrap();
        std::fs::write(stale.join("og-badge.json"), r#"{"use":true,"eligible":true}"#).unwrap();
        og_set_eligible(&env, true);
        og_set_use(&env, false);
        plus_set(&env, false);
        assert_eq!(current(&env, true), "velo");
        plus_set(&env, true);
        assert_eq!(current(&env, true), "plus");
        og_set_use(&env, true);
        assert_eq!(current(&env, true), "og");
    }
}

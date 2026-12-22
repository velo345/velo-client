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
    if value {
        creator_set_use(env, false);
    }
}

/// The pink badge of Velo creators (staff hand it out): `creator-badge.json` {"use", "eligible"}, shared with the game.
fn creator_file(env: &Env) -> PathBuf {
    env.config().join("creator-badge.json")
}

fn creator_write(env: &Env, key: &str, value: bool) {
    static LOCK: Mutex<()> = Mutex::new(());
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    let mut json = read_object(&creator_file(env));
    for k in ["use", "eligible"] {
        json[k] = json.flag(k).into();
    }
    json[key] = value.into();
    if let Ok(text) = gson::compact(&json) {
        // best effort
        let _ = files::write_in(&creator_file(env), text);
    }
}

pub fn creator_use(env: &Env) -> bool {
    read_object(&creator_file(env)).flag("use")
}

pub fn creator_set_use(env: &Env, value: bool) {
    if creator_use(env) != value {
        creator_write(env, "use", value);
    }
}

pub fn creator_eligible(env: &Env) -> bool {
    read_object(&creator_file(env)).flag("eligible")
}

pub fn creator_set_eligible(env: &Env, eligible: bool) {
    if creator_eligible(env) != eligible {
        creator_write(env, "eligible", eligible);
    }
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

/// The team badges (testers included), by the level the server reports: `staff-badge.json` {"level", "show"}, shared with the game.
pub const STAFF: [&str; 5] = ["owner", "admin", "mod", "helper", "tester"];

fn staff_file(env: &Env) -> PathBuf {
    env.config().join("staff-badge.json")
}

/// This account's place on the team, as the server last said.
pub fn staff_level(env: &Env) -> Option<&'static str> {
    let json = read_object(&staff_file(env));
    let level = json.get("level")?.as_str()?;
    STAFF.into_iter().find(|s| *s == level)
}

/// Whether the team badge shows (on by default for staff).
pub fn staff_show(env: &Env) -> bool {
    let json = read_object(&staff_file(env));
    json.get("show").is_none() || json.flag("show")
}

fn staff_write(env: &Env, level: Option<&str>, show: bool) {
    let level = level.map_or_else(|| "null".to_string(), |l| format!("\"{l}\""));
    // best effort
    let _ = files::write_in(&staff_file(env), format!("{{\n  \"level\": {level},\n  \"show\": {show}\n}}"));
}

pub fn staff_set_level(env: &Env, level: Option<&str>) {
    let level = STAFF.into_iter().find(|s| Some(*s) == level);
    if staff_level(env) != level {
        staff_write(env, level, staff_show(env));
    }
}

pub fn staff_set_show(env: &Env, show: bool) {
    if staff_show(env) != show {
        staff_write(env, staff_level(env), show);
    }
}

/// Partner badges, earned by playing on the partner's server: `partner-badge.json` {"use", "eligible"}, shared with the game.
pub const PARTNERS: [&str; 2] = ["luckysmp", "mythicempire"];

fn partner_file(env: &Env) -> PathBuf {
    env.config().join("partner-badge.json")
}

/// The partner badges this account has, as the server last said.
pub fn partner_eligible(env: &Env) -> Vec<&'static str> {
    let json = read_object(&partner_file(env));
    let have: Vec<&str> = json.get("eligible").and_then(|v| v.as_array()).map_or_else(Vec::new, |a| a.iter().filter_map(|v| v.as_str()).collect());
    PARTNERS.into_iter().filter(|p| have.contains(p)).collect()
}

/// The partner badge picked to show (opt-in).
pub fn partner_use(env: &Env) -> Option<&'static str> {
    let json = read_object(&partner_file(env));
    let used = json.get("use")?.as_str()?;
    partner_eligible(env).into_iter().find(|p| *p == used)
}

fn partner_write(env: &Env, used: &str, eligible: &[&str]) {
    let list = eligible.iter().map(|p| format!("\"{p}\"")).collect::<Vec<_>>().join(", ");
    // best effort
    let _ = files::write_in(&partner_file(env), format!("{{\n  \"use\": \"{used}\",\n  \"eligible\": [{list}]\n}}"));
}

pub fn partner_set_use(env: &Env, partner: Option<&str>) {
    if partner_use(env) != partner {
        partner_write(env, partner.unwrap_or(""), &partner_eligible(env));
    }
}

pub fn partner_set_eligible(env: &Env, eligible: &[&str]) {
    let known: Vec<&str> = PARTNERS.into_iter().filter(|p| eligible.contains(p)).collect();
    if partner_eligible(env) != known {
        partner_write(env, partner_use(env).unwrap_or(""), &known);
    }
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

/// Which badge shows for this account right now: "creator", "og", one of [`PARTNERS`], a [`STAFF`] level, "plus" or "velo". Reads the same global files the writers above
/// and the game use (never the per-account copies, which the setters do not touch), so a pick sticks. Creator and OG
/// are opt-in.
pub fn current(env: &Env, plus: bool) -> &'static str {
    if creator_eligible(env) && creator_use(env) {
        "creator"
    } else if og_eligible(env) && og_use(env) {
        "og"
    } else if let Some(partner) = partner_use(env) {
        partner
    } else if let Some(level) = staff_level(env).filter(|_| staff_show(env)) {
        level
    } else if plus && plus_show(env) {
        "plus"
    } else {
        "velo"
    }
}

/// Every badge id there is.
pub const ALL: [&str; 11] = ["velo", "plus", "og", "creator", "owner", "admin", "mod", "helper", "tester", "luckysmp", "mythicempire"];

/// How many badges can be worn at once.
pub const MAX_WORN: usize = 2;

fn picked_file(env: &Env) -> PathBuf {
    env.config().join("badges.json")
}

/// Whether this account may wear `badge`.
pub fn may_wear(env: &Env, badge: &str, plus: bool) -> bool {
    match badge {
        "velo" => true,
        "plus" => plus,
        "og" => og_eligible(env),
        "creator" => creator_eligible(env),
        _ => staff_level(env) == Some(badge) || partner_eligible(env).contains(&badge),
    }
}

/// The badges worn, in order (one or two): `badges.json` {"picked"}, shared with the game. Without a pick (or with
/// nothing of it still allowed) it is the single [`current`] one.
pub fn worn(env: &Env, plus: bool) -> Vec<&'static str> {
    let json = read_object(&picked_file(env));
    let mut worn: Vec<&'static str> = Vec::new();
    for value in json.get("picked").and_then(|v| v.as_array()).into_iter().flatten() {
        let Some(id) = ALL.into_iter().find(|id| Some(*id) == value.as_str()) else { continue };
        if worn.len() < MAX_WORN && !worn.contains(&id) && may_wear(env, id, plus) {
            worn.push(id);
        }
    }
    if worn.is_empty() {
        worn.push(current(env, plus));
    }
    worn
}

/// Saves the worn badges, at most [`MAX_WORN`] of them.
pub fn set_worn(env: &Env, badges: &[&str]) {
    let list = badges.iter().take(MAX_WORN).map(|b| format!("\"{b}\"")).collect::<Vec<_>>().join(", ");
    // best effort
    let _ = files::write_in(&picked_file(env), format!("{{\n  \"picked\": [{list}]\n}}"));
}

#[cfg(test)]
mod tests {
    use super::*;

    fn env() -> Env {
        let dir = std::env::temp_dir().join(format!("velo-badges-{}", std::process::id()));
        let dir = dir.join(std::thread::current().name().unwrap_or("t").replace(':', "-"));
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
        creator_set_use(&env, true);
        assert_eq!(current(&env, true), "og", "not a creator yet");
        creator_set_eligible(&env, true);
        assert_eq!(current(&env, true), "creator");
        og_set_use(&env, true);
        assert_eq!(current(&env, true), "og");
        og_set_use(&env, false);
        staff_set_level(&env, Some("mod"));
        assert_eq!(current(&env, true), "mod");
        staff_set_show(&env, false);
        assert_eq!(current(&env, true), "plus");
        partner_set_use(&env, Some("luckysmp"));
        assert_eq!(current(&env, true), "plus", "not earned yet");
        partner_set_eligible(&env, &["luckysmp"]);
        partner_set_use(&env, Some("luckysmp"));
        assert_eq!(current(&env, true), "luckysmp");
    }

    #[test]
    fn two_badges_can_be_worn() {
        let mut env = env();
        env.root = env.root.join("two");
        assert_eq!(worn(&env, false), ["velo"]);
        set_worn(&env, &["owner", "plus", "velo"]);
        assert_eq!(worn(&env, true), ["plus"], "not on the team");
        staff_set_level(&env, Some("owner"));
        assert_eq!(worn(&env, true), ["owner", "plus"]);
    }
}

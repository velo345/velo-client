//! `data/ServerProfiles`: mod rules for known servers (set by the Velo owner): which mods a server doesn't allow and
//! which it recommends. Only ever a warning. Cached on disk, refreshed hourly.

use super::installed_assets::{self, InstalledAsset, Kind};
use crate::env::{Env, EnvRef};
use crate::gson::{self, Tree};
use crate::{download, files, instance, log, services, store};
use anyhow::{Context, Result};
use serde_json::Value;
use std::collections::HashMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

const REFRESH_MS: i64 = 3_600_000;

#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct Rule {
    pub match_kind: String,
    pub value: String,
    pub label: String,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Profile {
    pub id: String,
    pub name: String,
    pub addresses: Vec<String>,
    pub recommend: Vec<Rule>,
    pub forbid: Vec<Rule>,
    pub note: Option<String>,
}

/// One installed mod that breaks a rule.
#[derive(Clone, Debug, PartialEq)]
pub struct Hit {
    pub file: PathBuf,
    pub mod_name: String,
    pub rule: String,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Check {
    pub profile: Profile,
    pub forbidden: Vec<Hit>,
    pub missing: Vec<Rule>,
}

impl Check {
    pub fn clean(&self) -> bool {
        self.forbidden.is_empty() && self.missing.is_empty()
    }
}

#[derive(Default)]
struct State {
    profiles: Option<Vec<Profile>>,
    fetched_at: i64,
}

fn state() -> &'static Mutex<State> {
    static STATE: OnceLock<Mutex<State>> = OnceLock::new();
    STATE.get_or_init(Default::default)
}

fn cache(env: &Env) -> PathBuf {
    env.root.join("cache").join("server-profiles.json")
}

fn hidden_file(env: &Env) -> PathBuf {
    env.config().join("server-warnings-hidden.json")
}

/// Makes the cached rules count as stale, so the next `all` refreshes them.
pub fn invalidate() {
    state().lock().unwrap_or_else(|e| e.into_inner()).fetched_at = 0;
}

pub fn all(env: &EnvRef) -> Vec<Profile> {
    let (now, stale) = {
        let mut s = state().lock().unwrap_or_else(|e| e.into_inner());
        if s.profiles.is_none() {
            let file = cache(env);
            let loaded = std::fs::read_to_string(&file).ok().and_then(|t| parse(&t).ok());
            s.fetched_at = if file.exists() { files::modified_millis(&file).unwrap_or(0) } else { 0 };
            s.profiles = Some(loaded.unwrap_or_default());
        }
        let stale = files::now_millis() - s.fetched_at > REFRESH_MS;
        if stale {
            s.fetched_at = files::now_millis();
        }
        (s.profiles.clone().unwrap_or_default(), stale)
    };
    if stale {
        let env = env.clone();
        let _ = std::thread::Builder::new().name("velo-server-profiles".into()).spawn(move || refresh(&env));
    }
    now
}

fn refresh(env: &Env) {
    let Some(base) = services::base_url(env) else {
        return;
    };
    let run = || -> Result<()> {
        let mut response = download::agent(Duration::from_secs(15)).get(format!("{base}/v1/servers/profiles")).call()?;
        if response.status().as_u16() == 200 {
            let body = response.body_mut().with_config().limit(16 * 1024 * 1024).read_to_string()?;
            let parsed = parse(&body)?;
            state().lock().unwrap_or_else(|e| e.into_inner()).profiles = Some(parsed);
            files::write_in(&cache(env), body)?;
        }
        Ok(())
    };
    if let Err(e) = run() {
        log::info(format!("Server profiles: {e}"));
    }
}

fn required(o: &Value, key: &str) -> Result<String> {
    o.text(key).with_context(|| format!("missing {key}"))
}

pub fn parse(json: &str) -> Result<Vec<Profile>> {
    let root: Value = modinfo_lenient(json)?;
    let mut out = Vec::new();
    for o in root.array("profiles").context("no profiles")? {
        out.push(Profile {
            id: required(o, "id")?,
            name: required(o, "name")?,
            addresses: o
                .array("addresses")
                .context("no addresses")?
                .iter()
                .map(|a| gson::as_text(a).context("address"))
                .collect::<Result<_>>()?,
            recommend: rules(o, "recommend")?,
            forbid: rules(o, "forbid")?,
            note: o.text("note"),
        });
    }
    Ok(out)
}

fn modinfo_lenient(json: &str) -> Result<Value> {
    crate::modinfo::lenient_json(json).filter(Value::is_object).context("not a JSON object")
}

fn rules(o: &Value, key: &str) -> Result<Vec<Rule>> {
    let mut out = Vec::new();
    for r in o.array(key).into_iter().flatten() {
        let value = required(r, "value")?;
        out.push(Rule { match_kind: required(r, "match")?, label: r.text("label").unwrap_or_else(|| value.clone()), value });
    }
    Ok(out)
}

/// The profile for a server address ("play.hypixel.net:25565"), or None. "*.hypixel.net" also matches hypixel.net.
pub fn for_address(env: &EnvRef, address: Option<&str>) -> Option<Profile> {
    let address = address.filter(|a| !files::strip(a).is_empty())?;
    let profiles = all(env);
    find_for_address(&profiles, address)
}

pub fn find_for_address(profiles: &[Profile], address: &str) -> Option<Profile> {
    let a = files::strip(address).to_lowercase();
    // replaceFirst(":\\d+$", "")
    let host = match a.rfind(':') {
        Some(i) if i + 1 < a.len() && a[i + 1..].bytes().all(|b| b.is_ascii_digit()) => &a[..i],
        _ => &a,
    };
    for p in profiles {
        for pattern in &p.addresses {
            let pat = pattern.to_lowercase();
            let subject = if pat.contains(':') { a.as_str() } else { host };
            let hit = match pat.strip_prefix("*.") {
                Some(rest) => subject.ends_with(&pat[1..]) || subject == rest,
                None => subject == pat,
            };
            if hit {
                return Some(p.clone());
            }
        }
    }
    None
}

/// {fabric id (lower case), display name} of a jar, cached by path.
fn jar_ids(file: &Path) -> (Option<String>, Option<String>) {
    static IDS: OnceLock<Mutex<HashMap<PathBuf, (Option<String>, Option<String>)>>> = OnceLock::new();
    let cache = IDS.get_or_init(Default::default);
    if let Some(known) = cache.lock().unwrap_or_else(|e| e.into_inner()).get(file) {
        return known.clone();
    }
    let read = || -> Option<(Option<String>, Option<String>)> {
        let mut zip = zip::ZipArchive::new(std::io::BufReader::new(std::fs::File::open(file).ok()?)).ok()?;
        let mut text = String::new();
        zip.by_name("fabric.mod.json").ok()?.read_to_string(&mut text).ok()?;
        let json = modinfo_lenient(&text).ok()?;
        Some((json.text("id").map(|i| i.to_lowercase()), json.text("name")))
    };
    let ids = read().unwrap_or((None, None));
    cache.lock().unwrap_or_else(|e| e.into_inner()).insert(file.to_path_buf(), ids.clone());
    ids
}

fn matches(rule: &Rule, file: &Path, asset: Option<&InstalledAsset>, ids: &(Option<String>, Option<String>)) -> bool {
    let v = rule.value.to_lowercase();
    let title = asset.and_then(|a| a.title.as_ref());
    match rule.match_kind.as_str() {
        "id" => ids.0.as_deref() == Some(v.as_str()),
        "modrinth" => asset.is_some_and(|a| {
            a.project_id.as_deref().is_some_and(|p| p.to_lowercase() == v) || title.is_some_and(|t| v == t.to_lowercase().replace(' ', "-"))
        }),
        _ => {
            files::name(file).to_lowercase().contains(&v)
                || ids.1.as_ref().is_some_and(|n| n.to_lowercase().contains(&v))
                || title.is_some_and(|t| t.to_lowercase().contains(&v))
        }
    }
}

/// Enabled mods the server doesn't allow, and recommended ones that aren't there.
pub fn check(env: &Env, instance_id: &str, profile: &Profile) -> Check {
    let assets = installed_assets::as_map(installed_assets::load_all(env, instance_id, Kind::Mod));
    let mut forbidden = Vec::new();
    let mut present: Vec<&Rule> = Vec::new();
    for file in files::list(&instance::paths::mods_dir(env, instance_id)).into_iter().filter(|p| files::name(p).ends_with(".jar")) {
        let asset = assets.get(&files::name(&file));
        let ids = jar_ids(&file);
        let name = asset.and_then(|a| a.title.clone()).or_else(|| ids.1.clone()).unwrap_or_else(|| files::name(&file));
        if let Some(rule) = profile.forbid.iter().find(|r| matches(r, &file, asset, &ids)) {
            forbidden.push(Hit { file: file.clone(), mod_name: name, rule: rule.label.clone() });
        }
        for rule in profile.recommend.iter().filter(|r| matches(r, &file, asset, &ids)) {
            if !present.contains(&rule) {
                present.push(rule);
            }
        }
    }
    let missing = profile.recommend.iter().filter(|r| !present.contains(r)).cloned().collect();
    Check { profile: profile.clone(), forbidden, missing }
}

/// Rule labels that apply to this mod on any of the player's saved servers - for the mod list badges.
pub fn badges_for(env: &EnvRef, file: &Path, asset: Option<&InstalledAsset>) -> Vec<String> {
    let ids = jar_ids(file);
    let mut seen: Vec<String> = Vec::new();
    let mut out = Vec::new();
    let layout = crate::paths::Layout::new(env.root.clone());
    for server in store::load_servers(&layout, files::uuid) {
        let address = format!("{}{}", server.host, if server.port == 25565 { String::new() } else { format!(":{}", server.port) });
        let Some(p) = for_address(env, Some(&address)) else {
            continue;
        };
        if seen.contains(&p.id) {
            continue;
        }
        seen.push(p.id.clone());
        if hidden(env, &p.id) {
            continue;
        }
        if p.forbid.iter().any(|r| matches(r, file, asset, &ids)) {
            out.push(format!("Not allowed on {}", p.name));
        }
    }
    out
}

pub fn hidden(env: &Env, profile_id: &str) -> bool {
    std::fs::read_to_string(hidden_file(env))
        .ok()
        .and_then(|t| modinfo::lenient_json(&t))
        .and_then(|j| j.as_array().map(|a| a.iter().any(|e| gson::as_text(e).as_deref() == Some(profile_id))))
        .unwrap_or(false)
}

use crate::modinfo;

pub fn hide(env: &Env, profile_id: &str) {
    let run = || -> Result<()> {
        let mut list = match std::fs::read_to_string(hidden_file(env)) {
            Ok(text) => modinfo::lenient_json(&text).and_then(|j| j.as_array().cloned()).context("not a list")?,
            Err(_) => Vec::new(),
        };
        list.push(profile_id.into());
        files::write_in(&hidden_file(env), gson::compact(&list)?)?;
        Ok(())
    };
    if let Err(e) = run() {
        log::info(format!("Server warnings: couldn't save: {e}"));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn addresses() {
        let p = |addresses: &[&str]| Profile { id: "p".into(), name: "P".into(), addresses: addresses.iter().map(|s| s.to_string()).collect(), recommend: vec![], forbid: vec![], note: None };
        let list = [p(&["*.hypixel.net"]), p(&["play.example.com:25566"])];
        assert!(find_for_address(&list, "play.hypixel.net:25565").is_some());
        assert!(find_for_address(&list, "HYPIXEL.net").is_some());
        assert!(find_for_address(&list, "xhypixel.net").is_none());
        assert!(find_for_address(&list, "play.example.com:25566").is_some());
        assert!(find_for_address(&list, "play.example.com").is_none());
    }
}

//! `doctor/LearnedRules`: fixes learned from players. A change that made an unsolved crash go away is sent to the
//! Velo server as a candidate; approved by the owner it becomes a rule every launcher downloads.

use crate::context::{Context, Server};
use crate::diagnosis::{Action, Fix, Issue, Severity};
use crate::java::{self, primitive_string, re};
use crate::snapshot::Snapshot;
use serde_json::Value;
use std::path::PathBuf;
use std::time::{Duration, UNIX_EPOCH};

const REFRESH_MS: i64 = 6 * 3_600_000;

#[derive(Default)]
pub struct RuleCache {
    rules: Option<Vec<Value>>,
    fetched_at: i64,
}

fn cache_file(ctx: &Context) -> PathBuf {
    ctx.env.root.join("cache").join("doctor-rules.json")
}

/// The approved rules - from the cache right away, refreshed from the server in the background.
pub fn rules(ctx: &Context) -> Vec<Value> {
    let mut cache = ctx.rules.lock().unwrap_or_else(|e| e.into_inner());
    if cache.rules.is_none() {
        let file = cache_file(ctx);
        let read = std::fs::read_to_string(&file).ok().and_then(|t| velo_core::modinfo::lenient_json(&t));
        cache.rules = Some(read.and_then(|v| v.as_array().cloned()).unwrap_or_default());
        cache.fetched_at = std::fs::metadata(&file)
            .and_then(|m| m.modified())
            .ok()
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map_or(0, |d| d.as_millis() as i64);
    }
    let now = crate::doctor_memory::now_millis();
    if now - cache.fetched_at > REFRESH_MS {
        cache.fetched_at = now;
        let ctx = ctx.clone();
        std::thread::spawn(move || refresh(&ctx));
    }
    cache.rules.clone().unwrap_or_default()
}

pub fn refresh(ctx: &Context) {
    let Some(base) = (ctx.server)().base_url else {
        return;
    };
    let run = || -> anyhow::Result<()> {
        let body = velo_core::download::get_text(&format!("{base}/v1/doctor/rules"), Duration::from_secs(15))?;
        let json: Value = serde_json::from_str(&body)?;
        let fresh = json.get("rules").and_then(Value::as_array).cloned().ok_or_else(|| anyhow::anyhow!("no rules in the answer"))?;
        ctx.rules.lock().unwrap_or_else(|e| e.into_inner()).rules = Some(fresh.clone());
        std::fs::create_dir_all(ctx.env.root.join("cache"))?;
        std::fs::write(cache_file(ctx), Value::Array(fresh).to_string())?;
        Ok(())
    };
    if let Err(e) = run() {
        velo_core::log::info(format!("Doctor rules: {e}"));
    }
}

/// Problems from approved rules that match this crash (by signature, or by a pattern in the crash text).
pub fn matching(ctx: &Context, snapshot: &Snapshot, signature: Option<&str>, text: Option<&str>) -> Vec<Issue> {
    let mut out = Vec::new();
    if text.is_none() && signature.is_none() {
        return out;
    }
    for rule in rules(ctx).iter().filter(|r| r.is_object()) {
        let mut hit = signature.is_some() && signature == string(rule, "signature").as_deref();
        if let (false, Some(pattern), Some(text)) = (hit, string(rule, "pattern"), text) {
            // a broken pattern never matches
            hit = !java::is_blank(&pattern) && pattern_finds(&pattern, text);
        }
        if !hit {
            continue;
        }
        let actions: Vec<Action> = rule
            .get("actions")
            .and_then(Value::as_array)
            .into_iter()
            .flatten()
            .filter_map(|a| to_action(snapshot, a))
            .collect();
        if actions.is_empty() {
            continue;
        }
        out.push(Issue {
            id: format!("learned:{}", string(rule, "id").as_deref().unwrap_or("null")),
            severity: Severity::Crash,
            title: string(rule, "title").unwrap_or_else(|| "A known crash".into()),
            detail: string(rule, "detail").unwrap_or_else(|| "Other players had this crash - this is what fixed it for them.".into()),
            fixes: vec![Fix {
                label: string(rule, "fixLabel").unwrap_or_else(|| "Apply the known fix".into()),
                detail: Some("Approved by the Velo team".into()),
                actions,
            }],
            tried: Vec::new(),
        });
    }
    out
}

/// The owner panel's patterns are Java regex (lookarounds and back references included).
fn pattern_finds(pattern: &str, text: &str) -> bool {
    fancy_regex::Regex::new(&java::translate_fancy(pattern)).is_ok_and(|re| re.is_match(text).unwrap_or(false))
}

fn to_action(snapshot: &Snapshot, a: &Value) -> Option<Action> {
    let op = string(a, "op")?;
    let module = string(a, "mod");
    let name = string(a, "name").or_else(|| module.clone());
    match op.as_str() {
        "disable" | "remove" | "update" => {
            let found = snapshot.enabled_by_id(module.as_deref()?)?;
            let (file, name) = (found.file.clone(), found.display_name());
            Some(match op.as_str() {
                "disable" => Action::Disable { file, name },
                "remove" => Action::Remove { file, name },
                _ => Action::Update { file, name, mod_id: module, or_else_disable: true, requirement: None },
            })
        }
        "enable" => {
            let off = snapshot.disabled_providers(module.as_deref()?);
            off.first().map(|m| Action::Enable { file: m.file.clone(), name: m.display_name() })
        }
        "install" => {
            let project = string(a, "project").or_else(|| module.clone())?;
            if module.as_deref().is_some_and(|m| snapshot.enabled_by_id(m).is_some()) {
                return None;
            }
            Some(Action::Install {
                name: name.unwrap_or_else(|| "null".into()),
                provides_id: module.unwrap_or_else(|| project.clone()),
                project,
                requirement: None,
            })
        }
        "graphics" => string(a, "value").map(|value| Action::SetGraphicsApi { value }),
        "memory" => string(a, "value")?.parse().ok().map(|max_mb| Action::SetMemory { max_mb }),
        "shaders-off" => Some(Action::DisableShaders),
        "loader" => string(a, "value").map(|v| Action::SetLoader { version: Some(v) }),
        "option" => {
            let v = string(a, "value")?;
            let (option, value) = v.split_once('=')?;
            re!(r"^(?:[A-Za-z0-9_.]+)\z").is_match(option).then(|| Action::SetOption { option: option.into(), value: value.into() })
        }
        "render-distance" => string(a, "value")?.parse::<i32>().ok().map(|v| Action::LowerRenderDistance { max: v.max(2) }),
        _ => None,
    }
}

/// Sends what the player changed that made a crash go away. Only signed in; the server keeps it until the owner decides.
pub fn submit(ctx: &Context, candidate: &Value) {
    let Server { base_url: Some(base), session_token: Some(token) } = (ctx.server)() else {
        return;
    };
    let body = candidate.to_string();
    std::thread::spawn(move || {
        let sent = velo_core::download::agent(Duration::from_secs(15))
            .post(format!("{base}/v1/doctor/learned"))
            .header("Authorization", format!("Bearer {token}"))
            .header("Content-Type", "application/json")
            .send(&body);
        if let Err(e) = sent {
            velo_core::log::info(format!("Doctor learned fix not sent: {e}"));
        }
    });
}

fn string(json: &Value, key: &str) -> Option<String> {
    json.get(key).and_then(primitive_string)
}

//! `doctor/DoctorMemory`: what the Doctor remembers per profile (`doctor.json`) - every fix and whether it helped,
//! the profile as it was when the game last worked, and the last unsolved crash.

use crate::context::Context;
use crate::diagnosis::Fix;
use crate::snapshot::Snapshot;
use indexmap::IndexSet;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::collections::HashSet;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Attempt {
    /// A crash signature, or "issue:<id>" for a problem found before starting.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub problem: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub fix_key: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub label: Option<String>,
    pub at: i64,
    /// pending, helped, failed
    #[serde(skip_serializing_if = "Option::is_none")]
    pub outcome: Option<String>,
}

impl Default for Attempt {
    fn default() -> Self {
        Attempt { problem: None, fix_key: None, label: None, at: 0, outcome: Some("pending".into()) }
    }
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct State {
    pub at: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub fingerprint: Option<String>,
    pub mods: Vec<Map<String, Value>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub graphics: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ram_max_mb: Option<i32>,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Failure {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub signature: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub summary: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub before: Option<State>,
    /// The crash / log text, trimmed - goes with a learned fix to the owner panel.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub excerpt: Option<String>,
    pub reported: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Data {
    pub attempts: Vec<Attempt>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_good: Option<State>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_failure: Option<Failure>,
    /// The last fix this player found themselves - goes along with bug reports.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_learned: Option<Value>,
    /// Warnings the player started past ("Play anyway").
    pub played_anyway: Vec<String>,
    /// Warnings that turned out wrong - never shown again for this profile.
    pub false_alarms: IndexSet<String>,
}

static LOCK: Mutex<()> = Mutex::new(());

fn file(ctx: &Context, instance_id: &str) -> PathBuf {
    ctx.env.instance_dir(instance_id).join("doctor.json")
}

pub fn load(ctx: &Context, instance_id: &str) -> Data {
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    // unreadable: start fresh - worst case a fix is offered once more
    std::fs::read_to_string(file(ctx, instance_id)).ok().and_then(|t| velo_core::gson::from_str(&t).ok()).unwrap_or_default()
}

/// Gson leaves members that are null out, also inside free-form JSON.
fn drop_nulls(value: &mut Value) {
    match value {
        Value::Object(map) => {
            map.retain(|_, v| !v.is_null());
            map.values_mut().for_each(drop_nulls);
        }
        Value::Array(items) => items.iter_mut().for_each(drop_nulls),
        _ => {}
    }
}

pub fn save(ctx: &Context, instance_id: &str, data: &mut Data) {
    let _guard = LOCK.lock().unwrap_or_else(|e| e.into_inner());
    // only the last 200 attempts
    if data.attempts.len() > 200 {
        data.attempts.drain(..data.attempts.len() - 200);
    }
    if let Some(learned) = &mut data.last_learned {
        drop_nulls(learned);
    }
    let write = || -> anyhow::Result<()> {
        let file = file(ctx, instance_id);
        std::fs::create_dir_all(ctx.env.instance_dir(instance_id))?;
        let tmp = file.with_file_name("doctor.json.tmp");
        std::fs::write(&tmp, velo_core::gson::to_string(data)?)?;
        std::fs::rename(tmp, file)?;
        Ok(())
    };
    let _ = write(); // memory is a nice-to-have
}

fn failed<'a>(data: &'a Data, problem: &'a str) -> impl Iterator<Item = &'a Attempt> {
    data.attempts.iter().filter(move |a| a.problem.as_deref() == Some(problem) && a.outcome.as_deref() == Some("failed"))
}

/// Fix keys that were applied for `problem` and didn't help.
pub fn failed_fixes(data: &Data, problem: &str) -> HashSet<String> {
    failed(data, problem).filter_map(|a| a.fix_key.clone()).collect()
}

pub fn failures(data: &Data, problem: &str) -> usize {
    failed(data, problem).count()
}

pub fn now_millis() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

pub fn record_applied(data: &mut Data, problem: &str, fix: &Fix) {
    data.attempts.push(Attempt {
        problem: Some(problem.to_string()),
        fix_key: Some(fix.key()),
        label: Some(fix.label.clone()),
        at: now_millis(),
        outcome: Some("pending".into()),
    });
}

/// Every fix still waiting for a verdict on `problem` (all of them for `None`) gets `outcome`.
pub fn settle(data: &mut Data, problem: Option<&str>, outcome: &str) {
    for a in &mut data.attempts {
        if a.outcome.as_deref() == Some("pending") && problem.is_none_or(|p| a.problem.as_deref() == Some(p)) {
            a.outcome = Some(outcome.to_string());
        }
    }
}

pub fn has_pending(data: &Data) -> bool {
    data.attempts.iter().any(|a| a.outcome.as_deref() == Some("pending"))
}

pub fn state(snapshot: &Snapshot) -> State {
    State {
        at: now_millis(),
        fingerprint: Some(snapshot.fingerprint()),
        mods: snapshot.mod_list(),
        graphics: Some(snapshot.graphics_api.clone()),
        ram_max_mb: snapshot.ram_max_mb,
    }
}

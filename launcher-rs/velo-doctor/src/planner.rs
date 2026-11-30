//! `doctor/Planner`: "Fix all" as one plan, worked out before anything is touched - every file / setting is decided
//! once, a state that was already checked ends the planning, and it stops after a few rounds regardless.

use crate::context::Context;
use crate::diagnosis::{Action, Fix, Issue, Severity};
use crate::rules;
use crate::snapshot::{Pack, Snapshot};
use indexmap::IndexMap;
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::Arc;
use velo_core::modinfo::{ModInfo, Problem};

const MAX_ROUNDS: usize = 6;

#[derive(Clone, Debug)]
pub struct Plan {
    pub fixes: Vec<Fix>,
    pub unsolved: Vec<Issue>,
}

pub fn plan(ctx: &Context, start: &Snapshot, issues: &[Issue], excluded: &HashSet<String>) -> Plan {
    let mut decided: HashMap<String, String> = HashMap::new(); // target -> action key
    let mut chosen: Vec<Fix> = Vec::new();
    let mut seen = HashSet::new();
    let mut state = start.clone();
    let mut current = issues.to_vec();
    let mut unsolved: IndexMap<String, Issue> = IndexMap::new();
    for _ in 0..MAX_ROUNDS {
        if !seen.insert(format!("{}|{}", state.fingerprint(), chosen.len())) {
            break;
        }
        let mut progressed = false;
        for issue in &current {
            if !issue.fixable() {
                if issue.severity != Severity::Tip {
                    unsolved.entry(issue.id.clone()).or_insert_with(|| issue.clone());
                }
                continue;
            }
            let pick = issue.fixes.iter().find(|f| !excluded.contains(&f.key()) && compatible(f, &decided));
            let Some(pick) = pick else {
                unsolved.entry(issue.id.clone()).or_insert_with(|| issue.clone());
                continue;
            };
            let key = pick.key();
            if chosen.iter().any(|c| c.key() == key) {
                continue;
            }
            for action in &pick.actions {
                decided.insert(action.target(), action.key());
            }
            chosen.push(pick.clone());
            unsolved.shift_remove(&issue.id);
            progressed = true;
        }
        if !progressed {
            break;
        }
        state = simulate(start, &chosen);
        // Crash findings can't be re-checked without running the game: they count as handled once a fix was picked.
        current = rules::check(ctx, &state);
    }
    Plan { fixes: chosen, unsolved: unsolved.into_values().collect() }
}

/// A fix fits when none of its actions contradicts what's already decided for the same file / setting.
fn compatible(fix: &Fix, decided: &HashMap<String, String>) -> bool {
    fix.actions.iter().all(|action| {
        let key = action.key();
        decided.get(&action.target()).is_none_or(|before| *before == key || compatible_kinds(before, &key))
    })
}

/// Updating a file that's being kept on is fine; turning off a file that's being updated is not.
fn compatible_kinds(a: &str, b: &str) -> bool {
    a.starts_with("update:") && b.starts_with("enable:") || a.starts_with("enable:") && b.starts_with("update:")
}

/// The profile as it would be after `fixes` - only in memory.
pub fn simulate(snapshot: &Snapshot, fixes: &[Fix]) -> Snapshot {
    let mut enabled: HashMap<PathBuf, bool> = HashMap::new();
    let mut removed: HashSet<PathBuf> = HashSet::new();
    let mut updated: HashSet<PathBuf> = HashSet::new();
    let mut installed: Vec<Arc<ModInfo>> = Vec::new();
    let mut out = snapshot.clone();
    for action in fixes.iter().flat_map(|f| &f.actions) {
        match action {
            Action::Disable { file, .. } => {
                enabled.insert(file.clone(), false);
            }
            Action::Enable { file, .. } => {
                enabled.insert(file.clone(), true);
            }
            Action::Remove { file, .. } => {
                removed.insert(file.clone());
            }
            Action::Update { file, .. } => {
                updated.insert(file.clone());
            }
            Action::Install { project, name, provides_id, .. } => installed.push(Arc::new(imagined(
                PathBuf::from(format!("(install) {project}")),
                true,
                Some(provides_id.clone()),
                Some(name.clone()),
            ))),
            Action::SetGraphicsApi { value } => out.graphics_api = value.clone(),
            Action::SetMemory { max_mb } => out.ram_max_mb = (*max_mb != 0).then_some(*max_mb),
            Action::SetLoader { version: Some(v) } => out.loader_version = v.clone(),
            _ => {}
        }
    }
    let mut mods = Vec::new();
    for m in &snapshot.mods {
        if removed.contains(&m.file) {
            continue;
        }
        let on = enabled.get(&m.file).copied().unwrap_or(m.enabled);
        if updated.contains(&m.file) {
            // The new version is assumed to fit this Minecraft version (an update that can't, turns the mod off).
            let mut new = (**m).clone();
            new.enabled = on;
            new.version = Some("*".into());
            new.depends = Default::default();
            new.breaks = Default::default();
            new.conflicts = Default::default();
            mods.push(Arc::new(new));
        } else if on == m.enabled {
            mods.push(m.clone());
        } else {
            let mut new = (**m).clone();
            new.enabled = on;
            mods.push(Arc::new(new));
        }
    }
    mods.extend(installed);
    out.mods = mods;
    out.packs = snapshot
        .packs
        .iter()
        .filter(|p| !removed.contains(&p.file))
        .map(|p| {
            let on = enabled.get(&p.file).copied().unwrap_or(p.enabled);
            Pack { file: p.file.clone(), enabled: on, broken: on && p.broken, name: p.name.clone() }
        })
        .collect();
    out
}

fn imagined(file: PathBuf, enabled: bool, id: Option<String>, name: Option<String>) -> ModInfo {
    ModInfo {
        file,
        enabled,
        id,
        name,
        version: Some("*".into()),
        environment: None,
        depends: Default::default(),
        breaks: Default::default(),
        conflicts: Default::default(),
        provides: Vec::new(),
        mixin_configs: Vec::new(),
        packages: Default::default(),
        nested: Vec::new(),
        problem: Problem::None,
    }
}

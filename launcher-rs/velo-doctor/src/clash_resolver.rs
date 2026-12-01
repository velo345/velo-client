//! `doctor/ClashResolver`: for every "A breaks / conflicts with B" finding, looks for a version change that really
//! lets both stay and offers it first. Candidates come from Modrinth and are judged by their own fabric.mod.json
//! against every enabled mod, in both directions. Offline, the finding stays as it was.

use crate::context::Context;
use crate::diagnosis::{Action, Fix, Issue};
use crate::java::s;
use crate::snapshot::{matches_element, mc, Snapshot};
use anyhow::{anyhow, Result};
use std::sync::Arc;
use velo_core::download::sha1_of;
use velo_core::modinfo::{self, ModInfo, Problem};
use velo_core::modrinth::ProjectVersion;

/// How many versions each way are downloaded and looked at.
const NEWER: usize = 4;
const OLDER: usize = 6;

pub fn resolve(ctx: &Context, snapshot: &Snapshot, issues: Vec<Issue>) -> Vec<Issue> {
    issues.into_iter().map(|issue| resolve_one(ctx, snapshot, issue)).collect()
}

fn resolve_one(ctx: &Context, snapshot: &Snapshot, issue: Issue) -> Issue {
    let mut id: Vec<&str> = issue.id.split(':').collect();
    while id.len() > 1 && id.last() == Some(&"") {
        id.pop();
    }
    if id.len() != 3 || id[0] != "breaks" && id[0] != "conflicts" {
        return issue;
    }
    let (Some(first), Some(second)) = (snapshot.enabled_by_id(id[1]), snapshot.enabled_by_id(id[2])) else {
        return issue;
    };
    if Arc::ptr_eq(first, second) {
        return issue;
    }
    // who refuses whom is what the jars say, not the order a message named them in
    let (refuses, refused) = if declares(first, second) {
        (first, second)
    } else if declares(second, first) {
        (second, first)
    } else {
        return issue;
    };
    let key = format!("{}|{}|{}", snapshot.fingerprint(), s(&refuses.id), s(&refused.id));
    let cached = ctx.clashes.lock().unwrap_or_else(|e| e.into_inner()).get(&key).cloned();
    let changes = match cached {
        Some(changes) => changes,
        None => match changes(ctx, snapshot, refuses, refused) {
            Ok(changes) => {
                ctx.clashes.lock().unwrap_or_else(|e| e.into_inner()).insert(key, changes.clone());
                changes
            }
            Err(e) => {
                velo_core::log::warn(format!("Doctor: couldn't look for versions of {} and {}: {e}", s(&refuses.id), s(&refused.id)));
                return issue;
            }
        },
    };
    let Some(first_change) = changes.first() else {
        return issue;
    };
    let detail = format!(
        "{} {} doesn't accept {} {}. {}",
        refuses.display_name(),
        shown(&refuses.version),
        refused.display_name(),
        shown(&refused.version),
        first_change.detail.as_deref().unwrap_or("null")
    );
    let mut fixes = changes;
    // the rule's own guesses at updating either of the two are replaced by checked ones; turning off stays
    fixes.extend(
        issue
            .fixes
            .iter()
            .filter(|fix| {
                !fix.actions
                    .iter()
                    .any(|a| matches!(a, Action::Update { mod_id, .. } if *mod_id == refuses.id || *mod_id == refused.id))
            })
            .cloned(),
    );
    Issue { id: issue.id, severity: issue.severity, title: issue.title, detail, fixes, tried: issue.tried }
}

struct Candidate {
    version_id: String,
    info: Arc<ModInfo>,
}

fn changes(ctx: &Context, snapshot: &Snapshot, refuses: &Arc<ModInfo>, refused: &Arc<ModInfo>) -> Result<Vec<Fix>> {
    let mut out = Vec::new();
    let change = |label: String, m: &ModInfo, candidate: &Candidate, detail: String| Fix {
        label,
        detail: Some(detail),
        actions: vec![Action::Update {
            file: m.file.clone(),
            name: m.display_name(),
            mod_id: m.id.clone(),
            or_else_disable: false,
            requirement: Some(format!("id:{}", candidate.version_id)),
        }],
    };
    let newer_refused = find(ctx, snapshot, refused, true)?;
    if let Some(c) = &newer_refused {
        let to = shown(&c.info.version);
        out.push(change(
            format!("Update {} to {to}", refused.display_name()),
            refused,
            c,
            format!("{} {to} works with {} {}.", refused.display_name(), refuses.display_name(), shown(&refuses.version)),
        ));
    }
    let newer_refusing = find(ctx, snapshot, refuses, true)?;
    if let Some(c) = &newer_refusing {
        let to = shown(&c.info.version);
        out.push(change(
            format!("Update {} to {to}", refuses.display_name()),
            refuses,
            c,
            format!("{} {to} works with {} {}.", refuses.display_name(), refused.display_name(), shown(&refused.version)),
        ));
    }
    if newer_refusing.is_none() {
        if let Some(c) = find(ctx, snapshot, refuses, false)? {
            let to = shown(&c.info.version);
            let why = if newer_refused.is_none() {
                format!("No newer {} works with it yet - ", refused.display_name())
            } else {
                String::new()
            };
            out.push(change(
                format!("Downgrade {} to {to}", refuses.display_name()),
                refuses,
                &c,
                format!("{why}{} {to} works with {}.", refuses.display_name(), refused.display_name()),
            ));
        }
    }
    Ok(out)
}

fn published(v: &ProjectVersion) -> Result<&str> {
    v.date_published.as_deref().ok_or_else(|| anyhow!("a version without a date"))
}

/// The nearest newer (or older) version of `m` that gets along with every enabled mod.
fn find(ctx: &Context, snapshot: &Snapshot, m: &Arc<ModInfo>, newer: bool) -> Result<Option<Candidate>> {
    let sha1 = sha1_of(&m.file)?;
    let project = match snapshot.asset_of(&m.file) {
        Some(asset) => asset.project_id.clone(),
        None => ctx.modrinth.version_by_sha1(&sha1).map(|v| v.project_id),
    };
    let Some(project) = project else {
        return Ok(None);
    };
    let mut versions = ctx.modrinth.versions(&project, mc(&snapshot.instance), "mod")?;
    let loader = velo_core::modrinth::loader_for(mc(&snapshot.instance));
    versions.retain(|v| velo_core::modrinth::fits_loader(v, loader));
    for v in &versions {
        published(v)?;
    }
    versions.sort_by(|a, b| b.date_published.cmp(&a.date_published));
    let installed = versions
        .iter()
        .find(|v| v.primary_file().and_then(|f| f.sha1()).is_some_and(|h| h.eq_ignore_ascii_case(&sha1)))
        .and_then(|v| v.date_published.clone())
        .or_else(|| ctx.modrinth.version_by_sha1(&sha1).and_then(|v| v.date_published));
    let Some(installed) = installed else {
        return Ok(None);
    };
    // newer: the newest first; older: the one closest to what's installed first
    let side = versions.iter().filter(|v| {
        let date = v.date_published.as_deref().unwrap_or("");
        if newer {
            date > installed.as_str()
        } else {
            date < installed.as_str()
        }
    });
    for version in side.take(if newer { NEWER } else { OLDER }) {
        if let Some(candidate) = read(ctx, version)? {
            if fits(snapshot, &candidate, m)? {
                return Ok(Some(Candidate { version_id: version.id.clone(), info: candidate }));
            }
        }
    }
    Ok(None)
}

/// Downloads a version (once) and reads its fabric.mod.json.
fn read(ctx: &Context, version: &ProjectVersion) -> Result<Option<Arc<ModInfo>>> {
    let Some(file) = version.primary_file() else {
        return Ok(None);
    };
    let Some(sha1) = file.sha1() else {
        return Ok(None);
    };
    let dir = ctx.env.root.join("cache").join("doctor-versions").join(sha1);
    ctx.modrinth.download(&ctx.env, &file.url, &dir.join(&file.filename), Some(sha1), file.size)?;
    let mut read = modinfo::scan(&dir);
    Ok((read.len() == 1 && read[0].problem == Problem::None).then(|| read.remove(0)))
}

/// Whether `candidate` in place of `replaced` satisfies and is accepted by every enabled mod.
pub fn fits(snapshot: &Snapshot, candidate: &ModInfo, replaced: &Arc<ModInfo>) -> Result<bool> {
    let id = candidate.id.as_deref().ok_or_else(|| anyhow!("a version without a mod id"))?;
    if replaced.id.as_deref() != Some(id) {
        return Ok(false);
    }
    if !matches_element(candidate.depends.get("minecraft"), Some(mc(&snapshot.instance))) {
        return Ok(false);
    }
    for other in snapshot.enabled_mods() {
        let Some(other_id) = other.id.as_deref().filter(|_| !Arc::ptr_eq(other, replaced)) else {
            continue;
        };
        if declares(candidate, other) || declares(other, candidate) {
            return Ok(false);
        }
        if !matches_element(other.depends.get(id), candidate.version.as_deref()) || !matches_element(candidate.depends.get(other_id), other.version.as_deref()) {
            return Ok(false);
        }
    }
    Ok(true)
}

/// `a`'s breaks or conflicts cover `b`'s version.
fn declares(a: &ModInfo, b: &ModInfo) -> bool {
    let (Some(id), Some(version)) = (b.id.as_deref(), b.version.as_deref()) else {
        return false;
    };
    [a.breaks.get(id), a.conflicts.get(id)].into_iter().flatten().any(|range| matches_element(Some(range), Some(version)))
}

/// "0.9.2+mc26.2" is just "0.9.2" to a player.
fn shown(version: &Option<String>) -> String {
    match version {
        Some(v) => match v.find('+') {
            Some(plus) if plus > 0 => v[..plus].to_string(),
            _ => v.clone(),
        },
        None => "null".into(),
    }
}

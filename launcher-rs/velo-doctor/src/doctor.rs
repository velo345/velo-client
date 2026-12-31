//! `doctor/Doctor`: finds what will crash (or did crash) a profile, explains it, and fixes it. Remembers what it
//! tried per problem, learns from what players fix themselves, and says "send a report" when it's out of ideas.

use crate::cause::cause_of;
use crate::context::Context;
use crate::diagnosis::{Action, Diagnosis, Fix, Issue, Severity};
use crate::java::{self, re};
use crate::snapshot::{instance_id, mc, Snapshot};
use crate::{clash_resolver, crash_analyzer, doctor_memory, fix_runner, learned_rules, planner, rules};
use anyhow::Result;
use indexmap::IndexMap;
use serde_json::{json, Map, Value};
use std::collections::HashSet;
use std::path::PathBuf;
use velo_core::instance::Instance;
use velo_core::{graphics, memory};
use velo_system::rust_mode;

/// A problem and the fix picked for it.
#[derive(Clone, Debug)]
pub struct Chosen {
    pub issue: Issue,
    pub fix: Fix,
}

#[derive(Clone, Debug)]
pub struct Applied {
    pub applied: Vec<Fix>,
    pub failures: Vec<String>,
    pub after: Diagnosis,
}

/// After this many failed fixes for one crash, the Doctor stops guessing and asks for a report.
const GIVE_UP_AFTER: usize = 2;

/// Problems you can see before starting (no game run needed).
pub fn check(ctx: &Context, instance: &Instance) -> Result<Diagnosis> {
    let snapshot = Snapshot::take(ctx, instance)?;
    let memory = doctor_memory::load(ctx, instance_id(instance));
    let issues = clash_resolver::resolve(ctx, &snapshot, rules::check(ctx, &snapshot));
    let mut diagnosis = assemble(&memory, issues, None, None, Vec::new());
    diagnosis.issues.extend(rust_mode_issues(ctx, instance));
    Ok(diagnosis)
}

/// Not in the Java Doctor: what Rust mode can't use, as tips (nothing to fix - the profile stays as it is for Java).
fn rust_mode_issues(ctx: &Context, instance: &Instance) -> Vec<Issue> {
    rust_mode::grouped(&rust_mode::gaps(&ctx.env, instance))
        .into_iter()
        .map(|g| {
            let listed = g.names.iter().any(|n| !n.is_empty());
            Issue {
                id: format!("rust-mode-{:?}", g.kind).to_lowercase(),
                severity: Severity::Tip,
                title: match g.kind {
                    rust_mode::GapKind::Mod => format!("Rust mode: starts in Java for {}", g.title),
                    _ if listed => format!("Rust mode: {} won't work", g.title),
                    _ => format!("Rust mode: {}", g.title),
                },
                detail: if listed { format!("{}\n{}", g.kind.reason(), g.names.join(", ")) } else { g.kind.reason().to_string() },
                fixes: Vec::new(),
                tried: Vec::new(),
            }
        })
        .collect()
}

/// After a crash: what the crash says, what the profile shows, and fixes other players' crashes taught us.
/// `exit_code` explains crashes that left no error at all (0 when unknown).
pub fn after_crash(ctx: &Context, instance: &Instance, crash: Option<&str>, log: Option<&str>, exit_code: i32) -> Result<Diagnosis> {
    let snapshot = Snapshot::take(ctx, instance)?;
    let memory = doctor_memory::load(ctx, instance_id(instance));
    let result = crash_analyzer::analyze(ctx, &snapshot, crash, log);
    let text = crash.or(log);
    let mut crash_issues = learned_rules::matching(ctx, &snapshot, result.signature.as_deref(), text);
    crash_issues.extend(result.issues);
    if crash_issues.is_empty()
        && exit_code != 0
        && text.is_none_or(|t| !re!(r"\b\w+(Exception|Error)\b").is_match(&crash_analyzer::errors_only(t)))
    {
        crash_issues.push(sudden_exit(ctx, &snapshot, exit_code));
    }
    // A sudden exit names nothing: what changed since the last good start is often the answer.
    let only_sudden = crash_issues.len() == 1 && crash_issues[0].id == "sudden-exit";
    if (crash_issues.is_empty() || only_sudden) && result.signature.is_some() {
        if let Some(since_good) = since_last_good(&snapshot, &memory) {
            crash_issues.push(since_good);
        }
    }
    let issues = clash_resolver::resolve(ctx, &snapshot, rules::check(ctx, &snapshot));
    let crash_issues = clash_resolver::resolve(ctx, &snapshot, crash_issues);
    Ok(assemble(&memory, issues, result.signature, result.summary, crash_issues))
}

fn assemble(
    memory: &doctor_memory::Data,
    mut static_issues: Vec<Issue>,
    signature: Option<String>,
    summary: Option<String>,
    crash_issues: Vec<Issue>,
) -> Diagnosis {
    if !memory.false_alarms.is_empty() {
        static_issues.retain(|i| !memory.false_alarms.contains(&i.id));
    }
    let crash_ids: HashSet<String> = crash_issues.iter().map(|i| i.id.clone()).collect();
    let crash_empty = crash_issues.is_empty();
    let mut merged: IndexMap<String, Issue> = IndexMap::new();
    let crash = crash_issues.into_iter().map(|i| (i, signature.as_deref()));
    for (issue, signature) in crash.chain(static_issues.into_iter().map(|i| (i, None))) {
        if !merged.contains_key(&issue.id) {
            let failed = doctor_memory::failed_fixes(memory, &problem_key(&issue, signature));
            merged.insert(issue.id.clone(), filter_tried(issue, &failed));
        }
    }
    let mut issues: Vec<Issue> = merged.into_values().collect();
    issues.sort_by_key(|i| i.severity);
    let mut needs_report = false;
    if let Some(signature) = &signature {
        let any_fix = if crash_empty {
            issues.iter().any(|i| i.severity == Severity::Crash && i.fixable())
        } else {
            issues.iter().any(|i| crash_ids.contains(&i.id) && i.fixable())
        };
        needs_report = !any_fix
            || doctor_memory::failures(memory, signature) >= GIVE_UP_AFTER
            || issues.iter().any(|i| i.id == "culprit-velo");
    }
    Diagnosis { issues, crash_signature: signature, crash_summary: summary, needs_report }
}

/// Crash findings are remembered per crash; pre-launch problems per problem.
fn problem_key(issue: &Issue, signature: Option<&str>) -> String {
    match signature {
        Some(signature) if !is_static(issue) => signature.to_string(),
        _ => format!("issue:{}", issue.id),
    }
}

fn is_static(issue: &Issue) -> bool {
    let id = issue.id.as_str();
    !(id.starts_with("culprit")
        || id.starts_with("learned:")
        || id.starts_with("missing-")
        || matches!(
            id,
            "oom" | "vulkan-crash"
                | "opengl-driver"
                | "shader-crash"
                | "packs-crash"
                | "since-last-good"
                | "sudden-exit"
                | "gpu-driver-crash"
                | "intel-minimized-crash"
                | "cds-archive-crash"
                | "native-oom"
                | "fabric-cache"
                | "mod-file-gone"
                | "particle-mod"
                | "loose-libraries"
        ))
}

fn filter_tried(mut issue: Issue, failed: &HashSet<String>) -> Issue {
    if failed.is_empty() {
        return issue;
    }
    let (tried, fresh) = std::mem::take(&mut issue.fixes).into_iter().partition(|f| failed.contains(&f.key()));
    issue.fixes = fresh;
    issue.tried = tried;
    issue
}

/// The player pressed "Play anyway" past these warnings - if the game then runs fine, they were false alarms.
pub fn playing_anyway(ctx: &Context, instance: &Instance, diagnosis: &Diagnosis) {
    let id = instance_id(instance);
    let mut memory = doctor_memory::load(ctx, id);
    memory.played_anyway = diagnosis.issues.iter().filter(|i| i.severity == Severity::Crash).map(|i| i.id.clone()).collect();
    doctor_memory::save(ctx, id, &mut memory);
}

/// "Fix all": one consistent plan for every fixable problem.
pub fn plan_all(ctx: &Context, instance: &Instance, diagnosis: &Diagnosis) -> Result<Vec<Chosen>> {
    let snapshot = Snapshot::take(ctx, instance)?;
    let fixable: Vec<Issue> = diagnosis.issues.iter().filter(|i| i.fixable()).cloned().collect();
    let plan = planner::plan(ctx, &snapshot, &fixable, &HashSet::new());
    Ok(plan
        .fixes
        .into_iter()
        .map(|fix| {
            let key = fix.key();
            let issue = fixable.iter().find(|i| i.fixes.iter().any(|f| f.key() == key)).cloned().unwrap_or_else(|| Issue {
                id: format!("follow-up:{key}"),
                severity: Severity::Crash,
                title: fix.label.clone(),
                detail: String::new(),
                fixes: vec![fix.clone()],
                tried: Vec::new(),
            });
            Chosen { issue, fix }
        })
        .collect())
}

/// Applies the fixes, remembers them, and checks the profile again: a pre-launch problem that's still there counts
/// its fix as failed right away; crash fixes get their verdict when the game next runs. `UseG1` rewrites the launcher
/// settings file: reload settings held in memory afterwards.
pub fn apply(ctx: &Context, instance: &Instance, diagnosis: &Diagnosis, chosen: &[Chosen], progress: &mut dyn FnMut(&str, f64)) -> Result<Applied> {
    let fixes: Vec<Fix> = chosen.iter().map(|c| c.fix.clone()).collect();
    let result = fix_runner::run(ctx, instance, &fixes, progress);
    let layout = velo_core::paths::Layout::new(ctx.env.root.clone());
    let fresh = velo_core::store::load_instances(&layout).into_iter().find(|i| i.id == instance.id).unwrap_or_else(|| instance.clone());
    let id = instance_id(instance);
    let mut memory = doctor_memory::load(ctx, id);
    let after = check(ctx, &fresh)?;
    for c in chosen {
        let problem = problem_key(&c.issue, diagnosis.crash_signature.as_deref());
        if !result.applied.contains(&c.fix) {
            // It couldn't even run: remembered as failed, so pressing Fix again offers the next option.
            doctor_memory::record_applied(&mut memory, &problem, &c.fix);
            doctor_memory::settle(&mut memory, Some(&problem), "failed");
            continue;
        }
        doctor_memory::record_applied(&mut memory, &problem, &c.fix);
        if problem.starts_with("issue:") {
            let still_there = after.issues.iter().any(|i| i.id == c.issue.id);
            doctor_memory::settle(&mut memory, Some(&problem), if still_there { "failed" } else { "helped" });
        }
    }
    doctor_memory::save(ctx, id, &mut memory);
    Ok(Applied { applied: result.applied, failures: result.failures, after: check(ctx, &fresh)? })
}

/// The game closed. A clean run settles pending fixes as helped and - if the player solved a crash the Doctor
/// couldn't - sends what they changed as a fix to learn from. A crash marks pending fixes for the same crash as failed.
pub fn on_game_exit(
    ctx: &Context,
    instance: &Instance,
    exit_code: i32,
    ran_millis: i64,
    stopped: bool,
    crash: Option<&str>,
    log: Option<&str>,
) -> Result<()> {
    if stopped {
        return Ok(());
    }
    let snapshot = Snapshot::take(ctx, instance)?;
    let id = instance_id(instance);
    let mut memory = doctor_memory::load(ctx, id);
    if exit_code == 0 {
        if ran_millis < 30_000 {
            return Ok(()); // closed right away - says nothing either way
        }
        if let Some(failure) = memory.last_failure.clone() {
            let doctor_fixed =
                memory.attempts.iter().any(|a| a.problem == failure.signature && a.outcome.as_deref() == Some("pending"));
            if let Some(before) = failure.before.as_ref().filter(|_| !doctor_fixed) {
                let changes = diff(before, &doctor_memory::state(&snapshot));
                if !changes.is_empty() {
                    let tried: Vec<Value> = memory
                        .attempts
                        .iter()
                        .filter(|a| a.problem == failure.signature)
                        .map(|a| format!("{} ({})", java::s(&a.label), java::s(&a.outcome)).into())
                        .collect();
                    let candidate = json!({
                        "signature": failure.signature,
                        "summary": failure.summary,
                        "minecraft": instance.mc_version,
                        "excerpt": failure.excerpt,
                        "diff": changes,
                        "tried": tried,
                    });
                    memory.last_learned = Some(candidate.clone());
                    learned_rules::submit(ctx, &candidate);
                }
            }
        }
        doctor_memory::settle(&mut memory, None, "helped");
        memory.last_failure = None;
        memory.last_good = Some(doctor_memory::state(&snapshot));
        // It ran fine despite the warning: the Doctor was wrong there and stops saying it.
        let wrong = std::mem::take(&mut memory.played_anyway);
        memory.false_alarms.extend(wrong);
    } else {
        let text = crash.or(log);
        let signature = text.map_or_else(|| format!("exit:{exit_code}"), crash_analyzer::signature);
        doctor_memory::settle(&mut memory, Some(&signature), "failed");
        // A different crash now: the fixes for the earlier problems did their job.
        doctor_memory::settle(&mut memory, None, "helped");
        memory.played_anyway.clear(); // the warning was right
        memory.last_failure = Some(doctor_memory::Failure {
            signature: Some(signature),
            summary: cause_of(crash, log),
            before: Some(doctor_memory::state(&snapshot)),
            excerpt: text.map(|t| java::head_utf16(t, 6000)),
            reported: false,
        });
    }
    doctor_memory::save(ctx, id, &mut memory);
    Ok(())
}

/// What goes with a bug report: what the Doctor found, tried, and what the player changed that worked.
pub fn report_data(ctx: &Context, instance: &Instance, diagnosis: Option<&Diagnosis>) -> Value {
    let memory = doctor_memory::load(ctx, instance_id(instance));
    let mut out = Map::new();
    if let Some(d) = diagnosis {
        out.insert("signature".into(), d.crash_signature.clone().map_or(Value::Null, Value::String));
        let found: Vec<Value> = d.issues.iter().map(|i| format!("{}: {}", i.severity.name(), i.title).into()).collect();
        out.insert("found".into(), found.into());
    }
    let attempts: Vec<Value> = memory
        .attempts
        .iter()
        .skip(memory.attempts.len().saturating_sub(20))
        .map(|a| format!("{} -> {} ({})", java::s(&a.label), java::s(&a.outcome), java::s(&a.problem)).into())
        .collect();
    out.insert("attempts".into(), attempts.into());
    if let Some(learned) = memory.last_learned {
        out.insert("learned".into(), learned);
    }
    Value::Object(out)
}

/// Mods and settings that differ from the last run that ended well, one line for a report. None: nothing, or no such run.
pub fn changes_since_good(ctx: &Context, instance: &Instance) -> Option<String> {
    let memory = doctor_memory::load(ctx, instance_id(instance));
    let good = memory.last_good?;
    // what the crashed run had, not what was changed after it
    let crashed = memory.last_failure.and_then(|f| f.before).filter(|b| b.at >= good.at);
    let now = crashed.or_else(|| Snapshot::take(ctx, instance).ok().map(|s| doctor_memory::state(&s)))?;
    let changes: Vec<String> = diff(&good, &now)
        .iter()
        .map(|c| {
            let text = |key: &str| c.get(key).and_then(Value::as_str);
            let what = text("name").or(text("value")).unwrap_or_default();
            format!("{} {what}{}", text("op").unwrap_or_default(), text("note").map_or_else(String::new, |n| format!(" ({n})")))
        })
        .collect();
    let more = changes.len().saturating_sub(100);
    let line = changes[..changes.len() - more].join(", ");
    (!line.is_empty()).then(|| if more > 0 { format!("{line} and {more} more") } else { line })
}

/// The game was just gone - no exception, no crash report. That's the graphics driver or memory nearly every time.
fn sudden_exit(ctx: &Context, snapshot: &Snapshot, exit_code: i32) -> Issue {
    let mut fixes = Vec::new();
    let other = if snapshot.graphics_api == graphics::OPENGL { graphics::VULKAN } else { graphics::OPENGL };
    // (1.21.11 has Vulkan only with Velo's own renderer in its jar)
    if graphics::supported(mc(&snapshot.instance)) && (other == graphics::OPENGL || graphics::available(&ctx.env, mc(&snapshot.instance))) {
        fixes.push(Fix::new(
            format!("Switch to {}", if other == graphics::OPENGL { "OpenGL" } else { "Vulkan" }),
            Some("The other graphics API often avoids a driver problem"),
            vec![Action::SetGraphicsApi { value: other.into() }],
        ));
    }
    let system_mb = (ctx.machine)().total_mb;
    let render_distance = memory::render_distance(&ctx.env.instance_dir(instance_id(&snapshot.instance)));
    // Windows ends a program that stopped responding with 0xCFFFFFFF - on small PCs that's the RAM running full.
    let hung = exit_code == -805306369;
    let small_pc = system_mb > 0 && system_mb < 10_000;
    let safe = if small_pc { 8 } else { 12 };
    if render_distance > safe as i64 && (hung || small_pc) {
        fixes.insert(
            0,
            Fix::new(
                format!("Lower the render distance to {safe}"),
                Some(&format!("From {render_distance} chunks - far less memory and work")),
                vec![Action::LowerRenderDistance { max: safe }],
            ),
        );
    }
    if hung {
        // Ixeris polls window events on its own thread; when that thread stopped the window froze white.
        if let Some(m) = snapshot.enabled_mods().find(|m| m.id.as_deref() == Some("ixeris")) {
            fixes.insert(
                0,
                Fix::new(
                    "Turn Ixeris off",
                    Some("It can freeze the window while the game starts"),
                    vec![Action::Disable { file: m.file.clone(), name: m.display_name() }],
                ),
            );
        }
    }
    if snapshot.ram_max_mb.is_some() && (hung || small_pc) {
        // only when the crash looks memory-related: offered for every crash, "Fix all" threw away the player's own RAM setting
        fixes.push(Fix::new(
            "Use automatic memory",
            Some("A fixed amount can be too much or too little for your PC"),
            vec![Action::SetMemory { max_mb: 0 }],
        ));
    }
    let why = if hung {
        let tail = if small_pc {
            format!(
                " Your PC has {} GB of RAM, which runs full quickly - close the browser and other programs while playing.",
                (system_mb as f64 / 1024.0 + 0.5).floor() as i64
            )
        } else {
            " That's usually a full memory or the graphics driver.".into()
        };
        format!("Windows closed it because it stopped responding (exit code {exit_code}).{tail}")
    } else if exit_code == -1073740791 {
        format!(
            "A program part inside the game stopped it on purpose (exit code {exit_code}, 0xC0000409). Almost always the graphics driver or an overlay (Discord, MSI Afterburner / RivaTuner, Overwolf) - update the driver from the NVIDIA / AMD / Intel website and turn overlays off."
        )
    } else if exit_code == -1073741819 {
        format!(
            "Something inside the game read memory it wasn't allowed to (exit code {exit_code}, 0xC0000005) - nearly always the graphics driver. Update it from the NVIDIA / AMD / Intel website."
        )
    } else {
        format!(
            "No crash report (exit code {exit_code}). That's almost always the graphics driver or memory - update the graphics driver (NVIDIA / AMD / Intel website); lowering the render distance helps too."
        )
    };
    Issue { id: "sudden-exit".into(), severity: Severity::Crash, title: "Minecraft closed without an error".into(), detail: why, fixes, tried: Vec::new() }
}

fn text_of(m: &Map<String, Value>, key: &str) -> Option<String> {
    m.get(key).and_then(java::primitive_string)
}

fn is_on(m: Option<&Map<String, Value>>) -> bool {
    m.and_then(|m| m.get("enabled")).and_then(Value::as_bool) == Some(true)
}

fn or_null(value: Option<String>) -> String {
    value.unwrap_or_else(|| "null".into())
}

/// Nothing pointed at a culprit: offer turning off what was added since the game last worked.
fn since_last_good(snapshot: &Snapshot, memory: &doctor_memory::Data) -> Option<Issue> {
    let good = memory.last_good.as_ref()?;
    let before: IndexMap<String, bool> = good.mods.iter().map(|m| (or_null(text_of(m, "file")), is_on(Some(m)))).collect();
    let mut off = Vec::new();
    let mut names = Vec::new();
    for m in snapshot.enabled_mods() {
        let file = crate::diagnosis::file_name(&m.file);
        if before.get(&file) != Some(&true)
            && !file.starts_with("velo-client-")
            && !file.starts_with("fabric-api-")
            && !file.starts_with("velo-addons-")
        {
            off.push(Action::Disable { file: m.file.clone(), name: m.display_name() });
            names.push(m.display_name());
        }
    }
    if off.is_empty() {
        return None;
    }
    let one = names.len() == 1;
    let added = if one { names[0].clone() } else { format!("{} mods", names.len()) };
    let those = if one { names[0].clone() } else { format!("those {} mods", names.len()) };
    Some(Issue {
        id: "since-last-good".into(),
        severity: Severity::Crash,
        title: format!("It crashed after you added {added}"),
        detail: format!(
            "We couldn't pin it on one mod, but it worked before {}{} came in.",
            names[..names.len().min(4)].join(", "),
            if names.len() > 4 { " and more" } else { "" }
        ),
        fixes: vec![Fix::new(format!("Turn {those} off"), Some("Turn them back on one by one to find the bad one"), off)],
        tried: Vec::new(),
    })
}

/// What changed between two states, as ops the owner panel can turn into a rule.
pub fn diff(before: &doctor_memory::State, after: &doctor_memory::State) -> Vec<Value> {
    fn by<'a>(mods: &'a [Map<String, Value>], key: &str, skip_missing: bool) -> IndexMap<String, &'a Map<String, Value>> {
        mods.iter().filter(|m| !skip_missing || m.contains_key(key)).map(|m| (or_null(text_of(m, key)), m)).collect()
    }
    let mut out = Vec::new();
    let a = by(&before.mods, "file", false);
    let b = by(&after.mods, "file", false);
    let a_by_id = by(&before.mods, "id", true);
    let b_by_id = by(&after.mods, "id", true);
    for (file, was) in &a {
        let was_on = is_on(Some(was));
        match b.get(file) {
            None => match b_by_id.get(&or_null(text_of(was, "id"))).filter(|_| was.contains_key("id")) {
                Some(replacement) => {
                    let note = format!("{} -> {}", or_null(text_of(was, "version")), or_null(text_of(replacement, "version")));
                    out.push(op("update", was, Some(note)));
                }
                None if was_on => out.push(op("remove", was, None)),
                None => {}
            },
            Some(now) if was_on && !is_on(Some(now)) => out.push(op("disable", was, None)),
            Some(now) if !was_on && is_on(Some(now)) => out.push(op("enable", was, None)),
            Some(_) => {}
        }
    }
    for (file, now) in &b {
        if !a.contains_key(file) && text_of(now, "id").is_none_or(|id| !a_by_id.contains_key(&id)) && is_on(Some(now)) {
            out.push(op("install", now, None));
        }
    }
    if before.graphics != after.graphics {
        if let Some(graphics) = &after.graphics {
            out.push(json!({"op": "graphics", "value": graphics}));
        }
    }
    if before.ram_max_mb != after.ram_max_mb {
        out.push(json!({"op": "memory", "value": after.ram_max_mb.map_or("0".to_string(), |r| r.to_string())}));
    }
    out
}

fn op(kind: &str, m: &Map<String, Value>, note: Option<String>) -> Value {
    let mut out = Map::new();
    out.insert("op".into(), kind.into());
    if let Some(id) = text_of(m, "id") {
        out.insert("mod".into(), id.into());
    }
    out.insert("name".into(), or_null(text_of(m, "name")).into());
    if let Some(project) = text_of(m, "project") {
        out.insert("project".into(), project.into());
    }
    if let Some(note) = note {
        out.insert("note".into(), note.into());
    }
    Value::Object(out)
}

/// For the UI: the files a fix touches (to animate their rows).
pub fn files(fix: &Fix) -> Vec<PathBuf> {
    fix.actions
        .iter()
        .filter_map(|a| match a {
            Action::Disable { file, .. } | Action::Enable { file, .. } | Action::Remove { file, .. } | Action::Update { file, .. } => {
                Some(file.clone())
            }
            _ => None,
        })
        .collect()
}

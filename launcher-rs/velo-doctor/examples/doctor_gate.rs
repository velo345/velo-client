//! The Rust side of gate/doctor/run.py: runs a case.json like gate/doctor/DoctorDump.java and prints the same JSON.
//! Usage: doctor_gate <case dir> <home> <total MB> <available MB> <resources>

use anyhow::{anyhow, bail, Result};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::memory::Machine;
use velo_core::modrinth::{Project, ProjectVersion, SearchHit};
use velo_doctor::*;

/// Modrinth from the case's modrinth.json (the same answers the fake server gives Java); without it, offline.
struct Fake {
    answers: Value,
    dir: PathBuf,
}

impl Fake {
    fn get<T: serde::de::DeserializeOwned>(&self, path: &str) -> Result<T> {
        let body = self.answers.get(path).ok_or_else(|| anyhow!("HTTP 404 from Modrinth: {path}"))?;
        Ok(serde_json::from_value(body.clone())?)
    }
}

impl Modrinth for Fake {
    fn project(&self, id: &str) -> Option<Project> {
        self.get(&format!("/v2/project/{id}")).ok()
    }
    fn search(&self, _query: &str, _kind: &str, _game: &str, _sort: &str, _offset: usize, _limit: usize) -> Result<Vec<SearchHit>> {
        let response: Value = self.get("/v2/search")?;
        Ok(serde_json::from_value(response["hits"].clone())?)
    }
    fn versions(&self, project: &str, _game: &str, _kind: &str) -> Result<Vec<ProjectVersion>> {
        self.get(&format!("/v2/project/{project}/version"))
    }
    fn version(&self, id: &str) -> Option<ProjectVersion> {
        self.get(&format!("/v2/version/{id}")).ok()
    }
    fn version_by_sha1(&self, sha1: &str) -> Option<ProjectVersion> {
        self.get(&format!("/v2/version_file/{sha1}")).ok()
    }
    fn download(&self, _env: &Env, url: &str, dest: &Path, _sha1: Option<&str>, _size: i64) -> Result<()> {
        let path = url.splitn(4, '/').nth(3).unwrap_or("");
        let Some(file) = self.answers["files"].get(format!("/{path}")).and_then(Value::as_str) else {
            bail!("HTTP 404 downloading {url}");
        };
        std::fs::create_dir_all(dest.parent().unwrap())?;
        std::fs::copy(self.dir.join(file), dest)?;
        Ok(())
    }
}

fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let dir = PathBuf::from(&args[1]);
    let home = args[2].clone();
    let machine = Machine { total_mb: args[3].parse()?, available_mb: args[4].parse()? };
    let resources = PathBuf::from(&args[5]);
    let spec: Value = serde_json::from_str(&std::fs::read_to_string(dir.join("case.json"))?)?;
    let env = Arc::new(Env {
        app_version: "1.6.1.5".into(),
        dev: true,
        root: Path::new(&home).join(".velo-client-dev"),
        shared_root: Path::new(&home).join(".velo-client"),
        resources,
        java_home: PathBuf::from("/usr/lib/jvm/java-25-amazon-corretto"),
        java_feature: 25,
    });
    let mut ctx = Context::new(env);
    ctx.machine = Arc::new(move || machine);
    let answers = std::fs::read_to_string(dir.join("modrinth.json")).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or(json!({}));
    ctx.modrinth = Arc::new(Fake { answers, dir: dir.clone() });

    let mut out = Vec::new();
    for unit in spec["units"].as_array().into_iter().flatten() {
        out.push(run_unit(&dir, unit)?);
    }
    let mut last: Option<Diagnosis> = None;
    let mut planned: Vec<Chosen> = Vec::new();
    let clean = |s: &str| s.replace(&home, "~");
    for step in spec["steps"].as_array().into_iter().flatten() {
        let op = step["op"].as_str().unwrap_or("");
        let layout = velo_core::paths::Layout::new(ctx.env.root.clone());
        let id = spec["instance"].as_str().unwrap_or("");
        let instance: Instance = velo_core::store::load_instances(&layout)
            .into_iter()
            .find(|i| i.id.as_deref() == Some(id))
            .ok_or_else(|| anyhow!("no instance {id}"))?;
        let text = |key: &str| -> Option<String> {
            step[key].as_str().map(|f| String::from_utf8_lossy(&std::fs::read(dir.join(f)).unwrap()).into_owned())
        };
        let num = |key: &str, fallback: i64| step[key].as_i64().unwrap_or(fallback);
        let mut result = serde_json::Map::new();
        result.insert("op".into(), op.into());
        let run = (|| -> Result<()> {
            match op {
                "check" => {
                    last = Some(check(&ctx, &instance)?);
                    result.insert("diagnosis".into(), diagnosis(last.as_ref().unwrap(), &clean));
                }
                "afterCrash" => {
                    let (crash, log) = (text("crash"), text("log"));
                    last = Some(after_crash(&ctx, &instance, crash.as_deref(), log.as_deref(), num("exit", 1) as i32)?);
                    result.insert("diagnosis".into(), diagnosis(last.as_ref().unwrap(), &clean));
                }
                "planAll" => {
                    planned = plan_all(&ctx, &instance, last.as_ref().unwrap())?;
                    result.insert("planned".into(), chosen(&planned, &clean));
                }
                "applyAll" | "apply" => {
                    let before = last.clone().ok_or_else(|| anyhow!("nothing to apply"))?;
                    let mut using = planned.clone();
                    if op == "apply" {
                        let id = step["issue"].as_str().unwrap_or("");
                        let issue = before.issues.iter().find(|i| i.id == id).ok_or_else(|| anyhow!("no issue {id}"))?;
                        let fix = issue.fixes.get(num("fix", 0) as usize).ok_or_else(|| anyhow!("no fix"))?;
                        using = vec![Chosen { issue: issue.clone(), fix: fix.clone() }];
                    }
                    let mut progress = Vec::new();
                    let outcome = apply(&ctx, &instance, &before, &using, &mut |t, f| progress.push(format!("{t} {}", (f * 1000.0 + 0.5).floor() as i64)))?;
                    result.insert("applied".into(), fixes(&outcome.applied, &clean));
                    result.insert("failures".into(), outcome.failures.iter().map(|f| clean(f)).collect::<Vec<_>>().into());
                    result.insert("progress".into(), progress.into());
                    result.insert("after".into(), diagnosis(&outcome.after, &clean));
                    if !(outcome.after.crash_signature.is_none() && before.crash_signature.is_some()) {
                        last = Some(outcome.after);
                    }
                }
                "playAnyway" => playing_anyway(&ctx, &instance, last.as_ref().unwrap()),
                "gameExit" => on_game_exit(
                    &ctx,
                    &instance,
                    num("code", 0) as i32,
                    num("ran", 60000),
                    step["stopped"].as_bool().unwrap_or(false),
                    text("crash").as_deref(),
                    text("log").as_deref(),
                )?,
                "report" => {
                    result.insert("report".into(), report_data(&ctx, &instance, last.as_ref()));
                }
                other => bail!("unknown op {other}"),
            }
            Ok(())
        })();
        if let Err(e) = run {
            eprintln!("{op}: {e}");
            result.insert("threw".into(), true.into());
        }
        out.push(Value::Object(result));
    }
    println!("{}", Value::Array(out));
    Ok(())
}

fn diagnosis(d: &Diagnosis, clean: &dyn Fn(&str) -> String) -> Value {
    json!({
        "issues": d.issues.iter().map(|i| issue(i, clean)).collect::<Vec<_>>(),
        "signature": d.crash_signature,
        "summary": d.crash_summary.as_deref().map(clean),
        "needsReport": d.needs_report,
    })
}

fn issue(i: &Issue, clean: &dyn Fn(&str) -> String) -> Value {
    json!({
        "id": clean(&i.id),
        "severity": i.severity.name(),
        "title": clean(&i.title),
        "detail": clean(&i.detail),
        "fixable": i.fixable(),
        "fixes": fixes(&i.fixes, clean),
        "tried": fixes(&i.tried, clean),
    })
}

fn fixes(all: &[Fix], clean: &dyn Fn(&str) -> String) -> Value {
    all.iter()
        .map(|f| {
            json!({
                "label": clean(&f.label),
                "detail": f.detail.as_deref().map(clean),
                "key": clean(&f.key()),
                "actions": f.actions.iter().map(|a| action(a, clean)).collect::<Vec<_>>(),
                "files": velo_doctor::files(f).iter().map(|p| clean(&p.to_string_lossy())).collect::<Vec<_>>(),
            })
        })
        .collect::<Vec<_>>()
        .into()
}

fn action(a: &Action, clean: &dyn Fn(&str) -> String) -> Value {
    let mut out = serde_json::Map::new();
    let kind = format!("{a:?}");
    let kind = kind.split([' ', '(', '{']).next().unwrap_or("");
    out.insert("type".into(), kind.into());
    out.insert("key".into(), clean(&a.key()).into());
    out.insert("target".into(), clean(&a.target()).into());
    match a {
        Action::Disable { name, .. } | Action::Enable { name, .. } | Action::Remove { name, .. } => {
            out.insert("name".into(), clean(name).into());
        }
        Action::Install { project, name, provides_id, requirement } => {
            out.insert("project".into(), clean(project).into());
            out.insert("name".into(), clean(name).into());
            out.insert("providesId".into(), clean(provides_id).into());
            out.insert("requirement".into(), json!(requirement));
        }
        Action::Update { name, mod_id, or_else_disable, requirement, .. } => {
            out.insert("name".into(), clean(name).into());
            out.insert("modId".into(), json!(mod_id));
            out.insert("orElseDisable".into(), (*or_else_disable).into());
            out.insert("requirement".into(), json!(requirement));
        }
        _ => {}
    }
    Value::Object(out)
}

fn chosen(all: &[Chosen], clean: &dyn Fn(&str) -> String) -> Value {
    all.iter()
        .map(|c| json!({"issue": issue(&c.issue, clean), "fix": fixes(std::slice::from_ref(&c.fix), clean)[0]}))
        .collect::<Vec<_>>()
        .into()
}

fn run_unit(dir: &Path, u: &Value) -> Result<Value> {
    use velo_doctor::{crash_analyzer as crash, fix_runner, rules, snapshot};
    let name = u["fn"].as_str().unwrap_or("");
    let mut a = u["a"].as_str().map(str::to_string);
    if let Some(file) = u["file"].as_str() {
        a = Some(String::from_utf8_lossy(&std::fs::read(dir.join(file))?).into_owned());
    }
    let b = u["b"].as_str();
    let text = a.as_deref().unwrap_or("");
    Ok(match name {
        "matches" => json!(snapshot::matches_element(u.get("a"), b)),
        "compare" => json!(match velo_core::modinfo::compare(text, b.unwrap_or("")) {
            std::cmp::Ordering::Less => -1,
            std::cmp::Ordering::Equal => 0,
            std::cmp::Ordering::Greater => 1,
        }),
        "fabricRange" => json!(crash::fabric_range(text)),
        "signature" => json!(crash::signature(text)),
        "errorsOnly" => json!(crash::errors_only(text)),
        "bare" => json!(fix_runner::bare(text)),
        "prettyId" => json!(rules::pretty_id(text)),
        "describe" => json!(rules::describe(&u["a"])),
        "requirementText" => json!(rules::requirement_text(&u["a"])),
        "newerThan" => json!(rules::newer_than(text)),
        "causeOf" => json!(cause_of(a.as_deref(), b)),
        "hash" => json!(snapshot::hash(text)),
        other => bail!("unknown unit {other}"),
    })
}

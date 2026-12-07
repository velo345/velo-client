//! `doctor/FixRunner`: carries out fixes - turns files on / off (renaming to `.disabled`, nothing is deleted), moves
//! files to the profile's backups folder, installs and updates from Modrinth with the dependencies the new version
//! needs, and changes the graphics API, memory or Iris' shader switch. One failing action never stops the others.

use crate::assets::{self, InstalledAsset};
use crate::context::Context;
use crate::diagnosis::{file_name, Action, Fix};
use crate::java::{self, re};
use crate::snapshot::{instance_id, mc, Snapshot};
use anyhow::{anyhow, bail, Result};
use std::path::{Path, PathBuf};
use velo_core::download::sha1_of;
use velo_core::instance::Instance;
use velo_core::modinfo;
use velo_core::modrinth::{self, ProjectVersion};
use velo_core::paths::Layout;
use velo_core::version::GameVersion;
use velo_core::{graphics, meta, settings::GcMode, store};

#[derive(Clone, Debug)]
pub struct Outcome {
    pub applied: Vec<Fix>,
    pub failures: Vec<String>,
}

pub fn run(ctx: &Context, instance: &Instance, fixes: &[Fix], progress: &mut dyn FnMut(&str, f64)) -> Outcome {
    let mut applied = Vec::new();
    let mut failures = Vec::new();
    let total: usize = fixes.iter().map(|f| f.actions.len()).sum();
    let mut done = 0;
    let mut current = instance.clone();
    for fix in fixes {
        let mut ok = true;
        for action in &fix.actions {
            progress(&format!("{}...", fix.label), done as f64 / total.max(1) as f64);
            if let Err(e) = apply(ctx, &mut current, action) {
                ok = false;
                failures.push(format!("{}: {e}", fix.label));
                velo_core::log::info(format!("Doctor: {} failed: {e}", fix.label));
            }
            done += 1;
        }
        if ok {
            applied.push(fix.clone());
        }
    }
    progress("Done", 1.0);
    Outcome { applied, failures }
}

fn apply(ctx: &Context, instance: &mut Instance, action: &Action) -> Result<()> {
    let env = &ctx.env;
    let id = instance_id(instance).to_string();
    let game_dir = env.instance_dir(&id);
    match action {
        Action::Disable { file, .. } => set_enabled(file, false)?,
        Action::Enable { file, .. } => set_enabled(file, true)?,
        Action::Remove { file, .. } => {
            if let Some(file) = existing(file) {
                let folder = file.parent().map(file_name).unwrap_or_default();
                let backups = game_dir.join("backups").join(folder);
                std::fs::create_dir_all(&backups)?;
                move_file(&file, &backups.join(file_name(&file)))?;
            }
        }
        Action::Install { project, name, requirement, .. } => install(ctx, instance, project, name, requirement.as_deref(), 0)?,
        Action::Update { .. } => update(ctx, instance, action)?,
        Action::SetGraphicsApi { value } => graphics::write(env, &id, value)?,
        Action::SetMemory { max_mb } => {
            instance.ram_min_mb = None;
            instance.ram_max_mb = (*max_mb != 0).then_some(*max_mb);
            env.ensure_instance_dirs(&id)?;
            store::save_instance(&Layout::new(env.root.clone()), instance)?;
        }
        Action::UseG1 => {
            let layout = Layout::new(env.root.clone());
            let mut settings = store::load_settings(&layout);
            settings.gc = GcMode::G1;
            for dir in ["config", "profiles", "capes", "logs"] {
                std::fs::create_dir_all(env.root.join(dir))?;
            }
            store::save_settings(&layout, &settings)?;
        }
        Action::DisableShaders => disable_shaders(&game_dir)?,
        Action::ClearFabricCache => clear_folder(&game_dir.join(".fabric"))?,
        Action::ClearEssentialCache => clear_folder(&game_dir.join("essential"))?,
        Action::ClearStartupCache => {
            for entry in std::fs::read_dir(&game_dir).into_iter().flatten().flatten() {
                let name = entry.file_name().to_string_lossy().into_owned();
                if name.starts_with("velo-cds-") && name.ends_with(".jsa") {
                    clear_folder(&entry.path())?;
                }
            }
        }
        Action::LowerRenderDistance { max } => lower_render_distance(&game_dir, *max)?,
        Action::SetOption { option, value } => set_option(&game_dir, option, value)?,
        Action::SetLoader { version } => {
            let game = GameVersion::by_id(mc(instance)).map_err(|_| anyhow!("Unsupported Minecraft version: {}", mc(instance)))?;
            // a mod can name a loader that was never released (">=0.20"): take the oldest build from there on
            let mut version = version.clone();
            if let Some(v) = version.as_deref().filter(|v| *v != game.fabric_loader) {
                if let Ok(builds) = meta::available_loaders(game.id) {
                    if !builds.is_empty() {
                        let all: Vec<&str> = builds.iter().map(|b| b.version.as_str()).collect();
                        version = Some(build_for(&all, v).ok_or_else(|| anyhow!("There is no Fabric Loader {v} for Minecraft {}.", game.id))?);
                    }
                }
            }
            meta::set_loader(env, &id, &game, version.as_deref())?;
        }
    }
    Ok(())
}

fn build_for(builds: &[&str], wanted: &str) -> Option<String> {
    if builds.contains(&wanted) {
        return Some(wanted.to_string());
    }
    builds.iter().filter(|b| meta::compare_loader(b, wanted).is_ge()).min_by(|a, b| meta::compare_loader(a, b)).map(|b| b.to_string())
}

fn clear_folder(folder: &Path) -> std::io::Result<()> {
    match std::fs::symlink_metadata(folder) {
        Err(_) => Ok(()),
        Ok(meta) if meta.is_dir() => std::fs::remove_dir_all(folder),
        Ok(_) => std::fs::remove_file(folder),
    }
}

fn move_file(from: &Path, to: &Path) -> Result<()> {
    std::fs::rename(from, to).map_err(|e| anyhow!("{} -> {}: {e}", from.display(), to.display()))
}

/// The file as it is on disk now, enabled or disabled.
fn existing(file: &Path) -> Option<PathBuf> {
    if file.exists() {
        return Some(file.to_path_buf());
    }
    let name = file_name(file);
    let other = match name.strip_suffix(".disabled") {
        Some(plain) => file.with_file_name(plain),
        None => file.with_file_name(format!("{name}.disabled")),
    };
    other.exists().then_some(other)
}

fn set_enabled(file: &Path, on: bool) -> Result<()> {
    let now = existing(file).ok_or_else(|| anyhow!("the file is gone"))?;
    let name = file_name(&now);
    match name.strip_suffix(".disabled") {
        Some(plain) if on => move_file(&now, &now.with_file_name(plain)),
        None if !on => move_file(&now, &now.with_file_name(format!("{name}.disabled"))),
        _ => Ok(()),
    }
}

/// Libraries whose mod id isn't their Modrinth project ("prism" there is an unrelated server plugin).
fn slug(mod_id: &str) -> &str {
    match mod_id {
        "puzzleslib" => "puzzles-lib",
        "forgeconfigapiport" => "forge-config-api-port",
        "balm-fabric" => "balm",
        "prism" => "prism-lib",
        "yet_another_config_lib_v3" => "yacl",
        "architectury" => "architectury-api",
        "owo" => "owo-lib",
        "fzzy_config" => "fzzy-config",
        "player-animator" => "playeranimator",
        "bookshelf" => "bookshelf-lib",
        "cardinal-components-base" | "cardinal-components-entity" => "cardinal-components-api",
        id if id.starts_with("legacy-fabric-") => "legacy-fabric-api",
        id => id,
    }
}

fn install(ctx: &Context, instance: &Instance, project: &str, name: &str, requirement: Option<&str>, depth: u32) -> Result<()> {
    let id = instance_id(instance);
    let game = mc(instance);
    let project = slug(project);
    let mut found = ctx.modrinth.project(project);
    if found.is_none() {
        // Mod ids aren't always Modrinth slugs: search by name and take a close hit.
        let hits = ctx.modrinth.search(name, "mod", game, "relevance", 0, 5)?;
        let want = norm(name);
        if let Some(hit) = hits.iter().find(|h| norm(&h.title) == want || norm(&h.slug) == norm(project)) {
            found = ctx.modrinth.project(&hit.project_id);
        }
        if found.is_none() {
            if let Some(first) = hits.first().filter(|h| norm(&h.title).contains(&want)) {
                found = ctx.modrinth.project(&first.project_id);
            }
        }
    }
    let found = found.ok_or_else(|| anyhow!("{name} isn't on Modrinth"))?;
    let version = match fitting(ctx, &found.id, game, requirement)? {
        Some(v) => Some(v),
        None => newest(ctx, &found.id, game).unwrap_or(None),
    }
    .ok_or_else(|| anyhow!("{name} has no version for Minecraft {game} yet"))?;
    download(ctx, instance, &version, None)?;
    if depth < 2 {
        let after = Snapshot::take(ctx, instance)?;
        let provided = after.provided(ctx);
        for dep in version.required_dependencies() {
            let dep_id = dep.project_id.as_deref().ok_or_else(|| anyhow!("a dependency without a project"))?;
            let Some(dep_project) = ctx.modrinth.project(dep_id) else {
                continue;
            };
            if !provided.contains_key(&dep_project.slug)
                && dep_id != "P7dR8mSH"
                && !assets::load_mods(&ctx.env, id).iter().any(|a| a.project_id.as_deref() == Some(dep_id))
            {
                install(ctx, instance, dep_id, &dep_project.title, None, depth + 1)?;
            }
        }
    }
    Ok(())
}

fn update(ctx: &Context, instance: &Instance, action: &Action) -> Result<()> {
    let Action::Update { file, name, or_else_disable, requirement, .. } = action else {
        bail!("not an update");
    };
    let file = existing(file).ok_or_else(|| anyhow!("the file is gone"))?;
    let game = mc(instance);
    let asset = assets::as_map(assets::load_mods(&ctx.env, instance_id(instance))).shift_remove(&file_name(&file).replace(".disabled", ""));
    let (project, current) = match asset {
        Some(asset) => (asset.project_id, asset.version_id),
        None => match ctx.modrinth.version_by_sha1(&sha1_of(&file)?) {
            Some(v) => (Some(v.project_id), Some(v.id)),
            None => (None, None),
        },
    };
    let newest = match (&project, requirement) {
        (None, _) => None,
        (Some(p), Some(r)) => fitting(ctx, p, game, Some(r))?,
        (Some(p), None) => newest(ctx, p, game)?,
    };
    match newest.filter(|v| Some(&v.id) != current.as_ref()) {
        Some(version) => download(ctx, instance, &version, Some(&file)),
        None if *or_else_disable => set_enabled(&file, false),
        None if project.is_none() => bail!("{name} isn't on Modrinth"),
        None => bail!("no newer {name} for Minecraft {game}"),
    }
}

/// `Stream.max`: of equals, the first.
fn latest(versions: impl Iterator<Item = ProjectVersion>) -> Option<ProjectVersion> {
    versions.reduce(|a, b| if a.date_published >= b.date_published { a } else { b })
}

fn number(v: &ProjectVersion) -> &str {
    v.version_number.as_deref().unwrap_or("")
}

/// The newest version for this Minecraft version whose number fits the range a mod asked for.
fn fitting(ctx: &Context, project: &str, game: &str, requirement: Option<&str>) -> Result<Option<ProjectVersion>> {
    let Some(requirement) = requirement else {
        return Ok(None);
    };
    // "id:xyz": that very Modrinth version (ClashResolver checked its jar)
    if let Some(id) = requirement.strip_prefix("id:") {
        return Ok(ctx.modrinth.version(id).filter(|v| fits(v, game)));
    }
    let versions = for_profile(ctx, project, game)?.into_iter();
    // no operator: exactly that version - the build metadata after + doesn't count
    if re!(r"^(?:[0-9][^\s<>=~^*]*)\z").is_match(requirement) {
        let exact = requirement.split('+').next().unwrap_or(requirement);
        let same = |a: &str, b: &str| a.to_lowercase() == b.to_lowercase();
        return Ok(latest(versions.filter(|v| same(&bare(number(v)), exact) || same(number(v), requirement))));
    }
    // Modrinth version numbers are sometimes prefixed ("26.2-0.29.5"), so the part after the last dash is tried too.
    Ok(latest(versions.filter(|v| {
        let n = number(v);
        modinfo::matches(requirement, n)
            || n.rfind('-').is_some_and(|dash| modinfo::matches(requirement, &n[dash + 1..]))
            || modinfo::matches(requirement, &bare(n))
    })))
}

/// "mc26.3-0.9.3-beta.3-fabric" -> "0.9.3-beta.3".
pub fn bare(version_number: &str) -> String {
    let v = re!(r"(?i)^(mc)?\d+\.\d+(\.\d+)?[-+_]").replace(version_number, "");
    let v = re!(r"(?i)[-+](fabric|quilt|forge|neoforge)$").replace(&v, "");
    match v.find('+') {
        Some(plus) if plus > 0 => v[..plus].to_string(),
        _ => v.into_owned(),
    }
}

fn newest(ctx: &Context, project: &str, game: &str) -> Result<Option<ProjectVersion>> {
    let stable = latest(
        for_profile(ctx, project, game)?
            .into_iter()
            .filter(|v| matches!(v.version_type.as_deref(), None | Some("release" | "beta"))),
    );
    Ok(match stable {
        Some(v) => Some(v),
        None => for_profile(ctx, project, game).ok().and_then(|all| latest(all.into_iter())),
    })
}

/// A build made for this profile's loader (Ornithe on 1.8.9 / 1.9.4, else Fabric) - never one for another loader.
fn fits(version: &ProjectVersion, game: &str) -> bool {
    modrinth::fits_loader(version, modrinth::loader_for(game))
}

fn for_profile(ctx: &Context, project: &str, game: &str) -> Result<Vec<ProjectVersion>> {
    Ok(ctx.modrinth.versions(project, game, "mod")?.into_iter().filter(|v| fits(v, game)).collect())
}

/// Downloads `version` into the mods folder; `replaces` goes to backups afterwards.
fn download(ctx: &Context, instance: &Instance, version: &ProjectVersion, replaces: Option<&Path>) -> Result<()> {
    let id = instance_id(instance);
    let file = version.primary_file().ok_or_else(|| anyhow!("the version has no file"))?;
    let mods = ctx.env.mods_dir(id);
    std::fs::create_dir_all(&mods)?;
    ctx.modrinth.download(&ctx.env, &file.url, &mods.join(&file.filename), file.sha1(), file.size)?;
    if let Some(project) = ctx.modrinth.project(&version.project_id) {
        assets::record_mod(
            &ctx.env,
            id,
            InstalledAsset {
                project_id: Some(project.id),
                version_id: Some(version.id.clone()),
                filename: Some(file.filename.clone()),
                title: Some(project.title),
                description: Some(project.description),
                icon_url: project.icon_url,
                version_number: version.version_number.clone(),
                project_type: Some("mod".into()),
                unknown: Default::default(),
            },
        )?;
    }
    if let Some(replaces) = replaces.filter(|r| file_name(r) != file.filename) {
        let backups = ctx.env.instance_dir(id).join("backups").join("mods");
        std::fs::create_dir_all(&backups)?;
        move_file(replaces, &backups.join(file_name(replaces)))?;
        assets::forget_mod(&ctx.env, id, &file_name(replaces).replace(".disabled", ""))?;
    }
    Ok(())
}

/// `Files.readAllLines` of a file that may be missing.
fn read_lines(file: &Path) -> Result<Vec<String>> {
    if !file.exists() {
        return Ok(Vec::new());
    }
    Ok(java::lines(&std::fs::read_to_string(file)?).into_iter().map(str::to_string).collect())
}

/// `Files.write(path, lines)`.
fn write_lines(file: &Path, lines: &[String]) -> Result<()> {
    let newline = if cfg!(windows) { "\r\n" } else { "\n" };
    let text: String = lines.iter().map(|l| format!("{l}{newline}")).collect();
    std::fs::write(file, text)?;
    Ok(())
}

fn set_option(game_dir: &Path, option: &str, value: &str) -> Result<()> {
    let file = game_dir.join("options.txt");
    let mut lines = read_lines(&file)?;
    let key = format!("{option}:");
    let mut found = false;
    for line in lines.iter_mut().filter(|l| l.starts_with(&key)) {
        *line = format!("{key}{value}");
        found = true;
    }
    if !found {
        lines.push(format!("{key}{value}"));
    }
    write_lines(&file, &lines)
}

fn lower_render_distance(game_dir: &Path, max: i32) -> Result<()> {
    let file = game_dir.join("options.txt");
    if !file.exists() {
        std::fs::write(&file, format!("renderDistance:{max}\nsimulationDistance:{}\n", max.min(8)))?;
        return Ok(());
    }
    let mut lines = read_lines(&file)?;
    let mut found = false;
    for line in lines.iter_mut() {
        let original = line.clone();
        for key in ["renderDistance:", "simulationDistance:"] {
            if let Some(rest) = original.strip_prefix(key) {
                found |= key == "renderDistance:";
                if java::strip(rest).parse::<i32>().map_or(true, |value| value > max) {
                    *line = format!("{key}{max}");
                }
            }
        }
    }
    if !found {
        lines.push(format!("renderDistance:{max}"));
    }
    write_lines(&file, &lines)
}

fn disable_shaders(game_dir: &Path) -> Result<()> {
    let props = game_dir.join("config").join("iris.properties");
    std::fs::create_dir_all(game_dir.join("config"))?;
    let mut lines = read_lines(&props)?;
    lines.retain(|l| !l.starts_with("enableShaders="));
    lines.push("enableShaders=false".into());
    write_lines(&props, &lines)
}

fn norm(s: &str) -> String {
    re!("[^a-z0-9]").replace_all(&s.to_lowercase(), "").into_owned()
}

#[cfg(test)]
mod loader_tests {
    #[test]
    fn an_unreleased_number_takes_the_oldest_build_from_there() {
        let builds = ["0.20.2", "0.20.1", "0.19.5"];
        assert_eq!(super::build_for(&builds, "0.20").as_deref(), Some("0.20.1"));
        assert_eq!(super::build_for(&builds, "0.20.2").as_deref(), Some("0.20.2"));
        assert_eq!(super::build_for(&builds, "0.30"), None);
    }

    #[test]
    fn library_ids_find_their_project() {
        assert_eq!(super::slug("puzzleslib"), "puzzles-lib");
        assert_eq!(super::slug("legacy-fabric-keybinding-api-v1-common"), "legacy-fabric-api");
        assert_eq!(super::slug("cloth-config"), "cloth-config");
    }
}

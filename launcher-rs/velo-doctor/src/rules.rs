//! `doctor/Rules`: problems you can see before pressing Play. Reads only the snapshot, so it runs on every change.

use crate::builtins;
use crate::context::Context;
use crate::diagnosis::{file_name, Action, Fix, Issue, Severity};
use crate::java::{self, hash_order, primitive_string, re, s};
use crate::snapshot::{instance_id, matches_element, mc, Snapshot};
use indexmap::IndexMap;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::Arc;
use velo_core::{graphics, meta};
use velo_core::modinfo::{self, ModInfo, Problem};

/// Fabric API and its modules are put in by the launcher for every profile; Velo's own jars too.
fn managed(id: &str) -> bool {
    id == "fabric" || id == "fabric-api" || id.starts_with("fabric-") && id != "fabric-language-kotlin" || id == "velo-client" || id == "velo-addons"
}

/// For a jar whose fabric.mod.json still says things like `${loader_version}`: Fabric never loads it.
pub const UNBUILT: &str = "Its file still has unfilled placeholders (like ${loader_version}), so Fabric can't load it. A newer loader won't help - whoever made it has to build it again.";

/// Mod id, what it does: mods that replace every player's cape with their own.
const CAPE_OVERRIDERS: [(&str, &str); 4] = [
    ("cosmetica", "puts its own cloaks on every player"),
    ("capes", "replaces cloaks with ones from other cloak services"),
    ("minecraftcapes", "replaces cloaks with MinecraftCapes ones"),
    ("cloaksplus", "replaces cloaks with Cloaks+ ones"),
];

/// Mods known to break each other that don't declare it (or declare it too loosely).
const KNOWN_CLASHES: [(&str, &str, &str); 3] = [
    ("optifabric", "sodium", "OptiFine (OptiFabric) and Sodium both replace the renderer - they can't run together."),
    ("optifabric", "iris", "OptiFine (OptiFabric) and Iris both handle shaders - they can't run together."),
    ("canvas", "sodium", "Canvas and Sodium both replace the renderer - they can't run together."),
];

pub fn check(ctx: &Context, snapshot: &Snapshot) -> Vec<Issue> {
    let mut issues = Vec::new();
    let provided = snapshot.provided(ctx);
    let enabled: Vec<&Arc<ModInfo>> = snapshot.enabled_mods().collect();
    let mc = mc(&snapshot.instance);

    for m in snapshot.mods.iter().filter(|m| m.enabled) {
        let file = file_name(&m.file);
        let disable = || Action::Disable { file: m.file.clone(), name: file.clone() };
        let remove = || Action::Remove { file: m.file.clone(), name: file.clone() };
        match m.problem {
            Problem::NotAJar => issues.push(issue(
                format!("broken:{file}"),
                Severity::Crash,
                format!("{file} is damaged"),
                "It isn't a readable mod file (a download that broke off, most likely). The game can't start with it.".into(),
                vec![fix("Remove it", Some("Moved to the profile's backups"), remove())],
            )),
            Problem::Forge | Problem::NeoForge => issues.push(issue(
                format!("wrong-loader:{file}"),
                Severity::Crash,
                format!("{file} is a {} mod", if m.problem == Problem::Forge { "Forge" } else { "NeoForge" }),
                "Velo profiles run Fabric - this mod needs a different loader and stops the game from starting. Look for its Fabric version on Modrinth.".into(),
                vec![fix("Turn it off", None, disable()), fix("Remove it", None, remove())],
            )),
            Problem::QuiltOnly => issues.push(issue(
                format!("wrong-loader:{file}"),
                Severity::Crash,
                format!("{file} only works on Quilt"),
                "Velo profiles run Fabric. This mod needs Quilt and stops the game from starting.".into(),
                vec![fix("Turn it off", None, disable())],
            )),
            Problem::NoMetadata => issues.push(issue(
                format!("not-a-mod:{file}"),
                Severity::Tip,
                format!("{file} isn't a Fabric mod"),
                "Fabric ignores it, so it does nothing here.".into(),
                vec![fix("Turn it off", None, disable())],
            )),
            Problem::None => {}
        }
    }

    // The same mod twice.
    let mut by_id: IndexMap<&str, Vec<&Arc<ModInfo>>> = IndexMap::new();
    for m in &enabled {
        if let Some(id) = m.id.as_deref().filter(|id| !managed(id)) {
            by_id.entry(id).or_default().push(m);
        }
    }
    for (id, mut sorted) in by_id {
        if sorted.len() < 2 {
            continue;
        }
        sorted.sort_by(|a, b| modinfo::compare(b.version.as_deref().unwrap_or("0"), a.version.as_deref().unwrap_or("0")));
        let fixes = sorted
            .iter()
            .enumerate()
            .map(|(keep, m)| {
                let off = sorted
                    .iter()
                    .enumerate()
                    .filter(|(other, _)| *other != keep)
                    .map(|(_, other)| Action::Disable { file: other.file.clone(), name: file_name(&other.file) })
                    .collect();
                let label = format!(
                    "{}v{}{}",
                    if keep == 0 { "Keep the newest (" } else { "Keep " },
                    s(&m.version),
                    if keep == 0 { ")" } else { "" }
                );
                Fix::new(label, Some("The other copies are turned off"), off)
            })
            .collect();
        issues.push(issue(
            format!("duplicate:{id}"),
            Severity::Crash,
            format!("{} is installed {} times", sorted[0].display_name(), sorted.len()),
            "Two copies of one mod stop the game from starting. Keep one.".into(),
            fixes,
        ));
    }

    let mut dependents: HashMap<&str, i32> = HashMap::new();
    for m in &enabled {
        for dep in m.depends.keys() {
            *dependents.entry(dep).or_default() += 1;
        }
    }

    for &m in &enabled {
        let Some(mod_id) = m.id.as_deref().filter(|id| !managed(id)) else {
            continue;
        };
        let name = m.display_name();
        let update = |or_else_disable: bool| Action::Update {
            file: m.file.clone(),
            name: name.clone(),
            mod_id: m.id.clone(),
            or_else_disable,
            requirement: None,
        };
        if other_loader_build(snapshot, m) {
            // No "Update": the newest build of it is for that other loader too (VELO-240).
            let loader = if velo_core::modrinth::loader_for(mc) == "ornithe" { "Ornithe" } else { "Fabric" };
            issues.push(issue(
                format!("wrong-loader:{}", file_name(&m.file)),
                Severity::Crash,
                format!("{name} is made for another mod loader"),
                format!("This is its Legacy Fabric build - it doesn't work on {loader} and stops the game from starting."),
                vec![off(m)],
            ));
            continue;
        }
        if m.environment.as_deref() == Some("server") {
            issues.push(issue(
                format!("server-only:{mod_id}"),
                Severity::Problem,
                format!("{name} only works on servers"),
                "It's made for a server, not for playing - it can stop the game from starting.".into(),
                vec![off(m)],
            ));
        }
        for (id, requirement) in hash_order(&m.depends) {
            if managed(id) {
                continue;
            }
            if requirement.to_string().contains("${") {
                issues.push(issue(
                    format!("unbuilt:{mod_id}"),
                    Severity::Crash,
                    format!("{name} was built wrong"),
                    UNBUILT.into(),
                    vec![off(m)],
                ));
                break;
            }
            if let Some(have) = provided.get(id.as_str()) {
                if matches_element(Some(requirement), Some(have)) {
                    continue;
                }
                let want = describe(requirement);
                match id.as_str() {
                    "minecraft" => issues.push(issue(
                        format!("wrong-mc:{mod_id}"),
                        Severity::Crash,
                        format!("{name} is made for Minecraft {want}"),
                        format!("This profile is Minecraft {mc} - this version of {name} won't start on it."),
                        vec![
                            fix(
                                &format!("Update {name}"),
                                Some(&format!("Switches to its version for {mc} (or turns it off if there's none yet)")),
                                update(true),
                            ),
                            off(m),
                        ],
                    )),
                    "java" => issues.push(issue(
                        format!("wrong-java:{mod_id}"),
                        Severity::Crash,
                        format!("{name} needs Java {want}"),
                        format!("Minecraft {mc} runs on Java {}.", snapshot.java_major),
                        vec![fix(&format!("Update {name}"), None, update(true)), off(m)],
                    )),
                    "fabricloader" | "fabric-loader" => {
                        // The loader isn't a file in mods/: a newer one is the fix, not losing the mod.
                        let mut fixes = Vec::new();
                        if let Some(v) = newer_loader(requirement, &snapshot.loader_version) {
                            fixes.push(fix(
                                &format!("Use Fabric Loader {v}"),
                                Some(&format!("Instead of {} - only for this profile", snapshot.loader_version)),
                                Action::SetLoader { version: Some(v) },
                            ));
                        }
                        // without a loader that fits, a mod with no other build can only be turned off
                        let or_off = fixes.is_empty();
                        fixes.push(fix(&format!("Update {name}"), None, update(or_off)));
                        fixes.push(off(m));
                        issues.push(issue(
                            format!("wrong-loader-version:{mod_id}"),
                            Severity::Crash,
                            format!("{name} needs Fabric Loader {want}"),
                            format!("This profile runs Fabric Loader {} - this version of the mod expects another one.", snapshot.loader_version),
                            fixes,
                        ));
                    }
                    _ => {
                        let dep_mod = snapshot.enabled_by_id(id);
                        let dep_name = dep_mod.map_or_else(|| id.clone(), |d| d.display_name());
                        let mut fixes = Vec::new();
                        if let Some(dep) = dep_mod {
                            fixes.push(fix(
                                &format!("Update {dep_name}"),
                                Some(&format!("Gets the newest {dep_name} for {mc}")),
                                Action::Update {
                                    file: dep.file.clone(),
                                    name: dep_name.clone(),
                                    mod_id: Some(id.clone()),
                                    or_else_disable: false,
                                    requirement: None,
                                },
                            ));
                        }
                        fixes.push(fix(&format!("Update {name}"), None, update(false)));
                        fixes.push(off(m));
                        issues.push(issue(
                            format!("dep-version:{mod_id}:{id}"),
                            Severity::Crash,
                            format!("{name} needs {dep_name} {want}"),
                            format!("You have {dep_name} {have}. The game won't start until they fit together."),
                            fixes,
                        ));
                    }
                }
                continue;
            }
            let mut disabled = snapshot.disabled_providers(id);
            // turning a wrong-loader build back on only brings its crash back
            disabled.retain(|d| !other_loader_build(snapshot, d));
            if let Some(dep) = disabled.first() {
                let dep_name = dep.display_name();
                issues.push(issue(
                    format!("dep-disabled:{mod_id}:{id}"),
                    Severity::Crash,
                    format!("{name} needs {dep_name}, which is turned off"),
                    "Without it the game can't start.".into(),
                    vec![
                        fix(&format!("Turn {dep_name} on"), None, Action::Enable { file: dep.file.clone(), name: dep_name.clone() }),
                        off(m),
                    ],
                ));
            } else {
                let dep_name = pretty_id(id);
                issues.push(issue(
                    format!("dep-missing:{mod_id}:{id}"),
                    Severity::Crash,
                    format!("{name} needs {dep_name}, which isn't installed"),
                    "Without it the game can't start.".into(),
                    vec![
                        fix(
                            &format!("Install {dep_name}"),
                            Some(&format!("From Modrinth, the version for {mc}")),
                            Action::Install {
                                project: id.clone(),
                                name: dep_name.clone(),
                                provides_id: id.clone(),
                                requirement: requirement_text(requirement),
                            },
                        ),
                        off(m),
                    ],
                ));
            }
        }
        for (other, requirement) in hash_order(&m.breaks) {
            clash(&mut issues, snapshot, &provided, &dependents, m, other, requirement, Severity::Crash);
        }
        for (other, requirement) in hash_order(&m.conflicts) {
            clash(&mut issues, snapshot, &provided, &dependents, m, other, requirement, Severity::Problem);
        }
        if let Some(foreign) = foreign_client(m) {
            issues.push(issue(
                format!("foreign-client:{mod_id}"),
                Severity::Crash,
                format!("{name} only works in the {foreign} launcher"),
                format!("It was copied over from {foreign} and needs that launcher's own files - here it stops the game from starting."),
                vec![off(m)],
            ));
            continue;
        }
        if let Some(builtin) = builtins::feature_for(Some(mod_id), m.name.as_deref()) {
            issues.push(issue(
                format!("velo-has:{mod_id}"),
                Severity::Tip,
                format!("Velo already has {builtin}"),
                format!("{name} does what Velo's {builtin} already does - running both can double up or clash."),
                vec![off(m)],
            ));
        }
    }

    // Mods that draw their own capes over everyone's.
    for (id, what) in CAPE_OVERRIDERS {
        if let Some(m) = snapshot.enabled_by_id(id) {
            let name = m.display_name();
            issues.push(issue(
                format!("cape-override:{id}"),
                Severity::Problem,
                format!("{name} hides your Velo cloak"),
                format!("{name} {what} - your Velo cloak (and everyone else's) doesn't show while it's on."),
                vec![off(m)],
            ));
        }
    }

    for (first, second, why) in KNOWN_CLASHES {
        if let (Some(a), Some(b)) = (snapshot.enabled_by_id(first), snapshot.enabled_by_id(second)) {
            issues.push(issue(
                format!("clash:{first}:{second}"),
                Severity::Crash,
                format!("{} and {} don't work together", a.display_name(), b.display_name()),
                why.into(),
                vec![off(a), off(b)],
            ));
        }
    }

    let iris = snapshot.enabled_by_id("iris");
    if let Some(iris) = iris.filter(|_| graphics::supported(mc) && snapshot.graphics_api != graphics::OPENGL) {
        // Shaders switched on: they silently don't work - a real problem. Switched off: Iris just idles.
        let on = iris_shaders_on(ctx, snapshot);
        issues.push(issue(
            "iris-vulkan".into(),
            if on { Severity::Problem } else { Severity::Tip },
            "Iris needs OpenGL".into(),
            if on { "This profile runs on Vulkan, where your shaders can't work." } else { "This profile runs on Vulkan - Iris does nothing there." }.into(),
            vec![
                fix("Switch to OpenGL", Some("Applies on the next start"), Action::SetGraphicsApi { value: graphics::OPENGL.into() }),
                off(iris),
            ],
        ));
    }
    if !snapshot.shaders.is_empty() && iris.is_none() && snapshot.enabled_by_id("oculus").is_none() {
        let mut install = vec![Action::Install { project: "iris".into(), name: "Iris".into(), provides_id: "iris".into(), requirement: None }];
        if graphics::supported(mc) {
            install.push(Action::SetGraphicsApi { value: graphics::OPENGL.into() });
        }
        issues.push(issue(
            "shaders-no-iris".into(),
            Severity::Tip,
            "Shader packs need Iris".into(),
            "You have shader packs installed, but nothing that can run them.".into(),
            vec![Fix::new("Install Iris", None, install)],
        ));
    }

    for pack in snapshot.packs.iter().filter(|p| p.broken) {
        issues.push(issue(
            format!("pack-broken:{}", pack.name),
            Severity::Problem,
            format!("The resource pack {} is broken", re!("\u{a7}.").replace_all(&pack.name, "")),
            "It's empty or has no readable pack.mcmeta, so the game skips it or fails while loading.".into(),
            vec![fix("Turn it off", None, Action::Disable { file: pack.file.clone(), name: pack.name.clone() })],
        ));
    }

    let mod_count = enabled.len();
    if let Some(ram) = snapshot.ram_max_mb {
        let physical = (ctx.machine)().total_mb;
        if ram < 2048 && mod_count > 30 {
            issues.push(issue(
                "memory-low".into(),
                Severity::Problem,
                format!("Not enough memory for {mod_count} mods"),
                format!("Only {ram} MB is set - big mod lists run out and crash."),
                vec![fix("Use automatic memory", Some("Velo picks the right amount for your PC and mods"), Action::SetMemory { max_mb: 0 })],
            ));
        } else if physical > 0 && ram as f64 > physical as f64 * 0.8 {
            issues.push(issue(
                "memory-high".into(),
                Severity::Problem,
                "Memory is set higher than your PC can give".into(),
                format!("{ram} MB of {physical} MB - the system starts swapping and the game stutters or crashes."),
                vec![fix("Use automatic memory", None, Action::SetMemory { max_mb: 0 })],
            ));
        }
    }
    issues
}

#[allow(clippy::too_many_arguments)]
fn clash(
    issues: &mut Vec<Issue>,
    snapshot: &Snapshot,
    provided: &HashMap<String, String>,
    dependents: &HashMap<&str, i32>,
    m: &Arc<ModInfo>,
    other_id: &str,
    requirement: &Value,
    severity: Severity,
) {
    let have = provided.get(other_id);
    let other = snapshot.enabled_by_id(other_id);
    // "*" = a version the planner only imagines - it never matches a "breaks" range.
    let (Some(have), Some(other)) = (have, other) else {
        return;
    };
    if have == "*" || Arc::ptr_eq(other, m) || !matches_element(Some(requirement), Some(have)) {
        return;
    }
    // Turn off whichever fewer other mods need; on a tie the one that declared the clash (usually the add-on).
    let count = |id: Option<&str>| id.and_then(|id| dependents.get(id)).copied().unwrap_or(0);
    let off_other = count(Some(other_id)) < count(m.id.as_deref());
    let first = if off_other { off(other) } else { off(m) };
    let second = if off_other { off(m) } else { off(other) };
    // Only OLD versions of the other mod clash: updating it keeps both - offered first.
    let newer = requirement_text(requirement).and_then(|r| newer_than(&r));
    let crash = severity == Severity::Crash;
    let id = format!("{}{}:{other_id}", if crash { "breaks:" } else { "conflicts:" }, s(&m.id));
    let (name, other_name) = (m.display_name(), other.display_name());
    let title = format!("{name} doesn't work with {other_name}{}", if crash { String::new() } else { format!(" {have}") });
    if let Some(newer) = newer {
        let wanted = describe(&Value::String(newer.clone()));
        let update = fix(
            &format!("Update {other_name}"),
            Some(&format!("To {wanted} - then both work")),
            Action::Update {
                file: other.file.clone(),
                name: other_name.clone(),
                mod_id: Some(other_id.to_string()),
                or_else_disable: false,
                requirement: Some(newer),
            },
        );
        issues.push(issue(id, severity, title, format!("{name} needs {other_name} {wanted} - you have {have}."), vec![update, first, second]));
        return;
    }
    let detail = if crash {
        "Its author says the game breaks with both installed. Keep one."
    } else {
        "Its author says they clash - expect bugs with both."
    };
    issues.push(issue(id, severity, title, detail.into(), vec![first, second]));
}

/// `"<2.6.23"` -> `">=2.6.23"` (the versions that don't clash); `None` when the clash isn't "old versions only".
pub fn newer_than(range: &str) -> Option<String> {
    let r = java::trim(range);
    if r.contains(' ') || r.contains("||") {
        return None;
    }
    if let Some(v) = r.strip_prefix("<=") {
        return Some(format!(">{}", java::trim(v)));
    }
    r.strip_prefix('<').map(|v| format!(">={}", java::trim(v)))
}

/// A build made for Legacy Fabric: it needs Legacy Fabric's API, or (on an Ornithe profile) its version or file is
/// tagged "+legacy" / "-legacy" the way those builds are. Modrinth lists such builds under "fabric" too.
pub(crate) fn other_loader_build(snapshot: &Snapshot, m: &ModInfo) -> bool {
    if m.depends.keys().any(|d| d.starts_with("legacy-fabric") || d.starts_with("legacyfabric")) {
        return true;
    }
    if velo_core::modrinth::loader_for(mc(&snapshot.instance)) != "ornithe" {
        return false;
    }
    let name = file_name(&m.file).replace(".disabled", "");
    let stem = name.strip_suffix(".jar").unwrap_or(&name);
    let tag = re!(r"(?i)[+\-]legacy(?:[+\-.]|$)");
    m.version.as_deref().is_some_and(|v| tag.is_match(v)) || tag.is_match(stem)
}

pub(crate) fn off(m: &ModInfo) -> Fix {
    let name = m.display_name();
    fix(
        &format!("Turn {name} off"),
        Some("It stays installed - turn it back on any time"),
        Action::Disable { file: m.file.clone(), name: name.clone() },
    )
}

fn fix(label: &str, detail: Option<&str>, action: Action) -> Fix {
    Fix::new(label, detail, vec![action])
}

fn issue(id: String, severity: Severity, title: String, detail: String, fixes: Vec<Fix>) -> Issue {
    Issue { id, severity, title, detail, fixes, tried: Vec::new() }
}

/// The raw range for picking a fitting version; `None` for "any".
pub fn requirement_text(requirement: &Value) -> Option<String> {
    let r = match requirement {
        Value::Array(a) if a.len() == 1 => primitive_string(&a[0]),
        other => primitive_string(other),
    };
    r.filter(|r| !java::is_blank(r) && r != "*")
}

/// `">=0.5.8"` -> "0.5.8 or newer" - what the player reads.
pub fn describe(requirement: &Value) -> String {
    let r = primitive_string(requirement).unwrap_or_else(|| requirement.to_string());
    let r = r.replace(['"', '[', ']'], "");
    let r = java::strip(&r);
    if let Some(v) = r.strip_prefix(">=") {
        return format!("{v} or newer");
    }
    r.strip_prefix(['~', '^']).unwrap_or(r).to_string()
}

/// The oldest loader the requirement names that is newer than the profile's and satisfies it.
fn newer_loader(requirement: &Value, current: &str) -> Option<String> {
    re!(r"\d+\.\d+(?:\.\d+)*")
        .find_iter(&requirement.to_string())
        .map(|v| v.as_str().to_string())
        .filter(|v| meta::compare_loader(v, current).is_gt() && matches_element(Some(requirement), Some(v)))
        .min_by(|a, b| meta::compare_loader(a, b))
}

/// "cloth-config" -> "Cloth Config".
pub fn pretty_id(id: &str) -> String {
    const UPPER: [&str; 9] = ["api", "lib", "ui", "hud", "gui", "jei", "emi", "rei", "yacl"];
    let words: Vec<String> = id
        .split(['-', '_'])
        .filter(|p| !p.is_empty())
        .map(|part| {
            if UPPER.contains(&part) {
                return part.to_uppercase();
            }
            let mut chars = part.chars();
            let first = chars.next().unwrap_or(' ');
            // Character.toUpperCase: one char to one char, nothing outside the BMP
            let mut upper = first.to_uppercase();
            let first = match (upper.next(), upper.next()) {
                (Some(u), None) if first.len_utf16() == 1 => u,
                _ => first,
            };
            format!("{first}{}", chars.as_str())
        })
        .collect();
    words.join(" ")
}

/// Mods that belong to another client's launcher.
fn foreign_client(m: &ModInfo) -> Option<&'static str> {
    for package in &m.packages {
        if package.starts_with("net.digitalingot") {
            return Some("Feather");
        }
        if package.starts_with("com.moonsworth") || package.starts_with("gg.lunarclient") {
            return Some("Lunar");
        }
        if package.starts_with("net.badlion") {
            return Some("Badlion");
        }
    }
    let id = m.id.as_deref().unwrap_or("").to_lowercase();
    (id == "feather" || id.starts_with("feather-")).then_some("Feather")
}

/// Iris' `config/iris.properties`: shaders switched on with a pack picked.
pub fn iris_shaders_on(ctx: &Context, snapshot: &Snapshot) -> bool {
    let file = ctx.env.instance_dir(instance_id(&snapshot.instance)).join("config").join("iris.properties");
    let Some(p) = std::fs::read(file).ok().and_then(|bytes| java::properties(&bytes)) else {
        return false;
    };
    p.get("enableShaders").map(String::as_str) == Some("true") && !java::is_blank(p.get("shaderPack").map_or("", String::as_str))
}

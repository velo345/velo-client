//! VELO-240 (launcher 1.6.1, Ornithe 1.8.9 profile): ViaVersion without ViaFabric. The dependency fix installed
//! ViaFabric's Legacy Fabric build ("+legacy", listed on Modrinth under "fabric"), the game crashed in its entrypoint,
//! and the Doctor looped Update / Turn off / Turn on. Built from that report's mod list and crash; Modrinth is a
//! hand-written fixture, no network.

use serde_json::{json, Value};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::memory::Machine;
use velo_core::modrinth::{self, Project, ProjectVersion, SearchHit};
use velo_doctor::*;

/// The crash report's head, as the player sent it.
const CRASH: &str = "---- Minecraft Crash Report ----
// Shall we play a game?

Time: 29-11-26, 7:46 p. m.
Description: Initializing game

java.lang.RuntimeException: Could not execute entrypoint stage 'main' due to errors, provided by 'viafabric' at 'com.viaversion.fabric.common.ViaFabric'!
\tat net.fabricmc.loader.impl.FabricLoaderImpl.lambda$invokeEntrypoints$0(FabricLoaderImpl.java:418)
\tat net.fabricmc.loader.impl.util.ExceptionUtil.gatherExceptions(ExceptionUtil.java:33)
\tat net.fabricmc.loader.impl.FabricLoaderImpl.invokeEntrypoints(FabricLoaderImpl.java:416)
\tat net.fabricmc.loader.impl.game.minecraft.Hooks.startClient(Hooks.java:52)
\tat knot//net.minecraft.client.Minecraft.m_81815981(Minecraft.java:349)
\tat knot//net.minecraft.client.Minecraft.m_64667605(Minecraft.java:310)
\tat knot//net.minecraft.client.main.Main.main(Main.java:124)
\tat net.fabricmc.loader.impl.game.minecraft.MinecraftGameProvider.launch(MinecraftGameProvider.java:517)
\tat net.fabricmc.loader.impl.launch.knot.Knot.launch(Knot.java:72)
\tat net.fabricmc.loader.impl.launch.knot.KnotClient.main(KnotClient.java:23)
Caused by: java.lang.IllegalStateException: ViaFabric sub-mod didn't load correctly. Please ensure you have Fabric API installed from here: https://modrinth.com/mod/fabric-api/versions
\tat knot//com.viaversion.fabric.common.ViaFabric.onInitialize(ViaFabric.java:29)
\tat net.fabricmc.loader.impl.FabricLoaderImpl.invokeEntrypoints(FabricLoaderImpl.java:414)
\t... 7 more
";

/// The report's mods (minus Velo's own jar, which the test can't build), id and version from their file names.
const OTHER_MODS: [(&str, &str, &str); 9] = [
    ("Ksyxis-1.4.6.jar", "ksyxis", "1.4.6"),
    ("Sarcio-1.2.0.jar", "sarcio", "1.2.0"),
    ("WindowsPriorityBoost-1.0.0.jar", "windowsprioritiyboost", "1.0.0"),
    ("argentum-1.1.0.jar", "argentum", "1.1.0"),
    ("argentum-extras-1.1.0.jar", "argentum-extras", "1.1.0"),
    ("cera-1.1.0.jar", "cera", "1.1.0"),
    ("exploint-1.1.0+mc1.8.9.jar", "exploint", "1.1.0+mc1.8.9"),
    ("ornithe-standard-libraries-0.26.3.jar", "osl", "0.26.3"),
    ("pylon-0.3.0.jar", "pylon", "0.3.0"),
];

const VIAFABRIC_LEGACY: &str = "ViaFabric-0.4.19+110-legacy.jar";

fn version(id: &str, number: &str, loaders: &[&str], date: &str) -> ProjectVersion {
    serde_json::from_value(json!({
        "id": id,
        "project_id": "viafabric-id",
        "version_number": number,
        "game_versions": ["1.8.9"],
        "loaders": loaders,
        "version_type": "release",
        "date_published": date,
        "files": [{"url": format!("https://cdn.example/{id}.jar"), "filename": format!("ViaFabric-{number}.jar"), "primary": true, "size": -1}],
    }))
    .unwrap()
}

/// What Modrinth answers for ViaFabric on 1.8.9: its Legacy Fabric builds (tagged "fabric", as on the live API, and
/// "legacy-fabric"), plus optionally an Ornithe one.
fn viafabric_versions(with_ornithe: bool) -> Vec<ProjectVersion> {
    let mut out = vec![
        version("legacy-a", "0.4.21+130-legacy", &["fabric"], "2026-01-06T00:00:00Z"),
        version("legacy-b", "0.4.21+131-legacy", &["legacy-fabric"], "2026-02-01T00:00:00Z"),
    ];
    if with_ornithe {
        out.push(version("ornithe-a", "0.4.21+ornithe", &["ornithe"], "2025-12-01T00:00:00Z"));
    }
    out
}

struct Fake {
    versions: Vec<ProjectVersion>,
    jar: PathBuf,
    downloads: Mutex<Vec<String>>,
}

impl Modrinth for Fake {
    fn project(&self, id: &str) -> Option<Project> {
        (id == "viafabric" || id == "viafabric-id")
            .then(|| serde_json::from_value(json!({"id": "viafabric-id", "slug": "viafabric", "title": "ViaFabric"})).unwrap())
    }
    fn search(&self, _q: &str, _k: &str, _g: &str, _s: &str, _o: usize, _l: usize) -> anyhow::Result<Vec<SearchHit>> {
        Ok(Vec::new())
    }
    fn versions(&self, project: &str, _game: &str, _kind: &str) -> anyhow::Result<Vec<ProjectVersion>> {
        // loose on purpose: the Doctor itself must throw out builds for another loader
        Ok(if project == "viafabric-id" || project == "viafabric" { self.versions.clone() } else { Vec::new() })
    }
    fn version(&self, id: &str) -> Option<ProjectVersion> {
        self.versions.iter().find(|v| v.id == id).cloned()
    }
    fn version_by_sha1(&self, _sha1: &str) -> Option<ProjectVersion> {
        None
    }
    fn download(&self, _env: &Env, url: &str, dest: &Path, _sha1: Option<&str>, _size: i64) -> anyhow::Result<()> {
        self.downloads.lock().unwrap().push(url.to_string());
        std::fs::copy(&self.jar, dest)?;
        Ok(())
    }
}

fn jar(path: &Path, meta: Value) {
    let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
    zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
    zip.write_all(meta.to_string().as_bytes()).unwrap();
    zip.finish().unwrap();
}

struct Setup {
    ctx: Context,
    instance: Instance,
    fake: Arc<Fake>,
    mods: PathBuf,
}

fn setup(name: &str, mc: &str, with_ornithe: bool, viafabric: Option<&str>) -> Setup {
    let home = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join("velo-240").join(name);
    let _ = std::fs::remove_dir_all(&home);
    let env = Arc::new(Env {
        app_version: "1.6.1".into(),
        dev: true,
        root: home.join(".velo-client-dev"),
        shared_root: home.join(".velo-client"),
        resources: home.join("resources"),
        java_home: PathBuf::from("/nonexistent"),
        java_feature: 25,
    });
    let instance = Instance { id: Some("p".into()), name: Some("Velo Client (1.8.9)".into()), mc_version: Some(mc.into()), ..Default::default() };
    let mods = env.mods_dir("p");
    std::fs::create_dir_all(&mods).unwrap();
    for (file, id, v) in OTHER_MODS {
        jar(&mods.join(file), json!({"schemaVersion": 1, "id": id, "version": v}));
    }
    // ViaVersion's Fabric metadata asks for ViaFabric (that's where dep-missing:viaversion:viafabric came from)
    jar(
        &mods.join("ViaVersion-5.12.1-SNAPSHOT.jar"),
        json!({"schemaVersion": 1, "id": "viaversion", "name": "ViaVersion", "version": "5.12.1-SNAPSHOT", "depends": {"viafabric": "*"}}),
    );
    let legacy = json!({"schemaVersion": 1, "id": "viafabric", "name": "ViaFabric", "version": "0.4.19+110-legacy"});
    if let Some(file) = viafabric {
        jar(&mods.join(file), legacy.clone());
    }
    let download_jar = home.join("download.jar");
    jar(&download_jar, json!({"schemaVersion": 1, "id": "viafabric", "name": "ViaFabric", "version": "0.4.21+ornithe"}));
    let fake = Arc::new(Fake { versions: viafabric_versions(with_ornithe), jar: download_jar, downloads: Mutex::new(Vec::new()) });
    let mut ctx = Context::new(env);
    ctx.machine = Arc::new(|| Machine { total_mb: 7917, available_mb: 3567 });
    ctx.modrinth = fake.clone();
    ctx.server = Arc::new(Server::default); // never talk to Velo's server
    Setup { ctx, instance, fake, mods }
}

fn labels(d: &Diagnosis, id: &str) -> Vec<String> {
    d.issues.iter().find(|i| i.id == id).map(|i| i.fixes.iter().map(|f| f.label.clone()).collect()).unwrap_or_default()
}

fn all_labels(d: &Diagnosis) -> Vec<String> {
    d.issues.iter().flat_map(|i| i.fixes.iter().map(|f| f.label.clone())).collect()
}

fn apply_fix(s: &Setup, d: &Diagnosis, issue: &str, label: &str) -> Applied {
    let issue = d.issues.iter().find(|i| i.id == issue).unwrap_or_else(|| panic!("no {issue} in {:?}", ids(d))).clone();
    let fix = issue.fixes.iter().find(|f| f.label == label).unwrap_or_else(|| panic!("no fix {label}")).clone();
    apply(&s.ctx, &s.instance, d, &[Chosen { issue, fix }], &mut |_, _| {}).unwrap()
}

fn ids(d: &Diagnosis) -> Vec<String> {
    d.issues.iter().map(|i| i.id.clone()).collect()
}

#[test]
fn velo_240_loader_filter() {
    assert_eq!(modrinth::loader_for("1.8.9"), "ornithe");
    assert_eq!(modrinth::loader_for("1.9.4"), "ornithe");
    assert_eq!(modrinth::loader_for("1.21.11"), "fabric");
    let fits = |v: &ProjectVersion, mc: &str| modrinth::fits_loader(v, modrinth::loader_for(mc));
    let all = viafabric_versions(true);
    let on_ornithe: Vec<&str> = all.iter().filter(|v| fits(v, "1.8.9")).map(|v| v.id.as_str()).collect();
    assert_eq!(on_ornithe, ["ornithe-a"]);
    let on_fabric: Vec<&str> = all.iter().filter(|v| fits(v, "1.21.11")).map(|v| v.id.as_str()).collect();
    assert_eq!(on_fabric, ["legacy-a"], "a plain fabric build fits Fabric; legacy-fabric never does");
    // multi-loader jars list "legacy-fabric" next to "ornithe" (live Modrinth: Pylon, Ksyxis) - they must stay installable
    let pylon = version("pylon-a", "0.3.0", &["babric", "fabric", "legacy-fabric", "ornithe"], "2026-01-01T00:00:00Z");
    assert!(fits(&pylon, "1.8.9"));
}

/// The report's first step: ViaVersion alone. No Ornithe ViaFabric exists, so nothing may be installed; the next
/// offer is turning ViaVersion off, and nothing loops.
#[test]
fn velo_240_dep_missing_installs_no_wrong_loader_build() {
    let s = setup("dep-missing", "1.8.9", false, None);
    let d = check(&s.ctx, &s.instance).unwrap();
    let issue = "dep-missing:viaversion:viafabric";
    assert_eq!(labels(&d, issue), ["Install Viafabric", "Turn ViaVersion off"]);
    let out = apply_fix(&s, &d, issue, "Install Viafabric");
    assert!(out.applied.is_empty(), "install must fail: {:?}", out.applied);
    assert!(s.fake.downloads.lock().unwrap().is_empty(), "downloaded {:?}", s.fake.downloads.lock().unwrap());
    assert!(!s.mods.read_dir().unwrap().flatten().any(|e| e.file_name().to_string_lossy().to_lowercase().starts_with("viafabric")));
    assert_eq!(labels(&out.after, issue), ["Turn ViaVersion off"], "{:?}", out.after.issues);
    let out = apply_fix(&s, &out.after, issue, "Turn ViaVersion off");
    assert_eq!(out.applied.len(), 1);
    assert!(out.after.issues.iter().all(|i| i.severity != Severity::Crash), "{:?}", ids(&out.after));
}

/// Same profile, but an Ornithe build exists: that one (and only that one) is installed.
#[test]
fn velo_240_dep_missing_picks_ornithe_build() {
    let s = setup("ornithe-build", "1.8.9", true, None);
    let d = check(&s.ctx, &s.instance).unwrap();
    let out = apply_fix(&s, &d, "dep-missing:viaversion:viafabric", "Install Viafabric");
    assert_eq!(out.applied.len(), 1, "{:?}", out.failures);
    assert_eq!(*s.fake.downloads.lock().unwrap(), ["https://cdn.example/ornithe-a.jar"]);
}

/// The state the player was stuck in: the "+legacy" jar is in the profile and crashed. It's recognised as made for
/// another loader (no "Update"), turning it off never leads to "Turn ViaFabric on", and ViaVersion is what goes off.
#[test]
fn velo_240_legacy_jar_present_is_turned_off_not_looped() {
    let s = setup("legacy-present", "1.8.9", false, Some(VIAFABRIC_LEGACY));
    let d = check(&s.ctx, &s.instance).unwrap();
    let wrong = format!("wrong-loader:{VIAFABRIC_LEGACY}");
    assert_eq!(labels(&d, &wrong), ["Turn ViaFabric off"], "{:?}", ids(&d));

    let crashed = after_crash(&s.ctx, &s.instance, Some(CRASH), None, -1).unwrap();
    assert!(crashed.crash_signature.is_some());
    assert_eq!(labels(&crashed, "culprit:viafabric"), ["Turn ViaFabric off"], "{:?}", ids(&crashed));
    assert!(!all_labels(&crashed).iter().any(|l| l.starts_with("Update")), "{:?}", all_labels(&crashed));

    // "Fix all" as one plan: never turns ViaFabric back on
    let plan = plan_all(&s.ctx, &s.instance, &crashed).unwrap();
    assert!(!plan.iter().any(|c| c.fix.label == "Turn ViaFabric on"), "{:?}", plan.iter().map(|c| &c.fix.label).collect::<Vec<_>>());

    let out = apply_fix(&s, &crashed, "culprit:viafabric", "Turn ViaFabric off");
    assert_eq!(out.applied.len(), 1);
    assert!(s.mods.join(format!("{VIAFABRIC_LEGACY}.disabled")).exists());
    assert!(!all_labels(&out.after).iter().any(|l| l == "Turn ViaFabric on"), "{:?}", out.after.issues);
    let issue = "dep-missing:viaversion:viafabric";
    assert_eq!(labels(&out.after, issue), ["Install Viafabric", "Turn ViaVersion off"], "{:?}", ids(&out.after));
    let out = apply_fix(&s, &out.after, issue, "Install Viafabric");
    assert!(out.applied.is_empty() && s.fake.downloads.lock().unwrap().is_empty());
    assert_eq!(labels(&out.after, issue), ["Turn ViaVersion off"]);
}

/// On a Fabric profile a "+legacy" version string alone isn't a verdict (only Legacy Fabric's API is).
#[test]
fn velo_240_fabric_profile_not_flagged_by_name() {
    let s = setup("fabric-profile", "1.21.11", false, Some(VIAFABRIC_LEGACY));
    let d = check(&s.ctx, &s.instance).unwrap();
    assert!(!ids(&d).iter().any(|i| i.starts_with("wrong-loader:")), "{:?}", ids(&d));
}

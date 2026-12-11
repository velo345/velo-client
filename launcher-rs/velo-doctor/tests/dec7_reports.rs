//! Reports of 2026-12-07. Modrinth and Velo's server are stubs, no network.

use serde_json::{json, Value};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use velo_core::env::Env;
use velo_core::instance::Instance;
use velo_core::memory::Machine;
use velo_core::modrinth::{Project, ProjectVersion, SearchHit};
use velo_doctor::*;

struct NoModrinth;

impl Modrinth for NoModrinth {
    fn project(&self, _id: &str) -> Option<Project> {
        None
    }
    fn search(&self, _q: &str, _k: &str, _g: &str, _s: &str, _o: usize, _l: usize) -> anyhow::Result<Vec<SearchHit>> {
        Ok(Vec::new())
    }
    fn versions(&self, _project: &str, _game: &str, _kind: &str) -> anyhow::Result<Vec<ProjectVersion>> {
        Ok(Vec::new())
    }
    fn version(&self, _id: &str) -> Option<ProjectVersion> {
        None
    }
    fn version_by_sha1(&self, _sha1: &str) -> Option<ProjectVersion> {
        None
    }
    fn download(&self, _env: &Env, _url: &str, _dest: &Path, _sha1: Option<&str>, _size: i64) -> anyhow::Result<()> {
        anyhow::bail!("no downloads in tests")
    }
}

fn jar(path: &Path, meta: Value) {
    let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
    zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
    zip.write_all(meta.to_string().as_bytes()).unwrap();
    zip.finish().unwrap();
}

fn setup(name: &str, mc: &str, mods: &[(&str, &str, &str)]) -> (Context, Instance) {
    let home = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join("dec7").join(name);
    let _ = std::fs::remove_dir_all(&home);
    let env = Arc::new(Env {
        app_version: "1.6.2".into(),
        dev: true,
        root: home.join(".velo-client-dev"),
        shared_root: home.join(".velo-client"),
        resources: home.join("resources"),
        java_home: PathBuf::from("/nonexistent"),
        java_feature: 25,
    });
    let instance = Instance { id: Some("p".into()), name: Some("Velo Client".into()), mc_version: Some(mc.into()), ..Default::default() };
    let dir = env.mods_dir("p");
    std::fs::create_dir_all(&dir).unwrap();
    for (file, id, title) in mods {
        jar(&dir.join(file), json!({"schemaVersion": 1, "id": id, "name": title, "version": "1.0.0"}));
    }
    let mut ctx = Context::new(env);
    ctx.machine = Arc::new(|| Machine { total_mb: 8078, available_mb: 2738 });
    ctx.modrinth = Arc::new(NoModrinth);
    ctx.server = Arc::new(Server::default);
    (ctx, instance)
}

fn labels(d: &Diagnosis, id: &str) -> Vec<String> {
    d.issues.iter().find(|i| i.id == id).map(|i| i.fixes.iter().map(|f| f.label.clone()).collect()).unwrap_or_default()
}

/// Owner 2026-12-07: a player's own mod asked for a newer Fabric Loader and Doctor only offered to turn it off.
#[test]
fn a_mod_needing_a_newer_loader_gets_the_loader() {
    let (ctx, instance) = setup("loader", "1.21.11", &[]);
    let dir = ctx.env.mods_dir("p");
    jar(&dir.join("mine.jar"), json!({"schemaVersion": 1, "id": "mine", "name": "Mine", "version": "1.0.0", "depends": {"fabricloader": ">=0.20.1"}}));
    let d = check(&ctx, &instance).unwrap();
    assert_eq!(labels(&d, "wrong-loader-version:mine"), ["Use Fabric Loader 0.20.1", "Update Mine", "Turn Mine off"]);
}

/// Report candidate 3021991f3c: a self-built jar still saying `>=${loader_version}`.
#[test]
fn an_unbuilt_mod_is_called_that() {
    let (ctx, instance) = setup("unbuilt", "1.21.11", &[]);
    jar(&ctx.env.mods_dir("p").join("glow.jar"), json!({"schemaVersion": 1, "id": "glow", "name": "Glow", "version": "${version}", "depends": {"fabricloader": ">=${loader_version}"}}));
    let d = check(&ctx, &instance).unwrap();
    assert_eq!(labels(&d, "unbuilt:glow"), ["Turn Glow off"]);
}

/// VELO-304: the jar vanished after discovery, when Knot added it to the class path (not a ModResolutionException).
#[test]
fn a_mod_jar_gone_while_knot_adds_it_is_named() {
    let (ctx, instance) = setup("gone", "1.21.11", &[]);
    let log = "[11:25:35] [main/ERROR]: Uncaught exception in thread \"main\"\n\
java.io.UncheckedIOException: java.nio.file.NoSuchFileException: C:\\Users\\a\\AppData\\Roaming\\VeloClient\\instances\\p\\mods\\kangetsulyrics-1.3.0+1.21.11.jar\n\
\tat net.fabricmc.loader.impl.util.LoaderUtil.normalizeExistingPath0(LoaderUtil.java:56)\n\
\tat net.fabricmc.loader.impl.util.LoaderUtil.normalizeExistingPath(LoaderUtil.java:49)\n\
\tat net.fabricmc.loader.impl.launch.knot.Knot.addToClassPath(Knot.java:262)\n\
Caused by: java.nio.file.NoSuchFileException: C:\\Users\\a\\AppData\\Roaming\\VeloClient\\instances\\p\\mods\\kangetsulyrics-1.3.0+1.21.11.jar\n";
    let d = after_crash(&ctx, &instance, None, Some(log), 1).unwrap();
    let issue = d.issues.iter().find(|i| i.id == "mod-file-gone").expect("mod-file-gone");
    assert!(issue.title.contains("kangetsulyrics-1.3.0+1.21.11.jar"), "{}", issue.title);
}

/// Report 9539edc1c38e: StableFPS polls window events on its own thread before Minecraft has a mouse.
#[test]
fn stablefps_window_thread_crash_blames_stablefps() {
    let (ctx, instance) = setup("stablefps", "1.21.11", &[("stablefps-1.1.0+fabric-1.21.11.jar", "stablefps", "StableFPS")]);
    let crash = "---- Minecraft Crash Report ----\nDescription: Unexpected error\n\n\
java.lang.NullPointerException: Cannot invoke \"net.minecraft.class_312.method_30134()\" because \"this.field_1729\" is null\n\
\tat knot//net.minecraft.class_310.method_30133(class_310.java:1513)\n\
\tat knot//net.minecraft.class_1041.method_30132(class_1041.java:304)\n\
\tat knot//org.lwjgl.glfw.GLFWCursorEnterCallbackI.callback(GLFWCursorEnterCallbackI.java:43)\n\
\tat knot//org.lwjgl.system.JNI.invokeV(Native Method)\n\
\tat knot//org.lwjgl.glfw.GLFW.glfwPollEvents(GLFW.java:3438)\n\
\tat knot//net.minecraft.class_1041.md003a19$stablefps$lambda$glfwCreateWindow$0$0(class_1041.java:2129)\n\
\tat java.base/java.lang.Thread.run(Unknown Source)\n";
    let d = after_crash(&ctx, &instance, Some(crash), None, 1).unwrap();
    let all: Vec<String> = d.issues.iter().map(|i| format!("{} | {} | {:?}", i.id, i.title, i.fixes.iter().map(|f| f.label.clone()).collect::<Vec<_>>())).collect();
    assert!(all.iter().any(|s| s.contains("StableFPS")), "{all:#?}");
}

//! Player reports of 2026-12-01..05, rebuilt from their crash reports and logs (stack lines as sent, everything
//! personal left out). Modrinth and Velo's server are stubs, no network.
//! - VELO-269: Hydrogen's resolution scaling -> depth texture size mismatch; Dynamic FPS was blamed and turned off.
//! - VELO-251: a mixin handler of meteor-client failing verification inside Sodium's class; Sodium was blamed.
//! - VELO-248: Riptide Outside Water's redirect fails while Velo's block-state warm-up loads the class; Velo was blamed.
//! - VELO-267/273/275: games that froze in the font walk and were closed got the title of an older, harmless ERROR.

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

/// A profile with these mods (file, id, name).
fn setup(name: &str, mc: &str, mods: &[(&str, &str, &str)]) -> (Context, Instance) {
    let home = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join("dec5").join(name);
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
    let instance = Instance { id: Some("p".into()), name: Some("SMP".into()), mc_version: Some(mc.into()), ..Default::default() };
    let dir = env.mods_dir("p");
    std::fs::create_dir_all(&dir).unwrap();
    for (file, id, title) in mods {
        jar(&dir.join(file), json!({"schemaVersion": 1, "id": id, "name": title, "version": "1.0.0"}));
    }
    let mut ctx = Context::new(env);
    ctx.machine = Arc::new(|| Machine { total_mb: 23335, available_mb: 4700 });
    ctx.modrinth = Arc::new(NoModrinth);
    ctx.server = Arc::new(Server::default);
    (ctx, instance)
}

fn ids(d: &Diagnosis) -> Vec<String> {
    d.issues.iter().map(|i| i.id.clone()).collect()
}

fn labels(d: &Diagnosis, id: &str) -> Vec<String> {
    d.issues.iter().find(|i| i.id == id).map(|i| i.fixes.iter().map(|f| f.label.clone()).collect()).unwrap_or_default()
}

const HYDROGEN_CRASH: &str = "---- Minecraft Crash Report ----
// Daisy, daisy...

Time: 2026-12-04 14:04:44
Description: Render Frame

java.lang.IllegalArgumentException: Depth texture: size does not match expected attachment size. Is 1920x1080 expected 1805x1015
\tat knot//com.mojang.renderpearl.frontend.FrontendCommandEncoder.createRenderPass(FrontendCommandEncoder.java:154)
\tat knot//com.mojang.renderpearl.frontend.FrontendCommandEncoder.createRenderPass(FrontendCommandEncoder.java:86)
\tat knot//com.mojang.renderpearl.frontend.FrontendCommandEncoder.createRenderPass(FrontendCommandEncoder.java:72)
\tat knot//net.minecraft.client.renderer.GameRenderer.renderItemInHand$mixinextras$wrapped$100(GameRenderer.java:401)
\tat knot//net.minecraft.client.renderer.GameRenderer.mixinextras$bridge$renderItemInHand$mixinextras$wrapped$100$101(GameRenderer.java)
\tat knot//net.minecraft.client.renderer.GameRenderer.md33af3b$gnetum$lambda$gnetum$wrapRenderItemInHand$0$0(GameRenderer.java:4177)
\tat knot//net.minecraft.client.renderer.GameRenderer.wrapMethod$cdl000$gnetum$wrapRenderItemInHand(GameRenderer.java:4188)
\tat knot//net.minecraft.client.renderer.GameRenderer.renderItemInHand(GameRenderer.java)
\tat knot//net.minecraft.client.renderer.GameRenderer.render3dHud(GameRenderer.java:709)
\tat knot//net.minecraft.client.renderer.GameRenderer.renderLevel(GameRenderer.java:695)
\tat knot//net.minecraft.client.renderer.GameRenderer.render(GameRenderer.java:496)
\tat knot//net.minecraft.client.Minecraft.renderFrame$mixinextras$wrapped$342(Minecraft.java:1376)
\tat knot//net.minecraft.client.Minecraft.mixinextras$bridge$renderFrame$mixinextras$wrapped$342$343(Minecraft.java)
\tat knot//net.minecraft.client.Minecraft.wrapMethod$znf000$dynamic_fps_common$renderFrame(Minecraft.java:6717)
\tat knot//net.minecraft.client.Minecraft.renderFrame(Minecraft.java)
\tat knot//net.minecraft.client.Minecraft.runTick(Minecraft.java:1274)
\tat knot//net.minecraft.client.Minecraft.run(Minecraft.java:967)
\tat java.base/java.lang.Thread.run(Unknown Source)
";

const HYDROGEN_LOG: &str = "[13:59:36] [main/INFO]: Hydrogen started on Fabric (client), renderer sodium_gl +sodium (6 compat rules)
[14:04:42] [Render thread/INFO]: Hydrogen: resolution scaling engaged, world drawn at 1805x1015
";

#[test]
fn velo_269_hydrogen_resolution_scaling() {
    let (ctx, instance) = setup(
        "hydrogen",
        "26.3",
        &[
            ("hydrogen-fabric-26.3-1.2.0.jar", "hydrogen", "Hydrogen"),
            ("Gnetum-4.6.5+26.3-fabric.jar", "gnetum", "Gnetum"),
            ("dynamic-fps-3.11.10+minecraft-26.3.0-fabric.jar", "dynamic_fps", "Dynamic FPS"),
        ],
    );
    let d = after_crash(&ctx, &instance, Some(HYDROGEN_CRASH), Some(HYDROGEN_LOG), 255).unwrap();
    assert_eq!(labels(&d, "hydrogen-resolution"), ["Turn Hydrogen off"], "{:?}", ids(&d));
    assert!(!ids(&d).iter().any(|i| i.starts_with("culprit")), "{:?}", ids(&d));
}

const VERIFY_CRASH: &str = "---- Minecraft Crash Report ----
// Hey, that tickles! Hehehe!

Time: 2026-12-01 15:14:49
Description: Unexpected error

java.lang.VerifyError: Bad local variable type
Exception Details:
  Location:
    net/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/DefaultFluidRenderer.modifyReturnValue$enl000$meteor-client$onIsFullBlockFluidSideVisible(ZLnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z @28: aload
  Reason:
    Type top (current frame, locals[6]) is not assignable to reference type
  Current Frame:
    bci: @28
    flags: { }
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer.<init>(DefaultFluidRenderer.java)
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.FluidRendererImpl.<init>(FluidRendererImpl.java:41)
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildContext.<init>(ChunkBuildContext.java:24)
";

#[test]
fn velo_251_verify_error_names_the_mixin_owner() {
    let (ctx, instance) = setup(
        "verify",
        "26.3",
        &[("sodium-fabric-0.9.4.jar", "sodium", "Sodium"), ("meteor-client-26.3.jar", "meteor-client", "Meteor Client")],
    );
    let d = after_crash(&ctx, &instance, Some(VERIFY_CRASH), None, 255).unwrap();
    assert!(ids(&d).contains(&"culprit:meteor-client".to_string()), "{:?}", ids(&d));
    assert!(!ids(&d).contains(&"culprit:sodium".to_string()), "{:?}", ids(&d));
}

const RIPTIDE_CRASH: &str = "---- Minecraft Crash Report ----
// Shall we play a game?

Time: 2026-11-30 19:05:09
Description: Bootstrap

java.lang.NoClassDefFoundError: Could not initialize class net.minecraft.class_1802
\tat knot//net.minecraft.class_6089.method_9530(class_6089.java:65)
\tat knot//net.minecraft.class_4970$class_4971.method_26200(class_4970.java:914)
\tat knot//net.veloclient.velo.client.modules.performance.ParallelBlockStates.init(ParallelBlockStates.java:91)
\tat java.base/java.util.ArrayList.forEach(Unknown Source)
\tat knot//net.veloclient.velo.client.modules.performance.ParallelBlockStates.flush(ParallelBlockStates.java:74)
\tat knot//net.minecraft.class_2966.handler$fae000$velo-client$velo$flush(class_2966.java:1039)
\tat knot//net.minecraft.client.main.Main.main(Main.java:135)
Caused by: java.lang.ExceptionInInitializerError: Exception java.lang.BootstrapMethodError: java.lang.RuntimeException: Mixin transformation of net.minecraft.class_1835 failed [in thread \"ForkJoinPool-3-worker-1\"]
\tat knot//net.minecraft.class_1802.<clinit>(class_1802.java:1469)
";

const RIPTIDE_LOG: &str = "[19:05:08] [main/WARN]: [Velo] parallel block state caches failed - computing them one by one
java.util.concurrent.CompletionException: java.lang.BootstrapMethodError
\tat knot//net.veloclient.velo.client.modules.performance.ParallelBlockStates.flush(ParallelBlockStates.java:70)
Caused by: org.spongepowered.asm.mixin.injection.throwables.InjectionError: Critical injection failure: Redirector empty2(Lnet/minecraft/class_1657;)Z in riptide_outside_water.mixins.json:TridentItemMixin from mod riptide_outside_water failed injection check, (0/1) succeeded. Scanned 0 target(s). No refMap loaded.
\tat org.spongepowered.asm.mixin.injection.struct.InjectionInfo.postInject(InjectionInfo.java:526)
";

#[test]
fn velo_248_failed_redirect_blames_its_mod_not_velo() {
    let (ctx, instance) = setup(
        "riptide",
        "1.21.11",
        &[
            ("Riptide-Outside-Water-1.2.1.jar", "riptide_outside_water", "Riptide Outside Water"),
            ("riptide-everywhere-0.1.0+1.21.11.jar", "riptide-everywhere", "Riptide Everywhere"),
        ],
    );
    let d = after_crash(&ctx, &instance, Some(RIPTIDE_CRASH), Some(RIPTIDE_LOG), -1).unwrap();
    assert!(ids(&d).contains(&"culprit:riptide_outside_water".to_string()), "{:?}", ids(&d));
    assert!(!ids(&d).contains(&"culprit-velo".to_string()), "{:?}", ids(&d));
}

/// The log of a game that froze while loading fonts and was closed (exit -805306369): the pack error before it is
/// harmless and must not become the title.
const FREEZE_LOG: &str = "[00:06:28] [Render thread/ERROR]: Couldn't load pack metadata
com.google.gson.JsonParseException: No key pack_format in MapLike[{\"description\":\"pack\",\"min_format\":84,\"max_format\":88}]
\tat knot/com.mojang.serialization.DataResult$Error.getOrThrow(DataResult.java:287)
[00:06:44] [Render thread/INFO]: Sound engine started
[00:06:48] [velo-freeze-watchdog/WARN]: Velo freeze watchdog: the game hasn't drawn a frame or ticked for 10 s - where every thread is (render thread first):
\"Render thread\" RUNNABLE
\tat knot//net.minecraft.class_377.method_57035(class_377.java:82)
\tat knot//net.minecraft.class_377$$Lambda/0x00000000a4d2b600.accept(Unknown Source)
\tat knot//it.unimi.dsi.fastutil.ints.IntOpenHashSet.forEach(IntOpenHashSet.java:762)
\tat knot//net.minecraft.class_377.method_57037(class_377.java:80)
\"HttpClient-3-SelectorManager\" RUNNABLE
\tat java.base@25.0.5.1/sun.nio.ch.WEPoll.wait(Native Method)
";

#[test]
fn freeze_titles_where_it_hung() {
    assert_eq!(cause_of(None, Some(FREEZE_LOG)).as_deref(), Some("The game froze (not responding) in net.minecraft.class_377.method_57035"));
    // an exception after the dump is the real end of the story
    let later = format!("{FREEZE_LOG}[00:07:01] [Render thread/ERROR]: boom\njava.lang.IllegalStateException: later\n");
    assert_eq!(cause_of(None, Some(&later)).as_deref(), Some("java.lang.IllegalStateException: later"));
    // a crash report still wins
    assert!(cause_of(Some(HYDROGEN_CRASH), Some(FREEZE_LOG)).unwrap().starts_with("Render Frame: java.lang.IllegalArgumentException"));
}

#[test]
fn a_report_names_what_changed_since_the_last_good_run() {
    let (ctx, instance) = setup("changes", "1.21.11", &[("a-1.jar", "a", "Mod A"), ("b.jar", "b", "Mod B"), ("c.jar", "c", "Mod C")]);
    assert_eq!(doctor::changes_since_good(&ctx, &instance), None, "never ran well");
    on_game_exit(&ctx, &instance, 0, 60_000, false, None, None).unwrap();
    assert_eq!(doctor::changes_since_good(&ctx, &instance), None);
    let mods = ctx.env.mods_dir("p");
    std::fs::remove_file(mods.join("a-1.jar")).unwrap();
    jar(&mods.join("a-2.jar"), json!({"schemaVersion": 1, "id": "a", "name": "Mod A", "version": "2.0.0"}));
    std::fs::rename(mods.join("b.jar"), mods.join("b.jar.disabled")).unwrap();
    jar(&mods.join("d.jar"), json!({"schemaVersion": 1, "id": "d", "name": "Mod D", "version": "1.0.0"}));
    on_game_exit(&ctx, &instance, -1, 60_000, false, None, Some("java.lang.IllegalStateException: x")).unwrap();
    // turned off after the crash: not what the crashed game had
    std::fs::remove_file(mods.join("c.jar")).unwrap();
    let changes = doctor::changes_since_good(&ctx, &instance).unwrap();
    for part in ["update Mod A (1.0.0 -> 2.0.0)", "disable Mod B", "install Mod D"] {
        assert!(changes.contains(part), "{part} is missing in: {changes}");
    }
    assert!(!changes.contains("Mod C"), "{changes}");
}

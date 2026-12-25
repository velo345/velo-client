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

/// BUG-223: Essential couldn't move kotlin-stdlib into place, the file was held open (second game or antivirus).
#[test]
fn a_locked_essential_file_says_so() {
    let (ctx, instance) = setup("essential-locked", "1.21.11", &[]);
    let crash = r#"---- Minecraft Crash Report ----
Description: Initializing game

net.fabricmc.loader.impl.FormattedException: java.lang.RuntimeException: Could not execute entrypoint stage 'preLaunch' due to errors, provided by 'essential-loader' at 'gg.essential.loader.stage0.EssentialSetupPreLaunch'!
	at net.fabricmc.loader.impl.FormattedException.ofLocalized(FormattedException.java:63)
	at net.fabricmc.loader.impl.launch.knot.Knot.init(Knot.java:158)
	at net.fabricmc.loader.impl.launch.knot.Knot.launch(Knot.java:66)
	at net.fabricmc.loader.impl.launch.knot.KnotClient.main(KnotClient.java:23)
Caused by: java.lang.RuntimeException: Could not execute entrypoint stage 'preLaunch' due to errors, provided by 'essential-loader' at 'gg.essential.loader.stage0.EssentialSetupPreLaunch'!
	at net.fabricmc.loader.impl.FabricLoaderImpl.lambda$invokeEntrypoints$0(FabricLoaderImpl.java:413)
	at net.fabricmc.loader.impl.util.ExceptionUtil.gatherExceptions(ExceptionUtil.java:33)
	at net.fabricmc.loader.impl.FabricLoaderImpl.invokeEntrypoints(FabricLoaderImpl.java:411)
	at net.fabricmc.loader.impl.launch.knot.Knot.init(Knot.java:156)
	... 2 more
Caused by: net.fabricmc.loader.api.EntrypointException: Exception while loading entries for entrypoint 'preLaunch' provided by 'essential-loader'
	at net.fabricmc.loader.impl.entrypoint.EntrypointContainerImpl.getEntrypoint(EntrypointContainerImpl.java:56)
	at net.fabricmc.loader.impl.FabricLoaderImpl.invokeEntrypoints(FabricLoaderImpl.java:409)
	... 3 more
Caused by: net.fabricmc.loader.api.LanguageAdapterException: java.lang.reflect.InvocationTargetException
	at net.fabricmc.loader.impl.util.DefaultLanguageAdapter.create(DefaultLanguageAdapter.java:63)
	at net.fabricmc.loader.impl.entrypoint.EntrypointStorage$NewEntry.getOrCreate(EntrypointStorage.java:124)
	at net.fabricmc.loader.impl.entrypoint.EntrypointContainerImpl.getEntrypoint(EntrypointContainerImpl.java:53)
	... 4 more
Caused by: java.lang.reflect.InvocationTargetException
	at java.base/jdk.internal.reflect.DirectConstructorHandleAccessor.newInstance(DirectConstructorHandleAccessor.java:74)
	at java.base/java.lang.reflect.Constructor.newInstanceWithCaller(Constructor.java:502)
	at java.base/java.lang.reflect.Constructor.newInstance(Constructor.java:486)
	at net.fabricmc.loader.impl.util.DefaultLanguageAdapter.create(DefaultLanguageAdapter.java:61)
	... 6 more
Caused by: java.lang.RuntimeException: java.lang.reflect.InvocationTargetException
	at knot//gg.essential.loader.stage0.EssentialSetupPreLaunch.<init>(EssentialSetupPreLaunch.java:22)
	at java.base/jdk.internal.reflect.DirectConstructorHandleAccessor.newInstance(DirectConstructorHandleAccessor.java:62)
	... 9 more
Caused by: java.lang.reflect.InvocationTargetException
	at java.base/jdk.internal.reflect.DirectConstructorHandleAccessor.newInstance(DirectConstructorHandleAccessor.java:74)
	at java.base/java.lang.reflect.Constructor.newInstanceWithCaller(Constructor.java:502)
	at java.base/java.lang.reflect.Constructor.newInstance(Constructor.java:486)
	at knot//gg.essential.loader.stage0.EssentialSetupPreLaunch.loadStage1(EssentialSetupPreLaunch.java:37)
	at knot//gg.essential.loader.stage0.EssentialSetupPreLaunch.<init>(EssentialSetupPreLaunch.java:20)
	... 10 more
Caused by: java.lang.reflect.InvocationTargetException
	at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:118)
	at java.base/java.lang.reflect.Method.invoke(Method.java:580)
	at gg.essential.loader.stage1.EssentialLoaderBase.load(EssentialLoaderBase.java:302)
	at gg.essential.loader.stage1.EssentialSetupPreLaunch.<init>(EssentialSetupPreLaunch.java:18)
	at java.base/jdk.internal.reflect.DirectConstructorHandleAccessor.newInstance(DirectConstructorHandleAccessor.java:62)
	... 14 more
Caused by: java.lang.RuntimeException: Failed to extract inner jars from C:\Users\a\AppData\Roaming\VeloClient\instances\31e61c06-91ba-46c6-a45a-8684fcd2316b\essential\libraries\fabric_1.21.11\fabric-language-kotlin-1.13.8+kotlin.2.3.0-relaxed-fabricloader.jar
	at gg.essential.loader.stage2.jij.JarInJarDependenciesHandler.loadMod(JarInJarDependenciesHandler.java:134)
	at gg.essential.loader.stage2.jij.JarInJarDependenciesHandler.loadMod(JarInJarDependenciesHandler.java:96)
	at gg.essential.loader.stage2.EssentialLoader.lambda$addToClasspath$0(EssentialLoader.java:116)
	at java.base/java.util.stream.ReferencePipeline$7$1.accept(ReferencePipeline.java:273)
	at java.base/java.util.ArrayList$ArrayListSpliterator.forEachRemaining(ArrayList.java:1708)
	at java.base/java.util.stream.AbstractPipeline.copyInto(AbstractPipeline.java:509)
	at java.base/java.util.stream.AbstractPipeline.wrapAndCopyInto(AbstractPipeline.java:499)
	at java.base/java.util.stream.ReduceOps$ReduceOp.evaluateSequential(ReduceOps.java:921)
	at java.base/java.util.stream.AbstractPipeline.evaluate(AbstractPipeline.java:234)
	at java.base/java.util.stream.ReferencePipeline.collect(ReferencePipeline.java:682)
	at gg.essential.loader.stage2.EssentialLoader.addToClasspath(EssentialLoader.java:117)
	at gg.essential.loader.stage2.EssentialLoaderBase.addToClasspath(EssentialLoaderBase.java:753)
	at gg.essential.loader.stage2.EssentialLoaderBase.loadMod(EssentialLoaderBase.java:430)
	at gg.essential.loader.stage2.EssentialLoaderBase.load(EssentialLoaderBase.java:133)
	at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:103)
	... 18 more
Caused by: java.nio.file.AccessDeniedException: C:\Users\a\AppData\Roaming\VeloClient\instances\31e61c06-91ba-46c6-a45a-8684fcd2316b\essential\libraries\fabric_1.21.11\tmp9534974057161315238.jar -> C:\Users\a\AppData\Roaming\VeloClient\instances\31e61c06-91ba-46c6-a45a-8684fcd2316b\essential\libraries\fabric_1.21.11\kotlin-stdlib-jdk8-2.3.0.jar
	at java.base/sun.nio.fs.WindowsException.translateToIOException(WindowsException.java:89)
	at java.base/sun.nio.fs.WindowsException.rethrowAsIOException(WindowsException.java:103)
	at java.base/sun.nio.fs.WindowsFileCopy.move(WindowsFileCopy.java:328)
	at java.base/sun.nio.fs.WindowsFileSystemProvider.move(WindowsFileSystemProvider.java:291)
	at java.base/java.nio.file.Files.move(Files.java:1431)
	at gg.essential.loader.stage2.jij.JarInJarDependenciesHandler.extractInnerJars(JarInJarDependenciesHandler.java:237)
	at gg.essential.loader.stage2.jij.JarInJarDependenciesHandler.loadMod(JarInJarDependenciesHandler.java:132)
	... 32 more
"#;
    let d = after_crash(&ctx, &instance, Some(crash), None, 1).unwrap();
    let issue = d.issues.iter().find(|i| i.id == "essential-locked").expect("essential-locked");
    assert!(issue.title.contains("locked"), "{}", issue.title);
    assert!(!d.issues.iter().any(|i| i.id == "essential-files"), "not a missing file");
}

/// BUG-229: VulkanMod (added by hand) switched Indigo off and its own renderer never registered.
#[test]
fn vulkanmod_without_its_renderer_turns_it_off() {
    let (ctx, instance) = setup("vulkanmod-renderer", "1.21.11", &[("VulkanMod-0.6.8+1.21.11.jar", "vulkanmod", "VulkanMod")]);
    let crash = r#"---- Minecraft Crash Report ----
Description: Unexpected error

java.lang.UnsupportedOperationException: Attempted to retrieve active rendering plug-in before one was registered.
	at knot//net.fabricmc.fabric.impl.renderer.RendererManager.getRenderer(RendererManager.java:29)
	at knot//net.fabricmc.fabric.api.renderer.v1.Renderer.get(Renderer.java:72)
	at knot//net.fabricmc.fabric.api.renderer.v1.render.FabricBlockModelRenderer.render(FabricBlockModelRenderer.java:99)
	at knot//net.minecraft.class_11681.handler$znf000$fabric-renderer-api-v1$onReturnRender(class_11681.java:591)
	at knot//net.minecraft.class_11681.method_72998(class_11681.java:50)
	at knot//net.minecraft.class_310.method_1514(class_310.java:966)
	at knot//net.minecraft.client.main.Main.main(Main.java:250)
"#;
    let d = after_crash(&ctx, &instance, Some(crash), None, 1).unwrap();
    let issue = d.issues.iter().find(|i| i.id == "vulkanmod-renderer").expect("vulkanmod-renderer");
    assert!(issue.fixes.iter().any(|f| f.label.contains("VulkanMod")), "{:?}", issue.fixes.iter().map(|f| &f.label).collect::<Vec<_>>());
}

/// BUG-234: NevaWare ships its own waveycapes.mixins.json next to the real Wavey Capes, Fabric stops before any mod runs.
#[test]
fn two_mods_with_one_mixin_config_offer_turning_the_copy_off() {
    let (ctx, instance) = setup(
        "mixin-config-clash",
        "1.21.1",
        &[("nevaware-1.7.jar", "nevaware", "NevaWare"), ("waveycapes-fabric-1.11.3.jar", "waveycapes", "Wavey Capes")],
    );
    let log = "[22:58:55] [main/ERROR]: Uncaught exception in thread \"main\"\n\
java.lang.RuntimeException: Non-unique Mixin config name waveycapes.mixins.json used by the mods nevaware and waveycapes\n\
\tat net.fabricmc.loader.impl.launch.FabricMixinBootstrap.init(FabricMixinBootstrap.java:90) ~[fabric-loader-0.19.5.jar:?]\n\
\tat net.fabricmc.loader.impl.launch.knot.Knot.init(Knot.java:147) ~[fabric-loader-0.19.5.jar:?]\n";
    let d = after_crash(&ctx, &instance, None, Some(log), 1).unwrap();
    let issue = d.issues.iter().find(|i| i.id == "mixin-config-clash:nevaware:waveycapes").expect("mixin-config-clash");
    assert_eq!(issue.title, "NevaWare and Wavey Capes can't run together");
    assert_eq!(labels(&d, "mixin-config-clash:nevaware:waveycapes"), ["Turn NevaWare off", "Turn Wavey Capes off"]);
    // the same order when Fabric names the original first
    let swapped = log.replace("mods nevaware and waveycapes", "mods waveycapes and nevaware");
    let d = after_crash(&ctx, &instance, None, Some(&swapped), 1).unwrap();
    assert_eq!(labels(&d, "mixin-config-clash:nevaware:waveycapes"), ["Turn NevaWare off", "Turn Wavey Capes off"]);
}

fn jar_with_classes(path: &Path, id: &str, name: &str, classes: &[&str]) {
    let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
    zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
    zip.write_all(json!({"schemaVersion": 1, "id": id, "name": name, "version": "1.0.0"}).to_string().as_bytes()).unwrap();
    for class in classes {
        zip.start_file(*class, zip::write::SimpleFileOptions::default()).unwrap();
        zip.write_all(b"x").unwrap();
    }
    zip.finish().unwrap();
}

/// Report 6c6957c957a7: Better Block Entities calls a Sodium method 0.9.4 doesn't have. The crash report's "Mixins in
/// Stacktrace" list starts with Velo's Sodium mixins, and Doctor said "Velo Client crashed" with nothing to do.
#[test]
fn the_mixin_listing_of_a_crash_report_blames_nobody() {
    let (ctx, instance) = setup("bbe-listing", "26.2", &[]);
    let dir = ctx.env.mods_dir("p");
    jar_with_classes(&dir.join("bbe.jar"), "betterblockentities", "BBE", &["betterblockentities/client/chunk/util/QuadTransform.class"]);
    jar_with_classes(&dir.join("sodium.jar"), "sodium", "Sodium", &["net/caffeinemc/mods/sodium/client/X.class"]);
    jar_with_classes(&dir.join("velo.jar"), "velo-client", "Velo Client", &["net/veloclient/velo/client/X.class"]);
    let crash = "---- Minecraft Crash Report ----\nDescription: Render Frame\n\n\
java.lang.RuntimeException: Exception thrown while executing job\n\
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkJobResult.unwrap(ChunkJobResult.java:38)\n\
\tat knot//net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer.wrapMethod$fha000$velo-client$velo$terrainWindow(SodiumWorldRenderer.java:2108)\n\
\tat knot//net.minecraft.client.Minecraft.run(Minecraft.java:959)\n\
Caused by: java.lang.NoSuchMethodError: 'float net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl.getTexU(int)'\n\
\tat knot//betterblockentities.client.chunk.util.QuadTransform.remapSprite(QuadTransform.java:171)\n\
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer.renderModel(BlockRenderer.java:96)\n\
\n\
-- Head --\n\
Stacktrace:\n\
\tat knot//net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkJobResult.unwrap(ChunkJobResult.java:38)\n\
Mixins in Stacktrace:\n\
\tnet.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager:\n\
\t\tnet.veloclient.velo.client.mixin.TurboSodiumTreeSweepMixin (velo-client.client.optional.mixins.json)\n\
\t\tbetterblockentities.mixin.sodium.render.RenderSectionManagerMixin (betterblockentities-common.mixins.json)\n\
\n\
-- Uptime --\n";
    let d = after_crash(&ctx, &instance, Some(crash), None, 255).unwrap();
    assert!(d.issues.iter().all(|i| i.id != "culprit-velo"), "{:?}", d.issues.iter().map(|i| &i.id).collect::<Vec<_>>());
    assert_eq!(labels(&d, "culprit:betterblockentities"), ["Update BBE", "Turn BBE off"]);
}

/// BUG-261: "Old Potions" for 1.20.6 on 1.21.11 breaks every potion icon; Velo's shulker preview only drew the first one.
#[test]
fn a_mixin_for_another_minecraft_is_named_instead_of_velo() {
    let (ctx, instance) = setup("oldpotions", "1.21.11", &[]);
    let dir = ctx.env.mods_dir("p");
    for (file, id, title, version) in [
        ("Old Potions-fabric-1.20.6-2.6.jar", "oldpotions", "Old Potions", "2.6"),
        ("fabric-language-kotlin-1.14.4+kotlin.2.5.0.jar", "kotlin", "Kotlin", "1.14.4+kotlin.2.5.0"),
        ("BadOptimizations-3.0.1-1.21.10-11.jar", "badoptimizations", "BadOptimizations", "3.0.1"),
        ("krypton-0.2.10.jar", "krypton", "Krypton", "0.2.10"),
    ] {
        jar(&dir.join(file), json!({"schemaVersion": 1, "id": id, "name": title, "version": version, "mixins": [format!("{id}.mixins.json")]}));
    }
    jar(&dir.join("velo-client-1.21.11.jar"), json!({"schemaVersion": 1, "id": "velo-client", "name": "Velo Client", "version": "1.6.3"}));
    let crash = "---- Minecraft Crash Report ----\nDescription: Rendering screen\n\n\
java.lang.NoSuchMethodError: 'java.lang.Object net.minecraft.class_1799.method_57825(net.minecraft.class_9331, java.lang.Object)'\n\
\tat knot//net.minecraft.class_1812.method_7886(class_1812.java:522)\n\
\tat knot//net.minecraft.class_1799.method_7958(class_1799.java:988)\n\
\tat knot//net.minecraft.class_332.method_51427(class_332.java:495)\n\
\tat knot//net.veloclient.velo.client.modules.qol.ShulkerPreview.drawItem(ShulkerPreview.java:397)\n\
\tat knot//net.minecraft.client.main.Main.main(Main.java:250)\n";
    let d = after_crash(&ctx, &instance, Some(crash), None, 1).unwrap();
    let ids: Vec<&str> = d.issues.iter().map(|i| i.id.as_str()).filter(|i| i.starts_with("culprit")).collect();
    assert_eq!(ids, ["culprit-oldmc:oldpotions"]);
    assert_eq!(labels(&d, "culprit-oldmc:oldpotions"), ["Update Old Potions", "Turn Old Potions off"]);
}

//! Player reports of 2026-11-29..12-06, rebuilt from their crash reports and logs (frames as sent, everything personal
//! left out). Modrinth and Velo's server are stubs, no network.
//! - Alt+Tab crash (reports a9cafdf87b05 / fd3d040c2222, Intel HD 5500, 26.3 OpenGL): ig8icd64.dll died in
//!   glBlitFramebuffer right after the window was minimized - was "Your graphics driver crashed" with no useful fix.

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
    let home = PathBuf::from(env!("CARGO_TARGET_TMPDIR")).join("dec6").join(name);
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

fn ids(d: &Diagnosis) -> Vec<String> {
    d.issues.iter().map(|i| i.id.clone()).collect()
}

fn labels(d: &Diagnosis, id: &str) -> Vec<String> {
    d.issues.iter().find(|i| i.id == id).map(|i| i.fixes.iter().map(|f| f.label.clone()).collect()).unwrap_or_default()
}

const INTEL_BLIT_CRASH: &str = "#
# A fatal error has been detected by the Java Runtime Environment:
#
#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x00007ffcfffb4926, pid=7192, tid=7184
#
# JRE version: OpenJDK Runtime Environment Corretto-25.0.5.1.2 (25.0.5.1+2) (build 25.0.5.1+2-LTS)
# Problematic frame:
# C  [ig8icd64.dll+0x1b4926]
#

---------------  T H R E A D  ---------------

Current thread (0x00000224b4f23f00):  JavaThread \"Render thread\"        [_thread_in_native, id=7184]

Native frames: (J=compiled Java code, j=interpreted, Vv=VM code, C=native code)
C  [ig8icd64.dll+0x1b4926]  (no source info available)
C  [ig8icd64.dll+0x2132ff]  (no source info available)
C  [lwjgl_opengl.dll+0x106a1]  (no source info available)

Java frames: (J=compiled Java code, j=interpreted, Vv=VM code)
J 23238  org.lwjgl.opengl.GL30C.glBlitFramebuffer(IIIIIIIIII)V (0 bytes) @ 0x000002249868f196 [0x000002249868f100+0x0000000000000096]
J 41656 c2 com.mojang.renderpearl.frontend.FrontendGpuSurface.blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V (174 bytes)
J 45948 c2 net.minecraft.client.Minecraft.renderFrame$mixinextras$wrapped$330(Z)V (988 bytes)
J 41282 c2 net.minecraft.client.Minecraft.runTick(Z)V (676 bytes)
j  me.decce.ixeris.RenderThreadStarter+0x00000000179f4000.run()V+13
j  java.lang.Thread.run()V+19 java.base@25.0.5.1

siginfo: EXCEPTION_ACCESS_VIOLATION (0xc0000005), reading address 0x0000000000000010
";

const INTEL_BLIT_LOG: &str = "[14:07:09] [main/INFO]: Found graphics adapter: AdapterInfo{vendor=INTEL, description='Intel(R) HD Graphics 5500', adapterType=0x0000002B, openglIcdFilePath='ig8icd64.dll', openglIcdVersion=20.19.15.5171}
[14:07:09] [main/WARN]: Sodium has applied one or more workarounds to prevent crashes or other issues on your system: [INTEL_FRAMEBUFFER_BLIT_CRASH_WHEN_UNFOCUSED, INTEL_DEPTH_BUFFER_COMPARISON_UNRELIABLE]
[14:07:12] [main/WARN]: Failed to load Vulkan loader
[14:23:33] [Render thread/WARN]: Couldn't acquire next surface texture with config Optional[Configuration[width=1280, height=961, presentMode=IMMEDIATE]]
com.mojang.renderpearl.api.device.SurfaceException: Cannot acquire minimized window
\tat knot//com.mojang.renderpearl.backend.opengl.GlSurface.acquireNextTexture(GlSurface.java:51)
[18:37:36] [Render thread/INFO]: Exclusive target 1280x1024@60.02 (24bit) on monitor DELL P190S[0x00000001](1280x1024@60.02 (24bit) at (0,0))
";

#[test]
fn alt_tab_intel_blit_crash_is_named_with_a_fullscreen_fix() {
    let (ctx, instance) = setup(
        "intel-blit",
        "26.3",
        &[("sodium-fabric-0.9.3-beta.5+mc26.3.jar", "sodium", "Sodium"), ("ixeris-4.0.jar", "ixeris", "Ixeris")],
    );
    let d = after_crash(&ctx, &instance, Some(INTEL_BLIT_CRASH), Some(INTEL_BLIT_LOG), 1).unwrap();
    assert!(ids(&d).contains(&"intel-minimized-crash".to_string()), "{:?}", ids(&d));
    assert!(!ids(&d).contains(&"gpu-driver-crash".to_string()), "{:?}", ids(&d));
    // no Vulkan loader on that PC: never offer Vulkan
    assert_eq!(labels(&d, "intel-minimized-crash"), ["Use borderless fullscreen"]);
    let fix = &d.issues.iter().find(|i| i.id == "intel-minimized-crash").unwrap().fixes[0];
    assert_eq!(fix.key(), "option:exclusiveFullscreen=false");
}

#[test]
fn alt_tab_intel_blit_crash_before_26_3_turns_fullscreen_off() {
    let (ctx, instance) = setup("intel-blit-262", "26.2", &[("sodium-fabric-0.9.2+mc26.2.jar", "sodium", "Sodium")]);
    let crash = INTEL_BLIT_CRASH.replace("com.mojang.renderpearl.frontend.FrontendGpuSurface", "com.mojang.blaze3d.systems.GpuSurface");
    let d = after_crash(&ctx, &instance, Some(&crash), Some(INTEL_BLIT_LOG), 1).unwrap();
    assert_eq!(labels(&d, "intel-minimized-crash").first().map(String::as_str), Some("Start in a window"), "{:?}", ids(&d));
}

#[test]
fn other_intel_driver_crashes_stay_generic() {
    let (ctx, instance) = setup("intel-draw", "26.3", &[("sodium-fabric-0.9.3-beta.5+mc26.3.jar", "sodium", "Sodium")]);
    let crash = INTEL_BLIT_CRASH
        .replace("org.lwjgl.opengl.GL30C.glBlitFramebuffer(IIIIIIIIII)V", "org.lwjgl.opengl.GL11C.glDrawElements(IIIJ)V")
        .replace("com.mojang.renderpearl.frontend.FrontendGpuSurface.blitFromTexture", "net.caffeinemc.mods.sodium.client.gl.device.GLRenderDevice.drawElements");
    let d = after_crash(&ctx, &instance, Some(&crash), Some(INTEL_BLIT_LOG), 1).unwrap();
    assert!(ids(&d).contains(&"gpu-driver-crash".to_string()), "{:?}", ids(&d));
    assert!(!ids(&d).contains(&"intel-minimized-crash".to_string()), "{:?}", ids(&d));
}

// VELO-270: Java died in the class-sharing archive while Velo's class warm-up linked lambdas (CachyOS, 26.3).
const CDS_CRASH: &str = "#
# A fatal error has been detected by the Java Runtime Environment:
#
#  SIGSEGV (0xb) at pc=0x00007f1130a65b87, pid=146054, tid=147844
#
# JRE version: OpenJDK Runtime Environment Corretto-25.0.5.1.2 (25.0.5.1+2) (build 25.0.5.1+2-LTS)
# Java VM: OpenJDK 64-Bit Server VM Corretto-25.0.5.1.2 (25.0.5.1+2-LTS, mixed mode, sharing, tiered, compressed oops, compact obj headers, g1 gc, linux-amd64)
# Problematic frame:
# V  [libjvm.so+0xc65b87]  LambdaProxyClassDictionary::find_lambda_proxy_class(InstanceKlass*, Symbol*, Symbol*, Symbol*, Method*, Symbol*) [clone .part.0]+0x457
#

Current thread (0x000055d23f5b6160):  JavaThread \"velo-class-warmup\" daemon [_thread_in_vm, id=147844]

Native frames: (J=compiled Java code, j=interpreted, Vv=VM code, C=native code)
V  [libjvm.so+0xc65b87]  LambdaProxyClassDictionary::find_lambda_proxy_class(InstanceKlass*, Symbol*, Symbol*, Symbol*, Method*, Symbol*) [clone .part.0]+0x457
V  [libjvm.so+0xc65ea6]  LambdaProxyClassDictionary::load_shared_lambda_proxy_class(InstanceKlass*, Symbol*, Symbol*, Symbol*, Method*, Symbol*, JavaThread*)+0x86
V  [libjvm.so+0xafc61e]  JVM_LookupLambdaProxyClassFromArchive+0x1be
J 2633  java.lang.invoke.LambdaProxyClassArchive.findFromArchive(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MemberName;Ljava/lang/invoke/MethodType;)Ljava/lang/Class; java.base@25.0.5.1 (0 bytes)
";

#[test]
fn velo_270_jvm_crash_in_the_cds_archive_rebuilds_it() {
    let (ctx, instance) = setup("cds", "26.3", &[("sodium-fabric-0.9.3-beta.5+mc26.3.jar", "sodium", "Sodium")]);
    let d = after_crash(&ctx, &instance, Some(CDS_CRASH), None, 134).unwrap();
    assert_eq!(labels(&d, "cds-archive-crash"), ["Rebuild the start-up cache"], "{:?}", ids(&d));
    assert!(!ids(&d).iter().any(|i| i.starts_with("culprit")), "{:?}", ids(&d));
}

#[test]
fn rebuilding_the_startup_cache_deletes_only_the_archives() {
    let (ctx, instance) = setup("cds-fix", "26.3", &[]);
    let dir = ctx.env.instance_dir("p");
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(dir.join("velo-cds-25-coh.jsa"), b"x").unwrap();
    std::fs::write(dir.join("options.txt"), b"fov:0.0\n").unwrap();
    let fix = Fix::new("Rebuild the start-up cache", None, vec![Action::ClearStartupCache]);
    let outcome = velo_doctor::fix_runner::run(&ctx, &instance, &[fix], &mut |_, _| {});
    assert!(outcome.failures.is_empty(), "{:?}", outcome.failures);
    assert!(!dir.join("velo-cds-25-coh.jsa").exists());
    assert!(dir.join("options.txt").exists());
}

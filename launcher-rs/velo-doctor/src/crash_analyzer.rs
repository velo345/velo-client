//! `doctor/CrashAnalyzer`: reads a crash report (or the end of the game log) and says who did it, as problems with
//! fixes. Also gives the crash a signature - same cause, same signature - so failed fixes are remembered per crash.

use crate::cause;
use crate::context::Context;
use crate::diagnosis::{file_name, Action, Fix, Issue, Severity};
use crate::java::{self, re, s};
use crate::rules::{self, pretty_id};
use crate::snapshot::{hash, mc, Snapshot};
use regex::Captures;
use std::collections::{HashMap, HashSet};
use std::sync::Arc;
use velo_core::modinfo::{ModInfo, Problem};
use velo_core::{graphics, memory, meta};

#[derive(Clone, Debug)]
pub struct Analysis {
    pub signature: Option<String>,
    pub summary: Option<String>,
    pub issues: Vec<Issue>,
}

const EXCEPTION: &str = r"(?m)^(?:Caused by: )?([\w.$]+(?:Exception|Error|Throwable))(?::\s?(.*))?$";
/// The loader prefix ("knot//", "java.base/") has one or two slashes.
const FRAME: &str = r"(?m)^\s+at (?:[\w.\-]*/+)?([\w.$]+)\.([\w$<>\-]+)\(";
/// Mixin-injected methods carry their mod id: "handler$zza000$sodium$onRender".
/// Injector handlers, plus "md<hash>$<modid>$..." - a mod's own method or lambda merged into the target class
/// (StableFPS' window thread: class_1041.md003a19$stablefps$lambda$glfwCreateWindow$0$0).
const MIXIN_HANDLER: &str = r"^(?:(?:handler|modify|redirect|localvar|wrapOperation|wrapWithCondition|modifyExpressionValue|modifyReturnValue|modifyArg|modifyArgs|modifyVariable|modifyConstant)\$[a-z0-9]+|md[0-9a-f]{6,})\$([a-z0-9_\-]+)\$";
const MIXIN_MOD: &str = r"(?i)(?:Mixin apply for mod|from mod|mod) ([a-z0-9_\-]+)(?: failed|\b)";
const MIXIN_CONFIG: &str = r"([\w\-.]+\.mixins?\.json)";
/// A mod's mixin broke a class loaded while joining a world: only the log names the mod.
const MIXIN_APPLY_FAILED: &str = r"Mixin \[[\w\-.]+:[\w.$]+ from mod ([a-z0-9_\-]+)\][^\n]*FAILED during APPLY";
/// Two mods redirecting the same call: the loser's failure is printed under a WARN (e.g. Velo's parallel block-state
/// warm-up), the crash report only shows "Could not initialize class" afterwards.
const MIXIN_CRITICAL: &str = r"Critical injection failure:[^\n]*? from mod ([a-z0-9_\-]+) failed injection check";
/// `java.lang.VerifyError: ...` then "Location:" and the method on the next line.
const VERIFY_LOCATION: &str = r"VerifyError[^\n]*\n(?:[^\n]*\n){0,3}?\s*Location:\s*\n\s*[\w/$]+\.([\w$<>\-]+)\(";
/// Hydrogen's dynamic resolution shrinks the world target; the hand pass then pairs it with the full-size depth.
const DEPTH_SIZE_MISMATCH: &str = "Depth texture: size does not match expected attachment size";
const MISSING_CLASS: &str = r"(?:NoClassDefFoundError|ClassNotFoundException): ([\w/$.]+)";
const CLASS_VERSION: &str = r"([\w/$.]+) has been compiled by a more recent version of the Java Runtime \(class file version (\d+)";
const VULKAN: &str = r"(?i)(VK_ERROR_\w+|vkCreate\w+ failed|Vulkan (?:device|instance|initiali[sz]ation) (?:lost|failed)|VulkanException)";
/// A crash inside Velo's own Vulkan renderer (1.21.11).
const OWN_VULKAN: &str = r"net\.veloclient\.velo\.vk\.(?:mc|core)\.|Vulkan [\w ]+ failed: -\d+";
const OPENGL_DRIVER: &str = r"(?i)(GLFW error 6554[23]|WGL: The driver does not appear to support OpenGL|OpenGL 3\.\d+ (?:is )?not supported|Couldn't set pixel format)";
const ENTRYPOINT: &str = r"entrypoint stage '\w+' due to errors, provided by '([a-z0-9_\-]+)'";
/// Fabric's own "Incompatible mods found!" lines.
const FABRIC_MISSING: &str = r"- Mod '(.+?)' \(([a-z0-9_\-]+)\) \S+ requires (.+?) of (?:mod )?(?:'(.+?)' \()?([a-z0-9_\-]+)\)?, which is missing!";
const FABRIC_WRONG: &str = r"- Mod '(.+?)' \(([a-z0-9_\-]+)\) \S+ requires (.+?) of (?:mod )?'(.+?)' \(([a-z0-9_\-]+)\), but only the wrong version is present: (\S+?)!";
const CLASS_TWEAKER_NAMESPACE: &str = r"(?s)Failed to read classTweaker file from mod ([a-z0-9_\-]+).{0,600}?Namespace \((\w+)\) does not match current runtime namespace";
/// Fabric refuses to start when two mods ship a mixin config with the same file name (BUG-234: a mod that bundles a
/// copy of Wavey Capes next to the real one).
const MIXIN_CONFIG_CLASH: &str = r"Non-unique Mixin config name (\S+) used by the mods ([a-z0-9_\-]+) and ([a-z0-9_\-]+)";
const FABRIC_CLASH: &str = r"- Mod '(.+?)' \(([a-z0-9_\-]+)\) \S+ is incompatible with (.+?) of mod '(.+?)' \(([a-z0-9_\-]+)\), yet a conflicting version is present";
const OBFUSCATED_MC: &str = r"NoClassDefFoundError: net[/.]minecraft[/.]class_\d+|NoSuchMethodError: .*net[/.]minecraft[/.]class_\d+";
const MISSING_IN_VANILLA: &str = r"java\.lang\.NoSuch(?:Method|Field)Error: [^\n]*(?:net\.minecraft\.|class_\d+)[^\n]*\r?\n\s*at (?:knot//)?net\.minecraft\.";
const MC_IN_FILE: &str = r"(?:^|[^0-9.])(1\.(?:1[4-9]|2[0-9])(?:\.[0-9]+)?)(?:[^0-9]|$)";
const RAN_LOADER: &str = r"with Fabric Loader (\d[\w.+\-]*)";
const VERSION_NUMBER: &str = r"\d+(?:\.\d+)*(?:[-+][\w.]+)?";
const LOG_NOISE: &str = r"^\[[\d:.]+\] \[[^\]]*/(?:WARN|INFO|DEBUG|TRACE)\]";
/// A stack trace's own lines.
/// Thread-dump headers ("Render thread" RUNNABLE) count too: a freeze watchdog prints every thread under one WARN, and
/// the idle Velo threads in it made every such log say "Velo Client crashed".
const TRACE_LINE: &str = r#"^(?:\s+at |\s*\.\.\. \d+ more|Caused by: |Suppressed: |\s+Suppressed: |[\w.$]+(?:Exception|Error|Throwable)(?::|$)|"[^"]+"\s)"#;
/// Another launcher's names for unpacked nested libraries: group_artifact-version-hash.jar.
const LUNAR_LIBRARY: &str = r"^(?:[a-z0-9]+(_[a-z0-9.\-]+)+-.+-[0-9a-f]{15,16}\.jar)\z";
const CLASS_LOADING: &str = r"NoClassDefFoundError|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|IncompatibleClassChangeError|AbstractMethodError";
const MOD_FILE_GONE: &str = r"NoSuchFileException: (\S*[\\/]mods[\\/]([^\\/\r\n]+\.jar))";

/// Libraries players often miss, by package -> Modrinth project.
const LIBRARIES: [(&str, [&str; 3]); 18] = [
    ("me.shedaniel.clothconfig", ["cloth-config", "Cloth Config", "cloth-config"]),
    ("me.shedaniel.autoconfig", ["cloth-config", "Cloth Config", "cloth-config"]),
    ("dev.isxander.yacl", ["yacl", "YetAnotherConfigLib", "yet_another_config_lib_v3"]),
    ("com.terraformersmc.modmenu", ["modmenu", "Mod Menu", "modmenu"]),
    ("dev.architectury", ["architectury-api", "Architectury API", "architectury"]),
    ("software.bernie.geckolib", ["geckolib", "GeckoLib", "geckolib"]),
    ("eu.midnightdust.lib", ["midnightlib", "MidnightLib", "midnightlib"]),
    ("fuzs.forgeconfigapiport", ["forge-config-api-port", "Forge Config API Port", "forgeconfigapiport"]),
    ("net.fabricmc.language.kotlin", ["fabric-language-kotlin", "Fabric Language Kotlin", "fabric-language-kotlin"]),
    ("kotlin", ["fabric-language-kotlin", "Fabric Language Kotlin", "fabric-language-kotlin"]),
    ("com.llamalad7.mixinextras", ["mixinextras", "MixinExtras", "mixinextras"]),
    ("net.caffeinemc.mods.sodium", ["sodium", "Sodium", "sodium"]),
    ("me.jellysquid.mods.sodium", ["sodium", "Sodium", "sodium"]),
    ("net.irisshaders.iris", ["iris", "Iris", "iris"]),
    ("dev.emi.emi", ["emi", "EMI", "emi"]),
    ("mezz.jei", ["jei", "JEI", "jei"]),
    ("com.mrcrayfish.framework", ["framework", "Framework", "framework"]),
    ("team.reborn.energy", ["tech-reborn-energy", "Energy", "team_reborn_energy"]),
];

/// Packages that are never a mod's fault on their own.
fn platform(class: &str) -> bool {
    [
        "java.", "jdk.", "sun.", "com.sun.", "net.minecraft.", "com.mojang.", "net.fabricmc.loader.", "org.spongepowered.", "org.lwjgl.",
        "io.netty.", "com.google.", "org.apache.", "it.unimi.", "com.llamalad7.mixinextras.", "org.objectweb.", "cpw.",
    ]
    .iter()
    .any(|p| class.starts_with(p))
}

fn crash_issue(id: impl Into<String>, title: impl Into<String>, detail: impl Into<String>, fixes: Vec<Fix>) -> Issue {
    Issue { id: id.into(), severity: Severity::Crash, title: title.into(), detail: detail.into(), fixes, tried: Vec::new() }
}

fn group<'t>(captures: &Captures<'t>, i: usize) -> &'t str {
    captures.get(i).map_or("", |m| m.as_str())
}

pub fn analyze(ctx: &Context, snapshot: &Snapshot, crash: Option<&str>, log: Option<&str>) -> Analysis {
    let Some(text) = crash.or(log).filter(|t| !java::is_blank(t)) else {
        return Analysis { signature: None, summary: None, issues: Vec::new() };
    };
    let signature = signature(text);
    let summary = cause::cause_of(crash, log);
    let mut issues = Vec::new();
    let by_package = package_index(snapshot);
    // Who-did-it only looks at real errors: logs are full of harmless WARN lines.
    let trace = errors_only(text);
    let mc = mc(&snapshot.instance);
    let physical = || (ctx.machine)().total_mb;
    let other_api = |value: &str| Action::SetGraphicsApi { value: value.to_string() };

    fabric_resolution(snapshot, text, &mut issues);
    mixin_config_clash(snapshot, text, &mut issues);
    native_crash(ctx, snapshot, text, log, &mut issues);
    game_files(snapshot, text, &mut issues);
    loose_libraries(snapshot, text, &mut issues);
    windows_and_options(text, &mut issues);

    if text.contains("Could not reserve enough space for")
        || text.contains("Invalid maximum heap size")
        || text.contains("Invalid initial heap size")
        || text.contains("The specified size exceeds the maximum representable size")
    {
        // The JVM refused to start at all: more memory was set than this PC can hand out right now.
        let free = (ctx.machine)().available_mb;
        let half = physical() as f64 * 0.5;
        let fits = half.min(if free > 0 { free as f64 * 0.8 } else { half }).max(1024.0) as i32 / 256 * 256;
        let mut fixes = vec![Fix::new(
            "Use automatic memory",
            Some("Velo picks an amount that fits your PC and learns what it needs"),
            vec![Action::SetMemory { max_mb: 0 }],
        )];
        if let Some(ram) = snapshot.ram_max_mb.filter(|&ram| fits < ram) {
            fixes.push(Fix::new(format!("Use {fits} MB"), Some(&format!("Down from {ram} MB")), vec![Action::SetMemory { max_mb: fits }]));
        }
        let had = snapshot.ram_max_mb.map_or("the memory".to_string(), |r| format!("{r} MB"));
        let left = if free > 0 { format!(" - only about {free} MB are free right now") } else { String::new() };
        issues.push(crash_issue(
            "heap-reserve",
            "Too much memory set for this PC",
            format!("Java couldn't reserve {had} for Minecraft{left}, so the game couldn't start."),
            fixes,
        ));
    }
    // An access widener in the wrong Minecraft version's names: Fabric refuses to start and names the mod.
    if let Some(tweaker) = re!(CLASS_TWEAKER_NAMESPACE).captures(text) {
        let id = group(&tweaker, 1);
        let m = snapshot.enabled_by_id(id);
        let fixes = m.map(|m| vec![update(m, true), rules::off(m)]).unwrap_or_default();
        let names = if group(&tweaker, 2) == "named" { "Minecraft 26.x" } else { "Minecraft 1.21 and older" };
        issues.push(crash_issue(
            format!("tweaker-namespace:{id}"),
            format!("{} is built for another Minecraft version", m.map_or_else(|| id.to_string(), |m| m.display_name())),
            format!("Its files use the names of {names}, this profile is {mc}. Get the build for {mc} or turn it off."),
            fixes,
        ));
    }
    // Remove Reloading Screen re-uploads texture atlases at a moment Vulkan isn't ready for.
    if text.contains("Pipeline is not valid") && text.contains("rrls") {
        if let Some(rrls) = snapshot.enabled_by_id("rrls") {
            let mut fixes = vec![rules::off(rrls)];
            if graphics::supported(mc) && snapshot.graphics_api != graphics::OPENGL {
                fixes.push(Fix::new("Switch to OpenGL", Some("RRLS works there"), vec![other_api(graphics::OPENGL)]));
            }
            issues.push(crash_issue(
                "rrls-vulkan",
                "Remove Reloading Screen doesn't work with Vulkan",
                "RRLS reloads textures at a moment Vulkan isn't ready for and the game crashes.",
                fixes,
            ));
        }
    }
    // ZGC needs ~45% more memory than G1: when a game that ran with it ran out of memory, offer G1 first.
    let ran_zgc = text.contains("-XX:+UseZGC") || text.contains("Z Garbage Collector");
    let native_oom = text.contains("There is insufficient memory for the Java Runtime Environment")
        || text.contains("Native memory allocation (mmap) failed")
        || text.contains("Native memory allocation (malloc) failed");
    if ran_zgc && (text.contains("java.lang.OutOfMemoryError") || native_oom) {
        issues.push(crash_issue(
            "oom-zgc",
            "Minecraft ran out of memory with ZGC",
            "Velo used the ZGC garbage collector for smoother frames, but it needs more memory than this PC had free. G1 uses noticeably less - frames stay smooth enough and the game fits.",
            vec![Fix::new("Use the G1 garbage collector", Some("Less memory, all profiles (Settings > Memory)"), vec![Action::UseG1])],
        ));
    }
    if text.contains("java.lang.OutOfMemoryError") {
        let now = snapshot.ram_max_mb.map_or_else(
            || {
                let settings = velo_core::store::load_settings(&velo_core::paths::Layout::new(ctx.env.root.clone()));
                memory::plan(&ctx.env, Some(&snapshot.instance), &settings, (ctx.machine)()).max_mb as i32
            },
            |r| r,
        );
        let more = now.saturating_add(2048).min((physical() as f64 * 0.7) as i32);
        let mut fixes = Vec::new();
        if more > now {
            fixes.push(Fix::new(format!("Give it {more} MB"), Some(&format!("Up from {now} MB")), vec![Action::SetMemory { max_mb: more }]));
        }
        fixes.push(Fix::new("Use automatic memory", None, vec![Action::SetMemory { max_mb: 0 }]));
        issues.push(crash_issue(
            "oom",
            "Minecraft ran out of memory",
            format!("It had {now} MB and needed more - big mod lists, high render distance and shaders all add up."),
            fixes,
        ));
    }

    // MixinExtras inside an older loader casting another mod's annotations: fixed in the loader's newer one.
    let loader_ran = re!(RAN_LOADER).captures(text).map_or_else(|| snapshot.loader_version.clone(), |c| group(&c, 1).to_string());
    if trace.contains("com.llamalad7.mixinextras") && trace.contains("ClassCastException") && meta::compare_loader(&loader_ran, "0.19.5").is_lt() {
        issues.push(crash_issue(
            "mixinextras-loader",
            "This Fabric Loader is too old for your mods",
            format!("Fabric Loader {loader_ran} ships a MixinExtras that breaks on some mods' code. 0.19.5 fixes it."),
            vec![Fix::new("Use Fabric Loader 0.19.5", Some("Velo's tested version"), vec![Action::SetLoader { version: Some("0.19.5".into()) }])],
        ));
    }

    if let Some(version) = re!(CLASS_VERSION).captures(&trace) {
        if let Some(needs) = group(&version, 2).parse::<i32>().ok().map(|v| v - 44) {
            if let Some(m) = owner(&by_package, &group(&version, 1).replace('/', ".")) {
                issues.push(crash_issue(
                    format!("culprit-java:{}", s(&m.id)),
                    format!("{} needs Java {needs}", m.display_name()),
                    format!("Minecraft {mc} runs on Java {} - this version of the mod was built for a newer one.", snapshot.java_major),
                    vec![update(&m, true), rules::off(&m)],
                ));
            }
        }
    }

    // a mod calling OpenGL while Velo's Vulkan renderer runs ends the process with LWJGL's "No context is current"
    let own_vulkan_crash = re!(OWN_VULKAN).is_match(&trace)
        || text.contains("Rendering with Velo's Vulkan renderer") && text.contains("No context is current");
    if (re!(VULKAN).is_match(text) || own_vulkan_crash) && graphics::supported(mc) && snapshot.graphics_api != graphics::OPENGL {
        issues.push(crash_issue(
            "vulkan-crash",
            "Vulkan failed on your graphics card",
            "The graphics driver stopped working with Vulkan. OpenGL usually runs fine on the same PC.",
            vec![Fix::new("Switch to OpenGL", Some("Applies on the next start"), vec![other_api(graphics::OPENGL)])],
        ));
    } else if re!(OPENGL_DRIVER).is_match(text) {
        let mut fixes = Vec::new();
        if graphics::available(&ctx.env, mc) && snapshot.graphics_api == graphics::OPENGL {
            fixes.push(Fix::new("Switch to Vulkan", None, vec![other_api(graphics::VULKAN)]));
        }
        issues.push(crash_issue(
            "opengl-driver",
            "Your graphics driver can't run Minecraft",
            "Minecraft couldn't get OpenGL from the graphics driver. Updating the driver (NVIDIA / AMD / Intel website) almost always fixes this.",
            fixes,
        ));
    }

    // the deepest "Caused by" is the real one
    if let Some(missing) = re!(MISSING_CLASS).captures_iter(&trace).last() {
        let class = group(&missing, 1).replace('/', ".");
        if let Some(off) = disabled_owner(snapshot, &class) {
            let name = off.display_name();
            issues.push(crash_issue(
                format!("missing-class-off:{}", s(&off.id)),
                format!("{name} is turned off, but another mod needs it"),
                format!("A mod tried to use {name} and the game crashed."),
                vec![Fix::new(format!("Turn {name} on"), None, vec![Action::Enable { file: off.file.clone(), name: name.clone() }])],
            ));
        } else if let Some(lib) = library(&class).filter(|lib| snapshot.enabled_by_id(lib[2]).is_none()) {
            issues.push(crash_issue(
                format!("missing-lib:{}", lib[2]),
                format!("A mod needs {}, which isn't installed", lib[1]),
                "The game crashed looking for it.",
                vec![Fix::new(
                    format!("Install {}", lib[1]),
                    None,
                    vec![Action::Install { project: lib[0].into(), name: lib[1].into(), provides_id: lib[2].into(), requirement: None }],
                )],
            ));
        }
    }

    // Who's to blame: a failing mixin names its mod outright; otherwise the first mod frame on the stack.
    // The crash report's "Mixins in Stacktrace" list names every mixin applied to a class on the stack, not a failing
    // one: with Velo's Sodium mixins listed first, Better Block Entities' own NoSuchMethodError blamed Velo (6c6957c957a7).
    let failing = without_mixin_listing(&trace);
    let mut culprit: Option<Arc<ModInfo>> = re!(MIXIN_CONFIG).captures_iter(&failing).find_map(|c| mixin_owner(snapshot, group(&c, 1)));
    // "Could not execute entrypoint stage 'main' due to errors, provided by 'voicechat'" names the mod outright.
    if culprit.is_none() {
        culprit = re!(ENTRYPOINT).captures_iter(&trace).find_map(|c| snapshot.enabled_by_id(group(&c, 1)).cloned());
    }
    if culprit.is_none() {
        culprit = re!(MIXIN_MOD).captures_iter(&trace).find_map(|c| snapshot.enabled_by_id(group(&c, 1)).cloned());
    }
    // A VerifyError names the broken method under "Location:", not as a frame: a mixin handler there carries its mod's
    // id ("DefaultFluidRenderer.modifyReturnValue$enl000$meteor-client$..." - VELO-251 blamed Sodium).
    if culprit.is_none() {
        culprit = re!(VERIFY_LOCATION).captures(&trace).and_then(|c| {
            re!(MIXIN_HANDLER).captures(group(&c, 1)).and_then(|h| snapshot.enabled_by_id(group(&h, 1)).filter(|m| !managed_id(m.id.as_deref())).cloned())
        });
    }
    if culprit.as_deref().is_none_or(|m| is_velo(m) && crash.is_some() && log.is_some()) {
        // the crash report may only show the aftermath: a mixin that failed to apply earlier is in the log
        let both = match (crash, log) {
            (Some(c), Some(l)) => format!("{c}\n{l}"),
            _ => text.to_string(),
        };
        let found = re!(MIXIN_APPLY_FAILED)
            .captures_iter(&both)
            .chain(re!(MIXIN_CRITICAL).captures_iter(&both))
            .find_map(|c| snapshot.enabled_by_id(group(&c, 1)).filter(|m| !is_velo(m)).cloned());
        if found.is_some() {
            culprit = found;
        }
    }
    if culprit.is_none() {
        culprit = stack_culprit(&trace, &by_package, snapshot);
    }
    let outdated = mixins_for_other_minecraft(snapshot, &trace);
    // VELO-269: Hydrogen's dynamic resolution ("resolution scaling engaged, world drawn at 1805x1015") leaves the depth
    // texture at window size and the next render pass refuses the pair. The stack shows whoever drew next (Gnetum's
    // hand wrapper, vanilla), and Dynamic FPS got blamed and turned off for nothing.
    if text.contains(DEPTH_SIZE_MISMATCH) {
        if let Some(hydrogen) = snapshot.enabled_by_id("hydrogen") {
            culprit = None;
            issues.push(crash_issue(
                "hydrogen-resolution",
                format!("{}'s resolution scaling crashed the game", hydrogen.display_name()),
                "It draws the world at a lower resolution when frames get slow, and Minecraft's own passes then get textures of two different sizes. Turn it off.",
                vec![rules::off(hydrogen)],
            ));
        }
    }
    if text.contains("java.lang.OutOfMemoryError") || text.contains("inotify instances") {
        culprit = None; // whatever happened to run when memory (or file-watch slots) ran out isn't the cause
    }
    // Only the error itself: every log of an Iris player mentions net.irisshaders and "shader" somewhere.
    let primary = primary_trace(crash, &trace);
    let mut shader_crash = (culprit.as_deref().is_some_and(|m| m.id.as_deref() == Some("iris")) || primary.contains("net.irisshaders"))
        && primary.to_lowercase().contains("shader");
    // Iris on the Vulkan-era renderer leaves a render pass open: the game dies at the NEXT pass, with no Iris in that stack.
    let iris_on = snapshot.enabled_by_id("iris").is_some() && rules::iris_shaders_on(ctx, snapshot);
    if !shader_crash
        && iris_on
        && (primary.contains("Render pass had debug groups left open") || primary.contains("Close the existing render pass before creating a new one"))
    {
        shader_crash = true;
        culprit = snapshot.enabled_by_id("iris").cloned();
    }
    if shader_crash && graphics::supported(mc) && snapshot.graphics_api != graphics::OPENGL {
        issues.push(crash_issue(
            "iris-vulkan",
            "Shaders need OpenGL",
            "Iris shader packs run on OpenGL. With Vulkan its passes clash with the game's and it crashes.",
            vec![Fix::new("Switch to OpenGL", Some("Shaders keep working - applies on the next start"), vec![other_api(graphics::OPENGL)])],
        ));
    }
    if shader_crash {
        let mut fixes = vec![Fix::new("Turn shaders off", Some("The shader pack stays installed"), vec![Action::DisableShaders])];
        if let Some(iris) = snapshot.enabled_by_id("iris") {
            fixes.push(rules::off(iris));
        }
        issues.push(crash_issue(
            "shader-crash",
            "The shader pack crashed the game",
            "Iris couldn't run the selected shader pack - it may not support this Minecraft version or your graphics card.",
            fixes,
        ));
    } else if !outdated.is_empty() {
        for (m, version) in &outdated {
            let name = m.display_name();
            issues.push(crash_issue(
                format!("culprit-oldmc:{}", s(&m.id)),
                format!("{name} is made for Minecraft {version}"),
                format!("It changes Minecraft's own code and calls something that no longer exists in {mc}. Update it, or turn it off."),
                vec![update(m, true), rules::off(m)],
            ));
        }
    } else if let Some(culprit) = &culprit {
        let name = culprit.display_name();
        if is_velo(culprit) {
            issues.push(crash_issue(
                "culprit-velo",
                "Velo Client crashed",
                "This one is on us. Send the report below so we can fix it - it includes everything we need.",
                Vec::new(),
            ));
        } else if made_for_obfuscated_minecraft(snapshot, &trace) {
            // 26.x ships Mojang's own names: no update of a jar built for 1.21 or older will run here.
            issues.push(crash_issue(
                format!("culprit-oldmc:{}", s(&culprit.id)),
                format!("{name} is made for an older Minecraft"),
                format!("{name} was built for Minecraft 1.21 or older and can't run on {mc}. Turn it off, or look for a version made for {mc}."),
                vec![rules::off(culprit)],
            ));
        } else if rules::other_loader_build(snapshot, culprit) {
            // an "update" would fetch the next build for the wrong loader (VELO-240)
            issues.push(crash_issue(
                format!("culprit:{}", s(&culprit.id)),
                format!("{name} is made for another mod loader"),
                format!("This is its Legacy Fabric build - it can't run on this profile. Turn it off."),
                vec![rules::off(culprit)],
            ));
        } else {
            issues.push(crash_issue(
                format!("culprit:{}", s(&culprit.id)),
                format!("{name} crashed the game"),
                format!("The crash happened inside {name}. A newer version usually fixes it; otherwise turn it off."),
                vec![update(culprit, true), rules::off(culprit)],
            ));
        }
    }

    if issues.is_empty() && resource_reload(text) {
        let packs_off: Vec<Action> = snapshot
            .packs
            .iter()
            .filter(|p| p.enabled)
            .map(|p| Action::Disable { file: p.file.clone(), name: p.name.clone() })
            .collect();
        if !packs_off.is_empty() {
            let detail = format!("{} packs - turn them back on one by one to find the bad one", packs_off.len());
            issues.push(crash_issue(
                "packs-crash",
                "A resource pack broke the game while loading",
                "Minecraft crashed while loading resource packs.",
                vec![Fix::new("Turn resource packs off", Some(&detail), packs_off)],
            ));
        }
    }
    Analysis { signature: Some(signature), summary, issues }
}

/// A 26.x game crashing on an intermediary class name - the mod is for an older version.
/// The text without the crash report's "Mixins in Stacktrace:" blocks (the indented lines below the heading).
fn without_mixin_listing(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut skipping = false;
    for line in text.lines() {
        if line.trim_start().starts_with("Mixins in Stacktrace:") {
            skipping = true;
            continue;
        }
        if skipping && (line.starts_with('\t') || line.starts_with(' ')) && !line.trim_start().starts_with("at ") {
            continue;
        }
        skipping = false;
        out.push_str(line);
        out.push('\n');
    }
    out
}

/// Two mods with the same mixin config: keep one. The mod the config is named after is the original, so turning the
/// other one off comes first.
fn mixin_config_clash(snapshot: &Snapshot, text: &str, issues: &mut Vec<Issue>) {
    let Some(clash) = re!(MIXIN_CONFIG_CLASH).captures(text) else {
        return;
    };
    let config = group(&clash, 1);
    let (a, b) = (group(&clash, 2), group(&clash, 3));
    let stem: String = config.split('.').next().unwrap_or("").chars().filter(|c| c.is_ascii_alphanumeric()).collect();
    let original = |id: &str| id.chars().filter(|c| c.is_ascii_alphanumeric()).collect::<String>().eq_ignore_ascii_case(&stem);
    let (copy, real) = if original(a) && !original(b) { (b, a) } else { (a, b) };
    let mut fixes = Vec::new();
    let mut names = Vec::new();
    for id in [copy, real] {
        match snapshot.enabled_by_id(id).filter(|m| !managed_id(m.id.as_deref())) {
            Some(m) => {
                names.push(m.display_name());
                fixes.push(rules::off(m));
            }
            None => names.push(pretty_id(id)),
        }
    }
    issues.push(crash_issue(
        format!("mixin-config-clash:{}:{}", copy.min(real), copy.max(real)),
        format!("{} and {} can't run together", names[0], names[1]),
        format!("Both bring their own copy of {config}, so the game can't start. Keep one of them."),
        fixes,
    ));
}

/// Minecraft's own class misses one of Minecraft's own methods or fields: a mixin built for another version put the call
/// there, and the stack only shows who happened to use that class (BUG-261: "Old Potions" for 1.20.6 on 1.21.11 broke
/// every potion icon, and Velo's shulker preview got the blame). The jar's name says which version it is for.
fn mixins_for_other_minecraft(snapshot: &Snapshot, trace: &str) -> Vec<(Arc<ModInfo>, String)> {
    if !re!(MISSING_IN_VANILLA).is_match(trace) {
        return Vec::new();
    }
    let mc = snapshot.instance.mc_version.as_deref().unwrap_or("");
    let line = |v: &str| v.split('.').take(2).collect::<Vec<_>>().join(".");
    snapshot
        .enabled_mods()
        .filter(|m| !m.mixin_configs.is_empty() && !managed_id(m.id.as_deref()) && !is_velo(m))
        .filter_map(|m| {
            let file = m.file.file_name()?.to_string_lossy().into_owned();
            let own = m.version.as_deref().unwrap_or("");
            // the mod's own version can look like Minecraft's (Fabric Language Kotlin 1.14.4)
            let versions: Vec<&str> = re!(MC_IN_FILE).captures_iter(&file).filter_map(|c| c.get(1)).map(|v| v.as_str()).collect();
            let first = versions.iter().find(|v| !own.starts_with(**v))?;
            let fits = versions.iter().any(|v| line(v) == line(mc)) || !mc.is_empty() && file.contains(mc);
            (!fits).then(|| (m.clone(), first.to_string()))
        })
        .collect()
}

fn made_for_obfuscated_minecraft(snapshot: &Snapshot, trace: &str) -> bool {
    snapshot.instance.mc_version.as_deref().is_some_and(|v| !v.starts_with("1.")) && re!(OBFUSCATED_MC).is_match(trace)
}

/// Fabric names every missing / wrong / clashing mod when it refuses to start - read that directly. Same problem ids
/// as the rules, so a problem found both ways shows once.
fn fabric_resolution(snapshot: &Snapshot, text: &str, issues: &mut Vec<Issue>) {
    if !text.contains("Incompatible mods found") && !text.contains("Some of your mods are incompatible") {
        return;
    }
    let mut seen = HashSet::new();
    let mc = mc(&snapshot.instance);
    for missing in re!(FABRIC_MISSING).captures_iter(text) {
        let mod_name = group(&missing, 1);
        let mod_id = group(&missing, 2);
        let dep_id = group(&missing, 5);
        let dep_name = missing.get(4).map_or_else(|| pretty_id(dep_id), |m| m.as_str().to_string());
        if !seen.insert(format!("missing:{mod_id}:{dep_id}")) {
            continue;
        }
        let m = snapshot.enabled_by_id(mod_id);
        let mut fixes = Vec::new();
        if let Some(off) = snapshot.disabled_providers(dep_id).first() {
            let name = off.display_name();
            fixes.push(Fix::new(format!("Turn {name} on"), None, vec![Action::Enable { file: off.file.clone(), name: name.clone() }]));
        } else if dep_id != "minecraft" && dep_id != "java" {
            fixes.push(Fix::new(
                format!("Install {dep_name}"),
                Some("From Modrinth, a version that fits"),
                vec![Action::Install {
                    project: dep_id.into(),
                    name: dep_name.clone(),
                    provides_id: dep_id.into(),
                    requirement: fabric_range(group(&missing, 3)),
                }],
            ));
        }
        if let Some(m) = m {
            fixes.push(rules::off(m));
        }
        issues.push(crash_issue(
            format!("dep-missing:{mod_id}:{dep_id}"),
            format!("{mod_name} needs {dep_name}, which isn't installed"),
            "Without it the game can't start.",
            fixes,
        ));
    }
    for wrong in re!(FABRIC_WRONG).captures_iter(text) {
        let mod_name = group(&wrong, 1);
        let mod_id = group(&wrong, 2);
        let range = group(&wrong, 3);
        let dep_name = group(&wrong, 4);
        let dep_id = group(&wrong, 5);
        let present = group(&wrong, 6);
        if !seen.insert(format!("wrong:{mod_id}:{dep_id}")) {
            continue;
        }
        let m = snapshot.enabled_by_id(mod_id);
        let dep = snapshot.enabled_by_id(dep_id);
        let wanted_words = range.replace("any version ", "");
        let mut fixes = Vec::new();
        if range.contains("${") {
            if let Some(m) = m {
                fixes.push(rules::off(m));
            }
            issues.push(crash_issue(format!("unbuilt:{mod_id}"), format!("{mod_name} was built wrong"), rules::UNBUILT, fixes));
            continue;
        }
        if dep_id == "minecraft" {
            if let Some(m) = m {
                fixes.push(update(m, true));
                fixes.push(rules::off(m));
            }
            issues.push(crash_issue(
                format!("wrong-mc:{mod_id}"),
                format!("{mod_name} is made for another Minecraft version"),
                format!("It needs {wanted_words}, this profile is {mc}."),
                fixes,
            ));
            continue;
        }
        if dep_id == "fabricloader" {
            // The loader isn't a file in mods/: switch the profile to a build that fits.
            if let Some(at) = re!(VERSION_NUMBER).find(range) {
                fixes.push(Fix::new(
                    format!("Use Fabric Loader {}", at.as_str()),
                    Some(&format!("Instead of {present} - only for this profile")),
                    vec![Action::SetLoader { version: Some(at.as_str().into()) }],
                ));
            }
            if let Some(m) = m {
                fixes.push(update(m, false));
                fixes.push(rules::off(m));
            }
            issues.push(crash_issue(
                format!("dep-version:{mod_id}:fabricloader"),
                format!("{mod_name} needs a newer Fabric Loader"),
                format!("It wants {wanted_words}, this profile runs {present}."),
                fixes,
            ));
            continue;
        }
        if dep_id == "java" {
            let wanted = re!(VERSION_NUMBER).find(range).map_or(range, |m| m.as_str());
            if let Some(m) = m {
                fixes.push(update(m, true));
                fixes.push(rules::off(m));
            }
            issues.push(crash_issue(
                format!("dep-version:{mod_id}:java"),
                format!("{mod_name} needs Java {wanted}"),
                format!(
                    "It only runs on {wanted_words} of Java, the game had Java {present}. Velo starts the next launch with the Java the mod accepts when it can; a newer version of the mod fixes it for good."
                ),
                fixes,
            ));
            continue;
        }
        if let Some(dep) = dep {
            // The exact version asked for: the newest one didn't fit either.
            fixes.push(Fix::new(
                format!("Get a fitting {dep_name}"),
                Some(&format!("Switches {dep_name} to a version {mod_name} accepts")),
                vec![Action::Update {
                    file: dep.file.clone(),
                    name: dep.display_name(),
                    mod_id: Some(dep_id.into()),
                    or_else_disable: false,
                    requirement: fabric_range(range),
                }],
            ));
        }
        if let Some(m) = m {
            fixes.push(update(m, false));
            fixes.push(rules::off(m));
        }
        issues.push(crash_issue(
            format!("dep-version:{mod_id}:{dep_id}"),
            format!("{mod_name} needs a different {dep_name}"),
            format!("It wants {wanted_words}, you have {present}."),
            fixes,
        ));
    }
    for found in re!(FABRIC_CLASH).captures_iter(text) {
        let a_name = group(&found, 1);
        let a_id = group(&found, 2);
        let b_name = group(&found, 4);
        let b_id = group(&found, 5);
        if !seen.insert(format!("clash:{a_id}:{b_id}")) {
            continue;
        }
        let a = snapshot.enabled_by_id(a_id);
        let b = snapshot.enabled_by_id(b_id);
        let mut fixes = Vec::new();
        // A's newest build added the "breaks" and there's nothing newer of B: step A back one version and keep both.
        if let Some(a) = a {
            if let Some(version) = a.version.as_deref().filter(|_| !is_velo(a) && text.contains(&format!("Replace mod '{a_name}' ({a_id})"))) {
                fixes.push(Fix::new(
                    format!("Use the previous {}", a.display_name()),
                    Some(&format!("Goes back from {version} to the version before it, which works with {b_name}")),
                    vec![Action::Update {
                        file: a.file.clone(),
                        name: a.display_name(),
                        mod_id: Some(a_id.into()),
                        or_else_disable: false,
                        requirement: Some(format!("<{version}")),
                    }],
                ));
            }
        }
        if let Some(b) = b.filter(|b| !is_velo(b)) {
            fixes.push(update(b, false));
        }
        // Then offer to turn off the one fewer other mods need.
        let a_first = a.is_some() && b.is_some() && dependents(snapshot, a_id) < dependents(snapshot, b_id);
        let order = if a_first { [a, b] } else { [b, a] };
        fixes.extend(order.into_iter().flatten().map(|m| rules::off(m)));
        issues.push(crash_issue(
            format!("breaks:{a_id}:{b_id}"),
            format!("{a_name} doesn't work with {b_name}"),
            "Fabric won't start with both installed. Keep one.",
            fixes,
        ));
    }
}

/// Crashes that come from Windows, Linux or a game option rather than a mod.
fn windows_and_options(text: &str, issues: &mut Vec<Issue>) {
    // Narrator on + a broken Windows speech voice.
    if text.contains("NarratorWindows") && text.contains("Invalid memory access") {
        issues.push(crash_issue(
            "narrator-crash",
            "The Windows narrator crashed the game",
            "Minecraft's narrator was reading something aloud and the Windows speech voice crashed. Turning the narrator off stops it (Ctrl+B turns it back on in game).",
            vec![Fix::new(
                "Turn the narrator off",
                Some("Sets Narrator to Off in this profile's options"),
                vec![Action::SetOption { option: "narrator".into(), value: "0".into() }],
            )],
        ));
    }
    // Linux: the one per-user pool of file-watch slots is used up.
    if text.contains("User limit of inotify instances reached") || text.contains("inotify instances reached") {
        issues.push(crash_issue(
            "inotify-limit",
            "Linux ran out of file-watch slots",
            "Programs on your PC use up the 128 file-watch slots Linux gives each user, so a mod that watches its config file couldn't start. It is not a bug in that mod - updating it won't help. Close programs you don't need (browsers, editors, other game launchers) and start again, or raise the limit once: run \"sudo sysctl fs.inotify.max_user_instances=512\" (and put fs.inotify.max_user_instances=512 into /etc/sysctl.d/99-inotify.conf to keep it after a restart).",
            Vec::new(),
        ));
    }
    // error code 4551 = Smart App Control / App Control for Business blocked the DLL.
    if text.contains("error code = 4551") || text.contains("error code 4551") {
        let name = re!(r"Failed to load library: .*?([\w\-.]+\.dll)").captures(text).map_or("a game library", |c| group(&c, 1));
        issues.push(crash_issue(
            "app-control-blocked",
            format!("Windows blocked {name}"),
            format!(
                "Windows Smart App Control (or your organisation's App Control policy) stopped Minecraft from loading {name}. Open Windows Security > App & browser control > Smart App Control and turn it off, or ask your admin to allow the VeloClient folder. Then start again."
            ),
            Vec::new(),
        ));
    }
    // Vulkan won't take a pipeline whose shaders don't build.
    if text.contains("Pipeline is not valid (may contain invalid shaders?)") || text.contains("Couldn't compile pipeline") {
        issues.push(crash_issue(
            "invalid-pipeline",
            "A shader didn't build on Vulkan",
            "Usually a resource pack that brings its own core shaders made for an older Minecraft. Turn packs off one by one (start with ones that change the look of the world, glass or the sky), or switch to OpenGL.",
            vec![Fix::new(
                "Use OpenGL",
                Some("Older packs' shaders still build on OpenGL"),
                vec![Action::SetGraphicsApi { value: graphics::OPENGL.into() }],
            )],
        ));
    }
}

/// How many enabled mods list `id` as a dependency.
fn dependents(snapshot: &Snapshot, id: &str) -> usize {
    snapshot.enabled_mods().filter(|m| m.depends.contains_key(id)).count()
}

/// The error itself: in a crash report the part before the "detailed walkthrough", otherwise the log's error lines.
pub fn primary_trace<'a>(crash: Option<&'a str>, trace: &'a str) -> &'a str {
    match crash {
        Some(crash) => match crash.find("A detailed walkthrough of the error") {
            Some(end) if end > 0 => &crash[..end],
            _ => crash,
        },
        None => trace,
    }
}

/// The text without INFO/WARN log lines and the stack traces printed under them.
pub fn errors_only(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut in_noise = false;
    for line in java::split_r(text) {
        if re!(LOG_NOISE).is_match(line) {
            in_noise = true;
            continue;
        }
        if in_noise && re!(TRACE_LINE).is_match(line) {
            continue;
        }
        in_noise = false;
        out.push_str(line);
        out.push('\n');
    }
    out
}

/// The JVM itself died (hs_err_pid*.log): usually the graphics driver or memory.
fn native_crash(ctx: &Context, snapshot: &Snapshot, text: &str, log: Option<&str>, issues: &mut Vec<Issue>) {
    if !text.contains("A fatal error has been detected by the Java Runtime Environment") && !text.contains("There is insufficient memory for the Java Runtime") {
        return;
    }
    if text.contains("There is insufficient memory") || text.contains("Native memory allocation (malloc) failed") || text.contains("Out of Memory Error") {
        issues.push(crash_issue(
            "native-oom",
            "Your PC ran out of memory",
            "Windows / Linux couldn't give Minecraft more memory - close other programs, or let Velo pick a smaller amount.",
            vec![Fix::new("Use automatic memory", Some("Velo picks an amount that fits your free memory"), vec![Action::SetMemory { max_mb: 0 }])],
        ));
        return;
    }
    let lib = re!(r"Problematic frame:\s*\R#\s*\S+\s+\[([^+\]]+)").captures(text).map(|c| group(&c, 1).to_lowercase()).unwrap_or_default();
    // Java itself died reading the class-sharing archive the launcher keeps per profile (velo-cds-*.jsa,
    // -XX:+AutoCreateSharedArchive): VELO-270, SIGSEGV in LambdaProxyClassDictionary::find_lambda_proxy_class while
    // Velo's class warm-up linked lambdas. A fresh archive is written on the next start.
    if re!(r"^(?:lib)?jvm\.(?:so|dll|dylib)\z").is_match(&lib)
        && re!(r"(?m)^#?\s*V\s+\[(?:lib)?jvm[^\]]*\]\s+(?:LambdaProxyClassDictionary|LambdaProxyClassArchive|SystemDictionaryShared|DynamicArchive|FileMapInfo|AOTMetaspace|MetaspaceShared|ArchiveHeapLoader)")
            .is_match(text)
    {
        issues.push(crash_issue(
            "cds-archive-crash",
            "Java crashed loading the start-up cache",
            "Java keeps a start-up cache for this profile so the game starts faster. It crashed reading it - deleting the cache fixes \
             this; the next start builds a new one.",
            vec![Fix::new("Rebuild the start-up cache", Some("The next start takes a few seconds longer"), vec![Action::ClearStartupCache])],
        ));
        return;
    }
    if !cause::is_gpu_library(&lib) {
        return;
    }
    let mut fixes = Vec::new();
    // No Vulkan on this PC: "Switch to Vulkan" can't help.
    let no_vulkan = log.is_some_and(|l| {
        l.contains("Failed to locate library: vulkan-1.dll") || l.contains("libvulkan.so.1: cannot open") || l.contains("Failed to load Vulkan loader")
    });
    if intel_minimized_blit(&lib, text) {
        // Old Intel OpenGL drivers (ig7/ig8/ig9icd64.dll) crash in glBlitFramebuffer / the buffer swap when the window got
        // minimized while the frame rendered - alt-tab out of (exclusive) fullscreen. The mod skips the blit then (from 1.6.3,
        // VulkanEraGlMinimizedMixin); before that borderless fullscreen avoids the minimize. Real cases: VELO-113 (6 crashes,
        // Intel HD 5500 on 26.3 and HD 4600 on 26.2, all at the same driver address in glBlitFramebuffer).
        let mc = mc(&snapshot.instance);
        fixes.push(if velo_core::mods::compare_versions(mc, "26.3").is_ge() {
            Fix::new(
                "Use borderless fullscreen",
                Some("Exclusive Fullscreen off - Alt+Tab no longer minimizes the game"),
                vec![Action::SetOption { option: "exclusiveFullscreen".into(), value: "false".into() }],
            )
        } else {
            Fix::new(
                "Start in a window",
                Some("Fullscreen off - Alt+Tab no longer minimizes the game"),
                vec![Action::SetOption { option: "fullscreen".into(), value: "false".into() }],
            )
        });
        if !no_vulkan && graphics::supported(mc) && snapshot.graphics_api == graphics::OPENGL && graphics::available(&ctx.env, mc) {
            fixes.push(Fix::new("Switch to Vulkan", Some("Vulkan doesn't have this driver bug"), vec![Action::SetGraphicsApi { value: graphics::VULKAN.into() }]));
        }
        issues.push(crash_issue(
            "intel-minimized-crash",
            "The Intel graphics driver crashed on Alt+Tab",
            format!(
                "The crash happened inside {lib} while the game window was being minimized (Alt+Tab or the Windows key out of fullscreen) - \
                 a known bug in older Intel graphics drivers. The next Velo update avoids it; until then play in borderless fullscreen. \
                 Updating the Intel graphics driver helps too."
            ),
            fixes,
        ));
        return;
    }
    let other =if snapshot.graphics_api == graphics::OPENGL { graphics::VULKAN } else { graphics::OPENGL };
    // (1.21.11 has Vulkan only with Velo's own renderer in its jar)
    let can_switch = graphics::supported(mc(&snapshot.instance)) && (other == graphics::OPENGL || graphics::available(&ctx.env, mc(&snapshot.instance)));
    if can_switch && !(no_vulkan && other == graphics::VULKAN) {
        fixes.push(Fix::new(
            format!("Switch to {}", if other == graphics::OPENGL { "OpenGL" } else { "Vulkan" }),
            Some("The other graphics API often avoids the driver bug"),
            vec![Action::SetGraphicsApi { value: other.into() }],
        ));
    }
    issues.push(crash_issue(
        "gpu-driver-crash",
        "Your graphics driver crashed",
        format!("The crash happened inside {lib} - updating the graphics driver (NVIDIA / AMD / Intel website) fixes this almost always."),
        fixes,
    ));
}

/// An Intel OpenGL driver (ig7icd64.dll, ig8icd64.dll, ig9icd64.dll ...) died while showing a frame - the blit to the
/// window or the buffer swap. That's the minimized-window bug (alt-tab), not a random driver crash.
fn intel_minimized_blit(lib: &str, text: &str) -> bool {
    re!(r"^ig\w*icd(?:32|64)\.dll\z").is_match(lib)
        && re!(r"(?m)^[Jj]\s.*(?:glBlitFramebuffer|blitFromTexture|blitToScreen|glfwSwapBuffers|SDL_GL_SwapWindow|GlSurface\.present)").is_match(text)
}

/// Libraries sitting loose in the mods folder, usually copied in from another client's unpacked dependencies.
fn loose_libraries(snapshot: &Snapshot, text: &str, issues: &mut Vec<Issue>) {
    let mixin = text.contains("Mixin") || text.contains("mixin");
    let class_loading = re!(CLASS_LOADING).is_match(&errors_only(text));
    if !mixin && !class_loading {
        return;
    }
    let mut fabric_api = false;
    let mut loose = Vec::new();
    let mut copied = Vec::new();
    for m in snapshot.enabled_mods() {
        let id = m.id.as_deref().unwrap_or("");
        if id == "fabric-api" || id == "fabric" {
            fabric_api = true;
        } else if re!(LUNAR_LIBRARY).is_match(&file_name(&m.file).to_lowercase()) {
            copied.push(m);
        } else if id == "mixinextras" || re!(r"^(?:fabric-[a-z0-9-]+-(v\d+|base))\z").is_match(id) {
            loose.push(m);
        }
    }
    if !mixin || !fabric_api && !loose.iter().any(|m| m.id.as_deref() == Some("mixinextras")) {
        loose.clear();
    }
    loose.extend(copied);
    if loose.is_empty() {
        return;
    }
    let off: Vec<Action> = loose.iter().map(|m| Action::Disable { file: m.file.clone(), name: m.display_name() }).collect();
    issues.push(crash_issue(
        "loose-libraries",
        "Old library files in your mods folder",
        format!(
            "{} file{} a library, not a mod (like {}) - usually copied over from another client. Fabric already brings newer copies, and these old ones break other mods.",
            loose.len(),
            if loose.len() == 1 { " is" } else { "s are" },
            loose[0].display_name()
        ),
        vec![Fix::new("Turn the old libraries off", Some("They stay in the folder, turned off"), off)],
    ));
}

/// Files under the game broke rather than a mod.
fn game_files(snapshot: &Snapshot, text: &str, issues: &mut Vec<Issue>) {
    let trace = errors_only(text);
    let remap = "error remapping game jars";
    let broken_remap = text.contains("remappedJars")
        && (trace.contains("ZipException")
            || trace.contains("zip END header")
            || trace.contains(remap)
            || trace.contains("NoSuchFileException")
            || trace.contains("AccessDeniedException"))
        || trace.contains(remap)
        // printed by Knot without an ERROR level, so errors_only() can miss it
        || text.contains(remap) && text.contains("remappedJars");
    if broken_remap {
        issues.push(crash_issue(
            "fabric-cache",
            "Fabric's game files are broken",
            "Fabric couldn't finish preparing Minecraft (low memory or disk space, or an antivirus took its temporary file). Velo clears them and Fabric builds them again on the next start - add the VeloClient folder to your antivirus exceptions if this keeps happening.",
            vec![Fix::new("Rebuild Fabric's game files", Some("Takes a minute on the next start"), vec![Action::ClearFabricCache])],
        ));
    }
    // Essential's own files half there: emptying its folder makes it download them again.
    if text.contains("EssentialLoaderBase")
        && (text.contains("NoSuchFileException") || text.contains("ZipException") || text.contains("zip END header"))
        && text.contains("essential")
    {
        issues.push(crash_issue(
            "essential-files",
            "Essential's files are incomplete",
            "Essential couldn't find its own files (a download that broke off, or an antivirus removed one). Velo empties Essential's folder and Essential downloads them again on the next start.",
            vec![Fix::new("Download Essential's files again", Some("Takes a moment on the next start"), vec![Action::ClearEssentialCache])],
        ));
    }
    // Essential couldn't move one of its own files into place because something holds it open (BUG-223): a second
    // game on the same profile, or an antivirus scanning it. Emptying the folder only works once that is closed.
    if text.contains("EssentialLoaderBase") && trace.contains("AccessDeniedException") && text.contains("essential") {
        issues.push(crash_issue(
            "essential-locked",
            "Essential's files are locked",
            "Essential couldn't replace one of its own files because another program has it open - usually a second Minecraft running the same profile, or an antivirus scanning it. Close other Minecraft windows; Velo then empties Essential's folder and Essential downloads it again on the next start. Add the VeloClient folder to your antivirus exceptions if it happens again.",
            vec![Fix::new("Download Essential's files again", Some("Close other Minecraft windows first"), vec![Action::ClearEssentialCache])],
        ));
    }
    if let Some(gone) = re!(MOD_FILE_GONE).captures(&trace).filter(|_| {
        // discovery (ModResolutionException) or Knot adding the jar to the class path (VELO-304)
        trace.contains("ModResolutionException") || trace.contains("LoaderUtil.normalizeExistingPath")
    }) {
        issues.push(crash_issue(
            "mod-file-gone",
            format!("{} disappeared while the game started", group(&gone, 2)),
            "Something removed or locked that mod file right after Fabric found it - usually an antivirus, or the mods folder changed while Minecraft was starting. Start again; add the VeloClient folder to your antivirus exceptions if it happens again.",
            Vec::new(),
        ));
    }
    // VulkanMod tells Fabric it brings its own block renderer, so Fabric's own one (Indigo) stays off; when VulkanMod's
    // never shows up, the first block model drawn crashes (BUG-229). Turning VulkanMod off brings Indigo back.
    if trace.contains("Attempted to retrieve active rendering plug-in") {
        if let Some(vulkan) = snapshot.enabled_by_id("vulkanmod") {
            issues.push(crash_issue(
                "vulkanmod-renderer",
                "VulkanMod's renderer didn't start",
                "VulkanMod switches Fabric's block renderer off and brings its own, but its own one never started - the game crashed drawing the first block. Turn VulkanMod off to play - Velo doesn't need it.",
                vec![Fix::new("Turn VulkanMod off", None, vec![Action::Disable { file: vulkan.file.clone(), name: vulkan.display_name() }])],
            ));
        }
    }
    // Vanilla code dying on a null particle: a particle mod returned none.
    if trace.contains("Ticking Particle") || text.contains("Description: Ticking Particle") {
        let mut off = Vec::new();
        let mut names = Vec::new();
        for m in snapshot.enabled_mods() {
            let id = m.id.as_deref().unwrap_or("").to_lowercase();
            if (id.contains("particle") || m.display_name().to_lowercase().contains("particle")) && !is_velo(m) {
                off.push(Action::Disable { file: m.file.clone(), name: m.display_name() });
                names.push(m.display_name());
            }
        }
        if !off.is_empty() {
            let what = if names.len() == 1 { names[0].clone() } else { "particle mods".into() };
            issues.push(crash_issue(
                "particle-mod",
                "A particle mod broke a particle",
                format!("Minecraft crashed updating a particle another mod changed or removed - {}.", names.join(", ")),
                vec![Fix::new(format!("Turn {what} off"), None, off)],
            ));
        }
    }
}

/// "any version between 0.29.5- (inclusive) and 0.30.0- (exclusive)" -> ">=0.29.5- <0.30.0-"; "version 5.1.0 or later"
/// -> ">=5.1.0".
pub fn fabric_range(words: &str) -> Option<String> {
    if let Some(c) = re!(r"between (\S+) \(inclusive\) and (\S+) \(exclusive\)").captures(words) {
        return Some(format!(">={} <{}", &c[1], &c[2]));
    }
    if let Some(c) = re!(r"version (\S+) or later").captures(words) {
        return Some(format!(">={}", &c[1]));
    }
    re!(r"^version (\S+)$").captures(java::strip(words)).map(|c| c[1].to_string())
}

/// Same cause, same signature: the exception type and the first few frames that aren't the JDK, numbers removed.
pub fn signature(text: &str) -> String {
    // Java's (?m) also breaks lines at NEL, LS and PS; the regex crate only at \r and \n
    let text = &text.replace(['\u{85}', '\u{2028}', '\u{2029}'], "\n");
    // the last "Caused by" is the real one
    let root = re!(EXCEPTION).captures_iter(text).last().map(|c| group(&c, 1).to_string());
    let mut key = root.clone().unwrap_or_else(|| "none".into());
    let mut frames = 0;
    for frame in re!(FRAME).captures_iter(text) {
        if frames >= 4 {
            break;
        }
        let class = group(&frame, 1);
        if class.starts_with("java.") || class.starts_with("jdk.") || class.starts_with("sun.") {
            continue;
        }
        key.push('|');
        key.push_str(&re!(r"\$\d+").replace_all(class, "$$"));
        key.push('.');
        key.push_str(&re!(r"\$\d+$").replace_all(group(&frame, 2), ""));
        frames += 1;
    }
    if root.is_none() && frames == 0 {
        // No stack (a Fabric loader message): the first line that says what's wrong.
        let first = java::lines(text)
            .into_iter()
            .find(|l| l.contains("requires") || l.contains("incompatible") || l.contains("Error"))
            .unwrap_or("unknown");
        key.push('|');
        key.push_str(java::strip(&re!(r"\d+").replace_all(first, "#")));
    }
    hash(&key)
}

fn package_index(snapshot: &Snapshot) -> HashMap<String, Arc<ModInfo>> {
    let mut index = HashMap::new();
    for m in snapshot.enabled_mods() {
        for package in &m.packages {
            index.entry(package.clone()).or_insert_with(|| m.clone());
        }
    }
    index
}

fn owner(by_package: &HashMap<String, Arc<ModInfo>>, class: &str) -> Option<Arc<ModInfo>> {
    let mut parts: Vec<&str> = class.split('.').collect();
    while parts.len() > 1 && parts.last() == Some(&"") {
        parts.pop();
    }
    let deepest = 3.min(parts.len().saturating_sub(1));
    (2..=deepest).rev().find_map(|depth| by_package.get(&parts[..depth].join(".")).cloned())
}

fn disabled_owner(snapshot: &Snapshot, class: &str) -> Option<Arc<ModInfo>> {
    snapshot
        .mods
        .iter()
        .filter(|m| !m.enabled && m.problem == Problem::None)
        .find(|m| m.packages.iter().any(|p| class.strip_prefix(p.as_str()).is_some_and(|rest| rest.starts_with('.'))))
        .cloned()
}

fn library(class: &str) -> Option<[&'static str; 3]> {
    LIBRARIES.iter().find(|(p, _)| class.strip_prefix(p).is_some_and(|rest| rest.starts_with('.'))).map(|(_, lib)| *lib)
}

fn mixin_owner(snapshot: &Snapshot, config: &str) -> Option<Arc<ModInfo>> {
    let has = |m: &ModInfo| m.mixin_configs.iter().any(|c| c == config);
    if let Some(owner) = snapshot.enabled_mods().find(|m| has(m) || m.nested.iter().any(has)) {
        return Some(owner.clone());
    }
    // A config a mod registers from code isn't in its fabric.mod.json - Mixin then says "from mod (unknown)" and the
    // stack only shows the mod whose class was being loaded ("essentialpatcher.mixins.json" broke Sodium's pre-launch).
    let plain = |s: &str| s.chars().filter(|c| c.is_ascii_alphanumeric()).collect::<String>().to_ascii_lowercase();
    let stem = plain(config.split('.').next().unwrap_or(""));
    if stem.len() < 4 {
        return None;
    }
    snapshot.enabled_mods().find(|m| m.id.as_deref().is_some_and(|id| plain(id) == stem) && !managed_id(m.id.as_deref())).cloned()
}

/// The first mod frame of the deepest "Caused by" block, then of the outer exception.
fn stack_culprit(text: &str, by_package: &HashMap<String, Arc<ModInfo>>, snapshot: &Snapshot) -> Option<Arc<ModInfo>> {
    let blocks = text.rfind("Caused by:").map(|at| &text[at..]).into_iter().chain([text]);
    for block in blocks {
        for frame in re!(FRAME).captures_iter(block).take(40) {
            let class = group(&frame, 1);
            if let Some(handler) = re!(MIXIN_HANDLER).captures(group(&frame, 2)) {
                if let Some(injected) = snapshot.enabled_by_id(group(&handler, 1)).filter(|m| !managed_id(m.id.as_deref())) {
                    return Some(injected.clone());
                }
            }
            if platform(class) {
                continue;
            }
            if let Some(m) = owner(by_package, class) {
                return Some(m);
            }
        }
    }
    None
}

/// Fabric API modules sit between every mod and the game, they're never the cause by themselves.
fn managed_id(id: Option<&str>) -> bool {
    id.is_none_or(|id| id == "fabric-api" || id.starts_with("fabric-") || id == "fabricloader" || id == "mixinextras")
}

fn resource_reload(text: &str) -> bool {
    text.contains("Reloading ResourceManager") && errors_only(text).contains("Exception")
        || text.contains("Caught error loading resourcepacks")
        || text.contains("Error loading resource pack")
        || text.contains("Pack declares support for version newer than")
}

fn is_velo(m: &ModInfo) -> bool {
    matches!(m.id.as_deref(), Some("velo-client" | "velo-addons"))
}

fn update(m: &ModInfo, or_else_disable: bool) -> Fix {
    let name = m.display_name();
    Fix::new(
        format!("Update {name}"),
        Some("Gets the newest version (turns it off if there's none for this Minecraft version)"),
        vec![Action::Update { file: m.file.clone(), name: name.clone(), mod_id: m.id.clone(), or_else_disable, requirement: None }],
    )
}

#!/usr/bin/env python3
"""Writes the synthetic corpus for gate/doctor/run.py: profiles with made-up mod jars and crash texts that walk every
rule, branch and fix of the Java doctor package. Usage: fixtures.py <output dir>"""
import hashlib
import io
import json
import sys
import zipfile
from pathlib import Path

OUT = Path(sys.argv[1])
ROOT = "home/.velo-client-dev"
INSTANCE = ROOT + "/instances/i1"


def zip_bytes(entries):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        for name, data in entries:
            z.writestr(zipfile.ZipInfo(name, (2024, 1, 1, 0, 0, 0)), data)
    return buffer.getvalue()


def mod(mod_id, version="1.0.0", *, packages=(), nested=(), raw=None, **extra):
    """A Fabric jar. extra: fabric.mod.json members (name, depends, breaks, conflicts, provides, mixins, environment)."""
    meta = {"schemaVersion": 1}
    if mod_id is not None:
        meta["id"] = mod_id
    if version is not None:
        meta["version"] = version
    meta.update(extra)
    entries = []
    if nested:
        meta["jars"] = [{"file": f"META-INF/jars/n{i}.jar"} for i in range(len(nested))]
        entries += [(f"META-INF/jars/n{i}.jar", n) for i, n in enumerate(nested)]
    entries.append(("fabric.mod.json", raw if raw is not None else json.dumps(meta)))
    entries += [(p.replace(".", "/") + "/Main.class", b"x") for p in packages]
    return zip_bytes(entries)


FORGE = zip_bytes([("META-INF/mods.toml", "x")])
NEOFORGE = zip_bytes([("META-INF/neoforge.mods.toml", "x"), ("META-INF/mods.toml", "x")])
QUILT = zip_bytes([("quilt.mod.json", "{}")])
NOMETA = zip_bytes([("assets/readme.txt", "x")])
EMPTY = zip_bytes([])
NOTJAR = b"this is not a zip file at all" * 3


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data if isinstance(data, bytes) else data.encode())


def case(name, *, mc="26.2", mods=None, steps=None, files=None, instance=None, options=None, ram=None, texts=None,
         modrinth=None, rules=None, memory=None, machine=None, units=None, settings=None):
    d = OUT / name
    spec = {"instance": "i1", "steps": steps or [{"op": "check"}]}
    if units is not None:
        spec = {"instance": "i1", "units": units}
    if machine:
        spec["machine"] = machine
    meta = {"id": "i1", "name": "Test", "mcVersion": mc, "createdAtEpochMillis": 1}
    if ram is not None:
        meta["ramMaxMb"] = ram
    meta.update(instance or {})
    write(d / INSTANCE / "instance.json", json.dumps(meta))
    for sub in ("mods", "resourcepacks", "shaderpacks", "schematics", "config/worldedit/schematics", "logs"):
        (d / INSTANCE / sub).mkdir(parents=True, exist_ok=True)
    for sub in ("config", "profiles", "capes", "logs"):
        (d / ROOT / sub).mkdir(parents=True, exist_ok=True)
    (d / "home/.velo-client").mkdir(parents=True, exist_ok=True)
    write(d / ROOT / "config/network.json", json.dumps({"serverUrl": ""}))
    write(d / ROOT / "cache/doctor-rules.json", json.dumps(rules or []))
    if settings is not None:
        write(d / ROOT / "config/launcher-settings.json", json.dumps(settings))
    for file, data in (mods or {}).items():
        write(d / INSTANCE / "mods" / file, data)
    if options is not None:
        write(d / INSTANCE / "options.txt", options)
    for file, data in (files or {}).items():
        path = d / file if file.startswith("home/") else d / INSTANCE / file
        write(path, data)
    if memory is not None:
        write(d / INSTANCE / "doctor.json", json.dumps(memory, indent=2))
    for file, data in (texts or {}).items():
        write(d / file, data)
    if modrinth is not None:
        write(d / "modrinth.json", json.dumps(modrinth))
    write(d / "case.json", json.dumps(spec, indent=1))


VULKAN = 'preferredGraphicsBackend:"vulkan"\n'
OPENGL = 'preferredGraphicsBackend:"opengl"\n'
CHECK = [{"op": "check"}]


def crashed(crash=True, log=False, exit_code=1, then=()):
    step = {"op": "afterCrash", "exit": exit_code}
    if crash:
        step["crash"] = "crash.txt"
    if log:
        step["log"] = "log.txt"
    return [step, *then]


FIXALL = [{"op": "planAll"}, {"op": "applyAll"}, {"op": "check"}, {"op": "report"}]


def report_text(description, exception, frames=(), caused=(), tail=""):
    out = ["---- Minecraft Crash Report ----", "// Everything is fine.", "", "Time: 2026-11-30 12:00:00",
           f"Description: {description}", "", exception]
    out += [f"\tat {f}" for f in frames]
    for cause, cause_frames in caused:
        out.append(f"Caused by: {cause}")
        out += [f"\tat {f}" for f in cause_frames]
    out += ["", "", "A detailed walkthrough of the error, its code path and all known details is as follows:",
            "---------------------------------------------------------------------------------------", tail]
    return "\n".join(out) + "\n"


def log_lines(*lines):
    return "\n".join(lines) + "\n"


# ------------------------------------------------------------------ Rules

case("rules_broken_jars", mods={
    "notjar.jar": NOTJAR, "empty.jar": EMPTY, "forge.jar": FORGE, "neo.jar": NEOFORGE, "quilt.jar": QUILT,
    "nometa.jar": NOMETA, "badjson.jar": mod("x", raw="{ nope"), "arrayjson.jar": mod("x", raw="[1]"),
    "off-forge.jar.disabled": FORGE, "notes.txt": b"x", "ok.jar": mod("ok"),
}, steps=CHECK + FIXALL)

case("rules_duplicates", mods={
    "alpha-1.jar": mod("alpha", "0.5.0", name="Alpha"), "alpha-2.jar": mod("alpha", "0.6.0+mc1.21", name="Alpha"),
    "alpha-3.jar": mod("alpha", None, name="Alpha"), "alpha-0.jar": mod("alpha", "0.6.0-beta.2", name="Alpha"),
    "same-a.jar": mod("same", "1.0"), "same-b.jar": mod("same", "1.0"),
    "fabric-api-1.jar": mod("fabric-api", "1"), "fabric-api-2.jar": mod("fabric-api", "2"),
}, steps=CHECK + FIXALL)

case("rules_dependencies", mods={
    "wrongmc.jar": mod("wrongmc", name="Wrong MC", depends={"minecraft": ">=1.21 <1.22"}),
    "wrongmc2.jar": mod("wrongmc2", depends={"minecraft": ["1.20.x", "~1.21.1"]}),
    "java.jar": mod("javamod", depends={"java": ">=26"}), "javanum.jar": mod("javanum", depends={"java": 26}),
    "javaarr.jar": mod("javaarr", depends={"java": [26, 27]}), "javaok.jar": mod("javaok", depends={"java": 25}),
    "loader.jar": mod("loadermod", depends={"fabricloader": ">=0.20.0"}),
    "loader2.jar": mod("loadermod2", depends={"fabric-loader": "^1.0"}),
    "lib.jar": mod("somelib", "1.2.3", name="Some Lib"),
    "needsnew.jar": mod("needsnew", name="Needs New", depends={"somelib": ">=2.0.0", "fabric-api": ">=9999", "fabric-renderer-v1": "*"}),
    "needsexact.jar": mod("needsexact", depends={"somelib": "~1.3"}),
    "needsprov.jar": mod("needsprov", depends={"providedid": ">=3"}),
    "prov.jar": mod("prov", "1.0", provides=["providedid"]),
    "needsoff.jar": mod("needsoff", depends={"offlib": "*"}), "offlib.jar.disabled": mod("offlib", name="Off Lib"),
    "needsnested.jar": mod("needsnested", depends={"innerid": ">=1"}),
    "needsoffnested.jar": mod("needsoffnested", depends={"hidden": "*"}),
    "outer.jar": mod("outer", "2.0", nested=[mod("innerid", "0.5")]),
    "outeroff.jar.disabled": mod("outeroff", name="Outer Off", nested=[mod("hidden")]),
    "missing.jar": mod("missing", name="Missing Deps", depends={
        "cloth-config": ">=15", "yet_another_config_lib_v3": ["3.x"], "mod-menu-api": "*", "jei": "", "a_b-c_ui": [">=1", "<0.5"],
        "architectury": ">=13.0.0 <14", "geckolib": {"odd": 1}}),
    "server.jar": mod("serveronly", environment="server"),
    "needsmixin.jar": mod("needsmixin", depends={"mixinextras": ">=0.6"}),
    "kotlin.jar": mod("needskotlin", depends={"fabric-language-kotlin": ">=1.0"}),
}, steps=CHECK + FIXALL)

case("rules_many_deps_order", mods={
    "many.jar": mod("many", name="Many", depends={f"dep-{w}": "*" for w in
        "zeta alpha mid omega kappa beta gamma delta epsilon eta theta iota lambda mu nu xi omicron pi rho sigma tau upsilon phi chi psi aa bb cc".split()},
        breaks={f"other{i}": "*" for i in range(20)}),
    **{f"other{i}.jar": mod(f"other{i}", name=f"Other {i}") for i in range(20)},
}, steps=CHECK + [{"op": "planAll"}])

case("rules_breaks_conflicts", mods={
    "a.jar": mod("a", "1.0", name="Mod A", breaks={"b": "*"}), "b.jar": mod("b", "2.6.22", name="Mod B"),
    "c.jar": mod("c", name="Mod C", breaks={"d": "<2.6.23"}), "d.jar": mod("d", "2.6.22", name="Mod D"),
    "e.jar": mod("e", name="Mod E", conflicts={"f": "<=3.0"}), "f.jar": mod("f", "3.0", name="Mod F"),
    "g.jar": mod("g", name="Mod G", conflicts={"h": ["*"]}), "h.jar": mod("h", "1.0", name="Mod H"),
    "i.jar": mod("i", name="Mod I", breaks={"j": [">=1 <2", ">=5"]}), "j.jar": mod("j", "5.1", name="Mod J"),
    "k.jar": mod("k", name="Mod K", breaks={"l": ["<4"]}), "l.jar": mod("l", "3.9", name="Mod L"),
    "u1.jar": mod("u1", depends={"b": "*"}), "u2.jar": mod("u2", depends={"b": "*"}), "u3.jar": mod("u3", depends={"j": "*", "a": "*"}),
    "self.jar": mod("selfy", breaks={"selfy": "*", "absent": "*", "minecraft": "*"}),
}, steps=CHECK + FIXALL)

case("rules_foreign_builtin_capes", mods={
    "feather1.jar": mod("fx", name="FX", packages=["net.digitalingot.thing"]),
    "lunar1.jar": mod("lx", packages=["com.moonsworth.lunar.x"]), "lunar2.jar": mod("lx2", packages=["gg.lunarclient.api"]),
    "badlion.jar": mod("bx", packages=["net.badlion.client"]), "featherid.jar": mod("Feather-extras"),
    "feather.jar": mod("feather"), "zoomify.jar": mod("zoomify", name="Zoomify"), "xaero.jar": mod("xaerominimap", name="Xaero's Minimap"),
    "slugcase.jar": mod("JourneyMap"), "title.jar": mod("something", name="Cool Motion Blur Mod"),
    "flash.jar": mod("flashback", name="Flashback"), "cosmetica.jar": mod("cosmetica", name="Cosmetica"),
    "capes.jar": mod("capes", name="Capes"), "mcc.jar": mod("minecraftcapes", name="MinecraftCapes"),
    "cp.jar": mod("cloaksplus", name="Cloaks+"), "velo.jar": mod("velo-client", name="Velo Client", depends={"nothing": "*"}),
    "managed.jar": mod("fabric-screen-api-v1", depends={"nothing": "*"}),
    "noid.jar": mod(None, name="No Id Mod", depends={"nothing": "*"}),
    "optifabric.jar": mod("optifabric", name="OptiFabric"), "sodium.jar": mod("sodium", name="Sodium"),
    "iris.jar": mod("iris", name="Iris"), "canvas.jar": mod("canvas", name="Canvas Renderer"),
}, steps=CHECK + FIXALL, options=OPENGL)

for label, properties in (("equals", "enableShaders=true\nshaderPack=cool.zip\n"),
                          ("spaces", "  # c\n enableShaders = true\r\n shaderPack : cool pack.zip\r\n"),
                          ("continued", "enableShaders true\nshaderPack=co\\\n   ol.zip\n"),
                          ("off", "enableShaders=false\nshaderPack=cool.zip\n"), ("blank", "enableShaders=true\nshaderPack=   \n"),
                          ("badescape", "enableShaders=true\nshaderPack=\\uzzzz\n")):
    case(f"rules_iris_vulkan_{label}", mods={"iris.jar": mod("iris", name="Iris")}, options=VULKAN,
         files={"config/iris.properties": properties}, steps=CHECK + FIXALL)
case("rules_iris_vulkan_noprops", mods={"iris.jar": mod("iris", name="Iris")}, options=VULKAN)
case("rules_iris_default_api", mods={"iris.jar": mod("iris", name="Iris")}, options='preferredGraphicsBackend:"default"\n')
case("rules_shaders_no_iris", files={"shaderpacks/cool.zip": b"x", "shaderpacks/readme.txt": b"x"}, steps=CHECK + [{"op": "planAll"}])
case("rules_shaders_no_iris_old", mc="1.21.1", files={"shaderpacks/folder/a": b"x"})
case("rules_shaders_oculus", mods={"oculus.jar": mod("oculus")}, files={"shaderpacks/cool.zip": b"x"})
case("rules_shaders_disabled_only", files={"shaderpacks/cool.zip.disabled": b"x"})

for choice in (None, "default", "vulkan", "opengl"):
    case(f"rules_12111_{choice}", mc="1.21.11", mods={"iris.jar": mod("iris", name="Iris")},
         files={} if choice is None else {"graphics-api.txt": choice}, options=VULKAN)
    case(f"rules_12111_noiris_{choice}", mc="1.21.11", mods={"a.jar": mod("a")},
         files={} if choice is None else {"graphics-api.txt": choice},
         texts={"crash.txt": report_text("Boom", "java.lang.RuntimeException: VK_ERROR_DEVICE_LOST", ["a.B.c(B.java:1)"])},
         steps=CHECK + crashed(exit_code=-1))

pack_ok = zip_bytes([("pack.mcmeta", '{"pack":{"pack_format":1}}')])
case("rules_packs", files={
    "resourcepacks/good.zip": pack_ok, "resourcepacks/nometa.zip": zip_bytes([("a.txt", "x")]),
    "resourcepacks/nopack.zip": zip_bytes([("pack.mcmeta", '{"other":1}')]),
    "resourcepacks/badjson.zip": zip_bytes([("pack.mcmeta", "{{{")]),
    "resourcepacks/comment.zip": zip_bytes([("pack.mcmeta", '﻿// c\n{"pack":{}}')]),
    "resourcepacks/garbage.zip": NOTJAR, "resourcepacks/§aColour§r pack.zip": NOTJAR,
    "resourcepacks/off.zip.disabled": NOTJAR, "resourcepacks/folder/pack.mcmeta": "{}",
    "resourcepacks/emptyfolder/x.txt": b"x", "resourcepacks/other.rar": b"x",
}, steps=CHECK + FIXALL)

case("rules_memory_low", ram=1024, mods={f"m{i}.jar": mod(f"m{i}") for i in range(31)}, steps=CHECK + FIXALL)
case("rules_memory_high", ram=20000, steps=CHECK + FIXALL)
case("rules_memory_legacy_default", instance={"ramMaxMb": 4096, "ramMinMb": 4096}, machine={"total_mb": 4096})
case("rules_memory_high_small", ram=7000, machine={"total_mb": 8192}, steps=CHECK + FIXALL)

loader_jar = mod("fabricloader", "0.19.5", nested=[mod("mixinextras", "0.5.0")])
LOADER_PATH = "home/.velo-client/gamedata/libraries/net/fabricmc/fabric-loader/{0}/fabric-loader-{0}.jar"
case("rules_loader_jar", mods={"n.jar": mod("needsmixin", name="Needs Mixin", depends={"mixinextras": ">=0.6"}),
                               "me.jar": mod("mixinextras", "0.4.0")},
     files={LOADER_PATH.format("0.19.5"): loader_jar}, steps=CHECK + FIXALL)
case("rules_loader_jar_broken", mods={"n.jar": mod("needsmixin", depends={"mixinextras": ">=0.6"})},
     files={LOADER_PATH.format("0.19.5"): NOTJAR})
case("rules_loader_custom", mods={"n.jar": mod("needsloader", depends={"fabricloader": ">=0.19.9"})},
     files={"fabric-loader.txt": " 0.19.7\n"})
case("rules_loader_custom_invalid", mods={"n.jar": mod("needsloader", depends={"fabricloader": ">=0.19.9"})},
     files={"fabric-loader.txt": "0.18.0"})
for version in ("1.8.9", "1.9.4", "1.21.1", "1.21.10", "26.1", "26.3", "1.0"):
    case(f"rules_version_{version.replace('.', '_')}", mc=version,
         mods={"w.jar": mod("w", depends={"minecraft": "~26.2", "java": "<22"}), "iris.jar": mod("iris")}, options=VULKAN)

# ------------------------------------------------------------------ CrashAnalyzer

STD = {
    "sodium.jar": mod("sodium", "0.6.0+mc26.2", name="Sodium", packages=["net.caffeinemc.mods.sodium"], mixins=["sodium-common.mixins.json", {"config": "sodium.fabric.mixins.json"}]),
    "voicechat.jar": mod("voicechat", "2.6.0", name="Simple Voice Chat", packages=["de.maxhenkel.voicechat"], mixins=["voicechat.mixins.json"]),
    "shine.jar": mod("shine", name="Shine", packages=["com.example.shine"], nested=[mod("shinecore", mixins=["shinecore.mixins.json"])]),
    "yacl.jar": mod("yet_another_config_lib_v3", "3.6.0", name="YACL", packages=["dev.isxander.yacl3"]),
    "velo.jar": mod("velo-client", "1.6.1", name="Velo Client", packages=["net.veloclient.velo"]),
    "off.jar.disabled": mod("modmenu", name="Mod Menu", packages=["com.terraformersmc.modmenu"]),
    "iris.jar": mod("iris", "1.8.0", name="Iris", packages=["net.irisshaders.iris"]),
}


def crash_case(name, crash=None, log=None, mods=STD, then=(), exit_code=1, crlf=True, **kw):
    texts = {}
    if crash is not None:
        texts["crash.txt"] = crash
    if log is not None:
        texts["log.txt"] = log
    steps = crashed(crash is not None, log is not None, exit_code, then)
    case(name, mods=mods, texts=texts, steps=steps, **kw)
    if crlf:
        case(name + "_crlf", mods=mods, texts={k: v.replace("\n", "\r\n") for k, v in texts.items()}, steps=steps, **kw)


APPLY = [{"op": "planAll"}, {"op": "report"}]

fabric = log_lines(
    "[12:00:00] [main/ERROR]: Incompatible mods found!",
    "net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!",
    "A potential solution has been determined, this may resolve your problem:",
    "\t - Install mod-menu, version 1.0 or later.",
    "More details:",
    "\t - Mod 'Needs Lib' (needslib) 1.0 requires any version of mod 'Cloth Config' (cloth-config), which is missing!",
    "\t - Mod 'Needs Lib' (needslib) 1.0 requires version 15.0 or later of cloth-config2, which is missing!",
    "\t - Mod 'Needs Off' (needsoff) 2.0 requires any version between 0.29.5- (inclusive) and 0.30.0- (exclusive) of mod 'Mod Menu' (modmenu), which is missing!",
    "\t - Mod 'Needs MC' (needsmc) 2.0 requires version 1.21.4 of minecraft, which is missing!",
    "\t - Mod 'Needs Java' (needsjava) 2.0 requires version 99 or later of java, which is missing!",
    "\t - Mod 'Needs Lib' (needslib) 1.0 requires version 1.0 of cloth-config, which is missing!",
    "\t - Mod 'Ghost' (ghost) 1.0 requires version 2.1.0 of mod some_ui-lib, which is missing!",
    "\t - Mod 'Needs MC' (needsmc) 2.0 requires version 1.21.4 of 'Minecraft' (minecraft), but only the wrong version is present: 26.2!",
    "\t - Mod 'Needs Loader' (needsloader) 1.0 requires version 0.19.9 or later of mod 'Fabric Loader' (fabricloader), but only the wrong version is present: 0.19.5!",
    "\t - Mod 'Needs Java' (needsjava) 2.0 requires version 21 of 'OpenJDK 64-Bit Server VM' (java), but only the wrong version is present: 25!",
    "\t - Mod 'Needs Java2' (needsjava2) 2.0 requires any java of 'OpenJDK' (java), but only the wrong version is present: 25!",
    "\t - Mod 'Reese's Sodium Options' (reeses-sodium-options) 2.0 requires version 0.9.3-beta.3+mc26.2 of mod 'Sodium' (sodium), but only the wrong version is present: 0.6.0+mc26.2!",
    "\t - Mod 'Shine' (shine) 1.0 requires any version between 2.0 (inclusive) and 3.0 (exclusive) of mod 'Gone' (gone), but only the wrong version is present: 4.0!",
    "\t - Mod 'Shine' (shine) 1.0 is incompatible with any version of mod 'Sodium' (sodium), yet a conflicting version is present: /mods/sodium.jar!",
    "\t - Mod 'Sodium' (sodium) 0.6.0+mc26.2 is incompatible with version 1.8.0 or earlier of mod 'Iris' (iris), yet a conflicting version is present: x!",
    "\t - Replace mod 'Sodium' (sodium) 0.6.0+mc26.2 with any version that is compatible with:",
    "\t - Mod 'Velo Client' (velo-client) 1.6.1 is incompatible with any version of mod 'Iris' (iris), yet a conflicting version is present: x!",
    "\t - Mod 'Absent' (absent) 1.0 is incompatible with any version of mod 'Nothing' (nothing), yet a conflicting version is present: x!",
)
FABRIC_MODS = dict(STD, **{
    "needslib.jar": mod("needslib", name="Needs Lib"), "needsoff.jar": mod("needsoff", name="Needs Off"),
    "needsmc.jar": mod("needsmc", name="Needs MC"), "needsloader.jar": mod("needsloader", name="Needs Loader"),
    "needsjava.jar": mod("needsjava", name="Needs Java"), "reeses.jar": mod("reeses-sodium-options", name="Reese's Sodium Options"),
    "u.jar": mod("user-of-iris", depends={"iris": "*"}),
})
crash_case("crash_fabric_resolution", log=fabric, mods=FABRIC_MODS, then=APPLY)
case("crash_fabric_resolution_static_too", mods={"c.jar": mod("needsoff", name="Needs Off", depends={"modmenu": "*"}),
                                                 "off.jar.disabled": mod("modmenu", name="Mod Menu")},
     texts={"log.txt": fabric}, steps=crashed(False, True, then=FIXALL))

for label, line in (("reserve", "Error: Could not reserve enough space for 20971520KB object heap"),
                    ("maxheap", "Invalid maximum heap size: -Xmx99g"), ("initial", "Invalid initial heap size: -Xms99g"),
                    ("exceeds", "The specified size exceeds the maximum representable size.")):
    crash_case(f"crash_heap_{label}", log=line + "\nError: Could not create the Java Virtual Machine.\n", ram=12000, then=APPLY, crlf=False)
crash_case("crash_heap_auto", log="Invalid maximum heap size: -Xmx99g\n", then=APPLY, crlf=False)
crash_case("crash_heap_lowfree", log="Invalid maximum heap size\n", ram=3000, machine={"total_mb": 4096, "available_mb": 900}, crlf=False)
crash_case("crash_heap_nofree", log="Invalid maximum heap size\n", ram=64000, machine={"available_mb": 0}, crlf=False)

for namespace in ("named", "intermediary"):
    for mod_id in ("shine", "unknownmod"):
        crash_case(f"crash_tweaker_{namespace}_{mod_id}", log=log_lines(
            "[12:00:00] [main/ERROR]: Minecraft has crashed!",
            f"java.lang.RuntimeException: Failed to read classTweaker file from mod {mod_id}",
            "\tat net.fabricmc.loader.impl.game.GameProvider.load(GameProvider.java:1)",
            f"Caused by: net.fabricmc.classtweaker.api.ClassTweakerFormatException: Namespace ({namespace}) does not match current runtime namespace (official)"),
            then=APPLY, crlf=False)

crash_case("crash_rrls", crash=report_text("Rendering", "java.lang.IllegalStateException: Pipeline is not valid", ["org.dimdev.rrls.Thing.run(Thing.java:1)"]),
           mods=dict(STD, **{"rrls.jar": mod("rrls", name="Remove Reloading Screen")}), options=VULKAN, then=APPLY)
crash_case("crash_rrls_gl", log="java.lang.IllegalStateException: Pipeline is not valid rrls\n", options=OPENGL,
           mods={"rrls.jar": mod("rrls", name="Remove Reloading Screen")}, crlf=False)

oom = report_text("Ticking entity", "java.lang.OutOfMemoryError: Java heap space", ["de.maxhenkel.voicechat.A.b(A.java:2)"])
crash_case("crash_oom", crash=oom, ram=3000, then=FIXALL)
crash_case("crash_oom_auto", crash=oom, then=APPLY)
crash_case("crash_oom_auto_old", crash=oom, mc="1.21.1", mods={f"m{i}.jar": mod(f"m{i}") for i in range(60)},
           options="renderDistance:32\n", files={"shaderpacks/a.zip": b"x"}, crlf=False)
crash_case("crash_oom_max", crash=oom, ram=15000, crlf=False)
crash_case("crash_oom_zgc", crash=oom, log="[12:00] [main/INFO]: JVM flags -XX:+UseZGC\n", ram=3000, crlf=False)
crash_case("crash_oom_zgc_text", crash=oom + "Z Garbage Collector\n", ram=3000, then=[{"op": "planAll"}, {"op": "applyAll"}],
           settings={"gc": "ZGC", "fixedMemoryMb": 3333, "memoryMode": "FIXED"}, crlf=False)
hs = ("#\n# There is insufficient memory for the Java Runtime Environment to continue.\n"
      "# Native memory allocation (mmap) failed to map 1048576 bytes.\njvm_args: -XX:+UseZGC\n")
crash_case("crash_native_oom", crash=hs, ram=3000, then=APPLY)
crash_case("crash_native_oom_malloc", crash="# A fatal error has been detected by the Java Runtime Environment:\n#\n# Native memory allocation (malloc) failed\n", crlf=False)
crash_case("crash_native_oom_marker", crash="# A fatal error has been detected by the Java Runtime Environment:\n#  Out of Memory Error (os_linux.cpp:1)\n", crlf=False)


def hs_err(library, extra=""):
    return ("#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n#  EXCEPTION_ACCESS_VIOLATION (0xc0000005)\n#\n"
            "# JRE version: OpenJDK\n# Problematic frame:\n"
            f"# C  [{library}+0x1234]\n#\n# No core dump\n{extra}")


for lib in ("nvoglv64.dll", "atio6axx.dll", "ig9icd64.dll", "libGL.so.1", "radeonsi_dri.so", "vulkan-1.dll", "jvm.dll", "OpenAL32.dll"):
    for api, label in ((VULKAN, "vk"), (OPENGL, "gl")):
        crash_case(f"crash_native_{lib.split('.')[0]}_{label}", crash=hs_err(lib), options=api, then=APPLY, crlf=lib == "nvoglv64.dll")
crash_case("crash_native_no_vulkan", crash=hs_err("ig7icd64.dll"), log="Failed to locate library: vulkan-1.dll\n", options=OPENGL, crlf=False)
crash_case("crash_native_noframe", crash="# A fatal error has been detected by the Java Runtime Environment:\n#\n", crlf=False)

mixinextras = report_text("Initializing game", "java.lang.ClassCastException: class x cannot be cast",
                          ["com.llamalad7.mixinextras.sugar.impl.SugarApplicator.apply(SugarApplicator.java:1)"])
crash_case("crash_mixinextras_loader", crash=mixinextras, log="[12:00:00] [main/INFO]: Loading Minecraft 26.2 with Fabric Loader 0.19.3\n", then=APPLY)
crash_case("crash_mixinextras_new_loader", crash=mixinextras, log="Loading Minecraft with Fabric Loader 0.19.5\n", crlf=False)
crash_case("crash_mixinextras_loader_text", crash=mixinextras + "-- with Fabric Loader 0.18.4 --\n", then=[{"op": "planAll"}, {"op": "applyAll"}], crlf=False)
crash_case("crash_mixinextras_profile_loader", crash=mixinextras, files={"fabric-loader.txt": "0.19.3"}, crlf=False)

crash_case("crash_class_version", crash=report_text("Initializing game",
           "java.lang.UnsupportedClassVersionError: com/example/shine/Main has been compiled by a more recent version of the Java Runtime (class file version 70.0), this version only recognizes class file versions up to 69.0",
           ["java.base/java.lang.ClassLoader.defineClass1(Native Method)"]), then=APPLY)
crash_case("crash_class_version_unknown", log="x/y/Z has been compiled by a more recent version of the Java Runtime (class file version 66.0)\n", crlf=False)

vk = report_text("Rendering", "java.lang.RuntimeException: vkCreateGraphicsPipelines failed", ["a.B.c(B.java:1)"])
for label, text in (("create", vk), ("error", vk.replace("vkCreateGraphicsPipelines failed", "VK_ERROR_OUT_OF_DEVICE_MEMORY")),
                    ("lost", vk.replace("vkCreateGraphicsPipelines failed", "vulkan device lost")),
                    ("init", vk.replace("vkCreateGraphicsPipelines failed", "Vulkan initialisation failed")),
                    ("own", vk.replace("a.B.c(B.java:1)", "net.veloclient.velo.vk.core.Swapchain.present(Swapchain.java:1)")),
                    ("ownmsg", vk.replace("vkCreateGraphicsPipelines failed", "Vulkan submit frame failed: -4")),
                    ("nocontext", "Rendering with Velo's Vulkan renderer\nFATAL ERROR in native method: No context is current\n")):
    crash_case(f"crash_vulkan_{label}", crash=text, options=VULKAN, then=APPLY, crlf=label == "create")
    crash_case(f"crash_vulkan_{label}_gl", crash=text, options=OPENGL, crlf=False)
for label, line in (("glfw", "GLFW error 65542: WGL: The driver does not appear to support OpenGL"), ("pixel", "Couldn't set pixel format"),
                    ("version", "OpenGL 3.2 is not supported"), ("65543", "glfw ERROR 65543: x")):
    for api, tag in ((OPENGL, "gl"), (VULKAN, "vk")):
        crash_case(f"crash_opengl_{label}_{tag}", crash=report_text("Initializing", f"java.lang.IllegalStateException: {line}", []), options=api, then=APPLY, crlf=False)

crash_case("crash_missing_class_off", crash=report_text("Init", "java.lang.NoClassDefFoundError: com/terraformersmc/modmenu/api/ModMenuApi", ["a.B.c(B.java:1)"]), then=APPLY)
for i, package in enumerate(("me/shedaniel/clothconfig2", "me/shedaniel/clothconfig", "me/shedaniel/autoconfig", "dev/isxander/yacl",
                             "dev/architectury", "software/bernie/geckolib", "eu/midnightdust/lib", "fuzs/forgeconfigapiport",
                             "net/fabricmc/language/kotlin", "kotlin", "com/llamalad7/mixinextras", "me/jellysquid/mods/sodium",
                             "net/caffeinemc/mods/sodium", "net/irisshaders/iris", "dev/emi/emi", "mezz/jei", "com/mrcrayfish/framework",
                             "team/reborn/energy", "com/terraformersmc/modmenu", "org/unknown/thing")):
    crash_case(f"crash_missing_lib_{i}", crash=report_text("Init", "java.lang.RuntimeException: x", ["a.B.c(B.java:1)"],
               [(f"java.lang.ClassNotFoundException: {package.replace('/', '.')}.api.Thing", ["a.B.d(B.java:2)"])]),
               mods={"a.jar": mod("a")}, crlf=i == 0)
crash_case("crash_missing_deepest", log=log_lines("java.lang.NoClassDefFoundError: me/shedaniel/clothconfig2/api/A",
           "Caused by: java.lang.ClassNotFoundException: dev.architectury.B"), mods={}, then=[{"op": "planAll"}], crlf=False)

crash_case("crash_mixin_config", crash=report_text("Init", "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered", [],
           [("org.spongepowered.asm.mixin.injection.throwables.InvalidInjectionException: Critical injection failure in sodium.fabric.mixins.json:Foo", [])]), then=APPLY)
crash_case("crash_mixin_config_nested", log="[12:00:00] [main/ERROR]: Mixin apply failed shinecore.mixins.json:Foo\njava.lang.Error: x\n", crlf=False)
crash_case("crash_entrypoint", crash=report_text("Init", "java.lang.RuntimeException: Could not execute entrypoint stage 'main' due to errors, provided by 'voicechat'!", ["a.B.c(B.java:1)"]), then=APPLY)
crash_case("crash_entrypoint_unknown_first", log="x entrypoint stage 'client' due to errors, provided by 'ghost'\nentrypoint stage 'client' due to errors, provided by 'shine'\n", crlf=False)
for i, line in enumerate(("Mixin apply for mod shine failed shine.json", "something from mod voicechat -> x", "FROM MOD Sodium failed",
                          "Mixin apply for mod ghost failed, from mod shine")):
    crash_case(f"crash_mixin_mod_{i}", crash=report_text("Init", f"java.lang.RuntimeException: {line}", []), crlf=False)
crash_case("crash_apply_failed_log", crash=report_text("Unexpected error", 'java.lang.NullPointerException: Cannot invoke "net.minecraft.class_746.method()" because "this.player" is null',
           ["net.minecraft.client.Minecraft.tick(Minecraft.java:100)"]),
           log="[12:00:00] [Render thread/WARN]: Mixin [shine.mixins.json:sodium.SomeMixin from mod shine] from phase [DEFAULT] in config [x] FAILED during APPLY\n", then=APPLY)
crash_case("crash_apply_failed_velo", crash=report_text("x", "java.lang.NullPointerException: y", ["net.veloclient.velo.A.b(A.java:1)"]),
           log="Mixin [a.mixins.json:B from mod velo-client] FAILED during APPLY\nMixin [shine.mixins.json:B from mod shine] FAILED during APPLY\n", crlf=False)
crash_case("crash_apply_failed_only_log", log="Mixin [shine.mixins.json:B from mod shine] x FAILED during APPLY\n", crlf=False)

for handler in ("handler$zza000$sodium$onRender", "wrapOperation$bhl000$fabric-screen-api-v1$x", "modifyArgs$abc$voicechat$y",
                "modifyReturnValue$abc$shine$y", "redirect$abc$ghost$y", "localvar$abc$velo-client$y", "modify$abc$mixinextras$y"):
    crash_case(f"crash_handler_{handler.split('$')[0]}_{handler.split('$')[2]}", crash=report_text("Tick", "java.lang.NullPointerException: x",
               [f"net.minecraft.client.Minecraft.{handler}(Minecraft.java:1)", "de.maxhenkel.voicechat.A.b(A.java:2)"]), then=APPLY, crlf=False)
for prefix in ("", "knot//", "app//", "java.base/", "knot/net.x@1.0/", "TRANSFORMER/mod@1/"):
    crash_case(f"crash_frame_{prefix.replace('/', '_').replace('@', '_') or 'plain'}", crash=report_text("Tick", "java.lang.NullPointerException: x",
               ["java.base/java.util.Objects.requireNonNull(Objects.java:1)", "net.minecraft.A.b(A.java:1)",
                f"{prefix}com.example.shine.render.Thing$1.lambda$run$3(Thing.java:9)"]), then=APPLY, crlf=prefix == "knot//")
crash_case("crash_frame_caused_by_first", crash=report_text("Tick", "java.lang.RuntimeException: wrapper", ["de.maxhenkel.voicechat.A.b(A.java:2)"],
           [("java.lang.IllegalStateException: inner", ["knot//com.example.shine.Main.<init>(Main.java:1)"])]), then=FIXALL)
crash_case("crash_frame_after_40", crash=report_text("Tick", "java.lang.StackOverflowError", [f"net.minecraft.A.m{i}(A.java:1)" for i in range(45)] + ["com.example.shine.Main.x(M.java:1)"]), crlf=False)
crash_case("crash_velo", crash=report_text("Tick", "java.lang.NullPointerException: x", ["net.veloclient.velo.hud.Hud.render(Hud.java:1)"]), then=[{"op": "report"}])
crash_case("crash_oldmc", crash=report_text("Init", "java.lang.NoClassDefFoundError: net/minecraft/class_310", ["com.example.shine.Main.<clinit>(Main.java:1)"]), then=APPLY)
crash_case("crash_oldmc_method", crash=report_text("Init", "java.lang.NoSuchMethodError: 'void net.minecraft.class_310.method_1()'", ["com.example.shine.Main.a(Main.java:1)"]), crlf=False)
crash_case("crash_oldmc_on_121", crash=report_text("Init", "java.lang.NoClassDefFoundError: net/minecraft/class_310", ["com.example.shine.Main.<clinit>(Main.java:1)"]), mc="1.21.1", crlf=False)
crash_case("crash_inotify_override", crash=report_text("Init", "java.io.IOException: User limit of inotify instances reached or too many open files", ["com.example.shine.Main.watch(M.java:1)"]), then=APPLY)
crash_case("crash_noid_culprit", crash=report_text("x", "java.lang.Error: y", ["org.noid.mod.A.b(A.java:1)"]), mods={"noid.jar": mod(None, None, packages=["org.noid.mod"])}, then=APPLY, crlf=False)

shader = report_text("Rendering", "java.lang.RuntimeException: Shader compilation failed", ["net.irisshaders.iris.pipeline.A.b(A.java:1)"])
crash_case("crash_shader_vk", crash=shader, options=VULKAN, then=FIXALL)
crash_case("crash_shader_gl", crash=shader, options=OPENGL, then=FIXALL, files={"config/iris.properties": "shaderPack=a\nenableShaders=true\n"})
crash_case("crash_shader_noiris", crash=shader, mods={}, options=OPENGL, crlf=False)
crash_case("crash_shader_log", log="[12:00:00] [Render thread/ERROR]: net.irisshaders broke a Shader\n[12:00:01] [Render thread/WARN]: shader\n", options=VULKAN, crlf=False)
for i, message in enumerate(("Render pass had debug groups left open", "Close the existing render pass before creating a new one!")):
    crash_case(f"crash_renderpass_{i}", crash=report_text("Rendering", f"java.lang.IllegalStateException: {message}", ["com.example.shine.Main.a(Main.java:1)"]),
               options=VULKAN, files={"config/iris.properties": "enableShaders=true\nshaderPack=a\n"}, then=APPLY, crlf=False)
crash_case("crash_renderpass_off", crash=report_text("Rendering", "java.lang.IllegalStateException: Render pass had debug groups left open", []), options=VULKAN, crlf=False)

PACKS = {"resourcepacks/a.zip": pack_ok, "resourcepacks/b.zip": pack_ok, "resourcepacks/c.zip.disabled": pack_ok}
for i, text in enumerate(("Reloading ResourceManager: vanilla\njava.lang.Exception: x\n", "Caught error loading resourcepacks, removing all\n",
                          "Error loading resource pack\n", "Pack declares support for version newer than 64\n", "Reloading ResourceManager: only\n")):
    crash_case(f"crash_packs_{i}", log=text, files=PACKS, then=FIXALL, crlf=i == 0)
crash_case("crash_packs_none", log="Error loading resource pack\n", crlf=False)

crash_case("crash_narrator", crash=report_text("x", "java.lang.Error: Invalid memory access", ["com.mojang.text2speech.NarratorWindows.say(N.java:1)"]), then=FIXALL, options="narrator:2\nfov:0\n")
crash_case("crash_app_control", log="java.lang.UnsatisfiedLinkError: Failed to load library: C:\\x\\OpenAL32.dll (error code = 4551)\n", mods={})
crash_case("crash_app_control_noname", log="error code 4551\n", mods={}, crlf=False)
crash_case("crash_pipeline", log="java.lang.IllegalStateException: Pipeline is not valid (may contain invalid shaders?)\n", mods={}, options=VULKAN, then=FIXALL)
crash_case("crash_pipeline_compile", log="[12:00:00] [Render thread/ERROR]: Couldn't compile pipeline minecraft:x\n", mods={}, crlf=False)

LOOSE = {
    "me.jar": mod("mixinextras", "0.2.2", name="MixinExtras"), "fapi.jar": mod("fabric-api", name="Fabric API"),
    "mod1.jar": mod("fabric-rendering-v1", name="Rendering module"), "mod2.jar": mod("fabric-lifecycle-events-v1"),
    "base.jar": mod("fabric-api-base", name="API base"), "kotlin.jar": mod("fabric-language-kotlin"),
    "com_noxcrew_noxesium_api-2.7.6-0123456789abcdef.jar": mod("noxesium-api", name="Noxesium API"),
    "org_x-lib-1.0-ABCDEF0123456789.jar": mod("upperhex"), "a_b-1-012345678901234.jar": mod("short16", name="Short"),
}
crash_case("crash_loose_mixin", log="java.lang.RuntimeException: Mixin transformation of x failed\n", mods=LOOSE, then=FIXALL)
crash_case("crash_loose_classloading", log="java.lang.NoSuchMethodError: x.y()\n", mods=LOOSE, then=APPLY, crlf=False)
crash_case("crash_loose_no_fapi", log="mixin failed\n", mods={"mod1.jar": mod("fabric-rendering-v1", name="Rendering module")}, crlf=False)
crash_case("crash_loose_me_no_fapi", log="mixin failed\n", mods={"mod1.jar": mod("fabric-rendering-v1"), "me.jar": mod("mixinextras", name="MixinExtras")}, crlf=False)
crash_case("crash_loose_one", log="Mixin failed\n", mods={"me.jar": mod("mixinextras", name="MixinExtras")}, crlf=False)
crash_case("crash_loose_warn_only", log="[12:00:00] [main/WARN]: x\njava.lang.NoClassDefFoundError: a/B\n\tat a.B.c(B.java)\n", mods=LOOSE, crlf=False)

remap = "[12:00:00] [main/ERROR]: error remapping game jars\njava.util.zip.ZipException: zip END header not found in .fabric/remappedJars/x.tmp\n"
crash_case("crash_fabric_cache", log=remap, then=FIXALL, files={".fabric/remappedJars/a/b.jar": b"x", ".fabric/processedMods/c.jar": b"y"})
crash_case("crash_fabric_cache_zip", log="remappedJars\njava.util.zip.ZipException: x\n", crlf=False)
crash_case("crash_fabric_cache_knot", log="[12:00:00] [main/INFO]: error remapping game jars in remappedJars\n", crlf=False)
crash_case("crash_fabric_cache_denied", log="C:\\x\\.fabric\\remappedJars\njava.nio.file.AccessDeniedException: x\n", crlf=False)
crash_case("crash_essential", log="at gg.essential.loader.stage1.EssentialLoaderBase.load\njava.nio.file.NoSuchFileException: /x/essential/loader.jar\n",
           then=FIXALL, files={"essential/loader/stage1/x.jar": b"x"})
crash_case("crash_mod_gone", log="net.fabricmc.loader.impl.discovery.ModResolutionException: Mod discovery failed!\nCaused by: java.nio.file.NoSuchFileException: C:\\Users\\x\\mods\\cool-mod-1.0.jar\n", then=APPLY)
crash_case("crash_mod_gone_unix", log="ModResolutionException\njava.nio.file.NoSuchFileException: /home/x/mods/a b.jar\njava.nio.file.NoSuchFileException: /home/x/mods/ab.jar\n", crlf=False)
PARTICLES = {"p1.jar": mod("particlerain", name="Particle Rain"), "p2.jar": mod("fx", name="Cool Particles"), "v.jar": mod("velo-client", name="Velo particle")}
crash_case("crash_particle", crash=report_text("Ticking Particle", "java.lang.NullPointerException: x", ["net.minecraft.client.particle.A.tick(A.java:1)"]), mods=PARTICLES, then=FIXALL)
crash_case("crash_particle_one", crash=report_text("Ticking Particle", "java.lang.NullPointerException: x", []), mods={"p.jar": mod("particlerain", name="Particle Rain")}, crlf=False)
crash_case("crash_particle_none", crash=report_text("Ticking Particle", "java.lang.NullPointerException: x", []), mods={}, crlf=False)

noise = log_lines(
    "[12:00:00] [main/INFO]: Loading",
    "[12:00:00] [main/WARN]: Error loading class: mezz/jei/Thing (java.lang.ClassNotFoundException: mezz/jei/Thing)",
    "[12:00:00] [main/WARN]: @Mixin target x was not found velo-client.mixins.json:Foo",
    "[12:00:01] [pool/WARN]: Velo friends: request timed out",
    "java.net.http.HttpTimeoutException: request timed out",
    "\tat net.veloclient.velo.social.Friends.poll(Friends.java:1)",
    "Caused by: java.io.IOException: x",
    "\t... 3 more",
    "Suppressed: java.lang.Exception",
    "\tSuppressed: java.lang.Exception",
    "[12:00:02] [Render thread/ERROR]: Boom",
    "java.lang.IllegalStateException: boom",
    "\tat com.example.shine.Main.a(Main.java:1)",
)
crash_case("crash_noise", log=noise, then=APPLY)
crash_case("crash_noise_only", log="\n".join(noise.split("\n")[:9]) + "\n", then=APPLY, crlf=False)
crash_case("crash_empty_log", log="", crlf=False)
crash_case("crash_blank_log", log="  \n\n\t\n", exit_code=1, crlf=False)
case("crash_nothing", mods=STD, steps=[{"op": "afterCrash", "exit": -1073741819}, {"op": "afterCrash", "exit": 0}])
crash_case("crash_loader_message", log="Something requires other thing 1.2.3\n", mods={}, crlf=False)
crash_case("crash_unicode", crash=report_text("Tïck — ünïcode", "java.lang.NullPointerException: “null” 🎮 " + "é" * 300,
           ["com.example.shine.Ünicode.méthode(U.java:1)"]), crlf=False)
crash_case("crash_log_exception_last", log="java.lang.RuntimeException: " + "x" * 215 + "🎮🎮🎮🎮\nfoo\n", crlf=False)

# ------------------------------------------------------------------ Doctor: sudden exits, memory, learned rules

for code in (-805306369, -1073740791, -1073741819, 1, 137):
    for small in (False, True):
        for label, kw in (("plain", {}), ("heavy", {"ram": 3000, "options": "renderDistance:24\n" + VULKAN})):
            case(f"exit_{code}_{'small' if small else 'big'}_{label}",
                 mods={"ix.jar": mod("ixeris", name="Ixeris"), "a.jar": mod("a")},
                 steps=[{"op": "afterCrash", "log": "log.txt", "exit": code}, *FIXALL],
                 texts={"log.txt": "[12:00:00] [main/INFO]: Loading\n[12:00:01] [main/WARN]: Some Exception thing\n"},
                 machine={"total_mb": 8192} if small else None, **kw)
case("exit_gl_old", mc="1.21.1", steps=[{"op": "afterCrash", "exit": 1}])
case("exit_distance_bad", options="renderDistance:abc\n", steps=[{"op": "afterCrash", "exit": -805306369}])

GOOD = {"at": 5, "fingerprint": "x", "mods": [{"file": "old.jar", "id": "old", "name": "Old", "version": "1", "enabled": True},
                                               {"file": "was-off.jar", "id": "wasoff", "name": "Was Off", "enabled": False}],
        "graphics": "opengl"}
for count in (1, 3, 6):
    added = {f"new{i}.jar": mod(f"new{i}", name=f"New {i}") for i in range(count)}
    case(f"since_last_good_{count}", memory={"attempts": [], "lastGood": GOOD},
         mods=dict({"old.jar": mod("old", name="Old"), "velo-client-1.jar": mod("velo-client"), "fabric-api-1.jar": mod("fabric-api")}, **added),
         texts={"log.txt": "[12:00:00] [main/ERROR]: x\njava.lang.IllegalStateException: no idea\n"},
         steps=crashed(False, True, then=FIXALL))
    case(f"since_last_good_sudden_{count}", memory={"attempts": [], "lastGood": GOOD}, mods=added,
         texts={"log.txt": "[12:00:00] [main/INFO]: x\n"}, steps=crashed(False, True, -805306369, then=[{"op": "planAll"}]))
case("since_last_good_enabled_again", memory={"attempts": [], "lastGood": GOOD}, mods={"was-off.jar": mod("wasoff", name="Was Off")},
     texts={"log.txt": "java.lang.Error: x\n"}, steps=crashed(False, True))

learned = [
    {"id": "r1", "pattern": "LearnedMarker\\s+\\d+", "title": "Known one", "detail": "Do this", "fixLabel": "Fix it",
     "actions": [{"op": "disable", "mod": "shine"}, {"op": "remove", "mod": "voicechat"}, {"op": "update", "mod": "sodium"}]},
    {"id": "r2", "pattern": "(?i)learnedmarker(?=\\s)", "actions": [{"op": "enable", "mod": "modmenu"}, {"op": "install", "project": "proj", "name": "Proj"},
     {"op": "install", "mod": "newmod"}, {"op": "install", "mod": "shine"}, {"op": "graphics", "value": "opengl"}, {"op": "memory", "value": "3072"},
     {"op": "memory", "value": "x"}, {"op": "shaders-off"}, {"op": "loader", "value": "0.19.9"}, {"op": "option", "value": "narrator=0"},
     {"op": "option", "value": "bad key=1"}, {"op": "option", "value": "=1"}, {"op": "option", "value": "key.use=key.mouse.right=x"},
     {"op": "render-distance", "value": "1"}, {"op": "render-distance", "value": 12}, {"op": "unknown"}, {"nothing": 1},
     {"op": "disable", "mod": "ghost"}, {"op": "disable"}, {"op": "graphics"}]},
    {"id": "r3", "pattern": "((", "actions": [{"op": "shaders-off"}]},
    {"id": "r4", "pattern": "LearnedMarker", "actions": [{"op": "disable", "mod": "ghost"}]},
    {"id": "r5", "pattern": "  ", "actions": [{"op": "shaders-off"}]},
    {"pattern": "Marker.*77$", "actions": [{"op": "shaders-off"}]},
]
case("learned_patterns", rules=learned, mods=STD, texts={"log.txt": "java.lang.Error: LearnedMarker 77\n"}, steps=crashed(False, True, then=APPLY))
signature_text = "java.lang.Error: x\n\tat a.b.C.d(C.java:1)\n"
signature = hashlib.sha1(b"java.lang.Error|a.b.C.d").hexdigest()[:16]
case("learned_signature", rules=[{"id": 7, "signature": signature, "actions": [{"op": "shaders-off"}]}], texts={"log.txt": signature_text},
     steps=crashed(False, True, then=FIXALL))


def attempt(problem, key, outcome="failed", label="L"):
    return {"problem": problem, "fixKey": key, "label": label, "at": 1, "outcome": outcome}


culprit = report_text("x", "java.lang.NullPointerException: y", ["com.example.shine.Main.a(Main.java:1)"])
culprit_signature = hashlib.sha1(b"java.lang.NullPointerException|com.example.shine.Main.a").hexdigest()[:16]
for label, attempts in (("one", [attempt(culprit_signature, "update:shine")]),
                        ("two", [attempt(culprit_signature, "update:shine"), attempt(culprit_signature, "disable:shine.jar")]),
                        ("pending", [attempt(culprit_signature, "update:shine", "pending")]),
                        ("helped", [attempt(culprit_signature, "update:shine", "helped")]),
                        ("static", [attempt("issue:dep-missing:shine:nothing", "install:nothing"), attempt(culprit_signature, "install:nothing")])):
    case(f"memory_tried_{label}", memory={"attempts": attempts},
         mods={"shine.jar": mod("shine", name="Shine", packages=["com.example.shine"], depends={"nothing": "*"})},
         texts={"crash.txt": culprit}, steps=CHECK + crashed(then=[{"op": "planAll"}, {"op": "report"}]))
case("memory_false_alarms", mods={"a.jar": mod("a", depends={"nothing": "*"})}, steps=[
    {"op": "check"}, {"op": "playAnyway"}, {"op": "gameExit", "code": 0, "ran": 10000}, {"op": "check"},
    {"op": "gameExit", "code": 0, "ran": 60000}, {"op": "check"}, {"op": "report"}])
case("memory_warning_right", mods={"a.jar": mod("a", depends={"nothing": "*"})}, texts={"log.txt": signature_text}, steps=[
    {"op": "check"}, {"op": "playAnyway"}, {"op": "gameExit", "code": 1, "log": "log.txt"}, {"op": "gameExit", "code": 0}, {"op": "check"}])
case("memory_stopped", steps=[{"op": "gameExit", "code": 1, "stopped": True}, {"op": "report"}])
case("memory_corrupt", files={"doctor.json": "{ nope"}, mods={"a.jar": mod("a")}, steps=[{"op": "gameExit", "code": 3}, {"op": "report"}])
case("memory_nulls", files={"doctor.json": '{"attempts": null, "lastGood": null, "lastLearned": {"a": 1, "b": null}}'},
     steps=[{"op": "gameExit", "code": 0}, {"op": "report"}])
case("memory_trim", memory={"attempts": [attempt("p%d" % i, "k%d" % i, "pending") for i in range(230)]},
     steps=[{"op": "gameExit", "code": 0}, {"op": "report"}])
case("memory_exit_nothing", memory={"attempts": [attempt("exit:9", "k", "pending"), attempt("other", "k2", "pending")]},
     steps=[{"op": "gameExit", "code": 9}, {"op": "report"}])

# the player fixes a crash themselves: gameExit crash, (the profile changed), clean run -> a learned candidate
before = {"file": None}
FAILURE = {"signature": "abc", "summary": None, "excerpt": "boom", "reported": False, "before": {
    "at": 1, "fingerprint": "f", "graphics": "vulkan", "ramMaxMb": 2048, "mods": [
        {"file": "gone.jar", "id": "gone", "name": "Gone", "version": "1", "enabled": True},
        {"file": "gone-off.jar", "id": "goneoff", "name": "Gone Off", "enabled": False},
        {"file": "old-1.jar", "id": "updated", "name": "Updated", "version": "1.0", "enabled": True, "project": "PRJ"},
        {"file": "noversion.jar", "id": "noversion", "name": "NV", "enabled": True},
        {"file": "turnedoff.jar", "id": "turnedoff", "name": "Turned Off", "version": "1", "enabled": True},
        {"file": "turnedon.jar", "name": "No Id", "enabled": False}]}}
AFTER = {"old-2.jar": mod("updated", "2.0", name="Updated"), "noversion-2.jar": mod("noversion", None, name="NV"),
         "turnedoff.jar.disabled": mod("turnedoff", name="Turned Off"), "turnedon.jar": mod(None, name="No Id"),
         "installed.jar": mod("installed", name="Installed"), "installed-off.jar.disabled": mod("installedoff")}
for fixed_by_doctor in (False, True):
    case(f"learned_candidate_{fixed_by_doctor}", mods=AFTER, ram=3000, options=OPENGL,
         memory={"attempts": [attempt("abc", "k", "pending" if fixed_by_doctor else "failed", "Update X")], "lastFailure": FAILURE},
         files={"installed-mods.json": json.dumps([{"projectId": "NEWPRJ", "versionId": "v", "filename": "installed.jar"},
                                                   {"projectId": "ghost", "filename": "ghost.jar"}])},
         steps=[{"op": "gameExit", "code": 0}, {"op": "report"}])
case("crash_then_self_fix", mods={"a.jar": mod("a", name="A")}, texts={"log.txt": signature_text}, steps=[
    {"op": "gameExit", "code": 1, "log": "log.txt"}, {"op": "report"}, {"op": "gameExit", "code": 0}, {"op": "report"}])

# ------------------------------------------------------------------ FixRunner and Planner, offline

case("plan_cascade", mods={
    "a.jar": mod("a", name="A", breaks={"b": "*"}), "b.jar": mod("b", name="B"),
    "c.jar": mod("c", name="C", depends={"b": "*"}), "d.jar": mod("d", name="D", depends={"a": "*", "c": "*"}),
    "e.jar": mod("e", name="E", depends={"f": "*"}), "f.jar.disabled": mod("f", name="F", depends={"missingone": "*"}),
}, steps=CHECK + FIXALL + [{"op": "check"}, {"op": "planAll"}, {"op": "applyAll"}, {"op": "report"}])
case("plan_conflicting", mods={
    "a.jar": mod("a", name="A", depends={"x": "*"}), "x.jar.disabled": mod("x", name="X"),
    "y.jar": mod("y", name="Y", breaks={"x": "*"}), "z.jar": mod("z", depends={"y": ">=2", "x": "*"}),
}, steps=CHECK + FIXALL)
case("fix_install_offline", mods={"a.jar": mod("a", name="A", depends={"cloth-config": "*"})},
     steps=CHECK + [{"op": "apply", "issue": "dep-missing:a:cloth-config"}, {"op": "check"}, {"op": "report"}])
case("fix_update_offline", mods={"a.jar": mod("a", name="A", depends={"minecraft": "1.20"}), "b.jar": mod("b", name="B", depends={"a": ">=9"})},
     steps=CHECK + [{"op": "apply", "issue": "dep-version:b:a"}, {"op": "apply", "issue": "wrong-mc:a"}, {"op": "report"}])
case("fix_file_gone", mods={"a.jar": mod("a", name="A", environment="server")}, steps=CHECK + [
    {"op": "apply", "issue": "server-only:a"}, {"op": "apply", "issue": "server-only:a"}])
for api in ("vulkan", "opengl"):
    case(f"fix_graphics_{api}", options="fov:0.0\npreferredGraphicsBackend:\"%s\"\nlast:1\n" % api, texts={"crash.txt": hs_err("nvoglv64.dll")},
         steps=crashed(then=[{"op": "apply", "issue": "gpu-driver-crash"}]))
case("fix_graphics_12111", mc="1.21.11", texts={"crash.txt": hs_err("nvoglv64.dll")}, steps=crashed(then=[{"op": "apply", "issue": "gpu-driver-crash"}]))
case("fix_options_missing", texts={"log.txt": "x\n"}, steps=[{"op": "afterCrash", "log": "log.txt", "exit": -805306369}], machine={"total_mb": 8192})
for label, options in (("present", "a:1\nrenderDistance:32\nsimulationDistance:bad\nb:2"), ("low", "renderDistance:4\r\nsimulationDistance: 20 \r\n"),
                       ("absent", "a:1\n")):
    case(f"fix_distance_{label}", options=options, texts={"log.txt": "x\n"}, machine={"total_mb": 8192},
         steps=[{"op": "afterCrash", "log": "log.txt", "exit": -805306369},
                {"op": "apply", "issue": "sudden-exit", "fix": 0}, {"op": "report"}])
case("fix_distance_no_options", texts={"log.txt": "x\n"}, rules=[{"id": "d", "pattern": "x", "actions": [{"op": "render-distance", "value": "6"}]}],
     steps=crashed(False, True, then=[{"op": "apply", "issue": "learned:d"}]))
for label, actions in (("loader", [{"op": "loader", "value": "0.19.7"}]), ("loader_default", [{"op": "loader", "value": "0.19.5"}]),
                       ("option", [{"op": "option", "value": "narrator=0"}]), ("shaders", [{"op": "shaders-off"}]),
                       ("memory", [{"op": "memory", "value": "3072"}]), ("memory_auto", [{"op": "memory", "value": "0"}]),
                       ("graphics", [{"op": "graphics", "value": "vulkan"}]), ("remove", [{"op": "remove", "mod": "a"}])):
    case(f"fix_{label}", mods={"a.jar": mod("a", name="A")}, instance={"ramMaxMb": 5000, "ramMinMb": 1000, "extraJvmArgs": "-Dx=<y>",
         "icon": {"kind": "BUILTIN", "value": "grass"}}, files={"fabric-loader.txt": "0.19.4", "config/iris.properties": "enableShaders=true\r\nshaderPack=a\r\n"},
         rules=[{"id": "d", "pattern": "x", "actions": actions}], texts={"log.txt": "x\n"},
         steps=crashed(False, True, then=[{"op": "apply", "issue": "learned:d"}, {"op": "report"}]))

# ------------------------------------------------------------------ Modrinth: install, update, clash resolver


class Shop:
    """A fake Modrinth: projects with versions, served to both sides from modrinth.json."""

    def __init__(self):
        self.answers = {"files": {}}
        self.texts = {}

    def project(self, pid, slug, title, versions=()):
        info = {"id": pid, "slug": slug, "title": title, "description": f"About {title}", "icon_url": f"https://cdn.modrinth.com/{pid}.png"}
        self.answers[f"/v2/project/{pid}"] = info
        self.answers[f"/v2/project/{slug}"] = info
        listing = []
        for vid, number, jar, date, extra in versions:
            sha1 = hashlib.sha1(jar).hexdigest()
            name = f"{slug}-{number}.jar"
            version = {"id": vid, "project_id": pid, "version_number": number, "name": number, "date_published": date,
                       "version_type": "release", "dependencies": [],
                       "files": [{"url": f"https://cdn.modrinth.com/data/{pid}/{vid}/{name}", "filename": name,
                                  "hashes": {"sha1": sha1}, "primary": True, "size": len(jar)}]}
            version.update(extra)
            self.answers["files"][f"/data/{pid}/{vid}/{name}"] = f"cdn/{vid}.jar"
            self.texts[f"cdn/{vid}.jar"] = jar
            self.answers[f"/v2/version/{vid}"] = version
            self.answers[f"/v2/version_file/{sha1}"] = version
            listing.append(version)
        self.answers[f"/v2/project/{pid}/version"] = listing
        self.answers[f"/v2/project/{slug}/version"] = listing


def v(vid, number, jar, day, **extra):
    return (vid, number, jar, f"2026-01-{day:02d}T00:00:00Z", extra)


def shop_case(name, shop, mods, steps, **kw):
    case(name, mods=mods, steps=steps, modrinth=shop.answers, texts=dict(shop.texts, **kw.pop("texts", {})), **kw)


s = Shop()
s.project("CLOTH", "cloth-config", "Cloth Config", [
    v("c1", "14.0.0", mod("cloth-config", "14.0.0", name="Cloth Config"), 1),
    v("c2", "15.0.1+fabric", mod("cloth-config", "15.0.1", name="Cloth Config"), 2, dependencies=[
        {"project_id": "DEPP", "dependency_type": "required"}, {"project_id": "P7dR8mSH", "dependency_type": "required"},
        {"project_id": "OPT", "dependency_type": "optional"}, {"project_id": "MISSING", "dependency_type": "required"}]),
    v("c3", "16.0.0", mod("cloth-config", "16.0.0", name="Cloth Config"), 3, version_type="alpha")])
s.project("DEPP", "depp", "Depp", [v("d1", "1.0", mod("depp", "1.0", name="Depp"), 1)])
s.project("P7dR8mSH", "fabric-api", "Fabric API", [v("f1", "1.0", mod("fabric-api", "1.0"), 1)])
shop_case("shop_install", s, {"a.jar": mod("a", name="A", depends={"cloth-config": ">=14 <16"})},
          CHECK + [{"op": "apply", "issue": "dep-missing:a:cloth-config"}, {"op": "report"}])
shop_case("shop_install_newest", s, {"a.jar": mod("a", name="A", depends={"cloth-config": "*"})}, CHECK + FIXALL)
shop_case("shop_install_unfit", s, {"a.jar": mod("a", name="A", depends={"cloth-config": ">=99"})}, CHECK + FIXALL)

s = Shop()
s.project("YACL", "yacl", "YetAnotherConfigLib", [v("y1", "3.0", mod("yet_another_config_lib_v3", "3.0", name="YACL"), 1)])
s.answers["/v2/search"] = {"hits": [{"project_id": "OTHER", "slug": "other", "title": "Other"},
                                    {"project_id": "YACL", "slug": "yacl", "title": "Yet Another Config Lib V3"}], "total_hits": 2}
shop_case("shop_install_search", s, {"a.jar": mod("a", name="A", depends={"yet_another_config_lib_v3": "*"})}, CHECK + FIXALL)
s = Shop()
s.project("CLOSE", "close", "Super Lib Name Extended", [v("s1", "1", mod("super_lib", "1"), 1)])
s.answers["/v2/search"] = {"hits": [{"project_id": "CLOSE", "slug": "close", "title": "Super Lib Extended"}], "total_hits": 1}
shop_case("shop_install_search_first", s, {"a.jar": mod("a", name="A", depends={"super_lib": "*"})}, CHECK + FIXALL)
s = Shop()
s.answers["/v2/search"] = {"hits": [], "total_hits": 0}
shop_case("shop_install_not_found", s, {"a.jar": mod("a", name="A", depends={"nothing_here": "*"})}, CHECK + FIXALL)

old = mod("a", "1.0", name="A", depends={"minecraft": "1.20"})
new = mod("a", "2.0", name="A")
for label, extra in (("hash", {}), ("asset", {"installed-mods.json": json.dumps([{"projectId": "AAA", "versionId": "a1", "filename": "a.jar", "title": "A"}])}),
                     ("asset_current", {"installed-mods.json": json.dumps([{"projectId": "AAA", "versionId": "a2", "filename": "a.jar"}])})):
    s = Shop()
    s.project("AAA", "a", "A", [v("a1", "1.0", old, 1), v("a2", "2.0", new, 2)])
    shop_case(f"shop_update_{label}", s, {"a.jar": old}, CHECK + [{"op": "apply", "issue": "wrong-mc:a"}, {"op": "report"}], files=extra)
    if label == "asset":
        shop_case("shop_update_disabled_file", s, {"a.jar.disabled": old},
                  [{"op": "afterCrash", "log": "log.txt"}], texts={"log.txt": "x\n"}, files=extra)
s = Shop()
s.project("AAA", "a", "A", [v("a1", "1.0", old, 2), v("a0", "0.9", new, 2, version_type="alpha")])
shop_case("shop_update_nothing_newer", s, {"a.jar": old}, CHECK + [{"op": "apply", "issue": "wrong-mc:a"}])

fabric_wrong = ("Incompatible mods found!\n - Mod 'Needs' (needs) 1.0 requires %s of mod 'A' (a), but only the wrong version is present: 1.0!\n")
for i, words in enumerate(("version 2.0.0-beta.3+mc26.2", "version 2.0.0-beta.3", "version 2.0 or later",
                           "any version between 1.5 (inclusive) and 2.5 (exclusive)", "version 7.7.7", "any version")):
    s = Shop()
    s.project("AAA", "a", "A", [
        v("a1", "1.0", mod("a", "1.0", name="A"), 1),
        v("a2", "mc26.2-2.0.0-beta.3-fabric", mod("a", "2.0.0-beta.3", name="A"), 2),
        v("a3", "26.2-2.2.0", mod("a", "2.2.0", name="A"), 3),
        v("a4", "3.0.0+mc26.2", mod("a", "3.0.0", name="A"), 4)])
    shop_case(f"shop_requirement_{i}", s, {"a.jar": mod("a", "1.0", name="A"), "n.jar": mod("needs", name="Needs")},
              crashed(False, True, then=[{"op": "apply", "issue": "dep-version:needs:a"}, {"op": "report"}]),
              texts={"log.txt": fabric_wrong % words})


def clash(label, a_versions, b_versions, a_now, b_now, others=None, assets=False, kind="breaks"):
    """a refuses b. versions: (id, version, extra fabric.mod.json members, day)."""
    s = Shop()
    jars_a = [v(i, ver, mod("a", ver, name="Alpha", **extra), day) for i, ver, extra, day in a_versions]
    jars_b = [v(i, ver, mod("b", ver, name="Beta", **extra), day) for i, ver, extra, day in b_versions]
    s.project("AAA", "a", "Alpha", jars_a)
    s.project("BBB", "b", "Beta", jars_b)
    current = {"a.jar": next(j[2] for j in jars_a if j[0] == a_now), "b.jar": next(j[2] for j in jars_b if j[0] == b_now)}
    current.update(others or {})
    files = {}
    if assets:
        files["installed-mods.json"] = json.dumps([{"projectId": "AAA", "versionId": a_now, "filename": "a.jar"},
                                                   {"projectId": "BBB", "versionId": b_now, "filename": "b.jar"}])
    issue = f"{kind}:a:b"
    shop_case(f"clash_{label}", s, current, CHECK + [{"op": "planAll"}, {"op": "apply", "issue": issue}, {"op": "check"}, {"op": "report"}], files=files)


bad = {"breaks": {"b": ">=2"}}
clash("newer_refused", [("a1", "1.0", bad, 5)], [("b2", "2.0+mc26.2", {}, 2), ("b3", "1.9", {}, 3)], "a1", "b2")
clash("newer_refusing", [("a1", "1.0", bad, 1), ("a2", "1.1+x", {}, 2)], [("b1", "2.0", {}, 1)], "a1", "b1", assets=True)
clash("older_refusing", [("a0", "0.8", {}, 1), ("a1", "0.9", bad, 2), ("a2", "0.9.5", bad, 3)], [("b1", "2.0", {}, 1)], "a2", "b1")
clash("both", [("a1", "1.0", bad, 1), ("a2", "1.1", {}, 2)], [("b1", "2.0", {}, 1), ("b2", "3.0", {"depends": {"minecraft": ">=1.0"}}, 2)], "a1", "b1")
clash("downgrade_and_update", [("a0", "0.9", {}, 1), ("a1", "1.0", {"breaks": {"b": "2.0"}}, 2)],
      [("b1", "2.0", {}, 1), ("b2", "2.1", {}, 2)], "a1", "b1")
clash("nothing_fits", [("a0", "0.8", bad, 1), ("a1", "1.0", bad, 2)], [("b1", "2.0", {}, 1), ("b2", "2.1", {}, 2)], "a1", "b1")
clash("wrong_mc_and_third", [("a1", "1.0", bad, 1), ("a2", "1.1", {"depends": {"minecraft": "1.20"}}, 2),
      ("a3", "1.2", {"breaks": {"c": "*"}}, 3), ("a4", "1.3", {"depends": {"c": ">=5"}}, 4), ("a5", "1.4", {"depends": {"b": "<2"}}, 5)],
      [("b1", "2.0", {}, 1)], "a1", "b1", others={"c.jar": mod("c", "1.0")})
clash("needed_by_third", [("a1", "1.0", bad, 1), ("a2", "1.1", {}, 2)], [("b1", "2.0", {}, 1)], "a1", "b1",
      others={"c.jar": mod("c", "1.0", depends={"a": "<1.1"})})
clash("limit", [("a1", "1.0", bad, 1)] + [(f"a{n}", f"1.{n}", bad if n > 2 else {}, n) for n in range(2, 9)],
      [("b1", "2.0", {}, 1)], "a1", "b1")
clash("conflicts", [("a1", "1.0", {"conflicts": {"b": "*"}}, 1), ("a2", "1.1", {}, 2)], [("b1", "2.0", {}, 1)], "a1", "b1", kind="conflicts")
clash("newer_form", [("a1", "1.0", {"breaks": {"b": "<2.5"}}, 1), ("a2", "1.1", {}, 2)], [("b1", "2.0", {}, 1), ("b2", "2.6", {}, 2)], "a1", "b1", assets=True)
case("clash_offline", mods={"a.jar": mod("a", name="Alpha", breaks={"b": "*"}), "b.jar": mod("b", name="Beta")}, steps=CHECK + FIXALL)

# ------------------------------------------------------------------ pure functions

versions = ["0", "1", "1.0", "1.0.0", "1.2.3", "1.2.3+mc1.21", "1.2.3-beta.4", "1.2.3-beta.10", "1.2.3-alpha.9", "1.2.3-beta", "1.2.3-rc1",
            "1.2.4", "1.3", "2", "2.0.0-pre", "0.19.5", "0.8.14+mc1.21.11", "1.21", "1.21.2", "1.21.11", "26.2", "26.3-snapshot-1", "mc26.2-0.29.5",
            "v1.0", "1.x", "*", "", " 1.2 ", "1.2.", ".5", "99999999999999999999.1", "1.2.3-beta.1234567890123", "21", "25", "3.0.0+build.7-x"]
requirements = ["*", "", " ", ">=1.2.3", "<=1.2.3", ">1.2.3", "<1.2.3", "=1.2.3", "1.2.3", "~1.2", "~1.2.3", "~1", "^1.2", "^2", "1.2.x", "1.X", "1.*",
                "x", ">=1.0 <2.0", ">=1.20 <1.22", ">=0.29.5- <0.30.0-", "~0.8.0", ">=1.2.3-beta.4", "<1.2.3-beta.10", "1.2.3+mc1.21", "21", ">= 1",
                "1.2", "==1", "~", "^", ">="]
units = [{"fn": "matches", "a": r, "b": ver} for r in requirements for ver in versions]
units += [{"fn": "matches", "a": r, "b": ver} for r in ([], [">=2", "1.x"], [1, 2], 25, 1.5, True, None, {"a": 1}, [{"a": 1}], [None, "*"]) for ver in versions]
units += [{"fn": "compare", "a": a, "b": b} for a in versions for b in versions]
words = ["any version between 0.29.5- (inclusive) and 0.30.0- (exclusive)", "version 5.1.0 or later", "version 1.2", " version 1.2 ",
         "any version", "version 1.2 of x", "version 1.0.0+x or later", "versions 1.2 or later"]
units += [{"fn": "fabricRange", "a": w} for w in words]
units += [{"fn": "bare", "a": x} for x in ["mc26.3-0.9.3-beta.3-fabric", "26.2-0.29.5", "0.29.5+mc26.2", "MC1.21.1+2.0-Quilt", "1.0-neoforge",
                                          "fabric-1.0", "1.21_3.0", "+x", "mc1.21-v+b", "0.9.3"]]
units += [{"fn": "prettyId", "a": x} for x in ["cloth-config", "yet_another_config_lib_v3", "a--b__c", "jei", "my-hud-api", "ümlaut-ß-lib", "-x-", ""]]
units += [{"fn": "describe", "a": x} for x in [">=0.5.8", "~1.2", "^3", " >=1 ", "*", [">=1", "<2"], ["a"], 26, None, {"a": [1]}, ">=1 <2", "\"q\""]]
units += [{"fn": "requirementText", "a": x} for x in [">=1", ["x"], ["x", "y"], "*", " ", 26, None, {}, [26], ["*"]]]
units += [{"fn": "newerThan", "a": x} for x in ["<2.6.23", "<= 2.0", "<2 >1", "<2||>3", " <3 ", ">=1", "*", "<", "1.0"]]
units += [{"fn": "hash", "a": x} for x in ["", "abc", "ü🎮"]]
texts = {}
for folder in sorted(OUT.iterdir()):
    for name in ("crash.txt", "log.txt"):
        path = folder / name
        if path.exists():
            data = path.read_bytes()
            texts.setdefault(hashlib.sha1(data).hexdigest()[:12], data)
for extra in (b"", b"a\rb\rjava.lang.Error: x\r\tat a.B.c(B)\r", b"java.lang.Error:\nCaused by: x.FooException: y\n\tat a.B$1.lambda$x$12(B)\n",
              b"x\n\n\n", "java.lang.Error: a\u2028\tat a.b(c)\u0085[12:00:00] [x/WARN]: y".encode(), b"Description: only\n",
              b"Description: d\n\n   \n  java.lang.X: y  \n", b"\tat $$$.a$1$22.b$3(x)\n", b"1 requires 2.3\n"):
    texts.setdefault(hashlib.sha1(extra).hexdigest()[:12], extra)
keys = sorted(texts)
for key in keys:
    for fn in ("signature", "errorsOnly"):
        units.append({"fn": fn, "file": f"t_{key}.txt"})
    units.append({"fn": "causeOf", "file": f"t_{key}.txt"})
    units.append({"fn": "causeOf", "b": texts[key].decode(errors="replace")})
case("units", units=units, texts={f"t_{k}.txt": texts[k] for k in keys})
print(len(list(OUT.iterdir())), "cases")

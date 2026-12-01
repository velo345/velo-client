#!/usr/bin/env python3
"""The release / tester pipeline of the native launcher, checked offline: packages with stand-in executables, then asks BOTH
launchers' real parsers what they make of the result. Nothing is built heavy (no Gradle, no real Skia link, no jpackage), nothing is
pushed, signed, uploaded or deployed; no window opens; every launcher run is in a throwaway home.

  gate/pipeline/run.py [--keep] [--only <substring>] [--no-server]       (tools/release/native-dry-run.sh calls this)

Checks, in order (each prints ok / FAIL):
  names     tools/release/release_assets.py: the three engine modes validate, the wrong ones don't (a Java installer in a native
            release, a missing zip, ...), `select` hands the right files to `gh release upload`, tester names never collide
  server    the server's policy / tester-build tests (tools/release/server-tests.sh)
  package   package-native.sh for the four platforms + the tester flavour with stand-ins, package-native-linux.sh (.deb tags, AppDir)
  rust      app_update::install_zip (native_zip_check) takes every zip, per platform
  bridge    the Java launcher's NativeHop (launch/NativeHop.java) unpacks the same zips to the same tree as Rust
  hop       NativeHop.hop for real: engine file / policy cache / flag precedence, the boot markers, the child's arguments
  engine    the Rust side of the switch (engine.rs, app_update::dirs_with) - cargo unit tests
  updaters  gate/system's fake update server: a release with BOTH engines' files, the real manifests and hashes: the Java launcher in
            the field (reference jar) and the Rust launcher each pick their own zip and the same installer; the mirror's releases.json
            made by mirror_releases_json.py parses the same; tester builds with both families
"""
import argparse, base64, hashlib, json, os, shutil, subprocess, sys, zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
RS = HERE.parent.parent
REPO = RS.parent
sys.path.insert(0, str(HERE.parent / "system"))
sys.path.insert(0, str(REPO / "tools/release"))
sys.argv, _argv = [sys.argv[0]], sys.argv[1:]          # run.py of gate/system reads sys.argv only in main()
import run as G                                          # noqa: E402  the fake update server gate (reference jar, scenarios)
import release_assets as RA                              # noqa: E402
import mirror_releases_json as MJ                        # noqa: E402

JDK = G.JAVA_HOME
V = "1.7.0"            # the release under test (above the gate's installed launcher, 1.6.1.5)
TV = "1.7.0.3"         # a tester build
ap = argparse.ArgumentParser()
ap.add_argument("--keep", action="store_true")
ap.add_argument("--only", default="")
ap.add_argument("--no-server", action="store_true")
args = ap.parse_args(_argv)

BASE_DIR = Path(os.environ.get("VELO_PIPELINE_CACHE") or Path.home() / ".cache/velo-rs-gate/pipeline")
W = BASE_DIR / "dry"
fails, passes = [], []
ENV = {**os.environ, "CARGO_BUILD_JOBS": "4", "CARGO_INCREMENTAL": "0", "PATH": f"{Path.home()}/.cargo/bin:{os.environ['PATH']}"}


def check(name, cond, detail=""):
    (passes if cond else fails).append(name)
    print(("ok   " if cond else "FAIL ") + name + (f"  {detail}" if detail and not cond else ""))
    return cond


def wanted(step):
    return not args.only or args.only in step


def sh(cmd, **kw):
    kw.setdefault("env", ENV)
    return subprocess.run(cmd, capture_output=True, text=True, **kw)


def sha(p):
    return hashlib.sha256(Path(p).read_bytes()).hexdigest()


# ---------------------------------------------------------------------------------------------------------- names
def step_names():
    print("== names (release_assets.py)")
    for mode in RA.MODES:
        check(f"mode {mode}: the promised files validate", RA.check(sorted(RA.expected(V, mode)), V, mode) == [])
    check("native: a Java installer next to the native ones is refused",
          any("old launcher would take" in e or "unexpected" in e for e in RA.check(sorted(RA.expected(V, "native") | {RA.java_installers(V)["windows-wix"]}), V, "native")))
    check("both: a missing native zip is refused", any("missing" in e for e in RA.check(sorted(RA.expected(V, "both") - {RA.zips(V)["native"]["linux-x64"]}), V, "both")))
    real = HERE / "fixtures/release-1.6.2-assets.json"
    check("mode java passes on the file names of the real v1.6.2 release (the table matches what CI really attaches)",
          RA.check([a["name"] for a in json.load(open(real))["assets"]], "1.6.2", "java") == [])
    check("java: no native zip needed", RA.check(sorted(RA.expected(V, "java")), V, "java") == [])
    # the names an updater compares: the same functions, written once
    check("Java and native zip names differ per platform and never end alike",
          all(a != n and not a.endswith(n[-30:]) for a, n in zip(RA.zips(V)["java"].values(), RA.zips(V)["native"].values())))
    # what the installer pickers see (UpdateService.check keeps the LAST fitting file)
    both = sorted(RA.expected(V, "both"))
    native = sorted(RA.expected(V, "native"))
    check("both: every platform's picker lands on a Java installer", all(RA.installer_pick(both, p) in RA.java_installers(V).values() for p in ("windows-x64", "linux-x64", "macos-arm64", "macos-x64")))
    check("native: Linux / Mac / Inno pickers land on a native installer",
          all(RA.installer_pick(native, p, inno) in RA.native_installers(V).values() for p, inno in (("linux-x64", False), ("macos-arm64", False), ("macos-x64", False), ("windows-x64", True))))
    check("native: a WiX (non-Inno) Windows install has no installer to take (it hops through the bridge)", RA.installer_pick(native, "windows-x64", False) is None)
    # tester builds: both families live in one folder
    tester = [n for e in RA.zips(TV, True).values() for n in e.values()] + list(RA.native_installers(TV, True).values())
    check("tester: both engines' zips and the native installers validate in mode both", RA.check(tester, TV, "both", tester=True) == [])
    check("tester: native files all carry -native, Java ones never",
          all("-native" in n for n in list(RA.zips(TV, True)["native"].values()) + list(RA.native_installers(TV, True).values()))
          and not any("-native" in n for n in RA.zips(TV, True)["java"].values()))


def step_server():
    print("== server (policy and tester build tests, no Gradle)")
    if args.no_server:
        print("skipped (--no-server)")
        return
    r = sh([str(REPO / "tools/release/server-tests.sh"), "LauncherEngineTest"])
    check("LauncherEngineTest: policy engine fields, tester build engines, installer families", r.returncode == 0 and "0 tests failed" in r.stdout, r.stdout[-400:] + r.stderr[-300:])


# ---------------------------------------------------------------------------------------------------------- package
PLATFORMS = RA.PLATFORMS
OUT = W / "out"
OUT_T = W / "out-tester"
STAND = W / "standins"


def tiny_gamejars():
    d = W / "gamejars"
    d.mkdir(parents=True, exist_ok=True)
    for mc in ["1.8.9", "1.21.1", "1.21.10", "1.21.11", "26.1", "26.2", "26.3"]:
        with zipfile.ZipFile(d / f"{mc}.jar", "w") as z:
            z.writestr("fabric.mod.json", json.dumps({"id": "velo-client", "version": V}))
    (d / "build.properties").write_text("builtAt=1\n")
    return d


def standins():
    zig = Path.home() / ".cache/velo-rs-gate/platforms2/zigpkg/ziglang/zig"
    if not zig.exists():
        pkg = Path.home() / ".cache/velo-rs-gate/pipeline/zigpkg"
        sh([sys.executable, "-m", "pip", "install", "-q", "--target", str(pkg), "ziglang"])
        zig = pkg / "ziglang/zig"
    STAND.mkdir(parents=True, exist_ok=True)
    (STAND / "s.c").write_text("int main(void){return 0;}\n")
    for p, target in {"macos-arm64": "aarch64-macos", "macos-x64": "x86_64-macos", "windows-x64": "x86_64-windows-gnu", "linux-x64": "x86_64-linux-gnu"}.items():
        r = sh([str(zig), "cc", "-target", target, str(STAND / "s.c"), "-o", str(STAND / p)])
        if r.returncode != 0:
            return None
    return STAND


def pack(platform, version, out, runtime, tester=False):
    env = {**ENV, "GAMEJARS": str(tiny_gamejars())}
    if tester:
        env["VELO_LAUNCHER_DEV"] = "true"
    cmd = [str(RS / "packaging/package-native.sh"), version, "--platform", platform, "--binary", str(STAND / platform), "--out", str(out), "--java-home", JDK]
    if not runtime:
        cmd.append("--no-runtime")
    return sh(cmd, env=env)


def step_package():
    print("== package (stand-in executables)")
    if W.exists():
        shutil.rmtree(W)
    W.mkdir(parents=True)
    if standins() is None:
        check("stand-in executables (zig)", False, "no zig - pip install ziglang, or run gate/platforms/package.sh once")
        return
    for p in PLATFORMS:
        r = pack(p, V, OUT, runtime=(p == "linux-x64"))
        check(f"package-native.sh {p}", r.returncode == 0, r.stdout[-300:] + r.stderr[-500:])
    r = pack("linux-x64", TV, OUT_T, runtime=True, tester=True)
    check("package-native.sh linux-x64 tester flavour (velo-client-tester-* names)", r.returncode == 0 and (OUT_T / f"velo-client-tester-{TV}-native-linux-x64.zip").exists(), r.stderr[-400:])
    check("release zips carry the Java build's file prefix", all((OUT / n).exists() for n in RA.zips(V)["native"].values()), str(sorted(os.listdir(OUT))))
    tar = OUT / f"velo-client-launcher-{V}-linux-x64.tar.gz"
    check("first-install tarball has one top folder velo-client-launcher/ (AUR)", tar.exists() and subprocess.run(["tar", "-tzf", str(tar)], capture_output=True, text=True).stdout.splitlines()[0].startswith("velo-client-launcher/"))
    for out, ver, tester in ((OUT, V, False), (OUT_T, TV, True)):
        env = {**ENV, **({"VELO_LAUNCHER_DEV": "true"} if tester else {})}
        r = sh([str(RS / "packaging/package-native-linux.sh"), ver, "--out", str(out)], env=env)
        pkg = "velo-client-tester" if tester else "velo-client-launcher"
        deb = out / f"{pkg}_{ver}_amd64.deb"
        check(f"package-native-linux.sh{' (tester)' if tester else ''}: .deb built", r.returncode == 0 and deb.exists(), r.stderr[-400:])
        if deb.exists():
            info = sh(["dpkg-deb", "-f", str(deb), "Package", "Version", "Architecture"]).stdout
            files = sh(["dpkg-deb", "-c", str(deb)]).stdout
            check(f"  .deb{' (tester)' if tester else ''}: package name {pkg}, version {ver}, amd64 (upgrades the Java package in place)",
                  f"Package: {pkg}" in info and f"Version: {ver}" in info and "Architecture: amd64" in info, info)
            check(f"  .deb{' (tester)' if tester else ''}: launcher, manifest, old bin/ wrapper, desktop entry, icon",
                  all(x in files for x in (f"./opt/{pkg}/velo-launcher", f"./opt/{pkg}/velo-launcher-app.json", f"./opt/{pkg}/bin/Velo Client {'Tester' if tester else 'Launcher'}",
                                           f"./usr/share/applications/{pkg}.desktop", f"./usr/share/icons/hicolor/256x256/apps/{pkg}.png", f"./opt/{pkg}/resources/")), files[-600:])
        check(f"  AppDir{' (tester)' if tester else ''}: AppRun, desktop file, icon", all((out / "AppDir" / x).exists() for x in ("AppRun", f"{pkg}.desktop", f"{pkg}.png", "usr/bin/velo-launcher")))
    # the release folder as CI's collect step makes it; installers only CI can build (Inno, hdiutil, appimagetool) are named placeholders
    final = W / "final"
    r = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "collect", "--version", V, "--src", str(OUT), "--dst", str(final)])
    got = sorted(os.listdir(final)) if final.exists() else []
    check("collect: four zips, the .deb and the tarball under their final names", r.returncode == 0 and all(n in got for n in list(RA.zips(V)["native"].values()) + [RA.native_installers(V)["linux-deb"], RA.native_installers(V)["linux-tar"]]), str(got))
    rt = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "collect", "--version", TV, "--tester", "--src", str(OUT_T), "--dst", str(W / "final-tester")])
    got_t = sorted(os.listdir(W / "final-tester")) if (W / "final-tester").exists() else []
    check("collect (tester): -native names for the zip, .deb and tarball", rt.returncode == 0 and f"velo-client-tester-{TV}-native-amd64.deb" in got_t and f"velo-client-tester-{TV}-native-linux-x64.tar.gz" in got_t, str(got_t))
    r = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "check", "--version", V, "--dir", str(final), "--manifests-only"])
    check("the zips' manifests agree with their names, versions and contents", r.returncode == 0, r.stdout)


def release_dir(mode):
    """A release folder as GitHub would hold it in `mode`: the real native zips and Linux installers, stand-in Java app zips, placeholder installers."""
    d = W / f"release-{mode}"
    shutil.rmtree(d, ignore_errors=True)
    d.mkdir(parents=True)
    names = sorted(RA.expected(V, mode))
    for n in names:
        src = W / "final" / n
        if src.exists() and mode != "java":
            shutil.copy2(src, d / n)
        else:
            (d / n).write_bytes(f"placeholder {n}".encode())
    return d


def step_modes():
    print("== release folders per mode (real zips, placeholder installers)")
    for mode in RA.MODES:
        d = release_dir(mode)
        r = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "check", "--version", V, "--mode", mode, "--dir", str(d), "--manifests"])
        check(f"check --mode {mode}", r.returncode == 0, r.stdout)
        sel = {part: sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "select", "--version", V, "--mode", mode, "--dir", str(d), "--part", part]).stdout.split() for part in ("zips", "installers")}
        zips = {Path(x).name for x in sel["zips"]}
        inst = {Path(x).name for x in sel["installers"]}
        want_zips = set(RA.zips(V)["java"].values()) | (set(RA.zips(V)["native"].values()) if mode != "java" else set())
        check(f"select --mode {mode}: the zips {'(both families)' if mode != 'java' else '(Java only)'}", zips == want_zips)
        want_inst = set(RA.native_installers(V, appimage=True).values()) & {p.name for p in d.iterdir()} if mode == "native" else set(RA.java_installers(V).values())
        check(f"select --mode {mode}: only {'native' if mode == 'native' else 'Java'} installers", inst == want_inst, str(inst ^ want_inst))
    # the CI attach job for mode `both` is handed the native runner folder only: it must yield the four native zips and nothing else
    only_native = W / "native-only"
    shutil.copytree(W / "final", only_native, dirs_exist_ok=True)
    sel = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "select", "--version", V, "--mode", "both", "--part", "zips", "--dir", str(only_native)]).stdout.split()
    check("attach job in mode both (--part zips): exactly the four native zips from the native artifacts",
          sorted(Path(x).name for x in sel) == sorted(RA.zips(V)["native"].values()))
    everything = sh([sys.executable, str(REPO / "tools/release/release_assets.py"), "select", "--version", V, "--mode", "both", "--dir", str(only_native)]).stdout.split()
    check("  (without --part the native .deb / tarball - same names as the Java ones - would be picked: the workflow must pass --part zips in mode both)",
          any(Path(x).name.endswith((".deb", ".tar.gz")) for x in everything))


# ---------------------------------------------------------------------------------------------------------- rust + bridge
def pretend_props(platform):
    return {"windows-x64": ["-Dos.name=Windows 11", "-Dos.arch=amd64"], "macos-arm64": ["-Dos.name=Mac OS X", "-Dos.arch=aarch64"],
            "macos-x64": ["-Dos.name=Mac OS X", "-Dos.arch=x86_64"], "linux-x64": []}[platform]


def tree_of(root):
    out = {}
    for base, _, names in os.walk(root):
        for n in names:
            p = Path(base) / n
            out[str(p.relative_to(root))] = (p.stat().st_size, sha(p), os.access(p, os.X_OK))
    return out


def step_rust():
    print("== rust: app_update::install_zip on every zip")
    zipcheck = RS / "target/debug/examples/native_zip_check"
    r = sh([str(RS / "gate/lib/cargo-fast"), "build", "-q", "-p", "velo-system", "--example", "native_zip_check"], cwd=RS)
    if r.returncode != 0:
        check("build native_zip_check", False, r.stderr[-400:])
        return
    for p in PLATFORMS:
        home = W / f"home-rust-{p}"
        shutil.rmtree(home, ignore_errors=True)
        home.mkdir(parents=True)
        pretend = {"windows-x64": "windows", "linux-x64": "", "macos-arm64": "macos-arm64", "macos-x64": "macos-x64"}[p]
        copy = home / RA.zips(V)["native"][p]            # install_zip deletes the zip it unpacked
        shutil.copy2(OUT / RA.zips(V)["native"][p], copy)
        r = sh([str(zipcheck), str(copy), V, JDK, *([pretend] if pretend else [])], env={**ENV, "HOME": str(home)})
        check(f"rust accepts the {p} zip and stages it", r.returncode == 0 and "accepted; staged: true" in r.stdout, r.stdout[-300:])


def java_cmd(home, platform, *tail, props=()):
    jars = G.JARS
    return [G.JAVA, "--enable-native-access=ALL-UNNAMED", f"-Duser.home={home}", f"-Djava.io.tmpdir={home}/tmp", *pretend_props(platform), *props,
            "-cp", f"{NEW_CLASSES}:{G.GATE_CLASSES}:{jars}", "net.veloclient.launcher.launch.PipelineGate", *tail]


NEW_CLASSES = W / "javac"


_compiled = []


def compile_java():
    if _compiled:
        return _compiled[0]
    _compiled.append(_compile_java())
    return _compiled[0]


def _compile_java():
    """The Java launcher's changed sources (NativeHop, AppUpdate, UpdateService, TesterUpdate, LauncherApp) over the reference jar + the gate class."""
    NEW_CLASSES.mkdir(parents=True, exist_ok=True)
    src = REPO / "launcher/src/main/java/net/veloclient/launcher"
    files = [src / "launch" / n for n in ("NativeHop.java", "AppUpdate.java", "UpdateService.java", "TesterUpdate.java")] + [src / "LauncherApp.java", HERE / "PipelineGate.java"]
    r = sh([G.JAVAC, "-nowarn", "-d", str(NEW_CLASSES), "-cp", G.JARS, *map(str, files)])
    return check("the Java launcher's changed sources compile over the 1.6.2.2 reference", r.returncode == 0, r.stderr[-800:])


def run_java(home, platform, *tail, props=(), env_extra=None):
    (home / "tmp").mkdir(parents=True, exist_ok=True)
    r = sh(java_cmd(home, platform, *tail, props=props), env={"PATH": os.environ["PATH"], "HOME": str(home), "LC_ALL": "C.UTF-8", **(env_extra or {})}, cwd=home)
    line = next((l for l in r.stdout.splitlines() if l.startswith("@@")), None)
    return json.loads(line[2:]) if line else {"crash": (r.stdout + r.stderr)[-600:]}


def step_bridge():
    print("== bridge: the Java launcher's NativeHop unpacks like Rust")
    if not compile_java():
        return
    for p in PLATFORMS:
        jhome = W / f"home-java-{p}"
        shutil.rmtree(jhome, ignore_errors=True)
        jhome.mkdir(parents=True)
        zipfile_ = jhome / RA.zips(V)["native"][p]        # installZip deletes the zip it unpacked
        shutil.copy2(OUT / RA.zips(V)["native"][p], zipfile_)
        res = run_java(jhome, p, "install", str(zipfile_), V)
        if not check(f"java NativeHop.installZip takes the {p} zip", res.get("ok") is True, str(res)[:400]):
            continue
        rroot = W / f"home-rust-{p}/.velo-client/launcher-native"
        jroot = Path(res["root"])
        rt, jt = tree_of(rroot / V), tree_of(jroot / V)
        diff = sorted(set(rt) ^ set(jt)) + [k for k in rt if k in jt and rt[k] != jt[k]]
        check(f"  {p}: same files, bytes and executable bit as Rust ({len(rt)} files)", rt == jt and bool(rt), str(diff[:6]))
        check(f"  {p}: current.txt = {V} on both", (rroot / "current.txt").read_text() == (jroot / "current.txt").read_text() == V)
    # the same unsafe-entry rules as Rust: an evil zip must not leave its folder
    evil = W / "evil.zip"
    with zipfile.ZipFile(evil, "w") as z:
        z.writestr("velo-launcher-app.json", json.dumps({"version": V, "kind": "native", "platform": "linux-x64", "javaFeature": 25, "binary": "velo-launcher", "files": ["velo-launcher"]}))
        z.writestr("velo-launcher", "x")
        for bad in ("../escape.txt", "/abs.txt", "a\\b.txt", "c:evil.txt"):
            z.writestr(bad, "x")
    jhome = W / "home-java-evil"
    shutil.rmtree(jhome, ignore_errors=True)
    jhome.mkdir(parents=True)
    res = run_java(jhome, "linux-x64", "install", str(evil), V)
    stray = [p for p in jhome.rglob("*") if p.is_file() and p.name in ("escape.txt", "abs.txt", "evil.txt", "a\\b.txt")]
    check("java NativeHop: ../, absolute, backslash and drive-letter entries are skipped (as Rust)", res.get("ok") is True and not stray, str(stray))
    for label, change in (("wrong Java", {"javaFeature": 21}), ("wrong platform", {"platform": "windows-x64"}), ("not native", {"kind": "app"}), ("missing file", {"files": ["velo-launcher", "gone.dat"]})):
        bad = W / "bad.zip"
        manifest = {"version": V, "kind": "native", "platform": "linux-x64", "javaFeature": 25, "binary": "velo-launcher", "files": ["velo-launcher"], **change}
        with zipfile.ZipFile(bad, "w") as z:
            z.writestr("velo-launcher-app.json", json.dumps(manifest))
            z.writestr("velo-launcher", "x")
        jhome = W / "home-java-bad"
        shutil.rmtree(jhome, ignore_errors=True)
        jhome.mkdir(parents=True)
        res = run_java(jhome, "linux-x64", "install", str(bad), V)
        check(f"java NativeHop refuses a zip with {label}, nothing staged", res.get("ok") is False and not (Path(res["root"]) / "current.txt").exists(), str(res)[:300])


def step_hop():
    print("== hop: NativeHop.hop with a stand-in native launcher (a shell script that writes its arguments)")
    if not compile_java():
        return
    zip_ = W / "hop.zip"
    manifest = {"version": V, "kind": "native", "platform": "linux-x64", "javaFeature": 25, "binary": "velo-launcher", "files": ["velo-launcher"]}
    with zipfile.ZipFile(zip_, "w") as z:
        z.writestr("velo-launcher-app.json", json.dumps(manifest))
        z.writestr("velo-launcher", "#!/bin/sh\nprintf '%s\\n' \"$@\" > \"$HOME/hop-args.txt\"\n")

    dead = W / "hop-dead.zip"        # a native build that cannot start here: the loader refuses it at once
    with zipfile.ZipFile(dead, "w") as z:
        z.writestr("velo-launcher-app.json", json.dumps(manifest))
        z.writestr("velo-launcher", "#!/bin/sh\nexit 127\n")

    def fresh(name, engine_file=None, policy=None, stage=True, markers=None, version_shift=None, use=None):
        home = W / f"home-hop-{name}"
        shutil.rmtree(home, ignore_errors=True)
        home.mkdir(parents=True)
        res = {}
        if stage:
            shutil.copy2(use or zip_, home / "hop.zip")      # installZip deletes the zip it unpacked
            res = run_java(home, "linux-x64", "install", str(home / "hop.zip"), V, props=["-Djpackage.app-path=/opt/velo/bin/Velo Client Launcher"])
        root = Path(res["root"]) if res else None
        if root is None:
            root = Path(run_java(home, "linux-x64", "engine")["root"])
        root.parent.mkdir(parents=True, exist_ok=True)
        if engine_file:
            (root.parent / "launcher-engine").write_text(engine_file)
        if policy:
            (root.parent / "launcher-engine-policy").write_text(policy)
        for n, text in (markers or {}).items():
            (root / n).parent.mkdir(parents=True, exist_ok=True)
            (root / n).write_text(text)
        return home, root

    def hop(home, *a, props=(), env_extra=None):
        res = run_java(home, "linux-x64", "hop", *a, props=["-Djpackage.app-path=/opt/velo/bin/Velo Client Launcher", *props], env_extra=env_extra)
        args_file = home / "hop-args.txt"
        return res, (args_file.read_text().splitlines() if args_file.exists() else None)

    home, root = fresh("default")
    res, got = hop(home, "--launch", "pvp")
    check("engine unset: no hop (Java is the default)", res.get("hopped") is False and got is None, str(res)[:200])
    home, root = fresh("policy", policy="native")
    res, got = hop(home, "--launch", "pvp")
    check("server says native (cached policy): hops, child gets the arguments, --app-hop, --installed-exe, -Dvelo.fromJava, -Dvelo.installedJava",
          res.get("hopped") is True and got is not None and got[:2] == ["--launch", "pvp"] and f"--app-hop={V}" in got and "--installed-exe=/opt/velo/bin/Velo Client Launcher" in got
          and "-Dvelo.fromJava=true" in got and any(x.startswith("-Dvelo.installedJava=") for x in got), f"{res} {got}")
    check("  the boot marker booting-<v> = 1 is written (the native launcher's started() clears it)", (root / f"booting-{V}").read_text() == "1")
    home, root = fresh("file-beats-policy", engine_file="java", policy="native")
    res, got = hop(home)
    check("player's launcher-engine file (java) beats the server's native", res.get("hopped") is False and got is None)
    home, root = fresh("file-native", engine_file="native\n", policy="java")
    res, got = hop(home)
    check("player's launcher-engine file (native) beats the server's java", res.get("hopped") is True and got is not None)
    home, root = fresh("flag-beats-file", engine_file="native")
    res, got = hop(home, props=["-Dvelo.engine=java"])
    check("-Dvelo.engine=java beats the file", res.get("hopped") is False and got is None)
    home, root = fresh("env-flag", policy="native")
    res, got = hop(home, env_extra={"VELO_ENGINE": "java"})
    check("env VELO_ENGINE=java (what the Rust hand-back sets) beats the policy: no ping-pong", res.get("hopped") is False and got is None)
    home, root = fresh("arg-engine", policy="native")
    res, got = hop(home, "--engine=java")
    check("--engine=java writes the file and stays Java", res.get("hopped") is False and res.get("engineFile", "").strip() == "java" and got is None, str(res)[:200])
    home, root = fresh("failed", policy="native", markers={f"failed-{V}": "x"})
    res, got = hop(home)
    check("failed-<v> marker: no hop", res.get("hopped") is False and got is None)
    home, root = fresh("booting-twice", policy="native", markers={f"booting-{V}": "2"})
    old = Path(root / f"booting-{V}")
    os.utime(old, (1_700_000_000, 1_700_000_000))
    res, got = hop(home)
    check("started twice without a window (booting-<v> = 2, old): marked failed, Java starts", res.get("hopped") is False and (root / f"failed-{V}").exists() and got is None)
    home, root = fresh("booting-once", policy="native", markers={f"booting-{V}": "1"})
    res, got = hop(home)
    check("one earlier start without a window: tried once more (booting-<v> = 2)", res.get("hopped") is True and (root / f"booting-{V}").read_text() == "2")
    home, root = fresh("dies-at-once", policy="native", use=dead)
    res, got = hop(home)
    check("the native binary dies at once (exit 127): this very start stays Java, no failed marker yet, the try is counted",
          res.get("hopped") is False and not (root / f"failed-{V}").exists() and (root / f"booting-{V}").read_text() == "1", str(res)[:200])
    res, got = hop(home)
    check("  the second start that dies at once marks the version failed (no more silent starts), Java runs",
          res.get("hopped") is False and (root / f"failed-{V}").exists())
    home, root = fresh("stale", policy="native")
    (root / "current.txt").write_text("1.5.0")
    res, got = hop(home)
    check("a native version older than the installed Java launcher is not started", res.get("hopped") is False and got is None)
    home, root = fresh("not-installed", policy="native")
    res = run_java(home, "linux-x64", "hop")        # no -Djpackage.app-path: started from the source tree
    check("not an installed launcher (no jpackage.app-path): no hop", res.get("hopped") is False)
    home, root = fresh("nothing-staged", policy="native", stage=False)
    res, got = hop(home)
    check("engine native but nothing unpacked yet: Java starts (the update check unpacks it for the next start)", res.get("hopped") is False and got is None)


def step_engine():
    print("== engine: the Rust side (engine.rs, app_update::dirs_with, update policy parsing)")
    r = sh(["cargo", "test", "-q", "-p", "velo-system", "--lib", "--", "engine", "app_update::tests"], cwd=RS)
    check("cargo test: precedence, --engine, hand-back to Java, Java install's runtime path", r.returncode == 0 and "0 failed" in r.stdout, r.stdout[-600:] + r.stderr[-300:])


# ---------------------------------------------------------------------------------------------------------- updaters
LINUX_PROPS = {"jpackage.app-path": "{HOME}/app/bin/velo-launcher", "os.name": "Linux"}


def gh_asset(name, body, i, version=V):
    return G.asset(name, body, i, url=f"https://github.com/velo345/velo-client/releases/download/v{version}/{name}")


def release_listing(mode, bodies):
    """GitHub's JSON for a release in `mode`: the file names RA promises, real bytes where we have them, digests of the bytes."""
    assets = []
    for i, n in enumerate(sorted(RA.expected(V, mode)), 1):
        assets.append(gh_asset(n, bodies.get(n, f"placeholder {n}".encode()), i))
    rel = G.release(f"v{V}", assets)
    rel.update({"name": f"Velo Client {V}", "published_at": "2026-12-02T10:00:00Z"})   # fields GitHub has and the mirror copies
    return [rel]


def step_updaters():
    print("== updaters: gate/system's fake update server, Java (1.6.2.2 in the field) vs Rust")
    G.CACHE.mkdir(parents=True, exist_ok=True)
    G.GATE_CLASSES.mkdir(parents=True, exist_ok=True)
    if not (G.GATE_CLASSES / "SystemGate.class").exists():
        sh([G.JAVAC, "-nowarn", "-d", str(G.GATE_CLASSES), "-cp", G.JARS, str(G.HERE / "SystemGate.java")])
    r = sh([str(RS / "gate/lib/cargo-fast"), "build", "-q", "-p", "velo-system", "--example", "system_gate"], cwd=RS)
    if r.returncode != 0:
        check("build system_gate", False, r.stderr[-300:])
        return
    java_zip = G.app_zip("java", version=V)
    native_real = (OUT / RA.zips(V)["native"]["linux-x64"]).read_bytes()
    java_name, native_name = RA.zips(V)["java"]["linux-x64"], RA.zips(V)["native"]["linux-x64"]
    bodies = {java_name: java_zip, native_name: native_real}
    props = {**G.APPPROPS, **LINUX_PROPS, "velo.noAppUpdate": "false"}

    def both_sides(name, scenario, expect=None):
        res = {side: G.run_side(name, scenario, side) for side in ("java", "rust")}
        a, b = ({k: v for k, v in res[s].items() if k not in ("tree", "programs")} for s in ("java", "rust"))
        same = a == b and "crash" not in a
        check(f"{name}: Java and Rust agree", same, f"java={json.dumps(a)[:300]} rust={json.dumps(b)[:300]}")
        return res

    for mode in ("both", "native"):
        listing = release_listing(mode, bodies)
        mirror = MJ.transform(json.loads(json.dumps(listing)), {V})
        # 1. the installer each OS's updater would take, from GitHub's list
        for label, extra, expect_name in (
                ("linux", {"jpackage.app-path": "{BIN}/velo-launcher", "os.name": "Linux"}, RA.installer_pick(sorted(RA.expected(V, mode)), "linux-x64")),
                ("windows-wix", {"jpackage.app-path": "/p/Velo/Velo Client Launcher.exe", "os.name": "Windows 11"}, RA.installer_pick(sorted(RA.expected(V, mode)), "windows-x64", False)),
                ("mac-arm", {"jpackage.app-path": "/Applications/Velo", "os.name": "Mac OS X", "os.arch": "aarch64"}, RA.installer_pick(sorted(RA.expected(V, mode)), "macos-arm64")),
                ("mac-x64", {"jpackage.app-path": "/Applications/Velo", "os.name": "Mac OS X", "os.arch": "x86_64"}, RA.installer_pick(sorted(RA.expected(V, mode)), "macos-x64"))):
            name = f"pipeline-{mode}-check-{label}"
            G.checkS(name, G.ok(listing), extra)
            res = both_sides(name, G.S[name])
            got = res["rust"].get("installer")
            check(f"  {name}: the picked installer is {expect_name}", got == expect_name and res["java"].get("installer") == expect_name, f"rust={got} java={res['java'].get('installer')}")
        # 2. through the mirror (GitHub answers 403): releases.json made by mirror_releases_json.py
        name = f"pipeline-{mode}-check-mirror"
        G.checkS(name, {G.GITHUB: [{"status": 403, "body": "limit"}], G.MIRROR: [{"body": json.dumps(mirror)}]}, {"jpackage.app-path": "{BIN}/velo-launcher", "os.name": "Linux"})
        res = both_sides(name, G.S[name])
        check(f"  {name}: all download URLs of the mirror point at velo-client.com/dl/v{V}/", all(a["browser_download_url"].startswith(f"https://velo-client.com/dl/v{V}/") for a in mirror[0]["assets"]))
        # 3. the installer-free update: each launcher downloads ITS zip (the real native one for Rust) and unpacks it
        def data(side, listing=listing):
            zname = java_name if side == "java" else native_name
            zbytes = java_zip if side == "java" else native_real
            routes = {G.GITHUB: [{"body": json.dumps(listing)}], f"https://velo-client.com/dl/v{V}/{zname}": [{"base64": G.b64(zbytes)}]}
            return {"routes": routes, "properties": G.pre_props(**props)}
        name = f"pipeline-{mode}-prepare"
        G.scenario(name, "prepare", data=data, files={}, tools=["dpkg"], binary=True)
        res = both_sides(name, G.S[name])
        check(f"  {name}: each side downloaded its own zip ({V}) and staged it", all(res[s].get("ready") in (True, None) for s in res) and any(V in str(r.get("requests")) for r in res.values()), str({s: {k: v for k, v in r.items() if k not in ("tree", "programs")} for s, r in res.items()})[:500])
        # (the gate's tree() folds launcher-native/ into launcher-app/ and names the top-level main file / manifest <main> / <manifest>)
        rust_tree, java_tree = res["rust"].get("tree") or {}, res["java"].get("tree") or {}
        top = f".velo-client-dev/launcher-app/{V}/"
        check(f"  {name}: Rust unpacked the real native zip (main file, manifest, resources/gamejars) and pointed current.txt at {V}",
              top + "<main>" in rust_tree and top + "<manifest>" in rust_tree and any(k.startswith(top + "resources/gamejars/") for k in rust_tree) and any(k.startswith(".velo-client-dev/launcher-app/current.txt ") for k in rust_tree), str(list(rust_tree)[:6]))
        check(f"  {name}: Java unpacked its own zip the same way (main file, manifest, current.txt)", top + "<main>" in java_tree and top + "<manifest>" in java_tree and any(k.startswith(".velo-client-dev/launcher-app/current.txt ") for k in java_tree), str(list(java_tree)[:6]))
    # tester builds: both families in the list; the Java tester takes -app-, the Rust one -native-
    tz_java, tz_native = f"velo-client-tester-{V}-app-linux-x64.zip", f"velo-client-tester-{V}-native-linux-x64.zip"

    def tester_data(side):
        zname = tz_java if side == "java" else tz_native
        zbytes = java_zip if side == "java" else native_real
        files = [{"name": n, "size": 5} for n in (tz_java, tz_native, f"velo-client-tester-{V}-native-amd64.deb", f"velo-client-tester-{V}-macos-arm64.dmg")]
        files = [f if f["name"] != zname else {"name": zname, "size": len(zbytes)} for f in files]
        return {"routes": {f"{G.BASE}/v1/tester/builds": [{"body": json.dumps({"builds": [{"version": V, "notes": "n", "engines": {"java": ["linux-x64"], "native": ["linux-x64"]}, "files": files}]})}],
                           f"{G.BASE}/v1/tester/file?version={V}&name={zname}": [{"base64": G.b64(zbytes)}]},
                "properties": G.pre_props(**props)}
    G.scenario("pipeline-tester-both-families", "testerupdate", data=tester_data, files={}, tools=[], binary=True)
    res = both_sides("pipeline-tester-both-families", G.S["pipeline-tester-both-families"])
    top = f".velo-client-dev/launcher-app/{V}/"
    rt, jt = res["rust"].get("tree") or {}, res["java"].get("tree") or {}
    check("  pipeline-tester-both-families: the Rust tester launcher unpacked the -native- zip (with resources/), the Java one its -app- zip",
          top + "<main>" in rt and any(k.startswith(top + "resources/") for k in rt) and top + "<main>" in jt and not any(k.startswith(top + "resources/") for k in jt), str(list(rt)[:5]))
    # the update policy answer both launchers read (the new fields are ignored by launchers that don't know them)
    pol = {"minimum": "1.6.0", "message": "m", "engine": "native", "testerEngine": "native"}
    G.scenario("pipeline-policy-with-engine", "policy", data={"routes": {f"{G.BASE}/v1/update-policy": [{"body": json.dumps(pol)}]}, "properties": G.pre_props()})
    both_sides("pipeline-policy-with-engine", G.S["pipeline-policy-with-engine"])


# ---------------------------------------------------------------------------------------------------------- main
def main():
    steps = [("names", step_names), ("server", step_server), ("package", step_package), ("modes", step_modes), ("rust", step_rust), ("bridge", step_bridge),
             ("hop", step_hop), ("engine", step_engine), ("updaters", step_updaters)]
    needs_package = ("modes", "rust", "bridge", "hop", "updaters")
    for name, fn in steps:
        if wanted(name) or (name == "package" and args.only in needs_package):
            fn()
    print(f"\n{len(passes)} ok, {len(fails)} failed")
    if not args.keep:
        shutil.rmtree(W, ignore_errors=True)
        shutil.rmtree(G.CACHE / "home-single", ignore_errors=True)
    for f in fails:
        print("  FAIL:", f)
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())

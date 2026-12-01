#!/usr/bin/env python3
"""End to end, ONCE, for the switch to the native launcher (docs/rust-launcher-release-checklist.md, "the one real test"): a Java
launcher "in the field" (the reference build, made a public 1.6.1.0) is offered a release that carries the Java app zip WITH the bridge
(compiled from the working tree with javac, no Gradle) and the native zip (made by package-native.sh around the REAL release binary).
It updates itself, restarts, hops into the real Rust binary, which opens its window (a real screenshot of Home); a second start stays
native; then the server policy flips to java and the next start is the Java launcher again (and back to native).

  gate/pipeline/e2e.py [--version 1.6.1.5] [--binary <velo-launcher>] [--keep] [--skip-build]

What is real: both launchers' own code, the zips and their checks, the hop, the boot markers, the policy cache on both sides, the
windows (a virtual KWin, nothing on the owner's screen). What is faked: the internet. Everything runs in `unshare -rn` (user + network
namespace: no real network at all); a small HTTPS server on the namespace's loopback plays api.github.com / github.com / the Velo
server (Java trusts its throwaway certificate through a trust store and finds it through -Djdk.net.hosts.file; the native launcher
reads the policy over plain HTTP from VELO_SERVER_URL). The Install & Restart click is the one step not driven: the update is
staged exactly as the background update does it and the NEXT START is the restart (the relaunch script itself is not part of this).

The native binary's own version (compiled in) is the release's version: pass --version when the binary is not 1.6.1.5.
Needs: JDK 25, the reference build (VELO_GATE_APP, default ~/.velo-client-dev/launcher-app/1.6.2.2), kwin_wayland, spectacle, openssl,
keytool, ip. Scratch: ~/.cache/velo-rs-gate/release-e2e/run (kept until the next run). Disk: about 2 GB while it runs.
Result: out/ in the scratch folder (screenshots, logs, result.txt); exit code 0 only when every check is ok.
"""
import argparse, hashlib, json, os, re, shutil, signal, subprocess, sys, threading, time, zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
RS = HERE.parent.parent
REPO = RS.parent
sys.path.insert(0, str(REPO / "tools/release"))
import release_assets as RA  # noqa: E402

JH = Path(os.environ.get("JAVA_HOME_25", "/usr/lib/jvm/java-25-amazon-corretto"))
REF = Path(os.environ.get("VELO_GATE_APP", Path.home() / ".velo-client-dev/launcher-app/1.6.2.2"))
S = Path(os.environ.get("VELO_E2E_DIR", Path.home() / ".cache/velo-rs-gate/release-e2e/run"))
OLD = "1.6.1.0"
PORT_HTTP = 8787
HOSTS = ["api.github.com", "github.com", "velo-client.com", "api.velo-client.com", "objects.githubusercontent.com"]
HOME = S / "home"
ROOT = HOME / ".velo-client"           # a public (dev=false) launcher's data folder
OUT = S / "out"
PLATFORM = "linux-x64"


def sh(cmd, **kw):
    r = subprocess.run(cmd, capture_output=True, text=True, **kw)
    if r.returncode != 0:
        raise SystemExit(f"command failed: {cmd}\n{r.stdout[-800:]}\n{r.stderr[-800:]}")
    return r


# ------------------------------------------------------------------------------------------------------------ prepare
def prepare(version, binary, skip_build):
    if not skip_build:
        shutil.rmtree(S, ignore_errors=True)
    S.mkdir(parents=True, exist_ok=True)
    for d in ("old/app", "old/bin", "new", "release", "classes", "tmp", "out", "certs", "fxmods"):
        (S / d).mkdir(parents=True, exist_ok=True)
    if skip_build and (S / "release").exists() and any((S / "release").iterdir()):
        print("skip-build: reusing", S / "release")
    else:
        build_java(version)
        build_native(version, binary)
        build_release(version)
    seed_home()
    certs()
    old_install()
    (S / "policy.json").write_text(json.dumps({"minimum": None, "message": None, "engine": "native", "testerEngine": "java"}))


def build_java(version):
    print("== compiling the launcher from the working tree (javac, no Gradle)")
    c = REPO / "src/client/java/net/veloclient/velo/client"
    sources = [str(p) for p in (REPO / "launcher/src/main/java").rglob("*.java")]
    sources += [str(c / "cosmetics/aura/AuraEffects.java"), str(c / "cosmetics/killfx/KillFxEffects.java"), str(c / "namestyle/NameStyle.java"),
                str(c / "namestyle/NameStyleEffects.java"), str(c / "cosmetics/capeart/CapeArt.java"), str(c / "cosmetics/wings/WingRigs.java"),
                str(c / "cosmetics/wear/WearTint.java")] + [str(p) for p in (c / "clips/core").glob("*.java")]
    for f in REF.glob("javafx-*.jar"):
        link = S / "fxmods" / f.name
        if not link.exists():
            link.symlink_to(f)
    (S / "sources.txt").write_text("\n".join(sources))
    sh([str(JH / "bin/javac"), "-nowarn", "-proc:none", "-encoding", "UTF-8", "--module-path", str(S / "fxmods"), "--add-modules",
        "javafx.controls,javafx.graphics,javafx.swing", "--add-exports", "javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED", "--add-exports",
        "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED", "--add-exports", "javafx.graphics/com.sun.javafx.tk.quantum=ALL-UNNAMED", "-cp",
        ":".join(str(REF / n) for n in ("gson-2.11.0.jar", "webp-imageio-0.1.6.jar", "error_prone_annotations-2.27.0.jar")),
        "-d", str(S / "classes"), "@" + str(S / "sources.txt")])
    # the new launcher.jar = the reference jar (all its generated resources) + the freshly compiled classes + the source resources
    props = S / "tmp/newprops/net/veloclient/launcher"
    props.mkdir(parents=True, exist_ok=True)
    (props / "version.properties").write_text(f"version={version}\ndev=false\n")
    jar = S / "new/launcher.jar"
    shutil.copyfile(REF / "launcher.jar", jar)
    sh([str(JH / "bin/jar"), "--update", "--file", str(jar), "-C", str(S / "classes"), ".", "-C", str(REPO / "launcher/src/main/resources"), ".",
        "-C", str(S / "tmp/newprops"), "."])
    # the Java app zip, as launcher/build.gradle makes it (flat, manifest first)
    ref_manifest = json.loads((REF / "velo-launcher-app.json").read_text())
    names = sorted(p.name for p in REF.glob("*.jar"))
    manifest = {"version": version, "platform": PLATFORM, "javaFeature": 25, "files": names, "javaOptions": ref_manifest["javaOptions"]}
    zpath = S / "release" / f"velo-client-launcher-{version}-app-{PLATFORM}.zip"
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_STORED) as z:
        z.writestr("velo-launcher-app.json", json.dumps(manifest, separators=(",", ":")))
        for n in names:
            z.write(jar if n == "launcher.jar" else REF / n, n)
    print("java app zip:", zpath.name, zpath.stat().st_size // 1_000_000, "MB")


def build_native(version, binary):
    print("== packaging the REAL release binary (package-native.sh)")
    gj = S / "gamejars"
    gj.mkdir(exist_ok=True)
    for mc in ["1.8.9", "1.21.1", "1.21.10", "1.21.11", "26.1", "26.2", "26.3"]:
        with zipfile.ZipFile(gj / f"{mc}.jar", "w") as z:
            z.writestr("fabric.mod.json", json.dumps({"id": "velo-client", "version": version}))
    (gj / "build.properties").write_text("builtAt=1\n")
    env = {**os.environ, "GAMEJARS": str(gj)}
    sh([str(RS / "packaging/package-native.sh"), version, "--platform", PLATFORM, "--binary", str(binary), "--out", str(S / "native-dist"),
        "--java-home", str(JH), "--no-runtime"], env=env)
    shutil.copy(S / "native-dist" / f"velo-client-launcher-{version}-native-{PLATFORM}.zip", S / "release")
    shutil.rmtree(S / "native-dist")


def build_release(version):
    """Every file name a mode `native` release carries; the two zips are real, the other installers tiny stand-ins."""
    for name in sorted(RA.expected(version, "native")):
        p = S / "release" / name
        if not p.exists():
            p.write_bytes(b"stand-in for " + name.encode())
    names = sorted(p.name for p in (S / "release").iterdir())
    errors = RA.check(names, version, "native")
    assert not errors, errors
    assets = []
    for i, n in enumerate(names):
        p = S / "release" / n
        digest = "sha256:" + hashlib.sha256(p.read_bytes()).hexdigest() if n.endswith(".zip") else None
        assets.append({"id": 1000 + i, "name": n, "size": p.stat().st_size, "digest": digest, "updated_at": "2026-12-02T10:00:00Z",
                       "browser_download_url": f"https://github.com/velo345/velo-client/releases/download/v{version}/{n}"})
    rel = {"tag_name": f"v{version}", "name": f"Velo Client {version}", "draft": False, "prerelease": False, "body": "End to end test release.",
           "html_url": f"https://github.com/velo345/velo-client/releases/tag/v{version}", "published_at": "2026-12-02T10:00:00Z", "assets": assets}
    (S / "releases.json").write_text(json.dumps([rel]))
    print("fake release:", len(assets), "assets")


def seed_home():
    shutil.rmtree(HOME, ignore_errors=True)
    config = ROOT / "config"
    config.mkdir(parents=True)
    # a made-up session (placeholder token that never expires): nothing tries to refresh it, nothing signs in anywhere
    (config / "account.json").write_text(json.dumps({"accounts": [{"minecraftAccessToken": "fake-token", "accessTokenExpiresAtEpochMillis": 4102444800000,
        "microsoftRefreshToken": "fake-refresh", "uuid": "00000000000040008000000000000001", "username": "TestPlayer"}],
        "activeUuid": "00000000000040008000000000000001"}))
    (config / "interface.json").write_text(json.dumps({"sounds": False, "titleMusic": False, "guides": False}))
    (config / "launcher-settings.json").write_text("{}")   # autoUpdate defaults to on: the background update runs by itself
    inst = ROOT / "instances" / "p-survival"
    (inst / "mods").mkdir(parents=True)
    (inst / "instance.json").write_text(json.dumps({"id": "p-survival", "name": "Survival", "mcVersion": "1.21.11",
        "icon": {"kind": "BUILTIN", "value": "sword"}, "createdAtEpochMillis": 1796000000000 - 9 * 86400000}))


def certs():
    d = S / "certs"
    san = ",".join("DNS:" + h for h in HOSTS)
    sh(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=velo-e2e", "-addext", "subjectAltName=" + san,
        "-keyout", str(d / "key.pem"), "-out", str(d / "cert.pem")])
    (d / "trust.jks").unlink(missing_ok=True)
    sh(["keytool", "-importcert", "-noprompt", "-alias", "e2e", "-file", str(d / "cert.pem"), "-keystore", str(d / "trust.jks"), "-storepass", "changeit"])
    (d / "hosts").write_text("".join(f"127.0.0.1 {h}\n" for h in HOSTS))


def old_install():
    """The launcher in the field: jpackage's layout (bin/<exe> + app/), the reference jars, its launcher.jar a public build of OLD."""
    app = S / "old/app"
    for f in REF.glob("*.jar"):
        if f.name != "launcher.jar" and not (app / f.name).exists():
            os.link(f, app / f.name)
    props = S / "tmp/oldprops/net/veloclient/launcher"
    props.mkdir(parents=True, exist_ok=True)
    (props / "version.properties").write_text(f"version={OLD}\ndev=false\n")
    jar = app / "launcher.jar"
    shutil.copyfile(REF / "launcher.jar", jar)
    sh([str(JH / "bin/jar"), "--update", "--file", str(jar), "-C", str(S / "tmp/oldprops"), "."])
    opts = json.loads((REF / "velo-launcher-app.json").read_text())["javaOptions"]
    opts = [o.replace("$APPDIR", '"$APP"') for o in opts if not o.startswith("-Djpackage.app-version")]
    cp = ":".join(f'"$APP/{n}"' for n in ("launcher.jar", "gson-2.11.0.jar", "webp-imageio-0.1.6.jar", "error_prone_annotations-2.27.0.jar"))
    script = f"""#!/bin/sh
# jpackage's launcher, in miniature: the options are the ones the app zip's manifest lists
APP="$(dirname "$(readlink -f "$0")")/../app"
exec "{JH}/bin/java" -Djpackage.app-path="$(readlink -f "$0")" -Djpackage.app-version={OLD} -Duser.home="{HOME}" -Duser.language=en \\
  -Dvelo.serverUrl=http://127.0.0.1:{PORT_HTTP} -Djdk.net.hosts.file="{S / 'certs/hosts'}" -Djavax.net.ssl.trustStore="{S / 'certs/trust.jks'}" \\
  -Djavax.net.ssl.trustStorePassword=changeit {' '.join(opts)} -cp {cp} net.veloclient.launcher.LauncherApp "$@"
"""
    exe = S / "old/bin/Velo Client Launcher"
    exe.write_text(script)
    exe.chmod(0o755)


# ------------------------------------------------------------------------------------------------------------ the fake internet
def serve():
    import http.server, ssl

    class H(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, fmt, *a):
            with open(OUT / "server.log", "a") as f:
                f.write(f"{time.strftime('%H:%M:%S')} {self.headers.get('Host', '-')} {self.requestline} -> {fmt % a}\n")

        def send_bytes(self, code, body, ctype="application/json"):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            host, path = self.headers.get("Host", "").split(":")[0], self.path
            if path.startswith("/v1/update-policy"):
                return self.send_bytes(200, (S / "policy.json").read_bytes())
            if host == "api.github.com" and path.startswith("/repos/velo345/velo-client/releases"):
                return self.send_bytes(200, (S / "releases.json").read_bytes())
            m = re.match(r"/velo345/velo-client/releases/download/v[^/]+/([^/?]+)$", path) if host == "github.com" else None
            if m and (S / "release" / m.group(1)).is_file():
                f = S / "release" / m.group(1)
                size, start = f.stat().st_size, 0
                rng = re.match(r"bytes=(\d+)-", self.headers.get("Range", ""))
                if rng:
                    start = int(rng.group(1))
                self.send_response(206 if start else 200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(size - start))
                if start:
                    self.send_header("Content-Range", f"bytes {start}-{size - 1}/{size}")
                self.end_headers()
                with open(f, "rb") as fh:
                    fh.seek(start)
                    shutil.copyfileobj(fh, self.wfile, 1 << 20)
                return
            self.send_bytes(404, b"{}")

    class Quiet(http.server.ThreadingHTTPServer):
        daemon_threads = True

        def handle_error(self, request, client_address):
            pass

    https = Quiet(("127.0.0.1", 443), H)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(S / "certs/cert.pem", S / "certs/key.pem")
    https.socket = ctx.wrap_socket(https.socket, server_side=True)
    http_ = Quiet(("127.0.0.1", PORT_HTTP), H)
    for srv in (https, http_):
        threading.Thread(target=srv.serve_forever, daemon=True).start()


# ------------------------------------------------------------------------------------------------------------ the scenario (inside the namespace)
class Run:
    def __init__(self, version):
        self.v = version
        self.results = []
        self.procs = []

    def check(self, name, ok, detail=""):
        self.results.append((name, bool(ok), detail))
        print(("ok   " if ok else "FAIL ") + name + (f"   [{detail}]" if detail and not ok else ""), flush=True)
        return ok

    def env(self, extra=None):
        keep = {k: v for k, v in os.environ.items() if k in ("PATH", "LANG", "XDG_RUNTIME_DIR", "WAYLAND_DISPLAY", "DISPLAY", "DBUS_SESSION_BUS_ADDRESS", "XAUTHORITY",
                                                             "XDG_SESSION_TYPE")}
        keep.update({"HOME": str(HOME), "VELO_SERVER_URL": f"http://127.0.0.1:{PORT_HTTP}", "JAVA_HOME": str(JH), "RUST_BACKTRACE": "1"})
        keep.update(extra or {})
        return keep

    def start_old(self, tag):
        """What a player does: starts the installed launcher."""
        log = open(OUT / f"{tag}.log", "w")
        p = subprocess.Popen([str(S / "old/bin/Velo Client Launcher")], env=self.env(), stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        self.procs.append(p)
        return p

    def ours(self):
        """Every live process that belongs to this test (by the throwaway home / data folder in its command line)."""
        found = []
        for d in Path("/proc").iterdir():
            if not d.name.isdigit() or int(d.name) == os.getpid():
                continue
            try:
                cmd = (d / "cmdline").read_bytes().replace(b"\0", b" ").decode(errors="replace")
            except OSError:
                continue
            if f"-Duser.home={HOME}" in cmd or str(ROOT / "launcher-native") in cmd or str(S / "old/bin") in cmd:
                found.append((int(d.name), cmd))
        return found

    def kind(self):
        """'native' / 'java' / None: which launcher is running right now."""
        kinds = set()
        for _, cmd in self.ours():
            if str(ROOT / "launcher-native") in cmd.split(" -D")[0].split("--")[0]:
                kinds.add("native")
            elif "net.veloclient.launcher.LauncherApp" in cmd:
                kinds.add("java")
        return "native" if "native" in kinds else "java" if "java" in kinds else None

    def stop_all(self):
        for sig in (signal.SIGTERM, signal.SIGKILL):
            for pid, _ in self.ours():
                try:
                    os.kill(pid, sig)
                except OSError:
                    pass
            for _ in range(40):
                if not self.ours():
                    break
                time.sleep(0.25)
        for p in self.procs:
            p.poll()

    def wait(self, what, cond, seconds):
        end = time.time() + seconds
        while time.time() < end:
            if cond():
                return True
            time.sleep(0.5)
        return False

    def read(self, rel):
        p = ROOT / rel
        return p.read_text().strip() if p.is_file() else None

    def shot(self, name):
        """The outer side (outside the namespace, where the compositor's bus is) takes the picture."""
        req = S / f"shot-{name}.req"
        req.write_text(str(OUT / f"{name}.png"))
        self.wait("screenshot", lambda: not req.exists(), 60)
        return (OUT / f"{name}.png").is_file()

    def save_logs(self, tag):
        for src, dst in ((ROOT / "updates/update.log", f"{tag}-update.log"), (ROOT / "logs/launcher.log", f"{tag}-launcher.log")):
            if src.is_file():
                shutil.copy(src, OUT / dst)

    # --------------------------------------------------------------- phases
    def scenario(self):
        v = self.v
        native_bin = ROOT / "launcher-native" / v / "velo-launcher"

        print("== 1. the Java launcher in the field is offered the release and prepares the update by itself")
        self.start_old("p1-old")
        ok = self.wait("staged", lambda: self.read("launcher-app/current.txt") == v and (ROOT / "launcher-app" / v / "launcher.jar").is_file(), 240)
        self.check("1 the Java app zip (with the bridge) is downloaded, checked and unpacked: launcher-app/current.txt -> " + v, ok)
        self.check("1 the native zip is NOT touched by the old launcher (it has no bridge)", not (ROOT / "launcher-native").exists())
        time.sleep(2)
        self.stop_all()
        self.save_logs("p1")

        print("== 2. restart: the old launcher hops into the new Java launcher, which reads the policy and stages the native one")
        self.start_old("p2-java-bridge")
        ok = self.wait("native staged", lambda: self.read("launcher-native/current.txt") == v and native_bin.is_file(), 240)
        self.check("2 the new Java launcher unpacked the native zip: launcher-native/current.txt -> " + v, ok)
        self.check("2 the policy answer is cached: launcher-engine-policy = native", self.read("launcher-engine-policy") == "native", str(self.read("launcher-engine-policy")))
        self.check("2 the native binary is executable", native_bin.is_file() and os.access(native_bin, os.X_OK))
        self.check("2 it ran the NEW Java launcher (update.log has the app hop)", "installer-free update " + v in ((ROOT / "updates/update.log").read_text() if (ROOT / "updates/update.log").is_file() else ""))
        self.stop_all()
        self.save_logs("p2")

        print("== 3. next start: the installed launcher hops through the new Java code into the REAL Rust binary")
        self.start_old("p3-start")
        ok = self.wait("native window", lambda: self.kind() == "native" and self.read(f"launcher-native/booting-{v}") is None, 90)
        self.check("3 the Rust launcher runs (and its window is up: the boot marker is cleared)", ok, str(self.kind()))
        time.sleep(4)
        self.check("3 the Java process ended after handing over", self.kind() == "native")
        self.check("3 a screenshot of the real window (Home)", self.shot("home-first-start"))
        self.save_logs("p3")
        self.stop_all()
        log = (ROOT / "logs/launcher.log").read_text(errors="replace") if (ROOT / "logs/launcher.log").is_file() else ""
        self.check("3 launcher.log says it is the native launcher of this release", f"Velo Client Launcher {v} starting" in log and "native" in log.splitlines()[0] if log else False,
                   log[:200])

        print("== 4. a second start stays native")
        self.start_old("p4-second-start")
        ok = self.wait("native again", lambda: self.kind() == "native" and self.read(f"launcher-native/booting-{v}") is None, 90)
        self.check("4 the second start is native again, no failed marker", ok and not (ROOT / "launcher-native" / f"failed-{v}").exists())
        time.sleep(3)
        self.shot("home-second-start")
        self.stop_all()
        self.save_logs("p4")

        print("== 5. the owner flips the policy back to java: the next start runs the Java launcher again")
        # The release binary trusts only the public CA roots, so it cannot reach the fake GitHub over TLS - and its update check, which
        # fetches the policy after the release list, never runs here. What the check writes is one file (launcher-engine-policy, the
        # format both launchers read); it is written by hand for this step. So this step proves the way back as players take it: the
        # installed Java launcher reads the cached policy BEFORE it hops and stays Java. (engine::hand_back - a native launcher that is
        # already running and finds out it should be Java - is covered by the engine.rs unit tests only; the policy fetch by the
        # gate/system policy-* scenarios and the dry run; the Java launcher's own fetch is real, step 6.)
        (S / "policy.json").write_text(json.dumps({"minimum": None, "message": None, "engine": "java", "testerEngine": "java"}))
        (ROOT / "launcher-engine-policy").write_text("java")
        self.start_old("p5-hand-back")
        ok = self.wait("java again", lambda: self.kind() == "java", 120)
        time.sleep(5)
        self.check("5 with the cached policy java the start runs the Java launcher (no hop), native stays unpacked", ok and self.kind() == "java", str(self.kind()))
        self.check("5 launcher-native/ stays (flipping forward again is instant)", native_bin.is_file())
        self.check("5 the hand-back is not a failure: no failed marker", not (ROOT / "launcher-native" / f"failed-{v}").exists())
        self.save_logs("p5")
        self.stop_all()

        print("== 6. policy native again: the Java launcher reads it at its update check, the start after that is native")
        (S / "policy.json").write_text(json.dumps({"minimum": None, "message": None, "engine": "native", "testerEngine": "java"}))
        self.start_old("p6-java-sees-native")
        ok = self.wait("cache", lambda: self.read("launcher-engine-policy") == "native", 120)
        self.check("6 the Java launcher's own update check cached the new policy (launcher-engine-policy = native)", ok, str(self.read("launcher-engine-policy")))
        self.stop_all()
        self.start_old("p6b-native-again")
        ok = self.wait("native", lambda: self.kind() == "native" and self.read(f"launcher-native/booting-{v}") is None, 90)
        self.check("6 the next start is native again, without another download", ok, str(self.kind()))
        self.stop_all()
        self.save_logs("p6")


def namespace_main(version):
    """Runs inside `unshare -rn`."""
    subprocess.run(["ip", "link", "set", "lo", "up"], check=True)
    serve()
    run = Run(version)
    try:
        run.scenario()
    finally:
        run.stop_all()
    ok = all(r[1] for r in run.results)
    (OUT / "result.txt").write_text("\n".join(f"{'ok  ' if r[1] else 'FAIL'} {r[0]}" for r in run.results) + f"\n{'ALL OK' if ok else 'FAILED'}\n")
    (S / "ns-done").write_text("ok" if ok else "fail")


# ------------------------------------------------------------------------------------------------------------ outer: kwin + screenshots
def outer(version):
    """Runs inside the virtual KWin (nothing on the owner's screen): starts the namespace part and takes the screenshots it asks for."""
    ns = subprocess.Popen(["unshare", "-rn", sys.executable, str(Path(__file__).resolve()), "--ns", "--version", version], stdout=open(OUT / "ns.log", "w"), stderr=subprocess.STDOUT)
    while ns.poll() is None:
        for req in S.glob("shot-*.req"):
            target = req.read_text()
            subprocess.run(["spectacle", "-b", "-n", "-f", "-o", target], capture_output=True, timeout=60)
            req.unlink(missing_ok=True)
        time.sleep(0.4)
    (S / "outer-done").write_text(str(ns.returncode))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default="1.6.1.5")
    ap.add_argument("--binary", default=str(RS / "target/release/velo-launcher"))
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--skip-build", action="store_true")
    ap.add_argument("--ns", action="store_true")
    ap.add_argument("--outer", action="store_true")
    a = ap.parse_args()
    if a.ns:
        return namespace_main(a.version)
    if a.outer:
        return outer(a.version)
    assert str(S).startswith(str(Path.home() / ".cache/velo-rs-gate")), "scratch must stay in the gate folder"
    if not Path(a.binary).is_file():
        raise SystemExit(f"no release binary {a.binary} (build: CARGO_TARGET_DIR=$HOME/.cache/velo-rs-gate/release-e2e/target cargo build --release -p velo-app)")
    prepare(a.version, a.binary, a.skip_build)
    for f in list(S.glob("*-done")) + list(S.glob("shot-*.req")):
        f.unlink()
    shutil.rmtree(OUT, ignore_errors=True)
    OUT.mkdir()
    print("== running inside a virtual KWin, no network")
    cmd = f"{sys.executable} {Path(__file__).resolve()} --outer --version {a.version}"
    env = {k: v for k, v in os.environ.items() if k not in ("DISPLAY", "WAYLAND_DISPLAY", "DBUS_SESSION_BUS_ADDRESS")}
    inner = S / "inner.sh"
    inner.write_text(f"#!/bin/bash\nexec {cmd}\n")
    inner.chmod(0o755)
    subprocess.run(["flock", "/tmp/velo-gui.lock", "dbus-run-session", "--", "kwin_wayland", "--virtual", "--xwayland", "--no-lockscreen", "--width", "1920",
                    "--height", "1080", "--exit-with-session", str(inner)], env=env, stdout=open(S / "kwin.log", "w"), stderr=subprocess.STDOUT)
    subprocess.run([str(Path.home() / ".cache/velo-bench/bench/cleanup.sh")])
    result = (OUT / "result.txt").read_text() if (OUT / "result.txt").is_file() else "no result (see out/ns.log)"
    print(result)
    if not a.keep:
        # the big files only; the screenshots, logs and result stay
        for p in (S / "old", S / "new", S / "release", S / "home", S / "classes", S / "tmp", S / "gamejars"):
            shutil.rmtree(p, ignore_errors=True)
    sys.exit(0 if "ALL OK" in result else 1)


if __name__ == "__main__":
    main()

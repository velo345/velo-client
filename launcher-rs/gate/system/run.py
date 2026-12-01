#!/usr/bin/env python3
"""Differential gate for velo-system: the Java launcher's real classes and the Rust crate get the same scenario
(a scripted GitHub / Velo server, a throwaway home, fake pkexec/apt/dpkg programs, no network) and must do the same.

Usage: gate/system/run.py [scenario name ...]
Never touches the real installation: HOME / user.home are throwaway folders, programs on PATH are fakes, both
sides run inside `unshare -rn` (no network at all)."""
import base64, hashlib, io, json, os, re, shutil, subprocess, sys, time, zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "lib"))
import refcache  # noqa: E402
RS = HERE.parent.parent
CACHE = Path(os.environ.get("VELO_GATE_SYSTEM_CACHE") or Path.home() / ".cache/velo-rs-gate/system")
APP = Path(os.environ.get("VELO_GATE_APP") or Path.home() / ".velo-client-dev/launcher-app/1.6.2.2")
# one unpacked reference per reference build: a cached folder of an older build made both sides disagree on the game jars
REF = CACHE / f"ref-{APP.name}"
# The scenarios are written for an installed launcher older than the scripted releases (v1.6.2): both sides report this version
# whatever build the reference is (Java through a version.properties ahead of launcher.jar on the class path, Rust through REF).
APP_VERSION = "1.6.1.5"
VERSION_SHIM = CACHE / f"version-shim-{APP.name}"
JAVA = "/usr/lib/jvm/java-25-amazon-corretto/bin/java"
JAVAC = "/usr/lib/jvm/java-25-amazon-corretto/bin/javac"
GSON = next(APP.glob("gson-*.jar"))
JARS = ":".join([str(VERSION_SHIM), str(APP / "launcher.jar"), str(GSON)] + [str(p) for p in sorted(APP.glob("javafx-*.jar"))])
GATE_CLASSES = CACHE / "classes"


def reference_resources():
    """The reference launcher's bundled game jars, unpacked once, and the pinned version file (see APP_VERSION)."""
    pin = f"version={APP_VERSION}\ndev=true\n"
    shim = VERSION_SHIM / "net/veloclient/launcher/version.properties"
    shim.parent.mkdir(parents=True, exist_ok=True)
    shim.write_text(pin)
    if (REF / "gamejars/build.properties").exists() and (REF / "version.properties").exists():
        return
    prefix = "net/veloclient/launcher/"
    with zipfile.ZipFile(APP / "launcher.jar") as jar:
        for entry in jar.namelist():
            if entry.endswith("/") or not (entry.startswith(prefix + "gamejars/") or entry == prefix + "version.properties"):
                continue
            target = REF / entry[len(prefix):]
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(jar.read(entry))
    (REF / "version.properties").write_text(pin)


reference_resources()
RUST = RS / "target/debug/examples/system_gate"
BUILT_AT = int(re.search(r"builtAt=(\d+)", (REF / "gamejars/build.properties").read_text()).group(1))
BASE = "http://gate.test"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def iso(ms):
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(ms / 1000))


def b64(data):
    return base64.b64encode(data).decode()


def asset(name, body, id, updated=BUILT_AT + 3600_000, digest=True, url=None, size=None):
    return {"name": name, "browser_download_url": url or f"https://github.com/velo345/velo-client/releases/download/v1/{name}",
            "size": len(body) if size is None else size, "digest": f"sha256:{sha(body)}" if digest else None,
            "updated_at": iso(updated), "id": id}


def release(tag, assets, draft=False, body="notes", pre=True):
    return {"tag_name": tag, "draft": draft, "prerelease": pre, "html_url": f"https://github.com/velo345/velo-client/releases/tag/{tag}",
            "body": body, "assets": assets}


GITHUB = "https://api.github.com/repos/velo345/velo-client/releases?per_page=15"
MIRROR = "https://velo-client.com/dl/releases.json"
MC = ["1.21.1", "1.21.10", "1.21.11", "26.1", "26.2", "26.3"]


def jar_assets(version, base_id=100, updated=BUILT_AT + 3600_000):
    return [asset(f"velo-client-{version}+{mc}.jar", f"jar {version} {mc}".encode(), base_id + i, updated) for i, mc in enumerate(MC)]


def installers(version):
    return [asset(f"velo-client-launcher-{version}-linux-x64.tar.gz", b"tar", 1), asset(f"velo-client-launcher_{version}-1_amd64.deb", b"deb" * 10, 2),
            asset(f"velo-client-launcher-{version}.exe", b"exe", 3), asset(f"Velo-Client-Setup-{version}.exe", b"inno", 4),
            asset(f"velo-client-launcher-{version}-macos-arm64.dmg", b"dmg", 5), asset(f"velo-client-launcher-{version}-macos-x64.dmg", b"dmgx", 6)]


def pre_props(**extra):
    p = {"velo.serverUrl": BASE, "velo.noAppUpdate": "true"}
    p.update(extra)
    return {k: v for k, v in p.items() if v is not None}   # None = leave the property out


LATEST = [
    release("v1.6.2", installers("1.6.2") + jar_assets("1.6.2"), body="Big update"),
    release("v1.6.1", installers("1.6.1") + jar_assets("1.6.1", 200)),
    release("v9.9.9", installers("9.9.9"), draft=True),
    release("updatetest-2.0.0", installers("2.0.0")),
]


def instance_json(i, name, mc):
    return {"id": i, "name": name, "mcVersion": mc, "createdAtEpochMillis": 1000 + len(i)}


S = {}


def scenario(name, command, **kw):
    S[name] = dict(command=command, **kw)


# ---- pure decisions
scenario("compare", "compare", data={"pairs": [["0.8.10", "0.8.9"], ["1.6.1.5", "1.6.1"], ["1.6.1", "1.6.1.0"], ["26.2+1.0", "26.2-1.0"], ["a.b", "0.0"],
                                              ["1.2.3", "1.2.4"], ["1.10", "1.9"], ["", "0"], ["1.6.2", "1.6.1.9"]]})
scenario("errors", "errors", data={"cases": [
    {"kind": "oom", "message": "Java heap space"},
    {"kind": "io", "message": "No space left on device"},
    {"kind": "io", "message": "There is not enough space on the disk"},
    {"kind": "io", "message": "Nicht genügend Speicherplatz"},
    {"kind": "dns", "message": "libraries.minecraft.net"},
    {"kind": "refused", "message": "Connection refused to resources.download.minecraft.net"},
    {"kind": "noroute", "message": "No route to host"},
    {"kind": "timeout", "message": "Read timed out"},
    {"kind": "tls", "message": "handshake failure"},
    {"kind": "reset", "message": "Connection reset"},
    {"kind": "reset", "message": "Broken pipe"},
    {"kind": "io", "message": "Premature EOF while reading cdn.modrinth.com"},
    {"kind": "io", "message": "HTTP/2 GOAWAY received"},
    {"kind": "io", "message": "received no bytes"},
    {"kind": "denied", "file": "/a/b/mods/fabric-api.jar"},
    {"kind": "io", "message": "The process cannot access the file because it is being used by another process"},
    {"kind": "io", "message": "Access is denied"},
    {"kind": "io", "message": "Zugriff verweigert"},
    {"kind": "fs", "file": "/x/y/z.jar", "message": "being used by another process"},
    {"kind": "rt", "message": "Download failed", "cause": {"kind": "dns", "message": "x"}},
    {"kind": "rt", "message": "Failed to install", "cause": {"kind": "io", "message": "No space left on device"}},
    {"kind": "rt", "message": "Download of a.jar failed after 5 attempts: connection to piston-data.mojang.com timed out",
     "cause": {"kind": "io", "message": "timed out reaching piston-data.mojang.com"}},
    {"kind": "rt", "message": "Something odd"},
    {"kind": "io", "message": "Checksum mismatch"},
]})
scenario("connectivity", "connectivity", data={"cases": [
    {"kind": "dns", "message": "x"}, {"kind": "refused", "message": "refused"}, {"kind": "timeout", "message": "t"},
    {"kind": "noroute", "message": "n"}, {"kind": "rt", "message": "Network error talking to api.x"},
    {"kind": "rt", "message": "Connection reset by peer"}, {"kind": "rt", "message": "Network is unreachable"},
    {"kind": "rt", "message": "Refresh token rejected: invalid_grant"}, {"kind": "rt", "message": "Refresh token rejected: nothing"},
    {"kind": "rt", "message": "Refresh token rejected (interaction_required)"},
    {"kind": "rt", "message": "HTTP 503 from https://x"}, {"kind": "rt", "message": "HTTP 429 from https://x"},
    {"kind": "rt", "message": "HTTP 404 from https://x"}, {"kind": "rt", "message": "HTTP 5xx from"}, {"kind": "rt", "message": "HTTP 500 from"},
    {"kind": "rt", "message": "HTTP 500 from \nmore"}, {"kind": "rt", "message": "HTTP 500 fromx"},
    {"kind": "rt", "message": "wrapper", "cause": {"kind": "rt", "message": "Refresh token rejected: consent_required"}},
    {"kind": "rt", "message": "wrapper", "cause": {"kind": "dns", "message": "x"}}, {"kind": "rt", "message": "plain"},
    {"kind": "reset", "message": "Connection reset"}, {"kind": "tls", "message": "x"}, {"kind": "io", "message": "Connection reset"},
]})
scenario("redact", "redact", data={"cases": [
    "java --accessToken eyJhbGciOi.eyJzdWIiOiIx.abcdefghij -Xmx2G", "Authorization: eyJabcdefgh.ijklmnopq.rstuvwxyz1 end", "--accessToken\tTOKEN123 x",
    "--accessToken  secret\n--accessToken second", "nothing here", "eyJshort.too.short", "--accessToken ", "", "a\neyJ12345678.12345678.12345678\nb"]})
scenario("describe", "describe", data={"cases": [
    [0, 100_000_000, 0, 1], [12_345_678, 98_000_000, 4_404_019, 1], [1_000_000, 500_000_000, 1_000_000, 3], [5_000_000, -1, 2_000_000, 1],
    [100, 100, 100, 1], [10_000_000, 400_000_000, 10_000, 2], [1_572_864, 3_145_728, 524_288, 1]]})
scenario("scripts", "scripts", data={"cases": [
    {"installer": "/u/velo-client-launcher-1.6.2.exe", "dir": "/p/Velo", "exe": "/p/Velo/Velo Client Launcher.exe", "elevate": False, "pid": 4242,
     "script": "/u/run-update.cmd", "repair": False},
    {"installer": "/u/velo-client-launcher-1.6.2.exe", "dir": "/p/Velo", "exe": "/p/Velo/Velo Client Launcher.exe", "elevate": True, "pid": 7,
     "script": "/u/it's/run-update.cmd", "repair": True},
    {"installer": "/u/Velo-Client-Setup-1.6.2.exe", "dir": "/p/Velo", "exe": "/p/Velo/Velo.exe", "elevate": False, "pid": 99, "script": "/u/r.cmd", "repair": True},
    {"installer": "/u/Velo-Client-Setup-1.6.2.exe", "elevate": True, "pid": 1, "script": "/u/r.cmd", "repair": False},
    {"installer": "/u/x.exe", "elevate": False, "pid": 1, "script": "/u/r.cmd", "repair": True},
]})

# ---- the update check
def checkS(name, routes, props=None, tools=("dpkg",), command="check", extra=None, files=None, **kw):
    data = {"routes": routes, "properties": pre_props(**(props or {})), **(extra or {})}
    scenario(name, command, data=data, tools=list(tools), files=files or {}, **kw)


def ok(releases):
    return {GITHUB: [{"body": json.dumps(releases)}]}


APPPATH = "{BIN}/velo-launcher"
checkS("check-linux", ok(LATEST), {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-linux-no-dpkg", ok(LATEST), {"jpackage.app-path": APPPATH, "os.name": "Linux"}, tools=())
checkS("check-source-tree", ok(LATEST), {"os.name": "Linux"})
checkS("check-windows", ok(LATEST), {"jpackage.app-path": "/p/Velo/Velo Client Launcher.exe", "os.name": "Windows 11"})
checkS("check-mac-arm", ok(LATEST), {"jpackage.app-path": "/Applications/Velo", "os.name": "Mac OS X", "os.arch": "aarch64"})
checkS("check-mac-x64", ok(LATEST), {"jpackage.app-path": "/Applications/Velo", "os.name": "Mac OS X", "os.arch": "x86_64"})
checkS("check-test-channel", ok(LATEST), {"jpackage.app-path": APPPATH, "os.name": "Linux"}, extra={"testChannel": True})
checkS("check-no-test-release", ok(LATEST[:3]), {"jpackage.app-path": APPPATH, "os.name": "Linux"}, extra={"testChannel": True})
SAME = [release(f"v{APP_VERSION}", installers(APP_VERSION) + [
    asset(f"velo-client-{APP_VERSION}+26.2.jar", (REF / "gamejars/26.2.jar").read_bytes(), 300, BUILT_AT + 3600_000),   # same bytes as bundled
    asset(f"velo-client-{APP_VERSION}+26.1.jar", b"hotfixed 26.1", 301, BUILT_AT + 3600_000),                           # uploaded after the build
    asset(f"velo-client-{APP_VERSION}+26.3.jar", b"old 26.3", 302, BUILT_AT + 60_000),                                   # within 15 minutes
    asset(f"velo-client-{APP_VERSION}+1.21.1.jar", b"nodigest", 303, BUILT_AT + 3600_000, digest=False, size=5),
])]
checkS("check-same-version-hotfix", ok(SAME), {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-same-downloaded-before", ok(SAME), {"jpackage.app-path": APPPATH, "os.name": "Linux"},
       files={".velo-client-dev/updates/gamejars/cache.properties": f"version=1.6.1.5\nassets=301\\:{BUILT_AT + 3600_000},bad\n"})
checkS("check-older-release", ok([release("v1.6.0", installers("1.6.0") + jar_assets("1.6.0"))]), {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-mirror-after-403", {GITHUB: [{"status": 403, "body": "limit"}], MIRROR: [{"body": json.dumps(LATEST)}]},
       {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-mirror-after-io", {GITHUB: [{"fail": "connection reset"}], MIRROR: [{"body": json.dumps(LATEST)}]}, {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-both-down", {GITHUB: [{"status": 500}], MIRROR: [{"status": 502}]}, {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-no-releases", ok([release("v1.0", [], draft=True)]), {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("check-newest-wins", ok([release("v1.6.9", installers("1.6.9")), release("v1.6.10", installers("1.6.10")), release("v1.6.3", [])]),
       {"jpackage.app-path": APPPATH, "os.name": "Linux"})
checkS("modupdate", ok(LATEST), {"jpackage.app-path": APPPATH, "os.name": "Linux"}, command="modupdate",
       extra={}, routes_extra={f"https://velo-client.com/dl/v1/velo-client-1.6.2+{mc}.jar": [{"body": f"jar 1.6.2 {mc}"}] for mc in MC})
scenario("policy-required", "policy", data={"routes": {f"{BASE}/v1/update-policy": [{"body": json.dumps({"minimum": "1.7.0", "message": "Please update"})}]},
                                            "properties": pre_props()})
scenario("policy-none", "policy", data={"routes": {f"{BASE}/v1/update-policy": [{"body": json.dumps({"minimum": None})}]}, "properties": pre_props()})
scenario("policy-old-enough", "policy", data={"routes": {f"{BASE}/v1/update-policy": [{"body": json.dumps({"minimum": "1.6.1"})}]}, "properties": pre_props()})
scenario("policy-down", "policy", data={"routes": {f"{BASE}/v1/update-policy": [{"status": 500}]}, "properties": pre_props()})

# ---- downloads
BODY = bytes(range(256)) * 400
GH = "https://github.com/velo345/velo-client/releases/download/v1/file.bin"
MR = "https://velo-client.com/dl/v1/file.bin"


def dl(name, routes, partial=None, digest=True, size=None, url=GH, bodyhash=None):
    a = {"name": "file.bin", "url": url, "size": len(BODY) if size is None else size}
    if digest:
        a["sha256"] = bodyhash or sha(BODY)
    data = {"asset": a, "routes": routes, "properties": pre_props()}
    if partial is not None:
        data["partial"] = b64(partial)
    scenario(name, "download", data=data)


dl("download-mirror-first", {MR: [{"base64": b64(BODY)}]})
dl("download-mirror-busy", {MR: [{"status": 503}], GH: [{"base64": b64(BODY)}]})
dl("download-mirror-404", {MR: [{"status": 404}], GH: [{"base64": b64(BODY)}]})
dl("download-resume", {MR: [{"base64": b64(BODY), "honourRange": True}]}, partial=BODY[:100000])
dl("download-resume-ignored", {MR: [{"base64": b64(BODY)}]}, partial=BODY[:100000])
dl("download-cut-then-whole", {MR: [{"base64": b64(BODY), "cut": 50000}, {"base64": b64(BODY), "honourRange": True}]})
dl("download-bad-hash-once", {MR: [{"base64": b64(b"x" * len(BODY))}, {"base64": b64(BODY)}]})
dl("download-bad-hash-twice", {MR: [{"base64": b64(b"x" * len(BODY))}], GH: [{"base64": b64(b"x" * len(BODY))}]})
dl("download-complete-partial", {MR: [{"base64": b64(BODY)}]}, partial=BODY)
dl("download-oversized-partial", {MR: [{"base64": b64(BODY)}]}, partial=BODY + b"extra")
dl("download-no-hash", {MR: [{"base64": b64(BODY)}]}, digest=False)
dl("download-github-url-only", {GH: [{"base64": b64(BODY)}], MR: [{"status": 404}]})
dl("download-five-fails", {MR: [{"fail": "boom"}], GH: [{"status": 500}]})

# ---- after a restart
def pending(to, frm="1.6.1.4"):
    return f"#Launcher update in progress\n#Mon Nov 30 10:00:00 UTC 2026\nfrom={frm}\nstartedAt={int(time.time() * 1000) - 5000}\nto={to}\n"


UP = ".velo-client-dev/updates/"
for n, to, exit_, extra in [("after-arrived", "1.6.1.5", "0", {}), ("after-arrived-newer-installed", "1.6.0", None, {}),
                            ("after-cancelled", "1.6.2", "1602", {}), ("after-busy", "1.6.2", "1618", {}), ("after-zero", "1.6.2", "0", {}),
                            ("after-other", "1.6.2", "5", {}), ("after-unknown", "1.6.2", None, {})]:
    files = {UP + "pending-update.properties": pending(to), UP + "old.exe": "x", UP + "old.part": "x", UP + "keep.txt": "k", UP + "update.log": "hello\n"}
    if exit_ is not None:
        files[UP + "installer-exit.txt"] = exit_ + "\n"
    scenario(n, "after", data={"properties": pre_props(), "routes": {}}, files=files, tools=[])
scenario("after-nothing", "after", data={"properties": pre_props()}, files={UP + "keep.txt": "k"}, tools=[])
scenario("after-broken", "after", data={"properties": pre_props()}, files={UP + "pending-update.properties": "", UP + "keep.txt": "k"}, tools=[])

# ---- installing (programs are fakes that log their arguments)
def inst(name, routes, props, tools, files=None, extra=None, command="install"):
    scenario(name, command, data={"routes": routes, "properties": pre_props(**props), **(extra or {})}, tools=tools, files=files or {})


DEB = f"https://github.com/velo345/velo-client/releases/download/v1/velo-client-launcher_1.6.2-1_amd64.deb"
DEBMIRROR = "https://velo-client.com/dl/v1/velo-client-launcher_1.6.2-1_amd64.deb"
LINUX = {"jpackage.app-path": APPPATH, "os.name": "Linux"}
deb_routes = {**ok(LATEST), DEBMIRROR: [{"body": "deb" * 10}]}
inst("install-apt", deb_routes, LINUX, ["dpkg", "apt", "pkexec"], extra={"relaunch": True})
inst("install-apt-closed", deb_routes, LINUX, ["dpkg", "apt", "pkexec:126"])
inst("install-apt-fails-gdebi", deb_routes, LINUX, ["dpkg", "apt", "pkexec:127", "gdebi-gtk"])
inst("install-apt-fails-nothing", deb_routes, LINUX, ["dpkg", "apt", "pkexec:127"])
inst("install-dpkg-only", deb_routes, LINUX, ["dpkg", "pkexec"])
inst("install-no-pkexec-xdg", deb_routes, LINUX, ["dpkg", "xdg-open"])
inst("install-no-pkexec-mintinstall", deb_routes, LINUX, ["dpkg", "mintinstall", "xdg-open"])
inst("install-nothing-at-all", deb_routes, LINUX, ["dpkg"])
inst("install-already-downloaded", deb_routes, LINUX, ["dpkg", "apt", "pkexec"],
     files={UP + "velo-client-launcher_1.6.2-1_amd64.deb": "deb" * 10})
inst("install-no-installer", ok([release("v1.6.2", jar_assets("1.6.2"))]), LINUX, ["dpkg", "apt", "pkexec"])
inst("install-mac", {**ok(LATEST), "https://velo-client.com/dl/v1/velo-client-launcher-1.6.2-macos-arm64.dmg": [{"body": "dmg"}]},
     {"jpackage.app-path": "/Applications/Velo", "os.name": "Mac OS X", "os.arch": "aarch64"}, ["open"])
inst("repair-mods-only", {**ok(LATEST), **{f"https://velo-client.com/dl/v1/velo-client-1.6.2+{mc}.jar": [{"body": f"jar 1.6.2 {mc}"} for _ in [0]] for mc in MC}},
     LINUX, ["dpkg", "apt", "pkexec"], extra={"repair": False}, files={})
inst("repair-with-launcher-newer", deb_routes, LINUX, ["dpkg", "apt", "pkexec"], extra={"repair": True})
inst("repair-with-launcher-same", {**ok([release("v1.6.1.5", installers("1.6.1.5"))]), "https://api.github.com/repos/velo345/velo-client/releases/tags/v1.6.1.5":
     [{"body": json.dumps(release("v1.6.1.5", installers("1.6.1.5")))}],
     "https://velo-client.com/dl/v1/velo-client-launcher_1.6.1.5-1_amd64.deb": [{"body": "deb" * 10}]},
     LINUX, ["dpkg", "apt", "pkexec"], extra={"repair": True})

# ---- Addons
def addon_jar(client_version, requires=None, version="1.0"):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        meta = {"schemaVersion": 1, "id": "velo-addons", "version": version}
        if requires:
            meta["depends"] = {"velo-client": requires}
        z.writestr("fabric.mod.json", json.dumps(meta))
    return buf.getvalue()


def client_jar(version):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        z.writestr("fabric.mod.json", json.dumps({"schemaVersion": 1, "id": "velo-client", "version": version}))
    return buf.getvalue()


def addons(name, status, published, files=None, action="sync", mc="26.2", tools=()):
    routes = {f"{BASE}/v1/plus/status": [{"body": json.dumps(status)}] if status is not None else [{"status": 401, "body": "{}"}],
              f"{BASE}/v1/plus/token": [{"body": json.dumps({"token": "T0KEN"})}],
              f"{BASE}/v1/plus/addons": [{"body": json.dumps({"addons": published})}]}
    for entry, jar in published_jars.items():
        routes[f"{BASE}/v1/plus/addons/file?mc={entry}"] = [{"base64": b64(jar)}]
    scenario(name, "addons", data={"routes": routes, "properties": pre_props(), "action": action, "mc": mc, "mods": "{HOME}/.velo-client-dev/instances/p1/mods"},
             files=files or {}, tools=list(tools), binary=True)


AJ = addon_jar("c", "1.6.2+26.2")
published_jars = {"26.2": AJ}
PUB = [{"mc": "26.2", "version": "1.6.2", "sha256": sha(AJ), "size": len(AJ)}]
M = ".velo-client-dev/instances/p1/mods/"
CJ = client_jar("1.6.2+26.2")
addons("addons-install", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ}, action="install")
addons("addons-sync-not-added", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ})
addons("addons-sync-update", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": addon_jar("x", "1.6.2+26.2", "0.9")})
addons("addons-sync-same", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": AJ})
addons("addons-no-access", {"plus": True, "addons": False}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": AJ}, action="install")
addons("addons-signed-out", None, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": AJ}, action="install")
addons("addons-not-published", {"plus": True, "addons": True}, [], {M + "velo-client-26.2.jar": CJ}, action="install")
addons("addons-disabled-stays", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar.disabled": addon_jar("x", "1.6.2+26.2", "0.9")})
addons("addons-mismatch", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": client_jar("1.7.0+26.2"), M + "velo-addons-26.2.jar": AJ}, action="install")
addons("addons-keep-local", {"plus": True, "addons": True}, [{"mc": "26.2", "version": "1.5.0", "sha256": sha(AJ), "size": 1}],
       {M + "velo-client-26.2.jar": client_jar("1.7.0+26.2"), M + "velo-addons-26.2.jar": addon_jar("x", "1.7.0+26.2", "dev")})
addons("addons-disable", {"plus": True, "addons": True}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": AJ, M + "velo-addons-26.1.jar.mismatch": AJ}, action="disable")
addons("addons-plus-only", {"plus": True}, PUB, {M + "velo-client-26.2.jar": CJ, M + "velo-addons-26.2.jar": AJ})
addons("addons-bad-checksum", {"plus": True, "addons": True}, [{"mc": "26.2", "version": "1", "sha256": sha(b"other"), "size": 1}], {M + "velo-client-26.2.jar": CJ}, action="install")

# ---- profiles
def profiles(name, command, files, tools=()):
    scenario(name, command, data={"routes": {}, "properties": pre_props()}, files=files, tools=list(tools), binary=True)


def instance_files():
    out = {}
    for i, (name, mc) in enumerate([("one", "26.2"), ("two", "1.21.11"), ("three", "26.1"), ("four", "1.8.9")]):
        out[f".velo-client-dev/instances/p{i + 1}/instance.json"] = json.dumps(instance_json(f"p{i + 1}", name, mc), indent=2)
    return out


JARS_REF = lambda mc: (REF / f"gamejars/{mc}.jar").read_bytes()
f = instance_files()
f[".velo-client-dev/instances/p1/mods/velo-client-26.2.jar"] = b"old build"
f[".velo-client-dev/instances/p1/mods/other.jar"] = b"x"
f[".velo-client-dev/instances/p2/mods/velo-client-1.21.11.jar"] = JARS_REF("1.21.11")
f[".velo-client-dev/instances/p3/mods/velo-client-26.0.jar"] = b"wrong version name"
f[".velo-client-dev/instances/p4/mods/other.jar"] = b"x"
profiles("jars-refresh", "jars", f)
f = instance_files()
f.update({".velo-client-dev/config/launcher-settings.json": json.dumps({"memoryMode": "FIXED", "fixedMemoryMb": 3072, "gc": "G1", "driverShaderCache": False}),
          ".velo-client-dev/instances/p1/mods/a.jar": b"aaa", ".velo-client-dev/instances/p1/mods/b.jar": b"bbbb", ".velo-client-dev/instances/p1/options.txt": "fov:1\n"})
profiles("fingerprint", "fingerprint", f)
f = instance_files()
f.update({".velo-client-dev/config/launcher-settings.json": json.dumps({"silencedChecks": ["Disk space"]}), ".velo-client-dev/instances/p2/mods/a.jar": b"a",
          ".velo-client-dev/instances/p2/shaderpacks/pack.zip": b"z"})
def health(name, available_gb=12, swap_gb=8, disk_mb=None, minecraft=0):
    profiles(name, "health", f)
    # the same memory, disk and neighbours for both sides (see pinned())
    S[name]["pin"] = {"MemAvailable": int(available_gb * 1048576), "SwapTotal": int(swap_gb * 1048576), "disk_mb": disk_mb, "minecraft": minecraft}


health("health-plenty")
health("health-tight-memory", available_gb=2.5)
health("health-barely-fits", available_gb=6.4)
health("health-no-swap-plenty", swap_gb=0)
health("health-no-swap-tight", available_gb=5, swap_gb=0)
health("health-disk-full", disk_mb=800)
health("health-disk-low", disk_mb=3000)
health("health-other-minecraft", minecraft=1)
health("health-two-others-tight", available_gb=4, minecraft=2)


profiles("firststart", "firststart", {})
profiles("firststart-has-profiles", "firststart", instance_files())
profiles("firststart-done-before", "firststart", {".velo-client-dev/config/default-profile-created": "x"})


# ---- Instant Play: stand-in "games" (sleep processes) parked by the harness; the 1.6.2 rules (options re-baseline, VulkanMod, release)
def ip_files(quick=("p1",), extra=None, settings=None):
    f = instance_files()
    f[".velo-client-dev/instances/p5/instance.json"] = json.dumps(instance_json("p5", "five", "26.3"), indent=2)
    f[".velo-client-dev/config/launcher-settings.json"] = json.dumps({"instantPlay": True, "aiAccess": True, **(settings or {})})
    f[".velo-client-dev/config/quick_launch.json"] = json.dumps(
        [{"instanceId": i, "serverAddress": None, "lastLaunchedEpochMillis": 5000 - n} for n, i in enumerate(quick)])
    f.update(extra or {})
    return f


def ip(name, steps, **kw):
    scenario(name, "ip", data={"routes": {}, "properties": pre_props(), "steps": steps}, files=ip_files(**kw), tools=[], binary=True)


MT = 1_700_000_000_000
OPT = ".velo-client-dev/instances/p1/options.txt"
MOD = ".velo-client-dev/instances/p1/mods/a.jar"
park = lambda age=0, id="p1", session="A": {"op": "park", "id": id, "session": session, "age": age}
tick = lambda session="A": {"op": "tick", "session": session}
write = lambda path, n, content="x": {"op": "write", "path": path.replace(".velo-client-dev/", ""), "content": content * n, "mtime": MT + n}
adopt = lambda id="p1", session="A", quick=None: {"op": "adopt", "id": id, "session": session, "quick": quick}
ip("ip-options-written-by-the-game", [park(), write(OPT, 5), tick(), tick(), write(OPT, 9), tick(), tick()])
ip("ip-options-changed-after-settling", [park(age=4 * 60_000), write(OPT, 5), tick(), tick()])
ip("ip-options-just-inside-settle", [park(age=2 * 60_000 + 50_000), write(OPT, 5), tick(), tick()])
ip("ip-options-just-outside-settle", [park(age=3 * 60_000 + 5_000), write(OPT, 5), tick(), tick()])
ip("ip-mod-added", [park(), write(MOD, 3), tick(), tick()])
ip("ip-quiet-check-resets", [park(), write(MOD, 3), tick(), {"op": "rm", "path": MOD.replace(".velo-client-dev/", "")}, tick(), tick()])
ip("ip-other-profile-played-last", [park(), tick(), tick()], quick=("p2", "p1"))
ip("ip-account-changed", [park(), tick("B"), tick("B")])
ip("ip-vulkanmod-jar-appears", [park(), write(".velo-client-dev/instances/p1/mods/vulkanmod-0.5.jar", 4), tick(), tick(), tick()])
ip("ip-vulkan-managed-1-21-11", [park(id="p2"), {"op": "write", "path": "instances/p2/graphics-api.txt", "content": "vulkan\n", "mtime": MT}, tick(), tick()], quick=("p2",))
ip("ip-supported-matrix", [{"op": "supported", "id": i} for i in ("p1", "p2", "p3", "p4", "p5")]
   + [write(".velo-client-dev/instances/p1/mods/VulkanMod-fabric.jar", 2), {"op": "supported", "id": "p1"},
      {"op": "write", "path": "instances/p2/graphics-api.txt", "content": "vulkan\n", "mtime": MT}, {"op": "supported", "id": "p2"},
      {"op": "write", "path": "instances/p2/graphics-api.txt", "content": "opengl\n", "mtime": MT + 1}, {"op": "supported", "id": "p2"},
      write(".velo-client-dev/instances/p2/mods/vulkanmod-0.5.jar", 2), {"op": "supported", "id": "p2"}])
ip("ip-try-park-reasons", [{"op": "try-park", "session": "A"}, {"op": "try-park", "session": "A"}], quick=("p5",))
ip("ip-try-park-vulkanmod", [write(".velo-client-dev/instances/p1/mods/vulkanmod-0.5.jar", 4), {"op": "try-park", "session": "A"}, {"op": "try-park", "session": "A"}])
ip("ip-try-park-ai-access", [{"op": "try-park", "session": "A"}, {"op": "try-park", "session": "A"}])
ip("ip-adopt-same", [park(), adopt()])
ip("ip-adopt-quick-play", [park(), adopt(quick="play.example.org:25565")])
ip("ip-adopt-other-account", [park(), adopt(session="B")])
ip("ip-adopt-other-profile", [park(), adopt(id="p2")])
ip("ip-adopt-options-early", [park(), write(OPT, 5), adopt()])
ip("ip-adopt-options-late", [park(age=4 * 60_000), write(OPT, 5), adopt()])
ip("ip-adopt-mod-changed", [park(), write(MOD, 3), adopt()])
ip("ip-adopt-nothing-waiting", [adopt()])
ip("ip-release-own", [park(), {"op": "release", "id": "p1"}])
ip("ip-release-other", [park(), {"op": "release", "id": "p2"}])
ip("ip-shutdown", [park(), {"op": "shutdown"}])
ip("ip-disabled-setting", [park(), tick()], settings={"instantPlay": False})


# ---- logs and native crash check (hs_err fixtures; both sides run with the home as working folder and temp folder)
OURS = "# A fatal error has been detected by the Java Runtime Environment:\n#  SIGSEGV\n# Problematic frame:\n# C  [libfoo.so+0x1]\nVelo Client Launcher 1.6.1.5\n"
THEIRS = "# A fatal error has been detected by the Java Runtime Environment:\n#  SIGSEGV\ncom.other.App main\n"
H = ".velo-client-dev/"


def crash(name, files, steps=("scan", "offer", "scan"), ages=None, extra=None):
    f = dict(files)
    f.update(extra or {})
    scenario(name, "crashscan", data={"routes": {}, "properties": pre_props(), "steps": list(steps)}, files=f, tools=[], binary=True,
             ages={k: v for k, v in (ages or {k: 3600 for k in files}).items()}, cwd_home=True)


crash("crash-ours-in-home", {"hs_err_pid100.log": OURS})
crash("crash-newest-of-three", {"hs_err_pid1.log": OURS, H + "logs/hs_err_pid2.log": OURS, "tmp/hs_err_pid3.log": OURS},
      steps=("scan", "offer", "scan", "offer", "scan"), ages={"hs_err_pid1.log": 7200, H + "logs/hs_err_pid2.log": 3600, "tmp/hs_err_pid3.log": 259200})
crash("crash-too-old", {"hs_err_pid5.log": OURS}, ages={"hs_err_pid5.log": 15 * 86400})
crash("crash-just-young-enough", {"hs_err_pid5.log": OURS}, ages={"hs_err_pid5.log": 13 * 86400 + 80000})
crash("crash-not-ours", {"hs_err_pid6.log": THEIRS})
crash("crash-name-must-be-digits", {"hs_err_pid.log": OURS, "hs_err_pidx7.log": OURS, "hs_err_pid7.log.txt": OURS})
crash("crash-marker-past-200k", {"hs_err_pid8.log": THEIRS + "x" * 250_000 + OURS})
crash("crash-marker-inside-200k", {"hs_err_pid8.log": THEIRS + "x" * 150_000 + OURS})
crash("crash-other-markers", {"hs_err_pid9.log": "at net.veloclient.launcher.LauncherApp.main\n", "hs_err_pid10.log": "velo-client-launcher\n"}, ages={"hs_err_pid9.log": 100, "hs_err_pid10.log": 200})
crash("crash-graphics-lib", {"hs_err_pid11.log": OURS + "libGL.so.1\n"})
crash("crash-graphics-lib-order", {"hs_err_pid11.log": OURS + "libgtk-3.so\nlibEGL.so\nlibglass.so\n"})
crash("crash-windows-driver-name", {"hs_err_pid11.log": OURS + "nvoglv64.dll\n"})
crash("crash-safe-flag-other-version", {"hs_err_pid12.log": THEIRS, H + "logs/safe-graphics.txt": "1.0.0 libGL"}, ages={"hs_err_pid12.log": 100, H + "logs/safe-graphics.txt": 100})
crash("crash-safe-flag-same-version", {H + "logs/safe-graphics.txt": "1.6.1.5 libglass"}, steps=("scan", "scan"))
crash("crash-already-reported", {"hs_err_pid13.log": OURS, H + "logs/reported-native-crashes.txt": "{HOME}/hs_err_pid13.log\n"})
crash("crash-reported-list-keeps-growing", {"hs_err_pid14.log": OURS, "hs_err_pid15.log": OURS, H + "logs/reported-native-crashes.txt": "/elsewhere/hs_err_pid1.log\n"},
      steps=("scan", "offer", "scan", "offer", "scan"), ages={"hs_err_pid14.log": 7200, "hs_err_pid15.log": 3600, H + "logs/reported-native-crashes.txt": 100})
crash("crash-offer-without-scan", {"hs_err_pid16.log": OURS}, steps=("offer", "scan", "offer"))


def logs(name, files, steps):
    scenario(name, "launcherlog", data={"routes": {}, "properties": pre_props(), "steps": steps}, files=files, tools=[], binary=True)


logs("log-first-run", {}, ["install", "info", "warn"])
logs("log-rotation", {H + "logs/launcher.log": "[01:00:00.000] old line\n", H + "logs/launcher.log.1": "older\n"}, ["install", "info"])
logs("log-install-twice", {H + "logs/launcher.log": "previous\n"}, ["install", "info", "install", "info", "install"])
logs("log-before-install", {}, ["info", "warn", "install", "info"])


# ---- the app update (installer-free): unpack, hop, prepare from a fake server, tester builds.
# Java unpacks a jar launcher into launcher-app/<v>/ and hops in the same JVM; Rust unpacks a native one into launcher-native/<v>/
# and starts it. Both sides get the same *abstract* zip (what is wrong with it) and must decide the same.
_STANDIN = {}


def standin_jar():
    """A jar with a LauncherApp whose main only leaves a mark: what a hop starts."""
    if "jar" not in _STANDIN:
        work = CACHE / "standin"
        shutil.rmtree(work, ignore_errors=True)
        (work / "src/net/veloclient/launcher").mkdir(parents=True)
        (work / "src/net/veloclient/launcher/LauncherApp.java").write_text(
            "package net.veloclient.launcher;\npublic class LauncherApp { public static void main(String[] a) throws Exception {"
            " java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty(\"user.home\"), \"hop-ran.txt\"), \"ran\"); } }\n")
        subprocess.run([JAVAC, "-d", str(work / "classes"), str(work / "src/net/veloclient/launcher/LauncherApp.java")], check=True)
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as z:
            z.write(work / "classes/net/veloclient/launcher/LauncherApp.class", "net/veloclient/launcher/LauncherApp.class")
        _STANDIN["jar"] = buf.getvalue()
    return _STANDIN["jar"]


def main_name(side):
    return "launcher.jar" if side == "java" else "velo-launcher"


def main_bytes(side):
    return standin_jar() if side == "java" else b"#!/bin/sh\nexit 0\n"


def app_zip(side, version="1.6.9.1", platform="linux-x64", java=25, listed=(), no_manifest=False, no_main=False, entries=None, kind="native"):
    manifest = {"version": version, "platform": platform, "javaFeature": java, "files": [main_name(side), *listed]}
    if side == "rust":
        manifest.update({"kind": kind, "binary": "velo-launcher"})
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        if not no_main:
            info = zipfile.ZipInfo(main_name(side))
            info.external_attr = 0o755 << 16
            z.writestr(info, main_bytes(side))
        if not no_manifest:
            z.writestr("velo-launcher-app.json", json.dumps(manifest))
        for name, body in (entries or {}).items():
            z.writestr(name, body)
    return buf.getvalue()


def app_root(side):
    return ".velo-client-dev/" + ("launcher-app/" if side == "java" else "launcher-native/")


def unpacked(side, version, markers=None, main=True):
    """An already unpacked version folder for `side`, plus marker files (name -> text)."""
    files = {}
    if main:
        files[app_root(side) + f"{version}/{main_name(side)}"] = main_bytes(side)
        manifest = {"version": version, "platform": "linux-x64", "javaFeature": 25, "files": [main_name(side)]}
        if side == "rust":
            manifest.update({"kind": "native", "binary": "velo-launcher"})
        files[app_root(side) + f"{version}/velo-launcher-app.json"] = json.dumps(manifest)
    for name, text in (markers or {}).items():
        files[app_root(side) + name] = text
    return files


JAVA_HOME = "/usr/lib/jvm/java-25-amazon-corretto"
APPPROPS = {"jpackage.app-path": APPPATH, "os.name": "Linux", "velo.noAppUpdate": "false", "gate.javaHome": JAVA_HOME}
UPD = ".velo-client-dev/updates/"


def appinstall(name, spec=None, seed=None, version="1.6.9.1", props=None):
    spec = spec or {}
    scenario(name, "appinstall",
             data=lambda side: {"routes": {}, "properties": pre_props(**{**APPPROPS, **(props or {})}), "zip": UPD + "update.zip", "version": version},
             files=lambda side: {UPD + "update.zip": app_zip(side, version=version, **spec), **((seed or (lambda s: {}))(side))}, tools=[], binary=True)


appinstall("appzip-ok")
appinstall("appzip-reinstall-over-old-copy", seed=lambda side: {app_root(side) + "1.6.9.1/stale.txt": "x", **unpacked(side, "1.6.9.1")})
appinstall("appzip-clears-markers", seed=lambda side: unpacked(side, "1.6.8", {"failed-1.6.9.1": "x", "booting-1.6.9.1": "2", "current.txt": "1.6.8"}))
appinstall("appzip-no-manifest", {"no_manifest": True})
appinstall("appzip-java-mismatch", {"java": 21})
appinstall("appzip-platform-mismatch", {"platform": "windows-x64"})
appinstall("appzip-listed-file-missing", {"listed": ["extra.dat"]})
appinstall("appzip-no-main-file", {"no_main": True})
appinstall("appzip-unsafe-entries", {"entries": {"../evil.txt": "x", "/abs.txt": "x", "a\\b.txt": "x", "keep.txt": "k"}})
appinstall("appzip-extra-file", {"entries": {"README.txt": "hello"}, "listed": ["README.txt"]})
appinstall("appzip-keeps-other-versions", seed=lambda side: {**unpacked(side, "1.6.8"), app_root(side) + "current.txt": "1.6.8"})


def hop(name, files, props=None, ages=None):
    scenario(name, "apphop", data=lambda side: {"routes": {}, "properties": pre_props(**{**APPPROPS, **(props or {})})},
             files=lambda side: files(side), tools=[], binary=True,
             ages=ages or {})


cur = lambda side, v="1.6.9.1": {app_root(side) + "current.txt": v}
hop("apphop-newer", lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)})
hop("apphop-pointer-missing", lambda side: unpacked(side, "1.6.9.1"))
hop("apphop-same-version-cleans-up", lambda side: {**unpacked(side, "1.6.1.5"), **unpacked(side, "1.6.0"), **cur(side, "1.6.1.5")})
hop("apphop-older-version-cleans-up", lambda side: {**unpacked(side, "1.6.0"), **cur(side, "1.6.0")})
hop("apphop-failed-marker", lambda side: {**unpacked(side, "1.6.9.1", {"failed-1.6.9.1": "x"}), **cur(side)})
hop("apphop-no-main-file", lambda side: {**unpacked(side, "1.6.9.1", main=False), app_root(side) + "1.6.9.1/other.txt": "x", **cur(side)})
hop("apphop-booting-first-retry", lambda side: {**unpacked(side, "1.6.9.1", {"booting-1.6.9.1": "1"}), **cur(side)})
hop("apphop-booting-second-try-old", lambda side: {**unpacked(side, "1.6.9.1", {"booting-1.6.9.1": "2"}), **cur(side)})
hop("apphop-booting-second-try-recent", lambda side: {**unpacked(side, "1.6.9.1", {"booting-1.6.9.1": "2"}), **cur(side)},
    ages=lambda side: {app_root(side) + "booting-1.6.9.1": 5})
hop("apphop-booting-garbled-count", lambda side: {**unpacked(side, "1.6.9.1", {"booting-1.6.9.1": "many"}), **cur(side)})
hop("apphop-not-packaged", lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)}, props={"jpackage.app-path": None})
hop("apphop-update-flag-off", lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)}, props={"velo.noAppUpdate": "true"})
hop("apphop-already-hopped", lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)}, props={"velo.appHop": "1.6.9.1"})
hop("apphop-pointer-has-spaces", lambda side: {**unpacked(side, "1.6.9.1"), **cur(side, " 1.6.9.1 \n")})


def prep(name, release_assets, seed=None, props=None, tools=("dpkg",), spec=None, bad_hash=False, status=None, extra_routes=None):
    """prepareLauncher against a fake GitHub: `release_assets(side)` -> list of assets; the zip (when `zip`) is served from the mirror."""
    def data(side):
        zipbytes = app_zip(side, **(spec or {}))
        kind = "app" if side == "java" else "native"
        zname = f"velo-client-launcher-1.6.9.1-{kind}-linux-x64.zip"
        assets = release_assets(side, zname, zipbytes)
        routes = {GITHUB: [{"body": json.dumps([release("v1.6.9.1", assets)])}],
                  f"https://velo-client.com/dl/v1/{zname}": [{"base64": b64(b"broken zip" if bad_hash else zipbytes)} if status is None else {"status": status}],
                  "https://velo-client.com/dl/v1/velo-client-launcher_1.6.9.1-1_amd64.deb": [{"body": "deb" * 10}]}
        routes.update(extra_routes or {})
        return {"routes": routes, "properties": pre_props(**{**APPPROPS, **(props or {})})}
    scenario(name, "prepare", data=data, files=(lambda side: seed(side)) if seed else {}, tools=list(tools), binary=True)


def with_zip(side, zname, zipbytes):
    return installers("1.6.9.1") + [asset(zname, zipbytes, 900)]


prep("prepare-app-zip", with_zip)
prep("prepare-zip-hash-mismatch", with_zip, bad_hash=True)
prep("prepare-zip-both-hosts-down", with_zip, status=503)
prep("prepare-zip-wrong-java", with_zip, spec={"java": 21})
prep("prepare-zip-missing-main", with_zip, spec={"no_main": True})
prep("prepare-no-zip-in-release", lambda side, zname, zipbytes: installers("1.6.9.1"))
prep("prepare-no-zip-no-installer", lambda side, zname, zipbytes: [])
prep("prepare-already-staged", with_zip, seed=lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)})
prep("prepare-staged-but-failed", with_zip, seed=lambda side: {**unpacked(side, "1.6.9.1", {"failed-1.6.9.1": "x"}), **cur(side)})
prep("prepare-not-packaged", with_zip, props={"jpackage.app-path": None})
prep("prepare-update-flag-off", with_zip, props={"velo.noAppUpdate": "true"})
prep("prepare-no-dpkg", with_zip, bad_hash=True, tools=())


def tester(name, builds, files=None, seed=None, props=None, status=None, spec=None, dev=True):
    def data(side):
        kind = "app" if side == "java" else "native"
        zname = f"velo-client-launcher-1.6.9.1-{kind}-linux-x64.zip"
        zipbytes = app_zip(side, **(spec or {}))
        routes = {f"{BASE}/v1/tester/builds": builds(side, zname, len(zipbytes))}
        for version, fname in (files or [("1.6.9.1", zname)]):
            fname = fname.replace("{ZIP}", zname)
            routes[f"{BASE}/v1/tester/file?version={version}&name={fname}"] = [{"base64": b64(zipbytes)}] if status is None else [{"status": status, "body": "{}"}]
        return {"routes": routes, "properties": pre_props(**{**APPPROPS, **(props or {})})}
    scenario(name, "testerupdate", data=data, files=(lambda side: seed(side)) if seed else {}, tools=[], binary=True)


def build_list(version="1.6.9.1", extra_files=()):
    return lambda side, zname, size: [{"body": json.dumps({"builds": [{"version": version, "notes": "n", "files": [*extra_files, {"name": zname, "size": size}]}]})}]


tester("tester-newer-build", build_list())
tester("tester-same-version", build_list("1.6.1.5"))
tester("tester-older-build", build_list("1.6.0"))
tester("tester-no-builds", lambda side, z, n: [{"body": json.dumps({"builds": []})}])
tester("tester-not-a-tester", lambda side, z, n: [{"status": 404, "body": json.dumps({"error": "nope"})}])
tester("tester-server-error-text", lambda side, z, n: [{"status": 500, "body": json.dumps({"error": "database is on fire"})}])
tester("tester-server-error-no-body", lambda side, z, n: [{"status": 502, "body": "bad gateway"}])
tester("tester-build-without-this-platform", lambda side, z, n: [{"body": json.dumps({"builds": [{"version": "1.6.9.1", "notes": "n", "files": [
    {"name": "velo-client-launcher-1.6.9.1-app-windows-x64.zip", "size": 5}]}]})}])
tester("tester-download-fails", build_list(), status=404)
tester("tester-zip-wrong-java", build_list(), spec={"java": 21})
tester("tester-already-unpacked", build_list(), seed=lambda side: {**unpacked(side, "1.6.9.1"), **cur(side)})
tester("tester-last-matching-file-wins", lambda side, z, n: [{"body": json.dumps({"builds": [{"version": "1.6.9.1", "notes": "n", "files": [
    {"name": z.replace("1.6.9.1", "1.6.9.1-first"), "size": 3}, {"name": z, "size": n}]}]})}])

# Steps where Rust differs from the 1.6.2 reference on purpose, with the exact Rust result. VulkanMod is gone (2026-12-01):
# Vulkan on 1.21.11 is Velo's own renderer, whose window a waiting game hides like OpenGL's; this reference jar has no
# renderer, so the choice there runs OpenGL - no reason to refuse. A VulkanMod jar the player put in still refuses.
_IP_OK = {"op": "supported", "supported": True, "parked": False, "alive": False, "signal": False, "log": []}
_IP_NO = dict(_IP_OK, supported=False)
INTENDED = {
    "ip-vulkan-managed-1-21-11": {3: ("Vulkan on 1.21.11 never means VulkanMod: the waiting game stays",
                                      {"op": "tick", "parked": True, "alive": True, "signal": False, "log": []})},
    "ip-supported-matrix": {8: ("Vulkan on 1.21.11 never means VulkanMod", _IP_OK),
                            12: ("a VulkanMod jar the player put into a 1.21.11 profile runs - it isn't the launcher's to remove", _IP_NO)},
}


def main():
    wanted = sys.argv[1:]
    CACHE.mkdir(parents=True, exist_ok=True)
    GATE_CLASSES.mkdir(parents=True, exist_ok=True)
    stamp = refcache.key_of(["a:" + str(APP), f"f:{HERE}/SystemGate.java", f"f:{VERSION_SHIM}", "s:ip-jar"])
    if not ((GATE_CLASSES / ".stamp").exists() and (GATE_CLASSES / ".stamp").read_text() == stamp and (GATE_CLASSES / "SystemGate.class").exists()):
        # InstantPlay is the reference jar's own (1.6.2 rules); an older source compiled over it used to stand in for it
        shutil.rmtree(GATE_CLASSES, ignore_errors=True)
        GATE_CLASSES.mkdir(parents=True, exist_ok=True)
        subprocess.run([JAVAC, "-nowarn", "-d", str(GATE_CLASSES), "-cp", JARS, str(HERE / "SystemGate.java")], check=True, stderr=subprocess.DEVNULL)
        (GATE_CLASSES / ".stamp").write_text(stamp)
    subprocess.run([str(HERE.parent / "lib/cargo-fast"), "build", "-q", "-p", "velo-system", "--example", "system_gate"], cwd=RS, check=True,
                   env={**os.environ, "CARGO_BUILD_JOBS": "4", "PATH": f"{Path.home()}/.cargo/bin:{os.environ['PATH']}"})
    passed = failed = 0
    for name, sc in S.items():
        if wanted and not any(w in name for w in wanted):
            continue
        results = {}
        for side in ("java", "rust"):
            results[side] = cached_java(name, sc) if side == "java" else run_side(name, sc, side)
        a, b = results["java"], results["rust"]
        note = ""
        for i, (why, step) in INTENDED.get(name, {}).items():
            # intended difference: only that step, only to exactly the expected Rust result
            if isinstance(a.get("steps"), list) and i < len(a["steps"]) and isinstance(b.get("steps"), list) and i < len(b["steps"]) and b["steps"][i] == step:
                a = dict(a, steps=a["steps"][:i] + [step] + a["steps"][i + 1:])
                note = f" (intended: {why})"
        if os.environ.get("GATE_SHOW"):
            print(json.dumps({k: v for k, v in a.items() if k != "tree"}, ensure_ascii=False))
        if a == b and "crash" not in a:   # two identical failures to run are not a match
            passed += 1
            print(f"same      {name}{note}")
        else:
            failed += 1
            print(f"DIFFERENT {name}")
            for key in sorted(set(a) | set(b)):
                if a.get(key) != b.get(key):
                    if isinstance(a.get(key), list) and isinstance(b.get(key), list) and len(a[key]) == len(b[key]):
                        for i, (x, y) in enumerate(zip(a[key], b[key])):
                            if x != y:
                                print(f"   {key}[{i}]\n      java: {json.dumps(x, ensure_ascii=False)[:900]}\n      rust: {json.dumps(y, ensure_ascii=False)[:900]}")
                        continue
                    print(f"   {key}\n      java: {json.dumps(a.get(key), ensure_ascii=False)[:1500]}\n      rust: {json.dumps(b.get(key), ensure_ascii=False)[:1500]}")
    single_instance()
    print(f"same: {passed}, different: {failed}")
    return 1 if failed else 0


UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")


def tree(home):
    out = []
    for p in sorted(home.rglob("*")):
        if not p.is_file():
            continue
        rel = str(p.relative_to(home))
        if rel.startswith(".openjfx") or rel.startswith(".velo-client-dev/logs") or "update.log" in rel or rel.startswith("bin/") or rel in ("scenario.json", "fake.log") or rel.endswith("cache/plus-member"):
            continue
        data = p.read_bytes()
        text = None
        if rel.endswith((".properties", ".txt", ".json", ".sh", ".cmd")):
            text = re.sub(r"(?m)^#\w{3} \w{3} .*$", "#DATE", data.decode(errors="replace"))
            text = re.sub(r"startedAt=\d+", "startedAt=N", text)
            text = re.sub(r"\d{4}-\d\d-\d\dT[\d:.]+Z", "INSTANT", text)
            text = re.sub(r'"createdAtEpochMillis": \d+', '"createdAtEpochMillis": N', text)
        text = text and UUID.sub("UUID", text)
        # files that hold a time or a random id: their length varies
        length = "" if rel.endswith(("instance.json", "default-profile-created", "guide-pending")) else f" {len(data)}"
        rel = UUID.sub("UUID", rel)
        # the jar and the native launcher keep their unpacked versions in two folders under other file names
        rel = rel.replace("/launcher-native/", "/launcher-app/").replace("-native-linux-x64.zip", "-app-linux-x64.zip")
        if rel.startswith(".velo-client-dev/launcher-app/") and rel.count("/") == 3 and rel.rsplit("/", 1)[1] in ("launcher.jar", "velo-launcher", "velo-launcher-app.json"):
            out.append(rel.rsplit("/", 1)[0] + "/<" + ("manifest" if rel.endswith(".json") else "main") + ">")
            continue
        if rel.startswith(".velo-client-dev/updates/") and rel.endswith(".zip"):   # a zip's size depends on the launcher layout it holds
            out.append(rel)
            continue
        out.append(f"{rel}{length}" + (f" {text!r}" if text is not None and len(data) < 600 else ""))
    return out


def prepare(name, sc, side):
    home = CACHE / f"home-{side}"
    shutil.rmtree(home, ignore_errors=True)
    home.mkdir(parents=True)
    bin_dir = home / "bin"
    bin_dir.mkdir()
    for tool in ["sh", "sleep", "cat", "env"]:
        (bin_dir / tool).symlink_to(shutil.which(tool))
    for tool in sc.get("tools", []):
        tool, _, code = tool.partition(":")
        # the fake logs its name and arguments; "pkexec:126" exits with 126
        (bin_dir / tool).write_text(f'#!/bin/sh\necho "{tool} $@" >> "$FAKE_LOG"\n' + (f"exit {code}\n" if code else ("exec \"$@\"\n" if tool == "setsid" else "exit 0\n")))
        (bin_dir / tool).chmod(0o755)
    if "setsid" not in sc.get("tools", []):
        (bin_dir / "setsid").write_text('#!/bin/sh\necho "setsid $@" >> "$FAKE_LOG"\nexec "$@"\n')
        (bin_dir / "setsid").chmod(0o755)
    (bin_dir / "velo-launcher").write_text('#!/bin/sh\necho "app $1" >> "$FAKE_LOG"\n')
    (bin_dir / "velo-launcher").chmod(0o755)
    files = sc.get("files") or {}
    files = files(side) if callable(files) else files   # scenarios whose files differ per side (the jar and native launcher layouts)
    for rel, content in files.items():
        p = home / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        data_bytes = content if isinstance(content, bytes) else content.encode()
        p.write_bytes(data_bytes.replace(b"{HOME}", str(home).encode()) if b"{HOME}" in data_bytes else data_bytes)
        os.utime(p, (1_700_000_000, 1_700_000_000))
    ages = sc.get("ages") or {}
    ages = ages(side) if callable(ages) else ages
    for rel, ago in ages.items():   # files whose age matters (hs_err logs): seconds before now
        os.utime(home / rel, (time.time() - ago, time.time() - ago))
    data = sc["data"](side) if callable(sc["data"]) else sc["data"]
    data = json.loads(json.dumps(data).replace("{BIN}", str(bin_dir)).replace("{HOME}", str(home)))
    for p in (data.get("properties") or {}):
        data["properties"][p] = data["properties"][p].replace("{BIN}", str(bin_dir))
    routes = data.setdefault("routes", {})
    routes.update(sc.get("routes_extra") or {})
    for url, answers in list(routes.items()):
        routes[url] = [dict(a) for a in answers]
    (home / "scenario.json").write_text(json.dumps(data))
    return home, bin_dir


def pinned(home, pin):
    """Shell lines for a private mount namespace: a fixed /proc/meminfo, a disk of a given size, other "games"."""
    lines = []
    meminfo = Path("/proc/meminfo").read_text()
    for key in ("MemAvailable", "SwapTotal", "SwapFree"):
        value = pin["MemAvailable"] if key == "MemAvailable" else pin["SwapTotal"]
        meminfo = re.sub(rf"(?m)^{key}:.*$", f"{key}: {value} kB", meminfo)
    fake = CACHE / "meminfo"
    fake.write_text(meminfo)
    lines.append(f"/usr/bin/mount --bind {fake} /proc/meminfo || exit 9")
    if pin["disk_mb"]:
        copy = CACHE / "home-copy"
        shutil.rmtree(copy, ignore_errors=True)
        shutil.copytree(home, copy, symlinks=True)
        lines.append(f"/usr/bin/mount -t tmpfs -o size={pin['disk_mb']}m tmpfs {home} || exit 9")
        lines.append(f"/usr/bin/cp -a {copy}/. {home}")
    if pin["minecraft"]:
        # a shell under the name "java" with the game's main class in its arguments
        shutil.copy("/bin/dash", CACHE / "java")
        for _ in range(pin["minecraft"]):
            lines.append(f"{CACHE}/java -c '/usr/bin/sleep 60 >/dev/null 2>&1; true' net.minecraft.client.main.Main >/dev/null 2>&1 &")
            lines.append("games=\"$games $!\"")
        lines.append("/usr/bin/sleep 0.3")
    return lines


def cached_java(name, sc):
    """The Java side of a scenario, or what the last identical run gave (gate/lib/refcache.py; VELO_GATE_NOCACHE=1 = always run)."""
    key = refcache.key_of(["a:" + str(APP), "t:", f"s:system-java|{name}|{json.dumps(sc, sort_keys=True, default=lambda o: o("java") if callable(o) else repr(o))}|{APP_VERSION}", f"f:{HERE}/SystemGate.java", "s:ip-jar"])
    cache_file = CACHE / f"java-{name}.result.json"
    if refcache.fetch(key, [str(cache_file)]) == 0:
        return json.loads(cache_file.read_text())
    result = run_side(name, sc, "java")
    if "crash" not in result:
        cache_file.write_text(json.dumps(result))
        refcache.store(key, [str(cache_file)])
    return result


def run_side(name, sc, side):
    home, bin_dir = prepare(name, sc, side)
    log = home / "fake.log"
    env = {"PATH": str(bin_dir), "HOME": str(home), "TMPDIR": str(home / "tmp"), "FAKE_LOG": str(log), "GATE_RESOURCES": str(REF), "LC_ALL": "C.UTF-8", "TZ": "UTC"}
    data = json.loads((home / "scenario.json").read_text())
    if side == "java":
        props = [f"-D{k}={v}" for k, v in (data.get("properties") or {}).items()]
        cmd = [JAVA, "--enable-native-access=ALL-UNNAMED", f"-Duser.home={home}", "-Djava.io.tmpdir=" + str(home / "tmp"), *props, "-cp",
               f"{GATE_CLASSES}:{JARS}", "SystemGate", sc["command"], str(home / "scenario.json")]
    else:
        cmd = [str(RUST), sc["command"], str(home / "scenario.json")]
    (home / "tmp").mkdir(exist_ok=True)
    script = ["/usr/sbin/ip link set lo up 2>/dev/null", "games="]
    if "pin" in sc:
        script += pinned(home, sc["pin"])
    script += ['"$@"', "code=$?", '[ -n "$games" ] && { /usr/bin/pkill -P "$(echo $games | /usr/bin/tr " " ",")" 2>/dev/null; kill $games 2>/dev/null; }', "exit $code"]
    done = subprocess.run(["/usr/bin/unshare", "-rnm", "/bin/sh", "-c", "\n".join(script), "sh", *cmd], env=env, capture_output=True, text=True, timeout=300,
                          cwd=str(home) if sc.get("cwd_home") else None)
    if (home / "fake.log").exists() and "setsid" in (home / "fake.log").read_text():
        time.sleep(1.6)   # the relaunch shell sleeps a second before it starts the app
    line = next((l for l in done.stdout.splitlines() if l.startswith("@@")), None)
    if line is None:
        return {"crash": (done.stdout + done.stderr)[-800:]}
    out = json.loads(line[2:])
    # the two launcher layouts: another zip name and another main file (an app zip is the jar launcher's, a native zip the Rust one's)
    if "requests" in out:
        out["requests"] = [r.replace("-native-linux-x64.zip", "-app-linux-x64.zip") for r in out["requests"]]
        if sc["command"] == "testerupdate":
            # the engine switch (docs/rust-launcher-switch.md): a tester check also fetches the update policy (testerEngine) - the Java
            # bridge (launch/TesterUpdate.java) and the Rust launcher do, the 1.6.2.2 reference jar does not
            out["requests"] = [r for r in out["requests"] if not r.endswith("/v1/update-policy")]
    if isinstance(out.get("error"), str):
        out["error"] = out["error"].replace("launcher.jar", "<main>").replace("velo-launcher", "<main>")
    out["tree"] = tree(home)
    if log.exists():
        out["programs"] = [re.sub(r"\b\d{3,}\b", "PID", l.replace(str(home), "HOME")) for l in log.read_text().splitlines()]
    return out


def single_instance():
    """Java holds the lock and Rust asks, then the other way round."""
    for holder, asker in (("java", "rust"), ("rust", "java")):
        for role_msg in ("show", "launch my profile\t--ai --ai-port 25621"):
            home = CACHE / "home-single"
            shutil.rmtree(home, ignore_errors=True)
            home.mkdir(parents=True)
            (home / "tmp").mkdir()
            env = {"PATH": "/usr/bin:/bin", "HOME": str(home), "GATE_RESOURCES": str(REF), "TZ": "UTC"}
            script = home / "both.sh"
            def cmd_for(side, role, message):
                data = {"role": role, "message": message, "properties": pre_props()}
                path = home / f"s-{side}-{role}.json"
                path.write_text(json.dumps(data))
                if side == "java":
                    return [JAVA, f"-Duser.home={home}", f"-Djava.io.tmpdir={home}/tmp", "-cp", f"{GATE_CLASSES}:{JARS}", "SystemGate", "single", str(path)]
                return [str(RUST), "single", str(path)]
            import shlex
            h = shlex.join(cmd_for(holder, "hold", "show"))
            a = shlex.join(cmd_for(asker, "try", role_msg))
            script.write_text(f"#!/bin/sh\n/usr/sbin/ip link set lo up\n{h} > {home}/hold.out &\nHP=$!\nfor i in $(seq 1 100); do grep -q '^held' {home}/hold.out 2>/dev/null && break; sleep 0.2; done\n{a} > {home}/ask.out\nwait $HP\n")
            subprocess.run(["/usr/bin/unshare", "-rn", "/bin/sh", str(script)], env=env, timeout=120, capture_output=True)
            try:
                hold = next(l for l in (home / "hold.out").read_text().splitlines() if l.startswith("@@"))
                ask = next(l for l in (home / "ask.out").read_text().splitlines() if l.startswith("@@"))
                got_hold, got_ask = json.loads(hold[2:]), json.loads(ask[2:])
                want = "show" if role_msg == "show" else "launch " + role_msg[len("launch "):]
                ok_ = got_hold.get("got") is True and got_ask.get("got") is False and got_hold.get("received") == want
            except Exception as e:
                ok_, got_hold, got_ask = False, str(e), None
            print(("same      " if ok_ else "DIFFERENT ") + f"single-instance holder={holder} asker={asker} message={role_msg!r}" + ("" if ok_ else f" {got_hold} {got_ask}"))
            global_counts[0 if ok_ else 1] += 1


global_counts = [0, 0]

if __name__ == "__main__":
    code = main()
    print(f"single-instance checks: {global_counts[0]} ok, {global_counts[1]} failed")
    sys.exit(code or (1 if global_counts[1] else 0))

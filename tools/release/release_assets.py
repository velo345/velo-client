#!/usr/bin/env python3
"""The one place that knows every file name of a launcher release / tester build, for both engines (Java, native), and what
the updaters parse. Used by the CI workflows (collect, select), by go.sh (check) and by tools/release/native-dry-run.sh.

Why one place: the two builds produce files with the SAME name (Velo-Client-Setup-<v>.exe, velo-client-launcher-<v>-linux-x64.tar.gz,
...-macos-<cpu>.dmg), and the updaters pick installers by suffix and keep the LAST match (UpdateService.check / update_service.rs), the
tester server's newestInstaller the first - so a release that carries both engines' installers would pick one at random, and GitHub's
--clobber / the tester server's putFile would overwrite one with the other. The rules this enforces (mode = launcher-engine.json):
  java    Java zips + Java installers                                   (today)
  both    Java zips + native zips + Java installers                     (native installers are NOT release assets: dl/native/ and CI artifacts)
  native  Java zips + native zips + native installers + jpackage's Windows .exe (other Java installers: dl/java/ and CI artifacts)
Tester builds hold both engines at all times: every native file has "-native" in its name, the Java ones never do.

usage:
  release_assets.py names   --version V [--tester]
  release_assets.py expected --version V --mode M                             every file name the mode promises
  release_assets.py collect --version V --src DIR --dst DIR [--tester]        copies one runner's native files to their final names
  release_assets.py select  --version V --mode M --dir DIR [--part zips|installers]   the files that go onto the GitHub release
  release_assets.py check   --version V --mode M (--dir DIR | --json FILE) [--tester] [--manifests]
"""
import argparse, hashlib, json, os, re, shutil, sys, zipfile

PLATFORMS = ["windows-x64", "linux-x64", "macos-arm64", "macos-x64"]
MODES = ["java", "both", "native"]


def prefix(tester):
    return "velo-client-tester" if tester else "velo-client-launcher"


def zips(v, tester=False):
    p = prefix(tester)
    return {"java": {pl: f"{p}-{v}-app-{pl}.zip" for pl in PLATFORMS}, "native": {pl: f"{p}-{v}-native-{pl}.zip" for pl in PLATFORMS}}


def native_installers(v, tester=False, appimage=False):
    """Native installers by their FINAL names. Release: the Java build's names (so the website, AUR, old updaters need no change).
    Tester: always with "-native" (the Java tester files share the folder)."""
    p = prefix(tester)
    if tester:
        return {"windows": f"{p}-{v}-native-windows-x64-setup.exe", "linux-deb": f"{p}-{v}-native-amd64.deb", "linux-tar": f"{p}-{v}-native-linux-x64.tar.gz",
                "macos-arm64": f"{p}-{v}-native-macos-arm64.dmg", "macos-x64": f"{p}-{v}-native-macos-x64.dmg"}
    out = {"windows": f"Velo-Client-Setup-{v}.exe", "linux-deb": f"{p}_{v}_amd64.deb", "linux-tar": f"{p}-{v}-linux-x64.tar.gz",
           "macos-arm64": f"{p}-{v}-macos-arm64.dmg", "macos-x64": f"{p}-{v}-macos-x64.dmg"}
    if appimage:
        out["linux-appimage"] = f"Velo-Client-{v}-x86_64.AppImage"
    return out


def java_installers(v):
    """What package-launcher.yml attaches today (GitHub turns the spaces of jpackage's .exe into dots)."""
    p = prefix(False)
    return {"windows-wix": f"Velo.Client.Launcher-{v}.exe", "windows": f"Velo-Client-Setup-{v}.exe", "linux-deb": f"{p}_{v}_amd64.deb",
            "linux-tar": f"{p}-{v}-linux-x64.tar.gz", "macos-arm64": f"{p}-{v}-macos-arm64.dmg", "macos-x64": f"{p}-{v}-macos-x64.dmg"}


def expected(v, mode, appimage=False):
    z = zips(v)
    out = set(z["java"].values())
    if mode in ("both", "native"):
        out |= set(z["native"].values())
    out |= set((native_installers(v, appimage=appimage) if mode == "native" else java_installers(v)).values())
    if mode == "native":
        # Java launchers from jpackage's .exe (not Inno) need it to see a launcher update at all (1.6.3 update loop)
        out.add(java_installers(v)["windows-wix"])
    return out


# ---- what the updaters parse (kept in step with AppUpdate.pick / NativeHop.pick / app_update::pick / UpdateService.check) ----
def java_pick(names, v, platform):
    return next((n for n in names if n == f"velo-client-launcher-{v}-app-{platform}.zip"), None)


def native_pick(names, v, platform):
    return next((n for n in names if n == f"velo-client-launcher-{v}-native-{platform}.zip"), None)


def installer_pick(names, platform, inno=False):
    """UpdateService.check / update_service.rs: the LAST asset whose name fits the OS (Windows: Setup-prefixed .exe for Inno installs,
    any other .exe for the WiX one; Linux .deb; Mac -macos-<cpu>.dmg)."""
    pick = None
    for n in names:
        if platform == "windows-x64" and n.endswith(".exe") and n.startswith("Velo-Client-Setup") == inno:
            pick = n
        elif platform == "linux-x64" and n.endswith(".deb"):
            pick = n
        elif platform.startswith("macos-") and n.endswith(f"-{platform}.dmg"):
            pick = n
    return pick


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def check(names, v, mode, tester=False, appimage=False):
    errors = []
    if len(set(names)) != len(names):
        errors.append("a file name twice: " + ", ".join(sorted(n for n in set(names) if names.count(n) > 1)))
    names = list(names)
    if tester:
        z = zips(v, True)
        native_files = set(z["native"].values()) | set(native_installers(v, True).values())
        for engine in ("java", "native"):
            for n in z[engine].values():
                if n not in names and (engine == "java" or mode != "java"):
                    errors.append(f"missing {n}")
        for n in names:
            if ("-native" in n) != (n in native_files) and n.endswith((".zip", ".deb", ".dmg", ".gz", ".exe")):
                errors.append(f"{n}: a native tester file must have -native in its name (and only those): the Java files share the folder")
        return errors
    want = expected(v, mode, appimage)
    for n in sorted(want - set(names)):
        if not (n.endswith(".AppImage")):
            errors.append(f"missing {n}")
    for n in sorted(set(names) - want):
        if not re.search(r"velo-client-\d|\.jar$|\.json$|\.sig$|\.txt$|\.md$|-sources", n):
            errors.append(f"unexpected {n} in a {mode} release")
    # exactly what the updaters would pick, per platform: one installer, of the right engine
    for pl in PLATFORMS:
        for engine, pick in (("java", java_pick), ("native", native_pick)):
            if (engine == "native" and mode == "java"):
                continue
            if pick(names, v, pl) is None:
                errors.append(f"no {engine} zip for {pl}")
        for inno in (False, True) if pl == "windows-x64" else (False,):
            got = installer_pick(names, pl, inno)
            fits = set((native_installers(v, appimage=appimage) if mode == "native" else java_installers(v)).values())
            if mode == "native" and pl == "windows-x64" and not inno:
                fits.add(java_installers(v)["windows-wix"])
            if got is not None and got not in fits:
                errors.append(f"{pl}{' (Inno)' if inno else ''}: an old launcher would take {got}, which is not a {'native' if mode == 'native' else 'Java'} installer")
            if got is None:
                errors.append(f"{pl}{' (Inno)' if inno else ''}: no installer an updater would pick")
    return errors


def check_manifests(directory, v, tester=False):
    """The native zips' own manifests: version, kind, platform, javaFeature, binary and files must agree with the name and the content."""
    errors = []
    for pl, name in zips(v, tester)["native"].items():
        path = os.path.join(directory, name)
        if not os.path.isfile(path):
            continue
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            if "velo-launcher-app.json" not in names:
                errors.append(f"{name}: no velo-launcher-app.json")
                continue
            m = json.loads(z.read("velo-launcher-app.json"))
            if m.get("kind") != "native" or m.get("platform") != pl or m.get("version") != v:
                errors.append(f"{name}: manifest says {m.get('kind')}/{m.get('platform')}/{m.get('version')}")
            if not isinstance(m.get("javaFeature"), int):
                errors.append(f"{name}: javaFeature is not a number")
            if m.get("binary") not in names:
                errors.append(f"{name}: the binary {m.get('binary')} is not in the zip")
            for f in m.get("files", []):
                if f not in names:
                    errors.append(f"{name}: lists {f}, which is not in the zip")
            if pl.startswith("macos") and ".app/Contents/MacOS/" not in m.get("binary", ""):
                errors.append(f"{name}: a Mac build must be a whole .app")
    return errors


def listing(directory):
    return sorted(n for n in os.listdir(directory) if os.path.isfile(os.path.join(directory, n)))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["names", "expected", "collect", "select", "check"])
    ap.add_argument("--version", required=True)
    ap.add_argument("--mode", choices=MODES, default="java")
    ap.add_argument("--tester", action="store_true")
    ap.add_argument("--appimage", action="store_true")
    ap.add_argument("--src")
    ap.add_argument("--dst")
    ap.add_argument("--dir")
    ap.add_argument("--json")
    ap.add_argument("--part", choices=["all", "zips", "installers"], default="all")
    ap.add_argument("--manifests", action="store_true")
    ap.add_argument("--manifests-only", action="store_true", help="check only the native zips' manifests (one runner's folder)")
    a = ap.parse_args()
    v = a.version
    if a.cmd == "names":
        print(json.dumps({"zips": zips(v, a.tester), "native_installers": native_installers(v, a.tester, True), "java_installers": java_installers(v)}, indent=1))
        return 0
    if a.cmd == "expected":
        print("\n".join(sorted(expected(v, a.mode))))
        return 0
    if a.cmd == "collect":
        # one runner's output (package-native.sh, package-native-linux.sh, the workflow's Inno / dmg steps) -> final names
        p = prefix(a.tester)
        os.makedirs(a.dst, exist_ok=True)
        found = {}
        for n in listing(a.src):
            for pl in PLATFORMS:
                if n == f"{p}-{v}-native-{pl}.zip":
                    found[n] = n
            ni = native_installers(v, a.tester, True)
            mapping = {f"Velo-Client-Setup-{v}.exe": "windows", f"{p}_{v}_amd64.deb": "linux-deb", f"{p}-{v}-linux-x64.tar.gz": "linux-tar",
                       f"Velo-Client-{v}-macos-arm64.dmg": "macos-arm64", f"Velo-Client-{v}-macos-x64.dmg": "macos-x64",
                       f"Velo-Client-{v}-x86_64.AppImage": "linux-appimage", f"Velo-Tester-{v}-x86_64.AppImage": None,
                       f"{p}-{v}-macos-arm64.dmg": "macos-arm64", f"{p}-{v}-macos-x64.dmg": "macos-x64",
                       f"{p}-{v}-native-windows-x64-setup.exe": "windows"}
            if n in mapping and mapping[n] in ni:
                found[n] = ni[mapping[n]]
        if not found:
            print(f"nothing to collect in {a.src}", file=sys.stderr)
            return 1
        for src, dst in found.items():
            shutil.copy2(os.path.join(a.src, src), os.path.join(a.dst, dst))
            print(f"{src} -> {dst}")
        return 0
    if a.cmd == "select":
        z = zips(v)
        java_zips, native_zips = set(z["java"].values()), set(z["native"].values())
        installers = set(native_installers(v, appimage=True).values()) if a.mode == "native" else set(java_installers(v).values())
        zip_part = java_zips | (native_zips if a.mode != "java" else set())
        chosen = {"all": zip_part | installers, "zips": zip_part, "installers": installers}[a.part]
        for n in listing(a.dir):
            if n in chosen:
                print(os.path.join(a.dir, n))
        return 0
    # check
    if a.manifests_only:
        errors = check_manifests(a.dir, v, a.tester)
        for e in errors:
            print("FAIL", e)
        print("FAIL" if errors else "ok", "manifests")
        return 1 if errors else 0
    if a.json:
        data = json.load(open(a.json))
        assets = data.get("assets", data) if isinstance(data, dict) else data
        names = [x["name"] for x in assets]
    else:
        names = listing(a.dir)
    errors = check(names, v, a.mode, a.tester, a.appimage)
    if a.manifests and a.dir:
        errors += check_manifests(a.dir, v, a.tester)
    for e in errors:
        print("FAIL", e)
    print(f"{'FAIL' if errors else 'ok'}: {len(names)} files, mode {a.mode}{' (tester)' if a.tester else ''}")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())

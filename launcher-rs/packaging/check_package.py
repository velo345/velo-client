#!/usr/bin/env python3
"""Inspects a staged / installed launcher folder made by package-native.sh and fails (exit 1) on anything the real
systems would reject. Runs in CI right after the packaging step (before signing: --structure-only, after it: whole) and
on the Linux PC (gate/platforms/package.sh) against stand-in executables, so the bundle rules are checked everywhere.

usage: check_package.py <folder> --platform <p> --binary-rel <path> [--runtime] [--structure-only] [--stand-in] [--sealed]
                        [--probe <layout_probe binary>]
  --runtime         the first-install folder: the game's Java must be there too
  --structure-only  no manifest yet (and no signature yet)
  --stand-in        the executables are test stand-ins (size, CPU subtype and the runtime's file kinds are not checked)
  --sealed          the bundle is signed: its _CodeSignature/CodeResources is checked against the files (hashes, nothing added)
  --probe           velo-system's `layout_probe` example: asks the launcher's own code (app_update::dirs_for / is_packaged) where
                    it looks for resources/ and runtime/ in this tree, and every answer must exist

The macOS rules are Apple's (TN2206, "Placing Content in a Bundle"): the bundle root holds only Contents; Contents holds
Info.plist, MacOS, Resources (and _CodeSignature once signed); Contents/MacOS holds only the executable (anything else
there is "code" that has to be signed, and a data file is rejected by `codesign --verify --deep --strict`); data - and the
runtime, which codesign seals as data - lives in Contents/Resources; no symlink leaves the bundle.
"""
import argparse, hashlib, json, os, plistlib, re, struct, subprocess, sys

errors = []


def fail(message):
    errors.append(message)


def read(path, n=64):
    with open(path, "rb") as f:
        return f.read(n)


def kind(path):
    head = read(path, 20)
    if head[:2] == b"MZ":
        return "pe"
    if head[:4] == b"\x7fELF":
        return "elf"
    if head[:4] in (b"\xcf\xfa\xed\xfe", b"\xce\xfa\xed\xfe", b"\xca\xfe\xba\xbe", b"\xbe\xba\xfe\xca"):
        return "macho"
    return "data"


def macho_cpu(path):
    head = read(path, 8)
    if head[:4] == b"\xcf\xfa\xed\xfe":
        return {0x0100000C: "arm64", 0x01000007: "x64"}.get(struct.unpack("<I", head[4:8])[0], "other")
    return "universal-or-other"


def pe_machine(path):
    with open(path, "rb") as f:
        f.seek(0x3C)
        offset = struct.unpack("<I", f.read(4))[0]
        f.seek(offset)
        if f.read(4) != b"PE\0\0":
            return None
        return struct.unpack("<H", f.read(2))[0]


def has_code_signature(path):
    """Does the (64-bit, thin) Mach-O file carry an LC_CODE_SIGNATURE load command? (Apple Silicon will not run it without.)"""
    with open(path, "rb") as f:
        head = f.read(32)
        if head[:4] != b"\xcf\xfa\xed\xfe":
            return False
        ncmds = struct.unpack("<I", head[16:20])[0]
        for _ in range(ncmds):
            cmd, size = struct.unpack("<II", f.read(8))
            if cmd == 0x1D:
                return True
            f.seek(size - 8, 1)
    return False


def check_seal(contents, exe_name):
    """What `codesign --verify --deep --strict` finds out about the sealed resources, redone here: every file the signature
    lists exists with the recorded SHA-256, and no file was added since (the two things a zip round trip or a stray file break)."""
    path = os.path.join(contents, "_CodeSignature", "CodeResources")
    if not os.path.isfile(path):
        fail("signed bundle without _CodeSignature/CodeResources")
        return
    sealed = plistlib.load(open(path, "rb")).get("files2", {})
    for rel, entry in sealed.items():
        f = os.path.join(contents, rel)
        if "symlink" in entry:
            if not os.path.islink(f):
                fail(f"seal: {rel} should be a symlink")
        elif not os.path.isfile(f):
            fail(f"seal: {rel} is sealed but missing")
        elif hashlib.sha256(open(f, "rb").read()).digest() != entry.get("hash2"):
            fail(f"seal: {rel} changed since it was signed")
    for base, _, names in os.walk(contents):
        for n in names:
            rel = os.path.relpath(os.path.join(base, n), contents).replace(os.sep, "/")
            if rel.startswith("_CodeSignature/") or rel == "Info.plist" or rel == f"MacOS/{exe_name}" or n == ".DS_Store":
                continue
            if rel not in sealed:
                fail(f"seal: {rel} is not sealed (added after signing)")
    exe = os.path.join(contents, "MacOS", exe_name)
    if os.path.isfile(exe) and not has_code_signature(exe):
        fail("the executable carries no code signature (Apple Silicon refuses to run it)")


def walk(root):
    for base, dirs, names in os.walk(root):
        for n in dirs + names:
            yield os.path.join(base, n)


def check_tree(root, runtime_root):
    junk = {".DS_Store", "__MACOSX", "Thumbs.db", "desktop.ini"}
    for path in walk(root):
        rel = os.path.relpath(path, root)
        name = os.path.basename(path)
        if name in junk or name.endswith(".part") or name.endswith(".tmp"):
            fail(f"stray file {rel}")
        if ":" in name or "\\" in name:
            fail(f"a name the updater skips (':' or '\\'): {rel}")
        if os.path.islink(path):
            target = os.readlink(path)
            inside = runtime_root and os.path.commonpath([path, runtime_root]) == runtime_root
            resolved = os.path.realpath(path)
            if not inside:
                fail(f"symlink outside the runtime: {rel} -> {target} (an app zip cannot carry it)")
            elif os.path.isabs(target) or not os.path.realpath(resolved).startswith(os.path.realpath(root) + os.sep):
                fail(f"symlink that leaves the bundle: {rel} -> {target} (codesign --strict refuses it)")


def check_manifest(stage, platform, binary_rel, runtime_prefix=None):
    path = os.path.join(stage, "velo-launcher-app.json")
    if not os.path.isfile(path):
        fail("no velo-launcher-app.json")
        return
    m = json.load(open(path))
    if m.get("kind") != "native" or m.get("platform") != platform:
        fail(f"manifest kind/platform: {m.get('kind')}/{m.get('platform')}")
    if m.get("binary") != binary_rel:
        fail(f"manifest binary {m.get('binary')!r} != {binary_rel!r}")
    listed = m.get("files", [])
    if listed != sorted(listed) or len(set(listed)) != len(listed):
        fail("manifest files are not sorted / unique")
    on_disk = set()
    for base, _, names in os.walk(stage):
        for n in names:
            on_disk.add(os.path.relpath(os.path.join(base, n), stage).replace(os.sep, "/"))
    on_disk.discard("velo-launcher-app.json")
    if runtime_prefix:  # the first-install folder adds the game's Java, which no app zip carries
        on_disk = {f for f in on_disk if not f.startswith(runtime_prefix)}
    if not isinstance(m.get("javaFeature"), int):
        fail("manifest javaFeature is not a number")
    for f in listed:
        if "\\" in f or ":" in f or ".." in f.split("/") or f.startswith("/"):
            fail(f"manifest entry the updater refuses: {f}")
        if f not in on_disk:
            fail(f"manifest lists a missing file: {f}")
    for f in sorted(on_disk - set(listed)):
        fail(f"file not in the manifest (the updater would not know it): {f}")
    if binary_rel not in on_disk:
        fail(f"binary {binary_rel} missing")


def check_data(data, runtime, stand_in, mac):
    res = os.path.join(data, "resources")
    for need in ("modconfig", "gamejars"):
        if not os.path.isdir(os.path.join(res, need)):
            fail(f"resources/{need} missing in {data}")
    # release builds carry at most the small 1.8.9 jar (Play downloads the others per version, velo-system
    # game_jars::ensure); whatever is bundled needs its build.properties
    jars = os.path.join(res, "gamejars")
    if os.path.isdir(jars):
        names = os.listdir(jars)
        if any(n.endswith(".jar") for n in names) and "build.properties" not in names:
            fail("resources/gamejars/build.properties missing")
    if runtime:
        java = os.path.join(data, "runtime", "bin", "java.exe" if os.path.isfile(os.path.join(data, "runtime", "bin", "java.exe")) else "java")
        if not os.path.isfile(java) or not os.access(java, os.X_OK):
            fail(f"runtime/bin/java missing or not executable in {data}")
        for need in ("release", "lib/modules"):
            if not os.path.exists(os.path.join(data, "runtime", need)):
                fail(f"runtime/{need} missing")
        if mac and not stand_in:
            for path in walk(os.path.join(data, "runtime")):
                rel = os.path.relpath(path, os.path.join(data, "runtime")).replace(os.sep, "/")
                if os.path.isfile(path) and not os.path.islink(path) and (path.endswith(".dylib") or rel.startswith("bin/") or rel == "lib/jspawnhelper"):
                    if kind(path) != "macho":
                        fail(f"runtime file that is not Mach-O (a Linux/Windows JDK?): {os.path.relpath(path, data)}")


def probe(binary, platform, exe, data, runtime, manifest_expected):
    out = subprocess.run([binary, platform, exe], capture_output=True, text=True)
    if out.returncode != 0:
        fail(f"layout_probe failed: {out.stderr.strip()[-300:]}")
        return
    got = json.loads(out.stdout)
    if got["platform"] != platform:
        fail(f"probe platform {got['platform']}")
    if not got["packaged"] and manifest_expected:
        fail("the launcher's own code does not see this executable as an installed launcher")
    if os.path.realpath(got["resources"]) != os.path.realpath(os.path.join(data, "resources")) or not os.path.isdir(got["resources"]):
        fail(f"the launcher looks for resources/ in {got['resources']} - not there")
    if runtime and (os.path.realpath(got["java_home"]) != os.path.realpath(os.path.join(data, "runtime")) or not os.path.isdir(got["java_home"])):
        fail(f"the launcher looks for the Java runtime in {got['java_home']} - not there")
    print(f"  probe: resources {got['resources']}\n         java_home {got['java_home']}")


def check_mac(root, args):
    top = sorted(os.listdir(root))
    apps = [n for n in top if n.endswith(".app")]
    if len(apps) != 1 or apps[0] not in ("Velo Client Launcher.app", "Velo Client Tester.app"):
        fail(f"expected exactly one Velo Client Launcher/Tester .app, found {apps}")
        return
    extra = [n for n in top if n not in apps and n != "velo-launcher-app.json"]
    if extra:
        fail(f"extra entries beside the .app: {extra}")
    app = os.path.join(root, apps[0])
    if sorted(os.listdir(app)) != ["Contents"]:
        fail(f"the bundle root may hold only Contents (codesign: unsealed content in the bundle root): {sorted(os.listdir(app))}")
    contents = os.path.join(app, "Contents")
    entries = set(os.listdir(contents))
    for need in ("Info.plist", "MacOS", "Resources"):
        if need not in entries:
            fail(f"Contents/{need} missing")
    for n in sorted(entries - {"Info.plist", "MacOS", "Resources", "_CodeSignature"}):
        fail(f"unexpected Contents/{n} (code outside the standard locations is sealed twice, data in a code location is rejected)")
    if not args.structure_only and (args.sealed or not args.stand_in) and not os.path.isfile(os.path.join(contents, "_CodeSignature", "CodeResources")):
        fail("the bundle is not signed (no _CodeSignature/CodeResources)")
    plist_path = os.path.join(contents, "Info.plist")
    plist = {}
    if os.path.isfile(plist_path):
        try:
            plist = plistlib.load(open(plist_path, "rb"))
        except Exception as e:  # noqa: BLE001
            fail(f"Info.plist does not parse: {e}")
    for key in ("CFBundleName", "CFBundleDisplayName", "CFBundleIdentifier", "CFBundleExecutable", "CFBundlePackageType", "CFBundleInfoDictionaryVersion",
                "CFBundleIconFile", "CFBundleVersion", "CFBundleShortVersionString", "LSMinimumSystemVersion", "NSAppleEventsUsageDescription"):
        if not plist.get(key):
            fail(f"Info.plist: {key} missing")
    if plist.get("CFBundlePackageType") != "APPL":
        fail("CFBundlePackageType is not APPL")
    for key in ("CFBundleVersion", "CFBundleShortVersionString"):
        if not re.fullmatch(r"\d+(\.\d+){0,2}", str(plist.get(key, ""))):
            fail(f"{key} {plist.get(key)!r}: one to three integers expected")
    if not re.fullmatch(r"[A-Za-z0-9.-]+\.[A-Za-z0-9.-]+", str(plist.get("CFBundleIdentifier", ""))):
        fail("CFBundleIdentifier is not reverse-DNS")
    if plist.get("NSHighResolutionCapable") is not True:
        fail("NSHighResolutionCapable is not true (the launcher would be drawn blurry on Retina)")
    exe_name = plist.get("CFBundleExecutable", "velo-launcher")
    macos = os.path.join(contents, "MacOS")
    if os.path.isdir(macos):
        if os.listdir(macos) != [exe_name]:
            fail(f"Contents/MacOS may hold only the executable {exe_name!r}: {os.listdir(macos)}")
        exe = os.path.join(macos, exe_name)
        if not os.path.isfile(exe) or not os.access(exe, os.X_OK):
            fail("the executable is missing or not executable")
        elif kind(exe) != "macho":
            fail(f"the executable is not Mach-O ({kind(exe)})")
        elif not args.stand_in and macho_cpu(exe) != args.platform.split("-")[1]:
            fail(f"the executable is {macho_cpu(exe)}, the platform is {args.platform}")
        elif not args.stand_in and os.path.getsize(exe) < 1_000_000:
            fail("the executable is suspiciously small")
    icon = plist.get("CFBundleIconFile", "")
    icon_path = os.path.join(contents, "Resources", icon if icon.endswith(".icns") else icon + ".icns")
    if not os.path.isfile(icon_path) or read(icon_path, 4) != b"icns":
        fail(f"CFBundleIconFile {icon!r} is no .icns in Contents/Resources")
    if args.sealed and os.path.isdir(macos):
        check_seal(contents, exe_name)
    if args.binary_rel != f"{apps[0]}/Contents/MacOS/{exe_name}":
        fail(f"binary-rel {args.binary_rel!r} is not the bundle's executable")
    data = os.path.join(contents, "Resources")
    check_data(data, args.runtime, args.stand_in, True)
    check_tree(app, os.path.join(data, "runtime"))
    if args.probe:
        probe(args.probe, args.platform, os.path.join(macos, exe_name), data, args.runtime, True)
    return plist


def check_flat(root, args):
    exe = os.path.join(root, args.binary_rel)
    windows = args.platform.startswith("windows")
    if not os.path.isfile(exe):
        fail(f"{args.binary_rel} missing")
        return
    want = "pe" if windows else "elf"
    if kind(exe) != want:
        fail(f"{args.binary_rel} is {kind(exe)}, expected {want}")
    elif windows and pe_machine(exe) != 0x8664:
        fail("the .exe is not x64")
    if not windows and not os.access(exe, os.X_OK):
        fail("the executable is not executable")
    if not args.stand_in and os.path.getsize(exe) < 1_000_000:
        fail("the executable is suspiciously small")
    check_data(root, args.runtime, args.stand_in, False)
    check_tree(root, os.path.join(root, "runtime"))
    if args.probe:
        probe(args.probe, args.platform, exe, root, args.runtime, not args.structure_only)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("folder")
    ap.add_argument("--platform", required=True)
    ap.add_argument("--binary-rel", required=True)
    ap.add_argument("--runtime", action="store_true")
    ap.add_argument("--structure-only", action="store_true")
    ap.add_argument("--stand-in", action="store_true")
    ap.add_argument("--sealed", action="store_true", help="the bundle is signed: check _CodeSignature against the files")
    ap.add_argument("--probe")
    args = ap.parse_args()
    root = os.path.abspath(args.folder)
    if args.platform.startswith("macos-"):
        check_mac(root, args)
    else:
        check_flat(root, args)
    if not args.structure_only:
        prefix = None
        if args.runtime:
            prefix = (args.binary_rel.split("/")[0] + "/Contents/Resources/runtime/") if args.platform.startswith("macos-") else "runtime/"
        check_manifest(root, args.platform, args.binary_rel, prefix)
    if errors:
        print(f"check_package: {len(errors)} problem(s) in {root}", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        sys.exit(1)
    print(f"check_package: {root} ({args.platform}{', runtime' if args.runtime else ''}) ok")


if __name__ == "__main__":
    main()

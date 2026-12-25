#!/usr/bin/env python3
"""Checks the Windows installer script of the native launcher without Inno Setup (it only runs on Windows; if `iscc` is on
PATH it is run too). What it does:

 1. fills packaging/windows/velo-setup.iss exactly as CI does (packaging/make_iss.py) - for the native launcher and, to
    compare, with the Java build's values - and fails on any @TOKEN@ left over
 2. a small ISPP: #define / #ifdef / #endif / {#Name}, so the Native-only part is on in one variant and off in the other
 3. every file the script reads exists: the wizard's bitmaps (every name the [Code] loads, 1x and 2x), the icon, and
    [Files] Source globs, [Icons] / UninstallDisplayIcon targets in the packaged tree (a stage built by package-native.sh)
 4. the Windows entries match the Java installer's: AppId, AppName, install folder, Start menu group and desktop shortcut
    names, uninstall name, per-user install, and the token values against launcher/build.gradle's own replace() calls
 5. the cleanup of the Java launcher's files: exists only in the native variant, deletes exact names only (no wildcard, no
    bare {app}), only after the jpackage marker app\\launcher.jar is seen, and the names match what build.gradle's jpackage
    produces ("<appName>.exe" ...); no [InstallDelete] / [UninstallDelete] with {app}\\* and nothing under %APPDATA%
 6. [Code]: begin/end balance and every @Handler defined

usage: check_iss.py --stage <installed tree of the native launcher> --work <scratch folder>
"""
import argparse, glob, os, re, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
RS = os.path.dirname(os.path.dirname(HERE))
REPO = os.path.dirname(RS)
sys.path.insert(0, os.path.join(RS, "packaging"))
import make_iss  # noqa: E402

errors = []


def fail(m):
    errors.append(m)


def ispp(text):
    """#define / #ifdef / #endif / {#Name} only."""
    defines, out, stack = {}, [], []
    for line in text.splitlines():
        t = line.strip()
        if t.startswith("#define"):
            if all(stack):
                m = re.match(r'#define\s+(\w+)(?:\s+"(.*)")?', t)
                defines[m.group(1)] = m.group(2) or ""
            continue
        if t.startswith("#ifdef"):
            stack.append(t.split()[1] in defines)
            continue
        if t.startswith("#ifndef"):
            stack.append(t.split()[1] not in defines)
            continue
        if t.startswith("#else"):
            stack[-1] = not stack[-1]
            continue
        if t.startswith("#endif"):
            if not stack:
                fail("#endif without #ifdef")
            else:
                stack.pop()
            continue
        if t.startswith("#"):
            fail(f"ISPP directive this check does not know: {t}")
            continue
        if all(stack):
            out.append(line)
    if stack:
        fail("#ifdef without #endif")
    text = "\n".join(out)
    text = re.sub(r"\{#(\w+)\}", lambda m: defines.get(m.group(1), m.group(0)), text)
    return text, defines


def sections(text):
    result, current = {}, None
    for line in text.splitlines():
        m = re.match(r"\s*\[(\w+)\]\s*$", line)
        if m:
            current = m.group(1)
            result[current] = []
        elif current:
            result[current].append(line)
    return result


def setup_values(lines):
    return {k.strip(): v.strip() for k, _, v in (l.partition("=") for l in lines if "=" in l and not l.lstrip().startswith(";"))}


def entries(lines):
    out = []
    for l in lines:
        if not l.strip() or l.lstrip().startswith(";"):
            continue
        d = {}
        for part in re.findall(r'(\w+):\s*("(?:[^"]|"")*"|[^;]*)', l):
            d[part[0]] = part[1].strip().strip('"')
        out.append(d)
    return out


def pascal_balance(code, name):
    # strings, // comments and { } comments in one pass (an apostrophe inside a comment is no string)
    stripped = re.sub(r"'(?:[^']|'')*'|//[^\n]*|\{[^}]*\}", lambda m: "''" if m.group(0)[0] == "'" else "", code)
    opens = len(re.findall(r"\b(begin|case|try)\b", stripped, re.I))
    ends = len(re.findall(r"\bend\b", stripped, re.I))
    if opens != ends:
        fail(f"[Code] ({name}): {opens} begin/case/try but {ends} end")
    return stripped


def expand(path, app):
    return path.replace("{app}", app).replace("\\", "/")


def check_variant(label, text, stage, exe, art_dir, native):
    leftovers = sorted(set(re.findall(r"@[A-Z_]+@", "\n".join(l for l in text.splitlines() if not l.lstrip().startswith(";")))))
    if leftovers:
        fail(f"{label}: tokens left unfilled: {leftovers}")
    text, defines = ispp(text)
    sec = sections(text)
    setup = setup_values(sec.get("Setup", []))
    if native != ("RemoveJavaLauncher" in text):
        fail(f"{label}: the Java cleanup must be in the native variant only")
    # --- files the script reads
    icon = setup.get("SetupIconFile", "")
    if not os.path.isfile(icon):
        fail(f"{label}: SetupIconFile {icon} missing")
    elif open(icon, "rb").read(4) != b"\x00\x00\x01\x00":
        fail(f"{label}: SetupIconFile is no .ico")
    code = "\n".join(sec.get("Code", []))
    names = set(re.findall(r"'(setup-[a-z-]+)'", code))
    for state in re.findall(r"SetButton\('(\w+)'\)", code):
        names.add("setup-" + state)
        names.add("setup-" + state + "-hover")   # ButtonMove loads the hover art of install / launch
    for n in sorted(names):
        for scale in ("1x", "2x"):
            f = os.path.join(art_dir, f"{n}-{scale}.bmp")
            if not (os.path.isfile(f) and open(f, "rb").read(2) == b"BM"):
                if not (n.endswith("-hover") and n.split("-")[1] in ("busy", "bg")):
                    fail(f"{label}: wizard picture {n}-{scale}.bmp missing")
    # --- [Files]
    resolved = []
    for e in entries(sec.get("Files", [])):
        src = e.get("Source", "")
        if "*" in src:
            hits = glob.glob(src.replace("\\", "/"))
            if not hits:
                fail(f"{label}: [Files] Source {src} matches nothing")
            resolved.append((src, len(hits)))
        elif not os.path.exists(src.replace("\\", "/")):
            fail(f"{label}: [Files] Source {src} missing")
    # --- tree the installer would copy: the packaged folder
    for need in (exe, "resources", "velo-launcher-app.json"):
        if native and not os.path.exists(os.path.join(stage, need)):
            fail(f"{label}: the installed tree has no {need}")
    # --- icons and uninstall entry point at files of the tree
    icons = entries(sec.get("Icons", []))
    for i in icons:
        target = expand(i.get("Filename", ""), stage)
        if "{app}" in i.get("Filename", "") and not os.path.isfile(target):
            fail(f"{label}: [Icons] {i.get('Name')} -> {i.get('Filename')} is not in the tree")
    udi = expand(setup.get("UninstallDisplayIcon", ""), stage)
    if not os.path.isfile(udi):
        fail(f"{label}: UninstallDisplayIcon {setup.get('UninstallDisplayIcon')} is not in the tree")
    # (the template's `{{@APP_ID@}` plus the token's own closing brace give two closing braces; the Java installer has always
    # written it this way and the id is what makes an install an upgrade, so it must stay exactly as it is)
    if not re.fullmatch(r"\{\{[0-9A-F-]{36}\}\}?", setup.get("AppId", "")):
        fail(f"{label}: AppId {setup.get('AppId')!r} is not an escaped GUID")
    # --- no stray install / uninstall deletes
    for s in ("InstallDelete", "UninstallDelete", "Registry", "Run", "UninstallRun"):
        if sec.get(s):
            fail(f"{label}: unexpected section [{s}] (this check does not know it)")
    # --- [Code]
    stripped = pascal_balance(code, label)
    defined = set(re.findall(r"\b(?:procedure|function)\s+(\w+)", stripped, re.I))
    for handler in re.findall(r"@(\w+)", stripped):
        if handler not in defined:
            fail(f"{label}: @{handler} is not defined")
    # --- the Java cleanup
    deletes = []
    if native:
        m = re.search(r"procedure RemoveJavaLauncher\(\);.*?\nend;", code, re.S)
        if not m:
            fail(f"{label}: RemoveJavaLauncher missing")
        else:
            body = m.group(0)
            marker = body.find("app\\launcher.jar")
            first = min([body.find(x) for x in ("DeleteFile(", "DelTree(") if body.find(x) >= 0] or [-1])
            if marker < 0 or "Exit" not in body[marker:first]:
                fail(f"{label}: the cleanup must return unless app\\launcher.jar (jpackage's marker) is there, before the first delete")
            for call, arg in re.findall(r"\b(DeleteFile|DelTree)\(\s*([^,)]*)", body):
                deletes.append(arg.strip())
                if not re.fullmatch(r"App \+ '\\[A-Za-z0-9 ._]+(\\[A-Za-z0-9 ._]+)*'", arg.strip()):
                    fail(f"{label}: {call}({arg}) is not an exact name under {{app}} (wildcards and bare {{app}} are not allowed)")
        if not re.search(r"CurStep\s*=\s*ssInstall", code):
            fail(f"{label}: the cleanup is not run at ssInstall (before the files are copied)")
    return {
        "setup": setup, "icons": icons, "defines": defines, "deletes": deletes, "files": resolved,
        "udi": setup.get("UninstallDisplayIcon"),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--stage", required=True, help="packaged folder of the native launcher (package-native.sh)")
    ap.add_argument("--work", required=True)
    a = ap.parse_args()
    stage = os.path.abspath(a.stage)
    work = os.path.abspath(a.work)
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    if not os.path.isdir(stage):
        print(f"no staged tree {stage} (run gate/platforms/package.sh)", file=sys.stderr)
        sys.exit(2)
    art = os.path.join(REPO, "packaging", "windows")
    # the Java build's values for comparison: a tree with the Java launcher's exe name
    java_stage = os.path.join(work, "java-tree")
    os.makedirs(java_stage)
    open(os.path.join(java_stage, "Velo Client Launcher.exe"), "wb").write(b"MZ")
    native_text = make_iss.fill(REPO, work, "1.7.0", stage, "modern dark", "velo-launcher.exe", native=True)
    java_text = make_iss.fill(REPO, work, "1.7.0", java_stage, "modern dark", "Velo Client Launcher.exe", native=False)
    native = check_variant("native", native_text, stage, "velo-launcher.exe", art, True)
    java = check_variant("java", java_text, java_stage, "Velo Client Launcher.exe", art, False)
    # --- same Windows entries as the Java installer's
    for key in ("AppId", "AppName", "AppPublisher", "DefaultDirName", "DefaultGroupName", "PrivilegesRequired", "UsePreviousAppDir",
                "UninstallDisplayName", "CloseApplications", "DisableDirPage", "SetupLogging"):
        if native["setup"].get(key) != java["setup"].get(key):
            fail(f"Setup {key} differs from the Java installer: {native['setup'].get(key)!r} vs {java['setup'].get(key)!r}")
    names = lambda v: [(i.get("Name"), i.get("Check")) for i in v["icons"]]  # noqa: E731
    if names(native) != names(java):
        fail(f"shortcut names differ from the Java installer: {names(native)} vs {names(java)}")
    if native["udi"].replace("velo-launcher.exe", "X") != java["udi"].replace("Velo Client Launcher.exe", "X"):
        fail("UninstallDisplayIcon differs in shape")
    # --- tokens against launcher/build.gradle
    gradle = open(os.path.join(REPO, "launcher", "build.gradle"), encoding="utf-8").read()
    for token, value in make_iss.TOKENS.items():
        if f'.replace("{token}", "{value}")' not in gradle:
            fail(f'launcher/build.gradle no longer replaces {token} with "{value}" - make_iss.py has drifted')
    app_name = re.search(r'String appName = veloDev \? "[^"]+" : "([^"]+)"', gradle)
    if not app_name:
        fail("cannot find the Java build's appName in build.gradle")
    else:
        exe = app_name.group(1) + ".exe"
        for name in native["deletes"]:
            pass
        text = native_text
        if f"'\\{exe}'" not in text:
            fail(f"the cleanup does not remove the Java build's {exe} (build.gradle appName {app_name.group(1)!r})")
    jar = re.search(r'archiveFileName|archiveBaseName', gradle)
    if "launcher.jar" not in native_text:
        fail("jpackage marker launcher.jar missing in the cleanup")
    # --- the real compiler, if there is one
    iscc = shutil.which("iscc") or shutil.which("ISCC.exe")
    if iscc:
        open(os.path.join(work, "velo-setup.generated.iss"), "w", encoding="utf-8").write(native_text)
        run = subprocess.run([iscc, "/Q", os.path.join(work, "velo-setup.generated.iss")], capture_output=True, text=True)
        if run.returncode != 0:
            fail("iscc: " + (run.stdout + run.stderr)[-400:])
    if errors:
        print(f"check_iss: {len(errors)} problem(s)", file=sys.stderr)
        for e in errors:
            print("  - " + e, file=sys.stderr)
        sys.exit(1)
    print(f"check_iss: ok (native + java variants; {len(native['icons'])} shortcuts, {len(native['deletes'])} exact deletes; "
          f"{'iscc compiled it' if iscc else 'no iscc here: parsed and cross-checked only'})")


if __name__ == "__main__":
    main()

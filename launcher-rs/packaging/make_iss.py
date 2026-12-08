#!/usr/bin/env python3
"""Fills packaging/windows/velo-setup.iss for the native launcher: the same token substitution as launcher/build.gradle's
buildInnoSetup (the Java build), plus `#define Native` (the part that removes the Java launcher's files on an upgrade).
Used by .github/workflows/package-launcher-native.yml and by gate/platforms/check_iss.py, so what CI compiles is what the
gate checks.

usage: make_iss.py <repo> <out folder> <version> <install folder of the native launcher> [--style "modern dark"]
       [--exe velo-launcher.exe] [--tester] [--java]     (--java: the Java build's values, to compare - no Native part)
writes <out folder>/velo-setup.generated.iss
"""
import re, sys

TOKENS = {  # as launcher/build.gradle: replace("@APP_NAME@", "Velo Client") ... the player-visible ones must not differ
    "@APP_NAME@": "Velo Client",
    "@APP_ID@": "6C1E9B4A-2D7F-4F3B-9A61-7E0C5B8D4A21}",
}
# the Tester is its own app: its own folder, shortcut and uninstall entry, next to the normal one
TESTER_TOKENS = {"@APP_NAME@": "Velo Client Tester", "@APP_ID@": "B3F0A7D2-91C4-4E6B-8D15-52A9C0E7F364}"}


def output_name(version, tester):
    # "-native" is how the tester server tells these from the Java launcher's files
    return f"velo-client-tester-{version}-native-windows-x64-setup" if tester else "Velo-Client-Setup-" + version


def fill(repo, out, version, source, style="modern dark", exe="velo-launcher.exe", native=True, tester=False):
    numeric = ".".join((re.findall(r"\d+", version) + ["0", "0", "0"])[:4])
    iss = open(repo + "/packaging/windows/velo-setup.iss", encoding="utf-8").read()
    values = dict(TESTER_TOKENS if tester else TOKENS)
    values.update({
        "@VERSION@": version, "@NUMERIC_VERSION@": numeric, "@EXE_NAME@": exe, "@OUTPUT_DIR@": out,
        "@OUTPUT_NAME@": output_name(version, tester), "@ICON@": repo + "/Logo.ico", "@IMAGES@": repo + "/packaging/windows",
        "@SOURCE_DIR@": source, "@STYLE@": style,
    })
    for k, v in values.items():
        iss = iss.replace(k, v)
    if native:
        iss = "#define Native\n" + iss
    return iss


def main():
    args = sys.argv[1:]
    java = "--java" in args
    tester = "--tester" in args
    flags = {"--style": "modern dark", "--exe": "Velo Client Launcher.exe" if java else "velo-launcher.exe"}
    rest = []
    i = 0
    while i < len(args):
        if args[i] in flags:
            flags[args[i]] = args[i + 1]
            i += 2
        elif args[i] in ("--java", "--tester"):
            i += 1
        else:
            rest.append(args[i])
            i += 1
    repo, out, version, source = rest
    text = fill(repo, out, version, source, flags["--style"], flags["--exe"], native=not java, tester=tester)
    open(out + "/velo-setup.generated.iss", "w", encoding="utf-8").write(text)


if __name__ == "__main__":
    main()

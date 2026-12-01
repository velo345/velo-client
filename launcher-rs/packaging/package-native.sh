#!/usr/bin/env bash
# Builds the native (Rust) launcher's release files for the platform this runs on, in the layout the Rust updater
# (velo-system/src/app_update.rs) expects:
#
#   velo-client-launcher-<version>-native-<platform>.zip   the installer-free update ("app zip"): the launcher's own files
#                                                          plus velo-launcher-app.json (kind native, platform, javaFeature,
#                                                          files, binary). Unpacked into <root>/launcher-native/<version>/.
#   velo-client-launcher-<version>-<platform>.tar.gz       Linux / macOS first install: the same folder + runtime/ (the game's
#                                                          Java). Windows and the macOS .dmg are made from the same folder by
#                                                          the workflow (Inno Setup / hdiutil), see .github/workflows/package-launcher-native.yml.
#
# usage: launcher-rs/packaging/package-native.sh <version> [--debug] [--out <dir>] [--java-home <jdk>] [--no-runtime]
#   --debug        a debug build instead of --release (to try the packaging itself; nothing shipped may be debug)
#   --java-home    the JDK (25) whose `jlink` makes runtime/ and whose feature number goes into the manifest
#   --no-runtime   skip jlink (the app zip never contains a runtime; only the first-install archive does)
# env: VELO_LAUNCHER_DEV=true builds the "Velo Client Tester" launcher; CARGO=<cargo>; GAMEJARS=<folder of <mc>.jar files>
#      (default: versions/*/build/libs, legacy/build/libs as the Gradle build of the mod produces them).
set -euo pipefail

version=${1:?usage: package-native.sh <version> [--debug] [--out dir] [--java-home jdk] [--no-runtime]}
shift
profile=release; out=""; java_home=${JAVA_HOME:-}; runtime=1
while [ $# -gt 0 ]; do
	case $1 in
		--debug) profile=debug ;;
		--out) out=$2; shift ;;
		--java-home) java_home=$2; shift ;;
		--no-runtime) runtime=0 ;;
		*) echo "unknown option $1" >&2; exit 2 ;;
	esac
	shift
done

here=$(cd "$(dirname "$0")" && pwd)
rs=$(cd "$here/.." && pwd)
repo=$(cd "$rs/.." && pwd)
res=$repo/launcher/src/main/resources/net/veloclient/launcher
out=${out:-$rs/target/native-dist}
cargo=${CARGO:-cargo}
# Windows' Git Bash may have only "python", or a broken "python3" stub
py=python3; "$py" -c 'import sys' >/dev/null 2>&1 || py=python

case "$(uname -s)-$(uname -m)" in
	Linux-x86_64) platform=linux-x64; exe=velo-launcher ;;
	Darwin-arm64) platform=macos-arm64; exe=velo-launcher ;;
	Darwin-x86_64) platform=macos-x64; exe=velo-launcher ;;
	MINGW*|MSYS*|CYGWIN*) platform=windows-x64; exe=velo-launcher.exe ;;
	*) echo "no native build for $(uname -sm)" >&2; exit 2 ;;
esac

# the Java the game runs on: its feature number is checked by the updater against the installed runtime
java_feature=25
if [ -n "$java_home" ] && [ -x "$java_home/bin/java" ]; then
	java_feature=$("$java_home/bin/java" -XshowSettings:properties -version 2>&1 | sed -n 's/.*java.specification.version = //p' | head -1)
fi

flags=(--release); [ "$profile" = debug ] && flags=()
(cd "$rs" && VELO_LAUNCHER_VERSION="$version" CARGO_BUILD_JOBS=${CARGO_BUILD_JOBS:-4} "$cargo" build "${flags[@]}" -p velo-app)
binary=$rs/target/$profile/$exe
[ -f "$binary" ] || { echo "no $binary" >&2; exit 1; }

stage=$out/stage-$platform
rm -rf "$stage"; mkdir -p "$stage/resources" "$out"
cp "$binary" "$stage/$exe"
[ "$exe" = velo-launcher ] && chmod 755 "$stage/$exe"

# resources/: what the launcher reads at run time (gamejars/, modconfig/, the Store art; launcher.css and the fonts are
# inside the binary). Same names as the Java build's bundleGameJars / wing / pet tasks.
cp -r "$res/modconfig" "$stage/resources/modconfig"
for dir in pets store; do [ -d "$res/$dir" ] && cp -r "$res/$dir" "$stage/resources/$dir"; done
if [ -d "$repo/src/client/resources/assets/velo-client/cosmetics/wings" ]; then
	mkdir -p "$stage/resources/wings"
	cp -r "$repo/src/client/resources/assets/velo-client/cosmetics/wings/." "$stage/resources/wings/"
	[ -d "$repo/src/client/resources/assets/velo-client/textures/cosmetics/wings" ] && \
		cp -r "$repo/src/client/resources/assets/velo-client/textures/cosmetics/wings/." "$stage/resources/wings/"
fi
mkdir -p "$stage/resources/gamejars"
if [ -n "${GAMEJARS:-}" ]; then
	cp "$GAMEJARS"/*.jar "$GAMEJARS"/*.vulkan "$GAMEJARS"/build.properties "$stage/resources/gamejars/" 2>/dev/null || true
else
	dev=false; [ "${VELO_LAUNCHER_DEV:-}" = true ] && dev=true
	for dir in "$repo"/versions/*/; do
		v=$(basename "$dir")
		jar=$(ls -t "$dir"build/libs/velo-client-*.jar 2>/dev/null | grep -v -- '-sources' | { if [ $dev = true ]; then grep -- '-dev+'; else grep -v -- '-dev+'; fi; } | head -1 || true)
		[ -n "$jar" ] || { echo "no built velo-client jar for $v (run the Gradle mod builds first)" >&2; exit 1; }
		cp "$jar" "$stage/resources/gamejars/$v.jar"
		"$py" -c 'import sys,zipfile; sys.exit(0 if "velo-vulkan.mixins.json" in zipfile.ZipFile(sys.argv[1]).namelist() else 1)' "$jar" && echo velo > "$stage/resources/gamejars/$v.vulkan"
	done
	legacy=$(ls -t "$repo"/legacy/build/libs/velo-client-*+mc1.8.9.jar 2>/dev/null | head -1 || true)
	[ -n "$legacy" ] && cp "$legacy" "$stage/resources/gamejars/1.8.9.jar"
	echo "builtAt=$(date +%s)000" > "$stage/resources/gamejars/build.properties"
fi

# the manifest: every file listed must exist after unpacking (app_update.rs `check`), the binary is made executable
files=$(cd "$stage" && find . -type f ! -name velo-launcher-app.json | sed 's#^\./##' | LC_ALL=C sort | "$py" -c 'import json,sys; print(json.dumps([l.strip() for l in sys.stdin]))')
"$py" - "$stage/velo-launcher-app.json" "$version" "$platform" "$java_feature" "$exe" "$files" <<'PY'
import json, sys
path, version, platform, java, binary, files = sys.argv[1:]
json.dump({"version": version, "kind": "native", "platform": platform, "javaFeature": int(java), "binary": binary, "files": json.loads(files)},
          open(path, "w"), separators=(",", ":"))
PY

zipname=velo-client-launcher-$version-native-$platform.zip
(cd "$stage" && rm -f "$out/$zipname" && "$py" - "$out/$zipname" <<'PY'
import os, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED, compresslevel=1) as z:
    z.write("velo-launcher-app.json")
    for root, _, names in os.walk("."):
        for n in sorted(names):
            p = os.path.join(root, n)[2:]
            if p != "velo-launcher-app.json":
                z.write(p, p)   # keeps the mode bits: the binary stays executable
PY
)
echo "app zip: $out/$zipname"

# first install (Linux / macOS archive; Windows and the dmg are made from this folder by the workflow): app + runtime
if [ $runtime = 1 ] && [ -n "$java_home" ] && [ -x "$java_home/bin/jlink" ]; then
	install=$out/install-$platform
	rm -rf "$install"; mkdir -p "$install"
	cp -r "$stage/." "$install/"
	# what Minecraft 1.8.9 - 26.x need besides java.base; the Java launcher's jpackage runtime has the same modules
	"$java_home/bin/jlink" --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.net.http,java.prefs,java.sql,java.xml,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.management \
		--strip-debug --no-header-files --no-man-pages --output "$install/runtime"
	tar -C "$install" -czf "$out/velo-client-launcher-$version-$platform.tar.gz" .
	echo "first install: $out/velo-client-launcher-$version-$platform.tar.gz"
fi

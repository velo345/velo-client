#!/usr/bin/env bash
# Builds the native (Rust) launcher's release files for the platform this runs on, in the layout the Rust updater
# (velo-system/src/app_update.rs) expects:
#
#   velo-client-launcher-<version>-native-<platform>.zip   the installer-free update ("app zip"): the launcher's own files
#                                                          plus velo-launcher-app.json (kind native, platform, javaFeature,
#                                                          files, binary). Unpacked into <root>/launcher-native/<version>/.
#   velo-client-launcher-<version>-<platform>.tar.gz       Linux / macOS first install: the same folder + runtime/ inside one top folder
#                                                          velo-client-launcher/ (like the Java build's tarball; the tester flavour says -tester- in every name) (the game's
#                                                          Java). Windows and the macOS .dmg are made from the same folder by
#                                                          the workflow (Inno Setup / hdiutil), see .github/workflows/package-launcher-native.yml.
#
# macOS: the folder is a whole app bundle, `<Velo Client Launcher|Tester>.app/Contents/{Info.plist, MacOS/velo-launcher,
# Resources/{resources/, runtime/, <icon>.icns}}` - Apple only lets code sit in Contents/MacOS, so the data goes to
# Contents/Resources (velo-system app_update::data_dir looks there). The app zip holds that bundle, so an update hop runs
# inside a .app too (Dock icon, plist keys). It is signed here (ad hoc unless VELO_CODESIGN_IDENTITY is set) and verified
# with `codesign --verify --deep --strict`; any failure stops the script.
#
# usage: launcher-rs/packaging/package-native.sh <version> [--debug] [--out <dir>] [--java-home <jdk>] [--no-runtime]
#                                                 [--platform <p> --binary <file>]
#   --debug        a debug build instead of --release (to try the packaging itself; nothing shipped may be debug)
#   --java-home    the JDK (25) whose `jlink` makes runtime/ and whose feature number goes into the manifest
#   --no-runtime   skip jlink (the app zip never contains a runtime; only the first-install archive does)
#   --platform     package for another system than this one (windows-x64, macos-arm64, macos-x64, linux-x64) around
#   --binary       this already built executable - no cargo build. For gate/platforms/package.sh: the Linux PC runs the very
#                  assembly CI runs, with stand-in executables, and check_package.py inspects the result. Signing is skipped
#                  unless this runs on macOS.
# env: VELO_LAUNCHER_DEV=true builds the "Velo Client Tester" launcher; CARGO=<cargo>; GAMEJARS=<folder of <mc>.jar files>
#      (default: versions/*/build/libs, legacy/build/libs as the Gradle build of the mod produces them; a release build
#      bundles only the 0.7 MB 1.8.9 jar - Play downloads each version's jar from the release (velo-system
#      game_jars::ensure), which keeps the update zip ~40 MB instead of ~400; VELO_BUNDLE_GAMEJARS=all bundles every one,
#      e.g. for an offline install; the tester flavour always bundles all: its dev jars exist nowhere else);
#      VELO_CODESIGN_IDENTITY=<Developer ID Application: ...> (macOS; default "-" = ad hoc), VELO_ENTITLEMENTS=<plist>.
set -euo pipefail

version=${1:?usage: package-native.sh <version> [--debug] [--out dir] [--java-home jdk] [--no-runtime]}
shift
profile=release; out=""; java_home=${JAVA_HOME:-}; runtime=1; platform=""; given_binary=""
while [ $# -gt 0 ]; do
	case $1 in
		--debug) profile=debug ;;
		--out) out=$2; shift ;;
		--java-home) java_home=$2; shift ;;
		--no-runtime) runtime=0 ;;
		--platform) platform=$2; shift ;;
		--binary) given_binary=$2; shift ;;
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

[ -n "$platform" ] || case "$(uname -s)-$(uname -m)" in
	Linux-x86_64) platform=linux-x64 ;;
	Darwin-arm64) platform=macos-arm64 ;;
	Darwin-x86_64) platform=macos-x64 ;;
	MINGW*|MSYS*|CYGWIN*) platform=windows-x64 ;;
	*) echo "no native build for $(uname -sm)" >&2; exit 2 ;;
esac
case $platform in
	windows-x64) exe=velo-launcher.exe ;;
	linux-x64|macos-arm64|macos-x64) exe=velo-launcher ;;
	*) echo "unknown platform $platform" >&2; exit 2 ;;
esac
mac=0; case $platform in macos-*) mac=1 ;; esac
# macOS: names like the Java build's jpackage .app (launcher/build.gradle), so a new .app replaces the old one
app_name="Velo Client Launcher"; app_short="Velo Client"; app_id=net.veloclient.launcher; app_icon=Logo.icns
# file names of the zip / archive: the Java build's prefix (launcher/build.gradle filePrefix), tester flavour included
file_prefix=velo-client-launcher; linux_icon=Logo.png
if [ "${VELO_LAUNCHER_DEV:-}" = true ]; then app_name="Velo Client Tester"; app_short="Velo Tester"; app_id=net.veloclient.tester; app_icon=Logo-dev.icns; file_prefix=velo-client-tester; linux_icon=Logo-dev.png; fi

# the Java the game runs on: its feature number is checked by the updater against the installed runtime
java_feature=25
if [ -n "$java_home" ] && [ -x "$java_home/bin/java" ]; then
	java_feature=$("$java_home/bin/java" -XshowSettings:properties -version 2>&1 | sed -n 's/.*java.specification.version = //p' | head -1)
fi

if [ -n "$given_binary" ]; then
	binary=$given_binary
else
	flags=(--release); [ "$profile" = debug ] && flags=()
	(cd "$rs" && VELO_LAUNCHER_VERSION="$version" CARGO_BUILD_JOBS=${CARGO_BUILD_JOBS:-4} "$cargo" build "${flags[@]}" -p velo-app)
	binary=$rs/target/$profile/$exe
fi
[ -f "$binary" ] || { echo "no $binary" >&2; exit 1; }

stage=$out/stage-$platform
rm -rf "$stage"; mkdir -p "$out"
if [ $mac = 1 ]; then
	# nothing but code in Contents/MacOS; resources/ (and later runtime/) in Contents/Resources
	bundle=$stage/$app_name.app
	data=$bundle/Contents/Resources
	binary_rel="$app_name.app/Contents/MacOS/$exe"
	mkdir -p "$bundle/Contents/MacOS" "$data"
	cp "$binary" "$bundle/Contents/MacOS/$exe"
	chmod 755 "$bundle/Contents/MacOS/$exe"
	cp "$repo/$app_icon" "$data/$app_icon"
	# CFBundleVersion / ShortVersionString: one to three integers (1.6.2.2 -> 1.6.2, 1.7.0-rc1 -> 1.7.0), like jpackage's --app-version
	"$py" - "$bundle/Contents/Info.plist" "$version" "$app_name" "$app_short" "$app_id" "$app_icon" "$exe" "$platform" <<'PY'
import plistlib, re, sys
path, version, name, short, ident, icon, exe, platform = sys.argv[1:]
numeric = ".".join((re.findall(r"\d+", version) + ["0"])[:3])
plist = {
    "CFBundleName": short, "CFBundleDisplayName": name, "CFBundleIdentifier": ident, "CFBundleExecutable": exe,
    "CFBundlePackageType": "APPL", "CFBundleInfoDictionaryVersion": "6.0", "CFBundleIconFile": icon,
    "CFBundleVersion": numeric, "CFBundleShortVersionString": numeric, "VeloLauncherVersion": version,
    "LSMinimumSystemVersion": "11.0" if platform == "macos-arm64" else "10.12",  # rustc's own minimum per target
    "NSHighResolutionCapable": True, "NSSupportsAutomaticGraphicsSwitching": True,
    "NSAppleEventsUsageDescription": short + " brings the Minecraft window to the front.",
}
with open(path, "wb") as f:
    plistlib.dump(plist, f)
PY
else
	data=$stage
	binary_rel=$exe
	mkdir -p "$stage"
	cp "$binary" "$stage/$exe"
	[ "$exe" = velo-launcher ] && chmod 755 "$stage/$exe"
	# Linux: the icon the .deb / AppImage / AUR package installs (packaging/package-native-linux.sh), kept in the folder like the Java build's lib/*.png
	[ "$platform" = linux-x64 ] && cp "$repo/$linux_icon" "$stage/$file_prefix.png"
fi
mkdir -p "$data/resources"

# resources/: what the launcher reads at run time (gamejars/, modconfig/, the Store art; launcher.css and the fonts are
# inside the binary). Same names as the Java build's bundleGameJars / wing / pet tasks.
cp -r "$res/modconfig" "$data/resources/modconfig"
for dir in pets store; do [ -d "$res/$dir" ] && cp -r "$res/$dir" "$data/resources/$dir"; done
if [ -d "$repo/src/client/resources/assets/velo-client/cosmetics/wings" ]; then
	mkdir -p "$data/resources/wings"
	cp -r "$repo/src/client/resources/assets/velo-client/cosmetics/wings/." "$data/resources/wings/"
	[ -d "$repo/src/client/resources/assets/velo-client/textures/cosmetics/wings" ] && \
		cp -r "$repo/src/client/resources/assets/velo-client/textures/cosmetics/wings/." "$data/resources/wings/"
fi
# the aura atlas (the auras' sprites and pixel art; the game's own file, like the Java build's bundleAuraAtlas) - without it
# every aura is drawn empty
mkdir -p "$data/resources/aura"
cp "$repo/src/client/resources/assets/velo-client/textures/cosmetics/aura/atlas.png" "$data/resources/aura/atlas.png"
# LiveSwitch's jars (<game version>.jar) are not in this repository: whoever has them points here (the tester CI fetches them)
if [ -n "${VELO_LIVESWITCH_DIR:-}" ]; then
	mkdir -p "$data/resources/liveswitch"
	cp "$VELO_LIVESWITCH_DIR"/*.jar "$data/resources/liveswitch/"
fi
mkdir -p "$data/resources/gamejars"
if [ -n "${GAMEJARS:-}" ]; then
	cp "$GAMEJARS"/*.jar "$GAMEJARS"/*.vulkan "$GAMEJARS"/build.properties "$data/resources/gamejars/" 2>/dev/null || true
else
	dev=false; [ "${VELO_LAUNCHER_DEV:-}" = true ] && dev=true
	all=$dev; [ "${VELO_BUNDLE_GAMEJARS:-}" = all ] && all=true
	for dir in "$repo"/versions/*/; do
		[ $all = true ] || break   # release: no per-version jars in the zip
		v=$(basename "$dir")
		jar=$(ls -t "$dir"build/libs/velo-client-*.jar 2>/dev/null | grep -v -- '-sources' | { if [ $dev = true ]; then grep -- '-dev+'; else grep -v -- '-dev+'; fi; } | head -1 || true)
		[ -n "$jar" ] || { echo "no built velo-client jar for $v (run the Gradle mod builds first)" >&2; exit 1; }
		cp "$jar" "$data/resources/gamejars/$v.jar"
		"$py" -c 'import sys,zipfile; sys.exit(0 if "velo-vulkan.mixins.json" in zipfile.ZipFile(sys.argv[1]).namelist() else 1)' "$jar" && echo velo > "$data/resources/gamejars/$v.vulkan"
	done
	legacy=$(ls -t "$repo"/legacy/build/libs/velo-client-*+mc1.8.9.jar 2>/dev/null | head -1 || true)
	[ -n "$legacy" ] && cp "$legacy" "$data/resources/gamejars/1.8.9.jar"
	echo "builtAt=$(date +%s)000" > "$data/resources/gamejars/build.properties"
fi

# macOS: sign inside out and verify the way Gatekeeper does (`codesign --verify --deep --strict`); a bundle that does not
# verify can show as "damaged" after a download, so any failure here stops the build. Nested code is signed first: the
# runtime's Mach-O files (sealed again as data by the bundle, which Apple allows), then the bundle itself.
# Skipped when this is not a Mac (the Linux gate packages with stand-in executables and inspects the tree instead).
signed=0
sign_bundle() { # <bundle>
	local app=$1 id=${VELO_CODESIGN_IDENTITY:--} opts=() f
	if ! command -v codesign >/dev/null 2>&1; then
		# not a Mac: Linux CI of the gate signs ad hoc with rcodesign (independent implementation of the bundle sealing) when given
		if [ -n "${VELO_RCODESIGN:-}" ]; then "$VELO_RCODESIGN" sign "$app" >/dev/null && signed=1; return 0; fi
		echo "codesign not found - skipping the signature of $app (not a Mac)"; return 0
	fi
	if [ "$id" != "-" ]; then
		opts=(--options runtime --timestamp)
		if [ -n "${VELO_ENTITLEMENTS:-}" ]; then opts+=(--entitlements "$VELO_ENTITLEMENTS"); fi
	fi
	xattr -cr "$app" 2>/dev/null || true   # leftover extended attributes make codesign refuse ("detritus")
	if [ -d "$app/Contents/Resources/runtime" ]; then
		while IFS= read -r -d '' f; do
			if file -b "$f" | grep -q 'Mach-O'; then codesign --force --sign "$id" ${opts[@]+"${opts[@]}"} "$f"; fi
		done < <(find "$app/Contents/Resources/runtime" -type f -print0)
	fi
	codesign --force --sign "$id" ${opts[@]+"${opts[@]}"} "$app"
	codesign --verify --deep --strict --verbose=2 "$app" || { echo "the bundle $app does not verify" >&2; exit 1; }
	signed=1
}
check_package() { "$py" "$here/check_package.py" "$@"; }

check_args=(--platform "$platform" --binary-rel "$binary_rel")
if [ -n "$given_binary" ]; then check_args+=(--stand-in); fi
# velo-system's layout_probe example (gate/platforms/package.sh): the launcher's own lookups must find everything
if [ -n "${VELO_LAYOUT_PROBE:-}" ]; then check_args+=(--probe "$VELO_LAYOUT_PROBE"); fi
check_package "$stage" "${check_args[@]}" --structure-only
if [ $mac = 1 ]; then sign_bundle "$bundle"; fi
if [ $signed = 1 ]; then check_args+=(--sealed); fi

# the manifest: every file listed must exist after unpacking (app_update.rs `check`), the binary is made executable
files=$(cd "$stage" && find . -type f ! -name velo-launcher-app.json | sed 's#^\./##' | LC_ALL=C sort | "$py" -c 'import json,sys; print(json.dumps([l.strip() for l in sys.stdin]))')
"$py" - "$stage/velo-launcher-app.json" "$version" "$platform" "$java_feature" "$binary_rel" "$files" <<'PY'
import json, sys
path, version, platform, java, binary, files = sys.argv[1:]
json.dump({"version": version, "kind": "native", "platform": platform, "javaFeature": int(java), "binary": binary, "files": json.loads(files)},
          open(path, "w"), separators=(",", ":"))
PY
check_package "$stage" "${check_args[@]}"

zipname=$file_prefix-$version-native-$platform.zip
(cd "$stage" && rm -f "$out/$zipname" && "$py" - "$out/$zipname" <<'PY'
import os, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:   # 9: ~1.6 MB smaller than 1 on the binary; plain deflate, the Java NativeHop bridge unzips it too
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
	cp -R "$stage/." "$install/"
	runtime_dir=$install/runtime; [ $mac = 1 ] && runtime_dir=$install/$app_name.app/Contents/Resources/runtime
	# every module of the JDK, as the Java launcher's runtime had: mods and Minecraft need more than they say
	# (a trimmed list left out java.compiler for mixins and jdk.naming.dns for servers' SRV addresses)
	modules=$("$java_home/bin/java" --list-modules | tr -d '\r' | sed 's/@.*//' | grep -v '^javafx' | paste -sd, -)
	"$java_home/bin/jlink" --add-modules "$modules" \
		--strip-debug --no-header-files --no-man-pages --output "$runtime_dir"
	signed=0
	if [ $mac = 1 ]; then sign_bundle "$install/$app_name.app"; fi
	sealed_args=(); if [ $signed = 1 ]; then sealed_args=(--sealed); fi
	check_package "$install" "${check_args[@]}" --runtime ${sealed_args[@]+"${sealed_args[@]}"}
	# one top folder named like the Java build's (velo-client-launcher/): what packaging/aur and tools/release/update_aur.sh expect
	"$py" - "$install" "$out/$file_prefix-$version-$platform.tar.gz" "$file_prefix" <<'PY'
import sys, tarfile
folder, out, top = sys.argv[1:]
with tarfile.open(out, "w:gz") as t:
    t.add(folder, arcname=top)
PY
	echo "first install: $out/$file_prefix-$version-$platform.tar.gz"
fi

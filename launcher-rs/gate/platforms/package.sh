#!/usr/bin/env bash
# Packaging gate for Windows and macOS, run on this Linux PC: the very assembly CI runs (packaging/package-native.sh) with
# stand-in executables (real Mach-O / PE files from Zig's linker, so the magic and CPU checks run for real), then:
#   1. packaging/check_package.py on every stage and install folder (bundle rules of Apple's TN2206, manifest = tree,
#      and the launcher's own lookups through velo-system's `layout_probe` example)
#   2. negative cases: a bundle with a stray file in Contents/MacOS, a missing plist key, a symlink out of the bundle,
#      data beside the binary (the old layout) ... must each be refused
#   3. the macOS app zip through the real updater (`native_zip_check` pretending to be a Mac): it is accepted, the unpacked
#      hop folder passes check_package.py again (modes and layout survive the zip), and the probe finds data and Java
#   4. the Windows installer script (gate/platforms/check_iss.py)
#   gate/platforms/package.sh            all
#   gate/platforms/package.sh clean      deletes the scratch folder
# Scratch: ~/.cache/velo-rs-gate/platforms2/package (needs ~0.5 GB for four jlink runtimes). No Gradle, no git, no window.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
rs=$(cd "$here/../.." && pwd)
repo=$(cd "$rs/.." && pwd)
P=${VELO_PLATFORMS_CACHE:-$HOME/.cache/velo-rs-gate/platforms2}
W=$P/package
export PATH=$HOME/.cargo/bin:$PATH CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
if [ "${1:-}" = clean ]; then rm -rf "$W"; echo "removed $W"; exit 0; fi

jdk=${JAVA_HOME_25:-/usr/lib/jvm/java-25-amazon-corretto}
gamejars=${GAMEJARS:-$HOME/.cache/velo-rs-gate/system/ref-1.6.2.2/gamejars}
[ -d "$gamejars" ] || { echo "no game jars at $gamejars (set GAMEJARS)" >&2; exit 2; }
rm -rf "$W"; mkdir -p "$W/standins"
fails=0
ok() { echo "ok   $*"; }
bad() { echo "FAIL $*"; fails=$((fails + 1)); }

# stand-in executables: real files of the right kind and CPU
zig=$P/zigpkg/ziglang/zig
if [ ! -x "$zig" ]; then python3 -m pip install -q --target "$P/zigpkg" ziglang; fi
printf 'int main(void){return 0;}\n' > "$W/standins/s.c"
"$zig" cc -target aarch64-macos "$W/standins/s.c" -o "$W/standins/macos-arm64"
"$zig" cc -target x86_64-macos "$W/standins/s.c" -o "$W/standins/macos-x64"
"$zig" cc -target x86_64-windows-gnu "$W/standins/s.c" -o "$W/standins/windows-x64"
"$zig" cc -target x86_64-linux-gnu "$W/standins/s.c" -o "$W/standins/linux-x64"

# an independent bundle signer (pinned Rust release of rcodesign, sha256 checked): signs the stand-in bundles ad hoc, so the
# sealing, the zip round trip and check_package.py's seal check run for real. Without network the gate runs unsigned.
rc_tar=apple-codesign-0.29.0-x86_64-unknown-linux-musl.tar.gz
rc_sha=dbe85cedd8ee4217b64e9a0e4c2aef92ab8bcaaa41f20bde99781ff02e600002
rcodesign=$(ls "$P"/rcodesign-dl/x/*/rcodesign 2>/dev/null | head -1 || true)
if [ -z "$rcodesign" ]; then
	mkdir -p "$P/rcodesign-dl/x"
	(cd "$P/rcodesign-dl" && { gh release download apple-codesign/0.29.0 -R indygreg/apple-platform-rs -p "$rc_tar" --clobber 2>/dev/null \
		|| curl -sfLO "https://github.com/indygreg/apple-platform-rs/releases/download/apple-codesign%2F0.29.0/$rc_tar"; } \
		&& echo "$rc_sha  $rc_tar" | sha256sum -c --quiet - && tar xzf "$rc_tar" -C x) || echo "(rcodesign not available: the bundles stay unsigned in this run)"
	rcodesign=$(ls "$P"/rcodesign-dl/x/*/rcodesign 2>/dev/null | head -1 || true)
fi
sealed=(); if [ -n "$rcodesign" ]; then sealed=(--sealed); export VELO_RCODESIGN=$rcodesign; fi

(cd "$rs" && cargo build -q -p velo-system --examples)
probe=$rs/target/debug/examples/layout_probe
zipcheck=$rs/target/debug/examples/native_zip_check

pack() { # <platform> <version> [extra args...]; env passes through
	local p=$1 v=$2; shift 2
	VELO_LAYOUT_PROBE=$probe GAMEJARS=$gamejars "$rs/packaging/package-native.sh" "$v" --platform "$p" --binary "$W/standins/$p" \
		--out "$W/out" --java-home "$jdk" "$@" >> "$W/pack.log" 2>&1
}

echo "== packaging with stand-ins"
for p in macos-arm64 macos-x64; do
	if pack $p 1.7.0 ; then ok "package $p (stage + first install, runtime in the bundle)"; else bad "package $p (see $W/pack.log)"; tail -15 "$W/pack.log"; fi
done
if VELO_LAUNCHER_DEV=true pack macos-arm64 1.7.0.3 --no-runtime; then ok "package macos-arm64 tester flavour"; else bad "tester flavour"; tail -8 "$W/pack.log"; fi
if pack windows-x64 1.7.0; then ok "package windows-x64"; else bad "package windows-x64"; tail -8 "$W/pack.log"; fi
if pack linux-x64 1.7.0; then ok "package linux-x64 (unchanged layout)"; else bad "package linux-x64"; tail -8 "$W/pack.log"; fi

echo "== the macOS tester bundle"
# (the stage folder of the last macos-arm64 run is the tester one; the check ran inside package-native.sh already)
test -d "$W/out/stage-macos-arm64/Velo Client Tester.app/Contents" && ok "tester bundle named like the Java build's" || bad "tester bundle name"

echo "== negative cases: each broken bundle must be refused"
good=$W/out/install-macos-x64
mkdir -p "$W/neg"
neg() { # <name> <how to break, a shell snippet run in the copy's Contents dir>
	local name=$1 how=$2 copy=$W/neg/$1
	rm -rf "$copy"; cp -R "$good" "$copy"
	(cd "$copy/Velo Client Launcher.app/Contents" && eval "$how")
	if python3 "$rs/packaging/check_package.py" "$copy" --platform macos-x64 --binary-rel "Velo Client Launcher.app/Contents/MacOS/velo-launcher" \
		--stand-in --runtime --probe "$probe" ${sealed[@]+"${sealed[@]}"} >/dev/null 2>"$copy.err"; then
		bad "negative '$name' was accepted"
	else
		ok "negative '$name' refused: $(sed -n '2p' "$copy.err" | sed 's/^ *- //')"
	fi
}
neg stray-data-in-MacOS 'echo x > MacOS/velo-launcher-app.json'
neg old-layout-runtime-in-MacOS 'mv Resources/runtime MacOS/runtime'
neg old-layout-resources-in-MacOS 'mv Resources/resources MacOS/resources'
neg missing-icon 'rm Resources/Logo.icns'
neg plist-without-retina 'python3 -c "
import plistlib; p=plistlib.load(open(\"Info.plist\",\"rb\")); del p[\"NSHighResolutionCapable\"]; plistlib.dump(p, open(\"Info.plist\",\"wb\"))"'
neg plist-version-not-numeric 'python3 -c "
import plistlib; p=plistlib.load(open(\"Info.plist\",\"rb\")); p[\"CFBundleVersion\"]=\"1.7.0-rc1\"; plistlib.dump(p, open(\"Info.plist\",\"wb\"))"'
neg symlink-out-of-bundle 'ln -s /etc/hosts Resources/resources/hosts'
neg stray-file-in-bundle-root 'echo x > ../README'
neg extra-contents-folder 'mkdir runtime'
neg executable-not-macho 'printf "#!/bin/sh\n" > MacOS/velo-launcher'
neg ds-store 'touch Resources/.DS_Store'
if [ -n "$rcodesign" ]; then
	neg sealed-file-changed-after-signing 'echo tampered >> Resources/resources/gamejars/build.properties'
	neg file-added-after-signing 'echo x > Resources/resources/added.txt'
fi

echo "== the macOS app zip through the real updater (pretending to be a Mac)"
for p in macos-arm64 macos-x64; do
	home=$W/home-$p; rm -rf "$home"; mkdir -p "$home"
	zipfile=$(ls "$W/out/velo-client-launcher-1.7.0-native-$p.zip")
	out=$(HOME="$home" "$zipcheck" "$zipfile" 1.7.0 "$jdk" "$p" 2>&1) && accepted=1 || accepted=0
	if [ $accepted = 1 ] && echo "$out" | grep -q "accepted; staged: true"; then ok "$p app zip accepted and staged"; else bad "$p app zip: $out"; continue; fi
	hop=$home/.velo-client/launcher-native/1.7.0
	if python3 "$rs/packaging/check_package.py" "$hop" --platform "$p" --binary-rel "Velo Client Launcher.app/Contents/MacOS/velo-launcher" --stand-in --probe "$probe" ${sealed[@]+"${sealed[@]}"}; then
		ok "$p unpacked hop bundle passes check_package (layout and modes survive the zip)"
	else bad "$p unpacked hop bundle"; fi
	# the hop runs inside a .app, its Java is the installed bundle's
	json=$("$probe" "$p" "$hop/Velo Client Launcher.app/Contents/MacOS/velo-launcher" "/Applications/Velo Client Launcher.app/Contents/MacOS/velo-launcher")
	if echo "$json" | python3 -c "
import json,sys; j=json.load(sys.stdin)
assert j['resources'].endswith('Velo Client Launcher.app/Contents/Resources/resources'), j
assert j['java_home']=='/Applications/Velo Client Launcher.app/Contents/Resources/runtime', j
assert j['packaged'] is True, j"; then ok "$p hop: own resources, installed bundle's runtime"; else bad "$p hop probe: $json"; fi
done

echo "== the Windows installer script"
python3 "$here/check_iss.py" --stage "$W/out/install-windows-x64" --work "$W/iss" && ok "installer script" || bad "installer script"

rm -rf "$W/home-"* "$W/neg"
echo; [ $fails = 0 ] && echo "package gate: all ok (scratch $W; \`$0 clean\` removes it)" || { echo "package gate: $fails FAILED"; exit 1; }

#!/bin/bash
# The velo-app gate: the Rust launcher draws the same pages without a window (no display, no network, throwaway home)
# and its node boxes are compared with the Java launcher 1.6.2.2's.
# usage: gate/app/run.sh [--rust-only] [steps, comma separated]   -> ~/.cache/velo-rs-gate/app/{java,rust}
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_WORK:-$HOME/.cache/velo-rs-gate/app}
rust_only=0
[ "${1:-}" = "--rust-only" ] && { rust_only=1; shift; }
steps=${1:-01-home,01a-library,03-settings}
if [ $rust_only = 0 ]; then "$here/ref.sh" "$steps" >/dev/null || exit 1; fi
(cd "$here/../.." && CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0 "$here/../lib/cargo-fast" build -q -p velo-app 2>"$work/build.log") || { grep -E "^error" -A8 "$work/build.log" | head -40; exit 1; }
bin=$here/../../target/debug/velo-launcher
"$here/fixtures.py" "$work/home-rust" || exit 1
[ -n "${VELO_GATE_SEED:-}" ] && cp -r "$VELO_GATE_SEED/." "$work/home-rust/"
# what the Java launcher carries inside its jar (gamejars/, modconfig/), for the profiles in the fixtures
if [ ! -d "$work/resources/gamejars" ]; then
	mkdir -p "$work/unpack" "$work/resources"
	unzip -qo "${VELO_GATE_APP:-$HOME/.velo-client-dev/launcher-app/1.6.2.2}/launcher.jar" 'net/veloclient/launcher/modconfig/*' 'net/veloclient/launcher/gamejars/1.21.11.jar' \
		'net/veloclient/launcher/gamejars/1.21.4.jar' 'net/veloclient/launcher/gamejars/26.2.jar' 'net/veloclient/launcher/gamejars/1.8.9.jar' 'net/veloclient/launcher/gamejars/*.vulkan' 2>/dev/null -d "$work/unpack"
	cp -r "$work/unpack/net/veloclient/launcher/." "$work/resources/"
	rm -rf "$work/unpack"
fi
rm -rf "$work/rust"; mkdir -p "$work/rust" "$work/runtime"
# the bundled Store art (wings, pets, cloaks)
if [ ! -d "$work/resources/wings" ]; then
	mkdir -p "$work/unpack" "$work/resources"
	unzip -qo "${VELO_GATE_APP:-$HOME/.velo-client-dev/launcher-app/1.6.2.2}/launcher.jar" 'net/veloclient/launcher/wings/*' 'net/veloclient/launcher/pets/*' 'net/veloclient/launcher/store/*' -d "$work/unpack"
	cp -r "$work/unpack/net/veloclient/launcher/." "$work/resources/"
	rm -rf "$work/unpack"
fi
# env -i: nothing of the real session (display, D-Bus, accounts) reaches the launcher
env -i HOME="$work/home-rust" PATH=/usr/bin:/bin LANG="${LANG:-C.UTF-8}" XDG_RUNTIME_DIR="$work/runtime" JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto \
	unshare -rn timeout 200 "$bin" "-Dvelo.gateTour=$work/rust" "-Dvelo.gateSteps=$steps" ${VELO_GATE_SCRIPT:+-Dvelo.gateScript=$VELO_GATE_SCRIPT} "-Dvelo.launcherTour=$work/rust" "-Dvelo.gateVersion=$(basename "${VELO_GATE_APP:-$HOME/.velo-client-dev/launcher-app/1.6.2.2}")" -Dvelo.dev=true "-Dvelo.resources=$work/resources" ${VELO_GATE_FLAGS:-} > "$work/rust.log" 2>&1
code=$?
[ $code = 0 ] || { echo "rust launcher ended with $code"; tail -20 "$work/rust.log"; exit 1; }
"$here/compare.py" "$work/java" "$work/rust"

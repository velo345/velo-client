#!/usr/bin/env bash
# Wings render gate: the real Wings3D on the real player viewer against velo-ui, every pair.
# usage: gate/ui/wings3d.sh [--rust-only]   (needs a skin from gate/ui/skin3d.sh)
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui/wings
skin=$HOME/.cache/velo-rs-gate/ui/skin3d/java/in/skin.png
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
[ -f "$skin" ] || { echo "run gate/ui/skin3d.sh first (it writes the test skin)"; exit 1; }
if [ "${1:-}" != "--rust-only" ] || [ ! -d "$work/java" ]; then
	"$here/wingres.py" "$APP/launcher.jar" || exit 1
	{ cat "$work/ids.txt"; echo "neon 121"; echo "neon 362"; echo "gold 1"; } > "$work/list.txt"
	VELO_GATE_HOME=$work/home "$here/kwin-java.sh" "$here/DumpWings3D.java" "$work/list.txt" "$skin" "$work/java" || exit 1
fi
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q -p velo-ui --example wings3d_gate 2>/dev/null) || exit 1
rm -rf "$work/rust"
"$here/../../target/debug/examples/wings3d_gate" "$work" "$work/list.txt" "$skin" "$work/rust" > "$work/rust.log" || exit 1
"$here/rawdiff.py" "$work/java" "$work/rust"

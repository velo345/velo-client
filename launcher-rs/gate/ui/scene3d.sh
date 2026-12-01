#!/usr/bin/env bash
# The 3D engine gate: the real JavaFX 3D (ES2 in a virtual KWin) against velo-ui's software rasterizer, scene by scene.
# usage: gate/ui/scene3d.sh [--rust-only]   -> numbers per scene (pixdiff), diff pictures in ~/.cache/velo-rs-gate/ui/p3d/diff
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui/p3d
mkdir -p "$work"
"$here/gen_scene3d.py" >/dev/null || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q -p velo-ui --example scene3d_gate --example pixdiff 2>/dev/null) || exit 1
if [ "${1:-}" != "--rust-only" ] || [ ! -d "$work/java" ]; then
	rm -rf "$work/java"
	"$here/kwin-java.sh" "$here/Dump3D.java" "$here/corpus/scene3d.json" "$work/java" || exit 1
fi
rm -rf "$work/rust"
"$here/../../target/debug/examples/scene3d_gate" "$here/corpus/scene3d.json" "$work/rust" > "$work/rust.log" || exit 1
"$here/rawdiff.py" "$work/java" "$work/rust"
"$here/../../target/debug/examples/pixdiff" "$work/java" "$work/rust" "$work/diff" > "$work/pixdiff.log"

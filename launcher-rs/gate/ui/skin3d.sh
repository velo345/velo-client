#!/usr/bin/env bash
# The 3D player gate: PlayerSkin3DView in a virtual KWin against velo-ui's skin3d, on the same synthetic skins.
# usage: gate/ui/skin3d.sh [--rust-only] [--release]
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui/skin3d
mkdir -p "$work"
profile=debug; flag=
for a in "$@"; do [ "$a" = --release ] && { profile=release; flag=--release; }; done
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q $flag -p velo-ui --example skin3d_gate 2>/dev/null) || exit 1
if [ "${1:-}" != "--rust-only" ] || [ ! -d "$work/java" ]; then
	rm -rf "$work/java"
	"$here/kwin-java.sh" "$here/DumpSkin3D.java" "$work/java" || exit 1
fi
rm -rf "$work/rust"
"$here/../../target/$profile/examples/skin3d_gate" "$work/java" "$work/rust" | tee "$work/rust.log" || exit 1
"$here/rawdiff.py" "$work/java" "$work/rust"

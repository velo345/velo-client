#!/usr/bin/env bash
# PixelScenes: all eight scenes, all layers, Java and Rust byte for byte (pure code, no window).
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_UI_WORK:-$HOME/.cache/velo-rs-gate/ui}
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
JH=/usr/lib/jvm/java-25-amazon-corretto
mkdir -p "$work/classes" "$work/home"
$JH/bin/javac -d "$work/classes" -cp "$APP/launcher.jar" "$here/DumpPixels.java" || exit 1
$JH/bin/java -Duser.home="$work/home" -cp "$work/classes:$APP/launcher.jar" DumpPixels "$work/pixels-java.bin" || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-ui --example pixels -- "$work/pixels-rust.bin") || exit 1
ls -l "$work"/pixels-*.bin | awk '{print $5, $9}'
if cmp "$work/pixels-java.bin" "$work/pixels-rust.bin"; then echo "pixel scenes: identical"; else
	cmp -l "$work/pixels-java.bin" "$work/pixels-rust.bin" | wc -l; exit 1; fi

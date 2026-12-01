#!/usr/bin/env bash
# The real window loop inside a virtual KWin: runs `examples/tour --window`, which screenshots itself, counts idle
# frames and exits.   usage: gate/ui/window.sh [out dir]
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$HOME/.cache/velo-rs-gate/ui/window}
mkdir -p "$out"; rm -f "$out"/smoke.txt "$out"/window.png
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q -p velo-ui --example tour 2>/dev/null) || exit 1
inner=$out/inner.sh
{
	echo '#!/bin/bash'
	[ -n "${VELO_UI_WHY:-}" ] && echo 'export VELO_UI_WHY=1'
	printf 'VELO_UI_SMOKE=%q VELO_UI_HEADLESS=1 timeout 60 %q --window > %q 2>&1\n' "$out" "$here/../../target/debug/examples/tour" "$out/run.log"
} > "$inner"
chmod +x "$inner"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$out/kwin.log" 2>&1
~/.cache/velo-bench/bench/cleanup.sh
cat "$out/smoke.txt" 2>/dev/null || { echo "no report"; tail -20 "$out/run.log"; exit 1; }

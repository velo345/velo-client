#!/usr/bin/env bash
# The graphics fallbacks of the first window (velo-ui app.rs `first_window`), forced on this Linux PC inside a virtual KWin
# (no window on the real screen; flock + cleanup as in AGENTS.md):
#   A. VELO_UI_GL_TIERS=1   the 3.3 core try is skipped -> the driver's default OpenGL context must carry the launcher through
#                           the whole windowed smoke run (every page), and say so ("graphics fallback in use")
#      VELO_UI_FORCE_OPAQUE=1  every window opens without alpha (the fallback of a pixel format that is not see-through)
#   B. VELO_UI_GL_TIERS=3   every context try is skipped -> "No OpenGL context could be opened. Tried: ..." and exit code 1
#                           (on Windows / macOS the message box shows that text)
# usage: gate/platforms/gl_fallback.sh   -> ~/.cache/velo-rs-gate/platforms2/gl/{run-a.log,run-b.log,smoke/}
set -u
here=$(cd "$(dirname "$0")" && pwd)
rs=$(cd "$here/../.." && pwd)
P=${VELO_PLATFORMS_CACHE:-$HOME/.cache/velo-rs-gate/platforms2}
work=$P/gl
home=$HOME/.cache/velo-rs-gate/app-platforms-gl/home   # fixtures.py only accepts a home under velo-rs-gate/app*
res=$HOME/.cache/velo-rs-gate/app-c/resources   # read only; the windowed smoke run of gate/app uses the same
export CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
rm -rf "$work" "$home"; mkdir -p "$work/runtime" "$work/smoke"
[ -d "$res" ] || { mkdir -p "$work/resources/gamejars" "$work/resources/modconfig"; res=$work/resources; }
(cd "$rs" && "$here/../lib/cargo-fast" build -q -p velo-app 2>"$work/build.log") || { grep -E "^error" -A8 "$work/build.log" | head -30; exit 1; }
bin=$rs/target/debug/velo-launcher
"$rs/gate/app/fixtures.py" "$home" && "$rs/gate/app/smoke-seed.py" "$home" || exit 1
inner=$work/inner.sh
cat > "$inner" <<INNER
#!/bin/bash
base="env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto RUST_BACKTRACE=1 VELO_3D_ASYNC=1"
\$base VELO_UI_GL_TIERS=1 VELO_UI_FORCE_OPAQUE=1 unshare -rn timeout 240 $bin -Dvelo.dev=true -Dvelo.smoke=$work/smoke -Dvelo.resources=$res > $work/run-a.log 2>&1
echo \$? > $work/exit-a
\$base VELO_UI_GL_TIERS=3 unshare -rn timeout 60 $bin -Dvelo.dev=true -Dvelo.resources=$res > $work/run-b.log 2>&1
echo \$? > $work/exit-b
INNER
chmod +x "$inner"
trap '~/.cache/velo-bench/bench/cleanup.sh' EXIT
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- \
	kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$work/kwin.log" 2>&1
fail=0
ok() { echo "ok   $*"; }
bad() { echo "FAIL $*"; fail=1; }
report=$(cat "$work/smoke/smoke.txt" 2>/dev/null || echo "no report")
case "$report" in OK*) ok "A: windowed smoke run on the default-version context: $report" ;; *) bad "A: $report"; tail -8 "$work/run-a.log" ;; esac
grep -q "graphics fallback in use: OpenGL (the driver's default version)" "$work/run-a.log" && ok "A: the fallback was taken and noted" || bad "A: no fallback note"
grep -q "panicked at" "$work/run-a.log" && bad "A: a panic" || ok "A: no panic"
[ "$(cat "$work/exit-b" 2>/dev/null)" = 1 ] && ok "B: exit code 1 when no context opens" || bad "B: exit code $(cat "$work/exit-b" 2>/dev/null)"
grep -q "No OpenGL context could be opened. Tried: " "$work/run-b.log" || grep -rq "No OpenGL context could be opened" "$home/.velo-client-dev/logs" 2>/dev/null && ok "B: the message names every try" || { bad "B: no message"; tail -5 "$work/run-b.log"; }
rm -rf "$home" "$HOME/.cache/velo-rs-gate/app-platforms-gl"
[ $fail = 0 ] && echo "gl fallback gate: all ok" || { echo "gl fallback gate: FAILED"; exit 1; }

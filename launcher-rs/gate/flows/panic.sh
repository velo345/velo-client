#!/bin/bash
# A panic on the UI thread must not end the launcher (JavaFX keeps running when a handler throws): the real window loop in a
# virtual KWin (no window on the owner's screen), `-Dvelo.forcePanic=4000` panics 4 s after the start, the smoke run visits
# every page afterwards. Pass: the panic is logged and caught, the "Something went wrong" card is offered, every page still
# comes up and the program ends normally.
# usage: gate/flows/panic.sh        -> ~/.cache/velo-rs-gate/app-flows/panic/{run.log,smoke.txt}
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/app-flows/panic
home=$work/home
export CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
rm -rf "$work"; mkdir -p "$work/out" "$work/runtime"
(cd "$here/../.." && "$here/../lib/cargo-fast" build -q -p velo-app 2>"$work/build.log") || { grep -E "^error" -A8 "$work/build.log" | head -30; exit 1; }
bin=$here/../../target/debug/velo-launcher
"$here/../app/fixtures.py" "$home" && "$here/../app/smoke-seed.py" "$home" || exit 1
inner=$work/inner.sh
cat > "$inner" <<INNER
#!/bin/bash
exec env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY \\
	JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto RUST_BACKTRACE=1 VELO_3D_ASYNC=1 \\
	unshare -rn timeout 240 $bin -Dvelo.dev=true -Dvelo.smoke=$work/out -Dvelo.forcePanic=4000 -Dvelo.resources=$HOME/.cache/velo-rs-gate/app-c/resources > $work/run.log 2>&1
INNER
chmod +x "$inner"
trap '~/.cache/velo-bench/bench/cleanup.sh' EXIT
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- \
	kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$work/kwin.log" 2>&1
fail=0
result=$(cat "$work/out/smoke.txt" 2>/dev/null || echo "no report")
case "$result" in OK*) echo "pages after the panic: $result";; *) echo "smoke did not finish: $result"; fail=1;; esac
grep -q "forced panic on the UI thread" "$work/run.log" && echo "panic reached the log" || { echo "panic never happened"; fail=1; }
grep -q "a panic in .* was caught; the launcher keeps running" "$work/run.log" && grep -m1 "was caught" "$work/run.log" || { echo "no 'caught' line"; fail=1; }
grep -q "Launcher panic at" "$work/run.log" && echo "panic reported (card offered)" || { echo "not reported"; fail=1; }
[ $fail = 0 ] && echo "PANIC GUARD OK" || { echo "PANIC GUARD FAILED"; tail -20 "$work/run.log"; }
exit $fail

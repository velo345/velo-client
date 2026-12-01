#!/bin/bash
# The whole launcher in its real window loop inside a virtual KWin (no window on the owner's screen): starts in a
# throwaway home without network, visits every page (`-Dvelo.smoke`, velo-app/src/gate_c.rs), exits. Fails on a bad
# exit code, a panic, a page that didn't come up, or an ERROR / exception line in the launcher's own log.
# usage: gate/app/smoke.sh        -> ~/.cache/velo-rs-gate/app-c/smoke/{NN-page.png,smoke.txt,run.log}
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_WORK:-$HOME/.cache/velo-rs-gate/app-c}
out=$work/smoke
home=$work/home-smoke
case "$home" in *".cache/velo-rs-gate/app"*) ;; *) echo "only inside the gate folder"; exit 2;; esac
export CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0
(cd "$here/../.." && ~/.cargo/bin/cargo build -q -p velo-app 2>"$work/build.log") || { grep -E "^error" -A8 "$work/build.log" | head -40; exit 1; }
bin=$here/../../target/debug/velo-launcher
rm -rf "$out"; mkdir -p "$out" "$work/runtime"
"$here/fixtures.py" "$home" || exit 1
inner=$work/smoke-inner.sh
cat > "$inner" <<INNER
#!/bin/bash
# only the nested Wayland session is passed in; no network (unshare -rn), nothing of the real account or session
exec env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY \\
	JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto RUST_BACKTRACE=1 \\
	unshare -rn timeout 240 $bin -Dvelo.dev=true -Dvelo.smoke=$out -Dvelo.resources=$work/resources \${SMOKE_FLAGS:-} > $out/run.log 2>&1
INNER
chmod +x "$inner"
trap '~/.cache/velo-bench/bench/cleanup.sh' EXIT
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$work/smoke-kwin.log" 2>&1
fail=0
result=$(cat "$out/smoke.txt" 2>/dev/null || echo "no report")
echo "$result"
case "$result" in OK*) ;; *) fail=1;; esac
if grep -q "panicked at" "$out/run.log"; then echo "PANIC:"; grep -m3 -A4 "panicked at" "$out/run.log"; fail=1; fi
log=$(ls "$home"/.velo-client-dev/logs/launcher.log 2>/dev/null)
if [ -n "$log" ]; then
	bad=$(grep -E "ERROR|SEVERE|Exception|panicked|failed to start" "$log" | head -10)
	[ -n "$bad" ] && { echo "launcher.log:"; echo "$bad"; fail=1; }
fi
n=$(ls "$out"/*.png 2>/dev/null | wc -l)
echo "$n pictures in $out"
[ $fail = 0 ] && echo "SMOKE OK" || { echo "SMOKE FAILED (tail of run.log)"; tail -15 "$out/run.log"; }
exit $fail

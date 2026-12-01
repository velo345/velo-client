#!/bin/bash
# Window close, single instance and SIGTERM, in one virtual KWin with the release build and a throwaway home.
#   1. A starts; B starts 6 s later: B must end at once with exit code 0 and A keeps running (and is asked to show itself)
#   2. the window of A is closed like the close button does: A must end with exit code 0, no process left over
#   3. C starts, SIGTERM: ends, nothing left over
# usage: gate/perf/instances.sh   -> ~/.cache/velo-rs-gate/perf/instances/{result.txt,*.log,perf.log}
set -u
here=$(cd "$(dirname "$0")" && pwd)
out=$HOME/.cache/velo-rs-gate/perf/instances
home=$HOME/.cache/velo-rs-gate/app-perf/home-instances
bin=$here/../../target/release/velo-launcher
res=$HOME/.cache/velo-rs-gate/app/resources
rm -rf "$out"; mkdir -p "$out" "$HOME/.cache/velo-rs-gate/perf/runtime"
"$here/../app/fixtures.py" "$home" >/dev/null && "$here/../app/smoke-seed.py" "$home"
inner=$out/inner.sh
cat > "$inner" <<INNER
#!/bin/bash
xwininfo -root >/dev/null 2>&1; sleep 1
run() { env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY DISPLAY=\$DISPLAY JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto RUST_BACKTRACE=1 unshare -rn "\$@"; }
now() { date +%s%3N; }
# 1. two instances
VELO_PERF=$out/perf-a.log run $bin -Dvelo.dev=true -Dvelo.resources=$res -Dvelo.perfTag=instA > $out/a.log 2>&1 &
pidA=\$!
sleep 6
t=\$(now); run $bin -Dvelo.dev=true -Dvelo.resources=$res -Dvelo.perfTag=instB > $out/b.log 2>&1; echo "B exit code \$? after \$((\$(now)-t)) ms" >> $out/result.txt
echo "A still running after B: \$(pgrep -f -- -Dvelo.perfTag=instA | head -1 | wc -l)" >> $out/result.txt
sleep 1
# 2. the close button
python3 $here/close_window.py Velo >> $out/result.txt 2>&1
t=\$(now)
for i in \$(seq 1 100); do pgrep -f -- -Dvelo.perfTag=instA >/dev/null || break; sleep 0.1; done
echo "A gone \$((\$(now)-t)) ms after the close request; still there: \$(pgrep -fc -- -Dvelo.perfTag=instA)" >> $out/result.txt
wait \$pidA; echo "A exit code \$?" >> $out/result.txt
# 3. SIGTERM
run $bin -Dvelo.dev=true -Dvelo.resources=$res -Dvelo.perfTag=instC > $out/c.log 2>&1 &
pidC=\$!
sleep 5
pkill -TERM -f -- -Dvelo.perfTag=instC
t=\$(now)
for i in \$(seq 1 100); do pgrep -f -- -Dvelo.perfTag=instC >/dev/null || break; sleep 0.1; done
wait \$pidC; echo "C exit code \$?" >> $out/result.txt
echo "C gone \$((\$(now)-t)) ms after SIGTERM; still there: \$(pgrep -fc -- -Dvelo.perfTag=instC)" >> $out/result.txt
INNER
chmod +x "$inner"
trap '~/.cache/velo-bench/bench/cleanup.sh' EXIT
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- \
	kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$out/kwin.log" 2>&1
cat "$out/result.txt"
grep -c panicked "$out"/*.log | sed 's/^/panics: /'

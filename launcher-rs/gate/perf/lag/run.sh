#!/bin/bash
# Frame times while using the Locker and the Store (scripted by a tour file, real window in a virtual KWin, no network).
#   gate/perf/lag/run.sh <tour.txt> [name]     -> ~/.cache/velo-rs-gate/lag/runs/<name>/   then: gate/perf/lag/lag.py <folder>
# Env: BIN (default: ~/.cache/velo-rs-gate/lag/target/perf/velo-launcher), RUST_FLAGS (more -D flags), PERF_RECORD=1 (perf record the
# UI thread + all threads, -> perf.data), KEEP_HOME=1 (re-use the made-up home).
# The home: the fixture session + the real, public store catalog cache (launcher-catalog.json + files) copied once, every item owned
# through -Dvelo.tourOwned, so the grids are as full as the player's.
set -u
here=$(cd "$(dirname "$0")" && pwd)
tour=$(readlink -f "$1"); name=${2:-$(basename "$tour" .txt)}
bin=${BIN:-$HOME/.cache/velo-rs-gate/lag/target/perf/velo-launcher}
base=$HOME/.cache/velo-rs-gate/lag
out=$base/runs/$name
home=$HOME/.cache/velo-rs-gate/app-lag/home
res=$HOME/.cache/velo-rs-gate/app/resources
rm -rf "$out"; mkdir -p "$out" "$base/runtime"
if [ -z "${KEEP_HOME:-}" ] || [ ! -d "$home" ]; then
	"$here/../../app/fixtures.py" "$home" >/dev/null && "$here/../../app/smoke-seed.py" "$home"
	c=$home/.velo-client-dev/cache/cosmetics; mkdir -p "$c"
	src=$HOME/.velo-client-dev/cache/cosmetics
	cp "$src/launcher-catalog.json" "$src/catalog.json" "$c/" && ln -s "$src/files" "$c/files"
fi
owned=$(python3 -c "
import json;d=json.load(open('$home/.velo-client-dev/cache/cosmetics/launcher-catalog.json'))
print(','.join(i['id'] for i in d['items']))")
tag=lag$$
inner=$out/inner.sh
cat > "$inner" <<INNER
#!/bin/bash
xwininfo -root >/dev/null 2>&1; sleep 1
env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY DISPLAY=\${DISPLAY:-} \\
	JAVA_HOME=/usr/lib/jvm/java-25-amazon-corretto RUST_BACKTRACE=1 VELO_PERF=$out/perf.log ${PROFILE:+VELO_PROFILE=$out/prof.txt} \\
	unshare -rn timeout 300 ${LAG_STRACE:+strace -f -tt -e trace=openat,unlinkat,unlink,rename,renameat,renameat2,mkdir -o $out/strace.txt} $bin -Dvelo.dev=true -Dvelo.launcherTour=$out/tour -Dvelo.tourOwned=$owned -Dvelo.resources=$res -Dvelo.perfTag=$tag -Dvelo.lagTour=$tour \${LAG_FLAGS:-} ${RUST_FLAGS:-} > $out/run.log 2>&1
echo \$? > $out/exitcode
INNER
chmod +x "$inner"
python3 "$here/../sample.py" velo-launcher "$tag" "$out/proc.txt" &
sampler=$!
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- \
	kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$out/kwin.log" 2>&1
wait $sampler 2>/dev/null
~/.cache/velo-bench/bench/cleanup.sh
echo "launcher exit code $(cat "$out/exitcode" 2>/dev/null); leftover: $(pgrep -f -- "-Dvelo.perfTag=$tag" | wc -l)"
cp "$home/.velo-client-dev/logs/launcher.log" "$out/launcher.log" 2>/dev/null
grep -c "panicked" "$out/run.log" | sed 's/^/panics: /'

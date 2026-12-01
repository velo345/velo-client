#!/bin/bash
# Start, memory, idle CPU and page-switch timing of the release launcher (and the Java one, for comparison), in a
# virtual KWin and without any network (`unshare -rn`): no window on the owner's screen, no real account.
#   gate/perf/run.sh rust [smoke|empty|corrupt|data]   -> ~/.cache/velo-rs-gate/perf/rust-<home>/    (needs target/release)
#   gate/perf/run.sh java [idle|nav]                   -> ~/.cache/velo-rs-gate/perf/java-<mode>/    (SEED=empty|corrupt|data for its home)
# Env: BIN, PERF_SCRATCH, RUST_FLAGS, HOME_IDLE (s on Home, default 60), STATIC_IDLE (s on a still page, default 25), PERF_THREADS=1 (per-thread CPU),
# PERF_STRACE=1 [PERF_STRACE_E=openat,...] (strace -f of the launcher). Then: analyze.py <folder>.
set -u
here=$(cd "$(dirname "$0")" && pwd)
mode=${1:-rust}; kind=${2:-smoke}
[ "$mode" = java ] && kind=${2:-idle}
# the made-up home: smoke (default), empty, corrupt (broken JSON everywhere), data (Java-written data layer fixtures)
seed=${SEED:-smoke}; [ "$mode" = rust ] && [ -z "${SEED:-}" ] && seed=$kind
scratch=${PERF_SCRATCH:-$HOME/.cache/velo-rs-gate/perf}   # PERF_SCRATCH=<dir>: keep a run apart from the older ones
homes=$HOME/.cache/velo-rs-gate/app-perf        # (the fixture scripts only write below "velo-rs-gate/app*")
out=$scratch/$mode-$kind${SEED:+-$SEED}
home=$homes/home-$mode-$kind${SEED:+-$SEED}
res=$HOME/.cache/velo-rs-gate/app/resources
bin=${BIN:-$here/../../target/release/velo-launcher}   # BIN=<binary>: e.g. a thin-LTO build with symbols
JH=/usr/lib/jvm/java-25-amazon-corretto
APP=$HOME/.velo-client-dev/launcher-app/$(cat "$HOME/.velo-client-dev/launcher-app/current.txt" | tr -d '\n')
hi=${HOME_IDLE:-60}; si=${STATIC_IDLE:-25}
tag=perf$$
rm -rf "$out"; mkdir -p "$out" "$homes" "$scratch/runtime"
rm -rf "$home"
case "$seed" in
	empty) mkdir -p "$home" ;;
	corrupt)
		"$here/../app/fixtures.py" "$home" >/dev/null && "$here/../app/smoke-seed.py" "$home"
		cfg=$home/.velo-client-dev/config
		for f in launcher-settings.json interface.json servers.json quick_launch.json playtime.json; do printf '{"broken": [1, 2' > "$cfg/$f"; done
		printf '\0\0\0 not json' > "$cfg/account.json"
		echo '[' > "$home/.velo-client-dev/instances/p-pvp/instance.json" ;;
	data) python3 "$here/../datalayer/fixtures.py" "$home" >/dev/null ;;
	*) "$here/../app/fixtures.py" "$home" >/dev/null && "$here/../app/smoke-seed.py" "$home" ;;
esac
if [ -n "${VELO_PERF_LOOK:-}" ]; then "$here/../app/look-seed.py" "$home" >/dev/null; fi

inner=$out/inner.sh
if [ "$mode" = rust ]; then
cat > "$inner" <<INNER
#!/bin/bash
dbus-update-activation-environment DISPLAY=:99 WAYLAND_DISPLAY=velo-bench-no-display XDG_DESKTOP_PORTAL_DIR=\$HOME/.cache/velo-empty-portal
# the line above: D-Bus-activated helpers (kwallet, desktop portal) of this nested session must not reach the real desktop
# XWayland starts on its first client: wake it first, as a real desktop has it running already (both launchers)
xwininfo -root >/dev/null 2>&1; sleep 1
env -i HOME=$home PATH=/usr/bin:/bin LANG=C.UTF-8 XDG_RUNTIME_DIR=\$XDG_RUNTIME_DIR WAYLAND_DISPLAY=\$WAYLAND_DISPLAY DISPLAY=\${DISPLAY:-} \\
	JAVA_HOME=$JH RUST_BACKTRACE=1 VELO_PERF=$out/perf.log \\
	unshare -rn timeout 400 ${PERF_STRACE:+strace -f -ttt -e trace=${PERF_STRACE_E:-openat,connect,execve,mmap} -o $out/strace.txt} $bin -Dvelo.dev=true -Dvelo.resources=$res -Dvelo.perfTag=$tag ${RUST_FLAGS:--Dvelo.perfTour=$hi,$si} > $out/run.log 2>&1
echo \$? > $out/exitcode
INNER
comm=velo-launcher
else
OPTS=$(python3 -c "import json,sys;print(' '.join(o.replace('\$APPDIR','$APP') for o in json.load(open('$APP/velo-launcher-app.json'))['javaOptions']))")
extra=""; run=$((hi + 25))
if [ "$kind" = nav ]; then extra="-Dvelo.launcherTour=$out/tour -Dvelo.launcherTourOnly=11-navtiming -Dvelo.navRounds=3 -Dvelo.launcherTourStay=$si"; run=$((si + 120)); fi
cat > "$inner" <<INNER
#!/bin/bash
dbus-update-activation-environment DISPLAY=:99 WAYLAND_DISPLAY=velo-bench-no-display XDG_DESKTOP_PORTAL_DIR=\$HOME/.cache/velo-empty-portal
# the line above: D-Bus-activated helpers (kwallet, desktop portal) of this nested session must not reach the real desktop
# XWayland starts on its first client: wake it first, as a real desktop has it running already (both launchers)
xwininfo -root >/dev/null 2>&1; sleep 1
env HOME=$home unshare -rn timeout $run $JH/bin/java -Duser.home=$home -Dvelo.serverUrl=http://127.0.0.1:9 -Dvelo.perfTag=$tag $extra $OPTS \\
	-cp $APP/launcher.jar:$APP/gson-2.11.0.jar:$APP/webp-imageio-0.1.6.jar:$APP/error_prone_annotations-2.27.0.jar net.veloclient.launcher.LauncherApp > $out/run.log 2>&1
echo \$? > $out/exitcode
INNER
comm=java
fi
chmod +x "$inner"
python3 "$here/sample.py" $comm "$tag" "$out/proc.txt" &
sampler=$!
date +%s%3N > "$out/kwin_start"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- \
	kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$out/kwin.log" 2>&1
code=$?
date +%s%3N > "$out/kwin_end"
wait $sampler 2>/dev/null
~/.cache/velo-bench/bench/cleanup.sh
echo "session exit code $code, launcher exit code $(cat "$out/exitcode" 2>/dev/null)"
echo "leftover launcher processes: $(pgrep -f -- "-Dvelo.perfTag=$tag" | wc -l)"
cp "$home/.velo-client-dev/logs/launcher.log" "$out/launcher.log" 2>/dev/null
grep -c "panicked" "$out/run.log" | sed 's/^/panics: /'

#!/bin/bash
# Frame times while using the Locker and the Store (scripted by a tour file, real window in a virtual KWin, no network).
#   gate/perf/lag/run.sh <tour.txt> [name]     -> ~/.cache/velo-rs-gate/lag/runs/<name>/   then: gate/perf/lag/lag.py <folder>
# Env: BIN (default: ~/.cache/velo-rs-gate/lag/target/perf/velo-launcher; pass a copy when cargo may overwrite it), RUST_FLAGS (more -D flags),
# PROFILE=1 (sampling profiler -> prof.txt, see prof.py), LAG_STRACE=1 (strace of file changes), KEEP_HOME=1 (re-use the made-up home).
# The home: the fixture session + the real, public store catalog cache (launcher-catalog.json + files, copied once into the scratch folder),
# every complete item owned through -Dvelo.tourOwned, so the grids are as full as the player's. Not KEEP_HOME: a fresh home every run
# (the cloak library fills on the first Locker visit; the tours start with a warm-up step).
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
	# the real, public store catalog and its files, copied once into the scratch folder (never linked: nothing here may touch the real cache)
	src=$base/cosmetics-src
	if [ ! -d "$src/files" ]; then mkdir -p "$src" && cp "$HOME/.velo-client-dev/cache/cosmetics/launcher-catalog.json" "$HOME/.velo-client-dev/cache/cosmetics/catalog.json" "$src/" && cp -r "$HOME/.velo-client-dev/cache/cosmetics/files" "$src/files"; fi
	c=$home/.velo-client-dev/cache/cosmetics; mkdir -p "$c"
	cp "$src/launcher-catalog.json" "$src/catalog.json" "$c/" && cp -rl "$src/files" "$c/files"
fi
# everything the catalog lists whose files are all here is owned, as for a player who is online (the missing ones would be downloaded)
owned=$(python3 -c "
import json,os;d=json.load(open('$home/.velo-client-dev/cache/cosmetics/launcher-catalog.json'))
have=lambda i: all(os.path.exists('$home/.velo-client-dev/cache/cosmetics/files/'+s) for s in (i.get('files') or {}).values())
print(','.join(i['id'] for i in d['items'] if have(i)))")
tag=lag$$
inner=$out/inner.sh
cat > "$inner" <<INNER
#!/bin/bash
dbus-update-activation-environment DISPLAY=:99 WAYLAND_DISPLAY=velo-bench-no-display XDG_DESKTOP_PORTAL_DIR=\$HOME/.cache/velo-empty-portal
# the line above: D-Bus-activated helpers (kwallet, desktop portal) of this nested session must not reach the real desktop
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

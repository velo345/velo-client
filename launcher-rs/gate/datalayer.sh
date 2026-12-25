#!/usr/bin/env bash
# Differential check of the whole data layer: the Java classes (launcher.jar) and velo-core run the same scenarios on
# identical synthetic homes (gate/datalayer/fixtures.py) and their reports are compared (gate/datalayer/compare.py).
# Nothing here touches a real home, a real launcher or a live service: network goes to a local stand-in server, and
# calls to the real internet are pointed at a closed port.
# Usage: gate/datalayer.sh <launcher-app dir with launcher.jar + gson + javafx> [scenario ...]
set -u
here=$(cd "$(dirname "$0")" && pwd)
app=$1; shift
work=${VELO_GATE_DATALAYER_WORK:-$HOME/.cache/velo-rs-gate/data-layer}
mkdir -p "$work"
cp="$app/launcher.jar:$(ls "$app"/gson-*.jar | head -1):$(ls "$app"/javafx-*.jar | tr '\n' ':')"
JAVA=/usr/lib/jvm/java-25-amazon-corretto/bin
res=$work/res
if [ ! -d "$res" ]; then
	python3 - "$app/launcher.jar" "$res" <<'PY'
import os, sys, zipfile
prefix = 'net/veloclient/launcher/'
with zipfile.ZipFile(sys.argv[1]) as z:
    for n in z.namelist():
        if n.startswith(prefix) and not n.endswith('/') and not n.endswith('.class'):
            t = os.path.join(sys.argv[2], n[len(prefix):])
            os.makedirs(os.path.dirname(t), exist_ok=True)
            open(t, 'wb').write(z.read(n))
PY
fi
rm -rf "$work/classes"; mkdir -p "$work/classes"
$JAVA/javac -nowarn -d "$work/classes" -cp "$cp" "$here/datalayer/DataCheck.java" 2>&1 | grep -v "^Note:" 
(cd "$here/.." && CARGO_BUILD_JOBS=4 "$here/lib/cargo-fast" build -q -p velo-core --example datacheck) || exit 1
rust=$here/../target/debug/examples/datacheck
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')

run() { # java|rust
	local lang=$1 home=$work/$1 pid; shift
	python3 "$here/datalayer/fixtures.py" "$home" "$port" || return 1
	rm -f "$work/$lang.server.log"; touch "$work/$lang.server.log"
	python3 "$here/datalayer/server.py" "$port" "$home/serve" "$work/$lang.server.log" 2>/dev/null &
	pid=$!
	sleep 0.7
	if [ "$lang" = java ]; then
		env -u XDG_DATA_HOME -u XDG_CONFIG_HOME HOME="$home" FFLOG="$home/ffmpeg.log" "$JAVA/java" -Duser.home="$home" -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=9 \
			-Djava.awt.headless=true -cp "$work/classes:$cp" net.veloclient.launcher.data.DataCheck "$port" "$@" >"$work/java.out" 2>"$work/java.err"
	else
		env -u XDG_DATA_HOME -u XDG_CONFIG_HOME HOME="$home" FFLOG="$home/ffmpeg.log" HTTPS_PROXY=http://127.0.0.1:9 NO_PROXY=127.0.0.1 "$rust" "$res" "$port" "$@" >"$work/rust.out" 2>"$work/rust.err"
	fi
	echo "$lang exit $?"
	kill $pid 2>/dev/null; wait $pid 2>/dev/null
	sort "$work/$lang.server.log" >"$work/$lang.server.sorted"
}
run java "$@"
run rust "$@"
python3 "$here/datalayer/compare.py" "$work/java.out" "$work/rust.out" "${DIFF_LINES:-12}"
status=$?
if cmp -s "$work/java.server.sorted" "$work/rust.server.sorted"; then echo "same requests to the local server ($(wc -l <"$work/java.server.sorted"))"; else
	echo "DIFFERENT requests to the local server:"; diff "$work/java.server.sorted" "$work/rust.server.sorted" | head -20; status=1; fi
exit $status

#!/usr/bin/env bash
# Differential check: Java and Rust read the same file and write it again; the bytes must match.
# Reads the originals only; outputs stay in pipes, so no values are printed or copied.
# Usage: gate/data.sh <launcher-app dir with launcher.jar + gson> [data dir ...]
set -u
here=$(cd "$(dirname "$0")" && pwd)
app=$1; shift
cp="$app/launcher.jar:$(ls "$app"/gson-*.jar | head -1)"
work=$(mktemp -d)
javac -d "$work" -cp "$cp" "$here/Normalize.java" || exit 1
(cd "$here/.." && ~/.cargo/bin/cargo build -q --release --example normalize) || exit 1
rust="$here/../target/release/examples/normalize"
pass=0; fail=0
check() { # kind file
	[ -f "$2" ] || return 0
	if cmp -s <(java -cp "$work:$cp" Normalize "$1" "$2" 2>/dev/null) <("$rust" "$1" "$2" 2>/dev/null) \
		&& [ -n "$("$rust" "$1" "$2" 2>/dev/null | head -c1)" ]; then
		pass=$((pass+1))
	else
		fail=$((fail+1)); echo "DIFFERENT: $1 $2"
	fi
}
for root in "$here/fixtures" "$@"; do
	for f in "$root"/instances/*/instance.json; do check instance "$f"; done
	check settings "$root/config/launcher-settings.json"
	check quicklaunch "$root/config/quick_launch.json"
	check servers "$root/config/servers.json"
	check playtime "$root/config/playtime.json"
done
echo "same: $pass, different: $fail"
[ "$fail" = 0 ] && [ "$pass" -gt 0 ]

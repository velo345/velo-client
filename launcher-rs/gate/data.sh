#!/usr/bin/env bash
# Differential check: Java and Rust read the same file and write it again; the bytes must match.
# Reads the originals only; outputs stay in pipes, so no values are printed or copied.
# Usage: gate/data.sh <launcher-app dir with launcher.jar + gson> [data dir ...]
set -u
here=$(cd "$(dirname "$0")" && pwd)
app=$1; shift
cp="$app/launcher.jar:$(ls "$app"/gson-*.jar | head -1)"
work=$(mktemp -d)
JAVA=${JAVA_HOME_GATE:-/usr/lib/jvm/java-25-amazon-corretto}/bin
$JAVA/javac -d "$work" -cp "$cp" "$here/Normalize.java" || exit 1
(cd "$here/.." && "$here/lib/cargo-fast" build -q -p velo-core --example normalize) || exit 1
rust="$here/../target/debug/examples/normalize"
pass=0; fail=0
check() { # kind file
	[ -f "$2" ] || return 0
	# a throwaway user.home: nothing the Java classes do can reach a real one
	# the Java answer for an unchanged file / Normalize.java / jar comes from the cache (gate/lib/refcache.py; VELO_GATE_NOCACHE=1 = ask Java)
	local key; key=$(python3 "$here/lib/refcache.py" key "a:$app" "s:normalize|$1" "f:$2" "f:$here/Normalize.java") || key=
	if [ -z "$key" ] || ! python3 "$here/lib/refcache.py" fetch "$key" "$work/jout" 2>/dev/null; then
		"$JAVA/java" -Duser.home="$work/home" -cp "$work:$cp" Normalize "$1" "$2" > "$work/jout" 2>/dev/null && [ -n "$key" ] && python3 "$here/lib/refcache.py" store "$key" "$work/jout"
	fi
	if cmp -s "$work/jout" <("$rust" "$1" "$2" 2>/dev/null) \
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
	# only these named files are read; account.json and other secrets never are
	for d in "$root"/instances/*; do
		for k in mods resourcepacks shaderpacks; do check assets "$d/installed-$k.json"; done
		check modpack "$d/applied-modpack.json"
		for w in "$d"/saves/*/datapacks/.velo-datapacks.json; do check datapacks "$w"; done
	done
	check theme "$root/config/theme.json"
	check customthemes "$root/config/custom-themes.json"
	check interface "$root/config/interface.json"
	check skins "$root/skins/library.json"
	for f in "$root"/profiles/*.json; do check profile "$f"; done
	for c in "$root/config" "$root"/config/accounts/*; do
		check cape "$c/cosmetics-cape.json"
		check wear "$c/cosmetics-wear.json"
	done
done
rm -rf "$work"
echo "same: $pass, different: $fail"
[ "$fail" = 0 ] && [ "$pass" -gt 0 ]

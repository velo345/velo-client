#!/usr/bin/env bash
# The UI geometry gate: JavaFX (real launcher.css, virtual KWin) against velo-ui, node by node, within 1 px.
# usage: gate/ui/run.sh [corpus name ...]   (default: screens sweep; --rust-only reuses the Java dumps)
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_UI_WORK:-$HOME/.cache/velo-rs-gate/ui}
rust_only=0
[ "${1:-}" = "--rust-only" ] && { rust_only=1; shift; }
corpora=("$@")
[ ${#corpora[@]} = 0 ] && corpora=(screens sweep)
"$here/gen_corpus.py" >/dev/null || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q -p velo-ui --example uigate) || exit 1
fail=0
for c in "${corpora[@]}"; do
	if [ $rust_only = 0 ] || [ ! -d "$work/java-$c" ]; then
		rm -rf "$work/java-$c"
		"$here/dump.sh" "$here/corpus/$c.json" "$work/java-$c" || exit 1
	fi
	rm -rf "$work/rust-$c"
	"$here/../../target/debug/examples/uigate" "$here/corpus/$c.json" "$work/rust-$c" || exit 1
	echo "== $c"
	"$here/compare.py" "$work/java-$c" "$work/rust-$c" > "$work/compare-$c.txt" || fail=1
	tail -1 "$work/compare-$c.txt"
done
exit $fail

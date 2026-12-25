#!/usr/bin/env bash
# ChristmasScene pixel for pixel: the real class (virtual KWin, reached by reflection) against velo-ui, at four sizes.
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${HOME:?}/.cache/velo-rs-gate/ui/christmas
mkdir -p "$work"
"$here/kwin-java.sh" "$here/DumpChristmas.java" "$work/java.bin" || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-ui --example christmas_gate -- "$work/rust.bin" 2>/dev/null) || exit 1
ls -l "$work" | awk 'NR>1{print $5, $9}'
if cmp -s "$work/java.bin" "$work/rust.bin"; then echo "christmas scene: identical"; r=0; else
	echo "christmas scene: $(cmp -l "$work/java.bin" "$work/rust.bin" | wc -l) bytes differ"; r=1; fi
exit $r

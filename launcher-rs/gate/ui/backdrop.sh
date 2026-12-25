#!/usr/bin/env bash
# Backdrop's frost (the real Java methods, in a virtual KWin) against velo-ui, byte for byte.
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_UI_WORK:-$HOME/.cache/velo-rs-gate/ui}
"$here/kwin-java.sh" "$here/DumpBackdrop.java" "$work/backdrop-java.bin" || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-ui --example backdrop -- "$work/backdrop-rust.bin" 2>/dev/null) || exit 1
ls -l "$work"/backdrop-*.bin | awk '{print $5, $9}'
if cmp -s "$work/backdrop-java.bin" "$work/backdrop-rust.bin"; then echo "backdrop frost: identical"; r=0; else
	echo "backdrop frost: $(cmp -l "$work/backdrop-java.bin" "$work/backdrop-rust.bin" | wc -l) bytes differ"; r=1; fi
rm -f "$work"/backdrop-*.bin
exit $r

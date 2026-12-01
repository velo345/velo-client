#!/usr/bin/env bash
# WingRigs, number for number: the mod's Java class (from the reference launcher) against velo-ui's port, on fixed
# inputs and on the arms of every pair's real model.
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui/wings
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
"$here/wingres.py" "$APP/launcher.jar" || exit 1
VELO_GATE_HOME=$work/home "$here/kwin-java.sh" "$here/DumpWingRigs.java" "$work/ids.txt" "$work/rigs-java.bin" || exit 1
grep 'no model' "$HOME/.cache/velo-rs-gate/ui/java.log"
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-ui --example wingrigs_gate -- "$work" "$work/rigs-rust.bin" 2>/dev/null) || exit 1
"$here/floatdiff.py" "$work/rigs-java.bin" "$work/rigs-rust.bin" 1e-6
r=$?
rm -f "$work"/rigs-*.bin
exit $r

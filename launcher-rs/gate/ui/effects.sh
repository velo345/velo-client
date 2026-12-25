#!/usr/bin/env bash
# AuraEffects / KillFxEffects, number for number: the mod's Java classes (compiled from source) against velo-ui's
# translation (regenerated first), every draw call of every aura and kill effect.
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_UI_WORK:-${HOME:?}/.cache/velo-rs-gate/ui}/effects
JH=/usr/lib/jvm/java-25-amazon-corretto
mod=$here/../../../src/client/java/net/veloclient/velo/client/cosmetics
mkdir -p "$work/classes"
"$here/effects-gen.sh" || exit 1
$JH/bin/javac -d "$work/classes" "$mod/aura/AuraEffects.java" "$mod/killfx/KillFxEffects.java" "$here/DumpEffects.java" 2>&1 | grep -v '^Note'
$JH/bin/java -cp "$work/classes" DumpEffects "$work/java.bin" || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-ui --example effects_gate -- "$work/rust.bin" 2>/dev/null) || exit 1
"$here/floatdiff.py" "$work/java.bin" "$work/rust.bin" 1e-6
r=$?
ls -l "$work" | tail -n 2 | awk '{print $5, $9}'
rm -f "${work:?}/java.bin" "${work:?}/rust.bin"
exit $r

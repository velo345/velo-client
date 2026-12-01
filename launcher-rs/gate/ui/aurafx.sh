#!/usr/bin/env bash
# AuraFx pixels: the real class (virtual KWin) against velo-ui, every aura (additive still and live blending) and
# every kill effect still. The reference jar's effect classes must match the mod sources (gate/ui/effects.sh).
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=${HOME:?}/.cache/velo-rs-gate/ui/aurafx
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
mkdir -p "$work"
[ -d "$HOME/.cache/velo-rs-gate/ui/wings/res/aura" ] || "$here/wingres.py" "$APP/launcher.jar" || exit 1
if [ "${1:-}" != "--rust-only" ] || [ ! -d "$work/java" ]; then
	rm -rf "${work:?}/java" "${work:?}/home"
	VELO_GATE_HOME=$work/home "$here/kwin-java.sh" "$here/DumpAuraFx.java" "$work/java" || exit 1
fi
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" build -q -p velo-ui --example aura_fx_gate 2>/dev/null) || exit 1
rm -rf "${work:?}/rust"
"$here/../../target/debug/examples/aura_fx_gate" "$HOME/.cache/velo-rs-gate/ui/wings/res" "$work/rust" || exit 1
"$here/rawdiff.py" "$work/java" "$work/rust"

#!/usr/bin/env bash
# Regenerates velo-ui/src/effects/{aura,killfx}.rs from the mod's Java (AuraEffects, KillFxEffects).
set -u
here=$(cd "$(dirname "$0")" && pwd)
mod=$here/../../../src/client/java/net/veloclient/velo/client/cosmetics
(cd "$here/j2r" && /usr/lib/jvm/java-25-amazon-corretto/bin/java J2R.java "$here/../../velo-ui/src/effects" "$mod/aura/AuraEffects.java" "$mod/killfx/KillFxEffects.java") || exit 1

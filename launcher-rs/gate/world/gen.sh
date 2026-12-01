#!/bin/bash
# Generation gate: noise, world chunks, structures, dungeons, textures, recipes (Java vs Rust, byte for byte).
here=$(cd "$(dirname "$0")" && pwd)
W=/home/daviseib/.cache/velo-rs-gate/world
"$here/build-java.sh" || exit 1
printf '#!/bin/bash\n%s/run-java.sh net.veloclient.launcher.sandbox.GenGate %s/gen-java.txt\n' "$here" "$W" > $W/gen-inner.sh; chmod +x $W/gen-inner.sh
"$here/kwin.sh" $W/gen-inner.sh
(cd "$here/../.." && CARGO_BUILD_JOBS=4 "$here/../lib/cargo-fast" run -q -p velo-world --example gate_gen > $W/gen-rust.txt) || exit 1
if diff $W/gen-java.txt $W/gen-rust.txt; then echo "generation gate: identical ($(wc -l < $W/gen-java.txt) lines)"; else echo "generation gate: DIFFERENT"; exit 1; fi

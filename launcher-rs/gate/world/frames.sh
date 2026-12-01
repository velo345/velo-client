#!/bin/bash
# Frame gate [scenarios, default: frames]: the script of scripts.py on both sides, then pixel comparison. The reference is JavaFX's GPU
# pipeline (es2, what players see; its software pipeline samples 3x upscaled tiles one pixel off, so it is no
# reference). SW=1 uses the software pipeline anyway.
here=$(cd "$(dirname "$0")" && pwd)
W=/home/daviseib/.cache/velo-rs-gate/world
RUN=run-es2
extra="-Dprism.order=es2 -Dprism.forceGPU=true -Dprism.verbose=true"
if [ "$SW" = 1 ]; then RUN=run; extra=""; fi
"$here/build-java.sh" || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0 "$here/../lib/cargo-fast" build -q --release -p velo-world --example gate_game) || exit 1
for scene in ${@:-frames}; do
echo "== $scene"
d=$W/$RUN/$scene
mkdir -p $d
rm -f $d/*.argb $d/java.txt $d/rust.txt
(cd "$here" && python3 -c "import scripts; print('\n'.join(scripts.SCENARIOS['$scene']()))") > $d/script.txt
printf '#!/bin/bash\nexport JAVA_EXTRA="%s"\n%s/run-java.sh net.veloclient.launcher.sandbox.GameGate %s/script.txt %s\ncp %s/java.log %s/java.log\n' "$extra" "$here" $d $d $W $d > $W/frames-inner.sh
chmod +x $W/frames-inner.sh
"$here/kwin.sh" $W/frames-inner.sh
grep -m1 "Initialized prism pipeline" $d/java.log
"$here/../../target/release/examples/gate_game" $d/script.txt $d || exit 1
cmp $d/java.txt $d/rust.txt && echo "state: same" || echo "state: DIFFERENT"
VELO_GATE_RUN=$RUN python3 "$here/pixdiff.py" $scene
done

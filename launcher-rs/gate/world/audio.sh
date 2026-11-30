#!/bin/bash
# Audio gate: every effect and music track, Java synth vs Rust synth (sample by sample).
here=$(cd "$(dirname "$0")" && pwd)
W=/home/daviseib/.cache/velo-rs-gate/world
"$here/build-java.sh" || exit 1
rm -rf $W/audio-java
APP=/home/daviseib/.velo-client-dev/launcher-app/$(cat /home/daviseib/.velo-client-dev/launcher-app/current.txt)
/usr/lib/jvm/java-25-amazon-corretto/bin/java -Duser.home=$W/home -Dvelo.launcherTour=gate --module-path "$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar" --add-modules javafx.graphics -cp "$W/classes:$APP/launcher.jar:$APP/gson-2.11.0.jar" net.veloclient.launcher.sandbox.AudioGate $W/audio-java || exit 1
(cd "$here/../.." && CARGO_BUILD_JOBS=4 ~/.cargo/bin/cargo run -q --release -p velo-world --example gate_audio $W/audio-java)

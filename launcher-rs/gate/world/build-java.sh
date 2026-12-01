#!/bin/bash
# compiles the gate harness (in the sandbox package, to reach the package-private game classes)
APP=/home/daviseib/.velo-client-dev/launcher-app/$(cat /home/daviseib/.velo-client-dev/launcher-app/current.txt)
W=/home/daviseib/.cache/velo-rs-gate/world
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p $W/classes
/usr/lib/jvm/java-25-amazon-corretto/bin/javac -d $W/classes --module-path "$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar:$APP/javafx-controls-21.0.11-linux.jar:$APP/javafx-swing-21.0.11-linux.jar" --add-modules javafx.controls,javafx.swing -cp "$APP/launcher.jar:$APP/gson-2.11.0.jar" "$here"/*.java || exit 1
# the fake sound line (MixGate) as the only one a gate run can open: nothing ever plays on the owner's speakers
mkdir -p $W/classes/META-INF/services
echo net.veloclient.launcher.sandbox.MixGate > $W/classes/META-INF/services/javax.sound.sampled.spi.MixerProvider

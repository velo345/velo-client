#!/bin/bash
# VELO_GATE_INTRINSICS=1: the JVM as the shipping launcher runs it (without it the reference uses the fdlibm math)
# usage: run-java.sh <MainClass> [args...]   (runs inside whatever display is set; classes from ~/.cache/velo-rs-gate/world/classes)
APP=/home/daviseib/.velo-client-dev/launcher-app/$(cat /home/daviseib/.velo-client-dev/launcher-app/current.txt)
W=/home/daviseib/.cache/velo-rs-gate/world
mkdir -p $W/home
exec /usr/lib/jvm/java-25-amazon-corretto/bin/java $([ "$VELO_GATE_INTRINSICS" = 1 ] || echo -XX:+UnlockDiagnosticVMOptions -XX:DisableIntrinsic=_dsin,_dcos,_dexp,_dpow,_datan2) -Duser.home=$W/home $([ "$VELO_GATE_NOTOUR" = 1 ] || echo -Dvelo.launcherTour=gate) -Dvelo.arcadeRelay=127.0.0.1 -Dvelo.arcadeRelayPort=1 -Djavax.sound.sampled.SourceDataLine=net.veloclient.launcher.sandbox.MixGate#velogate -Djavax.sound.sampled.Clip=net.veloclient.launcher.sandbox.MixGate#velogate -Dprism.order=sw ${JAVA_EXTRA:-} --module-path "$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar:$APP/javafx-controls-21.0.11-linux.jar:$APP/javafx-swing-21.0.11-linux.jar" --add-modules javafx.controls,javafx.swing --enable-native-access=javafx.graphics --add-opens java.base/java.util=ALL-UNNAMED --add-opens javafx.graphics/javafx.scene=ALL-UNNAMED -cp "$W/classes:$APP/launcher.jar:$APP/gson-2.11.0.jar:$APP/webp-imageio-0.1.6.jar" "$@" > $W/java.log 2>&1

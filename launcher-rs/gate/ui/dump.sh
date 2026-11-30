#!/bin/bash
# usage: gate/ui/dump.sh <corpus.json> <out dir>
# Runs the Java side of the geometry gate (DumpUi) inside a virtual KWin, so no window shows on the real screen.
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui
corpus=$(realpath "$1"); out=$(realpath -m "$2")
mkdir -p "$work/classes" "$out"
APP=$HOME/.velo-client-dev/launcher-app/1.6.1.5
JH=/usr/lib/jvm/java-25-amazon-corretto
CP="$APP/launcher.jar:$(ls $APP/*.jar | tr '\n' ':')"
if [ ! "$work/classes/DumpUi.class" -nt "$here/DumpUi.java" ]; then $JH/bin/javac -d "$work/classes" -cp "$CP" "$here/DumpUi.java" || exit 1; fi
inner=$work/dump-inner.sh
cat > "$inner" <<INNER
#!/bin/bash
timeout 150 $JH/bin/java -Duser.home=$work/home --module-path "$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar:$APP/javafx-controls-21.0.11-linux.jar:$APP/javafx-swing-21.0.11-linux.jar" --add-modules javafx.controls,javafx.swing --enable-native-access=javafx.graphics -cp "$work/classes:$APP/launcher.jar:$APP/gson-2.11.0.jar" DumpUi "$corpus" "$out" > $work/java.log 2>&1
INNER
chmod +x "$inner"
mkdir -p "$work/home"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$work/kwin.log" 2>&1
~/.cache/velo-bench/bench/cleanup.sh

#!/bin/bash
# usage: gate/ui/kwin-java.sh <Gate.java> [args...]
# Compiles one gate class against the reference launcher and runs it in a virtual KWin (nothing appears on screen).
set -u
here=$(cd "$(dirname "$0")" && pwd)
work=$HOME/.cache/velo-rs-gate/ui
src=$1; shift
class=$(basename "$src" .java)
mkdir -p "$work/classes" "$work/home"
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
JH=/usr/lib/jvm/java-25-amazon-corretto
CP="$APP/launcher.jar:$(ls $APP/*.jar | tr '\n' ':')"
$JH/bin/javac -d "$work/classes" -cp "$CP" "$src" || exit 1
inner=$work/kwin-inner.sh
{
	echo '#!/bin/bash'
	printf '%q ' ${DUMP_ENV:-env} timeout 220 "$JH/bin/java" "-Duser.home=${VELO_GATE_HOME:-$work/home}" -Duser.language=en -Duser.country=US ${JAVA_OPTS:-} --module-path "$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar:$APP/javafx-controls-21.0.11-linux.jar:$APP/javafx-swing-21.0.11-linux.jar" --add-modules javafx.controls,javafx.swing --enable-native-access=javafx.graphics -cp "$work/classes:$APP/launcher.jar:$APP/gson-2.11.0.jar" "$class" "$@"
	echo "> $(printf '%q' "$work/java.log") 2>&1"
} | tr '\n' ' ' | sed 's/^#!\/bin\/bash /#!\/bin\/bash\n/' > "$inner"
chmod +x "$inner"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$inner" > "$work/kwin.log" 2>&1
~/.cache/velo-bench/bench/cleanup.sh
grep -v '^WARNING' "$work/java.log" | grep -m5 -E 'Exception|Error|error:' && exit 1
exit 0

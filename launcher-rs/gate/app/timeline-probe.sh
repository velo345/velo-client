#!/bin/bash
# JavaFX's own answer to "when do a repeating Timeline's actions fire" (TimelineProbe.java), in a virtual KWin.
here=$(cd "$(dirname "$0")" && pwd)
work=${VELO_GATE_WORK:-$HOME/.cache/velo-rs-gate/app-c}/probe
APP=${VELO_REF_APP:-$(ls -d $HOME/.velo-client-dev/launcher-app/1.* | sort -V | tail -n 1)}
JH=/usr/lib/jvm/java-25-amazon-corretto
MP="$APP/javafx-base-21.0.11-linux.jar:$APP/javafx-graphics-21.0.11-linux.jar"
mkdir -p "$work/classes" "$work/home"
$JH/bin/javac -d "$work/classes" --module-path "$MP" --add-modules javafx.graphics "$here/TimelineProbe.java" || exit 1
inner=$work/inner.sh
printf '#!/bin/bash\ntimeout 60 %q -Duser.home=%q --module-path %q --add-modules javafx.graphics --enable-native-access=javafx.graphics -cp %q TimelineProbe > %q 2>&1\n' \
	"$JH/bin/java" "$work/home" "$MP" "$work/classes" "$work/probe.txt" > "$inner"
chmod +x "$inner"
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1280 --height 720 --exit-with-session "$inner" > "$work/kwin.log" 2>&1
~/.cache/velo-bench/bench/cleanup.sh
grep -v ^WARNING "$work/probe.txt"

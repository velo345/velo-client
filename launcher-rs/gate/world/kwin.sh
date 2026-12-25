#!/bin/bash
# usage: kwin.sh <script>   run a script inside a virtual KWin (no window on the real screen)
env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session "$1" > /home/daviseib/.cache/velo-rs-gate/world/kwin.log 2>&1
~/.cache/velo-bench/bench/cleanup.sh

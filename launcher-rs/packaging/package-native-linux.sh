#!/usr/bin/env bash
# Linux installers around the first-install folder package-native.sh made (`<out>/install-linux-x64`: the launcher, resources/,
# runtime/, <prefix>.png). The Java build ships a jpackage .deb, a tarball for Arch (packaging/aur) and nothing else; this makes
# the native twins:
#
#   velo-client-launcher_<version>_amd64.deb      same file name and PACKAGE NAME as jpackage's, so `apt install ./new.deb` upgrades the
#                                                 Java package in place. Installs to /opt/velo-client-launcher like jpackage; the old
#                                                 `bin/Velo Client Launcher` path is a tiny wrapper, so an old menu entry, an old launcher's
#                                                 "restart after update" and the AUR-style /usr/bin command keep working.
#   Velo-Client-<version>-x86_64.AppImage         optional (needs appimagetool: APPIMAGETOOL=<path>); the AppDir is always built and checked
#
# usage: package-native-linux.sh <version> [--out <dir>] [--install <dir>]
# env: VELO_LAUNCHER_DEV=true (tester flavour: package velo-client-tester, "Velo Client Tester"), APPIMAGETOOL=<appimagetool binary>
set -euo pipefail
version=${1:?usage: package-native-linux.sh <version> [--out dir] [--install dir]}
shift
here=$(cd "$(dirname "$0")" && pwd)
rs=$(cd "$here/.." && pwd)
out=$rs/target/native-dist; install=""
while [ $# -gt 0 ]; do
	case $1 in
		--out) out=$2; shift ;;
		--install) install=$2; shift ;;
		*) echo "unknown option $1" >&2; exit 2 ;;
	esac
	shift
done
install=${install:-$out/install-linux-x64}
[ -x "$install/velo-launcher" ] || { echo "no $install/velo-launcher (run package-native.sh first)" >&2; exit 1; }

pkg=velo-client-launcher; title="Velo Client Launcher"; infix=Client
if [ "${VELO_LAUNCHER_DEV:-}" = true ]; then pkg=velo-client-tester; title="Velo Client Tester"; infix=Tester; fi
icon=$install/$pkg.png
[ -f "$icon" ] || { echo "no $icon" >&2; exit 1; }
opt=/opt/$pkg
mkdir -p "$out"

desktop() { # <exec>
	cat <<DESKTOP
[Desktop Entry]
Type=Application
Name=$title
GenericName=Minecraft Launcher
Comment=Launch Minecraft with your Velo Client mod profiles
Exec=$1
Icon=$pkg
Terminal=false
Categories=Game;
Keywords=minecraft;velo;launcher;
StartupWMClass=velo-launcher
DESKTOP
}

# ------------------------------------------------------------------ .deb
tree=$out/deb-tree
rm -rf "$tree"; mkdir -p "$tree/DEBIAN" "$tree$opt/bin" "$tree/usr/bin" "$tree/usr/share/applications" "$tree/usr/share/icons/hicolor/256x256/apps"
cp -a "$install/." "$tree$opt/"
rm -f "$tree$opt/$pkg.png"
# jpackage's layout had bin/<App name>: an old menu entry, an old launcher's relaunch (jpackage.app-path) and the user's own shortcuts still point there
cat > "$tree$opt/bin/$title" <<'WRAP'
#!/bin/sh
exec "$(dirname "$(readlink -f "$0")")/../velo-launcher" "$@"
WRAP
chmod 755 "$tree$opt/bin/$title"
ln -s "$opt/velo-launcher" "$tree/usr/bin/$pkg"
cp "$icon" "$tree/usr/share/icons/hicolor/256x256/apps/$pkg.png"
desktop "$pkg" > "$tree/usr/share/applications/$pkg.desktop"
size=$(du -sk "$tree" | cut -f1)
# what the binary links at run time (winit / glutin / Skia / rodio / the portal-based file dialogs); the Java deb needs GTK instead
cat > "$tree/DEBIAN/control" <<CONTROL
Package: $pkg
Version: $version
Section: games
Priority: optional
Architecture: amd64
Installed-Size: $size
Maintainer: Velo Client <support@velo-client.com>
Homepage: https://velo-client.com
Depends: libc6, libasound2t64 | libasound2, libfontconfig1, libfreetype6, libegl1, libgl1, libx11-6, libxkbcommon0, libxkbcommon-x11-0, libwayland-client0, libxcursor1, libxi6, libxrandr2, xdg-utils
Recommends: xdg-desktop-portal
Suggests: gamemode
Description: Launch Minecraft with your Velo Client mod profiles
 The native Velo Client launcher. Replaces the Java launcher of the same name in place.
CONTROL
cat > "$tree/DEBIAN/postinst" <<'POST'
#!/bin/sh
set -e
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database -q /usr/share/applications || true
command -v gtk-update-icon-cache >/dev/null 2>&1 && gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor || true
exit 0
POST
chmod 755 "$tree/DEBIAN/postinst"
deb=$out/${pkg}_${version}_amd64.deb
rm -f "$deb"
dpkg-deb --root-owner-group --build "$tree" "$deb" >/dev/null
rm -rf "$tree"
echo "deb: $deb"

# ------------------------------------------------------------------ AppImage
dir=$out/AppDir
rm -rf "$dir"; mkdir -p "$dir/usr/bin"
cp -a "$install/." "$dir/usr/bin/"
rm -f "$dir/usr/bin/$pkg.png"
cp "$icon" "$dir/$pkg.png"
desktop "$pkg" > "$dir/$pkg.desktop"
ln -s "$pkg.png" "$dir/.DirIcon"
cat > "$dir/AppRun" <<'RUN'
#!/bin/sh
here=$(dirname "$(readlink -f "$0")")
exec "$here/usr/bin/velo-launcher" "$@"
RUN
chmod 755 "$dir/AppRun"
if [ -n "${APPIMAGETOOL:-}" ] && [ -x "$APPIMAGETOOL" ]; then
	image=$out/Velo-$infix-$version-x86_64.AppImage
	rm -f "$image"
	ARCH=x86_64 "$APPIMAGETOOL" --appimage-extract-and-run "$dir" "$image" >/dev/null
	echo "AppImage: $image"
else
	echo "AppDir: $dir (no APPIMAGETOOL: the AppImage itself is made in CI)"
fi

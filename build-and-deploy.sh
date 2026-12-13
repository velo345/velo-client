#!/usr/bin/env bash
# Builds the mod jar(s) and copies the 26.2 one straight into the real
# .minecraft/mods folder, so it can be tested through the normal Minecraft
# Launcher instead of ./gradlew runClient.
#
# This is a Stonecutter multi-version project (see settings.gradle.kts):
# 1.21.11, 26.1, and 26.2 are all configured and all build successfully
# (26.1/26.2 needed a full Mojmap rename plus a retained-render-state GUI
# port - see stonecutter.gradle.kts for the details). All three are built
# here so their jars are available under versions/<version>/build/libs/,
# but only 26.2 is deployed into .minecraft/mods (per explicit instruction -
# that's the version actually being played/tested day-to-day now, including
# its Vulkan-capable rendering backend) - the launcher doesn't yet pick a
# jar per Minecraft version, so shipping all three there would just make
# Fabric Loader refuse to load whichever one doesn't match the game version
# currently selected in the launcher.
#
# The "Velo Client Addons" jar (Velo+ modules; source in the private submodule src/addon) is
# deployed alongside it only with --addons (default: velo-client alone, what a player without Velo+ gets). The addons are never attached to
# the public GitHub releases - see tools/release/publish_addons.py.
set -euo pipefail

# 2026-11-24 owner: no Addons in his own profiles by default - pass --addons to deploy them for a test.
DEPLOY_ADDONS=0
if [[ "${1:-}" == "--addons" ]]; then
	DEPLOY_ADDONS=1
fi

cd "$(dirname "${BASH_SOURCE[0]}")"

./gradlew :1.21.1:build :1.21.4:build :1.21.10:build :1.21.11:build :26.1:build :26.2:build :26.3:build :26.4:build -q --no-parallel --max-workers=2

JAR=$(ls -t versions/26.2/build/libs/velo-client-*.jar | grep -v sources | grep -v -- "-dev+" | head -1)
DEST="/home/daviseib/.minecraft/mods/$(basename "$JAR")"

# Remove any other velo-client-*.jar so an old version never lingers
# alongside the new one after a version bump.
rm -f /home/daviseib/.minecraft/mods/velo-client-*.jar
cp "$JAR" "$DEST"

echo "Deployed $(basename "$JAR") -> $DEST"

rm -f /home/daviseib/.minecraft/mods/velo-addons-*.jar
if [[ "$DEPLOY_ADDONS" == 1 ]]; then
	# The Addons (Velo+) are built from the private submodule src/addon - skipped when it isn't checked out.
	ADDONS_JAR=$(ls -t versions/26.2/build/libs/velo-addons-*.jar 2>/dev/null | grep -v sources | grep -v -- "-dev+" | head -1 || true)
	if [[ -n "$ADDONS_JAR" ]]; then
		cp "$ADDONS_JAR" "/home/daviseib/.minecraft/mods/$(basename "$ADDONS_JAR")"
		echo "Deployed $(basename "$ADDONS_JAR") (Velo+ add-on) -> /home/daviseib/.minecraft/mods/"
	else
		echo "No Velo Client Addons built (src/addon submodule not checked out) - skipped"
	fi
fi
# Also into the Velo launcher's "asteriasmp" profile. The launcher rewrites the profile's velo-client jar on every
# launch from updates/gamejars/26.2.jar (when cache.properties' version is at least the launcher's), so the dev jar
# goes there too; the addons go in as dev-velo-addons-26.2.jar, a name the launcher's addon sync leaves alone.
PROFILE_MODS="$HOME/.velo-client/instances/19328a5f-4795-4ebf-953e-9fd951c98611/mods"
GAMEJARS="$HOME/.velo-client/updates/gamejars"
if [[ -d "$PROFILE_MODS" ]]; then
	VERSION=$(basename "$JAR" | sed -E 's/^velo-client-([^+]+)\+.*/\1/')
	mkdir -p "$GAMEJARS"
	cp "$JAR" "$GAMEJARS/26.2.jar"
	echo "version=$VERSION" > "$GAMEJARS/cache.properties"
	rm -f "$PROFILE_MODS"/velo-client-*.jar "$PROFILE_MODS"/velo-addons-*.jar "$PROFILE_MODS"/dev-velo-addons-*.jar
	cp "$JAR" "$PROFILE_MODS/velo-client-26.2.jar"
	if [[ "$DEPLOY_ADDONS" == 1 && -n "${ADDONS_JAR:-}" ]]; then
		cp "$ADDONS_JAR" "$PROFILE_MODS/dev-velo-addons-26.2.jar"
	fi
	echo "Deployed to the launcher's asteriasmp profile ($PROFILE_MODS, version=$VERSION in gamejars)"
fi
# Every other launcher profile and Minecraft version too (owner, 2026-11-06: "really in my launcher, not just one dev
# profile"): each version's jar into the launcher's cache, and into every profile's mods folder for its version.
if [[ -d "$GAMEJARS" ]]; then
	VERSION=${VERSION:-$(basename "$JAR" | sed -E 's/^velo-client-([^+]+)\+.*/\1/')}
	for VDIR in versions/*/; do
		V=$(basename "$VDIR")
		# exactly this build's jar - build/libs keeps every old version too (0.8.2 ...), never pick by pattern alone
		VJAR="${VDIR}build/libs/velo-client-${VERSION}+${V}.jar"
		[[ -f "$VJAR" ]] && cp "$VJAR" "$GAMEJARS/$V.jar"
	done
	# 1.8.9 is its own Ornithe build (legacy/) - into the cache as gamejars/1.8.9.jar like the launcher bundles it
	(cd legacy && ./gradlew build -q)
	LEGACY_JAR=$(ls -t legacy/build/libs/velo-client-*+mc1.8.9.jar 2>/dev/null | grep -v sources | head -1 || true)
	[[ -n "$LEGACY_JAR" ]] && cp "$LEGACY_JAR" "$GAMEJARS/1.8.9.jar"
	for INST in "$HOME"/.velo-client/instances/*/; do
		[[ -f "$INST/instance.json" && -d "$INST/mods" ]] || continue
		V=$(python3 -c "import json,sys; print(json.load(open(sys.argv[1])).get('mcVersion',''))" "$INST/instance.json" 2>/dev/null)
		VJAR="versions/$V/build/libs/velo-client-${VERSION}+${V}.jar"
		[[ -f "$VJAR" ]] || VJAR=""
		[[ "$V" == "1.8.9" && -n "${LEGACY_JAR:-}" ]] && VJAR="$LEGACY_JAR"
		OLD=$(ls "$INST/mods" | grep -E '^velo-client.*\.jar$' | head -1)
		[[ -n "$VJAR" && -n "$OLD" ]] && cp "$VJAR" "$INST/mods/$OLD"
	done
	echo "Deployed every version into the launcher's cache and every profile's mods folder"
fi

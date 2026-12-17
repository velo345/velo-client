#!/usr/bin/env bash
# One-command stages of a normal release (written for 1.6.0, works for any version in stonecutter.properties.toml).
# Everything that can be prepared is already prepared: production jars, server jar, release notes (news/posts/<v>/),
# trailer upload. Then, on "go":
#
#   tools/release/go.sh check      verify that everything is in place (touches nothing)
#   tools/release/go.sh release    tag v<v>, push the tag (CI builds the installers) and create the GitHub release with
#                                  the jars + server jar + legacy mod (the CI attaches .exe/.deb/.tar.gz/.dmg later)
#   tools/release/go.sh ci         wait for the installer CI, list what it attached and check it against the engine mode
#   tools/release/go.sh engine [java|both|native] [release|tester]
#                                  show / flip THE launcher switch (tools/release/launcher-engine.json; docs/rust-launcher-switch.md)
#   tools/release/go.sh park       mode native / both: keep the OTHER engine's installers on the server (dl/java/v<v>/ resp. dl/native/v<v>/)
#   tools/release/go.sh mirror     copy every asset to the Velo server (dl/v<v>/) + verify the download links
#   tools/release/go.sh policy     show what the server tells launchers now (minimum / message / engine / testerEngine); the flip itself
#                                  is the staff panel (Updates > Launcher engine) - docs/rust-launcher-release-checklist.md
#   tools/release/go.sh addons     publish the Velo+ add-ons (private repo) and sync the server
#   tools/release/go.sh site       bump velo-site/site.config.json, deploy the website, commit + push the bump
#
# Owner posts: news/posts/<v>/ (import in the launcher's News editor) and news/posts/<v>/discord.md.
# NEVER attach velo-addons jars to the public release. No Co-Authored-By in commits (see memory).
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
V=$(grep -E '^mod\.version' stonecutter.properties.toml | sed -E 's/.*"([^"]+)".*/\1/')
REPO=velo345/velo-client
TAG="v$V"
NOTES="news/posts/$V/github-release.md"
LEGACY=$(ls "$HOME"/.cache/velo-dl/v*/velo-client-1.2.0+mc1.8.9.jar 2>/dev/null | tail -1)
SERVER_JAR=$(ls server/build/libs/*.jar 2>/dev/null | grep -v -- "-plain" | head -1 || true)
VERSIONS=(1.21.1 1.21.4 1.21.10 1.21.11 26.1 26.2 26.3 26.4)

# THE switch: java | both | native (tools/release/launcher-engine.json), read by the CI decide jobs and by this script
ENGINE_FILE=tools/release/launcher-engine.json
engine_of() { python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))[sys.argv[2]])' "$ENGINE_FILE" "${1:-release}"; }
MODE=$(engine_of release)
ASSETS="python3 tools/release/release_assets.py"

jars() { for v in "${VERSIONS[@]}"; do echo "versions/$v/build/libs/velo-client-$V+$v.jar"; done; }

check() {
	local bad=0
	for j in $(jars); do [[ -f "$j" ]] || { echo "MISSING $j"; bad=1; }; done
	[[ -f "$LEGACY" ]] || { echo "MISSING legacy mod $LEGACY"; bad=1; }
	[[ -n "$SERVER_JAR" && -f "$SERVER_JAR" ]] || { echo "MISSING server jar (./gradlew :server:shadowJar)"; bad=1; }
	[[ -f "$NOTES" ]] || { echo "MISSING $NOTES"; bad=1; }
	[[ -f "news/posts/$V/post.json" && -f "news/posts/$V/discord.md" ]] || { echo "MISSING news bundle"; bad=1; }
	if git ls-remote --exit-code --tags origin "refs/tags/$TAG" >/dev/null 2>&1; then echo "TAG $TAG already exists on origin"; bad=1; fi
	git fetch -q origin
	[[ "$(git rev-parse HEAD)" == "$(git rev-parse origin/main)" ]] || { echo "HEAD is not origin/main (push first)"; bad=1; }
	[[ -z "$(git status --porcelain --untracked-files=no)" ]] || { echo "tracked files have uncommitted changes:"; git status --short --untracked-files=no; bad=1; }
	# a release with a trailer: every media link in the Discord text must answer
	for m in $(grep -oE 'https://velo-client\.com/dl/media/[^ )>]+' "news/posts/$V/discord.md" 2>/dev/null || true); do
		curl -sfI "$m" >/dev/null || { echo "media link is down: $m"; bad=1; }
	done
	# art that left the jars (wings, pets, emotes, title, skyboxes): manifests current, nothing bundled, all on the live server
	python3 tools/assets/remote_assets.py --check || bad=1
	python3 tools/assets/remote_assets.py --live https://api.velo-client.com || bad=1
	for u in https://api.velo-client.com/v1/update-policy; do curl -sf "$u" >/dev/null || { echo "$u is down"; bad=1; }; done
	# the Java zips are named after launcher/build.gradle's launcherAppVersion, the native ones after the tag: they must be the same
	LV=$(grep -E '^def launcherAppVersion' launcher/build.gradle | sed -E 's/.*\?: "([^"]+)".*/\1/')
	[[ "$LV" == "$V" ]] || { echo "launcher/build.gradle launcherAppVersion is '$LV', the release is $V (bump it: the Java and native zips would get different names)"; bad=1; }
	case "$MODE" in java|both|native) echo "launcher engine mode: $MODE (tester: $(engine_of tester))" ;; *) echo "bad engine mode '$MODE' in $ENGINE_FILE"; bad=1 ;; esac
	[[ $bad == 0 ]] && echo "all in place for $TAG" || { echo "NOT READY"; return 1; }
}

release() {
	check
	git tag "$TAG"
	git push origin "$TAG"
	local assets=($(jars) "$LEGACY" "$SERVER_JAR")
	gh release create "$TAG" --repo "$REPO" --latest --title "Velo Client $V" --notes-file "$NOTES" "${assets[@]}"
	echo "release created; CI is attaching the installers (10-20 min): tools/release/go.sh ci"
}

ci() {
	local id
	id=$(gh run list --repo "$REPO" --workflow "Package Launcher" --limit 1 --json databaseId -q '.[0].databaseId')
	gh run watch "$id" --repo "$REPO" --exit-status
	gh release view "$TAG" --repo "$REPO" --json assets -q '.assets[] | "\(.size)\t\(.name)"'
	# every file the mode promises is there, no installer an updater could mistake for the other engine's
	gh release view "$TAG" --repo "$REPO" --json assets > "${TMPDIR:-/tmp}/release-assets-$V.json"
	$ASSETS check --version "$V" --mode "$MODE" --json "${TMPDIR:-/tmp}/release-assets-$V.json"
}

mirror() {
	tools/release/mirror_release.sh "$V"
	for f in $($ASSETS expected --version "$V" --mode "$MODE" | grep -v AppImage) "velo-client-$V+26.2.jar"; do
		code=$(curl -s -o /dev/null -w "%{http_code}" -I "https://velo-client.com/dl/$TAG/$(printf %s "$f" | sed 's/+/%2B/g')")
		echo "$code $f"
	done
	curl -s https://velo-client.com/dl/releases.json | grep -c "\"$TAG\"" | sed 's/^/releases.json mentions the tag: /'
}

# Keeps the installers the release does NOT carry (see release_assets.py): mode native -> the Java ones (the way back), mode both -> the
# native ones (testers / opt-ins). From the workflow artifacts of the tag's run. Never part of the GitHub release, never mirrored by
# mirror_release.sh (it only prunes v*/ folders), so a rollback installer is always at https://velo-client.com/dl/java/v<v>/.
park() {
	local id name dir pat target=${PARK_TARGET:-velo-brand}
	[[ "$MODE" == java ]] && { echo "mode java: nothing to park"; return 0; }
	id=$(gh run list --repo "$REPO" --workflow "Package Launcher" --limit 1 --json databaseId -q '.[0].databaseId')
	if [[ "$MODE" == native ]]; then name=java; pat='velo-client-launcher-*'; else name=native; pat='velo-client-native-final-*'; fi
	dir=$(mktemp -d); trap 'rm -rf "$dir"' RETURN
	gh run download "$id" --repo "$REPO" --pattern "$pat" --dir "$dir"
	# the Java artifacts hold the whole jpackage-dist (zips are on the release already): installers only
	find "$dir" -type f \( -name '*.exe' -o -name '*.deb' -o -name '*.dmg' -o -name '*.tar.gz' -o -name '*.AppImage' \) -print0 | xargs -0 -r -I{} cp {} "$dir/"
	ssh "$target" "mkdir -p /var/www/velo-client.com/dl/$name/v$V"
	find "$dir" -maxdepth 1 -type f \( -name '*.exe' -o -name '*.deb' -o -name '*.dmg' -o -name '*.tar.gz' -o -name '*.AppImage' \) -exec rsync -t --chmod=F664 {} "$target:/var/www/velo-client.com/dl/$name/v$V/" \;
	echo "parked the $name installers at https://velo-client.com/dl/$name/v$V/"
}

# THE switch. go.sh engine -> shows it; go.sh engine native [tester] -> sets it (a commit and a tag decide, nothing else).
engine() {
	if [[ $# -eq 0 ]]; then cat "$ENGINE_FILE"; return; fi
	local value=$1 which=${2:-release}
	[[ "$value" =~ ^(java|both|native)$ && "$which" =~ ^(release|tester)$ ]] || { echo "usage: go.sh engine [java|both|native] [release|tester]"; return 1; }
	python3 - "$ENGINE_FILE" "$which" "$value" <<'PY'
import json, sys
path, which, value = sys.argv[1:]
d = json.load(open(path)); d[which] = value
json.dump(d, open(path, "w"), indent=2); open(path, "a").write("\n")
PY
	echo "$which engine -> $value (commit $ENGINE_FILE, then tag as usual)"
}

policy() { curl -sf https://api.velo-client.com/v1/update-policy | python3 -m json.tool; }

addons() { python3 tools/release/publish_addons.py; }

site() {
	python3 - "$V" "$MODE" <<'PY'
import json, sys, datetime
v, mode = sys.argv[1], sys.argv[2]
p = "velo-site/site.config.json"
d = json.load(open(p))
r = d["release"]
today = datetime.date.today()
r["version"] = v
if mode == "native":
    # the native launcher's installers carry the Java build's names, except that the WiX .exe does not exist any more: the Windows
    # button is the Inno Setup one (release_assets.py native_installers); the tarball unpacks to velo-client-launcher/velo-launcher
    r["launcherExe"] = f"Velo-Client-Setup-{v}.exe"
    r["launcherTarRun"] = "./velo-client-launcher/velo-launcher"
else:
    r["launcherExe"] = f"Velo.Client.Launcher-{v}.exe"
    r["launcherTarRun"] = './"Velo Client Launcher/bin/Velo Client Launcher"'
r["installerExe"] = f"Velo-Client-Setup-{v}.exe"   # the website's big Windows button
r["launcherDeb"] = f"velo-client-launcher_{v}_amd64.deb"
r["launcherTar"] = f"velo-client-launcher-{v}-linux-x64.tar.gz"
r["launcherDmgArm"] = f"velo-client-launcher-{v}-macos-arm64.dmg"
r["launcherDmgX64"] = f"velo-client-launcher-{v}-macos-x64.dmg"
r["date"] = today.isoformat()
r["datePretty"] = today.strftime("%b %-d, %Y")
json.dump(d, open(p, "w"), indent=2, ensure_ascii=False)
open(p, "a").write("\n")
print("site.config.json ->", v)
PY
	velo-site/deploy.sh velo-brand
	git add velo-site/site.config.json
	git commit -q -m "Website: Velo Client $V download links"
	git push origin main
}

case "${1:-check}" in
	check) check ;;
	release) release ;;
	ci) ci ;;
	engine) shift; engine "$@" ;;
	park) park ;;
	mirror) mirror ;;
	addons) addons ;;
	site) site ;;
	policy) policy ;;
	*) sed -n 2,16p "$0"; exit 1 ;;
esac

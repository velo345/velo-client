#!/usr/bin/env bash
# Runs the lyrics romanizer check (tools/lyrics/RomanizerCheck.java) with plain javac/java - no Gradle, no Minecraft.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac -encoding UTF-8 -d "$out" "$root/src/client/java/net/veloclient/velo/client/lyrics/Romanizer.java" "$root/tools/lyrics/RomanizerCheck.java"
java -Xmx64m -cp "$out:$root/src/client/resources" net.veloclient.velo.client.lyrics.RomanizerCheck

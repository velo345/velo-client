#!/bin/bash
# Offline voice-chain bench: synthetic mic -> VoiceProcessor -> Opus -> VoiceSpeaker -> mix, measured numerically.
# No game, no audio device, no Gradle. Usage: tools/voice/run-bench.sh [extra bench args]
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
V="$ROOT/src/client/java/net/veloclient/velo/client/voice"
OUT="${VELO_BENCH_OUT:-/tmp/claude-1000/s/134961313729/scratchpad/velo-voice-bench}"
rm -rf "$OUT"; mkdir -p "$OUT"
OAL=$(ls ~/.gradle/caches/modules-2/files-2.1/org.lwjgl/lwjgl-openal/3.4.3/*/lwjgl-openal-3.4.3.jar | head -1)
LWJGL=$(ls ~/.gradle/caches/modules-2/files-2.1/org.lwjgl/lwjgl/3.4.3/*/lwjgl-3.4.3.jar | head -1)
G=~/.gradle/caches/modules-2/files-2.1
GSON=$(ls $G/com.google.code.gson/gson/2.10.1/*/gson-2.10.1.jar | head -1)
SLF=$(ls $G/org.slf4j/slf4j-api/2.0.17/*/slf4j-api-2.0.17.jar | head -1)
NAT="$(ls $G/org.lwjgl/lwjgl-openal/3.4.3/*/lwjgl-openal-3.4.3-natives-linux.jar | head -1):$(ls $G/org.lwjgl/lwjgl/3.4.3/*/lwjgl-3.4.3-natives-linux.jar | head -1)"
CP="$ROOT/libs/concentus-1.0.2.jar:$OAL:$LWJGL:$GSON:$SLF:$NAT"
SRC=$(ls -d "$V"/AudioIo.java "$V"/VoiceChat.java "$V"/VoiceConnection.java "$V"/VoiceCrypto.java "$V"/VoicePlayback.java "$V"/VoiceProcessor.java "$V"/VoiceSpeaker.java "$V"/VoiceConfig.java "$V"/VoiceMixer.java "$V"/dsp/*.java 2>/dev/null || true)
javac -d "$OUT" -cp "$CP" $SRC "$HERE/stub/net/veloclient/velo/config/ConfigManager.java" "$HERE/stub/net/veloclient/velo/config/VeloPaths.java" "$HERE/VoiceBench.java" "$HERE/EndToEnd.java" "$HERE/LiveSettingsCheck.java"
if [ "$1" = "live" ]; then
  java -Dvelo.bench.config="$OUT/cfg" -cp "$OUT:$CP" net.veloclient.velo.client.voice.LiveSettingsCheck
elif [ "$1" = "e2e" ]; then
  # the real OpenAL playback, written to a file by OpenAL Soft's wave backend (no sound card, no sound)
  shift
  printf '[general]\ndrivers=wave\nfrequency=48000\nchannels=stereo\nsample-type=int16\n[wave]\nfile=%s/out.wav\n' "$OUT" > "$OUT/alsoft.conf"
  ALSOFT_CONF="$OUT/alsoft.conf" ALSOFT_DRIVERS=wave java -cp "$OUT:$CP" net.veloclient.velo.client.voice.EndToEnd "$OUT" "${1:-36}" "${2:--58}"
else
  java -cp "$OUT:$CP" net.veloclient.velo.client.voice.VoiceBench "$@"
fi

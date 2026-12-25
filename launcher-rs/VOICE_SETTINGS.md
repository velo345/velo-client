# Voice chat settings: the contract between the launcher and the game

Written by the game-side voice agent (Dec 2026). The launcher's Voice Chat settings section edits these keys; the
game re-reads them live (about every 200 ms), so a change in the launcher takes effect in a running game without a
restart. Change a key's meaning or name here first.

## Where

* Game: `~/.velo-client/config/voice.json` (`config/voice.json` under the Velo root, the same folder as the other
  module configs). Plain JSON, Gson camelCase, written atomically (write a temp file, rename it over).
* Launcher voice engine: `~/.velo-client/config/launcher-voice.json`. Use the SAME key names and meanings below, so
  one settings section can edit both files. Unknown keys must be kept untouched when rewriting a file (the game adds
  keys over time); missing keys mean the default.
* Edit rule: read the file, change only the keys you own, write it back atomically. Never write a partial file.

## Keys

| key | type | default | meaning |
|---|---|---|---|
| `enabled` | bool | true | party voice at all (join a party = in voice) |
| `muted` | bool | false | microphone muted |
| `deafened` | bool | false | hear nothing, say nothing (turns the mic off too) |
| `inputDevice` | string | `""` | microphone; `""` (or missing/null) = system default |
| `outputDevice` | string | `""` | speakers/headphones; `""` = system default |
| `inputVolume` | float | 1.0 | microphone gain 0..2 (1 = unchanged) |
| `outputVolume` | float | 1.0 | master volume of everybody 0..2 |
| `pushToTalk` | bool | false | true = push to talk, false = voice activity |
| `autoSensitivity` | bool | true | gate threshold follows the measured room noise (noise floor + 10 dB) |
| `threshold` | float | -45 | manual gate threshold in dBFS (-80..0), used when `autoSensitivity` is false |
| `noiseSuppression` | bool | true | spectral noise suppression on the microphone (fans, hiss, hum) |
| `echoCancellation` | bool | true | cancel the party's voices that leak from the speakers into the mic |
| `highPass` | bool | true | 90 Hz high-pass on the microphone (rumble, mains hum, DC offset) |
| `limiter` | bool | true | soft limiter on playback (loud settings never hard-clip) |
| `proximity` | bool | true | game only: 3D proximity (true) or hear the whole party everywhere (false) |
| `range` | float | 48 | game only: blocks at which a player fades out in 3D |
| `hudList` | bool | true | game only: small speaking list on the HUD |
| `playerVolume` | object | `{}` | uuid (32 hex, no dashes) -> 0..2 |
| `localMuted` | object | `{}` | uuid -> true: muted only on this PC |

The push-to-talk KEY is not in this file (key codes differ between GLFW and SDL); the game keeps its own binding.

## Device names

Names are the platform audio API's own: the game gets them from OpenAL Soft (`OpenAL Soft on Headset (USB)`), the
launcher from cpal (ALSA/PipeWire/WASAPI names). They rarely match exactly, so both sides match loosely: strip a
leading `OpenAL Soft on `, compare case-insensitively, accept "one contains the other", else fall back to the system
default. When the launcher writes a device name, write the plain cpal name.

## Live meaning

The game applies a changed device at once (reopens capture/playback), volumes and gate settings on the next 20 ms
frame. A game that starts without the file uses the defaults above.

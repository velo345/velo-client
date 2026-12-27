# Velo Client

Fabric client mod. One source tree for Minecraft 1.21.1–26.4 through Stonecutter (`versions/`), plus a separate 1.8.9 build in `legacy/`.
This repo is public: no secrets, personal data, player names or videos in commits, notes or logs.

## Commands
- Compile one version: `flock /tmp/velo-gradle.lock ./gradlew :<mc>:compileClientJava --offline --no-parallel --max-workers=1 -q`. Build versions one after another, never in parallel (memory).
- After changing a Studio shader: `python3 studio/shaders.py` (26.3+ needs the SPIR-V copies).
- Tester release: add `tester/builds/<version>.json` (format in `tester/builds/README.md`), then push the tag `tester-<version>`; CI builds and uploads it. Only when the owner asks.

## Conventions
- Short English imperative commit messages, no Claude attribution lines. Push only when asked.
- Feature copy is English. Do not credit competitor mods. No Minecraft item icons in the UI.
- YouTrack comments, updates and new issues need the owner's approval. Name bug reports by what they were, not by number.
- Do not say "fixed" for a version that was only compiled; say which versions were run.

## Running the game for tests
- Only headless (`kwin_wayland --virtual` in its own D-Bus session, under `flock /tmp/velo-ui.lock`), never on the owner's screen.
- Never `pkill kwin`: the desktop runs on it too. `pkill -f`/`pgrep -f` also match your own shell, so write patterns like `[a]sm.py`.
- Several sessions can share this worktree and the running game. Check for another active session before driving the game or writing to shared folders.

## Rewind Studio
- Editor for replays, 1.21.11+; older versions only have stubs. Plain Java without game types lives in `studio/java`, the bridge to the game in `src/client/java/.../devbuild/rewind/Studio*.java`. Keep that split: Stonecutter does not process `studio/java`.
- Test hook: start with `-Dvelo.studioTest=<dir>`, write commands (see `StudioTest.java`) into `<dir>/do`, read `<dir>/log`.
- Scripting API: start with `-Dvelo.rewindApi=<port>`; docs are written to `versions/<mc>/run/velo-rewind/AI.md`.
- Recordings only open in the Minecraft version they were made in.
- The API's sheet call is too slow for long projects. Export a 540p draft and tile it with ffmpeg instead.
- An export can, rarely, drop the world for a single frame (cause unknown). Check finished exports for one-frame dropouts and export the clip again.

## Promo videos
- 9:16, 1080x1920 at 60 fps, hook in the first second, few large words, no transition used twice, no vanilla particles.
- Show the real editor UI, recorded at 4K and cropped, never upscaled.
- The "Who" and "Players and mobs" lists show real player names: keep them out of the picture.
- Finished videos go to `.velo/artifacts/` (gitignored).

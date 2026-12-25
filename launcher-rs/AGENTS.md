> **How to run gates fast (2026-12-01, see gate/README-fast.md):** the gate scripts now build through `gate/lib/cargo-fast`
> (same arguments as cargo; it skips cargo - and its build lock - when the binary is up to date, otherwise runs real cargo).
> Use it in your own scripts too: `gate/lib/cargo-fast build -q -p velo-app` / `run -q -p velo-ui --example X -- args`.
> Build only the example you need (`--example X`), never `--examples`. Java reference outputs are cached
> (see README-fast.md; `VELO_GATE_NOCACHE=1` runs Java for real). `GATE_NO_FAST=1` = plain cargo. Same command lines, same output files.

# Rules for everyone porting the launcher (read fully before touching anything)

Goal (from the owner): rewrite the Java launcher in Rust **1:1** - every screen, dialog, behaviour, detail, easter
egg and mini game. No omissions inside your area. Never stub something silently: what you can't port, say so.

- Java source (read only): `/home/daviseib/Dokumente/VSCode/velo-vk/launcher/src/main/java/net/veloclient/launcher/`
- Rust workspace (here): `/home/daviseib/Dokumente/VSCode/velo-vk/launcher-rs/`
- Reference build of the Java launcher (read only, never modify): `~/.velo-client-dev/launcher-app/1.6.2.2/` (set `VELO_GATE_APP` to it; every gate script defaults to it)
  (`launcher.jar`, gson, javafx jars). JDK: `/usr/lib/jvm/java-25-amazon-corretto`.

## How to port
- Mirror the Java: same class, method and constant names (snake_case), so the two can be compared side by side.
  Each module starts with a short doc line saying which Java classes it mirrors. Comments sparse, only the "why".
- Same files on disk, same bytes, same URLs, same requests, same user-facing strings.
- **Check against Java** wherever a machine can: have Java and Rust do the same thing on the same input and compare
  (see `gate/data.sh` + `gate/Normalize.java`, `gate/launch.py` + `gate/Launch.java`). Put your gate in `gate/`.
- Already done (use it, don't redo it): `velo-core` has data basics, the whole game launch (identical command to Java
  on all versions), downloads, Modrinth client, mod metadata, memory planner, Java runtimes.

## Working next to other agents
- Edit only the crate(s) / paths in your task. Do not edit the root `Cargo.toml` (all members exist).
- Others edit other crates at the same time. Keep what you own compiling at all times (add a `pub mod` only once the
  file builds). If a build fails in code you don't own, wait a few minutes and retry; never fix others' files.
- Cargo: `~/.cargo/bin/cargo`, always `CARGO_BUILD_JOBS=4`, the shared target folder (don't set CARGO_TARGET_DIR), so
  builds queue instead of running out of memory (this PC has 15 GB). Debug builds for tests. **Never run Gradle.**
- **No git commands that change anything** (no add, commit, stash, checkout, reset). The coordinator commits.
- Disk: 48 GB free in total. Temporary files in your session scratchpad; large ones in
  `~/.cache/velo-rs-gate/<your area>/` (never /tmp, it's RAM).

## Safety rules (hard)
- No window may ever appear on the owner's screen. Draw offscreen where possible. Anything with a window:
  `env -u DISPLAY -u WAYLAND_DISPLAY -u DBUS_SESSION_BUS_ADDRESS flock /tmp/velo-gui.lock dbus-run-session -- kwin_wayland --virtual --xwayland --no-lockscreen --width 1920 --height 1080 --exit-with-session <script>`
  and as the FIRST line of that <script>: `dbus-update-activation-environment DISPLAY=:99 WAYLAND_DISPLAY=velo-bench-no-display XDG_DESKTOP_PORTAL_DIR=$HOME/.cache/velo-empty-portal`
  (else D-Bus-activated helpers like kwallet / the desktop portal pop prompts on the owner's real screen)
  then `~/.cache/velo-bench/bench/cleanup.sh`. Never start the owner's installed launcher.
- Never read, copy or print `account.json`, any token, passkey or `aiToken`. Tests use fake sessions in a throwaway
  home. Never sign in. Never POST/PUT/DELETE to Velo's servers or any live service; read-only GETs, sparingly.
- Java gates run with `-Duser.home=<throwaway>` and never write to `~/.velo-client` or `~/.velo-client-dev`.
- Never put the owner's name or e-mail in code, files or outgoing requests.
- Don't delete anything outside your own scratch folders. If a command is refused by a permission or safety check,
  do not work around it - leave it and report.
- Don't name or credit other launchers / clients in code or comments beyond what the Java code itself says.

## Your final report
Plain and short: Java classes ported, how each was checked (numbers), what is **not** ported or not verified, and
the public API others need.

# Switching the launcher from Java to Rust (the native launcher)

Status 2026-12-01: everything below is **written and dry-run, nothing is pushed, tagged, deployed or built in CI**. The Rust launcher
is still paused for real players (`docs/rust-launcher-parity.md`); this is the pipeline that makes the switch one decision per channel.
Verification: `tools/release/native-dry-run.sh` (section 6).

## 1. The switch

One committed file, `tools/release/launcher-engine.json`:

```json
{ "tester": "java", "release": "java", "appimage": false }
```

| value | what CI builds and attaches | what players get |
|---|---|---|
| `java` | only the Java launcher (today) | Java |
| `both` | Java launcher **and** the native zips (`-native-<platform>.zip`, 4 platforms); installers stay the Java ones | Java by default; the native build is staged and used only where the engine says `native` |
| `native` | the zips of both engines, the **native installers** under the Java installers' names (Setup .exe, .deb, .tar.gz, .dmg); Java installers are parked (`dl/java/`) | Java launchers hop into native, new installs are native |

`tools/release/go.sh engine [java|both|native] [release|tester]` shows or sets it. The CI `decide` jobs
(`package-launcher.yml`, `tester-build.yml`, `tester-build-native.yml`) read it at the tagged commit.

Why modes and not "always ship both": the two builds produce files with the **same name** (`Velo-Client-Setup-<v>.exe`,
`velo-client-launcher-<v>-linux-x64.tar.gz`, `...-macos-<cpu>.dmg`, `velo-client-launcher_<v>_amd64.deb`), and the updaters pick installers by
suffix and keep the **last** match (`UpdateService.check`, `update_service.rs`; the tester server picks the first). A release with both
engines' installers would give a random one, `gh release upload --clobber` and the tester server's `putFile` would overwrite one with the
other. So: **both zips always, exactly one engine's installers.** `tools/release/release_assets.py` is the one place that knows all names
(CI collect / select, `go.sh ci`, the dry run).

Tester builds hold both engines at all times: every native file has `-native` in its name (`velo-client-tester-<v>-native-<platform>.zip`,
`...-native-amd64.deb`, `...-native-linux-x64.tar.gz`, `...-native-macos-<cpu>.dmg`), the Java ones never do. `TesterService` tells them
apart (`newestInstaller("native-linux-deb")`, `builds()[].engines`). There is **no native Windows tester installer** (the Inno wizard has
no tester flavour; the Java tester's WiX installer is the first install and the app zip does the rest).

## 2. Which engine runs (both launchers, same files, never the network)

1. `-Dvelo.engine=java|native` / env `VELO_ENGINE` (this run only; the hand-back to Java sets `VELO_ENGINE=java` so the two never send each other back and forth),
2. the player's file `<root>/launcher-engine` containing `java` or `native` (`--engine=java|native|auto` on the command line writes / deletes it),
3. the server's last answer, cached in `<root>/launcher-engine-policy`: `GET /v1/update-policy` -> `engine` (public launcher) / `testerEngine` (Tester launcher),
4. `java`.

`<root>` = the launcher's data folder (`~/.velo-client`, `%APPDATA%\VeloClient`, `...Dev` for the tester). Rust: `velo-system/src/engine.rs`
(tests); Java: `launcher/.../launch/NativeHop.java`. Both write the cache when they read a policy answer (the Tester launchers do it in their
tester update check, which is the only check they run).

## 3. The hop

Java cannot `exec`, so the Java launcher **starts the native binary as a child process and ends**; the jpackage install stays where it is
(executable, JavaFX, the game's Java runtime). It is also the way back.

* **Download and unpack**: `NativeHop.stageAsync` (after the normal update check, only when the engine is native) and the Tester update
  (`TesterUpdate`, engine native) unpack `velo-client-launcher-<v>-native-<platform>.zip` into `<root>/launcher-native/<v>/` and point
  `launcher-native/current.txt` at it. **Separate folder on purpose**: `AppUpdate.cleanUp` deletes every other folder in `launcher-app/`.
  The unpack is the Rust updater's (`app_update::install_zip`) entry for entry: same safe-entry rules, manifest checks (`kind`, `javaFeature`,
  `platform`, `files`, `binary`, a Mac build must be a whole `.app`), executable bit on the binary. The dry run compares the two trees byte for byte.
* **Start**: `AppUpdate.hop` calls `NativeHop.hop(args)` first (before any window and before the single-instance lock). Engine native and
  `launcher-native/current.txt` valid and not older than the installed Java launcher: spawn `<binary> <args> --app-hop=<v> --installed-exe=<jpackage.app-path>
  -Dvelo.fromJava=true -Dvelo.installedJava=<java.home>`, write `booting-<v>`, end this JVM. Also from a Java version that was itself hopped into
  (an old installed launcher hops into the newest `-app-` zip, which has the bridge, which goes on to native; `AppUpdate.started()` is called so the old
  launcher's boot marker for that Java version is cleared).
* **Safety**: the Rust launcher clears `booting-<v>` when its window is up (`app_update::started`). Not shown within 90 s twice -> `failed-<v>` is
  written and Java starts again; a failed version is not downloaded again (`NativeHop.failed`).
* **The game's Java**: a jpackage install keeps its runtime in `runtime/` only on Windows (`lib/runtime` on Linux, `Contents/runtime/Contents/Home` on a
  Mac). The Java launcher therefore passes `-Dvelo.installedJava=<java.home>`; `app_update::dirs` uses it. Without it the Rust launcher finds no Java, its
  `javaFeature` is 0 and every update zip is refused.
* **Way back** (engine `java` while running as a hopped native launcher): `startup::run` -> `engine::hand_back` starts the Java launcher
  (`--installed-exe=`) with `VELO_ENGINE=java` and ends. A natively installed launcher (no Java install) has nothing to go back to: it stays native
  (rollback there = the Java installer, section 5).
* **After an installer upgrade** (native `.deb` / Inno over the Java install): the deb ships a wrapper at the old `bin/Velo Client Launcher` path, so old
  menu entries and a still-running old launcher's "restart after update" work. The Inno installer removes the Java files (`RemoveJavaLauncher`).

## 4. Server (source only, **not deployed**)

* `GET /v1/update-policy` now also answers `engine` and `testerEngine` (`"java"` default, `"native"`). Old launchers ignore the fields.
* `POST /v1/admin/update-policy` (owner session / staff panel) accepts `engine` and `testerEngine`; **only the engines named in the post change** (the panel's
  old form posts `minimum` + `message` and cannot flip the switch back), `""` clears one, anything but `java|native` is refused with 400.
* Tester builds: `GET /v1/tester/builds` lists `engines: {java: [platforms], native: [platforms]}` per build; `newestInstaller` / `/v1/tester/get?os=` /
  the Discord `/tester` links have `native-windows|mac-arm|mac-intel|linux-deb|linux-tar` keys next to the Java ones, and the Java keys never answer with a
  native file.
* Tests: `server/src/test/java/net/veloclient/server/LauncherEngineTest.java` (run without Gradle: `tools/release/server-tests.sh [TestClass...]`).
* The staff panel has **no UI** for the two fields yet; until it has, flip them with the call in step B3.

## 5. Ordered steps

Nothing here has been run. "You" = the owner.

### A. Tester first
1. Commit this work (Java bridge, server, Rust, workflows, scripts). Deploy the server (`deploy-server.sh`; the new fields are inert until set).
2. `tools/release/native-dry-run.sh` (must be green), then `tools/release/go.sh engine both tester`, commit.
3. Write `tester/builds/<v>.json` and push the tag `tester-<v>` as usual. Two workflows run: `Tester Build` (Java, now with the bridge) and `Tester Build (native)`
   (native zips, .deb, tarball, .dmg to the same private server folder). Check `GET /v1/tester/builds`: `engines.native` lists all four platforms.
4. The Java Tester launchers update to the bridge build through the Testing page (still Java: the policy says `java`).
5. Flip the testers: `POST /v1/admin/update-policy {"testerEngine":"native"}` with your owner session. Each Tester launcher caches it at its next tester check,
   unpacks `-native-<platform>.zip` into `launcher-native/` and **hops on its next start**. Watch `updates/update.log` (`[native]`, `[native-hop]`) and the
   server's tester overview.
6. Do the real-machine list of `launcher-rs/PLATFORMS.md` section 5 (Windows 10/11, macOS arm64 + Intel, Linux) **through this hop**, and the new items:
   Windows: the child starts without a console; macOS: the hop's `.app` shows the Velo Dock icon; Linux: `.deb` over the Java Tester `.deb` keeps one package.
7. Happy: `go.sh engine native tester`, commit; from the next tag only the native Tester launcher is built (the Java workflow is skipped; the native one also uploads mod jars + notes).
   **Do this only after at least one `both` build reached the testers** - the bridge is a Java release and must be installed before a launcher can hop.

### B. Release
1. Release N in mode `both`: `go.sh engine both release`, commit, then the usual `go.sh check / release / ci / mirror / addons / site`. `go.sh ci` runs
   `release_assets.py check --mode both` on the real asset list; the release carries the Java installers and all eight zips. `go.sh park` keeps the native
   installers at `dl/native/v<N>/` (for opt-ins and your tests). Everyone's installed Java launcher updates to N through its `-app-` zip, **which is what brings
   the bridge**. Engine is still `java` for everyone.
2. Soak N. Opt in on your own machines: write `native` into `<root>/launcher-engine` (or start the Java launcher with `--engine=native`).
3. The switch for everyone (no new release needed): `POST /v1/admin/update-policy {"engine":"native"}`. Every launcher with the bridge stages the native zip of the
   current release in the background at its next update check (only then; `release.nativeZip`) and hops at its next start. Players on pre-bridge launchers get
   the bridge by the normal update first.
4. Release N+1 in mode `native`: `go.sh engine native release`, commit, release as usual. Website / AUR / `.deb` now point at the native installers
   (`go.sh site` writes `Velo-Client-Setup-<v>.exe` for the Windows button; `tools/release/update_aur.sh <v>` picks `packaging/aur-native` by itself; publish that PKGBUILD).
   `go.sh park` stores the **Java** installers at `dl/java/v<N+1>/`.
5. Later, when no Java launcher is left in the field: stop building Java (`launcher/`), keep `NativeHop` until then.

### C. Rollback (cheapest first)
1. **Server**: `POST /v1/admin/update-policy {"engine":"java"}` (or `testerEngine`). Hopped launchers cache it at their next update check and **the start after that
   runs Java** (`engine::hand_back`). Nothing is deleted: `launcher-native/` stays, so flipping forward again is instant.
2. **One player**: `<root>/launcher-engine` = `java`, or start with `--engine=java`; `auto` deletes the file. The file beats the server.
3. **A bad build**: `failed-<v>` falls back to Java by itself after two starts without a window; release N+1 in mode `both` (or `java`) stops shipping natively.
4. **A natively installed player** (fresh native install, no Java launcher on the machine): the server flip cannot help. Give them the Java installer from
   `https://velo-client.com/dl/java/v<v>/` (mode `native` parks it there; `mirror_release.sh` prunes only `v*/` folders) or from the last Java GitHub release.
   The Java app zip is not enough there: a native install has no JavaFX files. The installers install over each other (same Inno `AppId`; the `.deb` has the same package name).
5. **Everything**: `go.sh engine java release` and release again; the Java installers are the release assets again.

## 6. What is verified how (and what is not)

`tools/release/native-dry-run.sh` (about 2 minutes; stand-in executables from Zig, scratch `~/.cache/velo-rs-gate/pipeline/`; no Gradle, git write, push, CI, deploy,
window, real install or server) - 111 checks:

| Step | What it proves | How |
|---|---|---|
| names | the three modes list exactly the right files; the wrong ones (Java installer in a native release, missing zip) are refused; what each OS's installer picker would take; tester names never collide | `release_assets.py` against itself and the pickers' rules |
| server | policy engine fields (default, persistence, old file, partial post, bad value), tester build engines, installer families | `LauncherEngineTest` + `PlusFeaturesTest` through `tools/release/server-tests.sh` |
| package | `package-native.sh` for 4 platforms + tester flavour, `package-native-linux.sh` (`.deb` name / version / files / wrapper / desktop entry, AppDir), `collect` final names, zip manifests agree with names and contents | the real scripts, `dpkg-deb`, `release_assets.py` |
| rust | `app_update::install_zip` takes every platform's zip and stages it | `native_zip_check` pretending to be each system |
| bridge | the Java `NativeHop` unpacks every zip to the **same bytes, modes and `current.txt` as Rust**; unsafe entries skipped; wrong Java / platform / kind / missing file refused | `gate/pipeline/PipelineGate.java` over the 1.6.2.2 reference jar, tree compare |
| hop | precedence flag > file > policy > java, `--engine=`, `VELO_ENGINE`, failed / booting markers, stale native, not installed, nothing staged; the child gets `--app-hop`, `--installed-exe`, `-Dvelo.fromJava`, `-Dvelo.installedJava` | `NativeHop.hop` really spawning a stand-in script |
| engine | Rust precedence, `--engine`, hand-back arguments, Java install's runtime path (Linux / Mac) | cargo unit tests |
| updaters | for a release in mode both and in mode native, from GitHub's list and from the mirror's `releases.json` (made by `mirror_releases_json.py`): the **Java launcher in the field (1.6.2.2) and the Rust one agree**, pick the expected installer per OS, each downloads its own zip and unpacks it; tester build with both families; policy with the new fields | `gate/system` fake update server, `gate/pipeline/run.py` scenarios |

Also: `cargo check --all-targets` green; `gate/platforms/check.sh windows` (the `#[cfg(not(unix))]` hand-back compiles for `x86_64-pc-windows-msvc`); the full `gate/system/run.py`:
185 same, 1 different - `crash-windows-driver-name` (`native_crash.rs` reports Windows driver names again that `docs/rust-launcher-parity.md` says were removed for 1:1; not part of this work).
`gate/system`'s tester scenarios now drop the `/v1/update-policy` request from the compared list: the Rust tester check and the new Java bridge fetch the policy (for `testerEngine`), the
1.6.2.2 reference does not.

**Not verified** (needs CI or real machines): the CI workflows themselves (YAML parsed, never run: reusable-workflow `uses:` with `secrets: inherit`, artifact merge,
`gh release upload` before the release exists - the same race the Java attach step has), Inno Setup compile, `hdiutil` dmg, notarisation, appimagetool (needs the repo variables
`APPIMAGETOOL_URL` + `APPIMAGETOOL_SHA256`; without them no AppImage), a real `apt install ./new.deb` over the Java package, the AUR build, the hop on a real jpackage install on
all three systems (Windows child without console, macOS Dock / LaunchServices, Linux), a Java launcher on Windows with `inheritIO` from `javaw`, the server on the live system, the Discord bot with the new link keys.

## 7. Risks

* **The bridge is a Java release.** Nothing hops until launchers have it. Release N (`both`) must go out and be installed before the policy flip.
* **Same names** for the two engines' installers: the guard is the mode, not the name. A hand-made `gh release upload` of a native installer into a `both` release
  silently becomes the update fallback of old Java launchers. Use CI / `release_assets.py select`; `go.sh ci` re-checks the asset list.
* **Windows WiX (non-Inno) installs** have no native installer to fall back to in mode `native`: they convert only through the bridge hop.
* **The hop runs the native binary beside a Java install.** First-hop problems are limited by the boot markers (2 x 90 s, then Java), but a launcher that crashes
  after its window opens is not caught; the server flip is the answer.
* **A natively installed launcher cannot roll back by itself** (section 5.C.4). Native-only installs start in mode `native`; mode `both` keeps them out of the website.
* **A server flip is only seen at the next update check** (start and every few hours), then takes effect at the start after.
* **The policy answer is cached per machine**; a machine that never reaches the server keeps its last engine (default `java`).
* Native deb `Depends` are derived from the crates' needs, unproven on a clean Ubuntu / Debian; the Java deb needed GTK, this one does not.
* **Windows: restart after an installer fallback in mode native.** The update script relaunches `Velo Client Launcher.exe` (the Java exe's path, also a hopped native
  launcher's `--installed-exe`), and the Inno script's `RemoveJavaLauncher` deletes that file on the upgrade: no automatic restart after an installer-based upgrade.
  The zip route (no installer) is unaffected. `packaging/windows/velo-setup.iss` carries someone else's uncommitted changes, so it was not touched; a `[Run]` entry for
  silent installs (or keeping a tiny `Velo Client Launcher.exe` stub, like the deb's `bin/` wrapper) is the open item for whoever owns that file.
* A second start of the launcher while the first runs used to leave the hop's `booting-<v>` marker behind (two such clicks, 90 s apart, would have marked a working
  native version failed); `app_update::already_running` clears it now (no test: it needs a live second instance). The Java `AppUpdate` has the same pattern for its own hops.
* `gate/pipeline` does not compare the Rust policy cache file (`both_sides` leaves the tree out): it is covered by the engine unit tests only.
* The staff panel has no engine fields; the Discord bot may ignore the new `native-*` tester link keys.
* `gate/system` still compares against the 1.6.2.2 reference jar, which has no bridge: the new Java code is covered by `gate/pipeline`, not by that differential.

## 8. Files

Server: `UpdatePolicy.java`, `PlusFeatureRoutes.java`, `TesterService.java`, `TesterRoutes.java`, `LauncherEngineTest.java`. Java launcher: `launch/NativeHop.java` (new),
`AppUpdate.java`, `UpdateService.java`, `TesterUpdate.java`, `LauncherApp.java` (one line). Rust: `velo-system/src/engine.rs` (new), `app_update.rs` (`dirs_with`), `startup.rs`,
`update_service.rs` (policy fields + cache), `tester_update.rs`, `launcher-rs/packaging/package-native.sh` (names, tarball folder, icon), `package-native-linux.sh` (new: .deb, AppDir).
CI: `package-launcher.yml` (decide, native call, attach-native, mode-aware Java attach), `package-launcher-native.yml` (`workflow_call`, collect, final artifacts, Linux packages),
`tester-build.yml` (decide, skipped in native), `tester-build-native.yml` (new). Tools: `tools/release/{launcher-engine.json, release_assets.py, mirror_releases_json.py, native-dry-run.sh,
server-tests.sh, go.sh, update_aur.sh, mirror_release.sh}`, `packaging/aur-native/PKGBUILD`, `launcher-rs/gate/pipeline/{run.py, PipelineGate.java}`.

# Switching the launcher from Java to Rust (the native launcher)

Status 2026-12-01 (second round): everything below is **written, dry-run and run once end to end offline; nothing is pushed, tagged, deployed or built in CI**.
**Decision: the next release ships in mode `native`** (`"release": "native"`, `"tester": "both"` in `tools/release/launcher-engine.json`), with the server flag
flipped to `native` after the release is verified. The exact ordered commands, checks and rollbacks are in **`docs/rust-launcher-release-checklist.md`**;
this document is the reference behind them. Verification: `tools/release/native-dry-run.sh` (section 6) and `launcher-rs/gate/pipeline/e2e.py` (section 6, the real run).

**Why `native` straight away (and not `both` first):** the bridge (`launch/NativeHop.java`) is a Java release either way, so release N is the one that
brings it, in the Java app zip, to every old launcher. Mode `native` costs nothing extra for them (they take zips, which are attached in every mode) and
makes everything that is not a zip native at once: the website, the AUR package, the `.deb` / `.dmg` / `.tar.gz`, and the update **fallback installer**
(other Java runtime, pre-1.4.2 launchers, Windows installer path). Mode `both` would leave all of those Java, convert nobody by itself, and need a second
release (mode native) for the same result. The safety net moves from "a release in between" to: the tester round first (checklist section 1, a hard gate on
real Windows / macOS), the server flag (the kill switch, flipped only after the release is verified), the Java launcher's start watching (instant crash and
90 s boot markers) and the parked Java installers (`dl/java/`).

**Game jars (2026-12-05):** release zips and installers no longer carry the seven ~55 MB Velo mod jars (only the 0.7 MB 1.8.9 one).
The native launcher downloads a version's jar on its first Play (`velo-system game_jars::ensure`: mirror `releases.json` first,
GitHub after, resumable, SHA-256 checked, into `updates/gamejars`, one version per `jar.<mc>` entry in `cache.properties`) and
prefetches the last played version 8 s after every start. So every release MUST attach `velo-client-<v>+<mc>.jar` for every
version in `versions/` and run `mirror_release.sh`. The Java app zip still bundles all jars (~360 MB): `-PgameJars=legacy`
(slim-updates branch) would make it ~30 MB, but the Java launcher can't download a missing jar and players run Java until the
engine flag flips, so it is the owner's call (e.g. flip the flag right at release). Tester builds bundle everything.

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
* **Safety**: after starting the child, `NativeHop.hop` watches it for 1.5 s (the parent has no window yet, so this costs nothing visible): a child that already ended with a
  non-zero code (missing system library, wrong OS) means *this* start goes on as the Java launcher, and the second such start writes `failed-<v>` at once. (Exit 0 = the
  single-instance hand-over to a launcher that is open already.) The Rust launcher clears `booting-<v>` when its window is up (`app_update::started`). Not shown within 90 s twice -> `failed-<v>` is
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
* The staff panel (`panel/`, Updates page) has a **Launcher engine** card (Players / Testers: Java or New launcher). It posts only the engine fields; the
  "Required update" form posts only `minimum` + `message`. **A post keeps every field it does not name** (`UpdatePolicy.post`, tested: an engine flip never clears
  a forced update). Deploy the panel jar (separate service) with the server.
* The Discord `/tester` answer lists the native installers as a second message ("New launcher") next to the Java ones.

## 5. Ordered steps

**`docs/rust-launcher-release-checklist.md`** has them (what to run, in which order, how to verify, how to roll back at each point). Shape: tester round
(`tester: both`, flip `testerEngine`, real-machine gate) -> release N in mode `native` (`go.sh release / ci / park / mirror / AUR / addons / site`) -> flip
`engine` in the panel -> optionally force with `minimum`. The rollback ladder (the part worth knowing by heart):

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
window, real install or server) - 113 checks:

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

**End to end, once** (`launcher-rs/gate/pipeline/e2e.py`, 2026-12-01, ALL OK, 16 checks): in a virtual KWin inside `unshare -rn` (no network at all), with a fake GitHub / Velo
server on the namespace's loopback: a Java launcher in the field (the 1.6.2.2 reference build as a public 1.6.1.0, jpackage-style `bin/` + `app/`) is offered release 1.6.1.5
(mode native: its Java app zip with the bridge, **compiled from this working tree with javac, no Gradle**, plus the native zip made by `package-native.sh` around the real
`target/release/velo-launcher`). Step by step: (1) its background update downloads, checks and unpacks the Java zip; (2) the next start hops in-process into the new Java
launcher, which reads `engine: native`, caches it and stages the native zip (`launcher-native/current.txt`); (3) the next start: installed launcher -> new Java code ->
**the real Rust binary opens its window, Home is on screen** (screenshot), boot marker cleared, Java process gone; (4) a second start is native again; (5) policy `java` (cached): the installed Java launcher reads it before hopping and stays Java, `launcher-native/` stays; (6) policy `native` again: the Java launcher caches it, the next start is native without another download.
Not driven: the **Install & Restart click** (the update is staged exactly as the background update does it; the next start is the restart; the relaunch script itself is
older code, tested 2026-11-21) and, because the release binary trusts only the public CA roots, the Rust launcher's own policy **fetch** (step 5 writes the cache file the
Rust update check writes) - so a *running* native launcher handing itself back (`engine::hand_back`) is covered by the `engine.rs` unit tests only, the fetch by the `gate/system` policy scenarios. Screenshots / logs: `~/.cache/velo-rs-gate/release-e2e/run/out/`.

Also: `cargo check --all-targets` green; `gate/platforms/check.sh windows` (the `#[cfg(not(unix))]` hand-back compiles for `x86_64-pc-windows-msvc`); the full `gate/system/run.py`:
185 same, 1 different - `crash-windows-driver-name` (`native_crash.rs` reports Windows driver names again that `docs/rust-launcher-parity.md` says were removed for 1:1; not part of this work).
`gate/system`'s tester scenarios now drop the `/v1/update-policy` request from the compared list: the Rust tester check and the new Java bridge fetch the policy (for `testerEngine`), the
1.6.2.2 reference does not.

**Not verified** (needs CI or real machines): real Windows and macOS (nothing native has run there), the CI workflows themselves (YAML parsed, never run: reusable-workflow `uses:` with `secrets: inherit`, artifact merge,
`gh release upload` before the release exists - the same race the Java attach step has), Inno Setup compile, `hdiutil` dmg, notarisation, appimagetool (needs the repo variables
`APPIMAGETOOL_URL` + `APPIMAGETOOL_SHA256`; without them no AppImage), a real `apt install ./new.deb` over the Java package, the AUR build, the hop on a real jpackage install on
all three systems (Windows child without console, macOS Dock / LaunchServices, Linux), a Java launcher on Windows with `inheritIO` from `javaw`, the server on the live system, the Discord bot with the new link keys.

## 7. Risks

* **The bridge is a Java release.** Nothing hops until launchers have it. Release N (`both`) must go out and be installed before the policy flip.
* **Same names** for the two engines' installers: the guard is the mode, not the name. A hand-made `gh release upload` of a native installer into a `both` release
  silently becomes the update fallback of old Java launchers. Use CI / `release_assets.py select`; `go.sh ci` re-checks the asset list.
* **Windows WiX (non-Inno) installs** have no native installer to fall back to in mode `native`: they convert only through the bridge hop.
* **The hop runs the native binary beside a Java install.** A binary that dies at once (missing system library, old OS) is caught by the Java side within 1.5 s: that very start
  runs Java, the second time marks the version failed. A window that never appears is caught by the boot markers (2 x 90 s, then Java). A launcher that crashes after its window
  opens is not caught; the server flip is the answer.
* **A natively installed launcher cannot roll back by itself** (section 5.C.4). Native-only installs start in mode `native`; mode `both` keeps them out of the website.
* **A server flip is only seen at the next update check** (start and every few hours), then takes effect at the start after.
* **The policy answer is cached per machine**; a machine that never reaches the server keeps its last engine (default `java`).
* Native deb `Depends` are derived from the crates' needs, unproven on a clean Ubuntu / Debian; the Java deb needed GTK, this one does not.
* **Windows: restart after an installer fallback in mode native** (fixed 2026-12-01, not run on Windows). An old launcher's update script restarts through `Velo Client Launcher.exe`
  and `RemoveJavaLauncher` deletes it on the upgrade; `velo-setup.iss` now installs the native launcher a second time under that name (`#ifdef Native`, an installer stores a repeated
  file once), so the restart opens the new launcher (the `.deb` has the same trick at `bin/Velo Client Launcher`). `check_iss.py` passes; the real test is checklist step 1.4.
* A second start of the launcher while the first runs used to leave the hop's `booting-<v>` marker behind (two such clicks, 90 s apart, would have marked a working
  native version failed); `app_update::already_running` clears it now (no test: it needs a live second instance). The Java `AppUpdate` has the same pattern for its own hops.
* `gate/pipeline` does not compare the Rust policy cache file (`both_sides` leaves the tree out): it is covered by the engine unit tests only.
* A hopped Java install keeps starting through the Java executable (about 1 s in the JVM before the hop). Converting those installs to a native install (silent native installer) is a later step.
* A launcher fetches the engine policy only after the release list answered (GitHub or the mirror), in both launchers.
* `gate/system` still compares against the 1.6.2.2 reference jar, which has no bridge: the new Java code is covered by `gate/pipeline`, not by that differential.

## 8. Files

Server: `UpdatePolicy.java`, `PlusFeatureRoutes.java`, `TesterService.java`, `TesterRoutes.java`, `LauncherEngineTest.java`. Java launcher: `launch/NativeHop.java` (new),
`AppUpdate.java`, `UpdateService.java`, `TesterUpdate.java`, `LauncherApp.java` (one line). Rust: `velo-system/src/engine.rs` (new), `app_update.rs` (`dirs_with`), `startup.rs`,
`update_service.rs` (policy fields + cache), `tester_update.rs`, `launcher-rs/packaging/package-native.sh` (names, tarball folder, icon), `package-native-linux.sh` (new: .deb, AppDir).
CI: `package-launcher.yml` (decide, native call, attach-native, mode-aware Java attach), `package-launcher-native.yml` (`workflow_call`, collect, final artifacts, Linux packages),
`tester-build.yml` (decide, skipped in native), `tester-build-native.yml` (new). Tools: `tools/release/{launcher-engine.json, release_assets.py, mirror_releases_json.py, native-dry-run.sh,
server-tests.sh, go.sh, update_aur.sh, mirror_release.sh}`, `packaging/aur-native/PKGBUILD`, `launcher-rs/gate/pipeline/{run.py, PipelineGate.java, e2e.py}`. Release step docs: `docs/rust-launcher-release-checklist.md`. Panel: `panel/src/main/resources/web/app.js` (Launcher engine card).
Bot: `bot/.../VeloBot.java` (`/tester` native links). Windows installer: `packaging/windows/velo-setup.iss` (`#ifdef Native`). Website: `velo-site/` (`release.launcherTarRun`, `go.sh site` per mode).

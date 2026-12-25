# The next release: everyone gets the Rust launcher (checklist)

Plan (decided 2026-12-01): **release N is shipped in mode `native`** (`tools/release/launcher-engine.json`: `release: native`, `tester: both`).
Why: old Java launchers can only hop into a Java app zip, so N must carry the Java bridge anyway; both engines' app zips are always attached,
and in mode `native` the **installers** (Setup.exe, .deb, .tar.gz, .dmg, AUR, website) are already the Rust ones. So a fresh download is Rust,
an updating player is Rust after the first start (Java app zip with the bridge -> restart -> bridge stages the native zip -> next start hops),
and a player who cannot take the zip (other Java runtime, very old launcher) gets the Rust installer as the update fallback. Mode `both` first
would only add a release where fresh installs are still Java and nobody is converted: a second release for nothing. The server flag
(`engine`) is the kill switch and is flipped only after the release is verified.
Background and internals: `docs/rust-launcher-switch.md`. `<v>` = the release version below.

Verified offline: `tools/release/native-dry-run.sh` (names, packages, both launchers' parsers, server policy) and
`launcher-rs/gate/pipeline/e2e.py` (the real thing once, in a virtual KWin without network: Java launcher in the field -> update -> restart ->
hop -> the real Rust binary shows Home -> second start native -> cached policy java: Java starts -> policy native -> native again). **Not verified anywhere:**
CI itself, Inno / dmg / `apt install` over the Java package, anything on real Windows or macOS. Hence step 2 is a gate.

## 0. Before any tag (once)

| # | Do | Verify | Roll back |
|---|---|---|---|
| 0.1 | Commit everything (Java bridge, server, panel, bot, workflows, scripts, Rust). Version: bump `mod.version` (stonecutter.properties.toml) **and** `launcherAppVersion` (launcher/build.gradle) to `<v>`: the Java zips are named after the second, the native ones after the tag. `go.sh check` refuses a mismatch | `tools/release/go.sh engine` shows `"release": "native"`, `"tester": "both"` | `git revert` |
| 0.2 | `tools/server/deploy-server.sh` (server jar; the new policy fields are inert until set). Panel + bot are separate services: `./gradlew :panel:shadowJar :bot:shadowJar`, then `scp panel/build/libs/velo-panel.jar velo-brand:/opt/velo/panel/` and `bot/build/libs/velo-bot.jar` to `/opt/velo/bot/` (`chown root:velo`, `chmod 640`, `systemctl restart velo-panel velo-bot`), as in `tools/server/README.md` | `tools/release/go.sh policy` shows `engine` and `testerEngine`; panel > Updates has a **Launcher engine** card; Discord `/tester` still answers | `deploy-server.sh` keeps the 5 last jars in `/opt/velo/backups/`: copy one back, restart the service |
| 0.3 | `tools/release/native-dry-run.sh` (about 2 min) | `113 ok`, no FAIL | fix, rerun |
| 0.4 | After the **last** Rust / launcher change: build the release binary once (`cd launcher-rs && CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0 cargo build --release -p velo-app`), then `launcher-rs/gate/pipeline/e2e.py --version <the binary's own version, see the Home log line "Velo Client Launcher X starting">` (about 3 min, 1.5 GB scratch, window only inside a virtual KWin). Uses the real binary, the Java launcher compiled from the tree | prints `ALL OK`; screenshots in `~/.cache/velo-rs-gate/release-e2e/run/out/` (`home-first-start.png` must be the launcher's Home) | fix the failing step (its log is in `out/`) |

## 1. Tester round (the owner tests first)

| # | Do | Verify | Roll back |
|---|---|---|---|
| 1.1 | Write `tester/builds/<tv>.json` as usual, tag `tester-<tv>`, push. Two workflows run (`Tester Build`, `Tester Build (native)`): both engines' files go to the private server folder | `curl -s https://api.velo-client.com/v1/tester/builds` (with a tester token or the panel's Testing page): `engines.native` lists `windows-x64, linux-x64, macos-arm64, macos-x64` | delete the tag; the tester server keeps the files, nothing changes for anyone |
| 1.2 | The Tester launchers update to this build through the Testing page (still Java) | update.log (`<root>/updates/update.log`, root = `~/.velo-client-dev`, `%APPDATA%\VeloClientDev`) | none needed |
| 1.3 | Panel > Updates > **Launcher engine**: Testers = *New launcher*, Apply | `tools/release/go.sh policy` -> `"testerEngine": "native"` | Testers = *Java*, Apply (next update check + next start) |
| 1.4 | **Gate:** on real machines, start the Tester launcher twice: **Windows 10/11, macOS arm64 + Intel, Linux (.deb and tar.gz)**. First start unpacks `launcher-native/` (log `[native]`), the next start is the new launcher (log `[native-hop]`). Check the items of `launcher-rs/PLATFORMS.md` section 5, and: Windows no console window, macOS Dock icon, `.deb` over the Java `.deb` keeps one package. **Windows installer upgrade:** install the Java `Velo-Client-Setup-<old>.exe`, run `Velo-Client-Setup-<v>.exe /VERYSILENT /SUPPRESSMSGBOXES` over it (what an old launcher's update does), then start `%LOCALAPPDATA%\Programs\Velo Client\Velo Client Launcher.exe`: it must open the new launcher (the Inno script keeps a copy under that name for old update scripts) | all pass | do **not** release; keep `tester` at `both`; fix; new tester build |

Do not continue until 1.4 passed on Windows and macOS: in mode `native` they become the website download.

## 2. Release N

| # | Do | Verify | Roll back |
|---|---|---|---|
| 2.1 | `git status` clean, on `origin/main`; news bundle in `news/posts/<v>/`; `tools/release/go.sh check` | `all in place for v<v>` and `launcher engine mode: native` | fix what it names |
| 2.2 | `tools/release/go.sh release` (tag + GitHub release with the jars), then `tools/release/go.sh ci` (waits for the CI, checks every asset against mode native: both engines' four app zips + the native installers `Velo-Client-Setup-<v>.exe`, `velo-client-launcher_<v>_amd64.deb`, `...-linux-x64.tar.gz`, `...-macos-arm64.dmg`, `...-macos-x64.dmg`, and **no** Java installer) | last line `ok: N files, mode native` | before step 2.6 nobody can reach the new files by accident except by the update check: `gh release delete v<v> --cleanup-tag --yes` and fix |
| 2.3 | `tools/release/go.sh park` (the **Java** installers go to `https://velo-client.com/dl/java/v<v>/`, the way back for natively installed players) | `curl -sI https://velo-client.com/dl/java/v<v>/Velo-Client-Setup-<v>.exe` -> 200 | none (nothing refers to it) |
| 2.4 | `tools/release/go.sh mirror` (mirror + `releases.json`) | every printed code is 200; `releases.json mentions the tag: 1`; `curl -s https://velo-client.com/dl/releases.json \| grep -c native-linux-x64` -> 1 or more | `ssh velo-brand 'rm -rf /var/www/velo-client.com/dl/v<v>'` and rerun `mirror` |
| 2.5 | `tools/release/update_aur.sh <v>` (uses `packaging/aur-native` by itself), publish PKGBUILD + .SRCINFO to the AUR as before. Then `tools/release/go.sh addons` and `tools/release/go.sh site` (writes `Velo-Client-Setup-<v>.exe` as the Windows button and the native tarball start command, deploys the website, commits the bump) | open https://velo-client.com/download : Windows, macOS (both), `.deb`, `.tar.gz` buttons all 200 (`curl -sIL <link> \| head -1`) | `git revert` the bump commit and `go.sh site` again |
| 2.6 | **HARD REQUIREMENT: right after 2.4, not days later.** The Java app zip of a mode-native release carries no game jars (`-PgameJars=legacy`, ~30 MB instead of ~360): until the flag flips, players who updated run Java <v>, which can't download a missing Velo jar (Play fails for every version its old launcher didn't prefetch). **The switch for everyone.** Panel > Updates > **Launcher engine**: Players = *New launcher*, Apply | `tools/release/go.sh policy` -> `"engine": "native"` | Players = *Java*, Apply: hopped launchers hand back at their next start after the next update check |
| 2.7 | Optional **force** (see section 3), only after 2.6 | `go.sh policy` shows `minimum` | panel "Don't require anything" |
| 2.8 | Check one old launcher and one fresh install on a spare machine / VM: old Java launcher (1.6.x) opens -> "Update available" -> Install -> it restarts as Java `<v>` -> after about a minute `updates/update.log` has `[native] ... current.txt -> <v>` -> next start shows the new launcher (log first line `... - native ====`). Fresh install from the website: the new launcher from the first start | as described | see section 4 |

A player who clicks Install & Restart needs two starts; one who does not needs three (update is prepared in the background -> next start runs the Java `<v>` and stages the native launcher -> the start after that is the new launcher). The window of a hopped launcher is the Rust one; the jpackage Java install stays on disk as the
way back (and as the game's Java).

## 3. Forced / nudged update (write only, run at 2.7)

* **Nudge** (default, nothing to run): every old launcher shows "Update available" at its start and installs it in the background (setting is on by default).
* **Force**: launchers older than `<v>` open the update dialog at start and before every Play. Do it **after** 2.6 (so the first bridge start already stages the native launcher) and after 2.4 (mirror up).
  * Panel: Updates > Required update > Minimum version `<v>`, Note e.g. `Velo Client <v> is out: a faster launcher, same profiles. Updating takes a minute. If it does not start by itself: https://velo-client.com/download` > Save (the note is the only pointer for a Windows player whose update zip is refused: with a minimum set he has no installer to fall back to).
    (Saving this form never touches the engine; flipping the engine never touches the minimum.)
  * Without the panel (as for 1.2.6): keep the other fields, set the two new ones, restart (the file is read at start):
    ```
    ssh velo-brand "sudo python3 - <<'PY'
    import json; p='/opt/velo/server/data/update-policy.json'; d=json.load(open(p))
    d['minimum']='<v>'; d['message']='Velo Client <v> is out: a faster launcher, same profiles. Updating takes a minute. If it does not start by itself: https://velo-client.com/download'
    json.dump(d,open(p,'w'))
    PY
    sudo chown velo-server:velo /opt/velo/server/data/update-policy.json && sudo chmod 600 /opt/velo/server/data/update-policy.json && sudo systemctl restart velo-server"
    tools/release/go.sh policy
    ```
  * Undo: panel "Don't require anything", or the same with `d['minimum']=None; d['message']=None`.

## 4. Rollback, cheapest first

1. **Server flag** (everyone on the new launcher is handed back to Java at the start after their next update check; nothing is deleted, flipping forward is instant): panel Players = *Java*, or file: `d['engine']='java'` as above.
2. **One player:** file `<root>/launcher-engine` = `java` (or start with `--engine=java`; `--engine=auto` deletes the file).
3. **A bad build** starts nowhere: the Java launcher watches the child (an instant crash = Java starts that very start; no window within 90 s twice = `failed-<v>`, Java for good for that version) and the next release is a new chance.
4. **Natively installed players** (fresh installs, `.deb` / Setup upgrades) cannot be handed back by the flag: give them `https://velo-client.com/dl/java/v<v>/` (Java installers, installed over the native ones: same package name / Inno AppId) and release N+1 in mode `both` (`tools/release/go.sh engine both release`).
5. **Everything:** `go.sh engine java release`, release N+1; the Java installers are the release assets again.

## 5. Who ends up where (checked in `docs/rust-launcher-switch.md` 3 and by e2e.py)

| Player | Result |
|---|---|
| Java launcher >= 1.4.2 (zip update works), same Java runtime | zip -> bridge -> policy native -> stages native -> **hops at the next start** (the Java install stays under it, each start spends about 1 s in the JVM) |
| Other Java runtime / zip refused / pre-1.4.2 Linux, macOS | the native installer of the release (`.deb` via pkexec, macOS drag-over, Windows Inno silent) |
| Windows Inno install, installer path | `Velo Client Launcher.exe` is the native launcher too, so the old launcher's restart works |
| Windows WiX (jpackage .exe) install with a working zip | like row 1; with no working zip: the update dialog opens the release page, the player takes `Velo-Client-Setup-<v>.exe` (a new install next to the old; the WiX one can be uninstalled) |
| Native zip cannot be fetched / unpacked / refused | stays Java (log `[native] staging failed`), tries again at every update check |
| Native binary dies at once (old system library) | that very start runs Java; twice -> `failed-<v>`, Java until the next release |
| Window never appears (2 starts, 90 s apart) | `failed-<v>`, Java until the next release |
| Offline for months on 1.5.x or older | its first update check finds N: zip route if possible, else the native installer (above) |
| Linux with AUR (`velo-client-launcher-bin`) | the package manager: `update_aur.sh` at 2.5 |

## 6. What this does not cover

* Real Windows / macOS: step 1.4. Nothing native has run there, the Inno script and the dmg were never compiled outside CI.
* The CI workflows were only parsed. The first tester tag is their first run.
* The GitHub release is created before CI attaches the zips and installers (10-20 min): a launcher that checks in that gap sees a newer release without files and opens the release page. Do 2.2 when you are not about to announce it.
* A launcher's update check fetches the engine policy only after the release list answered (GitHub or the mirror). A player who reaches neither keeps the last engine.

# Rust launcher: gap audit (2026-12-01)

What the Java launcher (`launcher/src/main/java/net/veloclient/launcher/`, 99,904 lines in 309 files) does or says that the Rust
launcher (`launcher-rs/`) did not, and what was done about it. `GAPS.md` is generated: `gate/audit/gaps.py` writes this file from
`GAPS-head.md` (this part, written by hand) and the tool output (the appendices).

## How it was audited

Nothing here is a read-through alone: every number comes from a script that can be run again (`gate/audit/`, Python 3, no network,
nothing started).

| Script | What it does | Result |
|---|---|---|
| `strings.py` | every user-facing Java string literal (text blocks and format strings split at `%s`/`%d`) against every Rust string literal | 5563 literals, 5211 found, **352 missing** in 86 classes (3 of them were gaps, closed here) |
| `keys.py` | identifier-like literals (JSON keys, style classes, -D names, paths) | 6393 literals, **301 missing** in 63 classes |
| `methods.py` | Java methods against Rust names (snake_case) in the Rust files that name the Java class | 3825 methods, **570 without a twin** in 152 classes (then worked through one by one: `METHODS.md`, `methods_table.py`, `method-verdicts.tsv`; the frozen list is `methods-baseline.json`) |
| `deadcode.py` | Java methods and classes nothing calls (private methods are counted inside their file only) | 4 dead classes, 124 dead methods, about 2,300 lines |
| `classify.py` | sorts the missing strings: dead Java code, dev flags, log text, JVM only, date patterns, "user-visible candidate" | 118 candidates, each with a verdict (Appendix A): dead Java code, built-never-shown, N/A, ported under another name, closed here; none open (VersionMigration's was closed by the method audit) |
| `numbers.py` | numeric literals of the Java launcher (limits, timeouts, delays) with no equal literal in the Rust files that name the class | an indicator: the ones that look like behaviour (cache sizes, TTLs, poll intervals, retry delays, toast time) were read, none differed |
| `toasts.py` | every `Toasts.show` against `toasts::show`: text, icon and colour (they also pick the sound) | 68 Java toasts; **10 differed, all fixed**; the rest match or are dead |
| `counts.py` | per class: tooltips, context menus, drag and drop, timelines, key handling, window listeners, clipboard, file choosers (Java count / count in the Rust files that name the class) | an indicator only; it pointed at TesterWindow (drag hover) and MediaView |
| `gate/app` scripts `shell.txt`, `toast.txt` | the shell items below, driven in both launchers (Java in a virtual KWin, Rust offscreen) and compared box by box | see B |

Reading the Java by hand: `LauncherApp.java` start-up (lines 160-700), the stop path, the update / notification / account / library /
library-tile code, `Toasts`, `Popover`, `ScrollKeeper`, `UiSounds`, `WindowChrome`, `TopBar`, `NavRail`, `TesterLogging`, `GameWindow`,
`InstanceDetailView` (the install and permission code), `CustomizeView` (tabs), `DatapacksTabView`, `DiscoverView`, `SkinsSection`,
`TestingView`. The other classes were covered by the scripts and by the page compares already in the parity doc.

Things that exist **nowhere** in the Java: system tray, desktop notifications, deep links / URL scheme registration. Command line: `--launch`, `--ai`, `--hidden`, `--visible`,
`--ai-port`, `--after-update` (all ported, in `velo-system::startup` and `launch.rs`).

## A. Gaps found and closed

| # | Java | What was missing in Rust | Fixed in |
|---|---|---|---|
| 1 | `LauncherApp.showNotifications`, `downloadNotification`, `backgroundUpdate`, `showUpdateReady` | the bell had one row for every update state and ran the install itself. Java: a live **download row** (title, progress bar, "12 / 98 MB, 4 MB/s, about 20 s left", "Starting the download...") while the background update runs, a **"Launcher X is ready"** row that opens the update pop-up, and **"Update ready"** that opens the update dialog (not an install straight from the bell). The bell's dot also counts a running download and a ready release. | `velo-app/src/app.rs` (`background_update`, `set_background_progress`, state), `shell/menus.rs` (`download_notification`) |
| 2 | `ScrollKeeper` (`setAll`, `samePage`, `captureAll`, `restoreAll`, `follow`) | scroll positions were kept as 0..1 fractions, only vertical, set once. Java keeps **pixels** (vertical and horizontal), matches the panes in order, **follows content that grows after the rebuild** (lazy loads) until the player scrolls, clicks or 2.5 s passed, and decides "same page" by root type plus first label (Rust used the page id) | new `velo-app/src/shell/scroll_keeper.rs`; used by `App::set_content`, `kit::keep_scroll_set`, `instance::keep_scroll` |
| 3 | `Toasts.show(...)` (13 call sites) | another icon / colour than Java's (and so another sound: error vs confirm vs soft): web code failure "info" blue (Java: green check), "Copied - works for 5 minutes", "Address copied", the Fabric Loader / Fabric API toasts (info / warning), "Friend's code: ...", the selection bar's "Enabled / Deleted ...", the world report result, the home background error, the owner bundle toggle | `settings.rs`, `discover.rs`, `instance/chips.rs`, `instance/selection.rs`, `app.rs`, `owner/view.rs`; `gate/audit/toasts.py` shows 0 differences now |
| 4 | `Clipboards.copy` users: `LauncherApp` web code, `ProfileCodeDialog` | "Copied" was shown without checking. Java writes, reads back and says **"Type the code shown - works for 5 minutes"** / **"Copy failed"** / "Copy" when the clipboard did not take it | `settings.rs`, `profile_code.rs` (use `store::web_code::copy`) |
| 5 | `InstanceDetailView.downloadAndRecord` / `askForAccess` | a mod / pack install into a folder Velo may not write just failed. Java asks **"Permission needed - Velo needs permission to install X"**, then runs `FolderAccess.grant` (UAC / pkexec) and retries | `instance/install.rs` (`ask_for_access`, `init`) |
| 6 | `GameWindow.focus` (Home's Running card) | clicking a running game always opened its log page. Java brings the **game window to the front** (xdotool, wmctrl, AppActivate, System Events) and opens the log only when that fails | new `shell/game_window.rs`; `home/mod.rs::show_running_window` |
| 7 | `LauncherApp.stop` | the arcade's save and `LauncherSocial.shutdown` (tells the Velo server at once that the launcher went away, so friends see it offline immediately) did not run at exit | `app.rs::stop`, `main.rs`, `home/arcade.rs::save` |
| 8 | `TesterWindow` drop zone, `InstanceDetailView` Add panel drop zone | no highlight while files are dragged over (`tw-drop-hover`; `add-drop-hover` was added every frame and never removed): the engine had no `DragExited` (now fired when the files leave or are dropped) | `tester/report.rs`; engine `Ui::files_hover_cancelled`, `on_drag_exited` (`velo-ui/src/event.rs`, `app.rs`) |
| 9 | `TesterLogging` (tester builds) | every click, shortcut, focus change and window that opens did not go to launcher.log (what the tester did before a report) | new `shell/tester_logging.rs`; engine `Ui::prompt_text`, `window_title` |
| 10 | `-Dvelo.autoLaunch`, `-Dvelo.tourPopover` (dev) | not read | `app.rs::auto_launch`, `start` |
| 11 | `BugReportDialog.yourReports` (gate only) | the tour answered "Sign in to see your earlier reports." where Java (real, offline call) says "Couldn't load your reports right now." | `bug_report.rs` |
| 12 | `LoaderPicker`, `VersionDropdown` | "No loader builds found" (empty list) was shown as "Couldn't reach Fabric - try again"; the version dropdown had no "Couldn't reach Modrinth - try again" | `instance/chips.rs`, `instance/packs.rs` |
| 13 | `downloadAndRecord` callers without a bar (dependencies, "Update all", a picked version, a profile's version change) | a failed install was swallowed; Java shows "Couldn't install X" | `instance/install.rs::download_and_record_alert` |

Closed by the method audit (`METHODS.md`): some of them were Java methods the name audit could not match. VersionMigration's "Couldn't check the mods (...)" + Back
(a panic in the analysis now ends in that card instead of a card that stays busy for good); Home's name tag follows a Velo+ change
(`refreshHomeTag`, was missing); the Locker's / Store's wallet and wing-catalog refresh redraw the page that is open (Java compares `currentPage`), and
forget the wing previews; a manual update check in Settings sets the update and redraws the bell; Instant Play's toggle uses `parkLater`; a game's exit
brings the launcher back before the Doctor runs, and tester builds count launches and sessions; a launch that panics ends in the error dialog; the Home
arcade's drop asks for a memory trim; "Update all" remembers what it installed; read-only files are cleared before a delete on Windows; the Modrinth owner
lookup is cached; `navigate` falls back to Home like Java; the party lobby / chat show with `-Dvelo.tourParty`; exact (case-sensitive) address matches where
Java compares exactly; the Play bar's profile button creates a profile when there is none.

Gate tooling made on the way: `compare.py` strips JavaFX's popup wrapper pane and moves popovers to their own origin (popovers were
never compared before: 0/51 -> 50/50); `DumpLauncher.java` + `gate_a.rs` got `chromemax:` / `chromerestore:` (the window's own maximize
button on the Java side, the same state on the Rust side) so the maximized frame can be compared offscreen.

## B. Shell items (parity doc: "without a verified status")

Java 1.6.2.2 (the 1.6.1.5 reference is gone from `~/.velo-client-dev/launcher-app/`; `AGENTS.md` and the gate scripts now default to 1.6.2.2) against the Rust debug build,
throwaway home, no network, `scripts/shell.txt` / `scripts/toast.txt`.

| Item | Result |
|---|---|
| Account menu (open, entries My profile / Invite / Skins / Themes / accounts / Add account / Sign out) | popup 50/50 boxes; "Skins" and "Themes" clicked on both sides: pages 97/98 and 151/151 (the one box is the avatar letter, known); top bar 50/50 |
| Notifications popover | popup 11/11 boxes, all caught up; update / download / ready rows built from Java (not drivable offline) |
| Bug-report button -> dialog | opens on both sides; dialog boxes were compared in step 10d (43/44) |
| Window chrome: maximized frame | **330/340 boxes** at 1920x1080 maximized vs Java's own maximize button (the ten: coins page owner row, see D), restored 328/338. Java animates its own bounds (`WindowChrome.animateTo`, 180 ms) and does not use the window manager's maximize; Rust asks the window manager (Wayland cannot place windows) - deliberate, see C |
| Top bar, side nav, profile switcher | 50/50 and 77/77 in every step above; switcher compared before (340x281) |
| Toast | code only: `toasts.py` (68 Java calls, icon + colour + text; 10 differed, fixed). No box compare: nothing that shows a toast is reachable from a script step offline (`scripts/toast.txt` reaches the Settings page, 346/352 boxes, but the "Get a code" button is below the fold) |
| Offline banner | present in every compare above (top bar + banner 50/50) |
| UI sounds | install path read side by side (`UiSounds.install` / `ui_sounds::install`): same hover rule (70 ms, pressable or hand cursor), same click / toggle / page / tab mapping and 40 ms debounce. Sound output not heard here |
| Skeletons | `Skeleton.list` is built in the profile tabs for one frame; mirrored (`skeleton.rs`), no stable frame to compare |
| Scroll keeping | ported faithfully now (A.2); behaviour (pixels, follow, stop on scroll) read side by side, no pixel gate (it depends on timing) |

## C. Differences kept on purpose (not gaps)

* **Window maximize**: Java's `WindowChrome` animates the stage's bounds to the screen's usable area and restores the saved bounds; the
  Rust window asks the window manager. Wayland clients cannot set their own position or size, so the Java way does not exist there. No
  180 ms glide on maximize / restore.
* **`NativeWindowDrag`** (Linux, reflection into JavaFX glass, `velo.nativeDrag`): winit's `drag_window` / `drag_resize_window` do it.
* **`Clipboards`** AWT / `clip.exe` fallbacks, **`GifFrames`** (ImageIO metadata), **`VersionArt`** ray-traced fallback (the Blender
  pictures are bundled for every version), **`PlayerSkin3DView.supports3d`** (no JavaFX 3D = flat heads): not needed, the engine has its
  own clipboard, GIF decoder and 3D.
* **`ClassPreloader`, `FxStallWatchdog`, `RenderGate`, `NativeCrashCheck` JavaFX parts, `AppUpdate` `javaOptions` / "needs another
  JavaFX"**: JVM only. `ThemeRadii` (extra stylesheet for corner sizes): the engine reads the radius directly.
* Java exceptions that cannot happen in Rust (`Couldn't open "profile"` after an exception in `InstanceDetailView.build`,
  `SignInDialog` "Unexpected error:", `After sign-in` log): no exception path.
* **Log lines** (74 strings, listed in Appendix A): Rust writes the important ones (`velo_system::log`), not word for word.
* **Dev / tour flags** with no Rust twin because Rust has its own gate (`velo.gateTour`, `velo.gateScript`, `velo.smoke`):
  `runPageShot`, `runPageLog`, `pageFlicker`, `pageFlickerTimes`, `friendsFlicker`, `launcherDemoPage`, `navRounds`, `launcherFps`,
  `startupProbe`, `fxWatchdog`, `fontDebug`, `promo`, `promoOnly`, `tourHomeBg`, `tourLauncherTour`, `tourTesterPage`, `tourTesterShot`,
  `tourSidebarOpen`, `tourWings`, `tourWave`, `tourModSearch`, `launcherTourOnly`, `launcherTourStay`, `launcherTourDwell`,
  `launcherTourScale`, `launcherTourExtra`, `noPreload`, `nativeDrag`, `noNativeDrag`, `versionArtNoCache`, `appHop` (set by the Java
  updater; Rust has `app_update`). Ported: `autoLaunch`, `tourPopover`, `launcherTour`, `tourSkin`, `tourSale`, `tourParty`,
  `gateLateNight`, `dev`, `resources`, `smoke`.
* **Panics in background work** (`catch_unwind` in `version_migration::checked` and `launch::start_game`): a Java exception in a `CompletableFuture` only ends in
  that future's `whenComplete` / `catch`; a Rust panic also reaches the global panic hook, which offers its own "Something went wrong" card next to the in-place
  message. The busy state is cleared either way. These sites need the default `panic = "unwind"`: with `panic = "abort"` in a release profile they stop working.
* **Detail pages of one wing / one cloak** keep their own page as the current page (Java leaves the Store there, so a later redraw throws the player
  back to the Store).
* `refresh_owned` redraws whatever page is open when the wallet arrives on connect (Java does: `refreshOwned` captures `currentPage`); on the first
  connect of a start this rebuilds Home once, as in Java - not a new "weird refresh".
* An unknown page id in `navigate` shows Home (Java's `default`) and writes a log line.
* **Emote figures in grids stay still until the mouse is over them** (Locker Emotes, the Store's item tiles): Java's `EmoteFigureFx` loops every
  figure at 30 fps; twenty of them redrawn and uploaded every frame were most of a Locker frame. The still is the pose 40 % into the move; the
  figure under the mouse (or its tile) plays. The big stage figure, an item's page and the wheel play as in Java.
* **Pictures of a page are made off the UI thread** (wing previews, pet pictures, aura / kill-effect stills; `widgets::art_task`, one thread):
  the cell is there at once and the picture arrives a frame or a few later (Java decodes them in the build, on the FX thread).
* **A Store cloak whose file did not download is never swapped in** (`store_items::is_the_art`): Java's `StorePurchase.refreshArt` put the
  1x1 placeholder PNG into the library bundle when the file was missing (offline, failed download) and redrew the page for it, again and again
  (the Locker rebuilt itself every second while the cloak stayed missing). Rust compares the bytes with the server's hash first.
* **Kept pictures** (`paint::PaintCache`): a filtered leaf node (slider thumb, glow) is drawn into a picture once and shown from it while it and its
  place on the pixel grid stay the same, and a canvas's picture goes into one GPU texture that is updated in place. Same pixels (the `sweep` corpus
  differs from the uncached render in 700 pixels of 2 million by at most 2/255; `VELO_NO_PAINT_CACHE=1` turns it off).
* **Long Store grids are built over a few frames** (`kit::fill`, perf round 4): the click's pulse builds as many tiles as fit in about 10 ms
  (shared by every grid of the page), the rest 6 ms a frame after; each tile still fades in at its own stagger moment (25 ms apart), so the
  grid looks as in Java, which builds all 46 cloak tiles in the click (a 200 ms freeze). Live windows only: the headless gate builds at once.
* **A key frame action waits for the next 30 fps beat while only slow decorations move** (`Animator::wake_interval`, perf round 4): the
  once-a-second checks on Home can run up to 33 ms late. JavaFX runs them on its own 60 Hz pulse (up to 16 ms late).
* **The interface sounds' audio device is let go after 30 s without a sound** (`ui_sounds`, perf round 4) and opened again when the mouse
  enters / moves over the window or the window gets focus; clips are decoded on their first play. Java opens every `Clip` at start and keeps them.
* **"Reserve memory up front (smoother FPS)"** (Rust only, owner 2026-12-01: "raise the minimum heap for users who have enough RAM,
  otherwise not ... Velo must not use the whole PC's RAM"; `velo_core::memory::reserve_heap`): on G1 only, PCs with 12 GB+ (MemTotal
  11 000+), free memory readable, no other game of this launcher running, no heap flag (`-Xms` / `-Xmx` / `-XX:*HeapSize=`) in the
  profile's extra JVM args: `-Xms = min(Xmx, max(1024, Xmx / 2), 1.5 / 2 / 3 GB for 12 / 16 / 32 GB+ PCs)`, lowered (256 MB steps) so
  that the floor + the game's native memory still leave 4 GB free right now; never below Java's floor, never above `-Xmx`. Java keeps
  `min(max, max(1024, min(2048, max / 3)))`. Measured (2026-12-01 benchmark, 26.2 VK, Xmx 3 GB): -Xms2048m cut young GCs 32 -> 9 per
  30 s, standing 1% low 311 -> 403, for ~560 MB RSS. Per profile, default Automatic, off = `"reserveMemory": false` in the profile
  file (Automatic writes nothing, so the file stays Java's bytes); checkbox + live decision in the profile's RAM & JVM dialog. No new
  GC flags (only `-Xms` was measured). `gate/launch.py` accepts this one `-Xms` difference when the `launch` example reports the raise.

## D. Open

| What | Why not closed |
|---|---|
| Coins page, owner panel: the cosmetic `ComboBox` is 168 px wide in Rust, 172 in Java (the next four buttons shift by 4 px) | the item list comes from `StoreCatalog.all()` (Java) vs `store_items::all` (Rust), so the widest id differs in the throwaway home. Owner-only row, needs the real catalog to compare |
| Window maximize glide (C) | platform |
| `gate/system/run.py` still names `APP_VERSION = "1.6.1.5"` for its made-up releases | `APP` now defaults to the 1.6.2.2 folder (`VELO_GATE_APP`); whether the scenarios assume the launcher's own version is the flows agent's to check |
| Sound output, Windows and macOS behaviour of the new code (`game_window`, `ask_for_access`, `tester_logging`) | untested here (Linux only); `game_window` needs `xdotool` or `wmctrl` installed, as in Java |

Appendix C was worked through in `METHODS.md` (generated by `methods_table.py` from `method-verdicts.tsv`): 570 methods - 157 read side by side with
the Rust (140 equal, 17 differed and were fixed, 9 differ on purpose), 117 covered by a gate that runs the path, 107 dead or never shown (99 + 8),
63 JVM-only, 10 dev flags, 97 page builders compared by page boxes only (handlers not read method by method), 10 pending (no gate, not read).

## E. Java leftovers and bugs seen (file:line)

* `LauncherApp.java:7173-7178`: `if (!ready) { ... "Update now" ... }` sits after an earlier `if (!ready) { ...; return actions; }` (7147-7171):
  **unreachable**.
* `TopBar.java:90` builds the whole old sidebar (`buildSidebar`, 178-330: nodes, listeners, a height / width listener) at every start;
  nothing adds it to the scene (`NavRail` is the real one), yet `setCoins`, `setPlus`, `setAccount` keep filling it.
* `InstanceDetailView.java:349-409` builds the "SWITCH VERSION" card (379-401) and throws it away: `LauncherApp` / `build` uses only
  `aside.getChildren().getFirst()` (the profile check). `828-836`: **"+ Add mods" and "Import file" buttons are created and never
  added** (the prompt text set at 768 is overwritten at 936), so `buildSearchView` (1502-1617) is unreachable; picking a file from
  disk still works through the Add panel's drop zone (click or drop).
* `DatapacksTabView.java:302-303`: `openBrowse` is never used, so `buildBrowseView` (431-568) and `buildDatapackCard` are dead.
* `LauncherApp.java:6780-6880` `libraryTile` (with the "Kill all (N)" button), `6755` `filterChip`, `3252-3690` the old Home hero / recent /
  what's new, `4025` `profileMenu`: unused since the glass redesign.
* `CustomizeView.java:120-125` forces the tab to one of five, so `menuSettings` / `styleCard` / `drawWindow` / `playMenu` (the "menu" tab,
  532-820) and `launcherSettings` (916-961) never show; `FriendsView.buildRequests / buildBlocked / personRow` (867-914) likewise.
* `DiscoverView.java:368` `rewardRow` and its "Preview it" buttons are never called.
* `SkinsSection.build` (39-251) is never called (only its static helpers are used); `TestingView`'s page builder is unreachable
  (`showTesting` opens the Tester window).
* `InstanceDetailView.java:2065`: the permission dialog says "Windows (or another program)" also on Linux and macOS.
* `LauncherApp.java:4777-4783` (`showFriends`): `friendsTabParty = null;` runs right after the width listener is registered, so the listener never sees
  `TRUE` and `showParty()` never forces the party column on a narrow page (harmless: the minimum window is 1240 px wide, the column shows above 980).
  Rust remembers the flag, so it would force it.
* `LauncherApp.java:3501` `playedLine` only feeds `InstanceDetailView.Header.meta`, which `InstanceDetailView` never reads.
* `LauncherApp.java:6987-6989` (`checkForUpdates`, manual): sets `availableUpdate` / `requiredUpdate` and redraws the bell on success but not when
  GitHub is unreachable; the same place keeps `availableUpdate` while the test channel starts a check only through the Shift branch in Settings.



## Appendix A: every Java string with no Rust twin (352 of 5563 user-facing literals)

Sorted by what the literal is. "dead Java code" is code nothing calls (`deadcode.py`); the rest is checked by hand in the sections above.


### user-visible candidate (118)

| Java | text | verdict |
|---|---|---|
| LauncherApp.java:267 | `/net/veloclient/launcher/fonts/Audiowide-Regular.ttf` | N/A: the fonts are embedded (res.rs) |
| LauncherApp.java:1032 | ` hero=` | dev: tour self-check text |
| LauncherApp.java:1032 | ` layers=` | dev: tour self-check text |
| LauncherApp.java:1082 | ` (incl. intro), first Home frame %d ms later - %d ms after main` | dev: -Dvelo.startupProbe text |
| LauncherApp.java:2300 | `Europe/Berlin` | ported: Berlin date as UTC+1 (home/mod.rs) |
| LauncherApp.java:3507 | ` h played` | dead Java code: old Home hero (buildHomeHero) |
| LauncherApp.java:3507 | ` min played` | dead Java code: old Home hero (buildHomeHero) |
| LauncherApp.java:4832 | `yo, you on tonight?` | dev: -Dvelo.launcherDemo demo chat |
| LauncherApp.java:4832 | `yeah, just finishing my base` | dev: -Dvelo.launcherDemo demo chat |
| LauncherApp.java:4833 | `nice - I'm in the bedwars queue on hypixel, join me when you're done` | dev: -Dvelo.launcherDemo demo chat |
| LauncherApp.java:5635 | `Couldn't open "` | N/A: Java exception path |
| LauncherApp.java:5637 | `\n\nThis profile's data may be from an older/incompatible launcher version.` | N/A: Java exception path |
| LauncherApp.java:5995 | `(?i)\.zip$` | pattern: .zip stripped from the default name (profiles.rs) |
| LauncherApp.java:7174 | `Update now` | Java bug: unreachable "Update now" (GAPS E) |
| doctor/CrashAnalyzer.java:499 | ` run "sudo sysctl fs.inotify.max_user_instances=512" (and put fs.inotify.max_user_instances=512 into` | ported: crash_analyzer.rs (inotify advice) |
| launch/GameJars.java:122 | ` (was the launcher built with ./gradlew :launcher:build?)` | N/A: gradle build hint |
| launch/GameJars.java:143 | ` (likely locked by another running instance of this profile) - it'll stay on its current version until that in` | ported as log: velo-core/mods.rs |
| launch/GameLauncher.java:196 | ` ms after Play (last phase ` | log text |
| launch/JavaRuntimeFallback.java:82 | ` - was the launcher built with ./gradlew :launcher:build?)` | N/A: gradle build hint |
| launch/UpdateService.java:632 | ` /norestart /l*v "` | ported: velo-system/update_service.rs (msiexec arguments) |
| ui/BugReportDialog.java:309 | `\n(couldn't attach the game log: ` | log text inside the sent report |
| ui/BugReportDialog.java:315 | `(--accessToken\s+)\S+\|eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}` | ported: velo-system/update_reports.rs (token redaction) |
| ui/CosmeticsView.java:2097 | `\.png$` | pattern |
| ui/CrashReportDialog.java:394 | `(?i)^velo-client-` | pattern |
| ui/CustomizeView.java:207 | `The Velo menu and every Velo window. Click the preview to play the animation again.` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:528 | `Warm, calm, almost solid` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:528 | `See-through with a sheen` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:529 | `Flat and quiet` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:529 | `A soft halo in your accent` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:529 | `Bright edges on black` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:530 | `Your theme colour, deep shadow` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:545 | `Spring (Velo)` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:546 | `Slide up` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:546 | `Slide down` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:546 | `From the right` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:547 | `From the left` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:547 | `Drop and bounce` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:547 | `Unfold` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:550 | `To the left` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:550 | `To the right` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:553 | `Switching pages` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:555 | `Slower ... faster` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:560 | `Darken the game` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:918 | `Your own picture or animated GIF behind the big card on Home. It always covers the whole card - ` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:919 | `cropped evenly, never stretched. PNG, JPG or GIF up to ` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:923 | `Choose image or GIF` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:929 | `Images and GIFs` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:936 | `Home background set` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:942 | `Use Ridgeline` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/CustomizeView.java:1467 | `Velo's Ridgeline (no picture chosen)` | dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs) |
| ui/DatapacksTabView.java:441 | `Browse datapacks for Minecraft ` | dead: buildBrowseView (openBrowse is never used) |
| ui/DatapacksTabView.java:449 | `Search datapacks...` | dead: buildBrowseView (openBrowse is never used) |
| ui/DatapacksTabView.java:535 | `Install...` | dead: buildBrowseView (openBrowse is never used) |
| ui/InstanceDetailView.java:379 | `SWITCH VERSION` | built, never shown: the SWITCH VERSION card (only the first aside card is placed) |
| ui/InstanceDetailView.java:381 | `Velo checks every mod first and shows what changes before anything moves.` | built, never shown: the SWITCH VERSION card (only the first aside card is placed) |
| ui/InstanceDetailView.java:768 | `Filter installed ` | overwritten: the prompt is set to "Filter" at 936 |
| ui/InstanceDetailView.java:828 | `+  Add mods` | built, never added: "Add mods" / "Import file" toolbar buttons |
| ui/InstanceDetailView.java:830 | `Browse and install from Modrinth` | built, never added: "Add mods" / "Import file" toolbar buttons |
| ui/InstanceDetailView.java:834 | ` you downloaded yourself` | built, never added: "Add mods" / "Import file" toolbar buttons |
| ui/InstanceDetailView.java:838 | `Jar files` | built, never added: "Add mods" / "Import file" toolbar buttons |
| ui/InstanceDetailView.java:838 | `Zip files` | built, never added: "Add mods" / "Import file" toolbar buttons |
| ui/InstanceDetailView.java:1511 | `Browse Modrinth ` | dead: buildSearchView (only reachable from the unadded button) |
| ui/InstanceDetailView.java:1519 | `Search Modrinth (e.g. Sodium, minimap, shaders)...` | dead: buildSearchView (only reachable from the unadded button) |
| ui/InstanceDetailView.java:1820 | `Install...` | dead: buildSearchView (only reachable from the unadded button) |
| ui/MediaView.java:183 | `\.(avi\|mp4)$` | pattern |
| ui/MediaView.java:613 | `\.avi$` | pattern |
| ui/SignInDialog.java:125 | `Unexpected error: ` | N/A: Java exception path |
| ui/SkinsSection.java:40 | `Add skins below, then click Equip - it changes your skin on your Minecraft account.` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:44 | `Username or UUID` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:46 | `Add player's skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:48 | `Slim arms (for PNGs)` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:49 | `Import PNG...` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:69 | `Your current skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:70 | `Sign in to see your skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:78 | `  ·  Slim` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:78 | `  ·  Classic` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:80 | `Couldn't load your skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:88 | `Couldn't load this skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:106 | `'s skin.` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:119 | `\.png$` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:170 | `. Servers show it the next time you join.` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:228 | `Current skin` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:230 | `On your account` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:231 | `Save copy` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/SkinsSection.java:240 | `Saved your current skin as "` | dead: SkinsSection.build is never called (only its static helpers) |
| ui/TesterWindow.java:1083 | ` file attached` | ported: tester/lists.rs:367 (built with format!) |
| ui/TesterWindow.java:1083 | ` files attached` | ported: tester/lists.rs:367 (built with format!) |
| ui/TestingView.java:49 | `Loading the tester builds...` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:90 | `Sign in and connect to the Velo Network to see the tester builds.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:96 | `You're not a tester (yet)` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:97 | `Tester builds are only for players with the Tester role on the Velo Discord. Got the role? Link your account w` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:98 | `in Discord - it can take up to five minutes to show up here.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:106 | `No tester builds yet` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:106 | `The first one shows up here as soon as it's uploaded.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:132 | `Everything in development lands here first. Try what's new, tell us what works and what breaks.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:138 | `YOU'RE ON` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:155 | ` is downloaded - restart to start it.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:158 | ` is out - get it now.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:161 | `You have the newest tester build.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:179 | ` is ready - restart to start it.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:224 | `You're on this` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:248 | `WHAT CHANGED` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:270 | `WHAT TO TEST  ·  ` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:290 | `Used in game` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:300 | `Not tested` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:303 | `Skipped` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:360 | `Per build: downloaded, launched, minutes played, test items answered, broken reports. Only you see this.` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:368 | `Nobody yet - give someone the Tester role on Discord (they need to /link their account).` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:386 | `never active` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:420 | `not downloaded` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:427 | ` launches  ·  ` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:427 | ` min  ·  ` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TestingView.java:462 | ` day ago` | dead: the Testing page (the nav row opens the Tester window) |
| ui/TopBar.java:288 | `Switch account` | dead: the old sidebar is built and never shown |
| ui/TopBar.java:590 | `Get it` | dead: the old sidebar is built and never shown |
| ui/UpdateDialog.java:186 | `  ·  try ` | ported: update_flow.rs describe |
| ui/VersionMigration.java:289 | `Couldn't check the mods (` | closed by the method audit: version_migration.rs `failed_text` / `checked` ("Couldn't check the mods (...)" + Back, a panic in the check ends there) |
| ui/glass/Glass.java:241 | `;-fx-background-color: transparent;` | internal style string |

### dead Java code (46)

| Java | text | line of code |
|---|---|---|
| LauncherApp.java:2253 | `Couldn't build What's new` | `LauncherLog.warn("Couldn't build What's new", error);` |
| LauncherApp.java:3302 | `WELCOME TO VELO` | `Label over = new Label("WELCOME TO VELO");` |
| LauncherApp.java:3304 | `Create your first profile` | `Label title = new Label("Create your first profile");` |
| LauncherApp.java:3307 | `A profile is a Minecraft version with its own mods, packs and settings.` | `Label sub = new Label("A profile is a Minecraft version with its own mods, packs and setti` |
| LauncherApp.java:3323 | `RUNNING NOW` | `Label over = new Label(running ? "RUNNING NOW" : QuickLaunchStore.loadAll().isEmpty() ? "R` |
| LauncherApp.java:3323 | `READY TO PLAY` | `Label over = new Label(running ? "RUNNING NOW" : QuickLaunchStore.loadAll().isEmpty() ? "R` |
| LauncherApp.java:3331 | `through your ` | `Label meta = new Label(serverName != null ? "through your " + instance.name() + " profile"` |
| LauncherApp.java:3348 | `ON VELO · TODAY` | `Label onVelo = heroStat(stats, "ON VELO · TODAY", "…", true);` |
| LauncherApp.java:3490 | `Your party is ready` | `Label line = new Label(others.isEmpty() ? "Your party is ready" : others.size() == 1 ? "In` |
| LauncherApp.java:3490 | `In a party with ` | `Label line = new Label(others.isEmpty() ? "Your party is ready" : others.size() == 1 ? "In` |
| LauncherApp.java:3493 | `Open party` | `Label open = new Label("Open party");` |
| LauncherApp.java:3522 | `  ·  offline` | `pill.setText(address + "  ·  offline");` |
| LauncherApp.java:3540 | `Party · ` | `Button pill = new Button("Party · " + count + (lead ? " · you lead" : ""));` |
| LauncherApp.java:3540 | ` · you lead` | `Button pill = new Button("Party · " + count + (lead ? " · you lead" : ""));` |
| LauncherApp.java:3555 | `All news` | `Label all = new Label("All news");` |
| LauncherApp.java:3565 | `News shows up here once you're online.` | `Label none = new Label("News shows up here once you're online.");` |
| LauncherApp.java:3586 | `Jump back in` | `Label title = new Label("Jump back in");` |
| LauncherApp.java:3619 | `or import from Lunar, Modrinth...` | `Label addSub = new Label("or import from Lunar, Modrinth...");` |
| LauncherApp.java:3641 | `); -fx-background-radius: 14 14 0 0;` | `+ webColor(tint.deriveColor(0, 1, 0.18, 0.9)) + "); -fx-background-radius: 14 14 0 0;");` |
| LauncherApp.java:3680 | ` for Play` | `Tooltip.install(tile, new Tooltip("Pick " + name.getText() + " for Play"));` |
| LauncherApp.java:4029 | `More profile options` | `more.setTooltip(new Tooltip("More profile options"));` |
| LauncherApp.java:6811 | `Kill all (` | `Button kill = new Button(running > 1 ? "Kill all (" + running + ")" : "Kill");` |
| LauncherApp.java:6814 | `End the game right away - unsaved progress is lost. Stop (in the launch bar) closes it normally.` | `kill.setTooltip(new javafx.scene.control.Tooltip("End the game right away - unsaved progre` |
| ui/DiscoverView.java:379 | ` min here  ·  free` | `Label headline = new Label(minutes > 0 ? "Play " + minutes + " min here  ·  free" : "Free ` |
| ui/DiscoverView.java:379 | `Free reward` | `Label headline = new Label(minutes > 0 ? "Play " + minutes + " min here  ·  free" : "Free ` |
| ui/DiscoverView.java:380 | `; -fx-font-size: 11.5px; -fx-font-weight: 800;` | `headline.setStyle("-fx-text-fill: " + accent + "; -fx-font-size: 11.5px; -fx-font-weight: ` |
| ui/DiscoverView.java:391 | `12; -fx-background-radius: 10; -fx-padding: 6 8 6 6;` | `row.setStyle("-fx-background-color: " + accent + "12; -fx-background-radius: 10; -fx-paddi` |
| ui/DiscoverView.java:408 | `Preview it` | `look.setTooltip(new javafx.scene.control.Tooltip("Preview it"));` |
| ui/DiscoverView.java:440 | ` Cloak Cloak` | `String line = String.join(" + ", names.stream().map(n -> n.replace(" Cloak Cloak", " Cloak` |
| ui/DiscoverView.java:440 | ` Aura Aura` | `String line = String.join(" + ", names.stream().map(n -> n.replace(" Cloak Cloak", " Cloak` |
| ui/ErrorDialog.java:109 | ` crashed shortly after starting (exit code ` | `? instance.name() + " crashed shortly after starting (exit code " + exitCode + "). This is` |
| ui/ErrorDialog.java:109 | `). This is usually an ` | `? instance.name() + " crashed shortly after starting (exit code " + exitCode + "). This is` |
| ui/ErrorDialog.java:110 | `incompatibility between installed mods/shaders rather than a Velo Client bug - check the ` | `+ "incompatibility between installed mods/shaders rather than a Velo Client bug - check th` |
| ui/ErrorDialog.java:111 | `details below for the actual cause.` | `+ "details below for the actual cause."` |
| ui/ErrorDialog.java:112 | ` exited unexpectedly with code ` | `: instance.name() + " exited unexpectedly with code " + exitCode + ".";` |
| ui/ErrorDialog.java:114 | `Minecraft exited unexpectedly` | `show(owner, "Minecraft exited unexpectedly", message, details, folderToOpen);` |
| ui/FriendsView.java:661 | `Requests (` | `segment(state.incoming.isEmpty() ? "Requests" : "Requests (" + state.incoming.size() + ")"` |
| ui/FriendsView.java:871 | `No pending requests.` | `box.getChildren().add(muted("No pending requests."));` |
| ui/FriendsView.java:877 | `Deny` | `Button deny = new Button("Deny");` |
| ui/FriendsView.java:884 | `Nothing waiting on others.` | `box.getChildren().add(muted("Nothing waiting on others."));` |
| ui/FriendsView.java:890 | `Waiting - sent ` | `box.getChildren().add(personRow(request.uuid, request.username, "Waiting - sent " + ago(re` |
| ui/FriendsView.java:900 | `Blocked players can't message you or send friend requests until you unblock them. They're never told.` | `box.getChildren().add(muted("Blocked players can't message you or send friend requests unt` |
| ui/InstanceDetailView.java:962 | `ADD FROM MODRINTH` | `Label heading = new Label("ADD FROM MODRINTH");` |
| ui/InstanceDetailView.java:984 | `searching for "` | `hint.setText("searching for \"" + text + "\"...");` |
| ui/InstanceDetailView.java:1001 | `Modrinth didn't answer - try again in a moment` | `hint.setText("Modrinth didn't answer - try again in a moment");` |
| ui/InstanceDetailView.java:1013 | `nothing new for "` | `hint.setText(cards.getChildren().isEmpty() ? "nothing new for \"" + text + "\" on " + inst` |

### dev/tour -D flag (38)

| Java | text | line of code |
|---|---|---|
| ClassPreloader.java:21 | `velo.noPreload` | `if (System.getProperty("velo.noPreload") != null) {` |
| LauncherApp.java:275 | `velo.fontDebug` | `} else if (Boolean.getBoolean("velo.fontDebug")) {` |
| LauncherApp.java:583 | `velo.runPageShot` | `String runShot = System.getProperty("velo.runPageShot");` |
| LauncherApp.java:590 | `velo.runPageLog` | `java.nio.file.Path.of(System.getProperty("velo.runPageLog")), "luckysmp.net");` |
| LauncherApp.java:779 | `velo.tourWings` | `for (String id : System.getProperty("velo.tourWings", "").split(",")) {` |
| LauncherApp.java:892 | `[resizetest] step %d mouse=%.0f,%.0f stage=%.0f,%.0f %.0fx%.0f%n` | `Platform.runLater(() -> System.out.printf("[resizetest] step %d mouse=%.0f,%.0f stage=%.0f` |
| LauncherApp.java:904 | `velo.navRounds` | `for (int round = 0; round < Integer.getInteger("velo.navRounds", 2); round++) {` |
| LauncherApp.java:912 | `[navtiming] round %d %-9s build %5.1f ms  css+layout %5.1f ms  nodes %d%n` | `System.out.printf("[navtiming] round %d %-9s build %5.1f ms  css+layout %5.1f ms  nodes %d` |
| LauncherApp.java:918 | `velo.launcherTourOnly` | `String only = System.getProperty("velo.launcherTourOnly", "");` |
| LauncherApp.java:937 | `velo.tourHomeBg` | `String picture = System.getProperty("velo.tourHomeBg");` |
| LauncherApp.java:1008 | `velo.tourLauncherTour` | `if (System.getProperty("velo.tourLauncherTour") != null) {` |
| LauncherApp.java:1012 | `velo.tourTesterPage` | `if (System.getProperty("velo.tourTesterPage") != null) {` |
| LauncherApp.java:1061 | `velo.fxWatchdog` | `if (System.getProperty("velo.fxWatchdog") != null) {` |
| LauncherApp.java:1081 | `Startup: JVM to main ~%d ms, main to JavaFX %d ms, window (splash) up %d ms later, Home built %d ms after that` | `"Startup: JVM to main ~%d ms, main to JavaFX %d ms, window (splash) up %d ms later, Home b` |
| LauncherApp.java:1134 | `velo.launcherTourStay` | `long stay = Long.getLong("velo.launcherTourStay", 0);` |
| LauncherApp.java:1155 | `velo.launcherTourDwell` | `Long.getLong("velo.launcherTourDwell", 2600)));` |
| LauncherApp.java:1161 | `velo.launcherTourScale` | `double scale = Double.parseDouble(System.getProperty("velo.launcherTourScale", "1"));` |
| LauncherApp.java:4847 | `velo.launcherDemoPage` | `if ("settings".equals(System.getProperty("velo.launcherDemoPage"))) {` |
| LauncherApp.java:4862 | `velo.pageFlicker` | `String pageDir = System.getProperty("velo.pageFlicker");` |
| LauncherApp.java:4869 | `velo.pageFlickerTimes` | `if (Boolean.getBoolean("velo.pageFlickerTimes")) {` |
| LauncherApp.java:4878 | `[pageFlicker] slow frame at ` | `System.out.println("[pageFlicker] slow frame at " + ms + " ms: " + (now - last) / 1_000_00` |
| LauncherApp.java:4924 | `velo.friendsFlicker` | `String flickerDir = System.getProperty("velo.friendsFlicker");` |
| ui/InstanceDetailView.java:922 | `velo.tourModSearch` | `String tourSearch = System.getProperty("velo.tourModSearch");` |
| ui/InstanceDetailView.java:1160 | `velo.rowsGeneration` | `int generation = (int) list.getProperties().merge("velo.rowsGeneration", 1, (a, b) -> (Int` |
| ui/NativeWindowDrag.java:122 | `velo.noNativeDrag` | `if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux"` |
| ui/NativeWindowDrag.java:128 | `velo.nativeDrag` | `if (!desktop.contains("KDE") && !Boolean.getBoolean("velo.nativeDrag")) {` |
| ui/PlayerSkin3DView.java:802 | `velo.tourWave` | `private static final boolean TOUR_WAVE = Boolean.getBoolean("velo.tourWave");` |
| ui/PromoCapture.java:83 | `velo.promoOnly` | `String only = System.getProperty("velo.promoOnly", "");` |
| ui/RenderGate.java:94 | `velo.renderGate.seenAt` | `private static final String SEEN_AT = "velo.renderGate.seenAt";` |
| ui/RenderGate.java:95 | `velo.renderGate.seen` | `private static final String SEEN = "velo.renderGate.seen";` |
| ui/RenderGate.java:119 | `velo.renderGate.viewer` | `public static final String VIEWER = "velo.renderGate.viewer";` |
| ui/TesterLogging.java:48 | `velo.testerLogging` | `if (w.getProperties().containsKey("velo.testerLogging")) {` |
| ui/TesterWindow.java:107 | `velo.tourTesterPage` | `String tourPage = System.getProperty("velo.tourTesterPage");` |
| ui/TesterWindow.java:109 | `velo.tourTesterShot` | `String tourShot = System.getProperty("velo.tourTesterShot");` |
| ui/TopBar.java:431 | `velo.tourSidebarOpen` | `if (System.getProperty("velo.tourSidebarOpen") != null && System.getProperty("velo.launche` |
| ui/UiMotion.java:186 | `velo.cascadeY` | `node.getProperties().put("velo.cascadeY", b.getMinY() * 4 + b.getMinX() / 400);` |
| ui/VersionArt.java:110 | `velo.versionArtNoCache` | `if (!Boolean.getBoolean("velo.versionArtNoCache")) {` |
| ui/glass/HomePanels.java:103 | `velo.progressWatch` | `card.getProperties().put("velo.progressWatch", progressWatch);` |

### log or exception text (71)

| Java | text | line of code |
|---|---|---|
| LauncherApp.java:274 | ` didn't load` | `LauncherLog.warn("Font " + file + " didn't load", null);` |
| LauncherApp.java:276 | ` -> family '` | `LauncherLog.info("Font " + file + " -> family '" + loaded.getFamily() + "', name '" + load` |
| LauncherApp.java:276 | `', name '` | `LauncherLog.info("Font " + file + " -> family '" + loaded.getFamily() + "', name '" + load` |
| LauncherApp.java:598 | `run page shot` | `LauncherLog.warn("run page shot", ex);` |
| LauncherApp.java:605 | `run page demo` | `LauncherLog.warn("run page demo", ex);` |
| LauncherApp.java:712 | `Tour folder not writable` | `LauncherLog.warn("Tour folder not writable", e);` |
| LauncherApp.java:1002 | `Tour advent` | `LauncherLog.warn("Tour advent", ex);` |
| LauncherApp.java:1031 | `TOUR: arcade did not start from a key press; focus=` | `LauncherLog.info("TOUR: arcade did not start from a key press; focus=" + stage.getScene().` |
| LauncherApp.java:1121 | `FPS %-20s %5.1f fps, worst frame %4.0f ms` | `LauncherLog.info(String.format(java.util.Locale.ROOT, "FPS %-20s %5.1f fps, worst frame %4` |
| LauncherApp.java:1171 | `Tour screenshot failed` | `LauncherLog.warn("Tour screenshot failed", ex);` |
| LauncherApp.java:2356 | `Advent calendar unavailable` | `LauncherLog.warn("Advent calendar unavailable", e);` |
| LauncherApp.java:4792 | `flicker: click friend row ` | `LauncherLog.info("flicker: click friend row " + index + " of " + rows.size());` |
| LauncherApp.java:4855 | `Settings demo screenshot failed` | `LauncherLog.warn("Settings demo screenshot failed", ex);` |
| LauncherApp.java:4903 | `page frame` | `LauncherLog.warn("page frame", ex);` |
| LauncherApp.java:4944 | `flicker frame` | `LauncherLog.warn("flicker frame", ex);` |
| LauncherApp.java:4971 | `Friends demo screenshot saved to ` | `LauncherLog.info("Friends demo screenshot saved to " + output);` |
| LauncherApp.java:4973 | `Friends demo screenshot failed` | `LauncherLog.warn("Friends demo screenshot failed", ex);` |
| LauncherApp.java:5027 | `Reward preview failed: ` | `net.veloclient.launcher.LauncherLog.info("Reward preview failed: " + e.getMessage());` |
| LauncherApp.java:5860 | `Couldn't look for other launchers` | `LauncherLog.warn("Couldn't look for other launchers", e);` |
| LauncherApp.java:6212 | `System check failed - launching anyway` | `LauncherLog.warn("System check failed - launching anyway", e);` |
| LauncherApp.java:6269 | `: checks done, ` | `LauncherLog.info("[play] " + instance.name() + ": checks done, " + (session == null ? "ask` |
| LauncherApp.java:6269 | `asking to sign in` | `LauncherLog.info("[play] " + instance.name() + ": checks done, " + (session == null ? "ask` |
| doctor/FixRunner.java:102 | `unknown Minecraft version ` | `throw new IOException("unknown Minecraft version " + instance.mcVersion());` |
| instance/InstancePaths.java:75 | `Failed to create instances directory: ` | `throw new RuntimeException("Failed to create instances directory: " + root(), e);` |
| instance/InstancePaths.java:85 | `Failed to create instance directory: ` | `throw new RuntimeException("Failed to create instance directory: " + dir, e);` |
| data/AppliedModpackStore.java:47 | `Failed to save applied modpack for instance ` | `throw new RuntimeException("Failed to save applied modpack for instance " + instanceId, e)` |
| data/DatapackRegistry.java:58 | `Failed to save datapack registry for ` | `throw new RuntimeException("Failed to save datapack registry for " + datapacksDir, e);` |
| data/InstalledAssetStore.java:95 | ` registry for instance ` | `throw new RuntimeException("Failed to save " + kind + " registry for instance " + instance` |
| data/QuickLaunchStore.java:72 | `Failed to save quick launch history` | `throw new RuntimeException("Failed to save quick launch history", e);` |
| data/SavedServerStore.java:71 | `Failed to save server list` | `throw new RuntimeException("Failed to save server list", e);` |
| data/VeloPaths.java:144 | `Failed to create Velo Client directory: ` | `throw new RuntimeException("Failed to create Velo Client directory: " + dir, e);` |
| theme/LauncherCustomThemeStore.java:58 | `Failed to save custom themes` | `throw new RuntimeException("Failed to save custom themes", e);` |
| theme/ThemeStore.java:60 | `Failed to save theme` | `throw new RuntimeException("Failed to save theme", e);` |
| modrinth/ModrinthClient.java:338 | `Interrupted contacting Modrinth` | `throw new IOException("Interrupted contacting Modrinth", e);` |
| social/LauncherSocial.java:410 | `Velo social: token refresh failed: ` | `LauncherLog.info("Velo social: token refresh failed: " + e);` |
| social/LauncherSocial.java:462 | `Velo website code: ` | `LauncherLog.info("Velo website code: " + e);` |
| social/LauncherSocial.java:481 | `Velo staff panel code: ` | `LauncherLog.info("Velo staff panel code: " + e);` |
| social/LauncherSocial.java:643 | `Party listener failed: ` | `LauncherLog.info("Party listener failed: " + e);` |
| social/LauncherSocial.java:750 | `Velo social listener failed: ` | `LauncherLog.info("Velo social listener failed: " + e);` |
| launch/AssetInstaller.java:75 | `Asset download interrupted` | `throw new IOException("Asset download interrupted", e);` |
| launch/AssetInstaller.java:78 | `Failed to download assets` | `throw cause instanceof IOException io ? io : new IOException("Failed to download assets", ` |
| launch/CdsArchive.java:70 | `Couldn't create the Java class-sharing archive: ` | `LauncherLog.info("Couldn't create the Java class-sharing archive: " + e.getMessage());` |
| launch/Downloader.java:62 | `Download interrupted: ` | `throw new IOException("Download interrupted: " + url, e);` |
| launch/FabricApiInstaller.java:84 | `Failed to install Ornithe Standard Libraries into ` | `throw new RuntimeException("Failed to install Ornithe Standard Libraries into " + modsDir,` |
| launch/FabricMetaService.java:38 | ` fetching Fabric loader profile for Minecraft ` | `throw new IOException("HTTP " + response.statusCode() + " fetching Fabric loader profile f` |
| launch/FabricMetaService.java:48 | `Interrupted fetching ` | `throw new IOException("Interrupted fetching " + url, e);` |
| launch/FabricMetaService.java:62 | ` fetching Ornithe's libraries for Minecraft ` | `throw new IOException("HTTP " + response.statusCode() + " fetching Ornithe's libraries for` |
| launch/ForeignClientJars.java:55 | `Couldn't check for other clients' mods in ` | `LauncherLog.warn("Couldn't check for other clients' mods in " + modsDir, e);` |
| launch/GameDataPaths.java:57 | `Failed to create game data directory: ` | `throw new RuntimeException("Failed to create game data directory: " + dir, e);` |
| launch/GameJars.java:146 | `Failed to install velo-client jar into ` | `throw new RuntimeException("Failed to install velo-client jar into " + modsDir, e);` |
| launch/GameLauncher.java:195 | `[launch] game process started ` | `net.veloclient.launcher.LauncherLog.info("[launch] game process started " + (System.nanoTi` |
| launch/GameLauncher.java:220 | `Library download interrupted` | `throw new IOException("Library download interrupted", e);` |
| launch/GameLauncher.java:223 | `Failed to download libraries` | `throw cause instanceof IOException io ? io : new IOException("Failed to download libraries` |
| launch/ImmediatelyFastConfig.java:40 | `Couldn't set ImmediatelyFast's fast_text_lookup off in ` | `LauncherLog.warn("Couldn't set ImmediatelyFast's fast_text_lookup off in " + file, e);` |
| launch/JavaRuntimeFallback.java:81 | `No bundled java runtime fallback found (missing ` | `throw new IOException("No bundled java runtime fallback found (missing " + resourcePath` |
| launch/JavaRuntimeProvider.java:77 | `Launcher runs on Java ` | `LauncherLog.info("Launcher runs on Java " + own + " but this version needs Java " + requir` |
| launch/JavaRuntimeProvider.java:151 | `Java download interrupted` | `throw new IOException("Java download interrupted", e);` |
| launch/JavaRuntimeProvider.java:153 | `Java download failed` | `throw e.getCause() instanceof IOException io ? io : new IOException("Java download failed"` |
| launch/LoaderVersions.java:106 | ` from Fabric Meta` | `throw new IOException("HTTP " + response.statusCode() + " from Fabric Meta");` |
| launch/MojangVersionService.java:47 | `Minecraft version "` | `throw new IOException("Minecraft version \"" + mcVersion + "\" not found in Mojang's versi` |
| launch/MojangVersionService.java:60 | `Interrupted fetching ` | `throw new IOException("Interrupted fetching " + url, e);` |
| launch/NativesExtractor.java:82 | ` is still in use (game closing, antivirus) - using ` | `net.veloclient.launcher.LauncherLog.info("A file in " + dir + " is still in use (game clos` |
| launch/PlusAddons.java:278 | `Couldn't check the Addons version in ` | `LauncherLog.warn("Couldn't check the Addons version in " + modsDir, e);` |
| ui/ClientImportView.java:135 | `Client import: looking for other clients failed` | `net.veloclient.launcher.LauncherLog.warn("Client import: looking for other clients failed"` |
| ui/DoctorPanel.java:212 | `Doctor ring failed` | `net.veloclient.launcher.LauncherLog.warn("Doctor ring failed", e);` |
| ui/SignInDialog.java:107 | `After sign-in` | `net.veloclient.launcher.LauncherLog.warn("After sign-in", e);` |
| ui/TesterWindow.java:118 | `[tester] tour shot failed` | `LauncherLog.warn("[tester] tour shot failed", ex);` |
| ui/TesterWindow.java:294 | `[tester] plan preview unreadable: ` | `LauncherLog.warn("[tester] plan preview unreadable: " + e.getMessage(), null);` |
| ui/TesterWindow.java:1101 | `[tester] paste failed` | `LauncherLog.warn("[tester] paste failed", e instanceof Exception ex ? ex : null);` |
| ui/VersionArt.java:94 | `Version picture for ` | `net.veloclient.launcher.LauncherLog.warn("Version picture for " + version + " failed", e);` |
| ui/glass/Backdrop.java:233 | ` failed to render` | `net.veloclient.launcher.LauncherLog.warn("Backdrop " + id + " failed to render", e);` |

### JVM/platform/dev class (59)

| Java | text | line of code |
|---|---|---|
| ClassPreloader.java:42 | `Preloaded ` | `LauncherLog.info("Preloaded " + loaded + " classes in " + (System.nanoTime() - started) / ` |
| ClassPreloader.java:42 | ` classes in ` | `LauncherLog.info("Preloaded " + loaded + " classes in " + (System.nanoTime() - started) / ` |
| ClassPreloader.java:61 | `net.veloclient.launcher.LauncherApp` | `if (name.startsWith("net.veloclient.launcher.ui.") \|\| name.startsWith("net.veloclient.la` |
| data/GifFrames.java:93 | `ImageDescriptor` | `int left = intAttr(findChild(root, "ImageDescriptor"), "imageLeftPosition", 0);` |
| data/GifFrames.java:95 | `GraphicControlExtension` | `IIOMetadataNode gce = findChild(root, "GraphicControlExtension");` |
| data/GifFrames.java:182 | `LogicalScreenDescriptor` | `IIOMetadataNode descriptor = findChild(root, "LogicalScreenDescriptor");` |
| data/WingsCatalog.java:371 | `iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgYGBgAAAABQABpfZFQAAAAABJRU5ErkJggg==` | `"iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgYGBgAAAABQABpfZFQAAAAABJRU5Er` |
| net/ServerPinger.java:107 | `com.sun.jndi.dns.DnsContextFactory` | `env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");` |
| social/StoreApi.java:110 | `{"id":"tour_sale","name":"Black Friday","percent":50,"active":true,` | `JsonObject sale = com.google.gson.JsonParser.parseString("{\"id\":\"tour_sale\",\"name\":\` |
| social/StoreApi.java:111 | `"coins":true,"plus":true,"from":` | `+ "\"coins\":true,\"plus\":true,\"from\":" + (now - 3_600_000L) + ",\"until\":" + (now + 4` |
| social/StoreApi.java:119 | `{"price":5.0,"fullPrice":9.99,"yearlyPrice":50.0,"fullYearlyPrice":99.99,` | `catalog.add("plus", com.google.gson.JsonParser.parseString("{\"price\":5.0,\"fullPrice\":9` |
| social/StoreApi.java:120 | `"monthlyCoins":2000,"periodDays":30,"trialDays":7}` | `+ "\"monthlyCoins\":2000,\"periodDays\":30,\"trialDays\":7}"));` |
| launch/AppUpdate.java:127 | `[app] old .unpacking folder stays: ` | `UpdateService.log("[app] old .unpacking folder stays: " + e);` |
| launch/AppUpdate.java:203 | `[app] placed ` | `UpdateService.log("[app] placed " + out.getFileName() + " on attempt " + (attempt + 1));` |
| launch/AppUpdate.java:203 | ` on attempt ` | `UpdateService.log("[app] placed " + out.getFileName() + " on attempt " + (attempt + 1));` |
| launch/AppUpdate.java:281 | `The update has no launcher.jar (version ` | `throw new IOException("The update has no launcher.jar (version " + version + ")");` |
| launch/AppUpdate.java:287 | `-Djpackage.app-version` | `if (!o.getAsString().startsWith("-Djpackage.app-version")) {` |
| launch/AppUpdate.java:294 | `The update changes the launcher's Java options` | `throw new IOException("The update changes the launcher's Java options");` |
| launch/AppUpdate.java:300 | `The update needs another JavaFX (` | `throw new IOException("The update needs another JavaFX (" + name + ")");` |
| launch/AppUpdate.java:320 | `java-options=` | `if (line.startsWith("java-options=") && !line.startsWith("java-options=-Djpackage.app-vers` |
| launch/AppUpdate.java:320 | `java-options=-Djpackage.app-version` | `if (line.startsWith("java-options=") && !line.startsWith("java-options=-Djpackage.app-vers` |
| launch/AppUpdate.java:381 | `: launcher.jar ` | `UpdateService.log("[hop] not starting " + version + ": launcher.jar " + Files.isRegularFil` |
| launch/AppUpdate.java:412 | `net.veloclient.launcher.LauncherApp` | `Class<?> main = Class.forName("net.veloclient.launcher.LauncherApp", true, loader);` |
| launch/WindowsGpuPreference.java:22 | `HKCU\Software\Microsoft\DirectX\UserGpuPreferences` | `private static final String KEY = "HKCU\\Software\\Microsoft\\DirectX\\UserGpuPreferences"` |
| launch/WindowsGpuPreference.java:33 | `(?i)java\.exe$` | `for (String path : new String[] {exe, exe.replaceFirst("(?i)java\\.exe$", "javaw.exe")}) {` |
| launch/WindowsProcessBoost.java:124 | `Couldn't boost the game process` | `LauncherLog.warn("Couldn't boost the game process", e);` |
| ui/AdventCalendar.java:893 | `RRRRRRyyRRRRRR` | `"RRRRRRyyRRRRRR",` |
| ui/AuraFx.java:691 | `atlas@` | `atlas = onDisk("atlas@" + CELL_PX, () -> {` |
| ui/Clipboards.java:55 | `Clipboard (JavaFX): ` | `LauncherLog.info("Clipboard (JavaFX): " + e);` |
| ui/Clipboards.java:67 | `Clipboard (AWT): ` | `LauncherLog.info("Clipboard (AWT): " + e);` |
| ui/Clipboards.java:82 | `Clipboard (clip.exe): ` | `LauncherLog.info("Clipboard (clip.exe): " + e);` |
| ui/DressedPlayer.java:33 | `Could not read the equipped cloak` | `LauncherLog.warn("Could not read the equipped cloak", e);` |
| ui/DressedPlayer.java:63 | `Could not read the equipped cosmetics` | `LauncherLog.warn("Could not read the equipped cosmetics", e);` |
| ui/DressedPlayer.java:82 | `Could not render the 3D player with cosmetics - showing the plain skin` | `LauncherLog.warn("Could not render the 3D player with cosmetics - showing the plain skin",` |
| ui/DressedPlayer.java:87 | `Could not render the 3D player` | `LauncherLog.warn("Could not render the 3D player", e);` |
| ui/DressedPlayer.java:146 | `Could not render a party member's look - showing the plain player` | `LauncherLog.warn("Could not render a party member's look - showing the plain player", e);` |
| ui/DressedPlayer.java:181 | `Could not render the idle player - showing the plain one` | `LauncherLog.warn("Could not render the idle player - showing the plain one", e);` |
| ui/FxStallWatchdog.java:43 | `FX STALL ` | `LauncherLog.info("FX STALL " + waited + "ms  ours: " + ours + "  \| top: " + top);` |
| ui/FxStallWatchdog.java:43 | `ms  ours: ` | `LauncherLog.info("FX STALL " + waited + "ms  ours: " + ours + "  \| top: " + top);` |
| ui/FxStallWatchdog.java:43 | `  \| top: ` | `LauncherLog.info("FX STALL " + waited + "ms  ours: " + ours + "  \| top: " + top);` |
| ui/NativeWindowDrag.java:91 | `window lookup` | `disable("window lookup", t);` |
| ui/NativeWindowDrag.java:98 | `com.sun.javafx.stage.WindowHelper` | `Object peer = Class.forName("com.sun.javafx.stage.WindowHelper").getMethod("getPeer", java` |
| ui/NativeWindowDrag.java:114 | `com.sun.glass.ui.Window` | `return glass == null ? 0 : (long) Class.forName("com.sun.glass.ui.Window").getMethod("getN` |
| ui/NativeWindowDrag.java:141 | `Window drag: not an X11 display - moving the window ourselves` | `LauncherLog.info("Window drag: not an X11 display - moving the window ourselves");` |
| ui/NativeWindowDrag.java:158 | `Window drag: native ` | `LauncherLog.info("Window drag: native " + what + " unavailable (" + t + ") - moving the wi` |
| ui/NativeWindowDrag.java:158 | ` unavailable (` | `LauncherLog.info("Window drag: native " + what + " unavailable (" + t + ") - moving the wi` |
| ui/NativeWindowDrag.java:158 | `) - moving the window ourselves` | `LauncherLog.info("Window drag: native " + what + " unavailable (" + t + ") - moving the wi` |
| ui/PlayerSkin3DView.java:133 | `No JavaFX 3D on this PC (prism ` | `net.veloclient.launcher.LauncherLog.info("No JavaFX 3D on this PC (prism " + System.getPro` |
| ui/PlayerSkin3DView.java:134 | `) - players are shown flat` | `+ ") - players are shown flat");` |
| ui/PromoCapture.java:75 | `promo folder` | `LauncherLog.warn("promo folder", e);` |
| ui/PromoCapture.java:106 | `[promo] done` | `LauncherLog.info("[promo] done");` |
| ui/PromoCapture.java:125 | `[promo] step failed` | `LauncherLog.warn("[promo] step failed", ex);` |
| ui/PromoCapture.java:158 | `[promo] times` | `LauncherLog.warn("[promo] times", ex);` |
| ui/PromoCapture.java:207 | `{"scale":2,"window":[` | `StringBuilder json = new StringBuilder("{\"scale\":2,\"window\":[" + (int) stage.getScene(` |
| ui/PromoCapture.java:207 | `],"layers":[` | `StringBuilder json = new StringBuilder("{\"scale\":2,\"window\":[" + (int) stage.getScene(` |
| ui/PromoCapture.java:221 | `{"file":"l%d.png","cls":"%s","x":%.1f,"y":%.1f,"w":%.1f,"h":%.1f}` | `"{\"file\":\"l%d.png\",\"cls\":\"%s\",\"x\":%.1f,\"y\":%.1f,\"w\":%.1f,\"h\":%.1f}", n,` |
| ui/PromoCapture.java:230 | `[promo] layers` | `LauncherLog.warn("[promo] layers", e);` |
| ui/PromoCapture.java:258 | `[promo] write ` | `LauncherLog.warn("[promo] write " + file, e);` |
| ui/TesterLogging.java:41 | `[ui] window closed: ` | `LauncherLog.info("[ui] window closed: " + describeWindow(w));` |

### date pattern / regex / property key (20)

| Java | text | line of code |
|---|---|---|
| NativeCrashCheck.java:45 | `hs_err_pid\d+\.log` | `for (Path file : (Iterable<Path>) files.filter(f -> f.getFileName().toString().matches("hs` |
| doctor/Doctor.java:65 | `(?s).*\b\w+(Exception\|Error)\b.*` | `if (crashIssues.isEmpty() && exitCode != 0 && (text == null \|\| !CrashAnalyzer.errorsOnly` |
| data/ClientImport.java:697 | `(?i)\.jar$` | `Matcher m = MC_VERSION.matcher(file.replaceAll("(?i)\\.jar$", ""));` |
| data/ClientImport.java:1243 | `(?m)^\s*modId\s*=\s*"([^"]+)"` | `Matcher m = Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"").matcher(new String(in.r` |
| data/ProfileShare.java:102 | `^VELO-?` | `String clean = code.strip().toUpperCase(java.util.Locale.ROOT).replaceFirst("^VELO-?", "")` |
| theme/ThemeRadii.java:22 | `(-fx-(?:background\|border)-radius)\s*:\s*([^;]+);` | `private static final Pattern DECL = Pattern.compile("(-fx-(?:background\|border)-radius)\\` |
| launch/FabricApiInstaller.java:159 | `<version>([^<]+)</version>` | `var m = java.util.regex.Pattern.compile("<version>([^<]+)</version>").matcher(response.bod` |
| launch/MemoryPlanner.java:326 | `-Xmx(\d+)([mMgG])` | `private static final java.util.regex.Pattern XMX = java.util.regex.Pattern.compile("-Xmx(\` |
| ui/AccountProfileView.java:153 | `MMMM yyyy` | `+ DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault()` |
| ui/AccountProfileView.java:316 | `MMM d, HH:mm` | `String expiry = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH).withZone(ZoneI` |
| ui/BugReportDialog.java:236 | `d MMM` | `Label when = new Label(at == 0 ? "" : "Sent " + java.time.format.DateTimeFormatter.ofPatte` |
| ui/BugReportsView.java:51 | `d MMM yyyy, HH:mm` | `private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:` |
| ui/CrashReportDialog.java:362 | `^[\w.$]+(Exception\|Error)(: .*)?$` | `if (line.matches("^[\\w.$]+(Exception\|Error)(: .*)?$")) {` |
| ui/MediaView.java:62 | `d MMM yyyy, HH:mm` | `private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:` |
| ui/MediaView.java:732 | `d MMM yyyy` | `? "Online until " + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(Zon` |
| ui/NewsUi.java:215 | `d MMM yyyy` | `return day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));` |
| ui/OwnerReports.java:68 | `MMM d, HH:mm` | `String when = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())` |
| ui/ReferralView.java:223 | `MMM d` | `.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Loca` |
| ui/StoreView.java:1544 | `d MMMM` | `.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.ENGLISH));` |
| ui/WorldsTabView.java:50 | `d MMM yyyy, HH:mm` | `private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:` |

## Appendix B: identifier-like literals (keys, style classes, -D names, paths) with no Rust twin (301)

Mostly style classes that the Rust side builds with `format!` (`tw-answer-{kind}`), dead UI (sidebar, Testing page, Arcade CSS ids) and JVM property names.

- **ClassPreloader.java**: `velo.noPreload`@21, `velo-preload`@24, `module-info`@57, `net.veloclient.launcher.ui.`@61, `net.veloclient.launcher.LauncherApp`@61
- **LauncherApp.java**: `jdk.gtk.version`@150, `XDG_SESSION_TYPE`@156, `prism.vsync`@156, `javafx.animation.pulse`@160, `velo.fontDebug`@275, `velo.runPageShot`@583, `velo.runPageLog`@590, `velo.promo`@611, `velo.tourWings`@779, `velo.navRounds`@904, `velo.launcherTourOnly`@918, `vibe`@928, `velo.tourHomeBg`@937, `velo.tourLauncherTour`@1008, `velo.tourTesterPage`@1012, `velo.fxWatchdog`@1061, `velo.launcherTourStay`@1134, `velo.launcherTourDwell`@1155, `velo.launcherTourScale`@1161, `CONNECT`@1590, `Europe/Berlin`@2300, `hero-title`@3329, `hero-sub`@3332, `hero-stats`@3337, `PLAYED`@3346, `hero-stat-label`@3377, `hero-stat-value`@3379, `hero-stat-first`@3387, `hero-stat`@3387, `hero-party-head`@3483, `pill-blue`@3541, `tile-play`@3646, `velo-minimize-when-shown`@3915, `velo.launcherDemoPage`@4847, `velo.pageFlicker`@4862, `velo.pageFlickerTimes`@4869, `velo.friendsFlicker`@4924, `velo-reward-preview`@5016, `icon-action-button`@5591, `icon-action-button-danger`@5593, `velo-cli-launch`@6122, `velo-prelaunch`@6204, `badge-mono`@6868, `velo-update-check`@7018, `velo-update-background`@7153, `velo-update-restart`@7214, `settings-rail-item`@7460, `section-heading`@7639
- **LauncherLog.java**: `java.version`@61
- **NativeCrashCheck.java**: `user.home`@35, `java.io.tmpdir`@36, `prism.order`@100
- **data/ClientImport.java**: `user.home`@167
- **data/GifFrames.java**: `javax_imageio_gif_image_1.0`@91, `ImageDescriptor`@93, `imageLeftPosition`@93, `imageTopPosition`@94, `GraphicControlExtension`@95, `delayTime`@96, `disposalMethod`@97, `restoreToPrevious`@117, `restoreToBackgroundColor`@127, `javax_imageio_gif_stream_1.0`@181, `LogicalScreenDescriptor`@182, `logicalScreenWidth`@186, `logicalScreenHeight`@186
- **data/VeloPaths.java**: `user.home`@27
- **launch/AppUpdate.java**: `launcher.jar`@101, `javaOptions`@285, `jpackage.app-version`@403, `net.veloclient.launcher.LauncherApp`@412, `javax.`@441
- **launch/CdsArchive.java**: `velo-cds-dump`@74
- **launch/GameDataPaths.java**: `version.json`@29
- **launch/LaunchErrors.java**: `abort`@46
- **launch/OsRules.java**: `darwin`@64
- **launch/PerformanceModsInstaller.java**: `simple-voice-chat`@636, `xaerominimap`@637, `xaeroworldmap`@638
- **launch/TesterUpdate.java**: `launcher.jar`@54, `velo-tester-restart`@98
- **launch/UpdateReports.java**: `java.version`@39
- **launch/UpdateService.java**: `velo-update-watchdog`@1106
- **net/ServerPinger.java**: `java.naming.factory.initial`@107, `com.sun.jndi.dns.DnsContextFactory`@107, `java.naming.provider.url`@108, `dns:`@108, `com.sun.jndi.dns.timeout.initial`@109, `com.sun.jndi.dns.timeout.retries`@110
- **sandbox/Arcade.java**: `arcade-scrim`@682, `arcade-menu`@685, `arcade-title`@710, `arcade-sub`@714, `arcade-recipe-name`@722, `arcade-need-missing`@727, `arcade-need-ok`@737, `arcade-recipe`@752, `arcade-hud-button`@886, `arcade-danger`@1001, `arcade-slider`@1067, `arcade-volume`@1081, `arcade-tile-name`@1108, `arcade-tile-text`@1110, `arcade-game-tile`@1112, `arcade-game-tile-on`@1114, `arcade-button`@1169, `arcade-slot`@1284, `arcade-slot-hotbar`@1286, `arcade-slot-selected`@1289, `arcade-count`@1301, `arcade-recipe-off`@1354
- **sandbox/ChipAudio.java**: `velo-arcade-music`@77
- **schematic/PhantomMarketClient.java**: `colorHex`@46, `authorUsername`@53, `downloadCount`@54, `viewCount`@55, `displayType`@56
- **theme/ThemeRadii.java**: `java.io.tmpdir`@72, `velo-launcher-corners-`@72
- **ui/AdventCalendar.java**: `RRRRRRyyRRRRRR`@893
- **ui/AuraFx.java**: `fx-stills`@220, `velo.killfx.restart`@437
- **ui/AuraPreviewExport.java**: `build/aura-previews`@27, `killfx-`@80
- **ui/BugReportDialog.java**: `java.version`@134
- **ui/BugReportsView.java**: `user.home`@268
- **ui/ClipPlayerView.java**: `velo-ffmpeg`@214, `velo-clip-open`@241
- **ui/Clipboards.java**: `clip.exe`@74
- **ui/CosmeticUi.java**: `velo-cape-decoder`@57
- **ui/CosmeticsView.java**: `velo-skin-autocopy`@2168
- **ui/CrashReportDialog.java**: `velo-crash-telemetry`@294, `java.version`@381, `java.vendor`@381
- **ui/CustomizeView.java**: `spring`@545, `slide-up`@546, `slide-down`@546, `slide-left`@546, `slide-right`@547, `Unfold`@547
- **ui/DatapacksTabView.java**: `Install...`@535
- **ui/DiscoverView.java**: `velo-partner-reward`@414
- **ui/FriendsView.java**: `utab-active`@682, `INCOMING`@869, `Deny`@877, `sidebar-section-title`@1017
- **ui/FxStallWatchdog.java**: `velo-fx-watchdog`@46
- **ui/InstanceDetailView.java**: `velo.menu`@151, `aside-chip-on`@391, `aside-chip`@391, `velo.tourModSearch`@922, `velo.rowsGeneration`@1160, `Install...`@1820
- **ui/ItemPage.java**: `gift-form`@256
- **ui/LauncherErrors.java**: `velo-bug-report`@164, `java.version`@192
- **ui/LoaderPicker.java**: `velo.value`@48
- **ui/MediaView.java**: `velo-media`@65, `user.home`@841
- **ui/NativeWindowDrag.java**: `com.sun.javafx.stage.WindowHelper`@98, `getPeer`@98, `getPlatformWindow`@105, `com.sun.glass.ui.Window`@114, `getNativeWindow`@114, `velo.noNativeDrag`@122, `XDG_CURRENT_DESKTOP`@127, `KDE`@128, `velo.nativeDrag`@128, `libgdk-3.so.0`@133, `gdk_display_get_default`@134, `gdk_x11_display_get_type`@136, `libgobject-2.0.so.0`@137, `g_type_check_instance_is_a`@137, `gdk_x11_window_lookup_for_display`@144, `gdk_window_begin_resize_drag`@146, `gdk_window_begin_move_drag`@148
- **ui/OwnerPreviews.java**: `velo-owner-previews`@32
- **ui/PackSelection.java**: `select-mode-on`@164
- **ui/PartyView.java**: `velo-width-listener`@128
- **ui/PlayerSkin3DView.java**: `prism.order`@133, `velo.tourWave`@802
- **ui/PromoCapture.java**: `velo.promoOnly`@83, `to-locker`@90, `locker-idle`@91, `to-store`@92, `store-idle`@93, `to-customize`@94, `to-library`@95, `to-profile`@96, `to-home`@97, `times.txt`@156, `whole.png`@226, `layers.json`@227
- **ui/RenderGate.java**: `velo.renderGate.seenAt`@94, `velo.renderGate.seen`@95, `velo.renderGate.viewer`@119
- **ui/RepairDialog.java**: `velo-repair`@117
- **ui/ReportQuestionsDialog.java**: `velo-report-questions`@74
- **ui/SchematicsTabView.java**: `user.home`@472
- **ui/SkinsSection.java**: `skin-stage`@149, `theme-row-delete`@181, `velo-skin`@215
- **ui/TesterLogging.java**: `velo.testerLogging`@48
- **ui/TesterWindow.java**: `velo.tourTesterPage`@107, `velo.tourTesterShot`@109, `tw-answer-works`@492, `tw-answer-broken`@494
- **ui/TestingView.java**: `tester-page`@47, `tester-build-number`@137, `tester-hero`@199, `tester-version`@220, `tester-pill-current`@224, `tester-pill-new`@226, `tester-build`@234, `tester-build-title`@237, `tester-dot`@252, `tester-item-title`@283, `tester-pill-used`@290, `tester-pill-works`@297, `tester-pill-broken`@297, `tester-pill-skip`@297, `tester-pill`@298, `Skipped`@303, `tester-works`@327, `tester-broken`@329, `tester-item`@351, `tester-owner`@364, `lastSeen`@384, `tester-owner-row`@408, `downloadedAt`@419, `tester-chip-none`@421, `tester-chip-good`@428, `tester-chip-some`@428, `tester-chip`@433
- **ui/TopBar.java**: `sidebar-rail`@179, `sidebar-brand`@186, `sidebar-selection`@194, `sidebar-testing`@215, `sidebar-divider`@220, `sidebar-plus-label`@236, `sidebar-strip-value`@237, `sidebar-strip-cell`@239, `sidebar-coins`@243, `sidebar-strip-line`@252, `sidebar-strip`@254, `sidebar-account`@286, `sidebar-count`@309, `sidebar-nav-text`@316, `sidebar-shadow`@403, `velo.tourSidebarOpen`@431, `sidebar-nav-active`@510, `sidebar-strip-muted`@591
- **ui/UiMotion.java**: `velo.cascadeY`@186
- **ui/UpdateDialog.java**: `darwin`@122, `velo-updater`@163
- **ui/VersionArt.java**: `version-art`@43, `velo.versionArtNoCache`@110, `block/grass_block_side`@219, `block/grass_block_side_overlay`@220, `assets/minecraft/textures/`@240, `block/grass_block_top`@345, `block/dirt`@346, `block/oak_log_top`@348, `block/oak_log`@348, `block/oak_leaves`@349, `block/golden_dandelion`@366, `block/dandelion`@366, `block/poppy`@366, `block/cornflower`@366, `block/short_grass`@374, `block/sand`@400, `block/water_still`@401, `item/copper_lantern`@424, `item/diamond_spear`@428, `item/golden_spear`@428, `item/netherite_spear`@428, `item/copper_spear`@428, `item/golden_nautilus_armor`@434, `item/nautilus_shell`@435, `block/sulfur`@455, `block/potent_sulfur`@456, `block/cinnabar`@457, `block/cinnabar_bricks`@458, `block/lava_still`@459, `block/sulfur_spike_up_tip`@494, `block/sulfur_spike_down_tip`@498, `block/poplar_log_top`@528, `block/poplar_log`@528, `block/orange_poplar_leaves`@529, `block/red_poplar_leaves`@529, `block/yellow_poplar_leaves`@529
- **ui/VersionMigration.java**: `migrate-target-version`@248
- **ui/Wings3D.java**: `textures/living/`@394
- **ui/glass/FlowCard.java**: `velo.flow.listener`@66
- **ui/glass/HomePanels.java**: `velo.watch`@99, `velo.progressWatch`@103

## Appendix C: Java methods with no Rust twin (name-based)

570 methods have no snake_case twin in a Rust file that names their class; 74 of them are dead Java code. The others are mostly the same behaviour built differently (a Java `Host` interface becomes an `fn` struct, a `show*` method becomes `navigate("page")`, helpers fold into closures). Reachable ones whose Java name also appears in a Rust comment (147) are not listed again; the rest:

- **LauncherApp.java** (39): `autoLaunch`@681, `startFpsLog`@1104, `runTourStep`@1131, `countNodes`@1273, `showTesting`@1365, `buildLaunchBar`@1496, `refreshLaunchBarSocial`@1611, `describeRunningTarget`@1974, `enterIdle`@2050, `leaveIdle`@2065, `homeTargetServerName`@2240, `maybeShowAdvent`@2326, `addHomePartyChat`@2561, `homeLaunchInto`@2677, `homeChip`@2801, `homeNewsCard`@2862, `refreshHomeTag`@3034, `homeBackgroundRow`@3160, `playedLine`@3501, `applyServerFavicon`@4517, `clickFriendRow`@4789, `refreshWingsCatalog`@5248, `showAuraDetail`@5264, `showKillFxDetail`@5286, `showPetDetail`@5308, `showWearDetail`@5330, `showEmoteDetail`@5352, `showWingDetail`@5487, `showStoreItemDetail`@5507, `aiAccessCard`@5643, `soundAndGuidesCard`@5701, `redeemPendingReferralSoon`@5838, `duplicateInstance`@5942, `exportInstance`@5956, `importInstance`@5987, `confirmDeleteInstance`@6029, `stackTraceOf`@6430, `refreshPartyStrip`@6516, `showMedia`@6938
- **ui/CosmeticsView.java** (21): `openStore`@71, `withFreshSession`@75, `showWingsTab`@121, `showAurasTab`@125, `showSkinsTab`@129, `showEmotesTab`@137, `showWearTab`@141, `wingsThumb`@384, `auraThumb`@394, `currentExtras`@435, `putNonZero`@439, `activeLoadoutFile`@539, `activeLoadout`@543, `setActiveLoadout`@555, `loadoutsFile`@604, `saveLoadouts`@621, `removeEldestEntry`@892, `restoreHandles`@912, `showBadgeTab`@1123, `monoTag`@1219, `monoName`@1225
- **ui/InstanceDetailView.java** (13): `buildInstalledView`@747, `builtInBadge`@940, `removeButton`@1208, `buildEnabledToggle`@1217, `clearReadOnly`@1256, `buildKnownRow`@1283, `buildUnknownRow`@1357, `buildSearchView`@1502, `buildSearchResultRow`@1664, `text0`@1719, `buildSearchResultCard`@1776, `openInFileManager`@2245, `loadingLabel`@2254
- **ui/StoreView.java** (12): `openCoins`@66, `openWings`@70, `openCosmetics`@74, `openOwner`@78, `openPet`@82, `openAura`@86, `openEmote`@90, `openKillFx`@94, `openWear`@98, `showEmotesTab`@110, `showAurasTab`@115, `wishlistAndLockerMin`@395
- **ui/CustomizeView.java** (9): `menuSettings`@532, `styleCard`@565, `playMenu`@647, `stepMenu`@656, `drawWindow`@735, `launcherSettings`@916, `sliderF`@1062, `drawLauncher`@1459, `fnum`@1809
- **ui/PlayerSkin3DView.java** (9): `supports3d`@128, `paletteUv`@1063, `paletteTexture`@1077, `addLayerFace`@1090, `facePoint`@1152, `buildBoxMesh`@1405, `addFace`@1453, `toFloatArray`@1477, `toIntArray`@1485
- **ui/TopBar.java** (9): `buildSidebar`@178, `navRow`@293, `attachCount`@308, `fadeables`@448, `animateReveal`@479, `searchField`@502, `fadeSelection`@550, `setNewsCount`@556, `setFriendsCount`@564
- **ui/DatapacksTabView.java** (8): `buildWorldPicker`@241, `buildWorldCard`@262, `buildManageView`@302, `buildFileRow`@390, `buildBrowseView`@431, `buildDatapackCard`@500, `showDatapackDetail`@572, `pickAndInstall`@635
- **launch/AppUpdate.java** (7): `writeRetry`@192, `deleteRetry`@215, `deleteTreeRetry`@229, `installedDir`@306, `installedJavaOptions`@315, `loadClass`@438, `parseInt`@494
- **modrinth/ModrinthClient.java** (6): `galleryOrEmpty`@237, `categoriesOrEmpty`@241, `singleFacet`@254, `wrapArray`@261, `postRaw`@303, `versionsByFileSha1`@343
- **sandbox/Arcade.java** (6): `onMouse`@863, `hudButton`@883, `buildMenuContent`@970, `volumeRow`@1061, `gameTile`@1101, `buildInventory`@1224
- **ui/SchematicsTabView.java** (6): `buildLocalView`@108, `buildFileRow`@238, `buildDependencyBanner`@302, `buildBrowseView`@342, `buildSchematicCard`@413, `importDownloadedFile`@468
- **ui/VersionArt.java** (6): `prewarm`@60, `grassSide`@218, `meadow`@342, `beach`@397, `sulfurCave`@452, `poplarForest`@521
- **ui/VoxelArt.java** (6): `lin`@135, `traceVoxels`@161, `traceSprites`@286, `cosineDir`@417, `aces`@624, `toSrgb`@636
- **data/GifFrames.java** (5): `normalizeDelay`@170, `readScreenSize`@175, `findChild`@192, `intAttr`@200, `deepCopy`@215
- **launch/MemoryPlanner.java** (5): `roundUp256`@252, `readRenderDistance`@382, `countFiles`@407, `totalSystemMb`@423, `availableSystemMb`@432
- **ui/AuraFx.java** (5): `diskStamp`@197, `diskFile`@217, `projectKill`@348, `facingFor`@637, `clipHalf`@785
- **launch/FabricMetaService.java** (4): `fetchLoaderProfile`@22, `fetchLoaderProfile`@27, `fetchUncached`@32, `addLibraryUpgrades`@57
- **launch/GameJars.java** (4): `currentBytes`@155, `hasOwnVulkan`@169, `cacheIsCurrent`@189, `installAddons`@202
- **launch/JavaRuntimeFallback.java** (4): `ensureAvailable`@51, `readMarker`@102, `deleteRecursively`@110, `copyRuntimeTree`@121
- **launch/NativesExtractor.java** (4): `deleteRetrying`@102, `cleanOldFallbacks`@124, `extractAll`@144, `extractJar`@176
- **launch/PerformanceModsInstaller.java** (4): `firstThatFits`@410, `modIdOf`@541, `installedModIds`@675, `enabledModIds`@680
- **ui/ModpacksTabView.java** (4): `buildStatusView`@63, `sectionSubtitleLike`@105, `buildBrowseView`@115, `buildModpackCard`@228
- **ui/OwnerPreviews.java** (4): `removeEldestEntry`@25, `onFxThreadSoon`@44, `drainFx`@54, `wingsPicture`@170
- **ui/PetSheetView.java** (4): `removeEldestEntry`@31, `loadStill`@95, `sheetKey`@156, `stopTimerIfIdle`@191
- **ui/TestingView.java** (4): `buildCard`@216, `testRow`@280, `testersCard`@357, `statChip`@414
- **ui/VeloColorPicker.java** (4): `pickSv`@173, `pickHue`@179, `drawSv`@228, `drawHueBar`@258
- **ui/glass/Backdrop.java** (4): `pixelView`@143, `geometryProperty`@164, `boxV`@488, `plainFrostImage`@555
- **data/SavedServerStore.java** (3): `loadAll`@33, `seedForNewPlayer`@50, `saveAll`@65
- **launch/FabricApiInstaller.java** (3): `isOslJar`@88, `newestFor`@150, `isFabricApiJar`@248
- **launch/GameDataPaths.java** (3): `versionDir`@24, `assetIndexes`@40, `assetObjects`@44
- **launch/GameLauncher.java** (3): `downloadLibraries`@200, `startProcess`@229, `buildClasspath`@463
- **launch/GraphicsApi.java** (3): `chosenInLauncher`@52, `needsOpenGl`@113, `isOpenGl`@182
- **launch/MojangVersionService.java** (3): `fetchVersionDetail`@24, `fetchOrnitheVersionDetail`@33, `fetchVersionDetailUncached`@38
- **launch/UpdateService.java** (3): `installModUpdatesTracked`@317, `macArch`@402, `runInstallerTracked`@420
- **ui/AccountProfileView.java** (3): `withFreshSession`@74, `openReferrals`@81, `buildMostPlayed`@430
- **ui/Clipboards.java** (3): `tryJavaFx`@45, `tryAwt`@60, `tryClipExe`@72
- **ui/DressedPlayer.java** (3): `equippedCapeFrames`@28, `createOther`@130, `createIdle`@151
- **ui/RunningInstanceView.java** (3): `updateItem`@460, `buildMods`@488, `openFolder`@534
- **ui/SignInDialog.java** (3): `tryAwtDesktop`@289, `tryOsCommand`@301, `copyToClipboard`@319
- **ui/TesterWindow.java** (3): `styleNav`@188, `buildNumber`@423, `stopLogs`@1213
- **ui/WindowChrome.java** (3): `pointerX`@84, `pointerY`@95, `animateTo`@373
- **ui/glass/PartyLobby.java** (3): `placeMembers`@175, `layoutMembers`@187, `finishSlot`@371
- **world/NbtReader.java** (3): `readCompoundBody`@51, `readPayload`@63, `skipString`@115
- **auth/MicrosoftAuth.java** (2): `parseSeconds`@311, `urlEncode`@328
- **data/ClientImport.java** (2): `countWorlds`@78, `modrinthVersion`@811
- **instance/ProfileArchive.java** (2): `addDirectoryIfPresent`@62, `extractEntry`@99
- **launch/GameVersion.java** (2): `fabricLoaderVersion`@38, `fabricApiVersion`@42
- **launch/LoaderVersions.java** (2): `forInstance`@43, `resolveFor`@74
- **launch/OsRules.java** (2): `ruleApplies`@37, `currentOsName`@59
- **social/StoreApi.java** (2): `wishlistFile`@689, `loadWishlist`@693
- **ui/LauncherErrors.java** (2): `stackTrace`@201, `openFolder`@217
- **ui/MediaView.java** (2): `buildGallery`@102, `dbl`@548
- **ui/NameStyleEditor.java** (2): `toHex`@443, `valueLabel`@491
- **ui/NativeWindowDrag.java** (2): `gdkWindow`@75, `nativeWindow`@97
- **ui/NewsView.java** (2): `newestPublished`@88, `editorForTour`@184
- **ui/PlayerHeadView.java** (2): `hasTransparency`@61, `blitLayer`@73
- **ui/RidgelineView.java** (2): `watchWindow`@144, `buildWinter`@192
- **ui/StoreItemDetailView.java** (2): `openCoins`@32, `findLibraryIdFor`@93
- **ui/ThemeEditorView.java** (2): `colorField`@350, `css6`@455
- **AppVersion.java** (1): `loadDev`@41
- **ClassPreloader.java** (1): `classNames`@46
- **NativeCrashCheck.java** (1): `applySafeGraphics`@90
- **data/PetsSetting.java** (1): `inSeason`@23
- **data/QuickLaunchStore.java** (1): `loadAll`@38
- **data/VeloPaths.java** (1): `resolveRoot`@21
- **data/WingsCatalog.java** (1): `loadBundled`@80
- **doctor/CrashAnalyzer.java** (1): `physicalMb`@884
- **doctor/Doctor.java** (1): `byFile`@415
- **doctor/FixRunner.java** (1): `clearFabricCache`@111
- **doctor/Planner.java** (1): `alreadyChosen`@109
- **doctor/Rules.java** (1): `physicalMemoryMb`@380
- **doctor/Snapshot.java** (1): `normalizedMc`@139
- **instance/BuiltinIcons.java** (1): `toRgba`@96
- **launch/AssetInstaller.java** (1): `readAssetIndexInfo`@32
- **launch/ForeignClientJars.java** (1): `disableIn`@45
- **launch/ImmediatelyFastConfig.java** (1): `fixIn`@28
- **launch/LibraryResolver.java** (1): `coordinateKey`@60
- **launch/MetaCache.java** (1): `getOrFetch`@29
- **launch/PlusAddons.java** (1): `disableMismatched`@241
- **launch/VerifiedFileIndex.java** (1): `loadOnce`@35
- **modpack/ModpackInstaller.java** (1): `extractOverrides`@96
- **net/MotdText.java** (1): `legacyColorAt`@145
- **sandbox/Coop.java** (1): `closeQuietly`@274
- **sandbox/Liquids.java** (1): `ky`@46
- **social/TesterApi.java** (1): `enc`@215
- **theme/LauncherCustomThemeStore.java** (1): `asMap`@62
- **ui/AdventCalendar.java** (1): `rootMessage`@482
- **ui/AuraDetailView.java** (1): `openCoins`@38
- **ui/BugReportDialog.java** (1): `orEmpty`@399
- **ui/CosmeticUi.java** (1): `viewerFrames`@135
- **ui/CrashReportDialog.java** (1): `openFolder`@434
- **ui/DoctorPanel.java** (1): `fixOne`@382
- **ui/EmoteDetailView.java** (1): `openCoins`@22
- **ui/ErrorDialog.java** (1): `openInFileManager`@155
- **ui/FlatSkin.java** (1): `premultiply`@114
- **ui/KillFxDetailView.java** (1): `openCoins`@27
- **ui/LaunchBar.java** (1): `preparingProperty`@422
- **ui/NamePreview.java** (1): `loadFonts`@71
- **ui/OwnerView.java** (1): `statusPill`@358
- **ui/ParticleBackground.java** (1): `drawCube`@160
- **ui/PerformanceSettingsView.java** (1): `menuKeyCard`@246
- **ui/PetDetailView.java** (1): `openCoins`@17
- **ui/ProjectDetailView.java** (1): `statLabel`@284
- **ui/PromoCapture.java** (1): `hideCoins`@195
- **ui/ReferralView.java** (1): `copyText`@369
- **ui/RemoteIconLoader.java** (1): `fetchAndDecode`@67
- **ui/RenderGate.java** (1): `computeVisible`@121
- **ui/SkinsSection.java** (1): `currentCard`@207
- **ui/TesterLogging.java** (1): `describeWindow`@109
- **ui/UiImages.java** (1): `removeEldestEntry`@22
- **ui/UiMotion.java** (1): `holds3d`@257
- **ui/VersionDropdown.java** (1): `versionsFor`@156
- **ui/VersionMigration.java** (1): `folderOf`@629
- **ui/WearDetailView.java** (1): `openCoins`@24
- **ui/WindowPlacement.java** (1): `screenUnderMouse`@157
- **ui/WingDetailView.java** (1): `openCoins`@30
- **ui/Wings3D.java** (1): `stepLiving`@361
- **ui/glass/PlayerEntrance.java** (1): `arriveWave`@125

## Appendix D: dead Java code found by `deadcode.py` (124 methods, 2284 lines)

Dead classes: `data/ManifestReader.java`, `data/ProfileStore.java`, `ui/AuraPreviewExport.java`, `ui/VoxelSceneryView.java`

- **LauncherApp.java**: `safeWhatsNew`@2249-2257, `buildHomeHero`@3252-3372, `heroStat`@3375-3392, `fillVeloLiveStats`@3406-3431, `showVeloLive`@3433-3439, `pingHomeStats`@3442-3466, `homePartyLine`@3469-3499, `pingHomePill`@3511-3530, `homePartyPill`@3533-3545, `buildHomeWhatsNew`@3548-3582, `buildHomeRecent`@3585-3629, `homeTargetTile`@3631-3685, `fadeTo`@3687-3696, `webColor`@3698-3700, `openFolder`@3702-3712, `loadHomePlayerModel`@3942-3971, `homeProfileIconImage`@3974-3989, `homeDetailsLine`@3992-4002, `profileMenu`@4025-4034, `iconActionButton`@5587-5597, `launchInstance`@6153-6155, `filterChip`@6755-6763, `iconTint`@6768-6778, `libraryTile`@6780-6894, `settingsCard`@7621-7632, `sectionBox`@7636-7643, `wrapGlass`@7645-7650, `sectionSubtitle`@7652-7658
- **ui/VoxelSceneryView.java**: `VoxelSceneryView`@111-188, `setTheme`@191-219, `layoutChildren`@222-225, `set`@229-236, `get`@238-246, `noise`@249-255, `generate`@257-320, `tree`@322-349, `cloud`@351-360, `occludes`@362-364, `finish`@385-413, `buildFaces`@416-452, `cornerOcclusion`@455-482, `quad`@484-495, `faceVisible`@497-502, `textureFor`@504-515, `buildAtlas`@519-567, `waterFrames`@577-609, `pick`@612-615, `ramp`@617-624, `texture`@627-671, `argb`@673-678
- **sandbox/Sprites.java**: `px`@22-24, `box`@126-147, `slime`@153-178, `flyer`@180-206, `imp`@208-226, `scuttler`@228-247, `humanoid`@249-292, `limb`@294-302, `trader`@304-327
- **ui/FriendsView.java**: `buildRight`@649-675, `segment`@677-689, `buildRequests`@867-896, `buildBlocked`@898-914, `personRow`@916-935, `sectionLabel`@1015-1020, `accent`@1054-1056
- **ui/CustomizeView.java**: `alignX`@1253-1259, `place`@1262-1321, `moved`@1771-1778, `setMoved`@1780-1791
- **ui/DiscoverView.java**: `rewardRow`@368-445
- **ui/InstanceDetailView.java**: `lazyTab`@456-471, `modrinthMatches`@960-1019
- **ui/AuraPreviewExport.java**: `AuraPreviewExport`@23-24, `main`@26-97
- **ui/IconColorExtractor.java**: `fromNode`@25-34, `fromImage`@36-80, `clamp`@82-84
- **ui/ErrorDialog.java**: `showLaunchFailure`@94-115, `findLatestCrashReport`@117-127, `lastModified`@129-135, `readHead`@137-144, `readTail`@146-153
- **ui/CosmeticUi.java**: `cachedFrames`@120-122, `priceChip`@489-501, `capeCardLazy`@525-558
- **ui/PlayerSkin3DView.java**: `copyOf`@1211-1216, `compositeSkin`@1301-1321, `blendPart`@1323-1335, `faceRectsPx`@1338-1343
- **data/ProfileStore.java**: `ProfileStore`@22-23, `loadAll`@25-47, `save`@49-57, `delete`@59-66, `sanitize`@68-70
- **ui/AuraFx.java**: `killFxFrames`@466-498
- **sandbox/WorldGame.java**: `giveTo`@1787-1817
- **ui/NewsView.java**: `homeBanner`@114-125, `homeRow`@157-176
- **data/ManifestReader.java**: `ManifestReader`@22-23, `read`@25-36
- **ui/RidgelineView.java**: `setAnimatedDefault`@84-86, `setTheme`@101-106, `setPlayer`@124-128
- **data/WearCatalog.java**: `setOffset`@159-168
- **ui/glass/PartyLobby.java**: `invited`@143-152
- **ui/AccountProfileView.java**: `countFiles`@490-496
- **data/CapeLibrary.java**: `exportBundle`@269-274
- **party/PartyController.java**: `restoreStale`@201-206
- **ui/WindowChrome.java**: `startMaximized`@398-403
- **ui/ThemeEditorView.java**: `lift`@544-549
- **ui/CoinsView.java**: `sectionLabel`@645-649
- **ui/CosmeticsView.java**: `showNameStyleTab`@133-135, `showKillFxTab`@145-147
- **ui/UiSounds.java**: `menuOpen`@162-164, `menuClose`@166-168
- **launch/GameJars.java**: `isAddonsJar`@206-209
- **doctor/DoctorMemory.java**: `hasPending`@140-142
- **social/StoreApi.java**: `liveStats`@543-545
- **launch/GameDataPaths.java**: `versionProfileFile`@28-30
- **ui/ParticleBackground.java**: `setDotColor`@68-70
- **ui/LaunchBar.java**: `setPlayInsets`@344-346
- **ui/glass/FlowCard.java**: `asRegion`@145-147
- **ui/glass/Glass.java**: `applyTree`@255-257

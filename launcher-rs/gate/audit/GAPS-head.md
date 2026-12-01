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
| `methods.py` | Java methods against Rust names (snake_case) in the Rust files that name the Java class | 3825 methods, **570 without a twin** in 152 classes (not individually verified, see Appendix C) |
| `deadcode.py` | Java methods and classes nothing calls (private methods are counted inside their file only) | 4 dead classes, 124 dead methods, about 2,300 lines |
| `classify.py` | sorts the missing strings: dead Java code, dev flags, log text, JVM only, date patterns, "user-visible candidate" | 118 candidates, each with a verdict (Appendix A): dead Java code, built-never-shown, N/A, ported under another name, closed here; **one open** (VersionMigration) |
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

Gate tooling made on the way: `compare.py` strips JavaFX's popup wrapper pane and moves popovers to their own origin (popovers were
never compared before: 0/51 -> 50/50); `DumpLauncher.java` + `gate_a.rs` got `chromemax:` / `chromerestore:` (the window's own maximize
button on the Java side, the same state on the Rust side) so the maximized frame can be compared offscreen.

## B. Shell items (parity doc: "without a verified status")

Java 1.6.2.2 (the 1.6.1.5 reference named in `AGENTS.md` is gone from `~/.velo-client-dev/launcher-app/`) against the Rust debug build,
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

## D. Open

| What | Why not closed |
|---|---|
| Coins page, owner panel: the cosmetic `ComboBox` is 168 px wide in Rust, 172 in Java (the next four buttons shift by 4 px) | the item list comes from `StoreCatalog.all()` (Java) vs `store_items::all` (Rust), so the widest id differs in the throwaway home. Owner-only row, needs the real catalog to compare |
| VersionMigration: "Couldn't check the mods (...)" with a Back button when the analysis fails | Rust `analyze()` has no failure path (every lookup degrades); small |
| Window maximize glide (C) | platform |
| The 1.6.1.5 reference jar named in `AGENTS.md` is gone | gates now use `VELO_GATE_APP=~/.velo-client-dev/launcher-app/1.6.2.2`; `gate/app/*.sh` default to the removed folder |
| Sound output, Windows and macOS behaviour of the new code (`game_window`, `ask_for_access`, `tester_logging`) | untested here (Linux only); `game_window` needs `xdotool` or `wmctrl` installed, as in Java |

Appendix C is **not** closed: its methods are only name-unmatched (Java helper names that have no snake_case twin), not verified one by
one. The big UI classes in it were compared by page boxes (parity doc); a gap hiding in a private helper of a smaller class is possible.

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

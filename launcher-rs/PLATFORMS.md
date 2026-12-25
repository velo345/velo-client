# Windows and macOS: what was checked, how, and what only a real machine can tell

Nothing of the Rust launcher has run on Windows or macOS yet. What exists is static: the whole workspace compiles for
both, the platform-specific code was read against the Java launcher (`launcher/`) and fixed where it differed, and the
decisions that depend on the system (data folder, Java binary, natives, opener program, installer choice, ...) take the
system as a parameter, so a test on Linux asks what Windows or macOS would do (`velo_core::os::Os`).
Date: 2026-12-01. Parity table row: `docs/rust-launcher-parity.md` > Platforms.

## 1. What compiles

`gate/platforms/check.sh` (about 90 s once the tools are in, nothing is linked, nothing runs, no window):

| Target | Command | Result |
|---|---|---|
| `x86_64-pc-windows-msvc` | `cargo check --workspace --all-targets`, and `--release -p velo-app` | clean (no errors; the warnings are the ones Linux has) |
| `aarch64-apple-darwin` | `cargo check --workspace --all-targets` | clean, with cpal's CoreAudio part swapped (below) |
| `x86_64-apple-darwin` | same | clean, same swap |
| `x86_64-pc-windows-gnu` | libraries without Skia | clean; **not a shipped target** (Skia has no ready-made libraries for it), only used while finding errors |

How it works: `rustup target add`, a C compiler for the build scripts from Zig (`pip install ziglang`, because `ring`
compiles C even for `cargo check`), Skia's ready-made libraries downloaded by its own build script for the MSVC / Apple
targets. **macOS audio is not compiled here**: cpal's CoreAudio binding needs Apple's SDK headers, so the macOS check
copies the workspace and patches cpal to its silent backend; rodio on macOS is first compiled by CI. Everything else
on macOS is the real code.

Errors this found and fixed: one (`velo-system/tests/system.rs` used `libc::prctl` on every platform; the test is Linux-only now).
Everything else already compiled: the earlier work had put every platform branch behind `cfg` correctly.

What "compiles" does **not** say: it links, starts, opens a GL context, draws, or behaves. CI (`package-launcher-native.yml`)
links; only a person on the machine can say the rest (section 5).

## 2. What was audited and changed

Method: every `cfg(target_os)`, `cfg!(windows)`, `Command::new`, path and separator assumption in the Rust workspace was
listed (about 120 places), and each was read next to the Java class that does the same. The ones that already matched
are in the table "same as Java"; the deviations were fixed (second table). Where the decision is pure, a test calls it
with a faked system.

### Fixed or added

| Area | Deviation | Fix | Checked by |
|---|---|---|---|
| Windows console | The release binary was a console program: every start from Explorer or the installer's shortcut would open a black console window | `#![windows_subsystem = "windows"]` in release builds (`velo-app/src/main.rs`) | compile only |
| Windows child consoles | `java.exe` (when no `javaw.exe`), `powershell`, `reg`, FFmpeg, the CDS dump would each flash a console (the GUI-less launcher has none to give them) | `velo_core::console::hide` (`CREATE_NO_WINDOW`) on every spawn: game start, CDS dump, `GameWindow`, openers; velo-system's `System` and clip tools already did | compile only |
| Windows exe icon | Explorer, the Start menu and the installer's shortcuts take the icon from the .exe | `velo-app/build.rs` writes a .res (icon images + group) from `Logo.ico` / `Logo-dev.ico` and hands it to the MSVC linker; no rc.exe needed. The .res was linked into a test DLL with `lld-link` and read back with `llvm-readobj`: 6 icons + group, valid tree | lld-link on Linux; link.exe in CI |
| Windows taskbar icon | winit's window icon is only the small one | `with_taskbar_icon` too (`velo-ui/src/app.rs`) | compile only |
| macOS resize | winit's `drag_resize_window` is not supported on macOS: the undecorated launcher window could not be resized from its edges (Java resizes by hand on every OS but Linux) | by-hand resize from the pointer, the maths of `WindowChrome.resizeWith` (`velo-ui/src/manual_resize.rs`, 3 tests); used whenever the system says no to the drag | maths tested; the drag itself not |
| macOS quit | Cmd+Q and the Dock's Quit end the process from inside winit's loop: nothing after `run` would run, so the parked Instant Play game stayed, the window place and the arcade save were lost, the server was not told | `velo_ui::app::on_exit` hook, run from `exiting` on macOS (windows hidden first) and after `run` elsewhere; `main.rs` registers `Application.stop` there | compile only |
| macOS text editing | Cmd+Left was "word left" (the Ctrl rule); on macOS Option+arrow is a word, Cmd+arrow a line, Cmd+Up/Down the text's start/end | `velo-ui/src/textinput.rs`; Windows and Linux paths unchanged | compile only |
| Opening a page or folder | One `explorer <url>` for everything on Windows (Java: `rundll32 url.dll,FileProtocolHandler` for pages, `explorer` for folders), three copies of the command | `velo_system::open` (`command(os, target)`, 1 test for all three systems); used by `open_external`, the sign-in dialog, the media page | test |
| `GameWindow.focus` | no seam | `first_command(os, pid)` (1 test: PowerShell AppActivate / osascript System Events / xdotool) | test |
| Natives folder | Java deletes a locked natives folder file by file, five tries with growing pauses (antivirus holds `lwjgl.dll`); Rust tried once, then used a fresh folder | same retry as `NativesExtractor.emptied`. **This changes Linux too**, only when a file is locked | 2 tests |
| Fonts | `for_char` asked the system for the family "sans-serif" (fontconfig's name; DirectWrite and CoreText do not know it) | the default family on Windows and macOS | compile only |
| OS lines in reports | bug report, crash report and launcher error card wrote `std::env::consts::OS` or read `/proc` (empty on Windows / macOS: "Windows  (amd64)") | Java's `os.name os.version (os.arch)` from `velo_system::platform`; `os.version` is "10.0" on Windows, the product version ("14.5") on macOS. The crash-report dialog's OS row changes on Linux too (now `Linux <kernel> (amd64)`, as Java) | compile only |
| Window cannot open | A failed GL context was a silent exit without a console (JavaFX falls back to its software pipeline) | the software path below; only when that cannot open either, a message box on Windows, an osascript dialog on macOS (`fatal_dialog`) | compile only |
| **Software rendering** (no OpenGL: remote desktop, VM without a GPU driver; `VELO_SOFTWARE=1` / `-Dvelo.software=true` forces it) | JavaFX runs in its software pipeline there; Rust ended with a message | `velo-ui/src/present.rs`: Skia's CPU raster surface (BGRA, the surface the offscreen snapshots use, so blur / glass / runtime shaders / 3D blits work) shown by `softbuffer` (X11 / Wayland shm, Windows GDI, macOS CoreGraphics). Taken when `first_window` finds no GL context, or forced. Opaque window (the platform surface has no alpha: a transparent window opens opaque like on a GL format without alpha), HiDPI scale as on GL. A frame equal to the one on screen is not sent; otherwise only the changed rows / columns (`present_with_damage`); frames at most 60 per second (no vsync); a system redraw (window uncovered) resends the last picture without painting | forced on Linux in a virtual KWin: `gate/app/smoke.sh` with `SMOKE_FLAGS=-Dvelo.software=true` (24 pages), `gate/platforms/gl_fallback.sh` B (every GL try skipped); GDI / CoreGraphics only compiled (`check.sh windows mac`) |
| Seams for tests | decisions that read `cfg!` | `velo_core::os::Os` (moved from velo-system, which re-exports it), `paths::root_for`, `rules::is_allowed_on(Host, ..)`, `runtime::{runtime_binary_for, platform_key_for}`, `natives::classifier_for`, `open::command`, `game_window::first_command` (12 new tests in all) | tests |
| Packaging | see section 4 | | |

### Same as Java (read, no change)

| Area | Windows | macOS |
|---|---|---|
| Data folder | `%APPDATA%\VeloClient` (`VeloClientDev` tester), `%USERPROFILE%` when unset (test) | `~/.velo-client` (test) |
| Game command | `;` class path, `java.exe` -> `javaw.exe` when it is there (Discord needs it), `reg add` GPU preference for both exes, priority class + power throttling off through kernel32 (same constants and structs as `WindowsProcessBoost`) | `-XstartOnFirstThread` comes from Mojang's rules (`osx`), Mojang runtime in `jre.bundle/Contents/Home/bin/java`, `mac-os` / `mac-os-arm64` runtime keys (tests) |
| Natives | `natives-windows`, `${arch}` = 64 (test) | `natives-osx` (test), `arm64` rules pick only ARM natives (test) |
| Single instance | `launcher.lock` byte-range lock over the whole file (fs4 `LockFileEx`) plus `launcher.port`; Java's `FileChannel.tryLock` overlaps it, so a Java and a Rust launcher exclude each other | POSIX `fcntl` record lock, the same kind Java takes |
| Folder permission prompt | `Start-Process icacls -Verb RunAs` (existing `Os` seam, tested) | `osascript ... with administrator privileges` (same) |
| Updates | installer choice by `Os` (Inno `Velo-Client-Setup` vs jpackage `.exe`, `-macos-arm64.dmg`), batch / PowerShell relaunch (existing 90 scenarios, Linux) | the dmg opens; the app zip path below |
| Client import paths | `%APPDATA%`, `%LOCALAPPDATA%`, drive letters for CurseForge | `~/Library/Application Support` |
| Server list `_minecraft._tcp` | `DnsQuery_W` (record layout checked against `DNS_RECORDW`) | the nameservers of `/etc/resolv.conf` |
| Memory | `available_memory` from sysinfo (Java: the free physical size) | free RAM unknown (-1) as in Java |
| Keyboard | Ctrl is the shortcut key; AltGr is not Ctrl+Alt (winit filters it), so `@ \ { } [ ] €` on a German keyboard type | Cmd is the shortcut key (`Modifiers::shortcut`) |
| HiDPI | winit makes the process per-monitor DPI aware; all sizes are logical | `NSHighResolutionCapable` in the plist; logical sizes |
| File dialogs | rfd with the Windows common dialogs | rfd runs the dialog on the main thread itself |
| Clipboard | arboard (retries a busy clipboard); the sign-in code copy has Java's fallbacks | arboard |
| Discord, media controls, tray | **none in the Java launcher** (Discord only needs `javaw.exe`); nothing to port | same |

### Known deviations that stay (decided or not decidable here)

* **Windows maximize**: Java glides its own bounds to the screen's usable area and never uses the system maximize; Rust asks
  the window manager. Fixed, see section 3 (winit clamps a maximized undecorated window to the monitor's work area).
* **No drag-to-top maximize, no un-maximize-by-dragging with the pointer under the grab point** on Windows and macOS (Java's
  chrome does both by hand on every OS but Linux; Rust uses the system's move, `drag_window`, which on Windows ends with
  the system's own snapping and on macOS does not snap). Cosmetic.
* **Native crash log**: the Linux signal handler is Linux-only. Windows writes a short crash log (exception code and
  module); macOS writes nothing (the system's own crash reporter does).
* **Instant Play on logoff / SIGTERM**: Unix signals end the parked game before the launcher; Windows' logoff message is
  not handled (the system ends the game with the session anyway).
* **`properties` comment line** writes "UTC" as the zone on Windows (Java: the local zone abbreviation). The line is a comment.
* **Software rendering**: the Java launcher's software pipeline is matched by the raster presenter (section 2, `present.rs`); what is left
  is only the lack of a real run on Windows GDI and macOS CoreGraphics.

## 3. Fixed since the first audit, and how each was verified (2026-12-01, second round)

Everything in this table is checked on this Linux PC; `gate/platforms/check.sh [windows] [mac] [test] [package]`,
`gate/platforms/package.sh` and `gate/platforms/gl_fallback.sh` run it all (results in section 7).

| Risk | Fix | Verified by |
|---|---|---|
| **macOS bundle layout**: `resources/`, `runtime/` and the manifest sat in `Contents/MacOS`; codesign rejects data in a code location | `package-native.sh` builds the whole `.app`: `Contents/{Info.plist, MacOS/velo-launcher, Resources/{resources/, runtime/, Logo.icns}}`. `velo_system::app_update::{data_dir, is_packaged, dirs_for}` look in `Contents/Resources` on a Mac; "installed" there means `Contents/Info.plist` (a manifest in `Contents/MacOS` would be a data file in a code location). Apple's rule (TN2206): `Contents/MacOS` holds code only, code elsewhere is sealed as data. The jlink runtime therefore sits in `Contents/Resources/runtime` (sealed as data, every Mach-O in it signed first); Java's jpackage puts it in `Contents/runtime/Contents/Home`, a nested-bundle shape not worth copying | `packaging/check_package.py` (bundle root = `Contents` only; Contents = Info.plist / MacOS / Resources / _CodeSignature; MacOS = the one executable, executable bit, real Mach-O of the right CPU; plist keys, versions 1-3 integers, `.icns`, Retina flag; no stray / symlink-out / `.DS_Store`; manifest = tree) on stage and install folders of both CPUs and the tester flavour, built with real Mach-O stand-ins (Zig) and a real jlink runtime; 13 negative cases (data in `MacOS`, old layout, missing icon / key, bad version, symlink, root file, tampered / added file after signing, non-Mach-O executable ...) are each refused; the launcher's own lookups are asked through `layout_probe` (velo-system example) and every answer must exist in the tree; 5 Rust tests with `Os::Mac` (`velo-system/tests/macos_layout.rs`) |
| macOS signing in CI only warned | `package-native.sh` signs inside out (runtime Mach-O files, then the bundle; `xattr -cr` first), then `codesign --verify --deep --strict`, and **exits 1 on failure**; the workflow verifies again on the finished folder and runs `check_package.py` before the dmg. Ad hoc by default; with the `APPLE_DEVELOPER_ID_P12_BASE64` / `_P12_PASSWORD` / `APPLE_SIGNING_IDENTITY` secrets: Developer ID, hardened runtime, `packaging/macos/entitlements.plist` (JIT, unsigned memory, no library validation: the game's Java and LWJGL); with `APPLE_ID` / `APPLE_TEAM_ID` / `APPLE_APP_SPECIFIC_PASSWORD` too: `notarytool submit --wait`, `stapler staple` | the signer cannot run here; its sealing was rehearsed with `rcodesign` (pinned release, sha256 checked) on the stand-in bundles, and `check_package.py --sealed` re-does what `codesign --verify` finds out: every hash in `_CodeSignature/CodeResources` matches, nothing was added, the executable carries `LC_CODE_SIGNATURE`. `codesign` itself first runs in CI |
| **macOS update hop** left the bundle (Dock icon, `NSHighResolutionCapable`, automation text gone) | The mac app zip **is** the bundle: it unpacks to `launcher-native/<v>/<name>.app/...`, the manifest's `binary` is `<name>.app/Contents/MacOS/velo-launcher`, and the hop `exec`s that, so the new version runs inside a whole `.app` (own plist, icon, Retina) with its own `Contents/Resources/resources` and the installed bundle's `Contents/Resources/runtime`. `app_update::check` refuses a mac zip whose binary is not in a bundle with an `Info.plist` ("needs the installer"). No write into `/Applications`, so no admin prompt and the installed signature stays intact | `macos_layout.rs`: bundle zip accepted, binary mode forced to 755, `next_hop` points into the bundle, `dirs_for` finds data and the installed Java; the old flat zip and a bundle without `Info.plist` are refused with nothing left behind. `package.sh`: the real packaged zip of both CPUs through the real `install_zip` (`native_zip_check` pretending to be a Mac), then `check_package.py --sealed --probe` on the **unpacked** hop folder (layout, modes and seal survive the zip) |
| **Windows installer** left the Java launcher's files (`Velo Client Launcher.exe`, `app\`, `runtime\`, ~100 MB) | `[Code]` `RemoveJavaLauncher` at `ssInstall`: only if jpackage's own `{app}\app\launcher.jar` is there, deletes exactly `Velo Client Launcher.exe`, `.ico`, `app\`, `runtime\` (the new `runtime\` is copied right after). Only compiled in with `#define Native`, which only `packaging/make_iss.py` (CI) adds, so the Java build's installer is unchanged (no new `@TOKEN@`). Nothing under `%APPDATA%`: player data, `launcher-app/` hop folders stay | `gate/platforms/check_iss.py`: fills the script as CI does (shared `make_iss.py`) for native and Java, no `@TOKEN@` left, mini-ISPP, every Source glob / bitmap (1x, 2x) / icon / `[Icons]` / `UninstallDisplayIcon` target exists in the packaged tree, Pascal begin/end balance, handlers defined; the deletes are exact names (no wildcard, no bare `{app}`) behind the jpackage marker and run before the files are copied; 6 mutations of the script are each caught; AppId, AppName, install folder, Start menu group, desktop shortcut, uninstall name, per-user install equal the Java installer's, and `make_iss.py`'s tokens equal `launcher/build.gradle`'s own `replace()` calls (drift check). `iscc` is not here: CI compiles the same text, `check_iss.py` runs there before it. Pinned taskbar shortcuts to the old exe name break once (the Start menu / desktop `.lnk` are rewritten) |
| **Windows maximize** over the taskbar | nothing to add: winit 0.30 answers `WM_NCCALCSIZE` for an undecorated maximized window with the monitor's work area (`rcWork`, picked with `MonitorFromRect`, so the right monitor too); macOS uses `zoom` (resizable) | `check.sh windows` fails if the pinned winit source no longer has that clamp |
| **GL context** (Windows / macOS): one try, then a silent exit | `velo-ui` `first_window`: pixel formats (hardware first; with alpha, any, software renderers) x contexts (3.3 core, the driver's default version, OpenGL ES), each failure (also an empty config list and a Skia that cannot use the context) moves on, a failed window is dropped (a WGL pixel format cannot be removed from a window). Taking any step but the first logs the tries and shows a toast ("compatibility graphics mode"); if nothing works the launcher draws on the CPU (`present.rs`); only if that fails too the message box lists every try. OpenGL 1.1 (no Skia interface) ends in the software presenter | `gate/platforms/gl_fallback.sh` in a virtual KWin: with the 3.3 try skipped (`VELO_UI_GL_TIERS=1`) the whole windowed smoke run (24 pages) passes on the default-version context and notes the fallback; with every context skipped (`=3`) the launcher runs on the CPU (`present.rs`, "software rendering in use") |
| **Transparent undecorated window** (sign-in dialog) if the pixel format has no alpha | `Gl.transparent_ok`: such a window opens opaque and is cleared black instead of see-through | `VELO_UI_FORCE_OPAQUE=1` through the same smoke run (the sign-in window's opaque branch is only compiled and run in the smoke path that opens it; the look of the corners is a real-machine item) |
| Packaging from Git Bash on Windows | `python3` / `python`, no `unzip`, no `file`; the Windows branch uses only `cp -R`, `find`, `sed` | read against Git Bash's tools; the same script runs unchanged for `windows-x64` on Linux with a PE stand-in (PE magic and x64 machine checked) |
| SmartScreen, Gatekeeper | docs only, section 6 | |

## 4. Packaging (CI only for the signing / Inno steps)

`.github/workflows/package-launcher-native.yml` and `packaging/package-native.sh` (nothing was triggered or pushed):

* macOS bundle named like the Java build's (`Velo Client Launcher.app`, tester `Velo Client Tester.app`; `CFBundleName` "Velo Client" /
  "Velo Tester"; identifier `net.veloclient.launcher` / `net.veloclient.tester`), so "drag it into Applications and replace
  the old one" (`update_flow.rs`) is true; `CFBundleIconFile` + `Logo.icns` (`Logo-dev.icns`); `NSHighResolutionCapable`;
  `NSSupportsAutomaticGraphicsSwitching`; `NSAppleEventsUsageDescription`; `LSMinimumSystemVersion` (11.0 arm64 / 10.12 x64,
  rustc's own minimums); `CFBundleVersion` = the first three numbers (as jpackage's `--app-version`; the full version is in
  `VeloLauncherVersion`); a dmg with the Applications link.
* the Inno step skips the tester flavour (the Java build does the same); the script comes from `make_iss.py`.
* `package-native.sh`: `--platform` / `--binary` to package stand-ins on Linux (what `gate/platforms/package.sh` does), `check_package.py` after every stage.

Not done, owner decision: Windows code signing, the Windows .exe's version info (Task Manager shows "velo-launcher.exe").

## 5. What only a real machine can still tell

Take the CI artifact `velo-client-native-windows-latest` / `macos-latest` of a `workflow_dispatch` run (a tester build,
`tester=true`, installs next to everything else). The static parts are no longer in this list.

### Windows 10 / 11
1. Installer and first start: no console window at any time; Velo icon in Explorer, Start menu, title bar, taskbar. Install over a
   Java-launcher install: the old `Velo Client Launcher.exe`, `app\`, `runtime\` are gone, the shortcuts start the new one.
2. A window opens on your GPU (and on a VM / remote desktop without a GPU driver: the compatibility toast or the message box).
   Sign-in dialog corners (transparent window) are clean. Maximize button / double-click: the window stops above the taskbar, also on a second monitor.
3. Resize from all 8 edges, a second monitor with another scale, restore, minimize; start again: the place is remembered.
4. German keyboard: `@ \ { } [ ] EUR`, Ctrl+A / C / V / Z / arrows.
5. Play 1.21.11 and 1.8.9: no console, `javaw.exe` "Above normal", Discord shows the game; `reg query HKCU\Software\Microsoft\DirectX\UserGpuPreferences` has both exes; a killed game opens the crash path; "Show window" brings the game forward.
6. Second launcher does not open; folder / browser buttons; sound; SRV-only server; file dialogs; import from another launcher.
7. Update: an older tester build updates itself (app zip hop, then the installer path).

### macOS (Apple Silicon and Intel)
1. Open the dmg, drag to Applications, right-click > Open once (ad hoc, not notarised unless the secrets exist): Dock icon; `codesign --verify --deep --strict --verbose=2 "/Applications/Velo Client Launcher.app"` (the CI job already ran it; this is the same after the download) .
2. Window: drag, **resize from every edge** (by-hand path), maximize button (winit `zoom`), minimize, Retina sharpness.
3. **Cmd+Q / Dock Quit** with Instant Play waiting: the game ends; the window place is remembered.
4. Text keys: Cmd+A / C / V / X / Z, Option+arrows (word), Cmd+arrows (line), Option+key characters.
5. Play 1.21.11 and 1.8.9; the game window opens in front; "Show window" asks once for Automation (System Events) - an ad hoc signature changes with every build, so the prompt comes back after each update unless the build is Developer ID signed.
6. Update: a tester build updates itself (app zip): the Dock shows the Velo icon and name afterwards (the hop runs in its own bundle copy; how LaunchServices treats an exec into a second bundle with the same identifier is the one thing to watch), text still sharp.
7. Open folder / browser / news links, file dialogs, sound, clipboard. On Intel the same.

## 6. Notes for the owner (decisions, no work left here)

* **SmartScreen** (Windows) warns about an unsigned installer and exe until it has reputation or a code-signing certificate;
  "More info > Run anyway". **Gatekeeper** (macOS): an ad hoc signed, not notarised app opened from a browser download needs
  right-click > Open once; with a Developer ID certificate and the Apple ID secrets the workflow signs and notarises the dmg itself.
* The Java installer `Velo-Client-Setup` and the jpackage `.exe` (WiX) are different install families: the Rust installer upgrades
  Inno installs (same `AppId`); a machine with only the WiX one keeps it next to the new one.

## 7. Files touched, results of the last run

New: `PLATFORMS.md`, `gate/platforms/check.sh`, `velo-core/src/{os,console}.rs`, `velo-system/src/open.rs`,
`velo-ui/src/manual_resize.rs`, `velo-app/build.rs`.
Edited, surgically: `velo-core/src/{lib,rules,paths,runtime,natives,launch}.rs`; `velo-system/src/{lib,platform}.rs` and
`velo-system/tests/system.rs` (one `cfg`); `velo-ui/src/{lib,app,textinput,text}.rs`; `velo-app/src/main.rs`,
`velo-app/src/widgets.rs`, `shell/game_window.rs`, `screens/account/sign_in.rs`, `screens/media/view.rs`,
`screens/{bug_report,crash_report,launcher_errors}.rs`; `packaging/package-native.sh`; `.github/workflows/package-launcher-native.yml`;
`docs/rust-launcher-parity.md` (Platforms table).

Round 2 (2026-12-01), new: `gate/platforms/{package.sh,check_iss.py,gl_fallback.sh}`, `packaging/{check_package.py,make_iss.py,macos/entitlements.plist}`,
`velo-system/examples/layout_probe.rs`, `velo-system/tests/macos_layout.rs`.
Edited: `velo-system/src/app_update.rs` (`data_dir`, `in_app_bundle`, `is_packaged`, `dirs_for`, `detect_install_for`, the bundle check in `check`;
Linux unchanged), `velo-system/examples/native_zip_check.rs` (optional system argument), `velo-ui/src/app.rs` (`first_window`, `Gl.transparent_ok`,
`graphics_fallback`), `velo-app/src/main.rs` (lookups, fallback toast, message), `packaging/package-native.sh`,
`packaging/windows/velo-setup.iss` (the `Native` block only), `.github/workflows/package-launcher-native.yml`, `gate/platforms/check.sh`
(scratch folder `platforms2`, winit check, `package` / macos_layout test), `docs/rust-launcher-parity.md` (Platforms rows, release pipeline notes 3 and 6).

Results of the last run (this PC, 2026-12-01):

| Check | Result |
|---|---|
| `check.sh windows mac test` | `x86_64-pc-windows-msvc` debug + release, `aarch64-apple-darwin`, `x86_64-apple-darwin`: no errors; winit work-area clamp present; tests: velo-core 8, velo-system 4 + 1 + 3 + `macos_layout` 5, all ok |
| `cargo check --workspace --all-targets` (Linux) | clean |
| `package.sh` | 5 packages (mac arm64 / x64 / tester, windows, linux), 13 negative bundle cases refused, both mac app zips accepted by the real updater and the unpacked hop bundle passes `check_package.py --sealed --probe`, installer script ok |
| `gl_fallback.sh` | A: windowed smoke run 24 pages on the default-version context with opaque windows, fallback noted, no panic; B: exit 1 with the list of tries |
| `gate/system/run.py` | same 90, different 0; single-instance 4 ok (Java and Rust side by side) |
| `gate/launch.py` (reference 1.6.2.2, smoke home) | 11 same, 2 differ (1.21.11, 26.2: Java picks ZGC + `SoftMaxHeapSize`, Rust G1 flags). `velo-core` is untouched by this work and the previous full run (`regress/logs/launch.log`) differed on other launch lines too, so it is not a platform regression; to be looked at by whoever owns the GC choice |

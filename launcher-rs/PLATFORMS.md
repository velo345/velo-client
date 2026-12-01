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
| Window cannot open | A failed GL context was a silent exit without a console (JavaFX would fall back to software rendering; Rust has no software path) | a message box on Windows, an osascript dialog on macOS (`fatal_dialog`) | compile only |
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
  the window manager. An undecorated window that is maximized by the system may cover the taskbar. Check it (list below).
* **No drag-to-top maximize, no un-maximize-by-dragging with the pointer under the grab point** on Windows and macOS (Java's
  chrome does both by hand on every OS but Linux; Rust uses the system's move, `drag_window`, which on Windows ends with
  the system's own snapping and on macOS does not snap). Cosmetic.
* **Native crash log**: the Linux signal handler is Linux-only. Windows writes a short crash log (exception code and
  module); macOS writes nothing (the system's own crash reporter does).
* **Instant Play on logoff / SIGTERM**: Unix signals end the parked game before the launcher; Windows' logoff message is
  not handled (the system ends the game with the session anyway).
* **`properties` comment line** writes "UTC" as the zone on Windows (Java: the local zone abbreviation). The line is a comment.
* **Software rendering**: none. The GL context needs OpenGL 3.3 or GLES (section 3).

## 3. Risks, in the order they would hurt

**macOS**
1. **Bundle layout.** The workflow puts `resources/`, `runtime/` and the manifest into `Contents/MacOS` next to the binary, because
   the launcher looks for them beside its own executable (`main.rs` `environment`, `app_update::dirs`). `codesign` does not
   like unsealed files there, and a bundle that does not verify can show as "damaged" after a browser download. The workflow
   therefore makes signing and verifying warnings, not errors. The clean fix is to move the data to `Contents/Resources` and
   make the two lookups try `../Resources` on macOS (a code change in velo-app/velo-system, not done here).
2. **App-zip updates leave the bundle.** The hop `exec`s `launcher-native/<v>/velo-launcher`, outside the `.app`: after the
   first update the Dock shows a plain executable (no icon, no name from the plist). For whoever owns the updater.
3. **GL.** A 3.3 core context through glutin's CGL is unverified, as is Skia's GL interface on it.
4. **Audio.** rodio / cpal on CoreAudio is compiled for the first time by CI.
5. **Gatekeeper.** Ad-hoc signed and not notarised: a browser download needs "right-click > Open" once. Owner decision.
6. Minimize of a borderless window, native fullscreen, the app menu (winit's default one) and `Cmd+Q` behaviour are unverified.
7. `GameWindow.focus` runs `osascript` and needs the Automation permission once (`NSAppleEventsUsageDescription` is set).

**Windows**
1. **GL.** A WGL 3.3 context must open on the graphics driver in use; remote desktops and some virtual machines only have
   OpenGL 1.1. Without it the launcher now says so in a message box and exits; the Java launcher would run in software.
2. **Transparent undecorated window** with WGL: drawn clear on a transparent surface; unverified.
3. **SmartScreen** warns about the unsigned installer and exe. Owner decision.
4. **Stale Java files**: the Rust installer has the same Inno `AppId` and the same Start menu / shortcut names as the Java one, so
   it installs over the Java folder, but the Java files (`Velo Client Launcher.exe`, `app/`) stay in it. Harmless, 100 MB.
5. `package-native.sh` runs in Git Bash: `uname` -> `windows-x64`, `python` fallback, no `unzip` (replaced by Python); the Inno
   step was never run (token substitution only).

## 4. Packaging (written, not run; CI only)

Changed in `.github/workflows/package-launcher-native.yml` and `packaging/package-native.sh` (nothing was triggered or pushed):

* macOS bundle named like the Java build's (`Velo Client Launcher.app`, tester `Velo Client Tester.app`; `CFBundleName` "Velo Client" /
  "Velo Tester"; identifier `net.veloclient.launcher` / `net.veloclient.tester`), so "drag it into Applications and replace
  the old one" (`update_flow.rs`) is true; `CFBundleIconFile` + `Logo.icns` (`Logo-dev.icns`) in `Contents/Resources`
  (the bundle had no icon); `NSSupportsAutomaticGraphicsSwitching`; `NSAppleEventsUsageDescription`; the runtime's dylibs and
  tools signed one by one before the bundle; `xattr -cr`; a dmg with the Applications link.
* the Inno step skips the tester flavour (the Java build does the same).
* `package-native.sh`: `python3` or `python`, and no `unzip`.

Not done, needs a decision: notarisation, Windows code signing, the Windows .exe's version info (Task Manager shows
"velo-launcher.exe"; jpackage gives the Java one its product name).

## 5. Manual test list for the owner

Take the CI artifact `velo-client-native-windows-latest` / `macos-latest` of a `workflow_dispatch` run (a tester build,
`tester=true`, installs next to everything else).

### Windows 10 / 11

1. Run `Velo-Client-Setup-<v>.exe` (or unzip the tar / app zip): no console window opens at any time; the launcher window shows.
2. Explorer, Start menu entry, desktop shortcut and the window's title bar / taskbar / Alt+Tab show the Velo icon.
3. Window: drag the top bar; resize from all 8 edges and corners; minimum size 1240x790; double-click the bar and the maximize
   button: **the window must stop above the taskbar** (not cover it); restore; minimize; close. Move it to a second monitor
   with a different scale and back.
4. Close and start again: the window comes back where it was (also maximized).
5. A German keyboard: type `@`, `\`, `{`, `}`, `[`, `]`, `€` in a text field; Ctrl+A / C / V / Z; Ctrl+Left / Right; paste from another app.
6. Play a profile (1.21.11 and 1.8.9): the game starts without a console window, the log is in `logs\launcher_<id>.log`,
   the game appears in Task Manager as `javaw.exe` with "Above normal" priority; Discord shows "Playing Minecraft".
7. Close the game while the launcher watches: crash dialog path with a killed game (Task Manager > End task).
8. Start a second launcher: it must not open; the first comes to the front.
9. Home > Running card > "Show window" brings the game forward.
10. Open folder buttons (profile folder, logs, screenshots); sign-in "open in browser"; every news link; "Show in folder".
11. Settings > anything with sound: a sound plays; the arcade (WASD on Home) has sound.
12. Servers page: a server that only has an `_minecraft._tcp` SRV record shows its status.
13. Export / import a profile through the file dialog; import from another launcher (Settings > Import).
14. Update: with an older tester build installed, publish a test release and let it update (app zip hop, then installer path).
15. Run `reg query HKCU\Software\Microsoft\DirectX\UserGpuPreferences` after the first Play: both `java.exe` and `javaw.exe` entries.
16. On a machine or VM without OpenGL 3.3: a message box says why instead of a silent exit.

### macOS (Apple Silicon and Intel)

1. Open the dmg, drag the app to Applications, start it (right-click > Open the first time): the Dock shows the Velo icon.
   Check `codesign --verify --deep --strict "/Applications/Velo Client Launcher.app"`; if it says the bundle is damaged
   see risk 1 above.
2. Window: drag the top bar; **resize from every edge and corner** (this is the by-hand path); minimum size; maximize
   button; the minimize button; close. Retina: text and images sharp.
3. **Cmd+Q and Dock > Quit** while a profile has Instant Play waiting: the waiting game must end; start again: the window is
   where it was.
4. Text fields: Cmd+A / C / V / X / Z, Option+Left / Right (word), Cmd+Left / Right (line), Option+Backspace (word),
   Cmd+Backspace (line); Option+key characters (`@` on a German Mac keyboard is Option+L).
5. Play 1.21.11 and 1.8.9 (the `-XstartOnFirstThread` argument comes from Mojang's JSON); the game window opens in front.
6. Home > Running card > "Show window": macOS asks once for permission to control System Events; allow it.
7. Open folder / sign-in browser / news links; file dialogs (export, import, shaders); sound; clipboard.
8. Update: a tester build updates itself (app zip); note what the Dock shows afterwards (risk 2).
9. On Intel: the same list; on Apple Silicon the Java runtime of Mojang for `mac-os-arm64` downloads on a version that needs it.

## 6. Files touched for this (for whoever reconciles with the other agents)

New: `PLATFORMS.md`, `gate/platforms/check.sh`, `velo-core/src/{os,console}.rs`, `velo-system/src/open.rs`,
`velo-ui/src/manual_resize.rs`, `velo-app/build.rs`.
Edited, surgically: `velo-core/src/{lib,rules,paths,runtime,natives,launch}.rs`; `velo-system/src/{lib,platform}.rs` and
`velo-system/tests/system.rs` (one `cfg`); `velo-ui/src/{lib,app,textinput,text}.rs`; `velo-app/src/main.rs`,
`velo-app/src/widgets.rs`, `shell/game_window.rs`, `screens/account/sign_in.rs`, `screens/media/view.rs`,
`screens/{bug_report,crash_report,launcher_errors}.rs`; `packaging/package-native.sh`; `.github/workflows/package-launcher-native.yml`;
`docs/rust-launcher-parity.md` (Platforms table).

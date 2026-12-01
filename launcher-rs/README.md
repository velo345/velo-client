# launcher-rs: the Velo Client launcher in Rust

A 1:1 port of the Java/JavaFX launcher (`../launcher/`): the same screens, files, requests and strings, drawn with Skia.
Same data folder and formats as Java, so a player can switch in either direction without losing anything.
Status and checklist: [`../docs/rust-launcher-parity.md`](../docs/rust-launcher-parity.md). Plan and targets:
[`../docs/launcher-rewrite-plan.md`](../docs/launcher-rewrite-plan.md). Rules for everyone working here: [`AGENTS.md`](AGENTS.md).

## Build and run

```
export CARGO_BUILD_JOBS=4 CARGO_INCREMENTAL=0        # the PC has 15 GB; one shared target folder
cargo build --release -p velo-app                    # target/release/velo-launcher (fat LTO: about 4 minutes)
cargo check --all-targets                            # must stay green
cargo build -p velo-app                              # debug: for gates; 3D is slow there (see below)
```

Never run Gradle from here. Linux needs OpenGL 3.3 (or ES) and X11 / XWayland: the window prefers X11 like JavaFX does, so window positions work.

`velo-launcher [-Dkey=value ...] [--launch <profile>] [--hidden|--visible|--ai --ai-port N]`. `-D` flags are read
like Java's system properties (`velo_system::flags`); the ones that matter:

| Flag / variable | What |
|---|---|
| `-Dvelo.dev=true` | the "Velo Client Tester" build (data in `.velo-client-dev`) |
| `-Dvelo.resources=<dir>` | where `gamejars/`, `modconfig/`, `store/`... live (default: next to the binary) |
| `-Dvelo.motion=true` | run the animations in the offscreen gates |
| `-Dvelo.gateTour=<dir> -Dvelo.gateSteps=a,b` | draw pages without a window, write pictures + node boxes (`gate/app`) |
| `-Dvelo.smoke=<dir>` | real window: visit every page, picture each, exit (`gate/app/smoke.sh`) |
| `-Dvelo.perfTour=<home s>,<still s>` + `VELO_PERF=<file>` | timing log of start, frames, page switches (`gate/perf`) |
| `VELO_UI_SMOKE=<dir>` | engine self-test on a virtual display (frames, RSS) |
| `VELO_3D_ASYNC=1` | headless runs: draw 3D on its own thread as a real window does |
| `-Dvelo.lagTour=<file>` + `VELO_PERF=<file>` | scripted use of the Locker / Store (tabs, hover, scroll, item pages) with per-step frame times (`gate/perf/lag`) |
| `VELO_PROFILE=<file>` | Linux: a sampling profiler without `perf` (the kernel here forbids it); `gate/perf/lag/prof.py` resolves it |
| `VELO_NO_PAINT_CACHE=1` | paint every filtered node and canvas from scratch each frame (the pictures kept between frames are off) |
| `VELO_3D_CPU=1` | draw the 3D previews with the CPU rasteriser even in a GL window (the GPU path is the default there) |
| `--features alloc-prof` (velo-app, perf builds) | sampling allocation profiler: live bytes by call site at the perf tour's `mem` points (`<VELO_PERF>.alloc-<page>.txt`) |

**No window on the owner's screen, ever.** Everything with a window runs inside `kwin_wayland --virtual` (command in
`AGENTS.md`; the gate scripts do it for you), then `~/.cache/velo-bench/bench/cleanup.sh`. Never start the installed
launcher, never sign in, never use a real `account.json` (the gates make a fake session in a throwaway home).

## Layout

| Crate | Mirrors (Java) | What |
|---|---|---|
| `velo-core` | `data/`, `instance/`, `launch/` (the pure parts) | paths and data files byte for byte, settings, instances, downloads, Modrinth, mod metadata, memory planner, Java runtimes, the whole game launch command |
| `velo-net` | `net/`, `social/`, `store/` services | sign-in, Velo server APIs, friends / parties, server pings, cosmetics, wallet |
| `velo-system` | `launch/` (processes), `update/`, root classes | updater (app zip and installer), single instance, running games, Instant Play, native crash check, idle, log |
| `velo-doctor` | `doctor/` | crash and problem finder with the same findings |
| `velo-ui` | `javafx.*` + `ui/` helpers | the JavaFX scene graph, CSS and layout rules on Skia: nodes, controls, animations, popups, 3D previews (`skin3d`, `wings3d`, `scene3d`), glass, window loop (`app.rs`: winit + GL) |
| `velo-canvas` | `GraphicsContext` | JavaFX canvas drawing on Skia |
| `velo-world` | the Home arcade (Velo World, Snake, Blockfall) | the game and its co-op relay |
| `velo-app` | `LauncherApp` and every screen | `main.rs` = `LauncherApp.main/start`, `app.rs` = the window and services, `screens/` one module per page / dialog |
| `velo-glass-spike` | - | throwaway test of the glass look (kept for the numbers) |

Each module starts with a line naming the Java class it mirrors; names are the Java names in snake_case, so the two can be
read side by side.

## Gates (Java and Rust do the same thing on the same input, then compare)

All under `gate/`; scratch output goes to `~/.cache/velo-rs-gate/<area>/`. Throwaway homes only.

| Gate | Checks |
|---|---|
| `gate/data.sh`, `gate/datalayer.sh` | every data file read and written back unchanged (bytes) |
| `gate/launch.py` | the game launch command, all versions |
| `gate/doctor/run.py` | saved crash reports through Doctor |
| `gate/net/run.py`, `gate/flows/run.py` | accounts, server APIs, send flows against a fake internet |
| `gate/system/run.py` | updater and system |
| `gate/ui/*.sh` | engine against JavaFX: geometry, pixels, 3D, effects |
| `gate/app/run.sh` | every page without a window: node boxes against the Java launcher |
| `gate/app/smoke.sh` | whole launcher offscreen with motion, then in a real window in a virtual KWin (24 pages); no panic, no error line |
| `gate/world/*.sh` | Velo World frames, audio, co-op messages |
| `gate/perf/run.sh` | start time, memory, idle CPU, page switches, Rust vs Java; `SEED=empty|corrupt|data` for robustness |
| `gate/audit/` | Java methods / strings / flags without a Rust twin |

## Performance tooling (`gate/perf`)

`gate/perf/run.sh rust [smoke|empty|corrupt|data]` and `gate/perf/run.sh java [idle|nav]` run the **release** build (or the
Java reference from `~/.velo-client-dev/launcher-app/current.txt`) in a virtual KWin without network, sample
`/proc/<pid>` once a second (`sample.py`; `PERF_THREADS=1` adds per-thread CPU), and `analyze.py <folder>` prints the
numbers. In the Rust log (`VELO_PERF`): `frame <paint us> <swap us>` per drawn frame, `paint_requests` (which nodes
asked for repaints) and `running` (which animations keep the loop awake) every 300 pulses.
`BIN=<binary>` and `PERF_SCRATCH=<dir>` run another build (a thin-LTO one with symbols builds in 4 minutes with
`CARGO_PROFILE_PERF_INHERITS=release CARGO_PROFILE_PERF_LTO=thin --profile perf`) into another folder; `MEM=1 analyze.py <folder>` prints resident MB by kind
of mapping after every page; slow UI-thread jobs, timers and animation actions (> 3 ms, with the closure's name) are listed under each page switch;
`-Dvelo.perfPages=locker,skins` visits only those pages; `VELO_3D_THREADS=n` caps the 3D rasteriser's threads.
The numbers are in the Performance table of the parity doc.

`gate/perf/lag/` measures the pages that lagged (Locker tabs, Store tabs and item pages) while they are *used*: `build.sh` makes a thin-LTO
build with line tables into `~/.cache/velo-rs-gate/lag/target` (never `target/release`), `run.sh <tour.txt> [name]` plays a tour file
(`locker.txt`, `store.txt`, `both.txt`; steps of `name | actions | dwell ms`) in a virtual KWin on a fresh made-up home with the real, public
store catalog (everything complete is owned), and `lag.py <run folder>` prints per step: frames per second, UI-thread work per second
(`pulse` + paint), paint average / worst, the click's own work, click to first painted frame, and CPU by thread. `PROFILE=1` adds the
sampling profiler (`prof.py <samples> <the same binary> --thread velo-launcher --step <name> --perf <perf.log>`; always pass `BIN=` a binary
you copied, cargo overwrites `target/perf/velo-launcher`). Nodes asking for repaints, layers and canvas pictures are counted in the
`paint_requests` lines.

`gate/perf/mtrace/run.sh <binary with symbols> [name]` traces every malloc of the C / C++ side too (GL driver, Skia, fontconfig, audio): an
LD_PRELOAD library (`mtrace.c`) keeps live bytes per call stack and dumps them every 5 s while the perf tour idles on Home; `analyze.py <dump>`
symbolises them and sums by owner (`GL_CALLERS=n` splits the driver's bytes by the first n frames in the binary, `GL_PREFIX=skia` etc. other owners).
Never quote RSS from a traced run (the tracer's tables are resident too). The attribution is in the parity doc (Perf round 4).

## How it differs from Java on purpose

* **One process, no JVM.** Start is the binary (under 10 ms to `main`); no runtime folder, no AppCDS, no `ClassPreloader`.
* **Window loop** (`velo-ui/src/app.rs`): draws only when something changed and sleeps otherwise. With only
  once-a-second timers left it wakes when the next one is due, not at 60 Hz. Java's `RenderGate` still exists as
  `render_gate`: after 30 s without input (or unfocused / minimised) the decorative animations pause and the loop sleeps.
* **3D previews are drawn on the GPU** through the window's own OpenGL context (`scene3d::gpu`: the CPU-prepared triangles,
  JavaFX's ES2 Phong shader as GLSL, 4x multisampling, resolved into a Skia texture right before the window's frame). The
  CPU rasteriser (an exact port of JavaFX's output, checked pixel for pixel) stays for software windows, headless runs, card
  thumbnails and as the fallback (no GL 3.0 / ES 3.0, a shader that does not build, `VELO_3D_CPU=1`). `gate/ui/scene3d.sh`
  checks both against Java. The idle Home player is drawn at 30 frames a second while nothing touches it (60 while it waves,
  plays an emote or is dragged); Java's GPU path always runs 60.
* **Pacing**: while only slow decorations move (ridgeline, the quiet 3D player) the loop keeps a 30 fps beat; a key frame action due between
  two beats waits for the next one. Long Store grids are built over a few frames (`kit::fill`, about 10 ms in the click, 6 ms a frame after) with
  the same stagger as Java's. The interface sounds' audio device is let go after 30 s without a sound and reopened when the mouse comes back.
* **Window moves and maximise**: Wayland clients cannot place their own window, so maximise is the window manager's (no
  180 ms glide); dragging and resizing use the compositor's own (`NativeWindowDrag` is not needed).
* **No Java-only machinery**: `RenderGate`'s JavaFX parts, `FxStallWatchdog`, `ClassPreloader`, the AWT clipboard
  fallbacks, JavaFX version checks of the updater. Their jobs are done by the engine or do not exist.
* **Bugs fixed instead of copied** (decided with the owner: Java is replaced, not patched): profile zip path escape,
  Instant Play released on every Play, the Advent calendar that Java never opened (guard bug), the installed-assets save
  race. The full list of differences kept on purpose is `gate/audit/GAPS.md` section C.
* **Log lines** are not word for word (74 strings, `gate/audit/GAPS.md` appendix A); user-facing strings are.

## Debug builds

Glass (and 3D in headless runs) is software-drawn, so unoptimised builds are about 10x too slow to judge. `velo-ui` is built with
`opt-level = 2` even in debug (root `Cargo.toml`); timing numbers always come from `--release`.
Do not leave `target/debug/incremental` behind (use `CARGO_INCREMENTAL=0`) and delete `target/release` when the numbers
are taken: the disk is small.

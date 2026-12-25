# Launcher rewrite (and what it means for Minecraft itself): plan

Written 2026-11-30. Planning only. Nothing here is built yet.

## Short answer

- **Launcher: Rust with Skia for drawing.** Same design, same logic, same data folder. Target: window in under 0.2 s, under 120 MB of memory.
- **Keep the Java launcher** until the new one passes a screen-by-screen visual comparison. No big-bang switch.
- **Do not write our own Minecraft engine.** Test the existing Rust engines as a separate, opt-in profile first, then decide.
- **A faster launcher does not raise in-game FPS or lower game memory.** Those belong to the game process (last section).

## Where we are (measured today, 1.6.1.4, Linux, empty profile, signed out)

| | Today |
|---|---|
| Home ready after the Java code starts | ~1.1 s (JVM start comes on top, about 0.4 s) |
| Memory at idle | ~420 MB (peak 650 MB) |
| Code | 309 Java files, ~100k lines |
| Of that: UI | ~53k |
| Of that: arcade game on Home | ~13k |
| Of that: `LauncherApp.java` alone | 7.7k |
| Styling | 5.4k lines of CSS |

Signed in with a full library, memory and start time will be higher. Phase 0 measures that.

## Options

| Option | Start / memory (estimates) | Can it look identical? | Effort | Verdict |
|---|---|---|---|---|
| Stay on Java, add JDK 25 AOT cache | somewhat faster start, same memory | Yes, it's the same code | Days | Do it anyway as a stopgap |
| GraalVM native image of the JavaFX launcher | fast start, less memory | Yes | Unclear: JavaFX + reflection + 3 platforms is fragile | Worth a 1-2 day spike, not a plan |
| Tauri (web view) | fast start, memory depends on the web view | Mostly; web views differ per OS | Rewrite | No: Linux web view differences work against "100% identical" |
| Flutter | fast start, moderate memory | Good (built-in blur); our 3D previews are the weak spot | Rewrite | Second choice |
| Slint / Iced / egui | very light | Hard: glass blur and our effects would be fought for | Rewrite | No |
| **Rust + Skia + winit** | **fastest, lightest** | **Yes: Skia has the blur, shadows, gradients, text and shaders we need** | Rewrite | **Recommended** |

"Easier for me": Rust's compiler catches most of the bugs that cost us test runs, and it needs no on-screen run to prove a build is sound. Flutter UI code is quicker to write, but the 3D skin and cloak previews make it the worse fit.

## Targets (goals to verify, not promises)

| | Target |
|---|---|
| Window with real content | < 200 ms |
| Page switch | 1 frame |
| Memory at idle | < 120 MB |
| CPU at idle (no animation visible) | 0% |
| Download size | well under today's bundled runtime |

## Architecture

- `velo-core`: sign-in, downloads, versions, launching, instances, mods, Doctor, updater. No UI. Fully testable offline.
- `velo-ui`: design tokens (generated from `launcher.css`), a small widget set of our own, one module per screen.
- `velo-3d`: skin, cloak, wings and pet previews.
- `velo-arcade`: the Home game, including co-op.
- Same data folder and file formats as today, so users switch (and switch back) without losing anything. Server API unchanged.

## How "100% the same" is enforced

1. **Capture the original.** A dev tool in the Java launcher dumps, for every screen and state (hover, open popup, dialog, empty, loading, error): a screenshot **and** the element tree with exact positions, sizes, fonts, colours, radii and effects.
2. **Inventory behaviour.** Every animation with its duration and curve, every keyboard shortcut, every easter egg: Konami backflip and confetti, the 3-4 a.m. moon, the birthday party hat, the arcade.
3. **Gate every screen** on two checks: element positions match to the pixel, and the image difference stays under a small threshold.
4. **Honest limit:** text will not be byte-identical between JavaFX and Skia (different anti-aliasing). Layout can be exact; glyph edges are judged by eye, side by side.
5. **You sign off** each screen from a before/after sheet. Centring and alignment problems show up there, not after release.

## Phases

| Phase | What | Done when |
|---|---|---|
| 0 | Capture tool, reference set, inventory, signed-in measurements | Every screen and state is listed and captured |
| 1 | **Spike:** Home only (glass, side nav, 3D player, Play) | Passes the visual gate on Linux and Windows and hits the start/memory targets. **Go / no-go** |
| 2 | `velo-core` | Same results as Java on recorded cases (saved crash reports replayed through Doctor, launch command compared) |
| 3 | Screens, one by one: Profiles, Library, Mods, Locker, Store, Settings, dialogs | Each passes the gate |
| 4 | Arcade and easter eggs | Play-tested against the original |
| 5 | Installers, signing, auto-update **from the Java launcher** | An old install updates itself on all three systems |
| 6 | Tester channel, then release | No open regressions |

Phase 3 is by far the biggest. I would not give a date before Phase 1 shows how fast a screen goes through the gate.

## Risks

- Windows and macOS rendering (scaling at 125/150%, fonts) need real machines or testers from Phase 1 on.
- Microsoft sign-in, token storage and the updater must be exactly right: a broken updater strands users.
- Two launchers in parallel for months: every new feature has to wait or be built twice. Best to freeze launcher features during Phase 3.

## Minecraft itself

**What exists** (their own claims, not verified by me):

| | [Horizon](https://github.com/rdbtCVS/horizon) ([docs](https://playhorizon.dev/docs)) | [Pomme](https://github.com/PommeMC/Client) ([site](https://pomme.rs/)) |
|---|---|---|
| What | Java Edition rewritten in Rust | Rust + Vulkan client for vanilla servers |
| Versions | 26.3 only | joins 1.20 to 26.3 |
| License | LGPL-3.0 (older parts MIT) | GPL-3.0 (single-player part AGPL) |
| Fabric mods | no (own Rust mod system) | not mentioned |
| Microsoft sign-in | not stated | yes |
| Speed claim | 3.5x faster start, +38% FPS vs modded Java | no numbers |
| State | players still find differences | "expect missing features and bugs" |

**What it would mean for Velo**

- **None of our 158 modules would run.** They are Java mixins. Each would be rewritten.
- **Server bans are an open risk.** A reimplemented client does not behave exactly like Java, and neither project says how anti-cheats treat it.
- **Licensing:** GPL code inside our product would clash with the closed Velo+ addons. LGPL is workable but has duties.
- **Legal:** both need the user to own the game, but Pomme says its code is ported line by line from the decompiled game. Get this checked before Velo, which takes money, distributes anything like it.
- **Building our own** from scratch would take years of work that these projects have already started. Not recommended.

**Recommended path**

1. Phase H0 (about a day): run Horizon and Pomme on your PC with our benchmark harness against Velo Vulkan: FPS, 1% lows, memory, start to world.
2. Only if the gain is large: offer one as an **experimental engine** profile that the launcher installs and starts as a separate program. No shared code, clearly labelled, off by default.
3. Meanwhile keep improving the Java game, which is where our players are today:
   - own Vulkan renderer (1.21.11)
   - Instant Play for an immediate start (the waiting game holds about 1.5 GB, the launcher's own estimate)
   - JDK AOT cache for faster start. Expect a limited effect: it covers the JDK and libraries, not classes loaded by Fabric's own loader.

## Decisions for you

1. Rust + Skia, yes or no?
2. Go-ahead for Phase 0 + 1 (capture + Home spike)?
3. Run the H0 engine benchmark?

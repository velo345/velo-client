# macOS: where the render thread waits for the screen, and what Velo can do about it

Research + plan, 2026-12-07. Nothing here was run on a Mac (the lab has none). Everything is either read from the
decompiled 26.2 / 26.3 jars (`javap`), read from MoltenVK's source and the MoltenVK build that ships inside LWJGL, or
labelled "unverified". No speedup is claimed anywhere.

## 0. Short version

* A rival announced a macOS-only "up to 3x" present fix. Their numbers (26.3 Vulkan, lobby): avg 241.8 -> 379.7 FPS,
  1 % lows 88.5 -> 290.0, 0.1 % lows 52.4 -> 253.5; render-thread profile `semaphore_timedwait_trap` 2614.6 -> 0.0 and
  `mach_msg2_trap` 102.0 -> 44.1. Those traps are plain "thread parked in the kernel" frames. They say *where* the thread
  waited, not *what* it waited for.
* **Velo's Linux/Windows decoupled present does not transfer to a Mac as it is.** On MoltenVK `vkAcquireNextImageKHR`
  never waits and never answers `VK_NOT_READY`, so there is no "miss" to hook. The Metal drawable (`nextDrawable`, which
  parks in `semaphore_timedwait_trap` - see section 2) is taken later, inside the end-of-frame `vkQueueSubmit`, when MoltenVK
  encodes the blit into the swapchain image. (The old comment in `DecoupledPresent` gave a different, wrong reason for
  keeping it off on Macs; corrected.)
* Swapchain image count and present mode are already as good as MoltenVK allows: vanilla asks for 3 images (= Metal's max
  `maximumDrawableCount`) and, with VSync off, `IMMEDIATE` (= `displaySyncEnabled = NO`). MoltenVK offers only `FIFO` and
  `IMMEDIATE`; there is no `MAILBOX`. A mixin that changes the request would change nothing.
* The one change reachable with **zero new native code** is an environment variable for the game process:
  `MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0` (MoltenVK then runs `vkQueueSubmit` / `vkQueuePresentKHR` on its own dispatch
  queue, so a `nextDrawable` stall no longer parks the render thread). It may move the wait instead of removing it (section 3).
  Whether it helps can only be answered by a Mac.
* **Built (default OFF, macOS only):** a launcher switch pair "Frame timing log" / "Async frame submit (Vulkan)" and a game-side
  frame-wait logger, so a Mac tester can run an A/B and send back a small file with the render-thread wait per call, FPS and
  the 1 % / 0.1 % lows. Section 6 and 7.
* **Not built:** anything that skips frames or touches Metal. Designs for it are in section 4, with the rule that makes them
  safe on MoltenVK.

## 1. What Velo does on macOS today

| Area | State | Evidence |
|---|---|---|
| Rust launcher builds | compiles for `aarch64-apple-darwin` and `x86_64-apple-darwin` (`cargo check --workspace --all-targets`), `.app` bundle packaging in CI. **Never run on a Mac.** | `launcher-rs/PLATFORMS.md` sections 1, 4, 5 |
| Game launch | Mojang's version JSON gives `-XstartOnFirstThread` for `osx` (checked in the 26.2 and 26.3 JSONs); natives `natives-macos(-arm64)`; Java runtime key `mac-os(-arm64)`. The AppKit main thread is the game's "Render thread". | `~/.gradle/caches/fabric-loom/26.3/mojang_minecraft_info.json`, `launcher-rs/velo-core/src/{rules,natives,runtime}.rs` |
| Window / input | 26.3 uses **SDL3** (LWJGL `lwjgl-sdl`), 26.2 and older GLFW. Vulkan surface: `SDL_Vulkan_LoadLibrary(VK.getFunctionProvider().getPath())`, so SDL and LWJGL share the **MoltenVK that LWJGL bundles** (`libMoltenVK.dylib` inside `lwjgl-vulkan-natives-macos*.jar`). | `VulkanBackend.loadLibrary` (javap), `NativeLibrariesBootstrap` |
| Which renderer a Mac gets | **OpenGL by default.** `PreferredGraphicsApi.getBackendsToTry` is GL-first for DEFAULT; `AutoVulkan` never switches a Mac; the Rust launcher forces OpenGL on macOS for the own-renderer versions (`graphics.rs`: `cfg!(target_os = "macos") \|\| needs_opengl`). A Mac plays Vulkan only if the player picks it in the options. Whatever helps the Vulkan path therefore reaches opt-in players only. | `PreferredGraphicsApi`, `AutoVulkan.java`, `launcher-rs/velo-core/src/graphics.rs` |
| MoltenVK in LWJGL 3.4.1 and 3.4.3 | Both `libMoltenVK.dylib` report version string 1.4.2 (`strings`); 3.4.3 is what 26.3 ships. The binary advertises `VK_KHR_present_id`, `VK_KHR_present_wait`, `VK_GOOGLE_display_timing`, `VK_EXT_swapchain_maintenance1` among its extension names (whether a given Mac exposes them is unverified). | extracted jars, scratch only |
| Mojang knows about MoltenVK | `VulkanDevice` has `isIntegratedIntelMoltenVK` (vendor 0x8086) and picks direct buffers for it; `VulkanInstance` enables `VK_KHR_portability_enumeration` on OSX. | javap of 26.3 `VulkanDevice`, `VulkanInstance` |
| Velo present features on Mac | Decoupled present: off (`DecoupledPresent.MAC`). Threaded present: `eligible()` needs decoupled -> off. Frames in flight: stays 2 (auto needs `eligible()`). So the Mac runs vanilla's present exactly. | `DecoupledPresent`, `ThreadedPresent`, `FramesInFlight` |
| Other Mac code in the game | ObjC calls from Java already exist: `WindowOcclusion` calls `objc_msgSend` through LWJGL `ObjCRuntime` + `JNI.callPPJ`, and takes the `NSWindow` from SDL's `SDL.window.cocoa.window` property. So reaching a `CAMetalLayer` from Java needs no compiler (section 4, D3). | `util/WindowOcclusion.java` |

## 2. The Vulkan present path, and where the two traps can come from

### 2.1 Minecraft 26.3 (26.2 is the same shape under `com.mojang.blaze3d.*`)

`Minecraft.renderFrame(boolean)`, read from bytecode:

1. If the surface needs reconfiguring or is suboptimal: `GpuSurface.configure(width, height, presentMode)` where the mode is
   `PresentMode.getSupportedVsyncMode(supported, vsync)`: VSync on -> `FIFO` only; VSync off -> first of `IMMEDIATE, MAILBOX, FIFO`.
2. `GpuSurface.acquireNextTexture()` (`VulkanGpuSurface`: `vkAcquireNextImageKHR(timeout = 5 s)`, rotating 2 acquire semaphores;
   anything but success / suboptimal / out-of-date is a crash).
3. extract / update / render (the CPU work of the frame), then `blitFromTexture` (only `if isAcquired`): records a blit of the
   main target into the swapchain image.
4. `CommandEncoder.submit()`: ends the command buffer, signals a **timeline semaphore** (`submitSemaphore`, value
   `currentSubmitIndex`), submits, then `awaitSubmitCompletion(currentSubmitIndex - 2, 5 s)` = `vkWaitSemaphores` on the
   timeline. So at most **two submits in flight**; this wait is the throttle (hard-coded 2; Velo's `FramesInFlight` makes it 3
   on 26.2 only).
5. `GpuSurface.present()` (only `if isAcquired`): `vkQueuePresentKHR`, waiting on a per-image present semaphore.
6. `FramerateLimiter.limitDisplayFPS`.

Swapchain (`VulkanGpuSurface.configure`): `minImageCount = max(3, caps.minImageCount)`, `imageUsage = TRANSFER_DST` only,
`compositeAlpha = OPAQUE`, `clipped = true`, present mode as above.

### 2.2 What MoltenVK (the version inside LWJGL) does with that

Read from MoltenVK source (`main` and tag v1.4.1; the dylib identifies as 1.4.2, tag text not fetched) plus `strings` on the
shipped dylib:

* **Surface caps** (`MVKPhysicalDevice::getSurfaceCapabilities`): `minImageCount 2`, `maxImageCount 3` ("Metal supports 2 or
  3 concurrent CAMetalLayer drawables"). **Present modes** (`getSurfacePresentModes`): `FIFO`, plus `IMMEDIATE` when
  `presentModeImmediate`. Never `MAILBOX`.
* **Swapchain create**: `layer.maximumDrawableCount = imageCount` (so vanilla's 3 = max; Velo's decoupled "4th image" would be
  clamped to 3), `layer.displaySyncEnabled = (presentMode != IMMEDIATE)`, `layer.framebufferOnly = !(usage has any of
  TRANSFER_SRC/DST, SAMPLED, STORAGE)` -> **NO** here, because Minecraft asks for `TRANSFER_DST` (it blits). `opaque` follows
  compositeAlpha.
* **`vkAcquireNextImageKHR`**: `MVKSwapchain::acquireNextImage` picks the image with the oldest availability and calls
  `acquireAndSignalWhenAvailable`; the `timeout` parameter is not used; if the image is "available" the semaphore is signalled
  at once, otherwise the signaler is queued. It never calls `nextDrawable` and never returns `VK_NOT_READY`.
  An image becomes available again when it is **presented** (`getPresentationSignaler`), not when the compositor is done with it.
* **`nextDrawable`** is called lazily in `MVKPresentableSwapchainImage::getCAMetalDrawable` (a bounded retry loop over the image
  count), from `getMTLTexture(0)` - i.e. the first time anything touches the swapchain image's texture - and again in
  `presentCAMetalDrawable`. With the blit recorded in step 3, that first touch is when MoltenVK **encodes the command buffer
  inside `vkQueueSubmit`** (step 4) on the calling thread.
* **Submit / present threading**: `MVKQueue::submit` runs inline on the calling thread unless `MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0`,
  in which case both `vkQueueSubmit` and `vkQueuePresentKHR` are `dispatch_async`ed to a queue. Documented default: `1` (inline).
* **Present** (`MVKQueuePresentSurfaceSubmission::execute`): encodes the semaphore waits, puts a *scheduled handler* on a
  Metal command buffer that calls `[drawable present]` (or `presentAtTime:` for `VK_GOOGLE_display_timing`), commits, returns.
  `MVK_CONFIG_PRESENT_WITH_COMMAND_BUFFER` is still a string in the dylib but the v1.4.1 source no longer reads it: not a lever.
* **Timeline semaphores** (what the vanilla throttle waits on) are always `MTLSharedEvent`; the dylib references
  `waitUntilSignaledValue:timeoutMS:` for `vkWaitSemaphores`.

### 2.3 Candidate sources of the two traps

`-[CAMetalLayer nextDrawable]` parks in `semaphore_timedwait_trap` when all drawables are out (a Qt bug report shows exactly
that stack; Apple documents a 1 s timeout). A `MTLSharedEvent` wait is the other plausible parker. So for the render thread:

| Candidate | Where it hides in the frame | Why it fits | Why it might not |
|---|---|---|---|
| A. `nextDrawable` inside the end-of-frame `vkQueueSubmit` (MoltenVK encoding the swapchain blit) | step 4 | all 3 drawables are in the compositor/GPU pipeline; Minecraft presents every frame; `IMMEDIATE` still recycles drawables only as fast as WindowServer takes them | a profile alone cannot tell it from B without the Java caller frame |
| B. the throttle `vkWaitSemaphores` (frame N-2 GPU completion) | step 4 | GPU-bound or drawable-bound frames end up waiting here no matter what | a GPU-bound wait would not go to **zero** from a present change; -100 % points to A (or to an arrangement where the wait moved to another thread) |
| C. `nextDrawable` in `vkQueuePresentKHR` | step 5 | only if nothing touched the image earlier | the blit already did (A) |
| `mach_msg2_trap` | whole frame | present/commit/`nextDrawable` talk to WindowServer and the GPU driver over Mach IPC; and with `-XstartOnFirstThread` the render thread **is** the AppKit thread, so SDL's per-frame event pump also ends in `mach_msg` | cannot be split without caller frames |

The chart's -100 % would fit "the `nextDrawable` / throttle wait no longer happens on the render thread", which can be true
without any frame being shown sooner. The rival's FPS probably counts **rendered** frames (the same convention as Velo's own
counter, see `DecoupledPresent.shownFps`), so +57 % may include frames that were never shown. This is unverified; it is why the
log in section 6 records each call's wait separately and labels present calls honestly.

## 3. Zero-new-native-code levers (env vars, requests, hints)

| Lever | Where | Expected effect | Risk | Verdict |
|---|---|---|---|---|
| `MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0` | launcher env (Vulkan only) | `nextDrawable` stall + MoltenVK's CPU encode move to a GCD thread; the render thread then parks only in vanilla's throttle (still bounded to 2 submits ahead). If drawable recycling is the limit, the wait **moves** (to the throttle) and FPS barely changes; if the limit is CPU encode + a bursty stall, lows may improve. | errors (device lost, OOM) reach the app late; +up to one frame of latency; pacing can get bumpier; Velo readbacks (Clips, Rewind) wait on fences/semaphores from other threads - not yet exercised on a Mac | **ship as a tester experiment (done, default OFF)** |
| Request more images / different present mode in the game | mixin in `VulkanGpuSurface.configure` | none: vanilla already asks 3 (= max) and `IMMEDIATE` with VSync off; `MAILBOX` is not offered; Velo's 4th image is clamped | none | skip |
| `MVK_CONFIG_USE_METAL_ARGUMENT_BUFFERS`, `FAST_MATH_ENABLED`, `SWAPCHAIN_MIN_MAG_FILTER_USE_NEAREST` | env | already default-good (`1`, `2`, `1`); they affect shader/descriptor cost, not the present wait; the swapchain is never scaled | - | skip |
| `MVK_CONFIG_VK_SEMAPHORE_SUPPORT_STYLE` | env | default `1` (MTLEvent where safe) is what the docs recommend; falls back to `0` on Rosetta2 / some NVIDIA | wrong value can deadlock multi-queue | skip |
| `MVK_CONFIG_PREFILL_METAL_COMMAND_BUFFERS` | env | encodes at record time instead of submit; moves cost, not the drawable stall | documented artifacts with reset-after-record | skip |
| `MVK_CONFIG_PRESENT_WITH_COMMAND_BUFFER` | env | no longer read by 1.4.x source | - | not a lever |
| `MVK_CONFIG_PERFORMANCE_TRACKING` + `PERFORMANCE_LOGGING_FRAME_COUNT` + `LOG_LEVEL` | env | MoltenVK prints a "Frame interval" statistic taken from the *presented handler* - the only built-in way to see frames actually shown, without code | tracking adds small overhead; log format unverified | optional manual extra for a tester, not wired |
| `framebufferOnly = YES` (swapchain without `TRANSFER_DST`) | mixin + a different blit | Metal may then use cheaper drawable memory/compositing paths | the blit into the swapchain would have to become a draw (vanilla's `blitFromTexture` is a vkCmdBlitImage); real work, effect unknown | later, only if the log points at the compositor |
| SDL3 hints | `SDL_SetHint` before window creation | SDL has no present-pacing hint for Metal/Vulkan layers | - | nothing found |
| OpenGL path (default on Macs) | `SDL_GL_SetSwapInterval` in `GlSurface.configure`, `SDL_GL_SwapWindow` in `present()` | GL on macOS is Apple's translation layer to Metal; Mojang already sets interval 0 for "VSync off". No lever identified, nothing promised. The log works on GL too (acquire/submit are cheap there; the swap shows up as `present`). | - | measure only |

Silent-break list for anything in this table: tearing (`IMMEDIATE` + windowed compositor is fine; exclusive fullscreen may
differ), frame-pacing judder, ProMotion displays (variable refresh), Intel Macs (integrated GPU, older MoltenVK feature paths,
Mojang's own direct-buffer special case), macOS < 11 (LWJGL 3.4 MoltenVK on x64 needs 11+), Mission Control / Spaces / display
change / minimize (`VK_ERROR_OUT_OF_DATE`, handled by vanilla's reconfigure path), VulkanMod/Sodium combinations.

## 4. Can the decoupled-present idea work on a Mac? Designs and the rule that keeps them safe

What Linux/Windows does (`VulkanDecoupled*Mixin`, `ThreadedPresent`): acquire with timeout 0, on `NOT_READY` render the frame
but skip blit/present; late acquire before the blit; a worker thread takes the last submit + present. On a Mac:

* **Acquire never misses** (2.2), so the miss signal does not exist. Nothing to hook.
* **Hard rule for any frame-skipping design on MoltenVK: every acquired image must be presented.** An acquire without a
  present leaves the image "unavailable" forever; the next acquires consume the other images and the third waits on a queued
  availability signal that nothing will fire - the GPU (or MoltenVK's inline CPU semaphore wait) hangs. So a skipped frame must
  skip the **acquire**, not just the blit and present. Velo's non-waiting acquire already satisfies this on a miss (nothing
  acquired); a Mac design must decide to skip *before* acquiring.
* Designs, cheapest first:
  * **D0 - MoltenVK's own async queue** (the env var above). No Java change. Moves the park, does not skip frames.
  * **D1 - Velo's present worker on a Mac** (`ThreadedPresent`: end-of-frame submit + present on a worker): the same
    effect as D0 but in Java; it also keeps vanilla's acquire/present pairing. Needs `eligible()` to allow Mac without decoupled
    present, and on 26.3 `ThreadedPresent`/`FramesInFlight` are not ported (they hurt lows there). Only worth it if D0 shows a
    gain but misbehaves (D0 offers no control over queue depth or error surfacing).
  * **D2 - mailbox emulation (real "skip frames, keep rendering")**: render every frame into the main target as now, but only
    **acquire + blit + present when the previous present is known to be on screen** (or after at most ~50 ms so the picture
    can never freeze). "Known to be shown" is the hard part: the only Java-reachable signals are `VK_KHR_present_id` +
    `VK_KHR_present_wait` (`vkWaitForPresentKHR` with timeout 0) or `VK_GOOGLE_display_timing`, both in the MoltenVK binary but
    **not enabled by Mojang's device creation** (a mixin on `VulkanDevice` setup + a pNext on the present info; unverified that a
    given macOS exposes them). A cheaper proxy (the timeline value of the submit that carried the last present has completed)
    is necessary but not sufficient, because the compositor still holds the drawable. State machine to unit-test on Linux:
    `{IDLE, PRESENT_PENDING}` with a monotonic clock and an injected "shown?" predicate; transitions covered by the force-after
    rule. FPS then counts rendered frames and `present_calls` the shown ones (the log already separates them).
  * **D3 - own `CAMetalLayer` / `presentDrawable` from a helper thread (native Metal)**: last resort. Note a helper thread
    cannot just pre-call `nextDrawable` for MoltenVK: that takes one of the 3 drawables and MoltenVK would starve. Reaching the
    layer from Java is possible without a compiler (`objc_msgSend` via LWJGL, as `WindowOcclusion` does), e.g. to read/set
    `maximumDrawableCount`, `displaySyncEnabled`, `allowsNextDrawableTimeout`, `framebufferOnly` - but MoltenVK sets them itself
    at swapchain creation and re-sets them on every reconfigure, so a Java poke is fragile. Not recommended before D0/D2 data.

## 5. What can and cannot be tested without a Mac

| On Linux (done or doable) | Needs a Mac tester |
|---|---|
| Rust: the env/JVM-flag decision as a pure function of `Os`, 6 unit tests (`velo-core::mac_present`); whole `velo-core` suite and `velo-app` check pass | Does the launcher setting appear and persist; does the game get the variable (the log header prints every `MVK_*` variable it sees) |
| Java: `FrameStats` (1 % / 0.1 % low definition, wait columns, growth, empty) via `tools/macpresent/FrameStatsCheck.java` | Everything about real frame times and where the waits are |
| Mixins compile on **all** versions (`compileClientJava` 1.21.1 ... 26.3); injection targets checked against the 26.2 and 26.3 jars with `javap` (acquire / submit / present / `awaitSubmitCompletion`); applied only when `-Dvelo.macPresentStats=true` | The mixins actually apply on a Mac (log header exists and has window lines) |
| D2 state machine (if ever built) as a mock | Whether `present_wait` / display timing exist, whether D0 helps or hurts, tearing, pacing, Intel, ProMotion |

No game was started for this work.

## 6. What was built (default OFF)

**Launcher (Rust, macOS only; a no-op on Windows/Linux):** two toggles in Settings, shown only on a Mac (`velo-app/src/screens/settings.rs`),
stored as `macPresentLog` and `macPresentBoost` (both default `false`) in `launcher-rs/velo-core/src/settings.rs`.
`velo-core/src/mac_present.rs::plan(os, boost, log, vulkan)` returns what the game process gets:

| Toggles | Environment | JVM properties |
|---|---|---|
| both off | - | - |
| log on, boost off (**arm A, baseline**) | - | `-Dvelo.macPresentStats=true -Dvelo.macPresentArm=baseline` |
| log on, boost on, Vulkan (**arm B**) | `MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS=0` (only if the user has not set it) | `... -Dvelo.macPresentArm=async-submit` |
| boost on, OpenGL | nothing (arm label says `async-submit-ignored-opengl`) | |

Wired into `launch.rs` (`env_defaults` already means "only where the user hasn't set the variable").

**Game (26.2 and 26.3; stubs on older versions):**
`MacPresentProbeMixin` (wraps `acquireNextTexture`, `CommandEncoder.submit`, `GpuSurface.present` in `Minecraft.renderFrame`,
marks each frame's start) and `MacPresentThrottleMixin` (wraps `awaitSubmitCompletion` in `VulkanCommandEncoder.submit`).
`VeloMixinPlugin` applies them **only** with `-Dvelo.macPresentStats=true`, so nothing changes for anyone else. Pure
measurement: no call is delayed, skipped or reordered. `FrameWaitLog` + `FrameStats` write
`<profile>/logs/velo-present-wait.log` (previous run kept as `.prev.log`): a header (arm, OS, GPU, VSync, max FPS, every
`MVK_*` variable seen), a line every 10 s, a whole-run line every minute and `FINAL` at exit.

Line format and definitions:

```
t=+070s window frames=2410 span=10.0s fps=241.0 low1=88.5 low01=52.4 frame_ms=4.150 | wait_ms/frame acquire=0.002 submit=1.620 (throttle 0.400) present=0.050 throttle_other=0.000 total=1.672 (40% of frame) | present_calls=2410
```

* `fps` = frames / span. `low1` = FPS of the slowest 1 % of frames (1 / mean frame time of the slowest ceil(n/100) frames);
  `low01` the same with 0.1 %. Frame time = start of one `renderFrame` to the next (includes the limiter's sleep). Gaps over 5 s
  (alt-tab, loading) are dropped.
* `wait_ms/frame` = average time the render thread spent *inside* that call. `submit` includes the throttle inside it (shown in
  parentheses); `total` counts each nanosecond once. A high `submit` with a high throttle part = candidate B; high `submit`,
  low throttle = candidate A (the MoltenVK encode / `nextDrawable`); high `present` = candidate C; high `total` with a low
  share elsewhere = the wait is outside these calls (event pump).
* `present_calls` counts frames that called `present()`. It is **not** frames shown on screen.

## 7. Tester protocol (for a Mac tester on a Tester build)

1. Same Mac, same world / same server via quick play, VSync **off**, FPS limit unlimited, 26.3 with Preferred Graphics API =
   Vulkan (and, separately, the default OpenGL as a reference). Note the display (ProMotion or not, refresh rate) and the Mac model.
2. Windowed and fullscreen as separate series.
3. Alternate **A, B, A, B, A, B** (Settings > Frame timing log on; "Async frame submit" off for A, on for B), 3 minutes of the
   same scripted movement each, then quit normally (the `FINAL` line). Send all `velo-present-wait*.log` files and the game log.
4. Compare medians of `fps`, `low1`, `low01`, `total` wait and where it sits (`submit`/throttle/`present`). A change in `fps`
   with no change in `total` wait, or the wait just moving from `submit` to throttle, means no real gain.
5. Optional, with spark (async engine on macOS): `/spark profiler start --thread "Render thread" --timeout 60` in both arms, to
   compare trap names with the rival's chart and to read the Java caller above each trap.
6. Breakage checklist per arm: resize, fullscreen toggle, minimize/restore, Mission Control / Space switch, plug/unplug a display,
   an Intel Mac, Sodium on/off, Clips / Rewind start-stop (B only).

## 8. Recommendation and effort

1. **Now (done): measure first.** Ship the log + the one env-var arm in the next tester build; macOS-only, default off. ~2 days
   of tester round trips, no game risk (the mixins load only on request).
2. **Decide from the log:**
   * `submit` (non-throttle) is large -> candidate A; try D0 results; if D0 helps but misbehaves, D1 (present worker on a Mac,
     ~2-3 days, Java only, 26.2 first because that is where `ThreadedPresent` lives).
   * throttle is large -> the Mac is GPU-bound; no present change will help; look at the GPU side (Metal shader cost).
   * `present` or the event pump is large -> look at the GL/SDL side instead.
3. **Only after data:** D2 mailbox emulation (~1-1.5 weeks: device-extension enablement, present-id plumbing, the state machine
   with Linux tests, then a Mac round), then D3 only if D2 cannot get a "shown" signal. Skip: any request for more images or a
   different present mode (already maximal), MoltenVK shader/argument-buffer variables, `PRESENT_WITH_COMMAND_BUFFER`.
4. Do not announce any Mac speedup until arm B beats arm A on a real Mac in median `fps` **and** `low1`/`low01` with the same or
   lower `total` wait.

## 9. Unverified, in one list

* Which call the rival's `semaphore_timedwait_trap` came from (A vs B above).
* That `MVK_CONFIG_SYNCHRONOUS_QUEUE_SUBMITS` defaults to `1` in the exact 1.4.2 build (documented `1`; the binary was not run).
* That MoltenVK 1.4.2 source equals tag v1.4.1 for the swapchain/queue code quoted (read `main` and v1.4.1).
* `present_wait` / `display_timing` availability on a given macOS; behaviour of the OpenGL path.
* Everything about frame pacing, tearing and latency under arm B.

Sources: Minecraft 26.2/26.3 jars (`javap`), MoltenVK `MVKSwapchain.mm`, `MVKImage.mm`, `MVKQueue.mm`, `MVKDevice.mm`,
`MoltenVK_Configuration_Parameters.md` (github.com/KhronosGroup/MoltenVK), LWJGL `lwjgl-vulkan-3.4.1/3.4.3-natives-macos*.jar`
(`strings`), Apple developer forum / Qt bug QTBUG-114721 (nextDrawable parks in `semaphore_timedwait_trap`).

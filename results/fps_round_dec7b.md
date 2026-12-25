# FPS round, 7 Dec (branch fps-dec7)

RTX 3060, Linux, 1920x1080 headless, same worlds, same Java, muted. "plain" = generated landscape, "crowd" = crowded
spawn. Each cell is the mean of two runs, average FPS as **standing / flying**. "rival client" = the newest build of the
competing client on Modrinth at the time of the run. All 48 runs of the final session had about 80 % CPU idle.

## Short version

- Two small terrain changes, both on by default. As shipped, flying over open terrain gained +9 % on 1.21.11 and +5 %
  on 26.2; standing +7 % on 26.2 (only partly from these two) and nothing on 1.21.11. Crowded scenes were not
  re-measured before/after.
- Not a leap. The one large lever left is Velo's own 1.21.11 Vulkan renderer (still dev builds only).
- The 1.21.11 gap is a graphics API gap: the rival client runs Vulkan there, the Velo release runs OpenGL. With both on
  OpenGL, Velo is well ahead.

## Before / after, as shipped (each client's own default settings)

Before = merge-dec1 d73eeb90, after = this branch.

| scene | Velo before | Velo after | rival client | gap before | gap after |
|---|---|---|---|---|---|
| 1.21.11 plain (Velo OpenGL, rival Vulkan) | 792 / 1201 | 782 / 1305 | 957 / 1930 | -17 % / -38 % | -18 % / -32 % |
| 26.2 plain (both Vulkan) | 1430 / 1649 | 1537 / 1737 | 1036 / 1958 | +38 % / -16 % | +48 % / -11 % |

"After" also contains two commits from other work (cc901666 text caches, 69f2166e hand and foot effects), so not all of
the difference is this round's: 26.2 standing +7 % is more than the two changes show on their own. The per-change A/B
figures under "What changed" are the clean attribution.

Crowd scenes, after only (no same-session "before" run):

| scene | Velo | rival client | gap |
|---|---|---|---|
| 1.21.11 crowd | 411 / 1204 | 358 / 806 | +15 % / +49 % |
| 26.2 crowd | 806 / 1688 | 490 / 1176 | +64 % / +44 % |

1.21.11 with Velo's own Vulkan (dev jar): plain 981 / 1671, crowd 423 / 1602.

1 % lows (standing / flying): 1.21.11 plain Velo OpenGL 300 / 330, rival 368 / 369 (rival better). 26.2 plain Velo
441 / 464, rival 390 / 379.

## Equal video settings, after

The rival client switches three options down by itself: texture filtering off (Velo default RGSS), fast clouds (Velo:
fancy), no entity shadows (Velo: on). Here every run uses the rival's three values.

| scene | Velo | rival client | gap |
|---|---|---|---|
| 1.21.11 plain, Velo OpenGL (release) vs rival Vulkan | 804 / 1344 | 956 / 1957 | -16 % / -31 % |
| 1.21.11 plain, both Vulkan (Velo = dev jar) | 1005 / 1787 | 956 / 1957 | +5 % / -9 % |
| 26.2 plain | 1618 / 1938 | 1064 / 1962 | +52 % / -1 % |
| 1.21.11 crowd, Velo OpenGL vs rival Vulkan | 414 / 1254 | 371 / 800 | +12 % / +57 % |
| 1.21.11 crowd, both Vulkan (Velo = dev jar) | 426 / 1678 | 371 / 800 | +15 % / +110 % |
| 26.2 crowd | 827 / 1856 | 476 / 1164 | +74 % / +59 % |

## 1.21.11, both on OpenGL, equal settings

The rival client was switched to its OpenGL mode (not its default; confirmed in each log).

| scene | Velo OpenGL | rival OpenGL | gap |
|---|---|---|---|
| plain | 804 / 1344 | 630 / 770 | +28 % / +75 % |
| crowd | 414 / 1254 | 312 / 582 | +33 % / +115 % |

## What changed

### 1. Terrain shader skips unused texture reads (on)

With Texture Filtering = RGSS (the default) the vanilla and Sodium terrain shaders take four supersamples and one
nearest sample per pixel, then blend with a factor that is exactly 0 or exactly 1 for most pixels. Two early returns
skip the unused side. With Texture Filtering off it does nothing, which is why the equal-settings tables don't include
its gain.

Jar before the change against jar after it, two runs each:

- 26.2 terrain GPU time: standing 387/386 -> 338/337 us, flying 408/409 -> 357/357 us (-13 %). FPS flying
  1587/1590 -> 1763/1736.
- 1.21.11 FPS flying 1233/1175 -> 1276/1271; standing unchanged (CPU bound).
- Screenshots: no difference beyond what two identical runs show.

Switch: `-Dvelo.noRgssBranch=true` (or `-Dvelo.turboOff=true`). The shader text is edited only if the expected lines
are present exactly once, otherwise it is left alone.

### 2. Nearest terrain planes first (on, small)

Each section's quads per face direction are stored nearest plane first, so the depth test rejects more covered pixels.

- 26.2 terrain GPU time, three runs each: standing 337/337/337 -> 333/333/334 us, flying 362/361/363 -> 353/352/351 us
  (about -3 %).
- **No measurable FPS change** on either version (inside run noise). 1.21.11 has no per-pass GPU timer, so there is no
  proof of a gain there at all.
- The A/B was separate runs, not the in-run toggle: the order is fixed when a chunk is meshed.
- Sort cost on the meshing thread: about 2 / 4 / 16 us per face list of 100 / 500 / 2000 quads (micro benchmark).
- Screenshots: 1.21.11 max 1 level; 26.2 eleven pixels at one screen edge differ by up to 5 levels.

Switch: `-Dvelo.noQuadOrder=true` (or `-Dvelo.turboOff=true`). Skips translucent geometry and any vertex format other
than Sodium's compact one; any exception turns it off for the session.

## Master switch

Both changes also read the Turbo master switch while the game runs. Flipping it takes effect for chunks meshed
afterwards (plane order) and at the next shader or resource reload (shader skip), so the in-run A/B tool cannot
measure either of them.

## Coverage

| version | shader skip | plane order |
|---|---|---|
| 1.21.11 | run, hooks confirmed in the live classes | run, hook confirmed |
| 26.2 | run, hooks confirmed | run, hook confirmed |
| 26.1 | compiles, targets checked, not run | compiles, targets checked, not run |
| 26.3 | Sodium terrain only (vanilla moved the function into an include file); not run | compiles, targets checked, not run |
| 1.21.1 - 1.21.10 | not applied (compiles) | not applied (compiles) |

Not tested: AMD, Intel, Windows, other resource packs, shader mods.

Sodium is PolyForm Shield licensed: none of its files are shipped, both features hook it at load time.

## Looked at, not built

None of these were measured as builds; they were ranked out.

- Skipping redundant framebuffer binds on OpenGL: the cost in the profile looks like deferred driver work that would
  move to the next call.
- Occlusion culling from earlier-frame depth: ranked out here, built in the follow-up below.
- Indirect draws and a persistent upload ring: expected gain small on this GPU.
- Held item meshes on the GPU for 1.21.11, and skipping back-facing item quads: a few percent of CPU at best.
- The crowded-spawn CPU list: Velo already leads those scenes by 12 % or more.

## Open decisions

1. Ship Velo's own Vulkan on 1.21.11? Over release OpenGL, as shipped: plain +25 % / +28 %, crowd +3 % / +33 %.
2. Default settings: RGSS, fancy clouds and entity shadows cost FPS next to a client that turns them off (26.2 plain
   flying 1737 as shipped, 1938 with the three off).
3. The Auto preset on a fresh profile raises clouds from fast to fancy.

Afterwards: quad order set to off by default (no measurable FPS gain); `-Dvelo.quadOrder=true` turns it on. This replaces `-Dvelo.noQuadOrder`.

## Follow-up: hidden section culling (26.2 with Sodium, on)

Opaque terrain depth is reduced to near/far tiles, read back without waiting and tested on a worker thread.
Sections that were covered from (nearly) the same eye position are left out. Off: `-Dvelo.noOcclusion`, the Turbo
master switch, shaders and shader packs, a second terrain camera, Distant Horizons, VulkanMod.

RTX 3060, 1920x1080 headless, Vulkan.

| Scene | Off | On |
|---|---|---|
| Crowd, flying, in-run A/B (frame ms, two runs) | 0.553 / 0.579 | 0.492 / 0.507 |
| Crowd, standing, in-run A/B | 1.307 / 1.277 | 1.274 / 1.229 |
| Plain, flying, in-run A/B | 0.551 / 0.571 | 0.490 / 0.512 |
| Plain, standing, in-run A/B | 0.654 / 0.661 | 0.627 / 0.647 |
| Plain, terrain GPU time flying (us, two runs each) | 359 / 359 | 298 / 296 |
| Plain, flying FPS, as shipped | 1789 / 1740 | 1914 / 1914 |

Against the rival client, 26.2 plain. As shipped, flying: 1914 to its 1958. Equal settings, flying: 2104 to its 1944
to 1962 (two of its versions); standing: 1674 to its 1094 (newer version). The rival figures come from earlier runs the
same day, not from the same batch.

Checks: still picture on/off differs only in the clouds; a 460 degree per second turn showed no holes; a jump to the
Nether and back ran clean; OpenGL hid the same share. An audit that re-tests every left-out section against the next
picture, without the safety margins, missed 5 of 1,293,784 (turning) and 1 of 1,279,603 (flying). Those were not
traced, so a one-picture pop is possible. The audit uses the same test code as the decision itself.

Not covered: 26.3, 26.1, 1.21.x, Velo's own Vulkan renderer, AMD, Intel, Windows. A Sodium update that moves the
hooked methods turns the feature off without a message.

## Real release install walk (26.2 plain)

v1.6.2 with its jar, mods and JVM flags in a fresh folder, 1920x1080. The starting options file had a `version:` line,
so it counted as an existing profile and ran render distance 16; a real new install starts at 12. "Current build" is
43c0eee0, from before the new default look and Vulkan on the first start. FPS average / 1 % / 0.1 % low, single runs.
* = other load on the machine during that phase.

| step | standing | flying |
|---|---|---|
| 1.6.2, first start (OpenGL) | 604 / 247 / 154 | 1187 / 339 / 190 |
| 1.6.2, second start (Vulkan) | 907 / 360 / 243 | 1613 / 319 / 157 * |
| current build, second start, ZGC | 1537 / 471 / 346 | 1520 / 111 / 39 * |
| current build, second start, G1 | 1574 / 462 / 213 | 2003 / 428 / 195 * |

Causes found: the first session ran OpenGL, and 1.6.2 raised the video settings of fresh installs (both addressed on
merge-dec1). Open suspect: ZGC. Its flying lows were far below G1 at about the same machine load, but that is one pair
of runs. No crowd walk, no rival fresh-install numbers, so a clear lead in average and 1 % lows is not shown.

## Other versions

- Terrain shader skip: now also vanilla terrain on 26.3 (run without Sodium). 1.21.1 to 1.21.10 have no RGSS filtering.
- Hidden section culling: 26.2 only. 26.3 draws terrain and entities in one render pass, and using entity depth as
  cover would hide sections wrongly. 26.1 and 1.21.x need another depth format and depth direction. Open.


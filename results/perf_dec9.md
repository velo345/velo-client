# Performance push, 2026-12-09

Brief: measured review of the biggest costs, then optimise them hard (all versions, Vulkan and OpenGL), lows and
stutter first, in-game RAM too, LuckySMP-like spawns in focus. At the end compare against the clients on the website
(Lunar, Fast Client, NoRisk). Nothing is pushed or released.

## What players actually run (anonymous perf reports, 433 installs, 1029 reports)

| version / API | installs | median FPS |
|---|---|---|
| 1.21.11 OpenGL | 199 | 134 |
| 26.2 OpenGL | 83 | 150 |
| 26.3 OpenGL | 80 | 160 |
| 26.2 Vulkan | 32 | 638 |
| 26.3 Vulkan | 26 | 450 |
| 1.21.1 OpenGL | 15 | 377 |
| 1.21.11 Vulkan | 14 | 136 |
| 1.21.10 OpenGL | 10 | 354 |
| 26.1 OpenGL | 9 | 184 |

- 88 % Windows. GPUs: 44 % dedicated, 30 % integrated, 24 % unrecognised names. 25 % have 4 cores or fewer, 27 % 8 GB
  RAM or less. Median render distance 12, median 127 loaded mods.
- Median FPS: dedicated 264 (a quarter below 126), integrated 81 (a quarter below 56).
- Medians are uncontrolled (different PCs, servers, settings): they rank where players are, they are not an A/B.
- The Vulkan defaults for 26.2/26.3/1.21.11 (0ee88b6e, 80fa6003) are in merge-dec1 but not released yet.
- Released builds send no 1 % lows and no cost breakdown yet, so the review below comes from local rigs.

## Review (measured on this PC)

Rig: `~/.cache/velo-bench/dec9` (spawn replica: 60 players, 120 mobs, 70 holograms, 225 block displays, particles),
1920x1080, RD16, RTX 3060, Linux. Run-to-run noise is about ±8 % on averages and lows.

Baseline (HEAD before tonight):

| setup | standing avg / 1% / 0.1% | flying avg / 1% / 0.1% |
|---|---|---|
| 26.2 Vulkan | 775 / 241 / 105 | 1901 / 335 / 143 |
| 26.2 OpenGL | 464 / 184 / 93 | 1249 / 246 / 116 |
| 1.21.11 Vulkan | 662 / 223 / 106 | 1883 / 326 / 147 |
| 1.21.11 OpenGL | 482 / 173 / 90 | 1326 / 232 / 114 |

Render thread while standing (26.2 Vulkan): entities ~41 % (submit 12, state extraction 12, GPU path 11,
visibility 6), text 13 %, block displays 9 %, particles 7 %, items 7 %, HUD 4 %. GPU at ~50 %: CPU-bound.

Allocation (26.2 Vulkan): 508 MB/s, 93 % on the render thread. Biggest sources: render states made new every frame,
pose copies, mixin callback objects (our glyph hook: one per letter), Fabric's per-draw mesh copy.

## Changes

| change | versions | result | commit | default |
|---|---|---|---|---|
| Pose copies recycled; glyph hook no longer makes a CallbackInfo per letter | 1.21.10+ (glyphs 26.x) | allocation 508 -> 363 MB/s, picture identical | 741f7cd1 | on |
| Display render states reused; cached block mesh frozen once; multi-core prep hook allocation-free | 26.1+ | 363 -> 310 MB/s, picture identical | c33048a7 | on |

Three alternating pairs, 26.2 Vulkan, first two fixes against baseline (standing): avg 823 -> 850, 1% 246 -> 261,
0.1% 115 -> 121. Inside the noise: less garbage alone barely moves the lows, because G1 just collects less often with
longer pauses (17 -> 14 collections per 25 s of play, same ~126 ms of total pause).

### Garbage collector (26.2 Vulkan, same jar, standing, two runs each)

| collector | avg | 1% low | 0.1% low | worst frame | game RSS |
|---|---|---|---|---|---|
| G1 (current for most PCs) | 823 / 835 | 252 / 268 | 101 / 127 | 26 / 10 ms | 2.3-2.7 GB |
| ZGC | 882 / 891 | 321 / 342 | 229 / 258 | 6.5 / 4.8 ms | 4.3 GB |
| Shenandoah generational | 796 / 835 | 301 / 309 | 221 / 223 | 5.3 / 6.0 ms | 4.3 GB |

ZGC doubles the 0.1% lows for ~1.8 GB more RAM. The launcher already picks it on 15 GB+ PCs with free memory.
Next: can ZGC run with a smaller heap, so 12-16 GB PCs get it too?

ZGC does not need 4.3 GB: with `SoftMaxHeapSize=1280m` it ran at 2.76 GB (G1: 2.32 GB) and kept the gain
(avg 842 vs 812, 1% 310 vs 255, 0.1% 228 vs 86, worst frame 5.9 ms). Limited to 4 CPU threads it still won
(0.1% 114/159 vs 79/92, avg +7 %, RSS +0.39 GB). Launcher change: soft target 1.28 GB plus 6 MB per mod, and ZGC from
12 GB PCs with 4+ threads and enough free memory (before: 15 GB+).

### Low memory mode (new, per profile, off by default)

Steady RAM while playing: 2.54 GB today, 1.91 GB with a tight G1 heap that is handed back (-0.6 GB), average 886 ->
818 FPS, 1% low 283 -> 207. Render distance 8 adds nothing on top. The panel says what it costs.

A custom collector is not realistic: collectors live inside the JVM (C++), we would have to ship and maintain our own
Java builds, and ZGC/Shenandoah already pause under 1 ms.

## LuckySMP /spawn (real server, owner's Tester profile, 2560x1440, Vulkan, Essential installed)

521 entities (279 block displays, 165 text displays, 52 players). Windows after the benchmark's own screenshots
(those cause 450 ms freezes that are not the game):

| build | avg | 1% low | 0.1% low |
|---|---|---|---|
| before tonight | 644 | 189 | 99 |
| allocation fixes | 724 (+12 %) | 214 | 117 |

Render thread there: CPU entity models 13 % ("GPU entities off: mod essential renders entities itself"), text 17 %,
queue sort/upload 10 %, entity submit 10 %, items 10 %. GPU 40-55 %: CPU-bound.

## GPU entities were off for half of all players

Mod lists of 399 installs: 49 % have a mod that switched Velo's GPU entity path off (Iris 28 %, Entity Texture
Features 20 %, Entity Model Features 18 %, Essential 15 %, 3D Skin Layers 15 %, Not Enough Animations 13 %).

| fix | measured (spawn scene) | commit |
|---|---|---|
| Essential: only its per-part emote transform needs the normal path (checked per part) | 26.2 VK standing 496/503 -> 717/740 (+46 %), 1% 182/193 -> 241/240; 1.21.11 GL 309/315 -> 371/357 | f9536d8d, 2cc568fb |
| Iris installed, no shader pack | no change: it was already on (checked on GL, the old build runs it too) - Iris never blocked it | 2cc568fb |

| 3D Skin Layers (per-part mesh asked, as with Essential), Not Enough Animations (poses only) | 26.2 VK with Essential + both: standing 500/502 -> 697/700 (+39 %) | 7198032e |
| 1.21.11, same fixes (and BBE's harmless mixins allowed) | GL plain 482 -> 524, with Essential 309/315 -> 393 | 7198032e |

Safety fix on the way: Velo's "an unknown mod's mixin is on this class, stay on the normal path" checks never fired
(`ClassInfo.getAppliedMixins()` is empty outside Mixin's debug mode). Six features used it. They now read the real
list (`util/MixinTargets`), with accessor-only mixins ignored and the harmless ones listed. Not in any release yet.
Pre-existing, left for later: multi-core entity prep (experimental) refuses because Velo's own Distant Detail mixin
is not on its approved list.

On 1.21.11 Essential still forces OpenGL (it draws its UI with raw GL and would crash on Vulkan).

## Found on the way: new 26.2 profiles get a mod pair that does not start

Sodium 0.9.4 (released 2026-12-08) declares BetterBlockEntities <=1.3.9 broken; 1.3.9 is the newest for 26.2. The
installer only checked what mods require, never what they break, so new 26.2 profiles (and "update all") get both and
Fabric refuses to start. The owner's Tester LuckySMP profile is in that state (left as it was). Fixed in the Rust
launcher. Released 1.6.2 (Java) has the same installer gap; its Doctor does check "breaks" and offers a fix before
Play. Needs a release (owner's call) to fix for players.

## Tried and dropped

- Reusing the uniform matrices in the GPU item draw: the uniform writer may compare against objects it was handed
  before, so mutating them risks wrong transforms; ~1 % to gain.

## Client comparison, 2026-12-09 (26.2 Vulkan, headless nested KWin, same bench world + options + probe)

Scene: bench world (120 NoAI armoured mobs, flame/cloud particles; 15 s standing, 15 s flying), RD16 / sim 12, 1920x1080, no vsync, 3 GB heap, idle machine (load 2-4).
Velo = 1.6.3.8-dev jar + the performance set the launcher ships, launcher JVM flags. Fast Client = its own 26.2 mods (Sodium, Lithium, Iris, FerriteCore, Krypton, HUD mod) and its own JVM flags / Java 25. 3 interleaved runs each.

| client | standing avg | st 1% / 0.1% | flying avg | fl 1% / 0.1% | JVM->world | game RSS | GC pauses/run |
|---|---|---|---|---|---|---|---|
| Velo (mean of 3) | **854** | **267 / 120** | **1870** | **394 / 175** | 17.9 s | 2229 MB | 64 |
| Fast Client (mean of 3) | 319 | 131 / 76 | 684 | 170 / 109 | 19.0 s | 2068 MB | 104 |

Velo: about 2.7x average FPS, about 2x on 1% / 0.1% lows, same game RAM class, ~1 s faster to world. No frame over 25 ms on either side.
Not rerun today: Lunar (isolated Lunar home was deleted; Dec 1 numbers stand: Velo 999 vs Lunar 881 standing, 1588 vs 1279 flying) and NoRisk (harness gone, needs a launcher-driven run). Website percentages NOT changed; update at release.

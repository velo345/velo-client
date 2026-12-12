# What uncached rendering costs at LuckySMP /spawn (26.2, live JFR, 2026-12-12 13:35)

Build: current main + LOD + name tag meshes + static displays. Window 959 FPS (about 1.04 ms per frame), 25k render-thread samples. 815 FPS over the whole run.

## Where the render thread goes (inclusive, % of samples)

| Bucket | % | What it is |
|---|---|---|
| `GameRenderer.extract` | 31.0 | everything vanilla copies out of the world each frame |
| - `extractVisibleEntities` | 18.6 | visibility test (8.6) + entity extract (9.8) |
| `prepareFrame` (feature prepare) | 23.7 | turns submits into vertex data |
| - model groups | 6.9 | |
| - item groups | 3.3 | |
| - name tags | 3.8 | |
| - text | 2.5 | |
| `submitFeatures` / `submitEntities` | 19.0 / 16.8 | entities write their submits |
| - `LivingEntityRenderer.submit` | 11.3 | Essential cosmetic geometry 1.9 |
| Main pass execute | 15.1 | the only part that touches the GPU |

Everything outside the main pass is per-entity CPU work done again every frame: extract, visibility, submit, prepare is about 60% of the thread. The GPU pass is 15%. So you were right: the cost is what is rebuilt every frame without caching, not drawing.

## Flat self-time (no single hot method)

- `HashMap.getNode` 3.5%: texture lookups for text/model render types 0.7, Vulkan descriptor push 0.5, GPU text lookup 0.5.
- `ConcurrentHashMap.get` 3.1%: almost all `VeloUserRegistry` (cape/aura/wings/wear per player per frame, each building a fresh 32-char key). Fixed in `62c70a2e` (key cached per UUID).
- `MemoryStack.stackPush` 1.5%: LWJGL stack per descriptor push in the Vulkan backend.
- `Entity.isVehicle` 1.1%, `StaticDisplays.inFrustum` 1.0%: per frozen display per frame.

## Proposals, biggest first (none implemented yet; need your go)

1. **Entity submit replay (the big one, est. 15-25%)**: the static display trick for ordinary entities. A mob or player that has not moved, animated or changed equipment for N frames gets its recorded model/item/name submits replayed (pose rebuilt from the camera) instead of extract + submit + prepare. NPCs and idle players at spawn are most of the crowd. Risk: animation state (idle breathing, held item swing) needs a conservative "unchanged" test.
2. **Temporal LOD (est. 8-12%)**: entities beyond about 24 blocks run extract+submit every 2nd/3rd frame and reuse the previous frame's draw with the new camera offset. Motion at that distance is sub-pixel. Pure CPU saving, no visual change at spawn range.
3. **Cosmetic layers as one cached mesh (est. 3-5%)**: armor/aura/wings/cape submits per player are 12.7+12.5+8.4+7.5 us of the entity submit. Cache their resolved state per player for about 0.5 s (equipment/cosmetic ids rarely change).
4. **Third-party mods (allowed per your note)**: Essential cosmetic geometry (about 32 us) and name tag icon (`Font.width` memo, about 11 us); EntityCulling `prefetchBlockEntityData`; betterblockentities poll wrapper. Cached per player the same way as 3.
5. **Descriptor/texture micro-adjustments (est. 2-3%)**: cache `RenderSetup.prepareTextures` results per render type per frame; avoid `MemoryStack` push per descriptor by reusing one stack frame per pass.
6. **Visibility micro-adjustments (est. 1-2%)**: skip `isVehicle/isPassenger` checks for frozen displays via a dirty flag set when passengers change.

## Status of the proposals (updated 2026-12-12 evening)

| # | Idea | Status |
|---|---|---|
| 1 | Entity submit replay | handed to an agent (own worktree), result pending |
| 2 | Temporal LOD | built (`TemporalLod`), A/B on the spawn replica: 1535/1526 FPS on vs 1495/1532 off = no measurable gain, so it is opt-in (`-Dvelo.temporalLod=true`) |
| 3 | Cosmetic lookups cached per player | done: resolved registry entry cached 0.5 s, hide check no longer builds a UUID string (not measured separately) |
| 4 | Third-party memos | skipped: voice chat name tag icon + Essential cosmetics together are <1% of the render thread, not worth the mixin risk |
| 5 | Descriptor/texture micro-opts | `RenderSetup.prepareTextures` memo per ms window done (smoke-tested on 26.2 and 26.3, gain not isolated); `MemoryStack` push reduction not done |
| 6 | Visibility micro-opts | skipped: `isVehicle`/`isPassenger` cost is the cache miss on the entity object, a dirty flag still has to read other entity fields, so no gain expected |

## Port status

- 26.3: GPU text meshes, name tags (through text), item display model reuse, kept text lines, static displays (text pixel-verified; block display freezing not verifiable in the bench world because terrain hides the spawn build).
- 1.21.11: handed to an agent (bench driver first: `SpawnBench` only existed for 26.2+).

## Bench lessons

- `pkill -f kwin_wayland` kills the owner's session KWin too: never. Kill only your own PIDs.
- A run needs about 90 s: the screenshot is taken at game tick 300 and the world takes ~30 s to load.
- Resource pack format of the bench packs: 1.21.11 = 75, 26.2 = 88 (`min_format`/`max_format`).

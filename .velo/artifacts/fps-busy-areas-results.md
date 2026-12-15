# Busy-area FPS results (2026-12-15)

## LuckySMP /spawn, 26.2 Vulkan, one run, same spot

| Build | Avg FPS | 1% low | 0.1% low |
|---|---|---|---|
| Before (comb4) | 758 | 181 | 86 |
| After (d15-lucky) | **1176** | **200** | 77 |

Same scene in both runs: 46 vs 45 players, same displays. No Velo errors in the log.

## What changed (branch velo/1148ba63, nothing released)

1. **HUD canvas is on again, with the flicker fixed.** Elements drawn outside the canvas (items, PiP, text targets) are now recorded and replayed every frame. Checked over 85 frames, on vs off: the images match.
2. **Garbage**: the render-thread hooks no longer allocate on every call. Block display capture, entity visibility and the text display line record use Redirects instead of boxing WrapOperations or callback objects. Display culling tests the frustum planes directly, with no new box per display. Player cape lookups are cached for 250 ms.
3. **Cheaper entity visibility**: entities that are certainly off screen (players, items, orbs, vanilla mobs) get "not visible" before vanilla's culling chain and the mod hooks run (about 75% of checks). Now on 1.21.11, 26.1, 26.2, 26.3 and 26.4.
4. **GPU text**: the per-draw matrix copy stays. Vanilla keeps a reference to the last transform to skip duplicates, so a reused matrix would draw labels in the wrong place.
5. **Parallel extraction**: tested on the local spawn copy (26.2): 1878 FPS on vs 1898 off. Its own timer measured about 1000 ns per entity in parallel vs about 450 ns on one thread, so it kept falling back to one thread. Only about 14 entities per job: too little work to split. It stays off by default. The LuckySMP run couldn't test it because the saved profile setting overrides the flag.

## Checks
- Build: all 8 versions (1.21.1, 1.21.4, 1.21.10, 1.21.11, 26.1, 26.2, 26.3, 26.4).
- Local spawn copy (26.2 and 1.21.11): runs cleanly with no injection errors; text displays are still frozen correctly.
- The local copy shows no FPS difference (1880 / 1865 on 26.2, 1704 / 1693 on 1.21.11). The gain only shows on the real server, where every entity check runs the long mod chain.
- 26.1: compile-checked only, and its frustum fields match 26.2. The bench rig has no 26.1 instance.

## Remaining render-thread garbage (not Velo)
Essential `PlayerPose` ~7.7%, vanilla `submitText` matrices ~4.5%.

## 500-mob test (local, 26.2, 2026-12-15)
Scene: 500 vanilla mobs (zombie, skeleton, villager, cow, pig, sheep, creeper, armor stand, chicken, iron golem) in a ring 4–28 blocks around the camera, frozen in place (NoAI, NoGravity).

| Run | Avg FPS | 1% low |
|---|---|---|
| Mobs, check on | 1525 | 389 |
| Mobs, check off | 1536 | 397 |
| Spawn scene + mobs, on | 1351 | 362 |
| Spawn scene + mobs, off | 1361 | 355 |
| Mobs, after the fix | 1536 | 377 |

Profiling showed the off-screen check itself was too expensive: **13% of the render thread**, more than the vanilla check it replaces (5.2%). Two causes:
- the leash lookup through the interface ran for every entity (9.3%);
- it ran before Velo's existing reuse cache, so frames where the camera stands still did extra work.

The fix: the leash type is stored per class (mobs use a direct class call), the leash is read only when the entity is off screen, and the check now runs only where vanilla's check would run. **Cost after the fix: 1.3%**, and vanilla's `shouldRender` drops to 1.7%.

FPS stays the same locally: there the cost is drawing the visible mobs (model posing, GPU mesh), not the visibility check.

**Bug found along the way:** Anti Crasher ran on the built-in server's connection too (singleplayer and LAN hosting), on a second thread with the same counters. That threw a `ConcurrentModificationException` and kicked the player out of their own world. It can also drop the player's own packets. Fixed: only the client's own packets are checked, and the counters are synchronized. All 8 versions build.

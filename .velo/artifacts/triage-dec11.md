# Bug triage, 11 Dec

Sources: YouTrack VELO (open: New / Needs Info; BUG project is empty), 14 server reports with status "new".
Branch `velo/0d2f0ca4` (on top of `velo/66b407ee`). Nothing released, nothing deployed.

## Sync was broken (most important)
Since the BUG switch on 10 Dec, **no new crash cause reached YouTrack**. BUG requires `Platform`, and crash
issues never sent it ("Platform is required", retried every import, 3 crash causes + 1 bug stuck).
- Stopgap (live now, reversible): BUG `Platform` is optional (shows "Unknown").
- Code fix committed: crash issues send Platform from the newest report (`037027d2`). Needs a server deploy.
  Not deployed: the branch also holds the undeployed Addons security changes.
- Still noisy: the server pulls deleted issues VELO-207/235/290/294 every 5 min (404). Harmless.

## Fixed (State Testing)
| Issue | What | Commit |
|---|---|---|
| VELO-232 | 1.21.6-1.21.11: an empty GUI preview (PiP) asked for a negative texture -> "OpenGL error 1281". The 26.x guard now covers 1.21.x too | `6a37eb96` |
| VELO-304 | Doctor did not explain a mod jar that vanished while Knot added it to the class path (kangetsulyrics). Now named + explained | `62c0c31c` |
| report 9539 | Doctor blames StableFPS for its own window-thread mouse crash (merged mixin methods `md<hash>$modid$`) | `a83a3ed7` |
| VELO-185 | Already fixed on 1 Dec (pause menu drops pack picture glyphs, no vanilla title), state was never moved | e77e6204 |
| VELO-125 | Already fixed in 1.5.0 (aura Density works in game) | 0e31929c |

Tests: velo-doctor all pass (2 new tests). `compileClientJava` OK on 1.21.4 / 1.21.10 / 1.21.11 and the mixin
target checked with javap. Server tests: 145/146, the one failure (ReportTagsTest VELO vs BUG) was already failing.
No game run. The guard only skips an empty element.

## Won't fix (with reason)
| Issue / report | Why |
|---|---|
| VELO-305 | Inside VulkanMod 0.6.8 (newest for 1.21.11). Velo 1.6.3 no longer uses VulkanMod there |
| VELO-233 | AMD OpenGL driver could not create a GPU fence (Sodium). Driver problem |
| report 5c4f (Xaero) | GL error inside Xaero's World Map texture copy, Intel UHD 620 with an old driver |
| report 9539 | StableFPS bug (polls window events before Minecraft has a mouse). Doctor now names it |
| VELO-295/296 | Your own lag spike tests: 0 spikes, 1000-1500 FPS |
| report 4bf5 | Your own: NVIDIA driver segfault in a Vulkan descriptor push (GUI). No Velo frame, can't reproduce |
| VELO-234, reports 309b/c584/cfd0 | Test or empty reports |

## Needs info (questions sent)
VELO-33 (launcher 1.4.0, world lock: still happening?), VELO-180 (closed after 2 weeks without an answer),
VELO-188 (Tino: recheck in the Rust launcher), VELO-194 (Tino: still on 1.6.3?). VELO-254/268 were already asked on 10 Dec.

## Not touched
IDEA suggestions (not implemented, as you said).

## Posted (11 Dec, 07:4x)
- YouTrack: comments + states on 232, 304, 305, 233 (`@player` → reaches the reporter), 185/188/194 (Tino), 125 (Discord thread),
  33 / 180 (`@player`); 295, 296, 234 closed without a comment.
- Server: 4bf5, 9539, cfd0, 309b, c584, 5c4f set to wontfix (staff notes); Tenvain got a message about the Xaero crash.
- To do for you: deploy the server fix `037027d2` together with the Addons work. Keep BUG `Platform` optional: bug reports
  without an OS line still send none.
- The 3 stuck crash causes + `cfd0` only retry on a server start (import runs at startup; new reports are created live).
  A `velo-server` restart brings them in. I did not restart it.
- Open question VELO-304: the old Java launcher's Doctor had just run "Update 観月 Lyrics" on that profile. A race
  between a Doctor update and the game start was not ruled out (the Rust launcher is what ships now).

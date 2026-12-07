# Particle / entity hot paths - 2026-12-07

Scene (`devtools/ParticleBench`, `-Dvelo.benchParticles=1`): the 60-player crowd of the GPU-entities bench (`-Dvelo.benchCrowd=60 -Dvelo.benchCrowdPlain=true`),
120 NoAI mobs, plus a seeded particle storm around it: campfire smoke, flames, end rods, enchant glyphs, redstone dust, firework sparks, clouds, crits,
villager sparkles, an explosion emitter and a 240-spark firework burst every second. Steady state 9.3-9.4k live particles (below the 16384 group cap),
verified by the "Velo particle bench: N particles" log line. 1920x1080, RD16, G1 3 GB, headless nested KWin, audio off, RTX 3060, 12 threads.
Rig: `~/.cache/velo-bench/particles-dec7` (`multi.sh`, `abn.sh`, `combo.sh`, `tools/Prof.java`). Machine was shared with two other agents (load 3-7), so
every number is an **in-run A/B** (`-Dvelo.perfAB=names`: optimisation on in even seconds, off in odd ones, first 100 ms after a switch skipped).
Mods: 26.3 = Particle Core + BadOptimizations + Gnetum + ImmediatelyFast + Ixeris + C2ME + Alternate Current (the owner's Main profile minus Sodium), **no Sodium** (his Sodium is disabled);
26.2 = Sodium 0.9.2 + Particle Core + the Lunar-like set; 1.21.11 = OpenGL + Sodium 0.8.14 + Particle Core.

## Where the time went (render thread, JFR, 26.3, standing)
Particles were 22% of the render thread (9.4k particles, 210 FPS):
- Particle Core's `cullParticles` wrapper around the frustum call: 10.4% inclusive. Only ~2.5% of that is the frustum test; the rest is MixinExtras
  `Operation` machinery (boxed Object[4] + 3 Doubles + hidden `call` class + bridge) - its default culling setting ("aggressive") only passes the call on.
  This is the `cullParticles` hotspot named in the task: a pass-through wrapper, not culling logic.
- Vertex building `QuadParticleRenderState.buildLayer`: 6.5% (vanilla builder: 4 x new Vector3f + 4 full quaternion rotations + 4 x 4 builder calls per quad).
- `SingleQuadParticle.extract`: 5.1%.
26.2 with Sodium: particle extract 25% (Particle Core wrapper 6.2%, Velo section cull 7.6% in JFR, Velo's Sodium direct write 8.1%).

The other two named hotspots are **not** hot on Velo's render thread: `HashMap.getNode` 1.1% total before / 0.65% after (Velo's layer-cache mixin already
removes the per-particle `Layer` hash lookup; the rest are per-player `getPlayerInfo`/model lookups, 0.04%) and `PalettedContainer.get` 0.4% / 0.1%
(biome sampling, block-entity ticks, light; particle collision runs on Particle Core's worker threads, not the render thread). Nothing there reaches the
3% bar, so nothing was changed for them. Entity extract/submit is the GPU-entities / name-tag work of the other rounds.

## Changes (all with kill switch + PerfAB name)
1. **Particle Core pass-through bypass** (`TurboParticleCullFastMixin` + `ParticleCoreBridge`, 26.1-26.3, only loaded when `particle_core` is present).
   A wrapper outside the mod's own asks the frustum directly (plus the mod's one other rule, blacklisted particles stay visible) while the mod's culling
   setting is "aggressive". Reflection-only access, once-per-frame config read, and it backs off to the mod's wrapper if any mod other than Particle Core/Velo
   hooks the group, the mod's setting changes, or anything throws. `-Dvelo.noParticleCoreBypass=true`, A/B name `pcore`.
   Live check `-Dvelo.particleCullVerify=true`: 124M (26.2) and 114M (26.3) real particles, 0 different answers than the mod's own chain.
2. **Bulk particle quad write on the vanilla builder** (`TurboParticleBulkMixin`, 26.2+, i.e. without Sodium): 4 vertices reserved at once, written in the builder's
   own layout; corners from `util/ParticleQuadMath` (rotation built once per quad). `-Dvelo.noParticleBulk=true`, A/B `pbulk`.
   Live check `-Dvelo.particleBulkVerify=true`: 200,000 real quads drawn through vanilla into a scratch builder and compared byte for byte: 0 mismatches.
3. **One rotation per quad in the Sodium particle writer** (`TurboSodiumParticleWriteMixin`, 26.2+, 1.21.11): same `ParticleQuadMath`. Bit-identical to JOML
   (2M random quaternions in a scratch test; live `-Dvelo.particleQuadVerify=true`: 85M quads, 0 corner mismatches). `-Dvelo.noParticleQuadMath=true`, A/B `pmath`.
4. **Removed** `TurboParticleReuseMixin` from the mixin config: its WrapOperation on `new Quaternionf()` costs more than the allocation (3 interleaved runs with / without
   the mixin via `-Dvelo.dropMixins=`: 290 vs 299 FPS standing). `TurboParticleLayerCacheMixin` stays (without it 281 vs 290).
5. Dev tooling: `ParticleBench`, `PerfAB.setManual`, `-Dvelo.dropMixins=Name,Name` (mixin plugin), `-Dvelo.perfAB=sectioncull`.

## A/B results (standing phase, in-run on/off, per-run deltas in brackets)
| version / mods | optimisations | avg FPS on / off | 1% low | 0.1% low | ms/frame |
|---|---|---|---|---|---|
| 26.3 Vulkan, Particle Core, no Sodium (5 runs) | pcore + pbulk | 256 / 237 (+8.1%) [+15 +5 +1 +12 +7] | 85 / 88 (-4%, noisy) | 49 / 60 (noisy) | 4.08 / 4.35 (-6.4%) |
| 26.2 Vulkan, Sodium + Particle Core (3 runs) | pcore + pmath | 372 / 352 (+5.6%) [+1 +14 +3] | 131 / 122 (+7%) | 104 / 76 (+36%) | 2.69 / 2.85 (-5.7%) |
| 1.21.11 GL, Sodium 0.8 + Particle Core (2 runs) | pmath | 260 / 252 (+3.4%) [+4 +3] | 127 / 89 (+43%) | 66 / 60 | 3.83 / 3.97 (-3.4%) |
| 26.3 crowd only, no particle storm (1 run) | pcore + pbulk | 441 / 422 (+4.5%) | 191 / 163 | 92 / 91 | 2.27 / 2.37 |
| 26.2 Sodium section cull (existing) | sectioncull | 388 / 398 (-2.3%) | - | - | neutral in this open scene (no occluders) |
- Single clean runs of each piece earlier: pcore alone +9.5% (275/251), pbulk alone +9.4% (290/265).
- In-run resolution is about +-7%: the sign was positive in 9 of 10 runs for avg and ms/frame; **1% / 0.1% lows are noise-level here** (tick frames and GC pauses, not
  particle cost) and are not claimed. The expected total from JFR is -6..-10% of render-thread time in the storm scene.
- 26.1, 1.21.10, 1.21.4, 1.21.1: `compileClientJava` OK; 1.21.11/26.1 particle cull bypass not ported (1.21.11's Particle Core hook is not an Operation wrapper;
  no boxing overhead there). 26.1 runtime not run (the bulk mixin is 26.2+, the bypass mixin is 26.1+ and untested there).

## Not verified / open
- No screenshot diff: `/tick freeze` in the bench world hid the crowd and particles, so the pixel check was replaced by the byte-level live checks above
  (stronger: they compare against vanilla's own output for every particle). The bench still has the `-Dvelo.benchParticlesShot` hook for later.
- Windows / weaker hardware, Iris/shader packs with these particle paths, Particle Core versions other than 0.3.2/0.3.3 (bypass backs off on any mismatch).
- Remaining particle cost after the changes (26.3): `ArrayDeque` iteration 4.4%, extract 6%, bulk write 5% - vanilla per-particle work. Capping particle counts was not
  done (owner opt-in only).
- `./build-and-deploy.sh` not run: the working tree holds other agents' uncommitted text/font/mac changes.

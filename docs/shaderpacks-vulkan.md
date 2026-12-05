# Shader packs on Vulkan - design

Status: experimental, dev builds only, 26.2 only. This document is the plan and the honest coverage record.

## Goal

Run existing shader packs (a `shaders/` folder with `gbuffers_*`, `deferred*`, `composite*`, `final`, `shadow`
programs, `shaders.properties`, `block.properties`) on Minecraft 26.2's Vulkan renderer, where no existing loader runs.
An unsupported pack must never crash the game: it falls back to the normal picture with a clear message.

## Why the GL-era pack format needs translating

The pack format is defined by what the GL fixed-function era exposed. On 26.2:

| GL pack expectation | 26.2 Vulkan reality | what we do |
|---|---|---|
| `#version 120/130/150/330 compatibility`, `gl_*` builtins, `texture2D`, `varying`, `gl_FragData` | shaderc with a Vulkan 1.2 target; no compatibility profile, no loose uniforms | source-to-source translator (`Translator`) to `#version 450` |
| loose `uniform float x;` | only `layout(std140) uniform Block {}` and samplers | every known uniform lives in one std140 block `VeloPackUniforms`; translator deletes the loose declarations |
| depth: 0 near .. 1 far, sky = 1, GL clip z -1..1 | reversed Z (near = 1, sky = 0), z range 0..1 | a conversion pass writes `depthtex0` in GL convention from MC's depth, and the pack gets a GL-style `gbufferProjection` |
| `colortex0..15` with per-buffer formats (`RGBA16F` ...) and ping-pong flipping | blaze3d can create any `GpuFormat` texture and MRT render passes (up to 8 colour targets) | `PackTargets`: two textures per used buffer (main/alt), flipped after each pass that writes them, as packs expect |
| `sampler2DShadow` + `shadow2D` | samplers must be plain 2D/cube | translator turns them into `sampler2D` + manual compare helpers |
| gbuffers programs replace the fixed pipeline for terrain/entities/... | terrain comes from Sodium's own shaders, entities from vanilla core shaders, single colour attachment | phase 2 (see below) |
| shadow pass with the pack's own (often distorted) projection | Velo already renders a sun shadow map through Sodium | phase 2: run the pack's `shadow` program in that pass |

## Pieces

All new code lives in `shaderpack/java` (outside `src/`, so Stonecutter never rewrites it), compiled into the `dev`
source set for 26.2 only (like `vulkan/` for 1.21.11). Production jars do not contain it.

1. `PackSource` - reads a pack folder or zip from `<game dir>/shaderpacks/`, finds `shaders/` (packs nest it).
2. `PackProperties` - `shaders.properties` subset: `program.X.enabled`, `blend`, `scale.X`, `size.buffer.X`,
   `uniform.<type>.<name> = <expr>` / `variable.*` custom uniforms, `sliders/screen` ignored, `#ifdef` blocks inside the
   properties evaluated against the pack's option defines.
3. `Preprocessor` - `#include` (absolute from `shaders/`, relative to the file), option defaults collected from
   `#define NAME value // [a b c]` lines, `MC_VERSION`, the environment defines packs test for.
4. `Translator` - GLSL 1.20-4.x compatibility -> 4.50 core for Vulkan:
   - `attribute/varying/in/out` per stage, `gl_FragData[i]`/`gl_FragColor` -> `layout(location=i) out vec4`;
     `/* DRAWBUFFERS:xyz */` and `/* RENDERTARGETS: a,b */` decide which buffers the outputs go to;
   - `texture2D/3D/Lod/Grad`, `shadow2D(Lod)`, `texture2DProj` -> `texture*`/helpers;
   - fixed-function: `gl_Vertex`, `gl_MultiTexCoord0/1`, `gl_Color`, `gl_Normal`, `gl_ModelViewMatrix`,
     `gl_ProjectionMatrix`, `gl_TextureMatrix[n]`, `gl_NormalMatrix`, `ftransform()`, `gl_Fog`;
   - loose uniforms -> members of `VeloPackUniforms` (known) or constants with a logged warning (unknown);
   - `const int colortexNFormat = RGBA16F;` and friends are read (target formats) and removed;
   - samplers: `colortex0-15`, legacy names (`gcolor`, `gdepth`, `gnormal`, `composite`, `gaux1-4`), `depthtex0-2`,
     `shadowtex0/1`, `shadowcolor0/1`, `noisetex`, `watershadow`.
5. `PackCompiler` - runs the translated source through MC's own `GlslCompiler` path (`GpuDevice.precompilePipeline`
   with our `ShaderSource`) and, offline, through LWJGL shaderc with the same options (coverage tool).
6. `PackRuntime` (26.2) - after `LevelRenderer.render` (where Velo Shaders' light pass runs, before the hand):
   copy main colour -> `colortex0`, convert depth -> `depthtex0/1`, run `deferred*`, `composite*` and `final` as
   full-screen MRT passes, write the result back to the main target. One `VeloPackUniforms` buffer per frame.
7. `ShaderPackModule` (dev) - picks a pack, shows its status line (running / partial / unsupported + reason) and turns
   Velo Shaders off while a pack runs (both own the frame).

## Fail-safe rules

- Everything before the first frame (load, preprocess, translate, compile) runs in a try/catch; any failure = the pack is
  rejected with the first error, nothing is installed.
- A pass that throws at draw time disables the pack for the session (same rule as Velo Shaders' post passes).
- Packs whose lighting needs G-buffer data we cannot provide yet (deferred/composite read `colortex1+` written only by
  `gbuffers_*`) are reported as "partial"; the module only runs them when the user explicitly allows partial packs.

## Phases

1. Translator + coverage tool against real packs (offline, shaderc). Post programs on the runtime with a test pack.
2. `gbuffers_terrain`/`gbuffers_water` through Sodium (extra colour attachments on Sodium's pass, pack vertex inputs
   from Sodium's vertex format, `mc_Entity` from `block.properties` through the per-vertex code Velo already writes)
   and the pack's `shadow` program in Velo's shadow-map pass.
3. Entities, hand, particles, sky, clouds, weather `gbuffers_*` through vanilla core-shader overrides.

## Coverage (2026-12-03 evening, phases 1 + 2)

What runs: screen passes (begin/prepare before the terrain, deferred before the water, composite + final after the
level), the terrain programs on Sodium (`gbuffers_terrain`/fallbacks for solid + cutout, `gbuffers_water` for
translucent) and the pack's `shadow` program in its own Sodium shadow pass (shadowtex0/1, shadowcolor0/1), with the
pack's G-buffer targets, every standard uniform, custom uniforms, custom textures (`texture.noise`,
`texture.<stage>.<buffer>` PNGs), depthtex0/1, `mc_Entity` for the blocks Velo marks and `clouds=off`. What doesn't
yet: entity, block-entity, hand, sky, cloud, weather, particle and beacon programs (vanilla draws those - entities
look vanilla-lit inside the pack's picture), compute, geometry stages, image load/store, `sampler3D`, per-buffer
scale, `dh_*`, raw (.dat) textures, 26.3. Pipelines compile synchronously when a pack is picked (Complementary:
~9 s freeze once).

Offline (`CoverageTool`, overworld, default options): every screen pass of the four test packs translates and compiles
with the game's shaderc settings except the compute `shadowcomp` programs; all gbuffers/shadow programs compile; the
wrapped Sodium terrain/water/shadow programs of all four compile.

In game (26.2 Vulkan, RTX 3060, 1920x1080, `ShaderBench` scenes lake noon/sunset, forest, overlook; contact sheet
`~/.cache/velo-shaders-work/out/report/packs_s5_all.png`; frame time = median at the lake, the first-use compile
excluded):

| pack (local copies, never shipped) | status shown | what it looks like | frame |
|---|---|---|---|
| Velo test pack (ours) | READY | correct (fog, grade, vignette, custom uniform) | - |
| Complementary Reimagined r5.10 | PARTIAL | right: lighting, shadows, light shafts, reflections, its sky/clouds, sunsets | 7.1 ms |
| Sildur's Vibrant 2.02 Extreme | READY | land, sky, clouds, shadows and god rays right; water still pale/white (open, see notes) | 4.8 ms |
| MakeUp Ultra Fast 9.6b | READY | right: lighting, shadows, water reflections, sky | 4.1 ms |
| BSL 10.1.8 | PARTIAL | lighting, shadows, fog and water reflections right; a little hazy | 6.6 ms |

(vanilla at the same spot: 0.62 ms.) "PARTIAL" = its screen passes read a buffer only the entity/weather programs
fill; it runs with "Run Partial Packs". No pack crashed or logged a pipeline/compile failure; every failure path falls
back to the normal picture with a toast. The module stays dev-only/experimental.

What fixed the big errors (round 2): the `tex` sampler (modern name of the block atlas) read a black placeholder -
MakeUp's and Complementary's terrain were black silhouettes; custom textures (Complementary's cloud map, noise);
cloudHeight was 0; varyings are matched by name; water read the attachment it draws into.

## Progress notes (successor: read this first)

2026-12-03, round 2 (in progress):
- Dev tooling: ShaderBench configs `pack=<name>[+partial][+view=<buf>@<point>]` show one buffer instead of the frame
  (`<buf>` = colortex index, `m` = the game's colour target, `d0`/`d1` = converted depth; `<point>` = a pass name,
  `gbuffers` = after the opaque terrain, `level` = before the first composite pass, `end`). `-Dvelo.packDumpUniforms=true`
  logs every uniform value at frame 400. Velo Shaders configs take `#<n>` for a fixed cost A/B phase
  (`VeloShadersModule.AB_NAMES`; 4 no grade, 6 no shader sky, 7 no chunk lighting, 8 shaders inert).
- Uniforms: every standard name now has a real value (cloudHeight was 0 = clouds in the ground; dimension, heights,
  player state, atlas size, eye position ...).
- Translator: varyings get explicit locations by name (Vulkan matches stage interfaces by location, GL by name).
- Pack shadow program: `PackShadow` + `ShaderPackTerrain.Hook.shadow*` + `VeloShadowSodiumMixin.velo$packShadowPass`
  draw Sodium's solid/cutout meshes with the pack's `shadow` program into shadowtex0/shadowcolor0-1 (GL depth
  convention, the pack's shadowDistance/shadowMapResolution), bound for screen passes and terrain programs.
  `-Dvelo.packNoShadow=true` turns it off for A/B.
- Probe pack (`~/.cache/velo-shaders-work/packs/Probe`, local only): terrain lightmap coords, colour, normals and the
  lightmap texture (vertex and fragment stage) arrive correctly.

### Round 3 (2026-12-03 night) - what changed, where

- **Entities, block entities, items, armor, glint, eyes** (`runtime/PackEntities`, `EntityWrapper`,
  `VeloShadersPackEntityMixin`): not the core-shader-override plan below but the terrain route. Every world draw of
  a render type ends in `PreparedRenderType.drawFromBuffer`; while the level is drawn (`PackRenderer.levelActive`,
  main target, no output override) a known vanilla pipeline (`PackEntities.familyOf`) is drawn with our pipeline: the
  pack's program wrapped for the game's vertex format (attributes by name: Position, Color, UV0, UV1, UV2, Normal),
  the original's blend/depth/cull/topology, `ALPHA_CUTOUT` -> alpha test, MRT pass with the program's G-buffer
  targets. Per-draw matrices: block members `velo_ModelViewMatrix`/`velo_NormalMatrix`/`modelViewMatrix`/... are
  renamed and the names `#define`d to `DynamicTransforms.ModelViewMat`; `entityColor` comes from the overlay texture
  per vertex. Text, lines, outlines, beams, end portal stay vanilla. Failure = only entities back to vanilla.
  `-Dvelo.packNoEntities=true` for A/B.
- **Weather + particles** (`VeloShadersPackWeatherMixin`, `VeloShadersPackParticleMixin`): the passes those
  renderers open become the pack's (`EntityHook.openPass/pipelineFor/textureBound`).
- **Hand**: composite/final now run after the hand (`VeloShaderPasses.afterHand`, injected after
  `renderItemInHand`, `doEntityOutline` as fallback). The level's depth -> depthtex0 at level end, hand draws use
  `gbuffers_hand`/`_water` (`PackEntities.handEntries`), hand depth merged into depthtex0/1 at MC_HAND_DEPTH
  (`HAND_DEPTH_FRAGMENT`). `-Dvelo.packVanillaHand=true` for A/B.
- **gl_FragCoord.z** in geometry programs was the game's reversed-Z depth - packs read it as GL window depth (fog,
  view position, reflections). Now `TerrainWrapper.wrapFragmentDepth` replaces `gl_FragCoord` with `velo_FragCoord`
  whose z comes from the pack's own clip z/w (smooth varying `velo_GlClipZW`, exact). All four packs read it in
  terrain + water: this was the prime suspect for Sildur's white water. `-Dvelo.packMcFragDepth=true` = old.
- **No freeze on pick** (`SpirvCache`, `VeloShadersSpirvCacheMixin`): sources are registered without compiling,
  two worker threads compile them to SPIR-V with the game's shaderc options (disk cache `<velo>/cache/shaderpack-spirv`,
  SHA-256 of the exact source incl. injected defines, 256 MB LRU), the game's `GlslCompiler.createIntermediary`
  takes the cached SPIR-V, then `PackRenderer.finishCompile` creates pipelines <= 6 ms per frame. Vanilla picture
  meanwhile + "Preparing" toast. Log line "ready after N ms (... longest render-thread step M ms)".
  Terrain pipelines are still created lazily at the first terrain draw (sources pre-registered, so cache hits).
- **Status**: `LoadedPack.RUNNING` (entity/weather/particle programs) count as writers; buffers only
  `OCCASIONAL` programs fill (glowing outline, lightning, beacon, breaking, lines) no longer make a pack PARTIAL
  (they stay clear - what the pack sees when none is on screen). All four test packs load READY.
- Tooling: CoverageTool also compiles every entity-wrapped program (28/28 OK); ShaderBench `sbSceneCmds.<scene>=cmd|cmd`
  (run at the camera, `!hud` shows the HUD for the hand), plans `~/.cache/velo-shaders-work/plan-e1/e2.properties`
  (mobs, armor stand with glint, item, chest, campfire smoke, rain, hand).
- Test runs: `e3ent`/`e3noent` (entities A/B), `e3fix`/`e3olddepth` (depth fix A/B) queued in `sess-183450.sh` -
  results in the notes below once they ran.

### Not done yet, and how to do it

- (superseded by round 3, kept for the record) **Entity / hand / block-entity programs (phase 3).** Vanilla draws them with its `core/entity` pipelines: one colour
  attachment, samplers Sampler0-2 only, uniform blocks DynamicTransforms/Projection/Fog/Globals/Lighting. Plan:
  (1) put the pack's uniform values into the tail of vanilla's Globals block (VeloShadersGlobalsMixin already grows it;
  append the program's `VeloPackUniforms` members at fixed offsets after Velo's data and have the translator emit them
  as members of `Globals`), (2) serve translated `gbuffers_entities`/`gbuffers_hand` sources for `minecraft:core/entity`
  through a ShaderManager source hook while a pack runs and clear the pipeline cache on start/stop, (3) wrap the vertex
  stage for vanilla's entity format (Position, Color, UV0, UV1 overlay, UV2 light, Normal) like TerrainWrapper does for
  Sodium, (4) only location 0 has an attachment: the other outputs are dropped, samplers beyond the atlas/lightmap
  (shadowtex, colortex) read constants. Entities then get the pack's lighting; their G-buffer data stays the terrain's.
- **Sky, clouds, weather programs.** Same route as entities (`core/sky`, `core/clouds`, `core/rain_snow`), after it.
  Until then the pack's screen passes paint their own sky over vanilla's for sky pixels (Complementary, Sildur's,
  MakeUp do), and `clouds=off` hides vanilla's clouds.
- **26.3.** The runtime is 26.2-only. Tried 2026-12-03 (round 3): a gradle `Sync` copy of `shaderpack/java` into
  `build/generated/shaderpack263` with the package renames (blaze3d `buffers/GpuFormat/IndexType/PrimitiveTopology/
  CompareOp/pipeline.*/shaders.*/systems.{CommandEncoder,RenderPass,RenderPassDescriptor,GpuDevice}/textures.*/vertex.*`
  -> `com.mojang.renderpearl.api.{buffers,pipeline,commands,device,textures,vertex}`; RenderTarget, RenderSystem,
  NativeImage stay) compiles the pure part but ~120 errors in the runtime remain, because the API itself changed:
  `RenderPass.bindTexture` -> `setUniform(name, view, sampler)`; `setPipeline(CompiledRenderPipeline)`;
  `BindGroupLayout.Builder` has no `withSampler` (samplers are uniforms of a sampler type); `GpuDevice.precompilePipeline`
  -> `compilePipeline(pipeline, ShaderSource, Executor)` returning a future (async compile built in - SpirvCache can
  go); `ShaderSource` is an AutoCloseable with `getShader` + `getInclude`; `RenderPassDescriptor` builder changed;
  `RenderPipelines.getStaticPipelines`, `getColorTargetState`, `OutputTarget`, `RenderSystem.output*TextureOverride`,
  `PreparedRenderType.outputTarget()` are gone (26.3 has its own render-type/output path), Sodium 26.3 renders in
  prepare()/render() with OIT/multidraw. So the port = a thin GPU facade (bind texture, set pipeline, open MRT pass,
  compile) with a 26.2 and a 26.3 implementation, the runtime written against the facade, the 26.3 entity hook on
  its new render-type draw, and the pack hooks in the 26.3 branches of VeloShadowTargetMixin/VeloShadowSodiumMixin.
  Estimate: a full day. Not started beyond the experiment (reverted).
- Compute (`shadowcomp`, `prepare` compute), geometry stages, image load/store, `sampler3D`, per-buffer `scale`/`size`,
  `dh_*`/voxel programs, `texture.*` raw (.dat) textures and resource-location textures.

### State at the end of round 2 (2026-12-03 evening)

- Pack shadows verified: same scenes with `-Dvelo.packNoShadow=true` lose tree/terrain shadows and light shafts
  (`out/report/shadow_ab.png`, top row with, second row without). No "shadow pass failed" in any log.
- Sildur's white water, traced so far: not the varying order, not attachment feedback (both fixed, still white).
  `4@deferred1` (scene before water) is right; its deferred sky panorama `6@deferred` (what the water reflects, x3)
  comes out dark navy with the sun disc, so the white is most likely its screen-space reflection (`funReflections`
  in gbuffers_water reading colortex4/depth) - next: a copy of the pack that outputs `reflection.rgb`/`fresnel`.
- Velo Shaders Low at lake_sunset (the old +0.97 ms scene): +0.84 ms (off 0.641 / Low 1.480 ms). Split: shaders inert
  (module on, vanilla paths) +0.13, grade chain ~0.17, chunk lighting + water ~0.32, the rest (vertex work, sky) ~0.2.
  The grade chain can't fold into the chunk shaders (Sodium's globals have no room for the grade settings).

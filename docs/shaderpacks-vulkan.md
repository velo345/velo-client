# Shader packs on Vulkan - design

Status: experimental, dev builds only, 26.2 (everything) and 26.3 (screen passes only, see "Versions"). This document is the plan and the honest coverage record.
Latest state: "Round 4" in the progress notes (2026-12-05).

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

## Versions (2026-12-05, branch shaders-allvk)

| version | Vulkan path | Velo Shaders | shader packs |
|---|---|---|---|
| 26.2 | vanilla Vulkan | yes | everything in this doc |
| 26.3 | vanilla Vulkan (renderpearl) | yes | screen passes + terrain, water, shadow (shaders-allvk2), entity/block-entity/hand and weather programs (shaders-allvk3); none run in game yet. Sky (opt-in on 26.2 too) and particle programs not yet; OIT (Fabulous) translucent draws stay the game's |
| 26.1 | Velo's own Vulkan (vulkan/java261, -Dvelo.vulkan) | screen passes only (shaders-allvk3): grade/bloom and the light chain without the sun shadow map; also on OpenGL | screen passes + terrain, water and shadow programs through Velo-VK's SodiumTerrain + entity/block entity/hand/particle/weather programs (and the sky, opt-in -Dvelo.packSky as on 26.2) through `VeloVkExtras.passHook` (shaders-allvk3, not run in game yet). Refused without Velo's Vulkan |
| 1.21.11 | Velo's own Vulkan (vulkan/java) or VulkanMod mode | screen passes only, as on 26.1 (also on OpenGL) | as on 26.1 (shaders-allvk3, Yarn copy of the runtime; not run in game yet); not with VulkanMod (refused) |
| 1.21.1-1.21.10 | VulkanMod mode only | no | no |

Below 1.21.11 a stand-in module `velo-shaders-info` (VeloShadersInfoModule) explains it in the R-Shift menu and never turns on.

26.1 / 1.21.11 on Velo's own Vulkan (shaders-allvk2):
- Velo-VK device extension `vulkan/java*/.../mc/VeloVkExtras` (public): `createTexture(label, usage, glFormatName, w, h, mips)`
  for float and other formats (RGBA16F, RGBA32F, R11F_G11F_B10F, RGB10_A2, R16F, R32F, RG16F, integer formats...; the game
  sees RGBA8, the real texel size is kept for uploads/readback), `usable(format, blend)` falls back to a format the card can
  draw into, `openPass(colors[], clears[][], depth, clearDepth)` = one dynamic-rendering instance with N colour attachments
  (pipeline variants keyed by the format tuple), `blendOff(pipeline, mask)` per-target blending, `clearColor(texture, rgba)`.
- Velo-VK's ShaderTranslator now keeps explicit `layout(location = N)` on fragment outputs and varyings (packs' translated
  sources), sizes matrix varyings, splits `uniform sampler2D a, b;`, and its main wrapper is `velo_vk_main` (packs already
  have a `velo_main`). Screen passes of 11 packs through ShaderTranslator + Velo-VK's shaderc options: 131/137 compile; the
  6 failures are translator-side (Bliss sunVec redefinition / precision overload, Photon struct varyings overlapping
  locations, Nostalgia textureGather on a shadow sampler, SDV composite11 texCoord): the current CoverageTool (26.2 path)
  fails on the same 6 with the same errors (checked 2026-12-05; the cov-*.txt files in velo-shaders-work/out are older).
  Vanilla 26.1 + Sodium 0.8 + Velo core shaders: old vs new ShaderTranslator output identical apart from the main rename
  (32 pairs). Pack screen passes declare at most 18 descriptors (push-descriptor limit is usually 32).
- 26.1 runtime = the shared tree Synced into `build/generated/shaderpack261` with `shaderpack/renames-26.1.txt`: 26.2-only
  types (GpuFormat, BindGroupLayout, ColorTargetState, RenderPipeline builder, GpuDevice/RenderSystem/CommandEncoder/
  RenderPass calls, MappableRingBuffer mapping) point at stand-ins in `shaderpack/java261/.../runtime/compat` that run on
  26.1's API + VeloVkExtras; three 26.1 call renames are in the same file. PackTerrain/PackShadow/PackEntities are stand-ins
  there (PackEntities still is; PackGpu.GEOMETRY = true since shaders-allvk3). Frame hooks: `VkPackFramesMixin` (26.1 only) calls VeloShaderPasses' 26.1 branch
  (light after the level, afterHand, catch-up before the outline) and captures the sky state for the sun uniforms.
  `PackGpu.available()/UNAVAILABLE`: a pack is refused without Velo's Vulkan renderer.
- For shaders-r5: new shared-code rules - `PackGpu.mainFormat()` instead of the main target's `getFormat()`;
  `PackGpu.available()` is checked before install. New 26.2 API in shared runtime files needs a compat stand-in (or a
  PackGpu call) for 26.1, and `:26.1:compileDevJava` joins the merge check. r5's raw-Vulkan files (PackVk & co) would need
  Velo-VK's VkCore on 26.1 - exclude them there with stand-ins like on 26.3.
- Terrain/water/shadow on 26.1 (shaders-allvk3): `SodiumTerrain.PackPrograms` (vulkan/java261) - the pack runtime hands
  Velo-VK's Sodium 0.8 terrain {vertex, fragment} per pass (26.2's TerrainWrapper over Sodium 0.8's own `chunk_vertex.glsl`
  + `chunk_matrices.glsl`, `#define USE_VERTEX_COMPRESSION`; region offset/time stay loose uniforms, SodiumTerrain makes
  them push constants), the colour targets per pass (main colour + G-buffer, several attachments in one dynamic rendering)
  and its samplers/blocks by name (recorded through compat `RenderPass.recorder`). Shadow: `VeloShadowSodiumMixin`'s 26.1
  branch (RenderSectionManager.renderLayer HEAD, solid layer) redraws Sodium's meshes from `VeloShadowLists` (26.1 branch)
  with the pack's shadow matrices while `SodiumTerrain.shadowPass` is set: the shadow program draws into shadowcolor0/1 +
  shadowtex0 (the wrapper's z remap is dropped - Velo-VK remaps GL depth itself), nothing else is drawn in that pass.
  `VeloShadowTargetMixin` 26.1 branch: own batches, no block-face culling in the shadow pass. Face/material codes: the
  Sodium vertex mixins (VeloFoliage/VeloFluid/VeloBlockRenderContextAccessor) now apply on 26.1 too (Sodium 0.8 has the
  same BlockRenderer/DefaultFluidRenderer shape). Offline (`VKT`: wrapper -> SodiumTerrain's loose-to-block -> Velo-VK
  ShaderTranslator -> shaderc) over 14 packs: terrain/water 30/39, shadow 12/12; the 9 failures are already in the pack
  translator's output (Bliss `FlatNormals` and SDV `noisetex` declarations missing, Nostalgia/VanillaPlus `textureGather` on a
  plain sampler2D) - translator-side, same on 26.2.
- Entity programs on 26.1 and 1.21.11 (shaders-allvk3): no PreparedRenderType hook there - Velo-VK itself has the hook.
  `VeloVkExtras.passHook` (vulkan/java and vulkan/java261): `opening()` runs before a game pass without clears opens (no
  pass open: the pack maps its uniform blocks there once per frame, and the sky's first pass runs the frame's G-buffer
  clear/begin passes); `pipeline()` sees every `setPipeline` of a game pass and may return a `Swap` (our pipeline + the
  colour targets: main colour or the program's first buffer, then the G-buffer targets) - `VkRenderPassImpl` then draws
  that pipeline into those targets (rendering is begun per draw with the pass's targets, so a swap mid-pass works);
  `textureBound()` follows Sampler0 (also right after the swap) for gtexture. Pipelines are built with each version's own
  builder (1.21.11: blend/colour write/depth function/bias; 26.1: ColorTargetState/DepthStencilState), one blend for all
  targets plus `blendOff` for integer targets; additive/odd blends draw only the colour target. Programs that sample a
  buffer they also write stay vanilla (no copy inside a game pass). `shaderpack/java1211/.../PackEntities` (Yarn) and
  `shaderpack/java261/.../PackEntities` (Mojmap) are twins - change both. Fabulous graphics: entities draw into the
  entity target, not the main one - nothing is swapped there (vanilla look). With -Dvelo.packSky every game pass's label
  is looked up (string per pass on 1.21.11) - opt-in only. Offline: CoverageTool + a Velo-VK translate/shaderc step
  (scratch copy, 512 KB LWJGL stack as in game), after the r5 merge: 80/80 wrapped entity/particle/weather/sky pairs and
  83/83 screen passes of 6 packs (Complementary, BSL, Bliss, MakeUp, AstraLex, Kappa) compile.
- Everything else on 26.1/1.21.11 (shaders-allvk3, 2026-12-05): Velo-VK (vulkan/java + vulkan/java261, same edits) has
  compute pipelines (`VeloVkExtras.compute/dispatch`, push descriptors by name from the device slots, full barriers around
  the dispatch), STORAGE_IMAGE / STORAGE_BUFFER descriptor kinds (graphics, compute and SodiumTerrain; every buffer gets
  STORAGE usage, so packs' bufferObjects are real storage buffers), 3D images/views (`createTexture(..., depth, mips,
  storage)`, blank 3D/storage fallbacks), raw uploads (`VeloVkExtras.upload`), and a geometry stage (ShaderTranslator
  translate(vertex, geometry, fragment): the .gsh keeps the pack translator's explicit locations and maps the clip depth at
  every EmitVertex; terrain pipeline only, i.e. the shadow program - RVoxels). shaderpack/java261 PackVk/PackCompute are
  real now (also renamed into 1.21.11); PackGpu.LIMITS is empty. Offline over 15 packs through Velo-VK: entity 177/177,
  screen 193/194, compute 13/13, RVoxels shadow vsh+gsh+fsh OK (the two left are pack-translator errors:
  physics_ocean_shadow, clrwl_shadow_distort.csh). Device features: geometryShader, fragment/vertex stores, extended
  storage formats when the card has them (a .gsh on a card without geometry shaders fails that program only).
  skipped. VeloTerrainExtra is 80 bytes there too (VeloScreen after the matrix, as r5 made it).
- 1.21.11 (shaders-allvk3): `build/generated/shaderpack1211` = shaderpack/java (minus PackEntities/PackTerrain/PackShadow) +
  shaderpack/java261's PackTerrain/PackShadow/PackEntities, renamed by `shaderpack/renames-1.21.11.txt` (26.1's compat renames,
  then Mojang -> Yarn: game classes, uniform-source calls such as `player.getAirSupply()` -> `getAir()`), plus
  `shaderpack/java1211` unrenamed (Yarn stand-ins: compat types on 1.21.11's render API - its pipeline builder has
  withBlend/withColorWrite/withDepthTestFunction instead of colour/depth states, `SamplerCache.get/getRepeated`,
  `MappableRingBuffer.getBlocking`; `GameRenderState` = 26.x's extracted camera/window state rebuilt from the camera and
  what `VkPackFramesMixin` captures at `WorldRenderer.render` (view rotation, basic projection, fog colour -> `VkPackFrame`);
  `Projection`; its own `PackGpu`). A file in java1211 replaces the one of the same name. Rename keys match whole tokens
  (a key starting with a word character needs a non-word character before it). Frame hooks: `VkPackFramesMixin`'s
  1.21.11 branch (renderWorld after `WorldRenderer.render`, after `renderHand`, render() at `drawEntityOutlinesFramebuffer`),
  `VkPackSkyMixin` (SkyRendering.updateRenderState) for the sun. Terrain/water/shadow: vulkan/java's SodiumTerrain got the
  same PackPrograms hook as 26.1 (Sodium 0.8.15); the Sodium vertex/shadow mixins have 1.21.11 branches (Sodium mixins
  don't remap: the game's types in their targets are intermediary names, e.g. `class_11515` = BlockRenderLayer,
  `class_1058` = Sprite). Fog start/end on 1.21.11 are vanilla's render-distance fog worked out from the view distance.
- Velo Shaders on 26.1 and 1.21.11 (shaders-allvk3): the screen passes only (`VeloShadersModule.SCREEN_PASSES_ONLY`): the
  grade chain (bloom, exposure, contrast, saturation, tint, vignette) and the light chain (AO, sunlight, clouds, god rays,
  fog; no sun shadow map - `shadowMapActive()` is false, 1x1 stand-ins for the two shadow textures). Post chain format,
  post shaders and the Globals block are the same as 26.2's, so `build.gradle.kts` builds a built-in pack
  `resourcepacks/velo_shaders_post` from the 26.2 pack (post chains, post shaders, four includes, effect textures; pack
  format 84 / 75) plus `shaderpack/velo_shaders_post` (the stand-ins). Globals: `VeloShadersGlobalsMixin` 26.1 branch
  (GlobalSettingsUniform, as 26.2 without the shadow map, GL clip depth) and 1.21.11 branch (GlobalSettings.set; view from
  the camera's rotation, projection = the last level draw's from VkPackFrame - one frame old when the FOV changes). Chains
  run from `VkPackFramesMixin` (light after the level, grade before the entity outline); on OpenGL too. Loaded-chain
  check: 26.1 reads the shader manager like 26.2; 1.21.11 (obfuscated names) treats the chains as loaded while the pack is
  selected and no reload runs. Not on these versions: terrain/water/sky/entity shaders, waving plants, shadows, coloured
  point lights (VeloShaderLights is 26.2+).

Entities, hand and weather on 26.3 (shaders-allvk3): 26.3 draws render types into the pass the game opened for the whole
phase (`PreparedRenderType.drawFromBuffer(ExecuteInfo, RenderPass)`), so a pack's G-buffer pass can't replace it there.
The shared PackEntities (no 26.3 stand-in any more) holds claimed draws back (`PackGpu.DEFER_DRAWS`) and draws them into
its own passes at `flushDeferred()`: after the main pass, before the pack's water (VeloShadowPackTerrainMixin, which also
marks `ShaderPackTerrain.mainPassOpen` - only draws inside it, or the hand phase, are claimed), at the end of the level and
before the hand's depth merge in `afterHand`. The staged vertex buffers and dynamic transforms live until the frame ends,
so the late draws read valid data. Weather: `WeatherEffectRenderer.render(state, pass)` is run into a recording stand-in
RenderPass (`EntityHook.recordPass`, a java.lang.reflect.Proxy) whose calls are replayed into the pack's pass with its
gbuffers_weather pipeline. Version differences in PackEntities go through PackGpu (staticPipelines, colorTarget,
hasSampler, outputOverridden, mainWorldDraw, depthOf, WEATHER_PIPELINE).

How the shared code reaches 26.3 (so translator/runtime work on 26.2 carries over without a second copy):
- `shaderpack/java` stays written against 26.2's API. For 26.3 gradle Syncs it into `build/generated/shaderpack263` with the
  class renames in `shaderpack/renames-26.3.txt` (exact FQNs blaze3d -> renderpearl, generated from a diff of the two jars).
- Calls whose shape changed go through `runtime/PackGpu` - one per version: `shaderpack/java262` and `shaderpack/java263`
  (bind texture = `setUniform` on 26.3, `setPipeline` takes a compiled pipeline, `compilePipeline` is a future - 26.3 compiles a
  pack's pipelines on the background executor, `PackGpu.startAll/ready` in `finishCompile`; descriptor builder; samplers are
  `COMBINED_IMAGE_SAMPLER` uniforms; no SPIR-V prewarm). `PackGpu.GEOMETRY` = terrain/shadow/entity programs run on this version.
- `runtime/PackEntities.java` is 26.2-only (PreparedRenderType.drawFromBuffer, OutputTarget, output overrides): 26.3 compiles the
  stand-in in `shaderpack/java263` instead. New package-private methods PackRenderer calls on it need a stub there too.
- 26.3's shaderc has no auto_map_locations: every in/out needs a location. Screen passes of Complementary/MakeUp/BSL/Sildur's
  compile with 26.3's options (29/29, CoverageTool with auto-map off); gbuffers programs fail on unlocated vertex inputs
  (the terrain/entity wrappers would have to assign them - part of the 26.3 geometry work). gl_VertexID/InstanceID defines are
  injected by PackGpu (26.3's compiler doesn't).

Merged with shaders-r5 (2026-12-05, round 5): the raw-Vulkan helpers `PackVk` and `PackCompute` live in
`shaderpack/java262`; `shaderpack/java263` has stand-ins (plain 2D textures through the device; compute, storage images,
3D/raw clears and uploads throw - a pack that needs them fails to load on 26.3 with the usual fallback). Storage buffers,
geometry stages and compute passes are 26.2-only (their mixins are `>=26.2 <26.3`).
- Rule for runtime code: never call `pass.setPipeline` / `precompilePipeline` / `RenderPassDescriptor` /
  `layout.withSampler` directly - use `PackGpu.*`. `pass.bindTexture` is fine only where `pass` is a `BindTarget`
  (PackRenderer.bind/bindCustom); on a real RenderPass use `PackGpu.bindTexture`.
- Verify with `:26.2:compileDevJava :26.3:compileDevJava` after every merge (both compile the shared tree).

26.3 terrain (shaders-allvk2): `VeloShadowPackTerrainMixin` wraps the createRenderPass of LevelRenderer's main pass
(`lambda$addMainPass$0`): right before it, `hook.openPass` opens the pack's G-buffer pass (main colour + buffers + main depth)
and `ChunkSectionsToRender.renderGroup(OPAQUE)` draws Sodium's solid + cutout into it (`ShaderPackTerrain.packDrawing`);
`ShaderPackTerrain.terrainReplaced` then cancels the game's own `SodiumWorldRenderer.drawChunkLayer` (opaque and translucent,
OIT stages too). The water is drawn the same way before `executeOutline`. Inside Sodium's `DefaultChunkRenderer.render`
(VeloShadowTargetMixin 26.3 branch) the RenderPipeline is caught at `RenderSystem.getCompiledPipeline`, `setPipeline` goes
through `Hook.bindPipeline` (PackGpu.setPipeline with our compiled one) and `u_BlockTex` triggers `Hook.bind`. Pack shadow:
`VeloShadowSodiumMixin.velo$packShadowPass` from VeloShadowTriggerMixin before the frame graph. Our terrain pipelines need
`withPushConstantSize(20)` on 26.3 (`PackGpu.sodiumTerrain`). Wrapped terrain/water/shadow programs of the four test packs
compile with 26.3's shaderc options and 26.3 Sodium's includes (only explicit locations differ from 26.2).
Known order difference: translucent features/particles are drawn before the pack's water on 26.3.

Why not more (blockers):
- 26.3 terrain: 26.3's Sodium draws into the pass the frame graph already opened (`renderLayer(..., RenderPass, OitStage)`), so a
  G-buffer pass of our own can't be opened there; replacing that pass's attachments breaks every other pipeline drawn into it
  (attachment count/format must match). Needs a hook where 26.3 opens the solid phase pass, or drawing Sodium's meshes a second
  time into our own pass (like the 26.3 shadow map does, before the frame graph). Entities: no drawFromBuffer on 26.3.
- 26.1 / 1.21.11 (before shaders-allvk2's VeloVkExtras): their render API has one colour attachment per pass and
  only RGBA8/RED8/RED8I/DEPTH32 textures - packs need MRT + float buffers. Velo-VK keeps GL conventions (forward Z, GL clip
  depth remapped in the vertex shader, bottom-up rows) and re-translates GL shaders; Sodium 0.8 there is redirected to Velo-VK's
  own terrain (SodiumTerrain), not Sodium 0.9's renderer Velo Shaders hooks. A port = Velo Shaders' terrain/shadow hooks in
  SodiumTerrain + an MRT/float extension in Velo-VK's device, i.e. a new feature, not plumbing.
- VulkanMod mode: VulkanMod replaces the device and Sodium is parked - nothing to hook.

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

### Round 5 (2026-12-05) - more packs: compute, images, SSBOs, geometry stages

Worktree `velo-shaders2`, branch `shaders-r5` (merged with merge-dec1 incl. shaders-allvk). Runs `r5a`..`r5i` in
`~/.cache/velo-shaders-work/out` (plans `plan-r5*.properties`). Packs: official Modrinth files only (Chocapic13 has none -
skipped); `tools/cov.sh PACK...` = offline coverage (every program compiles with the game's shaderc).

What changed (all generic, no per-pack code):
- **Complementary water (root cause, fixed)**: Complementary computes `ivec2 texelCoord = ivec2(gl_FragCoord.xy)` as a
  *global initializer* (lib/common.glsl). Global initializers run at the start of the SPIR-V entry point - before our
  wrapper `main` had set `velo_FragCoord` - so the water read gaux2 at garbage coordinates and its cloud test discarded it.
  `velo_FragCoord` is now a global initializer itself (TerrainWrapper.wrapFragmentDepth). The round-4 "gaux2.a ~0.3"
  readings were this garbage; the y-flip theory of r5b-d was wrong (reverted). Same trap for every wrapper that assigns
  in its own `main` (vertex attributes in TerrainWrapper/EntityWrapper, split multi-slot varyings): fine as long as no
  pack reads those in a global initializer - make them initializers too if one does.
- **Fullscreen passes draw a real quad** (two triangles over 0..1, `pass.draw(6, ...)`), not one oversized triangle:
  packs that shrink the quad in their vertex stage (render scale / sub-rect passes, RRe36's `VertexDownscaling`) got a
  diagonal edge. `-Dvelo.packTriangle=true` = old triangle for A/B.
- **Compute passes** (`*.csh`, `X_a..X_z`, `setup`/`begin`/`prepare`/`deferred`/`composite` compute, `workGroups` /
  `workGroupsRender`) through own Vulkan compute pipelines (`java262/PackCompute`); **storage images** (`image.<name>`,
  `colorimgN` = colortexN) incl. 3D, cleared below the game's API (`PackVk.clear`, they are no attachments);
  **storage buffers** (`bufferObject.N = bytes [relative sx sy]`, `layout(std430) buffer`) as game uniform buffers whose
  descriptor type the VeloShadersVk* mixins turn into STORAGE_BUFFER; **geometry stages** (`.gsh`) compiled by the game's
  shaderc and spliced into the game's pipeline (VeloShadersVkGeometryMixin / VeloShadersVkStagesMixin, geometryShader
  device feature); `sampler3D` in bind groups.
- Preprocessor: `##` token pasting and function-like macro arguments pre-expanded (SDV); uniforms named by an
  object-like macro (`uniform sampler2D BUFFER_SET;`) resolved for samplers.
- `size.buffer.colortexN` (ints = pixels, a '.' = scale; the pass renders the smallest output's area),
  `flip.<pass>.colortexN`, struct varyings split into slots, shadowcomp ordering. Fragment `shadowcomp` passes (they
  draw into shadowcolorN) are skipped with a note - not wired yet (`-Dvelo.packShadowcompAsScreen=true` = old behaviour,
  for A/B). `-Dvelo.packNoSizeBuffer=true` ignores size.buffer (A/B).
- Biome uniforms: `biome` / `biome_precipitation` / `temperature` from the camera's biome, `BIOME_<NAME>` and `PPT_*`
  constants as defines and in custom-uniform expressions (numbers = declaration order of `Biomes`; was a fixed "rain").
- ShaderBench: `+sys=<property>` sets that system property for one config (A/B in one game session).
- Bench scripts: `vrun.sh` never starts next to another Minecraft (the owner's game) and aborts if one appears; one plan
  with several scenes (`sbScenes=a:...;b:...`) instead of a second JVM (the second JVM of a session kept hitting the
  6 GB floor).

Per-pack state after round 5 (26.2, `r5i` + `r5h`; mobs/lake scene and a rain scene):

| pack | loads | picture | open |
|---|---|---|---|
| Complementary Reimagined r5.x | READY | right, **water back** | rain streaks faint (they are drawn: colortex12 has them); own sky programs off |
| Complementary Unbound | READY | right, water | - |
| BSL 10.1.x | READY | right | rain faint |
| Sildur's Vibrant | READY | right | - |
| MakeUp Ultra Fast | READY | right | - |
| Solas | READY (partial) | right, water, compute passes run | - |
| Rethinking Voxels | READY (partial) | right, water; SSBOs + geometry-shader shadow pass run without errors | voxel lighting not checked closely |
| Super Duper Vanilla | READY (partial) | right | a coloured speckle patch bottom-left |
| AstraLex | READY | loads, hazy/washed out | look not compared with the reference |
| Nostalgia (RRe36) | READY | **red screen** (was right in r5c) | regression since r5c: size.buffer / shadowcomp skip / quad suspected - A/B switches in place, not run yet |
| Vanilla Plus (RRe36) | READY | **grey fog only** (was right in r5c) | same as Nostalgia |
| Kappa (RRe36) | READY | white / pink | same family; deferred12 is right (75 % render scale area) |
| Photon | READY (partial) | **black** | sky map (colortex4) is right; deferred4 (shading) outputs black - next: views of colortex1/3 and the SH compute (subgroup ops) |
| Bliss | READY | blue leaves, black mobs | the SSS (subsurface) path: leaves and entities are its SSS materials |
| Chocapic13 | - | - | no official Modrinth file, skipped |

RRe36 regression (Nostalgia red, Vanilla Plus grey, Kappa white; `r5j`): **not** size.buffer, the shadowcomp skip or the
quad - each switch alone gives the same picture (`plan-r5j`, `pack=Nostalgia+sys=velo.packNoSizeBuffer` etc.). The
translator is not it either: CoverageTool `--dump` of Nostalgia with the r5c-era translator (d8c8ef44) and HEAD differs
only in the quad, the PPT_ defines and velo_FragCoord. So it is in the runtime between r5c and r5i (storage-buffer /
geometry plumbing, the VeloShadersVk* mixins, the PackGpu merge). Both packs bind `texture.<stage>.colortexN =
minecraft:textures/environment/clouds.png` (resource-location textures) - a first thing to look at. Next: bisect with
jars from b7cfcfb5 / 22b3c9f5 / ea646b83 in one session (`multi.sh` takes several jars).
Photon (`r5j`, view 3@deferred4): deferred4's second output (colortex3) holds a lit sky and terrain, so the black comes
later (colortex0 path / exposure in composite4) - next view: 0@composite1, 5@composite4.

Not verified in game yet: biome uniforms (registered from the runtime, `PackOptions.registerBiomes`; the class stays free
of game classes for the offline tools) and the 26.3 2D raw-texture upload.

### Round 4 (2026-12-05) - what changed, what the bench showed

Worktree `velo-shaders2`, branch `shaders-r4` (from merge-dec1). Runs `r4a`..`r4h` in `~/.cache/velo-shaders-work/out`
(plans `plan-r4*.properties`), contact sheets in the session scratchpad / report below.

- **GPU entities vs packs**: Velo Turbo's GPU entities (`GpuModelMeshes`) and block displays drew past the pack's
  entity programs - mobs vanished in MakeUp/Sildur's and left lake-bed holes (their depth without the pack's colour).
  Both now step aside while `ShaderPackTerrain.entities` is set. They also skip while Velo Shaders run (Velo's entity
  shaders don't match the GPU path's inputs: it failed once and stayed off for the session), and a twin that fails to
  compile while the Velo Shaders pack is still loaded (module switching) is no longer a session-long failure.
- **VELO-253 (Velo Shaders clouds over every block)**: reproduced with a waypoint beam (`!waypoint:<dx>:<dz>` scene
  command). 26.2's level renderer clears the main depth before its always-on-top gizmo pass (waypoint beams, Redstone
  Mode boxes, debug renderers); the light pass then saw sky everywhere. `VeloShadersDepthKeepMixin` copies the depth
  right before that pass and `VeloShaderPasses.light` puts it back (26.3: asks the level renderer for its separate
  always-on-top depth). `-Dvelo.noDepthKeep=true` = old behaviour for A/B (`r4f` beam scene shows both).
- **Sky programs**: the sky renderer's passes (disc, dark disc, sunset, stars, sun, moon, end sky) can run the pack's
  `gbuffers_skybasic`/`_skytextured` (`VeloShadersPackSkyMixin`, pass label -> render stage; G-buffer clear + begin/
  prepare now run once per frame before the sky). Result: MakeUp/Sildur's/BSL look the same as with the game's sky,
  **Complementary's sky went black** (its skybasic output; not understood yet) -> the sky programs are OFF by default,
  `-Dvelo.packSky=true` turns them on. Clouds programs: not done (the game's clouds are an instanced cell shader, no
  vertex format to wrap; every test pack draws its own clouds in a screen pass anyway).
- **Multi-slot varyings (Sildur's white water, root cause)**: the game gives every vertex output / fragment input ONE
  location in reflection order (`IntermediaryShaderModule`), whatever its size. A `mat3`/`vec4[2]` varying overlapped
  the next ones: Sildur's water `tbnMatrix`/`vReflData` were garbage -> wrong normals, fresnel 1, fog everywhere =
  white. `Translator.splitMultiSlotVaryings` turns them into one varying per column/element (Sildur's water, MakeUp's
  composite were affected).
- **Complementary water missing since round 3 (OPEN)**: its water is discarded by the volumetric-cloud test
  `pow2(gaux2.a) * far < lViewPos`. With the old reversed-Z `gl_FragCoord.z` (`-Dvelo.packMcFragDepth=true`) lViewPos
  was ~0, so the test never fired - the water "worked" by accident; with the correct GL depth it fires because the
  water seems to read `gaux2.a` ~0.2-0.5 although deferred1 writes 1.0 there. Facts: deferred1 really computes 1.0
  (debug copy writing it to colortex0); the water does draw (a debug copy painted its colour over the whole lake);
  `-Dvelo.packTrace=true` (frame 300 order log) shows deferred1 running before the water and the water binding the
  side deferred1 wrote; `-Dvelo.fullPassBarriers=true` changes nothing; offline reflection
  (`tools/reflect/ReflectOrder.java` in the work dir) shows deferred1's outputs in location order. Unexplained, and
  maybe a bad measurement: a copy whose deferred1 writes a constant 0.75 seemed to read ~0.35-0.46 in the water, but
  that pixel's G and B channels do not match what the debug shader writes there, so it may not be the water's output.
  Next, first verify the measurement: a debug water output with a constant, unmistakable colour, and make
  `view=<buf>@<pass>` show alpha (colortex5's alpha after deferred1 and at the water). Do not hunt a binding bug the
  trace already rules out.
- **Velo Shaders <-> packs**: turning Velo Shaders on turns a running pack off (the pack used to keep the frame);
  ShaderBench now really re-enables Velo Shaders after a pack config. Toggle test (item 8, `r4f`): Velo Shaders ->
  4 packs -> Velo Shaders -> off gives the same picture as before each switch (face codes rebuilt correctly).
- **Compile hitch**: cold first pick of Complementary in a session: SPIR-V off-thread 9-16 s with the normal picture,
  then pipeline creation with one ~0.8-2 s render-thread step (the driver; the log now names the slowest pipeline).
  Warm (SPIR-V on disk): ready in 0.4-0.6 s, longest step <= 15 ms, renderer creation ~110 ms.
- **Velo Shaders Low**: lake_sunset off 0.642 ms, Low 1.407 ms = **+0.765 ms** (was +0.82). Split: grade 0.155,
  shader sky 0.166 (was 0.222 - the Milky Way's fbm uses 3 octaves on Low), chunk lighting ~0.3, inert ~0.13.
- **26.3 port: not started this round** (the facade plan under "Not done yet" stands; a full day).
- Report sheets: `~/.cache/velo-shaders-work/out/report/r4_*.png` (velo253_beam, toggle, mobs, lake_sunset, forest,
  rain, night, sildurs_water, sky_ab).

Per-pack state after round 4 (26.2, RTX 3060, `r4h`):

| pack | loads | terrain/shadows | entities/hand | water | sky | weather |
|---|---|---|---|---|---|---|
| Complementary r5.10 | READY, cold 10-16 s off-thread + one ~1-2 s step, warm 0.4 s | right | right | **missing** (see above) | right (game's sky; its own sky programs black) | its rain not visible |
| BSL 10.1.8 | READY, 1.7 s cold | right | right | right | right | rain faint |
| Sildur's Vibrant 2.02 | READY, 0.5 s | right | right | **right now** (was white) | right | right |
| MakeUp 9.6b | READY, 2.6 s cold | right | right | right | right | right |

Can packs leave dev-only? **Not yet** (2026-12-05): Complementary - the most used pack - has no water, sky programs
are opt-in, clouds programs and 26.3 are missing, and a cold first pick still has a 1-2 s render-thread step. Nothing
crashed in ~10 sessions and every failure falls back to the normal picture with a toast, so the fallback rule holds.
Proposal: fix Complementary's water, then a tester-only switch on 26.2 (not a release) with the four packs.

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

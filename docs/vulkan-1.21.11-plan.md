# Velo's own Vulkan renderer for 1.21.11 (started 2026-11-29)

Owner's goal: fastest 1.21.11 client. Gate to beat on the benchmark scene (RTX 3060, 1920x1080, RD16):
772 FPS standing / 1388 flying (OneClient, Vulkan). Velo today: 487 / 1046 (OpenGL), 587 / 1202 (VulkanMod).

## Rules
- Own code against Minecraft's public renderer interfaces. No code from other renderers or clients
  (one rival is PolyForm Shield, Mojang's 26.x Vulkan backend is Mojang's code, VulkanMod is LGPL-3). Never name rivals.
- src/dev first, off by default, worktree ../velo-vk (branch vulkan-1.21.11) (the main tree holds uncommitted cosmetics). No commits unless asked.
- Hidden test runs only, one at a time, cleanup.sh after each. Sequential builds.

## Sizing (done 2026-11-29: no blocker found, NOT yet proven at runtime)
- Minecraft: GpuDevice 23 + CommandEncoder 20 + RenderPass 14 methods. Swap in at RenderSystem.initRenderer
  (creates net.minecraft.client.gl.GlBackend). Window: set GLFW_CLIENT_API = GLFW_NO_API before glfwCreateWindow
  (class net.minecraft.client.util.Window); GlBackend does glfwMakeContextCurrent + GL.createCapabilities.
- Sodium 0.8.14: its GL lives behind client/gl (RenderDevice 8, CommandList 20, DrawCommandList 4 methods, 7 uniform
  types, GlFence). Outside client/gl: GlContextInfo, NvidiaWorkarounds, SodiumConfigBuilder, DefaultShaderInterface,
  MinecraftMixin, GlStateManagerMixin, RenderSystemMixin. Sodium draws into the current target itself.
- Shaders (tested with the LWJGL 3.3.3 shaderc 1.21.11 matches): 85/87 compile to SPIR-V (vulkan 1.2, auto bind/map)
  after gl_VertexID->gl_VertexIndex, gl_InstanceID->gl_InstanceIndex, renaming the identifier `sampler`, and pipeline
  defines (USE_VERTEX_COMPRESSION, PORTAL_LAYERS). The other 2 are Sodium's terrain shaders (loose uniforms; 3.3.3 has
  no relaxed rules): write our own block / push-constant versions. Compiling is not working: the device must reflect
  each module (spvc) for block offsets and sampler bindings, and map GL clip space (depth -1..1, Y up) to Vulkan's.
  Prove one real shader end to end (compile, reflect, pipeline, draw) before calling M1 done.
- Direct GL elsewhere: Velo 2 classes (performance, rendering), IF 2 (framebuffer mixins), entityculling/waveycapes
  2 GUI classes each, Iris is GL-only (keep OpenGL when Iris is present).
- Bundle LWJGL 3.3.3 vulkan, shaderc, spvc, vma: about 5.9 MB shared + 3.7 MB Linux / 2.6 MB Windows natives.

## Before M1 code
- List every GL call outside the replaced backend by class (Minecraft client/gl + client/texture leaks, Sodium
  GlContextInfo / NvidiaWorkarounds / context-creation, MinecraftMixin, GlStateManagerMixin, Velo's 2 GL classes, IF,
  EntityCulling, WaveyCapes GUI) and gate them; add a debug guard that names the caller of any GL call without context.

## Milestones
- Right after M1: crude Sodium terrain pass FIRST (the real go/no-go); tell the owner early if it fails
- M1 window, device, swapchain, clear + present (behind a flag)
- M2 vanilla GUI and world without Sodium; pixel-compare with OpenGL (FrameDump / tour)
- M3 Sodium terrain on Velo's device
- M4 speed: push descriptors, frames in flight, present thread, fence polling, pooled staging, outline skip,
  entity vertex writing. Gate: beat the numbers above, drawn AND shown (~/.cache/velo-bench/rival)
- M5 safety: auto fallback to OpenGL after a failed start, OpenGL with Iris/GL-only mods/macOS, Doctor rule,
  launcher toggle; Windows / AMD / Intel through testers before anyone gets it by default

## Progress
- 2026-11-29 step 1 done: docs/gl-calls.md. Minecraft needs GL outside the replaced backend only in RenderSystem.flipFrame
  and Window.setVsync; Sodium's startup helpers + MinecraftMixin fence + terrain shader classes; IF 2 framebuffer
  mixins; Velo 3 spots.
- 2026-11-29 step 2 done (docs/step2-proof.png): vulkan/java/.../core (VkCore, ShaderTranslator, ShaderCompiler) +
  vulkan/tools (ShaderCheck: all 34 vanilla shader pairs translate+compile; Step2Proof: position_color drawn on a
  NO_API window). Design confirmed: targets keep OpenGL memory layout (no viewport flip, front face CLOCKWISE), depth
  remapped in the vertex shader, flip only at present. Needs -Dorg.lwjgl.system.stackSize=512 (NVIDIA extension list
  overflows LWJGL's 64 KB stack): set it early in-game (mixin plugin onLoad). No validation layer installed on this PC.
- Build wiring for the game (not done yet): in build.gradle.kts, for 1.21.11 dev builds only add
  vulkan/java to the dev source set plus LWJGL 3.3.3 vulkan/shaderc/vma (natives linux+windows) as include().
- Next (step 3 needs most of the device): VkGpuDevice / VkCommandEncoder / VkRenderPass implementing the 57 blaze3d
  methods behind -Dvelo.vulkan=true, swap in at RenderSystem.initRenderer, NO_API window hint, flipFrame/setVsync;
  then the Sodium device layer.
- 2026-11-29 evening, M1 + M2 working: in-game device in vulkan/java (net.veloclient.velo.vk: VkBoot, mc/*, mixin/*),
  compiled only into 1.21.11 dev builds, on with -Dvelo.vulkan=true. Title screen and a vanilla world (no Sodium) render
  correctly. Design: pass merging (hundreds of MC passes -> few vkCmdBeginRendering), buffer renaming into a scratch ring
  with write-back at submit, images always GENERAL, push-descriptor templates, SPIR-V + pipeline cache in
  <gameDir>/velo-vulkan, GL leftovers redirected by ASM after mixins (VkMixinPlugin). Test harness:
  vulkan/tools/build.sh + ~/.cache/velo-bench/rival/vk/hidden.sh (nested invisible KWin).
- 2026-11-30 night: M3 (Sodium) + M4 + most of M5 done.
  - Sodium 0.8.14 / 0.8.15-beta.1 terrain on our device (mc/Sodium*.java; its shaders read from the installed Sodium,
    loose uniforms -> block + push constants; multi-draw -> one indirect draw per region).
  - Speed work: pass merging by target texture, clears inside the instance, uniform "slots" instead of maps,
    present + submit on their own thread (single queue was faster than two), scratch ring in system RAM (CPU much
    faster than BAR), small GPU-read data in BAR; pipeline variants keyed by the (mutable) blend state - Gnetum edits it.
  - Bench (rival harness, world-gen scene, RTX 3060 1080p RD16), median of 3 alternating, gradle stopped:
    Velo Vulkan 955 standing / 1546 flying, OneClient 913 / 1495. Flying 1% low 433 vs 377; standing 1% low
    334 vs 371 (BEHIND - next target). Start to world 13 s vs 18 s.
  - Tours Vulkan vs OpenGL pixel-identical: HUD, pause (Gnetum on and off), R-Shift, locker (3D), world map, pack
    editor, post effects; resize/fullscreen/vsync/F3+T/GUI scale hold; EntityCulling/WaveyCapes settings screens open.
  - Safety: probe + start marker -> next start OpenGL (cleared after 600 frames or a normal close); Iris/macOS stay GL;
    launcher toggle uses it when the bundled 1.21.11 jar has it (gamejars/1.21.11.vulkan marker); Doctor rule.
  - Open: AMD / Intel / Windows untested (needs testers); Rewind export and Clips recording untested on Vulkan;
    other mods that call OpenGL directly end the game (Doctor offers OpenGL).
  - Harness: ~/.cache/velo-bench/rival/vk/{hidden,vkrun,bench,series,ab,tour}.sh, mont.py, res2.py.
- 2026-11-30 later:
  - Fixed: blend state in the pipeline variant key (Gnetum), crash on exit with the owner's mods (swapchain/surface
    destroyed before GLFW closes the display), mod settings screens calling GL11 (EntityCulling, WaveyCapes), Sodium
    programs dropped on a renderer rebuild.
  - Sync validation (-Dvelo.vulkan.validate=sync) found write-after-read in Sodium's arena copies (only writes were
    tracked) - reads are tracked now, plus a barrier after copyTextureToBuffer. Rerun: 0 messages over chestlook, hud,
    pause, gfxstress, locker, postfx, rshift, modconfigs on the owner's profile (copy).
  - Tour/test copies of a real profile need its crosshairs/ folder too (a missing one hid the crosshair on GL and
    Vulkan alike; fixed in HudManager: vanilla's crosshair shows when nothing is equipped).
- 2026-12-07: default on (owner). The renderer is in every 1.21.11 build and on without any flag; OpenGL instead, with the
  reason logged and in velo-renderer-status.txt (RendererStatus.current() for telemetry): the player's own choice
  (velo-renderer.txt: in-game Graphics API / launcher chip), macOS, OpenGL-only mods by id and any mod with direct GL
  calls (vk/boot/VkModScan; checked and allowed: sodium 0.8.14+, immediatelyfast, trender, velo-client), integrated /
  software / unlisted GPU, no Vulkan 1.3, earlier failure (client/util/VulkanState).
  26.2/26.3: "Default" = Vulkan from the first start under the same GPU rule (AutoVulkan + VulkanDefault*Mixin).
  Test switches: -Dvelo.vulkan.testFail=probe|start|lost|abort, -Dvelo.vulkan.anyGpu, -Dvelo.vulkan.ignoreMarker,
  -Dvelo.vulkan=false. Headless harness: ~/.cache/velo-bench/rival/vk/{def,def262}.sh.
  Never run on Windows hardware, AMD or Intel.

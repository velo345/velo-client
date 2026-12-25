package net.veloclient.velo.client.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Skips the Vulkan-only mixins on game versions without a Vulkan renderer (before 26.2), so the
 * shared mixin list stays the same for every version without logging "target not found" there.
 * 26.3 moved the renderer to {@code com.mojang.renderpearl}; the Vulkan mixins have a 26.3 branch
 * each. {@code ONLY_26_2} lists the dev-only probes that don't (barrier probes, surface timing).
 *
 * <p>Also skips the vanilla-terrain mixins when Sodium is installed (it always is with the Velo
 * launcher): Sodium replaces vanilla's chunk renderer, so those hooks would never run - and
 * {@code ChunkSlicePrepMixin} collided with Sodium's own wrap of {@code prepareChunkRenders}, which
 * logged an InvalidInjectionException on every launch.
 */
public final class VeloMixinPlugin implements IMixinConfigPlugin {

	// Ported to 26.3 on 2026-12-03 (same bytecode in the new package): fence poll, staged pool, glyph bulk (in-run A/B on
	// 26.3: +8% standing / +11% flying avg, 1% lows +35..55%). Threaded present and the third frame in flight stay 26.2-only:
	// on 26.3 they left the average flat and made the 1% lows worse in both A/B runs. Outline skip isn't needed there (26.3's
	// renderer skips empty outline frames itself).
	private static final Set<String> ONLY_26_2 = Set.of("VulkanBarrierProbeMixin", "VulkanPassBarrierMixin", "VulkanSurfaceProfileMixin",
			"VulkanThreadedSubmitMixin", "VulkanFramesInFlightMixin", "VulkanThreadedQueueMixin", "VulkanThreadedSubmissionMixin",
			"VulkanThreadedSurfaceMixin", "VulkanThreadedFrameMixin", "VulkanTexelViewCacheMixin", "VulkanTexelViewBufferMixin", "VulkanTexelViewTransientMixin", "TurboNameTagMeshMixin", "VulkanOutlineSkipMixin", "VulkanGuiDrawProfileMixin", "TurboSkyDeferMixin", "TurboSkyPipelineMixin");
	/** Patch vanilla's own terrain path, which Sodium replaces wholesale. */
	private static final Set<String> VANILLA_TERRAIN = Set.of("ChunkSlicePrepMixin", "SectionMeshSlotsMixin", "UberBufferSlotsMixin");

	/** Velo Turbo mixins with a 1.21.11 branch (2026-11-24): allowed there like on the Vulkan-era versions. */
	private static final Set<String> PORTED_1_21_11 = Set.of("TurboSodiumCacheCleanupMixin", "VulkanFrameProfileMixin",
			"TurboSodiumRegionUpdateMixin", "TurboSodiumSpriteMarksMixin", "TurboSodiumFlatMovingMixin", "TurboFarmItemTickMixin",
			"TurboFarmLightMixin", "TurboPacketHandleInvoker", "TurboPacketPacingMixin", "TurboPacketLightPacingMixin",
			"TurboFontPrepareMixin", "TurboFontStringMixin", "TurboFontWidthMixin", "TurboFontReloadMixin", "TurboEntityNameMemoMixin", "TurboEntityNameTagMixin",
			"TurboHudStateAccessor", "TurboHudWholeMixin", "TurboHudCanvasMixin", "TurboHudVignetteMixin", "TurboSodiumParticleCullMixin",
			"TurboSodiumParticleWriteMixin", "TurboEntityDisplayCullMixin", "TurboEntityVisFieldsMixin", "TurboEntityVisibilityMixin",
			"GpuCosmeticsMixin", "GpuCosmeticsLayerAccessor", "GpuCosmeticsSetupAccessor", "FenceBatchMixin", "FenceBatchFlipMixin",
			"TurboEntityModelMeshMixin", "TurboEntityPartAccessor", "TurboEntityHeldDrawMixin", "TurboEntityHeldMeshMixin", "TurboEntityBlockDisplayMixin",
			// 2026-12-05: shader packs on Velo's Vulkan (Sodium 0.8.15): face codes and the pack's shadow pass, as on 26.1
			"VeloFoliageSodiumMixin", "VeloFluidSodiumMixin", "VeloBlockRenderContextAccessor", "VeloShadowSodiumMixin", "VeloShadowTargetMixin",
			// Velo Shaders' screen passes: the extended Globals block
			"VeloShadersGlobalsMixin");
	/** GPU entities on 1.21.10 (2026-12-03). */
	private static final Set<String> PORTED_1_21_10 = Set.of("TurboEntityModelMeshMixin", "TurboEntityPartAccessor", "TurboEntityHeldDrawMixin", "TurboEntityHeldMeshMixin",
			"TurboEntityPhasesAccessor", "TurboEntityTargetAccessor", "TurboFontReloadMixin", "TurboEntityBlockDisplayMixin",
			// 2026-12-25: the 1.21.11 Turbo CPU paths
			"TurboFarmItemTickMixin", "TurboFarmLightMixin", "TurboPacketHandleInvoker", "TurboPacketPacingMixin", "TurboPacketLightPacingMixin", "TurboFontPrepareMixin", "TurboFontWidthMixin", "TurboEntityNameMemoMixin", "TurboEntityNameTagMixin", "TurboEntityDisplayCullMixin", "TurboFontStringMixin");
	/** GPU entities on 26.1 (2026-12-02) and GPU block displays (2026-12-03): its mixins count as Vulkan-era there. */
	private static final Set<String> PORTED_26_1 = Set.of("TurboEntityModelMeshMixin", "TurboEntityPartAccessor", "TurboEntityHeldDrawMixin", "TurboEntityHeldMeshMixin",
			"TurboEntityTypeAccessor", "TurboEntitySetupAccessor", "TurboFontReloadMixin", "TurboEntityBlockDisplayMixin",
			"TurboEntityBlockDisplayStateMixin", "TurboEntityBlockDisplayCaptureMixin",
			// 2026-12-03: the 26.2 Turbo CPU paths with the same Mojmap targets on 26.1 (entity visibility reuse, display cull, name memo,
			// font prepare, bulk glyphs, packet pacing, farm items/light, particles, explosion merging); the HUD ones target 26.2's Hud class
			"TurboEntityVisibilityMixin", "TurboEntityVisFieldsMixin", "TurboEntityDisplayCullMixin", "TurboEntityNameMemoMixin",
			"TurboEntityNameTagMixin", "TurboFontPrepareMixin", "TurboFontStringMixin", "TurboFontWidthMixin", "TurboGlyphBulkMixin", "TurboGlyphFormatAccessor", "TurboGlyphInfoAccessor",
			"TurboPacketPacingMixin", "TurboPacketLightPacingMixin", "TurboPacketHandleInvoker", "TurboFarmItemTickMixin",
			"TurboFarmLightMixin", "TurboItemAtlasMixin", "TurboItemAtlasEndMixin", "TurboPipEntityMixin", "TurboParticleLayerCacheMixin", "TurboParticleReuseMixin",
			"TurboExplosionMergeMixin",
			// 2026-12-05: shader packs on 26.1 need the face codes in Sodium 0.8's vertices (same BlockRenderer/DefaultFluidRenderer shape)
			"VeloFoliageSodiumMixin", "VeloFluidSodiumMixin", "VeloBlockRenderContextAccessor",
			// and its shadow program: Sodium 0.8's meshes once more (RenderSectionManager.renderLayer, DefaultChunkRenderer batches)
			"VeloShadowSodiumMixin", "VeloShadowTargetMixin",
			// Velo Shaders' screen passes: the extended Globals block
			"VeloShadersGlobalsMixin");

	private static final Set<String> DROPPED = Set.of(System.getProperty("velo.dropMixins", "").split(","));

	private boolean hasVulkan;
	private boolean renderPearl;
	private boolean sodium;
	private boolean mc1211;
	private boolean mc261;
	private boolean mc12110;

	@Override
	public void onLoad(String mixinPackage) {
		ClassLoader loader = VeloMixinPlugin.class.getClassLoader();
		renderPearl = loader.getResource("com/mojang/renderpearl/backend/vulkan/VulkanDevice.class") != null;
		hasVulkan = renderPearl || loader.getResource("com/mojang/blaze3d/vulkan/VulkanDevice.class") != null;
		sodium = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
		mc1211 = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
				.map(m -> m.getMetadata().getVersion().getFriendlyString().equals("1.21.11")).orElse(false);
		mc12110 = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
				.map(m -> m.getMetadata().getVersion().getFriendlyString().equals("1.21.10")).orElse(false);
		mc261 = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
				.map(m -> m.getMetadata().getVersion().getFriendlyString().equals("26.1")).orElse(false);
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		String simpleName = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
		// Frame-wait log (macOS present experiment): measurement hooks that exist only in a run the launcher asked for
		if (simpleName.startsWith("MacPresent")) {
			return Boolean.getBoolean("velo.macPresentStats");
		}
		// frame times for the dev FPS bench, on every version
		if (simpleName.equals("VulkanFrameProfileMixin")
				&& (System.getProperty("velo.benchRecordTicks") != null || System.getProperty("velo.benchMove") != null)) {
			return true;
		}
		// the Turbo rules below read "Vulkan era" - a mixin ported to 1.21.11 counts as that there
		boolean hasVulkan = this.hasVulkan || mc1211 && PORTED_1_21_11.contains(simpleName) || mc261 && PORTED_26_1.contains(simpleName)
				|| mc12110 && PORTED_1_21_10.contains(simpleName);
		if ((simpleName.equals("TurboEntityTypeAccessor") || simpleName.equals("TurboEntitySetupAccessor")) && !mc261) {
			return false;
		}
		// Shader packs' screen passes on Velo's Vulkan renderer (26.1, 1.21.11)
		if (simpleName.equals("VkPackFramesMixin") && !mc261 && !mc1211) {
			return false;
		}
		if (simpleName.equals("VkPackSkyMixin") && !mc1211) {
			return false;
		}
		// the render-type group invoker belongs to the 26.2+ capture redirect (26.1 captures in BlockFeatureRenderer)
		if (simpleName.equals("TurboEntityBlockDisplayGroupInvoker") && (mc261 || mc1211 || mc12110)) {
			return false;
		}
		if ((simpleName.equals("TurboEntityPhasesAccessor") || simpleName.equals("TurboEntityTargetAccessor")) && !mc12110) {
			return false;
		}
		if (sodium && VANILLA_TERRAIN.contains(simpleName)) {
			return false;
		}
		// Instant Play's hidden window: VulkanMod replaces the window code it hooks (an @Overwrite), and Mixin then refuses
		// the hook - the game didn't start at all for VulkanMod players (VELO-211, 11 crashes). Without it the game just
		// isn't kept hidden.
		if ((simpleName.equals("ParkedWindowMixin") || simpleName.equals("ParkedShowWindowMixin"))
				&& net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vulkanmod")) {
			return false;
		}
		if (renderPearl && ONLY_26_2.contains(simpleName)) {
			return false;
		}
		// GPU cosmetics: the Vulkan-era renderers (26.2 and 26.3) and 1.21.11.
		if (simpleName.startsWith("FenceBatch") && (!mc1211 || Boolean.getBoolean("velo.noFenceBatch"))) {
			return false;
		}
		if ((simpleName.equals("GpuCosmeticsLayerAccessor") || simpleName.equals("GpuCosmeticsSetupAccessor")) && !mc1211) {
			return false;
		}
		if (simpleName.startsWith("GpuCosmetics") && !hasVulkan) {
			return false;
		}
		// Velo Shaders: the Vulkan versions (26.2 and 26.3).
		if ((simpleName.startsWith("VeloShaders") || simpleName.startsWith("VeloShadow") || simpleName.startsWith("VeloSodium")
				|| simpleName.startsWith("VeloFoliage") || simpleName.startsWith("VeloBlockRender") || simpleName.startsWith("VeloFluid"))
				&& !hasVulkan) {
			return false;
		}
		// The shadow pass lives in Sodium's renderer.
		if ((simpleName.startsWith("VeloShadow") || simpleName.startsWith("VeloSodium") || simpleName.startsWith("VeloFoliage")
				|| simpleName.startsWith("VeloBlockRender") || simpleName.startsWith("VeloFluid")) && !sodium) {
			return false;
		}
		if ((simpleName.equals("TurboTerrainShaderSodiumMixin") || simpleName.equals("TurboTerrainOrderMixin")
				|| simpleName.startsWith("TurboTerrainOcclusion") || simpleName.startsWith("TurboPlant") || simpleName.startsWith("TurboBatchSize")) && !sodium) {
			return false;
		}
		// Sodium 0.9 loads its shaders through the game, its own loader is gone: nothing to hook, no warning about it
		if (simpleName.equals("TurboTerrainShaderSodiumMixin") && net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("sodium")
				.flatMap(mod -> mod.findPath("net/caffeinemc/mods/sodium/client/gl/shader/ShaderLoader.class")).isEmpty()) {
			return false;
		}
		// Velo Turbo culling that reads Sodium's section tree: Vulkan-era versions with Sodium only.
		if (simpleName.startsWith("TurboSodium") && !(sodium && hasVulkan)) {
			return false;
		}
		// dev A/B across runs: -Dvelo.dropMixins=Name,Name leaves these Velo mixins out
		if (DROPPED.contains(simpleName)) {
			return false;
		}
		// the particle culling bypass only pays when Particle Core's wrapper is there to skip
		if (simpleName.equals("TurboParticleCullFastMixin")
				&& !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("particle_core")) {
			return false;
		}
		if (simpleName.startsWith("TurboFarm") && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("TurboPacket") && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("TurboEntity") && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("TurboSky") && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("SkyboxFrame") && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("TurboFont") && !hasVulkan) {
			return false;
		}
		// animated GUI item atlas + GUI entity preview: GuiItemAtlas / PictureInPictureRenderer exist on 26.1+
		if ((simpleName.startsWith("TurboItemAtlas") || simpleName.equals("TurboPipEntityMixin")) && !hasVulkan) {
			return false;
		}
		if (simpleName.startsWith("TurboHud") && !hasVulkan) {
			return false;
		}
		// Fewer chunk searches: Sodium up to 0.8 searches on the render thread; 0.9 does it on another one already.
		if (simpleName.startsWith("SearchPacing") && (!sodium || net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("sodium")
				.flatMap(mod -> mod.findPath("net/caffeinemc/mods/sodium/client/render/chunk/async/CullTask.class")).isPresent())) {
			return false;
		}
		return hasVulkan || !mixinClassName.contains(".Vulkan");
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}

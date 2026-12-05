package net.veloclient.velo.client.modules.rendering;

/**
 * Velo Shaders' two screen passes, called from VeloShadersPostMixin: the light chain (shadows, AO, coloured light,
 * clouds, rays - needs the world's depth, so it runs right after the world, before the hand) and the grade chain
 * (bloom, exposure/contrast/saturation, tint, vignette - after the hand, before the entity outline and the GUI).
 */
//? if >=26.2 {
/*public final class VeloShaderPasses {

	private static final net.minecraft.resources.Identifier GRADE_CHAIN = net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders");
	// Low: the grade without the bloom passes
	private static final net.minecraft.resources.Identifier GRADE_CHAIN_LOW = net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_low");
	// One light chain per quality (Low/Medium/High/Ultra): the buffers' resolutions live in the chain files.
	private static final net.minecraft.resources.Identifier[] LIGHT_CHAINS = {
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_low"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_medium"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_ultra")};
	private static boolean failed;
	private static boolean missingLogged;
	private static boolean entityShadowsFailed;

	private VeloShaderPasses() {
	}

	// A shader pack's screen passes (dev-only Shader Packs module): runs instead of Velo Shaders' light pass when set.
	public interface PackHook {
		// true when the pack drew this frame
		boolean render(com.mojang.blaze3d.pipeline.RenderTarget main);

		// after the hand is drawn (the pack's composite passes run there); called again before the GUI, a no-op then
		default void afterHand(com.mojang.blaze3d.pipeline.RenderTarget main) {
		}
	}

	public static volatile PackHook packHook;

	// VELO-253 (26.2): the level's depth, copied right before the always-on-top gizmo pass clears it (VeloShadersDepthKeepMixin)
	public static com.mojang.blaze3d.pipeline.RenderTarget keptDepth;
	public static boolean depthKept;

	// true while a screen pass reads the level's depth after the level is drawn (Velo Shaders' light pass or a pack)
	public static boolean needsLevelDepth() {
		return packHook != null || (!failed && VeloShadersModule.lightActive());
	}

	public static void afterHand(com.mojang.blaze3d.pipeline.RenderTarget main) {
		PackHook hook = packHook;
		if (hook != null) {
			hook.afterHand(main);
		}
	}

	public static void light(net.minecraft.client.renderer.feature.FeatureRenderDispatcher features,
			net.minecraft.client.renderer.state.GameRenderState gameState, com.mojang.blaze3d.pipeline.RenderTarget main,
			com.mojang.blaze3d.resource.CrossFrameResourcePool pool) {
		if (depthKept) {
			// gizmos drawn through walls cleared the depth: the screen passes get the level's depth back
			depthKept = false;
			try {
				main.copyDepthFrom(keptDepth);
			} catch (RuntimeException e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("Velo Shaders: restoring the level depth failed", e);
			}
		}
		PackHook hook = packHook;
		if (hook != null && hook.render(main)) {
			return;
		}
		if (failed || !VeloShadersModule.lightActive()) {
			return;
		}
		// The light chain samples the shadow maps by name: they have to exist before the chain loads.
		VeloShadowMap.target();
		VeloShadowMap.nearTarget();
		if (!entityShadowsFailed && VeloShadersModule.entityShadowsActive() && VeloShadowMap.valid) {
			try {
				VeloShadowEntities.render(features, gameState.levelRenderState,
						net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
			} catch (Throwable t) {
				entityShadowsFailed = true;
				VeloShadowEntities.disabled = true;
				net.veloclient.velo.VeloClient.LOGGER.error("Velo Shaders: entity shadows failed - off for this session", t);
			}
		}
		net.minecraft.resources.Identifier chain = LIGHT_CHAINS[Math.min(VeloShadersModule.qualityLevel(), 3)];
		// a pack from before the quality chains existed (only the High chain) still works
		process(VeloShaderCompat.postChainLoaded(chain) ? chain : LIGHT_CHAINS[2], main, pool);
	}

	// true while afterHand() is called from grade() (the hand inject didn't run this frame) - pack diagnostics
	public static boolean afterHandFallback;

	public static void grade(com.mojang.blaze3d.pipeline.RenderTarget main, com.mojang.blaze3d.resource.CrossFrameResourcePool pool) {
		afterHandFallback = true;
		try {
			afterHand(main);
		} finally {
			afterHandFallback = false;
		}
		if (failed || !VeloShadersModule.postActive()) {
			return;
		}
		boolean low = VeloShadersModule.qualityLevel() == 0 && VeloShaderCompat.postChainLoaded(GRADE_CHAIN_LOW);
		// Low: no bloom, so the grade is one draw straight into the frame (no chain, no blit back)
		if (low && VeloDirectGrade.run(main)) {
			return;
		}
		process(low ? GRADE_CHAIN_LOW : GRADE_CHAIN, main, pool);
	}

	private static void process(net.minecraft.resources.Identifier id, com.mojang.blaze3d.pipeline.RenderTarget main,
			com.mojang.blaze3d.resource.CrossFrameResourcePool pool) {
		// Never ask for a chain the shader manager hasn't loaded: vanilla treats the failed lookup as a broken
		// resource pack - turning the shaders on in-game failed the reload and dropped every selected pack.
		if (!VeloShaderCompat.postChainLoaded(id)) {
			return;
		}
		try {
			var chain = net.minecraft.client.Minecraft.getInstance().getShaderManager().getPostChain(id,
					net.minecraft.client.renderer.LevelTargetBundle.MAIN_TARGETS);
			if (chain != null) {
				chain.process(main, pool);
			} else if (!missingLogged) {
				missingLogged = true;
				net.veloclient.velo.VeloClient.LOGGER.warn("Velo Shaders: post chain {} not loaded - is the pack selected?", id);
			}
		} catch (Throwable t) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.error("Velo Shaders: post pass failed - turned off for this session", t);
		}
	}
}
*///?} else if >=26.1 {
/*// 26.1: Velo Shaders' screen passes (grade, and the light chain without the sun shadow map - VeloShadersModule.SCREEN_PASSES_ONLY)
// and a shader pack's screen passes on Velo's Vulkan renderer, from VkPackFramesMixin
public final class VeloShaderPasses {

	private static final net.minecraft.resources.Identifier GRADE_CHAIN = net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders");
	private static final net.minecraft.resources.Identifier GRADE_CHAIN_LOW = net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_low");
	private static final net.minecraft.resources.Identifier[] LIGHT_CHAINS = {
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_low"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_medium"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light"),
			net.minecraft.resources.Identifier.withDefaultNamespace("velo_shaders_light_ultra")};
	private static final com.mojang.blaze3d.resource.CrossFrameResourcePool POOL = new com.mojang.blaze3d.resource.CrossFrameResourcePool(3);
	private static boolean failed;
	private static boolean missingLogged;

	private VeloShaderPasses() {
	}

	public interface PackHook {
		boolean render(com.mojang.blaze3d.pipeline.RenderTarget main);

		default void afterHand(com.mojang.blaze3d.pipeline.RenderTarget main) {
		}
	}

	public static volatile PackHook packHook;
	public static boolean afterHandFallback;

	public static boolean needsLevelDepth() {
		return packHook != null || (!failed && VeloShadersModule.lightActive());
	}

	// right after the level (before the hand)
	public static void light(com.mojang.blaze3d.pipeline.RenderTarget main) {
		PackHook hook = packHook;
		if (hook != null && hook.render(main)) {
			return;
		}
		if (failed || !VeloShadersModule.lightActive()) {
			return;
		}
		net.minecraft.resources.Identifier chain = LIGHT_CHAINS[Math.min(VeloShadersModule.qualityLevel(), 3)];
		process(VeloShaderCompat.postChainLoaded(chain) ? chain : LIGHT_CHAINS[2], main);
	}

	public static void afterHand(com.mojang.blaze3d.pipeline.RenderTarget main) {
		PackHook hook = packHook;
		if (hook != null) {
			hook.afterHand(main);
		}
	}

	// before the entity outline and the GUI: catches a frame whose hand hook didn't run, then the grade
	public static void grade(com.mojang.blaze3d.pipeline.RenderTarget main) {
		afterHandFallback = true;
		try {
			afterHand(main);
		} finally {
			afterHandFallback = false;
		}
		if (!failed && VeloShadersModule.postActive()) {
			boolean low = VeloShadersModule.qualityLevel() == 0 && VeloShaderCompat.postChainLoaded(GRADE_CHAIN_LOW);
			process(low ? GRADE_CHAIN_LOW : GRADE_CHAIN, main);
		}
		POOL.endFrame();
	}

	private static void process(net.minecraft.resources.Identifier id, com.mojang.blaze3d.pipeline.RenderTarget main) {
		// never ask for a chain the shader manager hasn't loaded (a failed lookup counts as a broken resource pack)
		if (!VeloShaderCompat.postChainLoaded(id)) {
			return;
		}
		try {
			var chain = net.minecraft.client.Minecraft.getInstance().getShaderManager().getPostChain(id,
					net.minecraft.client.renderer.LevelTargetBundle.MAIN_TARGETS);
			if (chain != null) {
				chain.process(main, POOL);
			} else if (!missingLogged) {
				missingLogged = true;
				net.veloclient.velo.VeloClient.LOGGER.warn("Velo Shaders: post chain {} not loaded - is the pack selected?", id);
			}
		} catch (Throwable t) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.error("Velo Shaders: post pass failed - turned off for this session", t);
		}
	}
}
*///?} else if >=1.21.11 {
// 1.21.11: as on 26.1 (Yarn names) - Velo Shaders' screen passes, and a shader pack's on Velo's Vulkan renderer
public final class VeloShaderPasses {

	private static final net.minecraft.util.Identifier GRADE_CHAIN = net.minecraft.util.Identifier.ofVanilla("velo_shaders");
	private static final net.minecraft.util.Identifier GRADE_CHAIN_LOW = net.minecraft.util.Identifier.ofVanilla("velo_shaders_low");
	private static final net.minecraft.util.Identifier[] LIGHT_CHAINS = {
			net.minecraft.util.Identifier.ofVanilla("velo_shaders_light_low"),
			net.minecraft.util.Identifier.ofVanilla("velo_shaders_light_medium"),
			net.minecraft.util.Identifier.ofVanilla("velo_shaders_light"),
			net.minecraft.util.Identifier.ofVanilla("velo_shaders_light_ultra")};
	private static final net.minecraft.client.util.memory.ObjectPool POOL = new net.minecraft.client.util.memory.ObjectPool(3);
	private static boolean failed;
	private static boolean missingLogged;

	private VeloShaderPasses() {
	}

	public interface PackHook {
		boolean render(net.minecraft.client.gl.Framebuffer main);

		default void afterHand(net.minecraft.client.gl.Framebuffer main) {
		}
	}

	public static volatile PackHook packHook;
	public static boolean afterHandFallback;

	public static boolean needsLevelDepth() {
		return packHook != null || (!failed && VeloShadersModule.lightActive());
	}

	// right after the level (before the hand)
	public static void light(net.minecraft.client.gl.Framebuffer main) {
		PackHook hook = packHook;
		if (hook != null && hook.render(main)) {
			return;
		}
		if (failed || !VeloShadersModule.lightActive()) {
			return;
		}
		net.minecraft.util.Identifier chain = LIGHT_CHAINS[Math.min(VeloShadersModule.qualityLevel(), 3)];
		process(VeloShaderCompat.postChainLoaded(chain) ? chain : LIGHT_CHAINS[2], main);
	}

	public static void afterHand(net.minecraft.client.gl.Framebuffer main) {
		PackHook hook = packHook;
		if (hook != null) {
			hook.afterHand(main);
		}
	}

	// before the entity outline and the GUI: catches a frame whose hand hook didn't run, then the grade
	public static void grade(net.minecraft.client.gl.Framebuffer main) {
		afterHandFallback = true;
		try {
			afterHand(main);
		} finally {
			afterHandFallback = false;
		}
		if (!failed && VeloShadersModule.postActive()) {
			boolean low = VeloShadersModule.qualityLevel() == 0 && VeloShaderCompat.postChainLoaded(GRADE_CHAIN_LOW);
			process(low ? GRADE_CHAIN_LOW : GRADE_CHAIN, main);
		}
		POOL.decrementLifespan();
	}

	private static void process(net.minecraft.util.Identifier id, net.minecraft.client.gl.Framebuffer main) {
		// never ask for a chain the shader loader hasn't loaded (a failed load counts as a broken resource pack)
		if (!VeloShaderCompat.postChainLoaded(id)) {
			return;
		}
		try {
			var chain = net.minecraft.client.MinecraftClient.getInstance().getShaderLoader().loadPostEffect(id,
					net.minecraft.client.render.DefaultFramebufferSet.MAIN_ONLY);
			if (chain != null) {
				chain.render(main, POOL);
			} else if (!missingLogged) {
				missingLogged = true;
				net.veloclient.velo.VeloClient.LOGGER.warn("Velo Shaders: post chain {} not loaded - is the pack selected?", id);
			}
		} catch (Throwable t) {
			failed = true;
			net.veloclient.velo.VeloClient.LOGGER.error("Velo Shaders: post pass failed - turned off for this session", t);
		}
	}
}
//?} else {
/*public final class VeloShaderPasses {

	private VeloShaderPasses() {
	}
}
*///?}

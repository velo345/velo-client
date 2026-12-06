package net.veloclient.velo.client.modules.rendering;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.PostEffectProcessor;
import net.minecraft.client.render.DefaultFramebufferSet;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom Skybox: a panorama replaces the sky - a few built-in presets, or any picture you import (a 2:1 panorama or a
 * 4:3 cube-map cross; both are turned into a 4096x2048 panorama and kept in .velo-client/skyboxes). It's a screen pass
 * right after the world, before the hand (the depth buffer is cleared for the hand): every pixel nothing was drawn on is
 * the sky, so terrain, clouds, water and entities stay in front at any render distance. The camera axes and settings
 * reach the shader through a 14x1 texture rewritten each frame (post effects can't change uniforms after loading).
 *
 * <p>26.2+ for now (SkyboxFrameMixin hooks the level render there). Fails safe: a render error turns it off for the
 * session.
 */
public final class SkyboxModule extends AbstractModule implements Configurable {

	//? if >=26.3 {
	/*private static final Identifier EFFECT = Identifier.of("velo-client", "skybox_spirv");
	private static final Identifier DIRECT = Identifier.of("velo-client", "skybox_direct_spirv");
	*///?} else {
	private static final Identifier EFFECT = Identifier.of("velo-client", "skybox");
	private static final Identifier DIRECT = Identifier.of("velo-client", "skybox_direct");
	//?}
	private static final Identifier SKY_ID = Identifier.of("velo-client", "textures/effect/skybox.png");
	private static final Identifier PARAMS_ID = Identifier.of("velo-client", "textures/effect/skybox_params.png");
	private static final int W = 4096;
	private static final int H = 2048;
	/** Built in: name -> file under assets/velo-client/textures/skybox. */
	private static final Map<String, String> PRESETS = new LinkedHashMap<>();
	/** How many stars the shader draws over each preset (file -> 0..1); imported pictures get none (they bring their own). */
	private static final Map<String, Double> STARS = new java.util.HashMap<>();

	static {
		PRESETS.put("Starry Night", "starry_night");
		PRESETS.put("Deep Space", "deep_space");
		PRESETS.put("Velo Nebula", "velo_nebula");
		PRESETS.put("Aurora", "aurora");
		PRESETS.put("Crimson Dusk", "crimson_dusk");
		PRESETS.put("Sunset Glow", "sunset_glow");
		PRESETS.put("Cotton Candy", "cotton_candy");
		PRESETS.put("Pastel Day", "pastel_day");
		STARS.put("starry_night", 1.0);
		STARS.put("deep_space", 1.0);
		STARS.put("velo_nebula", 0.8);
		STARS.put("aurora", 0.85);
		STARS.put("crimson_dusk", 0.55);
		STARS.put("sunset_glow", 0.2);
		STARS.put("cotton_candy", 0.25);
	}

	//? if <26.1 {
	//? if <1.21.5 {
	/*private static final Object POOL = null;
	*///?} else {
	private static final net.minecraft.client.util.memory.ObjectPool POOL = new net.minecraft.client.util.memory.ObjectPool(3);
	//?}
	//?} else {
	/*private static final com.mojang.blaze3d.resource.CrossFrameResourcePool POOL = new com.mojang.blaze3d.resource.CrossFrameResourcePool(3);
	*///?}

	private static SkyboxModule instance;
	private static PostEffectProcessor processor;
	private static NativeImageBackedTexture skyTexture;
	private static NativeImageBackedTexture paramsTexture;
	private static volatile boolean broken;
	/** A decoded panorama (ARGB, W x H) waiting to be uploaded on the render thread. */
	private static volatile int[] pending;
	private static String loadedSky;
	private static volatile String importStatus = "";
	private static final String NONE = "None";
	private static final String SHOW_ALWAYS = "Always";
	private static final String SHOW_NIGHT = "Night Only";
	private static final String SHOW_DAY = "Day Only";
	/** The loaded panorama's average colour along the horizon (RGB), -1 = not known yet. */
	private static volatile int horizonRgb = -1;

	private String sky = "Starry Night";
	private double opacity = 1.0;
	private double rotation = 0;
	private double spin = 0;
	private boolean keepSunMoon = true;
	private boolean darkerAtNight = true;
	private boolean overworldOnly = true;
	private double brightness = 1.0;
	private double stars = 1.0;
	/** Multiplied into the panorama (RGB). */
	private int tint = 0xFFFFFF;
	/** 0 = grey, 1 = as painted, 2 = twice as colourful. */
	private double saturation = 1.0;
	/** How bright the panorama stays at midnight with "Darker At Night". */
	private double nightBrightness = 0.28;
	/** {@link #SHOW_ALWAYS}, or only at night / by day (vanilla's sky the rest of the time, fading over at dusk and dawn). */
	private String show = SHOW_ALWAYS;
	/** Another skybox for the night ({@link #NONE} = the same one all day). */
	private String nightSky = NONE;
	/** With "Overworld Only" off: the other dimensions, each on its own. */
	private boolean inNether = true;
	private boolean inEnd = true;
	/** The world's fog takes the colour of the panorama's horizon, so far terrain fades into the skybox. */
	private boolean fogFromSky;

	public SkyboxModule() {
		super("custom-skybox", "Custom Skybox", "Replace the sky with a panorama: built-in presets or any picture you import. Terrain, clouds and water stay in front.",
				ModuleCategory.RENDERING, SafetyTag.ALWAYS_SAFE, false);
		instance = this;
		//? if >=26.2 {
		/*// Drawn before the world: right after vanilla's sky, at the start of the main pass. Terrain, clouds, water, entities,
		// text (Lyrics) and particles are all drawn over it afterwards - no depth test needed, so nothing can end up behind
		// the sky (clouds did with Fabulous, where they never reach the main depth buffer), and at full opacity it's one
		// pass straight into the frame instead of a full-screen copy there and back.
		net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.START_MAIN.register(context -> {
			earlyRan = true;
			SkyboxModule m = instance;
			if (m != null && m.isEnabled() && !broken) {
				if (m.shownOpacity() >= 0.999 && farCapable()) {
					m.applyMode(MODE_FAR);   // drawn after the solid world, only where it shows (drawFar)
				} else {
					m.apply(m.shownOpacity() >= 0.999);
				}
			}
		});
		*///?} else if >=1.21.10 {
		// 1.21.10 / 1.21.11: Fabric's world render event at the start of the main pass - same spot, same direct pass
		net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.START_MAIN.register(context -> {
			earlyRan = true;
			SkyboxModule m = instance;
			if (m != null && m.isEnabled() && !broken) {
				if (m.shownOpacity() >= 0.999 && farCapable()) {
					m.applyMode(MODE_FAR);   // drawn after the solid world, only where it shows (drawFar)
				} else {
					m.apply(m.shownOpacity() >= 0.999);
				}
			}
		});
		// 1.21.11: the far-plane sky right before anything translucent (water, clouds) - after terrain and entities
		//? if <26.1 {
		net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.BEFORE_TRANSLUCENT.register(context -> drawFar());
		//?}
		//?}
	}

	/**
	 * True when the skybox covers the whole sky this frame (on, full opacity, right dimension): vanilla's sky pass is then
	 * skipped (TurboSkyDeferMixin) - it was drawn and then painted over completely, every frame (owner 2026-11-28:
	 * "mit Skybox fast 200 FPS weniger"). The sun / moon angle is captured in vanilla's extract step, which still runs.
	 */
	public static boolean replacesSky() {
		SkyboxModule m = instance;
		return m != null && m.isEnabled() && !broken && m.shownOpacity() >= 0.999 && m.activeHere();
	}

	/** The early pass (start of the main pass) ran this frame - the after-the-world fallback then skips. */
	private static boolean earlyRan;

	/**
	 * After the whole world (SkyboxFrameMixin): only when the early pass didn't run this frame (a renderer that skips the
	 * Fabric terrain events), so there's always a sky.
	 */
	public static void afterLevel() {
		if (farReady) {
			// prepared for the far-plane draw, but the hook after the solid world didn't run: the depth-tested pass instead
			farReady = false;
			earlyRan = false;
			applyIfActive();
			return;
		}
		if (earlyRan) {
			earlyRan = false;
			return;
		}
		applyIfActive();
	}

	// ---- Far-plane sky (26.2 Vulkan, 2026-11-28, owner: "mit Skybox 200 FPS weniger - Texture Packs haben das nicht") ----
	// The direct pass painted all 3.5 million pixels of a 1440p frame with the sky shader before the world, and terrain then
	// covered most of them (bench at 2560x1400: 819 -> 690 FPS). Like a resource-pack sky (drawn in the sky pass, covered for
	// free), it now runs after the solid world inside the main pass: one full-screen triangle on the far plane with a depth
	// test, so the GPU only shades pixels nothing was drawn on. Water, clouds and particles still blend over it.

	private static final int MODE_EFFECT = 0;
	private static final int MODE_DIRECT = 1;
	private static final int MODE_FAR = 2;
	/** Textures and parameters are ready for {@link #drawFar} this frame. */
	private static boolean farReady;
	private static boolean farLogged;

	private static void logFar() {
		if (!farLogged) {
			farLogged = true;
			VeloClient.LOGGER.info("Custom Skybox: far-plane sky active (drawn only where the sky shows)");
		}
	}

	private static boolean farCapable() {
		//? if >=26.2 && <26.3 {
		/*try {
			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			// reversed Z (cleared depth 0) is what the far-plane test relies on: the Vulkan backend; Velo Shaders draw their own sky
			if (device == null || VeloShadersModule.active()) {
				return false;
			}
			String backend = device.getDeviceInfo().backendName();
			if ("vulkan".equalsIgnoreCase(backend)) {
				return true;
			}
			// OpenGL: the same reversed Z when the driver has clip control (26.2's GlDevice turns it on then) - not otherwise
			return "opengl".equalsIgnoreCase(backend) && glClipControl();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
		*///?} else if >=1.21.11 && <26.1 {
		// 1.21.11 (OpenGL, normal depth): the far-plane triangle at depth 1. Iris draws its own sky - the old pass there.
		return !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")
				&& !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vulkanmod");
		//?} else {
		/*return false;
		*///?}
	}

	private static Boolean clipControl;

	/** Whether the OpenGL context has ARB_clip_control (asked once, only on the OpenGL backend). */
	private static boolean glClipControl() {
		if (clipControl == null) {
			var caps = org.lwjgl.opengl.GL.getCapabilities();
			clipControl = caps != null && caps.GL_ARB_clip_control;
		}
		return clipControl;
	}

	//? if >=26.2 && <26.3 {
	/*private static com.mojang.blaze3d.pipeline.RenderPipeline farPipeline;

	// After the solid world, inside the main pass (TurboSkyDeferMixin): the sky where no terrain / entity was drawn.
	public static void drawFar() {
		if (!farReady) {
			return;
		}
		farReady = false;
		try {
			var client = net.minecraft.client.Minecraft.getInstance();
			var target = client.gameRenderer.mainRenderTarget();
			var skyTex = client.getTextureManager().getTexture(SKY_ID);
			var paramsTex = client.getTextureManager().getTexture(PARAMS_ID);
			if (target == null || skyTex == null || paramsTex == null || target.getDepthTextureView() == null) {
				applyIfActive();
				return;
			}
			if (farPipeline == null) {
				farPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.minecraft.client.renderer.RenderPipelines.POST_PROCESSING_SNIPPET)
						.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "skybox_far"))
						.withVertexShader(net.minecraft.resources.Identifier.withDefaultNamespace("core/screenquad"))
						.withFragmentShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "post/velo_skybox_direct"))
						.withBindGroupLayout(com.mojang.blaze3d.pipeline.BindGroupLayout.builder().withSampler("SkySampler").withSampler("ParamsSampler").build())
						// the triangle sits at clip z 0 = depth 0 = the far plane (reversed Z): passes only where the depth is still clear
						.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.GREATER_THAN_OR_EQUAL, false))
						.build();
			}
			var samplers = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
			try (var pass = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Velo skybox (far plane)",
					target.getColorTextureView(), java.util.Optional.empty(), target.getDepthTextureView(), java.util.OptionalDouble.empty())) {
				pass.setPipeline(farPipeline);
				pass.bindTexture("SkySampler", skyTex.getTextureView(), samplers.getClampToEdge(com.mojang.blaze3d.textures.FilterMode.LINEAR));
				pass.bindTexture("ParamsSampler", paramsTex.getTextureView(), samplers.getClampToEdge(com.mojang.blaze3d.textures.FilterMode.NEAREST));
				pass.draw(3, 1, 0, 0);
			}
			logFar();
		} catch (Throwable t) {
			broken = true;
			VeloClient.LOGGER.error("Custom Skybox (far plane) failed - turning it off for this session", t);
		}
	}
	*///?} else if >=1.21.11 && <26.1 {
	private static com.mojang.blaze3d.pipeline.RenderPipeline farPipeline;

	/** Before the translucent world (Fabric BEFORE_TRANSLUCENT): the sky where no terrain / entity was drawn. */
	public static void drawFar() {
		if (!farReady) {
			return;
		}
		farReady = false;
		try {
			MinecraftClient client = MinecraftClient.getInstance();
			var target = client.getFramebuffer();
			var skyTex = client.getTextureManager().getTexture(SKY_ID);
			var paramsTex = client.getTextureManager().getTexture(PARAMS_ID);
			if (target == null || skyTex == null || paramsTex == null || target.getDepthAttachmentView() == null) {
				applyIfActive();
				return;
			}
			if (farPipeline == null) {
				farPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(net.minecraft.client.gl.RenderPipelines.POST_EFFECT_PROCESSOR_SNIPPET)
						.withLocation(Identifier.of("velo-client", "skybox_far"))
						.withVertexShader(Identifier.of("velo-client", "core/skybox_far"))
						.withFragmentShader(Identifier.of("velo-client", "post/velo_skybox_direct"))
						.withSampler("SkySampler")
						.withSampler("ParamsSampler")
						// at depth 1 (the cleared value): "less or equal" passes only where nothing was drawn
						.withDepthTestFunction(com.mojang.blaze3d.platform.DepthTestFunction.LEQUAL_DEPTH_TEST)
						.withDepthWrite(false)
						.build();
			}
			var samplers = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
			try (var pass = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Velo skybox (far plane)",
					target.getColorAttachmentView(), java.util.OptionalInt.empty(), target.getDepthAttachmentView(), java.util.OptionalDouble.empty())) {
				pass.setPipeline(farPipeline);
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.bindTexture("SkySampler", skyTex.getGlTextureView(), samplers.get(com.mojang.blaze3d.textures.FilterMode.LINEAR));
				pass.bindTexture("ParamsSampler", paramsTex.getGlTextureView(), samplers.get(com.mojang.blaze3d.textures.FilterMode.NEAREST));
				pass.draw(0, 3);
			}
			logFar();
		} catch (Throwable t) {
			broken = true;
			VeloClient.LOGGER.error("Custom Skybox (far plane) failed - turning it off for this session", t);
		}
	}
	//?} else {
	/*public static void drawFar() {
	}
	*///?}

	/** Where a level-render hook exists: 26.2+ and 1.21.10 / 1.21.11 (owner 2026-11-24: "Custom Skybox on 1.21.11"). */
	public static boolean supported() {
		//? if >=26.2 {
		/*return true;
		*///?} else if >=1.21.10 && <26.1 {
		return true;
		//?} else {
		/*return false;
		*///?}
	}

	/** The sun's angle in radians (0 = noon): Velo Shaders captures it from the sky on 26.2+; 1.21.x works it out here. */
	private static double sunAngle() {
		//? if >=26.2 {
		/*return VeloShadersModule.sunAngle();
		*///?} else if >=26.1 {
		/*return 0; // no Custom Skybox on 26.1
		*///?} else {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null) {
			return 0;
		}
		// vanilla's sky angle (DimensionType.getSkyAngle): eased fraction of the day, 0 = noon
		double d = net.minecraft.util.math.MathHelper.fractionalPart(client.world.getTimeOfDay() / 24000.0 - 0.25);
		double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
		return (d * 2.0 + e) / 3.0 * Math.PI * 2.0;
		//?}
	}

	private static int moonPhase() {
		//? if >=26.2 {
		/*return VeloShadersModule.moonPhase();
		*///?} else if >=26.1 {
		/*return 0;
		*///?} else {
		MinecraftClient client = MinecraftClient.getInstance();
		return client.world == null ? 0 : (int) Math.floorMod(client.world.getTimeOfDay() / 24000L, 8L);
		//?}
	}

	/** Right after the world, before the hand (SkyboxFrameMixin). Render thread. */
	public static void applyIfActive() {
		SkyboxModule m = instance;
		if (m == null || !m.isEnabled() || broken) {
			return;
		}
		m.apply(false);
	}

	/** {@code direct}: before the world, straight into the frame (full opacity); else the depth-tested blend pass. */
	private void apply(boolean direct) {
		applyMode(direct ? MODE_DIRECT : MODE_EFFECT);
	}

	private void applyMode(int mode) {
		boolean direct = mode == MODE_DIRECT;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || client.world == null) {
			return;
		}
		if (!activeHere() || shownOpacity() < 0.004) {
			return;
		}
		try {
			// the stars are baked into the picture (2026-11-28, owner: the per-pixel stars cost too much and barely show):
			// a new star amount means a new picture
			String name = skyNow();
			double starsNow = starAmount(name) * stars;
			String key = name + "|" + starsNow;
			if (!key.equals(loadedSky)) {
				loadedSky = key;
				Thread.ofVirtual().start(() -> {
					int[] argb = decode(name);
					if (argb == null && PRESETS.containsKey(name) && key.equals(loadedSky)) {
						loadedSky = null; // not downloaded yet (offline): try again on the next apply
					}
					if (argb != null && starsNow > 0) {
						bakeStars(argb, starsNow);
					}
					if (argb != null) {
						horizonRgb = horizonColor(argb);
						// the image's own byte order (ABGR) here, off the render thread: the upload is then one block copy
						for (int i = 0; i < argb.length; i++) {
							int c = argb[i];
							argb[i] = (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF);
						}
						pending = argb;
					}
				});
			}
			if (skyTexture == null) {
				skyTexture = new NativeImageBackedTexture(() -> "velo-skybox", new NativeImage(W, H, false));
				client.getTextureManager().registerTexture(SKY_ID, skyTexture);
				net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(skyTexture);
			}
			int[] next = pending;
			if (next != null) {
				pending = null;
				NativeImageBackedTexture texture = skyTexture;
				// the 32 MB RAM copy only exists while a new picture goes up (2026-11-29, RAM pass): a fresh full-size image
				// into the same texture (the post chain holds on to it), uploaded, then freed again
				//? if >=1.21.5 {
				//? if <26.1 {
				texture.setImage(new NativeImage(W, H, false));
				//?} else {
				/*texture.setPixels(new NativeImage(W, H, false));
				*///?}
				//?}
				NativeImage image = texture.getImage();
				// one block copy (8.4 million pixels one by one on the render thread was a hitch on every preset change)
				//? if <26.1 {
				//? if <1.21.5 {
				/*long pointer = net.veloclient.velo.client.compat.ImageCompat.pointer(image);
				*///?} else {
				long pointer = image.imageId();
				//?}
				//?} else {
				/*long pointer = image.getPointer();
				*///?}
				org.lwjgl.system.MemoryUtil.memIntBuffer(pointer, next.length).put(0, next, 0, next.length);
				skyTexture.upload();
				net.veloclient.velo.client.util.TextureMemory.dropPixelsLater(skyTexture);
			}
			if (!uploadParams(client)) {
				return;
			}
			// Fetched every frame (vanilla caches it): a resource reload - e.g. a server resource pack - closes the old one.
			if (net.veloclient.velo.client.util.ClientCompat.reloadingResources()) {
				return; // never mid-reload (see ClientCompat.reloadingResources)
			}
			if (mode == MODE_FAR) {
				farReady = true;   // drawn after the solid world (drawFar)
				return;
			}
			processor = load(client, direct ? DIRECT : EFFECT);
			if (processor == null) {
				return;
			}
			//? if <26.1 {
			//? if >=1.21.5 {
			processor.render(client.getFramebuffer(), POOL);
			POOL.decrementLifespan();
			//?}
			//?} else if <26.2 {
			/*processor.process(client.getMainRenderTarget(), POOL);
			POOL.endFrame();
			*///?} else {
			/*processor.process(client.gameRenderer.mainRenderTarget(), POOL);
			POOL.endFrame();
			*///?}
		} catch (Throwable t) {
			broken = true;
			VeloClient.LOGGER.error("Custom Skybox failed to render - turning it off for this session", t);
		}
	}

	private static PostEffectProcessor load(MinecraftClient client, Identifier id) {
		//? if >=1.21.5 {
		return client.getShaderLoader().loadPostEffect(id, DefaultFramebufferSet.MAIN_ONLY);
		//?} else {
		/*return null;
		*///?}
	}

	/** Camera axes, fov and settings into the 14x1 params texture (decoded in velo_skybox.fsh); false = no camera yet. */
	private boolean uploadParams(MinecraftClient client) {
		double[] cam = net.veloclient.velo.client.pvp.PvpCompat.cameraPos();
		if (cam == null) {
			return false;
		}
		// world axes seen from the camera: row i of the world->view rotation = camera axis i in the world
		float[] ex = net.veloclient.velo.client.util.ClientCompat.cameraView(cam[0] + 1, cam[1], cam[2]);
		float[] ey = net.veloclient.velo.client.util.ClientCompat.cameraView(cam[0], cam[1] + 1, cam[2]);
		float[] ez = net.veloclient.velo.client.util.ClientCompat.cameraView(cam[0], cam[1], cam[2] + 1);
		double aspect = client.getWindow().getWidth() / (double) Math.max(1, client.getWindow().getHeight());
		double turn = (rotation / 360.0 + (System.nanoTime() / 1e9) * spin / 360.0 / 60.0) % 1.0;
		double bright = shownBrightness();
		double[] v = {
				ex[0], ey[0], ez[0],          // right
				ex[1], ey[1], ez[1],          // up
				-ex[2], -ey[2], -ez[2],       // forward (view space looks down -z)
				ex[3] / 2 - 1, aspect / 2 - 1, // tan(fov/2), aspect: stored as x/2 - 1 so 0..4 fits
				turn * 2 - 1, shownOpacity() * 2 - 1, (keepSunMoon ? 1 : 0) * 2 - 1, bright * 2 - 1,
				-1,                           // flipY off
				(System.nanoTime() / 1e9 % 60.0) / 30.0 - 1,   // star twinkle clock
				-1, stars * 2 - 1,            // star amount 0: they're baked into the panorama now (see bakeStars)
				-Math.sin(sunAngle()), Math.cos(sunAngle()), // sun direction (x, y)
				moonPhase() / 8.0 * 2 - 1,
				client.getWindow().getHeight() / 2048.0 - 1, // frame height (the direct pass can't ask its input)
				saturation - 1,               // 0..2 as -1..1
				((tint >> 16) & 0xFF) / 255.0 * 2 - 1, ((tint >> 8) & 0xFF) / 255.0 * 2 - 1, (tint & 0xFF) / 255.0 * 2 - 1,
				-1};
		if (paramsTexture == null) {
			paramsTexture = new NativeImageBackedTexture(() -> "velo-skybox-params", new NativeImage(14, 1, false));
			client.getTextureManager().registerTexture(PARAMS_ID, paramsTexture);
		}
		NativeImageBackedTexture texture = paramsTexture;
		NativeImage image = texture.getImage();
		for (int px = 0; px < 14; px++) {
			int a = s16(v[px * 2]);
			int b = s16(v[px * 2 + 1]);
			// texel = (a hi, a lo, b hi, b lo) as r, g, b, a
			image.setColorArgb(px, 0, (b & 0xFF) << 24 | (a >> 8) << 16 | (a & 0xFF) << 8 | (b >> 8));
		}
		paramsTexture.upload();
		return true;
	}

	/**
	 * Static stars painted into the panorama once (ARGB, W x H, equirectangular like the shader reads it): a few thousand
	 * soft one-to-two-texel dots, wider towards the poles where the projection squeezes them, faded at the horizon and only
	 * where the sky is dark - what the shader used to compute for every pixel of every frame.
	 */
	private static void bakeStars(int[] argb, double amount) {
		java.util.Random random = new java.util.Random(0x5EED5EEDL);
		int bright = (int) (1100 * amount);
		int faint = (int) (1800 * amount);
		for (int n = 0; n < bright + faint; n++) {
			boolean big = n < bright;
			double y = random.nextDouble() * 2 - 1;
			double u = random.nextDouble();
			double h1 = random.nextDouble();
			double h2 = random.nextDouble();
			double h3 = random.nextDouble();
			double horizon = smooth(-0.08, 0.06, y);
			if (horizon <= 0) {
				continue;
			}
			double lat = Math.asin(y);
			double cx = u * W;
			double cy = (0.5 - lat / Math.PI) * H;
			double r = (big ? 1.1 : 0.75) * (0.6 + 0.6 * h1 * h1);
			double rx = Math.min(r / Math.max(0.05, Math.cos(lat)), 24);
			double b = (0.22 + 0.78 * h2 * h2 * h2) * (big ? 1.0 : 0.55) * horizon;
			double tr = h3 < 0.5 ? 1.0 : 0.8;
			double tg = h3 < 0.5 ? 0.9 : 0.88;
			double tb = h3 < 0.5 ? 0.78 : 1.0;
			int x0 = (int) Math.floor(cx - rx - 1);
			int x1 = (int) Math.ceil(cx + rx + 1);
			int y0 = Math.max(0, (int) Math.floor(cy - r - 1));
			int y1 = Math.min(H - 1, (int) Math.ceil(cy + r + 1));
			for (int py = y0; py <= y1; py++) {
				for (int px = x0; px <= x1; px++) {
					double dx = (px + 0.5 - cx) / rx;
					double dy = (py + 0.5 - cy) / r;
					double d2 = dx * dx + dy * dy;
					if (d2 > 2.2) {
						continue;
					}
					double fall = Math.exp(-d2 * 1.8);
					int x = Math.floorMod(px, W);
					int i = py * W + x;
					int c = argb[i];
					double cr = ((c >> 16) & 0xFF) / 255.0;
					double cg = ((c >> 8) & 0xFF) / 255.0;
					double cb = (c & 0xFF) / 255.0;
					double lum = 0.299 * cr + 0.587 * cg + 0.114 * cb;
					double add = b * fall * (1 - smooth(0.12, 0.42, lum));
					if (add <= 0.002) {
						continue;
					}
					cr = Math.min(1, cr + tr * add);
					cg = Math.min(1, cg + tg * add);
					cb = Math.min(1, cb + tb * add);
					argb[i] = (c & 0xFF000000) | ((int) (cr * 255) << 16) | ((int) (cg * 255) << 8) | (int) (cb * 255);
				}
			}
		}
	}

	/** A preset's stars (imported pictures: none). */
	private static double starAmount(String name) {
		String file = PRESETS.get(name);
		return file == null ? 0 : STARS.getOrDefault(file, 0.0);
	}

	// ---- when, where and how bright ----

	/** The skybox to show right now: the night one while the sun is down, when one is chosen. */
	private String skyNow() {
		if (NONE.equals(nightSky) || nightSky.equals(sky)) {
			return sky;
		}
		return Math.cos(sunAngle()) < 0 ? nightSky : sky;
	}

	/** How visible the skybox is right now: the opacity, times the dusk / dawn fade of "Show". */
	private double shownOpacity() {
		if (SHOW_ALWAYS.equals(show)) {
			return opacity;
		}
		double day = smooth(-0.12, 0.12, Math.cos(sunAngle()));
		return opacity * (SHOW_NIGHT.equals(show) ? 1 - day : day);
	}

	/** Brightness with the night dimming - and, with a night skybox, a dip to black at sunrise / sunset where the two swap. */
	private double shownBrightness() {
		double cos = Math.cos(sunAngle());
		double night = darkerAtNight ? smooth(-0.15, 0.25, cos) : 1.0;
		double swap = NONE.equals(nightSky) || nightSky.equals(sky) ? 1.0 : smooth(0.0, 0.14, Math.abs(cos));
		return Math.max(0, Math.min(1, brightness * (nightBrightness + (1 - nightBrightness) * night) * swap));
	}

	/** Shown in the dimension the player is in? */
	private boolean activeHere() {
		int dimension = VeloShadersModule.dimension();
		return dimension == 0 || (!overworldOnly && (dimension == 1 ? inNether : inEnd));
	}

	/** Average colour (RGB) of the band around the horizon of a W x H ARGB panorama. */
	private static int horizonColor(int[] argb) {
		long r = 0;
		long g = 0;
		long b = 0;
		long n = 0;
		for (int y = H * 46 / 100; y < H * 51 / 100; y += 4) {
			for (int x = 0; x < W; x += 8) {
				int c = argb[y * W + x];
				r += (c >> 16) & 0xFF;
				g += (c >> 8) & 0xFF;
				b += c & 0xFF;
				n++;
			}
		}
		return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
	}

	/** "Fog Matches Sky" applies right now (read by the fog colour hook through Time / Weather / Fog). */
	public static boolean fogFromSkyActive() {
		SkyboxModule m = instance;
		return m != null && m.fogFromSky && m.isEnabled() && !broken && horizonRgb >= 0 && m.activeHere() && m.shownOpacity() >= 0.5;
	}

	/** The horizon's colour as the sky shows it now (brightness, saturation and tint applied), ARGB. */
	public static int fogColor() {
		SkyboxModule m = instance;
		int c = horizonRgb;
		if (m == null || c < 0) {
			return 0xFFFFFFFF;
		}
		double bright = m.shownBrightness();
		double r = (c >> 16) & 0xFF;
		double g = (c >> 8) & 0xFF;
		double b = c & 0xFF;
		double lum = 0.299 * r + 0.587 * g + 0.114 * b;
		r = Math.max(0, lum + (r - lum) * m.saturation) * ((m.tint >> 16) & 0xFF) / 255.0 * bright;
		g = Math.max(0, lum + (g - lum) * m.saturation) * ((m.tint >> 8) & 0xFF) / 255.0 * bright;
		b = Math.max(0, lum + (b - lum) * m.saturation) * (m.tint & 0xFF) / 255.0 * bright;
		return 0xFF000000 | (int) Math.min(255, r) << 16 | (int) Math.min(255, g) << 8 | (int) Math.min(255, b);
	}

	// ---- for the Skybox Maker (gui/sky) ----

	/** The module, or null on versions without Custom Skybox. */
	public static SkyboxModule get() {
		return instance;
	}

	/** Every skybox there is: the presets, then the pictures in .velo-client/skyboxes. */
	public static List<String> skyNames() {
		List<String> names = new ArrayList<>(PRESETS.keySet());
		names.addAll(imported());
		return names;
	}

	public static boolean isPreset(String name) {
		return PRESETS.containsKey(name);
	}

	/** A skybox's picture as it is stored (blocking: reads a file or waits for a preset's download), or null. */
	public static BufferedImage readSky(String name) {
		try {
			return source(name);
		} catch (Exception e) {
			VeloClient.LOGGER.warn("Custom Skybox couldn't read {}: {}", name, e.toString());
			return null;
		}
	}

	/** The name a picture gets in the skyboxes folder: plain characters only, never a preset's name. */
	public static String cleanName(String wanted) {
		String base = wanted == null ? "" : wanted.replaceAll("[^A-Za-z0-9 _-]", "").trim();
		if (base.length() > 40) {
			base = base.substring(0, 40).trim();
		}
		return base.isEmpty() || PRESETS.containsKey(base) || NONE.equals(base) ? "My Skybox" : base;
	}

	/** Writes a 2:1 panorama into the skyboxes folder under {@link #cleanName}; returns that name. Any thread. */
	public static String saveSky(String wanted, BufferedImage panorama) throws java.io.IOException {
		String name = cleanName(wanted);
		Files.createDirectories(folder());
		Path target = folder().resolve(name + ".png");
		Path temp = folder().resolve(name + ".png.tmp");
		javax.imageio.ImageIO.write(panorama, "png", temp.toFile());
		Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		net.veloclient.velo.client.gui.SkyboxPickerScreen.forget(name);
		return name;
	}

	/** Switches to a skybox and loads its picture again even if it was the current one (it was just saved over). */
	public void useSky(String name) {
		sky = name;
		loadedSky = null;
	}

	/** Rotation (fraction of a turn), brightness, saturation, tint r, g, b (0..1) - what the maker's preview applies. */
	public double[] look() {
		return new double[] {rotation / 360.0, brightness, saturation, ((tint >> 16) & 0xFF) / 255.0, ((tint >> 8) & 0xFF) / 255.0, (tint & 0xFF) / 255.0};
	}

	/** The skybox in use. */
	public String currentSky() {
		return sky;
	}

	/** Opens the Skybox Maker over the screen that is open now. */
	public static void openMaker() {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		var parent = client.currentScreen;
		//?} else if <26.2 {
		/*var parent = client.screen;
		*///?} else {
		/*var parent = client.gui.screen();
		*///?}
		var maker = new net.veloclient.velo.client.gui.sky.SkyboxMakerScreen();
		maker.returnTo(parent);
		client.setScreen(maker);
	}

	private static double smooth(double e0, double e1, double x) {
		double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
		return t * t * (3 - 2 * t);
	}

	private static int s16(double v) {
		return Math.max(0, Math.min(65535, (int) Math.round((Math.max(-1, Math.min(1, v)) + 1) / 2 * 65535)));
	}

	// ---- panoramas ----

	private static Path folder() {
		return net.veloclient.velo.config.VeloPaths.root().resolve("skyboxes");
	}

	private static List<String> imported() {
		List<String> names = new ArrayList<>();
		try (var list = Files.list(folder())) {
			list.filter(p -> p.getFileName().toString().endsWith(".png")).sorted()
					.forEach(p -> names.add(p.getFileName().toString().replaceFirst("\\.png$", "")));
		} catch (Exception ignored) {
			// none yet
		}
		return names;
	}

	/** A preset or an imported panorama as W x H ARGB, or null. */
	private static int[] decode(String name) {
		try {
			BufferedImage src = source(name);
			if (src == null) {
				return null;
			}
			return toArgb(scale(src, W, H));
		} catch (Exception e) {
			VeloClient.LOGGER.warn("Custom Skybox couldn't read {}: {}", name, e.toString());
			return null;
		}
	}

	/** The stored picture of a preset or an imported panorama, or null (not there / not downloaded). Blocking. */
	private static BufferedImage source(String name) throws Exception {
		String preset = PRESETS.get(name);
		if (preset != null) {
			// the presets come from the Velo server (RemoteAssets): off the render thread here, so wait for the download (1 min)
			String path = "textures/skybox/" + preset + ".jpg";
			var in = net.veloclient.velo.client.cosmetics.RemoteAssets.open(path);
			for (int i = 0; in == null && i < 120 && net.veloclient.velo.client.cosmetics.RemoteAssets.remote(path); i++) {
				Thread.sleep(500);
				in = net.veloclient.velo.client.cosmetics.RemoteAssets.open(path);
			}
			try (var stream = in) {
				return stream == null ? null : javax.imageio.ImageIO.read(stream);
			}
		}
		Path file = folder().resolve(name + ".png");
		return Files.exists(file) ? javax.imageio.ImageIO.read(file.toFile()) : null;
	}

	private static BufferedImage scale(BufferedImage src, int w, int h) {
		if (src.getWidth() == w && src.getHeight() == h && src.getType() == BufferedImage.TYPE_INT_ARGB) {
			return src;
		}
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		var g = out.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(src, 0, 0, w, h, null);
		g.dispose();
		return out;
	}

	private static int[] toArgb(BufferedImage img) {
		int[] argb = img.getRGB(0, 0, W, H, null, 0, W);
		for (int i = 0; i < argb.length; i++) {
			argb[i] |= 0xFF000000;
		}
		return argb;
	}

	/** A picked file into a 2:1 panorama: 4:3 cube-map crosses are unfolded, anything else is used as a panorama. */
	public static BufferedImage toPanorama(BufferedImage src) {
		double aspect = src.getWidth() / (double) src.getHeight();
		if (Math.abs(aspect - 4.0 / 3.0) > 0.05) {
			return scale(src, W, H);
		}
		int cell = src.getWidth() / 4;
		BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < H; y++) {
			double lat = (0.5 - (y + 0.5) / H) * Math.PI;
			for (int x = 0; x < W; x++) {
				double lon = ((x + 0.5) / W - 0.5) * 2 * Math.PI;
				double dx = Math.cos(lat) * Math.sin(lon);
				double dy = Math.sin(lat);
				double dz = -Math.cos(lat) * Math.cos(lon);
				double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
				int col, row;
				double u, v;
				if (ay >= ax && ay >= az) {
					col = 1;
					if (dy > 0) {   // top: its lower edge meets the front's upper edge
						row = 0;
						u = (dx / ay + 1) / 2;
						v = (-dz / ay + 1) / 2;
					} else {        // bottom
						row = 2;
						u = (dx / ay + 1) / 2;
						v = (dz / ay + 1) / 2;
					}
				} else if (ax >= az) {
					row = 1;
					if (dx > 0) {   // right
						col = 2;
						u = (dz / ax + 1) / 2;
					} else {        // left
						col = 0;
						u = (-dz / ax + 1) / 2;
					}
					v = (-dy / ax + 1) / 2;
				} else {
					row = 1;
					if (dz < 0) {   // front
						col = 1;
						u = (dx / az + 1) / 2;
					} else {        // back
						col = 3;
						u = (-dx / az + 1) / 2;
					}
					v = (-dy / az + 1) / 2;
				}
				int sx = Math.min(cell - 1, (int) (u * cell)) + col * cell;
				int sy = Math.min(cell - 1, (int) (v * cell)) + row * cell;
				out.setRGB(x, y, src.getRGB(Math.min(src.getWidth() - 1, sx), Math.min(src.getHeight() - 1, sy)));
			}
		}
		return out;
	}

	/** "Import..." - pick a picture, turn it into a panorama, save it and switch to it. */
	private void importPicture() {
		importStatus = "Pick a picture...";
		Thread.ofVirtual().start(() -> {
			try {
				Path file = net.veloclient.velo.client.gui.NativeFileDialog.pickPictureFile("Pick a skybox (2:1 panorama or 4:3 cube-map cross)");
				if (file == null) {
					importStatus = "";
					return;
				}
				BufferedImage src = javax.imageio.ImageIO.read(file.toFile());
				if (src == null) {
					importStatus = "That file isn't a picture Velo can read (PNG / JPG).";
					return;
				}
				BufferedImage pano = toPanorama(src);
				String base = file.getFileName().toString().replaceFirst("\\.[A-Za-z0-9]+$", "").replaceAll("[^A-Za-z0-9 _-]", "").trim();
				if (base.isEmpty() || PRESETS.containsKey(base)) {
					base = "Imported " + System.currentTimeMillis() % 100000;
				}
				Files.createDirectories(folder());
				javax.imageio.ImageIO.write(pano, "png", folder().resolve(base + ".png").toFile());
				String name = base;
				MinecraftClient.getInstance().execute(() -> {
					sky = name;
					importStatus = "Imported \"" + name + "\".";
				});
			} catch (Exception e) {
				importStatus = "Couldn't import: " + e.getMessage();
				VeloClient.LOGGER.warn("Custom Skybox import failed", e);
			}
		});
	}

	@Override
	public void onDisable() {
		//? if >=1.21.5 {
		POOL.clear();
		//?}
	}

	/** The preview-card picker (presets show a rendered preview, imported pictures a thumbnail of themselves). */
	private void openPicker(List<String> options) {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		var parent = client.currentScreen;
		//?} else if <26.2 {
		/*var parent = client.screen;
		*///?} else {
		/*var parent = client.gui.screen();
		*///?}
		var picker = new net.veloclient.velo.client.gui.SkyboxPickerScreen(options,
				name -> PRESETS.containsKey(name) ? net.veloclient.velo.client.cosmetics.RemoteAssets.texture("textures/skybox/preview/" + PRESETS.get(name) + ".png", true) : null,
				SkyboxModule::thumbnailPng, () -> sky, name -> sky = name);
		picker.returnTo(parent);
		client.setScreen(picker);
	}

	/** A 320x160 PNG of an imported panorama, for the picker. */
	private static byte[] thumbnailPng(String name) {
		try {
			Path file = folder().resolve(name + ".png");
			BufferedImage src = Files.exists(file) ? javax.imageio.ImageIO.read(file.toFile()) : null;
			if (src == null) {
				return null;
			}
			BufferedImage small = new BufferedImage(320, 160, BufferedImage.TYPE_INT_ARGB);
			var g = small.createGraphics();
			g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(src, 0, 0, 320, 160, null);
			g.dispose();
			var out = new java.io.ByteArrayOutputStream();
			javax.imageio.ImageIO.write(small, "png", out);
			return out.toByteArray();
		} catch (Exception e) {
			return null;
		}
	}

	@Override
	public List<ConfigField> configFields() {
		List<String> options = new ArrayList<>(PRESETS.keySet());
		options.addAll(imported());
		if (!options.contains(sky)) {
			options.add(sky);
		}
		java.util.function.DoubleFunction<String> pct = v -> Math.round(v * 100) + "%";
		List<String> nightOptions = new ArrayList<>();
		nightOptions.add(NONE);
		nightOptions.addAll(options);
		if (!nightOptions.contains(nightSky)) {
			nightOptions.add(nightSky);
		}
		List<ConfigField> fields = new ArrayList<>(List.of(
				new ConfigField.ActionButtonField("Choose Skybox... (" + sky + ")", () -> openPicker(options)),
				new ConfigField.ChoiceField("Skybox", options, () -> sky, v -> sky = v),
				new ConfigField.ActionButtonField("Skybox Maker...", SkyboxModule::openMaker),
				new ConfigField.ActionButtonField(importStatus.isEmpty() ? "Import Picture..." : importStatus, this::importPicture),
				new ConfigField.HeaderField("Look"),
				new ConfigField.SliderField("Opacity", 0.1, 1.0, () -> opacity, v -> opacity = Math.round(v * 100) / 100.0, pct),
				new ConfigField.SliderField("Brightness", 0.2, 1.0, () -> brightness, v -> brightness = Math.round(v * 100) / 100.0, pct),
				new ConfigField.SliderField("Saturation", 0, 2, () -> saturation, v -> saturation = Math.round(v * 100) / 100.0, pct),
				new ConfigField.ColorField("Tint", () -> 0xFF000000 | tint, v -> tint = v & 0xFFFFFF, false),
				new ConfigField.SliderField("Rotation", 0, 359, () -> rotation, v -> rotation = Math.round(v), v -> Math.round(v) + "°"),
				new ConfigField.SliderField("Spin (degrees per minute)", 0, 30, () -> spin, v -> spin = Math.round(v * 2) / 2.0, v -> v == 0 ? "Off" : v + "°"),
				new ConfigField.HeaderField("On Top"),
				new ConfigField.SliderField("Stars", 0, 1, () -> stars, v -> stars = Math.round(v * 100) / 100.0, pct),
				new ConfigField.ToggleField("Sun & Moon", () -> keepSunMoon, v -> keepSunMoon = v),
				new ConfigField.ToggleField("Fog Matches Sky", () -> fogFromSky, v -> fogFromSky = v),
				new ConfigField.HeaderField("Day & Night"),
				new ConfigField.ChoiceField("Show", List.of(SHOW_ALWAYS, SHOW_NIGHT, SHOW_DAY), () -> show,
						v -> show = SHOW_NIGHT.equals(v) || SHOW_DAY.equals(v) ? v : SHOW_ALWAYS),
				new ConfigField.ToggleField("Darker At Night", () -> darkerAtNight, v -> darkerAtNight = v),
				new ConfigField.SliderField("Night Brightness", 0.05, 1.0, () -> nightBrightness, v -> nightBrightness = Math.round(v * 100) / 100.0, pct),
				new ConfigField.ChoiceField("Night Skybox", nightOptions, () -> nightSky, v -> nightSky = v == null || v.isEmpty() ? NONE : v),
				new ConfigField.HeaderField("Dimensions"),
				new ConfigField.ToggleField("Overworld Only", () -> overworldOnly, v -> overworldOnly = v),
				new ConfigField.ToggleField("In The Nether", () -> inNether, v -> inNether = v),
				new ConfigField.ToggleField("In The End", () -> inEnd, v -> inEnd = v)));
		return fields;
	}
}

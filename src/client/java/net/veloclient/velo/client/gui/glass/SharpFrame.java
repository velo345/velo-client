package net.veloclient.velo.client.gui.glass;

import net.veloclient.velo.client.gui.window.ModuleScenes;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
*///?} else if >=1.21.5 {
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
//?}

/**
 * Glass blur only behind a menu (2026-11-25). Minecraft blurs the whole screen; right before its blur runs this copies
 * the still-sharp frame ({@link #capture}, from GameRenderer's blur), and the menu then draws that sharp copy back
 * everywhere except behind itself ({@link #drawOutside}) - so the game around the menu stays clear and only the glass
 * is frosted. 1.21.1 blurs immediately (no copy point): there the whole screen stays blurred as before.
 */
public final class SharpFrame {

	private static final Identifier ID = Identifier.of("velo-client", "glass/sharp_frame");
	private static boolean wanted;
	private static boolean wantedBlurred;
	private static final Identifier BLURRED_ID = Identifier.of("velo-client", "glass/blurred_frame");
	private static int texW;
	private static int texH;
	/**
	 * VulkanMod (1.21.x Vulkan, launcher toggle): it replaces the framebuffers this copies from, and the copies came back
	 * stale every other frame - every Velo menu's background flickered (owner, 2026-11-28). No copies there: menus draw
	 * live with the real blur every frame.
	 */
	private static final boolean VULKANMOD = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vulkanmod");

	private SharpFrame() {
	}

	private static Object tex;
	private static Object blurredTex;
	/** The blurred copy holds a real blurred frame of the current size (false right after the textures were (re)made). */
	private static boolean blurredValid;

	//? if >=1.21.11 && <26.1 {
	public static final class Tex extends net.minecraft.client.texture.AbstractTexture {
		public Tex(GpuTexture texture) {
			this.glTexture = texture;
			this.glTextureView = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTextureView(texture);
			this.sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().get(FilterMode.LINEAR);
		}

		public GpuTexture gpu() {
			return this.glTexture;
		}
	}
	//?} else if >=1.21.5 && <1.21.11 {
	/*public static final class Tex extends net.minecraft.client.texture.AbstractTexture {
		public Tex(GpuTexture texture) {
			this.glTexture = texture;
			this.glTextureView = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTextureView(texture);
			setFilter(true, false);
			setClamp(true);
		}

		public GpuTexture gpu() {
			return this.glTexture;
		}
	}
	*///?} else if >=26.1 && <26.4 {
	/*public static final class Tex extends net.minecraft.client.renderer.texture.AbstractTexture {
		public Tex(GpuTexture texture) {
			this.texture = texture;
			this.textureView = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTextureView(texture);
			this.sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		public GpuTexture gpu() {
			return this.texture;
		}
	}
	*///?} else if >=26.4 {
	/*public static final class Tex implements net.minecraft.client.renderer.texture.TextureHandle {
		private final GpuTexture texture;
		private final com.mojang.renderpearl.api.textures.GpuTextureView view;
		private final com.mojang.renderpearl.api.textures.GpuSampler samp;

		public Tex(GpuTexture texture) {
			this.texture = texture;
			this.view = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTextureView(texture);
			this.samp = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		public GpuTexture gpu() {
			return this.texture;
		}

		@Override
		public com.mojang.renderpearl.api.textures.GpuTextureView textureView() {
			return view;
		}

		@Override
		public com.mojang.renderpearl.api.textures.GpuSampler sampler() {
			return samp;
		}
	}
	*///?}

	//? if >=1.21.5 && <26.1 {
	public static GpuTexture main() {
		return MinecraftClient.getInstance().getFramebuffer().getColorAttachment();
	}

	public static GpuTexture mainDepth() {
		return MinecraftClient.getInstance().getFramebuffer().getDepthAttachment();
	}
	//?} else if >=26.1 && <26.2 {
	/*public static GpuTexture main() {
		return net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().getColorTexture();
	}

	public static GpuTexture mainDepth() {
		return net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().getDepthTexture();
	}
	*///?} else if >=26.2 {
	/*public static GpuTexture main() {
		return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
	}

	public static GpuTexture mainDepth() {
		return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTexture();
	}
	*///?}

	/**
	 * Whether the menu blur really runs this frame: vanilla skips it below a blurriness of 1 (Theme Blur 0, the player's own
	 * menu blur 0) - then no copy is taken either, and drawing the copies painted an old frame of an earlier menu over the
	 * game (frozen picture, wrong frost after a resize).
	 */
	public static boolean blurActive() {
		try {
			//? if <26.1 {
			return MinecraftClient.getInstance().options.getMenuBackgroundBlurrinessValue() >= 1;
			//?} else {
			/*return net.minecraft.client.Minecraft.getInstance().options.getMenuBackgroundBlurriness() >= 1;
			*///?}
		} catch (RuntimeException e) {
			return true;
		}
	}

	//? if <1.21.5 {
	/*public static boolean prepare() {
		return false;
	}

	public static void capture() {
	}

	public static void captureBlurred() {
	}

	public static boolean prepareBoth() {
		return false;
	}

	public static void newHudFrame() {
	}

	public static void frost(DrawContext context, float x, float y, float w, float h, float radius) {
	}
	*///?} else {
	/** Called while a menu records its frame: makes sure the copy target matches the screen. False when not possible. */
	public static boolean prepare() {
		if (VULKANMOD || !blurActive()) {
			return false;
		}
		try {
			var main = main();
			if (main == null) {
				return false;
			}
			int w = main.getWidth(0);
			int h = main.getHeight(0);
			if (tex == null || w != texW || h != texH) {
				var gpu = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTexture(() -> "Velo glass sharp frame",
						GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
						main.getFormat(), w, h, 1, 1);
				Tex made = new Tex(gpu);
				MinecraftClient.getInstance().getTextureManager().registerTexture(ID, made);
				tex = made;
				var gpu2 = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTexture(() -> "Velo glass blurred frame",
						GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
						main.getFormat(), w, h, 1, 1);
				Tex made2 = new Tex(gpu2);
				MinecraftClient.getInstance().getTextureManager().registerTexture(BLURRED_ID, made2);
				blurredTex = made2;
				blurredValid = false;   // a new (empty) texture: nothing to reuse until the next blur fills it
				texW = w;
				texH = h;
			}
			wanted = true;
			return true;
		} catch (RuntimeException e) {
			return false;
		}
	}

	// ---- frost behind the glass HUD panels: one plain copy of the world per HUD pass, blurred by the shader per panel

	private static final Identifier HUD_ID = Identifier.of("velo-client", "glass/hud_frame");
	private static Object hudTex;
	private static int hudW;
	private static int hudH;
	private static boolean hudCopied;

	/** The HUD starts a new pass: the next frost copies the frame again. */
	public static void newHudFrame() {
		hudCopied = false;
	}

	private static boolean copyHudFrame() {
		var main = main();
		if (main == null) {
			return false;
		}
		int w = main.getWidth(0);
		int h = main.getHeight(0);
		if (hudTex == null || w != hudW || h != hudH) {
			var gpu = com.mojang.blaze3d.systems.RenderSystem.getDevice().createTexture(() -> "Velo HUD frost",
					GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, main.getFormat(), w, h, 1, 1);
			Tex made = new Tex(gpu);
			MinecraftClient.getInstance().getTextureManager().registerTexture(HUD_ID, made);
			hudTex = made;
			hudW = w;
			hudH = h;
			hudCopied = false;
		}
		if (!hudCopied) {
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(main, ((Tex) hudTex).gpu(), 0, 0, 0, 0, 0, w, h);
			hudCopied = true;
		}
		return true;
	}

	/** Draws the blurred world into the rounded rect {x, y, w, h} (gui pixels of the whole screen, no matrix). */
	public static void frost(DrawContext context, float x, float y, float w, float h, float radius) {
		// 26.4 builds GUI pipelines another way: no HUD frost there, the plate alone
		//? if <26.4 {
		if (VULKANMOD) {
			return;
		}
		try {
			if (!copyHudFrame()) {
				return;
			}
		} catch (RuntimeException e) {
			return;
		}
		float s = guiScale();
		int x1 = Math.round(x * s);
		int y1 = Math.round(y * s);
		int wide = Math.round((x + w) * s) - x1;
		int high = Math.round((y + h) * s) - y1;
		int r = Math.max(0, Math.min(Math.round(radius * s), Math.min(wide, high) / 2));
		context.getMatrices().pushMatrix();
		context.getMatrices().identity();
		context.getMatrices().scale(1f / s, 1f / s);
		for (int i = 0; i < r; ) {
			int inset = inset(r, i);
			int rows = 1;
			while (i + rows < r && inset(r, i + rows) == inset) {
				rows++;
			}
			frostPiece(context, x1 + inset, y1 + i, wide - 2 * inset, rows);
			frostPiece(context, x1 + inset, y1 + high - i - rows, wide - 2 * inset, rows);
			i += rows;
		}
		frostPiece(context, x1, y1 + r, wide, high - 2 * r);
		context.getMatrices().popMatrix();
		//?}
	}

	//? if <26.4 {
	private static void frostPiece(DrawContext context, int x, int y, int w, int h) {
		if (w > 0 && h > 0) {
			context.drawTexture(frostPipeline(), HUD_ID, x, y, x, hudH - y, w, h, w, -h, hudW, hudH, 0xFFFFFFFF);
		}
	}
	//?}

	/** Like {@link #prepare}, and also keeps the blurred frame (for menus with several glass panels: {@link #drawSharpExcept}). */
	public static boolean prepareBoth() {
		if (!prepare()) {
			return false;
		}
		wantedBlurred = true;
		return true;
	}

	/** GameRenderer, right after the menu blur: copy the blurred frame. */
	public static void captureBlurred() {
		if (!wantedBlurred || blurredTex == null) {
			return;
		}
		wantedBlurred = false;
		var main = main();
		if (main == null || main.getWidth(0) != texW || main.getHeight(0) != texH) {
			return;
		}
		com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(main, ((Tex) blurredTex).gpu(), 0, 0, 0, 0, 0, texW, texH);
		blurredValid = true;
	}

	/** GameRenderer, right before the menu blur: copy the frame as it is (sharp). */
	public static void capture() {
		if (!wanted || tex == null) {
			return;
		}
		wanted = false;
		var main = main();
		if (main == null || main.getWidth(0) != texW || main.getHeight(0) != texH) {
			return;
		}
		com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(main, ((Tex) tex).gpu(), 0, 0, 0, 0, 0, texW, texH);
	}
	//?}

	/**
	 * Draws the sharp frame over the whole screen except the rect {x, y, w, h} (gui pixels) - the menu sits there on
	 * the blurred game. Call right after the background, before anything else of the menu.
	 */
	public static void drawOutside(DrawContext context, int screenW, int screenH, int x, int y, int w, int h) {
		drawOutside(context, screenW, screenH, x, y, w, h, 0);
	}

	/** Like {@link #drawOutside(DrawContext, int, int, int, int, int, int)} for a rounded menu: the corners outside its curve stay sharp too. */
	public static void drawOutside(DrawContext context, int screenW, int screenH, float x, float y, float w, float h, float radius) {
		if (texW == 0 || screenW <= 0 || screenH <= 0) {
			return;
		}
		// cut in frame pixels: in gui pixels the curve was a staircase of GUI-scale sized blocks, and a moving glass
		// (R-Shift opening) jumped against it
		float sx = scaleX(screenW);
		float sy = scaleY(screenH);
		int x1 = clamp(Math.round(x * sx), texW);
		int y1 = clamp(Math.round(y * sy), texH);
		int x2 = Math.max(x1, clamp(Math.round((x + w) * sx), texW));
		int y2 = Math.max(y1, clamp(Math.round((y + h) * sy), texH));
		framePixels(context, sx, sy);
		corners(context, ID, x1, y1, x2 - x1, y2 - y1, Math.round(radius * sx));
		piece(context, ID, 0, 0, texW, y1);
		piece(context, ID, 0, y2, texW, texH - y2);
		piece(context, ID, 0, y1, x1, y2 - y1);
		piece(context, ID, x2, y1, texW - x2, y2 - y1);
		ModuleScenes.pop(context);
	}

	/**
	 * Paces a menu's real blur (2026-11-26): at most 60 times a second - behind frosted glass more doesn't show - and
	 * every frame while {@code force} (opening, closing, moving). The frames in between draw the last blurred copy
	 * behind the glass ({@link #drawBlurredInside}) and the live game everywhere else: no blur pass, no copy.
	 */
	public static final class Pacer {
		private long last;

		public boolean blurNow(boolean force) {
			long now = System.nanoTime();
			if (force || !hasBlurred() || now - last >= 1_000_000_000L / 60) {
				last = now;
				return true;
			}
			return false;
		}
	}

	/** Whether a blurred copy from an earlier frame is there to reuse ({@link #drawBlurredInside}). */
	public static boolean hasBlurred() {
		if (VULKANMOD || blurredTex == null || !blurredValid || texW <= 0 || !blurActive()) {
			return false;
		}
		// after a resize the copy is the old size (stretched, stale): blur for real first
		//? if >=1.21.5 {
		var main = main();
		return main != null && main.getWidth(0) == texW && main.getHeight(0) == texH;
		//?} else {
		/*return false;
		*///?}
	}

	/**
	 * The blurred copy of an earlier frame inside a rounded rect (gui pixels) - for the frames between two real blurs:
	 * the live game stays everywhere else, no blur pass and no copy this frame (2026-11-26, R-Shift cost ~0.5 ms/frame).
	 */
	public static void drawBlurredInside(DrawContext context, int screenW, int screenH, float x, float y, float w, float h, float radius) {
		if (!hasBlurred() || screenW <= 0 || screenH <= 0 || w <= 0 || h <= 0) {
			return;
		}
		float sx = scaleX(screenW);
		float sy = scaleY(screenH);
		int x1 = Math.round(x * sx);
		int y1 = Math.round(y * sy);
		int wide = Math.round((x + w) * sx) - x1;
		int high = Math.round((y + h) * sy) - y1;
		int r = Math.max(0, Math.min(Math.round(radius * sx), Math.min(wide, high) / 2));
		framePixels(context, sx, sy);
		// the rounded ends row by row (equal rows in one piece), the middle in one
		for (int i = 0; i < r; ) {
			int inset = inset(r, i);
			int rows = 1;
			while (i + rows < r && inset(r, i + rows) == inset) {
				rows++;
			}
			piece(context, BLURRED_ID, x1 + inset, y1 + i, wide - 2 * inset, rows);
			piece(context, BLURRED_ID, x1 + inset, y1 + high - i - rows, wide - 2 * inset, rows);
			i += rows;
		}
		piece(context, BLURRED_ID, x1, y1 + r, wide, high - 2 * r);
		ModuleScenes.pop(context);
	}

	/** Runs the menu blur at this point of the GUI (everything drawn before gets blurred). */
	public static void blurHere(DrawContext context) {
		newLayer(context);
		//? if >=1.21.5 && <26.1 {
		context.applyBlur();
		//?} else if >=26.1 {
		/*context.blurBeforeThisStratum();
		*///?}
	}

	/**
	 * Starts a new GUI layer: the blur only takes what's in the layers before the current one, so whatever must be
	 * blurred (and be in the sharp copy) has to be drawn before this.
	 */
	public static void newLayer(DrawContext context) {
		//? if >=1.21.5 && <26.1 {
		context.createNewRootLayer();
		//?} else if >=26.1 {
		/*context.nextStratum();
		*///?}
	}

	/**
	 * Several glass panels (the pause menu): the sharp frame everywhere, then the blurred one back behind each rect
	 * {x, y, w, h} (gui pixels). Needs {@link #prepareBoth} this frame.
	 */
	public static void drawSharpExcept(DrawContext context, int screenW, int screenH, java.util.List<int[]> rects) {
		if (texW == 0 || screenW <= 0 || screenH <= 0) {
			return;
		}
		strip(context, ID, screenW, screenH, 0, 0, screenW, screenH);
		for (int[] r : rects) {
			int x = Math.max(0, r[0]);
			int y = Math.max(0, r[1]);
			int x2 = Math.min(screenW, r[0] + r[2]);
			int y2 = Math.min(screenH, r[1] + r[3]);
			strip(context, BLURRED_ID, screenW, screenH, x, y, x2 - x, y2 - y);
			if (r.length > 4) {
				float sx = scaleX(screenW);
				float sy = scaleY(screenH);
				framePixels(context, sx, sy);
				corners(context, ID, Math.round(r[0] * sx), Math.round(r[1] * sy), Math.round(r[2] * sx), Math.round(r[3] * sy),
						Math.round(r[4] * sx));   // rounded: sharp again outside the curve
				ModuleScenes.pop(context);
			}
		}
	}

	/** The four corner areas outside a rounded rect's curve (frame pixels), from texture {@code id}. */
	private static void corners(DrawContext context, Identifier id, int x, int y, int w, int h, int radius) {
		int r = Math.min(radius, Math.min(w, h) / 2);
		for (int i = 0; i < r; ) {
			int inset = inset(r, i);
			int rows = 1;
			while (i + rows < r && inset(r, i + rows) == inset) {
				rows++;
			}
			if (inset > 0) {
				piece(context, id, x, y + i, inset, rows);
				piece(context, id, x + w - inset, y + i, inset, rows);
				piece(context, id, x, y + h - i - rows, inset, rows);
				piece(context, id, x + w - inset, y + h - i - rows, inset, rows);
			}
			i += rows;
		}
	}

	private static int inset(int r, int row) {
		double dy = r - row - 0.5;
		return (int) Math.round(r - Math.sqrt(Math.max(0, (double) r * r - dy * dy)));
	}

	private static int clamp(int v, int max) {
		return Math.max(0, Math.min(max, v));
	}

	/** Until the matching pop, one unit is one frame pixel. */
	private static void framePixels(DrawContext context, float sx, float sy) {
		ModuleScenes.push(context);
		ModuleScenes.scale(context, 1f / sx, 1f / sy);
	}

	//? if >=1.21.5 {
	private static com.mojang.blaze3d.pipeline.RenderPipeline copyPipeline;

	/** The GUI's textured pipeline with a shader that takes the copy's colour only, so it replaces what's there. */
	private static com.mojang.blaze3d.pipeline.RenderPipeline opaque() {
		//? if >=26.4 {
		/*return net.minecraft.client.gui.GuiPipeline.TEXTURED;
		*///?} else {
		if (copyPipeline == null) {
			//? if >=26.1 {
			/*copyPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
			*///?} else {
			copyPipeline = com.mojang.blaze3d.pipeline.RenderPipeline.builder(RenderPipelines.POSITION_TEX_COLOR_SNIPPET)
			//?}
					.withLocation(Identifier.of("velo-client", "pipeline/frame_copy"))
					//? if >=26.3 {
					/*.withFragmentShader(Identifier.of("velo-client", "core/frame_copy_263"))
					*///?} else {
					.withFragmentShader(Identifier.of("velo-client", "core/frame_copy"))
					//?}
					.build();
		}
		return copyPipeline;
		//?}
	}
	//?}

	/** Frame pixels per gui pixel, across. */
	//? if >=1.21.5 && <26.4 {
	private static com.mojang.blaze3d.pipeline.RenderPipeline frost;

	private static com.mojang.blaze3d.pipeline.RenderPipeline frostPipeline() {
		if (frost == null) {
			//? if >=26.1 {
			/*frost = com.mojang.blaze3d.pipeline.RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
			*///?} else {
			frost = com.mojang.blaze3d.pipeline.RenderPipeline.builder(RenderPipelines.POSITION_TEX_COLOR_SNIPPET)
			//?}
					.withLocation(Identifier.of("velo-client", "pipeline/hud_frost"))
					//? if >=26.3 {
					/*.withFragmentShader(Identifier.of("velo-client", "core/frost_263"))
					*///?} else {
					.withFragmentShader(Identifier.of("velo-client", "core/frost"))
					//?}
					.build();
		}
		return frost;
	}
	//?}

	private static float scaleX(int screenW) {
		// frame pixels per gui pixel: exactly the GUI scale. The rounded-up gui size doesn't divide the frame evenly when the
		// window isn't a multiple of the scale (1009 px tall at scale 4 = 253 gui px -> 3.988): the copy came out stretched
		// by up to 3 px, and every other frame (live game / copy, the blur pacer) the game behind the menu jumped up and
		// down - "shaking", "seizure" (VELO-214, VELO-217)
		// ... but only when the copy really is the window's size: with display scaling (Wayland/Windows 150 %) or another
		// render size the frame isn't GUI-scale x gui size, and sampling at the GUI scale ran past its edges - stretched
		// stripes right and below every Velo window (reported twice 2026-11-28). The reported framebuffer size isn't
		// trustworthy there, so the copy is checked against the gui size itself: the gui size is the frame size / scale,
		// rounded up, so a window-sized copy lies in ((gui - 1) * scale, gui * scale]. Anything else: plain ratio.
		// Velo windows draw denser than the GUI scale (DenseGui): there one unit is effectiveScale() frame pixels - using the
		// GUI scale ran past the frame's edges (the stripes)
		float scale = net.veloclient.velo.client.gui.window.DenseGui.active() ? net.veloclient.velo.client.gui.window.DenseGui.effectiveScale()
				: net.veloclient.velo.client.util.ClientCompat.guiScale();
		return texW > (screenW - 1) * guiScale() && texW <= screenW * guiScale() ? guiScale() : texW / (float) screenW;
	}

	private static float scaleY(int screenH) {
		return texH > (screenH - 1) * guiScale() && texH <= screenH * guiScale() ? guiScale() : texH / (float) screenH;
	}

	private static float guiScale() {
		return net.veloclient.velo.client.gui.window.DenseGui.active() ? net.veloclient.velo.client.gui.window.DenseGui.effectiveScale()
				: net.veloclient.velo.client.util.ClientCompat.guiScale();
	}

	private static void strip(DrawContext context, int screenW, int screenH, int gx, int gy, int gw, int gh) {
		strip(context, ID, screenW, screenH, gx, gy, gw, gh);
	}

	/** A gui rect of the copy. */
	private static void strip(DrawContext context, Identifier id, int screenW, int screenH, int gx, int gy, int gw, int gh) {
		if (gw <= 0 || gh <= 0) {
			return;
		}
		float sx = scaleX(screenW);
		float sy = scaleY(screenH);
		framePixels(context, sx, sy);
		piece(context, id, Math.round(gx * sx), Math.round(gy * sy), Math.round(gw * sx), Math.round(gh * sy));
		ModuleScenes.pop(context);
	}

	/** A rect of the copy in frame pixels; call between {@link #framePixels} and its pop. */
	private static void piece(DrawContext context, Identifier id, int x, int y, int w, int h) {
		if (w <= 0 || h <= 0) {
			return;
		}
		// the copied render target is stored bottom-up: sample it flipped. Drawn without blending: the frame's alpha isn't
		// 1 everywhere (sky, fog, vignette, above all with server packs) and blending let the blurred frame show through there -
		// the sky looked blurred and tinted behind Esc / R-Shift (reported 2026-11-26). Vanilla's opaque textured pipeline wasn't
		// enough: its shader discards alpha-0 pixels, and the world clears to alpha 0 - wherever no sky disc or block covered
		// it (toward the horizon, the far fog) the blurred frame stayed: frost in the distance (2026-12-01, 1.6.2). frame_copy
		// takes the colour only.
		//? if >=1.21.5 {
		context.drawTexture(opaque(), id, x, y, x, texH - y, w, h, w, -h, texW, texH, 0xFFFFFFFF);
		//?} else {
		/*context.drawTexture(RenderPipelines.GUI_TEXTURED, id, x, y, x, texH - y, w, h, w, -h, texW, texH, 0xFFFFFFFF);
		*///?}
	}
}

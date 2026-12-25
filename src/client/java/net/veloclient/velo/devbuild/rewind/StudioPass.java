package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.PostEffectProcessor;
import net.minecraft.client.render.DefaultFramebufferSet;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Transition;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.function.Supplier;

/**
 * Rewind Studio's picture passes over the finished world frame: layers (pictures, texts, videos), transitions, looks and
 * the shrinking of the frame into the editor's preview. Every pass of one frame has its own effect with its own textures,
 * as their values are only read when the GPU gets to them. Render thread only, before the GUI is drawn.
 */
final class StudioPass {

	private static final int MIXES = 15;
	private static final int FIT = 15;
	private static final int LOOKS = 4;
	/** How many lights and texts of one frame can light the world. */
	static final int LIGHTS = 16;
	private static final int PARAMS = 256;

	//? if >=26.3 {
	/*private static final String SUFFIX = "_spirv";
	*///?} else {
	private static final String SUFFIX = "";
	//?}
	//? if <26.1 {
	private static final net.minecraft.client.util.memory.ObjectPool POOL = new net.minecraft.client.util.memory.ObjectPool(3);
	//?} else {
	/*private static final com.mojang.blaze3d.resource.CrossFrameResourcePool POOL = new com.mojang.blaze3d.resource.CrossFrameResourcePool(3);
	*///?}

	private static final Slot[] SLOT_A = new Slot[MIXES + 1];
	private static final Slot[] SLOT_B = new Slot[MIXES + 1];
	private static final Picture[] MIX_VALUES = new Picture[MIXES + 1];
	private static final Picture[] LOOK_VALUES = new Picture[LOOKS];
	private static final Picture[] LIGHT_VALUES = new Picture[LIGHTS];
	private static final Picture[] IN_SHAPE = new Picture[LIGHTS];
	private static int lightAt;
	private static Picture nothing;
	private static int mixAt;
	private static int lookAt;
	private static boolean used;
	static volatile String problem;
	private static int failures;

	/** The part of the window that is the video: x, y, width, height, 0..1 from the top left. */
	static double fx;
	static double fy;
	static double fw = 1;
	static double fh = 1;

	private StudioPass() {
	}

	// ---- pictures ----

	/** A picture on the GPU, filled from the top row down. */
	static final class Picture implements AutoCloseable {
		NativeImageBackedTexture texture;
		/** The texture's size; the picture may use only its top left part. */
		int texW;
		int texH;
		int width;
		int height;
		boolean premultiplied;
		private int[] pixels;
		/** Not a picture but a copy of the whole window as it was: {@link #copyFrame}. */
		net.veloclient.velo.client.gui.glass.SharpFrame.Tex frame;
		/** With a kept frame: how far away everything in it was, and the camera then ({@link StudioWorld#geometry}). */
		Picture depth;
		double[] geo;
		/** Kept while a transition was moving the camera. */
		boolean pushed;

		boolean empty() {
			return texture == null && frame == null;
		}

		private void size(int w, int h, boolean room) {
			int tw = room ? (w + 63) / 64 * 64 : w;
			int th = room ? (h + 63) / 64 * 64 : h;
			boolean fits = texture != null && (room ? texW >= w && texH >= h && (long) texW * texH <= 3L * tw * th : texW == w && texH == h);
			if (!fits) {
				close();
				texture = new NativeImageBackedTexture(() -> "velo studio", new NativeImage(tw, th, true));
				texW = tw;
				texH = th;
			}
			width = w;
			height = h;
		}

		/** RGBA rows. */
		void put(byte[] rgba, int w, int h) {
			size(w, h, false);
			premultiplied = false;
			NativeImage image = texture.getImage();
			//? if <26.1 {
			long pointer = image.imageId();
			//?} else {
			/*long pointer = image.getPointer();
			*///?}
			org.lwjgl.system.MemoryUtil.memByteBuffer(pointer, w * h * 4).put(0, rgba, 0, w * h * 4);
			texture.upload();
		}

		/** {@code room}: the size changes often - keep a bigger texture and use a part of it. */
		void put(BufferedImage img, boolean room) {
			int w = img.getWidth();
			int h = img.getHeight();
			size(w, h, room);
			premultiplied = img.getType() == BufferedImage.TYPE_INT_ARGB_PRE;
			int n = texW * texH;
			if (pixels == null || pixels.length != n) {
				pixels = new int[n];
			}
			boolean direct = premultiplied || img.getType() == BufferedImage.TYPE_INT_ARGB;
			int[] src = direct ? ((DataBufferInt) img.getRaster().getDataBuffer()).getData() : img.getRGB(0, 0, w, h, null, 0, w);
			for (int y = 0; y < texH; y++) {
				int to = y * texW;
				if (y >= h) {
					java.util.Arrays.fill(pixels, to, to + texW, 0);
					continue;
				}
				int from = y * w;
				for (int x = 0; x < w; x++) {
					int c = src[from + x];
					pixels[to + x] = c & 0xFF00FF00 | (c & 0xFF) << 16 | c >>> 16 & 0xFF;
				}
				java.util.Arrays.fill(pixels, to + w, to + texW, 0);
			}
			NativeImage image = texture.getImage();
			//? if <26.1 {
			long pointer = image.imageId();
			//?} else {
			/*long pointer = image.getPointer();
			*///?}
			org.lwjgl.system.MemoryUtil.memIntBuffer(pointer, n).put(0, pixels, 0, n);
			texture.upload();
		}

		@Override
		public final void close() {
			if (texture != null) {
				texture.close();
				texture = null;
			}
			if (frame != null) {
				//? if <26.4 {
				frame.close();
				//?} else {
				/*frame.textureView().close();
				frame.gpu().close();
				*///?}
				frame = null;
			}
			if (depth != null) {
				depth.close();
				depth = null;
			}
			geo = null;
			pixels = null;
		}
	}

	// ---- a texture place an effect reads from, showing whatever picture is in it ----

	//? if <26.1 {
	private static final class Slot extends net.minecraft.client.texture.AbstractTexture {
		private final Supplier<Picture> now;
		private final boolean smooth;
		private final boolean repeat;

		Slot(Supplier<Picture> now, boolean smooth) {
			this(now, smooth, false);
		}

		Slot(Supplier<Picture> now, boolean smooth, boolean repeat) {
			this.now = now;
			this.smooth = smooth;
			this.repeat = repeat;
		}

		@Override
		public com.mojang.blaze3d.textures.GpuTexture getGlTexture() {
			Picture p = now.get();
			return p.frame != null ? p.frame.getGlTexture() : p.texture.getGlTexture();
		}

		@Override
		public com.mojang.blaze3d.textures.GpuTextureView getGlTextureView() {
			Picture p = now.get();
			return p.frame != null ? p.frame.getGlTextureView() : p.texture.getGlTextureView();
		}

		@Override
		public net.minecraft.client.gl.GpuSampler getSampler() {
			var filter = smooth ? com.mojang.blaze3d.textures.FilterMode.LINEAR : com.mojang.blaze3d.textures.FilterMode.NEAREST;
			var all = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
			return repeat ? all.getRepeated(filter) : all.get(filter);
		}

		@Override
		public final void close() {
		}
	}
	//?} else if <26.4 {
	/*private static final class Slot extends net.minecraft.client.renderer.texture.AbstractTexture {
		private final Supplier<Picture> now;
		private final boolean smooth;
		private final boolean repeat;

		Slot(Supplier<Picture> now, boolean smooth) {
			this(now, smooth, false);
		}

		Slot(Supplier<Picture> now, boolean smooth, boolean repeat) {
			this.now = now;
			this.smooth = smooth;
			this.repeat = repeat;
		}

		@Override
		public com.mojang.blaze3d.textures.GpuTexture getTexture() {
			Picture p = now.get();
			return p.frame != null ? p.frame.getTexture() : p.texture.getTexture();
		}

		@Override
		public com.mojang.blaze3d.textures.GpuTextureView getTextureView() {
			Picture p = now.get();
			return p.frame != null ? p.frame.getTextureView() : p.texture.getTextureView();
		}

		@Override
		public com.mojang.blaze3d.textures.GpuSampler getSampler() {
			var filter = smooth ? com.mojang.blaze3d.textures.FilterMode.LINEAR : com.mojang.blaze3d.textures.FilterMode.NEAREST;
			var all = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
			return repeat ? all.getRepeat(filter) : all.getClampToEdge(filter);
		}

		@Override
		public final void close() {
		}
	}
	*///?} else {
	/*private static final class Slot implements net.minecraft.client.renderer.texture.TextureHandle {
		private final Supplier<Picture> now;
		private final boolean smooth;
		private final boolean repeat;

		Slot(Supplier<Picture> now, boolean smooth) {
			this(now, smooth, false);
		}

		Slot(Supplier<Picture> now, boolean smooth, boolean repeat) {
			this.now = now;
			this.smooth = smooth;
			this.repeat = repeat;
		}

		@Override
		public com.mojang.renderpearl.api.textures.GpuTextureView textureView() {
			Picture p = now.get();
			return p.frame != null ? p.frame.textureView() : p.texture.textureView();
		}

		@Override
		public com.mojang.renderpearl.api.textures.GpuSampler sampler() {
			var filter = smooth ? com.mojang.renderpearl.api.textures.FilterMode.LINEAR : com.mojang.renderpearl.api.textures.FilterMode.NEAREST;
			var all = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
			return repeat ? all.getRepeat(filter) : all.getClampToEdge(filter);
		}
	}
	*///?}

	private static final Picture[] IN_A = new Picture[MIXES + 1];
	private static final Picture[] IN_B = new Picture[MIXES + 1];

	private static final Picture[] IN_DA = new Picture[MIXES + 1];
	private static final Picture[] IN_DB = new Picture[MIXES + 1];
	private static Picture depthValues;
	private static Picture glassValues;
	private static final Picture[] CUT_VALUES = new Picture[5];
	/** The world's frame and how far every pixel is from the edge of those who are cut out. */
	private static final Picture FRAME = new Picture();
	private static final Picture EDGES = new Picture();
	/** The depth before anybody was drawn: as the GPU has it, and as distances. */
	private static final Picture RAW = new Picture();
	private static final Picture BEFORE = new Picture();
	private static boolean rawKept;
	static boolean beforeKept;
	private static Picture before;
	/** This frame's depth and camera, when something needs them. */
	static final Picture DEPTH = new Picture();
	static double[] geo;

	private static void slot(String name, Supplier<Picture> now, boolean smooth, Slot[] keep, int i) {
		Slot s = new Slot(now, smooth);
		if (keep != null) {
			keep[i] = s;
		}
		Identifier id = Identifier.of("velo-client", "textures/effect/" + name + ".png");
		MinecraftClient.getInstance().getTextureManager().registerTexture(id, s);
	}

	/** A picture the GUI can draw under this name. */
	static void gui(Identifier id, Picture p) {
		MinecraftClient.getInstance().getTextureManager().registerTexture(id, new Slot(() -> p, true));
	}

	/** One for a model: repeated where its faces go past the edge. */
	static void world(Identifier id, Picture p, boolean smooth) {
		MinecraftClient.getInstance().getTextureManager().registerTexture(id, new Slot(() -> p, smooth, true));
	}

	private static void ready() {
		if (nothing != null) {
			return;
		}
		Picture none = new Picture();
		none.put(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB_PRE), false);
		for (int i = 0; i <= MIXES; i++) {
			int n = i;
			MIX_VALUES[i] = values();
			IN_A[i] = none;
			IN_B[i] = none;
			slot("studio_mix_" + i + "_a", () -> live(IN_A[n]), true, SLOT_A, i);
			slot("studio_mix_" + i + "_b", () -> live(IN_B[n]), true, SLOT_B, i);
			slot("studio_mix_" + i + "_da", () -> live(IN_DA[n]), false, null, i);
			slot("studio_mix_" + i + "_db", () -> live(IN_DB[n]), false, null, i);
			slot("studio_mix_" + i + "_p", () -> MIX_VALUES[n], false, null, i);
		}
		for (int i = 0; i < LOOKS; i++) {
			int n = i;
			LOOK_VALUES[i] = values();
			slot("studio_look_" + i + "_p", () -> LOOK_VALUES[n], false, null, i);
		}
		for (int i = 0; i < LIGHTS; i++) {
			int n = i;
			LIGHT_VALUES[i] = values();
			slot("studio_light_" + i + "_s", () -> live(IN_SHAPE[n]), true, null, i);
			slot("studio_light_" + i + "_d", () -> live(DEPTH), false, null, i);
			slot("studio_light_" + i + "_p", () -> LIGHT_VALUES[n], false, null, i);
		}
		glassValues = values();
		slot("studio_glass_p", () -> glassValues, false, null, 0);
		depthValues = values();
		slot("studio_depth_0_p", () -> depthValues, false, null, 0);
		slot("studio_depth_1_p", () -> depthValues, false, null, 0);
		slot("studio_depth_1_d", () -> live(RAW), false, null, 0);
		slot("studio_cut_f", () -> live(FRAME), false, null, 0);
		slot("studio_cut_d", () -> live(EDGES), false, null, 0);
		slot("studio_cut_a", () -> live(DEPTH), false, null, 0);
		slot("studio_cut_b", () -> live(BEFORE), false, null, 0);
		for (int i = 0; i < CUT_VALUES.length; i++) {
			int n = i;
			CUT_VALUES[i] = values();
			slot("studio_cut_" + i + "_p", () -> CUT_VALUES[n], false, null, i);
		}
		nothing = none;
	}

	private static Picture live(Picture p) {
		return p == null || p.empty() ? nothing : p;
	}

	private static Picture values() {
		Picture p = new Picture();
		p.put(new BufferedImage(PARAMS, 1, BufferedImage.TYPE_INT_ARGB), false);
		return p;
	}

	// ---- values: 24 bits a pixel, -2048..2048 ----

	private static void put(NativeImage image, int at, double v) {
		int n = (int) Math.round((Math.max(-2047.9, Math.min(2047.9, v)) + 2048) * 4096);
		image.setColorArgb(at, 0, 0xFF000000 | n & 0xFFFFFF);
	}

	private static void color(NativeImage image, int at, int rgb) {
		image.setColorArgb(at, 0, 0xFF000000 | rgb & 0xFFFFFF);
	}

	private static void frame(NativeImage image) {
		put(image, 4, fx);
		put(image, 5, fy);
		put(image, 6, fw);
		put(image, 7, fh);
	}

	// ---- passes ----

	/** Whether passes can run right now (never while textures and shaders are being reloaded). */
	static boolean begin() {
		if (failures > 20 || net.veloclient.velo.client.util.ClientCompat.reloadingResources()) {
			return false;
		}
		mixAt = 0;
		lookAt = 0;
		lightAt = 0;
		used = false;
		ready();
		return true;
	}

	static void end() {
		if (!used) {
			return;
		}
		//? if <26.1 {
		POOL.decrementLifespan();
		//?} else {
		/*POOL.endFrame();
		*///?}
	}

	private static void run(String name) {
		used = true;
		try {
			MinecraftClient client = MinecraftClient.getInstance();
			var id = Identifier.of("velo-client", name + SUFFIX);
			PostEffectProcessor effect = client.getShaderLoader().loadPostEffect(id, DefaultFramebufferSet.MAIN_ONLY);
			if (effect == null) {
				failures++;
				problem = "The effect " + name + " didn't load";
				return;
			}
			//? if <26.1 {
			effect.render(client.getFramebuffer(), POOL);
			//?} else if <26.2 {
			/*effect.process(client.getMainRenderTarget(), POOL);
			*///?} else {
			/*effect.process(client.gameRenderer.mainRenderTarget(), POOL);
			*///?}
		} catch (Throwable t) {
			failures++;
			problem = String.valueOf(t.getMessage());
			org.slf4j.LoggerFactory.getLogger("Velo Rewind").warn("Rewind Studio: the pass {} failed", name, t);
		}
	}

	/** Where and how a layer lies over the frame. Lengths are in heights of the frame. */
	static final class Place {
		double x = 0.5;
		double y = 0.5;
		double w = 1;
		double h = 1;
		double rot;
		double opacity = 1;
		int blend;
		double radius;
		double cropL;
		double cropT;
		double cropR;
		double cropB;
		double key;
		int keyColor;
		double bright = 1;
		double sat = 1;
		boolean flip;
		double tiltX;
		double tiltY;
		/** How narrow the tilt makes it. */
		double turnX = 1;
		double turnY = 1;
		double blur;
	}

	/** Keeps the window's picture as it is now in {@code into} (made or resized as needed): a side of a transition. */
	static Picture copyFrame(Picture into) {
		var main = net.veloclient.velo.client.gui.glass.SharpFrame.main();
		return main == null ? into : copy(main, into);
	}

	//? if <26.3 {
	private static Picture copy(com.mojang.blaze3d.textures.GpuTexture main, Picture into) {
	//?} else {
	/*private static Picture copy(com.mojang.renderpearl.api.textures.GpuTexture main, Picture into) {
	*///?}
		int w = main.getWidth(0);
		int h = main.getHeight(0);
		Picture p = into == null ? new Picture() : into;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (p.frame == null || p.width != w || p.height != h) {
			p.close();
			//? if <26.3 {
			int use = com.mojang.blaze3d.textures.GpuTexture.USAGE_COPY_SRC | com.mojang.blaze3d.textures.GpuTexture.USAGE_COPY_DST | com.mojang.blaze3d.textures.GpuTexture.USAGE_TEXTURE_BINDING;
			//?} else {
			/*int use = com.mojang.renderpearl.api.textures.GpuTexture.USAGE_COPY_SRC | com.mojang.renderpearl.api.textures.GpuTexture.USAGE_COPY_DST | com.mojang.renderpearl.api.textures.GpuTexture.USAGE_TEXTURE_BINDING;
			*///?}
			p.frame = new net.veloclient.velo.client.gui.glass.SharpFrame.Tex(device.createTexture(() -> "velo studio frame", use, main.getFormat(), w, h, 1, 1));
			p.width = p.texW = w;
			p.height = p.texH = h;
		}
		device.createCommandEncoder().copyTextureToTexture(main, p.frame.gpu(), 0, 0, 0, 0, 0, w, h);
		return p;
	}

	/** {@link #copyFrame} together with this frame's depth and camera, if there are any. */
	static Picture copyAll(Picture into) {
		Picture p = copyFrame(into);
		if (p == null) {
			return null;
		}
		p.geo = geo == null ? null : geo.clone();
		if (geo == null || DEPTH.frame == null) {
			return p;
		}
		if (p.depth == null) {
			p.depth = new Picture();
		}
		copy(DEPTH.frame.gpu(), p.depth);
		return p;
	}

	/** After the world and before its depth is thrown away: keeps how far away everything is. Leaves the frame as it was. */
	static void keepDepth(double[] camera, double near, double far, boolean reversed) {
		geo = null;
		beforeKept = false;
		boolean raw = rawKept;
		rawKept = false;
		if (camera == null || failures > 20 || net.veloclient.velo.client.util.ClientCompat.reloadingResources()) {
			return;
		}
		ready();
		before = copyFrame(before);
		if (before == null || before.frame == null) {
			return;
		}
		NativeImage v = depthValues.texture.getImage();
		put(v, 0, near);
		put(v, 1, 1000 / far);
		put(v, 2, reversed ? 1 : 0);
		depthValues.texture.upload();
		int failed = failures;
		run("studio_depth_0");
		if (failures == failed) {
			copyFrame(DEPTH);
			geo = camera;
			if (raw) {
				run("studio_depth_1");
				if (failures == failed) {
					copyFrame(BEFORE);
					beforeKept = true;
				}
			}
		}
		var main = net.veloclient.velo.client.gui.glass.SharpFrame.main();
		com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(before.frame.gpu(), main, 0, 0, 0, 0, 0,
				before.width, before.height);
	}

	/** While the world is drawn, before anybody is in it. */
	static void keepBefore() {
		var depth = net.veloclient.velo.client.gui.glass.SharpFrame.mainDepth();
		if (depth != null && failures <= 20) {
			copy(depth, RAW);
			rawKept = true;
		}
	}

	static void keepFrame() {
		copyFrame(FRAME);
	}

	static void keepEdges() {
		copyFrame(EDGES);
	}

	/** The world's frame again, as it was at {@link #keepFrame}. */
	static void putFrame() {
		var main = net.veloclient.velo.client.gui.glass.SharpFrame.main();
		if (main != null && FRAME.frame != null) {
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(FRAME.frame.gpu(), main, 0, 0, 0, 0, 0,
					FRAME.width, FRAME.height);
		}
	}

	/** One step of a cut-out, values as velo_studio_cut wants them; {@code boxes}: five values for each of those it is about. */
	static void cut(int stage, double[] values, double[] boxes) {
		NativeImage v = CUT_VALUES[stage].texture.getImage();
		for (int k = 1; k < 72; k++) {
			switch (k) {
				case 16, 18, 19, 22, 23, 27, 30, 35, 40 -> color(v, k, (int) values[k]);
				default -> put(v, k, values[k]);
			}
		}
		put(v, 0, stage);
		frame(v);
		geometry(v, 72, geo);
		for (int k = 0; boxes != null && k < boxes.length; k++) {
			put(v, 88 + k, boxes[k]);
		}
		CUT_VALUES[stage].texture.upload();
		run("studio_cut_" + stage);
	}

	private static int source(Picture p, int slot) {
		return p == null ? 0 : p.frame != null ? slot + 2 : slot;
	}

	static void layer(Picture p, Place at, double aspect) {
		if (p == null || p.texture == null || at.opacity <= 0.001 || at.w <= 0 || at.h <= 0) {
			return;
		}
		int i = mixAt++ % MIXES;
		IN_A[i] = p;
		NativeImage v = MIX_VALUES[i].texture.getImage();
		double x = at.x;
		double y = at.y;
		double w = at.w;
		double h = at.h;
		if (p.texW != p.width || p.texH != p.height) {
			// only a part of the texture is the picture: the whole of it, moved so that the part sits right
			w = at.w * p.texW / p.width;
			h = at.h * p.texH / p.height;
			double dx = (w - at.w) / 2 * (at.flip ? -1 : 1);
			double dy = (h - at.h) / 2;
			double a = Math.toRadians(at.rot);
			x += (Math.cos(a) * dx - Math.sin(a) * dy) / aspect;
			y += Math.sin(a) * dx + Math.cos(a) * dy;
		}
		put(v, 0, 0);
		frame(v);
		double[] values = {x, y, w * at.turnX, h * at.turnY, at.rot, at.opacity, at.blend, at.radius, at.cropL, at.cropT, at.cropR, at.cropB, at.key};
		for (int k = 0; k < values.length; k++) {
			put(v, 12 + k, values[k]);
		}
		color(v, 25, at.keyColor);
		put(v, 26, at.bright);
		put(v, 27, at.sat);
		put(v, 28, at.flip ? 1 : 0);
		put(v, 29, at.tiltX);
		put(v, 30, at.tiltY);
		put(v, 31, p.premultiplied ? 1 : 0);
		put(v, 32, at.blur);
		MIX_VALUES[i].texture.upload();
		run("studio_mix_" + i);
	}

	private static final double[] WALL = {2, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0.5, 0.5, 0.5, 0, 0, 20};

	private static void geometry(NativeImage v, int at, double[] g) {
		double[] from = g;
		if (from == null) {
			// something flat: a wall in front of a camera of its own
			from = WALL.clone();
			from[1] = ClientCompat.framebufferWidth() / (double) Math.max(1, ClientCompat.framebufferHeight()) * 0.7;
			from[5] = 0.7;
		}
		for (int k = 0; k < 16; k++) {
			put(v, at + k, k > 0 && k < 10 ? from[k] * 256 : from[k]);
		}
	}

	/**
	 * Sides: null = the frame itself. {@code values} as from {@link Transition#sample}; the depth pictures and cameras are
	 * null for sides that aren't the world.
	 */
	static void transition(Picture a, Picture b, Picture depthA, double[] geoA, Picture depthB, double[] geoB, double seed, double[] values) {
		int i = mixAt++ % MIXES;
		IN_A[i] = a;
		IN_B[i] = b;
		NativeImage v = MIX_VALUES[i].texture.getImage();
		put(v, 0, 1);
		put(v, 1, source(a, 1));
		put(v, 2, source(b, 2));
		put(v, 3, seed);
		boolean realA = depthA != null && geoA != null;
		boolean realB = depthB != null && geoB != null;
		IN_DA[i] = realA ? depthA : null;
		IN_DB[i] = realB ? depthB : null;
		geometry(v, 72, realA ? geoA : null);
		geometry(v, 88, realB ? geoB : null);
		frame(v);
		for (int k = 0; k < values.length; k++) {
			if (Transition.PARAMS.get(k).type() == net.veloclient.velo.devbuild.rewind.studio.Param.Type.COLOR) {
				color(v, 12 + k, (int) values[k]);
			} else {
				put(v, 12 + k, values[k]);
			}
		}
		if (realA != realB) {
			// the blocks of the side that has some
			put(v, 12 + Transition.index("on"), realB ? 1 : 0);
		}
		MIX_VALUES[i].texture.upload();
		run("studio_mix_" + i);
	}

	/** {@code values} in the order of {@link Look#PARAMS}. */
	static void look(double time, double seed, double scale, double[] values) {
		int i = lookAt++ % LOOKS;
		NativeImage v = LOOK_VALUES[i].texture.getImage();
		put(v, 0, time % 1000);
		put(v, 1, seed);
		put(v, 2, scale);
		frame(v);
		for (int k = 0; k < values.length; k++) {
			if (Look.PARAMS.get(k).type() == net.veloclient.velo.devbuild.rewind.studio.Param.Type.COLOR) {
				color(v, 8 + k, (int) values[k]);
			} else {
				put(v, 8 + k, values[k]);
			}
		}
		LOOK_VALUES[i].texture.upload();
		run("studio_look_" + i);
	}

	/**
	 * Lights this frame's world and lays a text's shadow on it. {@code values}: as the shader wants them, from 0, with the
	 * colour as a number at 8; the kept depth has to be this frame's.
	 */
	static void light(Picture shape, double[] values) {
		if (geo == null || lightAt >= LIGHTS) {
			return;
		}
		int i = lightAt++;
		IN_SHAPE[i] = shape;
		NativeImage v = LIGHT_VALUES[i].texture.getImage();
		for (int k = 0; k < values.length; k++) {
			if (k != 8) {
				put(v, k, values[k]);
			}
		}
		color(v, 8, (int) values[8]);
		if (shape != null) {
			put(v, 33, shape.width / (double) shape.texW);
			put(v, 34, shape.height / (double) shape.texH);
		}
		geometry(v, 72, geo);
		LIGHT_VALUES[i].texture.upload();
		run("studio_light_" + i);
	}

	/** Shows the finished frame inside a part of the window (0..1) on a plain colour. */
	static void fit(double x, double y, double w, double h, int color) {
		NativeImage v = MIX_VALUES[FIT].texture.getImage();
		put(v, 0, 2);
		frame(v);
		put(v, 12, x);
		put(v, 13, y);
		put(v, 14, w);
		put(v, 15, h);
		color(v, 16, color);
		MIX_VALUES[FIT].texture.upload();
		run("studio_mix_" + FIT);
	}

	/** The same for the glass editor: round corners, and around it the frame itself, soft and dark. {@code radius} in window heights. */
	static void glass(double x, double y, double w, double h, double radius, int accent, double light, double blur) {
		NativeImage v = glassValues.texture.getImage();
		frame(v);
		put(v, 12, x);
		put(v, 13, y);
		put(v, 14, w);
		put(v, 15, h);
		color(v, 16, accent);
		put(v, 17, light);
		put(v, 18, 0.17);
		put(v, 19, radius);
		put(v, 20, blur);
		glassValues.texture.upload();
		run("studio_glass");
	}
}
//?}

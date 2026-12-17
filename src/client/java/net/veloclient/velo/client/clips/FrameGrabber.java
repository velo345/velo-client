package net.veloclient.velo.client.clips;

import net.minecraft.client.MinecraftClient;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
//?}

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Reads the finished frame (world + HUD) back from the GPU for the clip recorder - the same
 * texture-to-buffer copy vanilla's screenshot uses, but without its per-pixel loop on the render
 * thread: the mapped bytes are bulk-copied into a pooled direct buffer and everything else (flip,
 * JPEG) happens on the encoder thread. The copy completes asynchronously a frame or two later, so
 * the GPU is never stalled; with every pooled buffer in flight the frame is just skipped.
 *
 * <p>Clips Pro measured at -45% FPS on a 1440p screen, from three costs this now avoids: a new
 * 15 MB GPU readback buffer was created and destroyed for every captured frame (they're pooled
 * now), the full-size frame was copied on the render thread, and ffmpeg then scaled 2560x1440 down
 * to 1080p on the CPU (~1.2 cores). On 26.2+ a frame taller than the recording is scaled down on
 * the GPU first (the bilinear blit vanilla's Tracy frame capture uses), so only the recorded size
 * is read back and copied, and the encoder gets it at its final size.
 */
final class FrameGrabber {

	/** Receives RGBA rows, bottom row first; must call {@link #release} when done with the buffer. */
	interface Sink {
		void accept(ByteBuffer rgba, int width, int height);
	}

	/**
	 * VulkanMod reads frames back top row first and usually as BGRA (vanilla: bottom row first, RGBA) - clips came out
	 * upside down with red and blue swapped (bug report 2026-11-20, macOS + VulkanMod). Turned into vanilla's layout
	 * here, so every consumer (Clips, Clips Pro, Rewind export) stays the same.
	 */
	private static final boolean VULKANMOD = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("vulkanmod");

	private static int loggedFormat = -1;

	/** VulkanMod's own screenshot swaps red and blue only for a BGRA image (VkFormat 44 / 50), so the same here. */
	private static boolean vulkanModBgra(Object texture) {
		try {
			Object image = texture.getClass().getMethod("getVulkanImage").invoke(texture);
			int format = image.getClass().getField("format").getInt(image);
			if (format != loggedFormat) {
				loggedFormat = format;
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] clip frames from VulkanMod: image format {}", format);
			}
			return format == 44 || format == 50;
		} catch (Throwable t) {
			return true;
		}
	}

	/** True where {@link #grab(Sink, int, boolean)} can hand the rows top-down (everything but the 1.21.1 glReadPixels path). */
	static boolean canDeliverTopDown() {
		//? if <1.21.5 {
		/*return false;
		*///?} else {
		return true;
		//?}
	}

	/** Top-down copy: the rows are written in reverse order while they are copied anyway, so ffmpeg needs no vflip. */
	private static void copyFlipped(ByteBuffer src, ByteBuffer dest, int w, int h) {
		int stride = w * 4;
		int rows = Math.min(h, src.remaining() / stride);
		for (int y = 0; y < rows; y++) {
			dest.put((h - 1 - y) * stride, src, y * stride, stride);
		}
	}

	private static void normalizeVulkanMod(ByteBuffer src, ByteBuffer dest, int w, int h, int bytes, boolean bgra, boolean topDown) {
		int stride = w * 4;
		int rows = Math.min(h, Math.min(bytes, src.remaining()) / stride);
		java.nio.IntBuffer in = src.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		java.nio.IntBuffer out = dest.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
		int[] row = new int[w];
		for (int y = 0; y < rows; y++) {
			in.get(y * w, row, 0, w);
			for (int x = 0; bgra && x < w; x++) {
				int v = row[x];
				row[x] = v & 0xFF00FF00 | (v >>> 16) & 0xFF | (v & 0xFF) << 16;
			}
			out.put((topDown ? y : h - 1 - y) * w, row, 0, w);
		}
	}

	/** Frames in flight (GPU copy, copier, encoder queue): 6 rides out a short encoder stall without dropping frames. */
	private static final int POOL = 6;
	private static final ArrayDeque<ByteBuffer> FREE = new ArrayDeque<>();
	private static int allocated;
	private static int poolBytes;
	/** GPU readback buffers, reused frame to frame (render thread only). */
	private static final ArrayDeque<GpuBuffer> GPU_FREE = new ArrayDeque<>();
	private static long gpuBytes = -1;

	//? if >=26.3 {
	/*private static com.mojang.renderpearl.api.textures.GpuTexture scaled;
	private static com.mojang.renderpearl.api.textures.GpuTextureView scaledView;
	*///?} else if >=26.2 {
	/*private static com.mojang.blaze3d.textures.GpuTexture scaled;
	private static com.mojang.blaze3d.textures.GpuTextureView scaledView;
	*///?}

	private FrameGrabber() {
	}

	static synchronized void release(ByteBuffer buffer) {
		if (buffer.capacity() == poolBytes) {
			FREE.push(buffer);
		} else {
			allocated--;
		}
	}

	private static synchronized ByteBuffer acquire(int bytes) {
		if (bytes != poolBytes) {
			FREE.clear();
			allocated = 0;
			poolBytes = bytes;
		}
		if (!FREE.isEmpty()) {
			return FREE.pop();
		}
		if (allocated >= POOL) {
			return null;
		}
		allocated++;
		return ByteBuffer.allocateDirect(bytes);
	}

	private static GpuBuffer acquireGpu(long bytes) {
		//? if <1.21.5 {
		/*return null;
		*///?} else {
		if (bytes != gpuBytes) {
			GPU_FREE.forEach(GpuBuffer::close);
			GPU_FREE.clear();
			gpuBytes = bytes;
		}
		if (!GPU_FREE.isEmpty()) {
			return GPU_FREE.pop();
		}
		// 9 = USAGE_MAP_READ | USAGE_COPY_DST, exactly what vanilla's screenshot uses.
		return com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo clip frame", 9, (int) bytes); // int: 1.21.10's size is an int, widens on newer
		//?}
	}

	private static void releaseGpu(GpuBuffer buffer, long bytes) {
		if (bytes == gpuBytes && GPU_FREE.size() < POOL) {
			GPU_FREE.push(buffer);
		} else {
			buffer.close();
		}
	}

	/** Frees the pool (recording turned off). Buffers still in flight are dropped when they come back. */
	static void clear() {
		// Outside the lock: a running copy may need it to hand its buffer back.
		finishCopies();
		clearPools();
	}

	private static synchronized void clearPools() {
		FREE.clear();
		allocated = 0;
		poolBytes = -1;
		GPU_FREE.forEach(GpuBuffer::close);
		GPU_FREE.clear();
		gpuBytes = -1;
		//? if >=26.2 {
		/*if (scaled != null) {
			scaledView.close();
			scaled.close();
			scaled = null;
			scaledView = null;
		}
		*///?}
	}

	/** Starts an async capture of the current frame; false if skipped (pool busy / not ready). */
	static boolean grab(Sink sink) {
		return grab(sink, Integer.MAX_VALUE);
	}

	/**
	 * Like {@link #grab(Sink)}, but a frame taller than {@code maxHeight} may arrive already scaled
	 * down (aspect kept, even size) - the sink gets the size it really has.
	 */
	static boolean grab(Sink sink, int maxHeight) {
		return grab(sink, maxHeight, false);
	}

	/**
	 * With {@code topDown} (and {@link #canDeliverTopDown()}) the sink gets the top row first instead of the bottom row
	 * first, flipped for free inside the copy thread's bulk copy.
	 */
	static boolean grab(Sink sink, int maxHeight, boolean topDown) {
		drainDone();
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <1.21.5 {
		/*// 1.21.1 is OpenGL only: read the frame straight back (rows come bottom first, as the sink wants them).
		var fb = client.getFramebuffer();
		int w121 = fb.textureWidth;
		int h121 = fb.textureHeight;
		ByteBuffer out = acquire(w121 * h121 * 4);
		if (out == null) {
			return false;
		}
		com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, fb.fbo);
		out.clear();
		org.lwjgl.opengl.GL11.glPixelStorei(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT, 1);
		org.lwjgl.opengl.GL11.glReadPixels(0, 0, w121, h121, org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, out);
		com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, 0);
		IN_FLIGHT.incrementAndGet();
		COPIER.execute(() -> {
			try {
				sink.accept(out, w121, h121);
			} catch (Throwable t) {
				release(out);
			} finally {
				IN_FLIGHT.decrementAndGet();
			}
		});
		return true;
		*///?} else {
		//? if <26.1 {
		var texture = client.getFramebuffer().getColorAttachment();
		//?} else if <26.2 {
		/*var texture = client.getMainRenderTarget().getColorTexture();
		*///?} else {
		/*var texture = client.gameRenderer.mainRenderTarget().getColorTexture();
		*///?}
		if (texture == null) {
			return false;
		}
		int width = texture.getWidth(0);
		int height = texture.getHeight(0);
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		var encoder = device.createCommandEncoder();
		//? if >=26.3 {
		/*int outH = Math.min(height, maxHeight) & ~1;
		if (outH > 0 && outH < height) {
			int outW = Math.round(width * (outH / (float) height)) & ~1;
			if (scaled == null || scaled.getWidth(0) != outW || scaled.getHeight(0) != outH || scaled.getFormat() != texture.getFormat()) {
				if (scaled != null) {
					scaledView.close();
					scaled.close();
				}
				// 10 = USAGE_COPY_SRC | USAGE_RENDER_ATTACHMENT, like vanilla's Tracy frame capture target.
				scaled = device.createTexture("Velo clip frame (scaled)", 10, texture.getFormat(), outW, outH, 1, 1);
				scaledView = device.createTextureView(scaled);
			}
			//? if >=26.4 {
			/^try (var pass = encoder.createRenderPass(() -> "Velo clip downscale", net.minecraft.client.renderer.RenderPassLayouts.COLOR_ONLY, scaledView, java.util.Optional.empty())) {
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(net.minecraft.client.renderer.RenderPipelines.TRACY_BLIT,
						net.minecraft.client.renderer.RenderPassLayouts.COLOR_ONLY.subpass(0)));
			^///?} else {
			try (var pass = encoder.createRenderPass(() -> "Velo clip downscale", scaledView, java.util.Optional.empty())) {
				com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
				pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(net.minecraft.client.renderer.RenderPipelines.TRACY_BLIT));
			//?}
				pass.setUniform("InSampler", client.gameRenderer.mainRenderTarget().getColorTextureView(),
						com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.LINEAR));
				pass.draw(3, 1, 0, 0);
			}
			texture = scaled;
			width = outW;
			height = outH;
		}
		*///?} else if >=26.2 {
		/*int outH = Math.min(height, maxHeight) & ~1;
		if (outH > 0 && outH < height) {
			int outW = Math.round(width * (outH / (float) height)) & ~1;
			if (scaled == null || scaled.getWidth(0) != outW || scaled.getHeight(0) != outH || scaled.getFormat() != texture.getFormat()) {
				if (scaled != null) {
					scaledView.close();
					scaled.close();
				}
				// 10 = USAGE_COPY_SRC | USAGE_RENDER_ATTACHMENT, like vanilla's Tracy frame capture target.
				scaled = device.createTexture("Velo clip frame (scaled)", 10, texture.getFormat(), outW, outH, 1, 1);
				scaledView = device.createTextureView(scaled);
			}
			try (var pass = encoder.createRenderPass(() -> "Velo clip downscale", scaledView, java.util.Optional.empty())) {
				pass.setPipeline(net.minecraft.client.renderer.RenderPipelines.TRACY_BLIT);
				pass.bindTexture("InSampler", client.gameRenderer.mainRenderTarget().getColorTextureView(),
						com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.blaze3d.textures.FilterMode.LINEAR));
				pass.draw(3, 1, 0, 0);
			}
			texture = scaled;
			width = outW;
			height = outH;
		}
		*///?}
		int bytes = width * height * 4;
		ByteBuffer dest = acquire(bytes);
		if (dest == null) {
			return false;
		}
		final int w = width;
		final int h = height;
		GpuBuffer buffer = acquireGpu(bytes);
		final boolean bgra = VULKANMOD && vulkanModBgra(texture);
		//? if >=26.4 {
		/*Runnable ready = () -> {
		*///?} else {
		encoder.copyTextureToBuffer(texture, buffer, 0, () -> {
		//?}
			// Mapped here (render thread); the copy out of the mapping - several MB per captured frame from uncached
			// readback memory, 5-7% of the render thread with Clips on - runs on the copier thread. Unmapping and handing
			// the buffer back go into DONE, which only the render thread runs (drainDone), and stopping waits for copies.
			try {
				//? if <26.2 {
				var view = encoder.mapBuffer(buffer, true, false);
				//?} else {
				/*var view = buffer.map(true, false);
				*///?}
				ByteBuffer src = view.data();
				IN_FLIGHT.incrementAndGet();
				COPIER.execute(() -> {
					boolean handed = false;
					try {
						dest.clear();
						if (VULKANMOD) {
							normalizeVulkanMod(src, dest, w, h, bytes, bgra, topDown);
						} else if (topDown) {
							copyFlipped(src, dest, w, h);
						} else {
							dest.put(0, src, 0, Math.min(bytes, src.remaining()));
						}
						handed = true;
						sink.accept(dest, w, h);
					} catch (Throwable t) {
						if (!handed) {
							release(dest);
						}
					} finally {
						DONE.add(() -> {
							view.close();
							releaseGpu(buffer, bytes);
						});
						IN_FLIGHT.decrementAndGet();
					}
				});
			} catch (Throwable t) {
				release(dest);
				releaseGpu(buffer, bytes);
			}
		//? if >=26.4 {
		/*};
		// 26.4 dropped the readback callback: copy, fence, and run the mapping code once the fence signals (drainDone).
		encoder.copyTextureToBuffer(texture, buffer, 0, 0);
		READBACKS.add(new Readback(encoder.createFence(), ready));
		*///?} else {
		}, 0);
		//?}
		return true;
		//?}
	}

	//? if >=26.4 {
	/*private record Readback(com.mojang.renderpearl.api.commands.GpuFence fence, Runnable ready) {
	}

	private static final ArrayDeque<Readback> READBACKS = new ArrayDeque<>();

	/^* Render thread: starts the mapping of every readback whose copy has finished. ^/
	private static void drainReadbacks() {
		for (var it = READBACKS.iterator(); it.hasNext();) {
			var readback = it.next();
			boolean done;
			try {
				done = readback.fence().awaitCompletion(0L);
			} catch (Throwable t) {
				done = true;
			}
			if (done) {
				it.remove();
				try {
					readback.fence().close();
				} catch (Throwable ignored) {
				}
				readback.ready().run();
			}
		}
	}
	*///?}

	private static final java.util.concurrent.ExecutorService COPIER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "Velo clip frame copy");
		thread.setDaemon(true);
		return thread;
	});
	/** Unmaps + buffer hand-backs of finished copies, run on the render thread only. */
	private static final java.util.concurrent.ConcurrentLinkedQueue<Runnable> DONE = new java.util.concurrent.ConcurrentLinkedQueue<>();
	private static final java.util.concurrent.atomic.AtomicInteger IN_FLIGHT = new java.util.concurrent.atomic.AtomicInteger();

	static {
		// The game must not tear the GPU device down under a mapped readback buffer.
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> finishCopies());
	}

	/** Render thread: unmaps and hands back the buffers of finished copies. */
	private static void drainDone() {
		//? if >=26.4 {
		/*drainReadbacks();
		*///?}
		Runnable task;
		while ((task = DONE.poll()) != null) {
			try {
				task.run();
			} catch (Throwable ignored) {
				// a buffer closed meanwhile - nothing left to hand back
			}
		}
	}

	/** Render thread: waits (at most 2 s) for copies still running, then cleans up after them. */
	private static void finishCopies() {
		long until = System.nanoTime() + 2_000_000_000L;
		//? if >=26.4 {
		/*while (!READBACKS.isEmpty() && System.nanoTime() < until) {
			drainReadbacks();
		}
		*///?}
		while (IN_FLIGHT.get() > 0 && System.nanoTime() < until) {
			Thread.onSpinWait();
		}
		drainDone();
	}
}

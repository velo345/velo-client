package net.veloclient.velo.client.util;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;

/**
 * Frees the RAM copy of a texture that never changes after it reached the graphics card (2026-11-29, RAM pass):
 * {@link NativeImageBackedTexture} keeps its pixels in native memory for re-uploads - for cloaks, elytra, wings and
 * bodywear that's never needed, and an HD cloak is up to 8 MB, per design and per other player's custom cloak.
 *
 * <p>The big image is swapped for a 1x1 placeholder (closing a texture with no pixels at all throws on 26.x) - at the end
 * of the client tick, because callers still read the image after registering it (the elytra is painted from the cloak).
 * Not {@code MinecraftClient.execute}: on the render thread that often runs the task right away. 1.21.1 uploads
 * asynchronously, so nothing is freed there.
 */
public final class TextureMemory {

	private static final java.util.Queue<NativeImageBackedTexture> PENDING = new java.util.concurrent.ConcurrentLinkedQueue<>();

	private TextureMemory() {
	}

	/** Once, at client start. */
	public static void init() {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> drain());
	}

	/** Frees {@code texture}'s RAM pixels at the end of this tick (the GPU copy stays). */
	public static void dropPixelsLater(NativeImageBackedTexture texture) {
		//? if >=1.21.2 {
		PENDING.add(texture);
		//?}
	}

	private static void drain() {
		//? if >=1.21.2 {
		for (NativeImageBackedTexture texture; (texture = PENDING.poll()) != null; ) {
			try {
				//? if <26.1 {
				texture.setImage(new NativeImage(1, 1, false));
				//?} else {
				/*texture.setPixels(new NativeImage(1, 1, false));
				*///?}
			} catch (RuntimeException ignored) {
				// keeps its pixels
			}
		}
		//?}
	}
}

package net.veloclient.legacy.perf;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;

/**
 * 1.8.9 draws every frame into an offscreen framebuffer and then copies it to the window with a full-screen quad. Velo
 * draws straight into the window instead (one bind and one full-screen copy less per frame), and only keeps the
 * offscreen path while something needs to read the frame back: a post-processing shader (spectating a creeper or
 * enderman, Super Secret Settings) or spectator outlines. {@code -Dvelo.legacyFbo=true} restores vanilla.
 */
public final class DirectRendering {

	private static final boolean OFF = Boolean.getBoolean("velo.legacyFbo");

	private DirectRendering() {
	}

	/** True while {@code target} (the game's main framebuffer) is skipped this frame. */
	public static boolean skips(RenderTarget target) {
		if (OFF) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		if (target != mc.getRenderTarget()) {
			return false;
		}
		if (mc.gameRenderer != null && mc.gameRenderer.hasShader()) {
			return false;
		}
		return mc.player == null || !mc.player.isSpectator() || !mc.options.spectatorOutlinesKey.isPressed();
	}
}

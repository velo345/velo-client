package net.veloclient.legacy.perf;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;

/**
 * 1.8.9 draws every frame into an offscreen framebuffer and then copies it to the window with a full-screen quad. Velo
 * draws straight into the window instead (one bind and one full-screen copy less per frame), and only keeps the
 * offscreen path while something needs to read the frame back: a post-processing shader (spectating a creeper or
 * enderman, Super Secret Settings) or spectator outlines.
 *
 * <p>Opt-in ({@code -Dvelo.directRendering=true}): measured 2026-12-03 (RTX 3060, Linux, nested KWin) it was about a
 * third SLOWER than the vanilla offscreen path - drawing into the window's own framebuffer costs more than the copy saves.
 */
public final class DirectRendering {

	private static final boolean OFF = !Boolean.getBoolean("velo.directRendering");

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

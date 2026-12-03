package net.veloclient.legacy.perf;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;

/**
 * Velo's HUD drawn at most {@link #HZ} times a second into its own texture, and that texture laid over every frame -
 * at several hundred FPS the HUD elements (text atlases, panels, item icons: a hundred-odd draw calls) were redrawn
 * every single frame although they change far less often. Input (CPS clicks, keys) is still read every frame; only the
 * picture is reused, at most 1000/HZ ms old. Below {@link #MIN_FPS} it draws directly (a cache would only add the copy).
 * {@code -Dvelo.hudCache=false} turns it off.
 *
 * <p>The texture holds premultiplied colour: every blend while drawing into it uses ONE / ONE_MINUS_SRC_ALPHA for the
 * alpha channel (Velo's drawing does already), and it is laid over with ONE / ONE_MINUS_SRC_ALPHA.
 */
public final class HudCache {

	private static final boolean OFF = !Boolean.parseBoolean(System.getProperty("velo.hudCache", "true"));
	static final int HZ = Integer.getInteger("velo.hudCacheHz", 144);
	private static final int MIN_FPS = 240;
	private static RenderTarget target;
	private static long nextAt;
	/** Bumped when something forces a redraw (a module switched, a setting changed). */
	private static volatile boolean dirty = true;

	private HudCache() {
	}

	public static void invalidate() {
		dirty = true;
	}

	/** Whether this frame should go through the cache at all. */
	public static boolean usable(Minecraft mc) {
		return !OFF && GLX.useFbo() && Minecraft.getCurrentFps() >= MIN_FPS;
	}

	/** True when the cached picture must be redrawn now; then {@link #beginCapture} / {@link #endCapture} wrap the drawing. */
	public static boolean due(Minecraft mc) {
		long now = System.nanoTime();
		if (dirty || target == null || target.width != mc.width || target.height != mc.height || now >= nextAt) {
			nextAt = now + 1_000_000_000L / HZ;
			dirty = false;
			return true;
		}
		return false;
	}

	public static void beginCapture(Minecraft mc) {
		if (target == null || target.width != mc.width || target.height != mc.height) {
			if (target != null) {
				target.destroyBuffers();
			}
			target = new RenderTarget(mc.width, mc.height, true);
			target.setClearColor(0f, 0f, 0f, 0f);
		}
		target.clear();
		target.bindWrite(true);
	}

	public static void endCapture(Minecraft mc) {
		mc.getRenderTarget().bindWrite(true);
	}

	/** Lays the cached HUD over the frame (GUI projection is set up by the caller). */
	public static void draw(int guiW, int guiH) {
		if (target == null) {
			return;
		}
		GlStateManager.enableTexture();
		GlStateManager.enableBlend();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableDepthTest();
		GlStateManager.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		GlStateManager.bindTexture(target.colorTextureId);
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX);
		b.vertex(0, guiH, 0).texture(0, 0).nextVertex();
		b.vertex(guiW, guiH, 0).texture(1, 0).nextVertex();
		b.vertex(guiW, 0, 0).texture(1, 1).nextVertex();
		b.vertex(0, 0, 0).texture(0, 1).nextVertex();
		t.end();
		GlStateManager.enableDepthTest();
		GlStateManager.enableAlphaTest();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
	}
}

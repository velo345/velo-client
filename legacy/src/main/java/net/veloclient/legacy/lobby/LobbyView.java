package net.veloclient.legacy.lobby;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * Draws the remembered place behind the title screen with the old fixed-function pipeline: a height field in one display
 * list, fog, a sky gradient and a slow camera drift. The style (clear, dusk, misty) only changes colours and fog, so
 * the list is rebuilt when it changes. Any failure turns it off for the session and the normal panorama stays.
 */
public final class LobbyView {

	private static final float FADE_SECONDS = 0.9f;

	private static LobbyScene scene;
	private static boolean loaded;
	private static boolean broken;
	private static String builtStyle;
	private static int landList = -1, waterList = -1;
	private static long openedAt;

	private LobbyView() {
	}

	/** The style's numbers. */
	private static final class Style {
		final int skyTop, horizon;
		final float fogStart, fogEnd;
		final float r, g, b;
		final float desaturate;

		Style(int skyTop, int horizon, float fogStart, float fogEnd, float r, float g, float b, float desaturate) {
			this.skyTop = skyTop;
			this.horizon = horizon;
			this.fogStart = fogStart;
			this.fogEnd = fogEnd;
			this.r = r;
			this.g = g;
			this.b = b;
			this.desaturate = desaturate;
		}
	}

	private static Style style(String name) {
		switch (name) {
			case "dusk":
				return new Style(0x2A2F66, 0xFF9A5C, 22f, 78f, 0.95f, 0.66f, 0.52f, 0f);
			case "misty":
				return new Style(0xAEB9C4, 0xC3CBD2, 3f, 52f, 0.92f, 0.96f, 1.0f, 0.3f);
			default:
				return new Style(0x5E94F5, 0xBFDBFF, 34f, 80f, 1f, 1f, 1f, 0f);
		}
	}

	/** The title screen opens: look for a newer stored scene and restart the fade. */
	public static void opened() {
		openedAt = System.nanoTime();
		if (broken) {
			return;
		}
		try {
			LobbyScene fresh = LobbyScene.read(LobbyScene.file());
			if (fresh != null && (scene == null || fresh.savedAt != scene.savedAt)) {
				scene = fresh;
				builtStyle = null;
			}
			loaded = true;
		} catch (Throwable t) {
			broken = true;
		}
	}

	/** Draws the place instead of the panorama; false when there is none (the caller keeps the panorama). */
	public static boolean draw(Minecraft mc, int width, int height) {
		if (broken || !loaded || scene == null || "off".equals(LobbyPrefs.style())) {
			return false;
		}
		try {
			String name = LobbyPrefs.style();
			Style style = style(name);
			if (!name.equals(builtStyle)) {
				build(style);
				builtStyle = name;
			}
			render(mc, width, height, style);
			return true;
		} catch (Throwable t) {
			broken = true;
			restoreState();
			return false;
		}
	}

	private static float channel(int rgb, int shift) {
		return (rgb >> shift & 255) / 255f;
	}

	private static void sky(Style s, int width, int height) {
		GlStateManager.disableTexture();
		GlStateManager.disableDepthTest();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableBlend();
		GlStateManager.disableCull();   // drawn clockwise, the GUI would cull it
		GL11.glShadeModel(GL11.GL_SMOOTH);
		int mid = (int) (height * 0.6f);
		GL11.glBegin(GL11.GL_QUADS);
		GL11.glColor3f(channel(s.skyTop, 16), channel(s.skyTop, 8), channel(s.skyTop, 0));
		GL11.glVertex2f(0, 0);
		GL11.glVertex2f(width, 0);
		GL11.glColor3f(channel(s.horizon, 16), channel(s.horizon, 8), channel(s.horizon, 0));
		GL11.glVertex2f(width, mid);
		GL11.glVertex2f(0, mid);
		GL11.glVertex2f(0, mid);
		GL11.glVertex2f(width, mid);
		GL11.glVertex2f(width, height);
		GL11.glVertex2f(0, height);
		GL11.glEnd();
	}

	private static void render(Minecraft mc, int width, int height, Style s) {
		float t = (System.nanoTime() - openedAt) / 1_000_000_000f;
		sky(s, width, height);

		float aspect = (float) mc.width / Math.max(1, mc.height);
		float near = 0.1f, far = 220f;
		float top = near * (float) Math.tan(Math.toRadians(32.5));
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();
		GL11.glFrustum(-top * aspect, top * aspect, -top, top, near, far);
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.pushMatrix();
		GlStateManager.loadIdentity();

		float yaw = scene.yaw + (float) Math.sin(t * 0.06) * 14f;
		float drift = ((float) Math.sin(t * 0.05) + 1f) * 5f;
		double rad = Math.toRadians(yaw);
		float cx = scene.x + (float) (-Math.sin(rad) * drift);
		float cz = scene.z + (float) (Math.cos(rad) * drift);
		float cy = scene.y + (float) Math.sin(t * 0.11) * 0.6f;
		GL11.glRotatef(8f, 1f, 0f, 0f);
		GL11.glRotatef(yaw + 180f, 0f, 1f, 0f);
		GL11.glTranslatef(-cx, -cy, -cz);

		GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
		GlStateManager.enableDepthTest();
		GlStateManager.depthFunc(GL11.GL_LEQUAL);
		GlStateManager.depthMask(true);
		GlStateManager.disableCull();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableLighting();
		GlStateManager.disableTexture();
		GlStateManager.enableFog();
		GlStateManager.fogMode(GL11.GL_LINEAR);
		GlStateManager.fogStart(s.fogStart);
		GlStateManager.fogEnd(s.fogEnd);
		java.nio.FloatBuffer fog = org.lwjgl.BufferUtils.createFloatBuffer(4);
		fog.put(channel(s.horizon, 16)).put(channel(s.horizon, 8)).put(channel(s.horizon, 0)).put(1f).flip();
		GL11.glFog(GL11.GL_FOG_COLOR, fog);

		GL11.glCallList(landList);
		GlStateManager.enableBlend();
		GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.depthMask(false);
		GL11.glCallList(waterList);

		restoreState();
		GlStateManager.matrixMode(GL11.GL_PROJECTION);
		GlStateManager.popMatrix();
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.popMatrix();

		// a little shade so the menu stays readable, and the fade in from black
		float fade = Math.max(0f, 1f - t / FADE_SECONDS);
		GlStateManager.disableTexture();
		GlStateManager.enableBlend();
		GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GL11.glBegin(GL11.GL_QUADS);
		GL11.glColor4f(0f, 0f, 0f, Math.min(1f, 0.22f + fade));
		GL11.glVertex2f(0, 0);
		GL11.glVertex2f(0, height);
		GL11.glVertex2f(width, height);
		GL11.glVertex2f(width, 0);
		GL11.glEnd();
		GL11.glColor4f(1f, 1f, 1f, 1f);
		GlStateManager.enableTexture();
		GlStateManager.disableBlend();
	}

	/** Back to what the screens expect: depth written and cleared, no fog, no stray colour. */
	private static void restoreState() {
		GlStateManager.disableFog();
		GlStateManager.depthMask(true);
		GlStateManager.enableCull();
		GlStateManager.enableAlphaTest();
		GlStateManager.enableTexture();
		GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
		GL11.glColor4f(1f, 1f, 1f, 1f);
	}

	// ---------------------------------------------------------------- the display lists

	private static int shade(int rgb, int shift, float k, float tint, Style s, float grey) {
		float v = (rgb >> shift & 255) / 255f;
		v = v * (1f - s.desaturate) + grey * s.desaturate;
		return Math.min(255, Math.round(v * k * tint * 255f));
	}

	private static void color(int rgb, float k, Style s) {
		float grey = (channel(rgb, 16) + channel(rgb, 8) + channel(rgb, 0)) / 3f;
		GL11.glColor3ub((byte) shade(rgb, 16, k, s.r, s, grey), (byte) shade(rgb, 8, k, s.g, s, grey), (byte) shade(rgb, 0, k, s.b, s, grey));
	}

	private static void build(Style s) {
		if (landList < 0) {
			landList = GL11.glGenLists(2);
			waterList = landList + 1;
		}
		int size = LobbyScene.SIZE;
		GL11.glNewList(landList, GL11.GL_COMPILE);
		GL11.glBegin(GL11.GL_QUADS);
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int i = z * size + x;
				float h = scene.top[i];
				int rgb = scene.rgb[i];
				color(rgb, 1f, s);
				GL11.glVertex3f(x, h, z);
				GL11.glVertex3f(x, h, z + 1);
				GL11.glVertex3f(x + 1, h, z + 1);
				GL11.glVertex3f(x + 1, h, z);
				// walls toward lower neighbours
				if (x > 0 && scene.top[i - 1] < h) {
					float low = scene.top[i - 1];
					color(rgb, 0.78f, s);
					GL11.glVertex3f(x, h, z);
					GL11.glVertex3f(x, low, z);
					GL11.glVertex3f(x, low, z + 1);
					GL11.glVertex3f(x, h, z + 1);
				}
				if (x < size - 1 && scene.top[i + 1] < h) {
					float low = scene.top[i + 1];
					color(rgb, 0.78f, s);
					GL11.glVertex3f(x + 1, h, z);
					GL11.glVertex3f(x + 1, h, z + 1);
					GL11.glVertex3f(x + 1, low, z + 1);
					GL11.glVertex3f(x + 1, low, z);
				}
				if (z > 0 && scene.top[i - size] < h) {
					float low = scene.top[i - size];
					color(rgb, 0.64f, s);
					GL11.glVertex3f(x, h, z);
					GL11.glVertex3f(x + 1, h, z);
					GL11.glVertex3f(x + 1, low, z);
					GL11.glVertex3f(x, low, z);
				}
				if (z < size - 1 && scene.top[i + size] < h) {
					float low = scene.top[i + size];
					color(rgb, 0.64f, s);
					GL11.glVertex3f(x, h, z + 1);
					GL11.glVertex3f(x, low, z + 1);
					GL11.glVertex3f(x + 1, low, z + 1);
					GL11.glVertex3f(x + 1, h, z + 1);
				}
			}
		}
		GL11.glEnd();
		GL11.glEndList();

		GL11.glNewList(waterList, GL11.GL_COMPILE);
		GL11.glBegin(GL11.GL_QUADS);
		float grey = 0.45f;
		int wr = shade(0x3F76E4, 16, 0.95f, s.r, s, grey), wg = shade(0x3F76E4, 8, 0.95f, s.g, s, grey), wb = shade(0x3F76E4, 0, 0.95f, s.b, s, grey);
		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int wl = scene.water[z * size + x];
				if (wl == LobbyScene.NO_WATER) {
					continue;
				}
				float y = wl - 0.12f;
				GL11.glColor4ub((byte) wr, (byte) wg, (byte) wb, (byte) 200);
				GL11.glVertex3f(x, y, z);
				GL11.glVertex3f(x, y, z + 1);
				GL11.glVertex3f(x + 1, y, z + 1);
				GL11.glVertex3f(x + 1, y, z);
			}
		}
		GL11.glEnd();
		GL11.glEndList();
	}
}

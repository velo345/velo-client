package net.veloclient.legacy.waypoint;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.VFont;
import net.veloclient.legacy.ui.Verts;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.util.List;

/** Waypoints on screen: beams in the world (seen through terrain) and, over the HUD, markers, names and edge arrows. */
public final class WaypointView {

	private static final FloatBuffer BUFFER = BufferUtils.createFloatBuffer(16);
	private static final float[] MODEL = new float[16];
	private static final float[] PROJ = new float[16];
	private static double camX;
	private static double camY;
	private static double camZ;
	private static boolean captured;

	private static final int MAX_LABELS = 64;
	private static final float[] TAKEN = new float[MAX_LABELS * 4];
	private static int takenCount;
	private static Waypoint[] order = new Waypoint[0];
	private static double[] distance = new double[0];

	/** The tick fraction of the frame being drawn. */
	public static float partial = 1f;
	private static String toast;
	private static long toastUntil;

	private WaypointView() {
	}

	static void toast(String text) {
		toast = text;
		toastUntil = System.currentTimeMillis() + 3500;
	}

	private static boolean active() {
		WaypointsModule m = WaypointsModule.get();
		return m != null && m.enabled();
	}

	// ---------------------------------------------------------------- world pass

	/** Called while the camera's matrices are set up: remembers them for the labels and draws the beams. */
	public static void world(float tickDelta) {
		captured = false;
		partial = tickDelta;
		Minecraft mc = Minecraft.getInstance();
		Entity camera = mc.getCamera();
		if (!active() || mc.world == null || camera == null) {
			return;
		}
		List<Waypoint> list = Waypoints.here();
		if (list.isEmpty()) {
			return;
		}
		camX = camera.lastX + (camera.x - camera.lastX) * tickDelta;
		camY = camera.lastY + (camera.y - camera.lastY) * tickDelta;
		camZ = camera.lastZ + (camera.z - camera.lastZ) * tickDelta;
		BUFFER.clear();
		GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, BUFFER);
		BUFFER.get(MODEL);
		BUFFER.clear();
		GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, BUFFER);
		BUFFER.get(PROJ);
		captured = true;
		WaypointsModule settings = WaypointsModule.get();
		if (!settings.beams.value) {
			return;
		}
		GlStateManager.disableTexture();
		GlStateManager.disableLighting();
		GlStateManager.disableFog();
		GlStateManager.disableCull();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableDepthTest();
		GlStateManager.depthMask(false);
		GlStateManager.enableBlend();
		GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_COLOR);
		double reach = Math.max(32, mc.options.viewDistance * 16.0);
		double max = settings.maxDistance.value;
		float opacity = (float) (settings.beamOpacity.value / 100.0);
		for (int i = 0; i < list.size(); i++) {
			Waypoint w = list.get(i);
			double dx = w.blockX() + 0.5 - camX;
			double dz = w.blockZ() + 0.5 - camZ;
			double flat = Math.sqrt(dx * dx + dz * dz);
			double dy = w.blockY() - camY;
			double dist = Math.sqrt(flat * flat + dy * dy);
			if (max > 0 && dist > max) {
				continue;
			}
			float fade = (float) Math.max(0, Math.min(1, (flat - 3) / 10));
			if (fade > 0) {
				// past the far plane: pulled in along its direction
				double k = flat > reach ? reach / flat : 1;
				column(dx * k, -camY, 256 - camY, dz * k, 0.12, w.color, (int) (255 * opacity * fade));
				column(dx * k, -camY, 256 - camY, dz * k, 0.32, w.color, (int) (70 * opacity * fade));
			}
		}
		WORLD.into(b);
		t.end();
		GL11.glLineWidth(2f);
		b.begin(GL11.GL_LINES, DefaultVertexFormat.POSITION_COLOR);
		for (int i = 0; i < list.size(); i++) {
			Waypoint w = list.get(i);
			double x = w.blockX() - camX;
			double y = w.blockY() - camY;
			double z = w.blockZ() - camZ;
			if (x * x + y * y + z * z < reach * reach) {
				box(x, y, z, w.color);
			}
		}
		WORLD.into(b);
		t.end();
		GL11.glLineWidth(1f);
		GlStateManager.depthMask(true);
		GlStateManager.enableDepthTest();
		GlStateManager.enableAlphaTest();
		GlStateManager.enableCull();
		GlStateManager.disableBlend();
		GlStateManager.enableTexture();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	private static final Verts WORLD = new Verts(4);

	private static void v(double x, double y, double z, int c, int a) {
		WORLD.color((float) x, (float) y, (float) z, a << 24 | (c & 0xFFFFFF));
	}

	private static void column(double x, double y0, double y1, double z, double r, int c, int a) {
		v(x - r, y0, z - r, c, a);
		v(x - r, y1, z - r, c, a);
		v(x + r, y1, z - r, c, a);
		v(x + r, y0, z - r, c, a);
		v(x - r, y0, z + r, c, a);
		v(x + r, y0, z + r, c, a);
		v(x + r, y1, z + r, c, a);
		v(x - r, y1, z + r, c, a);
		v(x - r, y0, z - r, c, a);
		v(x - r, y0, z + r, c, a);
		v(x - r, y1, z + r, c, a);
		v(x - r, y1, z - r, c, a);
		v(x + r, y0, z - r, c, a);
		v(x + r, y1, z - r, c, a);
		v(x + r, y1, z + r, c, a);
		v(x + r, y0, z + r, c, a);
	}

	private static void box(double x, double y, double z, int c) {
		for (int i = 0; i < 4; i++) {
			double ax = i == 1 || i == 2 ? 1 : 0, az = i >= 2 ? 1 : 0;
			int j = (i + 1) % 4;
			double bx = j == 1 || j == 2 ? 1 : 0, bz = j >= 2 ? 1 : 0;
			v(x + ax, y, z + az, c, 255);
			v(x + bx, y, z + bz, c, 255);
			v(x + ax, y + 1, z + az, c, 255);
			v(x + bx, y + 1, z + bz, c, 255);
			v(x + ax, y, z + az, c, 255);
			v(x + ax, y + 1, z + az, c, 255);
		}
	}

	// ---------------------------------------------------------------- over the HUD

	/** Markers, names, arrows and the toast, after the vanilla HUD (GUI projection). */
	public static void overlay() {
		Minecraft mc = Minecraft.getInstance();
		boolean toasting = toast != null && System.currentTimeMillis() < toastUntil;
		boolean labels = captured && active();
		if (!toasting && !labels || mc.world == null || mc.player == null) {
			return;
		}
		Window window = new Window(mc);
		int gs = window.getScale();
		float unit = Math.max(1f, mc.height / 540f);
		float k = unit / gs;
		float dev = Gfx.dev;
		GlStateManager.pushMatrix();
		GlStateManager.scalef(k, k, 1f);
		Gfx.dev = unit;
		GlStateManager.disableDepthTest();
		GlStateManager.enableBlend();
		try {
			float sw = mc.width / unit;
			float sh = mc.height / unit;
			if (labels) {
				Gfx.hold();
				try {
					markers(sw, sh);
				} finally {
					Gfx.release();
				}
			}
			if (toasting) {
				VFont f = VFont.of(VFont.GEIST_BOLD, 11f);
				float w = f.width(toast) + 24f;
				Gfx.round((sw - w) / 2f, sh - 96f, w, 22f, 11f, 0xE2141417);
				f.draw(toast, (sw - w) / 2f + 12f, sh - 85f - f.capHeight() / 2f, 0xFFFFFFFF);
			}
		} finally {
			GlStateManager.popMatrix();
			Gfx.dev = dev;
			GlStateManager.enableDepthTest();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
	}

	private static void markers(float sw, float sh) {
		List<Waypoint> list = Waypoints.here();
		int n = list.size();
		if (order.length < n) {
			order = new Waypoint[n + 16];
			distance = new double[n + 16];
		}
		// nearest first, so it keeps its label when two overlap
		for (int i = 0; i < n; i++) {
			Waypoint w = list.get(i);
			double dx = w.blockX() + 0.5 - camX, dy = w.blockY() - camY, dz = w.blockZ() + 0.5 - camZ;
			double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
			int j = i - 1;
			while (j >= 0 && distance[j] > d) {
				distance[j + 1] = distance[j];
				order[j + 1] = order[j];
				j--;
			}
			distance[j + 1] = d;
			order[j + 1] = w;
		}
		WaypointsModule settings = WaypointsModule.get();
		float size = (float) (settings.markerScale.value / 100.0);
		VFont name = VFont.of(VFont.GEIST_BOLD, 10f * size);
		VFont small = VFont.of(VFont.MONO, 8.5f * size);
		takenCount = 0;
		for (int i = 0; i < n; i++) {
			Waypoint w = order[i];
			double d = distance[i];
			if (d < 2.5 || settings.maxDistance.value > 0 && d > settings.maxDistance.value) {
				continue;
			}
			float x = (float) (w.blockX() + 0.5 - camX);
			float y = (float) (w.blockY() + 1.4 - camY);
			float z = (float) (w.blockZ() + 0.5 - camZ);
			float ex = MODEL[0] * x + MODEL[4] * y + MODEL[8] * z + MODEL[12];
			float ey = MODEL[1] * x + MODEL[5] * y + MODEL[9] * z + MODEL[13];
			float ez = MODEL[2] * x + MODEL[6] * y + MODEL[10] * z + MODEL[14];
			float cx = PROJ[0] * ex + PROJ[4] * ey + PROJ[8] * ez + PROJ[12];
			float cy = PROJ[1] * ex + PROJ[5] * ey + PROJ[9] * ez + PROJ[13];
			float cw = PROJ[3] * ex + PROJ[7] * ey + PROJ[11] * ez + PROJ[15];
			float px = cw > 0 ? (cx / cw + 1f) * 0.5f * sw : -1;
			float py = cw > 0 ? (1f - cy / cw) * 0.5f * sh : -1;
			if (cw <= 0 || px < 0 || px > sw || py < 0 || py > sh) {
				if (settings.arrows.value) {
					arrow((float) Math.atan2(-ey, ex), sw, sh, 6f * size, w.color);
				}
				continue;
			}
			marker(px, py, 4.5f * size, w);
			boolean near = Math.hypot(px - sw / 2f, py - sh / 2f) < 45 || d < 40 || w.name.equals(Waypoints.LATEST_DEATH);
			String dist = settings.showDistance.value ? (int) Math.round(d) + "m" : null;
			if (!near && dist == null) {
				continue;
			}
			float bw = Math.max(near ? name.width(w.name) : 0, dist == null ? 0 : small.width(dist)) + 8f;
			float bh = (near ? 12f * size : 0) + (dist != null ? 11f * size : 0) + 3f;
			float bx = px - bw / 2f;
			float by = py + 7f * size;
			if (!claim(bx, by, bw, bh)) {
				continue;
			}
			Gfx.round(bx, by, bw, bh, 4f, 0xA0101014);
			float ty = by + 1.5f;
			if (near) {
				name.draw(w.name, px - name.width(w.name) / 2f, ty + (12f * size - name.capHeight()) / 2f, 0xFFFFFFFF);
				ty += 12f * size;
			}
			if (dist != null) {
				small.draw(dist, px - small.width(dist) / 2f, ty + (11f * size - small.capHeight()) / 2f, 0xC8FFFFFF);
			}
		}
	}

	private static boolean claim(float x, float y, float w, float h) {
		for (int i = 0; i < takenCount * 4; i += 4) {
			if (x < TAKEN[i] + TAKEN[i + 2] && x + w > TAKEN[i] && y < TAKEN[i + 1] + TAKEN[i + 3] && y + h > TAKEN[i + 1]) {
				return false;
			}
		}
		if (takenCount < MAX_LABELS) {
			int i = takenCount++ * 4;
			TAKEN[i] = x;
			TAKEN[i + 1] = y;
			TAKEN[i + 2] = w;
			TAKEN[i + 3] = h;
		}
		return true;
	}

	/** A waypoint's mark: a ringed dot, a cross for a death. */
	public static void marker(float x, float y, float r, Waypoint w) {
		Gfx.round(x - r - 1.2f, y - r - 1.2f, (r + 1.2f) * 2, (r + 1.2f) * 2, r + 1.2f, 0xD0101014);
		Gfx.round(x - r, y - r, r * 2, r * 2, r, w.color | 0xFF000000);
		if (w.death) {
			float a = r * 0.5f;
			line(x - a, y - a, x + a, y + a, r * 0.34f, 0xFFFFFFFF);
			line(x - a, y + a, x + a, y - a, r * 0.34f, 0xFFFFFFFF);
		}
	}

	private static void line(float x0, float y0, float x1, float y1, float width, int color) {
		float dx = x1 - x0, dy = y1 - y0;
		float len = (float) Math.sqrt(dx * dx + dy * dy);
		float nx = -dy / len * width / 2f, ny = dx / len * width / 2f;
		triangle(x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, color);
		triangle(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, color);
	}

	public static void triangle(float ax, float ay, float bx, float by, float cx, float cy, int c) {
		if (Gfx.heldTriangle(ax, ay, bx, by, cx, cy, c)) {
			return;
		}
		GlStateManager.enableBlend();
		GlStateManager.disableTexture();
		GlStateManager.disableCull();
		GlStateManager.disableAlphaTest();
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
		WORLD.color(ax, ay, 0f, c);
		WORLD.color(bx, by, 0f, c);
		WORLD.color(cx, cy, 0f, c);
		WORLD.into(b);
		t.end();
		GlStateManager.enableAlphaTest();
		GlStateManager.enableCull();
		GlStateManager.enableTexture();
	}

	/** An arrowhead with a notched back pointing along {@code angle} (0 = right), centred on (x, y). */
	public static void arrowHead(float x, float y, float angle, float size, int color) {
		float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
		float tipX = x + cos * size, tipY = y + sin * size;
		float notchX = x - cos * size * 0.28f, notchY = y - sin * size * 0.28f;
		float bx = x - cos * size * 0.62f, by = y - sin * size * 0.62f;
		float sx = -sin * size * 0.62f, sy = cos * size * 0.62f;
		triangle(tipX, tipY, bx + sx, by + sy, notchX, notchY, color);
		triangle(tipX, tipY, notchX, notchY, bx - sx, by - sy, color);
	}

	private static void arrow(float angle, float sw, float sh, float size, int color) {
		float x = sw / 2f + (float) Math.cos(angle) * (sw / 2f - 22f);
		float y = sh / 2f + (float) Math.sin(angle) * (sh / 2f - 22f);
		arrowHead(x, y, angle, size + 1.6f, 0xD0101014);
		arrowHead(x, y, angle, size, color | 0xFF000000);
	}
}

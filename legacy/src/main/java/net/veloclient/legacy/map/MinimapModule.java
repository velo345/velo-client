package net.veloclient.legacy.map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.veloclient.legacy.feature.HudKit;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Setting;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.waypoint.Waypoint;
import net.veloclient.legacy.waypoint.WaypointView;
import net.veloclient.legacy.waypoint.Waypoints;
import net.veloclient.legacy.waypoint.WaypointsModule;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * The minimap: a window of the map around the player, composed on the map thread a few times a second into one texture
 * and drawn as a single shape whose texture coordinates turn with the player.
 */
public final class MinimapModule extends LegacyModule {

	/** Blocks in the texture: enough for the widest range turned by 45 degrees plus the walk between two updates. */
	private static final int TEX = 352;
	private static final int BACK = 0xFF15161A;

	private final Setting.Slider size = add(new Setting.Slider("Size", 70, 200, 5, 100, ""));
	private final Setting.Slider range = add(new Setting.Slider("View Range", 32, 112, 8, 64, " blocks"));
	private final Setting.Choice shape = add(new Setting.Choice("Shape", "Square", "Square", "Round"));
	private final Setting.Toggle rotate = add(new Setting.Toggle("Rotate With Player", true));
	private final Setting.Toggle compass = add(new Setting.Toggle("Compass Letters", true));
	private final Setting.Toggle arrow = add(new Setting.Toggle("Show Arrow", true));
	private final Setting.Toggle coordinates = add(new Setting.Toggle("Show Coordinates", true));
	private final Setting.Toggle facing = add(new Setting.Toggle("Show Facing", true));

	private DynamicTexture texture;
	/** Written by the map thread while {@code pending && !ready}, read by the render thread after. */
	private final int[] pixels = new int[TEX * TEX];
	private final int[] noBiomes = new int[0];
	private volatile boolean ready;
	private boolean pending;
	private int pendingX;
	private int pendingZ;
	private MapData pendingData;
	private int originX;
	private int originZ;
	private MapData shown;
	private long nextAt;
	private String coordsText = "";
	private int lastX = Integer.MIN_VALUE;
	private int lastY;
	private int lastZ;
	private int lastFacing = -1;

	public MinimapModule() {
		super("minimap", "Minimap", "HUD", "The terrain around you, turning with you, with your waypoints.", true, false, 0.995f, 0.01f);
	}

	private void update(Minecraft mc) {
		MapData data = MapEngine.data();
		if (data == null) {
			shown = null;
			return;
		}
		if (ready) {
			if (texture == null) {
				texture = new DynamicTexture(TEX, TEX);
			}
			System.arraycopy(pixels, 0, texture.getPixels(), 0, pixels.length);
			texture.upload();
			originX = pendingX;
			originZ = pendingZ;
			shown = pendingData;
			ready = false;
			pending = false;
		}
		long now = System.currentTimeMillis();
		if (!pending && now >= nextAt) {
			nextAt = now + 250;
			pending = true;
			pendingData = data;
			pendingX = (int) Math.floor(mc.player.x) - TEX / 2;
			pendingZ = (int) Math.floor(mc.player.z) - TEX / 2;
			int x0 = pendingX, z0 = pendingZ;
			String layer = MapEngine.layer();
			MapEngine.run(() -> {
				try {
					compose(data, layer, x0, z0);
				} finally {
					ready = true;
				}
			});
		}
	}

	private void compose(MapData data, String layer, int x0, int z0) {
		for (int rz = z0 >> 8; rz <= (z0 + TEX - 1) >> 8; rz++) {
			for (int rx = x0 >> 8; rx <= (x0 + TEX - 1) >> 8; rx++) {
				MapData.Region r = data.region(layer, rx, rz, false);
				int fromX = Math.max(x0, rx << 8), toX = Math.min(x0 + TEX, (rx + 1) << 8);
				int fromZ = Math.max(z0, rz << 8), toZ = Math.min(z0 + TEX, (rz + 1) << 8);
				for (int z = fromZ; z < toZ; z++) {
					int out = (z - z0) * TEX + fromX - x0;
					int in = (z & 255) * MapData.SIZE + (fromX & 255);
					for (int x = fromX; x < toX; x++, in++, out++) {
						int c = r == null ? 0 : MapShading.pixel(data, r, in, MapShading.SURFACE, noBiomes);
						pixels[out] = c == 0 ? BACK : c;
					}
				}
			}
		}
	}

	@Override
	public int[] render(Minecraft mc, int x, int y, boolean preview) {
		if (mc.player == null || mc.world == null) {
			return new int[] {0, 0};
		}
		update(mc);
		int s = (int) Math.round(size.value);
		float half = s / 2f, cx = x + half, cy = y + half;
		boolean round = shape.is("Round");
		float corner = round ? half : 5f;
		Gfx.round(x, y, s, s, corner, 0xFF0E0F14);
		float inner = half - 1.5f;
		float scale = inner / (float) range.value;
		float partial = WaypointView.partial;
		double px = mc.player.lastX + (mc.player.x - mc.player.lastX) * partial;
		double pz = mc.player.lastZ + (mc.player.z - mc.player.lastZ) * partial;
		float yaw = mc.player.lastYaw + (mc.player.yaw - mc.player.lastYaw) * partial;
		double turn = rotate.value ? Math.toRadians(180 - yaw) : 0;
		float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
		if (texture != null && shown != null && shown == MapEngine.data()) {
			terrain(cx, cy, inner, scale, cos, sin, round, px, pz);
		}
		Gfx.stroke(x, y, s, s, corner, 2f, 0xFF0E0F14);
		if (WaypointsModule.showOnMinimap()) {
			List<Waypoint> list = Waypoints.here();
			Gfx.hold();
			try {
				for (int i = 0; i < list.size(); i++) {
					Waypoint w = list.get(i);
					float dx = (float) (w.blockX() + 0.5 - px) * scale, dz = (float) (w.blockZ() + 0.5 - pz) * scale;
					float sx = dx * cos - dz * sin, sy = dx * sin + dz * cos;
					float limit = inner - 3f;
					float reach = round ? (float) Math.sqrt(sx * sx + sy * sy) : Math.max(Math.abs(sx), Math.abs(sy));
					float r = 3f;
					if (reach > limit) {
						// out of range: a small dot on the rim, clear of the letters and the terrain
						sx *= (half - 1f) / reach;
						sy *= (half - 1f) / reach;
						r = 1.8f;
					}
					WaypointView.marker(cx + sx, cy + sy, r, w);
				}
			} finally {
				Gfx.release();
			}
		}
		if (compass.value) {
			compassLetters(mc, cx, cy, inner - 7f, cos, sin, round);
		}
		if (arrow.value) {
			float angle = (float) (rotate.value ? -Math.PI / 2 : Math.toRadians(yaw + 90));
			Gfx.hold();
			try {
				WaypointView.arrowHead(cx, cy, angle, 6.5f, 0xE0101014);
				WaypointView.arrowHead(cx, cy, angle, 5f, 0xFFFF4747);
			} finally {
				Gfx.release();
			}
		}
		int height = s;
		int bx = (int) Math.floor(px), by = (int) Math.floor(mc.player.getShape().minY), bz = (int) Math.floor(pz);
		int dir = Math.floorMod(Math.round(yaw / 90f), 4);
		if (coordinates.value || facing.value) {
			if (bx != lastX || by != lastY || bz != lastZ || dir != lastFacing) {
				lastX = bx;
				lastY = by;
				lastZ = bz;
				lastFacing = dir;
				String d = new String[] {"South", "West", "North", "East"}[dir];
				coordsText = coordinates.value ? bx + ", " + by + ", " + bz + (facing.value ? "  " + d.charAt(0) : "") : d;
			}
			int w = HudKit.width(mc, coordsText);
			int tx = x + (s - w) / 2;
			HudKit.panel(tx - 6, y + s + 3, w + 12, 14);
			HudKit.text(mc, coordsText, tx, y + s + 6, 0xFFFFFFFF);
			height += 17;
		}
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		return new int[] {s, height};
	}

	private void terrain(float cx, float cy, float inner, float scale, float cos, float sin, boolean round, double px, double pz) {
		GlStateManager.enableTexture();
		GlStateManager.enableBlend();
		GlStateManager.disableAlphaTest();
		GlStateManager.disableCull();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		GlStateManager.bindTexture(texture.getGlId());
		Tesselator t = Tesselator.getInstance();
		BufferBuilder b = t.getBuffer();
		b.begin(GL11.GL_TRIANGLE_FAN, DefaultVertexFormat.POSITION_TEX);
		double u = px - originX, v = pz - originZ;
		int n = round ? 64 : 4;
		vertex(b, cx, cy, 0, 0, u, v, scale, cos, sin);
		for (int i = 0; i <= n; i++) {
			float ox, oy;
			if (round) {
				double a = i * Math.PI * 2 / n;
				ox = (float) Math.cos(a) * inner;
				oy = (float) Math.sin(a) * inner;
			} else {
				int c = i & 3;
				ox = c == 1 || c == 2 ? inner : -inner;
				oy = c >= 2 ? inner : -inner;
			}
			vertex(b, cx, cy, ox, oy, u, v, scale, cos, sin);
		}
		t.end();
		GlStateManager.enableAlphaTest();
		GlStateManager.enableCull();
	}

	/** A screen offset from the centre, textured with the block that lies there (the turn undone). */
	private static void vertex(BufferBuilder b, float cx, float cy, float ox, float oy, double u, double v, float scale, float cos, float sin) {
		float dx = (ox * cos + oy * sin) / scale, dz = (-ox * sin + oy * cos) / scale;
		b.vertex(cx + ox, cy + oy, 0).texture((u + dx) / TEX, (v + dz) / TEX).nextVertex();
	}

	private static void compassLetters(Minecraft mc, float cx, float cy, float r, float cos, float sin, boolean round) {
		String[] letters = {"N", "E", "S", "W"};
		float[] ux = {0, 1, 0, -1}, uz = {-1, 0, 1, 0};
		for (int i = 0; i < 4; i++) {
			float sx = ux[i] * cos - uz[i] * sin, sy = ux[i] * sin + uz[i] * cos;
			float f = round ? r : r / Math.max(Math.abs(sx), Math.abs(sy));
			float lx = cx + sx * f, ly = cy + sy * f;
			int w = HudKit.width(mc, letters[i]);
			int tx = Math.round(lx - w / 2f), ty = Math.round(ly - 4f);
			// a shadow instead of a dot behind each letter: the terrain stays in one piece
			HudKit.text(mc, letters[i], tx + 1, ty + 1, 0xB0000000);
			HudKit.text(mc, letters[i], tx, ty, i == 0 ? 0xFFFF4747 : 0xFFFFFFFF);
		}
	}
}

package net.veloclient.legacy.map;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.texture.DynamicTexture;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.VFont;
import net.veloclient.legacy.waypoint.PanelScreen;
import net.veloclient.legacy.waypoint.Waypoint;
import net.veloclient.legacy.waypoint.WaypointEditScreen;
import net.veloclient.legacy.waypoint.WaypointView;
import net.veloclient.legacy.waypoint.Waypoints;
import net.veloclient.legacy.waypoint.WaypointsScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * The full-screen map: drag to move, scroll to zoom around the cursor, right-click for waypoints. Regions are shaded on
 * the map thread and kept as textures while the screen is open.
 */
public final class WorldMapScreen extends PanelScreen {

	private static final String[] STYLES = {"Surface", "Topography", "Biomes", "Caves"};
	private static final float MIN_ZOOM = 0.35f;
	private static final float MAX_ZOOM = 8f;
	private static final int MAX_TILES = 180;
	private static final int PIXELS = MapData.SIZE * MapData.SIZE;
	private static int lastStyle = MapShading.SURFACE;
	private static float lastZoom = 1.5f;

	/** One region's texture. */
	private static final class Tile {
		DynamicTexture texture;
		/** Filled by the map thread, taken by the render thread. */
		volatile int[] ready;
		volatile boolean pending;
		/** Region version the last build saw (map thread). */
		int built;
		long askedAt;
	}

	private final LinkedHashMap<String, Tile> tiles = new LinkedHashMap<>(64, 0.75f, true);
	private final int[] biomeColors = new int[256];
	private final List<Integer> bands = Collections.synchronizedList(new ArrayList<>());
	private MapData data;
	private int style = lastStyle;
	private int band;
	private double centerX;
	private double centerZ;
	private float zoom = lastZoom;
	private float targetZoom = lastZoom;
	/** The block that stays under the cursor while zooming. */
	private float anchorX;
	private float anchorY;
	private boolean dragging;
	private float dragX;
	private float dragY;
	private boolean placed;
	private long lastFrame;
	/** The right-click menu: where, the block there and the waypoint under it. */
	private boolean menu;
	private float menuX;
	private float menuY;
	private int menuBlockX;
	private int menuBlockY;
	private int menuBlockZ;
	private Waypoint menuWaypoint;
	private Waypoint hovered;
	private volatile int cursorHeight = Integer.MIN_VALUE;
	private volatile String cursorBiome;
	private int cursorX = Integer.MIN_VALUE;
	private int cursorZ;

	public WorldMapScreen(Screen parent) {
		super(parent);
	}

	@Override
	public void init() {
		super.init();
		data = MapEngine.data();
		if (!placed && minecraft.player != null) {
			placed = true;
			centerX = minecraft.player.x;
			centerZ = minecraft.player.z;
			band = Math.floorDiv((int) minecraft.player.y, 16);
			if (MapEngine.layer().startsWith("cave")) {
				style = MapShading.CAVES;
			} else if (style == MapShading.CAVES) {
				style = MapShading.SURFACE;
			}
		}
		if (data != null) {
			MapData d = data;
			MapEngine.run(() -> {
				bands.clear();
				bands.addAll(d.caveBands());
				Collections.sort(bands);
			});
		}
	}

	@Override
	public void removed() {
		super.removed();
		lastZoom = targetZoom;
		lastStyle = style;
		clearTiles();
	}

	private void clearTiles() {
		for (Tile t : tiles.values()) {
			if (t.texture != null) {
				t.texture.clearGlId();
			}
		}
		tiles.clear();
	}

	private String layer() {
		return style == MapShading.CAVES ? "cave" + band : "surface";
	}

	// ---------------------------------------------------------------- tiles

	private void build(Tile tile, MapData d, String layer, int shade, int rx, int rz) {
		try {
			MapData.Region r = d.region(layer, rx, rz, false);
			if (r != null && r.version != tile.built) {
				int[] out = new int[PIXELS];
				for (int i = 0; i < PIXELS; i++) {
					out[i] = MapShading.pixel(d, r, i, shade, biomeColors);
				}
				tile.built = r.version;
				tile.ready = out;
			}
		} finally {
			tile.pending = false;
		}
	}

	private void drawTiles(float w, float h) {
		if (data == null) {
			return;
		}
		double left = centerX - w / 2 / zoom, top = centerZ - h / 2 / zoom;
		int rx0 = (int) Math.floor(left) >> 8, rx1 = (int) Math.floor(left + w / zoom) >> 8;
		int rz0 = (int) Math.floor(top) >> 8, rz1 = (int) Math.floor(top + h / zoom) >> 8;
		String layer = layer();
		long now = System.currentTimeMillis();
		int uploads = 0;
		for (int rz = rz0; rz <= rz1; rz++) {
			for (int rx = rx0; rx <= rx1; rx++) {
				String key = layer + ":" + style + ":" + rx + ":" + rz;
				Tile t = tiles.get(key);
				if (t == null) {
					tiles.put(key, t = new Tile());
				}
				if (!t.pending && now - t.askedAt > 700) {
					t.askedAt = now;
					t.pending = true;
					Tile tile = t;
					MapData d = data;
					int shade = style, x = rx, z = rz;
					MapEngine.run(() -> build(tile, d, layer, shade, x, z));
				}
				int[] ready = t.ready;
				if (ready != null && uploads < 4) {
					uploads++;
					t.ready = null;
					if (t.texture == null) {
						t.texture = new DynamicTexture(MapData.SIZE, MapData.SIZE);
					}
					System.arraycopy(ready, 0, t.texture.getPixels(), 0, PIXELS);
					t.texture.upload();
				}
				if (t.texture != null) {
					float x0 = Gfx.snap((float) (((rx << 8) - left) * zoom)), x1 = Gfx.snap((float) ((((rx + 1) << 8) - left) * zoom));
					float z0 = Gfx.snap((float) (((rz << 8) - top) * zoom)), z1 = Gfx.snap((float) ((((rz + 1) << 8) - top) * zoom));
					Gfx.texture(t.texture.getGlId(), x0, z0, x1 - x0, z1 - z0, 0xFFFFFFFF);
				}
			}
		}
		Iterator<Tile> oldest = tiles.values().iterator();
		while (tiles.size() > MAX_TILES && oldest.hasNext()) {
			Tile t = oldest.next();
			if (t.texture != null) {
				t.texture.clearGlId();
			}
			oldest.remove();
		}
	}

	// ---------------------------------------------------------------- frame

	private float screenX(double blockX) {
		return (float) ((blockX - centerX) * zoom + canvasWidth() / 2);
	}

	private float screenY(double blockZ) {
		return (float) ((blockZ - centerZ) * zoom + canvasHeight() / 2);
	}

	private double worldX(float x) {
		return centerX + (x - canvasWidth() / 2) / zoom;
	}

	private double worldZ(float y) {
		return centerZ + (y - canvasHeight() / 2) / zoom;
	}

	private void move() {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (dragging) {
			if (Mouse.isButtonDown(0)) {
				centerX -= (mx - dragX) / zoom;
				centerZ -= (my - dragY) / zoom;
				dragX = mx;
				dragY = my;
			} else {
				dragging = false;
			}
		}
		if (zoom != targetZoom) {
			double bx = worldX(anchorX), bz = worldZ(anchorY);
			zoom += (targetZoom - zoom) * Math.min(1f, dt * 14f);
			if (Math.abs(zoom - targetZoom) < targetZoom * 0.005f) {
				zoom = targetZoom;
			}
			centerX = bx - (anchorX - canvasWidth() / 2) / zoom;
			centerZ = bz - (anchorY - canvasHeight() / 2) / zoom;
		}
	}

	@Override
	protected void draw() {
		float w = canvasWidth(), h = canvasHeight();
		if (MapEngine.data() != data) {
			data = MapEngine.data();
			clearTiles();
		}
		move();
		Gfx.rect(0, 0, w, h, 0xFF101114);
		drawTiles(w, h);
		if (zoom >= 3f) {
			grid(w, h);
		}
		drawWaypoints(w, h);
		drawPlayer();
		drawBars(w, h);
		if (menu) {
			drawMenu();
		}
	}

	/** Chunk borders, once zoomed in far enough for them to help. */
	private void grid(float w, float h) {
		float line = 1f / Gfx.dev;
		for (int x = ((int) Math.floor(worldX(0)) >> 4) * 16; screenX(x) < w; x += 16) {
			Gfx.rect(screenX(x), 0, line, h, 0x18FFFFFF);
		}
		for (int z = ((int) Math.floor(worldZ(0)) >> 4) * 16; screenY(z) < h; z += 16) {
			Gfx.rect(0, screenY(z), w, line, 0x18FFFFFF);
		}
	}

	private void drawWaypoints(float w, float h) {
		hovered = null;
		VFont f = bold();
		for (Waypoint wp : Waypoints.here()) {
			float x = screenX(wp.blockX() + 0.5), y = screenY(wp.blockZ() + 0.5);
			if (x < -20 || y < -20 || x > w + 20 || y > h + 20) {
				continue;
			}
			boolean over = Math.abs(mx - x) < 8 && Math.abs(my - y) < 8;
			WaypointView.marker(x, y, over ? 6f : 5f, wp);
			if (over) {
				hovered = wp;
			}
			if (over || zoom >= 0.9f) {
				float tw = f.width(wp.name) + 10f;
				Gfx.round(x - tw / 2f, y + 9f, tw, 15f, 5f, 0xC0101014);
				text(f, wp.name, x - tw / 2f + 5f, y + 16.5f, WHITE);
			}
		}
	}

	private void drawPlayer() {
		if (minecraft.player == null) {
			return;
		}
		float x = screenX(minecraft.player.x), y = screenY(minecraft.player.z);
		float angle = (float) Math.toRadians(minecraft.player.yaw + 90);
		WaypointView.arrowHead(x, y, angle, 10f, 0xF0101014);
		WaypointView.arrowHead(x, y, angle, 8f, 0xFFFF4747);
	}

	private void readCursor() {
		int bx = (int) Math.floor(worldX(mx)), bz = (int) Math.floor(worldZ(my));
		if (bx == cursorX && bz == cursorZ || data == null) {
			return;
		}
		cursorX = bx;
		cursorZ = bz;
		MapData d = data;
		String layer = layer();
		MapEngine.run(() -> {
			MapData.Region r = d.region(layer, bx >> 8, bz >> 8, false);
			int i = (bz & 255) * MapData.SIZE + (bx & 255);
			if (r == null || r.rgb[i] == 0) {
				cursorHeight = Integer.MIN_VALUE;
				cursorBiome = null;
			} else {
				cursorHeight = r.height[i];
				cursorBiome = d.biome(r.biome[i] & 0xFFFF);
			}
		});
	}

	private static String pretty(String id) {
		String[] words = id.substring(id.indexOf(':') + 1).split("_");
		StringBuilder out = new StringBuilder();
		for (String s : words) {
			if (!s.isEmpty()) {
				out.append(out.length() > 0 ? " " : "").append(Character.toUpperCase(s.charAt(0))).append(s.substring(1));
			}
		}
		return out.toString();
	}

	private void drawBars(float w, float h) {
		// top: title, styles, buttons
		float total = 0;
		for (String s : STYLES) {
			total += bold().width(s) + 20f + 6f;
		}
		float x = (w - total) / 2f;
		Gfx.round(x - 8f, 8f, total + 10f, 34f, 17f, GLASS);
		hit(x - 8f, 8f, total + 10f, 34f, () -> menu = false);
		for (int i = 0; i < STYLES.length; i++) {
			int pick = i;
			x += button(STYLES[i], x, 14f, 0, 22f, style == i, () -> {
				style = pick;
				cursorX = Integer.MIN_VALUE;
				menu = false;
			}) + 6f;
		}
		if (style == MapShading.CAVES) {
			Gfx.round(w / 2f - 90f, 46f, 180f, 26f, 13f, GLASS);
			button("<", w / 2f - 86f, 49f, 24f, 20f, false, () -> band--);
			button(">", w / 2f + 62f, 49f, 24f, 20f, false, () -> band++);
			String level = "Y " + band * 16 + " to " + (band * 16 + 15) + (bands.contains(band) ? "" : " (empty)");
			text(regular(), level, w / 2f - regular().width(level) / 2f, 59f, WHITE);
		}
		Gfx.round(w - 208f, 8f, 200f, 34f, 17f, GLASS);
		button("Center", w - 202f, 14f, 62f, 22f, false, () -> {
			if (minecraft.player != null) {
				centerX = minecraft.player.x;
				centerZ = minecraft.player.z;
			}
		});
		button("Waypoints", w - 136f, 14f, 76f, 22f, false, () -> minecraft.openScreen(new WaypointsScreen(this)));
		button("Close", w - 56f, 14f, 44f, 22f, false, this::close);

		// bottom: what is under the cursor, and how to move
		WorldMapModule module = WorldMapModule.get();
		if (module != null && module.coordinates.value) {
			readCursor();
			StringBuilder s = new StringBuilder();
			s.append("X ").append((int) Math.floor(worldX(mx))).append("  Z ").append((int) Math.floor(worldZ(my)));
			if (cursorHeight != Integer.MIN_VALUE) {
				s.append("  Y ").append(cursorHeight);
				String biome = cursorBiome;
				if (module.biomes.value && biome != null) {
					s.append("  ").append(pretty(biome));
				}
			}
			String line = s.toString();
			float tw = mono().width(line) + 20f;
			Gfx.round(8f, h - 30f, tw, 22f, 11f, GLASS);
			text(mono(), line, 18f, h - 19f, WHITE);
		}
		String help = "Drag to move  ·  Scroll to zoom  ·  Right-click for waypoints";
		float tw = regular().width(help) + 20f;
		Gfx.round(w - tw - 8f, h - 30f, tw, 22f, 11f, GLASS);
		text(regular(), help, w - tw + 2f, h - 19f, TEXT_2);
	}

	// ---------------------------------------------------------------- right-click menu

	private boolean canTeleport() {
		return minecraft.player != null && (minecraft.isSingleplayer() || minecraft.player.abilities.creativeMode);
	}

	private void openMenu() {
		menu = true;
		menuX = Math.min(mx, canvasWidth() - 150f);
		menuY = Math.min(my, canvasHeight() - 120f);
		menuWaypoint = hovered;
		menuBlockX = (int) Math.floor(worldX(mx));
		menuBlockZ = (int) Math.floor(worldZ(my));
		cursorX = Integer.MIN_VALUE;
		readCursor();
		menuBlockY = Integer.MIN_VALUE;
	}

	private void drawMenu() {
		List<String> labels = new ArrayList<>();
		List<Runnable> actions = new ArrayList<>();
		// the height under the click arrives from the map thread a frame or so later
		if (menuBlockY == Integer.MIN_VALUE && cursorHeight != Integer.MIN_VALUE) {
			menuBlockY = cursorHeight + 1;
		}
		int y = menuBlockY != Integer.MIN_VALUE ? menuBlockY : minecraft.player == null ? 64 : (int) Math.floor(minecraft.player.y);
		Waypoint wp = menuWaypoint;
		if (wp == null) {
			labels.add("New waypoint here");
			actions.add(() -> minecraft.openScreen(new WaypointEditScreen(this, Waypoints.draft(menuBlockX, y, menuBlockZ), true)));
		} else {
			labels.add("Edit waypoint");
			actions.add(() -> minecraft.openScreen(new WaypointEditScreen(this, wp, false)));
			labels.add("Delete waypoint");
			actions.add(() -> Waypoints.remove(wp));
		}
		if (canTeleport()) {
			labels.add("Teleport here");
			int tx = wp == null ? menuBlockX : wp.blockX(), ty = wp == null ? y : wp.blockY(), tz = wp == null ? menuBlockZ : wp.blockZ();
			actions.add(() -> {
				minecraft.player.sendChat("/tp " + tx + " " + ty + " " + tz);
				minecraft.openScreen(null);
			});
		}
		float mw = 140f, mh = labels.size() * 22f + 8f;
		Gfx.round(menuX, menuY, mw, mh, 9f, 0xF61A1A1E);
		for (int i = 0; i < labels.size(); i++) {
			float ry = menuY + 4f + i * 22f;
			if (hover(menuX + 4f, ry, mw - 8f, 22f)) {
				Gfx.round(menuX + 4f, ry, mw - 8f, 22f, 6f, 0x22FFFFFF);
			}
			text(regular(), labels.get(i), menuX + 12f, ry + 11f, WHITE);
			Runnable action = actions.get(i);
			hit(menuX + 4f, ry, mw - 8f, 22f, () -> {
				menu = false;
				action.run();
			});
		}
	}

	// ---------------------------------------------------------------- input

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (button == 1) {
			openMenu();
			return;
		}
		if (button != 0) {
			return;
		}
		// the map itself is under everything: a press no button takes starts a drag
		if (!click(mouseX, mouseY)) {
			menu = false;
			dragging = true;
			dragX = mx;
			dragY = my;
		}
	}

	@Override
	public void handleMouse() {
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) {
			targetZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, targetZoom * (wheel > 0 ? 1.25f : 0.8f)));
			anchorX = mx;
			anchorY = my;
			menu = false;
		}
		super.handleMouse();
	}

	@Override
	protected void keyPressed(char chr, int key) {
		WorldMapModule module = WorldMapModule.get();
		if (key == Keyboard.KEY_ESCAPE && menu) {
			menu = false;
		} else if (module != null && key == module.keyCode() && key != 0) {
			close();
		} else {
			super.keyPressed(chr, key);
		}
	}

	/** Dev tour: a style and a zoom level. */
	public void tour(int style, float zoom) {
		this.style = style;
		this.zoom = this.targetZoom = zoom;
	}
}

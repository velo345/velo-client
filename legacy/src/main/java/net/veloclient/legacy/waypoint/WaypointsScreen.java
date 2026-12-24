package net.veloclient.legacy.waypoint;

import net.minecraft.client.gui.screen.Screen;
import net.veloclient.legacy.map.WorldMapScreen;
import net.veloclient.legacy.ui.Gfx;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.List;

/** The waypoint list: per world and dimension, with show/hide, edit and delete. */
public final class WaypointsScreen extends PanelScreen {

	private static final float ROW = 34f;
	private static final String[] DIMENSIONS = {null, "minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"};
	private static final String[] DIMENSION_NAMES = {"All", "Overworld", "Nether", "End"};

	private final List<Waypoint> rows = new ArrayList<>();
	private final List<String> worlds = new ArrayList<>();
	private String world;
	private int dimension;
	private float scroll;
	private float maxScroll;
	/** The row whose Delete was clicked once. */
	private String confirming;

	public WaypointsScreen(Screen parent) {
		super(parent);
		world = Waypoints.worldKey();
	}

	private void collect() {
		worlds.clear();
		String current = Waypoints.worldKey();
		if (current != null) {
			worlds.add(current);
		}
		rows.clear();
		for (Waypoint w : Waypoints.all()) {
			if (!worlds.contains(w.world)) {
				worlds.add(w.world);
			}
		}
		if (world == null && !worlds.isEmpty()) {
			world = worlds.get(0);
		}
		for (Waypoint w : Waypoints.all()) {
			if (w.world.equals(world) && (dimension == 0 || w.dimension.equals(DIMENSIONS[dimension]))) {
				rows.add(w);
			}
		}
		boolean here = world != null && world.equals(current);
		rows.sort((a, b) -> here ? Double.compare(distance(a), distance(b)) : a.name.compareToIgnoreCase(b.name));
	}

	/** Blocks to a waypoint of the dimension we are in; the others sort last. */
	private double distance(Waypoint w) {
		if (minecraft.player == null || !w.dimension.equals(Waypoints.dimension()) || !w.world.equals(Waypoints.worldKey())) {
			return Double.MAX_VALUE;
		}
		double dx = w.x - minecraft.player.x, dy = w.y - minecraft.player.y, dz = w.z - minecraft.player.z;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private void cycleWorld(int by) {
		int i = Math.max(0, worlds.indexOf(world));
		world = worlds.get((i + by + worlds.size()) % worlds.size());
		scroll = 0;
		confirming = null;
	}

	@Override
	protected void draw() {
		collect();
		float w = 540f, h = Math.min(460f, canvasHeight() - 24f);
		float left = (canvasWidth() - w) / 2f, top = (canvasHeight() - h) / 2f;
		Gfx.rect(0, 0, canvasWidth(), canvasHeight(), 0x50000000);
		Gfx.round(left, top, w, h, 16f, GLASS);
		float px = left + 16f, inner = w - 32f;
		text(title(), "Waypoints", px, top + 22f, WHITE);

		float bx = left + w - 16f - 58f;
		button("Close", bx, top + 11f, 58f, 22f, false, this::close);
		bx -= 56f;
		button("Map", bx, top + 11f, 50f, 22f, false, () -> minecraft.openScreen(new WorldMapScreen(this)));
		if (minecraft.player != null) {
			bx -= 98f;
			button("+ New here", bx, top + 11f, 92f, 22f, true,
					() -> minecraft.openScreen(new WaypointEditScreen(this, Waypoints.draftHere(), true)));
		}

		String label = world == null ? "No waypoints yet" : Waypoints.label(world);
		float wx = px;
		if (worlds.size() > 1) {
			button("<", wx, top + 40f, 22f, 18f, false, () -> cycleWorld(-1));
			wx += 28f;
		}
		String fit = regular().fit(label, inner - 80f);
		float end = wx + regular().width(fit);
		text(regular(), fit, wx, top + 49f, TEXT_2);
		if (worlds.size() > 1) {
			button(">", end + 6f, top + 40f, 22f, 18f, false, () -> cycleWorld(1));
		}

		float tx = px;
		for (int i = 0; i < DIMENSIONS.length; i++) {
			int pick = i;
			tx += button(DIMENSION_NAMES[i], tx, top + 66f, 0, 20f, dimension == i, () -> {
				dimension = pick;
				scroll = 0;
			}) + 6f;
		}

		float listTop = top + 94f, listHeight = h - 94f - 40f;
		maxScroll = Math.max(0f, rows.size() * ROW - listHeight);
		scroll = Math.max(0f, Math.min(scroll, maxScroll));
		if (rows.isEmpty()) {
			text(regular(), "Nothing here yet. Add one with \"+ New here\" or the New Waypoint key.", px, listTop + 20f, TEXT_3);
		}
		Gfx.scissorPx((int) (left * Gfx.dev), (int) (listTop * Gfx.dev), (int) Math.ceil(w * Gfx.dev), (int) (listHeight * Gfx.dev));
		for (int i = 0; i < rows.size(); i++) {
			float y = listTop + i * ROW - scroll;
			if (y + ROW >= listTop && y <= listTop + listHeight) {
				// half-visible rows are drawn but not clickable outside the list
				row(rows.get(i), px, y, inner, y >= listTop - 4f && y + ROW <= listTop + listHeight + 4f);
			}
		}
		Gfx.noScissor();

		float fy = top + h - 30f;
		boolean deaths = false;
		for (Waypoint d : rows) {
			deaths |= d.death;
		}
		if (deaths) {
			button("deaths".equals(confirming) ? "Sure? Delete all deaths" : "Delete all deaths", px, fy, 0, 20f, false, () -> {
				if ("deaths".equals(confirming)) {
					Waypoints.deleteDeaths(world);
					confirming = null;
				} else {
					confirming = "deaths";
				}
			});
		}
		String count = rows.size() + (rows.size() == 1 ? " waypoint" : " waypoints");
		text(mono(), count, left + w - 16f - mono().width(count), fy + 10f, TEXT_3);
	}

	private void row(Waypoint wp, float x, float y, float w, boolean clickable) {
		Gfx.round(x, y + 2f, w, ROW - 4f, 9f, hover(x, y + 2f, w, ROW - 4f) ? 0x1CFFFFFF : CARD);
		WaypointView.marker(x + 15f, y + ROW / 2f, 5f, wp);
		text(bold(), bold().fit(wp.name, w - 250f), x + 30f, y + 12f, wp.enabled ? WHITE : TEXT_3);
		String where = wp.blockX() + ", " + wp.blockY() + ", " + wp.blockZ() + "  " + Waypoints.dimensionName(wp.dimension);
		double d = distance(wp);
		if (d != Double.MAX_VALUE) {
			where += "  " + Math.round(d) + "m";
		}
		text(mono(), where, x + 30f, y + 24f, TEXT_3);
		if (!clickable) {
			return;
		}
		float bx = x + w - 6f;
		boolean sure = wp.id.equals(confirming);
		float dw = sure ? 52f : 48f;
		bx -= dw;
		button(sure ? "Sure?" : "Delete", bx, y + 7f, dw, 20f, false, () -> {
			if (wp.id.equals(confirming)) {
				Waypoints.remove(wp);
				confirming = null;
			} else {
				confirming = wp.id;
			}
		});
		bx -= 46f;
		button("Edit", bx, y + 7f, 40f, 20f, false, () -> minecraft.openScreen(new WaypointEditScreen(this, wp, false)));
		bx -= 62f;
		button(wp.enabled ? "Shown" : "Hidden", bx, y + 7f, 56f, 20f, false, () -> {
			wp.enabled = !wp.enabled;
			Waypoints.put(wp);
		});
	}

	@Override
	public void handleMouse() {
		int wheel = Mouse.getEventDWheel();
		if (wheel != 0) {
			scroll += wheel > 0 ? -ROW : ROW;
		}
		super.handleMouse();
	}
}

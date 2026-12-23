package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;

/**
 * The launcher's bottom dock, under Velo's main pages: one click from any of them to the next. The page you are on is
 * a white pill with its name, the others are icons that show their name on hover.
 */
final class VeloDock {

	private static final int HEIGHT = 28;
	private static final int ITEM = 24;
	private static final int PAD = 2;
	/** What the dock takes from the window's room: its height and the gap above it. */
	static final int ROOM = HEIGHT + 4;

	/** {MenuShell entry id ("store" opens the Store), icon, name}. */
	private static final String[][] ITEMS = {{"modules", "d_grid", "Modules"}, {"skins", "d_shirt", "Locker"}, {"store", "d_bag", "Store"},
			{"friends", "d_users", "Friends"}, {"clips", "d_video", "Clips"}, {"mods", "d_puzzle", "Content"}, {"map", "d_map", "Map"},
			{"settings", "d_gear", "Settings"}};

	private VeloDock() {
	}

	/** The dock entry this window is, "" for a page without its own entry, null for windows without a dock. */
	private static String active(VeloWindow window) {
		if (window instanceof net.veloclient.velo.client.gui.CapeEquipScreen || window instanceof net.veloclient.velo.client.gui.EmoteLockerScreen
				|| window instanceof net.veloclient.velo.client.gui.KillFxLockerScreen) {
			return "skins";
		}
		if (window instanceof net.veloclient.velo.client.gui.store.StoreScreen) {
			return "store";
		}
		if (window instanceof net.veloclient.velo.client.gui.FriendsScreen) {
			return "friends";
		}
		if (window instanceof net.veloclient.velo.client.gui.media.MediaScreen
				|| window instanceof net.veloclient.velo.client.gui.media.FightRecapScreen) {
			return "clips";
		}
		if (window instanceof net.veloclient.velo.client.gui.VeloModsScreen || window instanceof net.veloclient.velo.client.gui.packs.VeloPacksScreen
				|| window instanceof net.veloclient.velo.client.gui.shaders.ShaderPacksScreen
				|| window instanceof net.veloclient.velo.client.gui.SchematicsScreen
				|| window instanceof net.veloclient.velo.client.gui.VeloSwitchboardScreen) {
			return "mods";
		}
		if (window instanceof net.veloclient.velo.client.gui.WaypointsScreen || window instanceof net.veloclient.velo.client.worldmap.WorldMapScreen) {
			return "map";
		}
		if (window instanceof net.veloclient.velo.client.gui.SettingsTabScreen) {
			return "settings";
		}
		return window instanceof MenuPage ? "" : null;
	}

	/** Height to keep free under this window on a screen that tall: 0 when it has no dock or the screen is too small. */
	static int room(VeloWindow window, int screenHeight) {
		return active(window) != null && screenHeight >= 250 ? ROOM : 0;
	}

	/** {x, width} of every item; the active one is wider for its name. */
	private static int[][] layout(TextRenderer renderer, String active, int screenWidth) {
		int[][] out = new int[ITEMS.length][2];
		int total = PAD * 2;
		for (int i = 0; i < ITEMS.length; i++) {
			out[i][1] = ITEMS[i][0].equals(active) ? 30 + MenuKit.width(renderer, MenuKit.uiBold(ITEMS[i][2])) : ITEM;
			total += out[i][1] + (i == 0 ? 0 : 1);
		}
		int x = (screenWidth - total) / 2 + PAD;
		for (int[] item : out) {
			item[0] = x;
			x += item[1] + 1;
		}
		return out;
	}

	static void draw(VeloWindow window, DrawContext context, TextRenderer renderer, int mouseX, int mouseY, float alpha) {
		String active = active(window);
		if (active == null || room(window, window.height) == 0) {
			return;
		}
		int[][] items = layout(renderer, active, window.width);
		int a = Math.round(255 * alpha);
		int y = window.height - HEIGHT - 4;
		int left = items[0][0] - PAD;
		int right = items[items.length - 1][0] + items[items.length - 1][1] + PAD;
		float radius = VeloStyle.glass() ? HEIGHT / 2f : 7;
		VeloDraw.fillRounded(context, left, y, right - left, HEIGHT, radius,
				VeloUi.withAlpha(VeloStyle.glassOr(VeloStyle.classicGround(), 0xFF141418), Math.round(VeloStyle.glassOr(0xF4, 0xB8) * alpha)));
		VeloDraw.strokeRounded(context, left, y, right - left, HEIGHT, Math.round(radius), VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x1E * alpha)));
		for (int i = 0; i < ITEMS.length; i++) {
			int x = items[i][0];
			int w = items[i][1];
			int iy = y + (HEIGHT - ITEM) / 2;
			boolean on = ITEMS[i][0].equals(active);
			boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEIGHT;
			if (on || hovered) {
				VeloDraw.fillRounded(context, x, iy, w, ITEM, VeloStyle.glass() ? ITEM / 2f : 5,
						on ? VeloUi.withAlpha(0xFFF5F6F9, a) : VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x1C * alpha)));
			}
			int ink = VeloUi.withAlpha(on ? 0xFF141416 : hovered ? 0xFFFFFFFF : 0xFFB6B6C0, a);
			MenuKit.icon(context, ITEMS[i][1], on ? x + 8 : x + (w - 12) / 2, iy + (ITEM - 12) / 2, 12, ink);
			if (on) {
				MenuKit.text(context, renderer, MenuKit.uiBold(ITEMS[i][2]), x + 24, iy + (ITEM - 8) / 2, ink);
			} else if (hovered) {
				Text name = MenuKit.ui(ITEMS[i][2]);
				int tw = MenuKit.width(renderer, name) + 12;
				int tx = x + (w - tw) / 2;
				VeloDraw.fillRounded(context, tx, y - 17, tw, 14, 4, VeloUi.withAlpha(0xFF0C0B0D, Math.round(0xF0 * alpha)));
				MenuKit.text(context, renderer, name, tx + 6, y - 14, VeloUi.withAlpha(0xFFFFFFFF, a));
			}
		}
	}

	/** Opens the clicked entry; it closes back to whatever this page would have closed back to. */
	static boolean click(VeloWindow window, TextRenderer renderer, double mouseX, double mouseY) {
		String active = active(window);
		if (active == null || room(window, window.height) == 0 || mouseY < window.height - HEIGHT - 4 || mouseY >= window.height - 4) {
			return false;
		}
		int[][] items = layout(renderer, active, window.width);
		for (int i = 0; i < ITEMS.length; i++) {
			if (mouseX >= items[i][0] && mouseX < items[i][0] + items[i][1]) {
				if (!ITEMS[i][0].equals(active)) {
					open(window, ITEMS[i][0]);
				}
				return true;
			}
		}
		return false;
	}

	private static void open(VeloWindow window, String id) {
		MinecraftClient client = MinecraftClient.getInstance();
		Screen back = window.returnScreen();
		if (id.equals("modules") && back instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen) {
			window.requestClose();   // the menu morphs back out of this window
			return;
		}
		Screen next = null;
		if (id.equals("store")) {
			next = new net.veloclient.velo.client.gui.store.StoreScreen(back);
		} else {
			for (MenuShell.Entry entry : MenuShell.entries()) {
				if (entry.id().equals(id)) {
					next = entry.open().apply(back);
					break;
				}
			}
		}
		if (next == null) {
			return;
		}
		if (next instanceof VeloWindow page) {
			page.returnTo(back);
		}
		net.veloclient.velo.client.sound.VeloUiSounds.tab();
		client.setScreen(next);
	}
}

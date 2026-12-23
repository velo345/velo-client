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
 * a white square, every icon shows its name on hover.
 */
final class VeloDock {

	private static final int WIDTH = 28;
	private static final int ITEM = 24;
	private static final int PAD = 2;
	/** What the rail takes from the window's room: its width and the gap beside it. */
	static final int ROOM = WIDTH + 4;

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

	/** Width to keep free beside this window: 0 when it has no rail or the screen is too small. */
	static int room(VeloWindow window, int screenHeight) {
		return active(window) != null && screenHeight >= 150 ? ROOM : 0;
	}

	/** {x, y, item size}: the rail stands left of the window, centred on its height. */
	private static int[] place(VeloWindow window) {
		int item = Math.max(14, Math.min(ITEM, (window.height - 8 - PAD * 2) / ITEMS.length - 1));
		int total = PAD * 2 + ITEMS.length * (item + 1) - 1;
		int y = window.windowY + (window.windowHeight - total) / 2;
		return new int[] {Math.max(0, window.windowX - ROOM), Math.max(2, Math.min(y, window.height - total - 2)), item};
	}

	static void draw(VeloWindow window, DrawContext context, TextRenderer renderer, int mouseX, int mouseY, float alpha) {
		String active = active(window);
		if (active == null || room(window, window.height) == 0) {
			return;
		}
		int[] at = place(window);
		int item = at[2];
		int total = PAD * 2 + ITEMS.length * (item + 1) - 1;
		int a = Math.round(255 * alpha);
		float radius = VeloStyle.glass() ? 10 : 7;
		VeloDraw.fillRounded(context, at[0], at[1], WIDTH, total, radius,
				VeloUi.withAlpha(VeloStyle.glassOr(0xFF0C0B0D, 0xFF141418), Math.round(VeloStyle.glassOr(0xFF, 0xB8) * alpha)));
		VeloDraw.strokeRounded(context, at[0], at[1], WIDTH, total, Math.round(radius), VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x14 * alpha)));
		int x = at[0] + (WIDTH - item) / 2;
		for (int i = 0; i < ITEMS.length; i++) {
			int y = at[1] + PAD + i * (item + 1);
			boolean on = ITEMS[i][0].equals(active);
			boolean hovered = mouseX >= at[0] && mouseX < at[0] + WIDTH && mouseY >= y && mouseY < y + item + 1;
			if (on || hovered) {
				VeloDraw.fillRounded(context, x, y, item, item, 6,
						VeloUi.withAlpha(VeloStyle.glassOr(0xFF29262B, 0x1CFFFFFF), Math.round(VeloStyle.glassOr(0xFF, on ? 0x2A : 0x1C) * alpha)));
			}
			if (on) {
				// the same bar the side navigation marks its page with
				VeloDraw.fillRounded(context, at[0] + 1, y + 3, 2, item - 6, 1,
						VeloUi.withAlpha(VeloStyle.glass() ? 0xFFFFFFFF : VeloStyle.accent(), a));
			}
			int ink = VeloUi.withAlpha(on || hovered ? 0xFFFFFFFF : 0xFF9A979F, a);
			int size = Math.min(14, item - 4);
			MenuKit.icon(context, ITEMS[i][1], x + (item - size) / 2, y + (item - size) / 2, size, ink);
			if (hovered) {
				Text name = MenuKit.ui(ITEMS[i][2]);
				int tw = MenuKit.width(renderer, name) + 12;
				int tx = at[0] + WIDTH + 3;
				VeloDraw.fillRounded(context, tx, y + (item - 14) / 2, tw, 14, 4, VeloUi.withAlpha(0xFF0C0B0D, Math.round(0xF0 * alpha)));
				MenuKit.text(context, renderer, name, tx + 6, y + (item - 14) / 2 + 3, VeloUi.withAlpha(0xFFFFFFFF, a));
			}
		}
	}

	/** Opens the clicked entry; it closes back to whatever this page would have closed back to. */
	static boolean click(VeloWindow window, TextRenderer renderer, double mouseX, double mouseY) {
		String active = active(window);
		if (active == null || room(window, window.height) == 0) {
			return false;
		}
		int[] at = place(window);
		int i = (int) Math.floor((mouseY - at[1] - PAD) / (at[2] + 1));
		if (mouseX < at[0] || mouseX >= at[0] + WIDTH || i < 0 || i >= ITEMS.length) {
			return false;
		}
		if (!ITEMS[i][0].equals(active)) {
			open(window, ITEMS[i][0]);
		}
		return true;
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

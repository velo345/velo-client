package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

/** The side navigation on a page of the menu: which entry is marked, and where a click on it leads. */
final class VeloDock {

	private VeloDock() {
	}

	/** The navigation entry this window belongs to, "" for a page without its own, null for windows outside the menu. */
	static String active(VeloWindow window) {
		if (window instanceof net.veloclient.velo.client.gui.CapeEquipScreen || window instanceof net.veloclient.velo.client.gui.EmoteLockerScreen
				|| window instanceof net.veloclient.velo.client.gui.KillFxLockerScreen
				|| window instanceof net.veloclient.velo.client.gui.BadgeLockerScreen) {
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
		if (window instanceof net.veloclient.velo.client.gui.VeloKeybindsScreen) {
			return "keys";
		}
		if (window instanceof net.veloclient.velo.client.gui.SettingsTabScreen) {
			return "settings";
		}
		return window instanceof MenuPage ? "" : null;
	}

	/** A click beside the page, gui px; true when it was on the navigation. */
	static boolean click(VeloWindow window, double x, double y) {
		String id = net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.navAt(x, y);
		if (id == null) {
			return false;
		}
		if (id.startsWith("account") || id.equals("rejoin")) {
			net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.navAccount(id);
		} else if (!id.equals(active(window))) {
			open(window, id);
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
		if (id.equals("hud")) {
			client.setScreen(net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.hudEditor());
			return;
		}
		Screen next = null;
		if (id.equals("store")) {
			next = new net.veloclient.velo.client.gui.store.StoreScreen(back);
		} else if (id.equals("keys")) {
			next = new net.veloclient.velo.client.gui.VeloKeybindsScreen(back);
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
		VeloWindow.markHandoff();
		client.setScreen(next);
	}
}

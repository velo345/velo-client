package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.veloclient.velo.client.gui.VeloScreens;

import java.util.List;

/**
 * Hooks the Velo look into vanilla's multiplayer screen and the screens around it, right after vanilla built them
 * (Fabric's AFTER_INIT): the server list is swapped for {@link VeloServerList} (vanilla's stays alive, unseen, for its
 * logic), and the buttons / text boxes of the multiplayer, add / edit server, direct connect, world and confirmation
 * screens get {@link VeloSkin}. Off in Settings > Velo screens.
 */
public final class VeloServers {

	private static final boolean ESSENTIAL = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("essential");

	private VeloServers() {
	}

	public static void afterInit(MinecraftClient client, Screen screen) {
		try {
			if (ServerCompat.isServerScreen(screen) && VeloScreens.servers()) {
				if (!essentialsTab()) {
					installList(screen);
				} else {
					installBackdrop(screen);
				}
				VeloSkin.skin(screen);
				return;
			}
			if (isWorldScreen(screen) && VeloScreens.worlds()) {
				//? if >=1.21.10 {
				VeloWorldList.install(screen, widgets(screen));
				//?}
				VeloSkin.skin(screen);
				return;
			}
			if (VeloScreens.dialogs() && isDialog(screen)) {
				VeloSkin.skin(screen);
				if (isDirectConnect(screen)) {
					DirectPreview.install(screen, widgets(screen), false);   // one card with the live server preview
				} else if (isManageServer(screen)) {
					DirectPreview.install(screen, widgets(screen), true);   // Add / Edit Server: the same card, with the name
				}
			}
		} catch (RuntimeException | LinkageError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Velo server list couldn't hook into {} - vanilla's stays", screen.getClass().getName(), e);
		}
	}

	/**
	 * Essential puts tabs on the multiplayer screen: 0 is the player's own servers (Velo's list), friends' worlds and its
	 * discover tab are entries it puts into vanilla's list, which stays for those. A tab switch builds a new screen.
	 */
	private static boolean essentialsTab() {
		if (Boolean.getBoolean("velo.test.essentialTab")) {
			return true;   // the screenshot checks, without Essential
		}
		if (!ESSENTIAL) {
			return false;
		}
		try {
			Class<?> config = Class.forName("gg.essential.config.EssentialConfig");
			return (int) config.getMethod("getCurrentMultiplayerTab").invoke(config.getField("INSTANCE").get(null)) != 0;
		} catch (ReflectiveOperationException | LinkageError e) {
			return true;   // an Essential that works differently: its list stays
		}
	}

	/** Which of Essential's tabs is showing: 0 own servers, 1 friends, 2 discover. */
	static int essentialTab() {
		if (Boolean.getBoolean("velo.test.essentialTab")) {
			return 1;
		}
		if (!ESSENTIAL) {
			return 0;
		}
		try {
			Class<?> config = Class.forName("gg.essential.config.EssentialConfig");
			return (int) config.getMethod("getCurrentMultiplayerTab").invoke(config.getField("INSTANCE").get(null));
		} catch (ReflectiveOperationException | LinkageError e) {
			return -1;
		}
	}

	/** Dev checks: skin what was added to a screen after it opened. */
	public static void reskin(Screen screen) {
		VeloSkin.skin(screen);
	}

	/** Essential's other tabs: vanilla's list stays, inside the same column. */
	private static void installBackdrop(Screen screen) {
		ClickableWidget vanilla = ServerCompat.vanillaList(screen);
		if (vanilla == null || !SceneColumn.available() || screen.children().stream().anyMatch(c -> c instanceof SceneColumn.Backdrop)) {
			return;
		}
		widgets(screen).add(0, new SceneColumn.Backdrop(screen, vanilla));
	}

	private static void installList(Screen screen) {
		// this runs again after a dialog or a resize: vanilla keeps its widgets then, so ours is still there
		for (var child : screen.children()) {
			if (child instanceof VeloServerList ours && !screen.children().contains(ServerCompat.vanillaList(screen))) {
				ours.reselect();
				return;
			}
		}
		ClickableWidget vanilla = ServerCompat.vanillaList(screen);
		if (vanilla == null) {
			return;
		}
		if (ServerPrefs.takePartnerAdd()) {
			ServerCompat.addToList(screen, "LuckySMP", "luckysmp.net");
		}
		List<ClickableWidget> widgets = widgets(screen);
		widgets.remove(vanilla);
		// first in the draw order: its background goes under the buttons
		widgets.removeIf(w -> w instanceof VeloServerList);
		widgets.add(0, new VeloServerList(screen, vanilla, 0, vanilla.getY(), screen.width, vanilla.getHeight()));
	}

	@SuppressWarnings("unchecked")
	private static List<ClickableWidget> widgets(Screen screen) {
		//? if <26.1 {
		return net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen);
		//?} else {
		/*return (List<ClickableWidget>) (List<?>) net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen);
		*///?}
	}

	private static boolean isWorldScreen(Screen screen) {
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.world.SelectWorldScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
		*///?}
	}

	private static boolean isDirectConnect(Screen screen) {
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.DirectJoinServerScreen;
		*///?}
	}

	private static boolean isManageServer(Screen screen) {
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.multiplayer.AddServerScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.ManageServerScreen;
		*///?}
	}

	private static boolean isDialog(Screen screen) {
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.multiplayer.AddServerScreen
				|| screen instanceof net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen
				|| screen instanceof net.minecraft.client.gui.screen.ConfirmScreen
				|| screen instanceof net.minecraft.client.gui.screen.world.EditWorldScreen
				|| screen instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen
				|| screen instanceof net.minecraft.client.gui.screen.world.SelectWorldScreen
				|| screen instanceof net.minecraft.client.gui.screen.world.BackupPromptScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.ManageServerScreen
				|| screen instanceof net.minecraft.client.gui.screens.DirectJoinServerScreen
				|| screen instanceof net.minecraft.client.gui.screens.ConfirmScreen
				|| screen instanceof net.minecraft.client.gui.screens.worldselection.EditWorldScreen
				|| screen instanceof net.minecraft.client.gui.screens.worldselection.CreateWorldScreen
				|| screen instanceof net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
				|| screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen;
		*///?}
	}
}

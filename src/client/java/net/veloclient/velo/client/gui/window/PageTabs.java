package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import java.util.function.Function;

/** Pages that belong together and share one entry in the menu: their header tabs switch between them. */
public enum PageTabs {
	CONTENT(new String[] {"Mods", "Resource Packs", "Shaders", "Schematics"},
			PageTabs::modsPage, net.veloclient.velo.client.gui.packs.VeloPacksScreen::new,
			net.veloclient.velo.client.gui.shaders.ShaderPacksScreen::new, net.veloclient.velo.client.gui.SchematicsScreen::new),
	MAP(new String[] {"Waypoints", "Map"},
			net.veloclient.velo.client.gui.WaypointsScreen::new, net.veloclient.velo.client.worldmap.WorldMapScreen::new),
	CLIPS(new String[] {"Clips", "Screenshots", "Fight Recaps"},
			net.veloclient.velo.client.gui.media.MediaScreen::new, net.veloclient.velo.client.gui.media.MediaScreen::screenshots,
			net.veloclient.velo.client.gui.media.FightRecapScreen::new);

	private final String[] labels;
	private final Function<Screen, VeloWindow>[] pages;

	@SafeVarargs
	PageTabs(String[] labels, Function<Screen, VeloWindow>... pages) {
		this.labels = labels;
		this.pages = pages;
	}

	/** The Mods tab: the live switchboard where mods can be switched while playing, else the list. */
	public static VeloWindow modsPage(Screen parent) {
		return net.veloclient.velo.client.mods.LiveSwitchBridge.usable()
				? new net.veloclient.velo.client.gui.VeloSwitchboardScreen(parent)
				: new net.veloclient.velo.client.gui.VeloModsScreen(parent);
	}

	public String[] labels() {
		return labels;
	}

	public VeloWindow page(int index, Screen parent) {
		return pages[index].apply(parent);
	}

	/** Swaps {@code from} for tab {@code index}; closing the new page goes where closing {@code from} would have. */
	public void open(VeloWindow from, int index) {
		VeloWindow.switchingTabs = true;   // the window stays standing however long the new page takes to build
		MinecraftClient.getInstance().setScreen(page(index, from.returnScreen()));
	}
}

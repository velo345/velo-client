package net.veloclient.velo.client.gui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloValueRow;
import net.veloclient.velo.client.gui.window.VeloWindow;

/**
 * Catch-all "Settings" tab (gear icon) grouping actions that don't belong to
 * any particular module - previously two of their own standalone sidebar
 * rows in {@link ModMenuScreen} (Theme Editor, Open Mods Folder), folded in
 * here to cut down on side-nav clutter.
 */
public final class SettingsTabScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	public String railId() {
		return "settings";
	}

	@Override
	public int shellMaxContentWidth() {
		return 440;
	}


	private static final int ROW_HEIGHT = 22;
	private static final int CARD_PAD = 8;
	private static final int SECTION_GAP = 22;

	private Text status = Text.literal("");
	/** Card rectangles + their section titles, computed in layout and drawn behind the rows. */
	private final java.util.List<int[]> cards = new java.util.ArrayList<>();
	private final java.util.List<String> cardTitles = new java.util.ArrayList<>();

	public SettingsTabScreen(Screen parent) {
		super(Text.literal("Settings"), 340, 384);
		returnTo(parent);
	}

	@Override
	protected void layoutContent() {
		this.clearChildren();
		cards.clear();
		cardTitles.clear();
		int x = contentX() + CARD_PAD;
		int width = contentWidth() - CARD_PAD * 2;
		int y = contentY() + 12 - settingsScroll;

		y = section("Appearance", y, 2);
		// Glass (frosted, the default) or Classic (the solid look from before the glass redesign) - same menus either way
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Menu look"), VeloValueRow.Kind.CHOICE,
				net.veloclient.velo.client.gui.glass.MenuTheme::name, null,
				b -> net.veloclient.velo.client.gui.glass.MenuTheme.set(!net.veloclient.velo.client.gui.glass.MenuTheme.classic())));
		y += ROW_HEIGHT;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Theme"), VeloValueRow.Kind.LINK,
				() -> net.veloclient.velo.client.gui.widget.VeloStyle.glass() ? net.veloclient.velo.client.gui.glass.GlassPrefs.accentName()
						: net.veloclient.velo.client.theme.ThemeManager.active().name(), null,
				b -> this.client.setScreen(net.veloclient.velo.client.gui.widget.VeloStyle.glass()
						? new net.veloclient.velo.client.gui.glass.ThemeScreen(this) : new ThemeEditorScreen(this))));
		y += ROW_HEIGHT + CARD_PAD + SECTION_GAP;


		if (net.veloclient.velo.client.Preview.ON) {
			y = section("Sound", y, 2);
			addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Interface sounds"), VeloValueRow.Kind.CHOICE,
					() -> net.veloclient.velo.client.sound.UiPrefs.sounds() ? "On" : "Off", null,
					b -> net.veloclient.velo.client.sound.UiPrefs.setSounds(!net.veloclient.velo.client.sound.UiPrefs.sounds())));
			y += ROW_HEIGHT;
			addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Title screen music"), VeloValueRow.Kind.CHOICE,
					() -> net.veloclient.velo.client.sound.UiPrefs.titleMusic() ? "On" : "Off", null,
					b -> net.veloclient.velo.client.sound.UiPrefs.setTitleMusic(!net.veloclient.velo.client.sound.UiPrefs.titleMusic())));
			y += ROW_HEIGHT + CARD_PAD + SECTION_GAP;
		}

		y = section("Controls", y, 5);
		var menuKey = net.veloclient.velo.client.keybind.VeloKeybinds.OPEN_MOD_MENU;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Open Velo menu"), VeloValueRow.Kind.KEY,
				() -> menuKey.getBoundKeyLocalizedText().getString(), null,
				b -> {
					listeningForMenuKey = true;
					layoutContent();
				}).listening(listeningForMenuKey));
		y += ROW_HEIGHT;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("The menu key opens"), VeloValueRow.Kind.CHOICE,
				net.veloclient.velo.client.gui.drawer.DrawerPrefs::mode, null, b -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.cycleMode()));
		y += ROW_HEIGHT;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Menu tour"), VeloValueRow.Kind.CHOICE,
				() -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.toured() ? "Show again" : "Next time the menu opens", null,
				b -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.setToured(!net.veloclient.velo.client.gui.drawer.DrawerPrefs.toured())));
		y += ROW_HEIGHT;
		// 2026-11-28: some players find the menu too small - 100 % stays the designed size
		addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloSlider(x, y + 2, width, ROW_HEIGHT - 4, "Menu size", 100, 140,
				() -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.size() * 100.0,
				v -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.setSize((float) (v / 100.0)),
				v -> Math.round(v / 5.0) * 5.0, v -> Math.round(v) + " %").strongLabel());
		y += ROW_HEIGHT;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Module tiles"), VeloValueRow.Kind.CHOICE,
				net.veloclient.velo.client.gui.drawer.DrawerPrefs::tilesName, null, b -> net.veloclient.velo.client.gui.drawer.DrawerPrefs.cycleTiles()));
		y += ROW_HEIGHT + CARD_PAD + SECTION_GAP;

		// One "all" switch, then two columns of single screens.
		boolean lobby = net.veloclient.velo.client.lobby.Lobby.supported();
		y = section("Velo screens", y, lobby ? 7 : 6);
		int half = (width - CARD_PAD) / 2;
		int right = x + half + CARD_PAD;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("All Minecraft screens"), VeloValueRow.Kind.CHOICE,
				() -> allScreens() == null ? "Mixed" : allScreens() ? "Velo" : "Vanilla", null,
				b -> VeloScreens.setAll(!Boolean.TRUE.equals(allScreens()))));
		y += ROW_HEIGHT;
		addDrawableChild(screenRow(x, y, half, "Multiplayer", VeloScreens::servers, VeloScreens::setServers));
		addDrawableChild(screenRow(right, y, half, "Singleplayer worlds", VeloScreens::worlds, VeloScreens::setWorlds));
		y += ROW_HEIGHT;
		addDrawableChild(screenRow(x, y, half, "Dialogs (add server, new world...)", VeloScreens::dialogs, VeloScreens::setDialogs));
		y += ROW_HEIGHT;
		addDrawableChild(screenRow(x, y, half, "Title screen", VeloScreens::title, VeloScreens::setTitle));
		addDrawableChild(screenRow(right, y, half, "Pause menu", VeloScreens::pause, VeloScreens::setPause));
		y += ROW_HEIGHT;
		addDrawableChild(screenRow(x, y, half, "Resource packs", VeloScreens::resourcePacks, VeloScreens::setResourcePacks));
		addDrawableChild(screenRow(right, y, half, "Controls (key binds)", VeloScreens::controls, VeloScreens::setControls));
		y += ROW_HEIGHT;
		addDrawableChild(screenRow(x, y, half, "Statistics", VeloScreens::statistics, VeloScreens::setStatistics));
		addDrawableChild(screenRow(right, y, half, "Advancements", VeloScreens::advancements, VeloScreens::setAdvancements));
		y += ROW_HEIGHT;
		if (lobby) {
			// the 3D place behind the title screen: Off (the normal background), Clear, Dusk or Misty
			addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Title screen place"), VeloValueRow.Kind.CHOICE,
					net.veloclient.velo.client.lobby.Lobby::styleName, null, b -> net.veloclient.velo.client.lobby.Lobby.cycleStyle()));
			y += ROW_HEIGHT;
		}
		y += CARD_PAD + SECTION_GAP;

		y = section("Setup & files", y, 2);
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Setup guide (pick modules, HUD and look again)"), VeloValueRow.Kind.LINK,
				() -> "Start", null, b -> {
					try {
						net.veloclient.velo.preview.guide.GuideTrigger.open();
					} catch (LinkageError missing) {
						status = Text.literal("The setup guide isn't in this build.");
					}
				}));
		y += ROW_HEIGHT;
		addDrawableChild(new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal("Mods folder"), VeloValueRow.Kind.LINK,
				() -> "Open", null,
				b -> FileManagerOpener.open(FabricLoader.getInstance().getGameDir().resolve("mods").toFile(),
						msg -> status = Text.literal(msg))));
		y += ROW_HEIGHT + CARD_PAD + 16;
		// scrolling: how far the page goes, and rows out of view can't be clicked
		maxScroll = Math.max(0, y + settingsScroll - contentBottom());
		if (settingsScroll > maxScroll) {
			settingsScroll = maxScroll;
			layoutContent();
			return;
		}
		for (var child : this.children()) {
			if (child instanceof net.minecraft.client.gui.widget.ClickableWidget w) {
				w.visible = w.getY() + w.getHeight() > contentY() && w.getY() < contentBottom();
			}
		}
	}

	private int settingsScroll;
	private int maxScroll;

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (maxScroll > 0) {
			settingsScroll = Math.max(0, Math.min(maxScroll, settingsScroll - (int) Math.round(verticalAmount * 24)));
			layoutContent();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	protected void renderOverlayLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		context.disableScissor();
		if (maxScroll > 0) {
			// a thin scroll bar on the right edge
			int areaH = contentBottom() - contentY();
			int barH = Math.max(20, areaH * areaH / (areaH + maxScroll));
			int barY = contentY() + (areaH - barH) * settingsScroll / maxScroll;
			VeloDraw.fillRounded(context, windowX + windowWidth - 7, barY, 3, barH, 1.5f, 0x40FFFFFF);
		}
	}

	/** True / false when every screen is Velo / vanilla, null when mixed. */
	private static Boolean allScreens() {
		boolean[] all = {VeloScreens.title(), VeloScreens.pause(), VeloScreens.resourcePacks(), VeloScreens.controls(), VeloScreens.statistics(),
				VeloScreens.advancements(), VeloScreens.servers(), VeloScreens.worlds(), VeloScreens.dialogs()};
		boolean first = all[0];
		for (boolean b : all) {
			if (b != first) {
				return null;
			}
		}
		return first;
	}

	/** "Velo" / "Vanilla" switch for one of the screens Velo replaces. */
	private VeloValueRow screenRow(int x, int y, int width, String label, java.util.function.BooleanSupplier get,
			java.util.function.Consumer<Boolean> set) {
		return new VeloValueRow(x, y, width, ROW_HEIGHT, Text.literal(label), VeloValueRow.Kind.CHOICE,
				() -> get.getAsBoolean() ? "Velo" : "Vanilla", null, b -> set.accept(!get.getAsBoolean()));
	}

	/** Reserves a titled card for {@code rows} rows starting at {@code y}; returns the first row's y. */
	private int section(String title, int y, int rows) {
		int height = rows * ROW_HEIGHT + CARD_PAD;
		cards.add(new int[] {contentX(), y, contentWidth(), height});
		cardTitles.add(title);
		return y + CARD_PAD / 2;
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		// the page scrolls under the header: everything up to renderOverlayLayer is clipped to the content area
		context.enableScissor(windowX, contentY() - 4, windowX + windowWidth, contentBottom());
		for (int i = 0; i < cards.size(); i++) {
			int[] c = cards.get(i);
			context.drawTextWithShadow(this.textRenderer, net.veloclient.velo.client.gui.title.TitleScreenTheme.tileFont(cardTitles.get(i)),
					c[0] + 2, c[1] - 12, VeloStyle.textMuted());
			VeloDraw.fillRounded(context, c[0], c[1], c[2], c[3], VeloStyle.RADIUS_CARD, VeloStyle.card());
			VeloDraw.strokeRounded(context, c[0], c[1], c[2], c[3], VeloStyle.RADIUS_CARD, VeloStyle.border());
		}
	}

	private boolean listeningForMenuKey;

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		if (listeningForMenuKey) {
			listeningForMenuKey = false;
			if (input.key() != net.veloclient.velo.client.util.Keys.ESCAPE) {
				var key = net.minecraft.client.util.InputUtil.Type.KEYSYM.createFromCode(input.key());
				//? if <26.1 {
				net.veloclient.velo.client.keybind.MenuKeySync.set(key.getTranslationKey());
				//?} else {
				/*net.veloclient.velo.client.keybind.MenuKeySync.set(key.getName());
				*///?}
				status = Text.literal("Saved - the launcher shows the same key.");
			}
			layoutContent();
			return true;
		}
		return super.keyPressed(input);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		if (listeningForMenuKey) {
			context.drawTextWithShadow(this.textRenderer, "Press the new key - Esc cancels", contentX() + 2, contentBottom() - 10, VeloStyle.textMuted());
		} else {
			context.drawTextWithShadow(this.textRenderer, status, contentX() + 2, contentBottom() - 10, VeloStyle.textMuted());
		}
	}
}

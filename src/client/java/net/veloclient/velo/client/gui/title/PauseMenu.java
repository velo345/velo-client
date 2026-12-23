package net.veloclient.velo.client.gui.title;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.clips.ClipRecorder;
import net.veloclient.velo.client.gui.BugReportScreen;
import net.veloclient.velo.client.gui.FriendsScreen;
import net.veloclient.velo.client.gui.ModMenuScreen;
import net.veloclient.velo.client.gui.PlayerHeads;
import net.veloclient.velo.client.gui.store.StoreScreen;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.module.Module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The pause menu over the game: where you are, a big white "Back to Game", the other buttons as tiles with item icons,
 * every menu entry (Velo menu, Advancements, Statistics, Store, Options, Friends, Report a bug, then whatever the
 * server adds - custom options, server links, quick actions, LAN - and buttons other mods put into the menu), and
 * Disconnect right under the menu panel; on the right the server you're on (ping, session, FPS, players), your quick toggles,
 * your party and "Save the last seconds as a clip".
 *
 * <p>Other mods: as on the title screen, real buttons stay real widgets, only moved and painted. Buttons a mod
 * puts into vanilla's centre column become rows in the panel; icon-like ones (feedback, bugs, reporting...) a small
 * icon row; anything a mod places elsewhere is left exactly where it is. With Essential installed (its own panel and
 * character take the right side) the cards move next to the menu instead.
 */
public final class PauseMenu {

	/**
	 * A recorder's live status for the pause menu ("REC 1:23", "Paused 0:40") - set by Velo Rewind; null shows nothing.
	 */
	public static volatile java.util.function.Supplier<String> recordingStatus = () -> null;

	// This frame's recording buttons (a recorder mod's or Velo Rewind's), drawn as small icon buttons on the quick-access card.
	private static final List<ClickableWidget> recordWidgets = new ArrayList<>();
	private static final List<String> recordIcons = new ArrayList<>();
	private static Env recordEnv;

	public interface Env {
		List<ClickableWidget> buttons();

		/** The vanilla key of a pause-menu button (incl. the LAN fallback), or null. */
		String keyOf(ClickableWidget widget);

		void undraw(ClickableWidget widget);

		ClickableWidget ukulib();
	}

	private static final List<String> MAIN = List.of("gui.advancements", "gui.stats", "menu.options");
	private static final List<String> SERVER = List.of("menu.custom_options", "menu.server_links", "menu.quick_actions", "menu.shareToLan");
	private static final Map<String, String> ICONS = Map.of(
			"gui.advancements", "trophy", "gui.stats", "stats", "menu.options", "sliders",
			"menu.custom_options", "flag", "menu.server_links", "link", "menu.quick_actions", "bolt", "menu.shareToLan", "globe");
	private static final Map<String, String> KEYS = Map.of("gui.advancements", "L");

	private static final Map<ClickableWidget, int[]> FIRST_SEEN = new WeakHashMap<>();
	private static final Set<ClickableWidget> RESTYLED = Collections.newSetFromMap(new WeakHashMap<>());

	/**
	 * Whether {@code widget} is a real button Velo paints itself here - MenuWidgetDrawMixin skips vanilla's drawing of it
	 * always, not only while vanilla renders the screen (anything drawing the widgets outside that made the vanilla
	 * buttons flash in the middle when hovering ours - bug report, 2026-11-06).
	 */
	public static boolean paintsItself(Object widget) {
		return widget instanceof ClickableWidget w && RESTYLED.contains(w);
	}

	private static HotspotButton veloMenu;
	private static HotspotButton store;
	private static HotspotButton friends;
	private static HotspotButton bug;
	private static HotspotButton tabFavorites;
	private static HotspotButton tabRecent;
	private static HotspotButton allModules;
	private static HotspotButton clip;
	private static final List<HotspotButton> toggles = new ArrayList<>();
	/** The people card: one click target per row (opens the chat / party) and per row's pill (Invite / Join). */
	private static final List<HotspotButton> peopleRows = new ArrayList<>();
	private static final List<HotspotButton> peoplePills = new ArrayList<>();
	private static final List<Runnable> rowActions = new ArrayList<>();
	private static final List<Runnable> pillActions = new ArrayList<>();
	private static final int PEOPLE_MAX = 8;
	private static String peopleNote;
	private static long peopleNoteAt;
	/**
	 * With Essential: stand-ins for vanilla's pause buttons (and ukulib's). Essential hangs its character left of
	 * "Back to Game" and its panel right of the button column, so the real buttons stay - invisible - in a narrow column
	 * in the free space right of our cards, and these take the clicks in our menu.
	 */
	private static final Map<String, HotspotButton> PROXIES = new java.util.HashMap<>();
	private static final String UKULIB = "$ukulib";
	private static List<Module> shownToggles = List.of();
	private static boolean showRecent;
	private static long clipSavedAt;
	private static String clipMessage;

	private record Row(ClickableWidget widget, String label, String icon, String key) {
	}

	private PauseMenu() {
	}

	private static long openedAt;

	public static List<ClickableWidget> createHotspots(Screen screen) {
		openedAt = System.nanoTime();
		GLASS_RECTS.clear();   // the panels of the last time it was open sit where the opening animation isn't yet
		MinecraftClient client = MinecraftClient.getInstance();
		veloMenu = new HotspotButton(Text.literal("Velo menu"), () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen()));
		store = new HotspotButton(Text.literal("Store"), () -> client.setScreen(new StoreScreen(screen)));
		friends = new HotspotButton(Text.literal("Friends"), () -> client.setScreen(new FriendsScreen(screen)));
		bug = new HotspotButton(Text.literal("Report a bug"), () -> client.setScreen(new BugReportScreen(screen)));
		tabFavorites = new HotspotButton(Text.literal("Favorites"), () -> showRecent = false);
		tabRecent = new HotspotButton(Text.literal("Recent"), () -> showRecent = true);
		allModules = new HotspotButton(Text.literal("All modules"), () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full()));
		clip = new HotspotButton(Text.literal("Save clip"), PauseMenu::saveClip);
		toggles.clear();
		for (int i = 0; i < 6; i++) {
			int index = i;
			toggles.add(new HotspotButton(Text.literal("Toggle"), () -> {
				if (index < shownToggles.size()) {
					QuickToggles.toggle(shownToggles.get(index));
				}
			}));
		}
		List<ClickableWidget> all = new ArrayList<>(List.of(veloMenu, store, friends, bug, tabFavorites, tabRecent, allModules, clip));
		all.addAll(toggles);
		peopleRows.clear();
		peoplePills.clear();
		for (int i = 0; i < PEOPLE_MAX; i++) {
			int index = i;
			peoplePills.add(new HotspotButton(Text.literal("Invite"), () -> {
				if (index < pillActions.size() && pillActions.get(index) != null) {
					pillActions.get(index).run();
				}
			}));
			peopleRows.add(new HotspotButton(Text.literal("Player"), () -> {
				if (index < rowActions.size() && rowActions.get(index) != null) {
					rowActions.get(index).run();
				}
			}));
		}
		// pills first: the screen hands a click to the first widget under the mouse, and a pill sits on its row
		all.addAll(peoplePills);
		all.addAll(peopleRows);
		PROXIES.clear();
		List<String> proxied = new ArrayList<>(List.of("menu.returnToGame", "menu.disconnect", "menu.returnToMenu", UKULIB));
		proxied.addAll(MAIN);
		proxied.addAll(SERVER);
		for (String key : proxied) {
			HotspotButton proxy = new HotspotButton(Text.literal(key), null);
			PROXIES.put(key, proxy);
			all.add(proxy);
		}
		return all;
	}

	public static void adopt(ClickableWidget widget) {
		RESTYLED.add(widget);
		widget.visible = false;
	}

	private static boolean menuWasShown;
	private static boolean skippedBlur;
	private static final net.veloclient.velo.client.gui.glass.SharpFrame.Pacer BLUR_PACER = new net.veloclient.velo.client.gui.glass.SharpFrame.Pacer();

	/**
	 * PauseBlurPaceMixin, before the background: true = skip vanilla's blur this frame (the glass look, the menu fully
	 * open, panels known from the last frame) - the blur runs for real at most 60 times a second.
	 */
	public static boolean skipBlur() {
		boolean velo = menuWasShown && net.veloclient.velo.client.gui.VeloScreens.pause() && net.veloclient.velo.client.gui.widget.VeloStyle.glass();
		if (velo && !net.veloclient.velo.client.gui.glass.SharpFrame.blurActive()) {
			// glass with Blur 0: no blur and no copies - and not vanilla's dark in-world backdrop either (the copy covered it
			// before): the game stays clear under Velo's own dim
			skippedBlur = true;
			return true;
		}
		// only Velo's pause menu draws the blurred copy back: with vanilla's screen picked (Settings > Screens) the panels left
		// over from before would have switched vanilla's blur off on most frames
		boolean steady = menuWasShown && net.veloclient.velo.client.gui.VeloScreens.pause()
				&& net.veloclient.velo.client.gui.widget.VeloStyle.glass() && !GLASS_RECTS.isEmpty()
				&& System.nanoTime() - openedAt > 400_000_000L;
		skippedBlur = steady && !BLUR_PACER.blurNow(false);
		return skippedBlur;
	}

	/**
	 * Start of the frame: hides what we paint and lays the dim down first - under vanilla and under other mods'
	 * menus (Essential's panels draw during the screen render, so a dim painted afterwards greyed them out).
	 */
	public static void beforeVanilla(DrawContext context, int width, int height) {
		for (ClickableWidget widget : RESTYLED) {
			widget.visible = false;
		}
		MenuKit.panelSink = null;
		List<int[]> glassRects = new ArrayList<>(GLASS_RECTS.size() <= MAX_GLASS_RECTS ? GLASS_RECTS : List.of());
		GLASS_RECTS.clear();
		if (!menuWasShown) {
			return;
		}
		if (skippedBlur) {
			// no blur this frame (SharpFrame.Pacer): the live game, and the last blurred copy behind each panel
			skippedBlur = false;
			for (int[] r : glassRects) {
				net.veloclient.velo.client.gui.glass.SharpFrame.drawBlurredInside(context, width, height, r[0], r[1], r[2], r[3], r.length > 4 ? r[4] : 0);
			}
		} else if (net.veloclient.velo.client.gui.widget.VeloStyle.glass() && net.veloclient.velo.client.gui.glass.SharpFrame.prepareBoth()) {
			// the game stays sharp; only behind the panels and buttons it's frosted (rects from the last frame - none yet on
			// the first frame after opening: then all sharp, not one frame of frost over the whole game)
			net.veloclient.velo.client.gui.glass.SharpFrame.drawSharpExcept(context, width, height, glassRects);
		}
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 320_000_000f);
		float eased = 1f - (float) Math.pow(1f - open, 3);
		// Customize: how dark (100 = Velo's default, up to twice as dark), the tint, and the side the menu is on
		ScreenLook.Pause look = ScreenLook.pause();
		float k = look.dim / 100f * (net.veloclient.velo.client.gui.widget.VeloStyle.glass() ? 0.45f : 1f);   // glass: the game stays visible
		int dimA = Math.min(255, Math.round(0xD0 * eased * k));
		int dimB = Math.min(255, Math.round(0x59 * eased * k * (k > 1f ? k : 1f)));
		int tint = look.tint & 0xFFFFFF;
		int split = Math.round(width * 0.55f);
		boolean rightSide = look.align.equals("right") && !FabricLoader.getInstance().isModLoaded("essential");
		if (rightSide) {
			MenuKit.hGradient(context, width - split, 0, split, height, (dimB << 24) | tint, (dimA << 24) | tint);
			context.fill(0, 0, width - split, height, (dimB << 24) | tint);
		} else {
			MenuKit.hGradient(context, 0, 0, split, height, (dimA << 24) | tint, (dimB << 24) | tint);
			context.fill(split, 0, width, height, (dimB << 24) | tint);
		}
	}

	/** The glass panels and buttons drawn this frame - next frame the blur goes behind them. */
	private static final List<int[]> GLASS_RECTS = new ArrayList<>();
	/** More panels than the pause menu ever has: something else filled the list - drop it rather than freeze. */
	private static final int MAX_GLASS_RECTS = 64;

	/** Word colour of the menu rows (Customize), set per frame. */
	private static int navColor = 0xFFE4E4E8;

	/** The menu's panel in the chosen style. */
	private static void panel(DrawContext context, int x, int y, int w, int h, String style) {
		switch (style) {
			case "solid" -> {
				VeloDraw.shadow(context, x, y, w, h, 9, 14, 4, 0x55000000);
				VeloDraw.fillRounded(context, x, y, w, h, 9, 0xF40E0C10);
				VeloDraw.strokeRounded(context, x, y, w, h, 9, MenuKit.HAIRLINE);
			}
			case "clear" -> {
				// just the words over the game
			}
			default -> MenuKit.panel(context, x, y, w, h, 9);
		}
	}

	private static boolean hovered(int mouseX, int mouseY, ClickableWidget w) {
		return w.visible && MenuKit.inside(mouseX, mouseY, w.getX(), w.getY(), w.getWidth(), w.getHeight());
	}

	private static void place(ClickableWidget widget, int x, int y, int w, int h) {
		if (widget instanceof HotspotButton hotspot) {
			hotspot.place(x, y, w, h, true);
			if (hotspot.forward() != null) {
				hotspot.active = hotspot.forward().active;
			}
		} else {
			widget.setX(x);
			widget.setY(y);
			widget.setWidth(w);
			widget.setHeight(h);
			RESTYLED.add(widget);
		}
	}

	public static void render(DrawContext context, int width, int height, int mouseX, int mouseY, Env env) {
		MenuKit.accentOverride = ScreenLook.pause().accent;
		try {
			renderMenu(context, width, height, mouseX, mouseY, env);
		} finally {
			MenuKit.accentOverride = -1;
		}
	}

	private static void renderMenu(DrawContext context, int width, int height, int mouseX, int mouseY, Env env) {
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		for (ClickableWidget widget : RESTYLED) {
			widget.visible = true;
		}
		boolean menuShown = false;
		for (ClickableWidget widget : env.buttons()) {
			if ("menu.returnToGame".equals(env.keyOf(widget))) {
				menuShown = true;
			}
		}
		menuWasShown = menuShown;
		MenuKit.panelSink = GLASS_RECTS;
		if (!menuShown) {
			// F3+Esc pauses without a menu: nothing of ours either.
			hideCards();
			for (HotspotButton hotspot : List.of(veloMenu, store, friends, bug)) {
				hotspot.place(0, 0, 0, 0, false);
			}
			return;
		}
		// Opening: the dim fades in, the menu slides in from the left and the cards from the right.
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 320_000_000f);
		float eased = 1f - (float) Math.pow(1f - open, 3);

		boolean compact = height < 300;
		int margin = clamp(Math.round(width * 0.05f), 12, 48);
		int top = clamp(Math.round(height * 0.07f), 8, 48);
		int colW = clamp(Math.round(width * 0.36f), 180, 240);

		// ---- Sort the buttons ----
		java.util.Map<String, ClickableWidget> byKey = new java.util.HashMap<>();
		List<Row> modRows = new ArrayList<>();
		Row modsRow = null;
		recordWidgets.clear();
		recordIcons.clear();
		recordEnv = env;
		List<ClickableWidget> iconWidgets = new ArrayList<>();
		List<String> iconKeys = new ArrayList<>();
		ClickableWidget ukulib = env.ukulib();
		for (ClickableWidget widget : env.buttons()) {
			if (widget instanceof HotspotButton) {
				continue;
			}
			int[] first = FIRST_SEEN.computeIfAbsent(widget, w -> new int[] {w.getX(), w.getY(), w.getWidth(), w.getHeight()});
			String key = env.keyOf(widget);
			if (key != null) {
				byKey.put(key, widget);
				KEY_OF.put(widget, key);
				continue;
			}
			if (widget == ukulib) {
				// ukulib paints a player face over its button every frame: keep the real one off-screen, click it via ours.
				RESTYLED.remove(widget);
				widget.setX(-10000);
				widget.setY(-10000);
				HotspotButton proxy = PROXIES.get(UKULIB);
				if (proxy != null) {
					iconWidgets.add(proxy.forwardTo(widget));
					iconKeys.add("extensions");
				}
				continue;
			}
			String label = MenuKit.plainLabel(widget.getMessage().getString(), "");
			String className = widget.getClass().getName();
			// Essential builds its own pause panel around its widgets - never move or restyle them.
			if (className.startsWith("gg.essential.") || label.startsWith("<") && label.endsWith(">")) {
				continue;
			}
			// Mod Menu gets a labelled row in the panel - as a small icon nobody recognised it.
			if (className.startsWith("com.terraformersmc.modmenu")) {
				modsRow = new Row(widget, "Mods", "mods", null);
				continue;
			}
			String iconKey = TitleScreenTheme.matchExtraIcon(TitleScreenTheme.ESCAPE_EXTRA_ICONS, label);
			String recording = TitleScreenTheme.matchExtraIcon(TitleScreenTheme.RECORDING_SIDE_ICONS, label);
			// Vanilla's own extras (Report Bugs, Feedback...) always belong to the menu, wherever vanilla put them.
			boolean vanilla = widget.getClass().getName().startsWith("net.minecraft.");
			boolean meantForMenu = vanilla || Math.abs(first[0] + first[2] / 2 - width / 2) <= 110 || first[0] < margin + colW + 10;
			if (vanilla && iconKey == null && recording == null) {
				iconKey = "bug";
				if (!label.toLowerCase(java.util.Locale.ROOT).contains("bug")) {
					iconKey = "extensions";
				}
			}
			if (recording != null) {
				// Start / pause / stop of a recorder: small square buttons on the quick-access card (see recordButtons).
				recordWidgets.add(widget);
				recordIcons.add(recording);
			} else if (iconKey != null && (meantForMenu || first[2] <= 24)) {
				iconWidgets.add(widget);
				iconKeys.add(iconKey);
			} else if (meantForMenu && !label.isEmpty() && first[2] >= 40) {
				modRows.add(new Row(widget, label, "extensions", null));
			} else if (label.isEmpty() || first[2] <= 24 && first[3] <= 24) {
				// Small icon buttons from any mod join the icon row in the panel.
				iconWidgets.add(widget);
				iconKeys.add("extensions");
			}
			// Anything else belongs to its mod's own layout: untouched.
		}

		boolean essentialMode = FabricLoader.getInstance().isModLoaded("essential");
		Map<String, ClickableWidget> anchors = new java.util.HashMap<>();
		if (essentialMode) {
			for (Map.Entry<String, ClickableWidget> entry : new ArrayList<>(byKey.entrySet())) {
				HotspotButton proxy = PROXIES.get(entry.getKey());
				if (proxy != null) {
					RESTYLED.remove(entry.getValue());
					anchors.put(entry.getKey(), entry.getValue());
					byKey.put(entry.getKey(), proxy.forwardTo(entry.getValue()));
				}
			}
		}

		// ---- Left column (Customize: or on the right - never with Essential, its character needs the left half) ----
		ScreenLook.Pause look = ScreenLook.pause();
		boolean rightSide = look.align.equals("right") && !essentialMode;
		int colX = rightSide ? width - margin - colW : margin;
		navColor = look.color >= 0 ? 0xFF000000 | look.color : 0xFFE4E4E8;
		context.getMatrices().pushMatrix();
		MenuKit.sinkOffsetX = Math.round((rightSide ? 30f : -30f) * (1f - eased));   // the blur behind a panel slides with it (VELO-183)
		context.getMatrices().translate((rightSide ? 30f : -30f) * (1f - eased), 0f);
		int y = top;
		// Where you are: the server's icon (a grass block in your own world), its name and address
		boolean single = MenuInfo.singleplayer();
		String place = single ? MenuInfo.worldName() : MenuInfo.serverName();
		Identifier face = single ? null : LastServer.icon();
		int headH = compact ? 24 : 32;
		if (face != null) {
			MenuKit.texture(context, face, colX, y, headH, 64);
		} else {
			item(context, "minecraft:grass_block", colX, y, headH / 16f);
		}
		int headX = colX + headH + 8;
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.displayLg(place == null ? "Paused" : place), colX + colW - headX), headX, y - (compact ? 1 : 0), MenuKit.TEXT);
		String where = single ? "Singleplayer" : MenuInfo.serverAddress();
		int ping = MenuInfo.ping();
		String line = (where == null ? "Paused" : where) + (single || ping < 0 ? "" : "  ·  " + ping + " ms");
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(line), colX + colW - headX), headX, y + headH - 8, MenuKit.TEXT_2);
		y += headH + (compact ? 6 : 10);

		ClickableWidget back = byKey.get("menu.returnToGame");
		int backH = compact ? 22 : 30;
		if (back != null) {
			place(back, colX, y, colW, backH);
			GLASS_RECTS.add(new int[] {colX + MenuKit.sinkOffsetX, y, colW, backH, net.veloclient.velo.client.gui.widget.VeloStyle.glass() ? backH / 2 : 7});
			float hover = MenuKit.hover(back, hovered(mouseX, mouseY, back));
			MenuKit.whiteButton(context, colX, y, colW, backH, hover);
			Text word = MenuKit.uiBold(label(back));
			int wx = colX + (colW - MenuKit.width(renderer, word) - 14) / 2;
			int face2 = backH - 2;
			MenuKit.icon(context, "play", wx, y + (face2 - 10) / 2, 10, MenuKit.DARK_TEXT);
			MenuKit.text(context, renderer, word, wx + 14, y + (face2 - MenuKit.H_UI) / 2, MenuKit.DARK_TEXT);
			MenuKit.keyHint(context, renderer, "ESC", colX + colW - 9, y + (face2 - MenuKit.H_MONO) / 2, 0x80101014);
			y += backH + 6;
		}

		List<Row> rows = new ArrayList<>();
		rows.add(new Row(veloMenu, "Velo menu", "grid", MenuInfo.menuKey()));
		for (String key : MAIN) {
			if (byKey.containsKey(key)) {
				rows.add(new Row(byKey.get(key), label(byKey.get(key)), ICONS.get(key), KEYS.get(key)));
			}
			if (key.equals("gui.stats")) {
				rows.add(new Row(store, "Store", "store", null));
			}
			if (key.equals("menu.options") && modsRow != null) {
				rows.add(modsRow);
			}
		}
		rows.add(new Row(friends, "Friends", "friends", null));
		rows.add(new Row(bug, "Report a bug", "bug", null));
		for (String key : SERVER) {
			if (byKey.containsKey(key)) {
				rows.add(new Row(byKey.get(key), label(byKey.get(key)), ICONS.get(key), null));
			}
		}
		rows.addAll(modRows);

		// the rest as inventory-like tiles, two to a row; an odd last one takes the whole row
		ClickableWidget leave = byKey.containsKey("menu.disconnect") ? byKey.get("menu.disconnect") : byKey.get("menu.returnToMenu");
		int leaveH = compact ? 18 : 24;
		int iconRowH = iconWidgets.isEmpty() ? 0 : 20;
		int lines = (rows.size() + 1) / 2;
		int gap = 4;
		int room4tiles = height - top - (leave != null ? leaveH + 8 : 0) - y - iconRowH;
		int tileH = clamp((room4tiles + gap) / Math.max(1, lines) - gap, 14, 30);
		int half = (colW - gap) / 2;
		for (int i = 0; i < rows.size(); i++) {
			boolean wide = i == rows.size() - 1 && i % 2 == 0;
			drawTile(context, renderer, rows.get(i), colX + (i % 2) * (half + gap), y + (i / 2) * (tileH + gap),
					wide ? colW : half, tileH, look.panel, mouseX, mouseY);
		}
		int ry = y + lines * (tileH + gap);
		if (!iconWidgets.isEmpty()) {
			int ix = colX;
			for (int i = 0; i < iconWidgets.size(); i++) {
				ClickableWidget widget = iconWidgets.get(i);
				if (widget instanceof HotspotButton hotspot) {
					hotspot.place(ix, ry, 16, 16, true);
				} else {
					env.undraw(widget);
					widget.setX(ix);
					widget.setY(ry);
					widget.setWidth(16);
					widget.setHeight(16);
				}
				float hover = MenuKit.hover(widget, hovered(mouseX, mouseY, widget));
				panel(context, ix, ry, 16, 16, look.panel);
				VeloDraw.fillRounded(context, ix, ry, 16, 16, 4, VeloAnim.lerpArgb(0x00FFFFFF, 0x26FFFFFF, hover));
				MenuKit.icon(context, iconKeys.get(i), ix + 3, ry + 3, 10, widget.active ? 0xFFC9C9D1 : 0xFF66666E);
				ix += 20;
			}
			ry += iconRowH;
		}

		if (leave != null) {
			// right under the menu panel (anchored top-left with it), not at the bottom of the screen - the same 8 gap as
			// between Back to Game and the panel (the panel already leaves leaveH + 8 for it)
			int ly = Math.min(ry + 4, height - top - leaveH);
			place(leave, colX, ly, colW, leaveH);
			GLASS_RECTS.add(new int[] {colX + MenuKit.sinkOffsetX, ly, colW, leaveH, leaveH / 2});
			float hover = MenuKit.hover(leave, hovered(mouseX, mouseY, leave));
			if (net.veloclient.velo.client.gui.widget.VeloStyle.glass()) {
				// glass pill; it only warms up red when you point at it
				// clearly a button, even over the blur: a red-tinted pill with a soft edge, warmer on hover
				VeloDraw.fillRounded(context, colX, ly, colW, leaveH, leaveH / 2f, VeloAnim.lerpArgb(0xCC2A1618, 0xE0442024, hover));
				VeloDraw.strokeRounded(context, colX, ly, colW, leaveH, leaveH / 2f, 1f, VeloAnim.lerpArgb(0x55FF5A5F, 0xAAFF5A5F, hover));
			} else {
				VeloDraw.fillRounded(context, colX, ly, colW, leaveH, 7, VeloAnim.lerpArgb(0x00000000, 0x24FF5A5F, hover));
				VeloDraw.strokeRounded(context, colX, ly, colW, leaveH, 7, VeloAnim.lerpArgb(0x59FF5A5F, 0xFFFF5A5F, hover));
			}
			Text label = MenuKit.uiBold(label(leave));
			int lx = colX + (colW - MenuKit.width(renderer, label) - 18) / 2;
			item(context, "minecraft:oak_door", lx, ly + (leaveH - 14) / 2, 14 / 16f);
			MenuKit.text(context, renderer, label, lx + 18, ly + (leaveH - MenuKit.H_UI) / 2, MenuKit.RED_TEXT);
		}
		// Vanilla's other leftovers (the other leave button when both exist) go under Disconnect's spot.
		for (String key : List.of("menu.returnToMenu", "menu.disconnect")) {
			ClickableWidget widget = byKey.get(key);
			if (widget != null && widget != leave) {
				widget.setX(-10000);
			}
		}

		context.getMatrices().popMatrix();
		MenuKit.sinkOffsetX = 0;

		// ---- Right column: cards ----
		int cardW = clamp(Math.round(width * 0.26f), 160, 210);
		int cardX = essentialMode ? margin + colW + 16 : rightSide ? margin : width - margin - cardW;
		boolean room = essentialMode || (rightSide ? cardX + cardW + 16 < colX : cardX > margin + colW + 16);
		if (essentialMode) {
			// Essential's character goes right next to the menu - it has to stay in the left half of the screen (see
			// EssentialAnchors) - and the cards after it, when they fit before Essential's side menu; else they give way.
			// One top anchor here (Back to Game) - split anyway: see anchorForEssential (a wide anchor, its left edge off-screen).
			EssentialAnchors.Plan plan = EssentialAnchors.plan(width, margin + colW, true);
			if (plan != null && plan.playerShown()) {
				cardX = EssentialAnchors.playerRight(margin + colW) + 14;
				room = cardX + cardW + 8 <= EssentialAnchors.menuLeft(width, plan.topX() + EssentialAnchors.ANCHOR_W);
			} else if (plan != null) {
				// No room for Essential's character: it goes, its side menu (host, invite...) stays - right of our cards if they fit.
				cardX = margin + colW + 16;
				room = cardX + cardW + 8 <= EssentialAnchors.menuLeft(width, plan.menuX() + EssentialAnchors.ANCHOR_W);
			} else {
				room = true;
			}
			anchorForEssential(anchors, plan);
		}
		if (!room || !look.cards) {
			hideCards();
			return;
		}
		context.getMatrices().pushMatrix();
		MenuKit.sinkOffsetX = Math.round((rightSide ? -30f : 30f) * (1f - eased));
		context.getMatrices().translate((rightSide ? -30f : 30f) * (1f - eased), 0f);
		int cy = top;
		cy = serverCard(context, renderer, cardX, cy, cardW);
		cy += 8;
		int beforeToggles = cy;
		// the people card below keeps room for its heading and a row: the toggles give up a row or two for it
		int peopleRoom = peopleWanted() ? 58 : 0;
		cy = togglesCard(context, renderer, cardX, cy, cardW, mouseX, mouseY, height - top - peopleRoom);
		if (cy < beforeToggles && !recordWidgets.isEmpty()) {
			// No room for the toggles: the recording buttons get a slim card of their own.
			cy = beforeToggles;
			MenuKit.panel(context, cardX, cy, cardW, 32, 9);
			recordButtons(context, renderer, cardX + 8, cardX + cardW - 8, cy + 8, mouseX, mouseY);
			cy += 32;
		} else if (cy < beforeToggles) {
			cy = beforeToggles - 8;
		}
		// your party (heads + what they're doing), invites to you, then online friends - under the toggles, never into
		// the clip button's spot at the bottom
		cy = peopleCard(context, renderer, cardX, cy + 8, cardW, mouseX, mouseY, height - top - (ClipRecorder.active() ? 30 : 0));
		if (ClipRecorder.active() && cy + 30 < height - top) {
			int ch = 22;
			int clipY = Math.max(cy + 8, height - top - ch);
			clip.place(cardX, clipY, cardW, ch, true);
			float hover = MenuKit.hover(clip, hovered(mouseX, mouseY, clip));
			MenuKit.panel(context, cardX, clipY, cardW, ch, 8);
			if (hover > 0.01f) {
				VeloDraw.strokeRounded(context, cardX, clipY, cardW, ch, 8, VeloAnim.lerpArgb(MenuKit.HAIRLINE, MenuKit.accent(), hover));
			}
			boolean recent = System.currentTimeMillis() - clipSavedAt < 3000 && clipMessage != null;
			String text = recent ? clipMessage : "Save last " + Math.round(Math.min(30, ClipRecorder.bufferedSeconds())) + " s as clip";
			Text label = MenuKit.uiBold(text);
			int lw = MenuKit.width(renderer, label) + 12;
			int lx = cardX + (cardW - lw) / 2;
			VeloDraw.fillCircle(context, lx + 3, clipY + ch / 2f, 3f, recent ? MenuKit.GREEN : 0xFFFF5A5F);
			MenuKit.text(context, renderer, label, lx + 12, clipY + (ch - MenuKit.H_UI) / 2, MenuKit.TEXT);
		} else {
			clip.place(0, 0, 0, 0, false);
		}
		context.getMatrices().popMatrix();
		MenuKit.sinkOffsetX = 0;
	}

	/** A row's words: the real button's label, also through a stand-in. */
	private static String label(ClickableWidget widget) {
		ClickableWidget real = widget instanceof HotspotButton hotspot && hotspot.forward() != null ? hotspot.forward() : widget;
		// a server pack's picture characters are dropped (VELO-185); a label made only of them reads vanilla's English
		String key = KEY_OF.get(real);   // null for Velo's own and mods' buttons - Map.ofEntries throws on a null key
		return MenuKit.plainLabel(real.getMessage().getString(), key == null ? "" : ENGLISH.getOrDefault(key, ""));
	}

	/** Which vanilla key each of this frame's buttons has (for {@link #label}'s fallback). */
	private static final Map<ClickableWidget, String> KEY_OF = new java.util.WeakHashMap<>();
	private static final Map<String, String> ENGLISH = Map.ofEntries(
			Map.entry("menu.returnToGame", "Back to Game"), Map.entry("gui.advancements", "Advancements"),
			Map.entry("gui.stats", "Statistics"), Map.entry("menu.options", "Options..."),
			Map.entry("menu.custom_options", "Custom Options..."), Map.entry("menu.server_links", "Server Links..."),
			Map.entry("menu.quick_actions", "Quick Actions..."), Map.entry("menu.shareToLan", "Open to LAN"),
			Map.entry("menu.returnToMenu", "Save and Quit to Title"), Map.entry("menu.disconnect", "Disconnect"));

	/**
	 * Essential: the real buttons stay as invisible, unclickable anchors (our proxies take the clicks), parked so
	 * Essential draws its character right of our menu and cards and its side menu at the right edge - see
	 * {@link EssentialAnchors}.
	 */
	private static void anchorForEssential(Map<String, ClickableWidget> anchors, EssentialAnchors.Plan plan) {
		for (ClickableWidget widget : anchors.values()) {
			int[] first = FIRST_SEEN.get(widget);
			if (plan != null && !plan.playerShown()) {
				// Essential takes its character from this button's left edge and its side menu from its right edge: one
				// very wide anchor puts the character off-screen and keeps the side menu where the plan wants it.
				widget.setX(plan.topX());
				widget.setWidth(plan.menuX() + EssentialAnchors.ANCHOR_W - plan.topX());
			} else {
				widget.setX(plan == null ? -10000 : plan.topX());
				widget.setWidth(EssentialAnchors.ANCHOR_W);
			}
			if (first != null) {
				widget.setY(first[1]);
				widget.setHeight(first[3]);
			}
			widget.visible = false;
		}
	}

	private static void hideCards() {
		for (HotspotButton hotspot : List.of(tabFavorites, tabRecent, allModules, clip)) {
			hotspot.place(0, 0, 0, 0, false);
		}
		for (HotspotButton toggle : toggles) {
			toggle.place(0, 0, 0, 0, false);
		}
		hidePeople(0);
	}

	private static void hidePeople(int from) {
		for (int i = from; i < peopleRows.size(); i++) {
			peopleRows.get(i).place(0, 0, 0, 0, false);
			peoplePills.get(i).place(0, 0, 0, 0, false);
		}
	}

	private static final Map<String, String> ITEMS = Map.ofEntries(
			Map.entry("grid", "nether_star"), Map.entry("trophy", "knowledge_book"), Map.entry("stats", "filled_map"),
			Map.entry("store", "emerald"), Map.entry("sliders", "comparator"), Map.entry("mods", "crafting_table"),
			Map.entry("friends", "player_head"), Map.entry("bug", "spider_eye"), Map.entry("flag", "white_banner"),
			Map.entry("link", "compass"), Map.entry("bolt", "redstone_torch"), Map.entry("globe", "ender_pearl"),
			Map.entry("extensions", "chest"));
	private static final Map<String, net.minecraft.item.ItemStack> STACKS = new java.util.HashMap<>();

	/** A real Minecraft item as an icon, scaled from its 16 px. */
	private static void item(DrawContext context, String id, int x, int y, float scale) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);
		context.drawItemWithoutEntity(STACKS.computeIfAbsent(id, net.veloclient.velo.client.pvp.PvpCompat::itemStack), 0, 0);
		context.getMatrices().popMatrix();
	}

	private static void drawTile(DrawContext context, TextRenderer renderer, Row row, int x, int y, int w, int h, String style,
			int mouseX, int mouseY) {
		ClickableWidget widget = row.widget();
		place(widget, x, y, w, h);
		float hover = MenuKit.hover(widget, widget.active && hovered(mouseX, mouseY, widget));
		panel(context, x, y, w, h, style);
		if (hover > 0.01f) {
			VeloDraw.fillRounded(context, x, y, w, h, 7, (Math.round(0x1E * hover) << 24) | 0xFFFFFF);
			VeloDraw.strokeRounded(context, x, y, w, h, 7, (Math.round(0x66 * hover) << 24) | 0xFFFFFF);
		}
		float size = Math.min(14, h - 4);
		// the item hops up a little under the mouse
		item(context, "minecraft:" + ITEMS.getOrDefault(row.icon(), "chest"), x + 4, Math.round(y + (h - size) / 2f - hover), size / 16f);
		int color = widget.active ? VeloAnim.lerpArgb(navColor, 0xFFFFFFFF, hover) : 0xFF6E6E78;
		int textX = x + 7 + Math.round(size);
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(row.label()), x + w - 2 - textX), textX, y + (h - MenuKit.H_UI) / 2, color);
	}

	/** How this session is going: time, FPS, players. */
	private static int serverCard(DrawContext context, TextRenderer renderer, int x, int y, int w) {
		int h = 36;
		MenuKit.panel(context, x, y, w, h, 9);
		boolean single = MenuInfo.singleplayer();
		int tileW = (w - 12 - 8) / 3;
		long start = LastServer.sessionStart();
		long minutes = start == 0 ? 0 : (System.currentTimeMillis() - start) / 60_000;
		String session = minutes >= 60 ? (minutes / 60) + "h " + (minutes % 60) + "m" : minutes + "m";
		int players = MenuInfo.playersOnline();
		String[][] stats = {{"Session", session}, {"FPS", String.valueOf(MenuInfo.fps())}, {single ? "Players" : "Online", players < 0 ? "-" : String.valueOf(players)}};
		for (int i = 0; i < 3; i++) {
			int tx = x + 6 + i * (tileW + 4);
			MenuKit.tile(context, tx, y + 6, tileW, 24, 6);
			MenuKit.text(context, renderer, MenuKit.ui(stats[i][0]), tx + 5, y + 9, 0xFF8A8A95);
			MenuKit.text(context, renderer, MenuKit.displaySm(stats[i][1]), tx + 5, y + 19, MenuKit.TEXT);
		}
		return y + h;
	}

	private static int togglesCard(DrawContext context, TextRenderer renderer, int x, int y, int w, int mouseX, int mouseY, int maxBottom) {
		List<Module> modules = showRecent ? QuickToggles.recent() : QuickToggles.favorites();
		int rowH = 15;
		int fit = Math.max(0, (maxBottom - 30 - y - 50) / rowH);
		int rows = Math.min(Math.min(toggles.size(), modules.size()), fit);
		int h = 8 + 16 + 4 + rows * rowH + 4 + 14 + 4;
		if (rows == 0) {
			hideToggles();
			return y - 8;
		}
		MenuKit.panel(context, x, y, w, h, 9);
		// Tabs: Favorites / Recent
		int tx = x + 8;
		int ty = y + 8;
		Text fav = MenuKit.uiBold("Favorites");
		Text rec = MenuKit.uiBold("Recent");
		int favW = MenuKit.width(renderer, fav) + 14;
		int recW = MenuKit.width(renderer, rec) + 14;
		boolean glass = net.veloclient.velo.client.gui.widget.VeloStyle.glass();
		VeloDraw.fillRounded(context, tx, ty, favW + recW + 4, 16, glass ? 8 : 5, glass ? 0x47000000 : 0x0DFFFFFF);
		// the pill glides to the picked tab (it jumped before)
		float t = MenuKit.hover("pause:recentTab", showRecent);
		float pillX = tx + 2 + favW * t;
		float pillW = favW + (recW - favW) * t;
		VeloDraw.fillRounded(context, pillX, ty + 2, pillW, 12, glass ? 6 : 4, glass ? MenuKit.accent() : 0xFF2A2A32);
		int on = glass ? MenuKit.onAccent() : MenuKit.TEXT;
		MenuKit.text(context, renderer, fav, tx + 2 + 7, ty + 4, net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(on, 0xFF9D9DA8, t));
		MenuKit.text(context, renderer, rec, tx + 2 + favW + 7, ty + 4, net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(0xFF9D9DA8, on, t));
		tabFavorites.place(tx + 2, ty, favW, 16, true);
		tabRecent.place(tx + 2 + favW, ty, recW, 16, true);
		recordButtons(context, renderer, tx + favW + recW + 10, x + w - 8, ty, mouseX, mouseY);

		shownToggles = modules.subList(0, rows);
		int ry = y + 28;
		for (int i = 0; i < toggles.size(); i++) {
			HotspotButton hotspot = toggles.get(i);
			if (i >= shownToggles.size()) {
				hotspot.place(0, 0, 0, 0, false);
				continue;
			}
			Module module = shownToggles.get(i);
			hotspot.place(x + 4, ry, w - 8, rowH, true);
			float hover = MenuKit.hover(hotspot, hovered(mouseX, mouseY, hotspot));
			if (hover > 0.01f) {
				VeloDraw.fillRounded(context, x + 4, ry, w - 8, rowH, 5, ((Math.round(0x12 * hover)) << 24) | 0xFFFFFF);
			}
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(module.displayName()), w - 44), x + 10, ry + (rowH - MenuKit.H_UI) / 2, MenuKit.TEXT);
			MenuKit.onOff(context, renderer, x + w - 33, ry + 2, 23, rowH - 4, module.isEnabled());
			ry += rowH;
		}
		MenuKit.hairline(context, x + 8, ry + 3, w - 16);
		Text all = MenuKit.uiBold("All modules  ›");
		int allW = MenuKit.width(renderer, all);
		allModules.place(x + 8, ry + 6, allW, 12, true);
		MenuKit.text(context, renderer, all, x + 10, ry + 8,
				VeloAnim.lerpArgb(MenuKit.accentText(), 0xFFFFFFFF, MenuKit.hover(allModules, hovered(mouseX, mouseY, allModules))));
		return y + h;
	}

	/**
	 * The recording controls, right-aligned in [left, right] at y: 16 px square icon buttons, a pulsing red dot and the
	 * recorder's status (when it reports one and there's room).
	 */
	private static void recordButtons(DrawContext context, TextRenderer renderer, int left, int right, int y, int mouseX, int mouseY) {
		if (recordWidgets.isEmpty()) {
			return;
		}
		int size = 16;
		int bx = right - recordWidgets.size() * (size + 4) + 4;
		for (int i = 0; i < recordWidgets.size(); i++) {
			ClickableWidget widget = recordWidgets.get(i);
			if (recordEnv != null) {
				recordEnv.undraw(widget);
			}
			widget.setX(bx);
			widget.setY(y);
			widget.setWidth(size);
			widget.setHeight(size);
			float hover = MenuKit.hover(widget, hovered(mouseX, mouseY, widget));
			String icon = recordIcons.get(i);
			boolean stop = icon.equals("record_stop") || icon.equals("record_cancel");
			int base = stop ? 0x1FFF5A5F : 0x14FFFFFF;
			VeloDraw.fillRounded(context, bx, y, size, size, 5, VeloAnim.lerpArgb(base, stop ? 0x55FF5A5F : 0x30FFFFFF, hover));
			if (hover > 0.01f) {
				VeloDraw.strokeRounded(context, bx, y, size, size, 5, VeloAnim.lerpArgb(0x00FFFFFF, stop ? 0xFFFF5A5F : 0x80FFFFFF, hover));
			}
			MenuKit.icon(context, icon, bx + 4, y + 4, 8, stop ? 0xFFFF7A7E : 0xFFE4E4E8);
			bx += size + 4;
		}
		String status = recordingStatus.get();
		int statusRight = right - recordWidgets.size() * (size + 4) - 2;
		if (status != null && !status.isEmpty()) {
			Text label = MenuKit.mono(status);
			int lw = MenuKit.width(renderer, label);
			if (statusRight - lw - 10 >= left) {
				boolean paused = status.startsWith("Paused");
				float pulse = paused ? 1f : 0.55f + 0.45f * (float) Math.abs(Math.sin(System.currentTimeMillis() / 400.0));
				int dot = paused ? 0xFFB0B0BA : (Math.round(255 * pulse) << 24) | 0xFF4A50;
				VeloDraw.fillCircle(context, statusRight - lw - 6, y + size / 2f, 3f, dot);
				MenuKit.text(context, renderer, label, statusRight - lw, y + (size - MenuKit.H_MONO) / 2, paused ? 0xFF9D9DA8 : 0xFFFF7A7E);
			}
		}
	}

	private static void hideToggles() {
		for (HotspotButton hotspot : List.of(tabFavorites, tabRecent, allModules)) {
			hotspot.place(0, 0, 0, 0, false);
		}
		for (HotspotButton toggle : toggles) {
			toggle.place(0, 0, 0, 0, false);
		}
	}

	/** Anyone for the people card: a party, an invite to one, or a friend online. */
	private static boolean peopleWanted() {
		if (SocialClient.party() != null || !SocialClient.partyInvites().isEmpty()) {
			return true;
		}
		for (SocialClient.Friend friend : SocialClient.friends()) {
			if (friend.online) {
				return true;
			}
		}
		return false;
	}

	/** One row of the people card. */
	private record Person(String uuid, String name, String status, int dot, String pill, Runnable open, Runnable act) {
	}

	/**
	 * Your party and your friends, at a glance from the pause menu (2026-12-05): party members first (head, online dot,
	 * what they're doing), invites to you (Join), then friends online (Invite - it starts a party when you have none).
	 * A row opens the party / the chat with that friend. Rows only as many as fit above {@code maxBottom}; nothing at all
	 * without the social connection or anyone to show. Returns the card's bottom ({@code y - 8} when nothing is drawn).
	 */
	private static int peopleCard(DrawContext context, TextRenderer renderer, int x, int y, int w, int mouseX, int mouseY, int maxBottom) {
		rowActions.clear();
		pillActions.clear();
		JsonObject party = SocialClient.party();
		String me = SocialClient.myUuidPublic();
		List<Person> inParty = new ArrayList<>();
		java.util.Set<String> taken = new java.util.HashSet<>();
		if (party != null) {
			for (String key : List.of("members", "invited")) {
				if (!party.has(key)) {
					continue;
				}
				boolean invited = key.equals("invited");
				for (JsonElement element : party.getAsJsonArray(key)) {
					JsonObject member = element.getAsJsonObject();
					String uuid = member.has("uuid") ? member.get("uuid").getAsString() : "";
					taken.add(uuid);
					String name = member.has("name") ? member.get("name").getAsString() : "?";
					boolean online = member.has("online") && member.get("online").getAsBoolean();
					String status = invited ? "Invited" : !online ? "Offline" : activity(member);
					inParty.add(new Person(uuid, uuid.equals(me) ? "You" : name, status, invited ? 0 : online ? 0xFF43D17A : 0xFF7A7A80,
							null, FriendsScreen::openParty, null));
				}
			}
		}
		List<Person> others = new ArrayList<>();
		for (JsonObject invite : SocialClient.partyInvites()) {
			String partyId = invite.has("party") ? invite.get("party").getAsString() : "";
			String from = invite.has("fromName") ? invite.get("fromName").getAsString() : "?";
			others.add(new Person(invite.has("from") ? invite.get("from").getAsString() : "", from, "Invited you to a party", 0xFFF2C14E, "Join",
					FriendsScreen::openParty, () -> note(SocialClient.partyRespond(partyId, true), "You joined " + from + "'s party")));
		}
		boolean canInvite = party == null || SocialClient.isPartyLeader();
		int onlineFriends = 0;
		for (SocialClient.Friend friend : SocialClient.friends()) {
			if (!friend.online || taken.contains(friend.uuid)) {
				continue;
			}
			onlineFriends++;
			String uuid = friend.uuid;
			String name = friend.username;
			Runnable invite = !canInvite ? null : () -> note(SocialClient.party() != null ? SocialClient.partyInvite(uuid)
					: SocialClient.partyCreate().thenCompose(error -> error != null ? java.util.concurrent.CompletableFuture.completedFuture(error)
							: SocialClient.partyInvite(uuid)), "Invited " + name + " to your party");
			others.add(new Person(uuid, name, net.veloclient.velo.client.social.FriendStatus.describe(friend),
					net.veloclient.velo.client.social.FriendStatus.dotColor(friend), invite == null ? null : "Invite", () -> FriendsScreen.openChat(uuid), invite));
		}
		if (inParty.isEmpty() && others.isEmpty()) {
			hidePeople(0);
			return y - 8;
		}
		// what fits: a heading per section (16) and rows of 24, at least one row
		int rowH = 24;
		int room = maxBottom - y - 8;
		int partyHead = inParty.isEmpty() ? 0 : 16;
		int othersHead = others.isEmpty() ? 0 : 16;
		int rows = Math.max(0, (room - partyHead - othersHead - (inParty.isEmpty() || others.isEmpty() ? 0 : 6)) / rowH);
		if (rows < 2 && !inParty.isEmpty() && !others.isEmpty()) {
			// room for one section only: the party
			others.clear();
			othersHead = 0;
			rows = Math.max(0, (room - partyHead) / rowH);
		}
		rows = Math.min(rows, PEOPLE_MAX);
		if (rows < 1) {
			hidePeople(0);
			return y - 8;
		}
		int partyShown = Math.min(inParty.size(), others.isEmpty() ? rows : Math.max(1, Math.min(inParty.size(), rows - 1)));
		int othersShown = Math.min(others.size(), rows - partyShown);
		if (othersShown == 0) {
			othersHead = 0;
		}
		int h = 6 + partyHead + partyShown * rowH + (partyShown > 0 && othersShown > 0 ? 6 : 0) + othersHead + othersShown * rowH + 4;
		MenuKit.panel(context, x, y, w, h, 9);
		int ry = y + 6;
		int slot = 0;
		if (partyShown > 0) {
			ry = sectionHead(context, renderer, x, ry, w, "Party", party == null ? 0 : party.getAsJsonArray("members").size());
			for (int i = 0; i < partyShown; i++) {
				personRow(context, renderer, inParty.get(i), slot++, x, ry, w, rowH, mouseX, mouseY);
				ry += rowH;
			}
			if (othersShown > 0) {
				MenuKit.hairline(context, x + 8, ry + 2, w - 16);
				ry += 6;
			}
		}
		if (othersShown > 0) {
			ry = sectionHead(context, renderer, x, ry, w, onlineFriends > 0 ? "Friends online" : "Invites", onlineFriends > 0 ? onlineFriends : others.size());
			for (int i = 0; i < othersShown; i++) {
				personRow(context, renderer, others.get(i), slot++, x, ry, w, rowH, mouseX, mouseY);
				ry += rowH;
			}
		}
		hidePeople(slot);
		return y + h;
	}

	private static int sectionHead(DrawContext context, TextRenderer renderer, int x, int y, int w, String title, int count) {
		Text head = MenuKit.uiBold(title);
		MenuKit.text(context, renderer, head, x + 10, y + 3, MenuKit.TEXT);
		if (count > 0) {
			MenuKit.text(context, renderer, MenuKit.ui(String.valueOf(count)), x + 16 + MenuKit.width(renderer, head), y + 3, MenuKit.TEXT_3);
		}
		boolean recent = peopleNote != null && System.currentTimeMillis() - peopleNoteAt < 3000;
		if (recent && title.equals("Friends online")) {
			Text note = MenuKit.fit(renderer, MenuKit.ui(peopleNote), w - 30 - MenuKit.width(renderer, head));
			MenuKit.text(context, renderer, note, x + w - 10 - MenuKit.width(renderer, note), y + 3, MenuKit.GREEN);
		}
		return y + 16;
	}

	private static void personRow(DrawContext context, TextRenderer renderer, Person p, int slot, int x, int y, int w, int h, int mouseX, int mouseY) {
		HotspotButton row = peopleRows.get(slot);
		HotspotButton pill = peoplePills.get(slot);
		rowActions.add(p.open());
		pillActions.add(p.act());
		row.place(x + 4, y, w - 8, h, true);
		boolean over = hovered(mouseX, mouseY, row);
		float hover = MenuKit.hover(row, over);
		if (hover > 0.01f) {
			VeloDraw.fillRounded(context, x + 4, y, w - 8, h, 6, (Math.round(0x14 * hover) << 24) | 0xFFFFFF);
		}
		PlayerHeads.draw(context, p.uuid(), p.name(), x + 9, y + 4, 16);
		net.veloclient.velo.client.social.VoiceRing.draw(context, p.uuid(), x + 9, y + 4, 16);
		if (p.dot() != 0) {
			VeloDraw.fillCircle(context, x + 24, y + 19, 3f, 0xFF101014);
			VeloDraw.fillCircle(context, x + 24, y + 19, 2f, p.dot());
		}
		int textX = x + 31;
		// the action pill, as wide as its word, while the row is pointed at (always for an invite to you)
		int right = x + w - 9;
		boolean pillShown = p.pill() != null && (over || hovered(mouseX, mouseY, pill) || "Join".equals(p.pill()));
		if (pillShown) {
			Text word = MenuKit.uiBold(p.pill());
			int pw = MenuKit.width(renderer, word) + 14;
			int px = right - pw;
			int py = y + (h - 14) / 2;
			pill.place(px, py, pw, 14, true);
			float ph = MenuKit.hover(pill, hovered(mouseX, mouseY, pill));
			int accent = MenuKit.accent();
			VeloDraw.fillRounded(context, px, py, pw, 14, 7, VeloAnim.lerpArgb(accent, VeloAnim.lerpArgb(accent, 0xFFFFFFFF, 0.15f), ph));
			MenuKit.text(context, renderer, word, px + 7, py + 3, MenuKit.onAccent() | 0xFF000000);
			right = px - 6;
		} else {
			pill.place(0, 0, 0, 0, false);
		}
		int maxW = right - textX;
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(p.name()), maxW), textX, y + 3, MenuKit.TEXT);
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(p.status()), maxW), textX, y + 13, MenuKit.TEXT_2);
	}

	/** What a party member is doing, in words (like the launcher's party page). */
	private static String activity(JsonObject member) {
		String kind = member.has("activity") && member.get("activity").isJsonPrimitive() ? member.get("activity").getAsString() : null;
		String detail = member.has("detail") && member.get("detail").isJsonPrimitive() ? member.get("detail").getAsString() : null;
		if (kind == null) {
			return "Online";
		}
		return switch (kind) {
			case "launcher" -> "In the launcher";
			case "menu" -> "In the menus";
			case "server" -> detail == null || detail.isBlank() ? "Playing online" : "Playing on " + detail;
			case "singleplayer" -> "In singleplayer";
			default -> detail == null || detail.isBlank() ? "Online" : detail;
		};
	}

	private static void note(java.util.concurrent.CompletableFuture<String> future, String success) {
		future.thenAccept(error -> {
			peopleNote = error == null ? success : error;
			peopleNoteAt = System.currentTimeMillis();
		});
	}

	private static void saveClip() {
		ClipRecorder.save("manual", null, 30, path -> {
			clipSavedAt = System.currentTimeMillis();
			clipMessage = path == null ? "Nothing to save yet" : "Clip saved";
		});
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}
}

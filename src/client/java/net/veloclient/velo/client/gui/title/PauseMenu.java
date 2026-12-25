package net.veloclient.velo.client.gui.title;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.clips.ClipRecorder;
import net.veloclient.velo.client.gui.BugReportScreen;
import net.veloclient.velo.client.gui.FriendsScreen;
import net.veloclient.velo.client.gui.ModMenuScreen;
import net.veloclient.velo.client.gui.store.StoreScreen;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.network.SocialClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The pause menu over the game: a smoked side panel with where you are (big) and for how long, "Back to Game", the menu
 * as quiet rows with one accent highlight that flows to the pointer, and leaving at the bottom. The free side shows you,
 * large, with your name and the Locker and Store under your feet; everything secondary is one capsule of icons below.
 *
 * <p>Other mods: as on the title screen, real buttons stay real widgets, only moved and painted. Buttons a mod puts into
 * vanilla's centre column become rows of the list; icon-like ones join the icon row; anything a mod places elsewhere is
 * left exactly where it is. With Essential installed its own buttons stand at the right edge.
 */
public final class PauseMenu {

	/**
	 * A recorder's live status for the pause menu ("REC 1:23", "Paused 0:40") - set by Velo Rewind; null shows nothing.
	 */
	public static volatile java.util.function.Supplier<String> recordingStatus = () -> null;

	// This frame's recording buttons (a recorder mod's or Velo Rewind's), part of the icon row.
	private static final List<ClickableWidget> recordWidgets = new ArrayList<>();
	private static final List<String> recordIcons = new ArrayList<>();

	public interface Env {
		List<ClickableWidget> buttons();

		/** The vanilla key of a pause-menu button (incl. the LAN fallback), or null. */
		String keyOf(ClickableWidget widget);

		void undraw(ClickableWidget widget);

		ClickableWidget ukulib();
	}

	private static final List<String> MAIN = List.of("gui.advancements", "gui.stats", "menu.options");
	private static final int PANEL = 0x0B0C10;
	private static final List<String> SERVER = List.of("menu.custom_options", "menu.server_links", "menu.quick_actions", "menu.shareToLan");
	private static final Map<String, String> ICONS = Map.of(
			"gui.advancements", "trophy", "gui.stats", "stats", "menu.options", "sliders",
			"menu.custom_options", "flag", "menu.server_links", "link", "menu.quick_actions", "bolt", "menu.shareToLan", "globe");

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
	private static HotspotButton locker;
	private static HotspotButton friends;
	private static HotspotButton invite;
	private static HotspotButton bug;
	private static HotspotButton clip;
	private static HotspotButton mods;
	/**
	 * With Essential: stand-ins for vanilla's pause buttons (and ukulib's). Essential hangs its character left of
	 * "Back to Game" and its panel right of the button column, so the real buttons stay - invisible - in a narrow column
	 * in the free space right of our menu, and these take the clicks in our menu.
	 */
	private static final Map<String, HotspotButton> PROXIES = new java.util.HashMap<>();
	private static final String UKULIB = "$ukulib";
	private static long clipSavedAt;
	private static String clipMessage;

	private record Row(ClickableWidget widget, String label, String icon, String key) {
	}

	private PauseMenu() {
	}

	private static long openedAt;

	public static List<ClickableWidget> createHotspots(Screen screen) {
		openedAt = System.nanoTime();
		MinecraftClient client = MinecraftClient.getInstance();
		veloMenu = new HotspotButton(Text.literal("Velo menu"), () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen()));
		store = new HotspotButton(Text.literal("Store"), () -> client.setScreen(new StoreScreen(screen)));
		locker = new HotspotButton(Text.literal("Locker"), () -> client.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(screen, 1)));
		friends = new HotspotButton(Text.literal("Friends"), () -> client.setScreen(new FriendsScreen(screen)));
		bug = new HotspotButton(Text.literal("Report a bug"), () -> client.setScreen(new BugReportScreen(screen)));
		invite = new HotspotButton(Text.literal("Invite friends"), () -> client.setScreen(new net.veloclient.velo.client.gui.WorldHostScreen(screen)));
		clip = new HotspotButton(Text.literal("Save clip"), PauseMenu::saveClip);
		mods = new HotspotButton(Text.literal("Mods & Packs"),
				() -> client.setScreen(net.veloclient.velo.client.gui.window.PageTabs.modsPage(screen)));
		List<ClickableWidget> all = new ArrayList<>(List.of(veloMenu, store, friends, bug, clip, invite, mods, locker));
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

	/** PauseBlurPaceMixin, before the background: the game is blurred behind the menu like behind any screen. */
	public static boolean skipBlur() {
		return false;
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
		if (!menuWasShown) {
			return;
		}
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 320_000_000f);
		float eased = 1f - (float) Math.pow(1f - open, 3);
		// Customize: how dark (100 = Velo's default, up to twice as dark), the tint, and the side the menu is on
		ScreenLook.Pause look = ScreenLook.pause();
		float k = look.dim / 100f;
		// one flat dim over the whole game (no gradient): the glass rows carry their own contrast
		int dim = Math.min(255, Math.round(0x72 * eased * k));
		context.fill(0, 0, width, height, (dim << 24) | (look.tint & 0xFFFFFF));
	}

	/** Word colour of the menu rows (Customize), set per frame. */
	private static int navColor = 0xFFE4E4E8;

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
		if (!menuShown) {
			// F3+Esc pauses without a menu: nothing of ours either.
			for (HotspotButton hotspot : List.of(veloMenu, store, friends, bug, clip, invite, mods, locker)) {
				hotspot.place(0, 0, 0, 0, false);
			}
			return;
		}
		// Opening: the dim fades in, the menu slides in from the side.
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 320_000_000f);
		float eased = 1f - (float) Math.pow(1f - open, 3);

		boolean compact = height < 300;
		int margin = clamp(Math.round(width * 0.05f), 12, 48);
				int panelW = clamp(Math.round(width * 0.34f), 170, 250);
		int inset = clamp(Math.round(width * 0.028f), 9, 26);
		int colW = panelW - 2 * inset;

		// ---- Sort the buttons ----
		java.util.Map<String, ClickableWidget> byKey = new java.util.HashMap<>();
		List<Row> modRows = new ArrayList<>();
		// our own Mods & Packs, always there (with or without Mod Menu)
		Row modsRow = new Row(mods, "Mods & Packs", "mods", null);
		recordWidgets.clear();
		recordIcons.clear();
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
				env.undraw(widget);   // Mod Menu's own list: ours replaces it
				widget.setX(-10000);
				continue;
			}
			String iconKey = TitleScreenTheme.matchExtraIcon(TitleScreenTheme.ESCAPE_EXTRA_ICONS, label);
			String recording = TitleScreenTheme.matchExtraIcon(TitleScreenTheme.RECORDING_SIDE_ICONS, label);
			// Vanilla's own extras (Report Bugs, Feedback...) always belong to the menu, wherever vanilla put them.
			boolean vanilla = widget.getClass().getName().startsWith("net.minecraft.");
			boolean meantForMenu = vanilla || Math.abs(first[0] + first[2] / 2 - width / 2) <= 110 || first[0] < panelW + 10;
			if (vanilla && iconKey == null && recording == null) {
				iconKey = "bug";
				if (!label.toLowerCase(java.util.Locale.ROOT).contains("bug")) {
					iconKey = "extensions";
				}
			}
			if (vanilla && iconKey != null && iconKey.startsWith("bug") && label.toLowerCase(java.util.Locale.ROOT).contains("bug")) {
				// vanilla's "Report Bugs" next to our "Report a bug" reads as the same button twice
				env.undraw(widget);
				widget.setX(-10000);
				continue;
			}
			if (recording != null) {
				// Start / pause / stop of a recorder: in the icon row.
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
		int colX = rightSide ? width - panelW + inset : inset;
		navColor = look.color >= 0 ? 0xFF000000 | look.color : 0xFFE4E4E8;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate((rightSide ? 30f : -30f) * (1f - eased), 0f);
		ClickableWidget back = byKey.get("menu.returnToGame");
		ClickableWidget leave = byKey.containsKey("menu.disconnect") ? byKey.get("menu.disconnect") : byKey.get("menu.returnToMenu");
		List<Row> rows = new ArrayList<>();
		rows.add(new Row(veloMenu, "Velo menu", "grid", MenuInfo.menuKey()));
		if (byKey.containsKey("menu.options")) {
			rows.add(new Row(byKey.get("menu.options"), label(byKey.get("menu.options")), "sliders", null));
		}
		if (modsRow != null) {
			rows.add(modsRow);
		}
		int online = 0;
		for (SocialClient.Friend friend : SocialClient.friends()) {
			online += friend.online ? 1 : 0;
		}
		int invites = SocialClient.partyInvites().size();
		rows.add(new Row(friends, "Friends", "friends", invites > 0 ? "Party invite" : online > 0 ? online + " online" : null));
		// Your own world: bring friends into it.
		if (net.veloclient.velo.client.hosting.WorldHosting.canHost()) {
			rows.add(new Row(invite, "Invite friends", "globe", null));
		} else {
			invite.place(0, 0, 0, 0, false);
		}
		for (String key : SERVER) {
			if (byKey.containsKey(key)) {
				rows.add(new Row(byKey.get(key), label(byKey.get(key)), ICONS.get(key), null));
			}
		}
		rows.addAll(modRows);

		List<Row> small = new ArrayList<>();
		for (String key : List.of("gui.advancements", "gui.stats")) {
			if (byKey.containsKey(key)) {
				small.add(new Row(byKey.get(key), label(byKey.get(key)), ICONS.get(key), null));
			}
		}
		small.add(new Row(store, "Store", "store", null));
		small.add(new Row(bug, "Report a bug", "bug", null));
		if (ClipRecorder.active()) {
			boolean saved = System.currentTimeMillis() - clipSavedAt < 3000 && clipMessage != null;
			small.add(new Row(clip, saved ? clipMessage : "Save last " + Math.round(Math.min(30, ClipRecorder.bufferedSeconds())) + " s as clip", "clips", null));
		} else {
			clip.place(0, 0, 0, 0, false);
		}
		for (int i = 0; i < recordWidgets.size(); i++) {
			ClickableWidget widget = recordWidgets.get(i);
			small.add(new Row(widget, MenuKit.plainLabel(widget.getMessage().getString(), "Recording"), recordIcons.get(i), null));
		}
		for (int i = 0; i < iconWidgets.size(); i++) {
			ClickableWidget widget = iconWidgets.get(i);
			ClickableWidget real = widget instanceof HotspotButton hotspot && hotspot.forward() != null ? hotspot.forward() : widget;
			small.add(new Row(widget, MenuKit.plainLabel(real.getMessage().getString(), "More"), iconKeys.get(i), null));
		}

		// ---- The side panel: smoked glass from top to bottom, fading into the game ----
		int fade = Math.min(70, panelW / 3);
		int solid = Math.round(0xC6 * eased) << 24 | PANEL;
		int thin = Math.round(0x8C * eased) << 24 | PANEL;
		if (rightSide) {
			MenuKit.hGradient(context, width - panelW - fade, 0, fade, height, PANEL, thin);
			MenuKit.hGradient(context, width - panelW, 0, panelW, height, thin, solid);
		} else {
			MenuKit.hGradient(context, 0, 0, panelW, height, solid, thin);
			MenuKit.hGradient(context, panelW, 0, fade, height, thin, PANEL);
		}

		boolean showPlayer = !essentialMode && !compact && width - panelW >= 190;
		if (!showPlayer) {
			rows.add(Math.min(2, rows.size()), new Row(locker, "Locker", "skins", null));
		}

		// Where you are, big, and how long you have been there
		int top = clamp(Math.round(height * 0.085f), 8, 42);
		boolean single = MenuInfo.singleplayer();
		String place = single ? MenuInfo.worldName() : MenuInfo.serverName();
		if (place == null) {
			place = "Paused";
		}
		int headerH = compact ? 24 : 40;
		if (!compact && TitleKit.headingWidth(place) <= colW) {
			TitleKit.heading(context, place, colX, top + 9, 0xFFFFFFFF);
		} else {
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(place), colW), colX, top + 2, 0xFFFFFFFF);
		}
		int subY = top + (compact ? 13 : 23);
		VeloDraw.fillRounded(context, colX, subY + 2, 4, 4, 2f, 0xFF000000 | TitleKit.accent() & 0xFFFFFF);
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(subline(single)), colW - 9), colX + 9, subY, MenuKit.TEXT_2);

		// Resume, the menu as quiet rows, leaving at the very bottom
		int backH = compact ? 20 : 28;
		int leaveH = compact ? 17 : 22;
		int leaveY = height - Math.max(5, top - 6) - leaveH;
		List<Line> lines = new ArrayList<>();
		int y = top + headerH;
		if (back != null) {
			lines.add(new Line(new Row(back, "Back to Game", "play", null), colX, y, colW, backH, Kind.BACK));
			y += backH + (compact ? 4 : 8);
		}
		int step = Math.max(12, Math.min(25, (leaveY - 6 - y) / Math.max(1, rows.size())));
		for (Row row : rows) {
			lines.add(new Line(row, colX, y, colW, step - (step > 18 ? 2 : 1), Kind.ROW));
			y += step;
		}
		if (leave != null) {
			context.fill(colX + 2, leaveY - 5, colX + colW - 2, leaveY - 4, TitleKit.GLASS_EDGE);
			lines.add(new Line(new Row(leave, label(leave), "logout", null), colX, leaveY, colW, leaveH, Kind.LEAVE));
		}

		// you, large, with everything you wear, on the free side
		int free = width - panelW;
		int playerX = rightSide ? free / 2 : panelW + free / 2;
		if (showPlayer) {
			int box = Math.min(free - 10, Math.round(height * 0.78f));
			int cy = Math.round(height * 0.43f) + Math.round(18 * (1 - eased));
			net.veloclient.velo.client.gui.widget.EntityPreviewWidget.drawPreviewDoll(context, playerX - box / 2,
					cy - box / 2, box, box, false);
			// name under the feet, and the two places your look comes from
			Text name = MenuKit.fit(renderer, MenuKit.uiBold(MinecraftClient.getInstance().player == null ? "" : MinecraftClient.getInstance().player.getName().getString()), 140);
			int nw = MenuKit.width(renderer, name) + 16;
			int ny = cy + Math.round(box * 0.36f) + 7 + Math.round(14 * (1 - eased));
			TitleKit.sheet(context, playerX - nw / 2, ny, nw, 15, 7.5f, 0xA0000000 | TitleKit.GLASS);
			MenuKit.text(context, renderer, name, playerX - nw / 2 + 8, ny + 4, 0xFFFFFFFF);
			int chipW = Math.min(78, (free - 16) / 2);
			int chipY = ny + 20;
			place(locker, playerX - chipW - 3, chipY, chipW, 20);
			place(store, playerX + 3, chipY, chipW, 20);
			TitleKit.button(context, locker, "Locker", "skins", false, false, mouseX, mouseY, false);
			TitleKit.button(context, store, "Store", "store", false, false, mouseX, mouseY, false);
		} else if (!rows.stream().anyMatch(r -> r.widget() == locker)) {
			locker.place(0, 0, 0, 0, false);
		}
		drawList(context, renderer, lines, mouseX, mouseY);
		last = new Shown(System.nanoTime(), rightSide, panelW, colX, top, place, subline(single), compact, lines, showPlayer,
				playerX, navColor);
		if (showPlayer) {
			small.removeIf(r -> r.widget() == store);
		}

		// Everything secondary: one capsule of icons at the foot of the free side.
		int iconSize = compact ? 15 : 18;
		int rowW = small.size() * (iconSize + 2) - 2;
		int ix = showPlayer ? playerX - rowW / 2 : rightSide ? margin : width - 10 - rowW;
		// above vanilla's "Saving world" mark in the corner
		int iy = height - iconSize - clamp(Math.round(height * 0.05f), 10, 24) + Math.round(30 * (1 - eased));
		if (essentialMode) {
			ix = rightSide ? width - margin - rowW : panelW + 8;
		} else if (!showPlayer && !rightSide) {
			ix = Math.max(panelW + 8, ix);
		}
		if (!small.isEmpty()) {
			TitleKit.sheet(context, ix - 4, iy - 4, rowW + 8, iconSize + 8, (iconSize + 8) / 2f, 0x99000000 | TitleKit.GLASS);
		}
		String named = null;
		int namedX = 0;
		for (Row row : small) {
			ClickableWidget widget = row.widget();
			if (!(widget instanceof HotspotButton)) {
				env.undraw(widget);
			}
			place(widget, ix, iy, iconSize, iconSize);
			boolean over = hovered(mouseX, mouseY, widget);
			float hover = MenuKit.hover(widget, widget.active && over);
			if (hover > 0.01f) {
				VeloDraw.fillRounded(context, ix, iy, iconSize, iconSize, iconSize / 2f, Math.round(0xE6 * hover) << 24 | TitleKit.RED_GLOW);
			}
			boolean stop = row.icon().equals("record_stop") || row.icon().equals("record_cancel");
			int color = !widget.active ? 0xFF66666E : stop ? 0xFFFF7A7E : VeloAnim.lerpArgb(0xFFD6D4CF, 0xFFFFFFFF, hover);
			MenuKit.icon(context, row.icon(), ix + (iconSize - 10) / 2, iy + (iconSize - 10) / 2, 10, color);
			if (over) {
				named = row.label();
				namedX = ix + iconSize / 2;
			}
			ix += iconSize + 2;
		}
		if (named == null) {
			// nothing hovered: a recorder's status, or that the clip was just saved
			String status = recordingStatus.get();
			named = status != null && !status.isEmpty() ? status
					: System.currentTimeMillis() - clipSavedAt < 3000 ? clipMessage : null;
			namedX = ix - 2 - rowW / 2;
		}
		if (named != null) {
			Text word = MenuKit.ui(named);
			int w = MenuKit.width(renderer, word);
			MenuKit.text(context, renderer, word, clamp(namedX - w / 2, 4, width - 4 - w), iy - 15, MenuKit.TEXT);
		}
		// Vanilla's other leftovers (the other leave button when both exist) go under Disconnect's spot.
		for (String key : List.of("menu.returnToMenu", "menu.disconnect")) {
			ClickableWidget widget = byKey.get(key);
			if (widget != null && widget != leave) {
				widget.setX(-10000);
			}
		}

		context.getMatrices().popMatrix();

		if (essentialMode) {
			// everything of Essential's in one place: its side menu at the right edge, no character over the game
			anchorForEssential(anchors, EssentialAnchors.atRight(width));
		}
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
			Map.entry("gui.stats", "Statistics"), Map.entry("menu.options", "Options"),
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

	private enum Kind { BACK, ROW, LEAVE }

	/** A button of the menu where it stands this frame. */
	private record Line(Row row, int x, int y, int w, int h, Kind kind) {
	}

	private static String subline(boolean single) {
		int ping = MenuInfo.ping();
		String where = single ? "Singleplayer" : ping < 0 ? "Multiplayer" : ping + " ms";
		long since = LastServer.sessionStart();
		if (since <= 0) {
			return where;
		}
		long minutes = Math.max(0, (System.currentTimeMillis() - since) / 60_000);
		return where + "  ·  " + (minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min");
	}

	// the highlight's edges: the one ahead runs, the one behind catches up
	private static float pillTop, pillBottom;
	private static long pillAt;
	private static int heldLine;

	/** Words on the panel; the accent highlight flows to the one under the pointer and rests on Back to Game. */
	private static void drawList(DrawContext context, TextRenderer renderer, List<Line> lines, int mouseX, int mouseY) {
		if (lines.isEmpty()) {
			return;
		}
		Line first = lines.get(0), last = lines.get(lines.size() - 1);
		boolean among = mouseX >= first.x() && mouseX < first.x() + first.w() && mouseY >= first.y() && mouseY < last.y() + last.h();
		int active = among && heldLine < lines.size() ? heldLine : 0;
		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			if (MenuKit.inside(mouseX, mouseY, line.x(), line.y(), line.w(), line.h()) && line.row().widget().active) {
				active = i;
			}
		}
		heldLine = active;
		Line on = lines.get(active);
		long now = System.nanoTime();
		float dt = Math.min(0.05f, (now - pillAt) / 1e9f);
		if (now - pillAt > 250_000_000L) {
			pillTop = on.y();
			pillBottom = on.y() + on.h();
		}
		pillAt = now;
		float fast = 1 - (float) Math.exp(-dt * 30), slow = 1 - (float) Math.exp(-dt * 18);
		pillTop += (on.y() - pillTop) * (on.y() < pillTop ? fast : slow);
		pillBottom += (on.y() + on.h() - pillBottom) * (on.y() + on.h() > pillBottom ? fast : slow);

		// each one arrives a moment after the one before
		float since = (now - openedAt) / 1e9f;
		int[] slide = new int[lines.size()];
		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			float t = Math.max(0, Math.min(1, (since - i * 0.022f) / 0.26f));
			slide[i] = Math.round((float) Math.pow(1 - t, 3) * -16);
			place(line.row().widget(), line.x(), line.y(), line.w(), line.h());
		}
		// Back to Game keeps its shape while the highlight is away
		TitleKit.sheet(context, first.x() + slide[0], first.y(), first.w(), first.h(), 7f, 0x24FFFFFF);
		boolean pointed = hovered(mouseX, mouseY, on.row().widget());
		int accent = TitleKit.accent() & 0xFFFFFF;
		int py = Math.round(pillTop), ph = Math.round(pillBottom - pillTop);
		TitleKit.sheet(context, on.x() + slide[active], py, on.w(), ph, 7f, (pointed ? 0xF0000000 : 0xD6000000) | accent);

		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			Row row = line.row();
			ClickableWidget widget = row.widget();
			float grow = MenuKit.hover(widget, widget.active && i == active && hovered(mouseX, mouseY, widget));
			int x = line.x() + slide[i], y = line.y(), w = line.w(), h = line.h();
			boolean underPill = y + h / 2 >= py && y + h / 2 <= py + ph;
			int color = !widget.active ? 0xFF6E6E78 : underPill ? TitleKit.ink(TitleKit.accent())
					: line.kind() == Kind.LEAVE ? 0xFFFF9AA2 : navColor;
			String icon = row.icon() == null || row.icon().isEmpty() ? "menu" : row.icon();
			Text hint = row.key() == null ? null : MenuKit.small(row.key());
			int hintW = hint == null ? 0 : MenuKit.width(renderer, hint) + 8;
			String words = row.label().replace("...", "");
			Text word = MenuKit.fit(renderer, line.kind() == Kind.BACK ? MenuKit.uiBold(words) : MenuKit.ui(words), w - 30 - hintW);
			int shift = Math.round(2 * grow);
			MenuKit.icon(context, icon, x + 8 + shift, y + (h - 10) / 2, 10, color);
			MenuKit.text(context, renderer, word, x + 25 + shift, y + (h - 7) / 2, color);
			if (hint != null) {
				MenuKit.text(context, renderer, hint, x + w - hintW, y + (h - 7) / 2, underPill ? color : MenuKit.TEXT_2);
			}
		}
	}

	/** The menu as it was last drawn, to take it off the screen again. */
	private record Shown(long at, boolean rightSide, int panelW, int colX, int top, String place, String subline, boolean compact,
			List<Line> lines, boolean player, int playerX, int color) {
	}

	private static Shown last;
	private static final long LEAVE_NS = 220_000_000L;

	/**
	 * HUD, every pass: after "Back to Game" (or Esc) the game is yours at once, and the menu slides off over it - the
	 * panel to its side, you down out of the picture, the dim fading.
	 */
	public static void renderLeaving(DrawContext context, int width, int height) {
		Shown shown = last;
		if (shown == null) {
			return;
		}
		float t = (System.nanoTime() - shown.at()) / (float) LEAVE_NS;
		if (t >= 1 || MinecraftClient.getInstance().player == null) {
			last = null;
			return;
		}
		if (net.veloclient.velo.client.util.ClientCompat.currentScreen() != null) {
			return;
		}
		float out = t * t;
		float left = 1 - out;
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		ScreenLook.Pause look = ScreenLook.pause();
		int dim = Math.min(255, Math.round(0x72 * left * look.dim / 100f));
		context.fill(0, 0, width, height, dim << 24 | look.tint & 0xFFFFFF);
		if (shown.player()) {
			int box = Math.min(width - shown.panelW() - 10, Math.round(height * 0.78f));
			int cy = Math.round(height * 0.43f) + Math.round(out * height);
			net.veloclient.velo.client.gui.widget.EntityPreviewWidget.drawPreviewDoll(context, shown.playerX() - box / 2,
					cy - box / 2, box, box, false);
		}
		context.getMatrices().pushMatrix();
		float aside = (shown.panelW() + 70) * out * (shown.rightSide() ? 1 : -1);
		context.getMatrices().translate(aside, 0f);
		int fade = Math.min(70, shown.panelW() / 3);
		int solid = Math.round(0xC6 * left) << 24 | PANEL;
		int thin = Math.round(0x8C * left) << 24 | PANEL;
		if (shown.rightSide()) {
			MenuKit.hGradient(context, width - shown.panelW() - fade, 0, fade, height, PANEL, thin);
			MenuKit.hGradient(context, width - shown.panelW(), 0, shown.panelW(), height, thin, solid);
		} else {
			MenuKit.hGradient(context, 0, 0, shown.panelW(), height, solid, thin);
			MenuKit.hGradient(context, shown.panelW(), 0, fade, height, thin, PANEL);
		}
		int colW = shown.lines().isEmpty() ? shown.panelW() : shown.lines().get(0).w();
		if (!shown.compact() && TitleKit.headingWidth(shown.place()) <= colW) {
			TitleKit.heading(context, shown.place(), shown.colX(), shown.top() + 9, 0xFFFFFFFF);
		} else {
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(shown.place()), colW), shown.colX(), shown.top() + 2,
					0xFFFFFFFF);
		}
		int subY = shown.top() + (shown.compact() ? 13 : 23);
		MenuKit.text(context, renderer, MenuKit.ui(shown.subline()), shown.colX() + 9, subY, MenuKit.TEXT_2);
		for (Line line : shown.lines()) {
			int color = line.kind() == Kind.LEAVE ? 0xFFFF9AA2 : shown.color();
			if (line.kind() == Kind.BACK) {
				TitleKit.sheet(context, line.x(), line.y(), line.w(), line.h(), 7f, 0xD6000000 | TitleKit.accent() & 0xFFFFFF);
				color = TitleKit.ink(TitleKit.accent());
			}
			String words = line.row().label().replace("...", "");
			Text word = MenuKit.fit(renderer, line.kind() == Kind.BACK ? MenuKit.uiBold(words) : MenuKit.ui(words), line.w() - 30);
			String icon = line.row().icon() == null || line.row().icon().isEmpty() ? "menu" : line.row().icon();
			MenuKit.icon(context, icon, line.x() + 8, line.y() + (line.h() - 10) / 2, 10, color);
			MenuKit.text(context, renderer, word, line.x() + 25, line.y() + (line.h() - 7) / 2, color);
		}
		context.getMatrices().popMatrix();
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

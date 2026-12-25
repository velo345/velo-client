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
 * The pause menu over the game, in the title screen's style: one flat dim over the game, where you are, a filled "Resume",
 * the menu as a column of flat glass rows with icons (Velo menu, Options, Friends, then whatever the server adds - custom
 * options, server links, quick actions, LAN - and buttons other mods put into the menu) and Disconnect in red. Everything
 * secondary is a row of icon tiles in the other bottom corner (Advancements, Statistics, Store, Report a bug, save a clip,
 * mod icons; the hovered one is named above). No blur: the game stays sharp.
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
		friends = new HotspotButton(Text.literal("Friends"), () -> client.setScreen(new FriendsScreen(screen)));
		bug = new HotspotButton(Text.literal("Report a bug"), () -> client.setScreen(new BugReportScreen(screen)));
		invite = new HotspotButton(Text.literal("Invite friends"), () -> client.setScreen(new net.veloclient.velo.client.gui.WorldHostScreen(screen)));
		clip = new HotspotButton(Text.literal("Save clip"), PauseMenu::saveClip);
		mods = new HotspotButton(Text.literal("Mods & Packs"),
				() -> client.setScreen(net.veloclient.velo.client.gui.window.PageTabs.modsPage(screen)));
		List<ClickableWidget> all = new ArrayList<>(List.of(veloMenu, store, friends, bug, clip, invite, mods));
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
			for (HotspotButton hotspot : List.of(veloMenu, store, friends, bug, clip, invite, mods)) {
				hotspot.place(0, 0, 0, 0, false);
			}
			return;
		}
		// Opening: the dim fades in, the menu slides in from the side.
		float open = Math.min(1f, (System.nanoTime() - openedAt) / 320_000_000f);
		float eased = 1f - (float) Math.pow(1f - open, 3);

		boolean compact = height < 300;
		int margin = clamp(Math.round(width * 0.05f), 12, 48);
		int top = clamp(Math.round(height * 0.07f), 8, 48);
		int colW = clamp(Math.round(width * 0.34f), 190, 250);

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
			boolean meantForMenu = vanilla || Math.abs(first[0] + first[2] / 2 - width / 2) <= 110 || first[0] < margin + colW + 10;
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
		int colX = rightSide ? width - margin - colW : margin;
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

		int lineH = 16;
		int backH = compact ? 24 : 36;
		int gap = compact ? 4 : 5;
		int leaveH = compact ? 18 : 24;
		int tileRows = (rows.size() + 1) / 2;
		int tileH = clamp((height - 2 * top - lineH - backH - leaveH - 3 * gap) / Math.max(1, tileRows) - gap, 16, 40);
		int total = lineH + backH + gap + tileRows * (tileH + gap) + gap + leaveH;
		int y = Math.max(4, (height - total) / 2);

		// one sheet of glass holds it all
		int pad = compact ? 5 : 9;
		TitleKit.sheet(context, colX - pad, y - pad, colW + 2 * pad, total + 2 * pad, 12, Math.round(0x80 * eased) << 24 | TitleKit.GLASS);

		// Where you are: the world, or the server and its ping
		boolean single = MenuInfo.singleplayer();
		String place = single ? MenuInfo.worldName() : MenuInfo.serverName();
		int ping = MenuInfo.ping();
		String line = (place == null ? "Paused" : place) + "  ·  " + (single ? "Singleplayer" : ping < 0 ? "Multiplayer" : ping + " ms");
		Text where = MenuKit.fit(renderer, MenuKit.small(line.toUpperCase(java.util.Locale.ROOT)), colW);
		MenuKit.text(context, renderer, where, colX + 2, y + 2, MenuKit.TEXT_2);
		y += lineH;

		// Resume across, the menu as tiles two by two, leaving across
		List<Line> lines = new ArrayList<>();
		if (back != null) {
			lines.add(new Line(new Row(back, "Resume", "play", null), colX, y, colW, backH, false));
			y += backH + gap;
		}
		int tileW = (colW - gap) / 2;
		for (int i = 0; i < rows.size(); i++) {
			boolean alone = i == rows.size() - 1 && i % 2 == 0;
			lines.add(new Line(rows.get(i), colX + (i % 2) * (tileW + gap), y + (i / 2) * (tileH + gap), alone ? colW : tileW, tileH, false));
		}
		y += tileRows * (tileH + gap) + gap;
		if (leave != null) {
			lines.add(new Line(new Row(leave, label(leave), "logout", null), colX, Math.min(y, height - 4 - leaveH), colW, leaveH, true));
		}
		drawList(context, renderer, lines, mouseX, mouseY);

		// you, with everything you wear, on the free side
		int free = width - colW - 2 * margin;
		if (!essentialMode && !compact && free >= 160) {
			int boxW = Math.min(free - 20, 220);
			int boxH = Math.min(height - 70, Math.round(boxW * 1.5f));
			int center = rightSide ? margin + free / 2 : colX + colW + margin + (free - margin) / 2;
			net.veloclient.velo.client.gui.widget.EntityPreviewWidget.drawPreviewDoll(context, center - boxW / 2,
					(height - boxH) / 2 + Math.round(14 * (1 - eased)), boxW, boxH, false);
		}

		// Everything secondary: plain icons in the other bottom corner (with Essential, whose menu is there, under the list).
		int iconSize = compact ? 16 : 20;
		int rowW = small.size() * (iconSize + 3) - 3;
		int ix = essentialMode || rightSide ? margin : width - margin - rowW;
		// above vanilla's "Saving world" mark in the corner
		int iy = height - iconSize - clamp(Math.round(height * 0.07f), 20, 30);
		if (essentialMode && rightSide) {
			ix = width - margin - rowW;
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
			TitleKit.sheet(context, ix, iy, iconSize, iconSize, 6, VeloAnim.lerpArgb(0x8C000000 | TitleKit.GLASS, 0xE6000000 | TitleKit.RED_GLOW, hover));
			boolean stop = row.icon().equals("record_stop") || row.icon().equals("record_cancel");
			int color = !widget.active ? 0xFF66666E : stop ? 0xFFFF7A7E : VeloAnim.lerpArgb(0xFFD6D4CF, 0xFFFFFFFF, hover);
			MenuKit.icon(context, row.icon(), ix + (iconSize - 10) / 2, iy + (iconSize - 10) / 2, 10, color);
			if (over) {
				named = row.label();
				namedX = ix + iconSize / 2;
			}
			ix += iconSize + 3;
		}
		if (named == null) {
			// nothing hovered: a recorder's status, or that the clip was just saved
			String status = recordingStatus.get();
			named = status != null && !status.isEmpty() ? status
					: System.currentTimeMillis() - clipSavedAt < 3000 ? clipMessage : null;
			namedX = ix - 3 - rowW / 2;
		}
		if (named != null) {
			Text word = MenuKit.ui(named);
			int w = MenuKit.width(renderer, word);
			MenuKit.text(context, renderer, word, clamp(namedX - w / 2, 4, width - 4 - w), iy - 12, MenuKit.TEXT);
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

	/** A button of the menu where it stands this frame. */
	private record Line(Row row, int x, int y, int w, int h, boolean leave) {
	}

	// the highlight's edges: the one ahead runs, the one behind catches up
	private static float pillLeft, pillTop, pillRight, pillBottom;
	private static long pillAt;
	private static int heldLine;

	/** Glass tiles; the accent highlight flows to the one under the pointer and rests on Resume. */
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
			pillLeft = on.x();
			pillRight = on.x() + on.w();
			pillTop = on.y();
			pillBottom = on.y() + on.h();
		}
		pillAt = now;
		float fast = 1 - (float) Math.exp(-dt * 26), slow = 1 - (float) Math.exp(-dt * 15);
		pillLeft += (on.x() - pillLeft) * (on.x() < pillLeft ? fast : slow);
		pillRight += (on.x() + on.w() - pillRight) * (on.x() + on.w() > pillRight ? fast : slow);
		pillTop += (on.y() - pillTop) * (on.y() < pillTop ? fast : slow);
		pillBottom += (on.y() + on.h() - pillBottom) * (on.y() + on.h() > pillBottom ? fast : slow);

		// each one arrives a moment after the one before
		float since = (now - openedAt) / 1e9f;
		float[] lift = new float[lines.size()];
		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			float t = Math.max(0, Math.min(1, (since - i * 0.025f) / 0.28f));
			lift[i] = (float) Math.pow(1 - t, 3) * 12;
			place(line.row().widget(), line.x(), line.y(), line.w(), line.h());
			TitleKit.sheet(context, line.x(), line.y() + Math.round(lift[i]), line.w(), line.h(), 7f, 0xA0000000 | TitleKit.GLASS);
		}
		boolean pointed = hovered(mouseX, mouseY, on.row().widget());
		int accent = TitleKit.accent() & 0xFFFFFF;
		int px = Math.round(pillLeft), pw = Math.round(pillRight - pillLeft);
		int py = Math.round(pillTop + lift[active]), ph = Math.round(pillBottom - pillTop);
		TitleKit.sheet(context, px, py, pw, ph, 7f, (pointed ? 0xF0000000 : 0xD9000000) | accent);

		for (int i = 0; i < lines.size(); i++) {
			Line line = lines.get(i);
			Row row = line.row();
			ClickableWidget widget = row.widget();
			float grow = MenuKit.hover(widget, widget.active && i == active && hovered(mouseX, mouseY, widget));
			int x = line.x(), y = line.y() + Math.round(lift[i]), w = line.w(), h = line.h();
			boolean underPill = x + w / 2 >= px && x + w / 2 <= px + pw && y + h / 2 >= py && y + h / 2 <= py + ph;
			int color = !widget.active ? 0xFF6E6E78 : underPill ? TitleKit.ink(TitleKit.accent())
					: line.leave() ? 0xFFFFB0B6 : navColor;
			String icon = row.icon() == null || row.icon().isEmpty() ? "menu" : row.icon();
			Text hint = row.key() == null ? null : MenuKit.small(row.key());
			boolean tall = h >= 30 && i > 0 && !line.leave();
			Text word = MenuKit.fit(renderer, MenuKit.uiBold(row.label().replace("...", "")), w - (tall ? 16 : 30));
			if (tall) {
				MenuKit.icon(context, icon, x + 8, y + 7 - Math.round(2 * grow), 12, color);
				MenuKit.text(context, renderer, word, x + 8, y + h - 13, color);
				if (hint != null && MenuKit.width(renderer, hint) < w - 30) {
					MenuKit.text(context, renderer, hint, x + w - MenuKit.width(renderer, hint) - 7, y + 8, underPill ? color : MenuKit.TEXT_2);
				}
			} else {
				// across: icon and words together in the middle
				int group = 15 + MenuKit.width(renderer, word);
				int left = x + (w - group) / 2;
				MenuKit.icon(context, icon, left - Math.round(2 * grow), y + (h - 10) / 2, 10, color);
				MenuKit.text(context, renderer, word, left + 15, y + (h - 7) / 2, color);
			}
		}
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

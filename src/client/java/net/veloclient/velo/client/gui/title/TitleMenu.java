package net.veloclient.velo.client.gui.title;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.FriendsScreen;
import net.veloclient.velo.client.gui.PlayerHeads;
import net.veloclient.velo.client.gui.store.StoreScreen;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.serverpacks.ServerData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * The 0.9.7 title screen (left column over the panorama): Velo brand, a "Jump back in" card for your last server,
 * the menu as large Sora words that slide on hover, your profile and the small icon buttons at the bottom, and a
 * Store card bottom-right.
 *
 * <p>Other mods: every real button stays a real widget in the screen (mods anchor to vanilla's, see
 * TitleScreenMixin) - Velo only moves and paints them. Mod Menu's button always becomes a main "Mods" entry and
 * Replay Mod's / Flashback's viewer a "Replays" row (as icons nobody found them); other buttons a mod puts into
 * vanilla's centre column become extra rows under the menu, icon-only ones join the icon row. Essential's character
 * and side menu go right of the menu (see {@link EssentialAnchors}); the Store card hides when Essential is installed.
 *
 * <p>Partner servers live in Discover, not on the title screen - it was too busy.
 */
public final class TitleMenu {

	/** What the screen mixin provides (the parts that are named differently per Minecraft version). */
	public interface Env {
		/** Every button-type child of the screen, in child order. */
		List<ClickableWidget> buttons();

		/** The vanilla translation key a button's label comes from, or null. */
		String keyOf(ClickableWidget widget);

		/** Stops vanilla drawing {@code widget} itself (it stays clickable). */
		void undraw(ClickableWidget widget);

		/** ukulib's icon-only button, or null. */
		ClickableWidget ukulib();
	}

	private static final List<String> MAIN_KEYS = List.of("menu.singleplayer", "menu.multiplayer", "menu.online", "$store",
			"menu.options", "menu.quit");

	/** Where each widget was the first time we saw it - decides whether a mod meant it for the menu column. */
	private static final Map<ClickableWidget, int[]> FIRST_SEEN = new WeakHashMap<>();
	/** Widgets painted by us this screen: hidden while vanilla draws, visible (clickable) otherwise. */
	static final Set<ClickableWidget> RESTYLED = Collections.newSetFromMap(new WeakHashMap<>());

	/**
	 * Whether {@code widget} is a real button Velo paints itself here - MenuWidgetDrawMixin skips vanilla's drawing of it
	 * always, not only while vanilla renders the screen (anything drawing the widgets outside that made the vanilla
	 * buttons flash in the middle when hovering ours - bug report, 2026-11-06).
	 */
	public static boolean paintsItself(Object widget) {
		return widget instanceof ClickableWidget w && RESTYLED.contains(w);
	}

	/** While the Play Deck shows: where its account pill is ({x, y}) - the account list opens above it. */
	public static int[] deckAccountAnchor;
	static HotspotButton accountPill;
	static HotspotButton storeRow;
	static HotspotButton jumpCard;
	/** Easter egg: the logo, clicked 10 times, turns gold for the session. */
	static HotspotButton logoSpot;
	private static HotspotButton modsSpot;
	private static int logoClicks;
	static HotspotButton storeCard;
	static HotspotButton friends;
	/** Vanilla's clickable copyright line of this frame, or null. */
	static ClickableWidget copyright;
	/** "Discover": the partner servers. */
	static HotspotButton discoverRow;
	/**
	 * With Essential: stand-ins for the vanilla menu buttons (and ukulib's), because those real buttons stay put as
	 * invisible anchors - Essential lays out its character, wardrobe and side menu around vanilla's buttons, so they
	 * mark where that cluster should go (right of the menu) instead of being dragged into our column.
	 */
	private static final Map<String, HotspotButton> PROXIES = new java.util.HashMap<>();
	private static final String UKULIB = "$ukulib";

	record Row(ClickableWidget widget, Text label, String badge, boolean main, boolean primary, boolean quit) {
	}

	record Icon(ClickableWidget widget, String key) {
	}

	private TitleMenu() {
	}

	/** Velo's own clickable entries, created with the screen (the mixin adds them as children). */
	public static List<ClickableWidget> createHotspots(Screen screen) {
		try {
			return createHotspotsUnsafe(screen);
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			org.slf4j.LoggerFactory.getLogger("velo-client").error("Velo title menu couldn't be built - showing the plain menu for this session", e);
			return new ArrayList<>();
		}
	}

	private static List<ClickableWidget> createHotspotsUnsafe(Screen screen) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (animatedFor != screen) {
			animatedFor = screen;
			openedAt = System.nanoTime();
		}
		storeRow = new HotspotButton(Text.literal("Store"), () -> client.setScreen(new StoreScreen(screen)));
		jumpCard = new HotspotButton(Text.literal("Jump back in"), LastServer::join);
		storeCard = new HotspotButton(Text.literal("Store"), () -> {
			if (!net.veloclient.velo.client.emotes.EmoteCatalog.forSale().isEmpty()) {
				StoreScreen.showEmotes();
			}
			client.setScreen(new StoreScreen(screen));
		});
		friends = new HotspotButton(Text.literal("Friends"), () -> client.setScreen(new FriendsScreen(screen)));
		accountPill = new HotspotButton(Text.literal("Account"), () -> {
			if (net.veloclient.velo.devbuild.accounts.AccountSwitcher.toggle()) {
				return;
			}
			client.setScreen(new FriendsScreen(screen));   // no account switcher on this version: your friends
		});
		discoverRow = new HotspotButton(Text.literal("Discover"),
				() -> client.setScreen(net.veloclient.velo.client.gui.WorldHostScreen.discover(screen)));
		logoSpot = new HotspotButton(Text.literal("Velo"), TitleMenu::logoClicked);
		modsSpot = new HotspotButton(Text.literal("Mods & Packs"),
				() -> client.setScreen(net.veloclient.velo.client.gui.window.PageTabs.modsPage(screen)));
		List<ClickableWidget> out = new ArrayList<>(List.of(storeRow, jumpCard, storeCard, friends, discoverRow, accountPill, logoSpot, modsSpot));
		out.addAll(GlassTitle.createHotspots(screen));
		PROXIES.clear();
		for (String key : MAIN_KEYS) {
			if (!key.startsWith("$")) {
				HotspotButton proxy = new HotspotButton(Text.literal(key), null);
				PROXIES.put(key, proxy);
				out.add(proxy);
			}
		}
		HotspotButton uku = new HotspotButton(Text.literal("Mods"), null);
		PROXIES.put(UKULIB, uku);
		out.add(uku);
		return out;
	}

	/** Registers a vanilla button the menu paints, before the first frame (so it never flashes in vanilla's look). */
	public static void adopt(ClickableWidget widget) {
		RESTYLED.add(widget);
		widget.visible = false;
	}

	/** Call at the start of the screen's render: vanilla mustn't paint what we paint. */
	public static void beforeVanilla() {
		// Vanilla's buttons are only hidden when the Velo menu can really paint over them: before, a menu whose widgets
		// never got created (another mod's init order, an error) left the title screen with no buttons at all.
		if (broken || !ready()) {
			return;
		}
		for (ClickableWidget widget : RESTYLED) {
			widget.visible = false;
		}
	}

	static boolean hovered(int mouseX, int mouseY, ClickableWidget w) {
		return w.visible && MenuKit.inside(mouseX, mouseY, w.getX(), w.getY(), w.getWidth(), w.getHeight());
	}

	/** Set once the Velo menu threw: the rest of the session shows the plain menu (with every mod's buttons) instead of crashing. */
	private static boolean broken;
	private static int missingFrames;

	private static boolean ready() {
		return jumpCard != null && storeRow != null && storeCard != null && friends != null && discoverRow != null && accountPill != null;
	}

	/**
	 * Lays out and paints the whole menu; call after vanilla rendered. Never throws: the title screen also draws under
	 * the loading screen at startup, so one odd mod button must not take the whole game down.
	 */
	public static void render(DrawContext context, int width, int height, int mouseX, int mouseY, Env env) {
		//? if >=26.2 {
		/*if (net.veloclient.velo.client.devtools.TitleShots.BARE) {
			return;
		}
		*///?}
		if (net.veloclient.velo.client.gui.VeloFonts.needsHealthCheck()) {
			TextRenderer fontCheck = MinecraftClient.getInstance().textRenderer;
			net.veloclient.velo.client.gui.VeloFonts.beginHealthCheck();
			int narrow = 0, wide = 0;
			try {
				narrow = MenuKit.width(fontCheck, Text.literal("iiiiiiii"));
				wide = MenuKit.width(fontCheck, Text.literal("WWWWWWWW"));
			} catch (RuntimeException ignored) {
				// counts as broken
			}
			net.veloclient.velo.client.gui.VeloFonts.endHealthCheck(narrow, wide);
		}
		// The loading screen can draw the title screen before its init() made our widgets (seen with Essential on
		// 26.2): wait for them instead of marking the menu broken for the whole session.
		if (broken || !ready()) {
			if (!broken && animatedFor != null && System.nanoTime() - openedAt > 2_000_000_000L && ++missingFrames > 120) {
				// still no widgets two seconds after the screen opened: the plain menu for this session
				broken = true;
				org.slf4j.LoggerFactory.getLogger("velo-client").warn("Velo title menu never got its widgets - showing the plain menu for this session");
			}
			for (ClickableWidget widget : RESTYLED) {
				widget.visible = true;
			}
			return;
		}
		missingFrames = 0;
		MenuKit.accentOverride = ScreenLook.title().accent;
		try {
			renderMenu(context, width, height, mouseX, mouseY, env);
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			for (ClickableWidget widget : RESTYLED) {
				widget.visible = true;
			}
			org.slf4j.LoggerFactory.getLogger("velo-client").error("Velo title menu failed - showing the plain menu for this session", e);
		} finally {
			MenuKit.accentOverride = -1;
		}
	}

	private static String labelOf(ClickableWidget widget) {
		var message = widget.getMessage();
		String text = message != null ? message.getString() : null;
		return text != null ? text.strip() : "";
	}

	private static void renderMenu(DrawContext context, int width, int height, int mouseX, int mouseY, Env env) {
		net.veloclient.velo.client.sound.VeloUiSounds.gameLoaded();
		deckAccountAnchor = null;
		if (logoSpot != null) {
			logoSpot.place(0, 0, 0, 0, false);
		}
		if (accountPill != null) {
			accountPill.place(0, 0, 0, 0, false);
		}
		GlassTitle.hide();
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		for (ClickableWidget widget : RESTYLED) {
			widget.visible = true;
		}
		// Three sizes: compact for tiny GUI heights, normal, and large (big screens / low GUI scale) with bigger words.
		boolean compact = height < 260;
		boolean large = height >= 320;
		int margin = clamp(Math.round(width * 0.065f), 14, 72);
		int top = clamp(Math.round(height * 0.1f), 10, 80);
		float open = openProgress();
		// with a 3D place the menu waits for it and comes in at the end of its intro
		if (net.veloclient.velo.client.lobby.Intro.pending() && net.veloclient.velo.client.lobby.Lobby.loading()) {
			open = 0;
		} else if (net.veloclient.velo.client.lobby.Intro.running() && TitleScreenTheme.lobbyShown()) {
			open = net.veloclient.velo.client.lobby.Intro.menu();
		}

		// ---- Sort the buttons ----
		java.util.Map<String, ClickableWidget> byKey = new java.util.HashMap<>();
		List<Row> modRows = new ArrayList<>();
		// our own Mods & Packs, always there (with or without Mod Menu)
		Row modsRow = new Row(modsSpot, Text.literal("Mods & Packs"), null, true, false, false);
		List<Icon> icons = new ArrayList<>();
		ClickableWidget ukulib = env.ukulib();
		int columnRight = margin + 260;
		// A mod that adds its button again on every frame or re-init would otherwise fill the screen with copies.
		java.util.Set<String> seen = new java.util.HashSet<>();
		copyright = null;
		for (ClickableWidget widget : env.buttons()) {
			if (widget instanceof HotspotButton) {
				continue;
			}
			String identity = widget.getClass().getName() + "|" + labelOf(widget);
			if (!seen.add(identity) && (env.keyOf(widget) == null || !MAIN_KEYS.contains(env.keyOf(widget)))) {
				widget.visible = false;
				continue;
			}
			int[] first = FIRST_SEEN.computeIfAbsent(widget, w -> new int[] {w.getX(), w.getY(), w.getWidth(), w.getHeight()});
			String key = env.keyOf(widget);
			if (key != null && MAIN_KEYS.contains(key)) {
				byKey.put(key, widget);
				continue;
			}
			String className = widget.getClass().getName();
			String label = labelOf(widget);
			if ("title.credits".equals(key) || label.startsWith("Copyright Mojang")) {
				copyright = widget;   // the Glass title sets it small in the corner
			}
			// Essential lays out its own menu, character and badges around these - never touch them; same for any
			// placeholder-style widget ("<essential_player>") that only exists to anchor another mod's drawing.
			// Vanilla's copyright line (a clickable text) stays where vanilla puts it - on narrow windows its x fell
			// inside our column and it became a menu row.
			if (className.startsWith("gg.essential.") || label.startsWith("<") && label.endsWith(">") || label.startsWith("Copyright Mojang")) {
				continue;
			}
			if (widget == ukulib) {
				// ukulib paints a player face over its button after every frame: keep the real one off-screen and
				// click it through our own icon.
				RESTYLED.remove(widget);
				widget.setX(-10000);
				widget.setY(-10000);
				HotspotButton proxy = PROXIES.get(UKULIB);
				if (proxy != null) {
					icons.add(new Icon(proxy.forwardTo(widget), "extensions"));
				}
				continue;
			}
			if (TitleScreenTheme.matchesAny(TitleScreenTheme.TITLE_HIDE_ONLY_NEEDLES, label)) {
				widget.setX(-10000);
				widget.setY(-10000);
				continue;
			}
			// Mod Menu and the replay viewers get real, labelled rows - as small icons nobody recognised them.
			if (className.startsWith("com.terraformersmc.modmenu")) {
				widget.visible = false;   // Mod Menu's own list: ours replaces it
				widget.setX(-10000);
				widget.setY(-10000);
				continue;
			}
			if (TitleScreenTheme.matchExtraIcon(TitleScreenTheme.TITLE_SIDE_ICONS, label) != null
					|| label.isEmpty() && TitleScreenTheme.matchExtraIcon(TitleScreenTheme.TITLE_SIDE_ICON_CLASSES, className) != null) {
				modRows.add(new Row(widget, Text.literal(label.toLowerCase(java.util.Locale.ROOT).contains("rewind") ? "Velo Rewind" : "Replays"),
						null, true, false, false));
				continue;
			}
			String iconKey = TitleScreenTheme.matchExtraIcon(TitleScreenTheme.TITLE_EXTRA_ICONS, label);
			boolean iconOnly = label.isEmpty() || first[2] <= 24 && first[3] <= 24;
			boolean meantForMenu = Math.abs(first[0] + first[2] / 2 - width / 2) <= 110 || first[0] < columnRight;
			if ((iconKey != null || iconOnly) && icons.size() >= 10 || meantForMenu && first[2] >= 40 && modRows.size() >= 8) {
				widget.visible = false;   // more than any real setup has - don't let a misbehaving mod take over the menu
			} else if (iconKey != null) {
				icons.add(new Icon(widget, iconKey));
			} else if (iconOnly) {
				// Small icon buttons (Mod Menu's and the like) go in the icon row at the bottom, wherever the mod put them.
				icons.add(new Icon(widget, "extensions"));
			} else if (meantForMenu && first[2] >= 40) {
				// Same words, size and style as the menu's own rows - a mod's button is just another entry.
				modRows.add(new Row(widget, Text.literal(label), null, true, false, false));
			}
			// Anything else belongs to its mod's own layout: untouched.
		}

		boolean essential = FabricLoader.getInstance().isModLoaded("essential");
		List<Row> rows = new ArrayList<>();
		for (String key : MAIN_KEYS) {
			if (key.equals("$store")) {
				rows.add(new Row(storeRow, Text.literal("Store"), "NEW", true, false, false));
				if (modsRow != null) {
					rows.add(modsRow);
				}
			} else if (byKey.containsKey(key)) {
				ClickableWidget widget = byKey.get(key);
				ClickableWidget clickable = widget;
				HotspotButton proxy = PROXIES.get(key);
				if (essential && proxy != null) {
					RESTYLED.remove(widget);
					clickable = proxy.forwardTo(widget);
				}
				rows.add(new Row(clickable, widget.getMessage(), null, true, key.equals("menu.singleplayer"), key.equals("menu.quit")));
				if (key.equals("menu.multiplayer")) {
					rows.add(new Row(discoverRow, Text.literal("Discover"), "NEW", true, false, false));
				}
			}
		}
		int quitIndex = rows.size();
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i).quit()) {
				quitIndex = i;
			}
		}
		rows.addAll(quitIndex, modRows);

		// ---- Layout ----
		// Velo+ Customize: alignment, free offsets per part, word size/font/colours and button style (ScreenLook).
		ScreenLook.Title look = ScreenLook.title();
		// Classic and Glass are the same title screen; only colours and materials differ
		if (deck(look)) {
			GlassTitle.render(context, renderer, width, height, mouseX, mouseY, env, byKey, modsRow, modRows, icons, essential, open);
			return;
		}
		if (false) {
			renderDeck(context, renderer, width, height, mouseX, mouseY, env, byKey, modsRow, modRows, icons, essential, open);
			return;
		}
		String align = look.align;
		// Essential's side menu sits at the right edge: a right-aligned menu leaves it room.
		int rightEdge = width - margin - (essential && align.equals("right") ? 44 : 0);
		Align at = new Align(align, margin, rightEdge, width, height);
		float sizeK = look.scale;
		String fontId = ScreenLook.fontId(look.font);
		int y = top + at.dy(look, "brand");
		int step = 0;
		int contentLeft = Integer.MAX_VALUE;
		int contentRight = 0;
		Text brandTitle = large ? MenuKit.display("VELO CLIENT") : MenuKit.displaySm("VELO CLIENT");
		int brandW = MenuKit.width(renderer, brandTitle) + (large ? 37 : 31);
		int brandH = large ? 28 : 22;
		if (look.brand) {
			int bx = at.x(brandW, look, "brand");
			slideIn(context, open, step++, align);
			drawBrand(context, renderer, bx, y, large);
			context.getMatrices().popMatrix();
			contentLeft = Math.min(contentLeft, bx);
			contentRight = Math.max(contentRight, bx + brandW);
			y += brandH + (compact ? 10 : large ? 22 : 16);
		}
		y -= at.dy(look, "brand");

		LastServer.Entry last = LastServer.get();
		// With Essential the free space right of the menu is where its character goes: keep the card narrow.
		int cardW = Math.min(essential ? 190 : large ? 250 : 220, width - margin * 2);
		int cardH = large ? 36 : 30;
		int cardBlock = cardH + (compact ? 8 : large ? 16 : 12);

		// Everything has to fit above the footer (you, friends, language...): rows get tighter first, the
		// "Jump back in" card goes only when even tight rows don't fit - most players are at 1080p (GUI 480x270).
		int iconSize = large ? 22 : 18;
		int footerY = height - clamp(Math.round(height * 0.07f), 10, 56) - iconSize;
		int rowH = Math.round((compact ? 15 : large ? 25 : 19) * sizeK);
		int secondaryH = Math.round((compact ? 12 : large ? 16 : 14) * Math.min(1.25f, sizeK));
		int minRowH = Math.round((large ? 20 : 15) * Math.min(1f, sizeK));
		// Only servers that answer: no card pointing at one that's down or gone.
		boolean showCard = look.jump && last != null && height >= 230 && LastServer.reachable(last);
		int mains = (int) rows.stream().filter(Row::main).count();
		int seconds = rows.size() - mains;
		int menuTop = y + (showCard ? cardBlock : 0);
		int room = footerY - 8 - menuTop;
		while (mains * (rowH + 2) + seconds * secondaryH > room && rowH > minRowH) {
			rowH--;
			secondaryH = Math.max(12, secondaryH - 1);
		}
		if (showCard && mains * (rowH + 2) + seconds * secondaryH > room) {
			showCard = false;
			room += cardBlock;
		}
		// Still too many (lots of mods adding entries, small window): the whole column scales down to fit.
		int needed = mains * (rowH + 2) + seconds * secondaryH;
		float columnScale = needed > room && room > 0 ? Math.max(0.55f, room / (float) needed) : 1f;
		// No entry wider than the left part of the screen (long mod labels) - those scale down on their own.
		int columnMaxW = Math.max(120, Math.min(width - margin * 2, align.equals("center") ? width - margin * 2 - (essential ? 90 : 0) : width / 2 - margin));
		if (showCard) {
			int cx = at.x(cardW, look, "card");
			int cy = y + at.dy(look, "card");
			jumpCard.place(cx, cy, cardW, cardH, true);
			slideIn(context, open, step++, align);
			drawJumpCard(context, renderer, cx, cy, cardW, cardH, last, MenuKit.hover(jumpCard, hovered(mouseX, mouseY, jumpCard)));
			context.getMatrices().popMatrix();
			contentLeft = Math.min(contentLeft, cx);
			contentRight = Math.max(contentRight, cx + cardW);
			y += cardH + (compact ? 8 : large ? 16 : 12);
		} else {
			jumpCard.place(0, 0, 0, 0, false);
		}

		// The words of each row and their natural widths (boxed styles use one width for all).
		boolean boxed = !look.buttons.equals("words") && !look.buttons.equals("underline");
		List<Text> labels = new ArrayList<>();
		List<Float> labelScales = new ArrayList<>();
		int widest = 0;
		for (Row row : rows) {
			String words = row.label().getString();
			Text label;
			float labelScale;
			if (fontId != null) {
				label = MenuKit.inNamedFont(words, fontId);
				labelScale = (!row.main() ? 1.0f : large ? 1.9f : 1.35f) * (row.main() ? sizeK : Math.min(1.25f, sizeK));
			} else {
				label = !row.main() ? MenuKit.uiBold(words) : large ? MenuKit.displayLg(words) : MenuKit.display(words);
				labelScale = row.main() ? sizeK : Math.min(1.25f, sizeK);
			}
			labels.add(label);
			labelScales.add(labelScale);
			int w = Math.round(MenuKit.width(renderer, label) * labelScale) + (boxed ? 28 : 30) + (row.badge() != null ? 34 : 0);
			widest = Math.max(widest, w);
		}
		y += at.dy(look, "menu");
		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			ClickableWidget widget = row.widget();
			int h = row.main() ? rowH : secondaryH;
			Text label = labels.get(i);
			int natural = Math.round(MenuKit.width(renderer, label) * labelScales.get(i)) + (boxed ? 28 : 30) + (row.badge() != null ? 34 : 0);
			int w = boxed ? widest : natural;
			float scale = Math.min(columnScale, columnMaxW / (float) w);
			int sw = Math.round(w * scale);
			int sh = Math.round(h * scale);
			int rx = at.x(sw, look, "menu");
			if (widget instanceof HotspotButton hotspot) {
				hotspot.place(rx, y, sw, sh, true);
				if (hotspot != storeRow && hotspot != discoverRow) {
					ClickableWidget target = byKey.values().stream().filter(v -> PROXIES.get(env.keyOf(v)) == hotspot).findFirst().orElse(null);
					if (target != null) {
						hotspot.active = target.active;
					}
				}
			} else {
				widget.setX(rx);
				widget.setY(y);
				widget.setWidth(sw);
				widget.setHeight(sh);
				RESTYLED.add(widget);
			}
			slideIn(context, open, step++, align);
			context.getMatrices().translate(rx, y);
			context.getMatrices().scale(scale, scale);
			drawRow(context, renderer, row, label, labelScales.get(i), fontId != null, 0, 0, w, h, large, look,
					MenuKit.hover(widget, widget.active && hovered(mouseX, mouseY, widget)));
			context.getMatrices().popMatrix();
			contentLeft = Math.min(contentLeft, rx);
			contentRight = Math.max(contentRight, rx + sw);
			y += Math.round((h + (row.main() ? 2 : 0)) * columnScale);
		}

		// ---- Footer: you, friends online, small icon buttons - one row, centred on the icons ----
		int footerDy = at.dy(look, "footer");
		boolean showFooter = look.footer && footerY > y + 8 - at.dy(look, "menu");
		footerY += footerDy;
		String name = MenuInfo.username();
		String uuid = MenuInfo.uuid();
		boolean showName = showFooter && name != null && !name.isEmpty();
		int online = onlineFriends();
		Text nameText = MenuKit.uiBold(name == null ? "" : name);
		Text friendsLine = MenuKit.ui(online < 0 ? "Velo Network offline" : online == 0 ? "No friends online"
				: online + (online == 1 ? " friend online" : " friends online"));
		boolean ownFriends = icons.stream().noneMatch(icon -> icon.key().equals("friends"));
		// measured first, so the whole row can sit left, centred or right
		int footerW = (showName ? iconSize + 8 + Math.max(MenuKit.width(renderer, nameText), MenuKit.width(renderer, friendsLine)) + 16 : 0)
				+ (ownFriends ? iconSize + 5 : 0) + icons.size() * (iconSize + 5) - 5;
		int x = at.x(Math.max(0, footerW), look, "footer");
		int footerLeft = x;
		slideIn(context, open, step++, align);
		if (showName) {
			int head = iconSize;
			PlayerHeads.draw(context, uuid, name, x, footerY, head);
			VeloDraw.strokeRounded(context, x - 1, footerY - 1, head + 2, head + 2, 4, MenuKit.accent());
			int blockH = MenuKit.H_UI * 2 + 3;
			int ty = footerY + (iconSize - blockH) / 2;
			MenuKit.text(context, renderer, nameText, x + head + 8, ty, MenuKit.TEXT);
			MenuKit.text(context, renderer, friendsLine, x + head + 8, ty + MenuKit.H_UI + 3, online > 0 ? MenuKit.GREEN : MenuKit.TEXT_3);
			x += head + 8 + Math.max(MenuKit.width(renderer, nameText), MenuKit.width(renderer, friendsLine)) + 16;
		}
		friends.place(x, footerY, iconSize, iconSize, showFooter && ownFriends);
		if (showFooter && ownFriends) {
			drawIconButton(context, x, footerY, iconSize, "friends", MenuKit.hover(friends, hovered(mouseX, mouseY, friends)), true);
			x += iconSize + 5;
		}
		for (Icon icon : icons) {
			ClickableWidget widget = icon.widget();
			env.undraw(widget);
			if (widget instanceof HotspotButton hotspot) {
				hotspot.place(x, footerY, iconSize, iconSize, showFooter);
			}
			widget.setX(showFooter ? x : -10000);
			widget.setY(footerY);
			widget.setWidth(iconSize);
			widget.setHeight(iconSize);
			if (showFooter) {
				drawIconButton(context, x, footerY, iconSize, icon.key(), MenuKit.hover(widget, hovered(mouseX, mouseY, widget)), widget.active);
				x += iconSize + 5;
			}
		}
		context.getMatrices().popMatrix();
		if (showFooter) {
			contentLeft = Math.min(contentLeft, footerLeft);
			contentRight = Math.max(contentRight, x);
		}
		if (contentLeft == Integer.MAX_VALUE) {
			contentLeft = margin;
		}
		contentRight = Math.max(contentRight, contentLeft + 2);
		if (essential) {
			if (align.equals("left")) {
				anchorForEssential(byKey, width, contentRight, false);
			} else {
				anchorAroundForEssential(byKey, width, contentLeft, contentRight);
			}
		}

		// ---- Store card, bottom right (bottom left when the menu is on the right; unless a mod owns that side) ----
		int scW = large ? 180 : 150;
		int scH = large ? 40 : 34;
		boolean storeLeft = align.equals("right");
		int scX = (storeLeft ? margin : width - margin - scW) + at.dx(look, "store");
		int scY = footerY - footerDy + iconSize - scH + at.dy(look, "store");
		boolean clear = storeLeft ? scX + scW + 20 < contentLeft : scX > contentRight + 20;
		boolean showStoreCard = look.store && !essential && width >= 420 && (clear || !look.moved.isEmpty() && look.moved.containsKey("store"));
		storeCard.place(scX, scY, scW, scH, showStoreCard);
		if (showStoreCard) {
			slideIn(context, open, step + 2, align);
			drawStoreCard(context, renderer, scX, scY, scW, scH, MenuKit.hover(storeCard, hovered(mouseX, mouseY, storeCard)));
			context.getMatrices().popMatrix();
		}
	}

	// ---- "Play Deck" (2026-11-25, owner-approved design E): the default title screen ----

	/**
	 * The deck is the title screen unless Customize changed the menu's layout (alignment, button style, size, font,
	 * colours, moved parts) - then the classic column with those settings.
	 */
	public static boolean deck(ScreenLook.Title look) {
		// 2026-11-25: the deck is THE title screen; Customize now only changes its background, colours and font (the old
		// layout options - alignment, moved parts, button styles - are gone from the launcher)
		return true;
	}

	/** Customize (Velo+): the deck's text colour (-1 = white), set each frame. */
	private static int deckTextColor = -1;

	private static int deckText(int fallback) {
		return deckTextColor >= 0 ? 0xFF000000 | deckTextColor : fallback;
	}

	private record Segment(ClickableWidget widget, String label, String icon) {
	}

	/** A main menu button as the deck clicks it (with Essential: our proxy, the real one stays its anchor). */
	static ClickableWidget deckButton(Map<String, ClickableWidget> byKey, String key, boolean essential) {
		ClickableWidget widget = byKey.get(key);
		if (widget == null) {
			return null;
		}
		HotspotButton proxy = PROXIES.get(key);
		if (essential && proxy != null) {
			RESTYLED.remove(widget);
			return proxy.forwardTo(widget);
		}
		return widget;
	}

	static void deckPlace(ClickableWidget widget, int x, int y, int w, int h) {
		if (widget == null) {
			return;
		}
		if (widget instanceof HotspotButton hotspot) {
			hotspot.place(x, y, w, h, true);
			return;
		}
		widget.setX(x);
		widget.setY(y);
		widget.setWidth(w);
		widget.setHeight(h);
		RESTYLED.add(widget);
	}

	private static final int RED = 0xFFEE243E;

	// The D1 mockup was drawn at 1600x900: everything here is in its pixels, times u (GUI units per mockup pixel). The
	// text has its own fonts per size step (deckK: 8, 9, 10, 12 tenths) and GUI scale, so glyphs stay 1:1 on screen.
	static int deckK = 10;
	static float deckU = 1f / 3f;

	static float px(float mockup) {
		return mockup * deckU;
	}

	/** {@code s} in a D1 font: title, word, brand, tag, sub or label. */
	static Text d1(String s, String style) {
		int scale = clamp(net.veloclient.velo.client.util.ClientCompat.guiScale(), 1, 6);
		return MenuKit.inFont(s, "d1_" + style + "_" + deckK + "_" + scale);
	}

	/** Text with its capitals ({@code cap} mockup px tall) centred on {@code cy}; {@code shadow}: the mockup's drop shadow. */
	static void d1Text(DrawContext context, TextRenderer renderer, Text text, float x, float cy, float cap, int color, float shadow) {
		context.getMatrices().pushMatrix();
		float gs = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());   // glyphs sit on screen pixels
		float top = cy + px(cap) / 2f - 7f;   // (no nested calls in translate: the 1.21.1 rewrite can't read them)
		float sx = Math.round(x * gs) / gs, sy = Math.round(top * gs) / gs;
		context.getMatrices().translate(sx, sy);
		if (shadow > 0) {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(0, px(shadow));
			MenuKit.text(context, renderer, text, 0, 0, 0x8C000000);
			context.getMatrices().popMatrix();
		}
		MenuKit.text(context, renderer, text, 0, 0, color);
		context.getMatrices().popMatrix();
	}

	static void d1Box(DrawContext context, float x, float y, float w, float h, float radius, int color) {
		VeloDraw.fillRounded(context, x, y, w, h, radius, color);
	}

	static void d1Icon(DrawContext context, Identifier texture, int source, float cx, float cy, float size, int color) {
		// sized and placed in screen pixels: in GUI pixels a growing icon jumped in two or three steps
		int gs = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
		int s = Math.round(size * gs);
		context.getMatrices().pushMatrix();
		context.getMatrices().scale(1f / gs, 1f / gs);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, texture, Math.round(cx * gs - s / 2f), Math.round(cy * gs - s / 2f), 0f, 0f, s, s, source, source, source, source, color);
		context.getMatrices().popMatrix();
	}

	/** {@link #d1Icon} while its size is moving: not snapped to pixels, so it grows from a still centre without trembling. */
	static void d1IconMoving(DrawContext context, Identifier texture, int source, float cx, float cy, float size, int color) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(cx, cy);
		context.getMatrices().scale(size / source, size / source);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, texture, -source / 2, -source / 2, 0f, 0f, source, source, source, source, source, source, color);
		context.getMatrices().popMatrix();
	}

	/** The glass behind the top bar's pills. */
	private static void d1Pill(DrawContext context, float x, float y, float w, float h, float hover) {
		d1Box(context, x, y, w, h, px(9), VeloAnim.lerpArgb(0xD1101218, 0xF0272A33, hover));
		VeloDraw.strokeRounded(context, Math.round(x), Math.round(y), Math.round(w), Math.round(h), Math.round(px(9)), VeloAnim.lerpArgb(0x1FFFFFFF, 0x55FFFFFF, hover));
	}

	/**
	 * D1: the menu is one column on the right - "Continue" (your last server: icon and address), the vanilla entries as
	 * big words, then round buttons with their names. You and your friends, Options and Quit sit top right, the logo top
	 * left; on the left you stand with your cosmetics and your pet.
	 */
	private static void renderDeck(DrawContext context, TextRenderer renderer, int width, int height, int mouseX, int mouseY, Env env,
			Map<String, ClickableWidget> byKey, Row modsRow, List<Row> modRows, List<Icon> icons, boolean essential, float open) {
		ScreenLook.Title customLook = ScreenLook.title();
		deckTextColor = customLook.color;
		deckK = height < 255 ? 8 : height < 285 ? 9 : height < 330 ? 10 : 12;
		deckU = deckK / 30f;
		int accent = customLook.accent >= 0 ? MenuKit.accent() : RED;
		int white = deckText(0xFFFFFFFF);
		int step = 0;

		// ---- the round buttons: Store, Discover, Mods, Replays, then whatever other mods add ----
		List<Segment> round = new ArrayList<>();
		round.add(new Segment(storeRow, "Store", "bag"));
		round.add(new Segment(discoverRow, "Discover", "compass"));
		if (modsRow != null) {
			round.add(new Segment(modsRow.widget(), "Mods", "cube"));
		}
		for (Row row : modRows) {
			String label = row.label().getString();
			boolean rewind = label.equals("Velo Rewind") || label.equals("Replays");
			round.add(new Segment(row.widget(), rewind ? "Replays" : label, rewind ? "video" : "cube"));
		}

		LastServer.Entry last = LastServer.get();
		boolean showCont = last != null && LastServer.reachable(last);
		ClickableWidget single = deckButton(byKey, "menu.singleplayer", essential);
		ClickableWidget multi = deckButton(byKey, "menu.multiplayer", essential);
		ClickableWidget realms = deckButton(byKey, "menu.online", essential);

		// ---- the column (mockup: x 1100..1436 of 1600, y 195..685 of 900) ----
		float x0 = width - px(500);
		float colW = px(336);
		float top = height / 2f - px(450);

		if (showCont) {
			jumpCard.place(Math.round(x0 - px(30)), Math.round(top + px(196)), Math.round(colW + px(30)), Math.round(px(114)), true);
			float hover = MenuKit.hover(jumpCard, hovered(mouseX, mouseY, jumpCard));
			slideIn(context, open, step++, "right");
			context.fill(Math.round(x0 - px(28)), Math.round(top + px(198)), Math.round(x0 - px(20)), Math.round(top + px(304)), accent);
			d1Text(context, renderer, d1("Continue", "title"), x0, top + px(228), 47, VeloAnim.lerpArgb(white, accent, hover * 0.35f), 4);
			// the server: its icon, then the address
			float ax = x0;
			Identifier serverIcon = LastServer.icon();
			if (serverIcon != null) {
				d1Icon(context, serverIcon, 64, x0 + px(17), top + px(287), px(34), 0xFFFFFFFF);
				ax += px(46);
			}
			String address = last.address().endsWith(":25565") ? last.address().substring(0, last.address().length() - 6) : last.address();
			d1Text(context, renderer, MenuKit.fit(renderer, d1(address, "sub"), Math.round(colW - (ax - x0))), ax, top + px(287), 12, 0xFFE4E5EA, 2);
			context.getMatrices().popMatrix();
		} else {
			jumpCard.place(0, 0, 0, 0, false);
		}

		ClickableWidget[] entries = {single, multi, realms};
		String[] names = {"Singleplayer", "Multiplayer", "Realms"};
		float wy = showCont ? 352 : 262;
		for (int i = 0; i < entries.length; i++) {
			ClickableWidget widget = entries[i];
			if (widget == null) {
				continue;
			}
			deckPlace(widget, Math.round(x0 - px(30)), Math.round(top + px(wy - 33)), Math.round(colW + px(30)), Math.round(px(68)));
			float hover = MenuKit.hover(widget, widget.active && hovered(mouseX, mouseY, widget));
			slideIn(context, open, step++, "right");
			if (hover > 0.01f) {
				context.fill(Math.round(x0 - px(28)), Math.round(top + px(wy - 26)), Math.round(x0 - px(20)), Math.round(top + px(wy + 26)),
						VeloAnim.lerpArgb(accent & 0x00FFFFFF, accent, hover));
			}
			int color = widget.active ? VeloAnim.lerpArgb(0xB8FFFFFF, 0xFFFFFFFF, hover) : 0xFF6A6C74;
			d1Text(context, renderer, d1(i == 2 ? names[i] : deckWords(widget, names[i]), "word"), x0, top + px(wy), 31,
					deckTextColor >= 0 ? white : color, 4);
			context.getMatrices().popMatrix();
			wy += 73;
		}

		// ---- divider, round buttons ----
		float dy = top + px(wy - 9);
		context.fill(Math.round(x0), Math.round(dy), Math.round(x0 + colW), Math.round(dy) + 1, 0x38FFFFFF);
		slideIn(context, open, step++, "right");
		for (int i = 0; i < round.size(); i++) {
			deckRound(context, renderer, round.get(i), x0 + px(30 + (i % 4) * 86), top + px(wy + 48 + (i / 4) * 96), mouseX, mouseY);
		}
		context.getMatrices().popMatrix();

		// ---- logo, top left ----
		slideIn(context, open, step++, "left");
		int logo = Math.round(px(38));
		MenuKit.logo(context, Math.round(px(30)), Math.round(px(49) - logo / 2f), logo);
		placeLogoSpot(Math.round(px(30)), Math.round(px(49) - logo / 2f), logo);
		d1Text(context, renderer, d1("Velo", "brand"), px(82), px(49), 25, white, 0);
		context.getMatrices().popMatrix();

		// ---- top right: you, friends, Options, X ----
		float pillY = px(24);
		float pillH = px(58);
		slideIn(context, open, step++, "right");
		float rx = width - px(74);
		deckSquare(context, deckButton(byKey, "menu.quit", essential), net.veloclient.velo.client.gui.widget.VeloNavIcons.of("d_x"), rx, pillY, px(50), pillH, mouseX, mouseY);
		rx -= px(60);
		deckSquare(context, deckButton(byKey, "menu.options", essential), net.veloclient.velo.client.gui.widget.VeloNavIcons.of("settings"), rx, pillY, px(50), pillH, mouseX, mouseY);
		int online = onlineFriends();
		Text friendsText = d1(online < 0 ? "Offline" : online + " online", "label");
		boolean waiting = friendsWaiting();
		float fw = px(62) + MenuKit.width(renderer, friendsText) + (waiting ? px(18) : 0);
		rx -= fw + px(10);
		friends.place(Math.round(rx), Math.round(pillY), Math.round(fw), Math.round(pillH), true);
		d1Pill(context, rx, pillY, fw, pillH, MenuKit.hover(friends, hovered(mouseX, mouseY, friends)));
		d1Icon(context, net.veloclient.velo.client.gui.widget.VeloNavIcons.of("d_users"), 1024, rx + px(25), pillY + pillH / 2, px(21), 0xFFE4E5EA);
		float fx = rx + px(46);
		if (waiting) {
			VeloDraw.fillCircle(context, fx + px(4), pillY + pillH / 2, px(4), MenuKit.GREEN);
			fx += px(18);
		}
		d1Text(context, renderer, friendsText, fx, pillY + pillH / 2, 11, 0xFFFFFFFF, 0);
		String name = MenuInfo.username();
		Text nameText = d1(name == null || name.isEmpty() ? "Player" : name, "label");
		Text accounts = d1("Accounts", "label");
		float pw = px(14 + 30 + 10) + Math.max(MenuKit.width(renderer, nameText), MenuKit.width(renderer, accounts)) + px(42);
		rx -= pw + px(10);
		accountPill.place(Math.round(rx), Math.round(pillY), Math.round(pw), Math.round(pillH), true);
		deckAccountAnchor = new int[] {Math.round(rx), Math.round(pillY + pillH), Math.round(pw)};
		d1Pill(context, rx, pillY, pw, pillH, MenuKit.hover(accountPill, hovered(mouseX, mouseY, accountPill)));
		if (name != null && !name.isEmpty()) {
			PlayerHeads.draw(context, MenuInfo.uuid(), name, Math.round(rx + px(14)), Math.round(pillY + px(14)), Math.round(px(30)));
		}
		d1Text(context, renderer, nameText, rx + px(54), pillY + px(21), 11, 0xFFFFFFFF, 0);
		d1Text(context, renderer, accounts, rx + px(54), pillY + px(39), 11, 0x8CFFFFFF, 0);
		d1Icon(context, net.veloclient.velo.client.gui.widget.VeloNavIcons.of("d_chev_d"), 1024, rx + pw - px(23), pillY + pillH / 2, px(18), 0xFFD0D2D8);
		context.getMatrices().popMatrix();

		// ---- the small icon buttons, bottom left ----
		int iconS = Math.round(px(46));
		int ix = Math.round(px(28));
		int iy = height - iconS - Math.round(px(22));
		slideIn(context, open, step++, "left");
		for (Icon icon : icons) {
			ClickableWidget widget = icon.widget();
			env.undraw(widget);
			boolean fits = ix + iconS <= x0 - 6;
			if (widget instanceof HotspotButton hotspot) {
				hotspot.place(ix, iy, iconS, iconS, fits);
			}
			widget.setX(fits ? ix : -10000);
			widget.setY(iy);
			widget.setWidth(iconS);
			widget.setHeight(iconS);
			if (fits) {
				d1Pill(context, ix, iy, iconS, iconS, MenuKit.hover(widget, hovered(mouseX, mouseY, widget)));
				d1Icon(context, net.veloclient.velo.client.gui.widget.VeloNavIcons.of(icon.key()), 1024, ix + iconS / 2f, iy + iconS / 2f, iconS * 0.5f, widget.active ? 0xFFE4E5EA : 0xFF6A6C74);
				ix += iconS + Math.round(px(9));
			}
		}
		context.getMatrices().popMatrix();

		// ---- you, standing in the place (the 3D lobby draws its own you; Essential brings its own) ----
		if (!essential && !TitleScreenTheme.lobbyShown() && EntityPreviewWidget.STANDING) {
			deckFigure(context, renderer, width, height, Math.round(x0 - px(30)), name);
		}

		// ---- versions, bottom-right (above vanilla's copyright line) ----
		String mc = FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		String version = VERSION.contains("+") ? VERSION.substring(0, VERSION.indexOf('+')) : VERSION;
		Text versions = d1("Minecraft " + mc + " · Velo " + version, "label");
		d1Text(context, renderer, versions, width - MenuKit.width(renderer, versions) - px(26), height - 16, 11, 0x99FFFFFF, 2);

		storeCard.place(0, 0, 0, 0, false);
		if (essential) {
			anchorAroundForEssential(byKey, width, Math.round(x0 - px(30)), Math.round(x0 + colW));
		}
	}

	/** A round button with its name below; Discover (new) and the hovered one are white. */
	private static void deckRound(DrawContext context, TextRenderer renderer, Segment seg, float cx, float cy, int mouseX, int mouseY) {
		ClickableWidget widget = seg.widget();
		deckPlace(widget, Math.round(cx - px(40)), Math.round(cy - px(31)), Math.round(px(80)), Math.round(px(94)));
		float hover = MenuKit.hover(widget, widget.active && hovered(mouseX, mouseY, widget));
		boolean fresh = seg.widget() == discoverRow;
		float r = px(30) * (1f + 0.06f * hover);
		VeloDraw.fillCircle(context, cx, cy, r, fresh ? 0xFFFFFFFF : VeloAnim.lerpArgb(0x38FFFFFF, 0xFFFFFFFF, hover));
		d1Icon(context, Identifier.of("velo-client", "textures/gui/d1/" + seg.icon() + ".png"), 64, cx, cy, px(28),
				fresh ? 0xFF15161B : VeloAnim.lerpArgb(0xFFFFFFFF, 0xFF15161B, hover));
		Text label = MenuKit.fit(renderer, d1(seg.label(), "label"), Math.round(px(84)));
		d1Text(context, renderer, label, cx - MenuKit.width(renderer, label) / 2f, cy + px(50), 10, 0xE6FFFFFF, 2);
		if (fresh) {
			Text badge = d1("NEW", "label");
			float bw = MenuKit.width(renderer, badge) + px(10);
			float bx = cx + px(9);
			d1Box(context, bx, cy - px(35), bw, px(17), px(4), RED);
			d1Text(context, renderer, badge, bx + px(5), cy - px(26.5f), 10, 0xFFFFFFFF, 0);
		}
	}

	/** Options and Quit, top right: an icon on glass. */
	private static void deckSquare(DrawContext context, ClickableWidget widget, Identifier icon, float x, float y, float w, float h, int mouseX, int mouseY) {
		if (widget == null) {
			return;
		}
		deckPlace(widget, Math.round(x), Math.round(y), Math.round(w), Math.round(h));
		d1Pill(context, x, y, w, h, MenuKit.hover(widget, widget.active && hovered(mouseX, mouseY, widget)));
		d1Icon(context, icon, 1024, x + w / 2, y + h / 2, px(20), 0xFFE4E5EA);
	}

	/** Your player with every cosmetic you wear, your name above, your pet beside you. */
	private static void deckFigure(DrawContext context, TextRenderer renderer, int width, int height, int right, String name) {
		int size = Math.max(20, Math.round(height * 0.29f));
		int cx = Math.min(Math.round(width * 0.23f), right - size * 2);
		if (cx - size < 0) {
			return;
		}
		int feet = Math.round(height * 0.87f);
		int middle = feet - Math.round(size * 0.9f);
		// your pet is drawn in the same 3D picture, so the box has room for it on the right (and as much on the left)
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(net.veloclient.velo.client.util.ClientCompat.currentScreen());
		EntityPreviewWidget.drawStanding(context, cx - size * 2, middle - size * 8 / 5, cx + size * 2, middle + size * 8 / 5, size, 18f);
		if (name != null && !name.isEmpty()) {
			Text tag = d1(name, "tag");
			float logo = px(17);
			float tw = MenuKit.width(renderer, tag) + px(31) + logo;
			float ty = Math.max(px(92), feet - size * 2.3f);
			d1Box(context, cx - tw / 2, ty, tw, px(32), px(7), 0xBF101218);
			MenuKit.logo(context, Math.round(cx - tw / 2 + px(12)), Math.round(ty + px(16) - logo / 2), Math.round(logo));
			d1Text(context, renderer, tag, cx - tw / 2 + px(19) + logo, ty + px(16), 12, MenuKit.TEXT, 0);
		}
	}

	/** A vanilla button's words in the player's language, without the dots ("Options..."). */
	private static String deckWords(ClickableWidget widget, String fallback) {
		return widget == null || widget instanceof HotspotButton ? fallback
				: MenuKit.plainLabel(widget.getMessage().getString(), fallback).replace("...", "").replace("…", "").strip();
	}

	/** Where a part of the menu goes for the chosen alignment, plus its free offset (fractions of the screen). */
	private record Align(String mode, int left, int right, int width, int height) {
		int x(int w, ScreenLook.Title look, String part) {
			int base = switch (mode) {
				case "center" -> (width - w) / 2;
				case "right" -> right - w;
				default -> left;
			};
			return base + dx(look, part);
		}

		int dx(ScreenLook.Title look, String part) {
			return Math.round(look.dx(part) * width);
		}

		int dy(ScreenLook.Title look, String part) {
			return Math.round(look.dy(part) * height);
		}
	}

	/**
	 * Essential with the menu centred or on the right: the anchors span our whole menu, so Essential puts its character
	 * in the free space LEFT of it (its natural layout) and its side menu right of it. When the character doesn't fit
	 * there (or would cross the middle of the screen, where it stops taking clicks) the singleplayer anchor goes far
	 * left, which takes the character off-screen while the side menu stays.
	 */
	private static void anchorAroundForEssential(Map<String, ClickableWidget> byKey, int width, int left, int right) {
		ClickableWidget top = byKey.get("menu.singleplayer");
		EssentialAnchors.Plan plan = EssentialAnchors.around(width, left, right, top != null && byKey.get("menu.multiplayer") != null);
		for (Map.Entry<String, ClickableWidget> entry : byKey.entrySet()) {
			ClickableWidget widget = entry.getValue();
			RESTYLED.remove(widget);
			int[] first = FIRST_SEEN.get(widget);
			boolean offLeft = plan == null || widget == top && !plan.playerShown();
			widget.setX(offLeft ? EssentialAnchors.OFF_LEFT : plan.topX());
			widget.setWidth(offLeft ? EssentialAnchors.ANCHOR_W : plan.menuX() - plan.topX());
			if (first != null) {
				widget.setY(first[1]);
				widget.setHeight(first[3]);
			}
			widget.visible = false;
		}
	}

	/**
	 * Essential: the vanilla menu buttons stay as invisible, unclickable anchors (our proxies take the clicks), parked
	 * where Essential then draws its character in the free space right of our menu and its side menu at the right
	 * edge - see {@link EssentialAnchors}. On screens too narrow for the character it goes off-screen (its Wardrobe is
	 * also in the side menu) instead of over our words.
	 */
	static void anchorForEssential(Map<String, ClickableWidget> byKey, int width, int contentRight, boolean ownFigure) {
		ClickableWidget top = byKey.get("menu.singleplayer");
		ClickableWidget second = byKey.get("menu.multiplayer");
		EssentialAnchors.Plan plan = ownFigure ? EssentialAnchors.atRight(width)   // you stand there already
				: EssentialAnchors.plan(width, contentRight, top != null && second != null);
		for (Map.Entry<String, ClickableWidget> entry : byKey.entrySet()) {
			ClickableWidget widget = entry.getValue();
			RESTYLED.remove(widget);
			int[] first = FIRST_SEEN.get(widget);
			int x = plan == null ? -10000 : widget == top ? plan.topX() : plan.menuX();
			widget.setX(x);
			widget.setWidth(EssentialAnchors.ANCHOR_W);
			if (first != null) {
				widget.setY(first[1]);
				widget.setHeight(first[3]);
			}
			widget.visible = false;
		}
	}

	// ---- Entrance ----

	private static Screen animatedFor;
	private static long openedAt;

	/** 0..1 since the title screen opened (a new screen instance restarts it; resizing doesn't). */
	private static float openProgress() {
		return Math.min(1f, (System.nanoTime() - openedAt) / 900_000_000f);
	}

	/** Pushes a slide-in transform for element {@code index}: each one comes in from the left a little after the last. */
	private static void slideIn(DrawContext context, float open, int index, String align) {
		float local = Math.max(0f, Math.min(1f, (open * 900f - index * 45f) / 380f));
		float eased = 1f - (float) Math.pow(1f - local, 3);
		context.getMatrices().pushMatrix();
		// from the side the menu sits on; a centred menu rises up
		switch (align) {
			case "right" -> context.getMatrices().translate(28f * (1f - eased), 0f);
			case "center" -> context.getMatrices().translate(0f, 16f * (1f - eased));
			default -> context.getMatrices().translate(-28f * (1f - eased), 0f);
		}
	}

	static int onlineFriends() {
		SocialClient.State state = SocialClient.snapshot();
		if (state == null || state.friends == null) {
			return -1;
		}
		int n = 0;
		for (SocialClient.Friend friend : state.friends) {
			if (friend.online) {
				n++;
			}
		}
		return n;
	}

	/** What the friends button flags: something is waiting for you. */
	static boolean friendsWaiting() {
		SocialClient.State state = SocialClient.snapshot();
		return SocialClient.totalUnread() > 0 || state != null && state.incoming != null && !state.incoming.isEmpty()
				|| !SocialClient.partyInvites().isEmpty();
	}

	static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}

	static final String VERSION = FabricLoader.getInstance().getModContainer("velo-client")
			.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");

	static void placeLogoSpot(int x, int y, int size) {
		if (logoSpot != null) {
			logoSpot.place(x, y, size, size, true);
		}
	}

	private static void logoClicked() {
		if (MenuKit.goldLogo || ++logoClicks < 10) {
			return;
		}
		MenuKit.goldLogo = true;
		net.veloclient.velo.client.social.NotificationOverlay.show(new net.veloclient.velo.client.social.NotificationOverlay.Toast(null, null,
				"you found it", "The logo stays gold until you close the game.", 3500, null, null, null));
	}

	/** Logo, "VELO CLIENT" and the version line; returns its height. */
	private static int drawBrand(DrawContext context, TextRenderer renderer, int x, int y, boolean large) {
		int logo = large ? 28 : 22;
		MenuKit.logo(context, x, y, logo);
		placeLogoSpot(x, y, logo);
		Text title = large ? MenuKit.display("VELO CLIENT") : MenuKit.displaySm("VELO CLIENT");
		MenuKit.text(context, renderer, title, x + logo + 9, y + (large ? 2 : 2), MenuKit.TEXT);
		String mc = FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		String version = VERSION.contains("+") ? VERSION.substring(0, VERSION.indexOf('+')) : VERSION;
		MenuKit.text(context, renderer, MenuKit.mono(version + " · Minecraft " + mc), x + logo + 9, y + (large ? 17 : 13), 0xFF8A8A95);
		return logo;
	}

	private static void drawJumpCard(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, LastServer.Entry last, float hover) {
		int accent = MenuKit.accent();
		VeloDraw.fillRounded(context, x, y, w, h, 7, VeloAnim.lerpArgb((accent & 0xFFFFFF) | 0x1F000000, (accent & 0xFFFFFF) | 0x33000000, hover));
		VeloDraw.strokeRounded(context, x, y, w, h, 7, VeloAnim.lerpArgb((accent & 0xFFFFFF) | 0x59000000, accent, hover));
		Identifier icon = LastServer.icon();
		if (icon != null) {
			MenuKit.texture(context, icon, x + 6, y + 6, h - 12, 64);
		} else {
			MenuKit.logo(context, x + 6, y + 6, h - 12);
		}
		int textY = y + (h - (MenuKit.H_MONO + MenuKit.H_UI + 4)) / 2;
		MenuKit.text(context, renderer, MenuKit.mono("JUMP BACK IN"), x + h, textY, MenuKit.accentText());
		Text name = MenuKit.fit(renderer, MenuKit.uiBold(last.serverName()), w - h - 30);
		MenuKit.text(context, renderer, name, x + h, textY + MenuKit.H_MONO + 4, MenuKit.TEXT);
		int cx = x + w - 15;
		int cy = y + h / 2;
		VeloDraw.fillCircle(context, cx, cy, 9 + hover, accent);
		MenuKit.icon(context, "play", cx - 5, cy - 5, 10, MenuKit.onAccent());
	}

	private static void drawRow(DrawContext context, TextRenderer renderer, Row row, Text label, float labelScale, boolean customFont, int x, int y,
			int w, int h, boolean large, ScreenLook.Title look, float hover) {
		int own = look.color;
		int base = own >= 0 ? (row.primary() ? 0xFF000000 : row.quit() ? 0x99000000 : 0xCC000000) | own
				: row.primary() ? MenuKit.TEXT : row.quit() ? MenuKit.TEXT_3 : MenuKit.TEXT_2;
		if (!row.widget().active) {
			base = 0xFF4A4A52;
		}
		int color = VeloAnim.lerpArgb(base, look.hoverColor >= 0 ? 0xFF000000 | look.hoverColor : 0xFFFFFFFF, hover);
		int accent = MenuKit.accent();
		String style = look.buttons;
		String align = look.align;
		boolean boxed = !style.equals("words") && !style.equals("underline");
		int labelW = Math.round(MenuKit.width(renderer, label) * labelScale);
		int badgeW = row.badge() != null ? 34 : 0;
		// Where the capitals sit for each font (TTF glyphs don't start at the draw y).
		float fontH = customFont ? 8f * labelScale : (!row.main() ? MenuKit.H_UI : large ? 16 : MenuKit.H_DISPLAY) * labelScale;
		int ty = Math.round(y + (h - fontH) / 2f);

		// ---- the button behind the words ----
		int r = Math.min(h / 2, 8);
		switch (style) {
			case "pills" -> VeloDraw.fillRounded(context, x, y, w, h, h / 2, VeloAnim.lerpArgb(0x1CFFFFFF, (accent & 0xFFFFFF) | 0x66000000, hover));
			case "glass" -> {
				VeloDraw.fillRounded(context, x, y, w, h, r, VeloAnim.lerpArgb(0xB80C0A0E, 0xD8141218, hover));
				VeloDraw.strokeRounded(context, x, y, w, h, r, VeloAnim.lerpArgb(MenuKit.HAIRLINE, accent, hover));
			}
			case "outline" -> {
				if (hover > 0.01f) {
					VeloDraw.fillRounded(context, x, y, w, h, r, (Math.round(hover * 0x22) << 24) | (accent & 0xFFFFFF));
				}
				VeloDraw.strokeRounded(context, x, y, w, h, r, VeloAnim.lerpArgb(0x40FFFFFF, accent, hover));
			}
			default -> {
			}
		}

		// ---- the words ----
		int pad = boxed ? 14 : 0;
		int inner = w - pad * 2 - badgeW;
		int slide = boxed || align.equals("center") ? 0 : Math.round(hover * 8) * (align.equals("right") ? -1 : 1);
		int tx = switch (align) {
			case "center" -> x + pad + (inner - labelW) / 2;
			case "right" -> boxed ? x + w - pad - badgeW - labelW : x + w - 12 - labelW;
			default -> x + pad;
		} + slide;
		if (!boxed && !align.equals("center") && hover > 0.02f) {
			int arrowAlpha = Math.round(hover * 255);
			boolean right = align.equals("right");
			Text arrow = MenuKit.uiBold(right ? "‹" : "›");
			int ax = right ? tx + labelW + 4 : tx - 10;
			MenuKit.text(context, renderer, arrow, ax, ty + Math.round((fontH - MenuKit.H_UI) / 2f), (arrowAlpha << 24) | (MenuKit.accentText() & 0xFFFFFF));
		}
		int glowColor = look.accent >= 0 ? look.accent : accent & 0xFFFFFF;
		float glow = look.glow / 100f * (0.55f + 0.45f * hover);
		drawLabel(context, renderer, label, tx, ty, labelScale, color, look.shadow, glow, glowColor);
		if (style.equals("underline")) {
			int lw = Math.round(labelW * (0.25f + 0.75f * hover));
			int lx = align.equals("center") ? tx + (labelW - lw) / 2 : align.equals("right") ? tx + labelW - lw : tx;
			context.fill(lx, Math.round(ty + fontH + 2), lx + lw, Math.round(ty + fontH + 3), VeloAnim.lerpArgb((accent & 0xFFFFFF) | 0x66000000, accent, hover));
		}
		if (row.badge() != null) {
			Text badge = MenuKit.mono(row.badge());
			int bh = large ? 12 : 10;
			int bx = tx + labelW + 8;
			if (align.equals("right") && !boxed) {
				bx = tx - 8 - (MenuKit.width(renderer, badge) + 8);
			}
			int bw = MenuKit.width(renderer, badge) + 8;
			int by = Math.round(ty + (fontH - bh) / 2f);
			VeloDraw.fillRounded(context, bx, by, bw, bh, 3, accent);
			MenuKit.text(context, renderer, badge, bx + 4, by + (bh - MenuKit.H_MONO) / 2, MenuKit.onAccent());
		}
	}

	/** A label at {@code labelScale}, with an optional drop shadow and a soft glow (halo copies around it). */
	private static void drawLabel(DrawContext context, TextRenderer renderer, Text label, int x, int y, float labelScale, int color,
			boolean shadow, float glow, int glowRgb) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(labelScale, labelScale);
		if (glow > 0.01f) {
			int alpha = (int) (glow * 0x30) * ((color >>> 24) & 0xFF) / 255;
			if (alpha > 0) {
				for (int i = 0; i < 8; i++) {
					double a = i * Math.PI / 4;
					for (float rad : new float[] {1.2f, 2.4f}) {
						context.getMatrices().pushMatrix();
						context.getMatrices().translate((float) Math.cos(a) * rad / labelScale, (float) Math.sin(a) * rad / labelScale);
						MenuKit.text(context, renderer, label, 0, 0, (alpha << 24) | glowRgb);
						context.getMatrices().popMatrix();
					}
				}
			}
		}
		if (shadow) {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(1f / labelScale * 1.2f, 1f / labelScale * 1.2f);
			MenuKit.text(context, renderer, label, 0, 0, (((color >>> 24) & 0xFF) * 0x90 / 255 << 24));
			context.getMatrices().popMatrix();
		}
		MenuKit.text(context, renderer, label, 0, 0, color);
		context.getMatrices().popMatrix();
	}

	private static void drawIconButton(DrawContext context, int x, int y, int size, String icon, float hover, boolean active) {
		VeloDraw.fillRounded(context, x, y, size, size, 5, VeloAnim.lerpArgb(0x14FFFFFF, 0x26FFFFFF, hover));
		VeloDraw.strokeRounded(context, x, y, size, size, 5, VeloAnim.lerpArgb(0x17FFFFFF, MenuKit.accent(), hover));
		int inner = Math.round(size * 0.55f);
		MenuKit.icon(context, icon, x + (size - inner) / 2, y + (size - inner) / 2, inner, active ? 0xFFC9C9D1 : 0xFF66666E);
	}

	/** Clock key of the title screen's emote figure. */
	private static final Object STORE_CARD_FIGURE = new Object();

	private static void drawStoreCard(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, float hover) {
		MenuKit.panel(context, x, y, w, h, 8);
		if (hover > 0.01f) {
			VeloDraw.strokeRounded(context, x, y, w, h, 8, VeloAnim.lerpArgb(MenuKit.HAIRLINE, MenuKit.accent(), hover));
		}
		VeloDraw.fillRounded(context, x + 6, y + 6, h - 12, h - 12, 5, (MenuKit.accent() & 0xFFFFFF) | 0x2E000000);
		var emotes = net.veloclient.velo.client.emotes.EmoteCatalog.forSale();
		if (!emotes.isEmpty()) {
			// a little figure dancing through the emotes on sale, one after the other
			var emote = emotes.get((int) (System.currentTimeMillis() / 6000 % emotes.size()));
			net.veloclient.velo.client.gui.widget.EmoteStage.draw(context, STORE_CARD_FIGURE, emote.id(), x + 7, y + 7, x + h - 7, y + h - 6, true);
			MenuKit.text(context, renderer, MenuKit.mono("NEW: EMOTES"), x + h + 2, y + 8, 0xFFBCA6FF);
			MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(emote.name() + " and more"), w - h - 8), x + h + 2, y + 18, MenuKit.TEXT);
			return;
		}
		MenuKit.icon(context, "store", x + 6 + (h - 12 - 12) / 2, y + 6 + (h - 12 - 12) / 2, 12, MenuKit.accentText());
		MenuKit.text(context, renderer, MenuKit.mono("NEW IN STORE"), x + h + 2, y + 8, 0xFFBCA6FF);
		String featured = net.veloclient.velo.client.cosmetics.wings.WingsManager.featured().map(c -> c.name() + " collection").orElse("Wings, cloaks and auras");
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.uiBold(featured), w - h - 8), x + h + 2, y + 18, MenuKit.TEXT);
	}
}

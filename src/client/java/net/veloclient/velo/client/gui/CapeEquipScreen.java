package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.cosmetics.CapeDefinition;
import net.veloclient.velo.client.cosmetics.CapeManager;
import net.veloclient.velo.client.cosmetics.CapePhysicsPreset;
import net.veloclient.velo.client.gui.title.TitleScreenTheme;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloButton;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.widget.VeloCapeTile;
import net.veloclient.velo.client.gui.widget.VeloScrollRegion;
import net.veloclient.velo.client.network.CloakLibraryClient;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Executors;

/**
 * Cape library/equip menu (design spec section 6.5): a grid of real cape
 * previews (see {@link VeloCapeTile}) instead of a plain text list. Click a
 * preview to equip it, click the already-equipped one to unequip, the pencil
 * to rename/tune its physics ({@link CapeEditScreen}), "✕" to delete it, or
 * "+ Import" to add a new PNG straight from a native file picker - no
 * separate name field, the filename becomes the cape's name (rename it
 * afterward if you want something else).
 */
public final class CapeEquipScreen extends VeloWindow implements net.veloclient.velo.client.gui.window.MenuPage {

	@Override
	public String railId() {
		return "skins";
	}

	@Override
	protected boolean sceneLayout() {
		return true;
	}

	@Override
	protected boolean hasStage() {
		return true;
	}

	@Override
	public int stageFloor() {
		return stageBottom() - 30; // no name bar under the player, only the Armor switch
	}

	/** The drawn preview on the stage - not needed in a world, where you stand there yourself. */
	private void addStagePreview(int showcaseX) {
		if (!liveStage()) {
			addDrawableChild(new EntityPreviewWidget(showcaseX + 6, contentY() + 6, showcaseW() - 12, stageFloor() - contentY() - 10).noStage().zoom(1.35f));
		}
	}


	private static final int TILE_WIDTH = 86;
	private static final int TILE_ICON_HEIGHT = 112;
	private static final int TILE_TOTAL_HEIGHT = TILE_ICON_HEIGHT + 20;
	private static final int TILE_GAP = 8;
	private static int showcaseW = 236;

	/** The stage column's width, set by {@link #frame}. */
	public static int showcaseW() {
		return showcaseW;
	}
	/** The slot list on the left (Cape / Wings / Aura, like the launcher's Locker). */
	public static final int SLOTS_W = 150;
	static final int SLOT_H = 38;

	private VeloScrollRegion scrollRegion;
	private int gridColumns = 1;
	private Text status = Text.literal("");
	/** The cape shown on the player preview (not necessarily the equipped one). */
	private String selectedId;
	/** Showing the 3D wings instead of the capes. */
	/** Wings / aura picture tiles in the collection grid. */
	private static final int TILE_H = 72;
	private boolean wingsTab;
	/** The wings shown on the player preview ("" = none), null = the equipped pair. */
	private String selectedWings;
	/** Showing the auras. */
	private boolean aurasTab;
	private boolean wearTab;
	/** With {@link #wearTab}: the Headwear tab (head slots) instead of Bodywear (the rest). */
	private boolean headwearTab;
	/** Bodywear tab: the slot being browsed and the item picked (tried on). */
	private String wearSlot = "head";
	private String selectedWear;
	/** The aura shown on the player preview ("" = none), null = the equipped one. */
	private String selectedAura;

	public CapeEquipScreen(net.minecraft.client.gui.screen.Screen parent) {
		super(Text.literal("Locker"), 940, 580);
		returnTo(parent);
		onClosed(() -> {
			CapeManager.clearPreviewOverride();
			net.veloclient.velo.client.cosmetics.wings.WingsManager.clearPreview();
			net.veloclient.velo.client.cosmetics.aura.AuraManager.clearPreview();
			// (the bodywear try-on was left on you after closing the Locker on its Bodywear tab)
			net.veloclient.velo.client.cosmetics.wear.WearManager.clearPreview();
		});
	}

	// ---- Header (launcher look): Capes / Wings / Auras tabs, "Get more" to the Store ----

	/** The Locker's tabs: Skin is {@link VeloSkinsScreen} (same header, so it reads as one Locker). */
	/** How many kinds are built in; the ones after them come from {@link #EXTRA_TABS}. */
	private static final int LOCKER_BUILTIN = 10;

	public static String[] LOCKER_TABS = {"Skin", "Cloaks", "Wings", "Auras", "Name", "Emotes", "Kill FX", "Head", "Wear", "Badges"};
	/** The built-in tabs; extra ones (dev builds) come after them. */
	public static final int BUILT_IN_TABS = 10;

	/** A Locker tab added from outside the core (the dev build's Pets): its slot row and the screen it opens. */
	public record ExtraTab(String tab, String slotLabel, String icon, java.util.function.Supplier<String> value,
			java.util.function.Function<net.minecraft.client.gui.screen.Screen, net.minecraft.client.gui.screen.Screen> open) {
	}

	private static final java.util.List<ExtraTab> EXTRA_TABS = new java.util.ArrayList<>();

	/** Adds a tab after the built-in ones; returns its index. */
	public static int registerTab(ExtraTab tab) {
		EXTRA_TABS.add(tab);
		String[] tabs = java.util.Arrays.copyOf(LOCKER_TABS, LOCKER_TABS.length + 1);
		tabs[tabs.length - 1] = tab.tab();
		LOCKER_TABS = tabs;
		return tabs.length - 1;
	}
	/** The Emotes tab ({@link EmoteLockerScreen}: your emote wheel). */
	public static final int EMOTES_TAB = 5;
	/** The Kill FX tab ({@link KillFxLockerScreen}). */
	public static final int KILLFX_TAB = 6;
	/** The Badges tab ({@link BadgeLockerScreen}). */
	public static final int BADGES_TAB = 9;
	/** The Bodywear tab (hats, ears, glasses, watches, shoes, backpacks). */
	public static final int WEAR_TAB = 8;
	/** The Headwear tab (hats, ears, glasses, masks): the Bodywear tab's screen on the head slots. */
	public static final int HEADWEAR_TAB = 7;

	/** Opens the Locker on a tab: 0 Skin, 1 Capes, 2 Wings, 3 Auras, 4 Name (Velo+ Name Styles), 5 Emotes, 6 Kill FX, 7 Headwear, 8 Bodywear, 9 Badges. */
	public static net.minecraft.client.gui.screen.Screen open(net.minecraft.client.gui.screen.Screen parent, int tab) {
		if (tab >= BUILT_IN_TABS && tab - BUILT_IN_TABS < EXTRA_TABS.size()) {
			return EXTRA_TABS.get(tab - BUILT_IN_TABS).open().apply(parent);
		}
		if (tab == 0) {
			return new VeloSkinsScreen(parent);
		}
		if (tab == 4) {
			return new NameStyleScreen(parent);
		}
		if (tab == EMOTES_TAB) {
			return new EmoteLockerScreen(parent);
		}
		if (tab == KILLFX_TAB) {
			return new KillFxLockerScreen(parent);
		}
		if (tab == BADGES_TAB) {
			return new BadgeLockerScreen(parent);
		}
		CapeEquipScreen locker = new CapeEquipScreen(parent);
		locker.wingsTab = tab == 2;
		locker.aurasTab = tab == 3;
		locker.wearTab = tab == WEAR_TAB || tab == HEADWEAR_TAB;
		locker.showHeadwear(tab == HEADWEAR_TAB);
		return locker;
	}

	@Override
	protected String[] headerTabs() {
		// the kinds are the cards above the catalog now (launcher layout), not header tabs
		return new String[0];
	}

	@Override
	protected int headerTab() {
		return wearTab ? (headwearTab ? HEADWEAR_TAB : WEAR_TAB) : aurasTab ? 3 : wingsTab ? 2 : 1;
	}

	/** Headwear or Bodywear: which slots the wear tab lists. Moves to the group's first slot when coming from the other. */
	private void showHeadwear(boolean head) {
		headwearTab = head;
		if (net.veloclient.velo.client.cosmetics.wear.WearManager.headwear(wearSlot) != head) {
			for (String slot : net.veloclient.velo.client.cosmetics.wear.WearManager.SLOTS) {
				if (net.veloclient.velo.client.cosmetics.wear.WearManager.headwear(slot) == head) {
					wearSlot = slot;
					break;
				}
			}
			selectedWear = null;
		}
	}

	/** The launcher changed what you wear while this is open: picks follow the new equips, marks redraw. */
	@Override
	public void lockerChangedOutside() {
		selectedId = null;
		selectedWings = null;
		selectedAura = null;
		selectedWear = null;
		layoutContent();
	}

	@Override
	protected void selectHeaderTab(int index) {
		if (index == 0 || index == 4 || index == EMOTES_TAB || index == KILLFX_TAB || index == BADGES_TAB || index >= BUILT_IN_TABS) {
			this.client.setScreen(open(returnScreen(), index));
			return;
		}
		wingsTab = index == 2;
		aurasTab = index == 3;
		wearTab = index == WEAR_TAB || index == HEADWEAR_TAB;
		if (wearTab) {
			if (headwearTab != (index == HEADWEAR_TAB)) {
				net.veloclient.velo.client.cosmetics.wear.WearManager.clearPreview();
			}
			showHeadwear(index == HEADWEAR_TAB);
		}
		if (!wearTab) {
			net.veloclient.velo.client.cosmetics.wear.WearManager.clearPreview();
		}
		if (!wingsTab) {
			net.veloclient.velo.client.cosmetics.wings.WingsManager.clearPreview();
		}
		if (!aurasTab) {
			net.veloclient.velo.client.cosmetics.aura.AuraManager.clearPreview();
		}
		layoutContent();
	}

	/** Dev-only (screenshots): tries an item of this tab on, as a click on its tile would. */
	public void tryOnForTour(String id) {
		if (wearTab) {
			selectedWear = id;
		} else if (aurasTab) {
			selectedAura = id;
		} else if (wingsTab) {
			selectedWings = id;
		}
		layoutContent();
	}

	/** Dev-only (screenshot tour): switch tab. */
	public void showTabForTour(int index) {
		selectHeaderTab(index + 1);
	}

	private int getMoreX;
	private int getMoreW;

	/** The item you're trying on without owning it, or null. */
	private String tryingOn() {
		String id = wearTab ? selectedWear : aurasTab ? selectedAura : wingsTab ? selectedWings : null;
		if (id == null || id.isEmpty()) {
			return null;
		}
		boolean owned = wearTab ? net.veloclient.velo.client.cosmetics.wear.WearManager.owns(id)
				: aurasTab ? net.veloclient.velo.client.cosmetics.aura.AuraManager.owns(id) : net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(id);
		return owned ? null : id;
	}

	private int getMoreY() {
		return rightTop() - 6;
	}

	/** At the right end of the catalog's heading row: "Get more" (to the Store), or the item you're trying on with its price. */
	private void renderGetMore(DrawContext context, int mouseX, int mouseY) {
		String item = tryingOn();
		int price = item == null ? 0 : net.veloclient.velo.client.gui.store.StoreItems.price((wearTab ? net.veloclient.velo.client.cosmetics.wear.WearManager.ITEM_PREFIX
				: aurasTab ? net.veloclient.velo.client.cosmetics.aura.AuraManager.ITEM_PREFIX : net.veloclient.velo.client.cosmetics.wings.WingsManager.ITEM_PREFIX) + item);
		Text label = item == null ? MenuKit.ui("Get more") : MenuKit.uiBold("Get it");
		Text cost = MenuKit.uiBold(price > 0 ? String.format(java.util.Locale.ROOT, "%,d", price) : "");
		int labelW = this.textRenderer.getWidth(label);
		getMoreW = item == null ? 8 + 10 + 4 + labelW + 8 : 9 + labelW + (price > 0 ? 17 + this.textRenderer.getWidth(cost) : 0) + 9;
		getMoreX = rightX() + rightW() - getMoreW;
		int y = getMoreY();
		boolean hovered = MenuKit.inside(mouseX, mouseY, getMoreX, y, getMoreW, 18);
		if (item != null) {
			VeloDraw.fillRounded(context, getMoreX, y, getMoreW, 18, 6, MenuKit.accent());
			if (hovered) {
				VeloDraw.fillRounded(context, getMoreX, y, getMoreW, 18, 6, 0x22FFFFFF);
			}
			MenuKit.text(context, this.textRenderer, label, getMoreX + 9, y + 6, MenuKit.onAccent());
			if (price > 0) {
				net.veloclient.velo.client.gui.widget.StoreCard.coin(context, getMoreX + 9 + labelW + 9f, y + 9f, 4f);
				MenuKit.text(context, this.textRenderer, cost, getMoreX + 9 + labelW + 17, y + 6, MenuKit.onAccent());
			}
			return;
		}
		VeloDraw.fillRounded(context, getMoreX, y, getMoreW, 18, 6, net.veloclient.velo.client.gui.title.TitleKit.floating ? hovered ? 0xD0353844 : net.veloclient.velo.client.gui.title.TitleKit.SHEET : hovered ? 0x1AFFFFFF : 0x0DFFFFFF);
		VeloDraw.strokeRounded(context, getMoreX, y, getMoreW, 18, 6, hovered ? 0x38FFFFFF : 0x17FFFFFF);
		MenuKit.icon(context, "store", getMoreX + 8, y + 4, 10, hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
		MenuKit.text(context, this.textRenderer, label, getMoreX + 22, y + 6, hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
	}

	private boolean getMoreClick(double mouseX, double mouseY) {
		if (!MenuKit.inside((int) mouseX, (int) mouseY, getMoreX, getMoreY(), getMoreW, 18)) {
			return false;
		}
		String item = tryingOn();
		net.minecraft.client.gui.screen.Screen page = item == null ? null
				: wearTab ? net.veloclient.velo.client.cosmetics.wear.WearManager.type(item)
						.map(t -> (net.minecraft.client.gui.screen.Screen) new net.veloclient.velo.client.gui.store.WearDetailScreen(this, t)).orElse(null)
				: aurasTab ? net.veloclient.velo.client.cosmetics.aura.AuraManager.type(item)
						.map(t -> (net.minecraft.client.gui.screen.Screen) new net.veloclient.velo.client.gui.store.AuraDetailScreen(this, t)).orElse(null)
				: net.veloclient.velo.client.cosmetics.wings.WingsManager.type(item)
						.map(t -> (net.minecraft.client.gui.screen.Screen) new net.veloclient.velo.client.gui.store.WingDetailScreen(this, t)).orElse(null);
		this.client.setScreen(page != null ? page : new net.veloclient.velo.client.gui.store.StoreScreen(this));
		return true;
	}

	private void addTabs(int x) {
		// The tabs live in the window header now.
	}

	/** Height of the pinned wing settings block (heading + three slider rows). */
	private static final int SETTINGS_H = 20 + 3 * 24;

	/** The pair settings' height: a fourth row (its colour) for a recolourable pair. */
	private int settingsHeight() {
		return selectedWings != null && net.veloclient.velo.client.cosmetics.wings.WingRigs.recolorable(selectedWings) ? SETTINGS_H + 24 : SETTINGS_H;
	}
	private int regionTileW = TILE_WIDTH;
	private int regionTileH = TILE_TOTAL_HEIGHT;

	private void startTileRegion(int x, int y, int w, int h, int columns, int tileW) {
		scrollRegion = new VeloScrollRegion(x, y, w, Math.max(TILE_H, h));
		gridColumns = columns;
		regionTileW = tileW;
		regionTileH = TILE_H;
	}

	/** Right-click menus of the tiles on the page (rebuilt with it). */
	private final java.util.Map<Object, java.util.function.Supplier<java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry>>> menus =
			new java.util.HashMap<>();

	private void addTile(net.minecraft.client.gui.widget.ClickableWidget tile) {
		addSelectableChild(tile);
		scrollRegion.addRow(tile);
	}

	/** The item tiles' spots when some of them are the Store's: yours first, then a heading, then the Store's. Null = a plain grid. */
	private int[][] tileSpots;
	private int storeHeadingY;
	private int tilePageH;
	private static final int STORE_HEADING = 18;

	/** Places the tiles; the first {@code yours} of them are owned (or "None"), the others are the Store's and stand under their own heading. */
	private void finishTileRegion(int yours) {
		int count = scrollRegion.rowsSnapshot().size();
		// tiles a little taller or shorter than usual, so a whole row ends at the list's edge and no name is cut
		int room = scrollRegion.viewportHeight();
		int best = Integer.MAX_VALUE;
		for (int h = TILE_H - 8; h <= TILE_H + 14; h++) {
			int left = room;
			for (int n = 0; n < count; n += gridColumns) {
				int bottom = tileSpot(n, yours, h)[1] + h;
				if (bottom <= room) {
					left = room - bottom;
				}
			}
			int off = left * 4 + Math.abs(h - TILE_H);
			if (off < best) {
				best = off;
				regionTileH = h;
			}
		}
		tileSpots = new int[count][];
		int i = 0;
		for (var tile : scrollRegion.rowsSnapshot()) {
			tile.setHeight(regionTileH);
			tileSpots[i] = tileSpot(i, yours, regionTileH);
			i++;
		}
		storeHeadingY = yours < count ? tileSpot(yours, yours, regionTileH)[1] - STORE_HEADING + 5 : -1;
		tilePageH = count == 0 ? 0 : tileSpots[count - 1][1] + regionTileH;
		placeTiles();
	}

	/** Tile {@code i}'s {x, y from the page top}. */
	private int[] tileSpot(int i, int yours, int tileH) {
		boolean store = i >= yours;
		int n = store ? i - yours : i;
		int above = store ? (yours + gridColumns - 1) / gridColumns * (tileH + TILE_GAP) + STORE_HEADING : 0;
		return new int[] {scrollRegion.x() + n % gridColumns * (regionTileW + TILE_GAP), above + n / gridColumns * (tileH + TILE_GAP)};
	}

	private void placeTiles() {
		if (tileSpots != null) {
			scrollRegion.layoutPositioned(tileSpots, tilePageH);
		} else {
			scrollRegion.layoutGrid(gridColumns, regionTileW, regionTileH, TILE_GAP);
		}
	}

	private int showcaseX() {
		frame(contentX(), contentY(), contentWidth(), contentBottom());
		return stageX();
	}

	private int gridX() {
		frame(contentX(), contentY(), contentWidth(), contentBottom());
		return rightX();
	}

	/** The slot list: what you're wearing per slot; click one to open its tab. */
	private void renderSlots(DrawContext context, int mouseX, int mouseY) {
		drawSlots(context, this.textRenderer, contentX(), contentY(), headerTab(), mouseX, mouseY);
		drawLoadouts(context, this.textRenderer, contentX(), contentY(), contentBottom(), mouseX, mouseY);
	}

	// ---- 2026-11: the launcher's Locker layout, shared by every Locker tab (Skin, Emotes, Kill FX, Name style...) ----
	// Left: the 3D stage with the loadouts under it. Right: the kinds as a grid of slim cards on top, the catalog below.

	private static int frameX;
	private static int frameY;
	private static int frameW = 600;
	private static int frameBottom = 400;
	static final int KIND_COLS = 5;
	static final int KIND_H = 22;
	static final int KIND_GAP = 5;
	/** 2026-11-25 (launcher layout): the kinds as one vertical glass list between the stage and the catalog. */
	static final int KINDS_W = STAGE_COLUMN;
	static final int KIND_ROW = 24;
	static final int CATALOG_PAD = 10;

	/** Every Locker screen calls this with its content box before laying out or drawing. */
	public static void frame(int contentX, int contentY, int contentWidth, int contentBottom) {
		frameX = contentX;
		frameY = contentY;
		frameW = contentWidth;
		frameBottom = contentBottom;
		showcaseW = stageWidth(contentWidth);
	}

	/** The stage: the middle column, full height above the loadouts panel. */
	public static int stageX() {
		if (net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight()) {
			return frameX + frameW - KINDS_W - STAGE_GAP - showcaseW;
		}
		return kindsX() + KINDS_W + STAGE_GAP;
	}

	public static int stageBottom() {
		return frameBottom - loadoutBottomHeight() - STAGE_GAP;
	}

	/** The loadouts panel sized to its chips: {@code PADDING} of it is the window's own margin below the content. */
	public static int loadoutBottomHeight() {
		int rows = 1;
		var chips = loadoutRows(net.minecraft.client.MinecraftClient.getInstance().textRenderer);
		if (!chips.isEmpty()) {
			rows = chips.get(chips.size() - 1)[1] / (LOADOUT_H + 4) + 1;
		}
		// 10 above the title, 16 for the title line, the rows, 10 below
		return 10 + 16 + rows * LOADOUT_H + (rows - 1) * 4 + 10 - net.veloclient.velo.client.gui.window.VeloWindow.PADDING;
	}

	/** The kinds list, left of the stage. */
	public static int kindsX() {
		return net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight() ? frameX + frameW - KINDS_W : frameX;
	}

	/** The catalog panel (glass) right of the stage; {@link #rightX} is its content inside the padding. */
	public static int catalogX() {
		return net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight() ? frameX : stageX() + showcaseW + STAGE_GAP;
	}

	public static int rightX() {
		// beside the column the catalogue shares the window's panel, so it starts on the page title's line (as in the Store)
		return catalogX() + (net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight() ? 0 : CATALOG_PAD);
	}

	public static int rightW() {
		int end = net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight() ? stageX() - STAGE_GAP : frameX + frameW;
		return end - (net.veloclient.velo.client.gui.window.VeloWindow.columnOnRight() ? 0 : CATALOG_PAD) - rightX();
	}

	private static int kindCount() {
		return LOCKER_TABS.length;
	}

	/** Where the catalog starts: under the kind cards. */
	public static int rightTop() {
		return frameY + CATALOG_PAD;
	}

	private static final int KIND_SECTION = 13;

	/** The kinds in the launcher's groups; a negative entry is a heading in front of the next one. */
	private static int[] kindOrder() {
		java.util.List<Integer> on = new java.util.ArrayList<>(java.util.List.of(-1, 2, 1, 7, 8));
		java.util.List<Integer> more = new java.util.ArrayList<>();
		for (int i = 0; i < EXTRA_TABS.size(); i++) {
			(EXTRA_TABS.get(i).slotLabel().equalsIgnoreCase("shield") ? on : more).add(LOCKER_BUILTIN + i);
		}
		java.util.List<Integer> all = new java.util.ArrayList<>(on);
		all.addAll(java.util.List.of(-2, 3, 5, 6));
		if (!more.isEmpty()) {
			all.add(-3);
			all.addAll(more);
		}
		all.addAll(java.util.List.of(-4, 0, 4, BADGES_TAB));
		return all.stream().mapToInt(Integer::intValue).toArray();
	}

	private static final String[] KIND_SECTIONS = {"On you", "Effects", "More", "Profile"};

	private static int kindRowH() {
		int headings = EXTRA_TABS.stream().anyMatch(t -> !t.slotLabel().equalsIgnoreCase("shield")) ? 4 : 3;
		return Math.max(15, Math.min(KIND_ROW + 2, (frameBottom - frameY - 8 - headings * kindSection()) / Math.max(1, kindCount())));
	}

	/** The room a group heading takes; a crowded column keeps only a small gap and gives the rest to the rows. */
	private static int kindSection() {
		int headings = EXTRA_TABS.stream().anyMatch(t -> !t.slotLabel().equalsIgnoreCase("shield")) ? 4 : 3;
		return (frameBottom - frameY - 8 - headings * KIND_SECTION) / Math.max(1, kindCount()) < 21 ? 6 : KIND_SECTION;
	}

	private static int[] kindBox(int kind) {
		int y = frameY + 4;
		for (int at : kindOrder()) {
			if (at < 0) {
				y += kindSection();
			} else if (at == kind) {
				break;
			} else {
				y += kindRowH();
			}
		}
		if (net.veloclient.velo.client.gui.title.TitleKit.floating) {
			return new int[] {kindsX(), y, KINDS_W - 8, kindRowH() - 3};
		}
		return new int[] {kindsX() + 6, y, KINDS_W - 12, kindRowH() - 1};
	}

	/** The kinds (Skin, Cloak, Wings...) as the launcher's slim cards above the catalog. {@code x, y} are ignored (see {@link #frame}). */
	public static void drawSlots(DrawContext context, net.minecraft.client.font.TextRenderer font, int x, int y, int activeTab, int mouseX, int mouseY) {
		armorShown = false;
		net.veloclient.velo.client.gui.window.VeloWindow.unshifted(context, () -> {
			// the category column comes in with its sheet, from the right
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(net.veloclient.velo.client.gui.window.VeloWindow.columnPush(), 0f);
			drawSlotsInPlace(context, font, activeTab, mouseX, mouseY);
			context.getMatrices().popMatrix();
		});
	}

	private static String[][] kindRows() {
		String cape = CapeManager.equipped().map(CapeDefinition::name).orElse("None");
		String wingsId = net.veloclient.velo.client.cosmetics.wings.WingsManager.equippedId();
		String wings = wingsId == null ? "None" : net.veloclient.velo.client.cosmetics.wings.WingsManager.type(wingsId)
				.map(net.veloclient.velo.client.cosmetics.wings.WingsManager.WingType::name).orElse(wingsId);
		String auraId = net.veloclient.velo.client.cosmetics.aura.AuraManager.equippedId();
		String aura = auraId == null ? "None" : net.veloclient.velo.client.cosmetics.aura.AuraManager.type(auraId)
				.map(net.veloclient.velo.client.cosmetics.aura.AuraManager.AuraType::name).orElse(auraId);
		String skin = net.veloclient.velo.client.skins.SkinLibrary.equippedName();
		if (skin == null || skin.isEmpty()) {
			skin = net.veloclient.velo.client.gui.title.MenuInfo.username();
		}
		var nameStyle = net.veloclient.velo.client.namestyle.NameStyles.own();
		String name = net.veloclient.velo.client.namestyle.NameStyles.ownEnabled() ? nameStyle.effect().label : "None";
		int onWheel = 0;
		for (int i = 0; i < net.veloclient.velo.client.emotes.EmoteCatalog.SLOTS; i++) {
			if (net.veloclient.velo.client.emotes.EmoteCatalog.slot(i) != null) {
				onWheel++;
			}
		}
		String emotes = onWheel == 0 ? "None" : onWheel + " on your wheel";
		String killFx = net.veloclient.velo.client.cosmetics.killfx.KillFxManager.name(net.veloclient.velo.client.cosmetics.killfx.KillFxManager.equippedId());
		int wornCount = 0;
		int headCount = 0;
		for (String s : net.veloclient.velo.client.cosmetics.wear.WearManager.SLOTS) {
			if (net.veloclient.velo.client.cosmetics.wear.WearManager.equipped(s) != null) {
				if (net.veloclient.velo.client.cosmetics.wear.WearManager.headwear(s)) {
					headCount++;
				} else {
					wornCount++;
				}
			}
		}
		String wear = wornCount == 0 ? "None" : wornCount + (wornCount == 1 ? " item" : " items");
		String headwear = headCount == 0 ? "None" : headCount + (headCount == 1 ? " item" : " items");
		String[][] rows = {{"Skin", skin == null || skin.isEmpty() ? "Your skin" : skin, "skins"}, {"Cloaks", cape, "capes"},
				{"Wings", wings, "wings"}, {"Auras", aura, "bolt"}, {"Name style", name, "theme_editor"}, {"Emotes", emotes, "emotes"},
				{"Kill FX", killFx, "skull"}, {"Headwear", headwear, "hat"}, {"Bodywear", wear, "d_shirt"}, {"Badges", BadgeLockerScreen.wornNames(), "d_idcard"}};
		if (!EXTRA_TABS.isEmpty()) {
			String[][] all = java.util.Arrays.copyOf(rows, rows.length + EXTRA_TABS.size());
			for (int i = 0; i < EXTRA_TABS.size(); i++) {
				ExtraTab extra = EXTRA_TABS.get(i);
				all[rows.length + i] = new String[] {extra.tab(), extra.value().get(), extra.icon()};
			}
			rows = all;
		}
		return rows;
	}

	private static float kindPill;
	private static long kindPillAt;

	private static void drawSlotsInPlace(DrawContext context, net.minecraft.client.font.TextRenderer font, int activeTab, int mouseX, int mouseY) {
		String[][] rows = kindRows();
		String tip = null;
		// the kinds list and the catalog as two glass panels, like the launcher's Locker
		int panelH = frameBottom - frameY;
		int headingY = frameY + 4;
		for (int at : kindOrder()) {
			if (at < 0) {
				if (kindSection() < KIND_SECTION) {
					// no room for the words: the gap alone
				} else if (net.veloclient.velo.client.gui.title.TitleKit.floating) {
					net.veloclient.velo.client.gui.title.TitleKit.section(context, KIND_SECTIONS[-at - 1], kindsX(), headingY + 3, 255);
				} else {
					MenuKit.text(context, font, MenuKit.small(KIND_SECTIONS[-at - 1]), kindsX() + 14, headingY + 3, 0xFF8A8A90);
				}
				headingY += kindSection();
			} else {
				headingY += kindRowH();
			}
		}
		// the picked row glides from the category you came from (every category is its own screen)
		if (!net.veloclient.velo.client.gui.title.TitleKit.floating && activeTab >= 0 && activeTab < Math.min(rows.length, kindCount())) {
			int[] r = kindBox(activeTab);
			long now = System.nanoTime();
			float dt = (now - kindPillAt) / 1e9f;
			kindPill = dt > 0.4f ? r[1] : kindPill + (r[1] - kindPill) * (1f - (float) Math.exp(-Math.max(0f, dt) * 16f));
			kindPillAt = now;
			MenuKit.pickedRow(context, r[0], kindPill, r[2], r[3], 255);
		}
		for (int i = 0; i < rows.length && i < kindCount(); i++) {
			int[] r = kindBox(i);
			boolean active = activeTab == i;
			boolean hovered = MenuKit.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
			if (net.veloclient.velo.client.gui.title.TitleKit.floating) {
				net.veloclient.velo.client.gui.title.TitleKit.navRow(context, r, rows[i][2], rows[i][0], active, mouseX, mouseY, "kind:" + i, 255);
				if (hovered) {
					tip = rows[i][1];
				}
				continue;
			}
			float t = MenuKit.hover("kindrow:" + i, hovered && !active);
			if (!active) {
				MenuKit.glassRow(context, r[0], r[1], r[2], r[3], t);
			}
			boolean none = rows[i][1].equals("None");
			int ink = active ? MenuKit.onAccent() : net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(
					net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(none ? MenuKit.TEXT_3 : 0xFFC8C2C3, none ? 0xFFBDB7B9 : 0xFFF4F1F1), MenuKit.TEXT, t);
			MenuKit.icon(context, rows[i][2], r[0] + 8, r[1] + (r[3] - 12) / 2, 12, ink);
			MenuKit.text(context, font, MenuKit.fit(font, MenuKit.uiBold(rows[i][0]), r[2] - 30), r[0] + 26, r[1] + (r[3] - 8) / 2 + 1, ink);
			if (hovered) {
				tip = rows[i][1];
			}
		}
		if (tip != null) {
			// what's worn in that slot, as the launcher's tooltip
			Text t = MenuKit.ui(tip);
			int tw = MenuKit.width(font, t) + 12;
			int tx = Math.min(mouseX + 8, frameX + frameW - tw);
			int ty = mouseY + 12;
			VeloDraw.fillRounded(context, tx, ty, tw, 16, 4, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xF018191B, 0xF0141418));
			VeloDraw.strokeRounded(context, tx, ty, tw, 16, 4, 0x22FFFFFF);
			MenuKit.text(context, font, t, tx + 6, ty + 5, MenuKit.TEXT);
		}
	}

	// ---- Loadouts (whole looks, shared with the launcher's Locker): a panel of chips under the stage ----

	static final int LOADOUT_H = 16;

	/** Chip boxes {x, y, w, h, index} for the looks that fit, then the "+ Save current" chip (index -1). */
	private static java.util.List<int[]> loadoutChips(net.minecraft.client.font.TextRenderer font) {
		var out = loadoutRows(font);
		int top = stageBottom() + STAGE_GAP + 26;
		for (int[] c : out) {
			c[1] += top;
		}
		return out;
	}

	/** The chips with y counted from the first row; at most three rows. The panel is inset 2 from the stage. */
	private static java.util.List<int[]> loadoutRows(net.minecraft.client.font.TextRenderer font) {
		var looks = net.veloclient.velo.client.cosmetics.Loadouts.all();
		java.util.List<int[]> out = new java.util.ArrayList<>();
		int left = stageX() + 12;
		int right = stageX() + showcaseW() - 12;
		int x = left;
		int y = 0;
		for (int i = 0; i <= looks.size(); i++) {
			String label = i < looks.size() ? looks.get(i).name() : "+ Save current";
			int w = Math.min(right - left, MenuKit.width(font, MenuKit.uiBold(label)) + 14);
			if (x + w > right && x > left) {
				x = left;
				y += LOADOUT_H + 4;
			}
			if (y > 2 * (LOADOUT_H + 4)) {
				break;
			}
			out.add(new int[] {x, y, w, LOADOUT_H, i < looks.size() ? i : -1});
			x += w + 4;
		}
		return out;
	}

	/** The stage's top-left switch: "Armor" on/off for the preview (launcher's Full look / Cloak only spot). */
	private static int[] armorBox(net.minecraft.client.font.TextRenderer font) {
		int w = MenuKit.width(font, MenuKit.uiBold("Armor")) + 30;
		// right of the item's name at the bottom of the stage (top-left sat under the name tag, bottom-left on the buttons)
		return new int[] {stageX() + showcaseW() - 8 - w, stageBottom() - armorDrop, w, 18};
	}

	private static boolean armorShown;

	/** Drawn by the Locker tabs that show your player (after their stage), so it sits on top. */
	public static void drawArmorToggle(DrawContext context, net.minecraft.client.font.TextRenderer font, int mouseX, int mouseY) {
		armorShown = true;
		armorDrop = 67;
		drawArmorBox(context, font, mouseX, mouseY);
	}

	/** How far above the stage's bottom edge the Armor switch sits (higher on pages with buttons down there). */
	private static int armorDrop = 67;

	private static void drawArmorBox(DrawContext context, net.minecraft.client.font.TextRenderer font, int mouseX, int mouseY) {
		int[] r = armorBox(font);
		boolean on = !net.veloclient.velo.client.gui.widget.EntityPreviewWidget.hideArmor;
		boolean hovered = MenuKit.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
		VeloDraw.fillRounded(context, r[0], r[1], r[2], r[3], 9, 0xC014161C);   // it stands over the world: the sky is bright
		VeloDraw.fillRounded(context, r[0], r[1], r[2], r[3], 9, hovered ? net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF2B2C30, 0x24FFFFFF) : net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF212225, 0x14FFFFFF));
		MenuKit.text(context, font, MenuKit.uiBold("Armor"), r[0] + 8, r[1] + (r[3] - MenuKit.CAP_UI) / 2, on ? MenuKit.TEXT : 0xFF8E8384);
		net.veloclient.velo.client.gui.widget.VeloToggle.drawSwitch(context, r[0] + r[2] - 20, r[1] + 5, 14, 8, on ? 1f : 0f, hovered ? 1f : 0f);
	}

	private static boolean armorToggleClick(double mouseX, double mouseY) {
		if (!armorShown) {
			return false;
		}
		int[] r = armorBox(net.minecraft.client.MinecraftClient.getInstance().textRenderer);
		if (MenuKit.inside((int) mouseX, (int) mouseY, r[0], r[1], r[2], r[3])) {
			net.veloclient.velo.client.gui.widget.EntityPreviewWidget.hideArmor = !net.veloclient.velo.client.gui.widget.EntityPreviewWidget.hideArmor;
			net.veloclient.velo.client.sound.VeloUiSounds.toggle(!net.veloclient.velo.client.gui.widget.EntityPreviewWidget.hideArmor);
			return true;
		}
		return false;
	}

	public static void drawLoadouts(DrawContext context, net.minecraft.client.font.TextRenderer font, int x, int y, int bottom, int mouseX, int mouseY) {
		var looks = net.veloclient.velo.client.cosmetics.Loadouts.all();
		int px = stageX();
		int py = stageBottom() + STAGE_GAP;
		// In game the shell draws the bottom panel (it splits out of the window); over the title's place we do.
		if (net.veloclient.velo.client.gui.title.TitleKit.floating || net.veloclient.velo.client.gui.window.MenuScene.available()) {
			VeloDraw.fillRounded(context, px, py, showcaseW(), frameBottom + PADDING - py, 8, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF121315, 0x8C14161C));
		}
		MenuKit.text(context, font, MenuKit.uiBold("Loadouts"), px + 12, py + 10, MenuKit.TEXT);
		for (int[] c : loadoutChips(font)) {
			boolean hovered = MenuKit.inside(mouseX, mouseY, c[0], c[1], c[2], c[3]);
			boolean worn = c[4] >= 0 && looks.get(c[4]).isWorn();
			String label = c[4] >= 0 ? looks.get(c[4]).name() : "+ Save current";
			VeloDraw.fillRounded(context, c[0], c[1], c[2], c[3], 8, worn ? net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF323337, 0x30FFFFFF) : hovered ? net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF26272B, 0x1CFFFFFF) : 0x00000000);
			VeloDraw.strokeRounded(context, c[0], c[1], c[2], c[3], 8, worn ? VeloUi.withAlpha(MenuKit.accent(), 0x90) : hovered ? 0x30FFFFFF : 0x1CFFFFFF);
			MenuKit.text(context, font, MenuKit.fit(font, MenuKit.uiBold(label), c[2] - 12), c[0] + 7, c[1] + (c[3] - MenuKit.CAP_UI) / 2, worn || hovered ? MenuKit.TEXT : MenuKit.TEXT_2);
		}
	}

	/** What the last loadout click did ("Wearing Purple", "Couldn't put on: ..."), for the screen's status line. */
	static String loadoutMessage = "";

	/** A click on the loadouts: wear (left), update (right), delete (middle click) or save. True if it was one. */
	public static boolean loadoutClick(double mouseX, double mouseY, int button, int x, int y, int bottom) {
		if (armorToggleClick(mouseX, mouseY)) {
			return true;
		}
		var looks = net.veloclient.velo.client.cosmetics.Loadouts.all();
		for (int[] c : loadoutChips(net.minecraft.client.MinecraftClient.getInstance().textRenderer)) {
			if (!MenuKit.inside((int) mouseX, (int) mouseY, c[0], c[1], c[2], c[3])) {
				continue;
			}
			if (c[4] < 0) {
				loadoutMessage = "Saved \"" + net.veloclient.velo.client.cosmetics.Loadouts.saveCurrent() + "\"";
				return true;
			}
			var look = looks.get(c[4]);
			if (button == net.veloclient.velo.client.util.Keys.MOUSE_RIGHT) {
				net.veloclient.velo.client.cosmetics.Loadouts.update(look.name());
				loadoutMessage = "Updated \"" + look.name() + "\"";
			} else if (button == net.veloclient.velo.client.util.Keys.MOUSE_MIDDLE) {
				net.veloclient.velo.client.cosmetics.Loadouts.delete(look.name());
				loadoutMessage = "Deleted \"" + look.name() + "\"";
			} else {
				var missing = net.veloclient.velo.client.cosmetics.Loadouts.wear(look);
				loadoutMessage = missing.isEmpty() ? "Wearing \"" + look.name() + "\"" : "Couldn't put on: " + String.join(", ", missing);
			}
			return true;
		}
		return false;
	}

	/** Which kind card is under the mouse (-1 = none). {@code x, y} are ignored (see {@link #frame}). */
	public static int slotAt(int mouseX, int mouseY, int x, int y) {
		for (int i = 0; i < kindCount(); i++) {
			int[] r = kindBox(i);
			if (MenuKit.inside(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
				net.veloclient.velo.client.gui.window.VeloWindow.noteSlotClick();
				return i;
			}
		}
		return -1;
	}

	/** The stage behind the live preview. */
	private void renderStage(DrawContext context) {
		int x = showcaseX();
		int y = contentY();
		int h = stageBottom() - y;
		// launcher stage: the same flat dark panel as the columns beside it
		VeloDraw.fillRounded(context, x, y, showcaseW(), h, 8, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(0xFF121315, 0x12FFFFFF));
		VeloDraw.strokeRounded(context, x, y, showcaseW(), h, 8, 0x10FFFFFF);
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		frame(contentX(), contentY(), contentWidth(), contentBottom());
		boolean live = liveStage();
		if (!live) {
			renderStage(context);
		}
		renderSlots(context, mouseX, mouseY);
		if (!live) {
			armorShown = true;
			armorDrop = 24;
			drawArmorBox(context, this.textRenderer, mouseX, mouseY);
		}
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
		if (net.veloclient.velo.client.gui.widget.VeloContextMenu.click(this, click.x(), click.y())) {
			return true;
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && getMoreClick(click.x(), click.y())) {
			return true;
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_RIGHT && scrollRegion != null) {
			for (var row : scrollRegion.rowsSnapshot()) {
				var menu = menus.get(row);
				if (menu != null && row.isMouseOver(click.x(), click.y())) {
					net.veloclient.velo.client.gui.widget.VeloContextMenu.open(this, click.x(), click.y(), menu.get());
					return true;
				}
			}
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && cloakControlsClick(click.x(), click.y())) {
			return true;
		}
		if (loadoutClick(click.x(), click.y(), click.button(), contentX(), contentY(), contentBottom())) {
			// Show the look just put on, not what was being browsed.
			selectedId = null;
			selectedWings = null;
			selectedAura = null;
			status = Text.literal(loadoutMessage);
			layoutContent();
			return true;
		}
		int slot = slotAt((int) click.x(), (int) click.y(), contentX(), contentY());
		if (slot >= 0) {
			if (slot != headerTab()) {
				selectHeaderTab(slot);
				restartPageIn();
			}
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	/**
	 * The Bodywear tab: pick a slot, then an item (tried on at once); put it on, take it off or buy it; a colour slider
	 * for recolourable items you own. Every slot is worn at the same time.
	 */
	private void layoutWear() {
		String equipped = net.veloclient.velo.client.cosmetics.wear.WearManager.equipped(wearSlot);
		if (selectedWear == null) {
			selectedWear = equipped == null ? "" : equipped;
		}
		net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview(wearSlot, selectedWear.isEmpty() ? null : selectedWear);
		int showcaseX = showcaseX();
		addStagePreview(showcaseX);
		boolean isEquipped = selectedWear.isEmpty() ? equipped == null : selectedWear.equals(equipped);
		boolean owned = selectedWear.isEmpty() || net.veloclient.velo.client.cosmetics.wear.WearManager.owns(selectedWear);
		var selectedType = net.veloclient.velo.client.cosmetics.wear.WearManager.type(selectedWear);
		VeloButton equip = new VeloButton(showcaseX + 8, stageBottom() - 28, showcaseW() - 16, 20,
				Text.literal(selectedWear.isEmpty() ? (equipped == null ? "Nothing here" : "Take it off") : isEquipped ? "Take it off"
						: owned ? "Wear it" : "Get in the Store"), b -> {
					if (!owned) {
						selectedType.ifPresent(t -> this.client.setScreen(new net.veloclient.velo.client.gui.store.WearDetailScreen(this, t)));
						return;
					}
					if (selectedWear.isEmpty() || isEquipped) {
						net.veloclient.velo.client.cosmetics.wear.WearManager.equip(wearSlot, null);
						selectedWear = "";
						status = Text.literal("Taken off");
					} else {
						net.veloclient.velo.client.cosmetics.wear.WearManager.equip(wearSlot, selectedWear);
						status = Text.literal("Wearing " + selectedType.map(net.veloclient.velo.client.cosmetics.wear.WearManager.WearType::name).orElse(selectedWear));
					}
					layoutContent();
				});
		if (!isEquipped && !selectedWear.isEmpty()) {
			equip.primary();
		}
		// launcher-style: no Equip button - one click on a tile wears it, right click has the rest

		int gridX = rightX();
		int listWidth = rightW();
		addTabs(gridX);
		// The slots as one row of tabs: they share what the names leave over, so none of them wraps.
		int y = rightTop() + 20;
		String[] labels = {"Head", "Ears", "Face", "Masks", "Bands", "Neck", "Hands", "Feet", "Foot FX", "Back"};
		java.util.List<Integer> slots = new java.util.ArrayList<>();
		int names = 0;
		for (int i = 0; i < labels.length; i++) {
			if (net.veloclient.velo.client.cosmetics.wear.WearManager.headwear(net.veloclient.velo.client.cosmetics.wear.WearManager.SLOTS.get(i)) == headwearTab) {
				slots.add(i);
				names += this.textRenderer.getWidth(labels[i]);
			}
		}
		int pad = Math.max(2, Math.min(12, (listWidth - names) / Math.max(1, slots.size())));
		int chipX = gridX;
		for (int i : slots) {
			String slot = net.veloclient.velo.client.cosmetics.wear.WearManager.SLOTS.get(i);
			int w = this.textRenderer.getWidth(labels[i]) + pad;
			VeloButton chip = new VeloButton(chipX, y, w, 16, Text.literal(labels[i]), b -> {
				wearSlot = slot;
				selectedWear = null;
				layoutContent();
			});
			chip.tab(slot.equals(wearSlot));
			addDrawableChild(chip);
			chipX += w;
		}
		y += 24;
		int columns = Math.max(3, (listWidth + 8) / 128);
		int tileW = (listWidth - 6 - (columns - 1) * 8) / columns;
		java.util.List<String[]> tiles = new java.util.ArrayList<>();
		tiles.add(new String[] {"", "None"});
		java.util.List<net.veloclient.velo.client.cosmetics.wear.WearManager.WearType> items = new java.util.ArrayList<>();
		for (var type : net.veloclient.velo.client.cosmetics.wear.WearManager.all()) {
			if (type.slot().equals(wearSlot) && (net.veloclient.velo.client.cosmetics.wear.WearManager.owns(type.id()) || type.inStore())) {
				items.add(type);
			}
		}
		// Owned first, then the Store's.
		items.sort(java.util.Comparator.comparing((net.veloclient.velo.client.cosmetics.wear.WearManager.WearType type) ->
				!net.veloclient.velo.client.cosmetics.wear.WearManager.owns(type.id())).thenComparing(net.veloclient.velo.client.cosmetics.wear.WearManager.WearType::name));
		for (var type : items) {
			tiles.add(new String[] {type.id(), type.name()});
		}
		boolean tintable = !selectedWear.isEmpty() && owned && selectedType.map(net.veloclient.velo.client.cosmetics.wear.WearManager.WearType::tintable).orElse(false);
		boolean height = !selectedWear.isEmpty() && owned && net.veloclient.velo.client.cosmetics.wear.WearManager.adjustable(wearSlot);
		boolean depth = height && net.veloclient.velo.client.cosmetics.wear.WearManager.depthAdjustable(wearSlot);
		int settingsTop = contentBottom() - (tintable ? 8 + net.veloclient.velo.client.gui.widget.VeloColorSwatches.heightFor(listWidth) : 0) - (height ? 26 : 0);
		startTileRegion(gridX, y, listWidth, settingsTop - 10 - y, columns, tileW);
		for (String[] tile : tiles) {
			String id = tile[0];
			boolean tileOwned = id.isEmpty() || net.veloclient.velo.client.cosmetics.wear.WearManager.owns(id);
			var wearTile = new net.veloclient.velo.client.gui.widget.VeloCosmeticTile(0, 0, tileW, TILE_H, net.veloclient.velo.client.gui.widget.VeloCosmeticTile.Kind.WEAR, id,
					tile[1], id.equals(selectedWear), id.equals(equipped == null ? "" : equipped), tileOwned, () -> {
						// one click: wear it (None takes the slot off); not yours yet = just try it on
						selectedWear = id;
						if (tileOwned) {
							net.veloclient.velo.client.cosmetics.wear.WearManager.equip(wearSlot, id.isEmpty() ? null : id);
							status = Text.literal(id.isEmpty() ? "Taken off" : "Wearing " + tile[1]);
						}
						layoutContent();
					});
			addTile(wearTile);
			String slotNow = wearSlot;
			menus.put(wearTile, () -> {
				java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry> menuItems = new java.util.ArrayList<>();
				boolean on = id.equals(equipped == null ? "" : equipped);
				if (id.isEmpty()) {
					return menuItems;
				}
				if (tileOwned) {
					menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(on ? "Take it off" : "Wear it", false, () -> {
						net.veloclient.velo.client.cosmetics.wear.WearManager.equip(slotNow, on ? null : id);
						selectedWear = on ? "" : id;
						layoutContent();
					}));
				} else {
					net.veloclient.velo.client.cosmetics.wear.WearManager.type(id).ifPresent(t -> menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Get it in the Store", false,
							() -> this.client.setScreen(new net.veloclient.velo.client.gui.store.WearDetailScreen(this, t)))));
				}
				return menuItems;
			});
		}
		finishTileRegion((int) tiles.stream().filter(t -> t[0].isEmpty() || net.veloclient.velo.client.cosmetics.wear.WearManager.owns(t[0])).count());
		if (tintable) {
			String id = selectedWear;
			// Colour: its own, a quick pick or any colour from the picker.
			addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloColorSwatches(gridX, settingsTop + 4, listWidth,
					() -> net.veloclient.velo.client.cosmetics.wear.WearManager.color(id),
					code -> net.veloclient.velo.client.cosmetics.wear.WearManager.setColor(id, code)));
		}
		if (height) {
			if (depth) {
				int half = (listWidth - 8) / 2;
				addDrawableChild(heightSlider(gridX, contentBottom() - 20, half, selectedWear));
				addDrawableChild(depthSlider(gridX + half + 8, contentBottom() - 20, listWidth - half - 8, selectedWear));
			} else {
				addDrawableChild(heightSlider(gridX, contentBottom() - 20, listWidth, selectedWear));
			}
		}
	}

	/** Glasses and masks: how far out from the face, in quarter pixels. */
	public static net.veloclient.velo.client.gui.widget.VeloSlider depthSlider(int x, int y, int width, String id) {
		int max = net.veloclient.velo.client.cosmetics.wear.WearManager.MAX_OFFSET;
		return new net.veloclient.velo.client.gui.widget.VeloSlider(x, y, width, 20, "Distance", -max / 4.0, max / 4.0,
				() -> net.veloclient.velo.client.cosmetics.wear.WearManager.depth(id) / 4.0,
				v -> net.veloclient.velo.client.cosmetics.wear.WearManager.setDepth(id, (int) Math.round(v * 4)),
				v -> Math.round(v * 4) / 4.0, v -> v == 0 ? "As made" : (v > 0 ? "+" : "") + v + " px");
	}

	/** Glasses, masks and back items: how high they sit, in quarter pixels. */
	public static net.veloclient.velo.client.gui.widget.VeloSlider heightSlider(int x, int y, int width, String id) {
		int max = net.veloclient.velo.client.cosmetics.wear.WearManager.MAX_OFFSET;
		return new net.veloclient.velo.client.gui.widget.VeloSlider(x, y, width, 20, "Height", -max / 4.0, max / 4.0,
				() -> -net.veloclient.velo.client.cosmetics.wear.WearManager.offset(id) / 4.0,
				v -> net.veloclient.velo.client.cosmetics.wear.WearManager.setOffset(id, (int) -Math.round(v * 4)),
				v -> Math.round(v * 4) / 4.0, v -> v == 0 ? "As made" : (v > 0 ? "+" : "") + v + " px");
	}

	/** The Auras tab: pick one (shown on you right away), equip it; Customize opens its settings. */
	private void layoutAuras() {
		String equipped = net.veloclient.velo.client.cosmetics.aura.AuraManager.equippedId();
		if (selectedAura == null) {
			selectedAura = equipped == null ? "" : equipped;
		}
		net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(selectedAura.isEmpty() ? null : selectedAura);
		int showcaseX = showcaseX();
		addStagePreview(showcaseX);
		boolean isEquipped = selectedAura.isEmpty() ? equipped == null : selectedAura.equals(equipped);
		boolean owned = selectedAura.isEmpty() || net.veloclient.velo.client.cosmetics.aura.AuraManager.owns(selectedAura);
		VeloButton equip = new VeloButton(showcaseX + 8, stageBottom() - 28, showcaseW() - 16, 20,
				Text.literal(selectedAura.isEmpty() ? (equipped == null ? "No aura" : "Take aura off") : isEquipped ? "Unequip"
						: owned ? "Equip" : "Get in the Store"), b -> {
					var type = net.veloclient.velo.client.cosmetics.aura.AuraManager.type(selectedAura);
					if (!owned) {
						type.ifPresent(t -> this.client.setScreen(new net.veloclient.velo.client.gui.store.AuraDetailScreen(this, t)));
						return;
					}
					if (selectedAura.isEmpty() || isEquipped) {
						net.veloclient.velo.client.cosmetics.aura.AuraManager.equip(null);
						selectedAura = "";
						status = Text.literal("Aura off");
					} else {
						net.veloclient.velo.client.cosmetics.aura.AuraManager.equip(selectedAura);
						status = Text.literal("Equipped " + type.map(net.veloclient.velo.client.cosmetics.aura.AuraManager.AuraType::name).orElse(selectedAura));
					}
					layoutContent();
				});
		if (!isEquipped && !selectedAura.isEmpty()) {
			equip.primary();
		}
		// launcher-style: no Equip button - one click on a tile wears it, right click has the rest

		int gridX = rightX();
		int listWidth = rightW();
		addTabs(gridX);
		int y = rightTop() + 20;
		int columns = Math.max(3, (listWidth + 8) / 128);
		int tileW = (listWidth - 6 - (columns - 1) * 8) / columns;
		java.util.List<String[]> tiles = new java.util.ArrayList<>();
		tiles.add(new String[] {"", "None"});
		for (var type : net.veloclient.velo.client.cosmetics.aura.AuraManager.catalog()) {
			if (net.veloclient.velo.client.cosmetics.aura.AuraManager.owns(type.id()) || type.inStore()) {
				tiles.add(new String[] {type.id(), type.name()});
			}
		}
		startTileRegion(gridX, y, listWidth, contentBottom() - y, columns, tileW);
		for (int i = 0; i < tiles.size(); i++) {
			String id = tiles.get(i)[0];
			boolean tileOwned = id.isEmpty() || net.veloclient.velo.client.cosmetics.aura.AuraManager.owns(id);
			String auraName = tiles.get(i)[1];
			var auraTile = new net.veloclient.velo.client.gui.widget.VeloCosmeticTile(0, 0, tileW, TILE_H, net.veloclient.velo.client.gui.widget.VeloCosmeticTile.Kind.AURA, id,
					auraName, id.equals(selectedAura), id.equals(equipped == null ? "" : equipped), tileOwned, () -> {
						selectedAura = id;
						if (tileOwned) {
							net.veloclient.velo.client.cosmetics.aura.AuraManager.equip(id.isEmpty() ? null : id);
							status = Text.literal(id.isEmpty() ? "Aura off" : "Equipped " + auraName);
						}
						layoutContent();
					});
			addTile(auraTile);
			menus.put(auraTile, () -> {
				java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry> menuItems = new java.util.ArrayList<>();
				if (id.isEmpty()) {
					return menuItems;
				}
				var type = net.veloclient.velo.client.cosmetics.aura.AuraManager.type(id);
				boolean on = id.equals(equipped == null ? "" : equipped);
				if (tileOwned) {
					menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(on ? "Take it off" : "Equip", false, () -> {
						net.veloclient.velo.client.cosmetics.aura.AuraManager.equip(on ? null : id);
						selectedAura = on ? "" : id;
						layoutContent();
					}));
					type.ifPresent(t -> menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Customize (size, speed, colour)", false,
							() -> this.client.setScreen(new net.veloclient.velo.client.gui.store.AuraDetailScreen(this, t)))));
				} else {
					type.ifPresent(t -> menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Get it in the Store", false,
							() -> this.client.setScreen(new net.veloclient.velo.client.gui.store.AuraDetailScreen(this, t)))));
				}
				return menuItems;
			});
		}
		finishTileRegion((int) tiles.stream().filter(t -> t[0].isEmpty() || net.veloclient.velo.client.cosmetics.aura.AuraManager.owns(t[0])).count());
		// Customize lives in the right-click menu now (no extra button under the grid).
	}

	/** The Wings tab: pick a pair (shown on you right away), equip it, and tune how you wear it. */
	private void layoutWings() {
		String equipped = net.veloclient.velo.client.cosmetics.wings.WingsManager.equippedId();
		if (selectedWings == null) {
			selectedWings = equipped == null ? "" : equipped;
		}
		net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(selectedWings.isEmpty() ? null : selectedWings);
		int showcaseX = showcaseX();
		addStagePreview(showcaseX);
		boolean isEquipped = selectedWings.isEmpty() ? equipped == null : selectedWings.equals(equipped);
		boolean owned = selectedWings.isEmpty() || net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(selectedWings);
		VeloButton equip = new VeloButton(showcaseX + 8, stageBottom() - 28, showcaseW() - 16, 20,
				Text.literal(selectedWings.isEmpty() ? (equipped == null ? "No wings" : "Take wings off") : isEquipped ? "Unequip"
						: owned ? "Equip" : "Get in the Store"), b -> {
					if (!owned) {
						net.veloclient.velo.client.cosmetics.wings.WingsManager.type(selectedWings).ifPresent(type ->
								this.client.setScreen(new net.veloclient.velo.client.gui.store.WingDetailScreen(this, type)));
						return;
					}
					if (selectedWings.isEmpty() || isEquipped) {
						net.veloclient.velo.client.cosmetics.wings.WingsManager.equip(null);
						selectedWings = "";
						status = Text.literal("Wings off");
					} else {
						net.veloclient.velo.client.cosmetics.wings.WingsManager.equip(selectedWings);
						status = Text.literal("Equipped " + net.veloclient.velo.client.cosmetics.wings.WingsManager.type(selectedWings)
								.map(net.veloclient.velo.client.cosmetics.wings.WingsManager.WingType::name).orElse(selectedWings));
					}
					layoutContent();
				});
		if (!isEquipped && !selectedWings.isEmpty()) {
			equip.primary();
		}
		// launcher-style: no Equip button - one click on a tile wears it, right click has the rest

		int gridX = rightX();
		int listWidth = rightW();
		addTabs(gridX);
		int y = rightTop() + 20;
		int columns = Math.max(3, (listWidth + 8) / 128);
		int tileW = (listWidth - 6 - (columns - 1) * 8) / columns;
		java.util.List<String[]> tiles = new java.util.ArrayList<>();
		tiles.add(new String[] {"", "None"});
		// What you own first, then what the Store sells (to try on).
		var wingTypes = net.veloclient.velo.client.cosmetics.wings.WingsManager.catalog();
		for (var type : wingTypes) {
			if (net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(type.id())) {
				tiles.add(new String[] {type.id(), type.name()});
			}
		}
		for (var type : wingTypes) {
			if (type.inStore() && !net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(type.id())) {
				tiles.add(new String[] {type.id(), type.name()});
			}
		}
		// The pair's settings stay pinned under the grid (the grid scrolls), so nothing runs out of the window.
		int settingsTop = contentBottom() - settingsHeight();
		startTileRegion(gridX, y, listWidth, settingsTop - 10 - y, columns, tileW);
		for (int i = 0; i < tiles.size(); i++) {
			String id = tiles.get(i)[0];
			boolean tileOwned = id.isEmpty() || net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(id);
			String wingName = tiles.get(i)[1];
			var wingTile = new net.veloclient.velo.client.gui.widget.VeloCosmeticTile(0, 0, tileW, TILE_H, net.veloclient.velo.client.gui.widget.VeloCosmeticTile.Kind.WINGS, id,
					wingName, id.equals(selectedWings), id.equals(equipped == null ? "" : equipped), tileOwned, () -> {
						selectedWings = id;
						if (tileOwned) {
							net.veloclient.velo.client.cosmetics.wings.WingsManager.equip(id.isEmpty() ? null : id);
							status = Text.literal(id.isEmpty() ? "Wings off" : "Equipped " + wingName);
						}
						layoutContent();
					});
			addTile(wingTile);
			menus.put(wingTile, () -> {
				java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry> menuItems = new java.util.ArrayList<>();
				if (id.isEmpty()) {
					return menuItems;
				}
				boolean on = id.equals(equipped == null ? "" : equipped);
				if (tileOwned) {
					menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(on ? "Take them off" : "Equip", false, () -> {
						net.veloclient.velo.client.cosmetics.wings.WingsManager.equip(on ? null : id);
						selectedWings = on ? "" : id;
						layoutContent();
					}));
				} else {
					net.veloclient.velo.client.cosmetics.wings.WingsManager.type(id).ifPresent(t -> menuItems.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Get them in the Store", false,
							() -> this.client.setScreen(new net.veloclient.velo.client.gui.store.WingDetailScreen(this, t)))));
				}
				return menuItems;
			});
		}
		finishTileRegion((int) tiles.stream().filter(t -> t[0].isEmpty() || net.veloclient.velo.client.cosmetics.wings.WingsManager.owns(t[0])).count());
		y = settingsTop + 20;
		int half = (listWidth - 12) / 2;
		java.util.List<Object[]> sliders = java.util.List.of(
				new Object[] {"Size", 0.4, 2.0, 0, (java.util.function.DoubleFunction<String>) v -> Math.round(v * 100) + "%"},
				new Object[] {"Height", -0.5, 0.5, 1, (java.util.function.DoubleFunction<String>) v -> String.format(java.util.Locale.ROOT, "%+d px", Math.round(v * 16))},
				new Object[] {"Distance", -0.2, 0.5, 2, (java.util.function.DoubleFunction<String>) v -> String.format(java.util.Locale.ROOT, "%+d px", Math.round(v * 16))},
				new Object[] {"Spread", -30.0, 60.0, 3, (java.util.function.DoubleFunction<String>) v -> Math.round(v) + "°"},
				new Object[] {"Flap speed", 0.25, 3.0, 4, (java.util.function.DoubleFunction<String>) v -> Math.round(v * 100) + "%"},
				new Object[] {"Flap strength", 0.0, 2.0, 5, (java.util.function.DoubleFunction<String>) v -> Math.round(v * 100) + "%"});
		for (int i = 0; i < sliders.size(); i++) {
			Object[] row = sliders.get(i);
			int field = (int) row[3];
			@SuppressWarnings("unchecked")
			java.util.function.DoubleFunction<String> format = (java.util.function.DoubleFunction<String>) row[4];
			addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloSlider(gridX + (i % 2) * (half + 12), y + (i / 2) * 24, half, 20,
					(String) row[0], (double) row[1], (double) row[2], () -> wingSetting(field),
					v -> setWingSetting(field, (float) v), v -> Math.round(v * 100) / 100.0, format));
		}
		if (net.veloclient.velo.client.cosmetics.wings.WingRigs.recolorable(selectedWings)) {
			// Colour: the hues round the wheel, then white, then a cycling rainbow.
			// Pairs with their own colour (grey art) start the slider at "Own".
			boolean own = net.veloclient.velo.client.cosmetics.wings.WingRigs.ownTint(selectedWings) >= 0;
			addDrawableChild(new net.veloclient.velo.client.gui.widget.VeloSlider(gridX, y + 3 * 24, listWidth, 20, "Colour", own ? 0 : 1,
					net.veloclient.velo.client.cosmetics.wings.WingRigs.TINT_RAINBOW, () -> {
						int code = net.veloclient.velo.client.cosmetics.wings.WingsManager.settings(selectedWings).color();
						return code <= 0 ? own ? 0 : net.veloclient.velo.client.cosmetics.wings.WingRigs.TINT_WHITE : code;
					}, v -> net.veloclient.velo.client.cosmetics.wings.WingsManager.setSettings(selectedWings,
							net.veloclient.velo.client.cosmetics.wings.WingsManager.settings(selectedWings).withColor((int) Math.round(v))),
					v -> (double) Math.round(v), v -> v >= net.veloclient.velo.client.cosmetics.wings.WingRigs.TINT_RAINBOW ? "Rainbow"
							: v >= net.veloclient.velo.client.cosmetics.wings.WingRigs.TINT_WHITE ? "White" : v < 0.5 ? "Own" : Math.round(v - 1) + "°"));
		}
		Text reset = Text.literal("Reset");
		int resetW = this.textRenderer.getWidth(reset) + 20;
		addDrawableChild(new VeloButton(gridX + listWidth - resetW, settingsTop, resetW, 14, reset, b -> {
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setSettings(selectedWings, net.veloclient.velo.client.cosmetics.wings.WingsManager.Settings.DEFAULT);
			layoutContent();
		}));
	}

	private double wingSetting(int field) {
		var s = net.veloclient.velo.client.cosmetics.wings.WingsManager.settings(selectedWings);
		return switch (field) {
			case 0 -> s.scale();
			case 1 -> -s.offsetY();
			case 2 -> s.offsetZ();
			case 3 -> s.spread();
			case 4 -> s.flapSpeed();
			default -> s.flapStrength();
		};
	}

	/** Height is shown "up = +", the body's y axis points down. */
	private void setWingSetting(int field, float v) {
		if (selectedWings == null || selectedWings.isEmpty()) {
			return;
		}
		var s = net.veloclient.velo.client.cosmetics.wings.WingsManager.settings(selectedWings);
		net.veloclient.velo.client.cosmetics.wings.WingsManager.setSettings(selectedWings, new net.veloclient.velo.client.cosmetics.wings.WingsManager.Settings(
				field == 0 ? v : s.scale(), field == 1 ? -v : s.offsetY(), field == 2 ? v : s.offsetZ(), field == 3 ? v : s.spread(),
				field == 4 ? v : s.flapSpeed(), field == 5 ? v : s.flapStrength(), s.color()));
	}

	@Override
	protected void layoutContent() {
		frame(contentX(), contentY(), contentWidth(), contentBottom());
		menus.clear();
		this.clearChildren();
		scrollRegion = null;
		tileSpots = null;
		if (aurasTab) {
			CapeManager.clearPreviewOverride();
			layoutAuras();
			return;
		}
		if (wearTab) {
			CapeManager.clearPreviewOverride();
			layoutWear();
			return;
		}
		if (wingsTab) {
			CapeManager.clearPreviewOverride();
			layoutWings();
			return;
		}
		CapeManager.loadLibrary();
		String equippedId = CapeManager.equipped().map(CapeDefinition::id).orElse(null);
		if (selectedId == null || !CapeManager.library().containsKey(selectedId)) {
			selectedId = equippedId;
		}
		CapeDefinition selected = selectedId == null ? null : CapeManager.library().get(selectedId);
		// Preview the selected cape on your own player (cleared when the screen closes).
		if (selected != null && !selected.id().equals(equippedId)) {
			CapeManager.setPreviewOverride(selected);
		} else {
			CapeManager.clearPreviewOverride();
		}

		// Left: the live preview (one click on a cloak wears it; right click: edit, delete, take off).
		int showcaseX = showcaseX();
		addStagePreview(showcaseX);

		// Right: the collection - Velo Cloaks | My Uploads | Community, pill tabs on top.
		int gridX = rightX();
		int listWidth = rightW();
		int gridTop = rightTop() + (cloakTab == 2 ? CLOAK_GRID_TOP_COMMUNITY : CLOAK_GRID_TOP);
		int gridHeight = contentBottom() - gridTop - 14;
		gridColumns = Math.max(3, (listWidth + TILE_GAP) / (104 + TILE_GAP));
		int capeTileW = (listWidth - 6 - (gridColumns - 1) * TILE_GAP) / gridColumns;
		int capeIconH = capeTileW * 5 / 4;
		scrollRegion = new VeloScrollRegion(gridX, gridTop, listWidth, gridHeight);
		regionTileW = capeTileW;
		regionTileH = capeIconH + VeloCapeTile.NAME_H;
		addTabs(gridX);
		boolean plus = net.veloclient.velo.client.namestyle.NameStyles.plus();
		seenCloakChanges = CloakLibraryClient.changes();
		cloakCounts[0] = cloaksOf(0).size();
		cloakCounts[1] = cloaksOf(1).size();
		if (cloakTab == 1 && !mineRequested) {
			mineRequested = true;
			CloakLibraryClient.refreshMine();   // review states, and sends own cloaks the server doesn't have yet
		}

		if (cloakTab == 2) {
			layoutCommunity(gridX, listWidth, capeTileW, plus, equippedId);
			scrollRegion.layoutGrid(gridColumns, regionTileW, regionTileH, TILE_GAP);
			return;
		}
		if (cloakTab == 1) {
			// your own uploads: the Upload tile always first
			VeloButton importTile = new VeloButton(0, 0, capeTileW, regionTileH, Text.literal("+ Upload"), b -> pickFile());
			addSelectableChild(importTile);
			scrollRegion.addRow(importTile);
		}
		for (CapeDefinition definition : cloaksOf(cloakTab)) {
			boolean equipped = definition.id().equals(equippedId);
			VeloCapeTile tile = new VeloCapeTile(0, 0, capeTileW, capeIconH, definition, equipped,
					() -> this.client.setScreen(new CapeEditScreen(this, definition)),
					() -> {
						selectedId = definition.id();
						if (!equipped) {
							CapeManager.equip(definition.id());
							status = Text.literal("Equipped \"" + definition.name() + "\"");
						}
						layoutContent();
					},
					this::confirmDelete).selected(definition.id().equals(selectedId));
			CloakLibraryClient.Upload upload = cloakTab == 1 ? CloakLibraryClient.statusFor(definition) : null;
			if (cloakTab == 1) {
				if (upload != null) {
					tile.status(upload.approved() ? "Approved" : upload.rejected() ? "Rejected" : "In review",
							upload.approved() ? 0xFF3DDC97 : upload.rejected() ? 0xFFFF6B6B : 0xFFE9B949);
				} else if (CloakLibraryClient.signedIn() && CloakLibraryClient.mineLoaded() && !(definition.animated() && !plus)) {
					tile.status("Uploading", 0xFF9A9AA6);
				}
			}
			if (definition.animated()) {
				tile.animated(!plus);
			}
			addSelectableChild(tile);
			scrollRegion.addRow(tile);
			menus.put(tile, () -> cloakMenu(definition, equipped, upload, plus));
		}
		if (cloakTab == 0 && scrollRegion.rowsSnapshot().isEmpty()) {
			// nothing owned yet: one inviting card instead of a lone tile
			addDrawableChild(new net.veloclient.velo.client.gui.store.StoreTeaser(gridX, gridTop, listWidth, Math.min(gridHeight, 190),
					() -> this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this))));
		}

		scrollRegion.layoutGrid(gridColumns, regionTileW, regionTileH, TILE_GAP);
	}

	// ---- Cloak tabs (2026-12): Velo Cloaks | My Uploads | Community ----

	/** 0 Velo Cloaks (bought, event), 1 My Uploads, 2 Community - kept while the game runs. */
	private static int cloakTab;
	private static float cloakPillX = -1;
	private static String communitySort = "new";
	private static String communityQuery = "";
	private static final int CLOAK_GRID_TOP = 42;
	private static final int CLOAK_GRID_TOP_COMMUNITY = 64;
	private static final String[] CLOAK_TABS = {"Velo Cloaks", "My Uploads", "Community"};
	private static final String[] CLOAK_TABS_SHORT = {"Velo", "Uploads", "Community"};
	private net.minecraft.client.gui.widget.TextFieldWidget communitySearch;
	private long seenCloakChanges = -1;
	/** Velo Cloaks / My Uploads counts for the switch (counted at layout, drawn every frame). */
	private final int[] cloakCounts = new int[2];
	private boolean mineRequested;
	private long searchTypedAt;

	/** The cloaks of a tab from the library: Velo (bought / event) or your own uploads; Community comes from the server. */
	private static java.util.List<CapeDefinition> cloaksOf(int tab) {
		java.util.List<CapeDefinition> out = new java.util.ArrayList<>();
		for (CapeDefinition def : CapeManager.library().values()) {
			boolean own = CloakLibraryClient.isOwnUpload(def);
			boolean community = CloakLibraryClient.isCommunity(def);
			if (tab == 0 && !own && !community || tab == 1 && own) {
				out.add(def);
			}
		}
		return out;
	}

	private java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry> cloakMenu(CapeDefinition definition, boolean equipped,
			CloakLibraryClient.Upload upload, boolean plus) {
		java.util.List<net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry> entries = new java.util.ArrayList<>();
		entries.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(equipped ? "Take it off" : "Equip", false, () -> {
			if (equipped) {
				CapeManager.unequip();
				status = Text.literal("Unequipped \"" + definition.name() + "\"");
			} else {
				CapeManager.equip(definition.id());
				status = Text.literal("Equipped \"" + definition.name() + "\"");
			}
			selectedId = definition.id();
			layoutContent();
		}));
		entries.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(cloakTab == 1 ? "Rename & physics" : "Edit name & physics", false,
				() -> this.client.setScreen(new CapeEditScreen(this, definition))));
		if (upload != null) {
			entries.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(upload.shared() ? "Visible to others: On" : "Visible to others: Off", false, () -> {
				status = Text.literal(upload.shared() ? "Only you see it now" : upload.approved() ? "Others can wear it from Community"
						: "Others can wear it once it's approved");
				CloakLibraryClient.setShared(upload, !upload.shared(), this::layoutContent);
			}));
		}
		if (definition.animated() && !plus) {
			entries.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Get Velo+ (animated cloaks)", false, () -> {
				net.veloclient.velo.client.gui.store.StoreScreen.showPlus();
				this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this));
			}));
		}
		entries.add(new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Delete", true, () -> confirmDelete(definition)));
		return entries;
	}

	private void layoutCommunity(int gridX, int listWidth, int tileW, boolean plus, String equippedId) {
		boolean hadFocus = communitySearch != null && communitySearch.isFocused();
		int rowY = rightTop() + 40;
		int searchW = Math.max(80, listWidth - 120);
		if (communitySearch == null) {
			communitySearch = new net.minecraft.client.gui.widget.TextFieldWidget(this.textRenderer, gridX + listWidth - searchW, rowY, searchW, 16, Text.literal("Search"));
			communitySearch.setPlaceholder(VeloUi.placeholder("Search cloaks or players..."));
			communitySearch.setMaxLength(40);
			communitySearch.setText(communityQuery);
		} else {
			communitySearch.setX(gridX + listWidth - searchW);
			communitySearch.setY(rowY);
			communitySearch.setWidth(searchW);
		}
		addDrawableChild(communitySearch);
		if (hadFocus) {
			setFocused(communitySearch);
		}
		CloakLibraryClient.loadCommunity(communitySort, communityQuery, false);
		CapeDefinition worn = equippedId == null ? null : CapeManager.library().get(equippedId);
		String wornRef = worn == null ? null : worn.sourceItemId();
		int tileH = tileW * 5 / 4 + VeloCapeTile.NAME_H + 3;
		regionTileH = tileH;
		for (CloakLibraryClient.Community cloak : CloakLibraryClient.community()) {
			boolean locked = cloak.animated() && !plus;
			var tile = new net.veloclient.velo.client.gui.widget.VeloCommunityCloakTile(tileW, tileH, cloak, cloak.capeId().equals(wornRef), locked,
					() -> wearCommunity(cloak, locked));
			addSelectableChild(tile);
			scrollRegion.addRow(tile);
			menus.put(tile, () -> java.util.List.of(
					new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry(locked ? "Get Velo+ to wear it" : "Wear", false, () -> wearCommunity(cloak, locked)),
					new net.veloclient.velo.client.gui.widget.VeloContextMenu.Entry("Report", true, () -> reportCommunity(cloak))));
		}
	}

	private void wearCommunity(CloakLibraryClient.Community cloak, boolean locked) {
		if (locked) {
			status = Text.literal("Animated Community cloaks are part of Velo+");
			net.veloclient.velo.client.gui.store.StoreScreen.showPlus();
			this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this));
			return;
		}
		status = Text.literal("Getting \"" + cloak.name() + "\"...");
		CloakLibraryClient.wear(cloak, definition -> {
			CapeManager.equip(definition.id());
			selectedId = definition.id();
			status = Text.literal("Wearing \"" + cloak.name() + "\"" + (cloak.uploader().isEmpty() ? "" : " by " + cloak.uploader()));
			layoutContent();
		}, error -> status = Text.literal(error));
	}

	private void reportCommunity(CloakLibraryClient.Community cloak) {
		this.client.setScreen(new VeloConfirmScreen(this, "Report cloak",
				"Report \"" + cloak.name() + "\" to the Velo team? Staff look at it again and take it down if it breaks the rules.", "Report",
				() -> CloakLibraryClient.report(cloak, "Reported from the Locker", error -> status = Text.literal(error == null ? "Reported - thanks" : error))));
	}

	/** The tab row and Community's sort pills: returns true when a click hit one of them. */
	private boolean cloakControlsClick(double mouseX, double mouseY) {
		if (aurasTab || wingsTab || wearTab) {
			return false;
		}
		for (int i = 0; i < CLOAK_TABS.length; i++) {
			int[] box = cloakTabBox(i);
			if (MenuKit.inside((int) mouseX, (int) mouseY, box[0], box[1], box[2], box[3])) {
				if (cloakTab != i) {
					cloakTab = i;
					selectedId = null;
					layoutContent();
				}
				return true;
			}
		}
		if (cloakTab == 2) {
			for (int i = 0; i < 2; i++) {
				int[] box = sortBox(i);
				if (MenuKit.inside((int) mouseX, (int) mouseY, box[0], box[1], box[2], box[3])) {
					String sort = i == 0 ? "new" : "popular";
					if (!sort.equals(communitySort)) {
						communitySort = sort;
						CloakLibraryClient.loadCommunity(communitySort, communityQuery, true);
					}
					return true;
				}
			}
		}
		return false;
	}

	/** Three equal columns across the panel. */
	private int[] cloakTabBox(int i) {
		int w = rightW() / CLOAK_TABS.length;
		return new int[] {rightX() + i * w, rightTop() + 21, w, 16};
	}

	private String cloakTabLabel(int i) {
		int widest = 0;
		for (String tab : CLOAK_TABS) {
			widest = Math.max(widest, this.textRenderer.getWidth(MenuKit.uiBold(tab)));
		}
		return widest + 12 > rightW() / CLOAK_TABS.length ? CLOAK_TABS_SHORT[i] : CLOAK_TABS[i];
	}

	private int[] sortBox(int i) {
		int x = rightX();
		if (i == 1) {
			x += this.textRenderer.getWidth(MenuKit.ui("Newest")) + 14 + 4;
		}
		return new int[] {x, rightTop() + 43, this.textRenderer.getWidth(MenuKit.ui(i == 0 ? "Newest" : "Popular")) + 14, 14};
	}

	private void renderCloakControls(DrawContext context, int mouseX, int mouseY) {
		// pill tabs, as in the header: a quiet capsule, the accent pill glides to the chosen one
		int[] first = cloakTabBox(0);
		int rowW = first[2] * CLOAK_TABS.length;
		VeloDraw.fillRounded(context, first[0], first[1], rowW, first[3], first[3] / 2f, 0x3A000000);
		float target = first[0] + cloakTab * first[2];
		cloakPillX = cloakPillX < 0 || Math.abs(cloakPillX - target) > rowW ? target : cloakPillX + (target - cloakPillX) * 0.25f;
		VeloDraw.fillRounded(context, cloakPillX + 2, first[1] + 2, first[2] - 4, first[3] - 4, (first[3] - 4) / 2f, MenuKit.accent());
		for (int i = 0; i < CLOAK_TABS.length; i++) {
			int[] b = cloakTabBox(i);
			boolean active = cloakTab == i;
			boolean hovered = MenuKit.inside(mouseX, mouseY, b[0], b[1], b[2], b[3]);
			Text label = MenuKit.uiBold(cloakTabLabel(i));
			int tw = this.textRenderer.getWidth(label);
			MenuKit.text(context, this.textRenderer, label, b[0] + (b[2] - tw) / 2, b[1] + (b[3] - MenuKit.CAP_UI) / 2,
					active ? MenuKit.onAccent() : hovered ? MenuKit.TEXT : MenuKit.TEXT_3);
		}
		if (cloakTab == 2) {
			for (int i = 0; i < 2; i++) {
				int[] b = sortBox(i);
				net.veloclient.velo.client.gui.widget.VeloUi.chip(context, b[0], b[1], b[2], b[3], i == 0 ? "Newest" : "Popular",
						(i == 0 ? "new" : "popular").equals(communitySort), MenuKit.inside(mouseX, mouseY, b[0], b[1], b[2], b[3]));
			}
			if (CloakLibraryClient.community().isEmpty()) {
				String note = CloakLibraryClient.communityLoading() ? "Loading Community cloaks..."
						: CloakLibraryClient.communityError() != null ? CloakLibraryClient.communityError()
						: communityQuery.isBlank() ? "No Community cloaks yet - approved uploads others share show up here" : "Nothing found";
				Text t = MenuKit.fit(this.textRenderer, MenuKit.ui(note), rightW() - 10);
				MenuKit.text(context, this.textRenderer, t, rightX() + (rightW() - this.textRenderer.getWidth(t)) / 2, rightTop() + CLOAK_GRID_TOP_COMMUNITY + 30, MenuKit.TEXT_3);
			}
		} else if (cloakTab == 1 && !CloakLibraryClient.signedIn()) {
			Text t = MenuKit.fit(this.textRenderer, MenuKit.ui("Sign in to Velo Network to see the review state of your uploads"), rightW() - 10);
			MenuKit.text(context, this.textRenderer, t, rightX(), contentBottom() - 12, MenuKit.TEXT_3);
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (aurasTab || wingsTab || wearTab) {
			return;
		}
		if (communitySearch != null && cloakTab == 2) {
			String typed = communitySearch.getText();
			long now = System.currentTimeMillis();
			if (!typed.equals(communityQuery)) {
				if (searchTypedAt == 0) {
					searchTypedAt = now;
				} else if (now - searchTypedAt > 350) {
					communityQuery = typed;
					searchTypedAt = 0;
					CloakLibraryClient.loadCommunity(communitySort, communityQuery, true);
				}
			}
		}
		if (CloakLibraryClient.changes() != seenCloakChanges && (cloakTab != 0)) {
			layoutContent();
		}
	}

	private void confirmDelete(CapeDefinition definition) {
		this.client.setScreen(new VeloConfirmScreen(this, "Delete cloak",
				"Delete \"" + definition.name() + "\" from your cloak library?", "Delete", () -> {
					CloakLibraryClient.Upload upload = CloakLibraryClient.isOwnUpload(definition) ? CloakLibraryClient.statusFor(definition) : null;
					CapeManager.delete(definition.id());
					if (upload != null) {
						CloakLibraryClient.deleteUpload(upload);   // out of your uploads and Community too
					}
					status = Text.literal("Deleted \"" + definition.name() + "\"");
				}));
	}

	private void pickFile() {
		status = Text.literal("Opening file picker...");
		Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
			try {
				// Any picture works: a cloak texture is used as it is, anything else is turned into a cloak.
				// Velo+ members keep GIFs animated.
				boolean plus = net.veloclient.velo.client.namestyle.NameStyles.plus();
				Path file = NativeFileDialog.pickPictureFile("Upload your own cloak - a cloak texture or any picture");
				if (file == null) {
					MinecraftClient.getInstance().execute(() -> status = Text.literal(""));
					return;
				}
				MinecraftClient.getInstance().execute(() -> status = Text.literal("Making your cloak..."));
				String fileName = file.getFileName().toString();
				int dot = fileName.lastIndexOf('.');
				String name = dot > 0 ? fileName.substring(0, dot) : fileName;
				net.veloclient.velo.client.cosmetics.CapeUpload.Prepared prepared;
				try {
					prepared = net.veloclient.velo.client.cosmetics.CapeUpload.prepare(file, plus);
				} catch (IOException e) {
					MinecraftClient.getInstance().execute(() -> status = Text.literal("Upload failed: " + e.getMessage()));
					return;
				}
				MinecraftClient.getInstance().execute(() -> {
					try {
						CapeDefinition made;
						if (prepared.gif() != null) {
							made = CapeManager.importAnimatedGif(name, new java.io.ByteArrayInputStream(prepared.gif()), CapePhysicsPreset.defaults());
						} else {
							made = CapeManager.importCape(name, prepared.png(), CapePhysicsPreset.defaults());
							java.nio.file.Files.deleteIfExists(prepared.png());
						}
						// it's one of your uploads now: sent for review (Community only shows it once staff approved it)
						CloakLibraryClient.uploadSoon(made);
						cloakTab = 1;
						selectedId = made.id();
						status = Text.literal(prepared.message());
						layoutContent();
					} catch (IOException e) {
						status = Text.literal("Upload failed: " + e.getMessage());
					}
				});
			} catch (Throwable t) {
				net.veloclient.velo.VeloClient.LOGGER.error("Cloak file picker failed to open", t);
				String message = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
				MinecraftClient.getInstance().execute(() -> status = Text.literal("File picker failed: " + message));
			}
		});
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (scrollRegion != null && scrollRegion.scroll(mouseX, mouseY, verticalAmount)) {
			placeTiles();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	protected void renderOverlayLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		if (scrollRegion != null) {
			scrollRegion.renderRows(context, mouseX, mouseY, delta);
			if (tileSpots == null) {
				scrollRegion.renderScrollbarGrid(context, gridColumns, regionTileH, TILE_GAP);
			} else {
				if (storeHeadingY >= 0) {
					scrollRegion.renderScissorStart(context);
					MenuKit.text(context, this.textRenderer, MenuKit.small("IN THE STORE"), scrollRegion.x(), scrollRegion.pageTop() + storeHeadingY, MenuKit.TEXT_2);
					scrollRegion.renderScissorEnd(context);
				}
				scrollRegion.renderScrollbarPage(context);
			}
		}
		int gridX = gridX();
		// Heading over the collection: "Cloaks 12" + a quiet hint.
		String name = wearTab ? headwearTab ? "Headwear" : "Bodywear" : aurasTab ? "Auras" : wingsTab ? "Wings" : "Cloaks";
		if (!aurasTab && !wingsTab && !wearTab) {
			renderCloakControls(context, mouseX, mouseY);
		}
		Text heading = MenuKit.display(name);
		MenuKit.text(context, this.textRenderer, heading, gridX, rightTop() + 1, MenuKit.TEXT);
		renderGetMore(context, mouseX, mouseY);
		if (wingsTab && selectedWings != null && !selectedWings.isEmpty()) {
			MenuKit.text(context, this.textRenderer, MenuKit.uiBold("Fit"), gridX, contentBottom() - settingsHeight() + 3, MenuKit.TEXT);
		}
		if (!aurasTab && !wingsTab && !wearTab) {
			CapeDefinition selected = selectedId == null ? null : CapeManager.library().get(selectedId);
			if (selected != null) {
				CloakLibraryClient.Upload upload = CloakLibraryClient.isOwnUpload(selected) ? CloakLibraryClient.statusFor(selected) : null;
				if (upload != null) {
					String line = upload.rejected() ? "Rejected: " + (upload.reason() == null ? "not for Community" : upload.reason())
							: upload.approved() ? (upload.shared() ? "Approved - in Community" + (upload.worn() > 0 ? ", worn by " + upload.worn() : "") : "Approved - not shared with others")
							: "In review - Community shows it once it's approved";
					MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(line), showcaseW() - 16),
							showcaseX() + 8, stageBottom() - 19, upload.rejected() ? 0xFFFF8A8A : MenuKit.TEXT_3);
				}
			}
		}
		if (!status.getString().isEmpty()) {
			// Feedback ("Equipped ...") at the top of the stage.
			Text line = MenuKit.fit(this.textRenderer, MenuKit.ui(status.getString()), showcaseW() - 20);
			int lw = this.textRenderer.getWidth(line) + 14;
			int lx = showcaseX() + (showcaseW() - lw) / 2;
			VeloDraw.fillRounded(context, lx, contentY() + 8, lw, 14, 7, 0x263DDC97);
			MenuKit.text(context, this.textRenderer, line, lx + 7, contentY() + 11, MenuKit.GREEN);
		}
	}
}

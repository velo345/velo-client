package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;

/**
 * Base for every Velo panel: a floating, draggable, glass-styled window
 * instead of a full-screen vanilla menu. Subclasses lay their widgets out
 * relative to {@link #contentX()}/{@link #contentY()} inside
 * {@link #layoutContent()}, which is re-invoked whenever the window moves so
 * dragging repositions every child widget consistently.
 */
public abstract class VeloWindow extends Screen {

	protected static final int HEADER_HEIGHT = 30;
	protected static final int PADDING = 16;

	protected int windowX;
	protected int windowY;
	protected int windowWidth;
	protected int windowHeight;

	private final int requestedWidth;
	private final int requestedHeight;

	private boolean draggingHeader;
	private double dragOffsetX;
	private double dragOffsetY;
	/** Set while {@link net.veloclient.velo.client.util.MenuWarmup} draws a window invisibly once (no sound, instantly open). */
	public static boolean warming;

	private float openProgress;
	private boolean closing;
	/** Spring animation ({@link #springAnimation()}): when the window started opening / closing. */
	private long openedAtNanos = -1;
	private long closingAtNanos;
	private float springScale = 1f;
	private float springRise;
	private Runnable onClosed;
	private Screen returnScreen;
	/** The last frame any Velo window drew - a window opening right after one is a hand-off, not a fresh open. */
	private static long lastWindowFrameNanos;
	/** Set by a header tab: the next window takes over in place (see {@link PageTabs#open}). */
	static boolean switchingTabs;
	private boolean openDecided;
	private boolean handedOff;
	/** The page entrance counts from the end of the first frame, so a slow first frame doesn't swallow it. */
	private boolean settleClock;
	/** The shared rail's drawing state while this window is a page of the one-window menu. */
	private final MenuShell.State shellState = new MenuShell.State();

	protected VeloWindow(Text title, int windowWidth, int windowHeight) {
		super(title);
		this.requestedWidth = windowWidth;
		this.requestedHeight = windowHeight;
		this.windowWidth = windowWidth;
		this.windowHeight = windowHeight;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	// ---- 2026-12: the stage pages (Locker, Store) - categories left, your real player in the middle, items right ----

	/** The category column of a stage page. */
	public static final int STAGE_COLUMN = 132;
	public static final int STAGE_GAP = 10;

	/** True for the Locker's and the Store's pages: their middle column is the player's stage. */
	protected boolean hasStage() {
		return false;
	}

	/** Decided once, so the layout can't flip while the screen is open. */
	private final boolean stageWorld = LiveStage.available();
	/** When the stage came up from a page without one (the world fades in), else 0. */
	private long stageOpenedAt;

	/** From the title screen the stage is the title screen's 3D place, with you standing in it (see {@link MenuScene}). */
	private final boolean stageScene = MenuScene.available()
			&& net.veloclient.velo.client.gui.widget.EntityPreviewWidget.STANDING;

	/** The y below which this window covers the live stage (name, buttons); the player stands above it. 0: nothing. */
	public int stageFloor() {
		return 0;
	}

	/** True while the stage shows you in the world (or the title screen's place) instead of in a drawn preview box. */
	public boolean liveStage() {
		return hasStage() && (stageWorld || stageScene);
	}

	/** False while the page draws you itself (a preview of something you don't wear yet). */
	protected boolean sceneStandsPlayer() {
		return true;
	}

	/** Opened from the title screen: the place stays behind, the page slides in over it. */
	private boolean overScene() {
		return !warming && MenuScene.available();
	}

	/**
	 * True for pages that, opened from the title screen, drop the window: the title's heading and rows on the left, cards
	 * floating on the place, you in the middle.
	 */
	protected boolean sceneLayout() {
		return false;
	}

	protected final boolean titleLayout() {
		return sceneLayout() && overScene();
	}

	/** Where you stand over the scene, in window units, or null. */
	protected int[] sceneFigure() {
		return stageRect();
	}

	/** In the title layout: how wide the items are, right of the figure. 0 = the page decides with its own stage. */
	protected int sceneItemsWidth(int contentWidth) {
		return 0;
	}

	private void drawScene(DrawContext context) {
		// in normal GUI pixels: the 3D player ignores the matrix a dense window draws under
		float f = dense();
		int width = Math.round(this.width / f);
		int height = Math.round(this.height / f);
		int[] stage = sceneFigure();
		if (stage != null) {
			stage = new int[] {Math.round(stage[0] / f), Math.round(stage[1] / f), Math.round(stage[2] / f), Math.round(stage[3] / f)};
		}
		float focus = stage == null ? 0.5f : (stage[0] + stage[2] / 2f) / Math.max(1, width);
		context.getMatrices().pushMatrix();
		context.getMatrices().scale(f, f);
		if (stage == null) {
			MenuScene.behindMenu(context, width, height);   // a page over all of the place: you walk out of it, as for Modules
		} else {
			if (!(stageScene && sceneStandsPlayer())) {
				MenuScene.ownFigure();
			}
			MenuScene.draw(context, width, height, focus);
		}
		if (titleLayout()) {
			// quiet sides for the words and cards to stand on, the figure's part stays clear
			// only the close fades: this draws before render() has set openProgress, so a new page's first frame lost the shading
			int ink = Math.round(0xA8 * (closing ? Math.max(0f, Math.min(1f, openProgress)) : 1f)) << 24 | 0x06080E;
			int left = stage == null ? width * 2 / 5 : stage[0] + stage[2] / 4;
			int right = stage == null ? width * 3 / 5 : stage[0] + stage[2] * 3 / 4;
			MenuKit.hGradient(context, 0, 0, left, height, ink, 0x0006080E);
			MenuKit.hGradient(context, right, 0, width - right, height, 0x0006080E, ink);
		}
		if (stage != null && stageScene && sceneStandsPlayer()) {
			MenuScene.player(context, width, height, stage);
		}
		context.getMatrices().popMatrix();
	}

	private static final float SCENE_IN_NANOS = 380_000_000f;
	private static final float SCENE_OUT_NANOS = 220_000_000f;
	private long sceneInNanos;

	/** 0 = the page is off screen, 1 = in place. Over the scene a page moves as a whole, once its content is there. */
	private float sceneSlide(long now) {
		if (closing) {
			float t = Math.min(1f, (now - closingAtNanos) / SCENE_OUT_NANOS);
			openProgress = 1f - t;
			return 1f - t * t * t;
		}
		openProgress = 1f;
		if (handedOff) {
			return 1f;   // from another page of the menu: the navigation stays where it is
		}
		if (sceneInNanos == 0) {
			if (showingSkeleton()) {
				return 0f;
			}
			sceneInNanos = now;
		}
		float u = 1f - Math.min(1f, (now - sceneInNanos) / SCENE_IN_NANOS);
		return 1f - u * u * u;
	}

	/** The Locker's stage: everything between the categories and the item panel. */
	public static int stageWidth(int contentWidth) {
		int items = Math.max(190, Math.min(270, contentWidth * 32 / 100));
		return Math.max(120, contentWidth - STAGE_COLUMN - 2 * STAGE_GAP - items);
	}

	/** True for the Store: categories and items are one panel on the left and you stand on the right. */
	protected boolean stageRight() {
		return false;
	}

	/** The stage {x, y, w, h} in window units, or null on a page without one. */
	public int[] stageRect() {
		if (!hasStage()) {
			return null;
		}
		int items = titleLayout() ? sceneItemsWidth(contentWidth()) : 0;
		if (items > 0) {
			return new int[] {contentX() + STAGE_COLUMN + STAGE_GAP, contentY(), contentWidth() - STAGE_COLUMN - 2 * STAGE_GAP - items,
					contentBottom() - contentY()};
		}
		if (titleLayout()) {
			return new int[] {contentX() + STAGE_COLUMN + STAGE_GAP, contentY(), stageWidth(contentWidth()), contentBottom() - contentY()};
		}
		// In game the same: categories left, you in the middle, items right.
		return new int[] {contentX() + STAGE_COLUMN + STAGE_GAP, contentY(), stageWidth(contentWidth()), contentBottom() - contentY()};
	}

	/** Always false since 2026-12: the categories are the left panel on every Locker/Store page. */
	public static boolean columnOnRight() {
		return false;
	}

	/** The height of a stage page's bottom panel (name, loadouts) under the player; 0: none. */
	protected int bottomPanelHeight() {
		return net.veloclient.velo.client.gui.CapeEquipScreen.loadoutBottomHeight();
	}

	// ---- the menu's one surface, and its split into the Locker's / Store's three panels ----

	/** The fill of the menu's panel: the modules page and every window page share it. */
	public static int menuPanel() {
		return VeloStyle.classic() ? 0xFF151618 : net.veloclient.velo.client.gui.glass.GlassPrefs.tint(0xB4121216);
	}

	public static int menuEdge() {
		return VeloStyle.classic() ? 0x14FFFFFF : 0x24FFFFFF;
	}

	/** The light veil over the game around the menu. */
	public static int menuVeil() {
		return VeloStyle.classic() ? 0x1C000000 : 0x42060910;
	}

	/** True while a menu screen was drawn moments ago: the next one takes its place without an intro. */
	public static boolean recentlyShown() {
		return System.nanoTime() - lastWindowFrameNanos < 250_000_000L;
	}

	private static final float SPLIT_NANOS = 340_000_000f;
	/** 0 = one window, 1 = split; kept across screens so the next one carries the morph on. */
	private static float split;
	private static long splitNanos;
	/** The last split page's seams in gui px: left panel's right edge, right panel's left edge, bottom panel's top. */
	private static float[] splitSeams;

	/** Advances the split towards {@code target} and returns it eased; {@code snap} jumps there (a fresh open). */
	public static float stepSplit(boolean target, boolean snap) {
		long now = System.nanoTime();
		float step = Math.min(50_000_000L, now - splitNanos) / SPLIT_NANOS;
		splitNanos = now;
		float to = target ? 1f : 0f;
		split = snap || splitSeams == null && !target ? to : target ? Math.min(to, split + step) : Math.max(to, split - step);
		return split * split * (3f - 2f * split);
	}

	/**
	 * The menu's surface {x0..x1, y0..y1} at split {@code t}: one window at 0; at 1 a left panel (to the first seam), a
	 * right panel (from the second) and the bottom panel between them. One surface throughout - the middle just opens.
	 * Coordinates are the caller's; {@code unit} = gui px per caller unit.
	 */
	public static void drawSplit(DrawContext context, float x0, float y0, float x1, float y1, float unit, float t, int radius, int color, int edge) {
		if (t <= 0.001f || splitSeams == null) {
			panel(context, x0, y0, x1, y1, radius, color, edge);
			return;
		}
		for (float[] r : splitRegions(x0, y0, x1, y1, unit, t)) {
			if (r[2] - r[0] >= 1f && r[3] - r[1] >= 1f) {
				panel(context, r[0], r[1], r[2], r[3], radius, color, edge);
			}
		}
	}

	/**
	 * The panels at split {@code t} as {x0, y0, x1, y1, dx, dy}: left, right, bottom, then the opening between them
	 * (no panel there). dx/dy is how far each panel still is from where it ends up - a split page's content rides along.
	 */
	public static float[][] splitRegions(float x0, float y0, float x1, float y1, float unit, float t) {
		float left = splitSeams[0] / unit;
		float right = splitSeams[1] / unit;
		float bottomTop = splitSeams[2] < 0 ? y1 : splitSeams[2] / unit;
		float mid = (left + right) / 2f;
		float l = mid + (left - mid) * t;
		float r = mid + (right - mid) * t;
		float gap = 6f / unit * t;
		float top = y0 + (bottomTop - y0) * t;
		boolean between = r - l - gap * 2f >= 1f;
		return new float[][] {
				{x0, y0, l, y1, l - left, 0f},
				{r, y0, x1, y1, r - right, 0f},
				{l + gap, top, between ? r - gap : l + gap, y1, 0f, top - bottomTop}};
	}

	private static void panel(DrawContext context, float x0, float y0, float x1, float y1, int radius, int color, int edge) {
		int x = Math.round(x0);
		int y = Math.round(y0);
		int w = Math.round(x1) - x;
		int h = Math.round(y1) - y;
		int r = Math.min(radius, Math.min(w, h) / 2);
		VeloDraw.fillRounded(context, x, y, w, h, r, color);
		VeloDraw.strokeRounded(context, x, y, w, h, r, edge);
	}

	private void rememberSeams(int[] stage) {
		int bottom = bottomPanelHeight();
		float f = dense();
		splitSeams = new float[] {(stage[0] - STAGE_GAP + 6) / f, (stage[0] + stage[2] + STAGE_GAP - 6) / f,
				bottom <= 0 ? -1f : (contentBottom() - bottom) / f};
	}

	private static float columnPush;

	/** How far the category column is still out to the right this frame. */
	public static float columnPush() {
		return columnPush;
	}

	/** Left edge of the category column. */
	private int columnX() {
		return columnOnRight() ? contentX() + contentWidth() - STAGE_COLUMN : contentX();
	}

	private boolean onStage(double x, double y) {
		int[] s = liveStage() ? stageRect() : null;
		return s != null && x >= s[0] && x < s[0] + s[2] && y >= s[1] && y < s[1] + s[3];
	}

	/** Categories as a column left of the stage instead of tabs in the header. */
	protected boolean tabsInColumn() {
		return false;
	}

	/** The column's icon for a tab (see {@link #tabsInColumn()}). */
	protected String headerTabIcon(int index) {
		return "star";
	}

	private static final int COLUMN_ROW = 24;
	private static float columnPill = -1;

	/** The order the column lists the tabs in; null = as they are. */
	protected int[] columnOrder() {
		return null;
	}

	/** A small heading above this tab's row in the column, or null. */
	protected String columnSection(int tab) {
		return null;
	}

	private static final int COLUMN_SECTION = 14;
	private int columnGap = COLUMN_SECTION;

	private int[] columnBox(int tab, int count) {
		int[] order = columnOrder();
		int sections = 0;
		for (int i = 0; i < count; i++) {
			if (columnSection(i) != null) {
				sections++;
			}
		}
		int room = contentBottom() - contentY() - 8;
		// a crowded column gives the headings' height to the rows: a small gap still parts the groups
		columnGap = (room - sections * COLUMN_SECTION) / Math.max(1, count) < 21 ? 6 : COLUMN_SECTION;
		int row = Math.min(titleLayout() ? COLUMN_ROW + 6 : COLUMN_ROW + 2, Math.max(17, (room - sections * columnGap) / Math.max(1, count)));
		int y = contentY() + 4;
		for (int i = 0; i < count; i++) {
			int at = order == null ? i : order[i];
			if (columnSection(at) != null) {
				y += columnGap;
			}
			if (at == tab) {
				break;
			}
			y += row;
		}
		if (titleLayout()) {
			return new int[] {columnX(), y, STAGE_COLUMN - 8, row - 3};
		}
		return new int[] {columnX() + 6, y, STAGE_COLUMN - 12, row - 1};
	}

	private void drawColumnTabs(DrawContext context, String[] tabs, int mouseX, int mouseY, int alpha) {
		if (titleLayout()) {
			drawTitleRows(context, tabs, mouseX, mouseY, alpha);
			return;
		}
		int active = headerTab();
		if (active >= 0 && active < tabs.length) {
			int[] r = columnBox(active, tabs.length);
			// the picked row glides to the category you picked
			columnPill = columnPill < 0 ? r[1] : columnPill + (r[1] - columnPill) * 0.3f;
			net.veloclient.velo.client.gui.title.MenuKit.pickedRow(context, r[0], columnPill, r[2], r[3], alpha);
		}
		for (int i = 0; i < tabs.length; i++) {
			int[] r = columnBox(i, tabs.length);
			if (columnSection(i) != null && columnGap == COLUMN_SECTION) {
				net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer,
						net.veloclient.velo.client.gui.title.MenuKit.small(columnSection(i)), r[0] + 8, r[1] - 10,
						VeloUi.withAlpha(0xFF8A8A90, alpha));
			}
			boolean on = i == active;
			boolean hovered = !on && net.veloclient.velo.client.gui.title.MenuKit.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
			float t = net.veloclient.velo.client.gui.title.MenuKit.hover("column:" + this.title.getString() + i, hovered);
			if (!on) {
				net.veloclient.velo.client.gui.title.MenuKit.glassRow(context, r[0], r[1], r[2], r[3], t);
			}
			int ink = VeloUi.withAlpha(on ? net.veloclient.velo.client.gui.title.MenuKit.onAccent()
					: net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(VeloStyle.glassOr(0xFFC8C2C3, 0xFFF4F1F1), 0xFFFFFFFF, t), alpha);
			net.veloclient.velo.client.gui.title.MenuKit.icon(context, headerTabIcon(i), r[0] + 8, r[1] + (r[3] - 12) / 2, 12, ink);
			net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer,
					net.veloclient.velo.client.gui.title.MenuKit.fit(this.textRenderer, net.veloclient.velo.client.gui.title.MenuKit.uiBold(tabs[i]), r[2] - 30),
					r[0] + 26, r[1] + (r[3] - 8) / 2 + 1, ink);
		}
	}

	/** The categories as the title screen's rows. */
	private void drawTitleRows(DrawContext context, String[] tabs, int mouseX, int mouseY, int alpha) {
		int active = headerTab();
		for (int i = 0; i < tabs.length; i++) {
			int[] r = columnBox(i, tabs.length);
			if (columnSection(i) != null && columnGap == COLUMN_SECTION) {
				net.veloclient.velo.client.gui.title.TitleKit.section(context, columnSection(i), r[0], r[1] - 11, alpha);
			}
			net.veloclient.velo.client.gui.title.TitleKit.navRow(context, r, headerTabIcon(i), tabs[i], i == active, mouseX, mouseY, "column:" + this.title.getString() + i, alpha);
		}
	}

	private boolean turningStage;

	/** The stage's panels are frosted like every other menu - only when the sharp world can be put back around them. */
	private boolean frostsStage() {
		return glassLook() && net.veloclient.velo.client.gui.glass.SharpFrame.prepareBoth();
	}

	/** Frosted glass behind the stage's split panels, the game everywhere else as it is. */
	private void frostPanels(DrawContext context, float x0, float x1, float t, boolean fresh) {
		java.util.List<int[]> panels = new java.util.ArrayList<>();
		int radius = Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.radius(14f));
		if (framed()) {
			radius = net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.frameRadius(Math.round(this.height / dense()), dense());
		}
		float[][] regions = t > 0.001f && splitSeams != null
				? splitRegions(x0, windowY, x1, windowY + windowHeight, 1f / dense(), t)
				: new float[][] {{x0, windowY, x1, windowY + windowHeight}};
		for (int i = 0; i < Math.min(3, regions.length); i++) {
			float[] r = regions[i];
			int x = Math.round(r[0]);
			int y = Math.round(r[1]);
			int w = Math.round(r[2]) - x;
			int h = Math.round(r[3]) - y;
			if (w >= 1 && h >= 1) {
				panels.add(new int[] {x, y, w, h, Math.min(radius, Math.min(w, h) / 2)});
			}
		}
		if (fresh) {
			net.veloclient.velo.client.gui.glass.SharpFrame.drawSharpExcept(context, this.width, this.height, panels);
		} else {
			for (int[] p : panels) {
				net.veloclient.velo.client.gui.glass.SharpFrame.drawBlurredInside(context, this.width, this.height, p[0], p[1], p[2], p[3], p[4]);
			}
		}
	}

	// 2026-11-24 glass: in a world, the game's own blur behind the window - not vanilla's dark gradient on top of it
	//? if >=1.21.5 && <26.1 {
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		if (overScene()) {
			drawScene(context);
			return;
		}
		if (MinecraftClient.getInstance().world != null) {
			if (VeloStyle.classic() || liveStage() && !frostsStage()) {
				return;   // Classic: solid window, no blur - the dim below darkens the game instead
			}
			if (reuseBlur()) {
				reusingBlur = true;
				return;
			}
			this.applyBlur(context);
			blurredNow = true;
		} else {
			super.renderBackground(context, mouseX, mouseY, delta);
		}
	}
	//?} else if >=26.1 {
	/*@Override
	public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
		if (System.getProperty("velo.promoMatte") != null) {
			context.fill(0, 0, this.width, this.height, 0xFF000000);   // promo capture: the window alone, over black
			return;
		}
		if (overScene()) {
			drawScene(context);
			return;
		}
		if (net.minecraft.client.Minecraft.getInstance().level != null) {
			if (VeloStyle.classic() || liveStage() && !frostsStage()) {
				return;   // Classic: solid window, no blur - the dim below darkens the game instead
			}
			if (reuseBlur()) {
				reusingBlur = true;
				return;
			}
			this.extractBlurredBackground(context);
			blurredNow = true;
		} else {
			super.extractBackground(context, mouseX, mouseY, delta);
		}
	}
	*///?}

	// Before 1.21.5 vanilla draws the background (blur + darkening) from super.render - which a Velo window calls AFTER
	// its content, so the blur frosted the window's own cards and section titles (seen on 1.21.4). The background is
	// drawn first instead (renderBackgroundFirst), the later call does nothing; Classic has no blur at all in a world.
	//? if <1.21.5 {
	/*private boolean velo$backgroundDone;

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		if (velo$backgroundDone || (VeloStyle.classic() || liveStage()) && MinecraftClient.getInstance().world != null) {
			return;
		}
		if (overScene()) {
			drawScene(context);
			return;
		}
		super.renderBackground(context, mouseX, mouseY, delta);
	}
	*///?}

	/** A {@link VeloPopup} draws this window behind itself: its background (blur) first, as vanilla would. */
	void drawBackgroundBehind(DrawContext context, float delta) {
		//? if >=26.1 {
		/*this.extractBackground(context, -10_000, -10_000, delta);
		*///?} else if >=1.21.5 {
		renderBackground(context, -10_000, -10_000, delta);
		//?}
	}

	private void renderBackgroundFirst(DrawContext context, int mouseX, int mouseY, float delta) {
		//? if <1.21.5 {
		/*velo$backgroundDone = false;
		renderBackground(context, mouseX, mouseY, delta);
		velo$backgroundDone = true;
		*///?}
	}

	/** Set when this frame's background blurred the game (then only the window keeps it - see SharpFrame). */
	private boolean blurredNow;
	/** This frame skips the blur and shows the last blurred copy behind the window (SharpFrame.Pacer). */
	private boolean reusingBlur;
	private final net.veloclient.velo.client.gui.glass.SharpFrame.Pacer blurPacer = new net.veloclient.velo.client.gui.glass.SharpFrame.Pacer();

	/** Glass windows blur for real at most 60 times a second once they stand still (the blur was ~0.5 ms every frame). */
	private boolean reuseBlur() {
		boolean still = glassLook() && openProgress >= 0.999f && !closing && !handedOff;
		return still && !blurPacer.blurNow(false);
	}

	/** Glass is the base of every look (blurred game, translucent body, white pills); glow/neon only add their edge. Solid stays opaque. */
	protected static boolean glassLook() {
		return VeloStyle.glass();
	}

	public void onClosed(Runnable callback) {
		this.onClosed = callback;
	}

	/** Screen to return to once the close animation finishes (default: none, returns to gameplay). */
	public void returnTo(Screen screen) {
		this.returnScreen = screen;
	}

	/** The R-Shift menu hands over to this window (its glass grew into our rect): open in place, no spring. */
	public static void markHandoff() {
		lastWindowFrameNanos = System.nanoTime();
	}

	/**
	 * The menu's pages all sit in the R-Shift menu's own frame, the side navigation as their left part: one window that
	 * only swaps its content. Small dialogs, the editors and the live locker keep their own size.
	 */
	public final boolean framed() {
		if (this instanceof net.veloclient.velo.client.gui.packs.CodeEditorScreen
				|| this instanceof net.veloclient.velo.client.gui.packs.TextureEditorScreen) {
			return false;
		}
		if (titleLayout() || this instanceof VeloPopup) {
			return false;   // no window and no icon rail over the title's place
		}
		return hasStage() || this instanceof MenuPage || VeloDock.active(this) != null || requestedWidth >= 440 && requestedHeight >= 360;
	}

	private float dense() {
		return DenseGui.appliesTo(this) ? DenseGui.factor() : 1f;
	}

	/** Where this window will sit on a screen of that size {x, y, w, h} (as init() places it). */
	public int[] plannedRect(int screenW, int screenH) {
		if (framed()) {
			float[] frame = net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.frame(screenW, screenH);
			return new int[] {Math.round(frame[0]), Math.round(frame[1]), Math.round(frame[2]), Math.round(frame[3])};
		}
		// in the window's own (dense) units, as init() lays it out - then back to normal GUI pixels
		float f = DenseGui.appliesTo(this) ? DenseGui.factor() : 1f;
		int dw = (int) Math.floor(screenW * f);
		int dh = (int) Math.floor(screenH * f);
		int w = Math.min(requestedWidth, Math.max(160, dw - 24));
		int h = Math.min(requestedHeight, Math.max(120, dh - 24));
		int x = Math.max(0, (dw - w) / 2);
		int y = Math.max(0, (dh - h) / 2);
		return new int[] {Math.round(x / f), Math.round(y / f), Math.round(w / f), Math.round(h / f)};
	}

	/** This window's rect in normal GUI pixels (dense windows are laid out in finer units). */
	public int[] guiRect() {
		float f = dense();
		int nav = framed() ? navWidth() : 0;
		return new int[] {Math.round((windowX - nav) / f), Math.round(windowY / f), Math.round((windowWidth + nav) / f), Math.round(windowHeight / f)};
	}

	/** Dev-only (screenshot tour): close like pressing Esc. */
	public void closeForTour() {
		requestClose();
	}

	public Screen returnScreen() {
		return returnScreen;
	}

	@Override
	protected void init() {
		net.veloclient.velo.client.util.TypingClaim.set(this, true);   // 26.3: typing reaches the window (see TypingClaim)
		// Requested sizes assume plenty of scaled screen space; at a high GUI
		// Scale (common on large/high-DPI displays with "Auto") the scaled
		// screen can be much smaller than that, so clamp to what's actually
		// available or the window (and its header/drag area) ends up
		// partially or fully off-screen.
		if (DenseGui.appliesTo(this)) {
			float factor = DenseGui.factor();
			this.width = (int) Math.floor(MinecraftClient.getInstance().getWindow().getScaledWidth() * factor);
			this.height = (int) Math.floor(MinecraftClient.getInstance().getWindow().getScaledHeight() * factor);
		}
		int margin = 12;
		boolean shell = shell();
		int dock = 0;
		windowWidth = Math.min(shell ? MenuShell.WIDTH : requestedWidth, Math.max(160, this.width - dock - margin * 2));
		windowHeight = Math.min(shell ? MenuShell.HEIGHT : requestedHeight, Math.max(120, this.height - margin * 2));
		windowX = dock + Math.max(0, (this.width - dock - windowWidth) / 2);
		windowY = Math.max(0, (this.height - windowHeight) / 2);
		if (shell && MenuShell.savedX != Integer.MIN_VALUE) {
			// every page of the menu sits where the frame was dragged to
			windowX = Math.max(0, Math.min(MenuShell.savedX, this.width - windowWidth));
			windowY = Math.max(0, Math.min(MenuShell.savedY, this.height - windowHeight));
		}
		if (framed()) {
			float[] frame = navFrame();
			float f = dense();
			windowX = Math.round((frame[0] + frame[4]) * f);
			windowY = Math.round(frame[1] * f);
			windowWidth = Math.round((frame[2] - frame[4]) * f);
			windowHeight = Math.round(frame[3] * f);
		}
		if (titleLayout()) {
			// the title screen's own column: the heading stands on its margin
			windowX = Math.round(net.veloclient.velo.client.gui.title.TitleKit.margin() * dense()) - PADDING;
			windowY = 4;
			windowWidth = this.width - windowX - 4;
			windowHeight = this.height - windowY - 4;
		}
		boolean live = liveStage();
		if (live && !stageScene && stageOpenedAt == 0 && !LiveStage.active()) {
			stageOpenedAt = System.nanoTime();
		}
		layoutContent();
		if (live && !stageScene) {
			int[] stage = stageRect();
			LiveStage.show((stage[0] + stage[2] / 2f) / Math.max(1, this.width));
		}
	}

	/** Called on init and after every drag movement; (re)position all child widgets from {@link #contentX()}/{@link #contentY()}. */
	protected abstract void layoutContent();

	/**
	 * What you wear changed outside this window (the launcher's Locker): Locker-type windows lay themselves out again
	 * so "equipped" marks follow. Others ignore it.
	 */
	public void lockerChangedOutside() {
		// the Emote / Kill Effects / Pets lockers (the main Locker overrides this)
		if (getClass().getSimpleName().endsWith("LockerScreen")) {
			layoutContent();
		}
	}

	protected int contentX() {
		return windowX + PADDING + shellInset();
	}

	/** True for the pages of the one-window Velo menu (dev build): shared frame and rail, see {@link MenuShell}. */
	protected final boolean shell() {
		// 2026-11-24: no rail any more - the R-Shift menu is the navigation; every page is its own glass window
		return false;
	}

	private float[] navFrame() {
		// Locker and Store stand in the same frame and beside the same side bar as every other page
		return net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.frame(
				MinecraftClient.getInstance().getWindow().getScaledWidth(), MinecraftClient.getInstance().getWindow().getScaledHeight());
	}

	private int navWidth() {
		return Math.round(navFrame()[4] * dense());
	}

	/** Pages built narrower than the frame stay that wide, centred in it. */
	private int maxContentWidth() {
		if (this instanceof MenuPage page) {
			return page.shellMaxContentWidth();
		}
		return framed() ? requestedWidth - PADDING * 2 : Integer.MAX_VALUE;
	}

	/** Room the rail takes on the left of a menu page, plus centring for pages with a max content width. */
	private int shellInset() {
		if (framed()) {
			return Math.max(0, (windowWidth - PADDING * 2 - maxContentWidth()) / 2);
		}
		if (!shell()) {
			return 0;
		}
		int avail = windowWidth - PADDING * 2 - MenuShell.RAIL - MenuShell.GAP;
		int max = ((MenuPage) this).shellMaxContentWidth();
		return MenuShell.RAIL + MenuShell.GAP + Math.max(0, (avail - max) / 2);
	}

	protected int contentY() {
		if (!pageHeader()) {
			return windowY + HEADER_HEIGHT + PADDING;
		}
		String[] tabs = headerTabs();
		return windowY + Math.round((tabs == null || tabs.length == 0 || tabsInColumn() ? 46f : 79f) * pageUnit());
	}

	/** Whether this window is a page of the R-Shift menu, with that menu's header. */
	private boolean pageHeader() {
		return framed() && !overScene();
	}

	private float pageUnit() {
		return net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.pageUnit(
				net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaledHeight(), dense());
	}

	/** The title row's height: header extras centre on it. */
	protected int titleRow() {
		return pageHeader() ? Math.round(48f * pageUnit()) : HEADER_HEIGHT;
	}

	protected int contentWidth() {
		if (shell()) {
			int avail = windowWidth - PADDING * 2 - MenuShell.RAIL - MenuShell.GAP;
			return Math.min(avail, ((MenuPage) this).shellMaxContentWidth());
		}
		return framed() ? Math.min(windowWidth - PADDING * 2, maxContentWidth()) : windowWidth - PADDING * 2;
	}

	protected int contentBottom() {
		return windowY + windowHeight - PADDING;
	}

	private void drawPageIn(DrawContext context, float[] region, boolean carried, float delta, int alpha, boolean scene, float sideDx,
			net.veloclient.velo.client.gui.title.ScreenLook.Menu look) {
		int x0 = Math.round(region[0]);
		int y0 = Math.round(region[1]);
		int x1 = Math.round(region[2]);
		int y1 = Math.round(region[3]);
		if (x1 <= x0 || y1 <= y0) {
			return;
		}
		context.enableScissor(x0, y0, x1, y1);
		context.getMatrices().pushMatrix();
		if (carried) {
			context.getMatrices().translate(region[4], region[5]);
		}
		try {
			drawPage(context, -10_000, -10_000, delta, alpha, scene, sideDx, look);
		} finally {
			context.getMatrices().popMatrix();
			context.disableScissor();
		}
	}

	/** The header, close button and content of this page. */
	private void drawPage(DrawContext context, int mouseX, int mouseY, float delta, int alpha, boolean scene, float sideDx,
			net.veloclient.velo.client.gui.title.ScreenLook.Menu look) {
		Theme theme = ThemeManager.active();
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(-sideDx, 0f);
		renderHeader(context, mouseX, mouseY, alpha);
		context.getMatrices().popMatrix();
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(sideDx, 0f);
		if (openProgress > 0.4f || scene) {
			renderHeaderExtras(context, mouseX, mouseY);
		}

		long now = System.nanoTime();
		float dt = VeloStyle.frameDelta(lastFrameNanos, now);
		lastFrameNanos = now;
		boolean closeHovered = isOverClose(mouseX, mouseY);
		closeHover = VeloAnim.step(closeHover, closeHovered ? 1f : 0f, dt);
		int closeX = closeButtonX();
		int closeY = closeButtonY();
		if (!pageHeader()) {
		VeloDraw.fillRounded(context, closeX, closeY, CLOSE_SIZE, CLOSE_SIZE, glassLook() ? CLOSE_SIZE / 2f : 5,
				VeloAnim.lerpArgb(VeloUi.withAlpha(0xFFFFFFFF, Math.round((glassLook() ? 0x1A : 0x0D) * openProgress)),
						VeloUi.withAlpha(0xFFE5484D, Math.round(0xD0 * openProgress)), closeHover));
		int glyph = VeloAnim.lerpArgb(VeloUi.withAlpha(theme.text(), Math.round(0xB0 * openProgress)),
				VeloUi.withAlpha(0xFFFFFFFF, alpha), closeHover);
		VeloDraw.cross(context, closeX + CLOSE_SIZE / 2f, closeY + CLOSE_SIZE / 2f, 7.5f, 1.6f, glyph);
		}
		context.getMatrices().popMatrix();

		String railId = shell() ? ((MenuPage) this).railId() : null;
		if (railId != null) {
			MenuShell.draw(context, shellState, windowX + PADDING, windowY + HEADER_HEIGHT + PADDING, contentBottom(), railId, mouseX, mouseY,
					openProgress);
		}
		if (openProgress > 0.4f || scene) {
			// a page switched to from the rail slides in from the direction you moved; the frame and rail stay put
			float slide = railId != null && look.pages.equals("slide") ? MenuShell.slideIn(railId) : 0f;
			if (slide != 0f) {
				context.getMatrices().pushMatrix();
				context.getMatrices().translate(0f, slide);
			}
			// After a tab switch the new page glides in from the side it came from (down/up for the Locker's slot
			// column, right/left for header tabs), clipped to the page so nothing spills over the frame.
			float glide = 1f - pageIn();
			int[] glideArea = glide > 0f && !hasStage() && (slideX != 0 || slideY != 0) ? pageArea() : null;
			fixedStripRight = Integer.MIN_VALUE;
			pageOffsetX = glideArea == null ? 0f : glide * SLIDE_PX * slideX;
			pageOffsetY = glideArea == null ? 0f : glide * SLIDE_PX * slideY;
			int fold = sideShift();
			if (fold != 0) {
				context.enableScissor(windowX, windowY, windowX + windowWidth, windowY + windowHeight);
				context.getMatrices().pushMatrix();
				context.getMatrices().translate(fold, 0f);
			}
			if (glideArea != null) {
				context.enableScissor(glideArea[0], glideArea[1], glideArea[0] + glideArea[2], glideArea[1] + glideArea[3]);
				context.getMatrices().pushMatrix();
				context.getMatrices().translate(pageOffsetX, pageOffsetY);
			}
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(sideDx, 0f);
			try {
				if (showingSkeleton()) {
					if (!scene) {
						drawSkeleton(context);
					}
				} else {
					renderContentLayer(context, mouseX, mouseY, delta);
					super.render(context, mouseX, mouseY, delta);
					renderOverlayLayer(context, mouseX, mouseY, delta);
					fadeInItems(context);
				}
			} finally {
				context.getMatrices().popMatrix();
				if (glideArea != null) {
					context.getMatrices().popMatrix();
					context.disableScissor();
				}
				if (fold != 0) {
					context.getMatrices().popMatrix();
					context.disableScissor();
				}
				pageOffsetX = 0f;
				pageOffsetY = 0f;
			}
			if (slide != 0f) {
				context.getMatrices().popMatrix();
			}
			if (railId != null) {
				MenuShell.drawLabels(context, this.textRenderer, shellState, mouseX, mouseY);
			}
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		renderBackgroundFirst(context, mouseX, mouseY, delta);
		float deltaSeconds = MinecraftClient.getInstance().getRenderTickCounter().getDynamicDeltaTicks() / 20f;
		long frameNanos = System.nanoTime();
		if (warming) {
			// MenuWarmup's invisible first draw: fully open at once, no sound, no hand-off trace for the real open later
			openDecided = true;
			handedOff = true;
			openProgress = 1f;
		}
		if (!openDecided) {
			// Opened straight from another Velo window (a rail tab, a sub-page): no second open animation - the
			// window just stays put and the new page fades in, instead of the whole menu bouncing on every switch.
			openDecided = true;
			boolean tab = switchingTabs && !warming;
			// (built right at a hand-off counts too: a page that takes long to set up must not replay its entrance)
			if (tab || frameNanos - lastWindowFrameNanos < 250_000_000L || Math.abs(createdNanos - lastWindowFrameNanos) < 250_000_000L) {
				handedOff = true;
				openProgress = 1f;
				restartPageIn();
				net.veloclient.velo.client.sound.VeloUiSounds.tab();
			} else if (springAnimation() || shell()) {
				net.veloclient.velo.client.sound.VeloUiSounds.menuOpen();
			}
		}
		if (!warming) {
			switchingTabs = false;
			lastWindowFrameNanos = frameNanos;
		}
		// Velo+ Customize: the menu's look and motion (ScreenLook.Menu); the defaults are Velo's own
		net.veloclient.velo.client.gui.title.ScreenLook.Menu look = net.veloclient.velo.client.gui.title.ScreenLook.menu();
		if (closing && (returnScreen instanceof VeloWindow || returnScreen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen)) {
			// back to the window / menu underneath: switch right away (the R-Shift menu's glass morphs back from here)
			// Back to the window underneath: switch right away too.
			openProgress = 0f;
		} else if (handedOff && !closing) {
			openProgress = 1f;
			springScale = 1f;
			springRise = 0f;
		} else if (customMotion(look)) {
			customStep(look);
		} else if (springAnimation() || shell()) {
			springStep();
		} else {
			openProgress = VeloAnim.step(openProgress, closing ? 0f : 1f, Math.max(deltaSeconds, 1 / 60f) * 4.5f);
		}
		float slideIn = 1f;
		boolean scene = overScene();
		if (scene && !(closing && (returnScreen instanceof VeloWindow
				|| returnScreen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen))) {
			slideIn = sceneSlide(frameNanos);
			springScale = 1f;
			springRise = 0f;
		}
		if (closing && openProgress < 0.02f) {
			if (onClosed != null) {
				onClosed.run();
			}
			if (returnScreen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen drawer) {
				drawer.morphFrom(guiRect());
			}
			//? if <26.1 {
			if (this.client.currentScreen == this) {
			//?} else if <26.2 {
			/*if (this.minecraft.screen == this) {
			*///?} else {
			/*if (this.minecraft.gui.screen() == this) {
			*///?}
				this.client.setScreen(returnScreen);
			}
			return;
		}

		int navWidth = framed() ? navWidth() : 0;
		windowX -= navWidth;
		windowWidth += navWidth;
		boolean frostStage = liveStage() && (blurredNow || reusingBlur);
		boolean freshBlur = blurredNow;
		if (frostStage) {
			blurredNow = false;
			reusingBlur = false;
		}
		if (blurredNow) {
			blurredNow = false;
			if (glassLook() && net.veloclient.velo.client.gui.glass.SharpFrame.prepareBoth()) {
				// frosted only behind the window, the game around it stays sharp (the blurred copy is kept for the next frames)
				net.veloclient.velo.client.gui.glass.SharpFrame.drawOutside(context, this.width, this.height, windowX, windowY, windowWidth, windowHeight,
						Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.radius(14f)));
			}
		} else if (reusingBlur) {
			reusingBlur = false;
			net.veloclient.velo.client.gui.glass.SharpFrame.drawBlurredInside(context, this.width, this.height, windowX, windowY, windowWidth, windowHeight,
					Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.radius(14f)));
		}
		boolean live = liveStage();
		windowX += navWidth;   // the page's own geometry, for its see-through preview
		windowWidth -= navWidth;
		// Locker and Store are open like the launcher's: no window, floating sheets and the world in between
		int[] open = stageRect();
		int[] hole = open == null && openProgress > 0.97f && !closing ? windowHole() : null;
		windowX -= navWidth;
		windowWidth += navWidth;
		boolean bare = titleLayout();
		// one menu: in game every page is the same panel over the same veil as the modules page
		boolean unified = framed() && !overScene() && (glassLook() || VeloStyle.classic() || look.style.equals("classic"));
		float splitNow = 0f;
		if (!warming && !bare && !overScene()) {
			splitNow = stepSplit(open != null, !handedOff && !closing);
		}
		if (open != null && !bare && !overScene()) {
			rememberSeams(open);
		}
		if (frostStage) {
			frostPanels(context, windowX, windowX + windowWidth, splitNow, freshBlur);
		}
		if (splitNow > 0.001f) {
			hole = null;
		}
		int veil = menuVeil();
		int dimMax = unified || splitNow > 0.001f ? Math.round((veil >>> 24) * (1f - splitNow))
				: Math.round(look.dim * 2.55f * (glassLook() ? 0.15f : 1f));   // glass: barely a veil - the game around the window stays clear
		int dimRgb = unified ? veil & 0x00FFFFFF : 0;
		net.veloclient.velo.client.gui.title.TitleKit.floating = bare;
		if (live && splitNow > 0.999f || bare) {
			// the world stays as it is
		} else if (hole == null) {
			context.fill(0, 0, this.width, this.height, (int) (dimMax * openProgress) << 24 | dimRgb);
		} else {
			// dim everything but the hole (the world shows through it untouched)
			int dim = (int) (dimMax * openProgress) << 24 | dimRgb;
			context.fill(0, 0, this.width, hole[1], dim);
			context.fill(0, hole[1] + hole[3], this.width, this.height, dim);
			context.fill(0, hole[1], hole[0], hole[1] + hole[3], dim);
			context.fill(hole[0] + hole[2], hole[1], this.width, hole[1] + hole[3], dim);
			holeCorners(context, hole, dim);
		}

		// Opens with a gentle scale-up + rise, closes with the reverse.
		boolean spring = springAnimation() || shell() || customMotion(look);
		float scale = spring ? springScale : 0.955f + 0.045f * openProgress;
		float rise = spring ? springRise : (1f - openProgress) * 10f;
		float shiftX = customMotion(look) ? motionX : 0f;
		float scaleX = customMotion(look) ? scale * motionSX : scale;
		float scaleY = customMotion(look) ? scale * motionSY : scale;
		context.getMatrices().pushMatrix();
		float centerX = windowX + windowWidth / 2f;
		float centerY = windowY + windowHeight / 2f;
		float sideDx = 0f;
		if (scene) {
			// from the sides: the title layout's two halves part ways, a framed page comes in as one
			scaleX = 1f;
			scaleY = 1f;
			rise = 0f;
			float away = (1f - slideIn) * this.width * 0.5f;
			sideDx = titleLayout() ? away : 0f;
			shiftX = titleLayout() ? 0f : stageRight() && open != null ? -(1f - slideIn) * open[0] : away;
		}
		context.getMatrices().translate(centerX + shiftX, centerY + rise);
		context.getMatrices().scale(scaleX, scaleY);
		context.getMatrices().translate(-centerX, -centerY);

		Theme theme = ThemeManager.active();
		int alpha = (int) (255 * openProgress);
		int radius = look.radius >= 0 ? look.radius : look.style.equals("minimal") ? 6 : glassLook() ? Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.radius(14f)) : VeloStyle.RADIUS_WINDOW;
		if (navWidth > 0) {
			radius = net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.frameRadius(Math.round(this.height / dense()), dense());
		}
		int accentRgb = net.veloclient.velo.client.gui.title.MenuKit.accent() & 0xFFFFFF;
		// glass: one clean edge, no coloured glow; Classic: the solid window from before the glass look
		String style = glassLook() ? "velo" : VeloStyle.classic() ? "classic" : look.style;
		int fullWidth = windowWidth;
		boolean splitting = splitNow > 0.001f && !bare && !overScene() && framed();
		if (splitting) {
			// Locker and Store: the window splits into its panels (and back), never a fade
			int color = menuPanel();
			drawSplit(context, windowX, windowY, windowX + windowWidth, windowY + windowHeight, 1f / dense(), splitNow, radius,
					VeloUi.withAlpha(color, Math.round((color >>> 24) * openProgress)),
					VeloUi.withAlpha(menuEdge(), Math.round((menuEdge() >>> 24) * openProgress)));
		} else if (open == null && !bare && unified) {
			int color = menuPanel();
			int surface = VeloUi.withAlpha(color, Math.round((color >>> 24) * openProgress));
			if (VeloStyle.classic()) {
				VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 3, 3,
						VeloUi.withAlpha(0xFF000000, Math.round(0x50 * openProgress)));
			}
			if (hole == null) {
				VeloDraw.fillRounded(context, windowX, windowY, windowWidth, windowHeight, radius, surface);
			} else {
				fillAroundHole(context, windowX, windowY, windowWidth, windowHeight, radius, hole, surface);
				holeCorners(context, hole, surface);
			}
			VeloDraw.strokeRounded(context, windowX, windowY, windowWidth, windowHeight, radius,
					VeloUi.withAlpha(menuEdge(), Math.round((menuEdge() >>> 24) * openProgress)));
		} else if (open == null && !bare) {
		switch (style) {
			case "minimal" -> {
				// flat: no shadow at all
			}
			case "glow" -> {
				VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 26, 0,
						(Math.round(0x70 * openProgress) << 24) | accentRgb);
				VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 3, 3,
						VeloUi.withAlpha(0xFF000000, Math.round(0x80 * openProgress)));
			}
			case "neon" -> {
				VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 34, 0,
						(Math.round(0x90 * openProgress) << 24) | accentRgb);
				VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 10, 0,
						(Math.round(0xA0 * openProgress) << 24) | accentRgb);
			}
			case "solid", "classic" -> VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 3, 3,
					VeloUi.withAlpha(0xFF000000, Math.round(0x50 * openProgress)));
			default -> {
				// glass: no drop shadow (it shows through the translucent body as a dark band)
				if (!glassLook()) {
					VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 18, 6,
							VeloUi.withAlpha(0xFF000000, Math.round(0x8C * openProgress)));
				}
			}
		}

		// 2026-11: the launcher's ground (#0C0A0A, warm black, a touch of the theme), almost opaque - same look as the launcher.
		int glass = switch (style) {
			case "glass" -> VeloAnim.lerpArgb(0xFF181620, theme.surface() | 0xFF000000, 0.25f);
			case "solid" -> theme.surface() | 0xFF000000;
			case "classic" -> VeloStyle.classicGround();
			case "neon" -> 0xFF07060A;
			case "glow" -> VeloAnim.lerpArgb(0xFF101113, 0xFF000000 | accentRgb, 0.05f);
			default -> 0xFF141418;
		};
		int baseAlpha = switch (style) {
			case "glass" -> 0xA8;
			case "solid" -> 0xFF;
			case "classic" -> VeloStyle.CLASSIC_ALPHA;
			default -> 0xA4;   // frosted glass over the softly blurred game
		};
		if (glassLook()) {
			glass = 0xFF141418;
			baseAlpha = net.veloclient.velo.client.gui.glass.GlassPrefs.tint(0xA4000000) >>> 24;   // Settings > Theme: Glass
		}
		baseAlpha = Math.round(baseAlpha * (1f - look.clear / 100f * 0.75f));
		int surface = (glass & 0x00FFFFFF) | (Math.round(baseAlpha * openProgress) << 24);
		if (hole == null) {
			VeloDraw.fillRounded(context, windowX, windowY, windowWidth, windowHeight, radius, surface);
		} else {
			// The window around a see-through preview. Plain fills that share their edges: clip rects snap to whole
			// GUI pixels, which left hairlines through dense windows.
			fillAroundHole(context, windowX, windowY, windowWidth, windowHeight, radius, hole, surface);
			holeCorners(context, hole, surface);
		}
		if (style.equals("glass")) {
			// a soft sheen across the top, like frosted glass catching light - kept inside the rounded corners (a plain
			// rectangle showed square corners over the round ones, VELO-130)
			int sheenBottom = windowY + Math.min(windowHeight, 90);
			int split = Math.min(sheenBottom, windowY + radius);
			int top = Math.round(0x14 * openProgress);
			int mid = Math.round(top * (1f - (split - windowY - 1) / (float) Math.max(1, sheenBottom - windowY - 1)));
			if (split > windowY + 1 && windowWidth > radius * 2) {
				context.fillGradient(windowX + radius, windowY + 1, windowX + windowWidth - radius, split,
						VeloUi.withAlpha(0xFFFFFFFF, top), VeloUi.withAlpha(0xFFFFFFFF, mid));
			}
			if (sheenBottom > split) {
				context.fillGradient(windowX + 1, split, windowX + windowWidth - 1, sheenBottom, VeloUi.withAlpha(0xFFFFFFFF, mid), 0x00FFFFFF);
			}
		} else if (style.equals("glow") || style.equals("neon")) {
			// the accent rises from the header line
			context.fillGradient(windowX + 1, windowY + 1, windowX + windowWidth - 1, windowY + HEADER_HEIGHT,
					(Math.round((style.equals("neon") ? 0x30 : 0x1C) * openProgress) << 24) | accentRgb, accentRgb);
		}
		if (style.equals("neon") || style.equals("glow")) {
			context.fill(windowX + 1, windowY + HEADER_HEIGHT, windowX + windowWidth - 1, windowY + HEADER_HEIGHT + 1,
					style.equals("neon") ? (Math.round(0x80 * openProgress) << 24) | accentRgb
							: VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x10 * openProgress)));
		}
		int edge = switch (style) {
			case "glass" -> VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x38 * openProgress));
			case "minimal" -> VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x0C * openProgress));
			case "glow" -> (Math.round(0x90 * openProgress) << 24) | accentRgb;
			case "neon" -> (Math.round(0xFF * openProgress) << 24) | VeloAnim.lerpArgb(accentRgb | 0xFF000000, 0xFFFFFFFF, 0.25f) & 0xFFFFFF;
			default -> VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x26 * openProgress));
		};
		VeloDraw.strokeRounded(context, windowX, windowY, windowWidth, windowHeight, radius, edge);
		if (glassLook()) {
			// light catching the top edge
			context.fill(windowX + radius, windowY, windowX + windowWidth - radius, windowY + 1, VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x34 * openProgress)));
		}
		if (style.equals("neon")) {
			VeloDraw.strokeRounded(context, windowX + 1, windowY + 1, windowWidth - 2, windowHeight - 2, Math.max(0, radius - 1),
					(Math.round(0x50 * openProgress) << 24) | accentRgb);
		}
		} else if (!bare && open != null) {
			drawSheets(context, open, navWidth, radius, panelPush());
		} else if (bare && open != null) {
			// straight over the title's bright sky the items' words could not be read: the same dark sheet as the loadouts
			int left = open[0] + open[2] + STAGE_GAP - 8;
			int top = open[1] - 8;
			net.veloclient.velo.client.gui.title.TitleKit.sheet(context, left, top, contentX() + contentWidth() + 8 - left,
					contentBottom() + 4 - top, Math.max(radius, 12), VeloUi.withAlpha(net.veloclient.velo.client.gui.title.TitleKit.SHEET,
							Math.round(0x94 * openProgress)));
		}
		windowWidth = fullWidth;

		windowX += navWidth;
		windowWidth -= navWidth;
		if (splitting && splitNow < 0.999f) {
			// Locker/Store morph: the window stands, its content is carried and uncovered by the moving panels (never a fade)
			float x0 = windowX - navWidth;
			float[][] regions = splitRegions(x0, windowY, x0 + fullWidth, windowY + windowHeight, 1f / dense(), splitNow);
			boolean toSplit = open != null;
			for (float[] region : regions) {
				drawPageIn(context, region, toSplit, delta, alpha, scene, sideDx, look);
			}
			if (toSplit) {
				// the opening between the panels uncovers what stands there (the player), in place
				float[] l = regions[0];
				float[] r = regions[1];
				float[] bottom = regions[2];
				drawPageIn(context, new float[] {l[2], windowY, r[0], bottom[1], 0f, 0f}, false, delta, alpha, scene, sideDx, look);
			}
		} else {
			drawPage(context, mouseX, mouseY, delta, alpha, scene, sideDx, look);
		}

		if (navWidth > 0) {
			float f = dense();
			net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.drawNav(context, VeloDock.active(this), mouseX / f, mouseY / f,
					navFrame(), windowY / f, f, openProgress, false);
		}
		context.getMatrices().popMatrix();
		net.veloclient.velo.client.gui.title.TitleKit.floating = false;
		net.veloclient.velo.client.gui.widget.VeloContextMenu.render(this, context, mouseX, mouseY);
		lastTabs = headerTabs();
		lastTab = headerTab();
		if (settleClock) {
			settleClock = false;
			contentShownAt = System.nanoTime();
		}
	}

	/** The two sheets of an open page over the title's scene: categories left of the stage, items right of it. */
	private void drawSheets(DrawContext context, int[] stage, int navWidth, int radius, float push) {
		int color = VeloUi.withAlpha(net.veloclient.velo.client.gui.title.TitleKit.SHEET, Math.round(0x94 * openProgress));
		radius = Math.max(radius, 12);
		int edge = VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x38 * openProgress));
		int right = stage[0] - STAGE_GAP + 6;
		int left = stage[0] + stage[2] + STAGE_GAP - 6;
		VeloDraw.fillRounded(context, windowX, windowY, right - windowX, windowHeight, radius, color);
		VeloDraw.strokeRounded(context, windowX, windowY, right - windowX, windowHeight, radius, edge);
		VeloDraw.fillRounded(context, left, windowY, windowX + windowWidth - left, windowHeight, radius, color);
		VeloDraw.strokeRounded(context, left, windowY, windowX + windowWidth - left, windowHeight, radius, edge);
	}

	/** How far (px) the Locker's/Store's panels are still out to their sides after arriving from another page. */
	protected float panelPush() {
		return 0f;
	}

	private static final float SLIDE_PX = 24f;
	/** The tab set and tab the last drawn window showed - a new page compares itself with it to know its direction. */
	private static String[] lastTabs;
	private static int lastTab = -1;
	/** When a Locker slot row was last clicked: a switch right after it slides vertically (the slots are a column). */
	private static long slotClickNanos;
	private int slideX;
	private int slideY;
	/** The current page offset while it glides in - parts that must stay put (the Locker's slot column) undo it. */
	private static float pageOffsetX;
	private static float pageOffsetY;

	/** Right edge of a fixed column drawn this frame (the Locker's slots), or MIN_VALUE. */
	private static int fixedStripRight = Integer.MIN_VALUE;

	/** Called while drawing a column that stays put on page switches (excluded from the fade-in). */
	public static void fixedStrip(int right) {
		fixedStripRight = right;
	}

	/** A Locker slot row was clicked (see {@link #slotClickNanos}). */
	public static void noteSlotClick() {
		slotClickNanos = System.nanoTime();
	}

	/** Draws {@code body} where it would be without the page glide (for fixed parts inside the content). */
	public static void unshifted(DrawContext context, Runnable body) {
		if (pageOffsetX == 0f && pageOffsetY == 0f) {
			body.run();
			return;
		}
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(-pageOffsetX, -pageOffsetY);
		try {
			body.run();
		} finally {
			context.getMatrices().popMatrix();
		}
	}

	/**
	 * False while the window still waits for its data (the Store's catalog, the friends list...): it then shows a
	 * loading skeleton instead of half-empty panels - for at most {@link #SKELETON_MAX_NANOS}, so it never hangs.
	 */
	protected boolean contentReady() {
		return true;
	}

	private static final long SKELETON_MAX_NANOS = 1_500_000_000L;
	private final long createdNanos = System.nanoTime();

	private boolean showingSkeleton() {
		return !contentReady() && System.nanoTime() - createdNanos < SKELETON_MAX_NANOS;
	}

	/** The loading skeleton: a title bar and a grid of cards in faint grey with a light sweeping across. */
	private void drawSkeleton(DrawContext context) {
		int x = contentX();
		int y = contentY();
		int w = contentWidth();
		int h = contentBottom() - y;
		int shape = 0x10FFFFFF;
		VeloDraw.fillRounded(context, x, y, Math.min(220, w / 3), 14, 4, shape);
		VeloDraw.fillRounded(context, x, y + 26, w, Math.min(120, h / 3), 10, 0x0AFFFFFF);
		int top = y + 26 + Math.min(120, h / 3) + 16;
		int columns = Math.max(2, w / 150);
		int gap = 10;
		int cw = (w - (columns - 1) * gap) / columns;
		int ch = Math.max(40, Math.min(110, (contentBottom() - top - gap) / 2));
		for (int row = 0; row < 2; row++) {
			for (int c = 0; c < columns; c++) {
				int cy = top + row * (ch + gap);
				if (cy + ch > contentBottom()) {
					continue;
				}
				VeloDraw.fillRounded(context, x + c * (cw + gap), cy, cw, ch, 9, 0x0AFFFFFF);
				VeloDraw.fillRounded(context, x + c * (cw + gap) + 10, cy + ch - 24, Math.min(cw - 20, 80), 8, 3, shape);
			}
		}
		float sweep = (System.nanoTime() / 1_000_000L % 1200) / 1200f;
		int band = Math.max(60, w / 4);
		int bx = x - band + Math.round((w + band) * sweep);
		context.enableScissor(x, y, x + w, contentBottom());
		VeloDraw.fillRounded(context, bx, y, band, h, 0, 0x08FFFFFF);
		context.disableScissor();
	}

	/** Draws a subclass's header extras (coins, actions) right-aligned before {@link #headerRight()}. */
	/** A rect {x, y, w, h} left out of the window body (and the dim), so the game shows through it - or null. */
	protected int[] windowHole() {
		return null;
	}

	/** A rounded body with {@code hole} left out. */
	private static void fillAroundHole(DrawContext context, int x, int y, int w, int h, int radius, int[] hole, int color) {
		int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
		for (int row = 0; row < r; row++) {
			double dy = r - row - 0.5;
			int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
			fillOutside(context, x + inset, y + row, x + w - inset, y + row + 1, hole, color);
			fillOutside(context, x + inset, y + h - row - 1, x + w - inset, y + h - row, hole, color);
		}
		fillOutside(context, x, y + r, x + w, y + h - r, hole, color);
	}

	/** Fills the rect minus the hole, as up to four pieces. */
	private static void fillOutside(DrawContext context, int x0, int y0, int x1, int y1, int[] hole, int color) {
		int top = Math.max(y0, Math.min(y1, hole[1]));
		int bottom = Math.max(top, Math.min(y1, hole[1] + hole[3]));
		if (top > y0) {
			context.fill(x0, y0, x1, top, color);
		}
		if (y1 > bottom) {
			context.fill(x0, bottom, x1, y1, color);
		}
		if (bottom > top) {
			context.fill(x0, top, Math.max(x0, Math.min(x1, hole[0])), bottom, color);
			context.fill(Math.min(x1, Math.max(x0, hole[0] + hole[2])), top, x1, bottom, color);
		}
	}

	/** The hole's frame is rounded (radius {@link #HOLE_RADIUS}): fill its four corners outside that curve with {@code color}. */
	private static void holeCorners(DrawContext context, int[] hole, int color) {
		int r = HOLE_RADIUS;
		int x0 = hole[0];
		int y0 = hole[1];
		int x1 = hole[0] + hole[2];
		int y1 = hole[1] + hole[3];
		for (int row = 0; row < r; row++) {
			double dy = r - row - 0.5;
			int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
			if (inset <= 0) {
				continue;
			}
			context.fill(x0, y0 + row, x0 + inset, y0 + row + 1, color);
			context.fill(x1 - inset, y0 + row, x1, y0 + row + 1, color);
			context.fill(x0, y1 - row - 1, x0 + inset, y1 - row, color);
			context.fill(x1 - inset, y1 - row - 1, x1, y1 - row, color);
		}
	}

	/** Corner radius of a see-through preview's frame (ModuleConfigScreen strokes it with the same radius). */
	protected static final int HOLE_RADIUS = 8;

		protected void renderHeaderExtras(DrawContext context, int mouseX, int mouseY) {
	}

	/** Clicks on header extras a subclass draws (coins, actions); true when handled. */
	protected boolean headerClick(int mouseX, int mouseY) {
		return false;
	}

	// ---- Header: big title + launcher-style underline tabs ----

	/** Tabs shown next to the title in the header (launcher look), or null for none. */
	protected String[] headerTabs() {
		return null;
	}

	/** The selected header tab. */
	protected int headerTab() {
		return -1;
	}

	protected void selectHeaderTab(int index) {
	}

	/** A small accent badge after a tab's label ("NEW"), or null. */
	protected String headerTabBadge(int index) {
		return null;
	}

	/** Where header extras (coins, actions) may start from the right: subclasses draw them left of this x. */
	/** The left edge of the buttons a window draws in its header (the tabs end before it). */
	protected int headerExtrasLeft() {
		return headerRight();
	}

	protected int headerRight() {
		if (pageHeader()) {
			return (headerSearch() ? headerSearchRect()[0] : closeButtonX() - Math.round(29f * pageUnit())) - 8;
		}
		return closeButtonX() - 8;
	}

	private int[] tabX = new int[0];

	/** Where the header tabs end (x), so header extras can stay clear of them; 0 without tabs. */
	protected int headerTabsEnd() {
		return tabX.length == 0 || tabW == null || tabW.length != tabX.length ? 0 : tabX[tabX.length - 1] + tabW[tabX.length - 1];
	}
	private int[] tabW = new int[0];

	private void renderHeader(DrawContext context, int mouseX, int mouseY, int alpha) {
		String[] tabs = headerTabs();
		if (!pageHeader()) {
			renderPillHeader(context, mouseX, mouseY, alpha, tabs);
			return;
		}
		if (tabsInColumn()) {
			// Locker/Store: the categories stand in their column, the header is the same as everywhere
			if (tabs != null) {
				context.getMatrices().pushMatrix();
				context.getMatrices().translate(columnPush, 0f);
				drawColumnTabs(context, tabs, mouseX, mouseY, alpha);
				context.getMatrices().popMatrix();
			}
			tabs = null;
		}
		int n = tabs == null ? 0 : tabs.length;
		String[] badges = new String[n];
		for (int i = 0; i < n; i++) {
			badges[i] = headerTabBadge(i);
		}
		float f = dense();
		int shift = sideShift();
		float[][] boxes = net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.drawPageHeader(context, this.title.getString(), tabs, badges,
				headerTab(), mouseX / f, mouseY / f, (windowX + shift) / f, windowY / f, (windowWidth - shift) / f, f, alpha / 255f);
		minimizeBox = boxes[n + 1];
		if (headerSearch()) {
			float cut = stagePanelLeft() / f - boxes[n + 2][0];
			if (cut > 0f) {
				boxes[n + 2][0] += cut;
				boxes[n + 2][2] = Math.max(0f, boxes[n + 2][2] - cut);
			}
			net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.drawSearchShortcut(context, boxes[n + 2], mouseX / f, mouseY / f, f, alpha / 255f);
		}
		tabX = new int[n];
		tabW = new int[n];
		for (int i = 0; i < n; i++) {
			tabX[i] = Math.round(boxes[i][0] * f);
			tabW[i] = Math.round(boxes[i][2] * f);
		}
	}

	/** The header's minimize button as last drawn, gui px. */
	private float[] minimizeBox;

	/** Whether the header carries the shortcut to the module search; false for a page with a search of its own. */
	protected boolean headerSearch() {
		return true;
	}

	/** Where the header's search box stands, {x, y, w, h} in window units: a page's own search field goes there. */
	protected int[] headerSearchRect() {
		float u = pageUnit();
		int w = Math.round(Math.max(90f, Math.min(170f, windowWidth / u * 0.3f)) * u);
		int x = closeButtonX() - Math.round(37f * u) - w;
		int min = stagePanelLeft();
		if (x < min) {
			w = Math.max(0, w - (min - x));
			x = min;
		}
		return new int[] {x, closeButtonY(), w, closeSize()};
	}

	/** Where the content of a stage page's right panel begins (window units): nothing of that panel reaches further left. */
	private int stagePanelLeft() {
		int[] stage = liveStage() || hasStage() ? stageRect() : null;
		return stage == null ? Integer.MIN_VALUE / 2 : stage[0] + stage[2] + STAGE_GAP + 4;
	}

	/** How far (window units) the folding sidebar still reaches past its final width. */
	private int sideShift() {
		float f = dense();
		return framed() ? Math.round(net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.sideShift(Math.round(this.width / f),
				Math.round(this.height / f)) * f) : 0;
	}

	/** Minimize and search in a page header; true when the click was one of them. */
	private boolean headerButtonClick(double mouseX, double mouseY) {
		if (!pageHeader()) {
			return false;
		}
		float f = dense();
		float[] m = minimizeBox;
		if (m != null && mouseX >= m[0] * f && mouseX < (m[0] + m[2]) * f && mouseY >= m[1] * f && mouseY < (m[1] + m[3]) * f) {
			markHandoff();
			net.veloclient.velo.client.sound.VeloUiSounds.collapse();
			this.client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().panel());
			return true;
		}
		int[] r = headerSearchRect();
		if (headerSearch() && mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
			markHandoff();
			this.client.setScreen(returnScreen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen drawer ? drawer
					: new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			return true;
		}
		return false;
	}

	private static final Identifier LOGO = Identifier.of("velo-client", "textures/icon/logo.png");
	private float pillX = -1;
	private float pillW;

	private void renderPillHeader(DrawContext context, int mouseX, int mouseY, int alpha, String[] tabs) {
		// logo, title capitals and tab pills share one centre line: the header's middle (measured on screen 2026-12-05 -
		// the capitals sat 3.5 px above the logo's centre)
		int logo = framed() || titleLayout() ? -7 : 14;   // inside the menu's frame the navigation already carries the logo
		int ly = windowY + (HEADER_HEIGHT - logo) / 2;
		int gs = net.veloclient.velo.client.util.ClientCompat.guiScale();
		Identifier tex = net.veloclient.velo.client.gui.drawer.CrispIcons.get(LOGO, logo * gs);
		if (tex != null && logo > 0) {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(windowX + PADDING, ly);
			context.getMatrices().scale(1f / gs, 1f / gs);
			context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0f, 0f, logo * gs, logo * gs, logo * gs, logo * gs,
					logo * gs, logo * gs, VeloUi.withAlpha(0xFFFFFFFF, alpha));
			context.getMatrices().popMatrix();
		}
		boolean scene = titleLayout();   // only the windowless title layout takes the big heading, a framed window its own
		Text title = net.veloclient.velo.client.gui.title.MenuKit.title13(this.title.getString());
		int tx = windowX + PADDING + logo + 7;
		int titleY = windowY + (HEADER_HEIGHT - 10) / 2 + 1;
		// Geist 13's capitals sit high in the line: 2.5 px down, snapped to whole screen pixels so the text stays crisp
		float drop = Math.round(2.5f * gs) / (float) gs;
		int titleW = this.textRenderer.getWidth(title);
		if (scene) {
			// the title's type is cut per GUI scale: drawn in GUI pixels even on a dense window
			float f = dense();
			context.getMatrices().pushMatrix();
			context.getMatrices().scale(f, f);
			net.veloclient.velo.client.gui.title.TitleKit.heading(context, this.title.getString(), tx / f, (windowY + HEADER_HEIGHT / 2f) / f,
					VeloUi.withAlpha(0xFFFFFFFF, alpha));
			context.getMatrices().popMatrix();
			titleW = Math.round(net.veloclient.velo.client.gui.title.TitleKit.headingWidth(this.title.getString()) * f);
		} else {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(0f, drop);
			net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer,
					net.veloclient.velo.client.gui.title.MenuKit.fit(this.textRenderer, title, windowWidth - PADDING * 2 - 60), tx, titleY,
					VeloUi.withAlpha(0xFFFFFFFF, alpha));
			context.getMatrices().popMatrix();
		}
		if (tabs == null || tabs.length == 0 || tabsInColumn()) {
			tabX = new int[0];
			if (tabs != null && tabsInColumn()) {
				context.getMatrices().pushMatrix();
				context.getMatrices().translate(columnPush, 0f);
				drawColumnTabs(context, tabs, mouseX, mouseY, alpha);
				context.getMatrices().popMatrix();
			}
			return;
		}
		int h = 18;
		int y = windowY + (HEADER_HEIGHT - h) / 2;
		int x = tx + titleW + 14;
		tabX = new int[tabs.length];
		tabW = new int[tabs.length];
		Text[] labels = new Text[tabs.length];
		int[] textW = new int[tabs.length];
		int content = 0;
		for (int i = 0; i < tabs.length; i++) {
			labels[i] = net.veloclient.velo.client.gui.title.MenuKit.uiBold(tabs[i]);
			String badge = headerTabBadge(i);
			textW[i] = this.textRenderer.getWidth(labels[i]) + (badge == null ? 0 : this.textRenderer.getWidth(net.veloclient.velo.client.gui.title.MenuKit.small(badge)) + 10);
			content += textW[i];
		}
		// the tabs get tighter until they end before the header's buttons (the Store's coins, Locker...)
		int limit = headerExtrasLeft() - 10;
		int pad = 9;
		while (pad > 4 && x + 4 + content + pad * 2 * tabs.length > limit) {
			pad--;
		}
		int total = 4;
		for (int i = 0; i < tabs.length; i++) {
			tabW[i] = textW[i] + pad * 2;
			tabX[i] = x + total - 2;
			total += tabW[i];
		}
		int active = headerTab();
		if (active >= 0 && active < tabs.length) {
			if (pillX < 0) {
				pillX = tabX[active];
				pillW = tabW[active];
			}
			pillX += (tabX[active] - pillX) * 0.25f;
			pillW += (tabW[active] - pillW) * 0.25f;
			VeloDraw.fillRounded(context, pillX, y + 2, pillW, h - 4, (h - 4) / 2f, VeloUi.withAlpha(scene ? net.veloclient.velo.client.gui.title.TitleKit.accent() : net.veloclient.velo.client.gui.title.MenuKit.accent(), alpha));
		}
		int textY = y + (h - 8) / 2 + 1;
		for (int i = 0; i < tabs.length; i++) {
			boolean on = i == active;
			boolean hovered = !on && mouseX >= tabX[i] && mouseX < tabX[i] + tabW[i] && mouseY >= y && mouseY < y + h;
			float under = active < 0 || active >= tabs.length ? 0f
					: Math.max(0f, Math.min(1f, (Math.min(tabX[i] + tabW[i], pillX + pillW) - Math.max(tabX[i], pillX)) / (float) tabW[i]));
			int fill = scene ? net.veloclient.velo.client.gui.title.TitleKit.accent() : net.veloclient.velo.client.gui.title.MenuKit.accent();
			int onFill = net.veloclient.velo.client.gui.widget.VeloAnim.inkOn(fill);
			int color = net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(on || hovered ? 0xFFFFFFFF : 0xB8FFFFFF, onFill, under);
			net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, labels[i], tabX[i] + pad, textY,
					VeloUi.withAlpha(color, Math.round(((color >>> 24) & 0xFF) * alpha / 255f)));
			String badge = headerTabBadge(i);
			if (badge != null) {
				int bx = tabX[i] + pad + this.textRenderer.getWidth(labels[i]) + 4;
				int bw = this.textRenderer.getWidth(net.veloclient.velo.client.gui.title.MenuKit.small(badge)) + 6;
				VeloDraw.fillRounded(context, bx, textY - 1, bw, 10, 5, VeloUi.withAlpha(net.veloclient.velo.client.gui.title.MenuKit.accent(), alpha));
				net.veloclient.velo.client.gui.title.MenuKit.text(context, this.textRenderer, net.veloclient.velo.client.gui.title.MenuKit.small(badge),
						bx + 3, textY + 1, VeloUi.withAlpha(net.veloclient.velo.client.gui.title.MenuKit.onAccent(), alpha));
			}
		}
	}

	private boolean clickHeaderTab(double mouseX, double mouseY) {
		String[] column = tabsInColumn() ? headerTabs() : null;
		for (int i = 0; column != null && i < column.length; i++) {
			int[] r = columnBox(i, column.length);
			if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
				if (i != headerTab()) {
					selectHeaderTab(i);
					restartPageIn();
					net.veloclient.velo.client.sound.VeloUiSounds.tab();
				}
				return true;
			}
		}
		for (int i = 0; i < tabX.length; i++) {
			if (mouseX >= tabX[i] - 6 && mouseX < tabX[i] + tabW[i] + 6 && mouseY >= windowY && mouseY < (pageHeader() ? contentY() : windowY + HEADER_HEIGHT)) {
				if (i != headerTab()) {
					selectHeaderTab(i);
					restartPageIn();
					net.veloclient.velo.client.sound.VeloUiSounds.tab();
				}
				return true;
			}
		}
		return false;
	}

	/** Stage pages don't glide (the world stands still): after a tab switch the right panel's content fades in instead. */
	private void fadeInItems(DrawContext context) {
		float left = 1f - pageIn();
		int[] stage = handedOff && liveStage() ? stageRect() : null;
		if (stage == null || left <= 0.01f) {
			return;
		}
		int x = stage[0] + stage[2] + STAGE_GAP;
		int color = menuPanel();
		VeloDraw.fillRounded(context, x, stage[1], contentX() + contentWidth() - x, stage[3], 8,
				VeloUi.withAlpha(color, Math.round(230 * left)));
	}

	/** When the current page appeared - pages fade/slide in from this (see {@link #pageIn()}). */
	private long contentShownAt = System.nanoTime();

	/** 0..1 eased progress of the current page's entrance (after a tab switch). */
	protected float pageIn() {
		var look = net.veloclient.velo.client.gui.title.ScreenLook.menu();
		if (look.pages.equals("none")) {
			return 1f;
		}
		float t = Math.min(1f, (System.nanoTime() - contentShownAt) / (320_000_000f / look.speed));
		return 1f - (float) Math.pow(1f - t, 3);
	}

	/** The part of the window that fades in on a page switch: {x, y, w, h} (default: all of the content). */
	protected int[] pageArea() {
		int[] stage = stageRect();
		if (stage != null && titleLayout()) {
			int x = stage[0] + stage[2] + STAGE_GAP;
			return new int[] {x, stage[1], contentX() + contentWidth() - x, stage[3]};
		}
		if (stage != null) {
			return new int[] {contentX(), stage[1], stage[0] - STAGE_GAP - contentX(), stage[3]};
		}
		return new int[] {contentX(), contentY(), contentWidth(), contentBottom() - contentY()};
	}

	/** Restarts the page entrance (call when a subclass switches pages its own way). */
	protected void restartPageIn() {
		contentShownAt = System.nanoTime();
		settleClock = true;
		// Which way to glide: compared with the tab the last window showed, if it was the same set of tabs.
		slideX = 0;
		slideY = 1;   // no tab to compare with (a sidebar switch): the new content comes up into place
		int now = headerTab();
		String[] tabs = headerTabs();
		if (now >= 0 && lastTab >= 0 && now != lastTab && tabs != null && java.util.Arrays.equals(tabs, lastTabs)) {
			int direction = Integer.signum(now - lastTab);
			if (System.nanoTime() - slotClickNanos < 400_000_000L) {
				slideY = direction;
			} else {
				slideY = 0;
				slideX = direction;
			}
		}
	}

	private static final int CLOSE_SIZE = 22;   // big enough to hit, and clear of header buttons
	private float closeHover;
	private long lastFrameNanos;

	private int closeSize() {
		return pageHeader() ? Math.round(24f * pageUnit()) : CLOSE_SIZE;
	}

	private int closeButtonX() {
		if (pageHeader()) {
			return windowX + windowWidth - Math.round(14f * pageUnit()) - closeSize();
		}
		return windowX + windowWidth - 7 - CLOSE_SIZE;
	}

	private int closeButtonY() {
		return pageHeader() ? windowY + Math.round(12f * pageUnit()) : windowY + (HEADER_HEIGHT - CLOSE_SIZE) / 2;
	}

	private boolean isOverClose(double mouseX, double mouseY) {
		return mouseX >= closeButtonX() - 2 && mouseX <= closeButtonX() + closeSize() + 2
				&& mouseY >= closeButtonY() - 2 && mouseY <= closeButtonY() + closeSize() + 2;
	}

	/**
	 * Hook for windows that draw their own panels: runs inside the window's open/scale transform,
	 * after the frame and before child widgets, so widgets (text fields...) end up on top of it.
	 */
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	/** Hook drawn after the child widgets (inside the window transform): text or badges over previews. */
	protected void renderOverlayLayer(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		int mouseX = (int) click.x();
		int mouseY = (int) click.y();
		if (net.veloclient.velo.client.gui.widget.VeloContextMenu.click(this, click.x(), click.y())) {
			return true;
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && net.veloclient.velo.client.gui.widget.VeloScrollRegion.pressScrollbar(this, click.x(), click.y())) {
			return true;
		}
		if (shell() && MenuShell.click(this, shellState, ((MenuPage) this).railId(), click.x(), click.y())) {
			return true;
		}
		boolean overWindow = mouseX >= windowX && mouseX < windowX + windowWidth && mouseY >= windowY && mouseY < windowY + windowHeight;
		if (!overWindow && click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && framed() && VeloDock.click(this, click.x() / dense(), click.y() / dense())) {
			return true;
		}
		// column categories stand anywhere beside the stage; page-header pills sit below the title row
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && (tabsInColumn() || mouseY >= windowY && mouseY < Math.max(contentY(), windowY + HEADER_HEIGHT))
				&& clickHeaderTab(mouseX, mouseY)) {
			return true;
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && isOverClose(mouseX, mouseY)) {
			requestClose();
			return true;
		}
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && headerButtonClick(mouseX, mouseY)) {
			return true;
		}
		if (mouseY >= windowY && mouseY <= windowY + Math.max(HEADER_HEIGHT, titleRow())) {
			if (headerClick(mouseX, mouseY)) {
				return true;
			}
			if (mouseX >= windowX && mouseX <= windowX + windowWidth) {
				draggingHeader = !framed() && !titleLayout();
				dragOffsetX = mouseX - windowX;
				dragOffsetY = mouseY - windowY;
				return true;
			}
		}
		// Rows of a scroll list may stick out past its visible area (partly scrolled-in tiles);
		// those hidden parts must not swallow clicks meant for buttons drawn over them.
		boolean anyClipped = false;
		for (var child : this.children()) {
			if (net.veloclient.velo.client.gui.widget.VeloScrollRegion.clipsClick(child, click.x(), click.y())) {
				anyClipped = true;
				break;
			}
		}
		if (anyClipped) {
			for (var child : this.children()) {
				if (net.veloclient.velo.client.gui.widget.VeloScrollRegion.clipsClick(child, click.x(), click.y())) {
					continue;
				}
				if (child.mouseClicked(click, doubled)) {
					this.setFocused(child);
					this.setDragging(true);
					return true;
				}
			}
			return false;
		}
		boolean handled = velo$superMouseClicked(click, doubled);
		if (!handled && click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && (onStage(mouseX, mouseY) || !overWindow && (overScene() || liveStage()))) {
			turningStage = true;
			return true;
		}
		return handled;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (!stageScene && onStage(mouseX, mouseY)) {
			LiveStage.zoom(verticalAmount);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (net.veloclient.velo.client.gui.widget.VeloScrollRegion.dragScrollbar(click.y())) {
			return true;
		}
		if (turningStage) {
			if (overScene()) {
				float pixels = net.veloclient.velo.client.util.ClientCompat.guiScale() / dense();
				net.veloclient.velo.client.lobby.Lobby.drag((float) offsetX * pixels, (float) offsetY * pixels);
				return true;
			}
			LiveStage.rotate(offsetX, offsetY);
			return true;
		}
		if (draggingHeader) {
			windowX = (int) (click.x() - dragOffsetX);
			windowY = (int) (click.y() - dragOffsetY);
			// Keep the whole window (not just the header) reachable - never
			// let it drag fully or partially off-screen.
			windowX = Math.max(0, Math.min(windowX, Math.max(0, this.width - windowWidth)));
			windowY = Math.max(0, Math.min(windowY, Math.max(0, this.height - windowHeight)));
			if (shell()) {
				MenuShell.savedX = windowX;
				MenuShell.savedY = windowY;
			}
			layoutContent();
			return true;
		}
		return velo$superMouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		turningStage = false;
		if (net.veloclient.velo.client.gui.widget.VeloScrollRegion.releaseScrollbar()) {
			return true;
		}
		if (draggingHeader) {
			draggingHeader = false;
			return true;
		}
		return velo$superMouseReleased(click);
	}

	protected void requestClose() {
		if (!(returnScreen instanceof VeloWindow next && next.liveStage())) {
			LiveStage.leave();   // the camera flies home while the window fades
		}
		if (!closing && shell() && returnScreen instanceof MenuPage) {
			// one window: Esc on any page closes the menu, it doesn't walk back through the pages you visited
			returnScreen = null;
		}
		if (!closing) {
			closingAtNanos = System.nanoTime();
			if (returnScreen == null && (springAnimation() || handedOff || shell())) {
				net.veloclient.velo.client.sound.VeloUiSounds.menuClose();
			}
		}
		closing = true;
	}

	/**
	 * True for windows that open with a spring (the Velo menu): a quick fade with a slight overshoot in scale on the
	 * way in, a short ease-in shrink on the way out. Time-based, so it looks the same at any frame rate.
	 */
	protected boolean springAnimation() {
		return false;
	}

	/** Customize motion: offsets and per-axis scale of the open/close animation (beside springScale / springRise). */
	private float motionX;
	private float motionSX = 1f;
	private float motionSY = 1f;

	private boolean customMotion(net.veloclient.velo.client.gui.title.ScreenLook.Menu look) {
		return !(look.open.equals("spring") && look.close.equals("spring") && look.speed == 1f);
	}

	/** The chosen open / close animation, time-based (same at any frame rate), at the chosen speed. */
	private void customStep(net.veloclient.velo.client.gui.title.ScreenLook.Menu look) {
		long now = System.nanoTime();
		if (openedAtNanos < 0) {
			openedAtNanos = now;
		}
		String kind = closing ? look.close : look.open;
		if (kind.equals("spring")) {
			// Velo's own, just at another speed
			long shift = (long) ((now - (closing ? closingAtNanos : openedAtNanos)) * (look.speed - 1f));
			long realOpen = openedAtNanos;
			long realClose = closingAtNanos;
			if (closing) {
				closingAtNanos -= shift;
			} else {
				openedAtNanos -= shift;
			}
			springStep();
			openedAtNanos = realOpen;
			closingAtNanos = realClose;
			motionX = 0f;
			motionSX = 1f;
			motionSY = 1f;
			return;
		}
		float ms = closing ? (kind.equals("fold") ? 260f : 200f) : kind.equals("drop") ? 620f : kind.equals("pop") ? 460f : 360f;
		float t = kind.equals("none") ? 1f : Math.min(1f, (now - (closing ? closingAtNanos : openedAtNanos)) / (ms * 1_000_000f / look.speed));
		// k: how "there" the window is (1 = fully open)
		float k = closing ? 1f - t * t * t : 1f - (float) Math.pow(1f - t, 3);
		openProgress = Math.min(1f, kind.equals("drop") || kind.startsWith("slide") ? Math.min(1f, k * 1.6f) : k);
		springScale = 1f;
		springRise = 0f;
		motionX = 0f;
		motionSX = 1f;
		motionSY = 1f;
		float away = 1f - k;
		switch (kind) {
			case "zoom" -> springScale = 0.82f + 0.18f * k;
			case "pop" -> {
				float c1 = 1.70158f * 1.4f;
				float c3 = c1 + 1f;
				float back = 1f + c3 * (float) Math.pow(t - 1f, 3) + c1 * (float) Math.pow(t - 1f, 2);
				springScale = 0.6f + 0.4f * back;
			}
			case "slide-up" -> springRise = away * 60f * (closing ? -1f : 1f);
			case "slide-down" -> springRise = away * -60f * (closing ? -1f : 1f);
			case "slide-left" -> motionX = away * 90f * (closing ? -1f : 1f);
			case "slide-right" -> motionX = away * -90f * (closing ? -1f : 1f);
			case "drop" -> {
				// falls in from above and settles with a small bounce
				springRise = -(1f - bounce(t)) * (this.height * 0.7f);
			}
			case "unfold" -> {
				motionSY = Math.max(0.02f, k);
				springScale = 1f;
			}
			case "fold" -> motionSY = Math.max(0.02f, k);
			default -> {
				// fade: just the opacity
			}
		}
		if (closing && t >= 1f) {
			openProgress = 0f;
		}
	}

	private static float bounce(float t) {
		float n1 = 7.5625f;
		float d1 = 2.75f;
		if (t < 1 / d1) {
			return n1 * t * t;
		} else if (t < 2 / d1) {
			t -= 1.5f / d1;
			return n1 * t * t + 0.75f;
		} else if (t < 2.5 / d1) {
			t -= 2.25f / d1;
			return n1 * t * t + 0.9375f;
		}
		t -= 2.625f / d1;
		return n1 * t * t + 0.984375f;
	}

	private void springStep() {
		long now = System.nanoTime();
		if (openedAtNanos < 0) {
			openedAtNanos = now;
		}
		if (!closing) {
			float t = Math.min(1f, (now - openedAtNanos) / 420_000_000f);
			openProgress = 1f - (float) Math.pow(1f - Math.min(1f, t * 1.6f), 3);
			// Back-out: 0.9 -> a hair over 1 -> 1.
			float c1 = 1.4f;
			float c3 = c1 + 1f;
			float back = 1f + c3 * (float) Math.pow(t - 1f, 3) + c1 * (float) Math.pow(t - 1f, 2);
			springScale = 0.9f + 0.1f * back;
			springRise = (1f - openProgress) * 16f;
		} else {
			float t = Math.min(1f, (now - closingAtNanos) / 170_000_000f);
			float in = t * t * t;
			openProgress = Math.min(openProgress, 1f - in);
			springScale = 1f - 0.05f * in;
			springRise = -4f * in;
			if (t >= 1f) {
				openProgress = 0f;
			}
		}
	}

	/**
	 * Closes with the normal scale-down animation but always lands on
	 * gameplay, no matter how many Velo screens deep this one is nested
	 * (e.g. a module's settings screen returns to the main panel by
	 * default) - used by the panel-toggle keybind, which should back all
	 * the way out in one press rather than pop just one level.
	 */
	public void closeToGame() {
		this.returnScreen = null;
		requestClose();
	}

	@Override
	public void close() {
		requestClose();
	}

	// ---- 1.21.1: vanilla input still comes as numbers; the screens use 1.21.9's event objects ----

	//? if <1.21.5 {
	/*public boolean keyPressed(net.veloclient.velo.client.compat.KeyInput input) {
		return super.keyPressed(input.key(), input.scancode(), input.modifiers());
	}

	@Override
	public boolean keyPressed(int key, int scancode, int modifiers) {
		return keyPressed(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}

	public boolean keyReleased(net.veloclient.velo.client.compat.KeyInput input) {
		return super.keyReleased(input.key(), input.scancode(), input.modifiers());
	}

	@Override
	public boolean keyReleased(int key, int scancode, int modifiers) {
		return keyReleased(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}

	public boolean charTyped(net.veloclient.velo.client.compat.CharInput input) {
		return super.charTyped((char) input.codepoint(), input.modifiers());
	}

	@Override
	public boolean charTyped(char chr, int modifiers) {
		return charTyped(new net.veloclient.velo.client.compat.CharInput(chr, modifiers));
	}
	*///?}
	private boolean velo$superMouseClicked(net.minecraft.client.gui.Click c, boolean d) {
		//? if <1.21.5 {
		/*return super.mouseClicked(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseClicked(c, d);
		//?}
	}

	private boolean velo$superMouseDragged(net.minecraft.client.gui.Click c, double dx, double dy) {
		//? if <1.21.5 {
		/*return super.mouseDragged(c.x(), c.y(), c.button(), dx, dy);
		*///?} else {
		return super.mouseDragged(c, dx, dy);
		//?}
	}

	private boolean velo$superMouseReleased(net.minecraft.client.gui.Click c) {
		//? if <1.21.5 {
		/*return super.mouseReleased(c.x(), c.y(), c.button());
		*///?} else {
		return super.mouseReleased(c);
		//?}
	}

	//? if <1.21.5 {
	/*@Override
	public boolean mouseClicked(double x, double y, int button) {
		return mouseClicked(new net.veloclient.velo.client.compat.Click(x, y, button), net.veloclient.velo.client.compat.Click.doubled(x, y, button));
	}

	@Override
	public boolean mouseReleased(double x, double y, int button) {
		return mouseReleased(new net.veloclient.velo.client.compat.Click(x, y, button));
	}

	@Override
	public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
		return mouseDragged(new net.veloclient.velo.client.compat.Click(x, y, button), dx, dy);
	}
	*///?}

	@Override
	public void removed() {
		net.veloclient.velo.client.util.TypingClaim.set(this, false);
		super.removed();
	}
}

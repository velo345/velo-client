package net.veloclient.velo.client.gui.drawer;

import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.title.QuickToggles;
import net.veloclient.velo.client.gui.widget.ModuleIcons;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloNavIcons;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.MenuShell;
import net.veloclient.velo.client.gui.window.ModuleScenes;
import net.veloclient.velo.client.hud.HudManager;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.profile.VeloProfileManager;
import net.veloclient.velo.client.profile.VeloProfileStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * R-Shift (2026-11-24 redesign, design/rshift-drawer/): the game stays visible and the HUD is editable right away -
 * drag an element, pull its corner to scale it, click it for its settings - while a glass drawer on the right holds
 * everything else: search, pinned modules, the categories, each module's settings, profiles, and a dock for Locker,
 * Friends, Clips, World Map and Settings.
 *
 * <p>The drawer can slide away for room (and slides away by itself while you move something near it), HUD modules can be
 * dragged out of it onto the screen, and it keeps its own size: everything in it is laid out on a 540-unit-high canvas
 * scaled to the window, so Minecraft's GUI scale never makes it huge or tiny.
 */
public final class VeloDrawerScreen extends Screen implements net.veloclient.velo.client.gui.window.ModuleConfigScreen.Reopenable {

	// ---- the drawer's own coordinate system: the screen is always REF_H units high ----
	private static final float REF_H = 540f;
	/** The full menu (and every page of it) at most this big, and this much screen left free around it. */
	private static final float FULL_W = 850f;
	private static final float FULL_H = 410f;
	private static final float FULL_SIDE = 64f;
	private static final float FULL_TOP = 126f;
	/** The panel stops this much short of the screen's top and bottom margin. */
	private static final float PANEL_INSET = 50f;
	private static final float DW = 300f;   // drawer width
	private static final float M = 10f;     // gap to the screen edge
	private static final float HEADER = 44f;
	private static final float PAD = 12f;
	private static final float ROW = 26f;
	// animation times (seconds), linear progress + easing curves: calm, not snappy
	private static final float OPEN_TIME = 0.34f;
	private static final float PAGE_TIME = 0.36f;
	private static final float EXPAND_TIME = 0.42f;
	private static final float HANDLE_TIME = 0.26f;

	private static final int GLASS = 0x8C141417;        // the panel, over the frosted (blurred) game behind it
	private static final int GLASS_FULL = 0x8C141418;   // the full menu
	private static final Identifier LOGO = Identifier.of("velo-client", "textures/icon/logo.png");
	private static final int TEXT_1 = 0xEBFFFFFF;
	private static final int GLASS_EDGE = 0x26FFFFFF;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int TEXT_2 = 0xB8FFFFFF;
	private static final int TEXT_3 = 0x80FFFFFF;
	/** A module that is on but can't work (see {@link net.veloclient.velo.module.Module#blockedReason()}). */
	private static final int BLOCKED = 0xFFF5B84A;
	private static final int HOVER = 0x14FFFFFF;
	private static final int CARD = 0x10FFFFFF;
	private static final int RED = 0xFFE5373E;

	/** A category of the drawer: some of the module categories under one friendlier name. */
	private record Cat(String name, String icon, List<ModuleCategory> categories) {
		List<Module> modules() {
			if (categories.isEmpty()) {
				return ModTile.all();   // the player's own mods
			}
			// asked for every frame: built once per category set (and again only if modules get registered later)
			java.util.Collection<Module> all = ModuleRegistry.all();
			if (all != catSnapshot) {
				CAT_MODULES.clear();
				catSnapshot = all;
			}
			return CAT_MODULES.computeIfAbsent(name, n -> {
				List<Module> out = new ArrayList<>();
				for (ModuleCategory c : categories) {
					out.addAll(ModuleRegistry.byCategory(c));
				}
				return List.copyOf(out);
			});
		}
	}

	private static final java.util.Map<String, List<Module>> CAT_MODULES = new java.util.HashMap<>();
	private static java.util.Collection<Module> catSnapshot;

	private enum Kind { HOME, CATEGORY, MODULE, FEATURES }

	/** Everything that isn't a module: always visible as tiles (panel Home, the full menu), no hidden More menu. */
	private record Feature(String id, String icon, String name, String blurb) {
	}

	private static final Feature[] FEATURES = {
			new Feature("skins", "d_shirt", "Locker", "Cloaks, wings, emotes and outfits"),
			new Feature("friends", "d_users", "Friends", "Friends, party and messages"),
			new Feature("clips", "d_video", "Clips", "Clips, screenshots and fight recaps"),
			new Feature("mods", "d_puzzle", "Mods & Packs", "Mods, packs, shaders and schematics"),
			new Feature("map", "d_map", "Map", "Waypoints and the world map"),
			new Feature("settings", "d_gear", "Settings", "Velo's own settings")};

	private List<Feature> features() {
		if (featureCache != null) {
			return featureCache;
		}
		java.util.Set<String> ids = new java.util.HashSet<>();
		for (MenuShell.Entry e : MenuShell.entries()) {
			ids.add(e.id());
		}
		List<Feature> out = new ArrayList<>();
		for (Feature f : FEATURES) {
			if (ids.contains(f.id())) {
				out.add(f);
			}
		}
		featureCache = out;
		return out;
	}

	// ---- per-frame work kept cheap (the profile name was a disk read every frame, fit() measured letter by letter)
	private List<Feature> featureCache;
	private String profileName;
	private long profileAt;
	private final Map<String, Text> fitCache = new HashMap<>();

	private String activeProfile() {
		long now = System.currentTimeMillis();
		if (profileName == null || now - profileAt > 1000) {
			profileName = VeloProfileManager.activeName();
			profileAt = now;
		}
		return profileName;
	}

	private record Page(Kind kind, Cat cat, Module module) {
	}

	/** Something clickable this frame, in drawer units. */
	private static final class Hit {
		final float x, y, w, h;
		final Runnable click;
		java.util.function.DoubleConsumer slide;   // sliders: called with 0..1 while pressed
		Module grip;                                 // HUD rows: drag out onto the screen
		Runnable alt;                                // right click

		Hit(float x, float y, float w, float h, Runnable click) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.click = click;
		}

		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Cat> cats = new ArrayList<>();
	private final List<Page> stack = new ArrayList<>();
	private Page fromPage;
	private float trans = 1f;
	private int transDir = 1;
	private final Map<Page, Float> scroll = new HashMap<>();
	private final Map<Object, Float> anim = new HashMap<>();
	private final List<Hit> hits = new ArrayList<>();
	private final List<Hit> overlayHits = new ArrayList<>();

	private boolean open = true;
	private float openAnim = 0f;
	private float handleAnim = 0f;
	// full menu (the panel grown into the big glass menu); what R-Shift opens is DrawerPrefs
	private boolean expanded = DrawerPrefs.startFull();
	private float expandAnim = expanded ? 1f : 0f;
	private float lastDelta;
	// closing animates out (Esc, the menu key, close()) before the screen really goes
	private boolean closing;
	private boolean closeScheduled;
	private long closingSince;
	// text: Geist at a size whose glyph atlas maps 1:1 onto screen pixels (font dr_*_n has oversample n/2)
	private int fontN = 5;
	private float textScale = 1.25f;
	// where overlays sit, set by whichever layout is live this frame
	private float[] moreAnchor = {0, 0, 0};
	private float bodyTop;
	private float bodyBottom;
	private long lastNanos = -1;
	private float dt;
	private float k = 1f;   // gui px per drawer unit

	private final StringBuilder search = new StringBuilder();
	private final net.veloclient.velo.client.gui.widget.LineEdit searchEdit = new net.veloclient.velo.client.gui.widget.LineEdit(search);
	private boolean profileMenu;
	/** The Pinned list in the panel is folded away (kept for the session). */
	private static boolean pinsFolded;
	private boolean moreMenu;
	private ConfigField.ChoiceField dropdown;
	private float[] dropdownAt;
	private ConfigField.KeybindField listening;
	private ConfigField.ChordKeybindField listeningChord;
	private final java.util.LinkedHashSet<Integer> chordHeld = new java.util.LinkedHashSet<>();
	private final java.util.LinkedHashSet<Integer> chordMax = new java.util.LinkedHashSet<>();
	private ConfigField.TextField editing;
	private final StringBuilder editBuffer = new StringBuilder();
	private final net.veloclient.velo.client.gui.widget.LineEdit edit = new net.veloclient.velo.client.gui.widget.LineEdit(editBuffer);
	private String editOriginal = "";
	/** Set while the mouse selects in a text input: moves that input's caret to the pointer. */
	private Runnable textDrag;
	private long swallowCharsUntil;

	// HUD editing (gui coordinates)
	private HudModule dragging;
	private HudModule resizing;
	private HudModule selected;
	/** The element under the cursor (last frame): it shows example content, so it isn't an empty box while idle. */
	private HudModule sampled;
	private int dragOffsetX;
	private int dragOffsetY;
	private boolean dragMoved;
	private float resizeGrabX;
	private float resizeGrabY;
	// a module dragged out of the drawer
	private Module ghost;
	private boolean ghostMoved;
	// slider being dragged
	private Hit sliding;
	private double mouseU;
	private double mouseV;

	public VeloDrawerScreen() {
		super(Text.literal("Velo"));
		cats.add(new Cat("HUD", "d_layout", List.of(ModuleCategory.HUD)));
		cats.add(new Cat("PvP", "d_swords", List.of(ModuleCategory.PVP)));
		cats.add(new Cat("Visuals", "d_sparkles", List.of(ModuleCategory.RENDERING, ModuleCategory.COSMETICS)));
		cats.add(new Cat("Utility", "d_wrench", List.of(ModuleCategory.QOL)));
		cats.add(new Cat("Performance", "d_zap", List.of(ModuleCategory.PERFORMANCE)));
		cats.add(new Cat("Advanced", "d_cpu", List.of(ModuleCategory.SERVER_TOOLS, ModuleCategory.DEBUG)));
		if (net.veloclient.velo.client.gui.ModMenuScreen.addonsAvailable()) {
			cats.add(new Cat("Addons", "d_puzzle", List.of(ModuleCategory.ADDONS)));
		}
		if (!ModTile.all().isEmpty()) {
			cats.add(new Cat("Mods", "d_puzzle", List.of()));
		}
		stack.add(new Page(Kind.HOME, null, null));
		// opened over the game (not handed over from another Velo window): the menu's own opening sound
		if (net.veloclient.velo.client.util.ClientCompat.currentScreen() == null) {
			net.veloclient.velo.client.sound.VeloUiSounds.menuOpen();
		}
	}

	/** Opens straight on a module's settings (clicking a HUD element, or from elsewhere). */
	public VeloDrawerScreen openModule(Module module) {
		explicitOpen = true;
		Cat cat = catOf(module);
		stack.clear();
		stack.add(new Page(Kind.HOME, null, null));
		if (cat != null) {
			stack.add(new Page(Kind.CATEGORY, cat, null));
		}
		stack.add(new Page(Kind.MODULE, cat, module));
		return this;
	}

	@Override
	public void reopen() {
	}

	// ---- dev tour hooks (devtools/DrawerTour) ----
	public void testCategory(String name) {
		for (Cat cat : cats) {
			if (cat.name().equals(name)) {
				go(new Page(Kind.CATEGORY, cat, null));
			}
		}
	}

	public void testModule(String id) {
		ModuleRegistry.get(id).ifPresent(m -> go(new Page(Kind.MODULE, catOf(m), m)));
	}

	public void testProfileMenu(boolean show) {
		profileMenu = show;
	}

	public void testOpen(boolean show) {
		open = show;
	}

	/** Opens straight as the full menu (the pause menu's "All modules", Mod Menu's config button). */
	public VeloDrawerScreen full() {
		explicitOpen = true;
		expanded = true;
		expandAnim = 1f;
		if (net.veloclient.velo.client.gui.window.VeloWindow.recentlyShown()) {
			arrive();   // taking over from another menu page: the menu is already there
		}
		return this;
	}

	/** Opens as the side panel (a window page's minimize button). */
	public VeloDrawerScreen panel() {
		explicitOpen = true;
		expanded = false;
		expandAnim = 0f;
		DrawerPrefs.rememberFull(false);
		return this;
	}

	private static final float ARRIVE_NANOS = 280_000_000f;
	/** When this menu took over from a window page: only its content comes in, the menu itself stands. */
	private long arrivedNanos;

	private void arrive() {
		openAnim = 1f;
		arrivedNanos = System.nanoTime();
	}

	/** How far (units) the content still has to come up after {@link #arrive()}. */
	private float arriveRise() {
		float t = arrivedNanos == 0 ? 1f : clamp01((System.nanoTime() - arrivedNanos) / ARRIVE_NANOS);
		return (1f - outCubic(t)) * 20f;
	}

	public void testFeatures() {
		showTab(cats.size() + 1);
	}

	public void testExpanded(boolean full) {
		setExpanded(full);
	}

	public void testTourNext() {
		tourNext();
	}

	private float testOpen = -1f;
	private float testTrans = -1f;

	/** Dev screenshots: holds the opening and the page change at a point; -1 lets them run. */
	public void testFreeze(float open, float page) {
		testOpen = open;
		testTrans = page;
	}

	/** Dev screenshots: as if this module's tile had been clicked, its tile taken to stand at {x, y, w, h}. */
	public void testOpenModule(String id, float[] tile) {
		ModuleRegistry.get(id).ifPresent(m -> {
			morphCard = tile;
			morphModule = m;
			go(new Page(Kind.MODULE, catOf(m), m));
		});
	}

	public void testHome() {
		stack.subList(1, stack.size()).clear();
		trans = 1f;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	// The world stays visible: no blur or dimming from vanilla.
	// Behind the full menu the game's own blur runs (no black overlay); 1.21.1 blurs at the start of render().
	//? if >=1.21.5 && <26.1 {
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		if (net.veloclient.velo.client.gui.window.MenuScene.available()) {
			net.veloclient.velo.client.gui.window.MenuScene.behindMenu(context, this.width, this.height);   // from the title: its place stays
		}
		blurFrame = decideBlurFrame();
		if (promoMatte()) {
			context.fill(0, 0, this.width, this.height, 0xFF000000);   // promo capture: the menu alone, over black
			hudBehind = true;
		} else if (blurOn()) {
			// the HUD first, always: on a blur frame it gets frosted behind the glass; in between the reused blurred picture
			// covers it inside the glass (drawn live on top it flickered sharp/frosted)
			hudBehind = hudUnderBlur(context, delta);
		}
		if (blurFrame) {
			net.veloclient.velo.client.gui.glass.SharpFrame.newLayer(context);   // so the blur (and the sharp copy) includes the HUD
			this.applyBlur(context);
		}
	}
	//?} else if >=26.1 {
	/*@Override
	public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
		if (net.veloclient.velo.client.gui.window.MenuScene.available()) {
			net.veloclient.velo.client.gui.window.MenuScene.behindMenu(context, this.width, this.height);   // from the title: its place stays
		}
		blurFrame = decideBlurFrame();
		if (promoMatte()) {
			context.fill(0, 0, this.width, this.height, 0xFF000000);   // promo capture: the menu alone, over black
			hudBehind = true;
		} else if (blurOn()) {
			// the HUD first, always: on a blur frame it gets frosted behind the glass; in between the reused blurred picture
			// covers it inside the glass (drawn live on top it flickered sharp/frosted)
			hudBehind = hudUnderBlur(context, delta);
		}
		if (blurFrame) {
			net.veloclient.velo.client.gui.glass.SharpFrame.newLayer(context);   // so the blur (and the sharp copy) includes the HUD
			this.extractBlurredBackground(context);
		}
	}
	*///?} else {
	/*@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		if (net.veloclient.velo.client.gui.window.MenuScene.available()) {
			net.veloclient.velo.client.gui.window.MenuScene.behindMenu(context, this.width, this.height);   // from the title: its place stays
		}
	}
	*///?}

	/** A dialog ({@code VeloPopup}) draws this menu behind itself: the background (blur) first, as vanilla would. */
	public void drawBackgroundBehind(DrawContext context, float delta) {
		//? if >=26.1 {
		/*this.extractBackground(context, -10_000, -10_000, delta);
		*///?} else if >=1.21.5 {
		renderBackground(context, -10_000, -10_000, delta);
		//?}
	}

	/** Dev, promo capture ({@code -Dvelo.promoMatte}): black behind the menu instead of the game, no HUD or hint. */
	static boolean promoMatte() {
		return System.getProperty("velo.promoMatte") != null;   // read live: the tour turns it on for single shots
	}

	/** Promo capture: the glass right now as {x, y, w, h, radius} in gui pixels. */
	public float[] promoRect() {
		float[] r = rectNow();
		return new float[] {r[0] * k, r[1] * k, r[2] * k, r[3] * k, radNow(r) * k, glassAlpha()};
	}

	/** True when this frame's HUD elements were drawn under the blur (frosted behind the glass, sharp around it). */
	private boolean hudBehind;

	/**
	 * Whether this frame runs the real blur (2026-11-26, owner: "mit R-Shift droppen FPS um 1000" - the blur was ~0.5 ms
	 * a frame): only at the monitor's refresh rate; the frames in between reuse the last blurred picture behind the glass.
	 */
	private boolean blurFrame;
	private long lastBlurNanos;

	private boolean decideBlurFrame() {
		if (!blurOn()) {
			return false;
		}
		long now = System.nanoTime();
		boolean need = !net.veloclient.velo.client.gui.glass.SharpFrame.hasBlurred() || now - lastBlurNanos >= blurIntervalNanos()
				|| openAnim < 0.999f || morphT < 0.999f || pending != null;
		if (need) {
			lastBlurNanos = now;
		}
		return need;
	}

	private static long blurIntervalNanos() {
		int hz = 0;
		try {
			//? if >=26.3 {
			/*var mode = net.minecraft.client.Minecraft.getInstance().getWindow().getActiveVideoMode();
			hz = mode == null ? 0 : Math.round(mode.getRefreshRate());
			*///?} else if >=26.2 {
			/*hz = net.minecraft.client.Minecraft.getInstance().getWindow().getRefreshRate();
			*///?}
		} catch (RuntimeException | LinkageError e) {
			hz = 0;
		}
		// behind frosted glass 60 updates a second look the same as more (a blur frame costs ~2 ms)
		return 1_000_000_000L / Math.min(60, Math.max(30, hz <= 0 ? 60 : hz));
	}

	/** The HUD elements, drawn before the blur so the glass frosts them too (the edit outlines go on top later). */
	private boolean hudUnderBlur(DrawContext context, float delta) {
		if (expandAnim >= 0.5f) {
			return false;
		}
		// the HUD under the glass is cached like the menu (it was rebuilt every frame here - ~0.2 ms)
		if (dragging == null && resizing == null && hudCache.replay(context, this.width, this.height)) {
			return true;
		}
		hudCache.begin(context, this.width, this.height);
		boolean completed = false;
		try {
			drawHudUnderBlur(context, delta);
			completed = true;
		} finally {
			hudCache.end(context, completed);
		}
		return true;
	}

	private final net.veloclient.velo.client.gui.glass.GuiFrameCache hudCache = new net.veloclient.velo.client.gui.glass.GuiFrameCache();

	private void drawHudUnderBlur(DrawContext context, float delta) {
		net.veloclient.velo.client.hud.HudAutoLayout.update(this.width, this.height);
		for (HudModule hud : hudModules()) {
			drawElement(context, hud, delta);
		}
	}

	/**
	 * Every element with its example content while the menu is open, not only the hovered one (owner 2026-11-27: a widget
	 * with no data right now - an idle Media Player, no target - is an empty box you can't see or aim at). The example
	 * only replaces what would be empty; elements that have live data keep showing it.
	 */
	private void drawElement(DrawContext context, HudModule hud, float delta) {
		boolean sample = true;
		if (sample) {
			net.veloclient.velo.client.hud.HudSample.begin();
		}
		try {
			HudManager.renderScaled(context, hud, this.width, this.height, delta);
		} finally {
			if (sample) {
				net.veloclient.velo.client.hud.HudSample.end();
			}
		}
	}

	private boolean blurOn() {
		return blurRadius() > 0;
	}

	/** The menu blur while this is open: strong behind the full menu, lighter behind the panel, faded in and out. */
	/** Dev benchmark (DrawerBench): the panel without its blur, to see what the blur costs. */
	public static boolean benchNoBlur;

	public int blurRadius() {
		if (benchNoBlur || classic()) {
			return 0;   // Classic: solid panels, nothing behind them to frost
		}
		// the panel gets a lighter blur (the HUD stays crisp on top); it lifts when the panel slides away to place things
		float e = easeInOut(expandAnim);
		return Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.blurRadius(Math.round(10f + 2f * e)) * ease(openAnim));   // Settings > Theme: Blur (only behind the glass)
	}

	// ---------------------------------------------------------------- geometry

	private float W() {
		return this.width / k;
	}

	private float H() {
		return this.height / k;
	}

	/** The drawer's left edge in units (slides right when hidden). */
	/** The panel's rect in units (slides right when hidden). */
	private float[] panelRect() {
		float slide = (1f - ease(openAnim)) * (DW + M + 24f);
		return new float[] {W() - M - DW + slide, M + PANEL_INSET, DW, H() - 2 * (M + PANEL_INSET)};
	}

	/** The full menu's rect: centred, as big as the window allows (lifts in a little when opening). */
	private net.minecraft.client.font.TextRenderer font() {
		return net.minecraft.client.MinecraftClient.getInstance().textRenderer;
	}

	// ---- the frame and navigation shared with the menu's pages (VeloWindow)

	private static float unit(int guiH) {
		return Math.max(0.2f, guiH / REF_H * DrawerPrefs.size());
	}

	/** Where the full menu - and every page of it - sits on a screen of that size, gui px: {x, y, w, h, navigation width}. */
	public static float[] frame(int guiW, int guiH) {
		float u = unit(guiH);
		float fw = Math.min(guiW / u - FULL_SIDE, FULL_W);
		float fh = Math.min(guiH / u - FULL_TOP, FULL_H);
		// not rounded: a page stands on exactly the pixels the menu stands on
		return new float[] {(guiW - fw * u) / 2f, (guiH - fh * u) / 2f, fw * u, fh * u, sideWidth(fw) * u};
	}

	/** The frame's corner radius in a page's units ({@code dense} of them per gui px). */
	public static int frameRadius(int guiH, float dense) {
		return Math.round(cr(rad(24f)) * unit(guiH) * dense);
	}

	/** The navigation as a page draws it: its own drawer instance, never opened as a screen. */
	private static VeloDrawerScreen nav;
	private static long navNanos;
	/** Where the navigation's rows were last drawn, drawer units: {x, y, w, h}. */
	private final List<float[]> navBoxes = new ArrayList<>();
	private final List<String> navIds = new ArrayList<>();
	/** The page marked in the navigation when a window draws it; null = the menu's own. */
	private String navActive;
	private float navScale = 1f;
	/** The navigation stands as its own sheet (open pages: Locker, Store). */
	private boolean floating;

	/**
	 * Draws the navigation as the left part of a page's frame. {@code top} is the window's top (it may still be rising in),
	 * {@code dense} the page units per gui px, the mouse in gui px.
	 */
	public static void drawNav(DrawContext c, String active, float mouseX, float mouseY, float[] frame, float top, float dense, float alpha, boolean floating) {
		if (nav == null) {
			nav = new VeloDrawerScreen();
		}
		long now = System.nanoTime();
		nav.dt = Math.min(1f / 30f, (now - navNanos) / 1_000_000_000f);
		navNanos = now;
		net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		float u = unit(client.getWindow().getScaledHeight());
		nav.k = u;
		nav.navScale = u;
		nav.mouseU = mouseX / u;
		nav.mouseV = mouseY / u;
		float dev = nav.devScale();
		nav.fontN = Math.max(2, Math.min(16, Math.round(2f * dev * TS)));
		nav.textScale = nav.fontN / 2f / dev;
		nav.navActive = active == null ? "" : active;
		nav.hits.clear();
		ModuleScenes.push(c);
		ModuleScenes.scale(c, dense, dense);
		ModuleScenes.push(c);
		ModuleScenes.scale(c, u, u);
		nav.floating = floating;
		nav.renderSide(c, frame[0] / u, top / u, shownSideWidth(frame[2] / u), frame[3] / u, alpha);
		ModuleScenes.pop(c);
		ModuleScenes.pop(c);
	}

	/** The pill tabs' pill: shared, so it glides from the menu onto a page and on. */
	private static float headPill = Float.NaN;
	private static float headPillW;
	private static String headPillPage = "";

	private void headerButton(DrawContext c, String iconKey, float x, float y, float a) {
		boolean hover = mouseU >= x && mouseU < x + 24f && mouseV >= y && mouseV < y + 24f;
		rect(c, x, y, 24f, 24f, 6f, hover ? raised() : surface(), a);
		icon(c, iconKey, x + 5.4f, y + 5.4f, 13.2f, WHITE, a);
	}

	/** A page's search box (it opens the module search): {x, y, w, h} in gui px, from {@link #drawPageHeader}. */
	public static void drawSearchShortcut(DrawContext c, float[] box, float mouseX, float mouseY, float dense, float alpha) {
		if (nav == null) {
			return;
		}
		float u = unit(net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaledHeight());
		ModuleScenes.push(c);
		ModuleScenes.scale(c, dense * u, dense * u);
		float x = box[0] / u;
		float y = box[1] / u;
		float w = box[2] / u;
		boolean hover = mouseX >= box[0] && mouseX < box[0] + box[2] && mouseY >= box[1] && mouseY < box[1] + box[3];
		nav.rect(c, x, y, w, 24f, 6f, hover ? raised() : surface(), alpha);
		nav.icon(c, "d_search", x + 10f, y + 6f, 12f, TEXT_2, alpha);
		nav.text(c, nav.R("Search"), x + 31f, y + 8f, TEXT_3, alpha);
		ModuleScenes.pop(c);
	}

	/** Window units per drawer unit on a page drawn with {@code dense} units per gui px. */
	public static float pageUnit(int guiH, float dense) {
		return unit(guiH) * dense;
	}

	/**
	 * A page's header exactly like the Modules page: title, close button and the tabs as one segmented bar.
	 * {@code x/top/w} is the content part of the frame in gui px, the mouse in gui px. Returns the tab boxes and, last,
	 * the close button's, each {x, y, w, h} in gui px. Call after {@link #drawNav}.
	 */
	public static float[][] drawPageHeader(DrawContext c, String heading, String[] tabs, String[] badges, int active,
			float mouseX, float mouseY, float x, float top, float w, float dense, float alpha) {
		if (nav == null) {
			nav = new VeloDrawerScreen();
		}
		int guiH = net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaledHeight();
		float u = unit(guiH);
		nav.k = u;
		nav.mouseU = mouseX / u;
		nav.mouseV = mouseY / u;
		float dev = nav.devScale();
		nav.fontN = Math.max(2, Math.min(16, Math.round(2f * dev * TS)));
		nav.textScale = nav.fontN / 2f / dev;
		ModuleScenes.push(c);
		ModuleScenes.scale(c, dense, dense);
		ModuleScenes.push(c);
		ModuleScenes.scale(c, u, u);
		float[][] boxes = nav.pageHeader(c, heading, tabs, badges, active, x / u, top / u, w / u, alpha);
		ModuleScenes.pop(c);
		ModuleScenes.pop(c);
		for (float[] b : boxes) {
			for (int i = 0; i < b.length; i++) {
				b[i] *= u;
			}
		}
		return boxes;
	}

	private float[][] pageHeader(DrawContext c, String heading, String[] tabs, String[] badges, int active,
			float x, float y, float w, float a) {
		int n = tabs == null ? 0 : tabs.length;
		float[][] boxes = new float[n + 3][];
		float rowTop = y + 12f;
		title(c, heading, x + 17f, rowTop + 12f, a);
		float closeX = x + w - 14f - 24f;
		headerButton(c, "d_x", closeX, rowTop, a);
		headerButton(c, "d_shrink", closeX - 29f, rowTop, a);
		float searchW = searchWidth(w);
		float searchX = closeX - 29f - 8f - searchW;
		boxes[n] = new float[] {closeX, rowTop, 24f, 24f};
		boxes[n + 1] = new float[] {closeX - 29f, rowTop, 24f, 24f};
		boxes[n + 2] = new float[] {searchX, rowTop, searchW, 24f};
		if (n == 0) {
			return boxes;
		}
		float words = 0f;
		float[] extra = new float[n];
		for (int i = 0; i < n; i++) {
			extra[i] = badges[i] == null ? 0f : tw(B(badges[i])) + 12f;
			words += tw(B(tabs[i])) + extra[i];
		}
		float pad = Math.max(2f, Math.min(10f, (w - 28f - words - (n - 1) * 2f) / (2f * n)));
		float py = rowTop + 33f;
		float at = x + 16f;
		Text[] labels = new Text[n];
		float[][] tabBoxes = new float[n][];
		for (int i = 0; i < n; i++) {
			labels[i] = B(tabs[i]);
			float tabW = tw(labels[i]) + extra[i] + pad * 2f;
			boxes[i] = new float[] {at, py, tabW, 22f};
			tabBoxes[i] = boxes[i].clone();
			at += tabW + 2f;
		}
		pillTabs(c, tabBoxes, labels, badges, active, x, String.join("|", tabs), a);

		return boxes;
	}

	private static long headNanos;

	/** The navigation row under this point (gui px) of the page drawn last: an entry id, "hud", "account" or null. */
	public static String navAt(double x, double y) {
		if (nav == null) {
			return null;
		}
		double u = x / nav.navScale;
		double v = y / nav.navScale;
		for (int i = 0; i < nav.navBoxes.size(); i++) {
			float[] b = nav.navBoxes.get(i);
			if (u >= b[0] && u < b[0] + b[2] && v >= b[1] && v < b[1] + b[3]) {
				return nav.navIds.get(i);
			}
		}
		return null;
	}

	/** A click on the account part of a page's navigation: the card, an account in its list, or Rejoin. */
	public static void navAccount(String id) {
		if (nav == null) {
			return;
		}
		if (id.equals("rejoin")) {
			rejoin();
		} else if (id.startsWith("account:")) {
			switchNow(id.substring("account:".length()));
		} else {
			nav.switchAccount();
		}
	}

	/** The full menu with the panel closed: just the HUD, to move things around. */
	public static VeloDrawerScreen hudEditor() {
		VeloDrawerScreen screen = new VeloDrawerScreen();
		screen.open = false;
		return screen;
	}

	private float[] fullRect() {
		float fw = Math.min(W() - FULL_SIDE, FULL_W);
		float fh = Math.min(H() - FULL_TOP, FULL_H);
		return new float[] {(W() - fw) / 2f, (H() - fh) / 2f, fw, fh};
	}

	/** The glass right now: the panel morphing into the full menu and back. */
	private float[] rectNow() {
		float[] base = baseRect();
		if (pending != null) {
			return lerpRect(handoffFrom, handoffTo, easeInOut(handoffT));   // growing into the window being opened
		}
		if (morphFrom != null && morphT < 1f) {
			return lerpRect(morphFrom, base, easeInOut(morphT));   // coming back from a window
		}
		return growing() ? grown(base, openAnim) : base;
	}

	/** The full menu opening or closing: the glass is one piece that grows out of a small pill. */
	private boolean growing() {
		return expanded && openAnim < 1f;
	}

	/** Width leads with a small overshoot, the height follows; closing runs the same curve backwards. */
	private static float[] grown(float[] r, float p) {
		float wk = 0.36f + 0.64f * outBack(clamp01(p * 1.15f));
		float hk = 0.10f + 0.90f * outCubic((p - 0.08f) / 0.92f);
		float w = r[2] * wk;
		float h = r[3] * hk;
		return new float[] {r[0] + (r[2] - w) / 2f, r[1] + (r[3] - h) / 2f, w, h};
	}

	/** The glass' corner radius right now: round like a pill while small. */
	private float radNow(float[] r) {
		float target = rad(18f + 6f * easeInOut(expandAnim));
		if (!growing()) {
			return target;
		}
		float pill = r[3] / 2f;
		return pill + (target - pill) * outCubic(openAnim);
	}

	private static float outCubic(float t) {
		float u = 1f - clamp01(t);
		return 1f - u * u * u;
	}

	private static float outBack(float t) {
		float u = clamp01(t) - 1f;
		return 1f + 1.9f * u * u * u + 0.9f * u * u;
	}

	private float glassAlpha() {
		return Math.min(1f, openAnim * (expanded ? 3.2f : 1.6f));
	}

	private static float[] lerpRect(float[] a, float[] b, float t) {
		return new float[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t, a[3] + (b[3] - a[3]) * t};
	}

	// ---- moving between the menu and a feature window (Locker, Friends...): the glass morphs, like panel <-> full menu
	private Screen pending;
	private boolean handoffDone;
	private float[] handoffFrom;
	private float[] handoffTo;
	private float handoffT;
	/** A Locker/Store page's split still closing into this menu (0: one panel). */
	private float splitNow;
	private float[] morphFromGui;
	private float[] morphFrom;
	private float morphT = 1f;

	/** A window closing back into this menu: the glass grows from the window's rect {x, y, w, h} (gui pixels). */
	public void morphFrom(int[] guiRect) {
		morphFromGui = new float[] {guiRect[0], guiRect[1], guiRect[2], guiRect[3]};
		morphT = 0f;
		pending = null;
		handoffDone = false;
	}

	/** How much of the menu's content shows while the glass morphs to / from a window. */
	private float contentShown() {
		if (pending != null) {
			return clamp01(1f - handoffT * 2.2f);
		}
		return morphFrom != null && morphT < 1f ? clamp01((morphT - 0.35f) / 0.65f) : 1f;
	}

	private float[] baseRect() {
		float e = easeInOut(expandAnim);
		float[] p = panelRect();
		float[] f = fullRect();
		return new float[] {p[0] + (f[0] - p[0]) * e, p[1] + (f[1] - p[1]) * e, p[2] + (f[2] - p[2]) * e, p[3] + (f[3] - p[3]) * e};
	}

	private void setExpanded(boolean full) {
		if (expanded == full) {
			return;
		}
		expanded = full;
		open = true;
		dropdown = null;
		if (full) {
			net.veloclient.velo.client.sound.VeloUiSounds.expand();
		} else {
			net.veloclient.velo.client.sound.VeloUiSounds.collapse();
		}
		profileMenu = false;
		moreMenu = false;
		DrawerPrefs.rememberFull(full);
	}

	private static float approach(float cur, float target, float step) {
		return cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
	}

	private static float clamp01(float t) {
		return Math.max(0f, Math.min(1f, t));
	}

	private static float easeInOut(float t) {
		t = clamp01(t);
		return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
	}

	private boolean autoHidden() {
		return open && (dragging != null || resizing != null) && dragMoved && mouseU > W() - M - DW - 40f;
	}

	/** Ease-out quart: starts moving right away, settles softly. */
	private static float ease(float t) {
		t = clamp01(t);
		return 1f - (float) Math.pow(1f - t, 4);
	}

	private Page page() {
		return stack.get(stack.size() - 1);
	}

	private void go(Page next) {
		if (next.module() instanceof ModTile tile && tile.openSettings()) {
			return;   // a mod's card goes straight to the mod's own settings
		}
		net.veloclient.velo.client.sound.VeloUiSounds.page();
		float at = trans < 1f && next.equals(fromPage) ? 1f - trans : 0f;
		fromPage = page();
		stack.add(next);
		trans = at;
		transDir = 1;
		dropdown = null;
		listening = null;
		listeningChord = null;
		editing = null;
	}

	private void back() {
		if (stack.size() <= 1) {
			return;
		}
		net.veloclient.velo.client.sound.VeloUiSounds.back();
		Page before = fromPage;
		boolean reversing = trans < 1f && page().kind() == Kind.MODULE && before != null;
		fromPage = stack.remove(stack.size() - 1);
		trans = reversing && page().equals(before) ? 1f - trans : 0f;
		transDir = -1;
		dropdown = null;
		listening = null;
		listeningChord = null;
		editing = null;
	}

	private Cat catOf(Module module) {
		for (Cat cat : cats) {
			if (module instanceof ModTile ? cat.categories().isEmpty() : cat.categories().contains(module.category())) {
				return cat;
			}
		}
		return null;
	}

	private float animTo(Object key, float target, float speed) {
		float v = VeloAnim.step(anim.getOrDefault(key, target), target, dt * speed);
		anim.put(key, v);
		return v;
	}

	// ---------------------------------------------------------------- drawing helpers (units)

	/** Text is drawn a quarter bigger than the units around it (closer to the mockup), centred where 8-unit text would sit. */
	private static final float TS = 1.25f;

	private void text(DrawContext c, Text t, float x, float y, int color, float a) {
		float dev = devScale();
		ModuleScenes.push(c);
		// on the screen-pixel grid, at a scale whose glyph atlas maps 1:1 (crisp, not resampled)
		ModuleScenes.move(c, Math.round(x * dev) / dev, Math.round((y - (textScale - 1f) * 4f) * dev) / dev);
		ModuleScenes.scale(c, textScale, textScale);
		MenuKit.text(c, font(), t, 0, 0, VeloUi.withAlpha(color, Math.round(((color >>> 24) & 0xFF) * a)));
		ModuleScenes.pop(c);
	}

	private Text fnt(String s, String base) {
		return net.veloclient.velo.client.gui.VeloFonts.fontsBroken() ? Text.literal(s) : MenuKit.inFont(s, base + fontN);
	}

	private Text R(String s) {
		return fnt(s, "dr_r_");
	}

	private Text B(String s) {
		return fnt(s, "dr_b_");
	}


	private Text T(String s) {
		return fnt(s, "dr_t_");
	}

	/** A page title, its capitals centred on cy. */
	private void title(DrawContext c, String s, float x, float cy, float a) {
		text(c, T(s), x, cy + (textScale - 1f) * 4f - 2.4f * textScale, WHITE, a);
	}

	private Text Mo(String s) {
		return fnt(s, "dr_m_");
	}

	private int tw(Text t) {
		return Math.round(MenuKit.width(font(), t) * textScale);
	}

	/** A tile's line in full: made smaller when it is too wide, never cut. {@code centred} inside {@code maxW}. */
	private void whole(DrawContext c, String s, boolean bold, float x, float y, float maxW, boolean centred, int color, float a) {
		Text t = bold ? B(s) : R(s);
		float w = tw(t);
		float k = w > maxW ? maxW / w : 1f;
		float left = centred ? x + (maxW - w * k) / 2f : x;
		ModuleScenes.push(c);
		ModuleScenes.move(c, left, y + 4f * (1f - k));
		ModuleScenes.scale(c, k, k);
		text(c, t, 0, 0, color, a);
		ModuleScenes.pop(c);
	}

	private Text fit(String s, boolean bold, float maxW) {
		String key = s + '\u0001' + bold + '\u0001' + Math.round(maxW) + '\u0001' + fontN;
		Text cached = fitCache.get(key);
		if (cached != null) {
			return cached;
		}
		Text t = bold ? B(s) : R(s);
		if (tw(t) > maxW) {
			// binary search for the longest piece that fits with the ellipsis
			int lo = 1;
			int hi = s.length();
			while (lo < hi) {
				int mid = (lo + hi + 1) / 2;
				String cut = s.substring(0, mid) + "\u2026";
				if (tw(bold ? B(cut) : R(cut)) <= maxW) {
					lo = mid;
				} else {
					hi = mid - 1;
				}
			}
			String cut = s.substring(0, Math.max(1, lo)) + "\u2026";
			t = bold ? B(cut) : R(cut);
		}
		if (fitCache.size() > 4000) {
			fitCache.clear();
		}
		fitCache.put(key, t);
		return t;
	}

	/** Word-wraps {@code s} into at most {@code maxLines} lines (the last one cut with an ellipsis). */
	private List<Text> wrap(String s, float maxW, int maxLines) {
		List<Text> out = new ArrayList<>();
		if (s == null || s.isBlank()) {
			return out;
		}
		String[] words = s.split(" ");
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < words.length; i++) {
			String next = line.isEmpty() ? words[i] : line + " " + words[i];
			if (line.isEmpty() || tw(R(next)) <= maxW) {
				line.setLength(0);
				line.append(next);
				continue;
			}
			if (out.size() == maxLines - 1) {
				out.add(fit(line + " " + String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length)), false, maxW));
				return out;
			}
			out.add(R(line.toString()));
			line.setLength(0);
			line.append(words[i]);
		}
		out.add(fit(line.toString(), false, maxW));
		return out;
	}

	/** The accent from Settings > Theme (white by default) and the text colour that reads on it. */
	private static int acc() {
		return classic() ? net.veloclient.velo.client.gui.widget.VeloStyle.classicAccent() : net.veloclient.velo.client.gui.glass.GlassPrefs.accent();
	}

	/** The Classic menu theme (Settings > Menu look, or the launcher): solid panels, red accent, small corners, no blur. */
	private static boolean classic() {
		return net.veloclient.velo.client.gui.widget.VeloStyle.classic();
	}

	/** Classic corners: the old menu's small radii instead of glass pills (everything else keeps its place and size). */
	private static final float CLASSIC_R = 8f;
	private static final float CLASSIC_PANEL_R = 12f;

	/** A big glass radius (panel, rings) scaled by Settings > Theme > Corners; Classic: the old menu's window corner. */
	private static float rad(float base) {
		return classic() ? CLASSIC_PANEL_R : net.veloclient.velo.client.gui.glass.GlassPrefs.radius(base * 0.5f);
	}

	/** Any other corner: unchanged in glass, at most {@link #CLASSIC_R} in Classic. */
	private static float cr(float r) {
		return classic() ? Math.min(r, CLASSIC_R) : r;
	}

	private void stroke(DrawContext c, float x, float y, float w, float h, float r, float width, int color) {
		VeloDraw.strokeRounded(c, x, y, w, h, cr(r), width, color);
	}

	/** Icon tile behind a module/feature icon: the accent when on (glass), a red tint in Classic (the old dark tile). */
	private static int badge(boolean on) {
		if (!on) {
			return 0x1FFFFFFF;
		}
		return classic() ? VeloUi.withAlpha(acc(), 0x38) : acc();
	}

	private static int badgeIcon(boolean on) {
		return on && !classic() ? onAcc() : accIcon();
	}

	/** Icons in the accent (a coloured accent shows on every icon; with white they stay white). */
	private static int accIcon() {
		int c = acc();
		return VeloAnim.lerpArgb(c, WHITE, 0.15f);
	}

	/** The theme colour of the glass menu's own buttons: the Theme accent once one was picked, else the client theme's. */
	private static int tone() {
		int picked = net.veloclient.velo.client.gui.glass.GlassPrefs.accent();
		return picked != net.veloclient.velo.client.gui.glass.GlassPrefs.DEFAULT_ACCENT ? picked
				: 0xFFEE243E;   // Velo red, as in the logo
	}

	private static int onTone() {
		int c = tone();
		double lum = (0.2126 * ((c >> 16) & 0xFF) + 0.7152 * ((c >> 8) & 0xFF) + 0.0722 * (c & 0xFF)) / 255.0;
		return lum > 0.6 ? DARK_TEXT : WHITE;
	}

	/** Tinted glass in the theme colour. */
	private static int toneFill(boolean hover) {
		return VeloUi.withAlpha(tone(), hover ? 0xF2 : 0xD9);
	}

	private void toneButton(DrawContext c, float x, float y, float w, float h, String iconKey, String label, float a, Runnable click) {
		boolean hover = inside(x, y, w, h);
		rect(c, x, y, w, h, 7f, toneFill(hover), a);
		stroke(c, x, y, w, h, 7f, 1f, alpha(0x24FFFFFF, a));
		Text t = B(label);
		float lead = iconKey == null ? 0f : 17f;
		float tx = x + (w - tw(t) - lead) / 2f;
		if (iconKey != null) {
			icon(c, iconKey, tx, y + (h - 12f) / 2f, 12f, onTone(), a);
		}
		text(c, t, tx + lead, y + (h - 8f) / 2f, onTone(), a);
		hits.add(new Hit(x, y, w, h, click));
	}

	/** The whole screen for moving things - the menu slides away too (its tab on the edge brings it back). */
	private void editHud() {
		setExpanded(false);
		open = false;
		profileMenu = false;
		moreMenu = false;
	}

	private static final float SIDE_NAMED = 136f;
	private static final float SIDE_ICONS = 40f;
	private static final float FOLD_NANOS = 240_000_000f;
	private static long foldedNanos;

	/** The sidebar's width in a frame this wide: the same in both themes, only the icons while folded. */
	private static float sideWidth(float frameWidth) {
		return frameWidth >= 420f ? SIDE_NAMED : SIDE_ICONS;
	}

	/** The width it is drawn at right now (folding and unfolding glide). */
	private static float shownSideWidth(float frameWidth) {
		float to = sideWidth(frameWidth);
		float t = foldedNanos == 0 || frameWidth < 420f ? 1f : clamp01((System.nanoTime() - foldedNanos) / FOLD_NANOS);
		float from = to == SIDE_ICONS ? SIDE_NAMED : SIDE_ICONS;
		return from + (to - from) * outCubic(t);
	}

	/** The header's minimize button: folds the sidebar to its icons and back. */
	public static void toggleSidebar() {
		DrawerPrefs.toggleCollapsed();
		foldedNanos = System.nanoTime();
	}

	/** How much wider (gui px) the sidebar is drawn right now than {@link #frame} says. */
	public static float sideShift(int guiW, int guiH) {
		float u = unit(guiH);
		float fw = Math.min(guiW / u - FULL_SIDE, FULL_W);
		return (shownSideWidth(fw) - sideWidth(fw)) * u;
	}

	private static int onAcc() {
		return classic() ? net.veloclient.velo.client.gui.widget.VeloStyle.onAccent() : net.veloclient.velo.client.gui.glass.GlassPrefs.onAccent();
	}

	private static int alpha(int color, float a) {
		return VeloUi.withAlpha(color, Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a))));
	}

	private void rect(DrawContext c, float x, float y, float w, float h, float r, int color, float a) {
		VeloDraw.fillRounded(c, x, y, w, h, cr(r), alpha(color, a));
	}


	private void icon(DrawContext c, String key, float x, float y, float size, int color, float a) {
		img(c, VeloNavIcons.of(key), x, y, size, color, a);
	}

	/** A square icon drawn at exactly its on-screen pixel size (see {@link CrispIcons}). */
	private void img(DrawContext c, Identifier src, float x, float y, float size, int color, float a) {
		float dev = devScale();
		int px = Math.max(4, Math.round(size * dev));
		Identifier tex = CrispIcons.get(src, px);
		ModuleScenes.push(c);
		if (tex == null) {
			ModuleScenes.move(c, x, y);
			ModuleScenes.scale(c, size / 16f, size / 16f);
			c.drawTexture(RenderPipelines.GUI_TEXTURED, src, 0, 0, 0f, 0f, 16, 16, 16, 16, 16, 16, alpha(color, a));
		} else {
			ModuleScenes.move(c, Math.round(x * dev) / dev, Math.round(y * dev) / dev);
			ModuleScenes.scale(c, 1f / dev, 1f / dev);
			c.drawTexture(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0f, 0f, px, px, px, px, px, px, alpha(color, a));
		}
		ModuleScenes.pop(c);
	}

	private void moduleIcon(DrawContext c, Module m, float x, float y, float size, int color, float a) {
		net.minecraft.util.Identifier own = m instanceof ModTile t && t.mod != null ? net.veloclient.velo.client.gui.VeloModsScreen.icon(t.mod) : null;
		if (own != null) {
			img(c, own, x, y, size, m.isEnabled() ? 0xFFFFFFFF : 0xFF8A8A8A, a);   // the mod's own icon, in its colours
			return;
		}
		if (m instanceof ModTile) {
			icon(c, "d_puzzle", x, y, size, color, a);
			return;
		}
		img(c, ModuleIcons.textureFor(m.id()), x, y, size, color, a);
	}

	/** A mod's corner tag, ending at {@code right}: a lock, or how its switch applies. */
	private void modBadge(DrawContext c, ModTile mod, float right, float y, float a) {
		boolean locked = mod.lockReason() != null;
		Text label = B(locked ? "Locked" : mod.applies());
		float bw = tw(label) + (locked ? 19f : 10f);
		float bx = right - bw;
		rect(c, bx, y, bw, 13f, 4f, 0x66000000, a);
		if (locked) {
			rect(c, bx + 6f, y + 2.5f, 5f, 6f, 2.5f, TEXT_2, a);   // shackle, hollowed, then the body
			rect(c, bx + 7.2f, y + 3.7f, 2.6f, 4f, 1.3f, 0xFF1A1A1E, a);
			rect(c, bx + 5f, y + 6f, 7f, 5f, 1.5f, TEXT_2, a);
		}
		text(c, label, bx + (locked ? 14f : 5f), y + 3f, locked || mod.pending() ? TEXT_2 : mod.instant() ? 0xFF46D68C : 0xFFFFB347, a);
	}

	/** A setting's on/off: the same button as the modules' own, small. */
	private void toggle(DrawContext c, Object key, float x, float y, boolean on, float a) {
		float ot = animTo("sw:" + key, on ? 1f : 0f, 14f);
		knob(c, x + 7f, y, 27f, 15f, ot, inside(x, y, 34f, 15f), a);   // right-aligned in its 34 wide place
	}

	/** A switch: track and knob, {@code ot} 0 off to 1 on. */
	private void knob(DrawContext c, float x, float y, float w, float h, float ot, boolean hover, float a) {
		rect(c, x, y, w, h, h / 2f, VeloAnim.lerpArgb(hover ? 0x40FFFFFF : 0x24FFFFFF, 0xFFF5F6F9, ot), a);
		float k2 = h - 4f;
		rect(c, x + 2f + ot * (w - h), y + 2f, k2, k2, k2 / 2f, VeloAnim.lerpArgb(0xFFB4B5BC, DARK_TEXT, ot), a);
	}

	/** Pushes the scissor for a units rect (version-safe: set with an identity pose, in gui pixels). */
	private void clip(DrawContext c, float x, float y, float w, float h) {
		ModuleScenes.pop(c);
		c.enableScissor(Math.round(x * k), Math.round(y * k), Math.round((x + w) * k), Math.round((y + h) * k));
		ModuleScenes.push(c);
		ModuleScenes.scale(c, k, k);
	}

	private void unclip(DrawContext c) {
		ModuleScenes.pop(c);
		c.disableScissor();
		ModuleScenes.push(c);
		ModuleScenes.scale(c, k, k);
	}

	// ---------------------------------------------------------------- render

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		// 2026-11-26 (owner: "mit R-Shift droppen FPS um 1000"): the menu is drawn at most twice the monitor's refresh rate
		// and replayed in between (GuiFrameCache); any input redraws it right away
		if (blurFrame) {
			// a real blur frame draws the sharp copy around the glass - never replayed in the frames after it
			frameCache.invalidate();
			renderLive(context, mouseX, mouseY, delta);
			return;
		}
		if (frameCache.replay(context, this.width, this.height)) {
			return;
		}
		frameCache.begin(context, this.width, this.height);
		boolean completed = false;
		try {
			renderLive(context, mouseX, mouseY, delta);
			completed = true;
		} finally {
			frameCache.end(context, completed);
		}
	}

	private final net.veloclient.velo.client.gui.glass.GuiFrameCache frameCache = new net.veloclient.velo.client.gui.glass.GuiFrameCache();

	private void renderLive(DrawContext context, int mouseX, int mouseY, float delta) {
		long now = System.nanoTime();
		dt = lastNanos < 0 ? 0f : Math.min(1f / 30f, (now - lastNanos) / 1_000_000_000f);   // a hitch never jumps the animation
		lastNanos = now;
		lastDelta = delta;
		k = Math.max(0.2f, this.height / REF_H * DrawerPrefs.size());   // Menu size (Settings): bigger units, same layout
		mouseU = mouseX / k;
		mouseV = mouseY / k;
		float dev = devScale();
		fontN = Math.max(2, Math.min(16, Math.round(2f * dev * TS)));
		textScale = fontN / 2f / dev;
		boolean opening = open && !autoHidden();
		openAnim = approach(openAnim, opening ? 1f : 0f, dt / (!expanded ? OPEN_TIME : opening ? 0.30f : 0.18f));
		handleAnim = approach(handleAnim, (!open || autoHidden()) && !expanded && !closing ? 1f : 0f, dt / HANDLE_TIME);
		expandAnim = approach(expandAnim, expanded ? 1f : 0f, dt / EXPAND_TIME);
		trans = Math.min(1f, trans + dt / PAGE_TIME);
		if (testOpen >= 0f) {
			openAnim = testOpen;
		}
		if (testTrans >= 0f) {
			trans = testTrans;
		}
		if (morphFromGui != null) {
			morphFrom = new float[] {morphFromGui[0] / k, morphFromGui[1] / k, morphFromGui[2] / k, morphFromGui[3] / k};
			morphFromGui = null;
			float[] base = baseRect();
			if (Math.abs(morphFrom[0] - base[0]) + Math.abs(morphFrom[1] - base[1]) + Math.abs(morphFrom[2] - base[2])
					+ Math.abs(morphFrom[3] - base[3]) < 8f) {
				// the window had the menu's own rect: nothing to grow, only the content changes
				morphFrom = null;
				morphT = 1f;
				arrive();
			}
		}
		boolean shown = expanded && open && !closing;
		splitNow = net.veloclient.velo.client.gui.window.VeloWindow.stepSplit(false,
				!net.veloclient.velo.client.gui.window.VeloWindow.recentlyShown());
		if (shown) {
			net.veloclient.velo.client.gui.window.VeloWindow.markHandoff();
		}
		morphT = approach(morphT, 1f, dt / 0.32f);
		if (pending != null) {
			handoffT = approach(handoffT, 1f, dt / 0.26f);
			if (handoffT >= 1f && !handoffDone) {
				handoffDone = true;
				Screen next = pending;
				this.client.execute(() -> {
					net.veloclient.velo.client.gui.window.VeloWindow.markHandoff();
					this.client.setScreen(next);
				});
			}
		}
		float glide = 1f - (float) Math.exp(-dt * 14f);
		for (Map.Entry<Page, Float> e : scrollTarget.entrySet()) {
			float cur = scroll.getOrDefault(e.getKey(), 0f);
			float target = clampScroll(e.getKey(), e.getValue());
			scroll.put(e.getKey(), Math.abs(target - cur) < 0.05f ? target : cur + (target - cur) * glide);
		}
		//? if <1.21.2 {
		/*if (blurOn()) {
			this.applyBlur(delta);
		}
		*///?} else if <1.21.5 {
		/*if (blurOn()) {
			this.applyBlur();
		}
		*///?}

		if (blurOn()) {
			float[] gr = rectNow();
			float gRad = radNow(gr) * k;   // the same curve as the glass, the pill's too
			float gx = gr[0] * k;
			float gy = gr[1] * k;
			float gw = gr[2] * k;
			float gh = gr[3] * k;
			if (blurFrame) {
				// a real blur this frame: the sharp copy around the glass (the game stays clear), the blurred one kept for later
				if (net.veloclient.velo.client.gui.glass.SharpFrame.prepareBoth()) {
					net.veloclient.velo.client.gui.glass.SharpFrame.drawOutside(context, this.width, this.height, gx, gy, gw, gh, gRad);
				}
			} else {
				// in between: the live game everywhere, the last blurred picture only behind the glass
				net.veloclient.velo.client.gui.glass.SharpFrame.drawBlurredInside(context, this.width, this.height, gx, gy, gw, gh, gRad);
			}
		}
		if (expandAnim < 0.5f) {
			renderHud(context, mouseX, mouseY, delta);   // the full menu covers the HUD; Edit HUD brings it back
		}

		hits.clear();
		overlayHits.clear();
		scrollbars.clear();
		float[] heldTrack = sliding != null ? sliderTrack.get(sliding) : null;
		sliderTrack.clear();   // rebuilt every frame (only the slider being dragged stays)
		if (heldTrack != null) {
			sliderTrack.put(sliding, heldTrack);
		}
		ModuleScenes.push(context);
		ModuleScenes.scale(context, k, k);
		renderHint(context);
		renderHandle(context);
		if (openAnim > 0.01f) {
			renderDrawer(context);
		}
		renderGhost(context);
		renderTour(context);
		ModuleScenes.pop(context);
		super.render(context, mouseX, mouseY, delta);
		if (closing && !closeScheduled && (openAnim <= 0.001f || System.nanoTime() - closingSince > 900_000_000L)) {
			closeScheduled = true;
			this.client.execute(() -> {
				if (net.veloclient.velo.client.util.ClientCompat.currentScreen() == this) {
					this.client.setScreen(null);
				}
			});
		}
	}

	/** Screen pixels per drawer unit. */
	private float devScale() {
		return k * net.veloclient.velo.client.util.ClientCompat.guiScale();
	}

	// ---- HUD elements, editable (gui pixels)

	private List<HudModule> hudModules() {
		List<HudModule> out = new ArrayList<>();
		for (Module module : ModuleRegistry.all()) {
			if (module instanceof HudModule hud && hud.isEnabled() && hud.width() > 0 && hud.height() > 0) {
				out.add(hud);
			}
		}
		return out;
	}

	private static int sw(HudModule hud) {
		return Math.round(hud.width() * hud.position().scale());
	}

	private static int sh(HudModule hud) {
		return Math.round(hud.height() * hud.position().scale());
	}

	private void renderHud(DrawContext context, int mouseX, int mouseY, float delta) {
		boolean elementsDrawn = hudBehind;
		hudBehind = false;
		if (!elementsDrawn) {
			net.veloclient.velo.client.hud.HudAutoLayout.update(this.width, this.height);   // (already done under the blur otherwise)
		}
		if (dragging != null && dragMoved) {
			context.fill(this.width / 2, 0, this.width / 2 + 1, this.height, 0x50FFFFFF);
			context.fill(0, this.height / 2, this.width, this.height / 2 + 1, 0x50FFFFFF);
		}
		HudModule labelled = null;
		int[] box = null;
		for (HudModule hud : hudModules()) {
			int w = sw(hud);
			int h = sh(hud);
			int x = hud.position().resolveX(this.width, w);
			int y = hud.position().resolveY(this.height, h);
			if (!elementsDrawn) {
				drawElement(context, hud, delta);
			}
			boolean active = hud == dragging || hud == resizing || hud == selected;
			boolean hover = !overDrawer(mouseX / k, mouseY / k) && mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
			float t = animTo("hud:" + hud.id(), active ? 1f : hover ? 0.6f : 0f, 9f);   // own key: a HUD module's toggle animates too
			if (t > 0.02f) {
				VeloDraw.strokeRounded(context, x - 3, y - 3, w + 6, h + 6, 4, VeloUi.withAlpha(WHITE, Math.round(255 * t)));
			}
			if (active || hover) {
				labelled = hud;
				box = new int[] {x, y, w, h};
			}
			if (hud == selected || hud == resizing) {
				VeloDraw.fillRounded(context, x + w - 1, y + h - 1, 6, 6, 1.5f, WHITE);
			}
		}
		sampled = labelled;
		if (labelled != null) {
			Text name = MenuKit.uiBold(labelled.displayName());
			Text size = MenuKit.mono(Math.round(labelled.position().scale() * 100) + "%");
			int cw = MenuKit.width(font(), name) + MenuKit.width(font(), size) + 20;
			int cx = Math.max(2, Math.min(this.width - cw - 2, box[0] - 3));
			int cy = box[1] - 18 < 4 ? box[1] + box[3] + 6 : box[1] - 18;
			VeloDraw.fillRounded(context, cx, cy, cw, 13, 6.5f, WHITE);
			MenuKit.text(context, font(), name, cx + 6, cy + 3, 0xFF141416);
			MenuKit.text(context, font(), size, cx + 12 + MenuKit.width(font(), name), cy + 4, 0xA0141416);
		}
	}

	private boolean overDrawer(double u, double v) {
		if (openAnim <= 0.5f) {
			return false;
		}
		if (expanded) {
			return true;   // the full menu owns the whole screen
		}
		float[] r = rectNow();
		return u >= r[0] && u <= r[0] + r[2] && v >= r[1] && v <= r[1] + r[3];
	}

	// ---- the glass drawer (units)

	private void renderHandle(DrawContext c) {
		float a = ease(handleAnim);
		if (a < 0.02f) {
			return;
		}
		// a glass tab on the right edge: red Velo dot over a chevron
		float w = 26f;
		float h = 84f;
		float x = W() - w + (1f - a) * 30f;
		float y = (H() - h) / 2f;
		boolean hover = mouseU >= x && mouseV >= y && mouseV <= y + h;
		VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(w + 14), Math.round(h), 12, 3, 3, alpha(0x60000000, a));
		rect(c, x, y, w + 14f, h, 12f, hover ? 0xE8262629 : classic() ? VeloUi.withAlpha(net.veloclient.velo.client.gui.widget.VeloStyle.classicGround(), net.veloclient.velo.client.gui.widget.VeloStyle.CLASSIC_ALPHA) : GLASS, a);
		stroke(c, x, y, w + 14f, h, 12f, 1f, alpha(GLASS_EDGE, a));
		img(c, LOGO, x + w / 2f - 8f, y + 14f, 16f, WHITE, a);
		icon(c, "d_chev_l", x + w / 2f - 7f, y + h / 2f + 2f, 14f, WHITE, a);
		hits.add(new Hit(x, y, w, h, () -> {
			open = true;
			net.veloclient.velo.client.sound.VeloUiSounds.expand();
		}));
	}

	/** A small glass hint above the game while the panel is out: what you can do with the HUD right here. */
	private void renderHint(DrawContext c) {
		if (promoMatte()) {
			return;
		}
		boolean show = open && !closing && !expanded && dragging == null && resizing == null && ghost == null && !overlayOpen() && tourStep < 0;
		float a = animTo("hint", show && openAnim > 0.6f ? 1f : 0f, 6f) * (1f - easeInOut(expandAnim));
		if (a < 0.02f) {
			return;
		}
		float free = rectNow()[0];
		Text t = fit("Drag elements to move  \u00b7  pull a corner to resize  \u00b7  click one for its settings", false, free - 70f);
		float w = tw(t) + 38f;
		float x = (free - w) / 2f;
		float y = (this.height - 66) / k - 26f + (1f - a) * 8f;   // above the hotbar and hearts
		// one edge only: the drop shadow under it read as a second, older outline (VELO-187); a darker fill, so a bright block
		// of the world behind it can't show through as a wedge at one end
		rect(c, x, y, w, 22f, 11f, 0xD0141418, a);
		stroke(c, x, y, w, 22f, 11f, 1f, alpha(GLASS_EDGE, a));
		icon(c, "d_layout", x + 10f, y + 5f, 12f, TEXT_2, a);
		text(c, t, x + 28f, y + 7f, TEXT_2, a);
	}

	/** Glass: tint and a light edge (brighter along the top, like light catching it). */
	private void glass(DrawContext c, float x, float y, float w, float h, float r, int tint, float a) {
		if (classic()) {
			// Classic: a solid flat panel, a short soft shadow, one hairline edge - the launcher's surfaces
			VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(w), Math.round(h), Math.round(r), 3, 3, alpha(0x50000000, a));
			VeloDraw.fillRounded(c, x, y, w, h, r, alpha(PANEL, a));
			VeloDraw.strokeRounded(c, x, y, w, h, r, 1f, alpha(0x14FFFFFF, a));
			return;
		}
		// no drop shadow: under translucent glass it showed through as a dark band
		rect(c, x, y, w, h, r, tint, a);
		stroke(c, x, y, w, h, r, 1f, alpha(0x24FFFFFF, a));
	}

	private void renderDrawer(DrawContext c) {
		float a = glassAlpha();
		float e = easeInOut(expandAnim);
		float[] r = rectNow();
		float x = r[0];
		float y = r[1];
		float w = r[2];
		float h = r[3];
		if (e > 0.01f) {
			// a light veil over the blurred game - not a black overlay
			c.fill(0, 0, (int) Math.ceil(W()) + 1, (int) Math.ceil(H()) + 1,
					alpha(net.veloclient.velo.client.gui.window.VeloWindow.menuVeil(), e * a * (1f - splitNow)));
		}
		float rad = radNow(r);
		if (splitNow > 0.001f) {
			net.veloclient.velo.client.gui.window.VeloWindow.drawSplit(c, x, y, x + w, y + h, k, splitNow, Math.round(rad),
					alpha(net.veloclient.velo.client.gui.window.VeloWindow.menuPanel(), a),
					alpha(net.veloclient.velo.client.gui.window.VeloWindow.menuEdge(), a));
		} else {
			glass(c, x, y, w, h, rad, net.veloclient.velo.client.gui.glass.GlassPrefs.tint(VeloAnim.lerpArgb(GLASS, classic() ? GLASS_FULL : 0xB4121216, e)), a);
		}
		glassHit = new Hit(x, y, w, h, () -> {
		});
		hits.add(glassHit);   // eats clicks on the glass itself

		// content settles into the glass once it has most of its shape
		float shown = contentShown() * (growing() ? clamp01((openAnim - 0.3f) / 0.45f) : 1f);
		boolean splitting = splitNow > 0.001f;
		if (splitting) {
			shown = 1f;   // coming back from the Locker/Store: the closing panels uncover the content, no fade
		}
		float pa = a * shown * clamp01(1f - e * 2.2f);
		float fa = a * shown * clamp01((e - 0.45f) * 2.2f);
		// the live layout is drawn last, so its overlay anchors win; the other one adds no hits
		if (expanded) {
			if (pa > 0.01f) {
				layout(c, false, x, y, w, h, pa);
			}
			if (fa > 0.01f) {
				layout(c, true, x, y, w, h, fa);
			}
		} else {
			if (fa > 0.01f) {
				layout(c, true, x, y, w, h, fa);
			}
			if (pa > 0.01f) {
				layout(c, false, x, y, w, h, pa);
			}
		}
		// dropdowns slide and fade in, and out again (the last one is kept for its fade-out)
		if (dropdown != null) {
			lastDropdown = dropdown;
			lastDropdownAt = dropdownAt;
		}
		float dd = animTo("dropdownAnim", dropdown != null ? 1f : 0f, 16f);
		if (dd > 0.02f && lastDropdown != null && lastDropdownAt != null) {
			drawingOverlay = true;
			try {
				renderDropdown(c, a * dd, dd);
			} finally {
				drawingOverlay = false;
			}
		}
		if (profileMenu) {
			drawingOverlay = true;
			try {
				renderProfileMenu(c, a);
			} finally {
				drawingOverlay = false;
			}
		}
	}

	private void layout(DrawContext c, boolean full, float x, float y, float w, float h, float a) {
		boolean live = full == expanded;
		if (splitNow <= 0.001f) {
			layoutIn(c, full, live, x, y, w, h, a);
			return;
		}
		// still split: the content is only there where a panel is
		int n = hits.size();
		for (float[] region : net.veloclient.velo.client.gui.window.VeloWindow.splitRegions(x, y, x + w, y + h, k, splitNow)) {
			if (region[2] - region[0] < 1f || region[3] - region[1] < 1f) {
				continue;
			}
			hits.subList(n, hits.size()).clear();
			clip(c, region[0], region[1], region[2] - region[0], region[3] - region[1]);
			layoutIn(c, full, live, x, y, w, h, a);
			unclip(c);
		}
	}

	private void layoutIn(DrawContext c, boolean full, boolean live, float x, float y, float w, float h, float a) {
		int n = hits.size();
		clip(c, x, y, w, h);
		if (full) {
			float[] f = fullRect();
			float rise = growing() ? (1f - outCubic(openAnim)) * 10f : 0f;
			renderFull(c, x + (w - f[2]) / 2f, y + (h - f[3]) / 2f + rise, f[2], f[3], a, live);
		} else {
			renderPanel(c, x, y, h, a, live);
		}
		unclip(c);
		if (!live) {
			hits.subList(n, hits.size()).clear();
		}
	}

	private void renderPanel(DrawContext c, float x, float y, float h, float a, boolean live) {
		// header: red dot, Velo, profile dropdown, grow into the full menu, slide away
		float hy = y + 14f;
		img(c, LOGO, x + PAD, hy - 4f, 20f, WHITE, a);
		float bx = x + DW - PAD - 22f;
		roundButton(c, "d_collapse", bx, hy - 5f, 22f, a, () -> {
			open = false;
			net.veloclient.velo.client.sound.VeloUiSounds.collapse();
			profileMenu = false;
			moreMenu = false;
		});
		float ex = bx - 26f;
		roundButton(c, "d_expand", ex, hy - 5f, 22f, a, () -> setExpanded(true));
		float px = renderProfileButton(c, ex - 6f, hy - 5f, a);
		if (live) {
			tourAnchor.put("collapse", new float[] {bx, hy - 5f, 22f, 22f});
			tourAnchor.put("expand", new float[] {ex, hy - 5f, 22f, 22f});
			tourAnchor.put("profile", new float[] {px, hy - 5f, ex - 6f - px, 22f});
			tourAnchor.put("panel", new float[] {x, y, DW, h});
		}

		// pages
		float cy = y + HEADER;
		float ch = h - HEADER - 8f;   // no dock in the panel: the features are on Home
		if (live) {
			bodyTop = cy;
			bodyBottom = cy + ch;
		}
		clip(c, x + 1f, cy, DW - 2f, ch);
		pages(c, x, DW, cy, ch, a, live, false);
		unclip(c);

	}

	/** The current page sliding in over the one before (a short slide and a crossfade). */
	/** A page change: the old one steps back fast, the new one settles in, tile after tile from the side it comes from. */
	private void pages(DrawContext c, float x, float pw, float top, float height, float a, boolean live, boolean full) {
		if (trans >= 1f || fromPage == null) {
			renderAnyPage(c, page(), x, pw, top, height, a, live, full);
			return;
		}
		float gone = clamp01(1f - trans / 0.35f);
		if (gone > 0.01f) {
			int n = hits.size();
			renderAnyPage(c, fromPage, x, pw, top, height, a * gone, false, full);
			hits.subList(n, hits.size()).clear();
		}
		boolean tiles = full && page().kind() != Kind.MODULE;
		ripple = tiles ? trans : -1f;
		float rise = tiles ? 0f : (1f - outCubic(trans)) * 9f;
		renderAnyPage(c, page(), x, pw, top + rise, height, tiles ? a : a * clamp01((trans - 0.15f) / 0.6f), live, full);
		ripple = -1f;
	}

	private void renderAnyPage(DrawContext c, Page p, float x, float pw, float top, float height, float a, boolean live, boolean full) {
		if (!full) {
			renderPage(c, p, x, pw, top, height, a, live);
		} else if (p.kind() == Kind.MODULE) {
			net.veloclient.velo.client.gui.window.ModulePreview.Kind kind = net.veloclient.velo.client.gui.window.ModulePreview.kind(p.module());
			boolean preview = kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.HUD
					|| kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.CROSSHAIR
					|| kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.SCENE;
			if (preview && pw >= 600f) {
				// settings on the left, a live preview of what you're changing on the right
				float gap = 24f;
				float pvW = Math.min(360f, pw * 0.4f);
				float cw = Math.min(500f, pw - 48f - pvW - gap);
				float cx = x + (pw - (cw + gap + pvW)) / 2f;
				renderPage(c, p, cx, cw, top, height, a, live);
				// previews with a person in them want more height
				float tall = p.module().id().equals("opponent-armor") || ModuleScenes.wantsFigure(p.module()) ? 1f : 0.72f;
				drawPreview(c, p.module(), kind, cx + cw + gap, top + 8f, pvW, Math.min(height - 16f, pvW * tall + 14f), a, live);
			} else {
				float cw = Math.min(560f, pw - 48f);
				renderPage(c, p, x + (pw - cw) / 2f, cw, top, height, a, live);
			}
		} else {
			renderGrid(c, p, x, pw, top, height, a, live);
		}
	}

	/** The module's live preview (the same scenes the old settings window had), drawn in gui pixels. */
	private void drawPreview(DrawContext c, Module m, net.veloclient.velo.client.gui.window.ModulePreview.Kind kind, float x, float y, float w, float h, float a,
			boolean live) {
		if (a < 0.4f) {
			return;
		}
		if (classic()) {
			text(c, Mo("PREVIEW"), x + 2f, y, TEXT_3, a);
			y += 14f;
			h -= 14f;
		}
		ModuleScenes.pop(c);
		int bx = Math.round(x * k);
		int by = Math.round(y * k);
		int bw = Math.round(w * k);
		int bh = Math.round(h * k);
		try {
			switch (kind) {
				case HUD -> {
					if (classic()) {
						net.veloclient.velo.client.gui.window.ModulePreview.backdrop(c, bx, by, bw, bh);
					}
					net.veloclient.velo.client.gui.window.ModulePreview.drawHud(c, (HudModule) m, bx, by, bw, bh, lastDelta);
				}
				case CROSSHAIR -> {
					net.veloclient.velo.client.gui.window.ModulePreview.backdrop(c, bx, by, bw, bh);
					net.veloclient.velo.client.gui.window.ModulePreview.drawCrosshair(c, bx, by, bw, bh);
				}
				default -> {
					ModuleScenes.drawUnder(c, m, bx, by, bw, bh);
					// only on the page in front: two 3D players in one frame crash Vulkan
					if (live && ModuleScenes.wantsFigure(m)) {
						net.veloclient.velo.client.gui.widget.EntityPreviewWidget.drawPreviewDoll(c, bx + 4, by + 4, bw - 8, bh - 8, ModuleScenes.hurtPulse(m));
					}
					ModuleScenes.drawOver(c, m, bx, by, bw, bh);
				}
			}
		} catch (RuntimeException ignored) {
			// a preview never breaks the menu
		}
		VeloDraw.strokeRounded(c, bx, by, bw, bh, 8, 0x24FFFFFF);
		ModuleScenes.push(c);
		ModuleScenes.scale(c, k, k);
	}

	private void roundButton(DrawContext c, String iconKey, float x, float y, float size, float a, Runnable click) {
		boolean hover = inside(x, y, size, size);
		rect(c, x, y, size, size, 6f, hover ? raised() : surface(), a);
		float is = size * 0.55f;
		icon(c, iconKey, x + (size - is) / 2f, y + (size - is) / 2f, is, WHITE, a);
		hits.add(new Hit(x, y, size, size, click));
	}

	/** The search field. It's always the focused field (typing anywhere goes here), so it always shows the caret. */
	private void renderSearch(DrawContext c, float x, float y, float w, float h, float a, boolean live, float top, float height) {
		boolean focused = editing == null && listening == null && listeningChord == null;
		if (inside(x, y, w, h)) {
			net.veloclient.velo.client.util.IBeamCursor.ibeam(c);
		}
		rect(c, x, y, w, h, 6f, surface(), a);
		if (focused) {
			stroke(c, x, y, w, h, 6f, 1f, alpha(0x30FFFFFF, a));
		}
		float iy = y + (h - 12f) / 2f;
		icon(c, "d_search", x + 10f, iy, 12f, focused ? WHITE : TEXT_2, a);
		String q = search.toString();
		float tx = x + 29f;
		float ty = y + (h - 8f) / 2f;
		float caretX = tx;
		if (w < 90f) {
			// squeezed to an icon: typing still searches
		} else if (q.isEmpty()) {
			text(c, R("Search"), tx + 2f, ty, TEXT_3, a);
		} else {
			int from = 0;
			while (from < searchEdit.caret() && tw(R(q.substring(from, searchEdit.caret()))) > w - 58f) {
				from++;
			}
			int to = q.length();
			while (to > from && tw(R(q.substring(from, to))) > w - 58f) {
				to--;
			}
			int s0 = Math.max(from, Math.min(to, searchEdit.start()));
			int s1 = Math.max(from, Math.min(to, searchEdit.stop()));
			if (s1 > s0) {
				rect(c, tx + tw(R(q.substring(from, s0))), ty - 2f, tw(R(q.substring(s0, s1))), 12f, 2f, VeloUi.withAlpha(acc(), 0xB0), a);
			}
			text(c, R(q.substring(from, to)), tx, ty, WHITE, a);
			caretX = tx + tw(R(q.substring(from, Math.max(from, Math.min(to, searchEdit.caret()))))) + 0.5f;
			int first = from;
			hit(live, top, height, x, y, w - 26f, h, () -> {
				searchEdit.place(indexAt(search, first, tx), false);
				textDrag = () -> searchEdit.place(indexAt(search, first, tx), true);
			});
			hit(live, top, height, x + w - 24f, y + (h - 20f) / 2f, 20f, 20f, () -> search.setLength(0));
			icon(c, "d_x", x + w - 19f, y + (h - 10f) / 2f, 10f, TEXT_2, a);
		}
		if (focused && w >= 90f && searchEdit.caretVisible()) {
			rect(c, caretX, y + (h - 12f) / 2f, 1.5f, 12f, 0f, WHITE, a);
		}
	}

	/** Drawing a dropdown or the profile menu itself: only these may react to the mouse while one is open. */
	private boolean drawingOverlay;

	private boolean inside(float x, float y, float w, float h) {
		// with a dropdown open, what is behind it must not light up under the cursor (VELO-187)
		if (!drawingOverlay && overlayOpen()) {
			return false;
		}
		return mouseU >= x && mouseU < x + w && mouseV >= y && mouseV < y + h;
	}

	// ---- the full menu (the panel grown big): category pills on top, search and profile; card grid; a dock along the bottom

	/** The places beside Modules in the full menu's navigation: MenuShell entry id ("store" opens the Store), icon, name. */
	private static final String[][] NAV_ITEMS = {{"skins", "d_shirt", "Locker"}, {"store", "d_bag", "Store"}, {"friends", "d_users", "Friends"},
			{"clips", "d_video", "Clips"}, {"mods", "d_puzzle", "Mods & Packs"}, {"map", "d_map", "Map"}};
	private static final int DARK_TEXT = 0xFF141416;

	// the launcher's surfaces: side, panel, cards, raised
	private static final int SIDE = 0xFF0F1012;
	private static final int PANEL = 0xFF151618;

	private static int surface() {
		return classic() ? 0xFF222326 : 0x12FFFFFF;
	}

	private static int raised() {
		return classic() ? 0xFF2E2F33 : 0x1CFFFFFF;
	}

	private void renderFull(DrawContext c, float x, float y, float w, float h, float a, boolean live) {
		// the navigation stands on the left (icons only when the menu is narrow); everything else sits beside it
		float side = shownSideWidth(w);
		renderSide(c, x, y, side, h, a);
		x += side;
		w -= side;
		// header: the categories, search, profile, shrink, close
		float rowTop = y + 12f;
		float closeX = x + w - 14f - 24f;
		roundButton(c, "d_x", closeX, rowTop, 24f, a, this::closeToGame);
		boolean glass = !classic();
		Page cur = page();
		boolean toModule = cur.kind() == Kind.MODULE;
		if (trans < 1f && fromPage != null && toModule != (fromPage.kind() == Kind.MODULE)) {
			renderMorph(c, toModule ? fromPage : cur, toModule ? cur : fromPage, toModule, x, y, w, h, closeX, rowTop, a, live);
			return;
		}
		if (toModule) {
			renderModuleFull(c, cur, x, y, w, h, closeX, rowTop, a, live);
			return;
		}
		renderGridContent(c, cur, x, y, w, h, closeX, rowTop, a, live);
	}

	private float[] morphCard;
	private Module morphModule;
	private Module morphSkip;
	private float ripple = -1f;
	private float pillX = Float.NaN;
	private float pillW;
	private float pillY;

	/** Card <-> page: the tile itself travels and becomes the preview pane while the rest makes way. */
	private void renderMorph(DrawContext c, Page grid, Page mod, boolean toModule, float x, float y, float w, float h,
			float closeX, float rowTop, float a, boolean live) {
		float p = toModule ? trans : 1f - trans;
		float s = p * p * (3f - 2f * p);
		float gridA = a * clamp01(1f - p / 0.55f);
		float modA = a * clamp01((p - 0.5f) / 0.5f);
		boolean fly = morphCard != null && morphModule == mod.module();
		if (gridA > 0.01f) {
			int n = hits.size();
			morphSkip = fly ? morphModule : null;
			renderGridContent(c, grid, x, y, w, h, closeX, rowTop, gridA, live && !toModule);
			morphSkip = null;
			if (toModule) {
				hits.subList(n, hits.size()).clear();
			}
		}
		if (fly) {
			// the tile itself becomes the page: it grows over the whole menu beside the sidebar
			float[] r = lerpRect(morphCard, new float[] {x, y, w, h}, s);
			float stays = clamp01((1f - p) / 0.35f);
			float round = 9f + (rad(24f) - 9f) * s;
			rect(c, r[0], r[1], r[2], r[3], round, 0x18FFFFFF, a * stays);
			stroke(c, r[0], r[1], r[2], r[3], round, 1f, alpha(0x30FFFFFF, a * stays));
		}
		if (modA > 0.01f) {
			int n = hits.size();
			morphIcon = fly;
			renderModuleFull(c, mod, x, y, w, h, closeX, rowTop, modA, live && toModule);
			if (!toModule) {
				hits.subList(n, hits.size()).clear();
			}
		}
		morphIcon = false;
		if (!fly) {
			return;
		}
		// its icon travels from the tile's middle to the corner beside the page's name
		float from = cardIconSize(morphCard[3]);
		float size = from + (PAGE_ICON - from) * s;
		float cx = morphCard[0] + morphCard[2] / 2f;
		float cy = morphCard[1] + (morphCard[3] - CARD_STRIP) / 2f;
		cx += (x + MODULE_TITLE + PAGE_ICON / 2f - cx) * s;
		cy += (rowTop + 12f - cy) * s;
		moduleIcon(c, mod.module(), cx - size / 2f, cy - size / 2f, size, WHITE, a);
	}

	private static final float PAGE_ICON = 18f;
	/** Where a module page's icon and name start: right of its back button. */
	private static final float MODULE_TITLE = 40f;
	private boolean morphIcon;   // the page's icon is still on its way: don't draw it twice

	/** The full menu as a list: the category bar, the search and the tiles. */
	private void renderGridContent(DrawContext c, Page gp, float x, float y, float w, float h, float closeX, float rowTop, float a, boolean live) {
		boolean glass = !classic();
		float sb = closeX - 29f;
		roundButton(c, "d_shrink", sb, rowTop, 24f, a, () -> setExpanded(false));
		float searchW = searchWidth(w);
		float searchX = sb - 8f - searchW;
		renderProfileButton(c, searchX - 8f, rowTop + 1f, a);
		renderSearch(c, searchX, rowTop, searchW, 24f, a, live, -1e4f, 2e4f);
		title(c, "Modules", x + 17f, rowTop + 12f, a);

		int active = search.isEmpty() ? tabOf(gp) : -1;
		int n = cats.size() + 1;
		String[] names = new String[n];
		names[0] = "All";
		for (int i = 1; i < n; i++) {
			names[i] = cats.get(i - 1).name();
		}
		float words = 0f;
		for (String name : names) {
			words += tw(B(name));
		}
		float pad = Math.max(2f, Math.min(10f, (w - 28f - words - (n - 1) * 2f) / (2f * n)));
		float px = x + 16f;
		float py = rowTop + 33f;
		float[][] tabBoxes = new float[n][];
		Text[] labels = new Text[n];
		for (int i = 0; i < n; i++) {
			labels[i] = B(names[i]);
			float pw = tw(labels[i]) + pad * 2f;
			tabBoxes[i] = new float[] {px, py, pw, 22f};
			int tab = i;
			hits.add(new Hit(px, py, pw, 22f, () -> showTab(tab)));
			px += pw + 2f;
		}
		pillTabs(c, tabBoxes, labels, null, active, x, String.join("|", names), a);

		float top = py + 22f + 12f;
		float bottom = y + h - 8f;
		if (live) {
			bodyTop = top;
			bodyBottom = bottom;
		}
		clip(c, x, top - 4f, w, bottom - top + 4f);
		// arriving from another R-Shift page only the content below the header comes up
		float rise = arriveRise();
		if (gp.equals(page())) {
			pages(c, x, w, top + rise, bottom - top, a, live, true);
		} else {
			renderAnyPage(c, gp, x, w, top + rise, bottom - top, a, live, true);
		}
		unclip(c);
	}

	private boolean modulePane;

	/** The header's search box: one width on every page, narrow frames get less. */
	private static float searchWidth(float contentWidth) {
		return Math.max(90f, Math.min(170f, contentWidth * 0.3f));
	}

	/**
	 * The animated pill tabs: a dark track and one accent pill that glides to the active tab. {@code boxes} are the tabs
	 * {x, y, w, h}; the pill is kept relative to {@code originX} under {@code set}, so it travels across pages with the
	 * same tabs.
	 */
	private void pillTabs(DrawContext c, float[][] boxes, Text[] labels, String[] badges, int active, float originX, String set, float a) {
		int n = labels.length;
		if (n == 0) {
			return;
		}
		float[] first = boxes[0];
		float[] last = boxes[n - 1];
		rect(c, first[0] - 2f, first[1], last[0] + last[2] - first[0] + 4f, first[3], first[3] / 2f, 0x3A000000, a);
		if (active >= 0 && active < n) {
			float rel = boxes[active][0] - originX;
			long now = System.nanoTime();
			if (Float.isNaN(headPill) || !set.equals(headPillPage)) {
				headPill = rel;
				headPillW = boxes[active][2];
				headPillPage = set;
			} else {
				float step = 1f - (float) Math.exp(-Math.min(1f / 30f, (now - headNanos) / 1_000_000_000f) * 18f);
				headPill += (rel - headPill) * step;
				headPillW += (boxes[active][2] - headPillW) * step;
			}
			headNanos = now;
			rect(c, originX + headPill, first[1] + 2f, headPillW, first[3] - 4f, (first[3] - 4f) / 2f, acc(), a);
		}
		for (int i = 0; i < n; i++) {
			float[] b = boxes[i];
			boolean on = i == active;
			float hover = animTo("tab:" + set + i, !on && inside(b[0], b[1], b[2], b[3]) ? 1f : 0f, 14f);
			if (hover > 0.01f) {
				rect(c, b[0], b[1] + 2f, b[2], b[3] - 4f, (b[3] - 4f) / 2f, 0x1AFFFFFF, a * hover);
			}
			float badge = badges == null || badges[i] == null ? 0f : tw(B(badges[i])) + 12f;
			float tx = b[0] + (b[2] - tw(labels[i]) - badge) / 2f;
			// the label turns as the pill slides under it, never light on a light pill or dark on the dark track
			float under = active < 0 ? 0f : clamp01((Math.min(b[0] + b[2], originX + headPill + headPillW) - Math.max(b[0], originX + headPill)) / b[2]);
			text(c, labels[i], tx, b[1] + (b[3] - 8f) / 2f, VeloAnim.lerpArgb(VeloAnim.lerpArgb(TEXT_2, WHITE, hover), onAcc(), under), a);
			if (badge > 0f) {
				float gx = tx + tw(labels[i]) + 4f;
				rect(c, gx, b[1] + 4f, badge - 4f, b[3] - 8f, (b[3] - 8f) / 2f, on ? onAcc() : acc(), a);
				text(c, B(badges[i]), gx + 4f, b[1] + (b[3] - 8f) / 2f, on ? acc() : onAcc(), a);
			}
		}
	}

	/** A module's page - its live preview on the left, its settings in a column on the right, Reset and Done below. */
	private void renderModuleFull(DrawContext c, Page p, float x, float y, float w, float h, float closeX, float rowTop, float a, boolean live) {
		Module m = p.module();
		// back sits left of the title, where a back button is looked for
		boolean hover = inside(x + 12f, rowTop + 2f, 20f, 20f);
		rect(c, x + 12f, rowTop + 2f, 20f, 20f, 6f, hover ? raised() : surface(), a);
		icon(c, "d_chev_l", x + 16f, rowTop + 6f, 12f, WHITE, a);
		hits.add(new Hit(x + 12f, rowTop + 2f, 20f, 20f, this::back));
		float titleX = x + MODULE_TITLE;
		if (!morphIcon) {
			moduleIcon(c, m, titleX, rowTop + 12f - PAGE_ICON / 2f, PAGE_ICON, WHITE, a);
		}
		title(c, m.displayName(), titleX + PAGE_ICON + 8f, rowTop + 12f, a);

		float top = rowTop + 33f;
		float bottom = y + h - 12f;
		float sw = Math.min(302f, w * 0.44f);
		float sx = x + w - 14f - sw;
		float pvX = x + 14f;
		float pvW = sx - 12f - pvX;
		float pvH = bottom - top;
		rect(c, pvX, top, pvW, pvH, 10f, 0x2E000000, a);
		net.veloclient.velo.client.gui.window.ModulePreview.Kind kind = net.veloclient.velo.client.gui.window.ModulePreview.kind(m);
		if (kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.HUD
				|| kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.CROSSHAIR
				|| kind == net.veloclient.velo.client.gui.window.ModulePreview.Kind.SCENE) {
			text(c, R("Live preview"), pvX + 12f, top + 12f, TEXT_3, a);
			drawPreview(c, m, kind, pvX + 8f, top + 28f, pvW - 16f, pvH - 36f, a, live);
		} else {
			List<Text> lines = wrap(m.description(), Math.min(300f, pvW - 40f), 5);
			for (int i = 0; i < lines.size(); i++) {
				text(c, lines.get(i), pvX + (pvW - tw(lines.get(i))) / 2f, top + pvH / 2f - lines.size() * 6.5f + i * 13f, TEXT_2, a);
			}
		}

		float listH = pvH - 34f;
		if (live) {
			bodyTop = top;
			bodyBottom = top + listH;
		}
		clip(c, sx - 2f, top, sw + 4f, listH);
		modulePane = true;
		float in = trans < 1f && fromPage != null ? (1f - outCubic(p.equals(page()) ? trans : 1f - trans)) * 18f : 0f;
		renderPage(c, p, sx - PAD + in, sw + 2f * PAD, top - 4f, listH + 4f, a, live);
		modulePane = false;
		unclip(c);

		float by = bottom - 26f;
		if (m instanceof HudModule hud) {
			float rw = tw(B("Reset position")) + 36f;
			boolean over = inside(sx, by, rw, 26f);
			rect(c, sx, by, rw, 26f, 7f, over ? raised() : surface(), a);
			icon(c, "d_reset", sx + 9f, by + 7f, 12f, WHITE, a);
			text(c, B("Reset position"), sx + 26f, by + 9f, WHITE, a);
			hits.add(new Hit(sx, by, rw, 26f, () -> {
				hud.position().resetToDefault();
				VeloProfileStore.saveActive();
			}));
		}
		float dw = tw(B("Done")) + 30f;
		toneButton(c, sx + sw - dw, by, dw, 26f, null, "Done", a, this::back);
	}

	/** The full menu's navigation: a flush column - Edit HUD, the game's places, yours, Settings and the account. */
	private void renderSide(DrawContext c, float x, float y, float w, float h, float a) {
		boolean named = w > 90f;
		float r = rad(24f);
		navBoxes.clear();
		navIds.clear();
		if (floating) {
			// an open page: its own sheet over the world
			rect(c, x, y, w - 1f, h, r, net.veloclient.velo.client.gui.widget.VeloStyle.panel(), a);
		} else {
			clip(c, x, y, w, h);
			rect(c, x, y, w + r, h, r, classic() ? SIDE : 0x33000000, a);
			unclip(c);
		}

		img(c, LOGO, x + (named ? 15f : (w - 20f) / 2f), y + 13f, 20f, WHITE, a);
		if (named) {
			title(c, "VELO", x + 42f, y + 23f, a);
		}

		java.util.Set<String> ids = new java.util.HashSet<>();
		for (Feature f : features()) {
			ids.add(f.id());
		}
		List<String[]> rows = new ArrayList<>();   // {id, icon, name}; id null = a gap between the groups
		String[] order;
		//? if <26.1 {
		boolean playing = this.client.world != null;   // from the title screen there is no HUD to edit
		//?} else {
		/*boolean playing = this.minecraft.level != null;
		*///?}
		if (playing) {
			rows.add(new String[] {"hud", "d_move", "Edit HUD"});   // always at hand, on every page
			rows.add(new String[] {null, null, ""});
		}
		order = new String[] {"modules", "keys", "*", "skins", "store", "*", "friends", "map", "clips", "mods"};
		for (String id : order) {
			if (id.startsWith("*")) {
				rows.add(new String[] {null, null, id.substring(1)});
				continue;
			}
			if (id.equals("modules")) {
				rows.add(new String[] {"modules", "d_grid", "Modules"});
				continue;
			}
			if (id.equals("keys")) {
				rows.add(new String[] {"keys", "d_keyboard", "Keybinds"});
				continue;
			}
			for (String[] item : NAV_ITEMS) {
				if (item[0].equals(id) && (id.equals("store") || ids.contains(id))) {
					rows.add(item);
				}
			}
		}

		boolean account = true;
		float footH = 24f + (account ? 40f : 0f) + 8f;
		float top = y + 42f;
		int sections = 0;
		for (String[] row : rows) {
			sections += row[0] == null ? 1 : 0;
		}
		float free = y + h - footH - top;
		float headH = 11f;
		float step = Math.max(14f, Math.min(28f, (free - sections * headH) / (rows.size() - sections)));
		float iy = top;
		String tip = null;
		float tipY = 0f;
		sidePill(c, x, y, w, h - footH, rows, top, step, headH, footH, a);
		for (int i = 0; i <= rows.size(); i++) {
			boolean settings = i == rows.size();
			String[] row = settings ? new String[] {"settings", "d_gear", "Settings"} : rows.get(i);
			if (settings) {
				iy = y + h - footH;
				step = 24f;
			}
			if (row[0] == null) {
				iy += headH;
				continue;
			}
			float ih = step - 2f;
			String id = row[0];
			boolean on = navActive != null ? id.equals(navActive)
					: id.equals("modules") && search.isEmpty();
			boolean hover = inside(x + 8f, iy, w - 16f, ih);
			float ht = animTo("side:" + id, hover && !on ? 1f : 0f, 0.95f);
			if (ht > 0.01f) {
				// the fill grows out of the row's middle and stays inside the row: the icon and name never move
				float grow = (1f - ht) * 6f;
				rect(c, x + 8f + grow, iy, w - 16f - grow * 2f, ih, 7f, 0x38FFFFFF, a * ht);
			}
			int ink = on ? WHITE : VeloAnim.lerpArgb(TEXT_2, WHITE, ht);
			float size = Math.min(12f, ih - 4f);
			icon(c, row[1], named ? x + 16f : x + (w - size) / 2f, iy + (ih - size) / 2f, size, ink, a);
			if (named) {
				text(c, B(row[2]), x + 34f, iy + (ih - 8f) / 2f, ink, a);
			} else if (hover) {
				tip = row[2];
				tipY = iy + (ih - 17f) / 2f;
			}
			navBoxes.add(new float[] {x + 8f, iy, w - 16f, ih});
			navIds.add(id);
			hits.add(new Hit(x + 8f, iy, w - 16f, ih, () -> {
				switch (id) {
					case "modules" -> showTab(0);
					case "store" -> {
						net.veloclient.velo.client.gui.window.VeloWindow.markHandoff();
						this.client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(this));
					}
					case "keys" -> this.client.setScreen(new net.veloclient.velo.client.gui.VeloKeybindsScreen(this));
					case "hud" -> editHud();   // owner 2026-11-25: the side panel slides away too
					default -> openEntry(id);
				}
			}));
			iy += step;
		}

		if (account) {
			renderAccount(c, x + (named ? 8f : 5f), y + h - 40f, w - (named ? 16f : 10f), 32f, a);
		}
		if (tip != null) {
			Text t = B(tip);
			rect(c, x + w + 4f, tipY, tw(t) + 14f, 17f, 6f, 0xF0151518, a);
			text(c, t, x + w + 11f, tipY + 4.5f, WHITE, a);
		}
	}

	/** Where the selected row's pill stands, below the sidebar's top; shared by every page so it glides between them. */
	private static float sidePillY = Float.NaN;
	private static long sidePillNanos;

	private void sidePill(DrawContext c, float x, float y, float w, float body, List<String[]> rows, float top, float step, float headH,
			float footH, float a) {
		String active = navActive != null ? navActive : search.isEmpty() ? "modules" : "";
		float iy = top;
		float target = Float.NaN;
		for (String[] row : rows) {
			if (row[0] == null) {
				iy += headH;
				continue;
			}
			if (row[0].equals(active)) {
				target = iy - y;
			}
			iy += step;
		}
		float ih = step - 2f;
		if (active.equals("settings")) {
			target = body;
			ih = 22f;
		}
		if (Float.isNaN(target)) {
			sidePillY = Float.NaN;
			return;
		}
		long now = System.nanoTime();
		if (Float.isNaN(sidePillY) || now - sidePillNanos > 600_000_000L) {
			sidePillY = target;
		} else {
			sidePillY += (target - sidePillY) * (1f - (float) Math.exp(-Math.min(1f / 30f, (now - sidePillNanos) / 1_000_000_000f) * 18f));
		}
		sidePillNanos = now;
		rect(c, x + 8f, y + sidePillY, w - 16f, ih, 7f, 0x1FFFFFFF, a);
		rect(c, x + 8f, y + sidePillY, w - 16f, ih, 7f, VeloUi.withAlpha(tone(), 0xD9), a);
		if (!classic()) {
			stroke(c, x + 8f, y + sidePillY, w - 16f, ih, 7f, 1f, alpha(0x38FFFFFF, a));   // the glass edge on the red
		}
		rect(c, x + 14f, y + sidePillY, w - 28f, 0.5f, 0f, 0x59FFFFFF, a);
	}

	/** Who you play as, at the foot of the navigation; a click lists the other accounts and switches on the spot. */
	private void renderAccount(DrawContext c, float x, float y, float w, float h, float a) {
		boolean can = net.veloclient.velo.devbuild.accounts.AccountSwitcher.available();
		boolean hover = can && inside(x, y, w, h);
		rect(c, x, y, w, h, 7f, hover ? raised() : surface(), a);
		String name = net.veloclient.velo.client.util.ClientCompat.sessionName();
		if (a > 0.5f) {
			net.veloclient.velo.client.gui.PlayerHeads.draw(c, net.veloclient.velo.client.util.ClientCompat.sessionUuid(), name,
					Math.round(w < 70f ? x + (w - 20f) / 2f : x + 6f), Math.round(y + 6f), 20);
		}
		boolean narrow = w < 70f;   // the folded navigation: only your head, the lists open wider
		if (!narrow) {
			text(c, fit(name, true, w - 36f), x + 32f, y + 7f, WHITE, a);
		}
		String status = can ? net.veloclient.velo.devbuild.accounts.AccountSwitcher.status() : null;
		String sub = status != null ? status : can ? "Switch" : "Signed in";
		if (!narrow) {
			text(c, fit(sub, false, w - 36f), x + 32f, y + 18f, status != null ? acc() : TEXT_3, a);
		}
		if (!can) {
			return;
		}
		navBox("account", x, y, w, h, this::switchAccount);
		float top = y - 4f;
		float pw = Math.max(w, 130f);
		if (rejoinNeeded()) {
			float ry = top - 22f;
			whiteButton(c, x, ry, pw, 20f, null, "Rejoin", inside(x, ry, pw, 20f), a);
			navBox("rejoin", x, ry, pw, 20f, VeloDrawerScreen::rejoin);
			top = ry - 4f;
		}
		if (!accountList) {
			return;
		}
		var others = net.veloclient.velo.devbuild.accounts.AccountSwitcher.others();
		int rows = Math.max(1, others.size());
		float ly = top - rows * 24f - 8f;
		rect(c, x, ly, pw, rows * 24f + 8f, 8f, 0xFF1C1D20, a);
		if (others.isEmpty()) {
			text(c, fit("Add more in the launcher", false, pw - 12f), x + 8f, ly + 12f, TEXT_3, a);
		}
		for (int i = 0; i < others.size(); i++) {
			String[] o = others.get(i);
			float ry = ly + 4f + i * 24f;
			if (inside(x + 4f, ry, pw - 8f, 24f)) {
				rect(c, x + 4f, ry, pw - 8f, 24f, 6f, 0x18FFFFFF, a);
			}
			if (a > 0.5f) {
				net.veloclient.velo.client.gui.PlayerHeads.draw(c, o[0], o[1], Math.round(x + 9f), Math.round(ry + 4f), 16);
			}
			text(c, fit(o[1], true, pw - 38f), x + 31f, ry + 8f, WHITE, a);
			navBox("account:" + o[0], x + 4f, ry, pw - 8f, 24f, () -> switchNow(o[0]));
		}
	}

	/** A clickable spot of the navigation, for the menu itself (hits) and for pages (navBoxes, newest on top). */
	private void navBox(String id, float x, float y, float w, float h, Runnable click) {
		navBoxes.add(0, new float[] {x, y, w, h});
		navIds.add(0, id);
		hits.add(new Hit(x, y, w, h, click));
	}

	private static boolean accountList;
	/** The world you switched accounts in, and who you were when you joined it. */
	private static Object switchedWorld;
	private static String joinedAs;

	private void switchAccount() {
		if (net.veloclient.velo.devbuild.accounts.AccountSwitcher.available()) {
			accountList = !accountList;
		}
	}

	private static void switchNow(String uuid) {
		accountList = false;
		Object world = net.veloclient.velo.client.util.ClientCompat.worldRef();
		if (world != null && world != switchedWorld) {
			switchedWorld = world;
			joinedAs = net.veloclient.velo.client.util.ClientCompat.sessionUuid();
		}
		net.veloclient.velo.devbuild.accounts.AccountSwitcher.switchNow(uuid);
	}

	/** The server or world still knows you as the account you joined with. */
	private static boolean rejoinNeeded() {
		return switchedWorld != null && switchedWorld == net.veloclient.velo.client.util.ClientCompat.worldRef()
				&& !net.veloclient.velo.client.util.ClientCompat.sessionUuid().equals(joinedAs);
	}

	private static void rejoin() {
		accountList = false;
		switchedWorld = null;
		net.veloclient.velo.client.util.ClientCompat.rejoin();
	}

	/** The Edit HUD and "enabled" button: the theme colour with its hard lower edge in Classic, a white pill in glass. */
	private void whiteButton(DrawContext c, float x, float y, float w, float h, String iconKey, String label, boolean hover, float a) {
		float r = classic() ? 6f : h / 2f;
		int accent = acc();
		int ink = classic() ? onAcc() : DARK_TEXT;
		rect(c, x, y, w, h, r, classic() ? VeloAnim.lerpArgb(accent, 0xFF000000, 0.28f) : 0xFFD3D7E0, a);
		float face = h - (classic() ? 2.5f : 1.5f);
		rect(c, x, y, w, face, classic() ? 6f : face / 2f,
				classic() ? hover ? VeloAnim.lerpArgb(accent, WHITE, 0.14f) : accent : hover ? WHITE : 0xFFF5F6F9, a);
		Text t = fit(label, true, w - 12f);
		float iw = iconKey == null ? 0f : 17f;
		float tx = x + (w - tw(t) - iw) / 2f;
		if (iconKey != null) {
			icon(c, iconKey, tx, y + (face - 12f) / 2f, 12f, ink, a);
		}
		text(c, t, tx + iw, y + (face - 8f) / 2f, ink, a);
	}

	private int toggleInk(boolean on, boolean hover) {
		return on ? DARK_TEXT : hover ? WHITE : TEXT_3;
	}

	private int tabOf(Page p) {
		if (p.kind() == Kind.FEATURES) {
			return cats.size() + 1;
		}
		return p.cat() == null ? 0 : cats.indexOf(p.cat()) + 1;
	}

	/** All + the categories + Features; the white pill glides to the active one. */
	private void showTab(int tab) {
		search.setLength(0);
		Page cur = page();
		int from = tabOf(cur);
		if (cur.kind() != Kind.MODULE && from == tab) {
			return;
		}
		fromPage = cur;
		stack.subList(1, stack.size()).clear();
		if (tab == cats.size() + 1) {
			stack.add(new Page(Kind.FEATURES, null, null));
		} else if (tab > 0) {
			stack.add(new Page(Kind.CATEGORY, cats.get(tab - 1), null));
		}
		trans = 0f;
		transDir = tab >= from ? 1 : -1;
		dropdown = null;
		setScroll(page(), 0f);
	}

	/** Module cards: icon tile, switch, name, a line about it. Searching shows the results; All shows every category. */
	private void renderGrid(DrawContext c, Page p, float x, float pw, float top, float height, float a, boolean live) {
		float s = Math.min(scroll.getOrDefault(p, 0f), scrollMax.getOrDefault(p, Float.MAX_VALUE));
		float gx = x + 16f;
		float gw = pw - 32f;
		float gap = 10f;
		// Settings > Module tiles: small / medium / large = 6 / 5 / 4 a row, fewer when the menu is narrow
		int tile = DrawerPrefs.tiles();
		int cols = Math.max(2, Math.min(new int[] {6, 5, 4}[tile], (int) ((gw + gap) / (96f + gap))));
		float cw = (gw - gap * (cols - 1)) / cols;
		float chh = new float[] {80f, 92f, 108f}[tile];
		float y = top - s;
		float y0 = y;
		List<String> titles = new ArrayList<>();
		List<List<?>> groups = new ArrayList<>();
		if (!search.isEmpty()) {
			String lower = search.toString().toLowerCase(Locale.ROOT);
			List<Object> found = new ArrayList<>();
			for (Feature f : features()) {
				if (f.name().toLowerCase(Locale.ROOT).contains(lower) || f.blurb().toLowerCase(Locale.ROOT).contains(lower)) {
					found.add(f);
				}
			}
			for (Module m : ModuleRegistry.all()) {
				if (m.displayName().toLowerCase(Locale.ROOT).contains(lower)
						|| net.veloclient.velo.client.gui.widget.ModuleTags.tag(m).toLowerCase(Locale.ROOT).contains(lower)) {
					found.add(m);
				}
			}
			titles.add(found.isEmpty() ? "Nothing found" : "Results");
			groups.add(found);
		} else if (p.kind() == Kind.FEATURES) {
			titles.add(null);
			groups.add(features());
		} else if (p.kind() == Kind.CATEGORY) {
			titles.add(null);
			groups.add(p.cat().modules());
		} else {
			List<Module> pins = QuickToggles.favorites();
			if (!pins.isEmpty()) {
				titles.add("Pinned");
				groups.add(pins);
			}
			for (Cat cat : cats) {
				titles.add(cat.name());
				groups.add(cat.modules());
			}
		}
		for (int g = 0; g < groups.size(); g++) {
			if (titles.get(g) != null) {
				Text tt = Mo(titles.get(g).toUpperCase(Locale.ROOT));
				text(c, tt, gx + 4f, y + 2f, TEXT_3, a);
				y += 18f;
			}
			List<?> items = groups.get(g);
			for (int i = 0; i < items.size(); i++) {
				float cx = gx + (i % cols) * (cw + gap);
				float cy = y + (i / cols) * (chh + gap);
				if (cy + chh > top - 10f && cy < top + height + 10f) {
					float in = 1f;
					if (ripple >= 0f) {
						int col = transDir > 0 ? i % cols : cols - 1 - i % cols;
						float delay = 0.45f * (col + Math.min(3, i / cols)) / (cols + 2);
						in = outCubic((ripple - delay) / 0.55f);
					}
					float ix = (1f - in) * cw * 0.07f;
					float iy = (1f - in) * chh * 0.07f;
					if (in <= 0.01f) {
						continue;
					}
					if (items.get(i) instanceof Module m) {
						card(c, m, cx + ix, cy + iy, cw - 2f * ix, chh - 2f * iy, top, height, a * in, live);
					} else if (items.get(i) instanceof Feature f) {
						featureCard(c, f, cx + ix, cy + iy, cw - 2f * ix, chh - 2f * iy, top, height, a * in, live);
					}
				}
			}
			y += ((items.size() + cols - 1) / cols) * (chh + gap) + 12f;
		}
		scrollBar(c, p, x + pw - 8f, s, y - y0, top, height, a, live);
	}

	private void featureCard(DrawContext c, Feature f, float x, float y, float w, float h, float top, float height, float a, boolean live) {
		boolean hover = live && inside(x, y, w, h) && mouseV >= top && mouseV < top + height;
		float ht = animTo("feat:" + f.id(), hover ? 1f : 0f, 12f);
		rect(c, x, y, w, h, 18f, VeloAnim.lerpArgb(0x12FFFFFF, classic() ? 0x1CFFFFFF : 0x1FFFFFFF, ht), a);
		stroke(c, x, y, w, h, 18f, 1f, alpha(classic() ? VeloAnim.lerpArgb(0x17FFFFFF, VeloUi.withAlpha(acc(), 0xB0), ht) : 0x17FFFFFF, a));
		spot(c, x, y, w, h, 18f, top, height, a, live);
		float box = h < 96f ? 24f : 32f;
		float in = h < 96f ? 9f : 14f;
		rect(c, x + in, y + in, box, box, box / 3f, 0x1FFFFFFF, a);
		icon(c, f.icon(), x + in + (box - 16f) / 2f, y + in + (box - 16f) / 2f, 16f, accIcon(), a);
		icon(c, "d_chev_r", x + w - 28f, y + 22f, 14f, hover ? WHITE : TEXT_3, a);
		text(c, fit(f.name(), true, w - 28f), x + 14f, y + h - 32f, WHITE, a);
		text(c, fit(f.blurb(), false, w - 28f), x + 14f, y + h - 18f, TEXT_3, a);
		hit(live, top, height, x, y, w, h, () -> openEntry(f.id()));
	}

	/** The pointer's soft light, on the hovered tile only. */
	private void spot(DrawContext c, float x, float y, float w, float h, float r, float top, float height, float a, boolean live) {
		if (live && inside(x, y, w, h) && mouseV >= top && mouseV < top + height) {
			VeloDraw.spotlight(c, x, y, w, h, cr(r), (float) mouseU, (float) mouseV, 90f, alpha(0x12FFFFFF, a), alpha(0x80FFFFFF, a));
		}
	}

	/** Panel: the features as a grid of small tiles (icon over its name). */
	private float featureTiles(DrawContext c, float x, float y, float w, float top, float height, float a, boolean live) {
		List<Feature> list = features();
		int cols = 3;
		float gap = 6f;
		float tw = (w - gap * (cols - 1)) / cols;
		float th = 48f;
		for (int i = 0; i < list.size(); i++) {
			Feature f = list.get(i);
			float tx = x + (i % cols) * (tw + gap);
			float ty = y + (i / cols) * (th + gap);
			if (ty + th < top || ty > top + height) {
				continue;
			}
			boolean hover = live && inside(tx, ty, tw, th) && mouseV >= top && mouseV < top + height;
			rect(c, tx, ty, tw, th, 12f, hover ? 0x22FFFFFF : 0x10FFFFFF, a);
			spot(c, tx, ty, tw, th, 12f, top, height, a, live);
			icon(c, f.icon(), tx + (tw - 16f) / 2f, ty + 9f, 16f, accIcon(), a);
			Text name = fit(f.name(), false, tw - 6f);
			text(c, name, tx + (tw - tw(name)) / 2f, ty + 33f, TEXT_2, a);
			hit(live, top, height, tx, ty, tw, th, () -> openEntry(f.id()));
		}
		return y + ((list.size() + cols - 1) / cols) * (th + gap);
	}

	/** A tile's name strip: clicking it turns the module on and off. */
	private static final float CARD_STRIP = 28f;
	private static final Map<String, float[]> WIPE_FROM = new java.util.HashMap<>();
	/** How far each tile's glass has spread, 0..1. */
	private static final Map<String, float[]> CARD_ON = new java.util.HashMap<>();
	private static final float GLASS_TIME = 0.33f;
	/** Screenshot runs stretch the tile animation to photograph it half way. */
	public static float testSlow = 1f;

	private static float cardIconSize(float cardHeight) {
		return cardHeight < 100f ? 22f : 28f;
	}

	/** A module tile: the upper face opens its settings, the name strip switches it - on, the strip fills with the accent. */
	private void card(DrawContext c, Module m, float x, float y, float w, float h, float top, float height, float a, boolean live) {
		if (m == morphSkip) {
			return;   // this tile is on its way to (or from) its page
		}
		boolean on = m.isEnabled();
		boolean hover = live && inside(x, y, w, h) && mouseV >= top && mouseV < top + height;
		float stripY = y + h - CARD_STRIP;
		boolean stripHover = hover && mouseV >= stripY;
		float ht = animTo("card:" + m.id(), hover && !stripHover ? 1f : 0f, 12f);
		float st = animTo("cardStrip:" + m.id(), stripHover ? 1f : 0f, 14f);
		float[] glass = CARD_ON.computeIfAbsent(m.id(), id -> new float[] {on ? 1f : 0f});
		float p = glass[0];
		boolean turning = p != (on ? 1f : 0f);
		if (turning) {
			// linear in time (the springs are shaped from it), so it runs the same at any frame rate
			p = on ? Math.min(1f, p + dt / (GLASS_TIME * testSlow)) : Math.max(0f, p - dt / (GLASS_TIME * testSlow));
			glass[0] = p;
		}
		rect(c, x, y, w, h, 9f, VeloAnim.lerpArgb(0x14FFFFFF, 0x24FFFFFF, ht), a);
		// the strip: a lighter grey foot with the card's rounded bottom
		clip(c, x, stripY, w, CARD_STRIP);
		rect(c, x, stripY - 9f, w, CARD_STRIP + 9f, 9f, VeloAnim.lerpArgb(0x10FFFFFF, 0x20FFFFFF, st), a);
		unclip(c);
		spot(c, x, y, w, h, 9f, top, height, a, live);
		// the glass: one circle growing out of the clicked point (and shrinking back into it)
		float[] from = WIPE_FROM.getOrDefault(m.id(), new float[] {0.5f, 0.5f});
		float cx = from[0] * w;
		float cy = from[1] * CARD_STRIP;
		float radius = (float) Math.hypot(Math.max(cx, w - cx), Math.max(cy, CARD_STRIP - cy)) + 1f;
		float e = p < 0.5f ? 4f * p * p * p : 1f - (float) Math.pow(-2f * p + 2f, 3) / 2f;
		radius *= e;
		if (p > 0f) {
			glassFoot(c, x, stripY, w, cx, cy, radius, a);
		}
		stroke(c, x, y, w, h, 9f, 1f, alpha(0x14FFFFFF, a));
		boolean blocked = m.blockedReason() != null;
		float is = cardIconSize(h);
		int ink = on ? WHITE : hover ? 0xFFB9BAC0 : 0xFF85868E;
		moduleIcon(c, m, x + (w - is) / 2f, y + (h - CARD_STRIP - is) / 2f, is, ink, a);
		int rest = blocked ? BLOCKED : stripHover ? WHITE : 0xFFB9BAC0;
		int lit = blocked ? BLOCKED : onAcc();   // a light accent fills the strip solid: dark words on it, never white on grey
		if (p <= 0f || p >= 1f) {
			whole(c, m.displayName(), true, x + 6f, stripY + 10f, w - 12f, true, p >= 1f ? lit : rest, a);
		} else {
			// the label changes colour exactly where the glass has arrived
			float dy = 14f - cy;
			float half = radius > Math.abs(dy) ? (float) Math.sqrt(radius * radius - dy * dy) : 0f;
			float l = x + Math.max(0f, Math.min(w, cx - half));
			float r = x + Math.max(0f, Math.min(w, cx + half));
			labelSlice(c, m, x, stripY, w, x, l, rest, a);
			labelSlice(c, m, x, stripY, w, l, r, lit, a);
			labelSlice(c, m, x, stripY, w, r, x + w, rest, a);
		}
		hit(live, top, height, x, y, w, h - CARD_STRIP, () -> {
			morphCard = new float[] {x, y, w, h};
			morphModule = m;
			go(new Page(Kind.MODULE, catOf(m), m));
		}).alt = () -> QuickToggles.toggle(m);
		hit(live, top, height, x, stripY, w, CARD_STRIP, () -> {
			WIPE_FROM.put(m.id(), new float[] {clamp01(((float) mouseU - x) / w), clamp01(((float) mouseV - stripY) / CARD_STRIP)});
			if (m instanceof ModTile t && t.lockReason() != null) {
				t.showPage();
				go(new Page(Kind.MODULE, catOf(m), m));
				return;
			}
			QuickToggles.toggle(m);
			if (m instanceof ModTile t && t.failed()) {
				t.showPage();
				go(new Page(Kind.MODULE, catOf(m), m));
			}
		}).alt = () -> QuickToggles.toggle(m);
		if (m.isNew()) {
			Text badge = B("NEW");
			float bw = tw(badge) + 10f;
			rect(c, x + w - bw - 7f, y + 7f, bw, 13f, 4f, acc(), a);
			text(c, badge, x + w - bw - 2f, y + 10f, onAcc(), a);
		}
		if (m instanceof ModTile t) {
			modBadge(c, t, x + w - 7f, y + 7f, a);
		}
		boolean pinned = QuickToggles.isFavorite(m.id());
		if (pinned || hover) {
			boolean ph = live && inside(x + 3f, y + 3f, 19f, 19f);
			icon(c, pinned ? "d_pin_on" : "d_pin", x + 7f, y + 7f, 11f, ph ? WHITE : pinned ? TEXT_2 : TEXT_3, a);
			hit(live, top, height, x + 3f, y + 3f, 19f, 19f, () -> QuickToggles.setFavorite(m.id(), !pinned));
		}
	}

	private void labelSlice(DrawContext c, Module m, float x, float stripY, float w, float left, float right, int color, float a) {
		if (right - left < 0.5f) {
			return;
		}
		clip(c, left, stripY, right - left, CARD_STRIP);
		whole(c, m.displayName(), true, x + 6f, stripY + 10f, w - 12f, true, color, a);
		unclip(c);
	}

	/**
	 * The switched-on foot of a tile: flat theme colour, as far as the circle
	 * round ({@code cx}, {@code cy}) has reached. Painted in real pixels with its coverage, so the circle's edge and the
	 * card's round corners are smooth.
	 */
	private void glassFoot(DrawContext c, float x, float y, float w, float cx, float cy, float radius, float a) {
		float scale = Math.max(1f, devScale());
		int rows = Math.round(CARD_STRIP * scale);
		float width = w * scale;
		float corner = 9f * scale;
		float px = cx * scale;
		float py = cy * scale;
		float r = radius * scale;
		int accent = acc();
		int fill = alpha(VeloUi.withAlpha(accent, 0xF2), a);
		ModuleScenes.push(c);
		c.getMatrices().translate(x, y);
		ModuleScenes.scale(c, 1f / scale, 1f / scale);
		float[] lo = new float[4];
		float[] hi = new float[4];
		for (int row = 0; row < rows; row++) {
			float min = Float.MAX_VALUE;
			float max = -Float.MAX_VALUE;
			float inMin = -Float.MAX_VALUE;
			float inMax = Float.MAX_VALUE;
			for (int i = 0; i < 4; i++) {
				float at = row + (i + 0.5f) / 4f;
				float dy = at - py;
				float into = at - (rows - corner);
				float inset = into > 0f ? corner - (float) Math.sqrt(Math.max(0f, corner * corner - into * into)) : 0f;
				float half = r * r > dy * dy ? (float) Math.sqrt(r * r - dy * dy) : 0f;
				lo[i] = Math.max(inset, px - half);
				hi[i] = Math.min(width - inset, px + half);
				if (half <= 0f || hi[i] <= lo[i]) {
					lo[i] = hi[i] = 0f;
					inMax = -Float.MAX_VALUE;
					continue;
				}
				min = Math.min(min, lo[i]);
				max = Math.max(max, hi[i]);
				inMin = Math.max(inMin, lo[i]);
				inMax = Math.min(inMax, hi[i]);
			}
			if (max <= min) {
				continue;
			}
			int from = (int) Math.floor(min);
			int to = (int) Math.ceil(max);
			int solidFrom = inMax > inMin ? (int) Math.ceil(inMin) : to;
			int solidTo = inMax > inMin ? Math.max(solidFrom, (int) Math.floor(inMax)) : to;
			if (solidTo > solidFrom) {
				c.fill(solidFrom, row, solidTo, row + 1, fill);
			}
			for (int at = from; at < to; at++) {
				if (at >= solidFrom && at < solidTo) {
					at = solidTo - 1;
					continue;
				}
				float cover = 0f;
				for (int i = 0; i < 4; i++) {
					cover += Math.max(0f, Math.min(at + 1f, hi[i]) - Math.max(at, lo[i]));
				}
				int ink = alpha(fill, cover / 4f);
				if (ink >>> 24 != 0) {
					c.fill(at, row, at + 1, row + 1, ink);
				}
			}
		}
		ModuleScenes.pop(c);
	}

	// ---- header: profile dropdown

	private float renderProfileButton(DrawContext c, float right, float y, float a) {
		String name = activeProfile();
		Text t = fit(name == null ? "Default" : name, true, 80f);
		float w = tw(t) + 44f;
		float x = right - w;
		boolean hover = inside(x, y, w, 22f);
		rect(c, x, y, w, 22f, 6f, profileMenu || hover ? raised() : surface(), a);
		icon(c, "d_user", x + 8f, y + 5f, 12f, TEXT_2, a);
		text(c, t, x + 23f, y + 7f, WHITE, a);
		float rot = animTo("profChevron", profileMenu ? 1f : 0f, 10f);
		icon(c, rot > 0.5f ? "d_chev_u" : "d_chev_d", x + w - 17f, y + 5f, 11f, TEXT_2, a);
		hits.add(new Hit(x, y, w, 22f, () -> {
			profileMenu = !profileMenu;
			moreMenu = false;
			dropdown = null;
		}));
		profileAnchor = new float[] {x + w, y + 26f};
		return x;
	}

	private float[] profileAnchor = {0, 0};

	private void renderProfileMenu(DrawContext c, float a) {
		List<String> names = new ArrayList<>(VeloProfileManager.listProfileNames());
		String active = activeProfile();
		float w = 190f;
		float rowH = 24f;
		float h = 22f + names.size() * rowH + 12f + 2 * 22f + 8f;
		float x = profileAnchor[0] - w;
		float y = profileAnchor[1];
		float t = animTo("profMenu", 1f, 12f);
		float ma = a * t;
		VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(w), Math.round(h), 12, 3, 3, alpha(0x70000000, ma));
		rect(c, x, y, w, h, 12f, 0xFF202024, ma);
		stroke(c, x, y, w, h, 12f, 1f, alpha(0x26FFFFFF, ma));
		overlayHits.add(new Hit(x, y, w, h, () -> {
		}));
		text(c, Mo("PROFILES"), x + 10f, y + 9f, TEXT_3, ma);
		float ry = y + 22f;
		for (String n : names) {
			boolean on = n.equals(active);
			boolean hover = inside(x + 4f, ry, w - 8f, rowH);
			if (hover) {
				rect(c, x + 4f, ry, w - 8f, rowH, 8f, HOVER, ma);
			}
			text(c, fit(n, true, w - 40f), x + 12f, ry + 8f, WHITE, ma);
			if (on) {
				icon(c, "d_check", x + w - 24f, ry + 6f, 12f, WHITE, ma);
			}
			String target = n;
			overlayHits.add(new Hit(x + 4f, ry, w - 8f, rowH, () -> switchProfile(target)));
			ry += rowH;
		}
		ry += 4f;
		c.fill(Math.round(x + 8f), Math.round(ry), Math.round(x + w - 8f), Math.round(ry) + 1, alpha(0x1AFFFFFF, ma));
		ry += 6f;
		String[][] actions = {{"d_plus", "New profile"}, {"d_sliders", "Manage profiles"}};
		for (String[] act : actions) {
			boolean hover = inside(x + 4f, ry, w - 8f, 22f);
			if (hover) {
				rect(c, x + 4f, ry, w - 8f, 22f, 8f, HOVER, ma);
			}
			icon(c, act[0], x + 12f, ry + 5f, 12f, TEXT_2, ma);
			text(c, R(act[1]), x + 30f, ry + 7f, WHITE, ma);
			overlayHits.add(new Hit(x + 4f, ry, w - 8f, 22f, () -> {
				profileMenu = false;
				this.client.setScreen(new net.veloclient.velo.client.gui.ProfileScreen(this));
			}));
			ry += 22f;
		}
	}

	private void switchProfile(String name) {
		profileMenu = false;
		profileAt = 0;
		if (name.equals(activeProfile())) {
			return;
		}
		VeloProfileStore.saveActive();
		VeloProfileManager.loadByName(name).ifPresent(profile -> {
			VeloProfileStore.applyToLive(profile);
			VeloProfileManager.setActiveName(name);
		});
	}

	// ---- pages

	private void renderPage(DrawContext c, Page p, float x, float pw, float top, float height, float a, boolean live) {
		float s = Math.min(scroll.getOrDefault(p, 0f), scrollMax.getOrDefault(p, Float.MAX_VALUE));
		float y = top + 4f - s;
		float content = switch (p.kind()) {
			case HOME -> renderHome(c, x + PAD, y, pw - 2 * PAD, top, height, a, live);
			case CATEGORY -> renderCategory(c, p, x + PAD, y, pw - 2 * PAD, top, height, a, live);
			case MODULE -> renderModule(c, p, x + PAD, y, pw - 2 * PAD, top, height, a, live);
			case FEATURES -> {
				float y0 = y;
				float yy = backButton(c, "Home", x + PAD, y, top, height, a, live);
				text(c, B("Features"), x + PAD + 4f, yy, WHITE, a);
				yy = featureTiles(c, x + PAD, yy + 20f, pw - 2 * PAD, top, height, a, live);
				yield yy - y0;
			}
		};
		scrollBar(c, p, x + pw - 6f, s, content, top, height, a, live);
	}

	private void scrollBar(DrawContext c, Page p, float x, float s, float content, float top, float height, float a, boolean live) {
		float max = Math.max(0f, content - height + 12f);
		scrollMax.put(p, max);
		if (s > max) {
			setScroll(p, max);
		}
		if (max > 0f && live) {
			float bar = Math.max(24f, height * height / (content + 12f));
			float by = top + (height - bar) * (Math.min(s, max) / max);
			boolean active = draggingBar != null && draggingBar.page() == p;
			boolean over = active || mouseU >= x - 6f && mouseU < x + 8f && mouseV >= top && mouseV < top + height;
			float bw = over ? 4f : 2.5f;
			rect(c, x + 2.5f - bw, by, bw, bar, bw / 2f, over ? 0x80FFFFFF : 0x40FFFFFF, a);
			scrollbars.add(new Bar(p, x - 6f, top, 14f, height, bar, max));
		}
	}

	/** Adds a hit only for live pages and only when it's inside the visible content area. */
	private Hit hit(boolean live, float top, float height, float x, float y, float w, float h, Runnable click) {
		// only the visible part is clickable: a card scrolled under the header mustn't catch clicks meant for the header
		float y0 = Math.max(y, top);
		float y1 = Math.min(y + h, top + height);
		Hit hit = new Hit(x, y0, w, Math.max(0f, y1 - y0), click);
		if (live && y1 > y0) {
			hits.add(hit);
		}
		return hit;
	}

	private float renderHome(DrawContext c, float x, float y, float w, float top, float height, float a, boolean live) {
		float y0 = y;
		// search (always focused)
		renderSearch(c, x, y, w, 26f, a, live, top, height);
		if (live) {
			tourAnchor.put("search", new float[] {x, y, w, 26f});
		}
		String q = search.toString();
		y += 34f;
		if (!q.isEmpty()) {
			String lower = q.toLowerCase(Locale.ROOT);
			List<Module> found = new ArrayList<>();
			for (Module m : ModuleRegistry.all()) {
				if (m.displayName().toLowerCase(Locale.ROOT).contains(lower)
						|| net.veloclient.velo.client.gui.widget.ModuleTags.tag(m).toLowerCase(Locale.ROOT).contains(lower)) {
					found.add(m);
				}
			}
			text(c, R(found.isEmpty() ? "Nothing found" : "Results"), x + 4f, y, TEXT_3, a);
			y += 14f;
			for (Module m : found) {
				y = moduleRow(c, m, x, y, w, top, height, a, live, false);
			}
			return y - y0;
		}
		// pinned
		float modulesTop = y - 3f;
		List<Module> pins = QuickToggles.favorites();
		// the header folds the pinned list away without unpinning anything (VELO-184)
		boolean headHover = live && inside(x, y - 4f, w, 18f) && mouseV >= top && mouseV < top + height;
		text(c, R("Pinned"), x + 4f, y, headHover ? TEXT_2 : TEXT_3, a);
		icon(c, pinsFolded ? "d_chev_d" : "d_chev_u", x + w - 18f, y - 1f, 11f, headHover ? TEXT_2 : TEXT_3, a);
		hit(live, top, height, x, y - 4f, w, 18f, () -> pinsFolded = !pinsFolded);
		y += 14f;
		if (!pinsFolded) {
			if (pins.isEmpty()) {
				text(c, fit("Pin modules from any category.", false, w - 8f), x + 4f, y + 4f, TEXT_3, a);
				y += 22f;
			}
			for (Module m : pins) {
				y = moduleRow(c, m, x, y, w, top, height, a, live, true);
			}
		}
		y += 6f;
		c.fill(Math.round(x + 4f), Math.round(y), Math.round(x + w - 4f), Math.round(y) + 1, alpha(0x1AFFFFFF, a));
		y += 8f;
		for (Cat cat : cats) {
			boolean hover = live && inside(x, y, w, ROW) && mouseV >= top && mouseV < top + height;
			if (hover) {
				rect(c, x, y, w, ROW, 9f, HOVER, a);
			}
			icon(c, cat.icon(), x + 8f, y + 6f, 14f, accIcon(), a);
			text(c, R(cat.name()), x + 30f, y + 9f, WHITE, a);
			icon(c, "d_chev_r", x + w - 20f, y + 7f, 12f, TEXT_3, a);
			Cat target = cat;
			hit(live, top, height, x, y, w, ROW, () -> go(new Page(Kind.CATEGORY, target, null)));
			y += ROW;
		}
		if (live) {
			tourAnchor.put("modules", new float[] {x, modulesTop, w, y - modulesTop + 2f});
		}
		y += 10f;
		float featuresTop = y - 3f;
		text(c, R("Features"), x + 4f, y, TEXT_3, a);
		y += 14f;
		y = featureTiles(c, x, y, w, top, height, a, live);
		if (live) {
			tourAnchor.put("features", new float[] {x, featuresTop, w, y - featuresTop + 2f});
		}
		return y - y0;
	}

	private float renderCategory(DrawContext c, Page p, float x, float y, float w, float top, float height, float a, boolean live) {
		float y0 = y;
		y = backButton(c, "Home", x, y, top, height, a, live);
		text(c, B(p.cat().name()), x + 4f, y, WHITE, a);
		y += 20f;
		for (Module m : p.cat().modules()) {
			y = moduleRow(c, m, x, y, w, top, height, a, live, false);
		}
		return y - y0;
	}

	private float backButton(DrawContext c, String label, float x, float y, float top, float height, float a, boolean live) {
		Text t = R(label);
		float bw = tw(t) + 24f;
		boolean hover = live && inside(x, y, bw, 20f);
		if (hover) {
			rect(c, x, y, bw, 20f, 10f, HOVER, a);
		}
		icon(c, "d_chev_l", x + 4f, y + 4f, 12f, TEXT_2, a);
		text(c, t, x + 18f, y + 6f, TEXT_2, a);
		hit(live, top, height, x, y, bw, 20f, this::back);
		return y + 26f;
	}

	/** A module row: (grip for HUD modules) icon, name, pin, switch. Clicking the name opens its settings. */
	private float moduleRow(DrawContext c, Module m, float x, float y, float w, float top, float height, float a, boolean live, boolean pinnedList) {
		boolean visible = y + ROW > top && y < top + height;
		if (!visible) {
			return y + ROW;
		}
		boolean hover = live && inside(x, y, w, ROW) && mouseV >= top && mouseV < top + height;
		if (hover) {
			rect(c, x, y, w, ROW, 9f, HOVER, a);
		}
		float ix = x + 6f;
		if (m instanceof HudModule && !pinnedList) {
			icon(c, "d_grip", x + 1f, y + 7f, 12f, hover ? TEXT_2 : TEXT_3, a);
			Hit grip = hit(live, top, height, x, y, 14f, ROW, null);
			grip.grip = m;
			ix = x + 15f;
		}
		moduleIcon(c, m, ix, y + 6f, 14f, m.isEnabled() ? accIcon() : TEXT_2, a);
		float nameX = ix + 22f;
		float right = x + w - 6f;
		float sx = right - 30f;
		float px = sx - 24f;
		text(c, fit(m.displayName(), false, px - nameX - 4f), nameX, y + 9f, WHITE, a);
		boolean pinned = QuickToggles.isFavorite(m.id());
		boolean pinHover = live && inside(px, y + 4f, 20f, 18f);
		if (pinned || hover) {
			icon(c, pinned ? "d_pin_on" : "d_pin", px + 3f, y + 6f, 13f, pinned ? (pinHover ? TEXT_2 : WHITE) : pinHover ? WHITE : TEXT_3, a);
		}
		toggle(c, "row:" + m.id(), sx - 4f, y + 5f, m.isEnabled(), a);
		hit(live, top, height, x + 14f, y, px - x - 14f, ROW, () -> go(new Page(Kind.MODULE, catOf(m), m)));
		hit(live, top, height, px, y, 22f, ROW, () -> QuickToggles.setFavorite(m.id(), !pinned));
		hit(live, top, height, sx - 2f, y, 30f, ROW, () -> QuickToggles.toggle(m));
		return y + ROW;
	}

	// ---- module page

	private float renderModule(DrawContext c, Page p, float x, float y, float w, float top, float height, float a, boolean live) {
		Module m = p.module();
		float y0 = y;
		boolean modOn = m.isEnabled();
		if (modulePane) {
			title(c, "Enabled", x + 2f, y + 9f, a);
			toggle(c, "mod:" + m.id(), x + w - 34f, y + 2f, modOn, a);
			hit(live, top, height, x, y, w, 20f, () -> QuickToggles.toggle(m));
			y += 28f;
		} else {
		y = backButton(c, p.cat() == null ? "Home" : p.cat().name(), x, y, top, height, a, live);
		// header: icon tile, name, description (wrapped), big switch
		rect(c, x, y, 34f, 34f, 11f, badge(modOn), a);
		moduleIcon(c, m, x + 8f, y + 8f, 18f, badgeIcon(modOn), a);
		text(c, fit(m.displayName(), true, w - 50f), x + 44f, y + 4f, WHITE, a);
		List<Text> desc = wrap(m.description(), w - 50f, 5);   // the whole description (VELO-187: it was cut after two lines)
		for (int i = 0; i < desc.size(); i++) {
			text(c, desc.get(i), x + 44f, y + 18f + i * 13f, TEXT_3, a);   // 13 px apart: at 11 the lines almost touched
		}
		y += Math.max(44f, 24f + desc.size() * 13f) + 4f;
		rect(c, x, y, w, 26f, 7f, surface(), a);
		text(c, B("Enabled"), x + 10f, y + 9f, WHITE, a);
		if (m instanceof ModTile t && t.lockReason() != null) {
			modBadge(c, t, x + w - 8f, y + 6.5f, a);
		} else {
			toggle(c, "mod:" + m.id(), x + w - 42f, y + 5.5f, modOn, a);
			hit(live, top, height, x, y, w, 26f, () -> QuickToggles.toggle(m));
		}
		y += 34f;
		}
		String blocked = m.blockedReason();
		if (blocked != null) {
			List<Text> lines = wrap(blocked, w - 8f, 3);
			for (int i = 0; i < lines.size(); i++) {
				text(c, lines.get(i), x + 4f, y + i * 13f, BLOCKED, a);
			}
			y += lines.size() * 13f + 8f;
		}

		if (m instanceof net.veloclient.velo.client.gui.window.ModuleDashboard dash) {
			y = renderStats(c, m, dash, x, y, w, a);
		}
		List<ConfigField> fields = m instanceof Configurable cfg ? cfg.configFields() : List.of();
		if (fields.isEmpty()) {
			text(c, R("No settings - just switch it on or off."), x + 4f, y + 4f, TEXT_3, a);
			y += 22f;
		}
		// one glass card per header group
		List<List<ConfigField>> groups = new ArrayList<>();
		List<String> titles = new ArrayList<>();
		for (ConfigField f : fields) {
			if (f instanceof ConfigField.HeaderField hf || groups.isEmpty()) {
				groups.add(new ArrayList<>());
				titles.add(f instanceof ConfigField.HeaderField hf2 ? hf2.label() : "Settings");
				if (f instanceof ConfigField.HeaderField) {
					continue;
				}
			}
			groups.get(groups.size() - 1).add(f);
		}
		for (int g = 0; g < groups.size(); g++) {
			if (groups.get(g).isEmpty()) {
				continue;
			}
			if (modulePane) {
				if (!titles.get(g).equals("Settings")) {
					text(c, B(titles.get(g)), x + 2f, y + 5f, TEXT_3, a);
					y += 19f;
				}
				for (ConfigField f : groups.get(g)) {
					renderField(c, m, f, x, y, w, top, height, a, live);
					y += fieldHeight(f, w) + 4f;
				}
				y += 4f;
				continue;
			}
			float cardTop = y;
			float inner = w - 20f;
			// measure first
			float ch = 22f;
			for (ConfigField f : groups.get(g)) {
				ch += fieldHeight(f, inner) + 6f;
			}
			ch += 4f;
			rect(c, x, cardTop, w, ch, 12f, CARD, a);
			stroke(c, x, cardTop, w, ch, 12f, 1f, alpha(0x0FFFFFFF, a));
			text(c, Mo(titles.get(g).toUpperCase(Locale.ROOT)), x + 10f, cardTop + 9f, TEXT_3, a);
			float fy = cardTop + 22f;
			boolean first = true;
			for (ConfigField f : groups.get(g)) {
				if (!first) {
					c.fill(Math.round(x + 10f), Math.round(fy - 3.5f), Math.round(x + w - 10f), Math.round(fy - 3.5f) + 1, alpha(0x0DFFFFFF, a));
				}
				first = false;
				renderField(c, m, f, x + 10f, fy, inner, top, height, a, live);
				fy += fieldHeight(f, inner) + 6f;
			}
			y = cardTop + ch + 8f;
		}
		if (m instanceof net.veloclient.velo.client.gui.window.ModuleShortcut shortcut) {
			y = wideButton(c, "d_external", shortcut.shortcutLabel(), x, y, w, top, height, a, live, () -> shortcut.openShortcut(this));
		}
		if (m instanceof HudModule && !m.id().equals("hud-style")) {
			Module style = ModuleRegistry.get("hud-style").orElse(null);
			if (style != null) {
				y = wideButton(c, "d_sliders", "HUD style", x, y, w, top, height, a, live,
						() -> go(new Page(Kind.MODULE, catOf(style), style)));
			}
		}
		if (m instanceof HudModule hud && !modulePane) {
			y = wideButton(c, "d_reset", "Reset position", x, y, w, top, height, a, live, () -> {
				hud.position().resetToDefault();
				VeloProfileStore.saveActive();
			});
		}
		if (m instanceof net.veloclient.velo.client.gui.window.ModuleDashboard dash) {
			String tip = dash.dashboardTip();
			if (tip != null && !tip.isBlank()) {
				List<Text> lines = wrap(tip, w - 8f, 3);
				for (Text line : lines) {
					text(c, line, x + 4f, y + 2f, TEXT_3, a);
					y += 11f;
				}
				y += 6f;
			}
		}
		return y - y0;
	}

	// live numbers of dashboard modules (read a few times a second, like the big dashboard did)
	private List<net.veloclient.velo.client.gui.window.ModuleDashboard.Stat> stats = List.of();
	private Module statsOf;
	private long statsAt;

	private static List<ConfigField> fields(Module m) {
		return m instanceof Configurable cfg ? cfg.configFields() : List.of();
	}

	private float renderStats(DrawContext c, Module m, net.veloclient.velo.client.gui.window.ModuleDashboard dash, float x, float y, float w, float a) {
		long now = System.currentTimeMillis();
		if (statsOf != m || now - statsAt > 300) {
			try {
				stats = dash.dashboardStats();
			} catch (RuntimeException e) {
				stats = List.of();
			}
			statsOf = m;
			statsAt = now;
		}
		if (stats != null && fields(m).stream().anyMatch(f -> f instanceof ConfigField.ChoiceField cf && cf.label().equalsIgnoreCase("Preset"))) {
			// the Preset setting is right below - no second "Preset" tile
			stats = stats.stream().filter(st -> !st.label().equalsIgnoreCase("Preset")).toList();
		}
		if (stats == null || stats.isEmpty()) {
			return y;
		}
		int cols = w >= 420f ? 4 : 2;
		float gap = 6f;
		float sw = (w - gap * (cols - 1)) / cols;
		float sh = 34f;
		for (int i = 0; i < stats.size(); i++) {
			var st = stats.get(i);
			float sx = x + (i % cols) * (sw + gap);
			float sy = y + (i / cols) * (sh + gap);
			rect(c, sx, sy, sw, sh, 10f, CARD, a);
			stroke(c, sx, sy, sw, sh, 10f, 1f, alpha(0x0FFFFFFF, a));
			text(c, fit(st.label().toUpperCase(Locale.ROOT), false, sw - 16f), sx + 8f, sy + 6f, TEXT_3, a);
			Text v = fit(st.value(), true, sw - 16f);
			int col = (st.color() & 0xFF000000) == 0 ? st.color() | 0xFF000000 : st.color();
			text(c, v, sx + 8f, sy + 19f, col, a);
			if (st.note() != null && !st.note().isEmpty() && tw(v) + 14f < sw - 16f) {
				text(c, fit(st.note(), false, sw - 24f - tw(v)), sx + 14f + tw(v), sy + 19f, TEXT_3, a);
			}
			if (st.meter() >= 0f) {
				rect(c, sx + 8f, sy + sh - 5f, sw - 16f, 2f, 1f, 0x1FFFFFFF, a);
				rect(c, sx + 8f, sy + sh - 5f, (sw - 16f) * clamp01(st.meter()), 2f, 1f, col, a);
			}
		}
		return y + ((stats.size() + cols - 1) / cols) * (sh + gap) + 6f;
	}

	private float wideButton(DrawContext c, String iconKey, String label, float x, float y, float w, float top, float height, float a, boolean live,
			Runnable action) {
		boolean hover = live && inside(x, y, w, 26f);
		rect(c, x, y, w, 26f, modulePane ? 8f : 13f, hover ? 0x22FFFFFF : 0x12FFFFFF, a);
		Text t = fit(label, false, w - 34f);
		float tx = x + (w - tw(t) - 18f) / 2f;
		icon(c, iconKey, tx, y + 7f, 12f, TEXT_2, a);
		text(c, t, tx + 18f, y + 9f, WHITE, a);
		hit(live, top, height, x, y, w, 26f, action);
		return y + 32f;
	}

	private boolean segmented(ConfigField.ChoiceField f, float w) {
		if (f.options().size() > 4 || f.options().isEmpty()) {
			return false;
		}
		float each = w / f.options().size();
		for (String o : f.options()) {
			if (tw(R(o)) > each - 10f) {
				return false;
			}
		}
		return true;
	}

	// ------------------------------------------------ glass module page: one row card per setting

	private static final float SETTING_ROW = 30f;
	private static final float SETTING_ROW_TALL = 48f;
	private static final int[] ROW_SWATCHES = {0xFFFFFFFF, 0xFFE5373E, 0xFFFFD60A, 0xFF32D74B, 0xFF64D2FF, 0xFF141416};

	/** Segment width of a choice that fits beside its label, or 0. */
	private float inlineSegment(ConfigField.ChoiceField f, float w) {
		if (f.options().size() > 4 || f.options().isEmpty()) {
			return 0f;
		}
		float each = 0f;
		for (String o : f.options()) {
			each = Math.max(each, tw(B(o)) + 14f);
		}
		return each * f.options().size() + 4f + tw(B(f.label())) + 30f <= w ? each : 0f;
	}

	private float rowHeight(ConfigField f, float w) {
		return f instanceof ConfigField.ChoiceField choice && inlineSegment(choice, w) == 0f && segmented(choice, w - 20f) ? SETTING_ROW_TALL : SETTING_ROW;
	}

	private void renderRow(DrawContext c, Module m, ConfigField f, float x, float y, float w, float top, float height, float a, boolean live) {
		float h = rowHeight(f, w);
		if (y + h < top || y > top + height) {
			return;
		}
		boolean clickable = f instanceof ConfigField.ToggleField || f instanceof ConfigField.PickField || f instanceof ConfigField.ActionButtonField;
		boolean over = clickable && live && inside(x, y, w, h);
		rect(c, x, y, w, h, 8f, over ? 0x1CFFFFFF : 0x10FFFFFF, a);
		stroke(c, x, y, w, h, 8f, 1f, alpha(0x12FFFFFF, a));
		float right = x + w - 10f;
		if (f instanceof ConfigField.ToggleField t) {
			boolean on = t.get().getAsBoolean();
			text(c, fit(f.label(), true, w - 64f), x + 10f, y + 11f, WHITE, a);
			toggle(c, "f:" + m.id() + ":" + f.label(), right - 34f, y + 7.5f, on, a);
			hit(live, top, height, x, y, w, h, () -> {
				t.set().accept(!on);
				VeloProfileStore.saveActive();
			});
		} else if (f instanceof ConfigField.SliderField s) {
			double v = s.get().getAsDouble();
			double frac = s.max() > s.min() ? Math.max(0, Math.min(1, (v - s.min()) / (s.max() - s.min()))) : 0;
			Text val = B(s.format() != null ? s.format().apply(v) : String.format(Locale.ROOT, "%.1f", v));
			Text most = B(s.format() != null ? s.format().apply(s.max()) : String.format(Locale.ROOT, "%.1f", s.max()));
			// room for the longest value ("Unlimited"), so it never runs into the track
			float room = Math.max(40f, Math.max(tw(val), tw(most)) + 10f);
			float kw = Math.min(110f, w * 0.38f);
			float kx0 = right - room - kw;
			float ty = y + h / 2f - 1.5f;
			text(c, fit(f.label(), true, kx0 - x - 18f), x + 10f, y + 11f, WHITE, a);
			text(c, val, right - tw(val), y + 11f, WHITE, a);
			rect(c, kx0, ty, kw, 3f, 1.5f, 0x30FFFFFF, a);
			rect(c, kx0, ty, (float) Math.max(3f, kw * frac), 3f, 1.5f, 0xFFF5F6F9, a);
			boolean held = sliding != null && sliderTrack.containsKey(sliding) && sliderTrack.get(sliding)[0] == kx0 && sliderTrack.get(sliding)[2] == ty;
			boolean hover = live && inside(kx0 - 6f, y, kw + 12f, h);
			float kr = animTo("knob:" + f.label() + m.id(), held ? 5f : hover ? 4f : 0f, 16f);
			if (kr > 0.3f) {
				VeloDraw.fillCircle(c, kx0 + (float) (kw * frac), ty + 1.5f, kr, alpha(WHITE, a));
			}
			Hit hit = hit(live, top, height, kx0 - 6f, y, kw + 12f, h, null);
			hit.slide = t -> s.set().accept(s.min() + Math.max(0, Math.min(1, t)) * (s.max() - s.min()));
			sliderTrack.put(hit, new float[] {kx0, kw, ty});
		} else if (f instanceof ConfigField.ChoiceField choice) {
			String cur = choice.get().get();
			float each = inlineSegment(choice, w);
			boolean tall = h == SETTING_ROW_TALL;
			if (each > 0f || tall) {
				int n = choice.options().size();
				float bx = tall ? x + 8f : right + 2f - each * n - 4f;
				float by = tall ? y + 22f : y + 5f;
				if (tall) {
					each = (w - 20f) / n;
				}
				text(c, fit(f.label(), true, w - 20f), x + 10f, tall ? y + 8f : y + 11f, WHITE, a);
				rect(c, bx, by, each * n + 4f, 20f, 7f, 0x40000000, a);
				int idx = Math.max(0, choice.options().indexOf(cur));
				float pos = animTo("seg:" + m.id() + ":" + f.label(), idx, 12f);
				rect(c, bx + 2f + pos * each, by + 2f, each, 16f, 5.5f, 0xFFF5F6F9, a);
				for (int i = 0; i < n; i++) {
					String o = choice.options().get(i);
					Text ot = B(o);
					text(c, ot, bx + 2f + i * each + (each - tw(ot)) / 2f, by + 6f, i == idx ? DARK_TEXT : TEXT_2, a);
					hit(live, top, height, bx + 2f + i * each, by, each, 20f, () -> {
						choice.set().accept(o);
						VeloProfileStore.saveActive();
					});
				}
			} else {
				Text vt = fit(cur, true, w * 0.4f);
				float bw = tw(vt) + 26f;
				float bx = right + 2f - bw;
				text(c, fit(f.label(), true, bx - x - 18f), x + 10f, y + 11f, WHITE, a);
				boolean hover = live && inside(bx, y + 5f, bw, 20f);
				rect(c, bx, y + 5f, bw, 20f, 7f, same(dropdown, choice) || hover ? 0x60000000 : 0x40000000, a);
				text(c, vt, bx + 9f, y + 11f, WHITE, a);
				icon(c, "d_chev_d", bx + bw - 15f, y + 10f, 10f, TEXT_2, a);
				hit(live, top, height, bx, y + 5f, bw, 20f, () -> {
					dropdown = same(dropdown, choice) ? null : choice;
					dropdownAt = new float[] {bx + bw, y + 27f};
					profileMenu = false;
				});
			}
		} else if (f instanceof ConfigField.ColorField col) {
			int argb = col.get().getAsInt();
			float step = 19f;
			float sx = right - (ROW_SWATCHES.length + 1) * step + 5f;
			float sy = y + 8f;
			text(c, fit(f.label(), true, sx - x - 18f), x + 10f, y + 11f, WHITE, a);
			boolean preset = false;
			for (int i = 0; i <= ROW_SWATCHES.length; i++) {
				boolean custom = i == ROW_SWATCHES.length;
				float cx = sx + i * step;
				int sw = custom ? argb | 0xFF000000 : ROW_SWATCHES[i];
				boolean sel = custom ? !preset : (sw & 0xFFFFFF) == (argb & 0xFFFFFF);
				preset |= sel;
				boolean hover = live && inside(cx - 2f, sy - 2f, 18f, 18f);
				if (sel || hover) {
					stroke(c, cx - 2f, sy - 2f, 18f, 18f, 6f, 1.2f, alpha(sel ? WHITE : 0x66FFFFFF, a));
				}
				rect(c, cx, sy, 14f, 14f, 4f, custom && !sel ? 0x26FFFFFF : sw, a);
				if (custom && !sel) {
					icon(c, "d_plus", cx + 2f, sy + 2f, 10f, TEXT_2, a);
				}
				hit(live, top, height, cx - 2f, sy - 2f, 18f, 18f, custom
						? () -> this.client.setScreen(new net.veloclient.velo.client.gui.VeloColorPickerScreen(
								this, col.label(), col.get().getAsInt(), col.includeAlpha(), v -> {
									col.set().accept(v);
									VeloProfileStore.saveActive();
								}))
						: () -> {
							col.set().accept((argb & 0xFF000000) | (sw & 0xFFFFFF));
							VeloProfileStore.saveActive();
						});
			}
		} else if (f instanceof ConfigField.TextField tf) {
			float fw = w * 0.52f;
			float bx = right + 2f - fw;
			text(c, fit(f.label(), true, bx - x - 18f), x + 10f, y + 11f, WHITE, a);
			boolean on = same(editing, tf);
			if (live && inside(bx, y + 5f, fw, 20f)) {
				net.veloclient.velo.client.util.IBeamCursor.ibeam(c);
			}
			rect(c, bx, y + 5f, fw, 20f, 7f, on ? 0x26FFFFFF : 0x40000000, a);
			if (on) {
				stroke(c, bx, y + 5f, fw, 20f, 7f, 1f, alpha(0x80FFFFFF, a));
			}
			textField(c, tf, on, bx, y + 5f, fw, 20f, 8f, live, top, height, a);
		} else if (f instanceof ConfigField.ActionButtonField act) {
			Text t = fit(act.label(), true, w - 20f);
			text(c, t, x + (w - tw(t)) / 2f, y + 11f, WHITE, a);
			hit(live, top, height, x, y, w, h, () -> act.action().run());
		} else {
			// keybinds and picks: the plain line, inset into the card
			modulePane = false;
			renderField(c, m, f, x + 10f, y + 5f, w - 20f, top, height, a, live);
			modulePane = true;
		}
	}

	private float fieldHeight(ConfigField f, float w) {
		if (modulePane) {
			return rowHeight(f, w);
		}
		if (f instanceof ConfigField.SliderField) {
			return 30f;
		}
		if (f instanceof ConfigField.ChoiceField choice) {
			return segmented(choice, w) ? 36f : 20f;
		}
		if (f instanceof ConfigField.TextField) {
			return 36f;
		}
		if (f instanceof ConfigField.ActionButtonField) {
			return 24f;
		}
		if (f instanceof ConfigField.ColorField) {
			return 36f;
		}
		return 20f;
	}

	private void renderField(DrawContext c, Module m, ConfigField f, float x, float y, float w, float top, float height, float a, boolean live) {
		if (y + fieldHeight(f, w) < top || y > top + height) {
			return;
		}
		if (modulePane) {
			renderRow(c, m, f, x, y, w, top, height, a, live);
			return;
		}
		Text label = fit(f.label(), !classic(), w * 0.6f);
		if (f instanceof ConfigField.PickField pick) {
			int place = pick.place().getAsInt();
			int kind = net.veloclient.velo.client.gui.VeloBadge.kindOfId(pick.id());
			if (kind >= 0) {
				net.veloclient.velo.client.gui.VeloBadge.draw(c, Math.round(x), Math.round(y + 6f), kind);
			}
			text(c, fit(f.label(), false, w * 0.6f), x + 16f, y + 6f, place > 0 ? WHITE : TEXT_1, a);
			float cx = x + w - 9f;
			float cy = y + 10f;
			if (place > 0) {
				VeloDraw.fillCircle(c, cx, cy, 8f, alpha(acc(), a));
				Text n = B(Integer.toString(place));
				text(c, n, cx - tw(n) / 2f, cy - 3.5f, onAcc(), a);
			} else {
				VeloDraw.fillCircle(c, cx, cy, 8f, alpha(0x40FFFFFF, a));
				VeloDraw.fillCircle(c, cx, cy, 7f, alpha(0xFF1A1A1E, a));
			}
			hit(live, top, height, x, y, w, 20f, () -> pick.toggle().run());
		} else if (f instanceof ConfigField.ToggleField t) {
			boolean on = t.get().getAsBoolean();
			text(c, label, x, y + 6f, TEXT_1, a);
			toggle(c, "f:" + m.id() + ":" + f.label(), x + w - 34f, y + 2.5f, on, a);
			hit(live, top, height, x, y, w, 20f, () -> {
				t.set().accept(!on);
				VeloProfileStore.saveActive();
			});
		} else if (f instanceof ConfigField.SliderField s) {
			double v = s.get().getAsDouble();
			double frac = s.max() > s.min() ? (v - s.min()) / (s.max() - s.min()) : 0;
			text(c, label, x, y + 2f, TEXT_1, a);
			Text val = Mo(s.format() != null ? s.format().apply(v) : String.format(Locale.ROOT, "%.1f", v));
			float vw = tw(val) + 10f;
			rect(c, x + w - vw, y - 1f, vw, 13f, 6.5f, 0x1AFFFFFF, a);
			text(c, val, x + w - vw + 5f, y + 2f, WHITE, a);
			float ty = y + 20f;
			float kw = w - 12f;
			float kx0 = x + 6f;
			rect(c, kx0, ty, kw, 4f, 2f, 0x24FFFFFF, a);
			rect(c, kx0, ty, (float) Math.max(4f, kw * frac), 4f, 2f, 0xFFF4F2F5, a);
			float knobX = kx0 + (float) (kw * frac);
			boolean held = sliding != null && sliderTrack.containsKey(sliding) && sliderTrack.get(sliding)[0] == kx0 && sliderTrack.get(sliding)[2] == ty;
			boolean over = live && inside(x - 4f, ty - 8f, w + 8f, 20f);
			float kr = 5.5f + animTo("knob:" + f.label() + m.id(), held ? 1.5f : over ? 0.8f : 0f, 14f);
			VeloDraw.fillCircle(c, knobX, ty + 2.6f, kr + 0.5f, alpha(0x55000000, a));
			VeloDraw.fillCircle(c, knobX, ty + 2f, kr, alpha(WHITE, a));
			Hit hit = hit(live, top, height, x - 4f, ty - 8f, w + 8f, 20f, null);
			hit.slide = t -> {
				double nv = s.min() + Math.max(0, Math.min(1, t)) * (s.max() - s.min());
				s.set().accept(nv);
			};
			sliderTrack.put(hit, new float[] {kx0, kw, ty});
		} else if (f instanceof ConfigField.ChoiceField choice) {
			String cur = choice.get().get();
			if (segmented(choice, w)) {
				text(c, label, x, y + 2f, TEXT_1, a);
				float sy = y + 13f;
				rect(c, x, sy, w, 22f, 11f, 0x33000000, a);
				float each = w / choice.options().size();
				int idx = Math.max(0, choice.options().indexOf(cur));
				float pos = animTo("seg:" + m.id() + ":" + f.label(), idx, 12f);
				rect(c, x + 2f + pos * each, sy + 2f, each - 4f, 18f, classic() ? 5f : 9f, 0xFFF4F2F5, a);
				for (int i = 0; i < choice.options().size(); i++) {
					String o = choice.options().get(i);
					Text ot = B(o);
					boolean sel = i == idx;
					text(c, ot, x + i * each + (each - tw(ot)) / 2f, sy + 7f, sel ? DARK_TEXT : TEXT_2, a);
					hit(live, top, height, x + i * each, sy, each, 22f, () -> {
						choice.set().accept(o);
						VeloProfileStore.saveActive();
					});
				}
			} else {
				text(c, label, x, y + 6f, TEXT_1, a);
				Text vt = fit(cur, true, w * 0.4f);
				float bw = tw(vt) + 26f;
				float bx = x + w - bw;
				boolean hover = live && inside(bx, y, bw, 20f);
				rect(c, bx, y, bw, 20f, 10f, same(dropdown, choice) ? 0x30FFFFFF : hover ? 0x24FFFFFF : 0x14FFFFFF, a);
				text(c, vt, bx + 9f, y + 6f, WHITE, a);
				icon(c, "d_chev_d", bx + bw - 15f, y + 5f, 10f, TEXT_2, a);
				hit(live, top, height, bx, y, bw, 20f, () -> {
					dropdown = same(dropdown, choice) ? null : choice;
					dropdownAt = new float[] {bx + bw, y + 22f};
					profileMenu = false;
				});
			}
		} else if (f instanceof ConfigField.ColorField col) {
			int argb = col.get().getAsInt();
			text(c, label, x, y + 2f, TEXT_1, a);
			Text hex = Mo(String.format("#%06X", argb & 0xFFFFFF));
			text(c, hex, x + w - tw(hex), y + 3f, TEXT_3, a);
			float sy = y + 23f;
			float step = 21f;
			boolean preset = false;
			for (int i = 0; i < SWATCHES.length; i++) {
				int sw = SWATCHES[i];
				float cx = x + 8f + i * step;
				boolean sel = (sw & 0xFFFFFF) == (argb & 0xFFFFFF);
				preset |= sel;
				boolean hover = live && inside(cx - 9f, sy - 9f, 18f, 18f);
				if (sel || hover) {
					VeloDraw.fillCircle(c, cx, sy, 9f, alpha(sel ? WHITE : 0x66FFFFFF, a));
					VeloDraw.fillCircle(c, cx, sy, 7.5f, alpha(0xFF1A1A1E, a));
				}
				VeloDraw.fillCircle(c, cx, sy, sel || hover ? 6f : 7f, alpha(sw, a));
				hit(live, top, height, cx - 9f, sy - 9f, 18f, 18f, () -> {
					col.set().accept((argb & 0xFF000000) | (sw & 0xFFFFFF));
					VeloProfileStore.saveActive();
				});
			}
			// custom: your own colour (shows it when it's none of the presets) - opens the full picker
			float cx = x + 8f + SWATCHES.length * step + 6f;
			boolean hover = live && inside(cx - 9f, sy - 9f, 18f, 18f);
			VeloDraw.fillCircle(c, cx, sy, 9f, alpha(!preset ? WHITE : hover ? 0x66FFFFFF : 0x33FFFFFF, a));
			VeloDraw.fillCircle(c, cx, sy, 7.5f, alpha(0xFF1A1A1E, a));
			if (!preset) {
				VeloDraw.fillCircle(c, cx, sy, 6f, alpha(argb | 0xFF000000, a));
			} else {
				icon(c, "d_plus", cx - 5f, sy - 5f, 10f, TEXT_2, a);
			}
			hit(live, top, height, cx - 10f, sy - 10f, Math.max(20f, x + w - cx + 10f), 20f, () -> this.client.setScreen(new net.veloclient.velo.client.gui.VeloColorPickerScreen(
					this, col.label(), col.get().getAsInt(), col.includeAlpha(), v -> {
						col.set().accept(v);
						VeloProfileStore.saveActive();
					})));
		} else if (f instanceof ConfigField.KeybindField kb) {
			boolean on = same(listening, kb);
			keycap(c, label, on ? "Press a key…" : kb.displayText().get(), on, x, y, w, top, height, a, live, () -> {
				listening = on ? null : kb;
				listeningChord = null;
			});
		} else if (f instanceof ConfigField.ChordKeybindField chord) {
			boolean on = same(listeningChord, chord);
			String shown = !on ? net.veloclient.velo.client.keybind.ChordKeybinds.displayText(chord.get().get())
					: chordMax.isEmpty() ? "Hold keys…" : net.veloclient.velo.client.keybind.ChordKeybinds.displayText(List.copyOf(chordMax)) + "…";
			keycap(c, label, shown, on, x, y, w, top, height, a, live, () -> {
				listeningChord = on ? null : chord;
				listening = null;
				chordHeld.clear();
				chordMax.clear();
			});
		} else if (f instanceof ConfigField.TextField tf) {
			text(c, label, x, y + 2f, TEXT_1, a);
			boolean on = same(editing, tf);
			if (live && inside(x, y + 13f, w, 22f)) {
				net.veloclient.velo.client.util.IBeamCursor.ibeam(c);
			}
			rect(c, x, y + 13f, w, 22f, 11f, on ? 0x26FFFFFF : 0x33000000, a);
			if (on) {
				stroke(c, x, y + 13f, w, 22f, 11f, 1f, alpha(0x80FFFFFF, a));
			}
			textField(c, tf, on, x, y + 13f, w, 22f, 10f, live, top, height, a);
		} else if (f instanceof ConfigField.ActionButtonField act) {
			boolean hover = live && inside(x, y, w, 24f);
			rect(c, x, y, w, 24f, 12f, hover ? 0x26FFFFFF : 0x14FFFFFF, a);
			stroke(c, x, y, w, 24f, 12f, 1f, alpha(hover ? 0x40FFFFFF : 0x1FFFFFFF, a));
			Text t = fit(act.label(), true, w - 20f);   // a long label ends in "…" instead of running past the button
			text(c, t, x + (w - tw(t)) / 2f, y + 8f, WHITE, a);
			hit(live, top, height, x, y, w, 24f, () -> act.action().run());
		}
	}

	/** A setting's text input: what is typed applies at once, the caret and selection follow the mouse and keys. */
	private void textField(DrawContext c, ConfigField.TextField tf, boolean on, float x, float y, float w, float h, float pad,
			boolean live, float top, float height, float a) {
		float tx = x + pad;
		float ty = y + (h - 8f) / 2f;
		float room = w - 2f * pad;
		String value = on ? editBuffer.toString() : tf.get().get();
		// a long value scrolls so the caret stays in view
		int from = 0;
		if (on) {
			while (from < edit.caret() && tw(R(value.substring(from, edit.caret()))) > room) {
				from++;
			}
		}
		int to = value.length();
		while (to > from && tw(R(value.substring(from, to))) > room) {
			to--;
		}
		String shown = value.substring(from, to);
		if (on) {
			int s0 = Math.max(from, Math.min(to, edit.start()));
			int s1 = Math.max(from, Math.min(to, edit.stop()));
			if (s1 > s0) {
				float sx = tx + tw(R(value.substring(from, s0)));
				rect(c, sx, ty - 2f, tw(R(value.substring(s0, s1))), 12f, 2f, VeloUi.withAlpha(acc(), 0xB0), a);
			}
		}
		if (shown.isEmpty() && !on) {
			text(c, R(tf.placeholder() == null ? "" : tf.placeholder()), tx, ty, TEXT_3, a);
		} else {
			text(c, R(shown), tx, ty, WHITE, a);
		}
		if (on && edit.caretVisible()) {
			rect(c, tx + tw(R(value.substring(from, Math.max(from, Math.min(to, edit.caret()))))), ty - 2f, 1.5f, 12f, 0f, WHITE, a);
		}
		int first = from;
		hit(live, top, height, x, y, w, h, () -> {
			if (!same(editing, tf)) {
				commitEdit();
				editing = tf;
				editOriginal = tf.get().get();
				editBuffer.setLength(0);
				editBuffer.append(editOriginal);
				edit.end();
			}
			boolean shift = Keys.isKeyDown(Keys.LEFT_SHIFT) || Keys.isKeyDown(Keys.RIGHT_SHIFT);
			edit.place(indexAt(editBuffer, on ? first : 0, tx), shift);
			textDrag = () -> edit.place(indexAt(editBuffer, on ? first : 0, tx), true);
		});
	}

	/** Modules hand out new field objects on every call, so the edited, open or listening one is known by its label. */
	private static boolean same(ConfigField a, ConfigField b) {
		return a != null && a.label().equals(b.label());
	}

	/** The character boundary nearest the pointer, in a text drawn from {@code from} on at {@code textX}. */
	private int indexAt(CharSequence value, int from, float textX) {
		int i = Math.min(from, value.length());
		while (i < value.length()) {
			float left = tw(R(value.subSequence(from, i).toString()));
			float right = tw(R(value.subSequence(from, i + 1).toString()));
			if (mouseU < textX + (left + right) / 2f) {
				break;
			}
			i++;
		}
		return i;
	}

	/** The field's value follows the buffer while typing. */
	private void applyEdit() {
		if (editing != null && !editBuffer.toString().equals(editing.get().get())) {
			editing.set().accept(editBuffer.toString());
		}
	}

	private final Map<Hit, float[]> sliderTrack = new HashMap<>();

	/** A page's scroll bar this frame: drag (or click) it to scroll. */
	private record Bar(Page page, float x, float y, float w, float h, float bar, float max) {
		boolean contains(double u, double v) {
			return u >= x && u < x + w && v >= y && v < y + h;
		}

		float scrollAt(double v) {
			return Math.max(0f, Math.min(max, (float) ((v - y - bar / 2f) / Math.max(1f, h - bar)) * max));
		}
	}

	private final List<Bar> scrollbars = new ArrayList<>();
	/** Smooth scrolling: where each page is heading (the wheel and flings set it; the view eases there). */
	private final Map<Page, Float> scrollTarget = new HashMap<>();
	private Hit glassHit;
	// touch-style scrolling: press on an empty spot of the page and drag
	private Page touchPage;
	private double touchStartV;
	private float touchStartScroll;
	private double touchLastV;
	private long touchLastNanos;
	private float touchVelocity;

	private void setScroll(Page p, float value) {
		scroll.put(p, value);
		scrollTarget.put(p, value);
	}

	private float clampScroll(Page p, float value) {
		return Math.max(0f, Math.min(scrollMax.getOrDefault(p, Float.MAX_VALUE), value));
	}
	/** How far each page can scroll (from the last frame). */
	private final Map<Page, Float> scrollMax = new HashMap<>();
	private Bar draggingBar;
	private static final int[] SWATCHES = {0xFFFFFFFF, 0xFFE5373E, 0xFFFF9F0A, 0xFFFFD60A, 0xFF32D74B, 0xFF64D2FF, 0xFF5E5CE6, 0xFFBF5AF2, 0xFF141416};

	private void keycap(DrawContext c, Text label, String key, boolean on, float x, float y, float w, float top, float height, float a, boolean live,
			Runnable click) {
		if (on) {
			// listening: the whole row lights up and the key pulses in the accent - clearly "press a key now"
			float pulse = 0.55f + 0.45f * (float) Math.sin(System.nanoTime() / 1.6e8);
			rect(c, x - 6f, y - 3f, w + 12f, 26f, 9f, 0x1CFFFFFF, a);
			text(c, label, x, y + 6f, WHITE, a);
		} else {
			text(c, label, x, y + 6f, TEXT_1, a);
		}
		Text kt = on ? B(key) : Mo(key);
		float bw = Math.max(classic() ? 46f : 24f, tw(kt) + 14f);
		float bx = x + w - bw;
		if (on) {
			float pulse = 0.55f + 0.45f * (float) Math.sin(System.nanoTime() / 1.6e8);
			rect(c, bx, y, bw, 20f, 10f, acc(), a);
			stroke(c, bx - 2f, y - 2f, bw + 4f, 24f, 12f, 1.5f, alpha(VeloUi.withAlpha(acc(), Math.round(255 * pulse)), a));
			text(c, kt, bx + (bw - tw(kt)) / 2f, y + 7f, onAcc(), a);
		} else {
			rect(c, bx, y, bw, 20f, 10f, 0x40000000, a);
			stroke(c, bx, y, bw, 20f, 10f, 1f, alpha(0x2AFFFFFF, a));
			text(c, kt, bx + (bw - tw(kt)) / 2f, y + 7f, WHITE, a);
		}
		hit(live, top, height, bx, y, bw, 20f, click);
	}

	private ConfigField.ChoiceField lastDropdown;
	private float[] lastDropdownAt;

	private void renderDropdown(DrawContext c, float a, float shown) {
		ConfigField.ChoiceField f = lastDropdown;
		boolean live = dropdown != null;
		float[] dropdownAt = lastDropdownAt;
		float w = 150f;
		for (String o : f.options()) {
			w = Math.max(w, tw(R(o)) + 40f);
		}
		float rowH = 20f;
		float h = f.options().size() * rowH + 8f;
		float x = dropdownAt[0] - w;
		float y = dropdownAt[1];
		if (y + h > bodyBottom) {
			y = Math.max(bodyTop, bodyBottom - h);
		}
		y -= (1f - ease(shown)) * 8f;   // slides down into place (and back up while it fades out)
		VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(w), Math.round(h), 10, 3, 3, alpha(0x70000000, a));
		rect(c, x, y, w, h, 12f, 0xFF202024, a);
		stroke(c, x, y, w, h, 12f, 1f, alpha(0x26FFFFFF, a));
		if (live) {
			overlayHits.add(new Hit(x, y, w, h, () -> {
			}));
		}
		String cur = f.get().get();
		float ry = y + 4f;
		for (String o : f.options()) {
			boolean hover = inside(x + 4f, ry, w - 8f, rowH);
			if (hover) {
				rect(c, x + 4f, ry, w - 8f, rowH, 7f, HOVER, a);
			}
			text(c, R(o), x + 12f, ry + 6f, WHITE, a);
			if (o.equals(cur)) {
				icon(c, "d_check", x + w - 22f, ry + 4f, 12f, WHITE, a);
			}
			if (live) {
				overlayHits.add(new Hit(x + 4f, ry, w - 8f, rowH, () -> {
					f.set().accept(o);
					dropdown = null;
					VeloProfileStore.saveActive();
				}));
			}
			ry += rowH;
		}
	}

	// ---- dock + More

	/** Test runs: opens a menu entry like a click on it. */
	public void openForTest(String id) {
		openEntry(id);
	}

	private void openEntry(String id) {
		for (MenuShell.Entry e : MenuShell.entries()) {
			if (e.id().equals(id)) {
				Screen next = e.open().apply(this);
				if (next instanceof net.veloclient.velo.client.gui.window.VeloWindow window) {
					window.returnTo(this);   // Esc / close lands back in the R-Shift menu
					// the glass grows into the window first, then the window takes over in place
					int[] r = window.plannedRect(this.width, this.height);
					if (window.framed()) {
						net.veloclient.velo.client.gui.window.VeloWindow.markHandoff();
						this.client.setScreen(next);
						return;
					}
					handoffFrom = rectNow();
					handoffTo = new float[] {r[0] / k, r[1] / k, r[2] / k, r[3] / k};
					handoffT = 0f;
					handoffDone = false;
					pending = next;
					dropdown = null;
					profileMenu = false;
					return;
				}
				if (next != null) {
					this.client.setScreen(next);
				}
				return;
			}
		}
	}



	// ---- dragging a module out of the drawer

	private void renderGhost(DrawContext c) {
		if (ghost == null || !ghostMoved) {
			return;
		}
		boolean drop = !overDrawer(mouseU, mouseV);
		if (ghost instanceof HudModule hud && hud.width() > 0 && hud.height() > 0) {
			// the element itself, centred on the cursor, in gui pixels
			int w = sw(hud);
			int h = sh(hud);
			int gx = (int) Math.round(mouseU * k) - w / 2;
			int gy = (int) Math.round(mouseV * k) - h / 2;
			int cx = hud.position().resolveX(this.width, w);
			int cy = hud.position().resolveY(this.height, h);
			ModuleScenes.pop(c);
			ModuleScenes.push(c);
			ModuleScenes.move(c, gx - cx, gy - cy);
			net.veloclient.velo.client.hud.HudSample.begin();   // dragged out of the drawer: show what it looks like
			net.veloclient.velo.client.hud.HudSample.beginOffScreen();
			try {
				HudManager.renderScaled(c, hud, this.width, this.height, lastDelta);
			} finally {
				net.veloclient.velo.client.hud.HudSample.endOffScreen();
				net.veloclient.velo.client.hud.HudSample.end();
			}
			ModuleScenes.pop(c);
			VeloDraw.strokeRounded(c, gx - 3, gy - 3, w + 6, h + 6, 4, VeloUi.withAlpha(WHITE, drop ? 255 : 90));
			if (!drop) {
				Text t = MenuKit.uiBold("Drop on the screen");
				int tw = MenuKit.width(font(), t) + 12;
				VeloDraw.fillRounded(c, gx + w / 2f - tw / 2f, gy + h + 6, tw, 13, 6.5f, WHITE);
				MenuKit.text(c, font(), t, Math.round(gx + w / 2f - tw / 2f + 6), gy + h + 9, 0xFF141416);
			}
			ModuleScenes.push(c);
			ModuleScenes.scale(c, k, k);
			return;
		}
		Text t = B(ghost.displayName());
		float w = tw(t) + 34f;
		float x = (float) mouseU - 12f;
		float y = (float) mouseV - 11f;
		VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(w), 22, 11, 3, 3, 0x60000000);
		rect(c, x, y, w, 22f, 11f, WHITE, drop ? 1f : 0.6f);
		icon(c, "d_plus", x + 8f, y + 5f, 12f, 0xFF141416, 1f);
		text(c, t, x + 24f, y + 7f, 0xFF141416, 1f);
	}

	// ---------------------------------------------------------------- input

	// ---- first-open tour (2026-11-26): a spotlight on each part of the panel and a glass card that glides along ----

	private record TourStop(String anchor, String icon, String title, String body) {
	}

	private static final TourStop[] TOUR = {
			new TourStop("panel", "d_sparkles", "Welcome to Velo",
					"This panel is everything Velo can do. Right Shift opens it any time, Esc or Right Shift closes it again."),
			new TourStop("search", "d_search", "Just start typing",
					"The search is always active: type a module's name anywhere in the menu and it shows up right away."),
			new TourStop("modules", "d_layout", "Modules",
					"Pick a category, then use its button to turn a module on or off. Click a module's name for its settings and a live preview. Pin your favourites to the top."),
			new TourStop("hud", "d_layout", "Your HUD",
					"While this panel is open you can edit your HUD right in the game: drag elements around, pull a corner to resize, click one for its settings."),
			new TourStop("features", "d_sparkles", "Features",
					"Locker, Friends, Clips, Emotes and more - all one click away."),
			new TourStop("profile", "d_user", "Profiles",
					"Save different setups - one for PvP, one for building - and switch between them here."),
			new TourStop("expand", "d_expand", "Full menu",
					"Grows the panel into the big menu: every module with previews, plus all features in tabs."),
			new TourStop("collapse", "d_collapse", "Slide it away",
					"Tucks the panel to the side so you see the whole screen. The tab on the right edge brings it back. That's it - have fun!"),
	};

	private final Map<String, float[]> tourAnchor = new HashMap<>();
	private final List<Hit> tourHits = new ArrayList<>();
	/** Opened for something specific (a module, the full menu from the pause screen): no tour this time. */
	private boolean explicitOpen;
	private boolean tourChecked;
	private boolean growAfterTour;
	private int tourStep = -1;
	private int tourShown;
	private boolean tourEnding;
	private float tourAlpha;
	private float tourText = 1f;
	private float[] tourSpot;
	private float[] tourCard;
	private long tourStartNanos;

	private boolean touring() {
		return tourStep >= 0 && !tourEnding;
	}

	private void maybeStartTour() {
		if (tourChecked || closing || openAnim < 0.95f) {
			return;
		}
		boolean forced = Boolean.getBoolean("velo.rshiftTour");
		if (!forced && (DrawerPrefs.toured() || explicitOpen || stack.size() != 1 || System.getProperty("velo.drawerTour") != null
				|| System.getProperty("velo.screenshotTour") != null || Boolean.getBoolean("velo.drawerBench"))) {
			tourChecked = true;
			return;
		}
		if (expanded) {
			setExpanded(false);   // the tour walks through the panel; it grows into the full menu once it has settled
			growAfterTour = true; // ... and back into the full menu when it's done (new players start in the full menu)
			return;
		}
		if (expandAnim > 0.02f || !tourAnchor.containsKey("panel")) {
			return;
		}
		tourChecked = true;
		search.setLength(0);
		open = true;
		tourStep = 0;
		tourShown = 0;
		tourText = 1f;
		tourStartNanos = System.nanoTime();
		net.veloclient.velo.client.sound.VeloUiSounds.guideNext();
	}

	private void tourNext() {
		if (tourStep >= TOUR.length - 1) {
			endTour();
			net.veloclient.velo.client.sound.VeloUiSounds.guideDone();
			return;
		}
		tourStep++;
		net.veloclient.velo.client.sound.VeloUiSounds.guideNext();
	}

	private void tourBack() {
		if (tourStep > 0) {
			tourStep--;
			net.veloclient.velo.client.sound.VeloUiSounds.guideBack();
		}
	}

	private void endTour() {
		if (tourStep < 0) {
			return;
		}
		tourEnding = true;
		DrawerPrefs.setToured(true);
		if (page().kind() == Kind.HOME) {
			scrollTarget.put(page(), 0f);
		}
	}

	/** The spotlit area of a stop, in drawer units. */
	private float[] tourTarget(TourStop stop) {
		if (stop.anchor().equals("hud")) {
			float panelX = rectNow()[0];
			return new float[] {M + 8f, M + 22f, Math.max(60f, panelX - 2f * M - 16f), H() - 2f * M - 92f};
		}
		float[] r = tourAnchor.get(stop.anchor());
		if (r == null) {
			return tourAnchor.getOrDefault("panel", new float[] {W() / 2f - 50f, H() / 2f - 50f, 100f, 100f});
		}
		float pad = stop.anchor().equals("panel") ? 0f : 4f;
		float[] t = {r[0] - pad, r[1] - pad, r[2] + 2f * pad, r[3] + 2f * pad};
		// a stop further down the list scrolls it into view (and back up for the others)
		if (page().kind() == Kind.HOME && !stop.anchor().equals("panel")) {
			float cur = scroll.getOrDefault(page(), 0f);
			if (stop.anchor().equals("features") && t[1] + t[3] > bodyBottom - 6f) {
				scrollTarget.put(page(), clampScroll(page(), cur + (t[1] + t[3]) - (bodyBottom - 6f)));
			} else if (!stop.anchor().equals("features") && cur > 0f && !stop.anchor().equals("hud")) {
				scrollTarget.put(page(), 0f);
			}
		}
		if (!stop.anchor().equals("panel") && !stop.anchor().equals("collapse") && !stop.anchor().equals("expand") && !stop.anchor().equals("profile")) {
			// list parts: keep the spotlight inside the panel's body
			float top = Math.max(t[1], bodyTop - 2f);
			float bottom = Math.min(t[1] + t[3], bodyBottom + 2f);
			t[1] = top;
			t[3] = Math.max(20f, bottom - top);
		}
		return t;
	}

	private void renderTour(DrawContext c) {
		tourHits.clear();
		maybeStartTour();
		if (tourStep < 0) {
			return;
		}
		tourAlpha = approach(tourAlpha, tourEnding ? 0f : 1f, dt / (tourEnding ? 0.22f : 0.3f));
		if (tourEnding && tourAlpha <= 0.001f) {
			tourStep = -1;
			tourEnding = false;
			tourSpot = null;
			tourCard = null;
			if (growAfterTour) {
				growAfterTour = false;
				setExpanded(true);
			}
			return;
		}
		float a = ease(tourAlpha);
		float glide = 1f - (float) Math.exp(-dt * 11f);
		float[] want = tourTarget(TOUR[tourStep]);
		if (tourSpot == null) {
			tourSpot = want.clone();
		}
		for (int i = 0; i < 4; i++) {
			tourSpot[i] += (want[i] - tourSpot[i]) * glide;
		}
		float sx = tourSpot[0], sy = tourSpot[1], sw = tourSpot[2], sh = tourSpot[3];
		boolean whole = TOUR[tourStep].anchor().equals("panel");

		// dim everything but the spotlight
		int dim = alpha(0xA0000000, a);
		int W = (int) Math.ceil(W()) + 1, H = (int) Math.ceil(H()) + 1;
		// the cut-out ends one unit in, under the ring: no bright seam along its edge
		int hx = Math.round(sx) + 1, hy = Math.round(sy) + 1, hr = Math.round(sx + sw) - 1, hb = Math.round(sy + sh) - 1;
		c.fill(0, 0, W, hy, dim);
		c.fill(0, hb, W, H, dim);
		c.fill(0, hy, hx, hb, dim);
		c.fill(hr, hy, W, hb, dim);
		float ringR = whole ? rad(18f) : 9f;
		VeloDraw.fillOutsideCorners(c, hx, hy, hr - hx, hb - hy, ringR - 1f, dim);
		// accent ring + a soft pulse growing out of it
		stroke(c, sx, sy, sw, sh, ringR, 1.5f, alpha(acc(), a * 0.95f));
		float p = ((System.nanoTime() - tourStartNanos) / 1_500_000_000f) % 1f;
		float grow = 2f + p * 9f;
		stroke(c, sx - grow, sy - grow, sw + 2f * grow, sh + 2f * grow, ringR + grow, 1.2f, alpha(acc(), a * 0.55f * (1f - p)));

		// text cross-fade between stops
		if (tourShown != tourStep) {
			tourText = approach(tourText, 0f, dt / 0.11f);
			if (tourText <= 0f) {
				tourShown = tourStep;
			}
		} else {
			tourText = approach(tourText, 1f, dt / 0.16f);
		}
		TourStop stop = TOUR[tourShown];
		float cw = 236f;
		List<Text> lines = wrap(stop.body(), cw - 28f, 6);
		float ch = 16f + 12f + 18f + lines.size() * 11f + 14f + 22f + 14f;
		// the card sits beside the spotlight (left of it, else right, else inside at the bottom)
		float cx = sx - cw - 18f;
		float cy = sy + sh / 2f - ch / 2f;
		if (TOUR[tourShown].anchor().equals("hud")) {
			cx = sx + (sw - cw) / 2f;
			cy = sy + sh - ch - 24f;
		} else if (cx < 10f) {
			cx = sx + sw + 18f;
			if (cx + cw > W() - 10f) {
				cx = sx + (sw - cw) / 2f;
				cy = sy + sh - ch - 16f;
			}
		}
		cy = Math.max(10f, Math.min(H() - ch - 10f, cy));
		float[] cardWant = {cx, cy, cw, ch};
		if (tourCard == null) {
			tourCard = cardWant.clone();
		}
		for (int i = 0; i < 4; i++) {
			tourCard[i] += (cardWant[i] - tourCard[i]) * glide;
		}
		float x = tourCard[0], y = tourCard[1], h = tourCard[3];
		float rise = (1f - a) * 10f;
		y += rise;
		VeloDraw.shadow(c, Math.round(x), Math.round(y), Math.round(cw), Math.round(h), 14, 3, 3, alpha(0x70000000, a));
		glass(c, x, y, cw, h, rad(14f), 0xF0161619, a);

		float ta = a * tourText;
		float ix = x + 14f;
		float iy = y + 14f;
		// step count + skip
		text(c, R((tourShown + 1) + " of " + TOUR.length), ix, iy, TEXT_3, ta);
		if (tourShown < TOUR.length - 1) {
			Text skip = R("Skip tour");
			float skw = tw(skip);
			float skx = x + cw - 14f - skw;
			boolean hover = inside(skx - 4f, iy - 4f, skw + 8f, 16f);
			text(c, skip, skx, iy, hover ? WHITE : TEXT_2, a);
			tourHits.add(new Hit(skx - 4f, iy - 4f, skw + 8f, 16f, () -> {
				endTour();
				net.veloclient.velo.client.sound.VeloUiSounds.back();
			}));
		}
		iy += 16f;
		// icon + title
		rect(c, ix, iy - 2f, 18f, 18f, 9f, alpha(acc(), 0.22f), ta);
		icon(c, stop.icon(), ix + 3f, iy + 1f, 12f, accIcon(), ta);
		text(c, B(stop.title()), ix + 25f, iy + 3f, WHITE, ta);
		iy += 26f;
		for (Text line : lines) {
			text(c, line, ix, iy, TEXT_2, ta);
			iy += 11f;
		}
		// dots + buttons along the bottom
		float by = y + h - 14f - 22f;
		float dx = ix;
		for (int i = 0; i < TOUR.length; i++) {
			boolean on = i == tourStep;
			float dw = animTo("tourDot" + i, on ? 12f : 5f, 14f);
			rect(c, dx, by + 8.5f, dw, 5f, 2.5f, on ? acc() : 0x40FFFFFF, a);
			dx += dw + 4f;
		}
		boolean last = tourStep == TOUR.length - 1;
		Text nextLabel = B(last ? "Done" : "Next");
		float nw = tw(nextLabel) + 26f;
		float nx = x + cw - 14f - nw;
		boolean nh = inside(nx, by, nw, 22f);
		rect(c, nx, by, nw, 22f, 11f, nh ? VeloAnim.lerpArgb(acc(), 0xFFFFFFFF, 0.15f) : acc(), a);
		text(c, nextLabel, nx + 13f, by + 7f, onAcc(), a);
		tourHits.add(new Hit(nx, by, nw, 22f, this::tourNext));
		if (tourStep > 0) {
			Text backLabel = R("Back");
			float bw = tw(backLabel) + 22f;
			float bx = nx - 6f - bw;
			boolean bh = inside(bx, by, bw, 22f);
			rect(c, bx, by, bw, 22f, 11f, bh ? 0x2EFFFFFF : 0x16FFFFFF, a);
			text(c, backLabel, bx + 11f, by + 7f, WHITE, a);
			tourHits.add(new Hit(bx, by, bw, 22f, this::tourBack));
		}
	}

	/** Every press in the menu sounds (2026-11-26): its own sound if it has one (toggle, page...), else a soft click. */
	private static void runWithSound(Runnable click) {
		click.run();
		if (!net.veloclient.velo.client.sound.VeloUiSounds.playedWithin(60)) {
			net.veloclient.velo.client.sound.VeloUiSounds.click(1f);
		}
	}

	private boolean overlayOpen() {
		return dropdown != null || profileMenu || moreMenu;
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
		frameCache.invalidate();
		if (closing || pending != null) {
			return true;
		}
		double u = click.x() / k;
		double v = click.y() / k;
		if (touring()) {
			for (int i = tourHits.size() - 1; i >= 0; i--) {
				if (tourHits.get(i).contains(u, v)) {
					tourHits.get(i).click.run();
					break;
				}
			}
			return true;   // the menu under the tour isn't clickable meanwhile
		}
		mouseU = u;
		mouseV = v;
		textDrag = null;
		commitEditIfOutside();
		if (overlayOpen()) {
			for (int i = overlayHits.size() - 1; i >= 0; i--) {
				Hit h = overlayHits.get(i);
				if (h.contains(u, v)) {
					runWithSound(h.click);
					return true;
				}
			}
			dropdown = null;
			profileMenu = false;
			moreMenu = false;
			return true;
		}
		for (Bar bar : scrollbars) {
			if (bar.contains(u, v)) {
				draggingBar = bar;
				setScroll(bar.page(), bar.scrollAt(v));
				return true;
			}
		}
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (!h.contains(u, v)) {
				continue;
			}
			if (h.slide != null) {
				sliding = h;
				slideTo(u);
				return true;
			}
			if (h.grip != null) {
				ghost = h.grip;
				ghostMoved = false;
				return true;
			}
			if (h == glassHit && v >= bodyTop && v < bodyBottom) {
				touchPage = page();
				touchStartV = v;
				touchLastV = v;
				touchLastNanos = System.nanoTime();
				touchVelocity = 0f;
				touchStartScroll = scroll.getOrDefault(touchPage, 0f);
				return true;
			}
			if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_RIGHT && h.alt != null) {
				runWithSound(h.alt);
			} else if (h.click != null && h != glassHit) {
				runWithSound(h.click);
			}
			return true;
		}
		if (expanded) {
			return true;
		}
		// the HUD (gui pixels)
		int mx = (int) click.x();
		int my = (int) click.y();
		List<HudModule> huds = hudModules();
		for (int i = huds.size() - 1; i >= 0; i--) {
			HudModule hud = huds.get(i);
			int w = sw(hud);
			int h = sh(hud);
			int x = hud.position().resolveX(this.width, w);
			int y = hud.position().resolveY(this.height, h);
			if ((hud == selected || hud == resizing) && Math.abs(mx - (x + w)) <= 7 && Math.abs(my - (y + h)) <= 7) {
				resizing = hud;
				resizeGrabX = x + w - mx;
				resizeGrabY = y + h - my;
				dragMoved = false;
				return true;
			}
			if (mx >= x && mx <= x + w && my >= y && my <= y + h) {
				dragging = hud;
				dragOffsetX = mx - x;
				dragOffsetY = my - y;
				dragMoved = false;
				selected = hud;
				return true;
			}
		}
		selected = null;
		return velo$superMouseClicked(click, doubled);
	}

	private void slideTo(double u) {
		float[] track = sliderTrack.get(sliding);
		if (track != null && sliding.slide != null) {
			sliding.slide.accept((u - track[0]) / track[1]);
		}
	}

	@Override
	public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
		frameCache.invalidate();
		double u = click.x() / k;
		double v = click.y() / k;
		mouseU = u;
		mouseV = v;
		if (textDrag != null) {
			textDrag.run();
			return true;
		}
		if (sliding != null) {
			slideTo(u);
			return true;
		}
		if (draggingBar != null) {
			setScroll(draggingBar.page(), draggingBar.scrollAt(v));
			return true;
		}
		if (touchPage != null) {
			long now = System.nanoTime();
			float secs = Math.max(0.001f, (now - touchLastNanos) / 1e9f);
			touchVelocity = touchVelocity * 0.6f + (float) ((v - touchLastV) / secs) * 0.4f;
			touchLastV = v;
			touchLastNanos = now;
			setScroll(touchPage, clampScroll(touchPage, touchStartScroll - (float) (v - touchStartV)));
			return true;
		}
		if (ghost != null) {
			ghostMoved = true;
			return true;
		}
		if (resizing != null) {
			int w = sw(resizing);
			int h = sh(resizing);
			int x = resizing.position().resolveX(this.width, w);
			int y = resizing.position().resolveY(this.height, h);
			float fromW = resizing.width() > 0 ? ((float) click.x() + resizeGrabX - x) / resizing.width() : 1f;
			float fromH = resizing.height() > 0 ? ((float) click.y() + resizeGrabY - y) / resizing.height() : 1f;
			resizing.position().setScale(Math.max(0.3f, Math.min(4f, Math.max(fromW, fromH))));
			dragMoved = true;
			return true;
		}
		if (dragging != null) {
			int w = sw(dragging);
			int h = sh(dragging);
			int nx = (int) click.x() - dragOffsetX;
			int ny = (int) click.y() - dragOffsetY;
			dragging.position().set(this.width > w ? nx / (float) (this.width - w) : 0f, this.height > h ? ny / (float) (this.height - h) : 0f);
			dragging.position().setPlaced(true);
			dragMoved = true;
			return true;
		}
		return velo$superMouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(net.minecraft.client.gui.Click click) {
		frameCache.invalidate();
		textDrag = null;
		if (draggingBar != null) {
			draggingBar = null;
			return true;
		}
		if (touchPage != null) {
			// a flick keeps going a little, then glides to a stop
			boolean recent = System.nanoTime() - touchLastNanos < 80_000_000L;
			float fling = recent ? -touchVelocity * 0.18f : 0f;
			scrollTarget.put(touchPage, clampScroll(touchPage, scroll.getOrDefault(touchPage, 0f) + fling));
			touchPage = null;
			return true;
		}
		if (sliding != null) {
			sliding = null;
			VeloProfileStore.saveActive();
			return true;
		}
		if (ghost != null) {
			Module m = ghost;
			boolean moved = ghostMoved;
			ghost = null;
			ghostMoved = false;
			if (moved && !overDrawer(click.x() / k, click.y() / k) && m instanceof HudModule hud) {
				if (!hud.isEnabled()) {
					QuickToggles.toggle(hud);
				}
				int w = Math.max(20, sw(hud));
				int h = Math.max(8, sh(hud));
				int nx = (int) click.x() - w / 2;
				int ny = (int) click.y() - h / 2;
				hud.position().set(this.width > w ? Math.max(0, nx) / (float) (this.width - w) : 0f, this.height > h ? Math.max(0, ny) / (float) (this.height - h) : 0f);
				hud.position().setPlaced(true);
				selected = hud;
				VeloProfileStore.saveActive();
			} else if (!moved) {
				go(new Page(Kind.MODULE, catOf(m), m));
			}
			return true;
		}
		if (dragging != null || resizing != null) {
			HudModule hud = dragging != null ? dragging : resizing;
			boolean moved = dragMoved;
			dragging = null;
			resizing = null;
			dragMoved = false;
			if (!moved) {
				// a click, not a drag: its settings in the drawer
				open = true;
				Page top = page();
				if (top.kind() != Kind.MODULE || top.module() != hud) {
					go(new Page(Kind.MODULE, catOf(hud), hud));
				}
			} else {
				VeloProfileStore.saveActive();
			}
			return true;
		}
		return velo$superMouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		frameCache.invalidate();
		if (touring()) {
			return true;
		}
		if (overDrawer(mouseX / k, mouseY / k)) {
			Page p = page();
			// clamped right here to the page's length (last frame): scrolling past the end used to draw one frame too far and jump back
			float max = scrollMax.getOrDefault(p, Float.MAX_VALUE);
			float from = scrollTarget.getOrDefault(p, scroll.getOrDefault(p, 0f));
			scrollTarget.put(p, Math.max(0f, Math.min(max, from - (float) verticalAmount * 40f)));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	private void commitEditIfOutside() {
		// clicks elsewhere end text editing (the field's own click re-opens it)
		commitEdit();
	}

	private void commitEdit() {
		if (editing != null) {
			editing.set().accept(editBuffer.toString());
			editing = null;
			VeloProfileStore.saveActive();
		}
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
		frameCache.invalidate();
		int key = input.key();
		if (closing) {
			return true;
		}
		if (touring() && key != net.veloclient.velo.client.keybind.VeloKeybinds.menuKeyCode()) {
			if (key == Keys.ESCAPE) {
				endTour();
			} else if (key == Keys.ENTER || key == Keys.KP_ENTER || key == Keys.SPACE || key == Keys.RIGHT) {
				tourNext();
			} else if (key == Keys.LEFT) {
				tourBack();
			}
			return true;
		}
		// the menu key (R-Shift) closes it again - screens never pass it to the key binding
		boolean printable = key >= 32 && key <= 96;
		if (key == net.veloclient.velo.client.keybind.VeloKeybinds.menuKeyCode() && listening == null && listeningChord == null && editing == null
				&& !(printable && !search.isEmpty())) {
			if (!net.veloclient.velo.client.keybind.VeloKeybinds.waitingForRelease()) {
				net.veloclient.velo.client.keybind.VeloKeybinds.markToggled();
				closeToGame();
			}
			return true;
		}
		if (listening != null) {
			ConfigField.KeybindField f = listening;
			listening = null;
			swallowCharsUntil = System.nanoTime() + 250_000_000L;
			f.onKeyCodeChosen().accept(key == Keys.ESCAPE ? Keys.UNKNOWN : key);
			VeloProfileStore.saveActive();
			return true;
		}
		if (listeningChord != null) {
			if (key == Keys.ESCAPE) {
				listeningChord.set().accept(List.of());
				listeningChord = null;
				chordHeld.clear();
				chordMax.clear();
				return true;
			}
			chordHeld.add(key);
			chordMax.add(key);
			return true;
		}
		if (editing != null) {
			if (key == Keys.ESCAPE) {
				editBuffer.setLength(0);
				editBuffer.append(editOriginal);
				commitEdit();
			} else if (key == Keys.ENTER || key == Keys.KP_ENTER) {
				commitEdit();
			} else if (edit.key(key)) {
				applyEdit();
			}
			return true;
		}
		if (key == Keys.ESCAPE) {
			// Esc steps back through the menu (module -> category -> home), and closes only from the start;
			// the menu key (R-Shift) closes right away from anywhere
			if (overlayOpen()) {
				dropdown = null;
				profileMenu = false;
				moreMenu = false;
			} else if (stack.size() > 1) {
				search.setLength(0);
				back();
			} else {
				closeToGame();
			}
			return true;
		}
		if (!search.isEmpty() && searchEdit.key(key)) {
			return true;
		}
		return velo$superKeyPressed(input);
	}

	@Override
	public boolean keyReleased(net.minecraft.client.input.KeyInput input) {
		frameCache.invalidate();
		if (listeningChord != null) {
			swallowCharsUntil = System.nanoTime() + 250_000_000L;
			chordHeld.remove(input.key());
			if (chordHeld.isEmpty() && !chordMax.isEmpty()) {
				listeningChord.set().accept(List.copyOf(chordMax));
				listeningChord = null;
				chordMax.clear();
				VeloProfileStore.saveActive();
			}
			return true;
		}
		return velo$superKeyReleased(input);
	}

	/** Typing goes into the open text field, otherwise into the search (and jumps to it). */
	private boolean typed(int codepoint) {
		frameCache.invalidate();
		if (closing || touring()) {
			return true;
		}
		if (listening != null || listeningChord != null || System.nanoTime() < swallowCharsUntil || codepoint < 32 || codepoint == 127) {
			return listening != null || listeningChord != null;
		}
		String s = new String(Character.toChars(codepoint));
		if (editing != null) {
			edit.insert(s);
			applyEdit();
			return true;
		}
		if (search.isEmpty() && s.isBlank()) {
			return true;
		}
		searchEdit.insert(s);
		if (page().kind() != Kind.HOME) {
			fromPage = page();
			stack.subList(1, stack.size()).clear();
			trans = 1f;   // results follow the keys at once
			transDir = -1;
		}
		open = true;
		setScroll(page(), 0f);
		return true;
	}

	// (1.21.1 types through charTyped(char, int) at the bottom)
	//? if >=1.21.5 && <26.1 {
	@Override
	public boolean charTyped(net.minecraft.client.input.CharInput input) {
		return typed(input.codepoint()) || super.charTyped(input);
	}
	//?} else if >=26.1 {
	/*@Override
	public boolean charTyped(net.minecraft.client.input.CharacterEvent input) {
		return typed(input.codepoint()) || super.charTyped(input);
	}
	*///?}

	@Override
	public void close() {
		closeToGame();
	}

	// 26.3 (SDL): "type anywhere" needs text input switched on - vanilla only does it for its own text fields, so on
	// Windows the search got no letters (see TypingClaim)
	@Override
	protected void init() {
		super.init();
		net.veloclient.velo.client.util.TypingClaim.set(this, true);
	}

	@Override
	public void removed() {
		net.veloclient.velo.client.util.TypingClaim.set(this, false);
		super.removed();
	}

	/** Saves everything and goes back to the game (also what R-Shift does while this is open). */
	public void closeToGame() {
		if (tourStep >= 0) {
			DrawerPrefs.setToured(true);   // closed mid-tour: it has been seen
		}
		if (closing) {
			return;
		}
		commitEdit();
		VeloProfileStore.saveActive();
		closing = true;
		closingSince = System.nanoTime();
		net.veloclient.velo.client.sound.VeloUiSounds.menuClose();
		open = false;
		dropdown = null;
		profileMenu = false;
		moreMenu = false;
		ghost = null;
		dragging = null;
		resizing = null;
		sliding = null;
	}

	// ---- 1.21.1: vanilla input still comes as numbers; the screen uses 1.21.9's event objects ----
	private boolean velo$superKeyPressed(net.minecraft.client.input.KeyInput c) {
		//? if <1.21.5 {
		/*return super.keyPressed(c.key(), c.scancode(), c.modifiers());
		*///?} else {
		return super.keyPressed(c);
		//?}
	}

	private boolean velo$superKeyReleased(net.minecraft.client.input.KeyInput c) {
		//? if <1.21.5 {
		/*return super.keyReleased(c.key(), c.scancode(), c.modifiers());
		*///?} else {
		return super.keyReleased(c);
		//?}
	}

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

	@Override
	public boolean keyPressed(int key, int scancode, int modifiers) {
		return keyPressed(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}

	@Override
	public boolean keyReleased(int key, int scancode, int modifiers) {
		return keyReleased(new net.veloclient.velo.client.compat.KeyInput(key, scancode, modifiers));
	}

	@Override
	public boolean charTyped(char chr, int modifiers) {
		return typed(chr) || super.charTyped(chr, modifiers);
	}
	*///?}
}

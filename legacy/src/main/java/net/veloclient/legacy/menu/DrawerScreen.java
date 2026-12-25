package net.veloclient.legacy.menu;

import net.minecraft.client.gui.GuiElement;
import net.veloclient.legacy.cape.Capes;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.feature.HudCards;
import net.veloclient.legacy.feature.HudKit;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Modules;
import net.veloclient.legacy.feature.Setting;
import net.veloclient.legacy.net.Social;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;
import net.veloclient.legacy.ui.VFont;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * R-Shift on 1.8.9, the same design as the modern versions (design/rshift-drawer, D2): the game stays visible and the
 * HUD is editable right away - drag an element, pull its corner to scale it, click it for its settings - while a glass
 * drawer on the right holds search, pinned modules, the categories and each module's settings. The drawer slides away
 * for room (and by itself while you move something near it), HUD modules can be dragged out of it onto the screen, and
 * it grows into the full menu (category pills + module cards).
 *
 * <p>Everything in the drawer is laid out on a 540-unit-high canvas scaled to the window, so Minecraft's GUI scale never
 * makes it huge or tiny; text is Geist rasterised at the exact pixel size ({@link VFont}).
 */
public final class DrawerScreen extends Screen {

	private static final float REF_H = 540f;
	private static final float DW = 300f;
	private static final float M = 10f;
	private static final float HEADER = 44f;
	private static final float PAD = 12f;
	private static final float ROW = 26f;

	// no blur on 1.8 - the glass is a little denser than the modern one so text stays readable over the world
	private static final int GLASS = 0xE2141417;
	private static final int GLASS_FULL = 0xEC141418;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int TEXT_1 = 0xEBFFFFFF;
	private static final int TEXT_2 = 0xB8FFFFFF;
	private static final int TEXT_3 = 0x80FFFFFF;
	private static final int HOVER = 0x14FFFFFF;
	private static final int CARD = 0x10FFFFFF;
	private static final int ACC = 0xFFFFFFFF;        // glass look: white is the accent
	private static final int ON_ACC = 0xFF141416;
	private static final int RED = 0xFFE5373E;
	private static final int[] SWATCHES = {0xFFFFFFFF, 0xFFE5373E, 0xFFFF9F0A, 0xFFFFD60A, 0xFF32D74B, 0xFF64D2FF, 0xFF5E5CE6, 0xFFBF5AF2, 0xFF141416};

	private record Cat(String name, String icon) {
	}

	private static final Cat[] CATS = cats();

	/** The categories; "Mods" only when the player has mods of their own. */
	private static Cat[] cats() {
		List<Cat> out = new ArrayList<>(List.of(new Cat("HUD", "d_layout"), new Cat("PvP", "d_swords"), new Cat("Visuals", "d_sparkles"),
				new Cat("Utility", "d_wrench"), new Cat("Performance", "d_zap"), new Cat("Advanced", "d_cpu")));
		if (!net.veloclient.legacy.feature.ModModule.list().isEmpty()) {
			out.add(new Cat("Mods", "d_puzzle"));
		}
		return out.toArray(new Cat[0]);
	}

	private enum Kind { HOME, CATEGORY, MODULE }

	private record Page(Kind kind, Cat cat, LegacyModule module) {
	}

	private static final class Hit {
		final float x, y, w, h;
		final Runnable click;
		java.util.function.DoubleConsumer slide;
		float trackX, trackW;
		LegacyModule grip;
		boolean spin;

		Hit(float x, float y, float w, float h, Runnable click) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.click = click;
		}

		boolean contains(float mx, float my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final List<Page> stack = new ArrayList<>();
	private Page fromPage;
	private float trans = 1f;
	private int transDir = 1;
	private final Map<Page, Float> scroll = new HashMap<>();
	private final Map<Page, Float> scrollMax = new HashMap<>();
	private final Map<Object, Float> anim = new HashMap<>();
	/** Module buttons mid-switch: click position (0..1) and progress. */
	private final Map<String, float[]> flips = new HashMap<>();
	private final List<Hit> hits = new ArrayList<>();
	private final StringBuilder search = new StringBuilder();

	/** The Locker takes over the window's content; the window itself stays. */
	private boolean locker;
	private float lockerAnim = 1f;
	private LockerData.Kind lockerKind = LockerData.Kind.CLOAKS;
	private float spin = 160f;
	private boolean spinning;
	private float spinFrom;

	private boolean open = true;
	private float openAnim;
	private boolean expanded = MenuPrefs.full();
	private float expandAnim = expanded ? 1f : 0f;
	private boolean closing;
	private long lastNanos = -1;
	private float dt;

	// drawer units
	private float unitPx;
	private float mu;
	private float mv;
	private float bodyTop;
	private float bodyBottom;

	// interaction
	private Hit sliding;
	private Setting.Key listening;
	private Setting.Text editing;
	private Setting.Choice dropdown;
	private float[] dropdownAt;
	private LegacyModule dragOut;
	/** The element the dragged one would join on release, and how (stacked or side by side, before or after). */
	private LegacyModule dropOn;
	private boolean dropColumn;
	private boolean dropBefore;
	private int ddStart = -1;

	// HUD editing (GUI units)
	private final Map<LegacyModule, int[]> rects = new HashMap<>();
	private LegacyModule selected;
	private LegacyModule moving;
	private boolean scaling;
	private int grabX;
	private int grabY;
	private float scaleStart;
	private int pressX;
	private int pressY;
	private boolean moved;

	public DrawerScreen() {
		stack.add(new Page(Kind.HOME, null, null));
	}

	/** Opens straight on one module's settings (the Clips screen's Settings button). */
	DrawerScreen(LegacyModule open) {
		this();
		stack.add(new Page(Kind.MODULE, catOf(open), open));
	}

	@Override
	public boolean shouldPauseGame() {
		return false;
	}

	// ---------------------------------------------------------------- basics

	private Page page() {
		return stack.get(stack.size() - 1);
	}

	private void go(Page next) {
		fromPage = page();
		stack.add(next);
		trans = 0f;
		transDir = 1;
		dropdown = null;
		editing = null;
		scroll.put(next, 0f);
	}

	private void back() {
		if (stack.size() > 1) {
			fromPage = page();
			stack.remove(stack.size() - 1);
			trans = 0f;
			transDir = -1;
			dropdown = null;
			editing = null;
		}
	}

	private void home() {
		if (stack.size() > 1) {
			fromPage = page();
			stack.subList(1, stack.size()).clear();
			trans = 0f;
			transDir = -1;
		}
	}

	private static Cat catOf(LegacyModule m) {
		for (Cat c : CATS) {
			if (c.name().equals(m.category)) {
				return c;
			}
		}
		return CATS[3];
	}

	private static List<LegacyModule> modules(Cat c) {
		List<LegacyModule> out = new ArrayList<>();
		for (LegacyModule m : c.name().equals("Mods") ? net.veloclient.legacy.feature.ModModule.list() : Modules.all()) {
			if (catOf(m) == c) {
				out.add(m);
			}
		}
		return out;
	}

	private float animTo(Object key, float target, float speed) {
		float cur = anim.getOrDefault(key, target);
		float step = Math.min(1f, dt * speed);
		cur += (target - cur) * step;
		if (Math.abs(cur - target) < 0.002f) {
			cur = target;
		}
		anim.put(key, cur);
		return cur;
	}

	private static float approach(float cur, float target, float step) {
		return cur < target ? Math.min(target, cur + step) : Math.max(target, cur - step);
	}

	private static float ease(float t) {
		t = Math.max(0f, Math.min(1f, t));
		// cubic-bezier(.2,.8,.2,1)-like: quick start, long calm settle
		return 1f - (float) Math.pow(1f - t, 3.2);
	}

	private static float easeInOut(float t) {
		t = Math.max(0f, Math.min(1f, t));
		return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
	}

	private boolean inside(float x, float y, float w, float h) {
		return mu >= x && mu < x + w && mv >= y && mv < y + h;
	}

	private float W() {
		return minecraft.width / unitPx;
	}

	private float H() {
		return minecraft.height / unitPx;
	}

	// ---------------------------------------------------------------- text

	private static VFont R() {
		return VFont.of(VFont.GEIST, 10.5f);
	}

	private static VFont S() {
		return VFont.of(VFont.GEIST, 9.5f);
	}

	private static VFont B() {
		return VFont.of(VFont.GEIST_BOLD, 10.5f);
	}

	private static VFont T() {
		return VFont.of(VFont.GEIST_BOLD, 13f);
	}

	private static VFont Mo() {
		return VFont.of(VFont.MONO, 8.5f);
	}

	/** Text vertically centred on {@code cy}. */
	private static float text(VFont f, String s, float x, float cy, int color, float a) {
		return f.draw(s, x, cy - f.capHeight() / 2f, Gfx.alpha(color, a));
	}

	private Hit hit(float top, float height, float x, float y, float w, float h, Runnable click) {
		float y0 = Math.max(y, top);
		float y1 = Math.min(y + h, top + height);
		Hit hit = new Hit(x, y0, w, Math.max(0f, y1 - y0), click);
		if (y1 > y0) {
			hits.add(hit);
		}
		return hit;
	}

	// ---------------------------------------------------------------- frame

	@Override
	public void render(int mouseX, int mouseY, float tickDelta) {
		long now = System.nanoTime();
		dt = lastNanos < 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		Window window = new Window(minecraft);
		int gs = window.getScale();
		unitPx = Math.max(1f, minecraft.height / REF_H);
		mu = mouseX * gs / unitPx;
		mv = mouseY * gs / unitPx;

		boolean hidden = !open || closing || moving != null && nearDrawer();
		openAnim = approach(openAnim, hidden ? 0f : 1f, dt / 0.30f);
		expandAnim = approach(expandAnim, expanded ? 1f : 0f, dt / 0.36f);
		trans = Math.min(1f, trans + dt / 0.32f);
		if (closing && openAnim <= 0f) {
			minecraft.openScreen(null);
			return;
		}

		// the HUD, editable (GUI units)
		float hudAlpha = 1f - easeInOut(expandAnim);
		Gfx.dev = gs;
		renderHud(mouseX, mouseY, hudAlpha);

		// the drawer (own units) - over the HUD's item icons, which wrote depth
		GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
		hits.clear();
		GlStateManager.pushMatrix();
		float k = unitPx / gs;
		GlStateManager.scalef(k, k, 1f);
		Gfx.dev = unitPx;
		try {
			renderDrawer();
			renderHandle();
			if (dragOut != null) {
				renderGhost();
			}
		} finally {
			GlStateManager.popMatrix();
			Gfx.noScissor();
			Gfx.dev = gs;
		}
	}

	private boolean nearDrawer() {
		int[] r = rects.get(moving);
		if (r == null) {
			return false;
		}
		Window window = new Window(minecraft);
		float right = (r[0] + r[2]) * window.getScale() / unitPx;
		return right > W() - M - DW - 30f;
	}

	// ---------------------------------------------------------------- HUD editing

	private void renderHud(int mouseX, int mouseY, float a) {
		rects.clear();
		if (a <= 0.02f) {
			return;
		}
		if (moving != null) {
			// centre guides while moving
			Gfx.rect(width / 2f, 0, 1f / Gfx.dev, height, 0x50FFFFFF);
			Gfx.rect(0, height / 2f, width, 1f / Gfx.dev, 0x50FFFFFF);
		}
		LegacyModule hover = null;
		for (LegacyModule m : Modules.all()) {
			if (!m.hud || !m.enabled()) {
				continue;
			}
			int[] r;
			try {
				// Measure first (nothing drawn), so an element sitting where the open drawer is (Target HUD's default
				// spot) can be shown just left of it while you edit instead of hidden behind the panel. Only the
				// preview moves; dragging it from there places it where you drop it.
				GlStateManager.colorMask(false, false, false, false);
				GlStateManager.depthMask(false);
				try {
					r = Modules.drawAt(minecraft, m, width, height, true);
				} finally {
					GlStateManager.colorMask(true, true, true, true);
					GlStateManager.depthMask(true);
				}
				int dx = m == moving ? 0 : drawerDodge(r);
				GlStateManager.pushMatrix();
				GlStateManager.translatef(dx, 0f, 0f);
				try {
					Modules.drawAt(minecraft, m, width, height, true);
				} finally {
					GlStateManager.popMatrix();
				}
				r = new int[] {r[0] + dx, r[1], r[2], r[3]};
			} catch (RuntimeException e) {
				continue;
			}
			if (r[2] <= 0 && r[3] <= 0) {
				continue;
			}
			int w = Math.max(r[2], 10);
			int h = Math.max(r[3], 9);
			int[] rect = {r[0], r[1], w, h};
			rects.put(m, rect);
			if (mouseX >= r[0] - 1 && mouseX < r[0] + w + 1 && mouseY >= r[1] - 1 && mouseY < r[1] + h + 1) {
				hover = m;
			}
		}
		Gfx.dev = new Window(minecraft).getScale();
		for (Map.Entry<LegacyModule, int[]> e : rects.entrySet()) {
			LegacyModule m = e.getKey();
			int[] r = e.getValue();
			boolean sel = m == selected || m == moving;
			boolean hov = m == hover;
			int c = sel ? 0xE6FFFFFF : hov ? 0x8CFFFFFF : 0x30FFFFFF;
			Gfx.stroke(r[0] - 2, r[1] - 2, r[2] + 4, r[3] + 4, 3f, 1f, Gfx.alpha(c, a));
			if (sel || hov) {
				// the corner handle scales
				Gfx.round(r[0] + r[2] - 1, r[1] + r[3] - 1, 4, 4, 1f, Gfx.alpha(0xFFFFFFFF, a));
			}
			if (sel) {
				selectionLabel(m, r, a);
			}
			if (m == dropOn && moving != null) {
				int accent = Gfx.alpha(HudKit.accent(), a);
				Gfx.stroke(r[0] - 3, r[1] - 3, r[2] + 6, r[3] + 6, 4f, 1.5f, accent);
				// where the dragged element goes in
				if (dropColumn) {
					Gfx.rect(r[0], dropBefore ? r[1] - 5 : r[1] + r[3] + 3, r[2], 2, accent);
				} else {
					Gfx.rect(dropBefore ? r[0] - 5 : r[0] + r[2] + 3, r[1], 2, r[3], accent);
				}
			}
		}
	}

	/** How far (GUI px, <= 0) to shift an element's editing preview so it clears the open drawer. */
	private int drawerDodge(int[] r) {
		if (openAnim <= 0.01f || expandAnim > 0.5f) {
			return 0;
		}
		Window window = new Window(minecraft);
		float drawerLeft = (W() - M - DW) * unitPx / window.getScale();
		float over = r[0] + r[2] + 6 - drawerLeft;
		if (over <= 0) {
			return 0;
		}
		float shift = Math.min(over, Math.max(0, r[0] - 4));
		return -Math.round(shift * easeInOut(openAnim));
	}

	private void selectionLabel(LegacyModule m, int[] r, float a) {
		VFont f = VFont.of(VFont.GEIST_BOLD, 7f);
		String name = (HudCards.isCard(m) ? "Card - right-click takes one out" : m.name) + "  " + Math.round(m.scale * 100) + "%";
		float tw = f.width(name) + 8f;
		float ly = r[1] - 15 < 0 ? r[1] + r[3] + 4 : r[1] - 15;
		Gfx.round(r[0] - 2, ly, tw, 11, 5.5f, Gfx.alpha(0xF0FFFFFF, a));
		f.draw(name, r[0] + 2, ly + (11 - f.capHeight()) / 2f, Gfx.alpha(0xFF141416, a));
	}


	/** Right click on a card: the element under the mouse leaves it and lands just below. */
	private void takeOut(int mouseX, int mouseY) {
		for (Map.Entry<LegacyModule, int[]> e : rects.entrySet()) {
			int[] r = e.getValue();
			if (HudCards.isCard(e.getKey()) && mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
				LegacyModule m = HudCards.memberAt(e.getKey(), mouseX - r[0], mouseY - r[1]);
				HudCards.leave(m, r[0] / (float) width, Math.min(0.95f, (r[1] + r[3] + 6) / (float) height));
				return;
			}
		}
	}

	private boolean hudPress(int mouseX, int mouseY) {
		if (expandAnim > 0.5f) {
			return false;
		}
		for (Map.Entry<LegacyModule, int[]> e : rects.entrySet()) {
			int[] r = e.getValue();
			// corner handle first (a little bigger than drawn)
			if (Math.abs(mouseX - (r[0] + r[2] + 1)) <= 3 && Math.abs(mouseY - (r[1] + r[3] + 1)) <= 3) {
				moving = e.getKey();
				selected = moving;
				scaling = true;
				scaleStart = moving.scale;
				grabX = r[0];
				grabY = r[1];
				pressX = mouseX;
				pressY = mouseY;
				moved = false;
				return true;
			}
		}
		for (Map.Entry<LegacyModule, int[]> e : rects.entrySet()) {
			int[] r = e.getValue();
			if (mouseX >= r[0] - 1 && mouseX < r[0] + r[2] + 1 && mouseY >= r[1] - 1 && mouseY < r[1] + r[3] + 1) {
				moving = e.getKey();
				scaling = false;
				grabX = mouseX - r[0];
				grabY = mouseY - r[1];
				pressX = mouseX;
				pressY = mouseY;
				moved = false;
				return true;
			}
		}
		return false;
	}

	private void hudDrag(int mouseX, int mouseY) {
		if (moving == null) {
			return;
		}
		if (Math.abs(mouseX - pressX) + Math.abs(mouseY - pressY) > 2) {
			moved = true;
		}
		if (!moved) {
			return;
		}
		int[] r = rects.get(moving);
		if (scaling) {
			if (r == null) {
				return;
			}
			float baseW = Math.max(4f, r[2] / moving.scale);
			float baseH = Math.max(4f, r[3] / moving.scale);
			float s = Math.max((mouseX - grabX) / baseW, (mouseY - grabY) / baseH);
			moving.scale = Math.round(Math.max(0.5f, Math.min(3f, s)) * 20f) / 20f;
			HudCards.sync(moving);
			return;
		}
		int w = r == null ? 10 : r[2];
		int h = r == null ? 9 : r[3];
		int x = Math.max(0, Math.min(width - w, mouseX - grabX));
		int y = Math.max(0, Math.min(height - h, mouseY - grabY));
		// snap to the centre lines
		if (Math.abs(x + w / 2 - width / 2) <= 3) {
			x = width / 2 - w / 2;
		}
		if (Math.abs(y + h / 2 - height / 2) <= 3) {
			y = height / 2 - h / 2;
		}
		moving.hx = x / (float) width;
		moving.hy = y / (float) height;
		HudCards.sync(moving);
		dropOn = null;
		for (Map.Entry<LegacyModule, int[]> e : rects.entrySet()) {
			int[] o = e.getValue();
			if (e.getKey() != moving && mouseX >= o[0] && mouseX < o[0] + o[2] && mouseY >= o[1] && mouseY < o[1] + o[3]) {
				dropOn = e.getKey();
				float dx = (mouseX - (o[0] + o[2] / 2f)) / o[2];
				float dy = (mouseY - (o[1] + o[3] / 2f)) / o[3];
				boolean card = HudCards.isCard(dropOn);
				dropColumn = card ? dropOn.cardColumn() : Math.abs(dy) > Math.abs(dx);
				dropBefore = dropColumn ? dy < 0 : dx < 0;
			}
		}
	}

	private void hudRelease() {
		if (moving == null) {
			return;
		}
		LegacyModule m = moving;
		boolean click = !moved;
		if (dropOn != null && moved && !scaling) {
			HudCards.join(dropOn, m, dropColumn, dropBefore);
		}
		dropOn = null;
		moving = null;
		scaling = false;
		Modules.saveSoon();
		if (click) {
			// a click opens its settings in the drawer
			selected = m;
			open = true;
			if (expanded) {
				setExpanded(false);
			}
			Page cur = page();
			if (cur.kind() != Kind.MODULE || cur.module() != m) {
				home();
				go(new Page(Kind.MODULE, catOf(m), m));
			}
		} else {
			selected = m;
		}
	}

	// ---------------------------------------------------------------- drawer frame

	private float[] panelRect() {
		float h = H() - 2 * M;
		return new float[] {W() - M - DW, M, DW, h};
	}

	private float[] fullRect() {
		float w = Math.min(W() - 60f, 800f);
		float h = Math.min(H() - 50f, 500f);
		return new float[] {(W() - w) / 2f, (H() - h) / 2f, w, h};
	}

	private void setExpanded(boolean full) {
		expanded = full;
		MenuPrefs.setFull(full);
		dropdown = null;
		if (full) {
			open = true;
			selected = null;
		} else {
			locker = false;
		}
	}

	private void setLocker(boolean on) {
		if (on) {
			LockerData.loadOwned();
		}
		locker = on;
		lockerAnim = 0f;
		dropdown = null;
		editing = null;
		listening = null;
		scroll.put(page(), 0f);
	}

	private void renderDrawer() {
		float o = ease(openAnim);
		if (o <= 0.01f) {
			return;
		}
		float e = easeInOut(expandAnim);
		float[] p = panelRect();
		float[] f = fullRect();
		// the panel slides in from the right; the full menu grows out of it
		float slide = (1f - o) * (DW + M + 20f);
		float x = lerp(p[0] + slide, f[0], e);
		float y = lerp(p[1], f[1], e);
		float w = lerp(p[2], f[2], e);
		float h = lerp(p[3], f[3], e);
		float a = Math.min(1f, o * 1.6f);
		if (e > 0.01f) {
			Gfx.rect(0, 0, W() + 1, H() + 1, Gfx.alpha(0x40000000, e * a));   // a light veil, never a black overlay
		}
		float rad = 18f + 6f * e;
		Gfx.round(x, y, w, h, rad, Gfx.alpha(Gfx.lerp(GLASS, GLASS_FULL, e), a));
		Gfx.stroke(x, y, w, h, rad, 1f / Gfx.dev, Gfx.alpha(0x24FFFFFF, a));
		Gfx.rect(x + rad, y, w - 2 * rad, 1f / Gfx.dev, Gfx.alpha(0x30FFFFFF, a));
		hits.add(new Hit(x, y, w, h, () -> {
		}));   // the glass eats clicks

		float pa = a * Math.max(0f, Math.min(1f, 1f - e * 2.2f));
		float fa = a * Math.max(0f, Math.min(1f, (e - 0.45f) * 2.2f));
		if (pa > 0.01f) {
			int n = hits.size();
			renderPanel(x, y, h, pa);
			if (expanded) {
				hits.subList(n, hits.size()).clear();
			}
		}
		if (fa > 0.01f) {
			int n = hits.size();
			renderFull(x, y, w, h, fa);
			if (!expanded) {
				hits.subList(n, hits.size()).clear();
			}
		}
		ddStart = -1;
		if (dropdown != null && dropdownAt != null) {
			ddStart = hits.size();
			renderDropdown(a);
		}
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	private void clip(float x, float y, float w, float h) {
		Gfx.scissorPx(Math.round(x * unitPx), Math.round(y * unitPx), Math.round(w * unitPx), Math.round(h * unitPx));
	}

	private void roundButton(String icon, float x, float y, float size, float a, Runnable click) {
		boolean hover = inside(x, y, size, size);
		Gfx.round(x, y, size, size, size / 2f, Gfx.alpha(hover ? 0x2EFFFFFF : 0x1AFFFFFF, a));
		float is = size * 0.55f;
		Icons.nav(icon, x + (size - is) / 2f, y + (size - is) / 2f, is, Gfx.alpha(WHITE, a));
		hits.add(new Hit(x, y, size, size, click));
	}

	private void logo(float x, float y, float size, float a) {
		Icons.draw("/assets/velo-client/textures/icon/logo.png", x, y, size, Gfx.alpha(WHITE, a));
	}

	private void renderPanel(float x, float y, float h, float a) {
		float hy = y + 14f;
		logo(x + PAD, hy - 4f, 20f, a);
		text(B(), "Velo", x + PAD + 26f, hy + 6f, WHITE, a);
		text(Mo(), "1.8.9", x + PAD + 30f + B().width("Velo"), hy + 6.5f, TEXT_3, a);
		float bx = x + DW - PAD - 22f;
		roundButton("d_collapse", bx, hy - 5f, 22f, a, () -> {
			open = false;
			dropdown = null;
		});
		roundButton("d_expand", bx - 26f, hy - 5f, 22f, a, () -> setExpanded(true));

		float cy = y + HEADER;
		float ch = h - HEADER - 8f;
		bodyTop = cy;
		bodyBottom = cy + ch;
		clip(x + 1f, cy, DW - 2f, ch);
		pages(x, DW, cy, ch, a, false);
		Gfx.noScissor();
	}

	/** The current page sliding in over the one before. */
	private void pages(float x, float pw, float top, float height, float a, boolean full) {
		float e = ease(trans);
		if (trans < 1f && fromPage != null) {
			float dir = transDir;
			int n = hits.size();
			renderAnyPage(fromPage, x - dir * e * 40f, pw, top, height, a * (1f - e), full);
			hits.subList(n, hits.size()).clear();
			renderAnyPage(page(), x + dir * (1f - e) * 40f, pw, top, height, a * e, full);
		} else {
			renderAnyPage(page(), x, pw, top, height, a, full);
		}
	}

	private void renderAnyPage(Page p, float x, float pw, float top, float height, float a, boolean full) {
		float s = Math.max(0f, Math.min(scroll.getOrDefault(p, 0f), scrollMax.getOrDefault(p, 0f)));
		scroll.put(p, s);
		float content;
		if (full && p.kind() != Kind.MODULE) {
			content = renderGrid(p, x, pw, top - s, top, height, a);
		} else {
			float inset = full ? Math.max(PAD, (pw - 460f) / 2f) : PAD;
			float y = top + 2f - s;
			content = switch (p.kind()) {
				case HOME -> renderHome(x + inset, y, pw - 2 * inset, top, height, a);
				case CATEGORY -> renderCategory(p, x + inset, y, pw - 2 * inset, top, height, a);
				case MODULE -> renderModule(p, x + inset, y, pw - 2 * inset, top, height, a);
			};
		}
		float max = Math.max(0f, content + 12f - height);
		scrollMax.put(p, max);
		if (max > 0f) {
			float bar = Math.max(24f, height * height / (height + max));
			float by = top + (height - bar) * (s / max);
			Gfx.round(x + pw - 5f, by, 2.5f, bar, 1.25f, Gfx.alpha(0x40FFFFFF, a));
		}
	}

	// ---------------------------------------------------------------- toggle, search, rows

	private void toggle(Object key, float x, float y, boolean on, float a, boolean big) {
		float t = animTo(key, on ? 1f : 0f, 14f);
		float w = big ? 30f : 26f;
		float h = big ? 17f : 15f;
		Gfx.round(x, y, w, h, h / 2f, Gfx.alpha(Gfx.lerp(0x33FFFFFF, ACC, t), a));
		float kn = h - 4f;
		float kx = x + 2f + (w - h) * t;
		Gfx.circle(kx + kn / 2f, y + 2f + kn / 2f + 0.5f, kn / 2f, Gfx.alpha(0x40000000, a));
		Gfx.circle(kx + kn / 2f, y + 2f + kn / 2f, kn / 2f, Gfx.alpha(Gfx.lerp(WHITE, ON_ACC, t), a));
	}

	private void renderSearch(float x, float y, float w, float h, float a) {
		boolean focused = editing == null && listening == null;
		Gfx.round(x, y, w, h, h / 2f, Gfx.alpha(search.length() > 0 ? 0x22FFFFFF : 0x16FFFFFF, a));
		if (search.length() > 0) {
			Gfx.stroke(x, y, w, h, h / 2f, 1f / Gfx.dev, Gfx.alpha(0x52FFFFFF, a));
		}
		Icons.nav("d_search", x + 9f, y + (h - 12f) / 2f, 12f, Gfx.alpha(TEXT_2, a));
		String q = search.toString();
		float tx = x + 27f;
		if (q.isEmpty()) {
			text(R(), "Search modules", tx, y + h / 2f, TEXT_3, a);
		} else {
			float tw = text(R(), R().fit(q, w - 50f), tx, y + h / 2f, WHITE, a);
			if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
				Gfx.rect(tx + tw + 1f, y + h / 2f - 5.5f, 1f, 11f, Gfx.alpha(WHITE, a));
			}
			roundButton("d_x", x + w - h + 3f, y + 3f, h - 6f, a, () -> search.setLength(0));
		}
	}

	private List<LegacyModule> found() {
		String q = search.toString().toLowerCase(Locale.ROOT);
		List<LegacyModule> found = new ArrayList<>();
		List<LegacyModule> all = new ArrayList<>(Modules.all());
		all.addAll(net.veloclient.legacy.feature.ModModule.list());
		for (LegacyModule m : all) {
			if (m.name.toLowerCase(Locale.ROOT).contains(q) || m.category.toLowerCase(Locale.ROOT).contains(q)
					|| m.description.toLowerCase(Locale.ROOT).contains(q)) {
				found.add(m);
			}
		}
		return found;
	}

	private float renderHome(float x, float y, float w, float top, float height, float a) {
		float y0 = y;
		renderSearch(x, y, w, 26f, a);
		y += 34f;
		if (search.length() > 0) {
			List<LegacyModule> found = found();
			text(S(), found.isEmpty() ? "Nothing found" : "Results", x + 4f, y + 4f, TEXT_3, a);
			y += 14f;
			for (LegacyModule m : found) {
				y = moduleRow(m, x, y, w, top, height, a, false);
			}
			return y - y0;
		}
		text(S(), "Pinned", x + 4f, y + 4f, TEXT_3, a);
		y += 14f;
		List<LegacyModule> pins = new ArrayList<>();
		for (String id : MenuPrefs.pinned()) {
			LegacyModule m = Modules.find(id);
			if (m != null) {
				pins.add(m);
			}
		}
		if (pins.isEmpty()) {
			text(S(), "Pin modules from any category.", x + 4f, y + 9f, TEXT_3, a);
			y += 22f;
		}
		for (LegacyModule m : pins) {
			y = moduleRow(m, x, y, w, top, height, a, true);
		}
		y += 6f;
		Gfx.rect(x + 4f, y, w - 8f, 1f / Gfx.dev, Gfx.alpha(0x1AFFFFFF, a));
		y += 8f;
		for (Cat cat : CATS) {
			int count = modules(cat).size();
			if (count == 0) {
				continue;
			}
			boolean hover = inside(x, y, w, ROW) && mv >= top && mv < top + height;
			if (hover) {
				Gfx.round(x, y, w, ROW, 9f, Gfx.alpha(HOVER, a));
			}
			Icons.nav(cat.icon(), x + 8f, y + 6f, 14f, Gfx.alpha(WHITE, a));
			text(R(), cat.name(), x + 30f, y + ROW / 2f, WHITE, a);
			String n = String.valueOf(count);
			text(Mo(), n, x + w - 26f - Mo().width(n), y + ROW / 2f, TEXT_3, a);
			Icons.nav("d_chev_r", x + w - 20f, y + 7f, 12f, Gfx.alpha(TEXT_3, a));
			Cat target = cat;
			hit(top, height, x, y, w, ROW, () -> go(new Page(Kind.CATEGORY, target, null)));
			y += ROW;
		}
		y += 10f;
		text(S(), "Features", x + 4f, y + 4f, TEXT_3, a);
		y += 14f;
		// Locker: cloaks, wings and the rest of your cosmetics
		boolean hover = inside(x, y, w, 40f) && mv >= top && mv < top + height;
		Gfx.round(x, y, w, 40f, 12f, Gfx.alpha(hover ? 0x22FFFFFF : 0x10FFFFFF, a));
		Gfx.round(x + 8f, y + 8f, 24f, 24f, 8f, Gfx.alpha(0x1FFFFFFF, a));
		Icons.nav("d_shirt", x + 13f, y + 13f, 14f, Gfx.alpha(WHITE, a));
		text(B(), "Locker", x + 42f, y + 14f, WHITE, a);
		text(S(), "Cloaks, wings and kill effects", x + 42f, y + 27f, TEXT_3, a);
		hit(top, height, x, y, w, 40f, () -> {
			setExpanded(true);
			setLocker(true);
		});
		y += 48f;
		int waiting = Social.waiting();
		y = featureRow("d_users", "Friends", waiting > 0 ? waiting + " new" : "Chat, parties and who's online",
				() -> minecraft.openScreen(new FriendsScreen(this)), x, y, w, top, height, a);
		y = featureRow("d_bag", "Store", "Cloaks, wings and more", () -> minecraft.openScreen(new StoreScreen(this)), x, y, w, top, height, a);
		y = featureRow("d_video", "Clips", "Instant replay and your saved clips", () -> minecraft.openScreen(new ClipsScreen(this)), x, y, w, top, height, a);
		return y - y0;
	}

	private float featureRow(String icon, String name, String about, Runnable open, float x, float y, float w, float top, float height, float a) {
		boolean hover = inside(x, y, w, 40f) && mv >= top && mv < top + height;
		Gfx.round(x, y, w, 40f, 12f, Gfx.alpha(hover ? 0x22FFFFFF : 0x10FFFFFF, a));
		Gfx.round(x + 8f, y + 8f, 24f, 24f, 8f, Gfx.alpha(0x1FFFFFFF, a));
		Icons.nav(icon, x + 13f, y + 13f, 14f, Gfx.alpha(WHITE, a));
		text(B(), name, x + 42f, y + 14f, WHITE, a);
		text(S(), about, x + 42f, y + 27f, TEXT_3, a);
		hit(top, height, x, y, w, 40f, open);
		return y + 48f;
	}

	private float backButton(String label, float x, float y, float top, float height, float a) {
		float bw = R().width(label) + 24f;
		boolean hover = inside(x, y, bw, 20f);
		if (hover) {
			Gfx.round(x, y, bw, 20f, 10f, Gfx.alpha(HOVER, a));
		}
		Icons.nav("d_chev_l", x + 4f, y + 4f, 12f, Gfx.alpha(TEXT_2, a));
		text(R(), label, x + 18f, y + 10f, TEXT_2, a);
		hit(top, height, x, y, bw, 20f, this::back);
		return y + 26f;
	}

	private float renderCategory(Page p, float x, float y, float w, float top, float height, float a) {
		float y0 = y;
		y = backButton("Home", x, y, top, height, a);
		text(T(), p.cat().name(), x + 4f, y + 6f, WHITE, a);
		y += 20f;
		for (LegacyModule m : modules(p.cat())) {
			y = moduleRow(m, x, y, w, top, height, a, false);
		}
		return y - y0;
	}

	/** (grip for HUD modules) icon, name, pin, switch; clicking the name opens its settings. */
	private float moduleRow(LegacyModule m, float x, float y, float w, float top, float height, float a, boolean pinnedList) {
		if (y + ROW <= top || y >= top + height) {
			return y + ROW;
		}
		boolean hover = inside(x, y, w, ROW) && mv >= top && mv < top + height;
		if (hover) {
			Gfx.round(x, y, w, ROW, 9f, Gfx.alpha(HOVER, a));
		}
		float ix = x + 6f;
		if (m.hud && !pinnedList) {
			Icons.nav("d_grip", x + 1f, y + 7f, 12f, Gfx.alpha(hover ? TEXT_2 : TEXT_3, a));
			Hit grip = hit(top, height, x, y, 14f, ROW, null);
			grip.grip = m;
			ix = x + 15f;
		}
		Icons.module(m.id, ix, y + 6f, 14f, Gfx.alpha(m.enabled() ? WHITE : TEXT_2, a));
		float nameX = ix + 22f;
		float sx = x + w - 6f - 26f;
		float px = sx - 24f;
		text(R(), R().fit(m.name, px - nameX - 4f), nameX, y + ROW / 2f, WHITE, a);
		boolean pinned = MenuPrefs.isPinned(m.id);
		boolean pinHover = inside(px, y + 4f, 20f, 18f);
		if (pinned || hover) {
			Icons.nav(pinned ? "d_pin_on" : "d_pin", px + 3f, y + 6.5f, 13f, Gfx.alpha(pinned ? (pinHover ? TEXT_2 : WHITE) : pinHover ? WHITE : TEXT_3, a));
		}
		toggle("row:" + m.id, sx, y + 5.5f, m.enabled(), a, false);
		hit(top, height, x + 14f, y, px - x - 14f, ROW, () -> go(new Page(Kind.MODULE, catOf(m), m)));
		hit(top, height, px, y, 22f, ROW, () -> MenuPrefs.setPinned(m.id, !pinned));
		hit(top, height, sx - 2f, y, 30f, ROW, () -> m.setEnabled(!m.enabled()));
		return y + ROW;
	}

	// ---------------------------------------------------------------- module page

	private List<Setting> shown(LegacyModule m) {
		List<Setting> out = new ArrayList<>();
		for (Setting s : m.settings) {
			if (s.visible.getAsBoolean()) {
				out.add(s);
			}
		}
		return out;
	}

	private float renderModule(Page p, float x, float y, float w, float top, float height, float a) {
		LegacyModule m = p.module();
		float y0 = y;
		y = backButton(stack.size() > 2 ? p.cat().name() : "Home", x, y, top, height, a);
		boolean on = m.enabled();
		Gfx.round(x, y, 34f, 34f, 11f, Gfx.alpha(on ? ACC : 0x1FFFFFFF, a));
		Icons.module(m.id, x + 8f, y + 8f, 18f, Gfx.alpha(on ? ON_ACC : WHITE, a));
		text(T(), T().fit(m.name, w - 90f), x + 44f, y + 8f, WHITE, a);
		List<String> desc = S().wrap(m.description, w - 90f, 5);
		for (int i = 0; i < desc.size(); i++) {
			text(S(), desc.get(i), x + 44f, y + 22f + i * 12f, TEXT_3, a);
		}
		toggle("mod:" + m.id, x + w - 32f, y + 8f, on, a, true);
		hit(top, height, x + w - 36f, y + 2f, 36f, 28f, () -> m.setEnabled(!m.enabled()));
		y += Math.max(44f, 24f + desc.size() * 12f) + 6f;

		List<Setting> fields = shown(m);
		if (fields.isEmpty()) {
			text(S(), "No settings - just switch it on or off.", x + 4f, y + 8f, TEXT_3, a);
			y += 22f;
		}
		// one glass card per group
		List<String> titles = new ArrayList<>();
		List<List<Setting>> groups = new ArrayList<>();
		for (Setting s : fields) {
			String g = s.group == null ? "Settings" : s.group;
			int i = titles.indexOf(g);
			if (i < 0) {
				titles.add(g);
				groups.add(new ArrayList<>());
				i = titles.size() - 1;
			}
			groups.get(i).add(s);
		}
		for (int g = 0; g < groups.size(); g++) {
			float inner = w - 20f;
			float ch = 24f;
			for (Setting s : groups.get(g)) {
				ch += fieldHeight(s, inner) + 8f;
			}
			ch += 2f;
			Gfx.round(x, y, w, ch, 12f, Gfx.alpha(CARD, a));
			Gfx.stroke(x, y, w, ch, 12f, 1f / Gfx.dev, Gfx.alpha(0x0FFFFFFF, a));
			text(Mo(), titles.get(g).toUpperCase(Locale.ROOT), x + 10f, y + 12f, TEXT_3, a);
			float fy = y + 24f;
			boolean first = true;
			for (Setting s : groups.get(g)) {
				if (!first) {
					Gfx.rect(x + 10f, fy - 4.5f, w - 20f, 1f / Gfx.dev, Gfx.alpha(0x0DFFFFFF, a));
				}
				first = false;
				renderField(m, s, x + 10f, fy, inner, top, height, a);
				fy += fieldHeight(s, inner) + 8f;
			}
			y += ch + 8f;
		}
		float[] at = {y};
		m.actions((label, run) -> at[0] = wideButton("d_layout", label, x, at[0], w, top, height, a, run));
		y = at[0];
		if (m.hud) {
			LegacyModule style = Modules.find("hud-style");
			if (style != null && style != m) {
				y = wideButton("d_sliders", "HUD style", x, y, w, top, height, a, () -> go(new Page(Kind.MODULE, catOf(style), style)));
			}
			y = wideButton("d_reset", "Reset position", x, y, w, top, height, a, m::resetPosition);
		}
		return y - y0;
	}

	private float wideButton(String icon, String label, float x, float y, float w, float top, float height, float a, Runnable action) {
		boolean hover = inside(x, y, w, 26f) && mv >= top && mv < top + height;
		Gfx.round(x, y, w, 26f, 13f, Gfx.alpha(hover ? 0x22FFFFFF : 0x12FFFFFF, a));
		float tw = R().width(label);
		float tx = x + (w - tw - 18f) / 2f;
		Icons.nav(icon, tx, y + 7f, 12f, Gfx.alpha(TEXT_2, a));
		text(R(), label, tx + 18f, y + 13f, WHITE, a);
		hit(top, height, x, y, w, 26f, action);
		return y + 32f;
	}

	private boolean segmented(Setting.Choice c, float w) {
		if (c.options.size() > 4) {
			return false;
		}
		float each = w / c.options.size();
		for (String o : c.options) {
			if (B().width(o) > each - 10f) {
				return false;
			}
		}
		return true;
	}

	private float fieldHeight(Setting s, float w) {
		if (s instanceof Setting.Slider) {
			return 30f;
		}
		if (s instanceof Setting.Choice c) {
			return segmented(c, w) ? 36f : 20f;
		}
		if (s instanceof Setting.Color) {
			return 36f;
		}
		if (s instanceof Setting.Text) {
			return 38f;
		}
		return 20f;
	}

	private void renderField(LegacyModule m, Setting f, float x, float y, float w, float top, float height, float a) {
		if (y + fieldHeight(f, w) < top || y > top + height) {
			return;
		}
		String label = R().fit(f.name, w * 0.62f);
		if (f instanceof Setting.Toggle t) {
			text(R(), label, x, y + 10f, TEXT_1, a);
			toggle("f:" + m.id + ":" + f.name, x + w - 26f, y + 2.5f, t.value, a, false);
			hit(top, height, x, y, w, 20f, () -> {
				t.value = !t.value;
				Modules.saveSoon();
			});
		} else if (f instanceof Setting.Slider s) {
			double frac = s.max > s.min ? (s.value - s.min) / (s.max - s.min) : 0;
			text(R(), label, x, y + 5f, TEXT_1, a);
			String val = s.shown();
			float vw = Mo().width(val) + 10f;
			Gfx.round(x + w - vw, y - 1.5f, vw, 13f, 6.5f, Gfx.alpha(0x1AFFFFFF, a));
			text(Mo(), val, x + w - vw + 5f, y + 5f, WHITE, a);
			float ty = y + 20f;
			float kw = w - 12f;
			float kx0 = x + 6f;
			Gfx.round(kx0, ty, kw, 4f, 2f, Gfx.alpha(0x24FFFFFF, a));
			Gfx.round(kx0, ty, (float) Math.max(4f, kw * frac), 4f, 2f, Gfx.alpha(ACC, a));
			float knobX = kx0 + (float) (kw * frac);
			boolean held = sliding != null && sliding.trackX == kx0 && sliding.y <= ty && sliding.y + sliding.h >= ty;
			boolean over = inside(x - 4f, ty - 8f, w + 8f, 20f);
			float kr = 5.5f + animTo("knob:" + m.id + f.name, held ? 1.5f : over ? 0.8f : 0f, 14f);
			Gfx.circle(knobX, ty + 2.6f, kr + 0.5f, Gfx.alpha(0x55000000, a));
			Gfx.circle(knobX, ty + 2f, kr, Gfx.alpha(WHITE, a));
			Hit h = hit(top, height, x - 4f, ty - 8f, w + 8f, 20f, null);
			h.trackX = kx0;
			h.trackW = kw;
			h.slide = t -> s.set(s.min + Math.max(0, Math.min(1, t)) * (s.max - s.min));
		} else if (f instanceof Setting.Choice c) {
			if (segmented(c, w)) {
				text(R(), label, x, y + 5f, TEXT_1, a);
				float sy = y + 13f;
				Gfx.round(x, sy, w, 22f, 11f, Gfx.alpha(0x33000000, a));
				float each = w / c.options.size();
				int idx = Math.max(0, c.options.indexOf(c.value));
				float pos = animTo("seg:" + m.id + ":" + f.name, idx, 12f);
				Gfx.round(x + 2f + pos * each, sy + 2f, each - 4f, 18f, 9f, Gfx.alpha(ACC, a));
				for (int i = 0; i < c.options.size(); i++) {
					String o = c.options.get(i);
					boolean sel = i == idx;
					text(B(), o, x + i * each + (each - B().width(o)) / 2f, sy + 11f, sel ? ON_ACC : TEXT_2, a);
					hits.add(new Hit(x + i * each, Math.max(sy, top), each, 22f, () -> {
						c.set(o);
						Modules.saveSoon();
					}));
				}
			} else {
				text(R(), label, x, y + 10f, TEXT_1, a);
				String vt = B().fit(c.value, w * 0.4f);
				float bw = B().width(vt) + 26f;
				float bx = x + w - bw;
				boolean hover = inside(bx, y, bw, 20f);
				Gfx.round(bx, y, bw, 20f, 10f, Gfx.alpha(dropdown == c ? 0x30FFFFFF : hover ? 0x24FFFFFF : 0x14FFFFFF, a));
				text(B(), vt, bx + 9f, y + 10f, WHITE, a);
				Icons.nav("d_chev_d", bx + bw - 15f, y + 5f, 10f, Gfx.alpha(TEXT_2, a));
				hit(top, height, bx, y, bw, 20f, () -> {
					dropdown = dropdown == c ? null : c;
					dropdownAt = new float[] {bx + bw, y + 22f};
				});
			}
		} else if (f instanceof Setting.Color col) {
			int argb = col.value;
			text(R(), label, x, y + 5f, TEXT_1, a);
			String hex = String.format("#%06X", argb & 0xFFFFFF);
			text(Mo(), hex, x + w - Mo().width(hex), y + 5f, TEXT_3, a);
			float sy = y + 25f;
			float step = Math.min(21f, (w - 16f) / (SWATCHES.length - 1));
			for (int i = 0; i < SWATCHES.length; i++) {
				int sw = SWATCHES[i];
				float cx = x + 8f + i * step;
				boolean sel = (sw & 0xFFFFFF) == (argb & 0xFFFFFF);
				boolean hover = inside(cx - 9f, sy - 9f, 18f, 18f);
				if (sel || hover) {
					Gfx.circle(cx, sy, 9f, Gfx.alpha(sel ? WHITE : 0x66FFFFFF, a));
					Gfx.circle(cx, sy, 7.5f, Gfx.alpha(0xFF1A1A1E, a));
				}
				Gfx.circle(cx, sy, sel || hover ? 6f : 7f, Gfx.alpha(sw | 0xFF000000, a));
				hit(top, height, cx - 9f, sy - 9f, 18f, 18f, () -> {
					col.value = (argb & 0xFF000000) | (sw & 0xFFFFFF);
					if ((col.value >>> 24) == 0) {
						col.value |= 0xFF000000;
					}
					Modules.saveSoon();
				});
			}
		} else if (f instanceof Setting.Text t) {
			text(R(), label, x, y + 5f, TEXT_1, a);
			boolean focus = editing == t;
			float by = y + 14f;
			Gfx.round(x, by, w, 22f, 8f, Gfx.alpha(focus ? 0x26FFFFFF : 0x14FFFFFF, a));
			if (focus) {
				Gfx.stroke(x, by, w, 22f, 8f, 1f / Gfx.dev, Gfx.alpha(0x66FFFFFF, a));
			}
			String shownText = t.value.isEmpty() && !focus ? "Click to type" : t.value;
			VFont fo = R();
			String visible = shownText;
			while (fo.width(visible) > w - 16f && visible.length() > 1) {
				visible = visible.substring(1);
			}
			float tw = text(fo, visible, x + 8f, by + 11f, t.value.isEmpty() && !focus ? TEXT_3 : WHITE, a);
			if (focus && (System.currentTimeMillis() / 500) % 2 == 0) {
				Gfx.rect(x + 9f + tw, by + 5.5f, 1f, 11f, Gfx.alpha(WHITE, a));
			}
			hit(top, height, x, by, w, 22f, () -> {
				editing = editing == t ? null : t;
				listening = null;
			});
		} else if (f instanceof Setting.Key k) {
			text(R(), label, x, y + 10f, TEXT_1, a);
			boolean on = listening == k;
			String kt = on ? "Press a key…" : k.shown();
			float bw = Math.max(34f, B().width(kt) + 18f);
			float bx = x + w - bw;
			Gfx.round(bx, y, bw, 20f, 6f, Gfx.alpha(on ? ACC : 0x1FFFFFFF, a));
			Gfx.rect(bx + 3f, y + 18f, bw - 6f, 1f, Gfx.alpha(on ? 0x00000000 : 0x20FFFFFF, a));
			text(B(), kt, bx + (bw - B().width(kt)) / 2f, y + 10f, on ? ON_ACC : WHITE, a);
			hit(top, height, bx, y, bw, 20f, () -> {
				listening = listening == k ? null : k;
				editing = null;
			});
		}
	}

	private void renderDropdown(float a) {
		Setting.Choice c = dropdown;
		float w = 40f;
		for (String o : c.options) {
			w = Math.max(w, B().width(o) + 34f);
		}
		float h = c.options.size() * 22f + 8f;
		float x = dropdownAt[0] - w;
		float y = Math.min(dropdownAt[1], H() - h - 6f);
		Gfx.round(x, y, w, h, 12f, Gfx.alpha(0xF5202024, a));
		Gfx.stroke(x, y, w, h, 12f, 1f / Gfx.dev, Gfx.alpha(0x26FFFFFF, a));
		float ry = y + 4f;
		for (String o : c.options) {
			boolean hover = inside(x + 4f, ry, w - 8f, 22f);
			if (hover) {
				Gfx.round(x + 4f, ry, w - 8f, 22f, 8f, Gfx.alpha(0x1AFFFFFF, a));
			}
			text(B(), o, x + 12f, ry + 11f, WHITE, a);
			if (o.equals(c.value)) {
				Icons.nav("d_check", x + w - 22f, ry + 5f, 12f, Gfx.alpha(WHITE, a));
			}
			hits.add(new Hit(x + 4f, ry, w - 8f, 22f, () -> {
				c.set(o);
				dropdown = null;
				Modules.saveSoon();
			}));
			ry += 22f;
		}
	}

	// ---------------------------------------------------------------- full menu

	private int tab;

	private void renderFull(float x, float y, float w, float h, float a) {
		float rowTop = y + 18f;
		logo(x + 22f, rowTop, 26f, a);
		float sb = x + w - 22f - 26f;
		roundButton("d_shrink", sb, rowTop, 26f, a, () -> setExpanded(false));
		lockerAnim = Math.min(1f, lockerAnim + dt / 0.32f);
		float in = ease(lockerAnim);
		float top = rowTop + 26f + 16f;
		float bottom = y + h - 60f;
		bodyTop = top;
		bodyBottom = bottom;
		if (locker) {
			renderLocker(x, w, rowTop, sb, top, bottom, a * in, (1f - in) * 40f);
		} else {
			renderModules(x, w, rowTop, sb, top, bottom, a * in, -(1f - in) * 40f);
		}

		// footer: Edit HUD (back to the panel, which slides away for room) and the Locker
		float fy = y + h - 46f;
		String eh = "Edit HUD";
		float ew = B().width(eh) + 46f;
		boolean eHover = inside(x + 22f, fy, ew, 32f);
		Gfx.round(x + 22f, fy, ew, 32f, 16f, Gfx.alpha(eHover ? 0xFFEBEBEB : ACC, a));
		Icons.nav("d_layout", x + 36f, fy + 9f, 14f, Gfx.alpha(ON_ACC, a));
		text(B(), eh, x + 56f, fy + 16f, ON_ACC, a);
		hits.add(new Hit(x + 22f, fy, ew, 32f, () -> {
			setExpanded(false);
			open = false;
		}));
		// bottom right: the Locker, or back to the modules
		float lx = x + w - 22f - 32f;
		boolean lHover = inside(lx, fy, 32f, 32f);
		Gfx.round(lx, fy, 32f, 32f, 16f, Gfx.alpha(lHover ? 0x2EFFFFFF : 0x16FFFFFF, a));
		Icons.nav(locker ? "d_grid" : "d_shirt", lx + 8.5f, fy + 8.5f, 15f, Gfx.alpha(WHITE, a));
		hits.add(new Hit(lx, fy, 32f, 32f, () -> setLocker(!locker)));
		float fx = lx - 40f;
		for (int i = 0; i < 3; i++) {
			boolean store = i == 0;
			boolean friends = i == 1;
			float bx = fx - i * 40f;
			boolean over = inside(bx, fy, 32f, 32f);
			Gfx.round(bx, fy, 32f, 32f, 16f, Gfx.alpha(over ? 0x2EFFFFFF : 0x16FFFFFF, a));
			Icons.nav(store ? "d_bag" : friends ? "d_users" : "d_video", bx + 8.5f, fy + 8.5f, 15f, Gfx.alpha(WHITE, a));
			if (friends && Social.waiting() > 0) {
				Gfx.circle(bx + 27f, fy + 5f, 4f, Gfx.alpha(RED, a));
			}
			hits.add(new Hit(bx, fy, 32f, 32f, () -> minecraft.openScreen(store ? new StoreScreen(this) : friends ? new FriendsScreen(this) : new ClipsScreen(this))));
			if (over) {
				String tip = store ? "Store" : friends ? "Friends" : "Clips";
				float tw = B().width(tip) + 14f;
				Gfx.round(bx + 16f - tw / 2f, fy - 22f, tw, 16f, 8f, Gfx.alpha(WHITE, a));
				text(B(), tip, bx + 16f - tw / 2f + 7f, fy - 14f, 0xFF141416, a);
			}
		}
		if (lHover) {
			String tip = locker ? "Modules" : "Locker";
			float tw = B().width(tip) + 14f;
			Gfx.round(lx + 32f - tw, fy - 22f, tw, 16f, 8f, Gfx.alpha(WHITE, a));
			text(B(), tip, lx + 32f - tw + 7f, fy - 14f, 0xFF141416, a);
		}
	}

	/** The pill bar in the header; the red pill glides to the active one. */
	private void pills(String[] labels, float px, float rowTop, float maxRight, int active, String key, java.util.function.IntConsumer pick, float a) {
		float pad = 22f;
		float total;
		while (true) {
			total = 8f;
			for (String l : labels) {
				total += B().width(l) + pad;
			}
			if (px + total <= maxRight || pad <= 12f) {
				break;
			}
			pad -= 2f;
		}
		Gfx.round(px, rowTop, total, 26f, 13f, Gfx.alpha(0x47000000, a));
		float cx = px + 4f;
		float[] xs = new float[labels.length];
		float[] ws = new float[labels.length];
		for (int i = 0; i < labels.length; i++) {
			ws[i] = B().width(labels[i]) + pad;
			xs[i] = cx;
			cx += ws[i];
		}
		float ax = animTo(key + "X", xs[active], 14f);
		float aw = animTo(key + "W", ws[active], 14f);
		Gfx.round(ax, rowTop + 3f, aw, 20f, 10f, Gfx.alpha(ACC, a));
		for (int i = 0; i < labels.length; i++) {
			boolean on = i == active;
			boolean hover = !on && inside(xs[i], rowTop, ws[i], 26f);
			text(B(), labels[i], xs[i] + pad / 2f, rowTop + 13f, on ? ON_ACC : hover ? WHITE : TEXT_2, a);
			int t = i;
			hits.add(new Hit(xs[i], rowTop, ws[i], 26f, () -> pick.accept(t)));
		}
	}

	private void renderModules(float x, float w, float rowTop, float sb, float top, float bottom, float a, float slide) {
		// pills: All + categories, then the search field
		String[] labels = new String[CATS.length + 1];
		labels[0] = "All";
		for (int i = 0; i < CATS.length; i++) {
			labels[i + 1] = CATS[i].name();
		}
		float px = x + 60f;
		float total = 8f;
		for (String l : labels) {
			total += B().width(l) + 22f;
		}
		float searchW = Math.max(80f, Math.min(200f, sb - 10f - (px + total) - 10f));
		renderSearch(sb - 10f - searchW, rowTop, searchW, 26f, a);
		pills(labels, px, rowTop, sb - 10f - searchW - 10f, search.length() > 0 ? 0 : tab, "pill", this::showTab, a);
		clip(x + 1f, top - 6f, w - 2f, bottom - top + 6f);
		pages(x + slide, w, top, bottom - top, a, true);
		Gfx.noScissor();
	}

	// ---------------------------------------------------------------- locker

	/** Cloaks and wings are seen from behind, everything else from the front. */
	private static float facing(LockerData.Kind kind) {
		return kind == LockerData.Kind.CLOAKS || kind == LockerData.Kind.WINGS ? 160f : 20f;
	}

	private void renderLocker(float x, float w, float rowTop, float sb, float top, float bottom, float a, float slide) {
		LockerData.Kind[] kinds = LockerData.Kind.values();
		String[] labels = new String[kinds.length];
		for (int i = 0; i < kinds.length; i++) {
			labels[i] = kinds[i].title;
		}
		pills(labels, x + 60f, rowTop, sb - 10f, lockerKind.ordinal(), "lockerPill", i -> {
			lockerKind = kinds[i];
			spin = facing(lockerKind);
			scroll.put(page(), 0f);
		}, a);

		String uuid = Capes.ownUuid();
		if (uuid == null) {
			text(R(), "Sign in with a Minecraft account to use the Locker.", x + 24f + slide, top + 12f, TEXT_2, a);
			return;
		}

		// left: you, drag to turn
		float viewW = Math.min(230f, w * 0.32f);
		float vx = x + 22f + slide;
		float vh = bottom - top;
		Gfx.round(vx, top, viewW, vh, 18f, Gfx.alpha(0x12FFFFFF, a));
		Gfx.stroke(vx, top, viewW, vh, 18f, 1f / Gfx.dev, Gfx.alpha(0x17FFFFFF, a));
		String turn = "Drag to turn";
		text(S(), turn, vx + (viewW - S().width(turn)) / 2f, bottom - 12f, TEXT_3, a);
		if (a > 0.5f) {
			PlayerPreview.draw(minecraft, vx + viewW / 2f, bottom - 30f, Math.min((vh - 60f) / 2.1f, viewW / 1.8f), spin);
		}
		Hit turnHit = new Hit(vx, top, viewW, vh, null);
		turnHit.spin = true;
		hits.add(turnHit);

		// right: what you can put on
		float gx = vx + viewW + 14f;
		float gw = x + w - 22f + slide - gx;
		List<LockerData.Entry> list = LockerData.list(lockerKind, uuid);
		float gap = 10f;
		int cols = Math.max(2, (int) ((gw + gap) / (104f + gap)));
		float cw = (gw - gap * (cols - 1)) / cols;
		float ch = 112f;
		Page p = page();
		float content = ((list.size() + cols - 1) / cols) * (ch + gap) + (list.size() <= 1 ? 24f : 0f);
		float max = Math.max(0f, content - (bottom - top));
		float s = Math.max(0f, Math.min(scroll.getOrDefault(p, 0f), max));
		scroll.put(p, s);
		scrollMax.put(p, max);
		clip(x + 1f, top, w - 2f, bottom - top);
		for (int i = 0; i < list.size(); i++) {
			float cx = gx + (i % cols) * (cw + gap);
			float cy = top + (i / cols) * (ch + gap) - s;
			if (cy + ch < top || cy > bottom) {
				continue;
			}
			lockerCard(list.get(i), uuid, cx, cy, cw, ch, top, bottom - top, a);
		}
		if (list.size() <= 1) {
			String hint = LockerData.loading() ? "Loading your Store items..." : "Nothing here yet. Have a look in the Store.";
			text(R(), S().fit(hint, gw), gx + 2f, top + ((list.size() + cols - 1) / cols) * (ch + gap) + 6f - s, TEXT_3, a);
		}
		Gfx.noScissor();
	}

	private void lockerCard(LockerData.Entry e, String uuid, float x, float y, float w, float h, float top, float height, float a) {
		LockerData.Kind kind = lockerKind;
		boolean hover = inside(x, y, w, h) && mv >= top && mv < top + height;
		float ht = animTo("locker:" + kind + e.id(), hover ? 1f : 0f, 12f);
		float on = animTo("worn:" + kind + e.id(), e.worn() ? 1f : 0f, 10f);
		Gfx.round(x, y, w, h, 18f, Gfx.alpha(Gfx.lerp(0x12FFFFFF, 0x1FFFFFFF, ht), a));
		Gfx.stroke(x, y, w, h, 18f, 1f / Gfx.dev, Gfx.alpha(0x17FFFFFF, a));
		if (on > 0.01f) {
			Gfx.round(x, y, w, h, 18f, Gfx.alpha(0x30E5424A, a * on));
			Gfx.stroke(x, y, w, h, 18f, 1.4f, Gfx.alpha(ACC, a * on));
		}
		float mid = x + w / 2f;
		if (e.art() != null) {
			// the front of the cloak, 10 x 16 cape pixels
			minecraft.getTextureManager().bind(e.art());
			GlStateManager.enableBlend();
			GlStateManager.enableTexture();
			GlStateManager.color4f(1f, 1f, 1f, a);
			GlStateManager.pushMatrix();
			GlStateManager.translatef(mid - 20f, y + 12f, 0f);
			GlStateManager.scalef(4f, 4f, 1f);
			GuiElement.drawTexture(0, 0, 1f, 1f, 10, 16, 10, 16, 64f, 32f);
			GlStateManager.popMatrix();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		} else {
			Icons.nav(e.id() == null ? "d_x" : kind.icon, mid - 17f, y + 27f, 34f, Gfx.alpha(e.worn() ? WHITE : TEXT_2, a));
		}
		String name = B().fit(e.name(), w - 14f);
		text(B(), name, mid - B().width(name) / 2f, y + h - 24f, e.worn() ? WHITE : TEXT_2, a);
		if (e.worn()) {
			text(Mo(), "WORN", mid - Mo().width("WORN") / 2f, y + h - 11f, TEXT_3, a);
		}
		hit(top, height, x, y, w, h, () -> LockerData.pick(kind, uuid, e));
	}

	private void showTab(int t) {
		search.setLength(0);
		if (page().kind() != Kind.MODULE && t == tab) {
			return;
		}
		fromPage = page();
		transDir = t >= tab ? 1 : -1;
		tab = t;
		stack.subList(1, stack.size()).clear();
		if (t > 0) {
			stack.add(new Page(Kind.CATEGORY, CATS[t - 1], null));
		}
		trans = 0f;
		dropdown = null;
		scroll.put(page(), 0f);
	}

	/** Module cards: icon tile, switch, name, a line about it, grouped by category on All. */
	private float renderGrid(Page p, float x, float pw, float y, float top, float height, float a) {
		float y0 = y;
		float gx = x + 22f;
		float gw = pw - 44f;
		int cols = gw >= 700f ? 4 : 3;
		float gap = 12f;
		float cw = (gw - gap * (cols - 1)) / cols;
		float ch = 82f;
		List<String> titles = new ArrayList<>();
		List<List<LegacyModule>> groups = new ArrayList<>();
		if (search.length() > 0) {
			titles.add("Results");
			groups.add(found());
		} else if (p.kind() == Kind.CATEGORY) {
			titles.add(null);
			groups.add(modules(p.cat()));
		} else {
			for (Cat c : CATS) {
				List<LegacyModule> l = modules(c);
				if (!l.isEmpty()) {
					titles.add(c.name());
					groups.add(l);
				}
			}
		}
		for (int g = 0; g < groups.size(); g++) {
			if (titles.get(g) != null) {
				text(B(), titles.get(g), gx + 2f, y + 6f, WHITE, a);
				String n = String.valueOf(groups.get(g).size());
				text(Mo(), n, gx + 10f + B().width(titles.get(g)), y + 6.5f, 0x4DFFFFFF, a);
				y += 20f;
			}
			List<LegacyModule> list = groups.get(g);
			for (int i = 0; i < list.size(); i++) {
				float cx = gx + (i % cols) * (cw + gap);
				float cy = y + (i / cols) * (ch + gap);
				if (cy + ch > top && cy < top + height) {
					card(list.get(i), cx, cy, cw, ch, top, height, a);
				}
			}
			y += ((list.size() + cols - 1) / cols) * (ch + gap) + 10f;
		}
		if (search.length() > 0 && groups.get(0).isEmpty()) {
			text(R(), "Nothing found", gx + 2f, y + 6f, TEXT_3, a);
			y += 20f;
		}
		return y - y0;
	}

	/** A module card: the upper part opens its settings, the name button at the bottom switches it. */
	private void card(LegacyModule m, float x, float y, float w, float h, float top, float height, float a) {
		boolean on = m.enabled();
		// the button is the card's whole foot
		float bx = x;
		float bw = w;
		float bh = 30f;
		float by = y + h - bh;
		boolean inBody = mv >= top && mv < top + height;
		boolean hoverButton = inBody && inside(bx, by, bw, bh);
		boolean hoverTop = inBody && inside(x, y, w, h - bh);
		float ht = animTo("card:" + m.id, hoverTop ? 1f : 0f, 12f);
		float hb = animTo("cardb:" + m.id, hoverButton ? 1f : 0f, 14f);
		Gfx.round(x, y, w, h, CARD_R, Gfx.alpha(Gfx.lerp(0x12FFFFFF, 0x1FFFFFFF, ht), a));
		Gfx.stroke(x, y, w, h, CARD_R, 1f / Gfx.dev, Gfx.alpha(0x17FFFFFF, a));
		Icons.module(m.id, x + w / 2f - 12f, y + (h - bh - 24f) / 2f, 24f, Gfx.alpha(on ? WHITE : TEXT_2, a));
		toggleButton(m, on, bx, by, bw, bh, hb, a);
		hit(top, height, x, y, w, h - bh, () -> go(new Page(Kind.MODULE, catOf(m), m)));
		hit(top, height, bx, by, bw, bh, () -> {
			flips.put(m.id, new float[] {(mu - bx) / bw, (mv - by) / bh, 0f});
			m.setEnabled(!m.enabled());
		});
	}

	private static final float CARD_R = 12f;

	/** Flat: grey while off, the accent colour while on; switching floods it from (or drains it back to) where you clicked. */
	private void toggleButton(LegacyModule m, boolean on, float x, float y, float w, float h, float hover, float a) {
		float[] flip = flips.get(m.id);
		if (flip != null && (flip[2] += dt / 0.55f) >= 1f) {
			flips.remove(m.id);
			flip = null;
		}
		float r = CARD_R;
		Gfx.round(x, y, w, h, 0f, r, Gfx.alpha(Gfx.lerp(0x16FFFFFF, 0x2CFFFFFF, hover), a));
		float fill = on ? 1f : 0f;
		float cx = x + w / 2f;
		float cy = y + h / 2f;
		if (flip != null) {
			float t = ease(Math.min(1f, flip[2] * 1.5f));
			fill = on ? t : 1f - t;
			cx = x + w * Math.max(0f, Math.min(1f, flip[0]));
			cy = y + h * Math.max(0f, Math.min(1f, flip[1]));
		}
		if (fill > 0.01f) {
			float l = lerp(cx, x, fill);
			float t = lerp(cy, y, fill);
			float fw = lerp(cx, x + w, fill) - l;
			float fh = lerp(cy, y + h, fill) - t;
			float blob = Math.min(fw, fh) / 2f;
			Gfx.round(l, t, fw, fh, lerp(blob, 0f, fill), lerp(blob, r, fill), Gfx.alpha(Gfx.lerp(0xFFC9363D, 0xFFD6454C, hover), a));
		}
		if (flip != null) {
			float p = flip[2];
			float fade = (1f - p) * (1f - p);
			// a ring bursting out of the button (on) or falling into it (off), with sparks from the click
			float grow = (on ? ease(p) : 1f - ease(p)) * 8f;
			Gfx.stroke(x - grow, y - grow, w + grow * 2f, h + grow * 2f, r + grow, 1.6f, Gfx.alpha(on ? 0xFFFF6B72 : 0xFFFFFFFF, a * fade));
			for (int i = 0; i < 10; i++) {
				double angle = i * Math.PI / 5.0 + 0.3;
				float d = (on ? ease(p) : 1f - ease(p)) * (22f + (i % 3) * 9f);
				float size = (i % 2 == 0 ? 2.2f : 1.4f) * (1f - p);
				Gfx.circle(cx + (float) Math.cos(angle) * d, cy + (float) Math.sin(angle) * d * 0.7f, size,
						Gfx.alpha(i % 2 == 0 ? 0xFFFFFFFF : 0xFFFF6B72, a * (1f - p)));
			}
		}
		String name = B().fit(m.name, w - 14f);
		text(B(), name, x + (w - B().width(name)) / 2f, y + h / 2f, Gfx.lerp(TEXT_2, WHITE, Math.max(fill, hover)), a);
	}

	// ---------------------------------------------------------------- edge handle, drag ghost

	private void renderHandle() {
		float t = animTo("handle", !open && !closing && expandAnim < 0.5f ? 1f : 0f, 10f);
		if (t <= 0.01f) {
			return;
		}
		float w = 26f;
		float h = 64f;
		float x = W() - w * ease(t) + 1f;
		float y = (H() - h) / 2f;
		boolean hover = inside(x, y, w, h);
		Gfx.round(x, y, w + 14f, h, 12f, Gfx.alpha(hover ? 0xE8262629 : GLASS, t));
		Gfx.stroke(x, y, w + 14f, h, 12f, 1f / Gfx.dev, Gfx.alpha(0x24FFFFFF, t));
		logo(x + 5f, y + 8f, 16f, t);
		Icons.nav("d_chev_l", x + 6f, y + h - 22f, 14f, Gfx.alpha(TEXT_2, t));
		hits.add(new Hit(x, y, w, h, () -> open = true));
	}

	private void renderGhost() {
		float w = R().width(dragOut.name) + 34f;
		Gfx.round(mu + 6f, mv + 6f, w, 22f, 11f, 0xE6202024);
		Gfx.stroke(mu + 6f, mv + 6f, w, 22f, 11f, 1f / Gfx.dev, 0x40FFFFFF);
		Icons.module(dragOut.id, mu + 12f, mv + 10f, 14f, WHITE);
		text(R(), dragOut.name, mu + 30f, mv + 17f, WHITE, 1f);
	}

	// ---------------------------------------------------------------- input

	@Override
	protected void mouseClicked(int mouseX, int mouseY, int button) {
		if (button == 1 && expandAnim <= 0.5f) {
			takeOut(mouseX, mouseY);
			return;
		}
		if (button != 0) {
			return;
		}
		Hit target = null;
		int index = -1;
		for (int i = hits.size() - 1; i >= 0; i--) {
			if (hits.get(i).contains(mu, mv)) {
				target = hits.get(i);
				index = i;
				break;
			}
		}
		if (dropdown != null && (target == null || ddStart < 0 || index < ddStart)) {
			dropdown = null;
			if (target == null || target.click == null) {
				return;
			}
		}
		if (target != null) {
			if (target.grip != null) {
				dragOut = target.grip;
				return;
			}
			if (target.spin) {
				spinning = true;
				spinFrom = mu;
				return;
			}
			if (target.slide != null) {
				sliding = target;
				target.slide.accept((mu - target.trackX) / target.trackW);
				return;
			}
			editing = null;
			if (target.click != null) {
				target.click.run();
			}
			return;
		}
		editing = null;
		listening = null;
		if (!hudPress(mouseX, mouseY)) {
			selected = null;
		}
	}

	@Override
	protected void mouseDragged(int mouseX, int mouseY, int button, long duration) {
		if (spinning) {
			float now = mouseX * new Window(minecraft).getScale() / unitPx;
			spin = (spin + (now - spinFrom) * 1.2f) % 360f;
			spinFrom = now;
			return;
		}
		if (sliding != null) {
			sliding.slide.accept((mouseX * new Window(minecraft).getScale() / unitPx - sliding.trackX) / sliding.trackW);
			return;
		}
		hudDrag(mouseX, mouseY);
	}

	@Override
	protected void mouseReleased(int mouseX, int mouseY, int button) {
		spinning = false;
		if (sliding != null) {
			sliding = null;
			Modules.saveSoon();
		}
		if (dragOut != null) {
			LegacyModule m = dragOut;
			dragOut = null;
			float[] p = panelRect();
			boolean overDrawer = open && mu >= p[0];
			if (!overDrawer) {
				// dropped on the screen: switched on and placed there
				m.hx = Math.max(0f, Math.min(0.95f, mouseX / (float) width));
				m.hy = Math.max(0f, Math.min(0.95f, mouseY / (float) height));
				if (!m.enabled()) {
					m.setEnabled(true);
				}
				selected = m;
				Modules.saveSoon();
			}
		}
		hudRelease();
	}

	@Override
	public void handleMouse() {
		int wheel = org.lwjgl.input.Mouse.getEventDWheel();
		if (wheel != 0) {
			boolean overMenu = expanded ? inside(fullRect()[0], fullRect()[1], fullRect()[2], fullRect()[3])
					: open && mu >= panelRect()[0];
			if (overMenu) {
				Page p = page();
				float s = scroll.getOrDefault(p, 0f) + (wheel > 0 ? -30f : 30f);
				scroll.put(p, Math.max(0f, Math.min(s, scrollMax.getOrDefault(p, 0f))));
			} else if (selected != null) {
				// over the game: the wheel scales the selected element
				selected.scale = Math.max(0.5f, Math.min(3f, Math.round((selected.scale + (wheel > 0 ? 0.05f : -0.05f)) * 20f) / 20f));
				HudCards.sync(selected);
				Modules.saveSoon();
			}
		}
		super.handleMouse();
	}

	@Override
	protected void keyPressed(char chr, int key) {
		if (listening != null) {
			listening.value = key == Keyboard.KEY_ESCAPE ? listening.value : key == Keyboard.KEY_BACK || key == Keyboard.KEY_DELETE ? 0 : key;
			listening = null;
			Modules.saveSoon();
			return;
		}
		if (editing != null) {
			if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) {
				editing = null;
			} else if (key == Keyboard.KEY_BACK) {
				if (!editing.value.isEmpty()) {
					editing.value = editing.value.substring(0, editing.value.length() - 1);
				}
			} else if (isControlDown() && key == Keyboard.KEY_V) {
				editing.value = (editing.value + getClipboard()).replaceAll("[\\r\\n]", "");
				if (editing.value.length() > editing.max) {
					editing.value = editing.value.substring(0, editing.max);
				}
			} else if (chr >= 32 && chr != 127 && editing.value.length() < editing.max) {
				editing.value += chr;
			}
			Modules.saveSoon();
			return;
		}
		if (key == Keyboard.KEY_ESCAPE) {
			if (dropdown != null) {
				dropdown = null;
				return;
			}
			close();
			return;
		}
		if (key == Keyboard.KEY_RSHIFT) {
			close();
			return;
		}
		if (key == Keyboard.KEY_BACK) {
			if (search.length() > 0) {
				search.setLength(search.length() - 1);
			} else if (stack.size() > 1 && !expanded) {
				back();
			}
			return;
		}
		if (selected != null && expandAnim < 0.5f && (key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT || key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN)) {
			// arrow keys nudge the selected element by one pixel
			int dx = key == Keyboard.KEY_LEFT ? -1 : key == Keyboard.KEY_RIGHT ? 1 : 0;
			int dy = key == Keyboard.KEY_UP ? -1 : key == Keyboard.KEY_DOWN ? 1 : 0;
			selected.hx = Math.max(0f, Math.min(1f, selected.hx + dx / (float) width));
			selected.hy = Math.max(0f, Math.min(1f, selected.hy + dy / (float) height));
			Modules.saveSoon();
			return;
		}
		if (chr >= 32 && chr != 127 && search.length() < 40 && (open || expanded)) {
			// the search is always focused: typing jumps back to Home (the panel) with results
			if (search.length() == 0 && page().kind() != Kind.HOME && (!expanded || page().kind() == Kind.MODULE)) {
				home();
			}
			search.append(chr);
			if (expanded) {
				scroll.put(page(), 0f);
			}
		}
	}

	private void close() {
		if (!closing) {
			closing = true;
			dropdown = null;
			Modules.saveNow();
			if (openAnim <= 0.01f) {
				minecraft.openScreen(null);
			}
		}
	}

	// ---------------------------------------------------------------- dev tour (LegacyTour)

	/** Dev tour: shows a category page, a module page, the full menu or selects a HUD element. */
	public void tour(String what, String arg) {
		switch (what) {
			case "category" -> {
				home();
				for (Cat c : CATS) {
					if (c.name().equals(arg)) {
						go(new Page(Kind.CATEGORY, c, null));
					}
				}
			}
			case "module" -> {
				LegacyModule m = Modules.find(arg);
				if (m != null) {
					home();
					go(new Page(Kind.CATEGORY, catOf(m), null));
					go(new Page(Kind.MODULE, catOf(m), m));
				}
			}
			case "select" -> selected = Modules.find(arg);
			case "flip" -> {
				LegacyModule m = Modules.find(arg);
				if (m != null) {
					flips.put(m.id, new float[] {0.25f, 0.5f, 0f});
					m.setEnabled(!m.enabled());
				}
			}
			case "full" -> setExpanded(true);
			case "locker" -> {
				setExpanded(true);
				setLocker(true);
				for (LockerData.Kind k : LockerData.Kind.values()) {
					if (k.name().equals(arg)) {
						lockerKind = k;
						spin = facing(k);
					}
				}
				lockerAnim = 1f;
			}
			case "home" -> home();
			case "panel" -> setExpanded(false);
			case "search" -> {
				search.setLength(0);
				search.append(arg);
				if (!arg.isEmpty() && page().kind() == Kind.MODULE) {
					home();
				}
			}
			default -> {
			}
		}
		trans = 1f;
	}

	@Override
	public void removed() {
		Modules.saveNow();
	}
}

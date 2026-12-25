package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.title.ScreenLook;
import net.veloclient.velo.client.gui.title.TitleKit;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.window.MenuScene;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * Multiplayer and world selection opened from the title screen, laid out like it: the title screen's place stays
 * behind, a big heading, the cards and buttons stand on the title's left edge, you stand on the right. The column
 * comes in piece by piece and leaves to the left on Back / Esc.
 */
public final class SceneColumn {

	private static final float SLIDE_NANOS = 280_000_000f;
	private static final float LEAVE_NANOS = 220_000_000f;
	/** How far the column travels as it comes in. */
	private static final float TRAVEL = 48f;
	/** The buttons under the list come in this long after the heading over it. */
	private static final float BUTTON_DELAY = 110_000_000f;
	private static final int GAP = 6;
	/** Vanilla's buttons, text boxes and heading: where it laid them out and where they were put {x, w, putX, putW}. */
	private final Map<ClickableWidget, int[]> moved = new WeakHashMap<>();
	/** Vanilla lists drawn without their own background (Essential's tabs). */
	public static final java.util.Set<ClickableWidget> PLAIN = java.util.Collections.newSetFromMap(new WeakHashMap<>());
	/** Headings that stand on the column's left edge (VeloSkin draws them there). */
	static final java.util.Set<ClickableWidget> HEADINGS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
	/** Search boxes {vanilla y, where it was put}: they sit lower here, clear of the big heading. */
	private final Map<ClickableWidget, int[]> fieldY = new WeakHashMap<>();
	/** Vanilla's buttons moved into one bar: {vanilla y, where it was put}. */
	private final Map<ClickableWidget, int[]> buttonY = new WeakHashMap<>();
	/** How much lower the list may reach, now that the buttons take one row instead of two. */
	int freed;
	/** From this column width on the buttons fit in one bar. */
	private static final int BAR_W = 390;
	private long slideFrom;
	private float slide = 1f;

	/** This column took over from one that was on screen: nothing comes in again. */
	private boolean continued;
	/** The column drawn last, and its screen: the one that may play its way out. */
	private static SceneColumn live;
	private Screen screen;
	private long drawnAt;
	private long leaveFrom;
	private Screen leaveTo;

	/** The title screen's place stays behind (not with a background of your own for the lists). */
	static boolean available() {
		return MenuScene.available() && "velo".equals(ScreenLook.lists().background);
	}

	/**
	 * The game is about to show {@code next}: going back to the title, the column leaves first and asks for it again
	 * when it has gone (true: not yet).
	 */
	public static boolean holdBack(Screen next) {
		SceneColumn column = live;
		MinecraftClient client = MinecraftClient.getInstance();
		if (column == null || !(next instanceof net.minecraft.client.gui.screen.TitleScreen) || net.veloclient.velo.client.util.ClientCompat.currentScreen() != column.screen
				|| System.nanoTime() - column.drawnAt > 200_000_000L) {
			return false;
		}
		if (column.leaveFrom == 0) {
			column.leaveFrom = System.nanoTime();
			column.leaveTo = next;
			return true;
		}
		// asked again while leaving (a second Esc): still on the way, unless it's long overdue
		return System.nanoTime() - column.leaveFrom < LEAVE_NANOS;
	}

	/** The part of a screen {@code width} wide left of you. */
	int areaW(int width) {
		return available() && EntityPreviewWidget.STANDING && width >= 460 ? Math.round(width * 0.68f) : width;
	}

	/** The column's width, at most {@code max}. */
	int colW(int width, int max) {
		return available() ? Math.min(areaW(width) - TitleKit.margin() - 16, Math.min(max, 440)) : Math.min(areaW(width) - 24, max);
	}

	/** A column across the whole screen, in front of you, at most {@code max}. */
	int wideW(int width, int max) {
		return available() ? Math.min(width - 2 * TitleKit.margin(), max) : Math.min(width - 24, max);
	}

	/** The server cards' width, at most {@code max}: they end left of you, never across you. */
	int gridW(int width, int max) {
		int area = areaW(width);
		return area < width ? Math.min(area - TitleKit.margin() - 8, max) : wideW(width, max);
	}

	/** Its left edge (with the slide). */
	int colX(int width, int colW) {
		return (available() ? TitleKit.margin() : (width - colW) / 2) + slideX(width);
	}

	/** How far left of its place the column still is (or already is again). */
	int slideX(int width) {
		if (leaveFrom != 0) {
			float t = Math.min(1f, (System.nanoTime() - leaveFrom) / LEAVE_NANOS);
			return -Math.round(t * t * areaW(width));
		}
		return slide >= 1f ? 0 : -Math.round((1f - slide) * TRAVEL);
	}

	boolean sliding() {
		return slide < 1f || leaveFrom != 0;
	}

	boolean continued() {
		return continued;
	}

	/** Essential's Favorites / Friends / Discover buttons on the multiplayer screen. */
	private static boolean isTab(Screen screen, ClickableWidget widget) {
		if (!multiplayer(screen) || !VeloSkin.isButton(widget) || widget.getY() > screen.height / 2) {
			return false;
		}
		String words = widget.getMessage().getString();
		return words.startsWith("Favorites") || words.startsWith("Friends") || words.startsWith("Discover");
	}

	private static boolean multiplayer(Screen screen) {
		//? if <26.1 {
		return screen instanceof net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
		//?} else {
		/*return screen instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
		*///?}
	}

	/**
	 * The tabs stand on the heading's own row, right of it, at one size on every tab: under it they collided with the
	 * big heading, and spread over the column they moved with its width.
	 */
	private List<ClickableWidget> tabs(Screen screen, ClickableWidget list, int left) {
		List<ClickableWidget> tabs = new ArrayList<>();
		int cy = 15;
		for (var child : screen.children()) {
			if (child != list && child instanceof ClickableWidget widget) {
				if (isTab(screen, widget)) {
					tabs.add(widget);
				} else if (VeloSkin.isTitle(widget)) {
					cy = widget.getY() + widget.getHeight() / 2;
				}
			}
		}
		if (tabs.isEmpty()) {
			return tabs;
		}
		tabs.sort(Comparator.comparingInt(ClickableWidget::getX));
		int x = left + TitleKit.headingWidth("Multiplayer") + 18;
		int w = Math.max(56, Math.min(80, (screen.width - x - 8) / tabs.size()));
		for (ClickableWidget tab : tabs) {
			tab.setX(x + slideX(screen.width));
			tab.setY(cy - tab.getHeight() / 2);
			tab.setWidth(w);
			x += w;   // one switch: the pills share a track
		}
		VeloSkin.tabRow(tabs, VeloServers.essentialTab());
		return tabs;
	}

	/** The place, you, and vanilla's widgets laid out in the column; {@code list} is drawn first, so they follow. */
	void draw(DrawContext context, Screen screen, ClickableWidget list) {
		if (slideFrom == 0) {
			// the same screen built again (Essential's tabs, a refresh): the column is already standing there
			continued = live != null && live != this && live.screen != null && live.screen.getClass() == screen.getClass()
					&& System.nanoTime() - live.drawnAt < 400_000_000L;
			slideFrom = System.nanoTime() - (continued ? 1_000_000_000L : 0L);
		}
		this.screen = screen;
		drawnAt = System.nanoTime();
		live = this;
		slide = ease(0f);
		int area = areaW(screen.width);
		boolean beside = area < screen.width;
		MenuScene.draw(context, screen.width, screen.height, beside ? 0.8f : 0.5f);
		// the title screen's own shading: darker on the left, where the words are
		MenuKit.hGradient(context, 0, 0, area, screen.height, 0x9C06080E, 0x2406080E);
		context.fill(area, 0, screen.width, screen.height, 0x2406080E);
		if (beside) {
			MenuScene.player(context, screen.width, screen.height, new int[] {area, 0, screen.width - area, screen.height}, 0.86f);
		}
		layout(screen, list);
		if (leaveFrom != 0 && System.nanoTime() - leaveFrom >= LEAVE_NANOS) {
			Screen next = leaveTo;
			live = null;
			MinecraftClient.getInstance().execute(() -> MinecraftClient.getInstance().setScreen(next));
			leaveTo = null;
			leaveFrom = System.nanoTime() - (long) LEAVE_NANOS;   // stays gone until the switch
		}
	}

	private void layout(Screen screen, ClickableWidget list) {
		int left = TitleKit.margin();
		// the multiplayer screen keeps one width, whichever list is on it
		int width = multiplayer(screen) ? wideW(screen.width, 900) : colW(screen.width, 440);
		int late = -Math.round((1f - ease(BUTTON_DELAY)) * TRAVEL);
		Map<Integer, List<ClickableWidget>> rows = new TreeMap<>();
		List<ClickableWidget> bar = bar(screen, list);
		List<ClickableWidget> tabs = tabs(screen, list, left);
		for (var child : screen.children()) {
			if (child != list && child instanceof ClickableWidget widget && !bar.contains(widget) && !tabs.contains(widget)
					&& !(widget instanceof Backdrop)) {
				rows.computeIfAbsent(widget.getY(), y -> new ArrayList<>()).add(widget);
			}
		}
		for (List<ClickableWidget> row : rows.values()) {
			row.sort(Comparator.comparingInt(w -> original(w)[0]));
			int n = row.size();
			for (int i = 0; i < n; i++) {
				ClickableWidget widget = row.get(i);
				int[] at = original(widget);
				int off = leaveFrom != 0 || widget.getY() <= screen.height / 2 ? slideX(screen.width) : late;
				if (widget instanceof TextFieldWidget field) {
					int[] y = fieldY.get(field);
						if (y == null || field.getY() != y[1]) {
							y = new int[] {field.getY(), 0};
							fieldY.put(field, y);
						}
						VeloSkin.place(field, left + off, y[0] + 3, width);
						y[1] = field.getY();
					at[2] = field.getX();
					at[3] = field.getWidth();
					continue;
				}
				if (net.veloclient.velo.client.gui.servers.VeloSkin.isButton(widget)) {
					int w = (width - GAP * (n - 1)) / n;
					at[2] = left + i * (w + GAP) + off;
					at[3] = i == n - 1 ? width - (n - 1) * (w + GAP) : w;
				} else {
					HEADINGS.add(widget);
					at[2] = left + off;
					at[3] = at[1];
				}
				widget.setX(at[2]);
				widget.setWidth(at[3]);
			}
		}
	}

	/**
	 * The list screen's buttons as one bar under the list: back alone on the left, then the small tools, and on the
	 * right the things you came for with the main one outermost. Empty (vanilla's two rows stay) when it doesn't fit.
	 */
	private List<ClickableWidget> bar(Screen screen, ClickableWidget list) {
		freed = 0;
		int width = multiplayer(screen) ? wideW(screen.width, 900) : colW(screen.width, 440);
		if (width < BAR_W) {
			return List.of();
		}
		List<ClickableWidget> out = new ArrayList<>();
		int top = Integer.MAX_VALUE, bottom = 0;
		for (var child : screen.children()) {
			if (child != list && child instanceof ClickableWidget widget && VeloSkin.isButton(widget) && VeloSkin.kind(widget) != null
					&& widget.getY() > screen.height / 2) {
				int[] y = buttonY.get(widget);
				if (y == null || widget.getY() != y[1]) {
					y = new int[] {widget.getY(), widget.getY()};
					buttonY.put(widget, y);
				}
				out.add(widget);
				top = Math.min(top, y[0]);
				bottom = Math.max(bottom, y[0]);
			}
		}
		if (out.size() < 4) {
			return List.of();
		}
		freed = bottom - top;
		out.sort(Comparator.comparingInt(w -> VeloSkin.kind(w).order()));
		int late = leaveFrom != 0 ? slideX(screen.width) : -Math.round((1f - ease(BUTTON_DELAY)) * TRAVEL);
		int left = TitleKit.margin();
		int from = left, to = left + width;
		var renderer = MinecraftClient.getInstance().textRenderer;
		// from the right: the labelled ones
		for (int i = out.size() - 1; i >= 0; i--) {
			ClickableWidget widget = out.get(i);
			VeloSkin.Kind kind = VeloSkin.kind(widget);
			if (kind.iconOnly()) {
				continue;
			}
			int w = MenuKit.width(renderer, MenuKit.uiBold(kind.words())) + (kind.main() ? 46 : 30);
			to -= w;
			put(widget, to + late, bottom, w);
			to -= GAP;
		}
		// from the left: back, a wider gap, the tools
		for (ClickableWidget widget : out) {
			VeloSkin.Kind kind = VeloSkin.kind(widget);
			if (!kind.iconOnly()) {
				continue;
			}
			int w = widget.getHeight() + 4;
			put(widget, from + late, bottom, w);
			from += w + (kind.order() < 0 ? GAP * 3 : GAP);
		}
		return out;
	}

	private void put(ClickableWidget widget, int x, int y, int w) {
		widget.setX(x);
		widget.setY(y);
		widget.setWidth(w);
		buttonY.get(widget)[1] = y;
	}

	/** Where vanilla put it (noted again whenever vanilla moved it). */
	private int[] original(ClickableWidget widget) {
		int[] at = moved.get(widget);
		if (at == null || widget.getX() != at[2] || widget.getWidth() != at[3]) {
			at = new int[] {widget.getX(), widget.getWidth(), widget.getX(), widget.getWidth()};
			moved.put(widget, at);
		}
		return at;
	}

	/**
	 * Under a list that isn't Velo's (Essential's Friends and Discover tabs keep vanilla's): the same place, heading,
	 * tabs and buttons as the server list, with that list where the cards were.
	 */
	static final class Backdrop extends ClickableWidget {
		private final Screen screen;
		private final ClickableWidget list;
		private final SceneColumn column = new SceneColumn();
		/** Vanilla's {y, height} for its list, and what it was given instead. */
		private final int[] at = {0, 0, -1, -1};

		Backdrop(Screen screen, ClickableWidget list) {
			super(0, 0, 0, 0, net.minecraft.text.Text.empty());   // no size: it never takes a click
			this.screen = screen;
			this.list = list;
			this.active = false;
			PLAIN.add(list);   // no vanilla background or separators: it lies on Velo's card
		}

		@Override
		protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
			int width = column.gridW(screen.width, 900);
			int x = column.colX(screen.width, width);
			column.draw(context, screen, list);
			// the server grid's own rect
			if (list.getY() != at[2] || list.getHeight() != at[3]) {
				at[0] = list.getY();
				at[1] = list.getHeight();
			}
			int height = at[1] - 8 + column.freed;
			if (list.getX() != x || list.getWidth() != width || list.getY() != at[0] + 4 || list.getHeight() != height - 8) {
				ServerCompat.place(list, x, at[0] + 4, width, height - 8);
			}
			at[2] = list.getY();
			at[3] = list.getHeight();
			TitleKit.sheet(context, x, at[0], width, height, TitleKit.radius(), 0xC011131A);
		}

		@Override
		protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		}
	}

	/** 0..1, eased: how far something that starts {@code delay} nanoseconds in has arrived. */
	private float ease(float delay) {
		float left = 1f - Math.max(0f, Math.min(1f, (System.nanoTime() - slideFrom - delay) / SLIDE_NANOS));
		return 1f - left * left * left;
	}
}

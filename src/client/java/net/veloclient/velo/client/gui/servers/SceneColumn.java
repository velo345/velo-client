package net.veloclient.velo.client.gui.servers;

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
	/** Headings that stand on the column's left edge (VeloSkin draws them there). */
	static final java.util.Set<ClickableWidget> HEADINGS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
	/** Search boxes {vanilla y, where it was put}: they sit lower here, clear of the big heading. */
	private final Map<ClickableWidget, int[]> fieldY = new WeakHashMap<>();
	private long slideFrom;
	private float slide = 1f;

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

	/** The place, you, and vanilla's widgets laid out in the column; {@code list} is drawn first, so they follow. */
	void draw(DrawContext context, Screen screen, ClickableWidget list) {
		if (slideFrom == 0) {
			slideFrom = System.nanoTime();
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
		int width = colW(screen.width, 440);
		int late = -Math.round((1f - ease(BUTTON_DELAY)) * TRAVEL);
		Map<Integer, List<ClickableWidget>> rows = new TreeMap<>();
		for (var child : screen.children()) {
			if (child != list && child instanceof ClickableWidget widget) {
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

	/** Where vanilla put it (noted again whenever vanilla moved it). */
	private int[] original(ClickableWidget widget) {
		int[] at = moved.get(widget);
		if (at == null || widget.getX() != at[2] || widget.getWidth() != at[3]) {
			at = new int[] {widget.getX(), widget.getWidth(), widget.getX(), widget.getWidth()};
			moved.put(widget, at);
		}
		return at;
	}

	/** 0..1, eased: how far something that starts {@code delay} nanoseconds in has arrived. */
	private float ease(float delay) {
		float left = 1f - Math.max(0f, Math.min(1f, (System.nanoTime() - slideFrom - delay) / SLIDE_NANOS));
		return 1f - left * left * left;
	}
}

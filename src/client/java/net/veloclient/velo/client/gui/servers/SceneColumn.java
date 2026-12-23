package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.veloclient.velo.client.gui.title.ScreenLook;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.window.MenuScene;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Multiplayer and world selection opened from the title screen: the title screen's place stays behind, the cards and
 * buttons stand directly over it in a column on the left, you stand on the right. The column slides in.
 */
final class SceneColumn {

	private static final float SHARE = 0.7f;
	private static final float SLIDE_NANOS = 280_000_000f;
	/** How far the column travels as it comes in. */
	private static final float TRAVEL = 48f;
	/** The buttons under the list come in this long after the heading over it. */
	private static final float BUTTON_DELAY = 110_000_000f;
	/** Vanilla's buttons, text boxes and heading as {where it laid them out, where they are put}. */
	private final Map<ClickableWidget, int[]> moved = new WeakHashMap<>();
	private long slideFrom;
	private float slide = 1f;

	/** The title screen's place stays behind (not with a background of your own for the lists). */
	static boolean available() {
		return MenuScene.available() && "velo".equals(ScreenLook.lists().background);
	}

	/** The part of a screen {@code width} wide the column takes: all of it, or less when you fit beside it. */
	int areaW(int width) {
		int share = Math.round(width * SHARE);
		return available() && EntityPreviewWidget.STANDING && share >= 340 ? share : width;
	}

	/** How far left of its place the column still is. */
	int slideX(int width) {
		return slide >= 1f ? 0 : -Math.round((1f - slide) * TRAVEL);
	}

	boolean sliding() {
		return slide < 1f;
	}

	/** The place, you, and vanilla's widgets moved over to the column; {@code list} is drawn first, so they follow. */
	void draw(DrawContext context, Screen screen, ClickableWidget list) {
		if (slideFrom == 0) {
			slideFrom = System.nanoTime();
		}
		slide = ease(0f);
		int area = areaW(screen.width);
		boolean beside = area < screen.width;
		MenuScene.draw(context, screen.width, screen.height, beside ? 0.8f : 0.5f);
		context.fill(0, 0, screen.width, screen.height, 0x38000000);   // white text stays readable over a bright sky
		if (beside) {
			MenuScene.player(context, screen.width, screen.height, new int[] {area, 0, screen.width - area, screen.height}, 1f - 0x38 / 255f);
		}
		int off = (area - screen.width) / 2;
		int late = -Math.round((1f - ease(BUTTON_DELAY)) * TRAVEL);
		for (var child : screen.children()) {
			if (child == list || !(child instanceof ClickableWidget widget)) {
				continue;
			}
			int[] at = moved.get(widget);
			if (at == null || widget.getX() != at[1]) {
				at = new int[] {widget.getX(), 0};   // vanilla (re)laid it out
				moved.put(widget, at);
			}
			at[1] = at[0] + off + (widget.getY() > screen.height / 2 ? late : slideX(screen.width));
			widget.setX(at[1]);
		}
	}

	/** 0..1, eased: how far something that starts {@code delay} nanoseconds in has arrived. */
	private float ease(float delay) {
		float left = 1f - Math.max(0f, Math.min(1f, (System.nanoTime() - slideFrom - delay) / SLIDE_NANOS));
		return 1f - left * left * left;
	}
}

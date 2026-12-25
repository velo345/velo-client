package net.veloclient.legacy.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.options.OptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.OptionButtonWidget;
import net.minecraft.client.gui.widget.OptionSliderWidget;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;
import net.veloclient.legacy.ui.VFont;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The Velo look for vanilla buttons and the title and pause screens. The vanilla widgets stay (ids, click handling and
 * buttons added by other mods keep working); only where they sit and how they are drawn changes.
 */
public final class VeloStyle {

	private static final int GLASS = 0xC4141418;
	private static final int GLASS_HOVER = 0xE62C2C33;
	private static final int PRIMARY = 0xE6D8333A;
	private static final int PRIMARY_HOVER = 0xFFEC4249;

	private static final Map<ButtonWidget, float[]> HOVER = new WeakHashMap<>();
	private static final Map<ButtonWidget, Boolean> PRIMARIES = new WeakHashMap<>();

	private VeloStyle() {
	}

	/** Only the plain vanilla widgets: subclasses with their own art (language, lock, other mods) keep it. */
	public static boolean styles(ButtonWidget b) {
		Class<?> c = b.getClass();
		return c == ButtonWidget.class || c == OptionButtonWidget.class || c == OptionSliderWidget.class
				|| c.getEnclosingClass() == OptionsScreen.class;
	}

	/** Draws {@code b}; {@code fill} is the slider position, or -1 for a button. */
	public static void button(ButtonWidget b, int x, int y, int w, int h, boolean hovered, float fill) {
		float[] anim = HOVER.computeIfAbsent(b, k -> new float[] {0f, 0f});
		float now = (System.nanoTime() / 1_000_000L) % 1_000_000L;
		float dt = Math.min(100f, Math.max(0f, now - anim[1]));
		anim[1] = now;
		float target = hovered && b.active ? 1f : 0f;
		anim[0] += (target - anim[0]) * Math.min(1f, dt / 70f);
		float t = anim[0];
		Gfx.dev = new Window(Minecraft.getInstance()).getScale();
		float r = Math.min(6f, h / 2f);
		boolean primary = PRIMARIES.containsKey(b);
		int bg = primary ? Gfx.lerp(PRIMARY, PRIMARY_HOVER, t) : Gfx.lerp(GLASS, GLASS_HOVER, t);
		Gfx.round(x, y, w, h, r, b.active ? bg : 0x80141418);
		if (fill >= 0f) {
			float fw = Math.max(r * 2f, w * fill);
			Gfx.round(x, y, fw, h, r, 0x55D8333A);
			Gfx.rect(x + Math.min(w - 2f, Math.max(1f, w * fill - 1f)), y + 3, 2f, h - 6, 0xFFFFFFFF);
		}
		Gfx.stroke(x, y, w, h, r, 1f / Gfx.dev, Gfx.lerp(0x22FFFFFF, 0x60FFFFFF, t));
		VFont f = VFont.of(VFont.GEIST_BOLD, 8f);
		String s = f.fit(b.message.replaceAll("§.", ""), w - 8);
		f.draw(s, x + (w - f.width(s)) / 2f, y + h / 2f - f.capHeight() / 2f, b.active ? 0xFFFFFFFF : 0x66FFFFFF);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	// ---------------------------------------------------------------- title and pause

	private static ButtonWidget take(List<ButtonWidget> all, int id) {
		for (ButtonWidget b : all) {
			if (b.id == id) {
				all.remove(b);
				return b;
			}
		}
		return null;
	}

	private static void place(ButtonWidget b, int x, int y, int w) {
		b.x = x;
		b.y = y;
		b.setWidth(w);
	}

	private static int column(int width) {
		return Math.max(16, Math.min(60, width / 14));
	}

	/** Left column: each row is one or two button ids; anything else (other mods) follows below. */
	private static void layout(List<ButtonWidget> buttons, int width, int height, int[][] rows, int primary) {
		List<ButtonWidget> rest = new ArrayList<>(buttons);
		int x = column(width);
		int w = Math.min(170, width / 2);
		int y = Math.max(52, height / 2 - 44);
		for (int[] row : rows) {
			List<ButtonWidget> found = new ArrayList<>();
			for (int id : row) {
				ButtonWidget b = take(rest, id);
				if (b != null && b.visible) {
					found.add(b);
				}
			}
			if (found.isEmpty()) {
				continue;
			}
			int each = (w - 4 * (found.size() - 1)) / found.size();
			for (int i = 0; i < found.size(); i++) {
				ButtonWidget b = found.get(i);
				place(b, x + i * (each + 4), y, b.getWidth() == 20 && !styles(b) ? 20 : each);
				if (b.id == primary) {
					PRIMARIES.put(b, true);
				}
			}
			y += 23;
		}
		for (ButtonWidget b : rest) {
			place(b, x, y, b.getWidth() == 20 ? 20 : w);
			y += 23;
		}
	}

	public static void layoutTitle(List<ButtonWidget> buttons, int width, int height, int placeId) {
		ButtonWidget place = take(buttons, placeId);
		layout(buttons, width, height, new int[][] {{1}, {11}, {2}, {14}, {12}, {0, 5}, {4}}, 1);
		if (place != null) {
			place(place, width - 104, 4, 100);
			buttons.add(place);
		}
	}

	public static void layoutPause(List<ButtonWidget> buttons, int width, int height, int veloId) {
		layout(buttons, width, height, new int[][] {{4}, {veloId}, {5, 6}, {0, 7}, {1}}, 4);
	}

	/** A glass panel behind the column, so the HUD behind a paused game doesn't run into it. */
	public static void panel(List<ButtonWidget> buttons, int width, int height) {
		int x = column(width);
		int y = Math.max(52, height / 2 - 44) - 34;
		int bottom = y + 40;
		for (ButtonWidget b : buttons) {
			if (b.visible && b.x < width / 2) {
				bottom = Math.max(bottom, b.y + 20);
			}
		}
		Gfx.dev = new Window(Minecraft.getInstance()).getScale();
		float w = Math.min(170, width / 2) + 24;
		Gfx.round(x - 12, y - 10, w, bottom - y + 22, 12f, 0xEC141418);
		Gfx.stroke(x - 12, y - 10, w, bottom - y + 22, 12f, 1f / Gfx.dev, 0x24FFFFFF);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}

	/** The logo and a heading above the column. */
	public static void heading(String title, int width, int height) {
		Gfx.dev = new Window(Minecraft.getInstance()).getScale();
		int x = column(width);
		int y = Math.max(52, height / 2 - 44) - 34;
		Icons.draw("/assets/velo-client/textures/icon/logo.png", x, y, 24f, 0xFFFFFFFF);
		VFont f = VFont.of(VFont.GEIST_BOLD, 18f);
		f.draw(title, x + 30, y + 12 - f.capHeight() / 2f, 0xFFFFFFFF);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
	}
}

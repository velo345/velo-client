package net.veloclient.velo.client.gui.title;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.glass.GlassPrefs;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * The title screen's own material and type, for the menus opened from it: sheets of dark glass with the light on their
 * top edge, the theme colour flowing onto what you point at, the same big heading.
 */
public final class TitleKit {

	/** A sheet at rest, and the same with a finger's weight of white in it. */
	public static final int SHEET = 0x9411131A;
	/** Title and escape screen: unselected is plain smoked glass, only the selected or hovered thing is the logo's red. */
	public static final int GLASS = 0x14161C;
	public static final int RED_GLOW = 0xC4142E;
	public static final int GLASS_EDGE = 0x1EFFFFFF;
	private static final int RED = 0xFFEE243E;

	/** True while a page is drawing cards straight onto the title's place: faint white fills become dark glass then. */
	public static boolean floating;

	private TitleKit() {
	}

	/** Picks the title's type size for a screen {@code height} GUI pixels tall. */
	private static void size() {
		int height = MinecraftClient.getInstance().getWindow().getScaledHeight();
		TitleMenu.deckK = height < 255 ? 8 : height < 285 ? 9 : height < 330 ? 10 : 12;
		TitleMenu.deckU = TitleMenu.deckK / 30f;
	}

	/** Title mockup pixels in GUI pixels. */
	private static float m(float mockup) {
		return TitleMenu.px(mockup / 1.2f);
	}

	/** The colour the title screen marks things with. */
	public static int accent() {
		ScreenLook.Title look = ScreenLook.title();
		return look.accent >= 0 ? MenuKit.accent() : GlassPrefs.accent() != GlassPrefs.DEFAULT_ACCENT ? 0xFF000000 | GlassPrefs.accent() : RED;
	}

	/** What is written on a solid fill of this colour: dark on a pale one (never white on white). */
	public static int ink(int fill) {
		double lum = (0.2126 * ((fill >> 16) & 0xFF) + 0.7152 * ((fill >> 8) & 0xFF) + 0.0722 * (fill & 0xFF)) / 255.0;
		return lum > 0.55 ? 0xFF14151A : 0xFFFFFFFF;
	}

	/** The left edge the title screen's column stands on. */
	public static int margin() {
		size();
		return Math.round(m(112));
	}

	/** A sheet of the title's glass. */
	public static void sheet(DrawContext context, int x, int y, int w, int h, float radius, int fill) {
		VeloDraw.fillRounded(context, x, y, w, h, radius, fill);
		float line = 1f / Math.max(1, ClientCompat.guiScale());   // one screen pixel
		VeloDraw.fillRounded(context, x + radius, (float) y, w - 2 * radius, line, 0f, GLASS_EDGE);
	}

	/** The corner radius of the title's big rows. */
	public static float radius() {
		size();
		return m(14);
	}

	/** A big heading with its capitals centred on {@code cy}, starting at {@code x}. */
	public static void heading(DrawContext context, String words, float x, float cy, int color) {
		size();
		var renderer = MinecraftClient.getInstance().textRenderer;
		TitleMenu.d1Text(context, renderer, TitleMenu.d1(words, "velo"), x, cy, 43f, color, 7);
	}

	public static int headingWidth(String words) {
		size();
		return MenuKit.width(MinecraftClient.getInstance().textRenderer, TitleMenu.d1(words, "velo"));
	}

	/** A small heading over a group of rows. */
	public static void section(DrawContext context, String words, int x, int y, int alpha) {
		MenuKit.text(context, MinecraftClient.getInstance().textRenderer, MenuKit.ui(words), x + 3, y, alpha << 24 | 0xC4C6CF);
	}

	/** A category row {x, y, w, h}: glass, the theme colour on the chosen one and under the pointer. */
	public static void navRow(DrawContext context, int[] r, String icon, String words, boolean on, int mouseX, int mouseY, String key, int alpha) {
		var renderer = MinecraftClient.getInstance().textRenderer;
		boolean hovered = !on && MenuKit.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
		float grow = MenuKit.hover(key, hovered);
		float round = Math.min(r[3] / 2f, radius());
		float fade = alpha / 255f;
		int accent = accent() & 0x00FFFFFF;
		sheet(context, r[0], r[1], r[2], r[3], round, on ? Math.round(0xD8 * fade) << 24 | accent : Math.round(0x94 * fade) << 24 | GLASS);
		if (grow > 0.01f) {
			VeloDraw.fillRounded(context, r[0], r[1], r[2], r[3], round, Math.round(0x90 * grow * fade) << 24 | accent);
		}
		int ink = alpha << 24 | (on || hovered ? ink(accent) & 0xFFFFFF : 0xE6E7EC);
		MenuKit.icon(context, icon, r[0] + 9, r[1] + (r[3] - 12) / 2, 12, ink);
		MenuKit.text(context, renderer, MenuKit.fit(renderer, MenuKit.ui(words), r[2] - 32), r[0] + 27, r[1] + (r[3] - MenuKit.CAP_UI) / 2, ink);
	}

	/** One of the title's buttons: glass, and the theme colour with a passing glint under the pointer (or if primary). */
	public static void button(DrawContext context, ClickableWidget widget, String words, int mouseX, int mouseY, boolean primary) {
		button(context, widget, words, null, false, false, mouseX, mouseY, primary);
	}

	/**
	 * A button on the title's place: dark glass that only lifts a little under the pointer, the main action filled with
	 * the accent. With an {@code icon} it stands before the words, or alone ({@code iconOnly}: the words appear above it
	 * while you point at it); {@code danger}: the icon turns red under the pointer.
	 */
	public static void button(DrawContext context, ClickableWidget widget, String words, String icon, boolean iconOnly, boolean danger,
			int mouseX, int mouseY, boolean primary) {
		size();
		var renderer = MinecraftClient.getInstance().textRenderer;
		int x = widget.getX(), y = widget.getY(), w = widget.getWidth(), h = widget.getHeight();
		boolean over = widget.active && (widget.isMouseOver(mouseX, mouseY) || widget.isFocused());
		float grow = MenuKit.hover(widget, over);
		float radius = Math.min(h / 2f, m(14));
		int accent = accent() & 0xFFFFFF;
		boolean main = primary && widget.active;
		sheet(context, x, y, w, h, radius, !widget.active ? 0x9C000000 | 0x1A1B20 : main ? 0xE6000000 | accent : 0xB0000000 | GLASS);
		if (grow > 0.01f) {
			VeloDraw.fillRounded(context, x, y, w, h, radius, Math.round(grow * (main ? 0x2A : 0x1A)) << 24 | 0xFFFFFF);
			if (!main) {
				VeloDraw.strokeRounded(context, x, y, w, h, radius, 1f, Math.round(grow * 0x48) << 24 | 0xFFFFFF);
			}
		}
		int color = !widget.active ? 0xFF8B8E97 : main ? ink(accent) : VeloAnim.lerpArgb(0xFFD6D8DE, 0xFFFFFFFF, grow);
		int iconColor = danger && over ? 0xFFFF6B75 : color;
		if (icon != null && iconOnly) {
			MenuKit.icon(context, icon, x + (w - 10) / 2, y + (h - 10) / 2, 10, iconColor);
			if (grow > 0.05f && !words.isEmpty()) {
				Text tip = MenuKit.ui(words);
				int tw = MenuKit.width(renderer, tip) + 10;
				int tx = x + (w - tw) / 2, ty = y - 15 - Math.round((1f - grow) * 3f);
				tx = Math.max(2, tx);
				int alpha = Math.round(grow * 255);
				VeloDraw.fillRounded(context, tx, ty, tw, 13, 4f, Math.round(grow * 0xF0) << 24 | 0x17181D);
				if (alpha > 8) {
					MenuKit.text(context, renderer, tip, tx + 5, ty + 3, alpha << 24 | 0xFFFFFF);
				}
			}
			return;
		}
		int iconW = icon == null ? 0 : 13;
		Text label = MenuKit.fit(renderer, main ? MenuKit.uiBold(words) : MenuKit.ui(words), w - 8 - iconW);
		int left = x + (w - MenuKit.width(renderer, label) - iconW) / 2;
		if (icon != null) {
			MenuKit.icon(context, icon, left, y + (h - 9) / 2, 9, iconColor);
		}
		MenuKit.text(context, renderer, label, left + iconW, y + (h - MenuKit.CAP_UI) / 2, color);
	}
}

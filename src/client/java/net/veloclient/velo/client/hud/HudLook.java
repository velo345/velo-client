package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.modules.hud.HudStyleModule;

/**
 * How HUD elements draw text and panels, following {@link HudStyleModule} (font, background, accent, shadow).
 * With that module off everything falls back to the pre-0.9.8 look: Minecraft font, no panel.
 *
 * <p>The common case is {@link #stat}: a value and a small unit ("247 FPS", "18 ms") as one element - bold value,
 * muted unit, on a pill when there's a background.
 */
public final class HudLook {

	private static final int PAD_X = 6;
	private static final int PAD_Y = 4;
	private static final int GLASS = 0x5A0C0C10;
	private static final int SOLID = 0xF0141418;

	/** The Velo plate: flat ink, no edge. The slanted accent only separates the members of a card. */
	private static final int PLATE = 0x8C0E0F14;
	private static final int HAIRLINE = 0x18FFFFFF;

	/** Members of a card draw no plate of their own: the card already has one. */
	static boolean inCard;

	private HudLook() {
	}

	static void enterCard() {
		inCard = true;
	}

	static void leaveCard() {
		inCard = false;
	}

	private static boolean velo() {
		HudStyleModule style = style();
		return style != null && style.background().equals("Velo");
	}

	/**
	 * Between two members of a card: the red slant between two pieces of text, a quiet hairline otherwise
	 * ({@code column}: a short line between two rows).
	 */
	static void divider(DrawContext context, int x, int y, int length, boolean column, boolean betweenText) {
		if (column) {
			context.fill(x + padX(), y, x + length - padX(), y + 1, HAIRLINE);
		} else if (length > 8) {
			if (betweenText) {
				slant(context, x - 2, y + 4, length - 8, 1.25f, 3f, accent());
			} else {
				context.fill(x, y + 7, x + 1, y + length - 7, HAIRLINE);
			}
		}
	}

	/** A leaning bar, drawn in screen pixels with softened edges (stair steps looked pixelated). */
	private static void slant(DrawContext context, float x, float y, float h, float w, float lean, int color) {
		int scale = Math.max(1, ClientCompat.guiScale()) * 2;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(1f / scale, 1f / scale);
		int rows = Math.max(2, Math.round(h * scale));
		float width = w * scale;
		int alpha = color >>> 24;
		for (int row = 0; row < rows; row++) {
			float left = lean * scale * (rows - 1 - row) / (rows - 1);
			float right = left + width;
			int from = (int) Math.ceil(left);
			int to = (int) Math.floor(right);
			context.fill(from, row, to, row + 1, color);
			if (from > left) {
				context.fill(from - 1, row, from, row + 1, Math.round(alpha * (from - left)) << 24 | color & 0xFFFFFF);
			}
			if (right > to) {
				context.fill(to, row, to + 1, row + 1, Math.round(alpha * (right - to)) << 24 | color & 0xFFFFFF);
			}
		}
		context.getMatrices().popMatrix();
	}

	private static void plate(DrawContext context, int x, int y, int w, int h, int radius) {
		VeloDraw.fillRounded(context, x, y, w, h, radius, PLATE);
	}

	private static HudStyleModule style() {
		HudStyleModule style = HudStyleModule.get();
		return style != null && style.isEnabled() ? style : null;
	}

	/** True when the 0.9.8 look is on (otherwise: vanilla font, no panels). */
	public static boolean on() {
		return style() != null;
	}

	public static String font() {
		HudStyleModule style = style();
		return style == null ? "Minecraft" : style.font();
	}

	/**
	 * The HUD fonts beyond Inter, by their name in HUD Style. All sit on the same baseline as Inter (shift 0) - Sora used
	 * the menus' display_sm, one pixel higher, so numbers stood above their units.
	 */
	private static final java.util.Map<String, String> FONT_IDS = java.util.Map.of("Sora", "hud_sora", "Space Grotesk", "hud_space_grotesk",
			"Poppins", "hud_poppins", "IBM Plex Sans", "hud_plex", "JetBrains Mono", "hud_mono", "Audiowide", "hud_audiowide");

	/** {@code s} in a HUD Style font by its name (the font menu shows each choice in its own font). */
	public static Text preview(String fontName, String s) {
		String id = FONT_IDS.get(fontName);
		return id != null ? MenuKit.inNamedFont(s, id) : fontName.equals("Inter") ? MenuKit.uiBold(s) : Text.literal(s);
	}

	// ---- Prepared text (2026-11) ----
	// HUD values ("247", "FPS", coordinates) mostly repeat between HUD passes, but every pass built a new Text, visited it
	// character by character, ran the bidi reorder and measured it again (~3 % of the render thread, all in the HUD pass
	// frames that set the 1 % lows). value()/label() now hand out the same Text per string and font, and text()/width()
	// reuse its visual order and width.

	//? if <26.1 {
	private record Prepared(net.minecraft.text.OrderedText ordered, int width) {
	}
	//?} else {
	/*private record Prepared(net.minecraft.util.FormattedCharSequence ordered, int width) {
	}
	*///?}

	// one map per kind, keyed by the string itself (a "kind + s" key built a new String on every lookup)
	private static final java.util.Map<String, Text> VALUE_TEXTS = new java.util.HashMap<>();
	private static final java.util.Map<String, Text> LABEL_TEXTS = new java.util.HashMap<>();
	private static final java.util.Map<Text, Prepared> PREPARED = new java.util.IdentityHashMap<>();
	private static String preparedFont = "";

	private static final boolean NO_TEXT_CACHE = Boolean.getBoolean("velo.noHudTextCache");

	private static Text shared(boolean value, String s) {
		if (NO_TEXT_CACHE) {
			return value ? makeValue(s) : makeLabel(s);
		}
		String f = font();
		if (!f.equals(preparedFont) || VALUE_TEXTS.size() + LABEL_TEXTS.size() > 2048) {
			// a new HUD font, or a lot of one-off strings (timers, coordinates): start over
			VALUE_TEXTS.clear();
			LABEL_TEXTS.clear();
			PREPARED.clear();
			preparedFont = f;
		}
		java.util.Map<String, Text> texts = value ? VALUE_TEXTS : LABEL_TEXTS;
		Text text = texts.get(s);
		if (text == null) {
			text = value ? makeValue(s) : makeLabel(s);
			texts.put(s, text);
			PREPARED.put(text, null);
		}
		return text;
	}

	/** The visual order + width of a shared Text, worked out on first use (null for any other Text). */
	private static Prepared prepared(Text text) {
		if (!PREPARED.containsKey(text)) {
			return null;
		}
		Prepared p = PREPARED.get(text);
		if (p == null) {
			//? if <26.1 {
			var ordered = text.asOrderedText();
			//?} else {
			/*var ordered = text.getVisualOrderText();
			*///?}
			p = new Prepared(ordered, MinecraftClient.getInstance().textRenderer.getWidth(ordered));
			PREPARED.put(text, p);
		}
		return p;
	}

	/** A value in the HUD font, bold. */
	public static Text value(String s) {
		return shared(true, s);
	}

	private static Text makeValue(String s) {
		return preview(font(), s);
	}

	/** Legends on keycaps and the realistic mouse: always a Velo font, also with HUD Style off or on "Minecraft". */
	public static Text legend(String s) {
		return fontActive() ? value(s) : MenuKit.inFont(Text.literal(s), false);
	}

	/** Draws a {@link #legend} centred on {@code cx}, flat (no text shadow), its capitals centred on {@code cy}. */
	public static void legendCentred(DrawContext context, Text t, float cx, float cy, float maxWidth, int color) {
		float w = exactWidth(t);
		float scale = w > maxWidth ? maxWidth / w : 1f;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(cx - w * scale / 2f, cy - 3.5f * scale);
		context.getMatrices().scale(scale, scale);
		MenuKit.text(context, MinecraftClient.getInstance().textRenderer, t, 0, 0, color);
		context.getMatrices().popMatrix();
	}

	/** Secondary text (units, names) in the HUD font (Inter next to Sora, as before). */
	public static Text label(String s) {
		return shared(false, s);
	}

	private static Text makeLabel(String s) {
		return switch (font()) {
			case "Inter", "Sora" -> MenuKit.ui(s);
			case "Minecraft" -> Text.literal(s);
			default -> preview(font(), s);
		};
	}

	private static Text inHudFont(Text t) {
		String id = FONT_IDS.get(font());
		return id != null ? MenuKit.inNamedFont(t, id) : MenuKit.inFont(t, false);
	}

	/**
	 * A large number in the HUD font, from its own atlas (scaling up the small one blurred it). It sits on the same baseline
	 * as a {@link #label} drawn at the same {@code y}. Returns its width.
	 */
	public static int drawBig(DrawContext context, String s, int x, int y, int color) {
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		if (font().equals("Minecraft")) {
			Text text = Text.literal(s);
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(x, y - 7);
			context.getMatrices().scale(2f, 2f);
			MenuKit.text(context, renderer, text, 0, 0, color);
			context.getMatrices().popMatrix();
			return MenuKit.width(renderer, text) * 2;
		}
		Text text = MenuKit.inNamedFont(s, FONT_IDS.getOrDefault(font(), "hud_inter") + "_xl");
		MenuKit.text(context, renderer, text, x, y, color);
		return MenuKit.width(renderer, text);
	}

	/** Line height of HUD text. */
	public static int lineHeight() {
		return font().equals("Minecraft") ? MinecraftClient.getInstance().textRenderer.fontHeight - 1 : MenuKit.H_UI;
	}

	/** True when HUD text uses Velo's fonts (style on and not the Minecraft font). */
	private static boolean fontActive() {
		return style() != null && !font().equals("Minecraft");
	}

	/**
	 * Every HUD element draws its text through this (instead of drawing with the vanilla font itself), so the whole HUD switches
	 * font together. Off / Minecraft font: exactly the vanilla call.
	 */
	public static void draw(DrawContext context, String s, int x, int y, int color) {
		if (tracking) {
			track(x + measure(s), y);
		}
		if (!fontActive()) {
			context.drawTextWithShadow(MinecraftClient.getInstance().textRenderer, s, x, y, color);
			return;
		}
		text(context, value(s), x, y + 1, color);
	}

	public static void draw(DrawContext context, Text t, int x, int y, int color) {
		if (tracking) {
			track(x + measure(t), y);
		}
		if (!fontActive()) {
			context.drawTextWithShadow(MinecraftClient.getInstance().textRenderer, t, x, y, color);
			return;
		}
		text(context, inHudFont(t), x, y + 1, color);
	}

	/** While on, {@link #draw} notes how far right and down the text reaches (see {@link Plated}). */
	private static boolean tracking;
	private static int trackRight;
	private static int trackBottom;

	private static void track(int right, int y) {
		trackRight = Math.max(trackRight, right);
		trackBottom = Math.max(trackBottom, y + 9);
	}

	static void startTracking() {
		tracking = true;
		trackRight = Integer.MIN_VALUE;
		trackBottom = Integer.MIN_VALUE;
	}

	/** Width and height of the text drawn since {@link #startTracking}, from x/y; zeroes when none was. */
	static int[] stopTracking(int x, int y) {
		tracking = false;
		return trackRight == Integer.MIN_VALUE ? new int[2] : new int[] { Math.max(0, trackRight - x), Math.max(0, trackBottom - y) };
	}

	/** The own background of an element that has that option: the Velo plate, or the plain dark box in the other looks. */
	public static void box(DrawContext context, int x, int y, int w, int h, int radius) {
		if (inCard) {
			return;
		}
		if (velo()) {
			plate(context, x, y, w, h, Math.min(radius, 4));
			return;
		}
		VeloDraw.fillRounded(context, x, y, w, h, radius, 0x90101014);
	}

	/** The width {@link #draw} will draw {@code s} at. */
	public static int measure(String s) {
		return fontActive() ? width(value(s)) : MinecraftClient.getInstance().textRenderer.getWidth(s);
	}

	public static int measure(Text t) {
		return fontActive() ? width(inHudFont(t)) : MinecraftClient.getInstance().textRenderer.getWidth(t);
	}

	public static int width(Text text) {
		Prepared p = prepared(text);
		return p != null ? p.width() : MinecraftClient.getInstance().textRenderer.getWidth(text);
	}

	/** {@link #width} without rounding up - TTF glyphs have fractional widths, and centring on the rounded one leans left. */
	public static float exactWidth(Text text) {
		//? if <26.1 {
		return MinecraftClient.getInstance().textRenderer.getTextHandler().getWidth(text);
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().font.getSplitter().stringWidth(text);
		*///?}
	}

	public static boolean hasBackground() {
		HudStyleModule style = style();
		return style != null && !style.background().equals("None");
	}

	public static int accent() {
		HudStyleModule style = style();
		return style == null ? 0xFFFF4444 : style.accent() | 0xFF000000;
	}

	/**
	 * A module's own colour setting against the global style: once the player changed it from the module's default it wins
	 * (that one module looks the way they set it), otherwise the style's {@code styled} colour applies while HUD Style is on.
	 */
	public static int own(int value, int moduleDefault, int styled) {
		return value != moduleDefault || !on() ? value : styled;
	}

	public static void text(DrawContext context, Text text, int x, int y, int color) {
		HudStyleModule style = style();
		net.minecraft.client.font.TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		Prepared p = prepared(text);
		if (p != null) {
			if (style == null || style.shadow() && !velo()) {
				context.drawTextWithShadow(textRenderer, p.ordered(), x, y, color);
			} else {
				MenuKit.textOrdered(context, textRenderer, p.ordered(), x, y, color);
			}
			return;
		}
		if (style == null || style.shadow() && !velo()) {
			context.drawTextWithShadow(textRenderer, text, x, y, color);
		} else {
			MenuKit.text(context, textRenderer, text, x, y, color);
		}
	}

	/** The menus' glass, for the HUD: a light tint over real blur (the blur goes behind every glass panel - see HudManager). */
	public static void glassPanel(DrawContext context, int x, int y, int w, int h, int radius) {
		record(context, x, y, w, h, radius);
		if (glassBlur()) {
			frost(context, x, y, w, h, radius);
		}
		VeloDraw.fillRounded(context, x, y, w, h, radius, 0x5C141418);
	}

	private static void frost(DrawContext context, int x, int y, int w, int h, int radius) {
		//? if >=1.21.5 {
		var m = context.getMatrices();
		org.joml.Vector2f a = m.transformPosition(x, y, new org.joml.Vector2f());
		org.joml.Vector2f b = m.transformPosition(x + w, y + h, new org.joml.Vector2f());
		float scale = Math.abs(b.x - a.x) / Math.max(1, w);
		net.veloclient.velo.client.gui.glass.SharpFrame.frost(context, Math.min(a.x, b.x), Math.min(a.y, b.y), Math.abs(b.x - a.x), Math.abs(b.y - a.y), radius * scale);
		//?}
	}

	// ---- where the glass panels are (screen pixels), collected while the HUD draws; the blur goes behind them next frame
	private static java.util.List<int[]> rectSink;
	private static java.util.List<int[]> lastRects = java.util.List.of();

	public static void beginRects() {
		net.veloclient.velo.client.gui.glass.SharpFrame.newHudFrame();
		rectSink = new java.util.ArrayList<>();
	}

	public static void endRects() {
		if (rectSink != null) {
			lastRects = rectSink;
		}
		rectSink = null;
	}

	public static java.util.List<int[]> rects() {
		return lastRects;
	}

	/** HUD Style "Glass": real blur behind the panels. */
	public static boolean glassBlur() {
		HudStyleModule style = style();
		return style != null && style.background().equals("Glass");
	}

	private static void record(DrawContext context, int x, int y, int w, int h, int radius) {
		if (rectSink == null) {
			return;
		}
		//? if >=1.21.5 {
		var m = context.getMatrices();
		org.joml.Vector2f a = m.transformPosition(x, y, new org.joml.Vector2f());
		org.joml.Vector2f b = m.transformPosition(x + w, y + h, new org.joml.Vector2f());
		float scale = Math.abs(b.x - a.x) / Math.max(1, w);
		rectSink.add(new int[] {Math.round(Math.min(a.x, b.x)), Math.round(Math.min(a.y, b.y)), Math.round(Math.abs(b.x - a.x)), Math.round(Math.abs(b.y - a.y)),
				Math.round(radius * scale)});
		//?}
	}

	/** A glass panel with its own corner radius (the Mouse style's body). */
	public static void stylePanel(DrawContext context, int x, int y, int w, int h, int radius) {
		HudStyleModule style = style();
		if (velo()) {
			plate(context, x, y, w, h, Math.min(radius, 4));
			return;
		}
		if (style != null && style.background().equals("Solid")) {
			VeloDraw.fillRounded(context, x, y, w, h, radius, SOLID);
			VeloDraw.strokeRounded(context, x, y, w, h, radius, 0x1CFFFFFF);
			return;
		}
		glassPanel(context, x, y, w, h, radius);
	}

	/** The element's panel in the HUD Style's look - glass when the HUD Style has no background of its own. */
	public static void stylePanel(DrawContext context, int x, int y, int w, int h) {
		HudStyleModule style = style();
		int radius = style == null || style.rounded() ? Math.min(h / 2, 6) : 2;
		if (velo()) {
			plate(context, x, y, w, h, Math.min(radius, 4));
			return;
		}
		if (style != null && style.background().equals("Solid")) {
			VeloDraw.fillRounded(context, x, y, w, h, radius, SOLID);
			VeloDraw.strokeRounded(context, x, y, w, h, radius, 0x1CFFFFFF);
			return;
		}
		glassPanel(context, x, y, w, h, radius);
	}

	/** The panel behind an element, per the style (nothing without a background). */
	public static void panel(DrawContext context, int x, int y, int w, int h) {
		HudStyleModule style = style();
		if (inCard || style == null || style.background().equals("None")) {
			return;
		}
		int radius = style.rounded() ? Math.min(h / 2, 7) : 2;
		if (velo()) {
			plate(context, x, y, w, h, Math.min(radius, 4));
			return;
		}
		if (!style.background().equals("Solid")) {
			glassPanel(context, x, y, w, h, radius);   // 2026-11-25: the same glass as the menus
			return;
		}
		VeloDraw.fillRounded(context, x, y, w, h, radius, SOLID);
		VeloDraw.strokeRounded(context, x, y, w, h, radius, 0x1CFFFFFF);
	}

	/** Extra width an element gets from its panel. */
	public static int padX() {
		return hasBackground() ? velo() ? PAD_X + 1 : PAD_X : 0;
	}

	public static int padY() {
		return hasBackground() ? PAD_Y : 0;
	}

	// ---- "247 FPS" ----

	private static final java.util.Map<String, String> UPPER = new java.util.HashMap<>();

	/** Units in small capitals on the Velo plate ("240 FPS", "18 MS"). */
	private static Text unitText(String unit) {
		return label(velo() ? UPPER.computeIfAbsent(unit, u -> u.toUpperCase(java.util.Locale.ROOT)) : unit);
	}

	public static int statWidth(String value, String unit) {
		int w = width(value(value));
		if (unit != null && !unit.isEmpty()) {
			w += 3 + width(unitText(unit));
		}
		return w + padX() * 2;
	}

	public static int statHeight() {
		return lineHeight() + padY() * 2;
	}

	/** A value with a muted unit after it, as one HUD element (unit may be null). */
	public static void stat(DrawContext context, int x, int y, String value, String unit, int valueColor) {
		int w = statWidth(value, unit);
		panel(context, x, y, w, statHeight());
		int tx = x + padX();
		int ty = y + padY();
		Text v = value(value);
		text(context, v, tx, ty, valueColor);
		if (unit != null && !unit.isEmpty()) {
			text(context, unitText(unit), tx + width(v) + 3, ty, on() ? 0xFFB4B4BE : valueColor);
		}
	}

	/** A plain line of text in the HUD font on the HUD panel. */
	public static void line(DrawContext context, int x, int y, String s, int color) {
		Text t = value(s);
		panel(context, x, y, width(t) + padX() * 2, statHeight());
		text(context, t, x + padX(), y + padY(), color);
	}

	public static int lineWidth(String s) {
		return width(value(s)) + padX() * 2;
	}
}

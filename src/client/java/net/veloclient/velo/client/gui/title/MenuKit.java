package net.veloclient.velo.client.gui.title;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.widget.VeloNavIcons;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The 0.9.7 menu look shared by the title screen and the pause menu (and the redesigned Velo screens): Sora for
 * headings, Inter for text, JetBrains Mono for numbers and keys; graphite glass panels with a hairline edge; the
 * theme accent only for what's primary or active. Same tokens as the launcher.
 */
public final class MenuKit {

	public static final int TEXT = 0xFFEDE6E6;
	public static final int TEXT_2 = 0xFFB3A8A9;
	public static final int TEXT_3 = 0xFF8E8384;
	public static final int PANEL = 0xC4101113;
	public static final int SURFACE_2 = 0x0FFFFFFF;
	public static final int HAIRLINE = 0x17FFFFFF;
	public static final int GREEN = 0xFF3DDC97;
	public static final int GOLD = 0xFFF7C04A;
	public static final int BLUE = 0xFF5AA9FF;
	public static final int RED_TEXT = 0xFFFF7A7E;

	private static final Identifier LOGO = Identifier.of("velo-client", "textures/icon/logo.png");
	private static final Identifier DISPLAY = Identifier.of("velo-client", "display");
	private static final Identifier DISPLAY_SM = Identifier.of("velo-client", "display_sm");
	private static final Identifier DISPLAY_LG = Identifier.of("velo-client", "display_lg");
	private static final Identifier HERO = Identifier.of("velo-client", "hero");
	private static final Identifier UI_SM = Identifier.of("velo-client", "ui_sm");
	private static final Identifier MONO = Identifier.of("velo-client", "mono");
	private static final Identifier UI = Identifier.of("velo-client", "ui");
	private static final Identifier UI_BOLD = Identifier.of("velo-client", "ui_bold");

	/** Line heights of the fonts above, in GUI pixels (for centring text in a row). */
	public static final int H_DISPLAY = 10;
	public static final int H_DISPLAY_SM = 8;
	public static final int H_DISPLAY_LG = 14;
	public static final int H_HERO = 21;
	public static final int H_MONO = 6;
	public static final int H_UI = 8;
	/** What the eye centres on in the UI fonts: capitals run from y to y + 6, so centring by the line height sits a pixel high. */
	public static final int CAP_UI = 6;

	private MenuKit() {
	}

	// ---- Colours ----

	/** Velo+ Customize: an accent for the screen being drawn (0xRRGGBB), -1 for the theme's. Set and cleared around one render. */
	public static int accentOverride = -1;

	public static int accent() {
		if (net.veloclient.velo.client.gui.widget.VeloStyle.glass()) {
			return net.veloclient.velo.client.gui.glass.GlassPrefs.accent();   // glass: the accent from Settings > Theme (white by default)
		}
		return accentOverride >= 0 ? accentOverride | 0xFF000000 : ThemeManager.active().accentStart() | 0xFF000000;
	}

	/** The accent lifted for text on dark glass (readable even for dark accents). */
	public static int accentText() {
		return VeloAnim.lerpArgb(accent(), 0xFFFFFFFF, 0.28f);
	}

	public static int onAccent() {
		if (net.veloclient.velo.client.gui.widget.VeloStyle.glass()) {
			return net.veloclient.velo.client.gui.glass.GlassPrefs.onAccent();
		}
		return ThemeManager.active().onAccent();
	}

	// ---- Fonts ----

	public static Text display(String s) {
		return font(s, DISPLAY);
	}

	public static Text displaySm(String s) {
		return font(s, DISPLAY_SM);
	}

	public static Text displayLg(String s) {
		return font(s, DISPLAY_LG);
	}

	/** Inter SemiBold 7 - kickers ("WINGS · AFTERLIFE"), section labels and counts, like the launcher's small caps. */
	public static Text small(String s) {
		return font(s, UI_SM);
	}

	/** Sora Bold 26 - store hero titles. */
	public static Text hero(String s) {
		return font(s, HERO);
	}

	public static Text mono(String s) {
		return font(s, MONO);
	}

	/** Window titles: Geist SemiBold, a size up (crisp per GUI scale). */
	public static Text title13(String s) {
		return font(s, Identifier.of("velo-client", "menu_title"));
	}

	/** {@code s} in any Velo font by its id path (e.g. {@code dr_r_5}). */
	public static Text inFont(String s, String fontPath) {
		return font(s, Identifier.of("velo-client", fontPath));
	}

	public static Text ui(String s) {
		return font(s, UI);
	}

	public static Text uiBold(String s) {
		return font(s, UI_BOLD);
	}

	/** {@code text} (a vanilla button label, any language) in the given Velo font, keeping its words. */
	public static Text restyle(Text text, boolean bold) {
		return font(plainLabel(text.getString(), ""), bold ? UI_BOLD : UI);
	}

	/**
	 * A vanilla button label as plain words for Velo's own menus. Server resource packs re-word vanilla's buttons with
	 * private-use characters that their pack draws as pictures (a logo above "Back to Game", info boxes under
	 * "Disconnect"), placed for vanilla's layout - in Velo's menus they landed in the wrong places (VELO-185). Those
	 * characters are dropped; when no words are left, {@code fallback} is used instead.
	 */
	public static String plainLabel(String label, String fallback) {
		if (label == null) {
			return fallback;
		}
		StringBuilder out = new StringBuilder(label.length());
		boolean words = false;
		for (int i = 0; i < label.length(); ) {
			int cp = label.codePointAt(i);
			i += Character.charCount(cp);
			boolean privateUse = cp >= 0xE000 && cp <= 0xF8FF || cp >= 0xF0000;
			if (privateUse || Character.getType(cp) == Character.FORMAT || Character.isISOControl(cp)) {
				continue;
			}
			words |= Character.isLetterOrDigit(cp);
			out.appendCodePoint(cp);
		}
		String plain = SPACES.matcher(out).replaceAll(" ").strip();
		return words ? plain : fallback;
	}

	/** Runs of whitespace ({@link #plainLabel} runs for every button every frame: compiled once). */
	private static final java.util.regex.Pattern SPACES = java.util.regex.Pattern.compile("\\s+");

	/** {@code text} keeping its own colours and formatting, in Inter semibold - or Sora when {@code sora} (the HUD's fonts). */
	//? if <26.1 {
	public static Text inFont(Text text, boolean sora) {
		var copy = text.copy();
		copy.setStyle(copy.getStyle().withFont(new net.minecraft.text.StyleSpriteSource.Font(sora ? DISPLAY_SM : UI_BOLD)));
		return copy;
	}
	//?} else {
	/*public static Text inFont(Text text, boolean sora) {
		var copy = text.copy();
		copy.setStyle(copy.getStyle().withFont(new net.minecraft.network.chat.FontDescription.Resource(sora ? DISPLAY_SM : UI_BOLD)));
		return copy;
	}
	*///?}

	/** {@code s} / {@code text} in one of Velo's fonts by name ("hud_sora", "ui_bold"...), keeping the text's own styling. */
	public static Text inNamedFont(String s, String fontPath) {
		return font(s, Identifier.of("velo-client", fontPath));
	}

	//? if <26.1 {
	public static Text inNamedFont(Text text, String fontPath) {
		var copy = text.copy();
		copy.setStyle(copy.getStyle().withFont(new net.minecraft.text.StyleSpriteSource.Font(Identifier.of("velo-client", fontPath))));
		return copy;
	}
	//?} else {
	/*public static Text inNamedFont(Text text, String fontPath) {
		var copy = text.copy();
		copy.setStyle(copy.getStyle().withFont(new net.minecraft.network.chat.FontDescription.Resource(Identifier.of("velo-client", fontPath))));
		return copy;
	}
	*///?}

	//? if <26.1 {
	private static Text font(String s, Identifier id) {
		return Text.literal(s).setStyle(Style.EMPTY.withFont(new net.minecraft.text.StyleSpriteSource.Font(id)));
	}
	//?} else {
	/*private static Text font(String s, Identifier id) {
		return Text.literal(s).setStyle(Style.EMPTY.withFont(new net.minecraft.network.chat.FontDescription.Resource(id)));
	}
	*///?}

	public static int width(TextRenderer renderer, Text text) {
		return renderer.getWidth(text);
	}

	/** Text without the vanilla drop shadow. */
	public static void text(DrawContext context, TextRenderer renderer, Text text, int x, int y, int color) {
		context.drawText(renderer, text, x, y, color, false);
	}

	/** Already reordered text (cached by the HUD) without the drop shadow. */
	//? if <26.1 {
	public static void textOrdered(DrawContext context, TextRenderer renderer, net.minecraft.text.OrderedText text, int x, int y, int color) {
	//?} else {
	/*public static void textOrdered(DrawContext context, TextRenderer renderer, net.minecraft.util.FormattedCharSequence text, int x, int y, int color) {
	*///?}
		context.drawText(renderer, text, x, y, color, false);
	}

	/** Text cut with "..." only as a last resort, at {@code maxWidth}. */
	public static Text fit(TextRenderer renderer, Text text, int maxWidth) {
		if (renderer.getWidth(text) <= maxWidth) {
			return text;
		}
		String s = text.getString();
		Style style = text.getStyle();
		for (int n = s.length() - 1; n > 0; n--) {
			Text cut = Text.literal(s.substring(0, n).stripTrailing() + "...").setStyle(style);
			if (renderer.getWidth(cut) <= maxWidth) {
				return cut;
			}
		}
		return Text.literal("...").setStyle(style);
	}

	/**
	 * A tile's name, whole: centred in the {@code width} x 18 strip at {@code (x, y)}, on two lines when it needs them
	 * and drawn smaller when a single word is still too wide. Never cut off with dots.
	 */
	public static void tileName(DrawContext context, TextRenderer renderer, String name, int x, int y, int width, int color) {
		java.util.List<String> lines = new java.util.ArrayList<>();
		String[] words = name.trim().split(" ");
		if (renderer.getWidth(small(name)) <= width || words.length == 1) {
			lines.add(name.trim());
		} else {
			// the break that makes the longer line shortest
			int best = Integer.MAX_VALUE;
			for (int n = 1; n < words.length; n++) {
				String a = String.join(" ", java.util.Arrays.copyOfRange(words, 0, n));
				String b = String.join(" ", java.util.Arrays.copyOfRange(words, n, words.length));
				int longest = Math.max(renderer.getWidth(small(a)), renderer.getWidth(small(b)));
				if (longest < best) {
					best = longest;
					lines.clear();
					lines.add(a);
					lines.add(b);
				}
			}
		}
		int widest = 1;
		for (String line : lines) {
			widest = Math.max(widest, renderer.getWidth(small(line)));
		}
		float scale = Math.min(1f, width / (float) widest);
		float top = y + (18 - lines.size() * 9 * scale) / 2f;
		for (int n = 0; n < lines.size(); n++) {
			Text line = small(lines.get(n));
			float left = x + (width - renderer.getWidth(line) * scale) / 2f;
			float down = top + n * 9 * scale;
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(left, down);
			context.getMatrices().scale(scale, scale);
			text(context, renderer, line, 0, 0, color);
			context.getMatrices().popMatrix();
		}
	}

	/** The whole line, made smaller when it is wider than {@code width}: never cut. */
	public static void fitted(DrawContext context, TextRenderer renderer, Text text, int x, int y, int width, int color) {
		int full = renderer.getWidth(text);
		if (full <= width) {
			text(context, renderer, text, x, y, color);
			return;
		}
		float scale = width / (float) full;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate((float) x, y + 4f * (1f - scale));
		context.getMatrices().scale(scale, scale);
		text(context, renderer, text, 0, 0, color);
		context.getMatrices().popMatrix();
	}

	/** A sentence on up to two lines around {@code centerY}, made smaller until it fits: never cut. */
	public static void sentence(DrawContext context, TextRenderer renderer, String text, int x, int centerY, int width, int color) {
		float scale = 1f;
		java.util.List<Text> lines = wrap(renderer, text, MenuKit::ui, width);
		while (lines.size() > 2 && scale > 0.6f) {
			scale -= 0.05f;
			lines = wrap(renderer, text, MenuKit::ui, (int) (width / scale));
		}
		float top = centerY - lines.size() * 9 * scale / 2f;
		for (int n = 0; n < lines.size(); n++) {
			context.getMatrices().pushMatrix();
			context.getMatrices().translate((float) x, top + n * 9 * scale);
			context.getMatrices().scale(scale, scale);
			text(context, renderer, lines.get(n), 0, 0, color);
			context.getMatrices().popMatrix();
		}
	}

	/** Word-wraps {@code text} measured in the font {@code style} applies (Sora is wider than the default font). */
	public static java.util.List<Text> wrap(TextRenderer renderer, String text, java.util.function.Function<String, Text> style, int maxWidth) {
		java.util.List<Text> lines = new java.util.ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			String candidate = line.length() == 0 ? word : line + " " + word;
			if (line.length() > 0 && renderer.getWidth(style.apply(candidate)) > maxWidth) {
				lines.add(style.apply(line.toString()));
				line = new StringBuilder(word);
			} else {
				line = new StringBuilder(candidate);
			}
		}
		if (line.length() > 0) {
			lines.add(style.apply(line.toString()));
		}
		return lines;
	}

	// ---- Shapes ----

	/** Easter egg: the logo was clicked 10 times on the title screen - gold for the rest of the session. */
	public static boolean goldLogo;
	private static final Identifier LOGO_GOLD = Identifier.of("velo-client", "textures/icon/logo_gold.png");

	public static void logo(DrawContext context, int x, int y, int size) {
		context.drawTexture(RenderPipelines.GUI_TEXTURED, goldLogo ? LOGO_GOLD : LOGO, x, y, 0f, 0f, size, size, 500, 500, 500, 500);
	}

	/** An empty page, the launcher's way: an icon on a soft disc, one line that says what's missing, one that says why. */
	public static int emptyState(DrawContext context, TextRenderer renderer, String icon, String title, String sub, int centerX, int y, int maxWidth) {
		VeloDraw.fillCircle(context, centerX, y + 18, 18f, 0x14FFFFFF);
		icon(context, icon, centerX - 8, y + 10, 16, TEXT_2);
		Text head = fit(renderer, uiBold(title), maxWidth);
		text(context, renderer, head, centerX - width(renderer, head) / 2, y + 46, TEXT);
		int lineY = y + 60;
		for (Text line : wrap(renderer, sub, MenuKit::ui, Math.min(260, maxWidth))) {
			text(context, renderer, line, centerX - width(renderer, line) / 2, lineY, TEXT_3);
			lineY += 11;
		}
		return lineY;
	}

	public static void icon(DrawContext context, String key, int x, int y, int size, int color) {
		context.drawTexture(RenderPipelines.GUI_TEXTURED, VeloNavIcons.of(key), x, y, 0f, 0f, size, size, 1024, 1024, 1024, 1024, color);
	}

	public static void texture(DrawContext context, Identifier texture, int x, int y, int size, int sourceSize) {
		context.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x, y, 0f, 0f, size, size, sourceSize, sourceSize, sourceSize, sourceSize);
	}

	/** A glass card: dark translucent fill and a hairline edge (no drop shadow: it read as dirt over the world). */
	/** When set (the pause menu, while it draws), every panel's rect is collected here - the blur goes behind them. */
	public static java.util.List<int[]> panelSink;
	/** The pause menu's slide-in offset while it draws a column: the blur behind a panel follows the panel (VELO-183). */
	public static int sinkOffsetX;

	/** A navigation row in the title screen's glass: a faint fill and a light along its top edge. */
	public static void glassRow(DrawContext context, int x, int y, int w, int h, boolean hovered) {
		VeloDraw.fillRounded(context, x, y, w, h, 7, hovered ? 0x1FFFFFFF : 0x0CFFFFFF);
		VeloDraw.fillRounded(context, x + 7, y, w - 14, 0.5f, 0f, 0x1EFFFFFF);
	}

	/** {@link #glassRow} eased: {@code t} is the hover fade (0..1). */
	public static void glassRow(DrawContext context, int x, int y, int w, int h, float t) {
		VeloDraw.fillRounded(context, x, y, w, h, 7, net.veloclient.velo.client.gui.widget.VeloAnim.lerpArgb(0x0CFFFFFF, 0x1FFFFFFF, t));
		VeloDraw.fillRounded(context, x + 7, y, w - 14, 0.5f, 0f, 0x1EFFFFFF);
	}

	/** The picked navigation row: the same slight glass, brighter and tinted with the accent - never a solid slab. */
	public static void pickedRow(DrawContext context, int x, float y, int w, int h, int alpha) {
		VeloDraw.fillRounded(context, x, y, w, h, 7, 0x00FFFFFF | (alpha * 0x1F / 255) << 24);
		VeloDraw.fillRounded(context, x, y, w, h, 7, VeloUi.withAlpha(accent(), alpha * 0x59 / 255));
		VeloDraw.fillRounded(context, x + 7, y, w - 14, 0.5f, 0f, 0x00FFFFFF | (alpha * 0x59 / 255) << 24);
	}

	public static void panel(DrawContext context, int x, int y, int w, int h, int radius) {
		// only while the pause menu is the open screen: the sink stays set after it, and every Velo screen opened from it
		// (the Locker...) kept adding its panels every frame - back in the menu thousands were frosted at once and the
		// game froze (reported 2026-11-28)
		if (panelSink != null && panelSink.size() < 64 && net.veloclient.velo.client.util.ClientCompat.currentScreen()
				instanceof net.minecraft.client.gui.screen.GameMenuScreen) {
			boolean g = net.veloclient.velo.client.gui.widget.VeloStyle.glass();
			panelSink.add(new int[] {x + sinkOffsetX, y, w, h, g ? Math.round(net.veloclient.velo.client.gui.glass.GlassPrefs.radius(radius)) : radius});
		}
		if (net.veloclient.velo.client.gui.widget.VeloStyle.glass()) {
			// the glass of the menus: no drop shadow (it showed through), light edge, light along the top
			float r = net.veloclient.velo.client.gui.glass.GlassPrefs.radius(radius);
			VeloDraw.fillRounded(context, x, y, w, h, r, net.veloclient.velo.client.gui.glass.GlassPrefs.tint(0xA6141418));
			VeloDraw.strokeRounded(context, x, y, w, h, r, 1f, 0x26FFFFFF);
			int ri = Math.round(r);
			if (w > ri * 2) {
				context.fill(x + ri, y, x + w - ri, y + 1, 0x33FFFFFF);
			}
			return;
		}
		VeloDraw.fillRounded(context, x, y, w, h, radius, PANEL);
		VeloDraw.strokeRounded(context, x, y, w, h, radius, HAIRLINE);
	}

	/** An inner tile on a panel. */
	public static void tile(DrawContext context, int x, int y, int w, int h, int radius) {
		VeloDraw.fillRounded(context, x, y, w, h, radius, net.veloclient.velo.client.gui.widget.VeloStyle.glassOr(SURFACE_2, 0x14FFFFFF));
	}

	public static void hairline(DrawContext context, int x, int y, int w) {
		context.fill(x, y, x + w, y + 1, HAIRLINE);
	}

	/** An on/off switch in a 16x9 slot, a little larger than the slot around its centre. */
	public static void toggle(DrawContext context, int x, int y, float progress) {
		net.veloclient.velo.client.gui.widget.VeloToggle.drawSwitch(context, x - 4, y - 1, 20, 11, progress, 0f);
	}

	/** Words on a white button. */
	public static final int DARK_TEXT = 0xFF17141A;

	/** The white button of the menus: a darker lip under the face, so it reads as something you press. */
	public static void whiteButton(DrawContext context, int x, int y, int w, int h, float hover) {
		boolean glass = net.veloclient.velo.client.gui.widget.VeloStyle.glass();
		float r = glass ? h / 2f : 7f;
		VeloDraw.fillRounded(context, x, y, w, h, r, glass ? 0xFFD3D7E0 : 0xFFB5AFB8);
		int face = h - 2;
		VeloDraw.fillRounded(context, x, y, w, face, glass ? face / 2f : 7f,
				VeloAnim.lerpArgb(glass ? 0xFFF5F6F9 : 0xFFF4F2F5, 0xFFFFFFFF, hover));
	}

	/** A keyboard key hint ("ESC", "R-SHIFT") in mono, right-aligned at {@code right}. */
	public static void keyHint(DrawContext context, TextRenderer renderer, String key, int right, int y, int color) {
		if (key == null || key.isEmpty()) {
			return;
		}
		Text t = mono(key);
		text(context, renderer, t, right - renderer.getWidth(t), y, color);
	}

	// ---- Motion ----

	private static final Map<Object, double[]> HOVER = new WeakHashMap<>();

	/** Eased 0..1 hover progress per object (a widget, a hotspot), stepped every frame it's asked. */
	public static float hover(Object key, boolean hovered) {
		// [0] the fade, [1] the last frame in nanoseconds. A double on purpose: as milliseconds-since-boot in a float the
		// time only moved in 16 ms steps after a couple of days of uptime, and every hover fade stuttered.
		double[] state = HOVER.computeIfAbsent(key, k -> new double[] {0, 0, 0});
		// [2] was it hovered last frame - a new hover plays the soft hover sound (2026-11-25)
		if (hovered && state[2] == 0) {
			net.veloclient.velo.client.sound.VeloUiSounds.hoverSoft();
		}
		state[2] = hovered ? 1 : 0;
		long now = System.nanoTime();
		float dt = state[1] == 0 ? 0f : (float) Math.min(0.1, (now - state[1]) / 1e9);
		state[1] = now;
		state[0] = VeloAnim.step((float) state[0], hovered ? 1f : 0f, dt);
		return (float) state[0];
	}

	public static boolean inside(int mouseX, int mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}

	/** A horizontal fade (for the dark scrim behind a menu column): {@code left} at x to {@code right} at x + w. */
	public static void hGradient(DrawContext context, int x, int y, int w, int h, int left, int right) {
		int steps = Math.max(1, Math.min(48, w / 4));
		for (int i = 0; i < steps; i++) {
			int x0 = x + w * i / steps;
			int x1 = x + w * (i + 1) / steps;
			context.fill(x0, y, x1, y + h, VeloAnim.lerpArgb(left, right, (i + 0.5f) / steps));
		}
	}
}

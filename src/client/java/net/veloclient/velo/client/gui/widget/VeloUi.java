package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.theme.Theme;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Small immediate-mode helpers shared by the Friends/Waypoints screens and the notification
 * popups: hit-testable rectangles, pill buttons, string trimming/wrapping. Those screens draw most
 * of their rows themselves (rows change every second with presence/messages, so rebuilding widget
 * trees each update would just churn) and only use real widgets for text input.
 */
public final class VeloUi {

	/** A text box's hint text in a readable grey (vanilla's dark grey all but vanished on the graphite fields). */
	public static Text placeholder(String hint) {
		return Text.literal(hint).setStyle(net.minecraft.text.Style.EMPTY.withColor(0x9A9AA6));
	}


	private VeloUi() {
	}

	/** A clickable area remembered from the last frame, with what clicking it does. */
	public record Hit(int x, int y, int width, int height, Runnable action) {
		public boolean contains(double mouseX, double mouseY) {
			return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
		}
	}

	public static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	public static int withAlpha(int argb, int alpha) {
		return (argb & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
	}

	/** Theme text color faded for secondary lines. */
	public static int muted() {
		return withAlpha(ThemeManager.active().text(), 0x99);
	}

	/**
	 * A rounded pill button; returns its {@link Hit} so the caller can register it. {@code tone}:
	 * 0 = neutral, 1 = primary (theme colour), 2 = positive (green), 3 = danger (red), 4 = chosen (white).
	 */
	/** A step arrow: just a thin chevron, no box; a soft round light while the mouse is on it. */
	public static Hit arrow(DrawContext context, int x, int y, int width, int height, boolean right, int mouseX, int mouseY, Runnable action) {
		boolean hovered = inside(mouseX, mouseY, x, y, width, height);
		chevron(context, x + width / 2f, y + height / 2f, right, hovered);
		return new Hit(x, y, width, height, action);
	}

	/** The chevron alone, centred on (cx, cy). */
	public static void chevron(DrawContext context, float cx, float cy, boolean right, boolean hovered) {
		if (hovered) {
			VeloDraw.fillRounded(context, cx - 8f, cy - 8f, 16f, 16f, 8f, 0x1FFFFFFF);
		}
		int color = hovered ? 0xFFFFFFFF : 0x99FFFFFF;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(cx, cy);
		context.getMatrices().scale(0.25f, 0.25f);
		int dir = right ? 1 : -1;
		for (int i = -10; i <= 10; i++) {
			int px = dir * (5 - Math.abs(i)) - 2;
			context.fill(px, i, px + 5, i + 1, color);
		}
		context.getMatrices().popMatrix();
	}

	public static Hit pill(DrawContext context, int x, int y, int width, int height, String label, int tone,
			int mouseX, int mouseY, Runnable action) {
		Theme theme = ThemeManager.active();
		boolean hovered = inside(mouseX, mouseY, x, y, width, height);
		int radius = Math.min(height / 2, 6);
		int base = switch (tone) {
			case 1 -> MenuKit.accent();
			// the active choice of a group: white, like the Modules page's chips
			case 4 -> 0xFFF1EFF2;
			case 2 -> 0xFF2E9E5B;
			case 3 -> 0xFFC24242;
			default -> withAlpha(0xFFFFFFFF, 0x0D);
		};
		// Flat fills, hairline on neutral pills, a light lift on hover.
		int fill = hovered ? (tone == 0 ? withAlpha(0xFFFFFFFF, 0x1A) : VeloAnim.lerpArgb(base, 0xFFFFFFFF, 0.12f)) : base;
		VeloDraw.fillRounded(context, x, y, width, height, radius, fill);
		if (tone == 0) {
			VeloDraw.strokeRounded(context, x, y, width, height, radius, hovered ? withAlpha(0xFFFFFFFF, 0x38) : withAlpha(0xFFFFFFFF, 0x17));
		}
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		Text shown = MenuKit.fit(textRenderer,
				tone == 0 ? MenuKit.ui(label) : MenuKit.uiBold(label), width - 8);
		MenuKit.text(context, textRenderer, shown, x + (width - textRenderer.getWidth(shown)) / 2,
				y + (height - MenuKit.CAP_UI) / 2, tone == 0 ? theme.text() : tone == 1 ? MenuKit.onAccent() : tone == 4 ? 0xFF17141A : 0xFFFFFFFF);
		return new Hit(x, y, width, height, action);
	}

	/** One segment of a tab bar: a pill in the theme colour fades in behind the chosen one, a faint one on hover. */
	public static void chip(DrawContext context, int x, int y, int width, int height, String label, boolean on, boolean hovered) {
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		Text shown = MenuKit.fit(textRenderer, MenuKit.uiBold(label), width - 6);
		int tw = MenuKit.width(textRenderer, shown);
		long now = System.nanoTime();
		String key = label + '@' + x + ',' + y;
		float[] state = CHIPS.computeIfAbsent(key, k -> new float[] {on ? 1f : 0f, hovered ? 1f : 0f});
		float dt = VeloStyle.frameDelta(CHIP_TIMES.getOrDefault(key, now), now);
		CHIP_TIMES.put(key, now);
		state[0] = VeloAnim.step(state[0], on ? 1f : 0f, dt);
		state[1] = VeloAnim.step(state[1], hovered && !on ? 1f : 0f, dt);
		float radius = height / 2f;
		if (state[1] > 0.01f) {
			VeloDraw.fillRounded(context, x, y, width, height, radius, withAlpha(0xFFFFFFFF, Math.round(0x1A * state[1])));
		}
		if (state[0] > 0.01f) {
			VeloDraw.fillRounded(context, x, y, width, height, radius, withAlpha(MenuKit.accent(), Math.round(255f * state[0])));
		}
		int rest = VeloAnim.lerpArgb(muted(), 0xFFFFFFFF, state[1]);
		MenuKit.text(context, textRenderer, shown, x + (width - tw) / 2, y + (height - MenuKit.CAP_UI) / 2,
				VeloAnim.lerpArgb(rest, MenuKit.onAccent(), state[0]));
	}

	private static final java.util.Map<String, float[]> CHIPS = new java.util.HashMap<>();
	private static final java.util.Map<String, Long> CHIP_TIMES = new java.util.HashMap<>();

	/** The width a {@link #chip} needs, and the gap between two of them. */
	public static int chipWidth(String label) {
		return MenuKit.width(MinecraftClient.getInstance().textRenderer, MenuKit.uiBold(label)) + 18;
	}

	public static final int CHIP_GAP = 3;

	/** A labelled switch (white when on), the Modules page's toggle; the whole of it is clickable. */
	public static Hit toggle(DrawContext context, int x, int y, String label, boolean on, int mouseX, int mouseY, Runnable action) {
		int width = toggleWidth(label);
		boolean hovered = inside(mouseX, mouseY, x, y, width, 20);
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		MenuKit.text(context, textRenderer, MenuKit.ui(label), x, y + 6, hovered ? 0xFFFFFFFF : ThemeManager.active().text());
		VeloToggle.drawSwitch(context, x + width - 20, y + 4, 20, 11, on ? 1f : 0f, hovered ? 1f : 0f);
		return new Hit(x, y, width, 20, action);
	}

	public static int toggleWidth(String label) {
		return MenuKit.width(MinecraftClient.getInstance().textRenderer, MenuKit.ui(label)) + 28;
	}

	/** The width a {@link #pill} needs to show {@code label} whole (never cut: pills are sized to their words). */
	public static int pillWidth(String label, int tone) {
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		return MenuKit.width(textRenderer, tone == 0 ? MenuKit.ui(label) : MenuKit.uiBold(label)) + 14;
	}

	/** Opens a web page in the player's browser (checkout, ads) - plain OS command, works on every version. */
	public static void openUrl(String url) {
		// Links can come from the server: only web pages, never file:, UNC or app protocol handlers.
		if (url == null || !(url.regionMatches(true, 0, "https://", 0, 8) || url.regionMatches(true, 0, "http://", 0, 7))) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Not opening a non-web link");
			return;
		}
		try {
			String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
			String[] command = os.contains("win") ? new String[] {"rundll32", "url.dll,FileProtocolHandler", url}
					: os.contains("mac") ? new String[] {"open", url} : new String[] {"xdg-open", url};
			new ProcessBuilder(command).start();
		} catch (Exception e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Couldn't open {}", url, e);
		}
	}

	public static int textWidth(String text) {
		return MinecraftClient.getInstance().textRenderer.getWidth(text);
	}

	/** Cuts {@code text} to fit {@code maxWidth} pixels, adding "..." when shortened. */
	public static String trim(String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		if (textRenderer.getWidth(text) <= maxWidth) {
			return text;
		}
		String cut = text;
		while (cut.length() > 1 && textRenderer.getWidth(cut + "...") > maxWidth) {
			cut = cut.substring(0, cut.length() - 1);
		}
		return cut + "...";
	}

	/**
	 * Like {@link #trim} but for text drawn through a styled font ({@code styler} applies the
	 * font), so the measured width matches what's actually drawn. Returns the styled result.
	 */
	public static net.minecraft.text.Text trimStyled(net.minecraft.text.Text original, int maxWidth,
			java.util.function.Function<net.minecraft.text.Text, net.minecraft.text.Text> styler) {
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		net.minecraft.text.Text styled = styler.apply(original);
		if (textRenderer.getWidth(styled) <= maxWidth) {
			return styled;
		}
		String plain = original.getString();
		while (plain.length() > 1) {
			plain = plain.substring(0, plain.length() - 1);
			styled = styler.apply(net.minecraft.text.Text.literal(plain + "..."));
			if (textRenderer.getWidth(styled) <= maxWidth) {
				return styled;
			}
		}
		return styler.apply(net.minecraft.text.Text.literal("..."));
	}

	/** Word-wraps plain text into lines no wider than {@code maxWidth}; overlong words are hard-split. */
	public static List<String> wrap(String text, int maxWidth) {
		var textRenderer = MinecraftClient.getInstance().textRenderer;
		List<String> lines = new ArrayList<>();
		for (String paragraph : text.split("\n", -1)) {
			StringBuilder line = new StringBuilder();
			for (String word : paragraph.split(" ")) {
				while (textRenderer.getWidth(word) > maxWidth && word.length() > 1) {
					int cut = word.length();
					while (cut > 1 && textRenderer.getWidth(word.substring(0, cut)) > maxWidth) {
						cut--;
					}
					if (!line.isEmpty()) {
						lines.add(line.toString());
						line.setLength(0);
					}
					lines.add(word.substring(0, cut));
					word = word.substring(cut);
				}
				String candidate = line.isEmpty() ? word : line + " " + word;
				if (textRenderer.getWidth(candidate) > maxWidth && !line.isEmpty()) {
					lines.add(line.toString());
					line.setLength(0);
					line.append(word);
				} else {
					line.setLength(0);
					line.append(candidate);
				}
			}
			lines.add(line.toString());
		}
		return lines;
	}

	/** "just now", "5m ago", "3h ago", "2d ago". */
	public static String ago(long epochMillis) {
		if (epochMillis <= 0) {
			return "a while ago";
		}
		long seconds = Math.max(0, (System.currentTimeMillis() - epochMillis) / 1000);
		if (seconds < 60) {
			return "just now";
		}
		if (seconds < 3600) {
			return seconds / 60 + "m ago";
		}
		if (seconds < 86400) {
			return seconds / 3600 + "h ago";
		}
		return seconds / 86400 + "d ago";
	}

	/** Clock time for chat bubbles ("14:05"). */
	public static String clock(long epochMillis) {
		return java.time.format.DateTimeFormatter.ofPattern("HH:mm")
				.format(java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault()));
	}
}

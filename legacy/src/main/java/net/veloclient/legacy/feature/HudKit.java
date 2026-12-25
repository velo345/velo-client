package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.VFont;

/**
 * HUD Style on 1.8.9 (same module, id {@code hud-style}, as on the modern versions): one font, background, accent and
 * text shadow for every Velo HUD element. HUD text goes through here: Inter by default, Minecraft's font only when picked.
 * Coordinates are HUD units; {@code y} is the top of the line like Minecraft's {@code drawWithShadow} (9 units high).
 */
public final class HudKit {

	public static final String[] FONTS = {"Inter", "Sora", "Space Grotesk", "Poppins", "IBM Plex Sans", "JetBrains Mono", "Audiowide", "Minecraft"};
	private static final String[] FILES = {"inter_medium", "sora_semibold", "space_grotesk_bold", "poppins_regular", "ibm_plex_sans_semibold",
			"jetbrains_mono_medium", "audiowide", null};
	private static final java.util.Map<String, Float> CAP_RATIO = new java.util.HashMap<>();
	public static final int SOLID = 0xE0101013;
	public static final int GLASS = 0x8C141417;
	private static final int PLATE = 0xD80E0F14;
	private static final int HAIRLINE = 0x18FFFFFF;
	/** Set while a card draws its members: its one plate is already there. */
	static boolean inCard;

	private HudKit() {
	}

	public static final class HudStyle extends LegacyModule {
		static HudStyle instance;
		final Setting.Choice font = add(new Setting.Choice("Font", "Inter", FONTS));
		final Setting.Choice background = add(new Setting.Choice("Look", "Velo", "Velo", "Glass", "Solid", "None"));
		final Setting.Color accent = add(new Setting.Color("Accent", 0xFFE0262E));
		final Setting.Toggle shadow = add(new Setting.Toggle("Text Shadow", true));
		final Setting.Toggle rounded = add(new Setting.Toggle("Rounded Corners", true));

		HudStyle() {
			super("hud-style", "HUD Style", "HUD", "One font, background and accent colour for every HUD element - Inter, Sora, Space Grotesk, Poppins and more, "
					+ "on glass, solid or nothing.", false, true, 0, 0);
			instance = this;
		}
	}

	private static HudStyle style() {
		HudStyle s = HudStyle.instance;
		return s != null && s.enabled() ? s : null;
	}

	/** The picked font file, or null for Minecraft's font. */
	private static String file() {
		HudStyle s = style();
		if (s == null) {
			return null;
		}
		for (int i = 0; i < FONTS.length; i++) {
			if (FONTS[i].equals(s.font.value)) {
				return FILES[i];
			}
		}
		return FILES[0];
	}

	public static int accent() {
		HudStyle s = style();
		return s == null ? 0xFFE0262E : s.accent.value | 0xFF000000;
	}

	public static boolean shadow() {
		HudStyle s = style();
		return s == null || s.shadow.value;
	}

	private static VFont font(String file) {
		// sized so its capitals are as tall as Minecraft's (7 units): mixed with vanilla text it looks like one HUD
		float ratio = CAP_RATIO.computeIfAbsent(file, f -> {
			float before = Gfx.dev;
			Gfx.dev = 1f;
			try {
				return VFont.of(f, 100f).capHeight() / 100f;
			} finally {
				Gfx.dev = before;
			}
		});
		return VFont.of(file, 7f / Math.max(0.3f, ratio));
	}

	public static int width(Minecraft mc, String s) {
		String file = file();
		if (file != null) {
			VFont f = font(file);
			if (f.covers(s)) {
				return (int) Math.ceil(f.width(s));
			}
		}
		return mc.textRenderer.getWidth(s);
	}

	/** Draws {@code s} at (x, y) in the HUD style; returns its width. */
	public static int text(Minecraft mc, String s, float x, float y, int color) {
		return text(mc, s, x, y, color, shadow());
	}

	public static int text(Minecraft mc, String s, float x, float y, int color, boolean shadow) {
		String file = file();
		if (file != null) {
			VFont f = font(file);
			if (f.covers(s)) {
				float w = shadow ? f.drawShadow(s, x, y, color) : f.draw(s, x, y, color);
				return (int) Math.ceil(w);
			}
		}
		Gfx.flush();
		if (shadow) {
			mc.textRenderer.drawWithShadow(s, x, y, color);
		} else {
			mc.textRenderer.draw(s, (int) x, (int) y, color);
		}
		return mc.textRenderer.getWidth(s);
	}

	public static boolean hasBackground() {
		HudStyle s = style();
		return s == null || !s.background.is("None");
	}

	public static boolean velo() {
		HudStyle s = style();
		return s != null && s.background.is("Velo");
	}

	/** Room left of the content so it stays clear of the Velo plate's accent tick. */
	public static int tickPad() {
		return velo() ? 4 : 0;
	}

	/** The Velo plate: near-solid dark, a hairline edge and a small leaning accent bar. */
	private static void plate(float x, float y, float w, float h, float r, boolean tick) {
		Gfx.hold();
		try {
			drawPlate(x, y, w, h, r, tick);
		} finally {
			Gfx.release();
		}
	}

	private static void drawPlate(float x, float y, float w, float h, float r, boolean tick) {
		Gfx.round(x, y, w, h, r, PLATE);
		Gfx.stroke(x, y, w, h, r, 1f / Gfx.dev, HAIRLINE);
		if (tick && h >= 10) {
			float th = Math.min(h - 6, 11);
			// drawn in thin steps, each a quarter pixel further left: the lean of the Velo mark
			int steps = 8;
			for (int i = 0; i < steps; i++) {
				Gfx.rect(x + 2.5f + 2f - 2f * i / (steps - 1f), y + 3 + th * i / steps, 1.75f, th / steps, accent());
			}
		}
	}

	/** A line between two members of a card. */
	static void divider(float x, float y, float length, boolean column) {
		if (column) {
			Gfx.rect(x + 6, y, length - 12, 1f / Gfx.dev, 0x22FFFFFF);
		} else {
			Gfx.rect(x, y + 4, 1f / Gfx.dev, length - 8, 0x22FFFFFF);
		}
	}

	/** The panel behind an element in the style's look (Velo, glass, solid; plain dark without HUD Style). */
	public static void panel(float x, float y, float w, float h) {
		HudStyle s = style();
		if (inCard) {
			return;
		}
		if (s == null) {
			Gfx.rect(x, y, w, h, 0x90101014);
			return;
		}
		if (s.background.is("None")) {
			return;
		}
		float r = s.rounded.value ? Math.min(h / 2f, 6f) : 1.5f;
		if (s.background.is("Velo")) {
			plate(x, y, w, h, Math.min(r, 4f), true);
			return;
		}
		if (s.background.is("Solid")) {
			framed(x, y, w, h, r, SOLID, 0x1CFFFFFF);
			return;
		}
		framed(x, y, w, h, r, GLASS, 0x24FFFFFF);
	}

	/** A fill with its hairline edge, in one draw. */
	private static void framed(float x, float y, float w, float h, float r, int fill, int edge) {
		Gfx.hold();
		try {
			Gfx.round(x, y, w, h, r, fill);
			Gfx.stroke(x, y, w, h, r, 1f / Gfx.dev, edge);
		} finally {
			Gfx.release();
		}
	}

	/** A key/button cap (Keystrokes): rounded like the panels, white when pressed. */
	public static void cap(float x, float y, float w, float h, boolean down) {
		HudStyle s = style();
		float r = s == null ? 0f : s.rounded.value ? 4f : 1.5f;
		if (down) {
			Gfx.round(x, y, w, h, r, velo() ? accent() : 0xD8FFFFFF);
		} else if (s == null) {
			Gfx.rect(x, y, w, h, 0x90101014);
		} else if (velo()) {
			plate(x, y, w, h, Math.min(r, 4f), false);
		} else {
			framed(x, y, w, h, r, s.background.is("Solid") ? SOLID : GLASS, 0x24FFFFFF);
		}
	}
}

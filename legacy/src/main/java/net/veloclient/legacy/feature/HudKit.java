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
	private static final int PLATE = 0xEA0E0F14;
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
		return s == null || s.shadow.value && !velo();   // the Velo plate reads clean without a text shadow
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

	private static final int MUTED = 0xFFB4B4BE;
	private static final String[] UNITS = {" FPS", " CPS", " ms"};

	/** "247 FPS" in the Velo look: a bolder value, a small muted unit (or label in front, "XYZ 1 2 3"). */
	public static int statWidth(Minecraft mc, String s) {
		return stat(mc, s, 0, 0, 0, false);
	}

	public static int stat(Minecraft mc, String s, float x, float y, int color) {
		return stat(mc, s, x, y, color, true);
	}

	private static int stat(Minecraft mc, String s, float x, float y, int color, boolean draw) {
		String file = file();
		if (!velo() || file == null || !font(file).covers(s)) {
			int w = width(mc, s);
			if (draw) {
				text(mc, s, x, y, color);
			}
			return w;
		}
		String label = s.startsWith("XYZ ") ? "XYZ" : null;
		String unit = null;
		String value = label == null ? s : s.substring(4);
		for (String u : UNITS) {
			if (value.endsWith(u)) {
				unit = u.substring(1).toUpperCase(java.util.Locale.ROOT);
				value = value.substring(0, value.length() - u.length());
				break;
			}
		}
		if ("MS".equals(unit) && value.matches("\\d+")) {
			int ms = Integer.parseInt(value);
			color = ms < 80 ? 0xFF5BE38A : ms < 150 ? 0xFFFFD45A : 0xFFFF6464;
		}
		VFont bold = font(file.equals("inter_medium") ? "inter_semibold" : file);
		VFont plain = font(file);
		boolean shadow = shadow();
		float at = x;
		if (label != null) {
			if (draw) {
				part(plain, label, at, y, MUTED, shadow);
			}
			at += plain.width(label) + 4;
		}
		if (draw) {
			part(bold, value, at, y, color, shadow);
		}
		at += bold.width(value);
		if (unit != null) {
			at += 3;
			if (draw) {
				part(plain, unit, at, y, MUTED, shadow);
			}
			at += plain.width(unit);
		}
		return (int) Math.ceil(at - x);
	}

	private static void part(VFont f, String s, float x, float y, int color, boolean shadow) {
		if (shadow) {
			f.drawShadow(s, x, y, color);
		} else {
			f.draw(s, x, y, color);
		}
	}

	public static boolean hasBackground() {
		HudStyle s = style();
		return s == null || !s.background.is("None");
	}

	public static boolean velo() {
		HudStyle s = style();
		return s != null && s.background.is("Velo");
	}

	/** The Velo plate: flat ink, no edge. The slanted accent only separates the members of a card. */
	private static void plate(float x, float y, float w, float h, float r) {
		Gfx.round(x, y, w, h, r, PLATE);
	}

	/** A line between two members of a card. */
	static void divider(float x, float y, float length, boolean column) {
		if (column) {
			Gfx.rect(x + 6, y, length - 12, 1f / Gfx.dev, 0x22FFFFFF);
		} else {
			// drawn in thin steps, each a bit further left: the lean of the Velo mark
			int steps = 10;
			float th = length - 8;
			Gfx.hold();
			try {
				for (int i = 0; i < steps; i++) {
					Gfx.rect(x + 1f - 3f * i / (steps - 1f), y + 4 + th * i / steps, 1.25f, th / steps, accent());
				}
			} finally {
				Gfx.release();
			}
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
			plate(x, y, w, h, Math.min(r, 4f));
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
			plate(x, y, w, h, Math.min(r, 4f));
		} else {
			framed(x, y, w, h, r, s.background.is("Solid") ? SOLID : GLASS, 0x24FFFFFF);
		}
	}

	/** How far a key has travelled after {@code ms} more milliseconds: down fast, back up a little softer. */
	static float travel(float t, boolean down, float ms) {
		return down ? Math.min(1f, t + ms / 40f) : Math.max(0f, t - ms / 90f);
	}

	/** A real-looking keycap: side walls, a top face with a lit edge and a front lip that shrinks as it goes down ({@code t} 0 up, 1 bottomed out). */
	public static void keycap(float x, float y, float w, float h, float t) {
		float off = 3f * t;
		int accent = accent();
		Gfx.round(x, y + off, w, h - off, 4f, 0xFF1C1D24);
		float fx = x + 2f, fy = y + 1f + off, fw = w - 4f, fh = h - 5f;
		Gfx.round(fx, fy, fw, fh, 3f, mix(0xFF5C5F6D, accent, 0.55f * t));
		Gfx.round(fx, fy + 0.75f, fw, fh - 0.75f, 3f, mix(0xFF393B46, mix(accent, 0xFF000000, 0.45f), t));
	}

	private static int mix(int a, int b, float t) {
		return 0xFF000000 | Gfx.lerp(a, b, t) & 0xFFFFFF;
	}

	/** A legend on a keycap or a mouse button: always a Velo font, flat, its capitals centred on (cx, cy). */
	public static void legend(Minecraft mc, String str, float cx, float cy, int color) {
		String file = file();
		VFont f = font(file != null ? file : "inter_semibold");
		if (f.covers(str)) {
			f.draw(str, cx - f.width(str) / 2f, cy - 3.5f, color);
			return;
		}
		Gfx.flush();
		mc.textRenderer.draw(str, (int) (cx - (mc.textRenderer.getWidth(str) - 1) / 2f), (int) (cy - 3.5f), color);
	}

	/** A mouse seen from above, 34 x 52, drawn like the keycaps: every click surface is its own cap; thumb buttons, ridged wheel. */
	public static void mouse(float x, float y, float left, float right, float middle, float roll) {
		float w = 34, h = 52, cx = x + w / 2, split = y + 27;
		int accent = accent();
		Gfx.round(x - 1.5f, y + 22, 4f, 7.5f, 1.5f, 0xFF5C5F6D);
		Gfx.round(x - 1.5f, y + 31, 4f, 7.5f, 1.5f, 0xFF5C5F6D);
		Gfx.round(x, y, w, h, 17f, 16f, 0xFF1C1D24);
		for (int side = -1; side <= 1; side += 2) {
			float t = side < 0 ? left : right;
			float off = 2f * t;
			float edge = cx + side * (w / 2 - 2), inner = cx + side;
			button(edge, y + 2 + off, inner, split, side, mix(0xFF727688, accent, t));
			button(edge - side, y + 2.75f + off, inner + side * 0.5f, split - 3 + off, side, mix(0xFF4A4D5A, accent, 0.8f * t));
		}
		// the palm rest under the buttons
		Gfx.round(x + 2, split + 2, w - 4, y + h - 2 - split - 2, 1.5f, 15f, 0xFF4A4D5A);
		Gfx.round(x + 3, split + 2, w - 6, y + h - 4 - split - 2, 1.5f, 14f, 0xFF33353F);
		Gfx.round(cx - 3.5f, y + 5, 7, 14, 3.5f, 0xFF0E0F13);
		// the wheel: it sinks when pressed, its ridges roll with the scrolling
		float wy = y + 6f + 1.5f * middle;
		Gfx.round(cx - 2f, wy, 4, 12 - middle, 2f, mix(0xFF9598A4, accent, middle));
		float phase = (roll % 4f + 4f) % 4f;
		for (int i = 0; i < 3; i++) {
			float ry = 1f + phase + i * 4f;
			if (ry < 11f - middle) {
				Gfx.rect(cx - 2f, wy + ry, 4, 1f, 0xFF3A3D48);
			}
		}
		Gfx.round(cx - 5, y + h - 9, 10, 2, 1f, accent);
	}

	/** One mouse button: rounded at its outer top corner, straight towards the wheel - nothing reaches past {@code inner}. */
	private static void button(float edge, float top, float inner, float split, int side, int color) {
		float r = Math.min(Math.abs(edge - inner), split - top), ox = edge - side * r, oy = top + r;
		Gfx.hold();
		try {
			float px = ox, py = top;
			for (int i = 1; i <= 10; i++) {
				double a = i * Math.PI / 20;
				float nx = ox + side * (float) Math.sin(a) * r, ny = oy - (float) Math.cos(a) * r;
				Gfx.heldTriangle(inner, split, px, py, nx, ny, color);
				px = nx;
				py = ny;
			}
			Gfx.heldTriangle(inner, split, px, py, edge, split, color);
			Gfx.heldTriangle(inner, split, inner, top, ox, top, color);
		} finally {
			Gfx.release();
		}
	}
}

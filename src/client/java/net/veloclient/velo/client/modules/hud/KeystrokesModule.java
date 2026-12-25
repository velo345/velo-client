package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Classic KeystrokeMod-style WASD + sneak/jump/sprint grid, reading only your
 * own input state. Key labels use short, locale-independent codes built from
 * {@link KeyBinding#getBoundKeyTranslationKey()} rather than the localized
 * display text truncated to 3 characters, which produced misleading
 * duplicates - Left Shift and Left Control both localize to strings starting
 * "Left ..." and truncated identically to "Lef". Mouse buttons and CPS live
 * in the separate {@link MouseButtonsModule} so each can be moved/scaled on
 * its own.
 */
public final class KeystrokesModule extends AbstractModule implements HudModule, Configurable {

	private static final int KEY_SIZE = 20;
	private static final int GAP = 3;
	private final HudPosition position = new HudPosition(0.02f, 0.53f);

	private static final List<String> STYLES = List.of("Keycaps", "Boxes", "Glass", "Outline", "Minecraft");

	private String style = "Keycaps";
	private boolean showLabels = true;
	private boolean showExtendedKeys = true;
	private static final int DEFAULT_PRESSED = 0xFFFF4444;
	private static final int DEFAULT_IDLE = 0x99101010;

	private int pressedColor = DEFAULT_PRESSED;
	private int idleColor = DEFAULT_IDLE;
	private static final List<String> SPACE_MODES = List.of("Same Size", "Wide");
	/** "Wide" = a full-width space bar under WASD (Shift and Sprint sit above it as two half-width keys). */
	private String spaceBar = "Same Size";
	private double spaceHeight = 14;
	private boolean showSneakSprint = true;

	public KeystrokesModule() {
		super("keystrokes", "Keystrokes", "Shows WASD, sneak, jump and sprint key state.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	// Labels change only when a key is rebound or the HUD font changes - not rebuilt every frame.
	private final String[] boundKeys = new String[7];
	private final String[] labels = new String[7];
	private final Object[] styledLabels = new Object[7];
	private final float[] labelWidths = new float[7];
	private String labelFont;
	private final int[] keyX = new int[7];
	private final int[] keyY = new int[7];
	private final int[] keyW = new int[7];
	private final int[] keyH = new int[7];
	private final KeyBinding[] keys = new KeyBinding[7];

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		GameOptions options = MinecraftClient.getInstance().options;
		int wasdWidth = 3 * (KEY_SIZE + GAP) - GAP;
		int mid = x + (wasdWidth - KEY_SIZE) / 2;
		int row2 = y + KEY_SIZE + GAP;
		int row3 = y + 2 * (KEY_SIZE + GAP);
		int n = 0;
		n = put(n, options.forwardKey, mid, y);
		n = put(n, options.leftKey, x, row2);
		n = put(n, options.backKey, mid, row2);
		n = put(n, options.rightKey, x + 2 * (KEY_SIZE + GAP), row2);
		if (showExtendedKeys && wideSpace()) {
			int half = (wasdWidth - GAP) / 2;
			int spaceY = row3;
			if (showSneakSprint) {
				n = put(n, options.sneakKey, x, row3, half, KEY_SIZE);
				n = put(n, options.sprintKey, x + wasdWidth - half, row3, half, KEY_SIZE);
				spaceY = row3 + KEY_SIZE + GAP;
			}
			n = put(n, options.jumpKey, x, spaceY, wasdWidth, (int) spaceHeight);
		} else if (showExtendedKeys) {
			n = put(n, options.sneakKey, x, row3);
			n = put(n, options.jumpKey, mid, row3);
			n = put(n, options.sprintKey, x + 2 * (KEY_SIZE + GAP), row3);
		}
		// Every key's shape goes out as one gui element (vanilla's layering cost grows with each element).
		long now = System.nanoTime();
		float ms = Math.min(100f, (now - lastFrame) / 1e6f);
		lastFrame = now;
		for (int i = 0; i < n; i++) {
			travel[i] = travel(travel[i], net.veloclient.velo.client.util.Keys.pressed(keys[i]), ms);
		}
		VeloDraw.beginBatch();
		for (int i = 0; i < n; i++) {
			drawKeyShape(context, i, keyX[i], keyY[i], keyW[i], keyH[i], net.veloclient.velo.client.util.Keys.pressed(keys[i]));
		}
		VeloDraw.endBatch(context);
		if (showLabels) {
			for (int i = 0; i < n; i++) {
				drawLabel(context, i, keyX[i], keyY[i], keys[i]);
			}
		}
	}

	private int put(int n, KeyBinding binding, int x, int y) {
		return put(n, binding, x, y, KEY_SIZE, KEY_SIZE);
	}

	private int put(int n, KeyBinding binding, int x, int y, int w, int h) {
		keys[n] = binding;
		keyX[n] = x;
		keyY[n] = y;
		keyW[n] = w;
		keyH[n] = h;
		return n + 1;
	}

	private boolean wideSpace() {
		return "Wide".equals(spaceBar);
	}

	private void drawKeyShape(DrawContext context, int i, int x, int y, int kw, int kh, boolean pressed) {
		if (keycaps()) {
			keycap(context, x, y, kw, kh, travel[i]);
			return;
		}
		int r6 = Math.min(6, kh / 2), r5 = Math.min(5, kh / 2), r3 = Math.min(3, kh / 2);
		// with a HUD Style background, the keys take its look (glass with real blur, or solid)
		if (!pressed && (style.equals("Glass") || style.equals("Boxes") || style.equals("HUD Style")) && net.veloclient.velo.client.hud.HudLook.hasBackground()
				&& idleColor == DEFAULT_IDLE) {
			net.veloclient.velo.client.hud.HudLook.stylePanel(context, x, y, kw, kh, style.equals("Boxes") ? r3 : r6);
			return;
		}
		switch (style.equals("HUD Style") ? "Glass" : style) {
			case "Glass" -> {
				// Frosted keys; a pressed key fills with the HUD accent and glows - unless this module's own colours were changed.
				int accent = net.veloclient.velo.client.hud.HudLook.own(pressedColor, DEFAULT_PRESSED, net.veloclient.velo.client.hud.HudLook.accent());
				if (pressed) {
					VeloDraw.shadow(context, x, y, kw, kh, r6, 8, 2, (accent & 0xFFFFFF) | 0x90000000);
					VeloDraw.fillRounded(context, x, y, kw, kh, r6, accent | 0xFF000000);
				} else {
					// Light frosted key: enough to read the letter, little of the world hidden behind it.
					VeloDraw.fillRounded(context, x, y, kw, kh, r6, idleColor != DEFAULT_IDLE ? idleColor : 0x38101016);
					VeloDraw.strokeRounded(context, x, y, kw, kh, r6, 0x40FFFFFF);
				}
			}
			case "Outline" -> {
				boolean ownPressed = pressedColor != DEFAULT_PRESSED;
				boolean ownIdle = idleColor != DEFAULT_IDLE;
				if (pressed) {
					VeloDraw.fillRounded(context, x, y, kw, kh, r5, ownPressed ? (pressedColor & 0xFFFFFF) | 0x40000000 : 0x40FFFFFF);
				}
				VeloDraw.strokeRounded(context, x, y, kw, kh, r5, pressed ? (ownPressed ? pressedColor | 0xFF000000 : 0xFFFFFFFF)
						: ownIdle ? idleColor : 0x90FFFFFF);
			}
			case "Minecraft" -> {
				// The vanilla button look: light top-left edge, dark bottom-right, lighter when held.
				context.fill(x, y, x + kw, y + kh, pressed ? 0xFFC6C6C6 : 0xFF6F6F6F);
				context.fill(x, y, x + kw, y + 1, pressed ? 0xFFFFFFFF : 0xFF9A9A9A);
				context.fill(x, y, x + 1, y + kh, pressed ? 0xFFFFFFFF : 0xFF9A9A9A);
				context.fill(x, y + kh - 1, x + kw, y + kh, pressed ? 0xFF8B8B8B : 0xFF3F3F3F);
				context.fill(x + kw - 1, y, x + kw, y + kh, pressed ? 0xFF8B8B8B : 0xFF3F3F3F);
			}
			default -> VeloDraw.fillRounded(context, x, y, kw, kh, r3, pressed ? pressedColor : idleColor);
		}
	}

	private void drawLabel(DrawContext context, int i, int x, int y, KeyBinding binding) {
		int kw = keyW[i], kh = keyH[i];
		MinecraftClient client = MinecraftClient.getInstance();
		boolean pressed = net.veloclient.velo.client.util.Keys.pressed(binding);
		if (keycaps()) {
			// the legend sits on the cap's top face and goes down with it
			y += Math.round(1 + 3 * travel[i]);
			kh -= 5;
			if (binding == client.options.jumpKey && kw > 2 * KEY_SIZE) {
				int w = Math.min(20, kw / 3);
				context.fill(x + (kw - w) / 2, y + kh / 2, x + (kw + w) / 2, y + kh / 2 + 1, 0xFFE8E8EE);
				return;
			}
		}
		if (keycaps()) {
			net.veloclient.velo.client.hud.HudLook.legendCentred(context, net.veloclient.velo.client.hud.HudLook.legend(shortKeyLabel(binding)),
					x + kw / 2f, y + kh / 2f, kw - 4f, 0xFFFFFFFF);
			return;
		}
		int textColor = style.equals("Minecraft") && pressed ? 0xFF3F3F3F : 0xFFFFFFFF;
		boolean hudFont = net.veloclient.velo.client.hud.HudLook.on() && !style.equals("Minecraft");
		String font = hudFont ? net.veloclient.velo.client.hud.HudLook.font() : "";
		String bound = binding.getBoundKeyTranslationKey();
		if (!java.util.Objects.equals(bound, boundKeys[i]) || !font.equals(labelFont) || labels[i] == null) {
			if (!font.equals(labelFont)) {
				java.util.Arrays.fill(labels, null);
				labelFont = font;
			}
			boundKeys[i] = bound;
			labels[i] = shortKeyLabel(binding);
			if (hudFont) {
				var text = net.veloclient.velo.client.hud.HudLook.value(labels[i]);
				styledLabels[i] = text;
				labelWidths[i] = net.veloclient.velo.client.hud.HudLook.exactWidth(text);
			} else {
				styledLabels[i] = null;
				labelWidths[i] = client.textRenderer.getWidth(labels[i]);
			}
		}
		if (hudFont && styledLabels[i] != null) {
			// measured now, inside the HUD's font scope (the cached width came from wherever the label was first made -
			// another font's metrics put the W off centre)
			float w = net.veloclient.velo.client.hud.HudLook.exactWidth((net.minecraft.text.Text) styledLabels[i]);
			float s = Math.min(w > kw - 4 ? (kw - 4) / (float) w : 1f, kh < 14 && !keycaps() ? (kh - 2) / 9f : 1f);
			context.getMatrices().pushMatrix();
			// TTF advances have no trailing gap (unlike Minecraft's font): centre the full width, not snapped to pixels.
			context.getMatrices().translate(x + (kw - w * s) / 2f, centred(y, kh, GLYPH_HEIGHT, s));
			context.getMatrices().scale(s, s);
			net.veloclient.velo.client.hud.HudLook.text(context, (net.minecraft.text.Text) styledLabels[i], 0, 0, textColor);
			context.getMatrices().popMatrix();
			return;
		}
		int textWidth = (int) labelWidths[i];
		float scale = Math.min(textWidth > kw - 4 ? (kw - 4) / (float) textWidth : 1f, kh < 14 && !keycaps() ? (kh - 2) / 9f : 1f);
		if (scale == 1f) {
			context.drawTextWithShadow(client.textRenderer, labels[i], (int) centred(x, kw, textWidth - 1, 1f), (int) centred(y, kh, GLYPH_HEIGHT, 1f), textColor);
			return;
		}
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(centred(x, kw, textWidth - 1, scale), centred(y, kh, GLYPH_HEIGHT, scale));
		context.getMatrices().scale(scale, scale);
		context.drawTextWithShadow(client.textRenderer, labels[i], 0, 0, textColor);
		context.getMatrices().popMatrix();
	}

	/** Capital letters stand 7 px tall on the baseline (the line box adds a descender row, the width a trailing gap). */
	private static final int GLYPH_HEIGHT = 7;

	/** Where text {@code size} wide/tall (at {@code scale}) starts so its glyphs sit in the middle of the key - on whole pixels when unscaled (rounded down: the shadow takes the pixel below/right). */
	private static float centred(int start, int box, int size, float scale) {
		float offset = (box - size * scale) / 2f;
		return start + (scale == 1f ? (float) Math.floor(offset) : offset);
	}

	/** Short, locale-independent key label - avoids two different keys truncating to the same misleading text. */
	static String shortKeyLabel(KeyBinding binding) {
		String key = binding.getBoundKeyTranslationKey();
		if (key == null || key.isEmpty()) {
			return "?";
		}
		String tail = key.substring(key.lastIndexOf('.') + 1).toLowerCase();
		return switch (tail) {
			case "shift" -> "SHIFT";
			case "control" -> "CTRL";
			case "space" -> "SPACE";
			case "menu" -> "MENU";
			case "return", "enter" -> "ENTR";
			default -> tail.length() <= 3 ? tail.toUpperCase() : tail.substring(0, 3).toUpperCase();
		};
	}

	private final float[] travel = new float[7];
	private long lastFrame;

	/** How far a key has travelled after {@code ms} more milliseconds: down fast, back up a little softer. */
	static float travel(float t, boolean down, float ms) {
		return down ? Math.min(1f, t + ms / 40f) : Math.max(0f, t - ms / 90f);
	}

	private boolean keycaps() {
		return "Keycaps".equals(style);
	}

	/** A real-looking keycap: side walls, a top face with a lit edge and a front lip that shrinks as it goes down. */
	private void keycap(DrawContext context, int x, int y, int kw, int kh, float t) {
		float off = 3f * t;
		int accent = net.veloclient.velo.client.hud.HudLook.own(pressedColor, DEFAULT_PRESSED, net.veloclient.velo.client.hud.HudLook.accent()) | 0xFF000000;
		VeloDraw.fillRounded(context, x, y + off, kw, kh - off, 4f, 0xFF1C1D24);
		VeloDraw.fillRounded(context, x + 2f, y + 1f + off, kw - 4f, kh - 5f, 3f, mix(0xFF5C5F6D, accent, 0.55f * t));
		int face = idleColor != DEFAULT_IDLE ? idleColor | 0xFF000000 : 0xFF393B46;
		VeloDraw.fillRounded(context, x + 2f, y + 1.75f + off, kw - 4f, kh - 5.75f, 3f, mix(face, mix(accent, 0x000000, 0.45f), t));
	}

	private static int mix(int color, int with, float t) {
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			int a = color >> shift & 0xFF, b = with >> shift & 0xFF;
			out |= Math.round(a + (b - a) * t) << shift;
		}
		return out;
	}

	@Override
	public int width() {
		return 3 * (KEY_SIZE + GAP) - GAP;
	}

	@Override
	public int height() {
		int h = 2 * (KEY_SIZE + GAP) - GAP;
		if (showExtendedKeys && wideSpace()) {
			return h + (showSneakSprint ? KEY_SIZE + GAP : 0) + GAP + (int) spaceHeight;
		}
		return showExtendedKeys ? h + GAP + KEY_SIZE : h;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ChoiceField("Style", STYLES, () -> style, v -> style = v),
				new ConfigField.ToggleField("Show Key Labels", () -> showLabels, v -> showLabels = v),
				new ConfigField.ToggleField("Show Sneak/Jump/Sprint Row", () -> showExtendedKeys, v -> showExtendedKeys = v),
				new ConfigField.ChoiceField("Space Bar", SPACE_MODES, () -> spaceBar, v -> spaceBar = v),
				new ConfigField.SliderField("Space Bar Height", 8, 30, () -> spaceHeight, v -> spaceHeight = Math.round(v), v -> (int) Math.round(v) + " px"),
				new ConfigField.ToggleField("Shift & Sprint Above Wide Space", () -> showSneakSprint, v -> showSneakSprint = v),
				new ConfigField.ColorField("Pressed Color", () -> pressedColor, v -> pressedColor = v, true),
				new ConfigField.ColorField("Idle Color", () -> idleColor, v -> idleColor = v, true));
	}
}

package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.GameOptions;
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
 * Mouse button state with live CPS, in one of three styles: two flat boxes, a plain text line
 * ("4 | 2 CPS" - what the old CPS Counter module showed, merged in here), or a drawn mouse whose
 * buttons light up while held.
 */
public final class MouseButtonsModule extends AbstractModule implements HudModule, Configurable {

	public static final String STYLE_BOXES = "Boxes";
	public static final String STYLE_REAL = "Realistic";
	public static final String STYLE_TEXT = "Text";
	public static final String STYLE_MOUSE = "Mouse";
	public static final String STYLE_HUD = "HUD Style";
	private static final List<String> STYLES = List.of(STYLE_REAL, STYLE_BOXES, STYLE_TEXT, STYLE_MOUSE);

	private static final int BOX_WIDTH = 34;
	private static final int BOX_HEIGHT = 54;
	private static final int INSET = 2;
	private static final int TOP_HEIGHT = BOX_HEIGHT / 2 - INSET;
	private static final int MOUSE_W = 40;
	private static final int MOUSE_H = 56;
	private static final int MOUSE_SPLIT = 27;

	private final HudPosition position = new HudPosition(0.02f, 0.66f);

	/** The last wheel turn: when, and which way (+1 up, -1 down) - the Mouse style shows it on the wheel. */
	private static volatile long lastScrollNanos;
	private static volatile int lastScrollDirection;
	private static final long SCROLL_SHOW_NANOS = 280_000_000L;

	private String style = STYLE_REAL;
	private boolean showCps = true;
	// Off by default - the plain body box below the two buttons is mostly dead space.
	private boolean showBodyBox = false;
	private int pressedColor = 0xFFFF4444;
	private static final int DEFAULT_IDLE_COLOR = 0xCC1E1212;
	private int idleColor = DEFAULT_IDLE_COLOR;
	private int textColor = 0xFFFFFFFF;

	public MouseButtonsModule() {
		super("mouse-buttons", "Mouse Buttons", "Shows mouse button state (left, right and middle in the Mouse style) with live CPS - as boxes, text or a mouse.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, false);
		CpsTracker.ensureRegistered();
	}

	/** Used by the profile migration of the removed CPS Counter module. */
	public void setStyle(String style) {
		if (STYLES.contains(style)) {
			this.style = style;
		}
	}

	@Override
	public HudPosition position() {
		return position;
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		GameOptions options = client.options;
		boolean leftPressed = options.attackKey.isPressed();
		boolean rightPressed = options.useKey.isPressed();
		switch (style) {
			case STYLE_TEXT -> renderText(context, client, x, y, leftPressed, rightPressed);
			case STYLE_REAL -> renderReal(context, x, y, leftPressed, rightPressed);
			case STYLE_MOUSE -> renderMouse(context, client, x, y, leftPressed, rightPressed);
			default -> renderBoxes(context, client, x, y, leftPressed, rightPressed);
		}
	}

	private void renderBoxes(DrawContext context, MinecraftClient client, int x, int y, boolean leftPressed, boolean rightPressed) {
		int bodyW = BOX_WIDTH - INSET * 2;
		int halfW = bodyW / 2;
		// with a HUD Style background the buttons take its look (glass with real blur, or solid)
		boolean hudStyle = style.equals(STYLE_HUD) || net.veloclient.velo.client.hud.HudLook.hasBackground() && idleColor == DEFAULT_IDLE_COLOR;
		if (hudStyle) {
			// the HUD Style's panels (glass by default); a held button turns white
			int lx = x + INSET;
			int rx = x + INSET + halfW + 1;
			int ty = y + INSET;
			if (leftPressed) {
				VeloDraw.fillRounded(context, lx, ty, halfW - 1, TOP_HEIGHT, 5, 0xEEFFFFFF);
			} else {
				net.veloclient.velo.client.hud.HudLook.stylePanel(context, lx, ty, halfW - 1, TOP_HEIGHT);
			}
			if (rightPressed) {
				VeloDraw.fillRounded(context, rx, ty, halfW - 1, TOP_HEIGHT, 5, 0xEEFFFFFF);
			} else {
				net.veloclient.velo.client.hud.HudLook.stylePanel(context, rx, ty, halfW - 1, TOP_HEIGHT);
			}
		} else {
			context.fill(x + INSET, y + INSET, x + INSET + halfW - 1, y + INSET + TOP_HEIGHT, leftPressed ? pressedColor : idleColor);
			context.fill(x + INSET + halfW + 1, y + INSET, x + BOX_WIDTH - INSET, y + INSET + TOP_HEIGHT, rightPressed ? pressedColor : idleColor);
		}
		if (showBodyBox && !hudStyle) {
			int bottomColor = (idleColor & 0x00FFFFFF) | 0x88000000;
			context.fill(x + INSET, y + INSET + TOP_HEIGHT + 2, x + BOX_WIDTH - INSET, y + BOX_HEIGHT - INSET, bottomColor);
		}
		if (showCps) {
			// centred on the font's real line height (TTF HUD fonts sat low with the pixel font's 7 px)
			int numberY = y + INSET + (TOP_HEIGHT - net.veloclient.velo.client.hud.HudLook.lineHeight()) / 2 + 1;
			String leftCps = String.valueOf(CpsTracker.leftCps());
			String rightCps = String.valueOf(CpsTracker.rightCps());
			int leftColor = hudStyle && leftPressed ? 0xFF141416 : textColor;
			int rightColor = hudStyle && rightPressed ? 0xFF141416 : textColor;
			net.veloclient.velo.client.hud.HudLook.draw(context, leftCps,
					x + INSET + (halfW - net.veloclient.velo.client.hud.HudLook.measure(leftCps)) / 2, numberY, leftColor);
			net.veloclient.velo.client.hud.HudLook.draw(context, rightCps,
					x + INSET + halfW + 2 + (halfW - net.veloclient.velo.client.hud.HudLook.measure(rightCps)) / 2, numberY, rightColor);
		}
	}

	private void renderText(DrawContext context, MinecraftClient client, int x, int y, boolean leftPressed, boolean rightPressed) {
		String left = String.valueOf(CpsTracker.leftCps());
		String right = String.valueOf(CpsTracker.rightCps());
		int cx = x;
		net.veloclient.velo.client.hud.HudLook.draw(context, left, cx, y, leftPressed ? pressedColor | 0xFF000000 : textColor);
		cx += net.veloclient.velo.client.hud.HudLook.measure(left);
		net.veloclient.velo.client.hud.HudLook.draw(context, " | ", cx, y, (textColor & 0x00FFFFFF) | 0x99000000);
		cx += net.veloclient.velo.client.hud.HudLook.measure(" | ");
		net.veloclient.velo.client.hud.HudLook.draw(context, right, cx, y, rightPressed ? pressedColor | 0xFF000000 : textColor);
		cx += net.veloclient.velo.client.hud.HudLook.measure(right);
		net.veloclient.velo.client.hud.HudLook.draw(context, " CPS", cx, y, textColor);
	}

	/** Called for every scroll of the mouse wheel. */
	public static void noteScroll(double vertical) {
		if (vertical != 0) {
			wheelTarget -= (float) Math.signum(vertical) * 6f;
			lastScrollDirection = vertical > 0 ? 1 : -1;
			lastScrollNanos = System.nanoTime();
		}
	}

	/** 1 right after a wheel turn, fading to 0. */
	private static float scrollGlow() {
		long age = System.nanoTime() - lastScrollNanos;
		return lastScrollNanos == 0 || age > SCROLL_SHOW_NANOS ? 0f : 1f - (float) age / SCROLL_SHOW_NANOS;
	}

	/** Middle mouse button straight from the mouse (works whatever pick-block is bound to). */
	private static boolean middlePressed(MinecraftClient client) {
		return net.veloclient.velo.client.util.Keys.isMouseDown(net.veloclient.velo.client.util.Keys.MOUSE_MIDDLE);
	}

	private void renderMouse(DrawContext context, MinecraftClient client, int x, int y, boolean leftPressed, boolean rightPressed) {
		int radius = MOUSE_W / 2 - 1;
		int half = MOUSE_W / 2;
		boolean middle = middlePressed(client);
		// Body, then each pressed button lit up by clipping the same rounded shape to its half.
		boolean styled = net.veloclient.velo.client.hud.HudLook.hasBackground() && idleColor == DEFAULT_IDLE_COLOR;
		if (styled) {
			net.veloclient.velo.client.hud.HudLook.stylePanel(context, x, y, MOUSE_W, MOUSE_H, radius);   // the HUD Style's glass
		} else {
			VeloDraw.fillRounded(context, x, y, MOUSE_W, MOUSE_H, radius, idleColor);
		}
		if (leftPressed) {
			context.enableScissor(x, y, x + half, y + MOUSE_SPLIT);
			VeloDraw.fillRounded(context, x, y, MOUSE_W, MOUSE_H, radius, pressedColor);
			context.disableScissor();
		}
		if (rightPressed) {
			context.enableScissor(x + half, y, x + MOUSE_W, y + MOUSE_SPLIT);
			VeloDraw.fillRounded(context, x, y, MOUSE_W, MOUSE_H, radius, pressedColor);
			context.disableScissor();
		}
		int line = 0x55FFFFFF;
		context.fill(x + half, y + 1, x + half + 1, y + MOUSE_SPLIT, line);
		context.fill(x + 2, y + MOUSE_SPLIT, x + MOUSE_W - 2, y + MOUSE_SPLIT + 1, line);
		// Scroll wheel in the middle of the split - lights up on a middle click.
		int wheelW = 5;
		int wheelH = 10;
		int wheelX = x + half - 2;
		int wheelY = y + 4;
		VeloDraw.fillRounded(context, wheelX - 1, wheelY - 1, wheelW + 2, wheelH + 2, 3, styled ? 0x66000000 : (idleColor & 0x00FFFFFF) | 0xFF000000);
		int wheelColor = middle ? pressedColor | 0xFF000000 : blend(0xFFCCCCCC, pressedColor, scrollGlow());
		VeloDraw.fillRounded(context, wheelX, wheelY, wheelW, wheelH, 2, wheelColor);
		if (!styled) {
			VeloDraw.strokeRounded(context, x, y, MOUSE_W, MOUSE_H, radius, 0x40FFFFFF);
		}
		if (showCps) {
			// CPS inside each button, beside the wheel.
			String left = String.valueOf(CpsTracker.leftCps());
			String right = String.valueOf(CpsTracker.rightCps());
			int textY = y + MOUSE_SPLIT - client.textRenderer.fontHeight - 4;
			int leftCenter = x + (half - 3) / 2 + 2;
			int rightCenter = x + half + 3 + (half - 3) / 2 - 1;
			net.veloclient.velo.client.hud.HudLook.draw(context, left, leftCenter - net.veloclient.velo.client.hud.HudLook.measure(left) / 2, textY, textColor);
			net.veloclient.velo.client.hud.HudLook.draw(context, right, rightCenter - net.veloclient.velo.client.hud.HudLook.measure(right) / 2, textY, textColor);
			// "CPS" under the split, small and faint.
			String label = "CPS";
			net.veloclient.velo.client.hud.HudLook.draw(context, label, x + half - net.veloclient.velo.client.hud.HudLook.measure(label) / 2 + 1, y + MOUSE_SPLIT + (MOUSE_H - MOUSE_SPLIT - client.textRenderer.fontHeight) / 2,
					(textColor & 0x00FFFFFF) | 0x80000000);
		}
	}

	/** Where the wheel's surface should be after all scrolling so far, and where it is drawn. */
	private static volatile float wheelTarget;
	private float wheel, middleTravel, leftTravel, rightTravel;
	private long lastFrame;

	private static int blend(int color, int with, float t) {
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			int a = color >> shift & 0xFF, b = with >> shift & 0xFF;
			out |= Math.round(a + (b - a) * t) << shift;
		}
		return out;
	}

	/** A mouse seen from above: buttons that light up, a ridged wheel, two thumb buttons. */
	private void renderReal(DrawContext context, int x, int y, boolean leftPressed, boolean rightPressed) {
		int w = MOUSE_W, h = MOUSE_H, cx = x + w / 2, split = MOUSE_SPLIT;
		int radius = w / 2 - 1;
		int accent = net.veloclient.velo.client.hud.HudLook.own(pressedColor, 0xFFFF4444, net.veloclient.velo.client.hud.HudLook.accent()) | 0xFF000000;
		int shell = idleColor != DEFAULT_IDLE_COLOR ? idleColor | 0xFF000000 : 0xFF30323C;
		long now = System.nanoTime();
		float ms = Math.min(100f, (now - lastFrame) / 1e6f);
		lastFrame = now;
		leftTravel = KeystrokesModule.travel(leftTravel, leftPressed, ms);
		rightTravel = KeystrokesModule.travel(rightTravel, rightPressed, ms);
		// drawn like the keycaps: dark base, then every click surface its own cap (lit side walls, lighter top face)
		VeloDraw.fillRounded(context, x - 2, y + 24, 5, 9, 2, 0xFF5C5F6D);
		VeloDraw.fillRounded(context, x - 2, y + 35, 5, 9, 2, 0xFF5C5F6D);
		VeloDraw.fillRounded(context, x, y, w, h, radius, 0xFF1C1D24);
		int face = idleColor != DEFAULT_IDLE_COLOR ? idleColor | 0xFF000000 : 0xFF4A4D5A;
		for (int side = 0; side < 2; side++) {
			float t = side == 0 ? leftTravel : rightTravel;
			float off = 2f * t;
			int from = side == 0 ? x : cx + 2;
			int to = side == 0 ? cx - 1 : x + w;
			context.enableScissor(from, y, to, y + split);
			VeloDraw.fillRounded(context, x + 2f, y + 2f + off, w - 4f, h - 4f, radius - 2f, blend(0xFF727688, accent, t));
			context.disableScissor();
			context.enableScissor(side == 0 ? x : cx + 3, y, side == 0 ? cx - 2 : x + w, y + split - 3 + Math.round(off));
			VeloDraw.fillRounded(context, x + 3f, y + 2.75f + off, w - 6f, h - 5f, radius - 3f, blend(face, accent, 0.8f * t));
			context.disableScissor();
		}
		// the palm rest under the buttons
		context.enableScissor(x, y + split + 2, x + w, y + h);
		VeloDraw.fillRounded(context, x + 2f, y + 2f, w - 4f, h - 4f, radius - 2f, 0xFF4A4D5A);
		VeloDraw.fillRounded(context, x + 3f, y + 2f, w - 6f, h - 6f, radius - 3f, 0xFF33353F);
		context.disableScissor();
		VeloDraw.fillRounded(context, cx - 3, y + 4, 7, 15, 3, 0xFF0E0F13);
		// the wheel: it sinks when pressed, its ridges roll with the scrolling
		middleTravel = KeystrokesModule.travel(middleTravel, middlePressed(MinecraftClient.getInstance()), ms);
		wheel += (wheelTarget - wheel) * Math.min(1f, ms / 60f);
		float wy = y + 5f + 1.5f * middleTravel;
		int tint = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			int a = 0x9598A4 >> shift & 0xFF, b = accent >> shift & 0xFF;
			tint |= Math.round(a + (b - a) * middleTravel) << shift;
		}
		VeloDraw.fillRounded(context, cx - 2f, wy, 5f, 13f - middleTravel, 2f, tint);
		float phase = (wheel % 4f + 4f) % 4f;
		for (int i = 0; i < 3; i++) {
			float ry = 1.5f + phase + i * 4f;
			if (ry < 12f - middleTravel) {
				VeloDraw.fillRounded(context, cx - 2f, wy + ry, 5f, 1f, 0f, 0xFF3A3D48);
			}
		}
		VeloDraw.fillRounded(context, cx - 6, y + h - 9, 12, 2, 1, accent);
		if (showCps) {
			// each button carries its own number and takes it down with it
			float textY = y + 17f;
			var legendL = net.veloclient.velo.client.hud.HudLook.legend(String.valueOf(CpsTracker.leftCps()));
			var legendR = net.veloclient.velo.client.hud.HudLook.legend(String.valueOf(CpsTracker.rightCps()));
			net.veloclient.velo.client.hud.HudLook.legendCentred(context, legendL, x + w / 4f + 0.5f, textY + 2f * leftTravel, w / 2f - 7f, textColor);
			net.veloclient.velo.client.hud.HudLook.legendCentred(context, legendR, x + 3f * w / 4f, textY + 2f * rightTravel, w / 2f - 7f, textColor);
		}
	}

	@Override
	public int width() {
		return switch (style) {
			case STYLE_TEXT -> net.veloclient.velo.client.hud.HudLook.measure("00 | 00 CPS");
			case STYLE_MOUSE, STYLE_REAL -> MOUSE_W;
			default -> BOX_WIDTH;
		};
	}

	@Override
	public int height() {
		return switch (style) {
			case STYLE_TEXT -> MinecraftClient.getInstance().textRenderer.fontHeight;
			case STYLE_MOUSE, STYLE_REAL -> MOUSE_H;
			default -> showBodyBox ? BOX_HEIGHT : TOP_HEIGHT + INSET * 2;
		};
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ChoiceField("Style", STYLES, () -> style, v -> style = v),
				new ConfigField.ToggleField("Show CPS Numbers", () -> showCps, v -> showCps = v),
				new ConfigField.ToggleField("Show Body Box (Boxes style)", () -> showBodyBox, v -> showBodyBox = v),
				new ConfigField.ColorField("Pressed Color", () -> pressedColor, v -> pressedColor = v, true),
				new ConfigField.ColorField("Idle Color", () -> idleColor, v -> idleColor = v, true),
				new ConfigField.ColorField("Text Color", () -> textColor, v -> textColor = v, true));
	}
}

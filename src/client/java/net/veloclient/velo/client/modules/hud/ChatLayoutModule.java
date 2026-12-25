package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.hud.AnchoredHud;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.client.hud.HudSample;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Scales the vanilla chat and moves it anywhere (drag it in Edit HUD), with its own width, height (closed and open) and
 * background opacity. The chat stays vanilla's: messages, Chat Heads, Emoji Chat, links and hover text keep working,
 * because the move happens inside the chat's own drawing and hit-testing ({@code ChatLayoutMixin}):
 * <ul>
 * <li>1.21.11+: one extra pose step in the chat's private draw method, which the HUD chat, the open chat, its hover and
 * ChatScreen's click handler all run through - links are hit where they're drawn;</li>
 * <li>1.21.1-1.21.10: the chat draws under the transform and the mouse is mapped back before vanilla's line lookup.</li>
 * </ul>
 * The typing line and command suggestions stay at the bottom of the screen where vanilla puts them.
 */
public final class ChatLayoutModule extends AbstractModule implements AnchoredHud, Configurable {

	/** Sliders at their lowest step: the game's own Chat Settings value is used. */
	private static final String GAME_SETTING = "Game setting";

	private static ChatLayoutModule instance;

	private final HudPosition position = new HudPosition(0f, 1f, HudPosition.Corner.ANCHORED, 1f);
	/** 0 = the game's setting; else pixels. */
	private double chatWidth = 0;
	private double chatHeight = 0;
	private double chatHeightOpen = 0;
	/** Below 0 = the game's Text Background Opacity; else percent. */
	private double background = -5;

	public ChatLayoutModule() {
		super("chat-layout", "Chat Layout", "Scale the chat, move it anywhere, and give it its own size and background.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, false);
		instance = this;
	}

	private static ChatLayoutModule on() {
		ChatLayoutModule m = instance;
		return m != null && m.isEnabled() ? m : null;
	}

	@Override
	public void onEnable() {
		rewrap();
	}

	@Override
	public void onDisable() {
		rewrap();
	}

	@Override
	public HudPosition position() {
		return position;
	}

	// ---- vanilla's chat settings (version facade)

	private static double vanillaScale() {
		//? if <26.1 {
		return MinecraftClient.getInstance().options.getChatScale().getValue();
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().options.chatScale().get();
		*///?}
	}

	private static double vanillaSpacing() {
		//? if <26.1 {
		return MinecraftClient.getInstance().options.getChatLineSpacing().getValue();
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().options.chatLineSpacing().get();
		*///?}
	}

	private static int vanillaWidth() {
		//? if <26.1 {
		return net.minecraft.client.gui.hud.ChatHud.getWidth(MinecraftClient.getInstance().options.getChatWidth().getValue());
		//?} else {
		/*return net.minecraft.client.gui.components.ChatComponent.getWidth(net.minecraft.client.Minecraft.getInstance().options.chatWidth().get());
		*///?}
	}

	private static int vanillaHeight(boolean open) {
		//? if <26.1 {
		var options = MinecraftClient.getInstance().options;
		return net.minecraft.client.gui.hud.ChatHud.getHeight(open ? options.getChatHeightFocused().getValue() : options.getChatHeightUnfocused().getValue());
		//?} else {
		/*var options = net.minecraft.client.Minecraft.getInstance().options;
		return net.minecraft.client.gui.components.ChatComponent.getHeight(open ? options.chatHeightFocused().get() : options.chatHeightUnfocused().get());
		*///?}
	}

	/** Re-wraps the chat lines (a new width) - vanilla does the same when its own chat sliders change. */
	private static void rewrap() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null) {
			return;
		}
		client.execute(() -> {
			//? if <26.1 {
			if (client.inGameHud != null) {
				client.inGameHud.getChatHud().reset();
			}
			//?} else if <26.2 {
			/*if (client.gui != null) {
				client.gui.getChat().rescaleChat();
			}
			*///?} else {
			/*if (client.gui != null && client.gui.hud != null) {
				client.gui.hud.getChat().rescaleChat();
			}
			*///?}
		});
	}

	// ---- what the chat mixin asks

	/** The chat width in pixels to use instead of vanilla's, or 0. */
	public static int widthOverride() {
		ChatLayoutModule m = on();
		return m == null || m.chatWidth < 40 ? 0 : (int) Math.round(m.chatWidth);
	}

	/** The chat height (closed or open) in pixels to use instead of vanilla's, or 0. */
	public static int heightOverride(boolean open) {
		ChatLayoutModule m = on();
		double h = m == null ? 0 : open ? m.chatHeightOpen : m.chatHeight;
		return h < 20 ? 0 : (int) Math.round(h);
	}

	/** The chat background opacity (0-1) to use instead of the game's Text Background Opacity, or -1. */
	public static double backgroundOverride() {
		ChatLayoutModule m = on();
		return m == null || m.background < 0 ? -1 : m.background / 100.0;
	}

	private static int effectiveWidth() {
		int w = widthOverride();
		return w > 0 ? w : vanillaWidth();
	}

	private static int effectiveHeight(boolean open) {
		int h = heightOverride(open);
		return h > 0 ? h : vanillaHeight(open);
	}

	/** The closed chat's area in pixels at 100% {width, height}: its lines and their background, as vanilla lays them out. */
	private static int[] chatArea() {
		double f = vanillaScale();
		if (f <= 0.01) {
			f = 1;
		}
		int lineHeight = Math.max(1, (int) (9 * (vanillaSpacing() + 1)));
		int lines = Math.max(1, effectiveHeight(false) / lineHeight);
		int w = (int) Math.round((Math.ceil(effectiveWidth() / f) + 8) * f);
		int h = Math.max(1, (int) Math.round(lines * lineHeight * f));
		return new int[] {w, h};
	}

	@Override
	public int width() {
		return chatArea()[0];
	}

	@Override
	public int height() {
		return chatArea()[1];
	}

	@Override
	public void anchor(int screenWidth, int screenHeight) {
		if (!position.placed()) {
			int[] area = chatArea();
			position.setAuto(0, Math.round(screenHeight - 40 - HotbarLayoutModule.chatLift() - area[1] * position.scale()), screenWidth, screenHeight);
		}
	}

	/**
	 * {left, top, scale, vanillaLeft, vanillaTop} for a screen of this size, or null when the chat stays where vanilla
	 * draws it (not dragged, 100%, and no enlarged hotbar under it - also with this module off).
	 */
	public static float[] transform(int screenWidth, int screenHeight) {
		ChatLayoutModule m = on();
		// Hotbar Layout made the hotbar bigger at its own spot: the chat's own spot moves up with its hearts row
		int lift = HotbarLayoutModule.chatLift();
		if (m == null) {
			if (lift == 0) {
				return null;
			}
			int vanillaTop = screenHeight - 40 - chatArea()[1];
			return new float[] {0, vanillaTop - lift, 1f, 0, vanillaTop};
		}
		float s = m.position.scale();
		if (!m.position.placed() && Math.abs(s - 1f) < 0.001f && lift == 0) {
			return null;
		}
		int[] area = chatArea();
		int vanillaTop = screenHeight - 40 - area[1];
		if (!m.position.placed()) {
			// scaled around its bottom-left corner: it grows up and to the right, like vanilla's own chat
			return new float[] {0, screenHeight - 40 - lift - area[1] * s, s, 0, vanillaTop};
		}
		int w = Math.round(area[0] * s);
		int h = Math.round(area[1] * s);
		return new float[] {m.position.resolveX(screenWidth, w), m.position.resolveY(screenHeight, h), s, 0, vanillaTop};
	}

	/** {@link #transform} for the current window. */
	public static float[] transform(int screenHeight) {
		if (on() == null && HotbarLayoutModule.chatLift() == 0) {
			return null;
		}
		return transform(MinecraftClient.getInstance().getWindow().getScaledWidth(), screenHeight);
	}

	/** Screen x of the mouse -> where that point is in the chat as vanilla lays it out (1.21.1-1.21.10 hit-testing). */
	public static double unmapX(double x) {
		float[] t = transform(MinecraftClient.getInstance().getWindow().getScaledHeight());
		return t == null ? x : (x - t[0]) / t[2] + t[3];
	}

	public static double unmapY(double y) {
		float[] t = transform(MinecraftClient.getInstance().getWindow().getScaledHeight());
		return t == null ? y : (y - t[1]) / t[2] + t[4];
	}

	/** Before the chat draws (1.21.1-1.21.10): moves the pose; returns whether it pushed (then pop). */
	public static boolean push(DrawContext context) {
		float[] t = transform(context.getScaledWindowWidth(), context.getScaledWindowHeight());
		if (t == null) {
			return false;
		}
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(t[0], t[1]);
		context.getMatrices().scale(t[2], t[2]);
		context.getMatrices().translate(-t[3], -t[4]);
		return true;
	}

	public static void pop(DrawContext context) {
		context.getMatrices().popMatrix();
	}

	/**
	 * On screen the real chat is the element; Edit HUD shows faint rows so the box isn't empty while no message is up,
	 * and previews (away from its spot) show a few sample lines.
	 */
	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		boolean offScreen = HudSample.offScreen();
		if (!offScreen && !HudSample.active()) {
			return;
		}
		int[] area = chatArea();
		var renderer = MinecraftClient.getInstance().textRenderer;
		String[] lines = {"<Steve> anyone up for bed wars?", "<Alex> gg, that was close", "[Server] Welcome back!"};
		int rowHeight = 9;
		int alpha = offScreen ? 0x80 : 0x38;
		double bg = backgroundOverride();
		if (bg >= 0) {
			alpha = (int) Math.round(bg * (offScreen ? 255 : 110));
		}
		int rows = Math.min(lines.length, Math.max(1, area[1] / rowHeight));
		for (int i = 0; i < rows; i++) {
			int ly = y + area[1] - (rows - i) * rowHeight;
			context.fill(x, ly, x + area[0], ly + rowHeight, alpha << 24);
			if (offScreen) {
				// (in Edit HUD only the rows: the real messages show there and would sit on top of sample text)
				context.drawTextWithShadow(renderer, Text.literal(lines[lines.length - rows + i]), x + 4, ly + 1, 0xFFFFFFFF);
			}
		}
	}

	private static String px(double v, double min) {
		return v < min ? GAME_SETTING : Math.round(v) + " px";
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.SliderField("Chat Size", 50, 300, () -> Math.round(position.scale() * 100),
						v -> position.setScale((float) (Math.round(v / 5) * 5) / 100f), v -> Math.round(v) + "%"),
				new ConfigField.SliderField("Chat Width", 35, 500, () -> chatWidth < 40 ? 35 : chatWidth,
						v -> {
							chatWidth = v < 40 ? 0 : Math.round(v / 5) * 5;
							rewrap();
						}, v -> px(v, 40)),
				new ConfigField.SliderField("Chat Height", 15, 400, () -> chatHeight < 20 ? 15 : chatHeight,
						v -> chatHeight = v < 20 ? 0 : Math.round(v / 5) * 5, v -> px(v, 20)),
				new ConfigField.SliderField("Chat Height While Typing", 15, 400, () -> chatHeightOpen < 20 ? 15 : chatHeightOpen,
						v -> chatHeightOpen = v < 20 ? 0 : Math.round(v / 5) * 5, v -> px(v, 20)),
				new ConfigField.SliderField("Background Opacity", -5, 100, () -> background,
						v -> background = v < 0 ? -5 : Math.round(v / 5) * 5, v -> v < 0 ? GAME_SETTING : Math.round(v) + "%"),
				new ConfigField.ActionButtonField("Reset Size And Position", () -> {
					position.resetToDefault();
					net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
				}));
	}
}

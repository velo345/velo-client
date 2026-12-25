package net.veloclient.velo.client.modules.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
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
 * Scales the vanilla hotbar and moves it anywhere (drag it in Edit HUD). Nothing is redrawn: vanilla's own hotbar,
 * offhand slot, item counts, hearts, hunger, armor, air, XP bar and level, mount bars, held item name and action bar are
 * drawn under one transform, so they stay together exactly as vanilla lays them out - and every Velo look module that
 * draws inside them (Hotbar Colors, Hearts, Hunger, Armor Bar, XP Bar) moves along.
 *
 * <p>The transform is applied around each vanilla element: Fabric's HUD element registry from 1.21.5
 * ({@code HudManager.register}), {@code HotbarLayoutMixin} on 1.21.1/1.21.4. With the default size and spot it is
 * no transform at all.
 */
public final class HotbarLayoutModule extends AbstractModule implements AnchoredHud, Configurable {

	/** Hotbar (182) plus room for the offhand slot or attack indicator on either side (29 each). */
	public static final int BOX_W = 240;
	/** From the top of the armor row (49 above the bottom) to the bottom of the hotbar - the Edit HUD box holds all of it. */
	public static final int BOX_H = 49;
	/** From the top of the hearts row to the bottom of the hotbar: what the chat has to stay clear of. */
	private static final int HEARTS_H = 39;
	/**
	 * How far (vanilla pixels) the parts vanilla draws above the bars - action bar, held item name - go down when the hotbar
	 * sits in the upper half of the screen: right under the hotbar instead of off the top edge.
	 */
	private static final int BELOW_DY = 76;

	private static HotbarLayoutModule instance;

	private final HudPosition position = new HudPosition(0.5f, 1f, HudPosition.Corner.ANCHORED, 1f);

	public HotbarLayoutModule() {
		super("hotbar-layout", "Hotbar Layout", "Scale the hotbar and move it anywhere - hearts, hunger, XP and the action bar stay with it.",
				ModuleCategory.HUD, SafetyTag.ALWAYS_SAFE, false);
		instance = this;
	}

	@Override
	public HudPosition position() {
		return position;
	}

	@Override
	public int width() {
		return BOX_W;
	}

	@Override
	public int height() {
		return BOX_H;
	}

	@Override
	public void anchor(int screenWidth, int screenHeight) {
		if (!position.placed()) {
			float s = position.scale();
			position.setAuto(Math.round(screenWidth / 2 - BOX_W / 2f * s), Math.round(screenHeight - BOX_H * s), screenWidth, screenHeight);
		}
	}

	/**
	 * {left, top, scale, vanillaLeft, vanillaTop}: the box drawn at vanilla's (vanillaLeft, vanillaTop) goes to (left,
	 * top) at {@code scale}. Null when nothing changes (off, or the vanilla spot at 100%).
	 */
	private float[] transform(int screenWidth, int screenHeight) {
		float s = position.scale();
		int vanillaLeft = screenWidth / 2 - BOX_W / 2;   // vanilla centres the hotbar on the integer half
		int vanillaTop = screenHeight - BOX_H;
		if (!position.placed()) {
			if (Math.abs(s - 1f) < 0.001f) {
				return null;
			}
			// scaled around the bottom centre: the hotbar stays on the bottom edge, in the middle
			return new float[] {screenWidth / 2 - BOX_W / 2f * s, screenHeight - BOX_H * s, s, vanillaLeft, vanillaTop};
		}
		int w = Math.round(BOX_W * s);
		int h = Math.round(BOX_H * s);
		return new float[] {position.resolveX(screenWidth, w), position.resolveY(screenHeight, h), s, vanillaLeft, vanillaTop};
	}

	/**
	 * Before a vanilla hotbar-area element draws: moves the pose to the hotbar's spot and size. Returns whether it pushed
	 * (then {@link #pop} after the element).
	 */
	public static boolean push(DrawContext context) {
		return push(context, false);
	}

	/**
	 * {@link #push} for the parts vanilla draws above the bars (action bar, held item name): with the hotbar in the upper
	 * half of the screen they go under it, so they never leave the screen.
	 */
	public static boolean pushAbove(DrawContext context) {
		return push(context, true);
	}

	private static boolean push(DrawContext context, boolean above) {
		HotbarLayoutModule m = instance;
		if (m == null || !m.isEnabled()) {
			return false;
		}
		float[] t = m.transform(context.getScaledWindowWidth(), context.getScaledWindowHeight());
		if (t == null) {
			return false;
		}
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(t[0], t[1]);
		context.getMatrices().scale(t[2], t[2]);
		boolean below = above && t[1] + BOX_H * t[2] / 2f < context.getScaledWindowHeight() / 2f;
		context.getMatrices().translate(-t[3], -t[4] + (below ? BELOW_DY : 0));
		return true;
	}

	/**
	 * How far the chat's own spot goes up so it stays clear of an enlarged hotbar left at the bottom - vanilla keeps the
	 * chat just above the hearts. 0 when the hotbar is off, moved, or not larger than vanilla's.
	 */
	public static int chatLift() {
		HotbarLayoutModule m = instance;
		if (m == null || !m.isEnabled() || m.position.placed()) {
			return 0;
		}
		float s = m.position.scale();
		return s > 1.001f ? (int) Math.ceil(HEARTS_H * (s - 1f)) : 0;
	}

	public static void pop(DrawContext context) {
		context.getMatrices().popMatrix();
	}

	/** Changes whenever the transform does - part of Velo Turbo's hotbar cache key, so a moved hotbar never replays stale. */
	public static long layoutKey() {
		HotbarLayoutModule m = instance;
		if (m == null || !m.isEnabled()) {
			return 0;
		}
		HudPosition p = m.position;
		long h = Float.floatToIntBits(p.scale());
		h = h * 31 + (p.placed() ? Float.floatToIntBits(p.xFraction()) * 31L + Float.floatToIntBits(p.yFraction()) : 7);
		return h * 31 + 1;
	}

	/**
	 * On screen the real hotbar (behind the editor) is the element - nothing extra. Away from its spot (settings
	 * preview, dragged out of the drawer) a stand-in: hearts, hunger, XP bar and the slots.
	 */
	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		if (!HudSample.offScreen()) {
			return;
		}
		int bx = x + (BOX_W - 182) / 2;
		for (int i = 0; i < 10; i++) {
			sprite(context, i < 6 ? "hud/armor_full" : "hud/armor_empty", bx + i * 8, y, 9, 9);
		}
		y += 10;
		for (int i = 0; i < 10; i++) {
			sprite(context, "hud/heart/container", bx + i * 8, y, 9, 9);
			sprite(context, i < 8 ? "hud/heart/full" : i == 8 ? "hud/heart/half" : "hud/heart/container", bx + i * 8, y, 9, 9);
			int fx = bx + 182 - 9 - i * 8;
			sprite(context, "hud/food_empty", fx, y, 9, 9);
			sprite(context, i < 7 ? "hud/food_full" : "hud/food_empty", fx, y, 9, 9);
		}
		sprite(context, "hud/experience_bar_background", bx, y + 10, 182, 5);
		context.enableScissor(bx, y + 10, bx + 110, y + 15);
		sprite(context, "hud/experience_bar_progress", bx, y + 10, 182, 5);
		context.disableScissor();
		sprite(context, "hud/hotbar", bx, y + 17, 182, 22);
		long slot = (System.currentTimeMillis() / 900) % 9;
		sprite(context, "hud/hotbar_selection", bx - 1 + (int) slot * 20, y + 16, 24, 23);
		sprite(context, "hud/hotbar_offhand_left", bx - 29, y + 16, 29, 24);
	}

	private static void sprite(DrawContext context, String name, int x, int y, int w, int h) {
		context.drawGuiTexture(RenderPipelines.GUI_TEXTURED, Identifier.of("minecraft", name), x, y, w, h);
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.SliderField("Hotbar Size", 50, 300, () -> Math.round(position.scale() * 100),
						v -> {
							position.setScale((float) (Math.round(v / 5) * 5) / 100f);
							MinecraftClient client = MinecraftClient.getInstance();
							if (client != null && client.getWindow() != null) {
								anchor(client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight());
							}
						},
						v -> Math.round(v) + "%"),
				new ConfigField.ActionButtonField("Reset Size And Position", () -> {
					position.resetToDefault();
					net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
				}));
	}
}

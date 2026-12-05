package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.HitResult;

/**
 * Opponent Armor on 1.8.9: other players' worn armor tinted green, yellow, orange and red by each piece's own
 * durability (flashing when almost broken), plus an optional HUD row with the armor of the player you fight or look at.
 * The tint is applied by {@code ArmorLayerTintMixin} as the colour the armor layer is drawn with. Only what the server
 * sends is shown - undamaged pieces and pieces without durability keep their normal look.
 */
public final class OpponentArmor extends LegacyModule {

	static OpponentArmor instance;
	final Setting.Toggle tint = add(new Setting.Toggle("Durability Tint", true));
	/** On: plain armor texture in the durability colour (reads the same on every material). Off: multiply the armor's own texture. */
	final Setting.Toggle solid = add(new Setting.Toggle("Solid Color Look", true));
	final Setting.Toggle teammates = add(new Setting.Toggle("Tint Teammates Too", false));
	final Setting.Toggle own = add(new Setting.Toggle("Tint Your Own Armor", false));
	final Setting.Slider strength = add(new Setting.Slider("Tint Strength", 10, 100, 5, 75, "%"));
	final Setting.Toggle row = add(new Setting.Toggle("HUD Row", false));

	private static final int GREEN = 0x4CFF6A;
	private static final int YELLOW = 0xFFE14A;
	private static final int ORANGE = 0xFF9A2E;
	private static final int RED = 0xFF3B3B;

	private int targetId = Integer.MIN_VALUE;
	private long targetAt;

	OpponentArmor() {
		super("opponent-armor", "Opponent Armor", "PvP",
				"Tints other players' armor by durability (green to red, flashing when almost broken); optional HUD row with their armor.",
				true, false, 0.30f, 0.56f);
		instance = this;
	}

	// ---------------------------------------------------------------- tint (render thread, from ArmorLayerTintMixin)

	/** The durability colour (0xRRGGBB, strength + flash applied) {@code stack} on {@code wearer} is drawn with, or -1. */
	public static int colorFor(LivingEntity wearer, ItemStack stack) {
		OpponentArmor m = instance;
		if (m == null || !m.enabled || !m.tint.value || !(wearer instanceof PlayerEntity) || stack == null) {
			return -1;
		}
		Minecraft mc = Minecraft.getInstance();
		if (wearer == mc.player) {
			if (!m.own.value) {
				return -1;
			}
		} else if (!m.teammates.value && mc.player != null && mc.player.isInSameTeam(wearer)) {
			return -1;
		}
		if (!stack.isDamageable() || stack.getMaxDamage() <= 0) {
			return -1; // no durability sent (or unbreakable): never guess
		}
		float left = 1f - (float) stack.getDamage() / stack.getMaxDamage();
		if (left >= 0.9995f) {
			return -1;
		}
		double k = m.strength.value / 100.0;
		if (left * 100 < 12) {
			// almost broken: pulse towards white, twice a second
			double pulse = 0.5 + 0.5 * Math.sin(System.nanoTime() / 1e9 * Math.PI * 4);
			k *= 0.35 + 0.65 * pulse;
		}
		return lerp(0xFFFFFF, durability(left), (float) Math.max(0, Math.min(1, k)));
	}

	public static boolean solidLook() {
		return instance != null && instance.solid.value;
	}

	/** Green at full -> yellow at 70% -> orange at 40% -> red at 20% and below. */
	static int durability(float left) {
		float p = left * 100f;
		if (p <= 20) {
			return RED;
		}
		if (p <= 40) {
			return lerp(RED, ORANGE, (p - 20) / 20f);
		}
		if (p <= 70) {
			return lerp(ORANGE, YELLOW, (p - 40) / 30f);
		}
		return lerp(YELLOW, GREEN, (p - 70) / 30f);
	}

	private static int lerp(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return r << 16 | g << 8 | bl;
	}

	// ---------------------------------------------------------------- HUD row

	@Override
	public void frame(Minecraft mc) {
		if (!row.value || mc.player == null) {
			return;
		}
		// The player you aim at (and so hit) is who the row shows, for 4 seconds after.
		HitResult hit = mc.crosshairTarget;
		Entity looked = hit != null && hit.type == HitResult.Type.ENTITY ? hit.entity : null;
		if (looked instanceof PlayerEntity && looked != mc.player) {
			targetId = looked.getNetworkId();
			targetAt = System.currentTimeMillis();
		}
	}

	@Override
	public int[] render(Minecraft mc, int x, int y, boolean preview) {
		if (!row.value) {
			return new int[] {0, 0};
		}
		ItemStack[] pieces = new ItemStack[4];
		Entity e = targetId == Integer.MIN_VALUE || mc.world == null || System.currentTimeMillis() - targetAt > 4000 ? null : mc.world.getEntity(targetId);
		if (e instanceof LivingEntity living && living.isAlive()) {
			for (int i = 0; i < 4; i++) {
				pieces[i] = living.getArmor(3 - i);
			}
		} else if (!preview) {
			return new int[] {0, 0};
		}
		int n = 0;
		for (ItemStack s : pieces) {
			if (s != null) {
				n++;
			}
		}
		if (n == 0 && !preview) {
			return new int[] {0, 0};
		}
		int w = 4 + Math.max(1, n) * 20;
		int h = 32;
		GuiElement.fill(x, y, x + w, y + h, 0xA0101014);
		if (n == 0) {
			String t = "Opponent Armor";
			mc.textRenderer.drawWithShadow(t, x + 4, y + 12, 0xFFB8B8C0);
			return new int[] {Math.max(w, mc.textRenderer.getWidth(t) + 8), h};
		}
		GlStateManager.pushMatrix();
		Lighting.turnOnGui();
		int cx = x + 2;
		for (ItemStack s : pieces) {
			if (s != null) {
				mc.getItemRenderer().renderGuiItem(s, cx + 2, y + 2);
				cx += 20;
			}
		}
		Lighting.turnOff();
		GlStateManager.popMatrix();
		cx = x + 2;
		for (ItemStack s : pieces) {
			if (s == null) {
				continue;
			}
			String t;
			int color;
			if (s.isDamageable() && s.getMaxDamage() > 0) {
				float left = 1f - (float) s.getDamage() / s.getMaxDamage();
				t = String.valueOf(Math.round(left * 100));
				color = 0xFF000000 | durability(left);
			} else {
				t = "-";
				color = 0xFFB8B8C0;
			}
			mc.textRenderer.drawWithShadow(t, cx + 10 - mc.textRenderer.getWidth(t) / 2, y + 21, color);
			cx += 20;
		}
		return new int[] {w, h};
	}
}

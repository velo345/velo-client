package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PotionItem;
import net.minecraft.resource.Identifier;
import net.veloclient.legacy.ui.Gfx;

import java.util.Locale;

/**
 * The PvP modules of the modern versions that make sense on 1.8.9 (same ids, names and settings where the game allows):
 * Combo Counter, Target HUD, Pot Counter, Arrow Counter, Direction, Custom Crosshair, Low Health Warning, Auto GG,
 * Hit Sounds, Low Fire, FOV and Toggle Sneak. Totems, shields, attack cooldowns and the like don't exist on 1.8.
 */
public final class PvpModules {

	private PvpModules() {
	}

	static int value(Minecraft mc, String number, String unit, int x, int y, boolean background, int color) {
		String t = number + (unit.isEmpty() ? "" : " §7" + unit);
		return LegacyFeatures.line(mc, t, x, y, color, background);
	}

	static int lineHeight(boolean background) {
		return background && HudKit.hasBackground() ? 15 : 9;
	}

	// ---------------------------------------------------------------- Combo Counter

	static final class ComboCounter extends LegacyModule {
		final Setting.Toggle hideZero = add(new Setting.Toggle("Hide At Zero", false));
		final Setting.Toggle colorByCombo = add(new Setting.Toggle("Color By Combo", true));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));

		ComboCounter() {
			super("combo-counter", "Combo Counter", "PvP", "Counts the hits you land in a row without getting hit back.", true, false, 0.005f, 0.49f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			int combo = preview && Combat.combo == 0 ? 4 : Combat.combo;
			if (combo == 0 && hideZero.value && !preview) {
				return new int[] {0, 0};
			}
			int color = LegacyFeatures.TEXT;
			if (colorByCombo.value) {
				color = combo >= 5 ? 0xFFFF5A5A : combo >= 3 ? 0xFFFFC94A : combo >= 1 ? 0xFF8CF08C : LegacyFeatures.TEXT;
			}
			int w = value(mc, String.valueOf(combo), "Combo", x, y, background.value, color);
			return new int[] {w, lineHeight(background.value)};
		}
	}

	// ---------------------------------------------------------------- Target HUD

	static final class TargetHud extends LegacyModule {
		final Setting.Toggle armor = add(new Setting.Toggle("Show Armor & Held Item", true));
		final Setting.Toggle distance = add(new Setting.Toggle("Show Distance", true));
		final Setting.Toggle winning = add(new Setting.Toggle("Show Winning / Losing", true));
		final Setting.Toggle lookedAt = add(new Setting.Toggle("Also Show The Player You Look At", false));
		final Setting.Slider hold = add(new Setting.Slider("Keep Showing After Hit (s)", 1, 15, 1, 5, "s"));

		TargetHud() {
			super("target-hud", "Target HUD", "PvP", "Shows the player you're fighting: health, armor, distance and who's winning.", true, false, 0.58f, 0.56f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			PlayerEntity p = Combat.target(mc, (long) (hold.value * 1000));
			if (p == null && lookedAt.value && mc.crosshairTarget != null && mc.crosshairTarget.entity instanceof PlayerEntity looked) {
				p = looked;
			}
			if (p == null && !preview) {
				return new int[] {0, 0};
			}
			int w = 150;
			int h = armor.value ? 52 : 36;
			HudKit.panel(x, y, w, h);
			if (!HudKit.hasBackground()) {
				Gfx.round(x, y, w, h, 6f, 0x90101014);
			}
			String name = p == null ? "Opponent" : p.getName();
			float health = p == null ? 14f : p.getHealth() + p.getAbsorption();
			float max = p == null ? 20f : Math.max(1f, p.getMaxHealth());
			// face
			if (p instanceof ClientPlayerEntity cp) {
				mc.getTextureManager().bind(cp.getSkinTextureLocation());
				GlStateManager.color4f(1f, 1f, 1f, 1f);
				GuiElement.drawTexture(x + 5, y + 5, 8f, 8f, 8, 8, 26, 26, 64f, 64f);
				GuiElement.drawTexture(x + 5, y + 5, 40f, 8f, 8, 8, 26, 26, 64f, 64f);
			} else {
				Gfx.round(x + 5, y + 5, 26, 26, 4f, 0x40FFFFFF);
			}
			int tx = x + 36;
			HudKit.text(mc, name, tx, y + 6, 0xFFFFFFFF);
			String hp = String.format(Locale.ROOT, "%.1f ❤", health / 2f);
			HudKit.text(mc, hp, x + w - 5 - HudKit.width(mc, hp), y + 6, 0xFFFF6A6A);
			// health bar
			float frac = Math.max(0f, Math.min(1f, health / max));
			int barColor = frac > 0.6f ? 0xFF5BE37D : frac > 0.3f ? 0xFFFFC94A : 0xFFFF5A5A;
			Gfx.round(tx, y + 19, w - 41, 4, 2f, 0x30FFFFFF);
			Gfx.round(tx, y + 19, Math.max(4f, (w - 41) * frac), 4, 2f, barColor);
			// distance + winning
			StringBuilder info = new StringBuilder();
			if (distance.value) {
				double d = p == null ? 3.2 : mc.player.distanceTo(p);
				info.append(String.format(Locale.ROOT, "%.1fm", d));
			}
			if (winning.value) {
				float mine = mc.player == null ? 20f : mc.player.getHealth() + mc.player.getAbsorption();
				String state = mine > health + 1 ? "§aWinning" : mine < health - 1 ? "§cLosing" : "§eEven";
				if (info.length() > 0) {
					info.append("  ");
				}
				info.append(state);
			}
			if (info.length() > 0) {
				HudKit.text(mc, info.toString(), tx, y + 27, 0xFFB4B4C0);
			}
			if (armor.value) {
				ItemStack[] items = new ItemStack[5];
				if (p != null) {
					for (int i = 0; i < 4; i++) {
						items[i] = p.getArmor(3 - i);
					}
					items[4] = p.getDisplayItemInHand();
				} else {
					items[0] = new ItemStack(Items.DIAMOND_HELMET);
					items[1] = new ItemStack(Items.IRON_CHESTPLATE);
					items[4] = new ItemStack(Items.DIAMOND_SWORD);
				}
				GlStateManager.pushMatrix();
				Lighting.turnOnGui();
				int ix = x + 5;
				for (ItemStack s : items) {
					if (s != null) {
						mc.getItemRenderer().renderGuiItem(s, ix, y + 34);
						mc.getItemRenderer().renderGuiItemDecorations(mc.textRenderer, s, ix, y + 34, "");
					}
					ix += 18;
				}
				Lighting.turnOff();
				GlStateManager.popMatrix();
			}
			return new int[] {w, h};
		}
	}

	// ---------------------------------------------------------------- Pot / Arrow Counter

	static boolean healingSplash(ItemStack s) {
		if (s == null || s.getItem() != Items.POTION) {
			return false;
		}
		int meta = s.getMetadata();
		return PotionItem.isSplashPotion(meta) && (meta & 15) == 5;   // splash + instant health
	}

	static int count(Minecraft mc, java.util.function.Predicate<ItemStack> what) {
		if (mc.player == null) {
			return 0;
		}
		int n = 0;
		for (ItemStack s : mc.player.inventory.items) {
			if (s != null && what.test(s)) {
				n += s.size;
			}
		}
		return n;
	}

	static final class PotCounter extends LegacyModule {
		final Setting.Choice counting = add(new Setting.Choice("Count", "Healing Splash", "Healing Splash", "All Splash", "All Potions"));
		final Setting.Slider warn = add(new Setting.Slider("Warn Below", 0, 16, 1, 3, ""));
		final Setting.Toggle hideNone = add(new Setting.Toggle("Hide When You Have None", false));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));
		private static final ItemStack ICON = new ItemStack(Items.POTION, 1, 16421);

		PotCounter() {
			super("pot-counter", "Pot Counter", "PvP", "Shows how many healing splash potions you have left.", true, false, 0.70f, 0.905f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			int n = count(mc, s -> counting.is("All Potions") ? s.getItem() == Items.POTION
					: counting.is("All Splash") ? s.getItem() == Items.POTION && PotionItem.isSplashPotion(s.getMetadata()) : healingSplash(s));
			if (preview && n == 0) {
				n = 8;
			}
			if (n == 0 && hideNone.value && !preview) {
				return new int[] {0, 0};
			}
			return iconCount(mc, ICON, n, n < warn.value, x, y, background.value);
		}
	}

	static int[] iconCount(Minecraft mc, ItemStack icon, int n, boolean warn, int x, int y, boolean background) {
		String t = String.valueOf(n);
		int tw = HudKit.width(mc, t);
		boolean plate = background && HudKit.hasBackground();
		// the same room left of the icon, right of the number, above and below
		int pad = plate ? 5 : 0;
		int w = 19 + tw + pad * 2;
		int h = plate ? 20 : 18;
		if (plate) {
			HudKit.panel(x, y, w, h);
		}
		x += pad;
		GlStateManager.pushMatrix();
		Lighting.turnOnGui();
		mc.getItemRenderer().renderGuiItem(icon, x, y + (h - 16) / 2);
		Lighting.turnOff();
		GlStateManager.popMatrix();
		HudKit.text(mc, t, x + 19, y + (h - 7) / 2f, warn ? 0xFFFF5A5A : 0xFFFFFFFF);
		return new int[] {w, h};
	}

	static final class ArrowCounter extends LegacyModule {
		final Setting.Toggle onlyBow = add(new Setting.Toggle("Only With A Bow", false));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));
		private static final ItemStack ICON = new ItemStack(Items.ARROW);

		ArrowCounter() {
			super("arrow-counter", "Arrow Counter", "PvP", "Shows how many arrows you have left.", true, false, 0.78f, 0.905f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			if (onlyBow.value && !preview && count(mc, s -> s.getItem() == Items.BOW) == 0) {
				return new int[] {0, 0};
			}
			int n = count(mc, s -> s.getItem() == Items.ARROW);
			if (preview && n == 0) {
				n = 64;
			}
			return iconCount(mc, ICON, n, n < 8, x, y, background.value);
		}
	}

	// ---------------------------------------------------------------- Direction

	static final class Direction extends LegacyModule {
		final Setting.Toggle degrees = add(new Setting.Toggle("Show Degrees", false));
		final Setting.Color accent = add(new Setting.Color("North / Marker Color", 0xFFE5373E));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));
		private static final String[] NAMES = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

		Direction() {
			super("direction-hud", "Direction", "PvP", "A compass strip showing which way you're facing.", true, false, 0.42f, 0.01f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			float yaw = mc.player == null ? 180f : ((mc.player.yaw % 360) + 360) % 360;
			int w = 140;
			int h = degrees.value ? 24 : 16;
			if (background.value && HudKit.hasBackground()) {
				HudKit.panel(x, y, w, h);
			}
			float pxPerDeg = 1.1f;
			float cx = x + w / 2f;
			float half = w / 2f - 8f;
			for (int d = 0; d < 360; d += 15) {
				float rel = d - yaw;
				while (rel < -180) {
					rel += 360;
				}
				while (rel > 180) {
					rel -= 360;
				}
				float off = rel * pxPerDeg;
				if (Math.abs(off) > half) {
					continue;
				}
				// marks fade out towards the strip's ends
				float fade = Math.max(0f, Math.min(1f, (half - Math.abs(off)) / 18f));
				if (fade < 0.05f) {
					continue;
				}
				float px = cx + off;
				if (d % 45 == 0) {
					String n = NAMES[(d / 45) % 8];
					int col = n.equals("N") ? accent.value | 0xFF000000 : n.length() == 1 ? 0xFFFFFFFF : 0xFFB4B4C0;
					HudKit.text(mc, n, px - HudKit.width(mc, n) / 2f, y + 4, Gfx.alpha(col, fade));
				} else {
					Gfx.rect(px, y + 6, 1, 4, Gfx.alpha(0x80FFFFFF, fade));
				}
			}
			Gfx.rect(cx - 0.5f, y + h - 3, 1, 3, accent.value | 0xFF000000);
			if (degrees.value) {
				String t = Math.round(yaw) + "°";
				HudKit.text(mc, t, cx - HudKit.width(mc, t) / 2f, y + 14, 0xFFB4B4C0);
			}
			return new int[] {w, h};
		}
	}

	// ---------------------------------------------------------------- Custom Crosshair

	public static final class CustomCrosshair extends LegacyModule {
		static CustomCrosshair instance;
		final Setting.Choice style = add(new Setting.Choice("Style", "Cross", "Cross", "Dot", "Circle", "Cross + Dot"));
		final Setting.Slider size = add(new Setting.Slider("Size", 2, 15, 1, 5, "px"));
		final Setting.Slider gap = add(new Setting.Slider("Gap", 0, 8, 1, 2, "px"));
		final Setting.Slider thickness = add(new Setting.Slider("Thickness", 0.5, 4, 0.5, 1, "px"));
		final Setting.Color color = add(new Setting.Color("Color", 0xFFFFFFFF));
		final Setting.Toggle outline = add(new Setting.Toggle("Outline", true));
		final Setting.Toggle targetColor = add(new Setting.Toggle("Red On Players", false));
		final Setting.Toggle thirdPerson = add(new Setting.Toggle("Show In Third Person", false));

		CustomCrosshair() {
			super("custom-crosshair", "Custom Crosshair", "PvP", "Replaces the vanilla crosshair with your own: style, size, gap, thickness, colour and outline.",
					false, false, 0, 0);
			instance = this;
		}

		/** GameGui.hasCrosshair: our crosshair replaces the vanilla one. */
		public static boolean replaces() {
			return instance != null && instance.enabled();
		}

		/** Drawn at the end of the HUD (GameGuiHudMixin). */
		public static void draw(Minecraft mc) {
			CustomCrosshair c = instance;
			if (c == null || !c.enabled() || mc.options.hideGui || mc.player == null) {
				return;
			}
			if (mc.options.perspective != 0 && !c.thirdPerson.value) {
				return;
			}
			if (mc.options.debugEnabled) {
				return;
			}
			Window window = new Window(mc);
			float scale = window.getScale();
			// centred on the exact screen middle, in device pixels
			GlStateManager.pushMatrix();
			GlStateManager.scalef(1f / scale, 1f / scale, 1f);
			float before = Gfx.dev;
			Gfx.dev = 1f;
			try {
				float cx = mc.width / 2;
				float cy = mc.height / 2;
				int col = c.color.value | 0xFF000000;
				if (c.targetColor.value && mc.crosshairTarget != null && mc.crosshairTarget.entity instanceof PlayerEntity) {
					col = 0xFFFF4040;
				}
				float k = Math.max(1f, scale / 2f);
				float s = (float) c.size.value * k;
				float g = (float) c.gap.value * k;
				float t = Math.max(1f, (float) c.thickness.value * k);
				Gfx.hold();
				try {
					if (c.outline.value) {
						shape(c, cx, cy, s, g, t, 0xC0000000, 1f);
					}
					shape(c, cx, cy, s, g, t, col, 0f);
				} finally {
					Gfx.release();
				}
			} finally {
				Gfx.dev = before;
				GlStateManager.popMatrix();
			}
		}

		private static void shape(CustomCrosshair c, float cx, float cy, float s, float g, float t, int col, float o) {
			float ht = t / 2f;
			if (c.style.is("Cross") || c.style.is("Cross + Dot")) {
				Gfx.rect(cx - ht - o, cy - g - s - o, t + 2 * o, s + 2 * o, col);
				Gfx.rect(cx - ht - o, cy + g - o, t + 2 * o, s + 2 * o, col);
				Gfx.rect(cx - g - s - o, cy - ht - o, s + 2 * o, t + 2 * o, col);
				Gfx.rect(cx + g - o, cy - ht - o, s + 2 * o, t + 2 * o, col);
			}
			if (c.style.is("Dot") || c.style.is("Cross + Dot")) {
				float r = Math.max(1f, t);
				Gfx.circle(cx, cy, r + o, col);
			}
			if (c.style.is("Circle")) {
				float r = g + s;
				Gfx.stroke(cx - r - o, cy - r - o, 2 * (r + o), 2 * (r + o), r + o, t + 2 * o, col);
			}
		}
	}

	// ---------------------------------------------------------------- Low Health Warning

	static final class LowHealthWarning extends LegacyModule {
		final Setting.Slider threshold = add(new Setting.Slider("Warn At Or Below", 1, 16, 1, 6, " hp"));
		final Setting.Slider intensity = add(new Setting.Slider("Intensity", 0.1, 1, 0.05, 0.6, ""));
		final Setting.Color color = add(new Setting.Color("Color", 0xFFE5373E));
		final Setting.Toggle heartbeat = add(new Setting.Toggle("Heartbeat Sound", false));
		private long nextBeat;

		LowHealthWarning() {
			super("low-health-warning", "Low Health Warning", "PvP", "Red glow around the screen (and a heartbeat) when your health is low.", false, false, 0, 0);
		}

		@Override
		public void frame(Minecraft mc) {
			if (mc.player == null || mc.player.getHealth() <= 0f || mc.player.getHealth() > threshold.value) {
				return;
			}
			float hp = mc.player.getHealth();
			float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 1000.0 * Math.PI * (hp <= threshold.value / 2 ? 3 : 2));
			float strength = (float) (intensity.value * (1f - (hp - 1f) / Math.max(1f, (float) threshold.value)) * pulse);
			strength = Math.max(0.15f * (float) intensity.value, Math.min(1f, strength));
			Window w = new Window(mc);
			int sw = w.getWidth();
			int sh = w.getHeight();
			int c = (color.value & 0xFFFFFF) | (Math.round(200 * strength) << 24);
			int clear = color.value & 0xFFFFFF;
			float band = Math.min(sw, sh) * 0.22f;
			Gfx.gradient(0, 0, sw, band, c, clear);
			Gfx.gradient(0, sh - band, sw, band, clear, c);
			Gfx.hgradient(0, 0, band, sh, c, clear);
			Gfx.hgradient(sw - band, 0, band, sh, clear, c);
			if (heartbeat.value && System.currentTimeMillis() >= nextBeat) {
				nextBeat = System.currentTimeMillis() + (hp <= threshold.value / 2 ? 600 : 1000);
				mc.getSoundManager().play(new SimpleSoundInstance(new Identifier("note.bd"), 0.6f, 0.6f, (float) mc.player.x, (float) mc.player.y,
						(float) mc.player.z));
			}
		}
	}

	// ---------------------------------------------------------------- Auto GG

	public static final class AutoGg extends LegacyModule {
		static AutoGg instance;
		private static final String[] TRIGGERS = {"1st killer", "winner:", "winners:", "winning team", "you won", "victory!", "game over",
				"won the game", "reward summary", "1st place", "won the duel", "match complete"};
		final Setting.Text message = add(new Setting.Text("Message", "gg", 100));
		final Setting.Slider delay = add(new Setting.Slider("Delay", 0, 5, 0.5, 0.5, "s"));
		final Setting.Text extra = add(new Setting.Text("Extra Triggers (comma separated)", "", 200));
		private long sendAt = -1;
		private long cooldownUntil;

		AutoGg() {
			super("auto-gg", "Auto GG", "PvP", "Sends \"gg\" in chat when a minigame ends (Hypixel, Bed Wars, SkyWars, Duels...).", false, false, 0, 0);
			instance = this;
		}

		/** Every chat line from the server (ClientPlayNetworkHandler.handleChatMessage). */
		public static void onChat(String text) {
			AutoGg m = instance;
			if (m == null || !m.enabled() || System.currentTimeMillis() < m.cooldownUntil) {
				return;
			}
			String lower = text.replaceAll("§.", "").toLowerCase(Locale.ROOT).trim();
			// what players say doesn't count (someone typing "you won")
			if (lower.contains(": ") && lower.indexOf(": ") < 20 && !lower.startsWith("winner")) {
				return;
			}
			java.util.List<String> triggers = new java.util.ArrayList<>(java.util.Arrays.asList(TRIGGERS));
			for (String e : m.extra.value.split(",")) {
				if (!e.isBlank()) {
					triggers.add(e.trim().toLowerCase(Locale.ROOT));
				}
			}
			for (String t : triggers) {
				if (lower.contains(t)) {
					m.cooldownUntil = System.currentTimeMillis() + 15_000;
					m.sendAt = System.currentTimeMillis() + Math.round(m.delay.value * 1000);
					return;
				}
			}
		}

		@Override
		public void tick(Minecraft mc) {
			if (sendAt > 0 && System.currentTimeMillis() >= sendAt) {
				sendAt = -1;
				if (mc.player != null && !message.value.isBlank()) {
					mc.player.sendChat(message.value.trim());
				}
			}
		}
	}

	// ---------------------------------------------------------------- Hit Sounds

	public static final class HitSounds extends LegacyModule {
		static HitSounds instance;
		private static final String[] NAMES = {"Ding", "Click", "Pop", "Pling", "Hat", "Bass", "Orb"};
		private static final String[] IDS = {"random.successful_hit", "random.click", "random.pop", "note.pling", "note.hat", "note.bassattack", "random.orb"};
		final Setting.Choice hit = add(new Setting.Choice("Hit Sound", "Ding", NAMES));
		final Setting.Choice crit = add(new Setting.Choice("Crit Sound", "Pling", NAMES));
		final Setting.Slider volume = add(new Setting.Slider("Volume", 0.1, 1, 0.05, 0.6, ""));
		final Setting.Slider pitch = add(new Setting.Slider("Pitch", 0.5, 2, 0.05, 1, "x"));
		final Setting.Toggle comboPitch = add(new Setting.Toggle("Higher Pitch With Combo", true));
		final Setting.Toggle mobs = add(new Setting.Toggle("Also On Mobs", false));

		HitSounds() {
			super("hit-sounds", "Hit Sounds", "PvP", "Plays a sound only you hear when your hits land - another one for crits.", false, false, 0, 0);
			instance = this;
		}

		static void play(Minecraft mc, LivingEntity target, boolean isCrit) {
			HitSounds m = instance;
			if (m == null || !m.enabled() || mc.player == null || !(target instanceof PlayerEntity) && !m.mobs.value) {
				return;
			}
			String name = (isCrit ? m.crit : m.hit).value;
			int i = java.util.Arrays.asList(NAMES).indexOf(name);
			float p = (float) m.pitch.value;
			if (m.comboPitch.value) {
				p *= 1f + Math.min(8, Math.max(0, Combat.combo - 1)) * 0.06f;
			}
			mc.getSoundManager().play(new SimpleSoundInstance(new Identifier(IDS[Math.max(0, i)]), (float) m.volume.value, p, (float) mc.player.x,
					(float) mc.player.y, (float) mc.player.z));
		}
	}

	// ---------------------------------------------------------------- Low Fire

	public static final class LowFire extends LegacyModule {
		static LowFire instance;
		final Setting.Slider lower = add(new Setting.Slider("Lower By", 0, 0.6, 0.05, 0.3, ""));
		final Setting.Toggle hideFireRes = add(new Setting.Toggle("Hide Fire Completely With Fire Resistance", true));

		LowFire() {
			super("low-fire", "Low Fire", "PvP", "Lowers the fire overlay while you burn - or hides it with Fire Resistance.", false, false, 0, 0);
			instance = this;
		}

		/** How far the first-person fire moves down, or -1 to hide it (ItemInHandRenderer.renderOnFireEffect). */
		public static float offset(Minecraft mc) {
			LowFire m = instance;
			if (m == null || !m.enabled()) {
				return 0f;
			}
			if (m.hideFireRes.value && mc.player != null && mc.player.hasStatusEffect(net.minecraft.entity.living.effect.StatusEffect.FIRE_RESISTANCE)) {
				return -1f;
			}
			return (float) m.lower.value;
		}
	}

	// ---------------------------------------------------------------- FOV

	public static final class Fov extends LegacyModule {
		static Fov instance;
		final Setting.Slider fov = add(new Setting.Slider("Field of View", 30, 110, 1, 70, "°"));
		final Setting.Slider movement = add(new Setting.Slider("Movement FOV (sprint/speed/bow)", 0, 100, 5, 100, "%"));
		private float before = -1;

		Fov() {
			super("fov", "FOV", "PvP", "Your field of view plus a slider for the movement FOV kick (sprint, speed, bow).", false, false, 0, 0);
			instance = this;
		}

		@Override
		protected void onToggle(boolean on) {
			Minecraft mc = Minecraft.getInstance();
			if (on) {
				before = mc.options.fov;
			} else if (before > 0) {
				mc.options.fov = before;
			}
		}

		@Override
		public void tick(Minecraft mc) {
			mc.options.fov = (float) fov.value;
		}

		/** ClientPlayerEntity.getFovModifier: the kick scaled down. */
		public static float modifier(float vanilla) {
			Fov m = instance;
			if (m == null || !m.enabled()) {
				return vanilla;
			}
			return 1f + (vanilla - 1f) * (float) (m.movement.value / 100.0);
		}
	}

	// ---------------------------------------------------------------- Toggle Sneak

	static final class ToggleSneak extends LegacyModule {
		final Setting.Toggle showText = add(new Setting.Toggle("Show On HUD", true));
		private boolean sneaking;
		private boolean keyWas;

		ToggleSneak() {
			super("toggle-sneak", "Toggle Sneak", "Utility", "Press sneak once to toggle it on/off instead of holding it.", true, false, 0.005f, 0.9f);
		}

		@Override
		public void tick(Minecraft mc) {
			int code = mc.options.sneakKey.getKeyCode();
			boolean down = mc.screen == null && code > 0 && org.lwjgl.input.Keyboard.isKeyDown(code);
			if (down && !keyWas) {
				sneaking = !sneaking;
			}
			keyWas = down;
			if (mc.player != null && mc.screen == null) {
				KeyBinding.set(code, sneaking);
			}
		}

		@Override
		protected void onToggle(boolean on) {
			if (!on) {
				sneaking = false;
				KeyBinding.set(Minecraft.getInstance().options.sneakKey.getKeyCode(), false);
			}
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			if (!showText.value || !sneaking && !preview) {
				return new int[] {0, 0};
			}
			int w = LegacyFeatures.line(mc, "[Sneaking (Toggled)]", x, y, LegacyFeatures.MUTED, false);
			return new int[] {w, 9};
		}
	}
}

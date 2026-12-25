package net.veloclient.legacy.feature;

import net.veloclient.legacy.ui.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.world.HitResult;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** The 1.8.9 modules - the PvP/HUD essentials players expect on 1.8, plus two performance helpers. */
final class LegacyFeatures {

	static final int TEXT = 0xFFFFFFFF;
	static final int MUTED = 0xFFB4B4C0;
	static final int PANEL = 0x90101014;

	private LegacyFeatures() {
	}

	// ---------------------------------------------------------------- drawing helpers

	static int line(Minecraft mc, String text, int x, int y, int color, boolean background) {
		int w = HudKit.statWidth(mc, text);
		if (background && HudKit.hasBackground()) {
			int pad = 6;
			HudKit.panel(x, y, w + pad * 2, 15);
			HudKit.stat(mc, text, x + pad, y + 4, color);
			return w + pad * 2;
		}
		HudKit.stat(mc, text, x, y, color);
		return w;
	}

	abstract static class TextModule extends LegacyModule {
		final Setting.Toggle background;

		TextModule(String id, String name, String description, float hx, float hy) {
			super(id, name, "HUD", description, true, false, hx, hy);
			background = add(new Setting.Toggle("Background", true));
		}

		abstract String text(Minecraft mc, boolean preview);

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			String t = text(mc, preview);
			if (t == null) {
				return new int[] {0, 0};
			}
			int w = line(mc, t, x, y, TEXT, background.value);
			return new int[] {w, background.value && HudKit.hasBackground() ? 15 : 9};
		}
	}

	// ---------------------------------------------------------------- PvP / utility

	static final class ToggleSprint extends LegacyModule {
		private final Setting.Toggle showText = add(new Setting.Toggle("Show On HUD", true));

		ToggleSprint() {
			super("toggle-sprint", "Toggle Sprint", "Utility", "Always sprint while you walk forward - no holding Ctrl.", true, true, 0.005f, 0.94f);
		}

		@Override
		public void tick(Minecraft mc) {
			if (mc.player != null && mc.screen == null) {
				KeyBinding.set(mc.options.sprintKey.getKeyCode(), true);
			}
		}

		@Override
		protected void onToggle(boolean on) {
			if (!on) {
				KeyBinding.set(Minecraft.getInstance().options.sprintKey.getKeyCode(), false);
			}
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			if (!showText.value) {
				return new int[] {0, 0};
			}
			int w = line(mc, "[Sprinting (Toggled)]", x, y, MUTED, false);
			return new int[] {w, 9};
		}
	}

	static final class Fullbright extends LegacyModule {
		private float before = -1;

		Fullbright() {
			super("full-bright", "Full Bright", "Visuals", "Everything as bright as daylight - caves, nights, every corner.", false, false, 0, 0);
			was("fullbright");
		}

		@Override
		protected void onToggle(boolean on) {
			Minecraft mc = Minecraft.getInstance();
			if (on) {
				if (mc.options.gamma <= 1f) {
					before = mc.options.gamma;
				}
				mc.options.gamma = 100f;
			} else {
				mc.options.gamma = before >= 0 ? before : 1f;
			}
		}

		@Override
		public void tick(Minecraft mc) {
			mc.options.gamma = 100f;
		}
	}

	static final class Zoom extends LegacyModule {
		final Setting.Slider factor = add(new Setting.Slider("Zoom Amount", 2, 10, 0.5, 4, "x"));
		final Setting.Toggle smooth = add(new Setting.Toggle("Smooth Camera", true));
		final Setting.Toggle scroll = add(new Setting.Toggle("Scroll To Zoom", true));
		final Setting.Key key = add(new Setting.Key("Zoom Key", org.lwjgl.input.Keyboard.KEY_C));
		static boolean zooming;
		static float extra = 1f;
		private boolean smoothBefore;

		Zoom() {
			super("zoom", "Zoom", "Utility", "Hold the zoom key (C) to narrow your view - scroll while zoomed to zoom further.", false, true, 0, 0);
		}

		/** Mouse wheel while zooming (GameMouseScrollMixin): true = the hotbar must not scroll. */
		public static boolean scrolled(int wheel) {
			for (LegacyModule m : Modules.all()) {
				if (m instanceof Zoom z && z.enabled && zooming && z.scroll.value) {
					extra = Math.max(0.5f, Math.min(4f, extra * (wheel > 0 ? 1.25f : 0.8f)));
					return true;
				}
			}
			return false;
		}

		@Override
		public void frame(Minecraft mc) {
			boolean down = mc.screen == null && key.down();
			if (!down) {
				extra = 1f;
			}
			if (down != zooming) {
				zooming = down;
				if (smooth.value) {
					if (down) {
						smoothBefore = mc.options.smoothCamera;
						mc.options.smoothCamera = true;
					} else {
						mc.options.smoothCamera = smoothBefore;
					}
				}
			}
		}

		@Override
		protected void onToggle(boolean on) {
			if (!on && zooming) {
				zooming = false;
				Minecraft.getInstance().options.smoothCamera = smoothBefore;
			}
		}

		/** Applied to the game's field of view (GameRendererFovMixin). */
		static float fov(float fov) {
			for (LegacyModule m : Modules.all()) {
				if (m instanceof Zoom z && z.enabled && zooming) {
					return (float) (fov / (z.factor.value * extra));
				}
			}
			return fov;
		}
	}

	// ---------------------------------------------------------------- HUD

	static final class FpsDisplay extends TextModule {
		FpsDisplay() {
			super("fps-counter", "FPS Counter", "Shows current frames per second.", 0.005f, 0.008f);
			was("fps");
			enabled = true;
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			return Minecraft.getCurrentFps() + " FPS";
		}
	}

	static final class CpsDisplay extends TextModule {
		private final ArrayDeque<Long> left = new ArrayDeque<>();
		private final ArrayDeque<Long> right = new ArrayDeque<>();
		private boolean wasLeft;
		private boolean wasRight;

		static CpsDisplay instance;

		static int leftCps() {
			return instance == null ? 0 : instance.left.size();
		}

		static int rightCps() {
			return instance == null ? 0 : instance.right.size();
		}

		CpsDisplay() {
			super("cps", "CPS", "Clicks per second (left | right).", 0.005f, 0.072f);
			instance = this;
			enabled = true;
		}

		@Override
		public void frame(Minecraft mc) {
			long now = System.currentTimeMillis();
			boolean l = org.lwjgl.input.Mouse.isButtonDown(0) && mc.screen == null;
			boolean r = org.lwjgl.input.Mouse.isButtonDown(1) && mc.screen == null;
			if (l && !wasLeft) {
				left.add(now);
			}
			if (r && !wasRight) {
				right.add(now);
			}
			wasLeft = l;
			wasRight = r;
			while (!left.isEmpty() && now - left.peekFirst() > 1000) {
				left.pollFirst();
			}
			while (!right.isEmpty() && now - right.peekFirst() > 1000) {
				right.pollFirst();
			}
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			return (preview && left.isEmpty() ? 9 : left.size()) + " | " + right.size() + " CPS";
		}
	}

	static final class Keystrokes extends LegacyModule {
		private final Setting.Choice style = add(new Setting.Choice("Style", "Keycaps", "Keycaps", "HUD Style"));
		private final Setting.Choice mouse = add(new Setting.Choice("Mouse", "Mouse", "Mouse", "Buttons", "Off"));

		/** Travel of W A S D LMB RMB space and the two mouse buttons. */
		private final float[] travel = new float[10];
		/** Where the wheel's surface should be after all scrolling so far, and where it is drawn. */
		private static float wheelTarget;
		private float wheel;

		static void noteWheel(int turn) {
			wheelTarget -= Math.signum(turn) * 6f;
		}

		private long lastFrame;
		private float frameMs;

		private float travel(int i, boolean down) {
			return travel[i] = HudKit.travel(travel[i], down, frameMs);
		}

		private final Setting.Toggle mouseCps = add(new Setting.Toggle("CPS On Mouse", true));

		@Override
		public void frame(Minecraft mc) {
			// the CPS module counts the clicks; counting an edge twice adds nothing, so this also works with it off
			if (mouseCps.value && CpsDisplay.instance != null) {
				CpsDisplay.instance.frame(mc);
			}
		}

		Keystrokes() {
			super("keystrokes", "Keystrokes", "HUD", "Shows W A S D, mouse buttons and space - pressed keys light up.", true, true, 0.005f, 0.205f);
		}

		private void key(Minecraft mc, int i, String label, int x, int y, int w, int h, boolean down) {
			boolean real = style.value.equals("Keycaps");
			float t = travel(i, down);
			if (real) {
				HudKit.keycap(x, y, w, h, t);
			} else {
				HudKit.cap(x, y, w, h, down);
			}
			if (label.isEmpty()) {
				if (real) {
					Gfx.round(x + w / 2f - 10, y + 3 * t + (h - 5) / 2f, 20, 1.5f, 0.75f, 0xFFE8E8EE);
				}
				return;
			}
			if (real) {
				HudKit.legend(mc, label, x + w / 2f, y + 3 * t + (h - 3) / 2f, TEXT);
				return;
			}
			int tw = HudKit.width(mc, label);
			float ty = real ? y + 1 + 3 * t + (h - 12) / 2f : y + (h - 7) / 2f;
			int color = down && !real ? 0xFF101014 : TEXT;
			HudKit.text(mc, label, x + (w - tw) / 2f, ty, color, (real || !down) && HudKit.shadow());
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			long now = System.nanoTime();
			frameMs = Math.min(100f, (now - lastFrame) / 1e6f);
			lastFrame = now;
			boolean real = style.value.equals("Keycaps");
			int s = 22;
			int g = 2;
			int kw = 3 * s + 2 * g;
			boolean buttons = mouse.value.equals("Buttons");
			int kh = 2 * s + g + (buttons ? g + s - 3 : 0) + g + 13;
			int width = kw, height = kh;
			int kx = x, ky = y;
			key(mc, 0, "W", kx + s + g, ky, s, s, mc.options.forwardKey.isPressed());
			key(mc, 1, "A", kx, ky + s + g, s, s, mc.options.leftKey.isPressed());
			key(mc, 2, "S", kx + s + g, ky + s + g, s, s, mc.options.backKey.isPressed());
			key(mc, 3, "D", kx + 2 * (s + g), ky + s + g, s, s, mc.options.rightKey.isPressed());
			int row = ky + 2 * (s + g);
			if (buttons) {
				int half = (kw - g) / 2;
				key(mc, 4, "LMB", kx, row, half, s - 3, mc.options.attackKey.isPressed());
				key(mc, 5, "RMB", kx + half + g, row, kw - half - g, s - 3, mc.options.useKey.isPressed());
				row += s - 3 + g;
			}
			key(mc, 6, "", kx, row, kw, 13, mc.options.jumpKey.isPressed());
			if (mouse.value.equals("Mouse")) {
				int mx = x + width + 6, my = y + (height - 52) / 2;
				HudKit.mouse(mx, my, travel(7, mc.options.attackKey.isPressed()), travel(8, mc.options.useKey.isPressed()), travel(9, org.lwjgl.input.Mouse.isButtonDown(2)),
						wheel += (wheelTarget - wheel) * Math.min(1f, frameMs / 60f));
				if (mouseCps.value) {
					// each button carries its own number and takes it down with it
					String l = String.valueOf(CpsDisplay.leftCps()), r = String.valueOf(CpsDisplay.rightCps());
					HudKit.legend(mc, l, mx + 9, my + 18 + 2 * travel[7], TEXT);
					HudKit.legend(mc, r, mx + 25, my + 18 + 2 * travel[8], TEXT);
				}
				width += 6 + 34;
			}
			return new int[] {width, height};
		}
	}

	static final class Coordinates extends TextModule {
		private final Setting.Toggle facing = add(new Setting.Toggle("Show Direction", true));

		Coordinates() {
			super("coordinates", "Coordinates", "Where you are (X Y Z) and which way you face.", 0.005f, 0.80f);
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			if (mc.player == null) {
				return preview ? "XYZ 120 64 -340  N" : null;
			}
			String t = "XYZ " + (int) Math.floor(mc.player.x) + " " + (int) Math.floor(mc.player.y) + " " + (int) Math.floor(mc.player.z);
			if (facing.value) {
				float yaw = ((mc.player.yaw % 360) + 360) % 360;
				String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
				t += "  " + names[Math.round(yaw / 45f) % 8];
			}
			return t;
		}
	}

	static final class PingDisplay extends TextModule {
		PingDisplay() {
			super("ping-display", "Ping Display", "Shows your connection latency to the server.", 0.005f, 0.136f);
			was("ping");
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			if (mc.player == null || mc.getNetworkHandler() == null) {
				return preview ? "42 ms" : null;
			}
			PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(mc.player.getUuid());
			return info == null ? null : info.getPing() + " ms";
		}
	}

	static final class Clock extends TextModule {
		private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm");

		Clock() {
			super("clock", "Clock", "Displays the current real-world time.", 0.94f, 0.94f);
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			return LocalTime.now().format(FORMAT);
		}
	}

	static final class ReachDisplay extends TextModule {
		private double last = -1;
		private long at;
		private boolean wasDown;

		ReachDisplay() {
			super("reach-display", "Reach Display", "How far away your last hit landed (blocks).", 0.005f, 0.555f);
			category = "PvP";
		}

		@Override
		public void frame(Minecraft mc) {
			boolean down = org.lwjgl.input.Mouse.isButtonDown(0) && mc.screen == null;
			if (down && !wasDown && mc.player != null && mc.crosshairTarget != null && mc.crosshairTarget.type == HitResult.Type.ENTITY
					&& mc.crosshairTarget.facePos != null) {
				last = mc.player.getEyePosition(1f).distanceTo(mc.crosshairTarget.facePos);
				at = System.currentTimeMillis();
			}
			wasDown = down;
		}

		@Override
		String text(Minecraft mc, boolean preview) {
			if (last < 0 || System.currentTimeMillis() - at > 4000) {
				return preview ? "2.87 blocks" : null;
			}
			return String.format(java.util.Locale.ROOT, "%.2f blocks", last);
		}
	}

	static final class ArmorStatus extends LegacyModule {
		private final Setting.Toggle showDurability = add(new Setting.Toggle("Show Durability", true));

		ArmorStatus() {
			super("armor-durability", "Armor & Durability", "HUD", "Shows each equipped armor piece's durability, and your held item.", true, true, 0.925f, 0.02f);
			was("armor-status");
			plated = true;
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			if (mc.player == null) {
				return new int[] {60, 68};
			}
			List<ItemStack> items = new ArrayList<>();
			for (int i = 3; i >= 0; i--) {
				ItemStack s = mc.player.inventory.armor[i];
				if (s != null) {
					items.add(s);
				}
			}
			ItemStack held = mc.player.inventory.getSelectedItem();
			if (held != null) {
				items.add(held);
			}
			int w = 18;
			GlStateManager.pushMatrix();
			Lighting.turnOnGui();
			for (int i = 0; i < items.size(); i++) {
				ItemStack s = items.get(i);
				int iy = y + i * 17;
				mc.getItemRenderer().renderGuiItem(s, x, iy);
				mc.getItemRenderer().renderGuiItemDecorations(mc.textRenderer, s, x, iy, null);
			}
			Lighting.turnOff();
			GlStateManager.popMatrix();
			for (int i = 0; i < items.size(); i++) {
				ItemStack s = items.get(i);
				if (showDurability.value && s.isDamageable() && s.getMaxDamage() > 0) {
					int left = s.getMaxDamage() - s.getDamage();
					float f = left / (float) s.getMaxDamage();
					int color = f > 0.5f ? 0xFF6FE39A : f > 0.2f ? 0xFFFFD56A : 0xFFFF6A6A;
					String t = String.valueOf(left);
					w = Math.max(w, 20 + HudKit.text(mc, t, x + 19, y + i * 17 + 5, color));
				}
			}
			return new int[] {w, Math.max(17, items.size() * 17)};
		}
	}

	static final class PotionStatus extends LegacyModule {
		PotionStatus() {
			super("potion-timers", "Potion Effect Timers", "HUD", "Shows active potion effects with icon and remaining duration.", true, true, 0.005f, 0.625f);
			was("potion-status");
			plated = true;
		}

		private final Setting.Toggle icons = add(new Setting.Toggle("Show Icons", true));
		private static final net.minecraft.resource.Identifier INVENTORY = new net.minecraft.resource.Identifier("textures/gui/container/inventory.png");

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			List<String> lines = new ArrayList<>();
			List<Integer> iconIdx = new ArrayList<>();
			if (mc.player != null) {
				Collection<StatusEffectInstance> effects = mc.player.getStatusEffects();
				for (StatusEffectInstance e : effects) {
					StatusEffect type = StatusEffect.BY_ID[e.getId()];
					if (type == null) {
						continue;
					}
					String name = net.minecraft.client.resource.language.I18n.translate(type.getTranslationKey());
					if (e.getAmplifier() > 0) {
						name += " " + (e.getAmplifier() + 1);
					}
					lines.add(name + "  \u00a77" + StatusEffect.getDurationString(e));
					iconIdx.add(type.hasIcon() ? type.getIconIndex() : -1);
				}
			}
			if (lines.isEmpty() && preview) {
				lines.add("Speed 2  \u00a771:30");
				iconIdx.add(0);
				lines.add("Strength  \u00a770:45");
				iconIdx.add(4);
			}
			int rowH = icons.value ? 20 : 11;
			int tx = icons.value ? 21 : 0;
			int w = 0;
			for (int i = 0; i < lines.size(); i++) {
				int ry = y + i * rowH;
				if (icons.value && iconIdx.get(i) >= 0) {
					int idx = iconIdx.get(i);
					GlStateManager.enableBlend();
					GlStateManager.color4f(1f, 1f, 1f, 1f);
					mc.getTextureManager().bind(INVENTORY);
					GuiElement.drawTexture(x, ry, (idx % 8) * 18, 198 + (idx / 8) * 18, 18, 18, 256f, 256f);
				}
				w = Math.max(w, tx + line(mc, lines.get(i), x + tx, ry + (icons.value ? 5 : 0), TEXT, false));
			}
			return lines.isEmpty() ? new int[] {0, 0} : new int[] {Math.max(w, 10), Math.max(9, lines.size() * rowH)};
		}
	}

	// ---------------------------------------------------------------- performance

	static final class DynamicFps extends LegacyModule {
		private final Setting.Slider unfocused = add(new Setting.Slider("FPS When Tabbed Out", 5, 60, 5, 15, " fps"));
		private int before = -1;

		DynamicFps() {
			super("dynamic-fps", "Dynamic FPS", "Performance", "Caps the frame rate while the game is in the background - cooler PC, more FPS for other apps.", false, true, 0, 0);
		}

		@Override
		public void tick(Minecraft mc) {
			boolean background = !mc.focused;
			if (background && before < 0) {
				before = mc.options.fpsLimit;
				mc.options.fpsLimit = (int) unfocused.value;
			} else if (!background && before >= 0) {
				// only undo our own cap: a limit changed meanwhile (options screen, another mod) is kept
				if (mc.options.fpsLimit == (int) unfocused.value) {
					mc.options.fpsLimit = before;
				}
				before = -1;
			}
		}

		@Override
		protected void onToggle(boolean on) {
			if (!on && before >= 0) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.options.fpsLimit == (int) unfocused.value) {
					mc.options.fpsLimit = before;
				}
				before = -1;
			}
		}
	}

	static final class FpsBoost extends LegacyModule {
		FpsBoost() {
			super("performance-boost", "Performance Boost", "Performance",
					"Turns on the video settings that cost the most FPS in PvP: fast graphics, no clouds, no entity shadows, VBOs on, smooth lighting low.",
					false, false, 0, 0);
			was("fps-boost");
		}

		@Override
		protected void onToggle(boolean on) {
			Minecraft mc = Minecraft.getInstance();
			if (on) {
				mc.options.fancyGraphics = false;
				mc.options.cloudRenderMode = 0;
				mc.options.entityShadows = false;
				mc.options.useVbo = true;
				mc.options.ambientOcclusion = 1;
				mc.options.save();
				if (mc.worldRenderer != null) {
					mc.worldRenderer.reload();
				}
			}
		}
	}
}

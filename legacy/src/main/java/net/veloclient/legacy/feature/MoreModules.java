package net.veloclient.legacy.feature;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import org.lwjgl.opengl.GL11;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HUD, Utility, Visuals, Performance and Advanced modules of the modern versions ported to 1.8.9: Held Item, Server
 * Display, Module List, Custom Text, Speed, Memory & GC Monitor, Scoreboard, Chat, Copy Coordinates, Block Outline,
 * Time Weather & Fog, No Break Particles, Particle Limiter and Hitbox Visualizer.
 */
public final class MoreModules {

	private MoreModules() {
	}

	// ---------------------------------------------------------------- HUD

	static final class HeldItem extends LegacyModule {
		final Setting.Toggle total = add(new Setting.Toggle("Count Whole Inventory", true));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));

		HeldItem() {
			super("held-item", "Held Item", "HUD", "Shows the icon and count of the item in your hand.", true, false, 0.25f, 0.905f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			ItemStack held = mc.player == null ? null : mc.player.inventory.getSelectedItem();
			if (held == null) {
				if (!preview) {
					return new int[] {0, 0};
				}
				held = new ItemStack(net.minecraft.item.Items.GOLDEN_APPLE, 12);
			}
			int n = held.size;
			if (total.value && mc.player != null && mc.player.inventory.getSelectedItem() != null) {
				ItemStack h = held;
				n = PvpModules.count(mc, s -> s.getItem() == h.getItem() && s.getMetadata() == h.getMetadata());
			}
			return PvpModules.iconCount(mc, held, n, false, x, y, background.value);
		}
	}

	static final class ServerDisplay extends LegacyModule {
		final Setting.Toggle background = add(new Setting.Toggle("Background", true));

		ServerDisplay() {
			super("server-display", "Server Display", "HUD", "Shows the server's IP on the HUD - great for videos and screenshots.", true, false, 0.25f, 0.06f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			String t;
			if (mc.getCurrentServerEntry() != null && mc.getCurrentServerEntry().ip != null) {
				t = mc.getCurrentServerEntry().ip;
			} else if (mc.isIntegratedServerRunning()) {
				t = "Singleplayer";
			} else {
				t = preview ? "play.example.net" : null;
			}
			if (t == null) {
				return new int[] {0, 0};
			}
			int w = LegacyFeatures.line(mc, t, x, y, LegacyFeatures.TEXT, background.value);
			return new int[] {w, PvpModules.lineHeight(background.value)};
		}
	}

	static final class ModuleList extends LegacyModule {
		final Setting.Choice sort = add(new Setting.Choice("Sort", "Length", "Length", "A-Z"));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", false));
		final Setting.Toggle accentBar = add(new Setting.Toggle("Accent Bar", true));

		ModuleList() {
			super("module-list", "Module List", "HUD", "Lists the modules you have turned on, right on the HUD.", true, false, 0.80f, 0.25f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			List<String> names = new ArrayList<>();
			for (LegacyModule m : Modules.all()) {
				if (m.enabled() && m != this && !m.id.equals("hud-style")) {
					names.add(m.name);
				}
			}
			if (sort.is("A-Z")) {
				names.sort(String.CASE_INSENSITIVE_ORDER);
			} else {
				names.sort((a, b) -> HudKit.width(mc, b) - HudKit.width(mc, a));
			}
			int maxW = 0;
			for (String n : names) {
				maxW = Math.max(maxW, HudKit.width(mc, n));
			}
			int rowH = background.value && HudKit.hasBackground() ? 12 : 10;
			int w = maxW + (background.value ? 8 : 0) + (accentBar.value ? 3 : 0);
			for (int i = 0; i < names.size(); i++) {
				String n = names.get(i);
				int tw = HudKit.width(mc, n);
				int ry = y + i * rowH;
				// right aligned to the element's right edge
				int rx = x + w - tw - (background.value ? 4 : 0) - (accentBar.value ? 3 : 0);
				if (background.value) {
					net.veloclient.legacy.ui.Gfx.rect(rx - 4, ry, tw + 8, rowH, HudKit.velo() ? 0xD80E0F14 : 0x90101014);
				}
				if (accentBar.value) {
					net.veloclient.legacy.ui.Gfx.rect(x + w - 2, ry, 2, rowH, HudKit.accent());
				}
				HudKit.text(mc, n, rx, ry + (rowH - 7) / 2f, LegacyFeatures.TEXT);
			}
			return new int[] {Math.max(w, 20), Math.max(9, names.size() * rowH)};
		}
	}

	static final class CustomText extends LegacyModule {
		final Setting.Text format = add(new Setting.Text("Text", "{fps} FPS  {ping} ms", 120));
		final Setting.Color color = add(new Setting.Color("Color", 0xFFFFFFFF));
		final Setting.Toggle background = add(new Setting.Toggle("Background", true));

		CustomText() {
			super("custom-text", "Custom Text", "HUD", "Your own text on the HUD with live placeholders: {fps} {ping} {cps} {x} {y} {z} {server} {time} {combo} {name}.",
					true, false, 0.25f, 0.11f);
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			String t = format.value;
			if (t.isBlank()) {
				t = preview ? "Your text" : "";
			}
			if (t.isEmpty()) {
				return new int[] {0, 0};
			}
			t = t.replace('&', '§');
			t = t.replace("{fps}", String.valueOf(Minecraft.getCurrentFps()));
			String ping = "0";
			if (mc.player != null && mc.getNetworkHandler() != null) {
				PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(mc.player.getUuid());
				ping = info == null ? "0" : String.valueOf(info.getPing());
			}
			t = t.replace("{ping}", ping);
			t = t.replace("{cps}", String.valueOf(LegacyFeatures.CpsDisplay.leftCps()));
			if (mc.player != null) {
				t = t.replace("{x}", String.valueOf((int) Math.floor(mc.player.x))).replace("{y}", String.valueOf((int) Math.floor(mc.player.y)))
						.replace("{z}", String.valueOf((int) Math.floor(mc.player.z))).replace("{name}", mc.player.getName());
			}
			String server = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().ip : "Singleplayer";
			t = t.replace("{server}", server == null ? "" : server);
			t = t.replace("{time}", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
			t = t.replace("{combo}", String.valueOf(Combat.combo));
			int w = LegacyFeatures.line(mc, t, x, y, color.value | 0xFF000000, background.value);
			return new int[] {w, PvpModules.lineHeight(background.value)};
		}
	}

	static final class Speed extends LegacyModule {
		final Setting.Toggle horizontal = add(new Setting.Toggle("Horizontal Only", true));
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));
		private double lastX = Double.NaN;
		private double lastY;
		private double lastZ;
		private double speed;

		Speed() {
			super("speed-hud", "Speed", "Utility", "Shows how fast you're moving in blocks per second.", true, false, 0.005f, 0.86f);
		}

		@Override
		public void tick(Minecraft mc) {
			if (mc.player == null) {
				lastX = Double.NaN;
				return;
			}
			if (!Double.isNaN(lastX)) {
				double dx = mc.player.x - lastX;
				double dy = horizontal.value ? 0 : mc.player.y - lastY;
				double dz = mc.player.z - lastZ;
				double now = Math.sqrt(dx * dx + dy * dy + dz * dz) * 20.0;
				speed += (now - speed) * 0.5;
			}
			lastX = mc.player.x;
			lastY = mc.player.y;
			lastZ = mc.player.z;
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			double v = preview && speed < 0.01 ? 5.61 : speed;
			int w = PvpModules.value(mc, String.format(Locale.ROOT, "%.2f", v), "m/s", x, y, background.value, LegacyFeatures.TEXT);
			return new int[] {w, PvpModules.lineHeight(background.value)};
		}
	}

	static final class MemoryMonitor extends LegacyModule {
		final Setting.Toggle background = add(new Setting.Toggle("Show Background", true));
		private long lastUsed;
		private long lastAt;
		private double rate;

		MemoryMonitor() {
			super("memory-monitor", "Memory & GC Monitor", "Performance", "Shows Java heap usage and how fast the game allocates memory.", true, false, 0.25f, 0.008f);
		}

		@Override
		public void tick(Minecraft mc) {
			Runtime rt = Runtime.getRuntime();
			long used = rt.totalMemory() - rt.freeMemory();
			long now = System.nanoTime();
			if (lastAt != 0 && used >= lastUsed) {
				double mbPerS = (used - lastUsed) / 1048576.0 / ((now - lastAt) / 1e9);
				rate += (mbPerS - rate) * 0.2;
			}
			lastUsed = used;
			lastAt = now;
		}

		@Override
		public int[] render(Minecraft mc, int x, int y, boolean preview) {
			Runtime rt = Runtime.getRuntime();
			long used = rt.totalMemory() - rt.freeMemory();
			long max = rt.maxMemory();
			String t = String.format(Locale.ROOT, "%d%% §7%d / %d MB  %.0f MB/s", used * 100 / max, used >> 20, max >> 20, rate);
			int w = LegacyFeatures.line(mc, t, x, y, LegacyFeatures.TEXT, background.value);
			return new int[] {w, PvpModules.lineHeight(background.value)};
		}
	}

	// ---------------------------------------------------------------- Scoreboard

	public static final class Scoreboard extends LegacyModule {
		static Scoreboard instance;
		final Setting.Toggle hide = add(new Setting.Toggle("Hide Scoreboard", false));
		final Setting.Toggle numbers = add(new Setting.Toggle("Hide Red Numbers", true));
		final Setting.Slider size = add(new Setting.Slider("Scale", 0.5, 1.5, 0.05, 1, "x"));
		final Setting.Slider offsetY = add(new Setting.Slider("Move Up / Down", -100, 100, 1, 0, ""));

		Scoreboard() {
			super("scoreboard-hud", "Scoreboard", "HUD", "Scales, moves or hides the server's scoreboard sidebar, and hides its red numbers.", false, false, 0, 0);
			instance = this;
		}

		public static boolean hidden() {
			return instance != null && instance.enabled() && instance.hide.value;
		}

		public static boolean hideNumbers() {
			return instance != null && instance.enabled() && instance.numbers.value;
		}

		/** Pushes the scale around the sidebar's right-middle anchor; false = nothing pushed. */
		public static boolean push(int screenW, int screenH) {
			Scoreboard m = instance;
			if (m == null || !m.enabled()) {
				return false;
			}
			float s = (float) m.size.value;
			GlStateManager.pushMatrix();
			GlStateManager.translatef(screenW, screenH / 2f + (float) m.offsetY.value, 0f);
			GlStateManager.scalef(s, s, 1f);
			GlStateManager.translatef(-screenW, -screenH / 2f, 0f);
			return true;
		}
	}

	// ---------------------------------------------------------------- Chat

	public static final class Chat extends LegacyModule {
		static Chat instance;
		final Setting.Toggle stack = add(new Setting.Toggle("Stack Repeated Messages (5x)", true));
		final Setting.Choice timestamps = add(new Setting.Choice("Timestamps", "Off", "Off", "HH:mm", "HH:mm:ss"));
		final Setting.Toggle mentions = add(new Setting.Toggle("Highlight My Name", true));
		final Setting.Text hidden = add(new Setting.Text("Hide Messages With", "", 200));
		private String lastText;
		private int lastCount;
		private int nextId = 0x7E000000;
		private int lastId;

		Chat() {
			super("chat-tweaks", "Chat", "Utility", "Stacks repeated messages as (5x), timestamps, highlights your name and hides spam words.", false, false, 0, 0);
			instance = this;
		}

		/** ChatGui.addMessage(Text): returns the id to add it with (0 = vanilla), or -1 to drop it; may change the text. */
		public static Object[] process(Text message) {
			Chat m = instance;
			if (m == null || !m.enabled()) {
				return null;
			}
			String plain = message.getString().replaceAll("§.", "");
			if (!m.hidden.value.isBlank()) {
				String lower = plain.toLowerCase(Locale.ROOT);
				for (String word : m.hidden.value.split(",")) {
					if (!word.isBlank() && lower.contains(word.trim().toLowerCase(Locale.ROOT))) {
						return new Object[] {message, -1};
					}
				}
			}
			Text out = message;
			Minecraft mc = Minecraft.getInstance();
			if (m.mentions.value && mc.player != null) {
				String name = mc.player.getName();
				String formatted = message.getFormattedString();
				int at = plain.indexOf(name);
				boolean clickable = false;
				for (Text part : message) {
					clickable |= part.getStyle().getClickEvent() != null || part.getStyle().getHoverEvent() != null;
				}
				// clickable messages (party invites...) keep their text so the click still works
				if (at >= 0 && !clickable && !plain.startsWith("<" + name + ">")) {
					out = new LiteralText(formatted.replace(name, "§e§l" + name + "§r"));
				}
			}
			int id;
			if (m.stack.value && plain.equals(m.lastText) && !plain.isBlank()) {
				m.lastCount++;
				id = m.lastId;
				out = out.copy().append(new LiteralText(" §7(" + m.lastCount + "x)"));
			} else {
				m.lastText = plain;
				m.lastCount = 1;
				m.nextId = m.nextId >= 0x7EFFFFFF ? 0x7E000000 : m.nextId + 1;
				m.lastId = m.nextId;
				id = m.stack.value ? m.lastId : 0;
			}
			if (!m.timestamps.is("Off")) {
				String time = LocalTime.now().format(DateTimeFormatter.ofPattern(m.timestamps.value));
				out = new LiteralText("§8[" + time + "] §r").append(out);
			}
			return new Object[] {out, id};
		}
	}

	// ---------------------------------------------------------------- Copy Coordinates

	static final class CopyCoordinates extends LegacyModule {
		final Setting.Key key = add(new Setting.Key("Copy Key", org.lwjgl.input.Keyboard.KEY_NONE));
		final Setting.Choice format = add(new Setting.Choice("Format", "X Y Z", "X Y Z", "X, Y, Z", "/tp"));
		private boolean was;

		CopyCoordinates() {
			super("copy-coordinates", "Copy Coordinates", "Utility", "Copies your current X/Y/Z to the clipboard with one keypress (set the key here).",
					false, false, 0, 0);
		}

		@Override
		public void tick(Minecraft mc) {
			boolean down = mc.screen == null && key.down();
			if (down && !was && mc.player != null) {
				int x = (int) Math.floor(mc.player.x);
				int y = (int) Math.floor(mc.player.y);
				int z = (int) Math.floor(mc.player.z);
				String t = format.is("X, Y, Z") ? x + ", " + y + ", " + z : format.is("/tp") ? "/tp " + x + " " + y + " " + z : x + " " + y + " " + z;
				net.minecraft.client.gui.screen.Screen.setClipboard(t);
				mc.gui.getChat().addMessage(new LiteralText("§7[Velo] Copied §f" + t));
			}
			was = down;
		}
	}

	// ---------------------------------------------------------------- Visuals

	public static final class BlockOutline extends LegacyModule {
		static BlockOutline instance;
		final Setting.Color color = add(new Setting.Color("Outline Color", 0xFFFFFFFF));
		final Setting.Slider opacity = add(new Setting.Slider("Outline Opacity", 10, 100, 5, 80, "%"));
		final Setting.Slider width = add(new Setting.Slider("Line Width", 0.5, 5, 0.5, 2.5, "px"));
		final Setting.Toggle fill = add(new Setting.Toggle("Fill Faces", false));
		final Setting.Slider fillOpacity = add(new Setting.Slider("Fill Opacity", 5, 60, 5, 15, "%"));

		BlockOutline() {
			super("block-outline", "Block Outline", "Visuals", "Replaces the selected-block outline with your own colour, thickness and an optional fill.",
					false, false, 0, 0);
			instance = this;
			fillOpacity.visible = () -> fill.value;
		}

		public static boolean active() {
			return instance != null && instance.enabled();
		}

		/** Draws the outline of {@code box} (already relative to the camera). */
		public static void draw(Box box) {
			BlockOutline m = instance;
			int c = m.color.value;
			float r = ((c >> 16) & 0xFF) / 255f;
			float g = ((c >> 8) & 0xFF) / 255f;
			float b = (c & 0xFF) / 255f;
			GlStateManager.enableBlend();
			GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
			GlStateManager.disableTexture();
			GlStateManager.depthMask(false);
			if (m.fill.value) {
				GlStateManager.color4f(r, g, b, (float) m.fillOpacity.value / 100f);
				GlStateManager.disableCull();
				fillBox(box);
				GlStateManager.enableCull();
			}
			GL11.glLineWidth((float) m.width.value);
			GlStateManager.color4f(r, g, b, (float) m.opacity.value / 100f);
			WorldRenderer.renderOutlineShape(box);
			GL11.glLineWidth(2f);
			GlStateManager.depthMask(true);
			GlStateManager.enableTexture();
			GlStateManager.disableBlend();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}

		private static void fillBox(Box b) {
			Tesselator t = Tesselator.getInstance();
			BufferBuilder buf = t.getBuffer();
			buf.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION);
			double[][] f = {
					{b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ, b.minX, b.minY, b.maxZ},
					{b.minX, b.maxY, b.minZ, b.minX, b.maxY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.maxX, b.maxY, b.minZ},
					{b.minX, b.minY, b.minZ, b.minX, b.maxY, b.minZ, b.maxX, b.maxY, b.minZ, b.maxX, b.minY, b.minZ},
					{b.minX, b.minY, b.maxZ, b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ},
					{b.minX, b.minY, b.minZ, b.minX, b.minY, b.maxZ, b.minX, b.maxY, b.maxZ, b.minX, b.maxY, b.minZ},
					{b.maxX, b.minY, b.minZ, b.maxX, b.maxY, b.minZ, b.maxX, b.maxY, b.maxZ, b.maxX, b.minY, b.maxZ}};
			for (double[] q : f) {
				for (int i = 0; i < 12; i += 3) {
					buf.vertex(q[i], q[i + 1], q[i + 2]).nextVertex();
				}
			}
			t.end();
		}
	}

	public static final class TimeWeather extends LegacyModule {
		static TimeWeather instance;
		final Setting.Choice time = add(new Setting.Choice("Time", "Day", "Server", "Day", "Noon", "Sunset", "Night", "Midnight"));
		final Setting.Choice weather = add(new Setting.Choice("Weather", "Clear", "Server", "Clear"));

		TimeWeather() {
			super("time-weather-fog", "Time, Weather & Fog", "Visuals", "Locks the time of day and the weather you see to a fixed state - only on your screen.",
					false, false, 0, 0);
			instance = this;
		}

		/** The time of day to show, or -1 for the server's. */
		public static long time() {
			TimeWeather m = instance;
			if (m == null || !m.enabled()) {
				return -1;
			}
			return switch (m.time.value) {
				case "Day" -> 1000;
				case "Noon" -> 6000;
				case "Sunset" -> 12500;
				case "Night" -> 14000;
				case "Midnight" -> 18000;
				default -> -1;
			};
		}

		public static boolean clear() {
			return instance != null && instance.enabled() && instance.weather.is("Clear");
		}
	}

	public static final class NoBreakParticles extends LegacyModule {
		static NoBreakParticles instance;
		final Setting.Toggle breaking = add(new Setting.Toggle("When A Block Breaks", true));
		final Setting.Toggle mining = add(new Setting.Toggle("While Mining", true));

		NoBreakParticles() {
			super("no-break-particles", "No Break Particles", "Visuals", "Removes the particles when a block breaks and while you mine it - cleaner fights.",
					false, false, 0, 0);
			instance = this;
		}

		public static boolean noBreak() {
			return instance != null && instance.enabled() && instance.breaking.value;
		}

		public static boolean noMining() {
			return instance != null && instance.enabled() && instance.mining.value;
		}
	}

	static final class ParticleLimiter extends LegacyModule {
		final Setting.Choice level = add(new Setting.Choice("Particles", "Decreased", "Decreased", "Minimal"));
		private int before = -1;

		ParticleLimiter() {
			super("particle-limiter", "Particle Limiter", "Performance", "Caps how many particles the game draws to cut lag from particle-heavy fights.",
					false, false, 0, 0);
		}

		@Override
		public void tick(Minecraft mc) {
			if (before < 0) {
				before = mc.options.particles;
			}
			mc.options.particles = level.is("Minimal") ? 2 : 1;
		}

		@Override
		protected void onToggle(boolean on) {
			if (!on && before >= 0) {
				Minecraft.getInstance().options.particles = before;
				before = -1;
			}
		}
	}

	// ---------------------------------------------------------------- Advanced

	public static final class HitboxVisualizer extends LegacyModule {
		static HitboxVisualizer instance;
		final Setting.Color color = add(new Setting.Color("Box Color", 0xFFFFFFFF));
		final Setting.Toggle players = add(new Setting.Toggle("Show Players", true));
		final Setting.Toggle mobs = add(new Setting.Toggle("Show Mobs", true));
		final Setting.Toggle items = add(new Setting.Toggle("Show Items & Others", false));
		final Setting.Toggle eyes = add(new Setting.Toggle("Eye Height Line", true));
		final Setting.Toggle look = add(new Setting.Toggle("Look Direction", true));
		final Setting.Slider width = add(new Setting.Slider("Line Width", 0.5, 4, 0.5, 1.5, "px"));
		private boolean before;

		HitboxVisualizer() {
			super("hitbox-visualizer", "Hitbox Visualizer", "Advanced", "Shows entity hitboxes (F3+B) in your own colour, for players, mobs or everything.",
					false, false, 0, 0);
			instance = this;
		}

		@Override
		protected void onToggle(boolean on) {
			var d = Minecraft.getInstance().getEntityRenderDispatcher();
			if (d == null) {
				return;
			}
			if (on) {
				before = d.shouldRenderHitboxes();
				d.setRenderHitboxes(true);
			} else {
				d.setRenderHitboxes(before);
			}
		}

		@Override
		public void tick(Minecraft mc) {
			mc.getEntityRenderDispatcher().setRenderHitboxes(true);
		}

		public static boolean active() {
			return instance != null && instance.enabled();
		}

		/** Our box for {@code entity}; false = draw nothing for it. */
		public static boolean draw(net.minecraft.entity.Entity entity, double dx, double dy, double dz, float tickDelta) {
			HitboxVisualizer m = instance;
			boolean isPlayer = entity instanceof net.minecraft.entity.living.player.PlayerEntity;
			boolean isMob = !isPlayer && entity instanceof net.minecraft.entity.living.LivingEntity;
			if (isPlayer ? !m.players.value : isMob ? !m.mobs.value : !m.items.value) {
				return false;
			}
			GlStateManager.depthMask(false);
			GlStateManager.disableTexture();
			GlStateManager.disableLighting();
			GlStateManager.disableCull();
			GlStateManager.enableBlend();
			GL11.glLineWidth((float) m.width.value);
			int c = m.color.value;
			Box box = entity.getShape();
			Box rel = new Box(box.minX - entity.x + dx, box.minY - entity.y + dy, box.minZ - entity.z + dz, box.maxX - entity.x + dx,
					box.maxY - entity.y + dy, box.maxZ - entity.z + dz);
			WorldRenderer.renderOutlineShape(rel, (c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, 255);
			if (entity instanceof net.minecraft.entity.living.LivingEntity) {
				float f = entity.width / 2f;
				if (m.eyes.value) {
					WorldRenderer.renderOutlineShape(new Box(dx - f, dy + entity.getEyeHeight() - 0.01, dz - f, dx + f, dy + entity.getEyeHeight() + 0.01, dz + f),
							255, 0, 0, 255);
				}
				if (m.look.value) {
					net.minecraft.util.math.Vec3d v = entity.getRotationVector(tickDelta);
					Tesselator t = Tesselator.getInstance();
					BufferBuilder b = t.getBuffer();
					b.begin(3, DefaultVertexFormat.POSITION_COLOR);
					b.vertex(dx, dy + entity.getEyeHeight(), dz).color(0, 0, 255, 255).nextVertex();
					b.vertex(dx + v.x * 2.0, dy + entity.getEyeHeight() + v.y * 2.0, dz + v.z * 2.0).color(0, 0, 255, 255).nextVertex();
					t.end();
				}
			}
			GL11.glLineWidth(1f);
			GlStateManager.enableTexture();
			GlStateManager.enableLighting();
			GlStateManager.enableCull();
			GlStateManager.disableBlend();
			GlStateManager.depthMask(true);
			return true;
		}
	}
}

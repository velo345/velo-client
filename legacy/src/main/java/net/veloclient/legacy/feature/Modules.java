package net.veloclient.legacy.feature;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.VeloPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** All 1.8.9 modules: registry, ticking, the HUD pass and the config file (.velo-client/legacy-modules.json). */
public final class Modules {

	private static final List<LegacyModule> ALL = new ArrayList<>();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static long saveAt;
	private static boolean loaded;

	private Modules() {
	}

	public static List<LegacyModule> all() {
		return ALL;
	}

	public static void register() {
		// HUD
		ALL.add(new HudKit.HudStyle());
		ALL.add(new LegacyFeatures.FpsDisplay());
		ALL.add(new LegacyFeatures.CpsDisplay());
		ALL.add(new LegacyFeatures.Keystrokes());
		ALL.add(new LegacyFeatures.PingDisplay());
		ALL.add(new LegacyFeatures.Coordinates());
		ALL.add(new LegacyFeatures.ArmorStatus());
		ALL.add(new LegacyFeatures.PotionStatus());
		ALL.add(new MoreModules.HeldItem());
		ALL.add(new LegacyFeatures.Clock());
		ALL.add(new MoreModules.ServerDisplay());
		ALL.add(new MoreModules.ModuleList());
		ALL.add(new net.veloclient.legacy.map.MinimapModule());
		ALL.add(new MoreModules.CustomText());
		ALL.add(new MoreModules.Scoreboard());
		// PvP
		ALL.add(new PvpModules.CustomCrosshair());
		ALL.add(new PvpModules.ComboCounter());
		ALL.add(new PvpModules.TargetHud());
		ALL.add(new LegacyFeatures.ReachDisplay());
		ALL.add(new OpponentArmor());
		ALL.add(new PvpModules.PotCounter());
		ALL.add(new PvpModules.ArrowCounter());
		ALL.add(new PvpModules.Direction());
		ALL.add(new PvpFeatures.HitColor());
		ALL.add(new PvpModules.HitSounds());
		ALL.add(new PvpFeatures.OldAnimations());
		ALL.add(new PvpModules.LowHealthWarning());
		ALL.add(new PvpModules.LowFire());
		ALL.add(new PvpModules.Fov());
		ALL.add(new PvpModules.AutoGg());
		// Visuals
		ALL.add(new LegacyFeatures.Fullbright());
		ALL.add(new MoreModules.BlockOutline());
		ALL.add(new MoreModules.TimeWeather());
		ALL.add(new MoreModules.NoBreakParticles());
		ALL.add(new net.veloclient.legacy.cosmetics.LegacyKillFx());
		// Utility
		ALL.add(new LegacyFeatures.ToggleSprint());
		ALL.add(new PvpModules.ToggleSneak());
		ALL.add(new LegacyFeatures.Zoom());
		ALL.add(new PvpFeatures.Freelook());
		ALL.add(new MoreModules.Chat());
		ALL.add(new MoreModules.Speed());
		ALL.add(new MoreModules.CopyCoordinates());
		ALL.add(new net.veloclient.legacy.waypoint.WaypointsModule());
		ALL.add(new net.veloclient.legacy.map.WorldMapModule());
		ALL.add(new net.veloclient.legacy.clips.ClipsModule());
		// Performance
		ALL.add(new LegacyFeatures.DynamicFps());
		ALL.add(new LegacyFeatures.FpsBoost());
		ALL.add(new MoreModules.ParticleLimiter());
		ALL.add(new MoreModules.MemoryMonitor());
		// Advanced
		ALL.add(new MoreModules.HitboxVisualizer());
		load();
	}

	private static Path file() {
		return VeloPaths.root().resolve("legacy-modules.json");
	}

	private static void load() {
		loaded = true;
		JsonObject root = Json.read(file());
		if (root == null) {
			return;
		}
		for (LegacyModule m : ALL) {
			JsonElement e = root.get(m.id);
			for (int i = 0; (e == null || !e.isJsonObject()) && i < m.oldIds.length; i++) {
				e = root.get(m.oldIds[i]);   // saved under the id an older 1.8.9 build used
			}
			if (e == null || !e.isJsonObject()) {
				continue;
			}
			JsonObject o = e.getAsJsonObject();
			try {
				if (o.has("hx")) {
					m.hx = o.get("hx").getAsFloat();
					m.hy = o.get("hy").getAsFloat();
				}
				if (o.has("scale")) {
					m.scale = Math.max(0.5f, Math.min(3f, o.get("scale").getAsFloat()));
				}
				if (o.has("card")) {
					m.card = o.get("card").getAsString();
					m.cardOrder = o.has("cardOrder") ? o.get("cardOrder").getAsInt() : 0;
					m.cardColumn = o.has("cardColumn") && o.get("cardColumn").getAsBoolean();
				}
				for (Setting s : m.settings) {
					JsonElement v = o.get(s.name);
					if (v == null || v.isJsonNull()) {
						continue;
					}
					if (s instanceof Setting.Toggle t) {
						t.value = v.getAsBoolean();
					} else if (s instanceof Setting.Slider sl) {
						sl.set(v.getAsDouble());
					} else if (s instanceof Setting.Choice c) {
						c.set(v.getAsString());
					} else if (s instanceof Setting.Color c) {
						c.value = (int) v.getAsLong();
					} else if (s instanceof Setting.Text t) {
						t.value = v.getAsString();
					} else if (s instanceof Setting.Key k) {
						k.value = v.getAsInt();
					}
				}
			} catch (RuntimeException ex) {
				VeloLegacy.LOGGER.warn("Velo: settings of {} couldn't be read - defaults kept", m.id, ex);
			}
			boolean on = o.has("enabled") && o.get("enabled").getAsBoolean();
			if (on != m.enabled) {
				m.enabled = on;
				if (on) {
					m.onToggle(true);
				}
			} else if (on) {
				m.onToggle(true);
			}
		}
	}

	public static void saveSoon() {
		net.veloclient.legacy.perf.HudCache.invalidate();
		saveAt = System.currentTimeMillis() + 1000;
	}

	public static void saveNow() {
		if (!loaded) {
			return;
		}
		JsonObject root = new JsonObject();
		for (LegacyModule m : ALL) {
			JsonObject o = new JsonObject();
			o.addProperty("enabled", m.enabled);
			o.addProperty("hx", m.hx);
			o.addProperty("hy", m.hy);
			o.addProperty("scale", m.scale);
			if (m.card != null) {
				o.addProperty("card", m.card);
				o.addProperty("cardOrder", m.cardOrder);
				o.addProperty("cardColumn", m.cardColumn);
			}
			for (Setting s : m.settings) {
				if (s instanceof Setting.Toggle t) {
					o.addProperty(s.name, t.value);
				} else if (s instanceof Setting.Slider sl) {
					o.addProperty(s.name, sl.value);
				} else if (s instanceof Setting.Choice c) {
					o.addProperty(s.name, c.value);
				} else if (s instanceof Setting.Color c) {
					o.addProperty(s.name, c.value & 0xFFFFFFFFL);
				} else if (s instanceof Setting.Text t) {
					o.addProperty(s.name, t.value);
				} else if (s instanceof Setting.Key k) {
					o.addProperty(s.name, k.value);
				}
			}
			root.add(m.id, o);
		}
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), GSON.toJson(root), StandardCharsets.UTF_8);
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Velo: couldn't save the 1.8.9 module settings", e);
		}
	}

	/** Zoom's mouse wheel (ZoomScrollMixin): true = handled, the hotbar stays. */
	public static boolean zoomScroll(int wheel) {
		LegacyFeatures.Keystrokes.noteWheel(wheel);
		return LegacyFeatures.Zoom.scrolled(wheel);
	}

	public static void tick(Minecraft mc) {
		try {
			Combat.tick(mc);
		} catch (RuntimeException e) {
			VeloLegacy.LOGGER.warn("Velo: fight tracking failed", e);
		}
		for (LegacyModule m : ALL) {
			if (m.enabled) {
				try {
					m.tick(mc);
				} catch (RuntimeException e) {
					VeloLegacy.LOGGER.warn("Velo module {} failed - turned off", m.id, e);
					m.setEnabled(false);
				}
			}
		}
		if (saveAt != 0 && System.currentTimeMillis() >= saveAt) {
			saveAt = 0;
			saveNow();
		}
	}

	/** The HUD pass (end of GameGui.render): every enabled HUD module at its place. */
	private static final boolean BENCH_NO_HUD = Boolean.getBoolean("velo.benchNoHud");

	public static void renderHud(Minecraft mc) {
		if (BENCH_NO_HUD || mc.options.hideGui || mc.options.debugEnabled) {
			return;
		}
		boolean editing = mc.screen instanceof net.veloclient.legacy.menu.DrawerScreen;
		Window window = new Window(mc);
		// input and live overlays every frame
		for (LegacyModule m : ALL) {
			if (!m.enabled) {
				continue;
			}
			try {
				m.frame(mc);
			} catch (RuntimeException e) {
				VeloLegacy.LOGGER.warn("Velo module {} failed - turned off", m.id, e);
				m.setEnabled(false);
			}
		}
		if (editing) {
			return;
		}
		boolean cached = net.veloclient.legacy.perf.HudCache.usable(mc);
		if (cached && !net.veloclient.legacy.perf.HudCache.due(mc)) {
			net.veloclient.legacy.perf.HudCache.draw(window.getWidth(), window.getHeight());
			return;
		}
		if (cached) {
			net.veloclient.legacy.perf.HudCache.beginCapture(mc);
		}
		try {
			for (LegacyModule m : ALL) {
				if (!m.enabled || !m.hud) {
					continue;
				}
				try {
					drawAt(mc, m, window.getWidth(), window.getHeight(), false);
				} catch (RuntimeException e) {
					VeloLegacy.LOGGER.warn("Velo module {} failed while drawing - turned off", m.id, e);
					m.setEnabled(false);
				}
			}
		} finally {
			if (cached) {
				net.veloclient.legacy.perf.HudCache.endCapture(mc);
				net.veloclient.legacy.perf.HudCache.draw(window.getWidth(), window.getHeight());
			}
		}
	}

	/** Draws {@code m} at its saved place (kept on screen) and returns {x, y, w, h}. */
	public static int[] drawAt(Minecraft mc, LegacyModule m, int sw, int sh, boolean preview) {
		if (HudCards.isFollower(m)) {
			m.lastW = 0;
			m.lastH = 0;
			return new int[] {0, 0, 0, 0};
		}
		// kept on screen: a saved spot from a bigger window, or a default near the edge, never pushes it off
		int x = Math.max(0, Math.min(Math.round(m.hx * sw), sw - m.lastW));
		int y = Math.max(0, Math.min(Math.round(m.hy * sh), sh - m.lastH));
		GlStateManager.enableBlend();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		float s = m.scale;
		float devBefore = net.veloclient.legacy.ui.Gfx.dev;
		net.veloclient.legacy.ui.Gfx.dev = new Window(mc).getScale() * s;
		GlStateManager.pushMatrix();
		GlStateManager.translatef(x, y, 0f);
		GlStateManager.scalef(s, s, 1f);
		int[] size;
		try {
			size = HudCards.render(mc, m, preview);
		} finally {
			GlStateManager.popMatrix();
			net.veloclient.legacy.ui.Gfx.dev = devBefore;
			GlStateManager.enableAlphaTest();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
		m.lastW = Math.round(size[0] * s);
		m.lastH = Math.round(size[1] * s);
		return new int[] {x, y, m.lastW, m.lastH};
	}

	public static LegacyModule find(String id) {
		for (LegacyModule m : ALL) {
			if (m.id.equals(id)) {
				return m;
			}
		}
		return null;
	}

	public static boolean on(String id) {
		LegacyModule m = find(id);
		return m != null && m.enabled;
	}
}

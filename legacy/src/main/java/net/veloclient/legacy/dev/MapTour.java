package net.veloclient.legacy.dev;

import net.minecraft.client.Minecraft;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Modules;
import net.veloclient.legacy.feature.Setting;
import net.veloclient.legacy.map.WorldMapScreen;
import net.veloclient.legacy.menu.DrawerScreen;
import net.veloclient.legacy.waypoint.Waypoint;
import net.veloclient.legacy.waypoint.WaypointEditScreen;
import net.veloclient.legacy.waypoint.Waypoints;
import net.veloclient.legacy.waypoint.WaypointsScreen;

/**
 * Dev only ({@code -Dvelo.legacyTour=true -Dvelo.legacyTourMap=true}): a generated world with a few waypoints, then the
 * minimap, the beacons, the waypoint screens, the world map and a death. Screenshots: {@code velo-tour-map-*.png}.
 */
final class MapTour {

	private static boolean started;
	private static int ticks;
	private static int titleTicks;
	private static Waypoint first;
	private static WorldMapScreen map;
	private static DrawerScreen drawer;

	private MapTour() {
	}

	static void tick(Minecraft mc) {
		if (!started) {
			if (mc.screen instanceof TitleScreen && ++titleTicks > 40) {
				started = true;
				mc.startGame("velotour", "velotour",
						new WorldSettings(4242L, WorldSettings.GameMode.CREATIVE, false, false, WorldGeneratorType.DEFAULT));
			}
			return;
		}
		if (mc.player == null || mc.world == null) {
			return;
		}
		ticks++;
		if (mc.toast != null) {
			mc.toast.clear();
		}
		if (ticks == 5 && !mc.options.fullscreen) {
			mc.toggleFullscreen();
		}
		if (ticks == 20) {
			Modules.find("minimap").setEnabled(true);
			mc.player.yaw = 0;
			mc.player.pitch = 5;
			mc.player.abilities.flying = true;
			mc.player.setPosition(mc.player.x, mc.player.y + 8, mc.player.z);
		}
		if (ticks == 30) {
			first = add(mc, "Home", 3, -6, 24);
			add(mc, "Iron mine", -22, -10, 30);
			add(mc, "Village", 90, 0, 220);
			add(mc, "Behind you", 0, -8, -40);
		}
		if (ticks == 240) {
			LegacyTour.shot(mc, "map-hud");
			choice("minimap", "Shape", "Round");
			toggle("minimap", "Rotate", true);
			mc.player.yaw = 35;
		}
		if (ticks == 260) {
			LegacyTour.shot(mc, "map-hud-round");
			mc.openScreen(new WaypointsScreen(null));
		}
		if (ticks == 270) {
			LegacyTour.shot(mc, "map-list");
			mc.openScreen(new WaypointEditScreen(null, first, false));
		}
		if (ticks == 280) {
			LegacyTour.shot(mc, "map-edit");
			map = new WorldMapScreen(null);
			mc.openScreen(map);
			map.tour(0, 2f);
		}
		if (ticks == 320) {
			LegacyTour.shot(mc, "map-surface");
			map.tour(0, 6f);
		}
		if (ticks == 340) {
			LegacyTour.shot(mc, "map-zoomed");
			map.tour(1, 2f);
		}
		if (ticks == 360) {
			LegacyTour.shot(mc, "map-topography");
			map.tour(2, 2f);
		}
		if (ticks == 380) {
			LegacyTour.shot(mc, "map-biomes");
			map.tour(3, 3f);   // above ground: this level is empty, the level picker still shows
		}
		if (ticks == 420) {
			LegacyTour.shot(mc, "map-caves");
			map.tour(0, 2f);
			drawer = new DrawerScreen();
			mc.openScreen(drawer);
		}
		if (ticks == 425) {
			drawer.tour("module", "waypoints");
		}
		if (ticks == 445) {
			LegacyTour.shot(mc, "map-module-waypoints");
			drawer.tour("module", "minimap");
		}
		if (ticks == 465) {
			LegacyTour.shot(mc, "map-module-minimap");
			mc.openScreen(null);
		}
		if (ticks == 470) {
			mc.player.setHealth(0f);
		}
		if (ticks == 490) {
			LegacyTour.shot(mc, "map-death");
			mc.openScreen(new WaypointsScreen(null));
		}
		if (ticks == 500) {
			LegacyTour.shot(mc, "map-death-list");
		}
		if (ticks == 505) {
			VeloLegacy.LOGGER.info("Velo tour done");
			mc.stop();
		}
	}

	private static Waypoint add(Minecraft mc, String name, int dx, int dy, int dz) {
		Waypoint w = Waypoints.draft((int) Math.floor(mc.player.x) + dx, (int) Math.floor(mc.player.y) + dy, (int) Math.floor(mc.player.z) + dz);
		w.name = name;
		Waypoints.put(w);
		return w;
	}

	private static void choice(String id, String name, String value) {
		LegacyModule m = Modules.find(id);
		for (Setting s : m.settings) {
			if (s.name.equals(name) && s instanceof Setting.Choice c) {
				c.value = value;
			}
		}
	}

	private static void toggle(String id, String name, boolean value) {
		LegacyModule m = Modules.find(id);
		for (Setting s : m.settings) {
			if (s.name.equals(name) && s instanceof Setting.Toggle t) {
				t.value = value;
			}
		}
	}
}

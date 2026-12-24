package net.veloclient.legacy.dev;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.clips.Clips;
import net.veloclient.legacy.clips.ClipsModule;
import net.veloclient.legacy.feature.Setting;
import net.veloclient.legacy.menu.ClipsScreen;
import net.veloclient.legacy.menu.DrawerScreen;

/**
 * Dev only ({@code -Dvelo.legacyTour=true -Dvelo.legacyTourClips=true}): records a turning view, saves a clip with sound
 * on the graphics card, opens the library, plays and trims it, then records an AVI with the in-memory buffer.
 * Screenshots: {@code screenshots/velo-tour-clips-*.png}; the game closes afterwards.
 */
final class ClipTour {

	private static boolean started;
	private static int ticks;
	private static ClipsScreen screen;

	private ClipTour() {
	}

	static void tick(Minecraft mc) {
		if (!started) {
			if (mc.screen instanceof TitleScreen) {
				started = true;
				mc.startGame("velotour", "velotour", new WorldSettings(4242L, WorldSettings.GameMode.CREATIVE, false, false, WorldGeneratorType.FLAT));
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
		ClipsModule module = ClipsModule.get();
		if (ticks < 260 || ticks > 700 && ticks < 960) {
			mc.player.yaw = ticks * 3f;
			mc.player.pitch = 12;
		}
		if (ticks == 5 && !mc.options.fullscreen) {
			mc.toggleFullscreen();
		}
		if (ticks == 20) {
			set(module, "Clip Length (s)", 10);
			module.setEnabled(true);
		}
		if (ticks == 260) {
			mc.player.yaw = 45;
		}
		if (ticks == 290) {
			LegacyTour.shot(mc, "clips-reference");
			VeloLegacy.LOGGER.info("Clip tour: buffered {} s, graphics card {}, fps {}", Clips.bufferedSeconds(), Clips.graphicsCard(),
					Minecraft.getCurrentFps());
			Clips.saveNow();
		}
		if (ticks == 340) {
			LegacyTour.shot(mc, "clips-toast");
		}
		if (ticks == 420) {
			screen = new ClipsScreen(null);
			mc.openScreen(screen);
		}
		if (ticks == 450) {
			LegacyTour.shot(mc, "clips-library");
			screen.openNewest();
		}
		if (ticks == 520) {
			LegacyTour.shot(mc, "clips-playing");
			screen.trimFirstSeconds(2, 5);
		}
		if (ticks == 620) {
			LegacyTour.shot(mc, "clips-trimmed");
			mc.openScreen(new DrawerScreen());
		}
		if (ticks == 660) {
			LegacyTour.shot(mc, "clips-drawer");
			mc.openScreen(null);
		}
		if (ticks == 700) {
			toggle(module, "Record On The Graphics Card", false);
		}
		if (ticks == 920) {
			VeloLegacy.LOGGER.info("Clip tour: in-memory buffer {} s", Clips.bufferedSeconds());
			Clips.saveNow();
		}
		if (ticks == 1000) {
			screen = new ClipsScreen(null);
			mc.openScreen(screen);
		}
		if (ticks == 1030) {
			screen.openNewest();
		}
		if (ticks == 1080) {
			LegacyTour.shot(mc, "clips-avi");
			mc.openScreen(null);
			module.setEnabled(false);
			toggle(module, "Record On The Graphics Card", true);
			set(module, "Clip Length (s)", 30);
		}
		if (ticks == 1100) {
			Clips.saveNow();
		}
		if (ticks == 1110) {
			LegacyTour.shot(mc, "clips-off");
			mc.stop();
		}
	}

	private static void set(ClipsModule module, String name, double value) {
		for (Setting s : module.settings) {
			if (s.name.equals(name)) {
				((Setting.Slider) s).set(value);
			}
		}
	}

	private static void toggle(ClipsModule module, String name, boolean value) {
		for (Setting s : module.settings) {
			if (s.name.equals(name)) {
				((Setting.Toggle) s).value = value;
			}
		}
	}
}

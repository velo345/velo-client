package net.veloclient.legacy.dev;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import net.ornithemc.osl.lifecycle.api.client.MinecraftClientEvents;
import net.veloclient.legacy.VeloLegacy;

import java.util.UUID;

/**
 * Dev only ({@code VELO_LEGACY_TOUR=1} or {@code -Dvelo.legacyTour=true}): opens a flat creative world, takes
 * screenshots of your cloak from behind and of the tab list, then closes the game. Screenshots land in the game's
 * {@code screenshots/} as {@code velo-tour-*.png}.
 */
public final class LegacyTour {

	public static volatile boolean forceTab;
	private static int ticks;
	private static boolean started;
	private static RemoteClientPlayerEntity victim;

	private LegacyTour() {
	}

	public static boolean enabled() {
		return "1".equals(System.getenv("VELO_LEGACY_TOUR")) || Boolean.getBoolean("velo.legacyTour");
	}

	public static void install() {
		if (!enabled()) {
			return;
		}
		MinecraftClientEvents.TICK_END.register(LegacyTour::tick);
	}

	private static void tick(Minecraft mc) {
		if (Boolean.getBoolean("velo.legacyTourClips")) {
			ClipTour.tick(mc);
			return;
		}
		if (Boolean.getBoolean("velo.legacyTourMap")) {
			MapTour.tick(mc);
			return;
		}
		if (Boolean.getBoolean("velo.legacyTourSocial")) {
			SocialTour.tick(mc);
			return;
		}
		if (Boolean.getBoolean("velo.legacyTourMenu")) {
			MenuTour.tick(mc);
			return;
		}
		if (!started) {
			if (mc.screen instanceof TitleScreen) {
				started = true;
				mc.startGame("velotour", "velotour", new WorldSettings(4242L, WorldSettings.GameMode.CREATIVE, false, false,
						LegacyBench.enabled() ? WorldGeneratorType.DEFAULT : WorldGeneratorType.FLAT));
			}
			return;
		}
		if (mc.player == null || mc.world == null) {
			return;
		}
		ticks++;
		if (LegacyBench.enabled()) {
			LegacyBench.tick(mc, ticks);
			return;
		}
		if (Boolean.getBoolean("velo.legacyTourHud")) {
			hud(mc);
			return;
		}
		if (ticks == 60) {
			mc.options.perspective = 1;
			mc.player.yaw = 0;
			mc.player.pitch = 10;
		}
		if (ticks == 140) {
			shot(mc, "cape");
		}
		if (ticks == 150) {
			mc.options.perspective = 0;
			forceTab = true;
		}
		if (ticks == 170) {
			shot(mc, "tab");
		}
		if (ticks == 181) {
			// kill effects, five blocks ahead (-Dvelo.legacyTourKillFx=a,b)
			mc.options.perspective = 0;
			forceTab = false;
			mc.player.pitch = 5;
		}
		String[] effects = System.getProperty("velo.legacyTourKillFx", "").split(",");
		int slot = (ticks - 190) / 60;
		if (ticks >= 190 && slot < effects.length && !effects[0].isEmpty()) {
			int step = (ticks - 190) % 60;
			if (step == 0) {
				net.veloclient.legacy.cosmetics.LegacyKillFx.play(mc, effects[slot], mc.player.x, mc.player.y, mc.player.z + 6);
			}
			if (step == 18) {
				shot(mc, "killfx-" + effects[slot]);
			}
			return;
		}
		if (Boolean.getBoolean("velo.legacyTourKillTest")) {
			// the real trigger path: a stand-in player is hit, dies, and your equipped effect has to play there
			if (ticks == 190) {
				victim = new RemoteClientPlayerEntity(mc.world, new GameProfile(UUID.randomUUID(), "TourVictim"));
				victim.setPosition(mc.player.x, mc.player.y, mc.player.z + 6);
				mc.world.addEntity(victim);
			} else if (ticks == 200) {
				mc.interactionManager.attackEntity(mc.player, victim);
			} else if (ticks == 210) {
				victim.setHealth(0f);
			} else if (ticks == 240) {
				shot(mc, "killfx-real");
			}
			if (ticks < 245) {
				return;
			}
		}
		if (ticks >= (effects[0].isEmpty() ? 182 : 200 + 60 * effects.length)) {
			VeloLegacy.LOGGER.info("Velo tour done");
			mc.stop();
		}
	}

	/** -Dvelo.legacyTourHud=true: the HUD on its own, with cards, and in the editor. */
	private static void hud(Minecraft mc) {
		var found = (java.util.function.Function<String, net.veloclient.legacy.feature.LegacyModule>) net.veloclient.legacy.feature.Modules::find;
		if (ticks == 20) {
			for (String id : new String[] {"hud-style", "fps-counter", "ping-display", "coordinates", "clock", "keystrokes", "armor-durability",
					"memory-monitor", "arrow-counter", "direction-hud", "combo-counter"}) {
				found.apply(id).setEnabled(true);
			}
			mc.player.inventory.armor[3] = new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_HELMET);
			mc.player.inventory.armor[2] = new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_CHESTPLATE);
		}
		if (ticks == 80) {
			shot(mc, "hud-single");
			net.veloclient.legacy.feature.HudCards.join(found.apply("fps-counter"), found.apply("ping-display"), false, false);
			net.veloclient.legacy.feature.HudCards.join(found.apply("fps-counter"), found.apply("coordinates"), false, false);
			net.veloclient.legacy.feature.HudCards.join(found.apply("clock"), found.apply("combo-counter"), true, false);
		}
		if (ticks == 140) {
			shot(mc, "hud-cards");
			mc.openScreen(new net.veloclient.legacy.menu.DrawerScreen());
		}
		if (ticks == 200) {
			shot(mc, "hud-editor");
		}
		if (ticks == 210) {
			VeloLegacy.LOGGER.info("Velo tour done");
			mc.stop();
		}
	}

	static void shot(Minecraft mc, String name) {
		Screenshot.take(mc.gameDir, "velo-tour-" + name + ".png", mc.width, mc.height, mc.getRenderTarget());
		VeloLegacy.LOGGER.info("Velo tour screenshot {}", name);
	}
}

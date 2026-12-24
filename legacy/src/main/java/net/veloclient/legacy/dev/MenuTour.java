package net.veloclient.legacy.dev;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Modules;
import net.veloclient.legacy.menu.DrawerScreen;

import java.util.UUID;

/**
 * Dev only ({@code -Dvelo.legacyTour=true -Dvelo.legacyTourMenu=true}): a flat world with the PvP HUD on, an armoured
 * stand-in opponent you hit, then the R-Shift drawer (Home, a category, a module page, a selected HUD element, the full
 * menu). Screenshots: {@code screenshots/velo-tour-menu-*.png}; the game closes afterwards.
 */
final class MenuTour {

	private static boolean started;
	private static int ticks;
	private static RemoteClientPlayerEntity victim;
	private static DrawerScreen drawer;

	private static int titleTicks;

	private MenuTour() {
	}

	private static final String[] HUD = {"hud-style", "fps-counter", "cps", "keystrokes", "ping-display", "armor-durability", "potion-timers",
			"combo-counter", "target-hud", "pot-counter", "arrow-counter", "direction-hud", "custom-crosshair", "held-item", "toggle-sprint",
			"opponent-armor", "block-outline", "time-weather-fog"};

	static void tick(Minecraft mc) {
		if (!started) {
			if (mc.screen instanceof TitleScreen && ++titleTicks > 60) {
				LegacyTour.shot(mc, "menu-title");
				started = true;
				mc.startGame("velotour", "velotour", new WorldSettings(4242L, WorldSettings.GameMode.SURVIVAL, false, false, WorldGeneratorType.FLAT));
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
			mc.toggleFullscreen();   // the nested desktop is 1920x1080: shots at a real size
		}
		if (ticks == 40) {
			for (String id : HUD) {
				LegacyModule m = Modules.find(id);
				if (m != null && !m.enabled()) {
					m.setEnabled(true);
				}
			}
			mc.player.yaw = 0;
			mc.player.pitch = 8;
			mc.options.perspective = 0;
			// what a fight looks like: armour, pots, arrows, a sword, effects
			mc.player.inventory.armor[3] = new ItemStack(Items.DIAMOND_HELMET);
			mc.player.inventory.armor[2] = damaged(new ItemStack(Items.DIAMOND_CHESTPLATE), 0.35f);
			mc.player.inventory.armor[1] = new ItemStack(Items.IRON_LEGGINGS);
			mc.player.inventory.armor[0] = damaged(new ItemStack(Items.DIAMOND_BOOTS), 0.8f);
			mc.player.inventory.items[0] = new ItemStack(Items.DIAMOND_SWORD);
			mc.player.inventory.items[1] = new ItemStack(Items.POTION, 1, 16421);
			mc.player.inventory.items[2] = new ItemStack(Items.POTION, 1, 16421);
			mc.player.inventory.items[3] = new ItemStack(Items.POTION, 1, 16421);
			mc.player.inventory.items[4] = new ItemStack(Items.ARROW, 37);
			mc.player.inventory.items[5] = new ItemStack(Items.BOW);
			mc.player.inventory.selectedSlot = 0;
			mc.player.addStatusEffect(new StatusEffectInstance(1, 2400, 1));
			mc.player.addStatusEffect(new StatusEffectInstance(5, 900, 0));
			victim = new RemoteClientPlayerEntity(mc.world, new GameProfile(UUID.randomUUID(), "Opponent"));
			victim.setPosition(mc.player.x + 0.4, mc.player.y, mc.player.z + 2.6);
			victim.yaw = 180;
			victim.headYaw = 180;
			victim.inventory.armor[3] = damaged(new ItemStack(Items.DIAMOND_HELMET), 0.7f);
			victim.inventory.armor[2] = damaged(new ItemStack(Items.DIAMOND_CHESTPLATE), 0.15f);
			victim.inventory.armor[1] = damaged(new ItemStack(Items.IRON_LEGGINGS), 0.5f);
			victim.inventory.armor[0] = new ItemStack(Items.DIAMOND_BOOTS);
			victim.inventory.items[0] = new ItemStack(Items.DIAMOND_SWORD);
			mc.world.forceEntity(-4242, victim);
		}
		// four hits that land: the attack goes through the real hook, the hurt flash stands in for the server's answer
		if (ticks >= 60 && ticks <= 96 && ticks % 12 == 0) {
			mc.interactionManager.attackEntity(mc.player, victim);
		}
		if (ticks >= 61 && ticks <= 97 && ticks % 12 == 1) {
			victim.damagedTimer = victim.damagedTime = 10;
			victim.setHealth(Math.max(4f, victim.getHealth() - 3f));
		}
		if (ticks == 104) {
			LegacyTour.shot(mc, "menu-hud");
		}
		if (ticks == 110) {
			drawer = new DrawerScreen();
			mc.openScreen(drawer);
		}
		if (ticks == 140) {
			LegacyTour.shot(mc, "menu-home");
			drawer.tour("category", "PvP");
		}
		if (ticks == 160) {
			LegacyTour.shot(mc, "menu-pvp");
			drawer.tour("module", "custom-crosshair");
		}
		if (ticks == 180) {
			LegacyTour.shot(mc, "menu-crosshair");
			drawer.tour("module", "target-hud");
			drawer.tour("select", "target-hud");
		}
		if (ticks == 200) {
			LegacyTour.shot(mc, "menu-select");
			drawer.tour("module", "hud-style");
		}
		if (ticks == 220) {
			LegacyTour.shot(mc, "menu-hudstyle");
			drawer.tour("home", "");
			drawer.tour("full", "");
		}
		if (ticks == 250) {
			drawer.tour("flip", "ping-display");
		}
		if (ticks == 254) {
			LegacyTour.shot(mc, "menu-flip");
		}
		if (ticks == 260) {
			LegacyTour.shot(mc, "menu-full");
			drawer.tour("search", "pot");
		}
		if (ticks == 280) {
			LegacyTour.shot(mc, "menu-search");
			drawer.tour("search", "");
			drawer.tour("locker", "CLOAKS");
		}
		if (ticks == 292) {
			LegacyTour.shot(mc, "menu-locker");
			drawer.tour("locker", "WEAR");
		}
		if (ticks == 299) {
			LegacyTour.shot(mc, "menu-locker-wear");
			mc.openScreen(null);
		}
		if (ticks == 300) {
			mc.openScreen(new net.minecraft.client.gui.screen.menu.GameMenuScreen());
		}
		if (ticks == 312) {
			LegacyTour.shot(mc, "menu-pause");
			mc.openScreen(new net.minecraft.client.gui.screen.menu.options.OptionsScreen(null, mc.options));
		}
		if (ticks == 322) {
			LegacyTour.shot(mc, "menu-options");
			mc.openScreen(null);
		}
		if (ticks == 330) {
			LegacyTour.shot(mc, "menu-hud-after");
		}
		if (ticks == 331) {
			mc.openScreen(new net.minecraft.client.gui.screen.menu.options.ControlsOptionsScreen(null, mc.options));
		}
		if (ticks == 335) {
			LegacyTour.shot(mc, "menu-controls");
		}
		if (ticks == 336) {
			VeloLegacy.LOGGER.info("Velo tour done");
			mc.stop();
		}
	}

	private static ItemStack damaged(ItemStack s, float used) {
		s.setDamage(Math.round(s.getMaxDamage() * used));
		return s;
	}
}

package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.gui.BackgroundQueueSessionsScreen;
import net.veloclient.velo.client.gui.FriendsScreen;
import net.veloclient.velo.client.gui.WaypointEditScreen;
import net.veloclient.velo.client.gui.WaypointsScreen;
import net.veloclient.velo.client.modules.queue.BackgroundQueueManager;
import net.veloclient.velo.client.network.SocialClient;
import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.client.waypoints.Waypoint;
import net.veloclient.velo.client.waypoints.WaypointIcons;
import net.veloclient.velo.client.waypoints.WaypointManager;
import net.veloclient.velo.module.ModuleRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dev-only: with {@code -Dvelo.screenshotTour=<folder>} (and a world opened via quick play), fills
 * friends/background-queue demo data, places sample waypoints, then opens each new screen and saves
 * a screenshot of it into the folder before quitting. Used to review UI changes without clicking
 * through them by hand. Does nothing unless that property is set.
 */
public final class ScreenshotTour {

	private static Path folder;
	private static int ticksInWorld;
	private static boolean prepared;
	private static String demoQueueKey;

	private ScreenshotTour() {
	}

	public static void initIfRequested() {
		String target = System.getProperty("velo.screenshotTour");
		if (target == null || target.isBlank()) {
			return;
		}
		folder = Path.of(target);
		VeloClient.LOGGER.info("Velo screenshot tour enabled -> {}", folder);
		ClientTickEvents.END_CLIENT_TICK.register(ScreenshotTour::tick);
	}

	// ---- Real-game runs (launched by the launcher's dev auto-launch, other mods installed) ----
	// -Dvelo.screenshotTour.boot: shoots the title screen as the game opens it (with every other mod's
	// buttons), then -Dvelo.screenshotTour.world=<save> opens that world for the in-world scenes.
	// -Dvelo.screenshotTour.noDemo: no demo friends/waypoints (never writes demo data into a real world).
	private static final boolean BOOT = System.getProperty("velo.screenshotTour.boot") != null;
	private static int bootTicks;
	private static boolean bootDone;

	private static void bootTick(MinecraftClient client) {
		if (!(net.veloclient.velo.client.util.ClientCompat.currentScreen() instanceof net.minecraft.client.gui.screen.TitleScreen)) {
			return;
		}
		bootTicks++;
		// -Dvelo.screenshotTour.promoTitle: the title screen frame by frame (entrance + scene), for videos
		if (System.getProperty("velo.screenshotTour.promoTitle") != null && bootTicks >= 2 && bootTicks < 182) {
			rawShot(client, String.format(java.util.Locale.ROOT, "title-%03d", bootTicks - 2));
		}
		// -Dvelo.screenshotTour.bootMenus: from the title into the server list and world selection (start test, no world)
		if (System.getProperty("velo.screenshotTour.bootMenus") != null) {
			bootMenus(client);
			return;
		}
		switch (bootTicks) {
			case 4 -> shot(client, "boot-title-opening");
			case 200 -> shot(client, "boot-title");
			case 210 -> {
				bootDone = true;
				String world = System.getProperty("velo.screenshotTour.world");
				if (world == null) {
					stop(client);
					return;
				}
				//? if <26.1 {
				client.createIntegratedServerLoader().start(world, () -> { });
				//?} else {
				/*client.createWorldOpenFlows().openWorld(world, () -> { });
				*///?}
			}
			default -> {
			}
		}
	}

	private static int menuTicks;
	private static int promptTicks;

	/** Runs while whatever screen it opened is up (the title-screen check in {@link #bootTick} no longer holds). */
	private static void bootMenus(MinecraftClient client) {
		var title = new net.minecraft.client.gui.screen.TitleScreen();
		menuTicks++;
		switch (menuTicks) {
			case 20 -> {
				bootDone = true;
				var steps = new java.util.ArrayDeque<Object[]>();
				//? if <26.1 {
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(title))});
				steps.add(new Object[] {80, (Runnable) () -> shot(client, "boot-servers")});
				steps.add(new Object[] {2, (Runnable) () -> clickFirstCard(client)});
				steps.add(new Object[] {10, (Runnable) () -> {
					logServers("selected");
					shot(client, "boot-servers-selected");
				}});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.world.SelectWorldScreen(title))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "boot-worlds")});
				// then into the world that is there: HUD, R-Shift, Esc, and back out to the title
				steps.add(new Object[] {2, (Runnable) () -> client.createIntegratedServerLoader().start("New World", () -> { })});
				steps.add(new Object[] {500, (Runnable) () -> shot(client, "hud")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen())});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "rshift")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "pause")});
				steps.add(new Object[] {2, (Runnable) () -> clickButton(client, "Save and Quit to Title")});
				steps.add(new Object[] {200, (Runnable) () -> shot(client, "title-after")});
				//?} else {
				/*// 26.x: the screens over the title, leaving a list by Esc (once and twice), then a fresh world with R-Shift and Esc
				java.util.function.BiConsumer<Integer, Runnable> add = (ticks, run) -> steps.add(new Object[] {ticks, run});
				java.util.function.Consumer<net.minecraft.client.gui.screens.Screen> open = screen -> client.setScreen(screen);
				Runnable esc = () -> net.veloclient.velo.client.util.ClientCompat.currentScreen().onClose();
				Runnable where = () -> VeloClient.LOGGER.info("[boot check] on {}", net.veloclient.velo.client.util.ClientCompat.currentScreen());
				add.accept(1, () -> open.accept(title));
				add.accept(200, () -> shot(client, "title"));
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(title)));
				add.accept(80, () -> shot(client, "servers"));
				add.accept(2, esc);
				add.accept(30, where);
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(title)));
				add.accept(2, esc);
				add.accept(1, esc);
				add.accept(30, where);
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(title)));
				add.accept(60, () -> shot(client, "worlds"));
				add.accept(2, esc);
				add.accept(30, where);
				add.accept(2, () -> open.accept(optionsScreen(client, title)));
				add.accept(40, () -> shot(client, "options"));
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.options.VideoSettingsScreen(title, client, client.options)));
				add.accept(40, () -> shot(client, "video"));
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.options.SoundOptionsScreen(title, client.options)));
				add.accept(40, () -> shot(client, "sound"));
				add.accept(2, () -> open.accept(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen()));
				add.accept(40, () -> shot(client, "title-rshift"));
				add.accept(2, () -> net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(client, () -> client.setScreen(title)));
				add.accept(60, () -> shot(client, "createworld"));
				add.accept(2, () -> clickButton(client, "Create New World"));
				add.accept(500, () -> {
					where.run();
					shot(client, "hud");
				});
				// -Dvelo.screenshotTour.hitch: frames over 25 ms around the first and second inventory and third-person view
				if (System.getProperty("velo.screenshotTour.hitch") != null) {
					add.accept(100, () -> watchHitches(client));
					add.accept(100, () -> VeloClient.LOGGER.info("[hitch] == inventory 1"));
					add.accept(1, () -> open.accept(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
					add.accept(60, () -> client.setScreen(null));
					add.accept(40, () -> VeloClient.LOGGER.info("[hitch] == inventory 2"));
					add.accept(1, () -> open.accept(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
					add.accept(60, () -> client.setScreen(null));
					add.accept(40, () -> VeloClient.LOGGER.info("[hitch] == third person 1"));
					add.accept(1, () -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
					add.accept(60, () -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
					add.accept(40, () -> VeloClient.LOGGER.info("[hitch] == third person 2"));
					add.accept(1, () -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
					add.accept(60, () -> VeloClient.LOGGER.info("[hitch] == done"));
				}
				add.accept(2, () -> open.accept(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen()));
				add.accept(40, () -> { where.run(); shot(client, "rshift"); });
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.PauseScreen(true)));
				add.accept(40, () -> shot(client, "pause"));
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
				add.accept(30, () -> shot(client, "inventory"));
				add.accept(2, () -> open.accept(new net.minecraft.client.gui.screens.PauseScreen(true)));
				add.accept(40, () -> clickButton(client, "Save and Quit to Title"));
				add.accept(200, () -> {
					where.run();
					shot(client, "title-after");
				});
				*///?}
				steps.add(new Object[] {10, (Runnable) () -> stop(client)});
				int[] wait = {0};
				ClientTickEvents.END_CLIENT_TICK.register(c -> {
					if (!steps.isEmpty() && ++wait[0] >= (int) steps.peek()[0]) {
						wait[0] = 0;
						((Runnable) steps.poll()[1]).run();
					}
				});
			}
			default -> {
			}
		}
	}

	//? if >=26.1 && <26.3 {
	/*private static net.minecraft.client.gui.screens.Screen optionsScreen(Minecraft client, net.minecraft.client.gui.screens.Screen parent) {
		return new net.minecraft.client.gui.screens.options.OptionsScreen(parent, client.options, false);
	}
	*///?} else if >=26.3 {
	/*private static net.minecraft.client.gui.screens.Screen optionsScreen(Minecraft client, net.minecraft.client.gui.screens.Screen parent) {
		return new net.minecraft.client.gui.screens.options.OptionsScreen(parent, client.options);
	}
	*///?}

	//? if >=26.1 {
	/*/^* Dev-only: times each pass of the render thread's task queue and names what it was doing in the long ones. ^/
	private static void watchHitches(MinecraftClient client) {
		Thread render = Thread.currentThread();
		Thread watch = new Thread(() -> {
			while (client.isRunning()) {
				try {
					long from = System.nanoTime();
					var done = client.submit(() -> { });
					java.util.Map<String, Integer> seen = new java.util.HashMap<>();
					while (!done.isDone()) {
						Thread.sleep(3);
						if (System.nanoTime() - from > 8_000_000L) {
							StringBuilder at = new StringBuilder();
							int n = 0;
							for (StackTraceElement frame : render.getStackTrace()) {
								String line = frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1) + "." + frame.getMethodName() + ":" + frame.getLineNumber();
								if (n < 5 || frame.getClassName().startsWith("net.veloclient")) {
									at.append(line).append(" < ");
								}
								if (++n > 60) {
									break;
								}
							}
							seen.merge(at.toString(), 1, Integer::sum);
						}
					}
					long ms = (System.nanoTime() - from) / 1_000_000L;
					if (ms >= 25) {
						VeloClient.LOGGER.info("[hitch] {} ms {}", ms, seen.entrySet().stream()
								.sorted((a, b) -> b.getValue() - a.getValue()).limit(4).map(e -> "\n    x" + e.getValue() + " " + e.getKey()).collect(java.util.stream.Collectors.joining()));
					}
					Thread.sleep(1);
				} catch (InterruptedException e) {
					return;
				}
			}
		}, "velo-hitch-watch");
		watch.setDaemon(true);
		watch.start();
	}
	*///?}

	private static void tick(MinecraftClient client) {
		if (bootDone && System.getProperty("velo.screenshotTour.bootMenus") != null) {
			return;
		}
		if (BOOT && !bootDone && client.player == null) {
			bootTick(client);
			return;
		}
		if (BOOT && bootDone && client.player == null && ++promptTicks % 40 == 0 && net.veloclient.velo.client.util.ClientCompat.currentScreen() != null) {
			// an older world on a newer game asks for a backup first, then whether to join after the upgrade (26.1 opening
			// the 1.21.11 bench world): skip the backup, join
			for (var child : net.veloclient.velo.client.util.ClientCompat.currentScreen().children()) {
				if (child instanceof net.minecraft.client.gui.widget.ClickableWidget w
						&& (w.getMessage().getString().equals("I know what I'm doing!") || w.getMessage().getString().equals("Yes"))) {
					clickButton(client, w.getMessage().getString());
					break;
				}
			}
		}
		if (client.player == null || client.world == null) {
			return;
		}
		ticksInWorld++;
		int t = ticksInWorld;
		if (t == 100 && !prepared && System.getProperty("velo.screenshotTour.noDemo") != null) {
			prepared = true;
		}
		if (t == 100 && !prepared) {
			prepared = true;
			prepare(client);
		}
		if (SCENES != null) {
			runScenes(client, t);
			return;
		}
		switch (t) {
			case 160 -> shot(client, "01-world-waypoints-hud");
			case 170 -> showPopups();
			case 190 -> shot(client, "02-popups-while-playing");
			case 196 -> {
				client.setScreen(new WaypointsScreen(null));
			}
			case 199 -> shot(client, "02b-popups-over-a-menu");
			case 200 -> {
				NotificationOverlay.clear();
				FriendsScreen.openChat(DEMO_FRIENDS[0][0]);
			}
			case 240 -> shot(client, "03-friends-chat");
			case 250 -> FriendsScreen.openRequests();
			case 270 -> shot(client, "04-friends-requests");
			case 280 -> FriendsScreen.openNotifications();
			case 300 -> shot(client, "05-friends-notification-settings");
			case 310 -> client.setScreen(new WaypointsScreen(null));
			case 350 -> shot(client, "06-waypoints-menu");
			case 360 -> {
				List<Waypoint> here = WaypointManager.visibleHere();
				if (!here.isEmpty()) {
					client.setScreen(WaypointEditScreen.edit(null, here.get(0)));
				}
			}
			case 400 -> shot(client, "07-waypoint-editor");
			case 410 -> client.setScreen(new BackgroundQueueSessionsScreen(null, demoQueueKey));
			case 450 -> shot(client, "08-background-queue");
			case 460 -> client.setScreen(null);
			case 520 -> shot(client, "09-hud-modules");
			case 540 -> client.setScreen(new net.veloclient.velo.client.gui.ModMenuScreen());
			case 575 -> shot(client, "10-mod-menu");
			case 580 -> ModuleRegistry.all().stream().filter(m -> m.id().equals("performance-boost")).findFirst()
					.ifPresent(m -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, null)));
			case 610 -> shot(client, "11-module-settings");
			case 615 -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null));
			case 640 -> shot(client, "12-settings");
			case 645 -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true));
			case 665 -> shot(client, "13-pause-menu");
			case 680 -> client.setScreen(new net.veloclient.velo.client.gui.CapeEquipScreen(null));
			case 710 -> shot(client, "14-capes");
			case 715 -> client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
			case 745 -> shot(client, "15-store");
			case 750 -> net.veloclient.velo.client.store.StoreCatalog.all().stream().findFirst().ifPresent(item ->
					client.setScreen(new net.veloclient.velo.client.gui.store.StoreItemDetailScreen(null, item)));
			case 780 -> shot(client, "16-store-item");
			case 785 -> client.setScreen(new net.veloclient.velo.client.gui.SchematicsScreen(null));
			case 810 -> shot(client, "17-schematics");
			case 815 -> {
				net.veloclient.velo.client.network.StoreClient.loadDemo();
				client.setScreen(new net.veloclient.velo.client.gui.store.BuyCoinsScreen(null));
			}
			case 850 -> shot(client, "18-velo-coins");
			case 855 -> client.setScreen(new net.veloclient.velo.client.gui.ModMenuScreen());
			case 880 -> shot(client, "19-mod-menu-sidebar");
			case 885 -> client.setScreen(null);
			case 920 -> shot(client, "20-hud-auto-layout");
			// A fresh default layout with a busy set of HUD modules - nothing may overlap.
			case 925 -> {
				for (var module : ModuleRegistry.all()) {
					if (module instanceof net.veloclient.velo.client.hud.HudModule hud) {
						hud.position().resetToDefault();
					}
				}
				for (String id : List.of("fps-counter", "ping-display", "coordinates", "clock", "keystrokes", "mouse-buttons",
						"armor-durability", "potion-timers", "totem-counter", "minimap", "held-item", "scoreboard-hud")) {
					ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
				}
			}
			case 945 -> shot(client, "21-hud-default-layout");
			case 950 -> {
				// The new styles, in the free-look shots.
				setChoice("mouse-buttons", "Style", "Mouse");
				setChoice("armor-durability", "Style", "Inventory Slots");
				ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
				net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 0f);
			}
			case 975 -> shot(client, "22-freelook-front");
			case 980 -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 180f);
			case 1005 -> shot(client, "23-freelook-back");
			case 1010 -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 90f);
			case 1035 -> shot(client, "24-freelook-side");
			case 1040 -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			// Hearts & Hunger: survival with partial health, absorption, food and saturation.
			case 1045 -> {
				statusBarsSetup(client);
				ModuleRegistry.get("hearts").ifPresent(m -> m.setEnabled(true));
				ModuleRegistry.get("hunger").ifPresent(m -> m.setEnabled(true));
				ModuleRegistry.get("armor-bar").ifPresent(m -> m.setEnabled(true));
				ModuleRegistry.get("xp-bar").ifPresent(m -> m.setEnabled(true));
				ModuleRegistry.get("hotbar").ifPresent(m -> m.setEnabled(true));
				setColor("hearts", "Heart Color", 0xFF3D8BFF);
			}
			case 1075 -> shot(client, "25-status-bars");
			case 1080 -> {
				setChoice("hunger", "Food Icon Style", "Velo Style");
				setColor("hunger", "Food Color (Recolored)", 0xFFE0A030);
				setColor("hearts", "Heart Color", 0xFFE3262B);
			}
			case 1100 -> shot(client, "26-status-bars-recolored");
			case 1105 -> {
				importTestIcons();
				setChoice("hearts", "Style", "Custom Drawing");
				setChoice("hunger", "Food Icon Style", "Custom Drawing");
				setChoice("armor-bar", "Style", "Custom Drawing");
			}
			case 1130 -> shot(client, "27-status-bars-custom");
			case 1140 -> net.veloclient.velo.client.gui.StatusIconEditor.open(null, "heart", "Heart", 0xFFE3262B);
			case 1165 -> shot(client, "28-pixel-editor");
			case 1170 -> net.veloclient.velo.client.crosshair.CrosshairManager.library().values().stream().findFirst()
					.ifPresent(def -> client.setScreen(net.veloclient.velo.client.gui.CrosshairEditorScreen.create(null, def)));
			case 1195 -> shot(client, "29-crosshair-editor");
			case 1200 -> client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
			case 1225 -> shot(client, "30a-store-anim");
			case 1229 -> shot(client, "30b-store-anim");
			case 1232 -> client.setScreen(new net.veloclient.velo.client.gui.ThemeEditorScreen(null));
			case 1255 -> shot(client, "31-theme-editor");
			case 1260 -> {
				statsForTour = new net.veloclient.velo.client.gui.VeloStatsScreen(null);
				client.setScreen(statsForTour);
			}
			case 1290 -> shot(client, "32-stats-overview");
			case 1295 -> {
				if (statsForTour != null) {
					statsForTour.showTabForTour(2);
				}
			}
			case 1310 -> shot(client, "33-stats-items");
			case 1315 -> client.setScreen(new net.veloclient.velo.client.gui.VeloKeybindsScreen(null));
			case 1340 -> shot(client, "34-keybinds");
			case 1345 -> client.setScreen(null);
			case 1350 -> {
				restoreCreative(client);
				try {
					net.veloclient.velo.client.hud.StatusBarIcons.delete("heart");
					net.veloclient.velo.client.hud.StatusBarIcons.delete("food");
					net.veloclient.velo.client.hud.StatusBarIcons.delete("armor");
				} catch (Exception ignored) {
					// best effort
				}
			}
			case 1360 -> stop(client);
			default -> {
			}
		}
	}

	// ---- Targeted runs: -Dvelo.screenshotTour.scenes=rshift,stats  (only these, then quit) ----

	private static final String SCENES = System.getProperty("velo.screenshotTour.scenes");
	private static net.veloclient.velo.client.gui.VeloAdvancementsScreen advForTour;
	private static net.veloclient.velo.client.gui.ModMenuScreen menuForTour;
	private static net.veloclient.velo.client.gui.store.StoreScreen storeForTour;
	private static java.util.ArrayDeque<Object[]> queue;
	private static net.veloclient.velo.client.gui.CapeEquipScreen lockerForTour;
	private static int nextAt;

	/** A few chat lines with emoji and :shortcodes: for the Emoji Chat screenshot. */
	private static void emojiChat(MinecraftClient client) {
		String[] lines = {"<Velo2k> gg everyone :fire: :fire:", "<Steve> that clutch was insane \uD83D\uDE02\uD83D\uDC80",
				"<Alex> :tada: Velo 0.9.8 is out! :rocket: :heart:", "<Notch> nice build :eyes: :100:"};
		for (String line : lines) {
			//? if <26.1 {
			client.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal(line));
			//?} else {
			/*if (client.player != null) client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(line));
			*///?}
		}
	}

	// ---- clicks for the 'servers' scene (dev only) ----

	private static void clickAt(MinecraftClient client, double x, double y) {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		//? if <1.21.5 {
		/*screen.mouseClicked(x, y, 0);
		*///?} else if >=1.21.10 && <26.1 {
		screen.mouseClicked(new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), false);
		//?} else if >=26.1 {
		/*screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), false);
		*///?}
	}

	private static void clickFirstCard(MinecraftClient client) {
		for (var child : net.veloclient.velo.client.util.ClientCompat.currentScreen().children()) {
			if (child instanceof net.veloclient.velo.client.gui.servers.VeloServerList list) {
				clickAt(client, list.getX() + list.getWidth() / 2.0, list.getY() + 4 + 22 + 21);
			}
		}
	}

	private static void clickButton(MinecraftClient client, String label) {
		for (var child : net.veloclient.velo.client.util.ClientCompat.currentScreen().children()) {
			if (child instanceof net.minecraft.client.gui.widget.ClickableWidget w && w.getMessage().getString().equals(label)) {
				clickAt(client, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
				return;
			}
		}
		VeloClient.LOGGER.info("[servers test] no button '{}'", label);
	}

	/** Types into the open screen's address field (the direct-connect preview test). */
	private static void typeDirect(MinecraftClient client, String address) {
		for (var child : net.veloclient.velo.client.util.ClientCompat.currentScreen().children()) {
			if (child instanceof net.minecraft.client.gui.widget.TextFieldWidget field) {
				field.setText(address);
				return;
			}
		}
	}

	private static void logServers(String when) {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		int lists = 0;
		StringBuilder buttons = new StringBuilder();
		for (var child : screen.children()) {
			if (child instanceof net.veloclient.velo.client.gui.servers.VeloServerList) {
				lists++;
			} else if (child instanceof net.minecraft.client.gui.widget.ClickableWidget w && !w.getMessage().getString().isEmpty()) {
				buttons.append(w.getMessage().getString()).append(w.active ? "=on " : "=off ");
			}
		}
		VeloClient.LOGGER.info("[servers test] {}: {} lists, {}", when, lists, buttons);
	}

	private static void addTestLan() {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		var vanilla = net.veloclient.velo.client.gui.servers.ServerCompat.vanillaList(screen);
		//? if >=1.21.10 && <26.1 {
		((net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget) vanilla).setLanServers(
				List.of(new net.minecraft.client.network.LanServerInfo("Test world on my network", "192.168.1.20:25565")));
		//?} else if >=26.2 {
		/*((net.minecraft.client.gui.screens.multiplayer.ServerSelectionList) vanilla).updateNetworkServers(
				List.of(new net.minecraft.client.server.LanServer("Test world on my network", "192.168.1.20:25565")));
		*///?}
	}

	/** Each scene = steps of {delayTicks, Runnable}. Add a scene here instead of running the whole tour. */
	private static List<Object[]> scene(MinecraftClient client, String name) {
		return switch (name) {
			// Sky checks (2026-11-26, owner: skybox over clouds / sky over the HUD / sky blurred behind menus): the same
			// view with and without Custom Skybox - playing, pause menu, R-Shift, playing again.
			// Release post shots (2026-11-27): the title screen, the R-Shift drawer compact and full, the pause menu.
			case "rel16" -> {
				var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
				yield List.of(
						new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.TitleScreen())},
						new Object[] {45, (Runnable) () -> shot(client, "rel-title")},
						new Object[] {2, (Runnable) () -> client.setScreen(null)},
						new Object[] {40, (Runnable) () -> {
							drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
							client.setScreen(drawer[0]);
							drawer[0].testExpanded(false);
						}},
						new Object[] {40, (Runnable) () -> shot(client, "rel-rshift")},
						new Object[] {2, (Runnable) () -> drawer[0].testExpanded(true)},
						new Object[] {50, (Runnable) () -> shot(client, "rel-rshift-full")},
						new Object[] {2, (Runnable) () -> client.setScreen(null)},
						new Object[] {10, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
						new Object[] {45, (Runnable) () -> shot(client, "rel-pause")});
			}
			// -Dvelo.tourEmote=<id>: plays that emote on you (third person) and shoots it every 0.4 s - dev jars + config/emotes-unlocked.txt
			case "snowglobe" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					try (var in = java.nio.file.Files.newInputStream(java.nio.file.Path.of(System.getProperty("velo.tourCapeGif")))) {
						net.veloclient.velo.client.cosmetics.CapeManager.equip(net.veloclient.velo.client.cosmetics.CapeManager.importAnimatedGif(
								"Tour Snow Globe", in, net.veloclient.velo.client.cosmetics.CapePhysicsPreset.defaults(), "cape_snow_globe").id());
					} catch (Exception e) {
						throw new RuntimeException(e);
					}
					serverCommands(client, "time set 6000", "weather clear");
					//? if <26.1 {
					client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
					client.player.setPitch(8);
					//?} else {
					/*client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
					client.player.setXRot(8);
					*///?}
				}});
				Runnable jump = () -> {
					//? if <26.1 {
					client.player.setVelocity(0, 0.42, 0);
					//?} else {
					/*client.player.setDeltaMovement(0, 0.42, 0);
					*///?}
				};
				steps.add(new Object[] {80, (Runnable) () -> shot(client, "snowglobe-0-calm")});
				steps.add(new Object[] {2, jump});
				steps.add(new Object[] {6, (Runnable) () -> shot(client, "snowglobe-1-air")});
				steps.add(new Object[] {14, (Runnable) () -> shot(client, "snowglobe-2-landed")});
				steps.add(new Object[] {24, (Runnable) () -> shot(client, "snowglobe-3-drift")});
				steps.add(new Object[] {60, (Runnable) () -> shot(client, "snowglobe-4-settling")});
				steps.add(new Object[] {160, (Runnable) () -> shot(client, "snowglobe-5-calm-again")});
				yield steps;
			}
			case "emotetest" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				String id = System.getProperty("velo.tourEmote", "wave");
				steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "time set 6000", "weather clear")});
				// -Dvelo.tourEmoteFloor=<block>: stand on a wide floor of it (effects drawn on the ground need one)
				String floor = System.getProperty("velo.tourEmoteFloor");
				if (floor != null) steps.add(new Object[] {0, (Runnable) () -> serverCommands(client,
						"fill ~-6 ~-1 ~-6 ~6 ~-1 ~6 " + floor, "fill ~-6 ~ ~-6 ~6 ~4 ~6 air")});
				steps.add(new Object[] {20, (Runnable) () -> net.veloclient.velo.module.ModuleRegistry.get("emotes").ifPresent(m ->
						((net.veloclient.velo.client.modules.cosmetics.EmotesModule) m).play(id))});
				// seen from the front; -Dvelo.tourEmoteBack=true keeps the emote's own camera (behind you)
				if (!Boolean.getBoolean("velo.tourEmoteBack")) steps.add(new Object[] {2, (Runnable) () -> {
					//? if <26.1 {
					client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
					client.player.setPitch(Integer.getInteger("velo.tourEmotePitch", 12));
					//?} else {
					/*client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
					client.player.setXRot(Integer.getInteger("velo.tourEmotePitch", 12));
					*///?}
				}});
				for (int i = 0; i < Integer.getInteger("velo.tourEmoteShots", 12); i++) {
					int n = i;
					steps.add(new Object[] {i == 0 ? 6 : 8, (Runnable) () -> shot(client, "emote-" + id + "-" + (n < 10 ? "0" : "") + n)});
				}
				yield steps;
			}
			case "sky" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
				// -Dvelo.skyExtra=<ids>: more modules on, like the setup the report came from
				steps.add(new Object[] {0, (Runnable) () -> {
					for (String id : System.getProperty("velo.skyExtra", "").split(",")) {
						ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
					}
				}});
				// above the ground on a barrier, under the clouds, in daylight
				steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "time set 6000", "weather clear",
						"setblock ~ 149 ~ barrier", "tp @s ~ 150 ~")});
				for (String pass : new String[] {"box", "vanilla"}) {
					steps.add(new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("custom-skybox").ifPresent(m -> m.setEnabled(pass.equals("box")));
						//? if >=26.2 {
						/*client.options.cloudStatus().set(net.minecraft.client.CloudStatus.FANCY);
						client.options.cloudRange().set(128);
						*///?}
						//? if <26.1 {
						client.player.setPitch(-18);
						//?} else {
						/*client.player.setXRot(-18);
						*///?}
					}});
					steps.add(new Object[] {80, (Runnable) () -> shot(client, "sky-" + pass + "-1-game")});
					steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-" + pass + "-2-pause")});
					steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
					steps.add(new Object[] {10, (Runnable) () -> {
						drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
						client.setScreen(drawer[0]);
						drawer[0].testExpanded(false);
					}});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-" + pass + "-3-rshift")});
					steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
					steps.add(new Object[] {20, (Runnable) () -> shot(client, "sky-" + pass + "-4-game-after")});
				}
				// the horizon: far terrain, water and clouds against the sky, playing and paused
				steps.add(new Object[] {0, (Runnable) () -> {
					for (String id : List.of("custom-skybox", "time-weather-fog")) {
				ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
			}
					serverCommands(client, "setblock ~ 99 ~ barrier", "tp @s ~ 100 ~");
					//? if <26.1 {
					client.player.setPitch(6);
					//?} else {
					/*client.player.setXRot(6);
					*///?}
				}});
				steps.add(new Object[] {100, (Runnable) () -> shot(client, "sky-horizon-1-game")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-horizon-2-pause")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
				steps.add(new Object[] {10, (Runnable) () -> {
					drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
					client.setScreen(drawer[0]);
					drawer[0].testExpanded(false);
				}});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-horizon-3-rshift")});
				steps.add(new Object[] {2, (Runnable) () -> drawer[0].testExpanded(true)});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-horizon-4-rshift-full")});
				// vanilla Options (menu blur) over the horizon, without and with Custom Skybox
				for (boolean box : new boolean[] {false, true}) {
					steps.add(new Object[] {2, (Runnable) () -> {
						client.setScreen(null);
						ModuleRegistry.get("custom-skybox").ifPresent(m -> m.setEnabled(box));
					}});
					steps.add(new Object[] {40, (Runnable) () -> {
						//? if <26.1 {
						client.setScreen(new net.minecraft.client.gui.screen.option.OptionsScreen(null, client.options));
						//?} else if <26.3 {
						/*client.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(null, client.options, false));
						*///?} else {
						/*client.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(null, client.options));
						*///?}
					}});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "sky-options-" + (box ? "box" : "vanilla"))});
				}
				yield steps;
			}
			case "perfboost" -> {
				var dash = new net.veloclient.velo.client.gui.window.ModuleConfigScreen(ModuleRegistry.get("performance-boost").orElseThrow(), null);
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(dash)});
				String[] sections = {"Preset", "Frame Rate", "View Distance", "Visuals", "Velo Engine", "Cosmetics"};
				for (String section : sections) {
					steps.add(new Object[] {2, (Runnable) () -> dash.selectSectionForTour(section)});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "perfboost-" + section.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'))});
				}
				yield steps;
			}
			case "veloplus" -> {
				var nameScreen = new net.veloclient.velo.client.gui.NameStyleScreen(null);
				yield List.of(
						new Object[] {0, (Runnable) () -> {
							net.veloclient.velo.client.namestyle.NameStyles.save(net.veloclient.velo.client.namestyle.NameStyle.PRESETS.get(0).style(), true);
						}},
						new Object[] {5, (Runnable) () -> {
							String me = client.player == null ? "Player" : client.player.getGameProfile().name();
							String[] lines = {"<" + me + "> gg, that was close", "\u00a77[\u00a7cVIP\u00a77] \u00a7a" + me + "\u00a77: \u00a7fserver-coloured name",
									"<Steve> clean", "<Alex> nice name " + me};
							for (String line : lines) {
								//? if <26.1 {
								client.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal(line));
								//?} else {
								/*if (client.player != null) client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(line));
								*///?}
							}
						}},
						new Object[] {20, (Runnable) () -> shot(client, "veloplus-chat")},
						new Object[] {2, (Runnable) () -> client.setScreen(nameScreen)},
						new Object[] {40, (Runnable) () -> shot(client, "veloplus-namestyle")},
						new Object[] {2, (Runnable) () -> nameScreen.scrollForTour(560)},
						new Object[] {15, (Runnable) () -> shot(client, "veloplus-namestyle-colours")},
						new Object[] {2, (Runnable) () -> nameScreen.scrollForTour(1100)},
						new Object[] {15, (Runnable) () -> shot(client, "veloplus-namestyle-fonts")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.CloudSyncScreen(null))},
						new Object[] {40, (Runnable) () -> shot(client, "veloplus-cloud")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.WorldHostScreen(null))},
						new Object[] {30, (Runnable) () -> shot(client, "veloplus-host")},
						new Object[] {2, (Runnable) () -> client.setScreen(net.veloclient.velo.client.gui.WorldHostScreen.discover(null))},
						new Object[] {40, (Runnable) () -> shot(client, "veloplus-discover")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.media.MediaScreen(null))},
						new Object[] {30, (Runnable) () -> shot(client, "veloplus-clips")});
			}
			// 2026-11-26 checks: the R-Shift panel on consecutive frames (blur frame + reused blur), full menu, the Old
			// Animations preview, the Pets Locker, the Bundles cards
			// Promo video sequences (one raw frame per tick): the glass menus over the game. Never saves profiles
			// (screenshot tour); the theme accent it cycles is put back at the end.
			case "promo16" -> promo16(client);
			case "promomenu" -> promoMenus(client);
			case "nov26" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
				steps.add(new Object[] {0, (Runnable) () -> {
					drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
					client.setScreen(drawer[0]);
					drawer[0].testExpanded(false);
				}});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "n26-panel-a")});
				steps.add(new Object[] {1, (Runnable) () -> shot(client, "n26-panel-b")});
				steps.add(new Object[] {1, (Runnable) () -> shot(client, "n26-panel-c")});
				steps.add(new Object[] {2, (Runnable) () -> drawer[0].testModule("old-animations")});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "n26-oldanim-1")});
				steps.add(new Object[] {9, (Runnable) () -> shot(client, "n26-oldanim-2")});
				steps.add(new Object[] {9, (Runnable) () -> shot(client, "n26-oldanim-3")});
				steps.add(new Object[] {2, (Runnable) () -> {
					drawer[0].testHome();
					drawer[0].testExpanded(true);
				}});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "n26-full")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.dev.pets.PetsLockerScreen(null))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "n26-pets")});
				steps.add(new Object[] {2, (Runnable) () -> {
					net.veloclient.velo.client.gui.store.StoreScreen.showBundles();
					client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
				}});
				steps.add(new Object[] {50, (Runnable) () -> shot(client, "n26-bundles")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
				yield steps;
			}
			// Full Bright check (2026-11-26): night outside and a closed stone box (light 0), off / on, frame sequences for flicker
			// Shader packs (dev, 2026-12-05): every pack of -Dvelo.tourPacks=A,B,... in turn (partial packs allowed), noon and
			// dusk shots after -Dvelo.tourPackTicks (900) ticks each; each switch is logged as TOURPACK <name>.
			case "packrun" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				int wait = Integer.getInteger("velo.tourPackTicks", 900);
				steps.add(new Object[] {0, (Runnable) () -> {
					respawnIfDead(client);
					serverCommands(client, "gamemode spectator @s", "effect clear @s", "weather clear", "time set 6000",
							"gamerule doDaylightCycle false", "gamerule doWeatherCycle false");
					setHudHidden(client, true);
				}});
				for (String pack : System.getProperty("velo.tourPacks", "").split(",")) {
					if (pack.isBlank()) {
						continue;
					}
					steps.add(new Object[] {20, (Runnable) () -> {
						serverCommands(client, "time set 6000");
						ModuleRegistry.get("shader-packs").ifPresent(m -> {
							if (m instanceof net.veloclient.velo.module.Configurable configurable) {
								for (var field : configurable.configFields()) {
									if (field instanceof net.veloclient.velo.module.ConfigField.ToggleField toggle
											&& toggle.label().equals("Run Partial Packs")) {
										toggle.set().accept(true);
									}
								}
							}
							m.setEnabled(true);
						});
						setChoice("shader-packs", "Pack", pack.trim());
						VeloClient.LOGGER.info("TOURPACK {}", pack.trim());
					}});
					steps.add(new Object[] {wait, (Runnable) () -> {
						// below 26.2 the tour can't capture: the session script shoots the screen on this line
						VeloClient.LOGGER.info("TOURSHOT pack-{}-noon", pack.trim());
						shot(client, "pack-" + pack.trim() + "-noon");
					}});
					steps.add(new Object[] {1, (Runnable) () -> serverCommands(client, "time set 12600")});
					steps.add(new Object[] {80, (Runnable) () -> {
						// below 26.2 the tour can't capture: the session script shoots the screen on this line
						VeloClient.LOGGER.info("TOURSHOT pack-{}-dusk", pack.trim());
						shot(client, "pack-" + pack.trim() + "-dusk");
					}});
				}
				steps.add(new Object[] {1, (Runnable) () -> {
					setChoice("shader-packs", "Pack", "None");
					VeloClient.LOGGER.info("TOURPACK end");
				}});
				yield steps;
			}
			case "fullbright" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				Runnable on = () -> ModuleRegistry.get("full-bright").ifPresent(m -> m.setEnabled(true));
				Runnable off = () -> ModuleRegistry.get("full-bright").ifPresent(m -> m.setEnabled(false));
				steps.add(new Object[] {0, (Runnable) () -> {
					respawnIfDead(client);
					off.run();
				}});
				steps.add(new Object[] {20, (Runnable) () -> {
					clearChat(client);
					serverCommands(client, "gamemode creative @a", "effect clear @a", "time set 18000", "weather clear",
							"gamerule doDaylightCycle false", "gamerule advance_time false");
				}});
				steps.add(new Object[] {10, (Runnable) () -> clearChat(client)});
				steps.add(new Object[] {60, (Runnable) () -> shot(client, "fb-night-off")});
				steps.add(new Object[] {1, on});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "fb-night-on")});
				for (int i = 0; i < 8; i++) {
					int n = i;
					steps.add(new Object[] {1, (Runnable) () -> shot(client, "fb-night-seq" + n)});
				}
				steps.add(new Object[] {1, (Runnable) () -> serverCommands(client,
						"execute as @s at @s run fill ~-5 ~-1 ~-5 ~5 ~5 ~5 minecraft:stone hollow")});
				steps.add(new Object[] {60, (Runnable) () -> shot(client, "fb-box-on")});
				for (int i = 0; i < 8; i++) {
					int n = i;
					steps.add(new Object[] {1, (Runnable) () -> shot(client, "fb-box-seq" + n)});
				}
				steps.add(new Object[] {1, off});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "fb-box-off")});
				steps.add(new Object[] {1, on});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "fb-box-on2")});
				steps.add(new Object[] {1, off});
				yield steps;
			}
			// Party voice (2026-12-05): a fake party (VoiceBot talking in front of you behind a team that hides name tags,
			// you muted) - HUD speaking list, the icon above the head, the voice settings tabs, the report.
			case "voice" -> {
				String bot = "7e10c0de0000000000000000000000b7";
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> voiceDemo(client, bot, true)});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "voice-world")});
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.voice.VoiceQuickPanel(0))});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "voice-quick")});
				for (int tab = 0; tab < 3; tab++) {
					int index = tab;
					steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.voice.VoiceSettingsScreen(null).tab(index))});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "voice-settings-" + index)});
				}
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.voice.VoiceReportScreen(null, bot, "VoiceBot"))});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "voice-report")});
				steps.add(new Object[] {0, (Runnable) () -> voiceDemo(client, bot, false)});
				yield steps;
			}
			// what the menu key opens (the glass drawer, 2026-11-24): the panel, then the full menu
			case "rshift" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen())},
					new Object[] {30, (Runnable) () -> shot(client, "rshift")},
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full())},
					new Object[] {40, (Runnable) () -> shot(client, "rshift-full")});
			// Every module that has a live preview, one shot each (to spot empty previews).
			case "allpreviews" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				for (var module : ModuleRegistry.all()) {
					if (net.veloclient.velo.client.gui.window.ModulePreview.kind(module) == net.veloclient.velo.client.gui.window.ModulePreview.Kind.NONE
							|| module instanceof net.veloclient.velo.client.gui.window.ModuleDashboard) {
						continue;
					}
					steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(module,
							new net.veloclient.velo.client.gui.ModMenuScreen()))});
					steps.add(new Object[] {18, (Runnable) () -> shot(client, "pv-" + module.id())});
				}
				yield steps;
			}
			// 2026-11 redesign: module pages with their live previews (HUD element, crosshair, world view, player).
			case "modpages" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				for (String id : System.getProperty("velo.screenshotTour.modules", "fps-counter,custom-crosshair,block-outline,cosmetics-quality,zoom").split(",")) {
					steps.add(new Object[] {2, (Runnable) () -> ModuleRegistry.get(id).ifPresent(m ->
							client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, new net.veloclient.velo.client.gui.ModMenuScreen())))});
					steps.add(new Object[] {35, (Runnable) () -> shot(client, "module-" + id)});
				}
				yield steps;
			}
			// Glass vs Classic (2026-12-03): the same menus in both looks, for the launcher's choice pictures. "ml-<look>-full-matte"
			// is the full menu over black (rect in vibe-log.txt) - cut out for the launcher. Never saves the look (override only).
			case "menulook" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
				for (String look : new String[] {"glass", "classic"}) {
					String p = "ml-" + look + "-";
					steps.add(new Object[] {0, (Runnable) () -> {
						net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look);
						drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full();
						client.setScreen(drawer[0]);
					}});
					steps.add(new Object[] {45, (Runnable) () -> shot(client, p + "full")});
					steps.add(new Object[] {0, (Runnable) () -> System.setProperty("velo.promoMatte", "1")});
					steps.add(new Object[] {12, (Runnable) () -> {
						logPromoRect(client, p + "full-matte", 0);
						shot(client, p + "full-matte");
					}});
					steps.add(new Object[] {0, (Runnable) () -> System.clearProperty("velo.promoMatte")});
					steps.add(new Object[] {0, (Runnable) () -> drawer[0].testModule("keystrokes")});
					steps.add(new Object[] {35, (Runnable) () -> shot(client, p + "module")});
					steps.add(new Object[] {0, (Runnable) () -> {
						drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
						client.setScreen(drawer[0]);
					}});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, p + "panel")});
					steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null))});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, p + "settings")});
					steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, p + "pause")});
				}
				steps.add(new Object[] {0, (Runnable) () -> {
					client.setScreen(null);
					net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(null);
				}});
				yield steps;
			}
			case "rshift-menu" -> List.of(
					new Object[] {0, (Runnable) () -> {
						var menu = new net.veloclient.velo.client.gui.ModMenuScreen();
						client.setScreen(menu);
						menuForTour = menu;
					}},
					new Object[] {20, (Runnable) () -> menuForTour.openMenuForTour()},
					new Object[] {25, (Runnable) () -> shot(client, "rshift-menu")});
			case "stats" -> List.of(
					new Object[] {0, (Runnable) () -> {
						statsForTour = new net.veloclient.velo.client.gui.VeloStatsScreen(null);
						client.setScreen(statsForTour);
					}},
					new Object[] {30, (Runnable) () -> shot(client, "stats-overview")},
					new Object[] {2, (Runnable) () -> statsForTour.showTabForTour(1)},
					new Object[] {15, (Runnable) () -> shot(client, "stats-general")});
			case "keybinds" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.VeloKeybindsScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "keybinds")});
			case "themes" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.ThemeEditorScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "themes")});
			case "worldmap" -> List.of(
					new Object[] {200, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.worldmap.WorldMapScreen(null))},
					new Object[] {40, (Runnable) () -> shot(client, "worldmap-surface")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.worldmap.WorldMapScreen.tourLayer(1)},
					new Object[] {30, (Runnable) () -> shot(client, "worldmap-topography")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.worldmap.WorldMapScreen.tourLayer(2)},
					new Object[] {30, (Runnable) () -> shot(client, "worldmap-biomes")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.worldmap.WorldMapScreen.tourLayer(0)});
			case "advancements" -> List.of(
					new Object[] {0, (Runnable) () -> {
						advForTour = new net.veloclient.velo.client.gui.VeloAdvancementsScreen(null);
						client.setScreen(advForTour);
					}},
					new Object[] {30, (Runnable) () -> shot(client, "advancements")},
					new Object[] {2, (Runnable) () -> advForTour.selectForTour()},
					new Object[] {15, (Runnable) () -> shot(client, "advancements-details")});
			// Run with -Duser.home=<temp> holding test skins, so the real library is never touched.
			case "skins" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.VeloSkinsScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "skins")});
			// Redstone Mode with a schematic locked in place (hologram blocks), then Replace's suggestions.
			// -Dvelo.tourSchematic=<file> picks the schematic (.litematic / .veloschem).
			case "redstone" -> List.of(
					new Object[] {40, (Runnable) () -> {
						aim(client, 35f);
						net.veloclient.velo.client.redstone.RedstoneMode.enter();
						String file = System.getProperty("velo.tourSchematic");
						if (file != null) {
							net.veloclient.velo.client.redstone.SchematicIO.loadToClipboard(java.nio.file.Path.of(file));
						}
					}},
					new Object[] {60, (Runnable) () -> {
						var p = net.veloclient.velo.client.redstone.Placements.following();
						if (p != null) {
							// Put it ahead of the player, its front facing the camera, and look at it.
							double[] eye = net.veloclient.velo.client.redstone.RmWorld.eyeAndLook();
							int[] feet = net.veloclient.velo.client.redstone.RmWorld.playerBlock();
							var v = p.view();
							double len = Math.max(1e-3, Math.hypot(eye[3], eye[5]));
							double cx = eye[0] + eye[3] / len * (v.sz / 2.0 + 18);
							double cz = eye[2] + eye[5] / len * (v.sz / 2.0 + 18);
							p.x = (int) Math.floor(cx - v.sx / 2.0);
							p.z = (int) Math.floor(cz - v.sz / 2.0);
							p.y = feet[1];
							p.locked = true;
						}
						aim(client, 8f);
					}},
					new Object[] {40, (Runnable) () -> shot(client, "redstone-hologram")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.redstone.ReplaceScreen())},
					new Object[] {25, (Runnable) () -> typeForTour(client, "redst")},
					new Object[] {20, (Runnable) () -> shot(client, "redstone-replace")},
					new Object[] {2, (Runnable) () -> ModuleRegistry.get("phantom")
							.ifPresent(m -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, null)))},
					new Object[] {25, (Runnable) () -> shot(client, "module-phantom")},
					new Object[] {2, (Runnable) () -> ModuleRegistry.get("fly-speed")
							.ifPresent(m -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, null)))},
					new Object[] {25, (Runnable) () -> shot(client, "module-flyspeed")});
			case "store" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null))},
					new Object[] {60, (Runnable) () -> shot(client, "store-featured")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.cosmetics.wings.WingsManager.type(System.getProperty("velo.tourWings", "phoenix")).ifPresent(type ->
							client.setScreen(new net.veloclient.velo.client.gui.store.WingDetailScreen(null, type)))},
					new Object[] {60, (Runnable) () -> shot(client, "store-wing")});
			case "storefull" -> List.of(
					new Object[] {0, (Runnable) () -> {
						storeForTour = new net.veloclient.velo.client.gui.store.StoreScreen(null);
						client.setScreen(storeForTour);
					}},
					new Object[] {60, (Runnable) () -> shot(client, "store-featured")},
					new Object[] {2, (Runnable) () -> storeForTour.scrollForTour(-8)},
					new Object[] {30, (Runnable) () -> shot(client, "store-featured-scrolled")},
					new Object[] {2, (Runnable) () -> storeForTour.scrollForTour(-30)},
					new Object[] {30, (Runnable) () -> shot(client, "store-featured-bottom")},
					new Object[] {2, (Runnable) () -> {
						net.veloclient.velo.client.gui.store.StoreScreen.showBundles();
						storeForTour = new net.veloclient.velo.client.gui.store.StoreScreen(null);
						client.setScreen(storeForTour);
					}},
					new Object[] {30, (Runnable) () -> shot(client, "store-bundles")},
					new Object[] {2, (Runnable) () -> storeForTour.openFirstBundleForTour()},
					new Object[] {40, (Runnable) () -> shot(client, "store-bundle")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.store.OwnerScreen(null))},
					new Object[] {40, (Runnable) () -> shot(client, "owner")});
			case "auras" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.gui.store.StoreScreen.showAuras();
					client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
				}});
				steps.add(new Object[] {60, (Runnable) () -> shot(client, "store-auras")});
				for (String id : net.veloclient.velo.client.cosmetics.aura.AuraManager.IDS) {
					steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.cosmetics.aura.AuraManager.type(id).ifPresent(type ->
							client.setScreen(new net.veloclient.velo.client.gui.store.AuraDetailScreen(null, type)))});
					steps.add(new Object[] {50, (Runnable) () -> shot(client, "aura-" + id)});
				}
				yield steps;
			}
			case "killfx" -> {
				// The Store's Kill FX tab, a few effect pages, then each effect played for real in front of you.
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.gui.store.StoreScreen.showKillFx();
					client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
				}});
				steps.add(new Object[] {60, (Runnable) () -> shot(client, "store-killfx")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null,
						net.veloclient.velo.client.gui.CapeEquipScreen.KILLFX_TAB))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "locker-killfx")});
				for (String id : List.of("orbital", "phoenix", "grave")) {
					steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.cosmetics.killfx.KillFxManager.type(id).ifPresent(type ->
							client.setScreen(new net.veloclient.velo.client.gui.store.KillFxDetailScreen(null, type)))});
					steps.add(new Object[] {25, (Runnable) () -> shot(client, "killfx-page-" + id)});
				}
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
				String only = System.getProperty("velo.tourKillFx", "");
				for (String id : net.veloclient.velo.client.cosmetics.killfx.KillFxManager.IDS) {
					if (!only.isEmpty() && !List.of(only.split(",")).contains(id)) {
						continue;
					}
					steps.add(new Object[] {20, (Runnable) () -> {
						var player = net.veloclient.velo.client.pvp.PvpCompat.localPlayer();
						float yaw = (float) Math.toRadians(net.veloclient.velo.client.pvp.PvpCompat.cameraRotation()[0]);
						double x = net.veloclient.velo.client.pvp.PvpCompat.x(player) - Math.sin(yaw) * 6;
						double z = net.veloclient.velo.client.pvp.PvpCompat.z(player) + Math.cos(yaw) * 6;
						net.veloclient.velo.client.cosmetics.killfx.KillFxManager.play(id, x, net.veloclient.velo.client.pvp.PvpCompat.y(player), z, false);
					}});
					steps.add(new Object[] {8, (Runnable) () -> shot(client, "killfx-" + id + "-a")});
					steps.add(new Object[] {12, (Runnable) () -> shot(client, "killfx-" + id + "-b")});
				}
				yield steps;
			}
			case "title" -> {
				// The title panorama + theme editor (accent buttons) for every preset. setActive saves
				// theme.json, so run this with -Duser.home=<temp>.
				List<Object[]> steps = new java.util.ArrayList<>();
				for (String theme : net.veloclient.velo.client.theme.ThemePresets.all().keySet()) {
					String slug = theme.toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
					steps.add(new Object[] {2, (Runnable) () -> {
						net.veloclient.velo.client.theme.ThemeManager.setActive(net.veloclient.velo.client.theme.ThemePresets.all().get(theme));
						client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
					}});
					steps.add(new Object[] {45, (Runnable) () -> shot(client, "title-" + slug)});
					steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.ThemeEditorScreen(null))});
					steps.add(new Object[] {25, (Runnable) () -> shot(client, "themes-" + slug)});
				}
				yield steps;
			}
			// Essential's own screens, for the check of it on Velo's Vulkan renderer
			case "essential" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))});
				steps.add(new Object[] {80, (Runnable) () -> shot(client, "essential-pause")});
				steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.TitleScreen())});
				steps.add(new Object[] {80, (Runnable) () -> shot(client, "essential-title")});
				for (String essential : new String[] {"gui.screenshot.components.ScreenshotBrowser",
						"gui.wardrobe.Wardrobe", "gui.friends.SocialMenu"}) {
					String slug = essential.substring(essential.lastIndexOf('.') + 1);
					steps.add(new Object[] {2, (Runnable) () -> {
						try {
							Class<?> type = Class.forName("gg.essential." + essential);
							Object screen = type.getConstructor().newInstance();
							client.setScreen((net.minecraft.client.gui.screen.Screen) screen);
						} catch (Throwable t) {
							VeloClient.LOGGER.warn("Essential screen {} didn't open", slug, t);
						}
					}});
					steps.add(new Object[] {80, (Runnable) () -> shot(client, "essential-" + slug)});
				}
				yield steps;
			}
			// Iris with a pack chosen but off, then on, then off: Velo's speedups have to step aside and come back
			case "irispack" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {100, (Runnable) () -> shot(client, "iris-off")});
				for (boolean on : new boolean[] {true, false}) {
					steps.add(new Object[] {2, (Runnable) () -> {
						try {
							Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
							Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
							Class.forName("net.irisshaders.iris.api.v0.IrisApiConfig").getMethod("setShadersEnabledAndApply", boolean.class)
									.invoke(config, on);
							VeloClient.LOGGER.info("Iris pack {}", on ? "on" : "off");
						} catch (Throwable t) {
							VeloClient.LOGGER.warn("Couldn't switch the Iris pack", t);
						}
					}});
					steps.add(new Object[] {300, (Runnable) () -> shot(client, on ? "iris-on" : "iris-off-again")});
				}
				yield steps;
			}
			case "replace" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.redstone.ReplaceScreen())},
					new Object[] {30, (Runnable) () -> shot(client, "replace")});
			case "capes" -> {
				// -Dvelo.tourCapes=cape_a,cape_b: each cape's Store page (its art downloaded first).
				List<Object[]> steps = new java.util.ArrayList<>();
				String[] ids = System.getProperty("velo.tourCapes", "").split(",");
				steps.add(new Object[] {0, (Runnable) () -> net.veloclient.velo.client.cosmetics.CosmeticsCatalog.refresh(true)});
				steps.add(new Object[] {60, (Runnable) () -> {
					for (String id : ids) {
						net.veloclient.velo.client.store.StoreCatalog.byId(id).ifPresent(net.veloclient.velo.client.store.StoreAssets::ready);
					}
				}});
				for (String id : ids) {
					steps.add(new Object[] {60, (Runnable) () -> net.veloclient.velo.client.store.StoreCatalog.byId(id).ifPresent(item ->
							client.setScreen(new net.veloclient.velo.client.gui.store.StoreItemDetailScreen(null, item)))});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "cape-" + id)});
				}
				yield steps;
			}
			case "plus" -> List.of(
					new Object[] {0, (Runnable) () -> {
						net.veloclient.velo.client.gui.store.StoreScreen.showPlus();
						client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
					}},
					new Object[] {40, (Runnable) () -> shot(client, "store-plus")});
			case "emoji" -> List.of(
					new Object[] {0, (Runnable) () -> emojiChat(client)},
					new Object[] {10, (Runnable) () -> {
						//? if <26.1 {
						client.setScreen(new net.minecraft.client.gui.screen.ChatScreen(":fi", false));
						//?} else {
						/*client.setScreen(new net.minecraft.client.gui.screens.ChatScreen(":fi", false));
						*///?}
					}},
					new Object[] {25, (Runnable) () -> shot(client, "emoji-chat")});
			case "worlds" -> {
				var worlds = new net.veloclient.velo.client.gui.WorldHostScreen(null);
				yield List.of(
						new Object[] {0, (Runnable) () -> client.setScreen(worlds)},
						new Object[] {50, (Runnable) () -> shot(client, "worlds-discover")},
						new Object[] {2, (Runnable) () -> worlds.tourTab(1)},
						new Object[] {30, (Runnable) () -> shot(client, "worlds-host")});
			}
			case "profiles" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.ProfileScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "profiles")});
			case "emotewheel" -> List.of(
					new Object[] {0, (Runnable) () -> net.veloclient.velo.module.ModuleRegistry.get("emotes").ifPresent(m -> client.setScreen(
							new net.veloclient.velo.client.gui.EmoteWheelScreen((net.veloclient.velo.client.modules.cosmetics.EmotesModule) m,
									net.veloclient.velo.client.util.Keys.B)))},
					new Object[] {30, (Runnable) () -> shot(client, "emotewheel")});
			case "theme" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.glass.ThemeScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "theme")});
			case "cloud" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.CloudSyncScreen(null))},
					new Object[] {60, (Runnable) () -> shot(client, "cloud")});
			case "clips" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.media.MediaScreen(null))},
					new Object[] {40, (Runnable) () -> shot(client, "clips")});
			case "friends" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.FriendsScreen())},
					new Object[] {30, (Runnable) () -> shot(client, "friends")});
			// Party UI (2026-12-05): a demo party (you lead; one in game, one offline, one invited) on the Friends screen's
			// party page and on the pause menu's people card
			case "party" -> List.of(
					new Object[] {0, (Runnable) () -> {
						loadDemoParty(client);
						net.veloclient.velo.client.gui.FriendsScreen.openParty();
					}},
					new Object[] {30, (Runnable) () -> shot(client, "party")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
					new Object[] {40, (Runnable) () -> shot(client, "pause-people-" + sizeTag())});
			case "locker" -> List.of(
					new Object[] {0, (Runnable) () -> {
						lockerForTour = new net.veloclient.velo.client.gui.CapeEquipScreen(null);
						client.setScreen(lockerForTour);
					}},
					new Object[] {40, (Runnable) () -> shot(client, "locker")},
					new Object[] {2, (Runnable) () -> lockerForTour.showTabForTour(1)},
					// -Dvelo.tourWings=<id>: those wings on the preview (two shots: they move).
					new Object[] {2, (Runnable) () -> {
						String wings = System.getProperty("velo.tourWings");
						if (wings != null) {
							net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wings);
						}
					}},
					new Object[] {40, (Runnable) () -> shot(client, "locker-wings")},
					new Object[] {12, (Runnable) () -> shot(client, "locker-wings-later")});
			case "storecapes" -> List.of(
					new Object[] {0, (Runnable) () -> {
						net.veloclient.velo.client.gui.store.StoreScreen.showCapes();
						client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
					}},
					new Object[] {60, (Runnable) () -> shot(client, "store-capes")});
			// 2026-11-15 fixes in one run: primed TNT with Turbo's block model memo, Color Grading, Motion Blur while turning.
			case "postfx" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					client.setScreen(null);
					net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo = true;
					postfxCommand(client, "execute as @p at @p run summon tnt ^ ^1 ^4 {fuse:1200}");
					postfxCommand(client, "execute as @p at @p run summon falling_block ^2 ^3 ^5 {BlockState:{Name:\"minecraft:gold_block\"},NoGravity:1b,Time:-2000}");
				}});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "postfx-tnt")});
				steps.add(new Object[] {0, (Runnable) () -> ModuleRegistry.get("color-grading").ifPresent(m -> m.setEnabled(true))});
				steps.add(new Object[] {25, (Runnable) () -> shot(client, "postfx-grade")});
				steps.add(new Object[] {0, (Runnable) () -> {
					ModuleRegistry.get("color-grading").ifPresent(m -> m.setEnabled(false));
					ModuleRegistry.get("motion-blur").ifPresent(m -> m.setEnabled(true));
				}});
				for (int i = 0; i < 24; i++) {
					steps.add(new Object[] {1, (Runnable) () -> postfxTurn(client, 9f)});
				}
				steps.add(new Object[] {0, (Runnable) () -> shot(client, "postfx-motion")});
				steps.add(new Object[] {20, (Runnable) () -> shot(client, "postfx-motion-still")});
				steps.add(new Object[] {0, (Runnable) () -> ModuleRegistry.get("motion-blur").ifPresent(m -> m.setEnabled(false))});
				yield steps;
			}
			// Spike hunt (2026-11-15: "frame drops for a split second when looking at chests"): a ring of containers, then
			// look away and back at them every 20 ticks while JFR records blocking events on the render thread.
			case "chestlook" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					client.setScreen(null);
					postfxCommand(client, "execute as @p at @p run fill ^-3 ^ ^3 ^3 ^ ^3 chest");
					postfxCommand(client, "execute as @p at @p run fill ^-3 ^1 ^3 ^3 ^1 ^3 barrel");
					postfxCommand(client, "execute as @p at @p run setblock ^ ^ ^2 ender_chest");
					postfxCommand(client, "execute as @p at @p run setblock ^1 ^ ^2 trapped_chest");
					postfxCommand(client, "execute as @p at @p run setblock ^-1 ^ ^2 shulker_box");
				}});
				for (int round = 0; round < 12; round++) {
					steps.add(new Object[] {20, (Runnable) () -> postfxTurn(client, 180f)});
					steps.add(new Object[] {20, (Runnable) () -> postfxTurn(client, 180f)});
					for (int k = 0; k < 6; k++) {
						steps.add(new Object[] {2, (Runnable) () -> postfxTurn(client, 4f)});
					}
					for (int k = 0; k < 6; k++) {
						steps.add(new Object[] {2, (Runnable) () -> postfxTurn(client, -4f)});
					}
				}
				steps.add(new Object[] {0, (Runnable) () -> shot(client, "chestlook")});
				yield steps;
			}
			case "youtube" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.youtube.YouTubeOverlay.devSource(0);
					client.setScreen(new net.veloclient.velo.client.youtube.YouTubeScreen());
				}});
				steps.add(new Object[] {5, (Runnable) () -> net.veloclient.velo.client.youtube.YouTubeOverlay.search("minecraft pvp montage")});
				steps.add(new Object[] {160, (Runnable) () -> shot(client, "youtube-search")});
				steps.add(new Object[] {0, (Runnable) () -> net.veloclient.velo.client.youtube.YouTubeOverlay.play("j3LsnE155C4", null, null)});
				steps.add(new Object[] {260, (Runnable) () -> shot(client, "youtube-window")});
				steps.add(new Object[] {0, (Runnable) net.veloclient.velo.client.youtube.YouTubeOverlay::togglePause});
				steps.add(new Object[] {12, (Runnable) () -> shot(client, "youtube-paused")});
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.youtube.YouTubeOverlay.togglePause();
					net.veloclient.velo.client.youtube.YouTubeOverlay.search("velo client");
				}});
				steps.add(new Object[] {120, (Runnable) () -> shot(client, "youtube-panel")});
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(null)});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "youtube-pip")});
				steps.add(new Object[] {0, (Runnable) () -> {
					client.setScreen(new net.veloclient.velo.client.youtube.YouTubeScreen());
					net.veloclient.velo.client.youtube.YouTubeOverlay.devSource(3);
					net.veloclient.velo.client.youtube.YouTubeOverlay.stop();
				}});
				steps.add(new Object[] {20, (Runnable) () -> shot(client, "youtube-files")});
				steps.add(new Object[] {0, (Runnable) net.veloclient.velo.client.youtube.YouTubeOverlay::devShorts});
				steps.add(new Object[] {320, (Runnable) () -> shot(client, "youtube-shorts")});
				yield steps;
			}
			// Real-game layers for the welcome guide and module previews (2026-12-15): the same camera with and without each
			// thing (shield, mount, minimap, Fullbright in a cave, FOV 110), composited into textures by a script afterwards.
			case "guideshots" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					respawnIfDead(client);
					ModuleRegistry.get("full-bright").ifPresent(m -> m.setEnabled(false));
					ModuleRegistry.get("minimap").ifPresent(m -> m.setEnabled(false));
					// vanilla looks only: no shield tint, no coloured hotbar
					ModuleRegistry.get("shield-indicator").ifPresent(m -> m.setEnabled(false));
					ModuleRegistry.get("hotbar").ifPresent(m -> m.setEnabled(false));
					ModuleRegistry.get("gpu-utilization").ifPresent(m -> m.setEnabled(false));
					net.veloclient.velo.client.modules.performance.FovModule.setFieldOfView(70);
					serverCommands(client, "gamerule sendCommandFeedback false", "gamerule send_command_feedback false", "gamemode creative @s", "effect clear @s", "time set 6000", "weather clear",
							"gamerule doDaylightCycle false", "gamerule advance_time false", "clear @s",
							"spreadplayers 0 0 200 2000 false @s");
				}});
				steps.add(new Object[] {40, (Runnable) () -> serverCommands(client,
						"execute at @s if block ~ ~-1 ~ minecraft:water run setblock ~ ~-1 ~ minecraft:barrier",
						"execute at @s if block ~ ~ ~ minecraft:water run tp @s ~ ~1 ~")});
				steps.add(new Object[] {200, (Runnable) () -> shot(client, "gs-probe")});
				String[] yaws = {"0"};
				for (String yaw : yaws) {
					String y = "y" + yaw;
					steps.add(new Object[] {20, (Runnable) () -> {
						clearChat(client);
						serverCommands(client, "execute at @s run tp @s ~ ~ ~ " + yaw + " 6");
						hideHud(client, true);
					}});
					steps.add(new Object[] {50, (Runnable) () -> shot(client, "gs-world-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> net.veloclient.velo.client.modules.performance.FovModule.setFieldOfView(110)});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "gs-fov110-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> {
						net.veloclient.velo.client.modules.performance.FovModule.setFieldOfView(70);
						hideHud(client, false);
					}});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "gs-hud-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "item replace entity @s weapon.offhand with minecraft:shield")});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "gs-shield-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> {
						serverCommands(client, "item replace entity @s weapon.offhand with minecraft:air");
						setChoice("minimap", "Shape", "Square");
						ModuleRegistry.get("minimap").ifPresent(m -> m.setEnabled(true));
					}});
					steps.add(new Object[] {60, (Runnable) () -> shot(client, "gs-mapsq-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> setChoice("minimap", "Shape", "Round")});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "gs-mapround-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("minimap").ifPresent(m -> m.setEnabled(false));
						hideHud(client, true);
						serverCommands(client, "execute at @s run summon minecraft:horse ~ ~ ~ {NoAI:1b,Tame:1b,Variant:2,Rotation:[" + yaw + "f,0f]}",
								"ride @s mount @e[type=minecraft:horse,limit=1,sort=nearest]");
					}});
					steps.add(new Object[] {10, (Runnable) () -> serverCommands(client, "rotate @s " + yaw + " 6")});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "gs-ride-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "effect give @e[type=minecraft:horse] minecraft:invisibility infinite 0 true")});
					steps.add(new Object[] {20, (Runnable) () -> shot(client, "gs-rideoff-" + y)});
					steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "ride @s dismount", "kill @e[type=minecraft:horse]", "execute at @s run tp @s ~ ~1 ~")});
				}
				// a closed pocket deep in the stone: pitch black without Fullbright
				steps.add(new Object[] {20, (Runnable) () -> serverCommands(client, "execute at @s run tp @s ~ -30 ~ 0 4",
						"execute at @s run fill ~-5 -32 ~-5 ~5 -25 ~11 minecraft:deepslate replace minecraft:lava", "execute at @s run fill ~-3 -30 ~-3 ~3 -27 ~9 minecraft:air")});
				steps.add(new Object[] {80, (Runnable) () -> shot(client, "gs-cave-dark")});
				steps.add(new Object[] {0, (Runnable) () -> ModuleRegistry.get("full-bright").ifPresent(m -> m.setEnabled(true))});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "gs-cave-lit")});
				steps.add(new Object[] {0, (Runnable) () -> {
					ModuleRegistry.get("full-bright").ifPresent(m -> m.setEnabled(false));
					hideHud(client, false);
				}});
				yield steps;
			}
			// Server text displays stacked at one spot (2026-12-15 flicker report): with Turbo they freeze and get handed back
			// to vanilla every ~2 s - frames across several refreshes must all show the same one on top.
			case "textflicker" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					hideHud(client, true);
					serverCommands(client, "gamerule sendCommandFeedback false", "gamerule send_command_feedback false", "time set 6000",
							"execute at @s run tp @s ~ ~ ~ 0 0", "kill @e[type=minecraft:text_display]");
				}});
				steps.add(new Object[] {10, (Runnable) () -> {
					String[] texts = {"\"AAAAAAAA\"", "\"BBBBBBBB\"", "\"CCCCCCCC\""};
					String[] colors = {"-16776961", "-65536", "-16711936"};
					String[] cmds = new String[3];
					for (int i = 0; i < 3; i++) {
						cmds[i] = "execute at @s run summon minecraft:text_display ~ ~1.6 ~3 {billboard:\"fixed\",Rotation:[180f,0f],text:" + texts[i]
								+ ",background:" + colors[i] + ",transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[3f,3f,3f]}}";
					}
					serverCommands(client, cmds);
				}});
				for (int i = 0; i < 80; i++) {
					int n = i;
					steps.add(new Object[] {n == 0 ? 100 : 3, (Runnable) () -> shot(client, String.format("tf-%02d", n))});
				}
				steps.add(new Object[] {0, (Runnable) () -> {
					serverCommands(client, "kill @e[type=minecraft:text_display]");
					hideHud(client, false);
				}});
				yield steps;
			}
			case "lyricsworld" -> {
				// every Lyrics preset in the world, no HUD and no Studio (clean comparison shots)
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					//? if <26.1 {
					client.options.hudHidden = true;
					//?} else if <26.2 {
					/*client.options.hideGui = true;
					*///?} else {
					/*if (!client.gui.hud.isHidden()) {
						client.gui.hud.toggle();
					}
					*///?}
				}});
				int n = 0;
				for (String preset : List.copyOf(net.veloclient.velo.client.lyrics.LyricsStyle.PRESETS.keySet())) {
					String shotName = "lw-" + preset.toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
					steps.add(new Object[] {n == 0 ? 60 : 0, (Runnable) () -> net.veloclient.velo.client.lyrics.LyricsModule.applyPreset(preset)});
					steps.add(new Object[] {50, (Runnable) () -> shot(client, shotName)});
					n++;
				}
				yield steps;
			}
			case "lyrics" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.lyrics.LyricsModule.applyPreset("Concert Sky");
					net.veloclient.velo.client.lyrics.LyricsModule.openStudio();
				}});
				int n = 0;
				for (String preset : List.copyOf(net.veloclient.velo.client.lyrics.LyricsStyle.PRESETS.keySet())) {
					String shotName = "lyrics-" + preset.toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
					steps.add(new Object[] {n == 0 ? 60 : 0, (Runnable) () -> net.veloclient.velo.client.lyrics.LyricsModule.applyPreset(preset)});
					steps.add(new Object[] {38, (Runnable) () -> shot(client, shotName + "-a")});
					steps.add(new Object[] {9, (Runnable) () -> shot(client, shotName + "-b")});
					n++;
				}
				yield steps;
			}
			case "post141" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.lyrics.LyricsModule.applyPreset("Concert Sky");
					net.veloclient.velo.client.lyrics.LyricsModule.openStudio();
				}});
				int idx = 0;
				for (String preset : List.of("Concert Sky", "Neon Night", "Comic", "Aurora", "Spotlight")) {
					String file = "post-lyrics-" + preset.toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
					steps.add(new Object[] {idx == 0 ? 60 : 0, (Runnable) () -> net.veloclient.velo.client.lyrics.LyricsModule.applyPreset(preset)});
					steps.add(new Object[] {44, (Runnable) () -> shot(client, file)});
					idx++;
				}
				steps.add(new Object[] {0, (Runnable) () -> {
					client.setScreen(null);
					for (String id : List.of("mini-player", "inventory-hud", "module-list", "server-display", "custom-text", "fps-counter", "keystrokes")) {
						ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
					}
				}});
				steps.add(new Object[] {50, (Runnable) () -> shot(client, "post-hud")});
				yield steps;
			}
			case "shorts" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.youtube.YouTubeScreen())});
				steps.add(new Object[] {5, (Runnable) net.veloclient.velo.client.youtube.YouTubeOverlay::devShorts});
				steps.add(new Object[] {320, (Runnable) () -> shot(client, "shorts-1")});
				steps.add(new Object[] {0, (Runnable) () -> net.veloclient.velo.client.youtube.YouTubeOverlay.flick(1)});
				steps.add(new Object[] {240, (Runnable) () -> shot(client, "shorts-2")});
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(null)});
				steps.add(new Object[] {40, (Runnable) () -> shot(client, "shorts-pip")});
				yield steps;
			}
			case "lyricsglow" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.lyrics.LyricsModule.applyPreset("Neon Night");
					net.veloclient.velo.client.lyrics.LyricsModule.openStudio();
				}});
				steps.add(new Object[] {60, (Runnable) () -> net.veloclient.velo.client.lyrics.LyricsModule.editForTour(s -> {
					s.glowSize = 3;
					s.glowStrength = 2.5;
				})});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "glow-neon-max")});
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.lyrics.LyricsModule.applyPreset("Concert Sky");
					net.veloclient.velo.client.lyrics.LyricsModule.editForTour(s -> {
						s.glowSize = 3;
						s.glowStrength = 2.5;
						s.showPrevious = true;
					});
				}});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "glow-sky-max")});
				steps.add(new Object[] {0, (Runnable) () -> {
					net.veloclient.velo.client.lyrics.LyricsModule.applyPreset("Spotlight");
					net.veloclient.velo.client.lyrics.LyricsModule.editForTour(s -> {
						s.glowSize = 3;
						s.glowStrength = 2.5;
						s.showNext = true;
						s.showPrevious = true;
					});
				}});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "glow-2d-max")});
				yield steps;
			}
			case "loading" -> List.of(
					// the startup loading screen's drawing (Customize: background, logo, caption, bar) in a normal frame -
					// the real startup overlay isn't in the target the tour captures
					new Object[] {0, (Runnable) () -> client.setScreen(new LoadingPreviewScreen())},
					new Object[] {20, (Runnable) () -> shot(client, "loading")});
			// Velo server list + skinned dialogs (2026-11-28): multiplayer (pings need a few seconds), worlds, a confirmation
			case "servers" -> {
				//? if <26.1 {
				net.minecraft.client.gui.screen.Screen title = new net.minecraft.client.gui.screen.TitleScreen();
				yield List.of(
						new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(title))},
						new Object[] {120, (Runnable) () -> shot(client, "servers")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.world.SelectWorldScreen(title))},
						new Object[] {40, (Runnable) () -> shot(client, "worlds")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.ConfirmScreen(b -> client.setScreen(title),
								net.minecraft.text.Text.literal("Delete this server?"), net.minecraft.text.Text.literal("'LuckySMP' will be lost forever! (A long time!)")))},
						new Object[] {30, (Runnable) () -> shot(client, "confirm")},
						//? if >=1.21.10 {
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.AddServerScreen(title,
								net.minecraft.text.Text.literal("Edit Server Info"), b -> client.setScreen(title),
								new net.minecraft.client.network.ServerInfo("LuckySMP", "luckysmp.net", net.minecraft.client.network.ServerInfo.ServerType.OTHER)))},
						//?} else {
						/*new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.AddServerScreen(title,
								b -> client.setScreen(title),
								new net.minecraft.client.network.ServerInfo("LuckySMP", "luckysmp.net", net.minecraft.client.network.ServerInfo.ServerType.OTHER)))},
						*///?}
						new Object[] {100, (Runnable) () -> shot(client, "addserver")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen(title, b -> client.setScreen(title),
								new net.minecraft.client.network.ServerInfo("", "", net.minecraft.client.network.ServerInfo.ServerType.OTHER)))},
						new Object[] {2, (Runnable) () -> typeDirect(client, "luckysmp.net")},
						new Object[] {100, (Runnable) () -> shot(client, "directconnect")},
						new Object[] {2, (Runnable) () -> typeDirect(client, "nosuchhost.invalid")},
						new Object[] {60, (Runnable) () -> shot(client, "directconnect-unknown")},
						new Object[] {2, (Runnable) () -> typeDirect(client, "")},
						new Object[] {10, (Runnable) () -> shot(client, "directconnect-empty")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(title))},
						new Object[] {100, (Runnable) () -> addTestLan()},
						new Object[] {10, (Runnable) () -> clickFirstCard(client)},
						new Object[] {10, (Runnable) () -> {
							logServers("selected");
							shot(client, "servers-selected");
						}},
						new Object[] {2, (Runnable) () -> clickButton(client, "Add Server")},
						new Object[] {20, (Runnable) () -> clickButton(client, "Cancel")},
						new Object[] {30, (Runnable) () -> {
							logServers("back from add server");
							shot(client, "servers-back");
						}});
				//?} else {
				/*net.minecraft.client.gui.screens.Screen title = new net.minecraft.client.gui.screens.TitleScreen();
				yield List.of(
						new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(title))},
						new Object[] {120, (Runnable) () -> shot(client, "servers")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(title))},
						new Object[] {40, (Runnable) () -> shot(client, "worlds")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(b -> client.setScreen(title),
								net.minecraft.network.chat.Component.literal("Delete this server?"), net.minecraft.network.chat.Component.literal("'LuckySMP' will be lost forever! (A long time!)")))},
						new Object[] {30, (Runnable) () -> shot(client, "confirm")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.ManageServerScreen(title,
								net.minecraft.network.chat.Component.literal("Edit Server Info"), b -> client.setScreen(title),
								new net.minecraft.client.multiplayer.ServerData("LuckySMP", "luckysmp.net", net.minecraft.client.multiplayer.ServerData.Type.OTHER)))},
						new Object[] {100, (Runnable) () -> shot(client, "addserver")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.DirectJoinServerScreen(title, b -> client.setScreen(title),
								new net.minecraft.client.multiplayer.ServerData("", "", net.minecraft.client.multiplayer.ServerData.Type.OTHER)))},
						new Object[] {2, (Runnable) () -> typeDirect(client, "luckysmp.net")},
						new Object[] {100, (Runnable) () -> shot(client, "directconnect")},
						new Object[] {2, (Runnable) () -> typeDirect(client, "nosuchhost.invalid")},
						new Object[] {60, (Runnable) () -> shot(client, "directconnect-unknown")},
						new Object[] {2, (Runnable) () -> typeDirect(client, "")},
						new Object[] {10, (Runnable) () -> shot(client, "directconnect-empty")},
						new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(title))},
						new Object[] {100, (Runnable) () -> addTestLan()},
						new Object[] {10, (Runnable) () -> clickFirstCard(client)},
						new Object[] {10, (Runnable) () -> {
							logServers("selected");
							shot(client, "servers-selected");
						}},
						new Object[] {2, (Runnable) () -> clickButton(client, "Add Server")},
						new Object[] {20, (Runnable) () -> clickButton(client, "Cancel")},
						new Object[] {30, (Runnable) () -> {
							logServers("back from add server");
							shot(client, "servers-back");
						}});
				*///?}
			}
			// wings against armor (2026-11-29): each of -Dvelo.tourWings=a,b on you, from behind and from the side
			// Hats over helmets (2026-12-01): head bodywear on an iron helmet, a pumpkin, a skull, a turtle shell, front + side.
			case "hatfit" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					serverCommands(client, "time set 6000", "weather clear", "setblock ~ 149 ~ barrier", "tp @s ~ 150 ~ 0 0",
							"item replace entity @s armor.chest with minecraft:air", "item replace entity @s weapon.mainhand with minecraft:air");
					ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
					setHudHidden(client, true);
					client.setScreen(null);
				}});
				String[][] looks = {{"santa_hat", "air"}, {"santa_hat", "iron_helmet"}, {"beanie", "iron_helmet"}, {"crown", "iron_helmet"},
						{"cat_ears", "iron_helmet"}, {"santa_hat", "carved_pumpkin"}, {"santa_hat", "skeleton_skull"}, {"top_hat", "turtle_helmet"}};
				for (int n = 0; n < looks.length; n++) {
					String[] look = looks[n];
					steps.add(new Object[] {10, (Runnable) () -> {
						serverCommands(client, "item replace entity @s armor.head with minecraft:" + look[1]);
						net.veloclient.velo.client.cosmetics.wear.WearManager.clearPreview();
						String slot = net.veloclient.velo.client.cosmetics.wear.WearManager.type(look[0]).map(t -> t.slot()).orElse("head");
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("head", null);
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("ears", null);
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("face", null);
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview(slot, look[0]);
						net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 0f, 2.2);
					}});
					steps.add(new Object[] {n == 0 ? 160 : 50, (Runnable) () -> shot(client, "hatfit-" + look[0] + "-" + look[1] + "-front")});
					steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 90f, 2.2)});
					steps.add(new Object[] {25, (Runnable) () -> shot(client, "hatfit-" + look[0] + "-" + look[1] + "-side")});
				}
				steps.add(new Object[] {2, (Runnable) () -> {
					net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
					net.veloclient.velo.client.cosmetics.wear.WearManager.clearPreview();
				}});
				yield steps;
			}
			// Redstone Mode pasting by command (run with -Dvelo.rmCommandPaste=true): a small redstone build is copied and
			// pasted by /setblock + /fill against the integrated server (opened to LAN with cheats), compared, then undone.
			case "cmdpaste" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				int[] base = new int[3];
				steps.add(new Object[] {0, (Runnable) () -> {
					int[] feet = net.veloclient.velo.client.redstone.RmWorld.playerBlock();
					base[0] = feet[0] + 3;
					base[1] = 150;
					base[2] = feet[2] + 4;
					int x = base[0];
					int y = base[1];
					int z = base[2];
					//? if >=26.2 && <26.3 {
					/*var server = client.getSingleplayerServer();
					if (server != null) {
						server.execute(() -> server.publishServer(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN,
								net.minecraft.world.level.GameType.CREATIVE, true, net.minecraft.util.HttpUtil.getAvailablePort()));
					}
					*///?} else if >=26.3 {
					/*var server = client.getSingleplayerServer();
					if (server != null) {
						server.execute(() -> server.publishServer(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN, true,
								net.minecraft.util.HttpUtil.getAvailablePort()));
					}
					*///?}
					String p = " ";
					serverCommands(client, "time set 6000", "weather clear", "gamemode creative @s",
							"fill " + (x - 2) + " " + (y - 2) + " " + (z - 8) + " " + (x + 8) + " " + (y + 3) + " " + (z + 26) + " air",
							"kill @e[type=!player,x=" + (x - 2) + ",y=" + (y - 2) + ",z=" + (z - 8) + ",dx=12,dy=6,dz=36]",
							"setblock " + (x + 3) + " " + (y + 2) + " " + (z - 7) + " barrier",
							"tp @s " + (x + 3) + " " + (y + 3) + " " + (z - 7) + " 0 35",
							"fill " + x + p + (y - 1) + p + z + p + (x + 6) + p + (y - 1) + p + (z + 4) + " stone",
							"setblock " + x + p + y + p + z + " lever[face=floor,facing=east,powered=true]",
							"fill " + (x + 1) + p + y + p + z + p + (x + 3) + p + y + p + z + " redstone_wire[east=side,west=side]",
							"setblock " + (x + 4) + p + y + p + z + " repeater[facing=west,delay=2]",
							"setblock " + (x + 5) + p + y + p + z + " redstone_lamp",
							"setblock " + (x + 6) + p + y + p + (z + 2) + " stone",
							"setblock " + (x + 5) + p + y + p + (z + 2) + " redstone_wall_torch[facing=west]",
							"setblock " + (x + 1) + p + y + p + (z + 2) + " observer[facing=east]",
							"setblock " + (x + 2) + p + y + p + (z + 2) + " observer[facing=west]",
							"setblock " + (x + 2) + p + y + p + (z + 4) + " oak_door[half=lower,facing=north]",
							"setblock " + (x + 2) + p + (y + 1) + p + (z + 4) + " oak_door[half=upper,facing=north]",
							"setblock " + (x + 4) + p + y + p + (z + 3) + " chest[facing=north]{Items:[{Slot:0b,id:\"minecraft:diamond\",count:3},"
									+ "{Slot:5b,id:\"minecraft:redstone\",count:64}]}",
							"setblock " + x + p + y + p + (z + 3) + " oak_sign[rotation=8]{front_text:{messages:[\"Velo\",\"paste\",\"test\",\"\"]}}",
							"setblock " + (x + 6) + p + y + p + (z + 4) + " stone",
							"setblock " + (x + 6) + p + (y + 1) + p + (z + 4) + " sand",
							// entities: an item frame on a wall, a 2-wide painting, an armor stand
							"setblock " + (x + 6) + p + (y + 1) + p + (z + 2) + " stone",
							"summon item_frame " + (x + 5.5) + " " + (y + 1.5) + " " + (z + 2.5) + " {Pos:[" + (x + 5.5) + "d," + (y + 1.5) + "d," + (z + 2.5)
									+ "d],Facing:4b,block_pos:[I;" + (x + 5) + "," + (y + 1) + "," + (z + 2) + "],Item:{id:\"minecraft:diamond\",count:1}}",
							"fill " + (x + 3) + p + (y + 1) + p + (z + 1) + p + (x + 4) + p + (y + 1) + p + (z + 1) + " stone",
							"summon painting " + (x + 4.5) + " " + (y + 1.5) + " " + (z + 0.5) + " {Pos:[" + (x + 4.5) + "d," + (y + 1.5) + "d," + (z + 0.5)
									+ "d],facing:2b,block_pos:[I;" + (x + 4) + "," + (y + 1) + "," + z + "],variant:\"minecraft:pool\"}",
							"summon armor_stand " + (x + 1.5) + " " + y + " " + (z + 4.5) + " {Rotation:[30f,0f]}");
				}});
				steps.add(new Object[] {60, (Runnable) () -> {
					setHudHidden(client, false);
					net.veloclient.velo.client.redstone.RedstoneMode.enter();
					net.veloclient.velo.client.redstone.RmState.cornerA = new int[] {base[0], base[1] - 1, base[2]};
					net.veloclient.velo.client.redstone.RmState.cornerB = new int[] {base[0] + 6, base[1] + 1, base[2] + 4};
					VeloClient.LOGGER.info("[cmdpaste] use={} blocker={} strict={}", net.veloclient.velo.client.redstone.ServerPaste.use(),
							net.veloclient.velo.client.redstone.ServerPaste.blocker(),
							net.veloclient.velo.client.redstone.RmWorld.hasCommand("setblock", "pos", "block", "strict"));
					net.veloclient.velo.client.redstone.RmOps.copy(false);
				}});
				steps.add(new Object[] {10, (Runnable) () -> {
					net.veloclient.velo.client.redstone.RmOps.paste(net.veloclient.velo.client.redstone.RmOps.clipboard(), base[0], base[1] - 1, base[2] + 8);
					for (Object[] e : net.veloclient.velo.client.redstone.RmOps.clipboard().entities) {
						VeloClient.LOGGER.info("[cmdpaste] entity at {} {} {}: /{}", e[0], e[1], e[2], net.veloclient.velo.client.redstone.PasteEntities.summon(
								net.veloclient.velo.client.redstone.Clip.entity(e), base[0], base[1] - 1, base[2] + 8, "t"));
					}
					VeloClient.LOGGER.info("[cmdpaste] started: {}", net.veloclient.velo.client.redstone.RmState.message());
				}});
				steps.add(new Object[] {5, (Runnable) () -> shot(client, "cmdpaste-progress")});
				steps.add(new Object[] {100, (Runnable) () -> {
					VeloClient.LOGGER.info("[cmdpaste] after paste: running={} message={}", net.veloclient.velo.client.redstone.ServerPaste.running(),
							net.veloclient.velo.client.redstone.RmState.message());
					Object level = net.veloclient.velo.client.redstone.RmWorld.clientLevel();
					int same = 0;
					int differ = 0;
					for (int dx = 0; dx <= 6; dx++) {
						for (int dy = -1; dy <= 1; dy++) {
							for (int dz = 0; dz <= 4; dz++) {
								String a = net.veloclient.velo.client.redstone.RmWorld.toText(
										net.veloclient.velo.client.redstone.RmWorld.state(level, base[0] + dx, base[1] + dy, base[2] + dz));
								String b = net.veloclient.velo.client.redstone.RmWorld.toText(
										net.veloclient.velo.client.redstone.RmWorld.state(level, base[0] + dx, base[1] + dy, base[2] + dz + 8));
								if (a.equals(b)) {
									same++;
								} else {
									differ++;
									VeloClient.LOGGER.info("[cmdpaste] differs at +{},{},{}: original {} / pasted {}", dx, dy, dz, a, b);
								}
							}
						}
					}
					VeloClient.LOGGER.info("[cmdpaste] compared: {} same, {} differ", same, differ);
					//? if >=26.2 {
					/*var server = client.getSingleplayerServer();
					var dim = client.level.dimension();
					server.execute(() -> {
						var sl = server.getLevel(dim);
						for (int[] d : new int[][] {{4, 0, 3}, {0, 0, 3}}) {
							var orig = sl.getBlockEntity(new net.minecraft.core.BlockPos(base[0] + d[0], base[1] + d[1], base[2] + d[2]));
							var copy = sl.getBlockEntity(new net.minecraft.core.BlockPos(base[0] + d[0], base[1] + d[1], base[2] + d[2] + 8));
							VeloClient.LOGGER.info("[cmdpaste] server data original {} / pasted {}",
									orig == null ? null : orig.saveWithoutMetadata(sl.registryAccess()), copy == null ? null : copy.saveWithoutMetadata(sl.registryAccess()));
						}
					});
					*///?}
				}});
				steps.add(new Object[] {2, (Runnable) () -> shot(client, "cmdpaste-pasted")});
				// the same build turned a quarter clockwise, further south
				steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.redstone.RmOps.paste(
						net.veloclient.velo.client.redstone.RmOps.clipboard().transformed(1, false), base[0], base[1] - 1, base[2] + 16)});
				steps.add(new Object[] {100, (Runnable) () -> {
					VeloClient.LOGGER.info("[cmdpaste] after turned paste: {}", net.veloclient.velo.client.redstone.RmState.message());
					//? if >=26.2 {
					/*var server = client.getSingleplayerServer();
					var dim = client.level.dimension();
					server.execute(() -> {
						var sl = server.getLevel(dim);
						for (int area = 0; area < 3; area++) {
							var box = new net.minecraft.world.phys.AABB(base[0] - 1, base[1] - 2, base[2] + area * 8 - 1, base[0] + 8, base[1] + 3, base[2] + area * 8 + 8);
							for (var e : sl.getEntities((net.minecraft.world.entity.Entity) null, box, en -> !(en instanceof net.minecraft.world.entity.player.Player))) {
								VeloClient.LOGGER.info("[cmdpaste] area {} entity {} rel {} {} {} facing {} yaw {} tags {}", area, e.getType().toShortString(),
										e.blockPosition().getX() - base[0], e.blockPosition().getY() - base[1], e.blockPosition().getZ() - base[2] - area * 8,
										e.getDirection(), e.getYRot(), e.entityTags());
							}
						}
					});
					*///?}
				}});
				steps.add(new Object[] {2, (Runnable) () -> shot(client, "cmdpaste-turned")});
				steps.add(new Object[] {10, (Runnable) () -> net.veloclient.velo.client.redstone.RmOps.undo()});
				steps.add(new Object[] {80, (Runnable) () -> net.veloclient.velo.client.redstone.RmOps.undo()});
				steps.add(new Object[] {100, (Runnable) () -> {
					Object level = net.veloclient.velo.client.redstone.RmWorld.clientLevel();
					int left = 0;
					for (int dx = 0; dx <= 6; dx++) {
						for (int dy = -1; dy <= 1; dy++) {
							for (int dz = 0; dz <= 4; dz++) {
								if (!net.veloclient.velo.client.redstone.RmWorld.isAir(
										net.veloclient.velo.client.redstone.RmWorld.state(level, base[0] + dx, base[1] + dy, base[2] + dz + 8))) {
									left++;
								}
							}
						}
					}
					VeloClient.LOGGER.info("[cmdpaste] after undo: {} blocks left in the pasted area, message={}", left,
							net.veloclient.velo.client.redstone.RmState.message());
					//? if >=26.2 {
					/*var server = client.getSingleplayerServer();
					var dim = client.level.dimension();
					server.execute(() -> {
						var sl = server.getLevel(dim);
						var box = new net.minecraft.world.phys.AABB(base[0] - 1, base[1] - 2, base[2] + 7, base[0] + 8, base[1] + 3, base[2] + 26);
						VeloClient.LOGGER.info("[cmdpaste] entities left in the pasted areas after undo: {}",
								sl.getEntities((net.minecraft.world.entity.Entity) null, box, en -> !(en instanceof net.minecraft.world.entity.player.Player)).size());
					});
					*///?}
					shot(client, "cmdpaste-undone");
				}});
				yield steps;
			}
			// Opponent Armor (2026-12-01): a client-side player in damaged armor (82/46/21/8 %, gold trim on the chestplate)
			// in front of you - durability tint, above-head row and HUD element. 26.2+ only.
			case "opparmor" -> {
				int[] id = {Integer.MIN_VALUE};
				yield List.of(
						new Object[] {0, (Runnable) () -> serverCommands(client, "time set 6000", "weather clear")},
						new Object[] {20, (Runnable) () -> id[0] = spawnArmoredDummy(client)},
						new Object[] {5, (Runnable) () -> net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tourTarget(id[0])},
						new Object[] {40, (Runnable) () -> shot(client, "opparmor-front")},
						new Object[] {2, (Runnable) () -> net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tourTarget(id[0])},
						new Object[] {9, (Runnable) () -> shot(client, "opparmor-flash")});
			}
			case "wingsfit" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "time set 6000", "weather clear", "setblock ~ 149 ~ barrier",
						"tp @s ~ 150 ~", "item replace entity @s armor.chest with minecraft:diamond_chestplate",
						"item replace entity @s armor.head with minecraft:air", "item replace entity @s weapon.mainhand with minecraft:air")});
				for (String wings : System.getProperty("velo.tourWings", "phoenix").split(",")) {
					steps.add(new Object[] {10, (Runnable) () -> {
						net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wings);
						//? if >=26.2 {
						/*client.setScreen(null);
						client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
						client.player.setXRot(8);
						*///?} else if <26.1 {
						client.setScreen(null);
						client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
						client.player.setPitch(8);
						client.player.setBodyYaw(client.player.getYaw());
						//? if >=1.21.5 {
						client.player.lastBodyYaw = client.player.getYaw();
						//?}
						//?}
					}});
					steps.add(new Object[] {50, (Runnable) () -> shot(client, "fit-" + wings + "-back")});
					steps.add(new Object[] {0, (Runnable) () -> {
						//? if >=26.2 {
						/*client.player.setYBodyRot(client.player.getYRot() + 50);
						client.player.yBodyRotO = client.player.getYRot() + 50;
						*///?} else if <26.1 {
						client.player.setBodyYaw(client.player.getYaw() + 70);
						//? if >=1.21.5 {
						client.player.lastBodyYaw = client.player.getYaw() + 70;
						//?}
						//?}
					}});
					steps.add(new Object[] {4, (Runnable) () -> shot(client, "fit-" + wings + "-side")});
				}
				yield steps;
			}
			// every hand and foot effect on yourself: third person (front and back) and in first person (26.2+ shots)
			case "limbfx" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> serverCommands(client, "time set 6000", "weather clear", "setblock ~ 149 ~ barrier",
						"tp @s ~ 150 ~", "clear @s")});
				String[][] looks = {{"flamegloves", "flameboots", "0"}, {"frostgloves", "voidboots", "0"}, {"voltgloves", "galeboots", "0"},
						{"frostgloves", "flameboots", "16739024"}};
				for (String[] look : looks) {
					String lookName = look[0] + (look[2].equals("0") ? "" : "-colour");
					steps.add(new Object[] {10, (Runnable) () -> {
						int code = Integer.parseInt(look[2]);
						serverCommands(client, "clear @s");
						net.veloclient.velo.client.cosmetics.wear.WearManager.setColor("fx_" + look[0], code == 0 ? 0 : 0x1000000 | code);
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("wrist", "fx_" + look[0]);
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("ankle", "fx_" + look[1]);
						net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview("orbit");
						//? if >=26.2 {
						/*client.setScreen(null);
						client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
						client.options.fov().set(58);
						client.player.setXRot(4);
						client.player.setYBodyRot(client.player.getYRot() + 20);
						client.player.yBodyRotO = client.player.getYRot() + 20;
						*///?}
					}});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "limb-" + lookName + "-front")});
					steps.add(new Object[] {0, (Runnable) () -> {
						//? if >=26.2 {
						/*client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
						client.options.fov().set(70);
						client.player.setXRot(0);
						*///?}
					}});
					steps.add(new Object[] {20, (Runnable) () -> shot(client, "limb-" + lookName + "-first")});
				}
				yield steps;
			}
			// a team question about a bug report (fake data) + picking a world in the Velo list
			case "question" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					try {
						var field = net.veloclient.velo.client.report.ReportQuestions.class.getDeclaredField("last");
						field.setAccessible(true);
						field.set(null, List.of(new net.veloclient.velo.client.report.ReportQuestions.Question("0123456789ab", "Sky flickers when I look up",
								System.currentTimeMillis(), true, false, System.currentTimeMillis(), List.of(
								new net.veloclient.velo.client.report.ReportQuestions.Message(true, "Owner",
										"Thanks for the report! Which server were you on, and does it also happen in singleplayer?", System.currentTimeMillis())))));
					} catch (ReflectiveOperationException e) {
						VeloClient.LOGGER.warn("[question test]", e);
					}
					client.setScreen(new net.veloclient.velo.client.gui.ReportQuestionsScreen(null, "0123456789ab"));
				}});
				steps.add(new Object[] {15, (Runnable) () -> shot(client, "question")});
				//? if >=26.2 {
				/*steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(
						new net.minecraft.client.gui.screens.TitleScreen()))});
				steps.add(new Object[] {40, (Runnable) () -> {
					for (var child : net.veloclient.velo.client.util.ClientCompat.currentScreen().children()) {
						if (child instanceof net.veloclient.velo.client.gui.servers.VeloWorldList list) {
							clickAt(client, list.getX() + list.getWidth() / 2.0, list.getY() + 4 + 21);
						}
					}
				}});
				steps.add(new Object[] {5, (Runnable) () -> {
					logServers("world picked");
					shot(client, "world-picked");
				}});
				*///?}
				yield steps;
			}
			case "title1" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.TitleScreen())},
					new Object[] {45, (Runnable) () -> shot(client, "title")});
			case "huddefault" -> List.of(
					new Object[] {0, (Runnable) () -> {
						client.setScreen(null);
						for (var module : ModuleRegistry.all()) {
							if (module instanceof net.veloclient.velo.client.hud.HudModule hud) {
								hud.position().resetToDefault();
							}
						}
						for (String id : List.of("fps-counter", "ping-display", "coordinates", "clock", "keystrokes", "mouse-buttons",
								"armor-durability", "potion-timers", "totem-counter", "minimap", "scoreboard-hud", "cps-counter")) {
							ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
						}
						for (String id : List.of("entity-count-overlay", "held-item", "target-hud")) {
							ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
						}
						statusBarsSetup(client);
					}},
					new Object[] {40, (Runnable) () -> shot(client, "hud-default")});
			case "mediahud" -> mediaHud(client);
			case "recipebook" -> List.of(
					new Object[] {0, (Runnable) () -> statusBarsSetup(client)},
					new Object[] {30, (Runnable) () -> openInventory(client)},
					new Object[] {10, (Runnable) () -> toggleRecipeBook(client)},
					new Object[] {20, (Runnable) () -> shot(client, "recipebook-open")});
			//? if >=1.21.10 && <26.1 {
			// Renderer stress (2026-11-30, own Vulkan on 1.21.11): vsync, resize, fullscreen, GUI scale, resource reload.
			//? if >=1.21.10 && <26.1 {
			// Soak (2026-11-30, owner: lag grows, R-Shift, rain): FPS and memory before and after menu use and in rain.
			case "soak" -> soak(client);
			//?}
			//? if >=1.21.10 && <26.1 {
			// Other mods' settings screens through Velo's Mods page (2026-11-30: their OpenGL calls under own Vulkan).
			case "modconfigs" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				for (String id : new String[] {"entityculling", "waveycapes"}) {
					steps.add(new Object[] {2, (Runnable) () -> {
						var factory = net.veloclient.velo.client.mods.ModConfigs.configFor(id);
						VeloClient.LOGGER.info("[modconfigs] {}: {}", id, factory == null ? "no screen" : "opening");
						if (factory != null) {
							client.setScreen(factory.apply(null));
						}
					}});
					steps.add(new Object[] {40, (Runnable) () -> shot(client, "modconfig-" + id)});
				}
				yield steps;
			}
			//?}
			case "gfxstress" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(null)},
					new Object[] {5, (Runnable) () -> client.options.getEnableVsync().setValue(true)},
					new Object[] {30, (Runnable) () -> shot(client, "gfx-vsync")},
					new Object[] {2, (Runnable) () -> client.options.getEnableVsync().setValue(false)},
					new Object[] {5, (Runnable) () -> client.getWindow().setWindowedSize(1000, 600)},
					new Object[] {30, (Runnable) () -> shot(client, "gfx-resized")},
					new Object[] {2, (Runnable) () -> client.getWindow().toggleFullscreen()},
					new Object[] {40, (Runnable) () -> shot(client, "gfx-fullscreen")},
					new Object[] {2, (Runnable) () -> client.getWindow().toggleFullscreen()},
					new Object[] {30, (Runnable) () -> client.getWindow().setWindowedSize(1280, 720)},
					new Object[] {20, (Runnable) () -> {
						client.options.getGuiScale().setValue(3);
						client.onResolutionChanged();
					}},
					new Object[] {30, (Runnable) () -> shot(client, "gfx-guiscale")},
					new Object[] {2, (Runnable) () -> client.reloadResources()},
					new Object[] {200, (Runnable) () -> shot(client, "gfx-reloaded")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.ingame.InventoryScreen(client.player))},
					new Object[] {30, (Runnable) () -> shot(client, "gfx-inventory")},
					new Object[] {2, (Runnable) () -> client.setScreen(null)},
					new Object[] {20, (Runnable) () -> client.reloadResources()},
					new Object[] {200, (Runnable) () -> shot(client, "gfx-reloaded-twice")});
			//?}
			// (shot names carry the GUI scale and window size, so "guiscale:4,pause,window:854x480,pause" keeps every shot)
			case "pause" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
					new Object[] {3, (Runnable) () -> shot(client, "pause-opening-" + sizeTag())},
					new Object[] {30, (Runnable) () -> shot(client, "pause-" + sizeTag())});
			// Media Player (2026-12-05): stays on screen while something plays ("Only show briefly" off) - a shot right after
			// the track shows up and one 12 s later (past the 5 s popup time). Needs an MPRIS player on the session bus.
			case "mediaplayer" -> List.of(
					new Object[] {0, (Runnable) () -> ModuleRegistry.get("media-player").ifPresent(m -> m.setEnabled(true))},
					new Object[] {60, (Runnable) () -> {
						var state = net.veloclient.velo.client.nowplaying.NowPlaying.state();
						VeloClient.LOGGER.info("[mediaplayer] now playing: {}", state == null ? "nothing" : state.title() + " / " + state.player());
						shot(client, "media-1-start");
					}},
					new Object[] {240, (Runnable) () -> shot(client, "media-2-after-12s")});
			// Clips on for ~15 s, then off again (no clip saved): logs whether the recorder ran and buffered footage.
			// records for 10 s, saves the last 6 as a clip and logs where it went (checks the frame read-back of a renderer)
			case "clipsave" -> List.of(
					new Object[] {0, (Runnable) () -> ModuleRegistry.get("clips").ifPresent(m -> m.setEnabled(true))},
					new Object[] {200, (Runnable) () -> shot(client, "clipsave-screen")},
					new Object[] {1, (Runnable) () -> net.veloclient.velo.client.clips.ClipRecorder.save("tour", null, 6,
							path -> VeloClient.LOGGER.info("[clipsave] saved {}", path))},
					new Object[] {200, (Runnable) () -> ModuleRegistry.get("clips").ifPresent(m -> m.setEnabled(false))});
			case "clipsonoff" -> List.of(
					new Object[] {0, (Runnable) () -> ModuleRegistry.get("clips").ifPresent(m -> m.setEnabled(true))},
					new Object[] {300, (Runnable) () -> {
						VeloClient.LOGGER.info("[clipsonoff] recording {} | buffered {} s", net.veloclient.velo.client.clips.ClipRecorder.active(),
								Math.round(net.veloclient.velo.client.clips.ClipRecorder.bufferedSeconds()));
						tourMem("clips on");
						ModuleRegistry.get("clips").ifPresent(m -> m.setEnabled(false));
					}},
					new Object[] {100, (Runnable) () -> {
						VeloClient.LOGGER.info("[clipsonoff] after off: recording {}", net.veloclient.velo.client.clips.ClipRecorder.active());
						tourMem("clips off");
					}});
			// The full R-Shift menu left open for 150 s, memory logged every 10 s (video memory leaked there once on 1.21.11).
			case "menuhold" -> {
				List<Object[]> steps = new java.util.ArrayList<>();
				steps.add(new Object[] {0, (Runnable) () -> {
					tourMem("menu closed");
					client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
				}});
				for (int i = 1; i <= 15; i++) {
					int s = i * 10;
					steps.add(new Object[] {200, (Runnable) () -> tourMem("menu open " + s + " s")});
				}
				steps.add(new Object[] {0, (Runnable) () -> client.setScreen(null)});
				steps.add(new Object[] {200, (Runnable) () -> tourMem("menu closed again")});
				yield steps;
			}
			// VELO-185: with a pack that puts picture characters into vanilla's button words, chat shows them (vanilla
			// draws them), then the pause menu - which must show only the words.
			case "packglyph" -> List.of(
					new Object[] {0, (Runnable) () -> serverCommands(client, "tellraw @a {\"translate\":\"menu.returnToGame\"}",
							"tellraw @a {\"translate\":\"menu.returnToMenu\"}")},
					new Object[] {20, (Runnable) () -> shot(client, "packglyph-chat")},
					new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
					new Object[] {30, (Runnable) () -> shot(client, "packglyph-pause")});
			case "packlib" -> List.of(
					new Object[] {0, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openPacks(client)},
					new Object[] {40, (Runnable) () -> shot(client, "packlib-toolbar")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.packs.PackLibraryScreen(
							net.veloclient.velo.client.util.ClientCompat.currentScreen()))},
					new Object[] {160, (Runnable) () -> shot(client, "packlib")});
			case "packs" -> List.of(
					new Object[] {0, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openPacks(client)},
					new Object[] {40, (Runnable) () -> shot(client, "packs-list")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, false)},
					new Object[] {40, (Runnable) () -> shot(client, "packs-info")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(false,
							net.veloclient.velo.client.gui.packs.PackContents.Category.BLOCKS)},
					new Object[] {40, (Runnable) () -> shot(client, "packs-blocks")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true,
							net.veloclient.velo.client.gui.packs.PackContents.Category.ITEMS)},
					new Object[] {80, (Runnable) () -> shot(client, "packs-game-items")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/block/oak_log.png", false, false)},
					new Object[] {60, (Runnable) () -> shot(client, "editor-block")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/item/diamond_sword.png", true, false)},
					new Object[] {40, (Runnable) () -> shot(client, "editor-item")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/entity/creeper/creeper.png", false, false)},
					new Object[] {40, (Runnable) () -> shot(client, "editor-entity")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/block/sea_lantern.png", true, true)},
					new Object[] {6, (Runnable) () -> shot(client, "editor-colorize-anim")},
					new Object[] {40, (Runnable) () -> shot(client, "editor-colorize")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, true)},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true,
							net.veloclient.velo.client.gui.packs.PackContents.Category.SOUNDS)},
					new Object[] {80, (Runnable) () -> shot(client, "packs-sounds")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openSound(client, "minecraft:entity.creeper.primed")},
					new Object[] {60, (Runnable) () -> shot(client, "sound-editor")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openSound(client, "minecraft:music.menu")},
					new Object[] {120, (Runnable) () -> shot(client, "sound-music")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openCode(client, "minecraft:models/block/stairs.json")},
					new Object[] {40, (Runnable) () -> shot(client, "code-json")},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openCode(client, "minecraft:shaders/core/terrain.fsh")},
					new Object[] {40, (Runnable) () -> shot(client, "code-glsl")});
			// Texture editor: Paint over frames (one stroke spread over frames) + Copy item / Copy texture buttons.
			case "packanim" -> List.of(
					new Object[] {0, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openPacks(client)},
					new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, false)},
					new Object[] {20, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.paintOverFrames(client)},
					new Object[] {60, (Runnable) () -> shot(client, "editor-paint-over-frames")});
			// Sound Volume module: the editor on the Weather group with a few changed sounds, then a search.
			case "soundvolume" -> List.of(
					new Object[] {0, (Runnable) () -> {
						var screen = new net.veloclient.velo.client.sound.SoundVolumeScreen(null);
						client.setScreen(screen);
						screen.demoForTour();
					}},
					new Object[] {50, (Runnable) () -> shot(client, "sound-volume-weather")},
					new Object[] {2, (Runnable) () -> {
						if (net.veloclient.velo.client.util.ClientCompat.currentScreen() instanceof net.veloclient.velo.client.sound.SoundVolumeScreen s) {
							s.searchForTour("creeper");
						}
					}},
					new Object[] {30, (Runnable) () -> shot(client, "sound-volume-search")});
			case "bugreport" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.BugReportScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "bugreport")});
			// Settings > Velo screens set to Vanilla for the title screen and the pause menu, then back to Velo.
			case "vanillamenus" -> List.of(
					new Object[] {0, (Runnable) () -> {
						net.veloclient.velo.client.gui.VeloScreens.setTitle(false);
						net.veloclient.velo.client.gui.VeloScreens.setPause(false);
						client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
					}},
					new Object[] {40, (Runnable) () -> shot(client, "vanilla-title")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
					new Object[] {30, (Runnable) () -> shot(client, "vanilla-pause")},
					new Object[] {2, (Runnable) () -> {
						net.veloclient.velo.client.gui.VeloScreens.setTitle(true);
						net.veloclient.velo.client.gui.VeloScreens.setPause(true);
						client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true));
					}},
					new Object[] {30, (Runnable) () -> shot(client, "velo-pause")});
			case "shaderpacks" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.shaders.ShaderPacksScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "shaderpacks")});
			case "settings" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "settings")});
			// Velo Bridge on a real server: the test server's console fires toast / progress / waypoint / countdown /
			// tint+vignette at fixed times after the join (see the bridge test script); this only waits and shoots.
			case "bridge" -> List.of(
					// Clean shots: only the server's UI (profiles aren't saved during a tour, so nothing sticks).
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.byCategory(net.veloclient.velo.module.ModuleCategory.HUD).forEach(m -> m.setEnabled(false));
						for (String id : List.of("minimap", "keystrokes", "entity-count-overlay", "coordinates", "fps-counter", "gpu-utilization")) {
							ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
						}
					}},
					new Object[] {70, (Runnable) () -> shot(client, "bridge-1-modhints")},
					new Object[] {2, (Runnable) () -> client.setScreen(null)},
					new Object[] {50, (Runnable) () -> shot(client, "bridge-2-toast-progress-waypoint")},
					new Object[] {80, (Runnable) () -> shot(client, "bridge-3-countdown")},
					new Object[] {30, (Runnable) () -> shot(client, "bridge-3b-countdown")},
					new Object[] {80, (Runnable) () -> shot(client, "bridge-4-tint-vignette")});
			case "bossbar" -> List.of(
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("boss-bar").ifPresent(m -> m.setEnabled(true));
						client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null));
					}},
					new Object[] {30, (Runnable) () -> shot(client, "bossbar-hud-edit")});
			case "f3" -> List.of(
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("better-f3").ifPresent(m -> m.setEnabled(true));
						toggleF3(client, true);
					}},
					new Object[] {30, (Runnable) () -> shot(client, "better-f3")},
					new Object[] {2, (Runnable) () -> toggleF3(client, false)});
			case "spawnradius" -> List.of(
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("spawn-radius").ifPresent(m -> m.setEnabled(true));
						ModuleRegistry.get("simulation-distance").ifPresent(m -> m.setEnabled(true));
					}},
					new Object[] {40, (Runnable) () -> shot(client, "spawn-radius")},
					new Object[] {2, (Runnable) () -> {
						ModuleRegistry.get("spawn-radius").ifPresent(m -> m.setEnabled(false));
					}},
					new Object[] {20, (Runnable) () -> shot(client, "simulation-distance")},
					new Object[] {2, (Runnable) () -> ModuleRegistry.get("simulation-distance").ifPresent(m -> m.setEnabled(false))});
			case "shulker" -> List.of(
					new Object[] {0, (Runnable) () -> giveShulker(client)},
					new Object[] {20, (Runnable) () -> openInventory(client)},
					new Object[] {20, (Runnable) () -> shulkerTour(client, false)},
					new Object[] {10, (Runnable) () -> shot(client, "shulker-preview")},
					new Object[] {2, (Runnable) () -> shulkerTour(client, true)},
					new Object[] {10, (Runnable) () -> shot(client, "shulker-edit")},
					new Object[] {2, (Runnable) () -> {
						// Take the first item out with a real click on the panel (singleplayer edit path).
						net.veloclient.velo.client.modules.qol.ShulkerPreview.tourClickFirst(net.veloclient.velo.client.util.ClientCompat.currentScreen());
					}},
					new Object[] {15, (Runnable) () -> shot(client, "shulker-edit-took")},
					new Object[] {2, (Runnable) () -> restoreCreative(client)});
			// Hotbar Layout + Chat Layout (2026-12-03): vanilla spot, both at 150%, both moved and scaled (with a real click on
			// a chat link at its moved spot and one at vanilla's spot), the open chat, then dragging/resizing in Edit HUD.
			case "hudlayout" -> List.of(
					new Object[] {0, (Runnable) () -> {
						layoutSetup(client);
						layoutActionBar(client, "Action bar - stays with the hotbar");
					}},
					new Object[] {40, (Runnable) () -> {
						shot(client, "hl-1-vanilla-spot");
					}},
					// control: chat at its default spot - clicking where vanilla draws the link must hit it
					new Object[] {2, (Runnable) () -> {
						layoutLink(client);   // again: the newest line (an advancement message may have come in meanwhile)
						client.setScreen(layoutChatScreen());
					}},
					new Object[] {10, (Runnable) () -> layoutClickTest(client, false)},
					new Object[] {2, (Runnable) () -> client.setScreen(null)},
					new Object[] {2, (Runnable) () -> {
						layoutModule("hotbar-layout").position().setScale(1.5f);
						layoutModule("chat-layout").position().setScale(1.5f);
						layoutActionBar(client, "Action bar - stays with the hotbar");
					}},
					new Object[] {20, (Runnable) () -> shot(client, "hl-2-both-150")},
					new Object[] {2, (Runnable) () -> {
						var hotbar = layoutModule("hotbar-layout").position();
						hotbar.setScale(0.75f);
						hotbar.set(0.5f, 0.04f);
						hotbar.setPlaced(true);
						var chat = layoutModule("chat-layout").position();
						chat.setScale(0.8f);
						chat.set(0.97f, 0.55f);
						chat.setPlaced(true);
						layoutActionBar(client, "Action bar - stays with the hotbar");
					}},
					new Object[] {20, (Runnable) () -> shot(client, "hl-3-moved")},
					new Object[] {2, (Runnable) () -> {
						layoutLink(client);   // again: the newest line (an advancement message may have come in meanwhile)
						client.setScreen(layoutChatScreen());
					}},
					new Object[] {15, (Runnable) () -> {
						shot(client, "hl-4-chat-open-moved");
						layoutClickTest(client, true);
					}},
					new Object[] {5, (Runnable) () -> layoutClickTest(client, false)},
					new Object[] {5, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null))},
					new Object[] {10, (Runnable) () -> {
						var screen = (net.veloclient.velo.client.gui.HudEditScreen) net.veloclient.velo.client.util.ClientCompat.currentScreen();
						screen.dragForTour(layoutModule("hotbar-layout"), 30, 90);
					}},
					new Object[] {15, (Runnable) () -> shot(client, "hl-5-edit-drag-hotbar")},
					new Object[] {2, (Runnable) () -> {
						var screen = (net.veloclient.velo.client.gui.HudEditScreen) net.veloclient.velo.client.util.ClientCompat.currentScreen();
						screen.dragForTour(null, 0, 0);
						screen.resizeForTour(layoutModule("chat-layout"), 1.25f);
					}},
					new Object[] {15, (Runnable) () -> {
						shot(client, "hl-6-edit-resize-chat");
						var screen = (net.veloclient.velo.client.gui.HudEditScreen) net.veloclient.velo.client.util.ClientCompat.currentScreen();
						screen.resizeForTour(null, 1f);
						int[] h = screen.areaForTour(layoutModule("hotbar-layout"));
						int[] c = screen.areaForTour(layoutModule("chat-layout"));
						VeloClient.LOGGER.info("[hudlayout] edit boxes: hotbar {},{} {}x{}  chat {},{} {}x{}", h[0], h[1], h[2], h[3], c[0], c[1], c[2], c[3]);
					}},
					new Object[] {5, (Runnable) () -> {
						client.setScreen(null);
						for (String id : List.of("hotbar-layout", "chat-layout")) {
							layoutModule(id).position().resetToDefault();
							layoutModule(id).setEnabled(false);
						}
					}});
			case "f3edit" -> List.of(
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("better-f3").ifPresent(m -> m.setEnabled(true));
						toggleF3(client, true);
						client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null));
					}},
					new Object[] {30, (Runnable) () -> shot(client, "f3-edit")},
					new Object[] {2, (Runnable) () -> toggleF3(client, false)});
			case "screens" -> List.of(
					new Object[] {0, (Runnable) () -> ModuleRegistry.get("keystrokes")
							.ifPresent(m -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, null)))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-module-keystrokes")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-hud-editor")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-settings")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.ProfileScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-profiles")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.WaypointsScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-waypoints")},
					new Object[] {2, (Runnable) () -> client.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null, 0))},
					new Object[] {40, (Runnable) () -> shot(client, "screen-locker-skin")},
					new Object[] {2, (Runnable) () -> client.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null, 2))},
					new Object[] {40, (Runnable) () -> shot(client, "screen-locker-wings")},
					new Object[] {2, (Runnable) () -> ModuleRegistry.get("wings-cosmetics")
							.ifPresent(m -> client.setScreen(new net.veloclient.velo.client.gui.window.ModuleConfigScreen(m, null)))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-module-wings")},
					new Object[] {2, (Runnable) () -> {
						net.veloclient.velo.client.gui.VeloKeybindsScreen.expandForTour();
						client.setScreen(new net.veloclient.velo.client.gui.VeloKeybindsScreen(null));
					}},
					new Object[] {40, (Runnable) () -> shot(client, "screen-controls")},
					new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null))},
					new Object[] {30, (Runnable) () -> shot(client, "screen-hud-editor-2")});
			case "hud" -> List.of(
					new Object[] {0, (Runnable) () -> {
						for (String id : List.of("small-caps", "entity-count-overlay", "target-hud", "height-limit", "held-item")) {
							ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
						}
						for (String id : List.of("hud-style", "fps-counter", "ping-display", "clock", "coordinates", "keystrokes", "potion-timers",
								"armor-durability", "mouse-buttons")) {
							ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
						}
						setChoice("hud-style", "Font", "Inter");
						setChoice("hud-style", "Look", "None");
						setChoice("potion-timers", "Style", "List");
						setChoice("armor-durability", "Style", "Bars");
						setChoice("keystrokes", "Style", "Glass");
						hudSetup(client);
					}},
					new Object[] {40, (Runnable) () -> shot(client, "hud-inter")},
					new Object[] {2, (Runnable) () -> {
						setChoice("hud-style", "Font", "Sora");
						setChoice("potion-timers", "Style", "Compact");
					}},
					new Object[] {10, (Runnable) () -> shot(client, "hud-sora-compact")},
					new Object[] {2, (Runnable) () -> {
						setChoice("hud-style", "Font", "Minecraft");
						setChoice("keystrokes", "Style", "Minecraft");
					}},
					new Object[] {10, (Runnable) () -> shot(client, "hud-minecraft")},
					new Object[] {2, (Runnable) () -> {
						setChoice("hud-style", "Font", "Inter");
						setChoice("keystrokes", "Style", "Glass");
						setChoice("potion-timers", "Style", "List");
						client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null));
					}},
					new Object[] {30, (Runnable) () -> shot(client, "hud-editor")});
			case "mouse" -> List.of(
					new Object[] {0, (Runnable) () -> {
						ModuleRegistry.get("mouse-buttons").ifPresent(m -> m.setEnabled(true));
						setChoice("mouse-buttons", "Style", "Mouse");
					}},
					new Object[] {20, (Runnable) () -> shot(client, "mouse-buttons")});
			case "advback" -> List.of(
					new Object[] {0, (Runnable) () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true))},
					new Object[] {10, (Runnable) () -> openVanillaAdvancements(client)},
					new Object[] {30, (Runnable) () -> VeloClient.LOGGER.info("Velo tour advback: open = {}", screenName(client))},
					new Object[] {2, (Runnable) () -> {
						if (net.veloclient.velo.client.util.ClientCompat.currentScreen() instanceof net.veloclient.velo.client.gui.window.VeloWindow w) {
							w.closeForTour();
						}
					}},
					new Object[] {40, (Runnable) () -> VeloClient.LOGGER.info("Velo tour advback: after Back = {}", screenName(client))});
			case "skin" -> List.<Object[]>of(
					new Object[] {0, (Runnable) net.veloclient.velo.client.gui.VeloSkinsScreen::wearEquippedForTour});
			case "hero" -> hero(client);
			case "vibe-hud" -> vibeHud(client);
			case "vibe-orbit" -> vibeOrbit(client);
			case "vibe-names" -> vibeNames(client);
			case "vibe-scout" -> vibeScout(client);
			case "rs" -> redstoneShort(client);
			case "vibe-packs" -> vibePacks(client);
			case "vibe-packs-code" -> vibePacksCode(client);
			case "rs-layout" -> rsLayout(client);
			case "shadercine" -> shaderCinematics(client);
			case "shadercosm" -> shaderCosmetics(client);
			case "spikes" -> spikeRun(client);
			default -> {
				// "guiscale:4" / "window:854x480" change the GUI scale / window size for the scenes after it.
				if (name.startsWith("guiscale:")) {
					int scale = Integer.parseInt(name.substring(9));
					yield List.<Object[]>of(new Object[] {0, (Runnable) () -> {
						//? if <26.1 {
						client.options.getGuiScale().setValue(scale);
						client.onResolutionChanged();
						//?} else {
						/*client.options.guiScale().set(scale);
						client.resizeGui();
						*///?}
					}}, new Object[] {10, (Runnable) () -> { }});
				}
				if (name.startsWith("window:")) {
					String[] wh = name.substring(7).split("x");
					int w = Integer.parseInt(wh[0]);
					int h = Integer.parseInt(wh[1]);
					//? if <26.1 {
					yield List.<Object[]>of(new Object[] {0, (Runnable) () -> client.getWindow().setWindowedSize(w, h)}, new Object[] {20, (Runnable) () -> { }});
					//?} else {
					/*yield List.<Object[]>of(new Object[] {0, (Runnable) () -> client.getWindow().setWindowed(w, h)}, new Object[] {20, (Runnable) () -> { }});
					*///?}
				}
				// "theme:Velo_Dark" switches the menu theme for the scenes after it (saves theme.json - use -Duser.home=<temp>).
				if (name.startsWith("theme:")) {
					var preset = net.veloclient.velo.client.theme.ThemePresets.all().get(name.substring(6).replace('_', ' '));
					yield preset == null ? List.of() : List.<Object[]>of(new Object[] {0, (Runnable) () -> net.veloclient.velo.client.theme.ThemeManager.setActive(preset)});
				}
				// Unreleased preview features (dev build): "preview:guide" -> net.veloclient.velo.preview.PreviewTour.
				if (name.startsWith("preview:")) {
					try {
						Class<?> tour = Class.forName("net.veloclient.velo.preview.PreviewTour");
						@SuppressWarnings("unchecked")
						List<Object[]> steps = (List<Object[]>) tour.getMethod("scene", String.class, java.util.function.Consumer.class)
								.invoke(null, name.substring(8), (java.util.function.Consumer<String>) shotName -> shot(client, shotName));
						yield steps;
					} catch (ReflectiveOperationException e) {
						VeloClient.LOGGER.warn("Velo screenshot tour: no preview scene {} ({})", name, e.toString());
						yield List.of();
					}
				}
				// Dev-build features bring their own scenes ("dev:notes" -> net.veloclient.velo.dev.DevTour).
				if (name.startsWith("dev:")) {
					try {
						Class<?> tour = Class.forName("net.veloclient.velo.dev.DevTour");
						@SuppressWarnings("unchecked")
						List<Object[]> steps = (List<Object[]>) tour.getMethod("scene", String.class, java.util.function.Consumer.class)
								.invoke(null, name.substring(4), (java.util.function.Consumer<String>) shotName -> shot(client, shotName));
						yield steps;
					} catch (ReflectiveOperationException e) {
						VeloClient.LOGGER.warn("Velo screenshot tour: no dev scene {} ({})", name, e.toString());
						yield List.of();
					}
				}
				VeloClient.LOGGER.warn("Velo screenshot tour: unknown scene {}", name);
				yield List.of();
			}
		};
	}

	/** Where the menu's glass is in this frame (framebuffer pixels), for cutting it out in the edit. */
	private static void logPromoRect(MinecraftClient client, String prefix, int frame) {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		double scale = net.veloclient.velo.client.util.ClientCompat.guiScale();
		if (screen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen drawer) {
			float[] r = drawer.promoRect();
			vibeLog(String.format(java.util.Locale.ROOT, "rect %s %d %.1f %.1f %.1f %.1f %.1f %.3f", prefix, frame,
					r[0] * scale, r[1] * scale, r[2] * scale, r[3] * scale, r[4] * scale, r[5]));
		} else if (screen instanceof net.veloclient.velo.client.gui.window.VeloWindow window) {
			int[] r = window.guiRect();
			vibeLog(String.format(java.util.Locale.ROOT, "rect %s %d %.1f %.1f %.1f %.1f %.1f 1", prefix, frame,
					r[0] * scale, r[1] * scale, r[2] * scale, r[3] * scale, 14 * scale));
		}
	}

	private static List<Object[]> promo16(MinecraftClient client) {
		List<Object[]> steps = new java.util.ArrayList<>();
		var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
		int[] accent = {net.veloclient.velo.client.gui.glass.GlassPrefs.accent()};
		java.util.function.BiConsumer<String, Boolean> module = (id, on) -> ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(on));
		steps.add(new Object[] {0, (Runnable) () -> {
			respawnIfDead(client);
			// a clean screen: only the pretty HUD pieces (no coordinates, FPS, ping or server info in a video)
			ModuleRegistry.byCategory(net.veloclient.velo.module.ModuleCategory.HUD).forEach(m -> {
				if (!m.id().equals("keystrokes") && !m.id().equals("cps-counter") && !m.id().equals("armor-durability")) {
					m.setEnabled(false);
				}
			});
			module.accept("full-bright", false);
			serverCommands(client, "gamemode creative @a", "effect clear @a", "time set 12300", "weather clear",
					"gamerule doDaylightCycle false", "gamerule advance_time false");
		}});
		steps.add(new Object[] {60, (Runnable) () -> clearChat(client)});
		sequence(steps, client, "idle", 40, f -> { });
		sequence(steps, client, "dopen", 40, f -> {
			if (f == 1) {
				drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
				client.setScreen(drawer[0]);
				drawer[0].testExpanded(false);
			}
		});
		sequence(steps, client, "dgrow", 44, f -> {
			if (f == 4) {
				drawer[0].testExpanded(true);
			}
		});
		sequence(steps, client, "dcat", 30, f -> {
			if (f == 2) {
				drawer[0].testCategory("PvP");
			}
		});
		sequence(steps, client, "dmodule", 40, f -> {
			if (f == 2) {
				drawer[0].testModule("keystrokes");
			}
		});
		sequence(steps, client, "dtheme", 66, f -> {
			if (f == 1) {
				drawer[0].testHome();
			}
			int[] colors = {0xFFFF375F, 0xFF8B5CF6, 0xFF2F9BFF, 0xFF30D158, 0xFFFF9F0A, 0xFFFFFFFF, 0xFFE5373E};
			if (f >= 8 && (f - 8) % 8 == 0 && (f - 8) / 8 < colors.length) {
				net.veloclient.velo.client.gui.glass.GlassPrefs.setAccent(colors[(f - 8) / 8]);
			}
		});
		steps.add(new Object[] {1, (Runnable) () -> {
			net.veloclient.velo.client.gui.glass.GlassPrefs.setAccent(accent[0]);
			client.setScreen(null);
		}});
		sequence(steps, client, "locker", 50, f -> {
			if (f == 1) {
				client.setScreen(new net.veloclient.velo.client.gui.CapeEquipScreen(null));
			}
		});
		sequence(steps, client, "store", 60, f -> {
			if (f == 1) {
				net.veloclient.velo.client.gui.store.StoreScreen.showBundles();
				client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
			}
		});
		sequence(steps, client, "pause", 36, f -> {
			if (f == 1) {
				client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true));
			}
		});
		steps.add(new Object[] {1, (Runnable) () -> {
			client.setScreen(null);
			serverCommands(client, "time set 18000");
		}});
		steps.add(new Object[] {40, (Runnable) () -> clearChat(client)});
		sequence(steps, client, "fb", 50, f -> {
			if (f == 20) {
				module.accept("full-bright", true);
			}
		});
		steps.add(new Object[] {1, (Runnable) () -> {
			module.accept("full-bright", false);
			net.veloclient.velo.client.gui.glass.GlassPrefs.setAccent(accent[0]);
		}});
		return steps;
	}

	private static List<Object[]> promoMenus(MinecraftClient client) {
		List<Object[]> steps = new java.util.ArrayList<>();
		var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
		int accent = net.veloclient.velo.client.gui.glass.GlassPrefs.accent();
		steps.add(new Object[] {0, (Runnable) () -> {
			respawnIfDead(client);
			ModuleRegistry.byCategory(net.veloclient.velo.module.ModuleCategory.HUD).forEach(m -> m.setEnabled(false));
			setHudHidden(client, true);
			serverCommands(client, "gamemode creative @a", "effect clear @a");
		}});
		steps.add(new Object[] {40, (Runnable) () -> clearChat(client)});
		sequence(steps, client, "mopen", 36, f -> {
			if (f == 1) {
				drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
				client.setScreen(drawer[0]);
				drawer[0].testExpanded(false);
			}
		});
		sequence(steps, client, "mgrow", 40, f -> {
			if (f == 2) {
				drawer[0].testExpanded(true);
			}
		});
		sequence(steps, client, "mcat", 28, f -> {
			if (f == 2) {
				drawer[0].testCategory("PvP");
			}
		});
		sequence(steps, client, "mtheme", 66, f -> {
			if (f == 1) {
				drawer[0].testHome();
			}
			int[] colors = {0xFFFF375F, 0xFF8B5CF6, 0xFF2F9BFF, 0xFF30D158, 0xFFFF9F0A, 0xFFFFFFFF, 0xFFE5373E};
			if (f >= 8 && (f - 8) % 8 == 0 && (f - 8) / 8 < colors.length) {
				net.veloclient.velo.client.gui.glass.GlassPrefs.setAccent(colors[(f - 8) / 8]);
			}
		});
		steps.add(new Object[] {1, (Runnable) () -> {
			net.veloclient.velo.client.gui.glass.GlassPrefs.setAccent(accent);
			client.setScreen(null);
		}});
		sequence(steps, client, "mlocker", 40, f -> {
			if (f == 1) {
				client.setScreen(new net.veloclient.velo.client.gui.CapeEquipScreen(null));
			}
		});
		sequence(steps, client, "mstore", 44, f -> {
			if (f == 1) {
				net.veloclient.velo.client.gui.store.StoreScreen.showBundles();
				client.setScreen(new net.veloclient.velo.client.gui.store.StoreScreen(null));
			}
		});
		steps.add(new Object[] {1, (Runnable) () -> {
			client.setScreen(null);
			setHudHidden(client, false);
		}});
		return steps;
	}

	// ---- Frame sequences for promo edits: one shot per tick. A shot shows the state set one tick earlier,
	// so step k saves frame k-1 and then sets frame k (vibe-log.txt says where the cursor is per frame). ----

	private static net.veloclient.velo.client.gui.HudEditScreen hudEditForTour;
	private static final StringBuilder VIBE_LOG = new StringBuilder();

	private static void vibeLog(String line) {
		VIBE_LOG.append(line).append('\n');
		try {
			Files.createDirectories(folder);
			Files.writeString(folder.resolve("vibe-log.txt"), VIBE_LOG);
		} catch (Exception e) {
			VeloClient.LOGGER.warn("Velo screenshot tour: vibe log", e);
		}
	}

	private static float ease(float t) {
		t = Math.clamp(t, 0f, 1f);
		return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
	}

	/** Frames {@code prefix-000..} from {@code count} calls of {@code frame} (frame index in, state for it set). */
	private static void sequence(List<Object[]> steps, MinecraftClient client, String prefix, int count, java.util.function.IntConsumer frame) {
		for (int k = 0; k <= count; k++) {
			int f = k;
			steps.add(new Object[] {1, (Runnable) () -> {
				if (f > 0) {
					rawShot(client, String.format(java.util.Locale.ROOT, "%s-%03d", prefix, f - 1));
					logPromoRect(client, prefix, f - 1);
					vibeLog(String.format(java.util.Locale.ROOT, "time %s %d %d", prefix, f - 1, System.nanoTime() / 1_000_000));
				}
				if (f < count) {
					frame.accept(f);
				}
			}});
		}
	}

	/** Opponent Armor scene: a client-side player in damaged armor 2.6 blocks in front of you; its entity id (26.2+). */
	private static int spawnArmoredDummy(MinecraftClient client) {
		//? if >=26.2 {
		/*if (client.player == null || client.level == null) {
			return Integer.MIN_VALUE;
		}
		var me = client.player;
		me.setYRot(0);
		me.setXRot(12);
		var dummy = new net.minecraft.client.player.RemotePlayer(client.level,
				new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Opponent"));
		dummy.setId(-90_000);
		dummy.snapTo(me.getX(), me.getY(), me.getZ() + 2.6, 180f, 0f);
		dummy.setYHeadRot(180f);
		dummy.setYBodyRot(180f);
		String[] ids = {"netherite_helmet", "diamond_chestplate", "diamond_leggings", "netherite_boots"};
		var slots = new net.minecraft.world.entity.EquipmentSlot[] {net.minecraft.world.entity.EquipmentSlot.HEAD,
				net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
		float[] left = {0.82f, 0.46f, 0.21f, 0.08f};
		for (int i = 0; i < 4; i++) {
			var stack = net.veloclient.velo.client.pvp.PvpCompat.itemStack("minecraft:" + ids[i]);
			stack.setDamageValue(Math.round(stack.getMaxDamage() * (1 - left[i])));
			if (i == 1) {
				try {
					var access = client.level.registryAccess();
					var material = access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL)
							.getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD);
					var pattern = access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN)
							.getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.SENTRY);
					stack.set(net.minecraft.core.component.DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(material, pattern));
				} catch (RuntimeException e) {
					VeloClient.LOGGER.info("[opparmor] no trim: {}", e.toString());
				}
			}
			dummy.setItemSlot(slots[i], stack);
		}
		client.level.addEntity(dummy);
		VeloClient.LOGGER.info("[opparmor] dummy {} spawned", dummy.getId());
		return dummy.getId();
		*///?} else {
		return Integer.MIN_VALUE;
		//?}
	}

	/** Runs commands as the server (26.2 only, like {@link #hudSetup}). */
	private static void serverCommands(MinecraftClient client, String... commands) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		if (server != null) {
			server.execute(() -> {
				var source = server.createCommandSourceStack();
				String me = client.player.getGameProfile().name();
				for (String command : commands) {
					server.getCommands().performPrefixedCommand(source, command.replace("@s", me));
				}
			});
		}
		*///?} else if >=1.21.5 && <26.1 {
		var server = client.getServer();
		if (server != null && client.player != null) {
			String me = client.player.getName().getString();
			server.execute(() -> {
				var source = server.getCommandSource();
				for (String command : commands) {
					server.getCommandManager().parseAndExecute(source, command.replace("@s", me));
				}
			});
		}
		//?}
	}

	/** F1: hides (or shows) the HUD and the hand. */
	private static void hideHud(MinecraftClient client, boolean hidden) {
		//? if <26.1 {
		client.options.hudHidden = hidden;
		//?} else if <26.2 {
		/*client.options.hideGui = hidden;
		*///?} else {
		/*if (client.gui.hud.isHidden() != hidden) {
			client.gui.hud.toggle();
		}
		*///?}
	}

	private static void clearChat(MinecraftClient client) {
		//? if >=26.2 {
		/*client.gui.hud.getChat().clearMessages(false);
		*///?}
	}

	private static final String[] VIBE_WORLD = {"time set 11800", "weather clear", "gamerule doDaylightCycle false", "gamerule advance_time false",
			"gamerule advance_weather false"};

	private static void setHudHidden(MinecraftClient client, boolean hidden) {
		//? if >=26.2 {
		/*if (client.gui.hud.isHidden() != hidden) {
			client.gui.hud.toggle();
		}
		*///?}
	}

	/**
	 * Website hero shots: golden hour, no HUD, the orbit camera around your player from a few angles - first in the equipped
	 * look, then in -Dvelo.tourHeroCape (cloak name) / -Dvelo.tourHeroWings / -Dvelo.tourHeroAura if given.
	 */
	private static List<Object[]> hero(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		float[] yaws = {150f, 200f, 120f, 30f};
		double[] dist = {3.4, 4.2, 5.2, 3.8};
		steps.add(new Object[] {0, (Runnable) () -> {
			net.veloclient.velo.client.cosmetics.CosmeticsCatalog.refresh(true);
			net.veloclient.velo.client.cosmetics.CapeManager.loadLibrary();
			serverCommands(client, VIBE_WORLD);
			serverCommands(client, "effect clear @s", "clear @s");
			String[] spot = System.getProperty("velo.tourSpot", "").split(",");
			if (spot.length == 3) {
				serverCommands(client, "spreadplayers " + spot[0] + " " + spot[1] + " 0 1 false @s", "rotate @s " + spot[2] + " 8");
			}
			ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			setHudHidden(client, true);
			//? if >=26.2 {
			/*client.options.fov().set(50);
			client.player.setXRot(10f);
			*///?}
		}});
		java.util.function.Consumer<String> angles = prefix -> {
			for (int i = 0; i < yaws.length; i++) {
				int k = i;
				steps.add(new Object[] {k == 0 ? 60 : 4, (Runnable) () ->
						net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, yaws[k], dist[k])});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, prefix + "-" + k)});
			}
		};
		angles.accept("hero-equipped");
		String cape = System.getProperty("velo.tourHeroCape");
		String wings = System.getProperty("velo.tourHeroWings");
		String aura = System.getProperty("velo.tourHeroAura");
		if (cape != null || wings != null || aura != null) {
			steps.add(new Object[] {2, (Runnable) () -> {
				if (cape != null) {
					net.veloclient.velo.client.cosmetics.CapeManager.library().values().stream()
							.filter(d -> d.name().equalsIgnoreCase(cape)).findFirst()
							.ifPresent(net.veloclient.velo.client.cosmetics.CapeManager::setPreviewOverride);
				}
				if (wings != null) {
					net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wings);
				}
				if (aura != null) {
					net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(aura);
				}
			}});
			angles.accept("hero-styled");
		}
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.clearPreview();
			net.veloclient.velo.client.cosmetics.wings.WingsManager.clearPreview();
			net.veloclient.velo.client.cosmetics.CapeManager.clearPreviewOverride();
			setHudHidden(client, false);
		}});
		return steps;
	}

	/** Drags Keystrokes across the screen in the HUD editor, lets go, then resizes it. */
	private static List<Object[]> vibeHud(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			for (String id : List.of("small-caps", "entity-count-overlay", "target-hud", "height-limit", "held-item")) {
				ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
			}
			for (String id : List.of("hud-style", "fps-counter", "ping-display", "clock", "coordinates", "keystrokes", "potion-timers",
					"armor-durability", "mouse-buttons", "cps-counter")) {
				ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
			}
			for (var module : ModuleRegistry.all()) {
				if (module instanceof net.veloclient.velo.client.hud.HudModule hud) {
					hud.position().resetToDefault();
				}
			}
			setChoice("hud-style", "Font", "Inter");
			setChoice("hud-style", "Look", "Velo");
			setChoice("potion-timers", "Style", "List");
			setChoice("armor-durability", "Style", "Bars");
			setChoice("keystrokes", "Style", "Glass");
			hudSetup(client);
			serverCommands(client, VIBE_WORLD);
		}});
		steps.add(new Object[] {20, (Runnable) () -> clearChat(client)});
		// Fonts and styles, one still each.
		String[][] looks = {{"Inter", "Glass"}, {"Sora", "Glass"}, {"Space Grotesk", "Solid"}, {"Poppins", "Glass"}, {"JetBrains Mono", "None"},
				{"Audiowide", "Glass"}, {"Minecraft", "Solid"}};
		for (String[] look : looks) {
			steps.add(new Object[] {30, (Runnable) () -> {
				setChoice("hud-style", "Font", look[0]);
				setChoice("hud-style", "Look", look[1]);
			}});
			steps.add(new Object[] {12, (Runnable) () -> shot(client, "look-" + look[0].toLowerCase(java.util.Locale.ROOT).replace(' ', '-'))});
		}
		steps.add(new Object[] {2, (Runnable) () -> {
			setChoice("hud-style", "Font", "Inter");
			setChoice("hud-style", "Look", "Velo");
			hudEditForTour = new net.veloclient.velo.client.gui.HudEditScreen(null);
			client.setScreen(hudEditForTour);
		}});
		steps.add(new Object[] {40, (Runnable) () -> shot(client, "hudedit")});
		// {grabX, grabY, startX, startY} once the editor knows where Keystrokes is.
		float[] at = new float[6];
		java.util.function.Supplier<net.veloclient.velo.client.hud.HudModule> keys = () -> ModuleRegistry.get("keystrokes")
				.filter(m -> m instanceof net.veloclient.velo.client.hud.HudModule).map(m -> (net.veloclient.velo.client.hud.HudModule) m).orElseThrow();
		sequence(steps, client, "hud", 112, f -> {
			var screen = hudEditForTour;
			var hud = keys.get();
			int[] a = screen.areaForTour(hud);
			float cx;
			float cy;
			if (f == 0) {
				at[0] = a[0];
				at[1] = a[1];
				at[2] = screen.width * 0.58f;
				at[3] = screen.height * 0.40f;
				vibeLog("gui " + screen.width + " " + screen.height);
			}
			float grabDX = a[2] * 0.5f;
			float grabDY = a[3] * 0.5f;
			if (f < 12) {
				// cursor glides in from the middle of the screen
				float t = ease(f / 11f);
				cx = screen.width * 0.5f + (at[0] + grabDX - screen.width * 0.5f) * t;
				cy = screen.height * 0.62f + (at[1] + grabDY - screen.height * 0.62f) * t;
			} else if (f < 56) {
				float t = ease((f - 14) / 41f);
				int x = Math.round(at[0] + (at[2] - at[0]) * t);
				int y = Math.round(at[1] + (at[3] - at[1]) * t);
				screen.dragForTour(hud, x, y);
				cx = x + grabDX;
				cy = y + grabDY;
			} else if (f < 64) {
				if (f == 56) {
					screen.dragForTour(null, 0, 0);
				}
				cx = a[0] + grabDX;
				cy = a[1] + grabDY;
			} else if (f < 76) {
				float t = ease((f - 64) / 11f);
				cx = a[0] + grabDX + (a[2] - grabDX) * t;
				cy = a[1] + grabDY + (a[3] - grabDY) * t;
			} else if (f < 102) {
				float t = ease((f - 77) / 23f);
				screen.resizeForTour(hud, 1f + 0.55f * t);
				int[] now = screen.areaForTour(hud);
				cx = now[0] + now[2];
				cy = now[1] + now[3];
			} else {
				if (f == 102) {
					screen.resizeForTour(null, 1f);
				}
				cx = a[0] + a[2];
				cy = a[1] + a[3];
			}
			vibeLog(String.format(java.util.Locale.ROOT, "hud %d %.1f %.1f", f, cx, cy));
		});
		steps.add(new Object[] {2, (Runnable) () -> {
			keys.get().position().resetToDefault();
			hudEditForTour = null;
		}});
		return steps;
	}

	/** -Dvelo.tourScout=x,z;x,z... - drops you on the ground at each spot, looking at -Dvelo.tourLookAt=x,z, and shoots it. */
	private static List<Object[]> vibeScout(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		String[] look = System.getProperty("velo.tourLookAt", "0,0").split(",");
		double lx = Double.parseDouble(look[0]);
		double lz = Double.parseDouble(look[1]);
		steps.add(new Object[] {0, (Runnable) () -> {
			serverCommands(client, VIBE_WORLD);
			serverCommands(client, "gamemode creative @s");
			setHudHidden(client, true);
		}});
		String[] spots = System.getProperty("velo.tourScout", "").split(";");
		for (int i = 0; i < spots.length; i++) {
			String[] xz = spots[i].split(",");
			int n = i;
			steps.add(new Object[] {5, (Runnable) () -> serverCommands(client, "spreadplayers " + xz[0] + " " + xz[1] + " 0 1 false @s")});
			steps.add(new Object[] {50, (Runnable) () -> {
				var player = client.player;
				float yaw = (float) Math.toDegrees(Math.atan2(-(lx - player.getX()), lz - player.getZ()));
				serverCommands(client, String.format(java.util.Locale.ROOT, "rotate @s %.1f 5", yaw));
			}});
			steps.add(new Object[] {15, (Runnable) () -> {
				shot(client, "scout-" + n);
				vibeLog(String.format(java.util.Locale.ROOT, "scout %d %.1f %.1f %.1f", n, client.player.getX(), client.player.getY(), client.player.getZ()));
			}});
		}
		return steps;
	}

	/** Orbits the camera around you wearing cosmetics: capes, wings, then one aura in every colour. */
	/** A dead test player (the saved world can keep one) respawns first. */
	private static void respawnIfDead(MinecraftClient client) {
		if (client.player != null && !client.player.isAlive()) {
			//? if <26.1 {
			client.player.requestRespawn();
			//?} else {
			/*client.player.respawn();
			*///?}
			client.setScreen(null);
		}
	}

	/**
	 * Lag spike analysis of everyday play: 60 s of the spike recorder while flying fast through new chunks, turning,
	 * opening the inventory and the Velo menu; the report goes to spikes.txt in the tour folder.
	 */
	private static List<Object[]> spikeRun(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			respawnIfDead(client);
			serverCommands(client, "gamemode creative @a", "time set 1000", "weather clear");
		}});
		steps.add(new Object[] {100, (Runnable) () -> {
			// what a profile save costs the render thread now (capture only - the tour never writes the real profile)
			for (int i = 0; i < 3; i++) {
				long a = System.nanoTime();
				var p = net.veloclient.velo.client.profile.VeloProfileStore.captureCurrent("probe");
				long b = System.nanoTime();
				String json = new com.google.gson.Gson().toJson(p);
				VeloClient.LOGGER.info("spike-probe profile capture {} ms, serialise {} ms, {} KB", (b - a) / 1e6, (System.nanoTime() - b) / 1e6,
						json.length() / 1024);
			}
			// which modules make the capture slow
			java.util.List<String> slow = new java.util.ArrayList<>();
			for (var module : net.veloclient.velo.module.ModuleRegistry.all()) {
				if (module instanceof net.veloclient.velo.module.Configurable c) {
					long a = System.nanoTime();
					c.configFields();
					long b = System.nanoTime();
					c.extraState();
					long e = System.nanoTime();
					if ((e - a) > 300_000L) {
						slow.add(String.format("%s fields %.2f extra %.2f", module.id(), (b - a) / 1e6, (e - b) / 1e6));
					}
				}
			}
			VeloClient.LOGGER.info("spike-probe slow modules: {}", slow);
			net.veloclient.velo.client.report.SpikeRecorder.start(60);
		}});
		for (int t = 0; t < 1200; t += 2) {
			int tick = t;
			steps.add(new Object[] {2, (Runnable) () -> {
				if (client.player == null) {
					return;
				}
				// ~40 blocks/s along x: new chunks the whole time, plus a slow turn (server-side teleport: same on every version)
				serverCommands(client, "tp @a " + (tick * 2) + " 120 0 " + ((tick * 1.5f) % 360f) + " 10");
				// proves the recorder's slow-frame sampling: one deliberately slow frame
				if (tick == 600 && Boolean.getBoolean("velo.tourSlowFrame")) {
					try {
						Thread.sleep(120);
					} catch (InterruptedException ignored) {
						Thread.currentThread().interrupt();
					}
				}
				if (tick % 300 == 260) {
					long a = System.nanoTime();
					client.setScreen(null);
					VeloClient.LOGGER.info("spike-probe close setScreen {} ms", (System.nanoTime() - a) / 1e6);
				} else if (tick % 300 == 200) {
					long a = System.nanoTime();
					var menu = net.veloclient.velo.client.gui.ModMenuScreen.forView(false);
					long b = System.nanoTime();
					client.setScreen(menu);
					VeloClient.LOGGER.info("spike-probe open: build {} ms, setScreen {} ms", (b - a) / 1e6, (System.nanoTime() - b) / 1e6);
				}
			}});
		}
		steps.add(new Object[] {200, (Runnable) () -> {
			var result = net.veloclient.velo.client.report.SpikeRecorder.last();
			try {
				Files.createDirectories(folder);
				Files.writeString(folder.resolve("spikes.txt"), result == null ? "no result" : result.summary());
				VeloClient.LOGGER.info("Velo screenshot tour: spike report saved");
			} catch (Exception e) {
				VeloClient.LOGGER.error("spike report", e);
			}
		}});
		return steps;
	}

	/** Cosmetics (wings + aura + cloak) from two sides, without and with Velo Shaders - "cosmetics look cursed with shaders". */
	private static List<Object[]> shaderCosmetics(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			respawnIfDead(client);
			net.veloclient.velo.client.cosmetics.CosmeticsCatalog.refresh(true);
			net.veloclient.velo.client.cosmetics.CapeManager.loadLibrary();
			serverCommands(client, "gamemode creative @a", "time set 6000", "weather clear", "effect clear @a");
			ModuleRegistry.get("velo-shaders").ifPresent(m -> m.setEnabled(false));
			ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			setHudHidden(client, true);
		}});
		steps.add(new Object[] {300, (Runnable) () -> {
			var wings = net.veloclient.velo.client.cosmetics.wings.WingsManager.catalog();
			String wing = System.getProperty("velo.tourWing", wings.isEmpty() ? null : wings.get(0).id());
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wing);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(System.getProperty("velo.tourAura", "crystal"));
			net.veloclient.velo.client.cosmetics.CapeManager.library().values().stream().findFirst()
					.ifPresent(net.veloclient.velo.client.cosmetics.CapeManager::setPreviewOverride);
			VeloClient.LOGGER.info("shadercosm: wing {} of {}", wing, wings.size());
		}});
		steps.add(new Object[] {200, (Runnable) () -> { }});
		for (boolean shaders : new boolean[] {false, true}) {
			String tag = shaders ? "shader" : "plain";
			steps.add(new Object[] {2, (Runnable) () -> ModuleRegistry.get("velo-shaders").ifPresent(m -> m.setEnabled(shaders))});
			steps.add(new Object[] {shaders ? 160 : 20, (Runnable) () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 160f, 3.4)});
			steps.add(new Object[] {20, (Runnable) () -> shot(client, "cosm-" + tag + "-back")});
			steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 20f, 3.4)});
			steps.add(new Object[] {20, (Runnable) () -> shot(client, "cosm-" + tag + "-front")});
		}
		return steps;
	}

	private static List<Object[]> vibeOrbit(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		String[] capes = System.getProperty("velo.tourCapes", "").split(",");
		String[] wings = System.getProperty("velo.tourWings", "").split(",");
		String[] auras = System.getProperty("velo.tourAuras", "storm,inferno,aurora").split(",");
		steps.add(new Object[] {0, (Runnable) () -> {
			net.veloclient.velo.client.cosmetics.CosmeticsCatalog.refresh(true);
			net.veloclient.velo.client.cosmetics.CapeManager.loadLibrary();
			serverCommands(client, VIBE_WORLD);
			serverCommands(client, "effect clear @s", "clear @s");
			// -Dvelo.tourSpot=x,z,yaw: stand on the ground there, facing yaw.
			String[] spot = System.getProperty("velo.tourSpot", "").split(",");
			if (spot.length == 3) {
				serverCommands(client, "spreadplayers " + spot[0] + " " + spot[1] + " 0 1 false @s", "rotate @s " + spot[2] + " 8");
			}
			ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			setHudHidden(client, true);
			//? if >=26.2 {
			/*client.options.fov().set(50);
			client.player.setXRot(12f);
			*///?}
		}});
		float[] yaw = {0f};
		// Each look: 48 frames of a slow half orbit.
		java.util.function.BiConsumer<String, Runnable> look = (prefix, dress) -> {
			float from = prefix.contains("aura") ? 125f : -62f;
			steps.add(new Object[] {60, dress});
			sequence(steps, client, prefix, 48, f -> {
				net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, from + yaw[0] + f * 2.6f, 3.6);
			});
			steps.add(new Object[] {0, (Runnable) () -> yaw[0] = yaw[0] == 0f ? -14f : 0f});
		};
		for (String cape : capes) {
			if (cape.isBlank()) {
				continue;
			}
			look.accept("orbit-cape-" + cape, () -> {
				net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(null);
				net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(null);
				net.veloclient.velo.client.cosmetics.CapeManager.library().values().stream()
						.filter(d -> d.name().equalsIgnoreCase(cape.replace('_', ' '))).findFirst()
						.ifPresent(net.veloclient.velo.client.cosmetics.CapeManager::setPreviewOverride);
			});
		}
		for (String wing : wings) {
			if (wing.isBlank()) {
				continue;
			}
			look.accept("orbit-wings-" + wing, () -> {
				net.veloclient.velo.client.cosmetics.CapeManager.clearPreviewOverride();
				net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wing);
			});
		}
		// Auras: one each, then the first one through every colour (8 frames per colour). -Dvelo.tourAuras=none skips them.
		boolean noAuras = "none".equals(auras[0]);
		for (String aura : noAuras ? new String[0] : auras) {
			look.accept("orbit-aura-" + aura, () -> {
				net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(null);
				net.veloclient.velo.client.cosmetics.aura.AuraManager.setSettings(aura, null);
				net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(aura);
			});
		}
		// every palette colour, rainbow, then one picked freely (custom)
		int colours = noAuras ? 0 : net.veloclient.velo.client.cosmetics.aura.AuraEffects.RAINBOW + 2;
		if (!noAuras) {
			steps.add(new Object[] {20, (Runnable) () -> net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(auras[0])});
		}
		sequence(steps, client, "orbit-colours", colours * 8, f -> {
			if (f % 8 == 0) {
				int idx = f / 8;
				int colour = idx == net.veloclient.velo.client.cosmetics.aura.AuraEffects.RAINBOW + 1
						? net.veloclient.velo.client.cosmetics.aura.AuraEffects.custom(0x22FFAA) : idx;
				net.veloclient.velo.client.cosmetics.aura.AuraManager.setSettings(auras[0], new net.veloclient.velo.client.cosmetics.aura.AuraEffects.Settings(1.2f, 1f, 1.3f, colour));
			}
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 150f + f * 0.9f, 3.4);
		});
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.setSettings(auras[0], null);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.clearPreview();
			net.veloclient.velo.client.cosmetics.wings.WingsManager.clearPreview();
			net.veloclient.velo.client.cosmetics.CapeManager.clearPreviewOverride();
			setHudHidden(client, false);
		}});
		return steps;
	}

	/** The Locker's Name Style page, switching through presets (10 animated frames each). */
	private static List<Object[]> vibeNames(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		String[] presets = System.getProperty("velo.tourNameStyles", "Velo,Inferno,Aurora,Rainbow,Neon Pink,Gold Rush,Glitch,Galaxy,Vaporwave,Ice & Fire").split(",");
		var screen = new net.veloclient.velo.client.gui.NameStyleScreen(null);
		steps.add(new Object[] {0, (Runnable) () -> client.setScreen(screen)});
		steps.add(new Object[] {40, (Runnable) () -> shot(client, "name-screen")});
		for (String preset : presets) {
			int index = -1;
			for (int i = 0; i < net.veloclient.velo.client.namestyle.NameStyle.PRESETS.size(); i++) {
				if (net.veloclient.velo.client.namestyle.NameStyle.PRESETS.get(i).name().equals(preset.trim())) {
					index = i;
				}
			}
			if (index < 0) {
				continue;
			}
			int pick = index;
			String slug = preset.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]+", "-");
			steps.add(new Object[] {1, (Runnable) () -> screen.presetForTour(pick)});
			sequence(steps, client, "name-" + slug, 12, f -> {
			});
		}
		return steps;
	}

	// ---- Redstone Mode short: load a .litematic, place it, paste it, build guide, materials, wiring, rewind, save ----

	private static int rx;
	private static int ry;
	private static int rz;
	private static net.veloclient.velo.client.redstone.Placements.Placement rsPlacement;
	private static final List<int[]> RS_WRONG = new ArrayList<>();

	/** Puts you (flying) at x/y/z looking at tx/ty/tz - world coordinates, feet position. */
	private static void lookFrom(MinecraftClient client, double x, double y, double z, double tx, double ty, double tz) {
		double ex = x, ey = y + 1.62, ez = z;
		float yaw = (float) Math.toDegrees(Math.atan2(-(tx - ex), tz - ez));
		float pitch = (float) -Math.toDegrees(Math.atan2(ty - ey, Math.hypot(tx - ex, tz - ez)));
		//? if >=26.2 {
		/*var p = client.player;
		p.getAbilities().flying = true;
		p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
		p.snapTo(x, y, z, yaw, pitch);
		p.setYHeadRot(yaw);
		*///?}
	}

	/** Camera path through keys {frame, x, y, z, tx, ty, tz} (relative to the base), eased between keys. */
	private static void camPath(MinecraftClient client, double[][] keys, int f) {
		int i = 0;
		while (i < keys.length - 2 && f > keys[i + 1][0]) {
			i++;
		}
		double[] a = keys[i];
		double[] b = keys[Math.min(keys.length - 1, i + 1)];
		double t = b[0] == a[0] ? 1 : Math.max(0, Math.min(1, (f - a[0]) / (b[0] - a[0])));
		t = 0.5 - 0.5 * Math.cos(Math.PI * t);
		double[] v = new double[7];
		for (int k = 1; k < 7; k++) {
			v[k] = a[k] + (b[k] - a[k]) * t;
		}
		lookFrom(client, rx + v[1], ry + v[2], rz + v[3], rx + v[4], ry + v[5], rz + v[6]);
	}

	private static void rsCommands(MinecraftClient client, String... commands) {
		String[] out = new String[commands.length];
		for (int i = 0; i < commands.length; i++) {
			// "{x+3}" style offsets from the base
			StringBuilder sb = new StringBuilder();
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([xyz])([-+]\\d+)?\\}").matcher(commands[i]);
			while (m.find()) {
				int base = switch (m.group(1)) {
					case "x" -> rx;
					case "y" -> ry;
					default -> rz;
				};
				m.appendReplacement(sb, String.valueOf(base + (m.group(2) == null ? 0 : Integer.parseInt(m.group(2)))));
			}
			m.appendTail(sb);
			out[i] = sb.toString();
		}
		serverCommands(client, out);
	}

	/** Ground height (motion blocking) at x/z, 64 when unknown. */
	private static int groundAt(MinecraftClient client, double x, double z) {
		//? if >=26.2 {
		/*return client.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
		*///?} else {
		return 64;
		//?}
	}

	/** Camera = the (flying, hidden) player: puts the eye at x/y/z looking yaw/pitch. */
	private static void camAt(MinecraftClient client, double x, double y, double z, float yaw, float pitch) {
		//? if >=26.2 {
		/*var p = client.player;
		p.getAbilities().flying = true;
		p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
		p.snapTo(x, y - 1.62, z, yaw, pitch);
		p.setYHeadRot(yaw);
		*///?}
	}

	/**
	 * Velo Shaders footage for trailers: slow, still-camera shots at golden hour around the "Chalet house" spot
	 * ({@code -Dvelo.tourSpot=x,z}): a pan over the forest into the sun, a dolly towards the house, a slide through the trees
	 * and you with wings in third person. One frame per tick = 60 fps footage.
	 */
	private static List<Object[]> shaderCinematics(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		String[] spot = System.getProperty("velo.tourSpot", "-151,2332").split(",");
		double sx = Double.parseDouble(spot[0]), sz = Double.parseDouble(spot[1]);
		int[] g = {64};
		steps.add(new Object[] {0, (Runnable) () -> {
			serverCommands(client, VIBE_WORLD);
			serverCommands(client, "time set 12350", "gamemode creative @s", "effect clear @s");
			ModuleRegistry.get("velo-shaders").ifPresent(m -> m.setEnabled(true));
			setChoice("velo-shaders", "Preset", System.getProperty("velo.tourShaderPreset", "Cinematic"));
			setHudHidden(client, true);
			//? if >=26.2 {
			/*client.options.fov().set(70);
			client.options.framerateLimit().set(60);
			*///?}
			camAt(client, sx + 40, 120, sz, 90, 10);
		}});
		steps.add(new Object[] {120, (Runnable) () -> g[0] = groundAt(client, sx, sz)});
		// 1: high over the forest, turning slowly into the sunset
		steps.add(new Object[] {2, (Runnable) () -> camAt(client, sx + 45, g[0] + 34, sz + 6, 78, 12)});
		steps.add(new Object[] {40, (Runnable) () -> { }});
		sequence(steps, client, "sh-sky", 180, f -> camAt(client, sx + 45 - f * 0.08, g[0] + 34 + f * 0.02, sz + 6, 78 + f * 0.11f, 12 - f * 0.04f));
		// 2: low dolly towards the house
		steps.add(new Object[] {2, (Runnable) () -> camAt(client, sx + 26, groundAt(client, sx + 26, sz + 12) + 3, sz + 12, 115, 2)});
		steps.add(new Object[] {40, (Runnable) () -> { }});
		sequence(steps, client, "sh-house", 180, f -> {
			double cx = sx + 26 - f * 0.05, cz = sz + 12 - f * 0.02;
			camAt(client, cx, groundAt(client, sx + 26, sz + 12) + 3.2, cz, 112 + f * 0.03f, 2 - f * 0.01f);
		});
		// 3: sliding sideways through the trees, against the sun
		steps.add(new Object[] {2, (Runnable) () -> camAt(client, sx - 30, groundAt(client, sx - 30, sz - 8) + 2.5, sz - 8, 90, -4)});
		steps.add(new Object[] {40, (Runnable) () -> { }});
		sequence(steps, client, "sh-forest", 180, f -> camAt(client, sx - 30, groundAt(client, sx - 30, sz - 8) + 2.5, sz - 8 + f * 0.035, 90 - f * 0.02f, -4));
		// 4: you in third person with wings, slow half orbit
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(System.getProperty("velo.tourWings", "phoenix"));
			ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			//? if >=26.2 {
			/*var p = client.player;
			p.getAbilities().flying = false;
			*///?}
			serverCommands(client, "tp @s " + (sx + 12) + " " + (groundAt(client, sx + 12, sz + 4) + 1) + " " + (sz + 4) + " 90 6");
		}});
		steps.add(new Object[] {40, (Runnable) () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 140f, 4.2)});
		sequence(steps, client, "sh-player", 180, f -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 140f + f * 0.25f, 4.2 - f * 0.004));
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			net.veloclient.velo.client.cosmetics.wings.WingsManager.clearPreview();
			setHudHidden(client, false);
		}});
		return steps;
	}

	/** Edit HUD Layout in Redstone Mode with a schematic loaded: drags the Schematics panel around by hand-made mouse events. */
	private static List<Object[]> rsLayout(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {40, (Runnable) () -> {
			net.veloclient.velo.client.redstone.RedstoneMode.enter();
			String file = System.getProperty("velo.tourSchematic");
			if (file != null) {
				net.veloclient.velo.client.redstone.SchematicIO.loadToClipboard(java.nio.file.Path.of(file));
			}
		}});
		steps.add(new Object[] {60, (Runnable) () -> {
			var p = net.veloclient.velo.client.redstone.Placements.following();
			if (p != null) {
				int[] feet = net.veloclient.velo.client.redstone.RmWorld.playerBlock();
				p.x = feet[0] + 10;
				p.y = feet[1];
				p.z = feet[2] + 10;
				p.locked = true;
			}
		}});
		steps.add(new Object[] {20, (Runnable) () -> shot(client, "rsl-0-world")});
		steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null))});
		steps.add(new Object[] {30, (Runnable) () -> shot(client, "rsl-1-editor")});
		//? if >=26.2 {
		/*double[] at = {0, 0};
		steps.add(new Object[] {2, (Runnable) () -> {
			var panel = net.veloclient.velo.client.redstone.RmHud.allPanels().stream().filter(h -> h instanceof net.veloclient.velo.module.Module m && m.id().equals("rm-schematics")).findFirst().orElse(null);
			var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
			if (panel == null || screen == null) {
				vibeLog("rsl: no panel/screen");
				return;
			}
			int w = Math.round(panel.width() * panel.position().scale());
			int h = Math.round(panel.height() * panel.position().scale());
			at[0] = panel.position().resolveX(screen.width, w) + 20;
			at[1] = panel.position().resolveY(screen.height, h) + 10;
			vibeLog("rsl: screen " + screen.width + "x" + screen.height + " panel " + w + "x" + h + " at " + at[0] + "," + at[1]);
			screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(at[0], at[1], new net.minecraft.client.input.MouseButtonInfo(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), false);
		}});
		for (int i = 1; i <= 12; i++) {
			int k = i;
			steps.add(new Object[] {2, (Runnable) () -> {
				var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
				double x = at[0] + k * 15, y = at[1] + k * 6;
				screen.mouseDragged(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), 15, 6);
				if (k % 4 == 0) {
					var panel = net.veloclient.velo.client.redstone.RmHud.allPanels().stream().filter(h -> h instanceof net.veloclient.velo.module.Module m && m.id().equals("rm-schematics")).findFirst().get();
					vibeLog("rsl: drag " + k + " pos " + panel.position().resolveX(screen.width, Math.round(panel.width() * panel.position().scale()))
							+ "," + panel.position().resolveY(screen.height, Math.round(panel.height() * panel.position().scale())) + " h " + panel.height());
					shot(client, "rsl-2-drag" + k);
				}
			}});
		}
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.util.ClientCompat.currentScreen().mouseReleased(new net.minecraft.client.input.MouseButtonEvent(at[0] + 180, at[1] + 72,
				new net.minecraft.client.input.MouseButtonInfo(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)))});
		*///?}
		steps.add(new Object[] {20, (Runnable) () -> shot(client, "rsl-3-released")});
		steps.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
		steps.add(new Object[] {30, (Runnable) () -> shot(client, "rsl-4-world")});
		return steps;
	}

	/** Logs where the (post-composited) cursor is for frame {@code f} of a sequence, in GUI units; {@code down} = pressed. */
	private static void cursorLog(String prefix, int f, float x, float y, boolean down) {
		vibeLog(String.format(java.util.Locale.ROOT, "cur %s %d %.1f %.1f %d", prefix, f, x, y, down ? 1 : 0));
	}

	private static float[] glide(float[] a, float[] b, float t) {
		float e = ease(t);
		return new float[] {a[0] + (b[0] - a[0]) * e, a[1] + (b[1] - a[1]) * e};
	}

	/** Spins the floating sword next to the creeper (item display, yaw in degrees). */
	private static void swordYaw(MinecraftClient client, float yaw) {
		serverCommands(client, String.format(java.util.Locale.ROOT, "data merge entity @e[type=item_display,tag=velotour,limit=1] {Rotation:[%.1ff,0f]}", yaw));
	}

	/** The world shot used before and after the pack: push in on the creeper between the sea lantern pillars. */
	private static void packsWorld(List<Object[]> steps, MinecraftClient client, String prefix) {
		double[][] keys = {{0, -2.5, 0.25, 2.6, 5.5, 1.2, 0.5}, {110, 1.6, 0.05, 1.0, 5.5, 1.3, 0.5}};
		steps.add(new Object[] {2, (Runnable) () -> {
			client.setScreen(null);
			camPath(client, keys, 0);
		}});
		steps.add(new Object[] {20, (Runnable) () -> camPath(client, keys, 0)});
		sequence(steps, client, prefix, 111, f -> {
			camPath(client, keys, f);
			swordYaw(client, -90 + f * 3.2f);
		});
	}

	/** A shader line typed into terrain.fsh (never saved; the copy is removed from the pack afterwards). */
	private static void packsCode(List<Object[]> steps, MinecraftClient client) {
		steps.add(new Object[] {4, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.openCode(client, "minecraft:shaders/core/terrain.fsh");
		}});
		// after the first frame, once the editor knows its text width (else it scrolls sideways)
		steps.add(new Object[] {6, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.code().caretForTour(90, 0)});
		steps.add(new Object[] {20, (Runnable) () -> {
		}});
		String line = "    color.rgb *= vec3(1.0, 0.35, 0.9); // velo tint\n";
		sequence(steps, client, "pk-code", 70, f -> {
			int at = Math.min(line.length(), f * 2);
			int before = Math.min(line.length(), Math.max(0, f - 1) * 2);
			if (at > before) {
				net.veloclient.velo.client.gui.packs.PackTour.code().typeForTour(line.substring(before, at));
			}
		});
	}

	/** Only the code editor shot of {@link #vibePacks}. */
	private static List<Object[]> vibePacksCode(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			lookFrom(client, -154, 126, 2331.5, -121, 131, 2331.5);
			setHudHidden(client, true);
			net.veloclient.velo.client.gui.packs.PackTour.openPacks(client);
		}});
		steps.add(new Object[] {20, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, false)});
		steps.add(new Object[] {20, (Runnable) () -> {
		}});
		packsCode(steps, client);
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.removeFile("minecraft:shaders/core/terrain.fsh")});
		return steps;
	}

	/** Resource pack editor promo: the world before, the pack menu and editors driven frame by frame, the world after the reload. */
	private static List<Object[]> vibePacks(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.resetPack();
			serverCommands(client, VIBE_WORLD);
			serverCommands(client, "gamemode creative @s", "difficulty easy", "gamerule send_command_feedback false", "effect clear @s", "clear @s",
					"spreadplayers -151 2332 0 1 false @s");
			setHudHidden(client, true);
			//? if >=26.2 {
			/*client.options.fov().set(70);
			client.options.framerateLimit().set(60);
			*///?}
		}});
		steps.add(new Object[] {50, (Runnable) () -> {
			rx = (int) Math.floor(client.player.getX());
			ry = (int) Math.floor(client.player.getY());
			rz = (int) Math.floor(client.player.getZ());
			vibeLog("packs base " + rx + " " + ry + " " + rz);
			clearChat(client);
			rsCommands(client, "kill @e[type=creeper]", "kill @e[type=item_display,tag=velotour]",
					"fill {x-3} {y} {z-5} {x+9} {y+6} {z+5} air", "fill {x-3} {y-1} {z-5} {x+9} {y-1} {z+5} grass_block",
					"fill {x+6} {y} {z-3} {x+6} {y+2} {z-3} sea_lantern", "fill {x+6} {y} {z+3} {x+6} {y+2} {z+3} sea_lantern");
			serverCommands(client, String.format(java.util.Locale.ROOT,
					"summon creeper %.1f %d %.1f {NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[90f,0f]}", rx + 5.5, ry, rz + 0.5));
			serverCommands(client, String.format(java.util.Locale.ROOT,
					"summon item_display %.1f %.2f %.1f {Tags:[\"velotour\"],item:{id:\"minecraft:diamond_sword\",count:1},item_display:\"fixed\","
							+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[1.1f,1.1f,1.1f]}}",
					rx + 4.0, ry + 1.25, rz + 2.6));
		}});
		// ---- the world before ----
		packsWorld(steps, client, "pk-world0");

		// ---- pack menu + browser ----
		steps.add(new Object[] {2, (Runnable) () -> {
			lookFrom(client, rx - 3, ry + 1, rz + 0.5, rx + 30, ry + 5, rz + 0.5);
			net.veloclient.velo.client.gui.packs.PackTour.openPacks(client);
		}});
		steps.add(new Object[] {30, (Runnable) () -> vibeLog("gui " + net.veloclient.velo.client.util.ClientCompat.currentScreen().width + " " + net.veloclient.velo.client.util.ClientCompat.currentScreen().height)});
		sequence(steps, client, "pk-menu", 40, f -> {
		});
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, true)});
		net.veloclient.velo.client.gui.packs.PackContents.Category[] cats = {
				net.veloclient.velo.client.gui.packs.PackContents.Category.BLOCKS, net.veloclient.velo.client.gui.packs.PackContents.Category.ITEMS,
				net.veloclient.velo.client.gui.packs.PackContents.Category.ENTITIES, net.veloclient.velo.client.gui.packs.PackContents.Category.PARTICLES,
				net.veloclient.velo.client.gui.packs.PackContents.Category.PAINTINGS, net.veloclient.velo.client.gui.packs.PackContents.Category.INTERFACE,
				net.veloclient.velo.client.gui.packs.PackContents.Category.ENVIRONMENT};
		// every category once so their thumbnails are loaded before the frames
		for (var c : cats) {
			steps.add(new Object[] {25, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true, c)});
		}
		steps.add(new Object[] {25, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true, cats[0])});
		sequence(steps, client, "pk-cats", cats.length * 6, f -> {
			if (f % 6 == 0) {
				net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true, cats[f / 6]);
			}
		});
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true,
				net.veloclient.velo.client.gui.packs.PackContents.Category.ITEMS)});
		// scroll down once so thumbnails further down are loaded too
		steps.add(new Object[] {20, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browser().scrollForTour(1400)});
		steps.add(new Object[] {40, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.browser().scrollForTour(0)});
		sequence(steps, client, "pk-scroll", 90, f -> net.veloclient.velo.client.gui.packs.PackTour.browser().scrollForTour(1400 * ease(f / 89f)));
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.browser().scrollForTour(0);
			net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true, net.veloclient.velo.client.gui.packs.PackContents.Category.ENTITIES);
		}});
		String query = "creeper";
		sequence(steps, client, "pk-search", 40, f -> {
			if (f >= 4 && f < 4 + query.length() * 3 && (f - 4) % 3 == 0) {
				net.veloclient.velo.client.gui.packs.PackTour.browser().searchForTour(query.substring(0, (f - 4) / 3 + 1));
			}
		});

		// ---- creeper: red eyes ----
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.browser().searchForTour("");
			net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/entity/creeper/creeper.png", false, false);
		}});
		steps.add(new Object[] {40, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.toolForTour("PENCIL", 1);
			ed.colorForTour(0xFFFF2B36);
			ed.viewForTour(0, 0, 0);
			ed.previewForTour(0, 6, 1.25f);
		}});
		int[][] eyes = {{9, 10}, {10, 10}, {9, 11}, {10, 11}, {13, 10}, {14, 10}, {13, 11}, {14, 11}};
		int[] eyeColors = {0xFFFF4A52, 0xFFFF4A52, 0xFFD3101C, 0xFFD3101C, 0xFFFF4A52, 0xFFFF4A52, 0xFFD3101C, 0xFFD3101C};
		float[] fitZoom = new float[1];
		sequence(steps, client, "pk-eyes", 170, f -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			if (f == 0) {
				float[] a = ed.screenPointForTour(0, 0);
				float[] b = ed.screenPointForTour(1, 0);
				fitZoom[0] = b[0] - a[0];
			}
			// zoom from the whole texture onto the face, paint, zoom back out
			float z;
			if (f < 22) {
				float e = ease(f / 21f);
				z = fitZoom[0] + (34 - fitZoom[0]) * e;
				ed.viewForTour(z, 32 + (12 - 32) * e, 16 + (12 - 16) * e);
			} else if (f >= 140) {
				float e = ease((f - 140) / 29f);
				z = 34 + (fitZoom[0] - 34) * e;
				ed.viewForTour(z, 12 + (32 - 12) * e, 12 + (16 - 12) * e);
			} else {
				ed.viewForTour(34, 12, 12);
			}
			ed.previewForTour(-18 + f * 0.22f, 6, 1.25f);
			// eight pixels, 13 frames each: glide over, press on frame 8
			float[] cur;
			boolean down = false;
			if (f < 24) {
				float[] from = {ed.width * 0.62f, ed.height * 0.78f};
				cur = glide(from, ed.screenPointForTour(eyes[0][0] + 0.5f, eyes[0][1] + 0.5f), f / 23f);
			} else if (f < 24 + eyes.length * 13) {
				int k = (f - 24) / 13;
				int g = (f - 24) % 13;
				float[] at = ed.screenPointForTour(eyes[k][0] + 0.5f, eyes[k][1] + 0.5f);
				float[] prev = k == 0 ? at : ed.screenPointForTour(eyes[k - 1][0] + 0.5f, eyes[k - 1][1] + 0.5f);
				cur = glide(prev, at, Math.min(1, g / 7f));
				if (g == 8) {
					ed.colorForTour(eyeColors[k]);
					ed.strokeForTour(eyes[k][0], eyes[k][1], eyes[k][0], eyes[k][1], true);
				}
				down = g >= 8 && g <= 10;
			} else {
				int[] last = eyes[eyes.length - 1];
				cur = ed.screenPointForTour(last[0] + 0.5f, last[1] + 0.5f);
				cur = glide(cur, new float[] {cur[0] + 40, cur[1] + 60}, (f - 128) / 20f);
			}
			cursorLog("pk-eyes", f, cur[0], cur[1], down);
		});
		// a full turn of the creeper with its new eyes
		sequence(steps, client, "pk-creeper3d", 120, f -> net.veloclient.velo.client.gui.packs.PackTour.editor().previewForTour(-40 + f * 3f, 8, 1.3f));
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.editor().saveForTour()});

		// ---- diamond sword: magic wand + colorize ----
		steps.add(new Object[] {4, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/item/diamond_sword.png", false, false)});
		steps.add(new Object[] {40, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.toolForTour("WAND", 1);
			ed.viewForTour(0, 0, 0);
			ed.previewForTour(30, 10, 1.1f);
			ed.colorForTour(0xFFE3262B);
		}});
		sequence(steps, client, "pk-wand", 36, f -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.previewForTour(30 + f * 2.5f, 10, 1.1f);
			float[] at = ed.screenPointForTour(12.5f, 3.5f);
			float[] cur = glide(new float[] {at[0] + 90, at[1] + 80}, at, f / 16f);
			if (f == 18) {
				ed.wandForTour(12, 3, 0.3f);
			}
			cursorLog("pk-wand", f, cur[0], cur[1], f >= 18 && f <= 20);
		});
		sequence(steps, client, "pk-swordhue", 90, f -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.previewForTour(120 + f * 2.5f, 10, 1.1f);
			float hue = 185 + 175 * ease(f / 80f);
			ed.filterForTour("COLORIZE", hue % 360, 0.85f, 0.02f);
		});
		steps.add(new Object[] {2, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.filterForTour("COLORIZE", 358, 0.85f, 0.02f);
			ed.applyFilterForTour();
			ed.deselectForTour();
			ed.tabForTour(0);
		}});
		sequence(steps, client, "pk-sword3d", 90, f -> net.veloclient.velo.client.gui.packs.PackTour.editor().previewForTour(f * 4f, 12, 1.15f));
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.editor().saveForTour()});

		// ---- sea lantern: colorize every frame, then play the animation ----
		steps.add(new Object[] {4, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openEditor(client, "minecraft:textures/block/sea_lantern.png", false, false)});
		steps.add(new Object[] {40, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.viewForTour(0, 0, 0);
			ed.previewForTour(35, 28, 1f);
			ed.colorForTour(0xFFB04DFF);
			ed.filterForTour("COLORIZE", 0, 0.8f, 0.05f);
		}});
		sequence(steps, client, "pk-hue", 140, f -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.filterForTour("COLORIZE", (f * 360f / 120f) % 360, 0.8f, 0.05f);
		});
		steps.add(new Object[] {2, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.filterForTour("COLORIZE", 278, 0.8f, 0.05f);
			ed.applyFilterForTour();
			ed.tabForTour(0);
			ed.playForTour(true);
		}});
		steps.add(new Object[] {20, (Runnable) () -> {
		}});
		sequence(steps, client, "pk-anim", 120, f -> net.veloclient.velo.client.gui.packs.PackTour.editor().previewForTour(35 + f * 3f, 26, 1.05f));
		steps.add(new Object[] {2, (Runnable) () -> {
			var ed = net.veloclient.velo.client.gui.packs.PackTour.editor();
			ed.playForTour(false);
			ed.saveForTour();
		}});

		// ---- sounds: trim the menu music, play it ----
		steps.add(new Object[] {4, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, true);
			net.veloclient.velo.client.gui.packs.PackTour.browserCategory(true, net.veloclient.velo.client.gui.packs.PackContents.Category.SOUNDS);
		}});
		sequence(steps, client, "pk-sounds", 40, f -> net.veloclient.velo.client.gui.packs.PackTour.browser().scrollForTour(f < 10 ? 0 : 500 * ease((f - 10) / 29f)));
		steps.add(new Object[] {4, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.openSound(client, "minecraft:music.menu")});
		steps.add(new Object[] {120, (Runnable) () -> {
		}});
		sequence(steps, client, "pk-sound", 120, f -> {
			var snd = net.veloclient.velo.client.gui.packs.PackTour.sound();
			if (f < 50) {
				float e = ease(f / 49f);
				snd.trimForTour(48 * e, 306.5 - 96 * e);
			}
			if (f == 52) {
				snd.playForTour();
			}
		});
		steps.add(new Object[] {2, (Runnable) net.veloclient.velo.client.gui.packs.AudioPreview::stop});

		packsCode(steps, client);
		steps.add(new Object[] {2, (Runnable) () -> {
			net.veloclient.velo.client.gui.packs.PackTour.removeFile("minecraft:shaders/core/terrain.fsh");
			net.veloclient.velo.client.gui.packs.PackTour.openBrowser(client, false);
			net.veloclient.velo.client.gui.packs.PackTour.browserCategory(false, net.veloclient.velo.client.gui.packs.PackContents.Category.BLOCKS);
		}});
		steps.add(new Object[] {20, (Runnable) () -> {
		}});
		sequence(steps, client, "pk-inpack", 30, f -> {
		});

		// ---- apply + reload, then the same world shot ----
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.gui.packs.PackTour.applyAndReload()});
		steps.add(new Object[] {200, (Runnable) () -> client.setScreen(null)});
		packsWorld(steps, client, "pk-world1");
		// close-up orbit around the creeper's new eyes
		sequence(steps, client, "pk-orbit", 120, f -> {
			double ang = Math.toRadians(180 - 50 + 100 * ease(f / 119f));
			double r = 2.3;
			lookFrom(client, rx + 5.5 + Math.cos(ang) * r, ry - 0.1, rz + 0.5 + Math.sin(ang) * r, rx + 5.5, ry + 1.35, rz + 0.5);
			swordYaw(client, f * 3.2f);
		});
		return steps;
	}

	private static List<Object[]> redstoneShort(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		String schematic = System.getProperty("velo.tourSchematic", "1-pumpkin-2-mel-z3hupun1.litematic");
		var rs = new Object() {
			net.veloclient.velo.client.redstone.SchematicPickScreen pick;
			net.veloclient.velo.client.redstone.SchematicSaveScreen save;
		};
		// ---- setup: a fresh flat spot, daytime, no chat spam ----
		steps.add(new Object[] {0, (Runnable) () -> {
			serverCommands(client, "gamemode creative @s", "gamerule send_command_feedback false", "time set 5000", "weather clear",
					"gamerule advance_time false", "gamerule advance_weather false",
					"spreadplayers " + (8000 + (System.currentTimeMillis() / 1000 % 400) * 200) + " 6000 0 1 false @s");
			setHudHidden(client, false);
			//? if >=26.2 {
			/*client.options.fov().set(60);
			// 60 fps is plenty for one shot per tick and keeps the rest of the PC usable
			client.options.framerateLimit().set(60);
			*///?}
		}});
		steps.add(new Object[] {60, (Runnable) () -> {
			rx = (int) Math.floor(client.player.getX());
			ry = (int) Math.floor(client.player.getY());
			rz = (int) Math.floor(client.player.getZ());
			vibeLog("rs base " + rx + " " + ry + " " + rz);
			clearChat(client);
			net.veloclient.velo.client.redstone.RmSettings.get().pasteSpeed = 90;
			// wiring set: a lever on stone, a lamp further on, two walls in the way
			rsCommands(client, "setblock {x+18} {y} {z+8} stone", "setblock {x+18} {y+1} {z+8} lever[face=floor,facing=south]",
					"setblock {x+31} {y} {z+29} redstone_lamp",
					"fill {x+21} {y} {z+14} {x+29} {y+2} {z+14} stone_bricks", "fill {x+24} {y} {z+21} {x+33} {y+2} {z+21} stone_bricks");
			net.veloclient.velo.client.redstone.RedstoneMode.enter();
			lookFrom(client, rx + 0.5, ry + 6, rz - 6, rx + 0.5, ry, rz + 39.5);
		}});
		// ---- 1. pick the schematic (search) ----
		steps.add(new Object[] {40, (Runnable) () -> {
			clearChat(client);
			rs.pick = new net.veloclient.velo.client.redstone.SchematicPickScreen(null);
			client.setScreen(rs.pick);
		}});
		String query = "pumpkin";
		sequence(steps, client, "rs-pick", 54, f -> {
			if (f >= 14 && f < 14 + query.length() * 3 && (f - 14) % 3 == 0) {
				typeForTour(client, query.substring(0, (f - 14) / 3 + 1));
			}
		});
		// ---- 2. it follows your crosshair, then locks ----
		steps.add(new Object[] {2, (Runnable) () -> {
			client.setScreen(null);
			net.veloclient.velo.client.redstone.SchematicIO.loadToClipboard(net.veloclient.velo.client.redstone.SchematicIO.litematicFolder().resolve(schematic));
			lookFrom(client, rx + 0.5, ry + 9, rz + 2, rx - 34, ry, rz + 62);
		}});
		double[][] place = {{0, .5, 9, 2, -34, 0, 62}, {50, .5, 8, 6, .5, 0, 39.5}, {70, .5, 8, 5, .5, 4, 39.5}};
		steps.add(new Object[] {25, (Runnable) () -> rsPlacement = net.veloclient.velo.client.redstone.Placements.following()});
		sequence(steps, client, "rs-place", 72, f -> {
			camPath(client, place, f);
			if (f == 52 && rsPlacement != null) {
				var v = rsPlacement.view();
				rsPlacement.x = rx - v.sx / 2;
				rsPlacement.y = ry;
				rsPlacement.z = rz + 22;
				rsPlacement.locked = true;
				vibeLog("rs placement " + v.sx + " " + v.sy + " " + v.sz);
			}
		});
		// ---- 3. paste it, orbiting ----
		sequence(steps, client, "rs-paste", 150, f -> {
			var p = rsPlacement;
			if (p == null) {
				return;
			}
			var v = p.view();
			double cx = p.x - rx + v.sx / 2.0, cz = p.z - rz + v.sz / 2.0;
			double ang = Math.toRadians(-118 + f * 0.36);
			double r = 34 - f * 0.03;
			double y = 9 + f * 0.05;
			lookFrom(client, rx + cx + Math.cos(ang) * r, ry + y, rz + cz + Math.sin(ang) * r, rx + cx, ry + v.sy * 0.42, rz + cz);
			if (f == 6) {
				net.veloclient.velo.client.redstone.RmOps.paste(v, p.x, p.y, p.z);
			}
		});
		// ---- 4. build guide: some wrong and missing blocks on the front ----
		steps.add(new Object[] {30, (Runnable) () -> {
			var p = rsPlacement;
			var v = p.view();
			RS_WRONG.clear();
			List<String> cmds = new ArrayList<>();
			int n = 0;
			for (int y = 1; y < Math.min(6, v.sy) && n < 7; y++) {
				for (int dx = 0; dx < v.sx && n < 7; dx += 3) {
					int x = p.x + (v.sx / 2 + (dx % 2 == 0 ? dx / 2 : -dx / 2)) % v.sx;
					int z = p.z;
					Object want = net.veloclient.velo.client.redstone.Placements.stateAt(x, p.y + y, z);
					if (want != null && !net.veloclient.velo.client.redstone.RmWorld.isAir(want)) {
						cmds.add("setblock " + x + " " + (p.y + y) + " " + z + (n % 3 == 2 ? " air" : n % 2 == 0 ? " minecraft:stone" : " minecraft:oak_planks"));
						RS_WRONG.add(new int[] {x, p.y + y, z, n % 3 == 2 ? 0 : 1});
						n++;
					}
				}
			}
			serverCommands(client, cmds.toArray(new String[0]));
			vibeLog("rs wrong " + RS_WRONG.size());
		}});
		sequence(steps, client, "rs-guide", 100, f -> {
			var p = rsPlacement;
			int[] w = RS_WRONG.stream().filter(a -> a[3] == 1).findFirst().orElse(new int[] {p.x + 10, p.y + 2, p.z, 1});
			double tx = w[0] + .5 - rx, ty = w[1] + .5 - ry, tz = w[2] + .5 - rz;
			double[][] keys = {{0, tx - 9, ty + 4, tz - 16, tx, ty, tz}, {60, tx - 1.2, ty - 1.4, tz - 3.6, tx, ty, tz}, {100, tx - .4, ty - 1.3, tz - 3.4, tx, ty, tz}};
			camPath(client, keys, f);
		});
		// ---- 5. material list ----
		steps.add(new Object[] {2, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.redstone.MaterialListScreen(rsPlacement))});
		sequence(steps, client, "rs-materials", 50, f -> {
		});
		// ---- 6. wiring: lever to lamp, around the walls ----
		steps.add(new Object[] {2, (Runnable) () -> {
			client.setScreen(null);
			net.veloclient.velo.client.redstone.RedstoneMode.selectTool(net.veloclient.velo.client.redstone.RmState.Tool.WIRE);
			net.veloclient.velo.client.redstone.RedstoneMode.setToolSlot(true);
		}});
		double[][] wire = {{0, 13, 6, -2, 18.5, .5, 8.5}, {22, 15, 4, 2, 18.5, .5, 8.5}, {55, 26, 6, 18, 31.5, .5, 29.5}, {85, 25, 22, 12, 25, 0, 20},
				{125, 25, 22, 12, 25, 0, 20}, {150, 27, 4, 23, 31.5, .5, 29.5}, {175, 27.5, 3.5, 24, 31.5, .5, 29.5}};
		sequence(steps, client, "rs-wire", 176, f -> {
			camPath(client, wire, f);
			if (f == 22) {
				net.veloclient.velo.client.redstone.RmState.wireStart = new int[] {rx + 18, ry, rz + 8, 5};
			} else if (f == 55) {
				net.veloclient.velo.client.redstone.RmState.wireEnd = new int[] {rx + 31, ry, rz + 29, 2};
				net.veloclient.velo.client.redstone.Wiring.plan(false);
			} else if (f == 110) {
				net.veloclient.velo.client.redstone.Wiring.build();
			} else if (f == 150) {
				rsCommands(client, "setblock {x+18} {y+1} {z+8} lever[face=floor,facing=south,powered=true]");
			} else if (f == 151) {
				// a command-set lever doesn't update the wire; swapping the block under it does
				rsCommands(client, "setblock {x+18} {y} {z+8} smooth_stone");
			}
		});
		// ---- 7. blow up a corner, then rewind it ----
		steps.add(new Object[] {2, (Runnable) () -> {
			var p = rsPlacement;
			var v = p.view();
			net.veloclient.velo.client.redstone.RedstoneMode.selectTool(net.veloclient.velo.client.redstone.RmState.Tool.SELECT);
			net.veloclient.velo.client.redstone.RmState.cornerA = new int[] {p.x - 3, p.y, p.z - 4};
			net.veloclient.velo.client.redstone.RmState.cornerB = new int[] {p.x + v.sx + 2, p.y + Math.min(v.sy, 16), p.z + 10};
		}});
		sequence(steps, client, "rs-rewind", 150, f -> {
			var p = rsPlacement;
			var v = p.view();
			double cx = p.x - rx + v.sx / 2.0, cz = p.z - rz;
			double[][] keys = {{0, cx - 9, 7, cz - 17, cx, 5, cz + 3}, {150, cx - 4, 6, cz - 13, cx, 5, cz + 3}};
			camPath(client, keys, f);
			if (f == 2) {
				net.veloclient.velo.client.redstone.Timeline.toggle();
			} else if (f == 6) {
				int mx = p.x + v.sx / 2;
				serverCommands(client, "summon tnt " + (mx - 4) + " " + (p.y + 2) + " " + (p.z + 1) + " {fuse:24}",
						"summon tnt " + (mx + 3) + " " + (p.y + 3) + " " + (p.z + 1) + " {fuse:26}",
						"summon tnt " + mx + " " + (p.y + 6) + " " + (p.z + 1) + " {fuse:25}",
						"summon tnt " + (mx - 2) + " " + (p.y + 9) + " " + (p.z + 1) + " {fuse:27}",
						"summon tnt " + (mx + 2) + " " + (p.y + 1) + " " + (p.z + 2) + " {fuse:24}",
						"summon tnt " + (mx + 5) + " " + (p.y + 7) + " " + (p.z + 1) + " {fuse:28}");
			} else if (f == 70) {
				net.veloclient.velo.client.redstone.Timeline.toggle();
			} else if (f >= 85 && f <= 140) {
				net.veloclient.velo.client.redstone.Timeline.seekFraction(1 - ease((f - 85) / 55f));
			}
		});
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.redstone.Timeline.toggle()});
		// ---- your player, third person, by the lit lamp with the farm behind ----
		steps.add(new Object[] {4, (Runnable) () -> {
			//? if >=26.2 {
			/*client.player.getAbilities().flying = false;
			*///?}
			lookFrom(client, rx + 27.5, ry, rz + 26.5, rx + 0.5, ry + 8, rz + 30);
			ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
		}});
		sequence(steps, client, "rs-me", 90, f -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 150f + f * 0.9f, 4.2));
		steps.add(new Object[] {2, (Runnable) () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f)});
		// ---- 8. save it for Litematica friends ----
		steps.add(new Object[] {10, (Runnable) () -> {
			var p = rsPlacement;
			var v = p.view();
			net.veloclient.velo.client.redstone.RmState.cornerA = new int[] {p.x, p.y, p.z};
			net.veloclient.velo.client.redstone.RmState.cornerB = new int[] {p.x + v.sx - 1, p.y + v.sy - 1, p.z + v.sz - 1};
			double cx = p.x + v.sx / 2.0, cz = p.z + v.sz / 2.0;
			lookFrom(client, cx - 30, p.y + 20, cz - 30, cx, p.y + 6, cz);
			rs.save = new net.veloclient.velo.client.redstone.SchematicSaveScreen();
			client.setScreen(rs.save);
		}});
		sequence(steps, client, "rs-save", 60, f -> {
			if (f == 3) {
				typeForTour(client, "pumpkin-melon-farm");
			} else if (f == 24) {
				rs.save.litematicForTour(true);
			}
		});
		return steps;
	}

	private static void runScenes(MinecraftClient client, int t) {
		if (t < 120) {
			return;
		}
		if (queue == null) {
			queue = new java.util.ArrayDeque<>();
			for (String name : SCENES.split(",")) {
				queue.addAll(scene(client, name.trim()));
				queue.add(new Object[] {2, (Runnable) () -> client.setScreen(null)});
			}
			queue.add(new Object[] {10, (Runnable) () -> stop(client)});
			nextAt = t;
		}
		// After a hitch the game runs the missed ticks back to back without drawing in between; skip
		// those, so frame sequences never shoot the same picture twice or jump the camera.
		long now = System.nanoTime();
		if (now - lastSceneTick < 30_000_000L) {
			return;
		}
		lastSceneTick = now;
		while (!queue.isEmpty() && t >= nextAt + (int) queue.peek()[0]) {
			Object[] step = queue.poll();
			nextAt = t;
			((Runnable) step[1]).run();
			if ((int) step[0] > 0) {
				break;
			}
		}
	}

	private static long lastSceneTick;

	private static final String[][] DEMO_FRIENDS = {
			{"069a79f444e94726a5befca90e38aaf5", "Notch", "server", "play.hypixel.net"},
			{"853c80ef3c3749fdaa49938b674adae6", "jeb_", "singleplayer", "Survival Island"},
			{"61699b2ed3274a019f1e0ea8c3f06bc6", "Dinnerbone", "launcher", null},
			{"e6b5c088068044df9e1b9bf11792291b", "Grumm", null, null},
	};

	private static void loadDemoParty(MinecraftClient client) {
		String me = client.player.getUuid().toString().replace("-", "");
		com.google.gson.JsonObject party = new com.google.gson.JsonObject();
		party.addProperty("id", "tour");
		party.addProperty("leader", me);
		com.google.gson.JsonArray members = new com.google.gson.JsonArray();
		String[][] rows = {{me, client.player.getName().getString(), "true", "server", "luckysmp.net"},
				{DEMO_FRIENDS[0][0], "Notch", "true", "server", "play.hypixel.net - Bedwars Solo queue"},
				{"e6b5c088068044df9e1b9bf11792291b", "Grumm", "false", null, null}};
		for (String[] row : rows) {
			com.google.gson.JsonObject m = new com.google.gson.JsonObject();
			m.addProperty("uuid", row[0]);
			m.addProperty("name", row[1]);
			m.addProperty("online", Boolean.parseBoolean(row[2]));
			m.addProperty("leader", row[0].equals(me));
			if (row[3] != null) {
				m.addProperty("activity", row[3]);
				m.addProperty("detail", row[4]);
			}
			members.add(m);
		}
		party.add("members", members);
		com.google.gson.JsonArray invited = new com.google.gson.JsonArray();
		com.google.gson.JsonObject inv = new com.google.gson.JsonObject();
		inv.addProperty("uuid", "61699b2ed3274a019f1e0ea8c3f06bc6");
		inv.addProperty("name", "Dinnerbone");
		invited.add(inv);
		party.add("invited", invited);
		com.google.gson.JsonArray chat = new com.google.gson.JsonArray();
		String[][] lines = {{"system", "", "", "Notch joined the party"}, {"chat", DEMO_FRIENDS[0][0], "Notch", "ready when you are"},
				{"chat", me, client.player.getName().getString(), "two minutes, finishing my farm"}, {"chat", DEMO_FRIENDS[0][0], "Notch", "gg let's go"}};
		for (String[] line : lines) {
			com.google.gson.JsonObject l = new com.google.gson.JsonObject();
			l.addProperty("kind", line[0]);
			l.addProperty("from", line[1]);
			l.addProperty("name", line[2]);
			l.addProperty("text", line[3]);
			l.addProperty("time", System.currentTimeMillis());
			chat.add(l);
		}
		party.add("chat", chat);
		SocialClient.loadDemoParty(party);
	}

	private static void prepare(MinecraftClient client) {
		// Demo friends.
		SocialClient.State state = new SocialClient.State();
		state.me = new SocialClient.Me();
		state.me.uuid = client.player.getUuid().toString().replace("-", "");
		state.me.username = client.player.getName().getString();
		List<SocialClient.Friend> friends = new ArrayList<>();
		for (String[] row : DEMO_FRIENDS) {
			SocialClient.Friend friend = new SocialClient.Friend();
			friend.uuid = row[0];
			friend.username = row[1];
			friend.online = row[2] != null;
			if (row[2] != null) {
				friend.activity = new SocialClient.Activity();
				friend.activity.kind = row[2];
				friend.activity.detail = row[3];
			}
			friend.lastSeen = System.currentTimeMillis() - 3 * 3600_000L;
			friend.unread = row[1].equals("jeb_") ? 2 : 0;
			friends.add(friend);
		}
		state.friends = friends;
		SocialClient.Request request = new SocialClient.Request();
		request.uuid = "7125ba8b1c864508b92bb5c042ccfe2b";
		request.username = "KrisJelbring";
		request.time = System.currentTimeMillis() - 5 * 60_000;
		state.incoming = List.of(request);
		SocialClient.Request outgoing = new SocialClient.Request();
		outgoing.uuid = "f8cdb6839e9043eea81939f85d9c5d69";
		outgoing.username = "Marc";
		outgoing.time = System.currentTimeMillis() - 26 * 3600_000L;
		state.outgoing = List.of(outgoing);
		state.blocked = List.of();
		Map<String, List<SocialClient.Message>> conversations = new HashMap<>();
		List<SocialClient.Message> chat = new ArrayList<>();
		long now = System.currentTimeMillis();
		chat.add(message(DEMO_FRIENDS[0][0], state.me.uuid, "yo, you on tonight?", now - 40 * 60_000));
		chat.add(message(state.me.uuid, DEMO_FRIENDS[0][0], "yeah, just finishing my base", now - 39 * 60_000));
		chat.add(message(DEMO_FRIENDS[0][0], state.me.uuid, "nice - I'm in the bedwars queue on hypixel, join me when you're done", now - 3 * 60_000));
		SocialClient.Message shared = message(state.me.uuid, DEMO_FRIENDS[0][0], "Shared a waypoint: Base", now - 2 * 60_000);
		shared.kind = "waypoint";
		shared.waypoint = Map.of("name", "Base", "x", 214.5, "y", 71.0, "z", -388.5, "dimension", "minecraft:overworld", "color", 0xFF0090FF, "icon", "home");
		chat.add(shared);
		SocialClient.Message theirs = message(DEMO_FRIENDS[0][0], state.me.uuid, "Shared a waypoint: Ancient City", now - 60_000);
		theirs.kind = "waypoint";
		theirs.waypoint = Map.of("name", "Ancient City", "x", -1204.0, "y", -42.0, "z", 655.0, "dimension", "minecraft:overworld", "color", 0xFF12A594, "icon", "spawner");
		chat.add(theirs);
		conversations.put(DEMO_FRIENDS[0][0], chat);
		SocialClient.loadDemo(state, conversations);

		// Demo background session.
		BackgroundQueueManager.addDemoSession("2b2t", "2b2t.org", 214,
				List.of("! Running in the background - you're still connected.", "<Steve> anyone selling elytras?",
						"Position in queue: 216", "<Alex> 2b2t is full again lol", "Position in queue: 214",
						"> /msg Alex o/", "Alex whispers to you: hey!"), "Position in queue: 214 - estimated time: 18m");
		demoQueueKey = "2b2t";

		// Sample waypoints around the player.
		double x = Math.floor(client.player.getX());
		double y = Math.floor(client.player.getY());
		double z = Math.floor(client.player.getZ());
		String world = WaypointManager.currentWorldKey();
		String dimension = net.veloclient.velo.client.util.ClientCompat.dimensionId();
		if (world != null && WaypointManager.inWorld(world).isEmpty()) {
			WaypointManager.add(new Waypoint("Base", world, dimension, x + 18.5, y, z - 34.5, 0xFF0090FF, "home"));
			WaypointManager.add(new Waypoint("Diamond Mine", world, dimension, x - 42.5, y - 3, z - 70.5, 0xFF12A594, "pickaxe"));
			WaypointManager.add(new Waypoint("Villager Trading", world, dimension, x + 75.5, y + 2, z - 160.5, 0xFF46A758, "village"));
			WaypointManager.add(new Waypoint("Nether Portal", world, dimension, x - 140.5, y, z - 420.5, 0xFF8E4EC6, "portal"));
			WaypointManager.add(new Waypoint("Spawn", world, dimension, x + 900.5, y, z + 40.5, 0xFFFFC53D, WaypointIcons.NONE));
			WaypointManager.recordDeath(x - 12, y, z - 22);
		}

		// HUD modules worth showing.
		for (String id : List.of("held-item", "totem-counter", "armor-durability", "minimap", "waypoints", "friends")) {
			ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
		}
		equipDemoItems(client);
	}

	private static net.veloclient.velo.client.gui.VeloStatsScreen statsForTour;

	private static void setColor(String moduleId, String label, int value) {
		ModuleRegistry.get(moduleId).ifPresent(m -> {
			if (m instanceof net.veloclient.velo.module.Configurable configurable) {
				for (var field : configurable.configFields()) {
					if (field instanceof net.veloclient.velo.module.ConfigField.ColorField color && color.label().equals(label)) {
						color.set().accept(value);
					}
				}
			}
		});
	}

	private static String screenName(MinecraftClient client) {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		return screen == null ? "none (game)" : screen.getClass().getSimpleName();
	}

	/** Looks down by {@code pitch} degrees (so the crosshair hits the ground for placements). */
	private static void aim(MinecraftClient client, float pitch) {
		//? if >=26.2 {
		/*client.player.setXRot(pitch);
		*///?}
	}

	/** Types into the focused text field of the open screen. */
	private static void typeForTour(MinecraftClient client, String text) {
		//? if >=26.2 {
		/*if (client.gui.screen() != null && client.gui.screen().getFocused() instanceof net.minecraft.client.gui.components.EditBox box) {
			box.setValue(text);
		}
		*///?}
	}

	private static void toggleF3(MinecraftClient client, boolean on) {
		//? if >=26.2 {
		/*client.debugEntries.setOverlayVisible(on);
		*///?}
	}

	private static void openVanillaAdvancements(MinecraftClient client) {
		//? if >=26.2 {
		/*client.gui.setScreen(new net.minecraft.client.gui.screens.advancements.AdvancementsScreen(client.getConnection().getAdvancements(),
				client.gui.screen()));
		*///?}
	}

	/** "hud" scene: a few effects and damaged diamond armor so Potion Timers and Armor have something to show. */
	private static void hudSetup(MinecraftClient client) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		String name = client.player.getGameProfile().name();
		if (server != null) {
			server.execute(() -> {
				var source = server.createCommandSourceStack();
				for (String command : List.of("effect give " + name + " minecraft:speed 300 1", "effect give " + name + " minecraft:strength 102",
						"effect give " + name + " minecraft:fire_resistance 8", "time set day", "weather clear",
						"item replace entity " + name + " armor.head with minecraft:diamond_helmet[minecraft:damage=40]",
						"item replace entity " + name + " armor.chest with minecraft:diamond_chestplate[minecraft:damage=300]",
						"item replace entity " + name + " armor.legs with minecraft:diamond_leggings[minecraft:damage=420]",
						"item replace entity " + name + " armor.feet with minecraft:diamond_boots[minecraft:damage=10]")) {
					server.getCommands().performPrefixedCommand(source, command);
				}
			});
		}
		*///?}
	}

	private static void giveShulker(MinecraftClient client) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		var uuid = client.player.getUUID();
		if (server != null) {
			server.execute(() -> {
				var player = server.getPlayerList().getPlayer(uuid);
				if (player == null) {
					return;
				}
				var items = new java.util.ArrayList<net.minecraft.world.item.ItemStack>();
				net.minecraft.world.item.Item[] pool = {net.minecraft.world.item.Items.DIAMOND, net.minecraft.world.item.Items.GOLDEN_APPLE,
						net.minecraft.world.item.Items.ENDER_PEARL, net.minecraft.world.item.Items.OAK_LOG, net.minecraft.world.item.Items.TORCH,
						net.minecraft.world.item.Items.DIAMOND_PICKAXE, net.minecraft.world.item.Items.COOKED_BEEF, net.minecraft.world.item.Items.REDSTONE};
				for (int i = 0; i < 27; i++) {
					items.add(i % 4 == 3 ? net.minecraft.world.item.ItemStack.EMPTY
							: new net.minecraft.world.item.ItemStack(pool[i % pool.length], 1 + (i * 7) % 64 % pool[i % pool.length].getDefaultMaxStackSize()));
				}
				var box = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DYED_SHULKER_BOX.purple());
				box.set(net.minecraft.core.component.DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.fromItems(items));
				player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
				player.getInventory().setItem(9, box);
				player.getInventory().setItem(10, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, 12));
			});
		}
		*///?}
	}

	/** Opens the recipe book of the open inventory screen, the way its button does (26.2+: reflection on the component). */
	private static void toggleRecipeBook(MinecraftClient client) {
		//? if >=26.2 {
		/*Object screen = client.gui.screen();
		try {
			for (Class<?> c = screen.getClass(); c != null; c = c.getSuperclass()) {
				for (var field : c.getDeclaredFields()) {
					if (field.getType().getSimpleName().equals("RecipeBookComponent")) {
						field.setAccessible(true);
						Object book = field.get(screen);
						if (!(boolean) book.getClass().getMethod("isVisible").invoke(book)) {
							book.getClass().getMethod("toggleVisibility").invoke(book);
						}
						// what the book's button does next: re-place the screen around the open book
						((net.minecraft.client.gui.screens.Screen) screen).resize(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
						return;
					}
				}
			}
		} catch (ReflectiveOperationException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Tour: couldn't open the recipe book", e);
		}
		*///?}
	}

	private static void openInventory(MinecraftClient client) {
		//? if >=26.2 {
		/*client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));
		*///?}
	}

	private static void shulkerTour(MinecraftClient client, boolean pinned) {
		//? if >=26.2 {
		/*if (client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen) {
			for (var slot : screen.getMenu().slots) {
				if (net.veloclient.velo.client.modules.qol.ShulkerPreview.isShulker(slot.getItem())) {
					net.veloclient.velo.client.modules.qol.ShulkerPreview.tourShow(screen, slot, pinned);
					return;
				}
			}
		}
		*///?}
	}

	private static void postfxCommand(MinecraftClient client, String command) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		if (server != null) {
			server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
		}
		*///?}
	}

	private static void postfxTurn(MinecraftClient client, float degrees) {
		//? if >=26.2 {
		/*if (client.player != null) {
			client.player.setYRot(client.player.getYRot() + degrees);
		}
		*///?}
	}

	private static void statusBarsSetup(MinecraftClient client) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		var uuid = client.player.getUUID();
		if (server != null) {
			server.execute(() -> {
				var player = server.getPlayerList().getPlayer(uuid);
				if (player != null) {
					player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
					player.setHealth(13f);
					player.setAbsorptionAmount(6f);
					player.getFoodData().setFoodLevel(13);
					player.getFoodData().setSaturation(7f);
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,
							new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET,
							new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_BOOTS));
					player.giveExperienceLevels(7);
					player.giveExperiencePoints(20);
				}
			});
		}
		*///?}
	}

	private static net.veloclient.velo.client.hud.HudModule layoutModule(String id) {
		return (net.veloclient.velo.client.hud.HudModule) ModuleRegistry.get(id).orElseThrow();
	}

	/** Hotbar/Chat Layout scene: both modules on at vanilla's spot, survival bars, a few chat lines - the newest one a link. */
	/**
	 * Media Player HUD look check (2026-12-05): every style at GUI scale 2 and 3, over a bright day sky and a dark night
	 * sky, with HUD sample content on (the element's own example song) and every other HUD element off.
	 */
	private static List<Object[]> mediaHud(MinecraftClient client) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			client.setScreen(null);
			net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass");
			net.veloclient.velo.client.hud.HudSample.begin();
			for (var module : ModuleRegistry.all()) {
				if (module instanceof net.veloclient.velo.client.hud.HudModule && !module.id().equals("media-player")) {
					module.setEnabled(false);
				}
			}
			for (String id : List.of("custom-skybox", "time-weather-fog", "small-caps")) {
				ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
			}
			ModuleRegistry.get("media-player").ifPresent(m -> {
				m.setEnabled(true);
				var hud = (net.veloclient.velo.client.hud.HudModule) m;
				hud.position().set(0.70f, 0.30f);
				hud.position().setPlaced(true);
			});
			serverCommands(client, "gamemode creative @s", "effect clear @s", "weather clear", "gamerule doDaylightCycle false",
					"gamerule advance_time false", "time set 6000", "tp @s ~ ~ ~ 0 0");
		}});
		for (int scale : new int[] {2, 3}) {
			steps.add(new Object[] {scale == 2 ? 40 : 5, (Runnable) () -> mediaHudScale(client, scale)});
			for (String time : List.of("bright", "dark")) {
				// bright: noon, looking down at a snow field high above the trees (the hardest backdrop for white text);
				// dark: the night sky
				steps.add(new Object[] {20, (Runnable) () -> serverCommands(client, time.equals("bright")
						? new String[] {"time set 6000", "tp @s ~ 250 ~", "execute at @s run fill ~-30 ~-6 ~-30 ~30 ~-6 ~30 minecraft:snow_block"}
						: new String[] {"time set 18000"})});
				steps.add(new Object[] {10, (Runnable) () -> mediaHudLook(client, time.equals("bright") ? 90f : -60f)});
				for (String style : List.of("Popup", "Widget", "Pill")) {
					steps.add(new Object[] {5, (Runnable) () -> mediaHudStyle(style)});
					steps.add(new Object[] {30, (Runnable) () -> shot(client, "media-" + style.toLowerCase(java.util.Locale.ROOT) + "-s" + scale + "-" + time)});
				}
			}
		}
		// the Classic menu look (solid panel, theme red) at scale 3
		steps.add(new Object[] {5, (Runnable) () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("classic")});
		for (String time : List.of("bright", "dark")) {
			steps.add(new Object[] {10, (Runnable) () -> serverCommands(client, "time set " + (time.equals("bright") ? 6000 : 18000))});
			steps.add(new Object[] {10, (Runnable) () -> mediaHudLook(client, time.equals("bright") ? 90f : -60f)});
			for (String style : List.of("Popup", "Widget", "Pill")) {
				steps.add(new Object[] {5, (Runnable) () -> mediaHudStyle(style)});
				steps.add(new Object[] {30, (Runnable) () -> shot(client, "media-" + style.toLowerCase(java.util.Locale.ROOT) + "-s3-" + time + "-classic")});
			}
		}
		steps.add(new Object[] {5, (Runnable) () -> {
			mediaHudStyle("Popup");
			net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(null);
			net.veloclient.velo.client.hud.HudSample.end();
		}});
		return steps;
	}

	private static void mediaHudStyle(String style) {
		ModuleRegistry.get("media-player").ifPresent(m -> {
			for (var field : ((net.veloclient.velo.module.Configurable) m).configFields()) {
				if (field instanceof net.veloclient.velo.module.ConfigField.ChoiceField choice && choice.label().equals("Style")) {
					choice.set().accept(style);
				}
			}
		});
	}

	private static void mediaHudLook(MinecraftClient client, float pitch) {
		//? if <26.1 {
		if (client.player != null) {
			client.player.setYaw(0f);
			client.player.setPitch(pitch);
		}
		//?}
	}

	private static void mediaHudScale(MinecraftClient client, int scale) {
		//? if <26.1 {
		client.options.getGuiScale().setValue(scale);
		client.onResolutionChanged();
		//?}
	}

	private static void layoutSetup(MinecraftClient client) {
		client.setScreen(null);
		for (String id : List.of("hotbar-layout", "chat-layout")) {
			layoutModule(id).position().resetToDefault();
			layoutModule(id).setEnabled(true);
		}
		//? if <26.1 {
		var server = client.getServer();
		var uuid = client.player.getUuid();
		if (server != null) {
			server.execute(() -> {
				var player = server.getPlayerManager().getPlayer(uuid);
				if (player != null) {
					player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
					player.setHealth(13f);
					player.getHungerManager().setFoodLevel(13);
					player.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_CHESTPLATE));
					player.addExperienceLevels(7);
				}
			});
		}
		String[] lines = {"<Steve> anyone up for bed wars?", "<Alex> gg, that was close", "[Server] Welcome back!"};
		for (String line : lines) {
			client.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal(line));
		}
		//?} else {
		/*statusBarsSetup(client);
		String[] lines = {"<Steve> anyone up for bed wars?", "<Alex> gg, that was close", "[Server] Welcome back!"};
		for (String line : lines) {
			client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(line));
		}
		*///?}
		layoutLink(client);
	}

	private static net.minecraft.client.gui.screen.Screen layoutChatScreen() {
		//? if <1.21.5 {
		/*return new net.minecraft.client.gui.screen.ChatScreen("");
		*///?} else if <26.1 {
		return new net.minecraft.client.gui.screen.ChatScreen("", false);
		//?} else {
		/*return new net.minecraft.client.gui.screens.ChatScreen("", false);
		*///?}
	}

	/** The newest chat line: a link that fills the typing line with /velo-hit-ok when it's clicked. */
	private static void layoutLink(MinecraftClient client) {
		//? if <1.21.5 {
		/*client.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("[Click here to test the link]").styled(style -> style.withClickEvent(
				new net.minecraft.text.ClickEvent(net.minecraft.text.ClickEvent.Action.SUGGEST_COMMAND, "/velo-hit-ok"))));
		*///?} else if <26.1 {
		client.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("[Click here to test the link]").styled(style -> style.withClickEvent(
				new net.minecraft.text.ClickEvent.SuggestCommand("/velo-hit-ok"))));
		//?} else {
		/*client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[Click here to test the link]").withStyle(style -> style.withClickEvent(
				new net.minecraft.network.chat.ClickEvent.SuggestCommand("/velo-hit-ok"))));
		*///?}
	}

	private static void layoutActionBar(MinecraftClient client, String message) {
		//? if <26.1 {
		client.inGameHud.setOverlayMessage(net.minecraft.text.Text.literal(message), false);
		//?} else if <26.2 {
		/*client.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal(message), false);
		*///?} else {
		/*client.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.literal(message), false);
		*///?}
	}

	/**
	 * Clicks the newest chat line (a SuggestCommand link) where Chat Layout drew it ({@code moved}) or where vanilla would
	 * have, then logs what the typing line holds: the link only fills it when the click hit the drawn line.
	 */
	private static void layoutClickTest(MinecraftClient client, boolean moved) {
		int h = client.getWindow().getScaledHeight();
		//? if <26.1 {
		double f = client.options.getChatScale().getValue();
		//?} else {
		/*double f = client.options.chatScale().get();
		*///?}
		double vx = 4 * f + 8;
		double vy = h - 40 - 4.5 * f;
		double x = vx;
		double y = vy;
		float[] t = net.veloclient.velo.client.modules.hud.ChatLayoutModule.transform(h);
		if (moved && t != null) {
			x = t[0] + t[2] * (vx - t[3]);
			y = t[1] + t[2] * (vy - t[4]);
		}
		String before = layoutTyped();
		clickAt(client, x, y);
		String after = layoutTyped();
		VeloClient.LOGGER.info("[hudlayout] click {} at {},{}: typing line '{}' -> '{}' => {}", moved ? "moved spot" : "vanilla spot",
				Math.round(x), Math.round(y), before, after, after.contains("velo-hit-ok") ? "LINK HIT" : "no link");
		layoutClearTyped();
	}

	private static String layoutTyped() {
		var s = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		if (s != null) {
			for (var child : s.children()) {
				//? if <26.1 {
				if (child instanceof net.minecraft.client.gui.widget.TextFieldWidget field) {
					return field.getText();
				}
				//?} else {
				/*if (child instanceof net.minecraft.client.gui.components.EditBox field) {
					return field.getValue();
				}
				*///?}
			}
		}
		return "";
	}

	private static void layoutClearTyped() {
		var s = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		if (s != null) {
			for (var child : s.children()) {
				//? if <26.1 {
				if (child instanceof net.minecraft.client.gui.widget.TextFieldWidget field) {
					field.setText("");
				}
				//?} else {
				/*if (child instanceof net.minecraft.client.gui.components.EditBox field) {
					field.setValue("");
				}
				*///?}
			}
		}
	}

	private static void restoreCreative(MinecraftClient client) {
		//? if >=26.2 {
		/*var server = client.getSingleplayerServer();
		var uuid = client.player.getUUID();
		if (server != null) {
			server.execute(() -> {
				var player = server.getPlayerList().getPlayer(uuid);
				if (player != null) {
					player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
				}
			});
		}
		*///?}
	}

	/** Writes two throwaway test icons (a big 96px star and a wide 120x60 pill) and imports them. */
	private static void importTestIcons() {
		//? if >=26.2 {
		/*try {
			Path dir = Files.createTempDirectory("velo-icons");
			var star = new com.mojang.blaze3d.platform.NativeImage(96, 96, true);
			for (int y = 0; y < 96; y++) {
				for (int x = 0; x < 96; x++) {
					double dx = x - 47.5, dy = y - 47.5;
					double angle = Math.atan2(dy, dx);
					double radius = 30 + 16 * Math.cos(angle * 5);
					double d = Math.sqrt(dx * dx + dy * dy);
					star.setPixel(x, y, d < radius - 6 ? 0xFF7B3FF2 : d < radius ? 0xFF1A0B33 : 0);
				}
			}
			star.writeToFile(dir.resolve("star.png"));
			star.close();
			var pill = new com.mojang.blaze3d.platform.NativeImage(120, 60, true);
			for (int y = 0; y < 60; y++) {
				for (int x = 0; x < 120; x++) {
					double cx = Math.max(30, Math.min(90, x));
					double d = Math.hypot(x - cx, y - 29.5);
					pill.setPixel(x, y, d < 24 ? (x < 60 ? 0xFF3DDC84 : 0xFFF2F2F2) : d < 29 ? 0xFF0B3320 : 0);
				}
			}
			pill.writeToFile(dir.resolve("pill.png"));
			pill.close();
			for (String[] pair : new String[][] {{"heart", "star.png"}, {"food", "pill.png"}, {"armor", "star.png"}}) {
				try (var in = Files.newInputStream(dir.resolve(pair[1]))) {
					var fitted = net.veloclient.velo.client.hud.StatusBarIcons.fit(com.mojang.blaze3d.platform.NativeImage.read(in), 18);
					net.veloclient.velo.client.hud.StatusBarIcons.save(pair[0],
							java.util.Map.of(net.veloclient.velo.client.hud.StatusBarIcons.State.FULL, fitted));
					fitted.close();
				}
			}
		} catch (Exception e) {
			VeloClient.LOGGER.error("Velo screenshot tour: test icons failed", e);
		}
		*///?}
	}

	private static void setChoice(String moduleId, String label, String value) {
		ModuleRegistry.get(moduleId).ifPresent(m -> {
			if (m instanceof net.veloclient.velo.module.Configurable configurable) {
				for (var field : configurable.configFields()) {
					if (field instanceof net.veloclient.velo.module.ConfigField.ChoiceField choice && choice.label().equals(label)) {
						choice.set().accept(value);
					}
				}
			}
		});
	}

	private static SocialClient.Message message(String from, String to, String text, long time) {
		SocialClient.Message message = new SocialClient.Message();
		message.id = time;
		message.from = from;
		message.to = to;
		message.text = text;
		message.time = time;
		message.kind = "text";
		return message;
	}

	private static void showPopups() {
		NotificationOverlay.show(new NotificationOverlay.Toast(DEMO_FRIENDS[1][0], "jeb_", "jeb_  (2 new)",
				"found a woodland mansion!! come look", 20000, () -> FriendsScreen.openChat(DEMO_FRIENDS[1][0]), null, null));
		NotificationOverlay.show(new NotificationOverlay.Toast("7125ba8b1c864508b92bb5c042ccfe2b", "KrisJelbring", "KrisJelbring",
				"wants to be your friend", 20000, FriendsScreen::openRequests, () -> {
				}, () -> {
				}));
		NotificationOverlay.show(new NotificationOverlay.Toast(DEMO_FRIENDS[0][0], "Notch", "Notch is online",
				"Playing on play.hypixel.net", 20000, () -> FriendsScreen.openChat(DEMO_FRIENDS[0][0]), () -> {
				}, () -> {
				}).labels("Join", "Chat"));
	}

	private static void equipDemoItems(MinecraftClient client) {
		//? if >=26.2 {
		/*var player = client.player;
		player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 12));
		player.getInventory().setItem(1, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING, 1));
		player.getInventory().setItem(2, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING, 1));
		player.getInventory().setItem(40, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING, 1));
		player.getInventory().setSelectedSlot(0);
		var chest = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE);
		chest.setDamageValue(300);
		player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET));
		player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, chest);
		player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS));
		player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_BOOTS));
		player.setYRot(180f);
		player.setXRot(4f);
		*///?}
	}

	//? if >=1.21.10 && <26.1 {
	private static List<Object[]> soak(MinecraftClient client) {
		List<Object[]> steps = new java.util.ArrayList<>();
		steps.add(new Object[] {0, (Runnable) () -> {
			client.setScreen(null);
			ModuleRegistry.get("time-weather-fog").ifPresent(m -> m.setEnabled(false)); // it would force the weather
			client.options.getInactivityFpsLimit().setValue(net.minecraft.client.option.InactivityFpsLimit.MINIMIZED);
			soakCommand(client, "weather clear 100000");
			soakCommand(client, "time set noon");
		}});
		soakSample(steps, client, "start", 160);
		for (int i = 0; i < 40; i++) {
			boolean full = i % 2 == 1;
			steps.add(new Object[] {6, (Runnable) () -> {
				var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen();
				client.setScreen(full ? drawer.full() : drawer);
			}});
			steps.add(new Object[] {14, (Runnable) () -> client.setScreen(null)});
		}
		soakSample(steps, client, "after 40 opens", 60);
		steps.add(new Object[] {10, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen())});
		soakSample(steps, client, "panel open", 60);
		soakSample(steps, client, "panel open later", 200);
		steps.add(new Object[] {0, (Runnable) () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full())});
		soakSample(steps, client, "full menu", 60);
		soakSample(steps, client, "full menu later", 400);
		steps.add(new Object[] {0, (Runnable) () -> {
			shot(client, "soak-menu");
			client.setScreen(null);
		}});
		soakSample(steps, client, "closed again", 100);
		soakSample(steps, client, "clear", 60);
		steps.add(new Object[] {0, (Runnable) () -> soakCommand(client, "weather rain 100000")});
		soakSample(steps, client, "rain", 240);
		steps.add(new Object[] {0, (Runnable) () -> shot(client, "soak-rain")});
		soakSample(steps, client, "rain later", 60);
		steps.add(new Object[] {0, (Runnable) () -> soakCommand(client, "weather clear 100000")});
		soakSample(steps, client, "clear again", 240);
		return steps;
	}

	/** After {@code wait} ticks: five FPS readings a second apart, then one "[soak]" line. */
	private static void soakCommand(MinecraftClient client, String command) {
		var server = client.getServer();
		if (server != null) {
			server.execute(() -> server.getCommandManager().parseAndExecute(server.getCommandSource(), command));
		}
	}

	private static void soakSample(List<Object[]> steps, MinecraftClient client, String name, int wait) {
		int[] fps = new int[5];
		for (int i = 0; i < 5; i++) {
			int slot = i;
			steps.add(new Object[] {i == 0 ? wait : 20, (Runnable) () -> fps[slot] = client.getCurrentFps()});
		}
		steps.add(new Object[] {0, (Runnable) () -> {
			long rss = 0;
			try {
				for (String line : Files.readAllLines(java.nio.file.Path.of("/proc/self/status"))) {
					if (line.startsWith("VmRSS")) {
						rss = Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
					}
				}
			} catch (java.io.IOException | RuntimeException ignored) {
				// not Linux
			}
			Runtime rt = Runtime.getRuntime();
			long direct = java.lang.management.ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class)
					.stream().mapToLong(java.lang.management.BufferPoolMXBean::getMemoryUsed).sum();
			VeloClient.LOGGER.info("[soak] {}: fps {} | heap {} MB | direct {} MB | rss {} MB", name, java.util.Arrays.toString(fps),
					(rt.totalMemory() - rt.freeMemory()) >> 20, direct >> 20, rss);
		}});
	}
	//?}

	/** "g2-1600x900": GUI scale and window size, for shot names. */
	private static String sizeTag() {
		return "g" + net.veloclient.velo.client.util.ClientCompat.guiScale() + "-" + net.veloclient.velo.client.util.ClientCompat.framebufferWidth()
				+ "x" + net.veloclient.velo.client.util.ClientCompat.framebufferHeight();
	}

	/** One "[tourmem]" line: Java heap in use, direct buffers and the process RSS (Linux). */
	private static void tourMem(String label) {
		long rss = 0;
		try {
			for (String line : Files.readAllLines(java.nio.file.Path.of("/proc/self/status"))) {
				if (line.startsWith("VmRSS")) {
					rss = Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
				}
			}
		} catch (java.io.IOException | RuntimeException ignored) {
			// not Linux
		}
		Runtime rt = Runtime.getRuntime();
		long direct = java.lang.management.ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class)
				.stream().mapToLong(java.lang.management.BufferPoolMXBean::getMemoryUsed).sum();
		VeloClient.LOGGER.info("[tourmem] {}: heap {} MB | direct {} MB | rss {} MB", label, (rt.totalMemory() - rt.freeMemory()) >> 20, direct >> 20, rss);
	}

	/** The "voice" scene's fake party: on = VoiceBot (talking) spawned 3 blocks ahead with its name tag hidden by a team. */
	private static void voiceDemo(MinecraftClient client, String bot, boolean on) {
		var config = net.veloclient.velo.client.voice.VoiceConfig.get();
		if (!on) {
			net.veloclient.velo.client.voice.VoiceChat.demo(null, null);
			config.muted = false;
			client.setScreen(null);
			return;
		}
		var self = net.veloclient.velo.client.pvp.PvpCompat.localPlayer();
		String selfId = net.veloclient.velo.client.pvp.PvpCompat.uuid(self).toString().replace("-", "");
		com.google.gson.JsonObject party = new com.google.gson.JsonObject();
		com.google.gson.JsonArray members = new com.google.gson.JsonArray();
		for (String[] m : new String[][] {{selfId, net.veloclient.velo.client.pvp.PvpCompat.name(self), "true"}, {bot, "VoiceBot", "false"}}) {
			com.google.gson.JsonObject member = new com.google.gson.JsonObject();
			member.addProperty("uuid", m[0]);
			member.addProperty("name", m[1]);
			com.google.gson.JsonObject state = new com.google.gson.JsonObject();
			state.addProperty("connected", true);
			state.addProperty("muted", Boolean.parseBoolean(m[2]));
			member.add("voiceState", state);
			members.add(member);
		}
		party.add("members", members);
		config.muted = true; // not saved: the tour never writes the player's settings
		net.veloclient.velo.client.voice.VoiceChat.demo(party, bot);
		//? if >=1.21.9 && <26.1 {
		java.util.UUID id = new java.util.UUID(Long.parseUnsignedLong(bot.substring(0, 16), 16), Long.parseUnsignedLong(bot.substring(16), 16));
		var player = new net.minecraft.client.network.OtherClientPlayerEntity(client.world, new com.mojang.authlib.GameProfile(id, "VoiceBot"));
		player.setId(-200_001);
		var look = client.player.getRotationVector();
		double x = client.player.getX() + look.x * 3, z = client.player.getZ() + look.z * 3;
		player.refreshPositionAndAngles(x, client.player.getY(), z, client.player.getYaw() + 180f, 0f);
		client.world.addEntity(player);
		var scoreboard = client.world.getScoreboard();
		var team = scoreboard.getTeam("velo_voice_test");
		if (team == null) {
			team = scoreboard.addTeam("velo_voice_test");
		}
		team.setNameTagVisibilityRule(net.minecraft.scoreboard.AbstractTeam.VisibilityRule.NEVER);
		scoreboard.addScoreHolderToTeam("VoiceBot", team);
		//?}
	}

	private static void shot(MinecraftClient client, String name) {
		//? if >=26.1 {
		/*try {
			Files.createDirectories(folder);
			Path file = folder.resolve(name + ".png");
			net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(file);
					VeloClient.LOGGER.info("Velo screenshot tour saved {}", file);
				} catch (Exception e) {
					VeloClient.LOGGER.error("Velo screenshot tour: saving {} failed", file, e);
				}
			});
		} catch (Exception e) {
			VeloClient.LOGGER.error("Velo screenshot tour: {} failed", name, e);
		}
		*///?} else if <26.1 {
		try {
			Files.createDirectories(folder);
			Path file = folder.resolve(name + ".png");
			//? if >=1.21.10 {
			net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer(), image -> {
				try (image) {
					image.writeTo(file);
					VeloClient.LOGGER.info("Velo screenshot tour saved {}", file);
				} catch (Exception e) {
					VeloClient.LOGGER.error("Velo screenshot tour: saving {} failed", file, e);
				}
			});
			//?} else {
			/*try (net.minecraft.client.texture.NativeImage image = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
				image.writeTo(file);
			}
			*///?}
		} catch (Exception e) {
			VeloClient.LOGGER.error("Velo screenshot tour: {} failed", name, e);
		}
		//?} else {
		/*VeloClient.LOGGER.warn("Velo screenshot tour only captures on 26.2 ({} skipped)", name);
		*///?}
	}

	private static final java.util.concurrent.ExecutorService RAW_WRITER = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
		Thread thread = new Thread(r, "velo-tour-writer");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});

	/** Like {@link #shot}, but saves raw RGBA bytes ({@code name_<w>x<h>.rgba}) off the render thread - fast enough for one per tick. */
	private static void rawShot(MinecraftClient client, String name) {
		//? if >=26.2 {
		/*try {
			Files.createDirectories(folder);
			net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					var bytes = image.getPixelBytes();
					byte[] copy = new byte[bytes.remaining()];
					bytes.get(copy);
					Path file = folder.resolve(name + "_" + image.getWidth() + "x" + image.getHeight() + ".rgba");
					RAW_WRITER.submit(() -> {
						try {
							Files.write(file, copy);
						} catch (Exception e) {
							VeloClient.LOGGER.error("Velo screenshot tour: saving {} failed", file, e);
						}
					});
				}
			});
		} catch (Exception e) {
			VeloClient.LOGGER.error("Velo screenshot tour: {} failed", name, e);
		}
		*///?}
	}

	private static void stop(MinecraftClient client) {
		RAW_WRITER.shutdown();
		try {
			RAW_WRITER.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS);
		} catch (InterruptedException ignored) {
			// quitting anyway
		}
		VeloClient.LOGGER.info("Velo screenshot tour finished");
		//? if >=26.1 {
		/*client.stop();
		*///?} else {
		client.scheduleStop();
		//?}
	}

	/** Draws the Velo loading screen at 62 % (dev tour only). */
	private static final class LoadingPreviewScreen extends net.minecraft.client.gui.screen.Screen {
		LoadingPreviewScreen() {
			super(net.minecraft.text.Text.literal("Loading preview"));
		}

		//? if <26.1 {
		@Override
		public void render(net.minecraft.client.gui.DrawContext context, int mouseX, int mouseY, float delta) {
			net.veloclient.velo.client.modules.qol.VeloLoadingScreenModule.render(context, 0.62f, -1f, offset -> {
			});
		}
		//?} else {
		/*@Override
		public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
			net.veloclient.velo.client.modules.qol.VeloLoadingScreenModule.render(context, 0.62f, -1f, offset -> {
			});
		}
		*///?}
	}
}

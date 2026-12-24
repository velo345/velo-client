package net.veloclient.velo.client.devtools;

/**
 * Dev-only: {@code -Dvelo.uiShots=true} - creates a world from the title screen, then opens the menus one after another in
 * both looks and saves a screenshot of each (screenshots/ui-*.png in the run folder), then quits.
 */
public final class UiShots {

	private UiShots() {
	}

	//? if >=1.21.10 && <26.1 {
	private record Step(int pause, Runnable run) {
	}

	private static final java.util.ArrayDeque<Step> STEPS = new java.util.ArrayDeque<>();
	private static int countdown = 100;
	private static int menuTicks;
	private static boolean planned;
	//?}

	public static void register() {
		if (!Boolean.getBoolean("velo.uiShots")) {
			return;
		}
		//? if >=1.21.10 && <26.1 {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null && !planned) {
				createWorld(client);
				return;
			}
			if (!planned) {
				planned = true;
				plan(client);
			}
			if (--countdown > 0) {
				return;
			}
			Step step = STEPS.poll();
			if (step == null) {
				client.scheduleStop();
				return;
			}
			try {
				step.run().run();
			} catch (RuntimeException e) {
				net.veloclient.velo.VeloClient.LOGGER.error("[UiShots] step failed", e);
			}
			countdown = step.pause();
		});
		//?}
	}

	//? if >=1.21.10 && <26.1 {
	private static void createWorld(net.minecraft.client.MinecraftClient client) {
		if (client.world != null || client.getOverlay() != null) {
			return;
		}
		int m = ++menuTicks;
		if (System.getProperty("velo.uiShots.only", "").equals("title")) {
			titleShot(client, m);
			return;
		}
		if (m == 120) {
			net.minecraft.client.gui.screen.Screen title = client.currentScreen;
			net.minecraft.client.gui.screen.world.CreateWorldScreen.show(client, () -> client.setScreen(title));
		}
		if (m >= 180 && m % 40 == 0 && client.currentScreen instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen create) {
			String label = net.minecraft.client.resource.language.I18n.translate("selectWorld.create");
			for (var child : create.children()) {
				if (child instanceof net.minecraft.client.gui.widget.ButtonWidget button && button.getMessage().getString().equals(label)) {
					button.onPress(null);
					break;
				}
			}
		}
	}

	private static boolean mediaWasOn;

	/** only=title: the Glass title screen, with a made-up song (a headless session has no player), then quit. */
	private static void titleShot(net.minecraft.client.MinecraftClient client, int m) {
		var media = net.veloclient.velo.client.modules.hud.MediaPlayerModule.get();
		if (m == 20) {
			net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass");
			mediaWasOn = media.isEnabled();
			media.setEnabled(true);
		} else if (m == 60) {
			net.veloclient.velo.client.nowplaying.NowPlaying.stop();
		} else if (m == 70) {
			try {
				var state = net.veloclient.velo.client.nowplaying.NowPlaying.class.getDeclaredField("state");
				state.setAccessible(true);
				state.set(null, new net.veloclient.velo.client.nowplaying.MediaState("test", "Midnight Drive", "Neon Harbor", "", null,
						208_000, 92_000, System.nanoTime(), true, 1, true, true, true));
			} catch (ReflectiveOperationException e) {
				net.veloclient.velo.VeloClient.LOGGER.error("[UiShots] no fake song", e);
			}
		} else if (m == 100 || m == 200) {
			wearForTheShot();
		} else if (m >= 205 && m <= 320 && (m - 205) % 25 == 0) {
			net.veloclient.velo.client.lobby.Intro.freeze = new float[] {0.15f, 0.3f, 0.45f, 0.58f, 0.7f}[(m - 205) / 25];
		} else if (m >= 225 && m <= 340 && (m - 225) % 25 == 0) {
			net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-intro" + ((m - 225) / 25 + 1) + ".png", client.getFramebuffer(), 1, msg -> { });
		} else if (m == 330) {
			net.veloclient.velo.client.lobby.Intro.freeze = -1;
		} else if (m == 380) {
			net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-title.png", client.getFramebuffer(), 1, msg -> { });
		} else if (m == 390) {
			net.veloclient.velo.client.lobby.Lobby.drag(310f, 110f);   // what a drag to the right and down does
		} else if (m == 480) {
			net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-title2.png", client.getFramebuffer(), 1, msg -> { });
		} else if (m == 500) {
			media.setEnabled(mediaWasOn);
			client.scheduleStop();
		}
	}

	/** Tries one of everything on (nothing is bought or saved), to see it all reaches the title screen's player. */
	private static void wearForTheShot() {
		var cloak = net.veloclient.velo.client.cosmetics.CapeManager.library().values().stream().findFirst();
		cloak.ifPresent(net.veloclient.velo.client.cosmetics.CapeManager::setPreviewOverride);
		var wings = net.veloclient.velo.client.cosmetics.wings.WingsManager.catalog();
		if (!wings.isEmpty()) {
			// (a pair the throwaway home has downloaded before, else the first one)
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(wings.stream().anyMatch(w -> w.id().equals("phoenix"))
					? "phoenix" : wings.get(0).id());
		}
		java.util.Set<String> slots = new java.util.HashSet<>();
		for (var item : net.veloclient.velo.client.cosmetics.wear.WearManager.all()) {
			if (slots.add(item.slot())) {
				net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview(item.slot(), item.id());
			}
		}
		net.veloclient.velo.dev.pets.PetsModule.tourShoulder("cat", 1.0, false);
		net.veloclient.velo.VeloClient.LOGGER.info("[UiShots] trying on: cloak {}, {} wings, wear slots {}", cloak.isPresent(), wings.size(), slots);
	}

	/** Dev: the menu's transitions held at fixed points, to look at them frame by frame. */
	private static void animShots(net.minecraft.client.MinecraftClient client) {
		var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
		add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass"));
		add(30, () -> {
			drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full();
			client.setScreen(drawer[0]);
		});
		for (int at : new int[] {15, 40, 75}) {
			add(12, () -> drawer[0].testFreeze(at / 100f, -1f));
			shot(client, "anim-open-" + at);
		}
		add(12, () -> {
			drawer[0].testFreeze(-1f, 0f);
			drawer[0].testOpenModule("keystrokes", new float[] {300f, 130f, 130f, 122f});
		});
		for (int at : new int[] {25, 50, 75}) {
			add(12, () -> drawer[0].testFreeze(-1f, at / 100f));
			shot(client, "anim-module-" + at);
		}
		add(12, () -> {
			drawer[0].testFreeze(-1f, -1f);
			client.setScreen(null);
		});
	}

	static void add(int wait, Runnable run) {
		STEPS.add(new Step(wait, run));
	}

	static void shot(net.minecraft.client.MinecraftClient client, String name) {
		add(6, () -> net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-" + name + ".png",
				client.getFramebuffer(), 1, msg -> { }));
	}

	private static void screen(net.minecraft.client.MinecraftClient client, String name,
			java.util.function.Supplier<net.minecraft.client.gui.screen.Screen> make) {
		add(35, () -> client.setScreen(make.get()));
		shot(client, name);
		add(8, () -> client.setScreen(null));
	}

	private static void serverShots(net.minecraft.client.MinecraftClient client) {
		var title = new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(new net.minecraft.client.gui.screen.TitleScreen());
		add(30, () -> client.setScreen(title));
		add(10, () -> {
			String[] names = {"Survival SMP", "Skyblock Island", "Bedwars Practice", "Creative Plots", "Lifesteal", "Anarchy", "Parkour World", "Friends Only"};
			for (int i = 0; i < 40; i++) {
				net.veloclient.velo.client.gui.servers.ServerCompat.addToList(title, names[i % names.length] + " " + (i + 1), "127.0.0.1:" + (26000 + i));
			}
			for (int port : new int[] {26002, 26005, 26001}) {
				if (!net.veloclient.velo.client.gui.servers.ServerPrefs.favourite("127.0.0.1:" + port)) {
					net.veloclient.velo.client.gui.servers.ServerPrefs.toggleFavourite("127.0.0.1:" + port);
				}
			}
		});
		for (String look : new String[] {"classic", "glass"}) {
			add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look));
			add(40, () -> client.setScreen(title));
			shot(client, look + "-servers");
		}
		net.veloclient.velo.client.gui.servers.VeloServerList[] list = new net.veloclient.velo.client.gui.servers.VeloServerList[1];
		add(5, () -> {
			for (var child : title.children()) {
				if (child instanceof net.veloclient.velo.client.gui.servers.VeloServerList found) {
					list[0] = found;
				}
			}
			// pick up the first favourite and carry it two cards to the right
			int cardW = Math.min(list[0].getWidth() - 24, 760) / 3;
			int left = list[0].getX() + (list[0].getWidth() - Math.min(list[0].getWidth() - 24, 760)) / 2;
			int y = list[0].getY() + 4 + 22 + 68 + 22 + 30;
			list[0].tourMouse = new int[] {left + cardW / 2, y};
			click(list[0], left + cardW / 2, y);
		});
		add(20, () -> {
			int[] at = list[0].tourMouse;
			list[0].tourMouse = new int[] {at[0] + list[0].getWidth() / 3, at[1] + 6};
			list[0].mouseDragged(new net.minecraft.client.gui.Click(list[0].tourMouse[0], list[0].tourMouse[1],
					new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), 1, 1);
		});
		shot(client, "servers-drag");
		add(20, () -> {
			list[0].mouseReleased(new net.minecraft.client.gui.Click(list[0].tourMouse[0], list[0].tourMouse[1],
					new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)));
			list[0].tourMouse = null;
		});
		shot(client, "servers-dropped");
	}

	private static void click(net.veloclient.velo.client.gui.servers.VeloServerList list, int x, int y) {
		list.mouseClicked(new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), false);
	}

	/** only=keybinds: the drawn keyboard and mouse, at two GUI scales and on a few chosen setups. */
	private static void keybindShots(net.minecraft.client.MinecraftClient client) {
		var screen = new net.veloclient.velo.client.gui.VeloKeybindsScreen[1];
		add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass"));
		for (int scale : new int[] {3, 2}) {
			add(10, () -> {
				client.options.getGuiScale().setValue(scale);
				client.onResolutionChanged();
				screen[0] = new net.veloclient.velo.client.gui.VeloKeybindsScreen(null);
				screen[0].keyboardForTour("key.keyboard.v", false);
				client.setScreen(screen[0]);
			});
			add(50, () -> { });
			shot(client, "kb-auto-" + scale);
			add(10, () -> screen[0].keyboardForTour("key.mouse.left", true));
			add(20, () -> { });
			shot(client, "kb-setup-" + scale);
			add(10, () -> {
				screen[0].keyboardForTour("key.keyboard.f", false);
				net.veloclient.velo.client.input.InputDevices.chooseSize(net.veloclient.velo.client.input.InputDevices.Size.TKL);
				net.veloclient.velo.client.input.InputDevices.chooseIso(false);
				net.veloclient.velo.client.input.InputDevices.chooseMouse(net.veloclient.velo.client.input.InputDevices.MouseKind.MMO);
			});
			add(20, () -> { });
			shot(client, "kb-tkl-mmo-" + scale);
			add(10, () -> {
				net.veloclient.velo.client.input.InputDevices.chooseSize(net.veloclient.velo.client.input.InputDevices.Size.P65);
				net.veloclient.velo.client.input.InputDevices.chooseIso(true);
				net.veloclient.velo.client.input.InputDevices.chooseMouse(net.veloclient.velo.client.input.InputDevices.MouseKind.SYMMETRIC);
			});
			add(20, () -> { });
			shot(client, "kb-65-sym-" + scale);
			add(10, () -> {
				net.veloclient.velo.client.input.InputDevices.chooseSize(null);
				net.veloclient.velo.client.input.InputDevices.chooseIso(null);
				net.veloclient.velo.client.input.InputDevices.chooseMouse(null);
				client.setScreen(null);
			});
		}
		add(10, () -> net.veloclient.velo.VeloClient.LOGGER.info("[UiShots] devices {}", net.veloclient.velo.client.input.InputDevices.detected()));
	}

	/** only=shell: the R-Shift shell - every page inside the same window, and the Locker morph frame by frame. */
	private static void shellShots(net.minecraft.client.MinecraftClient client) {
		for (String look : new String[] {"classic", "glass"}) {
			var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
			add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look));
			add(30, () -> {
				drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full();
				client.setScreen(drawer[0]);
			});
			shot(client, look + "-a-modules");
			add(2, net.veloclient.velo.client.gui.drawer.VeloDrawerScreen::toggleSidebar);
			add(20, () -> { });
			shot(client, look + "-b-collapsed");
			add(2, net.veloclient.velo.client.gui.drawer.VeloDrawerScreen::toggleSidebar);
			add(20, () -> client.setScreen(new net.veloclient.velo.client.gui.VeloKeybindsScreen(drawer[0])));
			add(20, () -> { });
			shot(client, look + "-c-keys");
			add(2, () -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null)));
			add(20, () -> { });
			shot(client, look + "-d-settings");
			add(2, () -> client.setScreen(new net.veloclient.velo.client.gui.FriendsScreen()));
			add(20, () -> { });
			shot(client, look + "-e-friends");
			add(2, () -> client.setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null, 1)));
			for (int i = 0; i < 4; i++) {
				shot(client, look + "-f-morph-in" + i);
			}
			add(20, () -> { });
			shot(client, look + "-g-locker");
			add(2, () -> client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full()));
			for (int i = 0; i < 4; i++) {
				shot(client, look + "-h-morph-out" + i);
			}
			add(20, () -> client.setScreen(new net.veloclient.velo.client.gui.VeloColorPickerScreen(client.currentScreen, "Accent", 0xFFE0243A, false, c -> { })));
			add(20, () -> { });
			shot(client, look + "-i-popup");
			add(8, () -> client.setScreen(null));
		}
		shellClicks(client);
	}

	/** Real clicks at screenshot pixels (1600x864 runs): the shell's buttons, the cards' two halves, search and typing. */
	private static void shellClicks(net.minecraft.client.MinecraftClient client) {
		add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("classic"));
		add(30, () -> client.setScreen(new net.veloclient.velo.client.gui.SettingsTabScreen(null)));
		add(30, () -> click(client, 229, 300));
		expect(client, "sidebar Keybinds from Settings", () -> client.currentScreen instanceof net.veloclient.velo.client.gui.VeloKeybindsScreen);
		shot(client, "j-keys-clicked");
		add(30, () -> click(client, 209, 254));
		expect(client, "sidebar Modules from Keybinds", () -> client.currentScreen instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen);
		// the tile's glass: slowed down, photographed on the way in and out, both themes
		add(5, () -> net.veloclient.velo.module.ModuleRegistry.get("server-overlays").ifPresent(m -> m.setEnabled(false)));
		for (String look : new String[] {"classic", "glass"}) {
			add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look));
			add(30, () -> { });
			for (String way : new String[] {"on", "off"}) {
				add(10, () -> {
					net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.testSlow = 8f;
					click(client, 440, 605);
				});
				for (int i = 0; i < 7; i++) {
					shot(client, "p23-" + look + "-" + way + i);
				}
				add(90, () -> net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.testSlow = 1f);
				shot(client, "p23-" + look + "-" + way + "-rest");
			}
		}
		add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("classic"));
		add(30, () -> { });
		add(5, () -> click(client, 1391, 143));
		expect(client, "minimize collapses the sidebar", net.veloclient.velo.client.gui.drawer.DrawerPrefs::collapsed);
		add(30, () -> click(client, 1391, 143));
		expect(client, "minimize expands it again", () -> !net.veloclient.velo.client.gui.drawer.DrawerPrefs.collapsed());
		add(30, () -> click(client, 1200, 142));
		add(2, () -> "auto gg".chars().forEach(c -> type(client, c)));
		add(30, () -> { });
		shot(client, "l-search");
		add(5, () -> click(client, 466, 300));
		add(40, () -> { });
		shot(client, "m-module");
		add(5, () -> click(client, 1439, 143));
		add(20, () -> { });
		expect(client, "close button closes", () -> client.currentScreen == null);
	}

	private static void click(net.minecraft.client.MinecraftClient client, int px, int py) {
		var screen = client.currentScreen;
		double f = screen.width / (double) client.getWindow().getFramebufferWidth();
		var at = new net.minecraft.client.gui.Click(px * f, py * f, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
		screen.mouseClicked(at, false);
		if (client.currentScreen == screen) {
			screen.mouseReleased(at);
		}
	}

	/** The HUD's look: single plates, two cards, and the editor. */
	private static void hudShots(net.minecraft.client.MinecraftClient client) {
		add(10, () -> {
			for (String id : new String[] {"server-overlays"}) {
				net.veloclient.velo.module.ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
			}
			for (String id : new String[] {"hud-style", "fps-counter", "ping-display", "coordinates", "clock", "keystrokes", "armor-durability", "potion-timers", "combo-counter"}) {
				net.veloclient.velo.module.ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
			}
			client.getServer().execute(() -> {
				for (String command : new String[] {"item replace entity @a armor.head with minecraft:diamond_helmet",
						"item replace entity @a armor.chest with minecraft:netherite_chestplate", "effect give @a speed 300 1", "effect give @a strength 90"}) {
					client.getServer().getCommandManager().parseAndExecute(client.getServer().getCommandSource(), command);
				}
			});
		});
		add(30, () -> client.setScreen(null));
		shot(client, "hud-single");
		add(5, () -> {
			var fps = hud("fps-counter");
			net.veloclient.velo.client.hud.HudCards.join(fps, hud("ping-display"), false, false);
			net.veloclient.velo.client.hud.HudCards.join(fps, hud("coordinates"), false, false);
			net.veloclient.velo.client.hud.HudCards.join(hud("clock"), hud("combo-counter"), true, false);
		});
		add(20, () -> { });
		shot(client, "hud-cards");
		add(5, () -> client.setScreen(new net.veloclient.velo.client.gui.HudEditScreen(null)));
		add(20, () -> { });
		shot(client, "hud-editor");
		add(5, () -> {
			net.veloclient.velo.client.hud.HudCards.split(hud("fps-counter"), client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight());
			net.veloclient.velo.client.hud.HudCards.split(hud("clock"), client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight());
			client.setScreen(null);
		});
		add(5, () -> {
			for (String id : new String[] {"keystrokes", "armor-durability", "potion-timers", "server-overlays"}) {
				net.veloclient.velo.module.ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
			}
			for (String id : new String[] {"memory-monitor", "session-stats", "speed-hud", "direction-hud", "arrow-counter", "reach-display"}) {
				net.veloclient.velo.module.ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(true));
			}
		});
		add(30, () -> { });
		shot(client, "hud-text");
	}

	private static net.veloclient.velo.client.hud.HudModule hud(String id) {
		return (net.veloclient.velo.client.hud.HudModule) net.veloclient.velo.module.ModuleRegistry.get(id).orElseThrow();
	}

	private static void type(net.minecraft.client.MinecraftClient client, int c) {
		client.currentScreen.charTyped(new net.minecraft.client.input.CharInput(c, 0));
	}

	private static void expect(net.minecraft.client.MinecraftClient client, String what, java.util.function.BooleanSupplier holds) {
		add(3, () -> net.veloclient.velo.VeloClient.LOGGER.info("[UiShots] {} {} ({})", holds.getAsBoolean() ? "PASS" : "FAIL", what,
				client.currentScreen == null ? "no screen" : client.currentScreen.getClass().getSimpleName()));
	}

	private static void plan(net.minecraft.client.MinecraftClient client) {
		String only = System.getProperty("velo.uiShots.only", "");
		// A safe spot in the open: creative, on a platform in the sky, at noon.
		add(40, () -> {
			var server = client.getServer();
			server.execute(() -> {
				for (String command : new String[] {"gamemode creative @a", "gamerule doMobSpawning false", "time set noon",
						"weather clear", "forceload add -16 -16 16 16", "fill -8 199 -8 8 199 8 minecraft:smooth_stone",
						"tp @a 0.5 200 0.5 180 0", "kill @e[type=!player]"}) {
					server.getCommandManager().parseAndExecute(server.getCommandSource(), command);
				}
			});
		});
		if (only.equals("anim")) {
			animShots(client);
			return;
		}
		if (only.equals("menus")) {
			MenuShots.plan(client);
			return;
		}
		if (only.equals("servers")) {
			serverShots(client);
			return;
		}
		if (only.equals("keybinds")) {
			keybindShots(client);
			return;
		}
		if (only.equals("final")) {
			FinalShots.plan(client);
			return;
		}
		if (only.equals("hud")) {
			hudShots(client);
			return;
		}
		if (only.equals("points")) {
			PointShots.plan(client);
			return;
		}
		if (only.startsWith("shell")) {
			shellShots(client);
			return;
		}
		for (String look : new String[] {"classic", "glass"}) {
			add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look));
			net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[] drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
			add(30, () -> {
				drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full();
				client.setScreen(drawer[0]);
			});
			shot(client, look + "-rshift-all");
			add(25, () -> drawer[0].testModule("keystrokes"));
			shot(client, look + "-rshift-module");
			add(8, () -> client.setScreen(null));
			if (only.equals("tabs")) {
				for (var group : net.veloclient.velo.client.gui.window.PageTabs.values()) {
					for (int i = 0; i < group.labels().length; i++) {
						int index = i;
						screen(client, look + "-tab-" + group.name().toLowerCase(java.util.Locale.ROOT) + "-" + i, () -> group.page(index, null));
					}
				}
				screen(client, look + "-tab-pause", () -> new net.minecraft.client.gui.screen.GameMenuScreen(true));
				screen(client, look + "-tab-invite", () -> new net.veloclient.velo.client.gui.WorldHostScreen(null));
				screen(client, look + "-tab-zfriends", () -> new net.veloclient.velo.client.gui.FriendsScreen(null));
				screen(client, look + "-tab-locker", () -> net.veloclient.velo.client.gui.CapeEquipScreen.open(null, 1));
				screen(client, look + "-tab-locker-skin", () -> net.veloclient.velo.client.gui.CapeEquipScreen.open(null, 0));
				screen(client, look + "-tab-store", () -> new net.veloclient.velo.client.gui.store.StoreScreen(null));
				screen(client, look + "-tab-store-wings", () -> {
					net.veloclient.velo.client.gui.store.StoreScreen.showCapes();
					return new net.veloclient.velo.client.gui.store.StoreScreen(null);
				});
				screen(client, look + "-tab-title", () -> new net.minecraft.client.gui.screen.TitleScreen());
				continue;
			}
			screen(client, look + "-pause", () -> new net.minecraft.client.gui.screen.GameMenuScreen(true));
			if (only.equals("core")) {
				continue;
			}
			screen(client, look + "-discover", () -> net.veloclient.velo.client.gui.WorldHostScreen.discover(null));
			net.veloclient.velo.preview.guide.GuideScreen[] guide = new net.veloclient.velo.preview.guide.GuideScreen[1];
			add(60, () -> {
				guide[0] = new net.veloclient.velo.preview.guide.GuideScreen(null);
				client.setScreen(guide[0]);
			});
			for (int page : new int[] {0, 1, 3, 4, 8, 9}) {
				add(20, () -> guide[0].goForTour(page, null));
				shot(client, look + "-guide-" + page);
			}
			add(8, () -> client.setScreen(null));
			for (net.veloclient.velo.client.gui.window.MenuShell.Entry entry : net.veloclient.velo.client.gui.window.MenuShell.entries()) {
				screen(client, look + "-entry-" + entry.id(), () -> entry.open().apply(null));
			}
		}
	}
	//?}
}

package net.veloclient.velo.client.devtools;

/**
 * Dev-only, {@code -Dvelo.uiShots.only=points}: hover, clicks, typing and the menu's small animations, asserted and
 * photographed. All positions are framebuffer pixels of a 1600x864 run.
 */
final class PointShots {

	private PointShots() {
	}

	//? if >=1.21.10 && <26.1 {
	/** The sidebar rows, by what each one opens. */
	private static final Object[][] NAV = {
			{"Modules", 209, 254, "VeloDrawerScreen"}, {"Keybinds", 214, 299, "VeloKeybindsScreen"},
			{"Locker", 204, 362, "CapeEquipScreen"}, {"Store", 198, 406, "StoreScreen"},
			{"Friends", 206, 468, "FriendsScreen"}, {"Map", 193, 513, ""}, {"Clips", 195, 558, ""},
			{"Mods & Packs", 235, 603, ""}, {"Settings", 210, 662, "SettingsTabScreen"},
	};

	static void plan(net.minecraft.client.MinecraftClient client) {
		var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
		add(5, () -> net.veloclient.velo.module.ModuleRegistry.get("server-overlays").ifPresent(m -> m.setEnabled(false)));
		for (String look : new String[] {"classic", "glass"}) {
			add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(look));
			open(client, () -> drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());

			// hover: a sidebar row, then a module tile, then its name strip
			hover(client, 214, 299);
			shot(client, look + "-hover-nav");
			hover(client, 440, 560);
			shot(client, look + "-hover-tile");
			hover(client, 440, 605);
			shot(client, look + "-hover-strip");
			hover(client, 5, 5);

			// the tile's fill: slowed down, photographed on the way on and off
			for (String way : new String[] {"on", "off"}) {
				add(10, () -> {
					net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.testSlow = 8f;
					mouse(client, 405, 610);
				});
				add(2, () -> click(client, 405, 610));
				for (int i = 0; i < 8; i++) {
					add(5, () -> { });
					shot(client, "p23-" + look + "-" + way + i);
				}
				add(60, () -> net.veloclient.velo.client.gui.drawer.VeloDrawerScreen.testSlow = 1f);
				shot(client, "p23-" + look + "-" + way + "-rest");
			}
			hover(client, 5, 5);

			// every sidebar row from Modules, then Keybinds and Modules from there
			for (Object[] to : NAV) {
				for (Object[] back : new Object[][] {NAV[1], NAV[0]}) {
					add(14, () -> click(client, (int) to[1], (int) to[2]));
					add(14, () -> { });
					add(1, () -> log("left nav " + to[0] + " -> " + name(client), true));
					add(1, () -> click(client, (int) back[1], (int) back[2]));
					add(14, () -> { });
					add(1, () -> log(look + " " + back[0] + " from " + to[0] + " -> " + name(client), name(client).equals(back[3])));
				}
			}
			// every page as reached by its row, and the first frames of the Map <-> Friends switch
			for (int i = 2; i < NAV.length; i++) {
				Object[] to = NAV[i];
				add(10, () -> click(client, (int) to[1], (int) to[2]));
				add(25, () -> { });
				shot(client, look + "-page" + i);
			}
			add(10, () -> click(client, 193, 513));
			add(30, () -> { });
			add(1, () -> click(client, 206, 468));
			for (int i = 0; i < 4; i++) {
				shot(client, look + "-map-friends" + i);
			}

			// the profile dropdown and its shadow
			open(client, () -> new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			add(5, () -> click(client, 1009, 142));
			add(14, () -> { });
			shot(client, look + "-dropdown");
			add(5, () -> client.setScreen(null));

			// Keybinds: the two views, and its search (typed text shows at once)
			open(client, () -> new net.veloclient.velo.client.gui.VeloKeybindsScreen(null));
			add(5, () -> click(client, 400, 221));
			add(2, () -> "jump".chars().forEach(c -> type(client, c)));
			shot(client, look + "-keys-typed");
			add(5, () -> click(client, 823, 199));
			add(2, () -> { });
			shot(client, look + "-keys-switching");
			add(30, () -> { });
			shot(client, look + "-keys-map");

			// the popup on its way in and out
			open(client, () -> new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			add(5, () -> client.setScreen(new net.veloclient.velo.client.gui.VeloColorPickerScreen(client.currentScreen, "Accent", 0xFFE0243A, false, c -> { })));
			for (int i = 0; i < 3; i++) {
				shot(client, look + "-popup-in" + i);
			}
			add(20, () -> { });
			shot(client, look + "-popup");
			add(2, () -> client.currentScreen.close());
			for (int i = 0; i < 3; i++) {
				shot(client, look + "-popup-out" + i);
			}
			add(20, () -> log(look + " popup closes back to " + name(client), name(client).equals("VeloDrawerScreen")));

			// a module's text input: hover keeps one cursor, typing shows at once, a drag selects
			add(10, () -> client.setScreen(null));
			open(client, () -> drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			add(20, () -> click(client, 1200, 142));
			add(2, () -> "auto gg".chars().forEach(c -> type(client, c)));
			add(30, () -> click(client, 466, 300));
			add(40, () -> mouse(client, 700, 483));
			shot(client, look + "-input-page");
			java.util.Set<String> cursors = new java.util.HashSet<>();
			for (int i = 0; i < 30; i++) {
				add(1, () -> cursors.add(cursor(client)));
			}
			add(1, () -> log(look + " cursor over the field stays one shape: " + cursors, cursors.size() == 1));
			add(1, () -> click(client, 1300, 483));
			add(2, () -> " well played everyone".chars().forEach(c -> type(client, c)));
			add(3, () -> { });
			shot(client, look + "-input-typed");
			add(2, () -> drag(client, 900, 483, 990, 483));
			add(3, () -> { });
			shot(client, look + "-input-selected");
			add(2, () -> "GG".chars().forEach(c -> type(client, c)));
			add(3, () -> { });
			shot(client, look + "-input-replaced");
			add(8, () -> client.setScreen(null));
		}
	}

	private static void add(int wait, Runnable run) {
		UiShots.add(wait, run);
	}

	private static void shot(net.minecraft.client.MinecraftClient client, String name) {
		// one frame a tick, so a row of these follows an animation
		add(1, () -> net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-" + name + ".png",
				client.getFramebuffer(), 1, msg -> { }));
	}

	private static void open(net.minecraft.client.MinecraftClient client, java.util.function.Supplier<net.minecraft.client.gui.screen.Screen> make) {
		add(5, () -> client.setScreen(make.get()));
		add(30, () -> { });
	}

	private static void hover(net.minecraft.client.MinecraftClient client, int px, int py) {
		add(2, () -> mouse(client, px, py));
		add(14, () -> { });
	}

	/** Puts the pointer somewhere, as the screens read it when drawing. */
	private static void mouse(net.minecraft.client.MinecraftClient client, int px, int py) {
		var window = client.getWindow();
		set(client.mouse, "x", px * window.getWidth() / (double) window.getFramebufferWidth());
		set(client.mouse, "y", py * window.getHeight() / (double) window.getFramebufferHeight());
	}

	private static void set(Object target, String field, double value) {
		try {
			var f = net.minecraft.client.Mouse.class.getDeclaredField(field);
			f.setAccessible(true);
			f.setDouble(target, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String cursor(net.minecraft.client.MinecraftClient client) {
		var window = client.getWindow();
		for (var f : window.getClass().getDeclaredFields()) {
			if (f.getType() == net.minecraft.client.gui.cursor.Cursor.class) {
				try {
					f.setAccessible(true);
					Object value = f.get(window);
					return value == net.minecraft.client.gui.cursor.StandardCursors.IBEAM ? "ibeam"
							: value == net.minecraft.client.gui.cursor.Cursor.DEFAULT ? "arrow" : "other";
				} catch (IllegalAccessException e) {
					throw new IllegalStateException(e);
				}
			}
		}
		return "unknown";
	}

	private static net.minecraft.client.gui.Click at(net.minecraft.client.MinecraftClient client, int px, int py) {
		double f = client.currentScreen.width / (double) client.getWindow().getFramebufferWidth();
		return new net.minecraft.client.gui.Click(px * f, py * f, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
	}

	private static void click(net.minecraft.client.MinecraftClient client, int px, int py) {
		if (client.currentScreen == null) {
			log("no screen to click at " + px + "," + py, false);
			return;
		}
		mouse(client, px, py);
		var screen = client.currentScreen;
		var at = at(client, px, py);
		screen.mouseClicked(at, false);
		if (client.currentScreen == screen) {
			screen.mouseReleased(at);
		}
	}

	private static void drag(net.minecraft.client.MinecraftClient client, int fromX, int y, int toX, int toY) {
		var screen = client.currentScreen;
		var from = at(client, fromX, y);
		var to = at(client, toX, toY);
		mouse(client, fromX, y);
		screen.mouseClicked(from, false);
		mouse(client, toX, toY);
		screen.mouseDragged(to, to.x() - from.x(), to.y() - from.y());
		screen.mouseReleased(to);
	}

	private static void type(net.minecraft.client.MinecraftClient client, int c) {
		client.currentScreen.charTyped(new net.minecraft.client.input.CharInput(c, 0));
	}

	private static String name(net.minecraft.client.MinecraftClient client) {
		return client.currentScreen == null ? "no screen" : client.currentScreen.getClass().getSimpleName();
	}

	private static void log(String what, boolean ok) {
		net.veloclient.velo.VeloClient.LOGGER.info("[UiShots] {} {}", ok ? "PASS" : "FAIL", what);
	}
	//?}
}

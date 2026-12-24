package net.veloclient.velo.client.devtools;

/**
 * Dev-only, {@code -Dvelo.uiShots.only=menus}: the pause menu, the server list (a real drag across many slots, the
 * stand-in for Essential's tabs), the screens under multiplayer / singleplayer, then out of the world to the title.
 */
final class MenuShots {

	private MenuShots() {
	}

	//? if >=1.21.10 && <26.1 {
	private static final String LOG = "[UiShots] menus: ";

	static void plan(net.minecraft.client.MinecraftClient client) {
		var parent = new net.minecraft.client.gui.screen.TitleScreen();
		UiShots.add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass"));
		// few chunks loaded, as on a server with a short view distance: the saved place must still reach far
		int[] distance = new int[1];
		UiShots.add(5, () -> {
			distance[0] = client.options.getViewDistance().getValue();
			client.options.getViewDistance().setValue(4);
		});
		UiShots.add(100, () -> { });
		screen(client, "pause", () -> new net.minecraft.client.gui.screen.GameMenuScreen(true));
		// out of the world: the title screen stands in the place just left
		UiShots.add(40, () -> {
			long from = System.nanoTime();
			// what a click on "Save and Quit to Title" does
			String quit = net.minecraft.client.resource.language.I18n.translate("menu.returnToMenu");
			boolean pressed = false;
			for (var child : new java.util.ArrayList<>(client.currentScreen.children())) {
				if (child instanceof net.minecraft.client.gui.widget.ButtonWidget button && button.getMessage().getString().equals(quit)) {
					pressed = true;
					button.onPress(null);
					break;
				}
			}
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "quit button found = {}", pressed);
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "leaving the world took {} ms", (System.nanoTime() - from) / 1_000_000);
		});
		UiShots.add(80, () -> client.options.getViewDistance().setValue(distance[0]));
		UiShots.shot(client, "c-title");
		servers(client, parent);
		tabs(client, parent);
		screen(client, "direct", () -> new net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen(multiplayer(parent), b -> { },
				new net.minecraft.client.network.ServerInfo("x", "127.0.0.1:25999", net.minecraft.client.network.ServerInfo.ServerType.OTHER)));
		screen(client, "add-server", () -> new net.minecraft.client.gui.screen.multiplayer.AddServerScreen(multiplayer(parent),
				net.minecraft.text.Text.translatable("manageServer.add.title"), b -> { },
				new net.minecraft.client.network.ServerInfo("x", "127.0.0.1:25999", net.minecraft.client.network.ServerInfo.ServerType.OTHER)));
		screen(client, "worlds", () -> new net.minecraft.client.gui.screen.world.SelectWorldScreen(parent));
		UiShots.add(8, () -> client.setScreen(parent));
		UiShots.add(30, () -> { });
		var drawer = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen[1];
		UiShots.add(8, () -> {
			drawer[0] = new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full();
			client.setScreen(drawer[0]);
		});
		UiShots.shot(client, "c-modules-walking");
		UiShots.add(50, () -> { });
		UiShots.shot(client, "c-modules");
		UiShots.add(6, () -> client.setScreen(parent));
		UiShots.shot(client, "c-title-walking-back");
		screen(client, "title-multiplayer", () -> multiplayer(parent));
		screen(client, "title-worlds", () -> new net.minecraft.client.gui.screen.world.SelectWorldScreen(parent));
		screen(client, "title-options", () -> new net.minecraft.client.gui.screen.option.OptionsScreen(parent, client.options));
		UiShots.add(8, () -> net.minecraft.client.gui.screen.world.CreateWorldScreen.show(client, () -> client.setScreen(parent)));
		UiShots.add(60, () -> { });
		UiShots.shot(client, "c-title-create-world");
		// the pages over the title's place, each from the title: the first frames too
		for (String page : new String[] {"packs", "locker", "store"}) {
			UiShots.add(8, () -> client.setScreen(parent));
			UiShots.add(30, () -> client.setScreen(switch (page) {
				case "packs" -> net.veloclient.velo.client.gui.window.PageTabs.modsPage(parent);
				case "locker" -> net.veloclient.velo.client.gui.CapeEquipScreen.open(parent, 1);
				default -> new net.veloclient.velo.client.gui.store.StoreScreen(parent);
			}));
			UiShots.shot(client, "c-title-" + page + "-first");
			UiShots.add(50, () -> { });
			UiShots.shot(client, "c-title-" + page);
			if (page.equals("packs")) {
				// another tab of the same window: it stands, nothing comes in again
				UiShots.add(1, () -> client.setScreen(net.veloclient.velo.client.gui.window.PageTabs.modsPage(parent)));
				UiShots.shot(client, "c-title-packs-switched");
			}
		}
		// a pet beside you on the title screen
		UiShots.add(8, () -> {
			net.veloclient.velo.dev.pets.PetsModule.tourShoulder("panda", 1.0, false);
			client.setScreen(parent);
		});
		UiShots.add(200, () -> { });
		UiShots.add(1, () -> net.veloclient.velo.VeloClient.LOGGER.info(LOG + "pet: model loaded = {}",
				net.veloclient.velo.dev.pets.PetModel.load("panda") != null));
		UiShots.shot(client, "c-title-pet");
		UiShots.add(5, () -> net.veloclient.velo.dev.pets.PetsModule.tourShoulder(null, 1.0, false));
		// a party invite waiting: the friends button gets its dot (and only then)
		UiShots.add(2, () -> invites(true));
		UiShots.add(20, () -> { });
		UiShots.shot(client, "c-title-invite");
		UiShots.add(2, () -> invites(false));
	}

	private static void invites(boolean waiting) {
		try {
			var invites = net.veloclient.velo.client.network.SocialClient.class.getDeclaredField("partyInvites");
			invites.setAccessible(true);
			var invite = new com.google.gson.JsonObject();
			invite.addProperty("party", "tour");
			invite.addProperty("from", "Tour");
			invites.set(null, waiting ? java.util.List.of(invite) : java.util.List.of());
		} catch (ReflectiveOperationException e) {
			net.veloclient.velo.VeloClient.LOGGER.error(LOG + "no invites", e);
		}
	}

	private static net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen multiplayer(net.minecraft.client.gui.screen.Screen parent) {
		return new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(parent);
	}

	private static void screen(net.minecraft.client.MinecraftClient client, String name,
			java.util.function.Supplier<net.minecraft.client.gui.screen.Screen> make) {
		UiShots.add(8, () -> client.setScreen(make.get()));
		UiShots.add(30, () -> { });
		UiShots.shot(client, "c-" + name);
	}

	private static net.minecraft.client.gui.Click at(double x, double y) {
		return new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
	}

	private static void servers(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
		var screen = multiplayer(parent);
		var list = new net.veloclient.velo.client.gui.servers.VeloServerList[1];
		var file = client.runDirectory.toPath().resolve("servers.dat");
		int[] from = new int[2];
		long[] state = new long[3];   // servers.dat at the press, slowest frame gap, last tick
		UiShots.add(30, () -> client.setScreen(screen));
		UiShots.add(30, () -> {
			for (int i = 0; i < 40; i++) {
				net.veloclient.velo.client.gui.servers.ServerCompat.addToList(screen, "Server " + (i + 1), "127.0.0.1:" + (26000 + i));
			}
		});
		UiShots.add(20, () -> {
			for (var child : screen.children()) {
				if (child instanceof net.veloclient.velo.client.gui.servers.VeloServerList found) {
					list[0] = found;
				}
			}
		});
		UiShots.shot(client, "c-servers");
		// scroll the first card under "All servers" into view, then press it
		Object[] picked = new Object[1];
		UiShots.add(10, () -> {
			try {
				var rows = list[0].getClass().getDeclaredField("rows");
				rows.setAccessible(true);
				for (Object row : (java.util.List<?>) rows.get(list[0])) {
					if ("all".equals(part(row, "section")) && part(row, "server") != null) {
						picked[0] = row;
						var scroll = list[0].getClass().getDeclaredField("scroll");
						scroll.setAccessible(true);
						scroll.setDouble(list[0], Math.max(0, (int) part(row, "y") - 30));
						break;
					}
				}
			} catch (ReflectiveOperationException e) {
				net.veloclient.velo.VeloClient.LOGGER.error(LOG + "no rows", e);
			}
		});
		UiShots.add(3, () -> {
			try {
				var scroll = list[0].getClass().getDeclaredField("scroll");
				scroll.setAccessible(true);
				from[0] = (int) part(picked[0], "x") + 40;
				from[1] = list[0].getY() + 4 + (int) part(picked[0], "y") - (int) scroll.getDouble(list[0]) + 20;
				net.veloclient.velo.VeloClient.LOGGER.info(LOG + "drag: pressing {} {}, scrolled {}", from[0], from[1], (int) scroll.getDouble(list[0]));
			} catch (ReflectiveOperationException e) {
				net.veloclient.velo.VeloClient.LOGGER.error(LOG + "no rows", e);
			}
			state[0] = file.toFile().lastModified();
			list[0].tourMouse = from.clone();
			screen.mouseClicked(at(from[0], from[1]), false);
		});
		for (int i = 1; i <= 30; i++) {
			int step = i;
			UiShots.add(1, () -> {
				long now = System.nanoTime();
				if (step > 1) {
					state[1] = Math.max(state[1], now - state[2]);
				}
				state[2] = now;
				int x = from[0] + (screen.width / 2) * step / 30;
				int y = from[1] + screen.height * 3 / 5 * step / 30;
				list[0].tourMouse = new int[] {x, y};
				screen.mouseDragged(at(x, y), screen.width / 60.0, 5);
			});
		}
		UiShots.shot(client, "c-servers-drag");
		UiShots.add(20, () -> {
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "drag: servers.dat written while dragging = {}, slowest tick {} ms",
					file.toFile().lastModified() != state[0], state[1] / 1_000_000);
			var before = names(screen);
			long start = System.nanoTime();
			screen.mouseReleased(at(list[0].tourMouse[0], list[0].tourMouse[1]));
			list[0].tourMouse = null;
			var after = names(screen);
			int was = -1, now = -1;
			for (int i = 0; i < before.size(); i++) {
				if (!before.get(i).equals(after.get(i)) && was < 0) {
					was = i;
					var moved = new java.util.ArrayList<>(before);
					String name = moved.remove(i);
					now = after.indexOf(name);
					moved.add(now, name);
					if (!moved.equals(after)) {
						var other = new java.util.ArrayList<>(before);
						name = after.get(i);
						was = other.indexOf(name);
						other.remove(was);
						now = i;
						other.add(i, name);
						if (!other.equals(after)) {
							now = -99;
						}
					}
				}
			}
			long ms = (System.nanoTime() - start) / 1_000_000;
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "drag: released in {} ms, one move {} -> {} (-1 nothing moved, -99 not a single move)",
					ms, was, now);
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "drag: ASSERT {} (release under 100 ms, moved 4 slots or more in one move)",
					ms < 100 && was >= 0 && now >= 0 && Math.abs(now - was) >= 4 ? "PASS" : "FAIL");
		});
		UiShots.shot(client, "c-servers-dropped");
		UiShots.add(5, () -> {
			var saved = names(screen);
			var disk = new net.minecraft.client.option.ServerList(client);
			disk.loadFile();
			boolean same = disk.size() == saved.size();
			for (int i = 0; same && i < saved.size(); i++) {
				same = disk.get(i).name.equals(saved.get(i));
			}
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "drag: servers.dat on disk has the new order = {}", same);
			for (int i = 0; i < 40; i++) {
				int port = 26000 + i;
				var servers = screen.getServerList();
				for (int j = servers.size() - 1; j >= 0; j--) {
					if (servers.get(j).address.equals("127.0.0.1:" + port)) {
						servers.remove(servers.get(j));
					}
				}
			}
			servers(screen).saveFile();
			net.veloclient.velo.VeloClient.LOGGER.info(LOG + "removed the {} test servers", saved.size() - servers(screen).size());
		});
	}

	private static Object part(Object row, String name) throws ReflectiveOperationException {
		var method = row.getClass().getDeclaredMethod(name);
		method.setAccessible(true);
		return method.invoke(row);
	}

	private static net.minecraft.client.option.ServerList servers(net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen screen) {
		return screen.getServerList();
	}

	private static java.util.List<String> names(net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen screen) {
		var list = screen.getServerList();
		java.util.List<String> out = new java.util.ArrayList<>();
		for (int i = 0; i < list.size(); i++) {
			out.add(list.get(i).name);
		}
		return out;
	}

	/** Essential's three buttons where it puts them (y 36, centred), on its own list and on the others. */
	private static void tabs(net.minecraft.client.MinecraftClient client, net.minecraft.client.gui.screen.Screen parent) {
		for (boolean other : new boolean[] {false, true}) {
			var screen = multiplayer(parent);
			UiShots.add(10, () -> {
				System.setProperty("velo.test.essentialTab", Boolean.toString(other));
				client.setScreen(screen);
				int[] x = {-154, -50, 54};
				String[] words = {"Favorites", "Friends", "Discover"};
				for (int i = 0; i < 3; i++) {
					net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(net.minecraft.client.gui.widget.ButtonWidget
							.builder(net.minecraft.text.Text.literal(words[i]), b -> { }).dimensions(screen.width / 2 + x[i], 36, 100, 20).build());
				}
				net.veloclient.velo.client.gui.servers.VeloServers.reskin(screen);
			});
			UiShots.shot(client, "c-tab-" + (other ? "friends-first-frames" : "favorites"));
			UiShots.add(30, () -> { });
			UiShots.shot(client, "c-tab-" + (other ? "friends" : "favorites-settled"));
		}
		UiShots.add(5, () -> System.clearProperty("velo.test.essentialTab"));
	}
	//?}
}

package net.veloclient.velo.client.devtools;

/**
 * Dev-only, {@code -Dvelo.uiShots.only=final}: the sidebar hover and the Locker morph frame by frame, the popups, then
 * out of a normal world to the title: its friends dot, the Locker (dragged with mouse events), the vanilla screens under
 * it and the multiplayer tabs.
 */
final class FinalShots {

	private FinalShots() {
	}

	//? if >=1.21.10 && <26.1 {
	static void plan(net.minecraft.client.MinecraftClient client) {
		add(5, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride(System.getProperty("velo.uiShots.look", "glass")));
		screen(client, () -> new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
		shot(client, "rest");
		add(2, () -> mouse(client, 214, 299));
		for (int i = 0; i < 4; i++) {
			shot(client, "nav-hover" + i);
		}
		add(10, () -> { });
		shot(client, "nav-hover-rest");
		add(2, () -> mouse(client, 5, 5));
		// Modules -> Locker -> Modules -> Store -> Modules, the first frames of each morph
		String[][] morph = {{"lk-in", "204", "362"}, {"lk-out", "209", "254"}, {"st-in", "198", "406"}, {"st-out", "209", "254"}};
		for (String[] m : morph) {
			add(20, () -> { });
			add(1, () -> click(client, Integer.parseInt(m[1]), Integer.parseInt(m[2])));
			for (int i = 0; i < 5; i++) {
				shot(client, m[0] + i);
			}
			add(20, () -> { });
			shot(client, m[0] + "-rest");
		}
		screen(client, () -> new net.veloclient.velo.client.gui.store.StoreScreen(null));
		add(40, () -> {
			var bundles = net.veloclient.velo.client.network.StoreClient.bundles();
			var bundle = bundles.isEmpty() ? new net.veloclient.velo.client.network.StoreClient.Bundle("t", "Winter Bundle",
					"Everything from the winter drop in one go.", java.util.List.of("a", "b", "c"), 900) : bundles.getFirst();
			log("bundles from the catalog: " + bundles.size(), true);
			client.setScreen(new net.veloclient.velo.client.gui.store.BundleScreen(client.currentScreen, bundle));
		});
		add(20, () -> { });
		shot(client, "bundle");
		add(5, () -> client.currentScreen.close());
		add(20, () -> net.veloclient.velo.client.gui.store.PurchaseConfirm.ask(client.currentScreen, "Midnight Cloak", 500, () -> { }));
		add(20, () -> { });
		shot(client, "confirm");
		add(1, () -> {
			String unknown = net.veloclient.velo.client.gui.store.PurchaseConfirm.message(false, 500, -1);
			log("unknown balance says only the price: " + unknown, unknown.equals("This costs 500 Velo Coins."));
			log("confirm is a popup", client.currentScreen instanceof net.veloclient.velo.client.gui.window.VeloPopup);
		});
		add(5, () -> client.setScreen(null));

		// a normal world, quit from its ground: the saved place must reach far behind you
		add(10, () -> command(client, "spreadplayers 300 300 0 8 false @a"));
		add(200, () -> command(client, "execute as @a at @s run tp @s ~ ~ ~ 0 5"));
		add(100, () -> client.setScreen(new net.minecraft.client.gui.screen.GameMenuScreen(true)));
		add(30, () -> {
			long from = System.nanoTime();
			String quit = net.minecraft.client.resource.language.I18n.translate("menu.returnToMenu");
			for (var child : new java.util.ArrayList<>(client.currentScreen.children())) {
				if (child instanceof net.minecraft.client.gui.widget.ButtonWidget button && button.getMessage().getString().equals(quit)) {
					button.onPress(null);
					break;
				}
			}
			long ms = (System.nanoTime() - from) / 1_000_000;
			log("quit to title took " + ms + " ms", client.world == null && ms < 5000);
		});

		var title = new net.minecraft.client.gui.screen.TitleScreen();
		screen(client, () -> title);
		add(60, () -> friends(0));
		String[] states = {"none", "request", "message", "party"};
		for (int i = 0; i < states.length; i++) {
			int state = i;
			add(5, () -> friends(state));
			add(10, () -> log("friends dot for " + states[state] + ": " + waiting(), waiting() == (state > 0)));
			shot(client, "title-" + states[i]);
		}
		add(2, () -> friends(0));
		// a title button's icon, frame by frame
		for (int i = 0; i < 5; i++) {
			shot(client, "icon" + i);
			if (i == 0) {
				add(0, () -> mouse(client, 110, 420));
			}
		}
		add(2, () -> mouse(client, 5, 5));

		screen(client, () -> net.veloclient.velo.client.gui.CapeEquipScreen.open(title, 1));
		add(30, () -> { });
		shot(client, "locker");
		// press on you, drag across, let go
		float[] before = new float[1];
		add(5, () -> before[0] = turn());
		add(5, () -> drag(client, 640, 420, 960, 420));
		add(1, () -> {
			float moved = Math.abs(turn() - before[0]);
			log("dragging on the player turns you by " + moved + " rad", moved > 0.02f && moved < 1.2f);
		});
		add(30, () -> { });
		shot(client, "locker-dragged");
		// and once more, pressing right on the body
		add(5, () -> before[0] = turn());
		add(5, () -> drag(client, 725, 440, 520, 440));
		add(1, () -> {
			float moved = Math.abs(turn() - before[0]);
			log("dragging from the body turns you by " + moved + " rad", moved > 0.02f && moved < 1.2f);
		});
		add(30, () -> { });
		shot(client, "locker-dragged-body");
		for (int kind : new int[] {2, 7, 8, 9, 3, 6, 5, 10, 0, 4}) {
			add(14, () -> {
				int[] box = kindBox(kind);
				click(client, center(client, box[0], box[2]), center(client, box[1], box[3]));
			});
			add(20, () -> { });
			shot(client, "locker-kind" + kind);
		}

		screen(client, () -> new net.minecraft.client.gui.screen.option.OptionsScreen(title, client.options));
		add(60, () -> { });
		shot(client, "options");
		screen(client, () -> new net.minecraft.client.gui.screen.option.SoundOptionsScreen(title, client.options));
		add(20, () -> { });
		shot(client, "options-sound");
		screen(client, () -> new net.minecraft.client.gui.screen.option.VideoOptionsScreen(title, client, client.options));
		add(20, () -> { });
		shot(client, "options-video");
		add(5, () -> net.minecraft.client.gui.screen.world.CreateWorldScreen.show(client, () -> client.setScreen(title)));
		add(60, () -> { });
		shot(client, "create-game");
		add(5, () -> click(client, 800, 24));
		for (int i = 0; i < 3; i++) {
			shot(client, "create-world-switch" + i);
		}
		add(20, () -> { });
		shot(client, "create-world");

		for (boolean other : new boolean[] {false, true}) {
			var multiplayer = new net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen(title);
			add(20, () -> {
				System.setProperty("velo.test.essentialTab", Boolean.toString(other));
				client.setScreen(multiplayer);
				int[] x = {-154, -50, 54};
				String[] words = {"Favorites", "Friends", "Discover"};
				for (int i = 0; i < 3; i++) {
					int tab = i;
					net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(multiplayer).add(net.minecraft.client.gui.widget.ButtonWidget
							.builder(net.minecraft.text.Text.literal(words[i]), b -> log("Essential's own button " + tab + " pressed", true))
							.dimensions(multiplayer.width / 2 + x[i], 36, 100, 20).build());
				}
				net.veloclient.velo.client.gui.servers.VeloServers.reskin(multiplayer);
			});
			add(20, () -> { });
			shot(client, "tab-" + (other ? "friends" : "favorites"));
		}
		add(5, () -> System.clearProperty("velo.test.essentialTab"));
		add(5, () -> client.setScreen(title));
	}

	private static void friends(int state) {
		var fake = new net.veloclient.velo.client.network.SocialClient.State();
		var friend = new net.veloclient.velo.client.network.SocialClient.Friend();
		friend.uuid = "00000000000000000000000000000001";
		friend.username = "Tour";
		friend.unread = state == 2 ? 1 : 0;
		fake.friends = java.util.List.of(friend);
		fake.incoming = state == 1 ? java.util.List.of(new net.veloclient.velo.client.network.SocialClient.Request()) : java.util.List.of();
		net.veloclient.velo.client.network.SocialClient.loadDemo(fake, java.util.Map.of());
		try {
			var invites = net.veloclient.velo.client.network.SocialClient.class.getDeclaredField("partyInvites");
			invites.setAccessible(true);
			var invite = new com.google.gson.JsonObject();
			invite.addProperty("party", "tour");
			invite.addProperty("from", "Tour");
			invites.set(null, state == 3 ? java.util.List.of(invite) : java.util.List.of());
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static boolean waiting() {
		try {
			var method = Class.forName("net.veloclient.velo.client.gui.title.TitleMenu").getDeclaredMethod("friendsWaiting");
			method.setAccessible(true);
			return (boolean) method.invoke(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static float turn() {
		try {
			var field = Class.forName("net.veloclient.velo.client.lobby.LobbyPlayer").getDeclaredField("goalTurn");
			field.setAccessible(true);
			return field.getFloat(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static int[] kindBox(int kind) {
		try {
			var method = net.veloclient.velo.client.gui.CapeEquipScreen.class.getDeclaredMethod("kindBox", int.class);
			method.setAccessible(true);
			return (int[]) method.invoke(null, kind);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The middle of a gui-px span, as a framebuffer position. */
	private static int center(net.minecraft.client.MinecraftClient client, int from, int size) {
		return (int) Math.round((from + size / 2.0) * client.getWindow().getFramebufferWidth() / client.currentScreen.width);
	}

	private static void command(net.minecraft.client.MinecraftClient client, String command) {
		var server = client.getServer();
		server.execute(() -> server.getCommandManager().parseAndExecute(server.getCommandSource(), command));
	}

	private static void add(int wait, Runnable run) {
		UiShots.add(wait, run);
	}

	private static void shot(net.minecraft.client.MinecraftClient client, String name) {
		add(1, () -> net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-" + name + ".png",
				client.getFramebuffer(), 1, msg -> { }));
	}

	private static void screen(net.minecraft.client.MinecraftClient client, java.util.function.Supplier<net.minecraft.client.gui.screen.Screen> make) {
		add(5, () -> client.setScreen(make.get()));
		add(30, () -> { });
	}

	private static void mouse(net.minecraft.client.MinecraftClient client, int px, int py) {
		var window = client.getWindow();
		try {
			var x = net.minecraft.client.Mouse.class.getDeclaredField("x");
			var y = net.minecraft.client.Mouse.class.getDeclaredField("y");
			x.setAccessible(true);
			y.setAccessible(true);
			x.setDouble(client.mouse, px * window.getWidth() / (double) window.getFramebufferWidth());
			y.setDouble(client.mouse, py * window.getHeight() / (double) window.getFramebufferHeight());
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static net.minecraft.client.gui.Click at(net.minecraft.client.MinecraftClient client, int px, int py) {
		double f = client.currentScreen.width / (double) client.getWindow().getFramebufferWidth();
		return new net.minecraft.client.gui.Click(px * f, py * f, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
	}

	private static void click(net.minecraft.client.MinecraftClient client, int px, int py) {
		mouse(client, px, py);
		var screen = client.currentScreen;
		var at = at(client, px, py);
		screen.mouseClicked(at, false);
		if (client.currentScreen == screen) {
			screen.mouseReleased(at);
		}
	}

	/** A press, a run of small moves and a release, as a hand makes them. */
	private static void drag(net.minecraft.client.MinecraftClient client, int fromX, int y, int toX, int toY) {
		var screen = client.currentScreen;
		var last = at(client, fromX, y);
		mouse(client, fromX, y);
		screen.mouseClicked(last, false);
		for (int i = 1; i <= 16; i++) {
			var next = at(client, fromX + (toX - fromX) * i / 16, y + (toY - y) * i / 16);
			screen.mouseDragged(next, next.x() - last.x(), next.y() - last.y());
			last = next;
		}
		screen.mouseReleased(last);
	}

	private static void log(String what, boolean ok) {
		net.veloclient.velo.VeloClient.LOGGER.info("[UiShots] {} {}", ok ? "PASS" : "FAIL", what);
	}
	//?}
}

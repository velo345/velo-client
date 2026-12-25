package net.veloclient.velo.client.devtools;

/**
 * Dev-only: {@code -Dvelo.contentShots=world|title} - opens the content pages (Store, Locker, Media, Mods &amp; Packs,
 * Waypoints), clicks through them with mouse clicks on the screens, checks what the clicks did and saves
 * screenshots/ui-*.png, then quits.
 */
public final class ContentShots {

	private ContentShots() {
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
		String mode = System.getProperty("velo.contentShots", "");
		if (mode.isEmpty()) {
			return;
		}
		//? if >=1.21.10 && <26.1 {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.getOverlay() != null) {
				return;
			}
			if (mode.equals("world") && client.player == null) {
				createWorld(client);
				return;
			}
			if (!planned) {
				planned = true;
				plan(client, mode);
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
			} catch (Throwable e) {
				net.veloclient.velo.VeloClient.LOGGER.error("[ContentShots] FAIL step threw", e);
			}
			countdown = step.pause();
		});
		//?}
	}

	//? if >=1.21.10 && <26.1 {
	private static void createWorld(net.minecraft.client.MinecraftClient client) {
		if (client.world != null) {
			return;
		}
		int m = ++menuTicks;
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

	private static void add(int wait, Runnable run) {
		STEPS.add(new Step(wait, run));
	}

	private static void shot(String name) {
		add(6, () -> {
			var client = net.minecraft.client.MinecraftClient.getInstance();
			net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "ui-" + name + ".png",
					client.getFramebuffer(), 1, msg -> { });
		});
	}

	private static void open(java.util.function.Supplier<net.minecraft.client.gui.screen.Screen> make) {
		add(40, () -> net.minecraft.client.MinecraftClient.getInstance().setScreen(make.get()));
	}

	private static net.minecraft.client.gui.screen.Screen current() {
		return net.minecraft.client.MinecraftClient.getInstance().currentScreen;
	}

	private static void click(double x, double y) {
		var screen = current();
		var click = new net.minecraft.client.gui.Click(x, y, new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
		screen.mouseClicked(click, false);
		current().mouseReleased(click);
	}

	private static void check(boolean ok, String what) {
		net.veloclient.velo.VeloClient.LOGGER.info("[ContentShots] {} {}", ok ? "OK" : "FAIL", what);
	}

	private static Object field(Object target, String name) {
		for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
			try {
				var f = type.getDeclaredField(name);
				f.setAccessible(true);
				return f.get(target);
			} catch (NoSuchFieldException e) {
				// further up
			} catch (IllegalAccessException e) {
				throw new IllegalStateException(e);
			}
		}
		throw new IllegalStateException("no field " + name);
	}

	private static Object call(Object target, String name, Object... args) {
		for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
			for (var method : type.getDeclaredMethods()) {
				if (method.getName().equals(name) && method.getParameterCount() == args.length) {
					try {
						method.setAccessible(true);
						return method.invoke(target, args);
					} catch (ReflectiveOperationException e) {
						throw new IllegalStateException(e);
					}
				}
			}
		}
		throw new IllegalStateException("no method " + name);
	}

	/** Clicks the category in the left column and checks the page followed. */
	private static void columnTab(int index, String shotName) {
		add(14, () -> {
			var screen = current();
			int count = ((String[]) call(screen, "headerTabs")).length;
			if (index >= count) {
				return;
			}
			int[] box = (int[]) call(screen, "columnBox", index, count);
			click(box[0] + box[2] / 2.0, box[1] + box[3] / 2.0);
			add(0, () -> { });
			check(current() != screen || (int) call(current(), "headerTab") == index,
					screen.getClass().getSimpleName() + " left tab " + index + " -> " + current().getClass().getSimpleName() + " " + call(current(), "headerTab"));
		});
		if (shotName != null) {
			shot(shotName);
		}
	}

	/** Clicks a header pill tab (Media, Map, Mods & Packs). */
	private static void headerTab(int index, String expectScreen, String shotName) {
		add(24, () -> {
			var screen = current();
			int[] x = (int[]) field(screen, "tabX");
			int[] w = (int[]) field(screen, "tabW");
			int top = (int) field(screen, "windowY");
			int bottom = (int) call(screen, "contentY");
			if (index >= x.length) {
				check(false, screen.getClass().getSimpleName() + " has no header tab " + index);
				return;
			}
			int before = top + (bottom - top) / 2;
			// the pill row is somewhere in the header: try its lines from the bottom up until the screen reacts
			for (int y = bottom - 8; y > top; y -= 6) {
				click(x[index] + w[index] / 2.0, y);
				if (current().getClass().getSimpleName().equals(expectScreen) && (int) call(current(), "headerTab") == index) {
					before = y;
					break;
				}
			}
			check(current().getClass().getSimpleName().equals(expectScreen) && (int) call(current(), "headerTab") == index,
					screen.getClass().getSimpleName() + " header tab " + index + " -> " + current().getClass().getSimpleName() + " (y " + before + ")");
		});
		if (shotName != null) {
			shot(shotName);
		}
	}

	private static void headerExtras() {
		add(5, () -> {
			var screen = current();
			int freeX = (int) field(screen, "freeX");
			int freeW = (int) field(screen, "freeW");
			int discordX = (int) field(screen, "discordX");
			int discordW = (int) field(screen, "discordW");
			int ownerX = (int) field(screen, "ownerX");
			int ownerW = (int) field(screen, "ownerW");
			int coinsX = (int) field(screen, "coinsX");
			boolean ok = freeX + freeW <= discordX && discordX + discordW <= (ownerW > 0 ? ownerX : coinsX) && (ownerW == 0 || ownerX + ownerW <= coinsX);
			check(ok, "store header: free " + freeX + "+" + freeW + ", discord " + discordX + "+" + discordW + ", owner " + ownerX + "+" + ownerW + ", coins " + coinsX);
		});
	}

	/** Clicks the picked card's "Details", shoots the popup and closes it. */
	private static void detail(String name) {
		add(20, () -> {
			for (var child : current().children()) {
				if (child instanceof net.minecraft.client.gui.widget.ClickableWidget button && button.getMessage().getString().equals("Details")) {
					click(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
					return;
				}
			}
			check(false, "no Details button for the " + name);
		});
		add(60, () -> check(current() instanceof net.veloclient.velo.client.gui.window.VeloPopup,
				name + " details is a popup: " + current().getClass().getSimpleName()));
		if (name.equals("cloak")) {
			add(10, () -> check(net.veloclient.velo.client.cosmetics.CapeManager.renderCape().map(c -> "cape_wildfire".equals(c.id())).orElse(false),
					"the cloak is still tried on in its popup: " + net.veloclient.velo.client.cosmetics.CapeManager.renderCape().map(c -> c.id()).orElse("none")));
		}
		shot("popup-" + name);
		add(30, () -> current().close());
	}

	private static void clickCard(String type, int index) {
		int n = 0;
		for (var child : current().children()) {
			if (child.getClass().getSimpleName().equals(type) && child instanceof net.minecraft.client.gui.widget.ClickableWidget card && n++ == index) {
				click(card.getX() + card.getWidth() / 2.0, card.getY() + card.getHeight() / 2.0);
				return;
			}
		}
		check(false, "no " + type + " " + index);
	}

	private static void store(String prefix) {
		open(() -> new net.veloclient.velo.client.gui.store.StoreScreen(null));
		add(40, () -> { });
		shot(prefix + "store");
		headerExtras();
		for (int i : new int[] {1, 2, 6, 7, 3, 4, 5, 8, 9}) {
			columnTab(i, i == 1 || i == 8 ? prefix + "store-tab" + i : null);
		}
		// the added pages (pets, shields), then back to the first ones: the column must keep working
		columnTab(10, prefix + "store-tab10");
		columnTab(11, prefix + "store-tab11");
		add(10, () -> clickShieldCard(1));
		add(60, () -> check(current() instanceof net.veloclient.velo.client.gui.store.StoreScreen, "shield card picked, still in the store"));
		shot(prefix + "store-shield-tryon");
		add(10, () -> clickShieldCard(1));
		add(80, () -> check(!(current() instanceof net.veloclient.velo.client.gui.store.StoreScreen), "second click opens the shield's page"));
		shot(prefix + "store-shield-detail");
		add(20, () -> current().close());
		columnTab(0, null);
		columnTab(2, prefix + "store-back-cloaks");
	}

	private static void clickShieldCard(int index) {
		int n = 0;
		for (var child : current().children()) {
			if (child.getClass().getName().endsWith("ShieldScreens$Card") && child instanceof net.minecraft.client.gui.widget.ClickableWidget card && n++ == index) {
				click(card.getX() + card.getWidth() / 2.0, card.getY() + card.getHeight() / 2.0);
				return;
			}
		}
		check(false, "no shield card " + index);
	}

	/** Clicks a kind in the Locker's own column and checks the Locker followed. */
	private static void lockerKind(int kind, String shotName) {
		add(14, () -> {
			var screen = current();
			int[] box = kindBox(kind);
			click(box[0] + box[2] / 2.0, box[1] + box[3] / 2.0);
			check(current() != screen || (int) call(current(), "headerTab") == kind,
					"locker kind " + kind + " -> " + current().getClass().getSimpleName() + " " + call(current(), "headerTab"));
		});
		shot(shotName);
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

	private static void locker(String prefix) {
		open(() -> new net.veloclient.velo.client.gui.CapeEquipScreen(null));
		add(30, () -> { });
		shot(prefix + "locker");
		for (int i : new int[] {2, 7, 8, 9, 3, 6, 5, 10, 0, 4, 1}) {
			lockerKind(i, prefix + "locker-kind" + i);
		}
		add(5, () -> net.minecraft.client.MinecraftClient.getInstance().setScreen(null));
	}

	private static void plan(net.minecraft.client.MinecraftClient client, String mode) {
		add(10, () -> net.veloclient.velo.client.gui.glass.MenuTheme.tourOverride("glass"));
		if (mode.equals("title")) {
			store("title-");
			locker("title-");
			return;
		}
		add(60, () -> { });
		store("");
		locker("");

		// Waypoints and Map: same header line, both clickable; add / edit as a popup over the window
		open(() -> new net.veloclient.velo.client.gui.WaypointsScreen(null));
		shot("waypoints");
		headerTab(1, "WorldMapScreen", "map");
		headerTab(0, "WaypointsScreen", "waypoints-back");
		add(30, () -> client.setScreen(net.veloclient.velo.client.gui.WaypointEditScreen.createAt(current(), null, "minecraft:overworld", 0, 64, 0)));
		shot("waypoint-popup");

		// Clips / Screenshots / Fight Recaps, and a thumbnail growing into the viewer
		open(() -> new net.veloclient.velo.client.gui.media.MediaScreen(null));
		shot("media-clips");
		headerTab(1, "MediaScreen", "media-screenshots");
		add(30, () -> { });
		add(1, () -> {
			@SuppressWarnings("unchecked")
			var hits = (java.util.List<net.veloclient.velo.client.gui.widget.VeloUi.Hit>) field(current(), "hits");
			// the last thing drawn in the gallery is a tile
			var tile = hits.isEmpty() ? null : hits.get(hits.size() - 1);
			check(tile != null, "a screenshot tile to click");
			if (tile != null) {
				var click = new net.minecraft.client.gui.Click(tile.x() + tile.width() / 2.0, tile.y() + tile.height() / 2.0,
						new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0));
				current().mouseClicked(click, false);
			}
		});
		add(2, () -> { });
		shot("media-growing");
		add(20, () -> { });
		shot("media-viewer");
		add(1, () -> current().keyPressed(new net.minecraft.client.input.KeyInput(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0)));
		add(2, () -> { });
		shot("media-shrinking");
		add(20, () -> check(field(current(), "viewing") == null, "Esc from the viewer lands in the gallery"));
		headerTab(2, "FightRecapScreen", "media-recaps");
		headerTab(0, "MediaScreen", "media-clips-back");

		// Mods & Packs: the profile bar, its menu, and another profile's mods
		open(() -> new net.veloclient.velo.client.gui.VeloSwitchboardScreen(null));
		add(40, () -> { });
		shot("mods");
		add(10, () -> click((int) call(current(), "contentX") + 20, (int) call(current(), "contentY") + 15));
		shot("mods-profiles");
		add(10, () -> {
			var list = (java.util.List<?>) field(current(), "launcherProfiles");
			check(list.size() > 1, "launcher profiles listed: " + list.size());
			if (list.size() > 1) {
				call(current(), "pick", list.get(1));
			}
		});
		add(100, () -> { });
		shot("mods-other-profile");
		add(10, () -> current().close());
		// timing: a touched pack forces the full rescan that every open used to do
		add(10, () -> {
			try {
				java.nio.file.Files.setLastModifiedTime(client.runDirectory.toPath().resolve("resourcepacks/fx-pack-1.zip"),
						java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
			} catch (java.io.IOException ignored) {
				// no fixture packs: nothing to time
			}
		});
		open(() -> new net.veloclient.velo.client.gui.VeloSwitchboardScreen(null));
		headerTab(1, "VeloPacksScreen", "packs");
		headerTab(0, "VeloModsScreen", "mods-back");
		headerTab(1, "VeloPacksScreen", null);
		add(5, () -> current().close());

		// the store's and the locker's pages open as popups over the window they came from
		open(() -> new net.veloclient.velo.client.gui.store.StoreScreen(null));
		add(30, () -> { });
		columnTab(1, null);
		detail("wing");
		columnTab(2, null);
		detail("cloak");
		// these three lost their try-on when the page underneath closed it after the popup had set it
		add(20, () -> client.setScreen(new net.veloclient.velo.client.gui.store.WingDetailScreen(current(),
				net.veloclient.velo.client.cosmetics.wings.WingsManager.catalog().stream().filter(w -> w.id().equals("phoenix")).findFirst().orElseThrow())));
		add(60, () -> { });
		shot("popup-phoenix");
		add(30, () -> current().close());
		add(20, () -> client.setScreen(new net.veloclient.velo.client.gui.store.AuraDetailScreen(current(),
				net.veloclient.velo.client.cosmetics.aura.AuraManager.catalog().get(0))));
		add(60, () -> { });
		shot("popup-aura");
		add(30, () -> current().close());
		add(20, () -> client.setScreen(new net.veloclient.velo.client.gui.store.EmoteDetailScreen(current(),
				net.veloclient.velo.client.emotes.EmoteCatalog.catalog().get(0))));
		add(60, () -> { });
		shot("popup-emote");
		add(30, () -> current().close());
		columnTab(10, null);
		add(10, () -> clickCard("VeloPetCard", 1));
		// a pet card opens its page by itself
		add(60, () -> check(current() instanceof net.veloclient.velo.client.gui.window.VeloPopup, "pet details is a popup: " + current().getClass().getSimpleName()));
		shot("popup-pet");
		add(30, () -> current().close());
		add(10, () -> client.setScreen(new net.veloclient.velo.client.gui.store.BuyCoinsScreen(current())));
		add(30, () -> { });
		shot("popup-coins");
		add(30, () -> current().close());
		add(10, () -> {
			try {
				var method = Class.forName("net.veloclient.velo.client.gui.store.StoreItems").getDeclaredMethod("bundles");
				method.setAccessible(true);
				var bundle = (net.veloclient.velo.client.network.StoreClient.Bundle) ((java.util.List<?>) method.invoke(null)).get(0);
				client.setScreen(new net.veloclient.velo.client.gui.store.BundleScreen(current(), bundle));
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		});
		add(30, () -> { });
		shot("popup-bundle");
		add(30, () -> current().close());
		add(10, () -> check(current() instanceof net.veloclient.velo.client.gui.store.StoreScreen, "popups closed back into the store"));
		add(5, () -> client.setScreen(null));

		// a video clip: its thumbnail grows into the player
		open(() -> new net.veloclient.velo.client.gui.media.MediaScreen(null));
		headerTab(0, "MediaScreen", "clip-grid");
		add(1, () -> {
			@SuppressWarnings("unchecked")
			var hits = (java.util.List<net.veloclient.velo.client.gui.widget.VeloUi.Hit>) field(current(), "hits");
			var tile = hits.isEmpty() ? null : hits.get(hits.size() - 1);
			check(tile != null, "a clip tile to click");
			if (tile != null) {
				current().mouseClicked(new net.minecraft.client.gui.Click(tile.x() + tile.width() / 2.0, tile.y() + tile.height() / 2.0,
						new net.minecraft.client.input.MouseInput(net.veloclient.velo.client.util.Keys.MOUSE_LEFT, 0)), false);
			}
		});
		add(2, () -> { });
		shot("clip-growing");
		add(60, () -> check(field(current(), "viewing") != null, "clip player open"));
		shot("clip-player");
		add(5, () -> client.setScreen(null));
		open(() -> new net.veloclient.velo.client.gui.FriendsScreen(null));
		shot("friends");
		add(5, () -> client.setScreen(null));
	}
	//?}
}

package net.veloclient.velo.dev;

import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.dev.notes.Note;
import net.veloclient.velo.dev.notes.NoteEditScreen;
import net.veloclient.velo.dev.notes.NotePlacer;
import net.veloclient.velo.dev.notes.NoteStore;
import net.veloclient.velo.dev.notes.NotesListScreen;
import net.veloclient.velo.dev.notes.NotesMc;
import net.veloclient.velo.dev.storage.StorageHighlight;
import net.veloclient.velo.dev.storage.StorageIndex;
import net.veloclient.velo.dev.storage.StorageScreen;
import net.veloclient.velo.dev.storage.StorageStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Dev-only screenshot scenes for dev-build features ({@code -Dvelo.screenshotTour.scenes=dev:storage,dev:notes}),
 * called by the core ScreenshotTour. Fills in demo data around you (run it with {@code -Dvelo.home=<temp dir>} so the
 * demo never mixes with real data).
 */
public final class DevTour {

	private DevTour() {
	}

	public static List<Object[]> scene(String name, Consumer<String> shot) {
		return switch (name) {
			case "storage" -> storage(shot);
			case "notes" -> notes(shot);
			case "notesview" -> notesView(shot);
			case "pets" -> pets(shot);
			case "perch" -> perch(shot);
			case "shoulder" -> shoulder(shot, true);
			case "shoulderpenguin" -> shoulder(shot, false);
			case "lockerscroll" -> lockerScroll(shot);
			default -> List.of();
		};
	}

	private static Object[] step(int delay, Runnable run) {
		return new Object[] {delay, run};
	}

	private static MinecraftClient client() {
		return MinecraftClient.getInstance();
	}

	// ---- Pets: riding ----

	private static void hud(boolean hidden) {
		//? if <26.1 {
		client().options.hudHidden = hidden;
		//?}
		//? if >=26.2 {
		/*if (client().gui.hud.isHidden() != hidden) {
			client().gui.hud.toggle();
		}
		*///?}
	}

	/** Each pet ridden in turn: side, front, behind (orbit camera) and first person (the lifted view). */
	private static List<Object[]> pets(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, () -> {
			tidyWorld();
			hud(true);
			net.veloclient.velo.module.ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			// Nothing in the way of judging the seat: no armour, wings or aura, a normal field of view.
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(null);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(null);
			if (client().player != null) {
				//? if <26.1 {
				client().player.networkHandler.sendChatCommand("clear @s");
				//?} else {
				/*client().player.connection.sendCommand("clear @s");
				*///?}
			}
			//? if >=26.2 {
			/*client().options.fov().set(55);
			*///?}
		}));
		for (String pet : List.of("ember", "tiger", "owl", "jelly", "panda")) {
			steps.add(step(10, () -> net.veloclient.velo.dev.pets.PetsModule.tourRide(pet, true)));
			steps.add(step(40, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 90f, 3.6)));
			steps.add(step(25, () -> shot.accept("pet-ride-" + pet + "-side")));
			steps.add(step(2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 150f, 3.6)));
			steps.add(step(20, () -> shot.accept("pet-ride-" + pet + "-front")));
			steps.add(step(2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 20f, 3.6)));
			steps.add(step(20, () -> shot.accept("pet-ride-" + pet + "-back")));
			steps.add(step(2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f)));
			steps.add(step(20, () -> shot.accept("pet-ride-" + pet + "-first")));
		}
		steps.add(step(2, () -> {
			net.veloclient.velo.dev.pets.PetsModule.tourRide(null, false);
			hud(false);
		}));
		return steps;
	}

	/** Mini-Me hopping onto your shoulder (a picture every 4 ticks), then the held pose a while later. */
	private static List<Object[]> perch(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, () -> {
			tidyWorld();
			hud(true);
			net.veloclient.velo.module.ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			net.veloclient.velo.dev.pets.PetsModule.tourRide("mini", false);
			//? if >=26.2 {
			/*client().options.fov().set(55);
			*///?}
		}));
		steps.add(step(5, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 140f, 3.2)));
		steps.add(step(395, () -> shot.accept("perch-before")));
		for (int i = 0; i < 60; i++) {
			int k = i;
			steps.add(step(4, () -> shot.accept(String.format("perch-%02d", k))));
		}
		for (int i = 0; i < 6; i++) {
			int k = i;
			steps.add(step(40, () -> shot.accept("perch-held-" + k)));
		}
		steps.add(step(2, () -> {
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			net.veloclient.velo.dev.pets.PetsModule.tourRide(null, false);
			hud(false);
		}));
		return steps;
	}

	/**
	 * Pets on your shoulder: the penguin at every size, standing / sneaking, old vs new; every other pet; walking with the
	 * penguin (last: you may walk off a ledge); the Locker's size slider. Needs toggleCrouch:false in options.txt.
	 */
	private static List<Object[]> shoulder(Consumer<String> shot, boolean everyPet) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, () -> {
			tidyWorld();
			hud(true);
			net.veloclient.velo.module.ModuleRegistry.get("free-look").ifPresent(m -> m.setEnabled(true));
			net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(null);
			net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(null);
			if (client().player != null) {
				//? if <26.1 {
				client().player.networkHandler.sendChatCommand("clear @s");
				//?} else {
				/*client().player.connection.sendCommand("clear @s");
				*///?}
			}
			//? if >=26.2 {
			/*client().options.fov().set(55);
			*///?}
		}));
		steps.add(step(5, () -> {
			turn(look()[0], 8f);
			if (client().player != null) {
				// creative: walking off a ledge at the end must not kill you (the death is saved into the world)
				//? if <26.1 {
				client().player.networkHandler.sendChatCommand("gamemode creative");
				//?} else {
				/*client().player.connection.sendCommand("gamemode creative");
				*///?}
			}
		}));
		String[][] cams = {{"front", "180"}, {"side", "90"}, {"back", "0"}, {"side2", "270"}};
		for (boolean old : new boolean[] {true, false}) {
			for (double size : new double[] {0.5, 1.0, 1.5}) {
				for (boolean sneak : new boolean[] {false, true}) {
					String tag = "penguin-" + (old ? "old" : "new") + "-" + Math.round(size * 100) + (sneak ? "-sneak" : "");
					steps.add(step(5, () -> {
						net.veloclient.velo.dev.pets.PetsModule.tourShoulder("penguin", size, old);
						sneak(sneak);
					}));
					for (int c = 0; c < (size == 1.0 && !sneak ? 4 : 3); c++) {
						String[] cam = cams[c];
						steps.add(step(c == 0 ? 14 : 2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, Float.parseFloat(cam[1]), 2.4)));
						steps.add(step(10, () -> {
							sneak(sneak);
							shot.accept("shoulder-" + tag + "-" + cam[0]);
						}));
					}
				}
			}
		}
		// every other pet that sits on the shoulder: old at the extremes, new at all three sizes
		for (String pet : !everyPet ? List.<String>of() : List.of("panda", "kitsune", "hedgehog", "tiger", "monkey", "mini", "reindeer", "owl", "toucan", "ember", "ghost", "jelly", "moon", "shark")) {
			for (boolean old : new boolean[] {true, false}) {
				for (double size : old ? new double[] {0.5, 1.5} : new double[] {0.5, 1.0, 1.5}) {
					String tag = pet + "-" + (old ? "old" : "new") + "-" + Math.round(size * 100);
					steps.add(step(4, () -> net.veloclient.velo.dev.pets.PetsModule.tourShoulder(pet, size, old)));
					steps.add(step(2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 180f, 2.6)));
					steps.add(step(12, () -> shot.accept("shoulder-" + tag + "-front")));
					if (!old && size == 1.0) {
						steps.add(step(2, () -> net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 90f, 2.6)));
						steps.add(step(10, () -> shot.accept("shoulder-" + tag + "-side")));
						steps.add(step(2, () -> sneak(true)));
						steps.add(step(10, () -> {
							sneak(true);
							shot.accept("shoulder-" + tag + "-sneak-side");
						}));
						steps.add(step(2, () -> sneak(false)));
					}
				}
			}
		}
		// walking: it hops off and follows, back on the shoulder once you stop
		steps.add(step(2, () -> {
			sneak(false);
			net.veloclient.velo.dev.pets.PetsModule.tourShoulder("penguin", 1.0, false);
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(true, 90f, 3.4);
		}));
		steps.add(step(10, () -> walk(true)));
		steps.add(step(12, () -> {
			walk(true);
			shot.accept("shoulder-penguin-new-100-walk-a");
		}));
		steps.add(step(12, () -> {
			walk(true);
			shot.accept("shoulder-penguin-new-100-walk-b");
		}));
		steps.add(step(2, () -> walk(false)));
		steps.add(step(30, () -> shot.accept("shoulder-penguin-new-100-walk-stopped")));
		steps.add(step(2, net.veloclient.velo.dev.pets.PetsModule::tourPerchAgain));
		steps.add(step(12, () -> shot.accept("shoulder-penguin-new-100-walk-perched-again")));
		steps.add(step(2, () -> {
			sneak(false);
			net.veloclient.velo.client.modules.qol.FreeLookModule.forceForTour(false, 0f);
			net.veloclient.velo.dev.pets.PetsModule.tourShoulder(null, 1.0, false);
			hud(false);
		}));
		// the Locker's Pets tab with its size slider at 50 / 100 / 150 %
		for (double size : new double[] {0.5, 1.0, 1.5}) {
			steps.add(step(4, () -> {
				net.veloclient.velo.dev.pets.PetsModule.tourLocker("penguin", size);
				if (size == 0.5) {
					client().setScreen(new net.veloclient.velo.dev.pets.PetsLockerScreen(null));
				}
			}));
			steps.add(step(30, () -> shot.accept("locker-pets-size-" + Math.round(size * 100))));
		}
		steps.add(step(2, () -> {
			net.veloclient.velo.dev.pets.PetsModule.tourLocker("", 1.0);
			client().setScreen(null);
		}));
		return steps;
	}

	/**
	 * Every Locker tab's list scrolled with the real mouse (GLFW callbacks): drag the scrollbar's thumb, click its track,
	 * the wheel - a picture and a log line ("[lockerscroll]") after each.
	 */
	private static List<Object[]> lockerScroll(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, () -> hud(true)));
		String pets = String.valueOf(net.veloclient.velo.client.gui.CapeEquipScreen.BUILT_IN_TABS);
		lockerScrollTabs(steps, shot, "", new String[][] {{"1", "cloaks"}, {"2", "wings"}, {"3", "auras"}, {"7", "headwear"}, {"8", "bodywear"}, {"5", "emotes"},
				{"6", "killfx"}, {"0", "skins"}, {"4", "name"}, {pets, "pets"}});
		// another GUI scale (the screens are laid out again at a new size): the same on a few tabs
		steps.add(step(2, () -> {
			client().setScreen(null);
			guiScale(2);
		}));
		lockerScrollTabs(steps, shot, "scale2-", new String[][] {{"2", "wings"}, {"5", "emotes"}, {"4", "name"}, {pets, "pets"}});
		steps.add(step(2, () -> {
			client().setScreen(null);
			guiScale(0);
			hud(false);
		}));
		return steps;
	}

	private static void guiScale(int scale) {
		//? if <26.1 {
		client().options.getGuiScale().setValue(scale);
		client().onResolutionChanged();
		//?} else {
		/*client().options.guiScale().set(scale);
		client().resizeGui();
		*///?}
	}

	private static void lockerScrollTabs(List<Object[]> steps, Consumer<String> shot, String prefix, String[][] tabs) {
		for (String[] tab : tabs) {
			String name = prefix + tab[1];
			steps.add(step(4, () -> client().setScreen(net.veloclient.velo.client.gui.CapeEquipScreen.open(null, Integer.parseInt(tab[0])))));
			steps.add(step(30, () -> {
				logBar(name, "open");
				shot.accept("lockerscroll-" + name + "-0-open");
			}));
			// the thumb: grab its middle, pull it down half the track in a few moves, let go
			double[][] grab = new double[1][];
			steps.add(step(2, () -> {
				double[] bar = bar();
				grab[0] = bar;
				double x = bar != null ? (bar[0] + bar[1]) / 2 : barlessX();
				double y = bar != null ? bar[4] + bar[5] / 2 : barlessY();
				MouseSim.move(x, y);
			}));
			steps.add(step(2, () -> MouseSim.button(true)));
			for (int i = 1; i <= 4; i++) {
				int k = i;
				steps.add(step(2, () -> {
					double[] bar = grab[0];
					double x = bar != null ? (bar[0] + bar[1]) / 2 : barlessX();
					double y = (bar != null ? bar[4] + bar[5] / 2 : barlessY()) + k * (bar != null ? bar[3] / 8 : 30);
					MouseSim.move(x, y);
				}));
			}
			steps.add(step(2, () -> MouseSim.button(false)));
			steps.add(step(12, () -> {
				logBar(name, "after thumb drag");
				shot.accept("lockerscroll-" + name + "-1-drag");
			}));
			// the track: a click near its top jumps there
			steps.add(step(2, () -> {
				double[] bar = bar();
				MouseSim.move(bar != null ? (bar[0] + bar[1]) / 2 : barlessX(), bar != null ? bar[2] + 4 : barlessY() - 60);
				MouseSim.button(true);
			}));
			steps.add(step(2, () -> MouseSim.button(false)));
			steps.add(step(12, () -> {
				logBar(name, "after track click near the top");
				shot.accept("lockerscroll-" + name + "-2-track");
			}));
			// the wheel over the list: three notches down
			steps.add(step(2, () -> {
				MouseSim.move(net.veloclient.velo.client.gui.CapeEquipScreen.rightX() + 60, net.veloclient.velo.client.gui.CapeEquipScreen.rightTop() + 140);
				MouseSim.wheel(-3);
			}));
			steps.add(step(14, () -> {
				logBar(name, "after 3 wheel notches down");
				shot.accept("lockerscroll-" + name + "-3-wheel");
			}));
		}
	}

	private static double[] bar() {
		return net.veloclient.velo.client.gui.widget.VeloScrollRegion.tourBar(net.veloclient.velo.client.util.ClientCompat.currentScreen());
	}

	/** Where a list's scrollbar would be when the tab draws none: the catalog panel's right edge, halfway down. */
	private static double barlessX() {
		return net.veloclient.velo.client.gui.CapeEquipScreen.rightX() + net.veloclient.velo.client.gui.CapeEquipScreen.rightW() - 2;
	}

	private static double barlessY() {
		return net.veloclient.velo.client.gui.CapeEquipScreen.rightTop() + 120;
	}

	private static void logBar(String tab, String when) {
		var screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		double[] bar = bar();
		net.veloclient.velo.VeloClient.LOGGER.info("[lockerscroll] {} {}: screen={} bar={}", tab, when,
				screen == null ? "none" : screen.getClass().getSimpleName(), bar == null ? "none" : java.util.Arrays.toString(bar));
	}

	private static void sneak(boolean on) {
		//? if <26.1 {
		client().options.sneakKey.setPressed(on);
		//?} else {
		/*client().options.keyShift.setDown(on);
		*///?}
	}

	private static void walk(boolean on) {
		//? if <26.1 {
		client().options.forwardKey.setPressed(on);
		//?} else {
		/*client().options.keyUp.setDown(on);
		*///?}
	}

	// ---- Storage Memory ----

	private static StorageScreen storageScreen;

	/** Daylight and no waypoint markers in the way of the pictures. */
	private static void tidyWorld() {
		net.veloclient.velo.module.ModuleRegistry.get("waypoints").ifPresent(m -> m.setEnabled(false));
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player != null) {
			//? if <26.1 {
			client.player.networkHandler.sendChatCommand("time set 1000");
			client.player.networkHandler.sendChatCommand("weather clear");
			//?} else {
			/*client.player.connection.sendCommand("time set 1000");
			client.player.connection.sendCommand("weather clear");
			*///?}
		}
	}

	private static List<Object[]> storage(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, DevTour::tidyWorld));
		steps.add(step(10, DevTour::seedStorage));
		steps.add(step(5, () -> {
			StorageScreen.tourSetTab(0);
			storageScreen = new StorageScreen(null);
			client().setScreen(storageScreen);
		}));
		steps.add(step(30, () -> shot.accept("dev-storage-items")));
		steps.add(step(2, () -> storageScreen.tourSearch("iron")));
		steps.add(step(15, () -> shot.accept("dev-storage-search-iron")));
		steps.add(step(2, () -> {
			storageScreen.tourSearch("piston");
			storageScreen.tourSelect("minecraft:piston");
		}));
		steps.add(step(25, () -> shot.accept("dev-storage-recipe-route")));
		steps.add(step(2, () -> storageScreen.tourSearch("mending")));
		steps.add(step(15, () -> shot.accept("dev-storage-search-mending")));
		String[] tabs = {"containers", "traders", "enchants", "stations"};
		for (int i = 0; i < tabs.length; i++) {
			int index = i + 1;
			String tab = tabs[i];
			steps.add(step(2, () -> {
				storageScreen.tourSearch("");
				storageScreen.tourTab(index);
			}));
			steps.add(step(15, () -> shot.accept("dev-storage-" + tab)));
		}
		// Follow a route: the beam over the first stop and the line under the crosshair.
		steps.add(step(2, () -> {
			StorageStore.World world = StorageStore.current();
			StorageIndex index = new StorageIndex(world, true, List.of());
			StorageIndex.Route route = index.route(List.of(List.of("minecraft:iron_ingot"), List.of("minecraft:redstone")), List.of(70, 20),
					List.of("Iron Ingot", "Redstone"));
			if (route != null) {
				StorageHighlight.route(StorageStore.currentWorldKey(), route.stops(), Set.of("minecraft:iron_ingot", "minecraft:redstone"));
			}
			client().setScreen(null);
		}));
		steps.add(step(30, () -> shot.accept("dev-storage-route-world")));
		steps.add(step(2, StorageHighlight::clear));
		return steps;
	}

	private static StorageStore.Item item(String id, int count) {
		StorageStore.Item item = new StorageStore.Item();
		item.id = id;
		item.c = count;
		return item;
	}

	private static void seedStorage() {
		StorageStore.World world = StorageStore.current();
		double[] me = net.veloclient.velo.dev.storage.StorageMc.playerPos();
		String dim = StorageStore.here();
		if (world == null || me == null) {
			return;
		}
		int px = (int) Math.floor(me[0]);
		int py = (int) Math.floor(me[1]);
		int pz = (int) Math.floor(me[2]);
		long now = System.currentTimeMillis();
		// Out of the 12-block "is it still there" scan, so the demo containers stay.
		StorageStore.Item shulker = item("minecraft:blue_shulker_box", 1);
		StorageStore.Item bundle = item("minecraft:bundle", 1);
		bundle.in = new ArrayList<>(List.of(item("minecraft:redstone", 12), item("minecraft:gold_nugget", 30)));
		shulker.in = new ArrayList<>(List.of(item("minecraft:iron_ingot", 64), item("minecraft:redstone", 32), bundle));
		container(world, dim, px + 15, py, pz + 4, "minecraft:chest", now - 120_000, null,
				item("minecraft:iron_ingot", 23), item("minecraft:cobblestone", 64), item("minecraft:cobblestone", 64), shulker, item("minecraft:oak_log", 18));
		StorageStore.Item book = item("minecraft:enchanted_book", 1);
		book.e = new ArrayList<>(List.of("minecraft:mending=1"));
		container(world, dim, px - 14, py, pz + 9, "minecraft:barrel", now - 3_600_000, "Steve",
				item("minecraft:oak_planks", 40), item("minecraft:stick", 16), book, item("minecraft:glass", 32));
		StorageStore.Item sword = item("minecraft:diamond_sword", 1);
		sword.n = "Excalibur";
		sword.e = new ArrayList<>(List.of("minecraft:sharpness=5", "minecraft:unbreaking=3"));
		container(world, dim, px + 28, py + 1, pz - 22, "minecraft:chest", now - 86_400_000, null,
				item("minecraft:diamond", 9), sword, item("minecraft:iron_ingot", 40), item("minecraft:redstone", 6));
		world.ender = new ArrayList<>(List.of(item("minecraft:iron_block", 20), book, item("minecraft:ender_pearl", 16)));
		world.enderTime = now - 600_000;

		StorageStore.Trader librarian = new StorageStore.Trader();
		librarian.uuid = "demo-librarian";
		librarian.dim = dim;
		librarian.x = px - 8;
		librarian.y = py;
		librarian.z = pz - 16;
		librarian.profession = "minecraft:librarian";
		librarian.level = 3;
		librarian.time = now - 7_200_000;
		librarian.offers.add(offer(item("minecraft:emerald", 24), item("minecraft:book", 1), book));
		librarian.offers.add(offer(item("minecraft:paper", 24), null, item("minecraft:emerald", 1)));
		librarian.offers.add(offer(item("minecraft:emerald", 1), null, item("minecraft:glass", 4)));
		world.traders.put(librarian.uuid, librarian);

		station(world, dim, px + 10, py, pz + 2, "minecraft:crafting_table", now);
		station(world, dim, px + 11, py, pz + 3, "minecraft:furnace", now);
		station(world, dim, px - 10, py, pz - 3, "minecraft:enchanting_table", now);
		station(world, dim, px - 11, py, pz - 4, "minecraft:anvil", now);
		station(world, dim, px + 10, py, pz - 10, "minecraft:ender_chest", now);
		StorageStore.markCurrentDirty();
	}

	private static void container(StorageStore.World world, String dim, int x, int y, int z, String block, long time, String by, StorageStore.Item... items) {
		StorageStore.Container c = new StorageStore.Container();
		c.dim = dim;
		c.x = x;
		c.y = y;
		c.z = z;
		c.block = block;
		c.time = time;
		c.by = by;
		c.items = new ArrayList<>(List.of(items));
		world.containers.put(StorageStore.posKey(dim, x, y, z), c);
	}

	private static StorageStore.Offer offer(StorageStore.Item a, StorageStore.Item b, StorageStore.Item r) {
		StorageStore.Offer offer = new StorageStore.Offer();
		offer.a = a;
		offer.b = b;
		offer.r = r;
		offer.max = 12;
		return offer;
	}

	private static void station(StorageStore.World world, String dim, int x, int y, int z, String block, long time) {
		StorageStore.Station s = new StorageStore.Station();
		s.dim = dim;
		s.x = x;
		s.y = y;
		s.z = z;
		s.block = block;
		s.time = time;
		world.stations.put(StorageStore.posKey(dim, x, y, z), s);
	}

	// ---- World Notes ----

	private static final List<Note> DEMO = new ArrayList<>();
	private static NoteEditScreen editScreen;

	private static List<Object[]> notes(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		steps.add(step(0, DevTour::tidyWorld));
		steps.add(step(10, DevTour::seedNotes));
		steps.add(step(40, () -> shot.accept("dev-notes-world")));
		steps.add(step(2, () -> client().setScreen(new NotesListScreen(null))));
		steps.add(step(30, () -> shot.accept("dev-notes-list")));
		steps.add(step(2, () -> {
			editScreen = new NoteEditScreen(null, DEMO.get(0), false);
			client().setScreen(editScreen);
		}));
		steps.add(step(30, () -> shot.accept("dev-notes-edit-note")));
		steps.add(step(2, () -> editScreen.tourTab(1)));
		steps.add(step(15, () -> shot.accept("dev-notes-edit-look")));
		steps.add(step(2, () -> editScreen.tourTab(2)));
		steps.add(step(15, () -> shot.accept("dev-notes-edit-share")));
		steps.add(step(2, () -> {
			editScreen = new NoteEditScreen(null, DEMO.get(2), false);
			client().setScreen(editScreen);
		}));
		steps.add(step(10, () -> editScreen.tourTab(3)));
		steps.add(step(20, () -> shot.accept("dev-notes-edit-board")));
		steps.add(step(2, () -> NotePlacer.start(DEMO.get(1), placed -> { }, () -> { })));
		steps.add(step(25, () -> shot.accept("dev-notes-move")));
		steps.add(step(2, () -> client().setScreen(null)));
		return steps;
	}

	/**
	 * The world cards from several views - straight on, turned right / left, looking down, from far back - with one
	 * fixed wall note at an angle, to check they sit still in the world (no sliding / skewing while you turn).
	 */
	private static List<Object[]> notesView(Consumer<String> shot) {
		List<Object[]> steps = new ArrayList<>();
		float[] start = new float[2];
		steps.add(step(0, DevTour::tidyWorld));
		steps.add(step(10, () -> {
			seedNotes();
			if (DEMO.size() > 3) {
				Note wall = DEMO.get(3);
				wall.face = false;
				wall.yaw = look()[0] + 40; // a sign on a wall, turned 40 degrees away from you
			}
			float[] now = look();
			start[0] = now[0];
			start[1] = now[1];
		}));
		steps.add(step(40, () -> shot.accept("dev-notesview-front")));
		steps.add(step(2, () -> hud(true)));
		steps.add(step(6, () -> shot.accept("dev-notesview-clean")));
		steps.add(step(2, () -> hud(false)));
		steps.add(step(2, () -> turn(start[0] + 25, start[1])));
		steps.add(step(8, () -> shot.accept("dev-notesview-right")));
		steps.add(step(2, () -> turn(start[0] - 35, start[1])));
		steps.add(step(8, () -> shot.accept("dev-notesview-left")));
		steps.add(step(2, () -> turn(start[0], start[1] + 30)));
		steps.add(step(8, () -> shot.accept("dev-notesview-down")));
		steps.add(step(2, () -> {
			turn(start[0], start[1]);
			back(14);
		}));
		steps.add(step(12, () -> shot.accept("dev-notesview-far")));
		steps.add(step(2, () -> turn(start[0] + 20, start[1])));
		steps.add(step(8, () -> shot.accept("dev-notesview-far-turned")));
		return steps;
	}

	private static float[] look() {
		var player = client().player;
		//? if <26.1 {
		return player == null ? new float[2] : new float[] {player.getYaw(), player.getPitch()};
		//?} else {
		/*return player == null ? new float[2] : new float[] {player.getYRot(), player.getXRot()};
		*///?}
	}

	private static void turn(float yaw, float pitch) {
		var player = client().player;
		if (player == null) {
			return;
		}
		//? if <26.1 {
		player.setYaw(yaw);
		player.setPitch(pitch);
		//?} else {
		/*player.setYRot(yaw);
		player.setXRot(pitch);
		*///?}
	}

	/** Steps the player {@code blocks} straight back (a server-side teleport, so it sticks). */
	private static void back(int blocks) {
		var player = client().player;
		if (player == null) {
			return;
		}
		float yaw = look()[0];
		//? if <26.1 {
		player.networkHandler.sendChatCommand("tp @s ^ ^ ^-" + blocks);
		//?} else {
		/*player.connection.sendCommand("tp @s ^ ^ ^-" + blocks);
		*///?}
	}

	/** Five notes in an arc in front of you, one per look. */
	private static void seedNotes() {
		DEMO.clear();
		double[] eye = NotesMc.eye();
		if (eye == null) {
			return;
		}
		double len = Math.max(0.001, Math.hypot(eye[3], eye[5]));
		double fx = eye[3] / len;
		double fz = eye[5] / len;
		double rx = -fz;
		double rz = fx;
		double[][] spots = {{-2.6, 4.2, 0.1}, {-0.8, 5.4, 0.5}, {0.9, 4.4, -0.1}, {2.7, 5.2, 0.35}, {4.0, 6.4, 0.8}};
		String[] styles = {"paper", "sticky", "glass", "sign", "neon"};
		int[] colors = {0xFFF5D76E, 0xFFF06292, 0xFF64B5F6, 0xFFE0E0E0, 0xFF4DD0E1};
		for (int i = 0; i < 5; i++) {
			Note note = NoteStore.draft();
			note.style = styles[i];
			note.color = colors[i];
			note.x = eye[0] + fx * spots[i][1] + rx * spots[i][0];
			note.y = eye[1] - 0.3 + spots[i][2];
			note.z = eye[2] + fz * spots[i][1] + rz * spots[i][0];
			DEMO.add(note);
		}
		Note todo = DEMO.get(0);
		todo.title = "Base to-do";
		todo.icon = "minecraft:iron_pickaxe";
		todo.text = "Iron farm needs 2 more golems. @Steve can you bring lava?";
		todo.checks.add(check("Wall around the farm", true, "Steve"));
		todo.checks.add(check("Villager breeder", true, "You"));
		todo.checks.add(check("Storage room sorting", false, null));
		todo.checks.add(check("Nether portal hub", false, null));

		Note ideas = DEMO.get(1);
		ideas.title = "Farm ideas";
		ideas.text = "Bamboo + kelp for fuel\nSugar cane next to the river";

		Note raid = DEMO.get(2);
		raid.title = "Raid plan";
		raid.icon = "minecraft:map";
		raid.text = "Meet at the gate, totems ready";
		raid.board.add(stroke(0xFF23211D, 3, 30, 40, 120, 40, 120, 120, 30, 120, 30, 40));
		raid.board.add(stroke(0xFFE5484D, 4, 140, 80, 200, 80, 190, 70, 200, 80, 190, 90));
		raid.board.add(stroke(0xFF3E8BFF, 6, 60, 80));
		raid.board.add(stroke(0xFF46A758, 3, 210, 30, 230, 50, 220, 70, 240, 100));

		Note shop = DEMO.get(3);
		shop.title = "Shop  ->";
		shop.text = "Diamonds 2 for 1 emerald";
		shop.face = false;
		double[] pos = net.veloclient.velo.dev.storage.StorageMc.playerPos();
		shop.yaw = pos == null ? 0 : pos[3] - 18;

		Note party = DEMO.get(4);
		party.title = "Party meetup 20:00";
		party.text = "Bring your elytra";
		party.unread = true;
		party.mine = false;
		party.local = false;
		party.share = "people";
		party.ownerName = "Alex";

		for (Note note : DEMO) {
			if (note.mine) {
				NoteStore.save(note, saved -> { }, error -> { });
			}
		}
		// The "from Alex" one only exists for the picture.
		NoteStore.tourAdd(party);
	}

	private static Note.Check check(String text, boolean done, String by) {
		Note.Check check = new Note.Check();
		check.id = Integer.toHexString(text.hashCode() & 0xFFFFFF);
		check.text = text;
		check.done = done;
		check.doneBy = by;
		return check;
	}

	private static Note.Stroke stroke(int color, int width, int... points) {
		Note.Stroke stroke = new Note.Stroke();
		stroke.c = color;
		stroke.w = width;
		stroke.p = points;
		return stroke;
	}
}

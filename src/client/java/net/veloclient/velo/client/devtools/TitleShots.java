package net.veloclient.velo.client.devtools;

//? if >=26.2 {
/*import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.client.lobby.Lobby;
import net.veloclient.velo.client.util.ClientCompat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;

// Dev-only, for the title screen's places. -Dvelo.titleShots=<folder> saves every stored place in every style
// (-Dvelo.titleShots.styles=1,2,3; -Dvelo.titleShots.bare: without the menu). With -Dvelo.titleShots.world=<save> and
// -Dvelo.titleShots.spots=name,x,z;... it first stands at each spot and stores the view in four directions.
public final class TitleShots {

	public static final boolean BARE = System.getProperty("velo.titleShots.bare") != null;
	private static Path folder;
	private static ArrayDeque<Object[]> steps;
	private static int waited;

	private TitleShots() {
	}

	public static void initIfRequested() {
		String target = System.getProperty("velo.titleShots");
		if (target == null || target.isBlank()) {
			return;
		}
		folder = Path.of(target);
		ClientTickEvents.END_CLIENT_TICK.register(TitleShots::tick);
	}

	private static void step(int ticks, Runnable run) {
		steps.add(new Object[] {ticks, run});
	}

	private static void tick(Minecraft client) {
		if (steps == null) {
			if (!(ClientCompat.currentScreen() instanceof net.minecraft.client.gui.screens.TitleScreen)) {
				return;
			}
			steps = new ArrayDeque<>();
			String world = System.getProperty("velo.titleShots.world");
			if (System.getProperty("velo.titleShots.leave") != null) {
				leaving(client);
			} else if (world != null) {
				places(client, world);
			} else {
				shots(client);
			}
			step(40, client::stop);
		}
		if (!steps.isEmpty() && !Lobby.devBusy() && ++waited >= (int) steps.peek()[0]) {
			waited = 0;
			Runnable next = (Runnable) steps.poll()[1];
			next.run();
		}
	}

	private static void places(Minecraft client, String world) {
		step(40, () -> client.createWorldOpenFlows().openWorld(world, () -> { }));
		step(300, () -> command(client, "gamemode creative @s", "time set 3000", "weather clear", "gamerule advance_time false", "gamerule spawn_mobs false"));
		for (String spot : System.getProperty("velo.titleShots.spots", "").split(";")) {
			String[] p = spot.split(",");
			step(20, () -> command(client, "tp @s " + p[1] + " 250 " + p[2], "effect give @s minecraft:slow_falling 20 0 true"));
			step(260, () -> command(client, "spreadplayers " + p[1] + " " + p[2] + " 0 3 false @s"));
			for (int turn = 0; turn < 4; turn++) {
				float yaw = turn * 90 + 20;
				String id = p[0] + turn;
				step(turn == 0 ? 200 : 10, () -> Lobby.devCapture(id, yaw));
			}
		}
		step(40, () -> { });
	}

	// A fresh world, one hard place after the other: stand there, leave the way "Save and quit" does, photograph the
	// title screen while the player arrives, keep the stored file. -Dvelo.titleShots.leave=indoors,water,stairs,forest,hills
	private static void leaving(Minecraft client) {
		boolean first = true;
		for (String spot : System.getProperty("velo.titleShots.leave").split(",")) {
			boolean create = first;
			first = false;
			step(40, () -> {
				if (create) {
					client.createWorldOpenFlows().createFreshLevel("velotest", new net.minecraft.world.level.LevelSettings("velotest",
							net.minecraft.world.level.GameType.CREATIVE, net.minecraft.world.level.LevelSettings.DifficultySettings.DEFAULT, true,
							net.minecraft.world.level.WorldDataConfiguration.DEFAULT), new net.minecraft.world.level.levelgen.WorldOptions(7L, true, false),
							net.minecraft.world.level.levelgen.presets.WorldPresets::createNormalWorldDimensions, new net.minecraft.client.gui.screens.TitleScreen());
				} else {
					client.createWorldOpenFlows().openWorld("velotest", () -> { });
				}
			});
			step(400, () -> setUp(client, spot));
			step(240, () -> {
				net.veloclient.velo.VeloClient.LOGGER.info("Leave test {}: player at {} on ground {}", spot, client.player.position(), client.player.onGround());
				save(client, spot + "-world");
			});
			if (create) {
				badges(client);
			}
			step(10, () -> {
				client.level.disconnect(net.minecraft.network.chat.Component.literal("bye"));
				client.disconnectWithSavingScreen();
				client.gui.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
			});
			// a few frames while you arrive, then the finished picture
			step(14, () -> save(client, spot + "-spawn1"));
			step(5, () -> save(client, spot + "-spawn2"));
			step(5, () -> save(client, spot + "-spawn3"));
			for (int i = 4; i <= 8; i++) {
				int n = i;
				step(3, () -> save(client, spot + "-spawn" + n));
			}
			step(80, () -> {
				save(client, spot + "-title");
				keep(spot);
			});
		}
		if (System.getProperty("velo.titleShots.join") != null) {
			step(20, () -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(ClientCompat.currentScreen(), client,
					net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(System.getProperty("velo.titleShots.join")),
					new net.minecraft.client.multiplayer.ServerData("test", System.getProperty("velo.titleShots.join"),
							net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null));
			// a server that takes the connection and never answers keeps the join screen up: your figure comes apart
			for (int i = 1; i <= 8; i++) {
				int n = i;
				step(3, () -> save(client, "leave" + n));
			}
		}
	}

	// your badges once in the world: tab list, nametag and chat, then the settings picker
	private static void badges(Minecraft client) {
		step(2, () -> {
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
			client.options.keyPlayerList.setDown(true);
			client.player.connection.sendChat("hello");
		});
		step(30, () -> save(client, "badges-world"));
		step(2, () -> {
			client.options.keyPlayerList.setDown(false);
			client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			client.gui.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().openModule(
					net.veloclient.velo.module.ModuleRegistry.get("velo-network").orElseThrow()));
		});
		step(60, () -> save(client, "badges-settings"));
		step(2, () -> client.gui.setScreen(null));
	}

	private static void keep(String spot) {
		try (var files = Files.list(net.veloclient.velo.config.VeloPaths.config().resolve("lobby"))) {
			for (Path file : files.filter(f -> f.toString().endsWith(".scene")).toList()) {
				Files.createDirectories(folder);
				Files.copy(file, folder.resolve(spot + ".scene"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (java.io.IOException e) {
			net.veloclient.velo.VeloClient.LOGGER.error("Leave test {}: no scene", spot, e);
		}
	}

	private static void setUp(Minecraft client, String spot) {
		switch (spot) {
			case "indoors" -> command(client, "gamerule advance_time false", "time set 3000", "weather clear", "tp @s 1000 120 1000");
			case "water" -> command(client, "tp @s 2000 120 2000");
			case "stairs" -> command(client, "tp @s 3000 120 3000");
			default -> { }
		}
		var server = client.getSingleplayerServer();
		String me = client.player.getGameProfile().name();
		server.execute(() -> server.getPlayerList().getPlayerByName(me).getAbilities().flying = false);
		step0(120, () -> {
			switch (spot) {
				case "indoors" -> command(client, "fill 996 100 996 1006 105 1006 minecraft:oak_planks hollow", "setblock 999 101 999 minecraft:lantern",
						"setblock 1003 101 1004 minecraft:crafting_table", "tp @s 1003.5 101 1002.5 0 0");
				case "water" -> command(client, "fill 1988 98 1988 2012 101 2012 minecraft:stone", "fill 1990 99 1990 2010 101 2010 minecraft:water",
						"tp @s 2000.5 100 2000.5 0 0");
				case "stairs" -> {
					java.util.List<String> build = new java.util.ArrayList<>();
					for (int i = 0; i < 16; i++) {
						build.add("fill 2992 " + (100 + i) + " " + (2992 + i) + " 3008 " + (100 + i) + " " + (2992 + i) + " minecraft:stone_brick_stairs[facing=south]");
					}
					build.add("tp @s 3000.5 110 3000.7 40 0");
					command(client, build.toArray(String[]::new));
				}
				default -> {
					var biome = spot.equals("forest") ? net.minecraft.world.level.biome.Biomes.DARK_FOREST : net.minecraft.world.level.biome.Biomes.WINDSWEPT_HILLS;
					server.execute(() -> {
						var level = server.overworld();
						var found = level.findClosestBiome3d(h -> h.is(biome), new net.minecraft.core.BlockPos(0, 80, 0), 6400, 32, 64);
						var at = found.getFirst();
						level.getChunk(at.getX() >> 4, at.getZ() >> 4);
						int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "tp " + me + " " + (at.getX() + 0.5) + " " + y + " " + (at.getZ() + 0.5) + " 0 0");
					});
				}
			}
		});
	}

	// ahead of everything still to do
	private static void step0(int ticks, Runnable run) {
		steps.addFirst(new Object[] {ticks, run});
	}

	private static void shots(Minecraft client) {
		step(260, () -> shot(client, "title-first"));
		String styles = System.getProperty("velo.titleShots.styles", "1,2,3");
		for (Lobby.Scene scene : Lobby.scenes()) {
			step(2, () -> Lobby.select(scene.id()));
			for (String style : styles.split(",")) {
				step(2, () -> Lobby.devStyle(Integer.parseInt(style)));
				step(70, () -> shot(client, scene.id() + "-" + style));
				// -Dvelo.titleShots.hand: time for a pointer from outside to pull instead
				boolean hand = System.getProperty("velo.titleShots.hand") != null;
				step(2, () -> net.veloclient.velo.client.gui.title.GlassTitle.turn(hand ? 0 : 280, 0));
				step(hand ? 120 : 30, () -> shot(client, scene.id() + "-" + style + "-turned"));
			}
		}
	}

	private static void command(Minecraft client, String... commands) {
		var server = client.getSingleplayerServer();
		if (server == null || client.player == null) {
			return;
		}
		String me = client.player.getGameProfile().name();
		server.execute(() -> {
			for (String c : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c.replace("@s", me));
			}
		});
	}

	private static String pending;

	// right after the place is drawn: a bare picture has no buttons on it
	public static void painted() {
		if (pending != null) {
			String name = pending;
			pending = null;
			save(Minecraft.getInstance(), name);
		}
	}

	private static void shot(Minecraft client, String name) {
		if (BARE) {
			pending = name;
		} else {
			save(client, name);
		}
	}

	private static void save(Minecraft client, String name) {
		net.veloclient.velo.VeloClient.LOGGER.info("Title shot {}: {}", name, Lobby.devState());
		try {
			Files.createDirectories(folder);
			net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(folder.resolve(name + ".png"));
				} catch (java.io.IOException e) {
					net.veloclient.velo.VeloClient.LOGGER.error("Title shot {} not saved", name, e);
				}
			});
		} catch (java.io.IOException e) {
			net.veloclient.velo.VeloClient.LOGGER.error("Title shot {} not saved", name, e);
		}
	}
}
*///?}
//? if <26.2 {
public final class TitleShots {
	private TitleShots() {
	}

	public static void painted() {
	}
}
//?}

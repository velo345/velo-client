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
			if (world != null) {
				places(client, world);
			} else {
				shots(client);
			}
			step(20, client::stop);
		}
		if (!steps.isEmpty() && !Lobby.devBusy() && ++waited >= (int) steps.peek()[0]) {
			waited = 0;
			((Runnable) steps.poll()[1]).run();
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

	private static void shots(Minecraft client) {
		step(260, () -> shot(client, "title-first"));
		String styles = System.getProperty("velo.titleShots.styles", "1,2,3");
		for (Lobby.Scene scene : Lobby.scenes()) {
			step(2, () -> Lobby.select(scene.id()));
			for (String style : styles.split(",")) {
				step(2, () -> Lobby.devStyle(Integer.parseInt(style)));
				step(70, () -> shot(client, scene.id() + "-" + style));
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

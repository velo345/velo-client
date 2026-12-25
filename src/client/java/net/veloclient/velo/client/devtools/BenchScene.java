package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.benchScene=<command file>}): the same busy scene on every version. Runs the file's commands at
 * the player at tick 60, turns the camera 30 degrees a second, then records frame times from {@code velo.benchRecordAt}
 * for {@code velo.benchRecordTicks} ticks and quits.
 */
public final class BenchScene {
	private static int ticks;

	private BenchScene() {
	}

	public static void register() {
		String file = System.getProperty("velo.benchScene");
		if (file == null) {
			return;
		}
		int at = Integer.getInteger("velo.benchRecordAt", 600);
		int length = Integer.getInteger("velo.benchRecordTicks", 480);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			var player = client.player;
			//? if >=26.1 {
			/*var server = client.getSingleplayerServer();
			*///?} else {
			var server = client.getServer();
			//?}
			if (player == null || server == null) {
				return;
			}
			ticks++;
			//? if >=26.1 {
			/*player.setYRot(ticks * 1.5f);
			player.setXRot(5);
			*///?} else {
			player.setYaw(ticks * 1.5f);
			player.setPitch(5);
			//?}
			if (ticks == 60) {
				try {
					for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(file))) {
						if (!line.isBlank()) {
							String command = "execute as @p at @s run " + line;
							server.execute(() -> run(server, command));
						}
					}
				} catch (java.io.IOException e) {
					net.veloclient.velo.VeloClient.LOGGER.warn("bench scene file failed", e);
				}
			}
			if (ticks > 80 && ticks % 2 == 0) {
				server.execute(() -> run(server, "execute at @p run particle minecraft:end_rod ~ ~3 ~8 1 1 1 0.02 12 force"));
			}
			// -Dvelo.benchShot=<png>: one picture of the scene with the HUD, just before the recording
			String shot = System.getProperty("velo.benchShot");
			if (shot != null && ticks == at - 20) {
				screenshot(client, java.nio.file.Path.of(shot));
			}
			if (ticks == at) {
				MoveBench.recordOnly();
				server.execute(() -> {
					int count = 0;
					//? if >=26.1 {
					/*for (var e : server.overworld().getAllEntities()) {
					*///?} else {
					for (var e : server.getOverworld().iterateEntities()) {
					//?}
						count++;
					}
					net.veloclient.velo.VeloClient.LOGGER.info("Velo bench scene: {} entities", count);
				});
			}
			if (ticks == at + length) {
				MoveBench.finish();
				//? if >=26.1 {
				/*client.stop();
				*///?} else {
				client.scheduleStop();
				//?}
			}
		});
	}

	//? if >=26.2 {
	/*private static void screenshot(net.minecraft.client.Minecraft client, java.nio.file.Path file) {
		net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				image.writeToFile(file);
			} catch (java.io.IOException e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("bench screenshot failed", e);
			}
		});
	}
	*///?} else if >=26.1 {
	/*private static void screenshot(net.minecraft.client.Minecraft client, java.nio.file.Path file) {
		net.minecraft.client.Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				image.writeToFile(file);
			} catch (java.io.IOException e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("bench screenshot failed", e);
			}
		});
	}
	*///?} else if >=1.21.5 {
	private static void screenshot(net.minecraft.client.MinecraftClient client, java.nio.file.Path file) {
		net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer(), image -> {
			try (image) {
				image.writeTo(file);
			} catch (java.io.IOException e) {
				net.veloclient.velo.VeloClient.LOGGER.warn("bench screenshot failed", e);
			}
		});
	}
	//?} else {
	/*private static void screenshot(net.minecraft.client.MinecraftClient client, java.nio.file.Path file) {
		try (var image = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
			image.writeTo(file);
		} catch (java.io.IOException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("bench screenshot failed", e);
		}
	}
	*///?}

	private static void run(net.minecraft.server.MinecraftServer server, String command) {
		//? if >=26.1 {
		/*server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
		*///?} else if >=1.21.9 {
		server.getCommandManager().parseAndExecute(server.getCommandSource().withSilent(), command);
		//?} else {
		/*server.getCommandManager().executeWithPrefix(server.getCommandSource().withSilent(), command);
		*///?}
	}
}

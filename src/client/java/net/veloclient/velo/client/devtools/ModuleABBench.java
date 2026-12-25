package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.performance.NoTextureModule;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Dev-only in-run A/B for modules whose effect is baked into chunk meshes or atlases (No Texture, No Light - a per-second
 * flag flip can't measure those): {@code -Dvelo.mab=off,no-texture,no-light,no-texture+no-light} takes the configs in
 * turns ({@code -Dvelo.mabRounds}, default 3; the order turned by one each round, after an uncounted "warmup" phase), each one:
 * <ol>
 * <li>switches the listed modules on and every other listed module off, waits for a resource reload it causes;</li>
 * <li>rebuilds all chunks and logs how long that took ({@code MABREBUILD <config> <ms>});</li>
 * <li>holds still for {@code -Dvelo.mabSecs} (default 10) seconds, logged as {@code MABPHASE <config> <from ms> <to ms>}
 * (epoch ms, for the frame probe's times); with {@code -Dvelo.mabShots=dir} the first round saves one screenshot each.</li>
 * </ol>
 * {@code -Dvelo.mabTime=18000} sets the time of day first (singleplayer). Logs {@code PHASE end} when done.
 */
public final class ModuleABBench {

	private static final String PLAN = System.getProperty("velo.mab");
	private static final int SECS = Integer.getInteger("velo.mabSecs", 10);
	private static final int ROUNDS = Integer.getInteger("velo.mabRounds", 3);
	private static final int START = Integer.getInteger("velo.mabStart", 200);
	private static final String SHOTS = System.getProperty("velo.mabShots");

	private static int ticks;
	private static int step;
	private static int stage;
	private static int wait;
	private static long since;
	private static long phaseFrom;
	private static List<String> configs;
	private static Set<String> ids;

	private ModuleABBench() {
	}

	public static void register() {
		if (PLAN == null || PLAN.isBlank()) {
			return;
		}
		configs = new ArrayList<>();
		ids = new LinkedHashSet<>();
		String[] plan = PLAN.split(",");
		// a first "warmup" phase (everything off, not counted: the first seconds after joining run slower) and the order
		// turned by one config each round, so no config always follows the same one
		configs.add("warmup");
		for (int r = 0; r < ROUNDS; r++) {
			for (int i = 0; i < plan.length; i++) {
				String c = plan[(i + r) % plan.length].trim();
				configs.add(c);
				if (!c.equals("off")) {
					ids.addAll(List.of(c.split("\\+")));
				}
			}
		}
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!inWorld(client)) {
				return;
			}
			ticks++;
			// the time of day is held (set again every 5 s: the daylight cycle rule has another name on some versions)
			if (ticks >= START - 20 && ticks % 100 == 0 && System.getProperty("velo.mabTime") != null) {
				command(client, "time set " + System.getProperty("velo.mabTime"));
			}
			if (ticks < START || step > configs.size()) {
				return;
			}
			if (wait > 0) {
				wait--;
				return;
			}
			if (step == configs.size()) {
				log("PHASE end");
				step++;
				return;
			}
			String config = configs.get(step);
			switch (stage) {
				case 0 -> {
					Set<String> on = Set.of(config.split("\\+"));
					for (String id : ids) {
						ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(on.contains(id)));
					}
					stage = 1;
					wait = 15;
				}
				case 1 -> {
					// a reload No Texture started (or still has to start) - wait for it
					if (NoTextureModule.reloading() || !NoTextureModule.settled()) {
						return;
					}
					PerformanceBoostModule.reloadRendering();
					since = System.nanoTime();
					stage = 2;
					wait = 3;
				}
				case 2 -> {
					if (!terrainDone(client) && System.nanoTime() - since < 60_000_000_000L) {
						return;
					}
					log("MABREBUILD " + config + " " + (System.nanoTime() - since) / 1_000_000);
					stage = 3;
					wait = 40;
				}
				case 3 -> {
					phaseFrom = System.currentTimeMillis();
					stage = 4;
					wait = SECS * 10;
				}
				case 4 -> {
					if (SHOTS != null && step >= 1 && step <= plan().length) {
						shot(client, SHOTS + "/" + config + ".png");
					}
					stage = 5;
					wait = SECS * 10;
				}
				default -> {
					log("MABPHASE " + config + " " + phaseFrom + " " + System.currentTimeMillis());
					stage = 0;
					step++;
				}
			}
		});
	}

	private static String[] plan() {
		return PLAN.split(",");
	}

	private static void log(String line) {
		VeloClient.LOGGER.info(line);
	}

	//? if <26.1 {
	private static boolean inWorld(net.minecraft.client.MinecraftClient client) {
		return client.player != null && client.world != null;
	}

	private static boolean terrainDone(net.minecraft.client.MinecraftClient client) {
		return client.worldRenderer == null || client.worldRenderer.isTerrainRenderComplete();
	}

	private static void command(net.minecraft.client.MinecraftClient client, String command) {
		var server = client.getServer();
		if (server == null) {
			return;
		}
		server.execute(() -> {
			//? if >=1.21.10 {
			server.getCommandManager().parseAndExecute(server.getCommandSource(), command);
			//?} else {
			/*server.getCommandManager().executeWithPrefix(server.getCommandSource(), command);
			*///?}
		});
	}

	private static void shot(net.minecraft.client.MinecraftClient client, String file) {
		//? if >=1.21.10 {
		net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer(), image -> {
			try (image) {
				java.nio.file.Files.createDirectories(java.nio.file.Path.of(file).getParent());
				image.writeTo(java.nio.file.Path.of(file));
				log("MABSHOT " + file);
			} catch (Exception e) {
				VeloClient.LOGGER.warn("module A/B screenshot failed", e);
			}
		});
		//?} else {
		/*log("MABSHOT skipped (1.21.10+ only)");
		*///?}
	}
	//?} else if <26.2 {
	/*private static boolean inWorld(net.minecraft.client.Minecraft client) {
		return client.player != null && client.level != null;
	}

	private static boolean terrainDone(net.minecraft.client.Minecraft client) {
		return client.levelRenderer == null || client.levelRenderer.hasRenderedAllSections();
	}

	private static void command(net.minecraft.client.Minecraft client, String command) {
		var server = client.getSingleplayerServer();
		if (server == null) {
			return;
		}
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
	}

	private static void shot(net.minecraft.client.Minecraft client, String file) {
		net.minecraft.client.Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				java.nio.file.Files.createDirectories(java.nio.file.Path.of(file).getParent());
				image.writeToFile(java.nio.file.Path.of(file));
				log("MABSHOT " + file);
			} catch (Exception e) {
				VeloClient.LOGGER.warn("module A/B screenshot failed", e);
			}
		});
	}
	*///?} else {
	/*private static boolean inWorld(net.minecraft.client.Minecraft client) {
		return client.player != null && client.level != null;
	}

	private static boolean terrainDone(net.minecraft.client.Minecraft client) {
		return client.levelRenderer == null || client.levelRenderer.hasRenderedAllSections();
	}

	private static void command(net.minecraft.client.Minecraft client, String command) {
		var server = client.getSingleplayerServer();
		if (server == null) {
			return;
		}
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
	}

	private static void shot(net.minecraft.client.Minecraft client, String file) {
		net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				java.nio.file.Files.createDirectories(java.nio.file.Path.of(file).getParent());
				image.writeToFile(java.nio.file.Path.of(file));
				log("MABSHOT " + file);
			} catch (Exception e) {
				VeloClient.LOGGER.warn("module A/B screenshot failed", e);
			}
		});
	}
	*///?}
}

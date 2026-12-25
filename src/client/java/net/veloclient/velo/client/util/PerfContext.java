package net.veloclient.velo.client.util;

import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.module.ModuleRegistry;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The settings and the scene behind a performance report ({@link PerfTelemetry}), read on the game thread. Numbers and
 * option values only: nothing that names a server, a world, a player or a file.
 */
final class PerfContext {

	private PerfContext() {
	}

	static boolean playing(MinecraftClient client) {
		//? if <26.1 {
		return client.world != null && client.player != null && ClientCompat.currentScreen() == null && client.isWindowFocused();
		//?} else {
		/*return client.level != null && client.player != null && ClientCompat.currentScreen() == null && client.isWindowActive();
		*///?}
	}

	/** The world object, only to notice that another one was entered. */
	static Object world(MinecraftClient client) {
		//? if <26.1 {
		return client.world;
		//?} else {
		/*return client.level;
		*///?}
	}

	static int currentFps(MinecraftClient client) {
		//? if <26.1 {
		return client.getCurrentFps();
		//?} else {
		/*return client.getFps();
		*///?}
	}

	/** The player's own frame limit; 260 means none. */
	static int maxFps(MinecraftClient client) {
		//? if <26.1 {
		return client.options.getMaxFps().getValue();
		//?} else {
		/*return client.options.framerateLimit().get();
		*///?}
	}

	static boolean vsync(MinecraftClient client) {
		//? if <26.1 {
		return client.options.getEnableVsync().getValue();
		//?} else {
		/*return client.options.enableVsync().get();
		*///?}
	}

	/** Vanilla's GPU load figure; 0 where it isn't measured. */
	static double gpuLoad(MinecraftClient client) {
		return client.getGpuUtilizationPercentage();
	}

	/** The scene right now: entities, block entities, particles, chunks. */
	static int[] counts(MinecraftClient client) {
		int particles = -1;
		try {
			// one number, or "type count" pairs on newer versions
			var number = java.util.regex.Pattern.compile("(?<![A-Za-z_0-9])[0-9]+")
					.matcher(String.valueOf(client.particleManager.getDebugString()));
			particles = 0;
			while (number.find()) {
				particles += Integer.parseInt(number.group());
			}
		} catch (Throwable ignored) {
			// unknown
		}
		int blockEntities = -1;
		try {
			int radius = Math.min(32, WorldInfo.renderDistance());
			int cx = client.player.getBlockX() >> 4;
			int cz = client.player.getBlockZ() >> 4;
			int total = 0;
			for (int x = cx - radius; x <= cx + radius; x++) {
				for (int z = cz - radius; z <= cz + radius; z++) {
					//? if <26.1 {
					var chunk = client.world.getChunkManager().getWorldChunk(x, z);
					//?} else {
					/*var chunk = client.level.getChunkSource().getChunkNow(x, z);
					*///?}
					if (chunk != null) {
						total += chunk.getBlockEntities().size();
					}
				}
			}
			blockEntities = total;
		} catch (Throwable ignored) {
			// unknown
		}
		return new int[] {WorldInfo.entityCount(), blockEntities, particles, WorldInfo.loadedChunks()};
	}

	static JsonObject settings(MinecraftClient client) {
		JsonObject s = new JsonObject();
		// options.txt: the same keys on every version (what Velo or the player changes in between is read live below)
		try {
			Map<String, String> file = new HashMap<>();
			for (String line : Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("options.txt"), StandardCharsets.UTF_8)) {
				int colon = line.indexOf(':');
				if (colon > 0) {
					file.put(line.substring(0, colon), line.substring(colon + 1).replace("\"", ""));
				}
			}
			for (String key : new String[] {"guiScale", "fullscreen", "graphicsPreset", "graphicsMode", "textureFiltering",
					"mipmapLevels", "biomeBlendRadius", "simulationDistance"}) {
				String value = file.get(key);
				if (value != null && value.length() <= 24) {
					s.addProperty(key, value);
				}
			}
		} catch (Exception ignored) {
			// no options file yet
		}
		try {
			//? if <26.1 {
			s.addProperty("width", client.getWindow().getFramebufferWidth());
			s.addProperty("height", client.getWindow().getFramebufferHeight());
			s.addProperty("clouds", client.options.getCloudRenderMode().getValue().toString().toLowerCase(Locale.ROOT));
			s.addProperty("particles", client.options.getParticles().getValue().toString().toLowerCase(Locale.ROOT));
			s.addProperty("entityShadows", client.options.getEntityShadows().getValue());
			s.addProperty("entityDistance", client.options.getEntityDistanceScaling().getValue());
			s.addProperty("singleplayer", client.isInSingleplayer());
			//?} else {
			/*s.addProperty("width", client.getWindow().getWidth());
			s.addProperty("height", client.getWindow().getHeight());
			s.addProperty("clouds", client.options.cloudStatus().get().toString().toLowerCase(Locale.ROOT));
			s.addProperty("particles", client.options.particles().get().toString().toLowerCase(Locale.ROOT));
			s.addProperty("entityShadows", client.options.entityShadows().get());
			s.addProperty("entityDistance", client.options.entityDistanceScaling().get());
			s.addProperty("singleplayer", client.hasSingleplayerServer());
			*///?}
		} catch (Throwable ignored) {
			// partly unknown
		}
		try {
			s.addProperty("maxFps", maxFps(client));
			s.addProperty("vsync", vsync(client));
			s.addProperty("serverSimulationDistance", WorldInfo.simulationDistance());
		} catch (Throwable ignored) {
			// unknown
		}
		try {
			ModuleRegistry.get("performance-boost").ifPresent(m -> {
				if (m instanceof net.veloclient.velo.client.modules.performance.PerformanceBoostModule boost) {
					s.addProperty("veloPreset", boost.telemetryPreset());
				}
			});
			boolean veloShaders = ModuleRegistry.get("velo-shaders").map(net.veloclient.velo.module.Module::isEnabled).orElse(false);
			s.addProperty("veloShaders", veloShaders);
			s.addProperty("shaderPack", irisShaderPack());
		} catch (Throwable ignored) {
			// unknown
		}
		return s;
	}

	private static boolean irisShaderPack() {
		if (!FabricLoader.getInstance().isModLoaded("iris")) {
			return false;
		}
		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object iris = api.getMethod("getInstance").invoke(null);
			return (Boolean) api.getMethod("isShaderPackInUse").invoke(iris);
		} catch (Exception e) {
			return false;
		}
	}
}

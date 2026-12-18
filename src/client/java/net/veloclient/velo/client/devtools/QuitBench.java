package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.quitBench=<ticks>}, singleplayer, 26.2+): after that many ticks in the world presses "Save and
 * Quit" the way the pause menu does and logs how long it takes until the title screen shows, with a stack sampler on the
 * client thread (inclusive frame counts) to see where the time goes. Then closes the game.
 */
public final class QuitBench {

	private QuitBench() {
	}

	public static void register() {
		String ticksProp = System.getProperty("velo.quitBench");
		if (ticksProp == null) {
			return;
		}
		//? if >=26.2 {
		/*int after = Integer.parseInt(ticksProp);
		int[] ticks = {0};
		long[] start = {0};
		boolean[] done = {false};
		Thread[] client = {null};
		java.util.Map<String, int[]> frames = new java.util.concurrent.ConcurrentHashMap<>();
		int[] samples = {0};
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
			if (start[0] != 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench: DISCONNECT event at +{} ms", (System.nanoTime() - start[0]) / 1_000_000);
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (done[0]) {
				return;
			}
			if (start[0] == 0) {
				if (mc.level == null || mc.player == null || ++ticks[0] < after) {
					return;
				}
				client[0] = Thread.currentThread();
				start[0] = System.nanoTime();
				Thread sampler = new Thread(() -> {
					while (!done[0]) {
						StackTraceElement[] trace = client[0].getStackTrace();
						samples[0]++;
						java.util.Set<String> seen = new java.util.HashSet<>();
						for (StackTraceElement e : trace) {
							String key = e.getClassName() + "." + e.getMethodName();
							if (seen.add(key)) {
								frames.computeIfAbsent(key, k -> new int[1])[0]++;
							}
						}
						try {
							Thread.sleep(5);
						} catch (InterruptedException ignored) {
							return;
						}
					}
				}, "velo-quit-sampler");
				sampler.setDaemon(true);
				sampler.start();
				net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench: Save and Quit pressed");
				mc.disconnectFromWorld(net.minecraft.client.multiplayer.ClientLevel.DEFAULT_QUIT_MESSAGE);
				net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench: disconnectFromWorld returned after {} ms (screen {})",
						(System.nanoTime() - start[0]) / 1_000_000, mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName());
				// a server quit lands on the server list, not the title screen: report the samples right here
				done[0] = true;
				frames.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(60)
						.forEach(e -> net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench frame {} x{} of {}", e.getKey(), e.getValue()[0], samples[0]));
				mc.stop();
				return;
			}
			if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen && mc.level == null) {
				done[0] = true;
				long ms = (System.nanoTime() - start[0]) / 1_000_000;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench: TITLE SCREEN after {} ms, {} samples", ms, samples[0]);
				frames.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(45)
						.forEach(e -> net.veloclient.velo.VeloClient.LOGGER.info("Velo quit bench frame {} x{}", e.getKey(), e.getValue()[0]));
				mc.stop();
			}
		});
		*///?}
	}
}

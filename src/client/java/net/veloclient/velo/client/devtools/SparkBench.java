package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dev-only ({@code -Dvelo.sparkBench=idle:20,fly:30,menu:10,inv:10}): a scripted scene driver for profiler runs. After the
 * world is up for {@code -Dvelo.sparkWarm} seconds (default 30, JIT settling) it plays the steps in order, one after the
 * other, and logs {@code SCENE <name> <start epoch ms> <end epoch ms>} for each so a frame probe's per-frame times can be
 * split per scene. Steps: {@code idle} (stand), {@code fly} (straight line over fresh terrain, {@code -Dvelo.sparkSpeed}
 * blocks per second), {@code circle} (loaded area), {@code menu} / {@code menufull} (the R-Shift menu), {@code inv}
 * (inventory), {@code soak} (a repeating mix of all of them).
 *
 * <p>{@code -Dvelo.sparkMode=cpu|alloc|none}: with cpu / alloc every step is profiled by the spark client command
 * ({@code /sparkc profiler start --thread *}, stopped with {@code --save-to-file}; the file is renamed
 * {@code spark-<n>-<scene>.sparkprofile} in the game's config/spark). {@code none} only marks the scenes. Every 10 s one
 * {@code SOAK} line gives heap, off-heap and process memory plus GC counts. Logs {@code PHASE end} when done.
 */
public final class SparkBench {

	private static final String PLAN = System.getProperty("velo.sparkBench");
	private static final String MODE = System.getProperty("velo.sparkMode", "none");
	private static final int WARM_TICKS = Integer.getInteger("velo.sparkWarm", 30) * 20;
	private static final double SPEED = Double.parseDouble(System.getProperty("velo.sparkSpeed", "40"));
	private static final String INTERVAL = System.getProperty("velo.sparkInterval", "4");

	private static final List<String> NAMES = new ArrayList<>();
	private static final List<Integer> TICKS = new ArrayList<>();
	private static int worldTicks;
	private static int step = -1;
	private static int inStep;
	private static long stepStart;
	private static int soakCycle;
	private static double x0, y0, z0;
	private static double dirX, dirZ;
	private static boolean ending;
	private static int endTicks;
	private static long lastSoak;

	private SparkBench() {
	}

	public static void register() {
		if (PLAN == null || PLAN.isBlank()) {
			return;
		}
		for (String part : PLAN.split(",")) {
			String[] kv = part.trim().split(":");
			NAMES.add(kv[0]);
			TICKS.add(kv.length > 1 ? Integer.parseInt(kv[1]) * 20 : 400);
		}
		ClientTickEvents.END_CLIENT_TICK.register(SparkBench::tick);
	}

	private static void log(String message) {
		net.veloclient.velo.VeloClient.LOGGER.info("[sparkbench] {}", message);
	}

	private static void soakLine() {
		long now = System.currentTimeMillis();
		if (now - lastSoak < 10_000) {
			return;
		}
		lastSoak = now;
		Runtime rt = Runtime.getRuntime();
		long gcCount = 0, gcMs = 0;
		for (var gc : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
			gcCount += Math.max(0, gc.getCollectionCount());
			gcMs += Math.max(0, gc.getCollectionTime());
		}
		long direct = 0;
		for (var pool : java.lang.management.ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class)) {
			direct += pool.getMemoryUsed();
		}
		long rss = 0;
		try {
			for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
				if (line.startsWith("VmRSS:")) {
					rss = Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
				}
			}
		} catch (Exception ignored) {
			// not Linux
		}
		var nonHeap = java.lang.management.ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
		log(String.format(Locale.ROOT, "SOAK t=%d scene=%s heapUsedMB=%d heapCommittedMB=%d nonHeapMB=%d bufferPoolsMB=%d rssMB=%d gcCount=%d gcMs=%d",
				now, step >= 0 && step < NAMES.size() ? NAMES.get(step) : "-", (rt.totalMemory() - rt.freeMemory()) >> 20, rt.totalMemory() >> 20,
				nonHeap.getUsed() >> 20, direct >> 20, rss, gcCount, gcMs));
	}

	/** Renames the newest unnamed profile spark wrote (after a stop with --save-to-file). */
	private static void collect(String scene, int n) {
		try {
			Path dir = Path.of("config", "spark");
			if (!Files.isDirectory(dir)) {
				return;
			}
			try (var files = Files.list(dir)) {
				Path newest = files.filter(p -> p.getFileName().toString().endsWith(".sparkprofile") && !p.getFileName().toString().startsWith("spark-"))
						.max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
				if (newest != null) {
					Files.move(newest, dir.resolve("spark-" + n + "-" + scene + ".sparkprofile"));
				}
			}
		} catch (Exception e) {
			log("collect failed " + e);
		}
	}

	private static void tick(Object client) {
		Object player = playerOf(client);
		if (player == null) {
			return;
		}
		worldTicks++;
		if (worldTicks == 20 && Boolean.getBoolean("velo.renderCheck")) {
			RenderSelfCheck.run();
		}
		soakLine();
		if (ending) {
			if (++endTicks == 100) {
				collect(NAMES.get(NAMES.size() - 1), NAMES.size() - 1);
				log("PHASE end");
			}
			return;
		}
		if (worldTicks < WARM_TICKS) {
			return;
		}
		if (gap > 0) {
			if (--gap == 0 && pendingName != null) {
				collect(pendingName, pendingIndex);
				pendingName = null;
			}
			return;
		}
		if (step >= 0 && !ended && inStep >= TICKS.get(step)) {
			ended = true;
			if (endStep(player)) {
				gap = 80; // spark needs a moment to stop and save before the next profile starts
				return;
			}
		}
		if (step < 0 || ended) {
			ended = false;
			step++;
			if (step >= NAMES.size()) {
				ending = true;
				return;
			}
			beginStep(player);
		}
		inStep++;
		run(client, player, NAMES.get(step));
	}

	//? if >=1.21.9 && <26.1 {
	private static Object playerOf(Object client) {
		var c = (net.minecraft.client.MinecraftClient) client;
		return c.world == null ? null : c.player;
	}

	private static void cmd(Object player, String command) {
		((net.minecraft.client.network.ClientPlayerEntity) player).networkHandler.sendChatCommand(command);
	}

	private static double[] pos(Object player) {
		var p = (net.minecraft.client.network.ClientPlayerEntity) player;
		return new double[] {p.getX(), p.getY(), p.getZ()};
	}

	private static void setScreen(Object client, Object player, String kind) {
		var c = (net.minecraft.client.MinecraftClient) client;
		var p = (net.minecraft.client.network.ClientPlayerEntity) player;
		switch (kind) {
			case "menu" -> c.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen());
			case "menufull" -> c.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			case "inv" -> c.setScreen(new net.minecraft.client.gui.screen.ingame.InventoryScreen(p));
			default -> c.setScreen(null);
		}
	}

	private static void moveTo(Object player, double x, double y, double z, float yaw) {
		var p = (net.minecraft.client.network.ClientPlayerEntity) player;
		p.getAbilities().flying = true;
		p.setVelocity(net.minecraft.util.math.Vec3d.ZERO);
		p.setPosition(x, y, z);
		p.setYaw(yaw);
		p.setHeadYaw(yaw);
		p.setPitch(12f);
	}
	//?} else if >=26.1 {
	/*private static Object playerOf(Object client) {
		var c = (net.minecraft.client.Minecraft) client;
		return c.level == null ? null : c.player;
	}

	private static void cmd(Object player, String command) {
		((net.minecraft.client.player.LocalPlayer) player).connection.sendCommand(command);
	}

	private static double[] pos(Object player) {
		var p = (net.minecraft.client.player.LocalPlayer) player;
		return new double[] {p.getX(), p.getY(), p.getZ()};
	}

	private static void setScreen(Object client, Object player, String kind) {
		var c = (net.minecraft.client.Minecraft) client;
		var p = (net.minecraft.client.player.LocalPlayer) player;
		switch (kind) {
			case "menu" -> c.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen());
			case "menufull" -> c.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen().full());
			case "inv" -> c.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(p));
			default -> c.setScreen(null);
		}
	}

	private static void moveTo(Object player, double x, double y, double z, float yaw) {
		var p = (net.minecraft.client.player.LocalPlayer) player;
		p.getAbilities().flying = true;
		p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
		p.setPos(x, y, z);
		p.setYRot(yaw);
		p.setYHeadRot(yaw);
		p.setXRot(12f);
	}
	*///?} else {
	/*private static Object playerOf(Object client) {
		return null;
	}

	private static void cmd(Object player, String command) {
	}

	private static double[] pos(Object player) {
		return new double[3];
	}

	private static void setScreen(Object client, Object player, String kind) {
	}

	private static void moveTo(Object player, double x, double y, double z, float yaw) {
	}
	*///?}

	private static void beginStep(Object player) {
		inStep = 0;
		stepStart = System.currentTimeMillis();
		double[] at = pos(player);
		x0 = at[0];
		y0 = at[1];
		z0 = at[2];
		String name = NAMES.get(step);
		if ("fly".equals(name)) {
			// the heading changes with every fly step so a second one does not retrace fresh ground
			double a = Math.toRadians(35 + 70 * (step % 5));
			dirX = Math.cos(a);
			dirZ = Math.sin(a);
			y0 += 20;
		}
		if (!"none".equals(MODE) && !"soak".equals(name)) {
			cmd(player, "sparkc profiler start " + ("alloc".equals(MODE) ? "--alloc --thread *" : "--thread * --interval " + INTERVAL));
		}
		log("SCENE-START " + name + " " + stepStart + String.format(java.util.Locale.ROOT, " at %.1f %.1f %.1f", at[0], at[1], at[2]));
	}

	/** Returns true when a profile was stopped (the caller waits a moment before the next scene). */
	private static boolean endStep(Object player) {
		String name = NAMES.get(step);
		log("SCENE " + name + " " + stepStart + " " + System.currentTimeMillis());
		if (!"none".equals(MODE) && !"soak".equals(name)) {
			cmd(player, "sparkc profiler stop --save-to-file");
			pendingName = name;
			pendingIndex = step;
			return true;
		}
		return false;
	}

	private static String pendingName;
	private static int pendingIndex;
	private static int gap;
	private static boolean ended;

	private static void run(Object client, Object player, String name) {
		int t = inStep;
		if ("soak".equals(name)) {
			// 60 s cycle: fly 25 s, idle 15, menu 7, inventory 5, idle 8
			int sec = (t / 20) % 60;
			int n = (t / 20) / 60;
			if (t % 1200 == 0) {
				double a = Math.toRadians(20 + 53 * n);
				dirX = Math.cos(a);
				dirZ = Math.sin(a);
				double[] at = pos(player);
				x0 = at[0];
				y0 = at[1] + (n == 0 ? 20 : 0);
				z0 = at[2];
			}
			if (t % 20 == 0 && (sec == 0 || sec == 25 || sec == 40 || sec == 47 || sec == 52)) {
				setScreen(client, player, sec == 40 ? "menu" : sec == 47 ? "inv" : "none");
			}
			if (sec < 25) {
				double d = SPEED * (t % 1200) / 20.0;
				moveTo(player, x0 + dirX * d, y0, z0 + dirZ * d, (float) Math.toDegrees(Math.atan2(dirZ, dirX)) - 90f);
			}
			return;
		}
		switch (name) {
			case "fly" -> {
				double d = SPEED * t / 20.0;
				moveTo(player, x0 + dirX * d, y0, z0 + dirZ * d, (float) Math.toDegrees(Math.atan2(dirZ, dirX)) - 90f);
			}
			case "circle" -> {
				double radius = 150, ang = SPEED * t / 20.0 / radius;
				moveTo(player, x0 - radius + Math.cos(ang) * radius, y0 + 6, z0 + Math.sin(ang) * radius, (float) Math.toDegrees(ang));
			}
			case "menu", "menufull", "inv" -> {
				if (t == 1) {
					setScreen(client, player, name);
				}
			}
			default -> {
				if (t == 1) {
					setScreen(client, player, "none");
				}
			}
		}
	}
}

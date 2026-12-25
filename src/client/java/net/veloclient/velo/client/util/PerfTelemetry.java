package net.veloclient.velo.client.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.modules.performance.BackendReason;
import net.veloclient.velo.client.modules.performance.LowLatencyModule;
import net.veloclient.velo.client.network.VeloNetworkConfig;
import net.veloclient.velo.module.ModuleRegistry;

import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Anonymous performance numbers after an update (owner 2026-11-24: "see if an update broke or improved something",
 * 2026-12-07: "also send the biggest FPS eaters", "only on the first launch, for 60 s"): one report per Velo version,
 * from the first 60 seconds of real play after the update - start-up time and heap; FPS, 1 % and 0.1 % lows, long
 * frames and garbage collection; what the game thread spent that time on ({@link PerfSampler}); which graphics API and
 * why; the hardware, video settings, scene size, enabled Velo modules and installed mods. After that nothing is measured
 * until the next update. No name, no UUID, no server, no world, no chat, no file paths - only a random id per install
 * so repeats can be counted once.
 * <p>
 * Frames only count while really playing: not in menus, not unfocused, not while loading in or while the game limits
 * itself (AFK, hidden window); VSync and FPS limits are marked. {@code -Dvelo.noTelemetry} (or an empty server address
 * in network.json) turns it off, and any failure in it switches it off silently for the session.
 * <p>
 * Test: {@code -Dvelo.perfReportTest=20} reports after 20 counted seconds (also in a dev game), only to a server that
 * isn't the official one. {@code -Dvelo.perfAB=telemetry} switches the collection on and off every second and logs both
 * halves' frame times.
 */
public final class PerfTelemetry {

	private static final int TEST_SECONDS = Integer.getInteger("velo.perfReportTest", 0);
	private static final int FPS_SECONDS = TEST_SECONDS > 0 ? TEST_SECONDS : 60;
	private static final boolean AB = PerfAB.listed("telemetry");
	/** Ticks of play before frames count: after entering a world (chunks loading), and after a menu or tabbing back. */
	private static final int SETTLE_WORLD = 200;
	private static final int SETTLE = 40;

	private static final List<Integer> fps = new ArrayList<>();
	private static long lastSample;
	private static boolean sent;
	private static volatile boolean counting;
	private static boolean registered;
	private static String install = "";

	private static Object world;
	private static int settle;
	private static PerfSampler sampler;
	private static long lastFrame;
	/** Frame times: 0.1 ms steps up to 50 ms, then 1 ms steps up to 500 ms. */
	private static final int[] FRAMES = new int[951];
	private static long frames;
	private static long frameNanos;
	private static int slow33;
	private static int slow100;
	private static final long[] abFrames = new long[2];
	private static final long[] abNanos = new long[2];

	private static final Map<NotificationEmitter, NotificationListener> gcListeners = new HashMap<>();
	private static volatile long gcCount;
	private static volatile long gcMillis;
	private static volatile long gcMax;
	private static String gcType = "?";

	private static final List<int[]> counts = new ArrayList<>();
	private static double gpuSum;
	private static int gpuReads;

	private PerfTelemetry() {
	}

	/** GpuUtilizationTimingMixin: time the GPU while a sampling window runs. */
	public static boolean timingGpu() {
		return PerfSampler.gpuTiming;
	}

	public static void register() {
		if (Boolean.getBoolean("velo.noTelemetry") || TEST_SECONDS == 0 && FabricLoader.getInstance().isDevelopmentEnvironment()) {
			return;
		}
		try {
			String base = net.veloclient.velo.client.network.VeloServerClient.serverBaseUrl();
			if (base == null || TEST_SECONDS > 0 && base.equals(VeloNetworkConfig.DEFAULT_SERVER_URL)) {
				return;
			}
			if (!reportDue()) {
				return;
			}
		} catch (Throwable t) {
			return;
		}
		registered = true;
		ClientTickEvents.START_CLIENT_TICK.register(client -> PerfSampler.inTick = true);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			PerfSampler.inTick = false;
			if (!sent) {
				try {
					tick(client);
				} catch (Throwable t) {
					giveUp(t);
				}
			}
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (!sent && fps.size() >= Math.min(30, FPS_SECONDS)) {
				try {
					Thread upload = send(client);
					upload.join(1500);
				} catch (Throwable t) {
					giveUp(t);
				}
			}
		});
	}

	/** End of every rendered frame. */
	public static void frame() {
		if (!counting) {
			lastFrame = 0;
			return;
		}
		long now = System.nanoTime();
		long took = lastFrame == 0 ? 0 : now - lastFrame;
		lastFrame = now;
		if (took <= 0) {
			return;
		}
		if (AB) {
			int half = PerfAB.offPhase ? 1 : 0;
			abFrames[half]++;
			abNanos[half] += took;
			if (half == 1) {
				return;
			}
		}
		float ms = took / 1_000_000f;
		FRAMES[ms < 50 ? (int) (ms * 10) : Math.min(950, 500 + (int) (ms - 50))]++;
		frames++;
		frameNanos += took;
		if (ms > 33.4f) {
			slow33++;
			if (ms > 100) {
				slow100++;
			}
		}
	}

	private static void tick(MinecraftClient client) {
		if (sampler == null) {
			start();
		}
		boolean playing = PerfContext.playing(client);
		if (PerfContext.world(client) != world) {
			world = PerfContext.world(client);
			settle = SETTLE_WORLD;
		}
		// the game limiting itself below the player's own limit: AFK, minimised, hidden or parked
		int limit = FrameCaps.lastLimit();
		if (playing && limit > 0 && limit < Math.min(260, PerfContext.maxFps(client))) {
			playing = false;
		}
		if (!playing) {
			settle = Math.max(settle, SETTLE);
		}
		if (!playing || settle-- > 0) {
			counting = false;
			PerfSampler.sampling = false;
			PerfSampler.gpuTiming = false;
			return;
		}
		counting = true;
		int second = fps.size();
		PerfSampler.sampling = !AB || !PerfAB.offPhase;
		// a GPU timer query costs a little every frame, and a few seconds of it give the figure
		PerfSampler.gpuTiming = second >= 10 && second < 15;
		long now = System.nanoTime();
		if (now - lastSample < 1_000_000_000L) {
			return;
		}
		lastSample = now;
		fps.add(PerfContext.currentFps(client));
		if (second >= 12 && second < 15) {
			double load = PerfContext.gpuLoad(client);
			if (load > 0) {
				gpuSum += Math.min(100, load);
				gpuReads++;
			}
		}
		if (second == 13 || second == 40) {
			counts.add(PerfContext.counts(client));
		}
		if (fps.size() >= FPS_SECONDS) {
			send(client);
		}
	}

	private static void start() {
		Map<String, String> moduleClasses = new HashMap<>();
		ModuleRegistry.all().forEach(m -> moduleClasses.put(m.getClass().getName(), m.id()));
		sampler = new PerfSampler(Thread.currentThread(), moduleClasses);
		sampler.start();
		for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
			String name = bean.getName();
			gcType = name.startsWith("G1") ? "G1" : name.startsWith("ZGC") ? "ZGC" : name.startsWith("Shenandoah") ? "Shenandoah"
					: name.startsWith("PS ") ? "Parallel" : "Serial";
			// the "Cycles" beans time concurrent work, which doesn't stop the game
			if (name.contains("Cycles") || !(bean instanceof NotificationEmitter emitter)) {
				continue;
			}
			NotificationListener listener = (notification, handback) -> {
				if (counting && notification.getType().equals(com.sun.management.GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION)) {
					long took = com.sun.management.GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData())
							.getGcInfo().getDuration();
					gcCount++;
					gcMillis += took;
					gcMax = Math.max(gcMax, took);
				}
			};
			emitter.addNotificationListener(listener, null, null);
			gcListeners.put(emitter, listener);
		}
	}

	private static void stop() {
		counting = false;
		PerfSampler.sampling = false;
		PerfSampler.gpuTiming = false;
		if (sampler != null) {
			sampler.stop();
		}
		gcListeners.forEach((emitter, listener) -> {
			try {
				emitter.removeNotificationListener(listener);
			} catch (Exception ignored) {
				// already gone
			}
		});
		gcListeners.clear();
	}

	private static void giveUp(Throwable t) {
		sent = true;
		stop();
		net.veloclient.velo.VeloClient.LOGGER.debug("[Velo] performance report switched off for this session", t);
	}

	/** True until this Velo version's one report has gone out; a launch without enough play leaves it for the next. */
	private static boolean reportDue() {
		try {
			JsonObject state = state();
			String version = veloVersion();
			boolean same = state.has("version") && version.equals(state.get("version").getAsString());
			if (same && state.has("done") && TEST_SECONDS == 0) {
				return false;
			}
			if (!state.has("install")) {
				state.addProperty("install", java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16));
			}
			state.addProperty("version", version);
			state.remove("done");
			state.remove("sessions");
			save(state);
			install = state.get("install").getAsString();
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static void markDone() {
		try {
			JsonObject state = state();
			state.addProperty("done", true);
			save(state);
		} catch (Exception ignored) {
			// at worst the next launch reports once more
		}
	}

	private static Path stateFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("perf-telemetry.json");
	}

	private static JsonObject state() throws java.io.IOException {
		Path file = stateFile();
		return Files.exists(file) ? com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject() : new JsonObject();
	}

	private static void save(JsonObject state) throws java.io.IOException {
		Files.createDirectories(stateFile().getParent());
		Files.writeString(stateFile(), state.toString(), StandardCharsets.UTF_8);
	}

	private static String cpuName() {
		try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			if (os.contains("win")) {
				Process p = new ProcessBuilder("reg", "query", "HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "/v", "ProcessorNameString")
						.redirectErrorStream(true).start();
				String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
				p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
				int i = out.indexOf("REG_SZ");
				return i < 0 ? System.getenv("PROCESSOR_IDENTIFIER") : out.substring(i + 6).trim();
			}
			if (os.contains("mac")) {
				Process p = new ProcessBuilder("sysctl", "-n", "machdep.cpu.brand_string").redirectErrorStream(true).start();
				String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
				p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
				return out.isEmpty() ? null : out;
			}
			for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("/proc/cpuinfo"))) {
				if (line.startsWith("model name")) {
					return line.substring(line.indexOf(':') + 1).trim();
				}
			}
		} catch (Exception ignored) {
			// unknown
		}
		return null;
	}

	private static String veloVersion() {
		return FabricLoader.getInstance().getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	/** The frame time that {@code share} of the frames were at or under, ms. */
	private static double percentile(double share) {
		long wanted = (long) Math.ceil(frames * share);
		long seen = 0;
		for (int i = 0; i < FRAMES.length; i++) {
			seen += FRAMES[i];
			if (seen >= wanted) {
				return i < 500 ? (i + 0.5) / 10 : 50 + (i - 500) + 0.5;
			}
		}
		return 500;
	}

	/** Builds the report (the parts that need the game thread here, the rest on the upload thread) and sends it. */
	private static Thread send(MinecraftClient client) {
		sent = true;
		stop();
		markDone();
		List<Integer> samples = new ArrayList<>(fps);
		JsonObject r = new JsonObject();
		String v = veloVersion();
		r.addProperty("velo", v.contains("+") ? v.substring(0, v.indexOf('+')) : v);
		r.addProperty("mc", FabricLoader.getInstance().getModContainer("minecraft").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?"));
		r.addProperty("install", install);
		r.addProperty("session", 1);
		String gpu = GpuInfo.describe();
		if (gpu != null) {
			r.addProperty("gpu", gpu.replaceAll("\\s*\\(.*$", "").trim());
			r.addProperty("gpuDriver", gpu.length() > 160 ? gpu.substring(0, 160) : gpu);
		}
		BackendReason.Api api = BackendReason.current();
		r.addProperty("backend", api.backend());
		r.addProperty("api", api.reason());
		r.addProperty("vkCapable", api.vulkanCapable());
		if (api.blocker() != null) {
			r.addProperty("apiBlocker", api.blocker());
		}
		JsonArray modules = new JsonArray();
		ModuleRegistry.all().stream().filter(net.veloclient.velo.module.Module::isEnabled)
				.map(net.veloclient.velo.module.Module::id).sorted().forEach(modules::add);
		r.add("moduleList", modules);
		r.addProperty("launchMs", net.veloclient.velo.client.devtools.StartupTimer.readyMs);
		r.addProperty("heapMb", MemoryTrim.trimmedUsedMb);
		List<Integer> sorted = new ArrayList<>(samples);
		java.util.Collections.sort(sorted);
		// these two keep their meaning from older versions: mean and slowest 5 % of the per-second FPS
		r.addProperty("fpsAvg", (int) Math.round(samples.stream().mapToInt(Integer::intValue).average().orElse(0)));
		r.addProperty("fpsLow", sorted.isEmpty() ? 0 : sorted.get(Math.max(0, (int) Math.floor(sorted.size() * 0.05) - 1)));
		r.addProperty("seconds", samples.size());
		if (frames > 100) {
			r.addProperty("frameFps", (int) Math.round(frames * 1e9 / frameNanos));
			r.addProperty("fps1", (int) Math.round(1000 / percentile(0.99)));
			r.addProperty("fps01", (int) Math.round(1000 / percentile(0.999)));
			r.addProperty("slow33", slow33);
			r.addProperty("slow100", slow100);
			r.addProperty("measuredS", Math.round(frameNanos / 1e9));
		}
		r.addProperty("gc", gcType);
		r.addProperty("gcCount", gcCount);
		r.addProperty("gcMs", gcMillis);
		r.addProperty("gcMaxMs", gcMax);
		boolean vsync = PerfContext.vsync(client);
		int cap = LowLatencyModule.capFps() > 0 ? LowLatencyModule.capFps() : PerfContext.maxFps(client) < 260 ? PerfContext.maxFps(client) : 0;
		double average = frames > 0 ? frames * 1e9 / frameNanos : 0;
		boolean capped = vsync || cap > 0 && average >= cap * 0.85;
		r.addProperty("capped", capped);
		r.addProperty("fpsCap", cap);
		JsonObject settings = PerfContext.settings(client);
		r.add("settings", settings);
		r.addProperty("renderDistance", WorldInfo.renderDistance());
		if (!counts.isEmpty()) {
			JsonObject scene = new JsonObject();
			String[] names = {"entities", "blockEntities", "particles", "chunks"};
			for (int i = 0; i < names.length; i++) {
				int index = i;
				var average4 = counts.stream().mapToInt(c -> c[index]).filter(n -> n >= 0).average();
				if (average4.isPresent()) {
					scene.addProperty(names[i], Math.round(average4.getAsDouble()));
				}
			}
			r.add("scene", scene);
		}
		if (sampler != null && sampler.samples() >= 50) {
			r.addProperty("samples", sampler.samples());
			r.addProperty("sampleUs", sampler.sampleMicros());
			double gcShare = frameNanos > 0 ? Math.min(100, gcMillis * 1e8 / frameNanos) : 0;
			r.add("buckets", sampler.buckets("gc", gcShare));
			r.add("modCost", sampler.mods());
			r.add("veloCost", sampler.veloParts());
			r.add("hot", sampler.hot());
			double load = gpuReads > 0 ? gpuSum / gpuReads : -1;
			if (load >= 0) {
				r.addProperty("gpuPct", Math.round(load));
			}
			double wait = sampler.share("gpu-wait");
			r.addProperty("limit", capped ? "capped" : load >= 92 || wait >= 30 ? "gpu" : load >= 0 && load < 75 || wait < 10 ? "cpu" : "mixed");
		}
		if (AB && abFrames[0] > 0 && abFrames[1] > 0) {
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] perf A/B telemetry: on {} ms/frame ({} frames), off {} ms/frame ({} frames), {} samples at {} us",
					String.format(Locale.ROOT, "%.4f", abNanos[0] / 1e6 / abFrames[0]), abFrames[0],
					String.format(Locale.ROOT, "%.4f", abNanos[1] / 1e6 / abFrames[1]), abFrames[1],
					sampler == null ? 0 : sampler.samples(), sampler == null ? 0 : sampler.sampleMicros());
		}
		String base = net.veloclient.velo.client.network.VeloServerClient.serverBaseUrl();
		return Thread.ofPlatform().daemon().name("velo-perf-telemetry").start(() -> upload(base, r));
	}

	private static void upload(String base, JsonObject r) {
		try {
			r.addProperty("os", System.getProperty("os.name", "?").replaceAll("[^A-Za-z0-9 .]", "") + " " + System.getProperty("os.arch", ""));
			r.addProperty("cores", Runtime.getRuntime().availableProcessors());
			try {
				var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
				r.addProperty("ramGb", Math.round(os.getTotalMemorySize() / 1073741824.0));
			} catch (Throwable ignored) {
				// unknown
			}
			r.addProperty("heapMaxMb", Runtime.getRuntime().maxMemory() >> 20);
			r.addProperty("mods", FabricLoader.getInstance().getAllMods().size());
			String cpu = cpuName();
			if (cpu != null) {
				r.addProperty("cpu", cpu);
			}
			JsonArray modList = new JsonArray();
			FabricLoader.getInstance().getAllMods().stream()
					.filter(m -> m.getContainingMod().isEmpty())   // the mods in the folder, not the libraries inside them
					.map(m -> m.getMetadata().getId() + "@" + m.getMetadata().getVersion().getFriendlyString())
					.filter(id -> !id.startsWith("java@") && !id.startsWith("minecraft@") && !id.startsWith("fabricloader@"))
					.sorted().forEach(modList::add);
			r.add("modList", modList);
			if (base == null) {
				return;
			}
			var response = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
					.send(HttpRequest.newBuilder(URI.create(base + "/v1/telemetry/perf")).timeout(Duration.ofSeconds(15))
							.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(r.toString())).build(),
							HttpResponse.BodyHandlers.discarding());
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] performance report sent (HTTP {})", response.statusCode());
			if (TEST_SECONDS > 0) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] test report: {}", r);
			}
		} catch (Throwable ignored) {
			// offline: nothing to report
		}
	}
}

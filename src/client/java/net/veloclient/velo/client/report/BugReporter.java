package net.veloclient.velo.client.report;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.network.VeloServerClient;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Collects what's needed to debug a problem (versions, system, GPU, where you were, mods, enabled
 * Velo modules, the end of the game log, and a crash report if there is one) and sends it with
 * the player's own description to the Velo server's report inbox.
 */
public final class BugReporter {

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static final int LOG_LINES = 2500;

	private BugReporter() {
	}

	/** What will be sent, as readable "key: value" pairs (shown in the report screen). Call on the render thread. */
	public static Map<String, String> system() {
		Map<String, String> map = new LinkedHashMap<>();
		map.put("Velo Client", version("velo-client"));
		map.put("Minecraft", version("minecraft"));
		map.put("Fabric Loader", version("fabricloader"));
		map.put("Fabric API", version("fabric-api"));
		map.put("Java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor", "?") + ")");
		map.put("OS", System.getProperty("os.name") + " " + System.getProperty("os.version") + " (" + System.getProperty("os.arch") + ")");
		map.put("CPU cores", String.valueOf(Runtime.getRuntime().availableProcessors()));
		Runtime rt = Runtime.getRuntime();
		map.put("Memory", (rt.totalMemory() - rt.freeMemory()) / 1048576 + " / " + rt.maxMemory() / 1048576 + " MB used");
		String gpu = gpu();
		if (gpu != null) {
			map.put("GPU", gpu);
		}
		MinecraftClient client = MinecraftClient.getInstance();
		map.put("FPS", String.valueOf(client.getCurrentFps()));
		map.put("Where", ClientCompat.isSingleplayer() ? "Singleplayer" : ClientCompat.currentServerAddress() != null
				? "Server " + ClientCompat.currentServerAddress() : "Menus");
		if (client.player != null) {
			map.put("Dimension", ClientCompat.dimensionId());
		}
		map.put("Window", client.getWindow().getWidth() + "x" + client.getWindow().getHeight() + ", GUI scale " + ClientCompat.guiScale());
		return map;
	}

	static String version(String modId) {
		return FabricLoader.getInstance().getModContainer(modId).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("not installed");
	}

	private static String gpu() {
		return net.veloclient.velo.client.util.GpuInfo.describe();
	}

	public static List<String> mods() {
		List<String> mods = new ArrayList<>();
		FabricLoader.getInstance().getAllMods().forEach(m -> {
			String id = m.getMetadata().getId();
			if (!id.startsWith("fabric-") || id.equals("fabric-api")) {
				mods.add(id + " " + m.getMetadata().getVersion().getFriendlyString());
			}
		});
		mods.sort(String::compareTo);
		return mods;
	}

	public static List<String> enabledModules() {
		List<String> list = new ArrayList<>();
		for (Module module : ModuleRegistry.all()) {
			if (module.isEnabled()) {
				list.add(module.id());
			}
		}
		list.sort(String::compareTo);
		return list;
	}

	private static int snapshotTicks;
	private static volatile String lastSnapshot;

	/**
	 * Every 10 s: the switched-on modules into {@code <game dir>/config/velo-client/active-modules.txt} (only when the
	 * list changed), so a report sent from the launcher - after a ban, a kick, a crash - still says which modules were on.
	 */
	public static void snapshotTick() {
		if (++snapshotTicks < 200) {
			return;
		}
		snapshotTicks = 0;
		String now = String.join("\n", enabledModules());
		if (now.equals(lastSnapshot)) {
			return;
		}
		lastSnapshot = now;
		Thread.ofVirtual().start(() -> {
			try {
				Path dir = gameDir().resolve("config").resolve("velo-client");
				java.nio.file.Files.createDirectories(dir);
				Path tmp = dir.resolve("active-modules.txt.tmp");
				java.nio.file.Files.writeString(tmp, now, java.nio.charset.StandardCharsets.UTF_8);
				java.nio.file.Files.move(tmp, dir.resolve("active-modules.txt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (Exception ignored) {
				lastSnapshot = null;
			}
		});
	}

	public static Path gameDir() {
		return FabricLoader.getInstance().getGameDir();
	}

	static String logTail() {
		Path log = gameDir().resolve("logs").resolve("latest.log");
		try {
			byte[] bytes = Files.readAllBytes(log);
			List<String> lines = new String(bytes, StandardCharsets.UTF_8).lines().toList();
			return String.join("\n", lines.subList(Math.max(0, lines.size() - LOG_LINES), lines.size()));
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * The start before this one (Minecraft keeps it as logs/<date>-<n>.log.gz) and up to two crash reports of the last
	 * week (from the top, where the exception is) - a problem is often in the run before the one the player reports from.
	 * {@code skip} (the crash report sent on its own) isn't repeated.
	 */
	static String earlierLogs(Path skip) {
		StringBuilder out = new StringBuilder();
		try {
			for (Path previous : newest(gameDir().resolve("logs"), ".log.gz", 1)) {
				byte[] bytes;
				try (var in = new java.util.zip.GZIPInputStream(Files.newInputStream(previous))) {
					bytes = in.readNBytes(8_000_000);
				}
				List<String> lines = new String(bytes, StandardCharsets.UTF_8).lines().toList();
				int from = Math.max(0, lines.size() - 600);
				String text = String.join("\n", lines.subList(from, lines.size()));
				if (text.length() > 90_000) {
					text = text.substring(text.length() - 90_000);
				}
				// A game that froze and was closed ends in the freeze watchdog's dump: the render thread comes first and
				// 600 lines of idle threads after it pushed it (the one line that matters) out of the excerpt.
				int dump = -1;
				for (int i = lines.size() - 1; i >= Math.max(0, lines.size() - 5000); i--) {
					if (lines.get(i).contains("Velo freeze watchdog:")) {
						dump = i;
						break;
					}
				}
				if (dump >= 0 && dump < from) {
					int headEnd = Math.min(dump + 120, from);
					text = String.join("\n", lines.subList(Math.max(0, dump - 40), headEnd))
							+ "\n[... " + (from - headEnd) + " lines left out ...]\n" + text;
				}
				out.append("\n\n==== Previous game log (").append(previous.getFileName()).append(") ====\n").append(text);
			}
			int added = 0;
			for (Path crash : newest(gameDir().resolve("crash-reports"), ".txt", 3)) {
				if (added == 2 || skip != null && crash.toAbsolutePath().equals(skip.toAbsolutePath())) {
					continue;
				}
				added++;
				List<String> lines = new String(Files.readAllBytes(crash), StandardCharsets.UTF_8).lines().toList();
				String text = String.join("\n", lines.subList(0, Math.min(300, lines.size())));
				out.append("\n\n==== Crash report (").append(crash.getFileName()).append(") ====\n")
						.append(text.length() > 60_000 ? text.substring(0, 60_000) : text);
			}
		} catch (Exception | LinkageError e) {
			out.append("\n(couldn't attach earlier logs: ").append(e).append(")");
		}
		return out.toString();
	}

	private static List<Path> newest(Path dir, String suffix, int count) throws java.io.IOException {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		long since = System.currentTimeMillis() - 7L * 24 * 3600_000L;
		try (var files = Files.list(dir)) {
			return files.filter(f -> f.getFileName().toString().endsWith(suffix) && f.toFile().lastModified() >= since)
					.sorted(java.util.Comparator.comparingLong((Path f) -> f.toFile().lastModified()).reversed())
					.limit(count).toList();
		}
	}

	/**
	 * Sends a report. {@code system} must have been collected on the render thread; this does the
	 * file reading and upload in the background and calls back on the render thread.
	 */
	public static void send(String kind, String title, String message, Map<String, String> system, boolean includeLogs, Path crashFile,
			Consumer<String> onSent, Consumer<String> onError) {
		send(kind, title, message, system, includeLogs, crashFile, null, onSent, onError);
	}

	/** {@code spikes} non-null: a lag spike analysis ({@link SpikeRecorder}), added at the end of the log. */
	public static void send(String kind, String title, String message, Map<String, String> system, boolean includeLogs, Path crashFile,
			String spikes, Consumer<String> onSent, Consumer<String> onError) {
		send(kind, title, message, system, includeLogs, crashFile, spikes, null, onSent, onError);
	}

	/** {@code details} non-null: {@link ReportDetails}, collected on the render thread; also at the end of the log. */
	public static void send(String kind, String title, String message, Map<String, String> system, boolean includeLogs, Path crashFile,
			String spikes, String details, Consumer<String> onSent, Consumer<String> onError) {
		List<String> mods = mods();
		List<String> modules = enabledModules();
		//? if <26.1 {
		String username = MinecraftClient.getInstance().getSession().getUsername();
		//?} else {
		/*String username = net.minecraft.client.Minecraft.getInstance().getUser().getName();
		*///?}
		Thread.ofVirtual().start(() -> {
			try {
				JsonObject report = new JsonObject();
				report.addProperty("kind", kind);
				report.addProperty("source", "game");
				report.addProperty("title", title);
				report.addProperty("message", message);
				report.addProperty("username", username);
				JsonObject sys = new JsonObject();
				system.forEach(sys::addProperty);
				report.add("system", sys);
				report.add("mods", new Gson().toJsonTree(mods).getAsJsonArray());
				report.add("modules", new Gson().toJsonTree(modules).getAsJsonArray());
				if (includeLogs) {
					// Older material first: the server trims an oversized report from the front, and this game's log matters most.
					String earlier = earlierLogs(crashFile);
					String now = java.util.Objects.toString(logTail(), "(no latest.log)");
					report.addProperty("log", earlier.isEmpty() ? now : earlier.strip() + "\n\n==== This game's log (latest.log) ====\n" + now);
					if (crashFile != null) {
						report.addProperty("crash", Files.readString(crashFile, StandardCharsets.UTF_8));
					}
				}
				if (details != null) {
					String log = report.has("log") ? report.get("log").getAsString() + "\n\n" : "";
					String freeze = includeLogs ? FreezeWatchdog.lastDump() : null;
					report.addProperty("log", log + details + SessionEventsFile.previous() + (freeze == null ? "" : "\n-- Last freeze --\n" + ReportScrubber.clean(freeze)));
					sys.addProperty("Diagnostics", "attached (end of the log)");
				}
				if (spikes != null) {
					// at the end: the server trims an oversized log from the front
					String log = report.has("log") ? report.get("log").getAsString() + "\n\n" : "";
					report.addProperty("log", log + spikes);
					sys.addProperty("Lag spike report", "attached (end of the log)");
				}
				String base = VeloServerClient.serverBaseUrl();
				if (base == null) {
					throw new IllegalStateException("The Velo server is turned off (Velo Network module settings)");
				}
				HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + "/v1/reports"))
						.header("Content-Type", "application/json").timeout(Duration.ofSeconds(60))
						.POST(HttpRequest.BodyPublishers.ofString(report.toString()));
				String token = VeloServerClient.sessionToken();
				if (token != null) {
					request.header("Authorization", "Bearer " + token);
				}
				HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
				JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
				if (response.statusCode() / 100 != 2) {
					throw new IllegalStateException(body.has("error") ? body.get("error").getAsString() : "HTTP " + response.statusCode());
				}
				String id = body.get("id").getAsString();
				if (crashFile != null) {
					CrashCheck.markHandled(crashFile);
				}
				MinecraftClient.getInstance().execute(() -> onSent.accept(id));
			} catch (Exception e) {
				String reason = e instanceof java.io.IOException ? "Couldn't reach the Velo server" : e.getMessage();
				MinecraftClient.getInstance().execute(() -> onError.accept(reason == null ? "Something went wrong" : reason));
			}
		});
	}
}

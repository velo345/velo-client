package net.veloclient.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Anonymous performance reports from the game (PerfTelemetry: the first three sessions after every update) and the
 * owner panel's "did this update make things better or worse" view: median start-up time, FPS, slowest-5% FPS and
 * heap per Velo version, filterable by Minecraft version, OS and render backend. Since 2026-12-07 reports also carry
 * what the time went into, smoothness, why a game is on OpenGL and the video settings ({@link PerfInsights} sums them
 * up); older reports stay and simply lack those parts.
 */
final class PerfService {

	private final Connection db;
	private final RateLimiter limiter = new RateLimiter();

	PerfService(Path dataDir) throws SQLException {
		db = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("perf.db").toAbsolutePath());
		try (Statement st = db.createStatement()) {
			st.execute("PRAGMA journal_mode=WAL");
			st.execute("""
					CREATE TABLE IF NOT EXISTS perf (
						ts INTEGER NOT NULL, install TEXT, velo TEXT, mc TEXT, os TEXT, backend TEXT, gpu TEXT,
						cores INTEGER, ram_gb INTEGER, heap_max_mb INTEGER, mods INTEGER, render_distance INTEGER,
						launch_ms INTEGER, fps_avg INTEGER, fps_low INTEGER, heap_mb INTEGER, seconds INTEGER, session INTEGER)""");
			st.execute("CREATE INDEX IF NOT EXISTS perf_velo ON perf(velo, ts)");
			// 2026-11-28: the hardware and what was switched on, so two reports can be compared (added to older files)
			for (String column : new String[] {"cpu TEXT", "gpu_driver TEXT", "module_list TEXT", "mod_list TEXT",
					// 2026-12-07
					"capped INTEGER", "fps1 INTEGER", "fps01 INTEGER", "api TEXT", "vk_capable INTEGER", "limit_by TEXT", "extra TEXT"}) {
				try {
					st.execute("ALTER TABLE perf ADD COLUMN " + column);
				} catch (SQLException exists) {
					// already there
				}
			}
			// kept for one year, as the privacy page says (the panel looks back no further)
			st.execute("DELETE FROM perf WHERE ts < " + (System.currentTimeMillis() - 365 * 86_400_000L));
		}
	}

	void register(HttpServer server, String adminToken) {
		server.createContext("/v1/telemetry/perf", exchange -> VeloServerApp.handle(exchange, "POST", ex -> {
			String ip = WebRoutes.clientIp(ex);
			if (limiter.tryAcquire(ip, "perf", new RateLimiter.Window(6, 3_600_000L), new RateLimiter.Window(40, 86_400_000L)) > 0) {
				JsonHttp.writeError(ex, 429, "Slow down");
				return;
			}
			JsonObject r = JsonParser.parseString(new String(JsonHttp.readRawBody(ex, 48 * 1024), StandardCharsets.UTF_8)).getAsJsonObject();
			try {
				store(r);
				JsonHttp.writeJson(ex, 200, Map.of("ok", true));
			} catch (IllegalArgumentException e) {
				JsonHttp.writeError(ex, 400, e.getMessage());
			}
		}));
		server.createContext("/v1/admin/panel/perf", exchange -> VeloServerApp.handle(exchange, "GET", ex -> {
			if (!admin(ex, adminToken)) {
				return;
			}
			Map<String, String> q = StoreRoutes.query(ex);
			int days = Math.max(1, Math.min(365, parse(q.get("days"), 90)));
			JsonHttp.writeJson(ex, 200, overview(days, q.get("mc"), q.get("os"), q.get("backend"), q.get("gpu"), "1".equals(q.get("capped"))));
		}));
		server.createContext("/v1/admin/panel/perf/detail", exchange -> VeloServerApp.handle(exchange, "GET", ex -> {
			if (!admin(ex, adminToken)) {
				return;
			}
			Map<String, String> q = StoreRoutes.query(ex);
			int days = Math.max(1, Math.min(365, parse(q.get("days"), 90)));
			JsonHttp.writeJson(ex, 200, detail(days, q.get("velo"), q.get("mc"), q.get("os"), q.get("backend"), q.get("gpu")));
		}));
	}

	private static boolean admin(com.sun.net.httpserver.HttpExchange ex, String adminToken) throws java.io.IOException {
		String header = ex.getRequestHeaders().getFirst("X-Velo-Admin-Token");
		if (adminToken == null || header == null || !java.security.MessageDigest.isEqual(adminToken.getBytes(StandardCharsets.UTF_8),
				header.getBytes(StandardCharsets.UTF_8))) {
			JsonHttp.writeError(ex, 403, "Forbidden");
			return false;
		}
		return true;
	}

	private static int parse(String s, int fallback) {
		try {
			return s == null ? fallback : Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	/** A JSON array of short strings as one comma list (at most {@code count} entries of {@code max} chars); null if absent. */
	private static String list(JsonObject r, String key, int count, int max) {
		if (!r.has(key) || !r.get(key).isJsonArray()) {
			return null;
		}
		StringBuilder out = new StringBuilder();
		int n = 0;
		for (var e : r.getAsJsonArray(key)) {
			if (n++ >= count || !e.isJsonPrimitive()) {
				break;
			}
			String v = e.getAsString().replaceAll("[^A-Za-z0-9_.@+:-]", "");
			if (v.isEmpty()) {
				continue;
			}
			if (out.length() > 0) {
				out.append(',');
			}
			out.append(v, 0, Math.min(max, v.length()));
		}
		return out.length() == 0 ? null : out.toString();
	}

	private static String text(JsonObject r, String key, int max) {
		if (!r.has(key) || r.get(key).isJsonNull()) {
			return null;
		}
		String s = r.get(key).getAsString().replaceAll("[^A-Za-z0-9 ._+()/-]", "").trim();
		return s.length() > max ? s.substring(0, max) : s;
	}

	private static long num(JsonObject r, String key, long min, long max) {
		if (!r.has(key) || r.get(key).isJsonNull()) {
			return -1;
		}
		long v = r.get(key).getAsLong();
		return v < min || v > max ? -1 : v;
	}

	private static Boolean bool(JsonObject r, String key) {
		return r.has(key) && r.get(key).isJsonPrimitive() && r.getAsJsonPrimitive(key).isBoolean() ? r.get(key).getAsBoolean() : null;
	}

	private static String word(String s, int max) {
		String out = s.replaceAll("[^A-Za-z0-9_.@+:-]", ""); // "@" marks injected code
		return out.length() > max ? out.substring(0, max) : out;
	}

	/** The newer parts of a report, rebuilt field by field with limits (never the client's own JSON); null when none. */
	private static String extra(JsonObject r) {
		JsonObject out = new JsonObject();
		for (String key : new String[] {"samples", "sampleUs", "gpuPct", "gcCount", "gcMs", "gcMaxMs", "frameFps", "slow33", "slow100",
				"measuredS", "fpsCap"}) {
			if (r.has(key) && r.get(key).isJsonPrimitive() && r.getAsJsonPrimitive(key).isNumber()) {
				out.addProperty(key, Math.max(0, Math.min(10_000_000L, r.get(key).getAsLong())));
			}
		}
		for (String key : new String[] {"gc", "apiBlocker"}) {
			if (r.has(key) && r.get(key).isJsonPrimitive()) {
				out.addProperty(key, word(r.get(key).getAsString(), 48));
			}
		}
		for (String key : new String[] {"buckets", "modCost", "veloCost", "hot"}) {
			if (!r.has(key) || !r.get(key).isJsonArray()) {
				continue;
			}
			JsonArray list = new JsonArray();
			for (var e : r.getAsJsonArray(key)) {
				if (list.size() >= 20 || !e.isJsonArray() || e.getAsJsonArray().size() != 2) {
					continue;
				}
				var pair = e.getAsJsonArray();
				if (!pair.get(0).isJsonPrimitive() || !pair.get(1).isJsonPrimitive() || !pair.get(1).getAsJsonPrimitive().isNumber()) {
					continue;
				}
				String name = word(pair.get(0).getAsString(), 96);
				double share = pair.get(1).getAsDouble();
				if (!name.isEmpty() && share >= 0 && share <= 100) {
					JsonArray kept = new JsonArray();
					kept.add(name);
					kept.add(share);
					list.add(kept);
				}
			}
			out.add(key, list);
		}
		for (String key : new String[] {"settings", "scene"}) {
			if (!r.has(key) || !r.get(key).isJsonObject()) {
				continue;
			}
			JsonObject kept = new JsonObject();
			for (var e : r.getAsJsonObject(key).entrySet()) {
				String name = word(e.getKey(), 32);
				if (kept.size() >= 32 || name.isEmpty() || !e.getValue().isJsonPrimitive()) {
					continue;
				}
				var value = e.getValue().getAsJsonPrimitive();
				if (value.isBoolean()) {
					kept.addProperty(name, value.getAsBoolean());
				} else if (value.isNumber()) {
					kept.addProperty(name, value.getAsDouble());
				} else {
					kept.addProperty(name, word(value.getAsString(), 24));
				}
			}
			out.add(key, kept);
		}
		return out.size() == 0 ? null : out.toString();
	}

	synchronized void store(JsonObject r) {
		String velo = text(r, "velo", 24);
		if (velo == null || !velo.matches("[0-9]+(\\.[0-9]+){1,3}")) {
			throw new IllegalArgumentException("Bad version");
		}
		try (PreparedStatement ps = db.prepareStatement("INSERT INTO perf (ts, install, velo, mc, os, backend, gpu, cores, ram_gb, heap_max_mb, mods,"
				+ " render_distance, launch_ms, fps_avg, fps_low, heap_mb, seconds, session, cpu, gpu_driver, module_list, mod_list,"
				+ " capped, fps1, fps01, api, vk_capable, limit_by, extra)"
				+ " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
			ps.setLong(1, System.currentTimeMillis());
			ps.setString(2, text(r, "install", 32));
			ps.setString(3, velo);
			ps.setString(4, text(r, "mc", 16));
			ps.setString(5, text(r, "os", 48));
			ps.setString(6, text(r, "backend", 12));
			ps.setString(7, text(r, "gpu", 80));
			ps.setLong(8, num(r, "cores", 1, 512));
			ps.setLong(9, num(r, "ramGb", 1, 4096));
			ps.setLong(10, num(r, "heapMaxMb", 64, 1 << 20));
			ps.setLong(11, num(r, "mods", 0, 2000));
			ps.setLong(12, num(r, "renderDistance", 2, 64));
			ps.setLong(13, num(r, "launchMs", 1000, 600_000));
			ps.setLong(14, num(r, "fpsAvg", 1, 20_000));
			ps.setLong(15, num(r, "fpsLow", 0, 20_000));
			ps.setLong(16, num(r, "heapMb", 1, 1 << 20));
			ps.setLong(17, num(r, "seconds", 1, 3600));
			ps.setLong(18, num(r, "session", 1, 10));
			ps.setString(19, text(r, "cpu", 96));
			ps.setString(20, text(r, "gpuDriver", 160));
			ps.setString(21, list(r, "moduleList", 400, 48));
			ps.setString(22, list(r, "modList", 600, 96));
			Boolean capped = bool(r, "capped");
			ps.setObject(23, capped == null ? null : capped ? 1 : 0);
			ps.setLong(24, num(r, "fps1", 0, 20_000));
			ps.setLong(25, num(r, "fps01", 0, 20_000));
			ps.setString(26, text(r, "api", 24));
			Boolean capable = bool(r, "vkCapable");
			ps.setObject(27, capable == null ? null : capable ? 1 : 0);
			ps.setString(28, text(r, "limit", 8));
			ps.setString(29, extra(r));
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** One report row as {@link PerfInsights} reads it. */
	private static final String ROW = "SELECT ts, install, velo, backend, gpu, fps_avg, capped, fps1, fps01, api, vk_capable, limit_by, extra,"
			+ " module_list, mod_list, render_distance FROM perf WHERE ";

	/** The filters both views share; {@code args} gets the values in order, after the leading "ts >= ?". */
	private static String where(List<String> args, String velo, String mc, String os, String backend, String gpu) {
		StringBuilder where = new StringBuilder("ts >= ?");
		String[][] filters = {{"velo = ?", velo}, {"mc = ?", mc}, {"os LIKE ?", os == null || os.isBlank() ? null : os + "%"},
				{"backend = ?", backend}, {"gpu = ?", gpu}};
		for (String[] filter : filters) {
			if (filter[1] != null && !filter[1].isBlank()) {
				where.append(" AND ").append(filter[0]);
				args.add(filter[1]);
			}
		}
		return where.toString();
	}

	private List<PerfInsights.Row> rows(long since, String where, List<String> args) {
		List<PerfInsights.Row> out = new ArrayList<>();
		try (PreparedStatement ps = db.prepareStatement(ROW + where + " ORDER BY ts DESC LIMIT 20000")) {
			ps.setLong(1, since);
			for (int i = 0; i < args.size(); i++) {
				ps.setString(i + 2, args.get(i));
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					out.add(PerfInsights.Row.read(rs));
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
		return out;
	}

	/** "What costs FPS": {@link PerfInsights} over the filtered reports, plus the filters' choices. */
	synchronized Map<String, Object> detail(int days, String velo, String mc, String os, String backend, String gpu) {
		long since = System.currentTimeMillis() - days * 86_400_000L;
		List<String> args = new ArrayList<>();
		List<PerfInsights.Row> filtered = rows(since, where(args, velo, mc, os, backend, gpu), args);
		// "who could run Vulkan but doesn't" needs both backends, whatever the backend filter says
		List<String> apiArgs = new ArrayList<>();
		List<PerfInsights.Row> anyBackend = backend == null || backend.isBlank() ? filtered
				: rows(since, where(apiArgs, velo, mc, os, null, gpu), apiArgs);
		Map<String, Object> out = PerfInsights.of(filtered, anyBackend);
		List<String> versions = distinct("velo", since);
		versions.sort((a, b) -> compareVersions(b, a));
		out.put("veloVersions", versions);
		out.put("mcVersions", distinct("mc", since));
		out.put("backends", distinct("backend", since));
		out.put("gpus", distinct("gpu", since));
		return out;
	}

	/**
	 * Per Velo version (newest first): reports, installs and the medians, plus the filters' choices. FPS medians leave out
	 * sessions marked as capped (VSync, a reached FPS limit) unless asked; older reports don't say and count.
	 */
	synchronized Map<String, Object> overview(int days, String mc, String os, String backend, String gpu, boolean withCapped) {
		long since = System.currentTimeMillis() - days * 86_400_000L;
		List<String> args = new ArrayList<>();
		String where = where(args, null, mc, os, backend, gpu);
		Map<String, List<long[]>> byVersion = new LinkedHashMap<>();
		Map<String, java.util.Set<String>> installs = new LinkedHashMap<>();
		Map<String, Long> firstSeen = new LinkedHashMap<>();
		try (PreparedStatement ps = db.prepareStatement("SELECT velo, launch_ms, fps_avg, fps_low, heap_mb, install, ts, fps1, capped FROM perf WHERE " + where
				+ " ORDER BY ts")) {
			ps.setLong(1, since);
			for (int i = 0; i < args.size(); i++) {
				ps.setString(i + 2, args.get(i));
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					String v = rs.getString(1);
					boolean skip = !withCapped && rs.getInt(9) == 1;
					long fps1 = rs.getLong(8);
					fps1 = rs.wasNull() || skip ? -1 : fps1;
					byVersion.computeIfAbsent(v, k -> new ArrayList<>()).add(new long[] {rs.getLong(2), skip ? -1 : rs.getLong(3),
							skip ? -1 : rs.getLong(4), rs.getLong(5), fps1});
					installs.computeIfAbsent(v, k -> new java.util.HashSet<>()).add(String.valueOf(rs.getString(6)));
					firstSeen.putIfAbsent(v, rs.getLong(7));
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
		List<Map<String, Object>> versions = new ArrayList<>();
		for (var e : byVersion.entrySet()) {
			List<long[]> rows = e.getValue();
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("velo", e.getKey());
			row.put("reports", rows.size());
			row.put("installs", installs.get(e.getKey()).size());
			row.put("since", firstSeen.get(e.getKey()));
			row.put("launchMs", median(rows, 0));
			row.put("fpsAvg", median(rows, 1));
			row.put("fpsLow", median(rows, 2));
			row.put("heapMb", median(rows, 3));
			row.put("fps1", median(rows, 4));
			versions.add(row);
		}
		versions.sort((a, b) -> compareVersions((String) b.get("velo"), (String) a.get("velo")));
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("versions", versions);
		out.put("mcVersions", distinct("mc", since));
		out.put("oses", distinct("substr(os, 1, instr(os || ' ', ' ') - 1)", since));
		out.put("backends", distinct("backend", since));
		return out;
	}

	private List<String> distinct(String column, long since) {
		List<String> out = new ArrayList<>();
		try (PreparedStatement ps = db.prepareStatement("SELECT DISTINCT " + column + " FROM perf WHERE ts >= ? ORDER BY 1")) {
			ps.setLong(1, since);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					if (rs.getString(1) != null && !rs.getString(1).isBlank()) {
						out.add(rs.getString(1));
					}
				}
			}
		} catch (SQLException ignored) {
			// none
		}
		return out;
	}

	/** Median of column {@code i}, ignoring missing (-1) values; -1 when there's none. */
	private static long median(List<long[]> rows, int i) {
		long[] values = rows.stream().mapToLong(r -> r[i]).filter(v -> v >= 0).sorted().toArray();
		return values.length == 0 ? -1 : values[values.length / 2];
	}

	private static int compareVersions(String a, String b) {
		String[] x = a.split("\\.");
		String[] y = b.split("\\.");
		for (int i = 0; i < Math.max(x.length, y.length); i++) {
			int p = i < x.length ? Integer.parseInt(x[i]) : 0;
			int q = i < y.length ? Integer.parseInt(y[i]) : 0;
			if (p != q) {
				return Integer.compare(p, q);
			}
		}
		return 0;
	}
}

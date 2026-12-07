package net.veloclient.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Sums up performance reports for the owner panel: what the game thread spends its time on (by area, mod, Velo part and
 * method), whether PCs are CPU or GPU limited, smoothness and garbage collection, who could run Vulkan and doesn't (and
 * why), and which mods and Velo modules go along with low FPS. Every install counts once however many reports it sent.
 */
final class PerfInsights {

	/** A mod or module needs this many installs with it and without it to be compared. */
	private static final int MIN_GROUP = 5;

	record Row(long ts, String install, String velo, String backend, String gpu, long fps, boolean capped, long fps1, long fps01,
			String api, boolean vkCapable, String limit, JsonObject extra, Set<String> modules, Set<String> mods, long renderDistance) {

		static Row read(ResultSet rs) throws SQLException {
			JsonObject extra = new JsonObject();
			String json = rs.getString("extra");
			if (json != null) {
				try {
					extra = JsonParser.parseString(json).getAsJsonObject();
				} catch (RuntimeException ignored) {
					// a broken row counts without its details
				}
			}
			long fps1 = rs.getLong("fps1");
			fps1 = rs.wasNull() ? -1 : fps1;
			long fps01 = rs.getLong("fps01");
			fps01 = rs.wasNull() ? -1 : fps01;
			return new Row(rs.getLong("ts"), String.valueOf(rs.getString("install")), rs.getString("velo"), rs.getString("backend"),
					rs.getString("gpu"), rs.getLong("fps_avg"), rs.getInt("capped") == 1, fps1, fps01, rs.getString("api"),
					rs.getInt("vk_capable") == 1, rs.getString("limit_by"), extra, ids(rs.getString("module_list")),
					ids(rs.getString("mod_list")), rs.getLong("render_distance"));
		}

		private static Set<String> ids(String list) {
			Set<String> out = new HashSet<>();
			if (list != null) {
				for (String entry : list.split(",")) {
					int at = entry.indexOf('@');
					out.add(at > 0 ? entry.substring(0, at) : entry);
				}
			}
			return out;
		}
	}

	private PerfInsights() {
	}

	static Map<String, Object> of(List<Row> rows, List<Row> anyBackend) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("reports", rows.size());
		out.put("installs", rows.stream().map(Row::install).distinct().count());
		List<Row> sampled = rows.stream().filter(r -> r.extra().has("buckets")).toList();
		out.put("sampled", sampled.size());
		out.put("sampledInstalls", sampled.stream().map(Row::install).distinct().count());
		out.put("buckets", shares(sampled, "buckets", 16));
		out.put("modCost", shares(sampled, "modCost", 15));
		out.put("veloCost", shares(sampled, "veloCost", 15));
		out.put("hot", shares(sampled, "hot", 25));
		out.put("limits", countByInstall(sampled, Row::limit));
		out.put("smooth", smooth(rows));
		out.put("api", api(anyBackend));
		out.put("modsVsFps", compare(rows, Row::mods, Set.of("velo-client", "fabric-api")));
		out.put("modulesVsFps", compare(rows, Row::modules, Set.of()));
		return out;
	}

	private static Map<String, Integer> reportsPerInstall(List<Row> rows) {
		Map<String, Integer> out = new HashMap<>();
		rows.forEach(r -> out.merge(r.install(), 1, Integer::sum));
		return out;
	}

	/** [{name, share: average over all PCs, when: average over the PCs where it showed up, installs}] */
	private static List<Map<String, Object>> shares(List<Row> rows, String key, int top) {
		Map<String, Integer> weight = reportsPerInstall(rows);
		Map<String, Double> sums = new HashMap<>();
		Map<String, Double> seenWeight = new HashMap<>();
		Map<String, Set<String>> seen = new HashMap<>();
		for (Row r : rows) {
			if (!r.extra().has(key)) {
				continue;
			}
			double w = 1.0 / weight.get(r.install());
			for (var e : r.extra().getAsJsonArray(key)) {
				String name = e.getAsJsonArray().get(0).getAsString();
				sums.merge(name, e.getAsJsonArray().get(1).getAsDouble() * w, Double::sum);
				seenWeight.merge(name, w, Double::sum);
				seen.computeIfAbsent(name, k -> new HashSet<>()).add(r.install());
			}
		}
		int installs = Math.max(1, weight.size());
		return sums.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(top).map(e -> {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("name", e.getKey());
			row.put("share", round(e.getValue() / installs));
			row.put("when", round(e.getValue() / seenWeight.get(e.getKey())));
			row.put("installs", seen.get(e.getKey()).size());
			return row;
		}).toList();
	}

	private static double round(double v) {
		return Math.round(v * 10) / 10.0;
	}

	/** Installs by a value of their newest report that has one. */
	private static Map<String, Integer> countByInstall(List<Row> rows, java.util.function.Function<Row, String> value) {
		Map<String, Row> newest = newestPerInstall(rows.stream().filter(r -> value.apply(r) != null).toList());
		Map<String, Integer> out = new LinkedHashMap<>();
		newest.values().forEach(r -> out.merge(value.apply(r), 1, Integer::sum));
		return out;
	}

	private static Map<String, Row> newestPerInstall(List<Row> rows) {
		Map<String, Row> out = new HashMap<>();
		rows.forEach(r -> out.merge(r.install(), r, (a, b) -> a.ts() >= b.ts() ? a : b));
		return out;
	}

	private static Map<String, Object> smooth(List<Row> rows) {
		List<Row> open = rows.stream().filter(r -> !r.capped() && r.fps1() >= 0).toList();
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("reports", open.size());
		out.put("cappedReports", rows.stream().filter(Row::capped).count());
		out.put("fps", median(open.stream().map(r -> (double) r.fps()).toList()));
		out.put("fps1", median(open.stream().map(r -> (double) r.fps1()).toList()));
		out.put("fps01", median(open.stream().map(r -> (double) r.fps01()).toList()));
		out.put("slowPerMin", median(open.stream().filter(r -> number(r, "measuredS") > 0)
				.map(r -> number(r, "slow33") * 60 / number(r, "measuredS")).toList()));
		Map<String, List<Row>> byGc = new LinkedHashMap<>();
		rows.stream().filter(r -> r.extra().has("gc") && number(r, "measuredS") > 0)
				.forEach(r -> byGc.computeIfAbsent(r.extra().get("gc").getAsString(), k -> new ArrayList<>()).add(r));
		List<Map<String, Object>> gc = new ArrayList<>();
		byGc.forEach((type, list) -> {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("type", type);
			row.put("reports", list.size());
			row.put("msPerMin", median(list.stream().map(r -> number(r, "gcMs") * 60 / number(r, "measuredS")).toList()));
			row.put("maxMs", median(list.stream().map(r -> number(r, "gcMaxMs")).toList()));
			gc.add(row);
		});
		out.put("gc", gc);
		return out;
	}

	private static double number(Row r, String key) {
		return r.extra().has(key) ? r.extra().get(key).getAsDouble() : 0;
	}

	/** Median rounded to a tenth, -1 when there is nothing. */
	private static double median(List<Double> values) {
		double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
		if (sorted.length == 0) {
			return -1;
		}
		int middle = sorted.length / 2;
		return round(sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2);
	}

	/** Installs whose graphics card runs Vulkan well: how many are still on OpenGL, and why. */
	private static Map<String, Object> api(List<Row> rows) {
		var capable = newestPerInstall(rows.stream().filter(r -> r.api() != null).toList()).values().stream().filter(Row::vkCapable).toList();
		var openGl = capable.stream().filter(r -> "opengl".equals(r.backend())).toList();
		Map<String, Integer> reasons = new LinkedHashMap<>();
		Map<String, Integer> blockers = new LinkedHashMap<>();
		openGl.forEach(r -> {
			reasons.merge(r.api(), 1, Integer::sum);
			if (r.extra().has("apiBlocker")) {
				blockers.merge(r.extra().get("apiBlocker").getAsString(), 1, Integer::sum);
			}
		});
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("capable", capable.size());
		out.put("openGl", openGl.size());
		out.put("reasons", reasons);
		out.put("blockers", blockers);
		return out;
	}

	/**
	 * Which ids go along with low FPS: each uncapped install's FPS relative to the median of installs with the same
	 * graphics card (all installs where fewer than four share it), then the median with the id against without it.
	 * A correlation, not proof: people with many mods may have other things in common too.
	 */
	private static List<Map<String, Object>> compare(List<Row> rows, java.util.function.Function<Row, Set<String>> ids, Set<String> skip) {
		var installs = newestPerInstall(rows.stream().filter(r -> !r.capped() && r.fps() > 0 && !ids.apply(r).isEmpty()).toList()).values();
		if (installs.size() < MIN_GROUP * 2) {
			return List.of();
		}
		double overall = median(installs.stream().map(r -> (double) r.fps()).toList());
		Map<String, List<Double>> byGpu = new HashMap<>();
		installs.forEach(r -> byGpu.computeIfAbsent(String.valueOf(r.gpu()), k -> new ArrayList<>()).add((double) r.fps()));
		Map<String, Double> gpuMedian = new HashMap<>();
		byGpu.forEach((gpu, list) -> gpuMedian.put(gpu, list.size() >= 4 ? median(list) : overall));
		Map<String, List<Double>> with = new HashMap<>();
		List<Map.Entry<Set<String>, Double>> all = new ArrayList<>();
		for (Row r : installs) {
			double relative = r.fps() * 100 / gpuMedian.get(String.valueOf(r.gpu()));
			all.add(Map.entry(ids.apply(r), relative));
			ids.apply(r).forEach(id -> with.computeIfAbsent(id, k -> new ArrayList<>()).add(relative));
		}
		List<Map<String, Object>> out = new ArrayList<>();
		with.forEach((id, list) -> {
			if (skip.contains(id) || list.size() < MIN_GROUP || all.size() - list.size() < MIN_GROUP) {
				return;
			}
			double on = median(list);
			double off = median(all.stream().filter(e -> !e.getKey().contains(id)).map(Map.Entry::getValue).toList());
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", id);
			row.put("with", list.size());
			row.put("without", all.size() - list.size());
			row.put("diff", off > 0 ? Math.round((on / off - 1) * 100) : 0);
			out.add(row);
		});
		out.sort((a, b) -> Long.compare((Long) a.get("diff"), (Long) b.get("diff")));
		return out.size() > 15 ? new ArrayList<>(out.subList(0, 15)) : out;
	}
}

package net.veloclient.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

/**
 * One-off seed for the Countries page: streams the API's nginx access log(s) and counts, per day, the unique client
 * addresses that look like Velo apps (Java HTTP client / Velo launcher user agents on {@code /v1/} routes), resolved to
 * a country. Stored as estimates ({@code country_estimates}) - an address isn't a player (NAT, changing addresses,
 * launcher + game on one connection), so the panel marks these days "estimated". Addresses stay in memory only and are
 * never printed or written.
 *
 * <pre>
 *   java -cp velo-server.jar net.veloclient.server.CountryBackfill [--days 14] [--data /opt/velo/server/data] access.log [more.log(.gz) ...]
 * </pre>
 */
public final class CountryBackfill {

	/** Hosts that forward other people's requests (their own address would land in one country). */
	static final Set<String> FORWARDERS = Set.of("45.92.216.58", "62.129.150.119", "127.0.0.1", "::1");

	private static final Map<String, Integer> MONTHS = Map.ofEntries(Map.entry("Jan", 1), Map.entry("Feb", 2), Map.entry("Mar", 3),
			Map.entry("Apr", 4), Map.entry("May", 5), Map.entry("Jun", 6), Map.entry("Jul", 7), Map.entry("Aug", 8), Map.entry("Sep", 9),
			Map.entry("Oct", 10), Map.entry("Nov", 11), Map.entry("Dec", 12));

	private CountryBackfill() {
	}

	/** A counted request: {@code [ip, yyyy-mm-dd]}, or null when the line isn't a Velo app request. */
	static String[] parse(String line) {
		int sp = line.indexOf(' ');
		int lb = line.indexOf('[', sp);
		int q1 = line.indexOf('"', lb);
		if (sp <= 0 || lb < 0 || q1 < 0 || lb + 12 > line.length()) {
			return null;
		}
		String ip = line.substring(0, sp);
		if (FORWARDERS.contains(ip)) {
			return null;
		}
		// [05/Dec/2026:20:16:22 +0000]
		String date = line.substring(lb + 1, lb + 12);
		Integer month = MONTHS.get(date.substring(3, 6));
		if (month == null || date.charAt(2) != '/' || date.charAt(6) != '/') {
			return null;
		}
		int q2 = line.indexOf('"', q1 + 1);
		if (q2 < 0) {
			return null;
		}
		String request = line.substring(q1 + 1, q2);
		int path = request.indexOf(' ');
		if (path < 0 || !request.startsWith("/v1/", path + 1)) {
			return null;
		}
		// status
		int st = q2 + 2;
		if (st + 3 > line.length() || line.charAt(st) == '5' || line.charAt(st) == '4' && line.charAt(st + 1) == '0' && line.charAt(st + 2) == '4') {
			return null;
		}
		// user agent = the last quoted field
		int uaEnd = line.lastIndexOf('"');
		int uaStart = uaEnd <= 0 ? -1 : line.lastIndexOf('"', uaEnd - 1);
		if (uaStart < 0 || uaStart <= q2) {
			return null;
		}
		String ua = line.substring(uaStart + 1, uaEnd);
		if (!(ua.startsWith("Java-http-client/") || ua.startsWith("VeloClient"))) {
			return null;
		}
		try {
			String day = LocalDate.of(Integer.parseInt(date.substring(7, 11)), month, Integer.parseInt(date.substring(0, 2))).toString();
			return new String[] {ip, day};
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Unique addresses per day (from {@code fromDay} on) in these logs. */
	static Map<String, Set<String>> scan(List<Path> logs, String fromDay) throws IOException {
		Map<String, Set<String>> byDay = new TreeMap<>();
		for (Path log : logs) {
			try (InputStream raw = Files.newInputStream(log);
					InputStream in = log.toString().endsWith(".gz") ? new GZIPInputStream(raw, 1 << 16) : raw;
					BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 20)) {
				String line;
				while ((line = reader.readLine()) != null) {
					String[] hit = parse(line);
					if (hit != null && hit[1].compareTo(fromDay) >= 0) {
						byDay.computeIfAbsent(hit[1], k -> new HashSet<>()).add(hit[0]);
					}
				}
			}
		}
		return byDay;
	}

	/** day -> country -> unique addresses. */
	static Map<String, Map<String, Integer>> countries(Map<String, Set<String>> byDay, GeoIpCountry geo) {
		Map<String, Map<String, Integer>> out = new TreeMap<>();
		byDay.forEach((day, ips) -> {
			Map<String, Integer> counts = new HashMap<>();
			for (String ip : ips) {
				String cc = geo.country(ip);
				counts.merge(cc == null ? StatsService.UNKNOWN_COUNTRY : cc, 1, Integer::sum);
			}
			out.put(day, counts);
		});
		return out;
	}

	public static void main(String[] args) throws Exception {
		int days = 14;
		Path data = Path.of(System.getenv().getOrDefault("VELO_DATA_DIR", "data"));
		List<Path> logs = new ArrayList<>();
		for (int i = 0; i < args.length; i++) {
			switch (args[i]) {
				case "--days" -> days = Integer.parseInt(args[++i]);
				case "--data" -> data = Path.of(args[++i]);
				default -> logs.add(Path.of(args[i]));
			}
		}
		if (logs.isEmpty()) {
			System.err.println("usage: CountryBackfill [--days 14] [--data dir] access.log [...]");
			System.exit(2);
		}
		GeoIpCountry geo = new GeoIpCountry(data);
		geo.refresh();
		if (!geo.loaded()) {
			System.err.println("No country table in " + data.resolve("geoip") + " and the download failed");
			System.exit(1);
		}
		String from = LocalDate.now(ZoneOffset.UTC).minusDays(days).toString();
		long t0 = System.currentTimeMillis();
		Map<String, Map<String, Integer>> result = countries(scan(logs, from), geo);
		StatsService stats = new StatsService(data);
		stats.storeEstimates(result);
		stats.close();
		Map<String, Integer> total = new TreeMap<>();
		result.forEach((day, counts) -> {
			int sum = counts.values().stream().mapToInt(Integer::intValue).sum();
			System.out.println(day + "  " + sum + " addresses, " + counts.size() + " countries");
			counts.forEach((cc, n) -> total.merge(cc, n, Integer::sum));
		});
		int all = total.values().stream().mapToInt(Integer::intValue).sum();
		System.out.println("Top countries (address-days, " + result.size() + " days, " + (System.currentTimeMillis() - t0) / 1000 + " s):");
		total.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(25)
				.forEach(e -> System.out.printf("  %s %7d  %5.1f %%%n", e.getKey(), e.getValue(), 100.0 * e.getValue() / Math.max(1, all)));
	}
}

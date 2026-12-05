package net.veloclient.server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class CountryStatsTest {

	@TempDir
	Path dir;

	private static final String CSV = """
			0.0.0.0,0.255.255.255,ZZ
			1.0.0.0,1.0.0.255,AU
			10.0.0.0,10.255.255.255,ZZ
			81.0.0.0,81.255.255.255,DE
			"8.8.8.0","8.8.8.255","US"
			200.0.0.0,200.0.0.255,BR
			255.255.255.0,255.255.255.255,JP
			2001:db8::,2001:db8:ffff:ffff:ffff:ffff:ffff:ffff,NL
			2a00::,2a00:ffff:ffff:ffff:ffff:ffff:ffff:ffff,FR
			ffff:ffff::,ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff,SE
			""";

	private static GeoIpCountry geo() throws Exception {
		return new GeoIpCountry(GeoIpCountry.parse(new ByteArrayInputStream(CSV.getBytes(StandardCharsets.US_ASCII))));
	}

	@Test
	void looksUpIpv4AndIpv6Ranges() throws Exception {
		GeoIpCountry g = geo();
		assertEquals("AU", g.country("1.0.0.0"));
		assertEquals("AU", g.country("1.0.0.255"));
		assertNull(g.country("1.0.1.0"), "gap between ranges");
		assertEquals("DE", g.country("81.10.20.30"));
		assertEquals("US", g.country("8.8.8.8"), "quoted CSV fields");
		assertEquals("BR", g.country("200.0.0.7"));
		assertEquals("JP", g.country("255.255.255.255"), "unsigned top of the IPv4 space");
		assertNull(g.country("10.1.2.3"), "ZZ = unknown");
		assertEquals("DE", g.country("::ffff:81.1.1.1"), "IPv4-mapped IPv6");
		assertEquals("NL", g.country("2001:db8::1"));
		assertEquals("FR", g.country("2a00:1450:4001::200e"));
		assertEquals("SE", g.country("ffff:ffff:1::"), "unsigned top of the IPv6 space");
		assertNull(g.country("2a01::1"));
		assertNull(g.country("not-an-ip"));
		assertNull(g.country("example.com"), "never resolves names");
		assertNull(g.country("1.2.3"));
		assertNull(g.country("1.2.3.256"));
		assertNull(g.country(null));
	}

	@Test
	void readsTheGzippedFileFromTheDataDir() throws Exception {
		Path file = dir.resolve("geoip").resolve(GeoIpCountry.FILE_NAME);
		Files.createDirectories(file.getParent());
		try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
			out.write(CSV.getBytes(StandardCharsets.US_ASCII));
		}
		GeoIpCountry g = new GeoIpCountry(dir);
		assertFalse(g.loaded());
		g.loadLocal();
		assertTrue(g.loaded());
		assertEquals("BR", g.country("200.0.0.1"));
	}

	@Test
	@SuppressWarnings("unchecked")
	void countsEachPlayerOncePerDayAndAppEvenAcrossRestarts() throws Exception {
		StatsService stats = new StatsService(dir);
		stats.geo(geo());
		stats.signedIn("a", "Alice", "launcher", "81.0.0.1");
		stats.active("a", "launcher", "81.0.0.1");
		stats.signedIn("a", "Alice", "game", "81.0.0.1");
		stats.signedIn("b", "Bob", "game", "8.8.8.8");
		stats.active("c", "web", "2001:db8::5"); // website visit, no players row
		stats.active("d", "game", "10.0.0.1"); // private address -> unknown
		stats.close();

		// A restart forgets the in-memory "seen today" set: the active_days rows still dedupe.
		StatsService again = new StatsService(dir);
		again.geo(geo());
		again.active("a", "game", "81.0.0.1");
		again.active("a", "launcher", "81.0.0.1");
		again.active("b", "game", "8.8.8.8");

		Map<String, Map<String, Object>> byCountry = byCountry(again.countries());
		Map<String, Object> de = byCountry.get("DE");
		assertEquals(1L, de.get("today"), "Alice counted once in any app");
		assertEquals(1L, de.get("game30"));
		assertEquals(1L, de.get("launcher30"));
		assertEquals(1L, de.get("new30"), "first seen today = new");
		assertEquals(1L, byCountry.get("US").get("today"));
		assertEquals(1L, byCountry.get("NL").get("web30"));
		assertEquals(0L, byCountry.get("NL").get("new30"), "web visitors without a Velo sign-in aren't new players");
		assertEquals(1L, byCountry.get(StatsService.UNKNOWN_COUNTRY).get("today"));

		// No address, no uuid in the country tables.
		try (var c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("stats.db"));
				ResultSet rs = c.createStatement().executeQuery("SELECT * FROM country_days")) {
			int cols = rs.getMetaData().getColumnCount();
			while (rs.next()) {
				for (int i = 1; i <= cols; i++) {
					String v = String.valueOf(rs.getObject(i));
					assertFalse(v.contains("81.0") || v.contains("8.8.8") || v.equals("a") || v.equals("b"), v);
				}
			}
		}

		// Existing overview numbers don't count website-only visits.
		assertEquals(3L, again.activeToday());
		again.close();
	}

	@Test
	@SuppressWarnings("unchecked")
	void returningPlayersAreNotNew() throws Exception {
		StatsService stats = new StatsService(dir);
		stats.signedIn("old", "Old", "game", null); // before GeoIP: no country counted
		try (var c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("stats.db"))) {
			c.createStatement().executeUpdate("UPDATE players SET first_seen = 1000 WHERE uuid = 'old'");
			c.createStatement().executeUpdate("DELETE FROM active_days");
		}
		stats.close();
		StatsService again = new StatsService(dir);
		again.geo(geo());
		again.active("old", "game", "200.0.0.1");
		Map<String, Object> br = byCountry(again.countries()).get("BR");
		assertEquals(1L, br.get("today"));
		assertEquals(0L, br.get("new30"));
		again.close();
	}

	@Test
	@SuppressWarnings("unchecked")
	void onlineSnapshotBucketsLiveSessionsByCountry() throws Exception {
		StatsService stats = new StatsService(dir);
		stats.geo(geo());
		stats.active("a", "game", "81.0.0.1");
		stats.active("b", "launcher", "81.0.0.2");
		stats.active("c", "game", "200.0.0.1");
		stats.sampleCountries(List.of(new String[] {"a", "game"}, new String[] {"b", "launcher"}, new String[] {"c", "game"},
				new String[] {"zz", "game"}));
		Map<String, Map<String, Object>> byCountry = byCountry(stats.countries());
		assertEquals(2L, byCountry.get("DE").get("online"));
		assertEquals(1L, byCountry.get("DE").get("onlineGame"));
		assertEquals(1L, byCountry.get("BR").get("online"));
		assertEquals(1L, byCountry.get(StatsService.UNKNOWN_COUNTRY).get("online"), "session seen before the table loaded");
		stats.close();
	}

	@Test
	@SuppressWarnings("unchecked")
	void estimatesFillOnlyDaysWithoutLiveCounts() throws Exception {
		StatsService stats = new StatsService(dir);
		stats.geo(geo());
		String today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
		String yesterday = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1).toString();
		stats.storeEstimates(Map.of(yesterday, Map.of("DE", 40, "US", 10), today, Map.of("DE", 99)));
		stats.active("a", "game", "81.0.0.1");
		stats.active("b", "game", "200.0.0.1");
		Map<String, Object> out = stats.countries();
		assertEquals(List.of(yesterday, today), out.get("estimatedDays"), "the estimate saw more today (counting started mid-day)");
		assertEquals(today, out.get("liveSince"));
		Map<String, Map<String, Object>> byCountry = byCountry(out);
		assertEquals(99L, byCountry.get("DE").get("today"));
		assertEquals(139L, byCountry.get("DE").get("d7"));
		assertNull(byCountry.get("BR"), "one source per day, never both");

		stats.storeEstimates(Map.of(today, Map.of("US", 1)));
		out = stats.countries();
		assertEquals(List.of(yesterday), out.get("estimatedDays"));
		byCountry = byCountry(out);
		assertEquals(1L, byCountry.get("DE").get("today"), "live beats a smaller estimate on the same day");
		assertEquals(1L, byCountry.get("BR").get("today"));
		assertEquals(0L, byCountry.get("US").get("today"));
		assertEquals(41L, byCountry.get("DE").get("d7"));
		assertEquals(40L, byCountry.get("DE").get("est30"));
		assertEquals(10L, byCountry.get("US").get("d30"));
		stats.close();
	}

	@Test
	void backfillParsesOnlyVeloAppRequests() throws Exception {
		String ok = "81.2.3.4 - - [05/Dec/2026:20:16:22 +0000] \"GET /v1/online?since=1 HTTP/1.1\" 200 95 \"-\" \"Java-http-client/25.0.1\"";
		assertArrayEquals(new String[] {"81.2.3.4", "2026-12-05"}, CountryBackfill.parse(ok));
		assertArrayEquals(new String[] {"2a00::1", "2026-11-21"},
				CountryBackfill.parse("2a00::1 - - [21/Nov/2026:00:00:01 +0000] \"POST /v1/session/heartbeat HTTP/1.1\" 200 12 \"-\" \"VeloClientLauncher/1.6.2\""));
		assertNull(CountryBackfill.parse(ok.replace("Java-http-client/25.0.1", "Mozilla/5.0 (X11; Linux)")), "browsers");
		assertNull(CountryBackfill.parse(ok.replace("Java-http-client/25.0.1", "curl/8.5")), "curl");
		assertNull(CountryBackfill.parse(ok.replace("/v1/online", "/robots.txt")), "not the API");
		assertNull(CountryBackfill.parse(ok.replace("\" 200 ", "\" 502 ")), "server errors");
		assertNull(CountryBackfill.parse(ok.replace("81.2.3.4", "45.92.216.58")), "forwarders");
		assertNull(CountryBackfill.parse(ok.replace("81.2.3.4", "62.129.150.119")), "forwarders");
		assertNull(CountryBackfill.parse("garbage"));
		assertNull(CountryBackfill.parse(""));

		Path log = dir.resolve("access.log");
		Files.writeString(log, String.join("\n", ok, ok, ok.replace("81.2.3.4", "8.8.8.8"), ok.replace("81.2.3.4", "81.9.9.9"),
				ok.replace("05/Dec", "01/Dec").replace("81.2.3.4", "200.0.0.1"), ok.replace("05/Dec", "01/Oct")) + "\n");
		Map<String, Set<String>> byDay = CountryBackfill.scan(List.of(log), "2026-11-01");
		assertEquals(Set.of("2026-12-01", "2026-12-05"), byDay.keySet(), "old days skipped");
		Map<String, Map<String, Integer>> counts = CountryBackfill.countries(byDay, geo());
		assertEquals(Map.of("DE", 2, "US", 1), counts.get("2026-12-05"), "unique addresses per day");
		assertEquals(Map.of("BR", 1), counts.get("2026-12-01"));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Map<String, Object>> byCountry(Map<String, Object> out) {
		Map<String, Map<String, Object>> m = new java.util.HashMap<>();
		for (Map<String, Object> row : (List<Map<String, Object>>) out.get("countries")) {
			m.put((String) row.get("country"), row);
		}
		return m;
	}
}

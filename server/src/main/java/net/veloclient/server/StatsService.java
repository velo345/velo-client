package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Usage numbers for the owner panel, in their own SQLite file ({@code stats.db}): every player who ever signed in
 * (the closest thing to "installs" - the client has no anonymous install ping), who was active on which day and in
 * which app, and the online count sampled every five minutes. Sessions themselves stay in memory
 * ({@link SessionRegistry}); this only keeps counts and first/last-seen times.
 *
 * <p>On first start it backfills from what the server already had: {@code social.json} (everyone who signed in),
 * the store wallets and the rewards' per-day play time ({@code daily} in {@code store.db}).
 */
final class StatsService {

	private static final long SAMPLE_INTERVAL_MILLIS = 5 * 60_000L;

	private final Connection connection;
	/** "day/uuid/kind" already written today - heartbeats come every 45 s, the row only needs writing once a day. */
	private final Set<String> activeToday = ConcurrentHashMap.newKeySet();
	private volatile String activeDay = today();
	/** Country lookup for the Countries page (null = off). */
	private volatile GeoIpCountry geo;
	/**
	 * uuid -> country of its latest session, in memory only (never written): lets the five-minute sample count who is
	 * online where. Entries go once the uuid has no live session at a sample.
	 */
	private final Map<String, String> liveCountry = new ConcurrentHashMap<>();

	StatsService(Path dataDir) throws SQLException {
		connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("stats.db").toAbsolutePath());
		try (Statement st = connection.createStatement()) {
			st.execute("PRAGMA journal_mode=WAL");
			st.execute("PRAGMA busy_timeout=10000");
			st.execute("""
					CREATE TABLE IF NOT EXISTS players (
						uuid TEXT PRIMARY KEY,
						username TEXT,
						first_seen INTEGER NOT NULL,
						last_seen INTEGER NOT NULL,
						first_kind TEXT,
						game INTEGER NOT NULL DEFAULT 0,
						launcher INTEGER NOT NULL DEFAULT 0,
						logins INTEGER NOT NULL DEFAULT 0)""");
			st.execute("""
					CREATE TABLE IF NOT EXISTS active_days (
						day TEXT NOT NULL,
						uuid TEXT NOT NULL,
						kind TEXT NOT NULL,
						PRIMARY KEY (day, uuid, kind))""");
			st.execute("""
					CREATE TABLE IF NOT EXISTS online_samples (
						ts INTEGER PRIMARY KEY,
						game INTEGER NOT NULL,
						launcher INTEGER NOT NULL,
						web INTEGER NOT NULL)""");
			st.execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)");
			// Countries (owner panel): counts only - no address, no uuid. app = game / launcher / web / all (any app).
			st.execute("""
					CREATE TABLE IF NOT EXISTS country_days (
						day TEXT NOT NULL,
						country TEXT NOT NULL,
						app TEXT NOT NULL,
						players INTEGER NOT NULL DEFAULT 0,
						new_players INTEGER NOT NULL DEFAULT 0,
						PRIMARY KEY (day, country, app))""");
			st.execute("""
					CREATE TABLE IF NOT EXISTS online_countries (
						ts INTEGER NOT NULL,
						country TEXT NOT NULL,
						game INTEGER NOT NULL,
						launcher INTEGER NOT NULL,
						web INTEGER NOT NULL,
						PRIMARY KEY (ts, country))""");
			// Days before live counting started, estimated once from the nginx logs (unique addresses per day, see
			// CountryBackfill) - counts only.
			st.execute("""
					CREATE TABLE IF NOT EXISTS country_estimates (
						day TEXT NOT NULL,
						country TEXT NOT NULL,
						players INTEGER NOT NULL,
						PRIMARY KEY (day, country))""");
		}
		backfill(dataDir);
	}

	private static String today() {
		return LocalDate.now(ZoneOffset.UTC).toString();
	}

	/** Every account whose first sign-in is at or after {@code from}: {uuid, username, firstSeen}. */
	synchronized List<String[]> accountsSince(long from) {
		List<String[]> out = new ArrayList<>();
		try (PreparedStatement ps = connection.prepareStatement("SELECT uuid, username, first_seen FROM players WHERE first_seen >= ? ORDER BY first_seen")) {
			ps.setLong(1, from);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					out.add(new String[] {rs.getString(1), rs.getString(2), String.valueOf(rs.getLong(3))});
				}
			}
		} catch (SQLException e) {
			System.out.println("[stats] account list failed: " + e.getMessage());
		}
		return out;
	}

	/** When this account first signed in to Velo (0 if unknown). */
	synchronized long firstSeen(String uuid) {
		try (PreparedStatement ps = connection.prepareStatement("SELECT first_seen FROM players WHERE uuid = ?")) {
			ps.setString(1, uuid);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? rs.getLong(1) : 0;
			}
		} catch (SQLException e) {
			return 0;
		}
	}

	/** A verified sign-in (game, launcher or web). */
	synchronized void signedIn(String uuid, String username, String kind) {
		signedIn(uuid, username, kind, null);
	}

	/** A verified sign-in from {@code ip} (only turned into a country, see {@link #active(String, String, String)}). */
	synchronized void signedIn(String uuid, String username, String kind, String ip) {
		long now = System.currentTimeMillis();
		String column = SessionRegistry.KIND_LAUNCHER.equals(kind) ? "launcher" : SessionRegistry.KIND_GAME.equals(kind) ? "game" : null;
		try (PreparedStatement ps = connection.prepareStatement(
				"INSERT INTO players(uuid, username, first_seen, last_seen, first_kind, game, launcher, logins) VALUES(?, ?, ?, ?, ?, ?, ?, 1) "
						+ "ON CONFLICT(uuid) DO UPDATE SET username = excluded.username, last_seen = excluded.last_seen, logins = logins + 1"
						+ (column == null ? "" : ", " + column + " = 1"))) {
			ps.setString(1, uuid);
			ps.setString(2, username);
			ps.setLong(3, now);
			ps.setLong(4, now);
			ps.setString(5, kind);
			ps.setInt(6, "game".equals(column) ? 1 : 0);
			ps.setInt(7, "launcher".equals(column) ? 1 : 0);
			ps.executeUpdate();
		} catch (SQLException e) {
			System.out.println("[stats] sign-in not recorded: " + e.getMessage());
		}
		active(uuid, kind, ip);
	}

	void geo(GeoIpCountry geo) {
		this.geo = geo;
	}

	/** A heartbeat: marks the player active today in that app (written once per day). */
	void active(String uuid, String kind) {
		active(uuid, kind, null);
	}

	/**
	 * A heartbeat / sign-in from {@code ip}: marks the player active today in that app (written once per day). The address
	 * is only turned into a country code here and then dropped. The first time a player shows up in an app on a day,
	 * that country's count for the day goes up by one - the {@code active_days} row is the dedupe, so a restart never
	 * counts anyone twice.
	 */
	void active(String uuid, String kind, String ip) {
		String day = today();
		if (!day.equals(activeDay)) {
			activeDay = day;
			activeToday.clear();
		}
		if (!activeToday.add(day + "/" + uuid + "/" + kind)) {
			return;
		}
		GeoIpCountry g = geo;
		String country = g == null || ip == null ? null : g.country(ip);
		if (country != null) {
			liveCountry.put(uuid, country);
		}
		synchronized (this) {
			try (PreparedStatement ps = connection.prepareStatement("INSERT OR IGNORE INTO active_days(day, uuid, kind) VALUES(?, ?, ?)");
					PreparedStatement seen = connection.prepareStatement("UPDATE players SET last_seen = ? WHERE uuid = ?")) {
				ps.setString(1, day);
				ps.setString(2, uuid);
				ps.setString(3, kind);
				boolean firstInApp = ps.executeUpdate() == 1;
				seen.setLong(1, System.currentTimeMillis());
				seen.setString(2, uuid);
				seen.executeUpdate();
				if (firstInApp && g != null && g.loaded()) {
					countCountry(day, uuid, kind, country == null ? UNKNOWN_COUNTRY : country);
				}
			} catch (SQLException e) {
				System.out.println("[stats] activity not recorded: " + e.getMessage());
			}
		}
	}

	/** Country code stored when the address isn't in the table (private network, brand-new range). */
	static final String UNKNOWN_COUNTRY = "XX";

	private void countCountry(String day, String uuid, String kind, String country) throws SQLException {
		long dayStart = LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		boolean isNew;
		boolean firstToday;
		try (PreparedStatement ps = connection.prepareStatement("SELECT first_seen FROM players WHERE uuid = ?")) {
			ps.setString(1, uuid);
			try (ResultSet rs = ps.executeQuery()) {
				isNew = rs.next() && rs.getLong(1) >= dayStart;
			}
		}
		try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM active_days WHERE day = ? AND uuid = ?")) {
			ps.setString(1, day);
			ps.setString(2, uuid);
			try (ResultSet rs = ps.executeQuery()) {
				firstToday = rs.next() && rs.getLong(1) == 1;
			}
		}
		try (PreparedStatement ps = connection.prepareStatement("INSERT INTO country_days(day, country, app, players, new_players) VALUES(?, ?, ?, 1, ?) "
				+ "ON CONFLICT(day, country, app) DO UPDATE SET players = players + 1, new_players = new_players + excluded.new_players")) {
			ps.setString(1, day);
			ps.setString(2, country);
			ps.setString(3, kind);
			ps.setInt(4, isNew ? 1 : 0);
			ps.executeUpdate();
			if (firstToday) {
				ps.setString(3, "all");
				ps.executeUpdate();
			}
		}
	}

	/** Called every five minutes with the live sessions (uuid, kind): online sessions per country. */
	synchronized void sampleCountries(List<String[]> live) {
		GeoIpCountry g = geo;
		if (g == null || !g.loaded()) {
			return;
		}
		long ts = System.currentTimeMillis() / SAMPLE_INTERVAL_MILLIS * SAMPLE_INTERVAL_MILLIS;
		Map<String, int[]> byCountry = new LinkedHashMap<>();
		Set<String> uuids = new java.util.HashSet<>();
		for (String[] s : live) {
			uuids.add(s[0]);
			int[] c = byCountry.computeIfAbsent(liveCountry.getOrDefault(s[0], UNKNOWN_COUNTRY), k -> new int[3]);
			c[SessionRegistry.KIND_GAME.equals(s[1]) ? 0 : SessionRegistry.KIND_LAUNCHER.equals(s[1]) ? 1 : 2]++;
		}
		liveCountry.keySet().retainAll(uuids);
		try (PreparedStatement ps = connection.prepareStatement("INSERT OR REPLACE INTO online_countries(ts, country, game, launcher, web) VALUES(?, ?, ?, ?, ?)");
				PreparedStatement prune = connection.prepareStatement("DELETE FROM online_countries WHERE ts < ?")) {
			for (Map.Entry<String, int[]> e : byCountry.entrySet()) {
				ps.setLong(1, ts);
				ps.setString(2, e.getKey());
				ps.setInt(3, e.getValue()[0]);
				ps.setInt(4, e.getValue()[1]);
				ps.setInt(5, e.getValue()[2]);
				ps.executeUpdate();
			}
			prune.setLong(1, ts - 35L * 86_400_000L);
			prune.executeUpdate();
		} catch (SQLException e) {
			System.out.println("[stats] country sample not recorded: " + e.getMessage());
		}
	}

	private static final List<String> COUNTRY_KEYS = List.of("today", "d7", "d30", "all", "new30", "game30", "launcher30", "web30", "est30", "estAll",
			"online", "onlineGame", "onlineLauncher", "onlineWeb", "peakOnline7d");

	/**
	 * The Countries page: per country the unique players today and player-days (sum of each day's unique players) over
	 * 7 / 30 days and since counting began, the 30-day split by app and new players, and the latest online sample. Days
	 * without live counts use the one-off estimate from the nginx logs (flagged as such).
	 */
	synchronized Map<String, Object> countries() throws SQLException {
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		String t = today.toString();
		String d7 = today.minusDays(6).toString();
		String d30 = today.minusDays(29).toString();
		Map<String, Map<String, Long>> rows = new java.util.TreeMap<>();
		java.util.function.Function<String, Map<String, Long>> row = cc -> rows.computeIfAbsent(cc, k -> {
			Map<String, Long> r = new LinkedHashMap<>();
			COUNTRY_KEYS.forEach(key -> r.put(key, 0L));
			return r;
		});
		Set<String> liveDays = new java.util.TreeSet<>();
		Set<String> countedDays = new java.util.TreeSet<>();
		List<String> estimatedDays = new ArrayList<>();
		try (Statement st = connection.createStatement()) {
			// Per day one source: the live counts, unless the log estimate saw more (the day counting started on only
			// counts players who hadn't shown up yet that day).
			Map<String, Long> liveTotal = new java.util.HashMap<>();
			Map<String, Long> estTotal = new java.util.HashMap<>();
			try (ResultSet rs = st.executeQuery("SELECT day, SUM(players) FROM country_days WHERE app = 'all' GROUP BY day")) {
				while (rs.next()) {
					liveTotal.put(rs.getString(1), rs.getLong(2));
					countedDays.add(rs.getString(1));
				}
			}
			try (ResultSet rs = st.executeQuery("SELECT day, SUM(players) FROM country_estimates GROUP BY day")) {
				while (rs.next()) {
					estTotal.put(rs.getString(1), rs.getLong(2));
				}
			}
			liveTotal.forEach((day, n) -> {
				if (n >= estTotal.getOrDefault(day, 0L)) {
					liveDays.add(day);
				}
			});
			try (ResultSet rs = st.executeQuery("SELECT day, country, app, players, new_players FROM country_days")) {
				while (rs.next()) {
					String day = rs.getString(1);
					if (!liveDays.contains(day)) {
						continue; // the estimate wins this day
					}
					String app = rs.getString(3);
					long players = rs.getLong(4);
					Map<String, Long> r = row.apply(rs.getString(2));
					boolean in30 = day.compareTo(d30) >= 0;
					if ("all".equals(app)) {
						addRange(r, day, t, d7, d30, players);
						if (in30) {
							r.merge("new30", rs.getLong(5), Long::sum);
						}
					} else if (in30) {
						r.merge(app + "30", players, Long::sum);
					}
				}
			}
			try (ResultSet rs = st.executeQuery("SELECT day, country, players FROM country_estimates ORDER BY day")) {
				while (rs.next()) {
					String day = rs.getString(1);
					if (liveDays.contains(day)) {
						continue; // live counts win
					}
					if (estimatedDays.isEmpty() || !estimatedDays.getLast().equals(day)) {
						estimatedDays.add(day);
					}
					long players = rs.getLong(3);
					Map<String, Long> r = row.apply(rs.getString(2));
					addRange(r, day, t, d7, d30, players);
					if (day.compareTo(d30) >= 0) {
						r.merge("est30", players, Long::sum);
					}
					r.merge("estAll", players, Long::sum);
				}
			}
			long latest = scalar("SELECT COALESCE(MAX(ts), 0) FROM online_countries");
			if (latest > System.currentTimeMillis() - 3 * SAMPLE_INTERVAL_MILLIS) {
				try (ResultSet rs = st.executeQuery("SELECT country, game, launcher, web FROM online_countries WHERE ts = " + latest)) {
					while (rs.next()) {
						Map<String, Long> r = row.apply(rs.getString(1));
						r.put("onlineGame", rs.getLong(2));
						r.put("onlineLauncher", rs.getLong(3));
						r.put("onlineWeb", rs.getLong(4));
						r.put("online", rs.getLong(2) + rs.getLong(3) + rs.getLong(4));
					}
				}
			}
			try (ResultSet rs = st.executeQuery("SELECT country, MAX(game + launcher + web) FROM online_countries WHERE ts >= "
					+ (System.currentTimeMillis() - 7 * 86_400_000L) + " GROUP BY country")) {
				while (rs.next()) {
					row.apply(rs.getString(1)).put("peakOnline7d", rs.getLong(2));
				}
			}
		}
		List<Map<String, Object>> list = new ArrayList<>();
		rows.forEach((cc, r) -> {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("country", cc);
			m.putAll(r);
			list.add(m);
		});
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("today", t);
		out.put("liveSince", countedDays.isEmpty() ? null : countedDays.iterator().next());
		out.put("estimatedDays", estimatedDays);
		GeoIpCountry g = geo;
		out.put("geoipLoaded", g != null && g.loaded());
		out.put("countries", list);
		return out;
	}

	private static void addRange(Map<String, Long> r, String day, String today, String d7, String d30, long players) {
		if (day.equals(today)) {
			r.merge("today", players, Long::sum);
		}
		if (day.compareTo(d7) >= 0) {
			r.merge("d7", players, Long::sum);
		}
		if (day.compareTo(d30) >= 0) {
			r.merge("d30", players, Long::sum);
		}
		r.merge("all", players, Long::sum);
	}

	/** Replaces the log estimate for these days (CountryBackfill): day -> country -> unique addresses. */
	synchronized void storeEstimates(Map<String, Map<String, Integer>> byDay) throws SQLException {
		boolean auto = connection.getAutoCommit();
		connection.setAutoCommit(false);
		try (PreparedStatement del = connection.prepareStatement("DELETE FROM country_estimates WHERE day = ?");
				PreparedStatement ins = connection.prepareStatement("INSERT INTO country_estimates(day, country, players) VALUES(?, ?, ?)")) {
			for (Map.Entry<String, Map<String, Integer>> day : byDay.entrySet()) {
				del.setString(1, day.getKey());
				del.executeUpdate();
				for (Map.Entry<String, Integer> c : day.getValue().entrySet()) {
					ins.setString(1, day.getKey());
					ins.setString(2, c.getKey());
					ins.setInt(3, c.getValue());
					ins.executeUpdate();
				}
			}
			connection.commit();
		} catch (SQLException e) {
			connection.rollback();
			throw e;
		} finally {
			connection.setAutoCommit(auto);
		}
	}

	void close() {
		try {
			connection.close();
		} catch (SQLException ignored) {
			// closing anyway
		}
	}

	/** Called every five minutes with the live session counts. */
	synchronized void sample(int game, int launcher, int web) {
		long ts = System.currentTimeMillis() / SAMPLE_INTERVAL_MILLIS * SAMPLE_INTERVAL_MILLIS;
		try (PreparedStatement ps = connection.prepareStatement("INSERT OR REPLACE INTO online_samples(ts, game, launcher, web) VALUES(?, ?, ?, ?)")) {
			ps.setLong(1, ts);
			ps.setInt(2, game);
			ps.setInt(3, launcher);
			ps.setInt(4, web);
			ps.executeUpdate();
		} catch (SQLException e) {
			System.out.println("[stats] sample not recorded: " + e.getMessage());
		}
	}

	/** Distinct players active today (UTC) in any Velo app - the public "today" number on the launcher's Home. */
	synchronized long activeToday() throws SQLException {
		return scalar("SELECT COUNT(DISTINCT uuid) FROM active_days WHERE kind != 'web' AND day = '" + LocalDate.now(ZoneOffset.UTC) + "'");
	}

	/**
	 * Everything the panel's overview shows: totals, per-day series for the last {@code days} days and the online
	 * samples of the last {@code sampleHours} hours.
	 */
	synchronized Map<String, Object> overview(int days, int sampleHours) throws SQLException {
		Map<String, Object> out = new LinkedHashMap<>();
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		long dayStart = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		out.put("players", scalar("SELECT COUNT(*) FROM players"));
		out.put("launcherPlayers", scalar("SELECT COUNT(*) FROM players WHERE launcher = 1"));
		out.put("gamePlayers", scalar("SELECT COUNT(*) FROM players WHERE game = 1"));
		out.put("newToday", scalar("SELECT COUNT(*) FROM players WHERE first_seen >= " + dayStart));
		out.put("dau", scalar("SELECT COUNT(DISTINCT uuid) FROM active_days WHERE kind != 'web' AND day = '" + today + "'"));
		out.put("wau", scalar("SELECT COUNT(DISTINCT uuid) FROM active_days WHERE kind != 'web' AND day > '" + today.minusDays(7) + "'"));
		out.put("mau", scalar("SELECT COUNT(DISTINCT uuid) FROM active_days WHERE kind != 'web' AND day > '" + today.minusDays(30) + "'"));
		out.put("peakOnline", scalar("SELECT COALESCE(MAX(game), 0) FROM online_samples"));
		out.put("peakOnline24h", scalar("SELECT COALESCE(MAX(game), 0) FROM online_samples WHERE ts >= " + (System.currentTimeMillis() - 86_400_000L)));

		// Per day: new players, active players (any app / game / launcher) and the running total.
		LocalDate from = today.minusDays(Math.max(1, days) - 1L);
		Map<String, long[]> perDay = new LinkedHashMap<>();
		for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
			perDay.put(d.toString(), new long[5]);
		}
		long before = scalar("SELECT COUNT(*) FROM players WHERE first_seen < " + from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
		try (Statement st = connection.createStatement()) {
			try (ResultSet rs = st.executeQuery("SELECT first_seen FROM players WHERE first_seen >= "
					+ from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())) {
				while (rs.next()) {
					long[] row = perDay.get(Instant.ofEpochMilli(rs.getLong(1)).atZone(ZoneOffset.UTC).toLocalDate().toString());
					if (row != null) {
						row[0]++;
					}
				}
			}
			try (ResultSet rs = st.executeQuery("SELECT day, COUNT(DISTINCT uuid), COUNT(DISTINCT CASE WHEN kind = 'game' THEN uuid END), "
					+ "COUNT(DISTINCT CASE WHEN kind = 'launcher' THEN uuid END) FROM active_days WHERE kind != 'web' AND day >= '" + from + "' GROUP BY day")) {
				while (rs.next()) {
					long[] row = perDay.get(rs.getString(1));
					if (row != null) {
						row[1] = rs.getLong(2);
						row[2] = rs.getLong(3);
						row[3] = rs.getLong(4);
					}
				}
			}
			try (ResultSet rs = st.executeQuery("SELECT ts, game FROM online_samples WHERE ts >= " + from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())) {
				while (rs.next()) {
					long[] row = perDay.get(Instant.ofEpochMilli(rs.getLong(1)).atZone(ZoneOffset.UTC).toLocalDate().toString());
					if (row != null) {
						row[4] = Math.max(row[4], rs.getLong(2));
					}
				}
			}
		}
		List<Map<String, Object>> series = new ArrayList<>();
		long total = before;
		for (Map.Entry<String, long[]> e : perDay.entrySet()) {
			long[] r = e.getValue();
			total += r[0];
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("day", e.getKey());
			row.put("newPlayers", r[0]);
			row.put("active", r[1]);
			row.put("activeGame", r[2]);
			row.put("activeLauncher", r[3]);
			row.put("peakOnline", r[4]);
			row.put("totalPlayers", total);
			series.add(row);
		}
		out.put("daily", series);

		List<Map<String, Object>> samples = new ArrayList<>();
		try (PreparedStatement ps = connection.prepareStatement("SELECT ts, game, launcher, web FROM online_samples WHERE ts >= ? ORDER BY ts")) {
			ps.setLong(1, System.currentTimeMillis() - sampleHours * 3_600_000L);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					samples.add(Map.of("ts", rs.getLong(1), "game", rs.getInt(2), "launcher", rs.getInt(3), "web", rs.getInt(4)));
				}
			}
		}
		out.put("online", samples);
		return out;
	}

	/** The most recently seen players, newest first. */
	synchronized List<Map<String, Object>> players(int limit, String search) throws SQLException {
		List<Map<String, Object>> out = new ArrayList<>();
		String where = search == null || search.isBlank() ? "" : " WHERE username LIKE ? OR uuid LIKE ?";
		try (PreparedStatement ps = connection.prepareStatement("SELECT uuid, username, first_seen, last_seen, game, launcher, logins FROM players"
				+ where + " ORDER BY last_seen DESC LIMIT ?")) {
			int i = 1;
			if (!where.isEmpty()) {
				String like = "%" + search.trim().replace("%", "").replace("_", "\\_") + "%";
				ps.setString(i++, like);
				ps.setString(i++, like.replace("-", ""));
			}
			ps.setInt(i, Math.max(1, Math.min(limit, 500)));
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("uuid", rs.getString(1));
					row.put("username", rs.getString(2));
					row.put("firstSeen", rs.getLong(3));
					row.put("lastSeen", rs.getLong(4));
					row.put("game", rs.getInt(5) == 1);
					row.put("launcher", rs.getInt(6) == 1);
					row.put("logins", rs.getInt(7));
					out.add(row);
				}
			}
		}
		return out;
	}

	private long scalar(String sql) throws SQLException {
		try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			return rs.next() ? rs.getLong(1) : 0;
		}
	}

	// ---- First start: what the server already knew ----

	private void backfill(Path dataDir) throws SQLException {
		if (scalar("SELECT COUNT(*) FROM meta WHERE key = 'backfilled'") > 0) {
			return;
		}
		Map<String, long[]> seen = new LinkedHashMap<>();
		Map<String, String> names = new LinkedHashMap<>();
		Path social = dataDir.resolve("social.json");
		if (Files.exists(social)) {
			try (Reader reader = Files.newBufferedReader(social, StandardCharsets.UTF_8)) {
				JsonObject root = new Gson().fromJson(reader, JsonObject.class);
				JsonObject users = root == null || !root.has("users") ? null : root.getAsJsonObject("users");
				if (users != null) {
					for (String uuid : users.keySet()) {
						JsonObject u = users.getAsJsonObject(uuid);
						long last = u.has("lastSeen") ? u.get("lastSeen").getAsLong() : 0;
						seen.put(uuid, new long[] {last > 0 ? last : System.currentTimeMillis(), last});
						if (u.has("username") && !u.get("username").isJsonNull()) {
							names.put(uuid, u.get("username").getAsString());
						}
					}
				}
			} catch (Exception e) {
				System.out.println("[stats] social.json not read for the backfill: " + e.getMessage());
			}
		}
		Path store = dataDir.resolve("store.db");
		try (Statement st = connection.createStatement()) {
			if (Files.exists(store)) {
				st.execute("ATTACH DATABASE '" + store.toAbsolutePath().toString().replace("'", "''") + "' AS s");
				try {
					try (ResultSet rs = st.executeQuery("SELECT uuid, username, updated_at FROM s.wallets")) {
						while (rs.next()) {
							long[] t = seen.computeIfAbsent(rs.getString(1), k -> new long[] {Long.MAX_VALUE, 0});
							t[1] = Math.max(t[1], rs.getLong(3));
							if (rs.getString(2) != null) {
								names.putIfAbsent(rs.getString(1), rs.getString(2));
							}
						}
					}
					try (ResultSet rs = st.executeQuery("SELECT uuid, MIN(day), MAX(day) FROM s.daily GROUP BY uuid")) {
						while (rs.next()) {
							long[] t = seen.computeIfAbsent(rs.getString(1), k -> new long[] {Long.MAX_VALUE, 0});
							t[0] = Math.min(t[0], LocalDate.parse(rs.getString(2)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
							t[1] = Math.max(t[1], LocalDate.parse(rs.getString(3)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
						}
					}
					st.executeUpdate("INSERT OR IGNORE INTO active_days(day, uuid, kind) SELECT day, uuid, 'game' FROM s.daily WHERE online_seconds > 0");
				} finally {
					st.execute("DETACH DATABASE s");
				}
			}
		}
		try (PreparedStatement ps = connection.prepareStatement(
				"INSERT OR IGNORE INTO players(uuid, username, first_seen, last_seen, first_kind, game, launcher, logins) VALUES(?, ?, ?, ?, 'game', 1, 0, 0)")) {
			for (Map.Entry<String, long[]> e : seen.entrySet()) {
				long first = e.getValue()[0] == Long.MAX_VALUE ? e.getValue()[1] : e.getValue()[0];
				ps.setString(1, e.getKey());
				ps.setString(2, names.get(e.getKey()));
				ps.setLong(3, first);
				ps.setLong(4, Math.max(first, e.getValue()[1]));
				ps.executeUpdate();
			}
		}
		try (Statement st = connection.createStatement()) {
			st.executeUpdate("INSERT INTO meta(key, value) VALUES('backfilled', '" + System.currentTimeMillis() + "')");
		}
		System.out.println("[stats] Backfilled " + seen.size() + " players from the existing data");
	}
}

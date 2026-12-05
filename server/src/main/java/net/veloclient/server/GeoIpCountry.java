package net.veloclient.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Offline IP-to-country lookup for the owner panel's Countries page. Data: DB-IP "IP to Country Lite"
 * (https://db-ip.com, CC BY 4.0 - "IP geolocation by DB-IP"), the monthly CSV ({@code start,end,CC}) kept in
 * {@code <data>/geoip/dbip-country-lite.csv.gz} and loaded into sorted primitive range tables.
 *
 * <p>Only the two-letter country code ever leaves this class; nothing here logs or keeps an address.
 */
final class GeoIpCountry {

	static final String FILE_NAME = "dbip-country-lite.csv.gz";
	private static final String URL = "https://download.db-ip.com/free/dbip-country-lite-%s.csv.gz";

	/** One loaded table (immutable, swapped in whole when a new month arrives). */
	static final class Table {
		final String[] codes;
		// IPv4: unsigned ranges stored as int, compared with Integer.compareUnsigned.
		final int[] v4Start;
		final int[] v4End;
		final short[] v4Code;
		// IPv6: 128-bit as hi/lo longs, unsigned.
		final long[] v6StartHi;
		final long[] v6StartLo;
		final long[] v6EndHi;
		final long[] v6EndLo;
		final short[] v6Code;

		private Table(String[] codes, int[] v4Start, int[] v4End, short[] v4Code, long[] v6StartHi, long[] v6StartLo, long[] v6EndHi,
				long[] v6EndLo, short[] v6Code) {
			this.codes = codes;
			this.v4Start = v4Start;
			this.v4End = v4End;
			this.v4Code = v4Code;
			this.v6StartHi = v6StartHi;
			this.v6StartLo = v6StartLo;
			this.v6EndHi = v6EndHi;
			this.v6EndLo = v6EndLo;
			this.v6Code = v6Code;
		}

		int size() {
			return v4Start.length + v6StartHi.length;
		}

		/** The country code for an address literal, or null (unknown, reserved, malformed). */
		String lookup(String ip) {
			byte[] raw = parse(ip);
			if (raw == null) {
				return null;
			}
			if (raw.length == 4) {
				int v = toInt(raw, 0);
				int lo = 0;
				int hi = v4Start.length - 1;
				int found = -1;
				while (lo <= hi) {
					int mid = (lo + hi) >>> 1;
					if (Integer.compareUnsigned(v4Start[mid], v) <= 0) {
						found = mid;
						lo = mid + 1;
					} else {
						hi = mid - 1;
					}
				}
				if (found < 0 || Integer.compareUnsigned(v, v4End[found]) > 0) {
					return null;
				}
				return code(v4Code[found]);
			}
			long vh = toLong(raw, 0);
			long vl = toLong(raw, 8);
			int lo = 0;
			int hi = v6StartHi.length - 1;
			int found = -1;
			while (lo <= hi) {
				int mid = (lo + hi) >>> 1;
				if (compare128(v6StartHi[mid], v6StartLo[mid], vh, vl) <= 0) {
					found = mid;
					lo = mid + 1;
				} else {
					hi = mid - 1;
				}
			}
			if (found < 0 || compare128(vh, vl, v6EndHi[found], v6EndLo[found]) > 0) {
				return null;
			}
			return code(v6Code[found]);
		}

		private String code(short index) {
			String c = codes[index];
			return "ZZ".equals(c) ? null : c;
		}
	}

	private final Path file;
	private volatile Table table;

	GeoIpCountry(Path dataDir) {
		this.file = dataDir.resolve("geoip").resolve(FILE_NAME);
	}

	/** For tests: a fixed table. */
	GeoIpCountry(Table table) {
		this.file = null;
		this.table = table;
	}

	boolean loaded() {
		return table != null;
	}

	/** The two-letter country code (upper case) of a client address, or null when unknown / not loaded. */
	String country(String ip) {
		Table t = table;
		if (t == null || ip == null || ip.isBlank()) {
			return null;
		}
		try {
			return t.lookup(ip.trim());
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Loads the table already on disk (a second or two; done at start so the first heartbeats are counted). */
	void loadLocal() {
		try {
			if (table == null && file != null && Files.exists(file)) {
				table = read(file);
				System.out.println("[geoip] Loaded " + table.size() + " ranges (DB-IP Country Lite)");
			}
		} catch (IOException | RuntimeException e) {
			System.out.println("[geoip] Couldn't read the country table: " + e.getMessage());
		}
	}

	/** Loads the file on disk if there is one, then downloads this month's table when the file is from an older month. */
	void refresh() {
		if (file == null) {
			return;
		}
		loadLocal();
		try {
			LocalDate now = LocalDate.now(ZoneOffset.UTC);
			boolean fresh = Files.exists(file)
					&& LocalDate.ofInstant(Files.getLastModifiedTime(file).toInstant(), ZoneOffset.UTC).withDayOfMonth(1).equals(now.withDayOfMonth(1));
			if (fresh) {
				return;
			}
			HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
			// Early in a month the new file may not be out yet - fall back to the previous month's.
			for (LocalDate month : List.of(now, now.minusMonths(1))) {
				String name = month.toString().substring(0, 7);
				HttpRequest request = HttpRequest.newBuilder(URI.create(String.format(URL, name)))
						.timeout(Duration.ofMinutes(5)).header("User-Agent", "VeloServer").GET().build();
				Files.createDirectories(file.getParent());
				Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
				HttpResponse<Path> response = http.send(request, HttpResponse.BodyHandlers.ofFile(tmp));
				if (response.statusCode() != 200) {
					Files.deleteIfExists(tmp);
					continue;
				}
				Table loaded = read(tmp); // only a file that parses replaces the old one
				if (loaded.size() < 1000) {
					Files.deleteIfExists(tmp);
					continue;
				}
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				table = loaded;
				System.out.println("[geoip] Updated to DB-IP Country Lite " + name + " (" + loaded.size() + " ranges)");
				return;
			}
			System.out.println("[geoip] No new DB-IP country file available right now");
		} catch (IOException | RuntimeException e) {
			System.out.println("[geoip] Refresh failed: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	static Table read(Path csvGz) throws IOException {
		try (InputStream in = new GZIPInputStream(Files.newInputStream(csvGz), 1 << 16)) {
			return parse(in);
		}
	}

	/** Parses DB-IP's {@code start,end,CC} CSV (IPv4 and IPv6 rows, any order). */
	static Table parse(InputStream csv) throws IOException {
		Map<String, Short> codeIndex = new HashMap<>();
		List<String> codes = new ArrayList<>();
		IntList v4s = new IntList();
		IntList v4e = new IntList();
		IntList v4c = new IntList();
		List<long[]> v6 = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(csv, StandardCharsets.US_ASCII), 1 << 16)) {
			String line;
			while ((line = reader.readLine()) != null) {
				int a = line.indexOf(',');
				int b = a < 0 ? -1 : line.indexOf(',', a + 1);
				if (b < 0) {
					continue;
				}
				String cc = line.substring(b + 1).trim().replace("\"", "");
				if (cc.length() != 2) {
					continue;
				}
				byte[] start = parse(line.substring(0, a).replace("\"", ""));
				byte[] end = parse(line.substring(a + 1, b).replace("\"", ""));
				if (start == null || end == null || start.length != end.length) {
					continue;
				}
				short ci = codeIndex.computeIfAbsent(cc, k -> {
					codes.add(k);
					return (short) (codes.size() - 1);
				});
				if (start.length == 4) {
					v4s.add(toInt(start, 0));
					v4e.add(toInt(end, 0));
					v4c.add(ci);
				} else {
					v6.add(new long[] {toLong(start, 0), toLong(start, 8), toLong(end, 0), toLong(end, 8), ci});
				}
			}
		}
		// sort IPv4 by start (unsigned)
		Integer[] order = new Integer[v4s.size];
		for (int i = 0; i < order.length; i++) {
			order[i] = i;
		}
		Arrays.sort(order, (x, y) -> Integer.compareUnsigned(v4s.data[x], v4s.data[y]));
		int[] s4 = new int[order.length];
		int[] e4 = new int[order.length];
		short[] c4 = new short[order.length];
		for (int i = 0; i < order.length; i++) {
			s4[i] = v4s.data[order[i]];
			e4[i] = v4e.data[order[i]];
			c4[i] = (short) v4c.data[order[i]];
		}
		v6.sort((x, y) -> compare128(x[0], x[1], y[0], y[1]));
		long[] sh = new long[v6.size()];
		long[] sl = new long[v6.size()];
		long[] eh = new long[v6.size()];
		long[] el = new long[v6.size()];
		short[] c6 = new short[v6.size()];
		for (int i = 0; i < v6.size(); i++) {
			long[] r = v6.get(i);
			sh[i] = r[0];
			sl[i] = r[1];
			eh[i] = r[2];
			el[i] = r[3];
			c6[i] = (short) r[4];
		}
		return new Table(codes.toArray(String[]::new), s4, e4, c4, sh, sl, eh, el, c6);
	}

	/**
	 * An address literal as 4 or 16 bytes, or null. Never does a DNS lookup (only digits/dots or a colon form reach
	 * InetAddress). IPv4-mapped IPv6 ({@code ::ffff:a.b.c.d}) comes back as IPv4.
	 */
	static byte[] parse(String ip) {
		if (ip == null || ip.isEmpty() || ip.length() > 45) {
			return null;
		}
		int zone = ip.indexOf('%');
		if (zone >= 0) {
			ip = ip.substring(0, zone);
		}
		if (ip.startsWith("[") && ip.endsWith("]")) {
			ip = ip.substring(1, ip.length() - 1);
		}
		if (ip.indexOf(':') < 0) {
			return parseV4(ip);
		}
		for (int i = 0; i < ip.length(); i++) {
			char c = ip.charAt(i);
			if (!(c == ':' || c == '.' || Character.digit(c, 16) >= 0)) {
				return null;
			}
		}
		try {
			byte[] raw = InetAddress.getByName(ip).getAddress(); // a literal with ':' is never resolved
			return raw;
		} catch (IOException e) {
			return null;
		}
	}

	private static byte[] parseV4(String ip) {
		byte[] out = new byte[4];
		int part = 0;
		int value = -1;
		for (int i = 0; i <= ip.length(); i++) {
			char c = i == ip.length() ? '.' : ip.charAt(i);
			if (c == '.') {
				if (value < 0 || part > 3) {
					return null;
				}
				out[part++] = (byte) value;
				value = -1;
			} else if (c >= '0' && c <= '9') {
				value = (value < 0 ? 0 : value * 10) + (c - '0');
				if (value > 255) {
					return null;
				}
			} else {
				return null;
			}
		}
		return part == 4 ? out : null;
	}

	private static int toInt(byte[] b, int off) {
		return (b[off] & 0xff) << 24 | (b[off + 1] & 0xff) << 16 | (b[off + 2] & 0xff) << 8 | b[off + 3] & 0xff;
	}

	private static long toLong(byte[] b, int off) {
		long v = 0;
		for (int i = 0; i < 8; i++) {
			v = v << 8 | b[off + i] & 0xff;
		}
		return v;
	}

	private static int compare128(long ah, long al, long bh, long bl) {
		int c = Long.compareUnsigned(ah, bh);
		return c != 0 ? c : Long.compareUnsigned(al, bl);
	}

	private static final class IntList {
		int[] data = new int[1024];
		int size;

		void add(int v) {
			if (size == data.length) {
				data = Arrays.copyOf(data, size * 2);
			}
			data[size++] = v;
		}
	}
}

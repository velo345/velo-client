package net.veloclient.velo.client.lyrics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.config.VeloPaths;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Time-synced lyrics for a song from LRCLIB (lrclib.net - a free, open lyrics database made for exactly this, no account
 * or key). Songs are matched by title, artist, album and length; the answer (or "none") is kept on disk in
 * .velo-client/lyrics-cache, so a song is only asked for once.
 */
final class LyricsFetcher {

	/** One lyric line: when it starts (ms into the song) and its text ("" = an instrumental gap). */
	record Line(long startMs, String text) {
	}

	/** {@code lines} empty with {@code found} false = no synced lyrics for this song. */
	record Lyrics(List<Line> lines, boolean found, boolean plainOnly) {
		static final Lyrics NONE = new Lyrics(List.of(), false, false);
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
			.followRedirects(HttpClient.Redirect.NORMAL).build();
	private static final Pattern TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
	private static final String AGENT = "Velo Client Lyrics (https://velo-client.com)";

	private LyricsFetcher() {
	}

	/** Blocks (network) - call from a worker thread. */
	static Lyrics fetch(String title, String artist, String album, long lengthMs) {
		// YouTube / YouTube Music (browser tabs, desktop apps) report video metadata: "Artist - Topic" or "ArtistVEVO"
		// as the artist, "Artist - Song (Official Video)" as the title. Turn that into a plain artist and song first.
		String[] meta = fromVideo(title, artist);
		boolean video = !meta[0].equals(title == null ? "" : title) || !meta[1].equals(artist == null ? "" : artist);
		String cleanTitle = clean(meta[0]);
		String cleanArtist = meta[1].split(",|&| feat\\.| ft\\.| x ")[0].trim();
		if (video) {
			album = null; // a channel's "album" field (if any) is the video's, never the record's
		}
		Path cache = cacheFile(cleanTitle, cleanArtist);
		try {
			if (Files.isRegularFile(cache)) {
				return parseCached(Files.readString(cache, StandardCharsets.UTF_8));
			}
		} catch (Exception ignored) {
			// fetch again
		}
		Lyrics result = Lyrics.NONE;
		try {
			JsonObject best = null;
			if (!cleanArtist.isEmpty()) {
				String url = "https://lrclib.net/api/get?track_name=" + enc(cleanTitle) + "&artist_name=" + enc(cleanArtist)
						+ (album != null && !album.isBlank() ? "&album_name=" + enc(album) : "")
						+ (lengthMs > 0 ? "&duration=" + Math.round(lengthMs / 1000.0) : "");
				HttpResponse<String> r = get(url);
				if (r.statusCode() == 200) {
					best = JsonParser.parseString(r.body()).getAsJsonObject();
				}
			}
			if (best == null || !has(best, "syncedLyrics")) {
				// looser: search and take the synced result closest in length
				HttpResponse<String> r = get("https://lrclib.net/api/search?track_name=" + enc(cleanTitle)
						+ (cleanArtist.isEmpty() ? "" : "&artist_name=" + enc(cleanArtist)));
				if (r.statusCode() == 200) {
					JsonArray all = JsonParser.parseString(r.body()).getAsJsonArray();
					double bestDiff = Double.MAX_VALUE;
					for (JsonElement e : all) {
						JsonObject o = e.getAsJsonObject();
						if (!has(o, "syncedLyrics")) {
							continue;
						}
						double d = lengthMs > 0 && o.has("duration") && !o.get("duration").isJsonNull()
								? Math.abs(o.get("duration").getAsDouble() - lengthMs / 1000.0) : 0;
						if (d < bestDiff && d < (video ? 20 : 8)) {
							bestDiff = d;
							best = o;
						}
					}
				}
			}
			// last tries: free-text search, for titles the database spells a little differently - and, for a video title
			// "Artist - Song" uploaded by some other channel, with the artist from the title
			List<String[]> tries = new ArrayList<>();
			if (!cleanArtist.isEmpty()) {
				tries.add(new String[] {cleanArtist, cleanTitle});
			}
			int dash = cleanTitle.indexOf(" - ");
			if (dash > 0) {
				tries.add(new String[] {cleanTitle.substring(0, dash).trim(), cleanTitle.substring(dash + 3).trim()});
			}
			for (String[] tr : tries) {
				if (best != null && has(best, "syncedLyrics")) {
					break;
				}
				String tryArtist = tr[0];
				HttpResponse<String> r = get("https://lrclib.net/api/search?q=" + enc(tr[0] + " " + tr[1]));
				if (r.statusCode() == 200) {
					double bestDiff = Double.MAX_VALUE;
					for (JsonElement e : JsonParser.parseString(r.body()).getAsJsonArray()) {
						JsonObject o = e.getAsJsonObject();
						if (!has(o, "syncedLyrics") || !sameText(o, "artistName", tryArtist)) {
							continue;
						}
						double d = lengthMs > 0 && o.has("duration") && !o.get("duration").isJsonNull()
								? Math.abs(o.get("duration").getAsDouble() - lengthMs / 1000.0) : 0;
						if (d < bestDiff && d < (video ? 20 : 8)) {
							bestDiff = d;
							best = o;
						}
					}
				}
			}
			if (best != null && has(best, "syncedLyrics")) {
				List<Line> lines = parseLrc(best.get("syncedLyrics").getAsString());
				result = lines.isEmpty() ? Lyrics.NONE : new Lyrics(lines, true, false);
			} else if (best != null && has(best, "plainLyrics")) {
				result = new Lyrics(List.of(), false, true);
			}
			Files.createDirectories(cache.getParent());
			Files.writeString(cache, toCache(result), StandardCharsets.UTF_8);
		} catch (Exception e) {
			VeloClient.LOGGER.debug("Lyrics lookup failed for {} - {}", title, artist, e);
			return null; // network trouble: try again later, don't cache
		}
		return result;
	}

	/**
	 * A romaji version of a Japanese song (someone uploaded the lyrics in Latin letters): kanji need a dictionary to read,
	 * so for songs with kanji this is better than leaving those lines as they are. Same timing as the original (lines
	 * line up within a second), and real romaji, not an English translation. Empty = none; cached like the lyrics.
	 * Blocks (network) - call from a worker thread.
	 */
	static List<Line> romaji(String title, String artist, long lengthMs, List<Line> original) {
		String[] meta = fromVideo(title, artist);
		String cleanTitle = clean(meta[0]);
		String cleanArtist = meta[1].split(",|&| feat\\.| ft\\.| x ")[0].trim();
		Path cache = cacheFile(cleanTitle + " #romaji", cleanArtist);
		try {
			if (Files.isRegularFile(cache)) {
				Lyrics l = parseCached(Files.readString(cache, StandardCharsets.UTF_8));
				return l.found() ? l.lines() : List.of();
			}
		} catch (Exception ignored) {
			// look again
		}
		List<Line> best = List.of();
		try {
			double bestScore = 0;
			for (String q : new String[] {cleanArtist + " " + cleanTitle + " romaji", cleanArtist + " " + cleanTitle}) {
				HttpResponse<String> r = get("https://lrclib.net/api/search?q=" + enc(q.trim()));
				if (r.statusCode() != 200) {
					continue;
				}
				for (JsonElement e : JsonParser.parseString(r.body()).getAsJsonArray()) {
					JsonObject o = e.getAsJsonObject();
					if (!has(o, "syncedLyrics")) {
						continue;
					}
					if (lengthMs > 0 && o.has("duration") && !o.get("duration").isJsonNull()
							&& Math.abs(o.get("duration").getAsDouble() - lengthMs / 1000.0) > 4) {
						continue;
					}
					List<Line> lines = parseLrc(o.get("syncedLyrics").getAsString());
					List<String> texts = new ArrayList<>();
					for (Line l : lines) {
						texts.add(l.text());
					}
					if (Romanizer.needed(String.join(" ", texts)) || !Romanizer.looksRomaji(texts)) {
						continue;
					}
					double score = timingMatch(lines, original);
					if (score > 0.6 && score > bestScore) {
						bestScore = score;
						best = lines;
					}
				}
				if (!best.isEmpty()) {
					break;
				}
			}
			Files.createDirectories(cache.getParent());
			Files.writeString(cache, toCache(best.isEmpty() ? Lyrics.NONE : new Lyrics(best, true, false)), StandardCharsets.UTF_8);
		} catch (Exception e) {
			VeloClient.LOGGER.debug("Romaji lookup failed for {} - {}", title, artist, e);
		}
		return best;
	}

	/** Share of text lines in {@code a} that start within a second of a text line in {@code b}. */
	private static double timingMatch(List<Line> a, List<Line> b) {
		int lines = 0, matched = 0;
		for (Line x : a) {
			if (x.text().isEmpty()) {
				continue;
			}
			lines++;
			for (Line y : b) {
				if (!y.text().isEmpty() && Math.abs(x.startMs() - y.startMs()) <= 1000) {
					matched++;
					break;
				}
			}
		}
		return lines < 5 ? 0 : matched / (double) lines;
	}

	private static HttpResponse<String> get(String url) throws Exception {
		return HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).header("User-Agent", AGENT).GET().build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	private static boolean has(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() && !o.get(key).getAsString().isBlank();
	}

	/** "[00:12.34] text" lines (several tags per line allowed), sorted by time. */
	static List<Line> parseLrc(String lrc) {
		List<Line> lines = new ArrayList<>();
		for (String raw : lrc.split("\\r?\\n")) {
			Matcher m = TAG.matcher(raw);
			List<Long> times = new ArrayList<>();
			int end = 0;
			while (m.find() && m.start() == end) {
				long min = Long.parseLong(m.group(1));
				long sec = Long.parseLong(m.group(2));
				String frac = m.group(3) == null ? "0" : m.group(3);
				long ms = frac.length() == 1 ? Long.parseLong(frac) * 100 : frac.length() == 2 ? Long.parseLong(frac) * 10 : Long.parseLong(frac);
				times.add(min * 60_000 + sec * 1000 + ms);
				end = m.end();
			}
			if (times.isEmpty()) {
				continue;
			}
			String text = raw.substring(end).replaceAll("<\\d+:\\d+(?:\\.\\d+)?>", "").trim();
			for (long t : times) {
				lines.add(new Line(t, text));
			}
		}
		lines.sort((a, b) -> Long.compare(a.startMs(), b.startMs()));
		return lines;
	}

	/** Same artist, ignoring case, accents of spacing and a leading "The". */
	private static boolean sameText(JsonObject o, String key, String want) {
		if (!has(o, key)) {
			return false;
		}
		String a = norm(o.get(key).getAsString()), b = norm(want);
		return a.equals(b) || a.startsWith(b) || b.startsWith(a);
	}

	private static String norm(String s) {
		String t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
		return t.replaceAll("^the ", "").replaceAll("[^a-z0-9]", "");
	}

	private static final Pattern VIDEO_TAGS = Pattern.compile("(?i)\\s*[(\\[]\\s*(official|lyrics?|audio|visuali[sz]er|music video|video|mv|hd|hq|4k|explicit|clean)"
			+ "[^)\\]]*[)\\]]");

	/**
	 * {title, artist} from YouTube-style metadata: strips "(Official Video)", "[Lyrics]", "| anything", turns
	 * "Artist - Topic" / "ArtistVEVO" / "Artist Official" into "Artist", and splits "Artist - Song" titles when the
	 * reported artist is a channel (or empty) rather than the song's artist. Plain music-app metadata passes unchanged.
	 */
	static String[] fromVideo(String title, String artist) {
		String t = title == null ? "" : title;
		String a = artist == null ? "" : artist;
		String outT = VIDEO_TAGS.matcher(t).replaceAll("");
		outT = outT.replaceAll("\\s+[|｜].*$", "").trim();
		String outA = a.replaceAll("(?i)\\s*-\\s*topic$", "").replaceAll("(?i)\\s+official$", "").trim();
		if (outA.matches("(?i).*vevo")) {
			// "BillieEilishVEVO" -> "Billie Eilish"
			outA = outA.substring(0, outA.length() - 4).replaceAll("(?<=[a-z])(?=[A-Z])", " ").trim();
		}
		int dash = outT.indexOf(" - ");
		if (dash > 0) {
			String left = outT.substring(0, dash).trim(), right = outT.substring(dash + 3).trim();
			boolean channel = outA.isEmpty() || !a.equals(outA) || norm(left).contains(norm(outA)) || norm(outA).contains(norm(left));
			if (channel && !right.isEmpty()) {
				outA = left;
				outT = right;
			}
		}
		outT = outT.replaceAll("(?i)\\s*[(\\[]\\s*(feat|ft)\\.?\\s[^)\\]]*[)\\]]", "").replaceAll("(?i)\\s+(feat|ft)\\.\\s.*$", "").trim();
		return new String[] {outT.isEmpty() ? t : outT, outA};
	}

	/** Drops "(Remastered 2011)", "- Radio Edit" and similar, which lyric databases leave out. */
	static String clean(String title) {
		if (title == null) {
			return "";
		}
		String t = title.replaceAll("(?i)\\s*[(\\[][^)\\]]*(remaster|version|edit|live|mono|stereo|deluxe|bonus)[^)\\]]*[)\\]]", "");
		t = t.replaceAll("(?i)\\s+-\\s+.*(remaster|version|edit|live|mix).*$", "");
		return t.trim();
	}

	private static Path cacheFile(String title, String artist) {
		String key = (artist + " - " + title).toLowerCase(Locale.ROOT);
		String name = key.replaceAll("[^a-z0-9]+", "_");
		if (name.length() > 80) {
			name = name.substring(0, 80);
		}
		return VeloPaths.root().resolve("lyrics-cache").resolve(name + "_" + Integer.toHexString(key.hashCode()) + ".json");
	}

	private static String toCache(Lyrics l) {
		JsonObject o = new JsonObject();
		o.addProperty("found", l.found());
		o.addProperty("plainOnly", l.plainOnly());
		o.addProperty("at", System.currentTimeMillis());
		JsonArray lines = new JsonArray();
		for (Line line : l.lines()) {
			JsonArray a = new JsonArray();
			a.add(line.startMs());
			a.add(line.text());
			lines.add(a);
		}
		o.add("lines", lines);
		return o.toString();
	}

	private static Lyrics parseCached(String json) {
		JsonObject o = JsonParser.parseString(json).getAsJsonObject();
		boolean found = o.get("found").getAsBoolean();
		// "none" answers are asked again after a week (someone may have added the song since)
		if (!found && o.has("at") && System.currentTimeMillis() - o.get("at").getAsLong() > 7L * 24 * 3600 * 1000) {
			throw new IllegalStateException("stale");
		}
		List<Line> lines = new ArrayList<>();
		for (JsonElement e : o.getAsJsonArray("lines")) {
			JsonArray a = e.getAsJsonArray();
			lines.add(new Line(a.get(0).getAsLong(), a.get(1).getAsString()));
		}
		return new Lyrics(lines, found, o.has("plainOnly") && o.get("plainOnly").getAsBoolean());
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}
}

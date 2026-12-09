package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * "Videos about Velo Client" on the website's home page (GET /v1/videos). Nothing is hand-maintained: every few hours
 * yt-dlp lists Velo's own channel (videos + Shorts) and the allowlisted channels - the Creators page's creators plus any
 * in {@code <data>/videos-channels.json} - and each new video is looked up once in full and kept only if it really is
 * about Velo Client ({@link #accepts}). There is deliberately no open YouTube search: "velo client" finds mostly cheat
 * clients and loader bait. Thumbnails are re-encoded to JPEG in {@code <data>/video-art} (Shorts 9:16) and served from
 * our own origin. The owner can hide single videos or whole channels in {@code <data>/videos-hidden.json} (or /v1/admin/videos).
 */
final class VideoService {

	/** Velo's own YouTube channel (@velo.client) - everything it uploads is shown. */
	static final String OWN_CHANNEL_ID = "UC3FlPcKZOFDQLl08Cg4LE8A";
	static final String OWN_CHANNEL = "https://www.youtube.com/@velo.client";
	/** Velo went public on 2026-08-02; a video from before can't be about it (there's an older cheat client of the same name). */
	static final long VELO_PUBLIC_SINCE = 1785542400L; // 2026-08-01T00:00Z, epoch seconds
	static final int MAX_SHOWN = 24;
	private static final int MAX_KEPT = 40;
	private static final long RETRY_FAILED_MS = TimeUnit.HOURS.toMillis(24);

	private static final Pattern PHRASE = Pattern.compile("velo[\\s._-]?client", Pattern.CASE_INSENSITIVE);
	/** Cheat/hack/bait videos (the namesake cheat client and its "loader", "proof X is hacking", free-download bait...). */
	private static final Pattern CHEAT = Pattern.compile("(?<![a-z])(hack(s|ed|er|ers|ing)?|cheat(s|ed|er|ers|ing)?|ghost ?client|kill ?aura|"
			+ "scaffold|aimbot|auto ?clicker|bypass(es|ed|ing)?|inject(or|ed|ing)?|loader setup|client loader|nointegritychecks|verus|"
			+ "vape ?(v4|lite|client)|free download|download free|crack(ed)?|keygen)(?![a-z])",
			Pattern.CASE_INSENSITIVE);

	/** A video that passed the filter. {@code published} epoch seconds, {@code duration} seconds. */
	record Video(String id, String title, String channel, String channelId, String channelUrl, long published, long duration, long views,
			boolean isShort, String source) {
	}

	/** What the owner hides: video ids and/or channel ids (UC...). */
	record Hidden(List<String> ids, List<String> channels) {
	}

	private record Candidate(String source, boolean isShort, long views) {
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL).build();

	private final Path file;
	private final Path hiddenFile;
	private final Path channelsFile;
	private final Path artDir;
	private final String ytDlp;
	private volatile List<Video> videos = List.of();
	/** id -> when it was rejected (filtered out or couldn't be read). Filtered ones stay until they leave the listings. */
	private final Map<String, Long> rejected = new HashMap<>();
	private final Set<String> unreadable = new HashSet<>();
	private volatile Hidden hidden = new Hidden(List.of(), List.of());
	private volatile long updated;

	VideoService(Path dataDir, String ytDlp) {
		this.file = dataDir.resolve("videos.json");
		this.hiddenFile = dataDir.resolve("videos-hidden.json");
		this.channelsFile = dataDir.resolve("videos-channels.json");
		this.artDir = dataDir.resolve("video-art");
		this.ytDlp = ytDlp;
		load();
	}

	private void load() {
		try {
			if (Files.isRegularFile(file)) {
				JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
				List<Video> list = GSON.fromJson(root.get("videos"), new TypeToken<List<Video>>() { }.getType());
				videos = list == null ? List.of() : List.copyOf(list);
				Map<String, Long> rej = GSON.fromJson(root.get("rejected"), new TypeToken<Map<String, Long>>() { }.getType());
				if (rej != null) {
					rejected.putAll(rej);
				}
				List<String> unread = GSON.fromJson(root.get("unreadable"), new TypeToken<List<String>>() { }.getType());
				if (unread != null) {
					unreadable.addAll(unread);
				}
				updated = root.has("updated") ? root.get("updated").getAsLong() : 0;
			}
		} catch (Exception e) {
			System.err.println("[velo] videos.json unreadable: " + e);
		}
		hidden = readHidden();
	}

	/** {@code videos-hidden.json}: {"ids":[...],"channels":[...]} or just a list of video ids. Read fresh so a hand edit counts at once. */
	private Hidden readHidden() {
		try {
			if (!Files.isRegularFile(hiddenFile)) {
				return new Hidden(List.of(), List.of());
			}
			JsonElement root = JsonParser.parseString(Files.readString(hiddenFile, StandardCharsets.UTF_8));
			if (root.isJsonArray()) {
				return new Hidden(GSON.fromJson(root, new TypeToken<List<String>>() { }.getType()), List.of());
			}
			Hidden h = GSON.fromJson(root, Hidden.class);
			return new Hidden(h.ids() == null ? List.of() : h.ids(), h.channels() == null ? List.of() : h.channels());
		} catch (Exception e) {
			System.err.println("[velo] videos-hidden.json unreadable: " + e);
			return hidden;
		}
	}

	Hidden hidden() {
		return hidden;
	}

	void setHidden(Hidden h) throws ApiError {
		List<String> ids = new ArrayList<>();
		List<String> channels = new ArrayList<>();
		for (String id : h == null || h.ids() == null ? List.<String>of() : h.ids()) {
			String clean = videoId(id);
			if (clean == null) {
				throw new ApiError(400, "Not a YouTube video id or link: " + id);
			}
			ids.add(clean);
		}
		for (String c : h == null || h.channels() == null ? List.<String>of() : h.channels()) {
			if (c == null || !c.matches("UC[A-Za-z0-9_-]{22}")) {
				throw new ApiError(400, "Channels are hidden by their id (UC...): " + c);
			}
			channels.add(c);
		}
		Hidden next = new Hidden(List.copyOf(new LinkedHashSet<>(ids)), List.copyOf(new LinkedHashSet<>(channels)));
		try {
			Files.createDirectories(hiddenFile.getParent());
			Path tmp = hiddenFile.resolveSibling("videos-hidden.json.tmp");
			Files.writeString(tmp, GSON.toJson(next), StandardCharsets.UTF_8);
			Files.move(tmp, hiddenFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new ApiError(500, "Couldn't save the hidden list");
		}
		hidden = next;
	}

	/** A bare id or any YouTube link (watch?v=, youtu.be/, /shorts/) -> the 11-character id. */
	static String videoId(String s) {
		if (s == null) {
			return null;
		}
		s = s.strip();
		if (s.matches("[A-Za-z0-9_-]{11}")) {
			return s;
		}
		var m = Pattern.compile("(?:v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})").matcher(s);
		return m.find() ? m.group(1) : null;
	}

	private synchronized void save() {
		try {
			Files.createDirectories(file.getParent());
			JsonObject root = new JsonObject();
			root.add("videos", GSON.toJsonTree(videos));
			root.add("rejected", GSON.toJsonTree(rejected));
			root.add("unreadable", GSON.toJsonTree(unreadable));
			root.addProperty("updated", updated);
			Path tmp = file.resolveSibling("videos.json.tmp");
			Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			System.err.println("[velo] couldn't save videos.json: " + e);
		}
	}

	/**
	 * Is this video about Velo Client? Velo's own channel: always. An allowlisted channel's video needs a published date
	 * after Velo went public, no cheat/hack/loader/free-download wording, and a real mention in title or description:
	 * "Velo Client", "veloclient" or velo-client.com (not every upload of a creator is about Velo).
	 */
	static boolean accepts(String channelId, String title, String description, long published) {
		if (OWN_CHANNEL_ID.equals(channelId)) {
			return true;
		}
		if (published <= 0 || published < VELO_PUBLIC_SINCE) {
			return false;
		}
		String text = (title == null ? "" : title) + "\n" + (description == null ? "" : description);
		if (CHEAT.matcher(text).find()) {
			return false;
		}
		return PHRASE.matcher(text).find();
	}

	/** {@code videos-channels.json}: extra allowlisted channel links (https://www.youtube.com/@x), besides the creators. */
	List<String> extraChannels() {
		try {
			if (!Files.isRegularFile(channelsFile)) {
				Files.createDirectories(channelsFile.getParent());
				Files.writeString(channelsFile, "[]\n", StandardCharsets.UTF_8);
				return List.of();
			}
			List<String> list = GSON.fromJson(Files.readString(channelsFile, StandardCharsets.UTF_8), new TypeToken<List<String>>() { }.getType());
			return list == null ? List.of() : list;
		} catch (Exception e) {
			System.err.println("[velo] videos-channels.json unreadable: " + e);
			return List.of();
		}
	}

	/** The public list (newest first) for the website. */
	Map<String, Object> view() {
		Hidden h = readHidden();
		hidden = h;
		Set<String> hideIds = new HashSet<>(h.ids());
		Set<String> hideChannels = new HashSet<>(h.channels());
		List<Map<String, Object>> out = new ArrayList<>();
		for (Video v : videos) {
			if (hideIds.contains(v.id()) || v.channelId() != null && hideChannels.contains(v.channelId())) {
				continue;
			}
			if (out.size() >= MAX_SHOWN) {
				break;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", v.id());
			m.put("title", v.title());
			m.put("channel", v.channel());
			m.put("channelUrl", v.channelUrl());
			m.put("url", v.isShort() ? "https://www.youtube.com/shorts/" + v.id() : "https://www.youtube.com/watch?v=" + v.id());
			m.put("thumb", "/v1/videos/art/" + v.id());
			m.put("views", v.views());
			m.put("duration", v.duration());
			m.put("published", v.published() * 1000);
			m.put("isShort", v.isShort());
			m.put("own", OWN_CHANNEL_ID.equals(v.channelId()));
			out.add(m);
		}
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("videos", out);
		root.put("updated", updated);
		return root;
	}

	/** The stored thumbnail of a listed video, or null. */
	Path art(String id) {
		if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) {
			return null;
		}
		Path p = artDir.resolve(id + ".jpg");
		return Files.isRegularFile(p) ? p : null;
	}

	/** Every few hours (after the creators, so yt-dlp runs never overlap). {@code creatorChannels}: the Creators page's channel links. */
	synchronized void refresh(Collection<String> creatorChannels) {
		Map<String, Candidate> candidates = new LinkedHashMap<>();
		int listsOk = 0;
		int listsFailed = 0;
		for (String tab : List.of("/videos", "/shorts")) {
			if (list(OWN_CHANNEL + tab, "own", 30, candidates)) {
				listsOk++;
			} else {
				listsFailed++;
			}
		}
		Set<String> channels = new LinkedHashSet<>();
		for (String c : creatorChannels == null ? List.<String>of() : creatorChannels) {
			channels.add(c);
		}
		channels.addAll(extraChannels());
		for (String c : channels) {
			if (c == null || !c.matches("https://(www\\.)?youtube\\.com/[^?#\\s]+")) {
				continue;
			}
			String base = c.replaceAll("/+$", "").replaceAll("/(videos|featured|shorts|streams)$", "");
			if (base.equalsIgnoreCase(OWN_CHANNEL)) {
				continue;
			}
			for (String tab : List.of("/videos", "/shorts")) {
				if (list(base + tab, "channel", 12, candidates)) {
					listsOk++;
				} else {
					listsFailed++;
				}
			}
		}
		if (listsOk == 0) {
			System.err.println("[velo] videos: no listing worked - keeping the last list");
			return;
		}
		long now = System.currentTimeMillis();
		// look up: new ids, plus the ones already shown (fresh views, and private/removed ones drop out)
		Map<String, Video> current = new LinkedHashMap<>();
		for (Video v : videos) {
			current.put(v.id(), v);
		}
		List<String> lookup = new ArrayList<>();
		for (String id : candidates.keySet()) {
			Long rej = rejected.get(id);
			if (current.containsKey(id) || rej == null || unreadable.contains(id) && now - rej > RETRY_FAILED_MS) {
				lookup.add(id);
			}
		}
		for (String id : current.keySet()) {
			if (!lookup.contains(id)) {
				lookup.add(id);
			}
		}
		Map<String, JsonObject> meta = new HashMap<>();
		for (int i = 0; i < lookup.size(); i += 20) {
			meta.putAll(metadata(lookup.subList(i, Math.min(lookup.size(), i + 20))));
		}
		if (meta.isEmpty() && !lookup.isEmpty()) {
			System.err.println("[velo] videos: yt-dlp returned nothing - keeping the last list");
			return;
		}
		Map<String, Video> next = new LinkedHashMap<>();
		for (String id : lookup) {
			JsonObject o = meta.get(id);
			Candidate c = candidates.get(id);
			Video before = current.get(id);
			if (o == null) {
				// A failed lookup is not a removed video: YouTube sometimes answers a server with "confirm you're not a
				// bot" for most of a batch, which once emptied the whole list. What is shown stays while its channel still
				// lists it (or a listing failed, so we can't tell); removed videos drop out of the listings.
				if (before != null && (c != null || listsFailed > 0)) {
					next.put(id, before);
					continue;
				}
				// private, removed, age-gated or a hiccup - try again tomorrow
				rejected.put(id, now);
				unreadable.add(id);
				continue;
			}
			unreadable.remove(id);
			String source = c != null ? c.source() : before != null ? before.source() : "channel";
			String channelId = str(o, "channel_id", null);
			String title = str(o, "title", "Video");
			long published = num(o, "timestamp");
			String availability = str(o, "availability", "public");
			String live = str(o, "live_status", "not_live");
			boolean ok = "public".equals(availability) && num(o, "age_limit") == 0 && !"is_live".equals(live) && !"is_upcoming".equals(live)
					&& accepts(channelId, title, str(o, "description", ""), published);
			if (!ok) {
				rejected.put(id, now);
				continue;
			}
			rejected.remove(id);
			boolean isShort = c != null && c.isShort() || before != null && before.isShort() || "short".equals(str(o, "media_type", ""));
			String channelUrl = str(o, "uploader_url", str(o, "channel_url", null));
			next.put(id, new Video(id, title, str(o, "channel", str(o, "uploader", "YouTube")), channelId,
					channelUrl != null && channelUrl.startsWith("https://") ? channelUrl : null, published, num(o, "duration"),
					num(o, "view_count"), isShort, source));
		}
		List<Video> sorted = new ArrayList<>(next.values());
		sorted.sort(Comparator.comparingLong(Video::published).reversed());
		if (sorted.size() > MAX_KEPT) {
			sorted = sorted.subList(0, MAX_KEPT);
		}
		// thumbnails: the kept ones that don't have one yet; a video without a picture isn't shown
		List<Video> withArt = new ArrayList<>();
		for (Video v : sorted) {
			if (Files.isRegularFile(artDir.resolve(v.id() + ".jpg")) || thumbnail(v.id(), v.isShort())) {
				withArt.add(v);
			}
		}
		Set<String> keep = new HashSet<>();
		for (Video v : withArt) {
			keep.add(v.id() + ".jpg");
		}
		try (var files = Files.list(artDir)) {
			for (Path p : files.toList()) {
				if (!keep.contains(p.getFileName().toString())) {
					Files.deleteIfExists(p);
				}
			}
		} catch (IOException ignored) {
		}
		// forget rejections of ids that no listing has anymore (keeps the file small)
		rejected.keySet().removeIf(id -> !candidates.containsKey(id));
		unreadable.retainAll(rejected.keySet());
		videos = List.copyOf(withArt);
		updated = now;
		save();
		System.out.println("[velo] videos: " + withArt.size() + " kept of " + candidates.size() + " found");
	}

	/** A flat channel tab listing -> candidates. */
	private boolean list(String url, String source, int max, Map<String, Candidate> into) {
		try {
			List<JsonObject> lines = runYtDlp(List.of("--flat-playlist", "-J", "--playlist-end", String.valueOf(max), url), 120);
			if (lines.isEmpty()) {
				return false;
			}
			JsonObject o = lines.get(lines.size() - 1);
			JsonArray entries = o.has("entries") && o.get("entries").isJsonArray() ? o.getAsJsonArray("entries") : new JsonArray();
			for (JsonElement e : entries) {
				if (!e.isJsonObject()) {
					continue;
				}
				JsonObject v = e.getAsJsonObject();
				String id = str(v, "id", null);
				String u = str(v, "url", "");
				if (id == null || !id.matches("[A-Za-z0-9_-]{11}") || !(u.contains("/watch") || u.contains("/shorts/"))) {
					continue;
				}
				into.putIfAbsent(id, new Candidate(source, u.contains("/shorts/") || url.endsWith("/shorts"), num(v, "view_count")));
			}
			return true;
		} catch (Exception e) {
			System.err.println("[velo] videos: listing " + source + " failed: " + e.getMessage());
			return false;
		}
	}

	/** Full details (one yt-dlp run for a batch; unavailable/age-gated ones are simply missing). */
	private Map<String, JsonObject> metadata(List<String> ids) {
		Map<String, JsonObject> out = new HashMap<>();
		List<String> args = new ArrayList<>(List.of("--ignore-errors", "--skip-download", "--no-playlist", "--print",
				"%(.{id,title,description,channel,channel_id,channel_url,uploader,uploader_url,timestamp,duration,view_count,"
						+ "availability,age_limit,live_status,media_type})j"));
		for (String id : ids) {
			args.add("https://www.youtube.com/watch?v=" + id);
		}
		try {
			for (JsonObject o : runYtDlp(args, 60 + 20L * ids.size())) {
				String id = str(o, "id", null);
				if (id != null) {
					out.put(id, o);
				}
			}
		} catch (Exception e) {
			System.err.println("[velo] videos: lookup failed: " + e.getMessage());
		}
		return out;
	}

	/** Runs yt-dlp with stdout in a temp file (so the timeout really works) and returns each JSON line. */
	private List<JsonObject> runYtDlp(List<String> args, long timeoutSeconds) throws Exception {
		List<String> cmd = new ArrayList<>();
		cmd.add(ytDlp);
		cmd.add("--quiet");
		cmd.add("--no-warnings");
		cmd.addAll(args);
		Path out = Files.createTempFile("velo-videos", ".out");
		Path err = Files.createTempFile("velo-videos", ".err");
		try {
			Process p = new ProcessBuilder(cmd).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
			if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				throw new IOException("yt-dlp timed out");
			}
			List<JsonObject> result = new ArrayList<>();
			try (BufferedReader r = Files.newBufferedReader(out, StandardCharsets.UTF_8)) {
				String line;
				while ((line = r.readLine()) != null) {
					line = line.strip();
					if (line.startsWith("{")) {
						try {
							result.add(JsonParser.parseString(line).getAsJsonObject());
						} catch (RuntimeException ignored) {
						}
					}
				}
			}
			if (result.isEmpty() && p.exitValue() != 0) {
				String problem;
				try (var lines = Files.lines(err, StandardCharsets.UTF_8)) {
					problem = lines.filter(l -> l.startsWith("ERROR")).findFirst().orElse("yt-dlp exit " + p.exitValue());
				}
				throw new IOException(problem);
			}
			return result;
		} finally {
			Files.deleteIfExists(out);
			Files.deleteIfExists(err);
		}
	}

	/**
	 * The video's picture, re-encoded as JPEG (only an image is ever served from here): 640x360 for videos, 360x640 for
	 * Shorts (hq720 of a Short is the 9:16 frame pillarboxed in the middle, frame0 is the native vertical one).
	 */
	private boolean thumbnail(String id, boolean isShort) {
		int outW = isShort ? 360 : 640;
		int outH = isShort ? 640 : 360;
		for (String name : isShort ? List.of("hq720.jpg", "frame0.jpg") : List.of("hq720.jpg", "mqdefault.jpg")) {
			Path tmp = null;
			try {
				Files.createDirectories(artDir);
				tmp = Files.createTempFile(artDir, "dl-", ".tmp");
				HttpResponse<Path> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://i.ytimg.com/vi/" + id + "/" + name))
						.timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofFile(tmp));
				long size = Files.size(tmp);
				if (r.statusCode() != 200 || size < 2000 || size > 4 * 1024 * 1024) {
					continue;
				}
				java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(tmp.toFile());
				if (image == null) {
					continue;
				}
				int w = image.getWidth();
				int h = image.getHeight();
				int cw = Math.min(w, h * outW / outH);
				int ch = cw * outH / outW;
				int x = (w - cw) / 2;
				int y = (h - ch) / 2;
				java.awt.image.BufferedImage rgb = new java.awt.image.BufferedImage(outW, outH, java.awt.image.BufferedImage.TYPE_INT_RGB);
				java.awt.Graphics2D g = rgb.createGraphics();
				g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
				g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
				g.drawImage(image, 0, 0, outW, outH, x, y, x + cw, y + ch, null);
				g.dispose();
				image.flush();
				Path jpg = artDir.resolve(id + ".jpg.tmp");
				writeJpeg(rgb, jpg);
				Files.move(jpg, artDir.resolve(id + ".jpg"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				return true;
			} catch (Exception e) {
				// next size
			} finally {
				if (tmp != null) {
					try {
						Files.deleteIfExists(tmp);
					} catch (IOException ignored) {
					}
				}
			}
		}
		return false;
	}

	private static void writeJpeg(java.awt.image.BufferedImage image, Path to) throws IOException {
		javax.imageio.ImageWriter writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next();
		javax.imageio.ImageWriteParam param = writer.getDefaultWriteParam();
		param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
		param.setCompressionQuality(0.85f);
		try (var out = javax.imageio.ImageIO.createImageOutputStream(to.toFile())) {
			writer.setOutput(out);
			writer.write(null, new javax.imageio.IIOImage(image, null, null), param);
		} finally {
			writer.dispose();
		}
	}

	private static String str(JsonObject o, String key, String fallback) {
		return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
	}

	private static long num(JsonObject o, String key) {
		try {
			return o != null && o.has(key) && !o.get(key).isJsonNull() ? Math.round(o.get(key).getAsDouble()) : 0;
		} catch (RuntimeException e) {
			return 0;
		}
	}
}

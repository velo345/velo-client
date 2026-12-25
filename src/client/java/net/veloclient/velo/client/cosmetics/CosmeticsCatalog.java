package net.veloclient.velo.client.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.network.VeloServerClient;
import net.veloclient.velo.config.VeloPaths;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The server's cosmetics catalog (wings and capes) and their art, so a new pair or cape shows up
 * without a client update. The catalog is what's in the store plus whatever you own (testing items
 * the owner gave you included); items someone else wears are looked up one by one
 * ({@link #requestItem}) so a tester's wings are drawn for everyone.
 *
 * <p>The last catalog is kept in {@code cache/cosmetics/catalog.json} for offline starts; art is
 * cached under {@code cache/cosmetics/files/<sha256>} and checked against its hash. Nothing here
 * blocks the render thread: callers get null until a download is done and simply try again, and
 * {@link #version()} goes up whenever something new arrived.
 */
public final class CosmeticsCatalog {

	/** {@code slot}, {@code bone}, {@code mirrorBone}: bodywear only - where it's worn (see {@code WearManager}). */
	public record Item(String id, String type, String name, String description, int price, String collection, Integer accent,
			String style, Float scale, Float offsetY, boolean glow, Map<String, String> files, boolean inStore, Long availableUntil,
			String status, String slot, String bone, String mirrorBone) {
	}

	public record Collection(String id, String name, String tag, String description) {
	}

	/** A failed lookup or download is tried again after this (short: someone's cosmetics shouldn't stay hidden for minutes). */
	private static final long RETRY_MILLIS = 15_000;
	private static final int MAX_FILE_BYTES = 12 * 1024 * 1024;

	private static volatile Map<String, Item> items = Map.of();
	/** Items looked up one by one (worn by someone else), kept apart so a catalog refresh doesn't drop them. */
	private static final Map<String, Item> looked = new ConcurrentHashMap<>();
	private static volatile List<Collection> collections = List.of();
	private static volatile String featured;
	private static volatile boolean loaded;
	private static volatile int version;
	private static volatile long lastRefresh;
	private static final Map<String, Long> pending = new ConcurrentHashMap<>();
	private static final ExecutorService IO = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "velo-cosmetics");
		t.setDaemon(true);
		return t;
	});

	private CosmeticsCatalog() {
	}

	/** Goes up whenever the catalog, a looked-up item or a file arrived. */
	public static int version() {
		return version;
	}

	/** True once a catalog (from the server, or the cached one) is known. */
	public static boolean loaded() {
		return loaded;
	}

	public static List<Item> items() {
		return List.copyOf(items.values());
	}

	public static Optional<Item> item(String id) {
		Item item = items.get(id);
		return Optional.ofNullable(item != null ? item : looked.get(id));
	}

	/** Items looked up because someone else wears them. */
	public static List<Item> lookedUp() {
		return List.copyOf(looked.values());
	}

	public static List<Collection> collections() {
		return collections;
	}

	public static String featured() {
		return featured;
	}

	private static Path cacheDir() {
		return VeloPaths.root().resolve("cache").resolve("cosmetics");
	}

	/** Loads the cached catalog (first call) and fetches a fresh one (at most every 30 s unless {@code force}). */
	public static void refresh(boolean force) {
		if (!loaded) {
			try {
				Path cached = cacheDir().resolve("catalog.json");
				if (Files.exists(cached)) {
					apply(JsonParser.parseString(Files.readString(cached, StandardCharsets.UTF_8)).getAsJsonObject());
				}
			} catch (Exception e) {
				VeloClient.LOGGER.debug("Couldn't read the cached cosmetics catalog", e);
			}
		}
		long now = System.currentTimeMillis();
		if (!force && now - lastRefresh < 30_000 || VeloServerClient.serverBaseUrl() == null) {
			return;
		}
		lastRefresh = now;
		IO.execute(() -> {
			try {
				String body = get("/v1/cosmetics/catalog");
				JsonObject json = JsonParser.parseString(body).getAsJsonObject();
				apply(json);
				Files.createDirectories(cacheDir());
				Files.writeString(cacheDir().resolve("catalog.json"), body, StandardCharsets.UTF_8);
				// Fetch the art of everything listed now, so cards and models are there when needed - for cloaks with a card
				// only the card: the full 2048 px GIFs (~8 MB each, 170 MB for all) come when one is worn or opened.
				for (Item item : items.values()) {
					prefetch(item);
				}
				// the art that left the jar (RemoteAssets): the title/menu pictures for everyone, the rest of what you own
				RemoteAssets.prefetchPublic("textures/gui/title/");
				RemoteAssets.prefetchPublic("textures/skybox/preview/");
				RemoteAssets.prefetchPublic("textures/pets/thumb/");
				RemoteAssets.prefetchOwned();
			} catch (Exception e) {
				VeloClient.LOGGER.debug("Couldn't load the cosmetics catalog: {}", e.toString());
			}
		});
	}

	/** Store art of every item (cards, previews: public); everything else only of what you own - the server gives the
	 * rest only to its owners and to players who see it worn ({@code /v1/assets/file}), so asking for it would only be
	 * refused or answered with a small watermarked picture. */
	private static void prefetch(Item item) {
		java.util.Map<String, String> files = item.files();
		if (files == null) {
			return;
		}
		boolean owned = net.veloclient.velo.client.network.StoreClient.owns(item.id());
		if (owned) {
			files.values().forEach(CosmeticsCatalog::dropPreview); // bought since: the whole file now, not the watermarked stand-in
		}
		boolean cardOnly = "cape".equals(item.type()) && files.containsKey("card");
		files.forEach((role, sha) -> {
			boolean storeArt = "card".equals(role) || "preview".equals(role) || "sheet".equals(role) || "thumb".equals(role);
			if (storeArt || owned && (!cardOnly || "card".equals(role))) {
				file(sha);
			}
		});
		if (owned) {
			RemoteAssets.prefetchItem(item.id());
		}
	}

	/** Looks up an item that isn't in your catalog (someone else wears it); arrives later via {@link #version()}. */
	public static void requestItem(String id) {
		if (id == null || items.containsKey(id) || looked.containsKey(id) || VeloServerClient.serverBaseUrl() == null) {
			return;
		}
		Long since = pending.get("item:" + id);
		if (since != null && System.currentTimeMillis() - since < RETRY_MILLIS) {
			return;
		}
		pending.put("item:" + id, System.currentTimeMillis());
		IO.execute(() -> {
			try {
				Item item = parseItem(JsonParser.parseString(get("/v1/cosmetics/item?id="
						+ java.net.URLEncoder.encode(id, StandardCharsets.UTF_8))).getAsJsonObject());
				looked.put(id, item);
				item.files().values().forEach(CosmeticsCatalog::file); // someone wears it: the full art is needed
				version++;
			} catch (Exception e) {
				VeloClient.LOGGER.debug("Couldn't look up cosmetic {}: {}", id, e.toString());
			}
		});
	}

	/** How long a watermarked preview (art you don't own) is used before the full file is asked for again. */
	private static final long PREVIEW_MILLIS = 5 * 60_000;

	/**
	 * The cached file for a hash, or null (then it's downloaded in the background - ask again later). Content-addressed and
	 * shared with the launcher: {@code <velo root>/cache/cosmetics/files/<sha256>}. Art the server only shows you as a
	 * small watermarked picture (a cosmetic you don't own, nobody near you wears) is {@code <sha256>.preview} - never taken
	 * for the file itself, asked for again after a few minutes (bought meanwhile?). Check {@link #isPreview}.
	 */
	/** Forgets the watermarked stand-in of a file (the item is yours now): the next ask downloads the file itself. */
	static void dropPreview(String sha256) {
		if (sha256 == null || HAVE.containsKey(sha256) || !sha256.matches("[0-9a-f]{64}")) {
			return;
		}
		try {
			if (Files.deleteIfExists(cacheDir().resolve("files").resolve(sha256 + ".preview"))) {
				pending.remove(sha256);
			}
		} catch (java.io.IOException ignored) {
		}
	}

	/** Files known to be in the cache (content-addressed, so they never change). */
	private static final java.util.Map<String, Path> HAVE = new java.util.concurrent.ConcurrentHashMap<>();

	private record Missing(long checked, Path preview) {
	}

	private static final java.util.Map<String, Missing> MISSING = new java.util.concurrent.ConcurrentHashMap<>();

	public static Path file(String sha256) {
		Path file = file(sha256, false);
		return isPreview(file) ? null : file;
	}

	/** {@link #file(String)}, but with {@code allowPreview} the watermarked stand-in counts (textures only - it's a small PNG). */
	public static Path file(String sha256, boolean allowPreview) {
		Path have = sha256 == null ? null : HAVE.get(sha256);
		if (have != null) {
			return have; // asked every frame for every drawn texture: no file check once it's there
		}
		if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
			return null;
		}
		// missing files are asked for every frame as well: look at the disk twice a second, not every time
		Missing last = MISSING.get(sha256);
		if (last != null && System.currentTimeMillis() - last.checked() < 500) {
			return allowPreview ? last.preview() : null;
		}
		Path path = cacheDir().resolve("files").resolve(sha256);
		if (Files.exists(path)) {
			HAVE.put(sha256, path);
			return path;
		}
		Path preview = cacheDir().resolve("files").resolve(sha256 + ".preview");
		long previewAge = previewAge(preview);
		Long since = pending.get(sha256);
		if (since != null && (since == 0L || System.currentTimeMillis() - since < RETRY_MILLIS) || VeloServerClient.serverBaseUrl() == null
				|| previewAge >= 0 && previewAge < PREVIEW_MILLIS) {
			MISSING.put(sha256, new Missing(System.currentTimeMillis(), previewAge >= 0 ? preview : null));
			return allowPreview && previewAge >= 0 ? preview : null;
		}
		MISSING.put(sha256, new Missing(System.currentTimeMillis(), previewAge >= 0 ? preview : null));
		pending.put(sha256, 0L);
		IO.execute(() -> {
			try {
				// /v1/assets/file: public art for anyone, a cosmetic's own art with the session (AssetRoutes on the server)
				HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(VeloServerClient.serverBaseUrl() + "/v1/assets/file/" + sha256))
						.timeout(Duration.ofSeconds(60)).GET();
				String token = VeloServerClient.sessionToken();
				if (token != null) {
					request.header("Authorization", "Bearer " + token);
				}
				HttpResponse<byte[]> response = VeloServerClient.HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
				byte[] bytes = response.body();
				boolean lowRes = response.statusCode() == 200 && response.headers().firstValue("X-Velo-Preview").isPresent();
				if (response.statusCode() != 200 || bytes.length > MAX_FILE_BYTES
						|| !lowRes && !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(sha256)) {
					throw new java.io.IOException("bad download (HTTP " + response.statusCode() + ")");
				}
				Path target = lowRes ? preview : path;
				Files.createDirectories(target.getParent());
				Path tmp = Files.createTempFile(target.getParent(), "dl", ".tmp");
				Files.write(tmp, bytes);
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				if (!lowRes) {
					Files.deleteIfExists(preview);
				}
				pending.remove(sha256);
				MISSING.remove(sha256);
				version++;
				// An owned server-only cape can be put in the library now.
				net.veloclient.velo.client.store.StoreRestore.scheduleRestore();
			} catch (Exception e) {
				pending.put(sha256, System.currentTimeMillis());
				VeloClient.LOGGER.debug("Couldn't download cosmetic file {}: {}", sha256, e.toString());
			}
		});
		return allowPreview && previewAge >= 0 ? preview : null;
	}

	/** Whether {@link #file} gave the watermarked stand-in rather than the file itself. */
	public static boolean isPreview(Path file) {
		return file != null && file.getFileName().toString().endsWith(".preview");
	}

	private static long previewAge(Path preview) {
		// File.lastModified answers 0 for a missing file; Files.getLastModifiedTime throws (with a stack trace) every time
		long modified = preview.toFile().lastModified();
		return modified == 0 ? -1 : System.currentTimeMillis() - modified;
	}

	// ---- Parsing ----

	private static void apply(JsonObject json) {
		Map<String, Item> map = new LinkedHashMap<>();
		for (JsonElement element : json.getAsJsonArray("items")) {
			Item item = parseItem(element.getAsJsonObject());
			map.put(item.id(), item);
		}
		List<Collection> list = new ArrayList<>();
		if (json.has("collections")) {
			for (JsonElement element : json.getAsJsonArray("collections")) {
				JsonObject c = element.getAsJsonObject();
				list.add(new Collection(c.get("id").getAsString(), c.get("name").getAsString(), string(c, "tag", "COLLECTION"), string(c, "description", "")));
			}
		}
		items = map;
		collections = List.copyOf(list);
		featured = string(json, "featured", null);
		loaded = true;
		version++;
	}

	/** Items' inline models (shields: their cuboids), by item id - kept beside {@link Item}, which only names bodywear bones. */
	private static final Map<String, JsonObject> MODELS = new ConcurrentHashMap<>();

	/** The inline {@code model} of a catalog item, or null. */
	public static JsonObject model(String id) {
		return id == null ? null : MODELS.get(id);
	}

	private static Item parseItem(JsonObject o) {
		if (has(o, "model") && o.get("model").isJsonObject() && has(o, "id")) {
			MODELS.put(o.get("id").getAsString(), o.getAsJsonObject("model"));
		}
		Map<String, String> files = new LinkedHashMap<>();
		if (o.has("files") && o.get("files").isJsonObject()) {
			o.getAsJsonObject("files").entrySet().forEach(e -> files.put(e.getKey(), e.getValue().getAsString()));
		}
		Integer accent = null;
		String accentText = string(o, "accent", null);
		if (accentText != null && accentText.matches("#[0-9a-fA-F]{6}")) {
			accent = 0xFF000000 | Integer.parseInt(accentText.substring(1), 16);
		}
		return new Item(o.get("id").getAsString(), string(o, "type", "wings"), string(o, "name", o.get("id").getAsString()),
				string(o, "description", ""), has(o, "price") ? o.get("price").getAsInt() : 0, string(o, "collection", null), accent,
				string(o, "style", null), has(o, "scale") ? o.get("scale").getAsFloat() : null,
				has(o, "offsetY") ? o.get("offsetY").getAsFloat() : null, has(o, "glow") && o.get("glow").getAsBoolean(), Map.copyOf(files),
				has(o, "inStore") && o.get("inStore").getAsBoolean(), has(o, "availableUntil") ? o.get("availableUntil").getAsLong() : null,
				string(o, "status", null), string(o, "slot", null),
				has(o, "model") && o.get("model").isJsonObject() ? string(o.getAsJsonObject("model"), "bone", null) : null,
				has(o, "model") && o.get("model").isJsonObject() ? string(o.getAsJsonObject("model"), "mirror", null) : null);
	}

	private static boolean has(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull();
	}

	private static String string(JsonObject o, String key, String fallback) {
		return has(o, key) ? o.get(key).getAsString() : fallback;
	}

	private static String get(String path) throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(VeloServerClient.serverBaseUrl() + path))
				.header("Accept", "application/json").timeout(Duration.ofSeconds(20)).GET();
		String token = VeloServerClient.sessionToken();
		if (token != null) {
			builder.header("Authorization", "Bearer " + token);
		}
		HttpResponse<String> response = VeloServerClient.HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() / 100 != 2) {
			throw new VeloServerClient.HttpStatusException(response.statusCode(), response.body());
		}
		return response.body();
	}
}

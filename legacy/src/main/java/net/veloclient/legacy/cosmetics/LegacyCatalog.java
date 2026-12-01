package net.veloclient.legacy.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.VeloPaths;
import net.veloclient.legacy.net.VeloNetwork;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The server's cosmetics catalog for 1.8.9, sharing the modern client's cache ({@code cache/cosmetics}): item
 * entries from {@code catalog.json}, art by sha256 in {@code files/}, each download checked against its hash.
 */
public final class LegacyCatalog {

	public record Item(String id, String type, String style, float scale, float offsetY, String slot, String bone, String mirrorBone,
			Map<String, String> files) {
	}

	private static final ExecutorService IO = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "velo-cosmetics");
		t.setDaemon(true);
		return t;
	});
	private static volatile Map<String, Item> items = Map.of();
	private static final Map<String, Long> PENDING = new ConcurrentHashMap<>();
	private static volatile boolean started;

	private LegacyCatalog() {
	}

	private static Path dir() {
		return VeloPaths.cache("cosmetics");
	}

	private static void start() {
		if (started) {
			return;
		}
		started = true;
		JsonObject cached = Json.read(dir().resolve("catalog.json"));
		if (cached != null) {
			apply(cached);
		}
		IO.execute(() -> {
			try {
				if (VeloNetwork.base() == null) {
					return;
				}
				HttpResponse<String> response = VeloNetwork.HTTP.send(HttpRequest.newBuilder(URI.create(VeloNetwork.base() + "/v1/cosmetics/catalog"))
						.timeout(Duration.ofSeconds(20)).GET().build(), HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() == 200) {
					apply(Json.parse(response.body()));
					Files.createDirectories(dir());
					Files.write(dir().resolve("catalog.json"), response.body().getBytes(StandardCharsets.UTF_8));
				}
			} catch (Exception e) {
				VeloLegacy.LOGGER.debug("Couldn't load the cosmetics catalog: {}", e.toString());
			}
		});
	}

	private static void apply(JsonObject json) {
		Map<String, Item> map = new HashMap<>();
		for (JsonElement element : json.getAsJsonArray("items")) {
			JsonObject o = element.getAsJsonObject();
			Map<String, String> files = new HashMap<>();
			if (o.has("files") && o.get("files").isJsonObject()) {
				o.getAsJsonObject("files").entrySet().forEach(e -> files.put(e.getKey(), e.getValue().getAsString()));
			}
			JsonObject model = o.has("model") && o.get("model").isJsonObject() ? o.getAsJsonObject("model") : null;
			String id = Json.string(o, "id");
			map.put(id, new Item(id, Json.string(o, "type"), Json.string(o, "style"), number(o, "scale", 1f), number(o, "offsetY", 0f),
					Json.string(o, "slot"), model == null ? null : Json.string(model, "bone"), model == null ? null : Json.string(model, "mirror"),
					files));
		}
		items = map;
	}

	private static float number(JsonObject o, String key, float fallback) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsFloat() : fallback;
	}

	/** The item with this full id ({@code wings_phoenix}, {@code wear_top_hat}), or null. */
	public static Item item(String id) {
		start();
		return items.get(id);
	}

	/** The cached file for a hash, or null while it downloads. */
	public static Path file(String sha256) {
		if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
			return null;
		}
		Path path = dir().resolve("files").resolve(sha256);
		if (Files.exists(path)) {
			return path;
		}
		Long since = PENDING.get(sha256);
		if (since != null && (since == 0L || System.currentTimeMillis() - since < 15_000) || VeloNetwork.base() == null) {
			return null;
		}
		PENDING.put(sha256, 0L);
		IO.execute(() -> {
			try {
				HttpResponse<byte[]> response = VeloNetwork.HTTP.send(HttpRequest.newBuilder(URI.create(VeloNetwork.base() + "/v1/cosmetics/file/" + sha256))
						.timeout(Duration.ofSeconds(60)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
				byte[] bytes = response.body();
				if (response.statusCode() != 200 || bytes.length > 12 * 1024 * 1024 || !hex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(sha256)) {
					throw new java.io.IOException("bad download (HTTP " + response.statusCode() + ")");
				}
				Files.createDirectories(path.getParent());
				Path tmp = Files.createTempFile(path.getParent(), "dl", ".tmp");
				Files.write(tmp, bytes);
				Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				PENDING.remove(sha256);
			} catch (Exception e) {
				PENDING.put(sha256, System.currentTimeMillis());
				VeloLegacy.LOGGER.debug("Couldn't download cosmetic file {}: {}", sha256, e.toString());
			}
		});
		return null;
	}

	private static String hex(byte[] bytes) {
		StringBuilder b = new StringBuilder();
		for (byte x : bytes) {
			b.append(String.format("%02x", x & 255));
		}
		return b.toString();
	}
}

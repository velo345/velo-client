package net.veloclient.velo.client.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.cosmetics.CapeDefinition;
import net.veloclient.velo.client.cosmetics.CapeManager;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The Locker's cloak tabs on the Velo server: your uploads with their review state ("My Uploads") and the Community
 * gallery (server {@code CloakRoutes}). Everything runs on one background thread; callers get the result back on the
 * render thread and the screen redraws from the cached lists.
 *
 * <p>Your own cloaks are matched to their server record by the SHA-256 of the bundle's {@code texture.png} /
 * {@code frames.gif} (the server keeps it as {@code source}, since it re-encodes PNGs). A Community cloak you wear is a
 * library bundle whose {@code sourceItemId} is its {@code custom:<hash>} - published as is, so others see it.
 */
public final class CloakLibraryClient {

	public static final String COMMUNITY_PREFIX = "custom:";

	public record Upload(String hash, String capeId, String source, String name, boolean animated, String status, String reason,
			boolean shared, int worn) {
		public boolean approved() {
			return "approved".equals(status);
		}

		public boolean rejected() {
			return "rejected".equals(status);
		}
	}

	public record Community(String hash, String capeId, String name, boolean animated, String uploader, int worn) {
	}

	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "velo-cloak-library");
		t.setDaemon(true);
		return t;
	});
	private static final Map<String, String> LOCAL_SHA = new ConcurrentHashMap<>();
	/** Bundles already sent this session (or refused): not tried again every time the tab opens. */
	private static final Set<String> TRIED = ConcurrentHashMap.newKeySet();

	private static volatile List<Upload> mine = List.of();
	private static volatile boolean mineLoaded;
	private static volatile List<Community> community = List.of();
	private static volatile boolean communityLoading;
	private static volatile String communityError;
	private static volatile String lastCommunityKey = "";
	private static volatile long changes;

	private CloakLibraryClient() {
	}

	/** Bumped whenever a list changed - a screen re-lays out when it sees a new value. */
	public static long changes() {
		return changes;
	}

	public static boolean signedIn() {
		return VeloServerClient.serverBaseUrl() != null && VeloServerClient.sessionToken() != null;
	}

	public static List<Upload> mine() {
		return mine;
	}

	public static boolean mineLoaded() {
		return mineLoaded;
	}

	public static List<Community> community() {
		return community;
	}

	public static boolean communityLoading() {
		return communityLoading;
	}

	public static String communityError() {
		return communityError;
	}

	/** A Community cloak in the library ({@code sourceItemId = custom:<hash>}). */
	public static boolean isCommunity(CapeDefinition definition) {
		return definition.sourceItemId() != null && definition.sourceItemId().startsWith(COMMUNITY_PREFIX);
	}

	/** Your own picture (not bought, not from Community). */
	public static boolean isOwnUpload(CapeDefinition definition) {
		return definition.sourceItemId() == null || definition.sourceItemId().isBlank();
	}

	public static String thumbUrl(String hash) {
		String base = VeloServerClient.serverBaseUrl();
		return base == null ? null : base + "/v1/cape/thumb/" + hash;
	}

	/** The server record of one of your own cloaks, or null (not uploaded yet / not signed in / still being matched). */
	public static Upload statusFor(CapeDefinition definition) {
		String sha = LOCAL_SHA.get(definition.bundleFile().toString());
		if (sha == null) {
			// read off the render thread; the screen redraws when it's known
			if (HASHING.add(definition.bundleFile().toString())) {
				WORKER.submit(() -> {
					if (localSha(definition) != null) {
						changes++;
					}
				});
			}
			return null;
		}
		return match(sha);
	}

	private static Upload match(String sha) {
		for (Upload u : mine) {
			if (sha.equals(u.source()) || sha.equals(u.hash())) {
				return u;
			}
		}
		return null;
	}

	private static final Set<String> HASHING = ConcurrentHashMap.newKeySet();

	/** Loads your uploads, then sends the own cloaks the server doesn't have yet and syncs renamed ones. */
	public static void refreshMine() {
		// the library map belongs to the render thread: take the own cloaks now
		List<CapeDefinition> own = CapeManager.library().values().stream().filter(CloakLibraryClient::isOwnUpload).toList();
		WORKER.submit(() -> {
			if (!loadMine()) {
				return;
			}
			for (CapeDefinition def : own) {
				String sha = localSha(def);
				Upload known = sha == null ? null : match(sha);
				if (known == null && sha != null && TRIED.add(sha)) {
					upload(def);
				} else if (known != null && !known.name().equals(def.name()) && TRIED.add("name:" + known.hash() + ":" + def.name())) {
					JsonObject body = new JsonObject();
					body.addProperty("hash", known.hash());
					body.addProperty("name", def.name());
					post("/v1/cloaks/rename", body);
				}
			}
			loadMine();
		});
	}

	/** Sends a cloak you just made to your uploads (it waits for review before it can be in Community). */
	public static void uploadSoon(CapeDefinition definition) {
		WORKER.submit(() -> {
			if (upload(definition)) {
				loadMine();
			}
		});
	}

	public static void setShared(Upload upload, boolean shared, Runnable done) {
		WORKER.submit(() -> {
			JsonObject body = new JsonObject();
			body.addProperty("hash", upload.hash());
			body.addProperty("shared", shared);
			post("/v1/cloaks/share", body);
			loadMine();
			onRenderThread(done);
		});
	}

	/** Deletes your upload on the server too (the local bundle is the caller's). */
	public static void deleteUpload(Upload upload) {
		WORKER.submit(() -> {
			JsonObject body = new JsonObject();
			body.addProperty("hash", upload.hash());
			post("/v1/cloaks/delete", body);
			loadMine();
		});
	}

	public static void report(Community cloak, String reason, Consumer<String> done) {
		WORKER.submit(() -> {
			JsonObject body = new JsonObject();
			body.addProperty("hash", cloak.hash());
			body.addProperty("reason", reason);
			String error = post("/v1/cloaks/report", body);
			onRenderThread(() -> done.accept(error));
		});
	}

	/** Loads a page of Community (newest or popular, optionally searched); same query again within a minute is skipped. */
	public static void loadCommunity(String sort, String query, boolean force) {
		String key = sort + "|" + query + "|" + System.currentTimeMillis() / 60_000;
		if (!force && key.equals(lastCommunityKey) || communityLoading) {
			return;
		}
		lastCommunityKey = key;
		communityLoading = true;
		WORKER.submit(() -> {
			try {
				String base = VeloServerClient.serverBaseUrl();
				if (base == null) {
					communityError = "Turn on Velo Network to see Community cloaks";
					return;
				}
				String url = base + "/v1/cloaks/community?limit=96&sort=" + enc(sort) + (query == null || query.isBlank() ? "" : "&q=" + enc(query.strip()));
				HttpResponse<String> response = VeloServerClient.HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build(),
						HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() / 100 != 2) {
					communityError = response.statusCode() == 429 ? "Slow down a little - try again in a moment" : "Community isn't available right now";
					return;
				}
				List<Community> out = new ArrayList<>();
				for (JsonElement e : JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("cloaks")) {
					JsonObject o = e.getAsJsonObject();
					out.add(new Community(o.get("hash").getAsString(), o.get("capeId").getAsString(), o.get("name").getAsString(),
							o.get("animated").getAsBoolean(), o.has("uploader") && !o.get("uploader").isJsonNull() ? o.get("uploader").getAsString() : "",
							o.get("worn").getAsInt()));
				}
				community = List.copyOf(out);
				communityError = null;
			} catch (Exception e) {
				communityError = "Can't reach the Velo server";
			} finally {
				communityLoading = false;
				changes++;
			}
		});
	}

	/** The library bundle of a Community cloak you already have, or null. */
	public static CapeDefinition bundleOf(Community cloak) {
		for (CapeDefinition def : CapeManager.library().values()) {
			if (cloak.capeId().equals(def.sourceItemId())) {
				return def;
			}
		}
		return null;
	}

	/** Wears a Community cloak: downloads it into the library once (render thread gets the bundle, or an error text). */
	public static void wear(Community cloak, Consumer<CapeDefinition> done, Consumer<String> failed) {
		CapeDefinition have = bundleOf(cloak);
		if (have != null) {
			done.accept(have);
			return;
		}
		WORKER.submit(() -> {
			try {
				String base = VeloServerClient.serverBaseUrl();
				if (base == null) {
					throw new java.io.IOException("Turn on Velo Network first");
				}
				HttpResponse<byte[]> response = VeloServerClient.HTTP.send(HttpRequest.newBuilder(URI.create(base + "/v1/cape/" + cloak.hash()))
						.timeout(Duration.ofSeconds(60)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
				if (response.statusCode() / 100 != 2) {
					throw new java.io.IOException(response.statusCode() == 404 ? "That cloak isn't available any more" : "Download failed (HTTP " + response.statusCode() + ")");
				}
				byte[] bytes = response.body();
				onRenderThread(() -> {
					try {
						done.accept(CapeManager.importCommunity(cloak.name(), bytes, cloak.animated(), cloak.capeId()));
					} catch (Exception e) {
						failed.accept("Couldn't add it: " + e.getMessage());
					}
				});
			} catch (Exception e) {
				onRenderThread(() -> failed.accept(e.getMessage() == null ? "Can't reach the Velo server" : e.getMessage()));
			}
		});
	}

	// ---- internals (worker thread) ----

	private static boolean loadMine() {
		String base = VeloServerClient.serverBaseUrl();
		String token = VeloServerClient.sessionToken();
		if (base == null || token == null) {
			return false;
		}
		try {
			HttpResponse<String> response = VeloServerClient.HTTP.send(HttpRequest.newBuilder(URI.create(base + "/v1/cloaks/mine"))
					.header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() / 100 != 2) {
				return false;
			}
			List<Upload> out = new ArrayList<>();
			for (JsonElement e : JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("uploads")) {
				JsonObject o = e.getAsJsonObject();
				out.add(new Upload(o.get("hash").getAsString(), o.get("capeId").getAsString(), str(o, "source"), o.get("name").getAsString(),
						o.get("animated").getAsBoolean(), o.get("status").getAsString(), str(o, "reason"), o.get("shared").getAsBoolean(),
						o.get("worn").getAsInt()));
			}
			mine = List.copyOf(out);
			mineLoaded = true;
			changes++;
			return true;
		} catch (Exception e) {
			VeloClient.LOGGER.debug("Cloak uploads couldn't be loaded", e);
			return false;
		}
	}

	private static boolean upload(CapeDefinition definition) {
		String base = VeloServerClient.serverBaseUrl();
		String token = VeloServerClient.sessionToken();
		if (base == null || token == null || definition.animated() && !net.veloclient.velo.client.namestyle.NameStyles.plus()) {
			return false;   // animated uploads are a Velo+ perk (the server says so too)
		}
		try {
			byte[] bytes = CapeManager.readBundleEntryBytes(definition, definition.animated() ? "frames.gif" : "texture.png");
			String url = base + "/v1/cape/upload?library=1&shared=" + (VeloServerClient.shareCustomCapes ? "1" : "0") + "&name=" + enc(definition.name());
			HttpResponse<String> response = VeloServerClient.HTTP.send(HttpRequest.newBuilder(URI.create(url))
					.header("Authorization", "Bearer " + token)
					.header("Content-Type", definition.animated() ? "image/gif" : "image/png")
					.timeout(Duration.ofSeconds(60))
					.POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() / 100 != 2) {
				VeloClient.LOGGER.info("Cloak upload refused ({}): {}", response.statusCode(), response.body());
				return false;
			}
			return true;
		} catch (Exception e) {
			VeloClient.LOGGER.debug("Cloak upload failed", e);
			return false;
		}
	}

	/** POSTs JSON with your session; returns null when it worked, else the server's message. */
	private static String post(String path, JsonObject body) {
		String base = VeloServerClient.serverBaseUrl();
		String token = VeloServerClient.sessionToken();
		if (base == null || token == null) {
			return "Not connected to Velo Network";
		}
		try {
			HttpResponse<String> response = VeloServerClient.HTTP.send(HttpRequest.newBuilder(URI.create(base + path))
					.header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
					.timeout(Duration.ofSeconds(15)).POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
					HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() / 100 == 2) {
				return null;
			}
			try {
				return JsonParser.parseString(response.body()).getAsJsonObject().get("error").getAsString();
			} catch (RuntimeException e) {
				return "Request failed (HTTP " + response.statusCode() + ")";
			}
		} catch (Exception e) {
			return "Can't reach the Velo server";
		}
	}

	/** The texture bytes of a bundle never change (a rename rewrites only meta/physics), so the path is the key. */
	private static String localSha(CapeDefinition definition) {
		String key = definition.bundleFile().toString();
		String known = LOCAL_SHA.get(key);
		if (known != null) {
			return known;
		}
		try {
			byte[] bytes = CapeManager.readBundleEntryBytes(definition, definition.animated() ? "frames.gif" : "texture.png");
			String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
			LOCAL_SHA.put(key, sha);
			return sha;
		} catch (Exception e) {
			return null;
		}
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
	}

	private static String enc(String s) {
		return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
	}

	private static void onRenderThread(Runnable r) {
		if (r != null) {
			net.minecraft.client.MinecraftClient.getInstance().execute(r);
		}
	}
}

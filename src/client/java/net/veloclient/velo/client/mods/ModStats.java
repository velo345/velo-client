package net.veloclient.velo.client.mods;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipFile;

/**
 * Who made an installed mod and how often it was downloaded, for the mod screen. The author comes from the mod's own jar;
 * the downloads from Modrinth, which is asked which of its projects each file is (by the file's checksum, the same way
 * the launcher recognises mods). Mods that are not on Modrinth show no number. Everything happens in the background.
 */
public final class ModStats {

	/** {@code downloads} 0 and empty ids: not known (not on Modrinth, or it could not be asked). */
	public record Info(String author, long downloads, String projectId, String iconUrl) {
	}

	private static final String API = "https://api.modrinth.com/v2";
	private static final Map<String, Info> KNOWN = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

	private ModStats() {
	}

	/** What is known so far, by mod id; null until the folder's answer is in. */
	public static Info of(String id) {
		return KNOWN.get(id);
	}

	/** Looks a mods folder up; again only once its files changed. */
	public static void ask(Path mods) {
		if (!ASKED.add(mods + "@" + LauncherProfiles.stamp(mods))) {
			return;
		}
		Thread.ofVirtual().start(() -> {
			Map<String, String> idByHash = new HashMap<>();
			for (LauncherProfiles.ModFile file : LauncherProfiles.files(mods)) {
				String id = file.mod().id();
				if (KNOWN.containsKey(id)) {
					continue;
				}
				KNOWN.put(id, new Info(author(file.jar()), 0, "", ""));
				String hash = sha1(file.jar());
				if (hash != null) {
					idByHash.put(hash, id);
				}
			}
			if (!idByHash.isEmpty()) {
				downloads(idByHash);
			}
		});
	}

	private static void downloads(Map<String, String> idByHash) {
		try {
			HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
			JsonObject body = new JsonObject();
			JsonArray hashes = new JsonArray();
			idByHash.keySet().forEach(hashes::add);
			body.add("hashes", hashes);
			body.addProperty("algorithm", "sha1");
			JsonObject versions = JsonParser.parseString(send(http, request(API + "/version_files").header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build())).getAsJsonObject();
			Map<String, String> idByProject = new HashMap<>();
			versions.entrySet().forEach(e -> idByProject.put(e.getValue().getAsJsonObject().get("project_id").getAsString(), idByHash.get(e.getKey())));
			if (idByProject.isEmpty()) {
				return;
			}
			JsonArray ids = new JsonArray();
			idByProject.keySet().forEach(ids::add);
			for (JsonElement e : JsonParser.parseString(send(http, request(API + "/projects?ids="
					+ URLEncoder.encode(ids.toString(), StandardCharsets.UTF_8)).GET().build())).getAsJsonArray()) {
				JsonObject project = e.getAsJsonObject();
				String id = idByProject.get(project.get("id").getAsString());
				if (id != null) {
					var icon = project.get("icon_url");
					KNOWN.computeIfPresent(id, (key, known) -> new Info(known.author(), project.get("downloads").getAsLong(),
							project.get("id").getAsString(), icon == null || icon.isJsonNull() ? "" : icon.getAsString()));
				}
			}
		} catch (Exception ignored) {
			// authors only then
		}
	}

	private static HttpRequest.Builder request(String url) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", "VeloClient/"
				+ FabricLoader.getInstance().getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev")
				+ " (velo-client.com)");
	}

	private static String send(HttpClient http, HttpRequest request) throws Exception {
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("Modrinth answered " + response.statusCode());
		}
		return response.body();
	}

	private static String sha1(Path jar) {
		try (InputStream in = Files.newInputStream(jar)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-1");
			byte[] block = new byte[64 * 1024];
			for (int read; (read = in.read(block)) > 0;) {
				digest.update(block, 0, read);
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (Exception e) {
			return null;
		}
	}

	/** The first author in fabric.mod.json (a name, or an object with one), with "+n" for more. */
	private static String author(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			var entry = zip.getEntry("fabric.mod.json");
			try (InputStream in = zip.getInputStream(entry)) {
				JsonArray authors = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject()
						.getAsJsonArray("authors");
				if (authors == null || authors.isEmpty()) {
					return "";
				}
				JsonElement first = authors.get(0);
				String name = first.isJsonObject() ? first.getAsJsonObject().get("name").getAsString() : first.getAsString();
				return authors.size() > 1 ? name + " +" + (authors.size() - 1) : name;
			}
		} catch (Exception e) {
			return "";
		}
	}
}

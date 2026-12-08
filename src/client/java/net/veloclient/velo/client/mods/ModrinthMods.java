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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

/**
 * Fabric mods from Modrinth for one Minecraft version and mods folder (the running game's, or another launcher
 * profile's): search, and fetch a mod with the libraries it requires into a staging folder. Only files from Modrinth's own download host, each checked against Modrinth's SHA-1. Putting them
 * into the game is LiveSwitch's job. Everything here blocks: call it off the render thread.
 */
public final class ModrinthMods {

	public record Found(String projectId, String slug, String title, String author, String description, long downloads, String iconUrl) {
	}

	private static final String API = "https://api.modrinth.com/v2";
	private static final String FILES = "https://cdn.modrinth.com/";
	private static final String FABRIC_API = "P7dR8mSH";
	private static final int MOST_FILES = 12;
	private static final long MOST_BYTES = 150L * 1024 * 1024;
	public static final int PAGE = 20;

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL).build();

	/** Where mods are meant to go. {@code installed}: whether a mod id is there already. */
	public record Target(String gameVersion, Path mods, java.util.function.Predicate<String> installed) {
	}

	public static Target running() {
		return new Target(gameVersion(), FabricLoader.getInstance().getGameDir().resolve("mods"), id -> FabricLoader.getInstance().isModLoaded(id));
	}

	private ModrinthMods() {
	}

	public static String gameVersion() {
		return FabricLoader.getInstance().getModContainer("minecraft").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
	}

	/** Client mods for this version; the most downloaded ones while nothing is typed. */
	public static List<Found> search(String query, int offset, String version) throws Exception {
		String facets = "[[\"project_type:mod\"],[\"categories:fabric\"],[\"versions:" + version + "\"],"
				+ "[\"client_side:required\",\"client_side:optional\"]]";
		String url = API + "/search?limit=" + PAGE + "&offset=" + offset + "&index=" + (query.isBlank() ? "downloads" : "relevance")
				+ "&facets=" + enc(facets) + (query.isBlank() ? "" : "&query=" + enc(query));
		List<Found> out = new ArrayList<>();
		for (JsonElement e : JsonParser.parseString(get(url)).getAsJsonObject().getAsJsonArray("hits")) {
			JsonObject o = e.getAsJsonObject();
			out.add(new Found(str(o, "project_id"), str(o, "slug"), str(o, "title"), str(o, "author"), str(o, "description"),
					o.has("downloads") ? o.get("downloads").getAsLong() : 0, str(o, "icon_url")));
		}
		return out;
	}

	/** A project's page as Modrinth tells it: description, links, pictures. */
	public static JsonObject project(String idOrSlug) throws Exception {
		return JsonParser.parseString(get(API + "/project/" + enc(idOrSlug))).getAsJsonObject();
	}

	/** Its Fabric versions for this Minecraft version, newest first. */
	public static JsonArray versions(String idOrSlug, String gameVersion) throws Exception {
		return JsonParser.parseString(get(API + "/project/" + enc(idOrSlug) + "/version?loaders=" + enc("[\"fabric\"]")
				+ "&game_versions=" + enc("[\"" + gameVersion + "\"]"))).getAsJsonArray();
	}

	/** The mod and the required libraries that are not there yet, downloaded. Empty: it is all installed already. */
	public static List<Path> fetch(String projectId, Target target) throws Exception {
		Path staging = FabricLoader.getInstance().getConfigDir().resolve("velo-client").resolve("modrinth");
		Files.createDirectories(staging);
		List<Path> files = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		List<String> waiting = new ArrayList<>(List.of("project:" + projectId));
		try {
			while (!waiting.isEmpty()) {
				String next = waiting.remove(0);
				JsonObject version = next.startsWith("version:")
						? JsonParser.parseString(get(API + "/version/" + enc(next.substring(8)))).getAsJsonObject()
						: newest(next.substring(8), target.gameVersion());
				if (!seen.add(str(version, "project_id"))) {
					continue;
				}
				if (seen.size() > MOST_FILES) {
					throw new IllegalStateException("That mod needs too many others - add it in the launcher");
				}
				Path file = download(version, staging, target);
				if (file == null) {
					continue; // installed already, and so is what it needs
				}
				files.add(file);
				for (JsonElement d : version.getAsJsonArray("dependencies")) {
					JsonObject dependency = d.getAsJsonObject();
					if (!"required".equals(str(dependency, "dependency_type")) || FABRIC_API.equals(str(dependency, "project_id"))) {
						continue;
					}
					if (!str(dependency, "project_id").isEmpty() && !seen.contains(str(dependency, "project_id"))) {
						waiting.add("project:" + str(dependency, "project_id"));
					} else if (!str(dependency, "version_id").isEmpty()) {
						waiting.add("version:" + str(dependency, "version_id"));
					}
				}
			}
			return files;
		} catch (Exception e) {
			files.forEach(ModrinthMods::discard);
			throw e;
		}
	}

	public static void discard(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (Exception ignored) {
			// overwritten by the next download of the same file
		}
	}

	private static JsonObject newest(String projectId, String gameVersion) throws Exception {
		JsonArray versions = JsonParser.parseString(get(API + "/project/" + enc(projectId) + "/version?loaders=" + enc("[\"fabric\"]")
				+ "&game_versions=" + enc("[\"" + gameVersion + "\"]"))).getAsJsonArray();
		if (versions.isEmpty()) {
			throw new IllegalStateException("A mod it needs has no build for " + gameVersion);
		}
		for (JsonElement v : versions) {
			if ("release".equals(str(v.getAsJsonObject(), "version_type"))) {
				return v.getAsJsonObject();
			}
		}
		return versions.get(0).getAsJsonObject();
	}

	/** Null when a mod with the jar's id is there already, or its file is in the mods folder. */
	private static Path download(JsonObject version, Path staging, Target into) throws Exception {
		JsonObject file = null;
		for (JsonElement f : version.getAsJsonArray("files")) {
			if (file == null || f.getAsJsonObject().get("primary").getAsBoolean()) {
				file = f.getAsJsonObject();
			}
		}
		if (file == null) {
			throw new IllegalStateException("There is no file to download");
		}
		String name = str(file, "filename");
		String url = str(file, "url");
		if (!url.startsWith(FILES) || !name.endsWith(".jar") || name.contains("/") || name.contains("\\") || name.startsWith(".")) {
			throw new IllegalStateException("Modrinth offered a file Velo does not take");
		}
		if (Files.exists(into.mods().resolve(name)) || Files.exists(into.mods().resolve(name + ".disabled"))) {
			return null;
		}
		Path target = staging.resolve(name);
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(3)).header("User-Agent", userAgent()).GET().build();
		HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
		if (response.statusCode() != 200) {
			throw new IllegalStateException("Modrinth answered " + response.statusCode());
		}
		MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
		long total = 0;
		try (InputStream in = response.body(); var out = Files.newOutputStream(target)) {
			byte[] block = new byte[64 * 1024];
			for (int read; (read = in.read(block)) > 0;) {
				total += read;
				if (total > MOST_BYTES) {
					throw new IllegalStateException("That file is too big");
				}
				sha1.update(block, 0, read);
				out.write(block, 0, read);
			}
		} catch (Exception e) {
			discard(target);
			throw e;
		}
		if (!str(file.getAsJsonObject("hashes"), "sha1").equalsIgnoreCase(HexFormat.of().formatHex(sha1.digest()))) {
			discard(target);
			throw new IllegalStateException("The download did not match Modrinth's checksum");
		}
		String id = modId(target);
		if (id != null && into.installed().test(id)) {
			discard(target);
			return null;
		}
		return target;
	}

	private static String modId(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			var entry = zip.getEntry("fabric.mod.json");
			if (entry == null) {
				return null;
			}
			try (InputStream in = zip.getInputStream(entry)) {
				return str(JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject(), "id");
			}
		} catch (Exception e) {
			return null;
		}
	}

	private static String get(String url) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", userAgent()).GET().build();
		HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (response.statusCode() != 200) {
			throw new IllegalStateException("Modrinth answered " + response.statusCode());
		}
		return response.body();
	}

	private static String userAgent() {
		return "VeloClient/" + FabricLoader.getInstance().getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString())
				.orElse("dev") + " (velo-client.com)";
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}
}

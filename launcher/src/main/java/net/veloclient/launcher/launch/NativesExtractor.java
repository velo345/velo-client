package net.veloclient.launcher.launch;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Prepares the per-launch natives directory. Minecraft versions this
 * launcher supports (1.21+/26.x) ship LWJGL natives as ordinary per-platform
 * library jars that get put straight on the classpath and self-extract at
 * runtime, so this normally only needs to create an empty directory - the
 * legacy "natives"+"downloads.classifiers" library shape (pre-1.19) is
 * handled defensively in case it's ever encountered.
 */
public final class NativesExtractor {

	private NativesExtractor() {
	}

	public static Path prepare(Path nativesDir, JsonArray vanillaLibraries) throws IOException {
		return prepare(nativesDir, vanillaLibraries, null);
	}

	/**
	 * {@code loaderLibraries}: Legacy Fabric replaces LWJGL 2 with its own build whose natives sit next to it on its maven
	 * ({@code natives} map, no {@code downloads}) - unpacked after vanilla's so the matching ones win.
	 */
	public static Path prepare(Path nativesDir, JsonArray vanillaLibraries, JsonArray loaderLibraries) throws IOException {
		nativesDir = cleared(nativesDir);
		Files.createDirectories(nativesDir);
		if (vanillaLibraries != null) {
			extractAll(nativesDir, vanillaLibraries);
		}
		if (loaderLibraries == null) {
			return nativesDir;
		}
		for (var element : loaderLibraries) {
			JsonObject library = element.getAsJsonObject();
			if (!library.has("natives") || library.has("downloads") || !library.has("name")) {
				continue;
			}
			JsonObject natives = library.getAsJsonObject("natives");
			String osKey = OsRules.currentOsName();
			if (!natives.has(osKey)) {
				continue;
			}
			String classifier = natives.get(osKey).getAsString().replace("${arch}", "64");
			String[] parts = library.get("name").getAsString().split(":");
			String base = library.has("url") ? library.get("url").getAsString() : "https://maven.fabricmc.net/";
			base = base.endsWith("/") ? base : base + "/";
			String path = parts[0].replace('.', '/') + "/" + parts[1] + "/" + parts[2] + "/" + parts[1] + "-" + parts[2] + "-" + classifier + ".jar";
			Path jarPath = GameDataPaths.libraries().resolve(path);
			Downloader.ensure(java.net.URI.create(base + path), jarPath, null, -1, b -> { });
			extractJar(jarPath, nativesDir);
		}
		return nativesDir;
	}

	/**
	 * An empty natives folder to unpack into: {@code dir} emptied, or - when a file in it stays locked (a game that is
	 * still closing, an antivirus scan holding lwjgl.dll: "AccessDeniedException", the launch used to abort) - a fresh
	 * folder next to it. Deleting is retried with growing pauses first; leftover fresh folders are cleaned up later.
	 */
	private static Path cleared(Path dir) throws IOException {
		if (Files.exists(dir) && emptied(dir)) {
			cleanOldFallbacks(dir);
			return dir;
		}
		if (!Files.exists(dir)) {
			cleanOldFallbacks(dir);
			return dir;
		}
		Path fresh = dir.resolveSibling(dir.getFileName() + "-" + System.currentTimeMillis());
		net.veloclient.launcher.LauncherLog.info("A file in " + dir + " is still in use (game closing, antivirus) - using " + fresh.getFileName());
		return fresh;
	}

	private static boolean emptied(Path dir) {
		List<Path> paths;
		try (var stream = Files.walk(dir)) {
			paths = stream.sorted(java.util.Comparator.reverseOrder()).toList();
		} catch (IOException e) {
			return false;
		}
		boolean all = true;
		for (Path path : paths) {
			if (!deleteRetrying(path)) {
				all = false;
			}
		}
		return all;
	}

	private static boolean deleteRetrying(Path path) {
		long pause = 100;
		for (int attempt = 0; attempt < 5; attempt++) {
			try {
				Files.deleteIfExists(path);
				return true;
			} catch (java.nio.file.DirectoryNotEmptyException e) {
				return false;   // something inside stayed locked
			} catch (IOException e) {
				try {
					Thread.sleep(pause);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					return false;
				}
				pause *= 2;
			}
		}
		return false;
	}

	/** Fresh folders from earlier locked launches ("natives-<time>"): removed once nothing holds them any more. */
	private static void cleanOldFallbacks(Path dir) {
		Path parent = dir.getParent();
		if (parent == null) {
			return;
		}
		try (var siblings = Files.list(parent)) {
			for (Path old : siblings.filter(p -> p.getFileName().toString().startsWith(dir.getFileName() + "-")).toList()) {
				try (var stream = Files.walk(old)) {
					for (Path path : stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
						Files.deleteIfExists(path);
					}
				} catch (IOException ignored) {
					// still in use: next time
				}
			}
		} catch (IOException ignored) {
			// nothing to clean
		}
	}

	private static void extractAll(Path nativesDir, JsonArray vanillaLibraries) throws IOException {
		for (var element : vanillaLibraries) {
			JsonObject library = element.getAsJsonObject();
			if (!library.has("natives") || !library.has("downloads")) {
				continue;
			}
			JsonObject downloads = library.getAsJsonObject("downloads");
			if (!downloads.has("classifiers")) {
				continue;
			}
			if (library.has("rules") && !OsRules.isAllowed(library.getAsJsonArray("rules"), OsRules.NO_FEATURES)) {
				continue;
			}
			JsonObject natives = library.getAsJsonObject("natives");
			String osKey = OsRules.currentOsName();
			if (!natives.has(osKey)) {
				continue;
			}
			String classifier = natives.get(osKey).getAsString().replace("${arch}", "64");
			JsonObject classifiers = downloads.getAsJsonObject("classifiers");
			if (!classifiers.has(classifier)) {
				continue;
			}
			JsonObject artifact = classifiers.getAsJsonObject(classifier);
			Path jarPath = GameDataPaths.libraries().resolve(artifact.get("path").getAsString());
			Downloader.ensure(java.net.URI.create(artifact.get("url").getAsString()), jarPath,
					artifact.has("sha1") ? artifact.get("sha1").getAsString() : null,
					artifact.has("size") ? artifact.get("size").getAsLong() : -1, b -> { });
			extractJar(jarPath, nativesDir);
		}
	}

	private static void extractJar(Path jar, Path destDir) throws IOException {
		try (JarFile jarFile = new JarFile(jar.toFile())) {
			Enumeration<JarEntry> entries = jarFile.entries();
			while (entries.hasMoreElements()) {
				JarEntry entry = entries.nextElement();
				if (entry.isDirectory() || entry.getName().startsWith("META-INF/")) {
					continue;
				}
				Path dest = destDir.resolve(entry.getName()).normalize();
				if (!dest.startsWith(destDir)) {
					continue;
				}
				Files.createDirectories(dest.getParent());
				try (InputStream in = jarFile.getInputStream(entry)) {
					Files.copy(in, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}
}

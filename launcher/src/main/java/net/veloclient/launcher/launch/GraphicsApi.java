package net.veloclient.launcher.launch;

import net.veloclient.launcher.instance.InstancePaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Vulkan or OpenGL for a profile. On Minecraft 26.2 and newer the game has both: it keeps the choice in the profile's
 * options.txt ({@code preferredGraphicsBackend:"vulkan"}), so that file is the one source of truth and the in-game video
 * setting shows the same value. On 1.21.11 the choice lives in the profile's {@code graphics-api.txt}: builds with
 * Velo's own renderer start on Vulkan unless the player picks OpenGL (or a mod needs it); other builds offer Vulkan
 * through VulkanMod (installed by PerformanceModsInstaller while it's picked).
 * Older versions (1.8.9, 1.9.4) only run OpenGL - no choice shown.
 */
public final class GraphicsApi {

	public static final String VULKAN = "vulkan";
	public static final String OPENGL = "opengl";
	public static final String DEFAULT = "default";
	private static final String KEY = "preferredGraphicsBackend:";
	/** The game resets the API to "default" in an options.txt older than this data version or without one (26.2+). */
	private static final int API_DATA_VERSION = 4892;
	/** From here on there is no other options fix below {@link #API_DATA_VERSION}: raising the line skips nothing. */
	private static final int SAFE_TO_RAISE = 4661;

	private GraphicsApi() {
	}

	/**
	 * Versions that get Vulkan through VulkanMod. Only what was started and played with Velo: 1.21.11 (VulkanMod has builds
	 * for 1.21.1, 1.21.10 and 26.1 too, but VELO-211 showed it can stop the game at start - add them once tested).
	 */
	private static final java.util.Set<String> VULKANMOD_VERSIONS = java.util.Set.of("1.21.11");

	/** True when the profile can choose (Vulkan built in, Velo's own renderer, or through VulkanMod). */
	public static boolean supported(String mcVersion) {
		return nativeVulkan(mcVersion) || chosenInLauncher(mcVersion);
	}

	/** Velo's own Vulkan renderer (1.21.11, in builds whose jar carries it). */
	public static boolean ownRenderer(String mcVersion) {
		return mcVersion != null && GameJars.hasOwnVulkan(mcVersion);
	}

	/** Vulkan through VulkanMod (1.21.11), where Velo's own renderer isn't there. */
	public static boolean viaVulkanMod(String mcVersion) {
		return mcVersion != null && VULKANMOD_VERSIONS.contains(mcVersion) && !ownRenderer(mcVersion);
	}

	/** Versions where only the launcher knows the choice (the game has no option for it). */
	private static boolean chosenInLauncher(String mcVersion) {
		return mcVersion != null && VULKANMOD_VERSIONS.contains(mcVersion);
	}

	/** The game's own Vulkan (26.2+). */
	public static boolean nativeVulkan(String mcVersion) {
		if (mcVersion == null) {
			return false;
		}
		String[] parts = mcVersion.split("[.-]");
		try {
			int major = Integer.parseInt(parts[0]);
			int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
			return major > 26 || major == 26 && minor >= 2;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private static Path options(String instanceId) {
		return InstancePaths.gameDir(instanceId).resolve("options.txt");
	}

	/**
	 * What the profile really runs: {@link #VULKAN} only when the player picked it. The game's "default" tries OpenGL
	 * first (26.2/26.3 {@code PreferredGraphicsApi.getBackendsToTry}: GL then Vulkan for DEFAULT and OPENGL), so
	 * default counts as OpenGL.
	 */
	public static String effective(String instanceId) {
		return VULKAN.equals(read(instanceId)) ? VULKAN : OPENGL;
	}

	/**
	 * Like {@link #effective(String)}, per version: on VulkanMod versions only the player's click in the launcher counts - a
	 * "vulkan" left in options.txt by a copied 26.2 profile must not install VulkanMod and set mods aside by itself.
	 */
	public static String effective(String instanceId, String mcVersion) {
		if (ownRenderer(mcVersion) && DEFAULT.equals(launcherChoice(instanceId))) {
			// Velo's renderer is the default: only the player's pick, or a mod that draws with OpenGL, keeps it off
			boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
			return mac || needsOpenGl(InstancePaths.modsDir(instanceId)) ? OPENGL : VULKAN;
		}
		if (chosenInLauncher(mcVersion)) {
			return VULKAN.equals(launcherChoice(instanceId)) ? VULKAN : OPENGL;
		}
		return effective(instanceId);
	}

	/**
	 * Mods that draw with OpenGL themselves (Iris shader packs, Distant Horizons, ...): on Vulkan they do nothing or end
	 * the game, so a profile that has one doesn't get Vulkan by default.
	 */
	private static final java.util.Set<String> OPENGL_ONLY_MODS = java.util.Set.of("iris", "canvas", "vulkanmod",
			"distanthorizons", "voxy", "nvidium", "flashback", "replaymod", "rrls");

	private record JarId(long size, long modified, String id) {
	}

	/** Mod id per jar: this is asked for every profile card, so each jar is only opened once. */
	private static final java.util.Map<Path, JarId> JAR_IDS = new java.util.concurrent.ConcurrentHashMap<>();

	static boolean needsOpenGl(Path modsDir) {
		if (!Files.isDirectory(modsDir)) {
			return false;
		}
		try (java.util.stream.Stream<Path> files = Files.list(modsDir)) {
			return files.filter(f -> f.getFileName().toString().endsWith(".jar"))
					.anyMatch(f -> OPENGL_ONLY_MODS.contains(modId(f)));
		} catch (IOException e) {
			return false;
		}
	}

	private static String modId(Path jar) {
		try {
			long size = Files.size(jar);
			long modified = Files.getLastModifiedTime(jar).toMillis();
			JarId known = JAR_IDS.get(jar);
			if (known != null && known.size() == size && known.modified() == modified) {
				return known.id();
			}
			String id = "";
			try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
				java.util.zip.ZipEntry entry = zip.getEntry("fabric.mod.json");
				if (entry != null) {
					try (var reader = new java.io.InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
						id = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().get("id").getAsString();
					}
				}
			} catch (IOException | RuntimeException e) {
				// not a readable mod jar: it doesn't decide anything
			}
			JAR_IDS.put(jar, new JarId(size, modified, id));
			return id;
		} catch (IOException e) {
			return "";
		}
	}

	private static Path choiceFile(String instanceId) {
		return InstancePaths.dir(instanceId).resolve("graphics-api.txt");
	}

	private static String launcherChoice(String instanceId) {
		try {
			Path file = choiceFile(instanceId);
			return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8).strip() : DEFAULT;
		} catch (IOException e) {
			return DEFAULT;
		}
	}

	/** {@link #VULKAN}, {@link #OPENGL} or {@link #DEFAULT} as written in options.txt (default runs OpenGL, see {@link #effective}). */
	public static String read(String instanceId) {
		try {
			Path file = options(instanceId);
			if (Files.exists(file)) {
				for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
					if (line.startsWith(KEY)) {
						return line.substring(KEY.length()).replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT);
					}
				}
			}
		} catch (IOException ignored) {
			// Unreadable: the game's default.
		}
		return DEFAULT;
	}

	/** True when the profile actually runs on OpenGL - Iris and other GL-only mods need that. */
	public static boolean isOpenGl(String instanceId, String mcVersion) {
		return !supported(mcVersion) || OPENGL.equals(effective(instanceId, mcVersion));
	}

	/** Shown next to the toggle: how Vulkan gets in on this version. */
	public static String vulkanNote(String mcVersion) {
		if (ownRenderer(mcVersion)) {
			return "Vulkan on " + mcVersion + " is Velo's own renderer (new), with Sodium, and the default. Shader packs"
					+ " (Iris) need OpenGL: profiles with Iris or another OpenGL-only mod start on OpenGL.";
		}
		return viaVulkanMod(mcVersion) ? "Vulkan on " + mcVersion + " runs through VulkanMod (installed for you). Sodium, Iris and"
				+ " other OpenGL mods are set aside while it's on and come back when you pick OpenGL." : null;
	}

	private static Path pending(String instanceId) {
		return InstancePaths.dir(instanceId).resolve("graphics-api-pending.txt");
	}

	/**
	 * Writes the choice; the game reads it on its next start. A game that is still running writes its own value back
	 * when it closes, so the choice is also kept aside and put in again right before the next launch.
	 */
	public static void write(String instanceId, String value) throws IOException {
		writeOptions(instanceId, value);
		Files.writeString(pending(instanceId), value, StandardCharsets.UTF_8);
		// kept for good: versions without the option drop it from options.txt when the game saves
		Files.createDirectories(choiceFile(instanceId).getParent());
		Files.writeString(choiceFile(instanceId), value, StandardCharsets.UTF_8);
	}

	/**
	 * Right before a launch: a choice made while the game was open goes in now, and on 26.2+ options.txt is made so that
	 * the game doesn't throw the choice away again.
	 */
	public static void prepare(String instanceId, String mcVersion) {
		try {
			Path pending = pending(instanceId);
			boolean waiting = Files.exists(pending);
			if (waiting) {
				writeOptions(instanceId, Files.readString(pending, StandardCharsets.UTF_8).strip());
			}
			if (!nativeVulkan(mcVersion)) {
				Files.deleteIfExists(pending);
				return;
			}
			// Vulkan was picked here, but an earlier launcher's options.txt made the game reset it (looked at once)
			Path repaired = InstancePaths.dir(instanceId).resolve("graphics-api-repaired");
			if (!Files.exists(repaired)) {
				if (VULKAN.equals(launcherChoice(instanceId)) && DEFAULT.equals(read(instanceId))) {
					writeOptions(instanceId, VULKAN);
				}
				Files.createDirectories(repaired.getParent());
				Files.writeString(repaired, "1", StandardCharsets.UTF_8);
			}
			// too old a file: the choice stays pending and goes in again once the game has converted it
			if (keepApi(instanceId)) {
				Files.deleteIfExists(pending);
			}
			// after a start that never finished the game turns "vulkan" into "default" and "default" into "opengl";
			// Velo's mod tracks real Vulkan crashes itself
			if (!OPENGL.equals(read(instanceId)) && hasVeloMod(instanceId)) {
				replaceLine(instanceId, "startedCleanly:false", "startedCleanly:true");
			}
		} catch (IOException ignored) {
			// The game keeps the value it had.
		}
	}

	private static boolean keepApi(String instanceId) throws IOException {
		Path file = options(instanceId);
		if (!Files.exists(file)) {
			return true;
		}
		List<String> lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
		if (lines.stream().noneMatch(l -> l.startsWith(KEY))) {
			return true;
		}
		int at = -1;
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).startsWith("version:")) {
				at = i;
				break;
			}
		}
		if (at < 0) {
			lines.add(0, "version:" + API_DATA_VERSION);
		} else {
			int version;
			try {
				version = Integer.parseInt(lines.get(at).substring("version:".length()).strip());
			} catch (NumberFormatException e) {
				return false;
			}
			if (version >= API_DATA_VERSION) {
				return true;
			}
			if (version < SAFE_TO_RAISE) {
				return false;
			}
			lines.set(at, "version:" + API_DATA_VERSION);
		}
		Files.write(file, lines, StandardCharsets.UTF_8);
		return true;
	}

	private static void replaceLine(String instanceId, String from, String to) throws IOException {
		Path file = options(instanceId);
		if (!Files.exists(file)) {
			return;
		}
		List<String> lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
		if (lines.contains(from)) {
			lines.replaceAll(l -> l.equals(from) ? to : l);
			Files.write(file, lines, StandardCharsets.UTF_8);
		}
	}

	private static boolean hasVeloMod(String instanceId) throws IOException {
		Path mods = InstancePaths.modsDir(instanceId);
		if (!Files.isDirectory(mods)) {
			return false;
		}
		try (java.util.stream.Stream<Path> files = Files.list(mods)) {
			return files.map(f -> f.getFileName().toString()).anyMatch(n -> n.startsWith("velo-client") && n.endsWith(".jar"));
		}
	}

	private static void writeOptions(String instanceId, String value) throws IOException {
		Path file = options(instanceId);
		Files.createDirectories(file.getParent());
		List<String> lines = Files.exists(file) ? new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8)) : new ArrayList<>();
		String line = KEY + "\"" + value + "\"";
		boolean replaced = false;
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).startsWith(KEY)) {
				lines.set(i, line);
				replaced = true;
			}
		}
		if (!replaced) {
			lines.add(line);
		}
		Path tmp = file.resolveSibling("options.txt.velo-tmp");
		Files.write(tmp, lines, StandardCharsets.UTF_8);
		Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
	}
}

package net.veloclient.launcher.launch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.launcher.LauncherLog;
import net.veloclient.launcher.instance.InstancePaths;
import net.veloclient.launcher.modrinth.ModrinthClient;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs a curated set of widely-used Fabric optimization mods (plus Wavey Capes, for nicer capes, and Mod Menu) into a profile, from
 * their official Modrinth releases - the single biggest FPS lever there is. Most of the frame
 * rate gap between vanilla and "PvP clients" comes from exactly this kind of engine-level work
 * (Sodium's rewritten chunk renderer alone is typically 2-3x or more), which no in-game
 * settings toggle can match. Downloaded at install time rather than bundled, same as Fabric API.
 *
 * <p>Rules, so this never fights the player:
 * <ul>
 *   <li>Only a mod Modrinth has a Fabric build of for this exact Minecraft version is installed -
 *       a brand-new version with no compatible release yet simply gets fewer (or no) mods.</li>
 *   <li>Mods with required dependencies other than Fabric API are skipped rather than guessed at.</li>
 *   <li>A mod already present under any filename (detected by its {@code fabric.mod.json} id) is
 *       left alone - including the player's own copy of it.</li>
 *   <li>A mod this installed and the player later deleted or disabled is never re-added.</li>
 *   <li>The whole thing can be switched off per profile (profile settings, "Install performance
 *       mods"), and any failure is logged and skipped - it never blocks a launch.</li>
 * </ul>
 * State lives in {@code velo-performance-mods.json} in the profile's game directory.
 */
public final class PerformanceModsInstaller {

	/** Modrinth project slug -> the Fabric mod id its jar declares. */
	private static final Map<String, String> MODS = new LinkedHashMap<>();

	static {
		MODS.put("sodium", "sodium");
		MODS.put("lithium", "lithium");
		MODS.put("ferrite-core", "ferritecore");
		MODS.put("entityculling", "entityculling");
		MODS.put("immediatelyfast", "immediatelyfast");
		MODS.put("modernfix", "modernfix");
		// Added 2026-11-05 after an A/B on 26.2 (same world, Velo + the mods above): Gnetum spreads HUD drawing over
		// frames (Vulkan +24%, OpenGL +9%), Ixeris polls window/input events off the render thread (with Gnetum:
		// Vulkan +29%, OpenGL +19%). ScalableLux (-4%), Optimized Block Entities and AsyncLogger showed no gain there.
		MODS.put("gnetum", "gnetum");
		MODS.put("ixeris", "ixeris");
		// Culls leaf faces hidden by other leaves (fancy leaves keep their look): +19% in a forest world. Needs Sodium.
		MODS.put("cull-fewer-leaves", "cull-fewer-leaves");
		// Registers the render thread with Windows' "Games" scheduler class (MMCSS); does nothing elsewhere.
		MODS.put("windows-priority-boost", "windows-priority-boost");
		// Added 2026-11-05 after a second 26.2 A/B (Chalet house, Velo + everything above, two rounds each): these five
		// together loaded cleanly next to Velo and cost nothing (1707 vs 1662 FPS, inside run-to-run noise); their gains
		// are in places that scene doesn't hit. BadOptimizations: CPU work outside rendering. Better Block Entities:
		// chests/signs/beds baked into the chunk mesh (needs Sodium). Particle Core: particle culling and batching
		// (needs Fabric Language Kotlin + Fzzy Config, installed just before it). Krypton: leaner network stack.
		// Fast IP Ping: no reverse DNS lookup for numeric server addresses (server list pings instantly).
		MODS.put("badoptimizations", "badoptimizations");
		MODS.put("better-block-entities", "betterblockentities");
		MODS.put("fabric-language-kotlin", "fabric-language-kotlin");
		MODS.put("fzzy-config", "fzzy_config");
		MODS.put("particle-core", "particle_core");
		MODS.put("krypton", "krypton");
		MODS.put("fast-ip-ping", "fastipping");
		// C2ME (parallel chunk generation) was added here on 2026-11-06 and taken out again the same day: never measured
		// next to Velo, it only helps singleplayer world generation (nothing on servers, where most players are) and it
		// is still marked experimental upstream. Only mods that won an A/B against Velo get installed automatically.
		// Not performance: physics for capes (Velo Client detects it and hands it Velo's capes). Fetched from Modrinth like the rest, never bundled.
		MODS.put("wavey-capes", "waveycapes");
		// Mod Menu isn't installed any more: Velo's own Mods page lists every mod and opens their settings (2026-11-05).
	}

	/**
	 * 1.8.9 / 1.9.4 on Ornithe (Java 25) - the stack OneClient and Dolphin run, each a Modrinth "ornithe" build:
	 * Pylon (LWJGL 3 + SDL 3 instead of LWJGL 2: needed on Java 25, fixes stuck keys and high-polling-rate mouse lag),
	 * Argentum (Sodium for 1.8.9) + its Extras, Cera (OptiFine resource-pack features on Argentum: CTM, custom items/GUIs),
	 * Sarcio (memory leaks, allocations, faster server pings), Exploint (exploit patches). (AsyncLogger needs a newer log4j than 1.8.9 has.) Most are 1.8.9-only;
	 * 1.9.4 gets what exists for it.
	 */
	private static final Map<String, String> LEGACY_MODS = new LinkedHashMap<>();

	static {
		LEGACY_MODS.put("pylon", "pylon");
		LEGACY_MODS.put("argentum", "argentum");
		LEGACY_MODS.put("argentum-extras", "argentum-extras");
		LEGACY_MODS.put("cera", "cera");
		LEGACY_MODS.put("sarcio", "sarcio");
		LEGACY_MODS.put("exploint", "exploint");
		LEGACY_MODS.put("windows-priority-boost", "windows-priority-boost");
	}

	private static Map<String, String> modsFor(GameVersion version) {
		return version.ornithe() ? LEGACY_MODS : MODS;
	}

	/** Mods only installed on one OS ({@link OsRules#currentOsName()}): slug -> os name. */
	private static final Map<String, String> ONLY_ON = Map.of("windows-priority-boost", "windows");

	/** Modrinth project ids of mods this list installs itself, so another one may require them: project id -> mod id. */
	private static final Map<String, String> OWN_DEPENDENCIES = Map.of("AANobbMI", "sodium",
			// Ornithe Standard Libraries (installed like Fabric API) and Argentum (for its Extras and Cera)
			"EHGtwpJv", "osl", "QRMV06RW", "argentum",
			// Fabric Language Kotlin and Fzzy Config (for Particle Core)
			"Ha28R6CL", "fabric-language-kotlin", "hYykXjDp", "fzzy_config");

	/** Ours that need another one of ours (slug -> required mod id): taken out again when the player removes that one. */
	private static final Map<String, String> NEEDS = Map.of("cull-fewer-leaves", "sodium", "argentum-extras", "argentum", "cera", "argentum",
			"better-block-entities", "sodium", "fzzy-config", "fabric-language-kotlin", "particle-core", "fzzy_config");

	/**
	 * Ours that refuse to load (or misbehave) next to another mod: slug -> that mod's id. Gnetum caches the HUD in
	 * Minecraft's own framebuffers, which VulkanMod replaces - hotbar and FPS display flickered (bug report, 2026-11-07).
	 */
	private static final Map<String, String> CLASHES = Map.of("cull-fewer-leaves", "moreculling", "sarcio", "zirconium",
			"gnetum", "vulkanmod");

	/** Installed by older launchers, now part of Velo: removed again unless another mod needs them. */
	private static final Map<String, String> RETIRED = Map.of("modmenu", "modmenu", "placeholder-api", "placeholder-api");

	/** Modrinth's project id for Fabric API - always satisfied here. */
	private static final String FABRIC_API_PROJECT_ID = "P7dR8mSH";
	/** Text Placeholder API - installed by this list itself, ahead of Mod Menu. */
	private static final String PLACEHOLDER_API_PROJECT_ID = "eXts2L7r";

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String STATE_FILE = "velo-performance-mods.json";

	/** {@code installed}: slug -> filename we put in the mods folder. */
	public static final class State {
		public boolean enabled = true;
		public String gameVersion;
		public Map<String, String> installed = new LinkedHashMap<>();
		/**
		 * Recommended mods that were already in the folder when we looked (imported, added by hand): ours to leave alone - and
		 * if the player removes one later, it stays removed (it used to come back on the next start).
		 */
		public java.util.Set<String> seen = new java.util.LinkedHashSet<>();
		/** Opt-in, per profile (profile settings): Distant Horizons for LOD terrain far past the render distance. */
		public boolean distantHorizons = false;
		/** The Distant Horizons jar Velo put in the mods folder (null: none of ours), and which game version it's for. */
		public String distantHorizonsFile;
		public String distantHorizonsGameVersion;
		/** The C2ME jar Velo installed because the in-game "C2ME (Experimental)" module asked for it, and its game version. */
		public String c2meFile;
		public String c2meGameVersion;
		public String alternateCurrentFile;
		public String alternateCurrentGameVersion;
		/** Vulkan on 1.21.11 (GraphicsApi.viaVulkanMod): the VulkanMod jar Velo installed and its game version. */
		public String vulkanModFile;
		public String vulkanModGameVersion;
		/** Jars set aside (renamed .disabled) because they can't run next to VulkanMod - put back when OpenGL is picked again. */
		public java.util.List<String> vulkanParked = new java.util.ArrayList<>();
	}

	/** Mod ids that can't run next to VulkanMod (they render through OpenGL or replace the same renderer). */
	private static final Set<String> VULKAN_CLASH_IDS = Set.of("sodium", "immediatelyfast", "gnetum", "cull-fewer-leaves", "betterblockentities",
			"iris", "nvidium", "embeddium", "rubidium", "optifabric");
	/** Slugs of ours that aren't installed while VulkanMod runs. */
	private static final Set<String> VULKAN_SKIP = Set.of("sodium", "immediatelyfast", "gnetum", "cull-fewer-leaves", "better-block-entities");

	private PerformanceModsInstaller() {
	}

	public static State readState(String instanceId) {
		Path file = InstancePaths.gameDir(instanceId).resolve(STATE_FILE);
		try {
			if (Files.exists(file)) {
				State state = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
				if (state != null) {
					if (state.seen == null) {
						state.seen = new java.util.LinkedHashSet<>();
					}
					if (state.installed == null) {
						state.installed = new LinkedHashMap<>();
					}
					return state;
				}
			}
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Couldn't read " + STATE_FILE + " - starting fresh", e);
		}
		return new State();
	}

	public static void writeState(String instanceId, State state) {
		Path file = InstancePaths.gameDir(instanceId).resolve(STATE_FILE);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(state), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LauncherLog.warn("Couldn't save " + STATE_FILE, e);
		}
	}

	/** Best-effort; never throws. */
	public static void installInto(String instanceId, Path modsDir, GameVersion version) {
		try {
			State state = readState(instanceId);
			// Its own switch, independent of the recommended mods: a player can want far terrain with no other mods.
			syncDistantHorizons(state, modsDir, version);
			boolean vulkan = syncVulkanMod(instanceId, state, modsDir, version);
			syncOptIn(instanceId, "c2me", "c2me-fabric", "c2me", "C2ME", modsDir, version, state.c2meFile, state.c2meGameVersion, (file, game) -> {
				state.c2meFile = file;
				state.c2meGameVersion = game;
			});
			syncOptIn(instanceId, "alternate-current", "alternate-current", "alternate-current", "Alternate Current", modsDir, version,
					state.alternateCurrentFile, state.alternateCurrentGameVersion, (file, game) -> {
						state.alternateCurrentFile = file;
						state.alternateCurrentGameVersion = game;
					});
			if (!state.enabled) {
				writeState(instanceId, state);
				return;
			}
			// A profile moved to another Minecraft version needs builds for that version - drop our
			// old files (only the ones we installed) and start over for the new one.
			if (state.gameVersion != null && !state.gameVersion.equals(version.id())) {
				for (String fileName : state.installed.values()) {
					Files.deleteIfExists(modsDir.resolve(fileName));
					Files.deleteIfExists(modsDir.resolve(fileName + ".disabled"));
				}
				state.installed.clear();
			}
			state.gameVersion = version.id();

			Files.createDirectories(modsDir);
			// One we installed that another mod no longer accepts (Nvidium wants exactly Sodium 0.9.2...): swap it below.
			for (Map.Entry<String, String> mod : modsFor(version).entrySet()) {
				String fileName = state.installed.get(mod.getKey());
				Path file = fileName == null ? null : modsDir.resolve(fileName);
				if (file != null && Files.exists(file)) {
					String installed = net.veloclient.launcher.doctor.ModRequirements.versionOf(file);
					if (installed != null && !net.veloclient.launcher.doctor.ModRequirements.acceptsMod(modsDir, mod.getValue(), installed)) {
						LauncherLog.info("Another mod needs a different " + mod.getKey() + " than " + installed + " - picking one that fits");
						Files.delete(file);
						state.installed.remove(mod.getKey());
					}
				}
			}
			for (Map.Entry<String, String> retired : RETIRED.entrySet()) {
				String fileName = state.installed.get(retired.getKey());
				if (fileName != null && !net.veloclient.launcher.doctor.ModRequirements.someoneDepends(modsDir, retired.getValue(), fileName)) {
					Files.deleteIfExists(modsDir.resolve(fileName));
					Files.deleteIfExists(modsDir.resolve(fileName + ".disabled"));
					state.installed.remove(retired.getKey());
					LauncherLog.info("Removed " + fileName + " - Velo's Mods page does what it did");
				}
			}
			Set<String> presentModIds = installedModIds(modsDir);
			Set<String> loading = enabledModIds(modsDir);
			for (Map.Entry<String, String> clash : CLASHES.entrySet()) {
				String fileName = state.installed.get(clash.getKey());
				if (fileName != null && Files.exists(modsDir.resolve(fileName)) && loading.contains(clash.getValue())) {
					// the player added the other one (MoreCulling): theirs wins, ours would stop the game from starting
					Files.deleteIfExists(modsDir.resolve(fileName));
					LauncherLog.info("Removed " + fileName + " - it can't run next to " + clash.getValue());
				}
			}
			if (!ixerisSafe(version)) {
				String fileName = state.installed.get("ixeris");
				if (fileName != null) {
					// Installed by an earlier launcher: on 1.21.x under Windows its event thread stopped during startup and
					// the game hung with a white "not responding" window (bug reports, 2026-11-06/07).
					Files.deleteIfExists(modsDir.resolve(fileName));
					state.installed.remove("ixeris");
					LauncherLog.info("Removed " + fileName + " - it can hang the game on start on this version");
				}
			}
			for (Map.Entry<String, String> need : NEEDS.entrySet()) {
				String fileName = state.installed.get(need.getKey());
				if (fileName != null && Files.exists(modsDir.resolve(fileName)) && !loading.contains(need.getValue())) {
					// e.g. Cull Fewer Leaves without Sodium wouldn't even start the game
					Files.deleteIfExists(modsDir.resolve(fileName));
					state.installed.remove(need.getKey());
					LauncherLog.info("Removed " + fileName + " - it needs " + need.getValue() + ", which isn't installed any more");
				}
			}
			for (Map.Entry<String, String> mod : modsFor(version).entrySet()) {
				String slug = mod.getKey();
				// Installed by us before: either still there, or the player removed/disabled it on
				// purpose - either way, nothing to do.
				if (presentModIds.contains(mod.getValue())) {
					state.seen.add(slug);   // there already (not by us): a later removal must stick
					continue;
				}
				if (state.installed.containsKey(slug) || state.seen.contains(slug)) {
					continue;
				}
				String clash = CLASHES.get(slug);
				if (clash != null && presentModIds.contains(clash)) {
					continue;
				}
				if (vulkan && VULKAN_SKIP.contains(slug)) {
					continue;   // installed (or put back) once the profile is on OpenGL again
				}
				if (slug.equals("ixeris") && !ixerisSafe(version)) {
					continue;
				}
				String os = ONLY_ON.get(slug);
				if (os != null && !os.equals(OsRules.currentOsName())) {
					continue;
				}
				try {
					installOne(slug, version, modsDir, presentModIds).ifPresent(fileName -> {
						state.installed.put(slug, fileName);
						writeDefaultConfig(slug, modsDir.getParent());
					});
				} catch (IOException | RuntimeException e) {
					LauncherLog.warn("Skipping performance mod " + slug + " for " + version.id(), e);
				}
			}
			writeState(instanceId, state);
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Performance mod install failed - launching without changes", e);
		}
	}

	private static Optional<String> installOne(String slug, GameVersion version, Path modsDir, Set<String> presentModIds) throws IOException {
		return installOne(slug, modsFor(version).get(slug), version, modsDir, presentModIds);
	}

	private static Optional<String> installOne(String slug, String modId, GameVersion version, Path modsDir, Set<String> presentModIds)
			throws IOException {
		List<ModrinthClient.ProjectVersion> candidates = ModrinthClient.versions(slug, version.id(), "mod", version.modrinthLoader());
		// Modrinth lists newest first.
		List<ModrinthClient.ProjectVersion> fitting = candidates.stream()
				.filter(v -> v.gameVersions() != null && v.gameVersions().contains(version.id()))
				.filter(v -> v.loaders() != null && v.loaders().contains(version.modrinthLoader()))
				.toList();
		// Releases first: the newest build was sometimes a beta that breaks mods players already have (Sodium
		// 0.8.15-beta.1 declares Iris 1.10.7 incompatible - "Some of your mods are incompatible", report f0fd0b05bc32).
		// A beta/alpha is only taken when there is no release for this game version at all.
		List<ModrinthClient.ProjectVersion> releases = fitting.stream()
				.filter(v -> v.versionType() == null || "release".equals(v.versionType()))
				.toList();
		if (!releases.isEmpty()) {
			fitting = releases;
		}
		Optional<ModrinthClient.ProjectVersion> chosen = fitting.stream().findFirst();
		if (chosen.isPresent() && net.veloclient.launcher.doctor.ModRequirements.constrains(modsDir, modId)) {
			// Another mod wants a certain version of it: the newest build every mod accepts (read from the jar itself -
			// Modrinth's version names don't match fabric.mod.json's).
			chosen = Optional.empty();
			for (ModrinthClient.ProjectVersion candidate : fitting.stream().limit(12).toList()) {
				ModrinthClient.VersionFile f = candidate.primaryFile().orElse(null);
				if (f == null || f.filename() == null || !f.filename().endsWith(".jar") || f.filename().contains("/")) {
					continue;
				}
				Path cached = GameDataPaths.libraries().resolve("modrinth").resolve(slug).resolve(f.filename());
				Downloader.ensure(URI.create(f.url()), cached, f.sha1(), f.size(), b -> { });
				String v = net.veloclient.launcher.doctor.ModRequirements.versionOf(cached);
				if (v != null && net.veloclient.launcher.doctor.ModRequirements.acceptsMod(modsDir, modId, v)) {
					chosen = Optional.of(candidate);
					break;
				}
			}
		}
		if (chosen.isEmpty()) {
			return Optional.empty();
		}
		// ...and the build must fit what's installed: step back to the newest one that does (or leave the mod out)
		chosen = firstThatFits(slug, modId, modsDir, fitting, chosen.get());
		if (chosen.isEmpty()) {
			LauncherLog.info("Skipping " + slug + " - no build of it fits the installed mods");
			return Optional.empty();
		}
		ModrinthClient.ProjectVersion projectVersion = chosen.get();
		Set<String> loading = enabledModIds(modsDir);
		boolean unmetDependency = projectVersion.requiredDependencies().stream()
				.anyMatch(d -> !FABRIC_API_PROJECT_ID.equals(d.projectId()) && !PLACEHOLDER_API_PROJECT_ID.equals(d.projectId())
						// one of ours (Sodium for Cull Fewer Leaves) - fine while it's really in the folder
						&& !loading.contains(OWN_DEPENDENCIES.getOrDefault(d.projectId(), "\0")));
		if (unmetDependency) {
			// Fabric API is always installed alongside velo-client (FabricApiInstaller); anything
			// else would need resolving, which this installer doesn't guess at - skip that mod.
			LauncherLog.info("Skipping " + slug + " - it has required dependencies");
			return Optional.empty();
		}
		ModrinthClient.VersionFile file = projectVersion.primaryFile().orElse(null);
		if (file == null || file.filename() == null || !file.filename().endsWith(".jar") || file.filename().contains("/")) {
			return Optional.empty();
		}
		Path cached = GameDataPaths.libraries().resolve("modrinth").resolve(slug).resolve(file.filename());
		Downloader.ensure(URI.create(file.url()), cached, file.sha1(), file.size(), b -> { });
		Path dest = modsDir.resolve(file.filename());
		Files.copy(cached, dest, StandardCopyOption.REPLACE_EXISTING);
		presentModIds.add(modId);
		LauncherLog.info("Installed performance mod " + file.filename() + " for " + version.id());
		return Optional.of(file.filename());
	}

	private static Optional<ModrinthClient.ProjectVersion> firstThatFits(String slug, String modId, Path modsDir,
			List<ModrinthClient.ProjectVersion> fitting, ModrinthClient.ProjectVersion preferred) throws IOException {
		List<ModrinthClient.ProjectVersion> order = new java.util.ArrayList<>();
		order.add(preferred);
		int from = fitting.indexOf(preferred);
		order.addAll(fitting.subList(from + 1, Math.min(fitting.size(), from + 9)));
		for (ModrinthClient.ProjectVersion candidate : order) {
			ModrinthClient.VersionFile f = candidate.primaryFile().orElse(null);
			if (f == null || f.filename() == null || !f.filename().endsWith(".jar") || f.filename().contains("/")) {
				continue;
			}
			Path cached = GameDataPaths.libraries().resolve("modrinth").resolve(slug).resolve(f.filename());
			Downloader.ensure(URI.create(f.url()), cached, f.sha1(), f.size(), b -> { });
			if (net.veloclient.launcher.doctor.ModRequirements.requirementsMet(cached, modsDir)
					&& net.veloclient.launcher.doctor.ModRequirements.acceptsMod(modsDir, modId,
							net.veloclient.launcher.doctor.ModRequirements.versionOf(cached) == null ? ""
									: net.veloclient.launcher.doctor.ModRequirements.versionOf(cached))) {
				return Optional.of(candidate);
			}
		}
		return Optional.empty();
	}

	private static final String DH_SLUG = "distanthorizons";
	private static final String DH_MOD_ID = "distanthorizons";

	/**
	 * Distant Horizons: LOD terrain - far chunks drawn as simplified meshes, so the landscape reaches many times past
	 * the render distance at a fraction of the cost of real chunks. Off by default (it builds its LOD data on the CPU in
	 * the background and keeps a database per world, so it costs RAM and disk); since DH 3.3 it renders through Mojang's
	 * own render API on 26.2+, so it works on Vulkan as well as OpenGL.
	 *
	 * <p>On: installs the build for this game version (swapping ours when the profile changed version). Off: removes only
	 * the jar Velo installed - a Distant Horizons the player added themselves is never touched either way.
	 */
	private static void syncDistantHorizons(State state, Path modsDir, GameVersion version) {
		try {
			Path ours = state.distantHorizonsFile == null ? null : modsDir.resolve(state.distantHorizonsFile);
			boolean stale = ours != null && !version.id().equals(state.distantHorizonsGameVersion);
			if (ours != null && (!state.distantHorizons || stale)) {
				Files.deleteIfExists(ours);
				Files.deleteIfExists(modsDir.resolve(state.distantHorizonsFile + ".disabled"));
				LauncherLog.info("Removed " + state.distantHorizonsFile + (stale ? " - the profile now runs another version" : " - Distant Horizons switched off"));
				state.distantHorizonsFile = null;
				state.distantHorizonsGameVersion = null;
				ours = null;
			}
			if (!state.distantHorizons || ours != null && Files.exists(ours)) {
				return;
			}
			Files.createDirectories(modsDir);
			Set<String> present = installedModIds(modsDir);
			if (present.contains(DH_MOD_ID)) {
				return; // the player's own copy
			}
			installOne(DH_SLUG, DH_MOD_ID, version, modsDir, present).ifPresentOrElse(fileName -> {
				state.distantHorizonsFile = fileName;
				state.distantHorizonsGameVersion = version.id();
			}, () -> LauncherLog.info("No Distant Horizons build for " + version.id() + " - launching without it"));
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Couldn't set up Distant Horizons - launching without changes", e);
		}
	}

	/**
	 * Vulkan for 1.21.11 (2026-11-28): that version only renders through OpenGL, so picking
	 * Vulkan in the profile installs VulkanMod and sets aside (renames {@code .disabled}) every mod that can't run next to it -
	 * Sodium and its add-ons, ImmediatelyFast, Gnetum, Iris... Picking OpenGL again removes Velo's VulkanMod and puts exactly
	 * those files back. True when this launch runs VulkanMod.
	 */
	private static boolean syncVulkanMod(String instanceId, State state, Path modsDir, GameVersion version) {
		boolean wanted = GraphicsApi.viaVulkanMod(version.id()) && GraphicsApi.VULKAN.equals(GraphicsApi.effective(instanceId, version.id()));
		try {
			Files.createDirectories(modsDir);
			if (state.vulkanParked == null) {
				state.vulkanParked = new java.util.ArrayList<>();
			}
			Path ours = state.vulkanModFile == null ? null : modsDir.resolve(state.vulkanModFile);
			boolean stale = ours != null && !version.id().equals(state.vulkanModGameVersion);
			if (ours != null && (!wanted || stale)) {
				Files.deleteIfExists(ours);
				Files.deleteIfExists(modsDir.resolve(state.vulkanModFile + ".disabled"));
				LauncherLog.info("Removed " + state.vulkanModFile + (stale ? " - the profile now runs another version"
						: GraphicsApi.ownRenderer(version.id()) ? " - Velo's own Vulkan renderer does it now" : " - back on OpenGL"));
				state.vulkanModFile = null;
				state.vulkanModGameVersion = null;
				ours = null;
			}
			if (!wanted) {
				for (String parked : state.vulkanParked) {
					Path off = modsDir.resolve(parked + ".disabled");
					if (Files.exists(off) && !Files.exists(modsDir.resolve(parked))) {
						Files.move(off, modsDir.resolve(parked));
						LauncherLog.info("Put " + parked + " back - the profile runs OpenGL again");
					}
				}
				state.vulkanParked.clear();
				return false;
			}
			Set<String> present = installedModIds(modsDir);
			if (!present.contains("vulkanmod")) {
				Optional<String> file = installOne("vulkanmod", "vulkanmod", version, modsDir, present);
				if (file.isEmpty()) {
					LauncherLog.info("No VulkanMod build for " + version.id() + " - this launch runs OpenGL");
					return false;
				}
				state.vulkanModFile = file.get();
				state.vulkanModGameVersion = version.id();
			}
			// everything that would stop VulkanMod (or the game) from starting goes aside
			try (Stream<Path> files = Files.list(modsDir)) {
				for (Path jar : files.filter(p -> p.getFileName().toString().endsWith(".jar")).toList()) {
					String id = modIdOf(jar);
					if (id != null && VULKAN_CLASH_IDS.contains(id)) {
						String name = jar.getFileName().toString();
						Files.move(jar, modsDir.resolve(name + ".disabled"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
						if (!state.vulkanParked.contains(name)) {
							state.vulkanParked.add(name);
						}
						LauncherLog.info("Set " + name + " aside - it can't run next to VulkanMod (back when the profile runs OpenGL)");
					}
				}
			}
			return true;
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Couldn't set up VulkanMod - launching with what's there", e);
			return false;
		}
	}

	/** The Fabric mod id inside {@code jar}, or null. */
	private static String modIdOf(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry("fabric.mod.json");
			if (entry == null) {
				return null;
			}
			try (var in = zip.getInputStream(entry)) {
				return com.google.gson.JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().get("id").getAsString();
			}
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * A mod the player opts into from the game (C2ME, Alternate Current): its module writes {@code key=true/false} to
	 * {@code config/velo-client/experimental-mods.properties} in the profile's game folder; the next launch installs it
	 * for this version or removes the copy Velo installed. A copy the player added themselves is never touched.
	 * {@code file}/{@code gameVersion} are what Velo installed so far; {@code store} records the new state.
	 */
	private static void syncOptIn(String instanceId, String key, String slug, String modId, String label, Path modsDir, GameVersion version,
			String file, String gameVersion, java.util.function.BiConsumer<String, String> store) {
		try {
			Path flags = net.veloclient.launcher.instance.InstancePaths.gameDir(instanceId).resolve("config").resolve("velo-client")
					.resolve("experimental-mods.properties");
			boolean wanted = false;
			if (Files.exists(flags)) {
				java.util.Properties props = new java.util.Properties();
				try (var in = Files.newBufferedReader(flags, java.nio.charset.StandardCharsets.UTF_8)) {
					props.load(in);
				}
				wanted = Boolean.parseBoolean(props.getProperty(key, "false"));
			}
			Path ours = file == null ? null : modsDir.resolve(file);
			boolean stale = ours != null && !version.id().equals(gameVersion);
			if (ours != null && (!wanted || stale)) {
				Files.deleteIfExists(ours);
				Files.deleteIfExists(modsDir.resolve(file + ".disabled"));
				LauncherLog.info("Removed " + file + (stale ? " - the profile now runs another version" : " - " + label + " switched off in game"));
				store.accept(null, null);
				ours = null;
			}
			if (!wanted || ours != null && Files.exists(ours)) {
				return;
			}
			Files.createDirectories(modsDir);
			Set<String> present = installedModIds(modsDir);
			if (present.contains(modId)) {
				return; // the player's own copy
			}
			installOne(slug, modId, version, modsDir, present).ifPresentOrElse(fileName -> store.accept(fileName, version.id()),
					() -> LauncherLog.info("No " + label + " build for " + version.id() + " - launching without it"));
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Couldn't set up " + label + " - launching without changes", e);
		}
	}

	/**
	 * Velo's starting config for a mod it just installed, only when the player has none yet. Gnetum: no "HUD FPS"
	 * counter of its own on screen (Velo has its FPS display).
	 */
	private static void writeDefaultConfig(String slug, Path gameDir) {
		// A full file (Gnetum's own defaults, one value changed): a partial one could leave its other settings unset.
		String file = switch (slug) {
			case "gnetum" -> "gnetum.json";
			default -> null;
		};
		if (file == null) {
			return;
		}
		Path target = gameDir.resolve("config").resolve(file);
		try (InputStream in = PerformanceModsInstaller.class.getResourceAsStream("/net/veloclient/launcher/modconfig/" + file)) {
			if (in != null && !Files.exists(target)) {
				Files.createDirectories(target.getParent());
				Files.copy(in, target);
			}
		} catch (IOException e) {
			LauncherLog.warn("Couldn't write the default config for " + slug, e);
		}
	}

	/**
	 * Ixeris moves window event polling off the render thread. On 1.21.x (OpenGL) under Windows its polling thread stopped
	 * during startup in several reports and the game hung on a white "not responding" window until Windows killed it
	 * (exit -805306369). It stays where it was measured to help and no hang was reported: the Vulkan versions (26.2+)
	 * and other systems.
	 */
	static boolean ixerisSafe(GameVersion version) {
		boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
		return !windows || !version.id().startsWith("1.");
	}

	/** Mod ids (plus "provides" aliases) of every jar in {@code modsDir}, enabled or disabled. */
	private static final Map<Path, Map.Entry<Long, Set<String>>> FOLDER_IDS = new java.util.concurrent.ConcurrentHashMap<>();
	/** Modrinth slugs whose jar declares another mod id. */
	private static final Map<String, String> SLUG_IDS = Map.of("simple-voice-chat", "voicechat", "fabric-api", "fabric-api",
			"ferrite-core", "ferritecore", "c2me-fabric", "c2me", "distanthorizons", "distanthorizons", "iris", "iris", "xaeros-minimap", "xaerominimap",
			"xaeros-world-map", "xaeroworldmap", "appleskin", "appleskin");

	/**
	 * Whether a Modrinth project (by slug) is already in {@code modsDir} - also when it isn't in the launcher's own list (a
	 * performance mod installed here, a jar dropped in by hand): matched by the mod id its jar declares. Cached per folder
	 * change. For the Mods page, which offered installed mods to "Add" again.
	 */
	public static boolean hasMod(Path modsDir, String slug) {
		if (slug == null || modsDir == null) {
			return false;
		}
		Set<String> ids;
		try {
			long stamp = Files.getLastModifiedTime(modsDir).toMillis();
			var cached = FOLDER_IDS.get(modsDir);
			if (cached != null && cached.getKey() == stamp) {
				ids = cached.getValue();
			} else {
				ids = installedModIds(modsDir);
				FOLDER_IDS.put(modsDir, Map.entry(stamp, ids));
			}
		} catch (IOException e) {
			return false;
		}
		String id = SLUG_IDS.getOrDefault(slug, MODS.getOrDefault(slug, slug));
		if (ids.contains(id)) {
			return true;
		}
		String plain = slug.replace("-", "").replace("_", "");
		for (String present : ids) {
			if (present.replace("-", "").replace("_", "").equals(plain)) {
				return true;
			}
		}
		return false;
	}

	private static Set<String> installedModIds(Path modsDir) throws IOException {
		return modIds(modsDir, true);
	}

	/** Mod ids of the jars that will really load (not .disabled). */
	private static Set<String> enabledModIds(Path modsDir) throws IOException {
		return modIds(modsDir, false);
	}

	private static Set<String> modIds(Path modsDir, boolean withDisabled) throws IOException {
		Set<String> ids = new HashSet<>();
		try (Stream<Path> files = Files.list(modsDir)) {
			for (Path jar : files.filter(p -> {
				String name = p.getFileName().toString();
				return name.endsWith(".jar") || withDisabled && name.endsWith(".jar.disabled");
			}).toList()) {
				try (ZipFile zip = new ZipFile(jar.toFile())) {
					ZipEntry entry = zip.getEntry("fabric.mod.json");
					if (entry == null) {
						continue;
					}
					try (InputStream in = zip.getInputStream(entry)) {
						JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
						if (json.has("id")) {
							ids.add(json.get("id").getAsString());
						}
						if (json.has("provides") && json.get("provides").isJsonArray()) {
							json.getAsJsonArray("provides").forEach(e -> ids.add(e.getAsString()));
						}
					}
				} catch (IOException | RuntimeException ignored) {
					// Not a readable mod jar - irrelevant here.
				}
			}
		}
		return ids;
	}
}

package net.veloclient.launcher.launch;

import net.veloclient.launcher.LauncherLog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Installs the bundled velo-client jar for a given Minecraft version into a
 * profile's mods folder. The jars themselves are baked into this launcher's
 * own classpath at build time (see launcher/build.gradle's
 * {@code bundleGameJars} task, which copies each version's built jar from
 * {@code versions/<version>/build/libs/} into
 * {@code net/veloclient/launcher/gamejars/<version>.jar}), so the launcher
 * works fully offline. Newer jars fetched by the in-launcher updater
 * ({@link UpdateService}) take precedence over the bundled ones.
 */
public final class GameJars {

	private GameJars() {
	}

	/**
	 * Removes any previously-installed {@code velo-client-*.jar} from
	 * {@code modsDir} (same dedup logic {@code build-and-deploy.sh} uses for
	 * the real {@code .minecraft/mods}, so a stale version never lingers),
	 * then copies the current bundled jar in - unless the file already there
	 * is byte-identical to what would be copied, in which case nothing is
	 * touched at all.
	 *
	 * <p>That skip isn't just an optimization: this runs at the start of
	 * <em>every</em> launch, including a second concurrent launch of the
	 * same profile (multi-instancing) or a Quick Launch while an earlier
	 * launch of it is still running - and a running JVM keeps its own mod
	 * jars open for the whole session. Windows (unlike Linux) refuses to
	 * delete or overwrite a file that's still open elsewhere
	 * ({@code FileSystemException}: "the process cannot access the file
	 * because it is being used by another process" - confirmed in a real
	 * crash log, not hypothetical), which used to take down the entire
	 * launch with an uncaught exception. Since a relaunch of the same
	 * profile is normally installing the exact same bytes it already
	 * installed moments earlier, skipping the no-op delete+copy avoids ever
	 * touching the locked file in the first place for that common case. If
	 * the content genuinely differs (a real upgrade landed while an old
	 * instance of the same profile is still open) and the file is locked,
	 * the failure is now logged and the stale jar is left in place rather
	 * than crashing the launch - the user just won't see the new version
	 * until they close the older instance and relaunch.
	 */
	public static void installInto(Path modsDir, GameVersion version) {
		try {
			installClientJar(modsDir, version);
		} finally {
			// After the client jar is in place: Addons built for another Velo Client version are switched off, not crashed on.
			PlusAddons.disableMismatched(modsDir);
		}
	}

	/**
	 * Brings every profile that already has a Velo jar up to this launcher's one. Play does that for the profile it
	 * starts; without this, a profile not started since an update (a fresh copy, say) kept showing the old version
	 * (VELO-181, 2026-11-26). Running profiles are left alone. Background thread.
	 */
	public static void refreshProfiles() {
		java.util.Map<String, byte[]> jars = new java.util.HashMap<>();
		for (net.veloclient.launcher.instance.Instance instance : net.veloclient.launcher.instance.InstanceStore.loadAll()) {
			try {
				GameVersion version = GameVersion.byId(instance.mcVersion());
				Path modsDir = net.veloclient.launcher.instance.InstancePaths.modsDir(instance.id());
				if (!Files.isDirectory(modsDir) || net.veloclient.launcher.instance.RunningInstanceManager.countRunning(instance.id()) > 0) {
					continue;
				}
				List<Path> installed;
				try (Stream<Path> files = Files.list(modsDir)) {
					installed = files.filter(GameJars::isVeloJar).toList();
				}
				if (installed.isEmpty()) {
					continue; // no Velo in it (yet): Play decides
				}
				if (!jars.containsKey(version.id())) {
					jars.put(version.id(), currentBytes(version.id()));
				}
				byte[] current = jars.get(version.id());
				Path dest = modsDir.resolve("velo-client-" + version.id() + ".jar");
				if (current == null || installed.equals(List.of(dest)) && Arrays.equals(current, Files.readAllBytes(dest))) {
					continue;
				}
				// the new one first, complete, then the old ones go: never a profile without Velo or with half a jar
				Path partial = modsDir.resolve(dest.getFileName() + ".part");
				Files.write(partial, current);
				Files.move(partial, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				for (Path old : installed) {
					if (!old.equals(dest)) {
						Files.deleteIfExists(old);
					}
				}
				PlusAddons.disableMismatched(modsDir); // as after Play: an Addons jar for the old build is off, not a crash
				LauncherLog.info("Updated the Velo jar of profile " + instance.name());
			} catch (IOException | RuntimeException e) {
				LauncherLog.warn("Couldn't update the Velo jar of profile " + instance.name() + " - Play will", e);
			}
		}
	}

	private static void installClientJar(Path modsDir, GameVersion version) {
		try {
			Files.createDirectories(modsDir);
			byte[] bundled = currentBytes(version.id());
			if (bundled == null) {
				if (version.ordinal() < GameVersion.MC_1_21_11.ordinal()) {
					// Velo isn't built for this version yet: the profile plays with the player's own mods.
					LauncherLog.info("No velo-client jar for Minecraft " + version.id() + " yet - launching without it");
					return;
				}
				throw new IllegalStateException("No bundled velo-client jar for Minecraft " + version.id()
						+ " (was the launcher built with ./gradlew :launcher:build?)");
			}
			installAddons(modsDir, version);
			Path dest = modsDir.resolve("velo-client-" + version.id() + ".jar");
			if (Files.exists(dest) && Arrays.equals(bundled, Files.readAllBytes(dest))) {
				return;
			}
			try (Stream<Path> existing = Files.list(modsDir)) {
				for (Path file : existing.filter(GameJars::isVeloJar).toList()) {
					try {
						Files.delete(file);
					} catch (IOException e) {
						LauncherLog.warn("Couldn't remove old mod jar " + file.getFileName()
								+ " (likely still open in another running instance of this profile) - leaving it in place", e);
					}
				}
			}
			try {
				Files.write(dest, bundled, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
			} catch (IOException e) {
				LauncherLog.warn("Couldn't update " + dest.getFileName()
						+ " (likely locked by another running instance of this profile) - it'll stay on its current version until that instance is closed", e);
			}
		} catch (IOException e) {
			throw new RuntimeException("Failed to install velo-client jar into " + modsDir, e);
		}
	}

	/**
	 * The jar that would be installed for {@code key} ({@code "26.2"} or {@code "26.2-addons"}): a
	 * newer one the in-launcher updater downloaded (see {@link UpdateService}) if there is one for
	 * this launcher's version or later, else the copy bundled into the launcher. Null if neither.
	 */
	static byte[] currentBytes(String key) throws IOException {
		Path cached = UpdateService.gameJarsDir().resolve(key + ".jar");
		if (!net.veloclient.launcher.AppVersion.DEV && Files.exists(cached) && cacheIsCurrent()) {   // dev: always its own bundled jars
			return Files.readAllBytes(cached);
		}
		try (InputStream in = GameJars.class.getResourceAsStream("/net/veloclient/launcher/gamejars/" + key + ".jar")) {
			return in == null ? null : in.readAllBytes();
		}
	}

	/**
	 * True when the Velo jar this launcher bundles for {@code mcVersion} brings Velo's own Vulkan renderer (1.21.11 dev
	 * builds so far; bundleGameJars writes the marker).
	 */
	public static boolean hasOwnVulkan(String mcVersion) {
		return "1.21.11".equals(mcVersion)
				&& GameJars.class.getResource("/net/veloclient/launcher/gamejars/" + mcVersion + ".vulkan") != null;
	}

	/** When the bundled jars were built into this launcher (0 if unknown). */
	static long bundledAt() {
		try (InputStream in = GameJars.class.getResourceAsStream("/net/veloclient/launcher/gamejars/build.properties")) {
			if (in == null) {
				return 0;
			}
			java.util.Properties p = new java.util.Properties();
			p.load(in);
			return Long.parseLong(p.getProperty("builtAt", "0").strip());
		} catch (IOException | NumberFormatException e) {
			return 0;
		}
	}

	/** Downloaded jars from an older release than this launcher (it was updated since) are ignored. */
	private static boolean cacheIsCurrent() {
		Path props = UpdateService.gameJarsDir().resolve("cache.properties");
		try (var reader = Files.newBufferedReader(props)) {
			java.util.Properties p = new java.util.Properties();
			p.load(reader);
			String version = p.getProperty("version", "0");
			return UpdateService.compare(version, net.veloclient.launcher.AppVersion.VERSION) >= 0;
		} catch (IOException e) {
			return false;
		}
	}

	/** The Velo Client Addons are Velo+ only and come from the server - see {@link PlusAddons}. */
	private static void installAddons(Path modsDir, GameVersion version) {
		PlusAddons.sync(modsDir, version);
	}

	private static boolean isAddonsJar(Path path) {
		String name = path.getFileName().toString();
		return name.startsWith("velo-addons-") && (name.endsWith(".jar") || name.endsWith(".jar.disabled") || name.endsWith(".jar.mismatch"));
	}

	/**
	 * Whether {@link #installInto} would leave this profile's mods folder exactly as it is: the Velo jar there is the one
	 * that would be installed, no older Velo jar sits beside it and there are no Addons (those can be switched on, off or
	 * replaced). Play asks this before ending an Instant Play game that waits for the profile - it is only in the way
	 * when its files change (and Windows can't replace a jar a running game has open).
	 */
	public static boolean isCurrent(Path modsDir, GameVersion version) {
		try {
			Path jar = modsDir.resolve("velo-client-" + version.id() + ".jar");
			try (Stream<Path> files = Files.list(modsDir)) {
				if (files.anyMatch(p -> isAddonsJar(p) || isVeloJar(p) && !p.equals(jar))) {
					return false;
				}
			}
			byte[] bundled = currentBytes(version.id());
			return bundled == null || Files.isRegularFile(jar) && Arrays.equals(bundled, Files.readAllBytes(jar));
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static boolean isVeloJar(Path path) {
		String name = path.getFileName().toString();
		return name.startsWith("velo-client-") && name.endsWith(".jar");
	}
}

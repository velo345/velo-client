package net.veloclient.launcher.instance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Tester launcher starts with everything the normal launcher has: launcher + client settings, account, cosmetics,
 * saved profiles and every profile (instance with mods, packs, options and worlds). It copies - the normal launcher's
 * files are only read, so both launchers keep working side by side.
 *
 * <p>Settings are taken over once (marker config/.imported-from-normal; the Tester's old config is kept in
 * config-before-import). Profiles are copied one by one, each only once (config/imported-profiles.txt), so a profile
 * deleted in the Tester stays deleted. Worlds and screenshots follow in the background so start-up stays fast.
 */
public final class TesterProfileImport {

	/** Never copied: per-run junk and locks. */
	private static final Set<String> SKIP = Set.of("logs", "crash-reports", "natives", ".velo-launch.lock", "session.lock",
			"launcher.lock", "launcher.port");
	/** Heavy instance folders copied after start-up. */
	private static final Set<String> LATER = Set.of("saves", "screenshots", "replay_recordings", "world-backups");
	/** Small top-level folders merged in (missing files only). */
	private static final List<String> TOP_DIRS = List.of("saved-profiles", "profiles", "capes", "skins", "backgrounds",
			"crosshairs", "hud-images", "icons", "worldmap", "cloud", "lyrics-cache");
	private static final List<String> TOP_FILES = List.of("arcade.json", "ai-launch.json");

	private TesterProfileImport() {
	}

	/** Called from VeloPaths while it resolves the root (so before anything reads a setting). Never throws. */
	public static void seed(Path normalRoot, Path devRoot) {
		try {
			if (normalRoot.normalize().equals(devRoot.normalize()) || !Files.isDirectory(normalRoot)) {
				return;
			}
			Files.createDirectories(devRoot.resolve("config"));
			importSettingsOnce(normalRoot, devRoot);
			List<Path> later = importProfiles(normalRoot.resolve("instances"), devRoot.resolve("instances"), devRoot);
			if (!later.isEmpty()) {
				Thread t = new Thread(() -> {
					for (int i = 0; i + 1 < later.size(); i += 2) {
						mergeQuietly(later.get(i), later.get(i + 1));
					}
				}, "velo-tester-import");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY);
				t.start();
			}
		} catch (Throwable ignored) {
			// the Tester just starts empty then
		}
	}

	private static void importSettingsOnce(Path normalRoot, Path devRoot) throws IOException {
		Path marker = devRoot.resolve("config").resolve(".imported-from-normal");
		if (Files.exists(marker) || !Files.isDirectory(normalRoot.resolve("config"))) {
			return;
		}
		Path config = devRoot.resolve("config");
		Path backup = devRoot.resolve("config-before-import");
		if (!Files.exists(backup)) {
			copyTree(config, backup, true, Set.of());
		}
		// the normal launcher's settings win over the Tester's fresh defaults
		copyTree(normalRoot.resolve("config"), config, true, Set.of());
		for (String dir : TOP_DIRS) {
			mergeQuietly(normalRoot.resolve(dir), devRoot.resolve(dir));
		}
		for (String file : TOP_FILES) {
			Path from = normalRoot.resolve(file);
			try {
				if (Files.isRegularFile(from)) {
					Files.copy(from, devRoot.resolve(file), StandardCopyOption.REPLACE_EXISTING);
				}
			} catch (IOException ignored) {
				// keep the Tester's
			}
		}
		Files.writeString(marker, "imported\n", StandardCharsets.UTF_8);
	}

	/** Copies new profiles now (without worlds); returns from/to pairs of the heavy folders still to copy. */
	private static List<Path> importProfiles(Path source, Path dest, Path devRoot) {
		List<Path> later = new java.util.ArrayList<>();
		if (!Files.isDirectory(source)) {
			return later;
		}
		Path marker = devRoot.resolve("config").resolve("imported-profiles.txt");
		Set<String> done = new HashSet<>();
		try {
			if (Files.exists(marker)) {
				done.addAll(Files.readAllLines(marker, StandardCharsets.UTF_8));
			}
		} catch (IOException ignored) {
			// treat as none imported
		}
		List<Path> dirs;
		try (var list = Files.list(source)) {
			dirs = list.filter(d -> Files.isRegularFile(d.resolve("instance.json"))).toList();
		} catch (IOException e) {
			return later;
		}
		for (Path dir : dirs) {
			String id = dir.getFileName().toString();
			Path target = dest.resolve(id);
			if (done.contains(id) || Files.exists(target)) {
				continue;
			}
			Path temp = dest.resolve("." + id + ".importing");
			try {
				Files.createDirectories(dest);
				deleteQuietly(temp);
				copyTree(dir, temp, false, LATER);
				Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
				Files.writeString(marker, id + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
				findHeavy(dir, target, later);
			} catch (IOException e) {
				deleteQuietly(temp);
			}
		}
		return later;
	}

	/** Worlds etc. sit in the instance or its .minecraft folder - queue both places. */
	private static void findHeavy(Path from, Path to, List<Path> later) {
		try (var walk = Files.walk(from, 3)) {
			for (Path p : walk.filter(Files::isDirectory).toList()) {
				if (LATER.contains(p.getFileName().toString())) {
					later.add(p);
					later.add(to.resolve(from.relativize(p).toString()));
				}
			}
		} catch (IOException ignored) {
			// no worlds then
		}
	}

	private static void mergeQuietly(Path from, Path to) {
		try {
			if (Files.isDirectory(from)) {
				copyTree(from, to, false, Set.of());
			}
		} catch (IOException ignored) {
			// partial copy is fine
		}
	}

	/** overwrite=false keeps files that already exist in the target. Locked files are skipped. */
	private static void copyTree(Path from, Path to, boolean overwrite, Set<String> skipDirs) throws IOException {
		if (!Files.isDirectory(from)) {
			return;
		}
		Files.walkFileTree(from, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
				String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
				if (!dir.equals(from) && (SKIP.contains(name) || skipDirs.contains(name))) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				Files.createDirectories(to.resolve(from.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				if (SKIP.contains(file.getFileName().toString())) {
					return FileVisitResult.CONTINUE;
				}
				Path target = to.resolve(from.relativize(file).toString());
				try {
					if (overwrite) {
						Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
					} else if (!Files.exists(target)) {
						Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
					}
				} catch (IOException locked) {
					// held by the running normal launcher/game: skip it, the rest still comes over
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException exc) {
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static void deleteQuietly(Path dir) {
		if (!Files.exists(dir)) {
			return;
		}
		try (var walk = Files.walk(dir)) {
			for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		} catch (IOException ignored) {
			// left for the next start
		}
	}
}

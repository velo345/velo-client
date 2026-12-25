package net.veloclient.launcher.launch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.launcher.AppVersion;
import net.veloclient.launcher.data.VeloPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The bridge to the native (Rust) launcher: this class is the Java side of {@code docs/rust-launcher-switch.md}; the Rust
 * twin is {@code launcher-rs/velo-system/src/engine.rs} + {@code app_update.rs}, and the two make the same decisions from the
 * same files.
 *
 * <p>A release or tester build carries {@code velo-client-launcher-<v>-native-<platform>.zip} next to the Java
 * {@code -app-} zip. When this launcher runs the {@link Engine#NATIVE native} engine it unpacks that zip into
 * {@code <root>/launcher-native/<v>/} (a folder of its own: {@link AppUpdate#cleanUp} deletes everything else in
 * {@code launcher-app/}), points {@code current.txt} there, and on the next start {@link #hop} starts the native binary and
 * ends this JVM. Java can't {@code exec}, so the child is a normal process; the jpackage install stays what it is (the
 * installed executable, the JavaFX files, the game's Java runtime), which is also the way back.
 *
 * <p>Safety is the Rust updater's: a version that doesn't show its window within 90 s twice in a row ({@code booting-<v>},
 * cleared by the native launcher's {@code started()}) is marked {@code failed-<v>} and Java starts again.
 */
public final class NativeHop {

	public enum Engine {
		JAVA, NATIVE
	}

	private static final String MANIFEST = "velo-launcher-app.json";
	private static final String FILE = "launcher-engine";
	private static final String POLICY_CACHE = "launcher-engine-policy";
	private static final long BOOT_TIMEOUT_MS = 90_000;
	/** How long {@link #hop} watches the child it started for an instant death. The parent has no window yet: waiting costs nothing visible. */
	private static final long INSTANT_DEATH_MS = 1_500;

	private NativeHop() {
	}

	public static Path root() {
		return VeloPaths.root().resolve("launcher-native");
	}

	// ------------------------------------------------------------------ which engine

	private static Engine parse(String text) {
		if (text == null) {
			return null;
		}
		return switch (text.strip().toLowerCase(Locale.ROOT)) {
			case "java" -> Engine.JAVA;
			case "native" -> Engine.NATIVE;
			default -> null;
		};
	}

	private static Engine read(Path file) {
		try {
			return Files.isRegularFile(file) ? parse(Files.readString(file, StandardCharsets.UTF_8)) : null;
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * This run's engine, never from the network: {@code -Dvelo.engine} / env {@code VELO_ENGINE}, else the player's file
	 * {@code <root>/launcher-engine}, else what the server said at the last update check, else Java.
	 */
	public static Engine engine() {
		String flag = System.getProperty("velo.engine");
		if (flag == null) {
			flag = System.getenv("VELO_ENGINE");
		}
		return engine(VeloPaths.root(), flag);
	}

	static Engine engine(Path root, String flag) {
		Engine e = parse(flag);
		if (e == null) {
			e = read(root.resolve(FILE));
		}
		if (e == null) {
			e = read(root.resolve(POLICY_CACHE));
		}
		return e == null ? Engine.JAVA : e;
	}

	/** The server's answer ({@code GET /v1/update-policy}: {@code engine}, or {@code testerEngine} in a tester build), kept for the next start. */
	static void rememberPolicy(Path root, String serverValue) {
		Engine e = parse(serverValue);
		if (e == null) {
			return;
		}
		try {
			if (read(root.resolve(POLICY_CACHE)) != e) {
				Files.createDirectories(root);
				Files.writeString(root.resolve(POLICY_CACHE), e.name().toLowerCase(Locale.ROOT), StandardCharsets.UTF_8);
			}
		} catch (IOException ignored) {
			// the next check writes it
		}
	}

	/** {@code --engine=java|native|auto} on the command line writes (or, for auto, deletes) the player's file. */
	static void applyArgs(Path root, String[] args) {
		for (String arg : args) {
			if (!arg.startsWith("--engine=")) {
				continue;
			}
			String value = arg.substring("--engine=".length());
			try {
				if (value.equalsIgnoreCase("auto")) {
					Files.deleteIfExists(root.resolve(FILE));
				} else if (parse(value) != null) {
					Files.createDirectories(root);
					Files.writeString(root.resolve(FILE), value.strip().toLowerCase(Locale.ROOT), StandardCharsets.UTF_8);
				}
			} catch (IOException ignored) {
				// no change
			}
		}
	}

	// ------------------------------------------------------------------ the zip

	/** The native zip of {@code version} for this platform among a release's assets, or null. */
	static UpdateService.Asset pick(List<UpdateService.Asset> assets, String version) {
		String name = "velo-client-launcher-" + version + "-native-" + AppUpdate.platform() + ".zip";
		for (UpdateService.Asset asset : assets) {
			if (asset.name().equals(name)) {
				return asset;
			}
		}
		return null;
	}

	/** The suffix of this platform's native zip in a tester build's file list. */
	static String zipSuffix() {
		return "-native-" + AppUpdate.platform() + ".zip";
	}

	/** The same rules as the Rust updater's {@code safe_entry}: a relative path of plain names, nothing that lands outside. */
	static boolean safeEntry(String name) {
		if (name.isEmpty() || name.contains("\\") || name.contains(":") || name.contains("..") || name.startsWith("/")) {
			return false;
		}
		for (String part : name.split("/", -1)) {
			if (part.isEmpty() || part.equals(".")) {
				return false;
			}
		}
		return true;
	}

	private static boolean plainName(String name) {
		return !name.isEmpty() && !name.contains("/") && !name.contains("\\") && !name.contains("..");
	}

	/** The update for {@code version} is unpacked, checked and next in line. */
	public static boolean isStaged(String version) {
		try {
			Path pointer = root().resolve("current.txt");
			return plainName(version) && Files.isRegularFile(pointer) && Files.readString(pointer, StandardCharsets.UTF_8).strip().equals(version)
					&& binaryOf(root().resolve(version)) != null && !Files.exists(root().resolve("failed-" + version));
		} catch (IOException e) {
			return false;
		}
	}

	/** This version's native launcher failed to start twice: it isn't downloaded again (that would repeat two bad starts every time). */
	public static boolean failed(String version) {
		return plainName(version) && Files.exists(root().resolve("failed-" + version));
	}

	/** The executable of an unpacked version (its manifest's {@code binary}), or null. */
	static Path binaryOf(Path dir) {
		try {
			JsonObject manifest = JsonParser.parseString(Files.readString(dir.resolve(MANIFEST), StandardCharsets.UTF_8)).getAsJsonObject();
			String binary = manifest.get("binary").getAsString();
			Path path = dir.resolve(binary);
			return safeEntry(binary) && Files.isRegularFile(path) ? path : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Unpacks a native app zip that is on disk into {@code launcher-native/<version>} - what the Rust
	 * {@code app_update::install_zip} does, entry for entry - and points current.txt at it; deletes the zip afterwards.
	 *
	 * @throws IOException also when the zip is for another platform or Java runtime (the caller then stays Java)
	 */
	public static void installZip(Path zip, String version, Consumer<String> status) throws IOException {
		if (!plainName(version)) {
			throw new IOException("Not a plain version: " + version);
		}
		long t0 = System.currentTimeMillis();
		Files.createDirectories(root());
		status.accept("Unpacking the native launcher...");
		Path target = root().resolve(version);
		UpdateService.log("[native] unpack " + zip + " -> " + target);
		if (Files.exists(target)) {
			try {
				deleteTree(target);
			} catch (IOException e) {
				UpdateService.log("[native] couldn't remove the older copy (" + e + ") - overwriting its files instead");
			}
		}
		Files.createDirectories(target);
		int files = 0;
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				String name = entry.getName();
				if (entry.isDirectory()) {
					continue;
				}
				if (!safeEntry(name)) {
					UpdateService.log("[native] skipped zip entry " + name);
					continue;
				}
				Path out = target.resolve(name);
				Files.createDirectories(out.getParent());
				Path part = out.resolveSibling(out.getFileName() + ".part");
				try (var stream = Files.newOutputStream(part)) {
					in.transferTo(stream);
				}
				moveRetry(part, out);
				files++;
			}
		} catch (IOException | RuntimeException e) {
			UpdateService.log("[native] unpack failed after " + files + " files: " + AppUpdate.describe(e));
			throw e instanceof IOException io ? io : new IOException(e);
		}
		try {
			check(target, version);
		} catch (IOException e) {
			UpdateService.log("[native] check failed: " + e.getMessage());
			try {
				deleteTree(target);
			} catch (IOException ignored) {
				// harmless: current.txt doesn't point at it
			}
			throw e;
		}
		Files.deleteIfExists(root().resolve("failed-" + version));
		Files.deleteIfExists(root().resolve("booting-" + version));
		Path tmp = root().resolve("current.txt.tmp");
		Files.writeString(tmp, version, StandardCharsets.UTF_8);
		moveRetry(tmp, root().resolve("current.txt"));
		UpdateService.log("[native] " + files + " files unpacked, current.txt -> " + version + " (" + (System.currentTimeMillis() - t0) + " ms)");
		try {
			Files.deleteIfExists(zip);
		} catch (IOException e) {
			UpdateService.log("[native] zip stays for now (" + e + ")");
		}
	}

	/** The unpacked folder must be complete, a native build for this platform, made for the Java runtime this install bundles. */
	private static void check(Path dir, String version) throws IOException {
		JsonObject manifest;
		try {
			manifest = JsonParser.parseString(Files.readString(dir.resolve(MANIFEST), StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (IOException | RuntimeException e) {
			throw new IOException("The native update has no manifest");
		}
		if (!manifest.has("kind") || !manifest.get("kind").getAsString().equals("native")) {
			throw new IOException("The update isn't a native launcher build");
		}
		int java = manifest.has("javaFeature") ? manifest.get("javaFeature").getAsInt() : -1;
		if (java != Runtime.version().feature()) {
			throw new IOException("The update needs Java " + java + ", this install has " + Runtime.version().feature());
		}
		if (!AppUpdate.platform().equals(manifest.has("platform") ? manifest.get("platform").getAsString() : "")) {
			throw new IOException("The update is for " + manifest.get("platform") + ", this is " + AppUpdate.platform());
		}
		if (manifest.has("files")) {
			for (var f : manifest.getAsJsonArray("files")) {
				if (!safeEntry(f.getAsString()) || !Files.isRegularFile(dir.resolve(f.getAsString()))) {
					throw new IOException("The update is missing " + f.getAsString());
				}
			}
		}
		String binary = manifest.has("binary") ? manifest.get("binary").getAsString() : "velo-launcher";
		if (!safeEntry(binary) || !Files.isRegularFile(dir.resolve(binary))) {
			throw new IOException("The update has no " + binary + " (version " + version + ")");
		}
		// a Mac runs it only inside a whole .app (Dock icon, Retina, automation text)
		if (AppUpdate.platform().startsWith("macos") && !binary.contains(".app/Contents/MacOS/")) {
			throw new IOException("The update is not a macOS app bundle (" + binary + ")");
		}
		// java.util.zip drops the file mode: the executable bit goes back on
		Path exe = dir.resolve(binary);
		if (!exe.toFile().setExecutable(true, false)) {
			UpdateService.log("[native] couldn't mark " + exe + " executable");
		}
	}

	// ------------------------------------------------------------------ start

	/**
	 * Call first in main(), before any window: when the engine is native and a native version is unpacked, starts it and
	 * returns true (this process must end). Never throws - anything odd just starts this Java launcher.
	 */
	public static boolean hop(String[] args) {
		try {
			applyArgs(VeloPaths.root(), args);
			// (also from a Java version that was itself hopped into: an installed launcher without this bridge hops into the
			// newest -app- zip, and this is where that one goes on to the native launcher)
			if (!AppUpdate.supported() || engine() != Engine.NATIVE) {
				return false;
			}
			Path pointer = root().resolve("current.txt");
			if (!Files.isRegularFile(pointer)) {
				return false;
			}
			String version = Files.readString(pointer, StandardCharsets.UTF_8).strip();
			if (!plainName(version) || UpdateService.compare(version, AppVersion.VERSION) < 0) {
				return false; // a stale native version under a newer Java install
			}
			Path binary = binaryOf(root().resolve(version));
			Path failed = root().resolve("failed-" + version);
			if (binary == null || Files.exists(failed)) {
				UpdateService.log("[native-hop] not starting " + version + ": binary " + (binary != null) + ", failed marker " + Files.exists(failed));
				return false;
			}
			// the last start of this version never showed a window: one more try, then back to Java for good
			Path booting = root().resolve("booting-" + version);
			int tries = 1;
			if (Files.exists(booting)) {
				long since = System.currentTimeMillis() - Files.getLastModifiedTime(booting).toMillis();
				int before = parseInt(Files.readString(booting, StandardCharsets.UTF_8).strip());
				if (since > BOOT_TIMEOUT_MS && before >= 2) {
					Files.writeString(failed, "didn't start twice", StandardCharsets.UTF_8);
					UpdateService.log("Native launcher " + version + " didn't start twice - using the installed Java launcher " + AppVersion.VERSION);
					return false;
				}
				tries = before + 1;
			}
			Files.writeString(booting, String.valueOf(tries), StandardCharsets.UTF_8);
			List<String> command = new ArrayList<>();
			command.add(binary.toString());
			command.addAll(java.util.Arrays.asList(args));
			command.add("--app-hop=" + version);
			command.add("--installed-exe=" + System.getProperty("jpackage.app-path"));
			command.add("-Dvelo.fromJava=true");
			command.add("-Dvelo.installedJava=" + System.getProperty("java.home"));
			UpdateService.log("Starting the native launcher " + version + " (installed Java launcher " + AppVersion.VERSION + ")");
			Process child = new ProcessBuilder(command).inheritIO().start();
			// A binary that can't even start (a system library this OS lacks, a file missing) dies within milliseconds: found out here,
			// so this very start goes on as the Java launcher instead of leaving the player with nothing (no window, no message) until
			// two such starts are over. A child that is still alive after INSTANT_DEATH_MS is running; one that ended with 0 is the
			// single-instance hand-over to a launcher that was open already (startup::run returns Startup::Exit, process exit code 0).
			if (child.waitFor(INSTANT_DEATH_MS, java.util.concurrent.TimeUnit.MILLISECONDS) && child.exitValue() != 0) {
				UpdateService.log("Native launcher " + version + " ended at once with exit code " + child.exitValue() + " (try " + tries + ")");
				if (tries >= 2) {
					Files.writeString(failed, "ended at once twice", StandardCharsets.UTF_8);
					UpdateService.log("Native launcher " + version + " can't start here - using the installed Java launcher " + AppVersion.VERSION);
				}
				return false;
			}
			// a hopped Java version that hands over never reaches its own window: it worked, say so (clears its booting marker)
			AppUpdate.started();
			return true;
		} catch (Throwable t) {
			try {
				UpdateService.log("Native hop failed: " + t);
			} catch (Throwable ignored) {
				// nothing
			}
			return false;
		}
	}

	// ------------------------------------------------------------------ staging in the background

	private static volatile boolean staging;

	/**
	 * After an update check: when the engine is native and the release has this platform's native zip that isn't unpacked yet,
	 * downloads and unpacks it quietly, then calls {@code ready} so the launcher can restart into it right away (else the next
	 * start runs it). {@code ready} only runs when this call unpacked it, so a build that fails to start can't cause a restart
	 * loop. Never throws, one try per session.
	 */
	public static void stageAsync(UpdateService.Release release, Runnable ready) {
		if (release == null || release.nativeZip() == null || staging || !AppUpdate.supported() || engine() != Engine.NATIVE
				|| isStaged(release.version()) || failed(release.version())) {
			return;
		}
		staging = true;
		Thread t = new Thread(() -> {
			try {
				UpdateService.log("[native] staging " + release.nativeZip().name());
				Path zip = UpdateService.updatesDir().resolve(release.nativeZip().name());
				UpdateService.downloadAsset(release.nativeZip(), zip, x -> { });
				installZip(zip, release.version(), s -> UpdateService.log("[native] " + s));
				ready.run();
			} catch (Exception e) {
				UpdateService.log("[native] staging failed - staying on the Java launcher: " + AppUpdate.describe(e));
			}
		}, "velo-native-stage");
		t.setDaemon(true);
		t.start();
	}

	// ------------------------------------------------------------------ files

	private static void moveRetry(Path from, Path to) throws IOException {
		IOException last = null;
		for (int attempt = 0; attempt < 25; attempt++) {
			try {
				Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (IOException e) {
				last = e;
				try {
					Thread.sleep(250);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		throw last;
	}

	private static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) {
			return;
		}
		try (var walk = Files.walk(dir)) {
			for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		}
	}

	private static int parseInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return 1;
		}
	}
}

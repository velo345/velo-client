package net.veloclient.server;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The oldest Velo Client version that may still be used ({@code <data>/update-policy.json}), set by the owner when a
 * hotfix has to reach everyone. Launchers (0.9.91+) below it open the update dialog on start and before Play.
 * {@code message}: optional line shown in that dialog (what the update fixes).
 *
 * <p>Which launcher engine players run (docs/rust-launcher-switch.md): {@code engine} for the public launcher,
 * {@code testerEngine} for the Velo Client Tester launcher - {@code "java"} (default) or {@code "native"} (the Rust build).
 * The launchers cache the answer locally and a local {@code launcher-engine} file beats it. Launchers that know
 * nothing about the field ignore it; the owner's panel keeps posting only {@code minimum} / {@code message}.
 */
final class UpdatePolicy {

	record Policy(String minimum, String message, String engine, String testerEngine) {
		Policy(String minimum, String message) {
			this(minimum, message, null, null);
		}

		/** The engine a launcher should run: "java" unless the owner set "native". */
		String engineOrDefault(boolean tester) {
			String e = tester ? testerEngine : engine;
			return "native".equals(e) ? "native" : "java";
		}
	}

	static final java.util.Set<String> ENGINES = java.util.Set.of("java", "native");

	private static final Gson GSON = new Gson();

	private final Path file;
	private volatile Policy policy = new Policy(null, null, null, null);

	UpdatePolicy(Path dataDir) throws IOException {
		this.file = dataDir.resolve("update-policy.json");
		if (Files.exists(file)) {
			Policy loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Policy.class);
			if (loaded != null) {
				policy = loaded;
			}
		}
	}

	Policy get() {
		return policy;
	}

	/**
	 * What {@code POST /v1/admin/update-policy} does with a body: a field that is not in the post keeps its value, so the panel's
	 * "Required update" form (minimum + message) never moves the engines and an engine-only post (the launcher switch) never
	 * clears the required version or its note. A blank string still clears one.
	 */
	synchronized Policy post(String minimum, String message, String engine, String testerEngine) throws ApiError, IOException {
		Policy p = policy;
		return set(minimum != null ? minimum : p.minimum(), message != null ? message : p.message(), engine != null || testerEngine != null,
				engine != null ? engine : p.engine(), testerEngine != null ? testerEngine : p.testerEngine());
	}

	synchronized Policy set(String minimum, String message) throws ApiError, IOException {
		return set(minimum, message, false, null, null);
	}

	/**
	 * {@code minimum} / {@code message} are always replaced (as before). The engines are only touched when
	 * {@code setEngines}: a post without them keeps the current choice, so the panel's old form can't flip the switch back.
	 */
	synchronized Policy set(String minimum, String message, boolean setEngines, String engine, String testerEngine) throws ApiError, IOException {
		String min = minimum == null || minimum.isBlank() ? null : minimum.trim();
		if (min != null && !min.matches("[0-9]{1,4}(\\.[0-9]{1,4}){1,3}")) {
			throw new ApiError(400, "The minimum version must look like 0.9.91");
		}
		String nextEngine = policy.engine();
		String nextTester = policy.testerEngine();
		if (setEngines) {
			nextEngine = engineName(engine);
			nextTester = engineName(testerEngine);
		}
		Policy next = new Policy(min, CloudBackupService.clean(message, 200), nextEngine, nextTester);
		Path temp = Files.createTempFile(file.getParent(), "update-policy-", ".tmp");
		Files.writeString(temp, GSON.toJson(next), StandardCharsets.UTF_8);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		policy = next;
		return next;
	}

	/** "java" / "native" (any case), blank or null = not set; anything else is refused. */
	private static String engineName(String value) throws ApiError {
		if (value == null || value.isBlank()) {
			return null;
		}
		String e = value.trim().toLowerCase(java.util.Locale.ROOT);
		if (!ENGINES.contains(e)) {
			throw new ApiError(400, "The launcher engine must be java or native");
		}
		return e;
	}

	/** Whether {@code version} is older than {@code minimum} (dotted numbers; "0.9.91" is newer than "0.9.9"). */
	static boolean older(String version, String minimum) {
		if (minimum == null) {
			return false;
		}
		if (version == null) {
			return true;
		}
		String[] a = version.split("[.+-]");
		String[] b = minimum.split("[.+-]");
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			int x = i < a.length ? number(a[i]) : 0;
			int y = i < b.length ? number(b[i]) : 0;
			if (x != y) {
				return x < y;
			}
		}
		return false;
	}

	private static int number(String part) {
		try {
			return Integer.parseInt(part);
		} catch (NumberFormatException e) {
			return 0;
		}
	}
}

package net.veloclient.launcher.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import net.veloclient.launcher.data.VeloPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Persists every signed-in account's refresh token + last-known profile to
 * {@code ~/.velo-client/config/account.json} (multiple accounts, one marked
 * active), and re-authenticates the active one silently on startup when
 * possible so the user doesn't have to enter the device code every launch.
 * The Minecraft access token itself is short-lived and always re-derived
 * from the refresh token rather than cached long-term.
 *
 * <p>Transparently migrates the older single-account file format (a bare
 * {@code MinecraftSession} object, from before account switching existed)
 * into a one-account version of the new format the first time it's read.
 */
public final class AuthSession {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String CONFIG_ID = "account.json";

	private record AccountsFile(List<MinecraftSession> accounts, String activeUuid) {
	}

	private AuthSession() {
	}

	/** The currently-active account, if any are saved. */
	public static Optional<MinecraftSession> loadCached() {
		AccountsFile file = load();
		return file.accounts().stream().filter(a -> a.uuid().equals(file.activeUuid())).findFirst()
				.or(() -> file.accounts().stream().findFirst());
	}

	/** Every saved account, active one first. */
	public static List<MinecraftSession> loadAllAccounts() {
		AccountsFile file = load();
		List<MinecraftSession> ordered = new ArrayList<>(file.accounts());
		ordered.sort((a, b) -> Boolean.compare(!a.uuid().equals(file.activeUuid()), !b.uuid().equals(file.activeUuid())));
		return ordered;
	}

	/** Adds/updates an account by uuid (e.g. after a fresh sign-in or a token refresh) and marks it active. */
	public static void save(MinecraftSession session) {
		AccountsFile file = load();
		List<MinecraftSession> accounts = new ArrayList<>(file.accounts());
		accounts.removeIf(a -> a.uuid().equals(session.uuid()));
		accounts.add(session);
		write(new AccountsFile(accounts, session.uuid()));
	}

	/** Switches the active account to an already-saved one (the account switcher dropdown), without re-authenticating. */
	public static Optional<MinecraftSession> switchTo(String uuid) {
		AccountsFile file = load();
		Optional<MinecraftSession> match = file.accounts().stream().filter(a -> a.uuid().equals(uuid)).findFirst();
		match.ifPresent(m -> write(new AccountsFile(file.accounts(), uuid)));
		return match;
	}

	/**
	 * Signs out one account. If other saved accounts remain, the first of
	 * them becomes active and is returned so the caller can switch straight
	 * into it instead of dropping back to "not signed in".
	 */
	public static Optional<MinecraftSession> remove(String uuid) {
		AccountsFile file = load();
		List<MinecraftSession> remaining = file.accounts().stream().filter(a -> !a.uuid().equals(uuid)).toList();
		String newActive = remaining.isEmpty() ? null : remaining.get(0).uuid();
		write(new AccountsFile(remaining, newActive));
		return remaining.stream().findFirst();
	}

	/** Wipes every saved account. */
	public static void clear() {
		write(new AccountsFile(List.of(), null));
	}

	/** Set when account.json existed but couldn't be read: the next write keeps the unreadable file instead of losing it. */
	private static volatile boolean unreadable;

	/**
	 * The saved accounts. A read that fails (Windows: another program has the file open for a moment; a half-written file)
	 * used to count as "no accounts", and the next save then wrote that over the file - every saved account gone. Now the
	 * read is retried, then the last good copy (account.json.bak) is used, and only if both fail it's "none" - with the
	 * file kept aside by the next write.
	 */
	private static AccountsFile load() {
		Path path = VeloPaths.config().resolve(CONFIG_ID);
		if (!Files.exists(path)) {
			unreadable = false;
			return new AccountsFile(List.of(), null);
		}
		for (int attempt = 0; attempt < 3; attempt++) {
			AccountsFile file = read(path);
			if (file != null) {
				unreadable = false;
				return file;
			}
			try {
				Thread.sleep(80L * (attempt + 1));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		AccountsFile backup = read(path.resolveSibling(CONFIG_ID + ".bak"));
		if (backup != null) {
			net.veloclient.launcher.LauncherLog.info("account.json couldn't be read - using the last good copy (account.json.bak)");
			unreadable = false;
			return backup;
		}
		net.veloclient.launcher.LauncherLog.info("account.json couldn't be read and has no good copy - it is kept aside on the next save");
		unreadable = true;
		return new AccountsFile(List.of(), null);
	}

	/** One read of an accounts file; null when it can't be read or parsed. */
	private static AccountsFile read(Path path) {
		if (!Files.exists(path)) {
			return null;
		}
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			JsonElement root = JsonParser.parseReader(reader);
			if (root == null || root.isJsonNull()) {
				return null;
			}
			if (root.isJsonObject() && root.getAsJsonObject().has("accounts")) {
				AccountsFile parsed = GSON.fromJson(root, AccountsFile.class);
				if (parsed == null) {
					return null;
				}
				return new AccountsFile(parsed.accounts() != null ? parsed.accounts() : List.of(), parsed.activeUuid());
			}
			// Legacy pre-multi-account format: a bare MinecraftSession.
			MinecraftSession legacy = GSON.fromJson(root, MinecraftSession.class);
			return legacy == null ? null : new AccountsFile(List.of(legacy), legacy.uuid());
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Writes to a temporary file and moves it over the real one, so a launcher that's killed (or exits) mid-write
	 * never leaves the sign-in empty or half written.
	 */
	private static void write(AccountsFile file) {
		VeloPaths.ensureDirectories();
		Path path = VeloPaths.config().resolve(CONFIG_ID);
		Path tmp = path.resolveSibling(CONFIG_ID + ".tmp");
		try {
			if (Files.exists(path)) {
				if (unreadable) {
					// the old file couldn't be read: kept aside, never overwritten
					Files.copy(path, path.resolveSibling(CONFIG_ID + ".broken-" + System.currentTimeMillis()));
					unreadable = false;
				} else if (read(path) != null) {
					// the last good version, for the next time a read fails
					Files.copy(path, path.resolveSibling(CONFIG_ID + ".bak"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
			}
			try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				GSON.toJson(file, writer);
			}
			moveIntoPlace(tmp, path);
		} catch (IOException e) {
			// Never fatal: the signed-in session still works for this run, it just has to sign in again next start.
			net.veloclient.launcher.LauncherLog.warn("Failed to save account session", e);
		}
	}

	/**
	 * Windows refuses to replace a file another process (antivirus, OneDrive, a second launcher) has open for a
	 * moment, so retry briefly and fall back to writing the file in place.
	 */
	private static void moveIntoPlace(Path tmp, Path path) throws IOException {
		IOException last = null;
		for (int attempt = 0; attempt < 5; attempt++) {
			try {
				try {
					Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
				} catch (java.nio.file.AtomicMoveNotSupportedException e) {
					Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
				return;
			} catch (IOException e) {
				last = e;
				try {
					Thread.sleep(60L * (attempt + 1));
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		try {
			Files.write(path, Files.readAllBytes(tmp));
			Files.deleteIfExists(tmp);
		} catch (IOException e) {
			e.addSuppressed(last);
			throw e;
		}
	}
}

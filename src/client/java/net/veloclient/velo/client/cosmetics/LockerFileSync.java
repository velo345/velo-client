package net.veloclient.velo.client.cosmetics;

import net.veloclient.velo.config.ConfigManager;
import net.veloclient.velo.config.SharedFileState;
import net.veloclient.velo.config.VeloPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The launcher's Locker and the game share the same files: what one equips (or a cloak it adds) shows up in the other
 * within half a second, without a restart. Each manager's {@code reloadFromDisk} only reads - it never saves - so a
 * change can't bounce back and forth. The name style watches its own file ({@code NameStyles}).
 *
 * <p>Changes are found by content ({@link SharedFileState}): the game's own writes are recorded when it saves
 * ({@link ConfigManager#save}), a half-written file waits for the next check, and a rewrite with the same size in the
 * same clock tick is still seen. Before a manager changes one of these files it calls {@link #pull} so it never writes
 * its stale copy over a newer launcher choice. Switching accounts reads everything again. Something new on you that
 * the wallet doesn't list yet (bought or granted in the launcher a moment ago) asks the server for the wallet again -
 * until then the renderer's ownership check would hide it.
 */
public final class LockerFileSync {

	private static final Map<String, Runnable> FILES = new LinkedHashMap<>();
	private static final SharedFileState STATE = ConfigManager.SHARED_FILES;
	// written on the client thread's check, read by pull (any thread); no lock is held while a manager reloads, so a
	// manager that calls pull from inside its own lock can't deadlock against the tick
	private static volatile String account;
	private static volatile boolean started;
	private static long capesStamp = Long.MIN_VALUE;
	private static long lastWalletAsk;
	private static int ticks;
	/** Set by the watching thread when a file moved; the client thread then compares contents. */
	private static volatile boolean moved;
	private static boolean watching;

	static {
		FILES.put("cosmetics-cape.json", CapeManager::reloadEquipped);
		FILES.put("cosmetics-wings.json", net.veloclient.velo.client.cosmetics.wings.WingsManager::reloadFromDisk);
		FILES.put("cosmetics-aura.json", net.veloclient.velo.client.cosmetics.aura.AuraManager::reloadFromDisk);
		FILES.put("cosmetics-wear.json", net.veloclient.velo.client.cosmetics.wear.WearManager::reloadFromDisk);
		FILES.put("cosmetics-killfx.json", net.veloclient.velo.client.cosmetics.killfx.KillFxManager::reloadFromDisk);
		FILES.put("cosmetics-emotes.json", net.veloclient.velo.client.emotes.EmoteCatalog::reloadFromDisk);
		FILES.put("cosmetics-shield.json", net.veloclient.velo.dev.shields.ShieldCosmetics::reloadFromDisk);
		// a launcher equipped something: its module goes on (equipped means visible)
		FILES.put(LockerVisibility.FILE, LockerVisibility::applyRequests);
	}

	private LockerFileSync() {
	}

	/** Client tick: try-on previews every tick, the files every 10 ticks (a few stat calls). */
	public static void tick() {
		CosmeticPreviews.tick();
		if (++ticks % 10 != 0) {
			return;
		}
		if (!started || moved || !java.util.Objects.equals(account, VeloPaths.account())) {
			moved = false;
			check();
			watch();
		}
	}

	/**
	 * The stat calls (about 40 with a few cloaks) ran on the client thread twice a second, and a busy disk held the frame
	 * (BUG-195). A file written in the last seconds always counts as moved: see {@link SharedFileState}.
	 */
	private static void watch() {
		if (watching) {
			return;
		}
		watching = true;
		Thread thread = new Thread(() -> {
			long last = 0;
			while (true) {
				try {
					Thread.sleep(500);
				} catch (InterruptedException e) {
					return;
				}
				long now = capesStamp();
				boolean recent = false;
				for (String name : FILES.keySet()) {
					Path file = VeloPaths.accountConfig(name);
					long modified = file.toFile().lastModified();
					recent |= modified != 0 && Math.abs(System.currentTimeMillis() - modified) < 4_000;
					now = now * 31 + modified;
					now = now * 31 + file.toFile().length();
				}
				if (now != last || recent) {
					last = now;
					moved = true;
				}
			}
		}, "velo-locker-files");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	/** Switched accounts in game: read the new one's files now, before anything saves. */
	public static void accountChanged() {
		if (started) {
			check();
		}
	}

	private static void check() {
		String now = VeloPaths.account();
		if (!started || !java.util.Objects.equals(account, now)) {
			boolean switched = started;
			started = true;
			account = now;
			STATE.clear();
			for (String name : FILES.keySet()) {
				STATE.baseline(VeloPaths.accountConfig(name));
			}
			capesStamp = capesStamp();
			// equips a launcher made while this game wasn't running (or for this account) switch their modules on now
			run(LockerVisibility::applyRequests);
			if (switched) {
				// Another account (switched in game): what's in memory is the old account's - read this one's files,
				// or the next save would write the old account's look into the new account's folder.
				for (Runnable reload : FILES.values()) {
					run(reload);
				}
				run(CapeManager::reloadFromDisk);
				changedOutside();
			}
			return;
		}
		boolean changed = false;
		for (Map.Entry<String, Runnable> entry : FILES.entrySet()) {
			if (STATE.changed(VeloPaths.accountConfig(entry.getKey()))) {
				run(entry.getValue());
				changed = true;
			}
		}
		long capes = capesStamp();
		if (capes != capesStamp) {
			capesStamp = capes;
			run(CapeManager::reloadFromDisk);
			changed = true;
		}
		if (changed) {
			changedOutside();
		}
	}

	/**
	 * Before changing {@code fileName} (e.g. {@code cosmetics-wings.json}): reads it first if the launcher changed it
	 * since the last check, so the save that follows starts from the launcher's choice instead of reverting it.
	 */
	public static void pull(String fileName) {
		Runnable reload = FILES.get(fileName);
		if (reload == null || !started || !java.util.Objects.equals(account, VeloPaths.account())) {
			return;
		}
		if (STATE.changed(VeloPaths.accountConfig(fileName))) {
			run(reload);
			changedOutside();
		}
	}

	private static void changedOutside() {
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
		// an open Locker (or other Locker-type window) redraws its "equipped" marks
		if (net.veloclient.velo.client.util.ClientCompat.currentScreen() instanceof net.veloclient.velo.client.gui.window.VeloWindow window) {
			try {
				window.lockerChangedOutside();
			} catch (RuntimeException e) {
				net.veloclient.velo.VeloClient.LOGGER.debug("Locker redraw failed", e);
			}
		}
		// Bought or granted in the launcher while the game runs: the wallet the game loaded at sign-in doesn't list it,
		// and every "do you own it" check (what's drawn on you, what's sent to others) would hide it. At most every 3 s.
		long time = System.currentTimeMillis();
		if (time - lastWalletAsk > 3_000 && net.veloclient.velo.client.network.VeloServerClient.sessionToken() != null) {
			lastWalletAsk = time;
			net.veloclient.velo.client.network.StoreClient.refreshWallet();
		}
	}

	private static void run(Runnable reload) {
		try {
			reload.run();
		} catch (RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.debug("Locker sync reload failed", e);
		}
	}

	private static long stamp(Path file) {
		try {
			return Files.exists(file) ? Files.getLastModifiedTime(file).toMillis() ^ Files.size(file) << 40 : 0;
		} catch (Exception e) {
			return -1;
		}
	}

	/** Changes when a cloak bundle is added, removed or rewritten (bundles are written with a rename, never in place). */
	private static long capesStamp() {
		try (var files = Files.list(VeloPaths.capes())) {
			long[] sum = {0};
			files.filter(p -> p.toString().endsWith(".velocape")).sorted()
					.forEach(p -> sum[0] = sum[0] * 31 + p.getFileName().hashCode() + stamp(p));
			return sum[0];
		} catch (Exception e) {
			return 0;
		}
	}
}

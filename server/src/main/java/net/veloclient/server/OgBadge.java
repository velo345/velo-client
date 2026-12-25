package net.veloclient.server;

/**
 * The OG badge: a thank-you for everyone who got Velo in its first two weeks (owner, 2026-11-07). Eligible = the
 * account's first sign-in ({@link StatsService#firstSeen}) is before the cutoff - by default the end of 14 November
 * 2026 in Berlin, two weeks after the public 1.0 launch on 1 November. {@code VELO_OG_CUTOFF} (epoch millis) moves it.
 * Opt-in: the badge only changes for others once the player switches to OG (game heartbeat, see SessionRegistry).
 */
final class OgBadge {

	/** 2026-11-15T00:00+01:00. */
	static final long DEFAULT_CUTOFF = 1_794_697_200_000L;

	private final StatsService stats;
	private final long cutoff;
	/** Accounts staff gave the badge by hand (a refund from the Discord bot) - eligible even after the cutoff. */
	private final java.util.Set<String> granted = new java.util.TreeSet<>();
	private final java.nio.file.Path grantsFile;

	OgBadge(StatsService stats, long cutoff) {
		this(stats, cutoff, null);
	}

	OgBadge(StatsService stats, long cutoff, java.nio.file.Path grantsFile) {
		this.stats = stats;
		this.cutoff = cutoff;
		this.grantsFile = grantsFile;
		if (grantsFile != null && java.nio.file.Files.exists(grantsFile)) {
			try {
				String[] saved = new com.google.gson.Gson().fromJson(java.nio.file.Files.readString(grantsFile), String[].class);
				if (saved != null) {
					granted.addAll(java.util.List.of(saved));
				}
			} catch (Exception e) {
				System.out.println("[og] couldn't read " + grantsFile + ": " + e.getMessage());
			}
		}
	}

	boolean eligible(String uuid) {
		if (uuid == null) {
			return false;
		}
		synchronized (granted) {
			if (granted.contains(uuid)) {
				return true;
			}
		}
		if (stats == null) {
			return false;
		}
		long first = stats.firstSeen(uuid);
		return first > 0 && first < cutoff;
	}

	/** Eligible by the first sign-in alone (not by a grant). */
	boolean earned(String uuid) {
		long first = uuid == null || stats == null ? 0 : stats.firstSeen(uuid);
		return first > 0 && first < cutoff;
	}

	boolean grantedByStaff(String uuid) {
		synchronized (granted) {
			return granted.contains(uuid);
		}
	}

	/** Gives or takes back a hand-given badge; false when nothing changed. */
	boolean setGranted(String uuid, boolean on) {
		synchronized (granted) {
			boolean changed = on ? granted.add(uuid) : granted.remove(uuid);
			if (changed && grantsFile != null) {
				try {
					java.nio.file.Path tmp = grantsFile.resolveSibling(grantsFile.getFileName() + ".tmp");
					java.nio.file.Files.writeString(tmp, new com.google.gson.Gson().toJson(granted));
					java.nio.file.Files.move(tmp, grantsFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
				} catch (java.io.IOException e) {
					System.out.println("[og] couldn't save the badge grants: " + e.getMessage());
				}
			}
			return changed;
		}
	}

	long cutoff() {
		return cutoff;
	}
}

package net.veloclient.velo.client.network;

import net.veloclient.velo.config.ConfigManager;

/**
 * The team badges (owner, admin, mod, helper): the server says who is what, staff may switch it off. Shared with the
 * launcher through {@code ~/.velo-client/config/staff-badge.json}.
 */
public final class StaffBadgeSetting {

	private record Data(String level, Boolean show) {
	}

	private StaffBadgeSetting() {
	}

	/** Read every frame by the badge: kept for 2 s (the launcher may change the file meanwhile). */
	private static volatile Data cached;
	private static volatile long cachedAt;

	private static Data data() {
		long now = System.currentTimeMillis();
		Data d = cached;
		if (d == null || now - cachedAt > 2000) {
			d = ConfigManager.load("staff-badge", Data.class, new Data(null, true));
			cached = d;
			cachedAt = now;
		}
		return d;
	}

	private static void save(Data d) {
		ConfigManager.save("staff-badge", d);
		cached = d;
		cachedAt = System.currentTimeMillis();
	}

	/** "owner", "admin", "mod", "helper", or null when not on the team. */
	public static String level() {
		return data().level();
	}

	public static boolean show() {
		return !Boolean.FALSE.equals(data().show());
	}

	public static void setShow(boolean show) {
		if (show() != show) {
			save(new Data(data().level(), show));
		}
	}

	static void setLevel(String level) {
		if (!java.util.Objects.equals(level(), level)) {
			save(new Data(level, show()));
		}
	}
}

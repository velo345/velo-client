package net.veloclient.velo.client.network;

import java.util.List;

import net.veloclient.velo.config.ConfigManager;

/**
 * Partner badges, earned by playing on the partner's server (the server decides): which one you show (opt-in) and which
 * you have. Shared with the launcher through {@code ~/.velo-client/config/partner-badge.json}.
 */
public final class PartnerBadgeSetting {

	private record Data(String use, List<String> eligible) {
	}

	private PartnerBadgeSetting() {
	}

	/** Read every frame by the badge: kept for 2 s (the launcher may change the file meanwhile). */
	private static volatile Data cached;
	private static volatile long cachedAt;

	private static Data data() {
		long now = System.currentTimeMillis();
		Data d = cached;
		if (d == null || now - cachedAt > 2000) {
			d = ConfigManager.load("partner-badge", Data.class, new Data("", List.of()));
			cached = d;
			cachedAt = now;
		}
		return d;
	}

	private static void save(Data d) {
		ConfigManager.save("partner-badge", d);
		cached = d;
		cachedAt = System.currentTimeMillis();
	}

	/** The partner badges this account has. */
	public static List<String> eligible() {
		List<String> have = data().eligible();
		return have == null ? List.of() : have;
	}

	/** The partner badge to show, or null. */
	public static String use() {
		String used = data().use();
		return used != null && eligible().contains(used) ? used : null;
	}

	public static void setUse(String partner) {
		String used = partner == null ? "" : partner;
		if (!used.equals(data().use())) {
			save(new Data(used, eligible()));
		}
	}

	static void setEligible(List<String> have) {
		if (!eligible().equals(have)) {
			save(new Data(data().use(), have));
		}
	}
}

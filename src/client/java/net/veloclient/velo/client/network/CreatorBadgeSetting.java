package net.veloclient.velo.client.network;

import net.veloclient.velo.config.ConfigManager;

/**
 * The pink creator badge (the server decides who is a Velo creator): whether you show it (opt-in) and whether the server
 * said you may. Shared with the launcher through {@code ~/.velo-client/config/creator-badge.json}.
 */
public final class CreatorBadgeSetting {

	private record Data(boolean use, boolean eligible) {
	}

	private CreatorBadgeSetting() {
	}

	/** Read every frame by the badge: kept for 2 s (the launcher may change the file meanwhile). */
	private static volatile Data cached;
	private static volatile long cachedAt;

	private static Data data() {
		long now = System.currentTimeMillis();
		Data d = cached;
		if (d == null || now - cachedAt > 2000) {
			d = ConfigManager.load("creator-badge", Data.class, new Data(false, false));
			cached = d;
			cachedAt = now;
		}
		return d;
	}

	private static void save(Data d) {
		ConfigManager.save("creator-badge", d);
		cached = d;
		cachedAt = System.currentTimeMillis();
	}

	/** Whether you chose the creator badge (only shown when {@link #eligible()}). */
	public static boolean use() {
		return data().use();
	}

	public static void setUse(boolean use) {
		Data d = data();
		if (d.use() != use) {
			save(new Data(use, d.eligible()));
		}
	}

	/** What the server said last time: this account may show the creator badge. */
	public static boolean eligible() {
		return data().eligible();
	}

	static void setEligible(boolean eligible) {
		Data d = data();
		if (d.eligible() != eligible) {
			save(new Data(d.use(), eligible));
		}
	}

	/** Your own badge right now: the creator one when eligible and chosen. */
	public static boolean showing() {
		Data d = data();
		return d.eligible() && d.use();
	}
}

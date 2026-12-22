package net.veloclient.velo.client.network;

import java.util.ArrayList;
import java.util.List;

import net.veloclient.velo.config.ConfigManager;

/**
 * The badges you wear, in order, at most {@link #MAX}: {@code config/badges.json} {"picked"}, shared with the launcher
 * (same rules as its {@code worn()}). Without a pick, or with nothing of it still allowed, it is the single badge the
 * older per-badge settings give.
 */
public final class WornBadges {

	public static final int MAX = 2;

	/** Every badge id there is, in the order they are offered. */
	public static final List<String> ALL = List.of("velo", "plus", "og", "creator", "owner", "admin", "mod", "helper",
			"tester", "luckysmp", "mythicempire");

	private record Data(List<String> picked) {
	}

	private WornBadges() {
	}

	/** Read every frame by the badge: kept for half a second (the launcher may change the files meanwhile). */
	private static volatile List<String> cached;
	private static volatile long cachedAt;

	public static boolean mayWear(String badge) {
		return switch (badge) {
			case "velo" -> true;
			case "plus" -> StoreClient.plus();
			case "og" -> OgBadgeSetting.eligible();
			case "creator" -> CreatorBadgeSetting.eligible();
			default -> badge.equals(StaffBadgeSetting.level()) || PartnerBadgeSetting.eligible().contains(badge);
		};
	}

	/** The badges worn right now, one or two. */
	public static List<String> worn() {
		long now = System.currentTimeMillis();
		List<String> list = cached;
		if (list == null || now - cachedAt > 500) {
			list = read();
			cached = list;
			cachedAt = now;
		}
		return list;
	}

	private static List<String> read() {
		Data data = ConfigManager.load("badges", Data.class, new Data(List.of()));
		List<String> worn = new ArrayList<>();
		if (data.picked() != null) {
			for (String id : data.picked()) {
				if (id != null && worn.size() < MAX && ALL.contains(id) && !worn.contains(id) && mayWear(id)) {
					worn.add(id);
				}
			}
		}
		if (worn.isEmpty()) {
			worn.add(single());
		}
		return List.copyOf(worn);
	}

	private static String single() {
		if (CreatorBadgeSetting.showing()) {
			return "creator";
		}
		if (OgBadgeSetting.showing()) {
			return "og";
		}
		String partner = PartnerBadgeSetting.use();
		if (partner != null) {
			return partner;
		}
		String staff = StaffBadgeSetting.level();
		if (staff != null && ALL.contains(staff) && StaffBadgeSetting.show()) {
			return staff;
		}
		return StoreClient.plus() && PlusBadgeSetting.show() ? "plus" : "velo";
	}

	/** 1 or 2 when {@code badge} is worn at that place, else 0. */
	public static int place(String badge) {
		return worn().indexOf(badge) + 1;
	}

	/** Takes a worn badge off, or puts one on - with two already worn it replaces the second. */
	public static void toggle(String badge) {
		List<String> picked = new ArrayList<>(worn());
		if (!picked.remove(badge)) {
			if (picked.size() >= MAX) {
				picked.remove(picked.size() - 1);
			}
			picked.add(badge);
		}
		ConfigManager.save("badges", new Data(picked));
		cached = null;
	}

	/** The name shown for a badge in the settings. */
	public static String title(String badge) {
		return switch (badge) {
			case "velo" -> "Velo";
			case "plus" -> "Velo+";
			case "og" -> "OG";
			case "creator" -> "Creator";
			case "owner" -> "Owner";
			case "admin" -> "Admin";
			case "mod" -> "Moderator";
			case "helper" -> "Helper";
			case "tester" -> "Tester";
			case "luckysmp" -> "LuckySMP";
			case "mythicempire" -> "MythicEmpire";
			default -> badge;
		};
	}
}

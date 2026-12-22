package net.veloclient.velo.client.network;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The client-local cache of "who else is currently online with Velo Client,
 * and what cape are they wearing" - refreshed periodically by {@link
 * VeloServerClient#poll()} from the server's {@code /v1/online}. Every
 * badge/cape render hook reads this instead of talking to the network
 * directly, so a slow/failed poll just means slightly stale data, never a
 * blocked frame.
 */
public final class VeloUserRegistry {

	/**
	 * {@code nameStyle}: a Velo+ member's name style in its wire form (see {@code NameStyle}), or null; {@code wear}: their
	 * bodywear, "id[:colour],..." (see {@code WearManager}), or null.
	 */
	public record Entry(String username, String capeId, String wingsId, String auraId, boolean plus, String nameStyle, String wear, boolean og, boolean creator, String staff,
			java.util.List<String> badges) {
		public Entry(String username, String capeId) {
			this(username, capeId, null, null, false, null, null, false, false, null, java.util.List.of());
		}
	}

	// Keyed by dashless-lowercase UUID (matches the server's own canonical
	// form - see VeloServerApp#normalizeUuid). Usernames are kept
	// case-preserved (as Mojang/the server returned them) in a parallel set,
	// since the tab-list/chat badge mixins only ever have the rendered name
	// text to match against, not a UUID (see VeloBadge#isKnownVeloName).
	private static final Map<String, Entry> BY_UUID = new ConcurrentHashMap<>();
	private static volatile Set<String> usernames = Set.of();
	// Lowercased username -> entry. Offline-mode/cracked servers hand every player a name-derived
	// UUID instead of their real one, so a UUID-only lookup never matched anyone there.
	private static volatile Map<String, Entry> byLowerName = Map.of();

	// Velo players who are on another client right now: their last in-game look from the server (/v1/cosmetics/of), so
	// their cloak, wings, aura and bodywear still show - like Lunar and Dawn do. No badge: that's only for who's online.
	private static final Map<String, Entry> OFFLINE = new ConcurrentHashMap<>();
	private static final Map<String, Long> ASKED_AT = new ConcurrentHashMap<>();
	private static final Set<String> WANTED = ConcurrentHashMap.newKeySet();
	private static final long ASK_AGAIN_MILLIS = 5 * 60_000L;

	private VeloUserRegistry() {
	}

	// Looks are asked several times per rendered player per frame (cape, wings, aura, wear, badge): each resolved entry is
	// kept for half a second. Every change of the registry bumps the generation, which drops them all.
	private static volatile int generation;
	private static final long KEEP_NANOS = 500_000_000L;

	private record Resolved(int generation, long until, Entry full, Entry byUuid, Entry byName) {
	}

	private static final Map<UUID, Resolved> RESOLVED = new ConcurrentHashMap<>();

	private static void changed() {
		generation++;
		RESOLVED.clear();
	}

	private static Resolved resolved(UUID uuid, String username) {
		Resolved r = RESOLVED.get(uuid);
		long now = System.nanoTime();
		if (r == null || r.generation != generation || now > r.until) {
			Entry npcLook = npc(uuid);
			Entry byUuid = npcLook;
			Entry full = npcLook;
			Entry byName = entryForName(username);
			if (npcLook == null) {
				Entry online = BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
				Entry off = online == null ? offline(uuid) : null;
				byUuid = online != null ? online : off;
				full = online != null ? online : byName != null ? byName : off;
			}
			if (RESOLVED.size() > 2048) {
				RESOLVED.clear();
			}
			r = new Resolved(generation, now + KEEP_NANOS, full, byUuid, byName);
			RESOLVED.put(uuid, r);
		}
		return r;
	}

	// npc -> online by uuid -> online by name -> offline (wings, aura, wear)
	private static Entry full(UUID uuid, String username) {
		return uuid == null ? entryForName(username) : resolved(uuid, username).full;
	}

	// NPCs a Velo Bridge server dressed up (its owner picked their cloak, wings, aura, bodywear): checked first.
	private static volatile Map<String, Entry> npcs = Map.of();

	/** Replaces the server's NPC looks, keyed by entity UUID ({@code null} / empty: none). */
	public static void putNpcs(Map<UUID, Entry> looks) {
		Map<String, Entry> m = new java.util.HashMap<>();
		if (looks != null) {
			looks.forEach((u, e) -> m.put(dashless(u), e));
		}
		npcs = Map.copyOf(m);
		changed();
	}

	private static Entry npc(UUID uuid) {
		Map<String, Entry> m = npcs;
		return uuid == null || m.isEmpty() ? null : m.get(dashless(uuid));
	}

	/** Someone else's last look while they aren't online with Velo; asks the server for it (batched) when not known yet. */
	private static Entry offline(UUID uuid) {
		if (uuid == null) {
			return null;
		}
		String key = dashless(uuid);
		Entry known = OFFLINE.get(key);
		if (known == null && !BY_UUID.containsKey(key)) {
			Long at = ASKED_AT.get(key);
			if (at == null || System.currentTimeMillis() - at > ASK_AGAIN_MILLIS) {
				WANTED.add(key);
			}
		}
		return known;
	}

	/** Up to {@code max} players whose look should be asked for now (network thread). */
	public static java.util.List<String> takeWanted(int max) {
		java.util.List<String> out = new java.util.ArrayList<>();
		for (var it = WANTED.iterator(); it.hasNext() && out.size() < max; ) {
			out.add(it.next());
			it.remove();
		}
		long now = System.currentTimeMillis();
		for (String key : out) {
			ASKED_AT.put(key, now);
		}
		return out;
	}

	/** The server's answer for {@code asked}: their looks (players without one are forgotten). */
	public static void putOffline(java.util.Collection<String> asked, Map<String, Entry> found) {
		for (String key : asked) {
			if (!found.containsKey(key)) {
				OFFLINE.remove(key);
			}
		}
		OFFLINE.putAll(found);
		changed();
		if (ASKED_AT.size() > 5000) {
			ASKED_AT.clear();
			OFFLINE.clear();
		}
	}

	/** Wholesale-replaces the online set from a fresh {@code /v1/online} response. */
	public static void replaceAll(Map<String, Entry> entries) {
		BY_UUID.clear();
		BY_UUID.putAll(entries);
		changed();
		usernames = entries.values().stream()
				.map(Entry::username)
				.collect(java.util.stream.Collectors.toUnmodifiableSet());
		Map<String, Entry> lower = new java.util.HashMap<>();
		for (Entry entry : entries.values()) {
			lower.put(entry.username().toLowerCase(java.util.Locale.ROOT), entry);
		}
		byLowerName = Map.copyOf(lower);
		styledNames = entries.values().stream().filter(e -> e.nameStyle() != null).map(Entry::username).toList();
	}

	public static void clear() {
		BY_UUID.clear();
		changed();
		usernames = Set.of();
		byLowerName = Map.of();
		styledNames = java.util.List.of();
	}

	/** Online players who have a name style (their names as the server has them). */
	private static volatile java.util.List<String> styledNames = java.util.List.of();

	public static java.util.List<String> styledNames() {
		return styledNames;
	}

	/** The name style (wire form) of the player called {@code name}, or null. */
	public static String nameStyleForName(String name) {
		Entry entry = entryForName(name);
		return entry == null ? null : entry.nameStyle();
	}

	public static boolean isOnline(UUID uuid) {
		return uuid != null && !BY_UUID.isEmpty() && BY_UUID.containsKey(dashless(uuid));
	}

	/** UUID match first, then the username (see {@link #byLowerName}). */
	public static boolean isOnline(UUID uuid, String username) {
		return isOnline(uuid) || entryForName(username) != null;
	}

	/** Whether {@code name} (any case) is an online Velo user - used by the tab list/chat badge. */
	public static boolean isOnlineName(String name) {
		return entryForName(name) != null;
	}

	private static Entry entryForName(String username) {
		Map<String, Entry> names = byLowerName;
		return username == null || names.isEmpty() ? null : names.get(username.toLowerCase(java.util.Locale.ROOT));
	}

	/** Usernames of every player currently online with Velo Client on the configured server - see {@link net.veloclient.velo.client.gui.VeloBadge#isKnownVeloName}. */
	public static Set<String> onlineUsernames() {
		return usernames;
	}

	/** The Store cape catalog id this player has equipped, if any and if they're online. */
	public static String capeIdFor(UUID uuid) {
		Entry npc = npc(uuid);
		if (npc != null) {
			return npc.capeId();
		}
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = offline(uuid);
		}
		return entry == null ? null : entry.capeId();
	}

	public static String capeIdFor(UUID uuid, String username) {
		if (net.veloclient.velo.client.cosmetics.CosmeticHide.hidden(uuid, "cape")) {
			return null;
		}
		if (uuid == null) {
			Entry entry = entryForName(username);
			return entry == null ? null : entry.capeId();
		}
		Resolved r = resolved(uuid, username);
		String byUuid = r.byUuid == null ? null : r.byUuid.capeId();
		if (byUuid != null) {
			return byUuid;
		}
		return r.byName == null ? null : r.byName.capeId();
	}

	/** The 3D wings this player has equipped (a bundled cosmetic id), if any and if they're online. */
	public static String wingsIdFor(UUID uuid, String username) {
		if (net.veloclient.velo.client.cosmetics.CosmeticHide.hidden(uuid, "cosmetics")) {
			return null;
		}
		Entry entry = full(uuid, username);
		return entry == null ? null : entry.wingsId();
	}

	/** Whether this player (UUID first, then name) is a Velo+ member - they get the badge with the plus. */
	public static boolean isPlus(UUID uuid, String username) {
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = entryForName(username);
		}
		return entry != null && entry.plus();
	}

	/** Whether this player (UUID first, then name) shows the OG badge. */
	public static boolean isOg(UUID uuid, String username) {
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = entryForName(username);
		}
		return entry != null && entry.og();
	}

	/** Whether the player called {@code name} shows the OG badge. */
	public static boolean isOgName(String name) {
		Entry entry = entryForName(name);
		return entry != null && entry.og();
	}

	/** Whether this player (UUID first, then name) shows the creator badge. */
	public static boolean isCreator(UUID uuid, String username) {
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = entryForName(username);
		}
		return entry != null && entry.creator();
	}

	/** Whether the player called {@code name} shows the creator badge. */
	public static boolean isCreatorName(String name) {
		Entry entry = entryForName(name);
		return entry != null && entry.creator();
	}

	/** The team badge this player shows ("owner", "admin", "mod", "helper"), or null. */
	public static String staffFor(UUID uuid, String username) {
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = entryForName(username);
		}
		return entry == null ? null : entry.staff();
	}

	/** The badges this player wears as the server sends them (UUID first, then name); empty from an older server or client. */
	public static java.util.List<String> badgesFor(UUID uuid, String username) {
		Entry entry = uuid == null || BY_UUID.isEmpty() ? null : BY_UUID.get(dashless(uuid));
		if (entry == null) {
			entry = entryForName(username);
		}
		return entry == null || entry.badges() == null ? java.util.List.of() : entry.badges();
	}

	/** Whether the player called {@code name} is a Velo+ member. */
	public static boolean isPlusName(String name) {
		Entry entry = entryForName(name);
		return entry != null && entry.plus();
	}

	/** The bodywear this player shows ("id[:colour],..."), if any and if they're online. */
	public static String wearFor(UUID uuid, String username) {
		if (net.veloclient.velo.client.cosmetics.CosmeticHide.hidden(uuid, "cosmetics")) {
			return null;
		}
		Entry entry = full(uuid, username);
		return entry == null ? null : entry.wear();
	}

	/** The aura this player has equipped ("id;settings"), if any and if they're online. */
	public static String auraIdFor(UUID uuid, String username) {
		if (net.veloclient.velo.client.cosmetics.CosmeticHide.hidden(uuid, "cosmetics")) {
			return null;
		}
		Entry entry = full(uuid, username);
		return entry == null ? null : entry.auraId();
	}

	// Called several times per rendered player per frame: the key of a UUID is built once (a fresh 32-char string, hashed
	// again by every map lookup, was ~2% of a spawn frame in the profile).
	private static final Map<UUID, String> KEYS = new ConcurrentHashMap<>();

	private static String dashless(UUID uuid) {
		String key = KEYS.get(uuid);
		if (key == null) {
			if (KEYS.size() > 4096) {
				KEYS.clear();
			}
			key = java.util.HexFormat.of().toHexDigits(uuid.getMostSignificantBits())
					+ java.util.HexFormat.of().toHexDigits(uuid.getLeastSignificantBits());
			KEYS.put(uuid, key);
		}
		return key;
	}
}

package net.veloclient.velo.client.emotes;

import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;
import net.veloclient.velo.client.network.StoreClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Emotes as Velo Store items ({@code emote_<id>}): what the server's catalog says about each (name, text, price,
 * whether it's for sale), whether you own it, and your emote wheel - eight slots, saved in
 * {@code config/cosmetics-emotes.json}. Emotes are bought, never free; the wheel only ever offers ones you own.
 */
public final class EmoteCatalog {

	public static final String ITEM_PREFIX = "emote_";
	public static final int SLOTS = 8;
	private static final int DEFAULT_ACCENT = 0xFF8B7CF6;

	public record EmoteType(String id, String name, String description, int price, boolean inStore, int accent) {
		public String itemId() {
			return ITEM_PREFIX + id;
		}
	}

	/** {@code known}: owned emotes that were already offered to the wheel (so a slot you cleared stays empty). */
	private record WheelState(String[] slots, String[] known) {
	}

	private static String[] slots;
	private static final java.util.Set<String> KNOWN = new java.util.LinkedHashSet<>();

	private EmoteCatalog() {
	}

	// ---- Catalog ----

	/** Every emote known: the server's (in its order), then any bundled one it didn't list. */
	public static List<EmoteType> catalog() {
		Map<String, EmoteType> out = new LinkedHashMap<>();
		for (CosmeticsCatalog.Item item : CosmeticsCatalog.items()) {
			add(out, item);
		}
		for (CosmeticsCatalog.Item item : CosmeticsCatalog.lookedUp()) {
			add(out, item);
		}
		EmoteLibrary.bundledNames().forEach((id, name) -> out.putIfAbsent(id, new EmoteType(id, name, "", 0, false, DEFAULT_ACCENT)));
		return new ArrayList<>(out.values());
	}

	private static void add(Map<String, EmoteType> out, CosmeticsCatalog.Item item) {
		if ("emote".equals(item.type()) && item.id().startsWith(ITEM_PREFIX)) {
			String id = item.id().substring(ITEM_PREFIX.length());
			out.putIfAbsent(id, new EmoteType(id, item.name(), item.description(), item.price(), item.inStore(),
					item.accent() != null ? item.accent() : DEFAULT_ACCENT));
		}
	}

	public static List<EmoteType> forSale() {
		return catalog().stream().filter(EmoteType::inStore).toList();
	}

	public static Optional<EmoteType> type(String id) {
		return catalog().stream().filter(t -> t.id().equals(id)).findFirst();
	}

	public static String name(String id) {
		return id == null ? "" : type(id).map(EmoteType::name).orElse(id);
	}

	public static int accent(String id) {
		return type(id).map(EmoteType::accent).orElse(DEFAULT_ACCENT);
	}

	public static boolean owns(String id) {
		return id != null && (StoreClient.owns(ITEM_PREFIX + id) || testUnlocked(id));
	}

	private static long unlockStamp = Long.MIN_VALUE;
	private static java.util.Set<String> unlocked = java.util.Set.of();

	/**
	 * Test builds only (the "-dev" jars of the Tester launcher and dev runs): emotes listed in {@code config/emotes-unlocked.txt}
	 * (one id per line) play for you without owning them, so a new emote can be tried before it is in the Store. The server
	 * still only relays emotes to other players for the owners of the item, and a release jar ignores the file.
	 */
	private static boolean testUnlocked(String id) {
		try {
			boolean dev = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("velo-client")
					.map(c -> c.getMetadata().getVersion().getFriendlyString().contains("-dev")).orElse(false);
			if (!dev) {
				return false;
			}
			java.nio.file.Path file = net.veloclient.velo.config.VeloPaths.config().resolve("emotes-unlocked.txt");
			long stamp = java.nio.file.Files.exists(file) ? java.nio.file.Files.getLastModifiedTime(file).toMillis() : -1L;
			if (stamp != unlockStamp) {
				unlockStamp = stamp;
				unlocked = stamp < 0 ? java.util.Set.of() : java.util.Set.copyOf(java.nio.file.Files.readAllLines(file).stream()
						.map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList());
			}
			return unlocked.contains(id);
		} catch (Exception | LinkageError e) {
			return false;
		}
	}

	/** The emotes you own, in catalog order. */
	public static List<String> owned() {
		return catalog().stream().map(EmoteType::id).filter(EmoteCatalog::owns).toList();
	}

	// ---- The wheel ----

	/** The wheel changed in the launcher's Locker: read it again. */
	public static synchronized void reloadFromDisk() {
		slots = null;
	}

	private static synchronized String[] slots() {
		if (slots == null) {
			WheelState state = net.veloclient.velo.config.ConfigManager.load("cosmetics-emotes", WheelState.class, new WheelState(null, null));
			slots = state != null && state.slots() != null ? Arrays.copyOf(state.slots(), SLOTS) : new String[SLOTS];
			if (state != null && state.known() != null) {
				KNOWN.addAll(Arrays.asList(state.known()));
			}
		}
		return slots;
	}

	private static synchronized void save() {
		net.veloclient.velo.config.ConfigManager.save("cosmetics-emotes", new WheelState(slots().clone(), KNOWN.toArray(new String[0])));
	}

	/** What a wheel slot holds (null = empty, or an emote you no longer own). New emotes you own fill empty slots. */
	public static synchronized String slot(int index) {
		autoFill();
		String id = slots()[index];
		return owns(id) ? id : null;
	}

	/** Puts an emote in a slot (null clears it); an emote already elsewhere on the wheel moves here. */
	public static synchronized void setSlot(int index, String id) {
		// the launcher may have changed this file since the last check: start from its version, not a stale copy
		net.veloclient.velo.client.cosmetics.LockerFileSync.pull("cosmetics-emotes.json");
		String[] s = slots();
		if (id != null) {
			for (int i = 0; i < s.length; i++) {
				if (id.equals(s[i])) {
					s[i] = s[index];
				}
			}
		}
		s[index] = id;
		save();
		if (id != null) {
			net.veloclient.velo.client.cosmetics.LockerVisibility.show("emotes");   // on the wheel means usable: Emotes on
		}
	}

	/** Which slot holds this emote, or -1. */
	public static synchronized int slotOf(String id) {
		String[] s = slots();
		for (int i = 0; i < s.length; i++) {
			if (id != null && id.equals(s[i])) {
				return i;
			}
		}
		return -1;
	}

	/** An owned emote that isn't on the wheel yet goes into the first empty slot (just bought it: it's ready to use). */
	private static void autoFill() {
		if (!StoreClient.walletLoaded()) {
			return;
		}
		if (KNOWN.containsAll(owned())) {
			return;
		}
		// about to save: start from the launcher's wheel if it changed it since the last check
		net.veloclient.velo.client.cosmetics.LockerFileSync.pull("cosmetics-emotes.json");
		String[] s = slots();
		boolean changed = false;
		for (String id : owned()) {
			if (!KNOWN.add(id)) {
				continue;
			}
			changed = true;
			if (slotOf(id) >= 0) {
				continue;
			}
			for (int i = 0; i < s.length; i++) {
				if (s[i] == null || !owns(s[i])) {
					s[i] = id;
					break;
				}
			}
		}
		if (changed) {
			save();
		}
	}
}

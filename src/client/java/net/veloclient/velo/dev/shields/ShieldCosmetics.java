package net.veloclient.velo.dev.shields;

import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;
import net.veloclient.velo.client.network.StoreClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shield cosmetics: a skin (texture, optional own cuboid model and glow animation) for the vanilla shield a player
 * holds or blocks with - Velo Store items {@code shield_<id>} from the server's catalog (nothing is bundled). Which one
 * is equipped is saved per account in {@code cosmetics-shield.json} (shared with the launcher's Locker), goes out with
 * the Velo Network heartbeat and comes back with the online list, so other Velo players see it too.
 *
 * <p>A shield with a banner on it keeps its vanilla look: the banner is the player's own design and the skins have
 * their own outlines, so a pattern can't be layered on cleanly.
 */
public final class ShieldCosmetics {

	public static final String ITEM_PREFIX = "shield_";
	/** Marks our handle inside the repair-cost component of the shield's render data (the shield renderer never reads it). */
	public static final int HANDLE_MAGIC = 0x5E1D0000;

	private record EquipState(String shieldId) {
	}

	private static boolean loaded;
	private static String equippedId;
	private static volatile Map<String, String> remote = Map.of();
	/** Ids seen so far; a handle is the index + 1. */
	private static final List<String> HANDLES = new ArrayList<>();
	private static final Map<String, Integer> HANDLE_OF = new HashMap<>();
	/** The entity whose item model is being updated right now (a hand-held item), or null. Render thread. */
	public static Object holder;

	private ShieldCosmetics() {
	}

	public static void register() {
		net.veloclient.velo.client.cosmetics.Loadouts.registerExtra("shield", () -> {
			String id = equippedId();
			return id == null ? "" : id;
		}, id -> equip(id == null || id.isEmpty() ? null : id));
		net.veloclient.velo.client.network.VeloServerClient.HEARTBEAT_EXTRAS.add(body -> {
			String id = equippedId();
			if (id != null && owns(id)) {
				body.addProperty("shield", id);
			}
		});
		net.veloclient.velo.client.network.VeloServerClient.ONLINE_LISTENERS.add(users -> {
			Map<String, String> next = new HashMap<>();
			for (var element : users) {
				var user = element.getAsJsonObject();
				if (user.has("shield") && !user.get("shield").isJsonNull() && user.has("uuid")) {
					String id = user.get("shield").getAsString();
					if (id.matches("[a-z0-9_-]{1,40}")) {
						next.put(user.get("uuid").getAsString().replace("-", "").toLowerCase(java.util.Locale.ROOT), id);
					}
				}
			}
			remote = next;
		});
		ShieldScreens.register();
		ShieldTryOn.register();
	}

	// ---- Catalog ----

	/** Every shield the catalog knows (for sale, owned, or looked up because someone holds it). */
	public static List<CosmeticsCatalog.Item> all() {
		List<CosmeticsCatalog.Item> out = new ArrayList<>();
		for (CosmeticsCatalog.Item item : CosmeticsCatalog.items()) {
			if ("shield".equals(item.type()) && item.id().startsWith(ITEM_PREFIX)) {
				out.add(item);
			}
		}
		return out;
	}

	/** What the Store and the Locker show you: for sale, owned, or (for the owner) still in testing. */
	public static List<CosmeticsCatalog.Item> shown() {
		List<CosmeticsCatalog.Item> out = new ArrayList<>();
		for (CosmeticsCatalog.Item item : all()) {
			if (item.inStore() || StoreClient.owns(item.id()) || StoreClient.isOwner()) {
				out.add(item);
			}
		}
		return out;
	}

	public static Optional<CosmeticsCatalog.Item> item(String id) {
		return id == null ? Optional.empty() : CosmeticsCatalog.item(ITEM_PREFIX + id);
	}

	public static String idOf(CosmeticsCatalog.Item item) {
		return item.id().substring(ITEM_PREFIX.length());
	}

	public static String name(String id) {
		return id == null || id.isEmpty() ? "None" : item(id).map(CosmeticsCatalog.Item::name).orElse(id);
	}

	public static int price(CosmeticsCatalog.Item item) {
		return StoreClient.price(item.id(), item.price());
	}

	public static int accent(CosmeticsCatalog.Item item) {
		return item.accent() == null ? 0xFF7FA8FF : 0xFF000000 | item.accent();
	}

	// ---- Owning and equipping ----

	/** Changed in the launcher's Locker: read it again (never saves - the launcher wrote it). */
	public static synchronized void reloadFromDisk() {
		loaded = false;
		load();
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
	}

	private static synchronized void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		EquipState state = net.veloclient.velo.config.ConfigManager.load("cosmetics-shield", EquipState.class, new EquipState(null));
		String id = state == null ? null : state.shieldId();
		equippedId = id != null && id.matches("[a-z0-9_-]{1,40}") ? id : null;
	}

	public static boolean owns(String id) {
		if (id == null) {
			return false;
		}
		load();
		return StoreClient.owns(ITEM_PREFIX + id) || !StoreClient.walletLoaded() && id.equals(equippedId);
	}

	public static synchronized String equippedId() {
		load();
		return equippedId;
	}

	/** Equips a shield you own (null takes it off); false if you don't own it. */
	public static synchronized boolean equip(String id) {
		net.veloclient.velo.client.cosmetics.LockerFileSync.pull("cosmetics-shield.json");
		load();
		if (id != null && !owns(id)) {
			return false;
		}
		equippedId = id;
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
		net.veloclient.velo.config.ConfigManager.save("cosmetics-shield", new EquipState(equippedId));
		net.veloclient.velo.client.cosmetics.Loadouts.changed();
		return true;
	}

	// ---- Who holds what ----

	/** The shield skin a player shows: your equipped one, or what the online list says for someone else. */
	public static String forPlayer(java.util.UUID uuid, boolean local) {
		if (local) {
			if (ShieldTryOn.id() != null) {
				return ShieldTryOn.id();
			}
			String id = equippedId();
			return id != null && owns(id) ? id : null;
		}
		if (uuid == null || remote.isEmpty() || net.veloclient.velo.client.cosmetics.CosmeticHide.hidden(uuid, "cosmetics")) {
			return null;
		}
		return remote.get(java.util.HexFormat.of().toHexDigits(uuid.getMostSignificantBits())
				+ java.util.HexFormat.of().toHexDigits(uuid.getLeastSignificantBits()));
	}

	/** A hand-held item's model is being set up, so a shield there may take a skin. Render thread. */
	public static boolean drawingHeld() {
		return holder != null || ShieldTryOn.menuFigure;
	}

	/** The handle (> 0) of the skin the current {@link #holder} shows, or 0. Render thread. */
	public static int holderHandle() {
		Object entity = holder;
		String id;
		if (ShieldTryOn.menuFigure) {
			id = ShieldTryOn.id();
		} else if (entity instanceof net.minecraft.entity.player.PlayerEntity player) {
			id = forPlayer(player.getUuid(), player == net.minecraft.client.MinecraftClient.getInstance().player);
		} else {
			return 0;
		}
		if (id == null) {
			return 0;
		}
		Integer known = HANDLE_OF.get(id);
		if (known == null) {
			HANDLES.add(id);
			known = HANDLES.size();
			HANDLE_OF.put(id, known);
		}
		return known;
	}

	/** The skin behind a handle, or null. Render thread. */
	public static String idOfHandle(int handle) {
		return handle > 0 && handle <= HANDLES.size() ? HANDLES.get(handle - 1) : null;
	}
}

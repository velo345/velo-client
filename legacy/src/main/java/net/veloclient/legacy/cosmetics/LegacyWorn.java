package net.veloclient.legacy.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloPaths;
import net.veloclient.legacy.net.VeloUsers;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.wear.WearTint;
import net.veloclient.velo.client.cosmetics.wings.WingsManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What one player wears: yours from the Locker's config files (shared with the launcher), others' from Velo Network. */
public final class LegacyWorn {

	public record Item(String id, int color, int offset, int depth) {
	}

	public record Aura(String id, AuraEffects.Settings settings) {
	}

	public final List<Item> wear;
	public final WingsManager.Worn wings;
	public final Aura aura;

	private LegacyWorn(List<Item> wear, WingsManager.Worn wings, Aura aura) {
		this.wear = wear;
		this.wings = wings;
		this.aura = aura;
	}

	private static LegacyWorn own;
	private static long ownReadAt;
	private static final Map<String, LegacyWorn> REMOTE = new java.util.HashMap<>();

	/** The Locker changed what you wear: read the files again on the next frame. */
	public static void refresh() {
		own = null;
	}

	private static LegacyWorn tryOn;

	/**
	 * The Store's try-on: your own player wears this item (full id, {@code wings_...}) on top of what's equipped (and of
	 * earlier tried items), until called with null.
	 */
	public static void tryOn(String itemId, String slot) {
		if (itemId == null) {
			tryOn = null;
			return;
		}
		LegacyWorn base = tryOn != null ? tryOn : local();
		List<Item> wear = base.wear;
		WingsManager.Worn wings = base.wings;
		Aura aura = base.aura;
		if (itemId.startsWith("cape_")) {
			// a tried cloak isn't hidden behind your wings
			wings = null;
		} else if (itemId.startsWith("wear_")) {
			String id = itemId.substring(5);
			wear = new ArrayList<>();
			for (Item item : base.wear) {
				LegacyCatalog.Item other = LegacyCatalog.item("wear_" + item.id());
				if (slot == null || other == null || !slot.equals(other.slot())) {
					wear.add(item);
				}
			}
			wear.add(new Item(id, 0, 0, 0));
		} else if (itemId.startsWith("wings_")) {
			wings = new WingsManager.Worn(itemId.substring(6), WingsManager.Settings.DEFAULT);
		} else if (itemId.startsWith("aura_")) {
			aura = new Aura(itemId.substring(5), AuraEffects.Settings.DEFAULT);
		}
		tryOn = new LegacyWorn(wear, wings, aura);
	}

	public static LegacyWorn of(ClientPlayerEntity player) {
		Minecraft mc = Minecraft.getInstance();
		if (player == mc.player) {
			if (tryOn != null) {
				return tryOn;
			}
			long now = System.currentTimeMillis();
			if (own == null || now - ownReadAt > 2000) {
				own = local();
				ownReadAt = now;
			}
			return own;
		}
		VeloUsers.Entry entry = VeloUsers.get(player.getUuid(), player.getGameProfile().getName());
		if (entry == null) {
			return null;
		}
		String key = entry.wings() + "|" + entry.aura() + "|" + entry.wear();
		if (REMOTE.size() > 512) {
			REMOTE.clear();
		}
		return REMOTE.computeIfAbsent(key, k -> new LegacyWorn(parseWear(entry.wear()), parseWings(entry.wings()), parseAura(entry.aura())));
	}

	private static LegacyWorn local() {
		String uuid = Minecraft.getInstance().getSession().getUuid();
		uuid = uuid == null ? null : uuid.replace("-", "").toLowerCase(java.util.Locale.ROOT);
		List<Item> wear = new ArrayList<>();
		JsonObject w = Json.read(VeloPaths.accountConfig(uuid, "cosmetics-wear.json"));
		if (w != null && w.has("slots") && w.get("slots").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : w.getAsJsonObject("slots").entrySet()) {
				if (!e.getValue().isJsonNull()) {
					String id = e.getValue().getAsString();
					wear.add(new Item(id, (int) number(w, "colors", id, 0), (int) number(w, "offsets", id, 0), (int) number(w, "depths", id, 0)));
				}
			}
		}
		WingsManager.Worn wings = null;
		JsonObject wg = Json.read(VeloPaths.accountConfig(uuid, "cosmetics-wings.json"));
		String wingsId = wg == null ? null : Json.string(wg, "wingsId");
		if (wingsId != null) {
			wings = new WingsManager.Worn(wingsId, new WingsManager.Settings(setting(wg, wingsId, "scale", 1f), setting(wg, wingsId, "offsetY", 0f),
					setting(wg, wingsId, "offsetZ", 0f), setting(wg, wingsId, "spread", 6f), setting(wg, wingsId, "flapSpeed", 1f),
					setting(wg, wingsId, "flapStrength", 1f), (int) setting(wg, wingsId, "color", 0f)));
		}
		Aura aura = null;
		JsonObject au = Json.read(VeloPaths.accountConfig(uuid, "cosmetics-aura.json"));
		String auraId = au == null ? null : Json.string(au, "auraId");
		if (auraId != null) {
			JsonObject per = au.has("perAura") && au.get("perAura").isJsonObject() ? au.getAsJsonObject("perAura") : null;
			JsonObject s = per != null && per.has(auraId) ? per.getAsJsonObject(auraId) : null;
			aura = new Aura(auraId, s == null ? AuraEffects.Settings.DEFAULT
					: new AuraEffects.Settings(value(s, "size", 1f), value(s, "speed", 1f), value(s, "density", 1f), (int) value(s, "color", 0f)));
		}
		return new LegacyWorn(wear, wings, aura);
	}

	private static float setting(JsonObject root, String id, String key, float fallback) {
		JsonObject per = root.has("perWing") && root.get("perWing").isJsonObject() ? root.getAsJsonObject("perWing") : null;
		JsonObject s = per != null && per.has(id) && per.get(id).isJsonObject() ? per.getAsJsonObject(id) : null;
		return s == null ? fallback : value(s, key, fallback);
	}

	private static float value(JsonObject o, String key, float fallback) {
		return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsFloat() : fallback;
	}

	private static float number(JsonObject root, String map, String id, float fallback) {
		return root.has(map) && root.get(map).isJsonObject() ? value(root.getAsJsonObject(map), id, fallback) : fallback;
	}

	// ---- the network values (same formats as the modern client) ----

	private static List<Item> parseWear(String value) {
		List<Item> out = new ArrayList<>();
		if (value == null || value.trim().isEmpty()) {
			return out;
		}
		for (String part : value.split(",")) {
			String[] bits = part.split(":", 4);
			if (bits[0].matches("[a-z0-9_-]{1,40}")) {
				out.add(new Item(bits[0], bits.length > 1 ? WearTint.decode(bits[1]) : 0, bits.length > 2 ? quarter(bits[2]) : 0,
						bits.length > 3 ? quarter(bits[3]) : 0));
			}
		}
		return out;
	}

	private static int quarter(String text) {
		try {
			return Math.max(-8, Math.min(8, Integer.parseInt(text)));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static WingsManager.Worn parseWings(String value) {
		if (value == null || value.trim().isEmpty()) {
			return null;
		}
		String[] parts = value.split(";");
		return new WingsManager.Worn(parts[0], parts.length >= 7 ? WingsManager.Settings.decode(parts, 1) : WingsManager.Settings.DEFAULT);
	}

	private static Aura parseAura(String value) {
		if (value == null || value.trim().isEmpty()) {
			return null;
		}
		String[] parts = value.split(";");
		return new Aura(parts[0], parts.length >= 5 ? AuraEffects.Settings.decode(parts, 1) : AuraEffects.Settings.DEFAULT);
	}
}

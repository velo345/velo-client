package net.veloclient.legacy.menu;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resource.Identifier;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.VeloPaths;
import net.veloclient.legacy.cape.CapeTextures;
import net.veloclient.legacy.cape.LocalCape;
import net.veloclient.legacy.cosmetics.LegacyCatalog;
import net.veloclient.legacy.cosmetics.LegacyKillFx;
import net.veloclient.legacy.cosmetics.LegacyWorn;
import net.veloclient.legacy.net.VeloNetwork;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the 1.8.9 Locker shows and saves: the same per-account files as the launcher and the modern game, so a change here
 * shows up there too. Store items are only listed when this account owns them (or already wears them); your own uploaded
 * cloak pictures always are.
 */
final class LockerData {

	/** The Locker's tabs: title, icon, the file it saves to and the prefix its Store item ids carry. */
	enum Kind {
		CLOAKS("Cloaks", "capes", null, null),
		WINGS("Wings", "wings", "cosmetics-wings.json", "wings_"),
		AURAS("Auras", "d_sparkles", "cosmetics-aura.json", "aura_"),
		WEAR("Hats & Gear", "hat", "cosmetics-wear.json", "wear_"),
		KILL_FX("Kill FX", "skull", "cosmetics-killfx.json", "killfx_");

		final String title;
		final String icon;
		private final String file;
		private final String prefix;

		Kind(String title, String icon, String file, String prefix) {
			this.title = title;
			this.icon = icon;
			this.file = file;
			this.prefix = prefix;
		}
	}

	/** One card; {@code id} null is the "None" card, {@code art} is only set for cloaks. */
	record Entry(String id, String name, boolean worn, Identifier art) {
	}

	private static volatile Set<String> owned;
	private static volatile boolean loading;
	private static List<Entry> cached = List.of();
	private static Kind cachedKind;
	private static long cachedAt;

	private LockerData() {
	}

	static boolean loading() {
		return loading;
	}

	/** What this account owns in the Store (asked once per game, needs Velo Network). */
	static void loadOwned() {
		if (owned != null || loading || VeloNetwork.sessionToken() == null || VeloNetwork.base() == null) {
			return;
		}
		loading = true;
		Thread t = new Thread(() -> {
			try {
				HttpResponse<String> r = VeloNetwork.HTTP.send(HttpRequest.newBuilder(URI.create(VeloNetwork.base() + "/v1/store/wallet"))
						.header("Authorization", "Bearer " + VeloNetwork.sessionToken()).timeout(Duration.ofSeconds(15)).GET().build(),
						HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (r.statusCode() == 200) {
					JsonObject o = Json.parse(r.body());
					Set<String> items = new HashSet<>();
					if (o != null && o.has("owned") && o.get("owned").isJsonArray()) {
						for (JsonElement e : o.getAsJsonArray("owned")) {
							items.add(e.getAsString());
						}
					}
					owned = items;
					cachedAt = 0;
				}
			} catch (Exception ignored) {
				// offline: only your own pictures and what you wear are listed
			} finally {
				loading = false;
			}
		}, "velo-locker-wallet");
		t.setDaemon(true);
		t.start();
	}

	/** The ids (without prefix) this account wears on one of the non-cloak tabs. */
	static Set<String> wornNow(Kind kind, String uuid) {
		return worn(kind, Json.read(VeloPaths.accountConfig(uuid, kind.file)));
	}

	/** The Store screen read the wallet: the Locker shows the same. */
	static void setOwned(Set<String> items) {
		owned = items;
		cachedAt = 0;
	}

	/** The cards of one tab, "None" first; re-read once a second. */
	static List<Entry> list(Kind kind, String uuid) {
		long now = System.currentTimeMillis();
		if (kind != cachedKind || now - cachedAt > 1000) {
			cached = kind == Kind.CLOAKS ? cloaks(uuid) : items(kind, uuid);
			cachedKind = kind;
			cachedAt = now;
		}
		return cached;
	}

	private static List<Entry> cloaks(String uuid) {
		String equipped = LocalCape.equippedId(uuid);
		Set<String> mine = owned;
		List<LocalCape.Bundle> bundles = new ArrayList<>();
		for (LocalCape.Bundle b : LocalCape.all()) {
			boolean store = b.sourceItemId() != null && !b.sourceItemId().isEmpty();
			if (!store || b.id().equals(equipped) || mine != null && mine.contains(b.sourceItemId())) {
				bundles.add(b);
			}
		}
		bundles.sort(Comparator.comparing(LocalCape::name, String.CASE_INSENSITIVE_ORDER));
		List<Entry> out = new ArrayList<>();
		out.add(new Entry(null, "None", equipped == null, null));
		for (LocalCape.Bundle b : bundles) {
			Identifier art = CapeTextures.get("local:" + b.id() + "@" + b.file().toFile().lastModified(), () -> LocalCape.art(b));
			out.add(new Entry(b.id(), LocalCape.name(b), b.id().equals(equipped), art));
		}
		return out;
	}

	private static List<Entry> items(Kind kind, String uuid) {
		Set<String> worn = worn(kind, Json.read(VeloPaths.accountConfig(uuid, kind.file)));
		Set<String> ids = new HashSet<>(worn);
		Set<String> mine = owned;
		if (mine != null) {
			for (String full : mine) {
				if (full.startsWith(kind.prefix)) {
					ids.add(full.substring(kind.prefix.length()));
				}
			}
		}
		List<Entry> out = new ArrayList<>();
		for (String id : ids) {
			out.add(new Entry(id, pretty(id), worn.contains(id), null));
		}
		out.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
		out.add(0, new Entry(null, "None", worn.isEmpty(), null));
		return out;
	}

	private static Set<String> worn(Kind kind, JsonObject o) {
		Set<String> out = new HashSet<>();
		if (kind == Kind.WEAR) {
			if (o != null && o.has("slots") && o.get("slots").isJsonObject()) {
				o.getAsJsonObject("slots").entrySet().forEach(e -> {
					if (!e.getValue().isJsonNull()) {
						out.add(e.getValue().getAsString());
					}
				});
			}
		} else {
			String id = Json.string(o, key(kind));
			if (id != null) {
				out.add(id);
			}
		}
		return out;
	}

	private static String key(Kind kind) {
		return kind == Kind.WINGS ? "wingsId" : kind == Kind.AURAS ? "auraId" : "effectId";
	}

	private static String pretty(String id) {
		StringBuilder out = new StringBuilder();
		for (String word : id.split("[_-]")) {
			if (!word.isEmpty()) {
				out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
			}
		}
		return out.toString();
	}

	/** Puts a card on (or takes it off); everything else in the file (colours, sizes) stays. */
	static void pick(Kind kind, String uuid, Entry entry) {
		cachedAt = 0;
		if (kind == Kind.CLOAKS) {
			LocalCape.equip(uuid, entry.id());
			return;
		}
		JsonObject o = Json.read(VeloPaths.accountConfig(uuid, kind.file));
		if (o == null) {
			o = new JsonObject();
		}
		if (kind == Kind.WEAR) {
			JsonObject slots = o.has("slots") && o.get("slots").isJsonObject() ? o.getAsJsonObject("slots") : new JsonObject();
			if (entry.id() == null) {
				slots = new JsonObject();
			} else {
				// one item per body slot; clicking a worn one takes it off
				LegacyCatalog.Item item = LegacyCatalog.item(kind.prefix + entry.id());
				if (entry.worn()) {
					slots.entrySet().removeIf(e -> !e.getValue().isJsonNull() && e.getValue().getAsString().equals(entry.id()));
				} else if (item != null && item.slot() != null) {
					slots.addProperty(item.slot(), entry.id());
				}
			}
			o.add("slots", slots);
		} else if (entry.id() == null) {
			o.remove(key(kind));
		} else {
			o.addProperty(key(kind), entry.id());
		}
		try {
			Path file = VeloPaths.config().resolve("accounts").resolve(uuid).resolve(kind.file);
			Files.createDirectories(file.getParent());
			Files.write(file, new GsonBuilder().setPrettyPrinting().create().toJson(o).getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			VeloLegacy.LOGGER.warn("Velo: couldn't save the Locker choice", e);
		}
		LegacyWorn.refresh();
		LegacyKillFx.refresh();
	}
}

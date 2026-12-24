package net.veloclient.legacy.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.cape.LocalCape;
import net.veloclient.legacy.cape.RemoteCapes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/**
 * The Velo Store on 1.8.9, the same endpoints as the modern client. The game never sees payment details: coins and
 * Velo+ are bought on Tebex's page in the browser, items are bought with coins by the server.
 */
public final class Store {

	/** A catalog entry; {@code id} is the full id ({@code wings_phoenix}), {@code price} what it costs today. */
	public record Item(String id, String type, String name, String description, int price, int fullPrice, String slot, boolean inStore,
			String collection, Map<String, String> files) {
	}

	public record Bundle(String id, String name, String description, List<String> items, int price) {
	}

	public record Pack(String id, int coins, int bonus, double price) {
	}

	public record Quest(String id, String title, long progress, long target, int coins, boolean claimed, boolean claimable) {
	}

	public record Rewards(boolean loginClaimed, boolean loginClaimable, int loginCoins, List<Quest> quests) {
	}

	/** What one read of the catalogs gave; replaced as a whole. */
	public record Catalog(Map<String, Item> items, List<Bundle> bundles, List<Pack> packs, String currency, boolean checkout, String featured) {
	}

	public record Wallet(int balance, boolean plus, long plusUntil, boolean welcomeGift, Set<String> owned) {
	}

	public record PlusInfo(double price, double yearlyPrice, int monthlyCoins, boolean trialAvailable, int trialDays) {
	}

	private static volatile Catalog catalog;
	private static volatile Wallet wallet;
	private static volatile Rewards rewards;
	private static volatile PlusInfo plusInfo;
	private static volatile String error;
	private static volatile boolean loading;
	private static long loadedAt;
	/** Dev screenshots: fixed sample data, nothing is sent. */
	private static boolean sample;

	private static final ExecutorService RESTORE = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "velo-store-restore");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private Store() {
	}

	public static Catalog catalog() {
		return catalog;
	}

	public static Wallet wallet() {
		return wallet;
	}

	public static Rewards rewards() {
		return rewards;
	}

	public static PlusInfo plusInfo() {
		return plusInfo;
	}

	public static String error() {
		return error;
	}

	public static boolean loading() {
		return loading;
	}

	public static boolean owns(String itemId) {
		Wallet w = wallet;
		return w != null && w.owned.contains(itemId);
	}

	/** What a bundle costs you: less when you own part of it (the same rule as the modern client and the server). */
	public static int yourPrice(Bundle bundle) {
		Catalog c = catalog;
		int full = 0;
		int missing = 0;
		for (String id : bundle.items) {
			Item item = c == null ? null : c.items.get(id);
			int p = item == null ? 0 : item.fullPrice;
			full += p;
			if (!owns(id)) {
				missing += p;
			}
		}
		if (bundle.price < 0 || full <= 0 || missing == 0 || missing == full) {
			return bundle.price;
		}
		return Math.max(10, (int) Math.round((double) bundle.price * missing / full / 10.0) * 10);
	}

	/** Reads catalog and (when signed in) wallet, rewards and Velo+; client thread, at most every 15 s unless forced. */
	public static void load(boolean force) {
		if (sample || loading || !force && System.currentTimeMillis() - loadedAt < 15_000) {
			return;
		}
		loading = true;
		loadedAt = System.currentTimeMillis();
		Async.run(() -> {
			catalog = readCatalog(VeloNetwork.publicGet("/v1/store/catalog"), VeloNetwork.publicGet("/v1/cosmetics/catalog"));
			if (VeloNetwork.sessionToken() != null) {
				wallet = readWallet(VeloNetwork.api("/v1/store/wallet", null, 15));
				try {
					JsonObject status = VeloNetwork.api("/v1/plus/status", null, 15);
					plusInfo = new PlusInfo(status.get("price").getAsDouble(), number(status, "yearlyPrice"), (int) number(status, "monthlyCoins"),
							Json.bool(status, "trialAvailable"), status.has("trialDays") ? status.get("trialDays").getAsInt() : 7);
					rewards = readRewards(VeloNetwork.api("/v1/rewards", null, 15));
				} catch (Exception e) {
					VeloLegacy.LOGGER.debug("Velo Store: rewards / Velo+ unavailable", e);
				}
			}
			return null;
		}, ok -> {
			error = null;
			loading = false;
			restoreCloaks();
		}, message -> {
			error = message;
			loading = false;
			loadedAt = 0;
		});
	}

	private static Catalog readCatalog(JsonObject store, JsonObject cosmetics) {
		Map<String, int[]> prices = new HashMap<>();
		for (JsonElement e : store.getAsJsonArray("items")) {
			JsonObject o = e.getAsJsonObject();
			int price = (int) number(o, "price");
			prices.put(Json.string(o, "id"), new int[] {price, o.has("fullPrice") && !o.get("fullPrice").isJsonNull() ? o.get("fullPrice").getAsInt() : price});
		}
		Map<String, Item> items = new LinkedHashMap<>();
		for (JsonElement e : cosmetics.getAsJsonArray("items")) {
			JsonObject o = e.getAsJsonObject();
			Map<String, String> files = new HashMap<>();
			if (o.has("files") && o.get("files").isJsonObject()) {
				o.getAsJsonObject("files").entrySet().forEach(f -> files.put(f.getKey(), f.getValue().getAsString()));
			}
			String id = Json.string(o, "id");
			int[] price = prices.get(id);
			int own = (int) number(o, "price");
			items.put(id, new Item(id, String.valueOf(Json.string(o, "type")), String.valueOf(Json.string(o, "name")),
					Json.string(o, "description"), price == null ? own : price[0], price == null ? own : price[1], Json.string(o, "slot"),
					Json.bool(o, "inStore") && price != null, Json.string(o, "collection"), files));
		}
		List<Bundle> bundles = new ArrayList<>();
		if (store.has("bundles")) {
			for (JsonElement e : store.getAsJsonArray("bundles")) {
				JsonObject o = e.getAsJsonObject();
				List<String> ids = new ArrayList<>();
				o.getAsJsonArray("items").forEach(i -> ids.add(i.getAsString()));
				bundles.add(new Bundle(Json.string(o, "id"), String.valueOf(Json.string(o, "name")), Json.string(o, "description"), ids,
						(int) number(o, "price")));
			}
		}
		List<Pack> packs = new ArrayList<>();
		for (JsonElement e : store.getAsJsonArray("coinPacks")) {
			JsonObject o = e.getAsJsonObject();
			packs.add(new Pack(Json.string(o, "id"), (int) number(o, "coins"), (int) number(o, "bonus"), number(o, "price")));
		}
		return new Catalog(items, bundles, packs, String.valueOf(Json.string(store, "currency")), Json.bool(store, "checkoutEnabled"),
				Json.string(cosmetics, "featured"));
	}

	private static Wallet readWallet(JsonObject o) {
		Set<String> owned = new HashSet<>();
		o.getAsJsonArray("owned").forEach(e -> owned.add(e.getAsString()));
		return new Wallet((int) number(o, "balance"), Json.bool(o, "plus"), (long) number(o, "plusUntil"), Json.bool(o, "welcomeGift"), owned);
	}

	private static Rewards readRewards(JsonObject o) {
		List<Quest> quests = new ArrayList<>();
		for (JsonElement e : o.getAsJsonArray("quests")) {
			JsonObject q = e.getAsJsonObject();
			quests.add(new Quest(Json.string(q, "id"), Json.string(q, "title"), (long) number(q, "progress"), (long) number(q, "target"),
					(int) number(q, "coins"), Json.bool(q, "claimed"), Json.bool(q, "claimable")));
		}
		return new Rewards(Json.bool(o, "loginClaimed"), Json.bool(o, "loginClaimable"), (int) number(o, "loginCoins"), quests);
	}

	private static double number(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsDouble() : 0;
	}

	/** Owned Store cloaks that aren't in the library yet (bought in the launcher, another PC, just now). */
	private static void restoreCloaks() {
		Wallet w = wallet;
		Catalog c = catalog;
		if (sample || w == null || c == null) {
			return;
		}
		for (String id : w.owned) {
			Item item = c.items.get(id);
			if (item == null || !"cape".equals(item.type) || LocalCape.bySourceItem(id) != null) {
				continue;
			}
			RESTORE.execute(() -> {
				try {
					LocalCape.importStore(id, item.name, RemoteCapes.bytes(id));
				} catch (Exception e) {
					VeloLegacy.LOGGER.warn("Velo: couldn't add the cloak {} to your library", id, e);
				}
			});
		}
	}

	// ---- actions ({@code done} runs on the client thread with the line to show) ----

	private static void walletAction(String path, JsonObject body, String okText, BiConsumer<Boolean, String> done) {
		if (sample) {
			done.accept(true, okText);
			return;
		}
		Async.run(() -> {
			wallet = readWallet(VeloNetwork.api(path, body, 20));
			return okText;
		}, text -> {
			restoreCloaks();
			done.accept(true, text);
		}, message -> done.accept(false, message));
	}

	private static JsonObject one(String key, String value) {
		JsonObject body = new JsonObject();
		body.addProperty(key, value);
		return body;
	}

	/** Buys an item (or {@code bundle:<id>}) with Velo Coins. */
	public static void buy(String itemId, BiConsumer<Boolean, String> done) {
		walletAction("/v1/store/buy", one("itemId", itemId), "Bought - it's yours", done);
	}

	public static void claimWelcomeGift(String itemId, BiConsumer<Boolean, String> done) {
		walletAction("/v1/store/welcome-gift", one("itemId", itemId), "Welcome gift claimed", done);
	}

	/** Starts a coin pack checkout: {@code url} gets the Tebex page and the order id. */
	public static void checkout(String packId, BiConsumer<String, String> url, BiConsumer<Boolean, String> done) {
		if (sample) {
			done.accept(false, "Sample data: no checkout");
			return;
		}
		Async.run(() -> {
			JsonObject r = VeloNetwork.api("/v1/store/checkout", one("packId", packId), 30);
			return new String[] {r.get("checkoutUrl").getAsString(), r.get("orderId").getAsString()};
		}, r -> url.accept(r[0], r[1]), message -> done.accept(false, message));
	}

	/** Where an order stands (pending, paid, review, ...); the balance follows. */
	public static void orderStatus(String orderId, java.util.function.Consumer<String> status) {
		Async.run(() -> VeloNetwork.api("/v1/store/order?id=" + URLEncoder.encode(orderId, StandardCharsets.UTF_8), null, 15),
				r -> status.accept(Json.string(r, "status")), message -> { });
	}

	public static void plusTrial(BiConsumer<Boolean, String> done) {
		Async.run(() -> VeloNetwork.api("/v1/plus/trial", new JsonObject(), 20), r -> {
			load(true);
			done.accept(true, "Your Velo+ trial is on");
		}, message -> done.accept(false, message));
	}

	public static void plusCheckout(boolean yearly, java.util.function.Consumer<String> url, BiConsumer<Boolean, String> done) {
		if (sample) {
			done.accept(false, "Sample data: no checkout");
			return;
		}
		JsonObject body = new JsonObject();
		if (yearly) {
			body.addProperty("period", "year");
		}
		Async.run(() -> VeloNetwork.api("/v1/plus/checkout", body, 30), r -> url.accept(r.get("checkoutUrl").getAsString()),
				message -> done.accept(false, message));
	}

	private static void claim(String path, JsonObject body, BiConsumer<Boolean, String> done) {
		if (sample) {
			done.accept(true, "Reward claimed");
			return;
		}
		Async.run(() -> {
			rewards = readRewards(VeloNetwork.api(path, body, 20));
			wallet = readWallet(VeloNetwork.api("/v1/store/wallet", null, 15));
			return "Reward claimed";
		}, text -> done.accept(true, text), message -> done.accept(false, message));
	}

	public static void claimLogin(BiConsumer<Boolean, String> done) {
		claim("/v1/rewards/login", new JsonObject(), done);
	}

	public static void claimQuest(String id, BiConsumer<Boolean, String> done) {
		claim("/v1/rewards/quest", one("questId", id), done);
	}

	/** Dev only: the screen with made-up data for screenshots (the same shapes the server sends). */
	public static void sample(JsonObject store, JsonObject cosmetics, JsonObject walletJson, JsonObject rewardsJson, PlusInfo p) {
		sample = true;
		catalog = readCatalog(store, cosmetics);
		wallet = readWallet(walletJson);
		rewards = readRewards(rewardsJson);
		plusInfo = p;
		error = null;
	}

	public static boolean isSample() {
		return sample;
	}
}

package net.veloclient.legacy.menu;

import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.resource.Identifier;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.cape.CapeTextures;
import net.veloclient.legacy.cape.Capes;
import net.veloclient.legacy.cape.LocalCape;
import net.veloclient.legacy.cosmetics.LegacyCatalog;
import net.veloclient.legacy.cosmetics.LegacyWorn;
import net.veloclient.legacy.net.Store;
import net.veloclient.legacy.net.VeloNetwork;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Velo Store on 1.8.9: browse with a try-on preview, buy with coins (after a confirm), put things on. Coins and
 * Velo+ are paid on Tebex's page in the browser. Emotes, pets and shields don't exist on 1.8.9 and aren't listed.
 */
public final class StoreScreen extends VeloPanel {

	private static final String[] TABS = {"Discover", "Wings", "Cloaks", "Auras", "Kill FX", "Headwear", "Bodywear", "Bundles", "Velo+"};
	private static final int BUNDLES = 7;
	private static final int PLUS = 8;
	private static final Set<String> HEAD = Set.of("head", "ears", "face", "mask", "headband");
	private static final Set<String> TYPES = Set.of("cape", "wings", "aura", "wear", "killfx");
	private static final float SIDE = 190f;

	private static int tab;

	private final Scroll grid = list();
	private final Scroll coins = list();
	private boolean coinsView;
	/** The picked card: an item id, or {@code bundle:<id>}. */
	private String picked;
	private boolean busy;
	private String orderId;
	private String checkoutUrl;
	private String orderState;
	private long nextPoll;
	private final Map<LockerData.Kind, Set<String>> worn = new EnumMap<>(LockerData.Kind.class);
	private long wornAt;

	public StoreScreen(Screen parent) {
		super(parent, "Store");
		spin = 160f;
	}

	/** Dev screenshots. */
	public void show(int newTab, String item, boolean wantCoins) {
		tab = newTab;
		picked = item;
		coinsView = wantCoins;
		if (item != null) {
			spin = facing(item);
		}
	}

	@Override
	public void init() {
		super.init();
		Store.load(false);
	}

	@Override
	void back() {
		if (coinsView) {
			coinsView = false;
			return;
		}
		super.back();
	}

	@Override
	public void tick() {
		if (orderId != null && System.currentTimeMillis() >= nextPoll) {
			nextPoll = System.currentTimeMillis() + 4000;
			String order = orderId;
			Store.orderStatus(order, status -> {
				if (status == null || "pending".equals(status) || !order.equals(orderId)) {
					return;
				}
				orderId = null;
				orderState = "paid".equals(status) ? "Payment received - thank you!" : "Order " + status;
				toast("paid".equals(status), orderState);
				Store.load(true);
			});
		}
	}

	@Override
	void header(float right, float cy) {
		Store.Wallet wallet = Store.wallet();
		if (wallet == null) {
			return;
		}
		String label = coinsView ? "Back to the Store" : "Get coins";
		float bw = B().width(label) + 26f;
		button(right - bw, cy - 11f, bw, 22f, label, Style.PRIMARY, () -> {
			coinsView = !coinsView;
			Store.load(false);
		});
		String balance = String.format(Locale.ROOT, "%,d Velo Coins", wallet.balance());
		float w = B().width(balance) + 24f;
		Gfx.round(right - bw - 8f - w, cy - 11f, w, 22f, 11f, 0x17FFFFFF);
		centred(B(), balance, right - bw - 8f - w / 2f, cy, WHITE);
	}

	@Override
	void content(float x, float y, float w, float h) {
		Store.Catalog catalog = Store.catalog();
		if (catalog == null) {
			centred(T(), Store.loading() ? "Loading the Store..." : "The Store isn't available", x + w / 2f, y + h / 2f - 12f, WHITE);
			if (!Store.loading()) {
				centred(R(), R().fit(Store.error() == null ? VeloNetwork.status() : Store.error(), w), x + w / 2f, y + h / 2f + 8f, TEXT_2);
				button(x + w / 2f - 45f, y + h / 2f + 24f, 90f, 24f, "Try again", Style.PLAIN, () -> Store.load(true));
			}
			return;
		}
		if (coinsView && Store.wallet() != null) {
			coins(catalog, x, y, w, h);
			return;
		}
		tabs(TABS, x, y, w, tab, i -> {
			tab = i;
			picked = null;
			grid.offset = 0f;
		});
		y += 34f;
		h -= 34f;
		if (tab == PLUS) {
			plus(x, y, w, h);
			return;
		}
		List<String> ids = ids(catalog);
		if (picked == null && !ids.isEmpty() || picked != null && !ids.contains(picked)) {
			picked = ids.isEmpty() ? null : ids.get(0);
			if (picked != null) {
				spin = facing(picked);
			}
		}
		side(catalog, x, y, SIDE, h);
		float gx = x + SIDE + 12f;
		float gw = w - SIDE - 12f;
		float gap = 8f;
		int cols = Math.max(2, (int) ((gw + gap) / (112f + gap)));
		float cw = (gw - gap * (cols - 1)) / cols;
		float ch = 108f;
		float head = tab == 0 ? 18f : 0f;
		if (tab == 0) {
			text(S(), "Deals and new arrivals", gx + 2f, y + 6f, TEXT_3);
		}
		if (ids.isEmpty()) {
			centred(R(), "Nothing here right now.", gx + gw / 2f, y + h / 2f, TEXT_3);
			return;
		}
		float top = y + head;
		float row = beginScroll(grid, gx, top, gw, h - head, (ids.size() + cols - 1) / cols * (ch + gap) - gap);
		for (int i = 0; i < ids.size(); i++) {
			float cx = gx + (i % cols) * (cw + gap);
			float cy = row + (i / cols) * (ch + gap);
			if (cy + ch >= top && cy <= y + h) {
				card(catalog, ids.get(i), cx, cy, cw, ch);
			}
		}
		endScroll();
	}

	private List<String> ids(Store.Catalog c) {
		List<String> out = new ArrayList<>();
		if (tab == BUNDLES) {
			c.bundles().forEach(b -> out.add("bundle:" + b.id()));
			return out;
		}
		List<Store.Item> items = new ArrayList<>();
		for (Store.Item item : c.items().values()) {
			if (!TYPES.contains(item.type()) || !item.inStore() && !Store.owns(item.id())) {
				continue;
			}
			boolean show = switch (tab) {
				case 0 -> item.price() < item.fullPrice() || c.featured() != null && c.featured().equals(item.collection());
				case 1 -> item.type().equals("wings");
				case 2 -> item.type().equals("cape");
				case 3 -> item.type().equals("aura");
				case 4 -> item.type().equals("killfx");
				case 5 -> item.type().equals("wear") && HEAD.contains(String.valueOf(item.slot()));
				default -> item.type().equals("wear") && !HEAD.contains(String.valueOf(item.slot()));
			};
			if (show) {
				items.add(item);
			}
		}
		items.sort(Comparator.comparing((Store.Item i) -> i.price() >= i.fullPrice()).thenComparing(Store.Item::name, String.CASE_INSENSITIVE_ORDER));
		items.forEach(i -> out.add(i.id()));
		if (tab == 0) {
			// a quiet day: fill up with the newest arrivals
			List<Store.Item> all = new ArrayList<>(c.items().values());
			for (int i = all.size() - 1; i >= 0 && out.size() < 16; i--) {
				Store.Item item = all.get(i);
				if (TYPES.contains(item.type()) && item.inStore() && !out.contains(item.id())) {
					out.add(item.id());
				}
			}
		}
		return out;
	}

	private static Store.Bundle bundle(Store.Catalog c, String id) {
		for (Store.Bundle b : c.bundles()) {
			if (id.equals("bundle:" + b.id())) {
				return b;
			}
		}
		return null;
	}

	private static boolean ownsAll(Store.Bundle b) {
		return b.items().stream().allMatch(Store::owns);
	}

	/** Cloaks and wings are worn on the back. */
	private static float facing(String id) {
		return id.startsWith("cape_") || id.startsWith("wings_") || id.startsWith("bundle:") ? 160f : 20f;
	}

	// ---------------------------------------------------------------- cards

	private void card(Store.Catalog c, String id, float x, float y, float w, float h) {
		boolean on = id.equals(picked);
		Gfx.round(x, y, w, h, 14f, on ? 0x26FFFFFF : hovered(x, y, w, h) ? 0x1CFFFFFF : CARD);
		Gfx.stroke(x, y, w, h, 14f, on ? 1.4f : 1f / Gfx.dev, on ? WHITE : LINE);
		float mid = x + w / 2f;
		Store.Bundle b = bundle(c, id);
		Store.Item item = b == null ? c.items().get(id) : b.items().isEmpty() ? null : c.items().get(b.items().get(0));
		if (item != null) {
			picture(item, x + 8f, y + 6f, w - 16f, 62f);
		}
		String name = b == null ? item.name() : b.name();
		centred(B(), B().fit(name, w - 12f), mid, y + h - 30f, WHITE);
		boolean owned = b == null ? Store.owns(id) : ownsAll(b);
		if (owned) {
			centred(S(), isWorn(c.items().get(id)) ? "Worn" : "Owned", mid, y + h - 14f, GREEN);
		} else {
			int price = b == null ? item.price() : Store.yourPrice(b);
			String cost = String.format(Locale.ROOT, "%,d coins", price);
			if (b == null && price < item.fullPrice()) {
				String was = String.format(Locale.ROOT, "%,d", item.fullPrice());
				float total = S().width(was) + 6f + S().width(cost);
				float sx = mid - total / 2f;
				text(S(), was, sx, y + h - 14f, TEXT_3);
				Gfx.rect(sx, y + h - 14f, S().width(was), 1f, TEXT_3);
				text(S(), cost, sx + S().width(was) + 6f, y + h - 14f, GREEN);
			} else {
				centred(S(), cost, mid, y + h - 14f, TEXT_2);
			}
		}
		click(x, y, w, h, () -> {
			picked = id;
			spin = facing(id);
		});
	}

	/** A picture in the box: the cloak's front, the server's preview render, else the kind's icon. */
	private void picture(Store.Item item, float x, float y, float w, float h) {
		float mid = x + w / 2f;
		if ("cape".equals(item.type())) {
			String sha = item.files().containsKey("card") ? item.files().get("card") : item.files().get("gif");
			Path file = LegacyCatalog.file(sha);
			Identifier art = file == null ? null : CapeTextures.get("card:" + sha, () -> Files.readAllBytes(file));
			if (art != null) {
				minecraft.getTextureManager().bind(art);
				GlStateManager.enableBlend();
				GlStateManager.enableTexture();
				GlStateManager.color4f(1f, 1f, 1f, 1f);
				GlStateManager.pushMatrix();
				float scale = h / 16f;
				GlStateManager.translatef(mid - 5f * scale, y, 0f);
				GlStateManager.scalef(scale, scale, 1f);
				GuiElement.drawTexture(0, 0, 1f, 1f, 10, 16, 10, 16, 64f, 32f);
				GlStateManager.popMatrix();
				return;
			}
		}
		StoreThumbs.Thumb thumb = StoreThumbs.get(item.files().get("preview"));
		if (thumb != null) {
			float scale = Math.min(w / thumb.width, h / thumb.height);
			float tw = thumb.width * scale;
			float th = thumb.height * scale;
			Gfx.texture(thumb.glId(), mid - tw / 2f, y + (h - th) / 2f, tw, th, WHITE);
			return;
		}
		String icon = switch (item.type()) {
			case "cape" -> "capes";
			case "wings" -> "wings";
			case "wear" -> "hat";
			case "killfx" -> "skull";
			default -> "d_sparkles";
		};
		Icons.nav(icon, mid - 15f, y + h / 2f - 15f, 30f, TEXT_2);
	}

	// ---------------------------------------------------------------- preview and buying

	private void side(Store.Catalog c, float x, float y, float w, float h) {
		Gfx.round(x, y, w, h, 16f, CARD);
		Gfx.stroke(x, y, w, h, 16f, 1f / Gfx.dev, LINE);
		if (picked == null) {
			return;
		}
		Store.Bundle b = bundle(c, picked);
		Store.Item item = b == null ? c.items().get(picked) : null;
		if (b == null && item == null) {
			return;
		}
		float mid = x + w / 2f;
		float previewH = h - 92f;
		if (minecraft.player != null) {
			tryOn(c, b == null ? List.of(item.id()) : b.items());
			try {
				PlayerPreview.draw(minecraft, mid, y + previewH - 14f, Math.min((previewH - 40f) / 2.3f, w / 2.3f), spin);
			} finally {
				Capes.tryOn(null);
				LegacyWorn.tryOn(null, null);
			}
			centred(S(), "Drag to turn", mid, y + previewH - 4f, TEXT_3);
			turnArea(x, y, w, previewH);
		} else if (item != null) {
			picture(item, x + 16f, y + 16f, w - 32f, previewH - 32f);
		}

		centred(T(), T().fit(b == null ? item.name() : b.name(), w - 16f), mid, y + previewH + 14f, WHITE);
		String about = b == null ? item.description() : b.items().size() + " items" + (b.description() == null || b.description().isEmpty() ? "" : " - " + b.description());
		if (item != null && "killfx".equals(item.type())) {
			about = "Plays when you defeat a player";
		}
		if (about != null) {
			centred(S(), S().fit(about, w - 16f), mid, y + previewH + 32f, TEXT_3);
		}
		actions(c, b, item, x + 10f, y + h - 40f, w - 20f);
	}

	private void tryOn(Store.Catalog c, List<String> ids) {
		// cloaks first: wings in the same bundle go on top again
		for (String id : ids.stream().sorted(Comparator.comparing((String i) -> !i.startsWith("cape_"))).toList()) {
			Store.Item item = c.items().get(id);
			if (item == null) {
				continue;
			}
			if ("cape".equals(item.type())) {
				Capes.tryOn(id);
				LegacyWorn.tryOn(id, null);
			} else if (!"killfx".equals(item.type())) {
				LegacyWorn.tryOn(id, item.slot());
			}
		}
	}

	private void actions(Store.Catalog c, Store.Bundle b, Store.Item item, float x, float y, float w) {
		Store.Wallet wallet = Store.wallet();
		boolean owned = b == null ? Store.owns(item.id()) : ownsAll(b);
		if (owned) {
			if (b != null) {
				button(x, y, w, 28f, "Owned", Style.PLAIN, null);
				return;
			}
			equipButton(item, x, y, w);
			return;
		}
		if (wallet == null) {
			button(x, y, w, 28f, VeloNetwork.sessionToken() == null ? "Sign in to buy" : "Loading...", Style.PLAIN, null);
			return;
		}
		if (busy) {
			button(x, y, w, 28f, "One moment...", Style.PLAIN, null);
			return;
		}
		int price = b == null ? item.price() : Store.yourPrice(b);
		if (b == null && wallet.welcomeGift()) {
			button(x, y, w, 28f, "Claim free - welcome gift", Style.PRIMARY, () -> confirm("Claim " + item.name() + "?",
					"Your one free welcome gift.", "Claim", () -> {
						busy = true;
						Store.claimWelcomeGift(item.id(), this::bought);
					}));
			return;
		}
		if (wallet.balance() < price) {
			button(x, y, w, 28f, String.format(Locale.ROOT, "Get coins (%,d short)", price - wallet.balance()), Style.PLAIN, () -> coinsView = true);
			return;
		}
		String name = b == null ? item.name() : b.name();
		String label = String.format(Locale.ROOT, b != null && price < b.price() ? "Buy the rest - %,d coins" : "Buy for %,d Velo Coins", price);
		button(x, y, w, 28f, label, Style.PRIMARY, () -> confirm("Buy " + name + "?",
				String.format(Locale.ROOT, "%,d Velo Coins - %,d left afterwards.", price, wallet.balance() - price), "Buy", () -> {
					busy = true;
					Store.buy(b == null ? item.id() : "bundle:" + b.id(), this::bought);
				}));
	}

	private void bought(boolean ok, String message) {
		busy = false;
		toast(ok, message);
		Store.Wallet wallet = Store.wallet();
		if (ok && wallet != null) {
			LockerData.setOwned(wallet.owned());
		}
	}

	private static LockerData.Kind kind(String type) {
		return switch (type) {
			case "wings" -> LockerData.Kind.WINGS;
			case "aura" -> LockerData.Kind.AURAS;
			case "wear" -> LockerData.Kind.WEAR;
			case "killfx" -> LockerData.Kind.KILL_FX;
			default -> LockerData.Kind.CLOAKS;
		};
	}

	private boolean isWorn(Store.Item item) {
		String uuid = Capes.ownUuid();
		if (item == null || uuid == null) {
			return false;
		}
		if ("cape".equals(item.type())) {
			LocalCape.Bundle mine = LocalCape.bySourceItem(item.id());
			return mine != null && mine.id().equals(LocalCape.equippedId(uuid));
		}
		if (System.currentTimeMillis() - wornAt > 1000) {
			wornAt = System.currentTimeMillis();
			for (LockerData.Kind k : LockerData.Kind.values()) {
				if (k != LockerData.Kind.CLOAKS) {
					worn.put(k, LockerData.wornNow(k, uuid));
				}
			}
		}
		return worn.getOrDefault(kind(item.type()), Set.of()).contains(item.id().substring(item.id().indexOf('_') + 1));
	}

	private void equipButton(Store.Item item, float x, float y, float w) {
		String uuid = Capes.ownUuid();
		if (uuid == null) {
			button(x, y, w, 28f, "Owned", Style.PLAIN, null);
			return;
		}
		boolean on = isWorn(item);
		LockerData.Kind kind = kind(item.type());
		if (kind == LockerData.Kind.CLOAKS) {
			LocalCape.Bundle mine = LocalCape.bySourceItem(item.id());
			if (mine == null) {
				button(x, y, w, 28f, "Downloading your cloak...", Style.PLAIN, null);
				return;
			}
			button(x, y, w, 28f, on ? "Take off" : "Wear it", on ? Style.PLAIN : Style.PRIMARY, () -> {
				LocalCape.equip(uuid, on ? null : mine.id());
				toast(true, on ? "Cloak taken off" : "You're wearing it");
			});
			return;
		}
		String raw = item.id().substring(item.id().indexOf('_') + 1);
		button(x, y, w, 28f, on ? "Take off" : "Wear it", on ? Style.PLAIN : Style.PRIMARY, () -> {
			// hats and gear toggle themselves; the single-slot tabs come off with the "None" entry
			LockerData.pick(kind, uuid, new LockerData.Entry(on && kind != LockerData.Kind.WEAR ? null : raw, item.name(), on, null));
			wornAt = 0;
			toast(true, on ? "Taken off" : "You're wearing it");
		});
	}

	// ---------------------------------------------------------------- coins and rewards

	private void coins(Store.Catalog c, float x, float y, float w, float h) {
		text(T(), "Velo Coins", x + 4f, y + 10f, WHITE);
		text(S(), c.checkout() ? "Secure checkout by Tebex opens in your browser." : "Buying is not open yet on this server.", x + 4f, y + 28f,
				TEXT_3);
		float gap = 8f;
		int n = Math.max(1, c.packs().size());
		float pw = (w - gap * (n - 1)) / n;
		float px = x;
		for (Store.Pack pack : c.packs()) {
			Gfx.round(px, y + 40f, pw, 92f, 14f, CARD);
			float mid = px + pw / 2f;
			centred(T(), String.format(Locale.ROOT, "%,d", pack.coins() + pack.bonus()), mid, y + 58f, WHITE);
			centred(S(), pack.bonus() > 0 ? String.format(Locale.ROOT, "%,d bonus", pack.bonus()) : "Velo Coins", mid, y + 76f,
					pack.bonus() > 0 ? GREEN : TEXT_3);
			button(px + 8f, y + 98f, pw - 16f, 26f, String.format(Locale.ROOT, "%.2f %s", pack.price(), c.currency()), Style.PRIMARY,
					!c.checkout() || busy ? null : () -> {
						busy = true;
						Store.checkout(pack.id(), (url, order) -> {
							busy = false;
							orderId = order;
							orderState = null;
							open(url);
						}, this::bought);
					});
			px += pw + gap;
		}
		float top = y + 142f;
		if (checkoutUrl != null) {
			text(S(), orderState != null ? orderState : orderId != null ? "Waiting for your payment..." : "Checkout opened in your browser.", x + 4f,
					top + 12f, TEXT_2);
			button(x + w - 110f, top, 110f, 24f, "Copy link", Style.PLAIN, () -> {
				setClipboard(checkoutUrl);
				toast(true, "Link copied");
			});
			top += 32f;
		}
		Store.Rewards r = Store.rewards();
		if (r == null) {
			return;
		}
		float row = beginScroll(coins, x, top, w, y + h - top, 20f + (r.quests().size() + 1) * 30f);
		text(S(), "Free coins", x + 4f, row + 8f, TEXT_3);
		row += 18f;
		rewardRow("Daily login", String.format(Locale.ROOT, "+%d coins", r.loginCoins()), r.loginClaimed(), r.loginClaimable(), x, row, w,
				() -> Store.claimLogin(this::toast));
		row += 30f;
		for (Store.Quest q : r.quests()) {
			rewardRow(q.title(), String.format(Locale.ROOT, "%,d / %,d - +%d coins", Math.min(q.progress(), q.target()), q.target(), q.coins()),
					q.claimed(), q.claimable(), x, row, w, () -> Store.claimQuest(q.id(), this::toast));
			row += 30f;
		}
		endScroll();
	}

	private void rewardRow(String title, String detail, boolean claimed, boolean claimable, float x, float y, float w, Runnable claim) {
		Gfx.round(x, y, w, 27f, 10f, CARD);
		text(B(), B().fit(title, w * 0.5f), x + 10f, y + 13.5f, WHITE);
		text(S(), detail, x + w - 96f - S().width(detail), y + 13.5f, TEXT_3);
		button(x + w - 84f, y + 3.5f, 78f, 20f, claimed ? "Claimed" : "Claim", claimable && !claimed ? Style.PRIMARY : Style.PLAIN,
				claimable && !claimed ? claim : null);
	}

	// ---------------------------------------------------------------- Velo+

	private void plus(float x, float y, float w, float h) {
		Store.Wallet wallet = Store.wallet();
		Store.PlusInfo info = Store.plusInfo();
		float mid = x + w / 2f;
		centred(T(), "Velo+", mid, y + 30f, WHITE);
		if (wallet == null || info == null) {
			centred(R(), VeloNetwork.sessionToken() == null ? "Sign in with a Minecraft account to get Velo+." : "Loading...", mid, y + 56f, TEXT_2);
			return;
		}
		centred(R(), String.format(Locale.ROOT, "%,d Velo Coins every month and the Velo+ extras on the newer versions.", info.monthlyCoins()), mid,
				y + 56f, TEXT_2);
		if (wallet.plus()) {
			String until = wallet.plusUntil() > 0 ? " until " + new SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(new Date(wallet.plusUntil())) : "";
			centred(B(), "Your Velo+ is active" + until + ".", mid, y + 90f, GREEN);
			return;
		}
		String currency = Store.catalog().currency();
		float by = y + 84f;
		if (info.trialAvailable()) {
			button(mid - 110f, by, 220f, 30f, String.format(Locale.ROOT, "Try %d days free", info.trialDays()), Style.PRIMARY,
					() -> Store.plusTrial(this::toast));
			by += 38f;
		}
		button(mid - 110f, by, 220f, 30f, String.format(Locale.ROOT, "%.2f %s a month", info.price(), currency),
				info.trialAvailable() ? Style.PLAIN : Style.PRIMARY, () -> Store.plusCheckout(false, this::open, this::toast));
		if (info.yearlyPrice() > 0) {
			button(mid - 110f, by + 38f, 220f, 30f, String.format(Locale.ROOT, "%.2f %s a year", info.yearlyPrice(), currency), Style.PLAIN,
					() -> Store.plusCheckout(true, this::open, this::toast));
		}
		if (checkoutUrl != null) {
			centred(S(), "Checkout opened in your browser.", mid, by + 84f, TEXT_3);
			button(mid - 55f, by + 94f, 110f, 24f, "Copy link", Style.PLAIN, () -> setClipboard(checkoutUrl));
		}
	}

	/** Opens a checkout page in the system browser; the link can be copied if that fails. */
	private void open(String url) {
		if (url == null || !url.startsWith("https://")) {
			toast(false, "No checkout link");
			return;
		}
		checkoutUrl = url;
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		try {
			URI.create(url);
			ProcessBuilder command = os.contains("win") ? new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url)
					: new ProcessBuilder(os.contains("mac") ? "open" : "xdg-open", url);
			command.inheritIO().start();
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Velo Store: couldn't open the browser", e);
			toast(false, "Couldn't open the browser - use Copy link");
		}
	}
}

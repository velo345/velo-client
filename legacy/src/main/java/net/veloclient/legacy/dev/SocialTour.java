package net.veloclient.legacy.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.cape.LocalCape;
import net.veloclient.legacy.cosmetics.LegacyCatalog;
import net.veloclient.legacy.menu.DrawerScreen;
import net.veloclient.legacy.menu.FriendsScreen;
import net.veloclient.legacy.menu.StoreScreen;
import net.veloclient.legacy.net.Social;
import net.veloclient.legacy.net.Store;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Dev only ({@code -Dvelo.legacyTour=true -Dvelo.legacyTourSocial=true -Dvelo.tourData=<dir>}): screenshots of the
 * Friends and Store screens with made-up friends and a saved copy of the public catalogs ({@code store.json},
 * {@code cosmetics.json} in the data folder). Nothing is sent anywhere.
 */
final class SocialTour {

	private static int ticks;
	private static boolean started;
	private static int step;

	private SocialTour() {
	}

	static void tick(Minecraft mc) {
		if (!started) {
			if (mc.screen instanceof TitleScreen) {
				started = true;
				mc.startGame("velotour", "velotour",
						new WorldSettings(4242L, WorldSettings.GameMode.CREATIVE, false, false, WorldGeneratorType.FLAT));
			}
			return;
		}
		if (mc.player == null || mc.world == null) {
			return;
		}
		ticks++;
		if (ticks == 5) {
			mc.toggleFullscreen();
		}
		if (ticks == 20) {
			samples();
		}
		if (ticks < 60 || (ticks - 60) % 40 != 0 && (ticks - 60) % 40 != 30) {
			return;
		}
		mc.toast.clear();
		if ((ticks - 60) % 40 == 0) {
			open(mc, step);
		} else {
			String name = open(null, step++);
			if (name != null) {
				LegacyTour.shot(mc, name);
			}
		}
	}

	/** Opens step {@code n} (mc set) or names it (mc null). */
	private static String open(Minecraft mc, int n) {
		String[] names = {"drawer", "friends", "requests", "party", "blocked", "store-discover", "store-wings", "store-cloaks", "store-head",
				"store-bundles", "store-coins", "store-plus", "store-owned-cloak"};
		if (n >= names.length) {
			if (mc != null) {
				VeloLegacy.LOGGER.info("Velo tour done");
				mc.stop();
			}
			return null;
		}
		if (mc == null) {
			return names[n];
		}
		if (n == 0) {
			mc.openScreen(new DrawerScreen());
		} else if (n <= 4) {
			FriendsScreen friends = new FriendsScreen(null);
			mc.openScreen(friends);
			friends.show(n - 1, n == 1 ? "f1" : null);
		} else {
			StoreScreen store = new StoreScreen(null);
			mc.openScreen(store);
			int[] tabs = {0, 1, 2, 5, 7, 0, 8, 2};
			store.show(tabs[n - 5], n == 12 ? "cape_wildfire" : null, n == 10);
		}
		return names[n];
	}

	private static void samples() {
		long now = System.currentTimeMillis();
		List<Social.Friend> friends = List.of(new Social.Friend("f1", "PixelFox", true, "server", "play.example.net", 0, 0),
				new Social.Friend("f2", "Mika_", true, "singleplayer", "Castle build", 0, 3),
				new Social.Friend("f3", "noah_builds", true, "launcher", null, 0, 0),
				new Social.Friend("f4", "Lumen", false, null, null, now - 3 * 3_600_000L, 0),
				new Social.Friend("f5", "quietriver", false, null, null, now - 4 * 86_400_000L, 0));
		Social.State state = new Social.State("me", false, friends, List.of(new Social.Person("r1", "Sable"), new Social.Person("r2", "otter42")),
				List.of(new Social.Person("o1", "Juniper")), List.of(new Social.Person("b1", "spam_bot_7")));
		Social.Party party = new Social.Party("p1", "me",
				List.of(new Social.Member("me", "You", true), new Social.Member("f1", "PixelFox", true), new Social.Member("f2", "Mika_", true)),
				List.of(new Social.Line(null, null, "PixelFox joined the party", true), new Social.Line("f1", "PixelFox", "bedwars?", false),
						new Social.Line("me", "You", "sure, give me a minute", false)));
		Social.sample(state, party, List.of(), Map.of("f1", List.of(new Social.Msg("f1", "Are you on tonight?", now - 600_000),
				new Social.Msg("me", "Yes, in half an hour or so.", now - 500_000), new Social.Msg("f1",
						"Great - I found a really good seed for the survival world we talked about, come and look when you are there.", now - 400_000))));

		Path dir = Path.of(System.getProperty("velo.tourData", "."));
		try {
			JsonObject store = Json.parse(Files.readString(dir.resolve("store.json")));
			JsonObject cosmetics = Json.parse(Files.readString(dir.resolve("cosmetics.json")));
			JsonObject wallet = new JsonObject();
			wallet.addProperty("balance", 1250);
			wallet.addProperty("plus", false);
			wallet.addProperty("welcomeGift", false);
			JsonArray owned = new JsonArray();
			int wings = 0;
			for (JsonElement e : cosmetics.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject();
				if ("wings".equals(Json.string(o, "type")) && Json.bool(o, "inStore") && wings++ < 2) {
					owned.add(o.get("id"));
				}
			}
			// an owned cloak goes into the library the way a bought one does (art from the cache the test seeded)
			for (JsonElement e : cosmetics.getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject();
				if ("cape_wildfire".equals(Json.string(o, "id"))) {
					Path art = LegacyCatalog.file(Json.string(o.getAsJsonObject("files"), "gif"));
					if (art != null) {
						LocalCape.importStore("cape_wildfire", Json.string(o, "name"), Files.readAllBytes(art));
						owned.add(o.get("id"));
					}
				}
			}
			wallet.add("owned", owned);
			JsonObject rewards = Json.parse("{\"loginClaimed\":false,\"loginClaimable\":true,\"loginCoins\":10,\"quests\":["
					+ "{\"id\":\"a\",\"title\":\"Play for 30 minutes\",\"progress\":12,\"target\":30,\"coins\":15,\"claimed\":false,\"claimable\":false},"
					+ "{\"id\":\"b\",\"title\":\"Add a friend\",\"progress\":1,\"target\":1,\"coins\":20,\"claimed\":false,\"claimable\":true}]}");
			Store.sample(store, cosmetics, wallet, rewards, new Store.PlusInfo(3.99, 39.99, 500, true, 7));
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Social tour: no store data", e);
		}
	}
}

package net.veloclient.server.store;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AdventCalendarTest {

	private static final String ME = "0123456789abcdef0123456789abcdef";

	@TempDir
	Path dir;
	private StoreService store;
	private AdventCalendar calendar;

	@BeforeEach
	void setUp() throws Exception {
		CosmeticsService cosmetics = new CosmeticsService(dir);
		cosmetics.seedFromClasspath("/cosmetics-seed/", Map.of());
		store = new StoreService(StoreConfig.load(dir), new StoreDatabase(dir.resolve("store.db")), new TebexCheckout(null, null), Set.of(), null, null,
				q -> new String[] {q, "Player"});
		store.setCosmetics(cosmetics);
		store.setClock(java.time.Clock.fixed(java.time.Instant.parse("2027-03-10T12:00:00Z"), java.time.ZoneOffset.UTC)); // fixed date: no Advent, sale or daily-deal drift
		calendar = new AdventCalendar(store);
	}

	@Test
	void anOwnedCosmeticPaysItsPriceInCoins() throws Exception {
		CosmeticsService.Item hat = store.cosmetics().item("wear_santa_hat");
		StoreConfig.AdventDay door = new StoreConfig.AdventDay(1, "item", hat.id, 500, 0);
		assertEquals("item", calendar.describe(ME, door, false).get("type").getAsString());
		store.grantSystem(ME, "Me", hat.id, "test");
		JsonObject again = calendar.describe(ME, door, false);
		assertEquals("coins", again.get("type").getAsString());
		assertEquals(hat.price, again.get("amount").getAsInt());
		assertEquals(hat.name, again.get("instead").getAsString());
	}

	@Test
	void anOwnedPerfectRewardPaysItsPriceAndSaysWhy() throws Exception {
		CosmeticsService.Item pet = store.cosmetics().item(store.config().advent.perfectItem);
		assertEquals("item", calendar.perfectBonus(ME, false).get("type").getAsString());
		store.grantSystem(ME, "Me", pet.id, "test");
		JsonObject bonus = calendar.perfectBonus(ME, false);
		assertEquals(pet.price, bonus.get("amount").getAsInt());
		assertTrue(bonus.get("name").getAsString().contains("already own " + pet.name));
		assertTrue(bonus.get("perfect").getAsBoolean());
	}

	@Test
	void everyDefaultDoorHasSomethingTheServerKnows() {
		for (int day = 1; day <= 24; day++) {
			int d = day;
			StoreConfig.AdventDay door = StoreConfig.DEFAULT_ADVENT.stream().filter(x -> x.day() == d).findFirst().orElseThrow();
			if ("item".equals(door.type())) {
				assertTrue(store.knownItem(door.id()), "door " + day + ": " + door.id());
			}
		}
	}
}

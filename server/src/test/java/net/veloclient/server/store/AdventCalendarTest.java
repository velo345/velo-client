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

	private void decemberFifth() {
		store.setClock(java.time.Clock.fixed(java.time.Instant.parse("2026-12-05T10:00:00Z"), java.time.ZoneOffset.UTC));
	}

	@Test
	void concurrentOpensOfTheSameDoorGrantOnce() throws Exception {
		decemberFifth();
		assertEquals("coins", StoreConfig.DEFAULT_ADVENT.get(4).type(), "door 5 is a plain coins door");
		int before = store.database().balance(ME);
		int threads = 24;
		java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicInteger ok = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger already = new java.util.concurrent.atomic.AtomicInteger();
		java.util.List<Thread> all = new java.util.ArrayList<>();
		for (int i = 0; i < threads; i++) {
			// half of them like the launcher (dashless), half like a website session that had a dashed uuid
			String who = i % 2 == 0 ? ME : "01234567-89ab-cdef-0123-456789ABCDEF";
			Thread t = Thread.ofPlatform().start(() -> {
				try {
					go.await();
					calendar.open(who, "Me", null);
					ok.incrementAndGet();
				} catch (StoreService.StoreException e) {
					if (e.status == 409) {
						already.incrementAndGet();
					}
				} catch (Exception e) {
					// counted as neither
				}
			});
			all.add(t);
		}
		go.countDown();
		for (Thread t : all) {
			t.join(20_000);
		}
		assertEquals(1, ok.get(), "exactly one open wins");
		assertEquals(threads - 1, already.get(), "everyone else hears 'already opened'");
		assertEquals(1, store.database().adventClaims(ME, 2026).size());
		assertEquals(before + 150, store.database().balance(ME), "the coins arrive once");
	}

	@Test
	void aSecondClientSeesTheDoorOpenAndCantOpenItAgain() throws Exception {
		decemberFifth();
		Map<String, Object> first = calendar.open(ME, "Me", null);
		assertNotNull(first.get("reward"));
		int after = store.database().balance(ME);
		// the website (or a second tab) asks after the launcher opened it
		Map<String, Object> view = calendar.view("01234567-89AB-CDEF-0123-456789abcdef", "Me", null);
		assertEquals(true, view.get("openedToday"));
		StoreService.StoreException again = assertThrows(StoreService.StoreException.class, () -> calendar.open(ME, "Me", null));
		assertEquals(409, again.status);
		assertEquals(after, store.database().balance(ME));
	}

	/** Opens the doors of December {@code from}..24, one per day. */
	private Map<String, Object> openDoors(int from) throws Exception {
		store.config().welcomeGift.from = 0; // the welcome gift would come first
		Map<String, Object> last = null;
		for (int day = from; day <= 24; day++) {
			store.setClock(java.time.Clock.fixed(java.time.Instant.parse(String.format("2026-12-%02dT10:00:00Z", day)), java.time.ZoneOffset.UTC));
			last = calendar.open(ME, "Me", null);
		}
		return last;
	}

	private String aStoreItem() throws Exception {
		CosmeticsService.Item change = new CosmeticsService.Item();
		change.id = store.cosmetics().admin().items().stream().filter(i -> i.unlock == null && "wings".equals(i.type)).findFirst().orElseThrow().id;
		change.status = CosmeticsService.STATUS_RELEASED;
		store.cosmetics().upsert(change, true);
		return change.id;
	}

	@Test
	void tenDoorsUntilTheLastOneGiveAFreePick() throws Exception {
		String item = aStoreItem();
		Map<String, Object> last = openDoors(15);
		JsonObject reward = (JsonObject) last.get("reward");
		assertTrue(reward.get("pick").getAsBoolean());
		assertEquals(10, reward.get("pickDoors").getAsInt());
		assertEquals(true, calendar.view(ME, "Me", null).get("freePick"));
		StoreService.WalletView wallet = store.wallet(ME, "Me");
		assertTrue(wallet.welcomeGift());
		assertEquals("advent", wallet.freePick());
		assertEquals(store.config().advent.pickUntil, wallet.welcomeGiftUntil());

		StoreService.WalletView after = store.claimWelcomeGift(ME, "Me", item);
		assertTrue(after.owned().contains(item));
		assertFalse(after.welcomeGift());
		assertNull(after.freePick());
		assertEquals(409, assertThrows(StoreService.StoreException.class, () -> store.claimWelcomeGift(ME, "Me", item)).status);
		assertEquals(false, calendar.view(ME, "Me", null).get("freePick"));
	}

	@Test
	void nineDoorsAreNotEnoughAndThePickEnds() throws Exception {
		Map<String, Object> last = openDoors(16);
		assertFalse(((JsonObject) last.get("reward")).has("pick"));
		assertFalse(store.wallet(ME, "Me").welcomeGift());

		store.database().unclaimAdvent(ME, 2026, null);
		openDoors(15);
		assertTrue(store.adventPickAvailable(ME));
		store.setClock(java.time.Clock.fixed(java.time.Instant.ofEpochMilli(store.config().advent.pickUntil), java.time.ZoneOffset.UTC));
		assertFalse(store.adventPickAvailable(ME), "has to be redeemed before pickUntil");
	}

	@Test
	void signedOutVisitorsSeeTheDayButNoRewards() {
		decemberFifth();
		Map<String, Object> pub = calendar.publicView();
		assertEquals(true, pub.get("running"));
		assertEquals(5, pub.get("today"));
		assertFalse(pub.toString().contains("reward"));
		store.setClock(java.time.Clock.fixed(java.time.Instant.parse("2026-12-25T10:00:00Z"), java.time.ZoneOffset.UTC));
		assertEquals(false, calendar.publicView().get("running"));
	}
}

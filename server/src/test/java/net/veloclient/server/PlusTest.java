package net.veloclient.server;

import com.google.gson.JsonParser;
import net.veloclient.server.store.CosmeticsService;
import net.veloclient.server.store.StoreConfig;
import net.veloclient.server.store.StoreDatabase;
import net.veloclient.server.store.StoreService;
import net.veloclient.server.store.TebexCheckout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PlusTest {

	private static final String ME = "0123456789abcdef0123456789abcdef";
	private static final String OWNER = "11111111111111111111111111111111";

	/** A fixed "now" (a plain March day: no Advent, no sale, no leap day) so the tests don't depend on the date. */
	private static final long NOW = java.time.Instant.parse("2027-03-10T12:00:00Z").toEpochMilli();

	@TempDir
	Path dir;
	private StoreService store;
	private StoreDatabase db;

	@BeforeEach
	void setUp() throws Exception {
		CosmeticsService cosmetics = new CosmeticsService(dir);
		cosmetics.seedFromClasspath("/cosmetics-seed/", Map.of());
		db = new StoreDatabase(dir.resolve("store.db"));
		store = new StoreService(StoreConfig.load(dir), db, new TebexCheckout(null, null), Set.of(OWNER), null, null, q -> new String[] {q, "Player"});
		store.setCosmetics(cosmetics);
		store.setClock(java.time.Clock.fixed(java.time.Instant.ofEpochMilli(NOW), java.time.ZoneOffset.UTC));
	}

	@Test
	void grantMakesAMemberPaysMonthlyCoinsOnceAndEnds() throws Exception {
		assertFalse(store.isPlus(ME));
		long until = store.grantPlus(ME, "Me", 30, "owner", null, null);
		assertTrue(store.isPlus(ME));
		assertTrue(until > NOW + 29L * 86_400_000L);
		assertEquals(store.config().plus.monthlyCoins, db.balance(ME), "the first month's coins come with the grant");
		store.plusSweep();
		store.plusSweep();
		assertEquals(store.config().plus.monthlyCoins, db.balance(ME), "no second payout within the month");
		assertTrue(store.wallet(ME, "Me").plus());
		store.endPlus(ME);
		assertFalse(store.isPlus(ME));
	}

	@Test
	void freeTrialOnceWithoutCoinsThenPaidMonthsPayCoins() throws Exception {
		assertTrue(store.trialAvailable(ME));
		long until = store.startTrial(ME, "Me");
		long left = until - NOW;
		assertTrue(store.isPlus(ME));
		assertTrue(left > 6L * 86_400_000L && left <= 7L * 86_400_000L, "seven days");
		store.plusSweep();
		assertEquals(0, db.balance(ME), "no monthly coins during the trial");
		assertFalse(store.trialAvailable(ME));
		assertThrows(StoreService.StoreException.class, () -> store.startTrial(ME, "Me"), "only once");
		store.grantPlus(ME, "Me", 30, "tebex", "txn-1", null);
		assertEquals(store.config().plus.monthlyCoins, db.balance(ME), "the first paid month brings the coins");
	}

	@Test
	void adventDaysKeepTheTrial() throws Exception {
		store.grantPlus(ME, "Me", 3, "advent", "advent:2026-12-08:" + ME, null);
		assertTrue(store.trialAvailable(ME), "calendar days don't use up the trial");
		long advent = db.plusUntil(ME);
		long until = store.startTrial(ME, "Me");
		assertTrue(until >= advent + 6L * 86_400_000L, "the trial is added on top of the calendar days");
		assertFalse(store.trialAvailable(ME), "still only once");
		store.grantPlus(ME, "Me", 7, "advent", "advent:2026-12-17:" + ME, null);
		assertFalse(store.trialAvailable(ME), "a later door doesn't give it back");
	}

	@Test
	void adventDaysDontHideAnEarlierMembership() throws Exception {
		store.grantPlus(ME, "Me", 30, "owner", null, null);
		store.grantPlus(ME, "Me", 3, "advent", "advent:2026-12-08:" + ME, null);
		assertFalse(store.trialAvailable(ME));
	}

	private static final long DAY = 86_400_000L;

	@Test
	void adventDaysStackOnASubscriptionAndSurviveItsRenewal() throws Exception {
		long paid = store.grantPlus(ME, "Me", 30, "tebex", "txn-1", null);
		store.grantPlus(ME, "Me", 30, "advent", "advent:2026-12-06:" + ME, null);
		assertEquals(paid + 30 * DAY, db.plusUntil(ME));
		assertEquals("tebex", db.plusRow(ME).source(), "still a subscription");
		long renewed = store.grantPlus(ME, "Me", 30, "tebex", "txn-2", null);
		assertTrue(Math.abs(renewed - (paid + 30 * DAY)) < 5_000, "the renewal's period and the calendar's days both count");
		store.grantPlus(ME, "Me", 7, "advent", "advent:2026-12-17:" + ME, null);
		long again = store.grantPlus(ME, "Me", 30, "tebex", "txn-3", null);
		assertTrue(Math.abs(again - (paid + 37 * DAY)) < 5_000);
	}

	@Test
	void subscribingKeepsTheAdventDaysLeft() throws Exception {
		long advent = store.grantPlus(ME, "Me", 30, "advent", "advent:2026-12-06:" + ME, null);
		assertEquals(0, db.balance(ME), "calendar days pay no monthly coins");
		long paid = store.grantPlus(ME, "Me", 30, "tebex", "txn-1", null);
		assertTrue(paid >= advent + 31 * DAY, "a month plus grace on top of the 30 days");
		assertEquals(store.config().plus.monthlyCoins, db.balance(ME));
	}

	@Test
	void twoDoorsAddUpAndAnAdventDayLeavesTheTrialATrial() throws Exception {
		long trial = store.startTrial(ME, "Me");
		store.grantPlus(ME, "Me", 3, "advent", "advent:2026-12-08:" + ME, null);
		store.grantPlus(ME, "Me", 3, "advent", "advent:2026-12-09:" + ME, null);
		assertEquals(trial + 6 * DAY, db.plusUntil(ME));
		store.plusSweep();
		assertEquals("trial", db.plusRow(ME).source());
		assertEquals(0, db.balance(ME));
		long paid = store.grantPlus(ME, "Me", 30, "tebex", "txn-1", null);
		assertTrue(paid >= trial + 6 * DAY + 31 * DAY, "trial days and calendar days are both kept");
	}

	@Test
	void calendarDaysAfterAPaidMonthPayNoCoins() throws Exception {
		store.grantPlus(ME, "Me", 2, "tebex", "txn-1", null);
		store.grantPlus(ME, "Me", 60, "advent", "advent:2026-12-06:" + ME, null);
		long paidCoins = db.balance(ME);
		db.markPlusCoins(ME, NOW - 31 * DAY);
		// the subscription was cancelled: only calendar days are left past the paid month
		try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("store.db"));
				var st = c.createStatement()) {
			st.execute("UPDATE plus SET until = bonus + " + (NOW - DAY));
		}
		store.plusSweep();
		assertEquals(paidCoins, db.balance(ME));
	}

	@Test
	void noTrialForAccountsThatHadPlus() throws Exception {
		store.grantPlus(ME, "Me", 30, "owner", null, null);
		store.endPlus(ME);
		assertFalse(store.trialAvailable(ME));
		assertThrows(StoreService.StoreException.class, () -> store.startTrial(ME, "Me"));
	}

	@Test
	void launchBonusOnlyForAccountsFirstSeenInLaunchWeekAndOnlyOnce() throws Exception {
		long from = store.config().launchBonus.from;
		int coins = store.config().launchBonus.coins;
		store.launchBonus(OWNER, "Old", from - 1);
		assertEquals(0, db.balance(OWNER), "accounts from before the launch get nothing");
		store.launchBonus(ME, "Me", from + 3_600_000L);
		assertEquals(coins, db.balance(ME));
		store.launchBonus(ME, "Me", from + 3_600_000L);
		assertEquals(coins, db.balance(ME), "only once");
		String late = "22222222222222222222222222222222";
		store.launchBonus(late, "Late", store.config().launchBonus.until);
		assertEquals(0, db.balance(late), "the week is over");
	}

	@Test
	void ownerCanGiveTemporaryPlusByDays() throws Exception {
		store.adminPlus(OWNER, "Owner", ME, 7);
		long left = store.plusUntil(ME) - NOW;
		assertTrue(left > 6L * 86_400_000L && left <= 7L * 86_400_000L);
		assertThrows(StoreService.StoreException.class, () -> store.adminPlus(ME, "Me", ME, 7), "only owners");
		store.adminPlus(OWNER, "Owner", ME, 0);
		assertFalse(store.isPlus(ME));
	}

	@Test
	void addonsAreOnlyForPlayersTheOwnerPicked() throws Exception {
		store.grantPlus(ME, "Me", 30, "owner", null, null);
		assertFalse(store.hasAddons(ME), "Velo+ alone doesn't give the Addons");
		assertThrows(StoreService.StoreException.class, () -> store.adminAddons(ME, "Me", ME, true), "only owners");
		assertTrue(store.adminAddons(OWNER, "Owner", ME, true).addons());
		assertTrue(store.hasAddons(ME));
		store.loadAddonAccess();
		assertTrue(store.hasAddons(ME), "kept across reloads");
		assertFalse(store.adminAddons(OWNER, "Owner", ME, false).addons());
		assertFalse(store.hasAddons(ME));
	}

	@Test
	void aPaymentCountsOnceAndARefundTakesItsDaysBack() throws Exception {
		store.grantPlus(ME, "Me", 30, "tebex", "txn-1", "rec-1");
		long afterFirst = store.plusUntil(ME);
		store.grantPlus(ME, "Me", 30, "tebex", "txn-1", "rec-1");
		assertEquals(afterFirst, store.plusUntil(ME), "the same payment twice adds nothing");
		// A renewal reported twice by two events: the second one is recorded but adds no days.
		store.grantPlus(ME, "Me", 30, "tebex", "txn-2", "rec-1");
		assertEquals(afterFirst, store.plusUntil(ME));
		assertEquals(ME, db.plusMemberOfPayment("rec-1"));
		assertEquals(ME, db.reversePlusPayment("txn-1"));
		store.loadPlus();
		assertFalse(store.isPlus(ME), "refunded: the month is gone");
	}

	@Test
	void tokenIsSignedAndVerifiable() throws Exception {
		KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		PlusTokens tokens = new PlusTokens(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
		assertTrue(tokens.enabled());
		String token = tokens.issue(ME, System.currentTimeMillis() + 30L * 86_400_000L, true, false);
		String[] parts = token.split("\\.");
		assertEquals("v1", parts[0]);
		Signature verify = Signature.getInstance("Ed25519");
		verify.initVerify(pair.getPublic());
		verify.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
		assertTrue(verify.verify(Base64.getUrlDecoder().decode(parts[2])));
		var payload = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals(ME, payload.get("uuid").getAsString());
		assertTrue(payload.get("until").getAsLong() <= System.currentTimeMillis() + PlusTokens.MAX_VALID_MILLIS + 1000, "a token lasts a week at most");
		assertTrue(payload.get("plus").getAsBoolean());
		assertFalse(payload.has("addons"), "members don't get the Addons claim");
		var addonOnly = tokens.issue(ME, 0, false, true).split("\\.");
		var addonPayload = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(addonOnly[1]), StandardCharsets.UTF_8)).getAsJsonObject();
		assertTrue(addonPayload.get("addons").getAsBoolean());
		assertFalse(addonPayload.get("plus").getAsBoolean());
		assertTrue(Math.abs(addonPayload.get("until").getAsLong() - System.currentTimeMillis() - PlusTokens.ADDONS_VALID_MILLIS) < 60_000, "Addons-only proofs last three days");
		assertFalse(new PlusTokens(null).enabled());
	}

	@Test
	void addonJarsAreStoredPerMinecraftVersion() throws Exception {
		AddonStore addons = new AddonStore(dir);
		byte[] jar = new byte[2000];
		jar[0] = 'P';
		jar[1] = 'K';
		var entry = addons.put("26.2", "0.9.0", jar);
		assertEquals(2000, entry.size());
		assertEquals(1, addons.list().size());
		assertArrayEquals(jar, addons.jar("26.2"));
		assertNull(addons.jar("1.21.11"));
		assertThrows(IllegalArgumentException.class, () -> addons.put("26.2", "0.9.0", new byte[2000]), "not a jar");
		assertThrows(IllegalArgumentException.class, () -> addons.put("../x", "1", jar));
	}

	@Test
	void everyAccountGetsItsOwnRepeatableCopyOfTheAddons() throws Exception {
		KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		PlusTokens tokens = new PlusTokens(Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
		AddonStore addons = new AddonStore(dir);
		var bytes = new java.io.ByteArrayOutputStream();
		try (var zip = new java.util.zip.ZipOutputStream(bytes)) {
			zip.putNextEntry(new java.util.zip.ZipEntry("a.class"));
			byte[] noise = new byte[4000];
			new java.util.Random(1).nextBytes(noise);
			zip.write(noise);
			zip.closeEntry();
		}
		addons.put("26.2", "0.9.0", bytes.toByteArray());
		String other = "0123456789abcdef0123456789abcdef";
		String mine = "fedcba9876543210fedcba9876543210";
		var first = addons.licensed(mine, "26.2", tokens);
		assertEquals(first.sha256(), addons.licensed(mine, "26.2", tokens).sha256(), "the launcher compares checksums");
		assertNotEquals(first.sha256(), addons.licensed(other, "26.2", tokens).sha256());
		java.util.List<String> names = new java.util.ArrayList<>();
		try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(first.jar()))) {
			for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
				names.add(e.getName());
			}
		}
		assertEquals(java.util.List.of("a.class", AddonStore.LICENSE_ENTRY), names);
		assertNull(addons.licensed(mine, "1.21.11", tokens));
	}
}

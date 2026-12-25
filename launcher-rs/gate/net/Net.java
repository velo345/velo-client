import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javafx.application.Platform;
import net.veloclient.launcher.Connectivity;
import net.veloclient.launcher.auth.*;
import net.veloclient.launcher.data.VeloPaths;
import net.veloclient.launcher.instance.InstanceStore;
import net.veloclient.launcher.net.MotdText;
import net.veloclient.launcher.net.ServerPinger;
import net.veloclient.launcher.party.*;
import net.veloclient.launcher.social.*;
import net.veloclient.velo.client.clips.core.ClipTools;

/** The Java launcher's own classes making the calls of one gate/net scenario; velo-net's net_gate makes the same. */
public class Net {
	static final Gson GSON = new Gson();

	static synchronized void out(String key, Object value) {
		System.out.println(key + ": " + value);
		System.out.flush();
	}

	interface Call {
		Object run() throws Exception;
	}

	static void call(String name, Call c) {
		try {
			Object v = c.run();
			out(name, v);
		} catch (StoreApi.StoreError e) {
			out(name, "error " + e.status + " " + e.getMessage());
		} catch (NewsApi.NewsError e) {
			out(name, "error " + e.status + " " + e.getMessage());
		} catch (TesterApi.TesterError e) {
			out(name, "error " + e.status + " " + e.getMessage());
		} catch (AuthException e) {
			out(name, "error " + e.getMessage() + " dead=" + Connectivity.accountDead(e) + " keep=" + Connectivity.keepAccount(e)
					+ " network=" + Connectivity.isNetwork(e));
		} catch (Exception e) {
			out(name, "failed");
		}
	}

	static MinecraftSession session(String uuid, String name, long expires) {
		return new MinecraftSession("fake-mc-token-" + name, expires, "fake-refresh=" + name, uuid, name);
	}

	static String show(MinecraftSession s) {
		return s == null ? "none" : s.uuid() + " " + s.username() + " " + s.minecraftAccessToken() + " " + s.microsoftRefreshToken()
				+ " " + s.accessTokenExpiresAtEpochMillis();
	}

	static final long FAR = 4102444800000L;
	static final String ME = "11111111111111111111111111111111";
	static final String DASHED = "22222222-2222-2222-2222-222222222222";

	public static void main(String[] args) throws Exception {
		String scenario = args[0];
		VeloPaths.ensureDirectories();
		switch (scenario) {
			case "auth" -> auth();
			case "auth_errors" -> authErrors();
			case "accounts" -> accounts();
			case "skins" -> skins();
			case "social" -> social();
			case "social_errors" -> socialErrors();
			case "store" -> store();
			case "store_demo" -> storeDemo();
			case "news" -> news();
			case "tester" -> tester();
			case "party" -> party();
			case "relaunch" -> relaunch();
			case "ping" -> ping();
			case "motd" -> motd(args[1]);
			case "misc" -> misc();
			case "coop" -> coop();
			case "baseurl" -> baseurl();
			case "share" -> share();
			case "services" -> services();
			case "ipv6" -> call("partners", StoreApi::partners);
			case "clientimport" -> clientImport();
			default -> throw new IllegalArgumentException(scenario);
		}
		Platform.flush();
		System.exit(0);
	}

	static void auth() {
		MicrosoftAuth auth = new MicrosoftAuth("gate-client id&1");
		call("device", () -> {
			MinecraftSession s = auth.signInWithDeviceCode(d -> out("code", d.userCode() + " " + d.verificationUri() + " " + d.expiresInSeconds()
					+ " " + d.intervalSeconds() + " " + d.message() + " " + d.deviceCode()));
			AuthSession.save(s);
			return show(s);
		});
		call("refresh", () -> show(new MicrosoftAuth("gate-client id&1").signInWithRefreshToken("M.r+ef/resh=1 &x")));
	}

	static void authErrors() {
		for (String token : new String[] {"dead", "ratelimited", "outage", "html400", "noxbox", "child", "region", "adult", "xblfail",
				"allowlist", "nomctoken", "noprofile", "badjson", "dropped"}) {
			call(token, () -> show(new MicrosoftAuth("c").signInWithRefreshToken(token)));
		}
		call("nocode", () -> new MicrosoftAuth("nocode").signInWithDeviceCode(d -> { }));
		for (String c : new String[] {"declined", "expired", "weird"}) {
			call(c, () -> new MicrosoftAuth(c).signInWithDeviceCode(d -> { }));
		}
	}

	static void accounts() throws Exception {
		Path file = VeloPaths.config().resolve("account.json");
		out("empty", show(AuthSession.loadCached().orElse(null)));
		AuthSession.save(session(ME, "Alice", FAR));
		AuthSession.save(session(DASHED, "Bob", 5));
		AuthSession.save(new MinecraftSession("t<>&='", 7, null, "3333", "Cara "));
		out("cached", show(AuthSession.loadCached().orElse(null)));
		out("switch", show(AuthSession.switchTo(ME).orElse(null)));
		out("switchUnknown", show(AuthSession.switchTo("nope").orElse(null)));
		out("all", AuthSession.loadAllAccounts().stream().map(MinecraftSession::username).toList());
		out("remove", show(AuthSession.remove(ME).orElse(null)));
		out("removeUnknown", show(AuthSession.remove("nope").orElse(null)));
		Files.copy(file, file.resolveSibling("after-remove.json"));
		Files.writeString(file, "{\"accounts\":[");
		out("fromBackup", AuthSession.loadAllAccounts().stream().map(MinecraftSession::username).toList());
		AuthSession.save(session("4444", "Dan", FAR));
		Files.writeString(file, "garbage");
		Files.delete(file.resolveSibling("account.json.bak"));
		out("broken", show(AuthSession.loadCached().orElse(null)));
		AuthSession.save(session("5555", "Eve", FAR));
		Files.writeString(file, "{\"minecraftAccessToken\":\"old\",\"accessTokenExpiresAtEpochMillis\":12,\"microsoftRefreshToken\":\"r\",\"uuid\":\"6666\",\"username\":\"Legacy\"}");
		out("legacy", show(AuthSession.loadCached().orElse(null)));
		AuthSession.save(session(ME, "Alice", FAR));
		Files.copy(file, file.resolveSibling("migrated.json"));
		AuthSession.clear();
		out("cleared", AuthSession.loadAllAccounts().size());
		MinecraftSession now = session("x", "x", System.currentTimeMillis() + 3_600_000);
		out("expiry", now.isAccessTokenExpired() + " " + now.tooShortForGame());
	}

	static String skin(SkinFetcher.SkinData d) {
		return d == null ? "none" : new String(d.pngBytes()) + " " + d.slim();
	}

	static void skins() throws Exception {
		SkinHeads.onChange(k -> out("changed", k));
		out("fetch", skin(SkinFetcher.fetch(session(DASHED, "tok1", FAR))));
		Platform.flush();
		out("head", new String(SkinHeads.skin(DASHED).get()));
		out("offline", skin(SkinFetcher.fetch(session(DASHED, "tok-500", FAR))));
		out("noskin", skin(SkinFetcher.fetch(session(DASHED, "tok-noskin", FAR))));
		Platform.flush();
		out("other", new String(SkinHeads.skin("33333333-3333-3333-3333-333333333333").get()));
		out("otherAgain", new String(SkinHeads.skin("33333333333333333333333333333333").get()));
		out("nobody", SkinHeads.skin("44444444444444444444444444444444").get() == null);
		out("noskinOfPlayer", SkinHeads.skin("55555555555555555555555555555555").get() == null);
		SkinHeads.update(DASHED, "PNG-new".getBytes());
		Platform.flush();
		out("updated", new String(SkinHeads.skin(DASHED).get()));
		SkinHeads.update(DASHED, "PNG-new".getBytes());
		SkinHeads.refresh("33333333-3333-3333-3333-333333333333");
		Platform.flush();
		out("uncachedSlim", skin(SkinFetcher.fetch(session("nobody", "tok-500", FAR))));
	}

	static void waitFor(java.util.function.BooleanSupplier ready) throws Exception {
		for (int i = 0; i < 1500 && !ready.getAsBoolean(); i++) {
			Thread.sleep(20);
		}
		if (!ready.getAsBoolean()) {
			out("timeout", "waiting");
		}
		Thread.sleep(300);
		Platform.flush();
	}

	static String event(LauncherSocial.Event e) {
		return e.type() + " friend=" + GSON.toJson(e.friend()) + " request=" + GSON.toJson(e.request()) + " message=" + GSON.toJson(e.message())
				+ " from=" + e.fromName();
	}

	static String snapshot() {
		return GSON.toJson(LauncherSocial.snapshot());
	}

	static void social() throws Exception {
		java.util.List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
		java.util.List<String> party = new java.util.concurrent.CopyOnWriteArrayList<>();
		LauncherSocial.addListener(e -> events.add(event(e)));
		LauncherSocial.addPartyListener(e -> party.add(e.type() + " " + e.data()));
		out("status0", LauncherSocial.status());
		out("offlineAction", LauncherSocial.sendRequest("x").get());
		LauncherSocial.setSession(session("11111111-1111-1111-1111-111111111111", "Alice", FAR));
		waitFor(() -> events.stream().anyMatch(e -> e.startsWith("message")) && party.size() >= 4
				&& events.stream().filter(e -> e.startsWith("state")).count() >= 3
				&& events.stream().filter(e -> e.startsWith("web_code")).count() >= 2);
		Thread.sleep(700);
		events.stream().sorted().forEach(e -> out("event", e));
		party.forEach(e -> out("partyEvent", e));
		out("status", LauncherSocial.status());
		out("token", LauncherSocial.sessionToken());
		out("state", snapshot());
		out("badge", LauncherSocial.badgeCount());
		out("friend", GSON.toJson(LauncherSocial.friend("22222222222222222222222222222222")));
		out("conversation", GSON.toJson(LauncherSocial.conversation("22222222222222222222222222222222")));
		out("party", LauncherSocial.party());
		out("invites", LauncherSocial.partyInvites());
		out("myUuid", LauncherSocial.myUuid() + " leader=" + LauncherSocial.isPartyLeader());
		out("plus", StoreApi.isPlusCached());
		party.clear();
		out("sendRequest", LauncherSocial.sendRequest("Bob <b>").get());
		out("respond", LauncherSocial.respond("u1", true).get());
		out("cancel", LauncherSocial.cancelRequest("u2").get());
		out("unfriend", LauncherSocial.unfriend("u3").get());
		out("block", LauncherSocial.block("u4").get());
		out("unblock", LauncherSocial.unblock("u5").get());
		out("invisible", LauncherSocial.setInvisible(true).get());
		out("sendMessage", LauncherSocial.sendMessage("u6", "hi   there").get());
		out("markRead", LauncherSocial.markRead("u7").get());
		out("loadConversation", LauncherSocial.loadConversation("u 8").get());
		out("conversation8", GSON.toJson(LauncherSocial.conversation("u 8")));
		out("loadBad", LauncherSocial.loadConversation("bad").get());
		out("partyCreate", LauncherSocial.partyCreate().get());
		out("partyInvite", LauncherSocial.partyInvite("Bob").get());
		out("partyRespond", LauncherSocial.partyRespond("p1", false).get());
		out("partyKick", LauncherSocial.partyKick("u1").get());
		out("partyTransfer", LauncherSocial.partyTransfer("u1").get());
		out("partyChat", LauncherSocial.partyChat("yo").get());
		out("partyEmote", LauncherSocial.partyEmote("wave").get());
		JsonObject sync = new JsonObject();
		sync.addProperty("profile", "p");
		out("partySync", LauncherSocial.partySync(sync).get());
		out("partyUnsync", LauncherSocial.partySync(null).get());
		out("partyLaunch", LauncherSocial.partyLaunch(null, "26.2").get());
		out("partyLeave", LauncherSocial.partyLeave().get());
		Platform.flush();
		party.stream().distinct().forEach(e -> out("partyEventAfter", e));
		out("staffStatus", LauncherSocial.staffPanelStatus());
		call("staffSignOut", () -> {
			LauncherSocial.staffPanelSignOut();
			return "ok";
		});
		LauncherSocial.gameEnded();
		Thread.sleep(500);
		LauncherSocial.shutdown();
		events.clear();
		LauncherSocial.setSession(null);
		Thread.sleep(300);
		Platform.flush();
		events.forEach(e -> out("signedOut", e));
		out("status2", LauncherSocial.status() + " " + LauncherSocial.sessionToken() + " " + snapshot());
	}

	static void socialErrors() throws Exception {
		java.util.List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
		LauncherSocial.addListener(e -> events.add(e.type()));
		int[] refreshes = {0};
		LauncherSocial.setTokenRefresher(expired -> {
			refreshes[0]++;
			return new MinecraftSession("fresh-token-" + refreshes[0], FAR, "r", expired.uuid(), expired.username());
		});
		// an expired token is swapped first, a 403 from Mojang swaps it again; then the server is down
		LauncherSocial.setSession(session(ME, "Alice", 1));
		waitFor(() -> LauncherSocial.status().startsWith("The Velo server is down"));
		out("status", LauncherSocial.status());
		out("refreshes", refreshes[0]);
		waitFor(() -> LauncherSocial.snapshot() != null);
		out("recovered", LauncherSocial.snapshot().seq);
		waitFor(() -> LauncherSocial.status().startsWith("Velo server error"));
		out("status", LauncherSocial.status());
		out("token", LauncherSocial.sessionToken());
		LauncherSocial.shutdown();
		out("offline", Connectivity.offline());
	}

	static void store() throws Exception {
		Field tokenField = LauncherSocial.class.getDeclaredField("token");
		tokenField.setAccessible(true);
		tokenField.set(null, "fake-session-token");
		java.util.List<String> wallet = new java.util.concurrent.CopyOnWriteArrayList<>();
		StoreApi.onWalletChanged(() -> wallet.add(StoreApi.balance() + " " + new java.util.TreeSet<>(StoreApi.owned())));
		StoreApi.onPlusChange(() -> out("plusChanged", StoreApi.isPlusCached()));
		out("connected", StoreApi.connected() + " " + StoreApi.balance() + " " + StoreApi.walletLoaded());
		call("catalog", StoreApi::catalog);
		out("prices", StoreApi.price("a", 1) + " " + StoreApi.price("zz", 1) + " " + StoreApi.fullPrice("a") + " " + StoreApi.fullPrice("b")
				+ " " + StoreApi.rarity("a") + " " + StoreApi.rarity("b"));
		out("cachedCatalog", StoreApi.cachedCatalog());
		call("wallet", StoreApi::wallet);
		out("after", StoreApi.owns("cape_a") + " " + StoreApi.isOwner() + " " + StoreApi.welcomeGift() + " " + StoreApi.welcomeGiftUntil());
		call("buyGift", () -> StoreApi.buy("cape_b"));
		call("buy", () -> StoreApi.buy("cape_c"));
		call("checkout", () -> StoreApi.checkout("coins_1"));
		call("checkoutCode", () -> StoreApi.checkout("coins_1", "AB C"));
		call("partnerCode", () -> StoreApi.partnerCode("x y&z"));
		call("order", () -> StoreApi.order("o/1"));
		call("advent", StoreApi::advent);
		call("openAdvent", StoreApi::openAdvent);
		call("resetAdvent", StoreApi::resetAdvent);
		call("rewards", StoreApi::rewards);
		call("claimLogin", StoreApi::claimLogin);
		call("claimQuest", () -> StoreApi.claimQuest("q1"));
		call("startAd", StoreApi::startAd);
		call("adminLookup", () -> StoreApi.adminLookup("Bob"));
		call("adminCoins", () -> StoreApi.adminCoins("Bob", -5, "n\"ote"));
		call("adminGrantAll", () -> StoreApi.adminGrantAll("Bob"));
		call("adminItem", () -> StoreApi.adminItem("Bob", "cape_a", true));
		call("plusStatus", StoreApi::plusStatus);
		call("plusTrial", StoreApi::plusTrial);
		call("plusCheckout", StoreApi::plusCheckout);
		call("plusYearly", () -> StoreApi.plusCheckout(true));
		call("plusToken", StoreApi::plusToken);
		call("plusAddons", StoreApi::plusAddons);
		call("addonJar", () -> new String(StoreApi.plusAddonJar("26.2")));
		call("addonJarDenied", () -> StoreApi.plusAddonJar("1.8.9"));
		call("reportPlayer", () -> StoreApi.reportPlayer("u", "chat", "why", "dm", true));
		call("staffReports", () -> StoreApi.staffReports("open"));
		call("staffBan", () -> StoreApi.staffResolve("r1", true, 3));
		call("staffDismiss", () -> StoreApi.staffResolve("r2", false, 0));
		call("adminPlus", () -> StoreApi.adminPlus("Bob", 30));
		call("adminPlusForever", () -> StoreApi.adminPlusForever("Bob"));
		call("publicWorlds", StoreApi::publicWorlds);
		call("joinableWorlds", StoreApi::joinableWorlds);
		call("askWorld", () -> StoreApi.askWorld("w1"));
		call("reportWorld", () -> {
			StoreApi.reportWorld("w1", "spam");
			return "ok";
		});
		call("partners", StoreApi::partners);
		call("adminPartners", StoreApi::adminPartners);
		com.google.gson.JsonArray partners = new com.google.gson.JsonArray();
		partners.add(JsonParser.parseString("{\"id\":\"p\",\"name\":null,\"accent\":\"#fff\",\"order\":1}"));
		call("savePartners", () -> StoreApi.saveAdminPartners(partners));
		call("adminAddons", () -> StoreApi.adminAddons("Bob", false));
		call("liveStats", StoreApi::liveStats);
		call("discordStatus", StoreApi::discordStatus);
		call("discordCode", StoreApi::discordCode);
		call("adminCosmetics", StoreApi::adminCosmetics);
		call("updateCosmetic", () -> StoreApi.adminUpdateCosmetic(JsonParser.parseString("{\"id\":\"c\",\"price\":3}").getAsJsonObject(), true));
		call("collection", () -> StoreApi.adminCollection(JsonParser.parseString("{\"id\":\"c\"}").getAsJsonObject()));
		call("bundle", () -> StoreApi.adminBundle(JsonParser.parseString("{\"id\":\"b\"}").getAsJsonObject()));
		call("deleteBundle", () -> StoreApi.adminDeleteBundle("b"));
		call("referral", StoreApi::referral);
		call("redeem", () -> StoreApi.redeemReferral("ABC"));
		StoreApi.savePendingReferral("  GOOD1 ");
		out("pendingOk", StoreApi.redeemPendingReferral());
		StoreApi.savePendingReferral("BUSY");
		out("pendingBusy", StoreApi.redeemPendingReferral());
		out("pendingKept", Files.exists(VeloPaths.config().resolve("pending-referral.txt")));
		StoreApi.savePendingReferral("NOPE");
		out("pendingNope", StoreApi.redeemPendingReferral());
		out("pendingGone", Files.exists(VeloPaths.config().resolve("pending-referral.txt")));
		out("pendingNone", StoreApi.redeemPendingReferral());
		call("gift", () -> StoreApi.gift("cape_a", "Bob", null));
		call("webCode", StoreApi::webCode);
		call("featured", () -> {
			StoreApi.adminFeatured(null);
			return "ok";
		});
		call("e401", StoreApi::plusAddons);
		call("e500", StoreApi::plusAddons);
		call("e200html", StoreApi::plusAddons);
		call("edrop", StoreApi::plusAddons);
		for (String item : new String[] {"cape_a", "wings_b", "aura_c", "cape_z", "pet_d", "wear_e", "x1", "x2", "x3", "x4", "x5", "x6", "x7", "x8"}) {
			StoreApi.toggleWishlist(item);
		}
		StoreApi.toggleWishlist("wings_b");
		out("wish", new java.util.TreeSet<>(StoreApi.wishlist()) + " " + StoreApi.wishlisted("cape_a") + " " + StoreApi.wishlisted("wings_b"));
		Thread.sleep(800);
		// the per-account files, with the one-time hand-over of the global one
		VeloPaths.setAccount(DASHED);
		StoreApi.resetForAccount();
		out("reset", StoreApi.balance() + " " + StoreApi.walletLoaded() + " " + StoreApi.isPlusCached() + " " + new java.util.TreeSet<>(StoreApi.wishlist()));
		call("plusStatus2", StoreApi::plusStatus);
		VeloPaths.setAccount("66666666666666666666666666666666");
		StoreApi.resetForAccount();
		out("second", StoreApi.isPlusCached() + " " + new java.util.TreeSet<>(StoreApi.wishlist()));
		wallet.forEach(w -> out("walletEvent", w));
	}

	static void storeDemo() {
		call("catalog", StoreApi::catalog);
		call("wallet", StoreApi::wallet);
		call("referral", StoreApi::referral);
		call("rewards", StoreApi::rewards);
		call("plus", StoreApi::plusStatus);
		call("advent", StoreApi::advent);
		call("openAdvent", StoreApi::openAdvent);
		call("redeem", () -> StoreApi.redeemReferral("A"));
		call("partners", StoreApi::partners);
		call("news", NewsApi::feed);
		out("cached", NewsApi.cachedFeed());
		out("image", NewsApi.image("0123456789abcdef0123456789abcdef.png") == null);
		out("connected", StoreApi.connected());
	}

	static void news() throws Exception {
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		token.set(null, "fake-session-token");
		out("cachedNone", NewsApi.cachedFeed());
		call("feed", NewsApi::feed);
		call("feedCached", NewsApi::feed);
		out("cached", NewsApi.cachedFeed());
		call("vote", () -> NewsApi.vote("p1", List.of(0, 2)));
		String id = "0123456789abcdef0123456789abcdef.png";
		out("image", new String(NewsApi.image(id)));
		out("imageAgain", new String(NewsApi.image(id)));
		out("imageBad", NewsApi.image("../x.png") == null);
		out("imageMissing", NewsApi.image("ffffffffffffffffffffffffffffffff.jpg") == null);
		out("imageRedirect", new String(NewsApi.image("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.jpg")));
		call("upload", () -> NewsApi.uploadImage("uploaded-bytes".getBytes()));
		JsonObject post = JsonParser.parseString("{\"title\":\"T\",\"blocks\":[],\"x\":null,\"n\":1.5}").getAsJsonObject();
		call("savePost", () -> NewsApi.savePost(post));
		call("deletePost", () -> {
			NewsApi.deletePost("d");
			return "ok";
		});
		call("savePoll", () -> NewsApi.savePoll(post));
		call("deletePoll", () -> {
			NewsApi.deletePoll("d");
			return "ok";
		});
		call("reports", NewsApi::reports);
		call("report", () -> NewsApi.report("r 1"));
		call("reportStatus", () -> {
			NewsApi.reportStatus("r1", "fixed");
			return "ok";
		});
		call("deleteReport", () -> {
			NewsApi.deleteReport("r1");
			return "ok";
		});
		call("myReports", NewsApi::myReports);
		call("questions", NewsApi::reportQuestions);
		call("reply", () -> NewsApi.replyToReport("r1", "ok"));
		call("markRead", () -> {
			NewsApi.markReportRead("r1");
			return "ok";
		});
		call("send", () -> NewsApi.sendReport(post));
		call("sendDenied", () -> NewsApi.sendReport(post));
		call("sendHtml", () -> NewsApi.sendReport(post));
	}

	static void tester() throws Exception {
		call("noToken", TesterApi::me);
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		token.set(null, "fake-session-token");
		call("me", TesterApi::me);
		call("builds", TesterApi::builds);
		call("buildsEmpty", TesterApi::builds);
		call("overview", TesterApi::overview);
		Path dir = Path.of(System.getProperty("user.home"), "work");
		Path target = dir.resolve("dl").resolve("velo.jar");
		call("download", () -> {
			double[] last = {0};
			TesterApi.download("1.0 a", "velo&.jar", 11, target, p -> last[0] = p);
			return Files.readString(target) + " " + last[0];
		});
		call("downloadRedirect", () -> {
			TesterApi.download("redirect", "f", 0, target, null);
			return Files.readString(target);
		});
		call("downloadDenied", () -> {
			TesterApi.download("denied", "f", 0, target, null);
			return "ok";
		});
		JsonObject event = TesterApi.eventOf("launch", "1.0");
		TesterApi.event(event).get();
		call("report", () -> TesterApi.report(event));
		Files.createDirectories(dir);
		Files.writeString(dir.resolve("shot 1.png"), "picture");
		call("attach", () -> {
			TesterApi.attach("r 1", dir.resolve("shot 1.png"));
			return "ok";
		});
		call("attachMissing", () -> {
			TesterApi.attach("r1", dir.resolve("nope.png"));
			return "ok";
		});
		call("reports", TesterApi::reports);
		call("myReports", () -> TesterApi.myReports(false));
		call("myReportsRead", () -> TesterApi.myReports(true));
		call("openIssues", TesterApi::openIssues);
		call("meToo", () -> {
			TesterApi.meToo("VELO-1", "1.0");
			return "ok";
		});
		call("reply", () -> {
			TesterApi.reply("r1", "text");
			return "ok";
		});
		call("status", () -> {
			TesterApi.reportStatus("r1", "fixed");
			return "ok";
		});
		call("reportFile", () -> {
			TesterApi.reportFile("r1", "log.txt", dir.resolve("rf").resolve("log.txt"));
			return Files.readString(dir.resolve("rf").resolve("log.txt"));
		});
		call("denied", TesterApi::me);
		call("htmlError", TesterApi::me);
	}

	static net.veloclient.launcher.instance.Instance instance(String id) {
		return InstanceStore.loadAll().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
	}

	static void party() throws Exception {
		var mine = instance("mine");
		call("build", () -> PartyModSync.buildSync(instance("leader"), s -> out("status", s)));
		JsonObject sync = JsonParser.parseString(Files.readString(Path.of(System.getProperty("user.home"), "sync.json"))).getAsJsonObject();
		out("synced", PartyModSync.isSynced(mine) + " " + PartyModSync.appliedSyncTime(mine));
		call("apply", () -> PartyModSync.apply(mine, sync, "Leader <1>", s -> out("status", s)));
		out("synced", PartyModSync.isSynced(mine) + " " + PartyModSync.appliedSyncTime(mine) + " "
				+ PartyModSync.syncedInstances().stream().map(i -> i.id() + " " + i.mcVersion()).toList());
		tree("applied", "mine");
		call("applyAgain", () -> PartyModSync.apply(instance("mine"), sync, "Leader <1>", s -> out("status", s)));
		call("restore", () -> {
			PartyModSync.restore(instance("mine"), s -> out("status", s));
			return instance("mine").mcVersion();
		});
		tree("restored", "mine");
		JsonObject odd = JsonParser.parseString("{\"mcVersion\":\"9.9\",\"mods\":[]}").getAsJsonObject();
		call("unsupported", () -> PartyModSync.apply(instance("mine"), odd, "L", s -> out("status", s)));
		tree("unsupported", "mine");
		call("restore2", () -> {
			PartyModSync.restore(instance("mine"), s -> out("status", s));
			PartyModSync.restore(instance("mine"), s -> out("status", s));
			return "ok";
		});
	}

	/** ClientImport's Modrinth lookups (identify, the bulk "update" lookup, library checks) and what an import installs. */
	static void clientImport() throws Exception {
		Path home = Path.of(System.getProperty("user.home"));
		Path ext = home.resolve("ext");
		var source = new net.veloclient.launcher.data.ClientImport.Source("Other launchers", "Gate", ext, ext.resolve("mods"), "1.20.1", "forge", null, null);
		List<Path> jars;
		try (var files = Files.list(ext.resolve("mods"))) {
			jars = files.sorted().toList();
		}
		var identified = net.veloclient.launcher.data.ClientImport.identify(jars);
		jars.forEach(j -> out("identify", j.getFileName() + " " + (identified.get(j) == null ? "null" : identified.get(j).id() + " " + identified.get(j).title())));
		String result = net.veloclient.launcher.data.ClientImport.importInto(source,
				new net.veloclient.launcher.data.ClientImport.Options(false, false, true, false, false, false, false), "mine", "1.21.11", line -> out("progress", line), f -> { });
		out("result", result);
		tree("imported", "mine");
	}

	static void tree(String name, String id) throws Exception {
		Path root = VeloPaths.root().resolve("instances").resolve(id);
		try (var files = Files.walk(root)) {
			out(name, files.filter(Files::isRegularFile).map(p -> root.relativize(p).toString()).sorted().toList());
		}
	}

	static void relaunch() throws Exception {
		java.util.List<String> launched = new java.util.concurrent.CopyOnWriteArrayList<>();
		Path home = Path.of(System.getProperty("user.home"));
		Files.copy(home.resolve("mod-fix.json"), VeloPaths.config().resolve("pending-mod-fix.json"));
		ModFixRelaunch.start((i, server) -> launched.add("fix " + i.id() + " " + server),
				(title, text) -> launched.add("message " + title + " | " + text));
		waitFor(() -> launched.size() >= 2);
		launched.forEach(l -> out("launched", l));
		launched.clear();
		tree("fixed", "mine");
		Files.copy(home.resolve("world.json"), VeloPaths.config().resolve("pending-world-join.json"));
		WorldRelaunch.start(i -> launched.add("world " + i.name() + " " + i.mcVersion()),
				(title, text) -> launched.add("message " + title + " | " + text));
		waitFor(() -> launched.size() >= 2);
		launched.forEach(l -> out("launched", l));
		var world = InstanceStore.loadAll().stream().filter(i -> i.name().startsWith("World:")).findFirst().orElseThrow();
		tree("worldProfile", world.id());
		out("note", Files.readString(VeloPaths.config().resolve("pending-world-join.json")));
	}

	static String ping(ServerPinger.PingResult r) {
		return r.motd() + " " + MotdText.plainText(r.motd()) + " " + r.onlinePlayers() + "/" + r.maxPlayers() + " " + r.versionName() + " "
				+ r.faviconPngBase64();
	}

	static void ping() {
		for (String target : new String[] {"localhost:25601", "localhost:25602", "localhost:25603", "localhost:25604", "velo.test:25565",
				"srv.velo.test:25565", "other.velo.test:25565", "nowhere.invalid:25601", "localhost:25699"}) {
			String[] p = target.split(":");
			call(target, () -> ping(ServerPinger.ping(p[0], Integer.parseInt(p[1]))));
		}
	}

	static void motd(String file) throws Exception {
		for (String line : Files.readAllLines(Path.of(file))) {
			call("motd", () -> {
				List<MotdText.Segment> s = MotdText.parse(line.isEmpty() ? null : JsonParser.parseString(line));
				return s + " | " + MotdText.plainText(s);
			});
		}
	}

	static Object reflect(Class<?> type, String name, Class<?>[] types, Object... args) throws Exception {
		Method m = type.getDeclaredMethod(name, types);
		m.setAccessible(true);
		return m.invoke(null, args);
	}

	static void misc() throws Exception {
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		token.set(null, "fake-session-token");
		call("look", () -> reflect(Class.forName("net.veloclient.launcher.ui.glass.PartyLobby"), "look", new Class<?>[] {String.class}, ME));
		call("lookNone", () -> reflect(Class.forName("net.veloclient.launcher.ui.glass.PartyLobby"), "look", new Class<?>[] {String.class}, "x"));
		Path dir = Path.of(System.getProperty("user.home"), "work");
		Files.createDirectories(dir);
		Path mp4 = Files.writeString(dir.resolve("clip.share.mp4"), "mp4-bytes");
		Path jpg = Files.writeString(dir.resolve("clip.jpg"), "jpg-bytes");
		var http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(15)).build();
		Map<String, String> meta = new java.util.LinkedHashMap<>();
		meta.put("seconds", String.valueOf(12.5));
		meta.put("width", "1280");
		meta.put("trigger", "key k&=1");
		call("upload", () -> ClipTools.upload(http, "https://api.velo-client.com", "fake-session-token", mp4, jpg, meta));
		call("uploadDenied", () -> {
			try {
				return ClipTools.upload(http, "https://api.velo-client.com", "fake-session-token", mp4, null, meta);
			} catch (java.io.IOException e) {
				return "refused " + e.getMessage();
			}
		});
		call("clipReport", () -> {
			ClipTools.report(http, "https://api.velo-client.com", null, "abc", "nsfw", "line\n\"two\"");
			return "ok";
		});
		out("shareId", ClipTools.shareId("https://velo-client.com/c/AbC123xyz9") + " " + ClipTools.shareId("https://velo-client.com/c/short")
				+ " " + ClipTools.shareId("velo-client.com/c/AbC123xyz99"));
		var sharing = Class.forName("net.veloclient.launcher.media.ClipSharing");
		Path clip = dir.resolve("clip.mp4");
		var shared = new ClipTools.Shared("id1", "https://velo-client.com/c/AbC123xyz9", 5);
		reflect(sharing, "remember", new Class<?>[] {Path.class, String.class, ClipTools.Shared.class}, clip, "clip", shared);
		out("sidecar", Files.readString(dir.resolve("clip.json")));
		JsonObject m = JsonParser.parseString(Files.readString(dir.resolve("clip.json"))).getAsJsonObject();
		out("sharedUrl", net.veloclient.launcher.media.ClipSharing.sharedUrl(m));
		m.addProperty("shareExpires", FAR);
		out("sharedUrl2", net.veloclient.launcher.media.ClipSharing.sharedUrl(m));
		var remote = net.veloclient.launcher.sandbox.RemoteSkins.class;
		call("remoteSkin", () -> {
			byte[][] s = net.veloclient.launcher.sandbox.RemoteSkins.fetch("33333333-3333-3333-3333-333333333333");
			return s == null ? "none" : new String(s[0]) + " " + s[1][0];
		});
		call("remoteNone", () -> net.veloclient.launcher.sandbox.RemoteSkins.fetch("44444444444444444444444444444444"));
		// the requests LauncherApp / DiscoverView build inline (copied from there: UI code can't be driven here)
		String base = LauncherSocial.baseUrl();
		var plain = java.net.http.HttpClient.newHttpClient();
		out("item", plain.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/v1/cosmetics/item?id="
				+ java.net.URLEncoder.encode("cape_a b&c", java.nio.charset.StandardCharsets.UTF_8))).build(),
				java.net.http.HttpResponse.BodyHandlers.ofString()).body());
		out("itemPlain", plain.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/v1/cosmetics/item?id=" + "cape_x")).build(),
				java.net.http.HttpResponse.BodyHandlers.ofString()).body());
		out("file", new String(plain.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/v1/cosmetics/file/" + "abc123")).build(),
				java.net.http.HttpResponse.BodyHandlers.ofByteArray()).body()));
	}

	static void coop() throws Exception {
		Class<?> coop = Class.forName("net.veloclient.launcher.sandbox.Coop");
		java.util.function.BiFunction<Object, String, Object> run = (o, name) -> {
			try {
				Method m = coop.getDeclaredMethod(name);
				m.setAccessible(true);
				return m.invoke(o);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		};
		Object host = reflect(coop, "host", new Class<?>[] {String.class}, "fake-party-token");
		Thread.sleep(800);
		out("hostGot", run.apply(host, "drain"));
		Method send = coop.getDeclaredMethod("send", JsonObject.class);
		send.setAccessible(true);
		send.invoke(host, JsonParser.parseString("{\"t\":\"hello\",\"n\":null}").getAsJsonObject());
		Thread.sleep(500);
		run.apply(host, "close");
		Object guest = reflect(coop, "join", new Class<?>[] {String.class}, "fake-party-token");
		Thread.sleep(500);
		out("guestGot", run.apply(guest, "drain"));
		send.invoke(guest, JsonParser.parseString("{\"t\":\"key\"}").getAsJsonObject());
		Thread.sleep(500);
		run.apply(guest, "close");
		try {
			reflect(coop, "join", new Class<?>[] {String.class}, "badtoken");
		} catch (java.lang.reflect.InvocationTargetException e) {
			out("joinRefused", e.getCause().getMessage());
		}
	}

	static void services() throws Exception {
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		out("token0", LauncherSocial.sessionToken() + " " + StoreApi.balance() + " " + StoreApi.walletLoaded());
		token.set(null, "fake-session-token");
		call("wallet", StoreApi::wallet);
		out("view", LauncherSocial.sessionToken() + " " + StoreApi.owns("cape_a") + " " + StoreApi.owns("x") + " "
				+ new java.util.TreeSet<>(StoreApi.owned()) + " " + StoreApi.balance() + " " + StoreApi.walletLoaded() + " " + StoreApi.isOwner());
		call("buy", () -> {
			StoreApi.buy("cape_b");
			return "ok";
		});
		call("buyRefused", () -> {
			StoreApi.buy("cape_c");
			return "ok";
		});
		SkinHeads.update(DASHED, "PNG-uploaded".getBytes());
		out("head", new String(SkinHeads.skin(DASHED).get()));
		out("baseUrl", LauncherSocial.baseUrl());
		call("plusStatus", StoreApi::plusStatus);
		call("plusToken", StoreApi::plusToken);
		call("plusAddons", StoreApi::plusAddons);
		call("addonJar", () -> new String(StoreApi.plusAddonJar("26.2")));
		call("builds", TesterApi::builds);
		Path target = Path.of(System.getProperty("user.home"), "work", "tester.jar");
		call("download", () -> {
			double[] last = {0};
			TesterApi.download("1.0", "t.jar", 5, target, p -> last[0] = p);
			return Files.readString(target) + " " + last[0];
		});
		call("report", () -> NewsApi.sendReport(JsonParser.parseString("{\"kind\":\"bug\"}").getAsJsonObject()));
		LauncherSocial.gameEnded();
		Thread.sleep(500);
	}

	static void share() throws Exception {
		Path dir = Path.of(System.getProperty("user.home"), "clips");
		JsonObject meta = JsonParser.parseString("{\"seconds\":1.5,\"width\":320,\"height\":240,\"fps\":30,\"trigger\":\"hot key\"}").getAsJsonObject();
		share("signedOut", dir.resolve("a.mp4"), meta, -1, -1);
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		token.set(null, "fake-session-token");
		share("whole", dir.resolve("a.mp4"), meta, -1, -1);
		out("sidecar", Files.readString(dir.resolve("a.json")));
		share("trimmed", dir.resolve("b.mp4"), meta, 0.2, 1.0);
		out("trimmedSidecar", Files.exists(dir.resolve("b.json")));
		share("refused", dir.resolve("b.mp4"), null, -1, -1);
		share("missing", dir.resolve("nope.mp4"), null, 0.1, 0.5);
		try (var left = Files.list(dir.resolve(".share"))) {
			out("left", left.count());
		}
	}

	static void share(String name, Path clip, JsonObject meta, double from, double to) throws Exception {
		var done = new java.util.concurrent.CountDownLatch(1);
		net.veloclient.launcher.media.ClipSharing.share(clip, meta, from, to,
				p -> out(name, p.startsWith("Couldn't share: FFmpeg failed") ? "Couldn't share: FFmpeg failed" : p), s -> {
					out(name + "Done", s == null ? "none" : s.id() + " " + s.url() + " " + s.expiresAt());
					done.countDown();
				});
		done.await();
	}

	static void baseurl() throws Exception {
		Path file = VeloPaths.config().resolve("network.json");
		out("default", LauncherSocial.baseUrl());
		for (String text : new String[] {"{\"serverUrl\":\"https://velo.test/\"}", "{\"serverUrl\":\" https://client.asteriasmp.net/ \"}",
				"{\"serverUrl\":\"\"}", "{\"serverUrl\":null}", "{}", "broken", "{\"serverUrl\":\"http://localhost:8787//\"}"}) {
			Files.writeString(file, text);
			out(text, LauncherSocial.baseUrl());
		}
		System.setProperty("velo.serverUrl", "http://localhost:1//");
		out("property", LauncherSocial.baseUrl());
	}
}

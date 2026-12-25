package net.veloclient.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.veloclient.server.store.CosmeticsService;
import net.veloclient.server.store.StoreConfig;
import net.veloclient.server.store.StoreDatabase;
import net.veloclient.server.store.StoreService;
import net.veloclient.server.store.TebexCheckout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** /v1/assets: public art to anyone, cosmetic art by ownership / what's worn online, a watermarked still for the rest. */
class AssetRoutesTest {

	private static final String ME = "0123456789abcdef0123456789abcdef";
	private static final String OTHER = "fedcba9876543210fedcba9876543210";

	@TempDir
	Path dir;
	private HttpServer server;
	private StoreService store;
	private SessionRegistry registry;
	private Map<String, String> sha;
	private final HttpClient http = HttpClient.newHttpClient();

	@BeforeEach
	void setUp() throws Exception {
		CosmeticsService cosmetics = new CosmeticsService(dir);
		cosmetics.seedFromClasspath("/cosmetics-seed/", Map.of());
		cosmetics.seedAssets("/cosmetics-seed/");
		StoreDatabase db = new StoreDatabase(dir.resolve("store.db"));
		store = new StoreService(StoreConfig.load(dir), db, new TebexCheckout(null, null), Set.of(), null, null, q -> new String[] {q, "P"});
		store.setCosmetics(cosmetics);
		registry = new SessionRegistry();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		AssetRoutes.register(server, registry, store, null, cosmetics);
		server.start();
		sha = new java.util.HashMap<>();
		try (InputStream in = AssetRoutesTest.class.getResourceAsStream("/cosmetics-seed/assets/index.json")) {
			for (var f : JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("files")) {
				JsonObject o = f.getAsJsonObject();
				sha.put(o.get("path").getAsString(), o.get("sha256").getAsString());
			}
		}
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	private HttpResponse<byte[]> get(String sha256, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/assets/file/" + sha256));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
	}

	private static String hash(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	@Test
	void publicArtNeedsNoSession() throws Exception {
		String title = sha.get("textures/gui/title/pano_glow.png");
		var response = get(title, null);
		assertEquals(200, response.statusCode());
		assertEquals(title, hash(response.body()));
	}

	@Test
	void cosmeticArtNeedsASession() throws Exception {
		assertEquals(401, get(sha.get("textures/cosmetics/wings/phoenix.png"), null).statusCode());
		assertEquals(401, get(sha.get("textures/cosmetics/wings/phoenix.png"), "not-a-token").statusCode());
	}

	@Test
	void notOwnedGetsASmallWatermarkedStillThenTheFileOnceOwned() throws Exception {
		String token = registry.createSession(ME, "Me", SessionRegistry.KIND_GAME);
		String texture = sha.get("textures/cosmetics/wings/phoenix.png");
		var preview = get(texture, token);
		assertEquals(200, preview.statusCode());
		assertEquals("1", preview.headers().firstValue("X-Velo-Preview").orElse(null));
		assertNotEquals(texture, hash(preview.body()));
		var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(preview.body()));
		assertTrue(image.getWidth() <= 128 && image.getHeight() <= 128, "a small still, not the art");

		assertTrue(store.grantSystem(ME, "Me", "wings_phoenix", "test"));
		var full = get(texture, token);
		assertEquals(200, full.statusCode());
		assertTrue(full.headers().firstValue("X-Velo-Preview").isEmpty());
		assertEquals(texture, hash(full.body()));
	}

	@Test
	void modelsOfItemsNotOnSaleAreRefused() throws Exception {
		String token = registry.createSession(ME, "Me", SessionRegistry.KIND_GAME);
		// pets are "testing" (not in the Store): no model for non-owners
		assertEquals(403, get(sha.get("pets/owl.json.gz"), token).statusCode());
	}

	@Test
	void whatSomeoneOnlineWearsLoadsForEveryone() throws Exception {
		String mine = registry.createSession(ME, "Me", SessionRegistry.KIND_GAME);
		String theirs = registry.createSession(OTHER, "Other", SessionRegistry.KIND_GAME);
		registry.heartbeat(theirs, null, null, "raven");
		String texture = sha.get("textures/cosmetics/wings/raven.png"); // an image: else the watermarked still
		Thread.sleep(5100); // the worn list is recomputed every 5 s
		var response = get(texture, mine);
		assertEquals(200, response.statusCode());
		assertEquals(texture, hash(response.body()));
	}
}

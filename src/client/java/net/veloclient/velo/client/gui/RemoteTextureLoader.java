package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Downloads a PNG/JPEG from an arbitrary URL and registers it as a real
 * Minecraft texture, for in-game screens that need to show remote images
 * (schematic thumbnails in {@link SchematicsScreen}'s "Browse online" tab -
 * the same shape as the launcher's {@code RemoteIconLoader}, just producing
 * a Minecraft {@link Identifier} instead of a JavaFX {@code Image}).
 *
 * <p>{@link NativeImage#read} decodes via stb_image, which handles both PNG
 * and JPEG - same decoder {@link net.veloclient.velo.client.cosmetics.CapeManager}
 * already relies on for bundled cape textures, just fed network bytes
 * instead of a local/zip file here.
 */
public final class RemoteTextureLoader {
	private static final int MAX_BYTES = 8 << 20;


	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static final Map<String, Identifier> CACHE = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> FAILED = new ConcurrentHashMap<>();
	private static final java.util.concurrent.ExecutorService DOWNLOADS = Executors.newVirtualThreadPerTaskExecutor();
	private static long noScreenSince = -1;

	private RemoteTextureLoader() {
	}

	/**
	 * Thumbnails are only shown on menu screens; each is a full-size decoded image (several MB of
	 * native memory plus its GPU copy). Once no screen has been open for 30 s they're all released
	 * - screens ask for them again when reopened. Called every client tick.
	 */
	public static void tick(MinecraftClient client) {
		if (net.veloclient.velo.client.util.ClientCompat.currentScreen() != null || CACHE.isEmpty()) {
			noScreenSince = -1;
			return;
		}
		long now = System.nanoTime();
		if (noScreenSince < 0) {
			noScreenSince = now;
		} else if (now - noScreenSince > 30_000_000_000L) {
			releaseAll(client);
		}
	}

	/** Frees every downloaded thumbnail now (they're fetched again when a screen asks). Render thread. */
	public static void releaseAll(MinecraftClient client) {
		for (Identifier id : CACHE.values()) {
			client.getTextureManager().destroyTexture(id);
		}
		CACHE.clear();
		noScreenSince = -1;
	}

	/** @param onLoaded called on the render thread once the texture is registered; never called if the URL is blank, already known to fail, or the fetch/decode fails. */
	public static void load(String url, Consumer<Identifier> onLoaded) {
		if (url == null || url.isBlank() || FAILED.containsKey(url)) {
			return;
		}
		Identifier cached = CACHE.get(url);
		if (cached != null) {
			onLoaded.accept(cached);
			return;
		}
		DOWNLOADS.submit(() -> {
			try {
				HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build();
				HttpResponse<java.io.InputStream> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
				byte[] body;
				try (java.io.InputStream in = response.body()) {
					body = in.readNBytes(MAX_BYTES + 1);   // a picture, not whatever the other end feels like sending
				}
				if (response.statusCode() >= 400 || body.length > MAX_BYTES) {
					FAILED.put(url, true);
					return;
				}
				NativeImage image = NativeImage.read(new ByteArrayInputStream(body));
				Identifier identifier = Identifier.of("velo-client", "remote/" + Integer.toHexString(url.hashCode()));
				MinecraftClient.getInstance().execute(() -> {
					MinecraftClient.getInstance().getTextureManager().registerTexture(identifier, new NativeImageBackedTexture(() -> url, image));
					CACHE.put(url, identifier);
					onLoaded.accept(identifier);
				});
			} catch (Exception e) {
				FAILED.put(url, true);
			}
		});
	}

	/**
	 * Registers PNG bytes made on this machine (e.g. a schematic preview just rendered for upload)
	 * under {@code key}, replacing any earlier texture with that key. Released like the downloads.
	 */
	public static void fromBytes(String key, byte[] png, Consumer<Identifier> onLoaded) {
		fromBytes(key, png, true, onLoaded);
	}

	/**
	 * Like {@link #fromBytes(String, byte[], Consumer)}; {@code releasable = false} keeps the texture out of the
	 * 30-second release for textures drawn in the world (World Notes pictures) - the caller frees it.
	 */
	public static void fromBytes(String key, byte[] png, boolean releasable, Consumer<Identifier> onLoaded) {
		DOWNLOADS.submit(() -> {
			try {
				NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
				Identifier identifier = Identifier.of("velo-client", "local/" + Integer.toHexString(key.hashCode()));
				MinecraftClient.getInstance().execute(() -> {
					MinecraftClient.getInstance().getTextureManager().registerTexture(identifier, new NativeImageBackedTexture(() -> key, image));
					if (releasable) {
						CACHE.put("local:" + key, identifier);
					}
					onLoaded.accept(identifier);
				});
			} catch (Exception ignored) {
				// No preview then.
			}
		});
	}
}

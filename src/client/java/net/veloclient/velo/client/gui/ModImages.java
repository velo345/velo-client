package net.veloclient.velo.client.gui;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.mods.ModStats;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipFile;

/**
 * Pictures for the mod screen: a mod's icon (from the loaded mod, its jar, or Modrinth) and Modrinth's pictures. Decoded
 * off the render thread to about the size they are drawn at - Minecraft samples GUI textures without smoothing, so a
 * 500 px icon drawn at 70 px came out ragged. WebP, which Modrinth uses for most icons and Minecraft cannot read, goes
 * through TwelveMonkeys' decoder.
 */
public final class ModImages {

	public record Picture(Identifier id, int width, int height) {
	}

	/** Hosts pictures in mod descriptions may come from: anything else would hand the player's address to a stranger. */
	private static final Set<String> HOSTS = Set.of("cdn.modrinth.com", "i.imgur.com", "raw.githubusercontent.com", "github.com",
			"user-images.githubusercontent.com", "camo.githubusercontent.com");
	private static final int MOST_BYTES = 12 * 1024 * 1024;
	private static final long MOST_PIXELS = 40_000_000L;

	private static final Map<String, Picture> DONE = new ConcurrentHashMap<>();
	private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();
	private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
	private static final Semaphore AT_ONCE = new Semaphore(3);
	private static HttpClient http;
	private static int counter;
	/** Goes up whenever a picture arrives: layouts that depend on picture sizes are redone then. */
	private static volatile int arrived;

	private ModImages() {
	}

	private interface Source {
		byte[] read() throws Exception;
	}

	public static int arrived() {
		return arrived;
	}

	public static boolean allowed(String url) {
		try {
			URI uri = URI.create(url);
			return "https".equals(uri.getScheme()) && uri.getHost() != null && HOSTS.contains(uri.getHost());
		} catch (Exception e) {
			return false;
		}
	}

	/**
	 * A mod's icon, about {@code pixels} screen pixels wide; null while it loads or when it has none.
	 * {@code jar}: its file, for mods the running game has not loaded (switched off, or another profile's).
	 */
	public static Picture icon(String id, Path jar, int pixels) {
		String key = "icon:" + id + "@" + pixels;
		Picture local = load(key, pixels, () -> localIcon(id, jar));
		if (local != null || !FAILED.contains(key)) {
			return local;
		}
		ModStats.Info info = ModStats.of(id);
		return info == null || info.iconUrl().isEmpty() ? null : url(info.iconUrl(), pixels);
	}

	/** A picture from the web, at most {@code pixels} on its longer side; null while it loads or when it can't be had. */
	public static Picture url(String url, int pixels) {
		if (url == null || !allowed(url)) {
			return null;
		}
		return load("web:" + url + "@" + pixels, pixels, () -> fetch(url));
	}

	/** Frees the web pictures (galleries are large); icons stay. Render thread. */
	public static void forgetPictures() {
		DONE.entrySet().removeIf(e -> {
			if (!e.getKey().startsWith("web:")) {
				return false;
			}
			MinecraftClient.getInstance().getTextureManager().destroyTexture(e.getValue().id());
			ASKED.remove(e.getKey());
			return true;
		});
	}

	/** The picture inside the box, as large as it fits, centred. */
	public static void draw(DrawContext context, Picture picture, int x, int y, int width, int height) {
		double scale = Math.min(width / (double) picture.width(), height / (double) picture.height());
		int w = Math.max(1, (int) Math.round(picture.width() * scale));
		int h = Math.max(1, (int) Math.round(picture.height() * scale));
		context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, picture.id(), x + (width - w) / 2, y + (height - h) / 2, 0f, 0f,
				w, h, picture.width(), picture.height(), picture.width(), picture.height());
	}

	private static Picture load(String key, int pixels, Source source) {
		Picture done = DONE.get(key);
		if (done != null || !ASKED.add(key)) {
			return done;
		}
		Thread.ofVirtual().start(() -> {
			try {
				AT_ONCE.acquire();
				BufferedImage image;
				try {
					byte[] bytes = source.read();
					if (bytes == null) {
						FAILED.add(key);
						return;
					}
					image = shrink(decode(bytes), pixels);
				} finally {
					AT_ONCE.release();
				}
				NativeImage nativeImage = toNative(image);
				MinecraftClient.getInstance().execute(() -> {
					Identifier id = Identifier.of("velo-client", "mod_picture/" + counter++);
					MinecraftClient.getInstance().getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> key, nativeImage));
					DONE.put(key, new Picture(id, nativeImage.getWidth(), nativeImage.getHeight()));
					arrived++;
				});
			} catch (Throwable e) {
				FAILED.add(key);
			}
		});
		return null;
	}

	private static byte[] localIcon(String id, Path jar) throws Exception {
		FabricLoader loader = FabricLoader.getInstance();
		ModContainer mod = loader.getModContainer(id).orElse(null);
		// a part of a bigger mod (a Fabric API module) shows that mod's icon
		for (ModContainer at = mod; at != null; at = at.getContainingMod().orElse(null)) {
			String path = at.getMetadata().getIconPath(128).orElse(null);
			Path file = path == null ? null : at.findPath(path).orElse(null);
			if (file != null && Files.isRegularFile(file)) {
				return Files.readAllBytes(file);
			}
		}
		if (jar != null) {
			byte[] inside = jarIcon(jar);
			if (inside != null) {
				return inside;
			}
		}
		// Fabric Loader and Velo's own addon carry none: their family's icon
		String family = id.equals("fabricloader") ? "fabric-api" : id.startsWith("velo-") ? "velo-client" : null;
		return family == null || family.equals(id) ? null : localIcon(family, null);
	}

	private static byte[] jarIcon(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			var info = zip.getEntry("fabric.mod.json");
			if (info == null) {
				return null;
			}
			com.google.gson.JsonElement icon;
			try (InputStream in = zip.getInputStream(info)) {
				icon = com.google.gson.JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().get("icon");
			}
			if (icon == null) {
				return null;
			}
			String path = icon.isJsonObject() ? icon.getAsJsonObject().entrySet().iterator().next().getValue().getAsString() : icon.getAsString();
			while (path.startsWith("./") || path.startsWith("/")) {
				path = path.substring(path.indexOf('/') + 1);
			}
			var entry = zip.getEntry(path);
			if (entry == null || entry.getSize() > MOST_BYTES) {
				return null;
			}
			try (InputStream in = zip.getInputStream(entry)) {
				return in.readAllBytes();
			}
		} catch (Exception e) {
			return null;
		}
	}

	private static byte[] fetch(String url) throws Exception {
		synchronized (ModImages.class) {
			if (http == null) {
				http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
			}
		}
		HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
				.header("User-Agent", "VeloClient (velo-client.com)").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
		try (InputStream in = response.body()) {
			if (response.statusCode() != 200) {
				return null;
			}
			byte[] bytes = in.readNBytes(MOST_BYTES + 1);
			return bytes.length > MOST_BYTES ? null : bytes;
		}
	}

	private static BufferedImage decode(byte[] bytes) throws IOException {
		boolean webp = bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' && bytes[8] == 'W'
				&& bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
		try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
			ImageReader reader;
			if (webp) {
				reader = new com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi().createReaderInstance(null);
			} else {
				var readers = ImageIO.getImageReaders(in);
				if (!readers.hasNext()) {
					throw new IOException("Not a picture");
				}
				reader = readers.next();
			}
			try {
				reader.setInput(in);
				if ((long) reader.getWidth(0) * reader.getHeight(0) > MOST_PIXELS) {
					throw new IOException("Picture too big");
				}
				return reader.read(0);
			} finally {
				reader.dispose();
			}
		}
	}

	/** Halved step by step and then to size: one big bilinear step skips most pixels. */
	private static BufferedImage shrink(BufferedImage image, int pixels) {
		int longer = Math.max(image.getWidth(), image.getHeight());
		if (longer <= pixels) {
			return image;
		}
		List<Integer> steps = new ArrayList<>();
		for (int side = longer / 2; side > pixels; side /= 2) {
			steps.add(side);
		}
		steps.add(pixels);
		BufferedImage out = image;
		for (int side : steps) {
			double scale = side / (double) Math.max(out.getWidth(), out.getHeight());
			BufferedImage next = new BufferedImage(Math.max(1, (int) Math.round(out.getWidth() * scale)),
					Math.max(1, (int) Math.round(out.getHeight() * scale)), BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = next.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(out, 0, 0, next.getWidth(), next.getHeight(), null);
			g.dispose();
			out = next;
		}
		return out;
	}

	private static NativeImage toNative(BufferedImage image) {
		int w = image.getWidth();
		int h = image.getHeight();
		int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
		NativeImage out = new NativeImage(w, h, false);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				out.setColorArgb(x, y, argb[y * w + x]);
			}
		}
		return out;
	}
}

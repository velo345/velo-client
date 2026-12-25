package net.veloclient.legacy.menu;

import net.minecraft.client.render.texture.DynamicTexture;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.legacy.cosmetics.LegacyCatalog;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The Store's preview pictures (PNG in the cosmetics file cache), decoded off the render thread. */
final class StoreThumbs {

	static final class Thumb {
		private volatile BufferedImage image;
		private boolean loading;
		private DynamicTexture texture;
		int width;
		int height;

		int glId() {
			return texture.getGlId();
		}
	}

	private static final Map<String, Thumb> THUMBS = new ConcurrentHashMap<>();
	private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "velo-store-thumbs");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private StoreThumbs() {
	}

	/** Render thread: the picture for a file hash, or null while it downloads and decodes. */
	static Thumb get(String sha) {
		if (sha == null) {
			return null;
		}
		Thumb thumb = THUMBS.computeIfAbsent(sha, k -> new Thumb());
		if (thumb.texture != null) {
			return thumb;
		}
		BufferedImage image = thumb.image;
		if (image != null) {
			thumb.width = image.getWidth();
			thumb.height = image.getHeight();
			thumb.texture = new DynamicTexture(image);
			thumb.image = null;
			return thumb;
		}
		Path file = thumb.loading ? null : LegacyCatalog.file(sha);
		if (file != null) {
			thumb.loading = true;
			LOADER.execute(() -> {
				try (java.io.InputStream in = Files.newInputStream(file)) {
					thumb.image = ImageIO.read(in);
				} catch (Exception e) {
					VeloLegacy.LOGGER.debug("Velo Store: preview {} unreadable", sha, e);
				}
			});
		}
		return null;
	}
}

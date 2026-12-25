package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.schematics.SchematicRaster;
import net.veloclient.velo.client.schematics.SchematicVoxels;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Preview pictures of schematic files: read and drawn on a background thread, one after another, only for what is on
 * screen; kept until the file changes. The render thread only uploads finished pictures (a few per frame).
 */
public final class SchematicPreviews {

	/** Thumbnails kept on the GPU. */
	private static final int KEEP = 96;

	/** One file. Everything but the volatile fields belongs to the render thread. */
	public static final class Entry {
		final Path file;
		final String stamp;
		private volatile Info info;
		private volatile boolean failed;
		private volatile NativeImage ready;
		private volatile boolean busy;
		private Identifier texture;
		private int textureWidth;
		private int textureHeight;
		private int wantedWidth;
		private int wantedHeight;

		private Entry(Path file, String stamp) {
			this.file = file;
			this.stamp = stamp;
		}

		/** Size, block count and materials once read, else null. */
		public Info info() {
			return info;
		}

		public boolean failed() {
			return failed;
		}
	}

	public record Info(int width, int height, int depth, int blocks, java.util.List<java.util.Map.Entry<String, Integer>> materials) {
		public String summary() {
			return width + " x " + height + " x " + depth + "  \u00b7  " + String.format(java.util.Locale.ROOT, "%,d", blocks) + " blocks";
		}
	}

	private static final Map<Path, Entry> ENTRIES = new LinkedHashMap<>(64, 0.75f, true);
	private static final ExecutorService THUMBNAILS = worker("velo-schematic-previews", Thread.MIN_PRIORITY);
	private static int textures;
	private static long uploadFrame;
	private static int uploads;

	private SchematicPreviews() {
	}

	static ExecutorService worker(String name, int priority) {
		return Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, name);
			thread.setDaemon(true);
			thread.setPriority(priority);
			return thread;
		});
	}

	/** The entry for a file as it is now (stats the file: call when laying out, not every frame). */
	public static Entry of(Path file) {
		String stamp;
		try {
			stamp = Files.getLastModifiedTime(file).toMillis() + "/" + Files.size(file);
		} catch (IOException e) {
			stamp = "";
		}
		Entry entry = ENTRIES.get(file);
		if (entry == null || !entry.stamp.equals(stamp)) {
			if (entry != null) {
				release(entry);
			}
			entry = new Entry(file, stamp);
			ENTRIES.put(file, entry);
			Iterator<Entry> oldest = ENTRIES.values().iterator();
			while (ENTRIES.size() > KEEP && oldest.hasNext()) {
				release(oldest.next());
				oldest.remove();
			}
		}
		return entry;
	}

	private static void release(Entry entry) {
		if (entry.texture != null) {
			MinecraftClient.getInstance().getTextureManager().destroyTexture(entry.texture);
			entry.texture = null;
		}
		NativeImage ready = entry.ready;
		entry.ready = null;
		if (ready != null) {
			ready.close();
		}
	}

	/** Screen pixels per unit of what is being drawn on {@code screen}. */
	static float pixelsPerUnit() {
		Object screen = net.veloclient.velo.client.util.ClientCompat.currentScreen();
		float dense = net.veloclient.velo.client.gui.window.DenseGui.appliesTo(screen) ? net.veloclient.velo.client.gui.window.DenseGui.factor() : 1f;
		return net.veloclient.velo.client.util.ClientCompat.guiScale() * dense;
	}

	/** Draws the file's thumbnail into the box, asking for it first if needed. False while there is none. */
	static boolean draw(DrawContext context, Entry entry, int x, int y, int width, int height) {
		float scale = pixelsPerUnit();
		int pw = Math.max(1, Math.min(640, Math.round(width * scale)));
		int ph = Math.max(1, Math.min(480, Math.round(height * scale)));
		if (entry.ready != null && mayUpload()) {
			NativeImage image = entry.ready;
			entry.ready = null;
			if (entry.texture == null) {
				entry.texture = Identifier.of("velo-client", "schematic/" + textures++);
			}
			register(entry.texture, image);
			entry.textureWidth = image.getWidth();
			entry.textureHeight = image.getHeight();
		}
		if (!entry.failed && !entry.busy && entry.ready == null && (entry.wantedWidth != pw || entry.wantedHeight != ph)) {
			entry.wantedWidth = pw;
			entry.wantedHeight = ph;
			entry.busy = true;
			THUMBNAILS.submit(() -> make(entry, pw, ph));
		}
		if (entry.texture == null) {
			return false;
		}
		context.drawTexture(RenderPipelines.GUI_TEXTURED, entry.texture, x, y, 0f, 0f, width, height, entry.textureWidth,
				entry.textureHeight, entry.textureWidth, entry.textureHeight);
		return true;
	}

	private static boolean mayUpload() {
		long frame = System.nanoTime() / 8_000_000L;
		if (frame != uploadFrame) {
			uploadFrame = frame;
			uploads = 0;
		}
		return uploads++ < 2;
	}

	static void register(Identifier id, NativeImage image) {
		MinecraftClient.getInstance().getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "velo schematic", image));
	}

	private static void make(Entry entry, int width, int height) {
		try {
			SchematicVoxels voxels = SchematicVoxels.read(entry.file);
			int[] pixels = voxels.picture != null ? fitted(voxels.picture, width, height)
					: SchematicRaster.render(voxels, width, height, SchematicRaster.HOME_YAW, SchematicRaster.HOME_PITCH, 1f, true, 2);
			NativeImage image = image(pixels, width, height);
			entry.info = new Info(voxels.width, voxels.height, voxels.depth, voxels.blocks, voxels.materials);
			entry.ready = image;
		} catch (Exception | OutOfMemoryError e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("No preview for {}: {}", entry.file.getFileName(), e.toString());
			entry.failed = true;
		} finally {
			entry.busy = false;
		}
	}

	static NativeImage image(int[] argb, int width, int height) {
		NativeImage image = new NativeImage(width, height, true);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				image.setColorArgb(x, y, argb[y * width + x]);
			}
		}
		return image;
	}

	/** Litematica's square picture centred in the box (box filtered when it shrinks). */
	private static int[] fitted(int[] picture, int width, int height) {
		int side = (int) Math.sqrt(picture.length);
		int size = Math.min(width, height);
		int[] out = new int[width * height];
		for (int y = 0; y < size; y++) {
			int y0 = y * side / size;
			int y1 = Math.max(y0 + 1, (y + 1) * side / size);
			for (int x = 0; x < size; x++) {
				int x0 = x * side / size;
				int x1 = Math.max(x0 + 1, (x + 1) * side / size);
				int a = 0;
				int r = 0;
				int g = 0;
				int b = 0;
				for (int j = y0; j < y1; j++) {
					for (int i = x0; i < x1; i++) {
						int p = picture[j * side + i];
						a += p >>> 24;
						r += p >> 16 & 255;
						g += p >> 8 & 255;
						b += p & 255;
					}
				}
				int n = (y1 - y0) * (x1 - x0);
				out[(y + (height - size) / 2) * width + x + (width - size) / 2] = a / n << 24 | r / n << 16 | g / n << 8 | b / n;
			}
		}
		return out;
	}
}

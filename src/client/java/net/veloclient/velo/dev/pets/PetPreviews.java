package net.veloclient.velo.dev.pets;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.AnimatedCapeAsset;
import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A pet's Store preview: its idle turntable, pre-rendered as one sprite sheet (8 x 6 frames, JPEG, from the server).
 * Decoded once in the background when first shown, then drawn as one frame of a texture - no 3D in the Store.
 *
 * <p>Two sizes of the same turntable: the small sheet (176 px a frame) for the Store's cards, and the HD sheet (352 px a
 * frame, the item's {@code sheet_hd} file) for the big views - the item page and the Locker's stage, which used to blow
 * the 176 px frames up to several times their size. Both are sampled bilinearly (they are rendered pictures, drawn at
 * whatever size the layout gives them; nearest sampling made them jagged). HD sheets are 24 MB of texture each, so only
 * the last {@link #HD_KEPT} stay loaded.
 */
final class PetPreviews {

	static final int COLUMNS = 8;
	static final int ROWS = 6;
	static final int FRAMES = COLUMNS * ROWS;
	/** Frames per second of the turntable. */
	static final int FPS = 16;
	private static final int HD_KEPT = 2;

	/** A loaded sheet: its texture and the size of one frame in it. */
	private record Sheet(Identifier texture, int frame) {
	}

	private static final Map<String, Sheet> READY = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> LOADING = new ConcurrentHashMap<>();
	/** The HD sheets loaded, least recently shown first (render thread only). */
	private static final List<String> HD_ORDER = new ArrayList<>();

	private PetPreviews() {
	}

	/** Draws the pet's preview at (x, y), {@code size} square; false while its sheet isn't there yet. */
	static boolean draw(DrawContext context, String petId, int x, int y, int size) {
		return draw(context, petId, x, y, size, false);
	}

	/** {@code big}: a large view - the HD sheet when the pet has one (the small one until it is loaded). */
	static boolean draw(DrawContext context, String petId, int x, int y, int size, boolean big) {
		Sheet sheet = big ? sheet(petId, true) : null;
		if (sheet == null) {
			sheet = sheet(petId, false);
		}
		if (sheet == null) {
			return false;
		}
		int frame = (int) (System.currentTimeMillis() * FPS / 1000 % FRAMES);
		int f = sheet.frame();
		context.drawTexture(RenderPipelines.GUI_TEXTURED, sheet.texture(), x, y, (frame % COLUMNS) * f, (frame / COLUMNS) * f, size, size,
				f, f, f * COLUMNS, f * ROWS);
		return true;
	}

	private static Sheet sheet(String petId, boolean hd) {
		String key = hd ? petId + "/hd" : petId;
		Sheet ready = READY.get(key);
		if (ready != null) {
			if (hd && (HD_ORDER.isEmpty() || !HD_ORDER.get(HD_ORDER.size() - 1).equals(key))) {
				HD_ORDER.remove(key);
				HD_ORDER.add(key);
			}
			return ready;
		}
		if (LOADING.containsKey(key)) {
			return null;
		}
		var item = PetStore.item(petId).orElse(null);
		String sha = item == null || item.files() == null ? null : item.files().get(hd ? "sheet_hd" : "sheet");
		Path file = sha == null ? null : CosmeticsCatalog.file(sha);   // downloads in the background, null until it's there
		if (file == null) {
			return null;
		}
		LOADING.put(key, true);
		Thread.ofVirtual().name("velo-pet-preview").start(() -> {
			try {
				BufferedImage picture = ImageIO.read(file.toFile());
				if (picture == null) {
					return;
				}
				int width = picture.getWidth();
				int height = picture.getHeight();
				int[] row = new int[width];
				NativeImage image = new NativeImage(width, height, false);
				for (int py = 0; py < height; py++) {
					picture.getRGB(0, py, width, 1, row, 0, width);
					for (int px = 0; px < width; px++) {
						image.setColorArgb(px, py, 0xFF000000 | row[px]);
					}
				}
				MinecraftClient.getInstance().execute(() -> {
					Identifier id = Identifier.of("velo-client", "pet_preview/" + key);
					MinecraftClient.getInstance().getTextureManager().registerTexture(id, new AnimatedCapeAsset.SmoothTexture(() -> "pet preview " + key, image));
					READY.put(key, new Sheet(id, width / COLUMNS));
					LOADING.remove(key);
					if (hd) {
						HD_ORDER.add(key);
						while (HD_ORDER.size() > HD_KEPT) {
							String old = HD_ORDER.remove(0);
							Sheet gone = READY.remove(old);
							if (gone != null) {
								MinecraftClient.getInstance().getTextureManager().destroyTexture(gone.texture());
							}
						}
					}
				});
			} catch (Exception e) {
				LOADING.remove(key);
			}
		});
		return null;
	}
}

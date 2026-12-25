package net.veloclient.velo.dev.shields;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A shield's preview in the Store and the Locker: its turntable (both sides, with the glow animation), pre-rendered
 * as one sprite sheet (8 x 6 frames of 176 px, the item's "sheet" file). Decoded once in the background when first
 * shown, then drawn as one frame of a texture - no 3D in the menus.
 */
final class ShieldPreviews {

	static final int FRAME = 176;
	static final int COLUMNS = 8;
	static final int ROWS = 6;
	static final int FRAMES = COLUMNS * ROWS;
	static final int FPS = 16;

	private static final Map<String, Identifier> READY = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> LOADING = new ConcurrentHashMap<>();

	private ShieldPreviews() {
	}

	/** Draws the turntable at (x, y), {@code size} square ({@code still}: its first frame only); false while the sheet isn't there yet. */
	static boolean draw(DrawContext context, String id, int x, int y, int size, boolean still) {
		Identifier texture = texture(id);
		if (texture == null) {
			return false;
		}
		int frame = still ? 0 : (int) (System.currentTimeMillis() * FPS / 1000 % FRAMES);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, texture, x, y, (frame % COLUMNS) * FRAME, (frame / COLUMNS) * FRAME, size, size,
				FRAME, FRAME, FRAME * COLUMNS, FRAME * ROWS);
		return true;
	}

	private static Identifier texture(String id) {
		Identifier ready = READY.get(id);
		if (ready != null || LOADING.containsKey(id)) {
			return ready;
		}
		var item = ShieldCosmetics.item(id).orElse(null);
		String sha = item == null || item.files() == null ? null : item.files().get("sheet");
		Path file = sha == null ? null : CosmeticsCatalog.file(sha);   // downloads in the background, null until it's there
		if (file == null) {
			return null;
		}
		LOADING.put(id, true);
		Thread.ofVirtual().name("velo-shield-preview").start(() -> {
			try {
				BufferedImage sheet = ImageIO.read(file.toFile());
				if (sheet == null) {
					return;
				}
				int w = sheet.getWidth();
				int h = sheet.getHeight();
				int[] row = new int[w];
				NativeImage image = new NativeImage(w, h, false);
				for (int py = 0; py < h; py++) {
					sheet.getRGB(0, py, w, 1, row, 0, w);
					for (int px = 0; px < w; px++) {
						image.setColorArgb(px, py, 0xFF000000 | row[px]);
					}
				}
				MinecraftClient.getInstance().execute(() -> {
					Identifier textureId = Identifier.of("velo-client", "shield_preview/" + id.replace('-', '_'));
					MinecraftClient.getInstance().getTextureManager().registerTexture(textureId, new NativeImageBackedTexture(() -> "shield preview " + id, image));
					READY.put(id, textureId);
				});
			} catch (Exception e) {
				LOADING.remove(id);
			}
		});
		return null;
	}
}

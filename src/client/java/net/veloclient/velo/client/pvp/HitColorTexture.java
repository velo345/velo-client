package net.veloclient.velo.client.pvp;

/**
 * Repaints rows of vanilla's 16x16 overlay texture (the one that tints hurt and creeper-flashing
 * entities). The shader mixes the overlay color over the model by (1 - alpha), so a row's alpha is
 * 255 minus the chosen strength. Rows 0-7 are vanilla's red rows; {@link #restore} puts them back.
 */
public final class HitColorTexture {

	private static final int VANILLA_RED = 0xB2FF0000;
	// 26.4: the red rows as last painted (the texture has no CPU copy any more)
	private static final int[] rowPixels = {VANILLA_RED, VANILLA_RED, VANILLA_RED, VANILLA_RED, VANILLA_RED, VANILLA_RED, VANILLA_RED, VANILLA_RED};

	private HitColorTexture() {
	}

	/** @return false if the overlay texture isn't available yet (try again later) */
	public static boolean paint(int[] rows, int[] colors) {
		try {
			for (int i = 0; i < rows.length; i++) {
				int strength = (colors[i] >>> 24) & 0xFF;
				int pixel = (255 - Math.min(230, strength)) << 24 | (colors[i] & 0xFFFFFF);
				fillRow(rows[i], pixel);
			}
			upload();
			return true;
		} catch (RuntimeException | LinkageError e) {
			// Renderer not ready, or the accessor mixin didn't apply on this setup - stay vanilla.
			return false;
		}
	}

	public static boolean restore() {
		try {
			for (int row = 0; row < 8; row++) {
				fillRow(row, VANILLA_RED);
			}
			upload();
			return true;
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	private static void fillRow(int row, int argb) {
		//? if >=26.4 {
		/*if (row >= 0 && row < 8) {
			rowPixels[row] = argb;
		}
		*///?} else if <26.1 {
		var texture = ((net.veloclient.velo.client.mixin.OverlayTextureAccessor) net.minecraft.client.MinecraftClient.getInstance()
				.gameRenderer.getOverlayTexture()).velo$texture();
		var image = texture.getImage();
		if (image == null) {
			return;
		}
		for (int x = 0; x < 16; x++) {
			image.setColorArgb(x, row, argb);
		}
		//?} else if <26.4 {
		/*var texture = ((net.veloclient.velo.client.mixin.OverlayTextureAccessor) net.minecraft.client.Minecraft.getInstance()
				.gameRenderer.overlayTexture()).velo$texture();
		var image = texture.getPixels();
		if (image == null) {
			return;
		}
		for (int x = 0; x < 16; x++) {
			image.setPixel(x, row, argb);
		}
		*///?}
	}

	private static void upload() {
		//? if >=26.4 {
		/*// 26.4: the overlay is a GPU-only texture - the whole 16x16 image is rebuilt and written like vanilla's constructor does
		var view = ((net.veloclient.velo.client.mixin.OverlayTextureAccessor) net.minecraft.client.Minecraft.getInstance()
				.gameRenderer.overlayTexture()).velo$view();
		try (var image = new com.mojang.blaze3d.platform.NativeImage(16, 16, false)) {
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					image.setPixel(x, y, y < 8 ? rowPixels[y] : net.minecraft.util.ARGB.white((int) ((1.0F - x / 15.0F * 0.75F) * 255.0F)));
				}
			}
			image.writeToGpuTexture(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder(), view.texture());
		}
		*///?} else if <26.1 {
		((net.veloclient.velo.client.mixin.OverlayTextureAccessor) net.minecraft.client.MinecraftClient.getInstance()
				.gameRenderer.getOverlayTexture()).velo$texture().upload();
		//?} else if <26.4 {
		/*((net.veloclient.velo.client.mixin.OverlayTextureAccessor) net.minecraft.client.Minecraft.getInstance()
				.gameRenderer.overlayTexture()).velo$texture().upload();
		*///?}
	}
}

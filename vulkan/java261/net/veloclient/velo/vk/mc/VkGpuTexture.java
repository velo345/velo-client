package net.veloclient.velo.vk.mc;

import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import net.veloclient.velo.vk.core.VkCore;

/** An image that stays in the GENERAL layout. Freed once closed and no view is left (as the OpenGL textures are). */
final class VkGpuTexture extends GpuTexture {

	private final VkStream stream;
	final VkCore.Image image;
	final int aspect;
	private int views;
	private boolean closed;
	/** The device's own view of all levels, for clears and drawing: it goes with the texture. */
	VkGpuTextureView wholeView;
	/** Bytes per texel of the real image: Velo's float targets report RGBA8 to the game. */
	int texelSize;

	VkGpuTexture(VkStream stream, VkCore.Image image, int aspect, int usage, String label, TextureFormat format, int width, int height,
			int depthOrLayers, int mipLevels) {
		super(usage, label, format, width, height, depthOrLayers, mipLevels);
		this.stream = stream;
		this.image = image;
		this.aspect = aspect;
		this.texelSize = format.pixelSize();
	}

	void addView() {
		views++;
	}

	void removeView() {
		views--;
		if (closed && views == 0) {
			free();
		}
	}

	private void free() {
		stream.defer(() -> stream.core.destroy(image));
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			VkGpuTextureView own = wholeView;
			wholeView = null;
			if (own != null) {
				own.close(); // frees the image if no other view is left
			} else if (views == 0) {
				free();
			}
		}
	}

	@Override
	public boolean isClosed() {
		return closed;
	}
}

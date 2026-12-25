package net.veloclient.velo.vk.mc;

import com.mojang.blaze3d.textures.GpuTextureView;

import static org.lwjgl.vulkan.VK13.vkDestroyImageView;

final class VkGpuTextureView extends GpuTextureView {

	private final VkStream stream;
	private final VkGpuTexture texture;
	/** For sampling: the view's mip range. */
	final long sampled;
	private long attachment;
	private boolean closed;

	VkGpuTextureView(VkStream stream, VkGpuTexture texture, int baseMipLevel, int mipLevels) {
		super(texture, baseMipLevel, mipLevels);
		this.stream = stream;
		this.texture = texture;
		boolean cube = (texture.usage() & com.mojang.blaze3d.textures.GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0;
		int base = Math.min(baseMipLevel, texture.image.mipLevels() - 1);
		sampled = stream.core.createView(texture.image, texture.aspect, base,
				Math.max(1, Math.min(mipLevels, texture.image.mipLevels() - base)), cube);
		texture.addView();
	}

	/** For drawing into: one level of a plain 2D image. */
	long attachmentView() {
		if (attachment == 0) {
			boolean cube = texture.image.layers() > 1;
			attachment = mipLevels() == 1 && !cube ? sampled
					: stream.core.createView(texture.image, texture.aspect, baseMipLevel(), 1, false);
		}
		return attachment;
	}

	@Override
	public VkGpuTexture texture() {
		return texture;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			long extra = attachment == sampled ? 0 : attachment;
			stream.defer(() -> {
				vkDestroyImageView(stream.core.device, sampled, null);
				if (extra != 0) {
					vkDestroyImageView(stream.core.device, extra, null);
				}
			});
			texture.removeView();
		}
	}

	@Override
	public boolean isClosed() {
		return closed;
	}
}

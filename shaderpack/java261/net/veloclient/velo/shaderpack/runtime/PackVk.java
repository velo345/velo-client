package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.textures.GpuTexture;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.RenderSystem;

/**
 * 26.1 / 1.21.11 stand-in for 26.2's raw-Vulkan helper (Velo's Vulkan device): plain 2D textures through the device;
 * 3D images, storage images and raw uploads are 26.2-only (packs that need them fail with a readable message instead).
 */
final class PackVk {
	private PackVk() {
	}

	static void barrier() {
	}

	static GpuTexture createTexture(String label, GpuFormat format, int w, int h, int d, boolean storage, int extraUsage) {
		if (d > 1 || storage) {
			throw new UnsupportedOperationException("3D / storage images need Minecraft 26.2 (" + label + ")");
		}
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | extraUsage;
		return RenderSystem.getDevice().createTexture(label, usage, format, w, h, 1, 1);
	}

	static void clear(GpuTexture texture) {
		throw new UnsupportedOperationException("pack images need Minecraft 26.2");
	}

	static void upload(GpuTexture texture, ByteBuffer data, int w, int h, int d) {
		throw new UnsupportedOperationException("raw pack textures need Minecraft 26.2");
	}
}

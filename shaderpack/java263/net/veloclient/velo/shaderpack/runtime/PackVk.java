package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;

/**
 * 26.3 stand-in for the 26.2 raw-Vulkan helper: plain 1D/2D textures and uploads through the device; 3D images and storage
 * images are 26.2-only (packs that need them fail with a readable message instead).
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
		if (d > 1) {
			throw new UnsupportedOperationException("3D pack textures need Minecraft 26.2");
		}
		// 1D/2D raw textures: the game's own upload (the texture's format, tightly packed rows)
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, data, 0, 0, 0, 0, w, h);
	}
}

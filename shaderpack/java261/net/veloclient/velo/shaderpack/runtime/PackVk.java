package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.textures.GpuTexture;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.RenderSystem;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 26.1 and 1.21.11 (Velo's Vulkan): what packs need beyond the game's GPU API - 3D images, storage images, raw uploads and
 * (PackCompute) compute dispatches - through {@link VeloVkExtras}, recorded in order with the game's own commands.
 */
final class PackVk {
	private PackVk() {
	}

	/** Everything before is visible to everything after. */
	static void barrier() {
		if (VeloVkExtras.active()) {
			VeloVkExtras.barrier();
		}
	}

	/** A 2D texture (depth 1) or 3D texture, optionally usable as a storage image. */
	static GpuTexture createTexture(String label, GpuFormat format, int w, int h, int d, boolean storage, int extraUsage) {
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | extraUsage;
		if (!VeloVkExtras.active()) {
			if (d > 1 || storage) {
				throw new UnsupportedOperationException("3D / storage images need Velo's Vulkan (" + label + ")");
			}
			return RenderSystem.getDevice().createTexture(label, usage, format, w, h, 1, 1);
		}
		boolean attachment = (usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0;
		String name = attachment ? VeloVkExtras.usable(format.glName, false) : format.glName;
		return VeloVkExtras.createTexture(label, usage, name, w, h, d, 1, storage);
	}

	/** Zeroes the whole image (2D or 3D, any format). */
	static void clear(GpuTexture texture) {
		barrier();
		VeloVkExtras.clearColor(texture, new float[] {0, 0, 0, 0});
		barrier();
	}

	/** Tightly packed texel data (already in the texture's format) into the whole texture, 2D or 3D. */
	static void upload(GpuTexture texture, ByteBuffer data, int w, int h, int d) {
		if (!VeloVkExtras.active()) {
			throw new UnsupportedOperationException("raw pack textures need Velo's Vulkan");
		}
		VeloVkExtras.upload(texture, data, w, h, d);
	}
}

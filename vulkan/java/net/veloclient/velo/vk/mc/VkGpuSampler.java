package net.veloclient.velo.vk.mc;

import java.nio.LongBuffer;
import java.util.OptionalDouble;

import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.gl.GpuSampler;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkSamplerCreateInfo;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

final class VkGpuSampler extends GpuSampler {

	private final VkStream stream;
	final long handle;
	private final AddressMode u;
	private final AddressMode v;
	private final FilterMode min;
	private final FilterMode mag;
	private final int anisotropy;
	private final OptionalDouble maxLod;
	private boolean closed;

	VkGpuSampler(VkStream stream, AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
		this.stream = stream;
		this.u = u;
		this.v = v;
		this.min = min;
		this.mag = mag;
		this.anisotropy = anisotropy;
		this.maxLod = maxLod;
		try (MemoryStack stack = stackPush()) {
			// OpenGL's minification filters are NEAREST/LINEAR_MIPMAP_LINEAR: levels are always blended
			VkSamplerCreateInfo info = VkSamplerCreateInfo.calloc(stack).sType$Default()
					.magFilter(filter(mag)).minFilter(filter(min)).mipmapMode(VK_SAMPLER_MIPMAP_MODE_LINEAR)
					.addressModeU(address(u)).addressModeV(address(v)).addressModeW(VK_SAMPLER_ADDRESS_MODE_REPEAT)
					.maxLod(maxLod.isPresent() ? (float) maxLod.getAsDouble() : VK_LOD_CLAMP_NONE);
			if (anisotropy > 1 && stream.core.samplerAnisotropy) {
				info.anisotropyEnable(true).maxAnisotropy(anisotropy);
			}
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateSampler(stream.core.device, info, null, p), "sampler");
			handle = p.get(0);
		}
	}

	private static int filter(FilterMode mode) {
		return mode == FilterMode.LINEAR ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
	}

	private static int address(AddressMode mode) {
		return mode == AddressMode.REPEAT ? VK_SAMPLER_ADDRESS_MODE_REPEAT : VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
	}

	@Override
	public AddressMode getAddressModeU() {
		return u;
	}

	@Override
	public AddressMode getAddressModeV() {
		return v;
	}

	@Override
	public FilterMode getMinFilterMode() {
		return min;
	}

	@Override
	public FilterMode getMagFilterMode() {
		return mag;
	}

	@Override
	public int getMaxAnisotropy() {
		return anisotropy;
	}

	@Override
	public OptionalDouble getMaxLevelOfDetail() {
		return maxLod;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			stream.defer(() -> vkDestroySampler(stream.core.device, handle, null));
		}
	}

	boolean isClosed() {
		return closed;
	}
}

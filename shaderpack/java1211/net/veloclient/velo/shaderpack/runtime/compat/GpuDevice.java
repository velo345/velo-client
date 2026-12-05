package net.veloclient.velo.shaderpack.runtime.compat;

import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * The 1.21.11 device with 26.2's calls the shader pack runtime makes: textures in 26.2's formats come from Velo's Vulkan
 * device (the nearest format the card can draw into when it lacks one).
 */
public final class GpuDevice {

	/** 26.2's device info: only whether clip depth is 0..1. */
	public record DeviceInfo(boolean isZZeroToOne) {
	}

	// Velo's Vulkan device keeps OpenGL's -1..1 clip depth (mapped in the vertex shader), like the OpenGL backend
	private static final DeviceInfo INFO = new DeviceInfo(false);

	private final com.mojang.blaze3d.systems.GpuDevice real;

	GpuDevice(com.mojang.blaze3d.systems.GpuDevice real) {
		this.real = real;
	}

	public com.mojang.blaze3d.systems.GpuDevice real() {
		return real;
	}

	public DeviceInfo getDeviceInfo() {
		return INFO;
	}

	public GpuTexture createTexture(String label, int usage, GpuFormat format, int width, int height, int depthOrLayers, int mipLevels) {
		if (VeloVkExtras.active() && depthOrLayers == 1) {
			boolean attachment = (usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0;
			String name = attachment ? VeloVkExtras.usable(format.glName, false) : format.glName;
			return VeloVkExtras.createTexture(label, usage, name, width, height, mipLevels);
		}
		TextureFormat fallback = switch (format) {
			case D32_FLOAT -> TextureFormat.DEPTH32;
			case R8_UNORM -> TextureFormat.RED8;
			case R8_SINT -> TextureFormat.RED8I;
			default -> TextureFormat.RGBA8;
		};
		return real.createTexture(label, usage, fallback, width, height, depthOrLayers, mipLevels);
	}

	/** A buffer with its first contents (Velo's Vulkan has no storage buffers: packs' bufferObjects are uniform buffers here). */
	public com.mojang.blaze3d.buffers.GpuBuffer createBuffer(java.util.function.Supplier<String> label, int usage, java.nio.ByteBuffer data) {
		return real.createBuffer(label, usage, data);
	}

	public GpuTextureView createTextureView(GpuTexture texture) {
		return real.createTextureView(texture);
	}

	public GpuTextureView createTextureView(GpuTexture texture, int baseMipLevel, int mipLevels) {
		return real.createTextureView(texture, baseMipLevel, mipLevels);
	}

	public CommandEncoder createCommandEncoder() {
		return new CommandEncoder(real.createCommandEncoder());
	}
}

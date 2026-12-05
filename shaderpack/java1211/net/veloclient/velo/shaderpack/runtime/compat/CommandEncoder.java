package net.veloclient.velo.shaderpack.runtime.compat;

import net.minecraft.client.texture.NativeImage;
import com.mojang.blaze3d.textures.GpuTexture;
import net.veloclient.velo.vk.mc.VeloVkExtras;
import org.joml.Vector4f;

/** A 1.21.11 command encoder with 26.2's calls the shader pack runtime makes. */
public final class CommandEncoder {

	private final com.mojang.blaze3d.systems.CommandEncoder real;

	public CommandEncoder(com.mojang.blaze3d.systems.CommandEncoder real) {
		this.real = real;
	}

	public com.mojang.blaze3d.systems.CommandEncoder real() {
		return real;
	}

	/** 26.2 clears to float values; float targets on Velo's Vulkan device keep them. */
	public void clearColorTexture(GpuTexture texture, Vector4f rgba) {
		if (VeloVkExtras.active()) {
			VeloVkExtras.clearColor(texture, new float[] {rgba.x, rgba.y, rgba.z, rgba.w});
			return;
		}
		int argb = channel(rgba.w) << 24 | channel(rgba.x) << 16 | channel(rgba.y) << 8 | channel(rgba.z);
		real.clearColorTexture(texture, argb);
	}

	private static int channel(float v) {
		return Math.max(0, Math.min(255, Math.round(v * 255f)));
	}

	public void clearColorTexture(GpuTexture texture, int argb) {
		real.clearColorTexture(texture, argb);
	}

	public void clearDepthTexture(GpuTexture texture, double depth) {
		real.clearDepthTexture(texture, depth);
	}

	public void copyTextureToTexture(GpuTexture from, GpuTexture to, int mip, int dx, int dy, int sx, int sy, int width, int height) {
		real.copyTextureToTexture(from, to, mip, dx, dy, sx, sy, width, height);
	}

	public void writeToTexture(GpuTexture texture, NativeImage image) {
		real.writeToTexture(texture, image);
	}
}

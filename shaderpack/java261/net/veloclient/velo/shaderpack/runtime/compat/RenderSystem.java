package net.veloclient.velo.shaderpack.runtime.compat;

import com.mojang.blaze3d.systems.SamplerCache;

/** The game's RenderSystem as the shader pack runtime uses it on 26.2: the device with 26.2's calls. */
public final class RenderSystem {

	private static GpuDevice device;

	private RenderSystem() {
	}

	public static GpuDevice getDevice() {
		com.mojang.blaze3d.systems.GpuDevice real = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		GpuDevice d = device;
		if (d == null || d.real() != real) {
			d = device = new GpuDevice(real);
		}
		return d;
	}

	public static SamplerCache getSamplerCache() {
		return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache();
	}
}

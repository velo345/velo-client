package net.veloclient.velo.shaderpack.runtime.compat;

import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.gl.GpuSampler;

/** The game's RenderSystem as the shader pack runtime uses it on 26.2: the device and sampler cache with 26.2's calls. */
public final class RenderSystem {

	private static GpuDevice device;
	private static final SamplerCache SAMPLERS = new SamplerCache();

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
		return SAMPLERS;
	}

	/** 26.x's sampler cache calls on 1.21.11's (get = clamp to edge, getRepeated = repeat). */
	public static final class SamplerCache {

		public GpuSampler getClampToEdge(FilterMode filter) {
			return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().get(filter);
		}

		public GpuSampler getClampToEdge(FilterMode filter, boolean mipmaps) {
			return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().get(filter, mipmaps);
		}

		public GpuSampler getRepeat(FilterMode filter) {
			return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getRepeated(filter);
		}

		public GpuSampler getRepeat(FilterMode filter, boolean mipmaps) {
			return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getRepeated(filter, mipmaps);
		}
	}
}

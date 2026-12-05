package net.veloclient.velo.shaderpack.runtime;

import java.util.Map;

import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/** 26.1 / 1.21.11 stand-in: compute programs need 26.2 (the pass is skipped with a log line). */
final class PackCompute implements AutoCloseable {
	private PackCompute() {
	}

	static PackCompute create(String name, TranslatedProgram program, LoadedPack.Compute dispatch) {
		throw new UnsupportedOperationException("compute programs need Minecraft 26.2 (" + name + ")");
	}

	void dispatch(Map<String, GpuTextureView> views, Map<String, GpuSampler> samplers, Object ubo, Map<String, com.mojang.blaze3d.buffers.GpuBuffer> storage,
			int screenW, int screenH) {
	}

	String name() {
		return "";
	}

	@Override
	public void close() {
	}
}

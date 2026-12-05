package net.veloclient.velo.shaderpack.runtime;

import java.util.Map;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/** 26.3 stand-in: compute programs need 26.2 (the pass is skipped with a log line). */
final class PackCompute implements AutoCloseable {
	private PackCompute() {
	}

	static PackCompute create(String name, TranslatedProgram program, LoadedPack.Compute dispatch) {
		throw new UnsupportedOperationException("compute programs need Minecraft 26.2 (" + name + ")");
	}

	void dispatch(Map<String, GpuTextureView> views, Map<String, GpuSampler> samplers, GpuBuffer ubo, Map<String, GpuBuffer> storage,
			int screenW, int screenH) {
	}

	String name() {
		return "";
	}

	@Override
	public void close() {
	}
}

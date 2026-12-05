package net.veloclient.velo.shaderpack.runtime;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;

import net.veloclient.velo.client.modules.rendering.PackVulkan;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.TranslatedProgram;

/**
 * The pack's storage buffers (bufferObject.N): zeroed once, kept across frames (packs carry data from frame to frame
 * in them), screen-relative ones re-created with the screen size. Bound by their block name velo_ssbo_N; the game's
 * pipelines see them as uniform buffers that VeloShadersVk*Mixin turn into STORAGE_BUFFER descriptors.
 */
final class PackStorageBuffers {
	private final LoadedPack pack;
	private final Map<Integer, GpuBuffer> buffers = new HashMap<>();
	private int width = -1;
	private int height = -1;

	PackStorageBuffers(LoadedPack pack) {
		this.pack = pack;
	}

	void ensure(int screenW, int screenH) {
		if (screenW == width && screenH == height) {
			return;
		}
		boolean first = width < 0;
		width = screenW;
		height = screenH;
		for (LoadedPack.BufferObject bo : pack.bufferObjects.values()) {
			if (!first && !bo.relative()) {
				continue;
			}
			GpuBuffer old = buffers.remove(bo.index());
			if (old != null) {
				old.close();
			}
			buffers.put(bo.index(), create(bo.index(), bo.size(screenW, screenH)));
		}
	}

	private static GpuBuffer create(int index, long size) {
		ByteBuffer zero = MemoryUtil.memCalloc((int) Math.min(Integer.MAX_VALUE - 16, (size + 15) & ~15L));
		PackVulkan.STORAGE.set(Boolean.TRUE);
		try {
			return RenderSystem.getDevice().createBuffer(() -> "Velo shader pack bufferObject." + index,
					GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, zero);
		} finally {
			PackVulkan.STORAGE.remove();
			MemoryUtil.memFree(zero);
		}
	}

	/** The buffer of that index; one the pack uses without declaring its size gets a small zeroed one. */
	GpuBuffer get(int index) {
		return buffers.computeIfAbsent(index, i -> create(i, 4096));
	}

	static void declare(BindGroupLayout.Builder layout, TranslatedProgram tp) {
		for (int i : tp.storageBuffers()) {
			layout.withUniform(TranslatedProgram.storageBufferName(i), UniformType.UNIFORM_BUFFER);
		}
	}

	void bind(RenderPass pass, TranslatedProgram tp) {
		for (int i : tp.storageBuffers()) {
			pass.setUniform(TranslatedProgram.storageBufferName(i), get(i));
		}
	}

	Map<String, GpuBuffer> byName(TranslatedProgram tp) {
		Map<String, GpuBuffer> out = new HashMap<>();
		for (int i : tp.storageBuffers()) {
			out.put(TranslatedProgram.storageBufferName(i), get(i));
		}
		return out;
	}

	void close() {
		buffers.values().forEach(GpuBuffer::close);
		buffers.clear();
	}
}

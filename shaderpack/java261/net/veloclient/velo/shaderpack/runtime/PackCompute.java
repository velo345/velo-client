package net.veloclient.velo.shaderpack.runtime;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.GpuSampler;
import net.veloclient.velo.shaderpack.LoadedPack;
import net.veloclient.velo.shaderpack.TranslatedProgram;
import net.veloclient.velo.shaderpack.runtime.compat.MappableRingBuffer;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 26.1 and 1.21.11 (Velo's Vulkan): one compute program of a pack, compiled and bound by Velo-VK (push descriptors by name),
 * dispatched between the screen passes, in order with the game's commands.
 */
final class PackCompute implements AutoCloseable {
	private final String name;
	private final LoadedPack.Compute dispatch;
	private final VeloVkExtras.Compute program;

	private PackCompute(String name, LoadedPack.Compute dispatch, VeloVkExtras.Compute program) {
		this.name = name;
		this.dispatch = dispatch;
		this.program = program;
	}

	/** Compiles and creates the pipeline; throws with the compiler's message. */
	static PackCompute create(String name, TranslatedProgram program, LoadedPack.Compute dispatch) {
		if (!VeloVkExtras.active()) {
			throw new UnsupportedOperationException("compute programs need Velo's Vulkan (" + name + ")");
		}
		return new PackCompute(name, dispatch, VeloVkExtras.compute(program.fragment(), name));
	}

	/** Binds (by binding name) and dispatches; {@code ubo} is the program's uniform block buffer (or null). */
	void dispatch(Map<String, GpuTextureView> views, Map<String, GpuSampler> samplers, Object ubo, Map<String, GpuBuffer> storage,
			int screenW, int screenH) {
		int gx, gy, gz;
		if (dispatch.render()) {
			gx = (int) Math.ceil(Math.ceil(screenW * dispatch.rx()) / dispatch.lx());
			gy = (int) Math.ceil(Math.ceil(screenH * dispatch.ry()) / dispatch.ly());
			gz = 1;
		} else {
			gx = dispatch.x();
			gy = dispatch.y();
			gz = dispatch.z();
		}
		Map<String, GpuBuffer> buffers = new HashMap<>(storage);
		GpuBuffer block = ubo instanceof MappableRingBuffer.Current c ? c.buffer() : ubo instanceof GpuBuffer b ? b : null;
		if (block != null) {
			buffers.put(TranslatedProgram.BLOCK_NAME, block);
		}
		VeloVkExtras.dispatch(program, views, samplers, buffers, gx, gy, gz);
	}

	String name() {
		return name;
	}

	@Override
	public void close() {
		program.close();
	}
}

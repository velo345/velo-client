package net.veloclient.velo.shaderpack.runtime.compat;

import java.util.Map;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.minecraft.client.gl.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;

/**
 * A 1.21.11 render pass with 26.2's calls the shader pack runtime makes - or a recorder of its bindings (Velo's Vulkan
 * terrain asks for them by name while it draws Sodium's chunks with the pack's program).
 */
public final class RenderPass implements AutoCloseable {

	/** 26.2's render area (1.21.11's passes cover their whole targets). */
	public record RenderArea(int x, int y, int width, int height) {
	}

	private final com.mojang.blaze3d.systems.RenderPass real;
	private final Map<String, Object> recorded;

	public RenderPass(com.mojang.blaze3d.systems.RenderPass real) {
		this.real = real;
		this.recorded = null;
	}

	private RenderPass(Map<String, Object> recorded) {
		this.real = null;
		this.recorded = recorded;
	}

	/** Bindings go into {@code into}: textures as {view, sampler}, uniform blocks as their GpuBuffer. Draws do nothing. */
	public static RenderPass recorder(Map<String, Object> into) {
		return new RenderPass(into);
	}

	public com.mojang.blaze3d.systems.RenderPass real() {
		return real;
	}

	public void setPipeline(RenderPipeline pipeline) {
		if (real != null) {
			real.setPipeline(pipeline.real());
		}
	}

	public void bindTexture(String name, GpuTextureView view, GpuSampler sampler) {
		if (real != null) {
			real.bindTexture(name, view, sampler);
		} else {
			recorded.put(name, new Object[] {view, sampler});
		}
	}

	public void setUniform(String name, MappableRingBuffer.Current buffer) {
		setUniform(name, buffer.buffer());
	}

	public void setUniform(String name, GpuBuffer buffer) {
		if (real != null) {
			real.setUniform(name, buffer);
		} else {
			recorded.put(name, buffer);
		}
	}

	/** 26.2's draw: instances and the first instance aren't used by the runtime's screen passes. */
	public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
		if (real != null) {
			real.draw(firstVertex, vertexCount);
		}
	}

	@Override
	public void close() {
		if (real != null) {
			real.close();
		}
	}
}

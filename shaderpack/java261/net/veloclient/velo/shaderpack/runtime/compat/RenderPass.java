package net.veloclient.velo.shaderpack.runtime.compat;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;

/** A 26.1 render pass with 26.2's calls the shader pack runtime makes. */
public final class RenderPass implements AutoCloseable {

	/** 26.2's render area (26.1's passes cover their whole targets). */
	public record RenderArea(int x, int y, int width, int height) {
	}

	private final com.mojang.blaze3d.systems.RenderPass real;

	public RenderPass(com.mojang.blaze3d.systems.RenderPass real) {
		this.real = real;
	}

	public com.mojang.blaze3d.systems.RenderPass real() {
		return real;
	}

	public void setPipeline(RenderPipeline pipeline) {
		real.setPipeline(pipeline.real());
	}

	public void bindTexture(String name, GpuTextureView view, GpuSampler sampler) {
		real.bindTexture(name, view, sampler);
	}

	public void setUniform(String name, MappableRingBuffer.Current buffer) {
		real.setUniform(name, buffer.buffer());
	}

	public void setUniform(String name, GpuBuffer buffer) {
		real.setUniform(name, buffer);
	}

	/** 26.2's draw: instances and the first instance aren't used by the runtime's screen passes. */
	public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
		real.draw(firstVertex, vertexCount);
	}

	@Override
	public void close() {
		real.close();
	}
}

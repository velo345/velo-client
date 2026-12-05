package net.veloclient.velo.vk.mc;

import java.util.Collection;
import java.util.function.Supplier;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassBackend;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.textures.GpuSampler;

/** What one of Minecraft's passes has set; drawing goes through the encoder. */
final class VkRenderPassImpl implements RenderPassBackend {

	record Texture(VkGpuTextureView view, VkGpuSampler sampler) {
	}

	private final VkCommandEncoderImpl encoder;
	final VkGpuTextureView color;
	final VkGpuTextureView depth;
	VkPipelines.Compiled pipeline;
	VkGpuBuffer vertexBuffer;
	VkGpuBuffer indexBuffer;
	VertexFormat.IndexType indexType = VertexFormat.IndexType.INT;
	boolean scissor;
	int scissorX;
	int scissorY;
	int scissorWidth;
	int scissorHeight;
	private final RenderPass.UniformUploader uploader = this::setUniform;
	private boolean closed;

	/** Colour attachments 1.. of a multi-target pass, null for a plain one. */
	final VkGpuTextureView[] extra;
	/** All colour formats of a multi-target pass, and their variant key. */
	final int[] targetFormats;
	final int targetKey;

	VkRenderPassImpl(VkCommandEncoderImpl encoder, VkGpuTextureView color, VkGpuTextureView depth) {
		this(encoder, color, null, depth);
	}

	VkRenderPassImpl(VkCommandEncoderImpl encoder, VkGpuTextureView color, VkGpuTextureView[] extra, VkGpuTextureView depth) {
		this.encoder = encoder;
		this.color = color;
		this.depth = depth;
		this.extra = extra == null || extra.length == 0 ? null : extra;
		if (this.extra == null) {
			targetFormats = null;
			targetKey = 0;
		} else {
			targetFormats = new int[1 + this.extra.length];
			targetFormats[0] = color.texture().image.format();
			for (int i = 0; i < this.extra.length; i++) {
				targetFormats[i + 1] = this.extra[i].texture().image.format();
			}
			targetKey = VkPipelines.targetKey(targetFormats);
		}
	}

	private void checkOpen() {
		if (closed) {
			throw new IllegalStateException("Can't use a closed render pass");
		}
	}

	@Override
	public void pushDebugGroup(Supplier<String> label) {
		checkOpen();
	}

	@Override
	public void popDebugGroup() {
		checkOpen();
	}

	@Override
	public void setPipeline(RenderPipeline renderPipeline) {
		pipeline = encoder.device.pipelines.get(renderPipeline);
	}

	@Override
	public void bindTexture(String name, GpuTextureView view, GpuSampler sampler) {
		if (sampler == null || view == null) {
			encoder.device.slot(name).texture = null;
		} else {
			VkSlot slot = encoder.device.slot(name);
			Texture texture = slot.texture;
			if (texture == null || texture.view() != view || texture.sampler() != sampler) {
				slot.texture = new Texture((VkGpuTextureView) view, (VkGpuSampler) sampler);
			}
		}
	}

	@Override
	public void setUniform(String name, GpuBuffer buffer) {
		setUniform(name, buffer.slice());
	}

	@Override
	public void setUniform(String name, GpuBufferSlice slice) {
		encoder.device.slot(name).slice = slice;
	}

	@Override
	public void enableScissor(int x, int y, int width, int height) {
		scissor = true;
		scissorX = x;
		scissorY = y;
		scissorWidth = width;
		scissorHeight = height;
	}

	@Override
	public void disableScissor() {
		scissor = false;
	}

	@Override
	public void setVertexBuffer(int index, GpuBuffer buffer) {
		if (index != 0) {
			throw new IllegalArgumentException("Vertex buffer slot is out of range: " + index);
		}
		vertexBuffer = (VkGpuBuffer) buffer;
	}

	@Override
	public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType type) {
		indexBuffer = (VkGpuBuffer) buffer;
		indexType = type;
	}

	@Override
	public void drawIndexed(int baseVertex, int firstIndex, int count, int instanceCount) {
		checkOpen();
		encoder.draw(this, baseVertex, firstIndex, count, indexType, instanceCount);
	}

	@Override
	public <T> void drawMultipleIndexed(Collection<RenderPass.Draw<T>> objects, GpuBuffer defaultIndexBuffer,
			VertexFormat.IndexType defaultType, Collection<String> validationSkippedUniforms, T context) {
		checkOpen();
		VertexFormat.IndexType fallback = defaultType == null ? VertexFormat.IndexType.SHORT : defaultType;
		for (RenderPass.Draw<T> object : objects) {
			VertexFormat.IndexType type = object.indexType() == null ? fallback : object.indexType();
			setIndexBuffer(object.indexBuffer() == null ? defaultIndexBuffer : object.indexBuffer(), type);
			setVertexBuffer(object.slot(), object.vertexBuffer());
			if (object.uniformUploaderConsumer() != null) {
				object.uniformUploaderConsumer().accept(context, uploader);
			}
			encoder.draw(this, object.baseVertex(), object.firstIndex(), object.indexCount(), type, 1);
		}
	}

	@Override
	public void draw(int offset, int count) {
		checkOpen();
		encoder.draw(this, offset, 0, count, null, 1);
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			encoder.closePass();
		}
	}

	@Override
	public boolean isClosed() {
		return closed;
	}
}

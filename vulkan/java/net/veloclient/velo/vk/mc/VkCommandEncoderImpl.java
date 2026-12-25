package net.veloclient.velo.vk.mc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuQuery;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.texture.NativeImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRPushDescriptor.vkCmdPushDescriptorSetWithTemplateKHR;
import static org.lwjgl.vulkan.VK13.*;

final class VkCommandEncoderImpl implements CommandEncoder {

	private static final int MAX_BINDINGS = 32;

	final VkGpuDevice device;
	private final VkStream stream;
	private boolean passOpen;

	// what the command buffer currently has bound (void when the stream's epoch moves)
	private long epoch;
	private long boundPipeline;
	private long boundLayout;
	private long boundVertex;
	private long boundVertexOffset;
	private long boundIndex;
	private long boundIndexOffset;
	private VertexFormat.IndexType boundIndexType;
	private int viewportWidth;
	private int viewportHeight;
	private int scissorX;
	private int scissorY;
	private int scissorWidth;
	private int scissorHeight;
	private final long descriptors = MemoryUtil.nmemCalloc(MAX_BINDINGS, VkPipelines.DESCRIPTOR_STRIDE);
	private final long pushed = MemoryUtil.nmemCalloc(MAX_BINDINGS, VkPipelines.DESCRIPTOR_STRIDE);
	private boolean pushedValid;

	/** Rectangles written per texture since the last transfer barrier, to know when a write needs one. */
	private final Map<VkGpuTexture, List<int[]>> written = new IdentityHashMap<>();
	private long writtenEpoch;

	VkCommandEncoderImpl(VkGpuDevice device) {
		this.device = device;
		this.stream = device.stream;
	}

	void close() {
		MemoryUtil.nmemFree(descriptors);
		MemoryUtil.nmemFree(pushed);
	}

	/** Inside {@link VeloVkExtras.PassHook#opening}: passes opened there aren't the game's. */
	private static boolean hooking;

	private void checkNoPass() {
		if (passOpen) {
			throw new IllegalStateException("Close the existing render pass before performing additional commands");
		}
	}

	// ---------------------------------------------------------------- render passes

	@Override
	public RenderPass createRenderPass(Supplier<String> label, GpuTextureView color, OptionalInt clearColor) {
		return createRenderPass(label, color, clearColor, null, OptionalDouble.empty());
	}

	@Override
	public RenderPass createRenderPass(Supplier<String> label, GpuTextureView color, OptionalInt clearColor, GpuTextureView depth,
			OptionalDouble clearDepth) {
		checkNoPass();
		if (color.isClosed() || depth != null && depth.isClosed()) {
			throw new IllegalStateException("Render pass attachment is closed");
		}
		VeloVkExtras.PassHook hook = VeloVkExtras.passHook;
		if (hook != null && clearColor.isEmpty() && clearDepth.isEmpty() && !hooking) {
			hooking = true;
			try {
				hook.opening(label, color, depth);
			} finally {
				hooking = false;
			}
			checkNoPass();
		}
		passOpen = true;
		VkGpuTextureView colorView = (VkGpuTextureView) color;
		VkGpuTextureView depthView = (VkGpuTextureView) depth;
		boolean wantsDepthClear = depthView != null && clearDepth.isPresent();
		if (clearColor.isPresent() || wantsDepthClear) {
			stream.beginRendering(colorView, depthView, clearColor.isPresent(), clearColor.orElse(0), wantsDepthClear,
					(float) clearDepth.orElse(1.0));
		}
		VkRenderPassImpl pass = new VkRenderPassImpl(this, colorView, depthView);
		pass.hook = hooking ? null : hook;
		return pass;
	}

	/**
	 * Velo's multi-target pass: {@code colors[0]} is attachment 0 and so on. {@code clears[i]}: RGBA to clear that
	 * attachment to first (null: keep it); the clears run before, as transfers.
	 */
	VkRenderPassImpl createMultiPass(VkGpuTextureView[] colors, float[][] clears, VkGpuTextureView depth, OptionalDouble clearDepth) {
		checkNoPass();
		for (int i = 0; i < colors.length; i++) {
			if (colors[i].isClosed() || depth != null && depth.isClosed()) {
				throw new IllegalStateException("Render pass attachment is closed");
			}
			if (clears != null && clears[i] != null) {
				clearColor(colors[i].texture(), clears[i]);
			}
		}
		if (depth != null && clearDepth.isPresent()) {
			clearDepthTexture(depth.texture(), clearDepth.getAsDouble());
		}
		passOpen = true;
		return new VkRenderPassImpl(this, colors[0], java.util.Arrays.copyOfRange(colors, 1, colors.length), depth);
	}

	/** Clears level 0 to these values: float formats keep them as they are, integer formats get them rounded. */
	void clearColor(VkGpuTexture target, float[] rgba) {
		checkNoPass();
		VkCommandBuffer commands = stream.beforeTransfer();
		try (MemoryStack stack = stackPush()) {
			VkClearColorValue color = VkClearColorValue.calloc(stack);
			boolean integer = VkFormats.isInteger(target.image.format());
			for (int c = 0; c < 4; c++) {
				float v = c < rgba.length ? rgba[c] : c == 3 ? 1f : 0f;
				if (integer) {
					color.int32(c, Math.round(v));
				} else {
					color.float32(c, v);
				}
			}
			VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
			range.get(0).set(VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1);
			vkCmdClearColorImage(commands, target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, color, range);
		}
		stream.transferBarrier();
	}

	void closePass() {
		passOpen = false;
	}

	void draw(VkRenderPassImpl pass, int baseVertex, int firstIndex, int count, VertexFormat.IndexType indexType, int instances) {
		VkPipelines.Compiled pipeline = pass.pipeline;
		if (pipeline == null || !pipeline.valid || count <= 0) {
			return;
		}
		VkGpuTextureView color = pass.color;
		VkGpuTextureView depth = pass.depth;
		VkCommandBuffer commands = stream.beginRendering(color, pass.extra, depth, false, 0, false, 1f);
		stream.statDraws++;
		if (epoch != stream.epoch || stream.boundBy != this) {
			epoch = stream.epoch;
			stream.boundBy = this;
			boundPipeline = 0;
			boundLayout = 0;
			boundVertex = 0;
			boundIndex = 0;
			viewportWidth = -1;
			scissorWidth = -1;
			pushedValid = false;
		}
		long handle = pass.extra == null
				? pipeline.variant(color.texture().image.format(), depth == null ? 0 : depth.texture().image.format())
				: pipeline.variant(pass.targetKey, pass.targetFormats, depth == null ? 0 : depth.texture().image.format());
		if (handle != boundPipeline) {
			vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_GRAPHICS, handle);
			boundPipeline = handle;
		}
		int width = color.getWidth(0);
		int height = color.getHeight(0);
		if (width != viewportWidth || height != viewportHeight) {
			try (MemoryStack stack = stackPush()) {
				VkViewport.Buffer viewport = VkViewport.calloc(1, stack);
				viewport.get(0).width(width).height(height).maxDepth(1f);
				vkCmdSetViewport(commands, 0, viewport);
			}
			viewportWidth = width;
			viewportHeight = height;
		}
		int x = 0;
		int y = 0;
		int w = width;
		int h = height;
		if (pass.scissor) {
			// OpenGL clips a scissor box to the target; Vulkan wants it inside
			x = Math.max(0, pass.scissorX);
			y = Math.max(0, pass.scissorY);
			w = Math.max(0, Math.min(width, pass.scissorX + pass.scissorWidth) - x);
			h = Math.max(0, Math.min(height, pass.scissorY + pass.scissorHeight) - y);
		}
		if (x != scissorX || y != scissorY || w != scissorWidth || h != scissorHeight) {
			try (MemoryStack stack = stackPush()) {
				VkRect2D.Buffer rect = VkRect2D.calloc(1, stack);
				rect.get(0).offset().set(x, y);
				rect.get(0).extent().set(w, h);
				vkCmdSetScissor(commands, 0, rect);
			}
			scissorX = x;
			scissorY = y;
			scissorWidth = w;
			scissorHeight = h;
		}
		bindDescriptors(commands, pipeline);

		VkGpuBuffer vertices = pass.vertexBuffer;
		if (vertices != null && (vertices.handle() != boundVertex || vertices.offset() != boundVertexOffset)) {
			try (MemoryStack stack = stackPush()) {
				vkCmdBindVertexBuffers(commands, 0, stack.longs(vertices.handle()), stack.longs(vertices.offset()));
			}
			boundVertex = vertices.handle();
			boundVertexOffset = vertices.offset();
		}
		int instanceCount = Math.max(1, instances);
		if (indexType != null) {
			VkGpuBuffer indices = pass.indexBuffer;
			if (indices == null) {
				throw new IllegalStateException("Missing index buffer");
			}
			if (indices.handle() != boundIndex || indices.offset() != boundIndexOffset || indexType != boundIndexType) {
				vkCmdBindIndexBuffer(commands, indices.handle(), indices.offset(),
						indexType == VertexFormat.IndexType.SHORT ? VK_INDEX_TYPE_UINT16 : VK_INDEX_TYPE_UINT32);
				boundIndex = indices.handle();
				boundIndexOffset = indices.offset();
				boundIndexType = indexType;
			}
			vkCmdDrawIndexed(commands, count, instanceCount, firstIndex, baseVertex, 0);
		} else {
			vkCmdDraw(commands, count, instanceCount, baseVertex, 0);
		}
	}

	private void bindDescriptors(VkCommandBuffer commands, VkPipelines.Compiled pipeline) {
		VkPipelines.Binding[] bindings = pipeline.bindings;
		if (bindings.length == 0) {
			return;
		}
		fillDescriptors(bindings);
		long size = (long) bindings.length * VkPipelines.DESCRIPTOR_STRIDE;
		if (pushedValid && boundLayout == pipeline.layout && same(descriptors, pushed, size)) {
			return;
		}
		vkCmdPushDescriptorSetWithTemplateKHR(commands, pipeline.template, pipeline.layout, 0, descriptors);
		MemoryUtil.memCopy(descriptors, pushed, size);
		boundLayout = pipeline.layout;
		pushedValid = true;
	}

	/**
	 * A shader pack's compute program over {@code groups} work groups, its bindings from the device's slots. Outside any
	 * pass; everything before is visible to it, everything it writes to what comes after.
	 */
	void dispatch(VkPipelines.ComputeCompiled program, int x, int y, int z) {
		checkNoPass();
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.barrier(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT, VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT,
				VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT);
		vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipeline);
		if (program.bindings.length > 0) {
			fillDescriptors(program.bindings);
			vkCmdPushDescriptorSetWithTemplateKHR(commands, program.template, program.layout, 0, descriptors);
		}
		vkCmdDispatch(commands, Math.max(1, x), Math.max(1, y), Math.max(1, z));
		stream.barrier(VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT, VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT,
				VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT);
	}

	private void fillDescriptors(VkPipelines.Binding[] bindings) {
		for (int i = 0; i < bindings.length; i++) {
			VkPipelines.Binding binding = bindings[i];
			long at = descriptors + (long) i * VkPipelines.DESCRIPTOR_STRIDE;
			switch (binding.kind()) {
				case UNIFORM -> {
					GpuBufferSlice slice = binding.slot().slice;
					if (slice == null || slice.buffer().isClosed()) {
						slice = device.zeroUniform;
					}
					VkGpuBuffer buffer = (VkGpuBuffer) slice.buffer();
					MemoryUtil.memPutLong(at, buffer.handle());
					MemoryUtil.memPutLong(at + 8, buffer.offset() + slice.offset());
					MemoryUtil.memPutLong(at + 16, Math.min(slice.length(), device.maxUniformRange));
				}
				case STORAGE_BUFFER -> {
					GpuBufferSlice slice = binding.slot().slice;
					if (slice == null || slice.buffer().isClosed()) {
						slice = device.zeroUniform;
					}
					VkGpuBuffer buffer = (VkGpuBuffer) slice.buffer();
					MemoryUtil.memPutLong(at, buffer.handle());
					MemoryUtil.memPutLong(at + 8, buffer.offset() + slice.offset());
					MemoryUtil.memPutLong(at + 16, slice.length());
				}
				case STORAGE_IMAGE -> {
					VkRenderPassImpl.Texture texture = binding.slot().texture;
					long view = texture == null || texture.view().isClosed() ? device.blankStorage.sampled : texture.view().sampled;
					MemoryUtil.memPutLong(at, 0);
					MemoryUtil.memPutLong(at + 8, view);
					MemoryUtil.memPutLong(at + 16, VK_IMAGE_LAYOUT_GENERAL);
				}
				case SAMPLER -> {
					VkRenderPassImpl.Texture texture = binding.slot().texture;
					if (texture == null || texture.view().isClosed() || texture.sampler().isClosed()) {
						texture = binding.cube() ? device.blankCube : binding.volume() ? device.blankVolume : device.blank;
					}
					MemoryUtil.memPutLong(at, texture.sampler().handle);
					MemoryUtil.memPutLong(at + 8, texture.view().sampled);
					MemoryUtil.memPutLong(at + 16, VK_IMAGE_LAYOUT_GENERAL);
				}
				case TEXEL -> {
					GpuBufferSlice slice = binding.slot().slice;
					if (slice == null || slice.buffer().isClosed()) {
						slice = device.zeroUniform;
					}
					VkGpuBuffer buffer = (VkGpuBuffer) slice.buffer();
					MemoryUtil.memPutLong(at, buffer.texelView(buffer.handle(), buffer.offset() + slice.offset(), slice.length(),
							binding.texelFormat()));
					MemoryUtil.memPutLong(at + 8, 0);
					MemoryUtil.memPutLong(at + 16, 0);
				}
			}
		}
	}

	private static boolean same(long a, long b, long size) {
		for (long i = 0; i < size; i += 8) {
			if (MemoryUtil.memGetLong(a + i) != MemoryUtil.memGetLong(b + i)) {
				return false;
			}
		}
		return true;
	}

	// ---------------------------------------------------------------- clears

	@Override
	public void clearColorTexture(GpuTexture texture, int argb) {
		checkNoPass();
		VkGpuTexture target = (VkGpuTexture) texture;
		VkGpuTextureView open = stream.renderColor();
		if (stream.isRendering() && open.texture() == target && open.baseMipLevel() == 0) {
			stream.clearInside(stream.cmd(), open, true, argb, false, 1f, 0, 0, open.getWidth(0), open.getHeight(0));
			return;
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		try (MemoryStack stack = stackPush()) {
			VkClearColorValue color = VkClearColorValue.calloc(stack);
			VkStream.putColor(color, argb);
			VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
			range.get(0).set(VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1);
			vkCmdClearColorImage(commands, target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, color, range);
		}
		stream.transferBarrier();
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture color, int argb, GpuTexture depth, double clearDepth) {
		checkNoPass();
		// as the load operation of an instance on these targets: the frame's drawing then continues in it
		stream.beginRendering(device.wholeView((VkGpuTexture) color), device.wholeView((VkGpuTexture) depth), true, argb, true,
				(float) clearDepth);
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture color, int argb, GpuTexture depth, double clearDepth, int x, int y, int width,
			int height) {
		checkNoPass();
		VkGpuTextureView colorView = device.wholeView((VkGpuTexture) color);
		VkGpuTextureView depthView = device.wholeView((VkGpuTexture) depth);
		VkCommandBuffer commands = stream.beginRendering(colorView, depthView, false, 0, false, 1f);
		stream.clearInside(commands, colorView, true, argb, true, (float) clearDepth, x, y, width, height);
	}

	@Override
	public void clearDepthTexture(GpuTexture texture, double depth) {
		checkNoPass();
		VkGpuTexture target = (VkGpuTexture) texture;
		VkGpuTextureView open = stream.renderDepth();
		if (stream.isRendering() && open != null && open.texture() == target && open.baseMipLevel() == 0) {
			stream.clearInside(stream.cmd(), stream.renderColor(), false, 0, true, (float) depth, 0, 0, open.getWidth(0),
					open.getHeight(0));
			return;
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		try (MemoryStack stack = stackPush()) {
			VkClearDepthStencilValue value = VkClearDepthStencilValue.calloc(stack).depth((float) depth);
			VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
			range.get(0).set(VK_IMAGE_ASPECT_DEPTH_BIT, 0, 1, 0, 1);
			vkCmdClearDepthStencilImage(commands, target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, value, range);
		}
		stream.transferBarrier();
	}

	// ---------------------------------------------------------------- buffers

	@Override
	public void writeToBuffer(GpuBufferSlice slice, ByteBuffer source) {
		checkNoPass();
		VkGpuBuffer buffer = (VkGpuBuffer) slice.buffer();
		if (buffer.isClosed()) {
			throw new IllegalStateException("Buffer already closed");
		}
		int size = source.remaining();
		if (size > slice.length() || slice.offset() + slice.length() > buffer.size()) {
			throw new IllegalArgumentException("Write of " + size + " bytes doesn't fit the slice");
		}
		if (size == 0) {
			return;
		}
		boolean uniform = (buffer.usage() & (GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER)) != 0;
		VkStream.Slice staging = uniform ? stream.allocateForGpu(size) : stream.allocate(size);
		MemoryUtil.memCopy(MemoryUtil.memAddress(source), staging.address, size);
		boolean mappable = (buffer.usage() & (GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_MAP_WRITE)) != 0;
		// vertex and index buffers rewritten from the start are rewritten completely, as far as anyone reads them
		boolean discards = slice.offset() == 0 && (size == buffer.size()
				|| (buffer.usage() & (GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_INDEX)) != 0
						&& (buffer.usage() & GpuBuffer.USAGE_UNIFORM) == 0);
		if (!mappable && discards) {
			buffer.rename(staging, size);
			return;
		}
		copyInto(buffer, slice.offset(), staging.buffer, staging.offset, size);
	}

	/** A copy in command order, for partial rewrites. */
	private void copyInto(VkGpuBuffer target, long at, long source, long sourceOffset, long size) {
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.transferBarrier();
		try (MemoryStack stack = stackPush()) {
			VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack);
			materialize(commands, target);
			region.get(0).srcOffset(sourceOffset).dstOffset(at).size(size);
			vkCmdCopyBuffer(commands, source, target.homeHandle(), region);
		}
	}

	/** Brings a renamed buffer's contents home now. */
	private void materialize(VkCommandBuffer commands, VkGpuBuffer buffer) {
		if (!buffer.isRenamed()) {
			return;
		}
		try (MemoryStack stack = stackPush()) {
			VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack);
			region.get(0).srcOffset(buffer.offset()).dstOffset(0).size(buffer.renamedLength());
			vkCmdCopyBuffer(commands, buffer.handle(), buffer.homeHandle(), region);
		}
		buffer.goHome();
		stream.transferBarrier();
	}

	@Override
	public GpuBuffer.MappedView mapBuffer(GpuBuffer buffer, boolean read, boolean write) {
		return mapBuffer(buffer.slice(), read, write);
	}

	@Override
	public GpuBuffer.MappedView mapBuffer(GpuBufferSlice slice, boolean read, boolean write) {
		checkNoPass();
		VkGpuBuffer buffer = (VkGpuBuffer) slice.buffer();
		if (buffer.isClosed()) {
			throw new IllegalStateException("Buffer already closed");
		}
		if (!read && !write || buffer.homeAddress() == 0
				|| read && (buffer.usage() & GpuBuffer.USAGE_MAP_READ) == 0
				|| write && (buffer.usage() & GpuBuffer.USAGE_MAP_WRITE) == 0) {
			throw new IllegalStateException("Buffer can't be mapped like that");
		}
		ByteBuffer data = MemoryUtil.memByteBuffer(buffer.homeAddress() + slice.offset(), (int) slice.length());
		return new GpuBuffer.MappedView() {
			@Override
			public ByteBuffer data() {
				return data;
			}

			@Override
			public void close() {
			}
		};
	}

	@Override
	public void copyToBuffer(GpuBufferSlice from, GpuBufferSlice to) {
		checkNoPass();
		if (from.length() != to.length()) {
			throw new IllegalArgumentException("Slices must be the same size");
		}
		VkGpuBuffer source = (VkGpuBuffer) from.buffer();
		VkGpuBuffer target = (VkGpuBuffer) to.buffer();
		copyInto(target, to.offset(), source.handle(), source.offset() + from.offset(), from.length());
	}

	// ---------------------------------------------------------------- textures

	@Override
	public void writeToTexture(GpuTexture target, NativeImage source) {
		writeToTexture(target, source, 0, 0, 0, 0, target.getWidth(0), target.getHeight(0), 0, 0);
	}

	@Override
	public void writeToTexture(GpuTexture target, NativeImage source, int mipLevel, int depth, int x, int y, int width, int height,
			int skipPixels, int skipRows) {
		checkNoPass();
		if (skipPixels + width > source.getWidth() || skipRows + height > source.getHeight()) {
			throw new IllegalArgumentException("Copy source is not large enough");
		}
		int channels = source.getFormat().getChannelCount();
		long first = source.imageId() + ((long) skipRows * source.getWidth() + skipPixels) * channels;
		upload((VkGpuTexture) target, first, (long) source.getWidth() * channels, channels, mipLevel, depth, x, y, width, height);
	}

	@Override
	public void writeToTexture(GpuTexture target, ByteBuffer source, NativeImage.Format format, int mipLevel, int depth, int x, int y,
			int width, int height) {
		checkNoPass();
		int channels = format.getChannelCount();
		if ((long) width * height * channels > source.remaining()) {
			throw new IllegalArgumentException("Copy would overrun the source buffer");
		}
		upload((VkGpuTexture) target, MemoryUtil.memAddress(source), (long) width * channels, channels, mipLevel, depth, x, y, width,
				height);
	}

	private void upload(VkGpuTexture target, long source, long sourceStride, int channels, int mip, int layer, int x, int y, int width,
			int height) {
		if (target.isClosed()) {
			throw new IllegalStateException("Destination texture is closed");
		}
		if (mip < 0 || mip >= target.getMipLevels() || x + width > target.getWidth(mip) || y + height > target.getHeight(mip)) {
			throw new IllegalArgumentException("Write outside the texture");
		}
		if (width <= 0 || height <= 0 || mip >= target.image.mipLevels()) {
			return;
		}
		int texel = target.texelSize;
		VkStream.Slice staging = stream.allocate((long) width * height * texel);
		long to = staging.address;
		for (int row = 0; row < height; row++) {
			long from = source + row * sourceStride;
			if (channels == texel) {
				MemoryUtil.memCopy(from, to, (long) width * texel);
			} else {
				// like OpenGL: missing green/blue read as 0, missing alpha as 1, extra channels are dropped
				for (int i = 0; i < width; i++) {
					for (int c = 0; c < texel; c++) {
						byte value = c < channels ? MemoryUtil.memGetByte(from + (long) i * channels + c) : c == 3 ? (byte) -1 : 0;
						MemoryUtil.memPutByte(to + (long) i * texel + c, value);
					}
				}
			}
			to += (long) width * texel;
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		orderWrite(target, mip + layer * 32, x, y, width, height);
		try (MemoryStack stack = stackPush()) {
			VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
			region.get(0).bufferOffset(staging.offset);
			region.get(0).imageSubresource().set(target.aspect, mip, layer % Math.max(1, target.image.layers()), 1);
			region.get(0).imageOffset().set(x, y, 0);
			region.get(0).imageExtent().set(width, height, 1);
			vkCmdCopyBufferToImage(commands, staging.buffer, target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, region);
		}
	}

	/** Essential's glyph atlases: texels straight from one of our buffers, {@code rowPixels} wide, into part of a texture. */
	void bufferToTexture(VkGpuBuffer source, long offset, int rowPixels, VkGpuTexture target, int mip, int x, int y, int width, int height) {
		checkNoPass();
		if (source.isClosed() || target.isClosed() || x + width > target.getWidth(mip) || y + height > target.getHeight(mip)) {
			throw new IllegalArgumentException("Can't copy that buffer into that texture");
		}
		if (width <= 0 || height <= 0) {
			return;
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.transferBarrier(); // the buffer may have just been written
		materialize(commands, source);
		try (MemoryStack stack = stackPush()) {
			VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
			region.get(0).bufferOffset(offset).bufferRowLength(rowPixels);
			region.get(0).imageSubresource().set(target.aspect, mip, 0, 1);
			region.get(0).imageOffset().set(x, y, 0);
			region.get(0).imageExtent().set(width, height, 1);
			vkCmdCopyBufferToImage(commands, source.homeHandle(), target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, region);
		}
		stream.transferBarrier();
	}

	/** Shader packs: everything recorded before is visible to everything after (outside passes). */
	void fullBarrier() {
		checkNoPass();
		stream.beforeTransfer();
		stream.barrier(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT, VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT,
				VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT);
	}

	/** Shader packs: tightly packed texels (already in the texture's format) into all of level 0, 2D or 3D. */
	void uploadRaw(VkGpuTexture target, ByteBuffer data, int width, int height, int depth) {
		long size = Math.min(data.remaining(), (long) width * height * Math.max(1, depth) * target.texelSize);
		if (size <= 0) {
			return;
		}
		fullBarrier();
		VkStream.Slice staging = stream.allocate(size);
		long buffer = staging.buffer;
		long offset = staging.offset;
		MemoryUtil.memCopy(MemoryUtil.memAddress(data), staging.address, size);
		VkCommandBuffer commands = stream.beforeTransfer();
		try (MemoryStack stack = stackPush()) {
			VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
			region.get(0).bufferOffset(offset);
			region.get(0).imageSubresource().set(target.aspect, 0, 0, 1);
			region.get(0).imageOffset().set(0, 0, 0);
			region.get(0).imageExtent().set(width, height, Math.max(1, depth));
			vkCmdCopyBufferToImage(commands, buffer, target.image.handle(), VK_IMAGE_LAYOUT_GENERAL, region);
		}
		fullBarrier();
	}

	/** Transfers don't order themselves: a barrier when a write lands on something written since the last one. */
	private void orderWrite(VkGpuTexture texture, int level, int x, int y, int width, int height) {
		if (writtenEpoch != stream.epoch) {
			written.clear();
			writtenEpoch = stream.epoch;
		}
		List<int[]> rects = written.computeIfAbsent(texture, t -> new ArrayList<>());
		boolean overlaps = rects.size() >= 256;
		for (int i = 0; !overlaps && i < rects.size(); i++) {
			int[] r = rects.get(i);
			overlaps = r[0] == level && x < r[1] + r[3] && r[1] < x + width && y < r[2] + r[4] && r[2] < y + height;
		}
		if (overlaps) {
			stream.transferBarrier();
			written.clear();
			rects = written.computeIfAbsent(texture, t -> new ArrayList<>());
		}
		rects.add(new int[] {level, x, y, width, height});
	}

	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer target, long offset, Runnable done, int mipLevel) {
		copyTextureToBuffer(source, target, offset, done, mipLevel, 0, 0, source.getWidth(mipLevel), source.getHeight(mipLevel));
	}

	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer target, long offset, Runnable done, int mipLevel, int x, int y,
			int width, int height) {
		checkNoPass();
		VkGpuTexture texture = (VkGpuTexture) source;
		VkGpuBuffer buffer = (VkGpuBuffer) target;
		if (texture.isClosed() || buffer.isClosed() || offset + (long) width * height * texture.texelSize > target.size()) {
			throw new IllegalArgumentException("Can't copy that texture into that buffer");
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.transferBarrier();
		materialize(commands, buffer);
		try (MemoryStack stack = stackPush()) {
			VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
			region.get(0).bufferOffset(offset);
			region.get(0).imageSubresource().set(texture.aspect, mipLevel, 0, 1);
			region.get(0).imageOffset().set(x, y, 0);
			region.get(0).imageExtent().set(width, height, 1);
			vkCmdCopyImageToBuffer(commands, texture.image.handle(), VK_IMAGE_LAYOUT_GENERAL, buffer.homeHandle(), region);
		}
		stream.transferBarrier(); // a later upload into this texture waits for the read
		RenderSystem.queueFencedTask(done);
	}

	@Override
	public void copyTextureToTexture(GpuTexture source, GpuTexture target, int mipLevel, int intoX, int intoY, int sourceX, int sourceY,
			int width, int height) {
		checkNoPass();
		VkGpuTexture from = (VkGpuTexture) source;
		VkGpuTexture to = (VkGpuTexture) target;
		if (from.isClosed() || to.isClosed()) {
			throw new IllegalStateException("Texture is closed");
		}
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.transferBarrier();
		try (MemoryStack stack = stackPush()) {
			VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
			region.get(0).srcSubresource().set(from.aspect, mipLevel, 0, 1);
			region.get(0).srcOffset().set(sourceX, sourceY, 0);
			region.get(0).dstSubresource().set(to.aspect, mipLevel, 0, 1);
			region.get(0).dstOffset().set(intoX, intoY, 0);
			region.get(0).extent().set(width, height, 1);
			vkCmdCopyImage(commands, from.image.handle(), VK_IMAGE_LAYOUT_GENERAL, to.image.handle(), VK_IMAGE_LAYOUT_GENERAL, region);
		}
		stream.transferBarrier();
	}

	@Override
	public void presentTexture(GpuTextureView texture) {
		checkNoPass();
		device.presenter.show((VkGpuTextureView) texture);
	}

	// ---------------------------------------------------------------- sync

	@Override
	public GpuFence createFence() {
		checkNoPass();
		return new VkGpuFenceImpl(stream);
	}

	@Override
	public GpuQuery timerQueryBegin() {
		return device.timers.begin();
	}

	@Override
	public void timerQueryEnd(GpuQuery query) {
		device.timers.end((VkGpuQueryImpl) query);
	}
}

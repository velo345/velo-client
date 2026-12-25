package net.veloclient.velo.vk.mc;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferViewCreateInfo;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/**
 * A buffer with its own memory ("home"). A full rewrite doesn't touch memory the GPU may still be reading: the new
 * contents go into the scratch ring, which the buffer points at until the submission ends and they're copied home.
 */
final class VkGpuBuffer extends GpuBuffer {

	private record TexelView(long buffer, long offset, long range, int format, long view) {
	}

	private final VkStream stream;
	private final VkCore.Buffer home;
	private final List<TexelView> texelViews = new ArrayList<>(0);
	private long handle;
	private long offset;
	private long address;
	private boolean renamed;
	private long renamedLength;
	private boolean closed;

	VkGpuBuffer(VkStream stream, VkCore.Buffer home, int usage, long size) {
		super(usage, size);
		this.stream = stream;
		this.home = home;
		goHome();
	}

	/** The buffer to bind, and where this one's byte 0 is in it. */
	long handle() {
		return handle;
	}

	long offset() {
		return offset;
	}

	/** CPU pointer to byte 0 of the current contents, 0 if the memory isn't visible to the CPU. */
	long address() {
		return address;
	}

	long homeHandle() {
		return home.handle();
	}

	long homeAddress() {
		return home.mapped();
	}

	boolean isRenamed() {
		return renamed;
	}

	long renamedLength() {
		return renamedLength;
	}

	void rename(VkStream.Slice slice, long length) {
		if (!renamed) {
			stream.renamed(this);
			renamed = true;
			renamedLength = length;
		} else {
			renamedLength = Math.max(renamedLength, length);
		}
		handle = slice.buffer;
		offset = slice.offset;
		address = slice.address;
		// a longer earlier version of this submission must not be copied past the newer, shorter slice
		renamedLength = length;
	}

	void goHome() {
		renamed = false;
		handle = home.handle();
		offset = 0;
		address = home.mapped();
	}

	/** A view for {@code samplerBuffer} access, kept as long as the buffer. */
	long texelView(long bufferHandle, long at, long range, int format) {
		for (TexelView view : texelViews) {
			if (view.buffer == bufferHandle && view.offset == at && view.range == range && view.format == format) {
				return view.view;
			}
		}
		try (MemoryStack stack = stackPush()) {
			VkBufferViewCreateInfo info = VkBufferViewCreateInfo.calloc(stack).sType$Default()
					.buffer(bufferHandle).format(format).offset(at).range(range);
			java.nio.LongBuffer p = stack.mallocLong(1);
			check(vkCreateBufferView(stream.core.device, info, null, p), "buffer view");
			long view = p.get(0);
			if (texelViews.size() >= 64) {
				// scratch-ring positions change every write: drop the oldest instead of growing without end
				long old = texelViews.remove(0).view;
				stream.defer(() -> vkDestroyBufferView(stream.core.device, old, null));
			}
			texelViews.add(new TexelView(bufferHandle, at, range, format, view));
			return view;
		}
	}

	@Override
	public boolean isClosed() {
		return closed;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			stream.defer(() -> {
				for (TexelView view : texelViews) {
					vkDestroyBufferView(stream.core.device, view.view, null);
				}
				texelViews.clear();
				stream.core.destroy(home);
			});
		}
	}
}

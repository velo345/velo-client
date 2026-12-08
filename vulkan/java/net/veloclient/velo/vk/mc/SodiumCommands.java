package net.veloclient.velo.vk.mc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.caffeinemc.mods.sodium.client.gl.array.GlVertexArray;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferMapping;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferStorageFlags;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferTarget;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferUsage;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlImmutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlMutableBuffer;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.DrawCommandList;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gl.sync.GlFence;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlIndexType;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlPrimitiveType;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlTessellation;
import net.caffeinemc.mods.sodium.client.gl.tessellation.TessellationBinding;
import net.caffeinemc.mods.sodium.client.gl.util.EnumBitField;
import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferCopy;
import org.slf4j.LoggerFactory;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/**
 * Sodium's buffer work as Vulkan transfers. Its GL buffer objects stay as keys; each has its own device memory, or for
 * a whole upload (the staging buffer) just a piece of the scratch ring.
 */
final class SodiumCommands implements CommandList {

	private static final int USAGE = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT
			| VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;

	/** What stands behind one of Sodium's buffers. */
	static final class Storage {
		VkCore.Buffer own;
		long ring;
		long ringOffset;
		long ringSubmission;
		long size;
		/** What transfers wrote and read since the last barrier between them. */
		private final Ranges written = new Ranges();
		private final Ranges read = new Ranges();
	}

	/** Ranges [offset, end) of one transfer epoch. */
	private static final class Ranges {
		private final List<long[]> list = new ArrayList<>(4);
		private long epoch;

		boolean touches(long now, long offset, long size) {
			if (epoch != now) {
				return false;
			}
			if (list.size() > 128) {
				return true;
			}
			for (long[] range : list) {
				if (offset < range[1] && range[0] < offset + size) {
					return true;
				}
			}
			return false;
		}

		void add(long now, long offset, long size) {
			if (epoch != now) {
				list.clear();
				epoch = now;
			}
			long end = offset + size;
			int n = list.size();
			if (n > 0 && list.get(n - 1)[1] == offset) {
				list.get(n - 1)[1] = end; // appending is the common case
			} else {
				list.add(new long[] {offset, end});
			}
		}
	}

	private final VkGpuDevice device;
	private final VkStream stream;
	private final Map<GlBuffer, Storage> storages = new IdentityHashMap<>();
	private final Map<GlBufferMapping, ByteBuffer> mappings = new IdentityHashMap<>();
	private final Map<GlBufferMapping, long[]> mappedRanges = new IdentityHashMap<>();
	private final DrawList draws = new DrawList();
	private GlTessellation tessellating;

	SodiumCommands(VkGpuDevice device) {
		this.device = device;
		this.stream = device.stream;
	}

	/** Region draws keep what this returns (SodiumTessellation): one object per buffer until the buffer is deleted. */
	Storage storage(GlBuffer buffer) {
		Storage storage = storages.get(buffer);
		if (storage == null) {
			storages.put(buffer, storage = new Storage());
		}
		return storage;
	}

	/** The Vulkan buffer (and offset) holding {@code buffer}'s contents now. */
	long handle(GlBuffer buffer) {
		return handle(storage(buffer));
	}

	long handle(Storage storage) {
		if (storage.ring != 0) {
			if (storage.ringSubmission != stream.serial()) {
				LoggerFactory.getLogger("velo-vulkan").warn("A Sodium staging upload was used after its frame");
			}
			return storage.ring;
		}
		if (storage.own == null) {
			allocate(storage, Math.max(storage.size, 16));
		}
		return storage.own.handle();
	}

	long offset(GlBuffer buffer) {
		return offset(storage(buffer));
	}

	static long offset(Storage storage) {
		return storage.ring != 0 ? storage.ringOffset : 0;
	}

	private void allocate(Storage storage, long size) {
		release(storage);
		storage.own = stream.core.createBuffer(size, USAGE, false);
	}

	private void release(Storage storage) {
		VkCore.Buffer old = storage.own;
		if (old != null) {
			stream.defer(() -> stream.core.destroy(old));
			storage.own = null;
		}
		storage.ring = 0;
		storage.written.list.clear();
		storage.read.list.clear();
	}

	/** Orders a copy after earlier transfers it depends on: a barrier only when ranges meet. */
	private void order(Storage source, long sourceOffset, Storage target, long targetOffset, long size) {
		long now = stream.transferEpoch;
		if (source != null && source.written.touches(now, sourceOffset, size) || target.written.touches(now, targetOffset, size)
				|| target.read.touches(now, targetOffset, size)) {
			stream.transferBarrier();
			now = stream.transferEpoch;
		}
		target.written.add(now, targetOffset, size);
		if (source != null) {
			source.read.add(now, sourceOffset, size);
		}
	}

	private void copy(long source, long sourceOffset, Storage sourceStorage, Storage target, long targetOffset, long size) {
		if (size <= 0) {
			return;
		}
		if (target.own == null) {
			allocate(target, Math.max(target.size, targetOffset + size));
		}
		stream.beforeTransfer();
		order(sourceStorage, sourceOffset, target, targetOffset, size);
		try (MemoryStack stack = stackPush()) {
			VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack);
			region.get(0).srcOffset(sourceOffset).dstOffset(targetOffset).size(size);
			vkCmdCopyBuffer(stream.cmd(), source, target.own.handle(), region);
		}
	}

	@Override
	public GlMutableBuffer createMutableBuffer() {
		GlMutableBuffer buffer = new GlMutableBuffer();
		storage(buffer);
		return buffer;
	}

	@Override
	public GlImmutableBuffer createImmutableBuffer(long size, EnumBitField<GlBufferStorageFlags> flags) {
		GlImmutableBuffer buffer = new GlImmutableBuffer(flags);
		Storage storage = storage(buffer);
		storage.size = size;
		allocate(storage, size);
		return buffer;
	}

	@Override
	public void allocateStorage(GlMutableBuffer buffer, long size, GlBufferUsage usage) {
		Storage storage = storage(buffer);
		storage.size = size;
		if (size > 0) {
			allocate(storage, size);
		} else {
			release(storage);
		}
		buffer.setSize(size);
	}

	@Override
	public void uploadData(GlMutableBuffer buffer, ByteBuffer data, GlBufferUsage usage) {
		Storage storage = storage(buffer);
		int size = data.remaining();
		release(storage);
		storage.size = size;
		buffer.setSize(size);
		if (size == 0) {
			return;
		}
		VkStream.Slice slice = stream.allocate(size);
		MemoryUtil.memCopy(MemoryUtil.memAddress(data), slice.address, size);
		storage.ring = slice.buffer;
		storage.ringOffset = slice.offset;
		storage.ringSubmission = stream.serial();
	}

	@Override
	public void uploadDataToOffset(GlMutableBuffer buffer, int offset, long address, int size) {
		if (size <= 0) {
			return;
		}
		Storage storage = storage(buffer);
		storage.size = Math.max(storage.size, offset + size);
		VkStream.Slice slice = stream.allocate(size);
		MemoryUtil.memCopy(address, slice.address, size);
		copy(slice.buffer, slice.offset, null, storage, offset, size);
	}

	@Override
	public void copyBufferSubData(GlBuffer source, GlBuffer target, long readOffset, long writeOffset, long size) {
		Storage from = storage(source);
		copy(handle(source), offset(source) + readOffset, from.ring == 0 ? from : null, storage(target), writeOffset, size);
	}

	@Override
	public void deleteBuffer(GlBuffer buffer) {
		Storage storage = storages.remove(buffer);
		if (storage != null) {
			release(storage);
		}
		buffer.invalidateHandle();
	}

	@Override
	public GlBufferMapping mapBuffer(GlBuffer buffer, long offset, long length, EnumBitField<GlBufferMapFlags> flags) {
		// written once and unmapped (the shared index buffer): plain memory, uploaded at unmap
		ByteBuffer memory = MemoryUtil.memAlloc((int) length);
		GlBufferMapping mapping = new GlBufferMapping(buffer, memory);
		mappings.put(mapping, memory);
		mappedRanges.put(mapping, new long[] {offset, length});
		buffer.setActiveMapping(mapping);
		return mapping;
	}

	@Override
	public void unmap(GlBufferMapping mapping) {
		ByteBuffer memory = mappings.remove(mapping);
		long[] range = mappedRanges.remove(mapping);
		if (memory == null) {
			return;
		}
		GlBuffer buffer = mapping.getBufferObject();
		VkStream.Slice slice = stream.allocate(range[1]);
		MemoryUtil.memCopy(MemoryUtil.memAddress(memory), slice.address, range[1]);
		copy(slice.buffer, slice.offset, null, storage(buffer), range[0], range[1]);
		MemoryUtil.memFree(memory);
		buffer.setActiveMapping(null);
		mapping.dispose();
	}

	@Override
	public void flushMappedRange(GlBufferMapping mapping, int offset, int length) {
	}

	@Override
	public GlTessellation createTessellation(GlPrimitiveType type, TessellationBinding[] bindings) {
		return new SodiumTessellation(type, bindings);
	}

	@Override
	public void deleteTessellation(GlTessellation tessellation) {
	}

	@Override
	public DrawCommandList beginTessellating(GlTessellation tessellation) {
		tessellating = tessellation;
		return draws;
	}

	private final class DrawList implements DrawCommandList {
		@Override
		public void multiDrawElementsBaseVertex(MultiDrawBatch batch, GlIndexType type) {
			device.terrain.draw(SodiumCommands.this, (SodiumTessellation) tessellating, batch, type);
		}

		@Override
		public void endTessellating() {
			tessellating = null;
		}

		@Override
		public void flush() {
		}

		@Override
		public void close() {
			tessellating = null;
		}
	}

	@Override
	public void bindVertexArray(GlVertexArray array) {
	}

	@Override
	public void unbindVertexArray() {
	}

	@Override
	public void bindBuffer(GlBufferTarget target, GlBuffer buffer) {
	}

	@Override
	public void deleteVertexArray(GlVertexArray array) {
	}

	@Override
	public void flush() {
	}

	@Override
	public void close() {
	}

	@Override
	public GlFence createFence() {
		throw new UnsupportedOperationException("Sodium fences are only used with persistent mapping");
	}
}

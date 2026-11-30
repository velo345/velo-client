package net.veloclient.velo.vk.mc;

import java.nio.LongBuffer;
import java.util.OptionalLong;

import com.mojang.blaze3d.systems.GpuQuery;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/** GPU time between two timestamps, in nanoseconds. */
final class VkGpuQueryImpl implements GpuQuery {

	private final VkTimerPool pool;
	final int slot;
	long target = Long.MAX_VALUE;
	private OptionalLong value = OptionalLong.empty();
	private boolean closed;

	VkGpuQueryImpl(VkTimerPool pool, int slot) {
		this.pool = pool;
		this.slot = slot;
	}

	@Override
	public OptionalLong getValue() {
		if (value.isEmpty() && !closed && pool.stream.isDone(target)) {
			try (MemoryStack stack = stackPush()) {
				LongBuffer results = stack.mallocLong(2);
				if (vkGetQueryPoolResults(pool.stream.core.device, pool.handle, slot * 2, 2, results, 8,
						VK_QUERY_RESULT_64_BIT) == VK_SUCCESS) {
					value = OptionalLong.of((long) (Math.max(0, results.get(1) - results.get(0))
							* (double) pool.stream.core.limits.timestampPeriod()));
				}
			}
		}
		return value;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			pool.release(slot);
		}
	}
}

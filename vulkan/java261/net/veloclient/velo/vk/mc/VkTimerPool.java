package net.veloclient.velo.vk.mc;

import java.nio.LongBuffer;
import java.util.ArrayDeque;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/** Pairs of timestamp queries. */
final class VkTimerPool {

	private static final int SLOTS = 64;

	final VkStream stream;
	final long handle;
	private final ArrayDeque<Integer> free = new ArrayDeque<>();

	VkTimerPool(VkStream stream) {
		this.stream = stream;
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateQueryPool(stream.core.device, VkQueryPoolCreateInfo.calloc(stack).sType$Default()
					.queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(SLOTS * 2), null, p), "query pool");
			handle = p.get(0);
		}
		for (int i = 0; i < SLOTS; i++) {
			free.add(i);
		}
	}

	VkGpuQueryImpl begin() {
		Integer slot = free.pollFirst();
		if (slot == null) {
			return new VkGpuQueryImpl(this, -1); // never gets a result
		}
		vkResetQueryPool(stream.core.device, handle, slot * 2, 2);
		vkCmdWriteTimestamp(stream.cmd(), VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, handle, slot * 2);
		return new VkGpuQueryImpl(this, slot);
	}

	void end(VkGpuQueryImpl query) {
		if (query.slot >= 0) {
			vkCmdWriteTimestamp(stream.cmd(), VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, handle, query.slot * 2 + 1);
			query.target = stream.serial();
		}
	}

	/** Reusable once the submission that wrote it is finished. */
	void release(int slot) {
		if (slot >= 0) {
			stream.defer(() -> free.addLast(slot));
		}
	}

	void close() {
		vkDestroyQueryPool(stream.core.device, handle, null);
	}
}

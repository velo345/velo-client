package net.veloclient.velo.vk.mc;

import java.nio.LongBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/**
 * Everything the GPU is told, in order: the command buffer being recorded, the open rendering instance, the barriers
 * between transfers and drawing, scratch memory that lives until the GPU is done with it, deferred destruction and
 * submission (a timeline semaphore counts finished submissions).
 *
 * <p>Images stay in {@code VK_IMAGE_LAYOUT_GENERAL} for their whole life, so only memory barriers are needed.
 */
final class VkStream {

	/** A piece of the scratch ring: {@code address} is the CPU pointer. Valid until the submission is done. */
	static final class Slice {
		long buffer;
		long offset;
		long address;
	}

	private static final long BLOCK_SIZE = 4L << 20;
	static final int RING_USAGE = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT
			| VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT
			| VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT;

	private static final class Block {
		VkCore.Buffer buffer;
		long used;
		long serial;
	}

	private record Deferred(long serial, Runnable action) {
	}

	private static final class Commands {
		VkCommandBuffer buffer;
		long serial;
	}

	final VkCore core;
	private final long timeline;
	private final long alignment;

	private long serial = 1; // what the next submission signals
	private long completed;

	private Commands current;
	private final ArrayDeque<Commands> commandsInFlight = new ArrayDeque<>();
	private final ArrayDeque<Deferred> deferred = new ArrayDeque<>();

	private final Ring bulk = new Ring(false);
	private final Ring gpu = new Ring(true);
	private final Slice slice = new Slice();

	/** Buffers whose newest contents sit in the ring: copied home before the submission ends. */
	private final List<VkGpuBuffer> renamed = new ArrayList<>();

	// rendering instance
	private boolean rendering;
	private VkGpuTextureView renderColor;
	private VkGpuTextureView renderDepth;
	/** Colour attachments 1.. of a multi-target pass (Velo's own extension), null for a plain pass. */
	private VkGpuTextureView[] renderExtra;
	/** Counts rendering instances and command buffers, so bound state is known to be gone. */
	long epoch = 1;
	/** Who bound the graphics state last: others must bind theirs again. */
	Object boundBy;
	/** Moves with every barrier between transfers: writes before it are ordered. */
	long transferEpoch = 1;

	// per-frame counts for -Dvelo.vulkan.stats=true
	private static final boolean STATS = Boolean.getBoolean("velo.vulkan.stats");
	int statInstances;
	int statBarriers;
	int statSubmits;
	int statDraws;
	long statUploadBytes;

	private int statFrames;
	/** More of the stats line from the device: what is alive right now. */
	java.util.function.Supplier<String> liveStats = () -> "";

	private boolean drawsSinceTransferBarrier = true;
	private boolean unflushedTransfers;

	VkStream(VkCore core) {
		this.core = core;
		alignment = Math.max(256, Math.max(core.limits.minUniformBufferOffsetAlignment(),
				Math.max(core.limits.minTexelBufferOffsetAlignment(), core.limits.optimalBufferCopyOffsetAlignment())));
		try (MemoryStack stack = stackPush()) {
			VkSemaphoreTypeCreateInfo type = VkSemaphoreTypeCreateInfo.calloc(stack).sType$Default()
					.semaphoreType(VK_SEMAPHORE_TYPE_TIMELINE).initialValue(0);
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateSemaphore(core.device, VkSemaphoreCreateInfo.calloc(stack).sType$Default().pNext(type.address()), null, p),
					"timeline semaphore");
			timeline = p.get(0);
		}
	}

	// ---------------------------------------------------------------- command buffer

	/** The command buffer being recorded (started on first use). */
	VkCommandBuffer cmd() {
		if (current == null) {
			Commands next = commandsInFlight.peekFirst();
			if (next != null && next.serial <= completed) {
				commandsInFlight.removeFirst();
			} else {
				next = new Commands();
				next.buffer = core.allocateCommandBuffers(1).get(0);
			}
			current = next;
			try (MemoryStack stack = stackPush()) {
				check(vkResetCommandBuffer(current.buffer, 0), "reset commands");
				check(vkBeginCommandBuffer(current.buffer, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
						.flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin commands");
			}
			epoch++;
			drawsSinceTransferBarrier = true; // the previous submission may still be drawing
		}
		return current.buffer;
	}

	long serial() {
		return serial;
	}

	// ---------------------------------------------------------------- barriers and rendering

	private final java.util.ArrayDeque<VkGpuQueryImpl> frameTimes = new java.util.ArrayDeque<>();
	private VkGpuQueryImpl frameTime;
	private long gpuNanos;
	private int gpuFrames;

	/** GPU time per frame for the stats line: from here to the next call. */
	void timeFrame(VkTimerPool timers, boolean start) {
		if (!STATS) {
			return;
		}
		if (start) {
			frameTime = timers.begin();
		} else if (frameTime != null) {
			timers.end(frameTime);
			frameTimes.add(frameTime);
			frameTime = null;
		}
		while (!frameTimes.isEmpty() && frameTimes.peek().getValue().isPresent()) {
			VkGpuQueryImpl done = frameTimes.poll();
			gpuNanos += done.getValue().getAsLong();
			gpuFrames++;
			done.close();
		}
	}

	void frameStats() {
		if (STATS && ++statFrames == 2000) {
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").info(
					"per frame: {} passes, {} barriers, {} submits, {} draws, {} KB scratch",
					statInstances / 2000f, statBarriers / 2000f, statSubmits / 2000f, statDraws / 2000f, statUploadBytes / 2000 / 1024);
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").info("GPU time per frame: {} ms",
					gpuNanos / 1e6 / Math.max(1, gpuFrames));
			org.slf4j.LoggerFactory.getLogger("velo-vulkan").info("live: {}, {} deferred, {} + {} ring blocks, {}",
					core.memoryStats(), deferred.size(), bulk.retired.size(), gpu.retired.size(), liveStats.get());
			gpuNanos = 0;
			gpuFrames = 0;
			statInstances = statBarriers = statSubmits = statDraws = statFrames = 0;
			statUploadBytes = 0;
		}
	}

	void barrier(long srcStage, long srcAccess, long dstStage, long dstAccess) {
		statBarriers++;
		try (MemoryStack stack = stackPush()) {
			VkMemoryBarrier2.Buffer memory = VkMemoryBarrier2.calloc(1, stack);
			memory.get(0).sType$Default().srcStageMask(srcStage).srcAccessMask(srcAccess).dstStageMask(dstStage).dstAccessMask(dstAccess);
			vkCmdPipelineBarrier2(cmd(), VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(memory));
		}
	}

	/** Call before recording a copy, blit or clear. */
	VkCommandBuffer beforeTransfer() {
		endRendering();
		VkCommandBuffer commands = cmd();
		if (drawsSinceTransferBarrier) {
			barrier(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT,
					VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT, VK_ACCESS_2_TRANSFER_READ_BIT | VK_ACCESS_2_TRANSFER_WRITE_BIT);
			drawsSinceTransferBarrier = false;
			transferEpoch++;
		}
		unflushedTransfers = true;
		return commands;
	}

	/** Between two transfers where the second depends on the first. */
	void transferBarrier() {
		transferEpoch++;
		barrier(VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT, VK_ACCESS_2_TRANSFER_WRITE_BIT,
				VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT, VK_ACCESS_2_TRANSFER_READ_BIT | VK_ACCESS_2_TRANSFER_WRITE_BIT);
	}

	boolean isRendering() {
		return rendering;
	}

	boolean isAttachment(VkGpuTexture texture) {
		if (!rendering) {
			return false;
		}
		if (renderColor != null && renderColor.texture() == texture || renderDepth != null && renderDepth.texture() == texture) {
			return true;
		}
		if (renderExtra != null) {
			for (VkGpuTextureView view : renderExtra) {
				if (view.texture() == texture) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Makes sure drawing goes into {@code color} and {@code depth}. Passes onto the same targets continue the open
	 * instance, so the hundreds of small passes a frame has cost one.
	 */
	VkCommandBuffer beginRendering(VkGpuTextureView color, VkGpuTextureView depth, boolean clearColor, int argb,
			boolean clearDepth, float depthValue) {
		return beginRendering(color, null, depth, clearColor, argb, clearDepth, depthValue);
	}

	/** {@code extra}: colour attachments 1.. of a multi-target pass (one array per pass), or null. */
	VkCommandBuffer beginRendering(VkGpuTextureView color, VkGpuTextureView[] extra, VkGpuTextureView depth, boolean clearColor,
			int argb, boolean clearDepth, float depthValue) {
		if (rendering && renderExtra == extra && sameTarget(renderColor, color) && sameTarget(renderDepth, depth)) {
			VkCommandBuffer commands = current.buffer;
			if (clearColor || clearDepth) {
				clearInside(commands, color, clearColor, argb, depth != null && clearDepth, depthValue, 0, 0,
						color.getWidth(0), color.getHeight(0));
			}
			return commands;
		}
		endRendering();
		VkCommandBuffer commands = cmd();
		barrier(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT,
				VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT);
		unflushedTransfers = false;
		try (MemoryStack stack = stackPush()) {
			VkRenderingInfo info = VkRenderingInfo.calloc(stack).sType$Default().layerCount(1);
			info.renderArea().extent().set(color.getWidth(0), color.getHeight(0));
			int count = 1 + (extra == null ? 0 : extra.length);
			VkRenderingAttachmentInfo.Buffer colors = VkRenderingAttachmentInfo.calloc(count, stack);
			for (int i = 1; i < count; i++) {
				colors.get(i).sType$Default().imageView(extra[i - 1].attachmentView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL)
						.loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE);
			}
			colors.get(0).sType$Default().imageView(color.attachmentView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL)
					.loadOp(clearColor ? VK_ATTACHMENT_LOAD_OP_CLEAR : VK_ATTACHMENT_LOAD_OP_LOAD)
					.storeOp(VK_ATTACHMENT_STORE_OP_STORE);
			if (clearColor) {
				putColor(colors.get(0).clearValue().color(), argb);
			}
			info.pColorAttachments(colors);
			if (depth != null) {
				VkRenderingAttachmentInfo attachment = VkRenderingAttachmentInfo.calloc(stack).sType$Default()
						.imageView(depth.attachmentView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL)
						.loadOp(clearDepth ? VK_ATTACHMENT_LOAD_OP_CLEAR : VK_ATTACHMENT_LOAD_OP_LOAD)
						.storeOp(VK_ATTACHMENT_STORE_OP_STORE);
				attachment.clearValue().depthStencil().depth(depthValue);
				info.pDepthAttachment(attachment);
			}
			vkCmdBeginRendering(commands, info);
			statInstances++;
		}
		rendering = true;
		renderColor = color;
		renderDepth = depth;
		renderExtra = extra;
		drawsSinceTransferBarrier = true;
		epoch++;
		return commands;
	}

	private static boolean sameTarget(VkGpuTextureView a, VkGpuTextureView b) {
		return a == b || a != null && b != null && a.texture() == b.texture() && a.baseMipLevel() == b.baseMipLevel();
	}

	VkGpuTextureView renderColor() {
		return renderColor;
	}

	VkGpuTextureView renderDepth() {
		return renderDepth;
	}

	/** Clears a rectangle of the open instance's attachments. */
	void clearInside(VkCommandBuffer commands, VkGpuTextureView color, boolean clearColor, int argb, boolean clearDepth,
			float depthValue, int x, int y, int width, int height) {
		try (MemoryStack stack = stackPush()) {
			VkClearAttachment.Buffer attachments = VkClearAttachment.calloc((clearColor ? 1 : 0) + (clearDepth ? 1 : 0), stack);
			if (clearColor) {
				VkClearAttachment a = attachments.get().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).colorAttachment(0);
				putColor(a.clearValue().color(), argb);
			}
			if (clearDepth) {
				VkClearAttachment a = attachments.get().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT);
				a.clearValue().depthStencil().depth(depthValue);
			}
			attachments.flip();
			VkClearRect.Buffer rect = VkClearRect.calloc(1, stack);
			rect.get(0).layerCount(1);
			rect.get(0).rect().offset().set(x, y);
			rect.get(0).rect().extent().set(width, height);
			vkCmdClearAttachments(commands, attachments, rect);
		}
	}

	static void putColor(VkClearColorValue value, int argb) {
		value.float32(0, (argb >> 16 & 255) / 255f).float32(1, (argb >> 8 & 255) / 255f)
				.float32(2, (argb & 255) / 255f).float32(3, (argb >>> 24) / 255f);
	}

	void endRendering() {
		if (rendering) {
			vkCmdEndRendering(current.buffer);
			rendering = false;
			renderColor = null;
			renderDepth = null;
			renderExtra = null;
			epoch++;
		}
	}

	// ---------------------------------------------------------------- scratch memory

	/** Scratch memory in system RAM for this submission (staging and vertex data). Reused by the next call. */
	Slice allocate(long size) {
		return bulk.allocate(size);
	}

	/** Scratch memory in the card's CPU-visible memory, for small things the GPU reads many times. */
	Slice allocateForGpu(long size) {
		return gpu.allocate(size);
	}

	private final class Ring {
		private final boolean onCard;
		private Block block;
		private final ArrayDeque<Block> retired = new ArrayDeque<>();

		private Ring(boolean onCard) {
			this.onCard = onCard;
		}

		private VkCore.Buffer buffer(long size) {
			return onCard ? core.createBuffer(size, RING_USAGE, true) : core.createScratchBuffer(size, RING_USAGE);
		}

		Slice allocate(long size) {
			statUploadBytes += size;
			long aligned = (size + alignment - 1) / alignment * alignment;
			if (aligned > BLOCK_SIZE) {
				VkCore.Buffer own = buffer(aligned);
				defer(() -> core.destroy(own));
				slice.buffer = own.handle();
				slice.offset = 0;
				slice.address = own.mapped();
				return slice;
			}
			if (block == null || block.used + aligned > BLOCK_SIZE) {
				if (block != null) {
					block.serial = serial;
					retired.addLast(block);
				}
				Block next = retired.peekFirst();
				if (next != null && next.serial <= completed) {
					retired.removeFirst();
				} else {
					next = new Block();
					next.buffer = buffer(BLOCK_SIZE);
				}
				next.used = 0;
				block = next;
			}
			slice.buffer = block.buffer.handle();
			slice.offset = block.used;
			slice.address = block.buffer.mapped() + block.used;
			block.used += aligned;
			return slice;
		}

		void submitted() {
			if (block != null) {
				block.serial = serial;
			}
		}

		void trim() {
			// blocks that were only needed for a burst
			while (retired.size() > 8 && retired.peekFirst().serial <= completed) {
				core.destroy(retired.removeFirst().buffer);
			}
		}

		void close() {
			for (Block old : retired) {
				core.destroy(old.buffer);
			}
			retired.clear();
			if (block != null) {
				core.destroy(block.buffer);
				block = null;
			}
		}
	}

	void renamed(VkGpuBuffer buffer) {
		renamed.add(buffer);
	}

	/** Copies renamed buffers back to their own memory, so the contents outlive the scratch ring. */
	private void writeBack() {
		if (renamed.isEmpty()) {
			return;
		}
		VkCommandBuffer commands = beforeTransfer();
		transferBarrier();
		try (MemoryStack stack = stackPush()) {
			VkBufferCopy.Buffer region = VkBufferCopy.calloc(1, stack);
			for (VkGpuBuffer buffer : renamed) {
				if (buffer.isRenamed() && !buffer.isClosed()) {
					region.get(0).srcOffset(buffer.offset()).dstOffset(0).size(buffer.renamedLength());
					vkCmdCopyBuffer(commands, buffer.handle(), buffer.homeHandle(), region);
				}
				buffer.goHome();
			}
		}
		renamed.clear();
	}

	// ---------------------------------------------------------------- submission

	void defer(Runnable action) {
		deferred.addLast(new Deferred(serial, action));
	}

	/** A finished command buffer on its way to the queue. */
	record Submission(VkCommandBuffer commands, long serial, long waitImage, long signalImage) {
	}

	/** Run before anything is submitted from the render thread (the presenter may still be submitting its frame). */
	private Runnable beforeSubmit = () -> {
	};

	void beforeSubmit(Runnable action) {
		beforeSubmit = action;
	}

	/**
	 * Hands the recorded commands to the GPU. {@code waitImage}/{@code signalImage} are the swapchain's binary
	 * semaphores, or 0.
	 */
	void submit(long waitImage, long signalImage) {
		Submission submission = finish(waitImage, signalImage);
		if (submission != null) {
			beforeSubmit.run();
			queueSubmit(submission);
		}
	}

	/**
	 * Ends the command buffer for submission {@link #serial()}; the caller must {@link #queueSubmit} it before any later
	 * one (waiting on it before that is fine: the timeline allows it).
	 */
	Submission finish(long waitImage, long signalImage) {
		if (current == null && waitImage == 0 && signalImage == 0) {
			return null;
		}
		cmd();
		endRendering();
		writeBack();
		// anything read back on the CPU after this submission's fence
		barrier(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT,
				VK_PIPELINE_STAGE_2_HOST_BIT | VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_HOST_READ_BIT | VK_ACCESS_2_MEMORY_READ_BIT);
		check(vkEndCommandBuffer(current.buffer), "end commands");
		Submission submission = new Submission(current.buffer, serial, waitImage, signalImage);
		statSubmits++;
		current.serial = serial;
		commandsInFlight.addLast(current);
		current = null;
		bulk.submitted();
		gpu.submitted();
		serial++;
		epoch++;
		collect();
		return submission;
	}

	/** The queue submission itself (any thread, but in the order the submissions were finished). */
	void queueSubmit(Submission submission) {
		try (MemoryStack stack = stackPush()) {
			VkSubmitInfo info = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(submission.commands()));
			VkTimelineSemaphoreSubmitInfo values = VkTimelineSemaphoreSubmitInfo.calloc(stack).sType$Default();
			if (submission.signalImage() != 0) {
				info.pSignalSemaphores(stack.longs(timeline, submission.signalImage()));
				values.pSignalSemaphoreValues(stack.longs(submission.serial(), 0));
			} else {
				info.pSignalSemaphores(stack.longs(timeline));
				values.pSignalSemaphoreValues(stack.longs(submission.serial()));
			}
			values.signalSemaphoreValueCount(info.signalSemaphoreCount());
			if (submission.waitImage() != 0) {
				info.waitSemaphoreCount(1).pWaitSemaphores(stack.longs(submission.waitImage()))
						// only the copy to the screen waits for the swapchain image, not the frame's drawing
						.pWaitDstStageMask(stack.ints(VK_PIPELINE_STAGE_TRANSFER_BIT));
				values.waitSemaphoreValueCount(1).pWaitSemaphoreValues(stack.longs(0));
			}
			info.pNext(values.address());
			synchronized (core.submitLock) {
				check(vkQueueSubmit(core.queue, info, 0), "submit");
			}
		}
	}

	boolean isSubmitted(long target) {
		return target < serial;
	}

	boolean isDone(long target) {
		if (target <= completed) {
			return true;
		}
		if (target >= serial) {
			return false;
		}
		collect();
		return target <= completed;
	}

	/** Waits up to {@code timeoutNanos} for submission {@code target}, submitting first if it hasn't been yet. */
	boolean await(long target, long timeoutNanos) {
		if (isDone(target)) {
			return true;
		}
		if (target >= serial) {
			if (timeoutNanos == 0) {
				return false;
			}
			submit(0, 0);
		}
		try (MemoryStack stack = stackPush()) {
			VkSemaphoreWaitInfo info = VkSemaphoreWaitInfo.calloc(stack).sType$Default()
					.semaphoreCount(1).pSemaphores(stack.longs(timeline)).pValues(stack.longs(target));
			int result = vkWaitSemaphores(core.device, info, timeoutNanos < 0 ? -1L : timeoutNanos);
			if (result == VK_TIMEOUT) {
				return false;
			}
			check(result, "wait");
		}
		collect();
		return true;
	}

	/** Runs destructions whose submissions are finished. */
	void collect() {
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			check(vkGetSemaphoreCounterValue(core.device, timeline, p), "timeline value");
			completed = p.get(0);
		}
		for (Deferred next = deferred.peekFirst(); next != null && next.serial() <= completed; next = deferred.peekFirst()) {
			deferred.removeFirst();
			next.action().run();
		}
		bulk.trim();
		gpu.trim();
	}

	void close() {
		submit(0, 0);
		vkDeviceWaitIdle(core.device);
		collect();
		for (Deferred next : deferred) {
			next.action().run();
		}
		deferred.clear();
		bulk.close();
		gpu.close();
		vkDestroySemaphore(core.device, timeline, null);
	}
}

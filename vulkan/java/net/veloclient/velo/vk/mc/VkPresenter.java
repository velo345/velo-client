package net.veloclient.velo.vk.mc;

import java.nio.IntBuffer;
import java.nio.LongBuffer;

import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import static net.veloclient.velo.vk.core.VkCore.check;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK13.*;

/**
 * The screen: the swapchain and the frames still on their way to it.
 *
 * <p>Presenting and getting the next swapchain image happen on a thread of their own, so the game never waits in the
 * driver for them. That thread only touches the swapchain between {@link #hand} and the moment it has the next image;
 * everything else (recreating included) happens on the render thread while it is idle.
 */
final class VkPresenter {

	private static final int NONE = -1;

	private final VkCore core;
	private final VkStream stream;
	/** How many submitted frames the CPU may be ahead of the GPU. */
	private final int framesInFlight = Math.clamp(Integer.getInteger("velo.vulkan.frames", 2), 1, 4);
	private final long[] frameSerials = new long[framesInFlight];
	/** One more than the frames in flight: the next image is asked for before the oldest frame is done. */
	private final long[] acquireSemaphores = new long[framesInFlight + 1];
	private final long[] acquireSerials = new long[framesInFlight + 1];
	private long[] rendered = new long[0];
	private int frame;
	private int semaphore;
	private volatile boolean stale = true;
	private VkGpuTextureView shown;
	private int requestedWidth;
	private int requestedHeight;

	// handed between the two threads, guarded by "this"
	private int toPresent = NONE;
	private VkStream.Submission toSubmit;
	private boolean busy;
	private int nextImage = NONE;
	private int nextSemaphore;
	private int presentResult = VK_SUCCESS;
	private boolean closed;
	private final Thread thread;

	private final VkTimerPool timers;

	VkPresenter(VkCore core, VkStream stream, VkTimerPool timers) {
		this.timers = timers;
		this.core = core;
		this.stream = stream;
		for (int i = 0; i < acquireSemaphores.length; i++) {
			acquireSemaphores[i] = semaphore();
		}
		stream.beforeSubmit(this::awaitSubmitted);
		thread = new Thread(this::run, "Velo present");
		thread.setDaemon(true);
		thread.setPriority(Thread.MAX_PRIORITY);
		thread.start();
	}

	private long semaphore() {
		try (MemoryStack stack = stackPush()) {
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateSemaphore(core.device, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, p), "semaphore");
			return p.get(0);
		}
	}

	// ---------------------------------------------------------------- present thread

	private void run() {
		while (true) {
			int image;
			int use;
			VkStream.Submission submission;
			synchronized (this) {
				while (toPresent == NONE && !closed) {
					try {
						wait();
					} catch (InterruptedException e) {
						return;
					}
				}
				if (closed) {
					return;
				}
				image = toPresent;
				toPresent = NONE;
				use = nextSemaphore;
				submission = toSubmit;
			}
			int result = VK_SUCCESS;
			int acquired = NONE;
			try {
				stream.queueSubmit(submission);
				synchronized (this) {
					toSubmit = null;
					notifyAll();
				}
				result = queuePresent(image);
				if (result == VK_SUCCESS) {
					acquired = acquire(acquireSemaphores[use]);
				}
			} catch (RuntimeException e) {
				result = VK_ERROR_UNKNOWN;
			}
			synchronized (this) {
				toSubmit = null;
				presentResult = result;
				nextImage = acquired;
				busy = false;
				notifyAll();
			}
		}
	}

	private int queuePresent(int image) {
		try (MemoryStack stack = stackPush()) {
			VkPresentInfoKHR info = VkPresentInfoKHR.calloc(stack).sType$Default()
					.pWaitSemaphores(stack.longs(rendered[image])).swapchainCount(1)
					.pSwapchains(stack.longs(core.swapchain())).pImageIndices(stack.ints(image));
			int result;
			synchronized (core.presentLock) {
				result = vkQueuePresentKHR(core.presentQueue, info);
			}
			if (result == -4) { // VK_ERROR_DEVICE_LOST
				VkCore.onDeviceLost.run();
			}
			return result;
		}
	}

	/** The next image's index, or NONE. */
	private int acquire(long signal) {
		try (MemoryStack stack = stackPush()) {
			IntBuffer image = stack.mallocInt(1);
			int result = vkAcquireNextImageKHR(core.device, core.swapchain(), 1_000_000_000L, signal, 0, image);
			if (result == VK_SUCCESS) {
				return image.get(0);
			}
			if (result == VK_SUBOPTIMAL_KHR) {
				stale = true; // still usable this once
				return image.get(0);
			}
			if (result == VK_ERROR_OUT_OF_DATE_KHR) {
				stale = true;
			} else if (result != VK_TIMEOUT && result != VK_NOT_READY) {
				check(result, "acquire");
			}
			return NONE;
		}
	}

	/** Until the thread has put its frame on the queue, so a later submission can't overtake it. */
	private synchronized void awaitSubmitted() {
		while (toSubmit != null) {
			try {
				wait();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	/** Waits until the thread has finished with the swapchain. */
	private void idle() {
		int result;
		synchronized (this) {
			while (busy) {
				try {
					wait();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
			result = presentResult;
			presentResult = VK_SUCCESS;
		}
		if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) {
			stale = true;
		} else {
			check(result, "present");
		}
	}

	// ---------------------------------------------------------------- render thread

	void setVsync(boolean vsync) {
		idle();
		dropAcquired();
		core.setVsync(vsync);
		recreated();
	}

	/** The frame's finished picture; shown at the next {@link #endFrame}. */
	void show(VkGpuTextureView view) {
		shown = view;
	}

	/** An image fetched for a swapchain that is going away: its semaphore stays signaled, so replace it. */
	private void dropAcquired() {
		if (nextImage != NONE) {
			vkDeviceWaitIdle(core.device);
			vkDestroySemaphore(core.device, acquireSemaphores[nextSemaphore], null);
			acquireSemaphores[nextSemaphore] = semaphore();
			nextImage = NONE;
		}
	}

	private void recreated() {
		if (core.swapchain() != 0 && rendered.length != core.swapImageCount()) {
			for (long old : rendered) {
				vkDestroySemaphore(core.device, old, null);
			}
			rendered = new long[core.swapImageCount()];
			for (int i = 0; i < rendered.length; i++) {
				rendered[i] = semaphore();
			}
		}
	}

	private boolean ensureSwapchain(int width, int height) {
		if (width <= 0 || height <= 0) {
			return false;
		}
		if (stale || core.swapchain() == 0 || width != requestedWidth || height != requestedHeight) {
			stream.submit(0, 0);
			dropAcquired();
			stale = false;
			if (!core.createSwapchain(width, height)) {
				stale = true;
				return false;
			}
			requestedWidth = width;
			requestedHeight = height;
			recreated();
		}
		return true;
	}

	/** Submits the frame and puts the picture on the screen. */
	void endFrame() {
		VkGpuTextureView view = shown;
		shown = null;
		int image = NONE;
		if (view != null && !view.isClosed()) {
			idle();
			if (ensureSwapchain(view.getWidth(0), view.getHeight(0))) {
				image = takeImage();
			}
		}
		stream.timeFrame(timers, false);
		if (image == NONE) {
			stream.submit(0, 0);
		} else {
			present(view, image);
		}
		frameSerials[frame] = stream.serial() - 1;
		frame = (frame + 1) % framesInFlight;
		// the CPU stays at most framesInFlight - 1 frames ahead
		if (frameSerials[frame] > 0) {
			stream.await(frameSerials[frame], -1);
		}
		stream.collect();
		stream.timeFrame(timers, true);
		stream.frameStats();
	}

	/** The image the thread already fetched, or one fetched now (first frame, or after recreating). */
	private int takeImage() {
		if (nextImage != NONE) {
			int image = nextImage;
			nextImage = NONE;
			semaphore = nextSemaphore;
			return image;
		}
		for (int attempt = 0; attempt < 2; attempt++) {
			semaphore = (semaphore + 1) % acquireSemaphores.length;
			reusable(semaphore);
			int image = acquire(acquireSemaphores[semaphore]);
			if (image != NONE) {
				return image;
			}
			if (!stale || !ensureSwapchain(requestedWidth, requestedHeight)) {
				break;
			}
		}
		return NONE;
	}

	/** A semaphore can signal again once the submission that waited on it is finished. */
	private void reusable(int index) {
		if (acquireSerials[index] > 0) {
			stream.await(acquireSerials[index], -1);
		}
	}

	private void present(VkGpuTextureView view, int index) {
		long image = core.swapImage(index);
		VkCommandBuffer commands = stream.beforeTransfer();
		stream.transferBarrier();
		VkCore.layoutBarrier(commands, image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED,
				VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, 1);
		try (MemoryStack stack = stackPush()) {
			// to the screen upside down relative to memory: targets are laid out like OpenGL's
			VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
			blit.get(0).srcSubresource().set(VK_IMAGE_ASPECT_COLOR_BIT, view.baseMipLevel(), 0, 1);
			blit.get(0).dstSubresource().set(VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1);
			blit.get(0).srcOffsets(0).set(0, view.getHeight(0), 0);
			blit.get(0).srcOffsets(1).set(view.getWidth(0), 0, 1);
			blit.get(0).dstOffsets(0).set(0, 0, 0);
			blit.get(0).dstOffsets(1).set(core.swapWidth(), core.swapHeight(), 1);
			vkCmdBlitImage(commands, view.texture().image.handle(), VK_IMAGE_LAYOUT_GENERAL, image,
					VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_NEAREST);
		}
		VkCore.layoutBarrier(commands, image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
				VK_IMAGE_LAYOUT_PRESENT_SRC_KHR, 1, 1);
		VkStream.Submission submission = stream.finish(acquireSemaphores[semaphore], rendered[index]);
		acquireSerials[semaphore] = submission.serial();
		hand(index, submission);
	}

	/** Gives the thread the frame to submit and show; it then fetches the next image with the next free semaphore. */
	private void hand(int image, VkStream.Submission submission) {
		int next = (semaphore + 1) % acquireSemaphores.length;
		// the semaphore the thread signals next was last waited on by a submission that is done by now (or by this one)
		if (acquireSerials[next] > 0 && acquireSerials[next] < submission.serial()) {
			stream.await(acquireSerials[next], -1);
		}
		synchronized (this) {
			toSubmit = submission;
			toPresent = image;
			nextSemaphore = next;
			busy = true;
			notifyAll();
		}
	}

	void close() {
		idle();
		synchronized (this) {
			closed = true;
			notifyAll();
		}
		vkDeviceWaitIdle(core.device);
		for (long handle : acquireSemaphores) {
			vkDestroySemaphore(core.device, handle, null);
		}
		for (long handle : rendered) {
			vkDestroySemaphore(core.device, handle, null);
		}
		core.releaseWindow();
	}
}

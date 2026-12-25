package net.veloclient.velo.vk.mc;

import com.mojang.blaze3d.buffers.GpuFence;

/** "Everything recorded so far has finished": the submission that will carry it. */
final class VkGpuFenceImpl implements GpuFence {

	private final VkStream stream;
	private final long target;

	VkGpuFenceImpl(VkStream stream) {
		this.stream = stream;
		this.target = stream.serial();
	}

	@Override
	public boolean awaitCompletion(long timeoutNanos) {
		return stream.await(target, timeoutNanos);
	}

	@Override
	public void close() {
	}
}

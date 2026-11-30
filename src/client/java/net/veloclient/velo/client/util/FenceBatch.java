package net.veloclient.velo.client.util;

//? if >=1.21.11 && <26.1 {
import com.mojang.blaze3d.buffers.GpuFence;

/**
 * One OpenGL fence per frame instead of one per buffer ring (1.21.11, 2026-11-30: three glFenceSync a frame cost a
 * measurable slice of the render thread on a CPU-bound scene). Every fence asked for during a frame is the same promise,
 * made when the frame is handed over - or at once if anyone waits on it sooner. A later fence signals later, so waiting
 * on it is never wrong, only a touch longer.
 */
public final class FenceBatch {

	private static final class Frame {
		GpuFence real;
		int open;
	}

	private static Frame current;
	/** Set while the real fence is being created, so the hook lets that call through. */
	private static boolean creating;

	private FenceBatch() {
	}

	/** The stand-in for a new fence, or null when the real one must be made now. */
	public static GpuFence share() {
		if (creating || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return null;
		}
		if (current == null) {
			current = new Frame();
		}
		Frame frame = current;
		frame.open++;
		return new GpuFence() {
			private boolean closed;

			@Override
			public boolean awaitCompletion(long timeout) {
				insert(frame);
				return frame.real == null || frame.real.awaitCompletion(timeout);
			}

			@Override
			public void close() {
				if (!closed) {
					closed = true;
					if (--frame.open == 0 && frame.real != null) {
						frame.real.close();
						frame.real = null;
					}
				}
			}
		};
	}

	private static void insert(Frame frame) {
		if (frame.real != null || frame.open == 0) {
			return;
		}
		creating = true;
		try {
			frame.real = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().createFence();
		} finally {
			creating = false;
		}
		if (current == frame) {
			current = null; // anything asked for after this point needs a later fence
		}
	}

	/** The frame is handed over: make its one fence. */
	public static void endFrame() {
		if (current != null) {
			insert(current);
			current = null;
		}
	}
}
//?} else {
/*public final class FenceBatch {
	private FenceBatch() {
	}
}
*///?}

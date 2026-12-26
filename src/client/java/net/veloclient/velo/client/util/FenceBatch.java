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
				return frame.real == null || await(frame.real, timeout);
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

	private static boolean warned;

	/**
	 * Waits on the real fence. Some AMD drivers answer glClientWaitSync with GL_WAIT_FAILED and no GL error after a long
	 * session (BUG-263, also seen in vanilla code on 26.3), which vanilla turns into a crash. The wait only guards buffer
	 * reuse, so glFinish gives the same guarantee: everything sent so far, this fence included, is done.
	 */
	private static boolean await(GpuFence real, long timeout) {
		try {
			return real.awaitCompletion(timeout);
		} catch (IllegalStateException e) {
			if (!warned) {
				warned = true;
				net.veloclient.velo.VeloClient.LOGGER.warn("GPU fence wait failed ({}), waiting with glFinish instead", e.getMessage());
			}
			org.lwjgl.opengl.GL11.glFinish();
			return true;
		}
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

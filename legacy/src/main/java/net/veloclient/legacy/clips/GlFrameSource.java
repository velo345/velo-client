package net.veloclient.legacy.clips;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Scales the window picture down on the graphics card (flipped on the way, so rows arrive top-down) and reads it
 * into a ring of pixel buffers. A buffer is mapped only when the ring comes round to it again, two captures later,
 * so the render thread never waits for the card.
 */
public final class GlFrameSource implements FrameSource {

	private static final int RING = 3;

	private final int[] buffers = new int[RING];
	private final long[] nanos = new long[RING];
	private final long[] slots = new long[RING];
	private final boolean[] pending = new boolean[RING];
	private final ConcurrentLinkedQueue<ByteBuffer> pool = new ConcurrentLinkedQueue<>();
	private int framebuffer;
	private int renderbuffer;
	private int width;
	private int height;
	private int next;
	private volatile int bytes;

	@Override
	public boolean supported() {
		return GLContext.getCapabilities().OpenGL30;
	}

	@Override
	public void grab(int sourceWidth, int sourceHeight, int w, int h, long frameNanos, long slot, Sink sink) {
		if (w != width || h != height) {
			allocate(w, h);
		}
		int i = next;
		next = (next + 1) % RING;
		if (pending[i]) {
			deliver(i, sink);
		}
		boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		if (scissor) {
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
		}
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
		GL30.glBlitFramebuffer(0, 0, sourceWidth, sourceHeight, 0, height, width, 0, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffers[i]);
		GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, 0L);
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		if (scissor) {
			GL11.glEnable(GL11.GL_SCISSOR_TEST);
		}
		nanos[i] = frameNanos;
		slots[i] = slot;
		pending[i] = true;
	}

	private void deliver(int i, Sink sink) {
		pending[i] = false;
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffers[i]);
		ByteBuffer mapped = GL15.glMapBuffer(GL21.GL_PIXEL_PACK_BUFFER, GL15.GL_READ_ONLY, bytes, null);
		ByteBuffer copy = null;
		if (mapped != null) {
			copy = pool.poll();
			if (copy == null || copy.capacity() != bytes) {
				copy = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
			}
			mapped.limit(bytes).position(0);
			copy.clear();
			copy.put(mapped).flip();
			GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
		}
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
		if (copy != null) {
			sink.accept(copy, width, height, nanos[i], slots[i]);
		}
	}

	private void allocate(int w, int h) {
		release();
		width = w;
		height = h;
		bytes = w * h * 4;
		framebuffer = GL30.glGenFramebuffers();
		renderbuffer = GL30.glGenRenderbuffers();
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
		GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
		GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
		GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, renderbuffer);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		for (int i = 0; i < RING; i++) {
			buffers[i] = GL15.glGenBuffers();
			GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, buffers[i]);
			GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) bytes, GL15.GL_STREAM_READ);
		}
		GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
	}

	@Override
	public void recycle(ByteBuffer buffer) {
		if (buffer.capacity() == bytes && pool.size() < 6) {
			pool.add(buffer);
		}
	}

	@Override
	public void release() {
		if (framebuffer != 0) {
			GL30.glDeleteFramebuffers(framebuffer);
			GL30.glDeleteRenderbuffers(renderbuffer);
			for (int i = 0; i < RING; i++) {
				GL15.glDeleteBuffers(buffers[i]);
				pending[i] = false;
			}
			framebuffer = 0;
		}
		pool.clear();
		width = height = 0;
		next = 0;
	}
}

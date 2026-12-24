package net.veloclient.legacy.clips;

import java.nio.ByteBuffer;

/** Where the recorder gets pictures of finished frames from (OpenGL today, another renderer later). */
public interface FrameSource {

	/** Gets one captured frame: BGRA, top row first. Hand the buffer back with {@link #recycle}. */
	interface Sink {
		void accept(ByteBuffer bgra, int width, int height, long nanos, long slot);
	}

	boolean supported();

	/**
	 * Render thread, with the finished frame on screen: starts copying it (scaled to width x height) and hands
	 * earlier copies the graphics card has finished to {@code sink}. Never waits for the frame just issued.
	 */
	void grab(int sourceWidth, int sourceHeight, int width, int height, long nanos, long slot, Sink sink);

	/** Any thread. */
	void recycle(ByteBuffer buffer);

	/** Render thread: frees the graphics card buffers. */
	void release();
}

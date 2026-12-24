package net.veloclient.legacy.clips;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.function.Consumer;

/** One recording session: a replay buffer that takes frames and saves its end as a clip. */
interface Recorder {

	/** False while the encoder is behind: that frame is not copied at all. */
	boolean wants();

	/** Render thread; the recorder gives the buffer back to the source. */
	void offer(ByteBuffer bgra, int width, int height, long nanos, long slot);

	/** The height frames should be copied at. */
	int height();

	int fps();

	double bufferedSeconds();

	/** {@code done} gets the clip (null: nothing to save), on any thread. */
	void save(String trigger, String server, Consumer<Path> done);

	/** Never blocks the caller. */
	void close();
}

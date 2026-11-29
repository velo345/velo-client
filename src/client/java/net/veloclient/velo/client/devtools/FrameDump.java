package net.veloclient.velo.client.devtools;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dev tool: saves a run of consecutive frames exactly as shown (world + HUD), to find flicker that only lasts a frame.
 * {@code -Dvelo.frameDump=<dir>} starts {@code velo.frameDumpAfter} seconds (default 25) after the world is joined and keeps
 * {@code velo.frameDumpCount} frames (default 150). Each file is raw RGBA, bottom row first: {@code f<frame>_<w>x<h>.rgba};
 * the frame number counts every rendered frame, so a gap in the numbers is a frame the readback had no buffer for.
 */
public final class FrameDump {

	private static final String DIR = System.getProperty("velo.frameDump");
	private static final long AFTER = Long.getLong("velo.frameDumpAfter", 25) * 1_000_000_000L;
	private static final int COUNT = Integer.getInteger("velo.frameDumpCount", 150);
	private static final int HEIGHT = Integer.getInteger("velo.frameDumpHeight", 900);
	private static long joinedAt;
	private static long frame;
	private static int saved;
	private static ExecutorService writer;

	private FrameDump() {
	}

	/** End of every rendered frame (ClipCaptureMixin). */
	public static void onFrame() {
		if (DIR == null || saved >= COUNT) {
			return;
		}
		//? if <26.1 {
		boolean inWorld = net.minecraft.client.MinecraftClient.getInstance().world != null;
		//?} else {
		/*boolean inWorld = net.minecraft.client.Minecraft.getInstance().level != null;
		*///?}
		if (!inWorld) {
			joinedAt = 0;
			return;
		}
		long now = System.nanoTime();
		if (joinedAt == 0) {
			joinedAt = now;
		}
		frame++;
		if (now - joinedAt < AFTER) {
			return;
		}
		if (writer == null) {
			writer = Executors.newSingleThreadExecutor();
		}
		long number = frame;
		boolean ok = net.veloclient.velo.client.clips.FrameCapture.grab((rgba, width, height) -> {
			saved++;
			ByteBuffer copy = ByteBuffer.allocateDirect(rgba.remaining());
			copy.put(rgba.duplicate());
			copy.flip();
			net.veloclient.velo.client.clips.FrameCapture.release(rgba);
			writer.execute(() -> {
				try {
					Path dir = Path.of(DIR);
					Files.createDirectories(dir);
					try (FileChannel out = FileChannel.open(dir.resolve("f" + number + "_" + width + "x" + height + ".rgba"),
							StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
						out.write(copy);
					}
				} catch (Exception e) {
					net.veloclient.velo.VeloClient.LOGGER.warn("frame dump", e);
				}
			});
		}, HEIGHT);
		if (!ok) {
			net.veloclient.velo.VeloClient.LOGGER.info("frame dump: no buffer for frame {}", number);
		}
	}
}

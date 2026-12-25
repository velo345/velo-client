package net.veloclient.velo.client.gui;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reads list icons (packs, mods) off the render thread, so a page with many of them opens without a hitch. */
public final class AsyncIcons {
	private static final ExecutorService POOL = Executors.newFixedThreadPool(2, task -> {
		Thread thread = new Thread(task, "velo-icons");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});

	private AsyncIcons() {
	}

	public static void load(Runnable task) {
		POOL.execute(task);
	}
}

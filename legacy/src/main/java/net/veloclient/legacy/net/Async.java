package net.veloclient.legacy.net;

import net.veloclient.legacy.VeloLegacy;

import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Velo server calls off the render thread; what comes back runs on the client thread at the next tick. */
public final class Async {

	private static final Queue<Runnable> DONE = new ConcurrentLinkedQueue<>();
	private static final ExecutorService IO = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "velo-actions");
		t.setDaemon(true);
		return t;
	});

	private Async() {
	}

	public static <T> void run(Callable<T> call, Consumer<T> ok, Consumer<String> error) {
		IO.execute(() -> {
			try {
				T result = call.call();
				DONE.add(() -> ok.accept(result));
			} catch (Exception e) {
				String message = message(e);
				DONE.add(() -> error.accept(message));
			}
		});
	}

	/** Queues something for the client thread. */
	public static void later(Runnable task) {
		DONE.add(task);
	}

	/** Client thread, once a tick. */
	public static void drain() {
		Runnable task;
		while ((task = DONE.poll()) != null) {
			try {
				task.run();
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Velo: a server reply could not be handled", e);
			}
		}
	}

	/** The server's own words when it said why, otherwise a plain line. */
	static String message(Exception e) {
		if (e instanceof VeloNetwork.HttpStatus h) {
			return h.reason();
		}
		String text = e.getMessage();
		return e instanceof NotConnected && text != null ? text : "Can't reach the Velo server";
	}

	static final class NotConnected extends java.io.IOException {
		NotConnected(String message) {
			super(message);
		}
	}
}

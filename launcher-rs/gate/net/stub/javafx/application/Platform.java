package javafx.application;

/** gate/net only: runLater without a UI toolkit (one thread, in order). */
public final class Platform {
	private static final java.util.concurrent.ExecutorService UI = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "fx");
		t.setDaemon(true);
		return t;
	});

	public static void runLater(Runnable r) {
		UI.execute(r);
	}

	public static void flush() throws Exception {
		UI.submit(() -> { }).get();
	}
}

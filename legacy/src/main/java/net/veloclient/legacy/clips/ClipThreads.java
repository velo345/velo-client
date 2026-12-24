package net.veloclient.legacy.clips;

/** Java 17 stand-in for {@code Thread.ofPlatform()}: the build swaps it into the shared clip sources. */
public final class ClipThreads {

	private String name = "velo-clips";
	private boolean daemon;
	private int priority = Thread.NORM_PRIORITY;

	public static ClipThreads builder() {
		return new ClipThreads();
	}

	public ClipThreads name(String value) {
		name = value;
		return this;
	}

	public ClipThreads daemon() {
		daemon = true;
		return this;
	}

	public ClipThreads priority(int value) {
		priority = value;
		return this;
	}

	public Thread start(Runnable task) {
		Thread thread = new Thread(task, name);
		thread.setDaemon(daemon);
		thread.setPriority(priority);
		thread.start();
		return thread;
	}
}

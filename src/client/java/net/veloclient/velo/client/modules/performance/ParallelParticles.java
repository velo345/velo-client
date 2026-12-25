package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - particle math on several cores. Culling stays where it is on the render thread; the particles that are
 * to be drawn are only noted there, and when the list is large their {@code render} (position, rotation, size, colour,
 * light) is shared with a few worker threads. Each block of particles fills its own arrays and these are appended in
 * the original order, so the result is the same as the serial one. The render thread takes blocks itself and waits for
 * the rest before it goes on: nothing changes the world meanwhile.
 *
 * <p>Only the game's own particle classes, only without unknown mixins on them, only from {@link #MIN} particles on
 * eight processor threads or more. Any error: serial for the rest of the session. -Dvelo.particleThreads=false turns it
 * off, -Dvelo.particleThreadsStats logs, -Dvelo.particleThreadsAB=ms switches on and off in turns. 1.21.10 / 1.21.11.
 */
public final class ParallelParticles {

	/** On a particle submittable: its arrays per layer and its particle count. */
	public interface Output {
		java.util.Map<Object, Object> velo$buffers();

		int velo$particles();

		void velo$particles(int count);
	}

	/** A helper thread; {@code scratch} is its own reused position (ParticleLightPosMixin). */
	public static final class Helper extends Thread {
		public Object scratch;

		Helper(Runnable work, String name) {
			super(work, name);
		}
	}

	private static final boolean KILL = "false".equals(System.getProperty("velo.particleThreads"));
	private static final long AB_MS = Long.getLong("velo.particleThreadsAB", 0L);
	private static final boolean STATS = Boolean.getBoolean("velo.particleThreadsStats");

	private ParallelParticles() {
	}

	//? if >=1.21.9 && <26.1 {
	private static final int MIN = 768;
	private static final int BLOCK = 256;
	private static final int WORKERS = Runtime.getRuntime().availableProcessors() >= 8
			? Math.min(3, Runtime.getRuntime().availableProcessors() / 4) : 0;

	/** Particle Core's mixins on the particle classes (0.3.2). */
	private static final java.util.Set<String> SEEN = java.util.Set.of("ParticleAccessor", "ParticleBrightnessCacheMixin", "ParticleCachePosMixin",
			"ParticleMoveAdjustMixin", "ParticleFrustumBlacklistMixin", "ParticleManagerCreatorMixin", "FireworksSparkParticleMixin");

	private static final class Job {
		net.minecraft.client.particle.BillboardParticle[] particles;
		int count;
		int blocks;
		net.minecraft.client.render.Camera camera;
		float tickDelta;
		net.minecraft.client.particle.BillboardParticleSubmittable[] out;
		final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger(1);
		final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
		volatile Throwable error;

		void run(int block) {
			try {
				var into = out[block];
				for (int i = block * BLOCK, end = Math.min(count, i + BLOCK); i < end; i++) {
					particles[i].render(into, camera, tickDelta);
				}
			} catch (Throwable t) {
				error = t;
			} finally {
				done.incrementAndGet();
			}
		}

		void help() {
			for (int block = next.getAndIncrement(); block < blocks; block = next.getAndIncrement()) {
				run(block);
			}
		}
	}

	private static net.minecraft.client.particle.BillboardParticle[] waiting = new net.minecraft.client.particle.BillboardParticle[1024];
	private static int count;
	private static volatile Job job;
	private static Thread[] threads;
	private static final java.util.ArrayList<net.minecraft.client.particle.BillboardParticleSubmittable> SPARE = new java.util.ArrayList<>();
	private static Boolean allowed;
	private static boolean failed;
	private static long statsAt;
	private static int statParallel;
	private static int statSerial;
	private static long statParallelNanos;
	private static long statSerialNanos;
	private static int statBlocks;
	private static int statOwnBlocks;

	private static final ClassValue<Boolean> OWN = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
				if (!c.getName().startsWith("net.minecraft.") || foreign(c) != null) {
					return false;
				}
			}
			return true;
		}
	};

	private static Class<?> lastType;
	private static boolean lastOwn;

	private static String foreign(Class<?> c) {
		var info = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(c.getName().replace('.', '/'));
		if (info == null) {
			return null;
		}
		for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(info)) {
			String name = mixin.getClassName();
			// looked at: these keep their state per particle or per thread, or only run in the tick
			if (!name.startsWith("net.veloclient.") && !name.startsWith("net.caffeinemc.mods.sodium.")
					&& !name.startsWith("net.caffeinemc.mods.lithium.") && !name.startsWith("net.fabricmc.")
					&& !SEEN.contains(name.substring(name.lastIndexOf('.') + 1)) ) {
				return name;
			}
		}
		return null;
	}

	/** Note a particle for later instead of rendering it now; false = the caller renders it. */
	public static boolean later(net.minecraft.client.particle.BillboardParticle particle) {
		if (!usable()) {
			return false;
		}
		Class<?> type = particle.getClass();
		// particles of one kind come in runs, and ClassValue's lookup showed up in the render thread profile
		if (type != lastType) {
			lastOwn = OWN.get(type);
			lastType = type;
		}
		if (!lastOwn) {
			return false;
		}
		if (count == waiting.length) {
			waiting = java.util.Arrays.copyOf(waiting, count * 2);
		}
		waiting[count++] = particle;
		return true;
	}

	private static boolean usable() {
		if (KILL || failed || WORKERS == 0 || !PerformanceBoostModule.turbo || !PerformanceBoostModule.particleThreads
				|| !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return false;
		}
		if (allowed == null) {
			String reason = null;
			for (Class<?> c : new Class<?>[] {net.minecraft.client.particle.Particle.class, net.minecraft.client.particle.BillboardParticle.class,
					net.minecraft.client.particle.BillboardParticleSubmittable.class}) {
				String by = foreign(c);
				reason = by == null ? reason : by + " on " + c.getName();
			}
			allowed = reason == null;
			net.veloclient.velo.VeloClient.LOGGER.info("[Velo] particles on several cores {}",
					allowed ? "on (" + WORKERS + " helpers)" : "off: " + reason);
		}
		return allowed;
	}

	/** Renders what was noted, in order, into {@code into}. */
	public static void flush(net.minecraft.client.particle.BillboardParticleSubmittable into, net.minecraft.client.render.Camera camera, float tickDelta) {
		int n = count;
		if (n == 0) {
			return;
		}
		count = 0;
		try {
			long started = STATS ? System.nanoTime() : 0L;
			if (n < MIN || failed || AB_MS > 0 && (System.currentTimeMillis() / AB_MS) % 2 != 0) {
				statSerial += n;
				for (int i = 0; i < n; i++) {
					waiting[i].render(into, camera, tickDelta);
				}
				if (STATS) {
					statSerialNanos += System.nanoTime() - started;
				}
				return;
			}
			statParallel += n;
			Job j = new Job();
			j.particles = waiting;
			j.count = n;
			j.blocks = (n + BLOCK - 1) / BLOCK;
			j.camera = camera;
			j.tickDelta = tickDelta;
			while (SPARE.size() < j.blocks - 1) {
				SPARE.add(new net.minecraft.client.particle.BillboardParticleSubmittable());
			}
			j.out = new net.minecraft.client.particle.BillboardParticleSubmittable[j.blocks];
			j.out[0] = into;
			for (int i = 1; i < j.blocks; i++) {
				var spare = SPARE.get(i - 1);
				spare.onFrameEnd();
				j.out[i] = spare;
			}
			job = j;
			wake();
			j.run(0);
			int own = 1;
			for (int block = j.next.getAndIncrement(); block < j.blocks; block = j.next.getAndIncrement()) {
				j.run(block);
				own++;
			}
			statBlocks += j.blocks;
			statOwnBlocks += own;
			while (j.done.get() < j.blocks) {
				Thread.onSpinWait();
			}
			job = null;
			if (j.error != null) {
				// block 0 is already in; the others are done again here, one after another
				failed = true;
				net.veloclient.velo.VeloClient.LOGGER.error("[Velo] particles on several cores failed - one core for this session", j.error);
				for (int i = BLOCK; i < n; i++) {
					waiting[i].render(into, camera, tickDelta);
				}
				return;
			}
			for (int i = 1; i < j.blocks; i++) {
				append((Output) into, (Output) j.out[i]);
			}
			if (STATS) {
				statParallelNanos += System.nanoTime() - started;
			}
		} finally {
			java.util.Arrays.fill(waiting, 0, n, null);
			stats();
		}
	}

	private static void append(Output into, Output from) {
		var target = into.velo$buffers();
		for (var iterator = from.velo$buffers().entrySet().iterator(); iterator.hasNext();) {
			var entry = iterator.next();
			var mine = (ParticleStore) entry.getValue();
			if (mine.velo$count() == 0) {
				continue;
			}
			Object theirs = target.get(entry.getKey());
			if (theirs == null) {
				// the class of these arrays cannot be named from here: hand the whole object over
				target.put(entry.getKey(), entry.getValue());
				iterator.remove();
			} else {
				((ParticleStore.Growable) theirs).velo$append(mine.velo$floats(), mine.velo$ints(), mine.velo$count());
			}
		}
		into.velo$particles(into.velo$particles() + from.velo$particles());
	}

	private static void wake() {
		if (threads == null) {
			threads = new Thread[WORKERS];
			for (int i = 0; i < WORKERS; i++) {
				threads[i] = new Helper(ParallelParticles::work, "Velo particles " + (i + 1));
				threads[i].setDaemon(true);
				threads[i].start();
			}
		}
		for (Thread thread : threads) {
			java.util.concurrent.locks.LockSupport.unpark(thread);
		}
	}

	private static void work() {
		Job last = null;
		while (true) {
			Job now = job;
			if (now == null || now == last) {
				java.util.concurrent.locks.LockSupport.park();
				continue;
			}
			last = now;
			now.help();
		}
	}

	private static void stats() {
		if (STATS && System.currentTimeMillis() - statsAt >= 1000) {
			net.veloclient.velo.VeloClient.LOGGER.info("[particleThreads] shared {} serial {} | ns/particle shared {} serial {} | blocks {} by render thread {}",
					statParallel, statSerial, statParallel == 0 ? 0 : statParallelNanos / statParallel, statSerial == 0 ? 0 : statSerialNanos / statSerial,
					statBlocks, statOwnBlocks);
			statParallelNanos = statSerialNanos = 0;
			statBlocks = statOwnBlocks = 0;
			statsAt = System.currentTimeMillis();
			statParallel = statSerial = 0;
		}
	}
	//?}
}

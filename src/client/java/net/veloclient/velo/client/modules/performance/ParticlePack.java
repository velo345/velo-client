package net.veloclient.velo.client.modules.performance;

import net.veloclient.velo.VeloClient;
import org.lwjgl.system.MemoryUtil;

/**
 * The version-free half of {@link GpuParticles}: the switches, the checks, and a frame's particle arrays packed into two
 * native buffers (3 vec4 and 2 ints per particle, exactly as the game stores them) with every layer starting where a
 * uniform buffer window may start.
 */
public final class ParticlePack {

	static final int QUAD_BYTES = 48;
	static final int EXTRA_BYTES = 8;

	private static final boolean KILL = "false".equals(System.getProperty("velo.gpuParticles"));
	private static final long AB_MS = Long.getLong("velo.gpuParticlesAB", 0L);

	/**
	 * -Dvelo.gpuParticles=force keeps the card-built particles on for AMD / Intel Arc as well. Without it they run on
	 * NVIDIA only: a Radeon RX owner reported every particle invisible, nothing there could be measured or proven, so
	 * those cards use the game's own path.
	 */
	private static final boolean FORCE = "force".equals(System.getProperty("velo.gpuParticles"));

	/** Null when this card may build particles itself; else the reason it keeps the normal path. */
	static String vendorGate(String name) {
		if (!AutoVulkan.goodVulkanGpu(name)) {
			// integrated / unknown / software GPUs: vanilla's path (unmeasured there - never risk it)
			return "not a known dedicated GPU (" + name + ")";
		}
		String n = name.toLowerCase(java.util.Locale.ROOT);
		boolean nvidia = n.contains("nvidia") || n.contains("geforce") || n.contains("rtx") || n.contains("gtx") || n.contains("quadro");
		VeloClient.LOGGER.info("[Velo] GPU particles: card '{}' ({})", name, nvidia ? "NVIDIA" : FORCE ? "forced on" : "not NVIDIA");
		return nvidia || FORCE ? null : "AMD / Intel card (" + name + "): normal particle path (-Dvelo.gpuParticles=force to try the GPU path)";
	}

	static boolean failed;
	/** Particles per draw, and the step a draw's first particle must be a multiple of. */
	static int window;
	private static int step;

	java.nio.ByteBuffer quads;
	java.nio.ByteBuffer extra;
	int[] start = new int[8];
	int[] count = new int[8];
	private ParticleStore[] stores = new ParticleStore[8];
	int layers;
	int total;
	int largestDraw;

	static boolean wanted() {
		return !KILL && !failed && PerformanceBoostModule.turbo && PerformanceBoostModule.gpuParticles
				&& !net.veloclient.velo.client.util.IrisPack.inUse() && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()
				&& (AB_MS <= 0 || (System.currentTimeMillis() / AB_MS) % 2 == 0);
	}

	/** False if the card's uniform offset alignment leaves no room for a draw. */
	static boolean size(int uniformAlignment) {
		int align = Math.max(16, uniformAlignment);
		int quadStep = align / gcd(align, QUAD_BYTES);
		int extraStep = align / gcd(align, EXTRA_BYTES);
		step = quadStep / gcd(quadStep, extraStep) * extraStep;
		if ((step & 1) != 0) {
			step *= 2; // the shader reads two particles' colour and light from one vector
		}
		window = 65536 / QUAD_BYTES / step * step;
		return window > 0;
	}

	private static int gcd(int a, int b) {
		return b == 0 ? a : gcd(b, a % b);
	}

	/** A mixin from another mod (not Velo, not Sodium) on the class: it may expect the normal path. */
	static String foreignMixin(Class<?> c) {
		var info = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(c.getName().replace('.', '/'));
		if (info == null) {
			return null;
		}
		for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(info)) {
			String name = mixin.getClassName();
			if (!name.startsWith("net.veloclient.") && !name.startsWith("net.caffeinemc.mods.sodium.")) {
				return "mixin " + name + " on " + c.getName();
			}
		}
		return null;
	}

	static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("particles", t);
			VeloClient.LOGGER.error("[Velo] GPU particles failed - back to the normal path for this session", t);
		}
	}

	void begin() {
		layers = 0;
		total = 0;
		largestDraw = 0;
	}

	void add(ParticleStore store, int particles) {
		if (layers == start.length) {
			start = java.util.Arrays.copyOf(start, layers * 2);
			count = java.util.Arrays.copyOf(count, layers * 2);
			stores = java.util.Arrays.copyOf(stores, layers * 2);
		}
		stores[layers] = store;
		start[layers] = total;
		count[layers] = particles;
		layers++;
		total += (particles + step - 1) / step * step;
		largestDraw = Math.max(largestDraw, Math.min(particles, window));
	}

	/** Bulk copies, no loop over the particles; both buffers end up ready to upload. */
	void copy() {
		quads = scratch(quads, total * QUAD_BYTES);
		extra = scratch(extra, total * EXTRA_BYTES);
		var floats = quads.asFloatBuffer();
		var ints = extra.asIntBuffer();
		for (int i = 0; i < layers; i++) {
			floats.put(start[i] * 12, stores[i].velo$floats(), 0, count[i] * 12);
			ints.put(start[i] * 2, stores[i].velo$ints(), 0, count[i] * 2);
			stores[i] = null;
		}
		quads.limit(total * QUAD_BYTES);
		extra.limit(total * EXTRA_BYTES);
	}

	/** Buffer sizes with a whole window of room behind the last particle (every draw binds a whole window). */
	long quadBytes() {
		return (long) (total + window) * QUAD_BYTES;
	}

	long extraBytes() {
		return (long) (total + window) * EXTRA_BYTES;
	}

	static int roomFor(long need) {
		return (int) (Long.highestOneBit(need - 1) << 1);
	}

	private static java.nio.ByteBuffer scratch(java.nio.ByteBuffer buffer, int need) {
		if (buffer == null || buffer.capacity() < need) {
			if (buffer != null) {
				MemoryUtil.memFree(buffer);
			}
			buffer = MemoryUtil.memAlloc(Math.max(16 * 1024, need * 2));
		}
		buffer.clear();
		return buffer;
	}
}

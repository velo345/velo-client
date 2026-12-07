package net.veloclient.velo.client.util;

import com.google.gson.JsonArray;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * "What costs FPS" for {@link PerfTelemetry}: a low-priority daemon thread that reads the render thread's stack a few
 * dozen times a second during short windows of play and counts each sample as a bucket (terrain, entities, ..., waiting
 * for the GPU), as the mod whose code it was in, as the Velo part where that mod is Velo, and as one hot method. Only
 * those counts are kept - no stacks, no line numbers. The pause is stretched so that reading stacks never takes more
 * than about 0.5 % of the time, and any failure stops it for the session.
 */
final class PerfSampler {

	/** Read by GpuUtilizationTimingMixin: vanilla only times the GPU while something asks for it. */
	static volatile boolean gpuTiming;
	/** Set by the tick events: a sample taken now is client tick work. */
	static volatile boolean inTick;
	/** Set by PerfTelemetry: take samples now. */
	static volatile boolean sampling;

	private static final long MIN_PAUSE_MS = 35;
	/** A mod class further down than this is a wrapper around vanilla work, not the cost itself. */
	private static final int OWNER_DEPTH = 14;
	/** The same for code a mod added to a game method ({@code @Inject}). */
	private static final int MIXIN_DEPTH = 3;
	private static final String[] NEVER_OWNERS = {"java.", "jdk.", "sun.", "com.sun.", "com.mojang.", "net.minecraft.",
			"net.fabricmc.", "org.spongepowered.", "com.llamalad7.", "org.lwjgl.", "org.joml.", "it.unimi.", "com.google.",
			"io.netty.", "org.apache.", "org.slf4j.", "oshi.", "ca.weblite."};

	private final Thread game;
	private final Map<String, Integer> buckets = new HashMap<>();
	private final Map<String, Integer> mods = new HashMap<>();
	private final Map<String, Integer> velo = new HashMap<>();
	private final Map<String, Integer> hot = new HashMap<>();
	private final Map<String, String> readable = new HashMap<>();
	private final Map<String, String> classBucket = new HashMap<>();
	private final Map<String, String> classMod = new HashMap<>();
	private final Map<String, String> moduleClasses = new HashMap<>();
	private final Map<String, String> prefixRules = new HashMap<>();
	private final Map<String, String> methodRules = new HashMap<>();
	private final Map<String, String> yarn = new HashMap<>();
	private final List<ModContainer> candidates = new ArrayList<>();
	private int samples;
	private long samplingNanos;
	private volatile boolean stopped;

	PerfSampler(Thread game, Map<String, String> moduleClasses) {
		this.game = game;
		this.moduleClasses.putAll(moduleClasses);
	}

	void start() {
		Thread thread = new Thread(this::run, "velo-perf-sampler");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY + 1);
		thread.start();
	}

	void stop() {
		stopped = true;
		sampling = false;
		gpuTiming = false;
	}

	private void run() {
		try {
			load();
			while (!stopped) {
				if (!sampling) {
					Thread.sleep(200);
					continue;
				}
				long from = System.nanoTime();
				StackTraceElement[] stack = game.getStackTrace();
				boolean tick = inTick;
				long cost = System.nanoTime() - from;
				// uneven pauses, so the samples don't lock onto the frame or tick rhythm
				long pause = Math.max(MIN_PAUSE_MS, cost * 200 / 1_000_000) + (from >>> 10) % 17;
				if (stack.length > 0 && sampling) {
					synchronized (this) {
						samplingNanos += cost;
						count(stack, tick);
					}
				}
				Thread.sleep(pause);
			}
		} catch (Throwable t) {
			stop();
		}
	}

	private void load() throws java.io.IOException {
		resource("buckets.txt", (bucket, key) -> {
			if (key.startsWith("@")) {
				methodRules.put(key.substring(1), bucket);
			} else {
				prefixRules.put(key, bucket);
			}
		});
		if ("intermediary".equals(FabricLoader.getInstance().getMappingResolver().getCurrentRuntimeNamespace())) {
			resource("yarn-classes.txt", (number, name) -> yarn.put("class_" + number, name));
		}
		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			String id = mod.getMetadata().getId();
			if (!id.equals("minecraft") && !id.equals("java") && !id.equals("fabricloader") && !id.equals("mixinextras")
					&& !id.startsWith("fabric-")) {
				candidates.add(mod);
			}
		}
	}

	private static void resource(String name, BiConsumer<String, String> line) throws java.io.IOException {
		try (var in = PerfSampler.class.getResourceAsStream("/assets/velo-client/perf/" + name)) {
			if (in == null) {
				throw new java.io.IOException(name + " is missing");
			}
			var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			for (String s = reader.readLine(); s != null; s = reader.readLine()) {
				int space = s.indexOf(' ');
				if (space > 0 && !s.startsWith("#")) {
					line.accept(s.substring(0, space), s.substring(space + 1).trim());
				}
			}
		}
	}

	private void count(StackTraceElement[] stack, boolean tick) {
		samples++;
		String bucket = bucketOf(stack, tick);
		buckets.merge(bucket, 1, Integer::sum);
		if (bucket.equals("gpu-wait") || bucket.equals("frame-limit")) {
			return;
		}
		String mod = ownerOf(stack);
		mods.merge(mod, 1, Integer::sum);
		if (mod.startsWith("velo-")) {
			velo.merge(veloPart(stack), 1, Integer::sum);
		}
		for (StackTraceElement frame : stack) {
			String name = frame.getClassName();
			if (!name.startsWith("java.") && !name.startsWith("jdk.") && !name.startsWith("sun.") && !name.startsWith("org.lwjgl.system.")) {
				hot.merge(hotName(frame), 1, Integer::sum);
				break;
			}
		}
	}

	private String bucketOf(StackTraceElement[] stack, boolean tick) {
		for (int i = 0; i < Math.min(8, stack.length); i++) {
			String rule = methodRules.get(stack[i].getMethodName());
			if (rule != null && stack[i].getClassName().startsWith("org.lwjgl.")) {
				return rule;
			}
		}
		if (tick) {
			return "client-tick";
		}
		for (StackTraceElement frame : stack) {
			String found = classBucket.computeIfAbsent(frame.getClassName(), this::match);
			if (!found.isEmpty()) {
				return found;
			}
		}
		String top = stack[0].getClassName();
		return top.equals("jdk.internal.misc.Unsafe") && stack[0].getMethodName().equals("park")
				|| top.startsWith("java.lang.Thread") && stack[0].getMethodName().startsWith("sleep") ? "waiting" : "other";
	}

	/** The longest rule prefix this class starts with, "" when none. */
	private String match(String className) {
		String name = readable(className);
		String best = "";
		int length = 0;
		for (var rule : prefixRules.entrySet()) {
			if (rule.getKey().length() > length && name.startsWith(rule.getKey())) {
				best = rule.getValue();
				length = rule.getKey().length();
			}
		}
		return best;
	}

	/** Runtime class name -> readable one without "net.minecraft." (1.21.x release jars run with class_123 names). */
	private String readable(String className) {
		return readable.computeIfAbsent(className, c -> {
			int hidden = c.indexOf("$$");
			String name = hidden > 0 ? c.substring(0, hidden) : c;
			int inner = name.indexOf('$');
			if (inner > 0) {
				name = name.substring(0, inner);
			}
			if (!name.startsWith("net.minecraft.")) {
				return name;
			}
			String mapped = yarn.get(name.substring(name.lastIndexOf('.') + 1));
			return mapped != null ? mapped : name.substring("net.minecraft.".length());
		});
	}

	private String ownerOf(StackTraceElement[] stack) {
		for (int i = 0; i < Math.min(OWNER_DEPTH, stack.length); i++) {
			String mixin = i < MIXIN_DEPTH ? mixinOwner(stack[i].getMethodName()) : null;
			if (mixin != null) {
				return mixin;
			}
			String name = stack[i].getClassName();
			if (!never(name)) {
				String mod = classMod.computeIfAbsent(name, this::modOf);
				if (!mod.isEmpty()) {
					return mod;
				}
			}
		}
		return "minecraft";
	}

	private static boolean never(String className) {
		for (String prefix : NEVER_OWNERS) {
			if (className.startsWith(prefix)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Mixin names injected methods "kind$abc000$modid$name" (the three letters differ from PC to PC): {kind, mod id,
	 * name}, or null for any other method.
	 */
	private static String[] injected(String method) {
		if (method.indexOf('$') < 0) {
			return null;
		}
		String[] parts = method.split("\\$");
		for (int i = 1; i + 1 < parts.length; i++) {
			if (parts[i].length() == 6 && parts[i].matches("[a-z]{3}[0-9]{3}")) {
				return new String[] {parts[0], parts[i + 1], parts[parts.length - 1]};
			}
		}
		return null;
	}

	/**
	 * The mod whose added code this frame is. Only {@code @Inject} handlers count: wrappers and redirects mostly pass the
	 * call on, and as stacks are only read at safepoints, a small wrapper inside a hot game loop would be charged with the
	 * whole loop. What such code does in the mod's own classes is still found through those classes.
	 */
	private static String mixinOwner(String method) {
		String[] parts = injected(method);
		return parts != null && parts[0].equals("handler") && !parts[1].startsWith("fabric-")
				&& FabricLoader.getInstance().isModLoaded(parts[1]) ? parts[1] : null;
	}

	/** The mod (outermost jar) a class file belongs to, "" when it is none's. */
	private String modOf(String className) {
		int hidden = className.indexOf("$$");
		String file = (hidden > 0 ? className.substring(0, hidden) : className).replace('.', '/') + ".class";
		for (ModContainer mod : candidates) {
			if (mod.findPath(file).isPresent()) {
				ModContainer outer = mod;
				while (outer.getContainingMod().isPresent()) {
					outer = outer.getContainingMod().get();
				}
				return outer.getMetadata().getId();
			}
		}
		return "";
	}

	/** Which Velo part: the module's id, else the Velo class that was working. */
	private String veloPart(StackTraceElement[] stack) {
		String first = null;
		for (int i = 0; i < Math.min(OWNER_DEPTH, stack.length); i++) {
			String name = stack[i].getClassName();
			if (name.startsWith("net.veloclient.")) {
				int inner = name.indexOf('$');
				String outer = inner > 0 ? name.substring(0, inner) : name;
				String module = moduleClasses.get(outer);
				if (module != null) {
					return module;
				}
				if (first == null) {
					first = "velo:" + outer.substring(outer.lastIndexOf('.') + 1);
				}
			}
		}
		if (first != null) {
			return first;
		}
		for (int i = 0; i < Math.min(MIXIN_DEPTH, stack.length); i++) {
			String[] parts = injected(stack[i].getMethodName());
			if (parts != null && parts[1].startsWith("velo-")) {
				return "velo:@" + parts[2];
			}
		}
		return "velo:mixin";
	}

	private String hotName(StackTraceElement frame) {
		String name = readable(frame.getClassName());
		if (name.startsWith("net.veloclient.velo.")) {
			name = "velo." + name.substring("net.veloclient.velo.".length());
		}
		String[] parts = injected(frame.getMethodName());
		String method = parts == null ? frame.getMethodName() : "@" + parts[1] + "." + parts[2];
		String key = (name + ":" + method).replaceAll("[^A-Za-z0-9_.:@-]", ".");
		return key.length() > 96 ? key.substring(key.length() - 96) : key;
	}

	synchronized int samples() {
		return samples;
	}

	/** Average time one stack read took, microseconds (an upper bound of what it held the render thread up). */
	synchronized long sampleMicros() {
		return samples == 0 ? 0 : samplingNanos / samples / 1000;
	}

	/** Share of the samples that were waiting for the graphics card, percent. */
	synchronized double share(String bucket) {
		return samples == 0 ? 0 : buckets.getOrDefault(bucket, 0) * 100.0 / samples;
	}

	synchronized JsonArray buckets(String extra, double extraShare) {
		Map<String, Double> shares = shares(buckets);
		if (extraShare >= 0.05) {
			shares.put(extra, extraShare);
		}
		return top(shares, 14);
	}

	synchronized JsonArray mods() {
		return top(shares(mods), 10);
	}

	synchronized JsonArray veloParts() {
		return top(shares(velo), 10);
	}

	synchronized JsonArray hot() {
		return top(shares(hot), 15);
	}

	private Map<String, Double> shares(Map<String, Integer> counts) {
		Map<String, Double> out = new HashMap<>();
		counts.forEach((k, v) -> out.put(k, v * 100.0 / Math.max(1, samples)));
		return out;
	}

	/** [["name", percent], ...], biggest first. */
	private static JsonArray top(Map<String, Double> shares, int count) {
		JsonArray out = new JsonArray();
		shares.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(count).forEach(e -> {
			JsonArray entry = new JsonArray();
			entry.add(e.getKey());
			entry.add(Math.round(e.getValue() * 10) / 10.0);
			out.add(entry);
		});
		return out;
	}
}

package net.veloclient.velo.shaderpack.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.VeloShaderPasses;
import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.module.SafetyTag;
import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * Experimental (dev builds, 26.2): runs shader packs from {@code <game dir>/shaderpacks} on the Vulkan renderer.
 * Today that means the pack's screen passes (deferred, composite, final) - its geometry programs don't run yet, so
 * packs whose look depends on them are refused unless "Run partial packs" is on. Every failure falls back to the
 * normal picture with a message; nothing here may crash the game.
 */
public final class ShaderPackModule extends AbstractModule implements Configurable {

	private static final String NONE = "None";

	private String packName = NONE;
	private boolean allowPartial;

	private volatile LoadedPack loaded;
	private volatile String status = "No pack selected";
	private PackRenderer renderer;
	/** Created, its SPIR-V being compiled off-thread / its pipelines being created a few per frame. */
	private PackRenderer pending;
	private long pendingStart;
	private long longestStepNanos;
	private long createNanos;
	private volatile boolean prewarmDone;
	private volatile int prewarmTotal;
	private final java.util.concurrent.atomic.AtomicInteger prewarmCount = new java.util.concurrent.atomic.AtomicInteger();
	private volatile int prewarmCompiled;
	private static net.veloclient.velo.shaderpack.SpirvCache spirv;
	private boolean rendererFailed;
	private volatile int loadToken;

	public ShaderPackModule() {
		super("shader-packs", "Shader Packs (Experimental)",
				"Experimental: runs shader packs (the common shaders/ pack format) on the Vulkan renderer. Screen effects only for now - "
						+ "packs that need their terrain programs are refused or look wrong. Unsupported packs fall back to the normal picture.",
				ModuleCategory.RENDERING, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public boolean beta() {
		return true;
	}

	static Path folder() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
	}

	/** Pack folders and zips in the shaderpacks folder. */
	static List<String> available() {
		List<String> names = new ArrayList<>();
		names.add(NONE);
		Path dir = folder();
		if (Files.isDirectory(dir)) {
			try (Stream<Path> list = Files.list(dir)) {
				list.filter(p -> Files.isDirectory(p) || p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"))
						.map(p -> p.getFileName().toString()).sorted().forEach(names::add);
			} catch (java.io.IOException e) {
				VeloClient.LOGGER.warn("Shader packs: can't list {}", dir, e);
			}
		}
		return names;
	}

	@Override
	public void onEnable() {
		net.veloclient.velo.client.modules.rendering.PackVulkan.active = true;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.spirvCache = spirv()::lookup;
		load();
	}

	static synchronized net.veloclient.velo.shaderpack.SpirvCache spirv() {
		if (spirv == null) {
			spirv = new net.veloclient.velo.shaderpack.SpirvCache(net.veloclient.velo.config.VeloPaths.root().resolve("cache").resolve("shaderpack-spirv"));
		}
		return spirv;
	}

	@Override
	public void onDisable() {
		net.veloclient.velo.client.modules.rendering.PackVulkan.active = false;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.spirvCache = null;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState = null;
		loadToken++;
		loaded = null;
		VeloShaderPasses.packHook = null;
		stopTerrain();
		Minecraft.getInstance().execute(this::closeRenderer);
	}

	/** Terrain back to Sodium's own shaders (and the chunk meshes without face codes). */
	private static void stopTerrain() {
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook = null;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities = null;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hideClouds = false;
		if (net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.encodeFaces) {
			net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.encodeFaces = false;
			Minecraft.getInstance().execute(net.veloclient.velo.client.modules.performance.PerformanceBoostModule::reloadRendering);
		}
	}

	private void closeRenderer() {
		if (pending != null) {
			try {
				pending.close();
			} catch (RuntimeException e) {
				VeloClient.LOGGER.warn("Shader packs: closing the renderer failed", e);
			}
			pending = null;
		}
		if (renderer != null) {
			try {
				renderer.close();
			} catch (RuntimeException e) {
				VeloClient.LOGGER.warn("Shader packs: closing the renderer failed", e);
			}
			renderer = null;
		}
	}

	/** Reads + translates the selected pack off the render thread, then installs it. */
	private void load() {
		int token = ++loadToken;
		loaded = null;
		VeloShaderPasses.packHook = null;
		stopTerrain();
		Minecraft.getInstance().execute(this::closeRenderer);
		if (NONE.equals(packName)) {
			status = "No pack selected - put packs into " + folder();
			return;
		}
		Path path = folder().resolve(packName);
		status = "Loading " + packName + "...";
		registerBiomes();
		CompletableFuture.supplyAsync(() -> LoadedPack.load(path, Map.of())).whenComplete((pack, error) -> Minecraft.getInstance().execute(() -> {
			if (token != loadToken || !isEnabled()) {
				return;
			}
			if (error != null) {
				refuse("couldn't read " + packName + ": " + error);
				return;
			}
			VeloClient.LOGGER.info("Shader packs: {}", pack.summary());
			for (String note : pack.notes) {
				VeloClient.LOGGER.info("Shader packs:   {}", note);
			}
			if (pack.status == LoadedPack.Status.UNSUPPORTED || (pack.status == LoadedPack.Status.PARTIAL && !allowPartial)) {
				refuse(pack.summary());
				return;
			}
			if (!PackGpu.available()) {
				refuse(PackGpu.UNAVAILABLE);
				return;
			}
			// this version runs only the screen passes (PackGpu.GEOMETRY): a pack with terrain programs is partial here
			if (!PackGpu.GEOMETRY && !pack.geometryPrograms.isEmpty() && !allowPartial) {
				refuse(pack.name + ": " + PackGpu.LIMITS);
				return;
			}
			install(pack);
		}));
	}

	private void refuse(String why) {
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState = "refused";
		status = "Not running: " + why;
		VeloClient.LOGGER.warn("Shader packs: {}", status);
		NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Shader pack not loaded",
				shorten(why) + " - showing the normal picture.", 9000, null, null, null));
	}

	private static String shorten(String s) {
		return s.length() > 180 ? s.substring(0, 177) + "..." : s;
	}

	private void install(LoadedPack pack) {
		// Velo Shaders and a pack can't both own the frame
		ModuleRegistry.get("velo-shaders").ifPresent(m -> {
			if (m.isEnabled()) {
				m.setEnabled(false);
				NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Velo Shaders turned off",
						"A shader pack is running instead.", 5000, null, null, null));
			}
		});
		loaded = pack;
		rendererFailed = false;
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState = "preparing";
		// (face codes in the chunk meshes only once the pack runs: Sodium's own shader multiplies the vertex alpha in,
		// cut-out blocks would vanish while the pack is still being compiled)
		// the pack draws its own clouds (in a screen pass) when its properties turn the vanilla ones off
		net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hideClouds = "off".equalsIgnoreCase(pack.properties.getOrDefault("clouds", "").trim());
		status = "Preparing " + pack.name + "...";
		VeloShaderPasses.packHook = new VeloShaderPasses.PackHook() {
			@Override
			public boolean render(RenderTarget main) {
				return renderFrame(main);
			}

			@Override
			public void afterHand(RenderTarget main) {
				afterHandFrame(main);
			}
		};
	}

	/** Render thread, right after the level is drawn. */
	private boolean renderFrame(RenderTarget main) {
		LoadedPack pack = loaded;
		if (pack == null || rendererFailed || !isEnabled()) {
			return false;
		}
		try {
			if (renderer == null) {
				// the normal picture keeps going until the pack is compiled: SPIR-V off-thread, then the pipelines a few per frame
				if (pending == null) {
					pendingStart = System.nanoTime();
					long t = System.nanoTime();
					pending = PackRenderer.create(pack);
					createNanos = System.nanoTime() - t;
					longestStepNanos = 0;
					startPrewarm(pending, pack, loadToken);
					return false;
				}
				if (!prewarmDone) {
					return false;
				}
				long t = System.nanoTime();
				boolean done = pending.finishCompile(6_000_000L);
				longestStepNanos = Math.max(longestStepNanos, System.nanoTime() - t);
				if (!done) {
					status = "Preparing " + pack.name + ": " + pending.pipelinesLeft() + " pipelines left";
					return false;
				}
				String slowest = pending.slowestPipeline();
				renderer = pending;
				pending = null;
				spirv().releaseMemory();
				if (renderer.terrain() != null && pack.geometryProgram(LoadedPack.TERRAIN_CHAIN.toArray(new String[0])) != null) {
					// the pack's terrain program needs face directions and block codes in the chunk meshes
					net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.encodeFaces = true;
					net.veloclient.velo.client.modules.performance.PerformanceBoostModule.reloadRendering();
				}
				net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.packState = "running";
				net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.hook = renderer.terrain();
				net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities = renderer.entities();
				status = (pack.status == LoadedPack.Status.PARTIAL ? "Running (partial): " : "Running: ") + pack.summary()
						+ (PackGpu.LIMITS.isEmpty() ? "" : " - " + PackGpu.LIMITS);
				VeloClient.LOGGER.info("Shader packs: {} ready after {} ms ({} of {} programs compiled now, the rest from the cache; render "
						+ "thread: creating it {} ms, longest pipeline step {} ms, slowest pipeline {})", pack.name, (System.nanoTime() - pendingStart) / 1_000_000,
						prewarmCompiled, prewarmTotal, createNanos / 1_000_000, longestStepNanos / 1_000_000, slowest);
			}
			renderer.render(main);
			return true;
		} catch (Throwable t) {
			rendererFailed = true;
			VeloShaderPasses.packHook = null;
			stopTerrain();
			VeloClient.LOGGER.error("Shader packs: {} failed - back to the normal picture", pack.name, t);
			closeRenderer();
			refuse(pack.name + " failed while drawing: " + t.getMessage());
			return false;
		}
	}

	/** After the hand: the pack's composite passes (a no-op when they already ran this frame). */
	private void afterHandFrame(RenderTarget main) {
		LoadedPack pack = loaded;
		if (renderer == null || pack == null || rendererFailed || !isEnabled()) {
			return;
		}
		try {
			renderer.afterHand(main);
		} catch (Throwable t) {
			rendererFailed = true;
			VeloShaderPasses.packHook = null;
			stopTerrain();
			VeloClient.LOGGER.error("Shader packs: {} failed - back to the normal picture", pack.name, t);
			closeRenderer();
			refuse(pack.name + " failed while drawing: " + t.getMessage());
		}
	}

	/** GLSL -> SPIR-V for every source of the pack, on two worker threads (cached on disk for the next time). */
	private void startPrewarm(PackRenderer r, LoadedPack pack, int token) {
		prewarmDone = false;
		prewarmCount.set(0);
		prewarmCompiled = 0;
		if (!PackGpu.SPIRV_CACHE) {
			// this version compiles the pipelines asynchronously itself (PackGpu.startAll)
			prewarmDone = true;
			return;
		}
		var global = net.minecraft.client.renderer.ShaderDefines.builder().define("gl_VertexID", "gl_VertexIndex")
				.define("gl_InstanceID", "gl_InstanceIndex").build();
		// one job per distinct source (many pipelines share a wrapped program)
		Map<String, String[]> unique = new java.util.LinkedHashMap<>();
		for (Map.Entry<net.minecraft.resources.Identifier, String> e : r.sources().entrySet()) {
			String path = e.getKey().getPath();
			String full = PackGpu.injectDefines(e.getValue(), global);
			unique.putIfAbsent(full, new String[] {full, path.endsWith("_f") ? "f" : "v", e.getKey().toDebugFileName()});
		}
		List<String[]> jobs = new ArrayList<>(unique.values());
		prewarmTotal = jobs.size();
		var cache = spirv();
		long uncached = jobs.stream().filter(j -> !cache.has(j[0])).count();
		if (uncached > 4) {
			NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Preparing " + pack.name,
					"Compiling its shaders - the normal picture stays until it's ready.", 6000, null, null, null));
		}
		java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger compiled = new java.util.concurrent.atomic.AtomicInteger();
		int threads = 2;
		java.util.concurrent.atomic.AtomicInteger running = new java.util.concurrent.atomic.AtomicInteger(threads);
		for (int t = 0; t < threads; t++) {
			Thread worker = new Thread(() -> {
				try (var compiler = new net.veloclient.velo.shaderpack.SpirvCache.Compiler()) {
					int i;
					while ((i = next.getAndIncrement()) < jobs.size() && token == loadToken) {
						String[] j = jobs.get(i);
						if (!cache.has(j[0])) {
							cache.compile(compiler, j[0], j[1].equals("f"), j[2]);
							compiled.incrementAndGet();
						} else {
							cache.touch(j[0]);
						}
						int n = prewarmCount.incrementAndGet();
						if (token == loadToken) {
							status = "Compiling " + pack.name + ": " + n + "/" + jobs.size() + " programs";
						}
					}
				} catch (Throwable ex) {
					VeloClient.LOGGER.warn("Shader packs: off-thread compile stopped ({}) - the rest compiles on the render thread", ex.toString());
				} finally {
					if (running.decrementAndGet() == 0) {
						cache.trim();
						prewarmCompiled = compiled.get();
						if (token == loadToken) {
							prewarmDone = true;
						}
					}
				}
			}, "Velo shader pack compile " + t);
			worker.setDaemon(true);
			worker.setPriority(Thread.MIN_PRIORITY);
			worker.start();
		}
	}

	@Override
	public List<ConfigField> configFields() {
		List<ConfigField> fields = new ArrayList<>();
		fields.add(new ConfigField.HeaderField(shorten(status)));
		fields.add(new ConfigField.ChoiceField("Pack", available(), () -> packName, v -> {
			boolean changed = !v.equals(packName);
			packName = v;
			if (changed && isEnabled()) {
				load();
			}
		}));
		fields.add(new ConfigField.ToggleField("Run Partial Packs", () -> allowPartial, v -> {
			boolean changed = v != allowPartial;
			allowPartial = v;
			if (changed && isEnabled()) {
				load();
			}
		}));
		fields.add(new ConfigField.ActionButtonField("Reload Pack", () -> {
			if (isEnabled()) {
				load();
			}
		}));
		fields.add(new ConfigField.ActionButtonField("Open Shader Packs Folder", () -> {
			try {
				Files.createDirectories(folder());
				net.veloclient.velo.client.gui.FileManagerOpener.open(folder().toFile(), msg -> { });
			} catch (Exception e) {
				VeloClient.LOGGER.warn("Shader packs: can't open the folder", e);
			}
		}));
		return fields;
	}

	/** BIOME_ constants: the vanilla biome keys' paths (their values - field names are obfuscated on older versions). */
	private static void registerBiomes() {
		if (!net.veloclient.velo.shaderpack.PackOptions.BIOME_IDS.isEmpty()) {
			return;
		}
		java.util.List<String> paths = new java.util.ArrayList<>();
		try {
			for (java.lang.reflect.Field f : net.minecraft.world.level.biome.Biomes.class.getFields()) {
				if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.get(null) instanceof net.minecraft.resources.ResourceKey<?> key) {
					paths.add(key.identifier().getPath());
				}
			}
		} catch (ReflectiveOperationException e) {
			return;
		}
		net.veloclient.velo.shaderpack.PackOptions.registerBiomes(paths);
	}
}

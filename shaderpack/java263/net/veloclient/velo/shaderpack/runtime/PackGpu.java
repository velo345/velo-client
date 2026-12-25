package net.veloclient.velo.shaderpack.runtime;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.VeloClient;

/**
 * 26.3 (com.mojang.renderpearl) side of the render-API calls that differ from 26.2 (shaderpack/java262): textures are
 * uniforms of a sampler type, passes take compiled pipelines, pipelines compile asynchronously (compilePipeline returns
 * a future - the pack's pipelines compile on the background executor while the normal picture keeps going), pass
 * descriptors have a builder. The compiled pipelines are kept here (vanilla's pipeline cache only knows resource-pack
 * shaders).
 *
 * <p>Terrain, water and shadow programs run through VeloShadowPackTerrainMixin / VeloShadowSodiumMixin (passes of our own
 * around the game's main pass). Not wired on 26.3 yet: entity, hand, sky, weather and particle programs (26.3 draws all
 * features in one shared pass, without 26.2's PreparedRenderType.drawFromBuffer).
 */
public final class PackGpu {

	public static final boolean GEOMETRY = true;
	public static final boolean SPIRV_CACHE = false;
	public static final String LIMITS = "on 26.3 its sky and particle programs don't run yet (the game draws those)";

	private PackGpu() {
	}

	/** One pipeline of a pack: its source set, the running compile, the result. Render thread only. */
	private static final class Slot {
		final ShaderSource source;
		CompletableFuture<CompiledRenderPipeline.Pending> future;
		CompiledRenderPipeline compiled;
		boolean failed;

		Slot(ShaderSource source) {
			this.source = source;
		}
	}

	private static final Map<RenderPipeline, Slot> SLOTS = new IdentityHashMap<>();

	/** Whether this start can run shader packs at all (always: the game's own Vulkan renderer). */
	public static boolean available() {
		return true;
	}

	/** Why not, when {@link #available()} is false. */
	public static final String UNAVAILABLE = "";

	static ShaderSource source(Function<Identifier, String> sources) {
		return new ShaderSource() {
			@Override
			public String getShader(Identifier id, ShaderType type) {
				String s = sources.apply(id);
				return s == null ? null : vulkanBuiltins(s);
			}

			@Override
			public ShaderSource.CachedIncludeSource getInclude(Identifier id) {
				// translated pack sources are preprocessed already
				return ShaderSource.CachedIncludeSource.createError("shader pack sources have no includes (" + id + ")");
			}

			@Override
			public void close() {
			}
		};
	}

	/** 26.2's compiler defined these for every shader; 26.3's doesn't (packs use the GL names). */
	private static String vulkanBuiltins(String glsl) {
		if (!glsl.contains("gl_VertexID") && !glsl.contains("gl_InstanceID")) {
			return glsl;
		}
		int v = glsl.indexOf("#version");
		int nl = v < 0 ? -1 : glsl.indexOf('\n', v);
		String defines = "#define gl_VertexID gl_VertexIndex\n#define gl_InstanceID gl_InstanceIndex\n";
		return nl < 0 ? defines + glsl : glsl.substring(0, nl + 1) + defines + glsl.substring(nl + 1);
	}

	private static Slot start(RenderPipeline pipeline, ShaderSource source) {
		Slot s = SLOTS.get(pipeline);
		if (s == null) {
			s = new Slot(source);
			SLOTS.put(pipeline, s);
		}
		if (s.future == null && s.compiled == null && !s.failed) {
			s.future = RenderSystem.getDevice().compilePipeline(pipeline, source, net.minecraft.util.Util.backgroundExecutor());
		}
		return s;
	}

	/** True when the pipeline compiled (waits for a compile still running). */
	static boolean compile(RenderPipeline pipeline, ShaderSource source) {
		Slot s = start(pipeline, source);
		if (s.compiled != null && !s.compiled.isClosed()) {
			return true;
		}
		if (s.failed) {
			return false;
		}
		try {
			CompiledRenderPipeline c = s.future.join().finishCompile();
			s.future = null;
			if (c == null) {
				s.failed = true;
				return false;
			}
			s.compiled = c;
			return true;
		} catch (RuntimeException e) {
			s.future = null;
			s.failed = true;
			VeloClient.LOGGER.warn("Shader packs: pipeline {} doesn't compile: {}", pipeline.getLocation(), e.toString());
			return false;
		}
	}

	static void startAll(Collection<RenderPipeline> pipelines, ShaderSource source) {
		for (RenderPipeline p : pipelines) {
			start(p, source);
		}
	}

	static boolean ready(RenderPipeline pipeline) {
		Slot s = SLOTS.get(pipeline);
		return s == null || s.future == null || s.future.isDone();
	}

	static void release(ShaderSource source) {
		for (Iterator<Slot> it = SLOTS.values().iterator(); it.hasNext(); ) {
			Slot s = it.next();
			if (s.source != source) {
				continue;
			}
			it.remove();
			try {
				if (s.compiled == null && s.future != null && s.future.isDone()) {
					s.compiled = s.future.join().finishCompile();
				}
				if (s.compiled != null && !s.compiled.isClosed()) {
					s.compiled.close();
				}
			} catch (RuntimeException e) {
				VeloClient.LOGGER.debug("Shader packs: releasing a pipeline failed", e);
			}
		}
	}

	static String injectDefines(String source, ShaderDefines defines) {
		return source; // only for the SPIR-V prewarm, which 26.3 doesn't use
	}

	/** A pipeline drawn by Sodium's terrain renderer (the pack's terrain, water and shadow programs). */
	static void sodiumTerrain(RenderPipeline.Builder b) {
		b.withPushConstantSize(20); // Sodium's region offset, time and region id (26.3 declares them per pipeline)
	}

	/** The format of the game's main colour target. */
	static com.mojang.renderpearl.api.GpuFormat mainFormat() {
		return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture().getFormat();
	}

	static void setPipeline(RenderPass pass, RenderPipeline pipeline) {
		Slot s = SLOTS.get(pipeline);
		if (s == null) {
			// not one of ours (compiled through the game's own cache)
			pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
			return;
		}
		if (!compile(pipeline, s.source)) {
			throw new IllegalStateException("pipeline " + pipeline.getLocation() + " doesn't compile");
		}
		pass.setPipeline(s.compiled);
	}

	static void bindTexture(RenderPass pass, String name, GpuTextureView view, GpuSampler sampler) {
		pass.setUniform(name, view, sampler);
	}

	static void withSampler(BindGroupLayout.Builder layout, String name) {
		layout.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER);
	}

	static Desc desc(Supplier<String> label) {
		return new Desc(RenderPassDescriptor.builder(label));
	}

	static final class Desc {
		private final RenderPassDescriptor.Builder b;

		private Desc(RenderPassDescriptor.Builder b) {
			this.b = b;
		}

		Desc withColorAttachment(GpuTextureView view) {
			b.withColorAttachment(view);
			return this;
		}

		Desc withDepthAttachment(GpuTextureView view) {
			b.withDepthAttachment(view);
			return this;
		}

		Desc withRenderArea(RenderPass.RenderArea area) {
			b.withRenderArea(area);
			return this;
		}

		RenderPass open(CommandEncoder encoder) {
			return encoder.createRenderPass(b.build());
		}
	}

	// ---- entity programs (PackEntities) ----

	/**
	 * 26.3 draws render types into the pass the game opened for the whole phase (one colour attachment): the pack's
	 * draws are held back and drawn into its own passes once that pass is closed (PackEntities.flushDeferred).
	 */
	static final boolean DEFER_DRAWS = true;
	static final RenderPipeline WEATHER_PIPELINE = net.minecraft.client.renderer.RenderPipelines.WEATHER;

	static java.util.List<RenderPipeline> staticPipelines() {
		java.util.List<RenderPipeline> all = new java.util.ArrayList<>(net.minecraft.client.renderer.RenderPipelines.requiredPipelines());
		all.addAll(net.minecraft.client.renderer.RenderPipelines.optionalPipelines());
		return all;
	}

	static com.mojang.renderpearl.api.pipeline.ColorTargetState colorTarget(RenderPipeline pipeline) {
		return pipeline.getColorTargetStates().get(0);
	}

	static boolean hasSampler(RenderPipeline pipeline, String name) {
		for (BindGroupLayout.UniformDescription u : BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts())) {
			if (u.name().equals(name)) {
				return true;
			}
		}
		return false;
	}

	static boolean outputOverridden() {
		return false;
	}

	/** A draw inside the game's main level pass (VeloShadowPackTerrainMixin marks it) or the hand. */
	static boolean mainWorldDraw(Object prepared, boolean hand) {
		return hand || net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.mainPassOpen;
	}

	/** A target's depth view, or null when it has none. */
	static GpuTextureView depthOf(com.mojang.blaze3d.pipeline.RenderTarget target) {
		return target.getDepthTextureView();
	}
}

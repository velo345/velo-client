package net.veloclient.velo.shaderpack.runtime;

import java.util.Collection;
import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;

/**
 * The render-API calls of the shader pack runtime whose shape differs between game versions (26.2 here; 26.3's twin
 * is shaderpack/java263). Everything else in the runtime is written once against 26.2's API.
 */
public final class PackGpu {

	/** The pack's terrain, water and shadow programs run on Sodium on this version (and its entity programs). */
	public static final boolean GEOMETRY = true;
	/** Pack sources are compiled to SPIR-V off-thread first (SpirvCache + VeloShadersSpirvCacheMixin). */
	public static final boolean SPIRV_CACHE = true;
	/** What this version can't run yet - shown with the status (empty here). */
	public static final String LIMITS = "";

	private PackGpu() {
	}

	/** Whether this start can run shader packs at all (always: the game's own Vulkan renderer). */
	public static boolean available() {
		return true;
	}

	/** Why not, when {@link #available()} is false. */
	public static final String UNAVAILABLE = "";

	static ShaderSource source(Function<Identifier, String> sources) {
		return (id, type) -> sources.apply(id);
	}

	/** True when the pipeline compiled (the device caches it). */
	static boolean compile(RenderPipeline pipeline, ShaderSource source) {
		return RenderSystem.getDevice().precompilePipeline(pipeline, source).isValid();
	}

	/** Starts compiling these pipelines in the background where the device can (26.2: SpirvCache did that already). */
	static void startAll(Collection<RenderPipeline> pipelines, ShaderSource source) {
	}

	/** False while the pipeline is still being compiled in the background. */
	static boolean ready(RenderPipeline pipeline) {
		return true;
	}

	/** The pack is closed: its compiled pipelines can go (26.2: the device's cache keeps them until the next reload). */
	static void release(ShaderSource source) {
	}

	static String injectDefines(String source, ShaderDefines defines) {
		return com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(source, defines);
	}

	/** A pipeline drawn by Sodium's terrain renderer (the pack's terrain, water and shadow programs). */
	static void sodiumTerrain(RenderPipeline.Builder b) {
		// Sodium's pipeline-layout mixin adds the push constants for the "sodium" namespace on 26.2
	}

	/** The format of the game's main colour target. */
	static com.mojang.blaze3d.GpuFormat mainFormat() {
		return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture().getFormat();
	}

	static void setPipeline(RenderPass pass, RenderPipeline pipeline) {
		pass.setPipeline(pipeline);
	}

	static void bindTexture(RenderPass pass, String name, GpuTextureView view, GpuSampler sampler) {
		pass.bindTexture(name, view, sampler);
	}

	static void withSampler(BindGroupLayout.Builder layout, String name) {
		layout.withSampler(name);
	}

	static Desc desc(Supplier<String> label) {
		return new Desc(RenderPassDescriptor.create(label));
	}

	/** A render pass description (colour targets in order, optional depth, render area). */
	static final class Desc {
		private final RenderPassDescriptor d;

		private Desc(RenderPassDescriptor d) {
			this.d = d;
		}

		Desc withColorAttachment(GpuTextureView view) {
			d.withColorAttachment(view);
			return this;
		}

		Desc withDepthAttachment(GpuTextureView view) {
			d.withDepthAttachment(view);
			return this;
		}

		Desc withRenderArea(RenderPass.RenderArea area) {
			d.withRenderArea(area);
			return this;
		}

		RenderPass open(CommandEncoder encoder) {
			return encoder.createRenderPass(d);
		}
	}

	// ---- entity programs (PackEntities) ----

	/** 26.2 draws a render type in a pass of its own: the pack's draw replaces it right there. */
	static final boolean DEFER_DRAWS = false;
	static final RenderPipeline WEATHER_PIPELINE = net.minecraft.client.renderer.RenderPipelines.WEATHER_NO_DEPTH_WRITE;

	static java.util.List<RenderPipeline> staticPipelines() {
		return net.minecraft.client.renderer.RenderPipelines.getStaticPipelines();
	}

	static com.mojang.blaze3d.pipeline.ColorTargetState colorTarget(RenderPipeline pipeline) {
		return pipeline.getColorTargetState();
	}

	static boolean hasSampler(RenderPipeline pipeline, String name) {
		return BindGroupLayout.flattenSamplers(pipeline.getBindGroupLayouts()).contains(name);
	}

	static boolean outputOverridden() {
		return RenderSystem.outputColorTextureOverride != null || RenderSystem.outputDepthTextureOverride != null;
	}

	/** A world draw into the main target (not the outline target, not another target). */
	static boolean mainWorldDraw(Object prepared, boolean hand) {
		var p = (net.minecraft.client.renderer.rendertype.PreparedRenderType) prepared;
		return p.outputTarget() != net.minecraft.client.renderer.rendertype.OutputTarget.OUTLINE_TARGET
				&& p.outputTarget().getRenderTarget() == net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
	}

	/** A target's depth view, or null when it has none. */
	static GpuTextureView depthOf(com.mojang.blaze3d.pipeline.RenderTarget target) {
		return target.useDepth ? target.getDepthTextureView() : null;
	}
}

package net.veloclient.velo.shaderpack.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.veloclient.velo.shaderpack.runtime.compat.BindGroupLayout;
import net.veloclient.velo.shaderpack.runtime.compat.CommandEncoder;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPass;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPipeline;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 26.1's twin of shaderpack/java262's PackGpu. 26.1 has no Vulkan of its own: the runtime runs on Velo's Vulkan device
 * (VeloVkExtras: float targets, several targets per pass). The shared runtime is compiled here against stand-ins for
 * 26.2's types (shaderpack/java261/.../compat, renames-26.1.txt).
 */
public final class PackGpu {

	/** Terrain, water and shadow programs on Velo's Vulkan terrain (SodiumTerrain.PackPrograms), entity/hand/weather/particle/sky programs through VeloVkExtras.passHook (PackEntities). */
	public static final boolean GEOMETRY = true;
	/** Velo's Vulkan device compiles (and caches) the pipelines itself. */
	public static final boolean SPIRV_CACHE = false;
	public static final String LIMITS = "on 26.1 (Velo's Vulkan) compute programs, 3D and raw textures, image and storage buffers need 26.2 (those passes are skipped)";

	private PackGpu() {
	}

	/** Whether this start can run shader packs at all: only with Velo's Vulkan renderer. */
	public static boolean available() {
		return VeloVkExtras.active();
	}

	public static final String UNAVAILABLE = "shader packs on 26.1 need Velo's Vulkan renderer (Vulkan in the launcher's version settings)";

	static ShaderSource source(Function<Identifier, String> sources) {
		return (id, type) -> sources.apply(id);
	}

	static boolean compile(RenderPipeline pipeline, ShaderSource source) {
		return com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(pipeline.real(), source).isValid();
	}

	static void startAll(Collection<RenderPipeline> pipelines, ShaderSource source) {
	}

	static boolean ready(RenderPipeline pipeline) {
		return true;
	}

	static void release(ShaderSource source) {
	}

	static String injectDefines(String source, ShaderDefines defines) {
		return com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(source, defines);
	}

	static GpuFormat mainFormat() {
		return GpuFormat.RGBA8_UNORM;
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
		return new Desc();
	}

	/** A pass: colour targets in order (Velo's Vulkan device draws into all at once), optional depth. */
	static final class Desc {
		private final List<GpuTextureView> colors = new ArrayList<>();
		private GpuTextureView depth;

		Desc withColorAttachment(GpuTextureView view) {
			colors.add(view);
			return this;
		}

		Desc withDepthAttachment(GpuTextureView view) {
			depth = view;
			return this;
		}

		/** 26.1's passes cover their whole targets (the runtime's areas are whole targets too). */
		Desc withRenderArea(RenderPass.RenderArea area) {
			return this;
		}

		RenderPass open(CommandEncoder encoder) {
			return new RenderPass(VeloVkExtras.openPass(colors.toArray(new GpuTextureView[0]), null, depth, OptionalDouble.empty()));
		}
	}
}

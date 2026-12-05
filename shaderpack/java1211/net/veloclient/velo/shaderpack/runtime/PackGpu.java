package net.veloclient.velo.shaderpack.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.gl.Defines;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.ShaderSourceGetter;
import net.minecraft.util.Identifier;
import net.veloclient.velo.shaderpack.runtime.compat.BindGroupLayout;
import net.veloclient.velo.shaderpack.runtime.compat.CommandEncoder;
import net.veloclient.velo.shaderpack.runtime.compat.GpuFormat;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPass;
import net.veloclient.velo.shaderpack.runtime.compat.RenderPipeline;
import net.veloclient.velo.vk.mc.VeloVkExtras;

/**
 * 1.21.11's twin of shaderpack/java261's PackGpu (Yarn names). 1.21.11 has no Vulkan of its own: the runtime runs on
 * Velo's Vulkan device (VeloVkExtras: float targets, several targets per pass), compiled against 26.2-API stand-ins
 * (shaderpack/java1211/.../compat, renames-1.21.11.txt).
 */
public final class PackGpu {

	/** Terrain, water and shadow programs on Velo's Vulkan terrain (SodiumTerrain.PackPrograms), entity/hand/weather/particle/sky programs through VeloVkExtras.passHook (PackEntities). */
	public static final boolean GEOMETRY = true;
	/** Velo's Vulkan device compiles (and caches) the pipelines itself. */
	public static final boolean SPIRV_CACHE = false;
	public static final String LIMITS = "on 1.21.11 (Velo's Vulkan) compute programs, 3D and raw textures, image and storage buffers need 26.2 (those passes are skipped)";

	private PackGpu() {
	}

	/** Whether this start can run shader packs at all: only with Velo's Vulkan renderer. */
	public static boolean available() {
		return VeloVkExtras.active();
	}

	public static final String UNAVAILABLE = "shader packs on 1.21.11 need Velo's Vulkan renderer (Vulkan in the launcher's version settings; not VulkanMod)";

	static ShaderSourceGetter source(Function<Identifier, String> sources) {
		return (id, type) -> sources.apply(id);
	}

	static boolean compile(RenderPipeline pipeline, ShaderSourceGetter source) {
		return com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(pipeline.real(), source).isValid();
	}

	static void startAll(Collection<RenderPipeline> pipelines, ShaderSourceGetter source) {
	}

	static boolean ready(RenderPipeline pipeline) {
		return true;
	}

	static void release(ShaderSourceGetter source) {
	}

	static String injectDefines(String source, Defines defines) {
		return net.minecraft.client.gl.GlImportProcessor.addDefines(source, defines);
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

		/** Velo's Vulkan passes cover their whole targets (the runtime's areas are whole targets too). */
		Desc withRenderArea(RenderPass.RenderArea area) {
			return this;
		}

		RenderPass open(CommandEncoder encoder) {
			return new RenderPass(VeloVkExtras.openPass(colors.toArray(new GpuTextureView[0]), null, depth, OptionalDouble.empty()));
		}
	}
}

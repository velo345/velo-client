package net.veloclient.velo.vk.mc;

import java.util.OptionalDouble;
import java.util.function.Supplier;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.veloclient.velo.vk.VkBoot;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkFormatProperties;

import static org.lwjgl.vulkan.VK13.*;

/**
 * What Velo's Vulkan device can do beyond Minecraft's render API on this version: colour targets in float and other
 * formats (Minecraft here only knows RGBA8, RED8, RED8I and DEPTH32), passes that draw into several colour targets at
 * once, and per-target blending. For shader packs and Velo Shaders. Only while {@link #active()}.
 */
public final class VeloVkExtras {

	private VeloVkExtras() {
	}

	public static boolean active() {
		return VkBoot.device() != null;
	}

	/**
	 * Shader packs: sees the passes the game opens itself and the pipelines it sets in them, and may draw a pipeline's
	 * draws with a pipeline of its own into more colour targets (the pack's G-buffer). Null: no hook.
	 */
	public static volatile PassHook passHook;

	/** See {@link #passHook}. Called on the render thread, never for the passes opened through {@link #openPass}. */
	public interface PassHook {
		/** A game pass without clears is about to open on these targets: no pass is open yet, own work may run here. */
		void opening(Supplier<String> label, GpuTextureView color, GpuTextureView depth);

		/**
		 * The game sets {@code pipeline} in {@code pass}: null draws it as it is, a swap draws with the swap's pipeline
		 * into its colours ({@code colors[0]} instead of the pass's colour, the others as targets 1..).
		 */
		Swap pipeline(com.mojang.blaze3d.systems.RenderPassBackend pass, GpuTextureView color, GpuTextureView depth, RenderPipeline pipeline);

		/** A texture bound in a pass whose pipeline is swapped (also the pass's Sampler0 right after the swap). */
		void textureBound(com.mojang.blaze3d.systems.RenderPassBackend pass, String name, GpuTextureView view, com.mojang.blaze3d.textures.GpuSampler sampler);
	}

	public record Swap(RenderPipeline pipeline, GpuTextureView[] colors) {
	}

	private static VkGpuDevice device() {
		VkGpuDevice device = VkBoot.device();
		if (device == null) {
			throw new IllegalStateException("Velo's Vulkan device isn't running");
		}
		return device;
	}

	/**
	 * Whether {@code format} (an OpenGL name such as RGBA16F, R11F_G11F_B10F, R32UI) can be drawn into, and blended
	 * into when {@code blend}.
	 */
	public static boolean supports(String format, boolean blend) {
		int[] f = VkFormats.named(format);
		if (f == null) {
			return false;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkFormatProperties properties = VkFormatProperties.malloc(stack);
			vkGetPhysicalDeviceFormatProperties(device().core.physicalDevice, f[0], properties);
			int need = VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT
					| (f[0] == VK_FORMAT_D32_SFLOAT ? VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT : VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT);
			if (blend && f[0] != VK_FORMAT_D32_SFLOAT && !VkFormats.isInteger(f[0])) {
				need |= VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT;
			}
			return (properties.optimalTilingFeatures() & need) == need;
		}
	}

	/**
	 * The format a target asked for as {@code format} gets on this card: itself, else the nearest that works (32-bit
	 * float to 16-bit float, packed float to 16-bit float, anything else to RGBA8).
	 */
	public static String usable(String format, boolean blend) {
		if (VkFormats.named(format) != null && supports(format, blend)) {
			return format;
		}
		String wider = switch (format) {
			case "RGB32F", "RGBA32F", "R11F_G11F_B10F" -> "RGBA16F";
			case "R32F" -> "R16F";
			case "RG32F" -> "RG16F";
			default -> "RGBA8";
		};
		return supports(wider, blend) ? wider : "RGBA8";
	}

	/**
	 * A 2D texture in {@code format} (an OpenGL name, see {@link #usable}). The game sees RGBA8 as its format (or
	 * DEPTH32 for DEPTH32); sampling, drawing into it and copies between two such textures work as for any texture.
	 */
	public static GpuTexture createTexture(String label, int usage, String format, int width, int height, int mipLevels) {
		int[] f = VkFormats.named(format);
		if (f == null) {
			throw new IllegalArgumentException("Unknown texture format " + format);
		}
		TextureFormat nominal = f[0] == VK_FORMAT_D32_SFLOAT ? TextureFormat.DEPTH32 : TextureFormat.RGBA8;
		return device().createTexture(label, usage, nominal, f[0], f[1], width, height, 1, mipLevels);
	}

	/**
	 * Opens a pass drawing into all of {@code colors} (fragment output {@code location = i} goes into
	 * {@code colors[i]}) and {@code depth} (may be null). {@code clears[i]}: RGBA to clear that target to first, null
	 * to keep it. Pipelines used in it get one variant per format combination.
	 */
	public static RenderPass openPass(GpuTextureView[] colors, float[][] clears, GpuTextureView depth, OptionalDouble clearDepth) {
		if (colors.length == 0) {
			throw new IllegalArgumentException("A pass needs a colour target");
		}
		VkGpuDevice device = device();
		VkGpuTextureView[] views = new VkGpuTextureView[colors.length];
		for (int i = 0; i < colors.length; i++) {
			views[i] = (VkGpuTextureView) colors[i];
		}
		VkRenderPassImpl pass = device.commandEncoder().createMultiPass(views, clears, (VkGpuTextureView) depth, clearDepth);
		return wrap(device, pass);
	}

	private static RenderPass wrap(VkGpuDevice device, VkRenderPassImpl pass) {
		return new RenderPass(pass, device);
	}

	/** Clears level 0 of a texture to these RGBA values (kept as they are in float targets, rounded in integer ones). */
	public static void clearColor(GpuTexture texture, float[] rgba) {
		device().commandEncoder().clearColor((VkGpuTexture) texture, rgba);
	}

	/** Colour targets (bit i = target i) that {@code pipeline} doesn't blend into, though it blends into the others. */
	public static void blendOff(RenderPipeline pipeline, int targets) {
		if (targets == 0) {
			device().pipelines.blendOff.remove(pipeline);
		} else {
			device().pipelines.blendOff.put(pipeline, targets);
		}
	}

	// ---------------------------------------------------------------- shader packs: 3D / storage images, compute

	/**
	 * A texture in a named format (see {@link #createTexture(String, int, String, int, int, int)}): {@code depth} > 1 makes
	 * it a 3D texture, {@code storage} also a storage image (shader packs' images).
	 */
	public static GpuTexture createTexture(String label, int usage, String format, int width, int height, int depth, int mipLevels,
			boolean storage) {
		int[] f = VkFormats.named(format);
		if (f == null) {
			throw new IllegalArgumentException("Unknown texture format " + format);
		}
		TextureFormat nominal = f[0] == VK_FORMAT_D32_SFLOAT ? TextureFormat.DEPTH32 : TextureFormat.RGBA8;
		return device().createTexture(label, usage, nominal, f[0], f[1], width, height, Math.max(1, depth), 1, mipLevels, storage);
	}

	/** Tightly packed texels (already in the texture's format) into all of level 0, 2D or 3D; ordered with everything else. */
	public static void upload(GpuTexture texture, java.nio.ByteBuffer data, int width, int height, int depth) {
		device().commandEncoder().uploadRaw((VkGpuTexture) texture, data, width, height, depth);
	}

	/** Everything recorded before is visible to everything after (outside passes). */
	public static void barrier() {
		device().commandEncoder().fullBarrier();
	}

	/** A compiled compute program of a shader pack. */
	public static final class Compute implements AutoCloseable {
		private final VkPipelines.ComputeCompiled compiled;
		private boolean closed;

		private Compute(VkPipelines.ComputeCompiled compiled) {
			this.compiled = compiled;
		}

		@Override
		public void close() {
			if (!closed) {
				closed = true;
				VkGpuDevice device = device();
				device.stream.defer(compiled::destroy);
			}
		}
	}

	/** Compiles a compute shader (Vulkan GLSL 450, bindings numbered here); throws with the compiler's message. */
	public static Compute compute(String source, String name) {
		return new Compute(device().pipelines.compute(source, name));
	}

	/**
	 * Binds by name (samplers and storage images from {@code views}/{@code samplers}, uniform and storage blocks from
	 * {@code buffers}; what is missing keeps what was bound last under that name) and dispatches {@code x*y*z} groups.
	 */
	public static void dispatch(Compute program, java.util.Map<String, GpuTextureView> views, java.util.Map<String, com.mojang.blaze3d.textures.GpuSampler> samplers,
			java.util.Map<String, com.mojang.blaze3d.buffers.GpuBuffer> buffers, int x, int y, int z) {
		VkGpuDevice device = device();
		for (VkPipelines.Binding binding : program.compiled.bindings) {
			String name = binding.name();
			GpuTextureView view = views.get(name);
			if (view != null) {
				com.mojang.blaze3d.textures.GpuSampler sampler = samplers.get(name);
				binding.slot().texture = new VkRenderPassImpl.Texture((VkGpuTextureView) view,
						(VkGpuSampler) (sampler != null ? sampler : device.blank.sampler()));
			}
			com.mojang.blaze3d.buffers.GpuBuffer buffer = buffers.get(name);
			if (buffer != null) {
				binding.slot().slice = buffer.slice();
			}
		}
		device.commandEncoder().dispatch(program.compiled, x, y, z);
	}

	/** Whether the texture really holds floating point values (a float target made by {@link #createTexture}). */
	public static boolean isFloat(GpuTexture texture) {
		int format = ((VkGpuTexture) texture).image.format();
		return switch (format) {
			case VK_FORMAT_R16_SFLOAT, VK_FORMAT_R16G16_SFLOAT, VK_FORMAT_R16G16B16A16_SFLOAT, VK_FORMAT_R32_SFLOAT,
					VK_FORMAT_R32G32_SFLOAT, VK_FORMAT_R32G32B32A32_SFLOAT, VK_FORMAT_B10G11R11_UFLOAT_PACK32 -> true;
			default -> false;
		};
	}
}

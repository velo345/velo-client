package net.veloclient.velo.vk.mc;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Supplier;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoderBackend;
import com.mojang.blaze3d.systems.GpuDeviceBackend;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.shaders.ShaderSource;
import net.veloclient.velo.vk.VkBoot;
import net.veloclient.velo.vk.core.VkCore;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK13.*;

/** Minecraft's graphics device, on Vulkan. */
public final class VkGpuDevice implements GpuDeviceBackend {

	private static final int BUFFER_USAGE = VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT
			| VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT
			| VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;

	final VkCore core;
	final VkStream stream;
	final VkPipelines pipelines;
	final VkPresenter presenter;
	final VkTimerPool timers;
	private final VkCommandEncoderImpl encoder;
	private final java.util.HashMap<String, VkSlot> slots = new java.util.HashMap<>();
	/** The names Minecraft passes are mostly the same string objects: found by identity before by content. */
	private final java.util.IdentityHashMap<String, VkSlot> slotsByName = new java.util.IdentityHashMap<>();
	/** Sodium's terrain; only touched when Sodium is installed. */
	SodiumTerrain terrain;

	// stand-ins for a binding nothing ever set (OpenGL reads zeros)
	final GpuBufferSlice zeroUniform;
	final VkRenderPassImpl.Texture blank;
	final VkRenderPassImpl.Texture blankCube;
	/** Shader packs: a 3D sampler and a storage image nothing was bound to. */
	final VkRenderPassImpl.Texture blankVolume;
	final VkGpuTextureView blankStorage;
	final long maxUniformRange;

	public VkGpuDevice(long window, ShaderSource shaderSources, boolean vsync, Path cacheDir) {
		core = new VkCore(window, vsync);
		VkPresenter started = null;
		try {
			stream = new VkStream(core);
			timers = new VkTimerPool(stream);
			presenter = started = new VkPresenter(core, stream, timers);
			if ("late".equals(System.getProperty("velo.vulkan.testFail"))) {
				throw new IllegalStateException("test failure after the device was made (-Dvelo.vulkan.testFail=late)");
			}
		} catch (RuntimeException | Error e) {
			// 26.1 continues on OpenGL in the same launch (another window): give the device and the window's surface back
			try {
				if (started != null) {
					started.close();
				}
				core.close();
			} catch (Throwable suppressed) {
				e.addSuppressed(suppressed);
			}
			throw e;
		}
		pipelines = new VkPipelines(core, this::slot, shaderSources, cacheDir);
		stream.liveStats = pipelines::stats;
		encoder = new VkCommandEncoderImpl(this);
		maxUniformRange = core.limits.maxUniformBufferRange() & 0xFFFFFFFFL;
		int max = getMaxTextureSize();
		GLFW.glfwSetWindowSizeLimits(window, -1, -1, max, max);

		GpuBuffer zeros = createBuffer(() -> "Velo zero uniform", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 1L << 16);
		MemoryUtil.memSet(((VkGpuBuffer) zeros).homeAddress(), 0, 1L << 16);
		zeroUniform = zeros.slice();
		VkGpuSampler sampler = (VkGpuSampler) createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.NEAREST,
				FilterMode.NEAREST, 1, OptionalDouble.empty());
		blank = new VkRenderPassImpl.Texture(whole(createTexture("Velo blank", GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8,
				1, 1, 1, 1)), sampler);
		blankCube = new VkRenderPassImpl.Texture(whole(createTexture("Velo blank cube",
				GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_CUBEMAP_COMPATIBLE, TextureFormat.RGBA8, 1, 1, 6, 1)), sampler);
		blankVolume = new VkRenderPassImpl.Texture(whole(createTexture("Velo blank volume", GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8,
				VK_FORMAT_R8G8B8A8_UNORM, 4, 1, 1, 2, 1, 1, false)), sampler);
		blankStorage = whole(createTexture("Velo blank storage", GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8,
				VK_FORMAT_R8G8B8A8_UNORM, 4, 1, 1, 1, 1, 1, true));
	}

	private VkGpuTextureView whole(GpuTexture texture) {
		return (VkGpuTextureView) createTextureView(texture);
	}

	VkGpuTextureView wholeView(VkGpuTexture texture) {
		if (texture.wholeView == null) {
			texture.wholeView = whole(texture);
		}
		return texture.wholeView;
	}

	VkSlot slot(String name) {
		VkSlot slot = slotsByName.get(name);
		if (slot != null) {
			return slot;
		}
		slot = slots.computeIfAbsent(name, n -> new VkSlot());
		if (slotsByName.size() < 512) {
			slotsByName.put(name, slot);
		}
		return slot;
	}

	// ---------------------------------------------------------------- frame

	public void endFrame() {
		presenter.endFrame();
	}

	@Override
	public void presentFrame() {
		presenter.endFrame();
		VkBoot.framePresented();
	}

	@Override
	public void setVsync(boolean vsync) {
		VkBoot.setVsync(vsync);
		presenter.setVsync(vsync);
	}

	/** Render targets keep OpenGL's layout and the shaders remap depth themselves: Minecraft builds OpenGL projections. */
	@Override
	public boolean isZZeroToOne() {
		return false;
	}

	/** Blocks until the GPU has done everything recorded so far. */
	public void waitForGpu() {
		long target = stream.serial();
		stream.cmd();
		stream.await(target, 100_000_000L);
	}

	public String deviceName() {
		return core.deviceName;
	}

	// ---------------------------------------------------------------- GpuDeviceBackend

	VkCommandEncoderImpl commandEncoder() {
		return encoder;
	}

	@Override
	public CommandEncoderBackend createCommandEncoder() {
		return encoder;
	}

	@Override
	public GpuSampler createSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int maxAnisotropy,
			OptionalDouble maxLevelOfDetail) {
		if (maxAnisotropy < 1 || maxAnisotropy > getMaxSupportedAnisotropy()) {
			throw new IllegalArgumentException("maxAnisotropy out of range: " + maxAnisotropy);
		}
		return new VkGpuSampler(stream, u, v, min, mag, maxAnisotropy, maxLevelOfDetail);
	}

	@Override
	public GpuTexture createTexture(Supplier<String> label, int usage, TextureFormat format, int width, int height, int depthOrLayers,
			int mipLevels) {
		return createTexture(label == null ? null : label.get(), usage, format, width, height, depthOrLayers, mipLevels);
	}

	@Override
	public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int depthOrLayers,
			int mipLevels) {
		return createTexture(label, usage, format, VkFormats.of(format), format.pixelSize(), width, height, depthOrLayers, mipLevels);
	}

	/**
	 * A texture in any Vulkan format: the game sees {@code nominal} as its format, {@code vkFormat} is what the image
	 * really holds (Velo's own float and multi-channel targets, see {@link VeloVkExtras}).
	 */
	VkGpuTexture createTexture(String label, int usage, TextureFormat format, int vkFormat, int texelSize, int width, int height,
			int depthOrLayers, int mipLevels) {
		return createTexture(label, usage, format, vkFormat, texelSize, width, height, 1, depthOrLayers, mipLevels, false);
	}

	/** {@code volumeDepth} > 1: a 3D image; {@code storage}: also a storage image (shader packs). */
	VkGpuTexture createTexture(String label, int usage, TextureFormat format, int vkFormat, int texelSize, int width, int height,
			int volumeDepth, int depthOrLayers, int mipLevels, boolean storage) {
		if (mipLevels < 1 || depthOrLayers < 1) {
			throw new IllegalArgumentException("A texture needs at least one level and layer");
		}
		boolean cube = (usage & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0;
		if (cube ? width != height || depthOrLayers != 6 : depthOrLayers > 1) {
			throw new UnsupportedOperationException("Only plain and cube textures are supported");
		}
		boolean depth = format.hasDepthAspect();
		int imageUsage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
		if (depth) {
			imageUsage |= VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
		} else if ((usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0) {
			imageUsage |= VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
		}
		if (storage) {
			imageUsage |= VK_IMAGE_USAGE_STORAGE_BIT;
		}
		int aspect = depth ? VK_IMAGE_ASPECT_DEPTH_BIT : VK_IMAGE_ASPECT_COLOR_BIT;
		int layers = cube ? 6 : 1;
		// OpenGL accepts more levels than the size has (the extra ones are empty); Vulkan doesn't
		int levels = volumeDepth > 1 ? 1 : Math.min(mipLevels, 32 - Integer.numberOfLeadingZeros(Math.max(width, height)));
		VkCore.Image image = core.createImage(width, height, volumeDepth, vkFormat, imageUsage, levels, layers, cube);

		// into the GENERAL layout, zeroed (contents are undefined in OpenGL; drivers there hand out zeros)
		VkCommandBuffer commands = stream.beforeTransfer();
		VkCore.layoutBarrier(commands, image.handle(), aspect, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, levels, layers);
		try (MemoryStack stack = stackPush()) {
			VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
			range.get(0).set(aspect, 0, levels, 0, layers);
			if (depth) {
				vkCmdClearDepthStencilImage(commands, image.handle(), VK_IMAGE_LAYOUT_GENERAL,
						VkClearDepthStencilValue.calloc(stack), range);
			} else {
				vkCmdClearColorImage(commands, image.handle(), VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack), range);
			}
		}
		stream.transferBarrier();
		VkGpuTexture texture = new VkGpuTexture(stream, image, aspect, usage, label == null ? "texture" : label, format, width, height,
				depthOrLayers, mipLevels);
		texture.texelSize = texelSize;
		return texture;
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture) {
		return createTextureView(texture, 0, texture.getMipLevels());
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture, int baseMipLevel, int mipLevels) {
		if (texture.isClosed()) {
			throw new IllegalArgumentException("Can't create texture view with closed texture");
		}
		if (baseMipLevel < 0 || baseMipLevel + mipLevels > texture.getMipLevels()) {
			throw new IllegalArgumentException("Mip levels out of range");
		}
		return new VkGpuTextureView(stream, (VkGpuTexture) texture, baseMipLevel, mipLevels);
	}

	@Override
	public GpuBuffer createBuffer(Supplier<String> label, int usage, long size) {
		if (size <= 0) {
			throw new IllegalArgumentException("Buffer size must be greater than zero");
		}
		VkCore.Buffer home;
		if ((usage & GpuBuffer.USAGE_MAP_READ) != 0) {
			home = core.createReadbackBuffer(size, BUFFER_USAGE);
		} else {
			home = core.createBuffer(size, BUFFER_USAGE, (usage & GpuBuffer.USAGE_MAP_WRITE) != 0);
		}
		return new VkGpuBuffer(stream, home, usage, size);
	}

	@Override
	public GpuBuffer createBuffer(Supplier<String> label, int usage, ByteBuffer data) {
		if (!data.hasRemaining()) {
			throw new IllegalArgumentException("Buffer source must not be empty");
		}
		int size = data.remaining();
		VkGpuBuffer buffer = (VkGpuBuffer) createBuffer(label, usage, (long) size);
		if (buffer.homeAddress() != 0) {
			MemoryUtil.memCopy(MemoryUtil.memAddress(data), buffer.homeAddress(), size);
		} else {
			// through the scratch ring: usable at once, copied to its own memory with the rest of the frame
			VkStream.Slice staging = stream.allocate(size);
			MemoryUtil.memCopy(MemoryUtil.memAddress(data), staging.address, size);
			buffer.rename(staging, size);
		}
		return buffer;
	}

	@Override
	public String getImplementationInformation() {
		return getRenderer() + " Vulkan " + getVersion() + ", " + getVendor();
	}

	@Override
	public List<String> getLastDebugMessages() {
		return List.of();
	}

	@Override
	public boolean isDebuggingEnabled() {
		return core.validating;
	}

	@Override
	public String getVendor() {
		return switch (core.vendorId()) {
			case 0x10DE -> "NVIDIA Corporation";
			case 0x1002 -> "AMD";
			case 0x8086 -> "Intel";
			default -> "Unknown (" + Integer.toHexString(core.vendorId()) + ")";
		};
	}

	@Override
	public String getBackendName() {
		return "Vulkan";
	}

	@Override
	public String getVersion() {
		int version = core.apiVersion();
		return VK_VERSION_MAJOR(version) + "." + VK_VERSION_MINOR(version) + "." + VK_VERSION_PATCH(version);
	}

	@Override
	public String getRenderer() {
		return core.deviceName;
	}

	@Override
	public int getMaxTextureSize() {
		return core.limits.maxImageDimension2D();
	}

	@Override
	public int getUniformOffsetAlignment() {
		return (int) core.limits.minUniformBufferOffsetAlignment();
	}

	@Override
	public CompiledRenderPipeline precompilePipeline(RenderPipeline pipeline, ShaderSource sourceGetter) {
		VkPipelines.Compiled compiled = pipelines.precompile(pipeline, sourceGetter);
		if (compiled.valid) {
			// build the variant drawing will need, so it doesn't stall the first frame that uses it
			compiled.variant(VK_FORMAT_R8G8B8A8_UNORM, pipeline.wantsDepthTexture() ? VK_FORMAT_D32_SFLOAT : 0);
		}
		return compiled;
	}

	@Override
	public void clearPipelineCache() {
		stream.submit(0, 0);
		vkDeviceWaitIdle(core.device);
		if (terrain != null) {
			terrain.clear();
		}
		pipelines.clear();
	}

	/** Sodium's terrain programs are rebuilt on next use. */
	public void forgetTerrain() {
		if (terrain != null) {
			stream.submit(0, 0);
			vkDeviceWaitIdle(core.device);
			terrain.clear();
		}
	}

	public SodiumTerrain terrain() {
		if (terrain == null) {
			terrain = new SodiumTerrain(this);
		}
		return terrain;
	}

	@Override
	public List<String> getEnabledExtensions() {
		return List.of("VK_KHR_swapchain", "VK_KHR_push_descriptor", "dynamicRendering", "timelineSemaphore");
	}

	@Override
	public int getMaxSupportedAnisotropy() {
		return core.samplerAnisotropy ? (int) core.limits.maxSamplerAnisotropy() : 1;
	}

	@Override
	public void close() {
		VkBoot.started(); // closed normally: the start was fine even if it was short
		stream.submit(0, 0);
		vkDeviceWaitIdle(core.device);
		if (terrain != null) {
			terrain.close();
		}
		pipelines.close();
		presenter.close();
		// the rest dies with the process: Minecraft is shutting down and still holds its textures and buffers
		encoder.close();
	}
}

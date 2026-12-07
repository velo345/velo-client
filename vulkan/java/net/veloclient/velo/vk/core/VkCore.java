package net.veloclient.velo.vk.core;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVulkan;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaAllocationInfo;
import org.lwjgl.util.vma.VmaTotalStatistics;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.*;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRPushDescriptor.VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK12.*;

/**
 * Instance, device, graphics queue, memory allocator and swapchain. Needs Vulkan 1.3 features (dynamic rendering) and
 * push descriptors; {@link #unsupportedReason} says why a machine can't run it, so the game can stay on OpenGL.
 */
public final class VkCore implements AutoCloseable {

	/** A buffer and its memory; {@code mapped} is non-zero for host-visible buffers. */
	public record Buffer(long handle, long allocation, long size, long mapped) {
	}

	/** An image and its memory. */
	public record Image(long handle, long allocation, int format, int width, int height, int mipLevels, int layers, int depth) {
	}

	public final VkInstance instance;
	public final VkPhysicalDevice physicalDevice;
	public final VkDevice device;
	public final VkQueue queue;
	/** A second queue for presenting where the card has one, else {@link #queue} itself. */
	public final VkQueue presentQueue;
	/** Held while presenting (and while submitting when both use one queue): queues need one thread at a time. */
	public final Object presentLock = new Object();
	public final Object submitLock;
	public final int queueFamily;
	private long surface;
	public final long allocator;
	public final long commandPool;
	public final String deviceName;
	public final boolean multiDrawIndirect;
	/** Shader packs' .gsh programs. */
	public final boolean geometryShader;
	public final boolean logicOp;
	public final boolean fillModeNonSolid;
	public final boolean samplerAnisotropy;
	public final VkPhysicalDeviceLimits limits;
	private final VkPhysicalDeviceProperties properties;

	private static final String VALIDATION_LAYER = "VK_LAYER_KHRONOS_validation";
	/** True when -Dvelo.vulkan.validate=true found the Khronos layer. */
	public final boolean validating;
	private final long messenger;
	private VkDebugUtilsMessengerCallbackEXT messengerCallback;
	private int reported;

	private long swapchain;
	private long[] swapImages = new long[0];
	private int swapFormat;
	private int swapWidth;
	private int swapHeight;
	private boolean vsync;

	public VkCore(long window, boolean vsync) {
		this.vsync = vsync;
		try (MemoryStack stack = stackPush()) {
			PointerBuffer glfwExtensions = GLFWVulkan.glfwGetRequiredInstanceExtensions();
			if (glfwExtensions == null) {
				throw new IllegalStateException("no Vulkan loader / surface support on this system");
			}
			VkApplicationInfo app = VkApplicationInfo.calloc(stack).sType$Default()
					.pApplicationName(stack.UTF8("Velo Client"))
					.apiVersion(VK13.VK_API_VERSION_1_3);
			VkInstanceCreateInfo info = VkInstanceCreateInfo.calloc(stack).sType$Default()
					.pApplicationInfo(app);
			String validation = System.getProperty("velo.vulkan.validate", "false");
			boolean validate = (validation.equals("true") || validation.equals("sync")) && hasLayer(VALIDATION_LAYER);
			if (validate) {
				PointerBuffer extensions = stack.mallocPointer(glfwExtensions.remaining() + 1);
				for (int i = glfwExtensions.position(); i < glfwExtensions.limit(); i++) {
					extensions.put(glfwExtensions.get(i));
				}
				extensions.put(stack.UTF8(EXTDebugUtils.VK_EXT_DEBUG_UTILS_EXTENSION_NAME)).flip();
				info.ppEnabledExtensionNames(extensions).ppEnabledLayerNames(stack.pointers(stack.UTF8(VALIDATION_LAYER)));
				if (validation.equals("sync")) {
					// also check that every barrier is there (what AMD and Intel cards would break on)
					info.pNext(VkValidationFeaturesEXT.calloc(stack).sType$Default()
							.pEnabledValidationFeatures(stack.ints(EXTValidationFeatures.VK_VALIDATION_FEATURE_ENABLE_SYNCHRONIZATION_VALIDATION_EXT))
							.address());
				}
			} else {
				info.ppEnabledExtensionNames(glfwExtensions);
			}
			PointerBuffer p = stack.mallocPointer(1);
			check(vkCreateInstance(info, null, p), "vkCreateInstance");
			instance = new VkInstance(p.get(0), info);
			messenger = validate ? createMessenger(instance) : 0;
			validating = validate;

			LongBuffer pSurface = stack.mallocLong(1);
			check(GLFWVulkan.glfwCreateWindowSurface(instance, window, null, pSurface), "surface");
			surface = pSurface.get(0);

			IntBuffer count = stack.mallocInt(1);
			vkEnumeratePhysicalDevices(instance, count, null);
			PointerBuffer devices = stack.mallocPointer(count.get(0));
			vkEnumeratePhysicalDevices(instance, count, devices);
			VkPhysicalDevice best = null;
			int bestScore = -1;
			int bestFamily = -1;
			String why = "no Vulkan graphics card";
			for (int i = 0; i < devices.capacity(); i++) {
				VkPhysicalDevice candidate = new VkPhysicalDevice(devices.get(i), instance);
				String reason = unsupportedReason(candidate);
				if (reason != null) {
					why = reason;
					continue;
				}
				int family = graphicsPresentFamily(candidate);
				if (family < 0) {
					why = "no queue that can draw and present";
					continue;
				}
				VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
				vkGetPhysicalDeviceProperties(candidate, props);
				int score = switch (props.deviceType()) {
					case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 3;
					case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 2;
					case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 1;
					default -> 0; // software
				};
				if (score > bestScore) {
					best = candidate;
					bestScore = score;
					bestFamily = family;
				}
			}
			if (best == null) {
				throw new IllegalStateException(why);
			}
			physicalDevice = best;
			queueFamily = bestFamily;
			properties = VkPhysicalDeviceProperties.calloc();
			vkGetPhysicalDeviceProperties(physicalDevice, properties);
			deviceName = properties.deviceNameString();
			limits = properties.limits();

			IntBuffer familyCount = stack.mallocInt(1);
			vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, familyCount, null);
			VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(familyCount.get(0), stack);
			vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, familyCount, families);
			boolean second = families.get(queueFamily).queueCount() > 1 && Integer.getInteger("velo.vulkan.queues", 1) > 1;
			VkDeviceQueueCreateInfo.Buffer queues = VkDeviceQueueCreateInfo.calloc(1, stack);
			queues.get(0).sType$Default().queueFamilyIndex(queueFamily)
					.pQueuePriorities(second ? stack.floats(1f, 1f) : stack.floats(1f));
			VkPhysicalDeviceVulkan13Features features13 = VkPhysicalDeviceVulkan13Features.calloc(stack).sType$Default()
					.dynamicRendering(true).synchronization2(true);
			VkPhysicalDeviceVulkan12Features features12 = VkPhysicalDeviceVulkan12Features.calloc(stack).sType$Default()
					.timelineSemaphore(true).hostQueryReset(true).pNext(features13.address());
			VkPhysicalDeviceVulkan11Features features11 = VkPhysicalDeviceVulkan11Features.calloc(stack).sType$Default()
					.shaderDrawParameters(true).pNext(features12.address());
			VkPhysicalDeviceFeatures supported = VkPhysicalDeviceFeatures.malloc(stack);
			vkGetPhysicalDeviceFeatures(physicalDevice, supported);
			VkPhysicalDeviceFeatures features = VkPhysicalDeviceFeatures.calloc(stack)
					.multiDrawIndirect(supported.multiDrawIndirect())
					.samplerAnisotropy(supported.samplerAnisotropy())
					.fillModeNonSolid(supported.fillModeNonSolid())
					.logicOp(supported.logicOp())
					.independentBlend(supported.independentBlend())
					.drawIndirectFirstInstance(supported.drawIndirectFirstInstance())
					.fullDrawIndexUint32(supported.fullDrawIndexUint32())
					// shader packs: image and storage buffer writes from the fragment (and vertex) stage
					.geometryShader(supported.geometryShader())
					.fragmentStoresAndAtomics(supported.fragmentStoresAndAtomics())
					.vertexPipelineStoresAndAtomics(supported.vertexPipelineStoresAndAtomics())
					.shaderStorageImageExtendedFormats(supported.shaderStorageImageExtendedFormats());
			multiDrawIndirect = supported.multiDrawIndirect();
			geometryShader = supported.geometryShader();
			logicOp = supported.logicOp();
			fillModeNonSolid = supported.fillModeNonSolid();
			samplerAnisotropy = supported.samplerAnisotropy();
			VkDeviceCreateInfo deviceInfo = VkDeviceCreateInfo.calloc(stack).sType$Default()
					.pNext(features11.address())
					.pQueueCreateInfos(queues)
					.pEnabledFeatures(features)
					.ppEnabledExtensionNames(stack.pointers(stack.UTF8(VK_KHR_SWAPCHAIN_EXTENSION_NAME),
							stack.UTF8(VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME)));
			check(vkCreateDevice(physicalDevice, deviceInfo, null, p), "vkCreateDevice");
			device = new VkDevice(p.get(0), physicalDevice, deviceInfo);
			vkGetDeviceQueue(device, queueFamily, 0, p);
			queue = new VkQueue(p.get(0), device);
			if (second) {
				vkGetDeviceQueue(device, queueFamily, 1, p);
				presentQueue = new VkQueue(p.get(0), device);
				submitLock = new Object();
			} else {
				presentQueue = queue;
				submitLock = presentLock;
			}

			VmaVulkanFunctions functions = VmaVulkanFunctions.calloc(stack).set(instance, device);
			VmaAllocatorCreateInfo allocatorInfo = VmaAllocatorCreateInfo.calloc(stack)
					.instance(instance).physicalDevice(physicalDevice).device(device)
					.pVulkanFunctions(functions).vulkanApiVersion(VK13.VK_API_VERSION_1_3);
			check(Vma.vmaCreateAllocator(allocatorInfo, p), "vmaCreateAllocator");
			allocator = p.get(0);

			LongBuffer pPool = stack.mallocLong(1);
			check(vkCreateCommandPool(device, VkCommandPoolCreateInfo.calloc(stack).sType$Default()
					.flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT).queueFamilyIndex(queueFamily), null, pPool), "command pool");
			commandPool = pPool.get(0);
		}
	}

	private static boolean hasLayer(String name) {
		try (MemoryStack stack = stackPush()) {
			IntBuffer count = stack.mallocInt(1);
			vkEnumerateInstanceLayerProperties(count, null);
			try (VkLayerProperties.Buffer layers = VkLayerProperties.malloc(count.get(0))) {
				vkEnumerateInstanceLayerProperties(count, layers);
				for (VkLayerProperties layer : layers) {
					if (layer.layerNameString().equals(name)) {
						return true;
					}
				}
			}
			return false;
		}
	}

	/** Validation messages on stderr with the Java stack that caused them (the first 200). */
	private long createMessenger(VkInstance target) {
		messengerCallback = VkDebugUtilsMessengerCallbackEXT.create((severity, types, data, user) -> {
			if (reported++ < 200) {
				String message = VkDebugUtilsMessengerCallbackDataEXT.create(data).pMessageString();
				StringBuilder where = new StringBuilder();
				StackWalker.getInstance().walk(frames -> frames.filter(f -> !f.getClassName().startsWith("org.lwjgl"))
						.skip(1).limit(10).toList())
						.forEach(f -> where.append("\n      at ").append(f));
				System.err.println("[VK] " + message + where);
			}
			return VK_FALSE;
		});
		try (MemoryStack stack = stackPush()) {
			VkDebugUtilsMessengerCreateInfoEXT info = VkDebugUtilsMessengerCreateInfoEXT.calloc(stack).sType$Default()
					.messageSeverity(EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT
							| EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT)
					.messageType(EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT
							| EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT)
					.pfnUserCallback(messengerCallback);
			LongBuffer p = stack.mallocLong(1);
			check(EXTDebugUtils.vkCreateDebugUtilsMessengerEXT(target, info, null, p), "debug messenger");
			return p.get(0);
		}
	}

	/** Why this machine can't run the renderer (no surface needed), or null if some card can. */
	public static String probe() {
		try (MemoryStack stack = stackPush()) {
			VkApplicationInfo app = VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK13.VK_API_VERSION_1_3);
			PointerBuffer p = stack.mallocPointer(1);
			// with the window system's surface extensions, so a card can be asked whether it can present at all
			VkInstanceCreateInfo info = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(app)
					.ppEnabledExtensionNames(GLFWVulkan.glfwGetRequiredInstanceExtensions());
			int result = vkCreateInstance(info, null, p);
			if (result != VK_SUCCESS) {
				return "no Vulkan 1.3 (vkCreateInstance " + result + ")";
			}
			VkInstance probe = new VkInstance(p.get(0), info);
			try {
				IntBuffer count = stack.mallocInt(1);
				vkEnumeratePhysicalDevices(probe, count, null);
				if (count.get(0) == 0) {
					return "no Vulkan graphics card";
				}
				PointerBuffer devices = stack.mallocPointer(count.get(0));
				vkEnumeratePhysicalDevices(probe, count, devices);
				String why = "no Vulkan graphics card";
				for (int i = 0; i < devices.capacity(); i++) {
					VkPhysicalDevice device = new VkPhysicalDevice(devices.get(i), probe);
					String reason = unsupportedReason(device);
					if (reason == null && !canPresent(probe, device)) {
						// a hybrid laptop whose dedicated chip can't show a window would end up on the integrated one
						reason = "the dedicated graphics card can't show this window";
					}
					if (reason == null) {
						return null;
					}
					why = reason;
				}
				return why;
			} finally {
				vkDestroyInstance(probe, null);
			}
		}
	}

	private static boolean canPresent(VkInstance instance, VkPhysicalDevice device) {
		try (MemoryStack stack = stackPush()) {
			IntBuffer count = stack.mallocInt(1);
			vkGetPhysicalDeviceQueueFamilyProperties(device, count, null);
			VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(count.get(0), stack);
			vkGetPhysicalDeviceQueueFamilyProperties(device, count, families);
			for (int i = 0; i < families.capacity(); i++) {
				if ((families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) != 0
						&& GLFWVulkan.glfwGetPhysicalDevicePresentationSupport(instance, device, i)) {
					return true;
				}
			}
			return false;
		}
	}

	/** Why this card can't run the renderer, or null if it can. */
	private static String unsupportedReason(VkPhysicalDevice device) {
		try (MemoryStack stack = stackPush()) {
			VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.malloc(stack);
			vkGetPhysicalDeviceProperties(device, props);
			if (props.deviceType() == VK_PHYSICAL_DEVICE_TYPE_CPU) {
				return props.deviceNameString() + ": software renderer";
			}
			if (!Boolean.getBoolean("velo.vulkan.anyGpu")) {
				if (props.deviceType() != VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) {
					return props.deviceNameString() + ": integrated graphics stay on OpenGL";
				}
				if (!goodGpu.test(props.deviceNameString())) {
					return props.deviceNameString() + ": not a graphics card Velo's Vulkan is turned on for";
				}
			}
			if (props.apiVersion() < VK13.VK_API_VERSION_1_3) {
				return props.deviceNameString() + ": Vulkan 1.3 needed (driver too old)";
			}
			IntBuffer count = stack.mallocInt(1);
			vkEnumerateDeviceExtensionProperties(device, (String) null, count, null);
			Set<String> names = new HashSet<>();
			try (VkExtensionProperties.Buffer extensions = VkExtensionProperties.malloc(count.get(0))) {
				vkEnumerateDeviceExtensionProperties(device, (String) null, count, extensions);
				for (VkExtensionProperties e : extensions) {
					names.add(e.extensionNameString());
				}
			}
			for (String needed : List.of(VK_KHR_SWAPCHAIN_EXTENSION_NAME, VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME)) {
				if (!names.contains(needed)) {
					return props.deviceNameString() + ": " + needed + " missing";
				}
			}
			return null;
		}
	}

	private int graphicsPresentFamily(VkPhysicalDevice candidate) {
		try (MemoryStack stack = stackPush()) {
			IntBuffer count = stack.mallocInt(1);
			vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, null);
			VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(count.get(0), stack);
			vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, families);
			IntBuffer present = stack.mallocInt(1);
			for (int i = 0; i < families.capacity(); i++) {
				vkGetPhysicalDeviceSurfaceSupportKHR(candidate, i, surface, present);
				if ((families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) != 0 && present.get(0) == VK_TRUE) {
					return i;
				}
			}
			return -1;
		}
	}

	// ---------------------------------------------------------------- memory

	/** {@code hostVisible}: kept mapped for writing from the CPU. */
	public Buffer createBuffer(long size, int usage, boolean hostVisible) {
		try (MemoryStack stack = stackPush()) {
			VkBufferCreateInfo info = VkBufferCreateInfo.calloc(stack).sType$Default()
					.size(Math.max(size, 4)).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
			VmaAllocationCreateInfo alloc = VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO);
			if (hostVisible) {
				alloc.flags(Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT | Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT)
						.requiredFlags(VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
			}
			LongBuffer pBuffer = stack.mallocLong(1);
			PointerBuffer pAlloc = stack.mallocPointer(1);
			VmaAllocationInfo out = VmaAllocationInfo.malloc(stack);
			check(Vma.vmaCreateBuffer(allocator, info, alloc, pBuffer, pAlloc, out), "buffer of " + size);
			return new Buffer(pBuffer.get(0), pAlloc.get(0), size, out.pMappedData());
		}
	}

	/** Host visible and cached: for reading back what the GPU wrote. */
	public Buffer createReadbackBuffer(long size, int usage) {
		try (MemoryStack stack = stackPush()) {
			VkBufferCreateInfo info = VkBufferCreateInfo.calloc(stack).sType$Default()
					.size(Math.max(size, 4)).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
			VmaAllocationCreateInfo alloc = VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO)
					.flags(Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT | Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT)
					.requiredFlags(VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)
					.preferredFlags(VK_MEMORY_PROPERTY_HOST_CACHED_BIT);
			LongBuffer pBuffer = stack.mallocLong(1);
			PointerBuffer pAlloc = stack.mallocPointer(1);
			VmaAllocationInfo out = VmaAllocationInfo.malloc(stack);
			check(Vma.vmaCreateBuffer(allocator, info, alloc, pBuffer, pAlloc, out), "readback buffer of " + size);
			return new Buffer(pBuffer.get(0), pAlloc.get(0), size, out.pMappedData());
		}
	}

	/** CPU-written scratch memory in system RAM (the card reads it over the bus) or in the card's visible memory. */
	public Buffer createScratchBuffer(long size, int usage) {
		if ("bar".equals(System.getProperty("velo.vulkan.ring"))) {
			return createBuffer(size, usage, true);
		}
		try (MemoryStack stack = stackPush()) {
			VkBufferCreateInfo info = VkBufferCreateInfo.calloc(stack).sType$Default()
					.size(Math.max(size, 4)).usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
			VmaAllocationCreateInfo alloc = VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_HOST)
					.flags(Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT | Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT)
					.requiredFlags(VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
			LongBuffer pBuffer = stack.mallocLong(1);
			PointerBuffer pAlloc = stack.mallocPointer(1);
			VmaAllocationInfo out = VmaAllocationInfo.malloc(stack);
			check(Vma.vmaCreateBuffer(allocator, info, alloc, pBuffer, pAlloc, out), "scratch of " + size);
			return new Buffer(pBuffer.get(0), pAlloc.get(0), size, out.pMappedData());
		}
	}

	/** "allocations, MB used / MB held" of everything allocated: a number that keeps climbing is a leak. */
	public String memoryStats() {
		try (MemoryStack stack = stackPush()) {
			VmaTotalStatistics stats = VmaTotalStatistics.calloc(stack);
			Vma.vmaCalculateStatistics(allocator, stats);
			var total = stats.total().statistics();
			return total.allocationCount() + " allocations, " + (total.allocationBytes() >> 20) + " MB used / "
					+ (total.blockBytes() >> 20) + " MB held";
		}
	}

	public void destroy(Buffer buffer) {
		Vma.vmaDestroyBuffer(allocator, buffer.handle(), buffer.allocation());
	}

	public Image createImage(int width, int height, int format, int usage, int mipLevels, int layers, boolean cube) {
		return createImage(width, height, 1, format, usage, mipLevels, layers, cube);
	}

	/** {@code depth} > 1: a 3D image (one layer, no cube). */
	public Image createImage(int width, int height, int depth, int format, int usage, int mipLevels, int layers, boolean cube) {
		try (MemoryStack stack = stackPush()) {
			VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default()
					.imageType(depth > 1 ? VK_IMAGE_TYPE_3D : VK_IMAGE_TYPE_2D).format(format).mipLevels(mipLevels).arrayLayers(layers)
					.samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL).usage(usage)
					.sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED)
					.flags(cube ? VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT : 0);
			info.extent().set(width, height, Math.max(1, depth));
			VmaAllocationCreateInfo alloc = VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO);
			LongBuffer pImage = stack.mallocLong(1);
			PointerBuffer pAlloc = stack.mallocPointer(1);
			check(Vma.vmaCreateImage(allocator, info, alloc, pImage, pAlloc, null), "image " + width + "x" + height);
			return new Image(pImage.get(0), pAlloc.get(0), format, width, height, mipLevels, layers, Math.max(1, depth));
		}
	}

	public void destroy(Image image) {
		Vma.vmaDestroyImage(allocator, image.handle(), image.allocation());
	}

	public long createView(Image image, int aspect, int baseMip, int mips, boolean cube) {
		try (MemoryStack stack = stackPush()) {
			VkImageViewCreateInfo info = VkImageViewCreateInfo.calloc(stack).sType$Default()
					.image(image.handle()).viewType(cube ? VK_IMAGE_VIEW_TYPE_CUBE : image.depth() > 1 ? VK_IMAGE_VIEW_TYPE_3D : VK_IMAGE_VIEW_TYPE_2D)
					.format(image.format());
			info.subresourceRange().set(aspect, baseMip, mips, 0, cube ? 6 : 1);
			LongBuffer p = stack.mallocLong(1);
			check(vkCreateImageView(device, info, null, p), "image view");
			return p.get(0);
		}
	}

	// ---------------------------------------------------------------- swapchain

	/** (Re)creates the swapchain for the window's current size. False while the window has no area. */
	public boolean createSwapchain(int width, int height) {
		try (MemoryStack stack = stackPush()) {
			VkSurfaceCapabilitiesKHR caps = VkSurfaceCapabilitiesKHR.malloc(stack);
			check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physicalDevice, surface, caps), "surface capabilities");
			if (caps.currentExtent().width() != 0xFFFFFFFF) {
				width = caps.currentExtent().width();
				height = caps.currentExtent().height();
			}
			if (width <= 0 || height <= 0) {
				return false;
			}
			IntBuffer count = stack.mallocInt(1);
			vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, count, null);
			VkSurfaceFormatKHR.Buffer formats = VkSurfaceFormatKHR.malloc(count.get(0), stack);
			vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, count, formats);
			int format = formats.get(0).format();
			int colorSpace = formats.get(0).colorSpace();
			for (VkSurfaceFormatKHR f : formats) {
				// plain UNORM like OpenGL's default framebuffer: no gamma conversion on the way out
				if (f.format() == VK_FORMAT_B8G8R8A8_UNORM || f.format() == VK_FORMAT_R8G8B8A8_UNORM) {
					format = f.format();
					colorSpace = f.colorSpace();
					break;
				}
			}
			vkGetPhysicalDeviceSurfacePresentModesKHR(physicalDevice, surface, count, null);
			IntBuffer modes = stack.mallocInt(count.get(0));
			vkGetPhysicalDeviceSurfacePresentModesKHR(physicalDevice, surface, count, modes);
			int mode = VK_PRESENT_MODE_FIFO_KHR;
			if (!vsync) {
				for (int wanted : new int[] {VK_PRESENT_MODE_IMMEDIATE_KHR, VK_PRESENT_MODE_MAILBOX_KHR}) {
					boolean found = false;
					for (int i = 0; i < modes.capacity(); i++) {
						found |= modes.get(i) == wanted;
					}
					if (found) {
						mode = wanted;
						break;
					}
				}
			}
			int images = Math.max(caps.minImageCount() + 1, 3);
			if (caps.maxImageCount() > 0) {
				images = Math.min(images, caps.maxImageCount());
			}
			long old = swapchain;
			VkSwapchainCreateInfoKHR info = VkSwapchainCreateInfoKHR.calloc(stack).sType$Default()
					.surface(surface).minImageCount(images).imageFormat(format).imageColorSpace(colorSpace)
					.imageArrayLayers(1).imageUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)
					.imageSharingMode(VK_SHARING_MODE_EXCLUSIVE).preTransform(caps.currentTransform())
					.compositeAlpha(VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR).presentMode(mode).clipped(true).oldSwapchain(old);
			info.imageExtent().set(width, height);
			LongBuffer p = stack.mallocLong(1);
			vkDeviceWaitIdle(device);
			check(vkCreateSwapchainKHR(device, info, null, p), "swapchain");
			swapchain = p.get(0);
			if (old != 0) {
				vkDestroySwapchainKHR(device, old, null);
			}
			vkGetSwapchainImagesKHR(device, swapchain, count, null);
			LongBuffer handles = stack.mallocLong(count.get(0));
			vkGetSwapchainImagesKHR(device, swapchain, count, handles);
			swapImages = new long[count.get(0)];
			handles.get(0, swapImages);
			swapFormat = format;
			swapWidth = width;
			swapHeight = height;
			return true;
		}
	}

	/**
	 * Lets go of the window before it is destroyed: NVIDIA's driver otherwise cleans the swapchain up as the process
	 * exits, after the display connection is gone, and aborts.
	 */
	public void releaseWindow() {
		if (surface == 0) {
			return;
		}
		if (swapchain != 0) {
			vkDestroySwapchainKHR(device, swapchain, null);
			swapchain = 0;
		}
		vkDestroySurfaceKHR(instance, surface, null);
		surface = 0;
	}

	public long swapchain() {
		return swapchain;
	}

	public long swapImage(int index) {
		return swapImages[index];
	}

	public int swapImageCount() {
		return swapImages.length;
	}

	public int swapWidth() {
		return swapWidth;
	}

	public int swapHeight() {
		return swapHeight;
	}

	public void setVsync(boolean value) {
		if (vsync != value) {
			vsync = value;
			if (swapchain != 0) {
				createSwapchain(swapWidth, swapHeight);
			}
		}
	}

	public int apiVersion() {
		return properties.apiVersion();
	}

	public int driverVersion() {
		return properties.driverVersion();
	}

	public int vendorId() {
		return properties.vendorID();
	}

	// ---------------------------------------------------------------- helpers

	/** Told when the driver drops the device, before the exception ends the game. */
	public static Runnable onDeviceLost = () -> {
	};
	/** Names of dedicated cards whose Vulkan driver is trusted. */
	public static java.util.function.Predicate<String> goodGpu = name -> true;

	public static void check(int result, String what) {
		if (result == -4) { // VK_ERROR_DEVICE_LOST
			onDeviceLost.run();
		}
		if (result != VK_SUCCESS) {
			throw new IllegalStateException("Vulkan " + what + " failed: " + result);
		}
	}

	/** A whole-image layout change with a full barrier (simple and correct; the fast paths batch these). */
	public static void layoutBarrier(VkCommandBuffer cmd, long image, int aspect, int oldLayout, int newLayout, int mips, int layers) {
		try (MemoryStack stack = stackPush()) {
			VkImageMemoryBarrier2.Buffer barrier = VkImageMemoryBarrier2.calloc(1, stack);
			barrier.get(0).sType$Default()
					.srcStageMask(VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT).srcAccessMask(VK13.VK_ACCESS_2_MEMORY_WRITE_BIT)
					.dstStageMask(VK13.VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT)
					.dstAccessMask(VK13.VK_ACCESS_2_MEMORY_READ_BIT | VK13.VK_ACCESS_2_MEMORY_WRITE_BIT)
					.oldLayout(oldLayout).newLayout(newLayout)
					.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
					.image(image);
			barrier.get(0).subresourceRange().set(aspect, 0, mips, 0, layers);
			VK13.vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
		}
	}

	public List<VkCommandBuffer> allocateCommandBuffers(int n) {
		try (MemoryStack stack = stackPush()) {
			PointerBuffer p = stack.mallocPointer(n);
			check(vkAllocateCommandBuffers(device, VkCommandBufferAllocateInfo.calloc(stack).sType$Default()
					.commandPool(commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(n), p), "command buffers");
			List<VkCommandBuffer> out = new ArrayList<>(n);
			for (int i = 0; i < n; i++) {
				out.add(new VkCommandBuffer(p.get(i), device));
			}
			return out;
		}
	}

	public static long glfwWindowNoApi(int width, int height, String title) {
		GLFW.glfwDefaultWindowHints();
		GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
		return GLFW.glfwCreateWindow(width, height, title, 0, 0);
	}

	@Override
	public void close() {
		vkDeviceWaitIdle(device);
		releaseWindow();
		vkDestroyCommandPool(device, commandPool, null);
		Vma.vmaDestroyAllocator(allocator);
		vkDestroyDevice(device, null);
		if (messenger != 0) {
			EXTDebugUtils.vkDestroyDebugUtilsMessengerEXT(instance, messenger, null);
			messengerCallback.free();
		}
		vkDestroyInstance(instance, null);
		properties.free();
	}
}

package net.veloclient.velo.client.modules.rendering;

/**
 * What the shader pack runtime (dev builds, 26.2) needs from the game's Vulkan backend beyond its public API: 3D
 * images, storage images (image load/store) and compute dispatches. VeloShadersVk*Mixin read this; everything is off
 * unless the pack runtime sets it. Plain Java so it compiles on every version.
 */
public final class PackVulkan {

	/** Storage images in a pack program are renamed to this prefix: their bindings become STORAGE_IMAGE descriptors. */
	public static final String STORAGE_PREFIX = "velo_img_";

	/** While set: the texture being created is a 3D image of this depth (createTexture is called with 1 layer). */
	public static final ThreadLocal<Integer> VOLUME_DEPTH = new ThreadLocal<>();

	/** While set: the texture being created can also be used as a storage image. */
	public static final ThreadLocal<Boolean> STORAGE = new ThreadLocal<>();

	/** 3D textures (their views get the 3D view type). */
	public static final java.util.Set<Object> VOLUMES = java.util.Collections.synchronizedSet(
			java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

	/** Storage buffer blocks (bufferObject.N) are renamed to this prefix: their bindings become STORAGE_BUFFER descriptors. */
	public static final String STORAGE_BUFFER_PREFIX = "velo_ssbo_";

	/** Geometry stage GLSL by pipeline location (Identifier string): those pipelines get a third shader stage. */
	public static final java.util.Map<String, String> GEOMETRY = new java.util.concurrent.ConcurrentHashMap<>();

	/** While a pipeline with a geometry stage is being built: its VkShaderModule (set by the compiler mixin). */
	public static final ThreadLocal<Long> PENDING_GEOMETRY = new ThreadLocal<>();

	/** True while a pack runs: SPIR-V reflection also lists storage images, sampler checks accept 3D. */
	public static volatile boolean active;

	private PackVulkan() {
	}

	public static boolean isStorageBuffer(String name) {
		return name != null && name.startsWith(STORAGE_BUFFER_PREFIX);
	}

	public static boolean isStorage(String name) {
		return name != null && name.startsWith(STORAGE_PREFIX);
	}
}

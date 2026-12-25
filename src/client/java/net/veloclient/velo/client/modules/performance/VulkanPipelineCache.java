package net.veloclient.velo.client.modules.performance;

//? if >=26.2 {
/*import net.minecraft.client.Minecraft;
import net.veloclient.velo.VeloClient;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkAllocationCallbacks;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkGraphicsPipelineCreateInfo;
import org.lwjgl.vulkan.VkPipelineCacheCreateInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
*///?}

/**
 * A persistent {@code VkPipelineCache} for vanilla's Vulkan renderer (26.2+), which otherwise
 * creates every pipeline with no cache, so the driver recompiles all of them on every launch and
 * resource reload. Loaded from {@link ShaderCache#pipelineCacheFile()} when the first pipeline is
 * created, saved a few seconds after the last new pipeline and when the device closes.
 *
 * <p>The file is wrapped in a small header of our own (magic, length, CRC32) so a truncated or
 * corrupted file is discarded instead of handed to the driver; the driver additionally checks its
 * own header and ignores data from a different GPU or driver version.
 */
public final class VulkanPipelineCache {

	//? if >=26.2 {
	/*private static final int MAGIC = 0x56504331; // "VPC1"
	private static final long SAVE_DELAY_SECONDS = 4;
	private static final ScheduledExecutorService SAVER = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread thread = new Thread(r, "velo-pipeline-cache");
		thread.setDaemon(true);
		return thread;
	});

	private static volatile VkDevice device;
	private static volatile long cache;
	private static volatile boolean dirty;
	// size of the cache data last written by this session; -1 before the first save
	private static volatile int savedLength = -1;
	private static ScheduledFuture<?> pendingSave;
	// VkPipelineCache is internally synchronized, so pipelines compile in parallel (read lock) - this used to be one
	// global lock around vkCreateGraphicsPipelines, which put every pipeline compile, from every compile thread, in
	// a single line. Only creating and destroying the cache object itself takes the write lock.
	private static final java.util.concurrent.locks.ReentrantReadWriteLock LOCK = new java.util.concurrent.locks.ReentrantReadWriteLock();

	private VulkanPipelineCache() {
	}

	// Replaces vanilla's {@code vkCreateGraphicsPipelines(device, 0L, ...)} - same call, plus our cache. {@code create} is the
	// wrapped vanilla call (VulkanPipelineCacheMixin), so another mod wrapping it still runs.
	public static int createGraphicsPipelines(VkDevice vkDevice, long ignoredCache, VkGraphicsPipelineCreateInfo.Buffer info,
			VkAllocationCallbacks allocator, LongBuffer pipelines, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> create) {
		if (!ShaderCache.enabled) {
			return create.call(vkDevice, 0L, info, allocator, pipelines);
		}
		if (device != vkDevice || cache == 0L) {
			LOCK.writeLock().lock();
			try {
				handleFor(vkDevice);
			} finally {
				LOCK.writeLock().unlock();
			}
		}
		long handle;
		int result;
		long started = System.nanoTime();
		LOCK.readLock().lock();
		try {
			handle = device == vkDevice ? cache : 0L;
			result = create.call(vkDevice, handle, info, allocator, pipelines);
		} finally {
			LOCK.readLock().unlock();
		}
		ShaderCache.recordPipeline(System.nanoTime() - started);
		if (handle != 0L) {
			dirty = true;
			scheduleSave();
		}
		return result;
	}

	// Caller holds the write lock.
	private static long handleFor(VkDevice vkDevice) {
		if (device == vkDevice && cache != 0L) {
			return cache;
		}
		device = vkDevice;
		cache = createCache(vkDevice, readInitialData());
		if (cache == 0L) {
			// The driver didn't like our data (can't happen with a valid header, but be safe): start empty.
			cache = createCache(vkDevice, null);
		}
		return cache;
	}

	private static long createCache(VkDevice vkDevice, byte[] initialData) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPipelineCacheCreateInfo createInfo = VkPipelineCacheCreateInfo.calloc(stack).sType$Default();
			ByteBuffer data = null;
			if (initialData != null && initialData.length > 0) {
				data = MemoryUtil.memAlloc(initialData.length);
				data.put(initialData).flip();
				createInfo.pInitialData(data);
			}
			try {
				LongBuffer out = stack.mallocLong(1);
				int result = VK10.vkCreatePipelineCache(vkDevice, createInfo, null, out);
				if (result != VK10.VK_SUCCESS) {
					VeloClient.LOGGER.warn("Velo shader cache: vkCreatePipelineCache failed ({}), continuing without it", result);
					return 0L;
				}
				if (initialData != null) {
					VeloClient.LOGGER.info("Velo shader cache: loaded {} KB of Vulkan pipeline cache", initialData.length / 1024);
				}
				return out.get(0);
			} finally {
				if (data != null) {
					MemoryUtil.memFree(data);
				}
			}
		}
	}

	private static byte[] readInitialData() {
		try {
			var file = ShaderCache.pipelineCacheFile();
			if (!Files.exists(file)) {
				return null;
			}
			ByteBuffer raw = ByteBuffer.wrap(Files.readAllBytes(file));
			if (raw.remaining() < 16 || raw.getInt() != MAGIC) {
				return null;
			}
			int length = raw.getInt();
			long crc = raw.getLong();
			if (length < 0 || length != raw.remaining()) {
				return null;
			}
			byte[] payload = new byte[length];
			raw.get(payload);
			CRC32 check = new CRC32();
			check.update(payload);
			return check.getValue() == crc ? payload : null;
		} catch (Exception e) {
			return null;
		}
	}

	private static synchronized void scheduleSave() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
		}
		// Saved on our own thread, a moment after the last new pipeline. It used to hop to the render thread: reading out,
		// checksumming and writing ~25 MB there was a 50+ ms frame (spike recorder, 2026-11-21 - it hit right as the death
		// screen opened). The cache is internally synchronized and the read lock in saveNow keeps it alive meanwhile.
		pendingSave = SAVER.schedule(VulkanPipelineCache::saveNow, SAVE_DELAY_SECONDS, TimeUnit.SECONDS);
	}

	public static void saveNow() {
		// Read lock: reading the cache's data may run alongside pipeline creation, just not alongside its destruction.
		LOCK.readLock().lock();
		try {
			saveLocked();
		} finally {
			LOCK.readLock().unlock();
		}
	}

	private static void saveLocked() {
		VkDevice device = VulkanPipelineCache.device;
		long cache = VulkanPipelineCache.cache;
		if (!dirty || device == null || cache == 0L) {
			return;
		}
		dirty = false;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer size = stack.mallocPointer(1);
			if (VK10.vkGetPipelineCacheData(device, cache, size, null) != VK10.VK_SUCCESS || size.get(0) <= 0) {
				return;
			}
			int length = (int) Math.min(Integer.MAX_VALUE - 64, size.get(0));
			// Every pipeline compile marks the cache dirty, also one the cache already knew. The data only ever grows with
			// something new, so the same size means the same file: writing ~29 MB again was for nothing.
			if (length == savedLength) {
				return;
			}
			ByteBuffer data = MemoryUtil.memAlloc(length);
			try {
				size.put(0, length);
				if (VK10.vkGetPipelineCacheData(device, cache, size, data) != VK10.VK_SUCCESS) {
					return;
				}
				int written = (int) size.get(0);
				byte[] file = new byte[16 + written];
				data.get(0, file, 16, written);
				CRC32 crc = new CRC32();
				crc.update(file, 16, written);
				ByteBuffer.wrap(file).putInt(MAGIC).putInt(written).putLong(crc.getValue());
				ShaderCache.writeAtomically(ShaderCache.pipelineCacheFile(), file);
				savedLength = length;
				VeloClient.LOGGER.info("Velo shader cache: saved {} KB of Vulkan pipeline cache. {}", written / 1024, ShaderCache.summary());
			} finally {
				MemoryUtil.memFree(data);
			}
		} catch (Exception e) {
			VeloClient.LOGGER.debug("Velo shader cache: saving the pipeline cache failed", e);
		}
	}

	// The device is about to be destroyed: save, then free our cache object while the device still exists.
	public static void onDeviceClosing(VkDevice closing) {
		LOCK.writeLock().lock();
		try {
			if (closing != device || cache == 0L) {
				return;
			}
			synchronized (VulkanPipelineCache.class) {
				if (pendingSave != null) {
					pendingSave.cancel(false);
				}
			}
			dirty = true;
			saveLocked();
			VK10.vkDestroyPipelineCache(device, cache, null);
			cache = 0L;
			device = null;
		} finally {
			LOCK.writeLock().unlock();
		}
	}
	*///?}
}

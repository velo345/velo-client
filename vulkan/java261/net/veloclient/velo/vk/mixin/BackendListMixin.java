package net.veloclient.velo.vk.mixin;

import com.mojang.blaze3d.systems.GpuBackend;
import net.minecraft.client.Minecraft;
import net.veloclient.velo.vk.VkBoot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 26.1 tries the graphics backends of a list in order and takes the first that starts (window + device). Velo's Vulkan
 * backend goes in front of OpenGL when this start uses it, so any failure while starting it continues on OpenGL.
 */
@Mixin(Minecraft.class)
public class BackendListMixin {

	@ModifyVariable(method = "<init>", at = @At("STORE"))
	private GpuBackend[] velo$vulkanFirst(GpuBackend[] backends) {
		if (!VkBoot.active()) {
			return backends;
		}
		GpuBackend[] withVulkan = new GpuBackend[backends.length + 1];
		withVulkan[0] = new VkBoot.Backend();
		System.arraycopy(backends, 0, withVulkan, 1, backends.length);
		return withVulkan;
	}
}

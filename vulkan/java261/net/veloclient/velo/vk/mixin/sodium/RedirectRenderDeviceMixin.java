package net.veloclient.velo.vk.mixin.sodium;

import org.spongepowered.asm.mixin.Mixin;

/** Marks the class for the plugin's call redirection. */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.device.RenderDevice", remap = false)
public interface RedirectRenderDeviceMixin {
}

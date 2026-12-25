package net.veloclient.velo.vk.mixin.sodium;

import org.spongepowered.asm.mixin.Mixin;

/** Marks the class for the plugin's call redirection. */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer", remap = false)
public class RedirectGlBufferMixin {
}

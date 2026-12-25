package net.veloclient.velo.vk.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * The settings screens of EntityCulling / WaveyCapes (trender) call OpenGL directly. 1.21.11 draws GUIs later in one go,
 * so those state changes did nothing there anyway; on Vulkan they would end the game. Marks the class for the plugin.
 */
@Pseudo
@Mixin(targets = "dev.tr7zw.trender.gui.client.CottonClientScreen", remap = false)
public class RedirectTrenderScreenMixin {
}

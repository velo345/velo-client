package net.veloclient.velo.vk.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;

/** Marks the class for {@link VkMixinPlugin}'s call redirection (applied last, after other mods' mixins). */
@Mixin(value = RenderSystem.class, priority = 3000)
public class RedirectRenderSystemMixin {
}

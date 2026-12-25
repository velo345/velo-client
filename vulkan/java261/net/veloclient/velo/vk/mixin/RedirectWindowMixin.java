package net.veloclient.velo.vk.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;

/** Marks the class for {@link VkMixinPlugin}'s call redirection (applied last, after other mods' mixins). */
@Mixin(value = Window.class, priority = 3000)
public class RedirectWindowMixin {
}

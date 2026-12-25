package net.veloclient.velo.vk.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;

/** Marks the class for {@link VkMixinPlugin}'s call redirection (applied last, after other mods' mixins). */
@Mixin(value = MinecraftClient.class, priority = 3000)
public class RedirectClientMixin {
}

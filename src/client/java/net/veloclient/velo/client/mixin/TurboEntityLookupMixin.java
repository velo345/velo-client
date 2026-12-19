package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo (26.2+): tells StaticDisplays when an entity joined or left a level's lookup, so the list of entities the extraction
 * loop visits (frozen displays left out) is rebuilt. Any thread (the integrated server has lookups too): one atomic counter.
 */
//? if >=26.2 {
/*@Mixin(net.minecraft.world.level.entity.EntityLookup.class)
public abstract class TurboEntityLookupMixin {

	@Inject(method = "add", at = @At("HEAD"), require = 0)
	private void velo$added(net.minecraft.world.level.entity.EntityAccess entity, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.entitySetChanged();
	}

	@Inject(method = "remove", at = @At("HEAD"), require = 0)
	private void velo$removed(net.minecraft.world.level.entity.EntityAccess entity, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.entitySetChanged();
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityLookupMixin {
}
//?}

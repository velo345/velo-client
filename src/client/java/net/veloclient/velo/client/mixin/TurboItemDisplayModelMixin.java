package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo: an item display's item model is resolved again only when its item changed. Vanilla resolves it (layers,
 * model properties, tints) for every item display every frame; Velo recycles the render states (RecycledStates), so the
 * state still holds what was resolved for this very item two frames ago. Animated models (compass, clock, time-based
 * properties) and anything older than half a second are resolved as before. Off with Turbo. 26.2.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(targets = "net.minecraft.client.renderer.entity.DisplayRenderer$ItemDisplayRenderer")
public abstract class TurboItemDisplayModelMixin {

	@WrapOperation(method = "extractRenderState(Lnet/minecraft/world/entity/Display$ItemDisplay;Lnet/minecraft/client/renderer/entity/state/ItemDisplayEntityRenderState;F)V",
			require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForNonLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/Entity;)V"))
	private void velo$keepModel(net.minecraft.client.renderer.item.ItemModelResolver resolver, net.minecraft.client.renderer.item.ItemStackRenderState out,
			net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.ItemDisplayContext context, net.minecraft.world.entity.Entity entity,
			Operation<Void> original) {
		if (net.veloclient.velo.client.modules.performance.ItemDisplayModels.kept(out, stack, context, entity)) {
			return;
		}
		original.call(resolver, out, stack, context, entity);
		net.veloclient.velo.client.modules.performance.ItemDisplayModels.resolved(out, stack, context, entity);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboItemDisplayModelMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}

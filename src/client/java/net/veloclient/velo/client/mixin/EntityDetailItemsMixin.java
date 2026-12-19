package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.9 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.render.entity.state.ArmedEntityRenderState;
import net.minecraft.client.render.item.ItemRenderState;
import net.veloclient.velo.client.modules.performance.EntityDetailModule;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.veloclient.velo.client.modules.performance.EntityDetailModule;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Entity Detail Distance: a far entity whose layers are skipped never draws its held items, so their item models are
 * not resolved either (model lookup, components, property selectors - per hand, per entity, per frame). The hand states
 * are just cleared, exactly what an empty hand gives.
 */
//? if >=1.21.9 && <26.1 {
@Mixin(ArmedEntityRenderState.class)
public abstract class EntityDetailItemsMixin {

	@WrapOperation(method = "updateRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/item/ItemModelManager;updateForLivingEntity(Lnet/minecraft/client/render/item/ItemRenderState;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/entity/LivingEntity;)V"))
	private static void velo$farHand(net.minecraft.client.item.ItemModelManager manager, ItemRenderState into, net.minecraft.item.ItemStack stack,
			net.minecraft.item.ItemDisplayContext context, net.minecraft.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		if (EntityDetailModule.skipLayers(state.entityType == net.minecraft.entity.EntityType.PLAYER, state.squaredDistanceToCamera)) {
			into.clear();
			return;
		}
		original.call(manager, into, stack, context, entity);
	}
}
//?} else if >=26.2 {
/*@Mixin(ArmedEntityRenderState.class)
public abstract class EntityDetailItemsMixin {

	@WrapOperation(method = "extractArmedEntityRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
	private static void velo$farHand(net.minecraft.client.renderer.item.ItemModelResolver manager, ItemStackRenderState into, net.minecraft.world.item.ItemStack stack,
			net.minecraft.world.item.ItemDisplayContext context, net.minecraft.world.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		if (EntityDetailModule.skipLayers(state.entityType == net.minecraft.world.entity.EntityTypes.PLAYER, state.distanceToCameraSq)) {
			into.clear();
			return;
		}
		original.call(manager, into, stack, context, entity);
	}
}
*///?} else if >=26.1 {
/*@Mixin(ArmedEntityRenderState.class)
public abstract class EntityDetailItemsMixin {

	@WrapOperation(method = "extractArmedEntityRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
	private static void velo$farHand(net.minecraft.client.renderer.item.ItemModelResolver manager, ItemStackRenderState into, net.minecraft.world.item.ItemStack stack,
			net.minecraft.world.item.ItemDisplayContext context, net.minecraft.world.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		if (EntityDetailModule.skipLayers(state.entityType == net.minecraft.world.entity.EntityType.PLAYER, state.distanceToCameraSq)) {
			into.clear();
			return;
		}
		original.call(manager, into, stack, context, entity);
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EntityDetailItemsMixin {
	// no render states before 1.21.9's hand signature
}
*///?}

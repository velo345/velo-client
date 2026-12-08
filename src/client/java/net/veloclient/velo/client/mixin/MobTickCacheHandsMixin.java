package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.4 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.render.entity.state.ArmedEntityRenderState;
import net.minecraft.client.render.item.ItemRenderState;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo - mob data once per tick: the item models in a mob's hands. Drawing only reads an item render state, so the
 * one built earlier in the same tick for the same stack is put into this frame's state instead of building it again.
 */
//? if >=1.21.9 && <26.1 {
@Mixin(ArmedEntityRenderState.class)
public abstract class MobTickCacheHandsMixin {

	@WrapOperation(method = "updateRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/item/ItemModelManager;updateForLivingEntity(Lnet/minecraft/client/render/item/ItemRenderState;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/entity/LivingEntity;)V"))
	private static void velo$hand(net.minecraft.client.item.ItemModelManager manager, ItemRenderState into, net.minecraft.item.ItemStack stack,
			net.minecraft.item.ItemDisplayContext context, net.minecraft.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		// players keep vanilla's path: their items are the ones looked at closely (and there are few of them)
		MobTickCache.Kept kept = entity instanceof net.minecraft.entity.player.PlayerEntity ? null : MobTickCache.of(entity);
		if (kept == null) {
			original.call(manager, into, stack, context, entity);
			return;
		}
		boolean right = into == state.rightHandItemState;
		int bit = right ? MobTickCache.Kept.RIGHT : MobTickCache.Kept.LEFT;
		if ((kept.have & bit) != 0 && (right ? kept.rightStack : kept.leftStack) == stack) {
			ItemRenderState before = (ItemRenderState) (right ? kept.rightModel : kept.leftModel);
			if (right) {
				((MobTickCacheHandsAccessor) state).velo$right(before);
			} else {
				((MobTickCacheHandsAccessor) state).velo$left(before);
			}
			return;
		}
		original.call(manager, into, stack, context, entity);
		kept.have |= bit;
		if (right) {
			kept.rightStack = stack;
			kept.rightModel = into;
		} else {
			kept.leftStack = stack;
			kept.leftModel = into;
		}
	}
}
//?} else if >=1.21.4 && <1.21.9 {
/*@Mixin(ArmedEntityRenderState.class)
public abstract class MobTickCacheHandsMixin {

	@WrapOperation(method = "updateRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/item/ItemModelManager;updateForLivingEntity(Lnet/minecraft/client/render/item/ItemRenderState;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ModelTransformationMode;ZLnet/minecraft/entity/LivingEntity;)V"))
	private static void velo$hand(net.minecraft.client.item.ItemModelManager manager, ItemRenderState into, net.minecraft.item.ItemStack stack,
			net.minecraft.item.ModelTransformationMode context, boolean leftHanded, net.minecraft.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		// players keep vanilla's path: their items are the ones looked at closely (and there are few of them)
		MobTickCache.Kept kept = entity instanceof net.minecraft.entity.player.PlayerEntity ? null : MobTickCache.of(entity);
		if (kept == null) {
			original.call(manager, into, stack, context, leftHanded, entity);
			return;
		}
		boolean right = into == state.rightHandItemState;
		int bit = right ? MobTickCache.Kept.RIGHT : MobTickCache.Kept.LEFT;
		if ((kept.have & bit) != 0 && (right ? kept.rightStack : kept.leftStack) == stack) {
			ItemRenderState before = (ItemRenderState) (right ? kept.rightModel : kept.leftModel);
			if (right) {
				((MobTickCacheHandsAccessor) state).velo$right(before);
			} else {
				((MobTickCacheHandsAccessor) state).velo$left(before);
			}
			return;
		}
		original.call(manager, into, stack, context, leftHanded, entity);
		kept.have |= bit;
		if (right) {
			kept.rightStack = stack;
			kept.rightModel = into;
		} else {
			kept.leftStack = stack;
			kept.leftModel = into;
		}
	}
}
*///?} else if >=26.1 {
/*@Mixin(ArmedEntityRenderState.class)
public abstract class MobTickCacheHandsMixin {

	@WrapOperation(method = "extractArmedEntityRenderState", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/LivingEntity;)V"))
	private static void velo$hand(net.minecraft.client.renderer.item.ItemModelResolver manager, ItemStackRenderState into, net.minecraft.world.item.ItemStack stack,
			net.minecraft.world.item.ItemDisplayContext context, net.minecraft.world.entity.LivingEntity entity, Operation<Void> original,
			@Local(argsOnly = true) ArmedEntityRenderState state) {
		// players keep vanilla's path: their items are the ones looked at closely (and there are few of them)
		MobTickCache.Kept kept = entity instanceof net.minecraft.world.entity.player.Player ? null : MobTickCache.of(entity);
		if (kept == null) {
			original.call(manager, into, stack, context, entity);
			return;
		}
		boolean right = into == state.rightHandItemState;
		int bit = right ? MobTickCache.Kept.RIGHT : MobTickCache.Kept.LEFT;
		if ((kept.have & bit) != 0 && (right ? kept.rightStack : kept.leftStack) == stack) {
			ItemStackRenderState before = (ItemStackRenderState) (right ? kept.rightModel : kept.leftModel);
			if (right) {
				((MobTickCacheHandsAccessor) state).velo$right(before);
			} else {
				((MobTickCacheHandsAccessor) state).velo$left(before);
			}
			return;
		}
		original.call(manager, into, stack, context, entity);
		kept.have |= bit;
		if (right) {
			kept.rightStack = stack;
			kept.rightModel = into;
		} else {
			kept.leftStack = stack;
			kept.leftModel = into;
		}
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class MobTickCacheHandsMixin {
	// no render states on 1.21.1
}
*///?}

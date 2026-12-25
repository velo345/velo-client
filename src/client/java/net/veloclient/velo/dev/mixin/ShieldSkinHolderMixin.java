package net.veloclient.velo.dev.mixin;

import net.veloclient.velo.dev.shields.ShieldCosmetics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Shield skins: remembers who holds an item while it is drawn in a hand (1.21.1) / while its model extracts its render
 * data (later versions) - the shield renderer itself only sees the item. Only hand-held items count, so the icon in
 * the inventory stays the vanilla shield.
 */
//? if <1.21.2 {
/*@Mixin(net.minecraft.client.render.item.ItemRenderer.class)
public abstract class ShieldSkinHolderMixin {

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/world/World;III)V", at = @At("HEAD"))
	private void velo$skinHolder(net.minecraft.entity.LivingEntity entity, net.minecraft.item.ItemStack stack,
			net.minecraft.client.render.model.json.ModelTransformationMode mode, boolean leftHanded, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumerProvider consumers, net.minecraft.world.World world, int light, int overlay, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = mode != null && mode.name().contains("PERSON") ? entity : null;
	}

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/world/World;III)V", at = @At("RETURN"))
	private void velo$skinHolderDone(net.minecraft.entity.LivingEntity entity, net.minecraft.item.ItemStack stack,
			net.minecraft.client.render.model.json.ModelTransformationMode mode, boolean leftHanded, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumerProvider consumers, net.minecraft.world.World world, int light, int overlay, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = null;
	}
}
*///?} else if <1.21.5 {
/*@Mixin(net.minecraft.client.render.item.model.SpecialItemModel.class)
public abstract class ShieldSkinHolderMixin {

	@Inject(method = "update", at = @At("HEAD"))
	private void velo$skinHolder(net.minecraft.client.render.item.ItemRenderState state, net.minecraft.item.ItemStack stack,
			net.minecraft.client.item.ItemModelManager resolver, net.minecraft.item.ModelTransformationMode mode,
			net.minecraft.client.world.ClientWorld world, net.minecraft.entity.LivingEntity entity, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = mode != null && mode.name().contains("PERSON") ? entity : null;
	}

	@Inject(method = "update", at = @At("RETURN"))
	private void velo$skinHolderDone(net.minecraft.client.render.item.ItemRenderState state, net.minecraft.item.ItemStack stack,
			net.minecraft.client.item.ItemModelManager resolver, net.minecraft.item.ModelTransformationMode mode,
			net.minecraft.client.world.ClientWorld world, net.minecraft.entity.LivingEntity entity, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = null;
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.item.model.SpecialItemModel.class)
public abstract class ShieldSkinHolderMixin {

	@Inject(method = "update", at = @At("HEAD"))
	private void velo$skinHolder(net.minecraft.client.render.item.ItemRenderState state, net.minecraft.item.ItemStack stack,
			net.minecraft.client.item.ItemModelManager resolver, net.minecraft.item.ItemDisplayContext context,
			net.minecraft.client.world.ClientWorld world, net.minecraft.util.HeldItemContext held, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = held != null && context != null && context.name().contains("PERSON") ? held.getEntity() : null;
	}

	@Inject(method = "update", at = @At("RETURN"))
	private void velo$skinHolderDone(net.minecraft.client.render.item.ItemRenderState state, net.minecraft.item.ItemStack stack,
			net.minecraft.client.item.ItemModelManager resolver, net.minecraft.item.ItemDisplayContext context,
			net.minecraft.client.world.ClientWorld world, net.minecraft.util.HeldItemContext held, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = null;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.item.SpecialModelWrapper.class)
public abstract class ShieldSkinHolderMixin {

	@Inject(method = "update", at = @At("HEAD"))
	private void velo$skinHolder(net.minecraft.client.renderer.item.ItemStackRenderState state, net.minecraft.world.item.ItemStack stack,
			net.minecraft.client.renderer.item.ItemModelResolver resolver, net.minecraft.world.item.ItemDisplayContext context,
			net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.world.entity.ItemOwner owner, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = owner != null && context != null && context.name().contains("PERSON") ? owner.asLivingEntity() : null;
	}

	@Inject(method = "update", at = @At("RETURN"))
	private void velo$skinHolderDone(net.minecraft.client.renderer.item.ItemStackRenderState state, net.minecraft.world.item.ItemStack stack,
			net.minecraft.client.renderer.item.ItemModelResolver resolver, net.minecraft.world.item.ItemDisplayContext context,
			net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.world.entity.ItemOwner owner, int seed, CallbackInfo ci) {
		ShieldCosmetics.holder = null;
	}
}
*///?}

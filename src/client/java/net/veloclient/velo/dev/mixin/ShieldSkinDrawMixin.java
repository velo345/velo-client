package net.veloclient.velo.dev.mixin;

import net.veloclient.velo.dev.shields.ShieldCosmetics;
import net.veloclient.velo.dev.shields.ShieldDraw;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if <1.21.2 {
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else {
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

/**
 * Shield skins: a plain shield (no banner on it) held by a player with a skin equipped is drawn as that skin. The
 * shield's render data carries the skin's handle (in the repair-cost component, which the shield renderer never
 * reads); drawing swaps the vanilla model for the skin with the same matrices. A shield with a banner stays vanilla,
 * and so does everything while the skin's art is still loading.
 */
//? if <1.21.2 {
/*@Mixin(net.minecraft.client.render.item.BuiltinModelItemRenderer.class)
public abstract class ShieldSkinDrawMixin {

	@Inject(method = "render(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;II)V", at = @At("HEAD"), cancellable = true)
	private void velo$skinDraw(net.minecraft.item.ItemStack stack, net.minecraft.client.render.model.json.ModelTransformationMode mode,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider consumers, int light, int overlay,
			CallbackInfo ci) {
		if (ShieldCosmetics.holder == null || !stack.isOf(net.minecraft.item.Items.SHIELD)
				|| stack.get(net.minecraft.component.DataComponentTypes.BASE_COLOR) != null) {
			return;
		}
		int handle = ShieldCosmetics.holderHandle();
		if (handle != 0 && ShieldDraw.draw(matrices, net.veloclient.velo.client.compat.OrderedRenderCommandQueue.of(consumers), light, overlay, handle, 0)) {
			ci.cancel();
		}
	}
}
*///?} else if <1.21.5 {
/*@Mixin(net.minecraft.client.render.item.model.special.ShieldModelRenderer.class)
public abstract class ShieldSkinDrawMixin {

	@Inject(method = "getData(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/component/ComponentMap;", at = @At("RETURN"), cancellable = true)
	private void velo$skinData(net.minecraft.item.ItemStack stack, CallbackInfoReturnable<net.minecraft.component.ComponentMap> cir) {
		int handle = ShieldCosmetics.holder == null || stack.get(net.minecraft.component.DataComponentTypes.BASE_COLOR) != null ? 0 : ShieldCosmetics.holderHandle();
		if (handle == 0) {
			return;
		}
		var builder = net.minecraft.component.ComponentMap.builder();
		if (cir.getReturnValue() != null) {
			builder.addAll(cir.getReturnValue());
		}
		builder.add(net.minecraft.component.DataComponentTypes.REPAIR_COST, ShieldCosmetics.HANDLE_MAGIC | handle);
		cir.setReturnValue(builder.build());
	}

	@WrapMethod(method = "render(Lnet/minecraft/component/ComponentMap;Lnet/minecraft/item/ModelTransformationMode;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IIZ)V")
	private void velo$skinDraw(net.minecraft.component.ComponentMap data, net.minecraft.item.ModelTransformationMode mode,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider consumers,
			int light, int overlay, boolean glint, Operation<Void> original) {
		int handle = data == null ? 0 : ShieldDraw.handleOf(data.get(net.minecraft.component.DataComponentTypes.REPAIR_COST));
		if (handle == 0 || !ShieldDraw.draw(matrices, net.veloclient.velo.client.compat.OrderedRenderCommandQueue.of(consumers), light, overlay, handle, 0)) {
			original.call(data, mode, matrices, consumers, light, overlay, glint);
		}
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.item.model.special.ShieldModelRenderer.class)
public abstract class ShieldSkinDrawMixin {

	@Inject(method = "getData(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/component/ComponentMap;", at = @At("RETURN"), cancellable = true)
	private void velo$skinData(net.minecraft.item.ItemStack stack, CallbackInfoReturnable<net.minecraft.component.ComponentMap> cir) {
		int handle = ShieldCosmetics.holder == null || stack.get(net.minecraft.component.DataComponentTypes.BASE_COLOR) != null ? 0 : ShieldCosmetics.holderHandle();
		if (handle == 0) {
			return;
		}
		var builder = net.minecraft.component.ComponentMap.builder();
		if (cir.getReturnValue() != null) {
			builder.addAll(cir.getReturnValue());
		}
		builder.add(net.minecraft.component.DataComponentTypes.REPAIR_COST, ShieldCosmetics.HANDLE_MAGIC | handle);
		cir.setReturnValue(builder.build());
	}

	@WrapMethod(method = "render(Lnet/minecraft/component/ComponentMap;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IIZI)V")
	private void velo$skinDraw(net.minecraft.component.ComponentMap data, net.minecraft.item.ItemDisplayContext context,
			net.minecraft.client.util.math.MatrixStack matrices, net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
			int light, int overlay, boolean glint, int outline, Operation<Void> original) {
		int handle = data == null ? 0 : ShieldDraw.handleOf(data.get(net.minecraft.component.DataComponentTypes.REPAIR_COST));
		// the Shield Indicator's tint travels as a dyed colour: it colours the skin like it colours the vanilla shield
		var dyed = handle == 0 ? null : data.get(net.minecraft.component.DataComponentTypes.DYED_COLOR);
		if (handle == 0 || !ShieldDraw.draw(matrices, queue, light, overlay, handle, dyed == null ? 0 : dyed.rgb() & 0xFFFFFF)) {
			original.call(data, context, matrices, queue, light, overlay, glint, outline);
		}
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.special.ShieldSpecialRenderer.class)
public abstract class ShieldSkinDrawMixin {

	@Inject(method = "extractArgument(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/core/component/DataComponentMap;", at = @At("RETURN"), cancellable = true)
	private void velo$skinData(net.minecraft.world.item.ItemStack stack, CallbackInfoReturnable<net.minecraft.core.component.DataComponentMap> cir) {
		int handle = ShieldCosmetics.holder == null || stack.get(net.minecraft.core.component.DataComponents.BASE_COLOR) != null ? 0 : ShieldCosmetics.holderHandle();
		if (handle == 0) {
			return;
		}
		var builder = net.minecraft.core.component.DataComponentMap.builder();
		if (cir.getReturnValue() != null) {
			builder.addAll(cir.getReturnValue());
		}
		builder.set(net.minecraft.core.component.DataComponents.REPAIR_COST, ShieldCosmetics.HANDLE_MAGIC | handle);
		cir.setReturnValue(builder.build());
	}

	@WrapMethod(method = "submit(Lnet/minecraft/core/component/DataComponentMap;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IIZI)V")
	private void velo$skinDraw(net.minecraft.core.component.DataComponentMap data, com.mojang.blaze3d.vertex.PoseStack pose,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline, Operation<Void> original) {
		int handle = data == null ? 0 : ShieldDraw.handleOf(data.get(net.minecraft.core.component.DataComponents.REPAIR_COST));
		// the Shield Indicator's tint travels as a dyed colour: it colours the skin like it colours the vanilla shield
		var dyed = handle == 0 ? null : data.get(net.minecraft.core.component.DataComponents.DYED_COLOR);
		if (handle == 0 || !ShieldDraw.draw(pose, collector, light, overlay, handle, dyed == null ? 0 : dyed.rgb() & 0xFFFFFF)) {
			original.call(data, pose, collector, light, overlay, foil, outline);
		}
	}
}
*///?}

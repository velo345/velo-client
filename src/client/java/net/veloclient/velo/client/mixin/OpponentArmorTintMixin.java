package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Opponent Armor's durability tint, inside the armor's own draw (no extra pass). "Solid Color": a damaged piece's armor
 * layer is drawn with vanilla's plain leather armor texture (swapped where its render type is made) in the durability
 * colour. "Blend With Armor": the colour is multiplied into the tint every armor, trim, glint and elytra layer is
 * submitted with.
 */
//? if <1.21.2 {
/*// 1.21.1: the armor layers' colour and texture arguments (trims and elytra keep their own look on 1.21.1).
@Mixin(net.minecraft.client.render.entity.feature.ArmorFeatureRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "renderArmor(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/entity/EquipmentSlot;ILnet/minecraft/client/render/entity/model/BipedEntityModel;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/feature/ArmorFeatureRenderer;renderArmorParts(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/client/render/entity/model/BipedEntityModel;ILnet/minecraft/util/Identifier;)V"),
			index = 4, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.entity.LivingEntity entity,
			@Local(argsOnly = true) net.minecraft.entity.EquipmentSlot slot) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.beginWearer(
				entity instanceof net.minecraft.entity.player.PlayerEntity ? entity.getId() : Integer.MIN_VALUE);
		try {
			return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tintOld(tint, entity.getEquippedStack(slot));
		} finally {
			net.veloclient.velo.client.modules.pvp.OpponentArmorModule.endWearer();
		}
	}

	@ModifyArg(method = "renderArmor(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/entity/EquipmentSlot;ILnet/minecraft/client/render/entity/model/BipedEntityModel;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/feature/ArmorFeatureRenderer;renderArmorParts(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/client/render/entity/model/BipedEntityModel;ILnet/minecraft/util/Identifier;)V"),
			index = 5, require = 0)
	private net.minecraft.util.Identifier velo$opponentArmorLayer(net.minecraft.util.Identifier layer, @Local(argsOnly = true) net.minecraft.entity.LivingEntity entity,
			@Local(argsOnly = true) net.minecraft.entity.EquipmentSlot slot) {
		net.veloclient.velo.client.modules.pvp.OpponentArmorModule.beginWearer(
				entity instanceof net.minecraft.entity.player.PlayerEntity ? entity.getId() : Integer.MIN_VALUE);
		try {
			String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayerOld(
					slot == net.minecraft.entity.EquipmentSlot.LEGS, entity.getEquippedStack(slot));
			return path == null ? layer : net.minecraft.util.Identifier.ofVanilla(path);
		} finally {
			net.veloclient.velo.client.modules.pvp.OpponentArmorModule.endWearer();
		}
	}
}
*///?} else if <1.21.5 {
/*// 1.21.4: the equipment renderer draws each armor layer itself (Model.render with the layer colour; trims keep theirs).
@Mixin(net.minecraft.client.render.entity.equipment.EquipmentRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/util/Identifier;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/Model;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"),
			index = 4, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tint(tint, stack);
	}

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/util/Identifier;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/RenderLayer;getArmorCutoutNoCull(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/render/RenderLayer;"),
			index = 0, require = 0)
	private net.minecraft.util.Identifier velo$opponentArmorLayer(net.minecraft.util.Identifier layer,
			@Local(argsOnly = true) net.minecraft.client.render.entity.equipment.EquipmentModel.LayerType type, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayer(type.name(), stack);
		return path == null ? layer : net.minecraft.util.Identifier.ofVanilla(path);
	}
}
*///?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.render.entity.equipment.EquipmentRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/command/RenderCommandQueue;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/RenderLayer;IIILnet/minecraft/client/texture/Sprite;ILnet/minecraft/client/render/command/ModelCommandRenderer$CrumblingOverlayCommand;)V"),
			index = 6, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tint(tint, stack);
	}

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/RenderLayer;getArmorCutoutNoCull(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/render/RenderLayer;"),
			index = 0, require = 0)
	private net.minecraft.util.Identifier velo$opponentArmorLayer(net.minecraft.util.Identifier layer,
			@Local(argsOnly = true) net.minecraft.client.render.entity.equipment.EquipmentModel.LayerType type, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayer(type.name(), stack);
		return path == null ? layer : net.minecraft.util.Identifier.ofVanilla(path);
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.entity.equipment.EquipmentRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/command/RenderCommandQueue;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/RenderLayer;IIILnet/minecraft/client/texture/Sprite;ILnet/minecraft/client/render/command/ModelCommandRenderer$CrumblingOverlayCommand;)V"),
			index = 6, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tint(tint, stack);
	}

	@ModifyArg(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/RenderLayers;armorCutoutNoCull(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/render/RenderLayer;"),
			index = 0, require = 0)
	private net.minecraft.util.Identifier velo$opponentArmorLayer(net.minecraft.util.Identifier layer,
			@Local(argsOnly = true) net.minecraft.client.render.entity.equipment.EquipmentModel.LayerType type, @Local(argsOnly = true) net.minecraft.item.ItemStack stack) {
		String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayer(type.name(), stack);
		return path == null ? layer : net.minecraft.util.Identifier.ofVanilla(path);
	}
}
//?} else if <26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"),
			index = 6, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.world.item.ItemStack stack) {
		return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tint(tint, stack);
	}

	@ModifyArg(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"),
			index = 0, require = 0)
	private net.minecraft.resources.Identifier velo$opponentArmorLayer(net.minecraft.resources.Identifier layer,
			@Local(argsOnly = true) net.minecraft.client.resources.model.EquipmentClientInfo.LayerType type, @Local(argsOnly = true) net.minecraft.world.item.ItemStack stack) {
		String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayer(type.name(), stack);
		return path == null ? layer : net.minecraft.resources.Identifier.withDefaultNamespace(path);
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer.class)
public abstract class OpponentArmorTintMixin {

	@ModifyArg(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"),
			index = 6, require = 0)
	private int velo$opponentArmorTint(int tint, @Local(argsOnly = true) net.minecraft.world.item.ItemStack stack) {
		return net.veloclient.velo.client.modules.pvp.OpponentArmorModule.tint(tint, stack);
	}

	@ModifyArg(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"),
			index = 0, require = 0)
	private net.minecraft.resources.Identifier velo$opponentArmorLayer(net.minecraft.resources.Identifier layer,
			@Local(argsOnly = true) net.minecraft.client.resources.model.EquipmentClientInfo.LayerType type, @Local(argsOnly = true) net.minecraft.world.item.ItemStack stack) {
		String path = net.veloclient.velo.client.modules.pvp.OpponentArmorModule.solidLayer(type.name(), stack);
		return path == null ? layer : net.minecraft.resources.Identifier.withDefaultNamespace(path);
	}
}
*///?}

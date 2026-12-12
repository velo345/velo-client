package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Velo Turbo (26.1+): the two name tag distance attributes are looked up in the entity's attribute map every frame
 * (a hash computeIfAbsent each); the attribute instance of an entity never changes, so it is kept on the entity.
 * Off with -Dvelo.nameMemo=false.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.LivingEntityRenderer.class)
public abstract class TurboLivingNameAttrMixin {

	@org.spongepowered.asm.mixin.Unique
	private static final boolean ON = !"false".equals(System.getProperty("velo.nameMemo"));

	@WrapOperation(method = "extractNameTags(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getAttribute(Lnet/minecraft/core/Holder;)Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;"),
			require = 0)
	private net.minecraft.world.entity.ai.attributes.AttributeInstance velo$attribute(net.minecraft.world.entity.LivingEntity entity,
			net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
			Operation<net.minecraft.world.entity.ai.attributes.AttributeInstance> original) {
		if (!ON || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				|| !(entity instanceof net.veloclient.velo.client.util.StableName memo)) {
			return original.call(entity, attribute);
		}
		int slot = attribute == net.minecraft.world.entity.ai.attributes.Attributes.NAME_TAG_DISTANCE ? 0 : 1;
		Object kept = memo.velo$attr(slot);
		if (kept instanceof net.minecraft.world.entity.ai.attributes.AttributeInstance instance) {
			return instance;
		}
		net.minecraft.world.entity.ai.attributes.AttributeInstance instance = original.call(entity, attribute);
		if (instance != null) {
			memo.velo$attr(slot, instance);
		}
		return instance;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboLivingNameAttrMixin {
	// 26.1+ only
}
//?}

package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.9 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.EntityDetailModule;
import org.spongepowered.asm.mixin.injection.At;
//?}

/**
 * Entity Detail Distance: players' name tags only up to the set distance (vanilla: 64 blocks). Past it the name is not
 * even built - no team decorations, no text layout, no submit. Other entities keep vanilla's reach: servers build
 * holograms from armor stand names. Asked before vanilla's own check, so sneaking players and
 * hidden names keep working as before.
 */
//? if >=1.21.9 && <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class EntityDetailNameTagMixin {

	@WrapOperation(method = "updateRenderState(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/entity/state/EntityRenderState;F)V",
			require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/EntityRenderer;hasLabel(Lnet/minecraft/entity/Entity;D)Z"))
	private boolean velo$nameTagDistance(net.minecraft.client.render.entity.EntityRenderer<?, ?> self, net.minecraft.entity.Entity entity,
			double distanceSq, Operation<Boolean> original) {
		return !(EntityDetailModule.hideNameTag(distanceSq) && entity instanceof net.minecraft.entity.player.PlayerEntity)
				&& original.call(self, entity, distanceSq);
	}
}
//?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class EntityDetailNameTagMixin {

	@WrapOperation(method = "extractNameTags(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;FDD)V",
			require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;shouldShowName(Lnet/minecraft/world/entity/Entity;D)Z"))
	private boolean velo$nameTagDistance(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> self, net.minecraft.world.entity.Entity entity,
			double distanceSq, Operation<Boolean> original) {
		return !(EntityDetailModule.hideNameTag(distanceSq) && entity instanceof net.minecraft.world.entity.player.Player)
				&& original.call(self, entity, distanceSq);
	}
}
*///?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class EntityDetailNameTagMixin {

	@WrapOperation(method = "extractRenderState(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;F)V",
			require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;shouldShowName(Lnet/minecraft/world/entity/Entity;D)Z"))
	private boolean velo$nameTagDistance(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> self, net.minecraft.world.entity.Entity entity,
			double distanceSq, Operation<Boolean> original) {
		return !(EntityDetailModule.hideNameTag(distanceSq) && entity instanceof net.minecraft.world.entity.player.Player)
				&& original.call(self, entity, distanceSq);
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class EntityDetailNameTagMixin {
	// 1.21.1: name tags are drawn straight from the entity - left out
}
*///?}

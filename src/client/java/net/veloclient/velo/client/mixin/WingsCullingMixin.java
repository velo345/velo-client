package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.veloclient.velo.client.cosmetics.wings.WingsReach;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Someone's wings reach further than their hitbox: without this they vanished at the screen edge while still in view. */
//? if <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class WingsCullingMixin {

	@ModifyExpressionValue(method = "shouldRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/Box;expand(D)Lnet/minecraft/util/math/Box;", ordinal = 0), require = 0)
	private net.minecraft.util.math.Box velo$fitWings(net.minecraft.util.math.Box box, net.minecraft.entity.Entity entity) {
		double reach = WingsReach.of(entity);
		return reach == 0 ? box : box.expand(reach);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class WingsCullingMixin {

	@ModifyExpressionValue(method = "shouldRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(D)Lnet/minecraft/world/phys/AABB;", ordinal = 0), require = 0)
	private net.minecraft.world.phys.AABB velo$fitWings(net.minecraft.world.phys.AABB box, net.minecraft.world.entity.Entity entity) {
		double reach = WingsReach.of(entity);
		return reach == 0 ? box : box.inflate(reach);
	}
}
*///?}

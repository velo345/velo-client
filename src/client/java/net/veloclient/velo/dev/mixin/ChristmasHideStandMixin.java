package net.veloclient.velo.dev.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.dev.christmas.ChristmasModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Christmas Mode: an armor stand that is drawn as a tree or snowman isn't drawn itself (same gate Distant Detail uses). */
//? if <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class ChristmasHideStandMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$christmas(boolean visible, net.minecraft.entity.Entity entity, net.minecraft.client.render.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		return visible && !ChristmasModule.replaces(entity);
	}
}
//?} else if <26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class ChristmasHideStandMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$christmas(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		return visible && !ChristmasModule.replaces(entity);
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class ChristmasHideStandMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$christmas(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ, float partialTick) {
		return visible && !ChristmasModule.replaces(entity);
	}
}
*///?}

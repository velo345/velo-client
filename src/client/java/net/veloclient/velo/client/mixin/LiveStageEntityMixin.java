package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.gui.window.LiveStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** While {@link LiveStage} looks at you, entities between the camera and you are not drawn. Rendering only. */
//? if <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class LiveStageEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$clearTheView(boolean visible, net.minecraft.entity.Entity entity, net.minecraft.client.render.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		if (!visible || !LiveStage.active()) {
			return visible;
		}
		net.minecraft.util.math.Box box = entity.getBoundingBox();
		return !LiveStage.hides(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, cameraX, cameraY, cameraZ);
	}
}
//?} else if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class LiveStageEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$clearTheView(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ, float partialTick) {
		if (!visible || !LiveStage.active()) {
			return visible;
		}
		net.minecraft.world.phys.AABB box = entity.getBoundingBox();
		return !LiveStage.hides(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, cameraX, cameraY, cameraZ);
	}
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class LiveStageEntityMixin {

	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"), require = 0)
	private boolean velo$clearTheView(boolean visible, net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
			double cameraX, double cameraY, double cameraZ) {
		if (!visible || !LiveStage.active()) {
			return visible;
		}
		net.minecraft.world.phys.AABB box = entity.getBoundingBox();
		return !LiveStage.hides(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, cameraX, cameraY, cameraZ);
	}
}
*///?}

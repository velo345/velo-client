package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Distant Detail, fast clouds: while the module is on, "Fancy" (3D) clouds are drawn as "Fast" (flat) ones - one layer
 * of quads instead of boxes with sides. The saved video setting is not changed.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.option.GameOptions.class)
public abstract class DistantDetailCloudsMixin {

	@ModifyReturnValue(method = "getCloudRenderModeValue", at = @At("RETURN"), require = 0)
	private net.minecraft.client.option.CloudRenderMode velo$fastClouds(net.minecraft.client.option.CloudRenderMode mode) {
		return mode == net.minecraft.client.option.CloudRenderMode.FANCY && DistantDetailModule.simpleClouds()
				? net.minecraft.client.option.CloudRenderMode.FAST : mode;
	}
}
//?} else {
/*@Mixin(net.minecraft.client.Options.class)
public abstract class DistantDetailCloudsMixin {

	@ModifyReturnValue(method = "getCloudStatus", at = @At("RETURN"), require = 0)
	private net.minecraft.client.CloudStatus velo$fastClouds(net.minecraft.client.CloudStatus mode) {
		return mode == net.minecraft.client.CloudStatus.FANCY && DistantDetailModule.simpleClouds()
				? net.minecraft.client.CloudStatus.FAST : mode;
	}
}
*///?}

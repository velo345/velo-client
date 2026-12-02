package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import net.veloclient.velo.client.modules.performance.GpuHeldMeshes;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?} else if >=26.3 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo GPU item meshes, the drawing side: right after vanilla drew an item group (same phase, same targets), and
 * at the end of the feature pass for anything a group didn't draw. 26.2; 26.3 draws GPU entities only (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer.class)
public abstract class TurboEntityHeldDrawMixin {

	@Inject(method = "executeGroup", at = @At("TAIL"), require = 0)
	private void velo$drawHeldMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, int index, java.util.List<?> submits,
			boolean translucent, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			GpuHeldMeshes.flush(translucent);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.flush(translucent);
		}
	}

	@Inject(method = "finishExecute", at = @At("TAIL"), require = 0)
	private void velo$drawLeftoverHeldMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			GpuHeldMeshes.flushAll();
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.flushAll();
		}
	}
}
*///?} else if >=26.3 {
/*// 26.3: vanilla hands each group the open pass (and the OIT stage); GPU entities draw into it. Held meshes stay CPU there.
@Mixin(net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer.class)
public abstract class TurboEntityHeldDrawMixin {

	@Inject(method = "executeGroup", at = @At("TAIL"), require = 0)
	private void velo$drawModelMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, net.minecraft.client.renderer.oit.OitStage stage,
			com.mojang.renderpearl.api.commands.RenderPass pass, int index, java.util.List<?> submits, boolean translucent, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.draw(context, stage, pass, submits, translucent);
		}
	}

	@Inject(method = "finishExecute", at = @At("TAIL"), require = 0)
	private void velo$endModelMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.finish(context);
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboEntityHeldDrawMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}

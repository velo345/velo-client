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
 * at the end of the feature pass for anything a group didn't draw.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer.class)
public abstract class TurboEntityHeldDrawMixin {

	@Inject(method = "executeGroup", at = @At("TAIL"), require = 0)
	private void velo$drawHeldMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, int index, java.util.List<?> submits,
			boolean translucent, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			if (!submits.isEmpty() && submits.get(0) instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit first
					&& first.outlineColor() != 0) {
				GpuHeldMeshes.flushOutline(); // the outline phase's item group
			} else {
				GpuHeldMeshes.flush(translucent);
			}
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.flush(translucent);		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.flush(index);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.NameTagFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.flushNameTags(index);
		}
	}

	@Inject(method = "finishExecute", at = @At("TAIL"), require = 0)
	private void velo$drawLeftoverHeldMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			GpuHeldMeshes.flushAll();
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.flushAll();
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.flushAll();
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.NameTagFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.flushAllNameTags();
		}
	}
}
*///?} else if >=26.3 {
/*// 26.3: vanilla hands each group the open pass (and the OIT stage); GPU entities and held item meshes draw into it.
@Mixin(net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer.class)
public abstract class TurboEntityHeldDrawMixin {

	@Inject(method = "executeGroup", at = @At("TAIL"), require = 0)
	private void velo$drawModelMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, net.minecraft.client.renderer.oit.OitStage stage,
			com.mojang.renderpearl.api.commands.RenderPass pass, int index, java.util.List<?> submits, boolean translucent, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.draw(context, stage, pass, submits, translucent);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuHeldMeshes.draw(context, stage, pass, submits);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.draw(context, stage, pass, index);
		}
	}

	@Inject(method = "finishExecute", at = @At("TAIL"), require = 0)
	private void velo$endModelMeshes(net.minecraft.client.renderer.feature.FeatureFrameContext context, CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuModelMeshes.finish(context);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.ItemFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuHeldMeshes.finish(context);
		} else if ((Object) this instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer) {
			net.veloclient.velo.client.modules.performance.GpuTextMeshes.finish(context);
		}
	}
}
*///?} else if >=1.21.9 && <26.1 {
// 1.21.11: the dispatcher is done writing this run's models - draw the GPU entities before vanilla draws its buffered layers
@Mixin(net.minecraft.client.render.command.RenderDispatcher.class)
public abstract class TurboEntityHeldDrawMixin {

	//? if >=1.21.11 {
	// GPU text draws after the layer vanilla still has pending (text displays' backgrounds)
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.render.VertexConsumerProvider.Immediate vertexConsumers;
	//?}

	@org.spongepowered.asm.mixin.injection.Inject(method = "render()V", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$drawModelMeshes(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuModelMeshes.flushAll();
		//? if >=1.21.11 {
		net.veloclient.velo.client.modules.performance.StaticDisplays.flushBlocks(this);
		//?}
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.flush();
		net.veloclient.velo.client.modules.performance.GpuHeldMeshes.flushAll();
		//? if >=1.21.11 {
		net.veloclient.velo.client.modules.performance.GpuTextMeshes.flush(vertexConsumers, this);
		//?}
	}
}
//?} else if >=26.1 && <26.2 {
/*// 26.1: a feature phase (solid, translucent) is done writing its models - draw its GPU entities before vanilla draws the
// phase's buffers
@Mixin(net.minecraft.client.renderer.feature.FeatureRenderDispatcher.class)
public abstract class TurboEntityHeldDrawMixin {

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.renderer.SubmitNodeStorage submitNodeStorage;

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderSolidFeatures", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$drawSolidModelMeshes(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuModelMeshes.flushAll();
		net.veloclient.velo.client.modules.performance.GpuBlockDisplays.flush(submitNodeStorage);
		net.veloclient.velo.client.modules.performance.GpuHeldMeshes.flushAll();
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderTranslucentFeatures", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$drawTranslucentModelMeshes(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.GpuModelMeshes.flushAll();
		net.veloclient.velo.client.modules.performance.GpuHeldMeshes.flushAll();
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboEntityHeldDrawMixin {
	// 1.21.11, 26.1 and 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}

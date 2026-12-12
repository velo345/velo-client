package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo static displays, text displays: the record of the entity rides on its render state, and one vanilla frame of a
 * display about to freeze is recorded (lines, background quad, pose) - see
 * {@link net.veloclient.velo.client.modules.performance.StaticDisplays}. 26.2 and 26.3.
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.DisplayRenderer.TextDisplayRenderer.class)
public abstract class TurboStaticLabelMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V",
			at = @At("TAIL"), require = 0)
	private void velo$keepRecord(net.minecraft.world.entity.Display.TextDisplay entity,
			net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, float partialTicks, CallbackInfo ci) {
		((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$setFrozen(
				entity instanceof net.veloclient.velo.client.modules.performance.StaticDisplays.Holder holder ? holder.velo$frozen() : null);
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("HEAD"), require = 0)
	private void velo$recordBegin(net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int lightCoords, float progress, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBegin(
				((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$frozen(), poseStack.last().pose());
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("TAIL"), require = 0)
	private void velo$recordEnd(net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int lightCoords, float progress, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelEnd();
	}

	@WrapOperation(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitCustomGeometry(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;)V"))
	private void velo$recordBackground(net.minecraft.client.renderer.SubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.rendertype.RenderType type, net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer renderer,
			Operation<Void> original) {
		original.call(collector, poseStack, type, renderer);
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBackground(poseStack.last().pose(), type, renderer);
	}

	@WrapOperation(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
	private void velo$recordLine(net.minecraft.client.renderer.OrderedSubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow, net.minecraft.client.gui.Font.DisplayMode mode,
			int light, int color, int background, int outline, Operation<Void> original) {
		original.call(collector, poseStack, x, y, string, shadow, mode, light, color, background, outline);
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelLine(poseStack.last().pose(), x, y, string, shadow, mode, light, color,
				background, outline);
	}
}
*///?} else if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.entity.DisplayRenderer.TextDisplayRenderer.class)
public abstract class TurboStaticLabelMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V",
			at = @At("TAIL"), require = 0)
	private void velo$keepRecord(net.minecraft.world.entity.Display.TextDisplay entity,
			net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, float partialTicks, CallbackInfo ci) {
		((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$setFrozen(
				entity instanceof net.veloclient.velo.client.modules.performance.StaticDisplays.Holder holder ? holder.velo$frozen() : null);
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("HEAD"), require = 0)
	private void velo$recordBegin(net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int lightCoords, float progress, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBegin(
				((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$frozen(), poseStack.last().pose());
	}

	@Inject(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			at = @At("TAIL"), require = 0)
	private void velo$recordEnd(net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack,
			net.minecraft.client.renderer.SubmitNodeCollector collector, int lightCoords, float progress, CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelEnd();
	}

	@WrapOperation(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitTextBackground(Lcom/mojang/blaze3d/vertex/PoseStack;FFFFILnet/minecraft/client/gui/Font$DisplayMode;I)V"))
	private void velo$recordBackground(net.minecraft.client.renderer.SubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			float x0, float y0, float x1, float y1, int color, net.minecraft.client.gui.Font.DisplayMode mode, int light, Operation<Void> original) {
		original.call(collector, poseStack, x0, y0, x1, y1, color, mode, light);
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBackground(poseStack.last().pose(), x0, y0, x1, y1, color, mode, light);
	}

	@WrapOperation(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
	private void velo$recordLine(net.minecraft.client.renderer.SubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow, net.minecraft.client.gui.Font.DisplayMode mode,
			int light, int color, int background, int outline, Operation<Void> original) {
		original.call(collector, poseStack, x, y, string, shadow, mode, light, color, background, outline);
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelLine(poseStack.last().pose(), x, y, string, shadow, mode, light, color,
				background, outline);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticLabelMixin {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}

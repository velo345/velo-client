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
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			original.call(collector, poseStack, type, renderer);
		}
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBackground(poseStack.last().pose(), type, renderer);
	}

	@org.spongepowered.asm.mixin.injection.Redirect(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
	private void velo$recordLine(net.minecraft.client.renderer.OrderedSubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow, net.minecraft.client.gui.Font.DisplayMode mode,
			int light, int color, int background, int outline) {
		// Redirect, not WrapOperation: no boxing / Object[] per text line
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			collector.submitText(poseStack, x, y, string, shadow, mode, light, color, background, outline);
		}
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
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			original.call(collector, poseStack, x0, y0, x1, y1, color, mode, light);
		}
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBackground(poseStack.last().pose(), x0, y0, x1, y1, color, mode, light);
	}

	@org.spongepowered.asm.mixin.injection.Redirect(method = "submitInner(Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IF)V",
			require = 0, at = @At(value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
	private void velo$recordLine(net.minecraft.client.renderer.SubmitNodeCollector collector, com.mojang.blaze3d.vertex.PoseStack poseStack,
			float x, float y, net.minecraft.util.FormattedCharSequence string, boolean shadow, net.minecraft.client.gui.Font.DisplayMode mode,
			int light, int color, int background, int outline) {
		// Redirect, not WrapOperation: no boxing / Object[] per text line
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			collector.submitText(poseStack, x, y, string, shadow, mode, light, color, background, outline);
		}
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelLine(poseStack.last().pose(), x, y, string, shadow, mode, light, color,
				background, outline);
	}
}
*///?} else if >=1.21.11 && <26.1 {
// 1.21.11 (Yarn): TextDisplayEntityRenderer.render - the background is a custom command, the lines text commands;
// BlockDisplayEntityRenderer.render - one block command with the display's pose
@Mixin({net.minecraft.client.render.entity.DisplayEntityRenderer.TextDisplayEntityRenderer.class,
		net.minecraft.client.render.entity.DisplayEntityRenderer.BlockDisplayEntityRenderer.class})
public abstract class TurboStaticLabelMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "updateRenderState(Lnet/minecraft/entity/decoration/DisplayEntity$BlockDisplayEntity;Lnet/minecraft/client/render/entity/state/BlockDisplayEntityRenderState;F)V",
			at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$keepBlockRecord(net.minecraft.entity.decoration.DisplayEntity.BlockDisplayEntity entity,
			net.minecraft.client.render.entity.state.BlockDisplayEntityRenderState state, float tickProgress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$setFrozen(
				entity instanceof net.veloclient.velo.client.modules.performance.StaticDisplays.Holder holder ? holder.velo$frozen() : null);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(
			method = "render(Lnet/minecraft/client/render/entity/state/BlockDisplayEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IF)V",
			require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;submitBlock(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/block/BlockState;III)V"))
	private void velo$recordBlock(net.minecraft.client.render.command.OrderedRenderCommandQueue queue, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.block.BlockState block, int light, int overlay, int outline, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
			net.minecraft.client.render.entity.state.BlockDisplayEntityRenderState state) {
		original.call(queue, matrices, block, light, overlay, outline);
		net.veloclient.velo.client.modules.performance.StaticDisplays.blockRecorded(
				((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$frozen(), block, light, outline);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "updateRenderState(Lnet/minecraft/entity/decoration/DisplayEntity$TextDisplayEntity;Lnet/minecraft/client/render/entity/state/TextDisplayEntityRenderState;F)V",
			at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$keepRecord(net.minecraft.entity.decoration.DisplayEntity.TextDisplayEntity entity,
			net.minecraft.client.render.entity.state.TextDisplayEntityRenderState state, float tickProgress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$setFrozen(
				entity instanceof net.veloclient.velo.client.modules.performance.StaticDisplays.Holder holder ? holder.velo$frozen() : null);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/render/entity/state/TextDisplayEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IF)V", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$recordBegin(net.minecraft.client.render.entity.state.TextDisplayEntityRenderState state, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light, float progress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBegin(
				((net.veloclient.velo.client.modules.performance.StaticDisplays.Slot) state).velo$frozen(), matrices.peek().getPositionMatrix(), state.textLines);
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/client/render/entity/state/TextDisplayEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IF)V", at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
	private void velo$recordEnd(net.minecraft.client.render.entity.state.TextDisplayEntityRenderState state, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.command.OrderedRenderCommandQueue queue, int light, float progress, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelEnd();
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/minecraft/client/render/entity/state/TextDisplayEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IF)V", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;submitCustom(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/RenderLayer;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue$Custom;)V"))
	private void velo$recordBackground(net.minecraft.client.render.command.OrderedRenderCommandQueue queue, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.RenderLayer layer, net.minecraft.client.render.command.OrderedRenderCommandQueue.Custom renderer,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			original.call(queue, matrices, layer, renderer);
		}
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelBackground(matrices.peek().getPositionMatrix(), layer, renderer);
	}

	@org.spongepowered.asm.mixin.injection.Redirect(method = "render(Lnet/minecraft/client/render/entity/state/TextDisplayEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;IF)V", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/command/RenderCommandQueue;submitText(Lnet/minecraft/client/util/math/MatrixStack;FFLnet/minecraft/text/OrderedText;ZLnet/minecraft/client/font/TextRenderer$TextLayerType;IIII)V"))
	private void velo$recordLine(net.minecraft.client.render.command.RenderCommandQueue queue, net.minecraft.client.util.math.MatrixStack matrices,
			float x, float y, net.minecraft.text.OrderedText string, boolean shadow, net.minecraft.client.font.TextRenderer.TextLayerType mode,
			int light, int color, int background, int outline) {
		// Redirect, not WrapOperation: no boxing / Object[] per text line
		if (!net.veloclient.velo.client.modules.performance.StaticDisplays.suppressed()) {
			queue.submitText(matrices, x, y, string, shadow, mode, light, color, background, outline);
		}
		net.veloclient.velo.client.modules.performance.StaticDisplays.labelLine(matrices.peek().getPositionMatrix(), x, y, string, shadow, mode, light, color,
				background, outline);
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStaticLabelMixin {
	// 1.21.11, 26.2 and 26.3 only.
}
*///?}

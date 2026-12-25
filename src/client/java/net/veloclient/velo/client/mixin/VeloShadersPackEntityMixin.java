package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Experimental shader packs (dev builds, 26.2/26.3): every world draw of a render type - mobs, players, items, armor, block
 * entities - goes through PreparedRenderType.drawFromBuffer. While a pack's entity programs run, the draws it knows
 * are drawn with the pack's pipeline into its G-buffer instead ({@code ShaderPackTerrain.entities}); everything else
 * stays the game's own draw.
 */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.rendertype.PreparedRenderType.class)
public abstract class VeloShadersPackEntityMixin {

	// 26.3: the draw goes into the pass the game opened; a claimed draw is held back and drawn into the pack's targets
	// once that pass is closed (PackEntities.flushDeferred). The OIT draws (drawFromBufferOit) stay the game's.
	@org.spongepowered.asm.mixin.injection.Inject(method = "drawFromBuffer(Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$packEntityDraw(net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo info, com.mojang.renderpearl.api.commands.RenderPass pass,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook != null && hook.draw(this, info.vertexBuffer(), info.indexBuffer(), info.indexType(), info.baseVertex(), info.firstIndex(),
				info.indexCount())) {
			ci.cancel();
		}
	}
}
*///?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.rendertype.PreparedRenderType.class)
public abstract class VeloShadersPackEntityMixin {

	@org.spongepowered.asm.mixin.injection.Inject(method = "drawFromBuffer(Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/IndexType;III)V",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
	private void velo$packEntityDraw(com.mojang.blaze3d.buffers.GpuBuffer vertexBuffer, com.mojang.blaze3d.buffers.GpuBuffer indexBuffer,
			com.mojang.blaze3d.IndexType indexType, int baseVertex, int firstIndex, int indexCount,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		var hook = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities;
		if (hook != null && hook.draw(this, vertexBuffer, indexBuffer, indexType, baseVertex, firstIndex, indexCount)) {
			ci.cancel();
		}
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloShadersPackEntityMixin {
	// Shader pack entity programs: 26.2 only.
}
//?}

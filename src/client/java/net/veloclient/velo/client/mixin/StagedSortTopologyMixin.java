package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

// 26.2+: a render type that sorts on upload but draws LINES (made by another mod - vanilla has none) crashed every
// frame with "Cannot sort draw with LINES" (BUG-221). Only quads can be sorted; any other topology now just isn't
// sorted, the same as an unsorted render type.
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.StagedVertexBuffer.class)
public abstract class StagedSortTopologyMixin {

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "appendDraw(Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;Lcom/mojang/blaze3d/vertex/VertexSorting;)Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true, require = 0)
	private com.mojang.blaze3d.vertex.VertexSorting velo$sortQuadsOnly(com.mojang.blaze3d.vertex.VertexSorting sorting,
			com.mojang.renderpearl.api.vertex.VertexFormat format, com.mojang.renderpearl.api.pipeline.PrimitiveTopology topology) {
		return topology == com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS ? sorting : null;
	}
}
*///?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.StagedVertexBuffer.class)
public abstract class StagedSortTopologyMixin {

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "appendDraw(Lcom/mojang/blaze3d/vertex/VertexFormat;Lcom/mojang/blaze3d/PrimitiveTopology;Lcom/mojang/blaze3d/vertex/VertexSorting;)Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;",
			at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true, require = 0)
	private com.mojang.blaze3d.vertex.VertexSorting velo$sortQuadsOnly(com.mojang.blaze3d.vertex.VertexSorting sorting,
			com.mojang.blaze3d.vertex.VertexFormat format, com.mojang.blaze3d.PrimitiveTopology topology) {
		return topology == com.mojang.blaze3d.PrimitiveTopology.QUADS ? sorting : null;
	}
}
*///?} else {
@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StagedSortTopologyMixin {
	// 26.2+ only (StagedVertexBuffer).
}
//?}

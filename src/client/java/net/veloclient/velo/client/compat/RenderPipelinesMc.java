package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*/^* 26.4: GUI pipelines are GuiPipeline constants now (RenderPipelines only builds world pipelines from parameters). ^/
public final class RenderPipelinesMc {
	public static final net.minecraft.client.gui.GuiPipeline GUI = net.minecraft.client.gui.GuiPipeline.DEFAULT;
	public static final net.minecraft.client.gui.GuiPipeline GUI_TEXTURED = net.minecraft.client.gui.GuiPipeline.TEXTURED;
	public static final net.minecraft.client.gui.GuiPipeline GUI_TEXTURED_PREMULTIPLIED_ALPHA = net.minecraft.client.gui.GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA;
	public static final net.minecraft.client.gui.GuiPipeline GUI_OPAQUE_TEXTURED_BACKGROUND = net.minecraft.client.gui.GuiPipeline.OPAQUE_TEXTURED_BACKGROUND;
	public static final net.minecraft.client.gui.GuiPipeline GUI_TEXT = net.minecraft.client.gui.GuiPipeline.TEXT;
	public static final net.minecraft.client.gui.GuiPipeline GUI_TEXT_GRAYSCALE = net.minecraft.client.gui.GuiPipeline.TEXT_GRAYSCALE;
	public static final net.minecraft.client.gui.GuiPipeline CROSSHAIR = net.minecraft.client.gui.GuiPipeline.CROSSHAIR;
	public static final net.minecraft.client.gui.GuiPipeline VIGNETTE = net.minecraft.client.gui.GuiPipeline.VIGNETTE;
	public static final com.mojang.blaze3d.pipeline.RenderPipeline TRACY_BLIT = net.minecraft.client.renderer.pipeline.RenderPipelines.TRACY_BLIT;
	public static final com.mojang.blaze3d.pipeline.RenderPipeline GLINT = net.minecraft.client.renderer.pipeline.RenderPipelines.GLINT;

	// the GPU optimizations' vanilla pipelines (the non-OIT ones, which is what the solid passes draw with)
	private static com.mojang.blaze3d.pipeline.RenderPipeline entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant variant) {
		return net.minecraft.client.renderer.pipeline.RenderPipelines.entity(new net.minecraft.client.renderer.pipeline.RenderPipelines.EntityParameters(variant, null));
	}

	public static final com.mojang.blaze3d.pipeline.RenderPipeline ENTITY_SOLID = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.SOLID);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ENTITY_SOLID_GLINT = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.SOLID_GLINT);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ENTITY_CUTOUT = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.CUTOUT);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ENTITY_CUTOUT_CULL = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.CUTOUT_CULL);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ENTITY_TRANSLUCENT = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.TRANSLUCENT);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ARMOR_CUTOUT_NO_CULL = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.ARMOR_CUTOUT_NO_CULL);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ARMOR_CUTOUT_NO_CULL_GLINT = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.ARMOR_CUTOUT_NO_CULL_GLINT);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ARMOR_DECAL_CUTOUT_NO_CULL = entity(net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant.ARMOR_DECAL_CUTOUT_NO_CULL);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline ITEM_CUTOUT = net.minecraft.client.renderer.pipeline.RenderPipelines.item(
			new net.minecraft.client.renderer.pipeline.RenderPipelines.ItemParameters(net.minecraft.client.renderer.pipeline.variant.ItemRenderPipelineVariant.CUTOUT, null));
	public static final com.mojang.blaze3d.pipeline.RenderPipeline OPAQUE_PARTICLE = net.minecraft.client.particle.SingleQuadParticle.Layer.OPAQUE.pipelineProvider().apply(null);
	public static final com.mojang.blaze3d.pipeline.RenderPipeline TRANSLUCENT_PARTICLE = net.minecraft.client.particle.SingleQuadParticle.Layer.TRANSLUCENT.pipelineProvider().apply(null);

	private RenderPipelinesMc() {
	}
}
*///?}

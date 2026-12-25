package net.veloclient.velo.client.compat;

//? if <1.21.5 {
/*/^* 1.21.1 has no render pipelines: the names the GUI code passes, only telling {@link GuiCompat} how to blend. ^/
public final class RenderPipelines {
	public static final Object GUI_TEXTURED = "gui_textured";
	public static final Object GUI_TEXTURED_PREMULTIPLIED_ALPHA = "gui_textured_premultiplied";
	public static final Object GUI = "gui";
	public static final Object CROSSHAIR = "crosshair";
	public static final Object TRACY_BLIT = "tracy_blit";

	private RenderPipelines() {
	}
}
*///?}

//? if >=26.4 {
/*/^* 26.4: GUI pipelines are GuiPipeline constants now (RenderPipelines only builds world pipelines from parameters). ^/
public final class RenderPipelines {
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

	private RenderPipelines() {
	}
}
*///?}

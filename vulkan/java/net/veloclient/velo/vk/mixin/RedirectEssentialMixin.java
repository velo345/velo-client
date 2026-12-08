package net.veloclient.velo.vk.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Marks the classes of Essential 1.5.1 and its libraries that talk to OpenGL, for
 * {@link net.veloclient.velo.vk.boot.EssentialPatch}. Applied only when that exact build is installed.
 */
@Pseudo
@Mixin(priority = 3000, remap = false, targets = {
		"gg.essential.elementa.components.SVGComponent",
		"gg.essential.elementa.components.SVGComponent$drawImage$1",
		"gg.essential.elementa.components.SVGComponent$finalize$1",
		"gg.essential.elementa.components.image.MSDFComponent",
		"gg.essential.elementa.components.plot.LineType",
		"gg.essential.elementa.components.plot.LineType$1",
		"gg.essential.elementa.effects.StencilEffect",
		"gg.essential.elementa.font.FontRenderer",
		"gg.essential.elementa.shaders.FloatUniform",
		"gg.essential.elementa.shaders.IntUniform",
		"gg.essential.elementa.shaders.Shader",
		"gg.essential.elementa.shaders.Vec2Uniform",
		"gg.essential.elementa.shaders.Vec4Uniform",
		"gg.essential.elementa.utils.ImageKt",
		"gg.essential.gui.emotes.EssentialShape",
		"gg.essential.gui.screenshot.image.PixelBufferTexture",
		"gg.essential.gui.screenshot.image.PixelBufferTextureKt",
		"gg.essential.gui.screenshot.providers.AsyncTextureManager",
		"gg.essential.gui.screenshot.providers.AsyncUploadBackendImpl",
		"gg.essential.universal.UGraphics",
		"gg.essential.universal.render.FboCacheFix",
		"gg.essential.universal.render.FboCacheFix$FboCacheHook",
		"gg.essential.universal.render.FboCacheFix$deleteFbo$1",
		"gg.essential.universal.render.ScissorState",
		"gg.essential.universal.render.ScissorState$Companion",
		"gg.essential.universal.render.UGpuDeviceImpl",
		"gg.essential.universal.render.UGpuDeviceImpl$ARB_map_buffer_range$2",
		"gg.essential.universal.render.UGpuDeviceImpl$OpenGL30$2",
		"gg.essential.universal.render.UGpuDeviceImpl$OpenGL31$2",
		"gg.essential.universal.render.UGpuDeviceImpl$colorReadFrameBuffer$2",
		"gg.essential.universal.render.UGpuDeviceImpl$colorWriteFrameBuffer$2",
		"gg.essential.universal.render.UGpuDeviceImpl$info$1$limits$1",
		"gg.essential.universal.render.UGpuDeviceImpl$tmpVao$2",
		"gg.essential.universal.render.UGpuFenceImpl",
		"gg.essential.universal.render.UGpuFenceImplKt",
		"gg.essential.universal.render.UGpuTextureImpl",
		"gg.essential.universal.render.URenderPassImpl$Companion$framebuffer$2",
		"gg.essential.universal.render.URenderPassImpl$Companion$vao$2",
		"gg.essential.universal.render.URenderPassLegacyImpl$DrawCallBuilderImpl",
		"gg.essential.universal.render.URenderPipeline$BuilderImpl$build$1",
		"gg.essential.universal.render.ViewportState",
		"gg.essential.universal.render.ViewportState$Companion",
		"gg.essential.universal.shader.BlendState$Companion",
		"gg.essential.universal.utils.ReleasedDynamicTexture",
		"gg.essential.util.GlDebug",
		"gg.essential.util.GlViewportState",
		"gg.essential.util.GlViewportState$Companion",
		"gg.essential.util.GpuTextureImpl",
		"gg.essential.util.GpuTextureImpl$Companion"})
public class RedirectEssentialMixin {
}

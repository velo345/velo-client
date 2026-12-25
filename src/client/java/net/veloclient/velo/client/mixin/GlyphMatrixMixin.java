package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Velo Turbo - no matrix object per GUI glyph per frame. Every letter on screen (HUD, chat, menus) builds its vertices
 * with {@code new Matrix4f().mul(pose)} - a 64-byte object per glyph per frame that is only read while the four corners
 * are written. The render thread reuses one matrix instead (set to identity first, exactly what the constructor gives);
 * any other thread keeps vanilla's fresh one. Off with {@code -Dvelo.noGlyphMatrixReuse=true}. 1.21.10+.
 */
//? if >=1.21.10 && <26.1 {
@Mixin(net.minecraft.client.gui.render.state.GlyphGuiElementRenderState.class)
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.state.gui.GlyphRenderState.class)
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
*///?}
public abstract class GlyphMatrixMixin {
	//? if >=1.21.10 {
	@org.spongepowered.asm.mixin.Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noGlyphMatrixReuse");
	@org.spongepowered.asm.mixin.Unique
	private static final org.joml.Matrix4f VELO$MATRIX = new org.joml.Matrix4f();
	@org.spongepowered.asm.mixin.Unique
	private static volatile Thread velo$owner;

	//? if <26.1 {
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "setupVertices", require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "NEW", target = "()Lorg/joml/Matrix4f;"))
	//?} else {
	/*@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "buildVertices", require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "NEW", target = "()Lorg/joml/Matrix4f;"))
	*///?}
	private org.joml.Matrix4f velo$scratchMatrix(com.llamalad7.mixinextras.injector.wrapoperation.Operation<org.joml.Matrix4f> original) {
		Thread me = Thread.currentThread();
		Thread owner = velo$owner;
		if (VELO$ON && (owner == me || owner == null && velo$claim(me))) {
			return VELO$MATRIX.identity();
		}
		return original.call();
	}

	@org.spongepowered.asm.mixin.Unique
	private static synchronized boolean velo$claim(Thread me) {
		if (velo$owner == null && "Render thread".equals(me.getName())) {
			velo$owner = me;
		}
		return velo$owner == me;
	}
	//?}
}

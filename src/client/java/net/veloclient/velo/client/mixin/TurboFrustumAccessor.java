package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 && <26.3 {
/*import org.spongepowered.asm.mixin.gen.Accessor;
*///?}

/**
 * The frustum's planes and camera offset - StaticDisplays tests frozen displays' boxes with JOML's early-out testAab
 * (vanilla's isVisible computes the full inside / intersect answer for a yes / no). 26.2 (VeloMixinPlugin).
 */
//? if >=26.2 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.culling.Frustum.class)
public interface TurboFrustumAccessor {

	@Accessor("intersection")
	org.joml.FrustumIntersection velo$intersection();

	@Accessor("camX")
	double velo$camX();

	@Accessor("camY")
	double velo$camY();

	@Accessor("camZ")
	double velo$camZ();
}
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboFrustumAccessor {
	// 26.2 only (VeloMixinPlugin skips it elsewhere).
}
//?}

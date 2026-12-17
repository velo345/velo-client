package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.gen.Accessor;
*///?} else if >=1.21.11 {
import org.spongepowered.asm.mixin.gen.Accessor;
//?}

/**
 * The frustum's planes and camera offset - StaticDisplays tests frozen displays' boxes with JOML's early-out testAab
 * (vanilla's isVisible computes the full inside / intersect answer for a yes / no). 1.21.11 and 26.1+.
 */
//? if >=26.1 {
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
*///?} else if >=1.21.11 {
// 1.21.11 (Yarn): the same fields under other names
@Mixin(net.minecraft.client.render.Frustum.class)
public interface TurboFrustumAccessor {

	@Accessor("frustumIntersection")
	org.joml.FrustumIntersection velo$intersection();

	@Accessor("x")
	double velo$camX();

	@Accessor("y")
	double velo$camY();

	@Accessor("z")
	double velo$camZ();
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboFrustumAccessor {
	// 1.21.11 and 26.1+ only.
}
*///?}

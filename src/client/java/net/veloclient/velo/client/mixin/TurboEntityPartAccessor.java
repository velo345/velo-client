package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.gen.Accessor;
*///?}

/** A model part's own cubes and its children (private in Mojang's names) - GpuModelMeshes walks the part tree. */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.model.geom.ModelPart.class)
public interface TurboEntityPartAccessor {

	@Accessor("cubes")
	java.util.List<net.minecraft.client.model.geom.ModelPart.Cube> velo$cubes();

	@Accessor("children")
	java.util.Map<String, net.minecraft.client.model.geom.ModelPart> velo$children();
}
*///?} else if >=1.21.9 && <26.1 {
@Mixin(net.minecraft.client.model.ModelPart.class)
public interface TurboEntityPartAccessor {

	@org.spongepowered.asm.mixin.gen.Accessor("cuboids")
	java.util.List<net.minecraft.client.model.ModelPart.Cuboid> velo$cubes();

	@org.spongepowered.asm.mixin.gen.Accessor("children")
	java.util.Map<String, net.minecraft.client.model.ModelPart> velo$children();
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public interface TurboEntityPartAccessor {
	// 1.21.11 and 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
*///?}

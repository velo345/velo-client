package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Velo Turbo - mob data once per tick: lets the kept item models be put into a frame's render state. */
//? if >=1.21.4 && <26.1 {
@Mixin(net.minecraft.client.render.entity.state.ArmedEntityRenderState.class)
public interface MobTickCacheHandsAccessor {

	@org.spongepowered.asm.mixin.Mutable
	@org.spongepowered.asm.mixin.gen.Accessor("rightHandItemState")
	void velo$right(net.minecraft.client.render.item.ItemRenderState state);

	@org.spongepowered.asm.mixin.Mutable
	@org.spongepowered.asm.mixin.gen.Accessor("leftHandItemState")
	void velo$left(net.minecraft.client.render.item.ItemRenderState state);
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.state.ArmedEntityRenderState.class)
public interface MobTickCacheHandsAccessor {

	@org.spongepowered.asm.mixin.Mutable
	@org.spongepowered.asm.mixin.gen.Accessor("rightHandItemState")
	void velo$right(net.minecraft.client.renderer.item.ItemStackRenderState state);

	@org.spongepowered.asm.mixin.Mutable
	@org.spongepowered.asm.mixin.gen.Accessor("leftHandItemState")
	void velo$left(net.minecraft.client.renderer.item.ItemStackRenderState state);
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public interface MobTickCacheHandsAccessor {
}
*///?}

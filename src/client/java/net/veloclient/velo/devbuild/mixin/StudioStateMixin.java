package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.11 && <26.1 {
/** Rewind Studio: whom of the scene an entity's render state belongs to. */
@Mixin(net.minecraft.client.render.entity.state.EntityRenderState.class)
public abstract class StudioStateMixin implements net.veloclient.velo.devbuild.rewind.StudioState {

	@org.spongepowered.asm.mixin.Unique
	private Object velo$studioActor;

	@Override
	public Object velo$studio() {
		return this.velo$studioActor;
	}

	@Override
	public void velo$studio(Object o) {
		this.velo$studioActor = o;
	}
}
//?} else if <1.21.11 {
/*@Mixin(net.minecraft.client.MinecraftClient.class)
public abstract class StudioStateMixin {
}
*///?} else {
/*@Mixin(net.minecraft.client.renderer.entity.state.EntityRenderState.class)
public abstract class StudioStateMixin implements net.veloclient.velo.devbuild.rewind.StudioState {

	@org.spongepowered.asm.mixin.Unique
	private Object velo$studioActor;

	@Override
	public Object velo$studio() {
		return this.velo$studioActor;
	}

	@Override
	public void velo$studio(Object o) {
		this.velo$studioActor = o;
	}
}
*///?}

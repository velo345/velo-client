package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
*///?}

/**
 * Velo Turbo (26.1+): hands a display entity one of its own render states instead of a new one ({@code RecycledStates}).
 * Priority 900: against another mod's Redirect on the same call this one gives way.
 */
//? if >=26.1 {
/*@Mixin(value = net.minecraft.client.renderer.entity.EntityRenderer.class, priority = 900)
public abstract class TurboStateRecycleMixin {

	@Redirect(method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
			require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState()Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private net.minecraft.client.renderer.entity.state.EntityRenderState velo$recycled(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer,
			net.minecraft.world.entity.Entity entity, float partialTicks) {
		return net.veloclient.velo.client.util.RecycledStates.take(renderer, entity);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboStateRecycleMixin {
}
//?}

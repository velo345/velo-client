package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
//? if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * Essential (26.2): first person, every frame, draws the extra cosmetic geometry that hangs on the player's root part.
 * To place it, {@code PlayerMolangQuery.calculatePositionAndRotation} asks the player renderer for the root transform
 * ({@code essential$getTransform}), which builds and extracts a complete new render state of the player (skin, cosmetics,
 * capes, name, every mod's extraction hooks) and runs the model's animation, just to read the body yaw rotation back out:
 * about 2.3 % of the render thread at a busy spawn (JFR). While the player stands or crouches, is not riding, swimming,
 * gliding, spinning, frozen, dying, sleeping or upside down, that transform depends on the body yaw and the scale only,
 * so the answer is kept and reused for the same two values. Only applied with Essential installed ({@code @Pseudo});
 * anything that doesn't match the expected shape leaves Essential alone.
 */
@Pseudo
@Mixin(targets = "gg.essential.model.PlayerMolangQuery", remap = false)
public abstract class EssentialMolangCacheMixin {
//? if >=26.2 {
	/*@WrapOperation(method = "calculatePositionAndRotation", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
			target = "Lgg/essential/mixins/impl/client/renderer/entity/PlayerEntityRendererExt;essential$getTransform(Lnet/minecraft/client/player/AbstractClientPlayer;FF)Lgg/essential/lib/kotgl/matrix/matrices/Mat4;"))
	private Object velo$rootTransform(Object renderer, net.minecraft.client.player.AbstractClientPlayer player, float yaw, float partialTicks,
			Operation<Object> original) {
		return net.veloclient.velo.client.util.EssentialRootTransform.get(renderer, player, yaw, () -> original.call(renderer, player, yaw, partialTicks));
	}
*///?}
}

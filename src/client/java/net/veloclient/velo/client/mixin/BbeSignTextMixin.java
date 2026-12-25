package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.util.SignTextMemo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Better Block Entities asks every frame for every sign whether it has text, building the string of all four lines each
 * time - about a twentieth of all garbage at a spawn full of signs. A SignText never changes, so ask it once.
 */
@Pseudo
@Mixin(targets = "betterblockentities.client.render.immediate.blockentity.manager.SpecialBlockEntityManager$SignManager", remap = false)
public abstract class BbeSignTextMixin {

	// Split so the Text -> Component source rename for 26.x leaves BBE's own method name alone.
	private static final String TARGET = "hasAnyT" + "ext";

	@Inject(method = TARGET, at = @At("HEAD"), cancellable = true, require = 0)
	private static void velo$known(
			//? if <26.1 {
			net.minecraft.block.entity.SignText text,
			//?} else {
			/*net.minecraft.world.level.block.entity.SignText text,
			*///?}
			boolean filtered, CallbackInfoReturnable<Boolean> cir) {
		if ((Object) text instanceof SignTextMemo memo) {
			Boolean known = memo.velo$hasText(filtered);
			if (known != null) {
				cir.setReturnValue(known);
			}
		}
	}

	@Inject(method = TARGET, at = @At("RETURN"), require = 0)
	private static void velo$remember(
			//? if <26.1 {
			net.minecraft.block.entity.SignText text,
			//?} else {
			/*net.minecraft.world.level.block.entity.SignText text,
			*///?}
			boolean filtered, CallbackInfoReturnable<Boolean> cir) {
		if ((Object) text instanceof SignTextMemo memo) {
			memo.velo$setHasText(filtered, cir.getReturnValueZ());
		}
	}
}

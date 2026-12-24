package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import net.veloclient.legacy.clips.Clips;
import net.veloclient.legacy.clips.ClipsModule;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clips: every finished frame, game shutdown, and F8 (which vanilla 1.8.9 uses for the smooth camera). */
@Mixin(Minecraft.class)
public abstract class ClipsMinecraftMixin {

	@Inject(method = "runGame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;updateDisplay()V"))
	private void velo$clipFrame(CallbackInfo ci) {
		ClipsModule clips = ClipsModule.get();
		if (clips != null) {
			clips.endOfFrame((Minecraft) (Object) this);
		}
	}

	@Inject(method = "stop", at = @At("HEAD"))
	private void velo$clipStop(CallbackInfo ci) {
		Clips.shutdown();
	}

	@Redirect(method = "tick", at = @At(value = "FIELD", target = "Lnet/minecraft/client/options/GameOptions;smoothCamera:Z", opcode = Opcodes.PUTFIELD))
	private void velo$clipKey(GameOptions options, boolean smooth) {
		ClipsModule clips = ClipsModule.get();
		if (clips == null || !clips.enabled() || clips.saveKey.value != options.smoothCameraKey.getKeyCode()) {
			options.smoothCamera = smooth;
		}
	}
}

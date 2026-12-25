package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.veloclient.legacy.clips.ClipToast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
public abstract class ClipsHudMixin {

	@Inject(method = "render", at = @At("TAIL"))
	private void velo$clipToast(float tickDelta, CallbackInfo ci) {
		ClipToast.draw(Minecraft.getInstance());
	}
}

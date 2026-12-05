package net.veloclient.legacy.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.veloclient.legacy.feature.MoreModules;
import net.veloclient.legacy.feature.PvpModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Custom Crosshair (replaces the vanilla one) and Scoreboard (hide, scale, move, no red numbers) on 1.8.9. */
@Mixin(GameGui.class)
public abstract class GameGuiPvpMixin {

	@Unique
	private boolean velo$scorePushed;

	@Inject(method = "hasCrosshair", at = @At("RETURN"), cancellable = true)
	private void velo$crosshair(CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && PvpModules.CustomCrosshair.replaces()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "renderScoreboardObjective", at = @At("HEAD"), cancellable = true)
	private void velo$scoreHead(ScoreboardObjective objective, Window window, CallbackInfo ci) {
		if (MoreModules.Scoreboard.hidden()) {
			ci.cancel();
			return;
		}
		velo$scorePushed = MoreModules.Scoreboard.push(window.getWidth(), window.getHeight());
	}

	@Inject(method = "renderScoreboardObjective", at = @At("TAIL"))
	private void velo$scoreTail(ScoreboardObjective objective, Window window, CallbackInfo ci) {
		if (velo$scorePushed) {
			velo$scorePushed = false;
			GlStateManager.popMatrix();
		}
	}

	@WrapWithCondition(method = "renderScoreboardObjective",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 1))
	private boolean velo$scoreNumbers(TextRenderer renderer, String text, int x, int y, int color) {
		return !MoreModules.Scoreboard.hideNumbers();
	}
}

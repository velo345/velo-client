package net.veloclient.velo.devbuild.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 {
import net.veloclient.velo.devbuild.rewind.StudioScreen;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
//?}

/** Rewind Studio stays open while the replay underneath joins, switches worlds and shows its loading screens. */
//? if <26.1 {
@Mixin(net.minecraft.client.MinecraftClient.class)
//?} else if <26.2 {
/*@Mixin(net.minecraft.client.Minecraft.class)
*///?} else {
/*@Mixin(net.minecraft.client.gui.Gui.class)
*///?}
public abstract class StudioScreenMixin {

	//? if >=1.21.11 {
	@ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true, require = 0)
	private net.minecraft.client.gui.screen.Screen velo$studio(net.minecraft.client.gui.screen.Screen next) {
		return StudioScreen.instead(next);
	}
	//?}
}

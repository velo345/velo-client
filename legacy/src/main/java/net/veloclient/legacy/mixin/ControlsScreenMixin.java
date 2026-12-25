package net.veloclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.options.ControlsOptionsScreen;
import net.veloclient.legacy.menu.KeybindsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Opening vanilla's Controls screen opens Velo's instead. */
@Mixin(Minecraft.class)
public class ControlsScreenMixin {

	@ModifyVariable(method = "openScreen", at = @At("HEAD"), argsOnly = true)
	private Screen velo$controls(Screen screen) {
		return screen instanceof ControlsOptionsScreen
				? new KeybindsScreen(((Minecraft) (Object) this).screen) : screen;
	}
}

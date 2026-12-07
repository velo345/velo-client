package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.PreferredGraphicsApi;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/**
 * 26.2+: after a start that didn't finish (a closed or killed loading window is enough) the game turns "Default" into
 * "OpenGL" and saves it, so that player never gets Vulkan again. With "Default" Velo remembers real crashes itself
 * ({@code AutoVulkan}), so the game is told the last start was fine. A picked "Vulkan" keeps the game's own handling.
 */
//? if >=26.2 {
/*@Mixin(Minecraft.class)
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
//?}
public abstract class VulkanDefaultStartMixin {
	//? if >=26.2 {
	/*@Shadow
	@Final
	public Options options;

	@ModifyExpressionValue(method = "<init>", require = 0, at = @At(value = "FIELD",
			target = "Lnet/minecraft/client/Options;startedCleanly:Z", opcode = org.objectweb.asm.Opcodes.GETFIELD))
	private boolean velo$noForcedOpenGl(boolean startedCleanly) {
		return startedCleanly || options.preferredGraphicsBackend().get() == PreferredGraphicsApi.DEFAULT;
	}
	*///?}
}

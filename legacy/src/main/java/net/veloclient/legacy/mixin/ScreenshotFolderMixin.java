package net.veloclient.legacy.mixin;

import java.io.File;

import net.minecraft.client.Screenshot;
import net.veloclient.legacy.ScreenshotFolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** F2 screenshots into the normal Minecraft folder (see ScreenshotFolder); named saves keep the game folder. */
@Mixin(Screenshot.class)
public abstract class ScreenshotFolderMixin {

	@ModifyVariable(method = "take(Ljava/io/File;IILnet/minecraft/client/render/pipeline/RenderTarget;)Lnet/minecraft/text/Text;",
			at = @At("HEAD"), argsOnly = true, require = 0)
	private static File velo$screenshotFolder(File gameDir) {
		return ScreenshotFolder.gameDirFor(gameDir);
	}
}

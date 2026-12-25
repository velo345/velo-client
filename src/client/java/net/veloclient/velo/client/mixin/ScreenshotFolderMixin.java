package net.veloclient.velo.client.mixin;

import java.io.File;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.veloclient.velo.client.util.ScreenshotFolder;

/**
 * F2 screenshots into the normal Minecraft folder (or the instance, see ScreenshotFolder). Only the three-argument
 * save that the screenshot key uses is moved - named saves (Velo's tools, Rewind's API) keep the instance folder.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.util.ScreenshotRecorder.class)
//?} else {
/*@Mixin(net.minecraft.client.Screenshot.class)
*///?}
public abstract class ScreenshotFolderMixin {

	//? if <26.1 {
	@ModifyVariable(method = "saveScreenshot(Ljava/io/File;Lnet/minecraft/client/gl/Framebuffer;Ljava/util/function/Consumer;)V",
			at = @At("HEAD"), argsOnly = true, require = 0)
	//?} else {
	/*@ModifyVariable(method = "grab(Ljava/io/File;Lcom/mojang/blaze3d/pipeline/RenderTarget;Ljava/util/function/Consumer;)V",
			at = @At("HEAD"), argsOnly = true, require = 0)
	*///?}
	private static File velo$screenshotFolder(File gameDir) {
		return ScreenshotFolder.gameDirFor(gameDir);
	}
}

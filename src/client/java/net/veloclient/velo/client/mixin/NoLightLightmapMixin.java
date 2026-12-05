package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.NoLightModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No Light on 1.21.x: the lightmap is filled white (every light level fully bright) and vanilla's lightmap pass is
 * skipped while the module is on - refreshed once a second, redrawn by vanilla right after the module turns off. On 26.x
 * LightmapFullBrightMixin does it (this is an empty stub there).
 */
//? if <1.21.2 {
/*@Mixin(net.minecraft.client.render.LightmapTextureManager.class)
public abstract class NoLightLightmapMixin {

	@Shadow
	private boolean dirty;

	@Shadow
	@Final
	private net.minecraft.client.texture.NativeImageBackedTexture texture;

	@Shadow
	@Final
	private net.minecraft.client.texture.NativeImage image;

	@Unique
	private boolean velo$white;
	@Unique
	private long velo$whiteAt;

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void velo$noLight(float tickProgress, CallbackInfo ci) {
		if (!NoLightModule.active()) {
			if (velo$white) {
				// back to vanilla's lightmap right away
				velo$white = false;
				dirty = true;
			}
			return;
		}
		long now = System.nanoTime();
		if (!velo$white || now - velo$whiteAt > 1_000_000_000L) {
			velo$white = true;
			velo$whiteAt = now;
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					image.setColor(x, y, -1);
				}
			}
			texture.upload();
		}
		ci.cancel();
	}
}
*///?} else if <1.21.5 {
/*@Mixin(net.minecraft.client.render.LightmapTextureManager.class)
public abstract class NoLightLightmapMixin {

	@Shadow
	private boolean dirty;

	@Shadow
	@Final
	private net.minecraft.client.gl.SimpleFramebuffer lightmapFramebuffer;

	@Unique
	private boolean velo$white;
	@Unique
	private long velo$whiteAt;

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void velo$noLight(float tickProgress, CallbackInfo ci) {
		if (!NoLightModule.active()) {
			if (velo$white) {
				// back to vanilla's lightmap right away
				velo$white = false;
				dirty = true;
			}
			return;
		}
		long now = System.nanoTime();
		if (!velo$white || now - velo$whiteAt > 1_000_000_000L) {
			velo$white = true;
			velo$whiteAt = now;
			lightmapFramebuffer.setClearColor(1f, 1f, 1f, 1f);
			lightmapFramebuffer.clear();
		}
		ci.cancel();
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.render.LightmapTextureManager.class)
public abstract class NoLightLightmapMixin {

	@Shadow
	private boolean dirty;

	@Shadow
	@Final
	private com.mojang.blaze3d.textures.GpuTexture glTexture;

	@Unique
	private boolean velo$white;
	@Unique
	private long velo$whiteAt;

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void velo$noLight(float tickProgress, CallbackInfo ci) {
		if (!NoLightModule.active()) {
			if (velo$white) {
				// back to vanilla's lightmap right away
				velo$white = false;
				dirty = true;
			}
			return;
		}
		long now = System.nanoTime();
		if (!velo$white || now - velo$whiteAt > 1_000_000_000L) {
			velo$white = true;
			velo$whiteAt = now;
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().clearColorTexture(glTexture, -1);
		}
		ci.cancel();
	}
}
//?} else {
/*@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "net.veloclient.velo.client.mixin.NoLightmapStubOn26")
public abstract class NoLightLightmapMixin {
}
*///?}

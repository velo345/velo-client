package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
/**
 * Velo Turbo: a render type's texture bindings are resolved once per millisecond window instead of once per draw.
 * Vanilla looks every texture up in the TextureManager (hash lookups) and rebuilds the sampler list for every submit; the
 * bindings of one render type only change when a texture is replaced, so a window of about a millisecond (far below one
 * frame) is invisible. 26.2+.
 */
//? if >=26.3 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Unique;
@Mixin(targets = "net.minecraft.client.renderer.rendertype.RenderSetup")
public abstract class TurboPrepareTexturesMixin {

	@Unique
	private long velo$stamp;
	@Unique
	private Object velo$overlay;
	@Unique
	private Object velo$light;
	@Unique
	private Object velo$manager;
	@Unique
	private Object velo$samplers;
	@Unique
	private java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> velo$result;

	@WrapMethod(method = "prepareTextures", require = 0)
	private java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> velo$memo(
			net.minecraft.client.renderer.texture.TextureManager manager, com.mojang.blaze3d.systems.SamplerCache samplers,
			com.mojang.renderpearl.api.textures.GpuTextureView overlay, com.mojang.renderpearl.api.textures.GpuTextureView light,
			Operation<java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture>> original) {
		long stamp = System.nanoTime() >> 20;
		java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> r = velo$result;
		if (r != null && stamp == velo$stamp && manager == velo$manager && samplers == velo$samplers && overlay == velo$overlay && light == velo$light) {
			return r;
		}
		r = original.call(manager, samplers, overlay, light);
		velo$stamp = stamp;
		velo$manager = manager;
		velo$samplers = samplers;
		velo$overlay = overlay;
		velo$light = light;
		velo$result = r;
		return r;
	}
}
*///?} else if >=26.2 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Unique;
@Mixin(targets = "net.minecraft.client.renderer.rendertype.RenderSetup")
public abstract class TurboPrepareTexturesMixin {

	@Unique
	private long velo$stamp;
	@Unique
	private Object velo$overlay;
	@Unique
	private Object velo$light;
	@Unique
	private Object velo$manager;
	@Unique
	private Object velo$samplers;
	@Unique
	private java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> velo$result;

	@WrapMethod(method = "prepareTextures", require = 0)
	private java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> velo$memo(
			net.minecraft.client.renderer.texture.TextureManager manager, com.mojang.blaze3d.systems.SamplerCache samplers,
			com.mojang.blaze3d.textures.GpuTextureView overlay, com.mojang.blaze3d.textures.GpuTextureView light,
			Operation<java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture>> original) {
		long stamp = System.nanoTime() >> 20;
		java.util.List<net.minecraft.client.renderer.rendertype.PreparedRenderType.Texture> r = velo$result;
		if (r != null && stamp == velo$stamp && manager == velo$manager && samplers == velo$samplers && overlay == velo$overlay && light == velo$light) {
			return r;
		}
		r = original.call(manager, samplers, overlay, light);
		velo$stamp = stamp;
		velo$manager = manager;
		velo$samplers = samplers;
		velo$overlay = overlay;
		velo$light = light;
		velo$result = r;
		return r;
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboPrepareTexturesMixin {
	// 26.2+ only (VeloMixinPlugin skips it elsewhere).
}
//?}

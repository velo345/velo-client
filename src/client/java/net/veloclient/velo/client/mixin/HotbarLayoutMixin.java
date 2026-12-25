package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Hotbar Layout on 1.21.1/1.21.4 (no Fabric HUD element registry to wrap): the hotbar with its bars, the XP level and the
 * action bar draw under the hotbar's transform. Newer versions do this in
 * {@link net.veloclient.velo.client.hud.HudManager#register()}; the class is empty there.
 */
@Mixin(net.minecraft.client.gui.hud.InGameHud.class)
public abstract class HotbarLayoutMixin {
	//? if <1.21.5 {
	/*@com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "renderMainHud", require = 0)
	private void velo$mainHud(net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter tick,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean moved = net.veloclient.velo.client.modules.hud.HotbarLayoutModule.push(context);
		try {
			original.call(context, tick);
		} finally {
			if (moved) {
				net.veloclient.velo.client.modules.hud.HotbarLayoutModule.pop(context);
			}
		}
	}

	@com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "renderExperienceLevel", require = 0)
	private void velo$level(net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter tick,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean moved = net.veloclient.velo.client.modules.hud.HotbarLayoutModule.push(context);
		try {
			original.call(context, tick);
		} finally {
			if (moved) {
				net.veloclient.velo.client.modules.hud.HotbarLayoutModule.pop(context);
			}
		}
	}

	@com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "renderOverlayMessage", require = 0)
	private void velo$actionBar(net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter tick,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean moved = net.veloclient.velo.client.modules.hud.HotbarLayoutModule.pushAbove(context);
		try {
			original.call(context, tick);
		} finally {
			if (moved) {
				net.veloclient.velo.client.modules.hud.HotbarLayoutModule.pop(context);
			}
		}
	}
	*///?}
}

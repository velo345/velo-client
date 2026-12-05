package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.hud.ChatLayoutModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chat Layout: its width/height replace vanilla's (so lines wrap and count as vanilla would at that size), its background
 * opacity replaces the game's Text Background Opacity for the chat only, and the chat is moved/scaled inside its own
 * drawing so hover and clicks still land on the right line.
 * <ul>
 * <li>1.21.11 / 26.x: the private draw method every chat path shares (HUD chat, open chat with hover, ChatScreen's click
 * handler) gets one pose step before vanilla's own scale - the click handler starts from its own pose, so moving the
 * screen's matrices from outside would miss it;</li>
 * <li>1.21.1-1.21.10: the chat draws under the transform and the mouse is mapped back before vanilla turns it into a
 * line (toChatLineX/Y, the "messages queued" click).</li>
 * </ul>
 */
//? if <1.21.11 {
/*@Mixin(net.minecraft.client.gui.hud.ChatHud.class)
public abstract class ChatLayoutMixin {

	@Inject(method = "getWidth()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$width(CallbackInfoReturnable<Integer> cir) {
		int width = ChatLayoutModule.widthOverride();
		if (width > 0) {
			cir.setReturnValue(width);
		}
	}

	@Inject(method = "getHeight()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$height(CallbackInfoReturnable<Integer> cir) {
		int height = ChatLayoutModule.heightOverride(((net.minecraft.client.gui.hud.ChatHud) (Object) this).isChatFocused());
		if (height > 0) {
			cir.setReturnValue(height);
		}
	}

	@com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "render(Lnet/minecraft/client/gui/DrawContext;IIIZ)V", require = 0)
	private void velo$move(net.minecraft.client.gui.DrawContext context, int tick, int mouseX, int mouseY, boolean focused,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean moved = ChatLayoutModule.push(context);
		try {
			original.call(context, tick, mouseX, mouseY, focused);
		} finally {
			if (moved) {
				ChatLayoutModule.pop(context);
			}
		}
	}

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "toChatLineX", at = @At("HEAD"), argsOnly = true, require = 0)
	private double velo$lineX(double x) {
		return ChatLayoutModule.unmapX(x);
	}

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "toChatLineY", at = @At("HEAD"), argsOnly = true, require = 0)
	private double velo$lineY(double y) {
		return ChatLayoutModule.unmapY(y);
	}

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "mouseClicked(DD)Z", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
	private double velo$clickX(double x) {
		return ChatLayoutModule.unmapX(x);
	}

	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "mouseClicked(DD)Z", at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
	private double velo$clickY(double y) {
		return ChatLayoutModule.unmapY(y);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/minecraft/client/gui/DrawContext;IIIZ)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"), require = 0)
	private Object velo$background(net.minecraft.client.option.SimpleOption<?> option,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Object> original) {
		double background = ChatLayoutModule.backgroundOverride();
		if (background >= 0 && option == net.minecraft.client.MinecraftClient.getInstance().options.getTextBackgroundOpacity()) {
			return background;
		}
		return original.call(option);
	}
}
*///?} else if <26.1 {
@Mixin(net.minecraft.client.gui.hud.ChatHud.class)
public abstract class ChatLayoutMixin {

	@Inject(method = "getWidth()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$width(CallbackInfoReturnable<Integer> cir) {
		int width = ChatLayoutModule.widthOverride();
		if (width > 0) {
			cir.setReturnValue(width);
		}
	}

	@Inject(method = "getHeight()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$height(CallbackInfoReturnable<Integer> cir) {
		int height = ChatLayoutModule.heightOverride(((net.minecraft.client.gui.hud.ChatHud) (Object) this).isChatFocused());
		if (height > 0) {
			cir.setReturnValue(height);
		}
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/hud/ChatHud$Backend;IIZ)V", at = @At("HEAD"), require = 0)
	private void velo$move(net.minecraft.client.gui.hud.ChatHud.Backend drawer, int windowHeight, int tick, boolean expanded,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		float[] t = ChatLayoutModule.transform(windowHeight);
		if (t != null) {
			drawer.updatePose(pose -> {
				pose.translate(t[0], t[1]);
				pose.scale(t[2], t[2]);
				pose.translate(-t[3], -t[4]);
			});
		}
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/minecraft/client/gui/hud/ChatHud$Backend;IIZ)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"), require = 0)
	private Object velo$background(net.minecraft.client.option.SimpleOption<?> option,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Object> original) {
		double background = ChatLayoutModule.backgroundOverride();
		if (background >= 0 && option == net.minecraft.client.MinecraftClient.getInstance().options.getTextBackgroundOpacity()) {
			return background;
		}
		return original.call(option);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.gui.components.ChatComponent.class)
public abstract class ChatLayoutMixin {

	@Inject(method = "getWidth()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$width(CallbackInfoReturnable<Integer> cir) {
		int width = ChatLayoutModule.widthOverride();
		if (width > 0) {
			cir.setReturnValue(width);
		}
	}

	@Inject(method = "getHeight()I", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$height(CallbackInfoReturnable<Integer> cir) {
		int height = ChatLayoutModule.heightOverride(((net.minecraft.client.gui.components.ChatComponent) (Object) this).isChatFocused());
		if (height > 0) {
			cir.setReturnValue(height);
		}
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V",
			at = @At("HEAD"), require = 0)
	private void velo$move(net.minecraft.client.gui.components.ChatComponent.ChatGraphicsAccess graphics, int screenHeight, int ticks,
			net.minecraft.client.gui.components.ChatComponent.DisplayMode mode, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		float[] t = ChatLayoutModule.transform(screenHeight);
		if (t != null) {
			graphics.updatePose(pose -> {
				pose.translate(t[0], t[1]);
				pose.scale(t[2], t[2]);
				pose.translate(-t[3], -t[4]);
			});
		}
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"), require = 0)
	private Object velo$background(net.minecraft.client.OptionInstance<?> option,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Object> original) {
		double background = ChatLayoutModule.backgroundOverride();
		if (background >= 0 && option == net.minecraft.client.Minecraft.getInstance().options.textBackgroundOpacity()) {
			return background;
		}
		return original.call(option);
	}
}
*///?}

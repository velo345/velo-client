package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import net.minecraft.client.PreferredGraphicsApi;
import net.veloclient.velo.client.modules.performance.AutoVulkan;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?}

/** 26.2+: which graphics APIs the game tries, in which order - {@code AutoVulkan.order}. Nothing before 26.2. */
//? if >=26.2 {
/*@Mixin(PreferredGraphicsApi.class)
*///?} else {
@Mixin(targets = "net.minecraft.client.Minecraft")
//?}
public abstract class VulkanDefaultBackendMixin {
	//? if >=26.2 {
	/*@Inject(method = "getBackendsToTry", at = @At("HEAD"), cancellable = true)
	private void velo$vulkanByDefault(CallbackInfoReturnable<Object> cir) {
		PreferredGraphicsApi self = (PreferredGraphicsApi) (Object) this;
		PreferredGraphicsApi use = AutoVulkan.order(self);
		if (use != null && use != self) {
			cir.setReturnValue(use.getBackendsToTry());
		}
	}
	*///?}
}

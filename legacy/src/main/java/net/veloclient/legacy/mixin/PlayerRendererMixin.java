package net.veloclient.legacy.mixin;

import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.veloclient.legacy.cosmetics.LegacyCosmeticsLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Velo's cosmetics layer on every player renderer (bodywear, wings, auras). */
@Mixin(PlayerRenderer.class)
public abstract class PlayerRendererMixin extends LivingEntityRenderer<ClientPlayerEntity> {

	private PlayerRendererMixin(EntityRenderDispatcher dispatcher, PlayerModel model, float shadow) {
		super(dispatcher, model, shadow);
	}

	@Inject(method = "<init>(Lnet/minecraft/client/render/entity/EntityRenderDispatcher;Z)V", at = @At("RETURN"))
	private void velo$cosmetics(EntityRenderDispatcher dispatcher, boolean thinArms, CallbackInfo ci) {
		this.addLayer(new LegacyCosmeticsLayer((PlayerRenderer) (Object) this));
	}
}

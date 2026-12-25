package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.4 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/** Velo Turbo - mob data once per tick: the size (an attribute look-up). */
//? if >=1.21.4 && <26.1 {
@Mixin(net.minecraft.client.render.entity.LivingEntityRenderer.class)
public abstract class MobTickCacheLivingMixin {

	@WrapOperation(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V",
			require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;getScale()F"))
	private float velo$scale(net.minecraft.entity.LivingEntity entity, Operation<Float> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(entity);
		}
		if ((kept.have & MobTickCache.Kept.SCALE) == 0) {
			kept.scale = original.call(entity);
			kept.have |= MobTickCache.Kept.SCALE;
		}
		return kept.scale;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.LivingEntityRenderer.class)
public abstract class MobTickCacheLivingMixin {

	@WrapOperation(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
			require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getScale()F"))
	private float velo$scale(net.minecraft.world.entity.LivingEntity entity, Operation<Float> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(entity);
		}
		if ((kept.have & MobTickCache.Kept.SCALE) == 0) {
			kept.scale = original.call(entity);
			kept.have |= MobTickCache.Kept.SCALE;
		}
		return kept.scale;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class MobTickCacheLivingMixin {
	// no render states on 1.21.1
}
*///?}

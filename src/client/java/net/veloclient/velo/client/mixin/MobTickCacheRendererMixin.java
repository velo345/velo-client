package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.4 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.entity.Entity;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.MobTickCache;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/** Velo Turbo - mob data once per tick: light, name tag visibility and leash holder. */
//? if >=1.21.4 && <26.1 {
@Mixin(net.minecraft.client.render.entity.EntityRenderer.class)
public abstract class MobTickCacheRendererMixin {

	private static final String UPDATE = "updateRenderState(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/entity/state/EntityRenderState;F)V";

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/EntityRenderer;getLight(Lnet/minecraft/entity/Entity;F)I"))
	private int velo$light(net.minecraft.client.render.entity.EntityRenderer<?, ?> renderer, Entity entity, float tickDelta,
			Operation<Integer> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(renderer, entity, tickDelta);
		}
		if ((kept.have & MobTickCache.Kept.LIGHT) == 0) {
			kept.light = original.call(renderer, entity, tickDelta);
			kept.have |= MobTickCache.Kept.LIGHT;
		}
		return kept.light;
	}

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/EntityRenderer;hasLabel(Lnet/minecraft/entity/Entity;D)Z"))
	private boolean velo$label(net.minecraft.client.render.entity.EntityRenderer<?, ?> renderer, Entity entity, double distance,
			Operation<Boolean> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(renderer, entity, distance);
		}
		if ((kept.have & MobTickCache.Kept.LABEL) == 0) {
			kept.label = original.call(renderer, entity, distance);
			kept.have |= MobTickCache.Kept.LABEL;
		}
		return kept.label;
	}

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/entity/Leashable;getLeashHolder()Lnet/minecraft/entity/Entity;"))
	private Entity velo$leash(net.minecraft.entity.Leashable leashed, Operation<Entity> original) {
		MobTickCache.Kept kept = MobTickCache.of(leashed);
		if (kept == null) {
			return original.call(leashed);
		}
		if ((kept.have & MobTickCache.Kept.LEASH) == 0) {
			kept.leash = original.call(leashed);
			kept.have |= MobTickCache.Kept.LEASH;
		}
		return (Entity) kept.leash;
	}
}
//?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.entity.EntityRenderer.class)
public abstract class MobTickCacheRendererMixin {

	private static final String UPDATE = "extractRenderState(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;F)V";

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;getPackedLightCoords(Lnet/minecraft/world/entity/Entity;F)I"))
	private int velo$light(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer, net.minecraft.world.entity.Entity entity, float tickDelta,
			Operation<Integer> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(renderer, entity, tickDelta);
		}
		if ((kept.have & MobTickCache.Kept.LIGHT) == 0) {
			kept.light = original.call(renderer, entity, tickDelta);
			kept.have |= MobTickCache.Kept.LIGHT;
		}
		return kept.light;
	}

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;shouldShowName(Lnet/minecraft/world/entity/Entity;D)Z"))
	private boolean velo$label(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer, net.minecraft.world.entity.Entity entity, double distance,
			Operation<Boolean> original) {
		MobTickCache.Kept kept = MobTickCache.of(entity);
		if (kept == null) {
			return original.call(renderer, entity, distance);
		}
		if ((kept.have & MobTickCache.Kept.LABEL) == 0) {
			kept.label = original.call(renderer, entity, distance);
			kept.have |= MobTickCache.Kept.LABEL;
		}
		return kept.label;
	}

	@WrapOperation(method = UPDATE, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Leashable;getLeashHolder()Lnet/minecraft/world/entity/Entity;"))
	private net.minecraft.world.entity.Entity velo$leash(net.minecraft.world.entity.Leashable leashed, Operation<net.minecraft.world.entity.Entity> original) {
		MobTickCache.Kept kept = MobTickCache.of(leashed);
		if (kept == null) {
			return original.call(leashed);
		}
		if ((kept.have & MobTickCache.Kept.LEASH) == 0) {
			kept.leash = original.call(leashed);
			kept.have |= MobTickCache.Kept.LEASH;
		}
		return (net.minecraft.world.entity.Entity) kept.leash;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class MobTickCacheRendererMixin {
	// no render states on 1.21.1
}
*///?}

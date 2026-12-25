package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Distant Detail, far mob tick rate: on the client a mob far away only runs its tick (movement interpolation,
 * animations, collision pushes...) every second or third tick, spread over the mobs by their id. In the ticks between
 * it stands still where it is (vanilla already reset its old position and counted its age; here the body / head turn
 * and the leg swing keep going, so nothing jumps back). Players, riders and glowing entities always tick. The server's
 * copy of the mob is never touched - this is only how often the client animates it.
 */
//? if <26.1 {
@Mixin(net.minecraft.client.world.ClientWorld.class)
public abstract class DistantDetailTickMixin {

	@WrapOperation(method = "tickEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;tick()V"), require = 0)
	private void velo$farTick(net.minecraft.entity.Entity entity, Operation<Void> original) {
		if (DistantDetailModule.ticksOn() && entity instanceof net.minecraft.entity.LivingEntity living
				&& !(entity instanceof net.minecraft.entity.player.PlayerEntity) && !entity.hasPassengers() && !entity.isGlowing()
				&& DistantDetailModule.skipTick(DistantDetailModule.cameraDistanceSq(entity.getX(), entity.getY(), entity.getZ()), entity.getId())) {
			//? if >=1.21.10 {
			living.lastBodyYaw = living.bodyYaw;
			living.lastHeadYaw = living.headYaw;
			//?} else {
			/*living.prevBodyYaw = living.bodyYaw;
			living.prevHeadYaw = living.headYaw;
			*///?}
			//? if >=1.21.4 {
			living.limbAnimator.updateLimbs(living.limbAnimator.getSpeed(), 0f, living.isBaby() ? 3f : 1f);
			//?} else {
			/*living.limbAnimator.updateLimbs(living.limbAnimator.getSpeed(), 0f);
			*///?}
			return;
		}
		original.call(entity);
	}
}
//?} else {
/*@Mixin(net.minecraft.client.multiplayer.ClientLevel.class)
public abstract class DistantDetailTickMixin {

	@WrapOperation(method = "tickNonPassenger", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"), require = 0)
	private void velo$farTick(net.minecraft.world.entity.Entity entity, Operation<Void> original) {
		if (DistantDetailModule.ticksOn() && entity instanceof net.minecraft.world.entity.LivingEntity living
				&& !(entity instanceof net.minecraft.world.entity.player.Player) && !entity.isVehicle() && !entity.isCurrentlyGlowing()
				&& DistantDetailModule.skipTick(DistantDetailModule.cameraDistanceSq(entity.getX(), entity.getY(), entity.getZ()), entity.getId())) {
			living.yBodyRotO = living.yBodyRot;
			living.yHeadRotO = living.yHeadRot;
			living.walkAnimation.update(living.walkAnimation.speed(), 0f, living.isBaby() ? 3f : 1f);
			return;
		}
		original.call(entity);
	}
}
*///?}

package net.veloclient.velo.client.mixin;

//? if <26.1 {
import net.minecraft.client.render.Camera;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
//?} else {
/*import net.minecraft.client.Camera;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
*///?}
import net.veloclient.velo.client.gui.window.LiveStage;
import net.veloclient.velo.client.modules.qol.FreeLookModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While {@link FreeLookModule} is active, replaces the camera's normal
 * "sit at/behind the player looking however they face" placement with an
 * orbit: positioned on a sphere of {@link FreeLookModule#orbitDistance()}
 * around the player's (interpolated) eye position at the module's own
 * (yaw, pitch) angle, always looking back toward that point - the player's
 * real position/rotation (already read by vanilla into {@code this.yaw}/
 * {@code this.pitch}/the camera's base position before this runs) is never
 * touched, only where the render camera itself ends up for this frame.
 *
 * <p>Same 26.1 restructuring as documented in the previous version of this
 * file: {@code Camera#update(World, Entity, boolean, boolean, float)}
 * became {@code update(DeltaTracker)} with the focused entity tracked
 * internally, and {@code pitch}/{@code yaw} were renamed {@code xRot}/
 * {@code yRot} - both verified against the real 26.1/26.2 client jars.
 * {@code setRotation(float, float)} and {@code setPos(double, double,
 * double)} keep the same shapes in both.
 */
//? if <26.1 {
@Mixin(Camera.class)
public abstract class CameraFreeLookMixin {

	@Shadow private float pitch;
	@Shadow private float yaw;

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Shadow
	protected abstract void setPos(double x, double y, double z);

	@Inject(method = "update", at = @At("TAIL"))
	//? if <1.21.11 {
	/*private void velo$applyFreeLook(net.minecraft.world.BlockView area, net.minecraft.entity.Entity focusedEntity,
	*///?} else {
	private void velo$applyFreeLook(net.minecraft.world.World area, net.minecraft.entity.Entity focusedEntity,
	//?}
			boolean thirdPerson, boolean inverseView, float tickDelta, CallbackInfo ci) {
		if (LiveStage.active() && focusedEntity != null) {
			// The Locker's stage: in front of you, pulled in at walls like the orbit below.
			double[] stage = LiveStage.cameraOffset();
			Vec3d eyes = focusedEntity.getCameraPosVec(tickDelta);
			Vec3d wanted = eyes.add(stage[0], stage[1], stage[2]);
			BlockHitResult wall = area.raycast(new RaycastContext(eyes, wanted,
					RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, focusedEntity));
			double keep = wall.getType() == HitResult.Type.MISS ? 1.0
					: Math.max(0.2, (eyes.distanceTo(wall.getPos()) - 0.1) / Math.max(0.01, eyes.distanceTo(wanted)));
			this.setPos(eyes.x + stage[0] * keep, eyes.y + stage[1] * keep, eyes.z + stage[2] * keep);
			this.setRotation(LiveStage.cameraYaw(), LiveStage.cameraPitch());
			return;
		}
		if (!FreeLookModule.isActive() || focusedEntity == null) {
			return;
		}
		FreeLookModule.captureBaseIfNeeded(this.yaw, this.pitch);
		float orbitYaw = FreeLookModule.effectiveYaw();
		float orbitPitch = FreeLookModule.effectivePitch();
		double[] rawOffset = FreeLookModule.cameraOffset(orbitYaw, orbitPitch, FreeLookModule.orbitDistance());
		Vec3d target = focusedEntity.getCameraPosVec(tickDelta);
		Vec3d desired = target.add(rawOffset[0], rawOffset[1], rawOffset[2]);
		// Same idea as vanilla third-person's own Camera#clipToSpace: cast
		// from the orbit target toward the desired camera spot and pull the
		// distance back to just short of whatever it hits, so the orbit
		// camera stops at walls/terrain instead of clipping through them.
		BlockHitResult hit = area.raycast(new RaycastContext(target, desired,
				RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, focusedEntity));
		double[] offset = rawOffset;
		if (hit.getType() != HitResult.Type.MISS) {
			double clamped = Math.max(0.3, target.distanceTo(hit.getPos()) - 0.1);
			offset = FreeLookModule.cameraOffset(orbitYaw, orbitPitch, clamped);
		}
		this.setPos(target.x + offset[0], target.y + offset[1], target.z + offset[2]);
		this.setRotation(orbitYaw, orbitPitch);
	}
}
//?} else {
/*@Mixin(Camera.class)
public abstract class CameraFreeLookMixin {

	@Shadow private float xRot;
	@Shadow private float yRot;
	@Shadow private Level level;

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	// Right after vanilla places the camera on its entity - NOT at the end of update(): since 26.1
	// update() also builds the chunk-culling frustum (prepareCullFrustum) from the camera's rotation,
	// so overriding afterwards made Minecraft pick chunks for the way the player faces while showing
	// the other way, and everything behind you vanished in free look.
	@Inject(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER))
	private void velo$applyFreeLook(net.minecraft.client.DeltaTracker deltaTracker, CallbackInfo ci) {
		if (!FreeLookModule.isActive() && !LiveStage.active()) {
			return;
		}
		net.minecraft.world.entity.Entity focusedEntity = ((Camera) (Object) this).entity();
		if (focusedEntity == null || this.level == null) {
			return;
		}
		float tickDelta = deltaTracker.getGameTimeDeltaPartialTick(true);
		if (LiveStage.active()) {
			// The Locker's stage: in front of you, pulled in at walls like the orbit below.
			double[] stage = LiveStage.cameraOffset();
			Vec3 eyes = focusedEntity.getEyePosition(tickDelta);
			Vec3 wanted = eyes.add(stage[0], stage[1], stage[2]);
			BlockHitResult wall = this.level.clip(new ClipContext(eyes, wanted,
					ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, focusedEntity));
			double keep = wall.getType() == HitResult.Type.MISS ? 1.0
					: Math.max(0.2, (eyes.distanceTo(wall.getLocation()) - 0.1) / Math.max(0.01, eyes.distanceTo(wanted)));
			this.setPosition(eyes.x + stage[0] * keep, eyes.y + stage[1] * keep, eyes.z + stage[2] * keep);
			this.setRotation(LiveStage.cameraYaw(), LiveStage.cameraPitch());
			return;
		}
		FreeLookModule.captureBaseIfNeeded(this.yRot, this.xRot);
		float orbitYaw = FreeLookModule.effectiveYaw();
		float orbitPitch = FreeLookModule.effectivePitch();
		double[] rawOffset = FreeLookModule.cameraOffset(orbitYaw, orbitPitch, FreeLookModule.orbitDistance());
		Vec3 target = focusedEntity.getEyePosition(tickDelta);
		Vec3 desired = target.add(rawOffset[0], rawOffset[1], rawOffset[2]);
		// Same idea as vanilla third-person's own Camera#getMaxZoom: cast
		// from the orbit target toward the desired camera spot and pull the
		// distance back to just short of whatever it hits, so the orbit
		// camera stops at walls/terrain instead of clipping through them.
		BlockHitResult hit = this.level.clip(new ClipContext(target, desired,
				ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, focusedEntity));
		double[] offset = rawOffset;
		if (hit.getType() != HitResult.Type.MISS) {
			double clamped = Math.max(0.3, target.distanceTo(hit.getLocation()) - 0.1);
			offset = FreeLookModule.cameraOffset(orbitYaw, orbitPitch, clamped);
		}
		this.setPosition(target.x + offset[0], target.y + offset[1], target.z + offset[2]);
		this.setRotation(orbitYaw, orbitPitch);
	}
}
*///?}

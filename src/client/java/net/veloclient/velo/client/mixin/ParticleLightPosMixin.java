package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
*///?}

/**
 * Velo Turbo - no new block position per particle per frame (26.x: getLightCoords, 1.21.x: getBrightness).
 *
 * <p>Every frame, every visible particle asks for its light with {@code BlockPos.containing(x, y, z)} - a fresh object
 * per particle per frame, even when the light itself is cached (the bundled particle mod caches the light value but not
 * the position lookup in front of it). With fire or smoke on screen that was ~20% of all memory the 26.2 render thread
 * allocated (profiled 2026-12-01), i.e. more frequent GC pauses = worse 1% lows. The position is only read (chunk loaded?
 * light at?), never kept, so the render thread reuses one mutable position with the same floor()ed coordinates. Any other
 * thread (async particle ticking) gets a fresh position exactly like vanilla. Off with {@code -Dvelo.noParticlePosReuse=true}.
 */
//? if >=26.1 {
/*@Mixin(value = Particle.class, priority = 500)
public abstract class ParticleLightPosMixin {

	// WrapOperation: chains with any other mod hooking the same call; off / other threads go through original

	@Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noParticlePosReuse");
	@Unique
	private static final BlockPos.Mutable VELO$POS = new BlockPos.Mutable();
	@Unique
	private static volatile Thread velo$owner;

	@WrapOperation(method = "getLightCoords", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"), require = 0)
	private BlockPos velo$reusePos(double x, double y, double z, Operation<BlockPos> original) {
		Thread me = Thread.currentThread();
		Thread owner = velo$owner;
		if (VELO$ON && (owner == me || owner == null && velo$claim(me))) {
			return VELO$POS.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
		}
		return original.call(x, y, z);
	}

	@Unique
	private static synchronized boolean velo$claim(Thread me) {
		// only the render thread may own the shared position; particle ticking on another thread never claims it
		if (velo$owner == null && "Render thread".equals(me.getName())) {
			velo$owner = me;
		}
		return velo$owner == me;
	}
}
*///?} else {
@Mixin(value = net.minecraft.client.particle.Particle.class, priority = 500)
public abstract class ParticleLightPosMixin {

	// 1.21.x: the same lookup lives in getBrightness (BlockPos.ofFloored per particle per frame)

	@org.spongepowered.asm.mixin.Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noParticlePosReuse");
	@org.spongepowered.asm.mixin.Unique
	private static final net.minecraft.util.math.BlockPos.Mutable VELO$POS = new net.minecraft.util.math.BlockPos.Mutable();
	@org.spongepowered.asm.mixin.Unique
	private static volatile Thread velo$owner;

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "getBrightness", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Lnet/minecraft/util/math/BlockPos;ofFloored(DDD)Lnet/minecraft/util/math/BlockPos;"), require = 0)
	private net.minecraft.util.math.BlockPos velo$reusePos(double x, double y, double z,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.util.math.BlockPos> original) {
		Thread me = Thread.currentThread();
		Thread owner = velo$owner;
		// a helper of ParallelParticles has a scratch position of its own: one per thread, for the same reason as below
		if (VELO$ON && me instanceof net.veloclient.velo.client.modules.performance.ParallelParticles.Helper helper) {
			if (helper.scratch == null) {
				helper.scratch = new net.minecraft.util.math.BlockPos.Mutable();
			}
			return ((net.minecraft.util.math.BlockPos.Mutable) helper.scratch).set(net.minecraft.util.math.MathHelper.floor(x),
					net.minecraft.util.math.MathHelper.floor(y), net.minecraft.util.math.MathHelper.floor(z));
		}
		if (VELO$ON && (owner == me || owner == null && velo$claim(me))) {
			return VELO$POS.set(net.minecraft.util.math.MathHelper.floor(x), net.minecraft.util.math.MathHelper.floor(y),
					net.minecraft.util.math.MathHelper.floor(z));
		}
		return original.call(x, y, z);
	}

	@org.spongepowered.asm.mixin.Unique
	private static synchronized boolean velo$claim(Thread me) {
		if (velo$owner == null && "Render thread".equals(me.getName())) {
			velo$owner = me;
		}
		return velo$owner == me;
	}
}
//?}

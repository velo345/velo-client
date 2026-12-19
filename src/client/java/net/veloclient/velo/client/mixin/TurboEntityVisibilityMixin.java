package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 && <26.1 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.AntiFarmLagModule;
import net.veloclient.velo.client.modules.performance.EntityVisCache;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import org.spongepowered.asm.mixin.injection.At;
//?} else if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.veloclient.velo.client.modules.performance.AntiFarmLagModule;
import net.veloclient.velo.client.modules.performance.EntityVisCache;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import org.spongepowered.asm.mixin.injection.At;
*///?}

/** Reuses an entity's visibility answer while nothing moved - see {@link net.veloclient.velo.client.modules.performance.EntityVisCache}. */
//? if >=1.21.11 && <26.1 {
// 1.21.11: WorldRenderer fills the entity render states itself
@Mixin(net.minecraft.client.render.WorldRenderer.class)
public abstract class TurboEntityVisibilityMixin {

	// Velo static displays: the dispatcher that draws this frame's level entities (frozen text displays go with it)
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.render.command.RenderDispatcher entityRenderDispatcher;

	@org.spongepowered.asm.mixin.Shadow
	public abstract boolean isRenderingReady(net.minecraft.util.math.BlockPos pos);

	// Once per frame: did the camera move since the last frame? Then no answer can be reused this frame, and the
	// per-entity compare + store (1.4% of every frame while moving) is skipped altogether.
	@org.spongepowered.asm.mixin.Unique
	private static double velo$lastX, velo$lastY, velo$lastZ;
	@org.spongepowered.asm.mixin.Unique
	private static float velo$lastXRot, velo$lastYRot;
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$camMoved = true;
	@org.spongepowered.asm.mixin.Unique
	private static long velo$frameNanos;

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$itemAnswer(net.minecraft.entity.Entity entity, boolean shown) {
		if (entity instanceof EntityVisCache cache) {
			cache.velo$visStore(-AntiFarmLagModule.itemPassId(), 0, 0, 0, 0f, 0f, 0f, 0, 0, 0, shown);
		}
		return shown;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "fillEntityRenderStates", at = @At("HEAD"))
	private void velo$newItemFrame(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.minecraft.client.render.Camera camera = net.minecraft.client.MinecraftClient.getInstance().gameRenderer.getCamera();
		net.minecraft.util.math.Vec3d pos = camera.getCameraPos();
		velo$camMoved = pos.x != velo$lastX || pos.y != velo$lastY || pos.z != velo$lastZ
				|| camera.getPitch() != velo$lastXRot || camera.getYaw() != velo$lastYRot;
		velo$lastX = pos.x;
		velo$lastY = pos.y;
		velo$lastZ = pos.z;
		velo$lastXRot = camera.getPitch();
		velo$lastYRot = camera.getYaw();
		velo$frameNanos = System.nanoTime();
		net.veloclient.velo.client.modules.performance.PixelStats.frame();
		AntiFarmLagModule.beginItemFrame(velo$camMoved);
		net.veloclient.velo.client.modules.performance.StaticDisplays.beginFrame(entityRenderDispatcher);
		net.veloclient.velo.client.modules.performance.EntityOffscreen.beginFrame();
	}

	// WrapOperation (chains with other mods hooking shouldRender): a reused answer skips the call; a miss goes through
	// original, which boxes the arguments (as a Redirect this was ~3% less render-thread garbage while moving, profiled
	// 2026-11-21) - the price of not breaking another mod's Redirect/WrapOperation on the same call.
	@WrapOperation(method = "fillEntityRenderStates", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/entity/EntityRenderManager;shouldRender(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/Frustum;DDD)Z"))
	private boolean velo$reuseVisibility(net.minecraft.client.render.entity.EntityRenderManager dispatcher, net.minecraft.entity.Entity entity,
			net.minecraft.client.render.Frustum frustum, double camX, double camY, double camZ, Operation<Boolean> original) {
		// Velo static displays: a frozen text display vanilla finds visible (and its section ready - vanilla's next test)
		// is drawn from GPU text meshes, and vanilla skips it
		if (net.veloclient.velo.client.modules.performance.StaticDisplays.frozen(entity)) {
			if (!velo$visible(dispatcher, entity, frustum, camX, camY, camZ, original)) {
				return false;
			}
			net.minecraft.util.math.BlockPos pos = entity.getBlockPos();
			if (!entity.getEntityWorld().isOutOfHeightLimit(pos.getY()) && !isRenderingReady(pos)) {
				return true; // vanilla skips it at the section test
			}
			return !net.veloclient.velo.client.modules.performance.StaticDisplays.draw(entity, camX, camY, camZ);
		}
		return velo$visible(dispatcher, entity, frustum, camX, camY, camZ, original);
	}

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$visible(net.minecraft.client.render.entity.EntityRenderManager dispatcher, net.minecraft.entity.Entity entity,
			net.minecraft.client.render.Frustum frustum, double camX, double camY, double camZ, Operation<Boolean> original) {
		if ((entity instanceof net.minecraft.entity.ItemEntity || entity instanceof net.minecraft.entity.ExperienceOrbEntity)
				&& AntiFarmLagModule.itemFarm()) {
			if (AntiFarmLagModule.itemPassReused() && entity instanceof EntityVisCache reuse) {
				// the frame reuses the last full item pass: this item's answer from then (an item that wasn't there yet
				// waits for the next pass, at most 25 ms)
				return reuse.velo$visTime() == -AntiFarmLagModule.itemPassId() && reuse.velo$visResult();
			}
			double dist = entity.squaredDistanceTo(camX, camY, camZ);
			if (dist > 16) {
				// Anti Farm Lag item farms: beyond 40 blocks an item is a pixel or two - skipped; closer ones are grouped, one
				// drawn per group with a count label (AntiFarmLagModule.itemCluster).
				if (dist > 40 * 40) {
					return velo$itemAnswer(entity, false);
				}
				int stack = entity instanceof net.minecraft.entity.ItemEntity item ? item.getStack().getCount() : 1;
				boolean[] first = {false};
				AntiFarmLagModule.ItemCluster cluster = AntiFarmLagModule.itemCluster(entity.getX(), entity.getY(), entity.getZ(), dist, stack, first);
				if (!first[0] || !AntiFarmLagModule.takeItemBudget(dist)) {
					return velo$itemAnswer(entity, false);
				}
				// the drawn one gets the full check (frustum, EntityCulling's occlusion), so no label shows through walls
				boolean shown = original.call(dispatcher, entity, frustum, camX, camY, camZ);
				cluster.visible = shown;
				return velo$itemAnswer(entity, shown);
			}
		}
		// Displays the server gave no culling size (holograms): the radius test DisplayCulling would end with, done first - an
		// off-screen one never goes through the mod hooks, the renderer lookup and the view range of the long chain.
		if (PerformanceBoostModule.turbo && net.veloclient.velo.client.modules.performance.DisplayCulling.ON
				&& net.veloclient.velo.client.modules.performance.DisplayCulling.early() && entity instanceof net.minecraft.entity.decoration.DisplayEntity early
				&& !early.shouldRender() && !net.veloclient.velo.client.modules.performance.DisplayCulling.visible(early, frustum)) {
			return false;
		}
		if (!PerformanceBoostModule.turbo || velo$camMoved || !(entity instanceof EntityVisCache cache)) {
			// certainly behind / beside the camera: not visible, without the renderer lookup and the mod chain (EntityOffscreen) -
			// only where vanilla's check would run, never before a reused answer
			return !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && original.call(dispatcher, entity, frustum, camX, camY, camZ);
		}
		net.minecraft.client.render.Camera camera = net.minecraft.client.MinecraftClient.getInstance().gameRenderer.getCamera();
		float xRot = camera.getPitch();
		float yRot = camera.getYaw();
		float fov = 0f;   // the field of view (zoom) isn't in the key: the 5 ms limit covers it
		double x = entity.getX();
		double y = entity.getY();
		double z = entity.getZ();
		long now = velo$frameNanos;
		long at = cache.velo$visTime();
		if (at != 0 && now - at < EntityVisCache.MAX_AGE_NANOS && cache.velo$visMatches(camX, camY, camZ, xRot, yRot, fov, x, y, z)) {
			return cache.velo$visResult();
		}
		boolean visible = !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && original.call(dispatcher, entity, frustum, camX, camY, camZ);
		cache.velo$visStore(now, camX, camY, camZ, xRot, yRot, fov, x, y, z, visible);
		return visible;
	}
}
//?} else if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.extract.LevelExtractor.class)
public abstract class TurboEntityVisibilityMixin {

	// Once per frame: did the camera move since the last frame? Then no answer can be reused this frame, and the
	// per-entity compare + store (1.4% of every frame while moving) is skipped altogether.
	@org.spongepowered.asm.mixin.Unique
	private static double velo$lastX, velo$lastY, velo$lastZ;
	@org.spongepowered.asm.mixin.Unique
	private static float velo$lastXRot, velo$lastYRot;
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$camMoved = true;
	@org.spongepowered.asm.mixin.Unique
	private static long velo$frameNanos;

	@org.spongepowered.asm.mixin.Unique
	private static void velo$px(net.minecraft.world.entity.Entity entity, double camX, double camY, double camZ) {
		net.minecraft.world.phys.AABB b = entity.getBoundingBox();
		double ext = Math.max(b.getXsize(), Math.max(b.getYsize(), b.getZsize()));
		net.veloclient.velo.client.modules.performance.PixelStats.sample(entity.getType().toShortString(), ext, entity.distanceToSqr(camX, camY, camZ));
	}

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$itemAnswer(net.minecraft.world.entity.Entity entity, boolean shown) {
		if (entity instanceof EntityVisCache cache) {
			cache.velo$visStore(-AntiFarmLagModule.itemPassId(), 0, 0, 0, 0f, 0f, 0f, 0, 0, 0, shown);
		}
		return shown;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void velo$newItemFrame(net.minecraft.client.Camera extractCamera, net.minecraft.client.renderer.culling.Frustum extractFrustum,
			net.minecraft.client.DeltaTracker extractTracker, net.minecraft.client.renderer.state.level.LevelRenderState extractState,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
		net.minecraft.world.phys.Vec3 pos = camera.position();
		velo$camMoved = pos.x != velo$lastX || pos.y != velo$lastY || pos.z != velo$lastZ
				|| camera.xRot() != velo$lastXRot || camera.yRot() != velo$lastYRot;
		velo$lastX = pos.x;
		velo$lastY = pos.y;
		velo$lastZ = pos.z;
		velo$lastXRot = camera.xRot();
		velo$lastYRot = camera.yRot();
		velo$frameNanos = System.nanoTime();
		net.veloclient.velo.client.modules.performance.PixelStats.frame();
		AntiFarmLagModule.beginItemFrame(velo$camMoved);
		net.veloclient.velo.client.modules.performance.StaticDisplays.beginFrame();
		net.veloclient.velo.client.modules.performance.EntityOffscreen.beginFrame();
		// parked frozen displays: visibility and draw from the flat store, before the entity loop (which no longer visits them)
		net.veloclient.velo.client.modules.performance.StaticDisplays.drawParked(extractFrustum, pos.x, pos.y, pos.z);
	}

	@WrapOperation(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
	private Iterable<net.minecraft.world.entity.Entity> velo$loopEntities(net.minecraft.client.multiplayer.ClientLevel level,
			Operation<Iterable<net.minecraft.world.entity.Entity>> original) {
		return net.veloclient.velo.client.modules.performance.StaticDisplays.loopEntities(original.call(level));
	}

	// Velo static displays: a frozen display gets a kept visibility test and is drawn by Velo, not extracted.
	@org.spongepowered.asm.mixin.injection.Redirect(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z"))
	private boolean velo$staticDisplays(net.minecraft.client.renderer.extract.LevelExtractor extractor, net.minecraft.world.entity.Entity entity,
			net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ, float partialTick, long fade) {
		if (net.veloclient.velo.client.modules.performance.StaticDisplays.pre(entity, frustum, camX, camY, camZ)
				!= net.veloclient.velo.client.modules.performance.StaticDisplays.VANILLA) {
			return false;
		}
		return extractor.isEntityVisible(entity, frustum, camX, camY, camZ, partialTick, fade);
	}

	// A Redirect, not a WrapOperation: the wrap boxed the three doubles and the argument array on every miss, and with the
	// camera moving every call is a miss (~5% of the render thread's garbage at the LuckySMP spawn, 2026-12-15). Other mods'
	// WrapOperations on this call still chain on top of it; Sodium and EntityCulling hook inside shouldRender, not here.
	@org.spongepowered.asm.mixin.injection.Redirect(method = "isEntityVisible", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDF)Z"))
	private boolean velo$reuseVisibility(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher, net.minecraft.world.entity.Entity entity,
			net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ, float partialTick) {
		if (net.veloclient.velo.client.modules.performance.PixelStats.ON) {
			velo$px(entity, camX, camY, camZ);
		}
		if ((entity instanceof net.minecraft.world.entity.item.ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb)
				&& AntiFarmLagModule.itemFarm()) {
			if (AntiFarmLagModule.itemPassReused() && entity instanceof EntityVisCache reuse) {
				// the frame reuses the last full item pass: this item's answer from then (an item that wasn't there yet
				// waits for the next pass, at most 25 ms)
				return reuse.velo$visTime() == -AntiFarmLagModule.itemPassId() && reuse.velo$visResult();
			}
			double dist = entity.distanceToSqr(camX, camY, camZ);
			if (dist > 16) {
				// Anti Farm Lag item farms: beyond 40 blocks an item is a pixel or two - skipped; closer ones are grouped, one
				// drawn per group with a count label (AntiFarmLagModule.itemCluster).
				if (dist > 40 * 40) {
					return velo$itemAnswer(entity, false);
				}
				int stack = entity instanceof net.minecraft.world.entity.item.ItemEntity item ? item.getItem().getCount() : 1;
				boolean[] first = {false};
				AntiFarmLagModule.ItemCluster cluster = AntiFarmLagModule.itemCluster(entity.getX(), entity.getY(), entity.getZ(), dist, stack, first);
				if (!first[0] || !AntiFarmLagModule.takeItemBudget(dist)) {
					return velo$itemAnswer(entity, false);
				}
				// the drawn one gets the full check (frustum, EntityCulling's occlusion), so no label shows through walls
				boolean shown = dispatcher.shouldRender(entity, frustum, camX, camY, camZ, partialTick);
				cluster.visible = shown;
				return velo$itemAnswer(entity, shown);
			}
		}
		// Displays the server gave no culling size (holograms): the radius test DisplayCulling would end with, done first - an
		// off-screen one never goes through the mod hooks, the renderer lookup and the view range of the long chain.
		if (PerformanceBoostModule.turbo && net.veloclient.velo.client.modules.performance.DisplayCulling.ON
				&& net.veloclient.velo.client.modules.performance.DisplayCulling.early() && entity instanceof net.minecraft.world.entity.Display early
				&& !early.affectedByCulling() && !net.veloclient.velo.client.modules.performance.DisplayCulling.visible(early, frustum)) {
			return false;
		}
		if (!PerformanceBoostModule.turbo || velo$camMoved || !(entity instanceof EntityVisCache cache)) {
			// certainly behind / beside the camera: not visible, without the renderer lookup and the mod chain (EntityOffscreen) -
			// only where vanilla's check would run, never before a reused answer
			return !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && dispatcher.shouldRender(entity, frustum, camX, camY, camZ, partialTick);
		}
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
		float xRot = camera.xRot();
		float yRot = camera.yRot();
		float fov = 0f;   // the field of view (zoom) isn't in the key: the 5 ms limit covers it
		double x = entity.getX();
		double y = entity.getY();
		double z = entity.getZ();
		long now = velo$frameNanos;
		long at = cache.velo$visTime();
		if (at != 0 && now - at < EntityVisCache.MAX_AGE_NANOS && cache.velo$visMatches(camX, camY, camZ, xRot, yRot, fov, x, y, z)) {
			return cache.velo$visResult();
		}
		boolean visible = !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && dispatcher.shouldRender(entity, frustum, camX, camY, camZ, partialTick);
		cache.velo$visStore(now, camX, camY, camZ, xRot, yRot, fov, x, y, z, visible);
		return visible;
	}
}
*///?} else if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.extract.LevelExtractor.class)
public abstract class TurboEntityVisibilityMixin {

	// Once per frame: did the camera move since the last frame? Then no answer can be reused this frame, and the
	// per-entity compare + store (1.4% of every frame while moving) is skipped altogether.
	@org.spongepowered.asm.mixin.Unique
	private static double velo$lastX, velo$lastY, velo$lastZ;
	@org.spongepowered.asm.mixin.Unique
	private static float velo$lastXRot, velo$lastYRot;
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$camMoved = true;
	@org.spongepowered.asm.mixin.Unique
	private static long velo$frameNanos;

	@org.spongepowered.asm.mixin.Unique
	private static void velo$px(net.minecraft.world.entity.Entity entity, double camX, double camY, double camZ) {
		net.minecraft.world.phys.AABB b = entity.getBoundingBox();
		double ext = Math.max(b.getXsize(), Math.max(b.getYsize(), b.getZsize()));
		net.veloclient.velo.client.modules.performance.PixelStats.sample(entity.getType().toShortString(), ext, entity.distanceToSqr(camX, camY, camZ));
	}

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$itemAnswer(net.minecraft.world.entity.Entity entity, boolean shown) {
		if (entity instanceof EntityVisCache cache) {
			cache.velo$visStore(-AntiFarmLagModule.itemPassId(), 0, 0, 0, 0f, 0f, 0f, 0, 0, 0, shown);
		}
		return shown;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void velo$newItemFrame(net.minecraft.client.Camera extractCamera, net.minecraft.client.renderer.culling.Frustum extractFrustum,
			net.minecraft.client.DeltaTracker extractTracker, net.minecraft.client.renderer.state.level.LevelRenderState extractState,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
		net.minecraft.world.phys.Vec3 pos = camera.position();
		velo$camMoved = pos.x != velo$lastX || pos.y != velo$lastY || pos.z != velo$lastZ
				|| camera.xRot() != velo$lastXRot || camera.yRot() != velo$lastYRot;
		velo$lastX = pos.x;
		velo$lastY = pos.y;
		velo$lastZ = pos.z;
		velo$lastXRot = camera.xRot();
		velo$lastYRot = camera.yRot();
		velo$frameNanos = System.nanoTime();
		net.veloclient.velo.client.modules.performance.PixelStats.frame();
		AntiFarmLagModule.beginItemFrame(velo$camMoved);
		net.veloclient.velo.client.modules.performance.StaticDisplays.beginFrame();
		net.veloclient.velo.client.modules.performance.EntityOffscreen.beginFrame();
		// parked frozen displays: visibility and draw from the flat store, before the entity loop (which no longer visits them)
		net.veloclient.velo.client.modules.performance.StaticDisplays.drawParked(extractFrustum, pos.x, pos.y, pos.z);
	}

	@WrapOperation(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
	private Iterable<net.minecraft.world.entity.Entity> velo$loopEntities(net.minecraft.client.multiplayer.ClientLevel level,
			Operation<Iterable<net.minecraft.world.entity.Entity>> original) {
		return net.veloclient.velo.client.modules.performance.StaticDisplays.loopEntities(original.call(level));
	}

	// Velo static displays: a frozen display gets a kept visibility test and is drawn by Velo, not extracted.
	@org.spongepowered.asm.mixin.injection.Redirect(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
	private boolean velo$staticDisplays(net.minecraft.client.renderer.extract.LevelExtractor extractor, net.minecraft.world.entity.Entity entity,
			net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ) {
		if (net.veloclient.velo.client.modules.performance.StaticDisplays.pre(entity, frustum, camX, camY, camZ)
				!= net.veloclient.velo.client.modules.performance.StaticDisplays.VANILLA) {
			return false;
		}
		return extractor.isEntityVisible(entity, frustum, camX, camY, camZ);
	}

	// A Redirect, not a WrapOperation: the wrap boxed the three doubles and the argument array on every miss, and with the
	// camera moving every call is a miss (~5% of the render thread's garbage at the LuckySMP spawn, 2026-12-15). Other mods'
	// WrapOperations on this call still chain on top of it; Sodium and EntityCulling hook inside shouldRender, not here.
	@org.spongepowered.asm.mixin.injection.Redirect(method = "isEntityVisible", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
	private boolean velo$reuseVisibility(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher, net.minecraft.world.entity.Entity entity,
			net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ) {
		if (net.veloclient.velo.client.modules.performance.PixelStats.ON) {
			velo$px(entity, camX, camY, camZ);
		}
		if ((entity instanceof net.minecraft.world.entity.item.ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb)
				&& AntiFarmLagModule.itemFarm()) {
			if (AntiFarmLagModule.itemPassReused() && entity instanceof EntityVisCache reuse) {
				// the frame reuses the last full item pass: this item's answer from then (an item that wasn't there yet
				// waits for the next pass, at most 25 ms)
				return reuse.velo$visTime() == -AntiFarmLagModule.itemPassId() && reuse.velo$visResult();
			}
			double dist = entity.distanceToSqr(camX, camY, camZ);
			if (dist > 16) {
				// Anti Farm Lag item farms: beyond 40 blocks an item is a pixel or two - skipped; closer ones are grouped, one
				// drawn per group with a count label (AntiFarmLagModule.itemCluster).
				if (dist > 40 * 40) {
					return velo$itemAnswer(entity, false);
				}
				int stack = entity instanceof net.minecraft.world.entity.item.ItemEntity item ? item.getItem().getCount() : 1;
				boolean[] first = {false};
				AntiFarmLagModule.ItemCluster cluster = AntiFarmLagModule.itemCluster(entity.getX(), entity.getY(), entity.getZ(), dist, stack, first);
				if (!first[0] || !AntiFarmLagModule.takeItemBudget(dist)) {
					return velo$itemAnswer(entity, false);
				}
				// the drawn one gets the full check (frustum, EntityCulling's occlusion), so no label shows through walls
				boolean shown = dispatcher.shouldRender(entity, frustum, camX, camY, camZ);
				cluster.visible = shown;
				return velo$itemAnswer(entity, shown);
			}
		}
		// Displays the server gave no culling size (holograms): the radius test DisplayCulling would end with, done first - an
		// off-screen one never goes through the mod hooks, the renderer lookup and the view range of the long chain.
		if (PerformanceBoostModule.turbo && net.veloclient.velo.client.modules.performance.DisplayCulling.ON
				&& net.veloclient.velo.client.modules.performance.DisplayCulling.early() && entity instanceof net.minecraft.world.entity.Display early
				&& !early.affectedByCulling() && !net.veloclient.velo.client.modules.performance.DisplayCulling.visible(early, frustum)) {
			return false;
		}
		if (!PerformanceBoostModule.turbo || velo$camMoved || !(entity instanceof EntityVisCache cache)) {
			// certainly behind / beside the camera: not visible, without the renderer lookup and the mod chain (EntityOffscreen) -
			// only where vanilla's check would run, never before a reused answer
			return !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && dispatcher.shouldRender(entity, frustum, camX, camY, camZ);
		}
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera();
		float xRot = camera.xRot();
		float yRot = camera.yRot();
		float fov = 0f;   // the field of view (zoom) isn't in the key: the 5 ms limit covers it
		double x = entity.getX();
		double y = entity.getY();
		double z = entity.getZ();
		long now = velo$frameNanos;
		long at = cache.velo$visTime();
		if (at != 0 && now - at < EntityVisCache.MAX_AGE_NANOS && cache.velo$visMatches(camX, camY, camZ, xRot, yRot, fov, x, y, z)) {
			return cache.velo$visResult();
		}
		boolean visible = !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && dispatcher.shouldRender(entity, frustum, camX, camY, camZ);
		cache.velo$visStore(now, camX, camY, camZ, xRot, yRot, fov, x, y, z, visible);
		return visible;
	}
}
*///?} else if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.LevelRenderer.class)
public abstract class TurboEntityVisibilityMixin {

	// Once per frame: did the camera move since the last frame? Then no answer can be reused this frame, and the
	// per-entity compare + store (1.4% of every frame while moving) is skipped altogether.
	@org.spongepowered.asm.mixin.Unique
	private static double velo$lastX, velo$lastY, velo$lastZ;
	@org.spongepowered.asm.mixin.Unique
	private static float velo$lastXRot, velo$lastYRot;
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$camMoved = true;
	@org.spongepowered.asm.mixin.Unique
	private static long velo$frameNanos;

	@org.spongepowered.asm.mixin.Unique
	private static void velo$px(net.minecraft.world.entity.Entity entity, double camX, double camY, double camZ) {
		net.minecraft.world.phys.AABB b = entity.getBoundingBox();
		double ext = Math.max(b.getXsize(), Math.max(b.getYsize(), b.getZsize()));
		net.veloclient.velo.client.modules.performance.PixelStats.sample(entity.getType().toShortString(), ext, entity.distanceToSqr(camX, camY, camZ));
	}

	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$itemAnswer(net.minecraft.world.entity.Entity entity, boolean shown) {
		if (entity instanceof EntityVisCache cache) {
			cache.velo$visStore(-AntiFarmLagModule.itemPassId(), 0, 0, 0, 0f, 0f, 0f, 0, 0, 0, shown);
		}
		return shown;
	}

	// 26.1: the extraction still lives in LevelRenderer and gets the camera passed in
	@org.spongepowered.asm.mixin.injection.Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void velo$newItemFrame(net.minecraft.client.Camera camera, net.minecraft.client.renderer.culling.Frustum frustum,
			net.minecraft.client.DeltaTracker deltaTracker, net.minecraft.client.renderer.state.level.LevelRenderState levelState,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		net.minecraft.world.phys.Vec3 pos = camera.position();
		velo$camMoved = pos.x != velo$lastX || pos.y != velo$lastY || pos.z != velo$lastZ
				|| camera.xRot() != velo$lastXRot || camera.yRot() != velo$lastYRot;
		velo$lastX = pos.x;
		velo$lastY = pos.y;
		velo$lastZ = pos.z;
		velo$lastXRot = camera.xRot();
		velo$lastYRot = camera.yRot();
		velo$frameNanos = System.nanoTime();
		net.veloclient.velo.client.modules.performance.PixelStats.frame();
		AntiFarmLagModule.beginItemFrame(velo$camMoved);
		net.veloclient.velo.client.modules.performance.EntityOffscreen.beginFrame();
	}

	// WrapOperation (chains with other mods hooking shouldRender): a reused answer skips the call; a miss goes through
	// original, which boxes the arguments (as a Redirect this was ~3% less render-thread garbage while moving, profiled
	// 2026-11-21) - the price of not breaking another mod's Redirect/WrapOperation on the same call.
	@WrapOperation(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
	private boolean velo$reuseVisibility(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher, net.minecraft.world.entity.Entity entity,
			net.minecraft.client.renderer.culling.Frustum frustum, double camX, double camY, double camZ, Operation<Boolean> original) {
		if (net.veloclient.velo.client.modules.performance.PixelStats.ON) {
			velo$px(entity, camX, camY, camZ);
		}
		if ((entity instanceof net.minecraft.world.entity.item.ItemEntity || entity instanceof net.minecraft.world.entity.ExperienceOrb)
				&& AntiFarmLagModule.itemFarm()) {
			if (AntiFarmLagModule.itemPassReused() && entity instanceof EntityVisCache reuse) {
				// the frame reuses the last full item pass: this item's answer from then (an item that wasn't there yet
				// waits for the next pass, at most 25 ms)
				return reuse.velo$visTime() == -AntiFarmLagModule.itemPassId() && reuse.velo$visResult();
			}
			double dist = entity.distanceToSqr(camX, camY, camZ);
			if (dist > 16) {
				// Anti Farm Lag item farms: beyond 40 blocks an item is a pixel or two - skipped; closer ones are grouped, one
				// drawn per group with a count label (AntiFarmLagModule.itemCluster).
				if (dist > 40 * 40) {
					return velo$itemAnswer(entity, false);
				}
				int stack = entity instanceof net.minecraft.world.entity.item.ItemEntity item ? item.getItem().getCount() : 1;
				boolean[] first = {false};
				AntiFarmLagModule.ItemCluster cluster = AntiFarmLagModule.itemCluster(entity.getX(), entity.getY(), entity.getZ(), dist, stack, first);
				if (!first[0] || !AntiFarmLagModule.takeItemBudget(dist)) {
					return velo$itemAnswer(entity, false);
				}
				// the drawn one gets the full check (frustum, EntityCulling's occlusion), so no label shows through walls
				boolean shown = original.call(dispatcher, entity, frustum, camX, camY, camZ);
				cluster.visible = shown;
				return velo$itemAnswer(entity, shown);
			}
		}
		// Displays the server gave no culling size (holograms): the radius test DisplayCulling would end with, done first - an
		// off-screen one never goes through the mod hooks, the renderer lookup and the view range of the long chain.
		if (PerformanceBoostModule.turbo && net.veloclient.velo.client.modules.performance.DisplayCulling.ON
				&& net.veloclient.velo.client.modules.performance.DisplayCulling.early() && entity instanceof net.minecraft.world.entity.Display early
				&& !early.affectedByCulling() && !net.veloclient.velo.client.modules.performance.DisplayCulling.visible(early, frustum)) {
			return false;
		}
		if (!PerformanceBoostModule.turbo || velo$camMoved || !(entity instanceof EntityVisCache cache)) {
			// certainly behind / beside the camera: not visible, without the renderer lookup and the mod chain (EntityOffscreen) -
			// only where vanilla's check would run, never before a reused answer
			return !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && original.call(dispatcher, entity, frustum, camX, camY, camZ);
		}
		net.minecraft.client.Camera camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera();
		float xRot = camera.xRot();
		float yRot = camera.yRot();
		float fov = 0f;   // the field of view (zoom) isn't in the key: the 5 ms limit covers it
		double x = entity.getX();
		double y = entity.getY();
		double z = entity.getZ();
		long now = velo$frameNanos;
		long at = cache.velo$visTime();
		if (at != 0 && now - at < EntityVisCache.MAX_AGE_NANOS && cache.velo$visMatches(camX, camY, camZ, xRot, yRot, fov, x, y, z)) {
			return cache.velo$visResult();
		}
		boolean visible = !net.veloclient.velo.client.modules.performance.EntityOffscreen.certainlyOffscreen(entity, frustum) && original.call(dispatcher, entity, frustum, camX, camY, camZ);
		cache.velo$visStore(now, camX, camY, camZ, xRot, yRot, fov, x, y, z, visible);
		return visible;
	}
}
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboEntityVisibilityMixin {
	// Vulkan-era versions only (VeloMixinPlugin skips TurboEntity* elsewhere).
}
*///?}

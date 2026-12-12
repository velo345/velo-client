package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.veloclient.velo.client.modules.performance.ParallelExtract;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo - multi-core entity extraction (26.x), see {@link net.veloclient.velo.client.modules.performance.ParallelExtract}.
 * The render thread keeps walking the entity list (visibility and every write stay where vanilla has them); for an eligible
 * mob only its {@code extractEntity} call is deferred: a placeholder goes into the list at that index and is replaced by
 * the real state after the loop, so the list order is exactly vanilla's. 26.2+ own the loop in LevelExtractor, 26.1 in
 * LevelRenderer (which also ORs the glowing flag right after each add - redone after the states are in).
 * Off: {@code -Dvelo.noParallelExtract=true} or Performance Boost (Multi-Core Entity Prep).
 */
//? if >=26.2 {
/*@Mixin(value = net.minecraft.client.renderer.extract.LevelExtractor.class, priority = 900)
*///?} else if >=26.1 {
/*@Mixin(value = net.minecraft.client.renderer.LevelRenderer.class, priority = 900)
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
//?}
public abstract class ParallelEntityExtractMixin {
	//? if <26.1 {
	// 1.21.x has no extract/draw split: only the dev allocation meter hooks the frame here
	@org.spongepowered.asm.mixin.injection.Inject(method = "render(Z)V", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 0)
	private void velo$allocMeter(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if (net.veloclient.velo.client.devtools.AllocMeter.PERIOD_MS > 0) {
			net.veloclient.velo.client.devtools.AllocMeter.frame();
		}
	}
	//?}
	//? if >=26.1 {
	/*@Unique
	private static final EntityRenderState VELO$PLACEHOLDER = new EntityRenderState();
	@Unique
	private static boolean velo$checked;
	@Unique
	private ParallelExtract.Extractor velo$extractor;
	@Unique
	private LevelRenderState velo$output;

	@Shadow
	private EntityRenderState extractEntity(Entity entity, float partialTickTime) {
		throw new AssertionError();
	}

	@Inject(method = "extractVisibleEntities", at = @At("HEAD"), require = 0)
	private void velo$beginEntities(net.minecraft.client.Camera camera, net.minecraft.client.renderer.culling.Frustum frustum,
			net.minecraft.client.DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
		if (!velo$checked) {
			velo$checked = true;
			// the shared classes every deferred extraction runs through: an unknown mixin there keeps this off
			ParallelExtract.checkSharedPath(net.minecraft.client.renderer.entity.EntityRenderDispatcher.class, EntityRenderer.class,
					net.minecraft.client.renderer.entity.LivingEntityRenderer.class, net.minecraft.client.renderer.item.ItemModelResolver.class,
					net.minecraft.client.renderer.item.ItemStackRenderState.class);
		}
		net.veloclient.velo.client.devtools.AllocMeter.frame();
		if (velo$extractor == null) {
			velo$extractor = (entity, partialTick) -> this.extractEntity((Entity) entity, partialTick);
		}
		velo$output = output;
		net.veloclient.velo.client.modules.performance.EntityReplay.beginFrame();
		net.veloclient.velo.client.modules.performance.TemporalLod.idsBy(e -> ((Entity) e).getId());
		ParallelExtract.begin(output.entityRenderStates, velo$extractor, VELO$PLACEHOLDER);
	}

	// null = not deferred: the caller extracts it here and now
	@Unique
	private EntityRenderState velo$deferred(Entity entity, float partialTick) {
		// the camera player (F5) stays inline: its own name tag, skin and first-person state are render-thread business
		if (ParallelExtract.deferring() && !(entity instanceof net.minecraft.client.player.LocalPlayer)) {
			EntityRenderer<?, ?> renderer = net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
			if (renderer != null && ParallelExtract.eligible(renderer.getClass(), entity.getClass())
					&& (!(entity instanceof net.minecraft.client.player.AbstractClientPlayer player) || velo$plainSkin(player))) {
				// far away and extracted a few milliseconds ago: that state again (TemporalLod)
				if (net.veloclient.velo.client.modules.performance.TemporalLod.active()) {
					net.minecraft.world.entity.Entity cam = net.minecraft.client.Minecraft.getInstance().getCameraEntity();
					if (cam != null) {
						Object again = net.veloclient.velo.client.modules.performance.TemporalLod.reuse(entity.getId(), entity.distanceToSqr(cam));
						if (again != null) {
							return (EntityRenderState) again;
						}
					}
				}
				return (EntityRenderState) ParallelExtract.defer(entity, partialTick, velo$output.entityRenderStates.size());
			}
		}
		return null;
	}

	// A player's skin lookup goes through LocalPlayerSkinCapeMixin: with a Velo cloak (cloak art, Wavey Capes slot) or an
	// elytra worn (elytra art re-made from the cloak) it may register textures - render thread only. Plain skins are lookups.
	@Unique
	private static boolean velo$plainSkin(net.minecraft.client.player.AbstractClientPlayer player) {
		if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.ELYTRA)) {
			return false;
		}
		String cape = net.veloclient.velo.client.network.VeloUserRegistry.capeIdFor(player.getUUID(), player.getGameProfile().name());
		return cape == null || cape.isBlank();
	}
	*///?}

	//? if >=26.2 {
	/*// A Redirect, not a WrapOperation: calling a wrapped operation packs the arguments into new objects for every entity
	// every frame, even with this feature off (4 % of all garbage on a spawn, 2026-12-09). Another mod's WrapOperation on
	// the call still chains around it; against another mod's Redirect this one gives way (priority 900).
	@Redirect(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState velo$deferExtract(net.minecraft.client.renderer.extract.LevelExtractor self, Entity entity, float partialTick) {
		// an idle entity's state kept from earlier in this tick (EntityReplay)
		Object again = net.veloclient.velo.client.modules.performance.EntityReplay.reuse(entity, partialTick);
		if (again != null) {
			if (net.veloclient.velo.client.modules.performance.EntityReplay.CHECK) {
				net.veloclient.velo.client.modules.performance.EntityReplay.check(again, this.extractEntity(entity, partialTick));
			}
			return (EntityRenderState) again;
		}
		EntityRenderState later = velo$deferred(entity, partialTick);
		if (later != null) {
			return later;
		}
		EntityRenderState state = this.extractEntity(entity, partialTick);
		if (net.veloclient.velo.client.modules.performance.EntityReplay.active() && entity instanceof net.minecraft.world.entity.LivingEntity
				&& !(entity instanceof net.minecraft.client.player.LocalPlayer)) {
			EntityRenderer<?, ?> renderer = net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
			net.veloclient.velo.client.modules.performance.EntityReplay.extracted(entity, partialTick, state,
					net.veloclient.velo.client.modules.performance.EntityReplay.eligibleRenderer(renderer));
		}
		return state;
	}

	@Inject(method = "extractVisibleEntities", at = @At("RETURN"), require = 0)
	private void velo$finishEntities(net.minecraft.client.Camera camera, net.minecraft.client.renderer.culling.Frustum frustum,
			net.minecraft.client.DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
		velo$output = null;
		ParallelExtract.finish();
	}
	*///?} else if >=26.1 {
	/*@Shadow
	private boolean shouldShowEntityOutlines() {
		throw new AssertionError();
	}

	@Redirect(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState velo$deferExtract(net.minecraft.client.renderer.LevelRenderer self, Entity entity, float partialTick) {
		EntityRenderState later = velo$deferred(entity, partialTick);
		return later != null ? later : this.extractEntity(entity, partialTick);
	}

	@Inject(method = "extractVisibleEntities", at = @At("RETURN"), require = 0)
	private void velo$finishEntities(net.minecraft.client.Camera camera, net.minecraft.client.renderer.culling.Frustum frustum,
			net.minecraft.client.DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
		velo$output = null;
		if (ParallelExtract.deferring()) {
			ParallelExtract.finish();
			// 26.1 read appearsGlowing() from each state right after adding it - the placeholder said no
			if (!output.haveGlowingEntities && this.shouldShowEntityOutlines()) {
				for (int i = 0, n = output.entityRenderStates.size(); i < n; i++) {
					if (output.entityRenderStates.get(i).appearsGlowing()) {
						output.haveGlowingEntities = true;
						break;
					}
				}
			}
		}
	}
	*///?}
}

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
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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
		ParallelExtract.begin(output.entityRenderStates, velo$extractor, VELO$PLACEHOLDER);
	}

	@Unique
	private EntityRenderState velo$deferOrExtract(Object self, Entity entity, float partialTick, Operation<EntityRenderState> original) {
		// the camera player (F5) stays inline: its own name tag, skin and first-person state are render-thread business
		if (ParallelExtract.deferring() && !(entity instanceof net.minecraft.client.player.LocalPlayer)) {
			EntityRenderer<?, ?> renderer = net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
			if (renderer != null && ParallelExtract.eligible(renderer.getClass(), entity.getClass())
					&& (!(entity instanceof net.minecraft.client.player.AbstractClientPlayer player) || velo$plainSkin(player))) {
				return (EntityRenderState) ParallelExtract.defer(entity, partialTick, velo$output.entityRenderStates.size());
			}
		}
		return original.call(self, entity, partialTick);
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
	/*// WrapOperation (chains with other mods hooking the same call): eligible mobs are deferred, every other entity goes
	// through original (and so through any other mod's wrap). Deferred ones run the plain extractEntity on a worker.
	@WrapOperation(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState velo$deferExtract(net.minecraft.client.renderer.extract.LevelExtractor self, Entity entity, float partialTick,
			Operation<EntityRenderState> original) {
		return velo$deferOrExtract(self, entity, partialTick, original);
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

	@WrapOperation(method = "extractVisibleEntities", require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState velo$deferExtract(net.minecraft.client.renderer.LevelRenderer self, Entity entity, float partialTick,
			Operation<EntityRenderState> original) {
		return velo$deferOrExtract(self, entity, partialTick, original);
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

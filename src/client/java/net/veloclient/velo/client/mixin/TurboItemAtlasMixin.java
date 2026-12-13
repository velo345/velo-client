package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.render.DynamicAtlasAllocator;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.veloclient.velo.client.modules.performance.GuiAnimThrottle;
import net.veloclient.velo.client.util.ItemAtlasPersist;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import java.util.HashMap;
*///?}

/**
 * Animated GUI items (enchant glint, clock, compass) get a new atlas slot EVERY frame in vanilla and are drawn into it
 * again: with an enchanted hotbar or an open inventory that is a render pass per item per frame (GuiItemAtlas.drawToSlot,
 * ~2.7% of the render thread in the 2026-12-13 crystal profile). Here the slot of an animated item is kept while the item
 * is still asked for each frame, and its picture is redrawn only every {@link GuiAnimThrottle#ITEM_NS}. Slots nobody asked
 * for in a frame are freed at its end like vanilla's. ImmediatelyFast's atlas subclass wipes its whole texture at the end of
 * every frame - TurboItemAtlasEndMixin skips that while slots are kept.
 */
//? if >=26.1 {
/*@Mixin(GuiItemAtlas.class)
public abstract class TurboItemAtlasMixin implements ItemAtlasPersist {

	@Shadow @Final private DynamicAtlasAllocator<Object> allocator;
	@Shadow @Final private int textureSize;
	@Shadow @Final private int slotTextureSize;

	// animated item identity -> frame number it was last asked for
	@Unique private final HashMap<Object, Integer> velo$kept = new HashMap<>();
	@Unique private int velo$frame;
	@Unique private long[] velo$drawn;
	@Unique private boolean velo$cur;

	@WrapMethod(method = "getOrUpdate")
	private GuiItemAtlas.SlotView velo$keepAnimated(TrackingItemStackRenderState item, Operation<GuiItemAtlas.SlotView> original) {
		this.velo$cur = false;
		try {
			return original.call(item);
		} finally {
			this.velo$cur = false;
		}
	}

	// "not animated" for the allocator: its slot is not thrown away at the end of the frame
	@WrapOperation(method = "getOrUpdate", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/TrackingItemStackRenderState;isAnimated()Z"))
	private boolean velo$persist(TrackingItemStackRenderState item, Operation<Boolean> original) {
		boolean animated = original.call(item);
		if (!GuiAnimThrottle.ITEM_ON || !animated) {
			return animated;
		}
		this.velo$cur = true;
		this.velo$kept.put(item.getModelIdentity(), this.velo$frame);
		return false;
	}

	// a kept slot is redrawn (as "stale") only when its picture is older than the interval
	@WrapOperation(method = "getOrUpdate", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/render/DynamicAtlasAllocator$Slot;state()Lnet/minecraft/client/gui/render/DynamicAtlasAllocator$SlotState;"))
	private DynamicAtlasAllocator.SlotState velo$due(DynamicAtlasAllocator.Slot slot, Operation<DynamicAtlasAllocator.SlotState> original) {
		DynamicAtlasAllocator.SlotState state = original.call(slot);
		if (!this.velo$cur || this.slotTextureSize <= 0) {
			return state;
		}
		int per = this.textureSize / this.slotTextureSize;
		long[] drawn = this.velo$drawn;
		if (drawn == null || drawn.length != per * per) {
			drawn = this.velo$drawn = new long[per * per];
		}
		int index = slot.y() * per + slot.x();
		if (index < 0 || index >= drawn.length) {
			return state;
		}
		long now = System.nanoTime();
		if (state == DynamicAtlasAllocator.SlotState.READY && now - drawn[index] >= GuiAnimThrottle.ITEM_NS) {
			state = DynamicAtlasAllocator.SlotState.STALE;
		}
		if (state != DynamicAtlasAllocator.SlotState.READY) {
			drawn[index] = now;
		}
		return state;
	}

	@WrapMethod(method = "endFrame")
	private void velo$endFrame(Operation<Void> original) {
		if (this.velo$kept.isEmpty()) {
			original.call();
			return;
		}
		this.velo$endFramePersist();
	}

	@Override
	public boolean velo$persisting() {
		return !this.velo$kept.isEmpty();
	}

	@Override
	public void velo$endFramePersist() {
		var it = this.velo$kept.entrySet().iterator();
		while (it.hasNext()) {
			var entry = it.next();
			if (entry.getValue() != this.velo$frame) {
				// not asked for this frame: let the allocator drop its slot with the other discarded ones
				this.allocator.getOrAllocate(entry.getKey(), true);
				it.remove();
			}
		}
		this.velo$frame++;
		this.allocator.endFrame();
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboItemAtlasMixin {
	// 26.1+ only (VeloMixinPlugin skips it elsewhere).
}
//?}

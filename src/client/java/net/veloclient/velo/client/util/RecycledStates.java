package net.veloclient.velo.client.util;

/**
 * Velo Turbo (26.1+): the render states of display entities, recycled. Vanilla makes a new state (and for block displays a
 * new block model state with its lists) for every entity every frame; a server spawn holds hundreds of block, text and
 * item displays, so that was an eighth of all garbage there. Every field of these three states is written again on each
 * extraction (checked against 26.2's bytecode), so an old one can simply be filled again.
 *
 * <p>Each display keeps two, used on alternate frames: what a frame handed to the render queue is not touched before the
 * frame after next. A second extraction in the same frame gets a fresh one, as do other renderers, other threads and
 * anyone running a mod that hangs its own data on render states. Off with {@code -Dvelo.noStatePool=true}.
 */
//? if >=26.1 {
/*public final class RecycledStates {

	// On the display entity.
	public interface Slots {
		Object velo$state(int slot);

		int velo$stamp(int slot);

		void velo$keep(int slot, Object state, int stamp);
	}

	private static final boolean AB = PerfAB.listed("statepool");
	private static final boolean OFF = Boolean.getBoolean("velo.noStatePool")
			|| net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("entity_texture_features")
			|| net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("entity_model_features");

	private RecycledStates() {
	}

	public static net.minecraft.client.renderer.entity.state.EntityRenderState take(
			net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer, net.minecraft.world.entity.Entity entity) {
		int frame = PosePool.frame();
		if (OFF || AB && PerfAB.offPhase || frame < 0 || !(entity instanceof Slots slots) || !plain(renderer.getClass())) {
			return renderer.createRenderState();
		}
		int slot = frame & 1;
		Object kept = slots.velo$state(slot);
		if (kept != null && slots.velo$stamp(slot) != frame) {
			slots.velo$keep(slot, kept, frame);
			return (net.minecraft.client.renderer.entity.state.EntityRenderState) kept;
		}
		net.minecraft.client.renderer.entity.state.EntityRenderState fresh = renderer.createRenderState();
		if (kept == null) {
			slots.velo$keep(slot, fresh, frame);
		}
		return fresh;
	}

	// vanilla's own three: a subclass or another mod's renderer may leave fields unset
	private static final java.util.Map<Class<?>, Boolean> PLAIN = new java.util.concurrent.ConcurrentHashMap<>();

	private static boolean plain(Class<?> renderer) {
		// by name: a build rule rewrites one of the three class names
		Boolean known = PLAIN.get(renderer);
		if (known == null) {
			known = renderer.getName().startsWith("net.minecraft.client.renderer.entity.DisplayRenderer$");
			PLAIN.put(renderer, known);
		}
		return known;
	}
}
*///?} else {
public final class RecycledStates {

	private RecycledStates() {
	}
}
//?}

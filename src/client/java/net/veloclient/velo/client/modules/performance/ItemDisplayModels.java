package net.veloclient.velo.client.modules.performance;

/** What each recycled item display state was last resolved for - see TurboItemDisplayModelMixin. 26.2. */
//? if >=26.2 && <26.3 {
/*public final class ItemDisplayModels {
	private static final boolean OFF = Boolean.getBoolean("velo.noItemDisplayKeep");
	private static final long MAX_AGE_NANOS = 500_000_000L;

	private record Resolved(Object stack, Object context, Object entity, long nanos) {
	}

	// keyed by the state object (identity: ItemStackRenderState has no equals); weak - states vanilla made fresh go away
	private static final java.util.WeakHashMap<Object, Resolved> RESOLVED = new java.util.WeakHashMap<>();

	private ItemDisplayModels() {
	}

	public static boolean kept(net.minecraft.client.renderer.item.ItemStackRenderState out, Object stack, Object context, Object entity) {
		if (OFF || !PerformanceBoostModule.turbo) {
			return false;
		}
		Resolved r = RESOLVED.get(out);
		return r != null && r.stack == stack && r.context == context && r.entity == entity && !out.isAnimated()
				&& System.nanoTime() - r.nanos < MAX_AGE_NANOS;
	}

	public static void resolved(net.minecraft.client.renderer.item.ItemStackRenderState out, Object stack, Object context, Object entity) {
		if (OFF || !PerformanceBoostModule.turbo) {
			return;
		}
		RESOLVED.put(out, new Resolved(stack, context, entity, System.nanoTime()));
	}
}
*///?} else {
public final class ItemDisplayModels {
	private ItemDisplayModels() {
	}
}
//?}

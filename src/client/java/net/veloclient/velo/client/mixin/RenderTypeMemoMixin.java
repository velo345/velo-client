package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Velo Turbo - no key objects for render type lookups (26.x). Vanilla's render type getters ({@code entityCutout},
 * {@code armorCutoutNoCull}, {@code text}...) are memoized functions keyed by a fresh {@code Pair} (+ its hash array)
 * per call - every model part, armour piece and text run asks again every frame (~1-2% of the render thread's garbage
 * in a crowd, profiled 2026-12-01). In front of that sits a small identity table: same function and the very same
 * argument objects give the very same render type the memo would return. Misses (and every other thread) go to vanilla.
 * Off with {@code -Dvelo.noRenderTypeMemo=true}.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.rendertype.RenderTypes.class)
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
//?}
public abstract class RenderTypeMemoMixin {
	//? if >=26.1 {
	/*@org.spongepowered.asm.mixin.Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noRenderTypeMemo");
	@org.spongepowered.asm.mixin.Unique
	private static final int VELO$SIZE = 512;
	@org.spongepowered.asm.mixin.Unique
	private static final Object[] VELO$FN = new Object[VELO$SIZE];
	@org.spongepowered.asm.mixin.Unique
	private static final Object[] VELO$A = new Object[VELO$SIZE];
	@org.spongepowered.asm.mixin.Unique
	private static final Object[] VELO$B = new Object[VELO$SIZE];
	@org.spongepowered.asm.mixin.Unique
	private static final Object[] VELO$VALUE = new Object[VELO$SIZE];
	@org.spongepowered.asm.mixin.Unique
	private static volatile Thread velo$owner;

	@org.spongepowered.asm.mixin.injection.Redirect(method = {"entityCutout", "entityCutoutCull", "entityCutoutZOffset", "entitySolid",
			"entityTranslucent", "entityTranslucentEmissive", "armorCutoutNoCull", "entityShadow", "eyes", "outline",
			"itemCutout", "itemTranslucent", "entityCutoutDissolve", "entitySolidZOffsetForward"}, require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ljava/util/function/BiFunction;apply(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object velo$memo2(java.util.function.BiFunction<Object, Object, Object> fn, Object a, Object b) {
		if (!VELO$ON || !velo$mine()) {
			return fn.apply(a, b);
		}
		int i = (System.identityHashCode(fn) * 31 + System.identityHashCode(a) * 17 + System.identityHashCode(b)) & (VELO$SIZE - 1);
		if (VELO$FN[i] == fn && VELO$A[i] == a && VELO$B[i] == b) {
			return VELO$VALUE[i];
		}
		Object value = fn.apply(a, b);
		VELO$FN[i] = fn;
		VELO$A[i] = a;
		VELO$B[i] = b;
		VELO$VALUE[i] = value;
		return value;
	}

	@org.spongepowered.asm.mixin.injection.Redirect(method = {"entityCutout", "entityCutoutCull", "entityCutoutZOffset", "entitySolid",
			"entityTranslucent", "entityTranslucentEmissive", "armorCutoutNoCull", "entityShadow", "eyes", "outline",
			"itemCutout", "itemTranslucent", "entityCutoutDissolve", "entitySolidZOffsetForward", "text", "textSeeThrough",
			"textPolygonOffset"}, require = 0,
			at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "Ljava/util/function/Function;apply(Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object velo$memo1(java.util.function.Function<Object, Object> fn, Object a) {
		if (!VELO$ON || !velo$mine()) {
			return fn.apply(a);
		}
		int i = (System.identityHashCode(fn) * 31 + System.identityHashCode(a) * 17) & (VELO$SIZE - 1);
		if (VELO$FN[i] == fn && VELO$A[i] == a && VELO$B[i] == VELO$FN) {
			return VELO$VALUE[i];
		}
		Object value = fn.apply(a);
		VELO$FN[i] = fn;
		VELO$A[i] = a;
		VELO$B[i] = VELO$FN;   // marks a one-argument entry
		VELO$VALUE[i] = value;
		return value;
	}

	// the table is only for the render thread (where all of this runs); any other caller goes straight to vanilla
	@org.spongepowered.asm.mixin.Unique
	private static boolean velo$mine() {
		Thread me = Thread.currentThread();
		Thread owner = velo$owner;
		if (owner == me) {
			return true;
		}
		if (owner == null && "Render thread".equals(me.getName())) {
			velo$owner = me;
			return true;
		}
		return false;
	}
	*///?}
}

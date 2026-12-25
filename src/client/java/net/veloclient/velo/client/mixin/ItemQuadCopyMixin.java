package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Velo Turbo - no array copy per held / worn item per frame. Every item model a mob or player holds is resolved into
 * its render state every frame, and the model's quad list is appended with {@code List.addAll} - which first copies
 * the source into a fresh array ({@code toArray}) and then copies again into the target. Adding the quads one by one
 * into a list sized once gives the same list without the throw-away array (~1.6% of the render thread's garbage in a
 * mob crowd, profiled 2026-12-01). Off with {@code -Dvelo.noQuadCopy=true}. 1.21.10 - 26.2 (26.3 no longer copies).
 */
//? if >=1.21.10 && <26.1 {
@Mixin(net.minecraft.client.render.item.model.BasicItemModel.class)
//?} else if >=26.1 && <26.3 {
/*@Mixin(net.minecraft.client.renderer.item.CuboidItemModelWrapper.class)
*///?} else {
/*@Mixin(targets = "net.minecraft.client.MinecraftClient")
*///?}
public abstract class ItemQuadCopyMixin {
	//? if >=1.21.10 && <26.3 {
	@org.spongepowered.asm.mixin.Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noQuadCopy");

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "update", require = 0, at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
			target = "Ljava/util/List;addAll(Ljava/util/Collection;)Z"))
	private boolean velo$appendQuads(java.util.List<Object> target, java.util.Collection<?> quads,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
		if (VELO$ON && target instanceof java.util.ArrayList<Object> list && quads instanceof java.util.List<?> source
				&& quads instanceof java.util.RandomAccess) {
			int n = source.size();
			list.ensureCapacity(list.size() + n);
			for (int i = 0; i < n; i++) {
				list.add(source.get(i));
			}
			return n > 0;
		}
		return original.call(target, quads);
	}
	//?}
}

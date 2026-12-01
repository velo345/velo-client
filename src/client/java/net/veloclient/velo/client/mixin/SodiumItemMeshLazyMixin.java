package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Velo Turbo - small item mesh buffers (Sodium's item-model mesh, every version that has it).
 *
 * <p>Sodium gives every item layer render state its own mutable mesh and sizes that mesh's buffer for 8 quads up front
 * (~1.3 KB). From 1.21.9 on Minecraft builds a fresh render state for every entity every frame, and each armed or armoured
 * mob carries several item layer states - so with a crowd in view those buffers were ~58% of everything the render thread
 * allocated on 1.21.11 (profiled 2026-12-01, 120 mobs), which means a young GC every ~2 s. The mesh only ever holds quads
 * for items whose model emits its own geometry (rare); vanilla items never write into it. Starting the buffer at one quad
 * changes nothing that is drawn: Sodium's own ensureCapacity doubles it the moment a model needs more.
 * Off with {@code -Dvelo.noLazyItemMesh=true}.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.frapi.mesh.MutableMeshImpl", remap = false)
public abstract class SodiumItemMeshLazyMixin {

	@Unique
	private static final boolean VELO$ON = !Boolean.getBoolean("velo.noLazyItemMesh");

	@ModifyConstant(method = "<init>", constant = @Constant(intValue = 8, ordinal = 0), remap = false, require = 0)
	private int velo$oneQuadToStart(int quads) {
		return VELO$ON ? 1 : quads;
	}
}

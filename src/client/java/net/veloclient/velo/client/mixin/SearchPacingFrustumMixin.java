package net.veloclient.velo.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.veloclient.velo.client.modules.performance.ChunkSearchPacing;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Fewer chunk searches: the wider view while a paced search runs. Sodium 0.6/0.7 test boxes ({@code testAab}), 0.8 also
 * whole sections (half-size 9.125) - whichever a build has.
 */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.viewport.frustum.SimpleFrustum", remap = false)
public abstract class SearchPacingFrustumMixin implements ChunkSearchPacing.Planes {

	@Shadow
	@Final
	private FrustumIntersection frustum;

	@Override
	public FrustumIntersection velo$intersection() {
		return frustum;
	}

	@WrapMethod(method = "testAab")
	private boolean velo$box(float x1, float y1, float z1, float x2, float y2, float z2, Operation<Boolean> original) {
		if (!ChunkSearchPacing.padding) {
			return original.call(x1, y1, z1, x2, y2, z2);
		}
		float p = ChunkSearchPacing.pad((x1 + x2) / 2, (y1 + y2) / 2, (z1 + z2) / 2);
		return original.call(x1 - p, y1 - p, z1 - p, x2 + p, y2 + p, z2 + p);
	}

	@WrapMethod(method = "intersectAab", require = 0)
	private int velo$tree(float x1, float y1, float z1, float x2, float y2, float z2, Operation<Integer> original) {
		if (!ChunkSearchPacing.padding) {
			return original.call(x1, y1, z1, x2, y2, z2);
		}
		float p = ChunkSearchPacing.pad((x1 + x2) / 2, (y1 + y2) / 2, (z1 + z2) / 2);
		return original.call(x1 - p, y1 - p, z1 - p, x2 + p, y2 + p, z2 + p);
	}

	@WrapMethod(method = "testSection", require = 0)
	private boolean velo$section(float x, float y, float z, Operation<Boolean> original) {
		if (!ChunkSearchPacing.padding) {
			return original.call(x, y, z);
		}
		float r = 9.125f + ChunkSearchPacing.pad(x, y, z);
		return frustum.testAab(x - r, y - r, z - r, x + r, y + r, z + r);
	}

	@WrapMethod(method = "testSectionExpanded", require = 0)
	private boolean velo$looser(float x, float y, float z, float extra, Operation<Boolean> original) {
		return original.call(x, y, z, ChunkSearchPacing.padding ? extra + ChunkSearchPacing.pad(x, y, z) : extra);
	}
}

package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if (>=1.21.11 && <26.1) || >=26.2 {
import net.veloclient.velo.client.modules.performance.OcclusionRegion;
import org.spongepowered.asm.mixin.Unique;
//?}

/** The per-region bits of {@code TerrainOcclusion}. Only with Sodium (VeloMixinPlugin). */
//? if (>=1.21.11 && <26.1) || >=26.2 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion", remap = false)
public abstract class TurboTerrainOcclusionRegionMixin implements OcclusionRegion {

	@Unique
	private final long[] velo$bits = new long[4];
	@Unique
	private boolean velo$any;
	@Unique
	private int velo$seen;

	@Override
	public long[] velo$hidden() {
		return velo$any ? velo$bits : null;
	}

	@Override
	public boolean velo$hide(long a, long b, long c, long d, int epoch) {
		velo$seen = epoch;
		if (velo$bits[0] == a && velo$bits[1] == b && velo$bits[2] == c && velo$bits[3] == d) {
			return false;
		}
		velo$bits[0] = a;
		velo$bits[1] = b;
		velo$bits[2] = c;
		velo$bits[3] = d;
		velo$any = (a | b | c | d) != 0L;
		return true;
	}

	@Override
	public int velo$epoch() {
		return velo$seen;
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOcclusionRegionMixin {
	// no hidden-section culling on this version
}
*///?}

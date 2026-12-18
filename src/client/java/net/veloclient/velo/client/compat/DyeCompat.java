package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import net.minecraft.world.item.DyeColor;

/^* 26.4 moved the dye colour table out of DyeColor: the vanilla diffuse colours (the shulker box tints). ^/
public final class DyeCompat {
	private static final int[] DIFFUSE = {
			0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
			0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21};

	private DyeCompat() {
	}

	public static int diffuse(DyeColor color) {
		return 0xFF000000 | DIFFUSE[color.getId() & 15];
	}

	public static int diffuseFq(DyeColor color) {
		return diffuse(color);
	}
}
*///?}

package net.veloclient.velo.client.lobby;

//? if >=26.1 && <26.3 {
/*// A captured place as a small read-only world: what the game's block and fluid renderers ask for while they build the
// mesh, on a background thread. Directional shading is flat here, the lobby's own shader adds sun and sky.
final class SceneLevel implements net.minecraft.client.renderer.block.BlockAndTintGetter {

	private static final net.minecraft.world.level.CardinalLighting FLAT = new net.minecraft.world.level.CardinalLighting(1, 1, 1, 1, 1, 1);

	final SceneData data;
	final net.minecraft.world.level.block.state.BlockState[] palette;
	private final net.minecraft.world.level.block.state.BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
	private final net.minecraft.world.level.block.state.BlockState stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();

	SceneLevel(SceneData data) {
		this.data = data;
		palette = new net.minecraft.world.level.block.state.BlockState[data.palette.length];
		for (int i = 0; i < palette.length; i++) {
			palette[i] = parse(data.palette[i]);
		}
	}

	private net.minecraft.world.level.block.state.BlockState parse(String text) {
		try {
			return net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(net.minecraft.core.registries.BuiltInRegistries.BLOCK, text, false).blockState();
		} catch (com.mojang.brigadier.exceptions.CommandSyntaxException unknown) {
			return air; // a mod's block that isn't installed any more
		}
	}

	net.minecraft.world.level.block.state.BlockState state(int x, int y, int z) {
		if (SceneData.inside(x, y, z)) {
			return palette[data.blocks[SceneData.index(x, y, z)]];
		}
		if (y < 0) {
			return stone;
		}
		if (y >= SceneData.HEIGHT) {
			return air;
		}
		// next to the area: solid up to the land's surface there, so no walls are drawn along the cut
		int far = data.farIndex(x, z);
		return far >= 0 && data.farY[far] != SceneData.NO_HEIGHT && y <= data.farY[far] ? stone : data.dimension == SceneData.NETHER ? stone : air;
	}

	int light(int x, int y, int z) {
		if (SceneData.inside(x, y, z)) {
			return data.light[SceneData.index(x, y, z)] & 255;
		}
		return y < 0 || data.dimension != SceneData.OVERWORLD ? 0 : 15;
	}

	@Override
	public net.minecraft.world.level.block.state.BlockState getBlockState(net.minecraft.core.BlockPos pos) {
		return state(pos.getX(), pos.getY(), pos.getZ());
	}

	@Override
	public net.minecraft.world.level.material.FluidState getFluidState(net.minecraft.core.BlockPos pos) {
		return state(pos.getX(), pos.getY(), pos.getZ()).getFluidState();
	}

	@Override
	public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(net.minecraft.core.BlockPos pos) {
		return null;
	}

	@Override
	public net.minecraft.world.level.CardinalLighting cardinalLighting() {
		return FLAT;
	}

	@Override
	public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() {
		return net.minecraft.world.level.lighting.LevelLightEngine.EMPTY;
	}

	@Override
	public int getBrightness(net.minecraft.world.level.LightLayer layer, net.minecraft.core.BlockPos pos) {
		int light = light(pos.getX(), pos.getY(), pos.getZ());
		return layer == net.minecraft.world.level.LightLayer.SKY ? light & 15 : light >> 4;
	}

	@Override
	public int getRawBrightness(net.minecraft.core.BlockPos pos, int darken) {
		int light = light(pos.getX(), pos.getY(), pos.getZ());
		return Math.max(light >> 4, (light & 15) - darken);
	}

	@Override
	public boolean canSeeSky(net.minecraft.core.BlockPos pos) {
		return (light(pos.getX(), pos.getY(), pos.getZ()) & 15) == 15;
	}

	@Override
	public int getBlockTint(net.minecraft.core.BlockPos pos, net.minecraft.world.level.ColorResolver color) {
		int kind = color == net.minecraft.client.renderer.BiomeColors.FOLIAGE_COLOR_RESOLVER ? SceneData.FOLIAGE
				: color == net.minecraft.client.renderer.BiomeColors.WATER_COLOR_RESOLVER ? SceneData.WATER
				: color == net.minecraft.client.renderer.BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER ? SceneData.DRY_FOLIAGE : SceneData.GRASS;
		return data.tint(kind, pos.getX(), pos.getZ());
	}

	@Override
	public int getHeight() {
		return SceneData.HEIGHT;
	}

	@Override
	public int getMinY() {
		return 0;
	}
}
*///?}

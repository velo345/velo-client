package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

/** Blocks for the studio's builds: only on this client, never sent anywhere. */
final class StudioBlocks {
	private static boolean loaded(net.minecraft.client.world.ClientWorld w, int x, int z) {
		//? if <26.1 {
		return w.getChunkManager().isChunkLoaded(x, z);
		//?} else {
		/*return w.getChunkSource().hasChunk(x, z);
		*///?}
	}

	private static net.minecraft.client.world.ClientWorld level() {
		MinecraftClient client = MinecraftClient.getInstance();
		return client.world;
	}


	/** Tell the renderer, nothing else: no neighbours, no drops. */
	private static final int QUIET = 2 | 16 | 32;

	private StudioBlocks() {
	}

	/** The loaded world, to notice another one. */
	static Object world() {
		return StudioWorld.here() ? level() : null;
	}

	/** A block from its written form (minecraft:oak_stairs[facing=east]), turned clockwise that many times; null = unknown. */
	static Object parse(String text, int turn) {
		try {
			//? if <26.1 {
			BlockState s = net.minecraft.command.argument.BlockArgumentParser.block(net.minecraft.registry.Registries.BLOCK, text, false).blockState();
			return switch (turn & 3) {
				case 1 -> s.rotate(net.minecraft.util.BlockRotation.CLOCKWISE_90);
				case 2 -> s.rotate(net.minecraft.util.BlockRotation.CLOCKWISE_180);
				case 3 -> s.rotate(net.minecraft.util.BlockRotation.COUNTERCLOCKWISE_90);
				default -> s;
			};
			//?} else {
			/*BlockState s = net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(net.minecraft.core.registries.BuiltInRegistries.BLOCK, text, false).blockState();
			return switch (turn & 3) {
				case 1 -> s.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
				case 2 -> s.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_180);
				case 3 -> s.rotate(net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90);
				default -> s;
			};
			*///?}
		} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
			return null;
		}
	}

	static boolean air(Object state) {
		return ((BlockState) state).isAir();
	}

	/** What is there now; null where nothing is loaded. */
	static Object at(int x, int y, int z) {
		var world = level();
		if (world == null || !loaded(world, x >> 4, z >> 4)) {
			return null;
		}
		return world.getBlockState(new BlockPos(x, y, z));
	}

	static void set(int x, int y, int z, Object state) {
		var world = level();
		//? if <26.1 {
		world.setBlockState(new BlockPos(x, y, z), (BlockState) state, QUIET, 0);
		//?} else {
		/*world.setBlock(new BlockPos(x, y, z), (BlockState) state, QUIET, 0);
		*///?}
	}

	/** A block on its way. {@code m}: where its corner is, seen from the camera; x, y, z: whose light it gets. */
	static void moving(Object queue, org.joml.Matrix4f m, Object state, int x, int y, int z, int seed) {
		var world = level();
		BlockPos pos = new BlockPos(x, y, z);
		//? if <26.1 {
		var s = new net.minecraft.client.render.block.MovingBlockRenderState();
		s.fallingBlockPos = new BlockPos(seed, 0, seed);
		s.entityBlockPos = pos;
		s.blockState = (BlockState) state;
		s.biome = world.getBiome(pos);
		s.world = world;
		var matrices = new net.minecraft.client.util.math.MatrixStack();
		matrices.multiplyPositionMatrix(m);
		((net.minecraft.client.render.command.OrderedRenderCommandQueue) queue).submitMovingBlock(matrices, s);
		//?} else {
		/*var s = new net.minecraft.client.renderer.block.MovingBlockRenderState();
		s.randomSeedPos = new BlockPos(seed, 0, seed);
		s.blockPos = pos;
		s.blockState = (BlockState) state;
		s.biome = world.getBiome(pos);
		s.cardinalLighting = world.cardinalLighting();
		s.lightEngine = world.getLightEngine();
		var stack = new com.mojang.blaze3d.vertex.PoseStack();
		stack.mulPose(m);
		//? if <26.2 {
		((net.minecraft.client.renderer.SubmitNodeCollector) queue).submitMovingBlock(stack, s);
		//?} else {
		/^((net.minecraft.client.renderer.SubmitNodeCollector) queue).submitMovingBlock(stack, s, 0);
		^///?}
		*///?}
	}

	/** The sound of placing it. */
	static void sound(Object state, double x, double y, double z) {
		var world = level();
		BlockState s = (BlockState) state;
		//? if <26.1 {
		var g = s.getSoundGroup();
		world.playSoundClient(x, y, z, g.getPlaceSound(), net.minecraft.sound.SoundCategory.BLOCKS, (g.getVolume() + 1) / 2, g.getPitch() * 0.8f, false);
		//?} else if <26.4 {
		/*var g = s.getSoundType();
		world.playLocalSound(x, y, z, g.getPlaceSound(), net.minecraft.sounds.SoundSource.BLOCKS, (g.getVolume() + 1) / 2, g. getPitch() * 0.8f, false);
		*///?} else {
		/*var g = s.getSounds(world);
		g.placeSound().ifPresent(p -> world.playLocalSound(x, y, z, p.value(), net.minecraft.sounds.SoundSource.BLOCKS, (g.volume() + 1) / 2, g.pitch() * 0.8f, false));
		*///?}
	}
}
//?}

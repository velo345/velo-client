package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
//? if >=26.1 {
/*import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.KelpPlantBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.TallSeagrassBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}
//? if >=1.21.11 && <26.1 {
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.KelpBlock;
import net.minecraft.block.KelpPlantBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.SeagrassBlock;
import net.minecraft.block.TallSeagrassBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.block.BlockState;
import net.minecraft.state.property.Properties;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/**
 * Velo Shaders' swaying plants: Sodium writes one material per quad, but a grass blade's base has
 * to stay put while its tip moves - so each vertex carries a sway code in its colour's alpha
 * (255 = rigid, 253 = leaves, 252 = plant tip, 251 = half height of a tall plant, 248 = light source, 247 = powered
 * redstone, 246 = glass), which the chunk shader decodes and resets to opaque. A few /255 of alpha is invisible.
 * Clear glass also moves to the translucent pass, so the whole pane - not just its streaks - can reflect the sky.
 */
@Pseudo
//? if >=26.1 {
/*@Mixin(value = BlockRenderer.class, remap = false)
public abstract class VeloFoliageSodiumMixin {

	@Shadow
	@Final
	private ChunkVertexEncoder.Vertex[] vertices;

	@Unique
	private static final int LEAVES = 2;
	@Unique
	private static final int TIP = 3;
	@Unique
	private static final int HALF = 4;
	@Unique
	private static final int REDSTONE = 8;
	@Unique
	private static final int GLASS = 9;
	@Unique
	private static final java.util.Map<Block, Boolean> GLASS_BLOCKS = new java.util.concurrent.ConcurrentHashMap<>();

	@Unique
	private static boolean velo$glass(Block block) {
		return GLASS_BLOCKS.computeIfAbsent(block, b -> {
			String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath();
			return path.contains("glass") && !path.contains("tinted");
		});
	}

	// Powered redstone parts: their red bits glow in the chunk shader.
	@Unique
	private static boolean velo$redstoneOn(BlockState state) {
		if (state.is(Blocks.REDSTONE_BLOCK)) {
			return true;
		}
		if (state.is(Blocks.REDSTONE_WIRE)) {
			return state.getValue(BlockStateProperties.POWER) > 0;
		}
		if (state.is(Blocks.REDSTONE_TORCH) || state.is(Blocks.REDSTONE_WALL_TORCH) || state.is(Blocks.REDSTONE_ORE)
				|| state.is(Blocks.DEEPSLATE_REDSTONE_ORE)) {
			return state.getValue(BlockStateProperties.LIT);
		}
		if (state.is(Blocks.REPEATER) || state.is(Blocks.COMPARATOR) || state.is(Blocks.OBSERVER) || state.is(Blocks.POWERED_RAIL)
				|| state.is(Blocks.DETECTOR_RAIL) || state.is(Blocks.ACTIVATOR_RAIL)) {
			return state.getValue(BlockStateProperties.POWERED);
		}
		return false;
	}

	// Clear glass is a cutout block: drawn translucent instead, its see-through part can carry a reflection.
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "processQuad", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;getRenderType()Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"),
			require = 0)
	private ChunkSectionLayer velo$glassLayer(ChunkSectionLayer layer) {
		if (layer != ChunkSectionLayer.CUTOUT || !VeloShadersModule.glassReflections()) {
			return layer;
		}
		BlockState state = ((VeloBlockRenderContextAccessor) this).velo$state();
		return state != null && velo$glass(state.getBlock()) ? ChunkSectionLayer.TRANSLUCENT : layer;
	}

	// Before the quad goes to its pass - translucent quads take the sorting collector's path, not push().
	@Inject(method = "bufferQuad", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/material/Material;bits()I"),
			require = 0)
	private void velo$swayCodes(CallbackInfo ci) {
		boolean faces = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.encodeFaces || VeloShadersModule.faceCodes();
		if (!VeloShadersModule.active() && !faces) {
			return;
		}
		BlockState state = ((VeloBlockRenderContextAccessor) this).velo$state();
		if (state == null) {
			return;
		}
		// a running shader pack also needs each quad's face (Sodium's vertices carry no normal): + 32 x face in the code
		int faceBits = 0;
		if (faces && vertices.length >= 3) {
			float ax = vertices[1].x - vertices[0].x, ay = vertices[1].y - vertices[0].y, az = vertices[1].z - vertices[0].z;
			float bx = vertices[2].x - vertices[0].x, by = vertices[2].y - vertices[0].y, bz = vertices[2].z - vertices[0].z;
			faceBits = 32 * net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.face(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx);
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - faceBits) << 24);
			}
		}
		Block block = state.getBlock();
		int whole = velo$redstoneOn(state) ? REDSTONE : velo$glass(block) ? GLASS : 0;
		if (whole != 0) {
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - whole - faceBits) << 24);
			}
			return;
		}
		if (state.getLightEmission() > 0) {
			// a light source: the chunk shader lets its bright texels glow (code 7 = alpha 248)
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - 7 - faceBits) << 24);
			}
			return;
		}
		boolean leaves = block instanceof LeavesBlock || block instanceof VineBlock;
		boolean plant = block instanceof VegetationBlock || block instanceof SeagrassBlock || block instanceof TallSeagrassBlock
				|| block instanceof KelpBlock || block instanceof KelpPlantBlock;
		if (!leaves && !plant) {
			return;
		}
		boolean upperHalf = block instanceof DoublePlantBlock && state.hasProperty(DoublePlantBlock.HALF)
				&& state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
		boolean lowerHalf = block instanceof DoublePlantBlock && !upperHalf;
		float minY = Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		for (ChunkVertexEncoder.Vertex v : vertices) {
			minY = Math.min(minY, v.y);
			maxY = Math.max(maxY, v.y);
		}
		float midY = (minY + maxY) * 0.5f;
		for (ChunkVertexEncoder.Vertex v : vertices) {
			int code;
			if (leaves) {
				code = LEAVES;
			} else {
				boolean top = maxY - minY > 0.05f && v.y > midY; // upper edge of a standing quad
				if (upperHalf) {
					code = top ? TIP : HALF;
				} else if (lowerHalf) {
					code = top ? HALF : 0;
				} else {
					code = top ? TIP : 0;
				}
			}
			if (code != 0) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - code - faceBits) << 24);
			}
		}
	}
}
*///?} else if >=1.21.11 {
@Mixin(value = BlockRenderer.class, remap = false)
public abstract class VeloFoliageSodiumMixin {

	@Shadow
	@Final
	private ChunkVertexEncoder.Vertex[] vertices;

	@Unique
	private static final int LEAVES = 2;
	@Unique
	private static final int TIP = 3;
	@Unique
	private static final int HALF = 4;
	@Unique
	private static final int REDSTONE = 8;
	@Unique
	private static final int GLASS = 9;
	@Unique
	private static final java.util.Map<Block, Boolean> GLASS_BLOCKS = new java.util.concurrent.ConcurrentHashMap<>();

	@Unique
	private static boolean velo$glass(Block block) {
		return GLASS_BLOCKS.computeIfAbsent(block, b -> {
			String path = net.minecraft.registry.Registries.BLOCK.getId(b).getPath();
			return path.contains("glass") && !path.contains("tinted");
		});
	}

	// Powered redstone parts: their red bits glow in the chunk shader.
	@Unique
	private static boolean velo$redstoneOn(BlockState state) {
		if (state.isOf(Blocks.REDSTONE_BLOCK)) {
			return true;
		}
		if (state.isOf(Blocks.REDSTONE_WIRE)) {
			return state.get(Properties.POWER) > 0;
		}
		if (state.isOf(Blocks.REDSTONE_TORCH) || state.isOf(Blocks.REDSTONE_WALL_TORCH) || state.isOf(Blocks.REDSTONE_ORE)
				|| state.isOf(Blocks.DEEPSLATE_REDSTONE_ORE)) {
			return state.get(Properties.LIT);
		}
		if (state.isOf(Blocks.REPEATER) || state.isOf(Blocks.COMPARATOR) || state.isOf(Blocks.OBSERVER) || state.isOf(Blocks.POWERED_RAIL)
				|| state.isOf(Blocks.DETECTOR_RAIL) || state.isOf(Blocks.ACTIVATOR_RAIL)) {
			return state.get(Properties.POWERED);
		}
		return false;
	}

	// Clear glass is a cutout block: drawn translucent instead, its see-through part can carry a reflection.
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "processQuad", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;getRenderType()Lnet/minecraft/class_11515;"),
			require = 0)
	private BlockRenderLayer velo$glassLayer(BlockRenderLayer layer) {
		if (layer != BlockRenderLayer.CUTOUT || !VeloShadersModule.glassReflections()) {
			return layer;
		}
		BlockState state = ((VeloBlockRenderContextAccessor) this).velo$state();
		return state != null && velo$glass(state.getBlock()) ? BlockRenderLayer.TRANSLUCENT : layer;
	}

	// Before the quad goes to its pass - translucent quads take the sorting collector's path, not push().
	@Inject(method = "bufferQuad", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/material/Material;bits()I"),
			require = 0)
	private void velo$swayCodes(CallbackInfo ci) {
		boolean faces = net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.encodeFaces || VeloShadersModule.faceCodes();
		if (!VeloShadersModule.active() && !faces) {
			return;
		}
		BlockState state = ((VeloBlockRenderContextAccessor) this).velo$state();
		if (state == null) {
			return;
		}
		// a running shader pack also needs each quad's face (Sodium's vertices carry no normal): + 32 x face in the code
		int faceBits = 0;
		if (faces && vertices.length >= 3) {
			float ax = vertices[1].x - vertices[0].x, ay = vertices[1].y - vertices[0].y, az = vertices[1].z - vertices[0].z;
			float bx = vertices[2].x - vertices[0].x, by = vertices[2].y - vertices[0].y, bz = vertices[2].z - vertices[0].z;
			faceBits = 32 * net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.face(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx);
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - faceBits) << 24);
			}
		}
		Block block = state.getBlock();
		int whole = velo$redstoneOn(state) ? REDSTONE : velo$glass(block) ? GLASS : 0;
		if (whole != 0) {
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - whole - faceBits) << 24);
			}
			return;
		}
		if (state.getLuminance() > 0) {
			// a light source: the chunk shader lets its bright texels glow (code 7 = alpha 248)
			for (ChunkVertexEncoder.Vertex v : vertices) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - 7 - faceBits) << 24);
			}
			return;
		}
		boolean leaves = block instanceof LeavesBlock || block instanceof VineBlock;
		boolean plant = block instanceof PlantBlock || block instanceof SeagrassBlock || block instanceof TallSeagrassBlock
				|| block instanceof KelpBlock || block instanceof KelpPlantBlock;
		if (!leaves && !plant) {
			return;
		}
		boolean upperHalf = block instanceof TallPlantBlock && state.contains(TallPlantBlock.HALF)
				&& state.get(TallPlantBlock.HALF) == DoubleBlockHalf.UPPER;
		boolean lowerHalf = block instanceof TallPlantBlock && !upperHalf;
		float minY = Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		for (ChunkVertexEncoder.Vertex v : vertices) {
			minY = Math.min(minY, v.y);
			maxY = Math.max(maxY, v.y);
		}
		float midY = (minY + maxY) * 0.5f;
		for (ChunkVertexEncoder.Vertex v : vertices) {
			int code;
			if (leaves) {
				code = LEAVES;
			} else {
				boolean top = maxY - minY > 0.05f && v.y > midY; // upper edge of a standing quad
				if (upperHalf) {
					code = top ? TIP : HALF;
				} else if (lowerHalf) {
					code = top ? HALF : 0;
				} else {
					code = top ? TIP : 0;
				}
			}
			if (code != 0) {
				v.color = (v.color & 0x00FFFFFF) | ((255 - code - faceBits) << 24);
			}
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class VeloFoliageSodiumMixin {
	// Velo Shaders' swaying plants: 26.2 with Sodium only (VeloMixinPlugin skips it elsewhere).
}
*///?}

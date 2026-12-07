package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=1.21.11 {
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.veloclient.velo.client.modules.performance.TerrainQuadOrder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

/**
 * Puts a finished section's opaque and cutout quads nearest plane first ({@link TerrainQuadOrder}) before Sodium joins
 * them into the section's mesh. Runs on Sodium's meshing threads. Only with Sodium (VeloMixinPlugin).
 */
//? if >=1.21.11 {
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers", remap = false)
public abstract class TurboTerrainOrderMixin {

	@Shadow
	@Final
	private ChunkVertexType vertexType;

	@Unique
	private static volatile boolean velo$orderFailed;

	@Inject(method = "createMesh", at = @At("HEAD"), require = 0)
	private void velo$nearestFirst(TerrainRenderPass pass, int visibleSlices, boolean forceUnassigned, boolean sliceReordering,
			CallbackInfoReturnable<?> cir) {
		if (!TerrainQuadOrder.ON || !net.veloclient.velo.client.modules.performance.PerformanceBoostModule.turbo
				|| velo$orderFailed || forceUnassigned || pass.isTranslucent() || vertexType != ChunkMeshFormats.COMPACT) {
			return;
		}
		try {
			var builder = ((ChunkBuildBuffers) (Object) this).get(pass);
			for (int facing = 0; facing < 6; facing++) {
				ChunkMeshBufferBuilder buffer = builder.getVertexBuffer(ModelQuadFacing.VALUES[facing]);
				if (buffer.isEmpty()) {
					continue;
				}
				var vertices = buffer.slice();
				// another mod may have widened the vertex: leave those meshes as Sodium built them
				if (vertices.remaining() == buffer.count() * TerrainQuadOrder.STRIDE) {
					TerrainQuadOrder.order(vertices, buffer.count(), facing);
				}
			}
		} catch (Throwable t) {
			velo$orderFailed = true;
			net.veloclient.velo.VeloClient.LOGGER.warn("Velo Turbo: terrain quad order switched off", t);
		}
	}
}
//?} else {
/*@Mixin(targets = "net.minecraft.client.Minecraft")
public abstract class TurboTerrainOrderMixin {
	// Sodium builds before 1.21.11 are not ported
}
*///?}

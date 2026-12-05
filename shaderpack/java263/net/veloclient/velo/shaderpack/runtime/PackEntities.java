package net.veloclient.velo.shaderpack.runtime;

import java.util.List;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * 26.3 stand-in for the entity/weather/particle/hand/sky programs (shaderpack/java/.../PackEntities, 26.2): 26.3 draws
 * render types without 26.2's PreparedRenderType.drawFromBuffer / output targets, so there is nothing to hook yet and
 * the game draws them itself. Only created when the terrain programs run (PackGpu.GEOMETRY), which they don't on 26.3.
 */
final class PackEntities implements ShaderPackTerrain.EntityHook {

	PackEntities(PackRenderer renderer, LoadedPack pack, PackTerrain terrain) {
	}

	@Override
	public boolean draw(Object preparedRenderType, Object vertexBuffer, Object indexBuffer, Object indexType, int baseVertex, int firstIndex,
			int indexCount) {
		return false;
	}

	List<RenderPipeline> pipelines() {
		return List.of();
	}

	void drop(RenderPipeline ours) {
	}

	void logReady() {
	}

	boolean usable() {
		return false;
	}

	String stats() {
		return "no entity programs on 26.3";
	}

	List<String> describe() {
		return List.of();
	}

	void close() {
	}
}

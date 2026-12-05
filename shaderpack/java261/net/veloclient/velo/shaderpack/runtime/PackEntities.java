package net.veloclient.velo.shaderpack.runtime;

import java.util.List;

import net.veloclient.velo.shaderpack.runtime.compat.RenderPipeline;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * 26.1 stand-in for the entity/weather/particle/hand/sky programs (shaderpack/java/.../PackEntities, 26.2): Velo's
 * Vulkan renderer has no entity hook for them yet, so the game draws them itself. Only created when the terrain
 * programs run (PackGpu.GEOMETRY), which they don't on 26.1 yet.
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
		return "no entity programs on 26.1";
	}

	List<String> describe() {
		return List.of();
	}

	void close() {
	}
}

package net.veloclient.velo.shaderpack.runtime;

import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * 26.1 stand-in for the pack's terrain, water and shadow programs (shaderpack/java/.../PackTerrain, 26.2). Sodium's
 * terrain on 26.1 is drawn by Velo's Vulkan renderer (vulkan/java261 SodiumTerrain), which has no hook for a pack's
 * programs yet; never created while PackGpu.GEOMETRY is false.
 */
final class PackTerrain implements ShaderPackTerrain.Hook {

	PackTerrain(PackRenderer renderer, LoadedPack pack) {
	}

	boolean usable() {
		return false;
	}

	void registerSources() {
	}

	PackShadow shadow() {
		return null;
	}

	@Override
	public Object pipeline(Object terrainPass, Object original) {
		return original;
	}

	@Override
	public Object openPass(Object encoder, Object terrainPass, Object colorView, Object depthView) {
		return null;
	}

	@Override
	public void bind(Object renderPass, Object terrainPass, Object atlasView) {
	}

	void close() {
	}
}

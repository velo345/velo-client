package net.veloclient.velo.client.modules.rendering;

/**
 * Bridge between Sodium's terrain renderer (VeloShadowTargetMixin, VeloFoliageSodiumMixin) and the experimental shader
 * pack runtime (dev builds, 26.2): while a pack's terrain program runs, Sodium's opaque and translucent terrain is drawn
 * with the pack's pipeline into several colour targets (the pack's G-buffer), and the chunk meshes carry each quad's
 * face direction and Velo's block codes in the vertex alpha. Types are plain Objects so this compiles on every version;
 * only 26.2 calls it.
 */
public final class ShaderPackTerrain {

	/** Chunk meshes: face direction (+ block code) into the vertex alpha. Changing it needs a chunk rebuild. */
	public static volatile boolean encodeFaces;

	/** Set by the pack runtime while its terrain program runs. */
	public static volatile Hook hook;

	public interface Hook {
		/** The pipeline to draw this Sodium terrain pass with (a RenderPipeline), or {@code original}. */
		Object pipeline(Object terrainPass, Object original);

		/** Opens the render pass for a terrain pass (main colour/depth views given), or null for Sodium's own. */
		Object openPass(Object encoder, Object terrainPass, Object colorView, Object depthView);

		/** Binds the pack's extra textures and uniforms after Sodium bound its own (atlas = the block atlas view). */
		void bind(Object renderPass, Object terrainPass, Object atlasView);
	}

	/** Face index for the vertex alpha: 0 unknown/not axis-aligned, 1 down, 2 up, 3 north, 4 south, 5 west, 6 east. */
	public static int face(float nx, float ny, float nz) {
		float ax = Math.abs(nx), ay = Math.abs(ny), az = Math.abs(nz);
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (len < 1e-6f) {
			return 0;
		}
		float m = Math.max(ax, Math.max(ay, az)) / len;
		if (m < 0.97f) {
			return 0;
		}
		if (ay >= ax && ay >= az) {
			return ny < 0 ? 1 : 2;
		}
		if (az >= ax) {
			return nz < 0 ? 3 : 4;
		}
		return nx < 0 ? 5 : 6;
	}

	private ShaderPackTerrain() {
	}
}

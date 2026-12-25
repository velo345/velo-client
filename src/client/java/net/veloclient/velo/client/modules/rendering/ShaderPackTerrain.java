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

	/** Dev tooling (ShaderBench): "loading", "preparing", "running", "refused" or null; set by the pack module. */
	public static volatile String packState;

	/** A running pack draws its own clouds (its shaders.properties says clouds=off): vanilla's stay hidden. */
	public static volatile boolean hideClouds;

	/** Set by the pack runtime while its terrain program runs. */
	public static volatile Hook hook;

	/**
	 * Set while the shader pack module is on: SPIR-V for a GLSL source exactly as the game hands it to shaderc, or null
	 * (VeloShadersSpirvCacheMixin; the pack's programs are compiled off-thread before they're needed).
	 */
	public static volatile java.util.function.Function<String, byte[]> spirvCache;

	/** Set by the pack runtime while its entity programs run (VeloShadersPackEntityMixin asks it for every world draw). */
	public static volatile EntityHook entities;

	public interface EntityHook {
		/**
		 * Draws one render-type draw (a PreparedRenderType with its GpuBuffers and IndexType) with the pack's program;
		 * false: not claimed, the game draws it itself.
		 */
		boolean draw(Object preparedRenderType, Object vertexBuffer, Object indexBuffer, Object indexType, int baseVertex, int firstIndex,
				int indexCount);

		/**
		 * A pass the game opens itself ({@code kind}: "weather", "particles", "particles_translucent"; a CommandEncoder and
		 * the colour/depth views it would use): the pack's render pass (a RenderPass with its G-buffer targets), or null
		 * for the game's own.
		 */
		default Object openPass(String kind, Object encoder, Object colorView, Object depthView) {
			return null;
		}

		/** Inside a pass from {@link #openPass}: the pipeline to draw with instead of {@code original}. */
		default Object pipelineFor(Object renderPass, Object original) {
			return original;
		}

		/** Inside a pass from {@link #openPass}, after the game bound a texture: the pack's own textures and uniforms. */
		default void textureBound(Object renderPass, String name, Object view, Object sampler) {
		}

		/** 26.3: draws the pack's entity draws held back while the game's pass was open (outside any pass). */
		default void flushDeferred() {
		}

		/**
		 * 26.3: a stand-in RenderPass that records what the game draws ({@code kind}: "weather") for the pack to draw with its
		 * program after the game's pass, or null for the game's own drawing.
		 */
		default Object recordPass(String kind) {
			return null;
		}
	}

	public interface Hook {
		/** The pipeline to draw this Sodium terrain pass with (a RenderPipeline), or {@code original}. */
		Object pipeline(Object terrainPass, Object original);

		/** Opens the render pass for a terrain pass (main colour/depth views given), or null for Sodium's own. */
		Object openPass(Object encoder, Object terrainPass, Object colorView, Object depthView);

		/** Binds the pack's extra textures and uniforms after Sodium bound its own (atlas = the block atlas view). */
		void bind(Object renderPass, Object terrainPass, Object atlasView);

		/**
		 * 26.3: Sodium sets a compiled pipeline on a pass the game opened - sets the pack's pipeline for this terrain pass
		 * (shadow or camera) on {@code renderPass} instead of {@code original} (Sodium's RenderPipeline); false = not ours.
		 */
		default boolean bindPipeline(Object renderPass, Object terrainPass, Object original) {
			return false;
		}

		// ---- the pack's shadow program (VeloShadowSodiumMixin draws the chunk meshes once more for it) ----

		/** Whether the pack draws its own shadow map this frame. */
		default boolean shadowWanted() {
			return false;
		}

		/** Half the shadowed area's size in blocks (which sections the shadow pass draws). */
		default float shadowRadius() {
			return 0f;
		}

		/** Start of the shadow pass: clears the pack's shadow targets and fills the matrices Sodium gets. */
		default void shadowBegin(Object encoder, org.joml.Matrix4f projection, org.joml.Matrix4f view) {
		}

		default Object shadowPipeline(Object terrainPass, Object original) {
			return original;
		}

		default Object openShadowPass(Object encoder, Object terrainPass) {
			return null;
		}

		default void bindShadow(Object renderPass, Object terrainPass, Object atlasView) {
		}

		default void shadowEnd(boolean ok) {
		}
	}

	/** Inside the pack's shadow pass (Sodium's draws go to the pack's shadow map, with the pack's shadow pipeline). */
	public static volatile boolean shadowRendering;

	/**
	 * 26.3: the pack drew this frame's opaque terrain into its own G-buffer pass before the game's main pass opened
	 * (VeloShadowPackTerrainMixin), so Sodium's own opaque and translucent draws are skipped (the pack's water follows
	 * after the main pass). Render thread only.
	 */
	public static boolean terrainReplaced;
	/** 26.3: inside one of the pack's own terrain passes (Sodium's draw must go through). */
	public static boolean packDrawing;
	/** 26.3: the game's main level pass is open (its render-type draws are the pack's to take). Render thread only. */
	public static boolean mainPassOpen;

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

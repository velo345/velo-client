package net.veloclient.velo.shaderpack;

import java.util.List;
import java.util.Map;

/**
 * A program pair translated to Vulkan GLSL 4.50 plus everything the runtime needs to build its pipeline.
 *
 * @param name             program name ("composite1")
 * @param kind             how the vertex stage is fed
 * @param vertex           vertex GLSL, starts with {@code #version 450}
 * @param fragment         fragment GLSL, starts with {@code #version 450}
 * @param uniforms         members of {@code VeloPackUniforms} (identical block in both stages), std140 offsets
 * @param uniformBlockSize block size in bytes (0 = the program declares no uniforms and no block is emitted)
 * @param samplers         samplers of both stages, deduped by name
 * @param drawBuffers      colour buffer index for each fragment output location 0..n-1
 * @param bufferFormats    {@code colortexN -> RGBA16F} etc. (legacy names mapped to colortexN)
 * @param constants        other recognised {@code const} settings (shadowMapResolution, colortexNClear, ...)
 * @param warnings         things replaced or not supported; entries starting with {@code "unsupported: "} mean the
 *                         program cannot run on this target even though it may compile
 */
public record TranslatedProgram(String name, Translator.Kind kind, String vertex, String fragment, List<UniformDecl> uniforms,
		int uniformBlockSize, List<SamplerDecl> samplers, int[] drawBuffers, Map<String, String> bufferFormats,
		Map<String, String> constants, List<String> warnings) {

	/** Name of the single uniform block both stages declare. */
	public static final String BLOCK_NAME = "VeloPackUniforms";

	/** True when no warning marks the program as unsupported on this target. */
	public boolean supported() {
		for (String w : warnings) {
			if (w.startsWith("unsupported: ")) return false;
		}
		return true;
	}
}

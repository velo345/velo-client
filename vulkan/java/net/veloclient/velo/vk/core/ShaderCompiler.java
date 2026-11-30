package net.veloclient.velo.vk.core;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

/** Vulkan GLSL to SPIR-V (shaderc). */
public final class ShaderCompiler implements AutoCloseable {

	private final long compiler = Shaderc.shaderc_compiler_initialize();
	private final long options = Shaderc.shaderc_compile_options_initialize();

	public ShaderCompiler() {
		Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
		Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
	}

	/** The SPIR-V (the caller frees it with {@code MemoryUtil.memFree}). */
	public ByteBuffer compile(String glsl, boolean vertex, String name) {
		long result = Shaderc.shaderc_compile_into_spv(compiler, glsl,
				vertex ? Shaderc.shaderc_vertex_shader : Shaderc.shaderc_fragment_shader, name, "main", options);
		try {
			if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
				throw new IllegalStateException(name + ": " + Shaderc.shaderc_result_get_error_message(result));
			}
			ByteBuffer code = Shaderc.shaderc_result_get_bytes(result);
			ByteBuffer copy = MemoryUtil.memAlloc(code.remaining());
			copy.put(code).flip();
			return copy;
		} finally {
			Shaderc.shaderc_result_release(result);
		}
	}

	@Override
	public void close() {
		Shaderc.shaderc_compile_options_release(options);
		Shaderc.shaderc_compiler_release(compiler);
	}
}

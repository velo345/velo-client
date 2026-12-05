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
		return compile(glsl, vertex ? Shaderc.shaderc_vertex_shader : Shaderc.shaderc_fragment_shader, name);
	}

	/** A geometry shader's SPIR-V (shader packs' .gsh). */
	public ByteBuffer compileGeometry(String glsl, String name) {
		return compile(glsl, Shaderc.shaderc_geometry_shader, name);
	}

	/** A compute shader's SPIR-V (shader packs' compute programs). */
	public ByteBuffer compileCompute(String glsl, String name) {
		return compile(glsl, Shaderc.shaderc_compute_shader, name);
	}

	private ByteBuffer compile(String glsl, int kind, String name) {
		// heap-encoded: pack sources are bigger than LWJGL's thread stack
		ByteBuffer source = MemoryUtil.memUTF8(glsl, false);
		ByteBuffer file = MemoryUtil.memUTF8(name, true);
		ByteBuffer entry = MemoryUtil.memUTF8("main", true);
		long result;
		try {
			result = Shaderc.shaderc_compile_into_spv(compiler, source, kind, file, entry, options);
		} finally {
			MemoryUtil.memFree(source);
			MemoryUtil.memFree(file);
			MemoryUtil.memFree(entry);
		}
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

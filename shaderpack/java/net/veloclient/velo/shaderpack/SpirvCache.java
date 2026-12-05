package net.veloclient.velo.shaderpack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

/**
 * GLSL -> SPIR-V for the pack's programs, off the render thread and kept on disk: the game's own compiler then gets the
 * finished SPIR-V for a source it has seen before (VeloShadersSpirvCacheMixin) instead of running shaderc on the render
 * thread - which is what froze the game for seconds when a big pack was picked.
 *
 * <p>Keyed by the SHA-256 of the exact text the game hands to shaderc (defines already injected), compiled with the
 * game's own options, so a hit is byte-for-byte what the game would have produced. Unknown sources return null and
 * the game compiles them itself as before.
 */
public final class SpirvCache {

	/** Bump when the compile options change (old files then simply stop matching). */
	private static final String VERSION = "1";
	private static final long MAX_DISK_BYTES = 256L << 20;

	private final Path dir;
	private final Map<String, byte[]> memory = new ConcurrentHashMap<>();

	public SpirvCache(Path dir) {
		this.dir = dir;
	}

	public static String key(String source) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			md.update(VERSION.getBytes(StandardCharsets.UTF_8));
			md.update(source.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(md.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** SPIR-V for this exact source (memory, then disk), or null. Any thread. */
	public byte[] lookup(String source) {
		String k = key(source);
		byte[] b = memory.get(k);
		if (b != null) {
			return b;
		}
		Path f = dir.resolve(k + ".spv.gz");
		if (Files.isRegularFile(f)) {
			try (InputStream in = new GZIPInputStream(Files.newInputStream(f))) {
				b = in.readAllBytes();
				if (b.length >= 20 && b.length % 4 == 0) {
					memory.put(k, b);
					return b;
				}
			} catch (IOException ignored) {
				// unreadable: compile again
			}
		}
		return null;
	}

	public boolean has(String source) {
		return lookup(source) != null;
	}

	/** Drops the in-memory copies (the disk files stay). */
	public void releaseMemory() {
		memory.clear();
	}

	/** One shaderc compiler per worker thread, the game's options. */
	public static final class Compiler implements AutoCloseable {
		private final long compiler = Shaderc.shaderc_compiler_initialize();
		private final long options = Shaderc.shaderc_compile_options_initialize();

		public Compiler() {
			Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, 4202496);
			Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
			Shaderc.shaderc_compile_options_set_auto_map_locations(options, true);
			Shaderc.shaderc_compile_options_set_generate_debug_info(options);
			Shaderc.shaderc_compile_options_set_optimization_level(options, 0);
		}

		/** SPIR-V words, or null when it doesn't compile (the game then reports the error itself). */
		public byte[] compile(String source, boolean fragment, String name) {
			ByteBuffer src = MemoryUtil.memUTF8(source, false);
			ByteBuffer file = MemoryUtil.memUTF8(name, true);
			ByteBuffer entry = MemoryUtil.memUTF8("main", true);
			long r = Shaderc.shaderc_compile_into_spv(compiler, src, fragment ? Shaderc.shaderc_glsl_fragment_shader : Shaderc.shaderc_glsl_vertex_shader,
					file, entry, options);
			try {
				if (Shaderc.shaderc_result_get_compilation_status(r) != Shaderc.shaderc_compilation_status_success) {
					return null;
				}
				ByteBuffer spv = Shaderc.shaderc_result_get_bytes(r);
				byte[] out = new byte[spv.remaining()];
				spv.get(out);
				return out;
			} finally {
				Shaderc.shaderc_result_release(r);
				MemoryUtil.memFree(src);
				MemoryUtil.memFree(file);
				MemoryUtil.memFree(entry);
			}
		}

		@Override
		public void close() {
			Shaderc.shaderc_compile_options_release(options);
			Shaderc.shaderc_compiler_release(compiler);
		}
	}

	/** Compiles (unless cached) and stores it. Returns false when it doesn't compile. Any thread, own compiler. */
	public boolean compile(Compiler compiler, String source, boolean fragment, String name) {
		if (has(source)) {
			return true;
		}
		byte[] spv = compiler.compile(source, fragment, name);
		if (spv == null) {
			return false;
		}
		String k = key(source);
		memory.put(k, spv);
		try {
			Files.createDirectories(dir);
			Path tmp = Files.createTempFile(dir, k, ".tmp");
			try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
				out.write(spv);
			}
			Files.move(tmp, dir.resolve(k + ".spv.gz"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException ignored) {
			// memory only this time
		}
		return true;
	}

	/** Keeps the disk cache under its size limit (oldest files go first). */
	public void trim() {
		if (!Files.isDirectory(dir)) {
			return;
		}
		List<Path> files = new ArrayList<>();
		try (Stream<Path> s = Files.list(dir)) {
			s.filter(p -> p.getFileName().toString().endsWith(".gz") || p.getFileName().toString().endsWith(".tmp")).forEach(files::add);
		} catch (IOException e) {
			return;
		}
		files.sort(Comparator.comparingLong(SpirvCache::modified).reversed());
		long total = 0;
		for (Path f : files) {
			long size;
			try {
				size = Files.size(f);
			} catch (IOException e) {
				continue;
			}
			total += size;
			if (total > MAX_DISK_BYTES || f.getFileName().toString().endsWith(".tmp")) {
				try {
					Files.deleteIfExists(f);
				} catch (IOException ignored) {
					// next time
				}
			}
		}
	}

	private static long modified(Path p) {
		try {
			return Files.getLastModifiedTime(p).toMillis();
		} catch (IOException e) {
			return 0;
		}
	}

	/** Marks a file as used now (the size limit drops the least recently used). */
	public void touch(String source) {
		Path f = dir.resolve(key(source) + ".spv.gz");
		try {
			Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
		} catch (IOException ignored) {
			// not on disk
		}
	}
}

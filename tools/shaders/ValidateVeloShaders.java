import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.lwjgl.util.shaderc.Shaderc;

/**
 * Offline check of the Velo Shaders pack (26.2): resolves #moj_import like the game (the pack's includes first, then
 * the vanilla / Sodium ones extracted to a folder) and compiles with the game's shaderc options (Vulkan 1.2 target,
 * auto-bound uniforms, auto-mapped locations). Sodium's terrain shaders get the defines Sodium sets for each pass.
 *
 * <pre>
 *   java -cp $LWJGL_SHADERC_CP tools/shaders/ValidateVeloShaders.java PACK_ASSETS_DIR VANILLA_SHADERS_DIR SODIUM_SHADERS_DIR
 * </pre>
 * PACK_ASSETS_DIR = .../velo_shaders_26_2/assets, the other two hold minecraft/shaders and sodium/shaders from the jars.
 */
public class ValidateVeloShaders {

	static Path pack;
	static Path vanilla;
	static Path sodium;

	static String resolve(String ns, String name) throws Exception {
		Path[] roots = {pack.resolve(ns).resolve("shaders/include").resolve(name),
				(ns.equals("sodium") ? sodium : vanilla).resolve(ns).resolve("shaders/include").resolve(name)};
		for (Path p : roots) {
			if (Files.exists(p)) {
				return Files.readString(p);
			}
		}
		throw new IllegalStateException("include not found: " + ns + ":" + name);
	}

	static final Pattern IMPORT = Pattern.compile("^#moj_import <([a-z0-9_.-]+):([a-z0-9_./-]+)>\\s*$", Pattern.MULTILINE);

	static String expand(String src, Set<String> seen, boolean top) throws Exception {
		StringBuilder out = new StringBuilder();
		Matcher m = IMPORT.matcher(src);
		int last = 0;
		while (m.find()) {
			out.append(src, last, m.start());
			String key = m.group(1) + ":" + m.group(2);
			if (seen.add(key)) {
				String inc = resolve(m.group(1), m.group(2));
				// included files' own #version line goes away, like the game's preprocessor
				inc = inc.replaceFirst("(?m)^#version[^\n]*\n", "");
				out.append(expand(inc, seen, false));
			}
			last = m.end();
		}
		out.append(src.substring(last));
		return out.toString();
	}

	static String withDefines(String src, List<String> defines) {
		int nl = src.indexOf('\n');
		StringBuilder d = new StringBuilder("\n#define gl_VertexID gl_VertexIndex\n#define gl_InstanceID gl_InstanceIndex\n");
		for (String def : defines) {
			d.append("#define ").append(def.replace('=', ' ')).append('\n');
		}
		return src.substring(0, nl) + d + src.substring(nl + 1);
	}

	public static void main(String[] a) throws Exception {
		pack = Path.of(a[0]);
		vanilla = Path.of(a[1]);
		sodium = Path.of(a[2]);
		long c = Shaderc.shaderc_compiler_initialize();
		long o = Shaderc.shaderc_compile_options_initialize();
		Shaderc.shaderc_compile_options_set_target_env(o, Shaderc.shaderc_target_env_vulkan, 4202496);
		Shaderc.shaderc_compile_options_set_auto_bind_uniforms(o, true);
		Shaderc.shaderc_compile_options_set_auto_map_locations(o, true);
		List<Object[]> jobs = new ArrayList<>();
		try (var files = Files.walk(pack)) {
			for (Path f : (Iterable<Path>) files.sorted()::iterator) {
				String n = f.toString();
				if (!(n.endsWith(".vsh") || n.endsWith(".fsh")) || n.contains("/include/")) {
					continue;
				}
				if (n.contains("/sodium/")) {
					jobs.add(new Object[] {f, List.of("USE_VERTEX_COMPRESSION", "USE_FOG")});
					jobs.add(new Object[] {f, List.of("USE_VERTEX_COMPRESSION", "USE_FOG", "ALPHA_CUTOUT=0.5")});
					jobs.add(new Object[] {f, List.of("USE_VERTEX_COMPRESSION", "USE_FOG", "ALPHA_CUTOUT=0.01")});
				} else if (n.endsWith("entity.fsh") || n.endsWith("entity.vsh")) {
					jobs.add(new Object[] {f, List.of("ALPHA_CUTOUT=0.1", "PER_FACE_LIGHTING")});
					jobs.add(new Object[] {f, List.of("EMISSIVE", "NO_OVERLAY", "NO_CARDINAL_LIGHTING")});
				} else {
					jobs.add(new Object[] {f, List.of()});
				}
			}
		}
		int bad = 0;
		for (Object[] job : jobs) {
			Path f = (Path) job[0];
			@SuppressWarnings("unchecked")
			List<String> defs = (List<String>) job[1];
			String src = withDefines(expand(Files.readString(f), new HashSet<>(), true), defs);
			int kind = f.toString().endsWith(".vsh") ? Shaderc.shaderc_glsl_vertex_shader : Shaderc.shaderc_glsl_fragment_shader;
			long r = Shaderc.shaderc_compile_into_spv(c, src, kind, f.getFileName().toString(), "main", o);
			int st = Shaderc.shaderc_result_get_compilation_status(r);
			if (st != 0) {
				bad++;
				System.out.println("FAIL " + pack.relativize(f) + " " + defs + ":\n" + Shaderc.shaderc_result_get_error_message(r));
			}
			Shaderc.shaderc_result_release(r);
		}
		System.out.println(jobs.size() - bad + "/" + jobs.size() + " compile");
	}
}

package net.veloclient.velo.shaderpack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lwjgl.util.shaderc.Shaderc;

/**
 * Offline coverage check: translates every program of a pack and compiles it with shaderc exactly like Minecraft 26.2
 * does (Vulkan 1.2 target, auto bind uniforms, auto map locations, {@code gl_VertexID/gl_InstanceID} defines after
 * {@code #version}).
 *
 * <pre>
 * Usage (no Gradle needed):
 *   L=~/.minecraft/libraries/org/lwjgl
 *   CP=$L/lwjgl/3.4.1/lwjgl-3.4.1.jar:$L/lwjgl/3.4.1/lwjgl-3.4.1-natives-linux.jar:\
 *      $L/lwjgl-shaderc/3.4.1/lwjgl-shaderc-3.4.1.jar:$L/lwjgl-shaderc/3.4.1/lwjgl-shaderc-3.4.1-natives-linux.jar
 *   javac --release 21 -d OUT -cp $CP $(find shaderpack/java -name '*.java')
 *   java -cp OUT:$CP net.veloclient.velo.shaderpack.CoverageTool [--dump DIR] [--warnings] [--only NAME] PACK...
 *
 * PACK is a pack folder or zip. Programs come from world0/ when the pack has it, else from the root.
 * Output: one line per program (OK / UNSUP reason / FAIL stage: first error), then a summary per pack.
 * --dump writes the translated sources to DIR/&lt;pack&gt;/&lt;program&gt;.{vsh,fsh} for reading the errors.
 * --set NAME=VALUE overrides a pack option (repeatable); --world world-1 picks another dimension folder;
 * --toggles on|off forces every boolean option (stress test of the other code paths);
 * --all also checks programs shaders.properties disables; --warnings prints warnings, formats and constants.
 * </pre>
 */
public final class CoverageTool {
	private CoverageTool() {
	}

	private static final class Tally {
		int ok;
		int total;
	}

	public static void main(String[] args) throws Exception {
		Path dump = null;
		boolean warnings = false;
		String only = null;
		String worldArg = null;
		boolean all = false;
		String toggles = null;
		Map<String, String> sets = new LinkedHashMap<>();
		List<Path> packs = new ArrayList<>();
		for (int i = 0; i < args.length; i++) {
			switch (args[i]) {
				case "--dump" -> dump = Path.of(args[++i]);
				case "--warnings" -> warnings = true;
				case "--only" -> only = args[++i];
				case "--world" -> worldArg = args[++i];
				case "--all" -> all = true;
				case "--toggles" -> toggles = args[++i];
				case "--set" -> {
					String[] kv = args[++i].split("=", 2);
					sets.put(kv[0], kv.length > 1 ? kv[1] : "");
				}
				default -> packs.add(Path.of(args[i]));
			}
		}
		long compiler = Shaderc.shaderc_compiler_initialize();
		long opts = Shaderc.shaderc_compile_options_initialize();
		Shaderc.shaderc_compile_options_set_target_env(opts, Shaderc.shaderc_target_env_vulkan, 4202496);
		Shaderc.shaderc_compile_options_set_auto_bind_uniforms(opts, true);
		Shaderc.shaderc_compile_options_set_auto_map_locations(opts, true);
		List<String> summary = new ArrayList<>();
		for (Path packPath : packs) {
			try (PackSource src = PackSource.open(packPath)) {
				PackOptions options = PackOptions.collect(src);
				if (toggles != null) {
					for (PackOptions.Option o : options.options().values()) {
						if (o.toggle()) options.set(o.name(), String.valueOf(toggles.equals("on")));
					}
				}
				sets.forEach(options::set);
				PackProperties props = PackProperties.load(src, options);
				Map<String, String> imageFormats = new LinkedHashMap<>();
				for (LoadedPack.Image im : LoadedPack.parseImages(props.raw(), new ArrayList<>())) {
					imageFormats.put(im.name(), im.internalFormat());
				}
				for (int i = 0; i < 16; i++) {
					imageFormats.putIfAbsent("colorimg" + i, "rgba16f");
				}
				Translator translator = new Translator(props.customUniforms().keySet()).imageFormats(imageFormats);
				Preprocessor pre = new Preprocessor(options);
				String world = worldArg != null ? (src.hasFolder(worldArg) ? worldArg : "") : src.hasFolder("world0") ? "world0" : "";
				Map<String, Tally> tallies = new LinkedHashMap<>();
				for (String c : List.of("fullscreen", "gbuffers", "shadow", "not planned")) tallies.put(c, new Tally());
				System.out.println("== " + src.name() + " (" + (world.isEmpty() ? "root" : world) + ", " + options.options().size() + " options)");
				for (String name : src.programNames(world)) {
					if (only != null && !name.equals(only)) continue;
					String category = category(name);
					String label = String.format("  %-34s", name);
					String key = world.isEmpty() ? name : world + "/" + name;
					if (!all && !props.programEnabled(key)) {
						System.out.println(label + "SKIP disabled in shaders.properties");
						continue;
					}
					Tally tally = tallies.get(category);
					String vshPath = src.programPath(name, "vsh", world);
					String fshPath = src.programPath(name, "fsh", world);
					String gshPath = src.programPath(name, "gsh", world);
					String cshPath = src.programPath(name, "csh", world);
					if (cshPath != null) {
						tally.total++;
						try {
							TranslatedProgram cp = translator.translateCompute(name + ".csh", pre.expand(src, cshPath), PackOptions.ENVIRONMENT);
							if (dump != null) {
								Path dir = dump.resolve(src.name());
								Files.createDirectories(dir);
								Files.writeString(dir.resolve(name + ".csh"), cp.fragment());
							}
							String cerr = compile(compiler, opts, cp.fragment(), Shaderc.shaderc_glsl_compute_shader, name + ".csh");
							List<String> cu = new ArrayList<>();
							for (String w : cp.warnings()) {
								if (w.startsWith("unsupported: ")) cu.add(w.substring(13));
							}
							if (cerr != null) {
								System.out.println(String.format("  %-34s", name + ".csh") + "FAIL compute: " + cerr);
							} else if (!cu.isEmpty()) {
								System.out.println(String.format("  %-34s", name + ".csh") + "UNSUP " + String.join("; ", cu));
							} else {
								tally.ok++;
								System.out.println(String.format("  %-34s", name + ".csh") + "OK  " + LoadedPack.dispatch(cp.fragment()));
							}
						} catch (RuntimeException e) {
							System.out.println(String.format("  %-34s", name + ".csh") + "FAIL translate: " + e.getMessage());
						}
					}
					if (vshPath == null || fshPath == null) {
						if (cshPath != null) {
							continue;
						} else {
							System.out.println(label + "SKIP missing " + (vshPath == null ? "vsh" : "fsh"));
						}
						continue;
					}
					tally.total++;
					TranslatedProgram tp;
					try {
						tp = translator.translate(name, pre.expand(src, vshPath), gshPath == null ? null : pre.expand(src, gshPath),
								pre.expand(src, fshPath), Translator.kindOf(name), PackOptions.ENVIRONMENT);
					} catch (RuntimeException e) {
						System.out.println(label + "FAIL translate: " + e.getMessage());
						continue;
					}
					if (dump != null) {
						Path dir = dump.resolve(src.name());
						Files.createDirectories(dir);
						Files.writeString(dir.resolve(name + ".vsh"), gameSource(tp.vertex()));
						Files.writeString(dir.resolve(name + ".fsh"), gameSource(tp.fragment()));
						if (tp.geometry() != null) Files.writeString(dir.resolve(name + ".gsh"), gameSource(tp.geometry()));
					}
					String err = compile(compiler, opts, tp.vertex(), Shaderc.shaderc_glsl_vertex_shader, name + ".vsh");
					String stage = "vertex";
					if (err == null && tp.geometry() != null) {
						err = compile(compiler, opts, tp.geometry(), Shaderc.shaderc_glsl_geometry_shader, name + ".gsh");
						stage = "geometry";
					}
					if (err == null) {
						err = compile(compiler, opts, tp.fragment(), Shaderc.shaderc_glsl_fragment_shader, name + ".fsh");
						stage = "fragment";
					}
					List<String> unsupported = new ArrayList<>();
					for (String w : tp.warnings()) {
						if (w.startsWith("unsupported: ")) unsupported.add(w.substring(13));
					}
					if (err != null) {
						System.out.println(label + "FAIL " + stage + ": " + err);
					} else if (!unsupported.isEmpty()) {
						System.out.println(label + "UNSUP " + String.join("; ", unsupported));
					} else {
						tally.ok++;
						System.out.println(label + "OK  (" + tp.uniforms().size() + " uniforms, " + tp.uniformBlockSize() + " B, "
								+ tp.samplers().size() + " samplers, drawBuffers " + java.util.Arrays.toString(tp.drawBuffers()) + ")");
					}
					java.util.List<java.util.Set<String>> formats = err == null ? WRAP_FORMATS.getOrDefault(name, ENTITY_PROGRAMS.contains(name)
							? java.util.List.of(java.util.Set.of("Position", "Color", "UV0", "UV1", "UV2", "Normal")) : java.util.List.of())
							: java.util.List.of();
					for (java.util.Set<String> attrs : formats) {
						// the same program wrapped for one of the game's vertex formats (what the runtime draws entities / the sky with)
						boolean overlay = attrs.contains("UV1");
						String wv = EntityWrapper.wrapVertex(tp.vertex(), attrs, overlay, name.contains("glint"));
						String wf = EntityWrapper.wrapFragment(tp.fragment(), tp.vertex(), true);
						String werr = compile(compiler, opts, wv, Shaderc.shaderc_glsl_vertex_shader, name + "_entity.vsh");
						if (werr == null) werr = compile(compiler, opts, wf, Shaderc.shaderc_glsl_fragment_shader, name + "_entity.fsh");
						System.out.println("      wrapped " + new java.util.TreeSet<>(attrs) + ": " + (werr == null ? "OK" : "FAIL " + werr));
						if (dump != null) {
							Path dir = dump.resolve(src.name());
							Files.writeString(dir.resolve(name + "_entity.vsh"), gameSource(wv));
							Files.writeString(dir.resolve(name + "_entity.fsh"), gameSource(wf));
						}
					}
					if (warnings) {
						for (String w : tp.warnings()) System.out.println("      - " + w);
						if (!tp.bufferFormats().isEmpty()) System.out.println("      formats " + tp.bufferFormats());
						if (!tp.constants().isEmpty()) System.out.println("      consts " + tp.constants());
					}
				}
				StringBuilder s = new StringBuilder(String.format("%-16s", src.name()));
				tallies.forEach((k, t) -> {
					if (t.total > 0) s.append(String.format("  %s %d/%d", k, t.ok, t.total));
				});
				summary.add(s.toString());
			}
		}
		System.out.println();
		System.out.println("Summary (ok/total):");
		summary.forEach(System.out::println);
		Shaderc.shaderc_compile_options_release(opts);
		Shaderc.shaderc_compiler_release(compiler);
	}

	/** Programs the runtime draws the game's own geometry with (entities, block entities, hand, glint, eyes). */
	private static final java.util.Set<String> ENTITY_PROGRAMS = java.util.Set.of("gbuffers_entities", "gbuffers_entities_translucent",
			"gbuffers_block", "gbuffers_block_translucent", "gbuffers_hand", "gbuffers_hand_water", "gbuffers_armor_glint", "gbuffers_spidereyes",
			"gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

	/** The sky's vertex formats (sky disc / stars: position; sunset: + colour; sun, moon: + texture; end sky: all three). */
	private static final java.util.Map<String, java.util.List<java.util.Set<String>>> WRAP_FORMATS = java.util.Map.of(
			"gbuffers_skybasic", java.util.List.of(java.util.Set.of("Position"), java.util.Set.of("Position", "Color")),
			"gbuffers_skytextured", java.util.List.of(java.util.Set.of("Position", "UV0"), java.util.Set.of("Position", "UV0", "Color")));

	private static String category(String name) {
		if (name.startsWith("dh_") || name.startsWith("voxy") || name.startsWith("clrwl")) return "not planned";
		return switch (Translator.kindOf(name)) {
			case FULLSCREEN, COMPUTE -> "fullscreen";
			case SHADOW -> "shadow";
			case GBUFFERS -> name.startsWith("gbuffers_") ? "gbuffers" : "not planned";
		};
	}

	/** What the game hands to shaderc: its two defines right after the #version line. */
	static String gameSource(String glsl) {
		int nl = glsl.indexOf('\n');
		return glsl.substring(0, nl + 1) + "#define gl_VertexID gl_VertexIndex\n#define gl_InstanceID gl_InstanceIndex\n" + glsl.substring(nl + 1);
	}

	/** Returns null on success, else the first error line plus the offending source line. */
	private static String compile(long compiler, long opts, String glsl, int kind, String file) {
		String src = gameSource(glsl);
		// the source is too big for LWJGL's thread stack (packs inline ~100 KB of includes): heap-encode it
		java.nio.ByteBuffer srcBuf = org.lwjgl.system.MemoryUtil.memUTF8(src, false);
		java.nio.ByteBuffer fileBuf = org.lwjgl.system.MemoryUtil.memUTF8(file, true);
		java.nio.ByteBuffer entryBuf = org.lwjgl.system.MemoryUtil.memUTF8("main", true);
		long r = Shaderc.shaderc_compile_into_spv(compiler, srcBuf, kind, fileBuf, entryBuf, opts);
		org.lwjgl.system.MemoryUtil.memFree(srcBuf);
		org.lwjgl.system.MemoryUtil.memFree(fileBuf);
		org.lwjgl.system.MemoryUtil.memFree(entryBuf);
		try {
			if (Shaderc.shaderc_result_get_compilation_status(r) == Shaderc.shaderc_compilation_status_success) return null;
			String msg = Shaderc.shaderc_result_get_error_message(r);
			if (msg == null) return "unknown error";
			String first = null;
			for (String line : msg.split("\n")) {
				if (line.contains("error")) {
					first = line;
					break;
				}
			}
			if (first == null) first = msg.split("\n")[0];
			first = first.replace(file + ":", "");
			// show the source line: numbers after "#line 1" count from the pack body
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d+): ").matcher(first);
			if (m.find()) {
				int n = Integer.parseInt(m.group(1));
				String[] lines = src.split("\n", -1);
				int base = -1;
				for (int i = 0; i < lines.length; i++) {
					if (lines[i].equals("#line 1")) {
						base = i + 1;
						break;
					}
				}
				int idx = base >= 0 ? base + n - 1 : n - 1;
				if (idx >= 0 && idx < lines.length) first += "   | " + lines[idx].strip();
			}
			return first.strip();
		} finally {
			Shaderc.shaderc_result_release(r);
		}
	}
}

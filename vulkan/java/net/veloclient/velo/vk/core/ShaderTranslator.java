package net.veloclient.velo.vk.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns one of Minecraft's OpenGL shader pairs into Vulkan GLSL that behaves the same.
 *
 * <p>Conventions of the renderer this feeds (so nothing in a shader has to be flipped):
 * <ul>
 * <li>Render targets keep OpenGL's memory layout (row 0 = bottom): no viewport flip, texture coordinates,
 * {@code gl_FragCoord} and scissors mean what they mean in OpenGL. Only the final copy to the screen flips.</li>
 * <li>Clip depth: OpenGL's -1..1 is mapped to Vulkan's 0..1 at the end of the vertex shader.</li>
 * </ul>
 * OpenGL links stages by name; Vulkan needs numbers, so locations and bindings are assigned here by name, the same
 * for both stages.
 */
public final class ShaderTranslator {

	/**
	 * Both stages as Vulkan GLSL, and where every named thing went. {@code samplers} holds image samplers and texel
	 * buffers; {@code texelBuffers} names the ones that are texel buffers, {@code cubeSamplers} the cube maps.
	 */
	public record Program(String vertex, String fragment, Map<String, Integer> uniformBlocks, Map<String, Integer> samplers,
			Set<String> texelBuffers, Set<String> cubeSamplers, Map<String, Integer> vertexInputs, Set<String> floatInputs,
			Set<String> storageImages, Set<String> storageBuffers, Set<String> volumeSamplers, String geometry) {
	}

	/** A compute shader (shader packs): {@code samplers} also holds its storage images, {@code uniformBlocks} its storage blocks. */
	public record Compute(String source, Map<String, Integer> uniformBlocks, Map<String, Integer> samplers, Set<String> storageImages,
			Set<String> storageBuffers, Set<String> volumeSamplers, Set<String> cubeSamplers) {
	}

	private static final Pattern IMPORT = Pattern.compile("(?m)^[ \\t]*#moj_import[ \\t]*<([a-z0-9_.-]+):([^>]+)>.*$");
	private static final Pattern VERSION = Pattern.compile("(?m)^[ \\t]*#version[ \\t].*$");
	private static final Pattern IN_OUT = Pattern.compile(
			"(?m)^[ \\t]*(?:layout[ \\t]*\\(([^)]*)\\)[ \\t]*)?((?:(?:flat|smooth|noperspective|centroid)[ \\t]+)*)(in|out)[ \\t]+(\\w+)[ \\t]+(\\w+)[ \\t]*;");
	private static final Pattern EXPLICIT_LOCATION = Pattern.compile("location[ \\t]*=[ \\t]*(\\d+)");
	private static final Pattern BLOCK = Pattern.compile("(?m)^[ \\t]*layout[ \\t]*\\([ \\t]*std140[ \\t]*\\)[ \\t]*uniform[ \\t]+(\\w+)");
	private static final Pattern SAMPLER = Pattern.compile("(?m)^[ \\t]*uniform[ \\t]+(?:(?:lowp|mediump|highp)[ \\t]+)?([iu]?sampler\\w+)[ \\t]+(\\w+)[ \\t]*;");
	/** {@code uniform sampler2D a, b;} (shader packs): one declaration per sampler, so each gets its binding. */
	private static final Pattern SAMPLER_LIST = Pattern.compile(
			"(?m)^([ \\t]*uniform[ \\t]+(?:(?:lowp|mediump|highp)[ \\t]+)?[iu]?sampler\\w+)[ \\t]+(\\w+(?:[ \\t]*,[ \\t]*\\w+)+)[ \\t]*;");

	/** {@code layout(rgba16f) writeonly uniform image2D name;} (shader packs' storage images; several may share a line). */
	private static final Pattern IMAGE = Pattern.compile(
			"(?:layout[ \\t]*\\(([^)]*)\\)[ \\t]*)?((?:(?:readonly|writeonly|coherent|volatile|restrict)[ \\t]+)*)uniform[ \\t]+"
					+ "((?:(?:readonly|writeonly|coherent|volatile|restrict|lowp|mediump|highp)[ \\t]+)*)([iu]?image\\w+)[ \\t]+(\\w+)[ \\t]*;");
	/** {@code layout(std430) [qualifiers] buffer Name} (shader packs' storage buffers). */
	private static final Pattern STORAGE_BLOCK = Pattern.compile("layout[ \\t]*\\([ \\t]*std430[ \\t]*\\)([^;{]*?)\\bbuffer[ \\t]+(\\w+)");

	private ShaderTranslator() {
	}

	/**
	 * @param includes     "namespace:path" of a {@code #moj_import} to its source
	 * @param defines      pipeline defines, name to value ("" for a flag)
	 * @param vertexInputs attribute names in vertex-format order: their index becomes the location
	 */
	public static Program translate(String vertex, String fragment, Function<String, String> includes, Map<String, String> defines,
			List<String> vertexInputs) {
		return translate(vertex, null, fragment, includes, defines, vertexInputs);
	}

	/**
	 * With a geometry stage between ({@code geometry} may be null): its interfaces keep the locations they give (shader
	 * packs' translated sources), and it, not the vertex stage, maps the clip depth to Vulkan's.
	 */
	public static Program translate(String vertex, String geometry, String fragment, Function<String, String> includes,
			Map<String, String> defines, List<String> vertexInputs) {
		String vs = splitSamplers(expand(vertex, includes, new HashSet<>()));
		String gs = geometry == null ? null : splitSamplers(VERSION.matcher(expand(geometry, includes, new HashSet<>())).replaceAll(""));
		String fs = splitSamplers(expand(fragment, includes, new HashSet<>()));
		Map<String, Integer> blocks = new LinkedHashMap<>();
		Map<String, Integer> samplers = new LinkedHashMap<>();
		Set<String> texelBuffers = new HashSet<>();
		Set<String> cubeSamplers = new HashSet<>();
		Set<String> images = new HashSet<>();
		Set<String> storage = new HashSet<>();
		Set<String> volumes = new HashSet<>();
		int[] binding = {0};
		for (String source : gs == null ? new String[] {vs, fs} : new String[] {vs, gs, fs}) {
			collect(source, binding, blocks, samplers, texelBuffers, cubeSamplers, images, storage, volumes);
		}
		Map<String, Integer> inputs = new LinkedHashMap<>();
		for (int i = 0; i < vertexInputs.size(); i++) {
			inputs.put(vertexInputs.get(i), i);
		}
		Map<String, Integer> varyings = new LinkedHashMap<>();
		// inputs the shader reads as floating point (an integer vertex attribute then has to be converted)
		Set<String> floatInputs = new HashSet<>();
		for (Matcher m = IN_OUT.matcher(vs); m.find(); ) {
			if (m.group(3).equals("in") && (m.group(4).equals("float") || m.group(4).startsWith("vec"))) {
				floatInputs.add(m.group(5));
			}
		}
		vs = numberVaryings(vs, true, inputs, varyings);
		fs = numberVaryings(fs, false, inputs, varyings);
		vs = bind(vs, blocks, samplers);
		fs = bind(fs, blocks, samplers);
		if (gs != null) {
			gs = header(defines) + GEOMETRY_EMIT + bind(gs, blocks, samplers);
			return new Program(header(defines) + vs, header(defines) + fs, blocks, samplers, texelBuffers, cubeSamplers, inputs, floatInputs,
					images, storage, volumes, gs);
		}
		vs = vs.replaceFirst("void[ \\t\\r\\n]+main[ \\t\\r\\n]*\\([ \\t\\r\\n]*(?:void)?[ \\t\\r\\n]*\\)", "void velo_vk_main()")
				+ "\nvoid main() {\n    velo_vk_main();\n    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n}\n";
		return new Program(header(defines) + vs, header(defines) + fs, blocks, samplers, texelBuffers, cubeSamplers, inputs, floatInputs,
				images, storage, volumes, null);
	}

	/** Every vertex a geometry stage emits gets Vulkan's clip depth (0..w), as the vertex stage does without one. */
	private static final String GEOMETRY_EMIT = "void velo_vk_emit() {\n    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n"
			+ "    EmitVertex();\n}\n#define EmitVertex() velo_vk_emit()\n";

	/** A shader pack's compute program: bindings numbered by name like {@link #translate}'s, set 0. */
	public static Compute translateCompute(String source) {
		String cs = splitSamplers(VERSION.matcher(source).replaceAll(""));
		Map<String, Integer> blocks = new LinkedHashMap<>();
		Map<String, Integer> samplers = new LinkedHashMap<>();
		Set<String> cubes = new HashSet<>();
		Set<String> images = new HashSet<>();
		Set<String> storage = new HashSet<>();
		Set<String> volumes = new HashSet<>();
		collect(cs, new int[] {0}, blocks, samplers, new HashSet<>(), cubes, images, storage, volumes);
		cs = bind(cs, blocks, samplers);
		return new Compute("#version 450\n#define sampler velo_sampler\n" + cs, blocks, samplers, images, storage, volumes, cubes);
	}

	private static void collect(String source, int[] binding, Map<String, Integer> blocks, Map<String, Integer> samplers, Set<String> texelBuffers,
			Set<String> cubeSamplers, Set<String> images, Set<String> storage, Set<String> volumes) {
		for (Matcher m = BLOCK.matcher(source); m.find(); ) {
			blocks.computeIfAbsent(m.group(1), k -> binding[0]++);
		}
		for (Matcher m = STORAGE_BLOCK.matcher(source); m.find(); ) {
			blocks.computeIfAbsent(m.group(2), k -> binding[0]++);
			storage.add(m.group(2));
		}
		for (Matcher m = SAMPLER.matcher(source); m.find(); ) {
			samplers.computeIfAbsent(m.group(2), k -> binding[0]++);
			if (m.group(1).endsWith("samplerBuffer")) {
				texelBuffers.add(m.group(2));
			} else if (m.group(1).contains("samplerCube")) {
				cubeSamplers.add(m.group(2));
			} else if (m.group(1).contains("3D")) {
				volumes.add(m.group(2));
			}
		}
		for (Matcher m = IMAGE.matcher(source); m.find(); ) {
			samplers.computeIfAbsent(m.group(5), k -> binding[0]++);
			images.add(m.group(5));
		}
	}

	private static String header(Map<String, String> defines) {
		StringBuilder b = new StringBuilder("#version 450\n#extension GL_ARB_separate_shader_objects : enable\n"
				// Vulkan's names for OpenGL's counters; "sampler" is a type name in Vulkan GLSL
				+ "#define gl_VertexID gl_VertexIndex\n#define gl_InstanceID gl_InstanceIndex\n#define sampler velo_sampler\n");
		defines.forEach((k, v) -> b.append("#define ").append(k).append(' ').append(v).append('\n'));
		return b.toString();
	}

	private static String splitSamplers(String source) {
		Matcher m = SAMPLER_LIST.matcher(source);
		if (!m.find()) {
			return source;
		}
		m.reset();
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			StringBuilder each = new StringBuilder();
			for (String name : m.group(2).split("[ \\t]*,[ \\t]*")) {
				each.append(m.group(1)).append(' ').append(name.trim()).append(";\n");
			}
			m.appendReplacement(out, Matcher.quoteReplacement(each.toString()));
		}
		m.appendTail(out);
		return out.toString();
	}

	private static String expand(String source, Function<String, String> includes, Set<String> seen) {
		String body = VERSION.matcher(source).replaceAll("");
		Matcher m = IMPORT.matcher(body);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			String id = m.group(1) + ":" + m.group(2);
			String inner = "";
			if (seen.add(id)) {
				String included = includes.apply(id);
				if (included == null) {
					throw new IllegalArgumentException("missing shader include " + id);
				}
				inner = expand(included, includes, seen);
			}
			m.appendReplacement(out, Matcher.quoteReplacement(inner));
		}
		m.appendTail(out);
		return out.toString();
	}

	private static String numberVaryings(String source, boolean isVertex, Map<String, Integer> inputs, Map<String, Integer> varyings) {
		Matcher m = IN_OUT.matcher(source);
		StringBuilder out = new StringBuilder();
		List<String> fragmentOutputs = new ArrayList<>();
		while (m.find()) {
			String layout = m.group(1), qualifiers = m.group(2), direction = m.group(3), type = m.group(4), name = m.group(5);
			int location;
			if (isVertex && direction.equals("in")) {
				Integer known = inputs.get(name);
				if (known == null) {
					// an attribute the vertex format doesn't provide: OpenGL reads its default, so make it that constant
					m.appendReplacement(out, Matcher.quoteReplacement("const " + type + " " + name + " = " + defaultValue(type) + ";"));
					continue;
				}
				location = known;
			} else if (isVertex || direction.equals("in")) {
				// a varying that says where it goes (shader packs' translated sources) keeps that place in both stages
				Matcher given = layout == null ? null : EXPLICIT_LOCATION.matcher(layout);
				if (given != null && given.find()) {
					location = Integer.parseInt(given.group(1));
					varyings.putIfAbsent(name, location);
				} else {
					location = varyings.computeIfAbsent(name, k -> nextLocation(varyings));
				}
				int end = location + slots(type);
				varyings.merge(END, end, Math::max);
			} else {
				// a fragment output that says where it goes (shader packs' multiple targets) keeps that place
				Matcher given = layout == null ? null : EXPLICIT_LOCATION.matcher(layout);
				location = given != null && given.find() ? Integer.parseInt(given.group(1)) : fragmentOutputs.size();
				fragmentOutputs.add(name);
			}
			m.appendReplacement(out, Matcher.quoteReplacement(
					"layout(location = " + location + ") " + qualifiers + direction + " " + type + " " + name + ";"));
		}
		m.appendTail(out);
		return out.toString();
	}

	private static String defaultValue(String type) {
		return type.endsWith("vec4") ? type + "(0, 0, 0, 1)" : type + "(0)";
	}

	/** Key in the varyings map: the first location after every varying so far. */
	private static final String END = " end";

	private static int nextLocation(Map<String, Integer> used) {
		return used.getOrDefault(END, 0);
	}

	/** Locations a varying of this type takes. */
	private static int slots(String type) {
		return switch (type) {
			case "mat2", "mat2x2", "mat2x3", "mat2x4", "dvec3", "dvec4" -> 2;
			case "mat3", "mat3x2", "mat3x3", "mat3x4" -> 3;
			case "mat4", "mat4x2", "mat4x3", "mat4x4" -> 4;
			default -> 1;
		};
	}

	private static String bind(String source, Map<String, Integer> blocks, Map<String, Integer> samplers) {
		Matcher m = BLOCK.matcher(source);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			m.appendReplacement(out, "layout(std140, set = 0, binding = " + blocks.get(m.group(1)) + ") uniform " + m.group(1));
		}
		m.appendTail(out);
		m = SAMPLER.matcher(out.toString());
		StringBuilder out2 = new StringBuilder();
		while (m.find()) {
			m.appendReplacement(out2, "layout(set = 0, binding = " + samplers.get(m.group(2)) + ") uniform " + m.group(1) + " " + m.group(2) + ";");
		}
		m.appendTail(out2);
		m = STORAGE_BLOCK.matcher(out2.toString());
		StringBuilder out3 = new StringBuilder();
		while (m.find()) {
			m.appendReplacement(out3, Matcher.quoteReplacement("layout(std430, set = 0, binding = " + blocks.get(m.group(2)) + ")" + m.group(1) + "buffer " + m.group(2)));
		}
		m.appendTail(out3);
		m = IMAGE.matcher(out3.toString());
		StringBuilder out4 = new StringBuilder();
		while (m.find()) {
			String format = m.group(1) == null || m.group(1).isBlank() ? "" : m.group(1).trim() + ", ";
			m.appendReplacement(out4, Matcher.quoteReplacement("layout(" + format + "set = 0, binding = " + samplers.get(m.group(5)) + ") "
					+ m.group(2) + "uniform " + m.group(3) + m.group(4) + " " + m.group(5) + ";"));
		}
		m.appendTail(out4);
		return out4.toString();
	}
}

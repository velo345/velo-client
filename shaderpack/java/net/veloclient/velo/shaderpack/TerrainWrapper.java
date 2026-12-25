package net.veloclient.velo.shaderpack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wraps a translated terrain (gbuffers) vertex program for Sodium's chunk vertex format: the program's attributes become
 * globals filled from Sodium's decoded vertex, its main() runs, and its GL-style clip position is turned back into
 * Minecraft's projection. No game code here, so the offline checks compile the result too.
 */
public final class TerrainWrapper {

	private static final Set<String> ATTRIBUTES = Set.of("velo_Vertex", "velo_Color", "velo_MultiTexCoord0", "velo_MultiTexCoord1",
			"velo_MultiTexCoord2", "velo_Normal", "mc_Entity", "mc_midTexCoord", "at_tangent", "at_midBlock", "at_velocity",
			"blockEntityId", "vaPosition", "vaColor", "vaUV0", "vaUV1", "vaUV2", "vaNormal");
	private static final Pattern IN_DECL = Pattern.compile("(?m)^[ \\t]*(?:layout[ \\t]*\\([^)\\n]*\\)[ \\t]*)?(?:flat[ \\t]+)?in[ \\t]+(\\w+)[ \\t]+(\\w+)[ \\t]*;");

	private TerrainWrapper() {
	}

	public static String wrapVertex(String translated, String globalsInclude, String chunkVertexInclude, String entityTable) {
		return wrapVertex(translated, globalsInclude, chunkVertexInclude, entityTable, false);
	}

	/**
	 * {@code shadow}: the pack's shadow program - its clip position stays the pack's own (shadow projection), only the
	 * depth goes from GL's -1..1 to Vulkan's 0..1, so the map holds the GL-convention depth the pack compares against.
	 */
	public static String wrapVertex(String translated, String globalsInclude, String chunkVertexInclude, String entityTable, boolean shadow) {
		String body = translated.replaceFirst("^#version[^\\n]*\\n", "");
		Map<String, String> globals = new HashMap<>();
		Matcher m = IN_DECL.matcher(body);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			if (ATTRIBUTES.contains(m.group(2))) {
				globals.put(m.group(2), m.group(1));
				m.appendReplacement(out, Matcher.quoteReplacement("\n" + m.group(1) + " " + m.group(2) + ";"));
			} else {
				m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
			}
		}
		m.appendTail(out);
		body = out.toString();
		int main = body.lastIndexOf("void main()");
		if (main < 0) {
			throw new IllegalStateException("translated terrain program has no main()");
		}
		body = body.substring(0, main) + "void velo_pack_entry()" + body.substring(main + "void main()".length());
		StringBuilder s = new StringBuilder("#version 450\n#define USE_VERTEX_COMPRESSION\n");
		s.append(globalsInclude).append("\n");
		s.append(chunkVertexInclude).append("\n");
		s.append("layout(push_constant) uniform PC {\n    vec3 u_RegionOffset;\n    int u_CurrentTime;\n    uint u_RegionID;\n};\n");
		s.append("layout(std140) uniform VeloTerrainExtra {\n    mat4 VeloGlProjInv;\n    vec4 VeloScreen;\n};\n");
		s.append(entityTable);
		if (!shadow) {
			s.append(clipDepthOut(translated));
		}
		s.append("const vec3 VELO_FACES[7] = vec3[7](vec3(0.0, 1.0, 0.0), vec3(0.0, -1.0, 0.0), vec3(0.0, 1.0, 0.0), vec3(0.0, 0.0, -1.0), "
				+ "vec3(0.0, 0.0, 1.0), vec3(-1.0, 0.0, 0.0), vec3(1.0, 0.0, 0.0));\n");
		s.append(body).append("\n");
		s.append("void main() {\n");
		s.append("    _vert_init();\n");
		s.append("    vec3 veloRel = vec3((uvec3(_draw_id) >> uvec3(5u, 0u, 2u)) & uvec3(7u, 3u, 7u)) * 16.0;\n");
		s.append("    vec3 veloPos = _vert_position + u_RegionOffset + veloRel;\n");
		s.append("    int veloRaw = int(255.0 - floor(_vert_color.a * 255.0 + 0.5));\n");
		s.append("    int veloCode = veloRaw & 31;\n");
		s.append("    vec3 veloN = VELO_FACES[clamp(veloRaw >> 5, 0, 6)];\n");
		s.append("    vec2 veloUv = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord;\n");
		s.append("    vec4 veloColor = vec4(_vert_color.rgb, 1.0);\n");
		s.append("    vec2 veloLight = _vert_tex_light_coord * 256.0;\n");
		assign(s, globals, "velo_Vertex", "vec4(veloPos, 1.0)");
		assign(s, globals, "vaPosition", "veloPos");
		assign(s, globals, "velo_Color", "veloColor");
		assign(s, globals, "vaColor", "veloColor");
		assign(s, globals, "velo_MultiTexCoord0", "vec4(veloUv, 0.0, 1.0)");
		assign(s, globals, "vaUV0", "veloUv");
		assign(s, globals, "velo_MultiTexCoord1", "vec4(veloLight, 0.0, 1.0)");
		assign(s, globals, "vaUV2", "ivec2(veloLight)");
		assign(s, globals, "velo_MultiTexCoord2", "vec4(veloLight, 0.0, 1.0)");
		assign(s, globals, "vaUV1", "ivec2(0, 10)");
		assign(s, globals, "velo_Normal", "veloN");
		assign(s, globals, "vaNormal", "veloN");
		assign(s, globals, "mc_Entity", "vec4(float(VELO_ENTITY_IDS[veloCode]), -1.0, 0.0, 0.0)");
		assign(s, globals, "mc_midTexCoord", "vec4(veloUv.x, veloUv.y + (veloCode == 3 ? 0.0001 : -0.0001), 0.0, 0.0)");
		assign(s, globals, "at_tangent", "vec4(abs(veloN.x) > 0.5 ? vec3(0.0, 0.0, veloN.x) : vec3(1.0, 0.0, 0.0), 1.0)");
		assign(s, globals, "at_midBlock", "vec4(0.0)");
		assign(s, globals, "at_velocity", "vec3(0.0)");
		assign(s, globals, "blockEntityId", "-1");
		s.append("    velo_pack_entry();\n");
		// the pack's (GL-style) clip position back to view space, then through Minecraft's own projection
		if (shadow) {
			s.append("    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n");
		} else {
			s.append(CLIP_DEPTH_ASSIGN);
			s.append("    gl_Position = u_ProjectionMatrix * (VeloGlProjInv * gl_Position);\n");
		}
		s.append("}\n");
		return s.toString();
	}

	// in the type the pack declared (mc_Entity is vec2/3/4 depending on the pack)
	private static void assign(StringBuilder s, Map<String, String> globals, String name, String expr) {
		String type = globals.get(name);
		if (type != null) {
			s.append("    ").append(name).append(" = ").append(type).append("(").append(expr).append(");\n");
		}
	}

	private static final Pattern OUT0 = Pattern.compile("layout\\s*\\(\\s*location\\s*=\\s*0\\s*\\)\\s*out\\s+vec4\\s+(\\w+)\\s*;");

	/**
	 * The pack format's alpha test for cut-out terrain (the old fixed-function test the pack shaders rely on): after the
	 * program, fragments whose first output is under 0.1 alpha are dropped - else the transparent texels of overlays
	 * (grass block sides, leaves) overwrite what's behind them.
	 */
	public static String wrapFragmentAlphaTest(String fragment) {
		Matcher m = OUT0.matcher(fragment);
		int main = fragment.lastIndexOf("void main()");
		if (!m.find() || main < 0) {
			return fragment;
		}
		return fragment.substring(0, main) + "void velo_pack_frag()" + fragment.substring(main + "void main()".length())
				+ "\nvoid main() {\n    velo_pack_frag();\n    if (" + m.group(1) + ".a < 0.1) {\n        discard;\n    }\n}\n";
	}

	// ---- gl_FragCoord.z in the GL convention --------------------------------------------------------------------

	private static final Pattern OUT_LOCATION = Pattern.compile("layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*(?:flat\\s+|noperspective\\s+|smooth\\s+)?(?:out|in)\\b");

	/** An interface location after every one the translated vertex stage uses (+k; matrices take up to 4). */
	public static int extraLocation(String translatedVertex, int k) {
		int max = -1;
		Matcher m = OUT_LOCATION.matcher(translatedVertex);
		while (m.find()) {
			max = Math.max(max, Integer.parseInt(m.group(1)));
		}
		return max + 4 + k;
	}

	/** The pack's clip z/w (GL convention), per vertex - affine in the position, so interpolated exactly. */
	public static String clipDepthOut(String translatedVertex) {
		return "layout(location = " + extraLocation(translatedVertex, 2) + ") out vec2 velo_GlClipZW;\n";
	}

	/** In the wrapped vertex main, after the pack's program and before its clip position is converted. */
	public static final String CLIP_DEPTH_ASSIGN = "    velo_GlClipZW = gl_Position.zw;\n";

	private static final Pattern FRAG_COORD = Pattern.compile("\\bgl_FragCoord\\b");

	/**
	 * Geometry programs read gl_FragCoord.z as GL window depth (0 near .. 1 far); the game's is reversed Z. When the
	 * program reads gl_FragCoord, it reads {@code velo_FragCoord} instead: same x/y/w, z from the pack's own clip
	 * position (passed from the vertex stage, {@link #clipDepthOut}).
	 */
	public static String wrapFragmentDepth(String fragment, String translatedVertex) {
		int main = fragment.lastIndexOf("void main()");
		if (main < 0 || !FRAG_COORD.matcher(fragment).find()) {
			return fragment;
		}
		String body = FRAG_COORD.matcher(fragment.substring(0, main) + "void velo_depth_main()" + fragment.substring(main + "void main()".length()))
				.replaceAll("velo_FragCoord");
		int nl = body.indexOf('\n');
		String head = "layout(location = " + extraLocation(translatedVertex, 2) + ") in vec2 velo_GlClipZW;\n"
				// a global initializer, not set in main: packs read gl_FragCoord in their own global initializers
				// (Complementary's texelCoord), which run before main
				+ "vec4 velo_FragCoord = vec4(gl_FragCoord.xy, velo_GlClipZW.x / velo_GlClipZW.y * 0.5 + 0.5, gl_FragCoord.w);\n"
				+ "layout(std140) uniform VeloTerrainExtra {\n    mat4 VeloGlProjInv;\n    vec4 VeloScreen;\n};\n";
		return body.substring(0, nl + 1) + head + body.substring(nl + 1)
				+ "\nvoid main() {\n    velo_depth_main();\n}\n";
	}
}

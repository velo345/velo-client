package net.veloclient.velo.shaderpack;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wraps a translated gbuffers program (entities, block entities, glint, eyes ...) for Minecraft's own vertex formats
 * (Position, Color, UV0, UV1 overlay, UV2 light, Normal - whichever the format has): the program's attributes become
 * globals filled from the game's vertex, its main() runs, and its GL-style clip position goes back through
 * Minecraft's projection at the end.
 *
 * <p>The model-view and normal matrices are the draw's own ({@code DynamicTransforms.ModelViewMat}), not the frame's
 * view matrix the terrain gets: block members of the pack's uniform block with those names are renamed and the names
 * defined to the per-draw values. {@code entityColor} (hurt / creeper flash) comes from the overlay texture per vertex.
 * No game code here, so the offline checks compile the result too.
 */
public final class EntityWrapper {

	private static final Set<String> ATTRIBUTES = Set.of("velo_Vertex", "velo_Color", "velo_MultiTexCoord0", "velo_MultiTexCoord1",
			"velo_MultiTexCoord2", "velo_Normal", "mc_Entity", "mc_midTexCoord", "at_tangent", "at_midBlock", "at_velocity",
			"blockEntityId", "vaPosition", "vaColor", "vaUV0", "vaUV1", "vaUV2", "vaNormal");
	private static final Pattern IN_DECL = Pattern.compile("(?m)^[ \\t]*(?:layout[ \\t]*\\([^)\\n]*\\)[ \\t]*)?(?:flat[ \\t]+)?in[ \\t]+(\\w+)[ \\t]+(\\w+)[ \\t]*;");
	private static final Pattern BLOCK = Pattern.compile("layout\\(std140\\) uniform " + TranslatedProgram.BLOCK_NAME + " \\{\\n(.*?)\\n\\};\\n",
			Pattern.DOTALL);

	/** Per-draw stand-ins for block members of the same name (GL-era and core-profile names). */
	private static final Map<String, String> PER_DRAW = new LinkedHashMap<>();

	static {
		PER_DRAW.put("velo_ModelViewMatrix", "ModelViewMat");
		PER_DRAW.put("modelViewMatrix", "ModelViewMat");
		PER_DRAW.put("velo_NormalMatrix", "mat3(ModelViewMat)");
		PER_DRAW.put("normalMatrix", "mat3(ModelViewMat)");
		PER_DRAW.put("modelViewMatrixInverse", "inverse(ModelViewMat)");
		PER_DRAW.put("entityColor", "velo_EntityColorV");
	}

	public static final String TRANSFORMS = """
			layout(std140) uniform DynamicTransforms {
			    mat4 ModelViewMat;
			    vec4 ColorModulator;
			    vec3 ModelOffset;
			    mat4 TextureMat;
			};
			""";

	private EntityWrapper() {
	}

	/**
	 * @param attributes      attribute names of the game's vertex format (Position, Color, UV0, UV1, UV2, Normal)
	 * @param overlay         the pipeline has the overlay texture (Sampler1) and UV1: entityColor from it
	 * @param textureMatrix   apply the draw's texture matrix to UV0 (glint, energy swirl)
	 */
	public static String wrapVertex(String translated, Set<String> attributes, boolean overlay, boolean textureMatrix) {
		String body = perDraw(translated.replaceFirst("^#version[^\\n]*\\n", ""));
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
			throw new IllegalStateException("translated program has no main()");
		}
		body = body.substring(0, main) + "void velo_pack_entry()" + body.substring(main + "void main()".length());
		StringBuilder s = new StringBuilder("#version 450\n");
		s.append(TRANSFORMS);
		s.append("layout(std140) uniform Projection {\n    mat4 ProjMat;\n};\n");
		s.append("layout(std140) uniform VeloTerrainExtra {\n    mat4 VeloGlProjInv;\n    vec4 VeloScreen;\n};\n");
		boolean hasOverlay = overlay && attributes.contains("UV1");
		if (hasOverlay) {
			s.append("uniform sampler2D Sampler1;\n");
		}
		String[][] inputs = {{"Position", "vec3"}, {"Color", "vec4"}, {"UV0", "vec2"}, {"UV1", "ivec2"}, {"UV2", "ivec2"}, {"Normal", "vec3"}};
		for (String[] in : inputs) {
			if (attributes.contains(in[0])) {
				s.append("in ").append(in[1]).append(' ').append(in[0]).append(";\n");
			}
		}
		s.append("layout(location = ").append(TerrainWrapper.extraLocation(translated, 1)).append(") out vec4 velo_EntityColorV;\n");
		s.append(TerrainWrapper.clipDepthOut(translated));
		s.append(body).append("\n");
		s.append("void main() {\n");
		s.append("    vec3 veloPos = ").append(attributes.contains("Position") ? "Position" : "vec3(0.0)").append(";\n");
		s.append("    vec4 veloColor = ").append(attributes.contains("Color") ? "Color * ColorModulator" : "ColorModulator").append(";\n");
		String uv = attributes.contains("UV0") ? "UV0" : "vec2(0.0)";
		s.append("    vec2 veloUv = ").append(textureMatrix ? "(TextureMat * vec4(" + uv + ", 0.0, 1.0)).xy" : uv).append(";\n");
		s.append("    vec2 veloLight = ").append(attributes.contains("UV2") ? "vec2(UV2)" : "vec2(240.0)").append(";\n");
		s.append("    vec3 veloN = ").append(attributes.contains("Normal") ? "Normal" : "vec3(0.0, 1.0, 0.0)").append(";\n");
		if (hasOverlay) {
			// the overlay texel: rgb = flash colour, alpha = how much of the texture stays (vanilla mixes by it)
			s.append("    vec4 veloOverlay = texelFetch(Sampler1, UV1, 0);\n");
			s.append("    velo_EntityColorV = vec4(veloOverlay.rgb, 1.0 - veloOverlay.a);\n");
		} else {
			s.append("    velo_EntityColorV = vec4(0.0);\n");
		}
		assign(s, globals, "velo_Vertex", "vec4(veloPos, 1.0)");
		assign(s, globals, "vaPosition", "veloPos");
		assign(s, globals, "velo_Color", "veloColor");
		assign(s, globals, "vaColor", "veloColor");
		assign(s, globals, "velo_MultiTexCoord0", "vec4(veloUv, 0.0, 1.0)");
		assign(s, globals, "vaUV0", "veloUv");
		assign(s, globals, "velo_MultiTexCoord1", "vec4(veloLight, 0.0, 1.0)");
		assign(s, globals, "vaUV2", "ivec2(veloLight)");
		assign(s, globals, "velo_MultiTexCoord2", "vec4(veloLight, 0.0, 1.0)");
		assign(s, globals, "vaUV1", hasOverlay ? "UV1" : "ivec2(0, 10)");
		assign(s, globals, "velo_Normal", "veloN");
		assign(s, globals, "vaNormal", "veloN");
		assign(s, globals, "mc_Entity", "vec4(-1.0, -1.0, 0.0, 0.0)");
		assign(s, globals, "mc_midTexCoord", "vec4(veloUv, 0.0, 0.0)");
		assign(s, globals, "at_tangent", "vec4(abs(veloN.x) > 0.5 ? vec3(0.0, 0.0, veloN.x) : vec3(1.0, 0.0, 0.0), 1.0)");
		assign(s, globals, "at_midBlock", "vec4(0.0)");
		assign(s, globals, "at_velocity", "vec3(0.0)");
		assign(s, globals, "blockEntityId", "-1");
		s.append("    velo_pack_entry();\n");
		// the pack's (GL-style) clip position back to view space, then through the draw's own projection
		s.append(TerrainWrapper.CLIP_DEPTH_ASSIGN);
		s.append("    gl_Position = ProjMat * (VeloGlProjInv * gl_Position);\n");
		s.append("}\n");
		return s.toString();
	}

	/**
	 * The fragment stage ({@code translatedVertex}: its vertex stage, for the entityColor location): per-draw matrices and entityColor as above, plus the pack format's alpha test for cut-out
	 * pipelines.
	 */
	public static String wrapFragment(String translated, String translatedVertex, boolean alphaTest) {
		String body = translated.replaceFirst("^#version[^\\n]*\\n", "");
		boolean entityColor = Pattern.compile("\\bentityColor\\b").matcher(body).find();
		body = perDraw(body);
		StringBuilder s = new StringBuilder("#version 450\n");
		s.append(TRANSFORMS);
		if (entityColor) {
			s.append("layout(location = ").append(TerrainWrapper.extraLocation(translatedVertex, 1)).append(") in vec4 velo_EntityColorV;\n");
		}
		s.append(body);
		String out = TerrainWrapper.wrapFragmentDepth(s.toString(), translatedVertex);
		return alphaTest ? TerrainWrapper.wrapFragmentAlphaTest(out) : out;
	}

	/** Renames the per-draw block members and defines their names to the per-draw values. */
	private static String perDraw(String src) {
		Matcher b = BLOCK.matcher(src);
		StringBuilder defines = new StringBuilder();
		String members = null;
		if (b.find()) {
			members = b.group(1);
			for (Map.Entry<String, String> e : PER_DRAW.entrySet()) {
				Pattern p = Pattern.compile("(\\s)" + e.getKey() + ";");
				Matcher pm = p.matcher(members);
				if (pm.find()) {
					members = pm.replaceFirst("$1velo_blk_" + e.getKey() + ";");
					defines.append("#define ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
				}
			}
			String block = "layout(std140) uniform " + TranslatedProgram.BLOCK_NAME + " {\n" + members + "\n};\n";
			return src.substring(0, b.start()) + block + defines + src.substring(b.end());
		}
		return src;
	}

	private static void assign(StringBuilder s, Map<String, String> globals, String name, String expr) {
		String type = globals.get(name);
		if (type != null) {
			s.append("    ").append(name).append(" = ").append(type).append("(").append(expr).append(");\n");
		}
	}
}

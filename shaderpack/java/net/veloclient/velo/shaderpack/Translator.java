package net.veloclient.velo.shaderpack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.veloclient.velo.shaderpack.GlslTokens.Tok;

/**
 * Translates a pack program pair (GLSL 1.20 - 4.x, compatibility profile) into GLSL 4.50 for Minecraft's Vulkan path
 * (shaderc, Vulkan 1.2 target). The input is {@link Preprocessor} output; the translator first evaluates the
 * conditionals itself so that only active code counts for uniforms, samplers and DRAWBUFFERS.
 * <p>
 * What it rewrites:
 * <ul>
 * <li>{@code #version} becomes {@code #version 450}; {@code #extension} and {@code #line} lines are dropped
 * (4.50 core already has texture LOD, gather and integer ops);</li>
 * <li>{@code attribute/varying} become {@code in/out}; integer varyings get {@code flat};</li>
 * <li>{@code gl_FragData[n]}/{@code gl_FragColor} become {@code layout(location = n) out vec4 velo_FragDataN};
 * un-located {@code out} variables get locations in declaration order;</li>
 * <li>legacy texture functions ({@code texture2D}, {@code texture2DLod}, {@code textureCube}, {@code texelFetch2D}...)
 * become their core names; {@code sampler2DShadow} becomes {@code sampler2D} with manual compare helpers;</li>
 * <li>a sampler called {@code texture} and identifiers that are keywords in 4.50 get a {@code velo_} prefix;</li>
 * <li>loose uniforms: known ones ({@link PackUniforms}, custom uniforms) move into the std140 block
 * {@code VeloPackUniforms}, unknown ones become zero globals (warning);</li>
 * <li>fixed-function inputs: FULLSCREEN synthesizes them from {@code gl_VertexIndex} like Minecraft's screen quad;
 * GBUFFERS/SHADOW read {@code velo_*} attributes and block members (see {@link PackUniforms#VERTEX_ATTRIBUTES},
 * {@link PackUniforms#FIXED_FUNCTION});</li>
 * <li>the pack's {@code main} becomes {@code velo_main}, called from a generated {@code main}.</li>
 * </ul>
 */
public final class Translator {
	/** How the vertex stage of a program is fed. */
	public enum Kind {
		/** deferred*, composite*, final, prepare*, begin*, shadowcomp*: one full-screen triangle, no vertex buffer. */
		FULLSCREEN,
		/** gbuffers_*: world geometry (phase 2). */
		GBUFFERS,
		/** shadow*: the shadow pass (phase 2). */
		SHADOW,
		/** *.csh: a compute program (dispatched before the screen pass of its name). */
		COMPUTE
	}

	/** Thrown when a program cannot be translated at all (an active {@code #error}, broken conditionals). */
	public static final class TranslationException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		public TranslationException(String message) {
			super(message);
		}
	}

	/** Storage images are renamed to this prefix (the runtime's Vulkan bindings recognise them by it). */
	public static final String STORAGE_PREFIX = "velo_img_";

	private final Set<String> customUniforms;
	/** Storage image name -> GLSL format qualifier ("r8ui", "rgba16f"), for declarations that don't name one. */
	private final Map<String, String> imageFormats = new HashMap<>();

	/** Custom images (image.<name> in shaders.properties) and colorimg<n> formats, for image declarations without a format. */
	public Translator imageFormats(Map<String, String> formats) {
		imageFormats.putAll(formats);
		return this;
	}

	/** Translator that only knows the standard uniforms. */
	public Translator() {
		this(Set.of());
	}

	/** @param customUniformNames names of the pack's {@code uniform.<type>.<name>} entries (shaders.properties) */
	public Translator(Collection<String> customUniformNames) {
		this.customUniforms = new HashSet<>(customUniformNames);
	}

	/** Program kind by name; dh_* and other unknown names count as GBUFFERS. */
	public static Kind kindOf(String program) {
		String n = program.contains("/") ? program.substring(program.lastIndexOf('/') + 1) : program;
		if (n.startsWith("composite") || n.startsWith("deferred") || n.equals("final") || n.startsWith("prepare")
				|| n.startsWith("begin") || n.startsWith("shadowcomp")) {
			return Kind.FULLSCREEN;
		}
		if (n.startsWith("shadow")) return Kind.SHADOW;
		return Kind.GBUFFERS;
	}

	// ---- tables ----------------------------------------------------------------------------------------------

	private static final Map<String, String> TEXTURE_FUNCTIONS = new HashMap<>();
	static {
		String[][] m = { { "texture1D", "texture" }, { "texture2D", "texture" }, { "texture3D", "texture" }, { "textureCube", "texture" },
				{ "texture1DLod", "textureLod" }, { "texture2DLod", "textureLod" }, { "texture3DLod", "textureLod" },
				{ "textureCubeLod", "textureLod" }, { "texture2DLodARB", "textureLod" }, { "texture2DLodEXT", "textureLod" },
				{ "texture2DGrad", "textureGrad" }, { "texture2DGradARB", "textureGrad" }, { "texture2DGradEXT", "textureGrad" },
				{ "texture3DGrad", "textureGrad" }, { "textureCubeGrad", "textureGrad" }, { "texture2DProj", "textureProj" },
				{ "texture2DProjLod", "textureProjLod" }, { "texture2DProjGrad", "textureProjGrad" }, { "texture2DOffset", "textureOffset" },
				{ "texture2DLodOffset", "textureLodOffset" }, { "texture2DGradOffset", "textureGradOffset" }, { "texelFetch2D", "texelFetch" },
				{ "texelFetch2DOffset", "texelFetchOffset" }, { "textureSize2D", "textureSize" }, { "texelFetch3D", "texelFetch" },
				{ "textureSize3D", "textureSize" }, { "shadow2DProj", "velo_shadow2DProj" } };
		for (String[] p : m) TEXTURE_FUNCTIONS.put(p[0], p[1]);
	}

	/** Calls that sample a sampler2DShadow, mapped to the compare helper. */
	private static final Map<String, String> SHADOW_CALLS = Map.of("shadow2D", "velo_shadow2D", "shadow2DLod", "velo_shadow2DLod", "texture",
			"velo_shadowTexture", "textureLod", "velo_shadowTextureLod", "textureOffset", "velo_shadowTextureOffset", "textureGrad",
			"velo_shadowTextureGrad", "textureProj", "velo_shadow2DProj", "velo_shadow2DProj", "velo_shadow2DProj", "textureGather",
			"velo_shadowGather");
	private static final Pattern OWN_GL_MACRO = Pattern.compile("\\b(GL_(?!ARB_|EXT_|KHR_|NV_|NVX_|AMD_|OES_|GOOGLE_|INTEL_|ES\\b)[A-Z][A-Z0-9_]*)\\b");
	/** Built-in functions of GLSL 1.30-4.50 that older pack code defines itself. */
	private static final Set<String> NEWER_BUILTINS = Set.of("fma", "tanh", "sinh", "cosh", "asinh", "acosh", "atanh", "round", "trunc",
			"roundEven", "isnan", "isinf", "modf", "frexp", "ldexp", "bitfieldExtract", "bitfieldInsert", "bitfieldReverse", "bitCount",
			"findLSB", "findMSB", "packUnorm2x16", "unpackUnorm2x16", "packSnorm2x16", "unpackSnorm2x16", "packUnorm4x8", "unpackUnorm4x8",
			"packSnorm4x8", "unpackSnorm4x8", "packHalf2x16", "unpackHalf2x16", "floatBitsToInt", "floatBitsToUint", "intBitsToFloat",
			"uintBitsToFloat", "inverse", "determinant", "outerProduct", "transpose");
	/** Types of Vulkan GLSL that GL GLSL code may use as names ("sampler2D sampler"): renamed when not followed by a word. */
	private static final Set<String> VULKAN_TYPES = Set.of("sampler", "samplerShadow", "subpassInput", "isubpassInput",
			"usubpassInput", "texture2DArray", "texture2DMS");

	/**
	 * Words that are keywords or reserved in GLSL 4.50 but plain identifiers in the old versions packs use. Renamed to
	 * {@code velo_<word>} when not followed by another word (then they are used as qualifier or type).
	 */
	private static final Set<String> RESERVED_450 = Set.of("common", "partition", "active", "asm", "class", "union", "enum", "typedef",
			"template", "this", "resource", "goto", "inline", "noinline", "public", "static", "extern", "external", "interface", "long",
			"short", "half", "fixed", "superp", "input", "output", "hvec2", "hvec3", "hvec4", "fvec2", "fvec3", "fvec4", "filter", "sizeof",
			"cast", "namespace", "using", "sample", "patch", "subroutine", "buffer", "shared", "coherent", "volatile", "restrict",
			"readonly", "writeonly", "precise", "dvec2", "dvec3", "dvec4", "double", "dmat2", "dmat3", "dmat4", "image1D", "image2D",
			"image3D", "atomic_uint");
	/** Qualifier keywords of GLSL 1.30+ that 1.20 code may use as names. Renamed only when not followed by a word. */
	private static final Set<String> QUALIFIERS_130 = Set.of("flat", "smooth", "noperspective");

	/** Extensions whose functionality GLSL 4.50 core has; their macros stay defined for #ifdef checks. */
	private static final Set<String> CORE_EXTENSIONS = Set.of("GL_ARB_shader_texture_lod", "GL_EXT_gpu_shader4", "GL_ARB_gpu_shader5",
			"GL_ARB_shading_language_packing", "GL_ARB_texture_gather", "GL_ARB_texture_query_lod", "GL_ARB_explicit_attrib_location",
			"GL_ARB_shading_language_420pack", "GL_ARB_texture_rectangle", "GL_EXT_gpu_shader4_1");

	private static final Set<String> STORAGE = Set.of("const", "uniform", "attribute", "varying", "in", "out", "inout", "buffer", "shared",
			"flat", "smooth", "noperspective", "centroid", "sample", "patch", "invariant", "precise", "highp", "mediump", "lowp",
			"coherent", "volatile", "restrict", "readonly", "writeonly", "precision");

	private static final Map<String, Integer> LEGACY_BUFFERS = Map.of("gcolor", 0, "gdepth", 1, "gnormal", 2, "composite", 3, "gaux1", 4, "gaux2", 5,
			"gaux3", 6, "gaux4", 7);

	private static final Pattern FORMAT = Pattern.compile("const\\s+int\\s+([A-Za-z_][A-Za-z0-9_]*?)Format\\s*=\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*;");
	private static final Pattern CONST = Pattern.compile("const\\s+(?:int|float|bool|vec3|vec4|ivec2)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*([^;]+);");
	private static final Pattern KNOWN_CONST = Pattern.compile("shadowMapResolution|shadowDistance|shadowDistanceRenderMul|shadowIntervalSize"
			+ "|sunPathRotation|noiseTextureResolution|ambientOcclusionLevel|shadowHardwareFiltering[01]?|generateShadowMipmap"
			+ "|generateShadowColorMipmap|shadowtex[01]?(Mipmap|Nearest)|shadowcolor[01]?(Mipmap|Nearest|Clear|ClearColor)"
			+ "|eyeBrightnessHalflife|centerDepthHalflife|wetnessHalflife|drynessHalflife|voxelDistance|entityShadowDistanceMul"
			+ "|(colortex\\d+|gcolor|gdepth|gnormal|composite|gaux[1-4])(Clear|ClearColor|MipmapEnabled|Mipmap)|depthtex\\d+Nearest"
			+ "|superSamplingLevel|handDepth|ambientOcclusion|shadowDepthBuffers|shadowColorBuffers");
	private static final Pattern DRAWBUFFERS = Pattern.compile("/\\*\\s*DRAWBUFFERS\\s*:\\s*([0-9]+)\\s*\\*/");
	private static final Pattern RENDERTARGETS = Pattern.compile("/\\*\\s*RENDERTARGETS\\s*:\\s*([0-9][0-9,\\s]*)\\*/");
	private static final Pattern LOCATION = Pattern.compile("location\\s*=\\s*([^,)]+)");

	// ---- program-wide state ---------------------------------------------------------------------------------

	private static final class Uniform {
		final String type;
		final int array;

		Uniform(String type, int array) {
			this.type = type;
			this.array = array;
		}
	}

	private final class Ctx {
		final Kind kind;
		final Map<String, String> defines;
		final Map<String, Uniform> uniforms = new LinkedHashMap<>();
		final Map<String, SamplerDecl> samplers = new LinkedHashMap<>();
		final List<String> warnings = new ArrayList<>();
		final Map<String, String> formats = new LinkedHashMap<>();
		final Map<String, String> constants = new LinkedHashMap<>();
		/** Block members added by the translator itself (never pruned). */
		final Set<String> forced = new HashSet<>();
		/** bufferObject indices of the storage buffer blocks the program declares. */
		final Set<Integer> storageBuffers = new TreeSet<>();

		Ctx(Kind kind, Map<String, String> defines) {
			this.kind = kind;
			this.defines = defines;
		}

		void warn(String w) {
			if (!warnings.contains(w)) warnings.add(w);
		}

		void addUniform(String name, String type, int array) {
			Uniform u = uniforms.get(name);
			if (u == null) {
				uniforms.put(name, new Uniform(type, array));
			} else if (!u.type.equals(type) || u.array != array) {
				warn("uniform " + name + " declared as " + u.type + " and " + type + "; using " + u.type);
			}
		}

		boolean knownUniform(String name) {
			return PackUniforms.isKnown(name) || customUniforms.contains(name);
		}
	}

	// ---- entry ----------------------------------------------------------------------------------------------

	/**
	 * Translates one program pair.
	 *
	 * @param name               program name (for messages)
	 * @param vertexSrcExpanded  {@link Preprocessor#expand} output of the .vsh
	 * @param fragmentSrcExpanded {@link Preprocessor#expand} output of the .fsh
	 * @param kind               how the vertex stage is fed
	 * @param defines            macros predefined for the conditional pass. Pass {@link PackOptions#ENVIRONMENT}: option values
	 *                           are already written into the expanded source, and seeding every option would define them
	 *                           in programs that never include their settings file (GL would not)
	 * @throws TranslationException when the source cannot be translated
	 */
	public TranslatedProgram translate(String name, String vertexSrcExpanded, String fragmentSrcExpanded, Kind kind, Map<String, String> defines) {
		Ctx ctx = new Ctx(kind, defines == null ? Map.of() : defines);
		Stage v = new Stage(ctx, true, vertexSrcExpanded);
		Stage f = new Stage(ctx, false, fragmentSrcExpanded);
		v.prepare();
		f.prepare();
		// drop uniforms neither stage references (shared headers declare everything)
		ctx.uniforms.keySet().removeIf(u -> !ctx.forced.contains(u) && v.count(u) == 0 && f.count(u) == 0);
		link(ctx, v, f);
		registerFixedFunction(ctx, v);
		registerFixedFunction(ctx, f);

		// block layout: fixed-function members first so they stay at stable offsets
		List<UniformDecl> decls = new ArrayList<>();
		int end = 0;
		for (Map.Entry<String, Uniform> e : ctx.uniforms.entrySet()) {
			Uniform u = e.getValue();
			if (!Std140.supported(u.type)) {
				ctx.warn("unsupported: uniform " + e.getKey() + " of type " + u.type);
				continue;
			}
			int off = Std140.place(end, u.type, u.array);
			decls.add(new UniformDecl(e.getKey(), u.type, u.array, off));
			end = off + Std140.size(u.type, u.array);
		}
		int size = Std140.roundUp(end, 16);

		String vOut = v.emit(uniformBlock(decls, v.ownGlobals));
		String fOut = f.emit(uniformBlock(decls, f.ownGlobals));
		Map<String, List<String[]>> structs = structs(vOut);
		structs.putAll(structs(fOut));
		Map<String, Integer> locations = varyingLocations(v, f, structs);
		vOut = splitMultiSlotVaryings(resolveLocations(vOut, locations), true, structs);
		fOut = splitMultiSlotVaryings(resolveLocations(fOut, locations), false, structs);

		int[] drawBuffers = f.drawBuffers();
		return new TranslatedProgram(name, kind, vOut, fOut, List.copyOf(decls), decls.isEmpty() ? 0 : size,
				List.copyOf(ctx.samplers.values()), drawBuffers, Map.copyOf(ctx.formats), Map.copyOf(ctx.constants), List.copyOf(ctx.warnings),
				null, List.copyOf(ctx.storageBuffers));
	}

	/**
	 * A program with a geometry stage ({@code .gsh}) between vertex and fragment. Two interfaces get their own
	 * locations from 0: vertex outputs / geometry inputs (per-vertex arrays) and geometry outputs / fragment inputs.
	 */
	public TranslatedProgram translate(String name, String vertexSrcExpanded, String geometrySrcExpanded, String fragmentSrcExpanded,
			Kind kind, Map<String, String> defines) {
		if (geometrySrcExpanded == null) return translate(name, vertexSrcExpanded, fragmentSrcExpanded, kind, defines);
		Ctx ctx = new Ctx(kind, defines == null ? Map.of() : defines);
		Stage v = new Stage(ctx, true, vertexSrcExpanded);
		Stage g = new Stage(ctx, false, geometrySrcExpanded);
		g.geometry = true;
		Stage f = new Stage(ctx, false, fragmentSrcExpanded);
		v.prepare();
		g.prepare();
		f.prepare();
		ctx.uniforms.keySet().removeIf(u -> !ctx.forced.contains(u) && v.count(u) == 0 && g.count(u) == 0 && f.count(u) == 0);
		int texCoords = Math.max(v.texCoordCount, f.texCoordCount);
		v.texCoordCount = texCoords;
		f.texCoordCount = texCoords;
		if (!f.builtinVaryings.isEmpty()) ctx.warn("fragment built-in varyings " + f.builtinVaryings + " behind a geometry stage are not fed");
		for (Map.Entry<String, String> in : g.ioIn.entrySet()) {
			String type = stripArray(in.getValue());
			if (!v.ioOut.containsKey(in.getKey())) {
				ctx.warn("geometry input " + in.getKey() + " has no vertex output; fed with zero");
				v.extraOut.put(in.getKey(), type);
			}
		}
		for (String in : f.ioIn.keySet()) {
			if (!g.ioOut.containsKey(in)) ctx.warn("fragment input " + in + " has no geometry output");
		}
		registerFixedFunction(ctx, v);
		registerFixedFunction(ctx, g);
		registerFixedFunction(ctx, f);
		List<UniformDecl> decls = new ArrayList<>();
		int end = 0;
		for (Map.Entry<String, Uniform> e : ctx.uniforms.entrySet()) {
			Uniform u = e.getValue();
			if (!Std140.supported(u.type)) {
				ctx.warn("unsupported: uniform " + e.getKey() + " of type " + u.type);
				continue;
			}
			int off = Std140.place(end, u.type, u.array);
			decls.add(new UniformDecl(e.getKey(), u.type, u.array, off));
			end = off + Std140.size(u.type, u.array);
		}
		int size = Std140.roundUp(end, 16);
		String vOut = v.emit(uniformBlock(decls, v.ownGlobals));
		String gOut = g.emit(uniformBlock(decls, g.ownGlobals));
		String fOut = f.emit(uniformBlock(decls, f.ownGlobals));
		Map<String, List<String[]>> structs = structs(vOut);
		structs.putAll(structs(fOut));
		// interface 1: geometry inputs first (their order), then what only the vertex stage writes
		Map<String, String> first = new LinkedHashMap<>();
		g.ioIn.forEach((k, t) -> first.putIfAbsent(k, stripArray(t)));
		for (String b : v.builtinVaryings) first.putIfAbsent(b, builtinType(b, v.texCoordCount));
		v.ioOut.forEach(first::putIfAbsent);
		v.extraOut.forEach(first::putIfAbsent);
		Map<String, Integer> loc1 = consecutive(first, structs);
		Map<String, String> second = new LinkedHashMap<>();
		f.ioIn.forEach(second::putIfAbsent);
		g.ioOut.forEach(second::putIfAbsent);
		Map<String, Integer> loc2 = consecutive(second, structs);
		Map<String, Integer> both = new HashMap<>(loc1);
		both.putAll(loc2);
		vOut = splitMultiSlotVaryings(resolveLocations(vOut, loc1), true, structs);
		gOut = resolveLocations(gOut, both);
		fOut = splitMultiSlotVaryings(resolveLocations(fOut, loc2), false, structs);
		return new TranslatedProgram(name, kind, vOut, fOut, List.copyOf(decls), decls.isEmpty() ? 0 : size,
				List.copyOf(ctx.samplers.values()), f.drawBuffers(), Map.copyOf(ctx.formats), Map.copyOf(ctx.constants), List.copyOf(ctx.warnings),
				gOut, List.copyOf(ctx.storageBuffers));
	}

	private static String stripArray(String type) {
		int br = type.lastIndexOf('[');
		return br > 0 ? type.substring(0, br) : type;
	}

	private static Map<String, Integer> consecutive(Map<String, String> types, Map<String, List<String[]>> structs) {
		Map<String, Integer> loc = new HashMap<>();
		int next = 0;
		for (Map.Entry<String, String> e : types.entrySet()) {
			loc.put(e.getKey(), next);
			next += slots(e.getValue(), structs);
		}
		return loc;
	}

	/**
	 * The std140 block for one stage. A member the stage declares itself as a const or plain global (a header that
	 * is a uniform in one stage and a const in the other) gets another name there - members are placed by offset.
	 */
	/** Translates a compute program ({@code .csh}): one stage, the uniform block, samplers and storage images. */
	public TranslatedProgram translateCompute(String name, String srcExpanded, Map<String, String> defines) {
		Ctx ctx = new Ctx(Kind.COMPUTE, defines == null ? Map.of() : defines);
		Stage c = new Stage(ctx, false, srcExpanded);
		c.prepare();
		ctx.uniforms.keySet().removeIf(u -> !ctx.forced.contains(u) && c.count(u) == 0);
		registerFixedFunction(ctx, c);
		List<UniformDecl> decls = new ArrayList<>();
		int end = 0;
		for (Map.Entry<String, Uniform> e : ctx.uniforms.entrySet()) {
			Uniform u = e.getValue();
			if (!Std140.supported(u.type)) {
				ctx.warn("unsupported: uniform " + e.getKey() + " of type " + u.type);
				continue;
			}
			int off = Std140.place(end, u.type, u.array);
			decls.add(new UniformDecl(e.getKey(), u.type, u.array, off));
			end = off + Std140.size(u.type, u.array);
		}
		String out = c.emit(uniformBlock(decls, c.ownGlobals));
		return new TranslatedProgram(name, Kind.COMPUTE, null, out, List.copyOf(decls), decls.isEmpty() ? 0 : Std140.roundUp(end, 16),
				List.copyOf(ctx.samplers.values()), new int[0], Map.copyOf(ctx.formats), Map.copyOf(ctx.constants), List.copyOf(ctx.warnings),
				null, List.copyOf(ctx.storageBuffers));
	}

	private static String uniformBlock(List<UniformDecl> decls, Set<String> ownGlobals) {
		if (decls.isEmpty()) return "";
		StringBuilder block = new StringBuilder();
		block.append("layout(std140) uniform ").append(TranslatedProgram.BLOCK_NAME).append(" {\n");
		for (UniformDecl d : decls) {
			String n = ownGlobals.contains(d.name()) ? "velo_shadowed_" + d.name() : d.name();
			block.append("\tlayout(offset = ").append(d.offset()).append(") ").append(d.glslType()).append(' ').append(n);
			if (d.arrayLength() > 0) block.append('[').append(d.arrayLength()).append(']');
			block.append(";\n");
		}
		return block.append("};\n").toString();
	}

	private static final Pattern LOCATION_MARK = Pattern.compile("@VLOC:(\\w+)@");

	static String locationMark(String name) {
		return "@VLOC:" + name + "@";
	}

	/** Interface slots a varying of this type takes (matrices one per column, arrays per element). */
	private static final Pattern STRUCT = Pattern.compile("struct\\s+(\\w+)\\s*\\{([^}]*)\\}");

	/** Struct definitions of a source: name -> members {type, name} (plain members; arrays keep their [n]). */
	static Map<String, List<String[]>> structs(String src) {
		Map<String, List<String[]>> out = new HashMap<>();
		Matcher m = STRUCT.matcher(src);
		while (m.find()) {
			List<String[]> members = new ArrayList<>();
			for (String decl : m.group(2).split(";")) {
				String d = decl.replaceAll("//[^\n]*", "").trim();
				if (d.isEmpty()) continue;
				String[] parts = d.split("\\s+", 2);
				if (parts.length < 2) continue;
				for (String n : parts[1].split(",")) {
					members.add(new String[] {parts[0], n.trim()});
				}
			}
			out.put(m.group(1), members);
		}
		return out;
	}

	static int slots(String type, Map<String, List<String[]>> structs) {
		List<String[]> members = structs.get(type.contains("[") ? type.substring(0, type.indexOf('[')) : type);
		if (members == null) {
			return slots(type);
		}
		int n = 0;
		for (String[] mem : members) {
			n += slots(mem[0] + (mem[1].contains("[") ? mem[1].substring(mem[1].indexOf('[')) : ""));
		}
		return Math.max(1, n);
	}

	static int slots(String type) {
		int arr = 1;
		int br = type.indexOf('[');
		String base = type;
		if (br >= 0) {
			base = type.substring(0, br);
			try {
				arr = Math.max(1, Integer.parseInt(type.substring(br + 1, type.indexOf(']', br)).trim()));
			} catch (RuntimeException e) {
				arr = 1;
			}
		}
		int per = 1;
		Matcher m = Pattern.compile("d?mat(\\d)(?:x\\d)?").matcher(base);
		if (m.matches()) {
			per = Integer.parseInt(m.group(1));
		}
		if (base.startsWith("dvec3") || base.startsWith("dvec4")) {
			per = 2;
		}
		return per * arr;
	}

	/** One location per varying name, the same in both stages: the fragment's inputs first, then outputs nothing reads. */
	private static Map<String, Integer> varyingLocations(Stage v, Stage f, Map<String, List<String[]>> structs) {
		Map<String, String> types = new LinkedHashMap<>();
		f.ioIn.forEach(types::putIfAbsent);
		for (String b : f.builtinVaryings) types.putIfAbsent(b, builtinType(b, f.texCoordCount));
		for (String b : v.builtinVaryings) types.putIfAbsent(b, builtinType(b, v.texCoordCount));
		v.ioOut.forEach(types::putIfAbsent);
		v.extraOut.forEach(types::putIfAbsent);
		Map<String, Integer> loc = new HashMap<>();
		int next = 0;
		for (Map.Entry<String, String> e : types.entrySet()) {
			loc.put(e.getKey(), next);
			String other = v.ioOut.get(e.getKey());
			next += Math.max(slots(e.getValue(), structs), other == null ? 1 : slots(other, structs));
		}
		return loc;
	}

	private static final Pattern MULTI_SLOT_DECL = Pattern.compile(
			"layout\\(location = (\\d+)\\) ((?:[a-z]+ )*?)(in|out) ((?:d?mat\\d(?:x\\d)?)|\\w+) (\\w+)(\\[(\\d+)\\])?;");

	/**
	 * The game gives every vertex output (and fragment input) ONE location, in reflection order, whatever its size
	 * (IntermediaryShaderModule): a {@code mat3} or {@code vec4[2]} varying then overlaps the next one and both read
	 * garbage (Sildur's water normals). Such varyings become one plain varying per column / element; the original
	 * name stays a global, copied out at the end of the vertex main and rebuilt at the start of the fragment main.
	 */
	static String splitMultiSlotVaryings(String src, boolean vertex) {
		return splitMultiSlotVaryings(src, vertex, Map.of());
	}

	static String splitMultiSlotVaryings(String src, boolean vertex, Map<String, List<String[]>> structs) {
		Matcher m = MULTI_SLOT_DECL.matcher(src);
		StringBuilder out = new StringBuilder();
		StringBuilder copy = new StringBuilder();
		boolean any = false;
		while (m.find()) {
			String type = m.group(4);
			String name = m.group(5);
			int arr = m.group(7) == null ? 0 : Integer.parseInt(m.group(7));
			List<String[]> members = structs.get(type);
			if (members != null && arr == 0 && m.group(3).equals(vertex ? "out" : "in")) {
				// a struct varying: one varying per member (every member a single slot; Vulkan counts locations per member)
				any = true;
				int loc = Integer.parseInt(m.group(1));
				StringBuilder decl = new StringBuilder(type).append(' ').append(name).append("; ");
				int k = 0;
				for (String[] mem : members) {
					String slot = "velo_slot_" + name + "_" + mem[1];
					decl.append("layout(location = ").append(loc + k).append(") ").append(m.group(2)).append(m.group(3)).append(' ').append(mem[0])
							.append(' ').append(slot).append("; ");
					copy.append('\t').append(vertex ? slot + " = " + name + "." + mem[1] : name + "." + mem[1] + " = " + slot).append(";\n");
					k += slots(mem[0]);
				}
				m.appendReplacement(out, Matcher.quoteReplacement(decl.toString()));
				continue;
			}
			Matcher mat = Pattern.compile("d?mat(\\d)(?:x(\\d))?").matcher(type);
			boolean matrix = mat.matches();
			// only the stage interface: vertex outputs, fragment inputs (not attributes or fragment outputs)
			if ((!matrix && arr <= 1) || (matrix && arr > 0) || !m.group(3).equals(vertex ? "out" : "in")) {
				m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
				continue;
			}
			any = true;
			int loc = Integer.parseInt(m.group(1));
			int n = matrix ? Integer.parseInt(mat.group(1)) : arr;
			String part = matrix ? (type.startsWith("d") ? "dvec" : "vec") + (mat.group(2) != null ? mat.group(2) : mat.group(1)) : type;
			StringBuilder decl = new StringBuilder(type).append(' ').append(name).append(arr > 0 ? "[" + arr + "]" : "").append("; ");
			StringBuilder ctor = new StringBuilder();
			for (int k = 0; k < n; k++) {
				String col = "velo_slot_" + name + "_" + k;
				decl.append("layout(location = ").append(loc + k).append(") ").append(m.group(2)).append(m.group(3)).append(' ').append(part)
						.append(' ').append(col).append("; ");
				if (vertex) {
					copy.append("\t").append(col).append(" = ").append(name).append('[').append(k).append("];\n");
				} else if (matrix) {
					ctor.append(k > 0 ? ", " : "").append(col);
				} else {
					copy.append("\t").append(name).append('[').append(k).append("] = ").append(col).append(";\n");
				}
			}
			if (!vertex && matrix) {
				copy.append("\t").append(name).append(" = ").append(type).append('(').append(ctor).append(");\n");
			}
			m.appendReplacement(out, Matcher.quoteReplacement(decl.toString()));
		}
		m.appendTail(out);
		if (!any) {
			return src;
		}
		String body = out.toString();
		int main = body.lastIndexOf("void main()");
		if (main < 0) {
			return src;
		}
		String renamed = body.substring(0, main) + "void velo_slot_main()" + body.substring(main + "void main()".length());
		return renamed + "\nvoid main() {\n" + (vertex ? "\tvelo_slot_main();\n" + copy : copy + "\tvelo_slot_main();\n") + "}\n";
	}

	private static String builtinType(String b, int texCoords) {
		return switch (b) {
			case "velo_FogFragCoord" -> "float";
			case "velo_TexCoord" -> "vec4[" + Math.max(1, texCoords) + "]";
			default -> "vec4";
		};
	}

	private static String resolveLocations(String src, Map<String, Integer> locations) {
		Matcher m = LOCATION_MARK.matcher(src);
		StringBuilder out = new StringBuilder();
		int unknown = 1000;
		while (m.find()) {
			Integer l = locations.get(m.group(1));
			m.appendReplacement(out, String.valueOf(l != null ? l : unknown++));
		}
		m.appendTail(out);
		return out.toString();
	}

	/** Matches fragment inputs to vertex outputs by name and sizes the built-in varying replacements. */
	private static void link(Ctx ctx, Stage v, Stage f) {
		int texCoords = Math.max(v.texCoordCount, f.texCoordCount);
		v.texCoordCount = texCoords;
		f.texCoordCount = texCoords;
		for (String b : List.of("velo_FrontColor", "velo_FogFragCoord")) {
			if (f.builtinVaryings.contains(b)) v.builtinVaryings.add(b);
		}
		if (texCoords > 0) {
			v.builtinVaryings.add("velo_TexCoord");
			if (f.usedGl.contains("gl_TexCoord")) f.builtinVaryings.add("velo_TexCoord");
		}
		for (Map.Entry<String, String> in : f.ioIn.entrySet()) {
			String vt = v.ioOut.get(in.getKey());
			if (vt == null) {
				ctx.warn("fragment input " + in.getKey() + " has no vertex output; fed with zero");
				v.extraOut.put(in.getKey(), in.getValue());
			} else if (!vt.equals(in.getValue())) {
				ctx.warn("varying " + in.getKey() + " is " + vt + " in the vertex stage but " + in.getValue() + " in the fragment stage");
			}
		}
	}

	// ---- one stage ------------------------------------------------------------------------------------------

	private final class Stage {
		final Ctx ctx;
		final boolean vertex;
		/** A geometry stage (vertex == false): its outputs are varyings, its inputs per-vertex arrays. */
		boolean geometry;
		String text;
		int version = 110;
		Map<String, Conditionals.Macro> macros;
		List<Tok> toks;
		final Set<String> shadowNames = new HashSet<>();
		boolean samplerNamedTexture;
		/** name -> type (with [N] suffix for arrays) */
		final Map<String, String> ioIn = new LinkedHashMap<>();
		final Map<String, String> ioOut = new LinkedHashMap<>();
		final Map<String, String> extraOut = new LinkedHashMap<>();
		final Map<String, String> implicitIn = new LinkedHashMap<>();
		final TreeMap<Integer, String> fragOutputs = new TreeMap<>();
		final Set<Integer> fragData = new java.util.TreeSet<>();
		final Set<String> usedGl = new LinkedHashSet<>();
		final Set<String> builtinVaryings = new LinkedHashSet<>();
		final Set<String> helpers = new LinkedHashSet<>();
		final List<String> stageMacros = new ArrayList<>();
		int texCoordCount;
		int nextOutLocation;
		int[] drawBufferDirective;

		Stage(Ctx ctx, boolean vertex, String src) {
			this.ctx = ctx;
			this.vertex = vertex;
			this.text = src.replace("\r\n", "\n").replace('\r', '\n');
		}

		String stageName() {
			return vertex ? "vertex" : geometry ? "geometry" : "fragment";
		}

		/** A sampler declaration statement; registered only for the names the code really uses. */
		private record SamplerStmt(int from, int semi, String type, String newType, List<String> names, List<Integer> arrays, String prefix) {
		}

		/** Storage images the stage declares (renamed to PackVulkan's prefix everywhere). */
		final Set<String> storageNames = new HashSet<>();

		final List<SamplerStmt> samplerStmts = new ArrayList<>();
		final Set<String> declared = new HashSet<>();
		/** Globals this stage declares as const or plain variables (not uniforms / interface variables). */
		final Set<String> ownGlobals = new HashSet<>();
		final Map<String, Integer> identCounts = new HashMap<>();

		int count(String ident) {
			return identCounts.getOrDefault(ident, 0);
		}

		void prepare() {
			macros = Conditionals.table(ctx.defines);
			seedLanguageMacros();
			Conditionals.Result r = Conditionals.process(text, macros, true);
			for (String e : r.errors()) {
				if (e.startsWith("#error")) throw new TranslationException(stageName() + ": " + e);
				ctx.warn(stageName() + " preprocessor: " + e);
			}
			text = stripDirectives(r.text());
			// pack macros named GL_* (GL drivers accept them, GLSL reserves the prefix) - extension names stay
			text = OWN_GL_MACRO.matcher(text).replaceAll("velo_$1");
			scanSettings();
			toks = GlslTokens.lex(text);
			parseGlobals();
			rewriteTokens();
			for (Tok k : toks) {
				if (k.kind == GlslTokens.IDENT) identCounts.merge(k.text, 1, Integer::sum);
			}
			implicitInputs();
			pruneSamplers();
		}

		/**
		 * The macros a GL driver predefines for the source as written: {@code __VERSION__} and the enabled extensions
		 * that 4.50 core covers (image load/store, SSBO and GL_ES stay undefined so those paths stay off).
		 */
		private void seedLanguageMacros() {
			Matcher v = Pattern.compile("(?m)^\\s*#\\s*version\\s+(\\d+)").matcher(text);
			macros.put("__VERSION__", new Conditionals.Macro(null, v.find() ? v.group(1) : "110"));
			Matcher e = Pattern.compile("(?m)^\\s*#\\s*extension\\s+(\\w+)\\s*:\\s*(enable|require|warn)").matcher(text);
			while (e.find()) {
				if (CORE_EXTENSIONS.contains(e.group(1))) macros.put(e.group(1), new Conditionals.Macro(null, "1"));
			}
		}

		/** Reads and blanks #version, #extension and #line. */
		private String stripDirectives(String src) {
			String[] lines = src.split("\n", -1);
			boolean seenVersion = false;
			for (int i = 0; i < lines.length; i++) {
				String t = lines[i].strip();
				if (!t.startsWith("#")) continue;
				String d = t.substring(1).strip();
				if (d.startsWith("version")) {
					if (!seenVersion) {
						Matcher m = Pattern.compile("version\\s+(\\d+)").matcher(d);
						if (m.find()) version = Integer.parseInt(m.group(1));
						seenVersion = true;
					}
					lines[i] = "";
				} else if (d.startsWith("extension")) {
					lines[i] = "";
				} else if (d.startsWith("line")) {
					lines[i] = "";
				}
			}
			return String.join("\n", lines);
		}

		/** Buffer formats, known const settings and DRAWBUFFERS/RENDERTARGETS, also inside comments. */
		private void scanSettings() {
			Matcher m = FORMAT.matcher(text);
			while (m.find()) {
				ctx.formats.put(bufferName(m.group(1)), m.group(2));
			}
			m = CONST.matcher(text);
			while (m.find()) {
				if (KNOWN_CONST.matcher(m.group(1)).matches()) ctx.constants.put(normalizeConst(m.group(1)), m.group(2).strip());
			}
			if (vertex) return;
			int best = -1;
			m = DRAWBUFFERS.matcher(text);
			while (m.find()) {
				if (m.start() > best) {
					best = m.start();
					String d = m.group(1);
					drawBufferDirective = new int[d.length()];
					for (int i = 0; i < d.length(); i++) drawBufferDirective[i] = d.charAt(i) - '0';
				}
			}
			m = RENDERTARGETS.matcher(text);
			while (m.find()) {
				if (m.start() > best) {
					best = m.start();
					List<Integer> l = new ArrayList<>();
					for (String s : m.group(1).split(",")) {
						if (!s.isBlank()) l.add(Integer.parseInt(s.strip()));
					}
					drawBufferDirective = l.stream().mapToInt(Integer::intValue).toArray();
				}
			}
		}

		int[] drawBuffers() {
			if (drawBufferDirective != null) return drawBufferDirective.clone();
			int max = -1;
			for (int i : fragData) max = Math.max(max, i);
			if (!fragOutputs.isEmpty()) max = Math.max(max, fragOutputs.lastKey());
			int[] d = new int[max + 1];
			for (int i = 0; i <= max; i++) d[i] = i;
			return d;
		}

		// ---- global declarations ----

		private List<Integer> sig;

		private Tok t(int sigIndex) {
			return toks.get(sig.get(sigIndex));
		}

		private void parseGlobals() {
			sig = new ArrayList<>();
			for (int i = 0; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.significant() && !k.dir) sig.add(i);
			}
			// sampler2DShadow names anywhere (globals and function parameters)
			for (int i = 0; i + 1 < sig.size(); i++) {
				if (t(i).is("sampler2DShadow")) {
					int j = i + 1;
					if (t(j).kind == GlslTokens.IDENT) shadowNames.add(t(j).text);
				}
			}
			int start = 0;
			int brace = 0;
			int paren = 0;
			boolean function = false;
			for (int i = 0; i < sig.size(); i++) {
				String s = t(i).text;
				switch (s) {
					case "(" -> paren++;
					case ")" -> paren--;
					case "{" -> {
						if (brace == 0 && paren == 0 && i > start && t(i - 1).is(")")) function = true;
						brace++;
					}
					case "}" -> {
						brace--;
						if (brace == 0 && function) {
							handleFunction(start, i);
							start = i + 1;
							function = false;
						}
					}
					case ";" -> {
						if (brace == 0 && paren == 0) {
							if (!function) handleDeclaration(start, i);
							start = i + 1;
						}
					}
					default -> {
					}
				}
			}
		}

		private void handleFunction(int from, int to) {
			for (int i = from; i < to; i++) {
				if (t(i).is("(")) {
					if (i - 1 >= from && t(i - 1).is("main") && i - 2 >= from && t(i - 2).is("void")) t(i - 1).text = "velo_main";
					return;
				}
			}
		}

		/** Statement {@code [from, semi]}; {@code semi} is the index of the ';'. */
		private void handleDeclaration(int from, int semi) {
			if (storageBufferBlock(from, semi)) return;
			int p = from;
			Set<String> quals = new HashSet<>();
			String layout = null;
			while (p < semi) {
				String w = t(p).text;
				if (w.equals("layout") && p + 1 < semi && t(p + 1).is("(")) {
					int depth = 0;
					StringBuilder b = new StringBuilder();
					int q = p + 1;
					for (; q < semi; q++) {
						if (t(q).is("(")) depth++;
						if (t(q).is(")")) depth--;
						b.append(t(q).text).append(' ');
						if (depth == 0) break;
					}
					layout = b.toString();
					p = q + 1;
					continue;
				}
				if (STORAGE.contains(w)) {
					quals.add(w);
					p++;
					continue;
				}
				break;
			}
			if (p >= semi || quals.contains("precision")) return;
			String type = t(p).text;
			int typeIdx = p;
			p++;
			boolean isBlock = (p < semi && t(p).is("{")) || (p + 1 < semi && t(p + 1).is("{"));
			if (type.equals("struct")) {
				if (quals.contains("uniform")) ctx.warn("unsupported: uniform struct");
				return;
			}
			if (isBlock) {
				if (quals.contains("buffer")) ctx.warn("unsupported: storage buffer block " + type);
				else if (quals.contains("uniform")) ctx.warn("unsupported: uniform block " + type);
				else if (quals.contains("in") || quals.contains("out")) ctx.warn("unsupported: interface block " + type);
				return;
			}
			if (quals.contains("shared")) {
				if (ctx.kind != Kind.COMPUTE) ctx.warn("unsupported: shared variables outside a compute program");
				return;
			}
			if (!(quals.contains("uniform") || quals.contains("attribute") || quals.contains("varying") || quals.contains("in")
					|| quals.contains("out") || quals.contains("const"))) {
				if (p < semi) {
					declared.add(t(p).text);
					ownGlobals.add(t(p).text);
				}
				return;
			}
			int typeArray = 0;
			if (p < semi && t(p).is("[")) {
				int close = matching(p, semi, "[", "]");
				typeArray = evalInt(p + 1, close);
				p = close + 1;
			}
			List<int[]> decls = declarators(p, semi);
			for (int[] d : decls) declared.add(t(d[0]).text);
			if (quals.contains("uniform")) {
				handleUniform(from, semi, type, typeArray, decls);
			} else if (quals.contains("const")) {
				for (int[] d : decls) ownGlobals.add(t(d[0]).text);
				handleConst(from, semi, decls);
			} else {
				handleIo(from, semi, quals, layout, type, typeIdx, typeArray, decls);
			}
		}

		/** Declarators between {@code p} and {@code semi}: {start, end(exclusive)} sig ranges split at top-level commas. */
		private List<int[]> declarators(int p, int semi) {
			List<int[]> out = new ArrayList<>();
			int depth = 0;
			int start = p;
			for (int i = p; i < semi; i++) {
				String s = t(i).text;
				if (s.equals("(") || s.equals("[") || s.equals("{")) depth++;
				if (s.equals(")") || s.equals("]") || s.equals("}")) depth--;
				if (s.equals(",") && depth == 0) {
					out.add(new int[] { start, i });
					start = i + 1;
				}
			}
			if (start < semi) out.add(new int[] { start, semi });
			return out;
		}

		private int matching(int open, int limit, String o, String c) {
			int depth = 0;
			for (int i = open; i < limit; i++) {
				if (t(i).is(o)) depth++;
				if (t(i).is(c) && --depth == 0) return i;
			}
			return limit;
		}

		/** Array length of a declarator range [name, ...]: 0 when not an array. */
		private int declArray(int[] d) {
			if (d[0] + 1 < d[1] && t(d[0] + 1).is("[")) {
				int close = matching(d[0] + 1, d[1], "[", "]");
				return evalInt(d[0] + 2, close);
			}
			return 0;
		}

		private int evalInt(int from, int to) {
			StringBuilder b = new StringBuilder();
			for (int i = from; i < to; i++) b.append(t(i).text).append(' ');
			if (b.toString().isBlank()) return -1; // unsized
			try {
				return (int) Conditionals.eval(b.toString(), macros);
			} catch (RuntimeException e) {
				ctx.warn("cannot evaluate array size " + b.toString().strip());
				return 1;
			}
		}

		private String rangeText(int from, int to) {
			StringBuilder b = new StringBuilder();
			for (int i = from; i < to; i++) {
				if (b.length() > 0) b.append(' ');
				b.append(t(i).text);
			}
			return b.toString();
		}

		/** Blanks a statement (keeps newlines so line numbers stay) and puts {@code replacement} at its start. */
		private void replaceStatement(int from, int semi, String replacement) {
			int a = sig.get(from);
			int b = sig.get(semi);
			for (int i = a; i <= b; i++) {
				Tok k = toks.get(i);
				if (k.dir) continue;
				k.text = k.text.replaceAll("[^\n]", "");
			}
			toks.get(a).text = replacement;
		}

		private void handleUniform(int from, int semi, String type, int typeArray, List<int[]> decls) {
			// "#define BUFFER_SET colortex3 ... uniform sampler2D BUFFER_SET;": the real name is the macro's
			for (int[] d : decls) {
				if (!isOpaque(type)) break;
				String n = t(d[0]).text;
				Conditionals.Macro m = macros.get(n);
				List<String> body = m == null || m.params() != null ? List.of() : Conditionals.expandTokens(n, macros);
				if (body.size() == 1 && body.get(0).matches("[A-Za-z_]\\w*") && !body.get(0).equals(n)) {
					String real = body.get(0);
					for (Tok k : toks) {
						if (!k.dir && k.kind == GlslTokens.IDENT && k.text.equals(n)) k.text = real;
					}
				}
			}
			if (isOpaque(type)) {
				List<String> names = new ArrayList<>();
				List<Integer> arrays = new ArrayList<>();
				for (int[] d : decls) {
					String n = t(d[0]).text;
					if (n.equals("texture")) samplerNamedTexture = true;
					names.add(n);
					arrays.add(declArray(d));
				}
				boolean shadow = type.equals("sampler2DShadow");
				String prefix = "";
				if (isImage(type)) {
					// layout(format) and memory qualifiers stay
					StringBuilder q = new StringBuilder();
					for (int i = from; i < semi && !t(i).is(type); i++) {
						if (!t(i).is("uniform")) q.append(t(i).text).append(' ');
					}
					prefix = q.toString().trim();
					storageNames.addAll(names);
				}
				samplerStmts.add(new SamplerStmt(from, semi, type, shadow ? "sampler2D" : type, names, arrays, prefix));
				return;
			}
			StringBuilder repl = new StringBuilder();
			for (int[] d : decls) {
				String n = t(d[0]).text;
				int arr = declArray(d);
				if (arr == 0 && typeArray != 0) arr = typeArray;
				boolean hasInit = false;
				int eq = -1;
				for (int i = d[0]; i < d[1]; i++) {
					if (t(i).is("=")) {
						hasInit = true;
						eq = i;
						break;
					}
				}
				if (ctx.knownUniform(n)) {
					if (hasInit) ctx.warn("initializer of uniform " + n + " ignored");
					ctx.addUniform(n, type, Math.max(arr, 0));
				} else {
					String init = hasInit ? rangeText(eq + 1, d[1]) : zero(type, arr);
					ctx.warn("unknown uniform " + n + " -> " + (hasInit ? "its initializer" : "zero"));
					repl.append(type).append(' ').append(n);
					if (arr != 0) repl.append('[').append(arr > 0 ? arr : "").append(']');
					repl.append(" = ").append(init).append("; ");
				}
			}
			replaceStatement(from, semi, repl.toString());
		}

		private void handleConst(int from, int semi, List<int[]> decls) {
			// "const int colortex0Format = RGBA16F;" is not GLSL (the RHS is a format name): read in scanSettings, removed here
			if (decls.size() == 1) {
				int[] d = decls.get(0);
				String n = t(d[0]).text;
				if (n.endsWith("Format") && d[1] - d[0] == 3 && t(d[0] + 1).is("=") && t(d[0] + 2).kind == GlslTokens.IDENT) {
					replaceStatement(from, semi, "");
				}
			}
		}

		private void handleIo(int from, int semi, Set<String> quals, String layout, String type, int typeIdx, int typeArray, List<int[]> decls) {
			boolean in = quals.contains("in") || quals.contains("attribute") || (!vertex && quals.contains("varying"));
			boolean intType = type.startsWith("int") || type.startsWith("uint") || type.startsWith("ivec") || type.startsWith("uvec")
					|| type.startsWith("bool") || type.startsWith("bvec");
			if (vertex && in) {
				if (ctx.kind == Kind.FULLSCREEN) {
					for (int[] d : decls) {
						String n = t(d[0]).text;
						stageMacros.add("#define " + n + " " + fullscreenAttribute(n, type));
						ctx.warn("vertex attribute " + n + " has no data in a full-screen pass; replaced by a constant");
					}
					replaceStatement(from, semi, "");
					return;
				}
				replaceQualifier(from, typeIdx, "attribute", "in");
				return;
			}
			if (!vertex && !geometry && !in) {
				// fragment output
				int loc = -1;
				if (layout != null) {
					Matcher m = LOCATION.matcher(layout);
					if (m.find()) {
						try {
							loc = (int) Conditionals.eval(m.group(1), macros);
						} catch (RuntimeException e) {
							loc = -1;
						}
					}
				}
				int firstLoc = -1;
				for (int[] d : decls) {
					String n = t(d[0]).text;
					int l = loc >= 0 ? loc++ : nextOutLocation++;
					if (firstLoc < 0) firstLoc = l;
					fragOutputs.put(l, n);
					nextOutLocation = Math.max(nextOutLocation, l + 1);
				}
				if (layout == null) {
					Tok first = t(from);
					first.text = "layout(location = " + firstLoc + ") " + first.text;
					if (decls.size() > 1) ctx.warn("several fragment outputs in one declaration without layout(location)");
				}
				return;
			}
			// varying
			replaceQualifier(from, typeIdx, "varying", in ? "in" : "out");
			if (intType && !quals.contains("flat")) t(from).text = "flat " + t(from).text;
			Map<String, String> io = in ? ioIn : ioOut;
			StringBuilder located = new StringBuilder();
			StringBuilder qualifiers = new StringBuilder();
			for (int i = from; i < typeIdx; i++) {
				qualifiers.append(t(i).text).append(' ');
			}
			for (int[] d : decls) {
				int arr = declArray(d);
				if (arr == 0 && typeArray != 0) arr = typeArray;
				String n = rename(t(d[0]).text);
				io.put(n, type + (arr != 0 ? "[" + arr + "]" : ""));
				located.append("layout(location = ").append(locationMark(n)).append(") ").append(qualifiers).append(type).append(' ').append(n);
				if (arr != 0) located.append('[').append(geometry && in && arr < 0 ? "" : String.valueOf(Math.max(arr, 1))).append(']');
				located.append("; ");
			}
			// Vulkan matches stage interfaces by location, not by name (GL links by name): every varying gets the
			// location of its name, worked out once both stages are known (link) - packs declare them in different
			// orders and sets per stage, which shifted everything after the first difference.
			if (layout == null) {
				replaceStatement(from, semi, located.toString());
			} else {
				ctx.warn("varying with its own layout(...) keeps it: " + layout);
			}
		}

		/**
		 * {@code layout(std430, binding = N) buffer Name { ... };} - the pack's bufferObject.N. The block is renamed
		 * {@code velo_ssbo_N} (the runtime binds the buffer by that name); binding and members stay.
		 */
		private boolean storageBufferBlock(int from, int semi) {
			int buf = -1;
			for (int i = from; i < semi; i++) {
				if (t(i).is("{")) break;
				if (t(i).is("buffer")) {
					buf = i;
					break;
				}
			}
			if (buf < 0 || buf + 2 >= semi || t(buf + 1).kind != GlslTokens.IDENT || !t(buf + 2).is("{")) return false;
			Matcher m = Pattern.compile("binding\\s*=\\s*(\\w+)").matcher(rangeText(from, buf));
			int index;
			try {
				index = m.find() ? (int) Conditionals.eval(m.group(1), macros) : -1;
			} catch (RuntimeException e) {
				index = -1;
			}
			if (index < 0) {
				ctx.warn("unsupported: storage buffer block " + t(buf + 1).text + " without a binding");
				return true;
			}
			t(buf + 1).text = TranslatedProgram.storageBufferName(index);
			// the binding is the game's (or the compute pipeline's) to number: keep only the memory layout
			for (int i = from; i < buf; i++) {
				if (t(i).is("layout") && i + 1 < buf && t(i + 1).is("(")) {
					int close = matching(i + 1, buf, "(", ")");
					t(i).text = "layout(std430)";
					for (int j = i + 1; j <= close; j++) t(j).text = "";
					break;
				}
			}
			ctx.storageBuffers.add(index);
			int close = matching(buf + 2, semi, "{", "}");
			// members are globals of the program (never uniforms / renamed)
			for (int i = buf + 3; i < close; i++) {
				if (t(i).is(";") && i - 1 > buf + 2) {
					int n = i - 1;
					if (t(n).is("]")) {
						while (n > buf + 2 && !t(n).is("[")) n--;
						n--;
					}
					if (t(n).kind == GlslTokens.IDENT) declared.add(t(n).text);
				}
			}
			return true;
		}

		private void replaceQualifier(int from, int typeIdx, String old, String now) {
			for (int i = from; i < typeIdx; i++) {
				if (t(i).is(old)) t(i).text = now;
			}
		}

		/**
		 * Samplers the code never references are dropped (packs declare every buffer in a shared header; Vulkan would
		 * make the pipeline bind all of them). The rest is registered with the program.
		 */
		private void pruneSamplers() {
			for (SamplerStmt st : samplerStmts) {
				List<String> keep = new ArrayList<>();
				for (int i = 0; i < st.names().size(); i++) {
					String orig = st.names().get(i);
					String n = rename(orig);
					if (count(n) <= 1) continue; // only the declaration itself
					keep.add(n + (st.arrays().get(i) != 0 ? "[" + Math.max(st.arrays().get(i), 1) + "]" : ""));
					String type = st.type();
					if (type.equals("atomic_uint") || isImage(type) && !type.endsWith("2D") && !type.endsWith("3D")) {
						ctx.warn("unsupported: " + type + " " + orig + " (image load/store)");
					} else if (isImage(type)) {
						// declared on its own below
					} else if (!(st.newType().equals("sampler2D") || st.newType().equals("samplerCube") || st.newType().equals("isampler2D")
							|| st.newType().equals("usampler2D") || st.newType().equals("sampler3D") || st.newType().equals("isampler3D")
							|| st.newType().equals("usampler3D"))) {
						ctx.warn("unsupported: " + type + " " + orig + " (only 2D and cube samplers)");
					}
					if (st.arrays().get(i) != 0) ctx.warn("unsupported: sampler array " + orig);
					ctx.samplers.putIfAbsent(n, new SamplerDecl(n, orig, st.newType(), type.equals("sampler2DShadow")));
				}
				if (isImage(st.type())) {
					StringBuilder d = new StringBuilder();
					for (int i = 0; i < st.names().size(); i++) {
						String orig = st.names().get(i);
						String n = rename(orig);
						if (count(n) <= 1) continue;
						String prefix = st.prefix();
						if (!prefix.contains("layout")) {
							String f = imageFormats.get(orig);
							if (f != null) prefix = "layout(" + f + ") " + prefix;
							else ctx.warn("storage image " + orig + " without a format");
						}
						d.append(prefix).append(" uniform ").append(st.type()).append(' ').append(n).append("; ");
					}
					replaceStatement(st.from(), st.semi(), d.toString());
					continue;
				}
				if (keep.size() == st.names().size()) continue;
				replaceStatement(st.from(), st.semi(), keep.isEmpty() ? "" : "uniform " + st.newType() + " " + String.join(", ", keep) + ";");
			}
		}

		/**
		 * Core-profile inputs some packs use without declaring them (the loader provides them): vertex attributes
		 * ({@link PackUniforms#IMPLICIT_ATTRIBUTES}) and matrices ({@link PackUniforms#STANDARD}).
		 */
		private void implicitInputs() {
			for (Map.Entry<String, String> e : PackUniforms.IMPLICIT_ATTRIBUTES.entrySet()) {
				String n = e.getKey();
				if (count(n) == 0 || declared.contains(n) || !vertex) continue;
				if (ctx.kind == Kind.FULLSCREEN) stageMacros.add("#define " + n + " " + fullscreenAttribute(n, e.getValue()));
				else implicitIn.put(n, e.getValue());
			}
			for (String n : PackUniforms.IMPLICIT_UNIFORMS) {
				if (count(n) == 0 || declared.contains(n)) continue;
				ctx.addUniform(n, PackUniforms.type(n), 0);
				ctx.forced.add(n);
			}
		}

		// ---- token rewrites ----

		private int nextSig(int i) {
			for (int j = i + 1; j < toks.size(); j++) {
				Tok k = toks.get(j);
				if (k.significant()) return j;
			}
			return -1;
		}

		private int prevSig(int i) {
			for (int j = i - 1; j >= 0; j--) {
				if (toks.get(j).significant()) return j;
			}
			return -1;
		}

		String rename(String n) {
			if (n.equals("texture") && samplerNamedTexture) return "velo_texture";
			if (version < 400 && RESERVED_450.contains(n)) return "velo_" + n;
			if (n.equals("sampler") || n.equals("samplerShadow")) return "velo_" + n;
			if (storageNames.contains(n)) return STORAGE_PREFIX + n;
			return n;
		}

		private void rewriteTokens() {
			boolean old = version < 400;
			// 0. functions the pack defines itself under a name that is a built-in in 4.50 (old code's own fma, tanh, ...)
			Set<String> ownBuiltins = new HashSet<>();
			int depth0 = 0;
			for (int i = 0; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.is("{")) depth0++;
				else if (k.is("}")) depth0--;
				else if (old && depth0 == 0 && k.kind == GlslTokens.IDENT && NEWER_BUILTINS.contains(k.text)) {
					int prev = prevSig(i);
					int open = nextSig(i);
					if (prev >= 0 && toks.get(prev).kind == GlslTokens.IDENT && open >= 0 && toks.get(open).is("(")) ownBuiltins.add(k.text);
				}
			}
			// 1. identifiers that are reserved in 4.50, and a sampler called "texture"
			for (int i = 0; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.kind != GlslTokens.IDENT) continue;
				if (k.is("texture") && samplerNamedTexture) {
					k.text = "velo_texture";
					continue;
				}
				if (storageNames.contains(k.text)) {
					k.text = STORAGE_PREFIX + k.text;
					continue;
				}
				if (ownBuiltins.contains(k.text)) {
					k.text = "velo_" + k.text;
					continue;
				}
				if (VULKAN_TYPES.contains(k.text)) {
					int n = nextSig(i);
					if (n < 0 || toks.get(n).kind != GlslTokens.IDENT) k.text = "velo_" + k.text;
				} else if (old && RESERVED_450.contains(k.text)) {
					// followed by a word it is used as a qualifier or type ("sample in vec2 x", "writeonly uniform ..."): keep
					int n = nextSig(i);
					if (n < 0 || toks.get(n).kind != GlslTokens.IDENT) k.text = "velo_" + k.text;
				} else if (version < 130 && QUALIFIERS_130.contains(k.text)) {
					// 1.20 code may call a variable "flat"; "flat varying" (gpu_shader4) stays a qualifier
					int n = nextSig(i);
					if (n < 0 || toks.get(n).kind != GlslTokens.IDENT) k.text = "velo_" + k.text;
				}
				if (k.is("unsigned")) {
					int n = nextSig(i);
					if (n >= 0 && toks.get(n).is("int")) {
						k.text = "";
						toks.get(n).text = "uint";
					}
				}
			}
			// 2. legacy texture functions; sampler2DShadow parameters and globals become plain sampler2D
			for (Tok k : toks) {
				if (k.kind != GlslTokens.IDENT) continue;
				if (k.is("sampler2DShadow")) {
					k.text = "sampler2D";
					continue;
				}
				String r = TEXTURE_FUNCTIONS.get(k.text);
				if (r != null) {
					k.text = r;
					if (r.startsWith("velo_shadow")) helpers.add("shadow");
				}
			}
			// 3. shadow compares: calls whose first argument is a sampler2DShadow, and every shadow2D*
			for (int i = 0; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.kind != GlslTokens.IDENT) continue;
				String helper = SHADOW_CALLS.get(k.text);
				if (helper == null) continue;
				int open = nextSig(i);
				if (open < 0 || !toks.get(open).is("(")) continue;
				int arg = nextSig(open);
				int comma = arg < 0 ? -1 : nextSig(arg);
				boolean shadowArg = arg >= 0 && shadowNames.contains(toks.get(arg).text) && comma >= 0 && toks.get(comma).is(",");
				if (shadowArg || k.is("shadow2D") || k.is("shadow2DLod")) {
					k.text = helper;
					helpers.add("shadow");
				}
			}
			// 4. fixed-function built-ins, gl_FragData, ftransform
			for (int i = 0; i < toks.size(); i++) {
				Tok k = toks.get(i);
				if (k.kind != GlslTokens.IDENT || !(k.text.startsWith("gl_") || k.is("ftransform"))) continue;
				builtin(i, k);
			}
		}

		private void builtin(int i, Tok k) {
			String n = k.text;
			switch (n) {
				case "ftransform" -> {
					k.text = "velo_ftransform";
					usedGl.add("gl_Vertex");
					usedGl.add("gl_ModelViewMatrix");
					usedGl.add("gl_ProjectionMatrix");
					helpers.add("ftransform");
				}
				case "gl_FragColor" -> {
					if (!vertex) {
						k.text = "velo_FragData0";
						fragData.add(0);
					}
				}
				case "gl_FragData" -> {
					if (vertex) return;
					int open = nextSig(i);
					if (open < 0 || !toks.get(open).is("[")) {
						ctx.warn("unsupported: gl_FragData used without an index");
						return;
					}
					int depth = 0;
					int close = open;
					StringBuilder expr = new StringBuilder();
					for (int j = open; j < toks.size(); j++) {
						Tok q = toks.get(j);
						if (q.is("[")) depth++;
						if (q.is("]") && --depth == 0) {
							close = j;
							break;
						}
						if (j > open) expr.append(q.text);
					}
					int idx;
					try {
						idx = (int) Conditionals.eval(expr.toString(), macros);
					} catch (RuntimeException e) {
						ctx.warn("unsupported: gl_FragData index " + expr + " is not constant");
						return;
					}
					k.text = "velo_FragData" + idx;
					for (int j = i + 1; j <= close; j++) {
						if (!toks.get(j).is("\n")) toks.get(j).text = toks.get(j).text.replaceAll("[^\n]", "");
					}
					fragData.add(idx);
				}
				case "gl_TexCoord" -> {
					k.text = "velo_TexCoord";
					usedGl.add(n);
					int open = nextSig(i);
					int idx = open >= 0 && toks.get(open).is("[") ? nextSig(open) : -1;
					int count = 8;
					if (idx >= 0 && toks.get(idx).kind == GlslTokens.NUM) {
						try {
							count = Integer.parseInt(toks.get(idx).text) + 1;
						} catch (NumberFormatException e) {
							count = 8;
						}
					}
					texCoordCount = Math.max(texCoordCount, count);
					builtinVaryings.add("velo_TexCoord");
				}
				case "gl_FrontColor" -> {
					if (vertex) {
						k.text = "velo_FrontColor";
						builtinVaryings.add("velo_FrontColor");
					}
				}
				case "gl_Color" -> {
					if (vertex) {
						k.text = "velo_Color";
						usedGl.add(n);
					} else {
						k.text = "velo_FrontColor";
						builtinVaryings.add("velo_FrontColor");
					}
				}
				case "gl_FogFragCoord" -> {
					k.text = "velo_FogFragCoord";
					builtinVaryings.add("velo_FogFragCoord");
				}
				case "gl_BackColor", "gl_FrontSecondaryColor", "gl_BackSecondaryColor", "gl_ClipVertex" -> {
					k.text = "velo_unused_" + n.substring(3);
					usedGl.add(n);
				}
				case "gl_Vertex", "gl_Normal", "gl_MultiTexCoord0", "gl_MultiTexCoord1", "gl_MultiTexCoord2", "gl_MultiTexCoord3",
						"gl_MultiTexCoord4", "gl_MultiTexCoord5", "gl_MultiTexCoord6", "gl_MultiTexCoord7", "gl_SecondaryColor", "gl_FogCoord",
						"gl_ModelViewMatrix", "gl_ProjectionMatrix", "gl_ModelViewProjectionMatrix", "gl_NormalMatrix", "gl_TextureMatrix",
						"gl_ModelViewMatrixInverse", "gl_ProjectionMatrixInverse", "gl_ModelViewProjectionMatrixInverse",
						"gl_TextureMatrixInverse" -> {
					k.text = "velo_" + n.substring(3);
					usedGl.add(n);
				}
				case "gl_Fog" -> {
					int dot = nextSig(i);
					int member = dot < 0 ? -1 : nextSig(dot);
					if (dot < 0 || !toks.get(dot).is(".") || member < 0) return;
					String m = toks.get(member).text;
					k.text = "velo_Fog_" + m;
					for (int j = i + 1; j <= member; j++) toks.get(j).text = toks.get(j).text.replaceAll("[^\n]", "");
					usedGl.add("gl_Fog." + m);
				}
				default -> {
					// gl_Position, gl_FragCoord, gl_VertexID ... are valid in 4.50
				}
			}
		}

		// ---- emission ----

		String emit(String block) {
			Kind kind = ctx.kind;
			boolean fs = kind == Kind.FULLSCREEN || kind == Kind.COMPUTE;
			StringBuilder h = new StringBuilder("#version 450\n");
			// fixed-function uniforms live in the block (non-fullscreen); register before the block is written
			h.append(block);
			StringBuilder p = new StringBuilder();
			if (vertex && fs) {
				// a real quad (two triangles over 0..1), not one oversized triangle: packs that shrink the quad in their
				// vertex stage (render scale, sub-rect passes) need its corners where GL's quad has them
				p.append(Boolean.getBoolean("velo.packTriangle")
						? "vec2 velo_quadUV() { return vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2); }\n"
						: "vec2 velo_quadUV() { int i = gl_VertexIndex > 2 ? 6 - gl_VertexIndex : gl_VertexIndex; "
						+ "return vec2(i == 1 || i == 3 ? 1.0 : 0.0, i >= 2 ? 1.0 : 0.0); }\n");
			}
			for (String g : usedGl) {
				String def = fixedFunction(g, fs);
				if (def != null) p.append(def).append('\n');
			}
			if (vertex) {
				for (Map.Entry<String, String> e : implicitIn.entrySet()) {
					p.append("in ").append(e.getValue()).append(' ').append(e.getKey()).append(";\n");
				}
				for (String b : builtinVaryings) p.append(varyingDecl(b, "out")).append('\n');
				for (Map.Entry<String, String> e : extraOut.entrySet()) {
					p.append(ioDecl(e.getKey(), e.getValue(), "out")).append('\n');
				}
			} else {
				for (String b : builtinVaryings) p.append(varyingDecl(b, "in")).append('\n');
				for (int i : fragData) {
					if (fragOutputs.containsKey(i)) ctx.warn("gl_FragData[" + i + "] and an out variable share location " + i);
					p.append("layout(location = ").append(i).append(") out vec4 velo_FragData").append(i).append(";\n");
				}
			}
			for (String m : stageMacros) p.append(m).append('\n');
			if (helpers.contains("ftransform")) {
				p.append("vec4 velo_ftransform() { return velo_ProjectionMatrix * (velo_ModelViewMatrix * velo_Vertex); }\n");
			}
			if (helpers.contains("shadow")) p.append(SHADOW_HELPERS);
			StringBuilder main = new StringBuilder("\nvoid main() {\n");
			if (vertex) {
				if (builtinVaryings.contains("velo_FrontColor")) main.append("\tvelo_FrontColor = vec4(1.0);\n");
				if (builtinVaryings.contains("velo_FogFragCoord")) main.append("\tvelo_FogFragCoord = 0.0;\n");
				if (builtinVaryings.contains("velo_TexCoord")) {
					main.append("\tfor (int i = 0; i < ").append(texCoordCount).append("; i++) velo_TexCoord[i] = vec4(0.0, 0.0, 0.0, 1.0);\n");
				}
				for (Map.Entry<String, String> e : extraOut.entrySet()) {
					if (!e.getValue().contains("[")) main.append('\t').append(e.getKey()).append(" = ").append(zero(e.getValue(), 0)).append(";\n");
				}
			}
			main.append("\tvelo_main();\n");
			if (vertex && fs) main.append("\tgl_Position.z = 0.0;\n");
			main.append("}\n");
			return h + p.toString() + "#line 1\n" + GlslTokens.join(toks) + main;
		}

		private String varyingDecl(String b, String dir) {
			String at = "layout(location = " + locationMark(b) + ") ";
			return switch (b) {
				case "velo_FrontColor" -> at + dir + " vec4 velo_FrontColor;";
				case "velo_FogFragCoord" -> at + dir + " float velo_FogFragCoord;";
				case "velo_TexCoord" -> at + dir + " vec4 velo_TexCoord[" + Math.max(1, texCoordCount) + "];";
				default -> "";
			};
		}

		private String ioDecl(String name, String type, String dir) {
			String base = type;
			String arr = "";
			int br = type.indexOf('[');
			if (br >= 0) {
				base = type.substring(0, br);
				arr = type.substring(br);
			}
			boolean intType = base.startsWith("int") || base.startsWith("uint") || base.startsWith("ivec") || base.startsWith("uvec");
			return "layout(location = " + locationMark(name) + ") " + (intType ? "flat " : "") + dir + " " + base + " " + name + arr + ";";
		}

		/** Definition of a fixed-function stand-in (null when it needs none here). */
		private String fixedFunction(String g, boolean fs) {
			if (fs) {
				return switch (g) {
					case "gl_Vertex", "gl_MultiTexCoord0" -> "#define velo_" + g.substring(3) + " vec4(velo_quadUV(), 0.0, 1.0)";
					case "gl_MultiTexCoord1", "gl_MultiTexCoord2", "gl_MultiTexCoord3", "gl_MultiTexCoord4", "gl_MultiTexCoord5",
							"gl_MultiTexCoord6", "gl_MultiTexCoord7" -> "#define velo_" + g.substring(3) + " vec4(0.0, 0.0, 0.0, 1.0)";
					case "gl_Color" -> "#define velo_Color vec4(1.0)";
					case "gl_SecondaryColor" -> "#define velo_SecondaryColor vec4(0.0)";
					case "gl_FogCoord" -> "#define velo_FogCoord 0.0";
					case "gl_Normal" -> "#define velo_Normal vec3(0.0, 0.0, 1.0)";
					case "gl_ModelViewMatrix", "gl_ModelViewMatrixInverse" -> "#define velo_" + g.substring(3) + " mat4(1.0)";
					case "gl_ProjectionMatrix", "gl_ModelViewProjectionMatrix" -> "#define velo_" + g.substring(3) + " " + ORTHO;
					case "gl_ProjectionMatrixInverse", "gl_ModelViewProjectionMatrixInverse" -> "#define velo_" + g.substring(3) + " " + ORTHO_INV;
					case "gl_NormalMatrix" -> "#define velo_NormalMatrix mat3(1.0)";
					case "gl_TextureMatrix", "gl_TextureMatrixInverse" -> "const mat4 velo_" + g.substring(3) + "[2] = mat4[2](mat4(1.0), mat4(1.0));";
					case "gl_BackColor", "gl_FrontSecondaryColor", "gl_BackSecondaryColor", "gl_ClipVertex" -> "vec4 velo_unused_" + g.substring(3) + ";";
					default -> fog(g);
				};
			}
			return switch (g) {
				case "gl_Vertex", "gl_Color", "gl_MultiTexCoord0", "gl_MultiTexCoord1", "gl_MultiTexCoord2", "gl_Normal" -> {
					if (!vertex) yield null;
					yield "in " + PackUniforms.VERTEX_ATTRIBUTES.get("velo_" + g.substring(3)) + " velo_" + g.substring(3) + ";";
				}
				case "gl_MultiTexCoord3", "gl_MultiTexCoord4", "gl_MultiTexCoord5", "gl_MultiTexCoord6", "gl_MultiTexCoord7" ->
						"#define velo_" + g.substring(3) + " vec4(0.0, 0.0, 0.0, 1.0)";
				case "gl_SecondaryColor" -> "#define velo_SecondaryColor vec4(0.0)";
				case "gl_FogCoord" -> "#define velo_FogCoord 0.0";
				case "gl_ModelViewMatrix", "gl_ProjectionMatrix", "gl_NormalMatrix", "gl_TextureMatrix" -> null; // block members
				case "gl_ModelViewProjectionMatrix" -> "#define velo_ModelViewProjectionMatrix (velo_ProjectionMatrix * velo_ModelViewMatrix)";
				case "gl_ModelViewMatrixInverse" -> "#define velo_ModelViewMatrixInverse inverse(velo_ModelViewMatrix)";
				case "gl_ProjectionMatrixInverse" -> "#define velo_ProjectionMatrixInverse inverse(velo_ProjectionMatrix)";
				case "gl_ModelViewProjectionMatrixInverse" ->
						"#define velo_ModelViewProjectionMatrixInverse inverse(velo_ProjectionMatrix * velo_ModelViewMatrix)";
				case "gl_TextureMatrixInverse" -> "#define velo_TextureMatrixInverse velo_TextureMatrix";
				case "gl_BackColor", "gl_FrontSecondaryColor", "gl_BackSecondaryColor", "gl_ClipVertex" -> "vec4 velo_unused_" + g.substring(3) + ";";
				default -> fog(g);
			};
		}

		private String fog(String g) {
			if (!g.startsWith("gl_Fog.")) return null;
			String m = g.substring("gl_Fog.".length());
			String fogColor = ctx.uniforms.containsKey("fogColor") && ctx.uniforms.get("fogColor").type.equals("vec4") ? "fogColor"
					: "vec4(fogColor, 1.0)";
			return switch (m) {
				case "start" -> "#define velo_Fog_start fogStart";
				case "end" -> "#define velo_Fog_end fogEnd";
				case "density" -> "#define velo_Fog_density fogDensity";
				case "scale" -> "#define velo_Fog_scale (1.0 / (fogEnd - fogStart))";
				case "color" -> "#define velo_Fog_color " + fogColor;
				default -> "#define velo_Fog_" + m + " 0.0";
			};
		}
	}

	/** Registers block members the fixed-function stand-ins need (called after both stages are parsed). */
	private static void registerFixedFunction(Ctx ctx, Stage s) {
		boolean fs = ctx.kind == Kind.FULLSCREEN || ctx.kind == Kind.COMPUTE;
		for (String g : s.usedGl) {
			if (g.startsWith("gl_Fog.")) {
				switch (g.substring(7)) {
					case "start", "scale" -> {
						ctx.addUniform("fogStart", "float", 0);
						ctx.addUniform("fogEnd", "float", 0);
					}
					case "end" -> ctx.addUniform("fogEnd", "float", 0);
					case "density" -> ctx.addUniform("fogDensity", "float", 0);
					case "color" -> {
						if (!ctx.uniforms.containsKey("fogColor")) ctx.addUniform("fogColor", "vec3", 0);
					}
					default -> {
					}
				}
				continue;
			}
			if (fs) continue;
			switch (g) {
				case "gl_ModelViewMatrix", "gl_ModelViewMatrixInverse", "gl_ModelViewProjectionMatrix", "gl_ModelViewProjectionMatrixInverse" -> {
					ctx.addUniform("velo_ModelViewMatrix", "mat4", 0);
					if (g.contains("Projection")) ctx.addUniform("velo_ProjectionMatrix", "mat4", 0);
				}
				case "gl_ProjectionMatrix", "gl_ProjectionMatrixInverse" -> ctx.addUniform("velo_ProjectionMatrix", "mat4", 0);
				case "gl_NormalMatrix" -> ctx.addUniform("velo_NormalMatrix", "mat3", 0);
				case "gl_TextureMatrix", "gl_TextureMatrixInverse" -> ctx.addUniform("velo_TextureMatrix", "mat4", 2);
				default -> {
				}
			}
		}
	}

	private static boolean isImage(String type) {
		return type.startsWith("image") || type.startsWith("iimage") || type.startsWith("uimage");
	}

	private static boolean isOpaque(String type) {
		return type.contains("sampler") || type.contains("image") || type.equals("atomic_uint");
	}

	private static String zero(String type, int arr) {
		String base = type.contains("[") ? type.substring(0, type.indexOf('[')) : type;
		String one = base.equals("bool") ? "false" : base + "(0)";
		if (arr <= 0) return one;
		StringBuilder b = new StringBuilder(base).append('[').append(arr).append("](");
		for (int i = 0; i < arr; i++) b.append(i > 0 ? ", " : "").append(one);
		return b.append(')').toString();
	}

	private static String fullscreenAttribute(String name, String type) {
		return switch (name) {
			case "vaPosition" -> "vec3(velo_quadUV(), 0.0)";
			case "vaUV0" -> "velo_quadUV()";
			case "vaColor" -> "vec4(1.0)";
			default -> zero(type, 0);
		};
	}

	private static String bufferName(String n) {
		Integer legacy = LEGACY_BUFFERS.get(n);
		return legacy != null ? "colortex" + legacy : n;
	}

	private static String normalizeConst(String n) {
		for (Map.Entry<String, Integer> e : LEGACY_BUFFERS.entrySet()) {
			if (n.startsWith(e.getKey()) && n.length() > e.getKey().length() && Character.isUpperCase(n.charAt(e.getKey().length()))) {
				return "colortex" + e.getValue() + n.substring(e.getKey().length());
			}
		}
		return n;
	}

	/** The ortho projection that maps the 0..1 quad to clip space (xy scale 2, translate -1; z kept at 0). */
	private static final String ORTHO = "mat4(2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, -1.0, 0.0, 1.0)";
	private static final String ORTHO_INV = "mat4(0.5, 0.0, 0.0, 0.0, 0.0, 0.5, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.5, 0.5, 0.0, 1.0)";

	/**
	 * sampler2DShadow replacement: depth compare (GL_LEQUAL) with bilinear PCF from a 4-texel gather, which is what
	 * hardware shadow filtering gives on a linear-filtered shadow sampler.
	 */
	private static final String SHADOW_HELPERS = """
			float velo_shadowCompare(sampler2D s, vec3 c) {
				vec2 size = vec2(textureSize(s, 0));
				vec2 p = c.xy * size - 0.5;
				vec2 f = fract(p);
				vec4 d = textureGather(s, (floor(p) + 1.0) / size, 0);
				vec4 r = step(vec4(c.z), d);
				return mix(mix(r.w, r.z, f.x), mix(r.x, r.y, f.x), f.y);
			}
			vec4 velo_shadow2D(sampler2D s, vec3 c) { return vec4(velo_shadowCompare(s, c)); }
			vec4 velo_shadow2D(sampler2D s, vec3 c, float bias) { return vec4(velo_shadowCompare(s, c)); }
			vec4 velo_shadow2DLod(sampler2D s, vec3 c, float lod) { return vec4(velo_shadowCompare(s, c)); }
			vec4 velo_shadow2DProj(sampler2D s, vec4 c) { return vec4(velo_shadowCompare(s, c.xyz / c.w)); }
			float velo_shadowTexture(sampler2D s, vec3 c) { return velo_shadowCompare(s, c); }
			float velo_shadowTexture(sampler2D s, vec3 c, float bias) { return velo_shadowCompare(s, c); }
			float velo_shadowTextureLod(sampler2D s, vec3 c, float lod) { return velo_shadowCompare(s, c); }
			float velo_shadowTextureGrad(sampler2D s, vec3 c, vec2 dx, vec2 dy) { return velo_shadowCompare(s, c); }
			vec4 velo_shadowGather(sampler2D s, vec2 p, float ref) { return step(vec4(ref), textureGather(s, p, 0)); }
			float velo_shadowTextureOffset(sampler2D s, vec3 c, ivec2 o) {
				return velo_shadowCompare(s, vec3(c.xy + vec2(o) / vec2(textureSize(s, 0)), c.z));
			}
			""";
}

package net.veloclient.velo.shaderpack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pack read, preprocessed and translated - everything the runtime needs, built off the render thread. No game code
 * here: the same object is what the offline checks look at.
 *
 * <p>{@link #status} is the honest verdict: {@link Status#READY} when every screen pass translated and nothing the
 * passes read depends on the geometry programs; {@link Status#PARTIAL} when the passes read buffers only the pack's
 * {@code gbuffers_*} programs would fill (they don't run on this renderer yet: the picture will be wrong);
 * {@link Status#UNSUPPORTED} when a screen pass can't run at all.
 */
public final class LoadedPack {

	public enum Status { READY, PARTIAL, UNSUPPORTED }

	/** One screen pass in frame order; {@code compute} is set for a compute program (name ends in ".csh"). */
	public record Pass(String name, TranslatedProgram program, Compute compute) {
		public Pass(String name, TranslatedProgram program) {
			this(name, program, null);
		}
	}

	/**
	 * How a compute program is dispatched: fixed work groups ({@code x, y, z}), or ({@code render}) enough groups of the
	 * local size to cover the screen scaled by {@code rx, ry}.
	 */
	public record Compute(int x, int y, int z, boolean render, float rx, float ry, int lx, int ly, int lz) {
	}

	/**
	 * A custom image (image.<name> in shaders.properties): read as {@code sampler}, written as {@code name}; 3D when
	 * {@code depth > 0}; {@code relative}: width/height are screen scales.
	 */
	public record Image(String name, String sampler, String pixelFormat, String internalFormat, String pixelType, boolean clear,
			boolean relative, float width, float height, int depth) {
	}

	/** The pack's custom images. */
	public final List<Image> images = new ArrayList<>();
	/** The pack's storage buffers (bufferObject.N), by index. */
	public final Map<Integer, BufferObject> bufferObjects = new TreeMap<>();

	/**
	 * bufferObject.N = bytes [relative scaleX scaleY]: a zeroed storage buffer, screen-relative ones bytes per pixel of
	 * the scaled screen.
	 */
	public record BufferObject(int index, long bytes, boolean relative, float scaleX, float scaleY) {
		public long size(int screenW, int screenH) {
			if (!relative) return Math.max(16, bytes);
			return Math.max(16, bytes * Math.max(1, Math.round(screenW * scaleX)) * Math.max(1, Math.round(screenH * scaleY)));
		}
	}

	static Map<Integer, BufferObject> parseBufferObjects(Map<String, String> props, List<String> notes) {
		Map<Integer, BufferObject> out = new TreeMap<>();
		for (Map.Entry<String, String> e : props.entrySet()) {
			if (!e.getKey().startsWith("bufferObject.")) continue;
			String[] v = e.getValue().trim().split("\\s+");
			try {
				int index = Integer.parseInt(e.getKey().substring(13).trim());
				boolean relative = v.length >= 4 && Boolean.parseBoolean(v[1]);
				out.put(index, new BufferObject(index, Long.parseLong(v[0]), relative, relative ? Float.parseFloat(v[2]) : 1f,
						relative ? Float.parseFloat(v[3]) : 1f));
			} catch (RuntimeException ex) {
				notes.add(e.getKey() + ": buffer layout not understood (" + e.getValue().trim() + ")");
			}
		}
		return out;
	}

	/** A custom uniform from shaders.properties (or a variable: computed, never bound). */
	public record Custom(String name, String type, Expr expr, boolean variable) {
	}

	public final String name;
	public final List<Pass> passes;
	/** {@code colortexN -> format name} merged over every program (packs declare them in one file). */
	public final Map<String, String> formats;
	/** Other {@code const} settings merged over every program. */
	public final Map<String, String> constants;
	public final List<Custom> custom;
	public final Map<String, String> properties;
	public final Status status;
	/** Why the pack isn't READY (one line), or null. */
	public final String reason;
	/** Everything worth logging (translation warnings, skipped programs). */
	public final List<String> notes;
	/** Geometry programs present in the pack - for the status line. */
	public final List<String> geometryPrograms;
	/** The translated geometry programs (gbuffers_*, shadow) that compiled offline-clean, by name. */
	public final Map<String, TranslatedProgram> geometry;
	/** block.properties: plain block name ("oak_leaves") -> the pack's id (first one listed wins). */
	public final Map<String, Integer> blockIds;
	/**
	 * Custom textures from shaders.properties: {@code "noise"} (texture.noise) and {@code "<stage>.<buffer>"}
	 * (texture.deferred.colortex3, texture.gbuffers.colortex7 ...; buffer names canonical) -> the image. In that stage the
	 * sampler reads the image instead of the buffer.
	 */
	public final Map<String, CustomTexture> textures = new java.util.LinkedHashMap<>();

	/**
	 * A pack texture: a PNG of the pack ({@code png}), a game texture ({@code resource}, "minecraft:textures/...") or raw
	 * texel data ({@code raw}: a .dat file with its layout), and its filtering: blur = linear, clamp = clamp to edge.
	 */
	public record CustomTexture(String path, byte[] png, boolean blur, boolean clamp, Raw raw, String resource) {
	}

	/** Raw texel data from shaders.properties: {@code <file> TEXTURE_2D|TEXTURE_3D <internal> <w> <h> [<d>] <format> <type>}. */
	public record Raw(int dims, String internalFormat, int width, int height, int depth, String pixelFormat, String pixelType, byte[] data) {
	}

	private static final Map<String, String> LEGACY_NAMES = Map.of("gcolor", "colortex0", "gdepth", "colortex1", "gnormal", "colortex2",
			"composite", "colortex3", "gaux1", "colortex4", "gaux2", "colortex5", "gaux3", "colortex6", "gaux4", "colortex7");

	private static Raw parseRaw(String[] v, byte[] data) {
		try {
			String type = v[1];
			if (type.equals("TEXTURE_3D") && v.length >= 8) {
				return new Raw(3, v[2], Integer.parseInt(v[3]), Integer.parseInt(v[4]), Integer.parseInt(v[5]), v[6], v[7], data);
			}
			if ((type.equals("TEXTURE_2D") || type.equals("TEXTURE_RECTANGLE")) && v.length >= 7) {
				return new Raw(2, v[2], Integer.parseInt(v[3]), Integer.parseInt(v[4]), 1, v[5], v[6], data);
			}
			if (type.equals("TEXTURE_1D") && v.length >= 6) {
				return new Raw(1, v[2], Integer.parseInt(v[3]), 1, 1, v[4], v[5], data);
			}
		} catch (NumberFormatException ignored) {
			// not understood
		}
		return null;
	}

	private void loadTextures(PackSource src, Map<String, String> props, List<String> notes) {
		for (Map.Entry<String, String> e : props.entrySet()) {
			String key = e.getKey();
			String[] parts = key.split("\\.");
			String slot;
			if (key.startsWith("customTexture.") && parts.length == 2) {
				// a sampler of that name in every program
				slot = "custom." + parts[1];
			} else if (!key.startsWith("texture.")) {
				continue;
			} else if (parts.length == 2 && parts[1].equals("noise")) {
				slot = "noise";
			} else if (parts.length == 3 || parts.length == 4) {
				// texture.<stage>.<buffer>[.1]: the ".1" form names the alternate side - one texture for both here
				String buffer = LEGACY_NAMES.getOrDefault(parts[2], parts[2]);
				slot = parts[1] + "." + buffer;
			} else {
				continue;
			}
			String[] v = e.getValue().trim().split("\\s+");
			String value = v[0];
			if (value.contains(":")) {
				textures.put(slot, new CustomTexture(value, null, false, false, null, value));
				continue;
			}
			String path = value.startsWith("/") ? value : "/" + value;
			byte[] bytes = src.readBytes(path);
			if (bytes == null) {
				notes.add(key + ": " + value + " not found in the pack");
				continue;
			}
			boolean blur = false, clamp = false;
			String meta = src.read(path + ".mcmeta");
			if (meta != null) {
				blur = meta.replaceAll("\\s", "").contains("\"blur\":true");
				clamp = meta.replaceAll("\\s", "").contains("\"clamp\":true");
			}
			if (v.length > 1) {
				Raw raw = parseRaw(v, bytes);
				if (raw == null) {
					notes.add(key + ": raw texture layout not understood (" + e.getValue().trim() + ") - not loaded");
					continue;
				}
				// raw textures filter linearly and repeat unless an .mcmeta says otherwise
				textures.put(slot, new CustomTexture(path, null, meta == null || blur, clamp, raw, null));
				continue;
			}
			if (!value.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
				notes.add(key + ": " + value + " is no PNG - not loaded");
				continue;
			}
			textures.put(slot, new CustomTexture(path, bytes, blur, clamp, null, null));
		}
	}

	private LoadedPack(String name, List<Pass> passes, Map<String, String> formats, Map<String, String> constants, List<Custom> custom,
			Map<String, String> properties, Status status, String reason, List<String> notes, List<String> geometryPrograms,
			Map<String, TranslatedProgram> geometry, Map<String, Integer> blockIds) {
		this.name = name;
		this.passes = passes;
		this.formats = formats;
		this.constants = constants;
		this.custom = custom;
		this.properties = properties;
		this.status = status;
		this.reason = reason;
		this.notes = notes;
		this.geometryPrograms = geometryPrograms;
		this.geometry = geometry;
		this.blockIds = blockIds;
	}

	/** The program a geometry pass falls back to when the pack doesn't have it (the pack format's fallback chain). */
	public TranslatedProgram geometryProgram(String... chain) {
		for (String name : chain) {
			TranslatedProgram p = geometry.get(name);
			if (p != null) {
				return p;
			}
		}
		return null;
	}

	static Map<String, Integer> parseBlockIds(String text) {
		Map<String, Integer> ids = new LinkedHashMap<>();
		if (text == null) {
			return ids;
		}
		String joined = text.replace("\\\r\n", " ").replace("\\\n", " ");
		for (String line : joined.split("\\r?\\n")) {
			line = line.trim();
			if (!line.startsWith("block.") || !line.contains("=")) {
				continue;
			}
			int eq = line.indexOf('=');
			int id;
			try {
				id = Integer.parseInt(line.substring(6, eq).trim());
			} catch (NumberFormatException e) {
				continue;
			}
			for (String token : line.substring(eq + 1).trim().split("\\s+")) {
				String name = token;
				if (name.startsWith("minecraft:")) {
					name = name.substring(10);
				}
				int colon = name.indexOf(':');
				if (colon >= 0) {
					name = name.substring(0, colon);
				}
				if (!name.isEmpty()) {
					ids.putIfAbsent(name, id);
				}
			}
		}
		return ids;
	}

	/** Geometry programs that run on Vulkan besides terrain and water (the game's own entities, block entities ...). */
	public static final java.util.Set<String> RUNNING = java.util.Set.of("gbuffers_entities", "gbuffers_entities_translucent", "gbuffers_block",
			"gbuffers_block_translucent", "gbuffers_armor_glint", "gbuffers_spidereyes", "gbuffers_weather", "gbuffers_particles",
			"gbuffers_particles_translucent", "gbuffers_skybasic", "gbuffers_skytextured");
	/**
	 * Geometry programs that only draw when something of their kind is on screen (rain, lightning, outlines ...): a
	 * buffer only they fill stays clear without them - what the pack itself sees when none is there.
	 */
	public static final java.util.Set<String> OCCASIONAL = java.util.Set.of("gbuffers_entities_glowing", "gbuffers_lightning", "gbuffers_beaconbeam",
			"gbuffers_damagedblock", "gbuffers_line");

	/** The programs the terrain is drawn with (the pack format's fallback order); these run on Vulkan. */
	public static final List<String> TERRAIN_CHAIN = List.of("gbuffers_terrain", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

	private static final Pattern NUMBERED = Pattern.compile("(prepare|deferred|composite|begin|shadowcomp)(\\d*)(?:_([a-z]))?");

	/**
	 * Frame order: begin, shadowcomp, prepare, deferred, composite (each by number), then final; a pass's compute
	 * programs (X.csh, X_a.csh ... X_z.csh) right before its screen pass. -1: not a screen pass.
	 */
	static int order(String name) {
		boolean compute = name.endsWith(".csh");
		String base = compute ? name.substring(0, name.length() - 4) : name;
		if (base.equals("final")) {
			return 5_000 * 32 + (compute ? 0 : 31);
		}
		Matcher m = NUMBERED.matcher(base);
		if (!m.matches() || !compute && m.group(3) != null) {
			return -1;
		}
		int n = m.group(2).isEmpty() ? 0 : Integer.parseInt(m.group(2));
		int stage = switch (m.group(1)) {
			case "begin" -> 0;
			case "shadowcomp" -> 1;
			case "prepare" -> 2;
			case "deferred" -> 3;
			default -> 4;
		};
		int slot = !compute ? 31 : m.group(3) == null ? 0 : 1 + (m.group(3).charAt(0) - 'a');
		return (stage * 1000 + n) * 32 + slot;
	}

	private static final Pattern LOCAL_SIZE = Pattern.compile("layout\\s*\\(([^)]*local_size[^)]*)\\)\\s*in\\s*;");
	private static final Pattern WORK_GROUPS = Pattern.compile(
			"const\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)");
	private static final Pattern WORK_GROUPS_RENDER = Pattern.compile(
			"const\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(\\s*([\\d.]+)\\s*,\\s*([\\d.]+)\\s*\\)");

	/** Dispatch size of a translated compute program (its local size and workGroups / workGroupsRender). */
	static Compute dispatch(String src) {
		int lx = 1, ly = 1, lz = 1;
		Matcher l = LOCAL_SIZE.matcher(src);
		if (l.find()) {
			for (String kv : l.group(1).split(",")) {
				String[] p = kv.split("=");
				if (p.length != 2) continue;
				int v = Integer.parseInt(p[1].trim());
				switch (p[0].trim()) {
					case "local_size_x" -> lx = v;
					case "local_size_y" -> ly = v;
					case "local_size_z" -> lz = v;
					default -> {
					}
				}
			}
		}
		Matcher w = WORK_GROUPS.matcher(src);
		if (w.find()) {
			return new Compute(Integer.parseInt(w.group(1)), Integer.parseInt(w.group(2)), Integer.parseInt(w.group(3)), false, 1f, 1f, lx, ly, lz);
		}
		Matcher r = WORK_GROUPS_RENDER.matcher(src);
		if (r.find()) {
			return new Compute(1, 1, 1, true, Float.parseFloat(r.group(1)), Float.parseFloat(r.group(2)), lx, ly, lz);
		}
		return new Compute(1, 1, 1, true, 1f, 1f, lx, ly, lz);
	}

	/** image.<name> entries of shaders.properties. */
	static List<Image> parseImages(Map<String, String> props, List<String> notes) {
		List<Image> out = new ArrayList<>();
		for (Map.Entry<String, String> e : props.entrySet()) {
			if (!e.getKey().startsWith("image.")) continue;
			String name = e.getKey().substring(6);
			String[] v = e.getValue().trim().split("\\s+");
			try {
				boolean relative = Boolean.parseBoolean(v[5]);
				int depth = !relative && v.length >= 9 ? Integer.parseInt(v[8]) : 0;
				out.add(new Image(name, v[0], v[1].toUpperCase(java.util.Locale.ROOT), v[2].toLowerCase(java.util.Locale.ROOT),
						v[3].toUpperCase(java.util.Locale.ROOT), Boolean.parseBoolean(v[4]), relative, Float.parseFloat(v[6]), Float.parseFloat(v[7]), depth));
			} catch (RuntimeException ex) {
				notes.add(e.getKey() + ": image layout not understood (" + e.getValue().trim() + ")");
			}
		}
		return out;
	}

	/** GLSL image format qualifier for a buffer format name ("RGBA16F" -> "rgba16f"; three-channel ones get alpha). */
	static String imageFormat(String format) {
		String f = format == null ? "RGBA8" : format.toUpperCase(java.util.Locale.ROOT);
		f = switch (f) {
			case "RGB8" -> "RGBA8";
			case "RGB16" -> "RGBA16";
			case "RGB16F" -> "RGBA16F";
			case "RGB32F" -> "RGBA32F";
			case "RGB8_SNORM" -> "RGBA8_SNORM";
			default -> f;
		};
		return f.toLowerCase(java.util.Locale.ROOT);
	}

	private static final Pattern FORMAT_MARK = Pattern.compile("@VFMT:(colortex\\d+)@");

	/** colorimg<n> declarations without a format get the buffer's format, known once every program is read. */
	private static TranslatedProgram resolveImageFormats(TranslatedProgram tp, Map<String, String> formats) {
		java.util.function.UnaryOperator<String> fix = src -> {
			if (src == null || !src.contains("@VFMT:")) return src;
			return FORMAT_MARK.matcher(src).replaceAll(m -> imageFormat(formats.get(m.group(1))));
		};
		String v = fix.apply(tp.vertex());
		String f = fix.apply(tp.fragment());
		String g = fix.apply(tp.geometry());
		if (v == tp.vertex() && f == tp.fragment() && g == tp.geometry()) return tp;
		return new TranslatedProgram(tp.name(), tp.kind(), v, f, tp.uniforms(), tp.uniformBlockSize(), tp.samplers(), tp.drawBuffers(),
				tp.bufferFormats(), tp.constants(), tp.warnings(), g, tp.storageBuffers());
	}

	/**
	 * Loads a pack folder or zip. Never throws for a broken pack: the problem ends up in {@link #status}/{@link #reason}.
	 *
	 * @param overrides option values the user changed ({@code NAME -> value})
	 */
	public static LoadedPack load(Path path, Map<String, String> overrides) {
		String packName = path.getFileName().toString();
		List<String> notes = new ArrayList<>();
		try (PackSource src = PackSource.open(path)) {
			packName = src.name();
			PackOptions options = PackOptions.collect(src);
			overrides.forEach(options::set);
			PackProperties props = PackProperties.load(src, options);
			List<Image> images = parseImages(props.raw(), notes);
			Map<Integer, BufferObject> bufferObjects = parseBufferObjects(props.raw(), notes);
			Map<String, String> imageFormats = new LinkedHashMap<>();
			for (Image im : images) {
				imageFormats.put(im.name(), im.internalFormat());
			}
			for (int i = 0; i < 16; i++) {
				imageFormats.put("colorimg" + i, "@VFMT:colortex" + i + "@");
			}
			Translator translator = new Translator(props.customUniforms().keySet()).imageFormats(imageFormats);
			Preprocessor pre = new Preprocessor(options);
			String world = src.hasFolder("world0") ? "world0" : "";
			List<String> names = new ArrayList<>(src.programNames(world));
			names.removeIf(n -> order(n) < 0 && order(n + ".csh") < 0 && !n.startsWith("gbuffers_") && !n.startsWith("shadow"));
			List<Pass> passes = new ArrayList<>();
			Map<String, String> formats = new LinkedHashMap<>();
			Map<String, TranslatedProgram> geometryPrograms = new LinkedHashMap<>();
			Map<String, String> constants = new LinkedHashMap<>();
			TreeSet<Integer> geometryWrites = new TreeSet<>();
			TreeSet<Integer> runningWrites = new TreeSet<>();
			Map<Integer, TreeSet<String>> occasional = new java.util.TreeMap<>();
			List<String> geometry = new ArrayList<>();
			String unsupported = null;
			for (String name : names) {
				String key = world.isEmpty() ? name : world + "/" + name;
				if (!props.programEnabled(key)) {
					notes.add(name + ": disabled by the pack's settings");
					continue;
				}
				String vsh = src.programPath(name, "vsh", world);
				String fsh = src.programPath(name, "fsh", world);
				String csh = src.programPath(name, "csh", world);
				boolean screen = order(name) >= 0;
				if (csh != null && order(name + ".csh") >= 0) {
					try {
						TranslatedProgram cp = translator.translateCompute(name + ".csh", pre.expand(src, csh), PackOptions.ENVIRONMENT);
						for (String w : cp.warnings()) {
							notes.add(name + ".csh: " + w);
						}
						if (!cp.supported()) {
							if (unsupported == null) {
								unsupported = name + ".csh: " + cp.warnings().stream().filter(w -> w.startsWith("unsupported: ")).findFirst().orElse("unsupported");
							}
						} else {
							passes.add(new Pass(name + ".csh", cp, dispatch(cp.fragment())));
						}
					} catch (RuntimeException e) {
						if (unsupported == null) unsupported = name + ".csh: " + e.getMessage();
						notes.add(name + ".csh: translation failed - " + e.getMessage());
					}
				}
				if (vsh == null || fsh == null) {
					continue;
				}
				TranslatedProgram tp;
				try {
					String gsh = src.programPath(name, "gsh", world);
					tp = gsh == null
							? translator.translate(name, pre.expand(src, vsh), pre.expand(src, fsh), Translator.kindOf(name), PackOptions.ENVIRONMENT)
							: translator.translate(name, pre.expand(src, vsh), pre.expand(src, gsh), pre.expand(src, fsh), Translator.kindOf(name),
									PackOptions.ENVIRONMENT);
				} catch (RuntimeException e) {
					if (screen && unsupported == null) {
						unsupported = name + ": " + e.getMessage();
					}
					notes.add(name + ": translation failed - " + e.getMessage());
					continue;
				}
				formats.putAll(tp.bufferFormats());
				constants.putAll(tp.constants());
				for (String w : tp.warnings()) {
					notes.add(name + ": " + w);
				}
				if (screen) {
					if (!tp.supported() && unsupported == null) {
						unsupported = name + ": " + tp.warnings().stream().filter(w -> w.startsWith("unsupported: ")).findFirst().orElse("unsupported");
					}
					if (name.startsWith("shadowcomp") && !Boolean.getBoolean("velo.packShadowcompAsScreen")) {
						// a fragment shadowcomp pass draws into the shadow buffers (shadowcolor<n>), not the colour buffers:
						// not wired yet - skipped rather than overwriting colortex<n>
						notes.add(name + ": fragment shadowcomp pass skipped (draws into the shadow buffers, not supported yet)");
					} else {
						passes.add(new Pass(name, tp));
					}
				} else {
					geometry.add(name);
					if (tp.supported()) {
						geometryPrograms.put(name, tp);
					}
					if (name.startsWith("gbuffers_") && !TERRAIN_CHAIN.contains(name) && !name.equals("gbuffers_water")) {
						for (int b : tp.drawBuffers()) {
							if (RUNNING.contains(name)) {
								runningWrites.add(b);
							} else if (OCCASIONAL.contains(name)) {
								occasional.computeIfAbsent(b, k -> new TreeSet<>()).add(name.substring(9));
							} else {
								geometryWrites.add(b);
							}
						}
					}
				}
			}
			passes.sort((a, b) -> Integer.compare(order(a.name()), order(b.name())));
			passes.replaceAll(p -> new Pass(p.name(), resolveImageFormats(p.program(), formats), p.compute()));
			geometryPrograms.replaceAll((k, tp) -> resolveImageFormats(tp, formats));
			List<Custom> custom = new ArrayList<>();
			for (PackProperties.CustomUniform c : props.custom()) {
				try {
					custom.add(new Custom(c.name(), c.type(), Expr.parse(c.expr()), c.isVariable()));
				} catch (RuntimeException e) {
					notes.add("custom uniform " + c.name() + ": " + e.getMessage() + " - reads as 0");
					custom.add(new Custom(c.name(), c.type(), Expr.parse("0"), c.isVariable()));
				}
			}
			// What the screen passes read before any of them wrote it: if the geometry programs are the only writers,
			// the pack needs the G-buffer (not available yet) and can't look right.
			TreeSet<Integer> written = new TreeSet<>(runningWrites);
			for (String t : TERRAIN_CHAIN) {
				if (geometryPrograms.containsKey(t)) {
					for (int b : geometryPrograms.get(t).drawBuffers()) {
						written.add(b);
					}
					break;
				}
			}
			if (geometryPrograms.containsKey("gbuffers_water")) {
				for (int b : geometryPrograms.get("gbuffers_water").drawBuffers()) {
					written.add(b);
				}
			}
			TreeSet<Integer> needsGeometry = new TreeSet<>();
			java.util.Set<Integer> occasionalNoted = new java.util.HashSet<>();
			for (Pass p : passes) {
				for (SamplerDecl s : p.program().samplers()) {
					String c = s.canonicalName();
					if (c.startsWith("colortex")) {
						int index = Integer.parseInt(c.substring(8));
						if (index != 0 && !written.contains(index) && geometryWrites.contains(index)) {
							needsGeometry.add(index);
						} else if (index != 0 && !written.contains(index) && occasional.containsKey(index) && occasionalNoted.add(index)) {
							notes.add("colortex" + index + " is filled only by its " + occasional.get(index) + " program(s), which don't run on Vulkan "
									+ "yet - it stays clear, as when none of those are on screen");
						}
					}
				}
				for (int b : p.program().drawBuffers()) {
					written.add(b);
				}
			}
			Status status = Status.READY;
			String reason = null;
			if (unsupported != null) {
				status = Status.UNSUPPORTED;
				reason = unsupported;
			} else if (passes.isEmpty()) {
				status = Status.UNSUPPORTED;
				reason = "no screen passes (deferred/composite/final) - only geometry programs";
			} else if (!needsGeometry.isEmpty()) {
				status = Status.PARTIAL;
				reason = "its screen passes read colortex" + needsGeometry + ", which only the pack's sky/hand/... programs fill - those "
						+ "don't run on Vulkan yet";
			}
			String blockFile = src.programPath("block", "properties", world);
			Map<String, Integer> blockIds = parseBlockIds(blockFile == null ? null : src.read(blockFile));
			LoadedPack loaded = new LoadedPack(packName, List.copyOf(passes), formats, constants, custom, props.raw(), status, reason, notes,
					geometry, geometryPrograms, blockIds);
			loaded.loadTextures(src, props.raw(), notes);
			loaded.images.addAll(images);
			loaded.bufferObjects.putAll(bufferObjects);
			return loaded;
		} catch (RuntimeException e) {
			return new LoadedPack(packName, List.of(), Map.of(), Map.of(), List.of(), Map.of(), Status.UNSUPPORTED,
					"can't read the pack: " + e, notes, List.of(), Map.of(), Map.of());
		}
	}

	/** One line for the menu / log. */
	public String summary() {
		String terrain = geometryProgram(TERRAIN_CHAIN.toArray(new String[0])) != null ? ", terrain, water, entity, hand, sky, weather + particle programs" : ", no terrain program";
		String shadow = geometryProgram("shadow") != null ? ", shadows" : "";
		return name + ": " + status + " (" + passes.size() + " screen passes" + terrain + shadow + "; clouds are drawn by the game)" + (reason == null ? "" : " - " + reason);
	}
}

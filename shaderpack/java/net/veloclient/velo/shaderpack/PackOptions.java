package net.veloclient.velo.shaderpack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pack's user options plus the fixed environment defines.
 * <p>
 * Options are read the way the pack format defines them:
 * <ul>
 * <li>value options: {@code #define NAME value // [a b c]} (a value list in the trailing comment);</li>
 * <li>toggles: {@code #define NAME} (on) or {@code //#define NAME} (off), recognised only when some file of the pack tests
 * the name with {@code #ifdef/#ifndef/defined}; in program entry files (.vsh/.fsh...) they also need a trailing comment,
 * which keeps stage and world markers like {@code #define FSH} out.</li>
 * </ul>
 * The first file (sorted path order) that declares an option sets its default. User changes made with
 * {@link #set(String, String)} are applied by {@link Preprocessor} by rewriting the option line in place, because the
 * pack's own {@code #define} would otherwise clash with an injected one.
 */
public final class PackOptions {
	/**
	 * Environment defines the loader provides to every program and to shaders.properties. Kept in one place:
	 * <ul>
	 * <li>{@code MC_VERSION 12111}: the newest version number packs know; 26.x renders like it;</li>
	 * <li>{@code MC_GL_VERSION / MC_GLSL_VERSION 460}: packs pick their modern code paths from these;</li>
	 * <li>{@code MC_OS_LINUX / MC_OS_WINDOWS / MC_OS_MAC}: by {@code os.name};</li>
	 * <li>{@code MC_RENDER_QUALITY / MC_SHADOW_QUALITY 1.0}: no render scaling;</li>
	 * <li>{@code MC_HAND_DEPTH 0.125}: the hand depth range packs expect;</li>
	 * <li>{@link #MODERN_LOADER_DEFINE};</li>
	 * <li>{@code MC_RENDER_STAGE_*}: the render stage ids compared with the {@code renderStage} uniform (the runtime must
	 * use the same numbers, see {@link #RENDER_STAGES}).</li>
	 * </ul>
	 * Vendor/renderer defines are left out on purpose: packs only use them for driver workarounds.
	 */
	public static final Map<String, String> ENVIRONMENT;

	/** The define packs test for the modern loader; without it they take legacy paths that rely on GL-only behaviour. */
	public static final String MODERN_LOADER_DEFINE = "IS_IRIS";

	/** Render stage name (without the {@code MC_RENDER_STAGE_} prefix) -> value of the {@code renderStage} uniform. */
	public static final Map<String, Integer> RENDER_STAGES;

	/** Vanilla biome (Biomes field name, i.e. the id path upper-cased) -> the number of its BIOME_ constant. */
	public static final Map<String, Integer> BIOME_IDS;

	static {
		Map<String, String> env = new LinkedHashMap<>();
		env.put("MC_VERSION", "12111");
		env.put("MC_GL_VERSION", "460");
		env.put("MC_GLSL_VERSION", "460");
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		env.put(os.contains("win") ? "MC_OS_WINDOWS" : os.contains("mac") ? "MC_OS_MAC" : "MC_OS_LINUX", "");
		env.put("MC_RENDER_QUALITY", "1.0");
		env.put("MC_SHADOW_QUALITY", "1.0");
		env.put("MC_HAND_DEPTH", "0.125");
		// normal and specular maps are always "on" (flat normal / black specular textures when the resource pack has none)
		env.put("MC_NORMAL_MAP", "");
		env.put("MC_SPECULAR_MAP", "");
		env.put(MODERN_LOADER_DEFINE, "");
		Map<String, Integer> stages = new LinkedHashMap<>();
		String[] names = { "NONE", "SKY", "SUNSET", "CUSTOM_SKY", "SUN", "MOON", "STARS", "VOID", "TERRAIN_SOLID", "TERRAIN_CUTOUT_MIPPED",
				"TERRAIN_CUTOUT", "ENTITIES", "BLOCK_ENTITIES", "DESTROY", "OUTLINE", "DEBUG", "HAND_SOLID", "TERRAIN_TRANSLUCENT",
				"TRIPWIRE", "PARTICLES", "CLOUDS", "RAIN_SNOW", "WORLD_BORDER", "HAND_TRANSLUCENT" };
		for (int i = 0; i < names.length; i++) {
			stages.put(names[i], i);
			env.put("MC_RENDER_STAGE_" + names[i], String.valueOf(i));
		}
		RENDER_STAGES = Collections.unmodifiableMap(stages);
		// biome constants for in(biome, BIOME_X) and #if biome tests: the vanilla biomes, numbered in declaration order
		// (the biome uniform uses the same numbers), plus the precipitation values of biome_precipitation
		Map<String, Integer> biomes = new LinkedHashMap<>();
		try {
			// the keys' values, not the field names: field names are obfuscated on older versions
			for (java.lang.reflect.Field f : net.minecraft.world.level.biome.Biomes.class.getFields()) {
				if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.get(null) instanceof net.minecraft.resources.ResourceKey<?> key) {
					biomes.putIfAbsent(key.identifier().getPath().toUpperCase(Locale.ROOT), biomes.size());
				}
			}
		} catch (ReflectiveOperationException | LinkageError e) {
			// offline tools without the game on the class path: no biome constants
		}
		biomes.forEach((name, id) -> env.put("BIOME_" + name, String.valueOf(id)));
		BIOME_IDS = Collections.unmodifiableMap(biomes);
		env.put("PPT_NONE", "0");
		env.put("PPT_RAIN", "1");
		env.put("PPT_SNOW", "2");
		ENVIRONMENT = Collections.unmodifiableMap(env);
	}

	/**
	 * One option: {@code values} empty for toggles; {@code toggle} options use "true"/"false" as value;
	 * {@code constant} marks {@code const int shadowMapResolution = 2048; // [..]} style options (no define).
	 */
	public record Option(String name, String defaultValue, List<String> values, boolean toggle, boolean constant, String file) {
	}

	static final Pattern VALUE_OPTION = Pattern.compile("^\\s*#define\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+(\\S+)\\s*//.*?\\[(.*?)\\].*$");
	static final Pattern CONST_OPTION = Pattern.compile("^\\s*const\\s+(?:int|float|bool)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*([^;\\s]+)\\s*;\\s*//.*?\\[(.*?)\\].*$");
	static final Pattern TOGGLE = Pattern.compile("^\\s*(//)?\\s*#define\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*(//.*)?$");
	private static final Pattern TESTED = Pattern.compile("#\\s*(?:ifdef|ifndef)\\s+([A-Za-z_][A-Za-z0-9_]*)|defined\\s*\\(?\\s*([A-Za-z_][A-Za-z0-9_]*)");

	private final Map<String, Option> options = new LinkedHashMap<>();
	private final Map<String, String> overrides = new LinkedHashMap<>();

	/** Collects the options of every shader source of the pack (by extension, plus any other file an #include names). */
	public static PackOptions collect(PackSource src) {
		PackOptions o = new PackOptions();
		Map<String, String> texts = new LinkedHashMap<>();
		for (String path : src.allFiles()) {
			String lower = path.toLowerCase(Locale.ROOT);
			if (!(lower.endsWith(".glsl") || lower.endsWith(".vsh") || lower.endsWith(".fsh") || lower.endsWith(".gsh")
					|| lower.endsWith(".csh") || lower.endsWith(".inc"))) {
				continue;
			}
			String text = src.read(path);
			if (text != null) texts.put(path, text.replace("\r\n", "\n").replace('\r', '\n'));
		}
		// included files with other names ("shaders.settings")
		Pattern include = Pattern.compile("(?m)^\\s*#\\s*include\\s+[\"<]([^\">]+)[\">]");
		for (Map.Entry<String, String> e : new ArrayList<>(texts.entrySet())) {
			Matcher m = include.matcher(e.getValue());
			while (m.find()) {
				String target = m.group(1).trim();
				String dir = e.getKey().substring(0, e.getKey().lastIndexOf('/') + 1);
				String abs = Preprocessor.normalize(target.startsWith("/") ? target : dir + target);
				if (!texts.containsKey(abs)) {
					String text = src.read(abs);
					if (text != null) texts.put(abs, text.replace("\r\n", "\n").replace('\r', '\n'));
				}
			}
		}
		// a toggle is an option when some file of the pack tests it (settings files define, program files test)
		java.util.Set<String> tested = new java.util.HashSet<>();
		for (String text : texts.values()) {
			Matcher t = TESTED.matcher(text);
			while (t.find()) tested.add(t.group(1) != null ? t.group(1) : t.group(2));
		}
		// stage and world markers: "#define FSH" in program entry files (and files in world folders) are never options,
		// even when a library file defines the same name
		for (Map.Entry<String, String> e : texts.entrySet()) {
			if (!isEntry(e.getKey())) continue;
			for (String line : e.getValue().split("\n")) {
				Matcher g = TOGGLE.matcher(line);
				if (g.matches() && g.group(1) == null && g.group(3) == null) tested.remove(g.group(2));
			}
		}
		texts.forEach((path, text) -> o.scan(text, path, tested));
		return o;
	}

	/** Empty option set (environment defines only). */
	public PackOptions() {
	}

	void scan(String text, String file, java.util.Set<String> tested) {
		// program entry files carry stage/world markers ("#define FSH", "#define OVERWORLD"); there a toggle needs a comment
		boolean entry = isEntry(file);
		String previous = "";
		for (String line : text.split("\n")) {
			// "#ifndef X" + "#define X" is an include guard, not a toggle
			String prev = previous;
			if (!line.isBlank()) previous = line.strip();
			Matcher v = VALUE_OPTION.matcher(line);
			if (v.matches() && !line.stripLeading().startsWith("//")) {
				String name = v.group(1);
				List<String> values = new ArrayList<>();
				for (String s : v.group(3).trim().split("\\s+")) {
					if (!s.isEmpty()) values.add(s);
				}
				options.putIfAbsent(name, new Option(name, v.group(2), values, false, false, file));
				continue;
			}
			Matcher c = CONST_OPTION.matcher(line);
			if (c.matches()) {
				List<String> values = new ArrayList<>();
				for (String s : c.group(3).trim().split("\\s+")) {
					if (!s.isEmpty()) values.add(s);
				}
				options.putIfAbsent(c.group(1), new Option(c.group(1), c.group(2), values, false, true, file));
				continue;
			}
			Matcher g = TOGGLE.matcher(line);
			boolean guard = prev.matches("#\\s*ifndef\\s+" + Pattern.quote(g.matches() ? g.group(2) : "") + "\\b.*");
			if (g.matches() && !guard && tested.contains(g.group(2)) && (!entry || g.group(3) != null)) {
				String name = g.group(2);
				options.putIfAbsent(name, new Option(name, g.group(1) == null ? "true" : "false", List.of(), true, false, file));
			}
		}
	}

	/** Program entry files and anything inside a world folder ("/world0/x.glsl"). */
	private static boolean isEntry(String path) {
		String lower = path.toLowerCase(Locale.ROOT);
		return lower.endsWith(".vsh") || lower.endsWith(".fsh") || lower.endsWith(".gsh") || lower.endsWith(".csh")
				|| lower.matches("/world-?\\d+/.*");
	}

	/** Every option found, in discovery order. */
	public Map<String, Option> options() {
		return Collections.unmodifiableMap(options);
	}

	/** Sets an option ("true"/"false" for toggles); null resets it to the pack default. */
	public void set(String name, String value) {
		if (value == null) overrides.remove(name);
		else overrides.put(name, value);
	}

	/** Current value of an option (override or default), null when unknown. */
	public String value(String name) {
		String v = overrides.get(name);
		if (v != null) return v;
		Option o = options.get(name);
		return o == null ? null : o.defaultValue();
	}

	/** User overrides only (what {@link Preprocessor} rewrites in the sources). */
	public Map<String, String> overrides() {
		return Collections.unmodifiableMap(overrides);
	}

	/**
	 * The full define set a program sees for its options: {@link #ENVIRONMENT} plus every value option and every enabled
	 * toggle (with an empty body). Used to evaluate shaders.properties and by the translator's conditional pass.
	 */
	public Map<String, String> defines() {
		Map<String, String> d = new LinkedHashMap<>(ENVIRONMENT);
		for (Option o : options.values()) {
			String v = value(o.name());
			if (o.constant()) continue;
			if (o.toggle()) {
				if ("true".equals(v)) d.put(o.name(), "");
			} else {
				d.put(o.name(), v);
			}
		}
		return d;
	}

	/** The environment defines as GLSL lines (what {@link Preprocessor} injects after {@code #version}). */
	public static String environmentLines() {
		StringBuilder b = new StringBuilder();
		ENVIRONMENT.forEach((k, v) -> b.append("#define ").append(k).append(v.isEmpty() ? "" : " " + v).append('\n'));
		return b.toString();
	}

	/** Rewrites option lines in one file according to the overrides; returns the text unchanged when none apply. */
	String applyOverrides(String text) {
		if (overrides.isEmpty()) return text;
		String[] lines = text.split("\n", -1);
		boolean changed = false;
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			Matcher v = VALUE_OPTION.matcher(line);
			if (v.matches() && !line.stripLeading().startsWith("//")) {
				String ov = overrides.get(v.group(1));
				if (ov != null && !ov.equals(v.group(2))) {
					lines[i] = line.substring(0, v.start(2)) + ov + line.substring(v.end(2));
					changed = true;
				}
				continue;
			}
			Matcher c = CONST_OPTION.matcher(line);
			if (c.matches()) {
				String ov = overrides.get(c.group(1));
				if (ov != null && !ov.equals(c.group(2))) {
					lines[i] = line.substring(0, c.start(2)) + ov + line.substring(c.end(2));
					changed = true;
				}
				continue;
			}
			Matcher g = TOGGLE.matcher(line);
			if (g.matches()) {
				Option o = options.get(g.group(2));
				String ov = overrides.get(g.group(2));
				if (o == null || !o.toggle() || ov == null) continue;
				boolean on = g.group(1) == null;
				boolean want = "true".equals(ov);
				if (on != want) {
					String body = line.substring(line.indexOf('#'));
					lines[i] = want ? body : "//" + body;
					changed = true;
				}
			}
		}
		return changed ? String.join("\n", lines) : text;
	}
}

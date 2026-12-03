package net.veloclient.velo.shaderpack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

	/** One screen pass in frame order. */
	public record Pass(String name, TranslatedProgram program) {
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
	/** Geometry programs present in the pack (they don't run yet) - for the status line. */
	public final List<String> geometryPrograms;

	private LoadedPack(String name, List<Pass> passes, Map<String, String> formats, Map<String, String> constants, List<Custom> custom,
			Map<String, String> properties, Status status, String reason, List<String> notes, List<String> geometryPrograms) {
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
	}

	private static final Pattern NUMBERED = Pattern.compile("(prepare|deferred|composite|begin)(\\d*)");

	/** Frame order: begin, prepare, deferred, composite (each by number), then final. */
	private static int order(String name) {
		if (name.equals("final")) {
			return 4_000;
		}
		Matcher m = NUMBERED.matcher(name);
		if (!m.matches()) {
			return -1;
		}
		int n = m.group(2).isEmpty() ? 0 : Integer.parseInt(m.group(2));
		int stage = switch (m.group(1)) {
			case "begin" -> 0;
			case "prepare" -> 1;
			case "deferred" -> 2;
			default -> 3;
		};
		return stage * 1000 + n;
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
			Translator translator = new Translator(props.customUniforms().keySet());
			Preprocessor pre = new Preprocessor(options);
			String world = src.hasFolder("world0") ? "world0" : "";
			List<String> names = new ArrayList<>(src.programNames(world));
			names.removeIf(n -> order(n) < 0 && !n.startsWith("gbuffers_") && !n.startsWith("shadow"));
			List<Pass> passes = new ArrayList<>();
			Map<String, String> formats = new LinkedHashMap<>();
			Map<String, String> constants = new LinkedHashMap<>();
			TreeSet<Integer> geometryWrites = new TreeSet<>();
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
				boolean screen = order(name) >= 0;
				if (vsh == null || fsh == null) {
					if (src.programPath(name, "csh", world) != null && screen) {
						notes.add(name + ": compute program - not supported, skipped");
					}
					continue;
				}
				TranslatedProgram tp;
				try {
					tp = translator.translate(name, pre.expand(src, vsh), pre.expand(src, fsh), Translator.kindOf(name), PackOptions.ENVIRONMENT);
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
					if (src.programPath(name, "gsh", world) != null && unsupported == null) {
						unsupported = name + ": geometry stage";
					}
					passes.add(new Pass(name, tp));
				} else {
					geometry.add(name);
					if (name.startsWith("gbuffers_")) {
						for (int b : tp.drawBuffers()) {
							geometryWrites.add(b);
						}
					}
				}
			}
			passes.sort((a, b) -> Integer.compare(order(a.name()), order(b.name())));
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
			TreeSet<Integer> written = new TreeSet<>();
			TreeSet<Integer> needsGeometry = new TreeSet<>();
			for (Pass p : passes) {
				for (SamplerDecl s : p.program().samplers()) {
					String c = s.canonicalName();
					if (c.startsWith("colortex")) {
						int index = Integer.parseInt(c.substring(8));
						if (index != 0 && !written.contains(index) && geometryWrites.contains(index)) {
							needsGeometry.add(index);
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
				reason = "its screen passes read colortex" + needsGeometry + ", which only the pack's geometry programs ("
						+ geometry.size() + " gbuffers/shadow programs) fill - those don't run on Vulkan yet";
			}
			return new LoadedPack(packName, List.copyOf(passes), formats, constants, custom, props.raw(), status, reason, notes, geometry);
		} catch (RuntimeException e) {
			return new LoadedPack(packName, List.of(), Map.of(), Map.of(), List.of(), Map.of(), Status.UNSUPPORTED,
					"can't read the pack: " + e, notes, List.of());
		}
	}

	/** One line for the menu / log. */
	public String summary() {
		return name + ": " + status + " (" + passes.size() + " screen passes" + (geometryPrograms.isEmpty() ? "" : ", "
				+ geometryPrograms.size() + " geometry programs not run") + ")" + (reason == null ? "" : " - " + reason);
	}
}

package net.veloclient.velo.shaderpack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The subset of {@code shaders.properties} the runtime needs. Preprocessor lines ({@code #if/#ifdef/#elif/#else/#endif},
 * {@code #define}) are evaluated against {@link PackOptions#defines()} first; any other {@code #} line is a comment.
 */
public final class PackProperties {
	/** A {@code uniform.<type>.<name> = <expr>} (isVariable false) or {@code variable.<type>.<name> = <expr>} entry. */
	public record CustomUniform(String name, String type, String expr, boolean isVariable) {
	}

	private final Map<String, String> raw = new LinkedHashMap<>();
	private final Map<String, String> programEnabled = new LinkedHashMap<>();
	private final List<CustomUniform> custom = new ArrayList<>();
	private final Map<String, Conditionals.Macro> macros;

	private PackProperties(Map<String, Conditionals.Macro> macros) {
		this.macros = macros;
	}

	/** Loads {@code /shaders.properties} of the pack (empty properties when the file is missing). */
	public static PackProperties load(PackSource src, PackOptions options) {
		return parse(src.read("/shaders.properties"), options == null ? PackOptions.ENVIRONMENT : options.defines());
	}

	/** Parses properties text with the given defines. */
	public static PackProperties parse(String text, Map<String, String> defines) {
		Map<String, Conditionals.Macro> macros = Conditionals.table(defines);
		PackProperties p = new PackProperties(macros);
		if (text == null) return p;
		text = text.replace("\r\n", "\n").replace('\r', '\n');
		Conditionals.Result r = Conditionals.process(text, macros, false);
		for (String line : r.text().split("\n")) {
			String l = line.strip();
			if (l.isEmpty() || l.startsWith("#") || l.startsWith("!")) continue;
			int eq = l.indexOf('=');
			if (eq < 0) continue;
			String key = l.substring(0, eq).strip();
			String value = l.substring(eq + 1).strip();
			p.put(key, value);
		}
		return p;
	}

	private void put(String key, String value) {
		if (key.startsWith("uniform.") || key.startsWith("variable.")) {
			String[] parts = key.split("\\.", 3);
			if (parts.length == 3) {
				boolean variable = parts[0].equals("variable");
				custom.removeIf(c -> c.name().equals(parts[2]));
				custom.add(new CustomUniform(parts[2], parts[1], value, variable));
				return;
			}
		}
		if (key.startsWith("program.") && key.endsWith(".enabled")) {
			programEnabled.put(key.substring("program.".length(), key.length() - ".enabled".length()), value);
			return;
		}
		raw.put(key, value);
	}

	/**
	 * Whether a program runs. {@code name} is "composite3" or "world0/composite3"; the world-specific key wins over the
	 * plain one. The value is a boolean expression over option names ({@code BLOOM}, {@code !DOF && TAA}, {@code true}).
	 */
	public boolean programEnabled(String name) {
		String expr = programEnabled.get(name);
		if (expr == null) {
			int slash = name.indexOf('/');
			if (slash >= 0) expr = programEnabled.get(name.substring(slash + 1));
		}
		if (expr == null) return true;
		try {
			return evalBoolean(expr) != 0;
		} catch (RuntimeException e) {
			return true;
		}
	}

	/** Option names count as true when defined (toggles); anything else follows the preprocessor rules. */
	private double evalBoolean(String expr) {
		StringBuilder b = new StringBuilder();
		for (String t : Conditionals.tokenize(expr)) {
			char c = t.charAt(0);
			if ((Character.isLetter(c) || c == '_') && !t.equals("true") && !t.equals("false") && !t.equals("defined")) {
				Conditionals.Macro m = macros.get(t);
				b.append(m == null ? "0" : (m.body().isEmpty() || m.body().equals("true")) ? "1"
						: m.body().equals("false") ? "0" : "(" + m.body() + ")");
			} else {
				b.append(t);
			}
			b.append(' ');
		}
		return Conditionals.eval(b.toString(), Map.of());
	}

	/** Custom uniforms by name, value {@code "type|expr"} (uniforms only, not variables), in declaration order. */
	public Map<String, String> customUniforms() {
		Map<String, String> m = new LinkedHashMap<>();
		for (CustomUniform c : custom) {
			if (!c.isVariable()) m.put(c.name(), c.type() + "|" + c.expr());
		}
		return m;
	}

	/** Every {@code uniform.*} and {@code variable.*} entry in declaration order. */
	public List<CustomUniform> custom() {
		return Collections.unmodifiableList(custom);
	}

	/** Every other key (blend.*, scale.*, size.buffer.*, texture.*, alphaTest.*, screen..., ...), last value wins. */
	public Map<String, String> raw() {
		return Collections.unmodifiableMap(raw);
	}

	/** The raw {@code program.X.enabled} expressions. */
	public Map<String, String> programConditions() {
		return Collections.unmodifiableMap(programEnabled);
	}
}

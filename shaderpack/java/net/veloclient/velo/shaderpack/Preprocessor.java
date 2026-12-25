package net.veloclient.velo.shaderpack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inlines {@code #include} recursively and prepares a program source for the {@link Translator}:
 * <ul>
 * <li>{@code #include "/abs/path"} resolves from the {@code shaders/} root, {@code #include "rel"} from the including
 * file's folder. The cycle guard is the current include stack (packs include the same library from several places
 * and rely on their own include guards);</li>
 * <li>user option values are written into the option lines themselves (see {@link PackOptions});</li>
 * <li>the environment defines ({@link PackOptions#ENVIRONMENT}) are injected right after the {@code #version} line.</li>
 * </ul>
 * Conditionals are left in the text; the translator evaluates them with the full macro state.
 * A missing include becomes an {@code #error} line, so it only fails the program when it sits in active code.
 */
public final class Preprocessor {
	private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s+[\"<]([^\">]+)[\">].*$");
	private static final Pattern VERSION = Pattern.compile("^\\s*#\\s*version\\b.*$");

	private final PackOptions options;

	/** @param options option values to apply; null = pack defaults only */
	public Preprocessor(PackOptions options) {
		this.options = options;
	}

	/** Expands the program file at {@code path}; null when the file does not exist. */
	public String expand(PackSource src, String path) {
		String top = src.read(path);
		if (top == null) return null;
		StringBuilder out = new StringBuilder(top.length() * 4);
		Deque<String> stack = new ArrayDeque<>();
		stack.push(normalize(path));
		inline(src, top, path, out, stack);
		return injectEnvironment(out.toString());
	}

	private void inline(PackSource src, String text, String path, StringBuilder out, Deque<String> stack) {
		// normalize first: the option patterns are anchored at the line end and CRLF files would never match
		text = text.replace("\r\n", "\n").replace('\r', '\n');
		if (options != null) text = options.applyOverrides(text);
		String dir = path.substring(0, path.lastIndexOf('/') + 1);
		boolean inComment = false;
		for (String line : text.split("\n", -1)) {
			Matcher m = inComment ? null : INCLUDE.matcher(line);
			if (m != null && m.matches()) {
				String target = m.group(1).trim();
				String abs = normalize(target.startsWith("/") ? target : dir + target);
				if (stack.contains(abs)) {
					out.append("// include cycle skipped: ").append(abs).append('\n');
				} else {
					String inc = src.read(abs);
					if (inc == null) {
						out.append("#error Missing include ").append(abs).append('\n');
					} else {
						stack.push(abs);
						inline(src, inc, abs, out, stack);
						stack.pop();
					}
				}
				continue;
			}
			inComment = Conditionals.commentStateAfter(line, inComment);
			out.append(line).append('\n');
		}
	}

	/** Resolves "." and ".." segments of an absolute pack path. */
	static String normalize(String p) {
		Deque<String> parts = new ArrayDeque<>();
		for (String s : p.replace('\\', '/').split("/")) {
			if (s.isEmpty() || s.equals(".")) continue;
			if (s.equals("..")) {
				if (!parts.isEmpty()) parts.removeLast();
			} else {
				parts.addLast(s);
			}
		}
		return "/" + String.join("/", parts);
	}

	private static String injectEnvironment(String text) {
		String env = PackOptions.environmentLines();
		String[] lines = text.split("\n", -1);
		boolean inComment = false;
		StringBuilder b = new StringBuilder(text.length() + env.length());
		boolean done = false;
		for (int i = 0; i < lines.length; i++) {
			b.append(lines[i]);
			if (i < lines.length - 1) b.append('\n');
			if (!done && !inComment && VERSION.matcher(lines[i]).matches()) {
				if (i == lines.length - 1) b.append('\n');
				b.append(env);
				done = true;
			}
			inComment = Conditionals.commentStateAfter(lines[i], inComment);
		}
		return done ? b.toString() : env + b;
	}
}

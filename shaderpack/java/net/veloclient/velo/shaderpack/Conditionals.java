package net.veloclient.velo.shaderpack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Small C-style preprocessor core shared by {@link Translator} (GLSL) and {@link PackProperties} (shaders.properties):
 * evaluates {@code #if/#ifdef/#ifndef/#elif/#else/#endif} with {@code #define/#undef} tracking and blanks inactive lines.
 * The translator needs the active text itself (not shaderc's later pass) because DRAWBUFFERS comments, sampler and
 * uniform declarations inside switched-off branches must not count.
 */
final class Conditionals {
	/** One macro; {@code params == null} for object-like macros. */
	record Macro(List<String> params, String body) {
	}

	/** Result of {@link #process}: the active text (same line count) and the macro table after the last line. */
	record Result(String text, Map<String, Macro> macros, List<String> errors) {
	}

	private Conditionals() {
	}

	/** Seeds a macro table from simple name -> value defines (value "" = defined without body). */
	static Map<String, Macro> table(Map<String, String> defines) {
		Map<String, Macro> m = new LinkedHashMap<>();
		if (defines != null) defines.forEach((k, v) -> m.put(k, new Macro(null, v == null ? "" : v)));
		return m;
	}

	/**
	 * Evaluates the conditionals of {@code text}. Inactive lines and conditional directives become empty lines;
	 * {@code #define/#undef} lines stay (the GLSL compiler still has to expand them). {@code glsl} enables block comment
	 * tracking; with {@code glsl == false} (properties) unknown {@code #} lines are comments and are blanked too.
	 */
	static Result process(String text, Map<String, Macro> macros, boolean glsl) {
		String[] lines = text.split("\n", -1);
		StringBuilder out = new StringBuilder(text.length());
		List<String> errors = new ArrayList<>();
		// frame: [parentActive, branchActive, anyTaken]
		Deque<boolean[]> stack = new ArrayDeque<>();
		boolean inComment = false;
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			int extra = 0;
			// join backslash continuations (directives and macro bodies); keep the line count with blank lines
			while (line.endsWith("\\") && i + 1 + extra < lines.length) {
				extra++;
				line = line.substring(0, line.length() - 1) + " " + lines[i + extra];
			}
			boolean active = stack.isEmpty() || (stack.peek()[0] && stack.peek()[1]);
			String trimmed = line.stripLeading();
			String emitted;
			if (!inComment && trimmed.startsWith("#")) {
				String code = glsl ? stripComments(trimmed) : trimmed;
				if (glsl && opensComment(trimmed)) inComment = true;
				String d = code.substring(1).strip();
				String kw = word(d);
				String rest = d.substring(kw.length()).strip();
				emitted = "";
				switch (kw) {
					case "if", "ifdef", "ifndef" -> {
						boolean cond = false;
						if (active) {
							if (kw.equals("if")) cond = evalSafe(rest, macros, errors) != 0;
							else cond = macros.containsKey(word(rest)) == kw.equals("ifdef");
						}
						stack.push(new boolean[] { active, cond, cond });
					}
					case "elif" -> {
						boolean[] f = stack.peek();
						if (f == null) {
							errors.add("#elif without #if");
						} else if (f[2] || !f[0]) {
							f[1] = false;
						} else {
							f[1] = evalSafe(rest, macros, errors) != 0;
							f[2] = f[1];
						}
					}
					case "else" -> {
						boolean[] f = stack.peek();
						if (f == null) {
							errors.add("#else without #if");
						} else {
							f[1] = !f[2];
							f[2] = true;
						}
					}
					case "endif" -> {
						if (stack.isEmpty()) errors.add("#endif without #if");
						else stack.pop();
					}
					case "define" -> {
						if (active) {
							define(rest, macros);
							emitted = line;
						}
					}
					case "undef" -> {
						if (active) {
							macros.remove(word(rest));
							emitted = line;
						}
					}
					case "error" -> {
						if (active) errors.add("#error " + rest);
					}
					default -> {
						// #version, #extension, #pragma, #line: the translator decides; properties: a comment
						if (active && glsl) emitted = line;
					}
				}
			} else {
				emitted = active ? line : "";
				if (glsl) inComment = commentStateAfter(line, inComment);
			}
			out.append(emitted);
			for (int k = 0; k < extra; k++) out.append('\n');
			if (i + extra < lines.length - 1) out.append('\n');
			i += extra;
		}
		if (!stack.isEmpty()) errors.add("missing #endif");
		return new Result(out.toString(), macros, errors);
	}

	private static long evalSafe(String expr, Map<String, Macro> macros, List<String> errors) {
		try {
			return eval(expr, macros) != 0 ? 1 : 0;
		} catch (RuntimeException e) {
			errors.add("cannot evaluate #if " + expr + ": " + e.getMessage());
			return 0;
		}
	}

	/** Parses the text after {@code #define} into the table. */
	static void define(String rest, Map<String, Macro> macros) {
		String name = word(rest);
		if (name.isEmpty()) return;
		String after = rest.substring(name.length());
		if (after.startsWith("(")) {
			int close = after.indexOf(')');
			if (close < 0) return;
			List<String> params = new ArrayList<>();
			for (String p : after.substring(1, close).split(",")) {
				if (!p.isBlank()) params.add(p.strip());
			}
			macros.put(name, new Macro(params, after.substring(close + 1).strip()));
		} else {
			macros.put(name, new Macro(null, after.strip()));
		}
	}

	static String word(String s) {
		int i = 0;
		while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
		return s.substring(0, i);
	}

	/** Removes // and complete or trailing block comments from a single (directive) line. */
	static String stripComments(String s) {
		StringBuilder b = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') break;
			if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
				int end = s.indexOf("*/", i + 2);
				if (end < 0) break;
				b.append(' ');
				i = end + 1;
				continue;
			}
			b.append(c);
		}
		return b.toString();
	}

	private static boolean opensComment(String s) {
		return commentStateAfter(s, false);
	}

	/** Tracks whether a block comment is still open at the end of {@code line}. */
	static boolean commentStateAfter(String line, boolean inComment) {
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (inComment) {
				if (c == '*' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
					inComment = false;
					i++;
				}
			} else if (c == '/' && i + 1 < line.length()) {
				char n = line.charAt(i + 1);
				if (n == '/') return false;
				if (n == '*') {
					inComment = true;
					i++;
				}
			}
		}
		return inComment;
	}

	// ---- expression evaluation ---------------------------------------------------------------------------------

	/** Evaluates a preprocessor expression; unknown identifiers are 0, {@code true/false} are 1/0. */
	static double eval(String expr, Map<String, Macro> macros) {
		List<String> toks = tokenize(expr);
		toks = resolveDefined(toks, macros);
		toks = expand(toks, macros, new HashSet<>(), 0);
		Parser p = new Parser(toks);
		double v = p.ternary();
		if (p.pos < toks.size()) throw new IllegalArgumentException("unexpected '" + toks.get(p.pos) + "'");
		return v;
	}

	/** The tokens a text expands to with these macros (directive-free text). */
	static List<String> expandTokens(String text, Map<String, Macro> macros) {
		return expand(resolveDefined(tokenize(text), macros), macros, new HashSet<>(), 0);
	}

	static List<String> tokenize(String s) {
		List<String> out = new ArrayList<>();
		int i = 0;
		while (i < s.length()) {
			char c = s.charAt(i);
			if (Character.isWhitespace(c)) {
				i++;
			} else if (Character.isLetter(c) || c == '_') {
				int j = i;
				while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
				out.add(s.substring(i, j));
				i = j;
			} else if (Character.isDigit(c) || (c == '.' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1)))) {
				int j = i;
				while (j < s.length()) {
					char d = s.charAt(j);
					boolean exp = (d == '+' || d == '-') && j > i && (s.charAt(j - 1) == 'e' || s.charAt(j - 1) == 'E')
							&& !s.substring(i, j).startsWith("0x");
					if (Character.isLetterOrDigit(d) || d == '.' || exp) j++;
					else break;
				}
				out.add(s.substring(i, j));
				i = j;
			} else {
				String two = i + 1 < s.length() ? s.substring(i, i + 2) : "";
				if (List.of("||", "&&", "==", "!=", "<=", ">=", "<<", ">>", "##").contains(two)) {
					out.add(two);
					i += 2;
				} else {
					out.add(String.valueOf(c));
					i++;
				}
			}
		}
		return out;
	}

	private static List<String> resolveDefined(List<String> toks, Map<String, Macro> macros) {
		List<String> out = new ArrayList<>();
		for (int i = 0; i < toks.size(); i++) {
			if (toks.get(i).equals("defined")) {
				String name;
				if (i + 1 < toks.size() && toks.get(i + 1).equals("(")) {
					name = i + 2 < toks.size() ? toks.get(i + 2) : "";
					i += 3; // skip "( NAME )"
				} else {
					name = i + 1 < toks.size() ? toks.get(i + 1) : "";
					i += 1;
				}
				out.add(macros.containsKey(name) ? "1" : "0");
			} else {
				out.add(toks.get(i));
			}
		}
		return out;
	}

	private static List<String> expand(List<String> toks, Map<String, Macro> macros, Set<String> hide, int depth) {
		if (depth > 64) throw new IllegalArgumentException("macro recursion");
		List<String> out = new ArrayList<>();
		for (int i = 0; i < toks.size(); i++) {
			String t = toks.get(i);
			Macro m = macros.get(t);
			if (m == null || hide.contains(t)) {
				out.add(t);
				continue;
			}
			Set<String> h = new HashSet<>(hide);
			h.add(t);
			if (m.params() == null) {
				out.addAll(expand(resolveDefined(tokenize(m.body()), macros), macros, h, depth + 1));
				continue;
			}
			if (i + 1 >= toks.size() || !toks.get(i + 1).equals("(")) {
				out.add(t);
				continue;
			}
			// collect arguments
			List<List<String>> args = new ArrayList<>();
			List<String> cur = new ArrayList<>();
			int level = 0;
			int j = i + 2;
			for (; j < toks.size(); j++) {
				String a = toks.get(j);
				if (a.equals("(")) level++;
				if (a.equals(")")) {
					if (level == 0) break;
					level--;
				}
				if (a.equals(",") && level == 0) {
					args.add(cur);
					cur = new ArrayList<>();
				} else {
					cur.add(a);
				}
			}
			if (!cur.isEmpty() || !args.isEmpty()) args.add(cur);
			List<String> body = new ArrayList<>();
			List<String> bodyToks = tokenize(m.body());
			for (int k = 0; k < bodyToks.size(); k++) {
				String b = bodyToks.get(k);
				int idx = m.params().indexOf(b);
				if (idx >= 0 && idx < args.size()) {
					boolean pasted = (k > 0 && bodyToks.get(k - 1).equals("##")) || (k + 1 < bodyToks.size() && bodyToks.get(k + 1).equals("##"));
					// arguments are macro-expanded first, except the operands of ## (C preprocessor rules)
					body.addAll(pasted ? args.get(idx) : expand(resolveDefined(args.get(idx), macros), macros, hide, depth + 1));
				} else {
					body.add(b);
				}
			}
			for (int k = body.indexOf("##"); k >= 0; k = body.indexOf("##")) {
				String left = k > 0 ? body.get(k - 1) : "";
				String right = k + 1 < body.size() ? body.get(k + 1) : "";
				int from = Math.max(0, k - 1);
				int to = Math.min(body.size(), k + 2);
				body.subList(from, to).clear();
				body.add(from, left + right);
			}
			out.addAll(expand(resolveDefined(body, macros), macros, h, depth + 1));
			i = j;
		}
		return out;
	}

	private static final class Parser {
		final List<String> t;
		int pos;

		Parser(List<String> t) {
			this.t = t;
		}

		String peek() {
			return pos < t.size() ? t.get(pos) : "";
		}

		boolean eat(String s) {
			if (peek().equals(s)) {
				pos++;
				return true;
			}
			return false;
		}

		double ternary() {
			double c = or();
			if (eat("?")) {
				double a = ternary();
				if (!eat(":")) throw new IllegalArgumentException("missing ':'");
				double b = ternary();
				return c != 0 ? a : b;
			}
			return c;
		}

		double or() {
			double v = and();
			while (eat("||")) {
				double r = and();
				v = (v != 0 || r != 0) ? 1 : 0;
			}
			return v;
		}

		double and() {
			double v = bitOr();
			while (eat("&&")) {
				double r = bitOr();
				v = (v != 0 && r != 0) ? 1 : 0;
			}
			return v;
		}

		double bitOr() {
			double v = bitXor();
			while (peek().equals("|")) {
				pos++;
				v = (long) v | (long) bitXor();
			}
			return v;
		}

		double bitXor() {
			double v = bitAnd();
			while (eat("^")) v = (long) v ^ (long) bitAnd();
			return v;
		}

		double bitAnd() {
			double v = equality();
			while (peek().equals("&")) {
				pos++;
				v = (long) v & (long) equality();
			}
			return v;
		}

		double equality() {
			double v = relational();
			while (true) {
				if (eat("==")) v = v == relational() ? 1 : 0;
				else if (eat("!=")) v = v != relational() ? 1 : 0;
				else return v;
			}
		}

		double relational() {
			double v = shift();
			while (true) {
				if (eat("<=")) v = v <= shift() ? 1 : 0;
				else if (eat(">=")) v = v >= shift() ? 1 : 0;
				else if (eat("<")) v = v < shift() ? 1 : 0;
				else if (eat(">")) v = v > shift() ? 1 : 0;
				else return v;
			}
		}

		double shift() {
			double v = additive();
			while (true) {
				if (eat("<<")) v = (long) v << (long) additive();
				else if (eat(">>")) v = (long) v >> (long) additive();
				else return v;
			}
		}

		double additive() {
			double v = mult();
			while (true) {
				if (eat("+")) v += mult();
				else if (eat("-")) v -= mult();
				else return v;
			}
		}

		double mult() {
			double v = unary();
			while (true) {
				if (eat("*")) {
					v *= unary();
				} else if (eat("/")) {
					double r = unary();
					if (r == 0) throw new IllegalArgumentException("division by zero");
					boolean ints = v == Math.rint(v) && r == Math.rint(r);
					v = ints ? (double) ((long) v / (long) r) : v / r;
				} else if (eat("%")) {
					double r = unary();
					if (r == 0) throw new IllegalArgumentException("division by zero");
					v = (long) v % (long) r;
				} else {
					return v;
				}
			}
		}

		double unary() {
			if (eat("!")) return unary() == 0 ? 1 : 0;
			if (eat("-")) return -unary();
			if (eat("+")) return unary();
			if (eat("~")) return ~(long) unary();
			return primary();
		}

		double primary() {
			String s = peek();
			if (s.isEmpty()) throw new IllegalArgumentException("unexpected end");
			pos++;
			if (s.equals("(")) {
				double v = ternary();
				if (!eat(")")) throw new IllegalArgumentException("missing ')'");
				return v;
			}
			if (s.equals("true")) return 1;
			if (s.equals("false")) return 0;
			char c = s.charAt(0);
			if (Character.isDigit(c) || c == '.') return number(s);
			if (Character.isLetter(c) || c == '_') return 0; // undefined identifier
			throw new IllegalArgumentException("unexpected '" + s + "'");
		}

		static double number(String s) {
			String n = s.toLowerCase();
			if (n.startsWith("0x")) return Long.parseLong(n.substring(2).replaceAll("[ul]+$", ""), 16);
			n = n.replaceAll("(lf|[ulf])+$", "");
			if (n.isEmpty()) return 0;
			return Double.parseDouble(n);
		}
	}
}

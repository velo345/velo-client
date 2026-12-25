package net.veloclient.velo.shaderpack;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal GLSL lexer for source-to-source rewrites. Every character of the input ends up in exactly one token, so
 * joining the token texts gives the source back; rewrites change token texts in place. Tokens on preprocessor lines are
 * flagged ({@link Tok#dir}) so declaration parsing can skip them while renames still reach macro bodies.
 */
final class GlslTokens {
	static final int WS = 0, COMMENT = 1, IDENT = 2, NUM = 3, PUNCT = 4;

	static final class Tok {
		final int kind;
		String text;
		final boolean dir;
		final int line;

		Tok(int kind, String text, boolean dir, int line) {
			this.kind = kind;
			this.text = text;
			this.dir = dir;
			this.line = line;
		}

		boolean is(String s) {
			return text.equals(s);
		}

		boolean significant() {
			return kind != WS && kind != COMMENT;
		}

		@Override
		public String toString() {
			return text;
		}
	}

	private static final String[] OPS3 = { "<<=", ">>=" };
	private static final String[] OPS2 = { "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "==", "!=", "<=", ">=", "&&", "||",
			"^^", "<<", ">>", "##" };

	private GlslTokens() {
	}

	static List<Tok> lex(String s) {
		List<Tok> out = new ArrayList<>();
		int i = 0;
		int line = 1;
		boolean lineStart = true;
		boolean inDir = false;
		int n = s.length();
		while (i < n) {
			char c = s.charAt(i);
			if (c == '\n') {
				out.add(new Tok(WS, "\n", inDir, line));
				line++;
				inDir = false;
				lineStart = true;
				i++;
				continue;
			}
			if (c == '\\' && i + 1 < n && s.charAt(i + 1) == '\n') {
				out.add(new Tok(WS, "\\\n", inDir, line));
				line++;
				i += 2;
				continue;
			}
			if (Character.isWhitespace(c)) {
				int j = i;
				while (j < n && s.charAt(j) != '\n' && Character.isWhitespace(s.charAt(j))) j++;
				out.add(new Tok(WS, s.substring(i, j), inDir, line));
				i = j;
				continue;
			}
			if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
				int j = s.indexOf('\n', i);
				if (j < 0) j = n;
				out.add(new Tok(COMMENT, s.substring(i, j), inDir, line));
				i = j;
				continue;
			}
			if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
				int j = s.indexOf("*/", i + 2);
				j = j < 0 ? n : j + 2;
				String text = s.substring(i, j);
				out.add(new Tok(COMMENT, text, inDir, line));
				for (int k = 0; k < text.length(); k++) {
					if (text.charAt(k) == '\n') line++;
				}
				i = j;
				continue;
			}
			if (c == '#' && lineStart) {
				inDir = true;
			}
			lineStart = false;
			if (Character.isLetter(c) || c == '_') {
				int j = i;
				while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
				out.add(new Tok(IDENT, s.substring(i, j), inDir, line));
				i = j;
				continue;
			}
			if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
				int j = i;
				while (j < n) {
					char d = s.charAt(j);
					if (Character.isLetterOrDigit(d) || d == '.' || d == '_') {
						j++;
					} else if ((d == '+' || d == '-') && (s.charAt(j - 1) == 'e' || s.charAt(j - 1) == 'E')
							&& !(s.charAt(i) == '0' && j > i + 1 && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X'))) {
						j++;
					} else {
						break;
					}
				}
				out.add(new Tok(NUM, s.substring(i, j), inDir, line));
				i = j;
				continue;
			}
			String op = null;
			for (String o : OPS3) {
				if (s.startsWith(o, i)) op = o;
			}
			if (op == null) {
				for (String o : OPS2) {
					if (s.startsWith(o, i)) {
						op = o;
						break;
					}
				}
			}
			if (op == null) op = String.valueOf(c);
			out.add(new Tok(PUNCT, op, inDir, line));
			i += op.length();
		}
		return out;
	}

	static String join(List<Tok> toks) {
		StringBuilder b = new StringBuilder();
		for (Tok t : toks) b.append(t.text);
		return b.toString();
	}
}

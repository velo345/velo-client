package net.veloclient.velo.devbuild.rewind.studio;

import java.util.Locale;

/** The little formulas Blockbench allows in keyframes, as far as they only need the time. What isn't known is 0. */
public interface Molang {

	double at(double time);

	static Molang of(String s) {
		String text = s == null ? "" : s.trim();
		if (text.isEmpty()) {
			return t -> 0;
		}
		try {
			double v = Double.parseDouble(text);
			return t -> v;
		} catch (NumberFormatException e) {
			try {
				int cut = text.replaceAll(";\\s*$", "").lastIndexOf(';');
				Reader r = new Reader(text.substring(cut + 1).replace(";", "").replaceFirst("^\\s*return\\b", "").toLowerCase(Locale.ROOT));
				Molang m = r.choice();
				return t -> {
					double v = m.at(t);
					return Double.isFinite(v) ? v : 0;
				};
			} catch (RuntimeException x) {
				return t -> 0;
			}
		}
	}

	final class Reader {
		private final String s;
		private int i;
		private int deep;

		Reader(String s) {
			this.s = s;
		}

		private boolean take(String what) {
			while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
				i++;
			}
			if (s.startsWith(what, i)) {
				i += what.length();
				return true;
			}
			return false;
		}

		private Molang choice() {
			if (++deep > 60) {
				throw new IllegalArgumentException();
			}
			Molang a = compare();
			if (take("?")) {
				Molang b = choice();
				Molang c = take(":") ? choice() : t -> 0;
				deep--;
				return t -> a.at(t) != 0 ? b.at(t) : c.at(t);
			}
			deep--;
			return a;
		}

		private Molang compare() {
			Molang a = sum();
			for (String op : new String[] {"<=", ">=", "==", "!=", "<", ">", "&&", "||"}) {
				if (take(op)) {
					Molang b = compare();
					return t -> {
						double x = a.at(t);
						double y = b.at(t);
						return switch (op) {
							case "<=" -> x <= y;
							case ">=" -> x >= y;
							case "==" -> x == y;
							case "!=" -> x != y;
							case "<" -> x < y;
							case ">" -> x > y;
							case "&&" -> x != 0 && y != 0;
							default -> x != 0 || y != 0;
						} ? 1 : 0;
					};
				}
			}
			return a;
		}

		private Molang sum() {
			Molang a = product();
			while (true) {
				Molang l = a;
				if (take("+")) {
					Molang b = product();
					a = t -> l.at(t) + b.at(t);
				} else if (take("-")) {
					Molang b = product();
					a = t -> l.at(t) - b.at(t);
				} else {
					return a;
				}
			}
		}

		private Molang product() {
			Molang a = one();
			while (true) {
				Molang l = a;
				if (take("*")) {
					Molang b = one();
					a = t -> l.at(t) * b.at(t);
				} else if (take("/")) {
					Molang b = one();
					a = t -> b.at(t) == 0 ? 0 : l.at(t) / b.at(t);
				} else {
					return a;
				}
			}
		}

		private Molang one() {
			if (++deep > 60) {
				throw new IllegalArgumentException();
			}
			try {
				if (take("-")) {
					Molang a = one();
					return t -> -a.at(t);
				}
				if (take("+")) {
					return one();
				}
				if (take("!")) {
					Molang a = one();
					return t -> a.at(t) == 0 ? 1 : 0;
				}
				if (take("(")) {
					Molang a = choice();
					take(")");
					return a;
				}
				int from = i;
				while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '.' || s.charAt(i) == '_')) {
					i++;
				}
				String word = s.substring(from, i);
				if (word.isEmpty()) {
					throw new IllegalArgumentException();
				}
				if (Character.isDigit(word.charAt(0)) || word.charAt(0) == '.') {
					double v = Double.parseDouble(word.endsWith("f") ? word.substring(0, word.length() - 1) : word);
					return t -> v;
				}
				Molang[] in = new Molang[3];
				java.util.Arrays.fill(in, (Molang) t -> 0);
				if (take("(")) {
					for (int n = 0; !take(")") && i < s.length(); n++) {
						Molang a = choice();
						if (n < 3) {
							in[n] = a;
						}
						take(",");
					}
				}
				return call(word, in[0], in[1], in[2]);
			} finally {
				deep--;
			}
		}

		private static Molang call(String word, Molang a, Molang b, Molang c) {
			return switch (word) {
				case "query.anim_time", "q.anim_time", "query.life_time", "q.life_time", "time" -> t -> t;
				case "true", "query.is_on_ground", "q.is_on_ground" -> t -> 1;
				case "math.pi" -> t -> Math.PI;
				case "math.sin" -> t -> Math.sin(Math.toRadians(a.at(t)));
				case "math.cos" -> t -> Math.cos(Math.toRadians(a.at(t)));
				case "math.abs" -> t -> Math.abs(a.at(t));
				case "math.sqrt" -> t -> Math.sqrt(a.at(t));
				case "math.exp" -> t -> Math.exp(a.at(t));
				case "math.ln" -> t -> Math.log(a.at(t));
				case "math.floor" -> t -> Math.floor(a.at(t));
				case "math.ceil" -> t -> Math.ceil(a.at(t));
				case "math.round" -> t -> Math.round(a.at(t));
				case "math.trunc" -> t -> (long) a.at(t);
				case "math.asin" -> t -> Math.toDegrees(Math.asin(a.at(t)));
				case "math.acos" -> t -> Math.toDegrees(Math.acos(a.at(t)));
				case "math.atan" -> t -> Math.toDegrees(Math.atan(a.at(t)));
				case "math.atan2" -> t -> Math.toDegrees(Math.atan2(a.at(t), b.at(t)));
				case "math.mod" -> t -> a.at(t) % b.at(t);
				case "math.pow" -> t -> Math.pow(a.at(t), b.at(t));
				case "math.min" -> t -> Math.min(a.at(t), b.at(t));
				case "math.max" -> t -> Math.max(a.at(t), b.at(t));
				case "math.clamp" -> t -> Math.max(b.at(t), Math.min(c.at(t), a.at(t)));
				case "math.lerp" -> t -> a.at(t) + (b.at(t) - a.at(t)) * c.at(t);
				case "math.hermite_blend" -> t -> {
					double x = a.at(t);
					return 3 * x * x - 2 * x * x * x;
				};
				// (always the same one, so a film looks the same every time)
				case "math.random" -> t -> (a.at(t) + b.at(t)) / 2;
				default -> t -> 0;
			};
		}
	}
}

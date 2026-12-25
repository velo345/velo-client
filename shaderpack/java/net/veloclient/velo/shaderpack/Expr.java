package net.veloclient.velo.shaderpack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The expression language of a pack's custom uniforms ({@code uniform.float.x = clamp(rainStrength * 2.0, 0.0, 1.0)}):
 * numbers, names (built-in uniforms and earlier custom uniforms), {@code + - * / %}, comparisons, {@code && || !},
 * {@code ?:}, vector constructors and swizzles, and the usual function set ({@code if}, {@code smooth}, {@code clamp},
 * trigonometry, ...). Every value is a double vector (length 1 for scalars, booleans are 0/1).
 *
 * <p>Parsed once into a tree; {@link #eval} runs it with a name lookup. {@code smooth()} keeps per-call state (it eases
 * a value over time), so one {@code Expr} instance belongs to one custom uniform.
 */
public final class Expr {

	/** A node of the parsed expression. */
	private interface Node {
		double[] eval(Env env);
	}

	/** What an expression can read while it runs. */
	public interface Env {
		/** A uniform value by name, or null when unknown. */
		double[] lookup(String name);

		/** Seconds since the last frame (for {@code smooth}). */
		double frameTime();
	}

	private final Node root;
	private final String text;

	private Expr(Node root, String text) {
		this.root = root;
		this.text = text;
	}

	public static Expr parse(String text) {
		Parser p = new Parser(text);
		Node n = p.ternary();
		p.skip();
		if (p.pos < p.s.length()) {
			throw new IllegalArgumentException("unexpected '" + p.s.substring(p.pos) + "' in " + text);
		}
		return new Expr(n, text);
	}

	public double[] eval(Env env) {
		return root.eval(env);
	}

	@Override
	public String toString() {
		return text;
	}

	private static double[] s(double v) {
		return new double[] {v};
	}

	private static double b(boolean v) {
		return v ? 1.0 : 0.0;
	}

	/** Component-wise op; a scalar side is broadcast. */
	private static double[] zip(double[] a, double[] b, java.util.function.DoubleBinaryOperator op) {
		int n = Math.max(a.length, b.length);
		double[] r = new double[n];
		for (int i = 0; i < n; i++) {
			r[i] = op.applyAsDouble(a[a.length == 1 ? 0 : Math.min(i, a.length - 1)], b[b.length == 1 ? 0 : Math.min(i, b.length - 1)]);
		}
		return r;
	}

	private static double[] map(double[] a, java.util.function.DoubleUnaryOperator op) {
		double[] r = new double[a.length];
		for (int i = 0; i < a.length; i++) {
			r[i] = op.applyAsDouble(a[i]);
		}
		return r;
	}

	private static final Map<String, Function<double[][], double[]>> FUNCTIONS = new HashMap<>();

	static {
		FUNCTIONS.put("sin", a -> map(a[0], Math::sin));
		FUNCTIONS.put("cos", a -> map(a[0], Math::cos));
		FUNCTIONS.put("tan", a -> map(a[0], Math::tan));
		FUNCTIONS.put("asin", a -> map(a[0], Math::asin));
		FUNCTIONS.put("acos", a -> map(a[0], Math::acos));
		FUNCTIONS.put("atan", a -> a.length > 1 ? zip(a[0], a[1], Math::atan2) : map(a[0], Math::atan));
		FUNCTIONS.put("atan2", a -> zip(a[0], a[1], Math::atan2));
		FUNCTIONS.put("torad", a -> map(a[0], Math::toRadians));
		FUNCTIONS.put("todeg", a -> map(a[0], Math::toDegrees));
		FUNCTIONS.put("pow", a -> zip(a[0], a[1], Math::pow));
		FUNCTIONS.put("exp", a -> map(a[0], Math::exp));
		FUNCTIONS.put("exp2", a -> map(a[0], v -> Math.pow(2, v)));
		FUNCTIONS.put("exp10", a -> map(a[0], v -> Math.pow(10, v)));
		FUNCTIONS.put("log", a -> map(a[0], Math::log));
		FUNCTIONS.put("log2", a -> map(a[0], v -> Math.log(v) / Math.log(2)));
		FUNCTIONS.put("log10", a -> map(a[0], Math::log10));
		FUNCTIONS.put("sqrt", a -> map(a[0], Math::sqrt));
		FUNCTIONS.put("abs", a -> map(a[0], Math::abs));
		FUNCTIONS.put("sign", a -> map(a[0], Math::signum));
		FUNCTIONS.put("signum", a -> map(a[0], Math::signum));
		FUNCTIONS.put("floor", a -> map(a[0], Math::floor));
		FUNCTIONS.put("ceil", a -> map(a[0], Math::ceil));
		FUNCTIONS.put("round", a -> map(a[0], v -> (double) Math.round(v)));
		FUNCTIONS.put("frac", a -> map(a[0], v -> v - Math.floor(v)));
		FUNCTIONS.put("fract", a -> map(a[0], v -> v - Math.floor(v)));
		FUNCTIONS.put("fmod", a -> zip(a[0], a[1], (x, y) -> x - y * Math.floor(x / y)));
		FUNCTIONS.put("mod", a -> zip(a[0], a[1], (x, y) -> x - y * Math.floor(x / y)));
		FUNCTIONS.put("min", a -> {
			double[] r = a[0];
			for (int i = 1; i < a.length; i++) {
				r = zip(r, a[i], Math::min);
			}
			return r;
		});
		FUNCTIONS.put("max", a -> {
			double[] r = a[0];
			for (int i = 1; i < a.length; i++) {
				r = zip(r, a[i], Math::max);
			}
			return r;
		});
		FUNCTIONS.put("clamp", a -> zip(zip(a[0], a[1], Math::max), a[2], Math::min));
		FUNCTIONS.put("saturate", a -> map(a[0], v -> Math.max(0, Math.min(1, v))));
		FUNCTIONS.put("mix", a -> {
			double[] t = a[2];
			double[] r = new double[Math.max(a[0].length, a[1].length)];
			for (int i = 0; i < r.length; i++) {
				double x = a[0][Math.min(i, a[0].length - 1)];
				double y = a[1][Math.min(i, a[1].length - 1)];
				double k = t[Math.min(i, t.length - 1)];
				r[i] = x + (y - x) * k;
			}
			return r;
		});
		FUNCTIONS.put("lerp", FUNCTIONS.get("mix"));
		FUNCTIONS.put("step", a -> zip(a[0], a[1], (e, x) -> x < e ? 0 : 1));
		FUNCTIONS.put("smoothstep", a -> {
			double[] r = new double[a[2].length];
			for (int i = 0; i < r.length; i++) {
				double e0 = a[0][Math.min(i, a[0].length - 1)];
				double e1 = a[1][Math.min(i, a[1].length - 1)];
				double t = Math.max(0, Math.min(1, (a[2][i] - e0) / (e1 - e0)));
				r[i] = t * t * (3 - 2 * t);
			}
			return r;
		});
		FUNCTIONS.put("hypot", a -> zip(a[0], a[1], Math::hypot));
		FUNCTIONS.put("length", a -> {
			double sum = 0;
			for (double v : a[0]) {
				sum += v * v;
			}
			return s(Math.sqrt(sum));
		});
		FUNCTIONS.put("dot", a -> {
			double sum = 0;
			for (int i = 0; i < Math.min(a[0].length, a[1].length); i++) {
				sum += a[0][i] * a[1][i];
			}
			return s(sum);
		});
		FUNCTIONS.put("normalize", a -> {
			double sum = 0;
			for (double v : a[0]) {
				sum += v * v;
			}
			double l = Math.sqrt(sum);
			return map(a[0], v -> l == 0 ? 0 : v / l);
		});
		FUNCTIONS.put("distance", a -> {
			double sum = 0;
			for (int i = 0; i < Math.min(a[0].length, a[1].length); i++) {
				double d = a[0][i] - a[1][i];
				sum += d * d;
			}
			return s(Math.sqrt(sum));
		});
		FUNCTIONS.put("between", a -> s(b(a[0][0] >= a[1][0] && a[0][0] <= a[2][0])));
		FUNCTIONS.put("equals", a -> s(b(Math.abs(a[0][0] - a[1][0]) <= (a.length > 2 ? a[2][0] : 1e-6))));
		FUNCTIONS.put("in", a -> {
			for (int i = 1; i < a.length; i++) {
				if (a[0][0] == a[i][0]) {
					return s(1);
				}
			}
			return s(0);
		});
		FUNCTIONS.put("vec2", a -> vec(a, 2));
		FUNCTIONS.put("vec3", a -> vec(a, 3));
		FUNCTIONS.put("vec4", a -> vec(a, 4));
		FUNCTIONS.put("random", a -> s(Math.random()));
		FUNCTIONS.put("float", a -> s(a[0][0]));
		FUNCTIONS.put("int", a -> s((long) a[0][0]));
	}

	private static double[] vec(double[][] args, int n) {
		double[] r = new double[n];
		int k = 0;
		for (double[] a : args) {
			for (double v : a) {
				if (k < n) {
					r[k++] = v;
				}
			}
		}
		if (k == 1) {
			java.util.Arrays.fill(r, r[0]);
		}
		return r;
	}

	private static final class Parser {
		final String s;
		int pos;

		Parser(String s) {
			this.s = s;
		}

		void skip() {
			while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
				pos++;
			}
		}

		boolean eat(String t) {
			skip();
			if (s.startsWith(t, pos)) {
				// "=" must not eat the first half of "==" etc.
				pos += t.length();
				return true;
			}
			return false;
		}

		Node ternary() {
			Node c = or();
			if (eat("?")) {
				Node a = ternary();
				if (!eat(":")) {
					throw new IllegalArgumentException("missing ':' in " + s);
				}
				Node b = ternary();
				return env -> c.eval(env)[0] != 0 ? a.eval(env) : b.eval(env);
			}
			return c;
		}

		Node or() {
			Node l = and();
			while (eat("||")) {
				Node a = l;
				Node r = and();
				l = env -> s(b(a.eval(env)[0] != 0 || r.eval(env)[0] != 0));
			}
			return l;
		}

		Node and() {
			Node l = cmp();
			while (eat("&&")) {
				Node a = l;
				Node r = cmp();
				l = env -> s(b(a.eval(env)[0] != 0 && r.eval(env)[0] != 0));
			}
			return l;
		}

		Node cmp() {
			Node l = add();
			while (true) {
				Node a = l;
				if (eat("==")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] == r.eval(env)[0]));
				} else if (eat("!=")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] != r.eval(env)[0]));
				} else if (eat("<=")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] <= r.eval(env)[0]));
				} else if (eat(">=")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] >= r.eval(env)[0]));
				} else if (eat("<")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] < r.eval(env)[0]));
				} else if (eat(">")) {
					Node r = add();
					l = env -> s(b(a.eval(env)[0] > r.eval(env)[0]));
				} else {
					return l;
				}
			}
		}

		Node add() {
			Node l = mul();
			while (true) {
				Node a = l;
				if (eat("+")) {
					Node r = mul();
					l = env -> zip(a.eval(env), r.eval(env), Double::sum);
				} else if (peekMinus()) {
					pos++;
					Node r = mul();
					l = env -> zip(a.eval(env), r.eval(env), (x, y) -> x - y);
				} else {
					return l;
				}
			}
		}

		boolean peekMinus() {
			skip();
			return pos < s.length() && s.charAt(pos) == '-';
		}

		Node mul() {
			Node l = unary();
			while (true) {
				Node a = l;
				if (eat("*")) {
					Node r = unary();
					l = env -> zip(a.eval(env), r.eval(env), (x, y) -> x * y);
				} else if (eat("/")) {
					Node r = unary();
					l = env -> zip(a.eval(env), r.eval(env), (x, y) -> x / y);
				} else if (eat("%")) {
					Node r = unary();
					l = env -> zip(a.eval(env), r.eval(env), (x, y) -> x % y);
				} else {
					return l;
				}
			}
		}

		Node unary() {
			if (eat("-")) {
				Node n = unary();
				return env -> map(n.eval(env), v -> -v);
			}
			if (eat("+")) {
				return unary();
			}
			if (eat("!")) {
				Node n = unary();
				return env -> s(b(n.eval(env)[0] == 0));
			}
			return postfix(primary());
		}

		Node postfix(Node n) {
			while (true) {
				skip();
				if (pos < s.length() && s.charAt(pos) == '.' && pos + 1 < s.length() && Character.isDigit(s.charAt(pos + 1))) {
					// matrix.column.row / vector.index (numeric selectors)
					pos++;
					int index = s.charAt(pos++) - '0';
					Node base = n;
					n = env -> {
						double[] v = base.eval(env);
						if (v.length == 16 || v.length == 9) {
							int size = v.length == 16 ? 4 : 3;
							double[] col = new double[size];
							System.arraycopy(v, Math.min(index, size - 1) * size, col, 0, size);
							return col;
						}
						return new double[] {v[Math.min(index, v.length - 1)]};
					};
				} else if (pos < s.length() && s.charAt(pos) == '.' && pos + 1 < s.length() && Character.isLetter(s.charAt(pos + 1))) {
					pos++;
					int start = pos;
					while (pos < s.length() && Character.isLetter(s.charAt(pos))) {
						pos++;
					}
					String sw = s.substring(start, pos);
					Node base = n;
					n = env -> {
						double[] v = base.eval(env);
						double[] r = new double[sw.length()];
						for (int i = 0; i < sw.length(); i++) {
							int c = "xyzw".indexOf(sw.charAt(i));
							if (c < 0) {
								c = "rgba".indexOf(sw.charAt(i));
							}
							if (c < 0) {
								c = "stpq".indexOf(sw.charAt(i));
							}
							r[i] = v[Math.min(Math.max(c, 0), v.length - 1)];
						}
						return r;
					};
				} else {
					return n;
				}
			}
		}

		Node primary() {
			skip();
			if (pos >= s.length()) {
				throw new IllegalArgumentException("unexpected end of " + s);
			}
			char c = s.charAt(pos);
			if (c == '(') {
				pos++;
				Node n = ternary();
				if (!eat(")")) {
					throw new IllegalArgumentException("missing ')' in " + s);
				}
				return n;
			}
			if (Character.isDigit(c) || c == '.') {
				int start = pos;
				while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.'
						|| ((s.charAt(pos) == 'e' || s.charAt(pos) == 'E') && pos + 1 < s.length()
						&& (Character.isDigit(s.charAt(pos + 1)) || s.charAt(pos + 1) == '-' || s.charAt(pos + 1) == '+'))
						|| ((s.charAt(pos) == '-' || s.charAt(pos) == '+') && (s.charAt(pos - 1) == 'e' || s.charAt(pos - 1) == 'E')))) {
					pos++;
				}
				double v = Double.parseDouble(s.substring(start, pos));
				// float suffix
				if (pos < s.length() && (s.charAt(pos) == 'f' || s.charAt(pos) == 'F')) {
					pos++;
				}
				return env -> s(v);
			}
			if (Character.isLetter(c) || c == '_') {
				int start = pos;
				while (pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_')) {
					pos++;
				}
				String name = s.substring(start, pos);
				skip();
				if (pos < s.length() && s.charAt(pos) == '(') {
					pos++;
					List<Node> args = new ArrayList<>();
					skip();
					if (!eat(")")) {
						do {
							args.add(ternary());
						} while (eat(","));
						if (!eat(")")) {
							throw new IllegalArgumentException("missing ')' after arguments of " + name + " in " + s);
						}
					}
					return call(name, args);
				}
				return switch (name) {
					case "pi", "PI" -> env -> s(Math.PI);
					case "true" -> env -> s(1);
					case "false" -> env -> s(0);
					default -> env -> {
						double[] v = env.lookup(name);
						return v == null ? s(0) : v;
					};
				};
			}
			throw new IllegalArgumentException("unexpected '" + c + "' in " + s);
		}

		Node call(String name, List<Node> args) {
			Node[] a = args.toArray(new Node[0]);
			if (name.equals("if")) {
				// if(c1, v1, c2, v2, ..., else)
				return env -> {
					int i = 0;
					for (; i + 1 < a.length; i += 2) {
						if (a[i].eval(env)[0] != 0) {
							return a[i + 1].eval(env);
						}
					}
					return i < a.length ? a[i].eval(env) : s(0);
				};
			}
			if (name.equals("smooth")) {
				// smooth([id,] value, fadeUp [, fadeDown]): eases towards the value with half-lives in seconds
				double[][] state = {null};
				int off = a.length == 4 ? 1 : 0;
				return env -> {
					double[] target = a[off].eval(env);
					double up = a.length > off + 1 ? a[off + 1].eval(env)[0] : 1.0;
					double down = a.length > off + 2 ? a[off + 2].eval(env)[0] : up;
					if (state[0] == null || state[0].length != target.length) {
						state[0] = target.clone();
						return target;
					}
					double dt = env.frameTime();
					for (int i = 0; i < target.length; i++) {
						double half = target[i] > state[0][i] ? up : down;
						double k = half <= 0 ? 1 : 1 - Math.pow(0.5, dt / half);
						state[0][i] += (target[i] - state[0][i]) * k;
					}
					return state[0].clone();
				};
			}
			Function<double[][], double[]> f = FUNCTIONS.get(name);
			if (f == null) {
				throw new IllegalArgumentException("unknown function " + name);
			}
			return env -> {
				double[][] v = new double[a.length][];
				for (int i = 0; i < a.length; i++) {
					v[i] = a[i].eval(env);
				}
				return f.apply(v);
			};
		}
	}
}

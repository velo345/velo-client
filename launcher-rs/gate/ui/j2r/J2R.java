import com.sun.source.tree.*;
import com.sun.source.util.*;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.*;
import javax.tools.*;

/**
 * Translates the mod's plain-Java effect classes (AuraEffects, KillFxEffects - arithmetic, particles, switches) into
 * Rust, keeping Java's types: javac tells the exact type of every expression, so every promotion and conversion is
 * written out. Objects become Rc'd structs with cells, arrays {@code Arr}, lists {@code JList} (see
 * velo-ui/src/effects/java.rs, which also holds java.util.Random bit for bit). Checked number for number by
 * gate/ui/effects.sh. Anything it doesn't know stops it; the few methods listed in SKIP are written by hand.
 *
 * usage: java J2R.java <out dir> <AuraEffects.java> <KillFxEffects.java>
 */
public class J2R {
	/** Written by hand (strings, nulls, anonymous classes). */
	static final Set<String> SKIP = Set.of("AuraEffects.kind", "AuraEffects.glowColor", "AuraEffects.raised", "KillFxEffects.kind",
			"KillFxEffects.sound", "Burst.facing");
	static final Map<String, String> MODULES = Map.of("AuraEffects", "aura", "KillFxEffects", "killfx");
	static final Set<String> KEYWORDS = Set.of("as", "box", "break", "const", "continue", "crate", "else", "enum", "extern", "false", "fn", "for", "if",
			"impl", "in", "let", "loop", "match", "mod", "move", "mut", "pub", "ref", "return", "self", "static", "struct", "super", "trait", "true",
			"type", "unsafe", "use", "where", "while", "async", "await", "dyn", "abstract", "become", "do", "final", "macro", "override", "priv",
			"typeof", "unsized", "virtual", "yield", "try", "gen", "union");

	static Trees trees;
	static CompilationUnitTree unit;

	public static void main(String[] args) throws Exception {
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		StandardJavaFileManager files = compiler.getStandardFileManager(null, null, null);
		List<String> sources = Arrays.asList(args).subList(1, args.length);
		JavacTask task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none", "-d", Files.createTempDirectory("j2r").toString()), null,
				files.getJavaFileObjectsFromStrings(sources));
		trees = Trees.instance(task);
		List<CompilationUnitTree> units = new ArrayList<>();
		task.parse().forEach(units::add);
		task.analyze();
		for (CompilationUnitTree u : units) {
			unit = u;
			for (Tree t : u.getTypeDecls()) {
				if (t instanceof ClassTree c) {
					new J2R().file(c, Path.of(args[0]));
				}
			}
		}
	}

	/** Static final arrays with a written-out initializer: their length is a constant. */
	final Map<Element, Integer> lengths = new HashMap<>();
	String module;
	String outer;
	final StringBuilder out = new StringBuilder();
	/** The class whose members are being written. */
	ClassTree owner;
	TypeMirror returns;
	int labels;
	final Deque<String> breaks = new ArrayDeque<>();
	final Deque<String> loops = new ArrayDeque<>();

	void file(ClassTree c, Path dir) throws Exception {
		outer = c.getSimpleName().toString();
		module = MODULES.get(outer);
		out.append("// Generated from ").append(outer).append(".java by gate/ui/j2r/J2R.java (gate/ui/effects.sh) - do not edit.\n");
		out.append("use super::java::*;\n");
		// the few methods written by hand
		out.append("pub use super::hand::").append(module).append("::*;\n");
		if (!module.equals("aura")) {
			out.append("use super::aura;\n");
		}
		topClass(c);
		Files.createDirectories(dir);
		Files.writeString(dir.resolve(module + ".rs"), out.toString());
	}

	TreePath path(Tree t) {
		TreePath p = TreePath.getPath(unit, t);
		if (p == null) {
			throw new IllegalStateException("no path for " + t);
		}
		return p;
	}

	final IdentityHashMap<Tree, TreePath> paths = new IdentityHashMap<>();

	TreePath fast(Tree t) {
		if (paths.isEmpty()) {
			new TreePathScanner<Void, Void>() {
				@Override
				public Void scan(Tree tree, Void unused) {
					if (tree != null) {
						TreePath parent = getCurrentPath();
						paths.put(tree, parent == null ? new TreePath(unit) : new TreePath(parent, tree));
					}
					return super.scan(tree, unused);
				}
			}.scan(new TreePath(unit), null);
		}
		TreePath p = paths.get(t);
		return p != null ? p : path(t);
	}

	TypeMirror typeOf(Tree t) {
		TypeMirror m = trees.getTypeMirror(fast(t));
		if (m == null) {
			throw new IllegalStateException("no type for " + t);
		}
		return m;
	}

	Element elementOf(Tree t) {
		return trees.getElement(fast(t));
	}

	static String snake(String s) {
		if (s.equals(s.toUpperCase(Locale.ROOT)) && s.length() > 1) {
			return s;
		}
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char ch = s.charAt(i);
			if (Character.isUpperCase(ch)) {
				if (i > 0 && (!Character.isUpperCase(s.charAt(i - 1)) || i + 1 < s.length() && Character.isLowerCase(s.charAt(i + 1)))) {
					b.append('_');
				}
				b.append(Character.toLowerCase(ch));
			} else {
				b.append(ch);
			}
		}
		String r = b.toString();
		return KEYWORDS.contains(r) ? r + "_" : r;
	}

	static boolean primitive(TypeMirror t) {
		return t.getKind().isPrimitive();
	}

	String type(TypeMirror t) {
		switch (t.getKind()) {
			case FLOAT:
				return "f32";
			case DOUBLE:
				return "f64";
			case INT:
				return "i32";
			case LONG:
				return "i64";
			case BOOLEAN:
				return "bool";
			case BYTE:
				return "i8";
			case CHAR:
				return "u16";
			case VOID:
				return "()";
			case ARRAY:
				return "Arr<" + type(((ArrayType) t).getComponentType()) + ">";
			case DECLARED: {
				DeclaredType d = (DeclaredType) t;
				TypeElement e = (TypeElement) d.asElement();
				String n = e.getSimpleName().toString();
				switch (n) {
					case "String":
						return "&'static str";
					case "Random":
						return "Rc<JRandom>";
					case "List", "ArrayList":
						return "Rc<JList<" + type(d.getTypeArguments().get(0)) + ">>";
					case "Out":
						return "&dyn Out";
					case "Settings":
						return "Settings";
					default:
						String q = qualify(e) + n;
						return e.getKind() == ElementKind.ENUM ? q : "Rc<" + q + ">";
				}
			}
			default:
				throw new IllegalStateException("type " + t);
		}
	}

	static TypeElement top(Element e) {
		while (e.getEnclosingElement() != null && e.getEnclosingElement().getKind() != ElementKind.PACKAGE) {
			e = e.getEnclosingElement();
		}
		return (TypeElement) e;
	}

	/** "aura::" when the element lives in the other file. */
	String qualify(Element e) {
		String o = top(e).getSimpleName().toString();
		return o.equals(outer) || !MODULES.containsKey(o) ? "" : MODULES.get(o) + "::";
	}

	// ---- declarations ----

	void topClass(ClassTree c) {
		owner = c;
		List<MethodTree> methods = new ArrayList<>();
		for (Tree m : c.getMembers()) {
			if (m instanceof ClassTree k) {
				nested(k);
				owner = c;
			} else if (m instanceof VariableTree v) {
				staticField(c, v);
			} else if (m instanceof MethodTree mt) {
				methods.add(mt);
			}
		}
		for (MethodTree m : methods) {
			if (!m.getName().contentEquals("<init>")) {
				method(c, m, true);
			}
		}
	}

	void nested(ClassTree k) {
		String name = k.getSimpleName().toString();
		if (name.equals("Out") || name.equals("Settings")) {
			return;
		}
		if (k.getKind() == Tree.Kind.ENUM) {
			List<String> constants = new ArrayList<>();
			for (Tree m : k.getMembers()) {
				if (m instanceof VariableTree v && ((VariableElement) elementOf(v)).getKind() == ElementKind.ENUM_CONSTANT) {
					constants.add(v.getName().toString());
				}
			}
			out.append("\n#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]\npub enum ").append(name).append(" {\n    #[default]\n");
			constants.forEach(n -> out.append("    ").append(n).append(",\n"));
			out.append("}\nimpl ").append(name).append(" {\n    pub const VALUES: [").append(name).append("; ").append(constants.size()).append("] = [");
			constants.forEach(n -> out.append(name).append("::").append(n).append(", "));
			out.append("];\n}\n");
			return;
		}
		List<VariableTree> fields = new ArrayList<>();
		List<MethodTree> methods = new ArrayList<>();
		MethodTree constructor = null;
		for (Tree m : k.getMembers()) {
			if (m instanceof VariableTree v) {
				if (v.getModifiers().getFlags().contains(Modifier.STATIC)) {
					staticField(k, v);
				} else {
					fields.add(v);
				}
			} else if (m instanceof MethodTree mt) {
				if (mt.getName().contentEquals("<init>")) {
					if (trees.getSourcePositions().getEndPosition(unit, mt) >= 0) {
						constructor = mt;
					}
				} else {
					methods.add(mt);
				}
			} else if (m instanceof ClassTree inner) {
				nested(inner);
			}
		}
		out.append("\n#[derive(Default)]\npub struct ").append(name).append(" {\n");
		for (VariableTree v : fields) {
			String t = type(typeOf(v));
			out.append("    pub ").append(snake(v.getName().toString())).append(": Var<").append(t).append(">,\n");
		}
		out.append("}\n\nimpl ").append(name).append(" {\n");
		owner = k;
		String params = "";
		String args = "";
		if (constructor != null) {
			StringBuilder p = new StringBuilder();
			StringBuilder a = new StringBuilder();
			for (VariableTree v : constructor.getParameters()) {
				p.append(p.length() > 0 ? ", " : "").append("mut ").append(snake(v.getName().toString())).append(": ").append(type(typeOf(v)));
				a.append(a.length() > 0 ? ", " : "").append(snake(v.getName().toString()));
			}
			params = p.toString();
			args = a.toString();
		}
		out.append("    pub fn new(").append(params).append(") -> Rc<").append(name).append("> {\n        let me = Rc::new(").append(name)
				.append("::default());\n        me.init__(").append(args).append(");\n        me\n    }\n");
		out.append("    fn init__(&self").append(params.isEmpty() ? "" : ", ").append(params).append(") {\n");
		for (VariableTree v : fields) {
			if (v.getInitializer() != null) {
				out.append("self.").append(snake(v.getName().toString())).append(".set(").append(initializer(v)).append(");\n");
			}
		}
		if (constructor != null) {
			returns = null;
			for (StatementTree s : constructor.getBody().getStatements()) {
				if (!s.toString().startsWith("super(")) {
					statement(s);
				}
			}
		}
		out.append("    }\n");
		for (MethodTree m : methods) {
			owner = k;
			method(k, m, false);
		}
		out.append("}\n");
	}

	String initializer(VariableTree v) {
		if (v.getInitializer() instanceof NewArrayTree a && a.getType() == null && a.getInitializers() != null) {
			return arrayOf(a.getInitializers(), ((ArrayType) typeOf(v)).getComponentType());
		}
		return coerced(v.getInitializer(), typeOf(v));
	}

	void staticField(ClassTree in, VariableTree v) {
		String name = v.getName().toString();
		TypeMirror t = typeOf(v);
		boolean isFinal = v.getModifiers().getFlags().contains(Modifier.FINAL);
		owner = in;
		if (!isFinal) {
			String s = snake(name);
			out.append("thread_local!(static ").append(s.toUpperCase(Locale.ROOT)).append(": std::cell::Cell<").append(type(t))
					.append("> = const { std::cell::Cell::new(").append(coerced(v.getInitializer(), t)).append(") });\n");
			out.append("pub fn ").append(s).append("() -> ").append(type(t)).append(" { ").append(s.toUpperCase(Locale.ROOT))
					.append(".with(std::cell::Cell::get) }\n");
			out.append("pub fn set_").append(s).append("(v: ").append(type(t)).append(") { ").append(s.toUpperCase(Locale.ROOT))
					.append(".with(|c| c.set(v)) }\n");
		} else if (t.getKind() == TypeKind.ARRAY) {
			if (v.getInitializer() instanceof NewArrayTree a && a.getInitializers() != null) {
				lengths.put(elementOf(v), a.getInitializers().size());
			}
			out.append("thread_local!(pub static ").append(name).append(": ").append(type(t)).append(" = ").append(initializer(v)).append(");\n");
		} else if (type(t).equals("&'static str")) {
			out.append("pub const ").append(name).append(": &str = ").append(coerced(v.getInitializer(), null)).append(";\n");
		} else {
			out.append("pub const ").append(name).append(": ").append(type(t)).append(" = ").append(coerced(v.getInitializer(), t)).append(";\n");
		}
	}

	String methodName(ExecutableElement m) {
		String n = snake(m.getSimpleName().toString());
		if (m.getEnclosingElement().getSimpleName().contentEquals("Out")) {
			// the interface written by hand: the turned sprite has a name of its own
			return m.getParameters().size() == 8 && n.equals("sprite") ? "sprite_rot" : n;
		}
		List<ExecutableElement> same = new ArrayList<>();
		for (Element e : m.getEnclosingElement().getEnclosedElements()) {
			if (e instanceof ExecutableElement x && x.getSimpleName().equals(m.getSimpleName())) {
				same.add(x);
			}
		}
		if (same.size() < 2) {
			return n;
		}
		long sameCount = same.stream().filter(x -> x.getParameters().size() == m.getParameters().size()).count();
		n += "_" + m.getParameters().size();
		if (sameCount > 1) {
			StringBuilder b = new StringBuilder("_");
			for (VariableElement p : m.getParameters()) {
				String s = p.asType().toString();
				b.append(s.substring(s.lastIndexOf('.') + 1).replace("[]", "s").charAt(0));
			}
			n += b.toString().toLowerCase(Locale.ROOT);
		}
		return n;
	}

	void method(ClassTree in, MethodTree m, boolean topLevel) {
		String key = in.getSimpleName() + "." + m.getName();
		if (SKIP.contains(key) || m.getBody() == null) {
			return;
		}
		ExecutableElement e = (ExecutableElement) elementOf(m);
		boolean isStatic = m.getModifiers().getFlags().contains(Modifier.STATIC);
		returns = e.getReturnType();
		out.append("\npub fn ").append(methodName(e)).append('(');
		boolean first = true;
		if (!isStatic) {
			out.append("&self");
			first = false;
		}
		for (VariableTree v : m.getParameters()) {
			out.append(first ? "" : ", ").append("mut ").append(snake(v.getName().toString())).append(": ").append(type(typeOf(v)));
			first = false;
		}
		out.append(')');
		if (returns.getKind() != TypeKind.VOID) {
			out.append(" -> ").append(type(returns));
		}
		out.append(" {\n");
		for (StatementTree s : m.getBody().getStatements()) {
			statement(s);
		}
		out.append("}\n");
	}

	// ---- statements ----

	void block(StatementTree s) {
		out.append("{\n");
		if (s instanceof BlockTree b) {
			b.getStatements().forEach(this::statement);
		} else if (s != null) {
			statement(s);
		}
		out.append("}");
	}

	void statement(StatementTree s) {
		switch (s.getKind()) {
			case VARIABLE -> {
				VariableTree v = (VariableTree) s;
				TypeMirror t = typeOf(v);
				String n = snake(v.getName().toString());
				if (type(t).equals("&dyn Out") && v.getInitializer() != null) {
					out.append("let ").append(n).append("__ = ").append(raw(v.getInitializer())).append(";\nlet ").append(n).append(": &dyn Out = &").append(n).append("__;\n");
				} else {
					out.append("let mut ").append(n).append(": ").append(type(t));
					if (v.getInitializer() != null) {
						out.append(" = ").append(initializer(v));
					}
					out.append(";\n");
				}
			}
			case EXPRESSION_STATEMENT -> out.append(effect(((ExpressionStatementTree) s).getExpression())).append(";\n");
			case IF -> {
				IfTree i = (IfTree) s;
				out.append("if ").append(raw(i.getCondition())).append(' ');
				block(i.getThenStatement());
				if (i.getElseStatement() != null) {
					out.append(" else ");
					block(i.getElseStatement());
				}
				out.append('\n');
			}
			case BLOCK -> {
				block(s);
				out.append('\n');
			}
			case FOR_LOOP -> {
				ForLoopTree f = (ForLoopTree) s;
				String label = "'l" + labels++;
				out.append("{\n");
				f.getInitializer().forEach(this::statement);
				boolean update = !f.getUpdate().isEmpty();
				if (update) {
					out.append("let mut first__ = true;\n");
				}
				out.append(label).append(": loop {\n");
				if (update) {
					out.append("if !first__ {\n");
					f.getUpdate().forEach(this::statement);
					out.append("}\nfirst__ = false;\n");
				}
				if (f.getCondition() != null) {
					out.append("if !(").append(raw(f.getCondition())).append(") { break ").append(label).append("; }\n");
				}
				loop(label, f.getStatement());
				out.append("}\n}\n");
			}
			case WHILE_LOOP -> {
				WhileLoopTree w = (WhileLoopTree) s;
				String label = "'l" + labels++;
				out.append(label).append(": while ").append(raw(w.getCondition())).append(" {\n");
				loop(label, w.getStatement());
				out.append("}\n");
			}
			case ENHANCED_FOR_LOOP -> {
				EnhancedForLoopTree f = (EnhancedForLoopTree) s;
				String label = "'l" + labels++;
				out.append(label).append(": for mut ").append(snake(f.getVariable().getName().toString())).append(" in ").append(raw(f.getExpression()))
						.append(".snapshot() {\n");
				loop(label, f.getStatement());
				out.append("}\n");
			}
			case RETURN -> {
				ReturnTree r = (ReturnTree) s;
				out.append("return");
				if (r.getExpression() != null) {
					out.append(' ').append(coerced(r.getExpression(), returns));
				}
				out.append(";\n");
			}
			case BREAK -> out.append("break ").append(breaks.peek()).append(";\n");
			case CONTINUE -> out.append("continue ").append(loops.peek()).append(";\n");
			case SWITCH -> switchStatement((SwitchTree) s);
			case EMPTY_STATEMENT -> {
			}
			default -> throw new IllegalStateException("statement " + s.getKind() + ": " + s);
		}
	}

	void loop(String label, StatementTree body) {
		breaks.push(label);
		loops.push(label);
		if (body instanceof BlockTree b) {
			b.getStatements().forEach(this::statement);
		} else {
			statement(body);
		}
		breaks.pop();
		loops.pop();
	}

	String pattern(ExpressionTree label, TypeMirror selector) {
		if (selector.getKind() == TypeKind.DECLARED) {
			Element e = ((DeclaredType) selector).asElement();
			String n = label.toString();
			return qualify(e) + e.getSimpleName() + "::" + n.substring(n.lastIndexOf('.') + 1);
		}
		Element e = label instanceof LiteralTree ? null : elementOf(label);
		return e == null ? literal((LiteralTree) label, selector) : qualify(e) + e.getSimpleName();
	}

	void switchStatement(SwitchTree s) {
		ExpressionTree selector = strip(s.getExpression());
		TypeMirror t = typeOf(selector);
		String label = "'s" + labels++;
		out.append(label).append(": {\nmatch ").append(raw(selector)).append(" {\n");
		boolean fallback = false;
		for (CaseTree c : s.getCases()) {
			if (c.getCaseKind() != CaseTree.CaseKind.RULE) {
				throw new IllegalStateException("old switch: " + s);
			}
			if (c.getExpressions().isEmpty()) {
				out.append('_');
				fallback = true;
			} else {
				StringJoiner j = new StringJoiner(" | ");
				c.getExpressions().forEach(x -> j.add(pattern(x, t)));
				out.append(j);
			}
			out.append(" => {\n");
			breaks.push(label);
			Tree body = c.getBody();
			if (body instanceof BlockTree b) {
				b.getStatements().forEach(this::statement);
			} else if (body instanceof StatementTree st) {
				statement(st);
			} else {
				out.append(effect((ExpressionTree) body)).append(";\n");
			}
			breaks.pop();
			out.append("}\n");
		}
		if (!fallback) {
			out.append("_ => {}\n");
		}
		out.append("}\n}\n");
	}

	// ---- expressions ----

	static ExpressionTree strip(ExpressionTree e) {
		while (e instanceof ParenthesizedTree p) {
			e = p.getExpression();
		}
		return e;
	}

	/** An expression of its own Java type. */
	String raw(ExpressionTree e) {
		return coerced(e, null);
	}

	/** An expression converted to {@code want} (null: its own type). */
	String coerced(ExpressionTree e, TypeMirror want) {
		ExpressionTree s = strip(e);
		if (s instanceof LiteralTree l) {
			return literal(l, want);
		}
		if (s instanceof UnaryTree u && u.getKind() == Tree.Kind.UNARY_MINUS && strip(u.getExpression()) instanceof LiteralTree l
				&& l.getValue() instanceof Number) {
			return "(-" + literal(l, want) + ")";
		}
		String code = expression(s, want);
		if (want == null || !primitive(want)) {
			return code;
		}
		TypeMirror own = typeOf(s);
		if (own.getKind() == want.getKind() || s instanceof ConditionalExpressionTree) {
			return code;
		}
		return "((" + code + ") as " + type(want) + ")";
	}

	String literal(LiteralTree l, TypeMirror want) {
		Object v = l.getValue();
		if (v == null) {
			return "Default::default()";
		}
		TypeKind k = want != null && primitive(want) ? want.getKind() : typeOf(l).getKind();
		if (v instanceof Boolean) {
			return v.toString();
		}
		if (v instanceof String str) {
			return quoted(str);
		}
		Number n = v instanceof Character ch ? (int) ch.charValue() : (Number) v;
		return switch (k) {
			// the literal's own value first, then Java's conversion
			case FLOAT -> floating(Float.toString(n.floatValue()), "f32");
			case DOUBLE -> floating(Double.toString(n.doubleValue()), "f64");
			case INT -> "(" + n.intValue() + "i32)";
			case LONG -> "(" + n.longValue() + "i64)";
			case CHAR -> n.intValue() + "u16";
			case BYTE -> n.byteValue() + "i8";
			default -> throw new IllegalStateException("literal " + v);
		};
	}

	static String quoted(String s) {
		StringBuilder b = new StringBuilder("\"");
		s.codePoints().forEach(c -> {
			if (c == '"' || c == '\\') {
				b.append('\\').appendCodePoint(c);
			} else if (c < 32 || c > 126) {
				b.append("\\u{").append(Integer.toHexString(c)).append('}');
			} else {
				b.appendCodePoint(c);
			}
		});
		return b.append('"').toString();
	}

	static String floating(String s, String suffix) {
		return s.startsWith("-") ? "(" + s + suffix + ")" : s + suffix;
	}

	String promoted(TypeMirror a, TypeMirror b) {
		TypeKind x = a.getKind(), y = b.getKind();
		if (x == TypeKind.DOUBLE || y == TypeKind.DOUBLE) {
			return "f64";
		}
		if (x == TypeKind.FLOAT || y == TypeKind.FLOAT) {
			return "f32";
		}
		if (x == TypeKind.LONG || y == TypeKind.LONG) {
			return "i64";
		}
		if (x == TypeKind.BOOLEAN) {
			return "bool";
		}
		return "i32";
	}

	String as(ExpressionTree e, String rust) {
		ExpressionTree s = strip(e);
		TypeMirror own = typeOf(s);
		if (own.getKind().isPrimitive() && !type(own).equals(rust)) {
			if (s instanceof LiteralTree l) {
				Object v = l.getValue();
				Number n = v instanceof Character ch ? (int) ch.charValue() : (Number) v;
				return switch (rust) {
					case "f32" -> floating(Float.toString(n.floatValue()), "f32");
					case "f64" -> floating(own.getKind() == TypeKind.FLOAT ? Double.toString((double) n.floatValue()) : Double.toString(n.doubleValue()), "f64");
					default -> "(" + n.longValue() + rust + ")";
				};
			}
			return "((" + raw(s) + ") as " + rust + ")";
		}
		return raw(s);
	}

	String binary(Tree.Kind kind, String a, String b, String t) {
		boolean integer = t.equals("i32") || t.equals("i64");
		return switch (kind) {
			case PLUS, PLUS_ASSIGNMENT -> integer ? "(" + a + ").wrapping_add(" + b + ")" : "(" + a + " + " + b + ")";
			case MINUS, MINUS_ASSIGNMENT -> integer ? "(" + a + ").wrapping_sub(" + b + ")" : "(" + a + " - " + b + ")";
			case MULTIPLY, MULTIPLY_ASSIGNMENT -> integer ? "(" + a + ").wrapping_mul(" + b + ")" : "(" + a + " * " + b + ")";
			case DIVIDE, DIVIDE_ASSIGNMENT -> integer ? "(" + a + ").wrapping_div(" + b + ")" : "(" + a + " / " + b + ")";
			case REMAINDER, REMAINDER_ASSIGNMENT -> integer ? "(" + a + ").wrapping_rem(" + b + ")" : "(" + a + " % " + b + ")";
			case AND, AND_ASSIGNMENT -> "(" + a + " & " + b + ")";
			case OR, OR_ASSIGNMENT -> "(" + a + " | " + b + ")";
			case XOR, XOR_ASSIGNMENT -> "(" + a + " ^ " + b + ")";
			case LEFT_SHIFT, LEFT_SHIFT_ASSIGNMENT -> "(" + a + ").wrapping_shl((" + b + ") as u32)";
			case RIGHT_SHIFT, RIGHT_SHIFT_ASSIGNMENT -> "(" + a + ").wrapping_shr((" + b + ") as u32)";
			case UNSIGNED_RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> "(((" + a + ") as " + (t.equals("i64") ? "u64" : "u32") + ").wrapping_shr(("
					+ b + ") as u32) as " + t + ")";
			case LESS_THAN -> "(" + a + " < " + b + ")";
			case GREATER_THAN -> "(" + a + " > " + b + ")";
			case LESS_THAN_EQUAL -> "(" + a + " <= " + b + ")";
			case GREATER_THAN_EQUAL -> "(" + a + " >= " + b + ")";
			case EQUAL_TO -> "(" + a + " == " + b + ")";
			case NOT_EQUAL_TO -> "(" + a + " != " + b + ")";
			case CONDITIONAL_AND -> "(" + a + " && " + b + ")";
			case CONDITIONAL_OR -> "(" + a + " || " + b + ")";
			default -> throw new IllegalStateException("operator " + kind);
		};
	}

	static boolean isShift(Tree.Kind k) {
		return k == Tree.Kind.LEFT_SHIFT || k == Tree.Kind.RIGHT_SHIFT || k == Tree.Kind.UNSIGNED_RIGHT_SHIFT || k == Tree.Kind.LEFT_SHIFT_ASSIGNMENT
				|| k == Tree.Kind.RIGHT_SHIFT_ASSIGNMENT || k == Tree.Kind.UNSIGNED_RIGHT_SHIFT_ASSIGNMENT;
	}

	String expression(ExpressionTree e, TypeMirror want) {
		if (e instanceof IdentifierTree id) {
			String n = id.getName().toString();
			if (n.equals("this")) {
				return "self";
			}
			Element el = elementOf(id);
			return switch (el.getKind()) {
				// a reference is copied, as in Java
				case LOCAL_VARIABLE, PARAMETER, BINDING_VARIABLE -> reference(el.asType()) ? snake(n) + ".clone()" : snake(n);
				case FIELD -> field(null, (VariableElement) el);
				case ENUM_CONSTANT -> qualify(el) + el.getEnclosingElement().getSimpleName() + "::" + n;
				default -> throw new IllegalStateException("identifier " + n + " " + el.getKind());
			};
		}
		if (e instanceof MemberSelectTree m) {
			String n = m.getIdentifier().toString();
			TypeMirror on = typeOf(m.getExpression());
			if (on.getKind() == TypeKind.ARRAY && n.equals("length") && lengths.containsKey(elementOf(m.getExpression()))) {
				return "(" + lengths.get(elementOf(m.getExpression())) + "i32)";
			}
			if (on.getKind() == TypeKind.ARRAY && n.equals("length")) {
				return "(" + raw(m.getExpression()) + ".len() as i32)";
			}
			Element el = elementOf(m);
			if (el.getKind() == ElementKind.ENUM_CONSTANT) {
				return qualify(el) + el.getEnclosingElement().getSimpleName() + "::" + n;
			}
			if (el.getKind() == ElementKind.FIELD) {
				if (el.getEnclosingElement().toString().equals("java.lang.Math") && n.equals("PI")) {
					return "std::f64::consts::PI";
				}
				return field(el.getModifiers().contains(Modifier.STATIC) ? null : raw(m.getExpression()), (VariableElement) el);
			}
			throw new IllegalStateException("member " + m);
		}
		if (e instanceof BinaryTree b) {
			Tree.Kind k = b.getKind();
			ExpressionTree l = b.getLeftOperand(), r = b.getRightOperand();
			TypeMirror lt = typeOf(strip(l)), rt = typeOf(strip(r));
			if (k == Tree.Kind.EQUAL_TO || k == Tree.Kind.NOT_EQUAL_TO) {
				boolean leftNull = lt.getKind() == TypeKind.NULL, rightNull = rt.getKind() == TypeKind.NULL;
				if (leftNull || rightNull) {
					return (k == Tree.Kind.EQUAL_TO ? "" : "!") + raw(leftNull ? r : l) + ".is_null()";
				}
				if (!primitive(lt) || !primitive(rt)) {
					return binary(k, raw(l), raw(r), "ref");
				}
			}
			if (k == Tree.Kind.CONDITIONAL_AND || k == Tree.Kind.CONDITIONAL_OR) {
				return binary(k, raw(l), raw(r), "bool");
			}
			if (isShift(k)) {
				String t = lt.getKind() == TypeKind.LONG ? "i64" : "i32";
				return binary(k, as(l, t), as(r, "i32"), t);
			}
			if (!primitive(lt) || !primitive(rt)) {
				throw new IllegalStateException("operands " + b);
			}
			String t = promoted(lt, rt);
			return binary(k, as(l, t), as(r, t), t);
		}
		if (e instanceof UnaryTree u) {
			ExpressionTree x = u.getExpression();
			TypeMirror t = typeOf(u);
			String ty = type(t);
			return switch (u.getKind()) {
				case UNARY_MINUS -> t.getKind() == TypeKind.INT || t.getKind() == TypeKind.LONG ? "(" + as(x, ty) + ").wrapping_neg()" : "(-" + as(x, ty) + ")";
				case UNARY_PLUS -> as(x, ty);
				case LOGICAL_COMPLEMENT, BITWISE_COMPLEMENT -> "(!" + as(x, ty) + ")";
				case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> step(u, true);
				default -> throw new IllegalStateException("unary " + u);
			};
		}
		if (e instanceof AssignmentTree a) {
			return "{ " + assign(a.getVariable(), coerced(a.getExpression(), typeOf(a.getVariable())), true) + " }";
		}
		if (e instanceof CompoundAssignmentTree c) {
			return compound(c, true);
		}
		if (e instanceof ConditionalExpressionTree c) {
			TypeMirror t = typeOf(c);
			TypeMirror target = want != null && primitive(want) ? want : t;
			if (primitive(t)) {
				String own = type(t);
				String yes = "if " + raw(c.getCondition()) + " { " + as(c.getTrueExpression(), own) + " } else { " + as(c.getFalseExpression(), own) + " }";
				return type(target).equals(own) ? "(" + yes + ")" : "((" + yes + ") as " + type(target) + ")";
			}
			return "(if " + raw(c.getCondition()) + " { " + raw(c.getTrueExpression()) + " } else { " + raw(c.getFalseExpression()) + " })";
		}
		if (e instanceof TypeCastTree c) {
			TypeMirror to = typeOf(c.getType());
			return primitive(to) ? "((" + raw(c.getExpression()) + ") as " + type(to) + ")" : raw(c.getExpression());
		}
		if (e instanceof ArrayAccessTree a) {
			return raw(a.getExpression()) + ".get(" + as(a.getIndex(), "i32") + ")";
		}
		if (e instanceof MethodInvocationTree m) {
			return call(m);
		}
		if (e instanceof NewClassTree n) {
			if (n.getClassBody() != null) {
				throw new IllegalStateException("anonymous class " + n);
			}
			TypeElement el = (TypeElement) ((DeclaredType) typeOf(n)).asElement();
			String name = el.getSimpleName().toString();
			ExecutableElement ctor = (ExecutableElement) elementOf(n);
			List<String> args = arguments(ctor, n.getArguments());
			return switch (name) {
				case "ArrayList" -> "JList::new()";
				case "Random" -> args.isEmpty() ? "JRandom::unseeded()" : "JRandom::new(" + args.get(0) + ")";
				default -> qualify(el) + name + "::new(" + String.join(", ", args) + ")";
			};
		}
		if (e instanceof NewArrayTree a) {
			ArrayType t = (ArrayType) typeOf(a);
			if (a.getInitializers() != null) {
				return arrayOf(a.getInitializers(), t.getComponentType());
			}
			return "Arr::<" + type(t.getComponentType()) + ">::new(" + as(a.getDimensions().get(0), "i32") + ")";
		}
		if (e instanceof SwitchExpressionTree s) {
			ExpressionTree selector = strip(s.getExpression());
			TypeMirror st = typeOf(selector);
			TypeMirror result = want != null ? want : typeOf(s);
			StringBuilder b = new StringBuilder("(match " + raw(selector) + " {\n");
			boolean fallback = false;
			for (CaseTree c : s.getCases()) {
				if (c.getExpressions().isEmpty()) {
					b.append('_');
					fallback = true;
				} else {
					StringJoiner j = new StringJoiner(" | ");
					c.getExpressions().forEach(x -> j.add(pattern(x, st)));
					b.append(j);
				}
				b.append(" => ");
				Tree body = c.getBody();
				if (body instanceof ExpressionTree x) {
					b.append(coerced(x, result));
				} else if (body instanceof BlockTree bl) {
					// statements, then `yield value`
					int from = out.length();
					for (StatementTree st2 : bl.getStatements()) {
						if (st2 instanceof YieldTree y) {
							out.append(coerced(y.getValue(), result)).append('\n');
						} else {
							statement(st2);
						}
					}
					b.append("{\n").append(out.substring(from)).append('}');
					out.setLength(from);
				} else {
					throw new IllegalStateException("switch case " + c);
				}
				b.append(",\n");
			}
			if (!fallback && (st.getKind() != TypeKind.DECLARED)) {
				b.append("_ => unreachable!(),\n");
			}
			return b.append("})").toString();
		}
		throw new IllegalStateException("expression " + e.getKind() + ": " + e);
	}

	String arrayOf(List<? extends ExpressionTree> items, TypeMirror component) {
		StringJoiner j = new StringJoiner(", ", "Arr::of(vec![", "])");
		for (ExpressionTree x : items) {
			if (x instanceof NewArrayTree a && a.getType() == null && a.getInitializers() != null) {
				j.add(arrayOf(a.getInitializers(), ((ArrayType) component).getComponentType()));
			} else {
				j.add(coerced(x, component));
			}
		}
		return j.toString();
	}

	boolean reference(TypeMirror t) {
		if (t.getKind() == TypeKind.ARRAY) {
			return true;
		}
		if (t.getKind() != TypeKind.DECLARED) {
			return false;
		}
		Element e = ((DeclaredType) t).asElement();
		String n = e.getSimpleName().toString();
		return e.getKind() != ElementKind.ENUM && !n.equals("Out") && !n.equals("Settings") && !n.equals("String");
	}

	String field(String object, VariableElement el) {
		String name = el.getSimpleName().toString();
		if (el.getModifiers().contains(Modifier.STATIC)) {
			String q = qualify(el);
			if (!el.getModifiers().contains(Modifier.FINAL)) {
				return q + snake(name) + "()";
			}
			return el.asType().getKind() == TypeKind.ARRAY ? q + name + ".with(Arr::clone)" : q + name;
		}
		TypeElement holder = (TypeElement) el.getEnclosingElement();
		if (holder.getSimpleName().contentEquals("Settings")) {
			return (object == null ? "self" : object) + "." + snake(name);
		}
		return (object == null ? "self" : object) + "." + snake(name) + ".get()";
	}

	/** Writes {@code value} (already of the target's type) into a variable, field or array element. */
	String assign(ExpressionTree target, String value, boolean yields) {
		target = strip(target);
		if (target instanceof ArrayAccessTree a) {
			String array = raw(a.getExpression());
			String index = as(a.getIndex(), "i32");
			return "let a__ = " + array + "; let i__ = " + index + "; let v__ = " + value + "; a__.set(i__, v__.clone())" + (yields ? "; v__" : "");
		}
		Element el = elementOf(target);
		String name = el.getSimpleName().toString();
		if (el.getKind() == ElementKind.FIELD) {
			if (el.getModifiers().contains(Modifier.STATIC)) {
				return "let v__ = " + value + "; " + qualify(el) + "set_" + snake(name) + "(v__)" + (yields ? "; v__" : "");
			}
			String object = target instanceof MemberSelectTree m ? raw(m.getExpression()) : "self";
			return "let v__ = " + value + "; " + object + "." + snake(name) + ".set(v__.clone())" + (yields ? "; v__" : "");
		}
		return snake(name) + " = " + value + (yields ? "; " + snake(name) + ".clone()" : "");
	}

	String compound(CompoundAssignmentTree c, boolean yields) {
		ExpressionTree v = strip(c.getVariable());
		TypeMirror vt = typeOf(v), et = typeOf(strip(c.getExpression()));
		String t = isShift(c.getKind()) ? (vt.getKind() == TypeKind.LONG ? "i64" : "i32") : promoted(vt, et);
		String rhs = isShift(c.getKind()) ? as(c.getExpression(), "i32") : as(c.getExpression(), t);
		return update(v, current -> {
			String left = type(vt).equals(t) ? current : "((" + current + ") as " + t + ")";
			String op = binary(c.getKind(), left, rhs, t);
			return type(vt).equals(t) ? op : "((" + op + ") as " + type(vt) + ")";
		}, yields, false);
	}

	String step(UnaryTree u, boolean yields) {
		ExpressionTree v = strip(u.getExpression());
		String t = type(typeOf(v));
		boolean up = u.getKind() == Tree.Kind.PREFIX_INCREMENT || u.getKind() == Tree.Kind.POSTFIX_INCREMENT;
		boolean post = u.getKind() == Tree.Kind.POSTFIX_INCREMENT || u.getKind() == Tree.Kind.POSTFIX_DECREMENT;
		String one = t.startsWith("f") ? "1.0" + t : "1" + t;
		return update(v, current -> t.startsWith("f") ? "(" + current + (up ? " + " : " - ") + one + ")"
				: "(" + current + ").wrapping_" + (up ? "add(" : "sub(") + one + ")", yields, post);
	}

	/** Read, change, write - the target evaluated once; {@code post} yields the old value. */
	String update(ExpressionTree v, java.util.function.UnaryOperator<String> change, boolean yields, boolean post) {
		String result = post ? "o__" : "v__";
		if (v instanceof ArrayAccessTree a) {
			return "{ let a__ = " + raw(a.getExpression()) + "; let i__ = " + as(a.getIndex(), "i32") + "; let o__ = a__.get(i__); let v__ = "
					+ change.apply("o__") + "; a__.set(i__, v__)" + (yields ? "; " + result : ";") + " }";
		}
		Element el = elementOf(v);
		String name = el.getSimpleName().toString();
		if (el.getKind() == ElementKind.FIELD) {
			if (el.getModifiers().contains(Modifier.STATIC)) {
				throw new IllegalStateException("static update " + v);
			}
			String object = v instanceof MemberSelectTree m ? raw(m.getExpression()) : "self";
			return "{ let t__ = &" + object + "." + snake(name) + "; let o__ = t__.get(); let v__ = " + change.apply("o__") + "; t__.set(v__)"
					+ (yields ? "; " + result : ";") + " }";
		}
		String n = snake(name);
		return "{ let o__ = " + n + "; let v__ = " + change.apply("o__") + "; " + n + " = v__;" + (yields ? " " + result : "") + " }";
	}

	/** An expression used as a statement. */
	String effect(ExpressionTree e) {
		ExpressionTree s = strip(e);
		if (s instanceof AssignmentTree a) {
			return "{ " + assign(a.getVariable(), coerced(a.getExpression(), typeOf(a.getVariable())), false) + "; }";
		}
		if (s instanceof CompoundAssignmentTree c) {
			return compound(c, false);
		}
		if (s instanceof UnaryTree u) {
			return step(u, false);
		}
		if (s instanceof MethodInvocationTree m) {
			return "let _ = " + call(m);
		}
		throw new IllegalStateException("statement expression " + e);
	}

	List<String> arguments(ExecutableElement m, List<? extends ExpressionTree> args) {
		List<String> r = new ArrayList<>();
		List<? extends VariableElement> params = m.getParameters();
		for (int i = 0; i < args.size(); i++) {
			TypeMirror p = params.get(i).asType();
			ExpressionTree a = args.get(i);
			String code = coerced(a, primitive(p) ? p : null);
			if (p.getKind() == TypeKind.DECLARED && ((DeclaredType) p).asElement().getSimpleName().contentEquals("Out")
					&& strip(a) instanceof MethodInvocationTree) {
				code = "&" + code;
			}
			r.add(code);
		}
		return r;
	}

	String call(MethodInvocationTree m) {
		ExpressionTree select = m.getMethodSelect();
		ExecutableElement el = (ExecutableElement) elementOf(select);
		String name = el.getSimpleName().toString();
		TypeElement holder = (TypeElement) el.getEnclosingElement();
		String h = holder.getQualifiedName().toString();
		String object = select instanceof MemberSelectTree ms ? (el.getModifiers().contains(Modifier.STATIC) ? null : raw(ms.getExpression())) : null;
		// each argument into a local first, left to right as Java does
		List<String> args = arguments(el, m.getArguments());
		String joined = String.join(", ", args);
		if (h.equals("java.lang.Math")) {
			String p = el.getParameters().isEmpty() ? "" : type(el.getParameters().get(0).asType());
			return "math::" + snake(name) + "_" + p + "(" + joined + ")";
		}
		if (h.equals("java.lang.Float")) {
			return "(" + args.get(0) + ")." + (name.equals("isNaN") ? "is_nan" : "is_finite") + "()";
		}
		if (h.equals("java.lang.String")) {
			return "string::" + snake(name) + "(" + object + (joined.isEmpty() ? "" : ", " + joined) + ")";
		}
		if (h.startsWith("java.util.")) {
			return object + "." + snake(name) + "(" + joined + ")";
		}
		String simple = holder.getSimpleName().toString();
		if (name.equals("clone") || h.equals("java.lang.Object") && name.equals("clone")) {
			return object + ".deep_clone()";
		}
		if (simple.equals("Settings") && el.getParameters().isEmpty() && !name.equals("encode")) {
			return object + "." + snake(name);
		}
		String called = methodName(el);
		if (simple.equals("Array")) {
			return object + ".deep_clone()";
		}
		if (el.getModifiers().contains(Modifier.STATIC)) {
			// a nested class's static method lives in its impl block
			String in = holder.getNestingKind().isNested() ? holder.getSimpleName() + "::" : "";
			return qualify(el) + in + called + "(" + joined + ")";
		}
		if (object == null) {
			object = "self";
		}
		return object + "." + called + "(" + joined + ")";
	}
}

package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Effects;
import net.veloclient.velo.devbuild.rewind.studio.Model;
import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.BuildPlan;
import net.veloclient.velo.devbuild.rewind.studio.Cut;
import net.veloclient.velo.devbuild.rewind.studio.Ease;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Lamps;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.InOut;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.Transition;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** The right side: everything about what is picked. */
final class GuiInspector {

	private static final List<String> UNITS = List.of("All", "Line", "Word", "Letter");
	private static final List<String> ORDERS = List.of("Forward", "Backward", "Middle", "Random");

	private final StudioGui gui;
	private final Ui ui;
	private final Canvas c;
	private final Rows r;
	private final Map<String, Integer> tabs = new HashMap<>();
	private double x;
	private double y;
	private double w;
	private double h;
	private double top;
	private boolean wholeFilm = true;
	private final Map<String, Double> heights = new HashMap<>();

	GuiInspector(StudioGui gui) {
		this.gui = gui;
		ui = gui.ui;
		c = gui.c;
		r = new Rows(ui);
	}

	void draw(double x, double y, double w, double h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
		top = y;
		switch (gui.space) {
			case StudioGui.SCENE -> scene();
			case StudioGui.ANIMATE -> animate();
			case StudioGui.COLOR -> color();
			default -> {
				if (gui.cut != null) {
					cut(Studio.project.item(gui.cut));
				} else if (gui.items().size() > 1) {
					several();
				} else if (gui.item() != null) {
					item(gui.item());
				} else {
					project();
				}
			}
		}
	}

	// ---- frame ----

	private void header(String icon, int col, String name, Consumer<String> rename) {
		header(icon, col, name, "", rename);
	}

	/** {@code of}: whose name it is, so typing never lands on another one. */
	private void header(String icon, int col, String name, String of, Consumer<String> rename) {
		c.round(x + 9, top + 7, 21, 21, 5, Ui.alpha(col, 0.22));
		c.icon(icon, x + 19.5, top + 17.5, 12, col);
		if (rename == null) {
			c.text(c.fit(name, w - 48, 11, Canvas.Face.BOLD), x + 37, top + 17.5, 11, Canvas.Face.BOLD, Ui.TEXT);
		} else {
			String n = ui.field("insp name " + of, name, "Name", x + 33, top + 8, w - 43, 19, false);
			if (n != null && !n.isBlank()) {
				rename.accept(n.strip());
				ui.changed = true;
			}
		}
		top += 35;
	}

	private int tabs(String id, String... names) {
		int now = Math.min(names.length - 1, tabs.getOrDefault(id, 0));
		int k = ui.segments("insp " + id, List.of(names), now, x + 9, top, w - 18, 19);
		if (k >= 0) {
			tabs.put(id, k);
			now = k;
		}
		top += 25;
		return now;
	}

	/** Everything below scrolls. */
	private void body(String id, Runnable rows) {
		double left = y + h - top;
		double off = ui.scroll("insp " + id, x, top, w, left, heights.getOrDefault(id, 400.0));
		c.clip(x, top, w, left);
		r.at(x + 11, top - off + 2, w - 22, id);
		rows.run();
		heights.put(id, r.y - top + off + 24);
		c.unclip();
		ui.bars();
	}

	// ---- project ----

	private static final Map<String, int[]> SIZES = new LinkedHashMap<>();

	static {
		SIZES.put("16:9", new int[] {1920, 1080});
		SIZES.put("9:16", new int[] {1080, 1920});
		SIZES.put("1:1", new int[] {1080, 1080});
		SIZES.put("4:5", new int[] {1080, 1350});
		SIZES.put("4:3", new int[] {1440, 1080});
		SIZES.put("21:9", new int[] {2560, 1080});
	}

	private void project() {
		StudioProject p = Studio.project;
		header("settings", Ui.SOFT, "Project", null);
		body("project", () -> {
			r.head("Picture format");
			double each = (r.w - 10) / 3;
			int i = 0;
			for (var e : SIZES.entrySet()) {
				double bx = r.x + i % 3 * (each + 5);
				double by = r.y + i / 3 * 43;
				int[] s = e.getValue();
				boolean on = Math.abs(p.width / (double) p.height - s[0] / (double) s[1]) < 0.01;
				boolean over = ui.over(bx, by, each, 38);
				c.round(bx, by, each, 38, 5, on ? Ui.alpha(ui.accent, 0.2) : over ? Ui.HOVER : Ui.RAISED);
				if (on) {
					c.outline(bx, by, each, 38, 5, Ui.alpha(ui.accent, 0.8));
				}
				double k = 15 / Math.sqrt((double) s[0] * s[1]);
				c.outline(bx + each / 2 - s[0] * k / 2, by + 13 - s[1] * k / 2, s[0] * k, s[1] * k, 1.5, 1.2, on ? ui.accent : Ui.SOFT);
				c.middle(e.getKey(), bx + each / 2, by + 30.5, 8, Canvas.Face.TEXT, on ? Ui.TEXT : Ui.SOFT);
				if (ui.click("size " + e.getKey(), bx, by, each, 38)) {
					p.width = s[0];
					p.height = s[1];
					ui.changed = true;
				}
				i++;
			}
			r.gap(90);
			r.number("Width", p.width, 64, 7680, 2, "", v -> p.width = (int) Math.round(v / 2) * 2);
			r.number("Height", p.height, 64, 7680, 2, "", v -> p.height = (int) Math.round(v / 2) * 2);
			r.choice("Frames a second", String.valueOf(p.fps), List.of("24", "25", "30", "50", "60", "120"), v -> p.fps = Integer.parseInt(v));
			r.gap(6);
			c.text("Length", r.x, r.y + 8, 9, Ui.SOFT);
			c.right(GuiTimeline.label(p.length(), 0.01), r.x + r.w, r.y + 8, 9, Canvas.Face.MONO, Ui.TEXT);
			r.gap(26);
			r.head("Quick start");
			if (r.button("title", "Add a text", false, true)) {
				gui.dropAt(TypeStyle.designs().get(0), Studio.time, false, 1);
			}
			if (r.button("palette", "Color the whole film", false, true)) {
				gui.go(StudioGui.COLOR);
			}
			if (r.button("photo", "Make a thumbnail", false, true)) {
				GuiExport.open(gui).thumbnail();
			}
			r.gap(6);
			r.note("Click a clip in the timeline to change it. Right click works everywhere. F1 shows all shortcuts.");
		});
	}

	private void several() {
		List<Item> l = gui.items();
		header("layers", ui.accent, l.size() + " clips", null);
		body("several", () -> {
			int k = r.buttons("copy", "Duplicate", "trash", "Delete");
			if (k == 0) {
				gui.duplicate();
			} else if (k == 1) {
				gui.delete();
			}
			r.toggle("Muted", l.stream().allMatch(i -> i.muted), v -> l.forEach(i -> i.muted = v));
			r.toggle("Hidden", l.stream().allMatch(i -> i.hidden), v -> l.forEach(i -> i.hidden = v));
			// what all of them have
			Item first = l.get(0);
			Target.Of t = StudioGui.props(first);
			for (Item o : l) {
				if (o != first) {
					t.also.add(o.props);
				}
			}
			List<Param> common = new ArrayList<>();
			for (Param p : Items.params(first.kind)) {
				if (l.stream().allMatch(o -> Items.param(o.kind, p.id()) != null)) {
					common.add(p);
				}
			}
			if (!common.isEmpty()) {
				r.gap(4);
				r.all(t, common, "Place", "Sound");
			}
		});
	}

	// ---- one clip ----

	private void item(Item i) {
		header(GuiTimeline.icon(i.kind), GuiTimeline.color(i.kind), i.name, i.id, n -> i.name = n);
		String problem = Studio.problem(i);
		if (problem != null) {
			c.icon("alert", x + 17, top + 7, 10, Ui.BAD);
			c.text(c.fit(problem, w - 40, 8.5, Canvas.Face.TEXT), x + 27, top + 7, 8.5, Ui.BAD);
			top += 18;
		}
		switch (i.kind) {
			case TEXT -> {
				boolean subs = i.captions != null;
				switch (tabs("text", subs ? "Subtitles" : "Text", "Style", "In / Out")) {
					case 0 -> body("text " + i.id, () -> {
						if (subs) {
							GuiVoice.rows(r, ui, i);
						} else {
							write(i.id, i.text, i.props, i.name);
						}
						r.gap(4);
						time(i);
						r.gap(4);
						List<Param> l = Items.params(i.kind).stream().filter(p -> List.of("Place", "Look", subs ? "" : "Number").contains(p.group())).toList();
						r.all(StudioGui.props(i), l, "Place", "Number");
					});
					case 1 -> body("style", () -> style(StudioGui.props(i),
							Items.params(i.kind).stream().filter(p -> !List.of("Place", "Look", "Number", subs ? "" : "Spoken word").contains(p.group())).toList(), i.text));
					default -> body("moves", () -> moves(i));
				}
			}
			case REWIND -> {
				switch (tabs("rewind", "Clip", "Camera", "Cut-out", "Look")) {
					case 0 -> body("clip " + i.kind, () -> {
						time(i);
						r.gap(4);
						Target t = StudioGui.tracks(i);
						r.all(t, tracks("Playback", "World"), "Playback");
						if (r.group("Show", false, i.clip.hideNames || i.clip.hideParticles || i.clip.background != null, null)) {
							r.toggle("Hide name tags", i.clip.hideNames, v -> i.clip.hideNames = v);
							r.toggle("Hide particles", i.clip.hideParticles, v -> i.clip.hideParticles = v);
							r.choice("Background", i.clip.background == null ? "World" : i.clip.background, RewindEdits.BACKGROUNDS,
									v -> i.clip.background = v.equals("World") ? null : v);
						}
						r.all(StudioGui.props(i), Items.params(i.kind));
						r.all(t, tracks("Audio"));
					});
					case 1 -> body("camera", () -> camera(i));
					case 2 -> body("cut-out", () -> cutOut(i));
					default -> body("look", () -> look(StudioGui.look(i), i.look));
				}
			}
			case VIDEO, IMAGE, COLOR -> {
				switch (i.kind == Kind.VIDEO ? tabs("video", "Clip", "In / Out", "Look", "Voice") : tabs("visual", "Clip", "In / Out", "Look")) {
					case 0 -> body("clip " + i.kind, () -> {
						time(i);
						r.gap(4);
						layouts(i);
						double was = Items.sourceSpan(i, i.length);
						r.all(StudioGui.props(i), Items.params(i.kind), "Place", "Look", "Color", "Speed");
						follow(i, was);
					});
					case 1 -> body("moves", () -> moves(i));
					case 3 -> body("voice " + i.id, () -> GuiVoice.rows(gui, r, i));
					default -> body("look", () -> look(StudioGui.look(i), i.look));
				}
			}
			case LOOK -> body("look", () -> {
				time(i);
				r.gap(4);
				look(StudioGui.look(i), i.look);
			});
			case AUDIO -> body("clip " + i.kind, () -> {
				GuiVoice.rows(gui, r, i);
				r.gap(4);
				time(i);
				r.toggle("Muted", i.muted, v -> i.muted = v);
				r.gap(4);
				double was = Items.sourceSpan(i, i.length);
				r.all(StudioGui.props(i), Items.params(i.kind), "Sound", "Tone", "Speed");
				follow(i, was);
			});
		}
	}

	private void time(Item i) {
		StudioProject p = Studio.project;
		if (i.lane != 0) {
			r.number("Start", i.start, 0, 36000, 0.01, "s", v -> p.place(i, v, i.lane));
		}
		r.number("Length", i.length, 0.05, 36000, 0.01, "s", v -> p.trim(i, false, i.start + v));
	}

	/** Another speed keeps what is heard and seen, so the clip gets shorter or longer. */
	private void follow(Item i, double was) {
		if (i.sourceLength > 0 && !i.props.animated("speed") && Math.abs(Items.sourceSpan(i, i.length) - was) > 1e-6) {
			GuiVoice.length(i, was / Math.max(0.05, Items.speed(i, 0)));
		}
	}

	private static boolean glide;

	// Ready-made places for a picture over the film; "Glide" travels there from where it is now.
	private void layouts(Item i) {
		if (r.button("full", "Layout..", false, true)) {
			Target t = StudioGui.props(i);
			List<Ui.Entry> l = new ArrayList<>();
			Items.LAYOUTS.forEach((name, v) -> l.add(Ui.Entry.of("full", name, () -> {
				double now = t.now();
				v.forEach((id, value) -> {
					Param p = t.param(id);
					if (glide) {
						double was = t.get(p, now);
						t.put(id, now, was);
						t.put(id, now + 0.6, value);
					} else {
						t.set(p, value);
					}
				});
				ui.changed = true;
			})));
			ui.menu(r.x, r.y - 3, r.w, l);
		}
		r.toggle("Glide there", glide, v -> glide = v);
		r.gap(4);
	}

	private static List<Param> tracks(String... groups) {
		List<Param> l = new ArrayList<>();
		for (String g : groups) {
			for (RewindEdits.Property q : RewindEdits.PROPERTIES) {
				if (q.group().equals(g)) {
					l.add(Target.Tracks.of(q.id()));
				}
			}
		}
		return l;
	}

	// ---- text ----

	private void write(String id, TypeStyle s, Anim a, String name) {
		String t = ui.field("text " + id, s.text, "Your text", r.x, r.y, r.w, 58, true, true, 10);
		if (t != null) {
			s.text = t;
			ui.changed = true;
		}
		r.gap(63);
		if (r.button("timer", "Insert a moving value", false, true)) {
			List<Ui.Entry> l = new ArrayList<>();
			TypeStyle.VALUES.forEach((token, what) -> l.add(Ui.Entry.of(token.contains("project") || token.contains("frame") ? "video" : "timer", token, what, true, () -> {
				s.text = s.text.equals("Text") || s.text.isBlank() ? token : s.text + token;
				ui.changed = true;
			})));
			ui.menu(r.x, r.y - 3, r.w, l);
		}
		r.choice("Font", s.font, TypeRaster.fonts(), v -> s.font = v);
		r.toggle("Capital letters", s.upper, v -> s.upper = v);
		if (r.button("palette", "Design..", false, true)) {
			List<Ui.Entry> l = new ArrayList<>();
			String[] g = {""};
			for (TypeStyle.Design d : TypeStyle.designs()) {
				if (!d.group().equals(g[0])) {
					g[0] = d.group();
					l.add(Ui.Entry.head(g[0]));
				}
				l.add(Ui.Entry.of("spark", d.name(), () -> {
					TypeStyle.apply(d, s, a);
					ui.changed = true;
				}));
			}
			ui.menu(r.x, r.y - 3, r.w, l);
		}
	}

	private void style(Target t, List<Param> params, TypeStyle s) {
		r.choice("Constant movement", s.loop, TypeStyle.LOOPS, v -> s.loop = v);
		r.gap(2);
		r.all(t, params, "Spoken word", "Text", "Color", "Outline", "Glow");
	}

	// ---- coming and going ----

	private void moves(Item i) {
		boolean type = i.kind == Kind.TEXT;
		if (r.button("play", "Play it", false, true)) {
			Studio.seek(Math.max(0, i.start - 0.1));
			Studio.play(true);
			gui.stopAt = i.end() + 0.1;
		}
		move("Coming in", i.inAnim, type, n -> i.inAnim = n);
		r.gap(6);
		move("Going out", i.outAnim, type, n -> i.outAnim = n);
	}

	private void move(String title, InOut m, boolean type, Consumer<InOut> to) {
		r.head(title);
		List<String> names = new ArrayList<>(List.of("None"));
		names.addAll(Items.moves().keySet());
		if (!names.contains(m.name)) {
			names.add(m.name);
		}
		String path = r.path;
		r.path = path + title;
		r.choice("Animation", m.name, names, n -> {
			InOut v = n.equals("None") ? new InOut() : Items.moves().get(n);
			if (v != null) {
				v = v.copy();
				v.name = n;
				v.seconds = m.name.equals("None") ? v.seconds : m.seconds;
				to.accept(v);
			}
		});
		if (!m.none()) {
			r.number("Duration", m.seconds, 0.05, 10, 0.05, "s", v -> m.seconds = v);
			if (r.group("Fine tuning", false, false, null)) {
				Runnable own = () -> {
					if (Items.moves().containsKey(m.name)) {
						m.name = "Custom";
					}
				};
				if (type) {
					r.choice("Piece by piece", m.unit, UNITS, v -> {
						m.unit = v;
						own.run();
					});
					if (!m.unit.equals("All")) {
						r.choice("Order", m.order, ORDERS, v -> {
							m.order = v;
							own.run();
						});
						r.number("One after another", m.stagger, 0, 1, 0.01, "%", v -> m.stagger = v);
					}
					r.toggle("Hard steps", m.type, v -> {
						m.type = v;
						own.run();
					});
				}
				r.number("From the side", m.dx, -4, 4, 0.05, "", v -> {
					m.dx = v;
					own.run();
				});
				r.number("From below", m.dy, -4, 4, 0.05, "", v -> {
					m.dy = v;
					own.run();
				});
				r.number("Size", m.scale, 0, 8, 0.01, "x", v -> {
					m.scale = v;
					own.run();
				});
				r.number("Rotation", m.rot, -720, 720, 1, "°", v -> {
					m.rot = v;
					own.run();
				});
				r.number("Opacity", m.alpha, 0, 1, 0.01, "%", v -> {
					m.alpha = v;
					own.run();
				});
				r.number("Blur", m.blur, 0, 1, 0.01, "%", v -> {
					m.blur = v;
					own.run();
				});
				ease("Speed curve", m.ease, v -> {
					m.ease = v;
					own.run();
				});
			}
		}
		r.path = path;
	}

	private void ease(String label, String now, Consumer<String> to) {
		c.text(label, r.x, r.y + Rows.ROW / 2.0, 9, Ui.TEXT);
		double vx = r.x + r.w * 0.44;
		double vw = r.w * 0.56;
		boolean over = ui.over(vx, r.y + 2, vw, Rows.ROW - 4);
		c.round(vx, r.y + 2, vw, Rows.ROW - 4, 4, Ui.FIELD);
		c.outline(vx, r.y + 2, vw, Rows.ROW - 4, 4, over ? Ui.EDGE : Ui.LINE);
		Rows.curve(c, now, vx + 5, r.y + 5, 18, Rows.ROW - 10, ui.accent);
		c.text(c.fit(now.startsWith("cubic") || now.contains(",") ? "Custom" : now, vw - 34, 9, Canvas.Face.TEXT), vx + 29, r.y + Rows.ROW / 2.0, 9, Ui.SOFT);
		if (ui.click(r.path + label, vx, r.y + 2, vw, Rows.ROW - 4)) {
			Rows.easing(ui, vx - 60, r.y + Rows.ROW, now, Ease.NAMES, true, v -> {
				to.accept(v);
				ui.changed = true;
			});
		}
		r.gap(Rows.ROW);
	}

	// ---- cuts ----

	private void cut(Item i) {
		StudioProject p = Studio.project;
		Transition t = i.trans.look;
		header("transition", ui.accent, t.name, "cut " + gui.cut, n -> t.name = n);
		body("cut", () -> {
			r.number("Duration", i.trans.seconds, 0.1, 8, 0.05, "s", v -> {
				i.trans.seconds = v;
				p.layout();
			});
			int k = r.buttons("play", "Play", "link", "Every cut");
			if (k == 0) {
				gui.show(i);
			} else if (k == 1) {
				gui.everyCut(t, i.trans.seconds);
				Studio.say("Every cut has it now");
			}
			k = r.buttons("save", "Keep as mine", "trash", "Remove");
			if (k == 0) {
				Transition own = t.copy();
				own.group = "Mine";
				own.name = GuiLibrary.free(Transition.builtIn().containsKey(t.name) ? "My " + t.name.toLowerCase(java.util.Locale.ROOT) : t.name);
				p.transitions.add(own);
				t.name = own.name;
				t.group = "Mine";
				ui.changed = true;
				Studio.say("Now in the library under Mine");
			} else if (k == 1) {
				gui.setTransition(i, null);
				return;
			}
			r.gap(5);
			r.head("How far it is");
			double at = Math.max(0, Math.min(1, (Studio.time - i.start) / Math.max(0.01, i.trans.seconds)));
			double to = ui.slide("cut at", at, r.x, r.y + 6, r.w);
			if (!Double.isNaN(to)) {
				Studio.play(false);
				Studio.seek(i.start + Math.min(0.999, to) * i.trans.seconds);
			}
			r.gap(18);
			r.note("Every value can move from 0 to 100 %: set a keyframe with the diamond, move the slider, change the value.");
			r.all(StudioGui.cut(i, p), Transition.PARAMS, "Mix", "Outgoing", "Incoming");
		});
	}

	// ---- colour ----

	private void color() {
		Item i = gui.item();
		if (i == null || !i.kind.onMain() && i.kind != Kind.LOOK) {
			StudioProject.Shot s = Studio.project.shot(Studio.time);
			i = s == null ? null : s.mix() > 0.5 && s.b() != null ? s.b() : s.a();
		}
		header("palette", ui.accent, "Color and filters", null);
		boolean picked = gui.item() != null && gui.item() == i;
		int k = ui.segments("color where", List.of("Whole film", "This clip"), picked ? 1 : 0, x + 9, top, w - 18, 19);
		top += 25;
		if (k == 0) {
			gui.select(null);
			picked = false;
		} else if (k == 1 && i != null) {
			gui.select(i);
			picked = true;
		}
		if (picked) {
			c.text(c.fit(i.name, w - 24, 8.5, Canvas.Face.TEXT), x + 12, top + 4, 8.5, Ui.DIM);
			top += 13;
		}
		Item at = picked ? i : null;
		body(at == null ? "color film" : "color clip", () -> {
			if (at == null) {
				look(StudioGui.look(Studio.project), Studio.project.look);
			} else {
				look(StudioGui.look(at), at.look);
			}
		});
	}

	private void look(Target t, Anim a) {
		int k = r.buttons("save", "Keep as mine", "undo", "Reset");
		if (k == 0) {
			Map<String, Double> v = new LinkedHashMap<>();
			for (Param p : Look.PARAMS) {
				double n = t.get(p, t.now());
				if (Math.abs(n - p.def()) > 1e-6) {
					v.put(p.id(), n);
				}
			}
			String name = "My look";
			for (int n = 2; Studio.project.looks.containsKey(name); n++) {
				name = "My look " + n;
			}
			Studio.project.looks.put(name, v);
			ui.changed = true;
			Studio.say("\"" + name + "\" is in the library now");
		} else if (k == 1) {
			a.base.clear();
			a.keys.clear();
			ui.changed = true;
		}
		List<String> open = new ArrayList<>();
		for (Param p : Look.PARAMS) {
			if (!open.contains(p.group()) && open.size() < 3) {
				open.add(p.group());
			}
		}
		r.all(t, Look.PARAMS, open.toArray(new String[0]));
	}

	// ---- scene ----

	private void scene() {
		Item i = gui.sceneItem();
		if (i == null) {
			header("cube", Ui.SOFT, "Scene", null);
			return;
		}
		Scene.Thing t = gui.picked();
		if (t == null) {
			header("camera", ui.accent, "Camera", null);
			body("camera", () -> camera(i));
			return;
		}
		int col = GuiLibrary.color(t);
		if (t instanceof Scene.Build b) {
			header("cube", col, t.name, t.id, n -> t.name = n);
			body("build", () -> build(b, i));
		} else if (t instanceof Scene.Type3D b) {
			header("title", col, t.name, t.id, n -> t.name = n);
			switch (tabs("type3d", "Text", "Style", "In / Out")) {
				case 0 -> body("3d " + t.id, () -> {
					write(t.id, b.text, b.props, t.name);
					r.gap(4);
					r.all(StudioGui.thing(t, i), t.params().stream().filter(p -> List.of("Place", "3D", "Light", "Number", "Look").contains(p.group())).toList(), "Place", "3D", "Light");
					when(t);
				});
				case 1 -> body("3d style", () -> style(StudioGui.thing(t, i),
						t.params().stream().filter(p -> !List.of("Place", "3D", "Light", "Number", "Look").contains(p.group())).toList(), b.text));
				default -> body("3d moves", () -> {
					if (t.to <= 0) {
						r.note("It goes out at its end - set \"Until\" under Text.");
					}
					move("Coming in", b.inAnim, true, n -> b.inAnim = n);
					r.gap(6);
					move("Going out", b.outAnim, true, n -> b.outAnim = n);
				});
			}
		} else if (t instanceof Scene.Actor a) {
			header("person", col, t.name, t.id, n -> t.name = n);
			body("actor", () -> {
				if (r.button("person", "Pose and animate", true, true)) {
					gui.go(StudioGui.ANIMATE);
				}
				r.gap(3);
				actor(a, i);
			});
		} else if (t instanceof Scene.Model m) {
			header("model", col, t.name, t.id, n -> t.name = n);
			body("model " + t.id, () -> model(m, i));
		} else if (t instanceof Scene.Fx f) {
			header("fx", col, t.name, t.id, n -> t.name = n);
			body("fx " + t.id, () -> effect(f, i));
		} else {
			header("light", col, t.name, t.id, n -> t.name = n);
			body("light", () -> light((Scene.Light) t, i));
		}
	}

	private void model(Scene.Model m, Item i) {
		Model now = StudioModels.model(m.file);
		r.pick("File", m.file == null ? "Choose" : Path.of(m.file).getFileName().toString(), () -> StudioWorld.pick("3D model (.glb .gltf .bbmodel .obj)", false, f -> {
			m.file = f.get(0).toAbsolutePath().toString();
			ui.changed = true;
		}));
		String say = StudioModels.message(m.file);
		if (say != null) {
			r.note(say);
		}
		if (now != null && !now.clips.isEmpty()) {
			List<String> clips = new ArrayList<>(List.of("None"));
			now.clips.forEach(k -> clips.add(k.name));
			r.choice("Animation", m.clip == null ? "None" : m.clip, clips, n -> m.clip = n.equals("None") ? null : n);
			if (now.clips.size() > 1 || m.clip2 != null) {
				r.choice("Second one", m.clip2 == null ? "None" : m.clip2, clips, n -> m.clip2 = n.equals("None") ? null : n);
			}
		}
		follow(m);
		boolean moves = now != null && !now.clips.isEmpty();
		r.all(StudioGui.thing(m, i), m.params().stream().filter(p -> (moves || !p.group().equals("Animation")) && (m.clip2 != null || !p.id().equals("mix"))).toList(), "Place", "Animation", "Look");
		when(m);
		if (now != null) {
			double[] size = StudioModels.size(now);
			double k = StudioPlace.value(m, "scale", Studio.sceneTime());
			r.note(String.format(java.util.Locale.ROOT, "%.1f x %.1f x %.1f blocks, %,d faces", size[0] * k, size[1] * k, size[2] * k, now.faces));
		}
	}

	private void effect(Scene.Fx f, Item i) {
		Scene s = gui.scene(false);
		Scene.Thing whole = f.part ? StudioPlace.thing(f) : null;
		if (whole != null) {
			if (r.button("fx", "Back to " + whole.name, false, true)) {
				gui.thing = whole.id;
			}
		} else {
			r.choice("Preset", f.preset == null ? "Choose" : f.preset, Effects.presets().stream().map(Effects.Preset::name).toList(), n -> {
				StudioEffects.apply(gui.scene(true), f, Effects.preset(n));
				StudioEffects.land(gui.scene(true), f, Studio.sceneTime());
			});
			follow(f);
		}
		List<Param> shown = Effects.shown(f.params(), f.props, Studio.sceneTime(), f.follow != null && whole == null);
		r.all(StudioGui.thing(f, i), shown.stream().filter(p -> !p.group().equals("Light")).toList(), "Particles", "Look");
		if (Math.round(StudioPlace.value(f, "sprite", Studio.sceneTime())) == Effects.PICTURE) {
			r.pick("Picture", f.file == null ? "Choose" : Path.of(f.file).getFileName().toString(), () -> StudioWorld.pick("Picture", false, l -> {
				f.file = l.get(0).toString();
				ui.changed = true;
			}));
			if (StudioPictures.failed(f.file)) {
				r.note("This picture can't be read.");
			}
		}
		r.all(StudioGui.thing(f, i), shown.stream().filter(p -> p.group().equals("Light")).toList(), "Light");
		if (whole == null) {
			if (r.group("Layers", true, false, null)) {
				for (Scene.Fx p : s.parts(f)) {
					r.pick(p.name, p.hidden ? "Hidden" : "Change", () -> gui.thing = p.id);
				}
				if (r.buttons("plus", "Add a layer") == 0) {
					List<Ui.Entry> l = new ArrayList<>();
					for (Effects.Preset p : Effects.presets()) {
						l.add(Ui.Entry.of("fx", p.name(), () -> {
							gui.thing = StudioEffects.layer(gui.scene(true), f, p.layers().get(0)).id;
							ui.changed = true;
						}));
					}
					ui.menu(ui.mx, ui.my, l);
				}
			}
			when(f);
		}
	}

	private void light(Scene.Light l, Item i) {
		List<String> names = Lamps.presets().stream().map(Lamps.Preset::name).toList();
		r.choice("Preset", "Choose", names, n -> Lamps.apply(Lamps.preset(n), l.props));
		follow(l);
		List<Param> shown = Lamps.shown(l.params(), l.props, Studio.sceneTime());
		r.all(StudioGui.thing(l, i), shown.stream().filter(p -> !p.group().equals("Pattern")).toList(), "Light", "Shape");
		List<Param> pattern = shown.stream().filter(p -> p.group().equals("Pattern")).toList();
		if (!pattern.isEmpty()) {
			r.all(StudioGui.thing(l, i), pattern, "Pattern");
			if (Math.round(StudioPlace.value(l, "pattern", Studio.sceneTime())) == 1) {
				picture(l);
			}
		} else if (Math.round(StudioPlace.value(l, "kind", Studio.sceneTime())) == Lamps.AREA) {
			picture(l);
			if (l.file != null && r.buttons("x", "Remove picture") == 0) {
				l.file = null;
				ui.changed = true;
			}
		}
		when(l);
		long on = gui.scene(false).lights.stream().filter(x -> x.there(Studio.sceneTime())).count();
		if (on > StudioPass.LIGHTS) {
			r.note(on + " lights are on. The " + StudioPass.LIGHTS + " closest ones are shown.");
		}
	}

	private void picture(Scene.Light l) {
		r.pick("Picture", l.file == null ? "Choose" : Path.of(l.file).getFileName().toString(), () -> StudioWorld.pick("Picture", false, f -> {
			l.file = f.get(0).toString();
			ui.changed = true;
		}));
		if (StudioPictures.failed(l.file)) {
			r.note("This picture can't be read.");
		}
	}

	/** Who it goes along with. */
	private void follow(Scene.Thing t) {
		String now = "Nobody";
		if (StudioPlace.CAMERA.equals(t.follow)) {
			now = "Camera";
		} else if (t.follow != null) {
			Scene.Thing o = StudioPlace.thing(t);
			now = o != null && !(o instanceof Scene.Actor) ? o.name : "Gone";
			Scene.Actor a = gui.scene(false).actors.get(t.follow);
			try {
				var e = o != null ? null : StudioWorld.find(UUID.fromString(t.follow));
				now = a != null ? a.name : e != null ? StudioWorld.name(e) : now;
			} catch (IllegalArgumentException e) {
				t.follow = null;
			}
		}
		r.pick("Goes along with", now, () -> {
			List<Ui.Entry> l = new ArrayList<>();
			l.add(Ui.Entry.pick("Nobody", t.follow == null, () -> follow(t, null)));
			l.add(Ui.Entry.pick("Camera", StudioPlace.CAMERA.equals(t.follow), () -> follow(t, StudioPlace.CAMERA)));
			List<Scene.Thing> things = gui.scene(false).things().stream().filter(o -> !(o instanceof Scene.Actor) && !(o instanceof Scene.Fx f && f.part) && !StudioPlace.goesWith(o, t)).toList();
			if (!things.isEmpty()) {
				l.add(Ui.Entry.gap());
				for (Scene.Thing o : things) {
					l.add(Ui.Entry.pick(o.name, o.id.equals(t.follow), () -> follow(t, o.id)));
				}
			}
			l.add(Ui.Entry.gap());
			for (Object[] p : gui.library.near(24)) {
				l.add(Ui.Entry.pick((String) p[0], p[2].equals(t.follow), () -> follow(t, (String) p[2])));
			}
			ui.menu(ui.mx - 60, ui.my + 8, l);
		});
	}

	private void follow(Scene.Thing t, String who) {
		StudioPlace.follow(t, who, Studio.sceneTime());
		ui.changed = true;
	}

	private void actor(Scene.Actor a, Item i) {
		if (a.extra() && a.type.equals("minecraft:player")) {
			r.name("Skin of", a.skin == null ? "" : a.skin, v -> a.skin = v.isBlank() ? null : v.strip());
		}
		if (a.extra()) {
			extra(a);
		}
		r.all(StudioGui.thing(a, i), a.params(), "Place", "Pose");
		when(a);
	}

	private static int crowd = 6;

	private void extra(Scene.Actor a) {
		if (r.group("Holds and wears", false, !a.gear.isEmpty(), a.gear::clear)) {
			for (var s : Scene.SLOTS.entrySet()) {
				String now = a.gear.get(s.getKey());
				r.pick(s.getValue(), now == null ? "Nothing" : GuiLibrary.pretty(now), () -> ui.open(new Picker("Search an item", StudioScene.items(), ui, ui.mx - 150, ui.my + 8) {
					@Override
					void first(String typed, List<String> to) {
						if (typed.isEmpty()) {
							to.add("");
						}
					}

					@Override
					String label(String id) {
						return id.isEmpty() ? "Nothing" : super.label(id);
					}

					@Override
					void chosen(String id) {
						if (id.isEmpty()) {
							a.gear.remove(s.getKey());
						} else {
							a.gear.put(s.getKey(), id);
						}
						ui.changed = true;
					}
				}));
			}
		}
		if (!a.type.equals("minecraft:player")) {
			r.toggle("Baby", a.baby, v -> a.baby = v);
		}
		if (r.group("Crowd", false, false, null)) {
			r.number("How many more", crowd, 1, 60, 1, "", v -> crowd = (int) Math.round(v));
			if (r.button("copy", "Add them around", false, true)) {
				// rings around the first, everybody turned a little differently
				Scene scene = gui.scene(true);
				java.util.Random random = new java.util.Random();
				for (int k = 1; k <= crowd; k++) {
					double angle = k * 2.399963;
					double far = 1.5 * Math.sqrt(k);
					Scene.Thing n = scene.copy(a, Math.cos(angle) * far, Math.sin(angle) * far);
					n.name = a.name + " " + (k + 1);
					n.props.base.merge("yaw", (double) (random.nextInt(50) - 25), Double::sum);
				}
				ui.changed = true;
			}
		}
	}

	private void when(Scene.Thing t) {
		if (r.group("When it is there", false, t.from > 0 || t.to > 0, () -> {
			t.from = 0;
			t.to = 0;
		})) {
			r.number("From", t.from, 0, 36000, 0.05, "s", v -> t.from = v);
			r.number("Until (0 = always)", t.to, 0, 36000, 0.05, "s", v -> t.to = v);
			int k = r.buttons("start", "Comes now", "finish", "Goes now");
			if (k == 0) {
				t.from = Studio.sceneTime();
				ui.changed = true;
			} else if (k == 1) {
				t.to = Studio.sceneTime();
				ui.changed = true;
			}
		}
	}

	private void build(Scene.Build b, Item i) {
		double now = Studio.sceneTime();
		String state = StudioScene.state(b);
		if (state != null) {
			r.note(state);
		}
		int k = r.buttons("play", "Build up", "undo", "Take down");
		if (k >= 0) {
			double secs = buildSeconds;
			b.props.key("progress", now, k == 0 ? 0 : 1, "Linear");
			b.props.key("progress", now + secs, k == 0 ? 1 : 0, "Linear");
			ui.changed = true;
		}
		r.number("Takes", buildSeconds, 0.2, 60, 0.1, "s", v -> buildSeconds = v);
		r.gap(3);
		r.head("How the blocks come");
		r.choice("Order", b.way.order, BuildPlan.ORDERS, v -> b.way.order = v);
		r.choice("Movement", b.way.move, BuildPlan.MOVES, v -> b.way.move = v);
		ease("Speed curve", b.way.ease, v -> b.way.ease = v);
		r.toggle("Backwards", b.way.reverse, v -> b.way.reverse = v);
		r.number("Variation", b.way.seed, 1, 99, 1, "", v -> b.way.seed = (int) Math.round(v));
		r.toggle("Block sounds", b.way.sound, v -> b.way.sound = v);
		r.toggle("Clear the space first", b.way.clear, v -> b.way.clear = v);
		r.choice("Turned", b.turn * 90 + "°", List.of("0°", "90°", "180°", "270°"), v -> b.turn = Integer.parseInt(v.replace("°", "")) / 90);
		r.all(StudioGui.thing(b, i), b.params(), "Place", "Animation");
		when(b);
	}

	private static double buildSeconds = 5;

	// ---- cut-out ----

	private void cutOut(Item i) {
		Cut cut = i.cut;
		r.toggle("Cut out", cut != null && cut.on, v -> {
			if (i.cut == null) {
				i.cut = Cut.fresh();
				i.clip.hideNames = true;
			}
			i.cut.on = v;
		});
		if (cut == null || !cut.on) {
			r.note("Lifts players off the world: another background, an outline, a glow or a shadow. Texts and pictures can go behind them with \"Behind the players\".");
			return;
		}
		r.choice("Who", Cut.STAY.get(cut.stay), Cut.STAY, v -> cut.stay = Cut.STAY.indexOf(v));
		if (cut.stay == Cut.CHOSEN) {
			if (StudioWorld.here()) {
				for (var e : StudioWorld.entities()) {
					if (StudioWorld.living(e)) {
						String id = StudioWorld.uuid(e).toString();
						r.toggle(StudioWorld.name(e), cut.who.contains(id), v -> {
							if (v) {
								cut.who.add(id);
							} else {
								cut.who.remove(id);
							}
						});
					}
				}
			}
			r.gap(4);
		}
		r.choice("Behind them", Cut.BACKS.get(cut.back), Cut.BACKS, v -> {
			cut.back = Cut.BACKS.indexOf(v);
			if (cut.back == Cut.MEDIA && cut.media == null) {
				background(i);
			}
		});
		r.toggle("Hide name tags", i.clip.hideNames, v -> i.clip.hideNames = v);
		r.toggle("Hide particles", i.clip.hideParticles, v -> i.clip.hideParticles = v);
		if (cut.stay == Cut.SKY && cut.back != Cut.WORLD) {
			r.note("Only the sky is replaced.");
		}
		if (cut.back == Cut.CLEAR) {
			r.note("Thumbnails are saved with a see-through background. Videos can't be: use a green screen there.");
		}
		if (cut.back == Cut.MEDIA && r.button("image", cut.media == null ? "Choose a file.." : cut.media.name, cut.media == null, true)) {
			background(i);
		}
		r.gap(4);
		Target t = StudioGui.cutOut(i);
		r.outlines(cut, t);
		List<Param> l = Cut.PARAMS.stream().filter(p -> switch (p.group()) {
			case "Color" -> cut.back == Cut.COLOR;
			case "Background" -> cut.back != Cut.GREEN && cut.back != Cut.BLUE && cut.back != Cut.CLEAR;
			default -> true;
		}).toList();
		r.all(t, l, "Color", "Outline");
		if (cut.back == Cut.MEDIA && cut.media != null) {
			r.head("Placing the background");
			r.all(StudioGui.props(cut.media), Items.params(cut.media.kind).stream()
					.filter(p -> List.of("Place", "Look").contains(p.group()) && !p.id().equals("behind") && !p.id().equals("blend")).toList());
		}
	}

	private void background(Item i) {
		String id = i.id;
		StudioGui.pickFiles(files -> {
			Item to = Studio.project == null ? null : Studio.project.item(id);
			if (to != null && to.cut != null && !files.isEmpty()) {
				Studio.background(to, files.get(0));
			}
		});
	}

	// ---- camera ----

	private void camera(Item i) {
		RewindEdits.Clip clip = i.clip;
		String view = StudioCamera.view(clip);
		r.choice("View", view, StudioCamera.VIEWS, v -> clip.view = v);
		boolean path = view.startsWith("Path");
		if (!path || view.contains("looking")) {
			Map<String, String> who = new LinkedHashMap<>();
			who.put("Who recorded", null);
			String now = "Who recorded";
			if (StudioWorld.here()) {
				for (var e : StudioWorld.entities()) {
					if (StudioWorld.living(e)) {
						String n = StudioWorld.name(e);
						while (who.containsKey(n)) {
							n += " '";
						}
						who.put(n, StudioWorld.uuid(e).toString());
						if (StudioWorld.uuid(e).toString().equals(clip.viewOf)) {
							now = n;
						}
					}
				}
			}
			if (clip.viewOf != null && now.equals("Who recorded")) {
				now = "Somebody else";
			}
			r.choice(path ? "Looks at" : "Goes with", now, new ArrayList<>(who.keySet()), v -> clip.viewOf = who.get(v));
		}
		if (path) {
			int keys = clip.track("cam_x").keys.size();
			r.gap(3);
			if (r.button("key_on", keys == 0 ? "First camera point here" : "Camera point here", true, StudioWorld.here())) {
				gui.preview.cameraKey();
			}
			r.note(keys == 0 ? "Hold the right mouse button in the preview to fly (W A S D), then set points at different times. The camera travels between them."
					: keys + (keys == 1 ? " point. Move the playhead, fly on and set the next one." : " points. Fly with the right mouse button; the points are in the timeline."));
			if (keys > 0) {
				int k = r.buttons("trash", "Clear path", "curve", "Smooth");
				if (k == 0) {
					for (String id : GuiPreview.CAM) {
						clip.tracks.remove(id);
					}
					ui.changed = true;
				} else if (k == 1) {
					for (String id : GuiPreview.CAM) {
						RewindEdits.Track t = clip.tracks.get(id);
						if (t != null) {
							t.keys.values().forEach(q -> q.interp = "Smooth");
						}
					}
					ui.changed = true;
				}
			}
		}
		r.gap(3);
		Target t = StudioGui.tracks(i);
		List<Param> l = new ArrayList<>(path ? tracks("Camera") : tracks("View"));
		if (!path) {
			tracks("Camera").stream().filter(p -> List.of("cam_roll", "fov", "cam_shake", "cam_shake_speed").contains(p.id())).forEach(l::add);
		}
		r.all(t, l, path ? "Camera" : "View");
		r.all(t, tracks("World"));
	}

	// ---- animate ----

	private void animate() {
		Item i = gui.sceneItem();
		if (i == null || !(gui.picked() instanceof Scene.Actor a)) {
			header("person", Ui.SOFT, "Animate", null);
			body("animate none", () -> r.note("Click a player or mob in the preview or in the list. Then pull its limbs at the round points, or use a pose from the left."));
			return;
		}
		header("person", GuiLibrary.color(a), a.name, a.id, n -> a.name = n);
		switch (tabs("animate", "Pose", "Body")) {
			case 0 -> body("pose", () -> pose(a, i));
			default -> body("actor", () -> actor(a, i));
		}
	}

	private static Map<String, Double> copiedPose;

	private void pose(Scene.Actor a, Item i) {
		Set<String> parts = StudioScene.parts(a);
		if (parts.isEmpty()) {
			r.note("It isn't in the picture right now. Move the playhead to where it is there.");
		}
		Target t = StudioGui.pose(a, i);
		double now = Studio.sceneTime();
		int k = r.buttons("mirror", "Mirror", "undo", "Reset");
		if (k == 0) {
			mirror(a, t, parts);
			ui.changed = true;
		} else if (k == 1) {
			a.pose.base.clear();
			a.pose.keys.clear();
			ui.changed = true;
		}
		k = r.buttons("copy", "Copy pose", "save", "Paste");
		if (k == 0) {
			copiedPose = new LinkedHashMap<>();
			for (String id : ids(a.pose)) {
				copiedPose.put(id, a.pose.get(id, now, def(id)));
			}
			Studio.say("Pose copied");
		} else if (k == 1 && copiedPose != null) {
			Poses.fit(copiedPose, parts).forEach((id, v) -> t.set(Poses.param(id), v));
			ui.changed = true;
		}
		if (r.button("key_on", "Keyframe the whole pose", false, !ids(a.pose).isEmpty())) {
			for (String id : ids(a.pose)) {
				a.pose.key(id, now, a.pose.get(id, now, def(id)), null);
			}
			ui.changed = true;
		}
		r.gap(4);
		Map<String, Param> m = new HashMap<>();
		a.params().forEach(p -> m.put(p.id(), p));
		Target body = StudioGui.thing(a, i);
		for (String id : List.of("pose", "still", "safe")) {
			r.param(body, m.get(id));
		}
		r.gap(6);
		r.head("Limbs");
		for (String part : parts) {
			boolean on = part.equals(gui.part);
			boolean touched = false;
			for (String ax : Poses.AXES) {
				touched |= a.pose.has(part + "." + ax);
			}
			boolean over = ui.over(r.x - 4, r.y, r.w + 8, 20);
			if (c.visible(r.x, r.y, r.w, 20)) {
				c.round(r.x - 4, r.y, r.w + 8, 20, 4, on ? Ui.alpha(ui.accent, 0.2) : over ? Ui.HOVER : 0);
				c.icon(on ? "down" : "next", r.x + 5, r.y + 10, 7.5, Ui.DIM);
				c.text(Poses.label(part), r.x + 14, r.y + 10, 9, touched ? Ui.TEXT : Ui.SOFT);
				if (touched && ui.icon("limb reset " + part, "undo", r.x + r.w - 14, r.y + 3, 14, false, true, "Back to its own movement")) {
					for (String ax : Poses.AXES) {
						t.clear(part + "." + ax);
					}
					ui.changed = true;
				}
				if (ui.click("limb " + part, r.x - 4, r.y, r.w - 14, 20)) {
					gui.part = on ? null : part;
				}
			}
			r.gap(21);
			if (on) {
				for (String ax : Poses.AXES) {
					if (ax.equals("bend") && !StudioScene.bends(a, part)) {
						continue;
					}
					r.param(t, Poses.param(part + "." + ax));
				}
				r.gap(5);
			}
		}
	}

	static double def(String id) {
		Param p = Poses.param(id);
		return p == null ? 0 : p.def();
	}

	static Set<String> ids(Anim a) {
		Set<String> s = new java.util.TreeSet<>(a.base.keySet());
		s.addAll(a.keys.keySet());
		return s;
	}

	/** Left becomes right and the other way round. */
	private void mirror(Scene.Actor a, Target t, Set<String> parts) {
		double now = Studio.sceneTime();
		Map<String, Double> v = new LinkedHashMap<>();
		for (String id : ids(a.pose)) {
			v.put(id, a.pose.get(id, now, def(id)));
		}
		Map<String, Double> to = new LinkedHashMap<>();
		v.forEach((id, n) -> {
			String other = id.contains("left") ? id.replace("left", "right") : id.contains("right") ? id.replace("right", "left") : id;
			boolean turned = id.endsWith(".ry") || id.endsWith(".rz") || id.endsWith(".px");
			to.put(other, turned ? -n : n);
			to.putIfAbsent(id, def(id));
		});
		to.forEach((id, n) -> {
			if (parts.contains(id.substring(0, id.lastIndexOf('.')))) {
				t.set(Poses.param(id), n);
			}
		});
	}
}

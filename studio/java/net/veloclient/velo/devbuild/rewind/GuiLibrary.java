package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Effects;
import net.veloclient.velo.devbuild.rewind.studio.ModelFiles;
import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Lamps;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.Swatch;
import net.veloclient.velo.devbuild.rewind.studio.Transition;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** The left side: what can be put into the film, or who is in the scene. */
final class GuiLibrary {

	private static final String[] ICONS = {"folder", "title", "transition", "wand", "music", "mic"};
	private static final String[] NAMES = {"Media", "Text", "Transitions", "Effects", "Sound", "Voice"};

	private final StudioGui gui;
	private final Ui ui;
	private final Canvas c;
	private final Rows rows;
	private static int tab;
	private static int kind;
	private static int poseTab;
	private String search = "";
	private double x;
	private double y;
	private double w;
	private double h;

	/** A file that can be used. */
	record Media(Path file, Kind kind, long time, String from) {
		String name() {
			String n = file.getFileName().toString();
			int dot = n.lastIndexOf('.');
			return dot > 0 ? n.substring(0, dot) : n;
		}
	}

	private static volatile List<Media> media = List.of();
	private static long scanned;
	private static volatile boolean scanning;
	/** Files brought in by hand. */
	private static final Set<Path> OWN = new LinkedHashSet<>();

	GuiLibrary(StudioGui gui) {
		this.gui = gui;
		ui = gui.ui;
		c = gui.c;
		rows = new Rows(ui);
	}

	void remember(Path f) {
		synchronized (OWN) {
			OWN.add(f);
		}
		scanned = 0;
	}

	static void rescan() {
		scanned = 0;
	}

	/** Looks through the folders now and then, next to the game. */
	static List<Media> media() {
		long now = System.currentTimeMillis();
		if (now - scanned > 6000 && !scanning) {
			scanned = now;
			scanning = true;
			Thread t = new Thread(() -> {
				try {
					List<Media> l = new ArrayList<>();
					Path root = Studio.folder();
					look(root, "Recordings", 0, l);
					look(root.resolve("exports"), "Exports", 0, l);
					look(root.resolve("clips"), "Clips", 0, l);
					look(root.resolve("thumbnails"), "Thumbnails", 0, l);
					look(root.resolve("voice").resolve("lines"), "Voice", 0, l);
					look(root.resolveSibling("screenshots"), "Screenshots", 1, l);
					synchronized (OWN) {
						for (Path p : OWN) {
							one(p, "Imported", l);
						}
					}
					l.sort(Comparator.comparingLong(Media::time).reversed());
					media = List.copyOf(l);
				} catch (Exception e) {
					Studio.LOG.debug("Couldn't look for media", e);
				} finally {
					scanning = false;
				}
			}, "velo-studio-media");
			t.setDaemon(true);
			t.start();
		}
		return media;
	}

	private static void one(Path p, String from, List<Media> to) {
		try {
			Kind k = Studio.kindOf(p);
			if (k != null && Files.isRegularFile(p)) {
				to.add(new Media(p, k, Files.getLastModifiedTime(p).toMillis(), from));
			}
		} catch (Exception e) {
			Studio.LOG.debug("Couldn't read {}", p, e);
		}
	}

	private static void look(Path dir, String from, int deep, List<Media> to) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> s = Files.list(dir)) {
			for (Path p : s.toList()) {
				if (Files.isDirectory(p)) {
					if (deep > 0) {
						look(p, from, deep - 1, to);
					}
				} else {
					one(p, from, to);
				}
			}
		} catch (Exception e) {
			Studio.LOG.debug("Couldn't list {}", dir, e);
		}
	}

	void draw(double x, double y, double w, double h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
		switch (gui.space) {
			case StudioGui.SCENE -> scene();
			case StudioGui.ANIMATE -> animate();
			case StudioGui.COLOR -> {
				c.text("Looks", x + 10, y + 15, 10.5, Canvas.Face.BOLD, Ui.TEXT);
				looks(y + 28, h - 28, true);
			}
			default -> edit();
		}
	}

	private void edit() {
		double each = (w - 6) / 6;
		for (int i = 0; i < 6; i++) {
			double tx = x + 3 + i * each;
			boolean on = tab == i;
			boolean over = ui.over(tx, y + 4, each, 32);
			double k = ui.soft("lib " + i, on);
			if (k > 0.01 || over) {
				c.round(tx + 1, y + 4, each - 2, 32, 6, Ui.mix(over ? 0x14FFFFFF : 0x00FFFFFF, 0x22FFFFFF, k));
			}
			int col = on ? ui.accent : over ? Ui.TEXT : Ui.SOFT;
			c.icon(ICONS[i], tx + each / 2, y + 14.5, 12, col);
			c.middle(NAMES[i], tx + each / 2, y + 28.5, i == 2 ? 6 : 7.2, Canvas.Face.TEXT, on ? Ui.TEXT : Ui.SOFT);
			if (ui.click("lib " + i, tx, y + 4, each, 32)) {
				tab = i;
				search = "";
			}
		}
		double top = y + 41;
		double left = h - 41;
		switch (tab) {
			case 0 -> files(top, left, false);
			case 1 -> designs(top, left);
			case 2 -> transitions(top, left);
			case 3 -> looks(top, left, false);
			case 5 -> GuiVoice.tab(gui, rows, x, top, w, left);
			default -> files(top, left, true);
		}
	}

	private double searchBar(double top, String hint, double room) {
		String s = ui.field("lib search", search, hint, x + 8, top, w - 16 - room, 19, true);
		if (s != null) {
			search = s;
		}
		return top + 25;
	}

	private boolean fits(String name) {
		return search.isBlank() || name.toLowerCase(Locale.ROOT).contains(search.strip().toLowerCase(Locale.ROOT));
	}

	// ---- files ----

	private void files(double top, double left, boolean sound) {
		double from = top;
		top = searchBar(top, sound ? "Search sounds" : "Search media", 26);
		if (ui.icon("lib import", "plus", x + w - 29, from - 0.5, 20, false, true, "Import files - or drop them on the window")) {
			StudioGui.pickFiles(l -> l.forEach(this::remember));
		}
		if (!sound) {
			int k = ui.segments("lib kind", List.of("All", "Rewinds", "Videos", "Images"), kind, x + 8, top, w - 16, 18);
			if (k >= 0) {
				kind = k;
			}
			top += 24;
		}
		List<Media> all = new ArrayList<>();
		for (Media m : media()) {
			boolean ok = sound ? m.kind == Kind.AUDIO : m.kind != Kind.AUDIO && (kind == 0 || m.kind == (kind == 1 ? Kind.REWIND : kind == 2 ? Kind.VIDEO : Kind.IMAGE));
			if (ok && fits(m.name())) {
				all.add(m);
			}
		}
		left -= top - from;
		if (all.isEmpty()) {
			empty(top, sound ? "music" : "folder", sound ? "No sounds yet" : "Nothing here yet",
					sound ? "Drop mp3, wav or ogg files on the window." : "Drop videos, images or recordings on the window.");
			return;
		}
		if (sound) {
			double off = ui.scroll("lib sounds", x, top, w, left, all.size() * 30 + 8);
			c.clip(x, top, w, left);
			for (int i = 0; i < all.size(); i++) {
				Media m = all.get(i);
				double ry = top + i * 30 - off;
				if (!c.visible(x, ry, w, 28)) {
					continue;
				}
				boolean over = ui.over(x + 6, ry, w - 12, 27);
				c.round(x + 6, ry, w - 12, 27, 5, over ? Ui.HOVER : Ui.RAISED);
				c.round(x + 10, ry + 4, 19, 19, 4, Ui.alpha(GuiTimeline.color(Kind.AUDIO), 0.25));
				c.icon("music", x + 19.5, ry + 13.5, 10, GuiTimeline.color(Kind.AUDIO));
				c.text(c.fit(m.name(), w - 60, 9, Canvas.Face.TEXT), x + 35, ry + 9.5, 9, Ui.TEXT);
				c.text(m.from, x + 35, ry + 19.5, 7.5, Ui.DIM);
				pick("sound " + m.file, x + 6, ry, w - 12, 27, m);
			}
			c.unclip();
			ui.bars();
			return;
		}
		double tw = (w - 22) / 2;
		double th = tw * 9 / 16;
		double step = th + 21;
		double off = ui.scroll("lib files", x, top, w, left, (all.size() + 1) / 2 * step + 8);
		c.clip(x, top, w, left);
		for (int i = 0; i < all.size(); i++) {
			Media m = all.get(i);
			double tx = x + 8 + i % 2 * (tw + 6);
			double ty = top + i / 2 * step - off;
			if (!c.visible(tx, ty, tw, step)) {
				continue;
			}
			boolean over = ui.over(tx, ty, tw, th + 14);
			picture(m, tx, ty, tw, th);
			c.outline(tx, ty, tw, th, 5, over ? Ui.alpha(ui.accent, 0.9) : 0x18FFFFFF);
			c.text(c.fit(m.name(), tw - 2, 8, Canvas.Face.TEXT), tx + 1, ty + th + 8, 8, over ? Ui.TEXT : Ui.SOFT);
			ui.tip(m.file.getFileName().toString() + "\nClick: add at the end · drag it where you want it", tx, ty, tw, th);
			pick("file " + m.file, tx, ty, tw, th + 14, m);
		}
		c.unclip();
		ui.bars();
	}

	void picture(Media m, double tx, double ty, double tw, double th) {
		int col = GuiTimeline.color(m.kind);
		c.round(tx, ty, tw, th, 5, 0xFF0C0C0F);
		GuiThumbs.Pic p = gui.thumbs.get(m.file, m.kind == Kind.VIDEO ? 0.5 : 0);
		if (p != null && p.ready()) {
			gui.thumbs.cover(p, tx, ty, tw, th, 0xFFFFFFFF);
		} else {
			c.down(tx, ty, tw, th, Ui.alpha(col, 0.30), Ui.alpha(col, 0.08));
			c.icon(GuiTimeline.icon(m.kind), tx + tw / 2, ty + th / 2, Math.min(18, th * 0.4), Ui.alpha(col, 0.9));
		}
		c.round(tx + 3, ty + 3, 13, 13, 3, 0xB0101014);
		c.icon(GuiTimeline.icon(m.kind), tx + 9.5, ty + 9.5, 8.5, col);
	}

	private void pick(String id, double rx, double ry, double rw, double rh, Media m) {
		if (gui.source(id, rx, ry, rw, rh, m.file, m.name())) {
			if (m.kind == Kind.AUDIO) {
				gui.dropAt(m.file, Studio.time, false, -1);
			} else {
				Studio.add(m.file, -1, true, gui::select);
			}
		}
		if (ui.rightClick(rx, ry, rw, rh)) {
			List<Ui.Entry> l = new ArrayList<>();
			if (m.kind != Kind.AUDIO) {
				l.add(Ui.Entry.of("plus", "Add at the end", () -> Studio.add(m.file, -1, true, gui::select)));
				l.add(Ui.Entry.of("cut", "Insert at the playhead", () -> Studio.add(m.file, Studio.time, true, gui::select)));
			}
			if (m.kind == Kind.VIDEO || m.kind == Kind.IMAGE || m.kind == Kind.AUDIO) {
				l.add(Ui.Entry.of("layers", m.kind == Kind.AUDIO ? "Add at the playhead" : "Lay it over the film", () -> gui.dropAt(m.file, Studio.time, false, m.kind == Kind.AUDIO ? -1 : 1)));
			}
			l.add(Ui.Entry.of("folder", "Show the file", () -> StudioWorld.show(m.file)));
			ui.menu(ui.mx, ui.my, l);
		}
	}

	private void empty(double top, String icon, String title, String text) {
		c.icon(icon, x + w / 2, top + 46, 26, 0xFF3C3C45);
		c.middle(title, x + w / 2, top + 72, 10, Canvas.Face.BOLD, Ui.SOFT);
		double ty = top + 87;
		for (String l : c.wrap(text, w - 40, 8.5, Canvas.Face.TEXT)) {
			c.middle(l, x + w / 2, ty, 8.5, Canvas.Face.TEXT, Ui.DIM);
			ty += 12;
		}
	}

	// ---- tiles in groups ----

	private interface Tile {
		void draw(String name, double tx, double ty, double tw, double th, boolean over);
	}

	private double tiles(String id, double top, double left, Map<String, List<String>> groups, int cols, double ratio, Tile tile) {
		double tw = (w - 16 - (cols - 1) * 6) / cols;
		double th = tw * ratio;
		double step = th + 18;
		double total = 6;
		for (List<String> l : groups.values()) {
			int n = (int) l.stream().filter(this::fits).count();
			total += n == 0 ? 0 : 20 + (n + cols - 1) / cols * step;
		}
		double off = ui.scroll(id, x, top, w, left, total);
		c.clip(x, top, w, left);
		double ty = top - off;
		for (var g : groups.entrySet()) {
			List<String> l = g.getValue().stream().filter(this::fits).toList();
			if (l.isEmpty()) {
				continue;
			}
			c.text(g.getKey(), x + 9, ty + 9, 8.5, Canvas.Face.BOLD, Ui.DIM);
			ty += 20;
			for (int i = 0; i < l.size(); i++) {
				double tx = x + 8 + i % cols * (tw + 6);
				double ry = ty + i / cols * step;
				if (!c.visible(tx, ry, tw, step)) {
					continue;
				}
				boolean over = ui.over(tx, ry, tw, th + 13);
				tile.draw(l.get(i), tx, ry, tw, th, over);
				c.middle(c.fit(l.get(i), tw, 8, Canvas.Face.TEXT), tx + tw / 2, ry + th + 7.5, 8, Canvas.Face.TEXT, over ? Ui.TEXT : Ui.SOFT);
			}
			ty += (l.size() + cols - 1) / cols * step;
		}
		c.unclip();
		ui.bars();
		return ty;
	}

	private void frame(double tx, double ty, double tw, double th, boolean over, boolean on) {
		c.outline(tx, ty, tw, th, 5, on ? 1.4 : c.pixel(), on ? ui.accent : over ? 0x80FFFFFF : 0x18FFFFFF);
	}

	private Object moving;
	private String movingKey = "";
	private double movingFrom;

	/** One tile's picture that moves while the mouse is on it. */
	private void film(String key, double tx, double ty, double tw, double th, java.util.function.DoubleFunction<BufferedImage> at) {
		if (!movingKey.equals(key)) {
			movingKey = key;
			movingFrom = ui.now;
		}
		moving = c.upload(moving, at.apply(ui.now - movingFrom));
		c.picture(moving, tx, ty, tw, th, 0, 0, 1, 1, 0xFFFFFFFF);
	}

	private void transitions(double top, double left) {
		double from = top;
		top = searchBar(top, "Search transitions", 26);
		if (ui.icon("lib own", "plus", x + w - 29, from - 0.5, 20, false, true, "Make your own transition")) {
			Transition t = new Transition();
			t.name = free("My transition");
			t.anim.key("mix", 0, 0, "Smooth");
			t.anim.key("mix", 1, 1, "Smooth");
			Studio.project.transitions.add(t);
			ui.changed = true;
			Item i = gui.cut != null ? Studio.project.item(gui.cut) : near();
			if (i != null) {
				gui.setTransition(i, t);
			} else {
				Studio.say("Made - put a second clip on the main track to use it");
			}
		}
		Map<String, Transition> all = StudioGui.transitions();
		Map<String, List<String>> groups = new LinkedHashMap<>();
		all.forEach((n, t) -> groups.computeIfAbsent(t.group, k -> new ArrayList<>()).add(n));
		Item at = gui.cut == null ? null : Studio.project.item(gui.cut);
		String now = at == null || at.trans == null ? null : at.trans.look.name;
		tiles("lib trans", top, left - (top - from), groups, 2, 0.5625, (n, tx, ty, tw, th, over) -> {
			Transition t = all.get(n);
			if (over) {
				film("t" + n, tx, ty, tw, th, s -> Swatch.transition(t, Math.max(0, Math.min(1, s % 1.5 / 1.1))));
			} else {
				c.small("trans " + n + (t.group.equals("Mine") ? t.anim.hashCode() + StudioProject.GSON.toJson(t.anim).hashCode() : ""), tx, ty, tw, th,
						() -> Swatch.transition(t, 0.5), 0xFFFFFFFF);
			}
			frame(tx, ty, tw, th, over, n.equals(now));
			if (gui.source("trans " + n, tx, ty, tw, th + 13, t, n)) {
				Item i = at != null ? at : near();
				if (i == null) {
					Studio.say("Transitions go between two clips of the main track");
				} else {
					gui.setTransition(i, t);
				}
			}
			if (ui.rightClick(tx, ty, tw, th + 13)) {
				List<Ui.Entry> l = new ArrayList<>();
				l.add(Ui.Entry.of("link", "Use it on every cut", () -> gui.everyCut(t, t.seconds > 0 ? t.seconds : 0.6)));
				if (Studio.project.transitions.contains(t)) {
					l.add(Ui.Entry.of("trash", "Delete", () -> {
						Studio.project.transitions.remove(t);
						ui.changed = true;
					}));
				}
				ui.menu(ui.mx, ui.my, l);
			}
		});
	}

	static String free(String name) {
		Set<String> taken = StudioGui.transitions().keySet();
		String n = name;
		for (int i = 2; taken.contains(n); i++) {
			n = name + " " + i;
		}
		return n;
	}

	/** The clip after the cut that is closest to the playhead. */
	private Item near() {
		Item best = null;
		Item last = null;
		for (Item i : Studio.project.main()) {
			if (last != null && (best == null || Math.abs(i.start - Studio.time) < Math.abs(best.start - Studio.time))) {
				best = i;
			}
			last = i;
		}
		return best;
	}

	private void looks(double top, double left, boolean color) {
		double from = top;
		top = searchBar(top, "Search effects", 0);
		Map<String, List<String>> groups = new LinkedHashMap<>();
		Map<String, Map<String, Double>> own = Studio.project.looks;
		if (!own.isEmpty()) {
			groups.put("Mine", new ArrayList<>(own.keySet()));
		}
		groups.putAll(Look.groups());
		tiles("lib looks" + color, top, left - (top - from), groups, 2, 0.5625, (n, tx, ty, tw, th, over) -> {
			Map<String, Double> v = own.containsKey(n) ? own.get(n) : Look.presets().get(n);
			Anim a = new Anim();
			Look.apply(a, v);
			if (over) {
				film("l" + n, tx, ty, tw, th, s -> Swatch.look(a, s, true));
			} else {
				c.small("look " + n + (own.containsKey(n) ? v.hashCode() : ""), tx, ty, tw, th, () -> Swatch.look(a, 0.4, true), 0xFFFFFFFF);
			}
			frame(tx, ty, tw, th, over, false);
			if (gui.source("look " + n, tx, ty, tw, th + 13, new StudioGui.LookPick(n, v), n)) {
				Item i = gui.item();
				if (color) {
					Look.apply(i != null && (i.kind.onMain() || i.kind == Kind.LOOK) ? i.look : Studio.project.look, v);
					ui.changed = true;
				} else if (i != null && (i.kind.onMain() && i.lane == 0 || i.kind == Kind.LOOK)) {
					Look.apply(i.look, v);
					ui.changed = true;
				} else {
					gui.dropAt(new StudioGui.LookPick(n, v), Studio.time, false, 1);
				}
			}
			if (ui.rightClick(tx, ty, tw, th + 13)) {
				List<Ui.Entry> l = new ArrayList<>();
				l.add(Ui.Entry.of("video", "Use it on the whole film", () -> {
					Look.apply(Studio.project.look, v);
					ui.changed = true;
				}));
				l.add(Ui.Entry.of("layers", "Lay it over a part of the film", () -> gui.dropAt(new StudioGui.LookPick(n, v), Studio.time, false, 1)));
				if (own.containsKey(n)) {
					l.add(Ui.Entry.of("trash", "Delete", () -> {
						own.remove(n);
						ui.changed = true;
					}));
				}
				ui.menu(ui.mx, ui.my, l);
			}
		});
	}

	// ---- text designs ----

	private void designs(double top, double left) {
		double from = top;
		top = searchBar(top, "Search designs", 0);
		String[] quick = {"title", "Plain text", "timer", "Stopwatch", "clock", "Countdown"};
		double each = (w - 16 - 8) / 3;
		for (int i = 0; i < 3; i++) {
			double bx = x + 8 + i * (each + 4);
			boolean over = ui.over(bx, top, each, 33);
			c.round(bx, top, each, 33, 5, over ? Ui.HOVER : Ui.RAISED);
			c.icon(quick[i * 2], bx + each / 2, top + 12, 12, over ? ui.accent : Ui.SOFT);
			c.middle(quick[i * 2 + 1], bx + each / 2, top + 26, 7.6, Canvas.Face.TEXT, Ui.SOFT);
			if (ui.click("quick text " + i, bx, top, each, 33)) {
				gui.dropAt(TypeStyle.designs().get(0), Studio.time, false, 1);
				Item it = gui.item();
				if (it != null && it.kind == Kind.TEXT && i > 0) {
					it.text.text = i == 1 ? "{stopwatch}" : "{countdown}";
					it.name = quick[i * 2 + 1];
					it.length = i == 1 ? 10 : 5;
					it.props.base.put("timer", 5.0);
					Studio.project.place(it, it.start, it.lane);
					ui.changed = true;
				}
			}
		}
		top += 39;
		Map<String, TypeStyle.Design> all = new LinkedHashMap<>();
		Map<String, List<String>> groups = new LinkedHashMap<>();
		for (TypeStyle.Design d : TypeStyle.designs()) {
			all.put(d.name(), d);
			groups.computeIfAbsent(d.group(), k -> new ArrayList<>()).add(d.name());
		}
		tiles("lib designs", top, left - (top - from), groups, 2, 0.46, (n, tx, ty, tw, th, over) -> {
			TypeStyle.Design d = all.get(n);
			c.round(tx, ty, tw, th, 5, over ? 0xFF2C2C35 : 0xFF222229);
			c.small("design " + n, tx, ty, tw, th, () -> design(d), 0xFFFFFFFF);
			frame(tx, ty, tw, th, over, false);
			if (gui.source("design " + n, tx, ty, tw, th + 13, d, n)) {
				Item i = gui.item();
				Scene.Thing t = gui.picked();
				if (i != null && i.kind == Kind.TEXT) {
					TypeStyle.apply(d, i.text, i.props);
					ui.changed = true;
				} else if (t instanceof Scene.Type3D y) {
					TypeStyle.apply(d, y.text, y.props);
					ui.changed = true;
				} else {
					gui.dropAt(d, Studio.time, false, 1);
				}
			}
			if (ui.rightClick(tx, ty, tw, th + 13)) {
				ui.menu(ui.mx, ui.my, List.of(Ui.Entry.of("title", "New text with it", () -> gui.dropAt(d, Studio.time, false, 1)),
						Ui.Entry.of("cube", "New 3D text with it", () -> addType(d))));
			}
		});
	}

	static BufferedImage design(TypeStyle.Design d) {
		int pw = 180;
		int ph = 83;
		BufferedImage out = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
		TypeStyle s = new TypeStyle();
		Anim a = new Anim();
		TypeStyle.apply(d, s, a);
		s.text = "Velo";
		TypeRaster.Result r = TypeRaster.draw(s, a, new StudioProject.InOut(), new StudioProject.InOut(), 0.6, 3, 0, 40, 400, 200);
		if (r != null) {
			double k = Math.min(1, Math.min((pw - 8.0) / r.image().getWidth(), (ph - 4.0) / r.image().getHeight()));
			var g = out.createGraphics();
			g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			int iw = (int) (r.image().getWidth() * k);
			int ih = (int) (r.image().getHeight() * k);
			g.drawImage(r.image(), (pw - iw) / 2, (ph - ih) / 2, iw, ih, null);
			g.dispose();
		}
		return out;
	}

	// ---- scene ----

	private boolean line(String id, String icon, int col, String name, String sub, boolean on, double ry, boolean dim) {
		boolean over = ui.over(x + 6, ry, w - 12, 23);
		c.round(x + 6, ry, w - 12, 23, 5, on ? Ui.alpha(ui.accent, 0.20) : over ? Ui.HOVER : 0x00000000);
		if (on) {
			c.outline(x + 6, ry, w - 12, 23, 5, Ui.alpha(ui.accent, 0.7));
		}
		c.icon(icon, x + 18, ry + 11.5, 11, dim ? Ui.DIM : col);
		double nw = c.text(c.fit(name, w - 78, 9.5, Canvas.Face.TEXT), x + 30, ry + 11.5, 9.5, dim ? Ui.DIM : Ui.TEXT);
		if (!sub.isEmpty() && w - 78 - nw > 20) {
			c.text(c.fit(sub, w - 78 - nw, 8, Canvas.Face.TEXT), x + 35 + nw, ry + 12, 8, Ui.DIM);
		}
		return ui.click(id, x + 6, ry, w - 52, 23);
	}

	private boolean noScene() {
		if (gui.sceneItem() != null) {
			return false;
		}
		empty(y + 30, "rewind", "No recording here", "Put the playhead over a recording to work in its world.");
		return true;
	}

	private void eye(Scene.Thing t, double ry) {
		if (ui.icon("eye " + t.id, t.hidden ? "eye_off" : "eye", x + w - 44, ry + 3.5, 16, false, true, t.hidden ? "Show" : "Hide")) {
			t.hidden = !t.hidden;
			ui.changed = true;
		}
		if (ui.icon("rem " + t.id, "trash", x + w - 26, ry + 3.5, 16, false, true, t instanceof Scene.Actor a && !a.extra() ? "Forget its changes" : "Delete")) {
			gui.scene(true).remove(t);
			if (t.id.equals(gui.thing)) {
				gui.thing = gui.space == StudioGui.SCENE ? "camera" : null;
			}
			ui.changed = true;
		}
	}

	private void scene() {
		c.text("Scene", x + 10, y + 15, 10.5, Canvas.Face.BOLD, Ui.TEXT);
		if (noScene()) {
			return;
		}
		Item item = gui.sceneItem();
		double top = y + 28;
		String[] add = {"cube", "Build", "title", "3D text", "person", "Actor", "light", "Light", "model", "3D model", "fx", "Effect"};
		double each = (w - 16 - 8) / 3;
		for (int i = 0; i < 6; i++) {
			double bx = x + 8 + i % 3 * (each + 4);
			if (i == 3) {
				top += 39;
			}
			boolean over = ui.over(bx, top, each, 35);
			c.round(bx, top, each, 35, 5, over ? Ui.HOVER : Ui.RAISED);
			c.icon(add[i * 2], bx + each / 2, top + 13, 13, over ? ui.accent : Ui.SOFT);
			c.middle("+ " + add[i * 2 + 1], bx + each / 2, top + 28, 7.6, Canvas.Face.TEXT, Ui.SOFT);
			if (ui.click("scene add " + i, bx, top, each, 35)) {
				here = null;
				switch (i) {
					case 0 -> addBuild(ui.mx, ui.my);
					case 1 -> addType(null);
					case 2 -> addActor(ui.mx, ui.my);
					case 3 -> addLight(ui.mx, ui.my);
					case 4 -> addModel();
					default -> addEffect(ui.mx, ui.my);
				}
			}
		}
		top += 42;
		top = searchBar(top, "Search", 0);
		double left = y + h - top;
		List<Object[]> people = people();
		Scene s = gui.scene(false);
		List<Scene.Thing> added = s == null ? List.of() : s.things().stream().filter(t -> !(t instanceof Scene.Actor) && fits(t.name) && (!(t instanceof Scene.Fx f && f.part) || open(f))).toList();
		int things = added.size();
		double total = 26 + 20 + things * 24 + 20 + people.size() * 24 + 10;
		double off = ui.scroll("lib scene", x, top, w, left, total);
		c.clip(x, top, w, left);
		double ry = top - off;
		if (line("pick camera", "camera", ui.accent, "Camera", StudioCamera.view(item.clip), "camera".equals(gui.thing), ry, false)) {
			gui.thing = "camera";
			gui.select(null);
		}
		ry += 26;
		if (things > 0) {
			c.text("Added", x + 10, ry + 8, 8, Canvas.Face.BOLD, Ui.DIM);
			ry += 18;
			for (Scene.Thing t : added) {
				if (!c.visible(x, ry, w, 24)) {
					ry += 24;
					continue;
				}
				if (line("pick " + t.id, icon(t), color(t), (t instanceof Scene.Fx f && f.part ? "    " : "") + t.name, "", t.id.equals(gui.thing), ry, t.hidden)) {
					gui.thing = t.id;
					gui.select(null);
				}
				eye(t, ry);
				ry += 24;
			}
		}
		c.text("Players and mobs", x + 10, ry + 8, 8, Canvas.Face.BOLD, Ui.DIM);
		ry += 18;
		people(people, ry);
		c.unclip();
		ui.bars();
	}

	/** Whether the effect it belongs to (or one of its parts) is picked. */
	private boolean open(Scene.Fx part) {
		return part.follow != null && (part.id.equals(gui.thing) || part.follow.equals(gui.thing) || gui.picked() instanceof Scene.Fx f && f.part && part.follow.equals(f.follow));
	}

	static String icon(Scene.Thing t) {
		return switch (t) {
			case Scene.Build b -> "cube";
			case Scene.Type3D b -> "title";
			case Scene.Light b -> "light";
			case Scene.Model b -> "model";
			case Scene.Fx b -> "fx";
			default -> "person";
		};
	}

	static int color(Scene.Thing t) {
		return t instanceof Scene.Model ? 0xFF6FE0D0 : t instanceof Scene.Fx ? 0xFFFF8FB4 : t instanceof Scene.Build ? 0xFF7BD88F : t instanceof Scene.Type3D ? 0xFFF0B45B : t instanceof Scene.Light ? 0xFFFFE27A : 0xFF7FB4FF;
	}

	/** Everybody there: name, type, id of the recording or null, the scene's own entry or null, distance. */
	private List<Object[]> people() {
		List<Object[]> out = new ArrayList<>();
		if (!StudioWorld.here()) {
			return out;
		}
		Scene s = gui.scene(false);
		double[] me = StudioWorld.viewer(1);
		Set<String> seen = new LinkedHashSet<>();
		for (var e : StudioWorld.entities()) {
			String id = String.valueOf(StudioWorld.uuid(e));
			Scene.Actor a = s == null ? null : s.actors.get(id);
			if (a == null && StudioScene.actor(e) != null) {
				continue; // an extra one, listed below
			}
			String name = a != null && a.name != null && !a.name.isBlank() ? a.name : StudioWorld.name(e);
			seen.add(id);
			if (fits(name) || fits(StudioWorld.type(e))) {
				double[] p = StudioWorld.pos(e, 1);
				double far = Math.sqrt((p[0] - me[0]) * (p[0] - me[0]) + (p[1] - me[1]) * (p[1] - me[1]) + (p[2] - me[2]) * (p[2] - me[2]));
				out.add(new Object[] {name, StudioWorld.type(e), id, a, far});
			}
		}
		if (s != null) {
			for (var a : s.actors.entrySet()) {
				if (!seen.contains(a.getKey()) && fits(a.getValue().name)) {
					out.add(new Object[] {a.getValue().name, a.getValue().extra() ? a.getValue().type : "", a.getKey(), a.getValue(), -1.0});
				}
			}
		}
		// changed ones first, players before mobs, then by distance
		out.sort(Comparator.comparingInt((Object[] o) -> o[3] != null ? 0 : "minecraft:player".equals(o[1]) ? 1 : 2).thenComparingDouble(o -> (double) o[4]));
		return out.size() > 120 ? new ArrayList<>(out.subList(0, 120)) : out;
	}

	/** Whoever is closest, for "goes along with". */
	List<Object[]> near(int most) {
		String was = search;
		search = "";
		List<Object[]> l = people();
		search = was;
		return l.size() > most ? l.subList(0, most) : l;
	}

	private double people(List<Object[]> l, double ry) {
		if (l.isEmpty()) {
			c.text("Nobody is here right now", x + 12, ry + 10, 8.5, Ui.DIM);
			return ry + 20;
		}
		for (Object[] o : l) {
			if (c.visible(x, ry, w, 24)) {
				Scene.Actor a = (Scene.Actor) o[3];
				String type = (String) o[1];
				boolean player = type.equals("minecraft:player") || a != null && a.extra() && type.contains("player");
				String kind = type.substring(type.indexOf(':') + 1).replace('_', ' ');
				boolean on = a != null && a.id.equals(gui.thing);
				String sub = player || kind.equalsIgnoreCase((String) o[0]) ? "" : kind;
				if (line("who " + o[2], player ? "person" : "mob", a != null ? 0xFF7FB4FF : Ui.SOFT, (String) o[0], sub, on, ry, a != null && a.hidden)) {
					pickActor((String) o[2], (String) o[0]);
				}
				if (a != null) {
					eye(a, ry);
				} else if ((double) o[4] >= 0) {
					c.right(Math.round((double) o[4]) + " m", x + w - 12, ry + 11.5, 8, Canvas.Face.TEXT, Ui.DIM);
				}
			}
			ry += 24;
		}
		return ry;
	}

	/** Takes somebody of the recording to change them. Only written into the project when something is changed. */
	void pickActor(String uuid, String name) {
		Scene s = gui.scene(true);
		Scene.Actor a = s.actors.get(uuid);
		if (a == null) {
			a = new Scene.Actor();
			a.uuid = uuid;
			a.name = name;
			s.actors.put(uuid, a);
		}
		gui.thing = a.id;
		gui.part = null;
		gui.select(null);
	}

	private void picked(Scene.Thing t) {
		gui.thing = t.id;
		gui.select(null);
		ui.changed = true;
	}

	private static void put(Scene.Thing t, double px, double py, double pz) {
		t.props.base.put("x", Math.round(px * 100) / 100.0);
		t.props.base.put("y", Math.round(py * 100) / 100.0);
		t.props.base.put("z", Math.round(pz * 100) / 100.0);
	}

	/** A good place for something new: what the preview's middle points at, not too far away. */
	private double[] spot() {
		if (here != null) {
			double[] at = here;
			here = null;
			return at;
		}
		double[] ray = StudioWorld.ray(0.5, 0.55);
		if (ray == null) {
			return new double[3];
		}
		double far = 24;
		double[] hit = StudioWorld.hit(ray[0], ray[1], ray[2], ray[0] + ray[3] * far, ray[1] + ray[4] * far, ray[2] + ray[5] * far);
		if (hit != null) {
			return hit;
		}
		return new double[] {ray[0] + ray[3] * 8, ray[1] + ray[4] * 8, ray[2] + ray[5] * 8};
	}

	private double[] here;

	/** From the preview's menu: something new at a place in the world. */
	void add(String what, double[] at) {
		here = at;
		switch (what) {
			case "text" -> addType(null);
			case "light" -> addLight(ui.mx, ui.my);
			case "model" -> addModel();
			case "effect" -> addEffect(ui.mx, ui.my);
			case "actor" -> addActor(ui.mx, ui.my);
			default -> addBuild(ui.mx, ui.my);
		}
	}

	private void addModel() {
		double[] at = spot();
		StudioWorld.pick("3D model (.glb .gltf .bbmodel .obj)", false, l -> l.forEach(f -> model(f, at)));
	}

	/** {@code at} null = what the camera looks at. */
	void model(Path f, double[] at) {
		if (gui.sceneItem() == null) {
			Studio.say("3D models stand in a recording's world - put the playhead over one");
			return;
		}
		if (!ModelFiles.ENDINGS.contains(ModelFiles.ending(f))) {
			Studio.say("3D models are " + String.join(", ", ModelFiles.ENDINGS) + " files");
			return;
		}
		double[] to = at == null ? spot() : at;
		String file = f.toAbsolutePath().toString();
		StudioModels.open(file, m -> {
			if (m == null) {
				Studio.say(f.getFileName() + ": " + StudioModels.message(file));
			} else if (gui.sceneItem() != null) {
				gui.go(StudioGui.SCENE);
				picked(StudioModels.create(gui.scene(true), f, m, to));
				Studio.commit();
			}
		});
	}

	private void addEffect(double mx, double my) {
		double[] at = spot();
		List<Ui.Entry> l = new ArrayList<>();
		for (Effects.Preset p : Effects.presets()) {
			l.add(Ui.Entry.of("fx", p.name(), () -> effect(p, at)));
		}
		ui.menu(mx, my, l);
	}

	void effect(Effects.Preset p, double[] at) {
		picked(StudioEffects.create(gui.scene(true), p, at, Studio.sceneTime()));
	}

	private void addLight(double mx, double my) {
		double[] at = spot();
		List<Ui.Entry> l = new ArrayList<>();
		for (Lamps.Preset p : Lamps.presets()) {
			l.add(Ui.Entry.of("light", p.name(), () -> light(p, at)));
		}
		ui.menu(mx, my, l);
	}

	void light(Lamps.Preset p, double[] at) {
		Scene.Light l = new Scene.Light();
		int n = 1;
		for (Scene.Light o : gui.scene(true).lights) {
			n += o.name.startsWith(p.name()) ? 1 : 0;
		}
		l.name = n == 1 ? p.name() : p.name() + " " + n;
		Lamps.apply(p, l.props);
		int kind = p.values().get("kind").intValue();
		double[] cam = StudioWorld.camera();
		put(l, at[0], at[1] + (kind == Lamps.SPOT ? 5 : kind == Lamps.SUN ? 3 : kind == Lamps.FIRE || kind == Lamps.STORM || kind == Lamps.SHIELD ? 0 : kind == Lamps.HOLE ? 4 : 1.5), at[2]);
		if (kind != Lamps.POINT && kind != Lamps.SUN && kind != Lamps.FIRE && kind != Lamps.STORM && kind != Lamps.SHIELD && cam != null) {
			// shines the way the camera looks; a panel towards it
			l.props.base.put("yaw", (double) Math.round(kind == Lamps.AREA ? cam[3] + 180 : kind == Lamps.TUBE ? cam[3] + 90 : cam[3]));
		}
		gui.scene(true).lights.add(l);
		picked(l);
	}

	private void addBuild(double mx, double my) {
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of("folder", "Schematic file..", () -> StudioWorld.pick("Schematic", false, f -> f.forEach(this::build))));
		List<Path> known = StudioScene.schematics();
		if (!known.isEmpty()) {
			l.add(Ui.Entry.gap());
			l.add(Ui.Entry.head("Your schematics"));
			for (Path p : known) {
				l.add(Ui.Entry.of("cube", c.fit(p.getFileName().toString(), 200, 9.5, Canvas.Face.TEXT), () -> build(p)));
			}
		}
		ui.menu(mx, my, l);
	}

	void build(Path f) {
		if (gui.sceneItem() == null) {
			return;
		}
		Scene.Build b = new Scene.Build();
		b.file = f.toAbsolutePath().toString();
		b.name = f.getFileName().toString().replaceFirst("\\.[A-Za-z]+$", "");
		double[] at = spot();
		put(b, Math.floor(at[0]), Math.floor(at[1] + 0.01), Math.floor(at[2]));
		// it builds itself up from the playhead on
		double t = Studio.sceneTime();
		b.props.key("progress", t, 0, "Linear");
		b.props.key("progress", t + 5, 1, "Linear");
		gui.scene(true).builds.add(b);
		picked(b);
	}

	void addType(TypeStyle.Design d) {
		if (gui.sceneItem() == null) {
			Studio.say("3D texts stand in a recording's world - put the playhead over one");
			return;
		}
		gui.go(StudioGui.SCENE);
		Scene.Type3D t = new Scene.Type3D();
		TypeStyle.apply(d == null ? TypeStyle.designs().get(0) : d, t.text, t.props);
		t.text.text = "Text";
		t.name = "3D text " + (gui.scene(true).texts.size() + 1);
		double[] at = spot();
		put(t, at[0], at[1] + 1.2, at[2]);
		double[] me = StudioWorld.camera();
		if (me != null) {
			t.props.base.put("yaw", (double) Math.round(Math.toDegrees(Math.atan2(at[0] - me[0], -(at[2] - me[2])))));
		}
		gui.scene(true).texts.add(t);
		picked(t);
	}

	private void addActor(double mx, double my) {
		ui.open(new TypePicker(mx, my));
	}

	/** Every mob there is, with a search. */
	private final class TypePicker extends Picker {
		private static final List<String> GROUPS = List.of("All", "Monsters", "Animals", "Others");
		private static int group;

		TypePicker(double mx, double my) {
			super("Player name or mob", StudioScene.types(), GuiLibrary.this.ui, mx, my);
			w = 210;
			top = 24;
		}

		@Override
		void above(Ui u) {
			int g = u.segments("actor groups", GROUPS, group, x + 7, y + 31, w - 14, 18);
			if (g >= 0) {
				group = g;
			}
		}

		@Override
		boolean shows(String t) {
			return group == 0 || GROUPS.get(group).equals(StudioScene.group(t));
		}

		@Override
		void first(String typed, List<String> l) {
			if (typed.matches("[A-Za-z0-9_]{2,16}") && group == 0) {
				l.add("player:" + typed);
			}
		}

		@Override
		String label(String t) {
			return t.startsWith("player:") ? "Player \"" + t.substring(7) + "\"" : pretty(t);
		}

		@Override
		String icon(String t) {
			return t.startsWith("player:") || t.equals("minecraft:player") ? "person" : "mob";
		}

		@Override
		void chosen(String t) {
			boolean player = t.startsWith("player:");
			actor(player ? "minecraft:player" : t, player ? t.substring(7) : null);
		}
	}

	static String pretty(String type) {
		String s = type.substring(type.indexOf(':') + 1).replace('_', ' ');
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	void actor(String type, String skin) {
		Scene.Actor a = new Scene.Actor();
		a.uuid = UUID.randomUUID().toString();
		a.type = type;
		a.skin = skin;
		a.name = skin != null ? skin : pretty(type);
		double[] at = spot();
		put(a, at[0], at[1], at[2]);
		double[] me = StudioWorld.camera();
		if (me != null) {
			a.props.base.put("yaw", (double) Math.round(Math.toDegrees(Math.atan2(at[0] - me[0], -(at[2] - me[2])))));
		}
		gui.scene(true).actors.put(a.uuid, a);
		picked(a);
	}

	// ---- animate ----

	private void animate() {
		c.text("Who", x + 10, y + 15, 10.5, Canvas.Face.BOLD, Ui.TEXT);
		if (noScene()) {
			return;
		}
		if (ui.icon("animate add", "plus", x + w - 28, y + 6, 18, false, true, "Add a player or mob")) {
			addActor(ui.mx, ui.my);
		}
		double top = y + 28;
		boolean chosen = gui.picked() instanceof Scene.Actor;
		double room = chosen ? Math.min(150, h * 0.36) : h - 28;
		List<Object[]> l = people();
		double off = ui.scroll("lib who", x, top, w, room, l.size() * 24 + 4);
		c.clip(x, top, w, room);
		people(l, top - off);
		c.unclip();
		ui.bars();
		if (!chosen) {
			return;
		}
		Scene.Actor a = (Scene.Actor) gui.picked();
		top += room + 4;
		c.rect(x, top, w, c.pixel(), Ui.EDGE);
		top += 7;
		int k = ui.segments("pose tabs", List.of("Poses", "Moves"), poseTab, x + 8, top, w - 16, 19);
		if (k >= 0) {
			poseTab = k;
		}
		top += 25;
		double left = y + h - top;
		Set<String> parts = StudioScene.parts(a);
		Poses.Body body = parts.isEmpty() ? Poses.Body.OTHER : Poses.body(parts);
		if (poseTab == 0) {
			Map<String, Poses.Preset> all = new LinkedHashMap<>();
			Map<String, List<String>> groups = new LinkedHashMap<>();
			for (Poses.Preset p : Poses.presets(body)) {
				all.put(p.name(), p);
				groups.computeIfAbsent(p.group(), q -> new ArrayList<>()).add(p.name());
			}
			chips("lib poses", top, left, groups, "person", n -> pose(a, all.get(n).values(), parts, Studio.sceneTime(), Target.auto || !a.pose.keys.isEmpty()));
		} else {
			Map<String, Poses.Motion> all = new LinkedHashMap<>();
			Map<String, List<String>> groups = new LinkedHashMap<>();
			for (Poses.Motion m : Poses.motions(body)) {
				all.put(m.name(), m);
				groups.computeIfAbsent(m.group(), q -> new ArrayList<>()).add(m.name());
			}
			chips("lib moves", top, left, groups, "loop", n -> motion(a, all.get(n), parts));
		}
	}

	private void chips(String id, double top, double left, Map<String, List<String>> groups, String icon, java.util.function.Consumer<String> run) {
		int cols = 2;
		double tw = (w - 22) / cols;
		double total = 6;
		for (List<String> l : groups.values()) {
			total += 20 + (l.size() + 1) / cols * 24;
		}
		if (groups.isEmpty()) {
			empty(top, icon, "Nothing for this body", "Pull its limbs in the preview instead.");
			return;
		}
		double off = ui.scroll(id, x, top, w, left, total);
		c.clip(x, top, w, left);
		double ty = top - off;
		for (var g : groups.entrySet()) {
			c.text(g.getKey(), x + 9, ty + 9, 8.5, Canvas.Face.BOLD, Ui.DIM);
			ty += 20;
			for (int i = 0; i < g.getValue().size(); i++) {
				String n = g.getValue().get(i);
				double tx = x + 8 + i % cols * (tw + 6);
				double ry = ty + i / cols * 24;
				boolean over = ui.over(tx, ry, tw, 21);
				c.round(tx, ry, tw, 21, 5, over ? Ui.HOVER : Ui.RAISED);
				c.icon(icon, tx + 11, ry + 10.5, 9.5, over ? ui.accent : Ui.DIM);
				c.text(c.fit(n, tw - 24, 8.8, Canvas.Face.TEXT), tx + 20, ry + 10.5, 8.8, over ? Ui.TEXT : Ui.SOFT);
				if (ui.click(id + n, tx, ry, tw, 21)) {
					run.accept(n);
					ui.changed = true;
				}
			}
			ty += (g.getValue().size() + 1) / cols * 24;
		}
		c.unclip();
		ui.bars();
	}

	/** Sets a whole pose: as keyframes when the body is animated or Auto-key is on, else for the whole clip. */
	static void pose(Scene.Actor a, Map<String, Double> values, Set<String> parts, double t, boolean key) {
		Map<String, Double> v = Poses.fit(values, parts);
		Set<String> old = new LinkedHashSet<>(a.pose.keys.keySet());
		if (!key) {
			a.pose.keys.clear();
			a.pose.base.clear();
			a.pose.base.putAll(v);
			return;
		}
		for (String id : old) {
			if (!v.containsKey(id)) {
				Param p = Poses.param(id);
				a.pose.key(id, t, p == null ? 0 : p.def(), null);
			}
		}
		v.forEach((id, value) -> {
			if (!a.pose.animated(id)) {
				Param p = Poses.param(id);
				double was = a.pose.get(id, t, p == null ? 0 : p.def());
				if (t > 0.5) {
					// comes out of what was there
					a.pose.key(id, t - 0.4, was, null);
				}
			}
			a.pose.key(id, t, value, null);
		});
	}

	private void motion(Scene.Actor a, Poses.Motion m, Set<String> parts) {
		int times = m.loop() ? Math.max(1, (int) Math.round(3 / Math.max(0.1, m.seconds()))) : 1;
		motion(a, m, parts, Studio.sceneTime(), times);
		Studio.play(true);
		gui.stopAt = Studio.time + times * m.seconds() + 0.2;
	}

	static void motion(Scene.Actor a, Poses.Motion m, Set<String> parts, double t, int times) {
		m.anim().keys.forEach((id, keys) -> {
			Map<String, Double> one = Poses.fit(Map.of(id, 1.0), parts);
			for (String to : one.keySet()) {
				for (int n = 0; n < times; n++) {
					for (Anim.Key k : keys) {
						if (n > 0 && k.t < Anim.SAME) {
							continue;
						}
						a.pose.key(to, t + n * m.seconds() + k.t, k.v * one.get(to), k.ease);
					}
				}
			}
		});
	}

	void dispose() {
		if (moving != null) {
			c.free(moving);
			moving = null;
		}
	}
}

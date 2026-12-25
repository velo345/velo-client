package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.Keys;
import net.veloclient.velo.devbuild.rewind.studio.ModelFiles;
import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.Transition;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The studio's whole window: top bar, library, preview, settings and timeline, and the start page before it. */
final class StudioGui {

	static final int EDIT = 0;
	static final int SCENE = 1;
	static final int ANIMATE = 2;
	static final int COLOR = 3;
	private static final double TOP = 32;

	/** A look out of the library. */
	record LookPick(String name, Map<String, Double> values) {
	}

	/** A plain coloured area. */
	record ColorPick() {
	}

	final Canvas c;
	final Ui ui;
	final GuiThumbs thumbs;
	final GuiTimeline timeline;
	final GuiPreview preview;
	final GuiLibrary library;
	final GuiInspector inspector;
	final GuiHome home;
	/** Set when the screen should go away. */
	Runnable leave = () -> {
	};

	// stays as it was when the screen is opened again
	private static int lastSpace;
	private static double left = 214;
	private static double right = 246;
	private static double bottom = 236;
	private static double size = 1;
	private static final Set<String> LAST = new LinkedHashSet<>();
	private static boolean sizesRead;

	int space = lastSpace;
	boolean full;
	final Set<String> selected = new LinkedHashSet<>(LAST);
	/** The clip whose transition is being edited. */
	String cut;
	/** What is picked in the scene: a thing's id, or "camera". */
	String thing = "camera";
	/** The limb being posed. */
	String part;
	String hint;
	boolean wasPlaying;
	double addMenuAt = Double.NaN;

	Object payload;
	private String payloadName;
	private boolean payloadDropped;

	StudioGui(Canvas c, Ui.Host host) {
		this.c = c;
		ui = new Ui(c, host);
		thumbs = new GuiThumbs(c);
		timeline = new GuiTimeline(this);
		preview = new GuiPreview(this);
		library = new GuiLibrary(this);
		inspector = new GuiInspector(this);
		home = new GuiHome(this);
		readSizes();
	}

	// ---- one frame ----

	void frame(double width, double height, double seconds) {
		double scale = Math.min(width / 1280, height / 720) * size;
		scale = Math.max(1, Math.round(scale * 24) / 24.0);
		c.begin(width, height, scale);
		ui.begin(seconds);
		hint = null;
		GuiVoice.tick(this);
		if (Studio.project == null) {
			Studio.view = null;
			home.draw(0, 0, c.w, c.h);
		} else {
			editor();
		}
		toast();
		if (hint != null) {
			double w = c.width(hint, 9, Canvas.Face.MONO) + 12;
			double x = Math.min(c.w - w - 4, ui.mx + 12);
			c.round(x, ui.my + 12, w, 17, 4, 0xF0101014);
			c.text(hint, x + 6, ui.my + 20.5, 9, Canvas.Face.MONO, Ui.TEXT);
		}
		if (payload != null) {
			double w = Math.min(170, c.width(payloadName, 9, Canvas.Face.BOLD) + 16);
			c.shadow(ui.mx + 8, ui.my + 4, w, 20, 10, 0x80000000);
			c.round(ui.mx + 8, ui.my + 4, w, 20, 5, ui.accent);
			c.text(c.fit(payloadName, w - 14, 9, Canvas.Face.BOLD), ui.mx + 16, ui.my + 14, 9, Canvas.Face.BOLD, ui.onAccent);
			if (!ui.down[0]) {
				payload = null;
			}
		}
		// a finished gesture is one step to undo
		if (ui.changed && !ui.down[0] && ui.focus == null && Studio.project != null) {
			Studio.commit();
			ui.changed = false;
		}
		ui.end();
		c.end();
		lastSpace = space;
		LAST.clear();
		LAST.addAll(selected);
	}

	private void editor() {
		StudioProject p = Studio.project;
		selected.removeIf(id -> p.item(id) == null);
		if (cut != null && (p.item(cut) == null || p.item(cut).trans == null)) {
			cut = null;
		}
		targets = null;
		shortcuts();
		if (Studio.project == null) {
			return;
		}
		double w = c.w;
		double h = c.h;
		if (full) {
			preview.draw(0, 0, w, h, true);
			GuiVoice.overlay(this);
			return;
		}
		left = Math.max(170, Math.min(w * 0.35, left));
		right = Math.max(200, Math.min(w * 0.35, right));
		bottom = Math.max(110, Math.min(h * 0.62, bottom));
		double mid = h - TOP - bottom;
		boolean busy = StudioExport.active();
		// glass: cards with some air around them
		double gap = ui.glass ? 6 : 0;
		preview.draw(left, TOP, w - left - right, mid - gap, false);
		ui.panel(gap, TOP, left - gap, mid - gap, Ui.PANEL);
		c.clip(gap, TOP, left - gap, mid - gap);
		library.draw(gap, TOP, left - gap, mid - gap);
		c.unclip();
		ui.panel(w - right, TOP, right - gap, mid - gap, Ui.PANEL);
		c.clip(w - right, TOP, right - gap, mid - gap);
		inspector.draw(w - right, TOP, right - gap, mid - gap);
		c.unclip();
		timeline.draw(gap, h - bottom, w - gap * 2, bottom - gap);
		if (!ui.glass) {
			c.fine(left - c.pixel(), TOP, c.pixel(), mid, Ui.EDGE);
			c.fine(w - right, TOP, c.pixel(), mid, Ui.EDGE);
		}
		top(w);
		GuiVoice.overlay(this);
		split(0, left - 3, TOP, 6, mid);
		split(1, w - right - 3, TOP, 6, mid);
		split(2, 0, h - bottom - 3, w, 6);
		if (busy && !(exportOpen())) {
			GuiExport.open(this);
		}
	}

	private boolean exportOpen() {
		return GuiExport.shown;
	}

	/** The edges between the panels can be pulled. */
	private void split(int which, double x, double y, double w, double h) {
		String id = "split " + which;
		boolean hot = ui.over(x, y, w, h) || ui.held(id);
		if (hot) {
			if (which < 2) {
				c.rect(x + 2, y, 2, h, Ui.alpha(ui.accent, 0.8));
			} else {
				c.rect(x, y + 2, w, 2, Ui.alpha(ui.accent, 0.8));
			}
		}
		if (ui.hold(id, x, y, w, h)) {
			if (which == 0) {
				left += ui.mx - ui.lastX;
			} else if (which == 1) {
				right -= ui.mx - ui.lastX;
			} else {
				bottom -= ui.my - ui.lastY;
			}
			if (ui.doubled) {
				left = 214;
				right = 246;
				bottom = 236;
			}
			if (ui.released[0]) {
				writeSizes();
			}
		}
	}

	private static Path sizesFile() {
		return Studio.projects().resolveSibling("studio.json");
	}

	private static void readSizes() {
		if (sizesRead) {
			return;
		}
		sizesRead = true;
		try {
			if (Files.exists(sizesFile())) {
				double[] v = StudioProject.GSON.fromJson(Files.readString(sizesFile()), double[].class);
				left = v[0];
				right = v[1];
				bottom = v[2];
				size = Math.max(0.7, Math.min(1.6, v[3]));
			}
		} catch (Exception e) {
			Studio.LOG.debug("No studio sizes", e);
		}
	}

	private static void writeSizes() {
		try {
			Files.createDirectories(sizesFile().getParent());
			Files.writeString(sizesFile(), StudioProject.GSON.toJson(new double[] {left, right, bottom, size}));
		} catch (Exception e) {
			Studio.LOG.debug("Couldn't keep the studio sizes", e);
		}
	}

	// ---- top bar ----

	private void top(double w) {
		StudioProject p = Studio.project;
		if (!ui.glass) {
			c.rect(0, 0, w, TOP, 0xFF101013);
			c.fine(0, TOP - c.pixel(), w, c.pixel(), Ui.EDGE);
		}
		if (ui.icon("top back", "back", 7, 6, 20, false, true, "Projects and recordings")) {
			Studio.close();
			selected.clear();
			cut = null;
			home.refresh();
			return;
		}
		double nw = Math.min(170, Math.max(60, c.width(p.name, 10.5, Canvas.Face.BOLD) + 14));
		String n = ui.field("top name", p.name, "Name", 32, 6.5, ui.focus != null && ui.focus.equals("top name") ? 170 : nw, 19, false);
		if (n != null && !n.isBlank()) {
			p.name = n.strip();
			ui.changed = true;
		}
		double ax = 40 + (ui.focus != null && ui.focus.equals("top name") ? 170 : nw);
		if (ui.icon("top undo", "undo", ax, 7, 18, false, Studio.canUndo(), "Undo (Ctrl+Z)")) {
			undo(-1);
		}
		if (ui.icon("top redo", "redo", ax + 21, 7, 18, false, Studio.canRedo(), "Redo (Ctrl+Y)")) {
			undo(1);
		}
		c.circle(ax + 49, 16, 2.2, Studio.saved() ? Ui.GOOD : Ui.KEY);
		ui.tip(Studio.saved() ? "Everything is saved" : "Saving..", ax + 42, 9, 14, 14);
		String[] icons = {"cut", "cube", "person", "palette"};
		String[] names = {"Edit", "Scene", "Animate", "Color"};
		String[] tips = {"Cut clips, add texts, sound, transitions (1)", "Camera, builds, 3D models, texts, lights, effects, players (2)", "Pose and animate every player and mob (3)",
				"Color, shading and filters (4)"};
		double tw = 74;
		double tx = w / 2 - tw * 2;
		c.round(tx - 2, 5, tw * 4 + 4, 22, 7, Ui.FIELD);
		for (int i = 0; i < 4; i++) {
			double x = tx + i * tw;
			double k = ui.soft("space " + i, space == i);
			boolean over = ui.over(x, 5, tw, 22);
			if (k > 0.01) {
				c.round(x, 7, tw, 18, 5, Ui.alpha(ui.accent, k));
			}
			int col = Ui.mix(over ? Ui.TEXT : Ui.SOFT, ui.onAccent, k);
			double lw = c.width(names[i], 9.5, Canvas.Face.BOLD) + 15;
			c.icon(icons[i], x + (tw - lw) / 2 + 5, 16, 11, col);
			c.text(names[i], x + (tw - lw) / 2 + 15, 16, 9.5, Canvas.Face.BOLD, col);
			ui.tip(tips[i], x, 5, tw, 22);
			if (ui.click("space " + i, x, 5, tw, 22)) {
				go(i);
			}
		}
		if (ui.button("top export", "export", "Export", w - 84, 6, 76, 20, true, true)) {
			GuiExport.open(this);
		}
		if (ui.icon("top photo", "photo", w - 110, 7, 18, false, true, "Thumbnail of this moment")) {
			GuiExport.open(this).thumbnail();
		}
		if (ui.icon("top help", "help", w - 134, 7, 18, false, true, "Shortcuts (F1)")) {
			help();
		}
		if (ui.icon("top more", "settings", w - 158, 7, 18, false, true, "Project and window")) {
			List<Ui.Entry> l = new ArrayList<>();
			l.add(Ui.Entry.head("Size of the controls"));
			for (int pct : new int[] {80, 90, 100, 115, 130}) {
				l.add(Ui.Entry.pick(pct + " %", Math.abs(size - pct / 100.0) < 0.01, () -> {
					size = pct / 100.0;
					writeSizes();
				}));
			}
			l.add(Ui.Entry.gap());
			l.add(Ui.Entry.of("settings", "Project settings", () -> {
				select(null);
				go(EDIT);
			}));
			l.add(Ui.Entry.of("folder", "Show the project file", () -> StudioWorld.show(Studio.file)));
			ui.menu(w - 158, 28, l);
		}
	}

	void go(int to) {
		if (space == to) {
			return;
		}
		space = to;
		timeline.view = to == SCENE || to == ANIMATE ? 1 : 0;
		timeline.picked.clear();
		if (to == SCENE || to == ANIMATE) {
			// both need a recording under the playhead
			Item now = Studio.project.shot(Studio.time) == null ? null : Studio.project.shot(Studio.time).a();
			if (now == null || now.kind != Kind.REWIND) {
				Studio.project.main().stream().filter(i -> i.kind == Kind.REWIND).findFirst().ifPresent(i -> Studio.seek(i.start + Math.min(0.5, i.length / 2)));
			}
			Studio.play(false);
		}
		if (to == ANIMATE && "camera".equals(thing)) {
			thing = null;
		} else if (to == SCENE && thing == null) {
			thing = "camera";
		}
	}

	private long toastFrom;

	private void toast() {
		if (Studio.message == null || Studio.message.isEmpty()) {
			return;
		}
		if (toastFrom != Studio.messageAt) {
			toastFrom = Studio.messageAt;
		}
		double age = (System.currentTimeMillis() - Studio.messageAt) / 1000.0;
		double stay = 2.5 + Studio.message.length() * 0.05;
		if (age > stay + 0.3) {
			return;
		}
		double k = Math.min(1, Math.min(age / 0.15, (stay + 0.3 - age) / 0.3));
		String s = c.fit(Studio.message, c.w * 0.6, 10, Canvas.Face.TEXT);
		double w = c.width(s, 10, Canvas.Face.TEXT) + 24;
		double y = TOP + 10 - (1 - k) * 8;
		c.fade = k;
		c.shadow((c.w - w) / 2, y, w, 24, 14, 0x90000000);
		c.round((c.w - w) / 2, y, w, 24, 7, ui.glass ? Ui.POPUP : 0xF61C1C21);
		c.outline((c.w - w) / 2, y, w, 24, 7, Ui.EDGE);
		c.middle(s, c.w / 2, y + 12, 10, Canvas.Face.TEXT, Ui.TEXT);
		c.fade = 1;
	}

	// ---- what is selected ----

	/** The selected clips, in the order of the project. */
	List<Item> items() {
		List<Item> l = new ArrayList<>();
		for (Item i : Studio.project.items) {
			if (selected.contains(i.id)) {
				l.add(i);
			}
		}
		return l;
	}

	Item item() {
		List<Item> l = items();
		return l.isEmpty() ? null : l.get(0);
	}

	void select(Item i) {
		selected.clear();
		cut = null;
		if (i != null) {
			selected.add(i.id);
		}
		targets = null;
	}

	/** A clip was clicked, not dragged: show it. */
	void focusClip(Item i) {
		if (space == SCENE || space == ANIMATE) {
			if (i.kind != Kind.REWIND) {
				go(EDIT);
			}
		}
	}

	void openClip(Item i) {
		if (Studio.time < i.start || Studio.time >= i.end()) {
			Studio.seek(i.start + 0.001);
		}
		if (i.kind == Kind.REWIND) {
			go(SCENE);
		} else if (i.kind == Kind.TEXT) {
			go(EDIT);
			ui.type("text " + i.id, i.text.text);
		} else if (i.kind == Kind.LOOK) {
			go(COLOR);
		}
	}

	void pickCut(Item i) {
		selected.clear();
		cut = i.id;
		targets = null;
		if (space != EDIT) {
			go(EDIT);
		}
	}

	/** The recording that is worked on in the scene. */
	Item sceneItem() {
		Item i = Studio.live();
		return i != null && i.kind == Kind.REWIND ? i : null;
	}

	/** Its scene, made when something is put into it. */
	Scene scene(boolean make) {
		Item i = sceneItem();
		if (i == null) {
			return null;
		}
		if (i.scene == null && make) {
			i.scene = new Scene();
		}
		return i.scene;
	}

	Scene.Thing picked() {
		Scene s = scene(false);
		return s == null || thing == null ? null : s.thing(thing);
	}

	/** What the keyframe tab talks about, for its empty page. */
	String selectionName() {
		if (space == SCENE || space == ANIMATE) {
			Scene.Thing t = picked();
			return "camera".equals(thing) ? "the camera" : t == null ? null : t.name;
		}
		if (space == COLOR && selected.isEmpty()) {
			return "the film's look";
		}
		return items().isEmpty() ? null : c.fit(item().name, 160, 10, Canvas.Face.BOLD);
	}

	private List<Target> targets;
	private static final Map<String, Param> LOOK = new HashMap<>();
	private static final Map<String, Param> TRANS = new HashMap<>();

	static {
		Look.PARAMS.forEach(p -> LOOK.put(p.id(), p));
		Transition.PARAMS.forEach(p -> TRANS.put(p.id(), p));
	}

	static Target.Of props(Item i) {
		return new Target.Of(i.name, i.props, id -> Items.param(i.kind, id), () -> Studio.time - i.start, t -> t + i.start, t -> t - i.start);
	}

	static Target.Of cutOut(Item i) {
		return new Target.Of(i.name + " · cut-out", i.cut.values, net.veloclient.velo.devbuild.rewind.studio.Cut::param, () -> Studio.time - i.start, t -> t + i.start,
				t -> t - i.start);
	}

	static Target.Of look(Item i) {
		return new Target.Of(i.name + " · look", i.look, LOOK::get, () -> Studio.time - i.start, t -> t + i.start, t -> t - i.start);
	}

	static Target.Of look(StudioProject p) {
		return new Target.Of("Film look", p.look, LOOK::get, () -> Studio.time, t -> t, t -> t);
	}

	static Target.Of cut(Item i, StudioProject p) {
		double over = Math.max(0.01, i.trans.seconds);
		return new Target.Of(i.trans.look.name, i.trans.look.anim, TRANS::get, () -> Math.max(0, Math.min(1, (Studio.time - i.start) / over)),
				t -> i.start + t * over, t -> (t - i.start) / over);
	}

	static Target.Tracks tracks(Item i) {
		return new Target.Tracks(i.name, i.clip, Studio::sceneTimeInClip, t -> Studio.projectOfClip(i, t), t -> Studio.clipOf(i, t));
	}

	static Target.Of thing(Scene.Thing t, Item i) {
		Map<String, Param> m = new HashMap<>();
		t.params().forEach(p -> m.put(p.id(), p));
		return scene(t.name, t.props, m, i);
	}

	static Target.Of scene(String name, Anim a, Map<String, Param> m, Item i) {
		return new Target.Of(name, a, m::get, Studio::sceneTime, t -> Studio.projectTime(i, t), t -> Studio.sceneTime(i, t));
	}

	static Target.Of pose(Scene.Actor a, Item i) {
		return new Target.Of(a.name + " · pose", a.pose, net.veloclient.velo.devbuild.rewind.studio.Poses::param, Studio::sceneTime, t -> Studio.projectTime(i, t),
				t -> Studio.sceneTime(i, t));
	}

	/** Everything whose keyframes the lower panel shows now. */
	List<Target> targets() {
		if (targets != null) {
			return targets;
		}
		List<Target> l = new ArrayList<>();
		StudioProject p = Studio.project;
		if (space == SCENE || space == ANIMATE) {
			Item i = sceneItem();
			Scene.Thing t = picked();
			if (i != null && t != null) {
				if (t instanceof Scene.Actor a) {
					l.add(pose(a, i));
				}
				l.add(thing(t, i));
			} else if (i != null && "camera".equals(thing)) {
				l.add(tracks(i));
			}
		} else if (cut != null) {
			l.add(cut(p.item(cut), p));
		} else {
			for (Item i : items()) {
				if (space != COLOR && i.kind != Kind.LOOK) {
					l.add(props(i));
				}
				if (i.kind.onMain() || i.kind == Kind.LOOK) {
					l.add(look(i));
				}
				if (i.kind == Kind.REWIND && space != COLOR) {
					l.add(tracks(i));
					if (i.cut != null && i.cut.on) {
						l.add(cutOut(i));
					}
				}
			}
			if (space == COLOR && l.isEmpty()) {
				l.add(look(p));
			}
		}
		targets = l;
		return l;
	}

	// ---- what can be done ----

	/** The project was changed by somebody else. */
	void changedOutside() {
		targets = null;
		timeline.picked.clear();
	}

	void undo(int by) {
		Studio.undo(by);
		targets = null;
		timeline.picked.clear();
	}

	void split() {
		StudioProject p = Studio.project;
		double t = Studio.time;
		List<Item> l = items().stream().filter(i -> t > i.start + 0.01 && t < i.end() - 0.01).toList();
		if (l.isEmpty()) {
			// nothing picked under the playhead: the main track, else everything there
			l = p.items.stream().filter(i -> i.lane == 0 && t > i.start + 0.01 && t < i.end() - 0.01).toList();
			if (l.size() > 1) {
				l = List.of(l.get(l.size() - 1));
			}
		}
		if (l.isEmpty()) {
			Studio.say("Put the playhead over a clip to split it");
			return;
		}
		boolean first = true;
		for (Item i : l) {
			Item r = p.split(i, t);
			if (r != null) {
				if (first) {
					selected.clear();
				}
				first = false;
				selected.add(r.id);
			}
		}
		cut = null;
		ui.changed = true;
	}

	void delete() {
		if (timeline.keysPicked()) {
			timeline.deleteKeys();
			return;
		}
		if ((space == SCENE || space == ANIMATE) && selected.isEmpty()) {
			Scene.Thing t = picked();
			if (t != null) {
				scene(false).remove(t);
				thing = space == SCENE ? "camera" : null;
				ui.changed = true;
			}
			return;
		}
		if (cut != null) {
			setTransition(Studio.project.item(cut), null);
			return;
		}
		for (Item i : items()) {
			Studio.project.remove(i);
			ui.changed = true;
		}
		selected.clear();
	}

	void duplicate() {
		if ((space == SCENE || space == ANIMATE) && selected.isEmpty()) {
			Scene.Thing t = picked();
			if (t instanceof Scene.Actor a && !a.extra()) {
				Studio.say("Only added actors can be copied");
			} else if (t != null) {
				thing = scene(true).copy(t, 1.5, 0).id;
				ui.changed = true;
			}
			return;
		}
		List<Item> made = new ArrayList<>();
		for (Item i : items()) {
			Item n = StudioProject.copy(i);
			put(n, i.end(), i.lane);
			made.add(n);
		}
		if (!made.isEmpty()) {
			selected.clear();
			made.forEach(i -> selected.add(i.id));
			ui.changed = true;
		}
	}

	private void put(Item n, double t, int lane) {
		StudioProject p = Studio.project;
		if (lane == 0) {
			p.insertMain(n, t + 0.001);
		} else {
			p.items.add(n);
			p.place(n, t, lane);
		}
	}

	private static List<Item> clipboard = List.of();

	void copy() {
		if (timeline.keysPicked()) {
			timeline.copyKeys();
			clipboard = List.of();
			return;
		}
		if (!items().isEmpty()) {
			clipboard = items().stream().map(StudioProject::copy).toList();
			Studio.say(clipboard.size() == 1 ? "Copied" : clipboard.size() + " clips copied");
		}
	}

	void paste() {
		if (clipboard.isEmpty()) {
			timeline.pasteKeys();
			return;
		}
		double from = clipboard.stream().mapToDouble(i -> i.start).min().orElse(0);
		selected.clear();
		for (Item i : clipboard) {
			Item n = StudioProject.copy(i);
			put(n, Studio.time + (n.lane == 0 ? 0 : i.start - from), n.lane);
			selected.add(n.id);
		}
		ui.changed = true;
	}

	void marker() {
		StudioProject.Marker m = new StudioProject.Marker();
		m.t = Studio.time;
		m.name = "Marker " + (Studio.project.markers.size() + 1);
		Studio.project.markers.add(m);
		ui.changed = true;
	}

	void markerMenu(StudioProject.Marker m, double x, double y) {
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of("flag", "Go to " + m.name, () -> Studio.seek(m.t)));
		l.add(Ui.Entry.of("palette", "Color", () -> ui.color(x, y, m.color, v -> {
			m.color = v;
			ui.changed = true;
		})));
		l.add(Ui.Entry.of("photo", "Thumbnail of this moment", () -> {
			Studio.seek(m.t);
			GuiExport.open(this).thumbnail();
		}));
		l.add(Ui.Entry.gap());
		l.add(Ui.Entry.of("trash", "Delete", () -> {
			Studio.project.markers.remove(m);
			ui.changed = true;
		}));
		ui.menu(x, y, l);
	}

	void clipMenu(Item i, double x, double y, double t) {
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of("cut", "Split here", () -> {
			Item r = Studio.project.split(i, t);
			if (r != null) {
				select(r);
				ui.changed = true;
			}
		}));
		l.add(Ui.Entry.of("copy", "Duplicate", "Ctrl+D", true, this::duplicate));
		l.add(Ui.Entry.of("copy", "Copy", "Ctrl+C", true, this::copy));
		if (i.kind == Kind.REWIND) {
			l.add(Ui.Entry.of("cube", "Open its scene", () -> openClip(i)));
		}
		if (i.kind == Kind.REWIND || i.kind == Kind.VIDEO || i.kind == Kind.AUDIO) {
			l.add(Ui.Entry.of(i.muted ? "sound" : "sound_off", i.muted ? "Sound on" : "Mute", () -> {
				boolean to = !i.muted;
				items().forEach(o -> o.muted = to);
				ui.changed = true;
			}));
		}
		if (i.kind == Kind.VIDEO) {
			l.add(Ui.Entry.of("music", "Put its sound on its own lane", () -> {
				Item a = StudioProject.copy(i);
				a.kind = Kind.AUDIO;
				a.trans = null;
				a.look = new Anim();
				a.inAnim = new StudioProject.InOut();
				a.outAnim = new StudioProject.InOut();
				a.muted = false;
				Studio.project.insertFree(a, i.start, -1);
				i.muted = true;
				ui.changed = true;
			}));
		}
		if (i.kind != Kind.AUDIO) {
			l.add(Ui.Entry.of(i.hidden ? "eye" : "eye_off", i.hidden ? "Show" : "Hide", () -> {
				boolean to = !i.hidden;
				items().forEach(o -> o.hidden = to);
				ui.changed = true;
			}));
		}
		if (i.kind.onMain() && i.kind != Kind.REWIND) {
			l.add(i.lane == 0 ? Ui.Entry.of("layers", "Lay it over the film", () -> {
				double s = i.start;
				i.trans = null;
				Studio.project.items.remove(i);
				Studio.project.insertFree(i, s, 1);
				Studio.project.layout();
				ui.changed = true;
			}) : Ui.Entry.of("video", "Move to the main track", () -> {
				Studio.project.insertMain(i, i.start);
				ui.changed = true;
			}));
		}
		if (i.media != null) {
			l.add(Ui.Entry.of("folder", "Show the file", () -> StudioWorld.show(Studio.media(i.media))));
		}
		l.add(Ui.Entry.gap());
		l.add(Ui.Entry.of("trash", "Delete", "Del", true, this::delete));
		ui.menu(x, y, l);
	}

	/** Every transition there is: the built-in ones and the project's own. */
	static Map<String, Transition> transitions() {
		Map<String, Transition> m = new LinkedHashMap<>();
		Studio.project.transitions.forEach(t -> m.put(t.name, t));
		Transition.builtIn().forEach(m::putIfAbsent);
		return m;
	}

	void cutMenu(Item i, double x, double y) {
		List<Ui.Entry> l = new ArrayList<>();
		if (i.trans != null) {
			l.add(Ui.Entry.of("trash", "Remove the transition", () -> setTransition(i, null)));
			l.add(Ui.Entry.of("copy", "Use it on every cut", () -> everyCut(i.trans.look, i.trans.seconds)));
			l.add(Ui.Entry.gap());
		}
		String[] group = {""};
		transitions().forEach((name, t) -> {
			if (!t.group.equals(group[0])) {
				group[0] = t.group;
				l.add(Ui.Entry.head(t.group));
			}
			l.add(Ui.Entry.pick(name, i.trans != null && i.trans.look.name.equals(name), () -> setTransition(i, t)));
		});
		ui.menu(x, y, l);
	}

	void setTransition(Item i, Transition t) {
		if (i == null) {
			return;
		}
		if (t == null) {
			i.trans = null;
			cut = null;
		} else {
			double s = t.seconds > 0 ? t.seconds : i.trans == null ? 0.6 : i.trans.seconds;
			i.trans = new StudioProject.Trans();
			i.trans.look = t.copy();
			i.trans.seconds = s;
			pickCut(i);
		}
		Studio.project.layout();
		ui.changed = true;
		if (t != null) {
			show(i);
		}
	}

	/** Plays the cut once, so that it is seen right away. */
	void show(Item i) {
		Studio.seek(Math.max(0, i.start - 0.4));
		Studio.play(true);
		stopAt = i.start + i.trans.seconds + 0.4;
	}

	double stopAt = Double.NaN;

	void everyCut(Transition t, double seconds) {
		Item last = null;
		for (Item o : Studio.project.main()) {
			if (last != null) {
				o.trans = new StudioProject.Trans();
				o.trans.look = t.copy();
				o.trans.seconds = seconds;
			}
			last = o;
		}
		Studio.project.layout();
		ui.changed = true;
	}

	void addMenu(double x, double y) {
		double at = Double.isNaN(addMenuAt) ? Studio.time : addMenuAt;
		addMenuAt = Double.NaN;
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of("folder", "Files..", () -> pickFiles(files -> files.forEach(f -> add(f, at, false)))));
		l.add(Ui.Entry.of("title", "Text", () -> dropAt(TypeStyle.designs().get(0), at, false, 1)));
		l.add(Ui.Entry.of("timer", "Stopwatch", () -> {
			dropAt(TypeStyle.designs().get(0), at, false, 1);
			Item i = item();
			if (i != null && i.kind == Kind.TEXT) {
				i.text.text = "{stopwatch}";
				i.name = "Stopwatch";
				i.length = 10;
				Studio.project.place(i, i.start, i.lane);
				Studio.commit();
			}
		}));
		l.add(Ui.Entry.of("wand", "Look over the film", () -> dropAt(new LookPick("Look", Map.of()), at, false, 1)));
		l.add(Ui.Entry.of("palette", "Colored area", () -> dropAt(new ColorPick(), at, false, 1)));
		l.add(Ui.Entry.of("flag", "Marker", () -> {
			Studio.seek(at);
			marker();
		}));
		if (!clipboard.isEmpty()) {
			l.add(Ui.Entry.gap());
			l.add(Ui.Entry.of("save", "Paste", "Ctrl+V", true, () -> {
				Studio.seek(at);
				paste();
			}));
		}
		ui.menu(x, y, l);
	}

	static void pickFiles(java.util.function.Consumer<List<Path>> to) {
		StudioWorld.pick("Add to the project", true, to);
	}

	void add(Path f, double t, boolean main) {
		Kind k = Studio.kindOf(f);
		boolean onMain = main || (k == Kind.VIDEO || k == Kind.IMAGE) && Studio.project.main().isEmpty();
		Studio.add(f, t, onMain, this::select);
	}

	/** Files dragged in from outside. */
	void files(List<Path> files) {
		if (Studio.project == null) {
			home.files(files);
			return;
		}
		boolean main = true;
		for (Path f : files) {
			if (f.toString().endsWith(".vstudio.json")) {
				Studio.openProject(f);
				return;
			}
			if (ModelFiles.ENDINGS.contains(ModelFiles.ending(f))) {
				library.model(f, null);
				continue;
			}
			library.remember(f);
			add(f, -1, main && Studio.kindOf(f) != Kind.IMAGE);
		}
	}

	// ---- dragging out of the library ----

	/** Lets something be picked up; true when it was only clicked. */
	boolean source(String id, double x, double y, double w, double h, Object what, String name) {
		boolean held = ui.hold(id, x, y, w, h);
		if (held && ui.moved && payload == null && !ui.released[0]) {
			payload = what;
			payloadName = name;
		}
		return held && ui.released[0] && !ui.moved;
	}

	Kind payloadKind() {
		return payload instanceof Path p ? Studio.kindOf(p) : payload instanceof LookPick ? Kind.LOOK : payload instanceof ColorPick ? Kind.COLOR : Kind.TEXT;
	}

	boolean payloadMain() {
		Kind k = payloadKind();
		return k != null && k.onMain();
	}

	void dropAt(Object what, double t, boolean main, int lane) {
		if (what instanceof Path f) {
			Studio.add(f, t, main, i -> {
				if (!main && i.lane != lane && lane != 0 && Integer.signum(lane) == Integer.signum(i.lane)) {
					Studio.project.place(i, t, lane);
					Studio.commit();
				}
				select(i);
			});
			return;
		}
		Item i = null;
		if (what instanceof TypeStyle.Design d) {
			i = Studio.addTitle(t, d);
		} else if (what instanceof LookPick l) {
			i = Studio.addLook(t, l.name, l.values);
		} else if (what instanceof ColorPick) {
			i = Studio.addColor(t, main);
		}
		if (i != null) {
			if (!main && lane > 0 && lane != i.lane) {
				Studio.project.place(i, t, lane);
				Studio.commit();
			}
			select(i);
			// not invisible at the very start of its way in
			double there = i.start + i.inAnim.seconds;
			if (i.kind == Kind.TEXT && !"None".equals(i.inAnim.name) && !Studio.playing && Studio.time >= i.start - 0.01 && Studio.time < there && there < i.end()) {
				Studio.seek(there);
			}
			if (space == SCENE || space == ANIMATE) {
				go(EDIT);
			}
		}
	}

	// ---- keyboard ----

	private void shortcuts() {
		if (!Double.isNaN(stopAt) && (Studio.time >= stopAt || !Studio.playing)) {
			if (Studio.time >= stopAt) {
				Studio.play(false);
			}
			stopAt = Double.NaN;
		}
		if (ui.focus != null || ui.popup() || StudioExport.active() || GuiVoice.mic != null) {
			return;
		}
		StudioProject p = Studio.project;
		for (int k : List.copyOf(ui.keys)) {
			if (ui.ctrl) {
				if (k == Keys.letter('Z')) {
					undo(ui.shift ? 1 : -1);
				} else if (k == Keys.letter('Y')) {
					undo(1);
				} else if (k == Keys.letter('D')) {
					duplicate();
				} else if (k == Keys.letter('C')) {
					copy();
				} else if (k == Keys.letter('V')) {
					paste();
				} else if (k == Keys.letter('X')) {
					copy();
					delete();
				} else if (k == Keys.letter('A')) {
					p.items.forEach(i -> selected.add(i.id));
				} else if (k == Keys.letter('E')) {
					GuiExport.open(this);
				}
				continue;
			}
			double step = ui.shift ? 1 : 1.0 / p.fps;
			if (k == Keys.SPACE) {
				if (!Studio.playing && Studio.time >= p.length() - 0.02) {
					Studio.seek(0);
				}
				Studio.play(!Studio.playing);
			} else if (k == Keys.LEFT || k == Keys.RIGHT) {
				Studio.play(false);
				Studio.seek(Math.max(0, Math.min(p.length(), Math.round((Studio.time + (k == Keys.LEFT ? -step : step)) * p.fps) / (double) p.fps)));
				timeline.show(Studio.time);
			} else if (k == Keys.UP || k == Keys.DOWN) {
				jump(k == Keys.UP ? -1 : 1);
			} else if (k == Keys.HOME) {
				Studio.seek(0);
				timeline.show(0);
			} else if (k == Keys.END) {
				Studio.seek(p.length());
				timeline.show(p.length());
			} else if (k == Keys.DELETE || k == Keys.BACKSPACE) {
				delete();
			} else if (k == Keys.letter('S') && !preview.flying()) {
				split();
			} else if (k == Keys.letter('M')) {
				marker();
			} else if (k == Keys.letter('F')) {
				full = !full;
			} else if (k == Keys.letter('Z') && ui.shift) {
				timeline.fit();
			} else if (k == Keys.F1) {
				help();
			} else if (k == Keys.ESCAPE) {
				if (full) {
					full = false;
				} else if (part != null) {
					part = null;
				} else if (!selected.isEmpty() || cut != null) {
					select(null);
				}
			} else if (timeline.key(k)) {
				continue;
			} else {
				for (int n = 1; n <= 4; n++) {
					if (k == Keys.digit(n)) {
						go(n - 1);
					}
				}
			}
		}
	}

	/** To the next cut, marker or clip edge. */
	private void jump(int dir) {
		double best = Double.NaN;
		for (double t : Studio.project.snaps(null)) {
			if (dir > 0 ? t > Studio.time + 0.005 && !(t >= best) : t < Studio.time - 0.005 && !(t <= best)) {
				best = t;
			}
		}
		if (!Double.isNaN(best)) {
			Studio.seek(best);
			timeline.show(best);
		}
	}

	private void help() {
		String[][] keys = {{"Space", "Play / pause"}, {"← →", "One frame (Shift: a second)"}, {"↑ ↓", "To the last / next cut"}, {"S", "Split at the playhead"}, {"B", "Blade: cut where you click"},
				{"Del", "Delete"}, {"Ctrl D", "Duplicate"}, {"Ctrl C / V", "Copy / paste clips or keyframes"}, {"Ctrl Z / Y", "Undo / redo"}, {"M", "Marker"},
				{"N", "Snapping on / off"}, {"F", "Full preview"}, {"1 – 4", "Edit, Scene, Animate, Color"}, {"Ctrl wheel", "Zoom the timeline"},
				{"Shift wheel", "Move the timeline"}, {"Right mouse in the preview", "Fly: look around, W A S D, Space, Shift"}, {"Right click", "More for everything"},
				{"Shift drag a number", "Fine steps"}, {"Ctrl E", "Export"}};
		ui.open(new Ui.Popup() {
			{
				modal = true;
				w = 380;
				h = 44 + keys.length * 17 + 10;
				x = (c.w - w) / 2;
				y = (c.h - h) / 2;
			}

			@Override
			void draw(Ui u) {
				c.shadow(x, y, w, h, 24, 0xA0000000);
				c.round(x, y, w, h, 10, ui.glass ? Ui.POPUP : 0xFF18181C);
				c.outline(x, y, w, h, 10, Ui.EDGE);
				c.text("Shortcuts", x + 16, y + 20, 13, Canvas.Face.TITLE, Ui.TEXT);
				if (u.icon("help close", "close", x + w - 28, y + 10, 18, false, true, null)) {
					u.close(this);
				}
				for (int i = 0; i < keys.length; i++) {
					double cy = y + 48 + i * 17;
					c.text(keys[i][0], x + 16, cy, 9, Canvas.Face.BOLD, u.accent);
					c.text(keys[i][1], x + 150, cy, 9, Canvas.Face.TEXT, Ui.SOFT);
				}
			}
		});
	}

	/** After a mistake in the middle of a frame: nothing half done stays. */
	void recover() {
		payload = null;
		ui.recover();
		c.dispose();
	}

	void dispose() {
		thumbs.dispose();
		library.dispose();
		c.dispose();
		GuiExport.shown = false;
	}
}

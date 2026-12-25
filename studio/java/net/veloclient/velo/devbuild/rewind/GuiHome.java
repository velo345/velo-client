package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The studio's start page: recordings, projects and what was made of them. */
final class GuiHome {

	private static final Pattern TICKS = Pattern.compile("\"ticks\":\\s*(\\d+)");
	private static final Pattern SERVER = Pattern.compile("\"server\":\\s*\"([^\"]*)\"");
	private static final String[] TABS = {"Recordings", "Projects", "Videos", "Thumbnails"};
	private static final String[] ICONS = {"rewind", "layers", "video", "photo"};

	private record Card(Path file, String name, long time, long size, double seconds, String note, Path picture, boolean edited) {
	}

	private static volatile List<List<Card>> cards = List.of(List.of(), List.of(), List.of(), List.of());
	private static volatile boolean scanning;
	private static volatile boolean scanned;
	private static int tab;

	private final StudioGui gui;
	private final Ui ui;
	private final Canvas c;
	private String find = "";

	GuiHome(StudioGui gui) {
		this.gui = gui;
		ui = gui.ui;
		c = gui.c;
		refresh();
	}

	void refresh() {
		if (scanning) {
			return;
		}
		scanning = true;
		Path dir = Studio.folder();
		Thread t = new Thread(() -> {
			try {
				cards = List.of(list(dir, ".vrewind"), list(dir.resolve("projects"), ".vstudio.json"), list(dir.resolve("exports"), ".mp4", ".mkv", ".webm", ".mov"),
						list(dir.resolve("thumbnails"), ".png", ".jpg"));
			} finally {
				scanned = true;
				scanning = false;
			}
		}, "Velo Studio files");
		t.setDaemon(true);
		t.start();
	}

	private static List<Card> list(Path dir, String... ends) {
		List<Card> l = new ArrayList<>();
		if (!Files.isDirectory(dir)) {
			return l;
		}
		try (Stream<Path> files = Files.list(dir)) {
			for (Path f : files.toList()) {
				String n = f.getFileName().toString();
				for (String e : ends) {
					if (n.toLowerCase(Locale.ROOT).endsWith(e)) {
						try {
							l.add(card(f, n.substring(0, n.length() - e.length())));
						} catch (Exception ex) {
							Studio.LOG.debug("Skipping {}", f, ex);
						}
						break;
					}
				}
			}
		} catch (Exception e) {
			Studio.LOG.debug("Couldn't list {}", dir, e);
		}
		l.sort(Comparator.comparingLong(Card::time).reversed());
		return l;
	}

	private static Card card(Path f, String name) throws Exception {
		String n = f.toString();
		long time = Files.getLastModifiedTime(f).toMillis();
		long size = Files.size(f);
		if (n.endsWith(".vrewind")) {
			double seconds = 0;
			String server = "";
			try (RewindReader r = new RewindReader(f)) {
				Matcher m = TICKS.matcher(r.meta());
				if (m.find()) {
					seconds = Integer.parseInt(m.group(1)) / 20.0;
				}
				Matcher s = SERVER.matcher(r.meta());
				if (s.find()) {
					server = s.group(1);
				}
			} catch (Exception e) {
				server = "Can't be read";
			}
			return new Card(f, name, time, size, seconds, server, GuiThumbs.poster(f), Files.exists(Studio.fileFor(f)));
		}
		if (n.endsWith(".vstudio.json")) {
			StudioProject p = StudioProject.load(f);
			Path pic = null;
			for (Item i : p.main()) {
				if (i.media != null && i.kind != Kind.AUDIO) {
					pic = i.kind == Kind.REWIND ? GuiThumbs.poster(Studio.media(i.media)) : Studio.media(i.media);
					break;
				}
			}
			return new Card(f, p.name == null || p.name.isBlank() ? name : p.name, time, size, p.length(), p.items.size() + (p.items.size() == 1 ? " clip" : " clips"), pic, true);
		}
		return new Card(f, name, time, size, 0, "", f, false);
	}

	/** Files dragged in: a new project with them, or the project itself. */
	void files(List<Path> files) {
		for (Path f : files) {
			if (f.toString().endsWith(".vstudio.json")) {
				Studio.openProject(f);
				return;
			}
		}
		if (files.stream().anyMatch(f -> Studio.kindOf(f) != null)) {
			Studio.newProject();
			gui.files(files);
		}
	}

	void draw(double x, double y, double w, double h) {
		c.rect(x, y, w, h, Ui.BG);
		if (ui.glass) {
			// soft light for the glass to lie on
			c.gradient(x, y, w, h, Ui.alpha(ui.accent, 0.2), Ui.alpha(ui.accent, 0.04), Ui.alpha(ui.accent, 0.12), Ui.alpha(ui.accent, 0.02));
		} else {
			c.down(x, y, w, 150, Ui.alpha(ui.accent, 0.09), 0x00000000);
		}
		double pad = Math.max(24, (w - 1180) / 2);
		if (ui.icon("home back", "back", x + pad - 6, y + 22, 24, false, true, "Back to the game menu") && gui.leave != null) {
			gui.leave.run();
			return;
		}
		c.text("Rewind Studio", x + pad + 28, y + 34, 21, Canvas.Face.TITLE, Ui.TEXT);
		if (ui.button("home new", "plus", "New project", x + w - pad - 108, y + 23, 108, 23, true, true)) {
			Studio.newProject();
			return;
		}
		if (ui.button("home files", "folder", "Open files", x + w - pad - 212, y + 23, 98, 23, false, true)) {
			StudioWorld.pick("Open in the studio", true, this::files);
		}
		double tx = x + pad;
		double ty = y + 66;
		List<List<Card>> all = cards;
		for (int i = 0; i < 4; i++) {
			String n = TABS[i];
			String count = String.valueOf(all.get(i).size());
			double tw = c.width(n, 10.5, Canvas.Face.BOLD) + c.width(count, 8.5, Canvas.Face.TEXT) + 36;
			boolean over = ui.over(tx, ty, tw, 24);
			double k = ui.soft("home tab " + i, tab == i);
			c.round(tx, ty, tw, 24, 7, Ui.mix(over ? Ui.HOVER : 0x00FFFFFF, Ui.alpha(ui.accent, 0.2), k));
			int col = Ui.mix(over ? Ui.TEXT : Ui.SOFT, ui.accent, k);
			c.icon(ICONS[i], tx + 13, ty + 12, 11, col);
			double at = tx + 24 + c.text(n, tx + 24, ty + 12, 10.5, Canvas.Face.BOLD, Ui.mix(Ui.SOFT, Ui.TEXT, Math.max(k, over ? 1 : 0)));
			c.text(count, at + 5, ty + 12.3, 8.5, Ui.DIM);
			if (ui.click("home tab " + i, tx, ty, tw, 24)) {
				tab = i;
				ui.scrollTo("home", 0);
			}
			tx += tw + 5;
		}
		String s = ui.field("home find", find, "Search", x + w - pad - 190, ty + 1, 190, 22, true);
		if (s != null) {
			find = s;
		}
		double top = ty + 36;
		double left = y + h - top;
		List<Card> l = new ArrayList<>();
		for (Card q : all.get(tab)) {
			if ((q.name + " " + q.note).toLowerCase(Locale.ROOT).contains(find.strip().toLowerCase(Locale.ROOT))) {
				l.add(q);
			}
		}
		double inner = w - pad * 2;
		int cols = (int) Math.max(2, Math.floor((inner + 14) / 232));
		double cw = (inner - (cols - 1) * 14) / cols;
		double pic = cw * 9 / 16;
		double ch = pic + 42;
		double off = ui.scroll("home", x, top, w, left, (l.size() + cols - 1) / cols * (ch + 14) + 24);
		c.clip(x, top, w, left);
		for (int i = 0; i < l.size(); i++) {
			double cx = x + pad + i % cols * (cw + 14);
			double cy = top + 4 + i / cols * (ch + 14) - off;
			if (c.visible(cx, cy, cw, ch)) {
				card(l.get(i), cx, cy, cw, pic, ch);
				if (Studio.project != null) {
					break;
				}
			}
		}
		if (l.isEmpty() && scanned) {
			double my = top + left / 2 - 30;
			c.icon(ICONS[tab], x + w / 2, my - 22, 24, Ui.DIM);
			String[] none = {"No recordings yet", "No projects yet", "No videos yet", "No thumbnails yet"};
			String[] how = {"Turn on Velo Rewind in the mods menu and play - or drag a recording in here", "A project joins recordings, videos, pictures, texts and music",
					"Export a project and it shows up here", "The camera button at the top of the editor makes one"};
			c.middle(find.isBlank() ? none[tab] : "Nothing found", x + w / 2, my + 4, 13, Canvas.Face.TITLE, Ui.TEXT);
			if (find.isBlank()) {
				c.middle(how[tab], x + w / 2, my + 21, 9.5, Canvas.Face.TEXT, Ui.SOFT);
			}
		}
		c.unclip();
		ui.bars();
	}

	private void card(Card q, double x, double y, double w, double pic, double h) {
		boolean over = ui.over(x, y, w, h);
		double k = ui.soft("card " + q.file, over);
		c.round(x, y, w, h, 8, Ui.mix(Ui.RAISED, Ui.HOVER, k));
		if (ui.glass) {
			c.outline(x, y, w, h, 8, c.pixel(), Ui.mix(0x1CFFFFFF, 0x50FFFFFF, k));
		}
		boolean shown = false;
		if (q.picture != null && (!q.picture.getFileName().toString().endsWith(".png") || Files.exists(q.picture))) {
			GuiThumbs.Pic p = gui.thumbs.get(q.picture, tab == 2 ? 1 : 0);
			if (p != null && p.ready()) {
				gui.thumbs.cover(p, x + 4, y + 4, w - 8, pic - 4, 0xFFFFFFFF);
				shown = true;
			}
		}
		if (!shown) {
			c.gradient(x + 4, y + 4, w - 8, pic - 4, 0xFF23232B, 0xFF1A1A20, 0xFF131317, 0xFF1C1C24);
			c.icon(ICONS[tab], x + w / 2, y + pic / 2 + 2, 22, Ui.alpha(0xFFFFFFFF, 0.16 + 0.12 * k));
		}
		if (q.seconds > 0) {
			String t = GuiTimeline.label(q.seconds, 1);
			double tw = c.width(t, 8.5, Canvas.Face.MONO) + 8;
			c.round(x + w - 9 - tw, y + pic - 17, tw, 13, 3, 0xD0101014);
			c.middle(t, x + w - 9 - tw / 2, y + pic - 10.5, 8.5, Canvas.Face.MONO, Ui.TEXT);
		}
		if (k > 0.01) {
			c.outline(x, y, w, h, 8, 1.3, Ui.alpha(ui.accent, k));
		}
		c.text(c.fit(q.name, w - 34, 10, Canvas.Face.BOLD), x + 9, y + pic + 13, 10, Canvas.Face.BOLD, Ui.TEXT);
		String note = new SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH).format(new Date(q.time)) + "  ·  " + size(q.size) + (q.note.isBlank() ? "" : "  ·  " + q.note);
		c.text(c.fit(note, w - 18, 8.2, Canvas.Face.TEXT), x + 9, y + pic + 28, 8.2, Ui.DIM);
		if (tab == 0 && q.edited) {
			c.circle(x + w - 27, y + pic + 13, 2.4, ui.accent);
			ui.tip("Has edits", x + w - 32, y + pic + 8, 10, 10);
		}
		if (ui.icon("card more " + q.file, "more", x + w - 22, y + pic + 5, 16, false, true, null) || ui.rightClick(x, y, w, h)) {
			menu(q);
			return;
		}
		if (ui.click("card " + q.file, x, y, w, h)) {
			open(q);
		}
	}

	private void open(Card q) {
		gui.go(StudioGui.EDIT);
		switch (tab) {
			case 0 -> Studio.openRecording(q.file);
			case 1 -> Studio.openProject(q.file);
			default -> StudioWorld.open(q.file);
		}
	}

	private static String size(long b) {
		return b > 1 << 30 ? String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0) : b > 1 << 20 ? String.format(Locale.ROOT, "%.1f MB", b / 1048576.0) : Math.max(1, b / 1024) + " KB";
	}

	private void menu(Card q) {
		List<Ui.Entry> l = new ArrayList<>();
		l.add(Ui.Entry.of(tab < 2 ? "cut" : "play", tab < 2 ? "Edit" : "Open", () -> open(q)));
		if (tab != 1) {
			l.add(Ui.Entry.of("plus", "New project with it", () -> {
				Studio.newProject();
				gui.files(List.of(q.file));
			}));
		}
		l.add(Ui.Entry.of("folder", "Show in the folder", () -> StudioWorld.show(q.file)));
		l.add(Ui.Entry.of("title", "Rename..", () -> ui.open(new Rename(q))));
		if (tab == 0 && q.edited) {
			l.add(Ui.Entry.of("undo", "Forget its edits..", () -> ui.ask("Forget the edits?", "The recording itself stays. Cuts, texts, poses and everything else made in the studio are gone.", "Forget them", () -> {
				delete(Studio.fileFor(q.file));
				refresh();
			})));
		}
		l.add(Ui.Entry.gap());
		l.add(Ui.Entry.of("trash", "Delete..", () -> ui.ask("Delete " + q.name + "?", tab == 1 ? "Only the project - recordings and videos in it stay." : "The file is deleted for good.", "Delete", () -> {
			delete(q.file);
			if (q.file.toString().endsWith(".vrewind")) {
				delete(Studio.fileFor(q.file));
				delete(GuiThumbs.poster(q.file));
				StudioStrips.moved(q.file, null);
			}
			refresh();
		})));
		ui.menu(ui.mx, ui.my, l);
	}

	private static void delete(Path f) {
		try {
			Files.deleteIfExists(f);
		} catch (Exception e) {
			Studio.say("Couldn't delete it: " + e.getMessage());
		}
	}

	private final class Rename extends Ui.Popup {
		private final Card card;
		private String name;

		Rename(Card card) {
			this.card = card;
			name = card.name;
			modal = true;
			w = 280;
			h = 92;
			x = (c.w - w) / 2;
			y = (c.h - h) / 2;
		}

		@Override
		void draw(Ui u) {
			c.text("Rename", x + 14, y + 17, 12, Canvas.Face.TITLE, Ui.TEXT);
			if (fresh) {
				u.type("rename", name);
			}
			String n = u.field("rename", name, "Name", x + 14, y + 31, w - 28, 21, true);
			if (n != null) {
				name = n;
			}
			if (u.button("rename no", null, "Cancel", x + w - 150, y + 62, 64, 20, false, true)) {
				u.close(this);
			}
			if (u.button("rename yes", null, "Rename", x + w - 80, y + 62, 66, 20, true, !name.isBlank()) || u.keys.contains(net.veloclient.velo.client.util.Keys.ENTER)) {
				run();
				u.close(this);
			}
		}

		private void run() {
			String clean = name.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
			if (clean.isBlank() || clean.equals(card.name)) {
				return;
			}
			try {
				if (tab == 1) {
					StudioProject p = StudioProject.load(card.file);
					p.name = clean;
					p.save(card.file);
				} else {
					String old = card.file.getFileName().toString();
					Path to = card.file.resolveSibling(clean + old.substring(old.lastIndexOf('.')));
					if (Files.exists(to)) {
						Studio.say("There is already one with this name");
						return;
					}
					Files.move(card.file, to);
					if (tab == 0) {
						move(Studio.fileFor(card.file), Studio.fileFor(to));
						move(GuiThumbs.poster(card.file), GuiThumbs.poster(to));
						StudioStrips.moved(card.file, to);
						// its own project points at the file
						Path own = Studio.fileFor(to);
						if (Files.exists(own)) {
							StudioProject p = StudioProject.load(own);
							for (Item i : p.items) {
								if (i.media != null && Studio.media(i.media).getFileName().equals(card.file.getFileName())) {
									i.media = to.toString();
								}
							}
							p.save(own);
						}
					}
				}
			} catch (Exception e) {
				Studio.say("Couldn't rename it: " + e.getMessage());
			}
			refresh();
		}

		private static void move(Path a, Path b) throws java.io.IOException {
			if (Files.exists(a)) {
				Files.move(a, b);
			}
		}
	}
}

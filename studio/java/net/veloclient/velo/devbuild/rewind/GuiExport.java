package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.StudioProject;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Making the video or a thumbnail: what size, then how far it is, then the finished file. */
final class GuiExport extends Ui.Popup {

	static boolean shown;
	private static GuiExport now;
	private static int size = 1;
	private static int quality = 1;
	private static int rate = -1;
	private static int shotSize;

	private static final int[] LINES = {720, 1080, 1440, 2160};
	private static final int[] RATES = {24, 30, 60, 120};

	private final StudioGui gui;
	private final Canvas c;
	private boolean still;
	private Object picture;
	private BufferedImage from;
	private int pw;
	private int ph;

	private GuiExport(StudioGui gui) {
		this.gui = gui;
		c = gui.c;
		modal = true;
		w = 470;
		h = 292;
	}

	static GuiExport open(StudioGui gui) {
		if (shown && now != null && now.gui == gui) {
			return now;
		}
		Studio.play(false);
		now = new GuiExport(gui);
		shown = true;
		if (StudioExport.state == StudioExport.State.DONE || StudioExport.state == StudioExport.State.FAILED) {
			StudioExport.reset();
		}
		gui.ui.open(now);
		return now;
	}

	void thumbnail() {
		still = true;
	}

	@Override
	void closed(Ui ui) {
		shown = false;
		now = null;
		c.free(picture);
		picture = null;
		from = null;
		if (!StudioExport.active()) {
			StudioExport.reset();
		}
	}

	private static int even(double v) {
		return Math.max(2, (int) Math.round(v / 2) * 2);
	}

	/** The project's format with that many lines on its short side. */
	private static int[] pixels(int lines) {
		StudioProject p = Studio.project;
		double k = lines / (double) Math.min(p.width, p.height);
		return new int[] {even(p.width * k), even(p.height * k)};
	}

	@Override
	void draw(Ui ui) {
		x = (c.w - w) / 2;
		y = (c.h - h) / 2;
		if (Studio.project == null) {
			ui.close(this);
			return;
		}
		StudioExport.State s = StudioExport.state;
		if (s == StudioExport.State.IDLE) {
			choose(ui);
		} else if (s == StudioExport.State.DONE) {
			done(ui);
		} else if (s == StudioExport.State.FAILED) {
			failed(ui);
		} else {
			running(ui);
		}
	}

	private void title(Ui ui, String t, boolean close) {
		c.text(t, x + 18, y + 22, 14, Canvas.Face.TITLE, Ui.TEXT);
		if (close && ui.icon("ex close", "close", x + w - 30, y + 12, 20, false, true, null)) {
			ui.close(this);
		}
	}

	private int row(Ui ui, String id, String label, List<String> names, int now, double ry) {
		c.text(label, x + 18, ry + 11, 9.5, Ui.SOFT);
		int k = ui.segments(id, names, now, x + 108, ry, w - 126, 22);
		return k >= 0 ? k : now;
	}

	private void choose(Ui ui) {
		title(ui, "Export", true);
		int k = ui.segments("ex what", List.of("Video", "Thumbnail"), still ? 1 : 0, x + 18, y + 40, w - 36, 24);
		if (k >= 0) {
			still = k == 1;
		}
		StudioProject p = Studio.project;
		double ry = y + 78;
		if (still) {
			List<String> n = new ArrayList<>();
			for (int l : LINES) {
				int[] q = pixels(l);
				n.add(q[0] + " x " + q[1]);
			}
			shotSize = row(ui, "ex shot", "Size", n, shotSize, ry);
			ry += 34;
			c.text("Moment", x + 18, ry + 11, 9.5, Ui.SOFT);
			double to = ui.slide("ex at", Studio.time / Math.max(0.01, p.length()), x + 112, ry + 11, w - 200);
			if (!Double.isNaN(to)) {
				Studio.seek(to * p.length());
			}
			c.right(GuiTimeline.label(Studio.time, 0.01), x + w - 18, ry + 11, 9.5, Canvas.Face.MONO, Ui.TEXT);
			ry += 32;
			for (String q : c.wrap("The picture of this moment in full sharpness, with texts, filters and everything. Saved as PNG in velo-rewind/thumbnails. "
					+ "YouTube takes up to 2 MB - 1280 x 720 always fits.", w - 36, 9, Canvas.Face.TEXT)) {
				c.text(q, x + 18, ry + 6, 9, Ui.DIM);
				ry += 13;
			}
			if (ui.button("ex go", "photo", "Save the picture", x + w - 146, y + h - 40, 128, 26, true, p.length() > 0)) {
				int[] q = pixels(LINES[shotSize]);
				StudioExport.thumbnail(q[0], q[1], Studio.time);
			}
			return;
		}
		List<String> n = new ArrayList<>();
		for (int l : LINES) {
			n.add(l == 2160 ? "4K" : l + "p");
		}
		size = row(ui, "ex size", "Size", n, size, ry);
		ry += 32;
		if (rate < 0) {
			rate = p.fps >= 90 ? 3 : p.fps >= 45 ? 2 : p.fps >= 28 ? 1 : 0;
		}
		rate = row(ui, "ex rate", "Frames a second", List.of("24", "30", "60", "120"), rate, ry);
		ry += 32;
		quality = row(ui, "ex quality", "Quality", List.of("Small file", "Good", "Best"), quality, ry);
		ry += 38;
		int[] q = pixels(LINES[size]);
		double mbit = new double[] {5, 12, 30}[quality] * Math.pow(q[0] * (double) q[1] / 2073600, 0.8) * Math.pow(RATES[rate] / 60.0, 0.6);
		c.text(q[0] + " x " + q[1] + "  ·  " + GuiTimeline.label(p.length(), 1) + "  ·  about " + Math.max(1, Math.round(mbit * p.length() / 8)) + " MB", x + 18, ry + 4, 9.5, Canvas.Face.MONO, Ui.TEXT);
		c.text("Every frame is drawn on its own, so nothing stutters - however slow the PC is.", x + 18, ry + 20, 9, Ui.DIM);
		if (ui.button("ex go", "export", "Export", x + w - 118, y + h - 40, 100, 26, true, p.length() > 0)) {
			StudioExport.start(q[0], q[1], RATES[rate], quality);
		}
	}

	private void show(double px, double py, double mw, double mh) {
		BufferedImage i = StudioExport.preview;
		if (i != null && i != from) {
			from = i;
			picture = c.upload(picture, i);
			pw = i.getWidth();
			ph = i.getHeight();
		}
		c.round(px, py, mw, mh, 6, 0xFF08080A);
		if (picture != null && pw > 0) {
			double k = Math.min(mw / pw, mh / ph);
			c.picture(picture, px + (mw - pw * k) / 2, py + (mh - ph * k) / 2, pw * k, ph * k, 0, 0, 1, 1, 0xFFFFFFFF);
		}
	}

	private void running(Ui ui) {
		title(ui, still ? "Making the picture" : "Exporting", false);
		show(x + 18, y + 38, w - 36, 178);
		double p = StudioExport.progress();
		c.round(x + 18, y + 226, w - 36, 6, 3, Ui.FIELD);
		c.round(x + 18, y + 226, Math.max(6, (w - 36) * p), 6, 3, ui.accent);
		String t = StudioExport.framesTotal() > 1 ? StudioExport.framesDone() + " / " + StudioExport.framesTotal() + " frames" : StudioExport.message;
		double left = StudioExport.left();
		if (left > 0 && StudioExport.framesTotal() > 1) {
			t += "  ·  " + GuiTimeline.label(left, 1) + " left";
		}
		c.text(Math.round(p * 100) + " %", x + 18, y + 249, 11, Canvas.Face.BOLD, Ui.TEXT);
		c.text(t, x + 58, y + 249, 9, Ui.SOFT);
		if (ui.button("ex stop", "close", "Cancel", x + w - 98, y + h - 38, 80, 24, false, true)) {
			StudioExport.cancel();
		}
	}

	private void done(Ui ui) {
		title(ui, "Done", true);
		show(x + 18, y + 38, w - 36, 178);
		String n = StudioExport.output == null ? "" : StudioExport.output.getFileName().toString();
		c.icon("check", x + 25, y + 234, 13, Ui.GOOD);
		c.text(c.fit(n, w - 60, 10, Canvas.Face.BOLD), x + 38, y + 234, 10, Canvas.Face.BOLD, Ui.TEXT);
		if (StudioExport.output != null) {
			if (ui.button("ex open", "play", still ? "Open" : "Watch", x + w - 98, y + h - 38, 80, 24, true, true)) {
				StudioWorld.open(StudioExport.output);
			}
			if (ui.button("ex folder", "folder", "Show in the folder", x + w - 236, y + h - 38, 130, 24, false, true)) {
				StudioWorld.show(StudioExport.output);
			}
		}
		if (ui.button("ex again", "undo", "Another one", x + 18, y + h - 38, 100, 24, false, true)) {
			StudioExport.reset();
		}
	}

	private void failed(Ui ui) {
		title(ui, "That didn't work", true);
		double ry = y + 52;
		for (String q : c.wrap(StudioExport.message == null ? "" : StudioExport.message, w - 36, 9.5, Canvas.Face.TEXT)) {
			c.text(q, x + 18, ry, 9.5, Ui.SOFT);
			ry += 14;
		}
		if (ui.button("ex again", "undo", "Back", x + w - 98, y + h - 38, 80, 24, true, true)) {
			StudioExport.reset();
		}
	}

}

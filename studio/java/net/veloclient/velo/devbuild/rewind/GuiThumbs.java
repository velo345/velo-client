package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small pictures of media files: read in the background, kept while they are looked at. */
final class GuiThumbs {

	private static final int MOST = 220;

	static final class Pic {
		volatile BufferedImage image;
		volatile boolean failed;
		Object handle;
		int w = 16;
		int h = 9;

		boolean ready() {
			return image != null || handle != null;
		}
	}

	private final Canvas c;
	private final Map<String, Pic> pics = new LinkedHashMap<>(64, 0.75f, true);
	private final ExecutorService worker = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "Velo studio thumbnails");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});
	private volatile int wanted;

	GuiThumbs(Canvas c) {
		this.c = c;
	}

	/** Where a recording's own picture lives. */
	static Path poster(Path recording) {
		return Studio.projects().resolveSibling("cache").resolve("posters").resolve(recording.getFileName() + ".png");
	}

	/** A file's picture at a second, or null while it is being read (or when it has none). */
	Pic get(Path file, double at) {
		if (file == null) {
			return null;
		}
		Kind kind = Studio.kindOf(file);
		if (kind == Kind.AUDIO || kind == null) {
			return null;
		}
		Path from = kind == Kind.REWIND ? poster(file) : file;
		String key = from + "@" + (kind == Kind.VIDEO ? Math.round(at * 100) : 0);
		Pic p = pics.get(key);
		if (p == null) {
			p = new Pic();
			pics.put(key, p);
			trim();
			Pic into = p;
			wanted++;
			worker.execute(() -> {
				try {
					into.image = small(kind == Kind.VIDEO ? video(from, at) : Files.exists(from) ? Studio.readImage(from) : null);
				} catch (Exception e) {
					Studio.LOG.debug("No thumbnail for {}", from, e);
				}
				into.failed = into.image == null;
				wanted--;
			});
		}
		BufferedImage fresh = p.image;
		if (fresh != null) {
			p.w = fresh.getWidth();
			p.h = fresh.getHeight();
			p.handle = c.upload(p.handle, fresh);
			p.image = null;
		}
		return p.handle == null ? null : p;
	}

	/** Forgets one file, because it changed. */
	void forget(Path file) {
		String start = file + "@";
		pics.entrySet().removeIf(e -> {
			if (e.getKey().startsWith(start)) {
				if (e.getValue().handle != null) {
					c.free(e.getValue().handle);
				}
				return true;
			}
			return false;
		});
	}

	private void trim() {
		Iterator<Pic> it = pics.values().iterator();
		while (pics.size() > MOST && it.hasNext()) {
			Pic p = it.next();
			if (p.handle != null) {
				c.free(p.handle);
				it.remove();
			} else if (p.failed) {
				it.remove();
			} else {
				break;
			}
		}
	}

	/** A clip's picture at a second of its own time. */
	Pic film(Item i, double t) {
		Path f = Studio.media(i.media);
		if (i.kind != Kind.VIDEO) {
			return get(f, 0);
		}
		double at = i.in + t * Items.speed(i, t);
		double step = i.length > 120 ? 8 : i.length > 40 ? 4 : i.length > 12 ? 2 : 1;
		return get(f, Math.max(0, Math.min(Math.max(0, i.sourceLength - 0.2), Math.floor(at / step) * step)));
	}

	/** Draws it so that it fills the box. */
	void cover(Pic p, double x, double y, double w, double h, int tint) {
		double have = (double) p.w / p.h;
		double want = w / h;
		double u = have > want ? (1 - want / have) / 2 : 0;
		double v = have > want ? 0 : (1 - have / want) / 2;
		c.picture(p.handle, x, y, w, h, u, v, 1 - u, 1 - v, tint);
	}

	private static BufferedImage small(BufferedImage in) {
		if (in == null) {
			return null;
		}
		double k = Math.min(1, Math.max(256.0 / in.getWidth(), 144.0 / in.getHeight()));
		int w = Math.max(1, (int) Math.round(in.getWidth() * k));
		int h = Math.max(1, (int) Math.round(in.getHeight() * k));
		// halving first keeps it from shimmering
		BufferedImage now = in;
		while (now.getWidth() > w * 2 && now.getHeight() > h * 2) {
			now = scaled(now, now.getWidth() / 2, now.getHeight() / 2);
		}
		return scaled(now, w, h);
	}

	static BufferedImage scaled(BufferedImage in, int w, int h) {
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(in, 0, 0, w, h, null);
		g.dispose();
		return out;
	}

	private static BufferedImage video(Path f, double at) throws Exception {
		String tool = String.valueOf(net.veloclient.velo.client.clips.FfmpegTool.binary());
		if (tool.equals("null")) {
			return null;
		}
		Process p = new ProcessBuilder(List.of(tool, "-v", "error", "-ss", String.format(java.util.Locale.ROOT, "%.3f", at), "-i", f.toString(),
				"-frames:v", "1", "-vf", "scale=256:-2", "-f", "image2pipe", "-c:v", "png", "-")).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		p.getOutputStream().close();
		byte[] png = p.getInputStream().readAllBytes();
		p.waitFor();
		return png.length == 0 ? null : ImageIO.read(new ByteArrayInputStream(png));
	}

	void dispose() {
		worker.shutdownNow();
		pics.values().forEach(p -> {
			if (p.handle != null) {
				c.free(p.handle);
			}
		});
		pics.clear();
	}
}

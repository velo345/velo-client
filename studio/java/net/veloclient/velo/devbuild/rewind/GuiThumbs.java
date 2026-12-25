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
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small pictures of media files: read in the background, kept while they are looked at. */
final class GuiThumbs {

	private static final int MOST = 360;

	static final class Pic {
		final String file;
		final double at;
		double asked;
		volatile BufferedImage image;
		volatile boolean failed;
		Object handle;
		int w = 16;
		int h = 9;

		Pic(String file, double at) {
			this.file = file;
			this.at = at;
		}

		boolean ready() {
			return image != null || handle != null;
		}
	}

	private final Canvas c;
	private final Map<String, Pic> pics = new LinkedHashMap<>(64, 0.75f, true);
	/** The newest wish first: that is what is on the screen. */
	private final LinkedBlockingDeque<Runnable> queue = new LinkedBlockingDeque<>() {
		@Override
		public boolean offer(Runnable r) {
			return super.offerFirst(r);
		}
	};
	private final ExecutorService worker = new ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS, queue, r -> {
		Thread t = new Thread(r, "Velo studio thumbnails");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});
	private volatile double now;

	GuiThumbs(Canvas c) {
		this.c = c;
	}

	/** Where a recording's own picture lives. */
	static Path poster(Path recording) {
		return Studio.projects().resolveSibling("cache").resolve("posters").resolve(recording.getFileName() + ".png");
	}

	/** A file's picture at a second, or null while it is being read (or when it has none). */
	Pic get(Path file, double at) {
		return get(file, at, 256);
	}

	private Pic get(Path file, double at, int size) {
		if (file == null) {
			return null;
		}
		Kind kind = Studio.kindOf(file);
		if (kind == Kind.AUDIO || kind == null) {
			return null;
		}
		now = System.nanoTime() / 1e9;
		Path from = kind == Kind.REWIND ? poster(file) : file;
		double second = kind == Kind.VIDEO ? Math.round(at * 100) / 100.0 : 0;
		String key = from + "@" + second + "@" + size;
		Pic p = pics.get(key);
		if (p == null) {
			p = new Pic(from + "@" + size, second);
			pics.put(key, p);
			trim();
			Pic into = p;
			into.asked = now;
			worker.execute(() -> {
				if (now - into.asked > 0.7) {
					// scrolled or zoomed past it before its turn came
					StudioWorld.run(() -> pics.remove(key, into));
					return;
				}
				try {
					into.image = small(kind == Kind.VIDEO ? video(from, second, size) : Files.exists(from) ? Studio.readImage(from) : null, size);
				} catch (Exception e) {
					Studio.LOG.debug("No thumbnail for {}", from, e);
				}
				into.failed = into.image == null;
			});
		}
		p.asked = now;
		BufferedImage fresh = p.image;
		if (fresh != null) {
			p.w = fresh.getWidth();
			p.h = fresh.getHeight();
			p.handle = c.upload(p.handle, fresh);
			p.image = null;
		}
		return p.handle == null ? null : p;
	}

	/** What there is already of a video closest to a second. */
	private Pic near(Path file, double at) {
		String name = file + "@256";
		Pic best = null;
		for (Pic p : pics.values()) {
			if (p.handle != null && p.file.equals(name) && (best == null || Math.abs(p.at - at) < Math.abs(best.at - at))) {
				best = p;
			}
		}
		return best;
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

	/**
	 * A clip's picture at a second of its own time.
	 *
	 * @param every seconds from one picture of the strip to the next, or 0 for exactly this one
	 */
	Pic film(Item i, double t, double every) {
		Path f = i.media == null ? null : Studio.media(i.media);
		if (f == null) {
			return null;
		}
		if (i.kind == Kind.REWIND) {
			Path p = StudioStrips.near(f, Studio.sceneTime(i, i.start + t));
			Pic pic = p == null ? null : get(p, 0);
			return pic != null ? pic : get(f, 0);
		}
		if (i.kind != Kind.VIDEO) {
			return get(f, 0);
		}
		double at = Items.source(i, Math.max(0, Math.min(i.length, t)));
		double step = every <= 0 ? 0.05 : Math.max(0.125, Math.pow(2, Math.floor(Math.log(every) / Math.log(2) + 0.01)));
		at = Math.max(0, Math.min(Math.max(0, i.sourceLength - 0.2), Math.floor(at / step + 1e-6) * step));
		Pic p = get(f, at, every <= 0 ? 400 : 256);
		return p != null ? p : near(f, at);
	}

	/** Draws it so that it fills the box. */
	void cover(Pic p, double x, double y, double w, double h, int tint) {
		double have = (double) p.w / p.h;
		double want = w / h;
		double u = have > want ? (1 - want / have) / 2 : 0;
		double v = have > want ? 0 : (1 - have / want) / 2;
		c.picture(p.handle, x, y, w, h, u, v, 1 - u, 1 - v, tint);
	}

	private static BufferedImage small(BufferedImage in, int size) {
		if (in == null) {
			return null;
		}
		double k = Math.min(1, Math.max((double) size / in.getWidth(), size * 0.5625 / in.getHeight()));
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

	private static BufferedImage video(Path f, double at, int size) throws Exception {
		String tool = String.valueOf(net.veloclient.velo.client.clips.FfmpegTool.binary());
		if (tool.equals("null")) {
			return null;
		}
		Process p = new ProcessBuilder(List.of(tool, "-v", "error", "-ss", String.format(java.util.Locale.ROOT, "%.3f", at), "-i", f.toString(),
				"-frames:v", "1", "-vf", "scale=" + size + ":-2", "-f", "image2pipe", "-c:v", "png", "-")).redirectError(ProcessBuilder.Redirect.DISCARD).start();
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

package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.clips.FrameCapture;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Film strips of recordings. A recording holds no pictures, so the editor keeps a small one of every second
 * it has shown: the strip in the timeline fills up while one plays or scrubs, and is still there next time.
 */
final class StudioStrips {

	/** Recording seconds between two pictures. */
	static final double STEP = 1;

	private static final Map<Path, TreeSet<Integer>> HAVE = new HashMap<>();
	private static final Set<String> DONE = new HashSet<>();
	private static long last;
	private static double stood;
	private static double lastAt = Double.NaN;

	private StudioStrips() {
	}

	private static Path folder(Path recording) {
		return Studio.projects().resolveSibling("cache").resolve("strips").resolve(recording.getFileName().toString());
	}

	private static TreeSet<Integer> have(Path recording) {
		return HAVE.computeIfAbsent(recording, r -> {
			TreeSet<Integer> out = new TreeSet<>();
			if (Files.isDirectory(folder(r))) {
				try (Stream<Path> s = Files.list(folder(r))) {
					s.forEach(f -> {
						String n = f.getFileName().toString();
						if (n.matches("\\d{1,7}\\.jpg")) {
							out.add(Integer.parseInt(n.substring(0, n.length() - 4)));
						}
					});
				} catch (IOException e) {
					Studio.LOG.debug("No film strip for {}", r, e);
				}
			}
			return out;
		});
	}

	/** The picture nearest to a second of a recording, or null when there is none yet. */
	static Path near(Path recording, double second) {
		TreeSet<Integer> all = have(recording);
		int want = (int) Math.floor(second / STEP);
		Integer a = all.floor(want);
		Integer b = all.ceiling(want);
		Integer k = a == null ? b : b == null ? a : want - a <= b - want ? a : b;
		return k == null ? null : folder(recording).resolve(k + ".jpg");
	}

	/** Called while the bare world is on the screen, before anything of the editor lies over it. */
	static void see(GuiThumbs thumbs) {
		Item i = Studio.live();
		Path f = i == null || i.kind != Kind.REWIND || Studio.waiting || Studio.loading(Studio.time) ? null : Studio.media(i.media);
		long now = System.nanoTime();
		if (f == null || now - last < 200_000_000L) {
			if (f == null) {
				stood = 0;
			}
			return;
		}
		double at = Studio.sceneTime();
		// a jump needs a moment until the world has followed
		stood = Math.abs(at - lastAt) < 1.5 ? stood + 1 : 0;
		lastAt = at;
		last = now;
		int k = (int) Math.floor(at / STEP);
		if (stood < 3 || k < 0) {
			return;
		}
		Path poster = GuiThumbs.poster(f);
		boolean first = !Files.exists(poster);
		if (!first && !DONE.add(i.id + "/" + k)) {
			return;
		}
		double x = StudioPass.fx, y = StudioPass.fy, w = StudioPass.fw, h = StudioPass.fh;
		FrameCapture.grab((rgba, fw, fh) -> {
			BufferedImage img;
			try {
				int x0 = (int) (x * fw), y0 = (int) (y * fh), pw = Math.max(1, (int) (w * fw)), ph = Math.max(1, (int) (h * fh));
				img = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
				var px = rgba.duplicate().clear().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
				for (int py = 0; py < ph; py++) {
					for (int qx = 0; qx < pw; qx++) {
						int c = px.get((fh - 1 - Math.min(fh - 1, y0 + py)) * fw + Math.min(fw - 1, x0 + qx));
						img.setRGB(qx, py, (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF);
					}
				}
			} finally {
				FrameCapture.release(rgba);
			}
			try {
				Path to = folder(f).resolve(k + ".jpg");
				Files.createDirectories(to.getParent());
				BufferedImage small = new BufferedImage(256, Math.max(1, 256 * img.getHeight() / img.getWidth()), BufferedImage.TYPE_INT_RGB);
				var g = small.createGraphics();
				g.drawImage(GuiThumbs.scaled(img, small.getWidth(), small.getHeight()), 0, 0, null);
				g.dispose();
				ImageIO.write(small, "jpg", to.toFile());
				if (first) {
					Files.createDirectories(poster.getParent());
					ImageIO.write(img, "png", poster.toFile());
				}
				StudioWorld.run(() -> {
					have(f).add(k);
					thumbs.forget(to);
					if (first) {
						thumbs.forget(poster);
					}
				});
			} catch (IOException e) {
				Studio.LOG.warn("Rewind Studio: no picture of {}", f, e);
			}
		}, 540);
	}

	/** A recording was renamed or deleted. */
	static void moved(Path from, Path to) {
		HAVE.remove(from);
		Path dir = folder(from);
		if (!Files.isDirectory(dir)) {
			return;
		}
		try {
			if (to != null) {
				Files.move(dir, folder(to));
				HAVE.remove(to);
				return;
			}
			try (Stream<Path> s = Files.list(dir)) {
				for (Path p : s.toList()) {
					Files.delete(p);
				}
			}
			Files.delete(dir);
		} catch (IOException e) {
			Studio.LOG.debug("Film strip of {} stays", from, e);
		}
	}
}

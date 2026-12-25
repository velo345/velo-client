package net.veloclient.velo.devbuild.rewind;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Picture files used in the world (a lamp's pattern, a particle's own look): read beside the game, let go when unused. */
final class StudioPictures {

	private static final int MOST = 768;

	private static final class Kept {
		volatile BufferedImage image;
		volatile boolean failed;
		boolean there;
		long used;
		long stamp;
	}

	private static final Map<String, Kept> KEPT = new HashMap<>();
	private static long frame;

	private StudioPictures() {
	}

	/** The name it has in {@link StudioDraw}, null while it isn't read (or can't be). */
	static String world(String file) {
		String key = "file " + file;
		Kept k = KEPT.get(file);
		if (k == null) {
			Kept n = new Kept();
			n.stamp = stamp(file);
			KEPT.put(file, n);
			k = n;
			Thread t = new Thread(() -> {
				try {
					BufferedImage i = Studio.readImage(Path.of(file));
					double s = Math.min(1, MOST / (double) Math.max(i.getWidth(), i.getHeight()));
					if (s < 1) {
						BufferedImage o = new BufferedImage(Math.max(1, (int) (i.getWidth() * s)), Math.max(1, (int) (i.getHeight() * s)), BufferedImage.TYPE_INT_ARGB);
						var g = o.createGraphics();
						g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
						g.drawImage(i, 0, 0, o.getWidth(), o.getHeight(), null);
						g.dispose();
						i = o;
					}
					n.image = StudioDraw.plain(i);
				} catch (Throwable e) {
					n.failed = true;
				}
			}, "Velo Studio picture");
			t.setDaemon(true);
			t.start();
		}
		k.used = frame;
		if (k.image != null) {
			StudioDraw.texture(key, k.image, false);
			k.image = null;
			k.there = true;
		}
		return k.there ? key : null;
	}

	static boolean failed(String file) {
		Kept k = file == null ? null : KEPT.get(file);
		return k != null && k.failed;
	}

	/** Nothing of it is still on its way: an export waits for that. */
	static boolean ready() {
		return KEPT.values().stream().allMatch(k -> k.there || k.failed || k.image != null);
	}

	private static long stamp(String file) {
		try {
			return Files.getLastModifiedTime(Path.of(file)).toMillis();
		} catch (Exception e) {
			return 0;
		}
	}

	/** Every frame: what nobody asked for in a while goes away. */
	static void tick() {
		frame++;
		if (frame % 600 != 0) {
			return;
		}
		for (Iterator<Map.Entry<String, Kept>> it = KEPT.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			Kept k = e.getValue();
			if (k.image == null && !k.there && !k.failed) {
				continue;
			}
			if (frame - k.used > 1200 || k.stamp != stamp(e.getKey())) {
				if (k.there) {
					StudioDraw.free("file " + e.getKey());
				}
				it.remove();
			}
		}
	}

	static void clear() {
		KEPT.forEach((f, k) -> {
			if (k.there) {
				StudioDraw.free("file " + f);
			}
		});
		KEPT.clear();
	}
}

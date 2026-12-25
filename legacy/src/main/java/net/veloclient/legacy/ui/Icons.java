package net.veloclient.legacy.ui;

import net.minecraft.client.render.texture.TextureUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The modern menus' icon set (white line icons, module icons) on 1.8.9, box-downscaled on the CPU to the exact
 * on-screen pixel size like the modern CrispIcons - a 128 px icon drawn at 14 px through GL filtering would alias.
 */
public final class Icons {

	private static final Map<String, BufferedImage> SOURCES = new HashMap<>();
	private static final Map<String, Integer> SIZED = new HashMap<>();
	private static final int MISSING = -1;

	private Icons() {
	}

	/** A nav icon ({@code d_search}, {@code d_chev_r}, ...). */
	public static void nav(String key, float x, float y, float size, int color) {
		draw("/assets/velo-client/textures/icon/nav/" + key + ".png", x, y, size, color);
	}

	/** A module's own icon (falls back to the default icon). */
	public static void module(String id, float x, float y, float size, int color) {
		if (SOURCES.get(id) != null) {
			draw(id, x, y, size, color);   // an installed mod's own picture
			return;
		}
		String path = "/assets/velo-client/textures/icon/module/" + id + ".png";
		if (source(path) == null) {
			path = "/assets/velo-client/textures/icon/module/default.png";
		}
		draw(path, x, y, size, color);
	}

	/** A picture from outside this jar (an installed mod's icon), shown by {@link #module} for that id. */
	public static void register(String id, InputStream in) throws java.io.IOException {
		SOURCES.put(id, ImageIO.read(in));
	}

	/** Any PNG from the jar at an exact pixel size. */
	public static void draw(String path, float x, float y, float size, int color) {
		int px = Math.max(4, Math.round(size * Gfx.dev));
		String key = path + "@" + px;
		Integer tex = SIZED.get(key);
		if (tex == null) {
			BufferedImage src = source(path);
			tex = src == null ? MISSING : upload(downscale(src, px));
			SIZED.put(key, tex);
		}
		if (tex == MISSING) {
			return;
		}
		Gfx.texture(tex, Gfx.snap(x), Gfx.snap(y), px / Gfx.dev, px / Gfx.dev, color);
	}

	private static BufferedImage source(String path) {
		if (SOURCES.containsKey(path)) {
			return SOURCES.get(path);
		}
		BufferedImage img = null;
		try (InputStream in = Icons.class.getResourceAsStream(path)) {
			if (in != null) {
				img = ImageIO.read(in);
			}
		} catch (Exception ignored) {
			// missing icon: nothing drawn
		}
		SOURCES.put(path, img);
		return img;
	}

	private static int upload(BufferedImage img) {
		int id = TextureUtil.genTextures();
		TextureUtil.upload(id, img, true, false);
		return id;
	}

	/** Area-average downscale with premultiplied alpha (no dark fringes). */
	static BufferedImage downscale(BufferedImage src, int px) {
		int sw = src.getWidth();
		int sh = src.getHeight();
		int[] in = src.getRGB(0, 0, sw, sh, null, 0, sw);
		BufferedImage out = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
		double fx = sw / (double) px;
		double fy = sh / (double) px;
		for (int oy = 0; oy < px; oy++) {
			for (int ox = 0; ox < px; ox++) {
				double x0 = ox * fx, x1 = x0 + fx, y0 = oy * fy, y1 = y0 + fy;
				double a = 0, r = 0, g = 0, b = 0, area = 0;
				for (int sy = (int) y0; sy < Math.min(sh, Math.ceil(y1)); sy++) {
					double wy = Math.min(y1, sy + 1) - Math.max(y0, sy);
					for (int sx = (int) x0; sx < Math.min(sw, Math.ceil(x1)); sx++) {
						double wx = Math.min(x1, sx + 1) - Math.max(x0, sx);
						double w = wx * wy;
						int c = in[sy * sw + sx];
						double ca = ((c >>> 24) & 0xFF) / 255.0;
						a += ca * w;
						r += ((c >> 16) & 0xFF) * ca * w;
						g += ((c >> 8) & 0xFF) * ca * w;
						b += (c & 0xFF) * ca * w;
						area += w;
					}
				}
				if (a <= 0) {
					continue;
				}
				int oa = (int) Math.round(a / area * 255);
				out.setRGB(ox, oy, oa << 24 | (int) Math.round(r / a) << 16 | (int) Math.round(g / a) << 8 | (int) Math.round(b / a));
			}
		}
		return out;
	}
}

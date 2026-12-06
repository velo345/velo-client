package net.veloclient.velo.client.gui.sky;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.packs.GpuImage;

/**
 * Shows a {@link SkyDoc} on screen: the picture is cut into 256x256 GUI textures at full size and at each half size
 * down to 512 wide, and only the tiles whose pixels changed are sent to the GPU again - a brush stroke on a 4096x2048
 * panorama re-sends a handful of tiles, not 32 MB. Zoomed out, the smaller copies are drawn (averaged, so no shimmer).
 * Transparent areas show a checker; with a selection everything outside it is dimmed and its edge outlined.
 * Render thread only; {@link #release()} when done.
 */
public final class SkyTiles {

	public static final int T = 256;

	private final SkyDoc doc;
	private final int levels;
	private final int[] lw;
	private final int[] lh;
	private final int[] cols;
	private final int[] rows;
	/** Display colours of the half-size copies (index 0 unused: full size is read from the doc). */
	private final int[][] mip;
	private final GpuImage[][] tex;
	private final boolean[][] stale;
	private final int[] buffer = new int[T * T];
	private long selectionRevision = -1;

	public SkyTiles(SkyDoc doc) {
		this.doc = doc;
		int n = 1;
		while ((doc.width >> n) >= 512 && (doc.width >> n) % T == 0 && (doc.height >> n) % T == 0) {
			n++;
		}
		levels = n;
		lw = new int[n];
		lh = new int[n];
		cols = new int[n];
		rows = new int[n];
		mip = new int[n][];
		tex = new GpuImage[n][];
		stale = new boolean[n][];
		for (int l = 0; l < n; l++) {
			lw[l] = doc.width >> l;
			lh[l] = doc.height >> l;
			cols[l] = (lw[l] + T - 1) / T;
			rows[l] = (lh[l] + T - 1) / T;
			tex[l] = new GpuImage[cols[l] * rows[l]];
			stale[l] = new boolean[cols[l] * rows[l]];
			java.util.Arrays.fill(stale[l], true);
			if (l > 0) {
				mip[l] = new int[lw[l] * lh[l]];
			}
		}
		java.util.Arrays.fill(doc.changedTiles, true);
	}

	/** What full-size pixel i (at x, y) looks like on screen. */
	private int display(int i, int x, int y, boolean[] selection) {
		int c = doc.comp[i];
		int a = c >>> 24;
		if (a < 255) {
			c = SkyDoc.over((((x >> 4) + (y >> 4)) & 1) == 0 ? 0xFF34343C : 0xFF26262C, c, a);
		}
		if (selection != null) {
			if (!selection[i]) {
				return 0xFF000000 | (((c >> 1) & 0x7F7F7F) + 0x0A0E18);
			}
			int w = doc.width;
			boolean edge = (x > 0 && !selection[i - 1]) || (x < w - 1 && !selection[i + 1]) || (y > 0 && !selection[i - w])
					|| (y < doc.height - 1 && !selection[i + w]);
			if (edge) {
				return (((x + y) >> 2) & 1) == 0 ? 0xFFFFFFFF : 0xFF101014;
			}
		}
		return c;
	}

	/** Takes over what changed in the doc since the last call (cheap when nothing did). */
	public void sync() {
		boolean[] selection = doc.selection;
		if (selectionRevision != doc.selectionRevision) {
			selectionRevision = doc.selectionRevision;
			java.util.Arrays.fill(doc.changedTiles, true);
		}
		int block = SkyDoc.TILE;
		for (int t = 0; t < doc.changedTiles.length; t++) {
			if (!doc.changedTiles[t]) {
				continue;
			}
			doc.changedTiles[t] = false;
			int bx = (t % doc.tilesX) * block;
			int by = (t / doc.tilesX) * block;
			stale[0][(by / T) * cols[0] + bx / T] = true;
			for (int l = 1; l < levels; l++) {
				int size = block >> l;
				int x0 = bx >> l;
				int y0 = by >> l;
				int[] out = mip[l];
				int w = lw[l];
				if (l == 1) {
					int dw = doc.width;
					for (int y = y0; y < y0 + size; y++) {
						for (int x = x0; x < x0 + size; x++) {
							int i = (y * 2) * dw + x * 2;
							out[y * w + x] = average(display(i, x * 2, y * 2, selection), display(i + 1, x * 2 + 1, y * 2, selection),
									display(i + dw, x * 2, y * 2 + 1, selection), display(i + dw + 1, x * 2 + 1, y * 2 + 1, selection));
						}
					}
				} else {
					int[] in = mip[l - 1];
					int iw = lw[l - 1];
					for (int y = y0; y < y0 + size; y++) {
						for (int x = x0; x < x0 + size; x++) {
							int i = (y * 2) * iw + x * 2;
							out[y * w + x] = average(in[i], in[i + 1], in[i + iw], in[i + iw + 1]);
						}
					}
				}
				stale[l][(y0 / T) * cols[l] + x0 / T] = true;
			}
		}
	}

	private static int average(int a, int b, int c, int d) {
		int r = (((a >> 16) & 0xFF) + ((b >> 16) & 0xFF) + ((c >> 16) & 0xFF) + ((d >> 16) & 0xFF) + 2) >> 2;
		int g = (((a >> 8) & 0xFF) + ((b >> 8) & 0xFF) + ((c >> 8) & 0xFF) + ((d >> 8) & 0xFF) + 2) >> 2;
		int bl = ((a & 0xFF) + (b & 0xFF) + (c & 0xFF) + (d & 0xFF) + 2) >> 2;
		return 0xFF000000 | r << 16 | g << 8 | bl;
	}

	private void send(int level, int tile) {
		int tx = tile % cols[level];
		int ty = tile / cols[level];
		int w = Math.min(T, lw[level] - tx * T);
		int h = Math.min(T, lh[level] - ty * T);
		if (level == 0) {
			boolean[] selection = doc.selection;
			int dw = doc.width;
			for (int y = 0; y < h; y++) {
				int gy = ty * T + y;
				for (int x = 0; x < w; x++) {
					int gx = tx * T + x;
					buffer[y * T + x] = display(gy * dw + gx, gx, gy, selection);
				}
			}
		} else {
			int[] in = mip[level];
			for (int y = 0; y < h; y++) {
				System.arraycopy(in, (ty * T + y) * lw[level] + tx * T, buffer, y * T, w);
			}
		}
		if (tex[level][tile] == null) {
			tex[level][tile] = new GpuImage("skybox maker canvas", T, T);
		}
		tex[level][tile].upload(buffer);
		stale[level][tile] = false;
	}

	/**
	 * Draws the picture: image pixel (0, 0) at GUI position (viewX, viewY), {@code zoom} GUI pixels per image pixel.
	 *
	 * @param realScale screen pixels per GUI pixel (picks the copy that matches the screen)
	 * @param shift image pixels the picture is pushed to the right, wrapping around (the "seam in the middle" view)
	 * @param copies extra copies drawn to the left and right (0 or 1), dimmed
	 * @param clip {x, y, w, h} of the viewport - tiles outside are skipped
	 */
	public void draw(DrawContext context, float viewX, float viewY, float zoom, float realScale, int shift, int copies, int[] clip) {
		int level = 0;
		while (level < levels - 1 && zoom * realScale * (2 << level) <= 1.25f) {
			level++;
		}
		float s = zoom * (1 << level);
		int budget = 16;
		int levelShift = shift >> level;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(viewX, viewY);
		context.getMatrices().scale(s, s);
		for (int copy = -copies; copy <= copies; copy++) {
			for (int ty = 0; ty < rows[level]; ty++) {
				float sy0 = viewY + ty * T * s;
				if (sy0 > clip[1] + clip[3] || sy0 + T * s < clip[1]) {
					continue;
				}
				for (int tx = 0; tx < cols[level]; tx++) {
					int x = Math.floorMod(tx * T + levelShift, lw[level]) + copy * lw[level];
					float sx0 = viewX + x * s;
					if (sx0 > clip[0] + clip[2] || sx0 + T * s < clip[0]) {
						continue;
					}
					int tile = ty * cols[level] + tx;
					if (stale[level][tile] && (budget-- > 0 || tex[level][tile] == null)) {
						send(level, tile);
					}
					GpuImage image = tex[level][tile];
					if (image == null) {
						continue;
					}
					if (copy == 0) {
						image.draw(context, x, ty * T, T, T);
					} else {
						image.drawTinted(context, x, ty * T, T, T, 0xFF8C8C96);
					}
				}
			}
		}
		context.getMatrices().popMatrix();
	}

	public void release() {
		for (GpuImage[] level : tex) {
			for (int i = 0; i < level.length; i++) {
				if (level[i] != null) {
					level[i].release();
					level[i] = null;
				}
			}
		}
	}
}

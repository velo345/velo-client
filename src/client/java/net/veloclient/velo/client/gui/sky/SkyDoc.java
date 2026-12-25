package net.veloclient.velo.client.gui.sky;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * The Skybox Maker's picture: a 2:1 panorama (equirectangular, as Custom Skybox reads it) made of layers, with a
 * selection and a deep undo history. Plain Java, no game classes. Pixels are straight ARGB.
 *
 * <p>Undo keeps only what changed: before a tool writes into a layer it calls {@link #touch}, which saves the 64x64 tiles
 * under that area once per step. Layer list changes and selections are remembered per step as well.
 */
public final class SkyDoc {

	public static final int TILE = 64;
	private static final long UNDO_BYTES = 192L * 1024 * 1024;
	private static final int UNDO_STEPS = 300;

	/** One layer; {@code px} is width * height. */
	public static final class Layer {
		public String name;
		public int[] px;
		public boolean visible = true;
		public float opacity = 1f;

		Layer(String name, int[] px) {
			this.name = name;
			this.px = px;
		}
	}

	private static final class Step {
		String label;
		Layer layer;
		int[][] tiles;
		int saved;
		List<Layer> layersBefore;
		int activeBefore;
		boolean selectionChanged;
		boolean[] selectionBefore;

		long bytes(int pixels) {
			return (long) saved * TILE * TILE * 4 + (selectionChanged && selectionBefore != null ? pixels : 0) + 256;
		}
	}

	public final int width;
	public final int height;
	public final int tilesX;
	public final int tilesY;
	public final List<Layer> layers = new ArrayList<>();
	public int active;
	/** Selected pixels, or null for "everything". */
	public boolean[] selection;
	/** All visible layers put together (straight ARGB, may be transparent where nothing is painted). */
	public final int[] comp;
	/** Counts every change of the picture. */
	public long revision;
	/** Counts selection changes. */
	public long selectionRevision;
	public boolean dirty;
	/** 64x64 blocks whose composite changed since the display last looked ({@link SkyTiles} clears them). */
	public final boolean[] changedTiles;

	private final Deque<Step> undo = new ArrayDeque<>();
	private final Deque<Step> redo = new ArrayDeque<>();
	private Step open;
	private long undoBytes;
	private byte[] coverage;

	public SkyDoc(int width, int height) {
		this.width = width;
		this.height = height;
		this.tilesX = (width + TILE - 1) / TILE;
		this.tilesY = (height + TILE - 1) / TILE;
		this.comp = new int[width * height];
		this.changedTiles = new boolean[tilesX * tilesY];
	}

	/** A new picture with one layer holding a simple evening sky (zenith to horizon, darker below it). */
	public static SkyDoc blank(int width, int height) {
		SkyDoc doc = new SkyDoc(width, height);
		int[] px = new int[width * height];
		java.util.Random noise = new java.util.Random(7);
		for (int y = 0; y < height; y++) {
			float v = (y + 0.5f) / height;
			float r;
			float g;
			float b;
			if (v < 0.5f) {
				float t = v / 0.5f;
				t = t * t;
				r = 8 + (64 - 8) * t;
				g = 14 + (98 - 14) * t;
				b = 40 + (160 - 40) * t;
			} else {
				float t = Math.min(1f, (v - 0.5f) / 0.12f);
				t = t * (2 - t);
				r = 64 + (10 - 64) * t;
				g = 98 + (14 - 98) * t;
				b = 160 + (30 - 160) * t;
			}
			for (int x = 0; x < width; x++) {
				// a little noise so the 8-bit gradient doesn't band
				float d = noise.nextFloat() - 0.5f;
				px[y * width + x] = 0xFF000000 | clamp(Math.round(r + d)) << 16 | clamp(Math.round(g + d)) << 8 | clamp(Math.round(b + d));
			}
		}
		doc.layers.add(new Layer("Sky", px));
		doc.recompose(0, 0, width - 1, height - 1);
		doc.dirty = false;
		return doc;
	}

	private static int clamp(int v) {
		return v < 0 ? 0 : Math.min(v, 255);
	}

	public Layer layer() {
		return layers.get(Math.max(0, Math.min(active, layers.size() - 1)));
	}

	public boolean selected(int i) {
		boolean[] s = selection;
		return s == null || s[i];
	}

	// ---- composite ----

	/** A layer area changed (inclusive bounds, clipped here): rebuilds the composite there. */
	public void changed(int x0, int y0, int x1, int y1) {
		recompose(x0, y0, x1, y1);
		dirty = true;
	}

	/** As {@link #changed}, for an area that may reach over the left / right edge (it wraps around). */
	public void changedWrapped(int x0, int y0, int x1, int y1) {
		if (x1 - x0 + 1 >= width) {
			changed(0, y0, width - 1, y1);
			return;
		}
		int shift = Math.floorDiv(x0, width) * width;
		x0 -= shift;
		x1 -= shift;
		if (x1 >= width) {
			changed(x0, y0, width - 1, y1);
			changed(0, y0, x1 - width, y1);
		} else {
			changed(x0, y0, x1, y1);
		}
	}

	public void changedAll() {
		changed(0, 0, width - 1, height - 1);
	}

	public void recompose(int x0, int y0, int x1, int y1) {
		x0 = Math.max(0, x0);
		y0 = Math.max(0, y0);
		x1 = Math.min(width - 1, x1);
		y1 = Math.min(height - 1, y1);
		if (x1 < x0 || y1 < y0) {
			return;
		}
		int count = layers.size();
		boolean first = true;
		for (int l = 0; l < count; l++) {
			Layer layer = layers.get(l);
			int op = Math.round(layer.opacity * 255);
			if (!layer.visible || op <= 0) {
				continue;
			}
			int[] src = layer.px;
			for (int y = y0; y <= y1; y++) {
				int row = y * width;
				if (first) {
					if (op >= 255) {
						System.arraycopy(src, row + x0, comp, row + x0, x1 - x0 + 1);
					} else {
						for (int i = row + x0, end = row + x1; i <= end; i++) {
							int s = src[i];
							comp[i] = ((s >>> 24) * op / 255) << 24 | (s & 0xFFFFFF);
						}
					}
					continue;
				}
				for (int i = row + x0, end = row + x1; i <= end; i++) {
					int s = src[i];
					int sa = (s >>> 24) * op / 255;
					if (sa == 0) {
						continue;
					}
					comp[i] = over(comp[i], s, sa);
				}
			}
			first = false;
		}
		if (first) {
			for (int y = y0; y <= y1; y++) {
				java.util.Arrays.fill(comp, y * width + x0, y * width + x1 + 1, 0);
			}
		}
		revision++;
		int tx0 = x0 / TILE;
		int tx1 = x1 / TILE;
		for (int ty = y0 / TILE; ty <= y1 / TILE; ty++) {
			for (int tx = tx0; tx <= tx1; tx++) {
				changedTiles[ty * tilesX + tx] = true;
			}
		}
	}

	/** {@code src} (its rgb, with alpha {@code sa} 0..255) over {@code dst}, straight alpha. */
	public static int over(int dst, int src, int sa) {
		if (sa <= 0) {
			return dst;
		}
		int da = dst >>> 24;
		if (sa >= 255 || da == 0) {
			return sa << 24 | (src & 0xFFFFFF);
		}
		int inv = 255 - sa;
		if (da == 255) {
			int r = (((src >> 16) & 0xFF) * sa + ((dst >> 16) & 0xFF) * inv + 127) / 255;
			int g = (((src >> 8) & 0xFF) * sa + ((dst >> 8) & 0xFF) * inv + 127) / 255;
			int b = ((src & 0xFF) * sa + (dst & 0xFF) * inv + 127) / 255;
			return 0xFF000000 | r << 16 | g << 8 | b;
		}
		int dw = da * inv / 255;
		int oa = sa + dw;
		int r = (((src >> 16) & 0xFF) * sa + ((dst >> 16) & 0xFF) * dw) / oa;
		int g = (((src >> 8) & 0xFF) * sa + ((dst >> 8) & 0xFF) * dw) / oa;
		int b = ((src & 0xFF) * sa + (dst & 0xFF) * dw) / oa;
		return oa << 24 | r << 16 | g << 8 | b;
	}

	/** The finished picture: every visible layer, opaque (transparent areas turn black). */
	public int[] flattened() {
		int[] out = new int[comp.length];
		for (int i = 0; i < out.length; i++) {
			out[i] = over(0xFF000000, comp[i], comp[i] >>> 24);
		}
		return out;
	}

	// ---- undo ----

	/** Opens an undo step for the active layer; follow with {@link #touch} before writing, {@link #commit} when done. */
	public void begin(String label) {
		begin(label, layer());
	}

	/** As {@link #begin(String)}, for a step that writes into {@code target} instead of the active layer. */
	public void begin(String label, Layer target) {
		if (open != null) {
			commit();
		}
		open = new Step();
		open.label = label;
		open.layer = target;
		open.tiles = new int[tilesX * tilesY][];
	}

	public boolean stepOpen() {
		return open != null;
	}

	/** Saves the active layer's tiles under the (inclusive) area, once per step. x may reach over the edges (wraps). */
	public void touch(int x0, int y0, int x1, int y1) {
		Step step = open;
		if (step == null) {
			return;
		}
		y0 = Math.max(0, y0);
		y1 = Math.min(height - 1, y1);
		if (y1 < y0) {
			return;
		}
		if (x1 - x0 + 1 >= width) {
			x0 = 0;
			x1 = width - 1;
		}
		int[] px = step.layer.px;
		for (int ty = y0 / TILE; ty <= y1 / TILE; ty++) {
			for (int txRaw = Math.floorDiv(x0, TILE); txRaw <= Math.floorDiv(x1, TILE); txRaw++) {
				int tx = Math.floorMod(txRaw, tilesX);
				int t = ty * tilesX + tx;
				if (step.tiles[t] != null) {
					continue;
				}
				step.tiles[t] = copyTile(px, tx, ty);
				step.saved++;
			}
		}
	}

	private int[] copyTile(int[] px, int tx, int ty) {
		int[] tile = new int[TILE * TILE];
		int bx = tx * TILE;
		int by = ty * TILE;
		int w = Math.min(TILE, width - bx);
		int h = Math.min(TILE, height - by);
		for (int y = 0; y < h; y++) {
			System.arraycopy(px, (by + y) * width + bx, tile, y * TILE, w);
		}
		return tile;
	}

	private void pasteTile(int[] px, int tx, int ty, int[] tile) {
		int bx = tx * TILE;
		int by = ty * TILE;
		int w = Math.min(TILE, width - bx);
		int h = Math.min(TILE, height - by);
		for (int y = 0; y < h; y++) {
			System.arraycopy(tile, y * TILE, px, (by + y) * width + bx, w);
		}
	}

	/** The pixel as it was when the open step began (tools blend from this, so one stroke never piles up on itself). */
	public int before(int x, int y) {
		Step step = open;
		if (step != null) {
			int[] tile = step.tiles[(y / TILE) * tilesX + x / TILE];
			if (tile != null) {
				return tile[(y % TILE) * TILE + x % TILE];
			}
			return step.layer.px[y * width + x];
		}
		return layer().px[y * width + x];
	}

	/** Remembers the layer list as it is now (call before adding, deleting, moving or merging layers). */
	public void rememberLayers() {
		if (open != null && open.layersBefore == null) {
			open.layersBefore = new ArrayList<>(layers);
			open.activeBefore = active;
		}
	}

	/** Remembers the selection as it is now (call before changing it). */
	public void rememberSelection() {
		if (open != null && !open.selectionChanged) {
			open.selectionChanged = true;
			open.selectionBefore = selection;
		}
	}

	/** Closes the open step and puts it on the undo stack (nothing happens when it changed nothing). */
	public void commit() {
		Step step = open;
		open = null;
		if (step == null || (step.saved == 0 && step.layersBefore == null && !step.selectionChanged)) {
			return;
		}
		clearCoverage(step);
		undo.push(step);
		undoBytes += step.bytes(comp.length);
		redo.clear();
		while (undo.size() > 3 && (undo.size() > UNDO_STEPS || undoBytes > UNDO_BYTES)) {
			undoBytes -= undo.removeLast().bytes(comp.length);
		}
	}

	/** Throws the open step away and puts back what it had changed. */
	public void rollback() {
		Step step = open;
		open = null;
		if (step == null) {
			return;
		}
		clearCoverage(step);
		swap(step);
	}

	public String undo() {
		if (open != null) {
			commit();
		}
		Step step = undo.poll();
		if (step == null) {
			return null;
		}
		undoBytes -= step.bytes(comp.length);
		swap(step);
		redo.push(step);
		return step.label;
	}

	public String redo() {
		if (open != null) {
			commit();
		}
		Step step = redo.poll();
		if (step == null) {
			return null;
		}
		swap(step);
		undo.push(step);
		undoBytes += step.bytes(comp.length);
		return step.label;
	}

	public int undoCount() {
		return undo.size();
	}

	public int redoCount() {
		return redo.size();
	}

	/** Exchanges the step's saved state with the current one (so the same step undoes and redoes). */
	private void swap(Step step) {
		boolean all = false;
		if (step.layersBefore != null) {
			List<Layer> now = new ArrayList<>(layers);
			int activeNow = active;
			layers.clear();
			layers.addAll(step.layersBefore);
			active = Math.max(0, Math.min(step.activeBefore, layers.size() - 1));
			step.layersBefore = now;
			step.activeBefore = activeNow;
			all = true;
		}
		int x0 = width;
		int y0 = height;
		int x1 = -1;
		int y1 = -1;
		if (step.saved > 0) {
			int[] px = step.layer.px;
			for (int t = 0; t < step.tiles.length; t++) {
				int[] tile = step.tiles[t];
				if (tile == null) {
					continue;
				}
				int tx = t % tilesX;
				int ty = t / tilesX;
				int[] current = copyTile(px, tx, ty);
				pasteTile(px, tx, ty, tile);
				step.tiles[t] = current;
				x0 = Math.min(x0, tx * TILE);
				y0 = Math.min(y0, ty * TILE);
				x1 = Math.max(x1, tx * TILE + TILE - 1);
				y1 = Math.max(y1, ty * TILE + TILE - 1);
			}
		}
		if (step.selectionChanged) {
			boolean[] now = selection;
			selection = step.selectionBefore;
			step.selectionBefore = now;
			selectionRevision++;
		}
		if (all) {
			changedAll();
		} else if (x1 >= 0) {
			changed(x0, y0, x1, y1);
		}
		dirty = true;
	}

	// ---- stroke coverage (how strongly the current stroke already covers each pixel) ----

	public byte[] coverage() {
		if (coverage == null) {
			coverage = new byte[width * height];
		}
		return coverage;
	}

	private void clearCoverage(Step step) {
		if (coverage == null || step.saved == 0) {
			return;
		}
		for (int t = 0; t < step.tiles.length; t++) {
			if (step.tiles[t] == null) {
				continue;
			}
			int bx = (t % tilesX) * TILE;
			int by = (t / tilesX) * TILE;
			int w = Math.min(TILE, width - bx);
			for (int y = by, end = Math.min(height, by + TILE); y < end; y++) {
				java.util.Arrays.fill(coverage, y * width + bx, y * width + bx + w, (byte) 0);
			}
		}
	}

	// ---- layers ----

	public Layer addLayer(String name, int[] px) {
		rememberLayers();
		Layer layer = new Layer(name, px == null ? new int[width * height] : px);
		int at = Math.min(layers.size(), active + 1);
		layers.add(at, layer);
		active = at;
		if (open != null && open.saved == 0) {
			open.layer = layer;   // the step that adds a layer goes on to paint into it (a placed picture)
		}
		return layer;
	}

	public void setSelection(boolean[] mask) {
		rememberSelection();
		selection = mask;
		selectionRevision++;
	}
}

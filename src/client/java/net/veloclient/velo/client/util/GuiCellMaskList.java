package net.veloclient.velo.client.util;

import net.minecraft.client.MinecraftClient;

import java.util.ArrayList;
import java.util.Collection;

/**
 * An element list for one vanilla GUI layer that also remembers which of 8x8 screen cells its
 * elements cover, as a 64-bit mask.
 *
 * Vanilla places every new GUI element by scanning, layer by layer from the top, every element
 * already placed for one whose bounds intersect (quadratic per frame - one of the largest costs on
 * the render thread with a busy HUD or menu). With the mask, a list whose cells don't overlap the
 * new element's cells is skipped with one AND. The result is exactly vanilla's: two rectangles
 * that intersect (vanilla's test is strict) always share at least one cell, so a list is only
 * skipped when none of its elements could intersect. Cells are fixed per list at creation, and
 * anything off-screen clamps into the edge cells, so the mask stays conservative.
 *
 * Once a list holds many elements (the tab list's 80 rows, a long chat, an F3 screen, a busy menu) the mask
 * says "maybe" for nearly everything, and vanilla then scanned the whole list for each new element - quadratic. Such a
 * list also files its elements by 8-pixel horizontal band, so {@link #anyIntersect} only tests the elements whose
 * vertical range touches the new element's bands (an element that is taller than a dozen bands is tested every time).
 * The answer is exactly vanilla's: two rectangles that intersect always overlap in at least one band, and every
 * candidate still goes through the game's own {@code intersects} test.
 */
public final class GuiCellMaskList<E> extends ArrayList<E> {

	private static final int GRID = 8;

	private final int cellWidth;
	private final int cellHeight;
	private long mask;

	public GuiCellMaskList() {
		MinecraftClient client = MinecraftClient.getInstance();
		int width = client.getWindow().getScaledWidth();
		int height = client.getWindow().getScaledHeight();
		this.cellWidth = Math.max(1, (width + GRID - 1) / GRID);
		this.cellHeight = Math.max(1, (height + GRID - 1) / GRID);
	}

	/** False only when no element of this list can intersect the given rectangle. */
	public boolean mayIntersect(int left, int top, int right, int bottom) {
		return (mask & cells(left, top, right, bottom)) != 0;
	}

	// The last rectangle's cells: one new element is tested against many lists in a row (render thread only).
	private static int lastLeft, lastTop, lastRight, lastBottom, lastCellWidth, lastCellHeight;
	private static long lastCells;

	private long cells(int left, int top, int right, int bottom) {
		if (right <= left || bottom <= top) {
			return 0L;
		}
		if (left == lastLeft && top == lastTop && right == lastRight && bottom == lastBottom && cellWidth == lastCellWidth
				&& cellHeight == lastCellHeight && Thread.currentThread() == RENDER) {
			return lastCells;
		}
		long result = computeCells(left, top, right, bottom);
		if (Thread.currentThread() == RENDER) {
			lastLeft = left;
			lastTop = top;
			lastRight = right;
			lastBottom = bottom;
			lastCellWidth = cellWidth;
			lastCellHeight = cellHeight;
			lastCells = result;
		}
		return result;
	}

	private static final Thread RENDER = Thread.currentThread();

	private long computeCells(int left, int top, int right, int bottom) {
		int col0 = clamp(Math.floorDiv(left, cellWidth));
		int col1 = clamp(Math.floorDiv(right - 1, cellWidth));
		int row0 = clamp(Math.floorDiv(top, cellHeight));
		int row1 = clamp(Math.floorDiv(bottom - 1, cellHeight));
		long rowBits = ((1L << (col1 - col0 + 1)) - 1) << col0;
		long result = 0L;
		for (int row = row0; row <= row1; row++) {
			result |= rowBits << (row * GRID);
		}
		return result;
	}

	private static int clamp(int cell) {
		return cell < 0 ? 0 : Math.min(cell, GRID - 1);
	}

	private void include(Object element) {
		//? if <1.21.5 {
		/*// 1.21.1: no GUI render state elements to mask
		*///?} else if <26.1 {
		if (element instanceof net.minecraft.client.gui.render.state.GuiElementRenderState state) {
			net.minecraft.client.gui.ScreenRect bounds = state.bounds();
			if (bounds != null) {
				includeBounds(element, bounds.getLeft(), bounds.getTop(), bounds.getRight(), bounds.getBottom());
			}
		}
		//?} else {
		/*if (element instanceof net.minecraft.client.renderer.state.gui.ScreenArea area) {
			net.minecraft.client.gui.navigation.ScreenRectangle bounds = area.bounds();
			if (bounds != null) {
				includeBounds(element, bounds.left(), bounds.top(), bounds.right(), bounds.bottom());
			}
		}
		*///?}
	}

	private void includeBounds(Object element, int left, int top, int right, int bottom) {
		mask |= cells(left, top, right, bottom);
		if (indexBroken || !INDEX) {
			return;
		}
		if (bands == null) {
			if (size() < INDEX_AT) {
				return;
			}
			bands = new Object[BANDS][];
			bandCount = new int[BANDS];
			for (int i = 0, n = size(); i < n; i++) {
				indexOne(get(i));
			}
		}
		indexBounds(element, top, bottom);
	}

	// ---- the band index (see the class comment) ----

	private static final boolean INDEX = !Boolean.getBoolean("velo.noGuiLayerIndex");
	/** {@code -Dvelo.perfAB=layerindex}: the plain scan in the odd seconds, for the in-run A/B. */
	private static final boolean AB = PerfAB.listed("layerindex");
	private static final int BAND = 8;
	private static final int BANDS = 256;
	private static final int WIDE_BANDS = 12;
	private static final int INDEX_AT = 24;

	private Object[][] bands;
	private int[] bandCount;
	private Object[] wide = new Object[4];
	private int wideCount;
	private boolean indexBroken;

	private static int band(int y) {
		int b = Math.floorDiv(y, BAND);
		return b < 0 ? 0 : Math.min(b, BANDS - 1);
	}

	private void indexOne(Object element) {
		//? if <1.21.5 {
		/*// 1.21.1: no GUI render state elements
		*///?} else if <26.1 {
		if (element instanceof net.minecraft.client.gui.render.state.GuiElementRenderState state) {
			net.minecraft.client.gui.ScreenRect bounds = state.bounds();
			if (bounds != null) {
				indexBounds(element, bounds.getTop(), bounds.getBottom());
			}
		}
		//?} else {
		/*if (element instanceof net.minecraft.client.renderer.state.gui.ScreenArea area) {
			net.minecraft.client.gui.navigation.ScreenRectangle bounds = area.bounds();
			if (bounds != null) {
				indexBounds(element, bounds.top(), bounds.bottom());
			}
		}
		*///?}
	}

	private void indexBounds(Object element, int top, int bottom) {
		int b0 = band(Math.min(top, bottom));
		int b1 = band(Math.max(top, bottom));
		if (b1 - b0 >= WIDE_BANDS) {
			if (wideCount == wide.length) {
				wide = java.util.Arrays.copyOf(wide, wideCount * 2);
			}
			wide[wideCount++] = element;
			return;
		}
		for (int b = b0; b <= b1; b++) {
			Object[] list = bands[b];
			int n = bandCount[b];
			if (list == null) {
				list = bands[b] = new Object[8];
			} else if (n == list.length) {
				list = bands[b] = java.util.Arrays.copyOf(list, n * 2);
			}
			list[n] = element;
			bandCount[b] = n + 1;
		}
	}

	/**
	 * Whether any element of this list intersects {@code query} - vanilla's answer, found without testing every element
	 * once the list is big. Only the question's rectangle differs per game version.
	 */
	//? if <1.21.5 {
	/*public boolean anyIntersect(Object query) {
		return false;
	}
	*///?} else if <26.1 {
	public boolean anyIntersect(net.minecraft.client.gui.ScreenRect query) {
		if (!mayIntersect(query.getLeft(), query.getTop(), query.getRight(), query.getBottom())) {
			return false;
		}
		if (bands == null || indexBroken || AB && PerfAB.offPhase) {
			for (int i = 0, n = size(); i < n; i++) {
				if (hits(get(i), query)) {
					return true;
				}
			}
			return false;
		}
		for (int i = 0; i < wideCount; i++) {
			if (hits(wide[i], query)) {
				return true;
			}
		}
		int last = band(Math.max(query.getTop(), query.getBottom()));
		for (int b = band(Math.min(query.getTop(), query.getBottom())); b <= last; b++) {
			Object[] list = bands[b];
			for (int i = 0, n = bandCount[b]; i < n; i++) {
				if (hits(list[i], query)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean hits(Object element, net.minecraft.client.gui.ScreenRect query) {
		if (element instanceof net.minecraft.client.gui.render.state.GuiElementRenderState state) {
			net.minecraft.client.gui.ScreenRect bounds = state.bounds();
			return bounds != null && bounds.intersects(query);
		}
		return false;
	}
	//?} else {
	/*public boolean anyIntersect(net.minecraft.client.gui.navigation.ScreenRectangle query) {
		if (!mayIntersect(query.left(), query.top(), query.right(), query.bottom())) {
			return false;
		}
		if (bands == null || indexBroken || AB && PerfAB.offPhase) {
			for (int i = 0, n = size(); i < n; i++) {
				if (hits(get(i), query)) {
					return true;
				}
			}
			return false;
		}
		for (int i = 0; i < wideCount; i++) {
			if (hits(wide[i], query)) {
				return true;
			}
		}
		int last = band(Math.max(query.top(), query.bottom()));
		for (int b = band(Math.min(query.top(), query.bottom())); b <= last; b++) {
			Object[] list = bands[b];
			for (int i = 0, n = bandCount[b]; i < n; i++) {
				if (hits(list[i], query)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean hits(Object element, net.minecraft.client.gui.navigation.ScreenRectangle query) {
		if (element instanceof net.minecraft.client.renderer.state.gui.ScreenArea area) {
			net.minecraft.client.gui.navigation.ScreenRectangle bounds = area.bounds();
			return bounds != null && bounds.intersects(query);
		}
		return false;
	}
	*///?}

	@Override
	public boolean add(E element) {
		include(element);
		return super.add(element);
	}

	@Override
	public void add(int index, E element) {
		include(element);
		super.add(index, element);
	}

	@Override
	public E set(int index, E element) {
		indexBroken = true;
		include(element);
		return super.set(index, element);
	}

	@Override
	public E remove(int index) {
		indexBroken = true;
		return super.remove(index);
	}

	@Override
	public boolean remove(Object element) {
		indexBroken = true;
		return super.remove(element);
	}

	@Override
	public boolean removeIf(java.util.function.Predicate<? super E> filter) {
		indexBroken = true;
		return super.removeIf(filter);
	}

	@Override
	public boolean removeAll(Collection<?> elements) {
		indexBroken = true;
		return super.removeAll(elements);
	}

	@Override
	public boolean retainAll(Collection<?> elements) {
		indexBroken = true;
		return super.retainAll(elements);
	}

	@Override
	public void replaceAll(java.util.function.UnaryOperator<E> operator) {
		indexBroken = true;
		super.replaceAll(operator);
	}

	@Override
	public void clear() {
		indexBroken = true;
		super.clear();
	}

	@Override
	public boolean addAll(Collection<? extends E> elements) {
		elements.forEach(this::include);
		return super.addAll(elements);
	}

	@Override
	public boolean addAll(int index, Collection<? extends E> elements) {
		elements.forEach(this::include);
		return super.addAll(index, elements);
	}
}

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
				mask |= cells(bounds.getLeft(), bounds.getTop(), bounds.getRight(), bounds.getBottom());
				record(bounds.getLeft(), bounds.getTop(), bounds.getRight(), bounds.getBottom());
			} else {
				record(Integer.MAX_VALUE, 0, Integer.MIN_VALUE, 0);
			}
		} else {
			rectsBroken = true;
		}
		//?} else {
		/*if (element instanceof net.minecraft.client.renderer.state.gui.ScreenArea area) {
			net.minecraft.client.gui.navigation.ScreenRectangle bounds = area.bounds();
			if (bounds != null) {
				mask |= cells(bounds.left(), bounds.top(), bounds.right(), bounds.bottom());
				record(bounds.left(), bounds.top(), bounds.right(), bounds.bottom());
			} else {
				record(Integer.MAX_VALUE, 0, Integer.MIN_VALUE, 0);
			}
		} else {
			rectsBroken = true;
		}
		*///?}
	}

	// ---- the element rectangles as plain ints (see anyIntersect) ----

	private static final boolean RECTS = !Boolean.getBoolean("velo.noGuiLayerRects");
	/** {@code -Dvelo.perfAB=layerrects}: vanilla's scan in the odd seconds, for the in-run A/B. */
	private static final boolean AB = PerfAB.listed("layerrects");
	// grown on the first element: vanilla makes a fresh list per GUI node and element kind every frame, and an eager
	// 64-int array per list was 3.7% of the render thread's garbage at a busy spawn (2026-12-15)
	private static final int[] NO_RECTS = new int[0];
	private int[] rects = NO_RECTS;
	private int rectCount;
	private boolean rectsBroken;

	/** One element's rectangle, in the order the element was added; an element without bounds gets one that never intersects. */
	private void record(int left, int top, int right, int bottom) {
		if (rectsBroken || rectCount * 4 + 4 > rects.length && rects.length >= 1 << 20) {
			rectsBroken = true;
			return;
		}
		if (rectCount * 4 + 4 > rects.length) {
			rects = java.util.Arrays.copyOf(rects, Math.max(16, rects.length * 2));
		}
		int at = rectCount++ * 4;
		rects[at] = left;
		rects[at + 1] = top;
		rects[at + 2] = right;
		rects[at + 3] = bottom;
	}

	/**
	 * Whether any element intersects {@code query} - vanilla's answer (strict overlap, elements without bounds never), but
	 * read off the remembered ints instead of asking every element for its bounds record: with a long tab list or chat the
	 * "maybe" of the cell mask still left a few hundred of those calls per new element. Moved, replaced or removed
	 * elements (never happens in a frame's GUI state) fall back to vanilla's scan.
	 *
	 * @return 1 = yes, 0 = no, -1 = ask the game
	 */
	//? if <1.21.5 {
	/*public int anyIntersect(Object query) {
		return -1;
	}
	*///?} else if <26.1 {
	public int anyIntersect(net.minecraft.client.gui.ScreenRect query) {
		return anyIntersect(query.getLeft(), query.getTop(), query.getRight(), query.getBottom());
	}
	//?} else {
	/*public int anyIntersect(net.minecraft.client.gui.navigation.ScreenRectangle query) {
		return anyIntersect(query.left(), query.top(), query.right(), query.bottom());
	}
	*///?}

	private int anyIntersect(int ql, int qt, int qr, int qb) {
		if (!mayIntersect(ql, qt, qr, qb)) {
			return 0;
		}
		if (rectsBroken || !RECTS || rectCount != size() || AB && PerfAB.offPhase) {
			return -1;
		}
		int[] r = rects;
		for (int at = 0, end = rectCount * 4; at < end; at += 4) {
			if (r[at] < qr && r[at + 2] > ql && r[at + 1] < qb && r[at + 3] > qt) {
				return 1;
			}
		}
		return 0;
	}

	@Override
	public boolean add(E element) {
		include(element);
		return super.add(element);
	}

	@Override
	public E set(int index, E element) {
		rectsBroken = true;
		include(element);
		return super.set(index, element);
	}

	@Override
	public void add(int index, E element) {
		rectsBroken = true;
		include(element);
		super.add(index, element);
	}

	@Override
	public E remove(int index) {
		rectsBroken = true;
		return super.remove(index);
	}

	@Override
	public boolean remove(Object element) {
		rectsBroken = true;
		return super.remove(element);
	}

	@Override
	public boolean removeIf(java.util.function.Predicate<? super E> filter) {
		rectsBroken = true;
		return super.removeIf(filter);
	}

	@Override
	public void clear() {
		rectsBroken = true;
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

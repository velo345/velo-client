package net.veloclient.velo.client.hud;

/**
 * On-screen position of a HUD element, stored as a fraction of the screen
 * (0.0-1.0) so layouts survive resolution changes. Backs the drag-to-reposition
 * + snap-to-grid editor described in design spec sections 5 and 7.
 *
 * <p>Until the player drags it somewhere ({@link #placed()}), an element is laid out automatically
 * by {@link HudAutoLayout}: stacked into its screen corner ({@link #corner()}, derived from the
 * built-in default) below/above its neighbours - so nothing ever appears in the middle of the
 * screen or on top of another element.
 */
public final class HudPosition {

	private float xFraction;
	private float yFraction;
	/** New elements (and "Reset Layout") start a touch smaller than 1:1 - the full-size defaults crowded the screen (owner, 2026-11-06). */
	public static final float DEFAULT_SCALE = 0.9f;
	private float scale = DEFAULT_SCALE;
	/** What "Reset Layout" goes back to ({@link #DEFAULT_SCALE}, or 1:1 for vanilla parts like the hotbar). */
	private final float defaultScale;
	private final float defaultXFraction;
	private final float defaultYFraction;
	private final Corner corner;
	private boolean placed;
	/** Pixel position from the last automatic layout pass, valid for {@link #autoScreenW} x {@link #autoScreenH}. */
	private int autoX = Integer.MIN_VALUE;
	private int autoY;
	private int autoScreenW;
	private int autoScreenH;

	/** The card this element shares with others ({@link HudCards}), its place in it and whether the card stacks downward. */
	private String card;
	private int cardOrder;
	private boolean cardColumn;

	public String card() {
		return card;
	}

	public int cardOrder() {
		return cardOrder;
	}

	public boolean cardColumn() {
		return cardColumn;
	}

	public void setCard(String card, int order, boolean column) {
		this.card = card;
		this.cardOrder = order;
		this.cardColumn = column;
	}

	/** Same spot, size and hand-placed state as {@code other} (the members of one card). */
	public void copySpot(HudPosition other) {
		xFraction = other.xFraction;
		yFraction = other.yFraction;
		scale = other.scale;
		placed = other.placed;
		autoX = other.autoX;
		autoY = other.autoY;
		autoScreenW = other.autoScreenW;
		autoScreenH = other.autoScreenH;
	}

	/** Where an automatically placed element stacks. */
	public enum Corner { TOP_LEFT, LEFT_SIDE, TOP_RIGHT, RIGHT_SIDE, BOTTOM_RIGHT, TOP_CENTER,
		/** Just below-right of the crosshair (fight info you read while aiming); stacks downward. Explicit opt-in only. */
		CROSSHAIR,
		/**
		 * A vanilla part Velo only moves and scales (hotbar, chat): never stacked by {@link HudAutoLayout} - until it's
		 * dragged, its module sets the spot itself ({@link #setAuto}) from vanilla's own anchor.
		 */
		ANCHORED }

	public HudPosition(float xFraction, float yFraction) {
		this(xFraction, yFraction, cornerFor(xFraction, yFraction));
	}

	public HudPosition(float xFraction, float yFraction, Corner corner) {
		this(xFraction, yFraction, corner, DEFAULT_SCALE);
	}

	public HudPosition(float xFraction, float yFraction, Corner corner, float defaultScale) {
		this.defaultScale = defaultScale;
		this.scale = defaultScale;
		this.xFraction = xFraction;
		this.yFraction = yFraction;
		this.defaultXFraction = xFraction;
		this.defaultYFraction = yFraction;
		this.corner = corner;
	}

	/** Bottom-left is chat and the centre is the game itself, so those map to the sides instead. */
	private static Corner cornerFor(float x, float y) {
		boolean left = x < 0.34f;
		boolean right = x > 0.66f;
		boolean top = y < 0.34f;
		boolean bottom = y > 0.66f;
		if (left) {
			return top ? Corner.TOP_LEFT : Corner.LEFT_SIDE;
		}
		if (right && !top && !bottom) {
			return Corner.RIGHT_SIDE;
		}
		return top ? Corner.TOP_RIGHT : Corner.BOTTOM_RIGHT;
	}

	public Corner corner() {
		return corner;
	}

	public boolean placed() {
		return placed;
	}

	public void setPlaced(boolean placed) {
		this.placed = placed;
	}

	public boolean isDefault(float x, float y) {
		return Math.abs(x - defaultXFraction) < 0.005f && Math.abs(y - defaultYFraction) < 0.005f;
	}

	public void setAuto(int x, int y, int screenW, int screenH) {
		autoX = x;
		autoY = y;
		autoScreenW = screenW;
		autoScreenH = screenH;
	}

	private boolean autoValid(int screenW, int screenH) {
		return !placed && autoX != Integer.MIN_VALUE && autoScreenW == screenW && autoScreenH == screenH;
	}

	/** Back to the element's built-in default spot and size - the HUD editor's "Reset Layout". */
	public void resetToDefault() {
		set(defaultXFraction, defaultYFraction);
		scale = defaultScale;
		placed = false;
		card = null;
	}

	/**
	 * The scale the element is drawn at. Font atlases are sampled without smoothing, so one GUI pixel has to cover a whole
	 * number of screen pixels - at 90 % rows of every letter were simply dropped. The chosen size is kept, only drawn snapped.
	 */
	public float scale() {
		if (corner == Corner.ANCHORED) {
			return scale; // chat and hotbar: a free size slider, Minecraft's own art
		}
		int gui = Math.max(1, net.veloclient.velo.client.util.ClientCompat.guiScale());
		return Math.max(1, Math.round(gui * scale)) / (float) gui;
	}

	public void setScale(float scale) {
		this.scale = Math.clamp(scale, 0.5f, 3.0f);
	}

	public int resolveX(int screenWidth, int elementWidth) {
		if (autoValid(screenWidth, autoScreenH)) {
			return autoX;
		}
		return Math.round(xFraction * (screenWidth - elementWidth));
	}

	public int resolveY(int screenHeight, int elementHeight) {
		if (autoValid(autoScreenW, screenHeight)) {
			return autoY;
		}
		return Math.round(yFraction * (screenHeight - elementHeight));
	}

	public void set(float xFraction, float yFraction) {
		this.xFraction = Math.clamp(xFraction, 0f, 1f);
		this.yFraction = Math.clamp(yFraction, 0f, 1f);
	}

	/** Rounds to the nearest grid cell, e.g. 0.02 = 50x50 on-screen grid. */
	public void snapToGrid(float gridSize) {
		set(Math.round(xFraction / gridSize) * gridSize, Math.round(yFraction / gridSize) * gridSize);
	}

	public float xFraction() {
		return xFraction;
	}

	public float yFraction() {
		return yFraction;
	}
}

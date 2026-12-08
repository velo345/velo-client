package net.veloclient.velo.client.modules.performance;

import java.nio.FloatBuffer;

/**
 * Velo Turbo - hidden sections: one reduced depth picture of the terrain and the question "can this box be seen from
 * where the picture was taken, or from anywhere within {@link #DRIFT} blocks of it?". Pure math, no game classes.
 *
 * <p>Whether a box is hidden depends on where the eye is, not on where it looks, so the answer holds for every view
 * direction. The picture is a grid of {@link #TILE}-pixel tiles, each with the farthest and the nearest terrain it covers
 * (reversed depth: larger is nearer, 0 means nothing was drawn). A box counts as hidden only if it lies entirely inside
 * the picture and every tile it covers - widened by the parallax an eye drift can cause - has terrain in front of the
 * box's nearest point. Every doubt answers "visible".
 */
public final class OcclusionPicture {

	public static final int TILE = 8;
	/** How far the eye may move from where the picture was taken while its answers are still used. */
	public static final float DRIFT = 0.5f;
	/** Terrain must be this much nearer than the box. */
	private static final float SLACK = 0.5f;
	/** Boxes reaching this close to the eye plane are never called hidden. */
	private static final float NEAREST_W = 1.0f;
	private static final int LEVELS = 6;

	private final float[][] farthest = new float[LEVELS][];
	private final float[][] nearest = new float[LEVELS][];
	private final int[] columns = new int[LEVELS];
	private final int[] rows = new int[LEVELS];
	private final float[] matrix = new float[16];
	private final float[] row = new float[2];
	private float depthScale;
	private float depthOffset;
	private float focalX;
	private float focalY;
	private int width;
	private int height;
	private boolean topFirst;
	private float drift = DRIFT;

	/**
	 * @param tiles          row after row, two floats per tile: farthest raw depth, nearest raw depth
	 * @param viewProjection column-major, relative to the eye the picture was taken from
	 * @param firstRowBottom whether tile row 0 is the bottom of the screen (normalised device y -1)
	 */
	public void load(FloatBuffer tiles, int tilesX, int tilesY, int pixelWidth, int pixelHeight, float[] viewProjection, boolean firstRowBottom) {
		System.arraycopy(viewProjection, 0, matrix, 0, 16);
		width = pixelWidth;
		height = pixelHeight;
		// third row = -offset * fourth row + (0,0,0,scale): gives distance = scale / (raw + offset)
		int axis = Math.abs(matrix[3]) >= Math.abs(matrix[7]) ? 0 : 4;
		if (Math.abs(matrix[11]) > Math.abs(matrix[axis + 3])) {
			axis = 8;
		}
		depthOffset = -matrix[axis + 2] / matrix[axis + 3];
		depthScale = matrix[14] + depthOffset * matrix[15];
		focalX = (float) Math.sqrt(matrix[0] * matrix[0] + matrix[4] * matrix[4] + matrix[8] * matrix[8]) * pixelWidth * 0.5f;
		focalY = (float) Math.sqrt(matrix[1] * matrix[1] + matrix[5] * matrix[5] + matrix[9] * matrix[9]) * pixelHeight * 0.5f;
		int w = tilesX;
		int h = tilesY;
		for (int level = 0; level < LEVELS; level++) {
			columns[level] = w;
			rows[level] = h;
			if (farthest[level] == null || farthest[level].length < w * h) {
				farthest[level] = new float[w * h];
				nearest[level] = new float[w * h];
			}
			w = (w + 1) / 2;
			h = (h + 1) / 2;
		}
		float[] far0 = farthest[0];
		float[] near0 = nearest[0];
		for (int i = 0; i < tilesX * tilesY; i++) {
			far0[i] = tiles.get(i * 2);
			near0[i] = tiles.get(i * 2 + 1);
		}
		topFirst = !firstRowBottom;
		for (int level = 1; level < LEVELS; level++) {
			int below = columns[level - 1];
			int belowRows = rows[level - 1];
			for (int y = 0; y < rows[level]; y++) {
				for (int x = 0; x < columns[level]; x++) {
					float far = Float.MAX_VALUE;
					float near = 0f;
					for (int dy = 0; dy < 2; dy++) {
						for (int dx = 0; dx < 2; dx++) {
							int cx = Math.min(x * 2 + dx, below - 1);
							int cy = Math.min(y * 2 + dy, belowRows - 1);
							far = Math.min(far, farthest[level - 1][cy * below + cx]);
							near = Math.max(near, nearest[level - 1][cy * below + cx]);
						}
					}
					farthest[level][y * columns[level] + x] = far;
					nearest[level][y * columns[level] + x] = near;
				}
			}
		}
	}

	/** Box corners relative to the eye the picture was taken from. */
	public boolean hidden(float x0, float y0, float z0, float x1, float y1, float z1) {
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		float minW = Float.MAX_VALUE;
		float[] m = matrix;
		for (int corner = 0; corner < 8; corner++) {
			float x = (corner & 1) == 0 ? x0 : x1;
			float y = (corner & 2) == 0 ? y0 : y1;
			float z = (corner & 4) == 0 ? z0 : z1;
			float w = m[3] * x + m[7] * y + m[11] * z + m[15];
			if (!(w >= NEAREST_W)) {
				return false;
			}
			float sx = (m[0] * x + m[4] * y + m[8] * z + m[12]) / w;
			float sy = (m[1] * x + m[5] * y + m[9] * z + m[13]) / w;
			minX = Math.min(minX, sx);
			maxX = Math.max(maxX, sx);
			minY = Math.min(minY, sy);
			maxY = Math.max(maxY, sy);
			minW = Math.min(minW, w);
		}
		if (!(minX >= -1f && maxX <= 1f && minY >= -1f && maxY <= 1f)) {
			return false;
		}
		float left = (minX * 0.5f + 0.5f) * width;
		float right = (maxX * 0.5f + 0.5f) * width;
		float bottom = (minY * 0.5f + 0.5f) * height;
		float top = (maxY * 0.5f + 0.5f) * height;
		if (topFirst) {
			// pixel rows counted the way the tiles are stored
			float flipped = height - top;
			top = height - bottom;
			bottom = flipped;
		}
		if (!(depthScale > 0f) || !sample(left, bottom, right, top)) {
			return false;
		}
		// the most the box can slide past the nearest terrain in its area while the eye drifts
		float front = distance(row[1]);
		float slide = Math.max(0f, 1f / front - 1f / minW) * drift;
		if (!sample(left - slide * focalX - 1f, bottom - slide * focalY - 1f, right + slide * focalX + 1f, top + slide * focalY + 1f)) {
			return false;
		}
		return row[0] > 0f && distance(row[0]) < minW - SLACK;
	}

	/** Dev audit: 0 asks about exactly the viewpoint of the picture. */
	public void drift(float blocks) {
		drift = blocks;
	}

	/** Whether the box lies entirely inside the picture (dev audit: tells a turned camera from a wrong answer). */
	public boolean inView(float x0, float y0, float z0, float x1, float y1, float z1) {
		float[] m = matrix;
		for (int corner = 0; corner < 8; corner++) {
			float x = (corner & 1) == 0 ? x0 : x1;
			float y = (corner & 2) == 0 ? y0 : y1;
			float z = (corner & 4) == 0 ? z0 : z1;
			float w = m[3] * x + m[7] * y + m[11] * z + m[15];
			if (!(w >= NEAREST_W) || Math.abs(m[0] * x + m[4] * y + m[8] * z + m[12]) > w
					|| Math.abs(m[1] * x + m[5] * y + m[9] * z + m[13]) > w) {
				return false;
			}
		}
		return true;
	}

	private float distance(float raw) {
		float divisor = raw + depthOffset;
		return divisor > 0f ? depthScale / divisor : Float.MAX_VALUE;
	}

	/** Farthest and nearest raw depth over a pixel rectangle into {@link #row}; false if it leaves the picture. */
	private boolean sample(float left, float bottom, float right, float top) {
		if (!(left >= 0f && bottom >= 0f && right <= width && top <= height)) {
			return false;
		}
		int tx0 = (int) left / TILE;
		int ty0 = (int) bottom / TILE;
		int tx1 = Math.min((int) right / TILE, columns[0] - 1);
		int ty1 = Math.min((int) top / TILE, rows[0] - 1);
		int level = 0;
		while (level < LEVELS - 1 && ((tx1 >> level) - (tx0 >> level) > 7 || (ty1 >> level) - (ty0 >> level) > 7)) {
			level++;
		}
		float far = Float.MAX_VALUE;
		float near = 0f;
		for (int y = ty0 >> level; y <= ty1 >> level; y++) {
			for (int x = tx0 >> level; x <= tx1 >> level; x++) {
				far = Math.min(far, farthest[level][y * columns[level] + x]);
				near = Math.max(near, nearest[level][y * columns[level] + x]);
			}
		}
		row[0] = far;
		row[1] = near;
		return true;
	}
}

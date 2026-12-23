package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.emotes.EmoteProps;
import net.veloclient.velo.client.skins.SkinTryOn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A small software camera for GUI previews: textured quads and triangles (your own skin, a cosmetic's real mesh,
 * effect sprites) turned, seen a little from above, sorted back to front and handed to the GUI as a few flat
 * elements. No 3D render target, so a page full of tiles stays cheap.
 *
 * <p>Input space: skin pixels, x to the viewer's right, y up from the feet, z towards the viewer. Output
 * ("screen") coordinates are around that origin, y down; {@link Baked#draw} moves and scales them.
 */
final class ModelScene {

	private final float cos;
	private final float sin;
	private final float cp;
	private final float sp;

	private int count;
	private float[] xy = new float[8 * 256];
	private float[] uv = new float[8 * 256];
	private float[] depth = new float[256];
	private int[] color = new int[256];
	private int[] texture = new int[256];
	private final List<Identifier> textures = new ArrayList<>(4);

	/** {@code yaw}: the model turned about its upright axis; {@code pitch}: seen from this far above (radians). */
	ModelScene(float yaw, float pitch) {
		this.cos = (float) Math.cos(yaw);
		this.sin = (float) Math.sin(yaw);
		this.cp = (float) Math.cos(pitch);
		this.sp = (float) Math.sin(pitch);
	}

	float screenX(float x, float z) {
		return x * cos - z * sin;
	}

	float screenY(float x, float y, float z) {
		return -(y * cp - (x * sin + z * cos) * sp);
	}

	/** Larger = nearer to the viewer. */
	float depthOf(float x, float y, float z) {
		return (x * sin + z * cos) * cp + y * sp;
	}

	/** Whether a surface facing ({@code nx}, {@code ny}, {@code nz}) is turned to the viewer. */
	boolean facesViewer(float nx, float ny, float nz) {
		return depthOf(nx, ny, nz) > 0;
	}

	private int textureIndex(Identifier id) {
		int i = textures.indexOf(id);
		if (i < 0) {
			textures.add(id);
			i = textures.size() - 1;
		}
		return i;
	}

	/**
	 * One quad: {@code p} = 4 corners (x, y, z), {@code t} = their 4 (u, v) in 0..1, tinted {@code argb}.
	 * {@code bias} moves it nearer (or further) for sorting only.
	 */
	void quad(Identifier tex, float[] p, float[] t, int argb, float bias) {
		if (count == depth.length) {
			int n = count * 2;
			xy = Arrays.copyOf(xy, n * 8);
			uv = Arrays.copyOf(uv, n * 8);
			depth = Arrays.copyOf(depth, n);
			color = Arrays.copyOf(color, n);
			texture = Arrays.copyOf(texture, n);
		}
		int at = count * 8;
		float d = 0;
		for (int i = 0; i < 4; i++) {
			float x = p[i * 3], y = p[i * 3 + 1], z = p[i * 3 + 2];
			xy[at + i * 2] = screenX(x, z);
			xy[at + i * 2 + 1] = screenY(x, y, z);
			d += depthOf(x, y, z);
			uv[at + i * 2] = t[i * 2];
			uv[at + i * 2 + 1] = t[i * 2 + 1];
		}
		depth[count] = d / 4 + bias;
		color[count] = argb;
		texture[count] = textureIndex(tex);
		count++;
	}

	/** A square sprite facing the viewer, {@code half} pixels from its middle to its side, {@code squash} of its height. */
	void sprite(Identifier tex, float x, float y, float z, float half, float squash, float u0, float v0, float u1, float v1, int argb) {
		float[] corner = new float[] {-1, -1, -1, 1, 1, 1, 1, -1};
		if (count == depth.length) {
			// grow through quad() with a throwaway, then overwrite
			quad(tex, new float[12], new float[8], 0, 0);
			count--;
		}
		int at = count * 8;
		float sx = screenX(x, z), sy = screenY(x, y, z);
		for (int i = 0; i < 4; i++) {
			xy[at + i * 2] = sx + corner[i * 2] * half;
			xy[at + i * 2 + 1] = sy + corner[i * 2 + 1] * half * squash;
			uv[at + i * 2] = corner[i * 2] < 0 ? u0 : u1;
			uv[at + i * 2 + 1] = corner[i * 2 + 1] < 0 ? v0 : v1;
		}
		depth[count] = depthOf(x, y, z);
		color[count] = argb;
		texture[count] = textureIndex(tex);
		count++;
	}

	/** White dimmed by how the surface is turned to the light (in input space), with {@code alpha} 0-255 and tint {@code rgb}. */
	int shade(float nx, float ny, float nz, int alpha, int rgb) {
		float vx = screenX(nx, nz);
		float vz = nx * sin + nz * cos;
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		float lit = len < 1e-4f ? 0.9f : Math.abs(-0.3f * vx + 0.65f * ny + 0.7f * vz) / len;
		float k = Math.min(1f, 0.66f + 0.38f * lit);
		int r = Math.round(((rgb >> 16) & 0xFF) * k);
		int g = Math.round(((rgb >> 8) & 0xFF) * k);
		int b = Math.round((rgb & 0xFF) * k);
		return alpha << 24 | r << 16 | g << 8 | b;
	}

	// ------------------------------------------------------------------ your own player

	/** The skin the previews wear: the one being tried on, else your account's. */
	static Identifier skin() {
		Identifier trying = SkinTryOn.texture();
		return trying != null ? trying : SkinModelPreview.currentTexture();
	}

	static boolean slimSkin() {
		return SkinTryOn.texture() != null ? SkinTryOn.slim() : SkinModelPreview.currentSlim();
	}

	/** Which parts of the player {@link #player} draws. */
	static final int HEAD = 1;
	static final int TORSO = 2;
	static final int ARMS = 4;
	static final int LEGS = 8;
	static final int BODY = HEAD | TORSO | ARMS | LEGS;

	/** Skin pixels per block for things placed in the world around a player (the game draws the model at 0.9375). */
	static final float PIXELS_PER_BLOCK = 16f / 0.9375f;

	private float rollCos = 1;
	private float rollSin;
	private int tint = 0xFFFFFF;

	/** The player as the game shows a dying one: fallen {@code roll} radians to the side about the feet, tinted {@code rgb}. */
	void dying(int parts, float roll, int rgb) {
		rollCos = (float) Math.cos(roll);
		rollSin = (float) Math.sin(roll);
		tint = rgb;
		player(parts, 255);
		rollCos = 1;
		rollSin = 0;
		tint = 0xFFFFFF;
	}

	/**
	 * The geometry the game itself draws for auras and kill effects ({@code AuraFeatureRenderer.Mesh}: blocks around
	 * the feet, x y z u v colour, eight vertices a quad for its two sides).
	 */
	void effect(Identifier atlas, float[] data, int size) {
		float[] p = new float[12];
		float[] t = new float[8];
		for (int at = 0; at + 48 <= size; at += 48) {
			float low = -Float.MAX_VALUE;
			for (int k = 0; k < 4; k++) {
				int v = at + k * 6;
				p[k * 3] = data[v] * PIXELS_PER_BLOCK;
				p[k * 3 + 1] = data[v + 1] * PIXELS_PER_BLOCK;
				p[k * 3 + 2] = data[v + 2] * PIXELS_PER_BLOCK;
				t[k * 2] = data[v + 3];
				t[k * 2 + 1] = data[v + 4];
				low = Math.max(low, data[v + 1]);
			}
			// Lying on the ground: behind the whole player, however wide it is.
			quad(atlas, p, t, Float.floatToRawIntBits(data[at + 5]), low < 0.12f ? -1000 : 0);
		}
	}

	/** Your skin on the standing player model, feet at the origin, both skin layers. */
	void player(int parts, int alpha) {
		Identifier skin = skin();
		boolean slim = slimSkin();
		float arm = slim ? 3 : 4;
		// model space (y down, face towards -z): box origin and size, texture corner of the base and outer layer
		if ((parts & HEAD) != 0) {
			box(skin, -4, -8, -4, 8, 8, 8, 0, 0, 0, alpha);
			box(skin, -4, -8, -4, 8, 8, 8, 32, 0, 0.5f, alpha);
		}
		if ((parts & TORSO) != 0) {
			box(skin, -4, 0, -2, 8, 12, 4, 16, 16, 0, alpha);
			box(skin, -4, 0, -2, 8, 12, 4, 16, 32, 0.25f, alpha);
		}
		if ((parts & ARMS) != 0) {
			box(skin, -4 - arm, 0, -2, arm, 12, 4, 40, 16, 0, alpha);
			box(skin, -4 - arm, 0, -2, arm, 12, 4, 40, 32, 0.25f, alpha);
			box(skin, 4, 0, -2, arm, 12, 4, 32, 48, 0, alpha);
			box(skin, 4, 0, -2, arm, 12, 4, 48, 48, 0.25f, alpha);
		}
		if ((parts & LEGS) != 0) {
			box(skin, -3.9f, 12, -2, 4, 12, 4, 0, 16, 0, alpha);
			box(skin, -3.9f, 12, -2, 4, 12, 4, 0, 32, 0.25f, alpha);
			box(skin, -0.1f, 12, -2, 4, 12, 4, 16, 48, 0, alpha);
			box(skin, -0.1f, 12, -2, 4, 12, 4, 0, 48, 0.25f, alpha);
		}
	}

	/** A skin box in model space ({@code x0, y0, z0} its low corner), cut into small cells so it sorts against what's around it. */
	private void box(Identifier skin, float x0, float y0, float z0, float w, float h, float d, int u, int v, float grow, int alpha) {
		float ax = x0 - grow, ay = y0 - grow, az = z0 - grow;
		float bx = x0 + w + grow, by = y0 + h + grow, bz = z0 + d + grow;
		boolean outer = grow > 0;
		// each face: top-left, top-right, bottom-left corner (model space), normal (input space), texture rectangle
		face(skin, ax, ay, az, bx, ay, az, ax, by, az, 0, 0, 1, u + d, v + d, w, h, outer, alpha);                  // front
		face(skin, bx, ay, bz, ax, ay, bz, bx, by, bz, 0, 0, -1, u + 2 * d + w, v + d, w, h, outer, alpha);         // back
		face(skin, ax, ay, bz, ax, ay, az, ax, by, bz, -1, 0, 0, u, v + d, d, h, outer, alpha);                     // right hand side
		face(skin, bx, ay, az, bx, ay, bz, bx, by, az, 1, 0, 0, u + d + w, v + d, d, h, outer, alpha);              // left hand side
		face(skin, ax, ay, bz, bx, ay, bz, ax, ay, az, 0, 1, 0, u + d, v, w, d, outer, alpha);                      // top
		face(skin, ax, by, bz, bx, by, bz, ax, by, az, 0, -1, 0, u + d + w, v, w, d, outer, alpha);                 // bottom
	}

	private void face(Identifier skin, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
			float nx, float ny, float nz, float u, float v, float uw, float vh, boolean outer, int alpha) {
		if (!outer && !facesViewer(nx * rollCos + ny * rollSin, ny * rollCos - nx * rollSin, nz)) {
			return;
		}
		int across = Math.max(1, Math.round(uw / 2f));
		int down = Math.max(1, Math.round(vh / 2f));
		int argb = shade(nx * rollCos + ny * rollSin, ny * rollCos - nx * rollSin, nz, alpha, tint);
		float[] p = new float[12];
		float[] t = new float[8];
		for (int i = 0; i < across; i++) {
			for (int j = 0; j < down; j++) {
				for (int k = 0; k < 4; k++) {
					float s = (i + (k == 2 || k == 3 ? 1 : 0)) / (float) across;
					float r = (j + (k == 1 || k == 2 ? 1 : 0)) / (float) down;
					float mx = x0 + (x1 - x0) * s + (x2 - x0) * r;
					float my = y0 + (y1 - y0) * s + (y2 - y0) * r;
					float mz = z0 + (z1 - z0) * s + (z2 - z0) * r;
					p[k * 3] = mx * rollCos + (24 - my) * rollSin;
					p[k * 3 + 1] = (24 - my) * rollCos - mx * rollSin;
					p[k * 3 + 2] = -mz;
					t[k * 2] = (u + s * uw) / 64f;
					t[k * 2 + 1] = (v + r * vh) / 64f;
				}
				quad(skin, p, t, argb, 0);
			}
		}
	}

	// ------------------------------------------------------------------ cosmetic meshes

	/** A bone-space mesh (skin pixels, y down, face towards -z) hung at the bone's pivot (model space). */
	void mesh(Identifier tex, EmoteProps.Mesh mesh, float px, float py, float pz, float bias) {
		float[] v = mesh.vertices();
		int[] tris = mesh.triangles();
		float[] p = new float[12];
		float[] t = new float[8];
		for (int i = 0; i + 2 < tris.length; i += 3) {
			float nx = 0, ny = 0, nz = 0;
			for (int k = 0; k < 4; k++) {
				int at = tris[i + Math.min(k, 2)] * 8;
				p[k * 3] = v[at] + px;
				p[k * 3 + 1] = 24 - (v[at + 1] + py);
				p[k * 3 + 2] = -(v[at + 2] + pz);
				t[k * 2] = v[at + 6];
				t[k * 2 + 1] = v[at + 7];
				if (k < 3) {
					nx += v[at + 3];
					ny -= v[at + 4];
					nz -= v[at + 5];
				}
			}
			quad(tex, p, t, shade(nx, ny, nz, 255, 0xFFFFFF), bias);
		}
	}

	/** Indexed triangles in model space, {@code positions} in blocks (6 floats a vertex: position, normal) - the wings' layout. */
	void triangles(Identifier tex, float[] positions, float[] texcoords, int[] tris, int rgb) {
		float[] p = new float[12];
		float[] t = new float[8];
		for (int i = 0; i + 2 < tris.length; i += 3) {
			float nx = 0, ny = 0, nz = 0;
			for (int k = 0; k < 4; k++) {
				int vertex = tris[i + Math.min(k, 2)];
				int at = vertex * 6;
				p[k * 3] = positions[at] * 16;
				p[k * 3 + 1] = 24 - positions[at + 1] * 16;
				p[k * 3 + 2] = -positions[at + 2] * 16;
				t[k * 2] = texcoords[vertex * 2];
				t[k * 2 + 1] = texcoords[vertex * 2 + 1];
				if (k < 3) {
					nx += positions[at + 3];
					ny -= positions[at + 4];
					nz -= positions[at + 5];
				}
			}
			quad(tex, p, t, shade(nx, ny, nz, 255, rgb), 0);
		}
	}

	// ------------------------------------------------------------------ out

	/** A finished picture: quads back to front, grouped by texture. Immutable. */
	static final class Baked {
		private record Run(Identifier texture, float[] xy, float[] uv, int[] colors, int quads) {
		}

		private final List<Run> runs;
		final float minX;
		final float minY;
		final float maxX;
		final float maxY;

		private Baked(List<Run> runs, float minX, float minY, float maxX, float maxY) {
			this.runs = runs;
			this.minX = minX;
			this.minY = minY;
			this.maxX = maxX;
			this.maxY = maxY;
		}

		boolean isEmpty() {
			return runs.isEmpty();
		}

		/** Draws it with the scene's origin at ({@code x}, {@code y}), {@code scale} GUI pixels per input pixel. */
		void draw(DrawContext context, float x, float y, float scale) {
			if (runs.isEmpty()) {
				return;
			}
			context.getMatrices().pushMatrix();
			context.getMatrices().translate(x, y);
			context.getMatrices().scale(scale, scale);
			for (Run run : runs) {
				VeloMeshElement.submit(context, run.texture, run.xy, run.uv, run.colors, run.quads, minX, minY, maxX, maxY);
			}
			context.getMatrices().popMatrix();
		}
	}

	Baked bake() {
		long[] order = new long[count];
		for (int i = 0; i < count; i++) {
			int bits = Float.floatToIntBits(depth[i]);
			long key = bits < 0 ? ~bits & 0xFFFFFFFFL : (bits | 0x80000000L) & 0xFFFFFFFFL;
			order[i] = key << 32 | i;
		}
		Arrays.sort(order);
		List<Baked.Run> runs = new ArrayList<>();
		float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
		int start = 0;
		while (start < count) {
			int tex = texture[(int) order[start]];
			int end = start + 1;
			while (end < count && texture[(int) order[end]] == tex) {
				end++;
			}
			int n = end - start;
			float[] outXy = new float[n * 8];
			float[] outUv = new float[n * 8];
			int[] outColor = new int[n * 4];
			for (int q = 0; q < n; q++) {
				int from = (int) order[start + q];
				float area = 0;
				for (int k = 0; k < 4; k++) {
					float ax = xy[from * 8 + k * 2], ay = xy[from * 8 + k * 2 + 1];
					int next = (k + 1) & 3;
					area += ax * xy[from * 8 + next * 2 + 1] - xy[from * 8 + next * 2] * ay;
					minX = Math.min(minX, ax);
					minY = Math.min(minY, ay);
					maxX = Math.max(maxX, ax);
					maxY = Math.max(maxY, ay);
				}
				// GUI quads are culled unless wound like vanilla's (top-left, bottom-left, bottom-right, top-right).
				boolean flip = area > 0;
				for (int k = 0; k < 4; k++) {
					int s = flip ? (4 - k) & 3 : k;
					outXy[q * 8 + k * 2] = xy[from * 8 + s * 2];
					outXy[q * 8 + k * 2 + 1] = xy[from * 8 + s * 2 + 1];
					outUv[q * 8 + k * 2] = uv[from * 8 + s * 2];
					outUv[q * 8 + k * 2 + 1] = uv[from * 8 + s * 2 + 1];
					outColor[q * 4 + k] = color[from];
				}
			}
			runs.add(new Baked.Run(textures.get(tex), outXy, outUv, outColor, n));
			start = end;
		}
		return new Baked(runs, minX, minY, maxX, maxY);
	}
}

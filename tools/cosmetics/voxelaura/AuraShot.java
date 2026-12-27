package net.veloclient.legacy.cosmetics;

import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Offline look at the voxel auras (make_previews.py): the 1.8.9 mesh builder, software-rasterized - its sorted translucent quads, no depth written, like the game. */
public final class AuraShot {
	static int W, H;
	static float[] depth;
	static float[] col; // r g b per pixel 0..1
	static int[] atlas;
	static int AW, AH;
	static float[] C = new float[3], R = new float[3], U = new float[3], Fw = new float[3];
	static int quads;
	static float focal, lookY = 1.6f, solidAlpha = 1;

	static void camera(float yaw, float dist, float height) {
		C[0] = (float) Math.sin(yaw) * dist; C[1] = height; C[2] = (float) Math.cos(yaw) * dist;
		float[] t = {0, lookY, 0};
		float fx = t[0] - C[0], fy = t[1] - C[1], fz = t[2] - C[2];
		float l = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
		Fw[0] = fx / l; Fw[1] = fy / l; Fw[2] = fz / l;
		R[0] = -Fw[2]; R[1] = 0; R[2] = Fw[0];
		l = (float) Math.sqrt(R[0] * R[0] + R[2] * R[2]);
		R[0] /= l; R[2] /= l;
		U[0] = R[1] * Fw[2] - R[2] * Fw[1]; U[1] = R[2] * Fw[0] - R[0] * Fw[2]; U[2] = R[0] * Fw[1] - R[1] * Fw[0];
	}

	static float[] project(float x, float y, float z) {
		float dx = x - C[0], dy = y - C[1], dz = z - C[2];
		float vx = dx * R[0] + dy * R[1] + dz * R[2], vy = dx * U[0] + dy * U[1] + dz * U[2], vz = dx * Fw[0] + dy * Fw[1] + dz * Fw[2];
		if (vz < 0.05f) vz = 0.05f;
		return new float[] {W / 2f + vx * focal / vz, H * 0.5f - vy * focal / vz, vz};
	}

	/** tri with attributes (u, v, r, g, b, a) per vertex; solid = writes depth and ignores texture. */
	static void tri(float[] a, float[] b, float[] c, float[] ta, float[] tb, float[] tc, boolean solid) {
		float area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
		if (Math.abs(area) < 1e-6f) return;
		int x0 = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0])))), x1 = Math.min(W - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
		int y0 = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1])))), y1 = Math.min(H - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			float px = x + 0.5f, py = y + 0.5f;
			float w0 = ((b[0] - px) * (c[1] - py) - (b[1] - py) * (c[0] - px)) / area;
			float w1 = ((c[0] - px) * (a[1] - py) - (c[1] - py) * (a[0] - px)) / area;
			float w2 = 1 - w0 - w1;
			if (w0 < 0 || w1 < 0 || w2 < 0) continue;
			float iz = w0 / a[2] + w1 / b[2] + w2 / c[2];
			float z = 1 / iz;
			int i = y * W + x;
			if (z >= depth[i]) continue;
			float q0 = w0 / a[2] * z, q1 = w1 / b[2] * z, q2 = w2 / c[2] * z;
			float r = q0 * ta[2] + q1 * tb[2] + q2 * tc[2], g = q0 * ta[3] + q1 * tb[3] + q2 * tc[3], bl = q0 * ta[4] + q1 * tb[4] + q2 * tc[4];
			float al = q0 * ta[5] + q1 * tb[5] + q2 * tc[5];
			if (solid) {
				if (solidAlpha >= 1) depth[i] = z;
				col[i * 3] += (r - col[i * 3]) * solidAlpha; col[i * 3 + 1] += (g - col[i * 3 + 1]) * solidAlpha; col[i * 3 + 2] += (bl - col[i * 3 + 2]) * solidAlpha;
				continue;
			}
			float u = (q0 * ta[0] + q1 * tb[0] + q2 * tc[0]) * AW - 0.5f, v = (q0 * ta[1] + q1 * tb[1] + q2 * tc[1]) * AH - 0.5f;
			int ux = (int) Math.floor(u), vy = (int) Math.floor(v);
			float fu = u - ux, fv = v - vy;
			float sr = 0, sg = 0, sb = 0, sa = 0;
			for (int k = 0; k < 4; k++) {
				int tx = Math.max(0, Math.min(AW - 1, ux + (k & 1))), ty = Math.max(0, Math.min(AH - 1, vy + (k >> 1)));
				float wgt = ((k & 1) == 0 ? 1 - fu : fu) * ((k >> 1) == 0 ? 1 - fv : fv);
				int p = atlas[ty * AW + tx];
				sr += wgt * ((p >> 16) & 255) / 255f; sg += wgt * ((p >> 8) & 255) / 255f; sb += wgt * (p & 255) / 255f; sa += wgt * (p >>> 24) / 255f;
			}
			float alpha = sa * al;
			col[i * 3] = col[i * 3] * (1 - alpha) + sr * r * alpha;
			col[i * 3 + 1] = col[i * 3 + 1] * (1 - alpha) + sg * g * alpha;
			col[i * 3 + 2] = col[i * 3 + 2] * (1 - alpha) + sb * bl * alpha;
		}
	}

	static void box(float x0, float y0, float z0, float x1, float y1, float z1, float r, float g, float b) {
		float[][] p = new float[8][];
		for (int i = 0; i < 8; i++) p[i] = project((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1);
		int[][] faces = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
		float[] shade = {0.8f, 0.8f, 0.5f, 1f, 0.62f, 0.62f};
		for (int f = 0; f < 6; f++) {
			float[] t = {0, 0, r * shade[f], g * shade[f], b * shade[f], 1};
			tri(p[faces[f][0]], p[faces[f][1]], p[faces[f][2]], t, t, t, true);
			tri(p[faces[f][0]], p[faces[f][2]], p[faces[f][3]], t, t, t, true);
		}
	}


	static BufferedImage shot(AuraEffects.Emitter e, AuraEffects.Settings s, int w, int h, float yaw, float dist, float camY, float figure) {
		W = w; H = h;
		depth = new float[w * h];
		col = new float[w * h * 3];
		java.util.Arrays.fill(depth, 1e9f);
		focal = h / 2f / (float) Math.tan(Math.toRadians(17));
		camera(yaw, dist, camY);
		for (int i = 0; i < w * h; i++) { col[i * 3] = 0.075f; col[i * 3 + 1] = 0.078f; col[i * 3 + 2] = 0.098f; }
		// the ground: a dim checker of blocks
		solidAlpha = 0.999f;
		for (int gx = -4; gx < 4; gx++) for (int gz = -4; gz < 4; gz++) {
			float v = ((gx + gz) & 1) == 0 ? 0.105f : 0.092f;
			float[] t = {0, 0, v, v * 1.03f, v * 1.25f, 1};
			float[] p0 = project(gx, 0, gz), p1 = project(gx + 1, 0, gz), p2 = project(gx + 1, 0, gz + 1), p3 = project(gx, 0, gz + 1);
			tri(p0, p1, p2, t, t, t, true); tri(p0, p2, p3, t, t, t, true);
		}
		if (figure > 0.01f) {
			solidAlpha = figure >= 1 ? 1 : figure;
			float px = 1.8f / 32, cr = 0.2f, cg = 0.21f, cb = 0.27f;
			box(-4 * px, 0, -2 * px, 4 * px, 12 * px, 2 * px, cr * 0.9f, cg * 0.9f, cb * 0.9f);
			box(-4 * px, 12 * px, -2 * px, 4 * px, 24 * px, 2 * px, cr, cg, cb);
			box(-8 * px, 12 * px, -2 * px, -4 * px, 24 * px, 2 * px, cr * 0.92f, cg * 0.92f, cb * 0.92f);
			box(4 * px, 12 * px, -2 * px, 8 * px, 24 * px, 2 * px, cr * 0.92f, cg * 0.92f, cb * 0.92f);
			box(-4 * px, 24 * px, -4 * px, 4 * px, 32 * px, 4 * px, cr * 1.1f, cg * 1.1f, cb * 1.1f);
		}
		solidAlpha = 1;
		if (e != null) {
		AuraMesh mesh = new AuraMesh();
		float l = (float) Math.sqrt(C[0] * C[0] + C[2] * C[2]);
		mesh.faceX = C[0] / l; mesh.faceZ = C[2] / l;
		mesh.camX = C[0]; mesh.camY = C[1]; mesh.camZ = C[2];
		e.draw(s, 0, 0, 0, mesh);
		mesh.sort();
		quads = mesh.size / 48;
		float[] d = mesh.data;
		for (int q = 0; q + 48 <= mesh.size; q += 48) {
			float[][] p = new float[4][], t = new float[4][];
			for (int k = 0; k < 4; k++) {
				int o = q + k * 6;
				p[k] = project(d[o], d[o + 1], d[o + 2]);
				int c = Float.floatToRawIntBits(d[o + 5]);
				t[k] = new float[] {d[o + 3], d[o + 4], ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f};
			}
			tri(p[0], p[1], p[2], t[0], t[1], t[2], false);
			tri(p[0], p[2], p[3], t[0], t[2], t[3], false);
		}
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		for (int i = 0; i < w * h; i++) {
			int r = Math.min(255, Math.round(col[i * 3] * 255)), g = Math.min(255, Math.round(col[i * 3 + 1] * 255)), b = Math.min(255, Math.round(col[i * 3 + 2] * 255));
			img.setRGB(i % w, i / w, r << 16 | g << 8 | b);
		}
		return img;
	}

	/** args: atlas.png outDir ids colour size seconds [aura size] [ms per step] - writes outDir/<id>/f###.png, 25 fps, front and back three-quarter view. */
	public static void main(String[] args) throws Exception {
		BufferedImage a = ImageIO.read(new File(args[0]));
		AW = a.getWidth(); AH = a.getHeight();
		atlas = a.getRGB(0, 0, AW, AH, null, 0, AW);
		int size = Integer.parseInt(args[4]);
		int frames = Math.round(Float.parseFloat(args[5]) * 25);
		float scale = args.length > 6 ? Float.parseFloat(args[6]) : 1;
		float walk = args.length > 7 ? Float.parseFloat(args[7]) : 0;
		double z = 0;
		AuraEffects.Settings s = new AuraEffects.Settings(scale, 1, 1, Integer.parseInt(args[3]));
		for (String id : args[2].split(",")) {
			File dir = new File(args[1], id);
			dir.mkdirs();
			AuraEffects.Emitter e = new AuraEffects.Emitter(AuraEffects.kind(id));
			for (int i = 0; i < 150; i++) e.update(0.02f, s, 0, 0, z += walk * 0.02);
			int most = 0;
			int air = 300;
			float hp = 20;
			for (int n = 0; n < frames; n++) {
				// a hit after one second, three hearts gone, healing half a heart at a time; the bubbles dive for most of the clip, faster than the real 15 s
				float at = n / 25f;
				hp = n == 25 ? 13 : n > 60 && n % 10 == 0 ? Math.min(20, hp + 1) : hp;
				air = at > 1 && at < frames / 25f * 0.65f ? Math.max(0, air - 4) : Math.min(300, air + 6);
				e.vitals(hp, 20, n >= 25 && n < 38 ? 10 - (n - 25) * 10 / 13 : 0, air, 300);
				for (int k = 0; k < 2; k++) e.update(0.02f, s, 0, 0, z += walk * 0.02);
				BufferedImage both = new BufferedImage(size * 2, size, BufferedImage.TYPE_INT_RGB);
				lookY = 1.08f;
				both.getGraphics().drawImage(shot(e, s, size, size, 0.45f, 4.6f, 2.0f, 1), 0, 0, null);
				most = Math.max(most, quads);
				both.getGraphics().drawImage(shot(e, s, size, size, 0.45f + 2.6f, 4.6f, 1.3f, 1), size, 0, null);
				ImageIO.write(both, "png", new File(dir, String.format("f%03d.png", n)));
			}
			System.out.println(id + " most quads " + most);
		}
	}
}

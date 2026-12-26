package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.client.util.IrisPack;
import net.veloclient.velo.client.util.WorldInfo;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Lamps;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Texts standing in the world and lamps. A text is a real thing: a front and a back with its picture on them and sides
 * along the letters' edges, drawn through the game's own queue (so shader packs light it and let it cast shadows). Its
 * glow, a lamp's light and - without a shader pack - its shadow are laid over the finished world by its depth.
 */
final class StudioType {

	private static final double EVER = 1e6;

	/** One text as it is on the GPU. */
	private static final class Kept {
		String key = "";
		String face;
		TypeRaster.Result at;
		int w;
		int h;
		double em;
		String glowKey = "";
		String glow;
		TypeRaster.Result glowAt;
		int glowW;
		int glowH;
		double glowEm;
		String loopKey = "";
		TypeRaster.Layout layout;
		List<List<double[]>> loops;
		String sideKey = "";
		StudioMesh sides;
		/** How much of it is there: letters fade in one by one. */
		double part;
		/** This frame's place. */
		double x;
		double y;
		double z;
		double yaw;
		double pitch;
		double roll;
		double scale;
		double depth;
		double opacity;
		boolean shown;
	}

	private static final Map<String, Kept> KEPT = new HashMap<>();
	private static final Map<Long, int[]> LAMPS = new HashMap<>();
	private static final Object[] LEVELS = new Object[16];
	private static String white;
	private static double now;
	private static boolean lit;

	private StudioType() {
	}

	private static double v(Scene.Thing t, String id, double at) {
		for (Param p : t.params()) {
			if (p.id().equals(id)) {
				return t.props.get(p, at);
			}
		}
		return 0;
	}

	private static double length(Scene.Thing t) {
		return t.to > 0 ? t.to - t.from : EVER;
	}

	// ---- every frame ----

	static void update(Scene scene, double t) {
		now = t;
		KEPT.entrySet().removeIf(e -> {
			if (scene.thing(e.getKey()) != null) {
				return false;
			}
			free(e.getKey(), e.getValue());
			return true;
		});
		lit = false;
		double[] cam = StudioWorld.camera();
		if (cam == null) {
			return;
		}
		for (Scene.Type3D x : scene.texts) {
			Kept k = KEPT.computeIfAbsent(x.id, i -> new Kept());
			k.shown = false;
			if (!x.there(t)) {
				continue;
			}
			place(x, k, t, cam);
			if (k.opacity > 0.003 && k.scale > 0.001) {
				picture(x, k, t, cam);
				k.shown = k.at != null;
				lit |= k.shown && (glows(x, t) > 0.001 || v(x, "cast", t) > 0.5);
			}
		}
		for (Scene.Light l : shining(scene)) {
			lit |= l.there(t) && v(l, "strength", t) > 0;
			if (l.file != null && l.there(t)) {
				StudioPictures.world(l.file);
			}
		}
		lamps(scene, t);
	}

	/** The lamps and the light that effects give off. */
	private static List<Scene.Light> shining(Scene scene) {
		List<Scene.Light> more = StudioEffects.lights();
		if (more.isEmpty()) {
			return scene.lights;
		}
		List<Scene.Light> all = new ArrayList<>(scene.lights);
		all.addAll(more);
		return all;
	}

	/** Whether this moment has anything that lights or shades the world: its depth is needed. */
	static boolean lit() {
		return lit;
	}

	private static void free(String id, Kept k) {
		StudioDraw.free("face " + id);
		StudioDraw.free("glow " + id);
	}

	static void clear() {
		if (KEPT.isEmpty() && LAMPS.isEmpty()) {
			return;
		}
		KEPT.forEach(StudioType::free);
		KEPT.clear();
		if (!StudioGround.fresh()) {
			LAMPS.values().forEach(StudioType::out);
		}
		LAMPS.clear();
		lit = false;
	}

	/** Another world: none of the lamps is there. */
	static void forget() {
		LAMPS.clear();
	}

	private static void place(Scene.Type3D x, Kept k, double t, double[] cam) {
		k.x = v(x, "x", t);
		k.y = v(x, "y", t);
		k.z = v(x, "z", t);
		k.scale = v(x, "scale", t);
		k.depth = v(x, "depth", t);
		k.opacity = v(x, "opacity", t);
		k.yaw = v(x, "yaw", t);
		k.pitch = v(x, "pitch", t);
		k.roll = v(x, "roll", t);
		if (v(x, "face_camera", t) > 0.5) {
			double dx = cam[0] - k.x;
			double dy = cam[1] - k.y;
			double dz = cam[2] - k.z;
			k.yaw += Math.toDegrees(Math.atan2(-dx, dz));
			k.pitch -= Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
		}
	}

	private static double glows(Scene.Type3D x, double t) {
		return v(x, "glow", t) * v(x, "glow_light", t);
	}

	/** The text's picture (only drawn again if something about it changed), its glow and its sides. */
	private static void picture(Scene.Type3D x, Kept k, double t, double[] cam) {
		double local = t - x.from;
		double len = length(x);
		String shown = x.text.shown(x.props, t, len, t);
		boolean moving = TypeRaster.moving(x.text, x.props, x.inAnim, x.outAnim, local, len);
		// as sharp as it is big on the screen, in steps
		double far = Math.max(0.5, Math.sqrt(Math.pow(k.x - cam[0], 2) + Math.pow(k.y - cam[1], 2) + Math.pow(k.z - cam[2], 2)));
		double px = k.scale / far * net.veloclient.velo.client.util.ClientCompat.framebufferHeight() / (2 * StudioWorld.zoom()) * 1.2;
		double em = Math.pow(2, Math.ceil(Math.log(Math.max(1, px)) / Math.log(2) * 2) / 2);
		em = Math.max(32, Math.min(moving ? 144 : 288, em));
		if (k.em > em && k.em <= em * 2.1 && (!moving || k.em <= 144)) {
			// going away: the sharper one is fine for a while
			em = k.em;
		}
		// keyframes run in the recording's time, the way in and out from when it is there: one clock for both
		var props = x.props;
		if (x.from != 0) {
			props = x.props.copy();
			props.shift(-x.from);
		}
		String look = StudioProject.GSON.toJson(x.text) + Items.values(x.props, t, TypeStyle.PARAMS) + shown;
		String when = moving ? "@" + local + StudioProject.GSON.toJson(x.inAnim) + StudioProject.GSON.toJson(x.outAnim) : "";
		String key = look + when + Math.round(em * 8);
		if (!key.equals(k.key)) {
			k.key = key;
			k.em = em;
			k.at = TypeRaster.draw(x.text, props, x.inAnim, x.outAnim, local, len, t, em, 4096, 2048, TypeRaster.FACE);
			if (k.at != null) {
				k.w = k.at.image().getWidth();
				k.h = k.at.image().getHeight();
				k.face = StudioDraw.picture("face " + x.id, k.at.image());
			}
			k.layout = null;
		}
		if (k.at == null) {
			k.part = 0;
			return;
		}
		if (v(x, "glow", t) > 0.003) {
			double small = Math.min(em, 36);
			String gk = look + when;
			if (!gk.equals(k.glowKey)) {
				k.glowKey = gk;
				k.glowEm = small;
				k.glowAt = TypeRaster.draw(x.text, props, x.inAnim, x.outAnim, local, len, t, small, 2048, 1024, TypeRaster.GLOW);
				if (k.glowAt != null) {
					k.glowW = k.glowAt.image().getWidth();
					k.glowH = k.glowAt.image().getHeight();
					k.glow = StudioDraw.picture("glow " + x.id, k.glowAt.image());
				}
			}
		} else {
			k.glowAt = null;
			k.glowKey = "";
		}
		sides(x, k, props, local, len, shown, look, when, (int) v(x, "side_color", t));
	}

	/** Walls along the letters' edges, one deep. */
	private static void sides(Scene.Type3D x, Kept k, net.veloclient.velo.devbuild.rewind.studio.Anim props, double t, double len, String shown, String look, String when,
			int color) {
		String key = look + when + color;
		if (key.equals(k.sideKey) && k.sides != null) {
			return;
		}
		k.sideKey = key;
		TypeRaster.Layout l = TypeRaster.layout(x.text, props, t, shown);
		double thick = props.get(TypeStyle.param("outline"), t) + props.get(TypeStyle.param("outline2"), t);
		String loopKey = look + Math.round(thick * 1000);
		if (!loopKey.equals(k.loopKey) || k.loops.size() != l.glyphs().size()) {
			k.loopKey = loopKey;
			k.loops = new ArrayList<>();
			for (TypeRaster.Glyph g : l.glyphs()) {
				k.loops.add(TypeRaster.loops(TypeRaster.thick(g.shape(), thick), 0.006));
			}
		}
		double[][] middle = TypeRaster.around(x.text, l, x.inAnim, x.outAnim, t, len);
		StudioMesh m = new StudioMesh();
		double part = 0;
		int argb = 0xFF000000 | color;
		for (int i = 0; i < l.glyphs().size(); i++) {
			TypeRaster.Glyph g = l.glyphs().get(i);
			Items.Pose p = TypeRaster.pose(x.text, props, x.inAnim, x.outAnim, l, g, t, len);
			part += Math.max(0, Math.min(1, p.alpha));
			if (p.alpha < 0.5 || p.scale < 0.003) {
				continue;
			}
			wall(m, k.loops.get(i), TypeRaster.place(g, p, middle == null ? null : middle[i]), argb);
		}
		k.part = l.glyphs().isEmpty() ? 0 : part / l.glyphs().size();
		k.sides = m;
	}

	private static void wall(StudioMesh m, List<double[]> loops, AffineTransform a, int color) {
		double biggest = 0;
		double sign = 1;
		for (double[] l : loops) {
			double area = 0;
			for (int i = 0; i < l.length; i += 2) {
				int j = (i + 2) % l.length;
				area += l[i] * l[j + 1] - l[j] * l[i + 1];
			}
			if (Math.abs(area) > biggest) {
				biggest = Math.abs(area);
				sign = Math.signum(area) * (a.getDeterminant() < 0 ? -1 : 1);
			}
		}
		for (double[] l : loops) {
			double[] q = new double[l.length];
			a.transform(l, 0, q, 0, l.length / 2);
			int n = q.length / 2;
			double[] nx = new double[n];
			double[] ny = new double[n];
			for (int i = 0; i < n; i++) {
				int j = (i + 1) % n;
				double dx = q[j * 2] - q[i * 2];
				double dy = q[j * 2 + 1] - q[i * 2 + 1];
				double d = Math.max(1e-9, Math.hypot(dx, dy));
				nx[i] = dy / d * sign;
				ny[i] = -dx / d * sign;
			}
			for (int i = 0; i < n; i++) {
				int j = (i + 1) % n;
				int b = (i + n - 1) % n;
				// round where the edge is a curve
				boolean before = nx[i] * nx[b] + ny[i] * ny[b] > 0.8;
				boolean after = nx[i] * nx[j] + ny[i] * ny[j] > 0.8;
				double ax = before ? nx[i] + nx[b] : nx[i];
				double ay = before ? ny[i] + ny[b] : ny[i];
				double cx = after ? nx[i] + nx[j] : nx[i];
				double cy = after ? ny[i] + ny[j] : ny[i];
				double x0 = q[i * 2];
				double y0 = -q[i * 2 + 1];
				double x1 = q[j * 2];
				double y1 = -q[j * 2 + 1];
				m.corner(x0, y0, 0.5, 0.02, 0.02, ax, -ay, 0, color);
				m.corner(x0, y0, -0.5, 0.02, 0.02, ax, -ay, 0, color);
				m.corner(x1, y1, -0.5, 0.02, 0.02, cx, -cy, 0, color);
				m.corner(x1, y1, 0.5, 0.02, 0.02, cx, -cy, 0, color);
			}
		}
	}

	// ---- drawing ----

	private static Matrix4f turned(Kept k) {
		return new Matrix4f().rotateY((float) Math.toRadians(-k.yaw)).rotateX((float) Math.toRadians(k.pitch)).rotateZ((float) Math.toRadians(-k.roll));
	}

	static void draw(Object queue, Matrix4fc at, double ax, double ay, double az) {
		Scene scene = Studio.scene();
		if (scene == null) {
			return;
		}
		if (white == null) {
			BufferedImage w = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
			java.util.Arrays.fill(((java.awt.image.DataBufferInt) w.getRaster().getDataBuffer()).getData(), 0xFFFFFFFF);
			white = StudioDraw.picture("white", w);
		}
		for (Scene.Type3D x : scene.texts) {
			Kept k = KEPT.get(x.id);
			if (k != null && k.shown) {
				text(queue, at, x, k, ax, ay, az);
			}
		}
		for (Scene.Light l : scene.lights) {
			double body = l.there(now) && v(l, "kind", now) < 3.5 ? v(l, "body", now) : 0;
			double[] p = body <= 0.003 ? null : StudioPlace.at(l, now);
			if (p != null) {
				StudioModels.far(at, p[0] - ax, p[1] - ay, p[2] - az);
				body(queue, at, l, p, Lamps.now(l.props, now, l.id.hashCode()), body, p[0] - ax, p[1] - ay, p[2] - az);
			}
		}
	}

	/** Upright, to the front (z up) or the back; x0, y0 = lower left. */
	private static void quad(StudioMesh m, double x0, double y0, double x1, double y1, double z, double u, double w, int face, int color) {
		if (face > 0) {
			m.corner(x0, y1, z, 0, 0, 0, 0, 1, color);
			m.corner(x0, y0, z, 0, w, 0, 0, 1, color);
			m.corner(x1, y0, z, u, w, 0, 0, 1, color);
			m.corner(x1, y1, z, u, 0, 0, 0, 1, color);
		} else {
			m.corner(x1, y1, z, u, 0, 0, 0, -1, color);
			m.corner(x1, y0, z, u, w, 0, 0, -1, color);
			m.corner(x0, y0, z, 0, w, 0, 0, -1, color);
			m.corner(x0, y1, z, 0, 0, 0, 0, -1, color);
		}
	}

	private static void text(Object queue, Matrix4fc at, Scene.Type3D x, Kept k, double ax, double ay, double az) {
		Matrix4f m = new Matrix4f(at).translate((float) (k.x - ax), (float) (k.y - ay), (float) (k.z - az)).mul(turned(k)).scale((float) k.scale);
		StudioModels.far(at, k.x - ax, k.y - ay, k.z - az);
		double shining = v(x, "shining", now);
		int around = StudioDraw.light(k.x, k.y, k.z);
		int block = around >> 4 & 15;
		int sky = around >> 20 & 15;
		int light = StudioDraw.bright((int) Math.round(block + (15 - block) * shining), sky);
		int alpha = (int) Math.round(255 * Math.min(1, k.opacity)) << 24;
		double half = k.depth / 2;
		if (k.sides != null && !k.sides.empty() && k.depth > 0.001) {
			Matrix4f deep = new Matrix4f(m).scale(1, 1, (float) k.depth);
			StudioMesh s = k.sides.moved(deep);
			if (k.opacity < 0.997) {
				s.fade(k.opacity);
			}
			StudioDraw.mesh(queue, s, white, k.opacity < 0.997 ? StudioDraw.SOFT : StudioDraw.SOLID, light);
		}
		StudioPass.Picture p = StudioDraw.kept("face " + x.id);
		StudioMesh f = new StudioMesh();
		double u = k.w / (double) p.texW;
		double w = k.h / (double) p.texH;
		double cx = k.at.x() / k.em;
		double cy = -k.at.y() / k.em;
		double hw = k.w / k.em / 2;
		double hh = k.h / k.em / 2;
		quad(f, cx - hw, cy - hh, cx + hw, cy + hh, half + 0.001, u, w, 1, alpha | 0xFFFFFF);
		if (k.depth > 0.001) {
			quad(f, cx - hw, cy - hh, cx + hw, cy + hh, -half - 0.001, u, w, -1, alpha | 0xFFFFFF);
		}
		StudioMesh faces = f.moved(m);
		if (!IrisPack.inUse()) {
			// a design's colours stay what they are, whichever way it is turned; the sides show the shape
			faces.normal(0, 1, 0);
		}
		StudioDraw.mesh(queue, faces, k.face, shining > 0.5 ? StudioDraw.SHINING : StudioDraw.SOFT, light);
		if (k.glowAt != null) {
			StudioPass.Picture g = StudioDraw.kept("glow " + x.id);
			StudioMesh q = new StudioMesh();
			double gx = k.glowAt.x() / k.glowEm;
			double gy = -k.glowAt.y() / k.glowEm;
			double gw = k.glowW / k.glowEm / 2;
			double gh = k.glowH / k.glowEm / 2;
			quad(q, gx - gw, gy - gh, gx + gw, gy + gh, 0, k.glowW / (double) g.texW, k.glowH / (double) g.texH, 1, alpha | 0xFFFFFF);
			StudioDraw.mesh(queue, q.moved(m), k.glow, StudioDraw.EYES, StudioDraw.bright(15, 15));
		}
	}

	// ---- light on the world ----

	/** Lays this frame's light and shadows over the finished world. */
	static void lights() {
		Scene scene = lit ? Studio.scene() : null;
		double[] cam = scene == null ? null : StudioWorld.camera();
		if (cam == null) {
			return;
		}
		boolean pack = IrisPack.inUse();
		for (Scene.Type3D x : scene.texts) {
			Kept k = KEPT.get(x.id);
			if (k == null || !k.shown) {
				continue;
			}
			double there = k.opacity * k.part;
			double glow = glows(x, now) * there;
			boolean cast = !pack && v(x, "cast", now) > 0.5;
			boolean out = (StudioDraw.light(k.x, k.y, k.z) >> 20 & 15) >= 8;
			double shade = cast ? v(x, "shade", now) * k.opacity * (out ? 1 : 0.6) : 0;
			if (glow < 0.002 && shade < 0.002) {
				continue;
			}
			Matrix4f m = turned(k);
			Vector3f right = m.transformDirection(new Vector3f(1, 0, 0));
			Vector3f up = m.transformDirection(new Vector3f(0, 1, 0));
			Vector3f front = m.transformDirection(new Vector3f(0, 0, 1));
			double hw = k.w / k.em / 2;
			double hh = k.h / k.em / 2;
			double[] sun = out ? sun() : new double[] {0.23, 0.92, 0.32};
			double wide = Math.max(0, hw - hh * 0.6) * k.scale;
			double reach = Math.max(2, (hh * 2.4 + 2.2) * k.scale * (0.6 + v(x, "glow_size", now))) * v(x, "reach", now);
			double[] a = new double[35];
			a[0] = 1;
			a[1] = glow * 1.4;
			a[2] = Math.min(1, shade);
			a[3] = Math.min(2000, reach);
			frame(a);
			a[8] = v(x, "glow_color", now);
			a[9] = k.x - cam[0];
			a[10] = k.y - cam[1];
			a[11] = k.z - cam[2];
			vector(a, 12, right, wide);
			vector(a, 15, front, 256);
			vector(a, 18, right, 256);
			vector(a, 21, up, 256);
			a[24] = k.scale;
			a[25] = k.at.x() / k.em;
			a[26] = -k.at.y() / k.em;
			a[27] = hw;
			a[28] = hh;
			a[29] = k.depth;
			a[30] = sun[0] * 256;
			a[31] = sun[1] * 256;
			a[32] = sun[2] * 256;
			StudioPass.light(StudioDraw.kept("face " + x.id), a);
		}
		List<double[]> lamps = new ArrayList<>();
		Map<double[], Scene.Light> of = new HashMap<>();
		for (Scene.Light l : shining(scene)) {
			double[] light = l.there(now) ? Lamps.now(l.props, now, l.id.hashCode()) : null;
			double[] p = light == null || light[1] < 0.002 ? null : StudioPlace.at(l, now);
			if (p != null) {
				double[] a = lamp(l, light, p, cam);
				lamps.add(a);
				of.put(a, l);
			}
		}
		if (lamps.size() > StudioPass.LIGHTS) {
			// the ones that matter least to the picture stay out
			lamps.sort(java.util.Comparator.comparingDouble((double[] a) -> a[35] > 3.5 ? -1e9 : Math.sqrt(a[9] * a[9] + a[10] * a[10] + a[11] * a[11]) - a[3] * 2));
		}
		// flames come last: nothing else lights them
		lamps = new ArrayList<>(lamps.subList(0, Math.min(lamps.size(), StudioPass.LIGHTS)));
		lamps.sort(java.util.Comparator.comparingInt((double[] a) -> a[35] > 4.5 ? 1 : 0));
		for (double[] a : lamps) {
			StudioPass.light(a[44] == 1 ? pattern(of.get(a)) : null, a);
		}
	}

	/** The lamp itself: a bulb, a tube, or a panel that can show a picture. */
	private static void body(Object queue, Matrix4fc at, Scene.Light l, double[] p, double[] light, double opacity, double x, double y, double z) {
		int kind = (int) Math.round(v(l, "kind", now));
		double on = Math.min(1, light[1] / Math.max(0.01, v(l, "strength", now)));
		String picture = kind == Lamps.AREA && pattern(l) != null ? StudioDraw.id(StudioPictures.world(l.file)) : null;
		int bright = Lamps.mix(0xFF000000 | (int) light[0], 0xFFFFFFFF, picture != null ? 1 : 0.55 * on);
		int alpha = (int) Math.round(255 * Math.min(1, opacity)) << 24;
		int color = alpha | Lamps.mix(0xFF1C1C20, bright, picture != null ? on : 0.08 + 0.92 * on) & 0xFFFFFF;
		double[][] a = Lamps.axes(p[3], p[4], v(l, "roll", now));
		double lx = 0.06;
		double ly = 0.06;
		double lz = 0.06;
		if (kind == Lamps.AREA) {
			lx = v(l, "wide", now) / 2;
			ly = v(l, "tall", now) / 2;
			lz = 0.02;
		} else if (kind == Lamps.TUBE) {
			lx = ly = 0.035;
			lz = v(l, "wide", now) / 2;
		}
		float[][] e = new float[3][3];
		for (int i = 0; i < 3; i++) {
			e[0][i] = (float) (a[1][i] * lx);
			e[1][i] = (float) (a[2][i] * ly);
			e[2][i] = (float) (a[0][i] * lz);
		}
		StudioMesh front = new StudioMesh();
		StudioMesh rest = new StudioMesh();
		int dark = alpha | 0x26262B;
		for (int k = 0; k < 6; k++) {
			float s = k % 2 == 0 ? 1 : -1;
			float[] n = e[2 - k / 2];
			float[] u = e[k / 2 == 0 ? 0 : k / 2 == 1 ? 2 : 1];
			float[] w = e[k / 2 == 0 ? 1 : k / 2 == 1 ? 0 : 2];
			StudioMesh m = k == 0 ? front : rest;
			int c = kind == Lamps.AREA && k > 0 ? dark : color;
			for (int q = 0; q < 4; q++) {
				float i = (q == 0 || q == 3 ? -1 : 1) * s;
				float j = q < 2 ? 1 : -1;
				m.corner((float) x + n[0] * s + u[0] * i + w[0] * j, (float) y + n[1] * s + u[1] * i + w[1] * j, (float) z + n[2] * s + u[2] * i + w[2] * j,
						(1 - i * s) / 2, (1 - j) / 2, 0, 1, 0, c);
			}
		}
		int glow = StudioDraw.bright(15, 15);
		int layer = opacity > 0.995 ? StudioDraw.SOLID : StudioDraw.SHINING;
		StudioDraw.mesh(queue, front.moved(at), picture == null ? white : picture, layer, glow);
		StudioDraw.mesh(queue, rest.moved(at), white, layer, glow);
	}

	/** The values of the shader for one lamp. */
	private static double[] lamp(Scene.Light l, double[] light, double[] p, double[] cam) {
		int kind = (int) Math.round(v(l, "kind", now));
		double[] a = new double[50];
		a[0] = 2;
		a[1] = light[1];
		a[3] = v(l, "reach", now);
		frame(a);
		a[8] = light[0];
		a[9] = Math.max(-2000, Math.min(2000, p[0] - cam[0]));
		a[10] = Math.max(-2000, Math.min(2000, p[1] - cam[1]));
		a[11] = Math.max(-2000, Math.min(2000, p[2] - cam[2]));
		double[][] axes = Lamps.axes(p[3], p[4], v(l, "roll", now));
		double wide = v(l, "wide", now) / 2;
		for (int i = 0; i < 3; i++) {
			a[12 + i] = kind == Lamps.TUBE ? axes[0][i] * wide : 0;
			a[15 + i] = axes[0][i] * 256;
			a[18 + i] = axes[1][i] * 256;
			a[21 + i] = axes[2][i] * 256;
		}
		double half = Math.toRadians(v(l, "cone", now)) / 2;
		double soft = v(l, "soft", now);
		a[35] = kind;
		a[36] = v(l, "even", now);
		a[37] = Math.cos(half);
		a[38] = Math.max(a[37] + 0.0008, Math.cos(half * (1 - soft * 0.98)));
		a[39] = kind == Lamps.AREA ? wide : 0;
		a[40] = kind == Lamps.AREA ? v(l, "tall", now) / 2 : 0;
		a[41] = kind == Lamps.SUN ? 0 : v(l, "beam", now);
		a[42] = v(l, "shadow", now);
		a[43] = v(l, "gloss", now);
		a[44] = kind == Lamps.SPOT ? Math.round(v(l, "pattern", now)) : 0;
		a[45] = Math.toRadians(v(l, "pattern_turn", now));
		a[46] = v(l, "pattern_size", now);
		a[47] = Math.min(2000, Math.tan(half));
		a[48] = v(l, "halo", now) * Math.min(1, light[1] / Math.max(0.01, v(l, "strength", now)));
		a[49] = Math.max(0.05, v(l, "size", now));
		if (kind == Lamps.FIRE) {
			a[39] = wide;
			a[40] = v(l, "thick", now) / 2;
			a[45] = now * v(l, "speed", now) % 2000;
			a[46] = v(l, "lit", now);
			a[47] = v(l, "tall", now);
			a[49] = v(l, "sparks", now);
		}
		if (a[44] == 1 && pattern(l) == null) {
			a[44] = 0;
		}
		return a;
	}

	private static StudioPass.Picture pattern(Scene.Light l) {
		if (l.file == null) {
			return null;
		}
		String key = StudioPictures.world(l.file);
		return key == null ? null : StudioDraw.kept(key);
	}

	private static void frame(double[] a) {
		a[4] = StudioPass.fx;
		a[5] = StudioPass.fy;
		a[6] = StudioPass.fw;
		a[7] = StudioPass.fh;
	}

	private static void vector(double[] a, int at, Vector3f v, double by) {
		a[at] = v.x * by;
		a[at + 1] = v.y * by;
		a[at + 2] = v.z * by;
	}

	/** Where the light outside comes from: sun or moon, never quite flat, or shadows would run to the horizon. */
	private static double[] sun() {
		double day = WorldInfo.dayTime() / 24000.0 - 0.25;
		day -= Math.floor(day);
		double d = 0.5 - Math.cos(day * Math.PI) / 2;
		double a = (day * 2 + d) / 3 * Math.PI * 2;
		double x = -Math.sin(a);
		double y = Math.cos(a);
		if (y < 0) {
			x = -x;
			y = -y;
		}
		double z = 0.35;
		y = Math.max(y, 0.62);
		double n = Math.sqrt(x * x + y * y + z * z);
		return new double[] {x / n, y / n, z / n};
	}

	/**
	 * The game's own light: invisible light blocks in the air. Lamps always have them; a glowing text only with a shader
	 * pack, which knows nothing else, or if the user gave it a brightness.
	 */
	private static void lamps(Scene scene, double t) {
		Map<Long, int[]> want = new HashMap<>();
		boolean pack = IrisPack.inUse();
		for (Scene.Light l : shining(scene)) {
			if (l.there(t)) {
				double[] p = StudioPlace.at(l, t);
				if (p == null) {
					continue;
				}
				lamp(want, p[0], p[1], p[2], (int) Math.round(v(l, "light", t)));
			}
		}
		for (Scene.Type3D x : scene.texts) {
			Kept k = KEPT.get(x.id);
			if (k == null || !k.shown) {
				continue;
			}
			double there = k.opacity * k.part;
			int level = (int) Math.round(Math.max(v(x, "light", t), pack ? Math.min(1, glows(x, t)) * 13 : 0) * there);
			if (level < 1) {
				continue;
			}
			Vector3f right = turned(k).transformDirection(new Vector3f(1, 0, 0));
			double half = Math.max(0, k.w / k.em / 2 * k.scale - 1);
			int n = (int) Math.min(5, Math.floor(half / 2.5) + 1);
			for (int i = 0; i < n; i++) {
				double at = n == 1 ? 0 : (i / (n - 1.0) * 2 - 1) * half;
				lamp(want, k.x + right.x * at, k.y + right.y * at, k.z + right.z * at, level);
			}
		}
		LAMPS.entrySet().removeIf(e -> {
			int[] w = want.get(e.getKey());
			if (w != null && w[3] == e.getValue()[3]) {
				return false;
			}
			if (w == null) {
				out(e.getValue());
			}
			return true;
		});
		for (var e : want.entrySet()) {
			int[] w = e.getValue();
			if (StudioGround.put(w[0], w[1], w[2], level(w[3]))) {
				LAMPS.put(e.getKey(), w);
			}
		}
	}

	private static void out(int[] w) {
		StudioGround.back(w[0], w[1], w[2], level(w[3]));
	}

	private static Object level(int n) {
		if (LEVELS[n] == null) {
			LEVELS[n] = StudioBlocks.parse("minecraft:light[level=" + n + "]", 0);
		}
		return LEVELS[n];
	}

	private static final int[][] NEAR = {{0, 0, 0}, {0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};

	private static void lamp(Map<Long, int[]> want, double x, double y, double z, int level) {
		int n = Math.max(0, Math.min(15, level));
		if (n == 0) {
			return;
		}
		for (int[] o : NEAR) {
			int bx = (int) Math.floor(x) + o[0];
			int by = (int) Math.floor(y) + o[1];
			int bz = (int) Math.floor(z) + o[2];
			long key = StudioGround.key(bx, by, bz);
			int[] old = LAMPS.get(key);
			if (StudioGround.free(bx, by, bz, old == null ? null : level(old[3]))) {
				int[] same = want.get(key);
				if (same == null || same[3] < n) {
					want.put(key, new int[] {bx, by, bz, n});
				}
				return;
			}
		}
	}
}

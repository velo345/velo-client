package net.veloclient.velo.devbuild.rewind.studio;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A 3D model out of a file: its bones, faces, pictures and animations. Front is +z, up is +y, one unit is one block. */
public final class Model {

	public static final class Node {
		public String name = "";
		public int parent = -1;
		public final Vector3f t = new Vector3f();
		public final Quaternionf q = new Quaternionf();
		public final Vector3f s = new Vector3f(1);
		/** Blockbench: its turn at rest in degrees; animations add to it. */
		public double[] euler;
		/** How far each of its shapes is in, at rest. */
		public float[] shapes;
	}

	/** Faces of one bone (or skin) with one material. */
	public static final class Part {
		public int node;
		public int skin = -1;
		public int material;
		public float[] pos;
		public float[] normal;
		public float[] uv;
		/** 0xAARRGGBB per corner, null = white. */
		public int[] color;
		public int[] joint;
		public float[] weight;
		/** Moved corners per shape: x, y, z. */
		public float[][] shape;
		public float[][] shapeNormal;
		/** Four per face; a triangle has its last one twice. */
		public int[] quads;
	}

	public static final class Skin {
		public int[] joints;
		public Matrix4f[] inverse;
	}

	public static final int OPAQUE = 0;
	public static final int MASK = 1;
	public static final int BLEND = 2;

	public static final class Material {
		public int picture = -1;
		public int color = 0xFFFFFFFF;
		public int mode = OPAQUE;
		public double cutoff = 0.5;
		/** What shines by itself: a picture and / or a color. */
		public int glowPicture = -1;
		public int glow;
		/** Bright all over. */
		public boolean bright;
	}

	public static final class Picture {
		public BufferedImage image;
		/** Shown with hard pixels. */
		public boolean pixels;
	}

	public static final int MOVE = 0;
	public static final int TURN = 1;
	public static final int SIZE = 2;
	public static final int SHAPES = 3;
	/** Blockbench: added to the rest pose, in degrees and blocks. */
	public static final int ADD_MOVE = 4;
	public static final int ADD_TURN = 5;
	public static final int BY_SIZE = 6;

	public static final int LINEAR = 0;
	public static final int STEP = 1;
	/** glTF: tangent in, value, tangent out. */
	public static final int CUBIC = 2;
	/** Every key has its own way, and values may be formulas. */
	public static final int KEYS = 3;

	public static final class Key {
		public double time;
		public String way = "linear";
		public Molang[] pre;
		public Molang[] post;
		public double[] leftTime = new double[3];
		public double[] leftValue = new double[3];
		public double[] rightTime = new double[3];
		public double[] rightValue = new double[3];
	}

	public static final class Channel {
		public int node;
		public int what;
		public int way;
		public int size;
		public float[] times;
		public float[] values;
		public List<Key> keys;
	}

	public static final class Clip {
		public String name;
		public double length;
		public final List<Channel> channels = new ArrayList<>();
	}

	public final List<Node> nodes = new ArrayList<>();
	public final List<Part> parts = new ArrayList<>();
	public final List<Skin> skins = new ArrayList<>();
	public final List<Material> materials = new ArrayList<>();
	public final List<Picture> pictures = new ArrayList<>();
	public final List<Clip> clips = new ArrayList<>();
	/** At rest: smallest x, y, z, biggest x, y, z. */
	public final double[] box = new double[6];
	public int faces;
	/** Something of the file that isn't shown the way it was meant, or null. */
	public String note;
	private int[] order;

	/** How everything stands at a moment. */
	public static final class Pose {
		Vector3f[] t;
		Quaternionf[] q;
		Vector3f[] s;
		float[][] shapes;
		Matrix4f[] world;
	}

	public Clip clip(String name) {
		for (Clip c : clips) {
			if (c.name.equals(name)) {
				return c;
			}
		}
		return null;
	}

	/** To be called once everything is in. */
	public void done() {
		int n = nodes.size();
		order = new int[n];
		int filled = 0;
		boolean[] in = new boolean[n];
		for (boolean more = true; more; ) {
			more = false;
			for (int i = 0; i < n; i++) {
				int p = nodes.get(i).parent;
				if (!in[i] && (p < 0 || in[p])) {
					in[i] = true;
					order[filled++] = i;
					more = true;
				}
			}
		}
		if (filled < n) {
			throw new IllegalArgumentException("Its bones go in a circle");
		}
		Arrays.fill(box, 0, 3, Double.MAX_VALUE);
		Arrays.fill(box, 3, 6, -Double.MAX_VALUE);
		Pose rest = pose(null, 0, null, 0, 0, null);
		for (Part p : parts) {
			faces += p.quads.length / 4;
			float[] at = new float[p.pos.length];
			place(p, rest, at, null);
			for (int c : p.quads) {
				for (int k = 0; k < 3; k++) {
					float v = at[c * 3 + k];
					if (!Float.isFinite(v)) {
						throw new IllegalArgumentException("The file is damaged");
					}
					box[k] = Math.min(box[k], v);
					box[k + 3] = Math.max(box[k + 3], v);
				}
			}
		}
		if (faces == 0) {
			throw new IllegalArgumentException("There are no faces in this file");
		}
	}

	/** One animation, or a mix of two ({@code mix} 1 = only the second one); without any it is at rest. */
	public Pose pose(Clip a, double ta, Clip b, double tb, double mix, Pose use) {
		int n = nodes.size();
		Pose p = use;
		if (p == null || p.t.length != n) {
			p = new Pose();
			p.t = new Vector3f[n];
			p.q = new Quaternionf[n];
			p.s = new Vector3f[n];
			p.shapes = new float[n][];
			p.world = new Matrix4f[n];
			for (int i = 0; i < n; i++) {
				p.t[i] = new Vector3f();
				p.q[i] = new Quaternionf();
				p.s[i] = new Vector3f();
				p.world[i] = new Matrix4f();
			}
		}
		rest(p);
		if (mix < 1 && a != null) {
			apply(a, ta, p);
		}
		if (mix > 0) {
			if (mix >= 1) {
				if (b != null) {
					apply(b, tb, p);
				}
			} else {
				Pose o = new Pose();
				o.t = new Vector3f[n];
				o.q = new Quaternionf[n];
				o.s = new Vector3f[n];
				o.shapes = new float[n][];
				for (int i = 0; i < n; i++) {
					o.t[i] = new Vector3f();
					o.q[i] = new Quaternionf();
					o.s[i] = new Vector3f();
				}
				rest(o);
				if (b != null) {
					apply(b, tb, o);
				}
				for (int i = 0; i < n; i++) {
					p.t[i].lerp(o.t[i], (float) mix);
					p.q[i].slerp(o.q[i], (float) mix);
					p.s[i].lerp(o.s[i], (float) mix);
					if (p.shapes[i] != null && o.shapes[i] != null) {
						for (int k = 0; k < p.shapes[i].length; k++) {
							p.shapes[i][k] += (float) ((o.shapes[i][k] - p.shapes[i][k]) * mix);
						}
					}
				}
			}
		}
		for (int i : order) {
			Matrix4f m = p.world[i].translationRotateScale(p.t[i], p.q[i], p.s[i]);
			int up = nodes.get(i).parent;
			if (up >= 0) {
				p.world[up].mul(m, m);
			}
		}
		return p;
	}

	private void rest(Pose p) {
		for (int i = 0; i < p.t.length; i++) {
			Node n = nodes.get(i);
			p.t[i].set(n.t);
			p.q[i].set(n.q);
			p.s[i].set(n.s);
			p.shapes[i] = n.shapes == null ? null : n.shapes.clone();
		}
	}

	private void apply(Clip c, double time, Pose p) {
		double[] v = new double[4];
		for (Channel ch : c.channels) {
			if (ch.keys != null) {
				keys(ch.keys, time, v);
			} else if (ch.what == SHAPES) {
				float[] out = p.shapes[ch.node];
				if (out != null) {
					double[] many = new double[ch.size];
					sample(ch, time, many);
					for (int k = 0; k < Math.min(out.length, many.length); k++) {
						out[k] = (float) many[k];
					}
				}
				continue;
			} else {
				sample(ch, time, v);
			}
			switch (ch.what) {
				case MOVE -> p.t[ch.node].set(v[0], v[1], v[2]);
				case TURN -> p.q[ch.node].set((float) v[0], (float) v[1], (float) v[2], (float) v[3]).normalize();
				case SIZE -> p.s[ch.node].set(v[0], v[1], v[2]);
				case ADD_MOVE -> p.t[ch.node].add((float) v[0], (float) v[1], (float) v[2]);
				case ADD_TURN -> {
					double[] e = nodes.get(ch.node).euler;
					turn(p.q[ch.node], v[0] + e[0], v[1] + e[1], v[2] + e[2]);
				}
				default -> p.s[ch.node].mul((float) v[0], (float) v[1], (float) v[2]);
			}
		}
	}

	/** Blockbench's order: around x first, then y, then z. */
	static Quaternionf turn(Quaternionf q, double x, double y, double z) {
		return q.rotationZ((float) Math.toRadians(z)).rotateY((float) Math.toRadians(y)).rotateX((float) Math.toRadians(x));
	}

	private static void sample(Channel c, double time, double[] out) {
		float[] t = c.times;
		int last = t.length - 1;
		int w = c.size;
		int per = c.way == CUBIC ? 3 * w : w;
		int mid = c.way == CUBIC ? w : 0;
		int i = 0;
		if (time >= t[last]) {
			i = last;
		} else if (time > t[0]) {
			int hi = last;
			while (hi - i > 1) {
				int m = (i + hi) >>> 1;
				if (t[m] <= time) {
					i = m;
				} else {
					hi = m;
				}
			}
		}
		float[] v = c.values;
		if (i == last || time <= t[0] || c.way == STEP) {
			for (int k = 0; k < w; k++) {
				out[k] = v[i * per + mid + k];
			}
			return;
		}
		double span = t[i + 1] - t[i];
		double x = span <= 0 ? 1 : (time - t[i]) / span;
		if (c.way == CUBIC) {
			double x2 = x * x;
			double x3 = x2 * x;
			for (int k = 0; k < w; k++) {
				out[k] = (2 * x3 - 3 * x2 + 1) * v[i * per + w + k] + span * (x3 - 2 * x2 + x) * v[i * per + 2 * w + k]
						+ (-2 * x3 + 3 * x2) * v[(i + 1) * per + w + k] + span * (x3 - x2) * v[(i + 1) * per + k];
			}
		} else if (c.what == TURN) {
			Quaternionf q = new Quaternionf(v[i * 4], v[i * 4 + 1], v[i * 4 + 2], v[i * 4 + 3])
					.slerp(new Quaternionf(v[i * 4 + 4], v[i * 4 + 5], v[i * 4 + 6], v[i * 4 + 7]), (float) x);
			out[0] = q.x;
			out[1] = q.y;
			out[2] = q.z;
			out[3] = q.w;
		} else {
			for (int k = 0; k < w; k++) {
				out[k] = v[i * w + k] + (v[(i + 1) * w + k] - v[i * w + k]) * x;
			}
		}
	}

	private static void keys(List<Key> l, double t, double[] out) {
		int i = -1;
		while (i + 1 < l.size() && l.get(i + 1).time <= t + 1e-6) {
			i++;
		}
		Key a = i < 0 ? null : l.get(i);
		Key b = i + 1 < l.size() ? l.get(i + 1) : null;
		for (int k = 0; k < 3; k++) {
			if (a == null) {
				out[k] = b.pre[k].at(t);
			} else if (b == null || a.way.equals("step")) {
				out[k] = a.post[k].at(t);
			} else {
				double x = (t - a.time) / Math.max(1e-9, b.time - a.time);
				double from = a.post[k].at(t);
				double to = b.pre[k].at(t);
				if (a.way.equals("bezier") || b.way.equals("bezier")) {
					out[k] = bezier(a, b, k, from, to, t);
				} else if (a.way.equals("catmullrom") || b.way.equals("catmullrom")) {
					double before = i > 0 && a.pre == a.post ? l.get(i - 1).post[k].at(t) : from;
					double after = i + 2 < l.size() && b.pre == b.post ? l.get(i + 2).pre[k].at(t) : to;
					double v0 = (to - before) * 0.5;
					double v1 = (after - from) * 0.5;
					out[k] = (2 * from - 2 * to + v0 + v1) * x * x * x + (-3 * from + 3 * to - 2 * v0 - v1) * x * x + v0 * x + from;
				} else {
					out[k] = from + (to - from) * x;
				}
			}
		}
	}

	private static double bezier(Key a, Key b, int k, double from, double to, double t) {
		double gap = b.time - a.time;
		boolean ha = a.way.equals("bezier");
		boolean hb = b.way.equals("bezier");
		double x1 = a.time + (ha ? Math.max(0, Math.min(gap, a.rightTime[k])) : 0);
		double x2 = b.time + (hb ? Math.max(-gap, Math.min(0, b.leftTime[k])) : 0);
		double y1 = from + (ha ? a.rightValue[k] : 0);
		double y2 = to + (hb ? b.leftValue[k] : 0);
		double lo = 0;
		double hi = 1;
		for (int n = 0; n < 24; n++) {
			double m = (lo + hi) / 2;
			if (curve(a.time, x1, x2, b.time, m) < t) {
				lo = m;
			} else {
				hi = m;
			}
		}
		return curve(from, y1, y2, to, lo);
	}

	private static double curve(double a, double b, double c, double d, double t) {
		double u = 1 - t;
		return u * u * u * a + 3 * u * u * t * b + 3 * u * t * t * c + t * t * t * d;
	}

	/** Where the corners of a part are in the model, x, y, z each; {@code normals} may be null. */
	public void place(Part p, Pose at, float[] out, float[] normals) {
		int n = p.pos.length / 3;
		float[] pos = p.pos;
		float[] nor = p.normal;
		float[] w = p.shape == null ? null : at.shapes[p.node];
		if (w != null) {
			pos = pos.clone();
			nor = nor.clone();
			for (int s = 0; s < Math.min(w.length, p.shape.length); s++) {
				if (Math.abs(w[s]) < 1e-5) {
					continue;
				}
				add(pos, p.shape[s], w[s]);
				if (p.shapeNormal[s] != null) {
					add(nor, p.shapeNormal[s], w[s]);
				}
			}
		}
		Matrix4f one = at.world[p.node];
		Matrix4f[] bones = null;
		if (p.skin >= 0) {
			Skin s = skins.get(p.skin);
			bones = new Matrix4f[s.joints.length];
			for (int i = 0; i < bones.length; i++) {
				bones[i] = new Matrix4f(at.world[s.joints[i]]).mul(s.inverse[i]);
			}
		}
		Matrix4f turn = one.normal(new Matrix4f());
		Vector3f v = new Vector3f();
		Vector3f sum = new Vector3f();
		for (int i = 0; i < n; i++) {
			if (bones == null) {
				one.transformPosition(v.set(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]));
			} else {
				sum.zero();
				for (int k = 0; k < 4; k++) {
					float by = p.weight[i * 4 + k];
					if (by != 0) {
						bones[p.joint[i * 4 + k]].transformPosition(v.set(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]));
						sum.fma(by, v);
					}
				}
				v.set(sum);
			}
			out[i * 3] = v.x;
			out[i * 3 + 1] = v.y;
			out[i * 3 + 2] = v.z;
			if (normals == null) {
				continue;
			}
			if (bones == null) {
				turn.transformDirection(v.set(nor[i * 3], nor[i * 3 + 1], nor[i * 3 + 2]));
			} else {
				sum.zero();
				for (int k = 0; k < 4; k++) {
					float by = p.weight[i * 4 + k];
					if (by != 0) {
						bones[p.joint[i * 4 + k]].transformDirection(v.set(nor[i * 3], nor[i * 3 + 1], nor[i * 3 + 2]));
						sum.fma(by, v);
					}
				}
				v.set(sum);
			}
			float l = v.length();
			if (l > 1e-9) {
				v.div(l);
			} else {
				v.set(0, 1, 0);
			}
			normals[i * 3] = v.x;
			normals[i * 3 + 1] = v.y;
			normals[i * 3 + 2] = v.z;
		}
	}

	/** Mirrored by its bone: the faces then have to go the other way round. */
	public boolean mirrored(Part p, Pose at) {
		return p.skin < 0 && at.world[p.node].determinant3x3() < 0;
	}

	private static void add(float[] to, float[] from, float by) {
		for (int i = 0; i < Math.min(to.length, from.length); i++) {
			to[i] += from[i] * by;
		}
	}

	/** Three corners each; two that share an edge become one face with four. */
	static int[] quads(int[] tri) {
		int n = tri.length / 3;
		int[] out = new int[n * 4];
		int o = 0;
		for (int i = 0; i < n; i++) {
			int a = tri[i * 3];
			int b = tri[i * 3 + 1];
			int c = tri[i * 3 + 2];
			int d = -1;
			if (i + 1 < n) {
				find:
				for (int r = 0; r < 3; r++) {
					int p = tri[i * 3 + r];
					int q = tri[i * 3 + (r + 2) % 3];
					for (int s = 0; s < 3; s++) {
						if (tri[i * 3 + 3 + s] == p && tri[i * 3 + 3 + (s + 1) % 3] == q) {
							a = p;
							b = tri[i * 3 + (r + 1) % 3];
							c = q;
							d = tri[i * 3 + 3 + (s + 2) % 3];
							break find;
						}
					}
				}
			}
			out[o++] = a;
			out[o++] = b;
			out[o++] = c;
			out[o++] = d < 0 ? c : d;
			if (d >= 0) {
				i++;
			}
		}
		return Arrays.copyOf(out, o);
	}
}

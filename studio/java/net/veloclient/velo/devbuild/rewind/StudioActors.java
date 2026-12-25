package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;

/**
 * Poses on every entity there is: the values of a scene's actor go on the parts of whatever model the entity is drawn with,
 * by their names. The game puts each model into its own pose right before; ours comes on top of that.
 */
public final class StudioActors {

	/** An actor at one moment, handed along with the entity's render state. */
	static final class Posed {
		final Scene.Actor actor;
		final double t;
		final double weight;
		final boolean still;
		final boolean safe;
		/** Part, then rx, ry, rz, px, py, pz, s, bend (NaN = not set). */
		final Map<String, double[]> parts = new LinkedHashMap<>();
		/** The way it faces, degrees. */
		double yaw;
		double turn;
		double lean;
		double roll;
		double scale;
		double wide;
		/** Elbows and knees as drawn, degrees: right arm, left arm, right leg, left leg. */
		final double[] bends = new double[4];
		/** The model it is drawn with was looked at. */
		boolean seen;
		/** With a face: the part it sits on and where that is, from the camera. */
		StudioPart head;
		Matrix4f headAt;

		Posed(Scene.Actor a, double t) {
			this.actor = a;
			this.t = t;
			weight = Math.max(0, Math.min(1, prop(a, "pose", t, 1)));
			still = prop(a, "still", t, 0) > 0.5;
			safe = prop(a, "safe", t, 1) > 0.5;
			turn = a.extra() ? 0 : prop(a, "turn", t, 0);
			lean = prop(a, a.extra() ? "pitch" : "lean", t, 0);
			roll = prop(a, "roll", t, 0);
			scale = Math.max(0.01, prop(a, "scale", t, 1));
			wide = Math.max(0.01, prop(a, "wide", t, 1));
			for (String id : ids(a.pose)) {
				int dot = id.lastIndexOf('.');
				int axis = dot < 0 ? -1 : axis(id.substring(dot + 1));
				if (axis >= 0) {
					double[] v = parts.computeIfAbsent(id.substring(0, dot), k -> new double[] {0, 0, 0, 0, 0, 0, 1, 0});
					v[axis] = a.pose.get(id, t, axis == 6 ? 1 : 0);
				}
			}
		}

		boolean plain() {
			return !still && parts.isEmpty();
		}
	}

	/** What was found when an actor was drawn last. */
	private static final class Seen {
		Set<String> parts = Set.of();
		List<Joint> joints = List.of();
		long at;
		boolean bends;
	}

	private static final Map<String, Seen> SEEN = new HashMap<>();
	private static final Map<Object, Map<String, StudioPart>> TREES = new WeakHashMap<>();
	/** The one whose limbs the preview wants to show. */
	static Scene.Actor wanted;
	private static long wantedAt;

	private StudioActors() {
	}

	static double prop(Scene.Thing a, String id, double t, double def) {
		return a.props.get(id, t, def);
	}

	private static int axis(String s) {
		for (int i = 0; i < Poses.AXES.length; i++) {
			if (Poses.AXES[i].equals(s)) {
				return i;
			}
		}
		return -1;
	}

	private static Collection<String> ids(Anim a) {
		if (a.keys.isEmpty()) {
			return a.base.keySet();
		}
		Set<String> s = new LinkedHashSet<>(a.base.keySet());
		s.addAll(a.keys.keySet());
		return s;
	}

	/** The scene's entry for an entity's id at this moment, or null. */
	static Scene.Actor find(String uuid) {
		Scene s = Studio.project == null ? null : Studio.scene();
		Scene.Actor a = s == null ? null : s.actors.get(uuid);
		if (a == null && wanted != null && uuid.equals(wanted.uuid) && System.nanoTime() - wantedAt < 500_000_000L) {
			return wanted;
		}
		return a;
	}

	static Posed of(String uuid) {
		Scene.Actor a = Studio.project == null ? null : find(uuid);
		return a == null ? null : new Posed(a, Studio.sceneTime());
	}

	static Posed on(Object state) {
		return state instanceof StudioState s && s.velo$studio() instanceof Posed p ? p : null;
	}

	/** Its parts are moved: it can't be drawn from a finished mesh. */
	public static boolean posed(Object state) {
		Posed p = on(state);
		return p != null && !p.plain();
	}

	/** Size, lean and turn around the feet, or null if there is nothing to do. */
	public static Matrix4f placement(Object state) {
		Posed p = on(state);
		if (p == null || p.turn == 0 && p.lean == 0 && p.roll == 0 && p.scale == 1 && p.wide == 1) {
			return null;
		}
		float yaw = (float) Math.toRadians(p.yaw);
		return new Matrix4f().rotateY((float) -Math.toRadians(p.turn)).rotateY(-yaw)
				.rotateX((float) Math.toRadians(p.lean)).rotateZ((float) Math.toRadians(p.roll)).rotateY(yaw)
				.scale((float) (p.scale * p.wide), (float) p.scale, (float) (p.scale * p.wide));
	}

	/** From the shoulder's space on to the lower arm's, or null with a straight arm. */
	public static Matrix4f elbow(Object state, boolean left) {
		Posed p = on(state);
		if (p == null || Math.abs(p.bends[left ? 1 : 0]) < 0.01) {
			return null;
		}
		float x = (left ? 1 : -1) / 16f;
		return new Matrix4f().translate(x, 4 / 16f, 0).rotateX((float) -Math.toRadians(p.bends[left ? 1 : 0])).translate(-x, -4 / 16f, 0);
	}

	// ---- the parts of a model ----

	private static final Set<String> SKIN_LAYERS = Set.of("hat", "jacket", "left_sleeve", "right_sleeve", "left_pants", "right_pants", "hat_rim", "cloak");

	static Map<String, StudioPart> tree(Object root) {
		return TREES.computeIfAbsent(root, r -> {
			Map<String, StudioPart> out = new LinkedHashMap<>();
			walk("", (StudioPart) r, out);
			return out;
		});
	}

	private static void walk(String path, StudioPart p, Map<String, StudioPart> out) {
		for (var e : new java.util.TreeMap<>(p.velo$inside()).entrySet()) {
			if (e.getKey().startsWith("velo_") || !(e.getValue() instanceof StudioPart c)) {
				continue;
			}
			String name = path.isEmpty() ? e.getKey() : path + "/" + e.getKey();
			out.put(name, c);
			walk(name, c, out);
		}
	}

	private static boolean solid(StudioPart p) {
		if (p.velo$boxes().length > 0) {
			return true;
		}
		for (Object c : p.velo$inside().values()) {
			if (c instanceof StudioPart s && solid(s)) {
				return true;
			}
		}
		return false;
	}

	/** The names somebody can move. */
	static Set<String> names(Object root) {
		Set<String> out = new LinkedHashSet<>();
		tree(root).forEach((name, p) -> {
			if (!SKIN_LAYERS.contains(name.substring(name.lastIndexOf('/') + 1)) && solid(p)) {
				out.add(name);
			}
		});
		return out;
	}

	private static StudioPart part(Map<String, StudioPart> tree, String name) {
		StudioPart p = tree.get(name);
		if (p == null) {
			String other = Poses.find(name, tree.keySet());
			p = other == null || other.equals("arms") && !name.endsWith("arms") ? null : tree.get(other);
		}
		return p;
	}

	// ---- posing ----

	/**
	 * Right after the game posed a model.
	 *
	 * @param bender bends elbows and knees of this model (degrees: right arm, left arm, right leg, left leg) and says if it has any
	 * @param m      the model's space, from the camera
	 */
	static void pose(Object root, Object state, Matrix4fc m, boolean main, java.util.function.Predicate<double[]> bender) {
		Posed p = on(state);
		if (p == null) {
			return;
		}
		Map<String, StudioPart> tree = tree(root);
		boolean look = !p.seen && wanted != null && wanted.uuid != null && wanted.uuid.equals(p.actor.uuid) && System.nanoTime() - wantedAt < 500_000_000L;
		Map<StudioPart, double[]> rest = null;
		float[] v = new float[9];
		if (p.still) {
			for (StudioPart q : tree.values()) {
				q.velo$rest();
			}
		}
		if (look) {
			rest = new HashMap<>();
			for (StudioPart q : tree.values()) {
				q.velo$get(v);
				rest.put(q, new double[] {Math.toDegrees(v[3]), Math.toDegrees(v[4]), Math.toDegrees(v[5])});
			}
		}
		double w = p.weight;
		boolean limbs = false;
		for (var e : p.parts.entrySet()) {
			StudioPart q = part(tree, e.getKey());
			if (q == null) {
				continue;
			}
			double[] a = e.getValue();
			q.velo$get(v);
			for (int i = 0; i < 3; i++) {
				v[3 + i] += (float) (Math.toRadians(a[i]) * w);
				v[i] += (float) (a[3 + i] * w);
				v[6 + i] *= (float) Math.max(0, 1 + (a[6] - 1) * w);
			}
			q.velo$set(v);
			limbs |= e.getKey().endsWith("_arm") || e.getKey().endsWith("_leg");
		}
		double[] b = new double[4];
		for (int i = 0; i < 4; i++) {
			double[] a = p.parts.get(LIMBS[i]);
			b[i] = a == null ? 0 : a[7] * w;
		}
		if (limbs && p.safe) {
			apart(tree, b);
		}
		boolean bends = bender != null && bender.test(b);
		if (bends && main) {
			System.arraycopy(b, 0, p.bends, 0, 4);
		}
		if (p.actor.face != null && (main || p.headAt == null && p.head == null)) {
			StudioFaces.posed(p, tree, (StudioPart) root, m, main);
		}
		if (look && (main || !p.seen)) {
			p.seen = true;
			look(p, root, rest, m, bends);
		}
	}

	private static final String[] LIMBS = {"right_arm", "left_arm", "right_leg", "left_leg"};

	/** Arms out of the body and the head, legs out of each other. */
	private static void apart(Map<String, StudioPart> tree, double[] bends) {
		StudioPart[] l = new StudioPart[4];
		for (int i = 0; i < 4; i++) {
			l[i] = tree.get(LIMBS[i]);
			if (l[i] == null) {
				return; // another kind of body
			}
		}
		float[] v = new float[9];
		for (int i = 0; i < 2; i++) {
			l[i].velo$get(v);
			// an arm that isn't at its shoulder any more is somewhere on purpose
			if (Math.abs(Math.abs(v[0]) - 5) > 1.5 || Math.abs(v[1] - 2) > 2 || Math.abs(v[2]) > 2) {
				continue;
			}
			double[] c = Poses.clearArm(i == 0 ? -1 : 1, Math.toDegrees(v[3]), Math.toDegrees(v[4]), Math.toDegrees(v[5]), bends[i]);
			v[4] = (float) Math.toRadians(c[0]);
			v[5] = (float) Math.toRadians(c[1]);
			l[i].velo$set(v);
		}
		float[] r = new float[9];
		l[2].velo$get(r);
		l[3].velo$get(v);
		if (Math.abs(r[1] - v[1]) < 1.5 && Math.abs(r[2] - v[2]) < 1.5) {
			double[] c = Poses.clearLegs(Math.toDegrees(r[3]), Math.toDegrees(r[4]), Math.toDegrees(r[5]), Math.toDegrees(v[3]), Math.toDegrees(v[4]), Math.toDegrees(v[5]));
			r[5] = (float) Math.toRadians(c[0]);
			v[5] = (float) Math.toRadians(c[1]);
			l[2].velo$set(r);
			l[3].velo$set(v);
		}
	}

	// ---- for the preview ----

	private static void look(Posed p, Object root, Map<StudioPart, double[]> rest, Matrix4fc m, boolean bends) {
		double[] cam = StudioWorld.camera();
		if (cam == null) {
			return;
		}
		Seen s = SEEN.computeIfAbsent(p.actor.uuid, k -> new Seen());
		s.parts = names(root);
		s.bends = bends;
		s.at = System.nanoTime();
		List<Joint> out = new ArrayList<>();
		Matrix4f top = new Matrix4f(m);
		local((StudioPart) root, top);
		joints("", (StudioPart) root, top, cam, rest, s, out);
		s.joints = out;
	}

	static void local(StudioPart p, Matrix4f m) {
		float[] v = new float[9];
		p.velo$get(v);
		m.translate(v[0] / 16, v[1] / 16, v[2] / 16).rotateZYX(v[5], v[4], v[3]).scale(v[6], v[7], v[8]);
	}

	private static void joints(String path, StudioPart p, Matrix4f m, double[] cam, Map<StudioPart, double[]> rest, Seen s, List<Joint> out) {
		for (var e : p.velo$inside().entrySet()) {
			String name = path.isEmpty() ? e.getKey() : path + "/" + e.getKey();
			if (!s.parts.contains(name) || !(e.getValue() instanceof StudioPart q)) {
				continue;
			}
			float[] v = new float[9];
			q.velo$get(v);
			double[] w = {m.m00() / 16.0, m.m10() / 16.0, m.m20() / 16.0, m.m30() + cam[0],
					m.m01() / 16.0, m.m11() / 16.0, m.m21() / 16.0, m.m31() + cam[1],
					m.m02() / 16.0, m.m12() / 16.0, m.m22() / 16.0, m.m32() + cam[2]};
			double[] tip = tip(q);
			for (int i = 0; i < 3; i++) {
				tip[i] *= v[6 + i];
			}
			String last = e.getKey();
			boolean b = s.bends && (last.equals("right_arm") || last.equals("left_arm") || last.equals("right_leg") || last.equals("left_leg"));
			out.add(new Joint(name, w, new double[] {v[0], v[1], v[2]}, tip, rest.getOrDefault(q, new double[3]),
					new double[] {Math.toDegrees(v[3]), Math.toDegrees(v[4]), Math.toDegrees(v[5])}, b));
			Matrix4f n = new Matrix4f(m);
			local(q, n);
			joints(name, q, n, cam, rest, s, out);
		}
	}

	/** The end of a part that is farthest from where it turns: the hand, the foot, the snout. */
	static double[] tip(StudioPart p) {
		float[] b = p.velo$boxes();
		if (b.length < 6) {
			for (Object c : p.velo$inside().values()) {
				if (c instanceof StudioPart q && q.velo$boxes().length >= 6) {
					float[] v = new float[9];
					q.velo$get(v);
					double[] t = tip(q);
					return new double[] {t[0] + v[0], t[1] + v[1], t[2] + v[2]};
				}
			}
			return new double[] {0, 4, 0};
		}
		double[] lo = {b[0], b[1], b[2]};
		double[] hi = {b[3], b[4], b[5]};
		for (int i = 6; i < b.length; i += 6) {
			for (int k = 0; k < 3; k++) {
				lo[k] = Math.min(lo[k], b[i + k]);
				hi[k] = Math.max(hi[k], b[i + 3 + k]);
			}
		}
		double[] best = null;
		double far = -1;
		for (int k : new int[] {1, 2, 0}) {
			for (double side : new double[] {hi[k], lo[k]}) {
				if (Math.abs(side) > far + 0.6) {
					far = Math.abs(side);
					best = new double[] {(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2};
					best[k] = side;
				}
			}
		}
		return best;
	}

	private static void want(Scene.Actor a) {
		wanted = a;
		wantedAt = System.nanoTime();
	}

	static List<Joint> joints(Scene.Actor a) {
		want(a);
		Seen s = SEEN.get(a.uuid);
		return s == null || System.nanoTime() - s.at > 400_000_000L ? List.of() : s.joints;
	}

	static Set<String> parts(Scene.Actor a) {
		want(a);
		Seen s = SEEN.get(a.uuid);
		if (s != null && !s.parts.isEmpty()) {
			return s.parts;
		}
		Object root = StudioScene.root(a.uuid);
		return root == null ? Set.of() : new TreeSet<>(names(root));
	}

	static boolean bends(Scene.Actor a, String part) {
		Seen s = SEEN.get(a.uuid);
		String last = part.substring(part.lastIndexOf('/') + 1);
		return s != null && s.bends && List.of(LIMBS).contains(last);
	}

	/** Defaults of a scene thing's values, by id. */
	static double get(Scene.Thing a, String id, double t) {
		for (Param p : a.params()) {
			if (p.id().equals(id)) {
				return a.props.get(p, t);
			}
		}
		return a.props.get(id, t, 0);
	}

	// ---- walking ----


	private static final Map<String, double[]> WALKED = new HashMap<>();

	/** How far an extra actor has walked up to a moment, blocks, and how fast it is, blocks a tick. */
	static double[] walked(Scene.Actor a, double t) {
		if (!a.props.animated("x") && !a.props.animated("z") || prop(a, "ground", t, 1) < 0.5) {
			return new double[2];
		}
		// from the start in steps of a tick; the last sum is kept while the moments follow each other
		double[] sum = WALKED.get(a.uuid);
		int hash = a.props.base.hashCode();
		for (String id : new String[] {"x", "z"}) {
			for (Anim.Key k : a.props.keys.getOrDefault(id, List.of())) {
				hash = hash * 31 + java.util.Objects.hash(k.t, k.v, k.ease);
			}
		}
		int step = (int) Math.floor(t * 20);
		if (sum == null || sum[2] != hash || sum[0] > step) {
			sum = new double[] {0, 0, hash};
			WALKED.put(a.uuid, sum);
		}
		for (int i = (int) sum[0]; i < step; i++) {
			sum[1] += far(a, i / 20.0, (i + 1) / 20.0);
		}
		sum[0] = step;
		return new double[] {sum[1] + far(a, step / 20.0, t), far(a, t - 0.025, t + 0.025)};
	}

	private static double far(Scene.Actor a, double t0, double t1) {
		double[] p = a.at(t0);
		double[] q = a.at(t1);
		return Math.hypot(q[0] - p[0], q[2] - p[2]);
	}
}

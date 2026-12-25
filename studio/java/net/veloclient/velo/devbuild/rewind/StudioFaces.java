package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Face;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/** Lays the animated face of an actor over the front of whatever head its model has. */
final class StudioFaces {

	private static final int SIZE = 256;

	private static final class Shown {
		String key;
		String picture;
		/** The head of a model the game poses only later: where it was in the last picture, in the world. */
		Matrix4f late;
	}

	private static final Map<String, Shown> SHOWN = new HashMap<>();
	private static final Map<String, Integer> SKINS = new HashMap<>();

	private StudioFaces() {
	}

	private static double v(Face f, String id, double t) {
		return f.props.get(Face.param(id), t);
	}

	/** The model's own part the face sits on. */
	static String part(Map<String, StudioPart> tree, String wish) {
		if (wish != null && tree.containsKey(wish)) {
			return wish;
		}
		for (String n : new String[] {wish, "head", "body", "cube"}) {
			String found = n == null ? null : tree.containsKey(n) ? n : Poses.find(n, tree.keySet());
			if (found != null && tree.get(found) != null && biggest(tree.get(found)) != null) {
				return found;
			}
		}
		String best = null;
		double most = 0;
		for (var e : tree.entrySet()) {
			float[] b = e.getValue().velo$boxes();
			for (int i = 0; i + 5 < b.length; i += 6) {
				double size = (b[i + 3] - b[i]) * (b[i + 4] - b[i + 1]) * (b[i + 5] - b[i + 2]);
				if (size > most) {
					most = size;
					best = e.getKey();
				}
			}
		}
		return best;
	}

	/** Right after the model was posed. */
	static void posed(StudioActors.Posed p, Map<String, StudioPart> tree, StudioPart root, Matrix4fc m, boolean main) {
		String name = part(tree, p.actor.face.part);
		if (name == null) {
			return;
		}
		Matrix4f at = new Matrix4f(m);
		StudioActors.local(root, at);
		StudioPart now = root;
		for (String step : name.split("/")) {
			if (!(now.velo$inside().get(step) instanceof StudioPart next)) {
				return;
			}
			now = next;
			StudioActors.local(now, at);
		}
		p.head = now;
		if (main) {
			p.headAt = at;
			return;
		}
		double[] cam = StudioWorld.camera();
		if (cam != null) {
			shown(p.actor).late = at.translateLocal((float) cam[0], (float) cam[1], (float) cam[2]);
			LATE.put(p.actor.uuid, now);
		}
	}

	private static final Map<String, StudioPart> LATE = new HashMap<>();

	private static Shown shown(Scene.Actor a) {
		return SHOWN.computeIfAbsent(a.uuid, k -> new Shown());
	}

	/** After the entity went into the queue. */
	static void draw(StudioActors.Posed p, Object queue, Object renderer, Object state, int light) {
		Scene.Actor a = p.actor;
		Shown s = shown(a);
		StudioPart head = p.head;
		Matrix4f at = p.headAt;
		if (at == null) {
			double[] cam = StudioWorld.camera();
			head = LATE.get(a.uuid);
			if (s.late == null || head == null || cam == null) {
				return;
			}
			at = new Matrix4f(s.late).translateLocal((float) -cam[0], (float) -cam[1], (float) -cam[2]);
		}
		int skin = skin(StudioDraw.skin(renderer, state), head);
		String key = a.face.key(p.t, skin);
		if (!key.equals(s.key)) {
			s.key = key;
			s.picture = StudioDraw.picture("face/" + a.uuid, a.face.draw(p.t, SIZE, skin));
		}
		StudioMesh mesh = mesh(head, a.face, p.t, Math.sqrt(at.m30() * at.m30() + at.m31() * at.m31() + at.m32() * at.m32()));
		if (!mesh.empty()) {
			StudioDraw.mesh(queue, mesh.moved(at), s.picture, StudioDraw.SOFT, light);
		}
	}

	/** The box a face goes on: min x, y, z, max x, y, z, or null. */
	private static float[] biggest(StudioPart p) {
		float[] best = null;
		double most = 0;
		float[] b = p.velo$boxes();
		for (int i = 0; i + 5 < b.length; i += 6) {
			double w = b[i + 3] - b[i];
			double h = b[i + 4] - b[i + 1];
			if (w * h > most) {
				most = w * h;
				best = java.util.Arrays.copyOfRange(b, i, i + 6);
			}
		}
		if (best != null) {
			return best;
		}
		for (Object c : p.velo$inside().values()) {
			if (c instanceof StudioPart q) {
				float[] f = biggest(q);
				if (f != null) {
					float[] v = new float[9];
					q.velo$get(v);
					for (int i = 0; i < 6; i++) {
						f[i] += v[i % 3];
					}
					double size = (f[3] - f[0]) * (f[4] - f[1]);
					if (size > most) {
						most = size;
						best = f;
					}
				}
			}
		}
		return best;
	}

	private static StudioMesh mesh(StudioPart head, Face face, double t, double far) {
		StudioMesh out = new StudioMesh();
		float[] box = biggest(head);
		if (box == null) {
			return out;
		}
		double w = box[3] - box[0];
		double h = box[4] - box[1];
		double size = Math.min(w, h / 0.74);
		double scale = v(face, "face_scale", t);
		double cx = (box[0] + box[3]) / 2 + v(face, "face_x", t);
		double cy = box[4] - size / 2 - v(face, "face_y", t);
		double half = size * scale / 2;
		double out0 = 0.04 + far * 0.004 + v(face, "face_z", t);
		drape(out, head, new Matrix4f(), 0, 0, 0, cx - half, cy - half, half * 2, w * 0.4, out0, 0);
		return out;
	}

	/** The part of the picture that lies in front of each box, on that box. */
	private static void drape(StudioMesh out, StudioPart p, Matrix4f m, double ox, double oy, double oz, double x, double y, double size, double wide, double front, int deep) {
		float[] b = p.velo$boxes();
		for (int i = 0; i + 5 < b.length; i += 6) {
			if (b[i + 3] - b[i] < wide || b[i + 5] - b[i + 2] < 0.5) {
				continue;
			}
			double x0 = Math.max(b[i] - (deep > 1 ? 0.5 : 0), x - ox);
			double x1 = Math.min(b[i + 3] + (deep > 1 ? 0.5 : 0), x + size - ox);
			double y0 = Math.max(b[i + 1] - (deep > 1 ? 0.5 : 0), y - oy);
			double y1 = Math.min(b[i + 4] + (deep > 1 ? 0.5 : 0), y + size - oy);
			if (x1 - x0 < 0.05 || y1 - y0 < 0.05) {
				continue;
			}
			double z = b[i + 2] - front - (deep > 1 ? 0.55 : 0);
			StudioMesh one = new StudioMesh();
			corner(one, x0, y0, z, (x0 + ox - x) / size, (y0 + oy - y) / size);
			corner(one, x0, y1, z, (x0 + ox - x) / size, (y1 + oy - y) / size);
			corner(one, x1, y1, z, (x1 + ox - x) / size, (y1 + oy - y) / size);
			corner(one, x1, y0, z, (x1 + ox - x) / size, (y0 + oy - y) / size);
			out.add(one, m);
		}
		float[] v = new float[9];
		for (var e : p.velo$inside().entrySet()) {
			if (!(e.getValue() instanceof StudioPart c) || e.getKey().startsWith("velo_")) {
				continue;
			}
			c.velo$get(v);
			if (Math.abs(v[3]) > 0.3 || Math.abs(v[4]) > 0.3 || Math.abs(v[5]) > 0.3) {
				continue;
			}
			// a skin's second layer is a little bigger than its box says
			boolean layer = e.getKey().contains("hat") || e.getKey().contains("wear");
			Matrix4f n = new Matrix4f(m);
			StudioActors.local(c, n);
			drape(out, c, n, ox + v[0], oy + v[1], oz + v[2], x, y, size, wide, front, layer ? 2 : 1);
		}
	}

	private static void corner(StudioMesh m, double x, double y, double z, double u, double v) {
		m.corner(x / 16, y / 16, z / 16, u, v, 0, 0, -1, 0xFFFFFFFF);
	}

	/** The colour most of a head's front has. */
	private static int skin(String texture, StudioPart head) {
		if (texture == null) {
			return 0xC68E6B;
		}
		Integer known = SKINS.get(texture);
		if (known != null) {
			return known;
		}
		BufferedImage img = StudioDraw.image(texture);
		if (img == null) {
			return 0xC68E6B; // (still loading, maybe)
		}
		float[] uv = head.velo$front();
		if (uv == null) {
			for (Object c : head.velo$inside().values()) {
				if (uv == null && c instanceof StudioPart q) {
					uv = q.velo$front();
				}
			}
		}
		int found = uv == null ? 0xC68E6B : common(img, uv);
		if (SKINS.size() > 500) {
			SKINS.clear();
		}
		SKINS.put(texture, found);
		return found;
	}

	private static int common(BufferedImage img, float[] uv) {
		int x0 = (int) Math.round(Math.min(uv[0], uv[2]) * img.getWidth());
		int x1 = (int) Math.round(Math.max(uv[0], uv[2]) * img.getWidth());
		int y0 = (int) Math.round(Math.min(uv[1], uv[3]) * img.getHeight());
		int y1 = (int) Math.round(Math.max(uv[1], uv[3]) * img.getHeight());
		y0 += (y1 - y0) / 4; // (hair)
		Map<Integer, double[]> sums = new HashMap<>();
		double[] best = null;
		for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
			for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
				int c = img.getRGB(x, y);
				if (c >>> 24 < 128) {
					continue;
				}
				int r = c >> 16 & 255;
				int g = c >> 8 & 255;
				int b = c & 255;
				double[] s = sums.computeIfAbsent((r / 40) << 16 | (g / 40) << 8 | b / 40, k -> new double[4]);
				s[0] += r;
				s[1] += g;
				s[2] += b;
				s[3]++;
				if (best == null || s[3] > best[3]) {
					best = s;
				}
			}
		}
		return best == null ? 0xC68E6B : (int) (best[0] / best[3]) << 16 | (int) (best[1] / best[3]) << 8 | (int) (best[2] / best[3]);
	}

	static void clear() {
		SHOWN.keySet().forEach(k -> StudioDraw.free("face/" + k));
		SHOWN.clear();
		LATE.clear();
		SKINS.clear();
	}
}

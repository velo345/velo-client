package net.veloclient.velo.devbuild.rewind;

import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.Model;
import net.veloclient.velo.devbuild.rewind.studio.ModelFiles;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 3D models out of files, in the world: read beside the game, posed anew for every frame. */
final class StudioModels {

	private static final class Kept {
		volatile Model model;
		volatile String failed;
		volatile boolean reading;
		final List<Consumer<Model>> waiting = new ArrayList<>();
		String[] pictures = {};
		int sent;
		long stamp;
		long used;
	}

	/** One model as it stands in this frame. */
	private static final class Shown {
		Scene.Model thing;
		Model model;
		Kept kept;
		Model.Pose pose;
		String how = "";
		float[][] at = {};
		float[][] normals = {};
		double x, y, z, scale, opacity, shining;
		double mx, my, mz;
		int tint;
		int light;
		Matrix4f turned;
		boolean seen;
	}

	private static final Map<String, Kept> KEPT = new HashMap<>();
	private static final Map<String, Shown> SHOWN = new HashMap<>();
	private static final List<Shown> NOW = new ArrayList<>();
	private static long frame;
	private static int made;

	private StudioModels() {
	}

	private static long stamp(String file) {
		try {
			return Files.getLastModifiedTime(Path.of(file)).toMillis();
		} catch (Exception e) {
			return 0;
		}
	}

	private static Kept kept(String file) {
		Kept k = KEPT.get(file);
		if (k == null) {
			k = new Kept();
			KEPT.put(file, k);
			read(file, k);
		}
		k.used = frame;
		return k;
	}

	private static void read(String file, Kept k) {
		k.reading = true;
		k.stamp = stamp(file);
		Thread t = new Thread(() -> {
			Model m = null;
			String wrong = null;
			try {
				m = ModelFiles.read(Path.of(file));
				for (Model.Picture p : m.pictures) {
					if (p.image != null) {
						p.image = StudioDraw.plain(p.image);
					}
				}
			} catch (OutOfMemoryError e) {
				wrong = "The model is too big";
			} catch (java.nio.file.NoSuchFileException e) {
				wrong = "The file is gone";
			} catch (Throwable e) {
				wrong = e.getMessage() == null ? "The file can't be read" : e.getMessage();
			}
			Model done = m;
			String why = wrong;
			StudioWorld.run(() -> {
				k.reading = false;
				if (KEPT.get(file) == k) {
					if (done != null || k.model == null) {
						free(k);
						k.model = done;
						k.pictures = new String[done == null ? 0 : done.pictures.size()];
						k.sent = 0;
					}
					k.failed = why;
				}
				List<Consumer<Model>> all = List.copyOf(k.waiting);
				k.waiting.clear();
				all.forEach(c -> c.accept(done));
			});
		}, "Velo Studio model");
		t.setDaemon(true);
		t.start();
	}

	/** Calls back once it is read, with null if that didn't work (see {@link #message}). */
	static void open(String file, Consumer<Model> then) {
		Kept k = kept(file);
		if (k.reading) {
			k.waiting.add(then);
		} else {
			then.accept(k.failed == null ? k.model : null);
		}
	}

	/** Null while it is being read. */
	static Model model(String file) {
		Kept k = file == null ? null : kept(file);
		return k == null ? null : k.model;
	}

	/** What there is to say about a file, or null. */
	static String message(String file) {
		if (file == null) {
			return "No file";
		}
		Kept k = kept(file);
		return k.failed != null ? k.failed : k.model == null ? "Reading the model.." : k.model.note;
	}

	static boolean failed(String file) {
		return file == null || kept(file).failed != null;
	}

	/** Nothing is on its way any more: an export waits for that. */
	static boolean ready() {
		return KEPT.values().stream().allMatch(k -> !k.reading && k.sent >= k.pictures.length);
	}

	private static void free(Kept k) {
		for (String p : k.pictures) {
			if (p != null) {
				StudioDraw.free(p);
			}
		}
		k.pictures = new String[0];
	}

	static void clear() {
		KEPT.values().forEach(StudioModels::free);
		KEPT.clear();
		SHOWN.clear();
		NOW.clear();
	}

	/** A model from a file on the ground at a place, looking at the camera, in a size that fits the world. */
	static Scene.Model create(Scene s, Path f, Model m, double[] ground) {
		Scene.Model t = new Scene.Model();
		t.file = f.toAbsolutePath().toString();
		String name = f.getFileName().toString().replaceFirst("\\.[A-Za-z]+$", "").replace('_', ' ');
		int n = 1;
		for (Scene.Model o : s.models) {
			n += o.name.startsWith(name) ? 1 : 0;
		}
		t.name = n == 1 ? name : name + " " + n;
		Map<String, Double> b = t.props.base;
		b.put("x", Math.round(ground[0] * 100) / 100.0);
		b.put("y", Math.round(ground[1] * 100) / 100.0);
		b.put("z", Math.round(ground[2] * 100) / 100.0);
		double[] c = StudioWorld.camera();
		if (c != null) {
			b.put("yaw", (double) Math.round(Math.toDegrees(Math.atan2(ground[0] - c[0], -(ground[2] - c[2])))));
		}
		double[] size = size(m);
		double most = Math.max(size[0], Math.max(size[1], size[2]));
		if (most > 8 || most < 0.3 && most > 0) {
			b.put("scale", Double.parseDouble(String.format(java.util.Locale.ROOT, "%.2g", 2 / most)));
		}
		if (!m.clips.isEmpty()) {
			t.clip = m.clips.stream().filter(k -> k.name.toLowerCase(java.util.Locale.ROOT).contains("idle")).findFirst().orElse(m.clips.get(0)).name;
		}
		s.models.add(t);
		return t;
	}

	// ---- time ----

	/** How far its animation has come at a moment; a speed with keys is summed up. */
	static double clock(Scene.Model m, double t) {
		double start = m.props.get("start", t, 0);
		if (!m.props.animated("speed")) {
			return start + (t - m.from) * m.props.get("speed", t, 1);
		}
		List<Anim.Key> keys = m.props.keys.get("speed");
		double first = keys.get(0).t;
		double last = keys.get(keys.size() - 1).t;
		double sum = start + (Math.min(t, first) - m.from) * m.props.get("speed", first, 1);
		if (t > first) {
			double end = Math.min(t, last);
			int steps = (int) Math.min(6000, Math.ceil((last - first) * 30));
			double step = steps == 0 ? 1 : (last - first) / steps;
			for (int i = 0; i < steps && first + i * step < end; i++) {
				double a = first + i * step;
				double b = Math.min(end, a + step);
				sum += (b - a) * m.props.get("speed", (a + b) / 2, 1);
			}
			sum += Math.max(0, t - last) * m.props.get("speed", last, 1);
		}
		return sum;
	}

	private static double inside(Model.Clip c, double t, int end) {
		if (c == null || c.length <= 1e-6) {
			return 0;
		}
		return switch (end) {
			case 1 -> Math.max(0, Math.min(c.length, t));
			case 2 -> {
				double k = t - Math.floor(t / (2 * c.length)) * 2 * c.length;
				yield k > c.length ? 2 * c.length - k : k;
			}
			default -> t - Math.floor(t / c.length) * c.length;
		};
	}

	/** What it turns around, in the file's own measures. */
	static double[] middle(Model m, int how) {
		double[] b = m.box;
		return how == 2 ? new double[3] : new double[] {(b[0] + b[3]) / 2, how == 1 ? (b[1] + b[4]) / 2 : b[1], (b[2] + b[5]) / 2};
	}

	/** Width, height and length in blocks at size 1. */
	static double[] size(Model m) {
		return new double[] {m.box[3] - m.box[0], m.box[4] - m.box[1], m.box[5] - m.box[2]};
	}

	// ---- every frame ----

	static void update(Scene scene, double t) {
		frame++;
		NOW.clear();
		for (Scene.Model m : scene.models) {
			if (m.file == null) {
				continue;
			}
			Kept k = kept(m.file);
			Model model = k.model;
			if (model == null || !m.there(t)) {
				continue;
			}
			double[] at = StudioPlace.at(m, t);
			double scale = StudioPlace.value(m, "scale", t);
			double opacity = StudioPlace.value(m, "opacity", t);
			if (at == null || Math.abs(scale) < 1e-5 || opacity < 0.004) {
				continue;
			}
			Shown s = SHOWN.computeIfAbsent(m.id, i -> new Shown());
			s.seen = true;
			s.thing = m;
			s.kept = k;
			s.x = at[0];
			s.y = at[1];
			s.z = at[2];
			s.scale = scale;
			s.opacity = Math.min(1, opacity);
			s.shining = StudioPlace.value(m, "shining", t);
			s.tint = (int) StudioPlace.value(m, "tint", t) & 0xFFFFFF;
			s.turned = new Matrix4f().rotateY((float) -Math.toRadians(at[3])).rotateX((float) Math.toRadians(at[4]))
					.rotateZ((float) -Math.toRadians(StudioPlace.value(m, "roll", t)));
			double[] mid = middle(model, (int) Math.round(StudioPlace.value(m, "middle", t)));
			s.mx = mid[0];
			s.my = mid[1];
			s.mz = mid[2];
			Vector3f c = s.turned.transformPosition(new Vector3f((float) ((model.box[0] + model.box[3]) / 2 - mid[0]),
					(float) ((model.box[1] + model.box[4]) / 2 - mid[1]), (float) ((model.box[2] + model.box[5]) / 2 - mid[2])));
			s.light = StudioDraw.light(s.x + c.x * scale, s.y + c.y * scale, s.z + c.z * scale);
			pose(s, m, model, t);
			NOW.add(s);
		}
		SHOWN.values().removeIf(s -> !s.seen);
		SHOWN.values().forEach(s -> s.seen = false);
		send();
		if (frame % 120 == 0) {
			for (Iterator<Map.Entry<String, Kept>> it = KEPT.entrySet().iterator(); it.hasNext(); ) {
				var e = it.next();
				Kept k = e.getValue();
				if (k.reading) {
					continue;
				}
				if (frame - k.used > 1200) {
					free(k);
					it.remove();
				} else if (k.stamp != stamp(e.getKey())) {
					// saved again in the other program
					read(e.getKey(), k);
				}
			}
		}
	}

	/** Pictures go to the graphics card a few at a time. */
	private static void send() {
		int left = StudioExport.busy() ? 1000 : 2;
		for (Kept k : KEPT.values()) {
			while (left > 0 && k.model != null && k.sent < k.pictures.length) {
				Model.Picture p = k.model.pictures.get(k.sent);
				if (p.image != null) {
					String key = "model " + made++;
					StudioDraw.texture(key, p.image, p.pixels);
					k.pictures[k.sent] = key;
					p.image = null;
				}
				k.sent++;
				left--;
			}
		}
	}

	private static void pose(Shown s, Scene.Model m, Model model, double t) {
		double mix = m.clip2 == null ? 0 : Math.max(0, Math.min(1, StudioPlace.value(m, "mix", t)));
		int end = (int) Math.round(StudioPlace.value(m, "end", t));
		double clock = clock(m, t);
		Model.Clip a = m.clip == null ? null : model.clip(m.clip);
		Model.Clip b = m.clip2 == null ? null : model.clip(m.clip2);
		double ta = inside(a, clock, end);
		double tb = inside(b, clock, end);
		String how = System.identityHashCode(model) + "/" + (a == null ? null : a.name) + ta + "/" + (mix == 0 ? "" : (b == null ? null : b.name) + tb + "/" + mix);
		if (s.model == model && how.equals(s.how)) {
			return;
		}
		if (s.model != model) {
			s.model = model;
			s.pose = null;
			s.at = new float[model.parts.size()][];
			s.normals = new float[model.parts.size()][];
			for (int i = 0; i < s.at.length; i++) {
				s.at[i] = new float[model.parts.get(i).pos.length];
				s.normals[i] = new float[s.at[i].length];
			}
		}
		s.how = how;
		s.pose = model.pose(a, ta, b, tb, mix, s.pose);
		for (int i = 0; i < s.at.length; i++) {
			model.place(model.parts.get(i), s.pose, s.at[i], s.normals[i]);
		}
	}

	private static int times(int a, int b) {
		int out = 0;
		for (int i = 0; i < 32; i += 8) {
			out |= ((a >> i & 255) * (b >> i & 255) + 127) / 255 << i;
		}
		return out;
	}

	private static String white() {
		if (StudioDraw.kept("white") == null) {
			var i = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			for (int k = 0; k < 64; k++) {
				i.setRGB(k & 7, k >> 3, -1);
			}
			StudioDraw.texture("white", i, true);
		}
		return StudioDraw.id("white");
	}

	static void draw(Object queue, Matrix4fc at, double ax, double ay, double az) {
		for (Shown s : NOW) {
			if (s.kept.sent < s.kept.pictures.length) {
				continue;
			}
			Matrix4f m = new Matrix4f(at).translate((float) (s.x - ax), (float) (s.y - ay), (float) (s.z - az)).mul(s.turned)
					.scale((float) s.scale).translate((float) -s.mx, (float) -s.my, (float) -s.mz);
			far(at, s.x - ax, s.y - ay, s.z - az);
			int block = s.light >> 4 & 15;
			int light = StudioDraw.bright((int) Math.round(block + (15 - block) * s.shining), s.light >> 20 & 15);
			// first what is solid, then what shows things behind it
			for (int pass = 0; pass < 2; pass++) {
				for (int i = 0; i < s.at.length; i++) {
					Model.Part p = s.model.parts.get(i);
					Model.Material a = s.model.materials.get(p.material);
					boolean soft = a.mode == Model.BLEND || s.opacity < 0.996 || (a.color >>> 24) < 254;
					if (soft != (pass == 1)) {
						continue;
					}
					int color = times(a.color, (int) Math.round(s.opacity * 255) << 24 | s.tint);
					boolean turn = s.model.mirrored(p, s.pose) != s.scale < 0;
					String picture = picture(s, a.picture);
					int layer = a.bright || s.shining > 0.99 ? StudioDraw.SHINING : soft ? StudioDraw.SOFT : StudioDraw.SOLID;
					faces(queue, s, i, m, picture, layer, light, color, turn);
					if (a.glowPicture >= 0 || (a.glow & 0xFFFFFF) != 0) {
						int glow = times((int) Math.round(s.opacity * 255) << 24 | a.glow & 0xFFFFFF, 0xFFFFFFFF);
						faces(queue, s, i, m, picture(s, a.glowPicture), StudioDraw.EYES, StudioDraw.bright(15, 15), glow, turn);
					}
				}
			}
		}
	}

	/** {@code at} takes a place to where the camera sees it from. */
	static void far(Matrix4fc at, double x, double y, double z) {
		Vector3f p = at.transformPosition(new Vector3f((float) x, (float) y, (float) z));
		StudioDraw.away(p.x, p.y, p.z);
	}

	private static String picture(Shown s, int i) {
		String key = i < 0 || i >= s.kept.pictures.length ? null : s.kept.pictures[i];
		return key == null ? white() : StudioDraw.id(key);
	}

	private static void faces(Object queue, Shown s, int part, Matrix4f m, String picture, int layer, int light, int color, boolean turn) {
		Model.Part p = s.model.parts.get(part);
		float[] at = s.at[part];
		float[] nor = s.normals[part];
		Matrix4f normal = m.normal(new Matrix4f());
		boolean own = p.color != null && layer != StudioDraw.EYES;
		StudioDraw.mesh(queue, out -> {
			Vector3f v = new Vector3f();
			Vector3f n = new Vector3f();
			for (int f = 0; f + 3 < p.quads.length; f += 4) {
				for (int q = 0; q < 4; q++) {
					int c = p.quads[f + (turn ? 3 - q : q)];
					int k = c * 3;
					m.transformPosition(v.set(at[k], at[k + 1], at[k + 2]));
					normal.transformDirection(n.set(nor[k], nor[k + 1], nor[k + 2])).normalize();
					out.corner(v.x, v.y, v.z, own ? times(color, p.color[c]) : color, p.uv[c * 2], p.uv[c * 2 + 1], n.x, n.y, n.z);
				}
			}
		}, picture, layer, light);
	}
}

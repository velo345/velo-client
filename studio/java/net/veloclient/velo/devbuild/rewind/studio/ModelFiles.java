package net.veloclient.velo.devbuild.rewind.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads 3D models: glTF (.glb, .gltf), Blockbench (.bbmodel) and OBJ. Messages are meant for the one who picked the file. */
public final class ModelFiles {

	public static final List<String> ENDINGS = List.of("glb", "gltf", "bbmodel", "obj");
	private static final long BIGGEST = 300L << 20;
	public static final int MOST_FACES = 250_000;
	private static final int PICTURE = 2048;
	private static final String DAMAGED = "The file is damaged";

	private ModelFiles() {
	}

	public static String ending(Path f) {
		String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
		return n.substring(n.lastIndexOf('.') + 1);
	}

	public static Model read(Path f) throws IOException {
		if (!Files.isRegularFile(f)) {
			throw new IOException("The file is gone");
		}
		try {
			Model m = switch (ending(f)) {
				case "glb", "gltf" -> new Gltf(f).read();
				case "bbmodel" -> new Blockbench().read(f);
				case "obj" -> new Obj().read(f);
				case "fbx", "blend", "dae", "3ds", "stl", "ply", "usdz", "usd", "vox", "max", "c4d" ->
						throw new IOException("Export it as .glb first, Blender can do that");
				default -> throw new IOException("Use .glb, .gltf, .bbmodel or .obj");
			};
			m.done();
			if (m.faces > MOST_FACES) {
				throw new IOException("Too detailed: " + m.faces / 1000 + "k faces, " + MOST_FACES / 1000 + "k are possible");
			}
			for (Model.Clip c : m.clips) {
				if (c.name == null || c.name.isBlank()) {
					c.name = "Animation";
				}
			}
			for (int i = 0; i < m.clips.size(); i++) { // names are how a project remembers them
				String base = m.clips.get(i).name;
				for (int n = 2; m.clip(m.clips.get(i).name) != m.clips.get(i); n++) {
					m.clips.get(i).name = base + " " + n;
				}
			}
			return m;
		} catch (IllegalArgumentException e) {
			throw new IOException(e.getMessage() == null || e.getClass() != IllegalArgumentException.class ? DAMAGED : e.getMessage(), e);
		} catch (RuntimeException e) {
			throw new IOException(DAMAGED, e);
		} catch (OutOfMemoryError e) {
			throw new IOException("The file is too big", e);
		}
	}

	private static byte[] bytes(Path f) throws IOException {
		if (Files.size(f) > BIGGEST) {
			throw new IOException("The file is too big");
		}
		return Files.readAllBytes(f);
	}

	/** A file the model names: only out of its own folder. */
	private static byte[] beside(Path model, String uri) throws IOException {
		Path dir = model.toAbsolutePath().normalize().getParent();
		Path f;
		try {
			f = dir.resolve(uri.replace('\\', '/')).normalize();
		} catch (java.nio.file.InvalidPathException e) {
			throw new IOException(DAMAGED);
		}
		if (!f.startsWith(dir)) {
			throw new IOException("It uses files outside of its folder");
		}
		if (!Files.isRegularFile(f)) {
			throw new IOException("\"" + f.getFileName() + "\" is missing beside it");
		}
		return bytes(f);
	}

	private static byte[] data(String uri) {
		int comma = uri.indexOf(',');
		return Base64.getMimeDecoder().decode(uri.substring(comma + 1));
	}

	/** null = nothing this game can read. */
	private static BufferedImage image(byte[] b) throws IOException {
		try (var in = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
			var readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				return null;
			}
			var r = readers.next();
			try {
				r.setInput(in);
				if ((long) r.getWidth(0) * r.getHeight(0) > 70_000_000L) {
					throw new IOException("One of its pictures is too big");
				}
				BufferedImage i = r.read(0);
				double s = Math.min(1, PICTURE / (double) Math.max(i.getWidth(), i.getHeight()));
				BufferedImage o = new BufferedImage(Math.max(1, (int) (i.getWidth() * s)), Math.max(1, (int) (i.getHeight() * s)), BufferedImage.TYPE_INT_ARGB);
				var g = o.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				g.drawImage(i, 0, 0, o.getWidth(), o.getHeight(), null);
				g.dispose();
				return o;
			} finally {
				r.dispose();
			}
		}
	}

	private static String str(JsonObject o, String k, String or) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : or;
	}

	private static double num(JsonObject o, String k, double or) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : or;
	}

	private static boolean yes(JsonObject o, String k, boolean or) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : or;
	}

	private static JsonArray list(JsonObject o, String k) {
		return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
	}

	private static JsonObject sub(JsonObject o, String... path) {
		for (String p : path) {
			if (o == null || !o.has(p) || !o.get(p).isJsonObject()) {
				return null;
			}
			o = o.getAsJsonObject(p);
		}
		return o;
	}

	private static double[] three(JsonObject o, String k) {
		JsonArray a = list(o, k);
		return a.size() < 3 ? new double[3] : new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
	}

	private static int srgb(double v) {
		double c = v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
		return (int) Math.round(Math.max(0, Math.min(1, c)) * 255);
	}

	private static int color(double r, double g, double b, double a) {
		return (int) Math.round(Math.max(0, Math.min(1, a)) * 255) << 24 | srgb(r) << 16 | srgb(g) << 8 | srgb(b);
	}

	/** Every corner by itself, each face with the way it looks. */
	private static float[] flat(float[] pos, int[] tri) {
		float[] n = new float[pos.length];
		for (int i = 0; i + 2 < tri.length; i += 3) {
			int a = tri[i] * 3;
			int b = tri[i + 1] * 3;
			int c = tri[i + 2] * 3;
			float ux = pos[b] - pos[a];
			float uy = pos[b + 1] - pos[a + 1];
			float uz = pos[b + 2] - pos[a + 2];
			float vx = pos[c] - pos[a];
			float vy = pos[c + 1] - pos[a + 1];
			float vz = pos[c + 2] - pos[a + 2];
			float x = uy * vz - uz * vy;
			float y = uz * vx - ux * vz;
			float z = ux * vy - uy * vx;
			for (int k : new int[] {a, b, c}) {
				n[k] += x;
				n[k + 1] += y;
				n[k + 2] += z;
			}
		}
		return n;
	}

	/** Adds corners one after the other. */
	private static final class Faces {
		float[] pos = new float[256 * 3];
		float[] normal = new float[256 * 3];
		float[] uv = new float[256 * 2];
		int[] quads = new int[256];
		int n;
		int q;

		int corner(double x, double y, double z, double nx, double ny, double nz, double u, double v) {
			if (n * 3 == pos.length) {
				pos = Arrays.copyOf(pos, pos.length * 2);
				normal = Arrays.copyOf(normal, normal.length * 2);
				uv = Arrays.copyOf(uv, uv.length * 2);
			}
			pos[n * 3] = (float) x;
			pos[n * 3 + 1] = (float) y;
			pos[n * 3 + 2] = (float) z;
			normal[n * 3] = (float) nx;
			normal[n * 3 + 1] = (float) ny;
			normal[n * 3 + 2] = (float) nz;
			uv[n * 2] = (float) u;
			uv[n * 2 + 1] = (float) v;
			return n++;
		}

		void face(int a, int b, int c, int d) {
			if (q + 4 > quads.length) {
				quads = Arrays.copyOf(quads, quads.length * 2);
			}
			quads[q++] = a;
			quads[q++] = b;
			quads[q++] = c;
			quads[q++] = d;
			if (q / 4 > MOST_FACES) {
				throw new IllegalArgumentException("Too detailed: more than " + MOST_FACES / 1000 + "k faces");
			}
		}

		Model.Part part(int node, int material) {
			Model.Part p = new Model.Part();
			p.node = node;
			p.material = material;
			p.pos = Arrays.copyOf(pos, n * 3);
			p.normal = Arrays.copyOf(normal, n * 3);
			p.uv = Arrays.copyOf(uv, n * 2);
			p.quads = Arrays.copyOf(quads, q);
			return p;
		}
	}

	// ---- glTF ----

	private static final class Gltf {
		private final Path file;
		private JsonObject j;
		private byte[] bin;
		private final Map<Integer, ByteBuffer> buffers = new HashMap<>();
		private final Model m = new Model();
		private final Map<String, Integer> pictures = new HashMap<>();
		private long read;

		Gltf(Path file) {
			this.file = file;
		}

		Model read() throws IOException {
			byte[] b = bytes(file);
			ByteBuffer in = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
			if (b.length > 20 && in.getInt(0) == 0x46546C67) {
				if (in.getInt(4) != 2) {
					throw new IOException("This .glb is too old, export it again");
				}
				int at = 12;
				while (at + 8 <= b.length) {
					int len = in.getInt(at);
					int type = in.getInt(at + 4);
					if (len < 0 || at + 8L + len > b.length) {
						throw new IOException(DAMAGED);
					}
					if (type == 0x4E4F534A) {
						j = JsonParser.parseString(new String(b, at + 8, len, StandardCharsets.UTF_8)).getAsJsonObject();
					} else if (type == 0x004E4942 && bin == null) {
						bin = Arrays.copyOfRange(b, at + 8, at + 8 + len);
					}
					at += 8 + len + (4 - len % 4) % 4;
				}
			} else {
				j = JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
			}
			if (j == null) {
				throw new IOException(DAMAGED);
			}
			for (JsonElement e : list(j, "extensionsRequired")) {
				switch (e.getAsString()) {
					case "KHR_draco_mesh_compression" -> throw new IOException("It is packed with Draco: export it without compression");
					case "EXT_meshopt_compression" -> throw new IOException("It is packed with meshopt: export it without compression");
					case "KHR_texture_basisu" -> throw new IOException("Its pictures are KTX2: export it with PNG or JPEG pictures");
					default -> {
					}
				}
			}
			nodes();
			materials();
			skins();
			meshes();
			clips();
			return m;
		}

		private void nodes() {
			JsonArray l = list(j, "nodes");
			for (JsonElement e : l) {
				JsonObject o = e.getAsJsonObject();
				Model.Node n = new Model.Node();
				n.name = str(o, "name", "");
				JsonArray mat = list(o, "matrix");
				if (mat.size() == 16) {
					float[] v = floats(mat);
					Matrix4f x = new Matrix4f().set(v);
					x.getTranslation(n.t);
					x.getScale(n.s);
					if (x.determinant3x3() < 0) {
						n.s.x = -n.s.x;
						x.scale(-1, 1, 1);
					}
					x.getNormalizedRotation(n.q);
				} else {
					JsonArray t = list(o, "translation");
					JsonArray r = list(o, "rotation");
					JsonArray s = list(o, "scale");
					if (t.size() == 3) {
						n.t.set(floats(t));
					}
					if (r.size() == 4) {
						n.q.set(r.get(0).getAsFloat(), r.get(1).getAsFloat(), r.get(2).getAsFloat(), r.get(3).getAsFloat()).normalize();
					}
					if (s.size() == 3) {
						n.s.set(floats(s));
					}
				}
				m.nodes.add(n);
			}
			for (int i = 0; i < l.size(); i++) {
				for (JsonElement c : list(l.get(i).getAsJsonObject(), "children")) {
					m.nodes.get(c.getAsInt()).parent = i;
				}
			}
		}

		private static float[] floats(JsonArray a) {
			float[] f = new float[a.size()];
			for (int i = 0; i < f.length; i++) {
				f[i] = a.get(i).getAsFloat();
			}
			return f;
		}

		private ByteBuffer buffer(int i) throws IOException {
			ByteBuffer b = buffers.get(i);
			if (b == null) {
				JsonObject o = list(j, "buffers").get(i).getAsJsonObject();
				String uri = str(o, "uri", null);
				byte[] d = uri == null ? bin : uri.startsWith("data:") ? data(uri) : beside(file, URLDecoder.decode(uri.replace("+", "%2B"), StandardCharsets.UTF_8));
				if (d == null) {
					throw new IOException(DAMAGED);
				}
				read += d.length;
				if (read > 2 * BIGGEST) {
					throw new IOException("The file is too big");
				}
				b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
				buffers.put(i, b);
			}
			return b;
		}

		private static int width(int type) {
			return switch (type) {
				case 5120, 5121 -> 1;
				case 5122, 5123 -> 2;
				case 5125, 5126 -> 4;
				default -> throw new IllegalArgumentException(DAMAGED);
			};
		}

		private static double one(ByteBuffer b, int at, int type, boolean norm) {
			return switch (type) {
				case 5120 -> norm ? Math.max(-1, b.get(at) / 127.0) : b.get(at);
				case 5121 -> norm ? (b.get(at) & 255) / 255.0 : b.get(at) & 255;
				case 5122 -> norm ? Math.max(-1, b.getShort(at) / 32767.0) : b.getShort(at);
				case 5123 -> norm ? (b.getShort(at) & 65535) / 65535.0 : b.getShort(at) & 65535;
				case 5125 -> b.getInt(at) & 0xFFFFFFFFL;
				default -> b.getFloat(at);
			};
		}

		private static int wide(String type) {
			return switch (type) {
				case "SCALAR" -> 1;
				case "VEC2" -> 2;
				case "VEC3" -> 3;
				case "VEC4", "MAT2" -> 4;
				case "MAT3" -> 9;
				case "MAT4" -> 16;
				default -> throw new IllegalArgumentException(DAMAGED);
			};
		}

		private void view(int view, int offset, int type, int count, int w, boolean norm, double[] out, int[] where) throws IOException {
			JsonObject v = list(j, "bufferViews").get(view).getAsJsonObject();
			ByteBuffer b = buffer((int) num(v, "buffer", 0));
			int size = width(type);
			int step = (int) num(v, "byteStride", 0);
			step = step == 0 || where != null ? size * w : step;
			long start = (long) num(v, "byteOffset", 0) + offset;
			if (start < 0 || step < 0 || start + (long) step * (count - 1) + (long) size * w > b.capacity()) {
				throw new IOException(DAMAGED);
			}
			for (int i = 0; i < count; i++) {
				int to = (where == null ? i : where[i]) * w;
				for (int k = 0; k < w; k++) {
					out[to + k] = one(b, (int) start + i * step + k * size, type, norm);
				}
			}
		}

		private double[] accessor(int i, int want) throws IOException {
			JsonObject a = list(j, "accessors").get(i).getAsJsonObject();
			int count = (int) num(a, "count", 0);
			int w = wide(str(a, "type", ""));
			if (count < 0 || (long) count * w > 40_000_000L || want > 0 && w != want) {
				throw new IOException(DAMAGED);
			}
			double[] out = new double[count * w];
			int type = (int) num(a, "componentType", 0);
			boolean norm = yes(a, "normalized", false);
			if (count > 0 && a.has("bufferView")) {
				view(a.get("bufferView").getAsInt(), (int) num(a, "byteOffset", 0), type, count, w, norm, out, null);
			}
			JsonObject s = sub(a, "sparse");
			if (s != null) {
				int n = (int) num(s, "count", 0);
				JsonObject at = sub(s, "indices");
				JsonObject v = sub(s, "values");
				if (n > 0 && n <= count) {
					double[] d = new double[n];
					view(at.get("bufferView").getAsInt(), (int) num(at, "byteOffset", 0), (int) num(at, "componentType", 0), n, 1, false, d, null);
					int[] where = new int[n];
					for (int k = 0; k < n; k++) {
						where[k] = (int) d[k];
					}
					view(v.get("bufferView").getAsInt(), (int) num(v, "byteOffset", 0), type, n, w, norm, out, where);
				}
			}
			return out;
		}

		private float[] decimals(int i, int want) throws IOException {
			double[] d = accessor(i, want);
			float[] f = new float[d.length];
			for (int k = 0; k < f.length; k++) {
				f[k] = (float) d[k];
			}
			return f;
		}

		/** The picture of a texture, -1 = it has none that can be read. {@code use}: 0 as it is, 1 as light. */
		private int picture(JsonObject ref, int use, double cutoff) throws IOException {
			if (ref == null || !ref.has("index")) {
				return -1;
			}
			JsonObject tex = list(j, "textures").get(ref.get("index").getAsInt()).getAsJsonObject();
			if (!tex.has("source")) {
				m.note = "Some of its pictures are in a format the game can't read (use PNG or JPEG).";
				return -1;
			}
			String key = tex.get("source").getAsInt() + " " + use + " " + cutoff + " " + num(tex, "sampler", -1);
			Integer known = pictures.get(key);
			if (known != null) {
				return known;
			}
			JsonObject img = list(j, "images").get(tex.get("source").getAsInt()).getAsJsonObject();
			byte[] b;
			String uri = str(img, "uri", null);
			if (uri != null) {
				b = uri.startsWith("data:") ? data(uri) : beside(file, URLDecoder.decode(uri.replace("+", "%2B"), StandardCharsets.UTF_8));
			} else {
				JsonObject v = list(j, "bufferViews").get(img.get("bufferView").getAsInt()).getAsJsonObject();
				ByteBuffer all = buffer((int) num(v, "buffer", 0));
				b = new byte[(int) num(v, "byteLength", 0)];
				all.get((int) num(v, "byteOffset", 0), b);
			}
			BufferedImage i = image(b);
			if (i == null) {
				m.note = "Some of its pictures are in a format the game can't read (use PNG or JPEG).";
				pictures.put(key, -1);
				return -1;
			}
			Model.Picture p = new Model.Picture();
			p.image = use == 1 ? light(i) : cutoff == 0 ? closed(i) : cutoff > 0 ? cut(i, cutoff) : i;
			int filter = 0;
			if (tex.has("sampler")) {
				filter = (int) num(list(j, "samplers").get(tex.get("sampler").getAsInt()).getAsJsonObject(), "magFilter", 0);
			}
			p.pixels = filter == 9728 || filter == 0 && Math.max(i.getWidth(), i.getHeight()) <= 64;
			m.pictures.add(p);
			pictures.put(key, m.pictures.size() - 1);
			return m.pictures.size() - 1;
		}

		private void materials() throws IOException {
			for (JsonElement e : list(j, "materials")) {
				JsonObject o = e.getAsJsonObject();
				Model.Material a = new Model.Material();
				a.mode = switch (str(o, "alphaMode", "OPAQUE")) {
					case "BLEND" -> Model.BLEND;
					case "MASK" -> Model.MASK;
					default -> Model.OPAQUE;
				};
				a.cutoff = Math.max(0.004, num(o, "alphaCutoff", 0.5));
				double cut = a.mode == Model.BLEND ? -1 : a.mode == Model.MASK ? a.cutoff : 0;
				JsonObject pbr = sub(o, "pbrMetallicRoughness");
				JsonObject ref = sub(pbr, "baseColorTexture");
				JsonArray f = list(pbr, "baseColorFactor");
				JsonObject old = sub(o, "extensions", "KHR_materials_pbrSpecularGlossiness");
				if (ref == null && old != null) {
					ref = sub(old, "diffuseTexture");
					f = list(old, "diffuseFactor");
				}
				if (f.size() == 4) {
					a.color = color(f.get(0).getAsDouble(), f.get(1).getAsDouble(), f.get(2).getAsDouble(), a.mode == Model.OPAQUE ? 1 : f.get(3).getAsDouble());
				}
				a.picture = picture(ref, 0, cut);
				a.bright = sub(o, "extensions", "KHR_materials_unlit") != null;
				JsonArray g = list(o, "emissiveFactor");
				JsonObject strong = sub(o, "extensions", "KHR_materials_emissive_strength");
				double by = strong == null ? 1 : Math.max(0, num(strong, "emissiveStrength", 1));
				if (g.size() == 3) {
					int c = color(g.get(0).getAsDouble() * by, g.get(1).getAsDouble() * by, g.get(2).getAsDouble() * by, 1);
					if ((c & 0xFFFFFF) != 0) {
						a.glow = c;
						a.glowPicture = picture(sub(o, "emissiveTexture"), 1, -1);
						if (a.glowPicture < 0 && sub(o, "emissiveTexture") != null) {
							a.glow = 0;
						}
					}
				}
				m.materials.add(a);
			}
		}

		private void skins() throws IOException {
			for (JsonElement e : list(j, "skins")) {
				JsonObject o = e.getAsJsonObject();
				Model.Skin s = new Model.Skin();
				JsonArray l = list(o, "joints");
				s.joints = new int[l.size()];
				s.inverse = new Matrix4f[l.size()];
				float[] inv = o.has("inverseBindMatrices") ? decimals(o.get("inverseBindMatrices").getAsInt(), 16) : null;
				for (int i = 0; i < l.size(); i++) {
					s.joints[i] = l.get(i).getAsInt();
					m.nodes.get(s.joints[i]);
					s.inverse[i] = inv == null ? new Matrix4f() : new Matrix4f().set(inv, i * 16);
				}
				m.skins.add(s);
			}
		}

		/** The nodes of the scene that is shown. */
		private boolean[] shown() {
			boolean[] in = new boolean[m.nodes.size()];
			JsonArray scenes = list(j, "scenes");
			if (scenes.isEmpty()) {
				Arrays.fill(in, true);
				return in;
			}
			int which = (int) num(j, "scene", 0);
			List<Integer> todo = new ArrayList<>();
			list(scenes.get(which).getAsJsonObject(), "nodes").forEach(n -> todo.add(n.getAsInt()));
			while (!todo.isEmpty()) {
				int n = todo.remove(todo.size() - 1);
				if (!in[n]) {
					in[n] = true;
					list(list(j, "nodes").get(n).getAsJsonObject(), "children").forEach(c -> todo.add(c.getAsInt()));
				}
			}
			return in;
		}

		private void meshes() throws IOException {
			JsonArray nodes = list(j, "nodes");
			JsonArray meshes = list(j, "meshes");
			boolean[] shown = shown();
			Map<Integer, List<Model.Part>> made = new HashMap<>();
			for (int n = 0; n < nodes.size(); n++) {
				JsonObject o = nodes.get(n).getAsJsonObject();
				if (!shown[n] || !o.has("mesh")) {
					continue;
				}
				int id = o.get("mesh").getAsInt();
				JsonObject mesh = meshes.get(id).getAsJsonObject();
				List<Model.Part> l = made.get(id);
				if (l == null) {
					l = new ArrayList<>();
					for (JsonElement e : list(mesh, "primitives")) {
						Model.Part p = primitive(e.getAsJsonObject());
						if (p != null) {
							l.add(p);
						}
					}
					made.put(id, l);
				}
				JsonArray w = o.has("weights") ? list(o, "weights") : list(mesh, "weights");
				int shapes = 0;
				for (Model.Part a : l) {
					Model.Part p = new Model.Part();
					p.node = n;
					p.material = a.material;
					p.pos = a.pos;
					p.normal = a.normal;
					p.uv = a.uv;
					p.color = a.color;
					p.shape = a.shape;
					p.shapeNormal = a.shapeNormal;
					p.quads = a.quads;
					if (o.has("skin") && a.joint != null) {
						p.skin = o.get("skin").getAsInt();
						p.joint = a.joint;
						p.weight = a.weight;
						int most = m.skins.get(p.skin).joints.length;
						for (int k = 0; k < p.joint.length; k++) {
							if (p.joint[k] >= most) {
								if (p.weight[k] != 0) {
									throw new IOException(DAMAGED);
								}
								p.joint[k] = 0;
							}
						}
					}
					shapes = Math.max(shapes, p.shape == null ? 0 : p.shape.length);
					m.parts.add(p);
				}
				if (shapes > 0) {
					m.nodes.get(n).shapes = w.size() >= shapes ? floats(w) : new float[shapes];
				}
			}
		}

		private Model.Part primitive(JsonObject o) throws IOException {
			int mode = (int) num(o, "mode", 4);
			JsonObject at = sub(o, "attributes");
			if (mode < 4 || at == null || !at.has("POSITION")) {
				return null; // points and lines
			}
			JsonObject packed = sub(o, "extensions", "KHR_draco_mesh_compression");
			if (packed != null) {
				throw new IOException("It is packed with Draco: export it without compression");
			}
			Model.Part p = new Model.Part();
			p.pos = decimals(at.get("POSITION").getAsInt(), 3);
			int n = p.pos.length / 3;
			int[] tri;
			if (o.has("indices")) {
				double[] d = accessor(o.get("indices").getAsInt(), 1);
				tri = new int[d.length];
				for (int i = 0; i < tri.length; i++) {
					tri[i] = (int) d[i];
					if (tri[i] < 0 || tri[i] >= n) {
						throw new IOException(DAMAGED);
					}
				}
			} else {
				tri = new int[n];
				for (int i = 0; i < n; i++) {
					tri[i] = i;
				}
			}
			if (mode == 5 || mode == 6) {
				int[] all = new int[Math.max(0, tri.length - 2) * 3];
				for (int i = 0; i + 2 < tri.length; i++) {
					all[i * 3] = mode == 6 ? tri[0] : tri[i];
					all[i * 3 + 1] = mode == 6 ? tri[i + 1] : tri[i % 2 == 0 ? i + 1 : i + 2];
					all[i * 3 + 2] = mode == 6 ? tri[i + 2] : tri[i % 2 == 0 ? i + 2 : i + 1];
				}
				tri = all;
			}
			tri = Arrays.copyOf(tri, tri.length / 3 * 3);
			if (tri.length == 0) {
				return null;
			}
			p.normal = at.has("NORMAL") ? decimals(at.get("NORMAL").getAsInt(), 3) : flat(p.pos, tri);
			p.quads = Model.quads(tri);
			if (o.has("material")) {
				p.material = o.get("material").getAsInt();
			} else {
				p.material = plain();
			}
			JsonObject mat = o.has("material") ? list(j, "materials").get(p.material).getAsJsonObject() : new JsonObject();
			JsonObject ref = sub(mat, "pbrMetallicRoughness", "baseColorTexture");
			ref = ref == null ? sub(mat, "extensions", "KHR_materials_pbrSpecularGlossiness", "diffuseTexture") : ref;
			ref = ref == null ? sub(mat, "emissiveTexture") : ref;
			JsonObject move = sub(ref, "extensions", "KHR_texture_transform");
			int set = ref == null ? 0 : (int) num(move == null ? ref : move, "texCoord", num(ref, "texCoord", 0));
			p.uv = at.has("TEXCOORD_" + set) ? decimals(at.get("TEXCOORD_" + set).getAsInt(), 2) : new float[n * 2];
			if (move != null) {
				JsonArray off = list(move, "offset");
				JsonArray sc = list(move, "scale");
				double r = num(move, "rotation", 0);
				double sx = sc.size() == 2 ? sc.get(0).getAsDouble() : 1;
				double sy = sc.size() == 2 ? sc.get(1).getAsDouble() : 1;
				double ox = off.size() == 2 ? off.get(0).getAsDouble() : 0;
				double oy = off.size() == 2 ? off.get(1).getAsDouble() : 0;
				for (int i = 0; i < p.uv.length; i += 2) {
					double u = p.uv[i] * sx;
					double v = p.uv[i + 1] * sy;
					p.uv[i] = (float) (u * Math.cos(r) + v * Math.sin(r) + ox);
					p.uv[i + 1] = (float) (-u * Math.sin(r) + v * Math.cos(r) + oy);
				}
			}
			if (at.has("COLOR_0")) {
				double[] c = accessor(at.get("COLOR_0").getAsInt(), 0);
				int w = c.length / Math.max(1, n);
				if (w == 3 || w == 4) {
					boolean open = m.materials.get(p.material).mode == Model.BLEND;
					p.color = new int[n];
					for (int i = 0; i < n; i++) {
						p.color[i] = color(c[i * w], c[i * w + 1], c[i * w + 2], open && w == 4 ? c[i * w + 3] : 1);
					}
				}
			}
			if (at.has("JOINTS_0") && at.has("WEIGHTS_0")) {
				double[] a = accessor(at.get("JOINTS_0").getAsInt(), 4);
				p.weight = decimals(at.get("WEIGHTS_0").getAsInt(), 4);
				p.joint = new int[a.length];
				for (int i = 0; i < a.length; i++) {
					p.joint[i] = (int) a[i];
				}
				for (int i = 0; i + 3 < p.weight.length; i += 4) {
					float sum = p.weight[i] + p.weight[i + 1] + p.weight[i + 2] + p.weight[i + 3];
					for (int k = 0; k < 4; k++) {
						p.weight[i + k] = sum > 1e-6 ? p.weight[i + k] / sum : k == 0 ? 1 : 0;
					}
				}
				if (p.joint.length < n * 4 || p.weight.length < n * 4) {
					throw new IOException(DAMAGED);
				}
			}
			JsonArray targets = list(o, "targets");
			if (!targets.isEmpty()) {
				p.shape = new float[targets.size()][];
				p.shapeNormal = new float[targets.size()][];
				for (int i = 0; i < p.shape.length; i++) {
					JsonObject t = targets.get(i).getAsJsonObject();
					p.shape[i] = t.has("POSITION") ? decimals(t.get("POSITION").getAsInt(), 3) : new float[0];
					p.shapeNormal[i] = t.has("NORMAL") ? decimals(t.get("NORMAL").getAsInt(), 3) : null;
				}
			}
			if (p.normal.length < n * 3 || p.uv.length < n * 2) {
				throw new IOException(DAMAGED);
			}
			return p;
		}

		private int plain = -1;

		private int plain() {
			if (plain < 0) {
				plain = m.materials.size();
				m.materials.add(new Model.Material());
			}
			return plain;
		}

		private void clips() throws IOException {
			for (JsonElement e : list(j, "animations")) {
				JsonObject o = e.getAsJsonObject();
				Model.Clip c = new Model.Clip();
				c.name = str(o, "name", "");
				JsonArray samplers = list(o, "samplers");
				double first = Double.MAX_VALUE;
				for (JsonElement x : list(o, "channels")) {
					JsonObject target = sub(x.getAsJsonObject(), "target");
					if (target == null || !target.has("node")) {
						continue;
					}
					Model.Channel ch = new Model.Channel();
					ch.node = target.get("node").getAsInt();
					Model.Node n = m.nodes.get(ch.node);
					switch (str(target, "path", "")) {
						case "translation" -> {
							ch.what = Model.MOVE;
							ch.size = 3;
						}
						case "rotation" -> {
							ch.what = Model.TURN;
							ch.size = 4;
						}
						case "scale" -> {
							ch.what = Model.SIZE;
							ch.size = 3;
						}
						case "weights" -> {
							ch.what = Model.SHAPES;
							ch.size = n.shapes == null ? 0 : n.shapes.length;
						}
						default -> {
						}
					}
					if (ch.size == 0) {
						continue;
					}
					JsonObject s = samplers.get(x.getAsJsonObject().get("sampler").getAsInt()).getAsJsonObject();
					ch.times = decimals(s.get("input").getAsInt(), 1);
					ch.values = decimals(s.get("output").getAsInt(), 0);
					ch.way = switch (str(s, "interpolation", "LINEAR")) {
						case "STEP" -> Model.STEP;
						case "CUBICSPLINE" -> Model.CUBIC;
						default -> Model.LINEAR;
					};
					if (ch.times.length == 0) {
						continue;
					}
					if (ch.values.length < (long) ch.times.length * ch.size * (ch.way == Model.CUBIC ? 3 : 1)) {
						throw new IOException(DAMAGED);
					}
					first = Math.min(first, ch.times[0]);
					c.length = Math.max(c.length, ch.times[ch.times.length - 1]);
					c.channels.add(ch);
				}
				if (c.channels.isEmpty()) {
					continue;
				}
				if (first > 0) { // (exported from the middle of a timeline)
					java.util.Set<float[]> done = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
					for (Model.Channel ch : c.channels) {
						if (done.add(ch.times)) {
							for (int i = 0; i < ch.times.length; i++) {
								ch.times[i] -= (float) first;
							}
						}
					}
					c.length -= first;
				}
				m.clips.add(c);
			}
		}
	}

	private static BufferedImage each(BufferedImage in, java.util.function.IntUnaryOperator f) {
		BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
		int[] row = new int[in.getWidth()];
		for (int y = 0; y < in.getHeight(); y++) {
			in.getRGB(0, y, row.length, 1, row, 0, row.length);
			for (int x = 0; x < row.length; x++) {
				row[x] = f.applyAsInt(row[x]);
			}
			out.setRGB(0, y, row.length, 1, row, 0, row.length);
		}
		return out;
	}

	private static BufferedImage closed(BufferedImage in) {
		return each(in, p -> p | 0xFF000000);
	}

	private static BufferedImage cut(BufferedImage in, double at) {
		int from = (int) Math.round(at * 255);
		return each(in, p -> p >>> 24 >= from ? p | 0xFF000000 : p & 0xFFFFFF);
	}

	/** Black is nothing, everything else is laid over as light. */
	private static BufferedImage light(BufferedImage in) {
		return each(in, p -> {
			int r = p >> 16 & 255;
			int g = p >> 8 & 255;
			int b = p & 255;
			int a = Math.max(r, Math.max(g, b));
			return a == 0 ? 0 : a << 24 | r * 255 / a << 16 | g * 255 / a << 8 | b * 255 / a;
		});
	}

	// ---- Blockbench ----

	private static final class Blockbench {
		private final Model m = new Model();
		private final Map<String, Integer> bones = new HashMap<>();
		private final Map<String, JsonObject> elements = new LinkedHashMap<>();
		private final Map<String, JsonObject> groups = new HashMap<>();
		private final Map<Long, Faces> faces = new LinkedHashMap<>();
		private final List<double[]> uvs = new ArrayList<>();
		private double[] plainUv;
		private boolean old;

		Model read(Path file) throws IOException {
			JsonObject j = JsonParser.parseString(new String(bytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject meta = sub(j, "meta");
			String v = str(meta == null ? new JsonObject() : meta, "format_version", "4");
			old = Double.parseDouble(v.replaceAll("^(\\d+).*", "$1")) < 5;
			String format = str(meta == null ? new JsonObject() : meta, "model_format", "free");
			JsonObject res = sub(j, "resolution");
			plainUv = new double[] {res == null ? 16 : num(res, "width", 16), res == null ? 16 : num(res, "height", 16), 1};
			boolean own = !format.startsWith("bedrock") && !format.equals("modded_entity") && !format.equals("skin");
			for (JsonElement e : list(j, "textures")) {
				texture(file, e.getAsJsonObject(), own);
			}
			Model.Material none = new Model.Material();
			m.materials.add(none);
			uvs.add(plainUv);
			list(j, "elements").forEach(e -> elements.put(str(e.getAsJsonObject(), "uuid", ""), e.getAsJsonObject()));
			list(j, "groups").forEach(e -> groups.put(str(e.getAsJsonObject(), "uuid", ""), e.getAsJsonObject()));
			// everything hangs on one bone: 16 pixels are a block, and its front (-z) becomes ours
			Model.Node root = new Model.Node();
			root.s.set(1 / 16f);
			root.q.rotationY((float) Math.PI);
			root.euler = new double[3];
			m.nodes.add(root);
			walk(list(j, "outliner"), 0, new double[3], 0);
			for (var e : faces.entrySet()) {
				m.parts.add(e.getValue().part((int) (e.getKey() >> 32), (int) (long) e.getKey()));
			}
			for (JsonElement e : list(j, "animations")) {
				clip(e.getAsJsonObject());
			}
			return m;
		}

		private void texture(Path file, JsonObject t, boolean own) throws IOException {
			String src = str(t, "source", "");
			BufferedImage i = null;
			if (src.startsWith("data:")) {
				i = image(data(src));
			} else {
				String name = str(t, "relative_path", str(t, "name", ""));
				try {
					i = name.isEmpty() ? null : image(beside(file, name));
				} catch (IOException e) {
					m.note = "Its picture \"" + str(t, "name", "") + "\" isn't in the file.";
				}
			}
			Model.Material a = new Model.Material();
			double[] uv = plainUv;
			if (own && num(t, "uv_width", 0) > 0 && num(t, "uv_height", 0) > 0) {
				uv = new double[] {num(t, "uv_width", 16), num(t, "uv_height", 16), 1};
			}
			if (i != null) {
				// pictures one below the other are frames: the first one is shown
				double shape = uv[1] / uv[0] * i.getWidth();
				int frames = shape >= 1 && i.getHeight() > shape * 1.5 ? (int) Math.round(i.getHeight() / shape) : 1;
				uv = new double[] {uv[0], uv[1], frames};
				boolean[] soft = new boolean[1];
				each(i, p -> {
					soft[0] |= p >>> 24 > 12 && p >>> 24 < 243;
					return p;
				});
				a.mode = soft[0] ? Model.BLEND : Model.MASK;
				Model.Picture p = new Model.Picture();
				p.image = i;
				p.pixels = true;
				a.picture = m.pictures.size();
				m.pictures.add(p);
			}
			String look = str(t, "render_mode", "default");
			a.bright = look.equals("emissive") || look.equals("additive");
			m.materials.add(a);
			uvs.add(uv);
		}

		private void walk(JsonArray l, int up, double[] pivot, int deep) {
			if (deep > 200) {
				throw new IllegalArgumentException(DAMAGED);
			}
			for (JsonElement e : l) {
				if (e.isJsonPrimitive()) {
					JsonObject o = elements.get(e.getAsString());
					if (o != null && yes(o, "visibility", true)) {
						element(o, up, pivot);
					}
					continue;
				}
				JsonObject g = e.getAsJsonObject();
				JsonObject o = groups.getOrDefault(str(g, "uuid", ""), g);
				if (!yes(o, "visibility", true)) {
					continue;
				}
				double[] at = three(o, "origin");
				double[] r = three(o, "rotation");
				Model.Node n = new Model.Node();
				n.name = str(o, "name", "");
				n.parent = up;
				n.t.set(at[0] - pivot[0], at[1] - pivot[1], at[2] - pivot[2]);
				n.euler = r;
				Model.turn(n.q, r[0], r[1], r[2]);
				m.nodes.add(n);
				int id = m.nodes.size() - 1;
				bones.put(str(o, "uuid", ""), id);
				bones.putIfAbsent(n.name, id);
				walk(list(g, "children"), id, at, deep + 1);
			}
		}

		private Faces faces(int bone, JsonElement texture) {
			int t = texture == null || !texture.isJsonPrimitive() || !texture.getAsJsonPrimitive().isNumber() ? -1 : texture.getAsInt();
			int mat = t < 0 || t >= m.materials.size() - 1 ? m.materials.size() - 1 : t;
			return faces.computeIfAbsent((long) bone << 32 | mat, k -> new Faces());
		}

		private double[] size(JsonElement texture) {
			int t = texture == null || !texture.isJsonPrimitive() || !texture.getAsJsonPrimitive().isNumber() ? -1 : texture.getAsInt();
			return uvs.get(t < 0 || t >= uvs.size() - 1 ? uvs.size() - 1 : t);
		}

		private void element(JsonObject o, int bone, double[] pivot) {
			String type = str(o, "type", "cube");
			if (!type.equals("cube") && !type.equals("mesh")) {
				return;
			}
			double[] at = three(o, "origin");
			double[] r = three(o, "rotation");
			Quaternionf q = Model.turn(new Quaternionf(), r[0], r[1], r[2]);
			Vector3f off = new Vector3f((float) (at[0] - pivot[0]), (float) (at[1] - pivot[1]), (float) (at[2] - pivot[2]));
			JsonObject f = sub(o, "faces");
			if (f == null) {
				return;
			}
			if (type.equals("mesh")) {
				mesh(o, f, bone, q, off);
				return;
			}
			double[] a = three(o, "from");
			double[] b = three(o, "to");
			double more = num(o, "inflate", 0);
			for (int k = 0; k < 3; k++) {
				a[k] -= more + at[k];
				b[k] += more - at[k];
			}
			for (var e : f.entrySet()) {
				JsonObject face = e.getValue().getAsJsonObject();
				JsonElement tex = face.get("texture");
				if (tex != null && tex.isJsonNull() || !yes(face, "enabled", true)) {
					continue;
				}
				// top left, top right, bottom right, bottom left, seen from outside
				double[][] c;
				double[] n;
				switch (e.getKey()) {
					case "north" -> {
						c = new double[][] {{b[0], b[1], a[2]}, {a[0], b[1], a[2]}, {a[0], a[1], a[2]}, {b[0], a[1], a[2]}};
						n = new double[] {0, 0, -1};
					}
					case "south" -> {
						c = new double[][] {{a[0], b[1], b[2]}, {b[0], b[1], b[2]}, {b[0], a[1], b[2]}, {a[0], a[1], b[2]}};
						n = new double[] {0, 0, 1};
					}
					case "west" -> {
						c = new double[][] {{a[0], b[1], a[2]}, {a[0], b[1], b[2]}, {a[0], a[1], b[2]}, {a[0], a[1], a[2]}};
						n = new double[] {-1, 0, 0};
					}
					case "east" -> {
						c = new double[][] {{b[0], b[1], b[2]}, {b[0], b[1], a[2]}, {b[0], a[1], a[2]}, {b[0], a[1], b[2]}};
						n = new double[] {1, 0, 0};
					}
					case "up" -> {
						c = new double[][] {{a[0], b[1], a[2]}, {b[0], b[1], a[2]}, {b[0], b[1], b[2]}, {a[0], b[1], b[2]}};
						n = new double[] {0, 1, 0};
					}
					case "down" -> {
						c = new double[][] {{a[0], a[1], b[2]}, {b[0], a[1], b[2]}, {b[0], a[1], a[2]}, {a[0], a[1], a[2]}};
						n = new double[] {0, -1, 0};
					}
					default -> {
						continue;
					}
				}
				JsonArray uv = list(face, "uv");
				double[] s = size(tex);
				double[] w = new double[4];
				for (int k = 0; k < 4; k++) {
					w[k] = uv.size() == 4 ? uv.get(k).getAsDouble() : k < 2 ? 0 : 16;
				}
				double[][] t = {{w[0], w[1]}, {w[2], w[1]}, {w[2], w[3]}, {w[0], w[3]}};
				int turn = (int) Math.round(num(face, "rotation", 0) / 90) & 3;
				Faces to = faces(bone, tex);
				Vector3f nv = q.transform(new Vector3f((float) n[0], (float) n[1], (float) n[2]));
				int[] id = new int[4];
				for (int k = 0; k < 4; k++) {
					Vector3f p = q.transform(new Vector3f((float) c[k][0], (float) c[k][1], (float) c[k][2])).add(off);
					double[] x = t[k - turn & 3];
					id[k] = to.corner(p.x, p.y, p.z, nv.x, nv.y, nv.z, x[0] / s[0], x[1] / s[1] / s[2]);
				}
				to.face(id[0], id[3], id[2], id[1]);
			}
		}

		private void mesh(JsonObject o, JsonObject faces, int bone, Quaternionf q, Vector3f off) {
			JsonObject points = sub(o, "vertices");
			Map<String, Vector3f> at = new HashMap<>();
			for (var e : points.entrySet()) {
				JsonArray a = e.getValue().getAsJsonArray();
				at.put(e.getKey(), q.transform(new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat())).add(off));
			}
			for (var e : faces.entrySet()) {
				JsonObject f = e.getValue().getAsJsonObject();
				List<String> v = new ArrayList<>();
				list(f, "vertices").forEach(x -> v.add(x.getAsString()));
				if (v.size() < 3 || v.size() > 4) {
					continue;
				}
				List<String> l = v;
				if (v.size() == 4) {
					if (across(at.get(v.get(1)), at.get(v.get(2)), at.get(v.get(0)), at.get(v.get(3)))) {
						l = List.of(v.get(2), v.get(0), v.get(1), v.get(3));
					} else if (across(at.get(v.get(0)), at.get(v.get(1)), at.get(v.get(2)), at.get(v.get(3)))) {
						l = List.of(v.get(0), v.get(2), v.get(1), v.get(3));
					}
				}
				Vector3f a = at.get(l.get(0));
				Vector3f n = new Vector3f(at.get(l.get(1))).sub(a).cross(new Vector3f(at.get(l.get(2))).sub(a));
				if (n.lengthSquared() > 1e-12) {
					n.normalize();
				}
				JsonElement tex = f.get("texture");
				Faces to = faces(bone, tex);
				double[] s = size(tex);
				JsonObject uv = sub(f, "uv");
				int[] id = new int[4];
				for (int k = 0; k < 4; k++) {
					String name = l.get(Math.min(k, l.size() - 1));
					Vector3f p = at.get(name);
					JsonArray t = list(uv, name);
					id[k] = to.corner(p.x, p.y, p.z, n.x, n.y, n.z, t.size() < 2 ? 0 : t.get(0).getAsDouble() / s[0], t.size() < 2 ? 0 : t.get(1).getAsDouble() / s[1] / s[2]);
				}
				to.face(id[0], id[1], id[2], id[3]);
			}
		}

		/** {@code d} is on the other side of the line a-b than {@code c}. */
		private static boolean across(Vector3f a, Vector3f b, Vector3f c, Vector3f d) {
			Vector3f ab = new Vector3f(b).sub(a);
			float k = ab.lengthSquared() < 1e-12f ? 0 : new Vector3f(c).sub(a).dot(ab) / ab.lengthSquared();
			Vector3f n = new Vector3f(ab).mul(k).add(a).sub(c);
			return n.dot(new Vector3f(d).sub(b)) > 0;
		}

		private void clip(JsonObject o) {
			Model.Clip c = new Model.Clip();
			c.name = str(o, "name", "").replaceFirst("^animation\\.(?:[^.]+\\.)*", "");
			c.length = Math.max(0, num(o, "length", 0));
			JsonObject all = sub(o, "animators");
			for (var e : all == null ? new JsonObject().entrySet() : all.entrySet()) {
				if (!e.getValue().isJsonObject()) {
					continue;
				}
				JsonObject a = e.getValue().getAsJsonObject();
				Integer bone = bones.getOrDefault(e.getKey(), bones.get(str(a, "name", "")));
				if (bone == null) {
					continue;
				}
				for (String what : new String[] {"rotation", "position", "scale"}) {
					List<Model.Key> keys = new ArrayList<>();
					for (JsonElement k : list(a, "keyframes")) {
						if (str(k.getAsJsonObject(), "channel", "").equals(what)) {
							keys.add(key(k.getAsJsonObject(), what));
						}
					}
					if (keys.isEmpty()) {
						continue;
					}
					keys.sort(Comparator.comparingDouble(k -> k.time));
					Model.Channel ch = new Model.Channel();
					ch.node = bone;
					ch.what = what.equals("rotation") ? Model.ADD_TURN : what.equals("position") ? Model.ADD_MOVE : Model.BY_SIZE;
					ch.way = Model.KEYS;
					ch.keys = keys;
					c.length = Math.max(c.length, keys.get(keys.size() - 1).time);
					c.channels.add(ch);
				}
			}
			if (!c.channels.isEmpty()) {
				m.clips.add(c);
			}
		}

		private Model.Key key(JsonObject k, String what) {
			Model.Key n = new Model.Key();
			n.time = num(k, "time", 0);
			n.way = str(k, "interpolation", "linear");
			// up to version 4 files keep x (and y when turning) the other way round
			boolean[] flip = {old && !what.equals("scale"), old && what.equals("rotation"), false};
			JsonArray l = list(k, "data_points");
			n.pre = point(l.isEmpty() ? new JsonObject() : l.get(0).getAsJsonObject(), flip, what);
			n.post = l.size() < 2 ? n.pre : point(l.get(1).getAsJsonObject(), flip, what);
			double[][] to = {n.leftTime, n.leftValue, n.rightTime, n.rightValue};
			String[] names = {"bezier_left_time", "bezier_left_value", "bezier_right_time", "bezier_right_value"};
			for (int i = 0; i < 4; i++) {
				JsonArray a = list(k, names[i]);
				for (int d = 0; d < 3; d++) {
					to[i][d] = a.size() == 3 ? a.get(d).getAsDouble() * (i % 2 == 1 && flip[d] ? -1 : 1) : i == 0 ? -0.1 : i == 2 ? 0.1 : 0;
				}
			}
			return n;
		}

		private static Molang[] point(JsonObject p, boolean[] flip, String what) {
			Molang[] out = new Molang[3];
			for (int i = 0; i < 3; i++) {
				String s = str(p, i == 0 ? "x" : i == 1 ? "y" : "z", what.equals("scale") ? "1" : "0");
				Molang a = Molang.of(s);
				out[i] = flip[i] ? t -> -a.at(t) : a;
			}
			return out;
		}
	}

	// ---- OBJ ----

	private static final class Obj {
		private final Model m = new Model();
		private final Map<String, Integer> materials = new HashMap<>();
		private final Map<Integer, Faces> faces = new LinkedHashMap<>();
		private double[] v = new double[3000];
		private double[] vt = new double[2000];
		private double[] vn = new double[3000];
		private int nv;
		private int nt;
		private int nn;

		Model read(Path file) throws IOException {
			m.nodes.add(new Model.Node());
			m.materials.add(new Model.Material());
			int mat = 0;
			for (String line : new String(bytes(file), StandardCharsets.UTF_8).replace("\\\n", " ").split("\n")) {
				String s = line.trim();
				if (s.isEmpty() || s.charAt(0) == '#') {
					continue;
				}
				String[] w = s.split("\\s+");
				switch (w[0]) {
					case "v" -> {
						v = room(v, nv);
						nv = put(v, nv, w, 3);
					}
					case "vt" -> {
						vt = room(vt, nt);
						nt = put(vt, nt, w, 2);
					}
					case "vn" -> {
						vn = room(vn, nn);
						nn = put(vn, nn, w, 3);
					}
					case "mtllib" -> library(file, s.substring(6).trim());
					case "usemtl" -> mat = materials.getOrDefault(s.substring(6).trim(), 0);
					case "f" -> face(w, mat);
					default -> {
					}
				}
			}
			faces.forEach((k, f) -> m.parts.add(f.part(0, k)));
			return m;
		}

		private static double[] room(double[] a, int n) {
			return n + 3 > a.length ? Arrays.copyOf(a, a.length * 2) : a;
		}

		private static int put(double[] a, int n, String[] w, int many) {
			for (int k = 0; k < many; k++) {
				a[n + k] = k + 1 < w.length ? Double.parseDouble(w[k + 1]) : 0;
			}
			return n + many;
		}

		private void face(String[] w, int mat) {
			int n = w.length - 1;
			if (n < 3) {
				return;
			}
			double[][] p = new double[n][8];
			boolean lit = true;
			for (int i = 0; i < n; i++) {
				String[] q = w[i + 1].split("/", -1);
				int a = index(q[0], nv / 3);
				System.arraycopy(v, a * 3, p[i], 0, 3);
				if (q.length > 1 && !q[1].isEmpty()) {
					int b = index(q[1], nt / 2);
					p[i][6] = vt[b * 2];
					p[i][7] = 1 - vt[b * 2 + 1];
				}
				if (q.length > 2 && !q[2].isEmpty()) {
					System.arraycopy(vn, index(q[2], nn / 3) * 3, p[i], 3, 3);
				} else {
					lit = false;
				}
			}
			if (!lit) {
				Vector3f a = new Vector3f((float) (p[1][0] - p[0][0]), (float) (p[1][1] - p[0][1]), (float) (p[1][2] - p[0][2]));
				Vector3f b = new Vector3f((float) (p[2][0] - p[0][0]), (float) (p[2][1] - p[0][1]), (float) (p[2][2] - p[0][2]));
				a.cross(b);
				if (a.lengthSquared() > 0) {
					a.normalize();
				}
				for (double[] c : p) {
					c[3] = a.x;
					c[4] = a.y;
					c[5] = a.z;
				}
			}
			Faces to = faces.computeIfAbsent(mat, k -> new Faces());
			int[] id = new int[n];
			for (int i = 0; i < n; i++) {
				id[i] = to.corner(p[i][0], p[i][1], p[i][2], p[i][3], p[i][4], p[i][5], p[i][6], p[i][7]);
			}
			for (int i = 1; i + 1 < n; i += 2) {
				to.face(id[0], id[i], id[i + 1], id[Math.min(i + 2, n - 1)]);
			}
		}

		private static int index(String s, int n) {
			int i = Integer.parseInt(s);
			i = i < 0 ? n + i : i - 1;
			if (i < 0 || i >= n) {
				throw new IllegalArgumentException(DAMAGED);
			}
			return i;
		}

		private void library(Path file, String name) {
			String text;
			try {
				text = new String(beside(file, name), StandardCharsets.UTF_8);
			} catch (IOException e) {
				m.note = "\"" + name + "\" is missing beside it, so it has no colors.";
				return;
			}
			Model.Material a = null;
			double alpha = 1;
			for (String line : text.split("\n")) {
				String s = line.trim();
				String[] w = s.split("\\s+");
				if (w[0].equals("newmtl")) {
					a = new Model.Material();
					alpha = 1;
					materials.put(s.substring(6).trim(), m.materials.size());
					m.materials.add(a);
				} else if (a != null && w[0].equals("Kd") && w.length > 3) {
					int c = 0xFF;
					for (int k = 1; k < 4; k++) {
						c = c << 8 | (int) Math.round(Math.max(0, Math.min(1, Double.parseDouble(w[k]))) * 255);
					}
					a.color = a.picture >= 0 ? a.color : c;
				} else if (a != null && (w[0].equals("d") || w[0].equals("Tr")) && w.length > 1) {
					double d = Double.parseDouble(w[w.length - 1]);
					alpha = w[0].equals("d") ? d : 1 - d;
					if (alpha < 0.99 && alpha > 0) {
						a.mode = Model.BLEND;
						a.color = (int) Math.round(alpha * 255) << 24 | a.color & 0xFFFFFF;
					}
				} else if (a != null && w[0].equals("map_Kd")) {
					String f = s.substring(6).trim();
					try {
						BufferedImage i = image(beside(file, f.contains("-") && w.length > 2 ? w[w.length - 1] : f));
						if (i != null) {
							Model.Picture p = new Model.Picture();
							p.pixels = Math.max(i.getWidth(), i.getHeight()) <= 128;
							p.image = a.mode == Model.BLEND ? i : cut(i, 0.5);
							a.mode = a.mode == Model.BLEND ? a.mode : Model.MASK;
							a.picture = m.pictures.size();
							a.color |= 0xFFFFFF;
							m.pictures.add(p);
						}
					} catch (IOException e) {
						m.note = "A picture is missing beside it.";
					}
				}
			}
		}
	}
}

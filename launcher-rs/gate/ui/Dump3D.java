import com.google.gson.*;
import java.io.File;
import java.nio.file.Files;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.*;
import javafx.scene.image.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.scene.transform.*;
import javafx.geometry.Point3D;

/**
 * 3D engine gate, Java side: builds the scenes of corpus/scene3d.json with the real JavaFX 3D classes and writes one
 * PNG per scene (SubScene snapshot). velo-ui's examples/scene3d_gate.rs builds the same scenes.
 * usage: Dump3D <corpus.json> <out dir>
 */
public class Dump3D {
	static PerspectiveCamera mainCamera;

	public static void main(String[] args) {
		Platform.startup(() -> {
			try {
				run(args[0], args[1]);
			} catch (Throwable t) {
				t.printStackTrace();
			}
			System.out.flush();
			Runtime.getRuntime().halt(0);
		});
	}

	static void writeRaw(WritableImage img, File f) throws Exception {
		int w = (int) img.getWidth(), h = (int) img.getHeight();
		int[] px = new int[w * h];
		img.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbPreInstance(), px, 0, w);
		try (var o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(f)))) {
			for (int p : px) {
				o.writeInt(p);
			}
		}
	}

	static SubScene build3(JsonObject s, double w, double h) {
		mainCamera = null;
		Group root = new Group();
		for (JsonElement c : s.getAsJsonArray("nodes")) {
			root.getChildren().add(build(c.getAsJsonObject()));
		}
		SubScene sub = new SubScene(root, w, h, true, s.has("aa") && !s.get("aa").getAsBoolean() ? SceneAntialiasing.DISABLED : SceneAntialiasing.BALANCED);
		sub.setFill(s.has("fill") ? Color.web(s.get("fill").getAsString()) : Color.TRANSPARENT);
		sub.setCamera(mainCamera);
		return sub;
	}

	static void run(String corpus, String out) throws Exception {
		JsonObject all = JsonParser.parseString(Files.readString(java.nio.file.Path.of(corpus))).getAsJsonObject();
		new File(out).mkdirs();
		for (JsonElement e : all.getAsJsonArray("scenes")) {
			JsonObject s = e.getAsJsonObject();
			String name = s.get("name").getAsString();
			double w = s.get("w").getAsDouble(), h = s.get("h").getAsDouble();
			mainCamera = null;
			Group root = new Group();
			for (JsonElement c : s.getAsJsonArray("nodes")) {
				root.getChildren().add(build(c.getAsJsonObject()));
			}
			SubScene sub = new SubScene(root, w, h, true, s.has("aa") && !s.get("aa").getAsBoolean() ? SceneAntialiasing.DISABLED : SceneAntialiasing.BALANCED);
			sub.setFill(s.has("fill") ? Color.web(s.get("fill").getAsString()) : Color.TRANSPARENT);
			sub.setCamera(mainCamera);
			Scene holder = new Scene(new Group(sub), w, h, Color.TRANSPARENT);
			SnapshotParameters params = new SnapshotParameters();
			params.setFill(Color.TRANSPARENT);
			WritableImage img = sub.snapshot(params, null);
			javax.imageio.ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", new File(out, name + ".png"));
			// the premultiplied pixels as the pipeline holds them: PNG readback un-premultiplies, and self-lit or
			// translucent 3D has colour above alpha, which a PNG cannot carry
			writeRaw(img, new File(out, name + ".raw"));
			// and on screen: the same SubScene composited by the scene graph over an opaque background
			Scene over = new Scene(new Group(new javafx.scene.shape.Rectangle(w, h, Color.web("#102030")), build3(s, w, h)), w, h, Color.BLACK);
			writeRaw(over.snapshot(null), new File(out, name + "_over.raw"));
		}
	}

	static double num(JsonObject o, String k, double d) {
		return o.has(k) ? o.get(k).getAsDouble() : d;
	}

	static double[] vec(JsonElement e) {
		JsonArray a = e.getAsJsonArray();
		double[] r = new double[a.size()];
		for (int i = 0; i < r.length; i++) {
			r[i] = a.get(i).getAsDouble();
		}
		return r;
	}

	static Point3D axis(String a) {
		return switch (a) {
			case "x" -> Rotate.X_AXIS;
			case "y" -> Rotate.Y_AXIS;
			default -> Rotate.Z_AXIS;
		};
	}

	static Image texture(String spec) {
		// checker:size:cell:#c1:#c2 | stripes:size:cell:#c1:#c2 (c2 may carry alpha)
		String[] p = spec.split(":");
		int size = Integer.parseInt(p[1]);
		int cell = Integer.parseInt(p[2]);
		Color a = Color.web(p[3]);
		Color b = Color.web(p[4]);
		WritableImage img = new WritableImage(size, size);
		PixelWriter w = img.getPixelWriter();
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				boolean first = p[0].equals("checker") ? ((x / cell + y / cell) % 2 == 0) : (x / cell) % 2 == 0;
				// a little gradient so filtering and orientation show
				Color c = first ? a : b;
				w.setColor(x, y, c);
			}
		}
		return img;
	}

	static PhongMaterial material(JsonObject m) {
		PhongMaterial pm = new PhongMaterial();
		if (m.has("diffuse")) {
			pm.setDiffuseColor(Color.web(m.get("diffuse").getAsString()));
		}
		if (m.has("map")) {
			pm.setDiffuseMap(texture(m.get("map").getAsString()));
		}
		if (m.has("spec")) {
			pm.setSpecularColor(Color.web(m.get("spec").getAsString()));
		}
		if (m.has("power")) {
			pm.setSpecularPower(m.get("power").getAsDouble());
		}
		if (m.has("illum")) {
			pm.setSelfIlluminationMap(texture(m.get("illum").getAsString()));
		}
		return pm;
	}

	static Node build(JsonObject o) {
		String t = o.get("t").getAsString();
		Node n;
		switch (t) {
			case "box" -> {
				Box b = new Box(num(o, "w", 1), num(o, "h", 1), num(o, "d", 1));
				b.setMaterial(material(o.getAsJsonObject("mat")));
				n = b;
			}
			case "sphere" -> {
				Sphere s = new Sphere(num(o, "r", 1));
				s.setMaterial(material(o.getAsJsonObject("mat")));
				n = s;
			}
			case "mesh" -> {
				TriangleMesh mesh = new TriangleMesh();
				for (double v : vec(o.get("points"))) {
					mesh.getPoints().addAll((float) v);
				}
				for (double v : vec(o.get("tex"))) {
					mesh.getTexCoords().addAll((float) v);
				}
				for (double v : vec(o.get("faces"))) {
					mesh.getFaces().addAll((int) v);
				}
				if (o.has("smooth")) {
					for (double v : vec(o.get("smooth"))) {
						mesh.getFaceSmoothingGroups().addAll((int) v);
					}
				}
				MeshView mv = new MeshView(mesh);
				mv.setMaterial(material(o.getAsJsonObject("mat")));
				String cull = o.has("cull") ? o.get("cull").getAsString() : "back";
				mv.setCullFace(switch (cull) { case "none" -> CullFace.NONE; case "front" -> CullFace.FRONT; default -> CullFace.BACK; });
				n = mv;
			}
			case "ambient" -> n = new AmbientLight(Color.web(o.get("color").getAsString()));
			case "point" -> n = new PointLight(Color.web(o.get("color").getAsString()));
			case "camera" -> {
				PerspectiveCamera c = new PerspectiveCamera(true);
				c.setFieldOfView(num(o, "fov", 30));
				c.setNearClip(num(o, "near", 0.1));
				c.setFarClip(num(o, "far", 1000));
				if (mainCamera == null) {
					mainCamera = c;
				}
				n = c;
			}
			default -> {
				Group g = new Group();
				if (o.has("children")) {
					for (JsonElement c : o.getAsJsonArray("children")) {
						g.getChildren().add(build(c.getAsJsonObject()));
					}
				}
				n = g;
			}
		}
		if (o.has("translate")) {
			double[] v = vec(o.get("translate"));
			n.setTranslateX(v[0]);
			n.setTranslateY(v[1]);
			n.setTranslateZ(v[2]);
		}
		if (o.has("rotate")) {
			n.setRotate(o.get("rotate").getAsDouble());
			if (o.has("axis")) {
				n.setRotationAxis(axis(o.get("axis").getAsString()));
			}
		}
		if (o.has("scale")) {
			double[] v = vec(o.get("scale"));
			n.setScaleX(v[0]);
			n.setScaleY(v[1]);
			n.setScaleZ(v[2]);
		}
		if (o.has("opacity")) {
			n.setOpacity(o.get("opacity").getAsDouble());
		}
		if (o.has("transforms")) {
			for (JsonElement e : o.getAsJsonArray("transforms")) {
				JsonObject tr = e.getAsJsonObject();
				switch (tr.get("k").getAsString()) {
					case "rotate" -> {
						double[] p = tr.has("pivot") ? vec(tr.get("pivot")) : new double[] {0, 0, 0};
						n.getTransforms().add(new Rotate(tr.get("a").getAsDouble(), p[0], p[1], p[2], axis(tr.get("axis").getAsString())));
					}
					case "translate" -> {
						double[] v = vec(tr.get("v"));
						n.getTransforms().add(new Translate(v[0], v[1], v[2]));
					}
					case "scale" -> {
						double[] v = vec(tr.get("v"));
						n.getTransforms().add(new Scale(v[0], v[1], v[2]));
					}
					default -> { }
				}
			}
		}
		return n;
	}
}

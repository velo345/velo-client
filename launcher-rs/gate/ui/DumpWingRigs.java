import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.List;
import javafx.application.Platform;
import net.veloclient.velo.client.cosmetics.wings.WingRigs;

/**
 * WingRigs gate, Java side: every public function of the mod's WingRigs on fixed inputs, then the arms of every
 * pair's real model, as one stream of floats. examples/wingrigs_gate.rs writes the same stream.
 * usage: DumpWingRigs <ids.txt> <out.bin>
 */
public class DumpWingRigs {
	static DataOutputStream o;

	static void f(float v) throws Exception {
		o.writeFloat(v);
	}

	static void i(int v) throws Exception {
		o.writeFloat(Float.intBitsToFloat(v));
	}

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

	static final String[] EFFECTS = {"phoenix", "angelic", "raven", "shadowfang", "bonedragon", "cobweb", "frost", "wraith", "candycane", "snowdrift",
			"neon", "neon_white", "neon_cyan", "neon_pink", "neon_purple", "neon_red", "scifi_circuit", "ice_star", "nebula", "katana", "gold", "tentacle"};
	static final float[] TIMES = {0f, 0.37f, 1.9f, 4.2f, 17.3f, 123.456f, 3399.1f};

	static void run(String ids, String out) throws Exception {
		o = new DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(out)));
		for (String id : EFFECTS) {
			WingRigs.Effect e = WingRigs.effect(id);
			if (e == null) {
				i(-1);
				continue;
			}
			i(e.motion().ordinal());
			f(e.billow());
			i(e.source().ordinal());
			i(e.particles().length);
			for (WingRigs.Particles p : e.particles()) {
				i(p.kind().ordinal());
				i(p.color());
				i(p.count());
				float[] v = new float[7];
				for (int index = 0; index < p.count(); index++) {
					for (int half = 0; half < 2; half++) {
						for (float t : TIMES) {
							for (int k = 0; k < 9; k++) {
								WingRigs.particle(p, index, half, t + k * 0.113f, 137, v);
								for (float x : v) {
									f(x);
								}
							}
						}
					}
				}
			}
			WingRigs.Glow g = e.glow();
			if (g == null) {
				i(-1);
				continue;
			}
			i(g.pattern().ordinal());
			f(g.hue());
			f(g.hueWidth());
			f(g.minSat());
			f(g.maxSat());
			f(g.minVal());
			f(g.maxVal());
			i(g.colorA());
			i(g.colorB());
			f(g.strength());
			for (int r = 0; r < 256; r += 23) {
				for (int gr = 0; gr < 256; gr += 19) {
					for (int b = 0; b < 256; b += 29) {
						f(WingRigs.mask(g, 0xFF000000 | r << 16 | gr << 8 | b));
					}
				}
			}
			for (int k = 0; k < 40; k++) {
				float x = (float) Math.sin(k * 1.7) * 0.7f;
				float y = (float) Math.cos(k * 2.3) * 0.5f;
				float z = (float) Math.sin(k * 0.9) * 0.1f;
				f(WingRigs.glowKey(g.pattern(), x, y, z, k % 2 == 0 ? 1 : -1, k / 39f));
			}
			for (int k = 0; k <= 256; k += 3) {
				for (float mask : new float[] {0.005f, 0.3f, 0.77f, 1f}) {
					for (float t : TIMES) {
						i(WingRigs.glowColor(g, k / 255f, mask, t));
					}
				}
			}
			i(WingRigs.glowColor(WingRigs.tinted(g, 0x123456), 0.4f, 1f, 2.5f));
		}
		for (int code = 0; code <= 362; code += 7) {
			for (float t : TIMES) {
				i(WingRigs.tint(code, t));
				i(WingRigs.tint("neon", code, t));
			}
		}
		for (float t : TIMES) {
			i(WingRigs.tint(362, t));
			i(WingRigs.tint(361, t));
		}
		for (int k = 0; k < 500; k++) {
			float x = (float) Math.sin(k * 1.31) * 0.9f;
			float y = (float) Math.cos(k * 0.77) * 0.6f;
			float z = (float) Math.sin(k * 2.91) * 0.2f;
			float w = (k % 50) / 49f;
			float t = k * 0.0731f;
			f(WingRigs.hash(x, y, z));
			f(WingRigs.band(x, y, k % 2 == 0 ? 1 : -1));
			f(WingRigs.glint(w, t));
			f(WingRigs.glintCore(w, t));
			f(WingRigs.specular(x, y, z));
			f(WingRigs.ripple(x, y, w, t));
			f(WingRigs.billow(1.8f, 0.45f, w, t));
			float[] star = new float[3];
			WingRigs.star(k % 7, k % 2, t, 911, star);
			for (float v : star) {
				f(v);
			}
		}
		WingRigs.Rig rig = WingRigs.rig("clockwork");
		for (WingRigs.Gear gear : rig.gears()) {
			for (int side : new int[] {1, -1}) {
				WingRigs.GearMesh m = WingRigs.gearMesh(gear, rig, side, 0.9f);
				i(m.geometry().length);
				for (float v : m.geometry()) {
					f(v);
				}
				for (float v : m.uv()) {
					f(v);
				}
				for (int v : m.triangles()) {
					i(v);
				}
			}
		}
		// the arms of every real model
		Method load = Class.forName("net.veloclient.launcher.ui.Wings3D").getDeclaredMethod("load", String.class);
		load.setAccessible(true);
		for (String id : Files.readAllLines(new File(ids).toPath())) {
			Object model = load.invoke(null, id);
			if (model == null) {
				i(-2);
				System.out.println("no model " + id);
				continue;
			}
			Method halvesOf = model.getClass().getDeclaredMethod("halves");
			halvesOf.setAccessible(true);
			Object[] halves = (Object[]) halvesOf.invoke(model);
			for (Object half : halves) {
				float[] geometry = (float[]) get(half, "geometry");
				int[] triangles = (int[]) get(half, "triangles");
				int side = (int) get(half, "side");
				i(side);
				i(geometry.length);
				for (int k = 0; k < geometry.length; k += 37) {
					f(geometry[k]);
				}
				WingRigs.Effect e = WingRigs.effect(id);
				WingRigs.Motion motion = id.equals("tentacle") || e == null ? WingRigs.Motion.WRITHE : e.motion();
				WingRigs.Motion[] motions = id.equals("frost") || id.equals("tentacle") ? WingRigs.Motion.values() : new WingRigs.Motion[] {motion};
				for (WingRigs.Motion m : motions) {
					WingRigs.Arms a = WingRigs.arms(geometry, 3, triangles, m);
					if (a == null) {
						i(-1);
						continue;
					}
					i(a.arms());
					for (int v = 0; v < geometry.length / 3; v++) {
						i(WingRigs.bone(a, v));
					}
					float[] bones = null;
					for (float t : new float[] {0f, 0.7f, 2.35f}) {
						bones = WingRigs.bones(a, 0.45f, t, side, bones);
						for (float v : bones) {
							f(v);
						}
					}
					float[] posed = new float[geometry.length];
					WingRigs.pose(a, 0.45f, 1.3f, geometry, 3, posed, side);
					for (float v : posed) {
						f(v);
					}
				}
			}
		}
		o.close();
	}

	static Object get(Object record, String name) throws Exception {
		Method m = record.getClass().getDeclaredMethod(name);
		m.setAccessible(true);
		return m.invoke(record);
	}
}

import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.util.Random;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.killfx.KillFxEffects;

/**
 * Effects gate, Java side: every aura (seeded) and kill effect, in several settings, played frame by frame; every call
 * to Out goes into one stream of floats. examples/effects_gate.rs writes the same. usage: DumpEffects <out.bin>
 */
public class DumpEffects {
	static DataOutputStream o;
	static long calls;

	static void f(float v) {
		try {
			o.writeFloat(v);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	static void i(int v) {
		f(Float.intBitsToFloat(v));
	}

	static final AuraEffects.Out OUT = new AuraEffects.Out() {
		public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape) {
			call(1, x, y, z, size);
			i(rgb);
			f(alpha);
			i(shape);
		}

		public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape, float rot) {
			call(2, x, y, z, size);
			i(rgb);
			f(alpha);
			i(shape);
			f(rot);
		}

		public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
			call(3, x1, y1, z1, x2);
			f(y2);
			f(z2);
			f(width);
			i(rgb);
			f(alpha);
		}

		public void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha) {
			call(4, x, y, z, w);
			f(h);
			f(nx);
			f(nz);
			i(cell);
			i(rgb);
			f(alpha);
		}

		public void quad(float[] c, int cell, int rgb, float alpha) {
			call(5, c[0], c[1], c[2], c[3]);
			for (int k = 4; k < 12; k++) {
				f(c[k]);
			}
			i(cell);
			i(rgb);
			f(alpha);
		}

		void call(int tag, float a, float b, float c, float d) {
			calls++;
			i(tag);
			f(a);
			f(b);
			f(c);
			f(d);
		}
	};

	static final AuraEffects.Settings[] SETTINGS = {AuraEffects.Settings.DEFAULT, new AuraEffects.Settings(1.4f, 2.0f, 1.8f, 0),
			new AuraEffects.Settings(0.7f, 0.5f, 0.4f, AuraEffects.RAINBOW), new AuraEffects.Settings(1.1f, 1.3f, 2f, AuraEffects.custom(0x33CC77)),
			new AuraEffects.Settings(1f, 1f, 1f, 3)};

	public static void main(String[] args) throws Exception {
		o = new DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(args[0])));
		Field random = AuraEffects.Emitter.class.getDeclaredField("random");
		random.setAccessible(true);
		for (AuraEffects.Kind kind : AuraEffects.Kind.values()) {
			i(AuraEffects.accent(kind, SETTINGS[0]));
			f(AuraEffects.previewDrop(kind));
			for (int s = 0; s < SETTINGS.length; s++) {
				AuraEffects.Settings settings = SETTINGS[s];
				AuraEffects.particleScale = s == 4 ? 0.5f : 1f;
				AuraEffects.Emitter e = new AuraEffects.Emitter(kind);
				((Random) random.get(e)).setSeed(1234 + kind.ordinal() * 31 + s);
				for (int frame = 0; frame < 150; frame++) {
					double px = frame * 0.013, py = 64 + Math.sin(frame * 0.05) * 0.1, pz = -3 + frame * 0.007;
					e.ground(frame % 50 < 10 ? Float.NaN : -0.02f * (frame % 7));
					float dt = frame % 23 == 0 ? 0.09f : 1 / 30f;
					e.update(dt, settings, px, py, pz);
					if (frame % 11 == 10 || frame < 3) {
						e.draw(settings, px, py, pz, OUT);
						i(-77);
					}
				}
			}
		}
		for (int shape = 0; shape < 40; shape++) {
			for (int flags : new int[] {0, AuraEffects.FLAT, AuraEffects.UPRIGHT, AuraEffects.FACING}) {
				i(AuraEffects.cell(shape | flags));
				i(AuraEffects.upright(shape | flags) ? 1 : 0);
				i(AuraEffects.flat(shape | flags) ? 1 : 0);
				i(AuraEffects.facing(shape | flags) ? 1 : 0);
			}
		}
		AuraEffects.particleScale = 1f;
		for (KillFxEffects.Kind kind : KillFxEffects.Kind.values()) {
			i(KillFxEffects.accent(kind, SETTINGS[0]));
			f(KillFxEffects.duration(kind));
			f(KillFxEffects.highlight(kind));
			for (float v : KillFxEffects.previewFraming(kind)) {
				f(v);
			}
			for (int s = 0; s < SETTINGS.length; s++) {
				KillFxEffects.Burst burst = new KillFxEffects.Burst(kind, 7 + s * 1000L).facing(0.3 + s, -0.8);
				for (int frame = 0; frame < 110; frame++) {
					float dt = frame % 17 == 0 ? 0.07f : 1 / 30f;
					burst.update(dt, SETTINGS[s]);
					if (frame % 4 == 1 || frame < 3) {
						burst.draw(SETTINGS[s], OUT);
						i(-78);
					}
					i(burst.done() ? 1 : 0);
					f(burst.time());
				}
			}
		}
		o.close();
		System.out.println("calls " + calls);
	}
}

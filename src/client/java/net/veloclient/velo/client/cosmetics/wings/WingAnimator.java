package net.veloclient.velo.client.cosmetics.wings;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Procedural wing animation, per player: how far the wings are swept back, how fast and how wide
 * they flap and how high they're held follow what the player is doing - a slow "breathing" open and
 * close while standing, wider strokes the faster you walk or sprint, strong slow strokes in the air,
 * spread wide with a light flutter while gliding, folded back while sneaking, tucked in with small
 * strokes while swimming. Every value eases towards its target and the flap phase only ever moves
 * forward, so speed changes never make the wings jump; it runs per rendered frame, so it's smooth
 * at any frame rate. The outer part of each wing lags behind the inner part (it bends with the
 * flap), which is what makes them look soft instead of like two rotating boards.
 *
 * <p>Pairs with arms (tentacles, flames, feathers, blades, shards, claws, wisps) move each one on its
 * own bone chain ({@link WingRigs#pose}) - lazy while standing, faster when moving, wild in the air
 * and in water - and bat wings' membranes billow ({@link WingRigs#billow}). Clockwork pairs turn their gears, faster the harder the wings beat (see {@link WingRigs}).
 */
public final class WingAnimator {

	/** What the animation needs to know about a player this frame. */
	public record Motion(double horizontalSpeed, double verticalSpeed, boolean onGround, boolean gliding, boolean flying,
			boolean sneaking, boolean swimming) {
	}

	/** Where to put the hinges on the body (blocks, body space: y down, z backwards). */
	private static final float ATTACH_Y = 0.30f;
	private static final float ATTACH_Z = 0.17f;
	private static final float SHOULDER_X = 0.05f;

	private static final class State {
		double phase;
		float sweep = 0.35f;
		float amplitude = 0.1f;
		float frequency = 0.5f;
		float lift = 0.08f;
		float writhe;
		float writheSpeed = 0.5f;
		double writheTime;
		double gearAngle;
		double seconds;
		long lastNanos;
		long lastSeen;
	}

	private static final Map<Integer, State> STATES = new HashMap<>();

	/** The shape of one wingbeat (0 folded .. 1 open over one cycle). */
	enum Wave {
		/** An even open and close. */
		SMOOTH,
		/** Opens slowly, closes in a fast hard stroke (the weight goes into the downstroke). */
		POWER,
		/** Two quick beats, then a held glide. */
		DOUBLE,
		/** Holds, snaps open, holds, snaps shut - crystal-hard. */
		SNAP,
		/** A slow flare open with a long hold at full spread, then a sharp fold. */
		FLARE,
		/** A ripple: the beat is soft and uneven, never quite the same twice. */
		DRIFT
	}

	/**
	 * How a pair moves on top of the shared motion: its beat shape, speed / width / bend multipliers, how it's held
	 * (sweep and lift offsets, rad), a slow bob of the tips (rad, Hz) and a figure-eight (lift following the beat a quarter
	 * cycle late). Every pair gets its own, so no two pairs flap alike.
	 */
	record Profile(Wave wave, float speed, float amplitude, float flex, float sweep, float lift, float bob, float bobHz, float eight) {
	}

	private static final Profile DEFAULT = new Profile(Wave.SMOOTH, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 0f);
	private static final Map<String, Profile> PROFILES = Map.ofEntries(
			// heavy dragon: slow, wide, all the weight in a hard downstroke, the outer wing whipping after it
			Map.entry("obsidian_dragon", new Profile(Wave.POWER, 0.72f, 1.45f, 1.9f, 0.02f, 0.02f, 0.015f, 0.21f, 0.05f)),
			// a ghost of a dragon: barely beats, long glides with the tips rising and sinking on their own
			Map.entry("pale_dragon", new Profile(Wave.DOUBLE, 0.6f, 1.1f, 1.4f, -0.04f, 0.05f, 0.06f, 0.17f, 0.02f)),
			// light and quick, a bird's flutter
			Map.entry("azure", new Profile(Wave.SMOOTH, 1.75f, 0.55f, 0.7f, 0.04f, 0.04f, 0.01f, 0.6f, 0.08f)),
			// leaves in a breeze: uneven, swaying, always a little bit moving
			Map.entry("verdant", new Profile(Wave.DRIFT, 0.85f, 0.9f, 1.3f, 0.0f, 0.0f, 0.045f, 0.33f, 0.12f)),
			// petals: two soft beats and a float, bobbing up and down
			Map.entry("blossom", new Profile(Wave.DOUBLE, 1.1f, 0.75f, 1.1f, -0.02f, 0.07f, 0.05f, 0.42f, 0.03f)),
			// crystal: rigid holds and sharp snaps, no bend at all
			Map.entry("amethyst", new Profile(Wave.SNAP, 0.8f, 1.15f, 0.15f, 0.03f, 0.03f, 0.0f, 0f, 0f)),
			// aggressive: fast powerful strokes in a heartbeat
			Map.entry("crimson", new Profile(Wave.POWER, 1.3f, 1.05f, 1.2f, 0.05f, -0.02f, 0.0f, 0f, 0.06f)),
			// calm, even and wide: the energy in the blades is the show, the beat stays out of its way
			Map.entry("hellblade", new Profile(Wave.SMOOTH, 0.7f, 1.15f, 0.6f, -0.04f, 0.05f, 0.015f, 0.2f, 0.0f)),
			// the other living pairs: calm too, each with its own pace and hold
			Map.entry("voidcleaver", new Profile(Wave.SMOOTH, 0.6f, 1.25f, 0.7f, -0.02f, 0.04f, 0.02f, 0.17f, 0.0f)),
			Map.entry("emerald_reaper", new Profile(Wave.SMOOTH, 0.78f, 1.0f, 0.9f, 0.0f, 0.06f, 0.02f, 0.23f, 0.03f)),
			Map.entry("eclipse", new Profile(Wave.SMOOTH, 0.55f, 1.1f, 0.5f, 0.06f, -0.02f, 0.012f, 0.15f, 0.0f)),
			Map.entry("frostblade", new Profile(Wave.SMOOTH, 0.72f, 1.2f, 0.6f, -0.06f, 0.07f, 0.015f, 0.21f, 0.0f)),
			// shadow: held back and low, a creeping figure-eight
			Map.entry("umbra", new Profile(Wave.SMOOTH, 0.55f, 0.8f, 1.5f, 0.18f, -0.08f, 0.02f, 0.14f, 0.22f)),
			// a sun: held wide open and high, slow breathing
			Map.entry("solar", new Profile(Wave.SMOOTH, 0.45f, 0.7f, 0.8f, -0.12f, 0.1f, 0.03f, 0.2f, 0.0f)),
			// the block-built pairs (jointed, see WingModel.Bones): the joints do the folding, the profile sets the beat
			Map.entry("shade", new Profile(Wave.POWER, 0.9f, 1.25f, 1f, 0.0f, 0.02f, 0.012f, 0.2f, 0.05f)),
			Map.entry("seraph", new Profile(Wave.SMOOTH, 0.8f, 1.1f, 1f, -0.02f, 0.05f, 0.02f, 0.22f, 0.04f)),
			Map.entry("fallen", new Profile(Wave.SMOOTH, 0.6f, 0.8f, 1f, 0.12f, -0.05f, 0.02f, 0.15f, 0.1f)),
			Map.entry("skeletal", new Profile(Wave.DOUBLE, 0.8f, 1.0f, 1f, 0.02f, 0.02f, 0.03f, 0.25f, 0.03f)),
			Map.entry("wyvern", new Profile(Wave.POWER, 0.75f, 1.35f, 1f, 0.0f, 0.03f, 0.012f, 0.2f, 0.05f)),
			Map.entry("falcon", new Profile(Wave.SMOOTH, 0.85f, 1.1f, 1f, -0.02f, 0.05f, 0.02f, 0.22f, 0.04f)),
			Map.entry("firebird", new Profile(Wave.SMOOTH, 0.9f, 1.15f, 1f, -0.03f, 0.06f, 0.02f, 0.3f, 0.05f)));

	static Profile profile(String wingId) {
		return wingId == null ? DEFAULT : PROFILES.getOrDefault(wingId, DEFAULT);
	}

	/** One beat of {@code wave} at {@code u} (cycles, 0..1): 0 folded .. 1 open. */
	static float wave(Wave wave, float u, double seconds) {
		u -= (float) Math.floor(u);
		switch (wave) {
			case POWER: {
				// 70% of the cycle opening, 30% slamming shut
				return u < 0.7f ? ease(u / 0.7f) : 1f - ease((u - 0.7f) / 0.3f);
			}
			case DOUBLE: {
				if (u < 0.25f) {
					return (float) (0.5 - 0.5 * Math.cos(u / 0.25f * Math.PI * 2));
				}
				if (u < 0.5f) {
					return 0.7f * (float) (0.5 - 0.5 * Math.cos((u - 0.25f) / 0.25f * Math.PI * 2));
				}
				return 0f;
			}
			case SNAP: {
				if (u < 0.4f) {
					return 0f;
				}
				if (u < 0.5f) {
					return ease(ease((u - 0.4f) / 0.1f));
				}
				if (u < 0.88f) {
					return 1f;
				}
				return 1f - ease(ease((u - 0.88f) / 0.12f));
			}
			case FLARE: {
				if (u < 0.45f) {
					return ease(u / 0.45f);
				}
				if (u < 0.8f) {
					// held at full spread, the blades trembling a little
					return 1f - 0.035f * (float) Math.sin((u - 0.45f) * 40f);
				}
				return 1f - ease(ease((u - 0.8f) / 0.2f));
			}
			case DRIFT: {
				float w = (float) (0.5 - 0.5 * Math.cos(u * Math.PI * 2));
				float wobble = 0.18f * (float) Math.sin(u * Math.PI * 4 + seconds * 0.7) * (float) Math.sin(seconds * 0.31);
				return Math.max(0f, Math.min(1f, w + wobble));
			}
			default:
				return (float) (0.5 - 0.5 * Math.cos(u * Math.PI * 2));
		}
	}

	private static float ease(float x) {
		x = Math.max(0f, Math.min(1f, x));
		return x * x * (3 - 2 * x);
	}

	/** How finely the outward bend is tabulated (steps along the span); every vertex interpolates between two entries. */
	private static final int BEND_STEPS = 64;

	private WingAnimator() {
	}

	/**
	 * Current pose: sweep back (rad), lift of the tips (rad, positive = up) and the bend of the outer part (rad);
	 * {@code writhe}: how far the tentacle tips swing (rad, 0 for other wings), {@code writheTime} where the wave is (cycles),
	 * {@code gearAngle}: how far the drive gear has turned (rad), {@code seconds}: a clock for glints and ripples.
	 */
	public record Pose(float sweep, float lift, float bend, float writhe, float writheTime, float gearAngle, float seconds) {
	}

	/** {@code pose} without the extra moves (arms, membranes): Light Cosmetics. */
	public static Pose plain(Pose pose) {
		return new Pose(pose.sweep(), pose.lift(), pose.bend(), 0, pose.writheTime(), pose.gearAngle(), pose.seconds());
	}

	/** Advances the animation of entity {@code id} to now and returns its pose. Render thread. */
	public static Pose pose(int id, Motion motion, WingsManager.Style style, WingsManager.Settings settings) {
		return pose(id, motion, style, settings, null);
	}

	/** {@code wingId}: the pair (each pair has its own way of moving, see {@link Profile}). */
	public static Pose pose(int id, Motion motion, WingsManager.Style style, WingsManager.Settings settings, String wingId) {
		Profile profile = profile(wingId);
		long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
		State s = STATES.computeIfAbsent(id, k -> new State());
		float dt = s.lastNanos == 0 ? 0f : Math.min(0.1f, (now - s.lastNanos) / 1e9f);
		s.lastNanos = now;
		s.lastSeen = now;
		if (STATES.size() > 64) {
			cleanUp(now);
		}

		// Targets for this moment.
		double speed = Math.min(1.0, motion.horizontalSpeed() / 0.28);
		float sweep;
		float amplitude;
		float frequency;
		float lift;
		// The flap is mostly a slow opening and closing of the wings (the same motion as the Spread
		// setting), with only a little lift and bend - calm and majestic rather than fluttery.
		if (motion.swimming()) {
			// Tucked in, a small slow stroke.
			sweep = 1.0f;
			amplitude = 0.2f;
			frequency = 0.55f;
			lift = -0.12f;
		} else if (motion.gliding()) {
			// Spread wide and nearly still, a light flutter that quickens with speed.
			sweep = -0.08f;
			amplitude = 0.07f;
			frequency = 0.7f + (float) Math.min(1.0, motion.horizontalSpeed());
			lift = 0.06f;
		} else if (motion.sneaking()) {
			sweep = 0.95f;
			amplitude = 0.08f;
			frequency = 0.3f;
			lift = -0.2f;
		} else if (motion.flying()) {
			sweep = 0.1f;
			amplitude = (float) (0.5 + 0.2 * speed);
			frequency = (float) (0.65 + 0.45 * speed);
			lift = 0.1f;
		} else if (!motion.onGround()) {
			boolean fallingFast = motion.verticalSpeed() < -0.5;
			sweep = fallingFast ? -0.05f : 0.1f;
			amplitude = fallingFast ? 0.12f : 0.6f;
			frequency = fallingFast ? 1.4f : 1.05f;
			lift = fallingFast ? 0.3f : 0.12f;
		} else {
			// On the ground: a slow breath when still, wider and a bit quicker strokes when moving.
			sweep = (float) (0.45 - 0.15 * speed);
			amplitude = (float) (0.24 + 0.24 * speed);
			frequency = (float) (0.28 + 0.5 * speed);
			lift = 0.05f;
		}
		// Arms (tentacles, feathers, blades...): how wildly they move and how fast. Only pairs with arms use it.
		float writhe;
		float writheSpeed;
		if (motion.swimming()) {
			writhe = 0.65f;
			writheSpeed = 1.2f;
		} else if (motion.gliding()) {
			// Streaming back in the wind, the tips still flicking.
			writhe = 0.25f;
			writheSpeed = 1.4f;
		} else if (motion.sneaking()) {
			writhe = 0.2f;
			writheSpeed = 0.4f;
		} else if (motion.flying() || !motion.onGround()) {
			writhe = 0.6f;
			writheSpeed = (float) (1.0 + 0.4 * speed);
		} else {
			writhe = (float) (0.42 + 0.14 * speed);
			writheSpeed = (float) (0.55 + 0.55 * speed);
		}
		writhe *= settings.flapStrength();
		writheSpeed *= settings.flapSpeed();
		amplitude *= style.amplitude * profile.amplitude() * settings.flapStrength();
		frequency *= style.speed * profile.speed() * settings.flapSpeed();
		sweep += settings.spreadRadians() + profile.sweep();
		lift += profile.lift();

		// Ease towards them (about a third of a second), the phase always moving forward.
		float k = 1f - (float) Math.exp(-dt / 0.35f);
		s.sweep += (sweep - s.sweep) * k;
		s.amplitude += (amplitude - s.amplitude) * k;
		s.frequency += (frequency - s.frequency) * k;
		s.lift += (lift - s.lift) * k;
		s.writhe += (writhe - s.writhe) * k;
		s.writheSpeed += (writheSpeed - s.writheSpeed) * k;
		s.writheTime = (s.writheTime + dt * s.writheSpeed) % 1000.0;
		// Ticking along while still, spinning up with the wingbeat (a whole number of turns before it wraps).
		s.seconds = (s.seconds + dt) % 3400.0;
		s.gearAngle = (s.gearAngle + dt * (0.6 + 4.0 * s.amplitude * s.frequency) * settings.flapSpeed()) % (Math.PI * 2 * 84);
		s.phase = (s.phase + dt * s.frequency * Math.PI * 2) % (Math.PI * 2);

		// One flap: open out past the rest pose, then sweep back behind it, easing at both ends.
		float u = (float) (s.phase / (Math.PI * 2));
		float flap = wave(profile.wave(), u, s.seconds);
		// how fast the beat moves right now (the plain wave gives sin(phase)): the lift and the bend follow it
		float e = 0.01f;
		float velocity = (wave(profile.wave(), u + e, s.seconds) - wave(profile.wave(), u - e, s.seconds)) / (2 * e) / (float) Math.PI;
		velocity = Math.max(-2.5f, Math.min(2.5f, velocity));
		float flapSweep = s.sweep + s.amplitude * (flap - 0.35f);
		float flapLift = s.lift - s.amplitude * 0.12f * velocity
				+ profile.eight() * s.amplitude * (float) Math.cos(s.phase * 2)
				+ profile.bob() * (float) Math.sin(s.seconds * profile.bobHz() * Math.PI * 2);
		// The outer part trails the inner part a little: proportional to how fast the flap moves.
		float bend = -s.amplitude * 0.25f * style.flex * profile.flex() * velocity;
		return new Pose(flapSweep, flapLift, bend, s.writhe, (float) s.writheTime, (float) s.gearAngle, (float) s.seconds);
	}

	private static void cleanUp(long now) {
		Iterator<State> it = STATES.values().iterator();
		while (it.hasNext()) {
			if (now - it.next().lastSeen > 10_000_000_000L) {
				it.remove();
			}
		}
	}

	/**
	 * Poses a block-built half's joints ({@link WingModel.Bones}) into {@code bones.posed}: each bone turns around its pivot
	 * by the beat's bend times its share plus its own flutter (wider in the air, see {@link Pose#writhe}), children carried
	 * along by their parents.
	 */
	private static void bones(WingModel.Half half, float[] src, Pose pose) {
		WingModel.Bones b = half.bones;
		float[] m = b.matrix;
		int s = half.side;
		for (int i = 0; i < b.count; i++) {
			double turn = (b.hz[i] * pose.seconds() + b.phase[i]) * Math.PI * 2;
			float a = pose.bend() * b.bend[i] + b.amp[i] * (0.5f + pose.writhe()) * (float) Math.sin(turn);
			float r00 = 1, r01 = 0, r02 = 0, r10 = 0, r11 = 1, r12 = 0, r20 = 0, r21 = 0, r22 = 1;
			if (b.axis[i] == 1) {
				float c = (float) Math.cos(-s * a);
				float sn = (float) Math.sin(-s * a);
				r00 = c;
				r02 = sn;
				r20 = -sn;
				r22 = c;
			} else if (b.axis[i] == 2) {
				float c = (float) Math.cos(-s * a);
				float sn = (float) Math.sin(-s * a);
				r00 = c;
				r01 = -sn;
				r10 = sn;
				r11 = c;
			} else {
				float c = (float) Math.cos(a);
				float sn = (float) Math.sin(a);
				r11 = c;
				r12 = -sn;
				r21 = sn;
				r22 = c;
			}
			float px = b.pivot[i * 3];
			float py = b.pivot[i * 3 + 1];
			float pz = b.pivot[i * 3 + 2];
			float tx = px - (r00 * px + r01 * py + r02 * pz);
			float ty = py - (r10 * px + r11 * py + r12 * pz) - b.bob[i] * (float) Math.cos(turn);
			float tz = pz - (r20 * px + r21 * py + r22 * pz);
			int o = i * 12;
			int parent = b.parent[i];
			if (parent < 0) {
				m[o] = r00; m[o + 1] = r01; m[o + 2] = r02; m[o + 3] = tx;
				m[o + 4] = r10; m[o + 5] = r11; m[o + 6] = r12; m[o + 7] = ty;
				m[o + 8] = r20; m[o + 9] = r21; m[o + 10] = r22; m[o + 11] = tz;
			} else {
				int q = parent * 12;
				for (int row = 0; row < 3; row++) {
					float a0 = m[q + row * 4];
					float a1 = m[q + row * 4 + 1];
					float a2 = m[q + row * 4 + 2];
					m[o + row * 4] = a0 * r00 + a1 * r10 + a2 * r20;
					m[o + row * 4 + 1] = a0 * r01 + a1 * r11 + a2 * r21;
					m[o + row * 4 + 2] = a0 * r02 + a1 * r12 + a2 * r22;
					m[o + row * 4 + 3] = a0 * tx + a1 * ty + a2 * tz + m[q + row * 4 + 3];
				}
			}
		}
		float[] dst = b.posed;
		int n = half.vertexCount();
		for (int v = 0; v < n; v++) {
			int o = (b.vertex[v] & 0xFF) * 12;
			int i = v * 6;
			float x = src[i];
			float y = src[i + 1];
			float z = src[i + 2];
			dst[i] = m[o] * x + m[o + 1] * y + m[o + 2] * z + m[o + 3];
			dst[i + 1] = m[o + 4] * x + m[o + 5] * y + m[o + 6] * z + m[o + 7];
			dst[i + 2] = m[o + 8] * x + m[o + 9] * y + m[o + 10] * z + m[o + 11];
			x = src[i + 3];
			y = src[i + 4];
			z = src[i + 5];
			dst[i + 3] = m[o] * x + m[o + 1] * y + m[o + 2] * z;
			dst[i + 4] = m[o + 4] * x + m[o + 5] * y + m[o + 6] * z;
			dst[i + 5] = m[o + 8] * x + m[o + 9] * y + m[o + 10] * z;
		}
	}

	/**
	 * The deformed wing geometry for a pose, in body space: per half, {x, y, z, nx, ny, nz} per
	 * vertex (same order as the model). Allocation-free when {@code out} is big enough.
	 */
	public static float[][] deform(WingModel model, Pose pose, WingsManager.Settings settings, float[][] out) {
		return deform(model, pose, settings, 0f, out);
	}

	/** {@code baseOffsetY}: the pair's own height adjustment (blocks, down), on top of the wearer's. */
	public static float[][] deform(WingModel model, Pose pose, WingsManager.Settings settings, float baseOffsetY, float[][] out) {
		float scale = settings.scale();
		float attachY = ATTACH_Y + baseOffsetY + settings.offsetY();
		float attachZ = ATTACH_Z + settings.offsetZ();
		if (out == null || out.length != model.halves.length) {
			out = new float[model.halves.length][];
		}
		for (int h = 0; h < model.halves.length; h++) {
			WingModel.Half half = model.halves[h];
			float[] src = half.geometry;
			if (half.arms != null && pose.writhe() > 1e-3f) {
				WingRigs.pose(half.arms, pose.writhe(), pose.writheTime(), src, 6, half.posed, half.side);
				src = half.posed;
			}
			boolean boned = half.bones != null;
			if (boned) {
				bones(half, src, pose);
				src = half.bones.posed;
			}
			float billow = model.effect != null ? model.effect.billow() : 0;
			float[] dst = out[h];
			if (dst == null || dst.length != src.length) {
				dst = new float[src.length];
				out[h] = dst;
			}
			int s = half.side;
			// Raising the tip means -y (body y points down): for the +x wing that's a negative turn
			// around z. Sweeping back moves the tip towards +z: for the +x wing a negative turn around y.
			float lift = -s * pose.lift();
			float cosL = (float) Math.cos(lift);
			float sinL = (float) Math.sin(lift);
			float hingeX = s * SHOULDER_X;
			int n = half.vertexCount();
			// The bend grows with the square of the distance from the shoulder. The turn is looked up in a fine table and
			// interpolated per vertex so the trig isn't computed for each one. (Nine coarse bands used to be rounded to here:
			// neighbouring vertices on either side of a band edge turned by different amounts, which tore the surface and
			// pushed the thick parts - bones, spines, quills - through the thin membranes at the big strokes.)
			float[] cosY = new float[BEND_STEPS + 2];
			float[] sinY = new float[BEND_STEPS + 2];
			for (int b = 0; b < cosY.length; b++) {
				float w = b / (float) BEND_STEPS;
				// a block-built wing folds at its joints instead of bending smoothly
				float yaw = -s * (pose.sweep() + (boned ? 0f : pose.bend() * w * w));
				cosY[b] = (float) Math.cos(yaw);
				sinY[b] = (float) Math.sin(yaw);
			}
			int[] gear = half.gear;
			float[] gearCos = null;
			float[] gearSin = null;
			if (gear != null) {
				gearCos = new float[half.gearRatio.length];
				gearSin = new float[half.gearRatio.length];
				for (int g = 0; g < gearCos.length; g++) {
					float a = s * pose.gearAngle() * half.gearRatio[g];
					gearCos[g] = (float) Math.cos(a);
					gearSin[g] = (float) Math.sin(a);
				}
			}
			for (int v = 0; v < n; v++) {
				int i = v * 6;
				float at = half.weight[v] * BEND_STEPS;
				int band = Math.min(BEND_STEPS, (int) at);
				float frac = at - band;
				float cy = cosY[band] + (cosY[band + 1] - cosY[band]) * frac;
				float sy = sinY[band] + (sinY[band + 1] - sinY[band]) * frac;
				float px = src[i] * scale;
				float py = src[i + 1] * scale;
				float pz = src[i + 2] * scale;
				float qx = src[i + 3];
				float qy = src[i + 4];
				float qz = src[i + 5];
				if (model.shine != null) {
					pz += WingRigs.ripple(src[i], src[i + 1], half.weight[v], pose.seconds()) * scale;
				}
				if (billow > 0) {
					pz += WingRigs.billow(billow, pose.writhe(), half.weight[v], pose.writheTime()) * scale;
				}
				if (gear != null && gear[v] >= 0) {
					// A gear turns around its own centre (the axis pointing backwards).
					int g = gear[v];
					float gx = half.gearPivot[g * 2];
					float gy = half.gearPivot[g * 2 + 1];
					float c = gearCos[g];
					float sn = gearSin[g];
					float dx = px - gx;
					float dy = py - gy;
					px = gx + dx * c - dy * sn;
					py = gy + dx * sn + dy * c;
					float n1 = qx * c - qy * sn;
					qy = qx * sn + qy * c;
					qx = n1;
				}
				// Lift: turn around z (the axis pointing backwards).
				float x = px * cosL - py * sinL;
				float y = px * sinL + py * cosL;
				float z = pz;
				float nx = qx * cosL - qy * sinL;
				float ny = qx * sinL + qy * cosL;
				float nz = qz;
				// Sweep: turn around y (vertical).
				dst[i] = x * cy + z * sy + hingeX;
				dst[i + 1] = y + attachY;
				dst[i + 2] = -x * sy + z * cy + attachZ;
				dst[i + 3] = nx * cy + nz * sy;
				dst[i + 4] = ny;
				dst[i + 5] = -nx * sy + nz * cy;
			}
		}
		return out;
	}
}

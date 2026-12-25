package net.veloclient.velo.dev.pets;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a pet is doing and where. Following: a critically damped spring chases a point diagonally behind you with that
 * point's own velocity fed forward (a plain spring trails a few blocks behind at a sprint), the pose blending from the
 * idle loop into the move loop with speed. Standing still it plays its trick, then settles on your shoulder and falls
 * asleep when you go AFK; a kill or a hit play their scenes. Scenes are baked round the player, so they move with you.
 *
 * <p>All positions are relative to the player's render position, in blocks; the reel's pixels are scaled by
 * {@link #PIXEL} (a player-model pixel).
 */
final class PetBrain {

	static final float PIXEL = 0.9375f / 16f;
	private static final float FADE = 0.35f;
	private static final float SEAM = 0.5f;

	final PetModel model;
	final PetPose out;
	/** PetRenderer's reused per-frame buffers for this pet (render thread only). */
	Object renderScratch;
	private final PetPose from;
	private final PetPose a;
	private final PetPose b;

	private String scene;
	private float sceneT;
	private float fade = 1;
	/** How long the current blend takes, and how high it arcs on the way (blocks) - hopping onto your shoulder. */
	private float fadeTime = FADE;
	private float arc;
	private float loopT;

	// the follow spring, world coordinates
	private double x;
	private double y;
	private double z;
	private double vx;
	private double vy;
	private double vz;
	private double goalX = Double.NaN;
	private double goalY;
	private double goalZ;
	private float yaw;
	private float yawRate;
	private float roll;

	// the player's motion
	private double lastPx = Double.NaN;
	private double lastPy;
	private double lastPz;
	private double speed;
	private float lastYaw;
	private float still;
	private float afk;
	private float sinceSpecial = 999;
	private boolean riding;
	// Grounded pets: a hop up steps, gravity down them.
	private static final double GRAVITY = 26;
	private double groundY = Double.NaN;
	private double hopVy;
	private boolean airborne;
	private float rideX;
	private float rideLift;
	private float rideZ;
	// Sit & stay: the pet waits where it is (watching you), curls up after a while, and comes back when called.
	private boolean staying;
	private double stayX = Double.NaN;
	private double stayY;
	private double stayZ;
	/** Its owner's emote is playing: the pet does its trick along (again and again while it lasts). */
	private boolean emoting;
	/** Its owner is sneaking (the shoulders drop), eased 0..1 so a pet on the shoulder rides down with them. */
	private boolean crouching;
	private float crouch;

	/**
	 * The shoulder the shoulder scenes (perch, sleep, wake) are built round, in reel pixels (= player-model pixels): its
	 * top, and how far out from your middle a pet's inner side has to stay - the head is 8 px wide, its hat layer half a
	 * pixel more. A pet on your shoulder is scaled about its own inner side, pinned there: at any size it sits on the
	 * shoulder and grows outwards, away from your head (it used to scale about your feet: tiny pets sank into your
	 * chest, big ones floated over your shoulder - and boxy ones like the penguin sat half inside your head).
	 */
	private static final float SHOULDER_Y = 24f;
	private static final float HEAD_CLEAR = 4.6f;
	/** At most this far out (px) to clear the head, so a wide pet still sits on the shoulder rather than off its edge. */
	private static final float MAX_PUSH = 1.4f;
	/**
	 * Sneaking lowers the shoulders: the arms' pivot drops 3.2 model pixels and the whole model 2/16 of a block
	 * (vanilla's sneaking pose), in reel pixels.
	 */
	private static final float CROUCH_DROP = 3.2f + 2f / 0.9375f;

	private final Matrix4f frame = new Matrix4f();
	private final Matrix4f rel = new Matrix4f();
	private final Vector3f vt = new Vector3f();
	private final Quaternionf qt = new Quaternionf();
	private final Vector3f st = new Vector3f();

	PetBrain(PetModel model) {
		this.model = model;
		out = new PetPose(model);
		from = new PetPose(model);
		a = new PetPose(model);
		b = new PetPose(model);
	}

	/** Where the ridden pet stands relative to your feet, in your facing frame (blocks): centred, its lowest point on the ground. */
	void ride(float x, float lift, float z) {
		rideX = x;
		rideLift = lift;
		rideZ = z;
	}

	/** Sit & stay on / off (off: wakes up and follows again). */
	void stay(boolean on) {
		if (on == staying) {
			return;
		}
		staying = on;
		stayX = Double.NaN;
	}

	boolean staying() {
		return staying;
	}

	/** A trick on command ("trick" = its special move, "cheer" = its celebration). */
	void act(String what) {
		// the trick (and a cheer) is the kill celebration for now (owner 2026-11-22); pets without one do their idle trick
		String clip = model.clips.containsKey("kill") ? "kill" : "special";
		if (riding || staying || !model.clips.containsKey(clip)) {
			return;
		}
		if ("sleep".equals(scene) || "perch".equals(scene)) {
			return; // asleep or on your shoulder: it stays put
		}
		startScene(clip);
		sinceSpecial = 0;
	}

	/**
	 * Where its trick starts relative to the owner (world blocks, owner facing {@code bodyYaw}): a wild pet's invisible
	 * owner is moved by this before {@link #act} so the trick plays right where the pet stands instead of snapping.
	 */
	double[] trickOffset(float bodyYaw, float size) {
		String clip = model.clips.containsKey("kill") ? "kill" : "special";
		PetModel.Clip c = model.clips.get(clip);
		if (c == null) {
			return null;
		}
		sampleScene(b, c, 0, c.seconds(model.fps), -1);
		float unit = PIXEL * size;
		double a = -Math.toRadians(bodyYaw);
		double lx = b.rootP[0] * unit;
		double lz = b.rootP[2] * unit;
		// JOML rotateY(a): x' = x cos a + z sin a, z' = -x sin a + z cos a
		return new double[] {lx * Math.cos(a) + lz * Math.sin(a), b.rootP[1] * unit, -lx * Math.sin(a) + lz * Math.cos(a)};
	}

	/** Its owner was moved in one go (a wild pet's anchor): don't read that as running. */
	void ownerJumped() {
		lastPx = Double.NaN;
		speed = 0;
	}

	/** Whether it's playing a scene (a trick) right now. */
	boolean inScene() {
		return scene != null;
	}

	/** In first person with the pet shown: it walks ahead of you, to the side, where you can see it. */
	private boolean front;

	void front(boolean on) {
		front = on;
	}

	/** Dev-only (screenshot tour): the shoulder as it was before 2026-12-03 (scaled about your feet), for before/after shots. */
	static volatile boolean tourOldShoulder;

	/** Dev-only (screenshot tour): straight into {@code name}'s held part (on the shoulder now, no hop). */
	void tourHold(String name) {
		if (!model.clips.containsKey(name)) {
			return;
		}
		startScene(name);
		sceneT = model.clips.get(name).seconds(model.fps) + 0.5f;
		fade = 1;
	}

	/** Its owner sneaks (or stands up again). */
	void crouch(boolean on) {
		crouching = on;
	}

	/** Its owner is (or stops) playing an emote: the pet joins in with its kill celebration. */
	void emoting(boolean on) {
		emoting = on;
	}

	/** A small pet hops a little lower than a big one (blocks per model pixel -> about its height). */
	private static double size(float unit) {
		return Math.min(1, unit * 16);
	}

	/** Where the pet stands right now (blocks), for the ground check under it; null before its first frame. */
	double[] position() {
		return Double.isNaN(goalX) ? null : new double[] {x, y, z};
	}

	/** Its ground velocity (blocks/s), for looking ahead at steps; zero before it has a position. */
	double[] groundVelocity() {
		return Double.isNaN(goalX) ? new double[2] : new double[] {vx, vz};
	}

	/** The facing it's drawn with (radians, JOML Y rotation). */
	float facing() {
		return yaw;
	}

	/**
	 * One render frame. {@code px/py/pz} is the player's render position, {@code bodyYaw} Minecraft degrees. {@code ride}
	 * above 0: you're riding it - it stands under you, facing your way, that many times its size, idling or walking with you.
	 */
	void update(float dt, double px, double py, double pz, float bodyYaw, float headYaw, float size, double ground, PetsSettings settings,
			float ride) {
		dt = Math.max(0.0005f, Math.min(0.1f, dt));
		crouch += ((crouching ? 1f : 0f) - crouch) * (1 - (float) Math.exp(-dt * 25));
		float playerA = (float) -Math.toRadians(bodyYaw);
		trackPlayer(dt, px, py, pz, headYaw);
		float unit = PIXEL * size;
		if (ride > 0 != riding) {   // getting on or off blends like any other state change
			riding = ride > 0;
			from.copyFrom(out);
			fade = 0;
		}
		if (ride > 0) {
			scene = null;
			goalX = Double.NaN;   // back to following from wherever you get off
			yaw = playerA;
			roll = 0;
			loopT += dt;
			float k = smooth(((float) speed - 1f) / 4f);
			gait(k, dt);
			frame.identity().rotateY(playerA).translate(rideX, rideLift, rideZ).scale(unit * ride);
			fx.clear();
			addFx("idle", loopFrame("idle"), 1 - k);
			addFx("move", loopFrame("move"), k);
			finishPose(dt);
			return;
		}

		// ---- state changes ----
		boolean moving = speed > 0.6 && !staying;
		if (staying) {
			if (scene != null) {
				// Scenes play relative to you (the clip carries the hop onto your shoulder etc.) - a waiting pet only idles.
				startFollow(px, py, pz);
			}
			if (Double.isNaN(stayX) && !Double.isNaN(x)) {
				stayX = x;
				stayY = y;
				stayZ = z;
			}
		}
		// joining your emote: the kill celebration (livelier than the idle trick)
		String emoteClip = model.clips.containsKey("kill") ? "kill" : "special";
		if (emoting && scene == null && !staying && model.clips.containsKey(emoteClip)) {
			startScene(emoteClip);
		}
		if (scene != null) {
			sceneT += dt;
			PetModel.Clip clip = model.clips.get(scene);
			float length = clip.seconds(model.fps);
			boolean holds = "perch".equals(scene) || "sleep".equals(scene);
			if (moving && !"kill".equals(scene) && !"hit".equals(scene)) {
				startFollow(px, py, pz);
			} else if (!holds && sceneT >= length) {
				startFollow(px, py, pz);
			} else if ("perch".equals(scene) && afk > settings.sleepAfter()) {
				startScene("sleep");
			} else if ("sleep".equals(scene) && afk < 0.05f && !staying) {
				startScene("wake");
			}
		} else {
			sinceSpecial += dt;
			if (staying) {
				// waits in its idle loop, watching you
			} else if (settings.tricks() && still > 5 && sinceSpecial > 25) {
				startScene("special");
				sinceSpecial = 0;
			} else if (settings.tricks() && still > 14) {
				startScene("perch");
			}
		}

		// ---- the follow spring (kept running so leaving a scene is seamless) ----
		double gx = px;
		double gy = py;
		double gz = pz;
		{
			float fx = model.follow[0] * unit;
			float fz = (front ? Math.abs(model.follow[2]) * 1.6f : model.follow[2]) * unit;
			gx += fx * Math.cos(playerA) + fz * Math.sin(playerA);
			gz += -fx * Math.sin(playerA) + fz * Math.cos(playerA);
			// no ground found (you fly high above the ground): a walker stays on the ground it had instead of jumping up to you
			gy = model.flies() ? py + model.follow[1] * unit : !Double.isNaN(ground) ? ground : !Double.isNaN(groundY) ? groundY : py;
			if (staying && !Double.isNaN(stayX)) {
				gx = stayX;
				gz = stayZ;
				if (model.flies()) {
					gy = stayY;
				}
			}
		}
		// Too far behind: catch up in one go. Walkers only count the ground distance - flying high above one in creative
		// must not make it blink after you.
		boolean lost = !staying && (model.flies() ? dist(x, y, z, gx, gy, gz) > 24 : dist(x, 0, z, gx, 0, gz) > 28 || Math.abs(gy - y) > 40);
		if (Double.isNaN(goalX) || Double.isNaN(x) || lost) {
			x = gx;
			y = gy;
			z = gz;
			vx = vy = vz = 0;
			goalX = gx;
			goalY = gy;
			goalZ = gz;
		}
		double w = 3.4;
		double gvx = (gx - goalX) / dt;
		double gvy = (gy - goalY) / dt;
		double gvz = (gz - goalZ) / dt;
		if (gvx * gvx + gvy * gvy + gvz * gvz > 400) {
			gvx = gvy = gvz = 0;
		}
		goalX = gx;
		goalY = gy;
		goalZ = gz;
		vx += ((gx - x) * w * w + (gvx - vx) * 2 * w) * dt;
		vy += ((gy - y) * w * w + (gvy - vy) * 2 * w) * dt;
		vz += ((gz - z) * w * w + (gvz - vz) * 2 * w) * dt;
		x += vx * dt;
		y += vy * dt;
		z += vz * dt;
		if (!model.flies()) {
			// On the ground: step up with a little hop, drop down under gravity - never a jump cut.
			// Drops of any height are a fall; only a wall too high to hop up (a cliff, a pillar you towered) is a snap.
			if (Double.isNaN(groundY) || gy - y > 6) {
				y = gy;
				hopVy = 0;
				airborne = false;
			} else if (!airborne && gy > y + 0.05) {
				double rise = gy - y + 0.25 * size(unit);
				hopVy = Math.sqrt(2 * GRAVITY * rise);
				airborne = true;
			} else if (!airborne && gy < y - 0.05) {
				hopVy = 0;
				airborne = true;
			}
			if (airborne) {
				hopVy -= GRAVITY * dt;
				y += hopVy * dt;
				if (hopVy < 0 && y <= gy) {
					y = gy;
					hopVy = 0;
					airborne = false;
				}
			} else {
				y = gy;
			}
			groundY = gy;
			vy = 0;
		}
		double sp = Math.sqrt(vx * vx + vz * vz + (model.flies() ? vy * vy : 0));
		float spPx = (float) (sp / unit);
		float face = spPx > (model.flies() ? 26 : 10) ? (float) Math.atan2(vx, vz)
				: staying ? (float) Math.atan2(px - x, pz - z) : playerA + 0.2f; // waiting: it watches you
		float dy = angDiff(yaw, face) * (1 - (float) Math.exp(-dt * (model.flies() ? 4.5 : 7)));
		yaw += dy;
		yawRate += (dy / dt - yawRate) * (1 - (float) Math.exp(-dt * 4));
		roll = model.flies() ? clamp(-yawRate * spPx * 0.006f, -0.85f, 0.85f) : 0;

		// ---- this frame's pose ----
		if (scene == null) {
			loopT += dt;
			float k = model.flies() ? smooth((spPx - 22) / 40) : smooth((spPx - 6) / 18);
			gait(k, dt);
			frame.identity().translate((float) (x - px), (float) (y - py), (float) (z - pz)).rotateY(yaw).rotateZ(roll).scale(unit);
			fx.clear();
			addFx("idle", loopFrame("idle"), 1 - k);
			addFx("move", loopFrame("move"), k);
		} else {
			gaitAge = 1f; // the loops are sampled afresh once the scene is over
			PetModel.Clip clip = model.clips.get(scene);
			float length = clip.seconds(model.fps);
			float t = sceneT;
			boolean holds = "perch".equals(scene) || "sleep".equals(scene);
			float[] calm = holds ? clip.calm() : null;
			if (calm != null) {
				// Into the clip's calm stretch, then back and forth inside it (no seam, nothing repeating).
				float start = calm[0] / model.fps;
				float span = (calm[1] - calm[0]) / model.fps;
				if (t > start + span) {
					float u = (t - start - span) % (span * 2);
					t = start + (u < span ? span - u : u - span);
				}
				sampleScene(a, clip, t, length, -1);
			} else {
				if ("perch".equals(scene)) {
					t = tail(t, length, 2.6f);
				} else if ("sleep".equals(scene)) {
					t = tail(t, length, 2.0f);
				}
				sampleScene(a, clip, t, length, holds ? ("perch".equals(scene) ? 2.6f : 2.0f) : -1);
			}
			frame.identity().rotateY(playerA).scale(unit);
			if (!tourOldShoulder && ("perch".equals(scene) || "sleep".equals(scene) || "wake".equals(scene))) {
				onShoulder(size);
			}
			fx.clear();
			addFx(scene, (int) (t * model.fps), 1);
		}
		finishPose(dt);
	}

	/**
	 * A shoulder scene moved so the pet is scaled about your shoulder instead of your feet, and lowered with your
	 * shoulders while you sneak - into {@link #frame} (reel pixels at {@code size} x a player pixel), so its baked effects
	 * (the sleep's Zzz) move along. Only as far as it's up there: on the way up or down the clip's ground part stays.
	 */
	private void onShoulder(float size) {
		float up = smooth((a.rootP[1] - 8f) / 14f);
		if (up <= 0) {
			return;
		}
		float s = Math.max(0.05f, size);
		// p' = pin / size + (p - pivot): drawn at size, the pivot lands on the pin and everything keeps its place round it.
		// Sideways the pivot is the pet's inner side, pinned clear of the head; every pet perches on the +x shoulder (a
		// fixed side: the shark circles over your head through x = 0).
		float inner = model.perchInner();
		if (Float.isNaN(inner)) {
			inner = HEAD_CLEAR;
		}
		float pin = inner >= HEAD_CLEAR ? inner : Math.min(HEAD_CLEAR, inner + MAX_PUSH);
		frame.translate((pin / s - inner) * up, (SHOULDER_Y * (1f / s - 1f) - CROUCH_DROP * crouch / s) * up, 0);
	}

	/** Effects fade, the root into player-relative space and the blend from the previous state. */
	private void finishPose(float dt) {
		// effects fade in with their state
		float fxFade = smooth(Math.min(1, fade + dt / fadeTime));
		for (FxSource source : fx) {
			source.weight *= fxFade;
		}
		// the root into the player-relative space, so poses from different frames blend
		rel.translationRotateScale(a.rootP[0], a.rootP[1], a.rootP[2], a.rootQ[0], a.rootQ[1], a.rootQ[2], a.rootQ[3], a.rootS[0], a.rootS[1], a.rootS[2]);
		frame.mul(rel, rel);
		rel.getTranslation(vt);
		rel.getUnnormalizedRotation(qt).normalize();
		rel.getScale(st);
		a.rootP[0] = vt.x;
		a.rootP[1] = vt.y;
		a.rootP[2] = vt.z;
		a.rootQ[0] = qt.x;
		a.rootQ[1] = qt.y;
		a.rootQ[2] = qt.z;
		a.rootQ[3] = qt.w;
		a.rootS[0] = st.x;
		a.rootS[1] = st.y;
		a.rootS[2] = st.z;

		fade = Math.min(1, fade + dt / fadeTime);
		if (fade < 1) {
			from.blendTowards(a, smooth(fade));
			out.copyFrom(from);
			if (arc > 0) {
				out.rootP[1] += arc * (float) Math.sin(Math.PI * fade);   // a little hop on the way
			}
		} else {
			out.copyFrom(a);
		}
	}

	/** One clip frame's baked effects, drawn in {@link #frame}'s space (player-relative blocks) at {@code weight}. */
	static final class FxSource {
		final PetModel.Clip clip;
		final int frame;
		float weight;
		final Matrix4f space;

		FxSource(PetModel.Clip clip, int frame, float weight, Matrix4f space) {
			this.clip = clip;
			this.frame = frame;
			this.weight = weight;
			this.space = space;
		}
	}

	/** This frame's effects. */
	final java.util.List<FxSource> fx = new java.util.ArrayList<>();

	private void addFx(String clipName, int frameIndex, float weight) {
		PetModel.Clip clip = model.clips.get(clipName);
		if (clip != null && weight > 0.01f && clip.hasFx()) {
			fx.add(new FxSource(clip, Math.max(0, Math.min(clip.frames - 1, frameIndex)), weight, new Matrix4f(frame)));
		}
	}

	private int loopFrame(String name) {
		PetModel.Clip clip = model.clips.get(name);
		float period = clip.seconds(model.fps) - SEAM;
		return (int) ((loopT % period) * model.fps);
	}

	/** Plays scene {@code name} if the pet has it (never interrupts a kill with a hit or the other way round mid-way). */
	void play(String name) {
		if (model.clips.containsKey(name)) {
			startScene(name);
		}
	}

	boolean busyWith(String name) {
		return name.equals(scene);
	}

	private void startScene(String name) {
		from.copyFrom(out);
		fade = 0;
		boolean toShoulder = "perch".equals(name);
		fadeTime = toShoulder ? 0.9f : FADE;
		arc = toShoulder ? 0.45f : 0;
		scene = name;
		sceneT = 0;
	}

	private void startFollow(double px, double py, double pz) {
		from.copyFrom(out);
		fade = 0;
		boolean offShoulder = "perch".equals(scene) || "sleep".equals(scene);
		fadeTime = offShoulder ? 0.7f : FADE;
		arc = offShoulder ? 0.3f : 0;
		scene = null;
		// pick the spring up where the pet is now
		x = px + out.rootP[0];
		y = model.flies() ? py + out.rootP[1] : y;
		z = pz + out.rootP[2];
		vx = vy = vz = 0;
		still = 0;
	}

	private void trackPlayer(float dt, double px, double py, double pz, float headYaw) {
		if (!Double.isNaN(lastPx)) {
			double d = Math.sqrt((px - lastPx) * (px - lastPx) + (pz - lastPz) * (pz - lastPz) + (py - lastPy) * (py - lastPy) * 0.3) / dt;
			speed += (d - speed) * (1 - Math.exp(-dt * 8));
		}
		boolean turned = Math.abs(angDiff((float) Math.toRadians(lastYaw), (float) Math.toRadians(headYaw))) > 0.02f;
		still = speed > 0.6 ? 0 : still + dt;
		afk = speed > 0.6 || turned ? 0 : afk + dt;
		lastPx = px;
		lastPy = py;
		lastPz = pz;
		lastYaw = headYaw;
	}

	private PetPose gaitPose;
	private float gaitAge = 1f;
	private float gaitMix;

	/**
	 * The idle and move loops mixed by {@code k}, into {@link #a}. Only the loops that show are sampled, and the skeleton
	 * at most 120 times a second - at hundreds of FPS, sampling both every frame was the pet's biggest cost (a player's
	 * recording, 2026-11-30: ~3% of the render thread). Where the pet stands still moves every frame.
	 */
	private void gait(float k, float dt) {
		if (gaitPose == null) {
			gaitPose = new PetPose(model);
		}
		gaitAge += dt;
		if (gaitAge < 1f / 120f && Math.abs(k - gaitMix) < 0.05f) {
			a.copyFrom(gaitPose);
			return;
		}
		if (k < 1) {
			sampleLoop(a, "idle", loopT);
		}
		if (k > 0) {
			sampleLoop(b, "move", loopT);
		}
		if (k >= 1) {
			a.copyFrom(b);
		} else {
			a.blendTowards(b, k);
		}
		gaitPose.copyFrom(a);
		gaitAge = 0;
		gaitMix = k;
	}

	private void sampleLoop(PetPose into, String name, float t) {
		PetModel.Clip clip = model.clips.get(name);
		float length = clip.seconds(model.fps);
		float period = length - SEAM;
		float u = t % period;
		into.sample(model, clip, u * model.fps);
		if (u < SEAM) {   // the seam: the loop's start fades in over its end
			b2().sample(model, clip, (u + period) * model.fps);
			b2().blendTowards(into, u / SEAM);
			into.copyFrom(b2());
		}
	}

	private void sampleScene(PetPose into, PetModel.Clip clip, float t, float length, float tailStart) {
		into.sample(model, clip, t * model.fps);
		if (tailStart >= 0 && sceneT > length) {
			float period = length - tailStart - SEAM;
			float u = (sceneT - length) % period;
			if (u < SEAM) {
				b2().sample(model, clip, (tailStart + u + period) * model.fps);
				b2().blendTowards(into, u / SEAM);
				into.copyFrom(b2());
			}
		}
	}

	private PetPose seam;

	private PetPose b2() {
		if (seam == null) {
			seam = new PetPose(model);
		}
		return seam;
	}

	/** Scene time for a clip that holds: plays through once, then loops its end from {@code start}. */
	private float tail(float t, float length, float start) {
		if (t < length) {
			return t;
		}
		float period = length - start - SEAM;
		return start + ((t - length) % period);
	}

	private static double dist(double ax, double ay, double az, double bx, double by, double bz) {
		return Math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by) + (az - bz) * (az - bz));
	}

	private static float angDiff(float from, float to) {
		float d = (float) ((to - from) % (Math.PI * 2));
		if (d > Math.PI) {
			d -= (float) (Math.PI * 2);
		}
		if (d < -Math.PI) {
			d += (float) (Math.PI * 2);
		}
		return d;
	}

	private static float smooth(float t) {
		t = clamp(t, 0, 1);
		return t * t * (3 - 2 * t);
	}

	private static float clamp(float v, float lo, float hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}

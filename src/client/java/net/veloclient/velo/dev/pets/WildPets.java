package net.veloclient.velo.dev.pets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.veloclient.velo.client.pvp.PvpCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Wild pets a Velo Bridge server places in its world ("wild_pets"): each habitat is a pet, a centre, a radius, a count
 * and a way of moving (walk, swim, fly). Every wild pet is a normal {@link PetBrain} following an invisible "owner" that
 * strolls between valid spots of its habitat - so it walks, idles, turns and does its tricks with its real animation.
 * Right-click one to make it do its trick. Purely local: nothing is sent back, the server pays nothing.
 *
 * <p>Performance: only the nearest {@link #MAX_DRAWN} within {@link #RANGE} blocks are simulated and drawn; farther
 * ones update at a lower rate; ground/water lookups happen when a new spot is picked, never per frame.
 */
final class WildPets implements PetsSettings {

	private static final double RANGE = 48;
	private static final double FAR = 24;
	private static final int MAX_DRAWN = 10;
	/** A little bigger than a follower pet, so they read from across the area. */
	private static final float SIZE = 1.3f;
	private static final WildPets SETTINGS = new WildPets();

	private record Habitat(String pet, double x, double y, double z, double r, int count, String mode) {
	}

	private static final class Agent {
		final Habitat h;
		final Random rng;
		PetBrain brain;
		double ox;
		double oy;
		double oz;
		double tx;
		double ty;
		double tz;
		float yaw;
		float pause;
		float nextTrick;
		float cooldown;
		long last;
		boolean placed;

		Agent(Habitat h, long seed) {
			this.h = h;
			this.rng = new Random(seed);
			nextTrick = 8 + rng.nextFloat() * 25;
		}
	}

	private static volatile List<Habitat> habitats = List.of();
	/** Render thread only. */
	private static List<Agent> agents = new ArrayList<>();
	private static List<Habitat> built = List.of();
	private static final List<Agent> drawn = new ArrayList<>();
	private static boolean useWasDown;

	private WildPets() {
	}

	@Override
	public boolean tricks() {
		return false;   // no shoulder to perch on - tricks come from the wander loop and clicks
	}

	@Override
	public float sleepAfter() {
		return Float.MAX_VALUE;
	}

	/** The bridge's "wild_pets" message: {habitats: [{pet, x, y, z, r, n, mode}]}. */
	static void set(JsonObject m) {
		List<Habitat> out = new ArrayList<>();
		JsonArray arr = m.has("habitats") && m.get("habitats").isJsonArray() ? m.getAsJsonArray("habitats") : new JsonArray();
		for (JsonElement e : arr) {
			try {
				JsonObject o = e.getAsJsonObject();
				String pet = o.get("pet").getAsString().replaceFirst("^pet_", "");
				if (pet.startsWith("mini") || !PetsModule.PETS.containsKey(pet)) {
					continue;   // Mini-Me needs a player skin
				}
				out.add(new Habitat(pet, o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(),
						o.has("r") ? o.get("r").getAsDouble() : 10, o.has("n") ? Math.min(8, o.get("n").getAsInt()) : 2,
						o.has("mode") ? o.get("mode").getAsString() : "walk"));
			} catch (RuntimeException ignored) {
				// skip a bad entry
			}
		}
		habitats = List.copyOf(out);
	}

	static void clear() {
		habitats = List.of();
	}

	/** Advances and adds the wild pets near the camera. Render thread. */
	static void addFrames(List<PetsModule.Frame> out) {
		List<Habitat> hs = habitats;
		if (hs != built) {
			built = hs;
			agents = new ArrayList<>();
			for (int i = 0; i < hs.size(); i++) {
				for (int k = 0; k < hs.get(i).count(); k++) {
					agents.add(new Agent(hs.get(i), i * 7919L + k * 104729L));
				}
			}
		}
		drawn.clear();
		if (agents.isEmpty()) {
			return;
		}
		double[] cam = PvpCompat.cameraPos();
		List<Object[]> near = new ArrayList<>();
		for (Agent a : agents) {
			double cx = a.placed ? a.ox : a.h.x();
			double cz = a.placed ? a.oz : a.h.z();
			double cy = a.placed ? a.oy : a.h.y();
			double d = Math.sqrt((cx - cam[0]) * (cx - cam[0]) + (cy - cam[1]) * (cy - cam[1]) + (cz - cam[2]) * (cz - cam[2]));
			if (d > RANGE + (a.placed ? 0 : a.h.r())) {
				if (a.brain != null && d > RANGE + 16) {
					a.brain = null;   // dropped far away; picks up again from its owner spot
				}
				continue;
			}
			if (!PvpCompat.isLoaded(cx, cz)) {
				continue;   // frozen until its chunk is there
			}
			near.add(new Object[] {a, d});
		}
		near.sort(java.util.Comparator.comparingDouble(o -> (double) o[1]));
		long now = System.nanoTime();
		for (int i = 0; i < near.size() && drawn.size() < MAX_DRAWN; i++) {
			Agent a = (Agent) near.get(i)[0];
			double d = (double) near.get(i)[1];
			if (a.brain == null) {
				PetModel model = PetModel.load(a.h.pet());
				if (model == null) {
					continue;
				}
				a.brain = new PetBrain(model);
				a.last = 0;
			}
			if (!a.placed && !place(a)) {
				continue;
			}
			float dt = a.last == 0 ? 0.016f : (now - a.last) / 1e9f;
			// far ones: ~30 updates a second is plenty (the pose just holds between them)
			if (a.last == 0 || d < FAR || dt > 0.033f) {
				a.last = now;
				step(a, Math.min(dt, 0.1f));
			}
			drawn.add(a);
			out.add(new PetsModule.Frame(a.brain, a.ox, a.oy, a.oz, (float) (a.ox - cam[0]), (float) (a.oy - cam[1]), (float) (a.oz - cam[2]), null));
		}
	}

	/** First appearance: a valid spot in the habitat. */
	private static boolean place(Agent a) {
		for (int i = 0; i < 8; i++) {
			if (pick(a)) {
				a.ox = a.tx;
				a.oy = a.ty;
				a.oz = a.tz;
				a.placed = true;
				a.pause = a.rng.nextFloat() * 4;
				pick(a);
				return true;
			}
		}
		return false;
	}

	private static float lift(Agent a) {
		return a.brain == null ? 0 : a.brain.model.follow[1] * PetBrain.PIXEL * SIZE;
	}

	/** A new target the pet can actually use; false if this try didn't find one. */
	private static boolean pick(Agent a) {
		Habitat h = a.h;
		double ang = a.rng.nextDouble() * Math.PI * 2;
		double rad = Math.sqrt(a.rng.nextDouble()) * h.r();
		double x = h.x() + Math.cos(ang) * rad;
		double z = h.z() + Math.sin(ang) * rad;
		switch (h.mode()) {
			case "swim" -> {
				if (!PvpCompat.isWater(x, h.y() - 0.5, z)) {
					return false;
				}
				double bed = PvpCompat.groundBelow(x, h.y() - 0.5, z, 24);
				double lo = Math.max(Double.isNaN(bed) ? h.y() - 6 : bed + 0.8, h.y() - 2.4);
				double hi = h.y() - 0.7;
				if (hi < lo) {
					return false;
				}
				a.ty = lo + a.rng.nextDouble() * (hi - lo) - lift(a);
			}
			case "fly", "float" -> {
				double g = PvpCompat.groundBelow(x, h.y() + 24, z, 48);
				if (Double.isNaN(g)) {
					return false;
				}
				double over = "fly".equals(h.mode()) ? 2.5 + a.rng.nextDouble() * 5 : 1.2 + a.rng.nextDouble() * 2.2;
				a.ty = Math.max(g, h.y()) + over - lift(a);
			}
			default -> {
				double g = PvpCompat.groundBelow(x, h.y() + 5, z, 12);
				if (Double.isNaN(g) || Math.abs(g - h.y()) > 4.5 || PvpCompat.isWater(x, g + 0.2, z)) {
					return false;
				}
				if (a.placed && Math.abs(g - a.oy) > 3.2) {
					return false;   // no cliffs in one go
				}
				a.ty = g;
			}
		}
		a.tx = x;
		a.tz = z;
		return true;
	}

	private static void step(Agent a, float dt) {
		a.cooldown = Math.max(0, a.cooldown - dt);
		if (a.pause > 0) {
			a.pause -= dt;
			a.nextTrick -= dt;
			if (a.nextTrick <= 0) {
				trick(a);
				a.nextTrick = 15 + a.rng.nextFloat() * 35;
				a.pause = Math.max(a.pause, 3.5f);
			}
			if (a.pause <= 0) {
				for (int i = 0; i < 6 && !pick(a); i++) {
					// try a few spots
				}
			}
		} else {
			double dx = a.tx - a.ox;
			double dy = a.ty - a.oy;
			double dz = a.tz - a.oz;
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
			double speed = switch (a.h.mode()) {
				case "fly" -> 2.6;
				case "swim" -> 1.8;
				case "float" -> 1.2;
				default -> 1.5;
			};
			if (dist < 0.4) {
				a.pause = 2 + a.rng.nextFloat() * 7;
			} else {
				double k = Math.min(1, speed * dt / dist);
				a.ox += dx * k;
				a.oz += dz * k;
				a.oy += "walk".equals(a.h.mode()) ? dy * Math.min(1, dt * 6) : dy * k;
				float want = (float) Math.toDegrees(Math.atan2(-dx, dz));
				float diff = ((want - a.yaw) % 360 + 540) % 360 - 180;
				a.yaw += diff * Math.min(1, dt * 5);
			}
		}
		double ground = "walk".equals(a.h.mode()) ? PetsModule.groundFor(a.brain, new double[] {a.ox, a.oy, a.oz}) : Double.NaN;
		a.brain.update(dt, a.ox, a.oy, a.oz, a.yaw, a.yaw, SIZE, ground, SETTINGS, 0f);
	}

	/** Its trick, played where it stands: the invisible owner moves so the scene's start lines up with the pet. */
	private static void trick(Agent a) {
		double[] at = a.brain.position();
		double[] off = a.brain.trickOffset(a.yaw, SIZE);
		if (at != null && off != null && !a.brain.inScene()) {
			a.ox = at[0] - off[0];
			a.oz = at[2] - off[2];
			if (!"walk".equals(a.h.mode())) {
				a.oy = at[1] - off[1];
			}
			a.tx = a.ox;
			a.ty = a.oy;
			a.tz = a.oz;
			a.brain.ownerJumped();
		}
		a.brain.act("trick");
	}

	/** Left- or right-click on a wild pet: it does its trick. Client tick. */
	static void tick() {
		boolean down = useDown() || attackDown();
		boolean pressed = down && !useWasDown;
		useWasDown = down;
		if (!pressed || drawn.isEmpty()) {
			return;
		}
		double[] cam = PvpCompat.cameraPos();
		float[] rot = PvpCompat.cameraRotation();
		double yaw = Math.toRadians(rot[0]);
		double pitch = Math.toRadians(rot[1]);
		double lx = -Math.sin(yaw) * Math.cos(pitch);
		double ly = -Math.sin(pitch);
		double lz = Math.cos(yaw) * Math.cos(pitch);
		Agent best = null;
		double bestT = 7;
		for (Agent a : drawn) {
			double[] p = a.brain == null ? null : a.brain.position();
			if (p == null) {
				continue;
			}
			double px = p[0] - cam[0];
			double py = p[1] + 0.4 - cam[1];
			double pz = p[2] - cam[2];
			double t = px * lx + py * ly + pz * lz;
			if (t < 0 || t > bestT) {
				continue;
			}
			double ex = px - lx * t;
			double ey = py - ly * t;
			double ez = pz - lz * t;
			if (ex * ex + ey * ey + ez * ez < 0.9 * 0.9) {
				best = a;
				bestT = t;
			}
		}
		if (best != null && best.cooldown <= 0) {
			best.cooldown = 3;
			best.pause = Math.max(best.pause, 4);
			trick(best);
			PvpCompat.playUiSound("minecraft:entity.allay.item_given", 0.9f + best.rng.nextFloat() * 0.4f, 0.6f);
		}
	}

	private static boolean attackDown() {
		//? if <26.1 {
		return net.minecraft.client.MinecraftClient.getInstance().options.attackKey.isPressed();
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().options.keyAttack.isDown();
		*///?}
	}

	private static boolean useDown() {
		//? if <26.1 {
		return net.minecraft.client.MinecraftClient.getInstance().options.useKey.isPressed();
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().options.keyUse.isDown();
		*///?}
	}
}

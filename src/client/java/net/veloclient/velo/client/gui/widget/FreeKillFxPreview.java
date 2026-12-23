package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.killfx.KillFxManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The free kill effects in a GUI, as they look in the world: the same spawns as {@code KillEffectsModule}, each particle
 * ticked the way its vanilla class ticks it (speed, drag, gravity, lifetime, size, colour, sprite frames), the vanilla
 * lightning bolt's shape, and your own player dying under it. A function of the clock alone, so any number of tiles can
 * show it.
 */
public final class FreeKillFxPreview {

	/** How long the victim stands there before the hit. */
	private static final float HIT = 0.6f;
	private static final float PITCH = (float) Math.toRadians(16);
	private static final float PPB = ModelScene.PIXELS_PER_BLOCK;
	/** Where the module spawns, above the victim's feet. */
	private static final double SPAWN = 0.9;

	private static final Identifier[] GLOW = {Identifier.of("minecraft", "textures/particle/glow.png")};
	// The sprite lists in the order the game's particle files give them.
	private static final Identifier[] GENERIC_DOWN = frames("generic", 8, true);
	private static final Identifier[] GENERIC = frames("generic", 8, false);
	private static final Identifier[] SOUL = frames("soul", 11, false);
	private static final Identifier[] GLITTER = frames("glitter", 8, true);
	private static final Identifier[] SPARK = frames("spark", 8, true);
	private static final Identifier[] EXPLOSION = frames("explosion", 16, false);

	private enum Type { SPARK, DUST, SOUL, EXPLOSION, TOTEM, FIREWORK, PORTAL, REVERSE_PORTAL }

	private static final class Particle {
		Type type;
		double x, y, z, xd, yd, zd, sx, sy, sz;
		double px, py, pz;
		float size, r = 1, g = 1, b = 1;
		int life, frame;
	}

	private final Random random;
	private final List<Particle> particles = new ArrayList<>(256);

	private FreeKillFxPreview(String id) {
		this.random = new Random(id.hashCode() * 31L + 7);
	}

	private static Identifier[] frames(String name, int count, boolean reversed) {
		Identifier[] out = new Identifier[count];
		for (int i = 0; i < count; i++) {
			out[i] = Identifier.of("minecraft", "textures/particle/" + name + "_" + (reversed ? count - 1 - i : i) + ".png");
		}
		return out;
	}

	/** Seconds one round of {@code id} takes: the wait, the effect's longest life, a short pause. */
	private static float length(String id) {
		return HIT + switch (id) {
			case "free_surge" -> 1.2f;
			case "free_soul" -> 2.4f;
			case "free_void" -> 3.1f;
			case "free_firework" -> 3.1f;
			case "free_totem" -> 3.7f;
			case "free_lightning" -> 1.4f;
			default -> 3.8f;
		};
	}

	/** Draws {@code id} (a key of {@link KillFxManager#FREE}) with the victim's feet at ({@code cx}, {@code feetY}). */
	public static void draw(DrawContext context, String id, float cx, float feetY, float scale, double yaw) {
		float clock = (System.currentTimeMillis() % 3_600_000L) / 1000f % length(id);
		float t = clock - HIT;
		ModelScene scene = new ModelScene((float) yaw, PITCH);
		KillFxGuiRenderer.death(scene, t < 0 ? -1 : t);
		if (t >= 0) {
			FreeKillFxPreview fx = new FreeKillFxPreview(id);
			fx.spawn(id);
			fx.render(scene, t * 20);
			if (id.equals("free_lightning")) {
				fx.bolt(scene, (int) (t * 20));
			}
		}
		scene.bake().draw(context, cx, feetY, scale / PPB);
	}

	// ------------------------------------------------------------------ the module's spawns

	private void spawn(String id) {
		double y = SPAWN;
		switch (id) {
			case "free_burst" -> {
				int color = KillFxManager.freeColor() & 0xFFFFFF;
				for (int wave = 0; wave < 3; wave++) {
					for (int i = 0; i < 70; i++) {
						double angle = random.nextDouble() * Math.PI * 2;
						double speed = 0.25 + random.nextDouble() * 0.55;
						dust(0, y + 0.5 + wave * 0.4, 0, Math.cos(angle) * speed, 0.15 + random.nextDouble() * 0.55, Math.sin(angle) * speed, color, 1.8f);
					}
				}
			}
			case "free_soul" -> {
				for (int i = 0; i < 90; i++) {
					double angle = random.nextDouble() * Math.PI * 2;
					double radius = 1.5 + random.nextDouble() * 1.5;
					double x = Math.cos(angle) * radius, z = Math.sin(angle) * radius;
					soul(x, y + random.nextDouble(), z, -x * 0.06, 0.08, -z * 0.06);
				}
				for (int i = 0; i < 3; i++) {
					explosion(0, y + i * 0.4, 0);
				}
			}
			case "free_totem" -> {
				for (int i = 0; i < 90; i++) {
					double angle = random.nextDouble() * Math.PI * 2;
					double speed = 0.25 + random.nextDouble() * 0.45;
					totem(0, y + 0.5, 0, Math.cos(angle) * speed, random.nextDouble() * 0.6, Math.sin(angle) * speed);
				}
			}
			case "free_firework" -> {
				for (int i = 0; i < 6; i++) {
					firework(0, y + i * 0.5, 0, 0, 0.15, 0);
				}
				for (int r = 0; r < 2; r++) {
					ring(Type.FIREWORK, y + 0.5 + r * 0.8, 1.0 + r * 0.7, 20);
				}
			}
			case "free_void" -> {
				for (int i = 0; i < 80; i++) {
					double angle = random.nextDouble() * Math.PI * 2;
					double x = Math.cos(angle) * 2.2, z = Math.sin(angle) * 2.2;
					portal(x, y + random.nextDouble() * 2, z, -x * 0.09, 0.03, -z * 0.09);
				}
				reversePortal(0, y + 0.5, 0, 0, 0.1, 0);
			}
			case "free_surge" -> {
				for (int i = 0; i < 5; i++) {
					ring(Type.SPARK, y + i * 0.45, 0.5 + i * 0.5, 18);
				}
				for (int i = 0; i < 30; i++) {
					spark(0, y + random.nextDouble() * 2, 0, (random.nextDouble() - 0.5) * 0.3, 0, (random.nextDouble() - 0.5) * 0.3);
				}
			}
			case "free_confetti" -> {
				int[] colors = {0xFF3030, 0x30FF30, 0x3030FF, 0xFFFF30, 0xFF30FF, 0x30FFFF};
				for (int i = 0; i < 100; i++) {
					double x = (random.nextDouble() - 0.5) * 3;
					double z = (random.nextDouble() - 0.5) * 3;
					int color = colors[random.nextInt(colors.length)];
					dust(x, y + 1.5 + random.nextDouble() * 1.5, z, 0, -0.05, 0, color, 1.3f);
				}
			}
			default -> {
				for (int r = 0; r < 3; r++) {
					ring(Type.SPARK, y + r * 0.7, 1.0 + r * 0.6, 24);
				}
				for (int i = 0; i < 80; i++) {
					spark(0, y + i * 0.25, 0, (random.nextDouble() - 0.5) * 0.15, 0, (random.nextDouble() - 0.5) * 0.15);
				}
			}
		}
	}

	private void ring(Type type, double y, double radius, int count) {
		for (int i = 0; i < count; i++) {
			double angle = Math.PI * 2 * i / count;
			double x = Math.cos(angle) * radius, z = Math.sin(angle) * radius;
			if (type == Type.SPARK) {
				spark(x, y, z, 0, 0.02, 0);
			} else {
				firework(x, y, z, 0, 0.02, 0);
			}
		}
	}

	// ------------------------------------------------------------------ vanilla's particle constructors

	private Particle add(Type type, double x, double y, double z) {
		Particle p = new Particle();
		p.type = type;
		p.x = p.sx = x;
		p.y = p.sy = y;
		p.z = p.sz = z;
		p.size = 0.1f * (random.nextFloat() * 0.5f + 0.5f) * 2;
		particles.add(p);
		return p;
	}

	/** The base particle's velocity: the given one with jitter, then rescaled to its own speed. */
	private void jitter(Particle p, double vx, double vy, double vz) {
		double x = vx + (random.nextFloat() * 2 - 1) * 0.4;
		double y = vy + (random.nextFloat() * 2 - 1) * 0.4;
		double z = vz + (random.nextFloat() * 2 - 1) * 0.4;
		double speed = (random.nextFloat() + random.nextFloat() + 1) * 0.15;
		double length = Math.sqrt(x * x + y * y + z * z);
		velocity(p, x / length * speed * 0.4, y / length * speed * 0.4 + 0.1, z / length * speed * 0.4);
	}

	private static void velocity(Particle p, double x, double y, double z) {
		p.xd = x;
		p.yd = y;
		p.zd = z;
	}

	private void spark(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = add(Type.SPARK, x, y, z);
		velocity(p, vx * 0.25, vy * 0.25, vz * 0.25);
		p.size *= 0.75f;
		p.g = 0.9f;
		p.life = 2 + random.nextInt(2);
	}

	private void dust(double x, double y, double z, double vx, double vy, double vz, int color, float scale) {
		Particle p = add(Type.DUST, x, y, z);
		jitter(p, vx, vy, vz);
		velocity(p, p.xd * 0.1, p.yd * 0.1, p.zd * 0.1);
		p.size *= 0.75f * scale;
		p.life = (int) Math.max((int) (8 / (random.nextFloat() * 0.8 + 0.2)) * scale, 1);
		float f = random.nextFloat() * 0.4f + 0.6f;
		p.r = (random.nextFloat() * 0.2f + 0.8f) * ((color >> 16 & 255) / 255f) * f;
		p.g = (random.nextFloat() * 0.2f + 0.8f) * ((color >> 8 & 255) / 255f) * f;
		p.b = (random.nextFloat() * 0.2f + 0.8f) * ((color & 255) / 255f) * f;
	}

	private void soul(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = add(Type.SOUL, x, y, z);
		jitter(p, vx, vy, vz);
		velocity(p, p.xd * 0.01 + vx, p.yd * 0.01 + vy, p.zd * 0.01 + vz);
		p.x += (random.nextFloat() - random.nextFloat()) * 0.05f;
		p.y += (random.nextFloat() - random.nextFloat()) * 0.05f;
		p.z += (random.nextFloat() - random.nextFloat()) * 0.05f;
		p.size *= 1.5f;
		p.life = (int) (8 / (random.nextFloat() * 0.8 + 0.2)) + 4;
	}

	private void explosion(double x, double y, double z) {
		Particle p = add(Type.EXPLOSION, x, y, z);
		p.life = 6 + random.nextInt(4);
		p.r = p.g = p.b = random.nextFloat() * 0.6f + 0.4f;
		p.size = 2;
	}

	private void totem(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = add(Type.TOTEM, x, y, z);
		velocity(p, vx, vy, vz);
		p.size *= 0.75f;
		p.life = 60 + random.nextInt(12);
		if (random.nextInt(4) == 0) {
			p.r = 0.6f + random.nextFloat() * 0.2f;
			p.g = 0.6f + random.nextFloat() * 0.3f;
			p.b = random.nextFloat() * 0.2f;
		} else {
			p.r = 0.1f + random.nextFloat() * 0.2f;
			p.g = 0.4f + random.nextFloat() * 0.3f;
			p.b = random.nextFloat() * 0.2f;
		}
	}

	private void firework(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = add(Type.FIREWORK, x, y, z);
		velocity(p, vx, vy, vz);
		p.size *= 0.75f;
		p.life = 48 + random.nextInt(12);
	}

	private Particle portal(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = add(Type.PORTAL, x, y, z);
		velocity(p, vx, vy, vz);
		p.size = 0.1f * (random.nextFloat() * 0.2f + 0.5f);
		float f = random.nextFloat() * 0.6f + 0.4f;
		p.r = f * 0.9f;
		p.g = f * 0.3f;
		p.b = f;
		p.life = (int) (random.nextFloat() * 10) + 40;
		p.frame = random.nextInt(8);
		// it starts its velocity away and flies back to where it was spawned
		p.x += vx;
		p.y += vy;
		p.z += vz;
		return p;
	}

	private void reversePortal(double x, double y, double z, double vx, double vy, double vz) {
		Particle p = portal(x, y, z, vx, vy, vz);
		p.type = Type.REVERSE_PORTAL;
		p.x = x;
		p.y = y;
		p.z = z;
		p.size *= 1.5f;
		p.life = (int) (random.nextFloat() * 2) + 60;
	}

	// ------------------------------------------------------------------ vanilla's ticks

	private static void tick(Particle p, int age) {
		p.px = p.x;
		p.py = p.y;
		p.pz = p.z;
		switch (p.type) {
			case EXPLOSION -> {
			}
			case PORTAL -> {
				float g = (float) age / p.life;
				float f = 1 - (-g + g * g * 2);
				p.x = p.sx + p.xd * f;
				p.y = p.sy + p.yd * f + (1 - g);
				p.z = p.sz + p.zd * f;
			}
			case REVERSE_PORTAL -> {
				float f = (float) age / p.life;
				p.x += p.xd * f;
				p.y += p.yd * f;
				p.z += p.zd * f;
			}
			default -> {
				float gravity = p.type == Type.TOTEM ? 1.25f : p.type == Type.FIREWORK ? 0.1f : 0;
				float friction = p.type == Type.TOTEM ? 0.6f : p.type == Type.FIREWORK ? 0.91f : 0.96f;
				p.yd -= 0.04 * gravity;
				double before = p.y;
				p.x += p.xd;
				p.y += p.yd;
				p.z += p.zd;
				boolean ground = false;
				// The floor the victim stands on (sparks pass through it).
				if (p.type != Type.SPARK && p.y < 0 && p.yd < 0) {
					p.y = 0;
					ground = true;
				}
				if (p.type == Type.DUST && p.y == before) {
					p.xd *= 1.1;
					p.zd *= 1.1;
				}
				p.xd *= friction;
				p.yd *= friction;
				p.zd *= friction;
				if (ground) {
					p.xd *= 0.7;
					p.zd *= 0.7;
				}
			}
		}
	}

	private void render(ModelScene scene, float ticks) {
		int whole = (int) ticks;
		float partial = ticks - whole;
		for (Particle p : particles) {
			if (whole > p.life) {
				continue;
			}
			// one tick ahead, so the position between two ticks can be drawn
			for (int age = 1; age <= whole + 1; age++) {
				tick(p, age);
			}
			double x = p.px + (p.x - p.px) * partial, y = p.py + (p.y - p.py) * partial, z = p.pz + (p.z - p.pz) * partial;
			float age = (float) whole / p.life;
			float size = p.size;
			float alpha = 1;
			Identifier[] art;
			int frame = -1;
			switch (p.type) {
				case SPARK -> art = GLOW;
				case DUST -> {
					art = GENERIC_DOWN;
					size *= Math.max(0, Math.min(1, ticks / p.life * 32));
				}
				case SOUL -> art = SOUL;
				case EXPLOSION -> art = EXPLOSION;
				case TOTEM, FIREWORK -> {
					art = p.type == Type.TOTEM ? GLITTER : SPARK;
					if (whole > p.life / 2) {
						alpha = 1 - (whole - p.life / 2f) / p.life;
					}
				}
				case PORTAL -> {
					art = GENERIC;
					frame = p.frame;
					float f = 1 - Math.min(1, ticks / p.life);
					size *= 1 - f * f;
				}
				default -> {
					art = GENERIC;
					frame = p.frame;
					size *= Math.max(0, 1 - ticks / (p.life * 1.5f));
				}
			}
			if (frame < 0) {
				frame = Math.min(art.length - 1, (int) (age * (art.length - 1)));
			}
			int argb = Math.round(alpha * 255) << 24 | channel(p.r) << 16 | channel(p.g) << 8 | channel(p.b);
			scene.sprite(art[frame], (float) x * PPB, (float) y * PPB, (float) z * PPB, size * PPB, 1, 0, 0, 1, 1, argb);
		}
	}

	private static int channel(float v) {
		return Math.max(0, Math.min(255, Math.round(v * 255)));
	}

	// ------------------------------------------------------------------ the lightning bolt

	/** Vanilla's bolt: it stands for a few ticks and flashes again with a new shape, up to three times. */
	private void bolt(ModelScene scene, int ticks) {
		Random entity = new Random(41);
		long seed = entity.nextLong();
		int life = 2;
		int flashes = entity.nextInt(3) + 1;
		for (int i = 0; i < ticks; i++) {
			if (--life < 0) {
				if (flashes == 0) {
					return;
				}
				if (life < -entity.nextInt(10)) {
					flashes--;
					life = 1;
					seed = entity.nextLong();
				}
			}
		}
		float[] offsetX = new float[8];
		float[] offsetZ = new float[8];
		float x = 0;
		float z = 0;
		Random shape = new Random(seed);
		for (int i = 7; i >= 0; i--) {
			offsetX[i] = x;
			offsetZ[i] = z;
			x += shape.nextInt(11) - 5;
			z += shape.nextInt(11) - 5;
		}
		for (int shell = 0; shell < 4; shell++) {
			Random walk = new Random(seed);
			for (int branch = 0; branch < 3; branch++) {
				int top = branch > 0 ? 7 - branch : 7;
				int bottom = branch > 0 ? top - 2 : 0;
				float ax = offsetX[top] - x;
				float az = offsetZ[top] - z;
				for (int part = top; part >= bottom; part--) {
					float fromX = ax;
					float fromZ = az;
					int spread = branch == 0 ? 11 : 31;
					ax += walk.nextInt(spread) - spread / 2;
					az += walk.nextInt(spread) - spread / 2;
					// only the lowest segments are ever in the picture
					if (part > 2) {
						continue;
					}
					float upper = 0.1f + shell * 0.2f;
					float lower = 0.1f + shell * 0.2f;
					if (branch == 0) {
						upper *= part * 0.1f + 1;
						lower *= (part - 1) * 0.1f + 1;
					}
					side(scene, ax, az, part, fromX, fromZ, upper, lower, false, false, true, false);
					side(scene, ax, az, part, fromX, fromZ, upper, lower, true, false, true, true);
					side(scene, ax, az, part, fromX, fromZ, upper, lower, true, true, false, true);
					side(scene, ax, az, part, fromX, fromZ, upper, lower, false, true, false, false);
				}
			}
		}
	}

	/** An opaque white texel of a vanilla particle, for the bolt's flat colour. */
	private static final float[] WHITE = {0.56f, 0.56f, 0.56f, 0.56f, 0.56f, 0.56f, 0.56f, 0.56f};

	private void side(ModelScene scene, float x1, float z1, int part, float x2, float z2, float upper, float lower, boolean a, boolean b,
			boolean c, boolean d) {
		float y = (float) SPAWN + part * 16;
		float[] quad = {
				(x1 + (a ? lower : -lower)) * PPB, y * PPB, (z1 + (b ? lower : -lower)) * PPB,
				(x2 + (a ? upper : -upper)) * PPB, (y + 16) * PPB, (z2 + (b ? upper : -upper)) * PPB,
				(x2 + (c ? upper : -upper)) * PPB, (y + 16) * PPB, (z2 + (d ? upper : -upper)) * PPB,
				(x1 + (c ? lower : -lower)) * PPB, y * PPB, (z1 + (d ? lower : -lower)) * PPB};
		// The game adds this light on top; over the GUI's dark tiles a pale tint at the same strength reads the same.
		scene.quad(GENERIC[7], quad, WHITE, 0x22E6E6FF, 0);
	}
}

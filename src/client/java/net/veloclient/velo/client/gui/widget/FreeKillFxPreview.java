package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.killfx.KillFxManager;

/**
 * The free kill effects in a GUI: the same vanilla particles, in the same shapes as the module spawns them in the world
 * ({@code KillEffectsModule}), with the game's own particle textures, moving about the way vanilla moves them, over your
 * own skin. A function of the clock alone, so any number of tiles can show it.
 */
public final class FreeKillFxPreview {

	private static final float LOOP = 2.6f;
	/** How long the victim stands there before the hit. */
	private static final float HIT = 0.6f;
	private static final float PITCH = (float) Math.toRadians(16);

	private static final Identifier[] GLOW = {Identifier.of("minecraft", "textures/particle/glow.png")};
	private static final Identifier[] GENERIC = frames("generic", 8);
	private static final Identifier[] SOUL = frames("soul", 11);
	private static final Identifier[] GLITTER = frames("glitter", 8);
	private static final Identifier[] SPARK = frames("spark", 8);
	private static final Identifier[] EXPLOSION = frames("explosion", 16);

	private final DrawContext context;
	private final float cx;
	private final float feetY;
	private final float scale;
	private final float cos;
	private final float sin;
	/** Seconds since the hit. */
	private final float t;
	private long seed = 0x5DEECE66DL;

	private FreeKillFxPreview(DrawContext context, float cx, float feetY, float scale, double yaw, float t) {
		this.context = context;
		this.cx = cx;
		this.feetY = feetY;
		this.scale = scale;
		this.cos = (float) Math.cos(yaw);
		this.sin = (float) Math.sin(yaw);
		this.t = t;
	}

	private static Identifier[] frames(String name, int count) {
		Identifier[] out = new Identifier[count];
		for (int i = 0; i < count; i++) {
			out[i] = Identifier.of("minecraft", "textures/particle/" + name + "_" + i + ".png");
		}
		return out;
	}

	/** Draws {@code id} (a key of {@link KillFxManager#FREE}) with the victim's feet at ({@code cx}, {@code feetY}). */
	public static void draw(DrawContext context, String id, float cx, float feetY, float scale, double yaw) {
		float clock = (System.currentTimeMillis() % 3_600_000L) / 1000f % LOOP;
		if (clock < HIT) {
			KillFxGuiRenderer.figure(context, cx, feetY, scale, yaw, 255);
			return;
		}
		new FreeKillFxPreview(context, cx, feetY, scale, yaw, clock - HIT).effect(id);
	}

	private void effect(String id) {
		switch (id) {
			case "free_burst" -> colorBurst();
			case "free_soul" -> soulImplosion();
			case "free_totem" -> totemShatter();
			case "free_firework" -> fireworkSalute();
			case "free_void" -> voidPull();
			case "free_surge" -> electricSurge();
			case "free_confetti" -> confettiRain();
			default -> lightningStrike();
		}
	}

	// Heights are blocks above the victim's feet; the module's spawn point is 0.9 up. A tick is 1/20 s.

	private void lightningStrike() {
		if (t < 0.45f && ((int) (t * 14) & 3) != 3) {
			long shape = 0x9E3779B9L + (int) (t * 7);
			for (int pass = 0; pass < 2; pass++) {
				seed = shape;
				float x = 0;
				for (int i = 0; i < 10; i++) {
					float next = i == 9 ? 0 : (random() - 0.5f) * 1.1f;
					line(x, (10 - i) * 0.8f, next, (9 - i) * 0.8f, pass == 0 ? 0.3f : 0.09f, pass == 0 ? 0x607FA8FF : 0xFFF2F6FF);
					x = next;
				}
			}
		}
		for (int r = 0; r < 3; r++) {
			ring(GLOW, 0.9f + r * 0.7f, 1f + r * 0.6f, 24, 0.14f, 0x9FE8FF, 0.7f);
		}
		for (int i = 0; i < 60; i++) {
			float vx = (random() - 0.5f) * 0.15f, vz = (random() - 0.5f) * 0.15f;
			float life = 0.35f + random() * 0.5f;
			if (t < life) {
				put(GLOW, vx * t * 8, 0.9f + i * 0.25f, vz * t * 8, 0.13f, 0xC8F4FF, 1 - t / life);
			}
		}
	}

	private void colorBurst() {
		int color = KillFxManager.freeColor() & 0xFFFFFF;
		for (int wave = 0; wave < 3; wave++) {
			for (int i = 0; i < 36; i++) {
				float angle = random() * 6.2832f;
				float speed = 0.25f + random() * 0.55f;
				float up = 0.15f + random() * 0.55f;
				float life = 0.7f + random() * 1f;
				if (t < life) {
					float d = travel(0.9f) * speed * 0.45f;
					put(GENERIC, (float) Math.cos(angle) * d, 1.4f + wave * 0.4f + travel(0.9f) * up * 0.3f - t * t * 0.3f, (float) Math.sin(angle) * d,
							0.2f, color, fade(life), 1 - t / life);
				}
			}
		}
	}

	private void soulImplosion() {
		for (int i = 0; i < 60; i++) {
			float angle = random() * 6.2832f;
			float radius = 1.5f + random() * 1.5f;
			float y = 0.9f + random();
			float life = 1f + random() * 0.9f;
			if (t < life) {
				float left = radius * Math.max(0.05f, 1 - travel(0.96f) * 0.06f);
				put(SOUL, (float) Math.cos(angle) * left, y + travel(0.96f) * 0.08f, (float) Math.sin(angle) * left, 0.24f, 0xFFFFFF, fade(life), t / life);
			}
		}
		if (t < 0.45f) {
			for (int i = 0; i < 3; i++) {
				put(EXPLOSION, (random() - 0.5f) * 0.3f, 0.9f + i * 0.4f, 0, 0.95f, 0xE0E0E0, 1, t / 0.45f);
			}
		}
	}

	private void totemShatter() {
		for (int i = 0; i < 80; i++) {
			float angle = random() * 6.2832f;
			float speed = 0.25f + random() * 0.45f;
			float up = random() * 0.6f;
			int color = random() < 0.25f ? 0xD9D24A : random() < 0.5f ? 0x3FBF2E : 0x8FDA3C;
			float life = 1f + random();
			if (t < life) {
				// thrown out, slowed by drag, then sinking
				float d = travel(0.8f) * speed * 1.1f;
				float y = 1.4f + travel(0.8f) * up - 0.9f * t * t;
				put(GLITTER, (float) Math.cos(angle) * d, Math.max(0.05f, y), (float) Math.sin(angle) * d, 0.17f, color, fade(life), t / life);
			}
		}
	}

	private void fireworkSalute() {
		for (int i = 0; i < 6; i++) {
			spark(0, 0.9f + i * 0.5f + travel(0.91f) * 0.15f, 0);
		}
		for (int r = 0; r < 2; r++) {
			for (int i = 0; i < 20; i++) {
				float angle = 6.2832f * i / 20;
				float radius = 1f + r * 0.7f;
				spark((float) Math.cos(angle) * radius, 1.4f + r * 0.8f + travel(0.91f) * 0.02f - t * t * 0.25f, (float) Math.sin(angle) * radius);
			}
		}
	}

	private void spark(float x, float y, float z) {
		float life = 1f + random() * 0.8f;
		// vanilla's firework sparks twinkle out
		if (t < life && (t < life * 0.6f || ((int) (t * 20) & 1) == 0)) {
			put(SPARK, x, y, z, 0.22f, 0xFFFFFF, fade(life), 1 - t / life);
		}
	}

	private void voidPull() {
		for (int i = 0; i < 70; i++) {
			float angle = random() * 6.2832f;
			float y = 0.9f + random() * 2;
			float late = random() * 0.6f;
			float life = 0.9f + random() * 0.4f;
			float at = t - late;
			if (at > 0 && at < life) {
				float in = at / life;
				float radius = 2.2f * (1 - in * in);
				put(GENERIC, (float) Math.cos(angle + in) * radius, y + (1.4f - y) * in * in, (float) Math.sin(angle + in) * radius,
						0.16f, random() < 0.5f ? 0x8A2BE2 : 0xC45CFF, Math.min(1, in * 3), 0.6f);
			} else {
				random();
			}
		}
		for (int i = 0; i < 8; i++) {
			if (t < 1.2f) {
				put(GENERIC, (random() - 0.5f) * 0.3f, 1.4f + t * 1.6f * random(), 0, 0.2f, 0xE079FA, 1 - t / 1.2f, 0.8f);
			}
		}
	}

	private void electricSurge() {
		for (int r = 0; r < 5; r++) {
			float at = t - r * 0.09f;
			if (at > 0 && at < 0.55f) {
				float radius = 0.5f + r * 0.5f;
				for (int i = 0; i < 18; i++) {
					float angle = 6.2832f * i / 18;
					put(GLOW, (float) Math.cos(angle) * radius, 0.9f + r * 0.45f + at * 0.4f, (float) Math.sin(angle) * radius, 0.15f, 0xD8FBFF, 1 - at / 0.55f);
				}
			}
		}
		for (int i = 0; i < 30; i++) {
			float x = (random() - 0.5f) * 0.3f, z = (random() - 0.5f) * 0.3f, y = 0.9f + random() * 2;
			float life = 0.4f + random() * 0.8f;
			if (t < life) {
				put(GLOW, x * t * 14, y, z * t * 14, 0.13f, 0x9FE8FF, 1 - t / life);
			}
		}
	}

	private void confettiRain() {
		int[] colors = {0xFF3030, 0x30FF30, 0x3030FF, 0xFFFF30, 0xFF30FF, 0x30FFFF};
		for (int i = 0; i < 90; i++) {
			float x = (random() - 0.5f) * 3, z = (random() - 0.5f) * 3;
			int color = colors[(int) (random() * colors.length)];
			float y = 2.4f + random() * 1.5f - t * (1f + random() * 0.5f);
			if (y > 0.05f) {
				put(GENERIC, x, y, z, 0.15f, color, 1, 0.9f);
			}
		}
	}

	private void ring(Identifier[] art, float y, float radius, int count, float size, int rgb, float life) {
		if (t >= life) {
			return;
		}
		for (int i = 0; i < count; i++) {
			float angle = 6.2832f * i / count;
			put(art, (float) Math.cos(angle) * radius, y + t * 0.4f, (float) Math.sin(angle) * radius, size, rgb, 1 - t / life);
		}
	}

	/** The distance factor of a speed (blocks per tick) after {@code t} seconds under vanilla's per-tick drag. */
	private float travel(float drag) {
		return (float) ((1 - Math.pow(drag, t * 20)) / (1 - drag));
	}

	private float fade(float life) {
		return Math.min(1, (life - t) * 4);
	}

	private float random() {
		seed = (seed * 0x5DEECE66DL + 0xBL) & 0xFFFFFFFFFFFFL;
		return (seed >>> 24) / (float) (1 << 24);
	}

	private void put(Identifier[] art, float x, float y, float z, float size, int rgb, float alpha) {
		put(art, x, y, z, size, rgb, alpha, 0);
	}

	/** One particle, {@code size} blocks across, showing the frame at {@code age} (0..1) of its sheet. */
	private void put(Identifier[] art, float x, float y, float z, float size, int rgb, float alpha, float age) {
		if (alpha <= 0.02f) {
			return;
		}
		float zr = x * sin + z * cos;
		float sx = cx + (x * cos - z * sin) * scale;
		float sy = feetY - (y * (float) Math.cos(PITCH) - zr * (float) Math.sin(PITCH)) * scale;
		float half = Math.max(0.8f, size * scale / 2);
		Identifier texture = art[Math.max(0, Math.min(art.length - 1, (int) (age * art.length)))];
		int argb = Math.round(Math.min(1, alpha) * 255) << 24 | rgb;
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(sx - half, sy - half);
		context.getMatrices().scale(half / 4, half / 4);
		context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, texture, 0, 0, 0, 0, 8, 8, 8, 8, argb);
		context.getMatrices().popMatrix();
	}

	/** A straight piece of the bolt, {@code width} blocks thick. */
	private void line(float x1, float y1, float x2, float y2, float width, int argb) {
		float ax = cx + x1 * scale, ay = feetY - y1 * scale;
		float dx = (x2 - x1) * scale, dy = -(y2 - y1) * scale;
		float length = (float) Math.sqrt(dx * dx + dy * dy);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(ax, ay);
		context.getMatrices().rotate((float) Math.atan2(dy, dx));
		context.getMatrices().scale(length / 8, Math.max(1f, width * scale) / 8);
		context.fill(0, -4, 9, 4, argb);
		context.getMatrices().popMatrix();
	}
}

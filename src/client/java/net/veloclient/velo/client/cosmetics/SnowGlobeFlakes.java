package net.veloclient.velo.client.cosmetics;

import java.util.Random;

/**
 * The snow inside the Snow Globe cloak: at rest there is none to see; a shake lifts the flakes off the snow bed, they
 * swirl, drift down and melt back into it. Coordinates are those of the cloak's art (tools/cosmetics/cape3d/capes/
 * snow_globe.glsl): the outside face is x -5..5, y -8..8 (up), the glass a circle at ({@link #CX}, {@link #CY}).
 * Plain Java, no game classes.
 */
final class SnowGlobeFlakes {

	static final float CX = 0f, CY = 1.45f, RADIUS = 4.4f;
	static final int COUNT = 190;

	final float[] x = new float[COUNT], y = new float[COUNT], size = new float[COUNT], alpha = new float[COUNT];
	private final float[] vx = new float[COUNT], vy = new float[COUNT], rest = new float[COUNT], phase = new float[COUNT], age = new float[COUNT];
	private final boolean[] flying = new boolean[COUNT];
	private final Random random;
	private float swirl, time;
	private int visible;

	SnowGlobeFlakes(long seed) {
		random = new Random(seed);
		for (int i = 0; i < COUNT; i++) {
			// where this flake lies when still: somewhere on the snow bed
			rest[i] = CY - 2.15f - random.nextFloat() * 1.35f;
			float half = (float) Math.sqrt(Math.max(0.2f, RADIUS * RADIUS - (rest[i] - CY) * (rest[i] - CY))) * 0.9f;
			x[i] = CX + (random.nextFloat() * 2 - 1) * half;
			y[i] = rest[i];
			size[i] = 0.055f + random.nextFloat() * random.nextFloat() * 0.13f;
			phase[i] = random.nextFloat() * 6.283f;
		}
	}

	/** Whether any flake can be seen. */
	boolean active() {
		return visible > 0;
	}

	/** A jolt; {@code strength} 0..1. */
	void shake(float strength) {
		swirl += (random.nextBoolean() ? 1 : -1) * strength * 2.2f;
		swirl = Math.max(-2.8f, Math.min(2.8f, swirl));
		for (int i = 0; i < COUNT; i++) {
			if (random.nextFloat() > 0.25f + 0.75f * strength) {
				continue;
			}
			if (!flying[i]) {
				age[i] = 0;
				y[i] = rest[i];
				flying[i] = true;
			}
			vx[i] += (random.nextFloat() - 0.5f) * 8f * strength;
			vy[i] = Math.min(11f, vy[i] + (2.5f + random.nextFloat() * 8f) * strength);
		}
		visible = 1;
	}

	void step(float dt) {
		time += dt;
		swirl *= (float) Math.exp(-dt * 0.65f);
		float follow = 1f - (float) Math.exp(-dt * 1.8f);
		visible = 0;
		for (int i = 0; i < COUNT; i++) {
			if (!flying[i]) {
				alpha[i] = Math.max(0f, alpha[i] - dt * 1.1f);
				if (alpha[i] > 0f) {
					visible++;
				}
				continue;
			}
			visible++;
			age[i] += dt;
			alpha[i] = Math.min(1f, alpha[i] + dt * 7f);
			float dx = x[i] - CX, dy = y[i] - CY;
			float fall = 0.55f + size[i] * 4f;
			float tx = -dy * swirl * 0.42f + (float) Math.sin(time * 1.7f + phase[i]) * 0.4f;
			float ty = dx * swirl * 0.42f - fall;
			vx[i] += (tx - vx[i]) * follow;
			vy[i] += (ty - vy[i]) * follow;
			x[i] += vx[i] * dt;
			y[i] += vy[i] * dt;
			// the glass
			dx = x[i] - CX;
			dy = y[i] - CY;
			float d = (float) Math.sqrt(dx * dx + dy * dy), limit = RADIUS * 0.93f;
			if (d > limit) {
				float nx = dx / d, ny = dy / d;
				x[i] = CX + nx * limit;
				y[i] = CY + ny * limit;
				float out = vx[i] * nx + vy[i] * ny;
				if (out > 0) {
					vx[i] -= 1.35f * out * nx;
					vy[i] -= 1.35f * out * ny;
				}
			}
			if (y[i] <= rest[i] && vy[i] < 0 && age[i] > 0.5f) {
				flying[i] = false;
				y[i] = rest[i];
				vx[i] = 0;
				vy[i] = 0;
			}
		}
	}
}

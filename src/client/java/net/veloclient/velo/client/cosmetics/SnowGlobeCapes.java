package net.veloclient.velo.client.cosmetics;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The Snow Globe cloak is calm until its wearer shakes it: a jump, a landing or a knock stirs up the snow
 * ({@link SnowGlobeFlakes}). While flakes are in the air that wearer gets a texture of their own - the cloak's current
 * frame with the flakes on top; otherwise the normal animation is used and nothing is painted. Purely visual and local:
 * each client decides from how the players it sees move.
 */
public final class SnowGlobeCapes {

	private static final String ITEM_ID = "cape_snow_globe";
	private static final int MAX_WEARERS = 8;
	private static final long PAINT_EVERY_NANOS = 33_000_000L;
	/** Change of speed (blocks a second, over three ticks) that counts as a shake: more than walking off or stopping. */
	private static final double SHAKE = 4.6;

	private static final Map<Integer, Wearer> WEARERS = new HashMap<>();

	private static final class Wearer {
		final int entityId;
		final SnowGlobeFlakes flakes;
		Identifier id;
		AnimatedCapeAsset.SmoothTexture texture;
		int width, height;
		double[] last;
		final double[][] speed = new double[3][3];
		int ticks, quiet;
		long lastUsed, lastPaint, lastFrame = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();

		Wearer(int entityId) {
			this.entityId = entityId;
			this.flakes = new SnowGlobeFlakes(entityId * 31L + 7);
		}
	}

	private SnowGlobeCapes() {
	}

	/** The texture to draw {@code definition} with on entity {@code entityId}: with snow in the air, or {@code fallback}. */
	public static Identifier texture(CapeDefinition definition, int entityId, Identifier fallback) {
		String itemId = definition.sourceItemId() != null ? definition.sourceItemId() : definition.id();
		if (!ITEM_ID.equals(itemId)) {
			return fallback;
		}
		AnimatedCapeAsset art = AnimatedCapeAsset.existing(definition.id());
		if (art == null || !art.identifier().equals(fallback)) {
			return fallback;
		}
		long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
		Wearer w = WEARERS.get(entityId);
		if (w == null) {
			if (WEARERS.size() >= MAX_WEARERS) {
				return fallback;
			}
			w = new Wearer(entityId);
			WEARERS.put(entityId, w);
		}
		w.lastUsed = now;
		float dt = Math.min(.05f, (now - w.lastFrame) / 1e9f);
		w.lastFrame = now;
		if (!w.flakes.active()) {
			return fallback;
		}
		w.flakes.step(dt);
		if (w.texture == null || w.width != art.width() || w.height != art.height()) {
			create(w, art.width(), art.height());
			paint(w, art);
		} else if (now - w.lastPaint >= PAINT_EVERY_NANOS) {
			paint(w, art);
		}
		return w.id;
	}

	/** Feels the wearers' movement and frees those nobody has drawn for a few seconds. Called every client tick. */
	public static void tick() {
		long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
		for (Iterator<Map.Entry<Integer, Wearer>> it = WEARERS.entrySet().iterator(); it.hasNext(); ) {
			Wearer w = it.next().getValue();
			if (now - w.lastUsed > 5_000_000_000L) {
				if (w.id != null) {
					MinecraftClient.getInstance().getTextureManager().destroyTexture(w.id);
				}
				it.remove();
				continue;
			}
			feel(w, GazeTargets.position(w.entityId));
		}
	}

	private static void feel(Wearer w, double[] at) {
		if (at == null || w.last == null) {
			w.last = at;
			w.ticks = 0;
			return;
		}
		double vx = (at[0] - w.last[0]) * 20, vy = (at[1] - w.last[1]) * 20, vz = (at[2] - w.last[2]) * 20;
		w.last = at;
		if (vx * vx + vy * vy + vz * vz > 60 * 60) {
			w.ticks = 0; // a teleport, not a throw
			return;
		}
		double[] before = w.speed[w.ticks % 3]; // three ticks ago
		double change = w.ticks < 3 ? 0 : Math.sqrt((vx - before[0]) * (vx - before[0]) + (vy - before[1]) * (vy - before[1])
				+ (vz - before[2]) * (vz - before[2]));
		before[0] = vx;
		before[1] = vy;
		before[2] = vz;
		w.ticks++;
		if (w.quiet > 0) {
			w.quiet--;
		} else if (change > SHAKE) {
			w.flakes.shake((float) Math.min(1.0, 0.35 + (change - SHAKE) / 6.0));
			w.quiet = 5;
		}
	}

	private static void create(Wearer w, int width, int height) {
		if (w.id == null) {
			w.id = Identifier.of("velo-client", "cape_snow_" + w.entityId);
		} else {
			MinecraftClient.getInstance().getTextureManager().destroyTexture(w.id);
		}
		w.width = width;
		w.height = height;
		w.texture = new AnimatedCapeAsset.SmoothTexture(() -> "snow globe cloak " + w.entityId, width, height);
		w.texture.getImage().fillRect(0, 0, width, height, 0);
		MinecraftClient.getInstance().getTextureManager().registerTexture(w.id, w.texture);
	}

	private static void paint(Wearer w, AnimatedCapeAsset art) {
		NativeImage frame = art.currentFrame();
		NativeImage out = w.texture.getImage();
		frame.copyRect(out, 0, 0, 0, 0, Math.min(frame.getWidth(), w.width), Math.min(frame.getHeight(), w.height), false, false);
		float texels = w.width / 64f; // per cape pixel, which is also the art's unit
		SnowGlobeFlakes f = w.flakes;
		for (int i = 0; i < SnowGlobeFlakes.COUNT; i++) {
			if (f.alpha[i] <= 0f) {
				continue;
			}
			// the outside face is the cape pixels (1,1)-(11,17); y is down in the texture
			float cx = (6f + f.x[i]) * texels, cy = (9f - f.y[i]) * texels;
			float radius = Math.max(0.75f, f.size[i] * texels);
			int x0 = Math.max((int) texels, (int) (cx - radius)), x1 = Math.min((int) (11 * texels) - 1, (int) (cx + radius) + 1);
			int y0 = Math.max((int) texels, (int) (cy - radius)), y1 = Math.min((int) (17 * texels) - 1, (int) (cy + radius) + 1);
			for (int y = y0; y <= y1; y++) {
				for (int x = x0; x <= x1; x++) {
					float d = (float) Math.hypot(x + .5f - cx, y + .5f - cy) / radius;
					if (d >= 1f) {
						continue;
					}
					float a = f.alpha[i] * Math.min(1f, (1f - d) * 2.2f);
					int p = out.getColorArgb(x, y);
					int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
					r += Math.round((244 - r) * a);
					g += Math.round((249 - g) * a);
					b += Math.round((255 - b) * a);
					out.setColorArgb(x, y, (p & 0xFF000000) | r << 16 | g << 8 | b);
				}
			}
		}
		w.texture.upload();
		w.lastPaint = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
	}
}

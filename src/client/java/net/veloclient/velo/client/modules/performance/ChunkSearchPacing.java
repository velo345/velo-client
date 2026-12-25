package net.veloclient.velo.client.modules.performance;

import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import org.joml.FrustumIntersection;
import org.joml.Vector4f;

/**
 * Velo Turbo - fewer chunk searches. Sodium (up to 0.8) walks all chunk sections again on the render thread whenever the
 * camera moved or turned at all - thousands of times a second on a fast PC. Here a search takes in a slightly wider view
 * and its result is used again for up to {@link #MAX_AGE_NANOS}, as long as the camera stayed in its chunk section,
 * moved less than {@link #MAX_MOVE} blocks and the edges of the view turned less than 1 degree: everything visible
 * now was inside the wider view then. Removed sections and the player's own block changes search at once. Below
 * about 300 FPS nothing is widened or reused: every frame searches as before. Sodium 0.9 searches on another thread and is left alone.
 *
 * <p>-Dvelo.noSearchPacing turns it off, -Dvelo.searchStats logs searches and skips every second,
 * -Dvelo.searchPacingAB=ms switches it on and off in turns.
 */
public final class ChunkSearchPacing {

	/** On Sodium's frustum: the planes it was built from. */
	public interface Planes {
		FrustumIntersection velo$intersection();
	}

	private static final boolean KILL = Boolean.getBoolean("velo.noSearchPacing") || Boolean.getBoolean("velo.turboOff");
	private static final boolean STATS = Boolean.getBoolean("velo.searchStats");
	private static final long AB_MS = Long.getLong("velo.searchPacingAB", 0L);

	private static final long MAX_AGE_NANOS = 4_000_000L;
	private static final double MAX_MOVE = 0.5;
	private static final float MIN_DOT = (float) Math.cos(Math.toRadians(1.0));
	/** How far a plane may shift along its normal (it need not pass through the camera). */
	private static final float MAX_SHIFT = 0.25f;
	/** What a section's box grows by during a search: the allowed move and shift, and 1 degree at its distance. */
	private static final float PAD = 1.25f;
	private static final float PAD_PER_BLOCK = 0.018f;
	/** Pacing starts below this frame time (about 330 FPS) and stops above the next one: slower frames search anyway. */
	private static final long FAST_FRAME_NANOS = 3_000_000L;
	private static final long SLOW_FRAME_NANOS = 3_500_000L;

	/** True while a search runs that has to take in the wider view. Render thread only. */
	public static boolean padding;

	private static Object frustum;
	private static double x;
	private static double y;
	private static double z;
	private static final float[] seen = new float[16];
	private static final float[] now = new float[16];
	private static double seenX;
	private static double seenY;
	private static double seenZ;
	private static long seenAt;
	private static boolean reusable;
	private static boolean urgent;
	private static boolean immediate;
	private static boolean padUsed;
	private static boolean broken;
	private static Boolean blocked;
	private static long viewAt;
	private static long frameNanos = SLOW_FRAME_NANOS * 2;
	private static boolean fast;
	private static java.lang.reflect.Field planesField;

	private static int searches;
	private static int skips;
	private static long statsAt;

	private ChunkSearchPacing() {
	}

	/** Sodium made the view for this frame. */
	public static void view(Object newFrustum, double cameraX, double cameraY, double cameraZ) {
		frustum = newFrustum;
		x = cameraX;
		y = cameraY;
		z = cameraZ;
		long time = System.nanoTime();
		// One view per frame, so this is the frame time, smoothed over a few dozen frames.
		frameNanos += (Math.min(time - viewAt, 50_000_000L) - frameNanos) / 16;
		viewAt = time;
		fast = frameNanos < (fast ? SLOW_FRAME_NANOS : FAST_FRAME_NANOS);
	}

	/** Sodium wants this frame's chunks built before it goes on (teleports): always search. */
	public static void immediate(boolean value) {
		immediate = value;
	}

	/** Something the old result must not outlive. */
	public static void urgent() {
		urgent = true;
	}

	/** Answers Sodium's "is a new search needed?" - {@code dirty} is its own answer. */
	public static boolean searchNow(boolean dirty) {
		if (!dirty || !reusable || urgent || immediate || !usable()) {
			return dirty;
		}
		long age = System.nanoTime() - seenAt;
		double dx = x - seenX;
		double dy = y - seenY;
		double dz = z - seenZ;
		if (age >= MAX_AGE_NANOS || dx * dx + dy * dy + dz * dz >= MAX_MOVE * MAX_MOVE || section(x) != section(seenX)
				|| section(y) != section(seenY) || section(z) != section(seenZ) || !planes(frustum, now)) {
			return true;
		}
		for (int i = 0; i < 16; i += 4) {
			if (now[i] * seen[i] + now[i + 1] * seen[i + 1] + now[i + 2] * seen[i + 2] < MIN_DOT
					|| Math.abs(now[i + 3] - seen[i + 3]) > MAX_SHIFT) {
				return true;
			}
		}
		skips++;
		return false;
	}

	public static void searchStarts() {
		reusable = false;
		urgent = false;
		searches++;
		if (STATS) {
			stats();
		}
		if (fast && !immediate && usable() && planes(frustum, seen)) {
			seenX = x;
			seenY = y;
			seenZ = z;
			padUsed = false;
			padding = true;
		}
	}

	public static void searchEnds() {
		if (!padding) {
			return;
		}
		padding = false;
		// A search that never asked the widened view (nothing to see yet, or a Sodium that tests sections some other
		// way) is not used again.
		if (padUsed) {
			seenAt = System.nanoTime();
			reusable = true;
		}
	}

	/** The extra half-size for a box around this camera-relative point. */
	public static float pad(float relativeX, float relativeY, float relativeZ) {
		padUsed = true;
		return PAD + PAD_PER_BLOCK * (Math.abs(relativeX) + Math.abs(relativeY) + Math.abs(relativeZ));
	}

	private static int section(double coordinate) {
		return (int) Math.floor(coordinate) >> 4;
	}

	/** The left, right, bottom and top planes, with unit normals. */
	private static boolean planes(Object from, float[] into) {
		if (!(from instanceof Planes source)) {
			return false;
		}
		try {
			if (planesField == null) {
				planesField = FrustumIntersection.class.getDeclaredField("planes");
				planesField.setAccessible(true);
			}
			Vector4f[] planes = (Vector4f[]) planesField.get(source.velo$intersection());
			for (int i = 0; i < 4; i++) {
				Vector4f plane = planes[i];
				float length = (float) Math.sqrt(plane.x * plane.x + plane.y * plane.y + plane.z * plane.z);
				if (!(length > 0)) {
					return false;
				}
				into[i * 4] = plane.x / length;
				into[i * 4 + 1] = plane.y / length;
				into[i * 4 + 2] = plane.z / length;
				into[i * 4 + 3] = plane.w / length;
			}
			return true;
		} catch (Throwable t) {
			broken = true;
			VeloClient.LOGGER.warn("Velo Turbo: chunk searches are not paced", t);
			return false;
		}
	}

	private static boolean usable() {
		return !KILL && !broken && PerformanceBoostModule.turbo && PerformanceBoostModule.searchPacing
				&& (AB_MS <= 0 || (System.currentTimeMillis() / AB_MS) % 2 == 0)
				&& !VeloShadersModule.active() && !net.veloclient.velo.client.util.IrisPack.inUse() && !blocked();
	}

	/** Mods that replace the renderer, or change the classes this relies on. Asked once, after Sodium has loaded them. */
	private static boolean blocked() {
		if (blocked == null) {
			String reason = null;
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			for (String mod : new String[] {"distanthorizons", "vulkanmod", "nvidium"}) {
				if (loader.isModLoaded(mod)) {
					reason = mod;
				}
			}
			String sodium = "net/caffeinemc/mods/sodium/client/render/";
			for (String name : new String[] {"chunk/RenderSectionManager", "chunk/occlusion/OcclusionCuller", "viewport/Viewport",
					"viewport/frustum/SimpleFrustum"}) {
				var info = org.spongepowered.asm.mixin.transformer.ClassInfo.forName(sodium + name);
				if (info == null) {
					continue;
				}
				for (var mixin : net.veloclient.velo.client.util.MixinTargets.of(info)) {
					String by = mixin.getClassName();
					if (!by.startsWith("net.veloclient.") && !by.startsWith("net.caffeinemc.mods.sodium.") && !by.startsWith("net.irisshaders.")
							// BetterBlockEntities: only a callback after a section upload
							&& !by.equals("betterblockentities.mixin.sodium.render.RenderSectionManagerMixin")) {
						reason = "mixin " + by;
					}
				}
			}
			blocked = reason != null;
			if (blocked) {
				VeloClient.LOGGER.info("Velo Turbo: chunk searches are not paced because of {}", reason);
			}
		}
		return blocked;
	}

	private static void stats() {
		long time = System.currentTimeMillis();
		if (time - statsAt >= 1000) {
			VeloClient.LOGGER.info("[searchStats] searches {} skipped {} paced {}", searches, skips, reusable || usable());
			searches = 0;
			skips = 0;
			statsAt = time;
		}
	}
}

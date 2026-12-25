package net.veloclient.velo.client.lobby;

/**
 * How the title screen arrives when a place is shown for the first time (game start, back from a world): out of black
 * the world builds itself outwards from your feet behind a glowing front, the camera sweeps down to its spot, you land,
 * and the menu slides in. Timing only; the renderers and the title screen read it. No game types besides the overlay.
 */
public final class Intro {

	private static final float FIRST = 3.8f, AGAIN = 2.4f;
	private static volatile Object shown;
	private static volatile long start;
	private static volatile float length = FIRST;
	private static boolean played;
	/** Dev screenshots: hold the intro at this point; negative = run normally. */
	public static volatile float freeze = -1;

	private Intro() {
	}

	/** Called every time the place is drawn. It waits behind the loading overlay. */
	static void frame(Object place) {
		if (place != shown) {
			shown = place;
			length = played ? AGAIN : FIRST;
			start = 0;
		}
		if (start == 0 && !net.veloclient.velo.client.util.ClientCompat.reloadingResources()) {
			start = System.nanoTime();
			played = true;
		}
	}

	/** 0..1 through the intro, 1 when there is none. */
	private static float t() {
		if (shown == null) {
			return 1;
		}
		if (freeze >= 0) {
			return freeze;
		}
		long s = start;
		return s == 0 ? 0 : Math.min(1, (System.nanoTime() - s) / 1e9f / length);
	}

	public static boolean running() {
		return t() < 1;
	}

	/** Nothing has arrived yet this session: the menu waits for the place instead of showing up before it. */
	public static boolean pending() {
		return !played;
	}

	/** How far from your feet the world exists, in blocks. */
	static float radius() {
		float t = t();
		if (t >= 1) {
			return 1e9f;
		}
		// steady near you, so you can watch the blocks arrive; the horizon rushes in at the end
		float s = Math.min(1, t / 0.86f);
		return 1.5f + 34 * s + 44 * s * s + 260 * s * s * s * s * s * s;
	}

	/** How much of the camera's sweep is still to go: 1 at the start, 0 on its spot. */
	static float sweep() {
		float left = 1 - Math.min(1, t() / 0.88f);
		return left * left * left;
	}

	/** How much of you has landed. */
	static float presence() {
		return clamp((t() - 0.42f) / 0.4f);
	}

	/** The menu's own entrance, 0..1. */
	public static float menu() {
		return clamp((t() - 0.55f) / 0.45f);
	}

	/** How black the picture still is, 0..1. */
	static float black() {
		return clamp(1 - t() / 0.14f);
	}

	private static float clamp(float v) {
		return Math.max(0, Math.min(1, v));
	}
}

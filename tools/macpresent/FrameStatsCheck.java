import net.veloclient.velo.client.modules.performance.FrameStats;
import net.veloclient.velo.client.modules.performance.FrameStats.Phase;

/**
 * Checks FrameStats (the numbers of the frame-wait log) without the game. Run from the repo root:
 * <pre>
 * D=$(mktemp -d); javac -d $D src/client/java/net/veloclient/velo/client/modules/performance/FrameStats.java tools/macpresent/FrameStatsCheck.java \
 *   && java -cp $D FrameStatsCheck; rm -rf $D
 * </pre>
 */
public final class FrameStatsCheck {
	private static int failures;

	private static void eq(String what, double got, double want, double tol) {
		if (Math.abs(got - want) > tol) {
			failures++;
			System.out.println("FAIL " + what + ": got " + got + ", want " + want);
		} else {
			System.out.println("ok   " + what + " = " + got);
		}
	}

	private static long[] waits(long acquire, long submit, long throttleIn, long present, long throttleOther) {
		long[] w = new long[Phase.values().length];
		w[Phase.ACQUIRE.ordinal()] = acquire;
		w[Phase.SUBMIT.ordinal()] = submit;
		w[Phase.THROTTLE_IN_SUBMIT.ordinal()] = throttleIn;
		w[Phase.PRESENT.ordinal()] = present;
		w[Phase.THROTTLE_OTHER.ordinal()] = throttleOther;
		return w;
	}

	public static void main(String[] args) {
		// 1000 frames: 990 of 4 ms (250 FPS), 10 of 40 ms; every frame waits 1.5 ms in submit (0.5 ms of it throttle), 0.1 ms in present
		FrameStats s = new FrameStats();
		for (int i = 0; i < 1000; i++) {
			s.add(i % 100 == 0 ? 40_000_000L : 4_000_000L, waits(0, 1_500_000L, 500_000L, 100_000L, 0), true);
		}
		double spanMs = 990 * 4.0 + 10 * 40.0;
		eq("frames", s.frames(), 1000, 0);
		eq("fps", s.fps(), 1000 / (spanMs / 1000), 1e-6);
		eq("1% low = slowest 10 frames (all 40 ms) = 25 fps", s.low(0.01), 25.0, 1e-9);
		eq("0.1% low = slowest 1 frame = 25 fps", s.low(0.001), 25.0, 1e-9);
		eq("avg frame ms", s.avgFrameMs(), spanMs / 1000, 1e-9);
		eq("submit ms/frame", s.waitMs(Phase.SUBMIT), 1.5, 1e-9);
		eq("throttle-in-submit ms/frame", s.waitMs(Phase.THROTTLE_IN_SUBMIT), 0.5, 1e-9);
		eq("total wait = submit + present (throttle counted once)", s.totalWaitMs(), 1.6, 1e-9);
		eq("wait share", s.waitShare(), 1.6 / (spanMs / 1000), 1e-9);
		eq("present calls", s.presents(), 1000, 0);
		System.out.println(s.line());

		// fewer than 100 frames: the 1 % low is the single slowest frame
		FrameStats few = new FrameStats();
		for (int i = 0; i < 30; i++) {
			few.add(i == 7 ? 50_000_000L : 5_000_000L, waits(0, 0, 0, 0, 0), false);
		}
		eq("few frames: 1% low = slowest frame = 20 fps", few.low(0.01), 20.0, 1e-9);
		eq("few frames: no presents", few.presents(), 0, 0);

		// growth past the initial array, reset, and an empty window
		FrameStats big = new FrameStats();
		for (int i = 0; i < 5000; i++) {
			big.add(2_000_000L, waits(0, 0, 0, 0, 100_000L), true);
		}
		eq("5000 frames kept", big.frames(), 5000, 0);
		eq("throttle outside submit counts in total", big.totalWaitMs(), 0.1, 1e-9);
		big.reset();
		eq("reset frames", big.frames(), 0, 0);
		eq("empty low", big.low(0.01), 0, 0);
		eq("empty fps", big.fps(), 0, 0);
		eq("empty share", big.waitShare(), 0, 0);

		// a frame whose waits exceed its length cannot show more than 100 %
		FrameStats odd = new FrameStats();
		odd.add(1_000_000L, waits(0, 3_000_000L, 0, 0, 0), true);
		eq("share capped at 1", odd.waitShare(), 1.0, 0);

		if (failures > 0) {
			System.out.println(failures + " FAILED");
			System.exit(1);
		}
		System.out.println("all ok");
	}
}

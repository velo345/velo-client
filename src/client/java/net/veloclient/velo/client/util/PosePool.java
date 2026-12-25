package net.veloclient.velo.client.util;

/**
 * Velo Turbo (1.21.10+): the pose copies of a frame's draws, recycled. Every model, item and block handed to the render
 * queue takes a copy of the current pose - a new object with a 4x4 and a 3x3 matrix, thrown away when the frame is
 * drawn. On a busy spawn that was an eighth of all garbage, and garbage is what the collector pauses the game for.
 *
 * <p>Three sets are used in turn, one per frame, so a pose handed out in one frame is only written again two frames
 * later. Render thread only; anything else (and anything past the cap) gets vanilla's fresh copy. Off with
 * {@code -Dvelo.noPosePool=true}.
 */
public final class PosePool {

	//? if >=26.1 {
	/*private static final boolean OFF = Boolean.getBoolean("velo.noPosePool");
	private static final boolean AB = PerfAB.listed("posepool");
	private static final int CAP = 32_768;
	private static final com.mojang.blaze3d.vertex.PoseStack.Pose[][] SETS = new com.mojang.blaze3d.vertex.PoseStack.Pose[3][512];

	private static Thread owner;
	private static int set;
	private static int used;
	private static int frames;

	private PosePool() {
	}

	// At the start of every frame, on the render thread.
	public static void nextFrame() {
		owner = Thread.currentThread();
		set = set == 2 ? 0 : set + 1;
		used = 0;
		frames++;
	}

	// the number of the frame being built, or -1 away from the render thread
	public static int frame() {
		return Thread.currentThread() == owner ? frames : -1;
	}

	public static com.mojang.blaze3d.vertex.PoseStack.Pose copy(com.mojang.blaze3d.vertex.PoseStack.Pose source) {
		if (OFF || AB && PerfAB.offPhase || Thread.currentThread() != owner || used >= CAP) {
			return source.copy();
		}
		com.mojang.blaze3d.vertex.PoseStack.Pose[] poses = SETS[set];
		if (used == poses.length) {
			poses = SETS[set] = java.util.Arrays.copyOf(poses, poses.length * 2);
		}
		com.mojang.blaze3d.vertex.PoseStack.Pose pose = poses[used];
		if (pose == null) {
			pose = poses[used] = source.copy();
		} else {
			pose.set(source);
		}
		used++;
		return pose;
	}
	*///?} else if >=1.21.10 {
	private static final boolean OFF = Boolean.getBoolean("velo.noPosePool");
	private static final boolean AB = PerfAB.listed("posepool");
	private static final int CAP = 32_768;
	private static final net.minecraft.client.util.math.MatrixStack.Entry[][] SETS = new net.minecraft.client.util.math.MatrixStack.Entry[3][512];

	private static Thread owner;
	private static int set;
	private static int used;
	private static int frames;

	private PosePool() {
	}

	/** At the start of every frame, on the render thread. */
	public static void nextFrame() {
		owner = Thread.currentThread();
		set = set == 2 ? 0 : set + 1;
		used = 0;
		frames++;
	}

	// the number of the frame being built, or -1 away from the render thread
	public static int frame() {
		return Thread.currentThread() == owner ? frames : -1;
	}

	public static net.minecraft.client.util.math.MatrixStack.Entry copy(net.minecraft.client.util.math.MatrixStack.Entry source) {
		if (OFF || AB && PerfAB.offPhase || Thread.currentThread() != owner || used >= CAP) {
			return source.copy();
		}
		net.minecraft.client.util.math.MatrixStack.Entry[] poses = SETS[set];
		if (used == poses.length) {
			poses = SETS[set] = java.util.Arrays.copyOf(poses, poses.length * 2);
		}
		net.minecraft.client.util.math.MatrixStack.Entry pose = poses[used];
		if (pose == null) {
			pose = poses[used] = source.copy();
		} else {
			pose.copy(source);
		}
		used++;
		return pose;
	}
	//?} else {
	/*private PosePool() {
	}
	*///?}
}

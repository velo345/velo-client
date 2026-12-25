package net.veloclient.velo.client.gui.window;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
//? if <26.1 {
import net.minecraft.client.option.Perspective;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
//?} else {
/*import net.minecraft.client.CameraType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
*///?}
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * The Locker's stage in a world: your actual player instead of a drawn preview. While a window that answers
 * {@link VeloWindow#liveStage()} is open, the camera stands in front of you, shifted sideways so you're in the clear
 * part of the screen left of the window (see {@code CameraFreeLookMixin}); the HUD is hidden.
 *
 * <p>Only the render camera moves - your look direction, position and packets are untouched, and the camera is
 * pulled in at walls like vanilla's third person. Everything is put back as soon as no such window is open (closed,
 * replaced, death screen, disconnect), checked every tick.
 */
public final class LiveStage {
	private static boolean active;
	private static boolean listening;
	/** Middle of the free part of the screen, 0 (left edge) to 1. */
	private static float centre = 0.2f;
	/** Your facing when the stage opened, so the camera doesn't swing with you afterwards. */
	private static float facing;
	private static float orbit;
	private static float zoom = 1f;
	private static boolean hidHud;
	/** {@link VeloWindow#stageFloor} of the page on the stage, as a part of the screen height. */
	private static float floor;
	/** How far the camera is lowered for that floor (part of the screen height), eased so pages don't jump. */
	private static float lift;
	private static long liftAt;
	// the camera's flight between your own view (0) and the stage (1)
	private static final float FLIGHT_NANOS = 420_000_000f;
	private static float flightFrom;
	private static long flightAt;
	private static boolean leaving;
	private static float startYaw;
	private static float startPitch;
	private static float startDistance;
	/** How far you dragged the camera up or down. */
	private static float tilt;
	//? if <26.1 {
	private static Perspective before;
	//?} else {
	/*private static CameraType before;
	*///?}

	private LiveStage() {
	}

	/** Camera angles around you to try, best first: straight in front, then further and further round. */
	private static final float[] ANGLES = {0f, 35f, -35f, 75f, -75f, 120f, -120f, 180f};

	/**
	 * Whether there is a player in a world that the camera can show: somewhere around you there has to be room for it.
	 * A window asks once, when it is created.
	 */
	public static boolean available() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null || !client.player.isAlive() || client.player.isSpectator()
				|| client.player.isSleeping() || client.player.getVehicle() != null || client.player.isInvisible()) {
			return false;
		}
		return active || room(bestAngle(bodyYaw(client)), false) >= 0.6;
	}

	/** The way your body faces (it lags behind your head), so you're seen from the front. */
	private static float bodyYaw(MinecraftClient client) {
		//? if <26.1 {
		return client.player.bodyYaw;
		//?} else {
		/*return client.player.yBodyRot;
		*///?}
	}

	/** The first angle where not even a flower is in the way, else the one with the most room. */
	private static float bestAngle(float yaw) {
		facing = yaw;
		zoom = 1f;
		float best = 0f;
		double most = -1;
		for (float angle : ANGLES) {
			if (room(angle, true) >= 0.95) {
				return angle;
			}
			double room = room(angle, false);
			if (room > most) {
				most = room;
				best = angle;
			}
		}
		return best;
	}

	/** How much of the way to the camera is free at this angle (0..1); {@code outline} counts grass and the like too. */
	private static double room(float angle, boolean outline) {
		MinecraftClient client = MinecraftClient.getInstance();
		double[] offset = offset(facing + 180f + angle, 7f, 0, 1);
		return freeShare(client.player, 1f, offset, outline);
	}

	/**
	 * How far (0..1) the camera can go towards eyes + {@code offset} with nothing between it and you: looked at from your
	 * head, body and legs, each in the middle and at both sides.
	 */
	//? if <26.1 {
	public static double freeShare(net.minecraft.entity.Entity who, float tickDelta, double[] offset, boolean outline) {
	//?} else {
	/*public static double freeShare(net.minecraft.world.entity.Entity who, float tickDelta, double[] offset, boolean outline) {
	*///?}
		MinecraftClient client = MinecraftClient.getInstance();
		double keep = 1.0;
		double length = Math.hypot(offset[0], offset[2]);
		double sideX = length < 0.01 ? 0 : -offset[2] / length * 0.3;
		double sideZ = length < 0.01 ? 0 : offset[0] / length * 0.3;
		//? if <26.1 {
		Vec3d eyes = who.getCameraPosVec(tickDelta);
		double height = eyes.y - who.getY();
		Vec3d to = eyes.add(offset[0], offset[1], offset[2]);
		//?} else {
		/*Vec3 eyes = who.getEyePosition(tickDelta);
		double height = eyes.y - who.getY();
		Vec3 to = eyes.add(offset[0], offset[1], offset[2]);
		*///?}
		for (double drop : new double[] {0.0, 0.4, 0.8}) {
			for (int side = -1; side <= 1; side++) {
				//? if <26.1 {
				Vec3d from = eyes.add(sideX * side, -height * drop, sideZ * side);
				HitResult hit = client.world.raycast(new RaycastContext(from, to,
						outline ? RaycastContext.ShapeType.OUTLINE : RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, who));
				if (hit.getType() != HitResult.Type.MISS) {
					keep = Math.min(keep, (from.distanceTo(hit.getPos()) - 0.1) / Math.max(0.01, from.distanceTo(to)));
				}
				//?} else {
				/*Vec3 from = eyes.add(sideX * side, -height * drop, sideZ * side);
				HitResult hit = client.level.clip(new ClipContext(from, to,
						outline ? ClipContext.Block.OUTLINE : ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, who));
				if (hit.getType() != HitResult.Type.MISS) {
					keep = Math.min(keep, (from.distanceTo(hit.getLocation()) - 0.1) / Math.max(0.01, from.distanceTo(to)));
				}
				*///?}
			}
		}
		return Math.max(0, keep);
	}

	/** Whether something other than you stands between the camera and you: it is not drawn while the stage is up. */
	public static boolean hides(Object entity, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
			double cameraX, double cameraY, double cameraZ) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (!active || client.player == null || entity == client.player) {
			return false;
		}
		double px = client.player.getX();
		double py = client.player.getY();
		double pz = client.player.getZ();
		double pad = 0.6; // about your own half width plus a name or two
		for (int i = 0; i <= 30; i++) {
			double t = i / 32.0; // stops short of you, so what stands behind stays
			double x = cameraX + (px - cameraX) * t;
			double z = cameraZ + (pz - cameraZ) * t;
			if (x < minX - pad || x > maxX + pad || z < minZ - pad || z > maxZ + pad) {
				continue;
			}
			// From your feet to your head as seen from the camera.
			double low = cameraY + (py - cameraY) * t;
			double high = cameraY + (py + 2.0 - cameraY) * t;
			if (maxY + 0.3 >= low && minY - 0.3 <= high) {
				return true;
			}
		}
		return false;
	}

	public static boolean active() {
		return active;
	}

	/** Called by a live window while it lays itself out; {@code screenCentre} is where you should appear (0..1). */
	static void show(float screenCentre) {
		centre = screenCentre;
		if (active) {
			if (leaving) {
				turn(false);
			}
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		orbit = bestAngle(bodyYaw(client));
		tilt = 0f;
		active = true;
		leaving = false;
		floor = 0f;
		lift = 0f;
		flightFrom = 0f;
		flightAt = System.nanoTime();
		//? if <26.1 {
		startYaw = client.player.getYaw();
		startPitch = client.player.getPitch();
		boolean front = client.options.getPerspective() == Perspective.THIRD_PERSON_FRONT;
		boolean first = client.options.getPerspective() == Perspective.FIRST_PERSON;
		//?} else {
		/*startYaw = client.player.getYRot();
		startPitch = client.player.getXRot();
		boolean front = client.options.getCameraType() == CameraType.THIRD_PERSON_FRONT;
		boolean first = client.options.getCameraType() == CameraType.FIRST_PERSON;
		*///?}
		if (front) {
			startYaw += 180f;
			startPitch = -startPitch;
		}
		startDistance = first ? 0.8f : 4f;
		//? if <26.1 {
		before = client.options.getPerspective();
		client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
		hidHud = !client.options.hudHidden;
		client.options.hudHidden = true;
		//?} else if <26.2 {
		/*before = client.options.getCameraType();
		client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		hidHud = !client.options.hideGui;
		client.options.hideGui = true;
		*///?} else {
		/*before = client.options.getCameraType();
		client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
		hidHud = !client.gui.hud.isHidden();
		if (hidHud) {
			client.gui.hud.toggle();
		}
		*///?}
		if (!listening) {
			listening = true;
			ClientTickEvents.END_CLIENT_TICK.register(LiveStage::tick);
		}
	}

	private static void tick(MinecraftClient client) {
		if (!active) {
			return;
		}
		if (client.world == null || client.player == null || !client.player.isAlive()) {
			end(client);
			return;
		}
		if (!(ClientCompat.currentScreen() instanceof VeloWindow window && window.liveStage())) {
			leave();
		}
		if (leaving && flight() <= 0f) {
			end(client);
		}
	}

	/** Starts the camera's way back to your own view. */
	static void leave() {
		if (active && !leaving) {
			turn(true);
		}
	}

	private static void turn(boolean back) {
		flightFrom = flight();
		flightAt = System.nanoTime();
		leaving = back;
	}

	private static float flight() {
		float t = (System.nanoTime() - flightAt) / FLIGHT_NANOS;
		return Math.max(0f, Math.min(1f, leaving ? flightFrom - t : flightFrom + t));
	}

	private static float eased() {
		float p = flight();
		return p * p * (3f - 2f * p);
	}

	private static void end(MinecraftClient client) {
		active = false;
		if (before == null) {
			return;
		}
		//? if <26.1 {
		client.options.setPerspective(before);
		if (hidHud) {
			client.options.hudHidden = false;
		}
		//?} else if <26.2 {
		/*client.options.setCameraType(before);
		if (hidHud) {
			client.options.hideGui = false;
		}
		*///?} else {
		/*client.options.setCameraType(before);
		if (hidHud && client.gui.hud.isHidden()) {
			client.gui.hud.toggle();
		}
		*///?}
		before = null;
	}

	/** Dragging on the stage walks the camera around you, and up or down. */
	static void rotate(double pixelsX, double pixelsY) {
		orbit = (orbit + (float) pixelsX * 0.9f) % 360f;
		tilt = (float) Math.max(-27.0, Math.min(48.0, tilt + pixelsY * 0.5));
	}

	static void zoom(double notches) {
		zoom = (float) Math.max(0.6, Math.min(1.6, zoom - notches * 0.08));
	}

	public static float cameraYaw() {
		float turn = ((facing + 180f + orbit - startYaw) % 360f + 540f) % 360f - 180f;
		return startYaw + turn * eased();
	}

	public static float cameraPitch() {
		return startPitch + (7f + tilt - startPitch) * eased();
	}

	/** Where the camera stands right now, relative to your eyes (before walls pull it in). */
	public static double[] cameraOffset() {
		float e = eased();
		double[] at = offset(cameraYaw(), cameraPitch(), startDistance, e);
		MinecraftClient client = MinecraftClient.getInstance();
		if (ClientCompat.currentScreen() instanceof VeloWindow window && window.liveStage()) {
			floor = window.stageFloor() / (float) Math.max(1, client.getWindow().getScaledHeight());
		}
		// something covers the bottom of the stage: step back, then lower the camera until your feet clear it
		float target = floor > 0f ? Math.max(0f, 0.648f - (floor - 0.015f)) : 0f;
		long now = System.nanoTime();
		lift = VeloAnim.step(lift, target, Math.min(0.1f, (now - liftAt) / 1_000_000_000f));
		liftAt = now;
		double half = Math.tan(Math.toRadians(client.options.getFov().getValue()) / 2.0);
		double distance = Math.sqrt(at[0] * at[0] + at[2] * at[2]);
		double back = 1.0 + 0.2 * Math.min(1f, lift / 0.1f) * e;
		at[0] *= back;
		at[2] *= back;
		at[1] -= lift * 2.0 * distance * back * half * e;
		return at;
	}

	/** {@code e} of the way from {@code from} blocks behind your eyes to the stage's spot. */
	private static double[] offset(float yawDegrees, float pitchDegrees, double from, double e) {
		MinecraftClient client = MinecraftClient.getInstance();
		double half = Math.tan(Math.toRadians(client.options.getFov().getValue()) / 2.0);
		// 1.3: you stand clear of the loadouts and the header buttons of the short window
		double full = Math.max(1.9, Math.min(4.0, 1.8 / half)) * 1.3 * zoom;
		double aspect = client.getWindow().getScaledWidth() / (double) Math.max(1, client.getWindow().getScaledHeight());
		double side = (1.0 - 2.0 * centre) * full * half * aspect * e;
		double distance = from + (full - from) * e;
		double yaw = Math.toRadians(yawDegrees);
		double pitch = Math.toRadians(pitchDegrees);
		return new double[] {
				Math.sin(yaw) * Math.cos(pitch) * distance - Math.cos(yaw) * side,
				Math.sin(pitch) * distance - 0.8 * e,
				-Math.cos(yaw) * Math.cos(pitch) * distance - Math.sin(yaw) * side};
	}
}

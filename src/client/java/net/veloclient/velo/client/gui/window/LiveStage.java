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
		return active || room(bestAngle(bodyYaw(client))) >= 0.6;
	}

	/** The way your body faces (it lags behind your head), so you're seen from the front. */
	private static float bodyYaw(MinecraftClient client) {
		//? if <26.1 {
		return client.player.bodyYaw;
		//?} else {
		/*return client.player.yBodyRot;
		*///?}
	}

	/** The first angle with all the room it needs, else the roomiest one. */
	private static float bestAngle(float yaw) {
		facing = yaw;
		zoom = 1f;
		float best = 0f;
		double most = -1;
		for (float angle : ANGLES) {
			double room = room(angle);
			if (room >= 0.95) {
				return angle;
			}
			if (room > most) {
				most = room;
				best = angle;
			}
		}
		return best;
	}

	/** How much of the way to the camera is free at this angle (0..1), seen from your head and from your legs. */
	private static double room(float angle) {
		MinecraftClient client = MinecraftClient.getInstance();
		orbit = angle;
		double[] offset = cameraOffset();
		double keep = 1.0;
		for (double drop : new double[] {0.0, 1.1}) {
			//? if <26.1 {
			Vec3d from = client.player.getCameraPosVec(1f).add(0, -drop, 0);
			Vec3d to = client.player.getCameraPosVec(1f).add(offset[0], offset[1], offset[2]);
			HitResult hit = client.world.raycast(new RaycastContext(from, to,
					RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, client.player));
			if (hit.getType() != HitResult.Type.MISS) {
				keep = Math.min(keep, from.distanceTo(hit.getPos()) / Math.max(0.01, from.distanceTo(to)));
			}
			//?} else {
			/*Vec3 from = client.player.getEyePosition(1f).add(0, -drop, 0);
			Vec3 to = client.player.getEyePosition(1f).add(offset[0], offset[1], offset[2]);
			HitResult hit = client.level.clip(new ClipContext(from, to,
					ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, client.player));
			if (hit.getType() != HitResult.Type.MISS) {
				keep = Math.min(keep, from.distanceTo(hit.getLocation()) / Math.max(0.01, from.distanceTo(to)));
			}
			*///?}
		}
		return keep;
	}

	public static boolean active() {
		return active;
	}

	/** Called by a live window while it lays itself out; {@code screenCentre} is where you should appear (0..1). */
	static void show(float screenCentre) {
		centre = screenCentre;
		if (active) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		active = true;
		orbit = bestAngle(bodyYaw(client));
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
		if (client.world != null && ClientCompat.currentScreen() instanceof VeloWindow window && window.liveStage()) {
			return;
		}
		end(client);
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

	/** Dragging on the stage walks the camera around you. */
	static void rotate(double pixels) {
		orbit = (orbit + (float) pixels * 0.9f) % 360f;
	}

	static void zoom(double notches) {
		zoom = (float) Math.max(0.6, Math.min(1.6, zoom - notches * 0.08));
	}

	public static float cameraYaw() {
		return facing + 180f + orbit;
	}

	public static float cameraPitch() {
		return 7f;
	}

	/** Where the camera stands, relative to your eyes (before walls pull it in). */
	public static double[] cameraOffset() {
		MinecraftClient client = MinecraftClient.getInstance();
		double half = Math.tan(Math.toRadians(client.options.getFov().getValue()) / 2.0);
		double distance = Math.max(1.9, Math.min(4.0, 1.8 / half)) * zoom;
		double aspect = client.getWindow().getScaledWidth() / (double) Math.max(1, client.getWindow().getScaledHeight());
		double side = (1.0 - 2.0 * centre) * distance * half * aspect;
		double yaw = Math.toRadians(cameraYaw());
		double pitch = Math.toRadians(cameraPitch());
		return new double[] {
				Math.sin(yaw) * Math.cos(pitch) * distance - Math.cos(yaw) * side,
				Math.sin(pitch) * distance - 0.8,
				-Math.cos(yaw) * Math.cos(pitch) * distance - Math.sin(yaw) * side};
	}
}

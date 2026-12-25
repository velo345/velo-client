package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** What Rewind Studio asks the replayed world: who is there, where, and what is in the way. The names per version live here. */
final class StudioWorld {

	private StudioWorld() {
	}

	static boolean here() {
		return MinecraftClient.getInstance().player != null && net.veloclient.velo.client.util.ClientCompat.inWorld();
	}

	/** Everybody and everything in the replay except the viewer. */
	static List<Entity> entities() {
		List<Entity> out = new ArrayList<>();
		MinecraftClient client = MinecraftClient.getInstance();
		if (!here()) {
			return out;
		}
		var world = client.world;
		for (Entity e : world.getEntities()) {
			if (e != client.player && !StudioScene.anchor(e)) {
				out.add(e);
			}
		}
		return out;
	}

	static Entity find(UUID id) {
		if (id != null) {
			for (Entity e : entities()) {
				if (id.equals(e.getUuid())) {
					return e;
				}
			}
		}
		return null;
	}

	/** x, y, z, yaw, pitch of what stands somewhere, for things that follow it. */
	static double[] standing(Entity e) {
		double[] p = pos(e, Studio.partial());
		return new double[] {p[0], p[1], p[2], bodyYaw(e, Studio.partial()), 0};
	}

	/** The feet, between two ticks. */
	static double[] pos(Entity e, float partial) {
		//? if <26.1 {
		var p = e.getLerpedPos(partial);
		//?} else {
		/*var p = e.getPosition(partial);
		*///?}
		return new double[] {p.x, p.y, p.z};
	}

	static double[] velocity(Entity e) {
		//? if <26.1 {
		var v = e.getVelocity();
		//?} else {
		/*var v = e.getDeltaMovement();
		*///?}
		return new double[] {v.x, v.y, v.z};
	}

	static double height(Entity e) {
		//? if <26.1 {
		return e.getHeight();
		//?} else {
		/*return e.getBbHeight();
		*///?}
	}

	static double width(Entity e) {
		//? if <26.1 {
		return e.getWidth();
		//?} else {
		/*return e.getBbWidth();
		*///?}
	}

	static double eye(Entity e) {
		//? if <26.1 {
		return e.getStandingEyeHeight();
		//?} else {
		/*return e.getEyeHeight();
		*///?}
	}

	/** Where it looks: yaw, pitch. */
	static double[] look(Entity e, float partial) {
		//? if <26.1 {
		return new double[] {e.getYaw(partial), e.getPitch(partial)};
		//?} else {
		/*return new double[] {e.getViewYRot(partial), e.getViewXRot(partial)};
		*///?}
	}

	/** The body's own direction. */
	static double bodyYaw(Entity e, float partial) {
		if (e instanceof LivingEntity l) {
			//? if <26.1 {
			double a = l.lastBodyYaw;
			double b = l.bodyYaw;
			//?} else {
			/*double a = l.yBodyRotO;
			double b = l.yBodyRot;
			*///?}
			return a + (((b - a) % 360 + 540) % 360 - 180) * partial;
		}
		return look(e, partial)[0];
	}

	static String name(Entity e) {
		return e.getName().getString();
	}

	/** Like {@code minecraft:villager}. */
	static String type(Entity e) {
		//? if <26.1 {
		return String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(e.getType()));
		//?} else {
		/*return String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()));
		*///?}
	}

	static boolean living(Entity e) {
		return e instanceof LivingEntity;
	}

	/** Where a line from a to b first meets a block: x, y, z and the face's direction; null when it's free. */
	static double[] hit(double ax, double ay, double az, double bx, double by, double bz) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (!here()) {
			return null;
		}
		//? if <26.1 {
		var r = client.world.raycast(new net.minecraft.world.RaycastContext(new net.minecraft.util.math.Vec3d(ax, ay, az), new net.minecraft.util.math.Vec3d(bx, by, bz),
				net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, client.player));
		if (r.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) {
			return null;
		}
		var at = r.getPos();
		var side = r.getSide();
		return new double[] {at.x, at.y, at.z, side.getOffsetX(), side.getOffsetY(), side.getOffsetZ()};
		//?} else {
		/*var r = client.level.clip(new net.minecraft.world.level.ClipContext(new net.minecraft.world.phys.Vec3(ax, ay, az), new net.minecraft.world.phys.Vec3(bx, by, bz),
				net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, client.player));
		if (r.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
			return null;
		}
		var at = r.getLocation();
		var side = r.getDirection();
		return new double[] {at.x, at.y, at.z, side.getStepX(), side.getStepY(), side.getStepZ()};
		*///?}
	}

	/** The viewer: x, y, z of the eye, yaw, pitch. */
	static double[] viewer(float partial) {
		MinecraftClient client = MinecraftClient.getInstance();
		double[] p = pos(client.player, partial);
		double[] l = look(client.player, partial);
		return new double[] {p[0], p[1] + eye(client.player), p[2], l[0], l[1]};
	}

	/** Puts the viewer's eye somewhere, standing still. */
	static void moveViewer(double x, double y, double z, double yaw, double pitch) {
		var me = MinecraftClient.getInstance().player;
		if (me == null) {
			return;
		}
		double feet = y - eye(me);
		//? if <26.1 {
		me.setVelocity(0, 0, 0);
		me.refreshPositionAndAngles(x, feet, z, (float) yaw, (float) pitch);
		me.setHeadYaw((float) yaw);
		//?} else {
		/*me.setDeltaMovement(0, 0, 0);
		me.snapTo(x, feet, z, (float) yaw, (float) pitch);
		me.setYHeadRot((float) yaw);
		*///?}
	}

	static UUID uuid(Entity e) {
		return e.getUuid();
	}

	// ---- the camera as it is drawn ----

	private static double[] camera;
	private static org.joml.Quaternionf turned;
	private static double tan;

	private static boolean eye() {
		if (!here()) {
			return false;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		var c = client.gameRenderer.getCamera();
		var p = c.getCameraPos();
		turned = new org.joml.Quaternionf(c.getRotation());
		//?} else if <26.2 {
		/*var c = client.gameRenderer.getMainCamera();
		var p = c.position();
		turned = new org.joml.Quaternionf(c.rotation());
		*///?} else {
		/*var c = client.gameRenderer.mainCamera();
		var p = c.position();
		turned = new org.joml.Quaternionf(c.rotation());
		*///?}
		Float own = RewindApply.fov();
		tan = own != null ? Math.tan(Math.toRadians(own) / 2) : net.veloclient.velo.client.util.ClientCompat.cameraView(p.x, p.y, p.z)[3];
		var f = turned.transform(new org.joml.Vector3f(0, 0, -1));
		camera = new double[] {p.x, p.y, p.z, Math.toDegrees(Math.atan2(-f.x, f.z)), -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, f.y))))};
		return true;
	}

	/** x, y, z, yaw, pitch of what is on screen; null without a world. */
	static double[] camera() {
		return eye() ? camera : null;
	}

	/** The camera for the shaders: 1, right and up (as long as half the picture at 1 block), forward, place, subject. */
	static double[] geometry(double[] subject) {
		if (!eye()) {
			return null;
		}
		var r = turned.transform(new org.joml.Vector3f((float) (tan * wide()), 0, 0));
		var u = turned.transform(new org.joml.Vector3f(0, (float) tan, 0));
		var f = turned.transform(new org.joml.Vector3f(0, 0, -1));
		double[] g = {1, r.x, r.y, r.z, u.x, u.y, u.z, f.x, f.y, f.z, 0, 0, 0, f.x * 12, f.y * 12, f.z * 12};
		for (int i = 0; i < 3; i++) {
			g[10 + i] = camera[i] - 1024 * Math.floor(camera[i] / 1024);
			if (subject != null) {
				g[13 + i] = Math.max(-1000, Math.min(1000, subject[i] - camera[i]));
			}
		}
		return g;
	}

	/** Half the picture's height one block away. */
	static double zoom() {
		return eye() ? tan : 1;
	}

	/** Where the world ends for the depth buffer. */
	static double far() {
		MinecraftClient client = MinecraftClient.getInstance();
		//? if <26.1 {
		return client.gameRenderer.getFarPlaneDistance();
		//?} else {
		/*try {
			//? if <26.2 {
			var c = client.gameRenderer.getMainCamera();
			//?} else {
			/^var c = client.gameRenderer.mainCamera();
			^///?}
			var f = c.getClass().getDeclaredField("depthFar");
			f.setAccessible(true);
			return f.getFloat(c);
		} catch (ReflectiveOperationException e) {
			return 1024;
		}
		*///?}
	}

	private static double wide() {
		return net.veloclient.velo.client.util.ClientCompat.framebufferWidth() / (double) Math.max(1, net.veloclient.velo.client.util.ClientCompat.framebufferHeight());
	}

	/** Where a place in the world is in the picture: 0..1 across, 0..1 down, how far away; null behind the camera. */
	static double[] project(double x, double y, double z) {
		if (!eye()) {
			return null;
		}
		var v = new org.joml.Vector3f((float) (x - camera[0]), (float) (y - camera[1]), (float) (z - camera[2]));
		new org.joml.Quaternionf(turned).conjugate().transform(v);
		if (v.z > -0.05f) {
			return null;
		}
		double u = 0.5 + v.x / (-v.z * tan * wide()) / 2;
		double w = 0.5 - v.y / (-v.z * tan) / 2;
		return new double[] {(u - StudioPass.fx) / StudioPass.fw, (w - StudioPass.fy) / StudioPass.fh, -v.z};
	}

	/** The line of sight through a place in the picture: from x, y, z in the direction x, y, z. */
	static double[] ray(double u, double v) {
		if (!eye()) {
			return null;
		}
		double a = (StudioPass.fx + u * StudioPass.fw - 0.5) * 2 * tan * wide();
		double b = -(StudioPass.fy + v * StudioPass.fh - 0.5) * 2 * tan;
		var d = turned.transform(new org.joml.Vector3f((float) a, (float) b, -1)).normalize();
		return new double[] {camera[0], camera[1], camera[2], d.x, d.y, d.z};
	}

	// ---- files ----

	/** Shows a file in the system's file manager. */
	static void show(java.nio.file.Path f) {
		java.io.File dir = java.nio.file.Files.isDirectory(f) ? f.toFile() : f.toAbsolutePath().getParent().toFile();
		net.veloclient.velo.client.gui.FileManagerOpener.open(dir, status -> {
		});
	}

	static void open(java.nio.file.Path f) {
		net.veloclient.velo.client.gui.FileManagerOpener.open(f.toFile(), status -> {
		});
	}

	private static volatile boolean picking;

	/** The system's own window for choosing files; the answer comes on the game's thread. */
	static void pick(String title, boolean many, java.util.function.Consumer<List<java.nio.file.Path>> to) {
		if (picking) {
			return;
		}
		picking = true;
		window(title, many, to);
	}

	//? if <26.3 {
	private static void window(String title, boolean many, java.util.function.Consumer<List<java.nio.file.Path>> to) {
		Thread t = new Thread(() -> {
			try {
				String s = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(title, "", null, null, many);
				if (s != null && !s.isBlank()) {
					List<java.nio.file.Path> l = new ArrayList<>();
					for (String f : s.split("\\|")) {
						l.add(java.nio.file.Path.of(f));
					}
					run(() -> to.accept(l));
				}
			} catch (Throwable e) {
				noWindow(e);
			} finally {
				picking = false;
			}
		}, "Velo Studio file window");
		t.setDaemon(true);
		t.start();
	}
	//?} else {
	/*private static org.lwjgl.sdl.SDL_DialogFileCallback answer;

	private static void window(String title, boolean many, java.util.function.Consumer<List<java.nio.file.Path>> to) {
		try {
			if (answer != null) {
				answer.free();
			}
			answer = org.lwjgl.sdl.SDL_DialogFileCallback.create((data, files, filter) -> {
				List<java.nio.file.Path> l = new ArrayList<>();
				for (long at = files; files != 0; at += org.lwjgl.system.Pointer.POINTER_SIZE) {
					long f = org.lwjgl.system.MemoryUtil.memGetAddress(at);
					if (f == 0) {
						break;
					}
					l.add(java.nio.file.Path.of(org.lwjgl.system.MemoryUtil.memUTF8(f)));
				}
				picking = false;
				if (files == 0) {
					noWindow(null);
				} else if (!l.isEmpty()) {
					run(() -> to.accept(l));
				}
			});
			org.lwjgl.sdl.SDLDialog.SDL_ShowOpenFileDialog(answer, 0L, net.minecraft.client.Minecraft.getInstance().getWindow().handle(), null, (CharSequence) null, many);
		} catch (Throwable e) {
			picking = false;
			noWindow(e);
		}
	}
	*///?}

	private static void noWindow(Throwable e) {
		Studio.LOG.warn("Rewind Studio: no file window", e);
		run(() -> Studio.say("Couldn't open a file window - drag the file into the game instead"));
	}

	static void run(Runnable r) {
		//? if <26.1 {
		MinecraftClient.getInstance().send(r);
		//?} else {
		/*MinecraftClient.getInstance().schedule(r);
		*///?}
	}
}
//?}

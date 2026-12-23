package net.veloclient.velo.client.lobby;

import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The live 3D place behind the title screen: where you last played, with you (and your party) standing in it.
 * The only class the UI talks to. Everything here is render thread only.
 */
public final class Lobby {

	/** Camera positions; changing one glides there. */
	public enum Pose { HOME, LOCKER }

	/** One place in the picker. {@code id} goes to {@link #select}. */
	public record Scene(String id, String name, boolean server, long savedAt, boolean selected) {
	}

	/** Where a slot's head is on screen, in GUI pixels: x centre, y just above the head. */
	public record Head(float x, float y, boolean visible) {
	}

	public static final int SLOTS = 4;

	/** The picker's names for {@link #style}: 0 is the normal background, the rest are the looks of the place. */
	// where the subject stands on screen, 0.5 = centre, and how far the lens has glided there
	private static float focusTarget = 0.5f;
	//? if >=26.1 {
	/*private static float shift;
	*///?}

	// you in the place: when you started to appear, when you started to go (0: you are staying)
	private static long born, left, seen;
	private static Object place;

	/** How much of you stands in {@code shown}: comes together when the place appears, comes apart once {@link #leave} was told. */
	static float presence(Object shown) {
		long now = System.nanoTime();
		if (shown != place) {
			LobbyPlayer.rest(); // another place: from the front again
		}
		if (shown != place || now - seen > 700_000_000L) {
			place = shown;
			born = now + 350_000_000L; // the place fades in first
			left = 0;
		}
		seen = now;
		if (left == 0 && Intro.running()) {
			return Intro.presence();
		}
		float p = Math.max(0, Math.min(1, (now - born) / 1e9f / LobbyPlayer.ARRIVE));
		return left == 0 ? p : Math.max(0, Math.min(p, 1 - (now - left) / 1e9f / LobbyPlayer.LEAVE));
	}

	/** True while the screen over the place is on the way into a world: your figure leaves it. */
	public static void leave(boolean going) {
		if (!going) {
			left = 0;
		} else if (left == 0) {
			left = System.nanoTime();
		}
	}

	// the screen over the place draws you itself (with everything you wear): the place leaves its own figure out
	private static volatile boolean figureOutside;

	public static void figureOutside(boolean outside) {
		figureOutside = outside;
	}

	static boolean figureOutside() {
		return figureOutside;
	}

	/**
	 * Where you stand in the drawn picture, in GUI pixels: the point halfway up your body, how many pixels a block is
	 * there, how far you are turned from the viewer (degrees), how far the camera looks down (radians) and how much of
	 * you has arrived (0..1).
	 */
	public record Stand(float x, float y, float pixelsPerBlock, float yaw, float pitch, float presence) {
	}

	/** {@link Stand} at the point {@code above} blocks over your feet, or null while the place has nowhere to stand yet. */
	public static Stand stand(int width, int height, float above) {
		float[] eye = new float[3], to = new float[3];
		float screenShift, tanX, tanY, arrived;
		float picX = 0, picY = 0, picW = width, picH = height;
		SceneData data;
		//? if >=26.1 {
		/*if (!ready()) {
			return null;
		}
		data = view.data;
		LobbyPlayer.shot(data, view::full, view.age(), eye, to);
		screenShift = shift;
		var window = net.minecraft.client.Minecraft.getInstance().getWindow();
		float aspect = window.getWidth() / (float) Math.max(1, window.getHeight());
		tanX = Math.min(0.404f * aspect, 1.1f);
		tanY = tanX / aspect;
		arrived = presence(view);
		*///?} else if <26 {
		SoftLobby.Picture picture = SoftLobby.shown();
		SoftView view = SoftLobby.view();
		if (picture == null || view == null || picture.figure()) {
			return null;
		}
		data = view.data();
		float[] c = picture.camera();
		System.arraycopy(c, 0, eye, 0, 3);
		System.arraycopy(c, 3, to, 0, 3);
		screenShift = c[6];
		tanY = 0.404f;
		tanX = tanY * SoftView.W / SoftView.H;
		float scale = Math.max(width / (float) SoftView.W, height / (float) SoftView.H);
		picW = Math.round(SoftView.W * scale);
		picH = Math.round(SoftView.H * scale);
		picX = (width - (int) picW) / 2;
		picY = (height - (int) picH) / 2;
		arrived = presence(view);
		//?} else {
		/*if (true) {
			return null;
		}
		*///?}
		//? if <26 || >=26.1 {
		double fx = to[0] - eye[0], fy = to[1] - eye[1], fz = to[2] - eye[2];
		double length = Math.sqrt(fx * fx + fy * fy + fz * fz), flat = Math.sqrt(fx * fx + fz * fz);
		fx /= length;
		fy /= length;
		fz /= length;
		double rx = -(to[2] - eye[2]) / flat, rz = (to[0] - eye[0]) / flat;
		double ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
		double px = data.x - eye[0], py = data.y + above - eye[1], pz = data.z - eye[2];
		double depth = px * fx + py * fy + pz * fz;
		if (depth < 0.3) {
			return null;
		}
		double u = (px * rx + pz * rz) / depth / tanX, v = (px * ux + py * uy + pz * uz) / depth / tanY;
		float x = picX + (float) ((u + screenShift + 1) / 2) * picW;
		float y = picY + (float) ((1 - v) / 2) * picH;
		float ppb = (float) (picH / 2 / (tanY * depth));
		float yaw = wrap(data.yaw - (float) Math.toDegrees(Math.atan2(-px, pz)));
		float pitch = (float) Math.atan2(-py, Math.sqrt(px * px + pz * pz));
		return new Stand(x, y, ppb, yaw, pitch, arrived);
		//?}
	}

	private static float wrap(float degrees) {
		float d = degrees % 360;
		return d > 180 ? d - 360 : d < -180 ? d + 360 : d;
	}

	private static final String[] STYLES = {"Off", "Clear", "Dusk", "Misty"};

	private Lobby() {
	}

	/** False: this version or graphics driver can't show the lobby - keep the normal title screen. */
	public static boolean supported() {
		//? if >=26.1 {
		/*return !broken;
		*///?} else if <26 {
		return SoftLobby.supported();
		//?} else {
		/*return false;
		*///?}
	}

	/** 0 off (the normal background), 1 clear, 2 dusk, 3 misty. Remembered. */
	public static int style() {
		return SceneStore.style();
	}

	public static String styleName() {
		return STYLES[style()];
	}

	/** Off, Clear, Dusk, Misty, Off... */
	public static void cycleStyle() {
		SceneStore.style((style() + 1) % STYLES.length);
	}

	/** The scene is built and can be drawn. Until then draw the old background. */
	public static boolean ready() {
		//? if >=26.1 {
		/*if (!supported() || style() == 0) {
			return false;
		}
		try {
			pump();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
		return view != null && shownKey != null;
		*///?} else if <26 {
		return SoftLobby.ready();
		//?} else {
		/*return false;
		*///?}
	}

	/** The place is on its way (it isn't {@link #ready} yet, but will be in a moment). */
	public static boolean loading() {
		//? if >=26.1 {
		/*return supported() && style() != 0 && loadingKey != null;
		*///?} else if <26 {
		return SoftLobby.loading();
		//?} else {
		/*return false;
		*///?}
	}

	/** Starts loading the chosen scene (off-thread). Call every frame the lobby may be drawn; calling again is free. */
	public static void open() {
		//? if >=26.1 {
		/*if (!supported()) {
			return;
		}
		if (style() == 0) {
			dispose();
			return;
		}
		try {
			pump();
			String id = SceneStore.current();
			SceneStore.Info info = id == null ? null : SceneStore.info(id);
			if (info == null) {
				return;
			}
			String key = id + ":" + info.savedAt();
			if (key.equals(shownKey)) {
				if (view != null && view.shadowStyle != style() && !baking) {
					rebake(key);
				}
			} else if (!key.equals(loadingKey) && !key.equals(failedKey)) {
				load(id, key);
			}
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
		*///?} else if <26 {
		SoftLobby.open();
		//?}
	}

	/** Draws the scene over the whole screen, before anything else. False (nothing drawn) while not {@link #ready}. */
	public static boolean draw(DrawContext context, int width, int height) {
		//? if >=26.1 {
		/*if (!ready()) {
			return false;
		}
		try {
			float target = (focusTarget - 0.5f) * 2;
			long now = System.nanoTime();
			float dt = Math.min(0.1f, (now - lastDraw) / 1e9f);
			lastDraw = now;
			shift += (target - shift) * Math.min(1f, dt * 4f);
			LobbyPlayer.step(view.data, view::full, view.age(), dt);
			wanted = true; // drawn by paint()
			Intro.frame(view);
			// a short fade from black so the picture never pops in
			float fade = Intro.black();
			if (fade > 0f) {
				context.fill(0, 0, width, height, Math.round(Math.min(1f, fade) * 255) << 24);
			}
			return true;
		} catch (RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
		*///?} else if <26 {
		return SoftLobby.draw(context, width, height, focusTarget);
		//?} else {
		/*return false;
		*///?}
	}

	//? if >=26.1 {
	/*private static boolean wanted;

	// Puts the place on the picture, right before the GUI goes over it. Not in draw(): that runs while the frame is still
	// being collected, and the game empties the picture after that.
	public static void paint() {
		if (!wanted) {
			return;
		}
		wanted = false;
		if (view == null) {
			return;
		}
		try {
			view.draw(style(), view.age(), shift);
			net.veloclient.velo.client.devtools.TitleShots.painted();
		} catch (RuntimeException | LinkageError e) {
			fail(e);
		}
	}
	*///?}

	/** The world is about to be left: stores where you stand for the title screen and the launcher. */
	public static void leaving() {
		//? if >=26.1 {
		/*SceneCapture.leaving();
		*///?} else if <26 {
		SoftCapture.leaving();
		//?}
	}

	/** Once per game tick: remembers good spots while you play, and frees the picture when a world opens. */
	public static void tick() {
		//? if >=26.1 {
		/*var client = net.minecraft.client.Minecraft.getInstance();
		SceneCapture.tick(client);
		if (client.level != null && view != null) {
			dispose();
		}
		*///?} else if <26 {
		SoftLobby.tick();
		//?}
	}

	//? if >=26.2 {
	/*// Dev only (TitleShots)
	public static void devCapture(String id, float yaw) {
		SceneCapture.now(id, yaw);
	}

	public static boolean devBusy() {
		return SceneCapture.busy();
	}

	public static String devState() {
		return "ready=" + ready() + " broken=" + broken + " shown=" + shownKey + " loading=" + loadingKey + " failed=" + failedKey + " prepared=" + (prepared != null) + " view=" + view + " age=" + (view == null ? -1 : view.age());
	}

	public static void devStyle(int style) {
		SceneStore.style(style);
	}
	*///?}

	public static void pose(Pose pose) {
	}

	public static Pose pose() {
		return Pose.HOME;
	}

	/** Push-in while joining, 0 (home) to 1 (right before the world appears). */
	public static void join(float progress) {
	}

	/** Where you stand on screen: 0.5 centre, 0.3 further left (makes room for panels). Glides there. */
	public static void focus(float screenX) {
		focusTarget = Math.max(0.2f, Math.min(0.8f, screenX));
	}

	/** Slot 0 is always you. 1-3: party members; null uuid clears the slot. The skin and Velo cosmetics load by uuid. */
	public static void slot(int slot, UUID uuid, String name) {
	}

	/** A mouse drag in screen pixels: left and right circles you, up and down raises and lowers the camera. */
	public static void drag(float dx, float dy) {
		LobbyPlayer.drag(dx, dy);
		//? if <26 {
		SoftLobby.draggedAt = System.nanoTime();
		//?}
	}

	/** Back to the first view. */
	public static void rest() {
		LobbyPlayer.rest();
	}

	/** The slot under the mouse (GUI pixels), or -1. */
	public static int slotAt(double mouseX, double mouseY) {
		return -1;
	}

	public static Head head(int slot) {
		return new Head(0, 0, false);
	}

	/** Name of the place shown ("LuckySMP", a world's name), or "" for the bundled one. */
	public static String sceneName() {
		//? if >=26.1 {
		/*return view == null ? "" : view.name;
		*///?} else if <26 {
		return SoftLobby.sceneName();
		//?} else {
		/*return "";
		*///?}
	}

	/** Every stored place, newest first. */
	public static List<Scene> scenes() {
		if (!supported()) {
			return List.of();
		}
		String current = SceneStore.current();
		List<Scene> out = new ArrayList<>();
		for (SceneStore.Info info : SceneStore.list()) {
			out.add(new Scene(info.id(), info.name(), info.server(), info.savedAt(), info.id().equals(current)));
		}
		return out;
	}

	/** Shows another place; null = always the last one played. Remembered. */
	public static void select(String id) {
		SceneStore.select(id);
	}

	public static void delete(String id) {
		SceneStore.delete(id);
	}

	/** Frees everything on the graphics card. Joining a world does this by itself. */
	public static void dispose() {
		//? if >=26.1 {
		/*if (view != null) {
			view.close();
			view = null;
		}
		shownKey = null;
		*///?} else if <26 {
		SoftLobby.dispose();
		//?}
	}

	//? if >=26.1 {
	/*private static final java.util.concurrent.ExecutorService LOADER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Velo lobby load");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	// A place built off-thread, waiting for the render thread to put it on the graphics card.
	private record Prepared(String key, SceneData data, SceneMesher mesher, float[][] shapes, boolean[] leaves, SceneShadow shadow, int style) {
	}

	// Shadows baked again for another style.
	private record Rebaked(String key, SceneShadow shadow, int style) {
	}

	private static SceneView view;
	private static String shownKey;
	private static volatile String loadingKey, failedKey;
	private static volatile boolean baking;
	private static volatile Prepared prepared;
	private static volatile Rebaked rebaked;
	private static volatile boolean broken;
	private static long lastDraw = System.nanoTime();

	// render thread: takes what the background thread finished
	private static void pump() {
		Prepared p = prepared;
		if (p != null) {
			prepared = null;
			try {
				SceneView next = new SceneView(p.data(), p.mesher(), p.shapes(), p.leaves());
				next.shadow(p.shadow(), p.style());
				if (view != null) {
					view.close();
				}
				view = next;
				shownKey = p.key();
			} finally {
				p.mesher().free();
				loadingKey = null;
			}
		}
		Rebaked r = rebaked;
		if (r != null) {
			rebaked = null;
			if (view != null && r.key().equals(shownKey)) {
				view.shadow(r.shadow(), r.style());
			}
			baking = false;
		}
	}

	private static void fail(Throwable e) {
		broken = true;
		prepared = null;
		dispose();
		net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby is off for this session", e);
	}

	private static SceneShadow bake(SceneData data, float[][] shapes, boolean[] leaves, int style) {
		SceneView.Look look = SceneView.look(style, data.dimension);
		if (!look.shadows()) {
			return null;
		}
		float[] l = SceneView.lightDirection(look, data.yaw);
		SceneShadow shadow = new SceneShadow(data, shapes, leaves);
		shadow.bake(l[0], l[1], l[2], 768);
		return shadow;
	}

	private static void load(String id, String key) {
		loadingKey = key;
		var mc = net.minecraft.client.Minecraft.getInstance();
		var models = mc.getModelManager().getBlockStateModelSet();
		var fluids = mc.getModelManager().getFluidStateModelSet();
		var colors = mc.getBlockColors();
		int style = style();
		LOADER.execute(() -> {
			SceneMesher mesher = null;
			try {
				SceneData data = SceneStore.load(id);
				if (data == null) {
					failedKey = key;
					loadingKey = null;
					return;
				}
				SceneLevel level = new SceneLevel(data);
				data.y = LobbyPlayer.ground(data, (x, y, z) -> !level.state(x, y, z).isAir(), false);
				mesher = new SceneMesher(level, models, fluids, colors, eye(data, level));
				mesher.build();
				float[][] shapes = new float[level.palette.length][];
				boolean[] leaves = new boolean[level.palette.length];
				SceneMesher.shapes(level, shapes, leaves);
				prepared = new Prepared(key, data, mesher, shapes, leaves, bake(data, shapes, leaves, style), style);
			} catch (RuntimeException | LinkageError e) {
				if (mesher != null) {
					mesher.free();
				}
				failedKey = key;
				loadingKey = null;
				net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby place {} can't be built", id, e);
			}
		});
	}

	// where the camera is at first: the water behind it is sorted for this
	private static float[] eye(SceneData data, SceneLevel level) {
		float[] eye = new float[3];
		LobbyPlayer.shot(data, (x, y, z) -> level.state(x, y, z).isSolidRender(), 0, eye, new float[3]);
		return eye;
	}

	private static void rebake(String key) {
		baking = true;
		SceneView shown = view;
		SceneData data = shown.data;
		float[][] shapes = shown.shapes;
		boolean[] leaves = shown.leaves;
		int style = style();
		LOADER.execute(() -> {
			try {
				rebaked = new Rebaked(key, bake(data, shapes, leaves, style), style);
			} catch (RuntimeException | LinkageError e) {
				rebaked = new Rebaked(key, null, style);
				net.veloclient.velo.VeloClient.LOGGER.warn("[Velo] Lobby shadows can't be baked", e);
			}
		});
	}
	*///?}
}

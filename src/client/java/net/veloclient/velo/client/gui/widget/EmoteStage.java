package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.emotes.EmoteEffects;
import net.veloclient.velo.client.emotes.EmoteFx;
import net.veloclient.velo.client.emotes.EmoteGeometry;
import net.veloclient.velo.client.emotes.EmoteLibrary;
import net.veloclient.velo.client.emotes.EmoteProps;
import net.veloclient.velo.client.emotes.Emotes;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Every small emote preview (Store cards, Locker tiles, the wheel, popups): your own player model with your skin,
 * posed by the same code as in game ({@code EmotePoseMixin}), with the emote's real particles and props
 * ({@code EmoteFxRenderer}). Any number can be on screen: each has its own picture-in-picture renderer
 * ({@code EmoteStageGuiMixin}), its own render state id and its own effects. At rest a tile holds the emote's most
 * telling moment; pointed at, it plays. The framing is measured from the whole animation, so nothing is cut off.
 *
 * <p>1.21.1 and 1.21.4 can't draw entities in the GUI without a world: they keep the flat {@link EmoteFigure}.
 */
public final class EmoteStage {

	/** Render state ids of the stages: {@code BASE - n}, never a real entity id. */
	private static final int BASE = -1_400_000;
	private static final int SPAN = 100_000;
	private static final float STEP = 1f / 30f;
	private static final float YAW = (float) Math.toRadians(18);
	private static final float PITCH = (float) Math.toRadians(7);
	private static final long FORGET_NANOS = 3_000_000_000L;

	private record Key(Object owner, String emote) {
	}

	/** Extents of an emote on screen, in blocks: the middle across, the lowest point, width and height. */
	private record Fit(float centerX, float bottom, float width, float height) {
	}

	private record FitKey(String emote, int version) {
	}

	/** One preview: its place in the GUI renderer, its pose and its effects. */
	public static final class Slot {
		private final int id;
		private final String emoteId;
		private final EmoteFx.Emitter emitter = new EmoteFx.Emitter();
		private final float[] pose = new float[EmoteLibrary.POSE_FLOATS];
		private final EmoteFx.Anchors anchors = EmoteEffects.anchorsFor(pose);
		private Object renderer;
		private boolean posed;
		private boolean playing;
		private int version = -1;
		private float time;
		private long lastNanos;
		private long lastDrawn;

		private Slot(int id, String emoteId) {
			this.id = id;
			this.emoteId = emoteId;
			System.arraycopy(EmoteGeometry.restPose(), 0, pose, 0, Math.min(pose.length, EmoteGeometry.restPose().length));
		}

		public EmoteFx.Emitter emitter() {
			return emitter;
		}

		public EmoteFx.Anchors anchors() {
			return anchors;
		}
	}

	private static final Map<Key, Slot> SLOTS = new HashMap<>();
	private static final Map<Integer, Slot> BY_ID = new HashMap<>();
	private static final Map<FitKey, Fit> FITS = new HashMap<>();
	private static int nextId;
	private static long lastSweep;

	private EmoteStage() {
	}

	// ---------------------------------------------------------------- for the renderers

	public static Slot slot(int stateId) {
		return stateId <= BASE && stateId > BASE - SPAN ? BY_ID.get(stateId) : null;
	}

	/** The pose this stage's model takes (null while the emote is still loading). */
	public static float[] pose(Slot slot) {
		return slot.posed ? slot.pose : null;
	}

	/** The viewer's right and up in the stage player's body space (for the effect sprites). */
	public static float[][] billboard() {
		Quaternionf back = view().conjugate();
		return new float[][] {toBody(back.transform(new Vector3f(1, 0, 0))), toBody(back.transform(new Vector3f(0, -1, 0)))};
	}

	private static float[] toBody(Vector3f entity) {
		Vector3f v = entity.rotateY(YAW);
		return new float[] {v.x, v.y, -v.z};
	}

	private static Quaternionf view() {
		return new Quaternionf().rotationZ((float) Math.PI).mul(new Quaternionf().rotateX(-PITCH));
	}

	/** A body space point (x right, y up, z forwards) as the GUI sees it: x right, y down, in blocks. */
	private static Vector3f project(float x, float y, float z) {
		return view().transform(new Vector3f(x, y, -z).rotateY(-YAW));
	}

	// ---------------------------------------------------------------- drawing

	/**
	 * Draws {@code emoteId} on your player, as large as fits inside (x1, y1)-(x2, y2) with its feet towards the bottom.
	 *
	 * @param owner   what tells two places apart that show the same emote
	 * @param animate true plays it (hovered or selected), false holds its key moment
	 */
	public static void draw(DrawContext context, Object owner, String emoteId, float x1, float y1, float x2, float y2, boolean animate) {
		if (emoteId == null || x2 - x1 < 4 || y2 - y1 < 4) {
			return;
		}
		//? if >=1.21.5 {
		long now = System.nanoTime();
		sweep(now);
		Slot slot = SLOTS.computeIfAbsent(new Key(owner, emoteId), k -> {
			int id = BASE - (nextId++ % SPAN);
			Slot created = new Slot(id, emoteId);
			BY_ID.put(id, created);
			return created;
		});
		if (slot.renderer == null) {
			slot.renderer = newRenderer();
		}
		slot.lastDrawn = now;
		EmoteLibrary.Emote emote = EmoteLibrary.get(emoteId);
		step(slot, emote, animate, now);
		submit(context, slot, fit(emoteId, emote), x1, y1, x2, y2);
		//?} else {
		/*EmoteFigure.draw(context, owner, emoteId, (x1 + x2) / 2f, y2 - 1, Math.min((y2 - y1) / 36f, (x2 - x1) / 26f),
				net.veloclient.velo.client.emotes.EmoteCatalog.accent(emoteId));
		*///?}
	}

	//? if >=1.21.5 {
	private static void sweep(long now) {
		if (now - lastSweep < 1_000_000_000L) {
			return;
		}
		lastSweep = now;
		for (Iterator<Slot> it = SLOTS.values().iterator(); it.hasNext(); ) {
			Slot slot = it.next();
			if (now - slot.lastDrawn > FORGET_NANOS) {
				if (slot.renderer instanceof AutoCloseable closeable) {
					try {
						closeable.close();
					} catch (Exception ignored) {
						// its textures go with the game
					}
				}
				BY_ID.remove(slot.id);
				it.remove();
			}
		}
	}

	/** Moves this preview on: the pose, then the effects that fell due. */
	private static void step(Slot slot, EmoteLibrary.Emote emote, boolean animate, long now) {
		if (emote == null) {
			slot.posed = false;
			return;
		}
		boolean reset = !slot.posed || slot.version != EmoteLibrary.version() || (slot.playing && !animate);
		if (reset) {
			slot.version = EmoteLibrary.version();
			slot.emitter.clear();
			slot.time = 0;
			slot.posed = true;
			fire(slot, emote, -1f, 0f);
			advance(slot, emote, keyTime(emote));
		} else if (animate) {
			advance(slot, emote, slot.time + Math.min(0.1f, Math.max(0f, (now - slot.lastNanos) / 1e9f)));
		}
		slot.playing = animate;
		slot.lastNanos = now;
		// a preview on you and this tile show the same moment (its sounds play on that clock)
		Emotes.Playing preview = Emotes.preview();
		if (animate && preview != null && preview.id.equals(slot.emoteId) && preview.seconds() > slot.time) {
			advance(slot, emote, preview.seconds());
		}
	}

	private static void advance(Slot slot, EmoteLibrary.Emote emote, float to) {
		float cycle = emote.durationSeconds();
		if (to - slot.time > Math.max(8f, cycle)) {
			slot.emitter.clear();
			slot.time = to - 2f;
		}
		while (slot.time < to - 1e-4f) {
			float next = Math.min(to, slot.time + STEP);
			poseAt(emote, next, slot.pose);
			if (!emote.loop() && (int) (next / cycle) != (int) (slot.time / cycle)) {
				slot.emitter.release();
			}
			fire(slot, emote, slot.time, next);
			slot.emitter.update(next - slot.time, slot.anchors);
			slot.time = next;
		}
		poseAt(emote, slot.time, slot.pose);
	}

	private static void poseAt(EmoteLibrary.Emote emote, float seconds, float[] out) {
		Emotes.poseAt(emote, (seconds * emote.fps()) % Math.max(1, emote.frameCount() - 1), out);
	}

	/** The events in ({@code from}, {@code to}], repeating each time round like a preview does. */
	private static void fire(Slot slot, EmoteLibrary.Emote emote, float from, float to) {
		float cycle = emote.durationSeconds();
		for (int loop = (int) Math.floor(Math.max(0f, from) / cycle); loop <= (int) Math.floor(to / cycle); loop++) {
			for (EmoteLibrary.Event e : emote.events()) {
				float at = loop * cycle + e.t();
				if (at <= from || at > to) {
					continue;
				}
				if (e.fx() != null && EmoteEffects.particlesOn()) {
					slot.emitter.fire(e.fx(), e.at(), slot.anchors);
				}
				if (e.prop() != null) {
					slot.emitter.prop(e.prop());
				}
			}
		}
	}

	/**
	 * The most telling moment: where the limbs are furthest from standing (after the props have arrived), face towards
	 * you, and not mid-flip unless the emote is mostly upside down anyway.
	 */
	private static float keyTime(EmoteLibrary.Emote emote) {
		float duration = emote.durationSeconds();
		float from = Math.min(1.1f, duration * 0.35f);
		float to = Math.max(from, duration * 0.9f);
		float[] pose = new float[EmoteLibrary.POSE_FLOATS];
		float[] rest = EmoteGeometry.restPose();
		float[] a = new float[3];
		float[] b = new float[3];
		int samples = (int) ((to - from) / 0.1f) + 1;
		float[] score = new float[samples];
		boolean[] inverted = new boolean[samples];
		int upsideDown = 0;
		for (int i = 0; i < samples; i++) {
			poseAt(emote, from + i * 0.1f, pose);
			for (String at : new String[] {"head", "rhand", "lhand", "chest", "feet"}) {
				EmoteGeometry.anchor(pose, at, a);
				EmoteGeometry.anchor(rest, at, b);
				score[i] += Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + 0.5f * Math.abs(a[2] - b[2]);
			}
			// arms up read best in a small tile
			EmoteGeometry.anchor(pose, "rhand", a);
			EmoteGeometry.anchor(pose, "lhand", b);
			score[i] += Math.max(0, 14 - Math.min(a[1], b[1]));
			float facing = facing(pose);
			score[i] += 12 * facing - (facing < 0.3f ? 100 : 0);
			// (model space: y points down)
			EmoteGeometry.anchor(pose, "head", a);
			EmoteGeometry.anchor(pose, "chest", b);
			inverted[i] = a[1] > b[1];
			upsideDown += inverted[i] ? 1 : 0;
		}
		int best = 0;
		for (int i = 0; i < samples; i++) {
			if (inverted[i] && upsideDown * 2 < samples) {
				score[i] -= 200;
			}
			if (score[i] > score[best]) {
				best = i;
			}
		}
		return from + best * 0.1f;
	}

	/** How much the face points at the viewer: 1 straight ahead, -1 turned away. */
	private static float facing(float[] pose) {
		float[] corners = EmoteGeometry.corners(pose, 0);
		float x = 0;
		float y = 0;
		float z = 0;
		// every other corner is on the face side (the box's -z end)
		for (int k = 0; k < corners.length; k += 3) {
			float side = (k / 3) % 2 == 0 ? 1 : -1;
			x += side * corners[k];
			y += side * corners[k + 1];
			z += side * corners[k + 2];
		}
		float length = (float) Math.sqrt(x * x + y * y + z * z);
		return length < 1e-4f ? 0 : -z / length;
	}

	// ---------------------------------------------------------------- framing

	/** Screen-space box of points, in blocks. */
	private static final class Box {
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;

		void add(float x, float y, float z) {
			Vector3f p = project(x, y, z);
			minX = Math.min(minX, p.x);
			maxX = Math.max(maxX, p.x);
			minY = Math.min(minY, p.y);
			maxY = Math.max(maxY, p.y);
		}
	}

	/** Measures the whole animation: the body and props always fit; flying particles count up to a margin around them. */
	private static Fit fit(String emoteId, EmoteLibrary.Emote emote) {
		return FITS.computeIfAbsent(new FitKey(emoteId, emote == null ? -1 : EmoteLibrary.version()), k -> measure(emote));
	}

	private static Fit measure(EmoteLibrary.Emote emote) {
		// body space limits: at least a standing player
		float[] body = {-0.5f, 0f, -0.3f, 0.5f, 2.05f, 0.3f};
		List<float[]> props = new ArrayList<>();
		Box hard = new Box();
		hard.add(-0.5f, 0, 0);
		hard.add(0.5f, 2.05f, 0);
		if (emote != null) {
			float[] pose = new float[EmoteLibrary.POSE_FLOATS];
			EmoteFx.Anchors anchors = EmoteEffects.anchorsFor(pose);
			float duration = emote.durationSeconds();
			for (float t = 0; t <= duration; t += 0.08f) {
				poseAt(emote, t, pose);
				for (int part = 0; part < 6; part++) {
					float[] c = EmoteGeometry.corners(pose, part);
					for (int i = 0; i < 24; i += 3) {
						float x = -c[i] / 16f;
						float y = (24f - c[i + 1]) / 16f;
						float z = -c[i + 2] / 16f;
						// the hat layer stands a little off the head
						float grow = part == 0 ? 0.035f : 0.02f;
						hard.add(x, y + grow, z);
						hard.add(x, y - grow, z);
						grow(body, x, y, z);
					}
				}
				for (EmoteLibrary.Event e : emote.events()) {
					if (e.prop() != null && e.t() <= t && (e.prop().duration() <= 0 || t <= e.t() + e.prop().duration())) {
						addProp(hard, props, e.prop(), anchors);
					}
				}
			}
			// the effects, played through once
			EmoteFx.Emitter emitter = new EmoteFx.Emitter();
			Box soft = hard;
			EmoteFx.Out out = new EmoteFx.Out() {
				private void point(float x, float y, float z, float size) {
					x = Math.max(body[0] - 0.55f, Math.min(body[3] + 0.55f, x));
					y = Math.max(-0.35f, Math.min(body[4] + 1.1f, y));
					z = Math.max(body[2] - 0.4f, Math.min(body[5] + 0.4f, z));
					soft.add(x - size, y, z);
					soft.add(x + size, y + size, z);
				}

				@Override
				public void sprite(float x, float y, float z, float size, int rgb, float alpha, int cell, float angle, float offset) {
					if (alpha > 0.25f) {
						point(x - offset, y, z, size);
					}
				}

				@Override
				public void flat(float x, float y, float z, float size, int rgb, float alpha, int cell, float angle) {
					if (alpha > 0.25f) {
						point(x, y, z, Math.min(size, 0.9f));
					}
				}

				@Override
				public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
					// lightning comes from far above: it enters the picture from the top
				}
			};
			float from = -1f;
			for (float t = 0; t <= Math.min(10f, duration); t += 1f / 15f) {
				poseAt(emote, t, pose);
				for (EmoteLibrary.Event e : emote.events()) {
					if (e.fx() != null && e.t() > from && e.t() <= t) {
						emitter.fire(e.fx(), e.at(), anchors);
					}
				}
				emitter.update(1f / 15f, anchors);
				emitter.draw(out, anchors);
				from = t;
			}
		}
		return new Fit((hard.minX + hard.maxX) / 2f, hard.maxY, hard.maxX - hard.minX, hard.maxY - hard.minY);
	}

	private static void grow(float[] b, float x, float y, float z) {
		b[0] = Math.min(b[0], x);
		b[1] = Math.min(b[1], y);
		b[2] = Math.min(b[2], z);
		b[3] = Math.max(b[3], x);
		b[4] = Math.max(b[4], y);
		b[5] = Math.max(b[5], z);
	}

	/** A prop's mesh box where it stands (or where the hand / head is now), as {@code EmoteFxRenderer} places it. */
	private static void addProp(Box box, List<float[]> cache, EmoteFx.PropSpec s, EmoteFx.Anchors anchors) {
		EmoteProps.Mesh mesh = EmoteProps.get(s.id());
		if (mesh == null || mesh.vertices().length == 0) {
			return;
		}
		float[] at = {s.x(), s.y(), s.z()};
		String where = s.at() == null ? "ground" : s.at();
		if (!"ground".equals(where) && !"kick".equals(s.anim())) {
			float[] a = new float[3];
			anchors.anchor(where, a);
			at = new float[] {a[0] + s.x(), a[1] + s.y(), a[2] + s.z()};
		}
		float[] v = mesh.vertices();
		float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
		float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int i = 0; i < v.length; i += 8) {
			for (int k = 0; k < 3; k++) {
				min[k] = Math.min(min[k], v[i + k]);
				max[k] = Math.max(max[k], v[i + k]);
			}
		}
		Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(s.yaw())).rotateX((float) Math.toRadians(s.pitch()))
				.rotateZ((float) Math.toRadians(s.roll()));
		for (int i = 0; i < 8; i++) {
			Vector3f p = new Vector3f((i & 1) == 0 ? min[0] : max[0], (i & 2) == 0 ? min[1] : max[1], (i & 4) == 0 ? min[2] : max[2])
					.mul(s.scale()).rotate(turn);
			box.add(at[0] - p.x, at[1] + p.y, at[2] + p.z);
		}
	}
	//?}

	// ---------------------------------------------------------------- the game's side

	/** This stage's own renderer for the state, or null when it isn't a stage's. */
	public static Object rendererFor(Object renderState) {
		Slot slot = null;
		//? if >=1.21.5 && <26.1 {
		if (renderState instanceof net.minecraft.client.render.entity.state.PlayerEntityRenderState player) {
			slot = slot(player.id);
		}
		//?} else if >=26.1 {
		/*if (renderState instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState player) {
			slot = slot(player.id);
		}
		*///?}
		return slot == null ? null : slot.renderer;
	}

	//? if >=1.21.5 && <26.1 {
	private static Object newRenderer() {
		MinecraftClient client = MinecraftClient.getInstance();
		return new net.minecraft.client.gui.render.EntityGuiElementRenderer(client.getBufferBuilders().getEntityVertexConsumers(),
				client.getEntityRenderDispatcher());
	}

	private static void submit(DrawContext context, Slot slot, Fit fit, float x1, float y1, float x2, float y2) {
		var pose = context.getMatrices();
		org.joml.Vector2f a = pose.transformPosition(x1, y1, new org.joml.Vector2f());
		org.joml.Vector2f b = pose.transformPosition(x2, y2, new org.joml.Vector2f());
		int left = Math.round(a.x);
		int top = Math.round(a.y);
		int right = Math.round(b.x);
		int bottom = Math.round(b.y);
		if (right - left < 2 || bottom - top < 2) {
			return;
		}
		var state = MenuAvatar.build();
		state.id = slot.id;
		state.age = 0;
		state.bodyYaw = 180f + (float) Math.toDegrees(YAW);
		float size = Math.min((right - left) / fit.width(), (bottom - top) / fit.height()) * 0.96f;
		Vector3f offset = new Vector3f(-fit.centerX(), (bottom - top) * 0.48f / size - fit.bottom(), 0);
		context.addEntity(state, size, offset, view(), new Quaternionf().rotateX(-PITCH), left, top, right, bottom);
	}
	//?} else if >=26.1 {
	/*private static Object newRenderer() {
		return new net.minecraft.client.gui.render.pip.GuiEntityRenderer(net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher());
	}

	private static void submit(DrawContext context, Slot slot, Fit fit, float x1, float y1, float x2, float y2) {
		var pose = context.pose();
		org.joml.Vector2f a = pose.transformPosition(x1, y1, new org.joml.Vector2f());
		org.joml.Vector2f b = pose.transformPosition(x2, y2, new org.joml.Vector2f());
		int left = Math.round(a.x);
		int top = Math.round(a.y);
		int right = Math.round(b.x);
		int bottom = Math.round(b.y);
		if (right - left < 2 || bottom - top < 2) {
			return;
		}
		var state = MenuAvatar.build();
		state.id = slot.id;
		state.ageInTicks = 0;
		state.bodyRot = 180f + (float) Math.toDegrees(YAW);
		float size = Math.min((right - left) / fit.width(), (bottom - top) / fit.height()) * 0.96f;
		Vector3f offset = new Vector3f(-fit.centerX(), (bottom - top) * 0.48f / size - fit.bottom(), 0);
		context.entity(state, size, offset, view(), new Quaternionf().rotateX(-PITCH), left, top, right, bottom);
	}
	*///?}
}

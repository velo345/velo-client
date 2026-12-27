package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.render.AuraFeatureRenderer;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Draws an aura in a GUI (Store cards, Locker tiles) exactly as the world does: the same {@link AuraEffects} emitter
 * into the same {@link AuraFeatureRenderer.Mesh} geometry, around your own skin, seen by {@link ModelScene}'s
 * software camera. No 3D render target.
 *
 * <p>Each card simulates and rebuilds at {@link #STEPS_PER_SECOND}, redraws its last picture in between and freezes
 * while a list is scrolling. Emitters come from {@link #shared} so the tiles a screen rebuilds after every click carry
 * on warm instead of starting empty.
 */
public final class AuraGuiRenderer {

	private static final Identifier ATLAS = Identifier.of("velo-client", "textures/cosmetics/aura/atlas.png");
	private static final int STEPS_PER_SECOND = 30;
	private static final long STEP_NANOS = 1_000_000_000L / STEPS_PER_SECOND;
	private static final float PITCH = (float) Math.toRadians(14);
	/** One card's last built picture (redrawn wherever the card moved to until the next step). */
	private static final class Frame {
		ModelScene.Baked baked;
		long stepped;
		final AuraFeatureRenderer.Mesh mesh = new AuraFeatureRenderer.Mesh();
	}

	private static final Map<AuraEffects.Emitter, Frame> FRAMES = new WeakHashMap<>();
	private static final Map<String, AuraEffects.Emitter> SHARED = new java.util.LinkedHashMap<>(32, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, AuraEffects.Emitter> eldest) {
			return size() > 64;
		}
	};

	private AuraGuiRenderer() {
	}

	/** A warm emitter for a GUI card of aura {@code id} worn with {@code settings}, kept across screen rebuilds. */
	public static AuraEffects.Emitter shared(String id, AuraEffects.Kind kind, AuraEffects.Settings settings) {
		return SHARED.computeIfAbsent(id + "|" + kind + "|" + settings.encode(), k -> {
			AuraEffects.Emitter emitter = new AuraEffects.Emitter(kind);
			// A second in, so the card opens with the aura already there.
			for (int i = 0; i < STEPS_PER_SECOND; i++) {
				emitter.update(1f / STEPS_PER_SECOND, settings, 0, 0, 0);
			}
			return emitter;
		});
	}

	/**
	 * Advances {@code emitter} (frozen in place: the "player" doesn't move) and draws it with the feet at
	 * ({@code cx}, {@code feetY}), {@code scale} pixels per block.
	 */
	public static void draw(DrawContext context, AuraEffects.Emitter emitter, AuraEffects.Settings settings, float cx, float feetY, float scale) {
		Frame frame = FRAMES.computeIfAbsent(emitter, e -> new Frame());
		long now = System.nanoTime();
		if (frame.baked == null || (now - frame.stepped >= STEP_NANOS && !VeloScrollRegion.scrolling())) {
			frame.stepped = now;
			emitter.update(emitter.tick(now), settings, 0, 0, 0);
			float yaw = yaw();
			AuraFeatureRenderer.Mesh mesh = frame.mesh.reset();
			viewer(mesh, yaw, PITCH);
			emitter.draw(settings, 0, 0, 0, mesh);
			if (AuraEffects.voxel(emitter.kind())) {
				mesh.sort();
			}
			ModelScene scene = new ModelScene(yaw, PITCH);
			scene.player(ModelScene.BODY, 255);
			scene.effect(ATLAS, mesh.data, mesh.size);
			frame.baked = scene.bake();
		}
		frame.baked.draw(context, cx, feetY, scale / 16f);
	}

	/** Tells the game's mesh builder where this preview's camera is. */
	static void viewer(AuraFeatureRenderer.Mesh mesh, double yaw, double pitch) {
		mesh.faceX = (float) Math.sin(yaw);
		mesh.faceZ = (float) Math.cos(yaw);
		mesh.flatTilt = 0;
		mesh.camX = (float) (Math.sin(yaw) * Math.cos(pitch) * 40);
		mesh.camY = (float) (1 + Math.sin(pitch) * 40);
		mesh.camZ = (float) (Math.cos(yaw) * Math.cos(pitch) * 40);
	}

	/** The card's slow look left and right around the front. */
	private static float yaw() {
		return (float) Math.sin(System.currentTimeMillis() / 3000.0 % (Math.PI * 2)) * 0.6f;
	}
}

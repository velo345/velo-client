package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.killfx.KillFxEffects;
import net.veloclient.velo.client.cosmetics.render.AuraFeatureRenderer;

/**
 * Draws a kill effect in a GUI (Store cards and pages) with the world's own geometry ({@link AuraFeatureRenderer.Mesh}),
 * seen a little from above. Your own skin stands there until the hit and then dies like any player.
 */
public final class KillFxGuiRenderer {

	private static final Identifier ATLAS = Identifier.of("velo-client", "textures/cosmetics/aura/atlas.png");
	private static final double PITCH = Math.toRadians(16);

	/** A looping preview: restarts a moment after the effect ends. */
	public static final class Loop {
		private final KillFxEffects.Kind kind;
		private KillFxEffects.Burst burst;
		private long lastNanos;
		private float idle;
		private boolean restarted;

		public Loop(KillFxEffects.Kind kind) {
			this.kind = kind;
		}

		/** Starts over now. */
		public void restart() {
			burst = null;
			idle = 0.3f;
		}

		/** True once each time the effect starts over (for its sound). */
		public boolean justStarted() {
			boolean r = restarted;
			restarted = false;
			return r;
		}

		KillFxEffects.Burst step(AuraEffects.Settings settings, double yaw) {
			long now = System.nanoTime();
			float dt = lastNanos == 0 ? 0 : Math.min(0.1f, (now - lastNanos) / 1e9f);
			lastNanos = now;
			if (burst == null || burst.done()) {
				idle += dt;
				if (burst == null && idle < 0.35f || burst != null && idle < 0.7f) {
					return burst;
				}
				// Facing the GUI's camera.
				burst = new KillFxEffects.Burst(kind, now).facing(Math.sin(yaw), Math.cos(yaw));
				idle = 0;
				restarted = true;
			}
			burst.update(dt, settings);
			return burst;
		}
	}

	private static final AuraFeatureRenderer.Mesh MESH = new AuraFeatureRenderer.Mesh();

	private KillFxGuiRenderer() {
	}

	/** Advances {@code loop} and draws it with the victim's feet at ({@code cx}, {@code feetY}), {@code scale} pixels per block. */
	public static void draw(DrawContext context, Loop loop, AuraEffects.Settings settings, float cx, float feetY, float scale, double yaw) {
		draw(context, loop, settings, cx, feetY, scale, yaw, true);
	}

	/** As above; without {@code victim} only the effect (something else already stands there). */
	public static void draw(DrawContext context, Loop loop, AuraEffects.Settings settings, float cx, float feetY, float scale, double yaw,
			boolean victim) {
		KillFxEffects.Burst burst = loop.step(settings, yaw);
		ModelScene scene = new ModelScene((float) yaw, (float) PITCH);
		// The victim: standing before the hit and again in the pause (never an empty box), then the game's death fall.
		if (victim) {
			death(scene, burst == null || burst.done() ? -1 : burst.time());
		}
		if (burst != null && !burst.done()) {
			AuraFeatureRenderer.Mesh mesh = MESH.reset();
			AuraGuiRenderer.viewer(mesh, yaw, PITCH);
			burst.viewer(mesh.camX, mesh.camY, mesh.camZ);
			burst.draw(settings, mesh);
			scene.effect(ATLAS, mesh.data, mesh.size);
		}
		scene.bake().draw(context, cx, feetY, scale / 16f);
	}

	/** Your own player just standing there, feet at ({@code cx}, {@code feetY}), {@code scale} pixels per block. */
	static void figure(DrawContext context, float cx, float feetY, float scale, double yaw, int alpha) {
		ModelScene scene = new ModelScene((float) yaw, (float) PITCH);
		scene.player(ModelScene.BODY, alpha);
		scene.bake().draw(context, cx, feetY, scale / 16f);
	}

	/**
	 * Your own player as the victim {@code seconds} after the hit (negative: not hit): tipping over sideways, red, like
	 * the game's dying entity, and gone after its 20 ticks.
	 */
	static void death(ModelScene scene, float seconds) {
		if (seconds < 0) {
			scene.player(ModelScene.BODY, 255);
		} else if (seconds < 1) {
			float fallen = Math.min(1, (float) Math.sqrt(Math.max(0, seconds * 20 - 1) / 20f * 1.6f));
			scene.dying(ModelScene.BODY, fallen * (float) (Math.PI / 2), 0xFFB3B3);
		}
	}
}

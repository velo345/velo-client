package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/**
 * Real Minecraft screenshots for previews (2026-12-15, owner: previews must look exactly like the game). All shots are
 * 960x540 and come from one camera, so layers line up: a world shot plus see-through layers (the shield in the off hand,
 * the minimap), and pairs that are blended (riding with / without the mount showing, a cave without / with Fullbright).
 * The source captures come from the {@code guideshots} screenshot tour scene.
 */
public final class GameShots {

	public static final int W = 960;
	public static final int H = 540;

	/** The plain world, HUD hidden (F1), at FOV 70. */
	public static final String WORLD = "world";
	/** The same spot at FOV 110 (zoomed in to show any lower FOV). */
	public static final String WORLD_110 = "world_fov110";
	/** The shield in the off hand, the rest see-through. */
	public static final String SHIELD = "shield_layer";
	/** Riding a horse: the horse showing / hidden. */
	public static final String RIDE = "ride";
	public static final String RIDE_EMPTY = "ride_empty";
	/** A closed pocket deep in the stone: as dark as the game shows it, and with Fullbright. */
	public static final String CAVE_DARK = "cave_dark";
	public static final String CAVE_LIT = "cave_lit";
	/** Velo's minimap (square / round), the rest see-through. */
	public static final String MAP_SQUARE = "map_square";
	public static final String MAP_ROUND = "map_round";

	private GameShots() {
	}

	public static Identifier id(String name) {
		return Identifier.of("velo-client", "textures/gui/shots/" + name + ".png");
	}

	/** A shot filling the box the way the game window would (cropped to the box's shape, centred). */
	public static void draw(DrawContext context, String name, int x, int y, int w, int h, int color) {
		draw(context, name, x, y, w, h, 1f, 0f, color);
	}

	/**
	 * A shot filling the box, zoomed in about the centre by {@code zoom} (1 = as captured) and moved down by
	 * {@code down} (a share of the box height) - for layers like the lowered shield (the caller's scissor cuts off
	 * what goes past the box).
	 */
	public static void draw(DrawContext context, String name, int x, int y, int w, int h, float zoom, float down, int color) {
		if (w <= 0 || h <= 0 || (color >>> 24) == 0) {
			return;
		}
		float scale = Math.max(w / (float) W, h / (float) H) * Math.max(1f, zoom);
		int rw = Math.max(1, Math.round(w / scale));
		int rh = Math.max(1, Math.round(h / scale));
		float u = (W - rw) / 2f;
		float v = (H - rh) / 2f;
		context.drawTexture(RenderPipelines.GUI_TEXTURED, id(name), x, y + Math.round(down * h), u, v, w, h, rw, rh, W, H, color);
	}

	private static final Identifier FIRE = Identifier.of("minecraft", "textures/block/fire_1.png");

	/**
	 * The game's first-person fire overlay over a box that stands for the screen: two sheets of the fire_1 animation,
	 * each 0.8 of the screen wide and 1.43 high, pushed 0.19 of the width out to the sides and 0.43 of the height down,
	 * at 90% - then lowered ({@code lower} in view units, like Low Fire; the screen is 0.7 high there) and faded.
	 */
	public static void fire(DrawContext context, int x, int y, int w, int h, double lower, double opacity, double seconds, float fade) {
		int frame = (int) (seconds * 20) % 32;
		int fw = Math.round(w * 0.8f);
		int fh = Math.round(h * 1.43f);
		int top = y + h / 2 + Math.round(h * 0.43f) - fh / 2 + (int) Math.round(lower / 0.7 * h);
		int alpha = (int) Math.round(0xE5 * Math.max(0, Math.min(1, opacity)) * fade);
		for (int side = 0; side < 2; side++) {
			int fx = x + w / 2 - fw / 2 + (side == 0 ? -1 : 1) * Math.round(w * 0.19f);
			context.drawTexture(RenderPipelines.GUI_TEXTURED, FIRE, fx, top, 0f, frame * 16f, fw, fh, 16, 16, 16, 512,
					(alpha << 24) | 0xFFFFFF);
		}
	}

	/** How much to zoom the FOV 110 shot to show {@code fov} (the game's vertical field of view, in degrees). */
	public static float zoomFor110(double fov) {
		return (float) (Math.tan(Math.toRadians(110 / 2.0)) / Math.tan(Math.toRadians(Math.max(30, Math.min(110, fov)) / 2.0)));
	}
}

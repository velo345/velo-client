package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.VeloScreens;
import net.veloclient.velo.client.gui.title.ScreenLook;
import net.veloclient.velo.client.gui.title.TitleFigure;
import net.veloclient.velo.client.gui.title.TitleScreenTheme;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.MenuAvatar;
import net.veloclient.velo.client.lobby.Lobby;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * Screens opened from the title screen stand in the same 3D place as the title screen (like the launcher's pages over
 * its scene): no jump to the panorama. Draws that place behind them, and you in it.
 */
public final class MenuScene {

	private MenuScene() {
	}

	/** No world to show, and the title screen is Velo's own with a background that isn't Minecraft's. */
	public static boolean available() {
		//? if <26.1 {
		boolean inWorld = MinecraftClient.getInstance().world != null;
		//?} else {
		/*boolean inWorld = net.minecraft.client.Minecraft.getInstance().level != null;
		*///?}
		return !inWorld && VeloScreens.title() && !"vanilla".equals(ScreenLook.title().background);
	}

	/**
	 * The place over the whole screen.
	 *
	 * @param focus where you stand, 0 = left edge of the screen .. 1 = right edge
	 */
	public static void draw(DrawContext context, int width, int height, float focus) {
		place(context, width, height, focus, false);
	}

	/**
	 * The place behind a dialog in the middle of the screen (create world, confirm...), with you to the right of it where
	 * there's room. {@code half} is how far the dialog reaches from the middle.
	 */
	public static void besideDialog(DrawContext context, int width, int height, int half) {
		int from = width / 2 + half;
		if (!EntityPreviewWidget.STANDING || width - from < 80) {
			draw(context, width, height, 0.5f);
			return;
		}
		draw(context, width, height, (from + width) / 2f / width);
		player(context, width, height, new int[] {from, 0, width - from, height});
	}

	private static boolean inPlace = true;

	/** For the next picture only: the screen draws its own figure, so the place leaves you out. */
	public static void ownFigure() {
		inPlace = false;
	}

	/**
	 * The place behind a menu that covers it (the module menu from the title screen): the same picture as before, and you
	 * walk out of it to the right. You walk back in on the next screen that shows you.
	 */
	public static void behindMenu(DrawContext context, int width, int height) {
		place(context, width, height, Float.NaN, true);
		if (EntityPreviewWidget.STANDING && !"image".equals(ScreenLook.title().background)) {
			TitleFigure.draw(context, width, height, Math.round(height * 0.6f), -1, -1, 1f);
		}
	}

	private static void place(DrawContext context, int width, int height, float focus, boolean leaving) {
		if ("image".equals(ScreenLook.title().background)) {
			TitleScreenTheme.tryDrawPanorama(context, width, height);
			return;
		}
		Lobby.open();
		// you stand inside the place, unless the screen draws its own figure; behind a window you walk out of it
		// you are drawn by the game, with everything you wear; only 1.21.1 and 1.21.4 leave you to the place while it is bare
		Lobby.figureOutside(EntityPreviewWidget.STANDING || !inPlace && !leaving);
		inPlace = true;
		Lobby.leave(leaving);
		if (Lobby.ready()) {
			if (!Float.isNaN(focus)) {
				Lobby.focus(focus);
			}
			if (Lobby.draw(context, width, height)) {
				return;
			}
		}
		if (Lobby.loading()) {
			context.fill(0, 0, width, height, 0xFF000000);
			return;
		}
		TitleScreenTheme.drawPanorama(context, width, height);
	}

	/**
	 * You, standing in the place. {@code stage} {x, y, w, h} is the part of the screen kept free for you; it limits your
	 * size, and you stand in it when the place has nowhere to stand.
	 */
	public static void player(DrawContext context, int width, int height, int[] stage) {
		player(context, width, height, stage, 1f);
	}

	/** {@link #player} on a screen that darkens the place behind you to {@code shade} of its light: you darken with it. */
	public static void player(DrawContext context, int width, int height, int[] stage, float shade) {
		if (!EntityPreviewWidget.STANDING) {
			return; // the place shows you itself
		}
		float half = MenuAvatar.HEIGHT / 2f;
		boolean picture = "image".equals(ScreenLook.title().background);
		Lobby.Stand stand = picture ? null : Lobby.stand(width, height, half);
		int max = Math.max(8, Math.min(Math.round(height * 0.6f), Math.round(stage[2] * 0.72f)));
		int size;
		int cx;
		int cy;
		float yaw = 20f;
		float pitch = 0f;
		if (stand != null) {
			// coming or going you walk, in from the right edge and back out: the same way as on the title screen
			if (TitleFigure.walking(stand)) {
				TitleFigure.draw(context, width, height, max, -1, -1, shade);
				return;
			}
			size = Math.max(8, Math.min(max, Math.round(stand.pixelsPerBlock())));
			cx = Math.round(stand.x());
			yaw = stand.yaw();
			pitch = stand.pitch();
			// feet on the ground the camera sees, whatever size you are drawn at (as on the title screen)
			Lobby.Stand ground = Lobby.stand(width, height, 0f);
			float feet = ground != null ? ground.y() : stand.y() + half * size;
			cy = Math.round(feet - half * size * (float) Math.cos(pitch));
			shadow(context, cx, feet, size, pitch);
		} else {
			if (!picture && Lobby.loading()) {
				return;
			}
			size = Math.max(8, Math.min(max, stage[3] / 4));
			cx = stage[0] + stage[2] / 2;
			cy = stage[1] + Math.round(stage[3] * 0.55f);
			shadow(context, cx, cy + half * size, size, 0.2f);
		}
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(ClientCompat.currentScreen());
		EntityPreviewWidget.tint(shaded(picture ? -1 : Lobby.figureTint(), shade));
		try {
			EntityPreviewWidget.drawStanding(context, cx - size * 2, cy - size * 8 / 5, cx + size * 2, cy + size * 8 / 5, size, yaw, pitch);
		} finally {
			EntityPreviewWidget.tint(-1);
		}
	}

	private static int shaded(int argb, float shade) {
		int out = argb & 0xFF000000;
		for (int bit = 0; bit < 24; bit += 8) {
			out |= Math.round(((argb >> bit) & 255) * shade) << bit;
		}
		return out;
	}

	/** A soft patch of shade under the feet, flatter the lower the camera. */
	public static void shadow(DrawContext context, float cx, float feet, int size, float pitch) {
		float flat = Math.max(0.2f, (float) Math.sin(Math.max(0f, pitch)));
		for (int ring = 0; ring < 12; ring++) {
			float rx = size * (0.6f - ring * 0.035f), ry = Math.max(1f, rx * flat);
			// an ellipse, one row at a time
			for (int y = (int) Math.floor(feet - ry); y < Math.ceil(feet + ry); y++) {
				float off = (y + 0.5f - feet) / ry;
				int half = off * off < 1f ? Math.round(rx * (float) Math.sqrt(1f - off * off)) : 0;
				context.fill(Math.round(cx) - half, y, Math.round(cx) + half, y + 1, 0x15000000);
			}
		}
	}
}

package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.VeloScreens;
import net.veloclient.velo.client.gui.title.ScreenLook;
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
		if ("image".equals(ScreenLook.title().background)) {
			TitleScreenTheme.tryDrawPanorama(context, width, height);
			return;
		}
		Lobby.open();
		// you are drawn by the screen itself (with everything you wear) - or not at all behind a window
		Lobby.figureOutside(EntityPreviewWidget.STANDING);
		Lobby.leave(false);
		if (Lobby.ready()) {
			Lobby.focus(focus);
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
		if (!EntityPreviewWidget.STANDING) {
			return;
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
			if (stand.presence() < 0.35f) {
				return;
			}
			size = Math.max(8, Math.min(max, Math.round(stand.pixelsPerBlock())));
			cx = Math.round(stand.x());
			// a smaller you still has the feet on the ground
			cy = Math.round(stand.y() + half * Math.max(0f, stand.pixelsPerBlock() - size));
			yaw = stand.yaw();
			pitch = stand.pitch();
			float feet = stand.y() + half * stand.pixelsPerBlock();
			for (int ring = 0; ring < 4; ring++) {
				float rx = size * (0.55f - ring * 0.1f);
				ellipse(context, cx, Math.round(feet), rx, Math.max(1f, rx * Math.max(0.16f, (float) Math.sin(pitch))));
			}
			float air = Math.max(0f, 1f - (stand.presence() - 0.35f) / 0.65f);
			cy -= Math.round(air * air * air * size * 1.6f);
		} else {
			if (!picture && Lobby.loading()) {
				return;
			}
			size = Math.max(8, Math.min(max, stage[3] / 4));
			cx = stage[0] + stage[2] / 2;
			cy = stage[1] + Math.round(stage[3] * 0.55f);
		}
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(ClientCompat.currentScreen());
		EntityPreviewWidget.drawStanding(context, cx - size * 2, cy - size * 8 / 5, cx + size * 2, cy + size * 8 / 5, size, yaw, pitch);
	}

	/** A soft contact shadow (four of these stacked). */
	private static void ellipse(DrawContext context, int cx, int cy, float rx, float ry) {
		for (int row = (int) -ry; row <= ry; row++) {
			int w = Math.round(rx * (float) Math.sqrt(Math.max(0f, 1f - row * row / (ry * ry))));
			context.fill(cx - w, cy + row, cx + w, cy + row + 1, 0x12000000);
		}
	}
}

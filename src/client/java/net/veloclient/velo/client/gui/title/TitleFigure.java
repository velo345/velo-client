package net.veloclient.velo.client.gui.title;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.widget.EntityPreviewWidget;
import net.veloclient.velo.client.gui.widget.MenuAvatar;
import net.veloclient.velo.client.gui.window.MenuScene;
import net.veloclient.velo.client.lobby.Lobby;

/**
 * You on the ground of the 3D place, with everything you wear and your pet: drawn where the place's camera sees your
 * spot, turned and tilted as it looks at you. The only player in the frame: the place leaves its own out. You walk in
 * from the right edge and back out of it, on the title screen and on the screens opened from it.
 */
public final class TitleFigure {

	private TitleFigure() {
	}

	private static float lastArrived;
	private static boolean leaving;
	private static float lookYaw, lookPitch;
	private static float climbed; // how far the ground under your walking feet is from the spot's, in GUI pixels
	private static float lastAway, carried; // turning round half way: where you were, eased into the new path
	private static long stepped;

	/** True while you are on your way in or out (draw with {@link #draw} then, not standing still). */
	public static boolean walking(Lobby.Stand stand) {
		return stand.presence() < 0.999f || Math.abs(carried) > 0.5f;
	}

	/** As {@link #draw}, at full light; {@code mouseX < 0}: your eyes don't follow the pointer. */
	static void draw(DrawContext context, int width, int height, int maxSize, int mouseX, int mouseY) {
		draw(context, width, height, maxSize, mouseX, mouseY, 1f);
	}

	public static void draw(DrawContext context, int width, int height, int maxSize, int mouseX, int mouseY, float shade) {
		float half = MenuAvatar.HEIGHT / 2f;
		Lobby.Stand stand = Lobby.stand(width, height, half);
		if (stand == null || stand.presence() <= 0.001f) {
			lastArrived = 0;
			lastAway = width;
			carried = 0;
			return;
		}
		int size = Math.max(8, Math.min(maxSize, Math.round(stand.pixelsPerBlock())));
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - stepped) / 1e9f);
		float p = Math.min(1f, stand.presence());
		boolean was = leaving;
		if (p < lastArrived - 1e-6f) {
			leaving = true;
		} else if (p > lastArrived + 1e-6f) {
			leaving = false;
		}
		lastArrived = p;
		float way = width + size - stand.x();
		float left = (1 - p) * (1 - p) * (0.6f + 0.4f * (1 - p));
		float away = way * (leaving ? 1 - p : left);
		carried = dt >= 0.1f ? 0 : was != leaving ? lastAway - away : carried * (float) Math.exp(-dt * 9f);
		lastAway = away + carried;
		float x = stand.x() + away + carried;
		float walked = way * (leaving ? 1 - p : 1 - left) / size;   // blocks
		float moving = leaving ? Math.min(1f, (1 - p) * 5f) : Math.min(1f, (1 - p) * 3.5f);
		float profile = leaving ? -80f : 80f;
		float turned = leaving ? moving : Math.min(1f, (1 - p) * 4f);
		float yaw = stand.yaw() + (profile - stand.yaw()) * turned * turned * (3 - 2 * turned);
		// feet on the ground the camera sees, whatever size you are drawn at
		Lobby.Stand ground = Lobby.stand(width, height, 0f);
		float feet = ground != null ? ground.y() : stand.y() + half * size;
		// on the way in you go up and down whatever lies there: stairs, slabs, blocks
		float rise = 0;
		if (ground != null) {
			Lobby.Stand step = Lobby.feet(width, height, (x - stand.x()) / stand.pixelsPerBlock());
			rise = step != null ? step.y() - ground.y() : 0;
		}
		// a quick hop onto each edge instead of a jump cut; standing on the spot it is exact
		climbed += (rise - climbed) * (dt >= 0.1f ? 1f : 1f - (float) Math.exp(-dt * 18f));
		stepped = now;
		feet += climbed;
		int cx = Math.round(x), cy = Math.round(feet - half * size * (float) Math.cos(stand.pitch()));
		MenuScene.shadow(context, cx, feet, size, stand.pitch());
		// alive while standing: a slow shift of weight, and your eyes follow the pointer
		float seconds = (now / 1_000_000L % 3_600_000L) / 1000f;
		float standing = 1 - moving;
		yaw += 4f * (float) Math.sin(seconds * 0.55) * standing;
		float wantYaw = mouseX < 0 ? 0 : Math.max(-38f, Math.min(38f, (stand.x() - mouseX) / width * 90f)) * standing;
		float wantPitch = mouseX < 0 ? 0 : Math.max(-18f, Math.min(20f, (mouseY - (feet - 1.6f * size)) / height * 40f)) * standing;
		lookYaw += (wantYaw - lookYaw) * 0.1f;
		lookPitch += (wantPitch - lookPitch) * 0.1f;
		net.veloclient.velo.dev.pets.PetsModule.besideMenuAvatar(net.veloclient.velo.client.util.ClientCompat.currentScreen());
		EntityPreviewWidget.titlePose(walked * 4.4f, moving * 0.55f, lookYaw + 3f * (float) Math.sin(seconds * 0.9) * standing,
				lookPitch + 1.5f * (float) Math.sin(seconds * 1.3) * standing);
		EntityPreviewWidget.tint(shaded(Lobby.figureTint(), shade));
		try {
			EntityPreviewWidget.drawStanding(context, cx - size * 2, cy - size * 8 / 5, cx + size * 2, cy + size * 8 / 5, size, yaw,
					stand.pitch());
		} finally {
			EntityPreviewWidget.tint(-1);
			EntityPreviewWidget.titlePoseDone();
		}
	}

	private static int shaded(int argb, float shade) {
		int out = argb & 0xFF000000;
		for (int bit = 0; bit < 24; bit += 8) {
			out |= Math.round(((argb >> bit) & 255) * shade) << bit;
		}
		return out;
	}
}

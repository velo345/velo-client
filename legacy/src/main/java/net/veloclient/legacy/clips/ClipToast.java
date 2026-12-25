package net.veloclient.legacy.clips;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.veloclient.legacy.ui.Gfx;
import net.veloclient.legacy.ui.Icons;
import net.veloclient.legacy.ui.VFont;

/** The small "Clip saved" card in the top right corner of the HUD. */
public final class ClipToast {

	private static String title;
	private static String text;
	private static long until;

	private ClipToast() {
	}

	public static void show(String heading, String message) {
		title = heading;
		text = message;
		until = System.currentTimeMillis() + 4000;
	}

	/** Called while the HUD is drawn (GUI units). */
	public static void draw(Minecraft mc) {
		if (title == null || System.currentTimeMillis() > until) {
			return;
		}
		int gs = new Window(mc).getScale();
		float unit = Math.max(1f, mc.height / 540f);
		float screen = mc.width / unit;
		GlStateManager.pushMatrix();
		GlStateManager.scalef(unit / gs, unit / gs, 1f);
		float dev = Gfx.dev;
		Gfx.dev = unit;
		try {
			VFont bold = VFont.of(VFont.GEIST_BOLD, 10.5f);
			VFont small = VFont.of(VFont.GEIST, 9.5f);
			float w = Math.max(bold.width(title), small.width(text)) + 52f;
			float x = screen - w - 10f;
			Gfx.round(x, 10f, w, 38f, 12f, 0xF2141418);
			Gfx.stroke(x, 10f, w, 38f, 12f, 1f / unit, 0x24FFFFFF);
			Icons.nav("d_video", x + 12f, 21f, 16f, 0xFFFFFFFF);
			bold.draw(title, x + 38f, 18f, 0xFFFFFFFF);
			small.draw(text, x + 38f, 33f, 0xB8FFFFFF);
		} finally {
			Gfx.dev = dev;
			GlStateManager.popMatrix();
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
	}
}

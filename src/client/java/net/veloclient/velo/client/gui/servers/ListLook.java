package net.veloclient.velo.client.gui.servers;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.title.LookPicture;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.title.ScreenLook;
import net.veloclient.velo.client.gui.title.TitleKit;
import net.veloclient.velo.client.gui.title.TitleScreenTheme;
import net.veloclient.velo.client.gui.widget.VeloDraw;

/**
 * How the Velo server list and world selection draw their cards, background and entrance - Velo's look, or the
 * player's own (Velo+ Customize > Lists, {@link ScreenLook#lists()}).
 *
 * <p>The entrance (2026-11-28, "a smooth, unique transition from the title screen"): the cards come in one after
 * another - rising up, sliding in or growing - over about half a second, the list's background fading in under them.
 */
public final class ListLook {

	private static final LookPicture PICTURE = new LookPicture("lists");
	private static final float CARD_TIME = 0.26f;
	private static final float STAGGER = 0.04f;
	/** Cards follow the heading. */
	private static final float LEAD = 0.07f;

	private ListLook() {
	}

	public static int accent() {
		int custom = ScreenLook.lists().accent;
		return custom >= 0 ? 0xFF000000 | custom : SceneColumn.available() ? TitleKit.accent() : MenuKit.accent();
	}

	/** The background over the whole screen (behind everything): the player's picture and / or darkening. */
	public static void background(DrawContext context, int w, int h, long openedAt) {
		ScreenLook.Lists look = ScreenLook.lists();
		float t = Math.min(1f, seconds(openedAt) / 0.35f);
		if ("image".equals(look.background)) {
			PICTURE.draw(context, w, h, look.blur, Math.round(255 * ease(t)));
		} else if ("velo".equals(look.background) && TitleScreenTheme.tryDrawPanorama(context, w, h)) {
			// the title screen's own background carries on behind the list (the same scene, so leaving the title is
			// seamless), a little darker for the cards
			context.fill(0, 0, w, h, 0x59000000);
		}
		if (look.dim > 0) {
			context.fill(0, 0, w, h, (Math.round(look.dim * 2.55f * ease(t)) << 24));
		}
	}

	/** 0..1: how far card {@code index} is into its entrance. */
	public static float enter(long openedAt, int index) {
		if ("none".equals(ScreenLook.lists().enter)) {
			return 1f;
		}
		float t = (seconds(openedAt) - LEAD - Math.min(index, 10) * STAGGER) / CARD_TIME;
		return ease(Math.max(0f, Math.min(1f, t)));
	}

	/** Moves / scales card drawing for its entrance; pair with {@code context.getMatrices().popMatrix()}. */
	public static void pushEnter(DrawContext context, float p, int x, int y, int w, int h) {
		context.getMatrices().pushMatrix();
		if (p >= 1f) {
			return;
		}
		switch (ScreenLook.lists().enter) {
			case "slide" -> context.getMatrices().translate(-(1f - p) * 40f, 0f);
			case "fade" -> {
				float s = 0.92f + 0.08f * p;
				context.getMatrices().translate(x + w / 2f, y + h / 2f);
				context.getMatrices().scale(s, s);
				context.getMatrices().translate(-(x + w / 2f), -(y + h / 2f));
			}
			default -> context.getMatrices().translate(0f, (1f - p) * 22f);
		}
	}

	// the highlight: where it is now, and when it was last drawn
	private static float flowX, flowY, flowW, flowH;
	private static long flowAt;

	/** The colour glides from the card it was on to this one, stretching on the way. */
	private static void flow(DrawContext context, int x, int y, int w, int h, float radius) {
		long now = System.nanoTime();
		float dt = Math.min(0.05f, (now - flowAt) / 1e9f);
		if (now - flowAt > 150_000_000L) {
			flowX = x;
			flowY = y;
			flowW = w;
			flowH = h;
		}
		flowAt = now;
		float k = 1f - (float) Math.exp(-dt * 20);
		flowX += (x - flowX) * k;
		flowY += (y - flowY) * k;
		flowW += (w - flowW) * k;
		flowH += (h - flowH) * k;
		VeloDraw.fillRounded(context, flowX, flowY, flowW, flowH, radius, (accent() & 0x00FFFFFF) | 0x66000000);
	}

	/** A card in the chosen style. */
	public static void card(DrawContext context, int x, int y, int w, int h, boolean hovered, boolean selected) {
		ScreenLook.Lists look = ScreenLook.lists();
		if (SceneColumn.available() && "glass".equals(look.cards) && look.clear == 0) {
			// the title screen's own sheet, and its colour flowing onto what you point at
			float r = TitleKit.radius();
			TitleKit.sheet(context, x, y, w, h, r, TitleKit.SHEET);
			if (hovered) {
				flow(context, x, y, w, h, r);
			}
			if (selected) {
				VeloDraw.fillRounded(context, x, y, w, h, r, (accent() & 0x00FFFFFF) | 0x2E000000);
				VeloDraw.strokeRounded(context, x, y, w, h, r, 1f, (accent() & 0x00FFFFFF) | 0xF0000000);
			}
			return;
		}
		int r = look.radius;
		int alpha = Math.round((1f - look.clear / 100f) * 255);
		switch (look.cards) {
			case "solid" -> VeloDraw.fillRounded(context, x, y, w, h, r, (Math.round(alpha * 0.96f) << 24) | 0x16161B);
			case "outline" -> VeloDraw.strokeRounded(context, x, y, w, h, r, 1f, 0x40FFFFFF);
			case "minimal" -> VeloDraw.fillRounded(context, x, y, w, h, r, (Math.round(alpha * 0.25f) << 24) | 0x000000);
			default -> {
				if (look.clear == 0) {
					MenuKit.panel(context, x, y, w, h, r);
				} else {
					VeloDraw.fillRounded(context, x, y, w, h, r, (Math.round(alpha * 0.65f) << 24) | 0x141418);
					VeloDraw.strokeRounded(context, x, y, w, h, r, 1f, 0x26FFFFFF);
				}
			}
		}
		if (hovered || selected) {
			VeloDraw.fillRounded(context, x, y, w, h, r, hovered ? 0x14FFFFFF : 0x0CFFFFFF);
		}
		if (selected) {
			VeloDraw.strokeRounded(context, x, y, w, h, r, 1f, (accent() & 0x00FFFFFF) | 0xE6000000);
		}
	}

	/** Hover on a 32 px icon: a soft dark layer and a round play button (the server / world opens on click). */
	public static void playButton(DrawContext context, int x, int y, float hover) {
		if (hover <= 0.01f) {
			return;
		}
		int a = Math.round(hover * 0x8C);
		VeloDraw.fillRounded(context, x, y, 32, 32, 6, a << 24);
		float d = 15f + 2f * hover;
		VeloDraw.fillCircle(context, x + 16f, y + 16f, d / 2f, (accent() & 0x00FFFFFF) | (Math.round(hover * 255) << 24));
		// the icon in the accent's own text colour (white theme: dark icon on the white circle)
		MenuKit.icon(context, "play", x + 12, y + 12, 9, (Math.round(hover * 255) << 24) | (MenuKit.onAccent() & 0xFFFFFF));
	}

	public static int radius() {
		return ScreenLook.lists().radius;
	}

	private static float seconds(long openedAt) {
		return (System.nanoTime() - openedAt) / 1_000_000_000f;
	}

	private static float ease(float t) {
		float u = 1f - t;
		return 1f - u * u * u;
	}
}

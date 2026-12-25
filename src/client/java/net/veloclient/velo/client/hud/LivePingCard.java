package net.veloclient.velo.client.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.util.OwnPing;

/**
 * The Ping HUD's "Live Graph" look, the sibling of {@link LiveFpsCard}: the ping big, jitter and the worst answer beside
 * it, and under them the last answers scrolling by. A lag spike is a red peak and lights the card's edge.
 */
public final class LivePingCard {

	public static final int WIDTH = LiveFpsCard.WIDTH;
	public static final int HEIGHT = LiveFpsCard.HEIGHT;

	private static long drawnAt;
	private static long shownSince;
	private static long spikeAt;
	private static float shownPing;
	private static float shownTop = 100;

	private LivePingCard() {
	}

	public static void draw(DrawContext context, int x, int y, int ping) {
		OwnPing.wantLive();
		TextRenderer renderer = MinecraftClient.getInstance().textRenderer;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - drawnAt) / 1e9f);
		if (now - drawnAt > 500_000_000L) {
			shownSince = now;
			shownPing = 0;
		}
		drawnAt = now;
		float in = Math.min(1f, (now - shownSince) / 380_000_000f);
		float size = 0.6f + 0.4f * (1 - (float) Math.pow(1 - in, 3));

		float sum = 0, max = 0, jitter = 0, previous = -1;
		int samples = 0;
		for (int back = 0; back < OwnPing.SAMPLES; back++) {
			float ms = OwnPing.sample(back);
			if (ms < 0) {
				break;
			}
			sum += ms;
			max = Math.max(max, ms);
			if (previous >= 0) {
				jitter += Math.abs(ms - previous);
			}
			previous = ms;
			samples++;
		}
		float average = samples == 0 ? 0 : sum / samples;
		float limit = Math.max(average * 1.5f, average + 25);
		if (samples > 1 && OwnPing.sample(0) > limit) {
			spikeAt = now;
		}
		float flash = Math.max(0, 1 - (now - spikeAt) / 700_000_000f);
		shownPing += (ping - shownPing) * (1 - (float) Math.exp(-dt * 10));
		float top = Math.max(40f, max * 1.15f);
		shownTop += (top - shownTop) * (1 - (float) Math.exp(-dt * (top > shownTop ? 18 : 3)));

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x + WIDTH / 2f, y + HEIGHT / 2f);
		context.getMatrices().scale(size, size);
		context.getMatrices().translate(-(x + WIDTH / 2f), -(y + HEIGHT / 2f));
		if (!HudLook.inCard) {
			VeloDraw.fillRounded(context, x, y, WIDTH, HEIGHT, 7, 0xD40E0F13);
		}
		if (flash > 0) {
			VeloDraw.strokeRounded(context, x, y, WIDTH, HEIGHT, 7, Math.round(0xC0 * flash) << 24 | 0xFF3B4E);
		}

		int quality = ping < 80 ? 0xFF6FE39A : ping < 160 ? 0xFFFFD56A : 0xFFFF7A7E;
		Text big = MenuKit.displayLg(String.valueOf(Math.round(shownPing)));
		MenuKit.text(context, renderer, big, x + 7, y + 7, 0xFFFFFFFF);
		MenuKit.text(context, renderer, MenuKit.small("ms"), x + 10 + MenuKit.width(renderer, big), y + 11, quality);
		int right = x + WIDTH - 7;
		boolean measured = samples > 1;
		LiveFpsCard.right(context, renderer, MenuKit.small(measured ? "jitter " + Math.round(jitter / (samples - 1)) : "jitter –"),
				right, y + 6, 0xFFB9BCC6);
		LiveFpsCard.right(context, renderer, MenuKit.small(measured ? "max " + Math.round(max) : "max –"), right, y + 15,
				flash > 0 ? 0xFFFF6572 : 0xFF8E919C);

		// scrolls on until the next answer is due
		float phase = Math.min(1f, (System.currentTimeMillis() - OwnPing.sampledAt()) / (float) OwnPing.LIVE_INTERVAL_MS);
		LiveFpsCard.graph(context, x + 5, y + 27, WIDTH - 10, HEIGHT - 32, OwnPing.SAMPLES, phase, shownTop, OwnPing::sample,
				value -> value > limit);
		if (samples == 0) {
			Text waiting = MenuKit.small("no server");
			MenuKit.text(context, renderer, waiting, x + (WIDTH - MenuKit.width(renderer, waiting)) / 2, y + 37, 0xFF5E616C);
		}
		context.getMatrices().popMatrix();
	}
}
